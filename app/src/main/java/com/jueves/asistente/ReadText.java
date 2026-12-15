package com.jueves.asistente;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/** Lo que no depende de la pantalla: cortar el texto en frases, sacar el texto de una página y traducir. */
final class ReadText {

    private ReadText() {
    }

    /** Idiomas del traductor: {nombre, código, etiqueta de voz}. */
    static final String[][] LANGS = {
            {"Inglés", "en", "en-US"}, {"Portugués", "pt", "pt-BR"}, {"Francés", "fr", "fr-FR"},
            {"Italiano", "it", "it-IT"}, {"Alemán", "de", "de-DE"}, {"Japonés", "ja", "ja-JP"},
            {"Chino", "zh", "zh-CN"}, {"Coreano", "ko", "ko-KR"}, {"Ruso", "ru", "ru-RU"},
    };

    static int langIndex(String codeOrName) {
        if (codeOrName == null) return 0;
        String p = Places.plain(codeOrName);
        for (int i = 0; i < LANGS.length; i++) {
            if (LANGS[i][1].equals(codeOrName) || Places.plain(LANGS[i][0]).equals(p)) return i;
        }
        return 0;
    }

    /** Frases con su posición en el texto: {inicio, fin}. Cortas, para marcar mientras lee. */
    static List<int[]> sentences(String text) {
        List<int[]> out = new ArrayList<>();
        Matcher m = Pattern.compile("[^.!?…\\n]*[.!?…]+[\"»”)]*|[^\\n]+").matcher(text);
        while (m.find()) {
            int s = m.start(), e = m.end();
            while (s < e && Character.isWhitespace(text.charAt(s))) s++;
            while (e > s && Character.isWhitespace(text.charAt(e - 1))) e--;
            if (e <= s) continue;
            // una frase muy larga se corta en comas para que la marca avance
            while (e - s > 400) {
                int cut = text.lastIndexOf(',', s + 380);
                if (cut <= s + 40) cut = text.lastIndexOf(' ', s + 380);
                if (cut <= s) cut = s + 380;
                out.add(new int[]{s, cut + 1});
                s = cut + 1;
                while (s < e && Character.isWhitespace(text.charAt(s))) s++;
            }
            if (e > s) out.add(new int[]{s, e});
        }
        return out;
    }

    static boolean isUrl(String s) {
        return s != null && s.trim().matches("(?i)https?://\\S+");
    }

    /** Título y texto principal de una página (los párrafos), sin menús ni código. */
    static String[] pageText(String html) {
        String h = html.replaceAll("(?is)<(script|style|noscript|svg|nav|footer|header|form|aside)[^>]*>.*?</\\1>", " ");
        String title = "";
        Matcher t = Pattern.compile("(?is)<title[^>]*>(.*?)</title>").matcher(h);
        if (t.find()) title = clean(t.group(1));
        StringBuilder b = new StringBuilder();
        Matcher p = Pattern.compile("(?is)<(p|h1|h2|h3|li)[^>]*>(.*?)</\\1>").matcher(h);
        while (p.find()) {
            String line = clean(p.group(2));
            if (line.length() < 25 && !p.group(1).toLowerCase().startsWith("h")) continue;
            if (b.length() > 0) b.append("\n\n");
            b.append(line);
            if (b.length() > 20000) break;
        }
        if (b.length() < 200) b = new StringBuilder(clean(h.replaceAll("(?is).*<body[^>]*>", "")));
        return new String[]{title, b.toString().trim()};
    }

    private static final String[][] ENTITIES = {
            {"aacute", "á"}, {"eacute", "é"}, {"iacute", "í"}, {"oacute", "ó"}, {"uacute", "ú"},
            {"Aacute", "Á"}, {"Eacute", "É"}, {"Iacute", "Í"}, {"Oacute", "Ó"}, {"Uacute", "Ú"},
            {"ntilde", "ñ"}, {"Ntilde", "Ñ"}, {"uuml", "ü"}, {"iexcl", "¡"}, {"iquest", "¿"},
            {"laquo", "«"}, {"raquo", "»"}, {"ldquo", "“"}, {"rdquo", "”"}, {"rsquo", "’"},
            {"lsquo", "‘"}, {"ndash", "-"}, {"mdash", "-"}, {"hellip", "…"}, {"deg", "°"},
    };

