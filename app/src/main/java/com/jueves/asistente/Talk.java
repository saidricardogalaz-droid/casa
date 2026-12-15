package com.jueves.asistente;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cómo viaja una respuesta de Jueves dentro de la app, para que pueda mandar varios mensajes
 * seguidos, reaccionar con un emoji y mostrar código.
 *
 * Formato (texto simple, se guarda así en el historial del teléfono):
 *   R: 😂            primera línea opcional: la reacción de Jueves a tu mensaje
 *   Primer mensaje
 *   ///              una línea con /// separa un mensaje del siguiente
 *   Segundo mensaje, que puede traer ```código```
 *
 * Una respuesta sin nada de eso es un solo mensaje, como las de siempre.
 */
final class Talk {

    /** Marca al comienzo de una respuesta privada (un mensaje o la pantalla): va como notificación, no en voz alta. */
    static final String PRIVATE = "\u0001privado\u0001";

    static boolean isPrivate(String reply) {
        return reply != null && reply.startsWith(PRIVATE);
    }

    static String unmark(String reply) {
        return isPrivate(reply) ? reply.substring(PRIVATE.length()) : reply;
    }


    /** Los "stickers" que se pueden poner a un mensaje. */
    static final String[] REACTIONS = {"❤️", "😂", "👍", "😮", "😢", "🔥", "🙏"};
    static final String SEP = "\n///\n";
    static final int MAX_PARTS = 4;

    private static final Pattern REACT_LINE = Pattern.compile(
            "(?m)^\\s*\\(?(?:R|Reacci[oó]n|Reacciono)\\s*:\\s*(\\S{1,8})\\s*\\)?\\s*$");
    private static final Pattern SPLIT = Pattern.compile("(?m)^\\s*///\\s*$");
    private static final Pattern CODE = Pattern.compile("```([\\w+#.-]*)[ \\t]*\\n?([\\s\\S]*?)(?:```|\\z)");

    private Talk() {
    }

    // ------------------------------------------------------------------ leer

    /** La reacción de Jueves a tu mensaje, o null. */
    static String react(String s) {
        if (s == null) return null;
        Matcher m = REACT_LINE.matcher(hideCode(s));
        while (m.find()) {
            String e = known(m.group(1));
            if (e != null) return e;
        }
        return null;
    }

