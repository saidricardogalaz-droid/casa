package com.jueves.asistente;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * Los sonidos de Jueves, hechos aquí mismo (sin archivos): un pitido al empezar a
 * escucharte, otro al terminar, un "pop" al mandar un mensaje, uno alegre cuando algo
 * quedó listo y uno grave si algo falló.
 *
 * Son cortos y suaves. No suenan si apagaste los sonidos en Ajustes, si Jueves está
 * silenciado o si el teléfono está en silencio o vibración.
 */
final class Sounds {

    static final int LISTEN = 0, HEARD = 1, SEND = 2, REPLY = 3, DONE = 4, ERROR = 5,
            MUTE_ON = 6, MUTE_OFF = 7, POWER_ON = 8, POWER_OFF = 9, PICK = 10,
            SWOOSH = 11, PING = 12, OPEN = 13, CLOSE = 14;

    static final String KEY = "sounds";
    private static final int RATE = 44100;
    private static final long[] last = new long[15];
    private static final Handler main = new Handler(Looper.getMainLooper());

    private Sounds() {
    }

    static boolean enabled(Context c) {
        return Prefs.on(c, KEY, true);
    }

    /** Suena, salvo que no corresponda. Si el mismo sonido sonó hace menos de 1,2 s, no lo repite. */
    static void play(Context c, int which) {
        if (c == null || !enabled(c)) return;
        if (Mute.on(c) && which != MUTE_ON) return;
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        if (am != null && am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) return;
        long now = SystemClock.uptimeMillis();
        if (now - last[which] < 1200) return;
        last[which] = now;
        new Thread(() -> render(which), "sonido").start();
    }

    private static void render(int which) {
        short[] pcm = wave(which);
        if (pcm.length == 0) return;
        try {
            AudioTrack t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.length * 2).build();
            t.write(pcm, 0, pcm.length);
            t.setVolume(volume(which));
            t.play();
            long ms = pcm.length * 1000L / RATE + 150;
            main.postDelayed(t::release, ms);
        } catch (Exception ignored) {
        }
    }

    private static float volume(int which) {
        switch (which) {
            case REPLY:
            case PICK:
            case SWOOSH:
            case CLOSE:
                return 0.35f;
            case SEND:
                return 0.45f;
            default:
                return 0.6f;
        }
    }

    // --------------------------------------------------------------- las ondas

    /** Notas: {frecuencia inicial, frecuencia final, duración en ms}. */
    static short[] wave(int which) {
        switch (which) {
            case LISTEN:
                return notes(new float[][]{{880, 880, 70}, {1318, 1318, 110}}, 0.18f);
            case HEARD:
                return notes(new float[][]{{1318, 1318, 60}, {988, 988, 100}}, 0.18f);
            case SEND:
                return notes(new float[][]{{1400, 700, 55}}, 0.1f);
            case REPLY:
                return notes(new float[][]{{660, 660, 60}, {880, 880, 110}}, 0.25f);
            case DONE:
                return notes(new float[][]{{784, 784, 70}, {988, 988, 70}, {1318, 1318, 160}}, 0.2f);
            case ERROR:
                return notes(new float[][]{{392, 392, 110}, {294, 294, 180}}, 0.12f);
            case MUTE_ON:
                return notes(new float[][]{{660, 440, 220}}, 0.1f);
            case MUTE_OFF:
                return notes(new float[][]{{440, 660, 220}}, 0.1f);
            case POWER_ON:
                return notes(new float[][]{{330, 990, 260}, {1318, 1318, 120}}, 0.22f);
            case POWER_OFF:
                return notes(new float[][]{{990, 330, 280}}, 0.12f);
            case PICK:
                return notes(new float[][]{{1175, 1175, 45}}, 0.08f);
            case SWOOSH:   // cambiar de pestaña: un barrido corto y suave hacia arriba
                return notes(new float[][]{{520, 1240, 120}}, 0.05f);
            case PING:     // «te llevo a…»: dos campanitas brillantes
                return notes(new float[][]{{1568, 1568, 70}, {2093, 2093, 190}}, 0.3f);
            case OPEN:     // se abre una hoja o una herramienta
                return notes(new float[][]{{740, 740, 50}, {1108, 1108, 90}}, 0.15f);
            case CLOSE:
                return notes(new float[][]{{1108, 740, 110}}, 0.06f);
            default:
                return new short[0];
        }
    }

    /** Une notas con subida y bajada suave (sin chasquidos) y un poco de brillo arriba. */
    private static short[] notes(float[][] list, float shimmer) {
        int total = 0;
        for (float[] n : list) total += (int) (RATE * n[2] / 1000f);
        short[] out = new short[total];
        int k = 0;
        double phase = 0;
        for (float[] n : list) {
            int len = (int) (RATE * n[2] / 1000f);
            int attack = Math.min(len / 4, RATE * 6 / 1000);
            for (int i = 0; i < len; i++) {
                float p = i / (float) len;
                double f = n[0] + (n[1] - n[0]) * p;
                phase += 2 * Math.PI * f / RATE;
                double env = i < attack ? i / (double) attack : Math.pow(1 - (i - attack) / (double) (len - attack), 1.6);
                double s = Math.sin(phase) + shimmer * Math.sin(phase * 2) + shimmer * 0.4 * Math.sin(phase * 3);
                out[k++] = (short) (s / (1 + shimmer * 1.4) * env * 0.8 * Short.MAX_VALUE);
            }
        }
        return out;
    }
}
