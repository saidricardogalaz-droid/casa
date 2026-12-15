package com.jueves.asistente;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Voces neuronales (Piper) que corren dentro del teléfono, sin internet y sin límite.
 *
 * Se bajan una vez desde las publicaciones de sherpa-onnx en GitHub (solo se pide el archivo;
 * no se manda nada tuyo) y quedan guardadas en la app. Hablan con sherpa-onnx (Apache 2.0).
 * Si algo falla, Jueves vuelve a la voz del teléfono sin que lo notes.
 */
final class NeuralVoice {

    private static final String TAG = "JuevesVoz";
    static final String KEY = "neural_voice";
    private static final String BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/";

    static final class V {
        final String id, title, sub;
        final int mb, speakers;

        V(String id, String title, String sub, int mb, int speakers) {
            this.id = id;
            this.title = title;
            this.sub = sub;
            this.mb = mb;
            this.speakers = speakers;
        }
    }

    /** Las voces en español que se pueden bajar. La primera es la más natural. */
    static final V[] ALL = {
            new V("vits-piper-es_AR-daniela-high", "Argentina", "La más natural, para teléfonos rápidos", 116, 1),
            new V("vits-piper-es_MX-claude-high", "México", "Muy natural y más liviana", 67, 1),
            new V("vits-piper-es_MX-ald-medium", "México, otra voz", "Natural", 67, 1),
            new V("vits-piper-es_ES-davefx-medium", "España", "Natural", 67, 1),
            new V("vits-piper-es_ES-sharvard-medium", "España, otra voz", "Natural", 80, 2),
    };

    static V find(String id) {
        for (V v : ALL) if (v.id.equals(id)) return v;
        return null;
    }

    /** Solo en teléfonos de 64 bits (casi todos los de los últimos años). */
    static boolean supported() {
        for (String abi : Build.SUPPORTED_ABIS) if ("arm64-v8a".equals(abi)) return true;
        return false;
    }

    static File dir(Context c, String id) {
        return new File(new File(c.getFilesDir(), "piper"), id);
    }

    private static File modelFile(File d) {
        File[] fs = d.listFiles();
        if (fs == null) return null;
        for (File f : fs) if (f.getName().endsWith(".onnx")) return f;
        return null;
    }

    static boolean installed(Context c, String id) {
        File d = dir(c, id);
        return new File(d, "tokens.txt").isFile() && new File(d, "espeak-ng-data").isDirectory() && modelFile(d) != null;
    }

    /** La voz neuronal elegida, o "" si usa la del teléfono (o si el idioma no es español). */
    static String chosen(Context c) {
        if (!supported() || !Lang.active(c).isSpanish()) return "";
        String id = Prefs.get(c, KEY, "");
        return !id.isEmpty() && find(id) != null && installed(c, id) ? id : "";
    }

    /** El acento elegido aunque no esté descargado (la voz de Gemini lo usa para leer con ese acento). */
    static String wanted(Context c) {
        if (!Lang.active(c).isSpanish()) return "";
        String id = Prefs.get(c, KEY, "");
        return find(id) != null ? id : "";
    }

    static void choose(Context c, String id) {
        Prefs.set(c, KEY, id == null ? "" : id);
    }

