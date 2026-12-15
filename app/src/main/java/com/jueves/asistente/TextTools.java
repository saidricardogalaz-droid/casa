package com.jueves.asistente;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Herramientas de texto que no dependen de Android: limpiar lo que se dijo,
 * separar órdenes, leer números, horas y duraciones, hacer cuentas y chistes.
 * Al no tocar Android se pueden probar en el computador.
 */
final class TextTools {

    static final Locale ES = new Locale("es");

    private TextTools() {
    }

    // ------------------------------------------------------------------ limpieza

    /** Minúsculas, sin tildes ni signos. La ñ se conserva. Los signos de cuentas pasan a palabras. */
    /** Devuelve el pedazo de lo que dijiste (con tildes) que corresponde a {@code plain}; si no lo encuentra, plain. */
    static String withAccents(String raw, String plain) {
        if (raw == null || plain == null || plain.isEmpty()) return plain;
        String[] words = raw.toLowerCase(ES).replaceAll("[¿?¡!,;:.«»\"]", " ").trim().split("\\s+");
        String[] target = plain.trim().split("\\s+");
        for (int a = 0; a + target.length <= words.length; a++) {
            boolean ok = true;
            for (int k = 0; k < target.length && ok; k++) ok = norm(words[a + k]).trim().equals(target[k]);
            if (ok) return String.join(" ", java.util.Arrays.copyOfRange(words, a, a + target.length));
        }
        return plain;
    }

    static String norm(String s) {
        if (s == null) return "";
        String t = s.toLowerCase(ES);
        // 1.000 o 10.000 son miles; 2,5 o 2.5 son decimales.
        t = t.replaceAll("(?<=\\d)[.,](?=\\d{3}(\\D|$))", "");
        t = t.replaceAll("(?<=\\d)[.,](?=\\d)", " punto ");
        t = t.replaceAll("(?<=\\d)\\s*%", " por ciento");
        t = t.replaceAll("(?<=\\d)\\s*[x×*]\\s*(?=\\d)", " por ");
        t = t.replaceAll("(?<=\\d)\\s*[/÷]\\s*(?=\\d)", " entre ");
        t = t.replaceAll("(?<=\\d)\\s*\\+\\s*(?=\\d)", " mas ");
        t = t.replaceAll("(?<=\\d)\\s*[-−]\\s*(?=\\d)", " menos ");
        t = t.replace('ñ', '\u0001');
        t = Normalizer.normalize(t, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        t = t.replace('\u0001', 'ñ');
        return t.replaceAll("[^a-z0-9ñ ]+", " ").replaceAll("\\s+", " ").trim();
    }

    /** Palabras con las que puede empezar una segunda orden después de una "y". */
    private static final Pattern STARTERS = Pattern.compile(
            "(dime|dame|abre|abreme|abrir|pon|ponme|ponle|reproduce|toca|sube|subele|baja|bajale"
                    + "|prende|enciende|apaga|despierta|que|como|cual|busca|buscame|pausa|para|salta"
                    + "|continua|reanuda|lanza|inicia|cuentame|cuanto|cuanta|cuantos|tira|avisame"
                    + "|despiertame|calcula|activa|desactiva)( .*)?");

    /** Parte "pon música y dime el clima" en dos órdenes, sin romper "pon tú y yo". */
    static List<String> split(String t) {
        List<String> out = new ArrayList<>();
        if (t.isEmpty()) return out;
        String[] pieces = t.split(" y ");
        StringBuilder cur = new StringBuilder(pieces[0]);
        for (int k = 1; k < pieces.length; k++) {
            if (STARTERS.matcher(pieces[k]).matches()) {
                out.add(cur.toString().trim());
                cur = new StringBuilder(pieces[k]);
            } else {
                cur.append(" y ").append(pieces[k]);
            }
        }
        out.add(cur.toString().trim());
        return out;
    }

    // ------------------------------------------------------------------- números

    private static final String[] UNITS = {
            "cero", "uno", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve",
            "diez", "once", "doce", "trece", "catorce", "quince", "dieciseis", "diecisiete",
            "dieciocho", "diecinueve", "veinte", "veintiuno", "veintidos", "veintitres",
            "veinticuatro", "veinticinco", "veintiseis", "veintisiete", "veintiocho", "veintinueve"};
    private static final String[] TENS = {
            "", "", "", "treinta", "cuarenta", "cincuenta", "sesenta", "setenta", "ochenta", "noventa"};

    private static int unit(String w) {
        if (w.equals("un") || w.equals("una") || w.equals("veintiun") || w.equals("veintiuna")) {
            return w.startsWith("veinti") ? 21 : 1;
        }
        for (int i = 0; i < UNITS.length; i++) if (UNITS[i].equals(w)) return i;
        return -1;
    }

    private static int tens(String w) {
        for (int i = 3; i < TENS.length; i++) if (TENS[i].equals(w)) return i * 10;
        if (w.equals("cien")) return 100;
        return -1;
    }

    /** Cambia "treinta y cinco" por "35", "una" por "1", etc. Solo hasta 100. */
    static String wordsToDigits(String t) {
        String[] w = t.split(" ");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < w.length; i++) {
            int value = -1;
            int t10 = tens(w[i]);
            if (t10 > 0) {
                value = t10;
                if (t10 < 100 && i + 2 < w.length && w[i + 1].equals("y")) {
                    int u = unit(w[i + 2]);
                    if (u >= 1 && u <= 9) {
                        value += u;
                        i += 2;
                    }
                }
            } else {
                value = unit(w[i]);
            }
            if (out.length() > 0) out.append(' ');
            out.append(value >= 0 ? String.valueOf(value) : w[i]);
        }
        return out.toString();
    }

