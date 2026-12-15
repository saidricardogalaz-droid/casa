package com.jueves.asistente;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lo que Jueves sabe gracias a internet, todo gratis y sin claves:
 * noticias (Google Noticias), "¿qué es...?" (Wikipedia), traducciones
 * (MyMemory) y el valor del dólar o el euro (open.er-api.com).
 * Cada método se llama desde un hilo de fondo y devuelve el texto a decir.
 */
final class Knowledge {

    private static final String NEWS_TAIL = "hl=es-419&gl=CL&ceid=CL:es-419";

    private Knowledge() {
    }

    // ------------------------------------------------------------ noticias

    /** Temas de Google Noticias. */
    private static final String[][] NEWS_TOPICS = {
            {"deporte", "SPORTS"}, {"futbol", "SPORTS"},
            {"tecnologia", "TECHNOLOGY"}, {"tecno", "TECHNOLOGY"},
            {"ciencia", "SCIENCE"},
            {"economia", "BUSINESS"}, {"negocio", "BUSINESS"},
            {"espectaculo", "ENTERTAINMENT"}, {"entretencion", "ENTERTAINMENT"},
            {"farandula", "ENTERTAINMENT"}, {"entretenimiento", "ENTERTAINMENT"},
            {"salud", "HEALTH"},
            {"mundo", "WORLD"}, {"internacional", "WORLD"},
            {"chile", "NATION"}, {"nacional", "NATION"},
    };

    /**
     * "noticias", "noticias de deportes", "noticias sobre la selección".
     * @param t la frase ya normalizada
     */
    static String news(String t) throws Exception {
        String topic = null;
        String label = "";
        for (String[] k : NEWS_TOPICS) {
            if (t.matches(".*\\b" + k[0] + "s?\\b.*")) {
                topic = k[1];
                label = " de " + (k[1].equals("NATION") ? "Chile" : k[0] + (k[0].endsWith("a") ? "" : "s"));
                break;
            }
        }
        String query = null;
        if (topic == null) {
            Matcher m = Pattern.compile("\\bnoticias? (de|sobre|del|de la|acerca de) (.+)$").matcher(t);
            if (m.find()) query = m.group(2).replaceAll("\\b(hoy|ultimas)\\b", "").trim();
            if (query != null && query.isEmpty()) query = null;
        }
        String url;
        if (topic != null) {
            url = "https://news.google.com/rss/headlines/section/topic/" + topic + "?" + NEWS_TAIL;
        } else if (query != null) {
            url = "https://news.google.com/rss/search?q=" + URLEncoder.encode(query, "UTF-8") + "&" + NEWS_TAIL;
            label = " sobre " + query;
        } else {
            url = "https://news.google.com/rss?" + NEWS_TAIL;
        }
        List<String> titles = parseRssTitles(httpGet(url), 5);
        if (titles.isEmpty()) return "No encontré noticias" + label + ".";
        return speakHeadlines("Las noticias" + label, titles);
    }

    static String speakHeadlines(String intro, List<String> titles) {
        String[] nums = {"Uno", "Dos", "Tres", "Cuatro", "Cinco", "Seis"};
        StringBuilder out = new StringBuilder(intro).append(". ");
        for (int i = 0; i < titles.size(); i++) {
            out.append(nums[Math.min(i, nums.length - 1)]).append(": ").append(titles.get(i));
            if (!titles.get(i).matches(".*[.!?]$")) out.append('.');
            out.append(' ');
        }
        return out.toString().trim();
    }

    /** Saca los títulos de un RSS, sin el nombre del diario que Google pone al final. */
    static List<String> parseRssTitles(String xml, int max) {
        List<String> out = new ArrayList<>();
        Matcher item = Pattern.compile("<item>(.*?)</item>", Pattern.DOTALL).matcher(xml);
        Pattern titleP = Pattern.compile("<title>(.*?)</title>", Pattern.DOTALL);
        while (item.find() && out.size() < max) {
            Matcher tm = titleP.matcher(item.group(1));
            if (!tm.find()) continue;
            String title = unescape(tm.group(1).replace("<![CDATA[", "").replace("]]>", "")).trim();
            int dash = title.lastIndexOf(" - ");
            if (dash > 15) title = title.substring(0, dash).trim();
            if (!title.isEmpty() && !out.contains(title)) out.add(title);
        }
        return out;
    }

