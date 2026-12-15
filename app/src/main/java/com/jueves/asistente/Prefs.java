package com.jueves.asistente;

import java.util.ArrayList;
import java.util.List;

import android.content.Context;
import android.content.SharedPreferences;

/** Ajustes que se guardan en el teléfono. */
final class Prefs {

    static final String KEY_WAKE = "wake";
    static final String KEY_CITY = "city";
    static final String KEY_MUSIC = "music";
    static final String KEY_MAC = "mac";
    /** Última ubicación guardada con el botón "Usar mi ubicación". */
    static final String KEY_LAT = "lat";
    static final String KEY_LON = "lon";
    static final String KEY_PLACE = "place";
    /** Voz y estilo de voz (ver Voices). */
    static final String KEY_VOICE = "voice";
    static final String KEY_STYLE = "style";
    static final String KEY_SPEED = "speed";
    /** Notas que le dictas ("anota que..."), una por línea. */
    static final String KEY_NOTES = "notes";
    /** Clave gratis de Gemini (Google AI Studio). Queda solo en este teléfono. */
    static final String KEY_GEMINI = "gemini";
    /** "1" = preguntar antes de actuar en otras apps (mandar mensajes, tocar, escribir). */
    static final String KEY_CONFIRM = "confirm";
    /** "Silenciar Jueves": no escucha, no habla y no manda avisos hasta que lo actives. */
    static final String KEY_MUTED = "muted";
    /** Leer en voz alta mensajes y lo que hay en pantalla. Apagado: van como notificación (privacidad). */
    static final String KEY_SPEAK_PRIVATE = "speak_private";
    /** "1" = se le puede interrumpir mientras habla diciendo "oye jueves" o "cállate". */
    static final String KEY_INTERRUPT = "interrupt";
    /** Dónde dejaste el auto: "lat,lon,hora en milisegundos". */
    static final String KEY_PARKING = "parking";
    // Lugares con nombre ("casa", "la pega"), una línea por lugar: nombre, lat, lon, hora.
    static final String KEY_SAVED = "saved_places";
    // Mi casa: equipos Tuya / Smart Life y las claves del proyecto de Tuya (solo en el teléfono)
    static final String KEY_HOME = "home_devices";
    static final String KEY_TUYA_ID = "tuya_id";
    static final String KEY_TUYA_SECRET = "tuya_secret";
    static final String KEY_TUYA_REGION = "tuya_region";
    // Lo que Jueves sabe de ti (solo en el teléfono) y si se lo cuenta a Gemini
    static final String KEY_MEMORY = "memory_facts";
    static final String KEY_MEMORY_AI = "memory_ai";
    // Despertarlo diciendo solo "jueves"
    static final String KEY_SHORT_WAKE = "short_wake";
    // Mostrar la conversación de voz en Inicio
    static final String KEY_SHOW_TALK = "show_talk";
    static final String KEY_VOICE_REPLY = "voice_reply";
    /** Después de responder sigue escuchando un rato, sin tener que decir «jueves». */
    static final String KEY_FOLLOW_UP = "follow_up";
    /** Mostrar en pantalla lo que Jueves entendió (apagado si no se cambia). */
    static final String KEY_SHOW_HEARD = "show_heard";
    /** Personalidad de Jueves (ver Personality): "0" carismático, "1" gracioso, "2" serio, "3" motivador. */
    static final String KEY_PERSONA = "persona";
    /** Si lo interrumpes mucho, a veces se molesta un poquito. */
    static final String KEY_MOODY = "moody";
    /** Cuánto te sigue escuchando después de responder: 0 corto, 1 normal, 2 largo. */
    static final String KEY_TALK_LONG = "talk_long";
    /** La voz de Jueves va por el volumen de alarma, aparte del de los juegos y la música. */
    static final String KEY_OWN_VOLUME = "own_volume";
    /** El chat escrito también responde hablando. */
    static final String KEY_CHAT_SPEAKS = "chat_speaks";
    /** Lista de compras, un producto por línea. */
    static final String KEY_SHOPPING = "shopping";
    /** Archivos que creó Jueves (ver Creator.recent). */
    static final String KEY_CREATIONS = "creations";
    /** Últimas conversaciones para la pantalla de inicio: "tú|jueves" por línea. */
    static final String KEY_HISTORY = "history";

    /**
     * Frases que despiertan al asistente. Solo sirven palabras que estén en el
     * diccionario del modelo de voz en español, por eso se usan palabras comunes.
     */
    static final String DEF_WAKE = "oye jueves, hola jueves";
    static final String DEF_MUSIC = "ArchiveTune";

