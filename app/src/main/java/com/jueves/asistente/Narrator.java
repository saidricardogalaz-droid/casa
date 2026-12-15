package com.jueves.asistente;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;

import org.json.JSONArray;

import java.util.ArrayDeque;
import java.util.Locale;

/**
 * Modo relator: mientras Jueves mira tu pantalla, comenta solo lo que pasa en el juego, sin que le
 * hables («¡uf, te metieron gol!»). No graba nada: cada tanto mira la última imagen, y solo si la
 * pantalla cambió harto se la muestra a Gemini (con los modelos «lite», para no gastar tu cupo grande).
 * Si no pasa nada interesante, Gemini responde NADA y Jueves se queda callado.
 */
final class Narrator {

    static final String KEY = "narrator";
    static final String KEY_GAP = "narrator_gap";
    /** Cuánto espera entre comentarios: poco, normal, mucho. */
    static final String[] GAP_NAMES = {"De vez en cuando", "Normal", "Seguido"};
    static final long[] GAPS = {40_000, 18_000, 9_000};
    /** Cada cuánto mira si la pantalla cambió. */
    static long checkEvery = 2_500;
    /** Cuánto tiene que cambiar la pantalla (0 a 1) para que valga la pena mirar. */
    static final float CHANGE = 0.055f;
    /** Aunque cambie poco, cada este tiempo mira igual (un marcador que cambia, un texto chico). */
    static final long QUIET_LOOK = 45_000;

    /** Quien dice el comentario. En las pruebas se cambia por uno de mentira. */
    interface Mouth {
        void say(Context c, String text);
    }

    static volatile Mouth mouth = Narrator::speak;
    /** Quien hace la pregunta a Gemini. En las pruebas se cambia. */
    interface Brain {
        String comment(Context c, byte[] jpeg, String recent) throws Exception;
    }

    static volatile Brain brain = Narrator::ask;

    private static volatile Narrator running;
    /** El último comentario (para mostrarlo en Inicio y en las pruebas). */
    static volatile String lastLine = "";
    /** Por qué se calló, si se calló (sin cupo, sin clave). */
    static volatile String why = "";

    private final Context c;
    private final HandlerThread thread = new HandlerThread("jueves-relator");
    private Handler h;
    private float[] seen;            // la miniatura de la última imagen que se mostró a Gemini
    private long lastLook;           // cuándo se mostró la última imagen
    private long lastSaid;           // cuándo dijo el último comentario
    private long restUntil;          // sin cupo: descansa hasta esta hora
    private volatile boolean asking;
    private final ArrayDeque<String> recent = new ArrayDeque<>();
    private static Speaker ownSpeaker;

    private Narrator(Context c) {
        this.c = c.getApplicationContext();
    }

    /** Para las pruebas: un relator sin su propio ciclo, para llamar a check a mano. */
    static Narrator forTest(Context c) {
        Narrator n = new Narrator(c);
        running = n;
        return n;
    }

    boolean asking() {
        return asking;
    }

    /** ¿Está prendido el modo relator? (la preferencia, aunque todavía no mire la pantalla) */
    static boolean wanted(Context c) {
        return Prefs.on(c, KEY, false);
    }

    static boolean on() {
        return running != null;
    }

    static void set(Context c, boolean on) {
        Prefs.set(c, KEY, on ? "1" : "0");
        if (on && ScreenWatch.on()) start(c);
        if (!on) stop();
    }

    static long gap(Context c) {
        int g = Prefs.num(c, KEY_GAP, 1);
        return GAPS[Math.max(0, Math.min(GAPS.length - 1, g))];
    }

    /** Lo llama ScreenWatch cuando empieza a mirar (y set cuando lo prendes con la pantalla ya mirando). */
    static synchronized void start(Context c) {
        if (running != null || !wanted(c) || Mute.on(c)) return;
        Narrator n = new Narrator(c);
        n.thread.start();
        n.h = new Handler(n.thread.getLooper());
        n.lastSaid = System.currentTimeMillis() - gap(c) + 6_000;   // el primer comentario, a los pocos segundos
        why = "";
        running = n;
        n.h.postDelayed(n::tick, checkEvery);
    }

    static synchronized void stop() {
        Narrator n = running;
        running = null;
        if (n != null && n.h != null) {
            n.h.removeCallbacksAndMessages(null);
            n.thread.quitSafely();
        }
    }

    // ---------------------------------------------------------------------- el ciclo

    private void tick() {
        if (running != this) return;
        try {
            check(System.currentTimeMillis());
        } catch (Throwable e) {
            CrashLog.note(c, e);
        }
        if (running == this) h.postDelayed(this::tick, checkEvery);
    }