    static void delete(Context c, String id) {
        if (id.equals(Prefs.get(c, KEY, ""))) choose(c, "");
        synchronized (LOCK) {
            if (id.equals(engineId)) release();
        }
        deleteTree(dir(c, id));
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    // ------------------------------------------------------------------ descarga

    interface Progress {
        void at(int percent);

        void done(String error);   // null: quedó lista
    }

    static volatile String downloading = "";
    private static volatile boolean cancelDownload;

    static void cancelDownload() {
        cancelDownload = true;
    }

    /** Baja y desempaca una voz en segundo plano. El avance y el final llegan en el hilo principal. */
    static void download(Context ctx, V v, Progress p) {
        final Context c = ctx.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        if (!downloading.isEmpty()) {
            main.post(() -> p.done("Ya estoy bajando otra voz. Espera que termine."));
            return;
        }
        long need = (long) (v.mb * 1.4 + 80) * 1_000_000L;   // modelo desempacado + datos de pronunciación
        if (c.getFilesDir().getUsableSpace() < need) {
            main.post(() -> p.done("No hay espacio: necesito unos " + need / 1_000_000L + " MB libres en el teléfono."));
            return;
        }
        downloading = v.id;
        cancelDownload = false;
        new Thread(() -> {
            String error = null;
            File base = new File(c.getFilesDir(), "piper");
            //noinspection ResultOfMethodCallIgnored
            base.mkdirs();
            File tmp = new File(base, v.id + ".bajando");
            File part = new File(base, v.id + ".tar.bz2.part");
            deleteTree(tmp);
            // Que el teléfono no se duerma a mitad de la descarga (con la pantalla apagada se cortaba).
            android.os.PowerManager.WakeLock wl = null;
            android.net.wifi.WifiManager.WifiLock wifi = null;
            try {
                android.os.PowerManager pm = c.getSystemService(android.os.PowerManager.class);
                if (pm != null) {
                    wl = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "jueves:voz");
                    wl.acquire(30 * 60_000L);
                }
                android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) c.getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    wifi = wm.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "jueves:voz");
                    wifi.acquire();
                }
            } catch (Throwable ignored) {
            }
            try {
                fetchArchive(v, part, pct -> main.post(() -> p.at(pct)));
                main.post(() -> p.at(PREPARING));
                unpack(part, tmp);
                File done = dir(c, v.id);
                deleteTree(done);
                if (!tmp.renameTo(done) || !installed(c, v.id)) throw new IOException("la voz quedó incompleta");
                //noinspection ResultOfMethodCallIgnored
                part.delete();
            } catch (Throwable t) {
                Log.w(TAG, "No se pudo bajar " + v.id, t);
                deleteTree(tmp);
                if (cancelDownload || t instanceof IOException && "archivo dañado".equals(t.getMessage())) {
                    //noinspection ResultOfMethodCallIgnored
                    part.delete();
                }
                error = cancelDownload ? "Cancelada."
                        : t instanceof OutOfMemoryError ? "Al teléfono no le alcanzó la memoria para preparar esa voz. Prueba con una más liviana."
                        : t instanceof java.net.UnknownHostException || t instanceof java.net.SocketTimeoutException
                        || t instanceof java.net.SocketException
                        ? "No hay internet o se cortó. Toca Bajar de nuevo y sigue desde donde quedó."
                        : "archivo dañado".equals(t.getMessage()) ? "El archivo llegó dañado. Toca Bajar para intentarlo de nuevo."
                        : "No pude bajarla (" + t.getMessage() + "). Toca Bajar de nuevo y sigue desde donde quedó.";
            } finally {
                downloading = "";
                try {
                    if (wl != null && wl.isHeld()) wl.release();
                    if (wifi != null && wifi.isHeld()) wifi.release();
                } catch (Throwable ignored) {
                }
            }
            final String err = error;
            main.post(() -> p.done(err));
        }, "jueves-voz-baja").start();
    }

    /** El avance que significa «ya bajó, ahora la estoy preparando». */
    static final int PREPARING = 100;

    interface Percent {
        void at(int pct);
    }

    /**
     * Baja el archivo a disco. Si se corta, reintenta solo y sigue desde donde quedó (no empieza
     * de cero); si lo cancelas o vuelves a tocar Bajar más tarde, también retoma.
     */
    static void fetchArchive(V v, File part, Percent p) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < 6; attempt++) {
            if (cancelDownload) throw new IOException("cancelado");
            HttpURLConnection con = null;
            try {
                long have = part.isFile() ? part.length() : 0;
                con = (HttpURLConnection) new URL(BASE + v.id + ".tar.bz2").openConnection();
                con.setConnectTimeout(15000);
                con.setReadTimeout(30000);
                con.setInstanceFollowRedirects(true);
                if (have > 0) con.setRequestProperty("Range", "bytes=" + have + "-");
                int code = con.getResponseCode();
                if (code == 416) return;                       // ya estaba entera
                if (code != 200 && code != 206) throw new IOException("respuesta " + code);
                boolean append = code == 206;
                if (!append) have = 0;
                long len = con.getContentLengthLong();
                final long total = len > 0 ? have + len : v.mb * 1_000_000L;
                long read = have;
                int shown = -1;
                byte[] buf = new byte[1 << 16];
                try (InputStream in = new BufferedInputStream(con.getInputStream(), 1 << 16);
                     OutputStream out = new FileOutputStream(part, append)) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (cancelDownload) throw new IOException("cancelado");
                        out.write(buf, 0, n);
                        read += n;
                        int pct = (int) Math.min(99, read * 100 / Math.max(1, total));
                        if (pct != shown) {
                            shown = pct;
                            p.at(pct);
                        }
                    }
                }
                if (len > 0 && read < total) throw new IOException("se cortó");
                return;
            } catch (IOException e) {
                if (cancelDownload) throw e;
                last = e;
                // Sin internet del todo no tiene sentido esperar mucho; si se cortó a la mitad, sí.
                if (e instanceof java.net.UnknownHostException && attempt >= 1) throw e;
                try {
                    Thread.sleep(1000L * (attempt + 1));
                } catch (InterruptedException ie) {
                    throw e;
                }
            } finally {
                if (con != null) con.disconnect();
            }
        }
        throw last != null ? last : new IOException("no se pudo");
    }

    /** Desempaca la voz en su carpeta (sin dejar salir nada de ella). */
    static void unpack(File archive, File tmp) throws IOException {
        String root = tmp.getCanonicalPath() + File.separator;
        //noinspection ResultOfMethodCallIgnored
        tmp.mkdirs();
        try (TarArchiveInputStream tar = new TarArchiveInputStream(new BZip2CompressorInputStream(
                new BufferedInputStream(new java.io.FileInputStream(archive), 1 << 16), true))) {
            TarArchiveEntry e;
            byte[] buf = new byte[1 << 16];
            boolean any = false;
            while ((e = tar.getNextTarEntry()) != null) {
                if (cancelDownload) throw new IOException("cancelado");
                String name = e.getName();
                // Saca la carpeta de arriba (vits-piper-.../) para que todo quede en la de la voz.
                int slash = name.indexOf('/');
                String inside = slash >= 0 ? name.substring(slash + 1) : name;
                if (inside.isEmpty()) continue;
                File out = new File(tmp, inside);
                if (!out.getCanonicalPath().startsWith(root)) continue;   // nada fuera de su carpeta
                if (e.isDirectory()) {
                    //noinspection ResultOfMethodCallIgnored
                    out.mkdirs();
                    continue;
                }
                if (!e.isFile()) continue;
                File parent = out.getParentFile();
                if (parent != null) //noinspection ResultOfMethodCallIgnored
                    parent.mkdirs();
                try (OutputStream os = new FileOutputStream(out)) {
                    int n;
                    while ((n = tar.read(buf)) > 0) os.write(buf, 0, n);
                }
                any = true;
            }
            if (!any) throw new IOException("archivo dañado");
        } catch (IOException e) {
            String m = e.getMessage() == null ? "" : e.getMessage();
            if (m.equals("cancelado") || m.equals("archivo dañado")) throw e;
            throw new IOException("archivo dañado");
        }
    }

    // ------------------------------------------------------------------ motor

    private static final Object LOCK = new Object();
    private static OfflineTts engine;
    private static String engineId = "";

    /** Carga la voz (unos segundos la primera vez). Se queda en memoria para que la siguiente frase salga al tiro. */
    private static OfflineTts engine(Context c, String id) {
        synchronized (LOCK) {
            if (engine != null && id.equals(engineId)) return engine;
            release();
            File d = dir(c, id);
            // Cargar una voz pesada sin memoria libre cerraba la app (el motor es nativo y no avisa):
            // mejor no cargarla y que hable la voz del teléfono.
            File m = modelFile(d);
            if (m == null || !enoughMemory(c, m.length())) throw new IllegalStateException("sin memoria para la voz");
            OfflineTtsVitsModelConfig vits = new OfflineTtsVitsModelConfig();
            vits.setModel(modelFile(d).getAbsolutePath());
            vits.setTokens(new File(d, "tokens.txt").getAbsolutePath());
            vits.setDataDir(new File(d, "espeak-ng-data").getAbsolutePath());
            vits.setLexicon("");
            vits.setDictDir("");
            vits.setNoiseScale(0.667f);
            vits.setNoiseScaleW(0.8f);
            vits.setLengthScale(1.0f);
            OfflineTtsModelConfig model = new OfflineTtsModelConfig();
            model.setVits(vits);
            model.setNumThreads(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2)));
            model.setDebug(false);
            model.setProvider("cpu");
            OfflineTtsConfig config = new OfflineTtsConfig();
            config.setModel(model);
            config.setMaxNumSentences(1);
            engine = new OfflineTts(null, config);
            engineId = id;
            return engine;
        }
    }

    /** Si hay memoria libre para cargar un modelo de ese tamaño (el motor usa unas 3 veces lo que pesa). */
    static boolean enoughMemory(Context c, long modelBytes) {
        try {
            android.app.ActivityManager am = c.getSystemService(android.app.ActivityManager.class);
            if (am == null) return true;
            android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return !mi.lowMemory && mi.availMem > modelBytes * 3 + 150_000_000L;
        } catch (Throwable t) {
            return true;
        }
    }

    /** Libera la voz de la memoria (al apagar Jueves). */
    static void release() {
        synchronized (LOCK) {
            if (engine != null) {
                try {
                    engine.release();
                } catch (Throwable ignored) {
                }
            }
            engine = null;
            engineId = "";
        }
    }

    /** La carga por adelantado, para que la primera respuesta no se demore. */
    static void warmUp(Context c) {
        final String id = chosen(c);
        if (id.isEmpty()) return;
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                engine(app, id);
            } catch (Throwable t) {
                Log.w(TAG, "No se pudo cargar la voz", t);
            }
        }, "jueves-voz-carga").start();
    }

    // ------------------------------------------------------------------ hablar

    interface Listener {
        void onBeat();          // va diciendo algo (para que el planeta y los ojos se muevan)

        void onDone();

        void onError();         // no pudo: quien la llamó usa la voz del teléfono

        /** Empezó a sonar la parte número i (solo con speakParts). */
        default void onPart(int i) {
        }
    }

    private static volatile Talker current;

    static boolean speaking() {
        Talker t = current;
        return t != null && !t.stopped;
    }

    /** Ya está sonando algo (no solo preparándose). */
    static boolean playing() {
        Talker t = current;
        return t != null && !t.stopped && t.played;
    }

    static void stop() {
        Talker t = current;
        current = null;
        if (t != null) t.stop();
    }

    /** Silenciar Jueves es silencio total: no suena nada, ni las muestras de voz. Avisa "terminó" enseguida. */
    private static boolean hushed(Context c, Listener l) {
        if (!Mute.on(c)) return false;
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> { if (l != null) l.onDone(); });
        return true;
    }

    /** Dice el texto con la voz elegida. Devuelve false si no hay voz neuronal (usa la del teléfono). */
    static boolean speak(Context c, String text, Listener l) {
        if (hushed(c, l)) return true;
        String id = chosen(c);
        if (id.isEmpty() || text == null || text.trim().isEmpty()) return false;
        stop();
        int sid = 0;
        V v = find(id);
        if (v != null && v.speakers > 1) sid = Math.max(0, Math.min(v.speakers - 1, Characters.current(c) % v.speakers));
        Talker t = new Talker(c.getApplicationContext(), id, text, sid, Voices.speed(c), Voices.pitch(c), l);
        current = t;
        t.start();
        return true;
    }

    /** Lee una lista de partes ya cortadas (por ejemplo las frases de «Leer en voz alta») y avisa cuál suena. */
    static boolean speakParts(Context c, List<String> parts, float speed, Listener l) {
        if (hushed(c, l)) return true;
        String id = chosen(c);
        if (id.isEmpty() || parts == null || parts.isEmpty()) return false;
        stop();
        Talker t = new Talker(c.getApplicationContext(), id, null, 0, Math.max(0.5f, Math.min(2.2f, speed)), Voices.pitch(c), l);
        t.list = parts;
        current = t;
        t.start();
        return true;
    }

    /** Corta en frases cortas: la primera suena al tiro mientras se preparan las demás. */
    static List<String> sentences(String text) {
        List<String> raw = new ArrayList<>();
        StringBuilder b = new StringBuilder();
        String t = text.replace('\r', ' ');
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            b.append(ch);
            boolean end = ch == '\n' || ((ch == '.' || ch == '!' || ch == '?' || ch == '…' || ch == ';')
                    && (i + 1 >= t.length() || Character.isWhitespace(t.charAt(i + 1))));
            if (end) {
                raw.add(b.toString().trim());
                b.setLength(0);
            }
        }
        raw.add(b.toString().trim());
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String s : raw) {
            if (s.replaceAll("[\\p{Punct}\\s…¡¿]", "").isEmpty()) continue;
            cur.append(cur.length() > 0 ? " " : "").append(s);
            // las frases muy cortas van con la siguiente, para que no suene entrecortado
            if (cur.length() >= 24 || out.isEmpty() && cur.length() >= 8) {
                out.add(cur.toString());
                cur.setLength(0);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        // las muy largas se parten en comas
        List<String> fin = new ArrayList<>();
        for (String s : out) {
            if (s.length() <= 220) {
                fin.add(s);
                continue;
            }
            StringBuilder p = new StringBuilder();
            for (String piece : s.split("(?<=,)\\s+")) {
                if (p.length() + piece.length() > 200 && p.length() > 0) {
                    fin.add(p.toString());
                    p.setLength(0);
                }
                p.append(p.length() > 0 ? " " : "").append(piece);
            }
            if (p.length() > 0) fin.add(p.toString());
        }
        return fin;
    }

    /** Un hilo prepara el audio frase por frase y otro lo va tocando, para que no haya silencios largos. */
    private static final class Talker {
        final Context c;
        final String id, text;
        final int sid;
        final float speed, pitch;
        final Listener l;
        final Handler main = new Handler(Looper.getMainLooper());
        final LinkedBlockingQueue<float[]> queue = new LinkedBlockingQueue<>();
        final LinkedBlockingQueue<Integer> marks = new LinkedBlockingQueue<>();
        List<String> list;   // partes ya cortadas; si es null corta el texto en frases
        volatile boolean stopped, producing = true, failed, playStarted, played;
        volatile AudioTrack track;
        static final float[] END = new float[0];

        Talker(Context c, String id, String text, int sid, float speed, float pitch, Listener l) {
            this.c = c;
            this.pitch = pitch;
            this.id = id;
            this.text = text;
            this.sid = sid;
            this.speed = speed;
            this.l = l;
        }

        void start() {
            new Thread(this::produce, "jueves-voz-genera").start();
        }

        void stop() {
            stopped = true;
            queue.offer(END);
            AudioTrack t = track;
            if (t != null) {
                try {
                    t.pause();
                    t.flush();
                } catch (Throwable ignored) {
                }
            }
        }

        private void produce() {
            int rate;
            try {
                OfflineTts tts = engine(c, id);
                rate = tts.sampleRate();
                boolean first = true;
                List<String> todo = list != null ? list : sentences(text);
                for (int k = 0; k < todo.size(); k++) {
                    String s = todo.get(k);
                    if (stopped) break;
                    if (s == null || s.trim().isEmpty()) continue;
                    GeneratedAudio a;
                    synchronized (LOCK) {
                        // Si mientras tanto cambiaron o borraron la voz, esta ya no existe: no se toca.
                        if (tts != engine) break;
                        a = tts.generate(s, sid, speed);
                    }
                    float[] samples = a.getSamples();
                    if (samples == null || samples.length == 0) continue;
                    if (first) {
                        first = false;
                        final int r = rate;
                        playStarted = true;
                        new Thread(() -> play(r), "jueves-voz-toca").start();
                    }
                    marks.offer(list != null ? k : -1);
                    queue.offer(samples);
                }
                if (first && !stopped) {   // no salió nada
                    failed = true;
                    finish();
                    return;
                }
            } catch (Throwable t) {
                Log.w(TAG, "La voz falló", t);
                failed = true;
                if (!playStarted) {
                    finish();
                    return;
                }
            } finally {
                producing = false;
                queue.offer(END);
            }
        }

        private void play(int rate) {
            AudioTrack t = null;
            long frames = 0;
            try {
                int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT);
                t = new AudioTrack.Builder()
                        .setAudioAttributes(Speaker.attributes(c))
                        .setAudioFormat(new AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                                .setSampleRate(rate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(Math.max(min, rate / 5 * 4))
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build();
                track = t;
                if (stopped) return;
                // El tono del estilo (Grave, Ardilla, Robot…) también vale para estas voces.
                if (Math.abs(pitch - 1f) > 0.03f) {
                    try {
                        t.setPlaybackParams(new android.media.PlaybackParams().setPitch(pitch).setSpeed(1f));
                    } catch (Exception e) {
                        Log.w(TAG, "Este teléfono no cambia el tono", e);
                    }
                }
                t.play();
                int chunk = rate / 10;   // de a 0,1 segundos, para que el latido vaya con la voz
                while (!stopped) {
                    float[] s = queue.poll(20, TimeUnit.SECONDS);
                    if (s == null || s == END) break;
                    Integer m = marks.poll();
                    if (m != null && m >= 0) {
                        final int part = m;
                        main.post(() -> {
                            if (!stopped) l.onPart(part);
                        });
                    }
                    for (int off = 0; off < s.length && !stopped; off += chunk) {
                        int n = Math.min(chunk, s.length - off);
                        float sum = 0;
                        for (int i = off; i < off + n; i += 4) sum += Math.abs(s[i]);
                        if (sum / (n / 4f + 1) > 0.03f) main.post(l::onBeat);
                        t.write(s, off, n, AudioTrack.WRITE_BLOCKING);
                        frames += n;
                        played = true;
                    }
                    // pausita natural entre frases
                    if (!stopped) {
                        float[] gap = new float[rate / 9];
                        t.write(gap, 0, gap.length, AudioTrack.WRITE_BLOCKING);
                        frames += gap.length;
                    }
                }
                // espera que termine de sonar lo que quedó en el parlante
                long until = System.currentTimeMillis() + 3000;
                while (!stopped && t.getPlaybackHeadPosition() < frames - rate / 50
                        && System.currentTimeMillis() < until) {
                    //noinspection BusyWait
                    Thread.sleep(30);
                }
            } catch (Throwable e) {
                Log.w(TAG, "No se pudo tocar la voz", e);
                if (frames == 0) failed = true;
            } finally {
                if (t != null) {
                    try {
                        t.stop();
                    } catch (Throwable ignored) {
                    }
                    t.release();
                }
                track = null;
                finish();
            }
        }

        private boolean finished;

        private synchronized void finish() {
            if (finished) return;
            finished = true;
            if (current == this) current = null;
            if (stopped) return;   // la cortaron: quien la cortó sigue
            final boolean bad = failed && !played;   // si alcanzó a decir algo, no lo repite con otra voz
            main.post(() -> {
                if (bad) l.onError();
                else l.onDone();
            });
        }
    }
}
