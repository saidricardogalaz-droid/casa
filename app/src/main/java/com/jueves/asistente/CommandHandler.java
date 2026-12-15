package com.jueves.asistente;

import android.app.SearchManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.location.Location;
import android.location.LocationManager;
import android.media.AudioManager;
import android.media.browse.MediaBrowser;
import android.media.session.MediaController;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.KeyEvent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Convierte una frase en una acción.
 *
 * Para enseñarle una orden nueva, agrega un caso en {@link #one}: revisa el
 * texto (ya viene en minúsculas y sin tildes) y llama a reply.done("lo que
 * debe decir en voz alta"). Un texto vacío significa "hecho, sin decir nada".
 */
final class CommandHandler {

    interface Reply {
        void done(String text);
    }

    /** Avisos mientras trabaja en algo largo ("estoy haciendo la imagen..."). */
    interface Progress {
        void say(String text);
    }

    private volatile Progress progress;

    void setProgress(Progress p) {
        progress = p;
    }

    private void tellProgress(String text) {
        if (!Lang.active(ctx).isSpanish()) return;   // los avisos de espera están en español
        Progress p = progress;
        if (p != null) main.post(() -> p.say(text));
    }

    /** La última respuesta larga (Gemini o Wikipedia), para "guarda eso en PDF". */
    static volatile String lastAnswer = "";
    /** Lo último que respondió, sea lo que sea (para «repite eso»). */
    static volatile String lastSaid = "";
    static volatile String lastQuestion = "";

    private static final Locale ES = TextTools.ES;

    private static final String NEED_OVERLAY =
            "Para eso necesito un permiso. Abre Jueves y toca Permitir abrir apps.";

    private static final String[] PLAY_VERBS = {
            "quiero escuchar", "quiero oir", "ponme", "ponle", "pon",
            "reproduceme", "reproduce", "reproducir", "toca", "tocame"};
    private static final String[] OPEN_VERBS = {
            "abreme", "abre", "abrir", "lanza", "inicia", "entra a", "ve a"};
    private static final String[] SEARCH_VERBS = {
            "buscame", "busca", "buscar", "googlea", "investiga"};

    private static final Pattern PC = Pattern.compile(
            ".*\\b(prende|prender|enciende|encender|despierta|activa)\\b.*"
                    + "\\b(computador|computadora|compu|pc|ordenador|portatil|laptop|equipo|notebook)\\b.*");

    private static final Pattern WEATHER = Pattern.compile(
            ".*\\b(clima|temperatura|pronostico|llover|lloviendo|llueve|lluvia"
                    + "|que tiempo hace|que tiempo hara|como esta el tiempo|como estara el tiempo|hace frio|hace calor"
                    + "|hacer frio|hacer calor|hara frio|hara calor)\\b.*");

    private static final Pattern TIMER = Pattern.compile(
            ".*\\b(temporizador|cronometro|timer|cuenta regresiva|alarma en|alarma de|despiertame en|recuerdame dentro de)\\b.*|.*\\b(avisame|recuerdame) en (\\d|un |una |media|medio|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|once|doce|quince|veinte|treinta|cuarenta|cincuenta).*");
    private static final Pattern ALARM = Pattern.compile(".*\\b(alarma|despiertame|despertador)\\b.*");
    private static final Pattern TORCH = Pattern.compile(".*\\b(linterna|flash)\\b.*");
    private static final Pattern MATH = Pattern.compile(
            ".*\\d.*\\b(mas|menos|por|x|multiplicado|dividido|entre|elevado|raiz|ciento)\\b.*|.*\\braiz\\b.*\\d.*");

    private static final String PAUSE =
            "(pausa|pausar|pausalo|pausala|para|parar|paralo|parala|detente|deten|alto|stop"
                    + "|silencio|callate)( la musica| la cancion| eso)?";
    private static final String RESUME =
            "(continua|continuar|reanuda|reanudar|sigue|siguele|play|dale|dale play)"
                    + "( la musica| la cancion| con la musica)?";

    /** Otras formas de decir el nombre de una app. */
    private static final String[][] ALIASES = {
            {"docs", "documentos"},
            {"google docs", "documentos"},
            {"wasap", "whatsapp"},
            {"guasap", "whatsapp"},
            {"configuracion", "ajustes"},
            {"ajustes", "configuracion"},
            {"la camara", "camara"},
            {"reloj", "reloj"},
            {"calculadora", "calculadora"},
            {"amazon prime", "prime video"},
            {"amazon prime video", "prime video"},
            {"prime", "prime video"},
            {"disney", "disney+"},
            {"disney plus", "disney+"},
            {"hbo", "max"},
            {"hbo max", "max"},
            {"face", "facebook"},
            {"fb", "facebook"},
            {"yt", "youtube"},
            {"insta", "instagram"},
            {"wsp", "whatsapp"},
            {"whats", "whatsapp"},
            {"tik tok", "tiktok"},
            {"mercadolibre", "mercado libre"},
            {"la tienda", "play store"},
            {"tienda", "play store"},
            {"google play", "play store"},
            {"tienda de apps", "play store"},
            {"mapas", "maps"},
            {"google maps", "maps"},
            {"correo", "gmail"},
            {"el correo", "gmail"},
            {"twitter", "x"},
            {"galeria", "galeria"},
            {"fotos", "fotos"},
            {"mensajes", "mensajes"},
            {"telefono", "telefono"},
            {"contactos", "contactos"},
    };

    /** "quiero ver Netflix", "pon Crunchyroll": abre la app solo si el nombre calza exacto con una instalada. */
    private static final Pattern WATCH_APP = Pattern.compile(
            "(?:quiero ver|quiero usar|quiero jugar|vamos a ver|ver|pon|ponme|ponle|anda a|voy a ver) (?:la app de |la aplicacion de |el |la )?(.+)");
    /** Lo que se pone con "pon" pero no es una app: eso sigue a la música, la alarma, etc. */
    private static final Pattern NOT_AN_APP = Pattern.compile(
            ".*\\b(musica|cancion|canciones|radio|podcast|volumen|alarma|temporizador|recordatorio|modo|brillo|nota|"
                    + "lista|un |una |el sonido|silencio|pausa|algo)\\b.*");

    /** "abre crunchyroll", "¿puedes abrir Crunchyroll?", "me abres Netflix", "quiero abrir Spotify". */
    private static final Pattern OPEN_ASK = Pattern.compile(
            "(?:(?:me )?(?:puedes|podrias|podis|puedis) (?:abrir|abrirme)|me abres|me abris|abreme|abre|abri|abrir"
                    + "|inicia|lanza|entra a|quiero abrir|necesito abrir|quiero entrar a) (.+)");
    /** Lo que Jueves abre por su cuenta (no son apps del teléfono): esos siguen su camino normal. */
    private static final Pattern OPEN_INTERNAL = Pattern.compile(
            "(?:(?:el|la|los|las|mi|mis) )?(?:traductor.*|modo traductor.*|lector.*|nivel.*|globo.*|cielo.*|casa.*"
                    + "|limpiar.*|limpieza.*|tiendas.*|linterna|camara.*|chat.*|ajustes.*|configuracion.*|wifi.*|wi fi.*"
                    + "|bluetooth.*|datos.*|ubicacion.*|pantalla.*|sonido.*|memoria.*|arbol.*|red neuronal.*|ultim[ao] .*|estacion espacial.*"
                    + "|mapa.*|google maps .*|whatsapp .+|youtube .+|spotify .+|lluvia.*|aire.*|sismos.*|temblores.*"
                    + "|notas?|lista.*|calendario.*|alarma.*|temporizador.*|clima.*|pronostico.*|noticias.*|brillo.*"
                    + "|diario.*|periodico.*|gaceta.*"
                    + "|modo avion.*|no molestar.*|internet.*|conexion.*|jueves|.* de jueves)");

    /**
     * Si es un pedido de abrir una app, devuelve el nombre de la app ("crunchyroll"), o null.
     * Acepta la forma amable ("¿puedes abrir…?") y saca el "jueves" y el "porfa" de los bordes.
     */
    static String openRequest(String t) {
        if (t == null) return null;
        String s = t.trim()
                .replaceAll("^(?:oye |ey |hey )?jueves ", "")
                .replaceAll("^(?:porfa|por favor|oye|ya|ahora|ahi) ", "")
                .replaceAll(" (?:porfa|por fa|por favor|please|plis|pls|jueves|ahora|ya|rapido|altiro|al tiro)$", "")
                .trim();
        Matcher m = OPEN_ASK.matcher(s);
        if (!m.matches()) return null;
        String name = m.group(1)
                .replaceAll("^(?:la aplicacion de|la aplicacion|la app de|la app|el|la|los|las|a)\\s+", "")
                .replaceAll("\\s+(?:app|aplicacion)$", "")
                .trim();
        if (name.isEmpty() || name.split(" ").length > 4) return null;
        if (OPEN_INTERNAL.matcher(name).matches()) return null;
        return name;
    }

    /** Pedidos de código ("hazme un código en python que...", "escribe una función que..."). */
    static final Pattern CODE_ASK = Pattern.compile(
            ".*\\b(codigo|script|programa en|programita|funcion en|una funcion que|en python|en javascript|en java"
                    + "|en html|en css|en c\\+\\+|en kotlin|en sql|en bash|programame|programar)\\b.*|.*\\b(haz|hazme|crea|creame) una pagina web\\b.*");

    /** "abre el diario", "quiero leer el periódico de deportes", "muéstrame la gaceta". */
    static final Pattern PAPER = Pattern.compile(
            "^(?:(?:me )?(?:puedes|podrias) )?(?:abre|abreme|abrir|muestrame|mostrame|ensename|pon|ponme|quiero ver|quiero leer"
                    + "|leer|lee|ver|me abres|me muestras) (?:el |la |un |una |mi )?(?:diario|periodico|gaceta|gaceta de jueves"
                    + "|la gaceta de jueves|noticias en pantalla|portada)(?: de hoy| del dia)?"
                    + "(?: (?:de|en|sobre|seccion) (?:la |los |las |el )?([a-z ]+?))?$");

    private static final Pattern NEWS = Pattern.compile(
            ".*\\b(noticias?|titulares|que esta pasando|que hay de nuevo|que paso hoy|que pasa en el mundo)\\b.*");
    private static final Pattern REMINDER_LATE = Pattern.compile(
            "^(recuerdame|avisame) .+ (en|dentro de) .*\\b(segundos?|minutos?|horas?|hora)\\b.*");
    private static final Pattern NOTE_ADD = Pattern.compile(
            "^(anota|apunta|anotame|apuntame|guarda una nota|toma nota|recuerda)( que| de que|:)? (.+)$");
    private static final Pattern NOTE_READ = Pattern.compile(
            ".*\\b(mis notas|que anote|que apunte|lee las notas|leeme las notas|que te pedi que anotaras"
                    + "|que tengo anotado|que tengo apuntado|que notas tengo|tengo notas|mis apuntes|las notas que tengo)\\b.*");
    private static final Pattern NOTE_CLEAR = Pattern.compile(
            ".*\\b(borra|elimina|limpia) (mis|las|todas las) notas\\b.*");
    private static final Pattern QUESTION = Pattern.compile(
            "^(cual|cuales|donde|cuando|cuantos|cuantas|cuanto mide|cuanto pesa|por que|como funciona|como se hace) .+");

    private static volatile boolean torchOn;

    private final Context ctx;
    /** true cuando lo usa el servicio en segundo plano; false desde la pantalla de la app. */
    private final boolean background;
    /** La orden vino del PC: no se devuelve al PC aunque diga «en el PC». */
    boolean fromPc;
    private final AudioManager audio;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    CommandHandler(Context ctx, boolean background) {
        this.ctx = ctx;
        this.background = background;
        this.audio = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
    }

    void shutdown() {
        io.shutdownNow();
    }

    // ------------------------------------------------------------------ texto

    static String norm(String s) {
        return TextTools.norm(s);
    }

    private static String squash(String s) {
        return norm(s).replace(" ", "");
    }

    static boolean isStopCommand(String spoken) {
        return norm(spoken).matches(
                "(apagate|desactivate|duermete|deja de escuchar|ya no escuches)( jueves)?");
    }

    /** «Chao», «eso es todo»: termina la conversación, pero Jueves sigue atento a su nombre. */
    static boolean isByeCommand(String spoken) {
        return norm(spoken).replaceFirst("^(ok |bueno |listo |gracias )", "").matches(
                "(chao|chau|adios|hasta luego|hasta pronto|nos vemos|eso es todo|eso seria todo|nada mas|"
                + "ya esta|ya no necesito nada|no necesito nada mas)( jueves| gracias)?");
    }

    private static String after(String t, String[] prefixes) {
        for (String p : prefixes) {
            if (t.equals(p)) return "";
            if (t.startsWith(p + " ")) return t.substring(p.length() + 1).trim();
        }
        return null;
    }

    // ---------------------------------------------------------------- entrada

    /** Chat incógnito: no aprende de ti ni usa lo que sabe de ti (lo demás funciona igual). */
    private volatile boolean incognito;

    void setIncognito(boolean on) {
        incognito = on;
    }

    /** Lo que dijiste tal cual, en otro idioma (ver Lang); null en español. */
    private volatile String original;
    /** La respuesta la escribió Gemini, que ya responde en el idioma elegido. */
    private volatile boolean aiAnswered;

    /**
     * Ejecuta lo que se dijo y avisa (en el hilo principal) qué responder. En otro idioma,
     * Gemini lo pasa al español para hacer las órdenes y la respuesta vuelve a tu idioma.
     */
    void handle(String spoken, Reply given) {
        // La respuesta llega una sola vez, y si algo falla adentro igual contesta (el chat no queda pegado).
        final boolean[] answered = {false};
        final Reply reply = text -> {
            if (answered[0]) return;
            answered[0] = true;
            if (text != null && !text.trim().isEmpty()) lastSaid = Talk.plain(text);
            given.done(text);
        };
        try {
            handleSafely(spoken, reply);
        } catch (RuntimeException e) {
            android.util.Log.e("Jueves", "Falló una orden", e);
            reply.done("Algo me falló con eso. ¿Me lo dices de otra forma?");
        }
    }

    /**
     * Un mensaje del chat con fotos, videos o archivos: va directo a Gemini con lo adjunto.
     * Sin clave de Gemini, dice qué falta.
     */
    void handleFiles(String text, List<Attach.Item> files, Reply given) {
        final boolean[] answered = {false};
        final Reply reply = r -> {
            if (answered[0]) return;
            answered[0] = true;
            given.done(r);
        };
        if (files == null || files.isEmpty()) {
            handle(text, reply);
            return;
        }
        final String key = Prefs.get(ctx, Prefs.KEY_GEMINI, "");
        if (key.isEmpty()) {
            reply.done("Para mirar fotos, videos y archivos necesito tu clave gratis de Gemini. La pones en Ajustes, "
                    + "en Inteligencia, y listo.");
            return;
        }
        List<Attach.Item> ok = new java.util.ArrayList<>();
        StringBuilder skipped = new StringBuilder();
        for (Attach.Item it : files) {
            if (Attach.supported(it)) ok.add(it);
            else skipped.append(skipped.length() == 0 ? "" : ", ").append(it.name);
        }
        if (ok.isEmpty()) {
            reply.done("Todavía no puedo leer " + skipped + ". Sí puedo con fotos, videos, audios, PDF, Word, Excel, "
                    + "PowerPoint y archivos de texto o código.");
            return;
        }
        final String note = skipped.length() == 0 ? "" : "No pude leer " + skipped + ", así que miré el resto.\n///\n";
        String asked = text == null ? "" : text.trim();
        if (ok.get(0).image() && editsPhoto(norm(asked))) {
            editPhoto(ok.get(0), asked, key, reply);
            return;
        }
        final String question = !asked.isEmpty() ? asked : ok.size() == 1 && ok.get(0).image()
                ? "Te mando esta foto. Dime qué ves y si hay algo útil que te pueda ayudar a hacer con ella."
                : ok.size() == 1 && ok.get(0).video() ? "Te mando este video. Cuéntame en pocas líneas qué pasa en él."
                : ok.size() == 1 && ok.get(0).audio() ? "Te mando este audio. Dime qué dice o de qué se trata."
                : "Te mando esto. Cuéntame en pocas líneas qué es y lo más importante que dice.";
        final String place = Prefs.get(ctx, Prefs.KEY_CITY, Prefs.get(ctx, Prefs.KEY_PLACE, ""));
        final int persona = Personality.current(ctx);
        final String about = incognito ? "" : Memory.forAi(ctx);
        aiAnswered = true;
        online(() -> {
            try {
                String a = Gemini.ask(key, question, place, persona, about, false, this::tellProgress, ok);
                lastQuestion = question;
                lastAnswer = Talk.plain(a);
                return note + a;
            } catch (Gemini.GeminiException e) {
                return e.getMessage();
            } catch (OutOfMemoryError e) {
                return "Eso es muy pesado para mandarlo de una. Prueba con un archivo más chico.";
            }
        }, "No pude mandarle eso a Gemini. Revisa la conexión a internet.", reply);
    }

    private void handleSafely(String spoken, Reply reply) {
        final Lang.L lang = Lang.active(ctx);
        if (lang.isSpanish() || spoken == null || spoken.trim().isEmpty()) {
            original = null;
            handleEs(spoken, reply);
            return;
        }
        final String key = Prefs.get(ctx, Prefs.KEY_GEMINI, "");
        io.execute(() -> {
            String es;
            try {
                es = Lang.toSpanish(key, spoken.trim(), lang);
            } catch (Exception e) {
                es = spoken.trim();
            }
            final String spanish = es;
            main.post(() -> {
                original = spoken.trim();
                aiAnswered = false;
                handleEs(spanish, text -> {
                    if (aiAnswered || text == null || text.trim().isEmpty() || Talk.isPrivate(text)) {
                        reply.done(text);
                        return;
                    }
                    io.execute(() -> {
                        String out;
                        try {
                            out = Lang.fromSpanish(key, text, lang);
                        } catch (Exception e) {
                            out = text;
                        }
                        final String done = out;
                        main.post(() -> reply.done(done));
                    });
                });
            });
        });
    }

    private void handleEs(String spoken, Reply reply) {
        if (pending != null) {
            answerPending(spoken, reply);
            return;
        }
        // "léeme esto: …" con el texto pegado: va entero al lector, sin partirlo en órdenes.
        String toRead = ReadText.readRequest(spoken);
        if (toRead != null) {
            readAloud(toRead, reply);
            return;
        }
        String whole = norm(spoken);
        // «Jueves, instala TikTok» escrito en el chat o dicho de un tirón: el nombre adelante no es parte de la orden.
        String bare = whole.replaceFirst("^(?:(?:oye|ey|eh|hey|hola|ok|okey|ya|bueno) )?jueves[ ,]+", "").trim();
        if (!bare.isEmpty() && !bare.equals(whole) && !whole.matches("^jueves (es|era|fue|sera|sabes|que|eres|estas)\\b.*")) {
            whole = bare;
            spoken = spoken.trim().replaceFirst("^(?i)(?:(?:oye|ey|eh|hey|hola|ok|okey|ya|bueno)[ ,]+)?jueves[ ,:]+", "").trim();
        }
        // «activa jueves» con Jueves ya activo, o escrito en el chat con Jueves apagado.
        if (whole.matches("^(jueves )?(activa|activate|despierta|prendete|enciendete|enciende|prende)( a)?( jueves)?( por favor)?$")
                && !whole.matches("^(enciende|prende)$")) {
            reply.done(Mute.on(ctx) ? "Estoy silenciado. Para volver, toca Activar arriba en Inicio."
                    : AssistantService.running ? "Ya estoy activo. Di «Jueves» cuando me necesites."
                    : "Para activarme toca el planeta en Inicio. Te voy a preguntar si estás seguro, y listo.");
            return;
        }
        if (whole.matches("^(espera|esperame|esperate|un momento|un segundo|dame un segundo|dame un momento)( jueves| por favor)?$")) {
            reply.done("Claro, aquí te espero.");
            return;
        }
        // «chao», «nos vemos» escrito en el chat: se despide (hablando, el servicio corta la conversación antes).
        if (isByeCommand(whole)) {
            reply.done(Personality.bye(Personality.pick(ctx)));
            return;
        }
        // Un mensaje o texto dictado puede traer "y": no se parte en dos órdenes.
        boolean dictated = AppControl.whatsapp(whole) != null || AppControl.type(whole) != null;
        List<String> parts = dictated ? java.util.Collections.singletonList(whole) : TextTools.split(whole);
        if (parts.isEmpty() || whole.isEmpty()) {
            reply.done("No te escuché.");
            return;
        }
        // Las palabras originales (con tildes) sirven para mensajes y preguntas a Gemini.
        raw = parts.size() == 1 ? spoken.trim() : null;
        runParts(parts, 0, new StringBuilder(), reply);
    }

    /** Abre el lector con el texto y lo empieza a leer. Si Android no deja abrirlo, lo dice él mismo. */
    private void readAloud(String text, Reply reply) {
        Intent i = new Intent(ctx, ReaderActivity.class).putExtra(ReaderActivity.EXTRA_MODE, ReaderActivity.MODE_READ)
                .putExtra(ReaderActivity.EXTRA_TEXT, text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (!blockedInBackground() && start(i)) {
            reply.done("Dale, te lo leo. Toca el texto para pausar.");
        } else {
            reply.done(text.length() > 1500 ? text.substring(0, 1500) + "…" : text);
        }
    }

    // ------------------------------------------------ preguntar antes de actuar

    private interface Action {
        void run(Reply reply);
    }

    private volatile Action pending;
    private String raw;

    /** true mientras Jueves espera un "sí" o "no". */
    boolean awaitingAnswer() {
        return pending != null;
    }

    void cancelPending() {
        pending = null;
    }

    /** Antes de mandar un mensaje, tocar o escribir en otra app: siempre pregunta y espera tu «sí». */
    private void confirmThen(String what, Action action, Reply reply) {
        pending = action;
        reply.done(what + " ¿Lo hago? Di sí o no.");
    }

    /** Para lo que no se puede deshacer: pregunta siempre, aunque "Preguntar antes" esté apagado. */
    private void confirmAlways(String what, Action action, Reply reply) {
        pending = action;
        reply.done(what + " ¿Sigo? Di sí o no.");
    }

    private void answerPending(String spoken, Reply reply) {
        Action a = pending;
        pending = null;
        String t = norm(spoken);
        if (t.matches("(si|sip|dale|ya|ok|okey|okay|confirmo|confirma|hazlo|mandalo|envialo|claro|por supuesto"
                + "|bueno|de una|obvio|correcto|si po|si hazlo|si mandalo|si dale)( .*)?")) {
            a.run(reply);
        } else {
            reply.done("Listo, no lo hice.");
        }
    }

    private void runParts(List<String> parts, int i, StringBuilder out, Reply reply) {
        if (i >= parts.size()) {
            reply.done(out.toString().trim());
            return;
        }
        one(parts.get(i), text -> {
            if (text != null && !text.isEmpty()) out.append(text).append(' ');
            runParts(parts, i + 1, out, reply);
        });
    }

    private static final java.util.Map<String, String> MINI_SAID = new java.util.HashMap<>();

    static {
        MINI_SAID.put("cuenta", "Te abrí Dividir la cuenta. Escribe el total y cuántos son.");
        MINI_SAID.put("decide", "Te abrí Decide por mí. Yo no tengo favoritos, lo prometo.");
        MINI_SAID.put("enfoque", "Te abrí el Modo enfoque. Yo te cuido el tiempo.");
        MINI_SAID.put("clave", "Te abrí Claves seguras. Se crean en tu teléfono y no salen de ahí.");
    }

    /** Qué mini app pide la frase, o null. */
    static String miniApp(String t) {
        if (!MiniActivity.ON) return null; // mini apps ocultas por ahora (pon ON en true para volver)
        if (t.matches(".*\\b(divid\\w* la cuenta|dividir (la )?cuenta|partir la cuenta|cuanto pone cada uno|calcula(r)? la propina)\\b.*"))
            return "cuenta";
        if (t.matches(".*\\b(decide por mi|ayudame a decidir|gira(r)? la ruleta|ruleta para decidir)\\b.*"))
            return "decide";
        if (t.matches(".*\\b(modo enfoque|pomodoro|modo concentracion|quiero concentrarme|ayudame a concentrarme)\\b.*"))
            return "enfoque";
        if (t.matches(".*\\b(genera(r|me)? (una )?(clave|contrasena)|crea(r|me)? (una )?(clave|contrasena)|clave segura|contrasena segura|claves seguras)\\b.*"))
            return "clave";
        return null;
    }

    /** Las órdenes del modo relator. null si no es una; "" si hay que pedir mirar la pantalla. */
    String narratorCommand(String t) {
        if (t.matches("(jueves )?(deja de|para de|ya no|no) (relat|coment|narr)\\w*( (mi|el|la|lo que).*)?|"
                + "(apaga|desactiva|quita|saca) (el )?(modo )?relator|sin (mas )?comentarios|basta de comentarios")) {
            boolean was = Narrator.wanted(ctx);
            Narrator.set(ctx, false);
            return was ? "Listo, ya no comento. Sigo mirando por si me preguntas algo." : "No estaba comentando.";
        }
        if (t.matches(".*\\bcomenta(me)? (mas|mas seguido|harto|todo)\\b.*|.*\\bmas comentarios\\b.*")) {
            Prefs.set(ctx, Narrator.KEY_GAP, "2");
            return Narrator.wanted(ctx) ? "¡Dale! Comento más seguido." : null;
        }
        if (t.matches(".*\\bcomenta(me)? (menos|un poco menos|de vez en cuando)\\b.*|.*\\bmenos comentarios\\b.*")) {
            Prefs.set(ctx, Narrator.KEY_GAP, "0");
            return Narrator.wanted(ctx) ? "Listo, comento solo de vez en cuando." : null;
        }
        if (t.matches(".*\\bmodo (relator|narrador de (juego|partida)s?|comentarista)\\b.*|"
                + ".*\\b(se|hazme de|haz de|actua como) (mi )?(relator|comentarista)\\b.*|"
                + ".*\\b(activa|prende|pon|enciende) (el )?(modo )?(relator|comentarista)\\b.*|"
                + "(jueves )?(relata|relatame|narra|narrame)( por favor)?|"
                + ".*\\b(relata|relatame|narra|narrame|comenta|comentame)( lo que (estoy jugando|pasa|juego|hago|estoy haciendo)| (mi|el|la|esta) (juego|partida|pantalla|pelea|carrera)).*")) {
            Narrator.set(ctx, true);
            if (!ScreenWatch.on()) return "";
            return "¡Listo! Voy comentando lo que pase en tu juego. Si quieres que me calle, dime «deja de comentar».";
        }
        return null;
    }

    private void one(String part, Reply reply) {
        final String t = (" " + part + " ").replace(" por favor ", " ").trim();
        if (t.isEmpty()) {
            reply.done("");
            return;
        }

        // ---- para Jueves en el PC: "abre Spotify en el PC", "manda al PC que..."
        // ---- easter egg (HonorActivity.ON lo apaga)
        if (HonorActivity.asks(t)) {
            if (!blockedInBackground()) start(new Intent(ctx, HonorActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            reply.done("Por " + HonorActivity.NAME + ".");
            return;
        }

        // ---- modo relator: comenta solo lo que pasa en el juego
        String narr = narratorCommand(t);
        if (narr != null) {
            if (narr.isEmpty()) {
                // Hay que pedir permiso para mirar la pantalla primero.
                Intent i = new Intent(ctx, MainActivity.class).setAction(MainActivity.ACTION_GO)
                        .putExtra(MainActivity.EXTRA_GO, "screen").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                reply.done(!blockedInBackground() && start(i)
                        ? "¡Me encanta! Para relatar necesito mirar tu pantalla: toca Empezar y vuelve a tu juego, que yo comento solo."
                        : blockedInBackground() ? NEED_OVERLAY : "No pude pedir el permiso para mirar tu pantalla.");
            } else {
                reply.done(narr);
            }
            return;
        }

        // ---- Jueves ve: la pantalla, la cámara y el recorrido de la casa
        if (t.matches("(jueves )?(deja de|para de|ya no) (mirar|ver|vigilar)( (mi|la) pantalla)?|ya no mires( mi pantalla)?|"
                + "cierra (el )?modo pantalla")) {
            if (ScreenWatch.on()) {
                ScreenWatch.stop(ctx);
                reply.done("Listo, dejé de mirar tu pantalla.");
            } else {
                reply.done("No estaba mirando tu pantalla.");
            }
            return;
        }
        if (!ReadText.readScreen(t) && t.matches(".*\\b(mira|ve|ves|observa|revisa|mirame|veme)( en| lo que hay en)? (mi|la|esta) pantalla.*|"
                + ".*\\bque (hay|sale|aparece|tengo) en (mi|la) pantalla.*|.*modo pantalla.*|"
                + ".*(mira|ve) (lo que|que) estoy (jugando|haciendo|viendo).*|.*ayudame (con|en) (el|este|mi) juego.*")) {
            if (ScreenWatch.on()) {
                if (t.matches("^(mira|ve|observa) (mi|la|esta) pantalla$")) {
                    reply.done("Ya estoy mirando tu pantalla. Pregúntame lo que quieras.");
                    return;
                }
                // Ya mira: la pregunta sigue de largo y va con la imagen.
            } else {
                Intent i = new Intent(ctx, MainActivity.class).setAction(MainActivity.ACTION_GO)
                        .putExtra(MainActivity.EXTRA_GO, "screen").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                reply.done(!blockedInBackground() && start(i)
                        ? "Para mirar tu pantalla necesito tu permiso. Toca Empezar y luego vuelve a tu juego."
                        : blockedInBackground() ? NEED_OVERLAY : "No pude pedir el permiso para mirar tu pantalla.");
                return;
            }
        }
        if (t.matches(".*(que|cuales) (piezas|partes|lugares) de (mi|la) casa (conoces|recuerdas|sabes).*|"
                + ".*que sabes de mi casa.*")) {
            reply.done(HomeMap.summary(ctx));
            return;
        }
        if (t.matches(".*(olvida|borra) (mi casa|el recorrido|lo que sabes de mi casa).*")) {
            HomeMap.clear(ctx);
            reply.done("Listo, olvidé el recorrido de tu casa.");
            return;
        }
        if (t.matches("(jueves )?((abre|abreme|activa|prende|usa|pon|ponme|cambia a) )?(la )?camara (de )?(adelante|frontal|delantera)( por favor)?")) {
            Prefs.set(ctx, "look_front", "1");
            Intent i = new Intent(ctx, LookActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            reply.done(!blockedInBackground() && start(i) ? "Te escucho con la cámara de adelante. Pregúntame lo que quieras."
                    : blockedInBackground() ? NEED_OVERLAY : "No pude abrir la cámara.");
            return;
        }
        boolean tour = t.matches(".*(te (voy a )?(mostrar|muestro|enseno|ensenar)|recorr\\w*|conoce|conocer) .*(mi )?casa.*");
        if (tour || t.matches("(jueves )?(abre|abreme|activa|prende|usa|enciende) (tu|la) camara( de jueves)?|"
                + "(jueves )?(mira|mirame|ve) esto|que (es esto|estoy viendo)|camara en vivo|.*(mira|ve) por la camara.*")) {
            Intent i = new Intent(ctx, LookActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (tour) i.putExtra(LookActivity.EXTRA_MODE, LookActivity.MODE_HOME);
            reply.done(!blockedInBackground() && start(i)
                    ? (tour ? "Muéstrame tu casa pieza por pieza y dime cuál es cada una." : "Te escucho. Apunta a algo y pregúntame.")
                    : blockedInBackground() ? NEED_OVERLAY : "No pude abrir la cámara.");
            return;
        }

        if (!fromPc && PcLink.handle(ctx, t, reply::done)) return;

        // ---- modo sin voz: responde escrito (en el chat y como mensaje encima de cualquier app)
        if (t.matches("^(?:jueves )?(?:responde(?:me)? (?:por escrito|sin voz|en silencio|por chat|con texto)|"
                + "no (?:me )?hables|modo (?:sin voz|texto|escrito|silencioso)|solo texto|escribeme las respuestas)$")) {
            Prefs.set(ctx, Prefs.KEY_VOICE_REPLY, "0");
            reply.done("Listo, desde ahora te respondo por escrito: en el chat y en un mensaje arriba si estás en otra app. "
                    + "Dime «vuelve a hablar» cuando quieras.");
            return;
        }
        if (t.matches("^(?:jueves )?(?:vuelve a hablar(?:me)?|habla(?:me)? de nuevo|responde(?:me)? (?:con voz|hablando)|"
                + "modo (?:con )?voz|ya puedes hablar)$")) {
            Prefs.set(ctx, Prefs.KEY_VOICE_REPLY, "1");
            reply.done("Volví a hablar.");
            return;
        }

        // ---- ir a una parte de Jueves: «abre el mapa», «muéstrame mis lugares», «llévame a los idiomas»
        String[] sec = Sections.route(t);
        if (sec != null) {
            Intent i = new Intent(ctx, MainActivity.class).setAction(MainActivity.ACTION_GO)
                    .putExtra(MainActivity.EXTRA_GO, sec[0])
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            if (blockedInBackground()) reply.done(NEED_OVERLAY);
            else reply.done(start(i) ? Sections.say(sec[1]) : "No pude abrir " + sec[1] + ".");
            return;
        }

        // ---- cosas que Android no deja hacer o que Gemini contestaría inventando
        if (t.matches("^(?:cuanto falta para|a que hora (?:suena|es)|cuando suena) (?:mi|la) (?:proxima )?alarma$|^(?:mi )?proxima alarma$")) {
            android.app.AlarmManager am = (android.app.AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            android.app.AlarmManager.AlarmClockInfo next = am == null ? null : am.getNextAlarmClock();
            if (next == null) {
                reply.done("No tienes ninguna alarma puesta.");
            } else {
                long mins = Math.max(1, (next.getTriggerTime() - System.currentTimeMillis() + 59_999) / 60_000);
                String when = new SimpleDateFormat("H:mm", ES).format(new Date(next.getTriggerTime()));
                String left = mins < 60 ? mins + (mins == 1 ? " minuto" : " minutos")
                        : (mins / 60) + (mins / 60 == 1 ? " hora" : " horas") + (mins % 60 == 0 ? "" : " y " + (mins % 60) + " minutos");
                reply.done("Tu próxima alarma suena a las " + when + ", en " + left + ".");
            }
            return;
        }
        if (t.matches("^(?:para|deten|detener|apaga|cancela|quita|para ya) (?:el |mi |los )?(?:temporizador|timer|temporizadores)$")) {
            if (blockedInBackground()) { reply.done(NEED_OVERLAY); return; }
            boolean ok = android.os.Build.VERSION.SDK_INT >= 28
                    && start(new Intent(android.provider.AlarmClock.ACTION_DISMISS_TIMER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            if (!ok) ok = start(new Intent(android.provider.AlarmClock.ACTION_SHOW_TIMERS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            reply.done(ok ? "Listo." : "No encontré la app del reloj.");
            return;
        }
        if (t.matches("^(?:saca|sacame|toma|tomame|haz|hazme) (?:una )?(?:captura|captura de pantalla|screenshot|pantallazo)$")) {
            if (android.os.Build.VERSION.SDK_INT >= 28 && JuevesAccessibility.isOn()) {
                final Reply r0 = reply;
                // Espera un poco para que no salga la burbuja de Jueves en la captura.
                new Handler(Looper.getMainLooper()).postDelayed(() -> r0.done(
                        JuevesAccessibility.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
                                ? "" : "No pude sacar la captura."), 600);
            } else {
                reply.done("Para sacar capturas activa el manejo de apps: abre Jueves y toca Activar manejo de apps.");
            }
            return;
        }
        if (t.matches("^(?:que|cuales) alarmas tengo$|^(?:muestrame|ver|abre) (?:mis|las) alarmas(?: del reloj)?$|^mis alarmas$")) {
            if (blockedInBackground()) { reply.done(NEED_OVERLAY); return; }
            reply.done(start(new Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    ? "Te abrí tus alarmas." : "No encontré la app del reloj.");
            return;
        }
        if (t.matches("^(?:borra|elimina|quita|apaga|cancela) (?:todas )?(?:mis |las )?alarmas$")) {
            if (!blockedInBackground()) start(new Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            reply.done("Android no deja que las apps borren alarmas. Te abrí la lista para que las quites tú.");
            return;
        }
        if (t.matches("^(?:reinicia|apaga|resetea) (?:el |mi |este )?(?:celular|telefono|movil)$")) {
            reply.done("Eso no puedo: Android no deja que las apps apaguen ni reinicien el teléfono. "
                    + "Mantén apretado el botón de encendido.");
            return;
        }

        // ---- órdenes a medias: «anota», «traduce», «instala»... pide lo que falta en vez de mandarlo a Gemini
        String half = halfOrder(t);
        if (half != null) {
            reply.done(half);
            return;
        }

        // ---- abrir una app instalada: va directo, sin pasar por internet ni por Gemini
        // (lo que Jueves maneja por su cuenta, como Mi casa, el cielo o el wifi, sigue su camino)
        final String appAsk = openRequest(t) != null && Home.ask(t) == null && Tools.ask(t) == null
                && Extras.settingsPanel(t) == null && !Extras.camera(t) ? openRequest(t) : null;
        if (appAsk != null) {
            App app = findAppNamed(appAsk, 80);
            if (app != null) {
                if (blockedInBackground()) reply.done(NEED_OVERLAY);
                else reply.done(launch(app.pkg) ? "Abriendo " + app.label + "." : "No pude abrir " + app.label + ".");
                return;
            }
        }
        // "quiero ver Netflix", "pon Crunchyroll": solo si es el nombre exacto de una app instalada
        Matcher see = WATCH_APP.matcher(t);
        if (appAsk == null && see.matches() && !NOT_AN_APP.matcher(see.group(1)).matches()
                && see.group(1).split(" ").length <= 3 && !OPEN_INTERNAL.matcher(see.group(1)).matches()) {
            App app = findAppNamed(see.group(1).trim(), 100);
            if (app != null && !app.pkg.equals(ctx.getPackageName())) {
                if (blockedInBackground()) reply.done(NEED_OVERLAY);
                else reply.done(launch(app.pkg) ? "Abriendo " + app.label + "." : "No pude abrir " + app.label + ".");
                return;
            }
        }
        // "abre ajustes" o "abre la configuración del teléfono"
        if (t.matches("^(?:abre|abreme|abrir|me abres|puedes abrir) (?:los |la |el )?(?:ajustes|configuracion)"
                + "(?: del telefono| del celular| de android)?$")) {
            if (blockedInBackground()) reply.done(NEED_OVERLAY);
            else reply.done(start(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    ? "Te abrí los ajustes del teléfono." : "No pude abrir los ajustes.");
            return;
        }

        // ---- conversación
        final int p = Personality.current(ctx);
        if (t.matches("(hola|buenas|hey|oye|que tal|que onda|wena)( jueves)?")) {
            reply.done(Personality.hello(p));
            return;
        }
        if (t.matches("(silenciate|silenciar (a )?jueves|silencia (a )?jueves|desactivate|desactivar jueves|desactiva jueves|modo colegio|modo clases|no me hables (por|hasta) .*)( jueves)?")) {
            reply.done("Listo, me silencio. Para volver, toca Activar arriba en Inicio o el acceso rápido de Jueves.");
            main.postDelayed(() -> Mute.set(ctx, true), 3500);
            return;
        }
        if (t.matches("(buenos dias|buen dia)( jueves)?( .*)?")) {
            goodMorning(reply);
            return;
        }
        if (t.matches("buenas noches( jueves)?( .*)?")) {
            reply.done(Personality.goodNight(p));
            return;
        }
        if (t.matches(".*\\b(como estas|que tal estas|como te va)\\b.*")) {
            reply.done(Personality.howAreYou(p));
            return;
        }
        if (t.matches(".*\\b(quien eres|como te llamas|que eres)\\b.*")) {
            reply.done(Personality.whoAmI(p));
            return;
        }
        if (t.matches("(muchas )?gracias( jueves)?( .*)?")) {
            reply.done(Personality.thanks(p));
            return;
        }
        String chat = Personality.smallTalk(t, p);
        if (chat != null) {
            reply.done(chat);
            return;
        }
        if (t.matches(".*\\b(que puedes hacer|que sabes hacer|ayuda)\\b.*")) {
            reply.done("Bastante: respondo preguntas, te escribo código simple, te leo las noticias, hago PDF, Word e imágenes, "
                    + "te digo si tembló, a qué hora se pone el sol y cómo está la luna, te guío a tus lugares guardados, "
                    + "prendo y apago tus luces (Tuya, Hue, WiZ, Yeelight, Govee y Shelly), me acuerdo de lo que me cuentas de ti, "
                    + "mando WhatsApp, llamo, te llevo a donde quieras con el mapa, agendo citas, "
                    + "llevo tu lista de compras, instalo y desinstalo apps preguntándote antes, convierto unidades, traduzco, pongo alarmas y música. "
                    + "En la pestaña Ayuda de la app están todos los ejemplos.");
            return;
        }

        // ---- recordatorios por lugar: "recuérdame comprar pan cuando llegue al super"
        if (PlaceReminders.asksList(t)) {
            reply.done(PlaceReminders.listText(ctx));
            return;
        }
        if (PlaceReminders.asksClear(t)) {
            final int n = PlaceReminders.list(ctx).size();
            if (n == 0) {
                reply.done("No tienes recordatorios por lugar.");
                return;
            }
            confirmAlways("Voy a borrar " + (n == 1 ? "tu recordatorio por lugar." : "tus " + n + " recordatorios por lugar."),
                    r -> r.done(PlaceReminders.clear(ctx) > 0 ? "Listo, borrados." : "No quedaba ninguno."), reply);
            return;
        }
        final String[] pr = PlaceReminders.parse(t);
        if (pr != null) {
            placeReminder(pr, reply);
            return;
        }

        // ---- código: lo escribe Gemini y queda en el chat en un bloque para copiar
        if (CODE_ASK.matcher(t).matches() && !t.matches(".*\\b(alarma|temporizador|recordatorio)\\b.*")) {
            if (!hasGemini()) {
                reply.done("Para escribir código necesito tu clave gratis de Gemini. La pones en Ajustes y listo.");
                return;
            }
            smart(t, null, reply);
            return;
        }

        // ---- lo que Jueves sabe de ti: "me llamo Matías", "qué sabes de mí", "olvida mi edad"
        String learned = incognito ? null : Memory.learn(ctx, t, raw);
        // "recuerda que me gusta el rock" o "acuérdate de que me llamo Said": va a lo que sé de ti, no a las notas.
        if (learned == null && !incognito && t.matches("^(recuerda|acuerdate|no olvides)( de)? que .+")) {
            learned = Memory.learn(ctx, t.replaceFirst("^(recuerda|acuerdate|no olvides)( de)? que ", ""), raw);
        }
        if (learned != null) {
            reply.done(learned);
            return;
        }
        // borrar algo del árbol: siempre pregunta antes, diciendo qué se va a borrar
        final String forget = incognito ? null : Memory.forgetTarget(t);
        if (forget != null) {
            List<Memory.Fact> gone = Memory.matching(ctx, forget);
            if (gone.isEmpty()) {
                reply.done("No tenía nada guardado sobre eso.");
                return;
            }
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < gone.size() && i < 3; i++) {
                if (i > 0) b.append(i == gone.size() - 1 ? " y " : ", ");
                b.append("«").append(gone.get(i).label).append(": ").append(gone.get(i).value).append("»");
            }
            if (gone.size() > 3) b.append(" y ").append(gone.size() - 3).append(" más");
            confirmAlways("Voy a olvidar " + b + ".", r -> {
                Memory.forget(ctx, forget);
                r.done("Listo, lo borré. Ya no me acuerdo de eso.");
            }, reply);
            return;
        }
        String[] mem = incognito ? null : Memory.answer(ctx, t);
        if (mem != null) {
            if ("tree".equals(mem[0]) && !blockedInBackground()) start(tool(ToolActivity.MEMORY));
            reply.done(mem[1]);
            return;
        }

        // ---- mi casa: ampolletas y enchufes Tuya / Smart Life
        String[] house = Home.ask(t);
        if (house != null && home(house, reply)) return;

        // ---- herramientas 3D: sismos, cielo, nivel y tus lugares con nombre
        String[] tool = Tools.ask(t);
        if (tool != null && tools(tool, reply)) return;

        // ---- crear archivos: PDF, Word e imágenes (antes de "escribe", que es para escribir en pantalla)
        final String[] create = Extras.createRequest(t);
        if (create != null) {
            create(create, reply);
            return;
        }
        if (lastCreation(t, reply)) return;

        // ---- limpiar el celular y ver el espacio: abre la pantalla, ahí eliges y te pregunta antes de borrar
        if (Cleaner.asks(t)) {
            Intent i = new Intent(ctx, CleanerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            String k = Cleaner.kindFor(t);
            if (k != null) i.putExtra(CleanerActivity.EXTRA_KIND, k);
            String space = Cleaner.spaceAnswer();
            if (!blockedInBackground() && start(i)) reply.done(space);
            else reply.done(space.replaceAll(" Te abro Limpiar celular.*$", " Abre Jueves y toca Limpiar celular para ver qué pesa más."));
            return;
        }

        // ---- instalar, desinstalar y borrar: siempre pregunta antes, aunque el interruptor esté apagado
        String gone = Extras.uninstallRequest(t);
        if (gone != null) {
            uninstall(gone, reply);
            return;
        }
        String install = Extras.installRequest(t);
        if (install != null) {
            install(install, reply);
            return;
        }
        String erase = Extras.deleteRequest(t);
        if (erase != null) {
            deleteFile(erase, reply);
            return;
        }

        // ---- ajustes rápidos del teléfono: wifi, bluetooth, brillo (antes de "baja", que desliza)
        String panel = Extras.settingsPanel(t);
        if (panel != null) {
            reply.done(settingsPanel(panel, t));
            return;
        }
        if (Extras.summarizeScreen(t)) {
            summarizeScreen(t, reply);
            return;
        }

        // ---- voz de Jueves: "voz robot", "cambia de voz", "habla más rápido"
        String persona = Characters.command(ctx, t);
        if (persona != null) {
            reply.done(persona);
            return;
        }
        String voice = Voices.command(ctx, t);
        if (voice != null) {
            reply.done(voice);
            return;
        }
        String way = Personality.command(ctx, t);
        if (way != null) {
            reply.done(way);
            return;
        }

        // ---- manejar otras apps (WhatsApp, tocar, escribir, deslizar, atrás...)
        if (appControl(t, reply)) return;

        if (t.matches(".*\\b(olvida|borra) (la|esta|nuestra) conversacion\\b.*|^empecemos de nuevo$")) {
            Gemini.forget();
            reply.done("Listo, empecemos de cero.");
            return;
        }

        // ---- tiendas cerca en 3D y dónde dejaste el auto
        String[] near = Places.ask(t);
        if (near != null) {
            nearby(near, reply);
            return;
        }

        // ---- calendario y lista de compras (antes de las notas: "anota leche en la lista")
        Object[] event = Extras.calendarEvent(t, Calendar.getInstance());
        if (event != null) {
            reply.done(calendar(event));
            return;
        }
        if (shopping(t, reply)) return;

        // ---- notas
        if (NOTE_CLEAR.matcher(t).matches()) {
            Prefs.set(ctx, Prefs.KEY_NOTES, "");
            reply.done("Listo, borré tus notas.");
            return;
        }
        java.util.regex.Matcher oneNote = java.util.regex.Pattern.compile(
                "^(?:borra|elimina|quita|tacha) (?:la|mi) (?:ultima nota|nota (?:de |del |de la |que dice |sobre |con |)(.+))$").matcher(t);
        if (oneNote.matches()) {
            String all = Prefs.get(ctx, Prefs.KEY_NOTES, "");
            final List<String> notes = new java.util.ArrayList<>();
            if (!all.trim().isEmpty()) for (String n : all.split("\n")) if (!n.trim().isEmpty()) notes.add(n);
            if (notes.isEmpty()) { reply.done("No tienes notas."); return; }
            final List<String> hit = new java.util.ArrayList<>();
            if (oneNote.group(1) == null) {
                hit.add(notes.get(notes.size() - 1));
            } else {
                String w = TextTools.norm(oneNote.group(1)).replaceFirst("^(el|la|los|las) ", "");
                for (String n : notes) if (TextTools.norm(n).contains(w)) hit.add(n);
            }
            if (hit.isEmpty()) { reply.done("No encontré una nota así. Di «léeme mis notas» para ver cuáles tienes."); return; }
            if (hit.size() > 1) { reply.done("Hay " + hit.size() + " notas con eso: " + Extras.join(hit) + ". Dime una palabra más."); return; }
            final String noteGone = hit.get(0);
            confirmAlways("Voy a borrar la nota «" + noteGone + "».", r -> {
                List<String> keep = new java.util.ArrayList<>(notes);
                keep.remove(noteGone);
                Prefs.set(ctx, Prefs.KEY_NOTES, String.join("\n", keep));
                r.done("Listo, la borré.");
            }, reply);
            return;
        }
        if (NOTE_READ.matcher(t).matches()) {
            reply.done(readNotes());
            return;
        }
        Matcher note = NOTE_ADD.matcher(t);
        if (note.matches() && !t.startsWith("recuerdame")) {
            reply.done(addNote(note.group(3)));
            return;
        }

        // ---- mini apps: dividir la cuenta, decidir, enfoque y claves
        String mini = miniApp(t);
        if (mini != null) {
            Intent i = new Intent(ctx, MiniActivity.class).putExtra(MiniActivity.EXTRA_APP, mini)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            reply.done(!blockedInBackground() && start(i) ? MINI_SAID.get(mini)
                    : blockedInBackground() ? NEED_OVERLAY : "No pude abrir la mini app.");
            return;
        }

        // ---- La Gaceta de Jueves: el diario en pantalla ("abre el diario", "muéstrame el periódico de deportes")
        Matcher paper = PAPER.matcher(t);
        if (paper.matches()) {
            Intent i = new Intent(ctx, NewsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (paper.group(1) != null) i.putExtra(NewsActivity.EXTRA_SECTION, paper.group(1).trim());
            reply.done(!blockedInBackground() && start(i)
                    ? "Te abrí La Gaceta de Jueves. Toca un titular para leer la nota completa."
                    : blockedInBackground() ? NEED_OVERLAY : "No pude abrir el diario.");
            return;
        }
        // ---- noticias, traducciones y monedas (internet)
        if (NEWS.matcher(t).matches() && !t.matches("^(busca|buscame|abre|abreme) .*")) {
            online(() -> Knowledge.news(t), "No pude traer las noticias. Revisa la conexión a internet.", reply);
            return;
        }
        String units = Extras.convert(t);
        if (units != null) {
            reply.done(units);
            return;
        }
        // ---- traductor para conversar y lector en voz alta (pantallas propias)
        java.util.regex.Matcher tm = Pattern.compile("^(?:abre |activa |pon )?(?:el )?(?:modo traductor|traductor|traduccion simultanea"
                + "|ayudame a hablar con (?:alguien|una persona)|quiero hablar con (?:alguien|una persona))(?: (?:al|en|a|que habla|que hable) ([a-z]+))?$").matcher(t);
        if (tm.matches()) {
            Intent i = new Intent(ctx, ReaderActivity.class).putExtra(ReaderActivity.EXTRA_MODE, ReaderActivity.MODE_TRANSLATE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (tm.group(1) != null) i.putExtra(ReaderActivity.EXTRA_LANG, tm.group(1));
            reply.done(!blockedInBackground() && start(i)
                    ? "Te abrí el traductor. Toca Yo hablo para decir algo, y Ellos hablan cuando te respondan." : "No pude abrir el traductor.");
            return;
        }
        if (ReadText.readScreen(t)) {
            String screen = JuevesAccessibility.screenText(8000);
            if (screen == null) {
                reply.done("Para leer la pantalla necesito el permiso de accesibilidad de Jueves. Actívalo en Ajustes, Accesibilidad.");
            } else if (screen.trim().isEmpty()) {
                reply.done("No veo texto en la pantalla.");
            } else {
                readAloud(screen, reply);
            }
            return;
        }
        // «repite eso», «¿qué dijiste?»: lo último otra vez, tal cual.
        if (t.matches("^(?:jueves )?(?:repite|repitelo|repiteme|repitemelo)(?: eso| lo que dijiste| lo ultimo| de nuevo| otra vez| por favor)*$")
                || t.matches("^(?:que dijiste|no te escuche|no te entendi|como dijiste)$")) {
            reply.done(lastSaid.isEmpty() ? "Todavía no te he dicho nada. Pregúntame algo." : lastSaid);
            return;
        }
        if (ReadText.readLastAnswer(t)) {
            if (lastAnswer.isEmpty()) reply.done("Todavía no te he dicho nada para leer. Pégame el texto y dime «léelo».");
            else readAloud(lastAnswer, reply);
            return;
        }
        if (t.matches("^(?:lee|leeme|leer|lea)(?: en voz alta)? (?:esto|lo que copie|lo copiado|el portapapeles|lo que tengo copiado)$"
                + "|^(?:abre )?(?:el )?(?:lector|leer en voz alta)$")) {
            Intent i = new Intent(ctx, ReaderActivity.class).putExtra(ReaderActivity.EXTRA_MODE, ReaderActivity.MODE_READ)
                    .putExtra("paste", t.matches(".*(copi|portapapeles|esto).*")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            reply.done(!blockedInBackground() && start(i) ? "Dale, te lo leo." : "No pude abrir el lector.");
            return;
        }
        final String[] tr = Knowledge.translateRequest(t);
        if (tr != null) {
            online(() -> Knowledge.translate(ctx, tr), "No pude traducir. Revisa la conexión a internet.", reply);
            return;
        }
        final String[] money = Knowledge.currencyRequest(t);
        if (money != null) {
            online(() -> Knowledge.currency(money), "No pude ver el valor de la moneda. Revisa la conexión.", reply);
            return;
        }
        // «qué tengo mañana», «qué tengo en mi agenda el viernes»: abre el calendario en ese día.
        java.util.regex.Matcher agenda = java.util.regex.Pattern.compile(
                "^(?:y )?(?:que|cual(?:es)?) (?:tengo|hay|planes tengo|tengo agendado)(?: en (?:mi |la |el )?(?:agenda|calendario))?"
                        + "(?: para)?(?: (hoy|mañana|pasado mañana|(?:el )?(?:lunes|martes|miercoles|jueves|viernes|sabado|domingo)))"
                        + "(?: en (?:mi |la |el )?(?:agenda|calendario))?$|^(?:que|cual(?:es)?) (?:tengo|hay) en (?:mi |la |el )?(?:agenda|calendario)()$").matcher(t);
        if (agenda.matches() && (agenda.group(1) != null || agenda.group(2) != null)
                && (t.contains("tengo") || t.contains("agenda") || t.contains("calendario"))) {
            reply.done(openAgenda(agenda.group(1) == null ? "hoy" : agenda.group(1)));
            return;
        }
        String weekday = TextTools.weekdayOf(t, Calendar.getInstance());
        if (weekday != null) {
            reply.done(weekday);
            return;
        }
        String left = TextTools.countdown(t, Calendar.getInstance());
        if (left != null) {
            reply.done(left);
            return;
        }

        // ---- reloj: van antes de la música para que "pon una alarma" no busque una canción
        String watch = Extras.stopwatch(t, android.os.SystemClock.elapsedRealtime());
        if (watch != null) {
            reply.done(watch);
            return;
        }
        if (t.matches(".*\\b(cuanto|cuanto tiempo) (le )?(falta|queda|lleva)\\b.*\\btemporizador\\b.*")) {
            long end = Prefs.num(ctx, "timer_end_s", 0) * 1000L;
            long remain = end - System.currentTimeMillis();
            reply.done(end == 0 || remain <= 0 ? "No tengo un temporizador andando. Dime por ejemplo: temporizador de 5 minutos."
                    : "Al temporizador le quedan " + TextTools.durationText((int) Math.max(1, remain / 1000)) + ".");
            return;
        }
        if (TIMER.matcher(t).matches() || REMINDER_LATE.matcher(t).matches()) {
            reply.done(timer(t));
            return;
        }
        // "recuérdame comprar leche a las 5": una alarma con ese mensaje
        if (t.matches("^(?:oye )?(?:recuerdame|recordarme|avisame) .+") && TextTools.parseClock(t) != null
                && !t.matches(".*\\b(cuando (llegue|salga|este)|al llegar|al salir)\\b.*")) {
            reply.done(remindAt(t));
            return;
        }
        // «recuérdame mañana llamar a mi abuela»: con día y sin hora va al calendario, ese día.
        if (t.matches("^(?:oye )?(?:recuerdame|recordarme|avisame) .+") && TextTools.parseClock(t) == null
                && !t.matches(".*\\b(cuando (llegue|salga|este)|al llegar|al salir|en|dentro de) \\d.*")
                && t.replaceAll("\\b(de|en|por) la mañana\\b", " ")
                        .matches(".*\\b(mañana|pasado mañana|lunes|martes|miercoles|jueves|viernes|sabado|domingo)\\b.*|.*\\bel \\d{1,2} de \\w+.*")) {
            String what = t.replaceFirst("^(?:oye )?(?:recuerdame|recordarme|avisame) (?:que )?", "");
            Object[] e = Extras.calendarEvent("agenda " + what, Calendar.getInstance());
            if (e != null) {
                reply.done(calendar(e));
                return;
            }
        }
        // «recuérdame llamar a mi abuela», sin hora ni día: pregunta cuándo en vez de ir a la IA.
        if (t.matches("^(?:oye )?(?:recuerdame|recordarme) (?!que me )(?!lo que )\\w+( .+)?$") && TextTools.parseClock(t) == null
                && !t.matches(".*\\b(en(?! la (tarde|noche|mañana|madrugada)\\b)|dentro de|cuando|al llegar|al salir)\\b.*")
                && !t.matches("^recuerdame (como|cual|cuando|quien|que es|lo que|mi|tu|algo)\\b.*")) {
            String what = t.replaceFirst("^(?:oye )?(?:recuerdame|recordarme) (?:que )?", "");
            java.util.regex.Matcher dayPart = java.util.regex.Pattern.compile("\\b(?:en|por) la (tarde|noche|mañana|madrugada)\\b").matcher(what);
            if (dayPart.find()) {
                String when = dayPart.group(1);
                what = what.replace(dayPart.group(), " ").replaceAll("\\s+", " ").trim();
                what = TextTools.withAccents(raw, what);
                String eg = when.equals("mañana") ? "9" : when.equals("tarde") ? "6" : when.equals("noche") ? "9" : "5";
                reply.done("¿A qué hora de la " + when + "? Dime por ejemplo: recuérdame " + what + " a las " + eg
                        + " de la " + when + ".");
            } else {
                boolean today = what.matches(".*\\bhoy\\b.*");
                what = TextTools.withAccents(raw, what.replaceAll("\\bhoy\\b", " ").replaceAll("\\s+", " ").trim());
                reply.done(today ? "¿A qué hora? Dime por ejemplo: recuérdame " + what + " a las 6."
                        : "¿Cuándo te lo recuerdo? Dime por ejemplo: recuérdame " + what + " a las 6, o mañana.");
            }
            return;
        }
        if (ALARM.matcher(t).matches()) {
            if (t.matches(".*\\b(apaga|apagar|quita|deten|cancela|borra|elimina)\\b.*")) {
                reply.done("Las alarmas se apagan o se borran desde la app del reloj.");
                return;
            }
            reply.done(alarm(t));
            return;
        }

        // ---- cosas rápidas del teléfono
        if (TORCH.matcher(t).matches()) {
            reply.done(torch(t));
            return;
        }
        String pick = Extras.random(t);
        if (pick != null) {
            reply.done(pick);
            return;
        }
        if (t.matches(".*\\b(moneda|cara o sello|cara o cruz)\\b.*")) {
            reply.done(TextTools.coin());
            return;
        }
        if (t.matches(".*\\bdados?\\b.*")) {
            reply.done(TextTools.dice());
            return;
        }
        // "Un dato curioso sobre los pulpos" o "un chiste de gatos": con tema, que lo invente la IA.
        final boolean themed = hasGemini() && t.matches(".*\\b(dato curioso|datos curiosos|algo interesante|chiste|chistes)\\s+(sobre|de|del|acerca de|con)\\s+\\w+.*");
        if (!themed && t.matches(".*\\b(dato curioso|datos curiosos|algo interesante|sorprendeme)\\b.*")) {
            reply.done(TextTools.fact());
            return;
        }
        if (!themed && t.matches(".*\\b(chiste|chistes|algo gracioso|hazme reir)\\b.*")) {
            reply.done(TextTools.joke());
            return;
        }
        if (t.matches(".*\\bbateria\\b.*")) {
            reply.done(battery());
            return;
        }
        if (MATH.matcher(TextTools.wordsToDigits(t)).matches() && !t.contains("volumen")) {
            String answer = TextTools.calc(t);
            if (answer != null) {
                reply.done(answer);
                return;
            }
        }

        // ---- hora, fecha y clima
        String world = Extras.worldTime(t, new Date());
        if (world != null) {
            reply.done(world);
            return;
        }
        if (t.matches(".*\\b(que hora|la hora|hora es)\\b.*")) {
            reply.done(TextTools.timeNow());
            return;
        }
        if (t.matches(".*\\b(que dia|que fecha) (es|sera|cae) (ma[nñ]ana|pasado ma[nñ]ana)\\b.*")) {
            Calendar day = Calendar.getInstance();
            boolean after = t.contains("pasado");
            day.add(Calendar.DAY_OF_YEAR, after ? 2 : 1);
            reply.done((after ? "Pasado mañana es " : "Mañana es ")
                    + new SimpleDateFormat("EEEE d 'de' MMMM", ES).format(day.getTime()) + ".");
            return;
        }
        if (t.matches(".*\\b(que dia|que fecha|fecha de hoy|dia es hoy|en que año)\\b.*")) {
            reply.done(today());
            return;
        }
        if (WEATHER.matcher(t).matches()) {
            weather(t, reply);
            return;
        }

        // ---- teléfono, mapa, cámara
        if (Extras.whereAmI(t)) {
            whereAmI(reply);
            return;
        }
        String who = Extras.callTarget(t);
        if (who != null) {
            reply.done(call(who));
            return;
        }
        String[] place = Extras.place(t);
        if (place != null) {
            reply.done(map(place));
            return;
        }
        if (Extras.camera(t) || Extras.video(t)) {
            if (blockedInBackground()) {
                reply.done(NEED_OVERLAY);
                return;
            }
            Intent cam = new Intent(Extras.video(t) ? MediaStore.INTENT_ACTION_VIDEO_CAMERA
                    : MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            reply.done(start(cam) ? "Abriendo la cámara." : "No encontré la cámara.");
            return;
        }

        // ---- "¿puedes abrir X?" con una app que no está: se dice acá, no se le pregunta a Gemini
        if (appAsk != null) {
            reply.done(open(appAsk));
            return;
        }

        // ---- preguntas de saber: Wikipedia
        final String topic = Knowledge.askTopic(t);
        if (topic != null) {
            smart(t, topic, reply);
            return;
        }

        // ---- música, apps, búsquedas
        String rest = after(t, PLAY_VERBS);
        if (rest != null) {
            music(rest, reply);
            return;
        }
        rest = after(t, OPEN_VERBS);
        if (rest != null) {
            reply.done(open(rest));
            return;
        }
        rest = after(t, SEARCH_VERBS);
        if (rest != null) {
            reply.done(webSearch(rest));
            return;
        }
        if (PC.matcher(t).matches()) {
            wakeComputer(reply);
            return;
        }
        if (isVolume(t)) {
            reply.done(volume(t));
            return;
        }
        if (t.matches(PAUSE)) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE);
            reply.done("");
            return;
        }
        if (t.matches(".*\\b(siguiente|proxima)\\b.*") || t.matches("(salta|saltar|saltala|otra|otra cancion)( .*)?")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT);
            reply.done("");
            return;
        }
        if (t.matches(".*\\b(anterior|regresa|devuelvete)\\b.*")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS);
            reply.done("");
            return;
        }
        if (t.matches(RESUME)) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY);
            reply.done("");
            return;
        }
        if (hasGemini() || QUESTION.matcher(t).matches()) {
            smart(t, null, reply);
            return;
        }
        reply.done(Personality.dontKnow(p) + " Si pones tu clave de Gemini en Ajustes, "
                + "puedo responder casi cualquier cosa.");
    }

    // ------------------------------------------------- Gemini y Wikipedia

    /** Busca un botón o cosa en la pantalla que Jueves está mirando. Devuelve x e y de 0 a 1, o null. */
    private float[] findOnScreen(String label) throws Exception {
        byte[] jpeg = ScreenWatch.frame();
        if (jpeg == null) return null;
        org.json.JSONArray parts = new org.json.JSONArray().put(Gemini.jpegPart(jpeg));
        Gemini.MODEL_ORDER.set(Gemini.LITE_FIRST);
        String a;
        try {
            a = Gemini.lookManyQuick(Prefs.get(ctx, Prefs.KEY_GEMINI, ""),
                    "Ubicas elementos en capturas de pantalla de un teléfono. Responde solo con dos números entre 0 y 1 "
                            + "separados por coma: x,y del centro del elemento (0,0 es arriba a la izquierda). "
                            + "Si no está, responde NO.",
                    "¿Dónde está «" + label + "»?", parts);
        } finally {
            Gemini.MODEL_ORDER.remove();
        }
        return parsePoint(a);
    }

    static float[] parsePoint(String a) {
        if (a == null) return null;
        Matcher m = Pattern.compile("(0(?:[.,]\\d+)?|1(?:[.,]0+)?)\\s*[,;]\\s*(0(?:[.,]\\d+)?|1(?:[.,]0+)?)").matcher(a.replace(" ,", ","));
        if (!m.find()) return null;
        try {
            float x = Float.parseFloat(m.group(1).replace(',', '.'));
            float y = Float.parseFloat(m.group(2).replace(',', '.'));
            return x >= 0 && x <= 1 && y >= 0 && y <= 1 ? new float[]{x, y} : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private boolean hasGemini() {
        return !Prefs.get(ctx, Prefs.KEY_GEMINI, "").isEmpty();
    }

    /**
     * Preguntas libres. Con clave de Gemini le pregunta a Gemini; si no hay clave o Gemini
     * falla, busca en Wikipedia cuando se pueda.
     */
    /** Quien quiere la primera frase apenas llega (para hablar antes de que termine). Solo por voz. */
    private volatile java.util.function.Consumer<String> early;

    void setEarly(java.util.function.Consumer<String> e) {
        early = e;
    }

    private void smart(String t, String topic, Reply reply) {
        final String key = Prefs.get(ctx, Prefs.KEY_GEMINI, "");
        // Una sola orden en español: la primera frase se puede decir mientras llega el resto.
        final java.util.function.Consumer<String> first = raw != null && original == null ? early : null;
        final String question = original != null ? original : raw != null ? raw : t;
        aiAnswered = true;
        final String place = Prefs.get(ctx, Prefs.KEY_CITY, Prefs.get(ctx, Prefs.KEY_PLACE, ""));
        final int persona = Personality.current(ctx);
        lastQuestion = question;
        final String about = incognito ? "" : Memory.forAi(ctx);
        final boolean voice = background;
        online(() -> {
            final boolean[] sent = {false};
            if (first != null) Gemini.ON_TEXT.set(partial -> {
                if (sent[0]) return;
                String s = Talk.firstSentence(partial);
                if (s == null) return;
                sent[0] = true;
                main.post(() -> first.accept(s));
            });
            try {
                String a = smartAnswer(key, question, place, persona, t, topic, about, voice, this::tellProgress);
                lastAnswer = Talk.plain(a);
                return a;
            } finally {
                Gemini.ON_TEXT.remove();
            }
        }, "No pude buscar eso. Revisa la conexión a internet.", reply);
    }

    private static String smartAnswer(String key, String question, String place, int persona, String t,
                                      String topic, String about, boolean voice,
                                      java.util.function.Consumer<String> wait) throws Exception {
        if (!key.isEmpty()) {
            try {
                return Gemini.ask(key, question, place, persona, about, voice, wait);
            } catch (Gemini.GeminiException e) {
                if (topic == null) return e.getMessage();
                return e.getMessage() + " En Wikipedia dice: " + Knowledge.wikipedia(topic);
            }
        }
        if (topic != null) return Knowledge.wikipedia(topic);
        String a = Knowledge.wikipedia(t);
        return a.startsWith("No encontré") ? "No sé la respuesta a eso." : "Según Wikipedia: " + a;
    }

    // ------------------------------------------------- crear PDF, Word e imágenes

    private static final java.util.Random random = new java.util.Random();

    private static String oneOf(String... options) {
        return options[random.nextInt(options.length)];
    }

    private void create(String[] req, Reply reply) {
        final String type = req[0];
        final String subject = req[1];
        final String key = Prefs.get(ctx, Prefs.KEY_GEMINI, "");
        final String request = raw != null ? raw : subject;
        if (type.matches("pptx|chart|video|canva")) {
            createMore(type, subject, key, request, reply);
            return;
        }
        if (type.matches("xlsx|csv|txt")) {
            createTable(type, subject, key, request, reply);
            return;
        }
        if (type.equals("image")) {
            tellProgress(oneOf("Dame un momento, estoy dibujando.", "Manos a la obra. La imagen tarda un poquito.",
                    "Ok, preparando la imagen. Se demora unos segundos."));
            io.execute(() -> {
                Uri uri = null;
                String error = null;
                try {
                    String prompt;
                    boolean enhance = key.isEmpty();
                    try {
                        prompt = key.isEmpty() ? Knowledge.toEnglish(subject) : Gemini.imagePrompt(key, request);
                    } catch (Exception e) {
                        prompt = Knowledge.toEnglish(subject);
                        enhance = true;
                    }
                    uri = Creator.image(ctx, prompt, subject, Places.plain(request), enhance, key);
                } catch (Creator.CreateException e) {
                    error = e.getMessage();
                } catch (Exception e) {
                    error = netError(e, "No pude hacer la imagen. Revisa la conexión a internet.");
                }
                finish(uri, Creator.JPG, error, oneOf("Lista la imagen.", "Aquí está tu imagen.", "Terminé el dibujo.")
                        + nanoNote(key), reply);
            });
            return;
        }

        final boolean pdf = type.equals("pdf");
        final String kind = pdf ? "PDF" : "Word";
        String local = null;
        if (subject.equals(Extras.NOTES)) {
            String notes = Prefs.get(ctx, Prefs.KEY_NOTES, "");
            if (notes.isEmpty()) {
                reply.done("No tienes notas todavía. Dime por ejemplo: anota que tengo que estudiar.");
                return;
            }
            local = "# Mis notas\n- " + notes.replace("\n", "\n- ");
        } else if (subject.equals(Extras.SHOPPING)) {
            String list = Prefs.get(ctx, Prefs.KEY_SHOPPING, "");
            if (list.isEmpty()) {
                reply.done("La lista de compras está vacía.");
                return;
            }
            local = "# Lista de compras\n- " + list.replace("\n", "\n- ");
        } else if (subject.equals(Extras.LAST)) {
            if (lastAnswer.isEmpty()) {
                reply.done("Todavía no te he respondido nada que guardar. Pregúntame algo primero.");
                return;
            }
            local = "# " + Creator.capital(lastQuestion) + "\n" + lastAnswer;
        } else if (subject.isEmpty()) {
            reply.done("¿Sobre qué hago el " + kind + "? Por ejemplo: hazme un " + kind + " sobre los volcanes.");
            return;
        }
        final String ready = local;
        if (ready == null) tellProgress(oneOf("Escribiendo tu " + kind + ". Me demoro unos segundos.",
                "Claro. Armando el " + kind + ".", "Ok, voy con el " + kind + "."));
        io.execute(() -> {
            Uri uri = null;
            String error = null;
            String note = "";
            try {
                String text = ready;
                if (text == null && !key.isEmpty()) {
                    try {
                        text = Gemini.writeDocument(key, request);
                    } catch (Gemini.GeminiException e) {
                        note = " " + e.getMessage() + " Lo hice con Wikipedia.";
                    }
                }
                if (text == null) {
                    text = Knowledge.wikipediaArticle(subject);
                    if (text != null && note.isEmpty()) note = " Lo armé con Wikipedia; con Gemini queda más completo.";
                }
                if (text == null) {
                    error = "No encontré información sobre " + subject + ". Con tu clave de Gemini lo puedo escribir yo.";
                } else {
                    uri = pdf ? Creator.pdf(ctx, text, subject) : Creator.docx(ctx, text, subject);
                }
            } catch (Creator.CreateException e) {
                error = e.getMessage();
            } catch (Exception e) {
                error = netError(e, "No pude hacer el " + kind + ". Revisa la conexión a internet.");
            }
            finish(uri, pdf ? Creator.PDF : Creator.DOCX, error, "Listo tu " + kind + "." + note, reply);
        });
    }

    /** "Ponle un sombrero", "hazla estilo anime", "cámbiale el fondo": editar la foto, no describirla. */
    static boolean editsPhoto(String t) {
        return t.matches("^(editala|edita|editame|ponle|ponme|agregale|anadele|quitale|sacale|borrale|cambiale|cambia|hazla|hazlo"
                + "|convierte|conviertela|transformala|transforma|mejora|mejorala|arreglala|pintala|dibujale|vuelvela"
                + "|dejala|quita|saca|borra|agrega|anade)\\b.*")
                && !t.matches(".*\\b(texto|que dice|traduce|traducela|resume|resumela|resumen|describe|describela|explica|explicame)\\b.*")
                || t.matches(".*\\b(estilo (anime|pixar|caricatura|comic|acuarela|oleo|cyberpunk|ghibli|lego|realista)"
                + "|en blanco y negro|sin fondo|fondo (blanco|negro|de)|edita(la|r)? (la|esta) foto)\\b.*");
    }

    /** Edita una foto con Nano Banana y tu clave. Si tu clave no lo trae, lo dice claro. */
    private void editPhoto(Attach.Item photo, String asked, String key, Reply reply) {
        tellProgress(oneOf("Editando la foto. Se demora unos segundos.", "Manos a la obra con tu foto.",
                "Ok, voy con la foto."));
        io.execute(() -> {
            Uri uri = null;
            String error = null;
            try {
                byte[] src = Creator.toJpeg(Attach.bytes(photo));
                if (src == null) {
                    error = "No pude abrir esa foto.";
                } else {
                    int[] wh = Slides.imageSize(src);
                    String aspect = wh[0] <= 0 ? "1:1" : wh[0] * 10 / Math.max(1, wh[1]) >= 15 ? "16:9"
                            : wh[0] * 10 / Math.max(1, wh[1]) >= 12 ? "4:3" : wh[1] * 10 / Math.max(1, wh[0]) >= 15 ? "9:16"
                            : wh[1] * 10 / Math.max(1, wh[0]) >= 12 ? "3:4" : "1:1";
                    byte[] out = Gemini.nanoBanana(key, "Edita esta foto: " + asked + ". Mantén a las personas y lo "
                            + "demás igual salvo lo que se pide, con calidad fotográfica.", aspect, src);
                    byte[] jpg = out == null ? null : Creator.toJpeg(out);
                    if (jpg != null) {
                        uri = Creator.picture(ctx, jpg, "Foto editada");
                    } else if ("quota".equals(Gemini.nanoWhy) || Gemini.nanoResting()) {
                        error = "Para editar fotos uso Nano Banana, el modelo de imágenes de Google, y tu clave gratis de "
                                + "Gemini no lo trae. Con una clave con facturación activa sí funciona. Mientras, te puedo "
                                + "describir la foto o hacer una imagen nueva desde cero.";
                    } else if ("refused".equals(Gemini.nanoWhy)) {
                        error = "Gemini no quiso hacer ese cambio en la foto. Prueba pidiéndolo de otra forma.";
                    } else {
                        error = "No pude editar la foto. Revisa la conexión a internet y prueba otra vez.";
                    }
                }
            } catch (Exception e) {
                error = netError(e, "No pude editar la foto. Revisa la conexión a internet.");
            }
            finish(uri, Creator.JPG, error, oneOf("Lista tu foto.", "Aquí está la foto editada.", "Listo el cambio."), reply);
        });
    }

    /** Una sola vez: avisa que tu clave gratis de Gemini no trae Nano Banana y que usé el servicio gratis. */
    private String nanoNote(String key) {
        if (key.isEmpty() || !"free".equals(Creator.lastEngine) || !"quota".equals(Gemini.nanoWhy)) return "";
        if (Prefs.get(ctx, "nano_told", "").equals("1")) return "";
        Prefs.set(ctx, "nano_told", "1");
        return " Tu clave gratis de Gemini no trae Nano Banana, así que la hice con el servicio gratis.";
    }

    /** PowerPoint, gráfico suelto o video. */
    private void createMore(String type, String subject, String key, String request, Reply reply) {
        if (type.equals("video")) {
            reply.done("Videos todavía no puedo hacer: el modelo de video de Google, Veo, solo funciona pagando y no "
                    + "viene en la clave gratis. Lo que sí hago es una imagen, un PowerPoint o un gráfico. ¿Te sirve alguno?");
            return;
        }
        if (type.equals("chart")) {
            if (key.isEmpty()) {
                reply.done("Para los gráficos necesito tu clave de Gemini: con ella busco los datos y los dibujo. "
                        + "La agregas en Ajustes, Gemini.");
                return;
            }
            if (subject.isEmpty()) {
                reply.done("¿De qué hago el gráfico? Por ejemplo: hazme un gráfico de la población de Chile por año.");
                return;
            }
            tellProgress(oneOf("Buscando los datos y dibujando el gráfico.", "Ok, armando el gráfico.",
                    "Voy con el gráfico. Me demoro unos segundos."));
            io.execute(() -> {
                Uri uri = null;
                String error = null;
                String note = "";
                try {
                    org.json.JSONObject o = jsonIn(Gemini.chartData(key, request));
                    if (o == null) o = jsonIn(Gemini.chartData(key, request + "\n\nResponde solo el JSON, sin nada más."));
                    Slides.Chart c = o == null ? null : Slides.chartFrom(o);
                    if (o == null) {
                        error = "No me salieron los datos para ese gráfico. Dímelos tú, por ejemplo: gráfico de mis gastos "
                                + "con arriendo 300, comida 150 y transporte 40.";
                    } else if (c == null) {
                        error = "No encontré datos confiables para ese gráfico. Prueba con otro tema o dime los números.";
                    } else {
                        String title = o.optString("title", "").trim();
                        if (title.isEmpty()) title = Creator.capital(subject);
                        note = o.optString("text", "").trim();
                        byte[] jpg = ChartPic.render(ctx, c, title, note, o.optString("source", "").trim());
                        uri = Creator.picture(ctx, jpg, "Gráfico " + title);
                    }
                } catch (Gemini.GeminiException e) {
                    error = e.getMessage();
                } catch (Exception e) {
                    error = netError(e, "No pude hacer el gráfico. Revisa la conexión a internet.");
                }
                finish(uri, Creator.JPG, error, "Listo el gráfico." + (note.isEmpty() ? "" : " " + note), reply);
            });
            return;
        }
        // PowerPoint (y Canva: Canva importa el PowerPoint gratis y ahí lo editas)
        final boolean canva = type.equals("canva");
        if (subject.isEmpty()) {
            reply.done(canva ? "¿Sobre qué hago el diseño para Canva? Por ejemplo: hazme una presentación en Canva sobre los volcanes."
                    : "¿Sobre qué hago la presentación? Por ejemplo: hazme un PowerPoint sobre el sistema solar.");
            return;
        }
        tellProgress(oneOf("Armando tu PowerPoint. Me demoro un poco, que lleva portada y gráficos.",
                "Manos a la obra con la presentación.", "Ok, preparando las diapositivas."));
        io.execute(() -> {
            Uri uri = null;
            String error = null;
            String note = "";
            try {
                Slides.Deck deck = null;
                if (!key.isEmpty()) {
                    try {
                        deck = Slides.fromJson(Gemini.deck(key, request), subject);
                    } catch (Gemini.GeminiException e) {
                        String why = String.valueOf(e.getMessage());
                        note = why.startsWith("No me salió bien")
                                ? " Gemini no la armó bien esta vez, así que la hice con Wikipedia."
                                : " " + why + " La armé con Wikipedia.";
                    }
                }
                if (deck == null) {
                    String text = Knowledge.wikipediaArticle(subject);
                    if (text == null) {
                        error = "No encontré información sobre " + subject + ". Con tu clave de Gemini la puedo escribir yo.";
                    } else {
                        deck = Slides.fromText(text, subject);
                        if (note.isEmpty()) note = " La armé con Wikipedia; con Gemini queda mucho más completa.";
                    }
                }
                if (deck != null) {
                    deck.cover = Creator.coverImage(key, deck.coverPrompt.isEmpty() ? Knowledge.toEnglish(subject) : deck.coverPrompt);
                    uri = Creator.pptx(ctx, deck);
                    int n = deck.items.size() + 1;
                    note = " Son " + n + " diapositivas." + note;
                }
            } catch (Creator.CreateException e) {
                error = e.getMessage();
            } catch (Exception e) {
                error = netError(e, "No pude hacer la presentación. Revisa la conexión a internet.");
            }
            if (canva && uri != null) {
                final Uri u = uri;
                final String n = note;
                main.post(() -> {
                    if (!blockedInBackground() && Creator.openInCanva(ctx, u, Slides.MIME)) {
                        reply.done("Listo. Hice la presentación y la abrí en Canva para que la edites." + n);
                    } else {
                        finish(u, Slides.MIME, null, "Listo tu presentación. No encontré Canva en el teléfono: si la "
                                + "instalas (es gratis), ábrela ahí con Crear un diseño, Importar archivo." + n, reply);
                    }
                });
                return;
            }
            finish(uri, Slides.MIME, error, "Listo tu PowerPoint." + note, reply);
        });
    }

    /** Excel (.xlsx), CSV o texto (.txt): de tus notas, la lista de compras, lo último que dije o un tema con Gemini. */
    private void createTable(String type, String subject, String key, String request, Reply reply) {
        final String kind = type.equals("xlsx") ? "Excel" : type.equals("csv") ? "CSV" : "archivo de texto";
        final List<String> local = new ArrayList<>();
        String title = null;
        if (subject.equals(Extras.NOTES) || subject.equals(Extras.SHOPPING)) {
            boolean notes = subject.equals(Extras.NOTES);
            String all = Prefs.get(ctx, notes ? Prefs.KEY_NOTES : Prefs.KEY_SHOPPING, "");
            for (String line : all.split("\n")) if (!line.trim().isEmpty()) local.add(line.trim());
            if (local.isEmpty()) {
                reply.done(notes ? "No tienes notas todavía. Dime por ejemplo: anota que tengo que estudiar."
                        : "La lista de compras está vacía.");
                return;
            }
            title = notes ? "Mis notas" : "Lista de compras";
        } else if (subject.equals(Extras.LAST)) {
            if (lastAnswer.isEmpty()) {
                reply.done("Todavía no te he respondido nada que guardar. Pregúntame algo primero.");
                return;
            }
        } else if (subject.isEmpty()) {
            reply.done(type.equals("txt") ? "¿Qué escribo en el archivo de texto? Por ejemplo: hazme un txt con un resumen de la fotosíntesis."
                    : "¿De qué hago la planilla? Por ejemplo: hazme un Excel con mi presupuesto del mes.");
            return;
        }
        if (title == null && key.isEmpty() && !type.equals("txt") && !subject.equals(Extras.LAST)
                && Xlsx.template(request) == null) {
            reply.done("Para armar una planilla sobre un tema necesito tu clave de Gemini (gratis, en Ajustes). "
                    + "Sin clave sí puedo pasar a " + kind + " tus notas o tu lista de compras.");
            return;
        }
        final String fixedTitle = title;
        if (fixedTitle == null) tellProgress(oneOf("Armando tu " + kind + ".", "Ok, voy con el " + kind + ".",
                "Dame unos segundos para el " + kind + "."));
        io.execute(() -> {
            Uri uri = null;
            String error = null;
            String note = "";
            String mime = type.equals("xlsx") ? Xlsx.MIME : type.equals("csv") ? Creator.CSV : Creator.TXT;
            try {
                if (type.equals("txt")) {
                    String text;
                    if (fixedTitle != null) text = "# " + fixedTitle + "\n- " + String.join("\n- ", local);
                    else if (subject.equals(Extras.LAST)) text = "# " + Creator.capital(lastQuestion) + "\n" + lastAnswer;
                    else if (!key.isEmpty()) text = Gemini.writeDocument(key, request);
                    else {
                        text = Knowledge.wikipediaArticle(subject);
                        if (text != null) note = " Lo armé con Wikipedia; con Gemini queda más completo.";
                    }
                    if (text == null) error = "No encontré información sobre " + subject + ". Con tu clave de Gemini lo escribo yo.";
                    else uri = Creator.txt(ctx, text, subject);
                } else {
                    Xlsx.Book book;
                    if (fixedTitle != null) {
                        book = Xlsx.list(fixedTitle, fixedTitle.equals("Mis notas") ? "Nota" : "Producto", local,
                                !fixedTitle.equals("Mis notas"));
                    } else {
                        String ask = subject.equals(Extras.LAST)
                                ? "Pasa esto a una tabla ordenada:\n" + lastQuestion + "\n" + lastAnswer : request;
                        if (key.isEmpty() && !subject.equals(Extras.LAST)) {
                            book = Xlsx.template(request);
                            note = " Te dejé una plantilla lista para llenar. Con tu clave de Gemini la armo a tu medida.";
                        } else if (key.isEmpty()) {
                            List<String> lines = new ArrayList<>();
                            for (String l : lastAnswer.split("\n")) {
                                String x = l.replaceFirst("^[-*•\\d.)\\s]+", "").trim();
                                if (!x.isEmpty()) lines.add(x);
                            }
                            book = Xlsx.list(Creator.capital(lastQuestion), "Respuesta", lines, false);
                        } else {
                            String json = Gemini.once(key, Xlsx.PROMPT, ask);
                            book = Xlsx.fromReply(json);
                            if (book == null) {
                                // A veces Gemini contesta con texto en vez de la tabla: un segundo intento, más estricto.
                                json = Gemini.once(key, Xlsx.PROMPT, ask + "\n\nResponde solo el JSON, sin nada más.");
                                book = Xlsx.fromReply(json);
                            }
                            if (book == null && !subject.equals(Extras.LAST)) {
                                book = Xlsx.template(request);
                                if (book != null) note = " Te dejé una plantilla lista para llenar.";
                            } else if (book != null) {
                                try {
                                    String text = new org.json.JSONObject(json.substring(json.indexOf('{'), json.lastIndexOf('}') + 1))
                                            .optString("text", "").trim();
                                    if (!text.isEmpty()) note = " " + text;
                                } catch (Exception ignored) {
                                }
                            }
                        }
                    }
                    if (book == null) error = "No me salió una planilla con eso. Dime qué columnas quieres, por ejemplo: "
                            + "un Excel con columnas fecha, gasto y monto.";
                    else uri = type.equals("xlsx") ? Creator.xlsx(ctx, book) : Creator.csv(ctx, book);
                }
            } catch (Gemini.GeminiException e) {
                error = e.getMessage();
            } catch (Creator.CreateException e) {
                error = e.getMessage();
            } catch (Exception e) {
                error = netError(e, "No pude hacer el " + kind + ". Revisa la conexión a internet.");
            }
            finish(uri, mime, error, "Listo tu " + kind + "." + note, reply);
        });
    }

    /** Abre lo recién creado y responde. */
    private void finish(Uri uri, String mime, String error, String okText, Reply reply) {
        main.post(() -> {
            if (uri == null) {
                reply.done(error);
                return;
            }
            String where = " Quedó en " + Creator.where(mime) + ".";
            if (blockedInBackground()) {
                reply.done(okText + where + " Lo ves en el chat de Jueves.");
                return;
            }
            if (Creator.open(ctx, uri, mime)) {
                reply.done(okText + where);
            } else {
                reply.done(okText + where + (Creator.DOCX.equals(mime)
                        ? " No encontré una app que abra Word. Puedes instalar Word o Google Docs."
                        : Slides.MIME.equals(mime) ? " No encontré una app que abra PowerPoint. Puedes instalar PowerPoint o "
                        + "Presentaciones de Google."
                        : Xlsx.MIME.equals(mime) || Creator.CSV.equals(mime) ? " No encontré una app que abra planillas. "
                        + "Puedes instalar Excel o Hojas de cálculo de Google." : ""));
            }
        });
    }

    /** "abre la última imagen", "comparte el PDF". */
    private boolean lastCreation(String t, Reply reply) {
        boolean open = t.matches("^(abre|abreme|muestrame|ensename|ver) (la ultima imagen|el ultimo pdf|el ultimo word"
                + "|el ultimo documento|lo ultimo que (hiciste|creaste|dibujaste)|la imagen|el pdf|el word|el documento"
                + "|el powerpoint|el ultimo powerpoint|la presentacion|la ultima presentacion|el grafico|el ultimo grafico"
                + "|el excel|el ultimo excel|la planilla|la ultima planilla|el csv|el txt|el archivo de texto"
                + "|mis creaciones|la foto que hiciste)$");
        boolean share = t.matches("^(comparte|compartir|compartelo|compartela|envia|mandame) (eso|la imagen|el pdf|el word"
                + "|el documento|lo ultimo|la ultima imagen|el ultimo pdf|el ultimo documento|el powerpoint|la presentacion"
                + "|el grafico|el excel|la planilla|el csv|el txt)$")
                || t.matches("^(compartelo|compartela)$");
        if (!open && !share) return false;
        String want = t.contains("imagen") || t.contains("foto") || t.contains("grafico") ? Creator.JPG : t.contains("pdf") ? Creator.PDF
                : t.contains("word") ? Creator.DOCX : t.matches(".*\\b(power ?point|presentacion)\\b.*") ? Slides.MIME
                : t.matches(".*\\b(excel|planilla)\\b.*") ? Xlsx.MIME : t.contains("csv") ? Creator.CSV
                : t.matches(".*\\b(txt|archivo de texto)\\b.*") ? Creator.TXT : null;
        String[] found = null;
        for (String[] c : Creator.recent(ctx)) {
            if (want == null || want.equals(c[2])) {
                found = c;
                break;
            }
        }
        if (found == null) {
            reply.done("Todavía no he creado nada de eso. Pídeme por ejemplo: dibuja un gato astronauta.");
            return true;
        }
        if (blockedInBackground()) {
            reply.done(NEED_OVERLAY);
            return true;
        }
        Uri uri = Uri.parse(found[0]);
        boolean ok = open ? Creator.open(ctx, uri, found[2]) : Creator.share(ctx, uri, found[2]);
        reply.done(ok ? "" : "No pude abrir " + found[1] + ". Puede que lo hayas borrado.");
        return true;
    }

    // ------------------------------------------------- ajustes rápidos, pantalla, calendario

    private String settingsPanel(String panel, String t) {
        if (blockedInBackground()) return NEED_OVERLAY;
        boolean q = Build.VERSION.SDK_INT >= 29;
        Intent i;
        String say;
        switch (panel) {
            case "wifi":
                i = new Intent(q ? Settings.Panel.ACTION_WIFI : Settings.ACTION_WIFI_SETTINGS);
                say = "Te abrí el wifi. Android no deja que las apps lo prendan solas, así que toca el interruptor.";
                break;
            case "bluetooth":
                i = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
                say = "Te abrí el bluetooth. Toca el interruptor.";
                break;
            case "datos":
                i = new Intent(q ? Settings.Panel.ACTION_INTERNET_CONNECTIVITY : Settings.ACTION_WIRELESS_SETTINGS);
                say = "Te abrí la conexión a internet.";
                break;
            case "avion":
                i = new Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS);
                say = "Te abrí el modo avión.";
                break;
            case "brillo":
                i = new Intent(Settings.ACTION_DISPLAY_SETTINGS);
                say = "Te abrí la pantalla para que cambies el brillo.";
                break;
            default:
                i = new Intent(Settings.ACTION_SOUND_SETTINGS);
                say = t.contains("no molestar") ? "Te abrí el sonido: ahí está No molestar, tócalo para prenderlo."
                        : "Te abrí el sonido.";
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return start(i) ? say : "No pude abrir esos ajustes.";
    }

    /** Lo que viene de tus mensajes o de la pantalla: si no quieres que se lea en voz alta, va marcado como privado. */
    private String privately(String text) {
        return Prefs.on(ctx, Prefs.KEY_SPEAK_PRIVATE, false) ? text : Talk.PRIVATE + text;
    }

    private void summarizeScreen(String t, Reply reply) {
        if (!JuevesAccessibility.isOn()) {
            reply.done(NEED_ACCESS);
            return;
        }
        final String key = Prefs.get(ctx, Prefs.KEY_GEMINI, "");
        if (key.isEmpty()) {
            reply.done("Para resumir la pantalla necesito tu clave de Gemini. Sin ella te la puedo leer: di lee la pantalla.");
            return;
        }
        final String screen = JuevesAccessibility.screenText(4000);
        if (screen == null || screen.isEmpty()) {
            reply.done("No veo texto en la pantalla.");
            return;
        }
        final String request = raw != null ? raw : t;
        final String place = Prefs.get(ctx, Prefs.KEY_CITY, Prefs.get(ctx, Prefs.KEY_PLACE, ""));
        final int persona = Personality.current(ctx);
        tellProgress("Déjame ver.");
        online(() -> {
            String a = Gemini.forSpeech(Gemini.once(key, Gemini.systemFor(place, persona),
                    "Este es el texto que se ve ahora en la pantalla del teléfono:\n\n" + screen
                            + "\n\nEl usuario pide: " + request));
            lastAnswer = a;
            lastQuestion = "Lo que había en la pantalla";
            return privately(a);
        }, "No pude revisar la pantalla. Revisa la conexión a internet.", reply);
    }

    /** Abre la app de calendario en ese día. Jueves no lee tu calendario: solo te lleva al día. */
    private String openAgenda(String when) {
        if (blockedInBackground()) return NEED_OVERLAY;
        Calendar c = Calendar.getInstance();
        String w = when.replaceFirst("^el ", "");
        String said;
        if (w.equals("mañana")) {
            c.add(Calendar.DAY_OF_MONTH, 1);
            said = "de mañana";
        } else if (w.equals("pasado mañana")) {
            c.add(Calendar.DAY_OF_MONTH, 2);
            said = "de pasado mañana";
        } else if (w.equals("hoy")) {
            said = "de hoy";
        } else {
            String[] days = {"domingo", "lunes", "martes", "miercoles", "jueves", "viernes", "sabado"};
            int target = java.util.Arrays.asList(days).indexOf(w) + 1;
            int diff = (target - c.get(Calendar.DAY_OF_WEEK) + 7) % 7;
            c.add(Calendar.DAY_OF_MONTH, diff);
            said = diff == 0 ? "de hoy" : "del " + new SimpleDateFormat("EEEE d", ES).format(c.getTime());
        }
        c.set(Calendar.HOUR_OF_DAY, 9);
        c.set(Calendar.MINUTE, 0);
        Intent i = new Intent(Intent.ACTION_VIEW)
                .setData(android.net.Uri.parse("content://com.android.calendar/time/" + c.getTimeInMillis()))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return start(i) ? "Te abrí tu calendario " + said + ". Ahí ves todo lo que tienes."
                : "No encontré una app de calendario.";
    }

    private String calendar(Object[] e) {
        if (blockedInBackground()) return NEED_OVERLAY;
        String title = (String) e[0];
        int hour = (Integer) e[4];
        Calendar c = Calendar.getInstance();
        c.set((Integer) e[1], (Integer) e[2], (Integer) e[3], hour < 0 ? 9 : hour, (Integer) e[5], 0);
        Intent i = new Intent(Intent.ACTION_INSERT)
                .setData(android.provider.CalendarContract.Events.CONTENT_URI)
                .putExtra(android.provider.CalendarContract.Events.TITLE, title)
                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, c.getTimeInMillis())
                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, c.getTimeInMillis() + 3600000L)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (hour < 0) i.putExtra(android.provider.CalendarContract.EXTRA_EVENT_ALL_DAY, true);
        String day = new SimpleDateFormat("EEEE d 'de' MMMM", ES).format(c.getTime());
        if (!start(i)) return "No encontré una app de calendario.";
        return "Te dejé listo «" + title + "» para el " + day
                + (hour < 0 ? "" : ", a las " + TextTools.clockText(hour, (Integer) e[5]))
                + ". Toca guardar en el calendario.";
    }

    // ------------------------------------------------- lista de compras

    private boolean shopping(String t, Reply reply) {
        List<String> add = Extras.shoppingAdd(t);
        List<String> remove = add == null ? Extras.shoppingRemove(t) : null;
        boolean read = add == null && remove == null && Extras.shoppingRead(t);
        boolean clear = add == null && remove == null && !read && Extras.shoppingClear(t);
        if (add == null && remove == null && !read && !clear) return false;
        String all = Prefs.get(ctx, Prefs.KEY_SHOPPING, "");
        List<String> list = new java.util.ArrayList<>();
        if (!all.isEmpty()) Collections.addAll(list, all.split("\n"));
        if (clear) {
            Prefs.set(ctx, Prefs.KEY_SHOPPING, "");
            Prefs.set(ctx, Sheets.KEY_SHOPPING_DONE, "");
            reply.done("Listo, borré la lista de compras.");
            return true;
        }
        if (read) {
            String doneRaw = Prefs.get(ctx, Sheets.KEY_SHOPPING_DONE, "");
            if (!doneRaw.isEmpty()) for (String d : doneRaw.split("\n")) list.remove(d.trim());
            reply.done(list.isEmpty() ? "La lista de compras está vacía."
                    : (list.size() == 1 ? "En la lista hay una cosa: " : "En la lista hay " + list.size() + " cosas: ")
                    + Extras.join(list) + ".");
            return true;
        }
        if (add != null) {
            List<String> added = new java.util.ArrayList<>();
            for (String item : add) {
                if (!list.contains(item)) {
                    list.add(item);
                    added.add(item);
                }
            }
            Prefs.set(ctx, Prefs.KEY_SHOPPING, String.join("\n", list));
            String doneRaw = Prefs.get(ctx, Sheets.KEY_SHOPPING_DONE, "");
            if (!doneRaw.isEmpty()) {
                List<String> done = new java.util.ArrayList<>(java.util.Arrays.asList(doneRaw.split("\n")));
                if (done.removeAll(add)) Prefs.set(ctx, Sheets.KEY_SHOPPING_DONE, String.join("\n", done));
            }
            reply.done(added.isEmpty() ? "Eso ya estaba en la lista." : "Agregué " + Extras.join(added) + " a la lista.");
            return true;
        }
        List<String> gone = new java.util.ArrayList<>();
        for (String item : remove) {
            if (list.remove(item)) gone.add(item);
        }
        Prefs.set(ctx, Prefs.KEY_SHOPPING, String.join("\n", list));
        reply.done(gone.isEmpty() ? "Eso no estaba en la lista." : "Saqué " + Extras.join(gone) + " de la lista.");
        return true;
    }

    // ------------------------------------------------- llamar, mapa, ubicación

    private String call(String who) {
        if (blockedInBackground()) return NEED_OVERLAY;
        String digits = TextTools.wordsToDigits(who).replaceAll("[^0-9+]", "");
        String number;
        String name;
        if (digits.length() >= 6) {
            number = digits;
            name = "ese número";
        } else {
            List<String[]> people = AppControl.findContact(ctx, who);
            if (people == null) return "Necesito permiso para ver tus contactos. Abre Jueves y toca Activar manejo de apps.";
            if (people.isEmpty()) return "No encontré a " + who + " en tus contactos.";
            if (people.size() > 1) {
                return "Tengo a " + people.get(0)[0] + " y a " + people.get(1)[0] + ". Dímelo con el nombre completo.";
            }
            number = people.get(0)[1];
            name = people.get(0)[0];
        }
        Intent dial = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return start(dial) ? "Te dejé marcado a " + name + ". Toca llamar." : "No encontré la app de teléfono.";
    }

    private String map(String[] place) {
        if (blockedInBackground()) return NEED_OVERLAY;
        String where = place[0];
        if (place[1].equals("nav")) {
            Intent nav = new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(where)))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (start(nav)) return "Vamos para allá: " + Creator.capital(where) + ".";
        }
        Intent geo = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(where)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return start(geo) ? "Te muestro " + where + " en el mapa." : "No encontré una app de mapas.";
    }

    /** "Dónde compro pan", "qué hay cerca", "guarda dónde estacioné", "llévame al auto". */
    private void nearby(String[] ask, Reply reply) {
        if (!Locator.hasAny(ctx)) {
            if (!blockedInBackground() && start(new Intent(ctx, PlacesActivity.class)
                    .putExtra(PlacesActivity.EXTRA_QUERY, ask[1])
                    .putExtra(PlacesActivity.EXTRA_MODE, ask[0].startsWith("park") ? ask[0] : null)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
                reply.done("Para eso necesito tu ubicación. Dame el permiso en la pantalla que te abrí.");
            } else {
                reply.done("Para eso necesito tu ubicación. Abre Jueves y toca Usar mi ubicación en Ajustes > Ciudad y música.");
            }
            return;
        }
        if (ask[0].equals("park_save")) {
            Locator.current(ctx, loc -> {
                if (loc == null) {
                    reply.done("No pude saber dónde estás. " + Locator.why);
                    return;
                }
                PlacesActivity.saveParking(ctx, loc);
                reply.done(loc.getAccuracy() > 60
                        ? "Listo, lo guardé, pero la señal está débil: puede estar corrido unos metros."
                        : "Listo, guardé dónde dejaste el auto. Cuando quieras volver, dime llévame al auto.");
            });
            return;
        }
        if (ask[0].equals("park_go")) {
            final double[] car = PlacesActivity.parking(ctx);
            if (car == null) {
                reply.done("No tengo guardado dónde estacionaste. La próxima vez dime: guarda dónde estacioné.");
                return;
            }
            Locator.current(ctx, loc -> {
                String when = PlacesActivity.since(car[2]);
                String say;
                if (loc == null) {
                    say = "Lo dejaste " + when + ", pero ahora no sé dónde estás.";
                } else {
                    float d = Locator.distance(loc.getLatitude(), loc.getLongitude(), car[0], car[1]);
                    float b = Locator.bearing(loc.getLatitude(), loc.getLongitude(), car[0], car[1]);
                    say = d < 25 ? "Estás al lado de tu auto."
                            : "Tu auto está a " + Places.distance(d) + " hacia el " + Places.direction(b)
                            + ". Lo dejaste " + when + ".";
                }
                boolean shown = !blockedInBackground() && start(new Intent(ctx, PlacesActivity.class)
                        .putExtra(PlacesActivity.EXTRA_MODE, PlacesActivity.MODE_PARK_GO)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                reply.done(say + (shown ? " Te puse la flecha." : ""));
            });
            return;
        }
        final Places.Need need = ask[1].isEmpty() ? Places.ALL : Places.needFor(ask[1]);
        if (need == null) {
            // No es un tipo de tienda que conozca: que lo busque Google Maps.
            if (blockedInBackground()) {
                reply.done(NEED_OVERLAY);
                return;
            }
            Intent geo = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(ask[1])))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            reply.done(start(geo) ? "Te busco " + ask[1] + " cerca en el mapa." : "No encontré una app de mapas.");
            return;
        }
        tellProgress(need == Places.ALL ? "Miro qué hay cerca..." : "Busco " + need.article + "...");
        Locator.current(ctx, loc -> {
            if (loc == null) {
                reply.done("No pude saber dónde estás. " + Locator.why);
                return;
            }
            io.execute(() -> {
                String say;
                try {
                    Places.Area area = Places.fetch(ctx, loc.getLatitude(), loc.getLongitude(), need);
                    say = Places.summary(area, need);
                } catch (Exception e) {
                    say = netError(e, "No pude conectarme con el mapa. Revisa tu internet.");
                }
                final String text = say;
                main.post(() -> {
                    // El mapa 3D se abre solo si Jueves puede mostrar pantallas (si no, basta con decirlo).
                    if (!blockedInBackground()) {
                        start(new Intent(ctx, PlacesActivity.class)
                                .putExtra(PlacesActivity.EXTRA_NEED, need.label)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    }
                    reply.done(text);
                });
            });
        });
    }

    // ------------------------------------------------------------- herramientas 3D

    private Intent tool(String which) {
        return new Intent(ctx, ToolActivity.class).putExtra(ToolActivity.EXTRA_TOOL, which)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    private void placeReminder(String[] pr, Reply reply) {
        final String what = pr[0], place = pr[1];
        final boolean arrive = pr[2].equals("1");
        if (!PlaceReminders.canWatch(ctx)) {
            reply.done("Para avisarte al llegar necesito tu ubicación precisa. Abre Jueves y toca Usar mi ubicación, y me lo pides de nuevo.");
            return;
        }
        if (PlaceReminders.isHere(place)) {
            Locator.current(ctx, loc -> {
                if (loc == null) {
                    reply.done("No pude ver dónde estás ahora. " + Locator.why);
                    return;
                }
                savePlaceReminder(what, "este lugar", loc.getLatitude(), loc.getLongitude(), arrive, reply);
            });
            return;
        }
        SavedPlaces.Spot s = SavedPlaces.find(ctx, place);
        if (s != null) {
            savePlaceReminder(what, s.name, s.lat, s.lon, arrive, reply);
            return;
        }
        if (place.matches("(casa|mi casa|la casa|hogar|depa|departamento)")) {
            try {
                double lat = Double.parseDouble(Prefs.get(ctx, Prefs.KEY_LAT, ""));
                double lon = Double.parseDouble(Prefs.get(ctx, Prefs.KEY_LON, ""));
                savePlaceReminder(what, "la casa", lat, lon, arrive, reply);
                return;
            } catch (NumberFormatException ignored) {
            }
        }
        reply.done("No tengo guardado " + place + ". Cuando estés ahí dime \"guarda este lugar como " + place
                + "\" y después me lo pides de nuevo.");
    }

    private void savePlaceReminder(String what, String name, double lat, double lon, boolean arrive, Reply reply) {
        PlaceReminders.add(ctx, what, name, lat, lon, arrive);
        String msg = "Listo, " + (arrive ? "cuando llegues a " : "cuando salgas de ") + name + " te recuerdo " + what + ".";
        if (!PlaceReminders.canWatchClosed(ctx)) {
            msg += " Para que funcione con la app cerrada, en los ajustes de Android entra a Jueves, Ubicación, y elige Permitir todo el tiempo.";
        }
        reply.done(msg);
    }

    /** Dónde estás, aunque sea más o menos: el GPS, la última ubicación o la de los ajustes. */
    private void roughLocation(Locator.Callback cb) {
        Locator.current(ctx, loc -> {
            if (loc == null) {
                try {
                    double lat = Double.parseDouble(Prefs.get(ctx, Prefs.KEY_LAT, ""));
                    double lon = Double.parseDouble(Prefs.get(ctx, Prefs.KEY_LON, ""));
                    Location l = new Location("prefs");
                    l.setLatitude(lat);
                    l.setLongitude(lon);
                    l.setAccuracy(5000);
                    loc = l;
                } catch (Exception ignored) {
                }
            }
            cb.got(loc);
        });
    }

    /** Ampolletas y enchufes. Devuelve false si no hay equipos y la frase puede ser otra cosa. */
    private boolean home(String[] ask, Reply reply) {
        final String what = ask[0], name = ask[1], value = ask[2];
        List<Home.Device> all = Home.list(ctx);
        if (all.isEmpty()) {
            boolean lightName = !name.isEmpty() && !name.equals("enchufe") && !name.equals("ventilador") && !name.equals("tele");
            if (what.equals("list") || name.isEmpty() || name.equals("*") || lightName) {
                if (!blockedInBackground()) start(new Intent(ctx, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                reply.done("Todavía no tengo tus luces. Te abrí Mi casa para conectarlas, se hace una sola vez.");
                return true;
            }
            return false;
        }
        if (what.equals("list")) {
            StringBuilder b = new StringBuilder("Tienes " + all.size() + (all.size() == 1 ? " equipo: " : " equipos: "));
            for (int i = 0; i < all.size(); i++) {
                Home.Device d = all.get(i);
                b.append(i == 0 ? "" : i == all.size() - 1 ? " y " : ", ").append(d.name)
                        .append(d.on ? " (prendido)" : " (apagado)");
            }
            if (!blockedInBackground()) start(new Intent(ctx, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            reply.done(b.append('.').toString());
            return true;
        }
        boolean lightWords = !what.equals("on") && !what.equals("off") || name.isEmpty();
        List<Home.Device> targets = Home.pick(all, name, lightWords);
        if (targets.isEmpty() && name.isEmpty()) targets = Home.pick(all, "", false);
        if (targets.isEmpty()) {
            reply.done("No encontré «" + name + "» en Mi casa. Tus equipos se llaman como en la app de tus luces, o como aparecen en Mi casa.");
            return true;
        }
        final List<Home.Device> list = targets;
        tellProgress(list.size() == 1 ? "Un segundo…" : "Voy con " + list.size() + " equipos…");
        io.execute(() -> {
            int ok = 0;
            String err = null;
            for (Home.Device d : list) {
                Home.Order o;
                switch (what) {
                    case "off":
                        o = Home.power(d, false);
                        break;
                    case "bright":
                        o = Home.brightness(d, Integer.parseInt(value));
                        break;
                    case "up":
                        o = Home.brightness(d, Math.min(100, d.brightPct + 25));
                        break;
                    case "down":
                        o = Home.brightness(d, Math.max(5, d.brightPct - 25));
                        break;
                    case "colour":
                        o = Home.colour(d, Integer.parseInt(value), 100);
                        break;
                    case "warm":
                        o = Home.white(d, 0);
                        break;
                    case "cold":
                        o = Home.white(d, Integer.parseInt(value));
                        break;
                    default:
                        o = Home.power(d, true);
                }
                String e = Home.apply(ctx, d, o);
                if (e == null) ok++;
                else err = d.name + " " + e;
            }
            String who = list.size() == 1 ? list.get(0).name : "las " + list.size();
            String done;
            switch (what) {
                case "off":
                    done = "Listo, apagué " + who + ".";
                    break;
                case "colour":
                    done = "Listo, " + who + " en " + Home.colourName(Integer.parseInt(value)) + ".";
                    break;
                case "warm":
                    done = "Listo, luz cálida.";
                    break;
                case "cold":
                    done = "Listo, luz blanca.";
                    break;
                case "bright":
                    done = "Listo, al " + value + " por ciento.";
                    break;
                case "up":
                    done = "Le subí la luz.";
                    break;
                case "down":
                    done = "Le bajé la luz.";
                    break;
                default:
                    done = "Listo, prendí " + who + ".";
            }
            if (ok == 0) done = "No pude: " + err + ".";
            else if (ok < list.size()) done = done + " Uno no respondió: " + err + ".";
            final String say = done;
            main.post(() -> reply.done(say));
        });
        return true;
    }

    /** Sismos, cielo, nivel y lugares. Devuelve false si la frase no era para esto (sigue buscando). */
    private boolean tools(String[] ask, Reply reply) {
        final String what = ask[0], arg = ask[1];
        switch (what) {
            case "level":
                if (blockedInBackground()) reply.done(NEED_OVERLAY);
                else reply.done(start(tool(ToolActivity.LEVEL))
                        ? "Te abrí el nivel. Apoya el teléfono en lo que quieras nivelar." : "No pude abrir el nivel.");
                return true;
            case "spot_list": {
                List<SavedPlaces.Spot> all = SavedPlaces.list(ctx);
                if (all.isEmpty()) {
                    reply.done("No tienes lugares guardados. Cuando estés en uno, dime: guarda este lugar como casa.");
                } else {
                    StringBuilder b = new StringBuilder("Tienes guardados ");
                    for (int i = 0; i < all.size() && i < 8; i++) {
                        if (i > 0) b.append(i == Math.min(all.size(), 8) - 1 ? " y " : ", ");
                        b.append(all.get(i).name);
                    }
                    reply.done(b + ". Dime llévame a y el nombre, y te pongo la flecha.");
                }
                return true;
            }
            case "spot_forget":
                reply.done(SavedPlaces.remove(ctx, arg) ? "Listo, olvidé " + arg + "."
                        : "No tengo ningún lugar guardado como " + arg + ".");
                return true;
            case "spot_save":
                if (!Locator.hasAny(ctx)) {
                    reply.done("Para guardar lugares necesito tu ubicación. Abre Jueves y toca Usar mi ubicación en Ajustes > Ciudad y música.");
                    return true;
                }
                tellProgress("Miro dónde estás...");
                Locator.current(ctx, loc -> {
                    if (loc == null) {
                        reply.done("No pude saber dónde estás. " + Locator.why);
                        return;
                    }
                    String name = SavedPlaces.tidy(arg);
                    SavedPlaces.save(ctx, name, loc.getLatitude(), loc.getLongitude());
                    reply.done("Listo, guardé este lugar como " + name + ". Cuando quieras volver, dime llévame a "
                            + name + "." + (loc.getAccuracy() > 60 ? " La señal estaba débil, así que puede estar corrido unos metros." : ""));
                });
                return true;
            case "spot_go": {
                final SavedPlaces.Spot spot = SavedPlaces.find(ctx, arg);
                if (spot == null) return false;   // no es un lugar tuyo: que lo busque el mapa
                Locator.current(ctx, loc -> {
                    String say;
                    if (loc == null) {
                        say = "No sé dónde estás ahora, pero te abrí la flecha hacia " + spot.name + ".";
                    } else {
                        float d = Locator.distance(loc.getLatitude(), loc.getLongitude(), spot.lat, spot.lon);
                        float b = Locator.bearing(loc.getLatitude(), loc.getLongitude(), spot.lat, spot.lon);
                        say = d < 25 ? "Ya estás en " + spot.name + "."
                                : spot.name + " está a " + Places.distance(d) + " hacia el " + Places.direction(b)
                                + (d < 3000 ? ", unos " + Math.max(1, Math.round(d / 75f)) + " minutos a pie." : ".");
                    }
                    boolean shown = !blockedInBackground() && start(new Intent(ctx, PlacesActivity.class)
                            .putExtra(PlacesActivity.EXTRA_MODE, PlacesActivity.MODE_SPOT_GO)
                            .putExtra(PlacesActivity.EXTRA_SPOT, spot.name)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    reply.done(say + (shown && !say.startsWith("No sé") ? " Te puse la flecha." : ""));
                });
                return true;
            }
            case "quake":
            case "quakes_map":
                tellProgress("Reviso los sismos...");
                roughLocation(loc -> {
                    if (loc == null) {
                        reply.done("Para saber si tembló cerca necesito tu ubicación. En Ajustes toca Usar mi ubicación.");
                        return;
                    }
                    io.execute(() -> {
                        String say;
                        boolean open = what.equals("quakes_map");
                        try {
                            Quakes.Result r = Quakes.fetch(ctx, loc.getLatitude(), loc.getLongitude(), open);
                            say = Quakes.answer(r, System.currentTimeMillis());
                            Quakes.Quake last = r.latest();
                            if (last != null && System.currentTimeMillis() - last.time < 3 * 3600_000L) open = true;
                        } catch (Exception e) {
                            say = netError(e, "No pude revisar los sismos ahora. Revisa tu internet.");
                            open = false;
                        }
                        final String text = say;
                        final boolean show = open;
                        main.post(() -> {
                            if (show && !blockedInBackground()) start(tool(ToolActivity.QUAKES));
                            reply.done(text);
                        });
                    });
                });
                return true;
            case "sun":
            case "moon":
            case "sky":
                roughLocation(loc -> {
                    if (loc == null) {
                        reply.done("No sé dónde estás. En Ajustes de Jueves toca Usar mi ubicación.");
                        return;
                    }
                    long now = System.currentTimeMillis();
                    String say = what.equals("sun") ? Sky.sunAnswer(now, loc.getLatitude(), loc.getLongitude(), arg)
                            : Sky.moonAnswer(now, loc.getLatitude(), loc.getLongitude());
                    if (what.equals("sky")) {
                        boolean shown = !blockedInBackground() && start(tool(ToolActivity.SKY));
                        say = (shown ? "Te abrí el cielo en 3D. " : "")
                                + Sky.sunAnswer(now, loc.getLatitude(), loc.getLongitude(), "set");
                    }
                    reply.done(say);
                });
                return true;
            case "globe": {
                boolean shown = !blockedInBackground() && start(tool(ToolActivity.GLOBE).putExtra("city", arg));
                int i = arg.isEmpty() ? -1 : GlobeView.find(Places.plain(arg));
                long now = System.currentTimeMillis();
                if (i >= 0) {
                    reply.done("En " + GlobeView.CITIES[i][0] + " son las " + GlobeView.clock(i, now) + ", "
                            + GlobeView.offsetText(i, now) + "." + (shown ? " Te lo marqué en el globo." : ""));
                } else {
                    reply.done(shown ? "Te abrí el mundo. La parte iluminada es donde es de día; toca una ciudad para ver su hora."
                            : "No pude abrir el globo.");
                }
                return true;
            }
            case "iss":
                tellProgress("Calculo por dónde pasa...");
                roughLocation(loc -> {
                    if (loc == null) {
                        reply.done("Para saber cuándo pasa sobre ti necesito tu ubicación. En Ajustes toca Usar mi ubicación.");
                        return;
                    }
                    io.execute(() -> {
                        Astro.Tle t = Iss.load(ctx);
                        String say = Iss.answer(t, System.currentTimeMillis(), loc.getLatitude(), loc.getLongitude());
                        main.post(() -> {
                            if (t != null && !blockedInBackground()) start(tool(ToolActivity.ISS));
                            reply.done(say);
                        });
                    });
                });
                return true;
            case "stars":
                roughLocation(loc -> {
                    boolean shown = !blockedInBackground() && start(tool(ToolActivity.STARS).putExtra("goal", arg.isEmpty() ? null : arg));
                    if (arg.isEmpty() || loc == null) {
                        reply.done(shown ? "Levanta el teléfono hacia el cielo y te digo qué es lo que queda en el círculo."
                                : "No pude abrir el cielo.");
                        return;
                    }
                    if (arg.equals("Estación Espacial")) {
                        reply.done(shown ? "Te puse una flecha que apunta a la Estación Espacial. Síguela con el teléfono." : "No pude abrir el cielo.");
                        return;
                    }
                    double[] where = whereInSky(arg, loc.getLatitude(), loc.getLongitude());
                    String name = arg.equals("Acrux") ? "La Cruz del Sur" : arg.equals("Alnilam") ? "Las Tres Marías" : arg;
                    String say;
                    if (where == null) say = "Te abrí el cielo.";
                    else if (where[1] < 0) say = name + " ahora está bajo el horizonte, hacia el " + Sky.direction(where[0]) + ". No se ve.";
                    else say = name + " está hacia el " + Sky.direction(where[0]) + ", a " + Math.round(where[1]) + "° de alto."
                            + (Sky.sun(System.currentTimeMillis(), loc.getLatitude(), loc.getLongitude()).altitude > -4 && !arg.equals("Luna")
                            ? " Con la luz del día cuesta verlo." : "")
                            + (shown ? " Te puse una flecha para encontrarlo." : "");
                    reply.done(say);
                });
                return true;
            case "umbrella":
            case "uv":
            case "clothes":
            case "air":
            case "laundry":
            case "weather_map":
                roughLocation(loc -> {
                    if (loc == null) {
                        reply.done("No sé dónde estás. En Ajustes de Jueves toca Usar mi ubicación.");
                        return;
                    }
                    io.execute(() -> {
                        String say;
                        try {
                            Forecast f = Forecast.fetch(loc.getLatitude(), loc.getLongitude());
                            long now = System.currentTimeMillis();
                            int day = "1".equals(arg) ? 1 : 0;
                            switch (what) {
                                case "uv":
                                    say = f.uvAnswer(now, day);
                                    break;
                                case "clothes":
                                    say = f.clothesAnswer(now, day);
                                    break;
                                case "air":
                                    say = f.airAnswer(now);
                                    break;
                                case "laundry":
                                    say = f.laundryAnswer(now);
                                    break;
                                default:
                                    say = f.rainAnswer(now, day);
                            }
                        } catch (Exception e) {
                            say = netError(e, "No pude ver el pronóstico. Revisa tu internet.");
                        }
                        final String text = say;
                        main.post(() -> {
                            if (what.equals("weather_map") && !blockedInBackground()) {
                                int mode = WeatherView.RAIN;
                                start(tool(ToolActivity.WEATHER).putExtra("mode", mode));
                            }
                            reply.done(text);
                        });
                    });
                });
                return true;
            case "house":
                reply.done(!blockedInBackground() && start(tool(ToolActivity.HOUSE))
                        ? "Te abrí tu casa en 3D. Toca una pieza para prender o apagar sus luces." : "No pude abrir la casa.");
                return true;
            case "lights": {
                List<Home.Device> all = Home.list(ctx);
                if (all.isEmpty()) {
                    reply.done("Todavía no conectas tus luces. Ábrelas en Mi casa, Ajustes de la casa.");
                    return true;
                }
                List<String> on = new ArrayList<>();
                for (Home.Device d : all) if (d.on) on.add(d.name);
                reply.done(on.isEmpty() ? "Según lo último que supe, están todas apagadas."
                        : "Según lo último que supe, " + (on.size() == 1 ? "está prendida " : "están prendidas ") + Extras.join(on)
                        + ". Si quieres, dime apaga todo.");
                return true;
            }
            default:
                return false;
        }
    }

    /** {azimut, altura} de un astro por su nombre, o null. */
    private static double[] whereInSky(String name, double lat, double lon) {
        long now = System.currentTimeMillis();
        if (name.equals("Luna")) {
            Sky.Pos m = Sky.moon(now, lat, lon);
            return new double[]{m.azimuth, m.altitude};
        }
        for (int i = 0; i < Astro.PLANETS.length; i++) {
            if (Astro.PLANETS[i].equals(name)) {
                double[] q = Astro.planet(i, now);
                return Astro.altAz(q[0], q[1], now, lat, lon);
            }
        }
        int s = Astro.star(name);
        if (s < 0) return null;
        return Astro.altAz((Double) Astro.STARS[s][1], (Double) Astro.STARS[s][2], now, lat, lon);
    }

    private void whereAmI(Reply reply) {
        final Location loc = lastKnownLocation(ctx);
        if (loc == null) {
            reply.done("No sé dónde estás. En Ajustes de Jueves toca Usar mi ubicación.");
            return;
        }
        online(() -> {
            if (!android.location.Geocoder.isPresent()) return "No puedo saber la dirección en este teléfono.";
            List<android.location.Address> list = new android.location.Geocoder(ctx, ES)
                    .getFromLocation(loc.getLatitude(), loc.getLongitude(), 1);
            if (list == null || list.isEmpty()) return "No encontré la dirección de donde estás.";
            android.location.Address a = list.get(0);
            String street = a.getThoroughfare() == null ? "" : a.getThoroughfare()
                    + (a.getSubThoroughfare() == null ? "" : " " + a.getSubThoroughfare());
            String area = a.getSubLocality() != null ? a.getSubLocality() : a.getLocality();
            if (street.isEmpty() && area == null) return "No encontré la dirección de donde estás.";
            return "Estás cerca de " + (street.isEmpty() ? "" : street + (area == null ? "" : ", en "))
                    + (area == null ? "" : area) + ".";
        }, "No pude ver la dirección. Revisa la conexión a internet.", reply);
    }

    // ------------------------------------------------- instalar, desinstalar, borrar archivos

    private void install(String name, Reply reply) {
        String clean = name.replaceAll("^(el|la|los|las|a) ", "").trim();
        String pkg = Extras.knownPackage(clean);
        int[] score = new int[1];
        App have = findApp(clean, score);
        if (pkg != null && isInstalled(pkg) && ctx.getPackageManager().getLaunchIntentForPackage(pkg) != null) have = new App(pkg, labelOf(pkg, clean));
        else if (have != null && score[0] < 60) have = null;
        else if (have != null && pkg != null && !have.pkg.equals(pkg)) have = null;
        if (blockedInBackground()) {
            reply.done(have != null ? "Ya tienes " + have.label + " instalada. " + NEED_OVERLAY : NEED_OVERLAY);
            return;
        }
        if (have != null) {
            reply.done(launch(have.pkg) ? "Ya tienes " + have.label + ", así que te la abrí."
                    : "Ya tienes " + have.label + " instalada, pero Android no me dejó abrirla.");
            return;
        }
        // Con el nombre exacto de la app va directo a su página; si no, a la búsqueda.
        String page = pkg != null ? "details?id=" + pkg : "search?q=" + Uri.encode(clean) + "&c=apps";
        Intent store = new Intent(Intent.ACTION_VIEW, Uri.parse("market://" + page))
                .setPackage("com.android.vending").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        boolean ok = start(store);
        if (!ok) ok = start(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/" + page))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        if (!ok) {
            reply.done("No pude abrir la Play Store.");
            return;
        }
        reply.done(pkg != null ? "Te abrí " + Creator.capital(clean) + " en la Play Store. Toca Instalar y listo."
                : "Te busqué " + clean + " en la Play Store. Revisa que sea la app correcta y toca Instalar.");
    }

    private String labelOf(String pkg, String fallback) {
        try {
            PackageManager pm = ctx.getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Exception e) {
            return Creator.capital(fallback);
        }
    }

    private void uninstall(String name, Reply reply) {
        String clean = name.replaceAll("^(el|la|a) ", "");
        App app = findApp(clean);
        if (app == null) {
            reply.done("No encontré la app " + clean + " en el teléfono.");
            return;
        }
        if (app.pkg.equals(ctx.getPackageName())) {
            reply.done("¿Desinstalarme a mí? Eso mejor hazlo tú desde Ajustes, yo no me atrevo.");
            return;
        }
        if (blockedInBackground()) {
            reply.done(NEED_OVERLAY);
            return;
        }
        final App target = app;
        confirmAlways("Voy a desinstalar " + target.label + ". Después Android te muestra su propio aviso"
                + " y tienes que tocar Aceptar.", r -> {
            Intent del = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + target.pkg))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            r.done(start(del) ? "Te dejé el aviso de Android. Toca Aceptar para terminar."
                    : "Android no me dejó desinstalar " + target.label + ".");
        }, reply);
    }

    private void deleteFile(String kind, Reply reply) {
        if (kind.equals("photo") || kind.equals("screenshot")) {
            deleteMedia(kind.equals("screenshot"), reply);
            return;
        }
        String want = kind.equals("image") ? Creator.JPG : kind.equals("pdf") ? Creator.PDF
                : kind.equals("docx") ? Creator.DOCX : null;
        String[] found = null;
        for (String[] c : Creator.recent(ctx)) {
            if (want == null || want.equals(c[2])) {
                found = c;
                break;
            }
        }
        if (found == null) {
            reply.done("No tengo nada de eso para borrar. Solo borro lo que yo creé, la última foto o la última captura.");
            return;
        }
        final String[] file = found;
        confirmAlways("Voy a borrar " + file[1] + " para siempre.", r -> {
            boolean ok;
            try {
                ok = ctx.getContentResolver().delete(Uri.parse(file[0]), null, null) > 0;
            } catch (Exception e) {
                ok = false;
            }
            Creator.forget(ctx, file[0]);
            r.done(ok ? "Listo, borré " + file[1] + "." : "Ese archivo ya no estaba. Lo saqué de la lista.");
        }, reply);
    }

    /** Borra la última foto o captura. Android muestra su propio aviso antes de borrar. */
    private void deleteMedia(boolean screenshot, Reply reply) {
        String what = screenshot ? "la última captura de pantalla" : "la última foto";
        if (Build.VERSION.SDK_INT < 30) {
            reply.done("En esta versión de Android no puedo borrar fotos. Hazlo desde la Galería.");
            return;
        }
        String perm = Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_IMAGES"
                : android.Manifest.permission.READ_EXTERNAL_STORAGE;
        if (ctx.checkSelfPermission(perm) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            reply.done("Para ver tus fotos necesito permiso. Abre Jueves, ve a Ajustes y toca Permitir ver fotos.");
            return;
        }
        Uri found = null;
        long when = 0;
        Uri images = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        String[] cols = {android.provider.MediaStore.MediaColumns._ID,
                android.provider.MediaStore.MediaColumns.DATE_ADDED};
        String where = android.provider.MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?";
        String[] args = {screenshot ? "%Screenshots%" : "DCIM/%"};
        try (android.database.Cursor c = ctx.getContentResolver().query(images, cols, where, args,
                android.provider.MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
            if (c != null && c.moveToFirst()) {
                found = android.content.ContentUris.withAppendedId(images, c.getLong(0));
                when = c.getLong(1) * 1000L;
            }
        } catch (Exception ignored) {
        }
        if (found == null) {
            reply.done(screenshot ? "No encontré capturas de pantalla." : "No encontré fotos de la cámara.");
            return;
        }
        if (blockedInBackground()) {
            reply.done(NEED_OVERLAY);
            return;
        }
        final Uri photo = found;
        String date = new SimpleDateFormat("EEEE d 'a las' HH:mm", ES).format(new Date(when));
        confirmAlways("Voy a borrar " + what + ", del " + date + ". Si quieres revisarla primero, ábrela en"
                + " la Galería. Después Android te pregunta otra vez.", r -> {
            try {
                android.app.PendingIntent pi = android.provider.MediaStore.createDeleteRequest(
                        ctx.getContentResolver(), Collections.singletonList(photo));
                pi.send();
                r.done("Te dejé el aviso de Android. Toca Permitir para borrarla.");
            } catch (Exception e) {
                r.done("Android no me dejó borrarla.");
            }
        }, reply);
    }

    // ------------------------------------------------- manejar otras apps

    private static final String NEED_ACCESS =
            "Para eso activa el manejo de apps: abre Jueves y toca Activar manejo de apps.";

    /** true si la frase era para manejar otra app (y ya respondió). */
    private boolean appControl(String t, Reply reply) {
        String[] wa = AppControl.whatsapp(t);
        if (wa != null) {
            sendWhatsApp(wa[0], AppControl.original(raw, wa[1]), reply);
            return true;
        }
        String waWho = AppControl.whatsappWho(t);
        if (waWho != null) waWho = AppControl.original(raw, waWho)
                .replaceFirst("^La ", "la ").replaceFirst("^El ", "el ").replaceFirst("^Los ", "los ").replaceFirst("^Las ", "las ");
        if (waWho != null) {
            reply.done("¿Qué le digo a " + waWho + "? Dímelo todo junto, por ejemplo: «mándale un WhatsApp a "
                    + waWho + " diciendo que voy en camino».");
            return true;
        }
        final String label = AppControl.tap(t);
        if (label != null) {
            if (!JuevesAccessibility.isOn()) {
                reply.done(NEED_ACCESS);
                return true;
            }
            confirmThen("Voy a tocar «" + label + "».", r -> {
                if (JuevesAccessibility.tap(label)) {
                    r.done("");
                    return;
                }
                // En un juego los botones no tienen nombre: si estoy mirando la pantalla, lo busco con los ojos.
                if (!ScreenWatch.on() || !hasGemini()) {
                    r.done("No encontré «" + label + "» en la pantalla." + (ScreenWatch.on() ? "" : " Si es un juego, dime «mira mi pantalla» y lo busco con los ojos."));
                    return;
                }
                online(() -> {
                    float[] at = findOnScreen(label);
                    if (at == null) return "No veo «" + label + "» en la pantalla.";
                    return JuevesAccessibility.tapAt(at[0], at[1]) ? "Listo, toqué «" + label + "»."
                            : "Lo vi, pero tu teléfono no me dejó tocarlo. Apaga y vuelve a prender a Jueves en Accesibilidad.";
                }, "No pude mirar la pantalla ahora.", r);
            }, reply);
            return true;
        }
        String typed = AppControl.type(t);
        if (typed != null) {
            if (!JuevesAccessibility.isOn()) {
                reply.done(NEED_ACCESS);
                return true;
            }
            final String text = AppControl.original(raw, typed);
            confirmThen("Voy a escribir: " + text + ".", r -> r.done(JuevesAccessibility.type(text)
                    ? "Escrito." : "No encontré dónde escribir en esta pantalla."), reply);
            return true;
        }
        String dir = AppControl.scroll(t);
        String global = dir == null ? AppControl.global(t) : null;
        if (dir == null && global == null) return false;
        if (!JuevesAccessibility.isOn()) {
            reply.done(NEED_ACCESS);
            return true;
        }
        if (dir != null) {
            reply.done(JuevesAccessibility.scroll(dir.equals("forward")) ? "" : "No hay nada que deslizar aquí.");
            return true;
        }
        switch (global) {
            case "back":
                JuevesAccessibility.back();
                reply.done("");
                break;
            case "home":
                JuevesAccessibility.home();
                reply.done("");
                break;
            case "recents":
                JuevesAccessibility.recents();
                reply.done("");
                break;
            case "notifications":
                JuevesAccessibility.notifications();
                reply.done("");
                break;
            case "screenshot":
                // Espera un poco para que no salga la notificación de Jueves hablando.
                main.postDelayed(JuevesAccessibility::screenshot, 600);
                reply.done("Listo, saqué un pantallazo.");
                break;
            case "lock":
                reply.done(JuevesAccessibility.lockScreen() ? "" : "Tu Android no deja bloquear así.");
                break;
            default:
                String text = JuevesAccessibility.screenText(700);
                reply.done(text == null || text.isEmpty() ? "No veo texto en la pantalla." : privately(text));
        }
        return true;
    }

    private void sendWhatsApp(String name, String message, Reply reply) {
        List<String[]> people = AppControl.findContact(ctx, name);
        if (people == null) {
            reply.done("Necesito permiso para ver tus contactos. Abre Jueves y toca Activar manejo de apps.");
            return;
        }
        if (people.isEmpty()) {
            reply.done("No encontré a " + name + " en tus contactos.");
            return;
        }
        if (people.size() > 1) {
            StringBuilder names = new StringBuilder();
            for (int i = 0; i < people.size() && i < 3; i++) {
                if (i > 0) names.append(i == people.size() - 1 || i == 2 ? " y " : ", ");
                names.append(people.get(i)[0]);
            }
            reply.done("Tengo a " + names + ". Dímelo con el nombre completo.");
            return;
        }
        final String who = people.get(0)[0];
        final String number = AppControl.whatsappNumber(people.get(0)[1]);
        String pkg = isInstalled("com.whatsapp") ? "com.whatsapp"
                : isInstalled("com.whatsapp.w4b") ? "com.whatsapp.w4b" : null;
        if (pkg == null) {
            reply.done("No encontré WhatsApp en el teléfono.");
            return;
        }
        if (blockedInBackground()) {
            reply.done(NEED_OVERLAY);
            return;
        }
        final String app = pkg;
        confirmThen("Le mando a " + who + ": " + message + ".", r -> {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=" + number
                    + "&text=" + Uri.encode(message)))
                    .setPackage(app)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (!start(i)) {
                r.done("No pude abrir WhatsApp.");
                return;
            }
            if (!JuevesAccessibility.isOn()) {
                r.done("Te dejé el mensaje escrito en WhatsApp. Toca enviar. "
                        + "Si activas el manejo de apps, lo mando yo.");
                return;
            }
            JuevesAccessibility.pressWhatsAppSend(ok -> r.done(ok
                    ? "Listo, se lo mandé a " + who + "."
                    : "Te dejé el mensaje escrito en WhatsApp, pero no encontré el botón enviar."));
        }, reply);
    }

    private boolean isInstalled(String pkg) {
        try {
            ctx.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // ------------------------------------------------- internet en segundo plano

    private interface Fetch {
        String get() throws Exception;
    }

    /** Hace la consulta fuera del hilo principal y responde con el texto, o con el error si falla. */
    private void online(Fetch f, String error, Reply reply) {
        io.execute(() -> {
            String out;
            try {
                out = f.get();
            } catch (Exception e) {
                android.util.Log.w("Jueves", "Falló una consulta por internet", e);
                out = netError(e, error);
            }
            final String text = out;
            main.post(() -> reply.done(text));
        });
    }

    /** Una orden sin lo principal («anota», «traduce»): la pregunta que la completa, o null. */
    static String halfOrder(String t) {
        String w = t.replaceFirst("^jueves ", "").replaceFirst(" (por favor|porfa)$", "").trim();
        if (w.matches("anota|anotame|apunta|anota algo|toma nota")) return "¿Qué anoto? Dime por ejemplo: anota comprar pan.";
        if (w.matches("traduce|traduceme|traduce algo|traductor")) return "¿Qué traduzco y a qué idioma? Por ejemplo: traduce buenos días al inglés.";
        if (w.matches("instala|instalame|instala algo|descarga una app|instala una app")) return "¿Qué app instalo? Dime por ejemplo: instala Spotify.";
        if (w.matches("recuerdame|recuerdame algo|haz un recordatorio|crea un recordatorio|pon un recordatorio"))
            return "¿Qué te recuerdo y cuándo? Por ejemplo: recuérdame llamar a mi mamá en 20 minutos.";
        if (w.matches("busca|buscame|busca algo")) return "¿Qué busco?";
        if (w.matches("llama|llama a alguien")) return "¿A quién llamo?";
        if (w.matches("pon una alarma|alarma|una alarma")) return "¿A qué hora? Por ejemplo: pon una alarma a las 7 y media.";
        return null;
    }

    /** El primer objeto JSON dentro de una respuesta, o null si no viene uno que sirva. */
    static org.json.JSONObject jsonIn(String reply) {
        if (reply == null) return null;
        int a = reply.indexOf('{'), b = reply.lastIndexOf('}');
        if (a < 0 || b <= a) return null;
        try {
            return new org.json.JSONObject(reply.substring(a, b + 1));
        } catch (Exception e) {
            return null;
        }
    }

    /** El aviso según lo que pasó de verdad: sin conexión, demora, conexión segura u otro error. */
    static String netError(Exception e, String noConnection) {
        if (e instanceof java.net.SocketTimeoutException) {
            return "El servidor se demoró demasiado en responder. Prueba de nuevo en un rato.";
        }
        if (e instanceof java.net.UnknownHostException || e instanceof java.net.ConnectException
                || e instanceof java.net.NoRouteToHostException) {
            return noConnection;
        }
        if (e instanceof javax.net.ssl.SSLException) {
            return "No pude conectarme de forma segura. Revisa que la fecha y la hora del teléfono estén bien.";
        }
        if (e instanceof java.io.IOException) {
            return "El servidor no respondió bien. Prueba de nuevo en un rato.";
        }
        return "Algo me falló con eso. Prueba de nuevo o dímelo de otra forma.";
    }

    // ------------------------------------------------- notas

    private String addNote(String text) {
        String clean = TextTools.withAccents(raw, text.trim());   // la nota queda con tildes, como la dijiste
        if (clean.isEmpty()) return "¿Qué anoto?";
        String old = Prefs.get(ctx, Prefs.KEY_NOTES, "");
        Prefs.set(ctx, Prefs.KEY_NOTES, old.isEmpty() ? clean : old + "\n" + clean);
        return "Anotado: " + clean + ".";
    }

    private String readNotes() {
        String all = Prefs.get(ctx, Prefs.KEY_NOTES, "");
        if (all.isEmpty()) return "No tienes notas. Dime por ejemplo: anota que tengo que comprar pan.";
        String[] lines = all.split("\n");
        StringBuilder out = new StringBuilder(lines.length == 1 ? "Tienes una nota: " : "Tienes " + lines.length + " notas. ");
        for (int i = 0; i < lines.length; i++) {
            if (lines.length > 1) out.append(i + 1).append(": ");
            out.append(lines[i]).append(". ");
        }
        return out.toString().trim();
    }

    private static String today() {
        return "Hoy es " + new SimpleDateFormat("EEEE d 'de' MMMM 'de' yyyy", ES).format(new Date()) + ".";
    }

    /** "Buenos días": saludo, hora y clima de una vez. */
    /** Solo cuando se lo dices: la hora, el día que viene, tu próxima alarma y si hoy es el cumple de alguien. */
    private void goodMorning(Reply reply) {
        int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        final String start = (h >= 5 && h < 12 ? "Buenos días. " : h < 20 && h >= 12 ? "Buenas tardes ya. " : "Buenas noches ya. ")
                + TextTools.timeNow();
        final String extras = morningExtras(System.currentTimeMillis());
        roughLocation(loc -> {
            if (loc == null) {
                weather("clima", text -> reply.done(join(start, text, extras)));
                return;
            }
            io.execute(() -> {
                String day = "";
                try {
                    day = Forecast.fetch(loc.getLatitude(), loc.getLongitude()).morningLine(System.currentTimeMillis());
                } catch (Exception ignored) {
                }
                if (day.isEmpty()) {
                    main.post(() -> weather("clima", text -> reply.done(join(start, text, extras))));
                    return;
                }
                final String d = day;
                main.post(() -> reply.done(join(start, d, extras)));
            });
        });
    }

    private static String join(String... parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) {
            if (p == null || p.trim().isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append(p.trim());
        }
        return b.toString();
    }

    private String morningExtras(long now) {
        StringBuilder b = new StringBuilder();
        try {
            android.app.AlarmManager am = (android.app.AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            android.app.AlarmManager.AlarmClockInfo next = am.getNextAlarmClock();
            if (next != null && next.getTriggerTime() - now < 20 * 3600 * 1000L) {
                b.append("Tu próxima alarma es a las ").append(Sky.hm(next.getTriggerTime())).append('.');
            }
        } catch (Exception ignored) {
        }
        String bday = Birthdays.today(Memory.list(ctx), now);
        if (bday != null) b.append(' ').append(bday);
        int places = PlaceReminders.list(ctx).size();
        if (places > 0) b.append(places == 1 ? " Tienes un recordatorio esperando por lugar." : " Tienes " + places + " recordatorios esperando por lugar.");
        return b.toString().trim();
    }

    // ------------------------------------------------- alarmas y temporizadores

    private String timer(String t) {
        int seconds = TextTools.parseDurationSeconds(t);
        if (seconds <= 0) return "¿De cuánto tiempo? Por ejemplo: temporizador de 5 minutos.";
        if (seconds > 86400) return "El temporizador puede ser de hasta 24 horas.";
        if (blockedInBackground()) return NEED_OVERLAY;
        String message = t.matches("^(recuerdame|avisame) .*") ? TextTools.reminderMessage(t) : "";
        Intent i = new Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                .putExtra(AlarmClock.EXTRA_MESSAGE, message.isEmpty() ? "Jueves" : message)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (!message.isEmpty()) {
            return start(i)
                    ? "Listo, en " + TextTools.durationText(seconds) + " te recuerdo: " + message + "."
                    : "No encontré una app de reloj para el recordatorio.";
        }
        boolean ok = start(i);
        if (ok) Prefs.set(ctx, "timer_end_s", String.valueOf(System.currentTimeMillis() / 1000 + seconds));
        return ok
                ? "Listo, temporizador de " + TextTools.durationText(seconds) + "."
                : "No encontré una app de reloj para el temporizador.";
    }

    private String alarm(String t) {
        int[] hm = TextTools.parseClock(t);
        if (hm == null) return "¿A qué hora? Por ejemplo: pon una alarma a las 7 y media.";
        if (blockedInBackground()) return NEED_OVERLAY;
        Intent i = new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hm[0])
                .putExtra(AlarmClock.EXTRA_MINUTES, hm[1])
                .putExtra(AlarmClock.EXTRA_MESSAGE, "Jueves")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return start(i)
                ? "Listo, alarma para las " + TextTools.clockText(hm[0], hm[1]) + "."
                : "No encontré una app de reloj para la alarma.";
    }

    /** "Recuérdame llamar a mi mamá a las 5": una alarma con el mensaje, a la próxima vez que sean las 5. */
    private String remindAt(String t) {
        int[] hm = TextTools.parseClock(t);
        if (hm == null) return alarm(t);
        boolean said = t.matches(".*\\b(de|en|por) la (tarde|noche|mañana|madrugada)\\b.*|.*\\b(am|pm)\\b.*");
        String what = t.replaceFirst("^(?:oye )?(?:recuerdame|recordarme|avisame) (?:que )?", "");
        // Otro día («el viernes», «pasado mañana», «el 20 de diciembre»): una alarma no sabe de días,
        // así que va al calendario, que avisa ese día a esa hora.
        if (t.matches(".*\\b(pasado mañana|lunes|martes|miercoles|jueves|viernes|sabado|domingo)\\b.*|.*\\bel \\d{1,2} de \\w+.*")) {
            Object[] e = Extras.calendarEvent("agenda " + what, Calendar.getInstance());
            if (e != null) return calendar(e);
        }
        boolean tomorrow = t.replaceAll("\\b(de|en|por) la mañana\\b", " ").matches(".*\\bmañana\\b.*");
        if (tomorrow) {
            if (!said && hm[0] >= 1 && hm[0] <= 6) hm[0] += 12;   // «mañana a las 5»: de la tarde
            Calendar now = Calendar.getInstance();
            int nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
            // Si esa hora todavía no llega hoy, la alarma sonaría hoy: mejor el calendario.
            if (hm[0] * 60 + hm[1] > nowMin) {
                Object[] e = Extras.calendarEvent("agenda " + what, now);
                if (e != null) return calendar(e);
            }
            String msg = TextTools.reminderMessage(TextTools.wordsToDigits(t)
                    .replaceAll("\\b(?:a|para) (?:las|la) \\d{1,2}(?: \\d{1,2})?( y media| y cuarto| menos cuarto| y \\d{1,2})?"
                            + "( (?:de|en|por) la (?:tarde|noche|mañana|madrugada)| am| pm)?\\b", " ")
                    .replaceAll("\\b(?:de|en|por) la (?:mañana|tarde|noche|madrugada)\\b", " ")
                    .replaceFirst("\\bmañana\\b", " ")).replaceAll("^(que|de) ", "").replaceAll("\\s+", " ").trim();
            if (msg.isEmpty()) msg = "Recordatorio";
            if (blockedInBackground()) return NEED_OVERLAY;
            Intent i = new Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, hm[0])
                    .putExtra(AlarmClock.EXTRA_MINUTES, hm[1])
                    .putExtra(AlarmClock.EXTRA_MESSAGE, AppControl.capitalize(msg))
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            return start(i)
                    ? "Listo, mañana a las " + TextTools.clockText(hm[0], hm[1]) + " te recuerdo: " + msg + "."
                    : "No encontré una app de reloj para el recordatorio.";
        }
        if (!said && hm[0] >= 1 && hm[0] <= 11) {
            Calendar now = Calendar.getInstance();
            int nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
            int at = hm[0] * 60 + hm[1];
            // "a las 5" casi siempre es de la tarde; "a las 9" es la próxima vez que lleguen las 9.
            if (hm[0] <= 6 || (at <= nowMin && at + 720 > nowMin)) hm[0] += 12;
        }
        String noTime = TextTools.wordsToDigits(t).replaceAll("\\b(?:a|para) (?:las|la) \\d{1,2}(?: \\d{1,2})?"
                + "( y media| y cuarto| menos cuarto| y \\d{1,2})?( de la (?:tarde|noche|mañana|madrugada)"
                + "| en la (?:tarde|noche|mañana)| am| pm)?\\b", " ");
        String message = TextTools.reminderMessage(noTime).replaceAll("^(que|de) ", "").trim();
        if (message.isEmpty()) message = "Recordatorio";
        if (blockedInBackground()) return NEED_OVERLAY;
        Intent i = new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hm[0])
                .putExtra(AlarmClock.EXTRA_MINUTES, hm[1])
                .putExtra(AlarmClock.EXTRA_MESSAGE, AppControl.capitalize(message))
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return start(i)
                ? "Listo, a las " + TextTools.clockText(hm[0], hm[1]) + " te recuerdo: " + message + "."
                : "No encontré una app de reloj para el recordatorio.";
    }

    // ------------------------------------------------------- linterna y batería

    private String torch(String t) {
        boolean on;
        if (t.matches(".*\\b(apaga|apagar|apagala|desactiva|quita|saca)\\b.*")) on = false;
        else if (t.matches(".*\\b(prende|prender|prendela|enciende|encender|activa|pon|ponme)\\b.*")) on = true;
        else on = !torchOn;
        try {
            CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            String id = null;
            for (String c : cm.getCameraIdList()) {
                Boolean flash = cm.getCameraCharacteristics(c).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (Boolean.TRUE.equals(flash)) {
                    id = c;
                    break;
                }
            }
            if (id == null) return "Este teléfono no tiene linterna.";
            cm.setTorchMode(id, on);
            torchOn = on;
            return on ? "Linterna prendida." : "Linterna apagada.";
        } catch (Exception e) {
            return "No pude usar la linterna. Puede que la cámara esté ocupada.";
        }
    }

    private String battery() {
        try {
            BatteryManager bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
            int pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            if (pct < 0 || pct > 100) return "No pude leer la batería.";
            return "Tienes " + pct + " por ciento de batería" + (bm.isCharging() ? ", y está cargando." : ".");
        } catch (Exception e) {
            return "No pude leer la batería.";
        }
    }

    // ----------------------------------------------------------------- música

    private void music(String rest, Reply reply) {
        String q = stripMusicApp(rest);
        q = q.replaceAll("^(la cancion|el tema|la rola|musica de|canciones de|algo de|a)\\s+", "").trim();

        if (q.isEmpty() || q.matches("(la |algo de |un poco de )?musica|algo|play|la cancion")) {
            resumeMusic();
            reply.done("");
        } else if (q.matches("(en |la )?pausa")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE);
            reply.done("");
        } else if (q.matches("(la |el )?(siguiente|proxima)( cancion| tema)?")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT);
            reply.done("");
        } else if (q.matches("(la |el )?anterior( cancion| tema)?")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS);
            reply.done("");
        } else if (q.contains("volumen")) {
            reply.done(volume(q));
        } else {
            playSearch(q, reply);
        }
    }

    /** Quita el "en ArchiveTune" del final: toda la música va a la app configurada. */
    private String stripMusicApp(String s) {
        String out = s;
        String app = norm(Prefs.get(ctx, Prefs.KEY_MUSIC, Prefs.DEF_MUSIC));
        if (!app.isEmpty()) {
            if (out.equals("en " + app)) return "";
            if (out.endsWith(" en " + app)) out = out.substring(0, out.length() - app.length() - 4);
        }
        return out.replaceAll(
                "(^| )en (el |la )?(arch\\w*|youtube music|you tube music|yt music)( \\w+)?$", "").trim();
    }

    private void mediaKey(int code) {
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    /** "Pon música" sin decir cuál: abre la app de música y le da play. */
    private void resumeMusic() {
        App app = findMusic();
        if (app != null && !blockedInBackground() && launch(app.pkg)) {
            main.postDelayed(() -> {
                if (!audio.isMusicActive()) mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY);
            }, 1500);
        } else {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY);
        }
    }

    private void playSearch(String q, Reply reply) {
        App app = findMusic();
        if (app != null) {
            playViaBrowser(app, q, reply);
            return;
        }
        if (blockedInBackground()) {
            reply.done(NEED_OVERLAY);
            return;
        }
        reply.done(start(playIntent(q))
                ? "Poniendo " + q + "."
                : "No encontré la app de música. Escribe su nombre en los ajustes de Jueves.");
    }

    /**
     * Primer intento: pedirle la canción a la app por el mismo canal que usan
     * Android Auto y el Asistente de Google. No necesita abrir la pantalla.
     * Si la app no responde, se pasa al plan B ({@link #playViaIntent}).
     */
    private void playViaBrowser(final App app, final String query, final Reply reply) {
        List<ResolveInfo> found = null;
        try {
            Intent svc = new Intent("android.media.browse.MediaBrowserService").setPackage(app.pkg);
            found = ctx.getPackageManager().queryIntentServices(svc, 0);
        } catch (Exception ignored) {
        }
        if (found == null || found.isEmpty() || found.get(0).serviceInfo == null) {
            reply.done(playViaIntent(app, query));
            return;
        }
        ComponentName cn = new ComponentName(app.pkg, found.get(0).serviceInfo.name);

        final boolean[] finished = {false};
        final MediaBrowser[] holder = new MediaBrowser[1];
        final Runnable fallback = () -> {
            if (finished[0]) return;
            finished[0] = true;
            disconnect(holder[0]);
            reply.done(playViaIntent(app, query));
        };

        try {
            holder[0] = new MediaBrowser(ctx, cn, new MediaBrowser.ConnectionCallback() {
                @Override
                public void onConnected() {
                    if (finished[0]) return;
                    finished[0] = true;
                    main.removeCallbacks(fallback);
                    try {
                        MediaController mc = new MediaController(ctx, holder[0].getSessionToken());
                        mc.getTransportControls().playFromSearch(query, null);
                        reply.done("Poniendo " + query + ".");
                        // Si a los 8 segundos no suena nada, la app ignoró el pedido: plan B.
                        main.postDelayed(() -> {
                            if (!audio.isMusicActive()) playViaIntent(app, query);
                        }, 8000);
                    } catch (Exception e) {
                        reply.done(playViaIntent(app, query));
                    }
                    main.postDelayed(() -> disconnect(holder[0]), 20000);
                }

                @Override
                public void onConnectionFailed() {
                    main.removeCallbacks(fallback);
                    fallback.run();
                }

                @Override
                public void onConnectionSuspended() {
                }
            }, null);
            holder[0].connect();
            main.postDelayed(fallback, 4000);
        } catch (Exception e) {
            fallback.run();
        }
    }

    private static void disconnect(MediaBrowser b) {
        try {
            if (b != null) b.disconnect();
        } catch (Exception ignored) {
        }
    }

    /** Plan B: abrir la app de música con la búsqueda, probando varias puertas. */
    private String playViaIntent(App app, String q) {
        if (blockedInBackground()) return NEED_OVERLAY;

        if (start(playIntent(q).setPackage(app.pkg))) return "Poniendo " + q + ".";

        Intent view = new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://music.youtube.com/search?q=" + Uri.encode(q)))
                .setPackage(app.pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (start(view)) return "Buscando " + q + " en " + app.label + ".";

        Intent search = new Intent(Intent.ACTION_SEARCH)
                .setPackage(app.pkg)
                .putExtra(SearchManager.QUERY, q)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (start(search)) return "Buscando " + q + " en " + app.label + ".";

        if (launch(app.pkg)) {
            return "Abrí " + app.label + ", pero no me deja buscar la canción desde afuera.";
        }
        return "No pude abrir " + app.label + ".";
    }

    private static Intent playIntent(String q) {
        return new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                .putExtra(SearchManager.QUERY, q)
                .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    // ---------------------------------------------------------------- volumen

    private static boolean isVolume(String t) {
        return t.contains("volumen")
                || t.matches("(subele|bajale|sube|baja)( .*)?")
                || t.matches("(mas|menos) (duro|alto|fuerte|bajo|pasito|suave|bajito)");
    }

    /** El volumen que se cambia: el de la voz de Jueves si tiene volumen propio y hablas de él. */
    private int volStream = AudioManager.STREAM_MUSIC;

    private String volume(String t) {
        volStream = Prefs.on(ctx, Prefs.KEY_OWN_VOLUME, false)
                && t.matches(".*\\b(tu volumen|tu voz|volumen de jueves|de tu voz|hablas)\\b.*")
                ? AudioManager.STREAM_ALARM : AudioManager.STREAM_MUSIC;
        try {
            int max = audio.getStreamMaxVolume(volStream);
            Matcher m = Pattern.compile("(\\d{1,3})").matcher(t);
            String said;
            if (t.matches(".*\\b(maximo|a tope|todo)\\b.*")) {
                setVolume(max);
                said = "Listo, volumen al máximo.";
            } else if (t.matches(".*\\b(silencia|silenciar|mute|cero)\\b.*")) {
                setVolume(0);
                said = "Listo, en silencio.";
            } else if (m.find()) {
                int pct = Math.min(100, Integer.parseInt(m.group(1)));
                setVolume(Math.round(max * pct / 100f));
                said = pct == 0 ? "Listo, en silencio." : "Listo, volumen al " + pct + " %.";
            } else if (t.matches(".*\\b(baja|bajale|bajar|reduce|menos|mas bajo|mas pasito|mas suave|mas bajito)\\b.*")) {
                nudgeVolume(AudioManager.ADJUST_LOWER);
                said = "Listo, lo bajé.";
            } else if (t.matches(".*\\b(sube|subele|subir|aumenta|mas)\\b.*")) {
                nudgeVolume(AudioManager.ADJUST_RAISE);
                said = "Listo, lo subí.";
            } else {
                return "¿Lo subo o lo bajo?";
            }
            return said;
        } catch (Exception e) {
            return "No pude cambiar el volumen.";
        }
    }

    private void setVolume(int level) {
        audio.setStreamVolume(volStream, level, AudioManager.FLAG_SHOW_UI);
    }

    private void nudgeVolume(int direction) {
        audio.adjustStreamVolume(volStream, direction, AudioManager.FLAG_SHOW_UI);
        audio.adjustStreamVolume(volStream, direction, 0);
    }

    // ------------------------------------------------------------- abrir apps

    private static final class App {
        final String pkg;
        final String label;

        App(String pkg, String label) {
            this.pkg = pkg;
            this.label = label;
        }
    }

    private String open(String rest) {
        String name = rest.replaceAll(
                "^(la aplicacion de|la aplicacion|la app de|la app|el|la|los|las|a)\\s+", "").trim();
        if (name.isEmpty()) return "¿Qué app abro?";
        if (blockedInBackground()) return NEED_OVERLAY;

        Set<String> tries = new LinkedHashSet<>();
        tries.add(name);
        for (String[] alias : ALIASES) {
            if (alias[0].equals(name)) tries.add(alias[1]);
        }
        for (String candidate : tries) {
            App app = findApp(candidate);
            if (app != null) {
                return launch(app.pkg) ? "Abriendo " + app.label + "." : "No pude abrir " + app.label + ".";
            }
        }
        return "No encontré la app " + name + " en el teléfono. Si quieres, dime «instala " + name
                + "» y te la busco en la Play Store.";
    }

    /** Como findApp, con los alias, pero solo si el nombre calza de verdad (puntaje mínimo). */
    private App findAppNamed(String name, int minScore) {
        Set<String> tries = new LinkedHashSet<>();
        tries.add(name);
        for (String[] alias : ALIASES) {
            if (alias[0].equals(name)) tries.add(alias[1]);
        }
        for (String candidate : tries) {
            int[] score = new int[1];
            App app = findApp(candidate, score);
            if (app != null && score[0] >= minScore) return app;
        }
        return null;
    }

    /** Busca una app instalada por el nombre que se ve debajo de su ícono. */
    private App findApp(String name) {
        return findApp(name, new int[1]);
    }

    private App findApp(String name, int[] scoreOut) {
        String want = squash(name);
        if (want.isEmpty()) return null;
        PackageManager pm = ctx.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps;
        try {
            apps = pm.queryIntentActivities(launcher, 0);
        } catch (Exception e) {
            return null;
        }
        App best = null;
        int bestScore = 0;
        for (ResolveInfo ri : apps) {
            if (ri.activityInfo == null) continue;
            String label = String.valueOf(ri.loadLabel(pm));
            String have = squash(label);
            int score;
            if (have.equals(want)) score = 100;
            else if (have.startsWith(want)) score = 80;
            else if (have.contains(want)) score = 60;
            else if (have.length() >= 4 && want.contains(have)) score = 40;
            else score = 0;
            if (score > bestScore) {
                bestScore = score;
                best = new App(ri.activityInfo.packageName, label);
            }
        }
        scoreOut[0] = bestScore;
        return best;
    }

    private App findMusic() {
        String pref = Prefs.get(ctx, Prefs.KEY_MUSIC, Prefs.DEF_MUSIC);
        // También se puede escribir el nombre técnico del paquete, por ejemplo com.spotify.music
        if (pref.contains(".") && !pref.contains(" ")
                && ctx.getPackageManager().getLaunchIntentForPackage(pref) != null) {
            return new App(pref, pref);
        }
        return findApp(pref);
    }

    private boolean launch(String pkg) {
        Intent i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return false;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return start(i);
    }

    private boolean start(Intent i) {
        try {
            ctx.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Android no deja abrir pantallas desde segundo plano sin el permiso de "mostrar sobre otras apps". */
    private boolean blockedInBackground() {
        return background && !Settings.canDrawOverlays(ctx);
    }

    private String webSearch(String rest) {
        String q = rest.replaceAll("^(en internet|en google|en la web)\\s+", "").trim();
        if (q.isEmpty()) return "¿Qué busco?";
        if (blockedInBackground()) return NEED_OVERLAY;
        Intent web = new Intent(Intent.ACTION_WEB_SEARCH)
                .putExtra(SearchManager.QUERY, q)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (start(web)) return "Buscando " + q + ".";
        Intent view = new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/search?q=" + Uri.encode(q)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return start(view) ? "Buscando " + q + "." : "No pude abrir el navegador.";
    }

    // ------------------------------------------------------------------ clima

    /**
     * De dónde sale el lugar, en orden: la ciudad que dijiste ("clima en Valparaíso"),
     * la ciudad de los ajustes, la ubicación guardada con "Usar mi ubicación" y, por
     * último, la última ubicación que conoce el teléfono.
     */
    private void weather(String t, final Reply reply) {
        final boolean tomorrow = t.matches(".*\\bmañana\\b.*")
                && !t.matches(".*\\b(esta|en la|por la|de la) mañana\\b.*");
        String c = t.replaceAll("\\b(en la|por la|de la|esta) (noche|tarde|mañana)\\b", " ")
                .replaceAll("\\b(hoy|mañana|ahora|ahorita|afuera)\\b", " ")
                .replaceAll("\\s+", " ").trim();
        Matcher m = Pattern.compile("\\ben ([a-zñ ]{3,})$").matcher(c);
        final String spoken = m.find() ? m.group(1).trim() : "";
        final String city = !spoken.isEmpty() ? spoken : Prefs.get(ctx, Prefs.KEY_CITY, "");

        double lat = Double.NaN;
        double lon = Double.NaN;
        String place = Prefs.get(ctx, Prefs.KEY_PLACE, "tu zona");
        if (city.isEmpty()) {
            try {
                lat = Double.parseDouble(Prefs.get(ctx, Prefs.KEY_LAT, ""));
                lon = Double.parseDouble(Prefs.get(ctx, Prefs.KEY_LON, ""));
            } catch (NumberFormatException ignored) {
            }
            Location live = lastKnownLocation(ctx);
            if (live != null) {
                lat = live.getLatitude();
                lon = live.getLongitude();
            }
            if (Double.isNaN(lat)) {
                reply.done("No sé dónde estás. En los ajustes de Jueves toca Usar mi ubicación, "
                        + "o dime por ejemplo: clima en Santiago.");
                return;
            }
        }
        final double fLat = lat;
        final double fLon = lon;
        final String fPlace = place;
        io.execute(() -> {
            String out;
            try {
                out = city.isEmpty()
                        ? fetchWeather(fLat, fLon, fPlace, tomorrow)
                        : fetchWeatherForCity(city, tomorrow);
            } catch (Exception e) {
                out = netError(e, "No pude consultar el clima. Revisa la conexión a internet.");
            }
            final String text = out;
            main.post(() -> reply.done(text));
        });
    }

    /** La última ubicación que el teléfono ya conoce, sin encender el GPS. Null si no hay permiso. */
    static Location lastKnownLocation(Context ctx) {
        try {
            if (ctx.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)
                    != PackageManager.PERMISSION_GRANTED) return null;
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            Location best = null;
            for (String p : new String[]{LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER,
                    LocationManager.PASSIVE_PROVIDER}) {
                Location l;
                try {
                    l = lm.getLastKnownLocation(p);
                } catch (Exception e) {
                    l = null;
                }
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
            return best;
        } catch (Exception e) {
            return null;
        }
    }

    /** Clima de open-meteo.com: gratis y sin registrarse. */
    private static String fetchWeatherForCity(String city, boolean tomorrow) throws Exception {
        JSONObject geo = new JSONObject(httpGet(
                "https://geocoding-api.open-meteo.com/v1/search?count=1&language=es&name="
                        + URLEncoder.encode(city, "UTF-8")));
        JSONArray results = geo.optJSONArray("results");
        if (results == null || results.length() == 0) return "No encontré la ciudad " + city + ".";
        JSONObject place = results.getJSONObject(0);
        return fetchWeather(place.getDouble("latitude"), place.getDouble("longitude"),
                place.optString("name", city), tomorrow);
    }

    private static String fetchWeather(double lat, double lon, String name, boolean tomorrow) throws Exception {
        JSONObject w = new JSONObject(httpGet(
                "https://api.open-meteo.com/v1/forecast?latitude=" + lat
                        + "&longitude=" + lon
                        + "&current=temperature_2m,weather_code"
                        + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                        + "&timezone=auto&forecast_days=2"));
        JSONObject daily = w.getJSONObject("daily");
        int d = tomorrow ? 1 : 0;
        long max = Math.round(daily.getJSONArray("temperature_2m_max").getDouble(d));
        long min = Math.round(daily.getJSONArray("temperature_2m_min").getDouble(d));
        int rain = daily.getJSONArray("precipitation_probability_max").optInt(d, -1);
        String rainText = rain >= 0 ? ", con " + rain + " por ciento de probabilidad de lluvia" : "";

        if (tomorrow) {
            String sky = sky(daily.getJSONArray("weather_code").optInt(d, -1));
            return "Mañana en " + name + ": " + sky + ", máxima de " + max + " y mínima de " + min
                    + rainText + ".";
        }
        JSONObject now = w.getJSONObject("current");
        long temp = Math.round(now.getDouble("temperature_2m"));
        return "En " + name + " hay " + temp + " grados, " + sky(now.optInt("weather_code", -1))
                + ". Hoy la máxima es " + max + " y la mínima " + min + rainText + ".";
    }

    /** Códigos de clima de la Organización Meteorológica Mundial. */
    static String sky(int code) {
        switch (code) {
            case 0: return "cielo despejado";
            case 1: return "casi despejado";
            case 2: return "parcialmente nublado";
            case 3: return "nublado";
            case 45: case 48: return "niebla";
            case 51: case 53: case 55: case 56: case 57: return "llovizna";
            case 61: case 80: return "lluvia ligera";
            case 63: case 81: return "lluvia";
            case 65: case 82: return "lluvia fuerte";
            case 66: case 67: return "lluvia helada";
            case 71: case 73: case 75: case 77: case 85: case 86: return "nieve";
            case 95: return "tormenta";
            case 96: case 99: return "tormenta con granizo";
            default: return "tiempo variable";
        }
    }

    private static String httpGet(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int n;
            while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
            return buf.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    // ------------------------------------------------- prender el computador

    private void wakeComputer(final Reply reply) {
        final String mac = Prefs.get(ctx, Prefs.KEY_MAC, "").replaceAll("[^0-9A-Fa-f]", "");
        if (mac.length() != 12) {
            reply.done("Falta la dirección MAC del computador. Escríbela en los ajustes de Jueves.");
            return;
        }
        io.execute(() -> {
            String out;
            try {
                sendMagicPacket(mac);
                out = "Listo, le mandé la señal de encendido al computador.";
            } catch (Exception e) {
                out = "No pude mandar la señal. Revisa que el teléfono esté en el mismo wifi que el computador.";
            }
            final String text = out;
            main.post(() -> reply.done(text));
        });
    }

    /** Wake-on-LAN: 6 bytes FF seguidos de la MAC repetida 16 veces, a toda la red local. */
    private static void sendMagicPacket(String macHex) throws Exception {
        byte[] mac = new byte[6];
        for (int k = 0; k < 6; k++) {
            mac[k] = (byte) Integer.parseInt(macHex.substring(k * 2, k * 2 + 2), 16);
        }
        byte[] packet = new byte[6 + 16 * 6];
        for (int k = 0; k < 6; k++) packet[k] = (byte) 0xFF;
        for (int k = 6; k < packet.length; k += 6) System.arraycopy(mac, 0, packet, k, 6);

        Set<InetAddress> targets = new LinkedHashSet<>();
        for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!ni.isUp() || ni.isLoopback()) continue;
            for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                if (ia.getBroadcast() != null) targets.add(ia.getBroadcast());
            }
        }
        targets.add(InetAddress.getByName("255.255.255.255"));

        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            int sent = 0;
            for (InetAddress target : targets) {
                for (int port : new int[]{9, 7}) {
                    try {
                        socket.send(new DatagramPacket(packet, packet.length, target, port));
                        sent++;
                    } catch (Exception ignored) {
                    }
                }
            }
            if (sent == 0) throw new IllegalStateException("sin red");
        }
    }
}