    // ---------------------------------------------------------------- duraciones

    /** "5 minutos", "una hora y media", "media hora", "30 segundos". Devuelve segundos o -1. */
    static int parseDurationSeconds(String t) {
        String s = wordsToDigits(t);
        int total = 0;
        boolean found = false;
        Matcher m = Pattern.compile("(\\d+) (horas?|hrs?|minutos?|mins?|segundos?|segs?)\\b").matcher(s);
        while (m.find()) {
            int n = Integer.parseInt(m.group(1));
            String u = m.group(2);
            if (u.startsWith("h")) total += n * 3600;
            else if (u.startsWith("m")) total += n * 60;
            else total += n;
            found = true;
        }
        if (s.matches(".*\\d+ horas? y media\\b.*")) {
            total += 1800;
            found = true;
        } else if (s.matches(".*\\bhora y media\\b.*")) {
            total += 5400;
            found = true;
        } else if (s.matches(".*\\bmedia hora\\b.*")) {
            total += 1800;
            found = true;
        } else if (s.matches(".*\\bcuarto de hora\\b.*")) {
            total += 900;
            found = true;
        } else if (s.matches(".*\\b(1 |)hora\\b.*") && !found) {
            total += 3600;
            found = true;
        }
        if (s.matches(".*\\bminutos? y medio\\b.*")) total += 30;
        return found && total > 0 ? total : -1;
    }

    static String durationText(int seconds) {
        int h = seconds / 3600;
        int m = (seconds % 3600) / 60;
        int s = seconds % 60;
        List<String> parts = new ArrayList<>();
        if (h > 0) parts.add(h + (h == 1 ? " hora" : " horas"));
        if (m > 0) parts.add(m + (m == 1 ? " minuto" : " minutos"));
        if (s > 0) parts.add(s + (s == 1 ? " segundo" : " segundos"));
        if (parts.size() == 1) return parts.get(0);
        String last = parts.remove(parts.size() - 1);
        return String.join(", ", parts) + " y " + last;
    }

    // -------------------------------------------------------------------- horas

