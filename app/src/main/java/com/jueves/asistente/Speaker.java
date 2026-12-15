package com.jueves.asistente;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.util.Log;

/**
 * La boca de Jueves: dice un texto y avisa cuando terminó, pase lo que pase.
 *
 * Primero prueba la voz mejor (Piper) si elegiste una. Si no empieza a sonar en unos segundos o falla,
 * usa la voz del teléfono. Si la voz del teléfono falla con la voz o el idioma elegidos, vuelve a
 * intentar con la de fábrica. Y si nada suena, igual avisa que terminó, para que la conversación siga.
 */
final class Speaker {

    interface Events {
        default void onBeat() {
        }

        void onDone();
    }

    private static final String TAG = "JuevesVoz";
    private static final String GOOGLE = "com.google.android.tts";
    /** Si la voz mejor no empezó a sonar en este tiempo, habla la del teléfono. */
    static long neuralWait = 9000;
    /** Cuánto espera a que la voz del teléfono esté lista antes de rendirse. */
    static long initWait = 7000;

    private final Context c;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private int initState;          // 0 nada, 1 preparando, 2 lista, -1 no se pudo
    private boolean triedGoogle;
    private int gen;                // cada frase nueva invalida los avisos de la anterior
    private String pendingText;
    private Events pendingEvents;
    private int pendingGen;
    private boolean retried;

    Speaker(Context c) {
        this.c = c.getApplicationContext();
    }

    /** Prepara la voz del teléfono de antemano, para que la primera respuesta no espere. */
    void warmUp() {
        if (initState == 0 || initState == -1) init(false);
    }

    boolean ready() {
        return initState == 2;
    }

    /** El nombre de la frase que está diciendo la voz del teléfono (para las pruebas). */
    String currentId() {
        return "j" + gen;
    }

    /** Dice el texto. Siempre llama a onDone una vez (salvo que lo cortes con stop). */
    void say(String text, Events e) {
        stopSound();
        final int my = ++gen;
        MemoryView.said(text);   // la Red neuronal enciende los recuerdos que nombra
        if (text == null || text.trim().isEmpty() || Mute.on(c)) {   // silenciado: no suena nada
            finish(my, e, 50);
            return;
        }
        // La voz de Gemini, si la elegiste y queda cupo. Si no puede, sigue con la de respaldo.
        final boolean[] fell = {false};
        if (GeminiVoice.speak(c, text, new GeminiVoice.Listener() {
            @Override
            public void onBeat() {
                if (my == gen) e.onBeat();
            }

            @Override
            public void onDone() {
                finish(my, e, 0);
            }

            @Override
            public void onError() {
                if (my == gen && !fell[0]) {
                    fell[0] = true;
                    backup(text, e, my);
                }
            }
        })) {
            main.postDelayed(() -> {
                if (my != gen || fell[0] || GeminiVoice.playing()) return;
                fell[0] = true;
                // Gemini tarda demasiado (internet lento): no te deja esperando.
                Log.w(TAG, "La voz de Gemini no empezó a tiempo, uso la de respaldo");
                GeminiVoice.stop();
                backup(text, e, my);
            }, geminiWait);
            return;
        }
        backup(text, e, my);
    }

    /** Cuánto se espera a que la voz de Gemini empiece a sonar. */
    static long geminiWait = 12000;

    /** La voz sin internet (Piper) si la elegiste, y si no, la del teléfono. */
    private void backup(String text, Events e, int my) {
        if (NeuralVoice.speak(c, text, new NeuralVoice.Listener() {
            @Override
            public void onBeat() {
                if (my == gen) e.onBeat();
            }

            @Override
            public void onDone() {
                finish(my, e, 0);
            }

            @Override
            public void onError() {
                // No pudo con la voz mejor: lo dice con la del teléfono.
                if (my == gen) phone(text, e, my);
            }
        })) {
            main.postDelayed(() -> {
                if (my != gen || NeuralVoice.playing()) return;
                // Tarda demasiado en empezar (el teléfono va lento o la voz no carga): no te deja esperando.
                Log.w(TAG, "La voz mejor no empezó a tiempo, uso la del teléfono");
                NeuralVoice.stop();
                phone(text, e, my);
            }, neuralWait);
            return;
        }
        phone(text, e, my);
    }

    /** Corta lo que esté diciendo. Los avisos de esa frase ya no llegan. */
    void stop() {
        gen++;
        pendingEvents = null;
        stopSound();
    }

    void shutdown() {
        stop();
        if (tts != null) {
            try {
                tts.shutdown();
            } catch (Exception ignored) {
            }
        }
        tts = null;
        initState = 0;
    }

