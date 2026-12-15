package com.jueves.asistente;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Las voces de Gemini (Charon, Kore, Puck…): Gemini convierte el texto en audio con tu clave gratis.
 *
 * Suenan muy naturales, pero el plan gratis da pocas por día. Cuando se acaban (error 429 en todas
 * tus claves) o no hay internet, Jueves sigue sola con la voz de respaldo (Piper o la del teléfono).
 * Las muestras de cada voz se guardan en el teléfono, así cada una gasta cupo una sola vez.
 */
final class GeminiVoice {

    private static final String TAG = "JuevesVoz";
    static final String KEY = "gemini_voice";
    /** Hasta cuándo no se intenta (se acabó el cupo). */
    static final String KEY_REST = "gemini_voice_rest";

    /** Modelos de texto a voz, del más nuevo al más viejo: si uno no existe (404) se prueba el siguiente. */
    static final String[] MODELS = {"gemini-2.5-flash-preview-tts", "gemini-3.1-flash-tts-preview",
            "gemini-2.5-pro-preview-tts"};

    /** {nombre, cómo suena, "m" o "f" (más grave o más aguda)}. */
    static final String[][] VOICES = {
            {"Charon", "Informativa y serena", "m"}, {"Kore", "Firme y segura", "f"},
            {"Puck", "Alegre y con energía", "m"}, {"Aoede", "Fresca y ligera", "f"},
            {"Fenrir", "Entusiasta", "m"}, {"Orus", "Firme y profunda", "m"},
            {"Zephyr", "Brillante", "f"}, {"Leda", "Juvenil", "f"},
            {"Algenib", "Rasposa", "m"}, {"Iapetus", "Clara", "m"},
            {"Callirrhoe", "Tranquila", "f"}, {"Autonoe", "Luminosa", "f"},
            {"Enceladus", "Suave, con aire", "m"}, {"Umbriel", "Relajada", "m"},
            {"Algieba", "Suave", "m"}, {"Despina", "Fluida", "f"},
            {"Erinome", "Nítida", "f"}, {"Laomedeia", "Animada", "f"},
            {"Achernar", "Delicada", "f"}, {"Alnilam", "Firme", "m"},
            {"Schedar", "Pareja", "m"}, {"Gacrux", "Madura", "f"},
            {"Pulcherrima", "Directa", "f"}, {"Achird", "Amistosa", "m"},
            {"Zubenelgenubi", "Casual", "m"}, {"Vindemiatrix", "Amable", "f"},
            {"Sadachbia", "Vivaz", "m"}, {"Sadaltager", "Sabia", "m"},
            {"Sulafat", "Cálida", "f"}, {"Rasalgethi", "Informativa", "m"},
    };

    interface Listener {
        void onBeat();

        void onDone();

        /** No pudo (sin cupo, sin internet, sin clave): quien la llamó usa la voz de respaldo. */
        void onError();
    }

    /** Quién pide el audio a internet (las pruebas lo cambian). Devuelve el JSON de Gemini. */
    interface Poster {
        String post(String model, String key, String body) throws Exception;
    }

    static Poster poster = GeminiVoice::post;

