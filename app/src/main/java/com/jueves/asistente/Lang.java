package com.jueves.asistente;

import android.content.Context;
import android.speech.tts.TextToSpeech;

import java.util.Locale;

/**
 * Idioma en que Jueves escucha, habla y responde (Ajustes > Idioma).
 *
 * En español todo funciona como siempre. En otro idioma Jueves usa Gemini para
 * entender lo que le dices (lo pasa al español para hacer las órdenes del
 * teléfono) y para responderte en tu idioma. Sin clave de Gemini sigue en español.
 * "Oye jueves" y "cállate" se siguen diciendo en español en todos los idiomas.
 */
final class Lang {

    static final String KEY = "language";

    static final class L {
        final String code;      // es, en, ...
        final String tag;       // etiqueta para el reconocedor de voz: es-CL, en-US, ...
        final String own;       // nombre en su propio idioma
        final String spanish;   // nombre en español
        final String hello;     // frase de prueba de la voz
        final String listening; // lo que dice el dictado del chat

        L(String code, String tag, String own, String spanish, String hello, String listening) {
            this.code = code;
            this.tag = tag;
            this.own = own;
            this.spanish = spanish;
            this.hello = hello;
            this.listening = listening;
        }

        Locale locale() {
            return Locale.forLanguageTag(tag);
        }

        boolean isSpanish() {
            return "es".equals(code);
        }
    }

    static final L[] ALL = {
            new L("es", "es-CL", "Español", "español", "Hola, soy Jueves.", "Te escucho"),
            new L("en", "en-US", "English", "inglés", "Hi, I'm Jueves.", "I'm listening"),
            new L("pt", "pt-BR", "Português", "portugués", "Oi, eu sou o Jueves.", "Estou ouvindo"),
            new L("fr", "fr-FR", "Français", "francés", "Salut, je suis Jueves.", "Je t'écoute"),
            new L("it", "it-IT", "Italiano", "italiano", "Ciao, sono Jueves.", "Ti ascolto"),
            new L("de", "de-DE", "Deutsch", "alemán", "Hallo, ich bin Jueves.", "Ich höre zu"),
            new L("ja", "ja-JP", "日本語", "japonés", "こんにちは、フエベスです。", "聞いています"),
            new L("ko", "ko-KR", "한국어", "coreano", "안녕하세요, 후에베스예요.", "듣고 있어요"),
            new L("zh", "zh-CN", "中文", "chino", "你好，我是Jueves。", "我在听"),
            new L("ru", "ru-RU", "Русский", "ruso", "Привет, я Хуэвес.", "Слушаю"),
    };

    /** Lo que se ve en el prompt de Gemini; lo llena {@link #active}. */
    private static volatile L cached = ALL[0];

    private Lang() {
    }

    static L byCode(String code) {
        for (L l : ALL) if (l.code.equals(code)) return l;
        return ALL[0];
    }

    /** El idioma elegido en Ajustes, aunque falte la clave de Gemini. */
    static L chosen(Context c) {
        return byCode(Prefs.get(c, KEY, "es"));
    }

    /** El idioma que de verdad usa: el elegido si hay clave de Gemini, si no español. */
    static L active(Context c) {
        L l = chosen(c);
        if (!l.isSpanish() && Prefs.get(c, Prefs.KEY_GEMINI, "").isEmpty()) l = ALL[0];
        cached = l;
        return l;
    }

    static void set(Context c, String code) {
        Prefs.set(c, KEY, code);
        active(c);
    }

    /** La frase del prompt de Gemini que dice en qué idioma escribir. */
    static String writeLine() {
        L l = cached;
        if (l.isSpanish()) {
            return "Escribe en español neutro, sin modismos, como alguien de confianza que escribe por mensaje: ";
        }
        return "Responde SIEMPRE en " + l.spanish + " (" + l.own + "), aunque estas instrucciones y algunos "
                + "datos vengan en español. Escribe como alguien de confianza que escribe por WhatsApp: ";
    }

    /** Pone el idioma en la voz si cambió. Devuelve false si el teléfono no tiene voz para ese idioma. */
    static boolean applyTo(Context c, TextToSpeech tts) {
        L l = active(c);
        try {
            Locale cur = tts.getVoice() != null ? tts.getVoice().getLocale() : null;
            if (cur != null && l.code.equals(cur.getLanguage())) return true;
            Locale[] options = l.isSpanish()
                    ? new Locale[]{phoneSpanish(), new Locale("es", "US"), new Locale("es", "ES"), new Locale("es")}
                    : new Locale[]{l.locale(), new Locale(l.code)};
            for (Locale o : options) {
                if (tts.setLanguage(o) >= TextToSpeech.LANG_AVAILABLE) return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /** El español del teléfono si está en español; si no, español de Chile. */
    static Locale phoneSpanish() {
        Locale device = Locale.getDefault();
        return "es".equals(device.getLanguage()) ? device : new Locale("es", "CL");
    }

    /** Etiqueta para el reconocedor de voz del teléfono. */
    static String recognizerTag(Context c) {
        L l = active(c);
        return l.isSpanish() ? phoneSpanish().toLanguageTag() : l.tag;
    }

    // ------------------------------------------------- traducir con Gemini

    /** Lo que dijiste, en español de Chile, para que las órdenes del teléfono lo entiendan. */
    static String toSpanish(String key, String text, L from) throws Exception {
        String out = Gemini.once(key, "Traduces al español de Chile lo que una persona le dice a su asistente "
                + "de voz en el teléfono. La persona habla " + from.spanish + ". Si dice sí o no, escribe solo "
                + "«sí» o «no». Deja igual los nombres de personas, apps, lugares y canciones. "
                + "Escribe solo la frase traducida, sin comillas ni explicaciones.", text);
        out = out == null ? "" : out.trim();
        return out.isEmpty() ? text : out;
    }

    /** Una respuesta de Jueves, del español al idioma elegido. */
    static String fromSpanish(String key, String text, L to) throws Exception {
        String out = Gemini.once(key, "Traduces al " + to.spanish + " (" + to.own + ") las respuestas de un "
                + "asistente de voz. Mantén igual los emojis, los saltos de línea, las líneas que dicen solo ///, "
                + "una primera línea que empiece con «R: » y todo lo que esté dentro de bloques ```. "
                + "Escribe solo la traducción, sin comillas ni explicaciones.", text);
        out = out == null ? "" : out.trim();
        return out.isEmpty() ? text : out;
    }
}