    /** El volumen de la música (por donde habla Jueves) está en cero. */
    /**
     * Cómo suena la voz de Jueves. Con «Volumen propio» usa el volumen de alarma del teléfono, que
     * es aparte del de los juegos y videos: puedes dejar el juego en silencio y a Jueves hablando.
     */
    static AudioAttributes attributes(Context c) {
        boolean own = Prefs.on(c, Prefs.KEY_OWN_VOLUME, false);
        return new AudioAttributes.Builder()
                .setUsage(own ? AudioAttributes.USAGE_ALARM : AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
    }

    /** El volumen que manda sobre la voz de Jueves (el de alarma con «Volumen propio», si no el de medios). */
    static int stream(Context c) {
        return Prefs.on(c, Prefs.KEY_OWN_VOLUME, false) ? AudioManager.STREAM_ALARM : AudioManager.STREAM_MUSIC;
    }

    static boolean volumeOff(Context c) {
        try {
            AudioManager a = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            return a != null && a.getStreamVolume(stream(c)) == 0;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ la voz del teléfono

    private void stopSound() {
        main.removeCallbacksAndMessages(null);
        GeminiVoice.stop();
        NeuralVoice.stop();
        if (tts != null) {
            try {
                tts.stop();
            } catch (Exception ignored) {
            }
        }
    }

    private void phone(String text, Events e, int my) {
        if (my != gen) return;
        if (initState == 2) {
            retried = false;
            speakNow(text, e, my);
            return;
        }
        // Todavía no está lista (o falló antes): espera un poco y habla apenas se pueda.
        pendingText = text;
        pendingEvents = e;
        pendingGen = my;
        if (initState != 1) init(false);
        main.postDelayed(() -> {
            if (pendingEvents == e && pendingGen == my) {
                pendingEvents = null;
                Log.w(TAG, "La voz del teléfono no estuvo lista");
                finish(my, e, 0);
            }
        }, initWait);
    }

    private void init(boolean google) {
        initState = 1;
        TextToSpeech.OnInitListener done = status -> main.post(() -> onInit(status == TextToSpeech.SUCCESS));
        try {
            tts = google ? new TextToSpeech(c, done, GOOGLE) : new TextToSpeech(c, done);
        } catch (Exception ex) {
            Log.w(TAG, "No pude abrir la voz del teléfono", ex);
            onInit(false);
        }
    }

    private void onInit(boolean ok) {
        if (!ok) {
            if (tts != null) {
                try {
                    tts.shutdown();
                } catch (Exception ignored) {
                }
            }
            tts = null;
            if (!triedGoogle) {
                // El motor por defecto no partió: prueba directo con el de Google.
                triedGoogle = true;
                init(true);
                return;
            }
            initState = -1;
            triedGoogle = false;   // la próxima vez vuelve a intentar desde el principio
            Events e = pendingEvents;
            if (e != null) {
                pendingEvents = null;
                finish(pendingGen, e, 0);
            }
            return;
        }
        initState = 2;
        try {
            tts.setAudioAttributes(attributes(c));
            Lang.applyTo(c, tts);
            Voices.spanishVoices(tts);
            Voices.apply(c, tts);
        } catch (Exception ex) {
            Log.w(TAG, "No pude elegir la voz", ex);
        }
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String id) {
            }

            @Override
            public void onRangeStart(String id, int start, int end, int frame) {
                main.post(() -> beat(id));
            }

            @Override
            public void onDone(String id) {
                main.post(() -> utteranceDone(id, false));
            }

            @Override
            public void onError(String id) {
                main.post(() -> utteranceDone(id, true));
            }

            @Override
            public void onError(String id, int code) {
                main.post(() -> utteranceDone(id, true));
            }
        });
        if (pendingEvents != null) {
            Events e = pendingEvents;
            pendingEvents = null;
            if (pendingGen == gen) {
                retried = false;
                speakNow(pendingText, e, pendingGen);
            }
        }
    }

    private Events speaking;
    private String speakingText;

    private void speakNow(String text, Events e, int my) {
        speaking = e;
        speakingText = text;
        try {
            if (!retried) {
                Lang.applyTo(c, tts);   // el idioma, la voz y el estilo pueden haber cambiado
                Voices.apply(c, tts);
            }
            int r = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "j" + my);
            if (r != TextToSpeech.SUCCESS) throw new IllegalStateException("speak = " + r);
        } catch (Exception ex) {
            Log.w(TAG, "La voz del teléfono no partió", ex);
            if (!retried) {
                retried = true;
                plainVoice();
                speakNow(text, e, my);
            } else {
                finish(my, e, 0);
            }
            return;
        }
        // Por si la voz nunca avisa que terminó (leer algo largo toma minutos).
        main.postDelayed(() -> finish(my, e, 0), Math.max(60_000L, 20_000L + text.length() * 110L));
    }

    /** La voz de fábrica en español, sin estilos: la que siempre funciona. */
    private void plainVoice() {
        try {
            tts.setSpeechRate(1f);
            tts.setPitch(1f);
            Voice d = tts.getDefaultVoice();
            if (d != null) tts.setVoice(d);
            Lang.L l = Lang.active(c);
            if (l.isSpanish()) tts.setLanguage(Lang.phoneSpanish());
            else tts.setLanguage(l.locale());
        } catch (Exception ignored) {
        }
    }

    private void beat(String id) {
        if (speaking != null && ("j" + gen).equals(id)) speaking.onBeat();
    }

    private void utteranceDone(String id, boolean error) {
        if (!("j" + gen).equals(id) || speaking == null) return;
        Events e = speaking;
        if (error && !retried) {
            // Falló con la voz elegida (por ejemplo una que necesita internet): de nuevo con la de fábrica.
            Log.w(TAG, "La voz elegida falló, pruebo con la de fábrica");
            retried = true;
            plainVoice();
            main.removeCallbacksAndMessages(null);
            speakNow(speakingText, e, gen);
            return;
        }
        finish(gen, e, 0);
    }

    private void finish(int my, Events e, long delay) {
        Runnable r = () -> {
            if (my != gen) return;
            gen++;   // ya terminó: ningún otro aviso de esta frase cuenta
            speaking = null;
            main.removeCallbacksAndMessages(null);
            e.onDone();
        };
        if (delay > 0) main.postDelayed(r, delay);
        else main.post(r);
    }
}
