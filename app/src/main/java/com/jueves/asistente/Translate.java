package com.jueves.asistente;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Traductor de Jueves. Con clave de Gemini traduce con Gemini (rápido, modelos livianos).
 * Sin clave, o si Gemini falla, usa MyMemory, pero revisa lo que devuelve: MyMemory mezcla
 * traducciones que escribe la gente (a veces basura, groserías o etiquetas como &lt;bx id="2"/&gt;),
 * así que prefiere su traducción automática y descarta lo que no se parece a una traducción.
 * Además adivina el idioma de lo que le dan: si alguien escribe en inglés para pasarlo
 * "al inglés", entiende que lo quiere al revés.
 */
final class Translate {

    private Translate() {}

    /** Resultado: el texto traducido y el idioma al que quedó (puede ser el contrario al pedido). */
    static final class Result {
        final String text;
        final String to;
        final boolean swapped;

        Result(String text, String to, boolean swapped) {
            this.text = text;
            this.to = to;
            this.swapped = swapped;
        }
    }

    static final String[][] NAMES = {
            {"es", "español"}, {"en", "inglés"}, {"pt", "portugués"}, {"fr", "francés"}, {"it", "italiano"},
            {"de", "alemán"}, {"ja", "japonés"}, {"zh", "chino"}, {"ko", "coreano"}, {"ru", "ruso"},
    };

    static String name(String code) {
        for (String[] n : NAMES) if (n[0].equals(code)) return n[1];
        return code;
    }

    /**
     * Traduce text de from a to. from puede ser null (lo adivina). Si el texto ya está en "to",
     * lo pasa a "from" (o al español). Lanza una excepción si no sale nada confiable.
     */
    static Result run(Context c, String text, String from, String to) throws Exception {
        text = text == null ? "" : text.trim();
        if (text.isEmpty()) throw new Exception("vacio");
        String seen = guess(text);
        boolean swapped = false;
        if (seen != null && seen.equals(to)) {
            String back = from != null && !from.equals(to) ? from : (to.equals("es") ? "en" : "es");
            to = back;
            swapped = true;
        }
        String src = seen != null ? seen : (from != null ? from : "es");
        if (src.equals(to)) src = to.equals("es") ? "en" : "es";
        String key = c == null ? "" : Prefs.get(c, Prefs.KEY_GEMINI, "");
        if (!key.isEmpty()) {
            try {
                String g = withGemini(key, text, to);
                if (good(text, g)) return new Result(g, to, swapped);
            } catch (Exception ignored) {
                // sigue con MyMemory
            }
        }
        return new Result(withMyMemory(text, src, to), to, swapped);
    }

    // ------------------------------------------------------------ Gemini

    static String withGemini(String key, String text, String to) throws Exception {
        String system = "Eres un traductor profesional. Traduces de forma natural y fiel, "
                + "como lo diría una persona nativa. Respondes solo con la traducción.";
        String prompt = "Traduce al " + name(to) + " el texto que va entre las marcas. Mantén el sentido, "
                + "el tono y la puntuación. Si tiene nombres propios, déjalos igual. No agregues comillas, "
                + "notas, explicaciones ni la frase original.\n<<<\n" + text + "\n>>>";
        Gemini.MODEL_ORDER.set(Gemini.LITE_FIRST);
        Gemini.QUICK.set(true);
        try {
            return clean(Gemini.once(key, system, prompt));
        } finally {
            Gemini.MODEL_ORDER.remove();
            Gemini.QUICK.remove();
        }
    }

    // ------------------------------------------------------------ MyMemory

    static String withMyMemory(String text, String from, String to) throws Exception {
        StringBuilder out = new StringBuilder();
        for (String part : pieces(text)) {
            String json = Knowledge.httpGet("https://api.mymemory.translated.net/get?mt=1&langpair="
                    + code(from) + "|" + code(to) + "&q=" + URLEncoder.encode(part, "UTF-8"));
            String t = pick(part, json);
            if (t == null) throw new Exception("malo");
            if (out.length() > 0) out.append(' ');
            out.append(t);
        }
        return out.toString();
    }