    /** "a las 7", "a las 7 30", "a las 6 y media de la tarde", "a la una". Devuelve {hora, minuto} o null. */
    static int[] parseClock(String t) {
        String s = wordsToDigits(t);
        Matcher m = Pattern.compile("\\b(?:a|para) (?:las|la) (\\d{1,2})(?: (\\d{1,2}))?\\b(.*)").matcher(s);
        if (!m.find()) {
            m = Pattern.compile("\\b(?:alarma|despiertame|despertador)\\D*?(\\d{1,2})(?: (\\d{1,2}))?\\b(.*)")
                    .matcher(s);
            if (!m.find()) return null;
        }
        int h = Integer.parseInt(m.group(1));
        int min = m.group(2) != null ? Integer.parseInt(m.group(2)) : 0;
        String rest = m.group(3) == null ? "" : " " + m.group(3).trim();
        if (m.group(2) == null) {
            Matcher r;
            if (rest.startsWith(" y media")) min = 30;
            else if (rest.startsWith(" y cuarto")) min = 15;
            else if (rest.startsWith(" menos cuarto")) {
                min = 45;
                h = h == 0 ? 23 : h - 1;
            } else if ((r = Pattern.compile("^ y (\\d{1,2})\\b").matcher(rest)).find()) {
                min = Integer.parseInt(r.group(1));
            }
        }
        boolean pm = rest.matches(".*\\b(de|en|por) la (tarde|noche)\\b.*") || rest.matches(".*\\bpm\\b.*");
        boolean am = rest.matches(".*\\b(de|en|por) la (mañana|madrugada)\\b.*") || rest.matches(".*\\bam\\b.*");
        boolean midnight = h == 12 && rest.matches(".*\\b(de|en|por) la noche\\b.*");
        if (pm && h < 12) h += 12;
        if ((am || midnight) && h == 12) h = 0;
        if (h > 23 || min > 59) return null;
        return new int[]{h, min};
    }

    /** "7:05 de la mañana", "12:30 del día", "9 de la noche". */
    static String clockText(int h24, int m) {
        int h = h24 % 12 == 0 ? 12 : h24 % 12;
        String part = h24 < 6 ? "de la madrugada" : h24 < 12 ? "de la mañana"
                : h24 < 13 ? "del día" : h24 < 20 ? "de la tarde" : "de la noche";
        return h + (m == 0 ? "" : ":" + (m < 10 ? "0" : "") + m) + " " + part;
    }

    static String timeNow() {
        Calendar c = Calendar.getInstance();
        int h24 = c.get(Calendar.HOUR_OF_DAY);
        int m = c.get(Calendar.MINUTE);
        int h = h24 % 12 == 0 ? 12 : h24 % 12;
        String hm = h + ":" + (m < 10 ? "0" : "") + m;
        String part = clockText(h24, 0).replaceFirst("^\\d+ ", "");
        return (h == 1 ? "Es la " : "Son las ") + hm + " " + part + ".";
    }

    // ------------------------------------------------------------------- cuentas

    private static final Pattern NUM = Pattern.compile("(\\d+(?: punto \\d+)?)");
    private static final Pattern OP = Pattern.compile(
            "(\\d+(?: punto \\d+)?) (mas|menos|por|x|multiplicado por|dividido por|dividido en|dividido entre"
                    + "|dividido|entre|elevado a|elevado al) (\\d+(?: punto \\d+)?)");
    private static final Pattern PERCENT = Pattern.compile(
            "(\\d+(?: punto \\d+)?) por ciento de (\\d+(?: punto \\d+)?)");
    private static final Pattern ROOT = Pattern.compile("raiz (?:cuadrada )?de (\\d+(?: punto \\d+)?)");

    private static double num(String s) {
        return Double.parseDouble(s.replace(" punto ", "."));
    }

    /** "cuánto es 25 por 4", "15 por ciento de 8000", "raíz cuadrada de 81". Devuelve la respuesta o null. */
    static String calc(String t) {
        String s = wordsToDigits(t);
        if (!NUM.matcher(s).find()) return null;
        Matcher m = PERCENT.matcher(s);
        if (m.find()) return "Da " + fmt(num(m.group(1)) * num(m.group(2)) / 100) + ".";
        m = ROOT.matcher(s);
        if (m.find()) return "Da " + fmt(Math.sqrt(num(m.group(1)))) + ".";
        m = OP.matcher(s);
        if (!m.find()) return null;
        double a = num(m.group(1));
        double b = num(m.group(3));
        String op = m.group(2);
        double r;
        if (op.equals("mas")) r = a + b;
        else if (op.equals("menos")) r = a - b;
        else if (op.equals("por") || op.equals("x") || op.startsWith("multiplicado")) r = a * b;
        else if (op.startsWith("elevado")) r = Math.pow(a, b);
        else {
            if (b == 0) return "No se puede dividir por cero.";
            r = a / b;
        }
        return "Da " + fmt(r) + ".";
    }