    private Prefs() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("jueves", Context.MODE_PRIVATE);
    }

    static String get(Context c, String key, String def) {
        String v = sp(c).getString(key, null);
        return v == null || v.trim().isEmpty() ? def : v.trim();
    }

    static boolean on(Context c, String key, boolean def) {
        return "1".equals(get(c, key, def ? "1" : "0"));
    }

    static int num(Context c, String key, int def) {
        try {
            return Integer.parseInt(get(c, key, String.valueOf(def)));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** Agrega una conversación al historial (se guardan las últimas 15). */
    /** Una vuelta de conversación: lo que dijiste y lo que contestó Jueves. */
    static final class Turn {
        final String heard, said;
        final long time;      // 0 en las conversaciones guardadas antes de Jueves 5
        final boolean voice;  // true si fue hablando, false si fue escrito
        final String react;   // el sticker que le pusiste a la respuesta de Jueves, o ""

        Turn(String heard, String said, long time, boolean voice) {
            this(heard, said, time, voice, "");
        }

        Turn(String heard, String said, long time, boolean voice, String react) {
            this.heard = heard;
            this.said = said;
            this.time = time;
            this.voice = voice;
            this.react = react == null ? "" : react;
        }
    }

    static final int HISTORY_MAX = 300;

    static synchronized long addHistory(Context c, String heard, String said) {
        return addHistory(c, heard, said, false);
    }

    private static long lastStamp;

    /**
     * Guarda una vuelta. Línea: "dijiste|contestó|hora|v o t|sticker". Lo más nuevo va primero.
     * Los saltos de línea y las barras se guardan escapados, así el código y los varios mensajes
     * de Jueves quedan tal cual. Devuelve la hora, que sirve para encontrar la vuelta después.
     */
    static synchronized long addHistory(Context c, String heard, String said, boolean voice) {
        if (heard == null || heard.trim().isEmpty()) return 0;
        long now = Math.max(System.currentTimeMillis(), lastStamp + 1);   // dos vueltas nunca con la misma hora
        lastStamp = now;
        String line = escape(heard.trim()) + "|" + (said == null ? "" : escape(said.trim())) + "|"
                + now + "|" + (voice ? "v" : "t") + "|";
        String old = get(c, KEY_HISTORY, "");
        String[] lines = old.isEmpty() ? new String[0] : old.split("\n");
        StringBuilder out = new StringBuilder(line);
        for (int i = 0; i < lines.length && i < HISTORY_MAX - 1; i++) out.append('\n').append(lines[i]);
        set(c, KEY_HISTORY, out.toString());
        return now;
    }

    /** Pone (o saca, con "") tu sticker en la respuesta de la vuelta con esa hora. */
    static synchronized void setReaction(Context c, long time, String emoji) {
        String all = get(c, KEY_HISTORY, "");
        if (all.isEmpty() || time <= 0) return;
        String[] lines = all.split("\n");
        String stamp = String.valueOf(time);
        for (int i = 0; i < lines.length; i++) {
            String[] p = lines[i].split("\\|", -1);
            if (p.length < 3 || !p[2].trim().equals(stamp)) continue;
            lines[i] = p[0] + "|" + p[1] + "|" + p[2] + "|" + (p.length > 3 ? p[3] : "t") + "|"
                    + (emoji == null ? "" : emoji.replace("|", ""));
            set(c, KEY_HISTORY, String.join("\n", lines));
            return;
        }
    }

    static String escape(String s) {
        return s.replace("\\", "\\\\").replace("|", "\\p").replace("\r", "").replace("\n", "\\n");
    }

    static String unescape(String s) {
        if (s.indexOf('\\') < 0) return s;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                b.append(n == 'n' ? '\n' : n == 'p' ? '|' : n);
            } else b.append(ch);
        }
        return b.toString();
    }

    /** Todo el historial, de lo más viejo a lo más nuevo. Lee también el formato antiguo "dijiste|contestó". */
    static List<Turn> history(Context c) {
        return parseHistory(get(c, KEY_HISTORY, ""));
    }

    static List<Turn> parseHistory(String all) {
        List<Turn> out = new ArrayList<>();
        if (all == null || all.isEmpty()) return out;
        String[] lines = all.split("\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String[] p = lines[i].split("\\|", -1);
            if (p[0].trim().isEmpty()) continue;
            long time = 0;
            if (p.length > 2) {
                try {
                    time = Long.parseLong(p[2].trim());
                } catch (NumberFormatException ignored) {
                }
            }
            out.add(new Turn(unescape(p[0]), p.length > 1 ? unescape(p[1]) : "", time,
                    p.length > 3 && p[3].trim().equals("v"), p.length > 4 ? p[4].trim() : ""));
        }
        return out;
    }

    static void set(Context c, String key, String value) {
        sp(c).edit().putString(key, value == null ? "" : value.trim()).apply();
        // los widgets grandes muestran tus notas y compras: que se vean al día
        if (KEY_NOTES.equals(key) || KEY_SHOPPING.equals(key)) JuevesWidget.refresh(c.getApplicationContext() != null ? c.getApplicationContext() : c);
    }
}
