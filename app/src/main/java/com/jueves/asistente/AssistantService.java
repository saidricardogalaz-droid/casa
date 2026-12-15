package com.jueves.asistente;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.SpeechService;
import org.vosk.android.StorageService;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * El asistente en segundo plano. Funciona en tres tiempos:
 *
 * 1. ESPERA: un reconocedor sin internet (Vosk) escucha solo la frase de
 *    activación ("oye jueves").
 * 2. ORDEN: al oírla suena un pitido y el reconocedor de voz del teléfono
 *    (el de Google) transcribe lo que digas a continuación.
 * 3. RESPUESTA: {@link CommandHandler} ejecuta la orden, se dice la respuesta
 *    en voz alta y se vuelve al paso 1.
 */
public class AssistantService extends Service {

    interface StatusListener {
        void onAssistantChanged();
    }

    static final String ACTION_STOP = "com.jueves.asistente.STOP";
    /** Hace callar a Jueves si está hablando (botón de la notificación o de la pantalla). */
    static final String ACTION_HUSH = "com.jueves.asistente.HUSH";
    static final String ACTION_MUTE = "com.jueves.asistente.MUTE";
    /** Botón "Hablar" o tocar el núcleo: escucha una orden ya, sin decir "jueves". */
    static final String ACTION_LISTEN = "com.jueves.asistente.LISTEN";
    /** Tocar el núcleo: si habla se calla, si no te escucha. */
    static final String ACTION_TAP = "com.jueves.asistente.TAP";
    /** Cambiaron cómo se le llama: vuelve a armar la escucha. */
    static final String ACTION_RELOAD = "com.jueves.asistente.RELOAD";
    /** La cámara de Jueves necesita el micrófono: deja de esperar «oye jueves» hasta ACTION_RESUME. */
    static final String ACTION_YIELD = "com.jueves.asistente.YIELD";
    static final String ACTION_RESUME = "com.jueves.asistente.RESUME";
    static volatile boolean yielded;

    /** Palabras para hacerlo callar mientras habla. Deben existir en el vocabulario de Vosk. */
    private static final String[] HUSH_WORDS = {"cállate", "silencio", "basta", "ya basta", "detente", "espera",
            "para jueves", "alto", "stop"};
    /** Lo que está diciendo ahora (normalizado): una palabra que él mismo dice no lo interrumpe. */
    private String spokenNorm = "";
    /** Cuándo lo interrumpiste las últimas veces (para que a veces se moleste un poquito). */
    private final java.util.ArrayDeque<Long> cuts = new java.util.ArrayDeque<>();
    /** Si se molestó, la frase va antes de la próxima respuesta. */
    private String pendingAnnoy;
    /** Hablar desde la primera frase: lo que ya dijo, lo que falta y si terminó de decirlo. */
    private String earlySaid, earlyRest;
    private boolean earlyFinished;
    private int earlyGen;

    /** Llegó la primera frase de Gemini: la dice ya, mientras llega el resto. */
    private void sayEarly(String first, int gen) {
        if (gen != earlyGen || state != State.BUSY || Mute.on(this)) return;
        String spoken = pendingAnnoy != null ? pendingAnnoy + " " + first : first;
        earlySaid = spoken;
        earlyRest = null;
        earlyFinished = false;
        state = State.SPEAKING;
        mood = 3;
        lastReply = spoken;
        notifyListener();
        if (!Prefs.on(this, Prefs.KEY_OWN_VOLUME, false)) restoreGame();
        spokenNorm = " " + CommandHandler.norm(spoken).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ") + " ";
        speaker.say(spoken, new Speaker.Events() {
            @Override
            public void onBeat() {
                wordAt = android.os.SystemClock.uptimeMillis();
            }

            @Override
            public void onDone() {
                if (gen != earlyGen || state != State.SPEAKING) return;
                earlyFinished = true;
                if (earlyRest != null) speakRest();
                else setStatus("Pensando...");
            }
        });
        main.removeCallbacks(startInterruptTask);
        if (Prefs.on(this, Prefs.KEY_INTERRUPT, true)) main.postDelayed(startInterruptTask, 300);
    }

    /** Dice lo que faltaba después de la primera frase y sigue como siempre. */
    private void speakRest() {
        String rest = earlyRest;
        earlySaid = null;
        earlyRest = null;
        if (rest == null || rest.trim().isEmpty()) {
            main.post(afterSpeech);
            return;
        }
        spokenNorm = " " + CommandHandler.norm(rest).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ") + " ";
        final int gen = earlyGen;
        speaker.say(rest, new Speaker.Events() {
            @Override
            public void onBeat() {
                wordAt = android.os.SystemClock.uptimeMillis();
            }

            @Override
            public void onDone() {
                if (gen == earlyGen) main.post(afterSpeech);
            }
        });
    }

    /** Hasta cuándo sigue la conversación sin «jueves» (si te quedas callado, vuelve a escuchar hasta aquí). */
    private long followUntil;
    /** El volumen del juego antes de bajarlo para escucharte (-1 = no se bajó). */
    private int gameVolume = -1;