    private static String code(String c) {
        if (c.equals("zh")) return "zh-CN";
        if (c.equals("pt")) return "pt-BR";
        return c;
    }

    /** Elige, entre lo que devuelve MyMemory, la mejor traducción que pase la revisión. */
    static String pick(String source, String json) throws Exception {
        JSONObject o = new JSONObject(json);
        String details = o.optString("responseDetails", "");
        if (o.optBoolean("quotaFinished", false) || details.toUpperCase(Locale.ROOT).contains("MYMEMORY WARNING")) {
            throw new Exception("limite");
        }
        List<String> machine = new ArrayList<>();
        List<String> people = new ArrayList<>();
        JSONArray matches = o.optJSONArray("matches");
        if (matches != null) {
            for (int i = 0; i < matches.length(); i++) {
                JSONObject m = matches.optJSONObject(i);
                if (m == null) continue;
                String t = clean(m.optString("translation", ""));
                if (t.isEmpty()) continue;
                if ("MT!".equals(m.optString("created-by", ""))) machine.add(t);
                else if (m.optDouble("match", 0) >= 0.85) people.add(t);
            }
        }
        JSONObject data = o.optJSONObject("responseData");
        String main = data == null ? "" : clean(data.optString("translatedText", ""));
        List<String> order = new ArrayList<>(machine);
        if (!main.isEmpty()) order.add(main);
        order.addAll(people);
        for (String t : order) if (good(source, t)) return t;
        return null;
    }

    private static final Pattern TAGS = Pattern.compile("<[^>]*>|\\{\\d+\\}");

    /** Saca etiquetas, comillas que envuelven todo y espacios de más. */
    static String clean(String s) {
        if (s == null) return "";
        String t = Knowledge.unescape(TAGS.matcher(s).replaceAll(" "));
        t = t.replaceAll("[ \\t]+", " ").replaceAll(" +([.,;:!?])", "$1").trim();
        t = t.replaceFirst("^(?i)(traducci[oó]n|translation)\\s*:\\s*", "");
        if (t.length() > 1 && "\"'«“".indexOf(t.charAt(0)) >= 0 && "\"'»”".indexOf(t.charAt(t.length() - 1)) >= 0) {
            t = t.substring(1, t.length() - 1).trim();
        }
        return t;
    }

    private static final Pattern RUDE = Pattern.compile(
            "(?i)\\b(puta|puto|mierda|joder|co[ñn]o|verga|pendej\\w*|culiao|weon|huev[oó]n|fuck\\w*|shit\\w*|bitch\\w*"
                    + "|asshole|dick|merda|porra|caralho|putain|merde|cazzo|scheiße|scheisse)\\b");

    /** ¿Parece una traducción de verdad? Sin etiquetas, sin groserías que no estaban, largo razonable. */
    static boolean good(String source, String t) {
        if (t == null) return false;
        t = t.trim();
        if (t.isEmpty() || t.contains("<") || t.contains(">")) return false;
        if (t.toUpperCase(Locale.ROOT).contains("MYMEMORY")) return false;
        if (RUDE.matcher(t).find() && !RUDE.matcher(source).find()) return false;
        int a = source.trim().length(), b = t.length();
        if (b > a * 4 + 16 || b * 5 < a) return false;
        for (char ch : new char[]{'(', '[', '{'}) {
            if (t.indexOf(ch) >= 0 && source.indexOf(ch) < 0) return false;
        }
        String low = t.toLowerCase(Locale.ROOT);
        if (low.startsWith("example") && !source.toLowerCase(Locale.ROOT).contains("ejemplo")) return false;
        return true;
    }

