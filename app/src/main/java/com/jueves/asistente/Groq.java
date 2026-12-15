package com.jueves.asistente;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Respaldo gratis: si todas las claves de Gemini llegaron al límite o Gemini no responde, Jueves
 * le pregunta a Groq (capa gratis, con tu propia clave, guardada solo en el teléfono). Entiende
 * texto y fotos. PDF, audio y video siguen necesitando Gemini. Igual que en Jueves para PC.
 */
final class Groq {

    static final String KEY = "groq_key";
    static final String KEY_PAGE = "https://console.groq.com/keys";
    private static final String URL_CHAT = "https://api.groq.com/openai/v1/chat/completions";
    static final String[] TEXT = {"llama-3.3-70b-versatile", "openai/gpt-oss-120b", "llama-3.1-8b-instant"};
    static final String[] VISION = {"meta-llama/llama-4-scout-17b-16e-instruct",
            "meta-llama/llama-4-maverick-17b-128e-instruct"};

    /** La clave principal (Ajustes la pone con load). */
    static volatile String key = "";
    /** Todas las claves guardadas (hasta 10): si una se agota, sigue con la siguiente. */
    static volatile List<String> keys = new java.util.ArrayList<>();
    /** La última clave que funcionó: se prueba primero. */
    private static volatile String goodKey;
    static final int MAX_KEYS = 10;
    /** La última vez que avisó que usó el respaldo (un aviso por día basta). */
    private static volatile long toldAt;

    /** Quién manda la pregunta (las pruebas lo cambian). */
    interface Poster {
        String post(String key, String body) throws Exception;
    }

    static Poster poster = Groq::post;

    private Groq() {
    }

    static void load(Context c) {
        keys = split(Prefs.get(c, KEY, ""));
        key = keys.isEmpty() ? "" : keys.get(0);
    }

    /** Separa varias claves pegadas juntas (con comas, espacios o saltos de línea), sin repetir. */
    static List<String> split(String raw) {
        List<String> out = new java.util.ArrayList<>();
        if (raw == null) return out;
        for (String part : raw.split("[\\s,;]+")) {
            String k = GeminiKeys.clean(part);
            if (!k.isEmpty() && !out.contains(k) && out.size() < MAX_KEYS) out.add(k);
        }
        return out;
    }

    /** Las claves en el orden en que se prueban: primero la que funcionó la última vez. */
    static List<String> ring() {
        List<String> out = new java.util.ArrayList<>();
        String good = goodKey;
        List<String> all = new java.util.ArrayList<>();
        if (key != null && !key.isEmpty()) all.add(key);
        for (String k : keys) if (!all.contains(k)) all.add(k);
        if (good != null && all.contains(good)) out.add(good);
        for (String k : all) if (!out.contains(k)) out.add(k);
        return out;
    }

    static boolean hasKey() {
        return !ring().isEmpty();
    }

    /**
     * Pregunta a Groq. Devuelve null si no hay clave, si viene algo que no entiende (PDF, audio,
     * video) o si tampoco respondió.
     */
    static String ask(String system, List<String[]> history, String question, JSONArray extra) {
        List<String> ring = ring();
        if (ring.isEmpty()) return null;
        try {
            JSONArray images = new JSONArray();
            StringBuilder texts = new StringBuilder();
            if (extra != null) {
                for (int i = 0; i < extra.length(); i++) {
                    JSONObject p = extra.optJSONObject(i);
                    if (p == null) continue;
                    if (p.has("text")) {
                        texts.append(p.optString("text")).append("\n\n");
                        continue;
                    }
                    if (p.has("fileData") || p.has("file_data")) return null;
                    JSONObject in = p.optJSONObject("inlineData");
                    if (in == null) in = p.optJSONObject("inline_data");
                    if (in == null) continue;
                    String mime = in.optString("mimeType", in.optString("mime_type", ""));
                    if (!mime.startsWith("image/")) return null;
                    if (images.length() < 4) {
                        images.put(new JSONObject().put("type", "image_url").put("image_url",
                                new JSONObject().put("url", "data:" + mime + ";base64," + in.optString("data"))));
                    }
                }
            }
            JSONArray msgs = new JSONArray();
            msgs.put(new JSONObject().put("role", "system").put("content", system));
            if (history != null) {
                for (int i = Math.max(0, history.size() - 12); i < history.size(); i++) {
                    String[] t = history.get(i);
                    if (t[1] == null || t[1].trim().isEmpty()) continue;
                    msgs.put(new JSONObject().put("role", "user".equals(t[0]) ? "user" : "assistant").put("content", t[1]));
                }
            }
            String q = question == null || question.trim().isEmpty() ? "¿Qué ves aquí?" : question;
            q = texts + q;
            if (images.length() > 0) {
                JSONArray content = new JSONArray().put(new JSONObject().put("type", "text").put("text", q));
                for (int i = 0; i < images.length(); i++) content.put(images.get(i));
                msgs.put(new JSONObject().put("role", "user").put("content", content));
            } else {
                msgs.put(new JSONObject().put("role", "user").put("content", q));
            }
            for (String model : images.length() > 0 ? VISION : TEXT) {
                String body = new JSONObject().put("model", model).put("messages", msgs)
                        .put("temperature", 0.7).put("max_tokens", 4096).toString();
                for (String k : ring) {
                    try {
                        String json = poster.post(k, body);
                        JSONArray ch = new JSONObject(json).optJSONArray("choices");
                        if (ch == null || ch.length() == 0) break;
                        JSONObject msg = ch.getJSONObject(0).optJSONObject("message");
                        String ans = msg == null ? "" : msg.optString("content", "");
                        ans = ans.replaceAll("(?s)<think>.*?</think>", "").trim();
                        if (ans.isEmpty()) break;
                        goodKey = k;
                        return ans;
                    } catch (java.net.UnknownHostException | java.net.ConnectException e) {
                        return null;   // sin internet: no tiene caso probar otra clave ni otro modelo
                    } catch (Gemini.HttpError e) {
                        // 429: esa clave se agotó. 401/403: clave mala. Con la siguiente clave.
                        if (e.code == 429 || e.code == 401 || e.code == 403) continue;
                        break;   // otro error: ese modelo no está; el siguiente modelo
                    } catch (Exception ignored) {
                        break;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Una frase corta la primera vez del día, para que sepas por qué responde distinto. */
    static String note() {
        long now = System.currentTimeMillis();
        if (now - toldAt < 20 * 60 * 60 * 1000L) return "";
        toldAt = now;
        return "Gemini llegó a su límite, así que te respondo con el respaldo gratis. ";
    }

    /** Prueba la clave con una pregunta mínima. */
    static synchronized boolean test(String k) {
        String old = key;
        List<String> oldKeys = keys;
        key = GeminiKeys.clean(k);
        keys = new java.util.ArrayList<>();
        try {
            return ask("Responde en una palabra.", null, "Di hola.", null) != null;
        } finally {
            key = old;
            keys = oldKeys;
        }
    }

    private static String post(String k, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(URL_CHAT).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(45000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        c.setRequestProperty("Authorization", "Bearer " + k);
        c.setRequestProperty("User-Agent", "Jueves-Android");
        byte[] data = body.getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(data.length);
        try {
            try (OutputStream out = c.getOutputStream()) {
                out.write(data);
            }
            int code = c.getResponseCode();
            if (code / 100 != 2) throw new Gemini.HttpError(code, "");
            try (java.io.InputStream in = c.getInputStream()) {
                java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                return b.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }
}