    /** Un vistazo: decide si vale la pena preguntarle a Gemini. Devuelve true si preguntó. */
    boolean check(long now) {
        if (asking || Mute.on(c) || !ScreenWatch.on()) return false;
        // Con la pantalla apagada no hay nada que relatar: no gasta internet ni batería mirando negro.
        android.os.PowerManager pm = (android.os.PowerManager) c.getSystemService(Context.POWER_SERVICE);
        if (pm != null && !pm.isInteractive()) return false;
        if (now < restUntil) return false;
        if (now - lastSaid < gap(c)) return false;
        // Mientras le hablas o te responde, no interrumpe con un comentario.
        if (AssistantService.busy()) return false;
        // Si lo que se ve es Jueves mismo (abriste la app), no comenta su propia pantalla.
        if (MainActivity.onTop) return false;
        Bitmap b = ScreenWatch.latest();
        if (b == null) return false;
        float[] thumb = thumb(b);
        if (thumb == null) return false;
        float d = seen == null ? 1f : diff(seen, thumb);
        if (d < CHANGE && now - lastLook < QUIET_LOOK) return false;
        byte[] jpeg = ScreenWatch.frame();
        if (jpeg == null) return false;
        seen = thumb;
        lastLook = now;
        asking = true;
        final String before = recentText();
        new Thread(() -> {
            try {
                String line = clean(brain.comment(c, jpeg, before));
                if (line != null && running == this && !Mute.on(c) && !AssistantService.busy()) {
                    lastSaid = System.currentTimeMillis();
                    lastLine = line;
                    remember(line);
                    mouth.say(c, line);
                }
            } catch (Exception e) {
                String m = e.getMessage() == null ? "" : e.getMessage().toLowerCase(Locale.ROOT);
                if (m.contains("cupo") || m.contains("límite") || m.contains("limite") || m.contains("clave")) {
                    restUntil = System.currentTimeMillis() + 120_000;
                    why = e.getMessage();
                } else {
                    restUntil = System.currentTimeMillis() + 15_000;
                }
            } finally {
                asking = false;
            }
        }, "jueves-relator-pregunta").start();
        return true;
    }

    private synchronized void remember(String line) {
        recent.addLast(line);
        while (recent.size() > 5) recent.removeFirst();
    }

    private synchronized String recentText() {
        return String.join(" | ", recent);
    }

    /** NADA, vacío o demasiado largo: no dice nada. Saca comillas, emojis y su propio nombre. */
    static String clean(String raw) {
        if (raw == null) return null;
        String s = Talk.speech(Talk.fromAi(raw, true)).replace("\"", "").replace("«", "").replace("»", "").trim();
        String plain = CommandHandler.norm(s).replaceAll("[^a-z ]", " ").trim();
        if (plain.isEmpty() || plain.startsWith("nada") || plain.equals("ninguno") || plain.startsWith("no pasa nada")
                || plain.startsWith("no veo") || plain.startsWith("no se ve")) return null;
        s = s.replaceAll("(?i)^jueves[,:]?\\s*", "");
        int cut = s.indexOf('\n');
        if (cut > 0) s = s.substring(0, cut).trim();
        if (s.length() > 140) {
            int dot = s.lastIndexOf('.', 140);
            s = dot > 30 ? s.substring(0, dot + 1) : s.substring(0, 140).trim();
        }
        return s.isEmpty() ? null : s;
    }

    // ----------------------------------------------------------- si la pantalla cambió

    /** Una miniatura en grises de 24 x 14, para comparar dos imágenes sin gastar batería. */
    static float[] thumb(Bitmap b) {
        try {
            Bitmap small;
            synchronized (ScreenWatch.class) {
                if (b.isRecycled()) return null;
                small = Bitmap.createScaledBitmap(b, 24, 14, true);
            }
            float[] out = new float[24 * 14];
            int[] px = new int[24 * 14];
            small.getPixels(px, 0, 24, 0, 0, 24, 14);
            if (small != b) small.recycle();
            for (int i = 0; i < px.length; i++) {
                int p = px[i];
                out[i] = (((p >> 16) & 255) * 0.3f + ((p >> 8) & 255) * 0.59f + (p & 255) * 0.11f) / 255f;
            }
            return out;
        } catch (Throwable e) {
            return null;
        }
    }

    static float diff(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) return 1f;
        float sum = 0;
        for (int i = 0; i < a.length; i++) sum += Math.abs(a[i] - b[i]);
        return sum / a.length;
    }

    // ------------------------------------------------------------------- la pregunta

    static String system(Context c) {
        int persona = Personality.current(c);
        return "Eres Jueves en modo relator. Estás mirando en vivo la pantalla del teléfono del usuario mientras "
                + "juega o usa una app, como un amigo sentado al lado que comenta la partida. "
                + Personality.prompt(persona) + " "
                + "Reglas: responde con UNA sola frase corta, de 4 a 14 palabras, en español neutro y natural, "
                + "como se habla en voz alta. Reacciona a lo que está pasando ahora: un gol, una jugada buena, "
                + "una eliminación, una derrota, una victoria, poca vida, un cofre, un nivel nuevo, una pantalla "
                + "de carga larga. Puedes animar, bromear o dar un consejo rápido del juego. "
                + "No describas la pantalla ni los botones, no digas «veo» ni «en la imagen», no expliques el "
                + "juego y no digas tu nombre. No repitas la idea de tus comentarios recientes. "
                + "Si no pasa nada que valga la pena comentar, si es un menú quieto, un chat, la pantalla de "
                + "inicio del teléfono o la app Jueves misma, responde exactamente: NADA.";
    }

    private static String ask(Context c, byte[] jpeg, String recent) throws Exception {
        String key = Prefs.get(c, Prefs.KEY_GEMINI, "");
        JSONArray parts = new JSONArray().put(Gemini.jpegPart(jpeg));
        String q = (recent.isEmpty() ? "" : "Tus comentarios recientes: " + recent + ". ")
                + "¿Qué comentas de lo que pasa ahora en la pantalla?";
        Gemini.MODEL_ORDER.set(Gemini.LITE_FIRST);
        try {
            return Gemini.lookManyQuick(key, system(c), q, parts);
        } finally {
            Gemini.MODEL_ORDER.remove();
        }
    }

    /** Dice el comentario: por Jueves si está prendido (así no se escucha a sí mismo), si no, con su propia voz. */
    private static void speak(Context c, String text) {
        if (AssistantService.narrate(text)) return;
        new Handler(Looper.getMainLooper()).post(() -> {
            if (ownSpeaker == null) ownSpeaker = new Speaker(c);
            ownSpeaker.say(text, () -> {
            });
        });
    }
}
