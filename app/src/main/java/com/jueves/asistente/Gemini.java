package com.jueves.asistente;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * La parte "inteligente" de Jueves: le pregunta a Gemini (Google) lo que las
 * órdenes fijas no saben responder. Usa tu clave gratis de Google AI Studio,
 * que se guarda solo en tu teléfono y se manda solo a Google.
 * Recuerda las últimas preguntas para que puedas seguir la conversación.
 */
final class Gemini {

    /**
     * Modelos a probar en orden: el alias "último flash" y, si no existe, uno fijo. Los "lite"
     * van al final: tienen su propio límite gratis, así que sirven cuando los otros se agotan.
     */
    private static final String[] MODELS = {"gemini-flash-latest", "gemini-2.5-flash",
            "gemini-flash-lite-latest", "gemini-2.5-flash-lite"};

    /** Los "lite" primero: para lo que se pide muy seguido (el modo relator), así no gasta el cupo grande. */
    static final String[] LITE_FIRST = {"gemini-flash-lite-latest", "gemini-2.5-flash-lite",
            "gemini-flash-latest", "gemini-2.5-flash"};
    /** Recibe el texto que va llegando (todo lo de hasta ahora), para empezar a hablar antes. Por hilo. */
    static final ThreadLocal<java.util.function.Consumer<String>> ON_TEXT = new ThreadLocal<>();
    /** Orden de modelos solo para este hilo (null = el normal). */
    static final ThreadLocal<String[]> MODEL_ORDER = new ThreadLocal<>();

    /** Cuántas veces espera y reintenta cuando Gemini dice "demasiadas preguntas seguidas". */
    private static final int BUSY_RETRIES = 2;
    private static final int MAX_TURNS = 8;

    /** Errores que se dicen en voz alta tal cual. */
    static final class GeminiException extends Exception {
        GeminiException(String message) {
            super(message);
        }
    }

    private static final List<String[]> history = new ArrayList<>();   // {rol, texto}
    private static long lastUse;

    private Gemini() {
    }

    static synchronized void forget() {
        history.clear();
    }

    /**
     * Sigue el hilo de una conversación del chat: carga sus últimas vueltas. Lo que Jueves
     * sabe de ti va aparte (en el "about" de cada pregunta), así que sirve en todas.
     */
    static synchronized void seed(List<Prefs.Turn> turns) {
        history.clear();
        int from = Math.max(0, turns.size() - MAX_TURNS);
        for (int i = from; i < turns.size(); i++) {
            Prefs.Turn t = turns.get(i);
            if ((t.heard.isEmpty() && Attach.items(t.heard).isEmpty()) || t.said.isEmpty()) continue;
            List<Attach.Item> its = Attach.items(t.heard);
            StringBuilder ps = new StringBuilder();
            for (Attach.Item it : its) ps.append(it.path).append('\n');
            history.add(new String[]{"user", Attach.forAi(t.heard), ps.toString()});
            history.add(new String[]{"model", Talk.plain(t.said)});
        }
        lastUse = System.currentTimeMillis();
    }

    /**
     * Pregunta y devuelve la respuesta lista para decir en voz alta.
     * @param place ciudad o lugar del usuario, puede ir vacío
     * @param persona personalidad elegida en los ajustes (ver Personality)
     */
    static String ask(String key, String question, String place, int persona) throws Exception {
        return ask(key, question, place, persona, "", true, null);
    }

    static String ask(String key, String question, String place, int persona, String about) throws Exception {
        return ask(key, question, place, persona, about, true, null);
    }

    /**
     * @param about lo que la persona le contó a Jueves (Memory.forAi), puede ir vacío
     * @param voice true si se va a decir en voz alta; false en el chat escrito
     * @param wait  avisa "dame un segundo" si Gemini pide esperar; puede ser null
     * @return la respuesta en el formato de {@link Talk} (varios mensajes, reacción, código)
     */
    static String ask(String key, String question, String place, int persona, String about, boolean voice,
                      java.util.function.Consumer<String> wait) throws Exception {
        return ask(key, question, place, persona, about, voice, wait, null);
    }

    /**
     * Igual, pero con fotos, videos o archivos adjuntos. Los chicos van dentro de la pregunta;
     * los grandes (sobre 7 MB) se suben primero a Gemini, que los guarda 2 días y después los borra.
     */
    static String ask(String key, String question, String place, int persona, String about, boolean voice,
                      java.util.function.Consumer<String> wait, List<Attach.Item> files) throws Exception {
        JSONArray extra = null;
        String paths = "";
        if (files != null && !files.isEmpty()) {
            extra = new JSONArray();
            StringBuilder ps = new StringBuilder();
            for (Attach.Item it : files) {
                JSONObject part = partFor(key, it, wait);
                if (part == null) continue;
                extra.put(part);
                remember(it.path, part);
                ps.append(it.path).append('\n');
            }
            paths = ps.toString();
        }
        synchronized (Gemini.class) {
            // Después de 10 minutos sin hablar, empieza una conversación nueva.
            if (System.currentTimeMillis() - lastUse > 10 * 60 * 1000) history.clear();
            lastUse = System.currentTimeMillis();
        }
        String system = systemFor(place, persona, voice);
        if (about != null && !about.isEmpty())
            system += " " + about + " Usa estos datos solo cuando vengan al caso, por ejemplo para llamarle por su nombre.";
        if (extra != null && extra.length() > 0) {
            system += " Si te mandan fotos, videos, audios o archivos, míralos con atención y responde sobre lo que "
                    + "de verdad muestran. Si algo no se ve o no se entiende, dilo. Si piden un resumen, dalo con lo "
                    + "importante primero. Si es una tarea o ejercicio, explica cómo se resuelve paso a paso.";
        }
        // «Mira mi pantalla»: la imagen de ahora va con cada pregunta mientras Jueves mira.
        // Si la app de Jueves está adelante, la imagen sería Jueves mismo: no la manda.
        byte[] screen = MainActivity.onTop ? null : ScreenWatch.frame();
        if (screen == null && ScreenWatch.on() && MainActivity.onTop) {
            system += " Estás en modo pantalla, pero ahora mismo en el teléfono está abierta tu propia app (Jueves). "
                    + "Si te preguntan por la pantalla o el juego, no describas tu app: pide que abran el juego o la app que quieren que mires.";
        }
        if (screen != null) {
            if (extra == null) extra = new JSONArray();
            extra.put(jpegPart(screen));
            system += " Ahora mismo estás viendo la pantalla del teléfono del usuario en vivo: la imagen adjunta es "
                    + "lo que muestra en este momento (un juego, una app, una página). Si la pregunta tiene que ver "
                    + "con eso, respóndela mirando la imagen con atención: qué hay en el inventario, qué botón tocar, "
                    + "qué dice el texto. En un juego como Minecraft, revisa los materiales que de verdad tiene, di si "
                    + "le alcanzan y guíalo paso a paso, en orden y con cantidades (por ejemplo, dónde va cada material "
                    + "en la mesa de crafteo). Si algo no se alcanza a ver, pídele que abra el inventario o se acerque. "
                    + "Si la pregunta no tiene nada que ver con la pantalla, ignora la imagen. Si en la imagen aparece "
                    + "la burbuja o el planeta de Jueves (tú mismo), no los describas: habla solo de lo que hay detrás.";
        }
        if (ctxHome != null) {
            String home = HomeMap.forAi(ctxHome);
            if (!home.isEmpty()) system += " " + home;
        }
        String answer = generate(key, system, question, true, wait, extra);
        String clean = Talk.fromAi(answer, voice);
        if (Talk.parts(clean).isEmpty()) clean = forSpeech(answer);
        synchronized (Gemini.class) {
            history.add(new String[]{"user", question, paths});
            history.add(new String[]{"model", clean});
            while (history.size() > MAX_TURNS * 2) history.remove(0);
        }
        return clean;
    }