    /** Los mensajes, en orden, sin la línea de la reacción. */
    static List<String> parts(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        String body = stripReact(s);
        // No partir dentro de un bloque de código.
        List<String> codes = new ArrayList<>();
        String masked = mask(body, codes);
        for (String p : SPLIT.split(masked)) {
            String t = unmask(p, codes).trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    /** Partes de un mensaje: {"t", texto} o {"c", lenguaje, código}. */
    static List<String[]> segments(String part) {
        List<String[]> out = new ArrayList<>();
        Matcher m = CODE.matcher(part);
        int at = 0;
        while (m.find()) {
            String before = part.substring(at, m.start()).trim();
            if (!before.isEmpty()) out.add(new String[]{"t", before});
            String code = m.group(2).replaceAll("\\s+\\z", "");
            if (!code.trim().isEmpty()) out.add(new String[]{"c", m.group(1).trim(), code});
            at = m.end();
        }
        String rest = part.substring(at).trim();
        if (!rest.isEmpty()) out.add(new String[]{"t", rest});
        return out;
    }

    static boolean hasCode(String s) {
        return s != null && s.contains("```");
    }

    /** Todo el texto para copiar o guardar en un PDF: los mensajes con una línea en blanco entre ellos. */
    static String plain(String s) {
        StringBuilder b = new StringBuilder();
        for (String p : parts(s)) {
            if (b.length() > 0) b.append("\n\n");
            b.append(p);
        }
        return b.toString();
    }

    /** Lo que se muestra en una sola línea (Inicio, notificación): sin código. */
    static String display(String s) {
        StringBuilder b = new StringBuilder();
        for (String p : parts(s)) {
            for (String[] seg : segments(p)) {
                if (b.length() > 0) b.append(' ');
                b.append(seg[0].equals("c") ? "[código en el chat]" : seg[1]);
            }
        }
        return b.toString().replaceAll("\\s+", " ").trim();
    }

    /** Lo que se dice en voz alta: sin código, sin emojis y sin markdown. */
    static String speech(String s) {
        StringBuilder b = new StringBuilder();
        boolean code = false;
        for (String p : parts(s)) {
            for (String[] seg : segments(p)) {
                if (seg[0].equals("c")) {
                    code = true;
                    continue;
                }
                if (b.length() > 0) b.append(' ');
                b.append(seg[1]);
            }
        }
        String t = Gemini.forSpeech(b.toString());
        if (code && !TextTools.norm(t).contains("chat")) t = (t + " Te dejé el código en el chat.").trim();
        return t;
    }

    /**
     * Mientras la respuesta todavía va llegando: la primera frase completa que ya se puede decir en
     * voz alta, o null si todavía no hay una (o si trae código, que se arma entero).
     */
    static String firstSentence(String partialRaw) {
        if (partialRaw == null) return null;
        String t = partialRaw.trim();
        if (t.isEmpty() || t.contains("```") || t.contains("`")) return null;
        // La línea de la reacción («R: 😂») tiene que llegar completa.
        if (!t.contains("\n") && (t.matches("\\(?R(e(a(c\\w*)?)?)?\\s*")
                || t.matches("(?s)\\(?(R|Reacci[oó]n|Reacciono)\\s*:.*"))) return null;
        String spoken = speech(fromAi(t, true));
        Matcher m = Pattern.compile("^(.{18,}?[.!?…])\\s+\\S").matcher(spoken);
        if (!m.find()) return null;
        String first = m.group(1).trim();
        // «Son las 3.» y nada más es una respuesta entera: la dice el final.
        return first.length() >= 18 ? first : null;
    }

    /** Lo que falta por decir, si ya se dijo el comienzo. null si no calza (entonces se dice todo). */
    static String rest(String fullSpeech, String alreadySaid) {
        if (fullSpeech == null || alreadySaid == null) return null;
        if (fullSpeech.startsWith(alreadySaid)) return fullSpeech.substring(alreadySaid.length()).trim();
        String a = TextTools.norm(alreadySaid), f = TextTools.norm(fullSpeech);
        if (!f.startsWith(a)) return null;
        // Mismas palabras con otra puntuación: corta en la misma cantidad de palabras.
        int words = a.isEmpty() ? 0 : a.split(" ").length;
        String[] w = fullSpeech.trim().split("\\s+");
        if (words > w.length) return null;
        return String.join(" ", java.util.Arrays.copyOfRange(w, words, w.length)).trim();
    }

    // ---------------------------------------------------------------- armar

    /**
     * Ordena lo que escribió Gemini: valida la reacción, junta si mandó demasiados mensajes,
     * y limpia el markdown fuera del código.
     * @param voice true si la respuesta se va a decir en voz alta (sin emojis en el texto)
     */
    static String fromAi(String raw, boolean voice) {
        String e = react(raw);
        List<String> ps = parts(raw);
        while (ps.size() > MAX_PARTS) {
            String last = ps.remove(ps.size() - 1);
            ps.set(ps.size() - 1, ps.get(ps.size() - 1) + "\n\n" + last);
        }
        StringBuilder out = new StringBuilder();
        if (e != null) out.append("R: ").append(e).append('\n');
        int n = 0;
        for (String p : ps) {
            String clean = cleanPart(p, voice);
            if (clean.isEmpty()) continue;
            if (n++ > 0) out.append(SEP);
            out.append(clean);
        }
        return out.toString().trim();
    }

    /** Une un mensaje y una reacción en el formato de arriba. */
    static String withReact(String emoji, String text) {
        String e = known(emoji);
        if (e == null || text == null || react(text) != null) return text;
        return "R: " + e + "\n" + text;
    }

    /**
     * Para respuestas que no vienen de Gemini: Jueves igual reacciona cuando calza
     * (le das las gracias, te ríes, le cuentas algo bueno o malo).
     */
    static String autoReact(String heard, String said) {
        if (said == null || react(said) != null) return said;
        String t = " " + TextTools.norm(heard) + " ";
        String e = null;
        if (t.matches(".* (gracias|te pasaste|eres lo maximo|eres el mejor|te quiero|bacan|buenisimo|genial) .*")) e = "❤️";
        else if (t.matches(".* (jaja\\w*|jsjs\\w*|xd|lol) .*")) e = "😂";
        else if (t.matches(".* (estoy triste|me siento mal|mal dia|se murio|murio) .*")) e = "🙏";
        else if (t.matches(".* (aprobe|gane|me fue bien|lo logre|me resulto|funciono) .*")) e = "🔥";
        return e == null ? said : withReact(e, said);
    }

    // ---------------------------------------------------------- internas

    private static String cleanPart(String p, boolean voice) {
        StringBuilder b = new StringBuilder();
        for (String[] seg : segments(p)) {
            if (b.length() > 0) b.append('\n');
            if (seg[0].equals("c")) {
                b.append("```").append(seg[1]).append('\n').append(seg[2]).append("\n```");
                continue;
            }
            String t = seg[1].replaceAll("\\*\\*|__", "")
                    .replaceAll("(?m)^#+\\s*", "")
                    .replaceAll("(?m)^\\s*[*•]\\s+", "- ")
                    .replaceAll("\\[([^\\]]+)\\]\\((https?://[^)]+)\\)", "$1 ($2)")
                    .replaceAll("(?<![\\w`])`([^`\\n]+)`", "$1")
                    .replaceAll("\\s+—\\s+", ", ")
                    .replace("—", ", ")
                    .replaceAll("[ \\t]+\\n", "\n")
                    .replaceAll("\\n{3,}", "\n\n")
                    .trim();
            if (voice) t = t.replaceAll("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}\\x{200D}]", "")
                    .replaceAll("[ \\t]{2,}", " ").trim();
            b.append(t);
        }
        return b.toString().trim();
    }

    private static String stripReact(String s) {
        List<String> codes = new ArrayList<>();
        String masked = mask(s, codes);
        Matcher m = REACT_LINE.matcher(masked);
        StringBuffer out = new StringBuffer();
        while (m.find()) m.appendReplacement(out, known(m.group(1)) != null ? "" : Matcher.quoteReplacement(m.group()));
        m.appendTail(out);
        return unmask(out.toString(), codes);
    }

    private static String hideCode(String s) {
        return CODE.matcher(s).replaceAll(" ");
    }

    private static String mask(String s, List<String> codes) {
        Matcher m = CODE.matcher(s);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            codes.add(m.group());
            m.appendReplacement(out, "\u0000" + (codes.size() - 1) + "\u0000");
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String unmask(String s, List<String> codes) {
        Matcher m = Pattern.compile("\u0000(\\d+)\u0000").matcher(s);
        StringBuffer out = new StringBuffer();
        while (m.find()) m.appendReplacement(out, Matcher.quoteReplacement(codes.get(Integer.parseInt(m.group(1)))));
        m.appendTail(out);
        return out.toString();
    }

    /** El emoji si es uno de los permitidos (con o sin el selector de variante), o null. */
    static String known(String e) {
        if (e == null) return null;
        String bare = e.replace("️", "").trim();
        for (String r : REACTIONS) if (r.replace("️", "").equals(bare)) return r;
        return null;
    }
}
