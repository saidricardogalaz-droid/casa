package com.jueves.asistente;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * La API de Tuya para desarrolladores. Se usa para dos cosas:
 * 1) bajar la lista de tus equipos con su clave local (una sola vez), y
 * 2) como respaldo, prenderlos o apagarlos por internet si no responden por el wifi.
 *
 * Necesita el "Access ID" y "Access Secret" de un proyecto gratis en
 * iot.tuya.com, con tu cuenta de la app Tuya / Smart Life enlazada. Esas
 * claves se guardan solo en el teléfono.
 */
final class TuyaCloud {

    static final String[][] REGIONS = {
            {"us", "América (oeste)", "openapi.tuyaus.com"},
            {"ueaz", "América (este)", "openapi-ueaz.tuyaus.com"},
            {"eu", "Europa", "openapi.tuyaeu.com"},
            {"weaz", "Europa (oeste)", "openapi-weaz.tuyaeu.com"},
            {"in", "India", "openapi.tuyain.com"},
            {"sg", "Singapur", "openapi-sg.iotbing.com"},
            {"cn", "China", "openapi.tuyacn.com"},
    };

    private final String host, id, secret;
    private String token;

    TuyaCloud(String region, String accessId, String accessSecret) {
        String h = REGIONS[0][2];
        for (String[] r : REGIONS) if (r[0].equals(region)) h = r[2];
        host = h;
        id = accessId.trim();
        secret = accessSecret.trim();
    }

    // ------------------------------------------------------------ firma

    static String sha256Hex(String s) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder b = new StringBuilder();
        for (byte x : d) b.append(String.format(Locale.ROOT, "%02x", x));
        return b.toString();
    }

    static String sign(String secret, String payload) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] d = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        StringBuilder b = new StringBuilder();
        for (byte x : d) b.append(String.format(Locale.ROOT, "%02X", x));
        return b.toString();
    }

    /** Lo que se firma, igual que lo pide Tuya. path incluye la consulta ordenada. */
    static String stringToSign(String method, String body, String contentType, String path) throws Exception {
        String headers = contentType == null ? "" : "Content-type:" + contentType + "\n";
        return method + "\n" + sha256Hex(body == null ? "" : body) + "\n" + headers + "\n" + path;
    }

    private JSONObject call(String method, String path, TreeMap<String, String> query, String body, boolean retry)
            throws Exception {
        StringBuilder full = new StringBuilder(path);
        if (query != null && !query.isEmpty()) {
            full.append('?');
            boolean first = true;
            for (String k : query.keySet()) {
                if (!first) full.append('&');
                first = false;
                full.append(k).append('=').append(query.get(k));
            }
        }
        String signPath = full.toString();
        String contentType = "POST".equals(method) ? "application/json" : null;
        long t = System.currentTimeMillis();
        String payload = id + (token == null ? "" : token) + t + stringToSign(method, body, contentType, signPath);
        HttpURLConnection c = (HttpURLConnection) new URL("https://" + host + encodePath(signPath)).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(12000);
        c.setRequestMethod(method);
        c.setRequestProperty("client_id", id);
        c.setRequestProperty("sign", sign(secret, payload));
        c.setRequestProperty("t", String.valueOf(t));
        c.setRequestProperty("sign_method", "HMAC-SHA256");
        if (token == null) c.setRequestProperty("secret", secret);
        else c.setRequestProperty("access_token", token);
        if (contentType != null) {
            c.setRequestProperty("Content-type", contentType);
            c.setRequestProperty("Signature-Headers", "Content-type");
            c.setDoOutput(true);
            try (OutputStream o = c.getOutputStream()) {
                o.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        if (in != null) {
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) buf.write(b, 0, n);
            in.close();
        }
        String text = buf.toString("UTF-8");
        JSONObject j = new JSONObject(text.isEmpty() ? "{}" : text);
        if (!retry && text.contains("token invalid")) {
            token = null;
            login();
            return call(method, path, query, body, true);
        }
        return j;
    }

    private static String encodePath(String p) {
        return p.replace(" ", "%20").replace(",", "%2C");
    }

    /** Pide el permiso de uso. Tira un error con el mensaje de Tuya si falla. */
    void login() throws Exception {
        token = null;
        TreeMap<String, String> q = new TreeMap<>();
        q.put("grant_type", "1");
        JSONObject j = call("GET", "/v1.0/token", q, null, true);
        if (!j.optBoolean("success")) throw new Exception(explain(j));
        token = j.getJSONObject("result").getString("access_token");
    }

    static String explain(JSONObject j) {
        int code = j.optInt("code");
        String msg = j.optString("msg", "");
        if (code == 1004 || msg.contains("sign invalid")) return "El Access Secret no coincide.";
        if (code == 1005 || msg.contains("clientId is invalid")) return "El Access ID no existe en esa región.";
        if (code == 1010 || msg.contains("token")) return "Tuya no aceptó el permiso. Revisa el Access ID y la región.";
        if (code == 28841105 || msg.contains("No permission") || msg.contains("permission deny"))
            return "Tu proyecto de Tuya no tiene permiso para esto. Revisa que la cuenta de la app esté enlazada y que el servicio IoT Core esté activo.";
        if (code == 1106) return "Tu proyecto de Tuya no tiene permiso para ese equipo. Revisa que la cuenta de la app esté enlazada.";
        return msg.isEmpty() ? "Tuya respondió con un error (" + code + ")." : "Tuya dice: " + msg;
    }

    /** Todos los equipos de las cuentas enlazadas, con su clave local. */
    List<JSONObject> devices() throws Exception {
        if (token == null) login();
        List<JSONObject> out = new ArrayList<>();
        TreeMap<String, String> q = new TreeMap<>();
        q.put("size", "50");
        for (int page = 0; page < 10; page++) {
            JSONObject j = call("GET", "/v1.0/iot-01/associated-users/devices", q, null, false);
            if (!j.optBoolean("success")) throw new Exception(explain(j));
            JSONObject r = j.getJSONObject("result");
            JSONArray list = r.optJSONArray("devices");
            if (list == null) list = r.optJSONArray("list");
            if (list != null) for (int i = 0; i < list.length(); i++) out.add(list.getJSONObject(i));
            if (!r.optBoolean("has_more") || r.optString("last_row_key", "").isEmpty()) break;
            q.put("last_row_key", URLEncoder.encode(r.getString("last_row_key"), "UTF-8"));
        }
        return out;
    }

    /** Qué número (dp) tiene cada función del equipo, para hablarle por el wifi. */
    JSONObject specifications(String deviceId) throws Exception {
        if (token == null) login();
        JSONObject j = call("GET", "/v1.1/devices/" + deviceId + "/specifications", null, null, false);
        if (!j.optBoolean("success")) throw new Exception(explain(j));
        return j.getJSONObject("result");
    }

    /** Manda órdenes por internet: [{"code":"switch_led","value":true}, ...]. */
    void send(String deviceId, JSONArray commands) throws Exception {
        if (token == null) login();
        String body = new JSONObject().put("commands", commands).toString();
        JSONObject j = call("POST", "/v1.0/iot-03/devices/" + deviceId + "/commands", null, body, false);
        if (!j.optBoolean("success")) throw new Exception(explain(j));
    }
}