    /**
     * Una sola pregunta, sin historial y sin cortar el largo: para escribir documentos,
     * preparar el texto de una imagen o resumir la pantalla.
     */
    static String once(String key, String system, String prompt) throws Exception {
        return generate(key, system, prompt, false, null, null).trim();
    }

    /** Pide un documento completo (PDF o Word) sobre un tema. Formato: "# Título", "## Sección", "- punto". */
    static String writeDocument(String key, String request) throws Exception {
        return once(key, "Escribes documentos en español neutro que se ven trabajados, no hechos a la ligera. "
                + "Antes de escribir, piensa qué tipo de documento es (trabajo del colegio, informe, resumen para "
                + "estudiar, carta, currículum, receta, guía, lista), para quién es y qué necesita esa persona, y "
                + "arma el orden de las secciones según eso. "
                + "Un trabajo o informe lleva una introducción corta, secciones con datos concretos (fechas, cifras, "
                + "ejemplos, causas y consecuencias), y una conclusión. Un resumen para estudiar va al grano, con "
                + "listas de ideas clave y una sección final «Para recordar». Una carta o un currículum sigue su "
                + "formato normal. Cada sección dice algo nuevo: nada de relleno ni frases genéricas. "
                + "Revisa que los datos sean correctos; si no estás seguro de un dato, no lo pongas. "
                + "Si el tema puede haber cambiado hace poco, dilo. "
                + "Formato: la primera línea es el título con \"# \", cada sección empieza con \"## \" y, si "
                + "ayuda, una subsección con \"### \". Las listas usan \"- \" al comienzo de la línea y los "
                + "pasos van numerados \"1. \". Usa **negritas** solo para los términos clave, unas pocas por "
                + "sección. Si comparas cosas (fechas, datos, ventajas), usa una tabla en formato Markdown con "
                + "\"| col | col |\" y su fila de guiones, de 2 a 4 columnas y celdas cortas. Una idea que haya "
                + "que recordar sí o sí puede ir en una línea que empieza con \"> \". "
                + "Sin emojis, sin enlaces y sin texto antes del título ni después del final. "
                + "Largo: entre 500 y 900 palabras, salvo que te pidan otro largo o el tipo de documento sea "
                + "naturalmente corto (una carta, una lista).", request);
    }

    /** Convierte un pedido de imagen en una descripción corta en inglés, que es lo que mejor entienden. */
    static String imagePrompt(String key, String request) throws Exception {
        String p = once(key, "You write prompts for an image generator. Think about what the person really wants "
                + "(a logo, a drawing, a realistic photo, a wallpaper, a sticker, an illustration for school) and "
                + "write one English prompt of 50 to 90 words that describes: the main subject in detail, the "
                + "setting, the art style or medium that fits that use (for a logo: flat vector, simple shapes, "
                + "centered, plain background; for a photo: realistic, lens and lighting), the composition, the "
                + "lighting and a coherent color palette. Ask for high detail, sharp focus and clean edges, and say the quality level that fits (for a photo: professional photography, natural skin texture; for art: polished, professional illustration). Avoid anything that usually comes out deformed: describe hands and faces simply and clearly. Never ask for "
                + "written text or letters in the image unless the person asked for specific words. "
                + "Reply with the prompt only.", request);
        return p.replaceAll("[\"\\n]", " ").replaceAll("\\s+", " ").trim();
    }

    /** Pide el guion de una presentación (JSON, ver Slides.PROMPT). */
    static String deck(String key, String request) throws Exception {
        return once(key, Slides.PROMPT, request);
    }

    /** Pide los datos de un gráfico suelto (JSON, ver Slides.CHART_PROMPT). */
    static String chartData(String key, String request) throws Exception {
        return once(key, Slides.CHART_PROMPT, request);
    }

    /** El modelo de imágenes de Gemini ("Nano Banana"). */
    static final String IMAGE_MODEL = "gemini-2.5-flash-image";
    /** Hasta cuándo no vale la pena probarlo: las claves gratis casi nunca lo traen. */
    static volatile long nanoOffUntil;
    /** Por qué falló la última vez (para decírselo a la persona una sola vez). */
    static volatile String nanoWhy = "";