    /** Pedazos de hasta 450 letras (el límite de MyMemory), cortando en frases. */
    static List<String> pieces(String text) {
        List<String> parts = new ArrayList<>();
        StringBuilder piece = new StringBuilder();
        for (int[] s : ReadText.sentences(text)) {
            String one = text.substring(s[0], s[1]);
            while (one.length() > 450) {
                if (piece.length() > 0) {
                    parts.add(piece.toString());
                    piece.setLength(0);
                }
                int cut = one.lastIndexOf(' ', 450);
                if (cut < 100) cut = 450;
                parts.add(one.substring(0, cut).trim());
                one = one.substring(cut).trim();
            }
            if (piece.length() + one.length() > 450 && piece.length() > 0) {
                parts.add(piece.toString());
                piece.setLength(0);
            }
            if (piece.length() > 0) piece.append(' ');
            piece.append(one);
        }
        if (piece.length() > 0) parts.add(piece.toString());
        if (parts.isEmpty()) parts.add(text);
        return parts;
    }

    // ------------------------------------------------------------ adivinar el idioma

    private static final String[][] WORDS = {
            {"es", "el la los las de del que y en es mi me llamo hola como cómo por para con un una yo tu tú "
                    + "gracias buenos buenas días dias está esta estoy eres soy qué donde dónde quiero tengo "
                    + "pero muy también tambien ejemplo nombre mañana noche bien sí hoy ayer"},
            {"en", "the is my name i you hello hi what and of to are how thanks thank please good this it "
                    + "with for be do does am was were your we they he she have has can will not morning "
                    + "night today where who why yes"},
            {"pt", "o os as de do da que e em é meu minha olá oi como por para com um uma eu você obrigado "
                    + "obrigada bom boa dia está estou sou não sim muito também nome"},
            {"fr", "le la les de du des que et en est mon ma je tu bonjour salut comment pour avec un une "
                    + "merci bon bonne suis vous nous pas oui très aussi nom"},
            {"it", "il lo la gli le di del che e in è mio mia io tu ciao come per con un una grazie buon "
                    + "buona sono sei non sì molto anche nome"},
            {"de", "der die das und ist mein meine ich du hallo wie für mit ein eine danke gut guten bin "
                    + "nicht ja sehr auch name heiße"},
    };

    /** Código del idioma que parece el texto, o null si no se sabe. */
    static String guess(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        int kana = 0, han = 0, hangul = 0, cyr = 0, letters = 0;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (!Character.isLetter(ch)) continue;
            letters++;
            Character.UnicodeBlock b = Character.UnicodeBlock.of(ch);
            if (b == Character.UnicodeBlock.HIRAGANA || b == Character.UnicodeBlock.KATAKANA) kana++;
            else if (b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS) han++;
            else if (b == Character.UnicodeBlock.HANGUL_SYLLABLES) hangul++;
            else if (b == Character.UnicodeBlock.CYRILLIC) cyr++;
        }
        if (letters == 0) return null;
        if (kana > 0) return "ja";
        if (hangul * 2 > letters) return "ko";
        if (han * 2 > letters) return "zh";
        if (cyr * 2 > letters) return "ru";
        if (t.contains("ñ") || t.contains("¿") || t.contains("¡")) return "es";
        if (t.contains("ã") || t.contains("õ") || t.contains("ç")) return "pt";
        if (t.contains("ß") || t.contains("ä") || t.contains("ö") || t.contains("ü")) return "de";
        String[] words = t.split("[^\\p{L}']+");
        String best = null;
        int bestScore = 0, second = 0;
        for (String[] w : WORDS) {
            String set = " " + w[1] + " ";
            int score = 0;
            for (String word : words) {
                if (word.isEmpty()) continue;
                if (set.contains(" " + word + " ")) score++;
            }
            if (score > bestScore) {
                second = bestScore;
                bestScore = score;
                best = w[0];
            } else if (score > second) {
                second = score;
            }
        }
        if (bestScore == 0 || bestScore == second) return null;
        return best;
    }
}