    /** Número para leer en voz alta: sin decimales si es entero, con coma si no. */
    static String fmt(double v) {
        if (Double.isInfinite(v) || Double.isNaN(v)) return "un número demasiado grande";
        if (Math.abs(v - Math.rint(v)) < 1e-9 && Math.abs(v) < 1e15) return String.valueOf((long) Math.rint(v));
        String s = String.format(Locale.US, "%.2f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
        return s.replace('.', ',');
    }

    // ------------------------------------------------------------------- chistes

    private static final String[] JOKES = {
            "¿Por qué el libro de matemáticas está triste? Porque tiene demasiados problemas.",
            "¿Qué hace una abeja en el gimnasio? ¡Zum-ba!",
            "¿Cuál es el café más peligroso del mundo? El ex-preso.",
            "¿Qué le dijo un techo a otro techo? Techo de menos.",
            "¿Qué le dice una iguana a su hermana gemela? Somos iguanitas.",
            "¿Qué le dijo el número uno al número diez? Para ser como yo tienes que ser sincero.",
            "¿Cuál es el colmo de un electricista? Que su señora se llame Luz y sus hijos le sigan la corriente.",
            "¿Qué le dijo una impresora a otra? ¿Esa hoja es tuya o es impresión mía?",
            "¿Por qué el esqueleto no fue a la fiesta? Porque no tenía cuerpo para ir.",
            "¿Qué le dijo el semáforo al auto? No me mires, que me estoy cambiando.",
            "¿Cuál es el animal más antiguo? La cebra, porque está en blanco y negro.",
            "¿Qué hace un pez en el computador? Nada.",
    };

    private static final Random RANDOM = new Random();
    private static int lastJoke = -1;

    static String joke() {
        int i;
        do {
            i = RANDOM.nextInt(JOKES.length);
        } while (i == lastJoke && JOKES.length > 1);
        lastJoke = i;
        return JOKES[i];
    }

    static String coin() {
        return RANDOM.nextBoolean() ? "Salió cara." : "Salió sello.";
    }

    static String dice() {
        return "Salió un " + (RANDOM.nextInt(6) + 1) + ".";
    }

    // ------------------------------------------------------------ datos curiosos

    private static final String[] FACTS = {
            "Los pulpos tienen tres corazones.",
            "El corazón de un camarón está en su cabeza.",
            "La miel bien guardada puede durar miles de años sin echarse a perder.",
            "En Venus un día dura más que un año: tarda más en girar sobre sí mismo que en dar la vuelta al Sol.",
            "Las nutrias de mar se toman de las manos para dormir y no separarse.",
            "El desierto de Atacama, aquí en Chile, es el desierto no polar más seco del mundo.",
            "Los flamencos son rosados por lo que comen.",
            "La Torre Eiffel crece unos 15 centímetros en verano, porque el calor dilata el metal.",
            "Un rayo es unas cinco veces más caliente que la superficie del Sol.",
            "Las vacas tienen mejores amigas y se estresan cuando las separan.",
    };
    private static int lastFact = -1;

    static String fact() {
        int i;
        do {
            i = RANDOM.nextInt(FACTS.length);
        } while (i == lastFact);
        lastFact = i;
        return FACTS[i];
    }

    // ------------------------------------------------------------ cuánto falta

    /** {mes (1-12), día, nombre} de fechas que se pueden preguntar. */
    private static final Object[][] DATES = {
            {"navidad", 12, 25, "Navidad"},
            {"nochebuena", 12, 24, "Nochebuena"},
            {"ano nuevo", 1, 1, "Año Nuevo"},
            {"fin de ano", 12, 31, "fin de año"},
            {"dieciocho", 9, 18, "el 18"},
            {"fiestas patrias", 9, 18, "Fiestas Patrias"},
            {"18 de septiembre", 9, 18, "el 18 de septiembre"},
            {"san valentin", 2, 14, "San Valentín"},
            {"halloween", 10, 31, "Halloween"},
    };

    /** "¿Cuánto falta para Navidad?" Null si no habla de una fecha conocida. */
    private static final String[] MONTHS = {"enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto",
            "septiembre", "octubre", "noviembre", "diciembre"};

    /** "el 25 de diciembre" -> {12, 25}; null si no dice una fecha así. */
    static int[] dayOfMonth(String t) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b(\\d{1,2}) de (enero|febrero|marzo|abril|mayo|junio|julio"
                + "|agosto|septiembre|setiembre|octubre|noviembre|diciembre)\\b").matcher(wordsToDigits(t));
        if (!m.find()) return null;
        int day = Integer.parseInt(m.group(1));
        String mon = m.group(2).equals("setiembre") ? "septiembre" : m.group(2);
        int month = java.util.Arrays.asList(MONTHS).indexOf(mon) + 1;
        if (day < 1 || day > 31 || month < 1) return null;
        return new int[]{month, day};
    }