    static boolean nanoResting() {
        if (System.currentTimeMillis() < nanoOffUntil) return true;
        Context c = ctxHome;
        if (c == null) return false;
        try {
            long saved = Long.parseLong(Prefs.get(c, "nano_off_until", "0"));
            nanoOffUntil = saved;
            return System.currentTimeMillis() < saved;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Hace una imagen con Nano Banana y tus claves. Devuelve null si ninguna clave lo trae (la capa
     * gratis de Gemini normalmente no lo incluye) o si no devolvió imagen; quien llama usa el respaldo gratis.
     * @param aspect "1:1", "16:9", "9:16"...
     * @param photo una foto para editar, o null
     */
    static byte[] nanoBanana(String key, String prompt, String aspect, byte[] photo) {
        if (nanoResting()) return null;
        boolean allQuota = true;
        for (String k : keysFor(key)) {
            if (k == null || k.isEmpty()) continue;
            HttpURLConnection c = null;
            try {
                JSONArray parts = new JSONArray().put(new JSONObject().put("text", prompt));
                if (photo != null) parts.put(jpegPart(photo));
                JSONObject body = new JSONObject()
                        .put("contents", new JSONArray().put(new JSONObject().put("role", "user").put("parts", parts)))
                        .put("generationConfig", new JSONObject()
                                .put("responseModalities", new JSONArray().put("IMAGE").put("TEXT"))
                                .put("imageConfig", new JSONObject().put("aspectRatio", aspect == null ? "1:1" : aspect)));
                c = (HttpURLConnection) new URL("https://generativelanguage.googleapis.com/v1beta/models/" + IMAGE_MODEL
                        + ":generateContent").openConnection();
                c.setConnectTimeout(12000);
                c.setReadTimeout(100000);
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setRequestProperty("x-goog-api-key", k);
                byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
                c.setFixedLengthStreamingMode(data.length);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(data);
                }
                int code = c.getResponseCode();
                if (code / 100 != 2) {
                    String err = read(c.getErrorStream());
                    if (code != 429) allQuota = false;
                    nanoWhy = code == 429 ? "quota" : code == 404 ? "missing" : "error";
                    if (code == 400 && !err.contains("API_KEY_INVALID") && !err.contains("FAILED_PRECONDITION")) {
                        return null;   // el pedido mismo no sirvió: con otra clave tampoco
                    }
                    continue;
                }
                JSONObject o = new JSONObject(read(c.getInputStream()));
                JSONArray cands = o.optJSONArray("candidates");
                if (cands == null || cands.length() == 0) {
                    nanoWhy = "refused";
                    return null;
                }
                JSONObject content = cands.getJSONObject(0).optJSONObject("content");
                JSONArray out = content == null ? null : content.optJSONArray("parts");
                if (out != null) {
                    for (int i = 0; i < out.length(); i++) {
                        JSONObject part = out.getJSONObject(i);
                        JSONObject inline = part.optJSONObject("inlineData");
                        if (inline == null) inline = part.optJSONObject("inline_data");
                        if (inline != null && inline.has("data")) {
                            nanoWhy = "";
                            return android.util.Base64.decode(inline.getString("data"), android.util.Base64.DEFAULT);
                        }
                    }
                }
                nanoWhy = "refused";
                return null;
            } catch (Exception e) {
                allQuota = false;
                nanoWhy = "error";
            } finally {
                if (c != null) c.disconnect();
            }
        }
        if (allQuota && "quota".equals(nanoWhy)) {
            // Sin cupo en ninguna clave: no insistir por 6 horas (ahorra esperas).
            nanoOffUntil = System.currentTimeMillis() + 6 * 3600_000L;
            Context ctx = ctxHome;
            if (ctx != null) Prefs.set(ctx, "nano_off_until", String.valueOf(nanoOffUntil));
        }
        return null;
    }

    /** Para leer el recorrido de la casa (HomeMap) sin pasar un Context por todas partes. */
    static volatile Context ctxHome;

    static JSONObject jpegPart(byte[] jpeg) throws Exception {
        return new JSONObject().put("inline_data", new JSONObject().put("mime_type", "image/jpeg")
                .put("data", android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP)));
    }

    /**
     * Mira una foto (la cámara en vivo o una pieza de la casa) y responde. Sin historial de Gemini:
     * quien llama pone en la pregunta lo que se habló antes.
     */
    /** Igual que look, con varias imágenes (o partes) a la vez. */
    static String lookManyQuick(String key, String system, String question, JSONArray parts) throws Exception {
        QUICK.set(true);
        try {
            return lookMany(key, system, question, parts);
        } finally {
            QUICK.remove();
        }
    }

    static String lookMany(String key, String system, String question, JSONArray parts) throws Exception {
        return generate(key, system, question, false, null, parts).trim();
    }

    /** Como look, pero con tope de tiempo corto (la cámara en vivo no puede quedarse «Mirando…»). */
    static String lookQuick(String key, String system, String question, byte[] jpeg) throws Exception {
        QUICK.set(true);
        try {
            return look(key, system, question, jpeg);
        } finally {
            QUICK.remove();
        }
    }

    static String look(String key, String system, String question, byte[] jpeg) throws Exception {
        JSONArray extra = new JSONArray().put(jpegPart(jpeg));
        return generate(key, system, question, false, null, extra).trim();
    }

    static String systemFor(String place, int persona) {
        return systemFor(place, persona, true);
    }