    private static String clean(String s) {
        for (String[] e : ENTITIES) s = s.replace("&" + e[0] + ";", e[1]);
        s = s.replaceAll("&#[xX]([0-9a-fA-F]+);", "&#x$1;");
        Matcher hex = Pattern.compile("&#x([0-9a-fA-F]+);").matcher(s);
        StringBuffer sb = new StringBuffer();
        while (hex.find()) hex.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(Integer.parseInt(hex.group(1), 16)))));
        hex.appendTail(sb);
        s = sb.toString();
        return Knowledge.unescape(s.replaceAll("(?s)<[^>]+>", " ")).replaceAll("[ \\t\\x0B\\f\\r]+", " ")
                .replaceAll(" *\\n *", "\n").trim();
    }

    /** Traduce con Gemini si hay clave, o con MyMemory revisado (ver Translate). */
    static String translate(String text, String from, String to) throws Exception {
        return Translate.run(null, text, from, to).text;
    }

    // ------------------------------------------------------------ pedir que lea

    /** "léeme esto: …", "lee este texto" + texto en la línea siguiente, o el texto y al final "léelo por mí". */
    private static final Pattern ASK_FIRST = Pattern.compile(
            "^\\s*(?:jueves[,.]?\\s*)?(?:(?:oye|porfa|por favor)[,]?\\s*)*"
                    + "(?:l[eé]e(?:me|lo|melo)?|l[eé]eme|ay[uú]dame a leer)"
                    + "(?:\\s+(?:esto|este texto|el texto|este mensaje|este cuento|en voz alta|por m[ií]|porfa|por favor))*"
                    + "\\s*(?:[:\\-–]|\\n)\\s*(.+)$",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern ASK_LAST = Pattern.compile(
            "^(.+?)[\\s,]*(?:\\n|\\s)\\s*(?:jueves[,.]?\\s*)?(?:(?:porfa|por favor)[,]?\\s*)?"
                    + "(?:l[eé]elo|l[eé]emelo|l[eé]emelo|l[eé]eme esto|l[eé]elo t[uú])(?:\\s+(?:en voz alta|por m[ií]|porfa|por favor))*[\\s.!?]*$",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /** El texto que quiere que le lean, si lo pegó junto con el pedido. null si no es eso. */
    static String readRequest(String said) {
        if (said == null) return null;
        String s = said.trim();
        Matcher m = ASK_FIRST.matcher(s);
        if (m.matches() && words(m.group(1)) >= 4) return m.group(1).trim();
        m = ASK_LAST.matcher(s);
        if (m.matches() && words(m.group(1)) >= 6) return m.group(1).trim();
        return null;
    }

    /** "léeme eso", "léemelo", "lee tu respuesta": lo último que dijo Jueves. */
    static boolean readLastAnswer(String plain) {
        return plain.matches("^(?:jueves )?(?:leeme|leemelo|lee|leelo)(?: eso| lo que (?:dijiste|escribiste|respondiste)| tu respuesta"
                + "| la respuesta| lo ultimo)?(?: en voz alta| por mi| porfa| por favor)*$")
                && !plain.matches("^(?:jueves )?lee$");
    }

    /** "lee la pantalla", "léeme lo que hay en la pantalla", "lee esta página". */
    static boolean readScreen(String plain) {
        return plain.matches("^(?:jueves )?(?:leeme|lee|leer)(?: en voz alta)? (?:la pantalla|lo que (?:hay|sale|dice) en (?:la )?pantalla"
                + "|lo que (?:hay|sale) aca|esta pagina|lo que dice aca|lo que estoy viendo)(?: en voz alta| por mi| porfa| por favor)*$");
    }

    private static int words(String s) {
        String t = s.trim();
        return t.isEmpty() ? 0 : t.split("\\s+").length;
    }
}