    /** "¿Qué día cae el 25 de diciembre?" -> "El 25 de diciembre cae viernes." */
    static String weekdayOf(String t, Calendar today) {
        if (!t.matches(".*\\bque dia (cae|es|sera|va a ser|fue|cayo)\\b.*|.*\\ben que dia (cae|es|sera)\\b.*")) return null;
        int[] md = dayOfMonth(t);
        if (md == null) return null;
        Calendar c = (Calendar) today.clone();
        c.set(Calendar.HOUR_OF_DAY, 12);
        Calendar target = (Calendar) c.clone();
        target.set(Calendar.MONTH, md[0] - 1);
        target.set(Calendar.DAY_OF_MONTH, Math.min(md[1], target.getActualMaximum(Calendar.DAY_OF_MONTH)));
        boolean past = t.matches(".*\\b(fue|cayo)\\b.*");
        if (!past && target.get(Calendar.DAY_OF_YEAR) < c.get(Calendar.DAY_OF_YEAR)) target.add(Calendar.YEAR, 1);
        String wd = new java.text.SimpleDateFormat("EEEE", new java.util.Locale("es", "ES")).format(target.getTime());
        String date = "el " + md[1] + " de " + MONTHS[md[0] - 1];
        return Character.toUpperCase(date.charAt(0)) + date.substring(1) + (past ? " fue " : " cae ") + wd
                + (target.get(Calendar.YEAR) != c.get(Calendar.YEAR) ? " de " + target.get(Calendar.YEAR) : "") + ".";
    }

    static String countdown(String t, Calendar today) {
        if (!t.matches(".*\\b(cuanto falta|cuantos dias faltan|cuanto queda|cuantos dias quedan)\\b.*")) return null;
        t = t.replace('ñ', 'n');
        int[] md = dayOfMonth(t);
        java.util.List<Object[]> all = new java.util.ArrayList<>(java.util.Arrays.asList(DATES));
        if (md != null && !t.contains("18 de septiembre")) all.add(0, new Object[]{"", md[0], md[1], "el " + md[1] + " de " + MONTHS[md[0] - 1]});
        for (Object[] d : all) {
            if (!t.contains((String) d[0])) continue;
            Calendar now = (Calendar) today.clone();
            now.set(Calendar.HOUR_OF_DAY, 0);
            now.set(Calendar.MINUTE, 0);
            now.set(Calendar.SECOND, 0);
            now.set(Calendar.MILLISECOND, 0);
            Calendar target = (Calendar) now.clone();
            target.set(Calendar.MONTH, (Integer) d[1] - 1);
            target.set(Calendar.DAY_OF_MONTH, (Integer) d[2]);
            if (target.before(now)) target.add(Calendar.YEAR, 1);
            long days = Math.round((target.getTimeInMillis() - now.getTimeInMillis()) / 86400000.0);
            String name = (String) d[3];
            if (days == 0) return "¡Hoy es " + name + "!";
            if (days == 1) return "Falta un día para " + name + ". Es mañana.";
            return "Faltan " + days + " días para " + name + ".";
        }
        return null;
    }

    // ------------------------------------------------------------ recordatorios

    /** "recuérdame en 10 minutos sacar la ropa" -> "sacar la ropa" (o "" si no dijo qué). */
    static String reminderMessage(String t) {
        String s = wordsToDigits(t).replaceAll("^(oye )?(recuerdame|recordarme|avisame)( que| de)?\\b", " ");
        s = s.replaceAll("\\b(en|dentro de) (un|una|media|medio|\\d+)( y medio| y media)?"
                + " (segundos?|minutos?|horas?|min)( y media| y cuarto| y \\d+ minutos?)?\\b", " ");
        s = s.replaceAll("^\\s*(que|de|a)\\b", " ").replaceAll("\\s+", " ").trim();
        return s;
    }
}