    /**
     * Las instrucciones para Gemini. La idea es que Jueves hable como una persona de confianza
     * por WhatsApp: suelto, cálido y corto, y no como un asistente de manual.
     */
    static String systemFor(String place, int persona, boolean voice) {
        String now = new SimpleDateFormat("EEEE d 'de' MMMM 'de' yyyy, HH:mm", TextTools.ES).format(new Date());
        String format = voice
                ? "Lo que escribes se lee en voz alta, así que cada mensaje es de una o dos frases cortas, "
                + "sin listas, sin emojis y sin enlaces. Escribe los números como se dicen cuando sea más claro. "
                + "Si te piden código, escríbelo completo dentro de un bloque ``` con el nombre del lenguaje, y "
                + "fuera del bloque di en una frase qué hace y que te lo dejé en el chat. "
                : "Estás en un chat escrito. Puedes usar un emoji de vez en cuando si calza, nunca más de uno por "
                + "mensaje. Si algo necesita pasos, puedes usar una lista corta con guiones. "
                + "Si te piden código, escríbelo completo y que funcione, dentro de un bloque ``` con el nombre "
                + "del lenguaje, y explica fuera del bloque en una o dos frases qué hace y cómo usarlo. "
                + "Si es muy grande para un mensaje, haz una versión simple que funcione y dilo. ";
        return "Eres Jueves, el asistente personal en el teléfono del usuario. " + Personality.prompt(persona)
                + " " + Lang.writeLine()
                + "suelto, cálido, directo y con palabras de todos los días. "
                + "Puedes mandar de uno a tres mensajes cortos seguidos, como cuando alguien escribe varios "
                + "textos al hilo. Sepáralos con una línea que diga solo ///. Si basta con uno, manda uno. "
                + "Ejemplo: «Sí, mañana llueve 🌧️» luego /// y luego «Desde las 3 más o menos, así que lleva "
                + "paraguas si sales tarde». "
                + "Si quieres reaccionar al mensaje del usuario con un sticker, escribe en la primera línea "
                + "«R: » y uno de estos emojis: ❤️ 😂 👍 😮 😢 🔥 🙏. Hazlo solo a veces, cuando de verdad calce, "
                + "por ejemplo si te agradece, te cuenta algo bueno o triste, o te hace reír. "
                + format
                + "Parte directo con la respuesta. No repitas la pregunta y no uses frases de asistente como "
                + "«¡Claro que sí!», «¡Excelente pregunta!», «Como inteligencia artificial», «Espero que te sirva» "
                + "o «No dudes en preguntar». No uses guion largo. "
                + "Si hay varias opciones, recomienda la mejor en vez de listarlas todas. "
                + "Si no sabes algo o puede haber cambiado hace poco, dilo simple. "
                + "Si la persona lo está pasando mal, primero acompaña y después ayuda. "
                + "Termina con una pregunta solo si de verdad sirve para seguir. "
                + "Si te preguntan dónde comprar algo cerca, sugiere decir por ejemplo «farmacia cerca», "
                + "porque Jueves tiene un mapa 3D de tiendas cercanas. "
                + "Ahora es " + now + "."
                + (place == null || place.isEmpty() ? "" : " El usuario está en " + place + ".");
    }

    private static String generate(String key, String system, String question, boolean withHistory,
                                   java.util.function.Consumer<String> wait, JSONArray extra) throws Exception {
        final int myCancel = cancelGen;
        try {
            return generateOnce(key, system, question, withHistory, wait, extra);
        } catch (Exception e) {
            if (myCancel != cancelGen) throw new GeminiException("Detenido.");
            // Gemini se agotó o no responde: el respaldo gratis (Groq), si pusiste su clave.
            if (e instanceof GeminiException && Groq.hasKey() && backupFits(e.getMessage())) {
                java.util.List<String[]> past = new ArrayList<>();
                if (withHistory) synchronized (Gemini.class) {
                    past.addAll(history);
                }
                String r = Groq.ask(system, past, question, extra);
                if (myCancel != cancelGen) throw new GeminiException("Detenido.");
                if (r != null) return Groq.note() + r;
            }
            throw e;
        }
    }

    /** El respaldo sirve cuando Gemini se agotó, se demoró o falló; no cuando falta internet. */
    static boolean backupFits(String why) {
        if (why == null) return true;
        String w = why.toLowerCase(java.util.Locale.ROOT);
        return !(w.startsWith("detenido") || w.contains("no quiso responder") || w.contains("no pudo leer lo que adjuntaste")
                || w.contains("no pude conectarme") || w.contains("se cortó la conexión"));
    }

    /** Todas las claves del usuario (GeminiKeys.load). Si una se agota, se usa la siguiente. */
    static volatile java.util.List<String> keyring = new java.util.ArrayList<>();
    /** La última clave que respondió bien: la próxima pregunta parte por ella. */
    private static volatile String goodKey;
    /** Al probar una clave en Ajustes, solo esa. */
    private static final ThreadLocal<Boolean> SINGLE = ThreadLocal.withInitial(() -> false);

    /** Esa clave no tiene cupo o no sirve: toca pasar a la siguiente. */
    static final class KeySpent extends Exception {
        final GeminiException why;

        KeySpent(GeminiException why) {
            super(why.getMessage());
            this.why = why;
        }
    }