    private static final Handler main = new Handler(Looper.getMainLooper());
    /** Las últimas frases dichas, ya en audio: repetir un saludo no gasta cupo. */
    private static final Map<String, byte[]> cache = new LinkedHashMap<String, byte[]>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> e) {
            return size() > 24;
        }
    };

    private static volatile Talk current;

    private GeminiVoice() {
    }

    static String chosen(Context c) {
        String v = Prefs.get(c, KEY, "");
        return find(v) != null ? v : "";
    }

    static void choose(Context c, String name) {
        Prefs.set(c, KEY, name == null ? "" : name);
        Prefs.set(c, KEY_REST, "");
    }

    static String[] find(String name) {
        if (name == null || name.isEmpty()) return null;
        for (String[] v : VOICES) if (v[0].equalsIgnoreCase(name)) return v;
        return null;
    }

    /** Si está descansando porque se acabó el cupo. */
    static boolean resting(Context c) {
        try {
            return System.currentTimeMillis() < Long.parseLong(Prefs.get(c, KEY_REST, "0"));
        } catch (Exception e) {
            return false;
        }
    }

    static boolean speaking() {
        Talk t = current;
        return t != null && !t.stopped;
    }

    static boolean playing() {
        Talk t = current;
        return t != null && !t.stopped && t.played;
    }

    static void stop() {
        Talk t = current;
        current = null;
        if (t != null) t.stop();
    }

    /** Silenciar Jueves es silencio total: no suena nada, ni las muestras de voz. Avisa "terminó" enseguida. */
    private static boolean hushed(Context c, Listener l) {
        if (!Mute.on(c)) return false;
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> { if (l != null) l.onDone(); });
        return true;
    }

    /** Dice el texto con la voz de Gemini elegida. Devuelve false si no corresponde (sin voz, sin clave, sin cupo). */
    static boolean speak(Context c, String text, Listener l) {
        if (hushed(c, l)) return true;
        String voice = chosen(c);
        if (voice.isEmpty() || text == null || text.trim().isEmpty()) return false;
        if (GeminiKeys.all(c).isEmpty() || resting(c)) return false;
        return start(c, voice, accented(c, text), null, l);
    }

    /**
     * Voz + acento: si además elegiste un acento (las voces sin internet de Argentina, México o
     * España), a Gemini se le pide que lea con ese acento. El personaje (tono y velocidad) se
     * aplica al reproducir, así voz, acento y personaje siempre se juntan.
     */
    static String accented(Context c, String text) {
        String a = accentOf(NeuralVoice.wanted(c));
        return a.isEmpty() ? text : "Lee esto en español " + a + ", tal cual, sin agregar nada: " + text;
    }

    static String accentOf(String piperId) {
        if (piperId == null) return "";
        if (piperId.contains("es_AR")) return "con acento argentino";
        if (piperId.contains("es_MX")) return "con acento mexicano";
        if (piperId.contains("es_ES")) return "con acento de España";
        return "";
    }

    /** La muestra de una voz en Ajustes: se guarda en el teléfono y la segunda vez suena sin gastar cupo. */
    static boolean sample(Context c, String voice, Listener l) {
        if (hushed(c, l)) return true;
        if (find(voice) == null) return false;
        File f = sampleFile(c, voice);
        String text = "Hola, soy Jueves. Así sueno con la voz " + voice + ". ¿En qué te ayudo?";
        if (!f.isFile() && GeminiKeys.all(c).isEmpty()) return false;
        return start(c, voice, text, f, l);
    }

    static File sampleFile(Context c, String voice) {
        File d = new File(c.getFilesDir(), "voces-gemini");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return new File(d, voice + ".pcm");
    }

    private static boolean start(Context c, String voice, String text, File keep, Listener l) {
        stop();
        Talk t = new Talk(c.getApplicationContext(), voice, text.trim(), keep, l);
        current = t;
        new Thread(t::run, "jueves-voz-gemini").start();
        return true;
    }

    // ------------------------------------------------------------------ pedir el audio

    /** Lo que se manda: solo el texto y el nombre de la voz. */
    static String body(String text, String voice) throws Exception {
        JSONObject voiceCfg = new JSONObject().put("prebuiltVoiceConfig", new JSONObject().put("voiceName", voice));
        return new JSONObject()
                .put("contents", new JSONArray().put(new JSONObject()
                        .put("parts", new JSONArray().put(new JSONObject().put("text", text)))))
                .put("generationConfig", new JSONObject()
                        .put("responseModalities", new JSONArray().put("AUDIO"))
                        .put("speechConfig", new JSONObject().put("voiceConfig", voiceCfg)))
                .toString();
    }

    /** Saca el audio (PCM de 16 bits) y su frecuencia de la respuesta. Devuelve {rate} en out[0]. */
    static byte[] parse(String json, int[] rateOut) throws Exception {
        JSONObject r = new JSONObject(json);
        JSONArray parts = r.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts");
        for (int i = 0; i < parts.length(); i++) {
            JSONObject in = parts.getJSONObject(i).optJSONObject("inlineData");
            if (in == null) continue;
            String mime = in.optString("mimeType", "");
            int rate = 24000;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("rate=(\\d+)").matcher(mime);
            if (m.find()) rate = Integer.parseInt(m.group(1));
            byte[] pcm = Base64.decode(in.getString("data"), Base64.DEFAULT);
            // Si viene como WAV, se salta la cabecera.
            if (pcm.length > 44 && pcm[0] == 'R' && pcm[1] == 'I' && pcm[2] == 'F' && pcm[3] == 'F') {
                rate = (pcm[24] & 0xFF) | (pcm[25] & 0xFF) << 8 | (pcm[26] & 0xFF) << 16 | (pcm[27] & 0xFF) << 24;
                byte[] raw = new byte[pcm.length - 44];
                System.arraycopy(pcm, 44, raw, 0, raw.length);
                pcm = raw;
            }
            rateOut[0] = rate;
            return pcm;
        }
        throw new Exception("Gemini no mandó audio");
    }

    static final class HttpError extends Exception {
        final int code;
        final String body;

        HttpError(int code, String body) {
            super("HTTP " + code);
            this.code = code;
            this.body = body == null ? "" : body;
        }
    }

    private static String post(String model, String key, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("https://generativelanguage.googleapis.com/v1beta/models/"
                + model + ":generateContent").openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("x-goog-api-key", key);
        try (OutputStream o = c.getOutputStream()) {
            o.write(body.getBytes(StandardCharsets.UTF_8));
        }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        if (in != null) {
            byte[] chunk = new byte[16384];
            int n;
            while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
            in.close();
        }
        c.disconnect();
        String s = buf.toString("UTF-8");
        if (code >= 400) throw new HttpError(code, s);
        return s;
    }

    /**
     * Pide el audio probando tus claves y los modelos. Si todas las claves dicen 429, Jueves deja
     * descansar la voz de Gemini un rato (o hasta mañana si es el límite del día).
     */
    static byte[] fetch(Context c, String voice, String text, int[] rate) throws Exception {
        String body = body(text, voice);
        List<String> keys = Gemini.keysFor(Prefs.get(c, Prefs.KEY_GEMINI, ""));
        boolean daily = false, busy = false;
        Exception last = null;
        for (String key : keys) {
            if (key.isEmpty()) continue;
            for (String model : MODELS) {
                try {
                    return parse(poster.post(model, key, body), rate);
                } catch (HttpError e) {
                    last = e;
                    if (e.code == 404 || e.code == 400 && e.body.contains("not found")) continue;   // otro modelo
                    if (e.code == 429) {
                        String b = e.body.toLowerCase(java.util.Locale.ROOT);
                        if (b.contains("perday") || b.contains("per day") || b.contains("per_day")) daily = true;
                        else busy = true;
                    }
                    break;   // esta clave no sirve ahora: la siguiente
                }
            }
        }
        if (daily || busy) {
            // Sin cupo: descansa hasta mañana (límite del día) o un par de minutos (límite por minuto).
            long until;
            if (daily && !busy) {
                java.util.Calendar cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("America/Los_Angeles"));
                cal.add(java.util.Calendar.DAY_OF_YEAR, 1);
                cal.set(java.util.Calendar.HOUR_OF_DAY, 0);
                cal.set(java.util.Calendar.MINUTE, 5);
                until = cal.getTimeInMillis();
            } else {
                until = System.currentTimeMillis() + 2 * 60_000L;
            }
            Prefs.set(c, KEY_REST, String.valueOf(until));
        }
        throw last != null ? last : new Exception("Sin clave de Gemini");
    }

    /** Hasta cuándo descansa, en palabras («hasta mañana», «un par de minutos»), o "" si no. */
    static String restText(Context c) {
        if (!resting(c)) return "";
        long left = Long.parseLong(Prefs.get(c, KEY_REST, "0")) - System.currentTimeMillis();
        return left > 30 * 60_000L ? "sin cupo hasta mañana" : "sin cupo por unos minutos";
    }

    // ------------------------------------------------------------------ tocar

    private static final class Talk {
        final Context c;
        final String voice, text;
        final File keep;
        final Listener l;
        volatile boolean stopped, played;
        volatile AudioTrack track;
        private boolean finished;

        final float speed, pitch;

        Talk(Context c, String voice, String text, File keep, Listener l) {
            this.speed = Math.max(0.5f, Math.min(2f, Voices.speed(c)));
            this.pitch = Math.max(0.5f, Math.min(2f, Voices.pitch(c)));
            this.c = c;
            this.voice = voice;
            this.text = text;
            this.keep = keep;
            this.l = l;
        }

        void stop() {
            stopped = true;
            AudioTrack t = track;
            if (t != null) {
                try {
                    t.pause();
                    t.flush();
                } catch (Throwable ignored) {
                }
            }
        }

        void run() {
            byte[] pcm = null;
            int[] rate = {24000};
            String id = voice + "|" + text;
            try {
                if (keep != null && keep.isFile()) {
                    pcm = readAll(keep);
                } else {
                    synchronized (cache) {
                        pcm = cache.get(id);
                    }
                }
                if (pcm == null) {
                    pcm = fetch(c, voice, text, rate);
                    if (keep != null) write(keep, pcm);
                    else synchronized (cache) {
                        cache.put(id, pcm);
                    }
                }
            } catch (Throwable e) {
                Log.w(TAG, "La voz de Gemini no pudo: " + e.getMessage());
                finish(true);
                return;
            }
            if (stopped) {
                finish(false);
                return;
            }
            play(pcm, rate[0]);
        }

        private void play(byte[] pcm, int rate) {
            AudioTrack t = null;
            long frames = 0;
            boolean bad = false;
            try {
                int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                t = new AudioTrack.Builder()
                        .setAudioAttributes(Speaker.attributes(c))
                        .setAudioFormat(new AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(rate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(Math.max(min, rate / 5 * 2))
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build();
                track = t;
                if (stopped) return;
                // El personaje (ardilla, gigante, robot...) también con la voz de Gemini.
                if (Math.abs(speed - 1f) > 0.01f || Math.abs(pitch - 1f) > 0.01f) {
                    try {
                        t.setPlaybackParams(new android.media.PlaybackParams().setSpeed(speed).setPitch(pitch));
                    } catch (Throwable e) {
                        Log.w(TAG, "Este teléfono no cambia el tono de la voz de Gemini: " + e.getMessage());
                    }
                }
                t.play();
                int chunk = rate / 10 * 2;   // de a 0,1 segundos, para que el núcleo se mueva con la voz
                for (int off = 0; off < pcm.length && !stopped; off += chunk) {
                    int n = Math.min(chunk, pcm.length - off) & ~1;
                    if (n <= 0) break;
                    long sum = 0;
                    for (int i = off; i + 1 < off + n; i += 8) sum += Math.abs((short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8)));
                    if (sum / (n / 8f + 1) > 900) main.post(l::onBeat);
                    t.write(pcm, off, n, AudioTrack.WRITE_BLOCKING);
                    frames += n / 2;
                    played = true;
                }
                long until = System.currentTimeMillis() + 3000;
                while (!stopped && t.getPlaybackHeadPosition() < frames - rate / 50
                        && System.currentTimeMillis() < until) {
                    //noinspection BusyWait
                    Thread.sleep(30);
                }
            } catch (Throwable e) {
                Log.w(TAG, "No se pudo tocar la voz de Gemini", e);
                bad = frames == 0;
            } finally {
                if (t != null) {
                    try {
                        t.stop();
                    } catch (Throwable ignored) {
                    }
                    t.release();
                }
                track = null;
                finish(bad);
            }
        }

        private synchronized void finish(boolean failed) {
            if (finished) return;
            finished = true;
            if (current == this) current = null;
            if (stopped) return;
            final boolean err = failed && !played;
            main.post(() -> {
                if (err) l.onError();
                else l.onDone();
            });
        }
    }

    private static byte[] readAll(File f) throws Exception {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] chunk = new byte[16384];
            int n;
            while ((n = in.read(chunk)) > 0) b.write(chunk, 0, n);
            return b.toByteArray();
        }
    }

    private static void write(File f, byte[] data) {
        try (OutputStream o = new FileOutputStream(f)) {
            o.write(data);
        } catch (Exception e) {
            Log.w(TAG, "No pude guardar la muestra", e);
        }
    }
}