    static String unescape(String s) {
        Matcher m = Pattern.compile("&#(\\d+);").matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(
                    String.valueOf((char) Integer.parseInt(m.group(1)))));
        }
        m.appendTail(sb);
        return sb.toString().replace("&quot;", "\"").replace("&apos;", "'")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
                .replace("&amp;", "&");
    }

    // ------------------------------------------------------------ Wikipedia

    private static final Pattern ASK = Pattern.compile(
            "^(que es|que son|que era|que fue|quien es|quien fue|quienes son|quienes fueron"
                    + "|que significa|que quiere decir|hablame de|hablame sobre|cuentame de|cuentame sobre"
                    + "|que sabes de|que sabes sobre|informacion sobre|dime que es|dime quien es|dime quien fue)"
                    + " (.+)$");

    /** El tema de una pregunta tipo "¿quién es Messi?", o null si no es una pregunta así. */
    static String askTopic(String t) {
        Matcher m = ASK.matcher(t);
        if (!m.find()) return null;
        String topic = m.group(2).replaceAll("^(la palabra|el termino|el|la|los|las|un|una|unos|unas) ", "").trim();
        return topic.length() < 2 ? null : topic;
    }

    static String wikipedia(String topic) throws Exception {
        String url = "https://es.wikipedia.org/w/api.php?action=query&format=json&redirects=1"
                + "&generator=search&gsrlimit=1&prop=extracts&exintro=1&explaintext=1&exsentences=3"
                + "&gsrsearch=" + URLEncoder.encode(topic, "UTF-8");
        String extract = parseWikiExtract(httpGet(url));
        if (extract == null) return "No encontré nada sobre " + topic + ".";
        return shortSummary(extract, 320);
    }

    /**
     * Un artículo más largo de Wikipedia, para hacer un PDF o un Word sin Gemini.
     * Devuelve texto con "# Título" y "## Sección", o null si no hay nada.
     */
    static String wikipediaArticle(String topic) throws Exception {
        String url = "https://es.wikipedia.org/w/api.php?action=query&format=json&redirects=1"
                + "&generator=search&gsrlimit=1&prop=extracts&explaintext=1&exsectionformat=wiki"
                + "&exchars=6000&gsrsearch=" + URLEncoder.encode(topic, "UTF-8");
        JSONObject q = new JSONObject(httpGet(url)).optJSONObject("query");
        JSONObject pages = q == null ? null : q.optJSONObject("pages");
        if (pages == null || pages.length() == 0) return null;
        JSONObject page = pages.getJSONObject(pages.keys().next());
        String ex = page.optString("extract", "").trim();
        if (ex.isEmpty()) return null;
        return articleText(page.optString("title", topic), ex);
    }

    /** Pasa el texto de Wikipedia ("== Historia ==") al formato de documento de Jueves. */
    static String articleText(String title, String extract) {
        StringBuilder out = new StringBuilder("# ").append(title).append('\n');
        for (String line : extract.split("\n")) {
            String l = line.trim();
            if (l.isEmpty()) continue;
            if (l.matches("={2,}\\s*.+?\\s*={2,}")) {
                String h = l.replaceAll("^=+\\s*|\\s*=+$", "");
                // Secciones que no sirven en un documento corto.
                if (h.matches("(?i)(referencias|véase también|enlaces externos|bibliografía|notas)")) break;
                out.append("## ").append(h).append('\n');
            } else {
                String clean = l.replaceAll("\\s*\\[[^\\]]*\\]", "");
                if (!clean.endsWith("…") && !clean.endsWith("...")) out.append(clean).append('\n');
                else out.append(clean.replaceAll("[.…]+$", "")).append("...\n");
            }
        }
        out.append("\nFuente: Wikipedia en español.");
        return out.toString().replaceAll("(?m)^## .+\n(?=## |\nFuente)", "");
    }

    /** Traduce del español al inglés (para pedir imágenes). Devuelve el mismo texto si falla. */
    static String toEnglish(String text) {
        try {
            if ("en".equals(Translate.guess(text))) return text;
            return Translate.withMyMemory(text, "es", "en");
        } catch (Exception e) {
            return text;
        }
    }

    static String parseWikiExtract(String json) throws Exception {
        JSONObject q = new JSONObject(json).optJSONObject("query");
        if (q == null) return null;
        JSONObject pages = q.optJSONObject("pages");
        if (pages == null || pages.length() == 0) return null;
        JSONObject page = pages.getJSONObject(pages.keys().next());
        String ex = page.optString("extract", "").trim();
        return ex.isEmpty() ? null : ex;
    }

    /** Quita lo que está entre paréntesis (pronunciación, fechas) y corta en una frase completa. */
    static String shortSummary(String text, int max) {
        String s = text;
        String prev;
        do {
            prev = s;
            s = s.replaceAll("\\s*\\([^()]*\\)", "");
        } while (!s.equals(prev));
        s = s.replaceAll("\\s*\\[[^\\]]*\\]", "").replaceAll("\\s+", " ").trim();
        if (s.length() <= max) return s;
        int cut = -1;
        for (int i = 0; i < s.length() && i < max; i++) {
            if (s.charAt(i) == '.' && (i + 1 >= s.length() || s.charAt(i + 1) == ' ')) cut = i;
        }
        return cut > 40 ? s.substring(0, cut + 1) : s.substring(0, max).replaceAll("\\s\\S*$", "") + "...";
    }

    // ------------------------------------------------------------ traducir

    private static final String[][] LANGS = {
            {"ingles", "en", "inglés"}, {"frances", "fr", "francés"}, {"portugues", "pt", "portugués"},
            {"italiano", "it", "italiano"}, {"aleman", "de", "alemán"}, {"japones", "ja", "japonés"},
            {"chino", "zh", "chino"}, {"coreano", "ko", "coreano"}, {"ruso", "ru", "ruso"},
            {"espanol", "es", "español"}, {"castellano", "es", "español"},
    };

    /** {texto, código, nombre} de "traduce hola al inglés" o "cómo se dice perro en francés". */
    static String[] translateRequest(String t) {
        Matcher m = Pattern.compile("^(traduce|traduceme|traducir|como se dice|como se escribe|como digo)"
                + " (.+?) (al|en|a) ([a-z]+)$").matcher(t);
        if (!m.find()) return null;
        for (String[] l : LANGS) {
            if (m.group(4).equals(l[0])) return new String[]{m.group(2).trim(), l[1], l[2]};
        }
        return null;
    }

    static String translate(android.content.Context c, String[] req) throws Exception {
        Translate.Result r;
        try {
            r = Translate.run(c, req[0], null, req[1]);
        } catch (Exception e) {
            if ("limite".equals(e.getMessage())) {
                return "El traductor gratis llegó a su límite de hoy. Si pones tu clave de Gemini en Ajustes, traduzco sin límite.";
            }
            if ("malo".equals(e.getMessage())) {
                return "No me salió una traducción confiable de eso. Con tu clave de Gemini en Ajustes traduzco mucho mejor.";
            }
            throw e;
        }
        if (r.swapped) return "Eso ya está en " + req[2] + ". En " + Translate.name(r.to) + " sería: " + r.text;
        return "En " + req[2] + " se dice: " + r.text;
    }

    // ------------------------------------------------------------ dólar y euro

    private static final String[][] CURRENCIES = {
            {"dolares?|dolar|usd", "USD", "dólares"},
            {"euros?", "EUR", "euros"},
            {"pesos argentinos?", "ARS", "pesos argentinos"},
            {"pesos mexicanos?", "MXN", "pesos mexicanos"},
            {"reales|real", "BRL", "reales"},
            {"soles|sol peruano", "PEN", "soles"},
            {"libras?", "GBP", "libras"},
            {"yenes|yen", "JPY", "yenes"},
            {"pesos( chilenos)?|lucas|clp", "CLP", "pesos"},
    };

    /**
     * {monto, de, a} para "a cuánto está el dólar", "convierte 20 dólares a pesos",
     * "cuántos pesos son 50 euros". Null si no habla de monedas.
     */
    static String[] currencyRequest(String t) {
        boolean asks = t.matches(".*\\b(dolar|dolares|euro|euros|real|reales|libra|libras|yen|yenes|soles)\\b.*")
                && t.matches(".*\\b(cuanto|cuantos|valor|precio|esta el|convierte|convertir|cambio|pasa|son|vale)\\b.*");
        if (!asks) return null;
        String from = null;
        String to = null;
        double amount = 1;
        Matcher am = Pattern.compile("(\\d+(?: punto \\d+)?)\\s+([a-z ]+)").matcher(t);
        int fromPos = -1;
        if (am.find()) {
            amount = Double.parseDouble(am.group(1).replace(" punto ", "."));
            String c = code(am.group(2));
            if (c != null) {
                from = c;
                fromPos = am.start();
            }
        }
        for (String[] cur : CURRENCIES) {
            Matcher m = Pattern.compile("\\b(" + cur[0] + ")\\b").matcher(t);
            while (m.find()) {
                if (cur[1].equals(from)) continue;
                if (from == null && !cur[1].equals("CLP")) {
                    from = cur[1];
                } else if (to == null && m.start() != fromPos) {
                    to = cur[1];
                }
            }
        }
        if (from == null) return null;
        if (to == null) to = from.equals("CLP") ? "USD" : "CLP";
        return new String[]{String.valueOf(amount), from, to};
    }

    private static String code(String words) {
        for (String[] cur : CURRENCIES) {
            if (words.matches("(" + cur[0] + ")\\b.*")) return cur[1];
        }
        return null;
    }

    private static String name(String code) {
        for (String[] cur : CURRENCIES) if (cur[1].equals(code)) return cur[2];
        return code;
    }

    static String currency(String[] req) throws Exception {
        double rate = new JSONObject(httpGet("https://open.er-api.com/v6/latest/" + req[1]))
                .getJSONObject("rates").getDouble(req[2]);
        return currencyText(Double.parseDouble(req[0]), req[1], req[2], rate);
    }

    static String currencyText(double amount, String from, String to, double rate) {
        double result = amount * rate;
        String a = money(amount, from);
        String r = money(result, to);
        if (amount == 1) {
            String one = from.equals("USD") ? "El dólar" : from.equals("EUR") ? "El euro" : "Un " + name(from);
            return one + " está a unos " + r + ".";
        }
        return a + " son unos " + r + ".";
    }

    private static String money(double v, String code) {
        String num;
        if (v >= 100 || code.equals("CLP") || code.equals("JPY")) {
            num = String.format(Locale.GERMANY, "%,d", Math.round(v));
        } else {
            num = String.format(Locale.GERMANY, "%.2f", v).replaceAll(",00$", "");
        }
        return num + " " + name(code);
    }

    // ------------------------------------------------------------ red

    static String httpGet(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "Jueves/2 (Android)");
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
}