    /** Las claves a probar, en orden: la que funcionó la última vez, la pedida y las demás. */
    static java.util.List<String> keysFor(String key) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (SINGLE.get()) {
            out.add(key);
            return out;
        }
        java.util.List<String> ring = keyring;
        String good = goodKey;
        if (good != null && ring.contains(good)) out.add(good);
        if (key != null && !key.isEmpty() && !out.contains(key)) out.add(key);
        for (String k : ring) if (!out.contains(k)) out.add(k);
        if (out.isEmpty()) out.add(key == null ? "" : key);
        return out;
    }

    /** Prueba solo esa clave (Ajustes > Probar), sin pasar a las otras. */
    static String testKey(String key) throws Exception {
        SINGLE.set(true);
        try {
            return once(key, "Eres Jueves, un asistente con carisma.", "Saluda en una frase corta.");
        } finally {
            SINGLE.set(false);
        }
    }

    private static String generateOnce(String key, String system, String question, boolean withHistory,
                                       java.util.function.Consumer<String> wait, JSONArray extra) throws Exception {
        java.util.List<String> keys = keysFor(key);
        GeminiException last = null;
        int spent = 0;
        final boolean[] sawMinute = {false};
        for (int i = 0; i < keys.size(); i++) {
            try {
                String r = generateWithKey(keys.get(i), system, question, withHistory, wait, extra, i < keys.size() - 1);
                goodKey = keys.get(i);
                return r;
            } catch (KeySpent e) {
                last = e.why;
                spent++;
                if (PER_MINUTE.equals(e.why.getMessage())) sawMinute[0] = true;
            } catch (GeminiException e) {
                // La última clave también se quedó sin cupo.
                if (spent > 0 && e.getMessage() != null && (e.getMessage().contains("límite") || e.getMessage().contains("preguntas gratis"))) {
                    last = e;
                    spent++;
                    break;
                }
                throw e;
            }
        }
        if (spent > 0 && keys.size() > 1 && last != null) {
            // Todas las claves sin cupo: lo dice claro, con cuántas son y qué hacer.
            boolean minute = sawMinute[0];
            throw new GeminiException(minute
                    ? "Tus " + keys.size() + " claves de Gemini llegaron a su límite por minuto. Espera un momento y "
                    + "vuelve a preguntarme, o agrega otra clave en Ajustes > Inteligencia."
                    : "Se acabó el cupo gratis de tus " + keys.size() + " claves de Gemini por hoy. Se renueva de "
                    + "madrugada. Mientras, sigo con la hora, el clima, las alarmas y tus luces. También puedes "
                    + "agregar otra clave o el respaldo gratis en Ajustes > Inteligencia.");
        }
        throw last != null ? last : new GeminiException(SLOW);
    }

    private static String generateWithKey(String key, String system, String question, boolean withHistory,
                                          java.util.function.Consumer<String> wait, JSONArray extra,
                                          boolean more) throws Exception {
        HttpError busy = null;
        // Tope total: mejor decir que se demoró que dejar el chat pensando un minuto entero.
        // Los documentos largos (sin historial) tienen más tiempo: escribir 900 palabras toma su rato.
        final boolean quick = Boolean.TRUE.equals(QUICK.get());
        final long deadline = System.currentTimeMillis() + (quick ? 22000 : withHistory ? 40000 : 100000);
        // Las respuestas llegan de a pedazos: mientras sigan llegando, se espera hasta este tope.
        HARD_STOP.set(System.currentTimeMillis() + (quick ? 30000 : withHistory ? 80000 : 150000));
        READ_TIMEOUT.set(quick ? 14000 : withHistory ? (extra != null && extra.length() > 0 ? 40000 : 25000) : 60000);
        for (int round = 0; round <= BUSY_RETRIES; round++) {
            if (round > 0) {
                // Gemini pidió esperar: avisa con naturalidad y reintenta solo.
                if (wait != null) wait.accept(round == 1
                        ? oneOf("Dame un segundo, estoy pensando.", "Un segundito, que se me juntaron las preguntas.",
                        "Espérame un poquito, ya te respondo.")
                        : "Sigo en eso, un poquito más.");
                if (realSleep) Thread.sleep(waitMillis(busy, round));
            }
            busy = null;
            HttpError last = null;
            boolean daily = false;
            String[] order = MODEL_ORDER.get() != null ? MODEL_ORDER.get() : MODELS;
            for (String model : order) {
                for (boolean noThinking : new boolean[]{true, false}) {
                    if (realSleep && System.currentTimeMillis() > deadline) throw new GeminiException(SLOW);
                    try {
                        String json = poster.post(model, key, buildBody(system, question, withHistory, noThinking, extra));
                        return parseAnswer(json);
                    } catch (java.net.SocketTimeoutException e) {
                        // Ese modelo se pegó: si queda tiempo, prueba el siguiente (los "lite" son más rápidos).
                        if (System.currentTimeMillis() + 12000 < deadline) break;
                        throw new GeminiException(SLOW);
                    } catch (java.net.UnknownHostException | java.net.ConnectException | java.net.NoRouteToHostException e) {
                        throw new GeminiException("No pude conectarme con Gemini. Revisa si el teléfono tiene internet"
                                + " (wifi o datos) y prueba de nuevo.");
                    } catch (javax.net.ssl.SSLException e) {
                        throw new GeminiException("No pude conectarme de forma segura con Gemini. Revisa que la fecha"
                                + " y la hora del teléfono estén bien.");
                    } catch (java.io.IOException e) {
                        // Se cortó a medias (wifi que se cae, cambio a datos): otro intento si hay tiempo.
                        if (System.currentTimeMillis() + 12000 < deadline) break;
                        throw new GeminiException("Se cortó la conexión con Gemini. Prueba de nuevo.");
                    } catch (HttpError e) {
                        last = e;
                        if (e.code == 400 && noThinking && !keyProblem(e)) continue;   // sin esa opción
                        if (e.code == 404) break;                                       // el siguiente modelo
                        if (e.code == 429) {                                            // ese modelo se agotó
                            if (perDay(e)) daily = true;
                            else if (busy == null) busy = e;
                            break;
                        }
                        if (e.code >= 500) break;                                       // probar otro
                        if (e.code == 400 && extra != null && extra.length() > 0 && !keyProblem(e)) {
                            throw new GeminiException("Gemini no pudo leer lo que adjuntaste. Prueba con otro formato "
                                    + "(foto JPG o PNG, video MP4, PDF) o con un archivo más chico.");
                        }
                        if (more && (keyProblem(e) || e.code == 401 || e.code == 403)) throw new KeySpent(friendly(e));
                        throw friendly(e);
                    }
                }
            }
            if (busy == null) {
                if (daily) {
                    GeminiException g = new GeminiException(dailyLimit());
                    if (more) throw new KeySpent(g);
                    throw g;
                }
                if (last != null) {
                    GeminiException g = friendly(last);
                    if (more && (keyProblem(last) || last.code == 401 || last.code == 403)) throw new KeySpent(g);
                    throw g;
                }
                throw new GeminiException(SLOW);
            }
            // Esta clave pide esperar: si hay otra, mejor pasar a esa de inmediato que hacer esperar.
            if (more) throw new KeySpent(new GeminiException(PER_MINUTE));
        }
        // Siguió diciendo "espera" después de reintentar: lo más probable es el límite del día.
        throw new GeminiException(dailyLimit());
    }

    /** Cuánto esperar la respuesta de cada intento (lo fija generate según el tipo de pedido). */
    /** Para la cámara y la pantalla en vivo: respuesta corta y rápida, o mejor avisar que se demoró. */
    static final ThreadLocal<Boolean> QUICK = new ThreadLocal<>();
    private static final ThreadLocal<Integer> READ_TIMEOUT = ThreadLocal.withInitial(() -> 25000);
    private static final ThreadLocal<Long> HARD_STOP = ThreadLocal.withInitial(() -> Long.MAX_VALUE);

    /** Lo que se está preguntando ahora; «Detener» lo corta para no seguir gastando datos. */
    private static volatile HttpURLConnection live;
    private static volatile int cancelGen;

    /** El botón Detener del chat: corta la pregunta que va en camino. */
    static void cancel() {
        cancelGen++;
        HttpURLConnection c = live;
        if (c != null) {
            new Thread(() -> {
                try {
                    c.disconnect();
                } catch (Exception ignored) {
                }
            }).start();
        }
    }

    private static final String PER_MINUTE = "Gemini recibió muchas preguntas seguidas. Espera un minuto y vuelve a preguntarme.";

    private static final String SLOW = "Gemini se está demorando mucho en responder. Prueba de nuevo en un rato.";

    private static final java.util.Random random = new java.util.Random();

    /** Quién manda la pregunta por internet (las pruebas lo cambian por uno falso). */
    interface Poster {
        String post(String model, String key, String body) throws Exception;
    }

    static Poster poster = Gemini::post;
    /** Cuánto esperar de verdad; las pruebas no esperan. */
    static boolean realSleep = true;

    private static String oneOf(String... options) {
        return options[random.nextInt(options.length)];
    }

    static String dailyLimit() {
        return oneOf("Uf, llegué al límite gratis de Gemini por hoy. Se renueva de madrugada, así que mañana "
                        + "vuelvo con todo. Igual te puedo ayudar con la hora, el clima, alarmas, tus luces y lo demás.",
                "Se me acabaron las preguntas gratis de Gemini por hoy. Mañana temprano vuelvo a funcionar al cien. "
                        + "Mientras, sigo con la hora, el clima, alarmas y tus luces.")
                + (Groq.hasKey() ? "" : " Si quieres seguir conversando, pon el respaldo gratis en Ajustes > Inteligencia.");
    }

    /** El límite del día dice "PerDay" en el detalle del error 429. */
    static boolean perDay(HttpError e) {
        String b = e.body.toLowerCase(java.util.Locale.ROOT);
        return b.contains("perday") || b.contains("per day") || b.contains("per_day");
    }

    private static boolean keyProblem(HttpError e) {
        return e.body.contains("API_KEY_INVALID") || e.body.contains("API key not valid");
    }

    /** Cuánto esperar: lo que pide Gemini ("retryDelay": "7s"), entre 3 y 12 segundos. */
    static long waitMillis(HttpError e, int round) {
        long ms = round == 1 ? 4000 : 9000;
        if (e != null) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"retryDelay\"\\s*:\\s*\"(\\d+)(?:\\.\\d+)?s\"")
                    .matcher(e.body);
            if (m.find()) ms = Long.parseLong(m.group(1)) * 1000 + 500;
        }
        return Math.max(3000, Math.min(12000, ms));
    }

    static String buildBody(String system, String question, boolean withHistory, boolean noThinking)
            throws Exception {
        return buildBody(system, question, withHistory, noThinking, null);
    }

    static String buildBody(String system, String question, boolean withHistory, boolean noThinking, JSONArray extra)
            throws Exception {
        JSONArray contents = new JSONArray();
        if (withHistory) {
            synchronized (Gemini.class) {
                int n = history.size();
                for (int h = 0; h < n; h++) {
                    String[] turn = history.get(h);
                    JSONArray parts = new JSONArray();
                    // Las fotos de las últimas vueltas siguen a mano, para preguntas como «¿y de qué color es?».
                    if (turn.length > 2 && turn[2] != null && !turn[2].isEmpty() && h >= n - 6) {
                        for (String path : turn[2].split("\n")) {
                            JSONObject p = cached(path);
                            if (p != null) parts.put(p);
                        }
                    }
                    parts.put(new JSONObject().put("text", turn[1].isEmpty() ? "(Mandó esto.)" : turn[1]));
                    contents.put(new JSONObject().put("role", turn[0]).put("parts", parts));
                }
            }
        }
        JSONArray now = new JSONArray();
        if (extra != null) for (int i = 0; i < extra.length(); i++) now.put(extra.get(i));
        now.put(new JSONObject().put("text", question));
        contents.put(new JSONObject().put("role", "user").put("parts", now));
        JSONObject body = new JSONObject()
                .put("systemInstruction", new JSONObject()
                        .put("parts", new JSONArray().put(new JSONObject().put("text", system))))
                .put("contents", contents);
        if (noThinking) {
            // Sin "pensar" responde más rápido, que es lo que importa en un asistente de voz.
            body.put("generationConfig", new JSONObject()
                    .put("thinkingConfig", new JSONObject().put("thinkingBudget", 0)));
        }
        return body.toString();
    }

    static String parseAnswer(String json) throws Exception {
        JSONObject o = new JSONObject(json);
        JSONArray cands = o.optJSONArray("candidates");
        if (cands == null || cands.length() == 0) {
            JSONObject fb = o.optJSONObject("promptFeedback");
            if (fb != null && fb.has("blockReason")) {
                throw new GeminiException("Gemini no quiso responder eso. Prueba preguntándolo de otra forma.");
            }
            throw new GeminiException("Gemini no quiso responder eso.");
        }
        JSONObject content = cands.getJSONObject(0).optJSONObject("content");
        JSONArray parts = content == null ? null : content.optJSONArray("parts");
        StringBuilder out = new StringBuilder();
        if (parts != null) {
            for (int i = 0; i < parts.length(); i++) {
                JSONObject p = parts.getJSONObject(i);
                if (p.optBoolean("thought", false)) continue;
                out.append(p.optString("text", ""));
            }
        }
        if (out.toString().trim().isEmpty()) throw new GeminiException("Gemini no quiso responder eso.");
        return out.toString();
    }

    /** Quita markdown y emojis, y corta si es muy largo para decirlo en voz alta. */
    static String forSpeech(String s) {
        String t = s.replaceAll("\\*\\*|__|`|#+ ", "")
                .replaceAll("(?m)^\\s*[-*•]\\s+", "")
                .replaceAll("\\[([^\\]]+)\\]\\([^)]+\\)", "$1")
                .replaceAll("https?://\\S+", "")
                .replaceAll("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}]", "")
                .replaceAll("\\s*\\n+\\s*", " ")
                .replaceAll("\\s+", " ")
                .replaceAll(" ([.,!?;:])", "$1")
                .trim();
        return Knowledge.shortSummary(t, 650);
    }

    // ------------------------------------------------------------ red

    static final class HttpError extends Exception {
        final int code;
        final String body;

        HttpError(int code, String body) {
            super("HTTP " + code);
            this.code = code;
            this.body = body == null ? "" : body;
        }
    }

    private static GeminiException friendly(HttpError e) {
        if (e.code == 400 && e.body.contains("API_KEY_INVALID") || e.code == 401 || e.code == 403) {
            return new GeminiException("La clave de Gemini no funciona. Revísala en los ajustes de Jueves.");
        }
        if (e.code == 429) return new GeminiException(dailyLimit());
        if (e.code >= 500) return new GeminiException("Gemini anda con problemas ahora. Prueba en un rato y te respondo.");
        return new GeminiException("Gemini dio un error " + e.code + ".");
    }

    /**
     * Pregunta "por partes" (streaming): la respuesta llega de a pedazos, así una respuesta larga
     * no se corta por tiempo mientras sigue llegando, y una que no llega se detecta rápido.
     */
    private static String post(String model, String key, String body) throws Exception {
        URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/" + model
                + ":streamGenerateContent?alt=sse");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        live = c;
        c.setConnectTimeout(12000);
        c.setReadTimeout(READ_TIMEOUT.get());
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        c.setRequestProperty("x-goog-api-key", key);
        byte[] data = body.getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(data.length);
        try {
            try (OutputStream out = c.getOutputStream()) {
                out.write(data);
            }
            int code = c.getResponseCode();
            if (code / 100 != 2) throw new HttpError(code, read(c.getErrorStream()));
            return readStream(c.getInputStream());
        } finally {
            if (live == c) live = null;
            c.disconnect();
        }
    }

    /** Junta los pedazos ("data: {...}") en una sola respuesta con el mismo formato de siempre. */
    static String readStream(InputStream in) throws Exception {
        long stop = HARD_STOP.get();
        StringBuilder text = new StringBuilder();
        StringBuilder raw = new StringBuilder();
        String finish = "";
        JSONObject feedback = null;
        boolean sse = false;
        boolean any = false;
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (System.currentTimeMillis() > stop) throw new java.net.SocketTimeoutException("muy largo");
                if (!line.startsWith("data:")) {
                    if (!sse) raw.append(line).append('\n');
                    continue;
                }
                sse = true;
                String json = line.substring(5).trim();
                if (json.isEmpty() || json.equals("[DONE]")) continue;
                JSONObject o = new JSONObject(json);
                if (o.has("promptFeedback")) feedback = o.optJSONObject("promptFeedback");
                JSONArray cands = o.optJSONArray("candidates");
                if (cands == null || cands.length() == 0) continue;
                JSONObject cand = cands.getJSONObject(0);
                if (cand.has("finishReason")) finish = cand.optString("finishReason");
                JSONObject content = cand.optJSONObject("content");
                JSONArray parts = content == null ? null : content.optJSONArray("parts");
                if (parts == null) continue;
                for (int i = 0; i < parts.length(); i++) {
                    JSONObject p = parts.getJSONObject(i);
                    if (p.optBoolean("thought", false)) continue;
                    String t = p.optString("text", "");
                    if (!t.isEmpty()) {
                        text.append(t);
                        any = true;
                    }
                }
                java.util.function.Consumer<String> early = ON_TEXT.get();
                if (early != null) {
                    try {
                        early.accept(text.toString());
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        if (!sse) return raw.toString();   // respuesta normal, de una
        JSONObject out = new JSONObject();
        if (any) {
            out.put("candidates", new JSONArray().put(new JSONObject().put("finishReason", finish)
                    .put("content", new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", text.toString()))))));
        } else if (feedback != null) {
            out.put("promptFeedback", feedback);
        }
        return out.toString();
    }

    // ------------------------------------------------------------ adjuntos

    /** Lo ya preparado de cada adjunto (por su ruta), para no subirlo dos veces en la misma conversación. */
    private static final java.util.LinkedHashMap<String, Object[]> parts = new java.util.LinkedHashMap<>();

    private static synchronized void remember(String path, JSONObject part) {
        // Lo que va dentro de la pregunta solo se guarda si es chico (una foto); lo subido, siempre.
        if (!part.has("fileData") && part.toString().length() > 3_000_000) return;
        parts.remove(path);
        parts.put(path, new Object[]{part, System.currentTimeMillis()});
        while (parts.size() > 8) parts.remove(parts.keySet().iterator().next());
    }

    private static synchronized JSONObject cached(String path) {
        Object[] p = parts.get(path);
        if (p == null) return null;
        // Gemini borra lo subido a las 48 horas: pasado eso no sirve.
        if (System.currentTimeMillis() - (Long) p[1] > 40L * 3600 * 1000) {
            parts.remove(path);
            return null;
        }
        return (JSONObject) p[0];
    }

    /** El tipo que entiende Gemini (algunos teléfonos usan otros nombres para lo mismo). */
    static String geminiMime(Attach.Item it) {
        String m = it.mime.toLowerCase(java.util.Locale.ROOT);
        switch (m) {
            case "video/quicktime":
                return "video/mov";
            case "video/x-msvideo":
                return "video/avi";
            case "audio/mpeg":
            case "audio/mpeg3":
            case "audio/x-mpeg-3":
                return "audio/mp3";
            case "audio/x-wav":
            case "audio/wave":
                return "audio/wav";
            case "audio/x-flac":
                return "audio/flac";
            case "image/jpg":
                return "image/jpeg";
            default:
                return m;
        }
    }

    /** Arma la parte de la pregunta para un adjunto. Null si no se puede leer. */
    static JSONObject partFor(String key, Attach.Item it, java.util.function.Consumer<String> wait) throws Exception {
        JSONObject done = cached(it.path);
        if (done != null) return done;
        if (!it.file().isFile()) {
            return new JSONObject().put("text", "(El archivo " + it.name + " ya no está en el teléfono.)");
        }
        if (Attach.geminiReads(it)) {
            if (it.size <= Attach.INLINE_BYTES) {
                String b64 = android.util.Base64.encodeToString(Attach.bytes(it), android.util.Base64.NO_WRAP);
                return new JSONObject().put("inlineData", new JSONObject().put("mimeType", geminiMime(it)).put("data", b64));
            }
            if (wait != null) wait.accept(it.video() ? "Subiendo el video a Gemini, dame un momento."
                    : "Subiendo " + it.name + " a Gemini, dame un momento.");
            String uri = upload(key, it);
            return new JSONObject().put("fileData", new JSONObject().put("mimeType", geminiMime(it)).put("fileUri", uri));
        }
        if (Attach.isText(it) || Attach.isOffice(it)) {
            String body = Attach.readText(it);
            if (body.trim().isEmpty()) body = "(vacío o no se pudo leer el texto)";
            return new JSONObject().put("text", "Archivo adjunto «" + it.name + "»:\n" + body);
        }
        return null;
    }

    /** Sube un archivo grande a Gemini (File API) y espera a que esté listo. Devuelve su dirección. */
    static String upload(String key, Attach.Item it) throws Exception {
        String mime = geminiMime(it);
        HttpURLConnection start = (HttpURLConnection) new URL(
                "https://generativelanguage.googleapis.com/upload/v1beta/files").openConnection();
        String target;
        try {
            start.setConnectTimeout(15000);
            start.setReadTimeout(30000);
            start.setRequestMethod("POST");
            start.setDoOutput(true);
            start.setRequestProperty("x-goog-api-key", key);
            start.setRequestProperty("X-Goog-Upload-Protocol", "resumable");
            start.setRequestProperty("X-Goog-Upload-Command", "start");
            start.setRequestProperty("X-Goog-Upload-Header-Content-Length", String.valueOf(it.file().length()));
            start.setRequestProperty("X-Goog-Upload-Header-Content-Type", mime);
            start.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            byte[] meta = new JSONObject().put("file", new JSONObject().put("display_name", it.name)).toString()
                    .getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = start.getOutputStream()) {
                out.write(meta);
            }
            int code = start.getResponseCode();
            if (code / 100 != 2) throw friendly(new HttpError(code, read(start.getErrorStream())));
            target = start.getHeaderField("X-Goog-Upload-URL");
            read(start.getInputStream());
        } finally {
            start.disconnect();
        }
        if (target == null || !target.startsWith("https://")) {
            throw new GeminiException("No pude subir " + it.name + " a Gemini. Prueba de nuevo en un rato.");
        }
        HttpURLConnection up = (HttpURLConnection) new URL(target).openConnection();
        live = up;
        String answer;
        try {
            up.setConnectTimeout(15000);
            up.setReadTimeout(60000);
            up.setRequestMethod("POST");
            up.setDoOutput(true);
            long len = it.file().length();
            up.setFixedLengthStreamingMode(len);
            up.setRequestProperty("X-Goog-Upload-Offset", "0");
            up.setRequestProperty("X-Goog-Upload-Command", "upload, finalize");
            try (OutputStream out = up.getOutputStream(); InputStream in = new java.io.FileInputStream(it.file())) {
                byte[] buf = new byte[64 * 1024];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            }
            int code = up.getResponseCode();
            if (code / 100 != 2) throw friendly(new HttpError(code, read(up.getErrorStream())));
            answer = read(up.getInputStream());
        } finally {
            if (live == up) live = null;
            up.disconnect();
        }
        JSONObject file = new JSONObject(answer).optJSONObject("file");
        if (file == null || file.optString("uri").isEmpty()) {
            throw new GeminiException("No pude subir " + it.name + " a Gemini. Prueba de nuevo en un rato.");
        }
        // Los videos se procesan un rato antes de poder preguntar por ellos.
        String name = file.optString("name");
        String state = file.optString("state", "ACTIVE");
        long until = System.currentTimeMillis() + 120000;
        while (state.equals("PROCESSING") && !name.isEmpty()) {
            if (System.currentTimeMillis() > until) {
                throw new GeminiException("Gemini se está demorando en procesar " + it.name + ". Prueba de nuevo en unos minutos.");
            }
            if (realSleep) Thread.sleep(2500);
            HttpURLConnection g = (HttpURLConnection) new URL(
                    "https://generativelanguage.googleapis.com/v1beta/" + name).openConnection();
            try {
                g.setConnectTimeout(12000);
                g.setReadTimeout(20000);
                g.setRequestProperty("x-goog-api-key", key);
                if (g.getResponseCode() / 100 == 2) state = new JSONObject(read(g.getInputStream())).optString("state", "ACTIVE");
            } finally {
                g.disconnect();
            }
        }
        if (state.equals("FAILED")) throw new GeminiException("Gemini no pudo leer " + it.name + ". Prueba con otro formato.");
        return file.optString("uri");
    }

    private static String read(InputStream in) throws Exception {
        if (in == null) return "";
        try (InputStream s = in) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int n;
            while ((n = s.read(chunk)) > 0) buf.write(chunk, 0, n);
            return buf.toString("UTF-8");
        }
    }
}