    /** Segundos que te sigue escuchando después de responder: corta, normal o larga. */
    static final int[] TALK_SECONDS = {8, 25, 60};
    static final String[] TALK_NAMES = {"Corta (8 segundos)", "Normal (25 segundos)", "Larga (1 minuto)"};

    static long followWindow(android.content.Context c) {
        int i = Prefs.num(c, Prefs.KEY_TALK_LONG, 1);
        return TALK_SECONDS[Math.max(0, Math.min(2, i))] * 1000L;
    }

    /** Mirando la pantalla: baja el juego mientras te escucha, para entenderte mejor. */
    private void duckGame() {
        if (!ScreenWatch.on() || audio == null || gameVolume >= 0) return;
        try {
            int now = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            int low = Math.max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 6);
            if (now > low) {
                gameVolume = now;
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, low, 0);
            }
        } catch (Exception ignored) {
        }
    }

    private void restoreGame() {
        if (gameVolume < 0 || audio == null) return;
        try {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, gameVolume, 0);
        } catch (Exception ignored) {
        }
        gameVolume = -1;
    }

    /** Lo que la pantalla de la app muestra. */
    static volatile boolean running;
    static volatile String statusText = "Apagado";
    static volatile String lastHeard = "";
    static volatile String lastReply = "";
    static volatile StatusListener listener;
    /** Para la esfera: 0 en espera, 1 escuchando una orden, 2 pensando, 3 hablando. */
    static volatile int mood;
    /** Volumen de la voz mientras escucha una orden, de 0 a 1. */
    static volatile float voiceLevel;
    /** Cuándo empezó la última palabra que dijo (para que la esfera lata al hablar). */
    static volatile long wordAt;

    private static final String TAG = "Jueves";
    private static final String CHANNEL = "jueves_escucha";
    private static final int NOTIF_ID = 1;

    private enum State {IDLE, WAKE, COMMAND, BUSY, SPEAKING, STOPPED}

    private static volatile AssistantService me;
    /** Está diciendo un comentario del modo relator: al terminar vuelve directo a esperar «jueves». */
    private boolean narrating;

    /** true si Jueves está escuchándote, pensando o respondiendo (el relator espera). */
    static boolean busy() {
        AssistantService s = me;
        if (s == null) return false;
        State st = s.state;
        return st == State.COMMAND || st == State.BUSY || (st == State.SPEAKING && !s.narrating);
    }

    /** El modo relator dice un comentario. false si Jueves no está prendido (el relator usa su propia voz). */
    static boolean narrate(String text) {
        AssistantService s = me;
        if (s == null) return false;
        s.main.post(() -> {
            if (s.state != State.WAKE && s.state != State.IDLE) return;
            if (Mute.on(s) || !Prefs.on(s, Prefs.KEY_VOICE_REPLY, true)) return;
            s.stopWake();
            s.narrating = true;
            s.heardNow = "";
            s.say(text);
        });
        return true;
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private State state = State.IDLE;
    private boolean started;

    private Model model;
    private Recognizer wakeRecognizer;
    private SpeechService wakeService;
    private final List<String> wakePhrases = new ArrayList<>();
    private boolean shortWake = true;
    /** Si tocaron "Hablar" antes de que el modelo de voz terminara de cargar. */
    private boolean listenWhenReady;
    private int micRetries;

    private SpeechRecognizer commandRecognizer;
    private Speaker speaker;
    private boolean stopAfterSpeech;
    /** La próxima vez que termine de hablar vuelve a esperar «oye jueves» (te despediste). */
    private boolean endAfterSpeech;
    /** Está escuchando sin que dijeras «jueves», justo después de una respuesta. */
    private boolean followUp;
    private boolean volumeWarned;

    private AudioManager audio;
    private AudioFocusRequest focusRequest;
    private PowerManager.WakeLock wakeLock;
    private CommandHandler commands;

    // -------------------------------------------------------------- ciclo de vida

    @Override
    public void onCreate() {
        super.onCreate();
        CrashLog.install(this);
        GeminiKeys.load(this);
        Gemini.ctxHome = getApplicationContext();
        running = true;
        me = this;
        PlaceReminders.registerAll(this);
        PcLink.start(this);
        wave = new Wave(this);
        wave.start();
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        speaker = new Speaker(this);
        commands = new CommandHandler(this, true);
        // En tareas largas (imágenes, PDF) Jueves avisa que está trabajando.
        commands.setProgress(text -> {
            if (state != State.BUSY) return;
            setStatus(text);
            if (!Prefs.on(this, Prefs.KEY_VOICE_REPLY, true) || Mute.on(this)) return;
            speaker.say(text, new Speaker.Events() {
                @Override
                public void onBeat() {
                    wordAt = android.os.SystemClock.uptimeMillis();
                }

                @Override
                public void onDone() {
                }
            });
        });

        NotificationChannel channel = new NotificationChannel(
                CHANNEL, "Escucha en segundo plano", NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);

        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jueves:escucha");
        wakeLock.setReferenceCounted(false);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_MUTE.equals(intent.getAction())) {
            Mute.set(this, true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (Mute.on(this) && !started) {
            // Silenciado: Android pide mostrar el aviso un instante antes de cerrar, así que se cierra altiro.
            try {
                startForeground(NOTIF_ID, buildNotification("Silenciado"));
            } catch (Exception ignored) {
            }
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_HUSH.equals(intent.getAction())) {
            if (state == State.SPEAKING) interrupt(false);
            return START_NOT_STICKY;
        }
        if (started && intent != null && ACTION_TAP.equals(intent.getAction())) {
            if (state == State.SPEAKING) interrupt(false);
            else listenNow();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_YIELD.equals(intent.getAction())) {
            yielded = true;
            if (started && (state == State.WAKE || state == State.IDLE)) {
                main.removeCallbacks(startWakeTask);
                stopWake();
                state = State.IDLE;
            }
            if (started) return START_NOT_STICKY;
        }
        if (intent != null && ACTION_RESUME.equals(intent.getAction())) {
            yielded = false;
            if (started) {
                if (state == State.IDLE) backToWake();
                return START_NOT_STICKY;
            }
        }
        if (started && intent != null && ACTION_RELOAD.equals(intent.getAction())) {
            if (state == State.WAKE) startWake();
            return START_NOT_STICKY;
        }
        if (started && intent != null && ACTION_LISTEN.equals(intent.getAction())) {
            listenNow();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_LISTEN.equals(intent.getAction())) listenWhenReady = true;
        try {
            Notification n = buildNotification("Preparando...");
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception e) {
            // Android solo deja usar el micrófono si el servicio se enciende desde la app abierta.
            Log.e(TAG, "No se pudo pasar a primer plano", e);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!started) {
            started = true;
            wakeLock.acquire();
            speaker.warmUp();
            NeuralVoice.warmUp(this);
            loadModel();
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private Wave wave;

    @Override
    public void onDestroy() {
        if (me == this) me = null;
        restoreGame();
        if (wave != null) wave.stop();
        state = State.STOPPED;
        mood = 0;
        running = false;
        main.removeCallbacksAndMessages(null);
        stopWake();
        closeCommandRecognizer();
        speaker.shutdown();
        NeuralVoice.release();
        abandonFocus();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (model != null) {
            try {
                model.close();
            } catch (Exception ignored) {
            }
            model = null;
        }
        commands.shutdown();
        statusText = "Apagado";
        notifyListener();
        super.onDestroy();
    }

    // -------------------------------------------------- paso 1: frase de activación

    private void loadModel() {
        setStatus("Cargando el modelo de voz...");
        StorageService.unpack(this, "model-es", "model",
                loaded -> {
                    if (state == State.STOPPED) {
                        loaded.close();
                        return;
                    }
                    model = loaded;
                    startWake();
                    if (listenWhenReady) {
                        listenWhenReady = false;
                        listenNow();
                    }
                },
                error -> {
                    Log.e(TAG, "No se pudo cargar el modelo", error);
                    setStatus("Falta el modelo de voz en la app. Mira el README, sección Compilar.");
                });
    }

    private final Runnable startWakeTask = this::startWake;

    private void startWake() {
        if (model == null || (state != State.IDLE && state != State.WAKE)) return;
        stopWake();
        if (yielded) {
            state = State.IDLE;
            return;
        }

        wakePhrases.clear();
        JSONArray grammar = new JSONArray();
        String setting = Prefs.get(this, Prefs.KEY_WAKE, Prefs.DEF_WAKE);
        for (String phrase : setting.toLowerCase(new Locale("es")).split(",")) {
            String clean = phrase.trim().replaceAll("\\s+", " ");
            if (clean.isEmpty()) continue;
            grammar.put(clean);
            wakePhrases.add(CommandHandler.norm(clean));
        }
        shortWake = Prefs.on(this, Prefs.KEY_SHORT_WAKE, true);
        if (shortWake) {
            grammar.put(Wake.SHORT);
            Wake.addGrammar(grammar);   // para saber si dijiste «el jueves» (el día) o «jueves» (a él)
        }
        grammar.put("[unk]");

        try {
            // Con esta "gramática" Vosk solo intenta reconocer las frases de activación.
            wakeRecognizer = new Recognizer(model, 16000.0f, grammar.toString());
            wakeService = new SpeechService(wakeRecognizer, 16000.0f);
            wakeService.startListening(wakeListener);
            state = State.WAKE;
            mood = 0;
            micRetries = 0;
            setStatus("Escuchando. Di «" + (shortWake ? Wake.SHORT
                    : wakePhrases.isEmpty() ? "" : wakePhrases.get(0)) + "»");
        } catch (Exception e) {
            Log.w(TAG, "Micrófono ocupado, reintento", e);
            stopWake();
            state = State.IDLE;
            mood = 0;
            if (++micRetries <= 8) {
                main.postDelayed(startWakeTask, 1500);
            } else {
                setStatus("No pude usar el micrófono. Detén y vuelve a activar.");
            }
        }
    }

    private void stopWake() {
        if (wakeService != null) {
            try {
                wakeService.cancel();
                wakeService.shutdown();
            } catch (Exception ignored) {
            }
            wakeService = null;
        }
        if (wakeRecognizer != null) {
            try {
                wakeRecognizer.close();
            } catch (Exception ignored) {
            }
            wakeRecognizer = null;
        }
    }

    private final org.vosk.android.RecognitionListener wakeListener =
            new org.vosk.android.RecognitionListener() {
                @Override
                public void onPartialResult(String hypothesis) {
                    checkWake(hypothesis, "partial");
                }

                @Override
                public void onResult(String hypothesis) {
                    checkWake(hypothesis, "text");
                }

                @Override
                public void onFinalResult(String hypothesis) {
                }

                @Override
                public void onError(Exception exception) {
                    if (state != State.WAKE) return;
                    state = State.IDLE;
                    mood = 0;
                    main.postDelayed(startWakeTask, 1500);
                }

                @Override
                public void onTimeout() {
                }
            };

    private void checkWake(String json, String key) {
        if (state != State.WAKE || json == null) return;
        String raw;
        try {
            raw = new JSONObject(json).optString(key, "");
        } catch (Exception e) {
            return;
        }
        boolean finished = key.equals("text");
        main.removeCallbacks(wakeSoon);
        if (!Wake.matches(raw, CommandHandler.norm(raw), wakePhrases, shortWake, finished)) return;
        boolean longPhrase = false;
        String heard = " " + CommandHandler.norm(raw) + " ";
        for (String p : wakePhrases) if (!p.isEmpty() && heard.contains(" " + p + " ")) longPhrase = true;
        // «jueves» recién dicho: espera un instante por si sigue «santo» o «pasado» (el día, no él).
        if (!finished && !longPhrase && Wake.endsOnName(raw)) main.postDelayed(wakeSoon, Wake.WAIT);
        else onWake();
    }

    private final Runnable wakeSoon = () -> {
        if (state == State.WAKE) onWake();
    };

    /** Escucha una orden ahora mismo (botón Hablar). Si está hablando, lo corta. */
    private void listenNow() {
        if (state == State.SPEAKING) interrupt(true);
        else if (state == State.WAKE || state == State.IDLE) onWake();
        else if (model == null) listenWhenReady = true;
    }

    // ------------------------------------------------------------ paso 2: la orden

    private void onWake() {
        narrating = false;
        followUp = false;
        endAfterSpeech = false;
        state = State.COMMAND;
        mood = 1;
        stopWake();          // suelta el micrófono para el reconocedor del teléfono
        requestFocus();      // pausa la música mientras hablas
        beep();
        setStatus("Te escucho...");
        main.postDelayed(this::listenForCommand, 350);
    }

    private void listenForCommand() {
        if (state != State.COMMAND) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            endAfterSpeech = true;
            say("Este teléfono no tiene activo el reconocimiento de voz de Google.");
            return;
        }
        try {
            commandRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
            commandRecognizer.setRecognitionListener(commandListener);
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            if (!plainRecognizer) i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Lang.recognizerTag(this));
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            commandRecognizer.startListening(i);
            main.postDelayed(commandTimeout, 12000);
        } catch (Exception e) {
            Log.e(TAG, "Reconocedor de órdenes", e);
            closeCommandRecognizer();
            backToWake();
        }
    }

    /** Reintentos del reconocedor (ocupado o sin el idioma): se intenta otra vez antes de decirte nada. */
    private int recognizerRetries;
    /** Sin idioma fijo: usa el del teléfono cuando el elegido no está descargado. */
    private boolean plainRecognizer;

    /** Errores del reconocedor que se arreglan solos intentando de nuevo (o con el idioma del teléfono). */
    static boolean retryable(int error) {
        return error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT
                || error == 11 /* servidor desconectado */ || error == 12 /* idioma no soportado */
                || error == 13 /* idioma no descargado */;
    }

    /** Lo que se le dice a la persona cuando el micrófono de verdad no pudo. */
    static String recognizerTrouble(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_AUDIO:
                return "Otra app está usando el micrófono. Ciérrala y vuelve a intentarlo.";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
            case SpeechRecognizer.ERROR_CLIENT:
                return "El reconocedor de voz del teléfono está ocupado. Prueba de nuevo en un momento.";
            case 12:
            case 13:
                return "El reconocedor de voz no tiene ese idioma descargado. Puedes bajarlo en la app de Google.";
            case SpeechRecognizer.ERROR_SERVER:
            case 11:
                return "El reconocedor de voz de Google no respondió. Prueba de nuevo.";
            default:
                return "No pude escucharte bien. Prueba de nuevo.";
        }
    }

    /** En la conversación seguida, si todavía no pasa el tiempo, vuelve a escuchar en silencio. */
    private boolean keepFollowing() {
        if (System.currentTimeMillis() >= followUntil || commands.awaitingAnswer() || Mute.on(this)) return false;
        followUp = true;
        state = State.COMMAND;
        setStatus("Te sigo escuchando...");
        main.postDelayed(this::listenForCommand, 150);
        return true;
    }

    private final Runnable commandTimeout = () -> {
        if (state != State.COMMAND) return;
        boolean wasFollowUp = followUp;
        followUp = false;
        closeCommandRecognizer();
        if (wasFollowUp && keepFollowing()) return;
        if (!droppedAnswer()) backToWake();
    };

    private void closeCommandRecognizer() {
        main.removeCallbacks(commandTimeout);
        final SpeechRecognizer r = commandRecognizer;
        commandRecognizer = null;
        if (r != null) {
            // Se destruye un instante después para no hacerlo dentro de su propio aviso.
            new Handler(Looper.getMainLooper()).post(() -> {
                try {
                    r.destroy();
                } catch (Exception ignored) {
                }
            });
        }
    }

    private final android.speech.RecognitionListener commandListener =
            new android.speech.RecognitionListener() {
                @Override
                public void onResults(Bundle results) {
                    if (state != State.COMMAND) return;
                    closeCommandRecognizer();
                    recognizerRetries = 0;
                    ArrayList<String> texts = results == null ? null
                            : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (texts != null && !texts.isEmpty()) Sounds.play(AssistantService.this, Sounds.HEARD);
                    onCommand(texts == null || texts.isEmpty() ? "" : texts.get(0));
                }

                @Override
                public void onError(int error) {
                    if (state != State.COMMAND) return;
                    closeCommandRecognizer();
                    Log.w(TAG, "Error del reconocedor: " + error);
                    if (retryable(error) && recognizerRetries < 2) {
                        // Ocupado o sin el idioma: otra vez en un momento, sin el idioma fijo si era eso.
                        recognizerRetries++;
                        if (error == 12 || error == 13) plainRecognizer = true;
                        main.postDelayed(AssistantService.this::listenForCommand, 450);
                        return;
                    }
                    recognizerRetries = 0;
                    boolean wasFollowUp = followUp;
                    followUp = false;
                    if ((error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                            && wasFollowUp && keepFollowing()) {
                        return;   // conversación larga: te sigue escuchando un rato más, sin pitido
                    }
                    if (error == SpeechRecognizer.ERROR_NO_MATCH
                            || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        if (!droppedAnswer()) backToWake();   // no dijiste nada: vuelve a esperar
                    } else if (wasFollowUp && error != SpeechRecognizer.ERROR_NETWORK
                            && error != SpeechRecognizer.ERROR_NETWORK_TIMEOUT) {
                        backToWake();   // en la conversación seguida un error no se anuncia: vuelve a esperar
                    } else if (error == SpeechRecognizer.ERROR_NETWORK
                            || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT) {
                        say("Necesito internet para entender la orden.");
                    } else if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        say("La app de Google necesita permiso de micrófono para entender la orden.");
                    } else {
                        say(recognizerTrouble(error));
                    }
                    endAfterSpeech = true;   // después de un error no sigue escuchando solo
                }

                @Override
                public void onReadyForSpeech(Bundle params) {
                }

                @Override
                public void onBeginningOfSpeech() {
                }

                @Override
                public void onRmsChanged(float rmsdB) {
                    voiceLevel = Math.max(0f, Math.min(1f, (rmsdB + 2f) / 12f));
                }

                @Override
                public void onBufferReceived(byte[] buffer) {
                }

                @Override
                public void onEndOfSpeech() {
                }

                @Override
                public void onPartialResults(Bundle partialResults) {
                }

                @Override
                public void onEvent(int eventType, Bundle params) {
                }
            };

    // -------------------------------------------------------- paso 3: la respuesta

    private void onCommand(String text) {
        narrating = false;
        lastHeard = text;
        lastReply = "";
        if (text.trim().isEmpty()) {
            if (followUp && keepFollowing()) return;
            if (!droppedAnswer()) backToWake();
            return;
        }
        state = State.BUSY;
        mood = 2;
        setStatus(Prefs.on(this, Prefs.KEY_SHOW_HEARD, false) ? "Entendí: " + text : "Pensando...");
        boolean wasFollowUp = followUp;
        followUp = false;
        String bye = wasFollowUp && !commands.awaitingAnswer() ? closing(text) : null;
        if (bye != null) {
            // «gracias», «eso es todo»: se despide y vuelve a esperar «oye jueves».
            endAfterSpeech = true;
            Prefs.addHistory(this, text, bye, true);
            say(bye);
            return;
        }
        if (CommandHandler.isStopCommand(text)) {
            stopAfterSpeech = true;
            say("Hasta luego.");
            return;
        }
        if (CommandHandler.isByeCommand(text)) {
            endAfterSpeech = true;
            say(Personality.bye(Personality.pick(this)));
            return;
        }
        earlySaid = null;
        earlyGen++;
        final int myEarly = earlyGen;
        commands.setEarly(Prefs.on(this, Prefs.KEY_VOICE_REPLY, true) && !Mute.on(this)
                ? first -> sayEarly(first, myEarly) : null);
        commands.handle(text, answer -> {
            commands.setEarly(null);
            String reply = answer;
            if (Talk.isPrivate(reply)) {
                // Privado: el contenido va en una notificación y en voz solo dice que te la mandó.
                reply = Talk.unmark(reply);
                privateNotice(text, reply);
                Prefs.addHistory(this, text, reply, true);
                if (state == State.BUSY) say("Te lo mandé como notificación.");
                return;
            }
            if (pendingAnnoy != null && reply != null && !reply.isEmpty() && !Talk.isPrivate(reply)) {
                reply = pendingAnnoy + " " + reply;
            }
            pendingAnnoy = null;
            String full = Talk.autoReact(text, reply == null || reply.isEmpty() ? "Hecho." : reply);
            Prefs.addHistory(this, text, full, true);
            heardNow = text;
            if (earlySaid != null && myEarly == earlyGen && state == State.SPEAKING) {
                // Ya empezó a decir la primera frase: el resto va apenas termine.
                lastReply = Talk.display(full);
                notifyListener();
                String rest = Talk.rest(Talk.speech(full), earlySaid);
                earlyRest = rest == null ? Talk.speech(full) : rest;
                if (earlyFinished) speakRest();
                return;
            }
            if (state == State.BUSY) say(reply == null || reply.isEmpty() ? "" : full);
        });
    }

    private void say(String reply) {
        if (state == State.STOPPED) return;
        // La respuesta puede traer varios mensajes, un sticker o código (ver Talk):
        // en pantalla va en una línea y en voz alta sin código ni emojis.
        lastReply = reply == null ? "" : Talk.display(reply);
        String spoken = reply == null ? "" : Talk.speech(reply);
        notifyListener();
        state = State.SPEAKING;
        mood = 3;
        boolean quiet = spoken.isEmpty() || !Prefs.on(this, Prefs.KEY_VOICE_REPLY, true) || Mute.on(this);
        main.removeCallbacks(afterSpeech);
        if (quiet) {
            // Sin voz: la respuesta queda escrita en Inicio, en el Chat y en la notificación. Si estás en
            // otra app, llega como un mensaje que se asoma arriba, igual que un chat.
            if (!spoken.isEmpty() && !Mute.on(this) && listener == null) quietCard(heardNow, lastReply);
            heardNow = "";
            main.postDelayed(afterSpeech, 250);
            return;
        }
        heardNow = "";
        // Si Jueves habla por el mismo volumen que el juego, el juego vuelve a su volumen para oírlo.
        if (!Prefs.on(this, Prefs.KEY_OWN_VOLUME, false)) restoreGame();
        spokenNorm = " " + CommandHandler.norm(spoken).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ") + " ";
        if (Speaker.volumeOff(this) && !volumeWarned) {
            volumeWarned = true;   // una vez por encendido, para no molestar
            android.widget.Toast.makeText(this, "Tienes el volumen en cero. Súbelo para oír a Jueves.",
                    android.widget.Toast.LENGTH_LONG).show();
        }
        speaker.say(spoken, new Speaker.Events() {
            @Override
            public void onBeat() {
                wordAt = android.os.SystemClock.uptimeMillis();
            }

            @Override
            public void onDone() {
                main.post(afterSpeech);
            }
        });
        main.removeCallbacks(startInterruptTask);
        if (Prefs.on(this, Prefs.KEY_INTERRUPT, true)) main.postDelayed(startInterruptTask, 300);
    }

    private final Runnable afterSpeech = new Runnable() {
        @Override
        public void run() {
            main.removeCallbacks(this);
            if (state != State.SPEAKING) return;
            if (narrating) {
                narrating = false;
                backToWake();
                return;
            }
            if (stopAfterSpeech) {
                stopSelf();
            } else if (commands.awaitingAnswer()) {
                listenForAnswer();
            } else if (!endAfterSpeech && Prefs.on(AssistantService.this, Prefs.KEY_FOLLOW_UP, true)
                    && !Mute.on(AssistantService.this)) {
                listenFollowUp();
            } else {
                endAfterSpeech = false;
                backToWake();
            }
        }
    };

    /** Jueves preguntó "¿lo hago?": escucha la respuesta sin esperar "oye jueves". */
    private void listenForAnswer() {
        stopWake();
        state = State.COMMAND;
        mood = 1;
        requestFocus();
        beep();
        setStatus("Esperando que digas sí o no...");
        main.postDelayed(this::listenForCommand, 350);
    }

    /** Frases para terminar la conversación seguida. Devuelve la despedida o null si es otra cosa. */
    static String closing(String heard) {
        String t = CommandHandler.norm(heard).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
        if (t.matches("(muchas )?gracias( jueves)?|ok gracias|okay gracias|listo gracias|ya gracias|perfecto gracias|"
                + "genial gracias|buenisimo gracias|vale gracias|gracias eso es todo|gracias nada mas|mil gracias"))
            return "De nada. Aquí estoy si me necesitas.";
        if (t.matches("(eso es todo|eso seria todo|eso nomas|eso no mas|nada mas|nada|no nada|no gracias|"
                + "no eso es todo|ya esta|listo|ya|ok|okay|vale|esta bien|perfecto|chao|chau|nos vemos)( jueves)?"))
            return "Listo. Dime «oye jueves» cuando quieras.";
        return null;
    }

    /** Conversación seguida: después de responder te sigue escuchando un rato, sin «oye jueves». */
    private void listenFollowUp() {
        stopWake();
        state = State.COMMAND;
        mood = 1;
        followUp = true;
        followUntil = System.currentTimeMillis() + followWindow(this);
        requestFocus();
        beep();
        setStatus("Te sigo escuchando...");
        main.postDelayed(this::listenForCommand, 350);
    }

    /** Si no contestó, no se hace nada. */
    private boolean droppedAnswer() {
        if (!commands.awaitingAnswer()) return false;
        commands.cancelPending();
        endAfterSpeech = true;
        say("No escuché respuesta, así que no lo hice.");
        return true;
    }

    // ------------------------------------------------- interrumpir mientras habla

    private final Runnable startInterruptTask = this::startInterruptListening;

    /**
     * Mientras Jueves habla, Vosk sigue escuchando por si dices "oye jueves"
     * (para darle otra orden) o "cállate" (para que se calle).
     */
    private void startInterruptListening() {
        if (state != State.SPEAKING || model == null) return;
        stopWake();
        JSONArray grammar = new JSONArray();
        for (String phrase : Prefs.get(this, Prefs.KEY_WAKE, Prefs.DEF_WAKE).toLowerCase(new Locale("es")).split(",")) {
            String clean = phrase.trim().replaceAll("\\s+", " ");
            if (!clean.isEmpty()) grammar.put(clean);
        }
        for (String w : HUSH_WORDS) grammar.put(w);
        // «jueves» a secas también lo corta, salvo que él mismo esté diciendo su nombre.
        if (Prefs.on(this, Prefs.KEY_SHORT_WAKE, true) && !spokenNorm.contains(" jueves ")) grammar.put(Wake.SHORT);
        grammar.put("[unk]");
        try {
            wakeRecognizer = new Recognizer(model, 16000.0f, grammar.toString());
            wakeService = new SpeechService(wakeRecognizer, 16000.0f);
            wakeService.startListening(interruptListener);
        } catch (Exception e) {
            Log.w(TAG, "No pude escuchar mientras hablo", e);
            stopWake();
        }
    }

    private final org.vosk.android.RecognitionListener interruptListener =
            new org.vosk.android.RecognitionListener() {
                @Override
                public void onPartialResult(String hypothesis) {
                    checkInterrupt(hypothesis, "partial", false);
                }

                @Override
                public void onResult(String hypothesis) {
                    checkInterrupt(hypothesis, "text", true);
                }

                @Override
                public void onFinalResult(String hypothesis) {
                }

                @Override
                public void onError(Exception exception) {
                }

                @Override
                public void onTimeout() {
                }
            };

    private void checkInterrupt(String json, String key, boolean finalText) {
        if (state != State.SPEAKING || json == null) return;
        String raw;
        try {
            raw = new JSONObject(json).optString(key, "");
        } catch (Exception e) {
            return;
        }
        int what = interruptKind(raw, wakePhrases, spokenNorm, finalText);
        if (what == 1) main.post(() -> interrupt(true));
        else if (what == 2) main.post(() -> interrupt(false));
    }

    /**
     * Qué hacer con lo que oyó mientras Jueves habla: 0 nada, 1 cortar y escuchar una orden,
     * 2 cortar y callarse. Una palabra que él mismo está diciendo no cuenta (se escucha por el parlante).
     */
    static int interruptKind(String raw, java.util.List<String> phrases, String spokenNorm, boolean finalText) {
        String heard = (" " + CommandHandler.norm(raw == null ? "" : raw) + " ").replace(" unk ", " ")
                .replace(" unk ", " ").replaceAll("\\s+", " ").trim();
        if (heard.isEmpty()) return 0;
        String own = spokenNorm == null ? " " : spokenNorm;
        for (String phrase : phrases) {
            if (!phrase.isEmpty() && heard.contains(phrase) && !own.contains(" " + phrase + " ")) return 1;
        }
        String[] words = heard.split(" ");
        if (words[0].equals(Wake.SHORT) && !own.contains(" " + Wake.SHORT + " ")) {
            // «jueves, para» o «jueves» solo.
            if (words.length > 1 && words[1].matches("callate|silencio|basta|detente|alto|stop")) return 2;
            return 1;
        }
        // «cállate» y compañía solo con el resultado completo, para no cortarse por un ruido.
        if (finalText && heard.matches("(ya )?(callate|silencio|basta|detente|espera|alto|stop|para jueves)( ya)?")) {
            String w = heard.replace("ya ", "").replace(" ya", "").trim();
            if (!own.contains(" " + w + " ")) return 2;
        }
        return 0;
    }

    /** Corta lo que está diciendo. Con toCommand=true queda escuchando una orden nueva. */
    private void interrupt(boolean toCommand) {
        if (state != State.SPEAKING) return;
        main.removeCallbacks(afterSpeech);
        main.removeCallbacks(startInterruptTask);
        stopWake();
        speaker.stop();
        commands.cancelPending();
        stopAfterSpeech = false;
        boolean wasNarrating = narrating;
        narrating = false;
        earlyGen++;
        earlySaid = null;
        earlyRest = null;
        commands.setEarly(null);
        if (!wasNarrating) noteCut();
        if (toCommand) {
            state = State.COMMAND;
            mood = 1;
            requestFocus();
            beep();
            setStatus("Te escucho...");
            main.postDelayed(this::listenForCommand, 350);
        } else {
            backToWake();
        }
    }

    /** Si lo cortas muchas veces seguidas, a veces se molesta un poquito (como una persona). */
    private void noteCut() {
        long now = System.currentTimeMillis();
        cuts.addLast(now);
        while (!cuts.isEmpty() && now - cuts.peekFirst() > 180_000) cuts.removeFirst();
        if (cuts.size() >= 3 && Prefs.on(this, Prefs.KEY_MOODY, true) && new java.util.Random().nextInt(10) < 7) {
            pendingAnnoy = Personality.annoyed(Personality.current(this), 5);
            cuts.clear();
        }
    }

    private void backToWake() {
        abandonFocus();
        if (state == State.STOPPED) return;
        state = State.IDLE;
        mood = 0;
        main.removeCallbacks(startWakeTask);
        main.postDelayed(startWakeTask, 400);
    }

    // ------------------------------------------------------------------ voz y audio

    private AudioAttributes speechAttributes() {
        return Speaker.attributes(this);
    }

    private void requestFocus() {
        {   // se arma cada vez: si cambiaste a «Volumen propio», la voz va por el otro volumen
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(speechAttributes())
                    .setOnAudioFocusChangeListener(change -> {
                    })
                    .build();
        }
        audio.requestAudioFocus(focusRequest);
        duckGame();
    }

    private void abandonFocus() {
        restoreGame();
        if (focusRequest != null && audio != null) audio.abandonAudioFocusRequest(focusRequest);
    }

    /** El pitido de "te escucho". Si apagaste los sonidos, igual suena uno mínimo para que sepas cuándo hablar. */
    private void beep() {
        if (Sounds.enabled(this)) {
            Sounds.play(this, Sounds.LISTEN);
            return;
        }
        try {
            final ToneGenerator tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 40);
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 90);
            new Handler(Looper.getMainLooper()).postDelayed(tone::release, 400);
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- notificación

    private Notification buildNotification(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, AssistantService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent hush = PendingIntent.getService(this, 2,
                new Intent(this, AssistantService.class).setAction(ACTION_HUSH),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent mute = PendingIntent.getService(this, 3,
                new Intent(this, AssistantService.class).setAction(ACTION_MUTE),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Jueves")
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder((Icon) null, "Callar", hush).build())
                .addAction(new Notification.Action.Builder((Icon) null, "Detener", stop).build())
                .addAction(new Notification.Action.Builder((Icon) null, "Silenciar", mute).build())
                .build();
    }

    /** Lo último que escuchó (para la tarjeta del modo sin voz). */
    private String heardNow = "";

    /** Modo sin voz: la respuesta llega como un mensaje de chat que se asoma, con lo que hizo. */
    private void quietCard(String asked, String text) {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            android.app.NotificationChannel ch = new android.app.NotificationChannel("jueves_texto",
                    "Respuestas sin voz", NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(null, null);
            ch.enableVibration(false);
            nm.createNotificationChannel(ch);
            PendingIntent open = PendingIntent.getActivity(this, 8,
                    new Intent(this, MainActivity.class).setAction(MainActivity.ACTION_GO)
                            .putExtra(MainActivity.EXTRA_GO, "page:1")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            PendingIntent again = PendingIntent.getService(this, 9,
                    new Intent(this, AssistantService.class).setAction(ACTION_LISTEN),
                    PendingIntent.FLAG_IMMUTABLE);
            Notification.MessagingStyle st = new Notification.MessagingStyle(
                    new android.app.Person.Builder().setName("Tú").build());
            long now = System.currentTimeMillis();
            if (asked != null && !asked.trim().isEmpty())
                st.addMessage(Talk.display(asked), now - 1, (android.app.Person) null);
            st.addMessage(text, now, new android.app.Person.Builder().setName("Jueves").build());
            Notification n = new Notification.Builder(this, "jueves_texto")
                    .setSmallIcon(R.drawable.ic_stat)
                    .setStyle(st)
                    .setCategory(Notification.CATEGORY_MESSAGE)
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .setTimeoutAfter(45000)
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .addAction(new Notification.Action.Builder((Icon) null, "Abrir el chat", open).build())
                    .addAction(new Notification.Action.Builder((Icon) null, "Preguntar otra cosa", again).build())
                    .build();
            nm.notify(NOTIF_ID + 60, n);
        } catch (Exception ignored) {
        }
    }

    private void privateNotice(String asked, String text) {
        if (Mute.on(this)) return;
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new android.app.NotificationChannel("jueves_privado", "Lo que le pides leer",
                    NotificationManager.IMPORTANCE_DEFAULT));
            PendingIntent open = PendingIntent.getActivity(this, 7,
                    new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(this, "jueves_privado")
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle("Jueves: " + Talk.display(asked))
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build();
            nm.notify(NOTIF_ID + 50, n);
        } catch (Exception ignored) {
        }
    }

    private void setStatus(String text) {
        statusText = text;
        if (state != State.STOPPED) {
            try {
                getSystemService(NotificationManager.class).notify(NOTIF_ID, buildNotification(text));
            } catch (Exception ignored) {
            }
        }
        notifyListener();
    }

    private static void notifyListener() {
        StatusListener l = listener;
        if (l != null) l.onAssistantChanged();
    }
}
