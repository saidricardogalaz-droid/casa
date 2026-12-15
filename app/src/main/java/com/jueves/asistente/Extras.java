package com.jueves.asistente;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Funciones útiles que no necesitan internet: convertir unidades, la hora en otros
 * países, elegir al azar, la lista de compras, entender pedidos de archivos, eventos
 * de calendario y el cronómetro. Todo recibe el texto ya normalizado (sin tildes).
 */
final class Extras {

    private static final Random random = new Random();

    private Extras() {
    }

    // ------------------------------------------------------------ unidades

    /** {palabras, nombre, tipo, factor a la unidad base}. La temperatura se trata aparte. */
    private static final String[][] UNITS = {
            {"milimetros?|mm", "milímetros", "len", "0.001"},
            {"centimetros?|cm", "centímetros", "len", "0.01"},
            {"metros?", "metros", "len", "1"},
            {"kilometros?|km", "kilómetros", "len", "1000"},
            {"pulgadas?", "pulgadas", "len", "0.0254"},
            {"pies|pie", "pies", "len", "0.3048"},
            {"yardas?", "yardas", "len", "0.9144"},
            {"millas?", "millas", "len", "1609.344"},
            {"gramos?|gr", "gramos", "mass", "0.001"},
            {"kilos?|kilogramos?|kg", "kilos", "mass", "1"},
            {"libras?", "libras", "mass", "0.45359237"},
            {"onzas?", "onzas", "mass", "0.028349523"},
            {"toneladas?", "toneladas", "mass", "1000"},
            {"mililitros?|ml", "mililitros", "vol", "0.001"},
            {"litros?", "litros", "vol", "1"},
            {"galones|galon", "galones", "vol", "3.785411784"},
            {"segundos?", "segundos", "time", "1"},
            {"minutos?", "minutos", "time", "60"},
            {"horas?", "horas", "time", "3600"},
            {"dias?", "días", "time", "86400"},
            {"semanas?", "semanas", "time", "604800"},
            {"grados celsius|celsius|grados centigrados|centigrados?", "grados Celsius", "temp", "c"},
            {"grados fahrenheit|grados farenheit|fahrenheit|farenheit", "grados Fahrenheit", "temp", "f"},
            {"kelvin", "kelvin", "temp", "k"},
    };

    private static final Pattern NUMBER = Pattern.compile("(\\d+)(?: punto (\\d+))?");

    /** "cuántos centímetros son 5 pulgadas", "10 km a millas", "30 grados a fahrenheit". */
    static String convert(String t) {
        String s = TextTools.wordsToDigits(t).replaceAll("\\bun dia\\b", "1 dia")
                .replaceAll("\\buna (hora|semana|libra|milla|pulgada|onza|tonelada)\\b", "1 $1")
                .replaceAll("\\bun (kilo|metro|litro|galon|pie|kilometro|minuto|segundo|gramo)\\b", "1 $1");
        boolean asks = t.matches(".*\\b(cuantos|cuantas|convierte|convertir|pasa|pasame|equivale|equivalen|transforma)\\b.*")
                || s.matches("^\\d+( punto \\d+)? [a-z ]+ (a|en) [a-z ]+$");
        if (!asks) return null;
        // Unidades nombradas, en el orden en que aparecen.
        List<int[]> found = new ArrayList<>();   // {índice de unidad, posición}
        for (int u = 0; u < UNITS.length; u++) {
            Matcher m = Pattern.compile("\\b(" + UNITS[u][0] + ")\\b").matcher(s);
            while (m.find()) {
                boolean overlap = false;
                for (int[] f : found) {
                    if (m.start() < f[2] && m.end() > f[1]) overlap = true;
                }
                if (!overlap) found.add(new int[]{u, m.start(), m.end()});
            }
        }
        // "grados" solo cuenta como Celsius si no se nombró otra temperatura.
        if (found.size() == 1 && UNITS[found.get(0)[0]][2].equals("temp")) {
            Matcher g = Pattern.compile("\\bgrados\\b").matcher(s);
            if (g.find() && Math.abs(g.start() - found.get(0)[1]) > 8) found.add(new int[]{21, g.start(), g.end()});
        }
        if (found.size() != 2) return null;
        found.sort((a, b) -> a[1] - b[1]);
        int[] a = found.get(0), b = found.get(1);
        if (a[0] == b[0] || !UNITS[a[0]][2].equals(UNITS[b[0]][2])) return null;
        // La unidad de origen es la que va justo después del número.
        Matcher n = NUMBER.matcher(s);
        double value = Double.NaN;
        int from = -1, to = -1;
        while (n.find()) {
            String tail = s.substring(n.end()).trim();
            for (int[] f : new int[][]{a, b}) {
                if (s.substring(n.end()).trim().startsWith(s.substring(f[1], f[2]))
                        || tail.startsWith("grados " + s.substring(f[1], f[2]))) {
                    value = Double.parseDouble(n.group(1) + (n.group(2) != null ? "." + n.group(2) : ""));
                    from = f[0];
                    to = f == a ? b[0] : a[0];
                }
            }
            if (from >= 0) break;
        }
        if (from < 0) return null;
        double result;
        if (UNITS[from][2].equals("temp")) {
            double c = UNITS[from][3].equals("c") ? value
                    : UNITS[from][3].equals("f") ? (value - 32) * 5 / 9 : value - 273.15;
            result = UNITS[to][3].equals("c") ? c : UNITS[to][3].equals("f") ? c * 9 / 5 + 32 : c + 273.15;
        } else {
            result = value * Double.parseDouble(UNITS[from][3]) / Double.parseDouble(UNITS[to][3]);
        }
        return num(value) + " " + unitName(from, value) + " son " + num(result) + " " + unitName(to, result) + ".";
    }

    private static String unitName(int u, double v) {
        String name = UNITS[u][1];
        if (Math.abs(v - 1) < 1e-9) {
            switch (name) {
                case "pies": return "pie";
                case "días": return "día";
                case "galones": return "galón";
                case "kelvin": return "kelvin";
                default:
                    if (name.startsWith("grados")) return name.replace("grados", "grado");
                    return name.endsWith("s") ? name.substring(0, name.length() - 1) : name;
            }
        }
        return name;
    }

    /** 1609.344 -> "1.609,34"; 3.0 -> "3"; 0.0254 -> "0,025". */
    static String num(double v) {
        DecimalFormatSymbols sym = new DecimalFormatSymbols(new Locale("es", "CL"));
        sym.setDecimalSeparator(',');
        sym.setGroupingSeparator('.');
        double abs = Math.abs(v);
        String pattern = abs >= 100 ? "#,##0.#" : abs >= 1 ? "#,##0.##" : abs == 0 ? "0" : "0.###";
        DecimalFormat f = new DecimalFormat(pattern, sym);
        String out = f.format(v);
        return out.equals("0") && v != 0 ? new DecimalFormat("0.######", sym).format(v) : out;
    }

    // ------------------------------------------------------------ hora en otros lugares

    private static final String[][] ZONES = {
            {"tokio|japon", "Tokio", "Asia/Tokyo"},
            {"seul|corea", "Seúl", "Asia/Seoul"},
            {"pekin|beijing|china|shanghai", "China", "Asia/Shanghai"},
            {"india|nueva delhi", "India", "Asia/Kolkata"},
            {"dubai", "Dubái", "Asia/Dubai"},
            {"moscu|rusia", "Moscú", "Europe/Moscow"},
            {"madrid|españa|barcelona", "España", "Europe/Madrid"},
            {"paris|francia", "París", "Europe/Paris"},
            {"londres|inglaterra|reino unido", "Londres", "Europe/London"},
            {"berlin|alemania", "Berlín", "Europe/Berlin"},
            {"roma|italia", "Roma", "Europe/Rome"},
            {"nueva york|new york|miami|estados unidos", "Nueva York", "America/New_York"},
            {"los angeles|california|hollywood", "Los Ángeles", "America/Los_Angeles"},
            {"mexico|ciudad de mexico", "México", "America/Mexico_City"},
            {"bogota|colombia", "Colombia", "America/Bogota"},
            {"lima|peru", "Perú", "America/Lima"},
            {"caracas|venezuela", "Venezuela", "America/Caracas"},
            {"buenos aires|argentina", "Argentina", "America/Argentina/Buenos_Aires"},
            {"sao paulo|brasil|rio de janeiro", "Brasil", "America/Sao_Paulo"},
            {"isla de pascua|rapa nui", "Isla de Pascua", "Pacific/Easter"},
            {"punta arenas|magallanes", "Punta Arenas", "America/Punta_Arenas"},
            {"sidney|sydney|australia", "Sídney", "Australia/Sydney"},
    };

    /** "qué hora es en Tokio" -> "En Tokio son las 9:15 de la mañana del domingo." */
    static String worldTime(String t, Date now) {
        if (!t.matches(".*\\b(que hora|la hora|hora es|horario)\\b.*\\ben\\b.*")) return null;
        for (String[] z : ZONES) {
            if (t.matches(".*\\ben (" + z[0] + ")\\b.*")) {
                Calendar c = Calendar.getInstance(TimeZone.getTimeZone(z[2]));
                c.setTime(now);
                Calendar here = Calendar.getInstance();
                here.setTime(now);
                String clock = TextTools.clockText(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
                String day = "";
                if (c.get(Calendar.DAY_OF_YEAR) != here.get(Calendar.DAY_OF_YEAR)) {
                    SimpleDateFormat f = new SimpleDateFormat("EEEE", TextTools.ES);
                    f.setTimeZone(c.getTimeZone());
                    day = " del " + f.format(now);
                }
                boolean one = c.get(Calendar.HOUR_OF_DAY) % 12 == 1;
                return "En " + z[1] + (one ? " es la " : " son las ") + clock + day + ".";
            }
        }
        return null;
    }

    // ------------------------------------------------------------ al azar

    /** "elige entre pizza, sushi o completos", "número al azar del 1 al 100". */
    static String random(String t) {
        Matcher m = Pattern.compile("\\b(?:numero|uno) (?:al azar |aleatorio )?(?:entre el |entre |del |de )(\\d+) (?:y|al|a) (?:el )?(\\d+)\\b")
                .matcher(TextTools.wordsToDigits(t));
        if (m.find() && (t.matches(".*\\b(azar|aleatorio|random|elige|dime|dame|piensa|escoge|tira)\\b.*")
                || t.matches("^(un )?numero (del|de|entre) .*"))) {
            long a = Long.parseLong(m.group(1)), b = Long.parseLong(m.group(2));
            if (a > b) {
                long x = a;
                a = b;
                b = x;
            }
            if (b - a > 1_000_000_000L) return null;
            return "Te salió el " + (a + (long) (random.nextDouble() * (b - a + 1))) + ".";
        }
        m = Pattern.compile("^(?:elige|escoge|elijeme|escogeme|decide|decideme|ayudame a elegir|que prefieres)"
                + "(?: entre| por mi entre| por mi)? (.+)$").matcher(t);
        if (!m.find()) return null;
        String[] options = m.group(1).replaceAll("^(el|la|los|las) ", "").split("\\s*(?:,| o | y | u )\\s*");
        List<String> clean = new ArrayList<>();
        for (String o : options) if (!o.trim().isEmpty()) clean.add(o.trim());
        if (clean.size() < 2) return null;
        String pick = clean.get(random.nextInt(clean.size()));
        String[] lead = {"Elijo ", "Me quedo con ", "Sin dudarlo: ", "Esta vez gana "};
        return lead[random.nextInt(lead.length)] + pick + ".";
    }

    // ------------------------------------------------------------ lista de compras

    private static final Pattern SHOP_ADD = Pattern.compile(
            "^(?:agrega|agregame|anade|pon|ponme|suma|anota|apunta|mete|incluye) (.+?) (?:a|en) la lista"
                    + "(?: de (?:compras|las compras|supermercado|super|la feria))?$");
    private static final Pattern SHOP_LIST = Pattern.compile(
            "^(?:para )?(?:la |mi )?lista de (?:compras|las compras|supermercado|super)[:,]? (?:agrega |pon |anota )?(.+?(?:,| y ).+)$");
    private static final Pattern SHOP_REMOVE = Pattern.compile(
            "^(?:quita|saca|borra|elimina|tacha) (?!la lista)(.+?) de la lista(?: de (?:compras|las compras|supermercado|super))?$");

    /** Productos a agregar, o null. "leche, pan y huevos" -> [leche, pan, huevos]. */
    static List<String> shoppingAdd(String t) {
        Matcher m = SHOP_ADD.matcher(t);
        // «lista de compras: leche, pan y huevos» (el reconocedor a veces deja la coma o los dos puntos)
        if (!m.matches()) m = SHOP_LIST.matcher(t);
        if (!m.matches()) return null;
        return items(m.group(1));
    }

    static List<String> shoppingRemove(String t) {
        Matcher m = SHOP_REMOVE.matcher(t);
        if (!m.matches()) return null;
        return items(m.group(1));
    }

    static boolean shoppingRead(String t) {
        return t.matches(".*\\b(lee|leeme|dime|que hay en|que tiene|muestrame|cual es) (la|mi) lista( de (compras|las compras|supermercado|super))?\\b.*")
                || t.matches("(la |mi )?lista de (compras|las compras|supermercado)")
                || t.matches("^(que|cuales cosas|que cosas) (tengo|hay|me falta|falta|anote) (en|de) (la|mi) lista( de (compras|las compras|supermercado|super))?$")
                || t.matches("^(que|que cosas) (tengo|me falta|falta|hay) (que |por )?comprar$");
    }

    static boolean shoppingClear(String t) {
        return t.matches(".*\\b(borra|vacia|limpia|elimina) (la|mi|toda la) lista( de (compras|las compras|supermercado|super))?$");
    }

    /** Cosas que se dicen solas: «leche pan y huevos» dicho sin comas son tres cosas, no dos. */
    private static final java.util.Set<String> SINGLE = new java.util.HashSet<>(java.util.Arrays.asList(
            ("leche pan huevos huevo arroz azucar sal aceite fideos tallarines queso jamon mantequilla yogur yogurt cafe te "
            + "harina agua bebida jugo cerveza vino tomates tomate papas papa cebolla cebollas ajo zanahorias lechuga palta paltas "
            + "platanos manzanas naranjas limones limon pollo carne pescado atun cereal galletas chocolate detergente cloro "
            + "jabon shampoo confort servilletas pañales mayonesa ketchup mostaza avena manjar mermelada salchichas vienesas "
            + "pasta porotos lentejas garbanzos choclo pepinos pimenton frutillas uvas sandia melon").split(" ")));

    private static List<String> items(String s) {
        List<String> out = new ArrayList<>();
        for (String p : s.split("\\s*(?:,| y | e )\\s*")) {
            String i = p.trim().replaceAll("^(un|una|unos|unas|el|la|los|las) ", "");
            if (i.isEmpty()) continue;
            String[] w = i.split(" ");
            boolean all = w.length > 1 && w.length <= 6;
            for (String x : w) if (!SINGLE.contains(x)) all = false;
            if (all) out.addAll(java.util.Arrays.asList(w));
            else out.add(i);
        }
        return out;
    }

    /** "leche", "pan" y "huevos" -> "leche, pan y huevos". */
    static String join(List<String> list) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) b.append(i == list.size() - 1 ? " y " : ", ");
            b.append(list.get(i));
        }
        return b.toString();
    }

    // ------------------------------------------------------------ crear archivos

    static final String NOTES = "@notas", LAST = "@ultimo", SHOPPING = "@compras";

    private static final String CREATE_VERBS =
            "haz|hazme|haga|crea|creame|genera|generame|escribe|escribeme|arma|armame|prepara|preparame"
                    + "|redacta|redactame|pasa|pasame|guarda|guardame|exporta|convierte|transforma";

    /**
     * {tipo, tema} para "hazme un pdf sobre los volcanes", "un word de la segunda guerra",
     * "pasa mis notas a pdf", "guarda eso en word", "dibuja un gato astronauta".
     * tipo: "pdf", "docx" o "image". tema puede ser NOTES, LAST o SHOPPING.
     */
    static String[] createRequest(String t) {
        // «Un fondo de pantalla de la luna», «una planilla de notas»: pedido sin verbo, como si dijera «hazme».
        if (t.matches("^(un|una) (fondo de pantalla|wallpaper|logo|dibujo|ilustracion|poster|meme|avatar|grafico|grafica"
                + "|planilla|excel|hoja de calculo|power ?point|presentacion|pdf|word|documento de word) (de|del|sobre|con|para) .+")) {
            return createRequest("hazme " + t);
        }
        String[] more = createMore(t);
        if (more != null) return more;
        Matcher img = Pattern.compile("^(?:hazme|haz|crea|creame|genera|generame|dibuja|dibujame|pinta|pintame"
                + "|disena|disename|imagina|ilustra|quiero)(?: una| un)?"
                + "(?: (imagen|imagenes|foto|fotografia|dibujo|ilustracion|fondo de pantalla|wallpaper|logo|retrato"
                + "|meme|avatar|poster|portada))?(?: (?:de|del|con|sobre|que sea|que muestre|donde salga))? (.+)$")
                .matcher(t);
        if (img.matches()) {
            boolean drawVerb = t.matches("^(dibuja|dibujame|pinta|pintame|ilustra|imagina)\\b.*");
            boolean noun = img.group(1) != null;
            if ((drawVerb || noun) && !t.matches(".*\\b(pdf|word|documento|docx)\\b.*")) {
                String subject = img.group(2).trim();
                if (noun && !img.group(1).matches("imagen|imagenes|foto|fotografia|dibujo|ilustracion")) {
                    subject = img.group(1) + " de " + subject;
                }
                return subject.isEmpty() ? null : new String[]{"image", subject};
            }
        }
        if (!t.matches(".*\\b(pdf|word|docx|documento)\\b.*")) return null;
        if (!t.matches("^(" + CREATE_VERBS + ")\\b.*")) return null;
        String type = t.matches(".*\\bpdf\\b.*") ? "pdf" : "docx";
        if (t.matches(".*\\b(mis notas|las notas)\\b(?! (de|del|en|que saque|que me saque|que tengo en)\\b).*")) return new String[]{type, NOTES};
        if (t.matches(".*\\blista de (compras|las compras|supermercado)\\b.*")) return new String[]{type, SHOPPING};
        if (t.matches("^(" + CREATE_VERBS + ") (eso|esto|lo ultimo|lo que dijiste|la respuesta|tu respuesta"
                + "|la ultima respuesta|lo anterior)\\b.*")) {
            return new String[]{type, LAST};
        }
        String s = t.replaceFirst("^(" + CREATE_VERBS + ") ", "")
                .replaceAll("\\b(en|a|como|tipo) (un |una )?(documento |archivo )?(de )?(formato )?(pdf|word|docx)\\b", " ")
                .replaceAll("\\s+", " ").trim();
        String prev;
        do {
            prev = s;
            s = s.replaceFirst("^(un|una|el|la|me|mi|documento|archivo|doc|de|en|pdf|word|docx|tipo|formato) ", "");
        } while (!s.equals(prev));
        s = s.replaceFirst("^(sobre|acerca de|acerca del|del tema|de|del|con|que hable de|que explique|para) ", "")
                .replaceAll("\\b(en|de) (pdf|word)$", "").trim();
        if (s.isEmpty() || s.matches("(pdf|word|docx|documento)")) return new String[]{type, ""};
        return new String[]{type, s};
    }

    /** PowerPoint, gráfico o video: {"pptx"|"chart"|"video", tema}. */
    static String[] createMore(String t) {
        String verbs = "(?:" + CREATE_VERBS + "|quiero|necesito|dibuja|dibujame)";
        if (!t.matches("^" + verbs + "\\b.*")) return null;
        if (t.matches("^(quiero|necesito) (ver|ir|saber|que|escuchar|abrir|mirar|aprender|hacer)\\b.*")) return null;
        String type = null;
        if (t.matches(".*\\bcanva\\b.*")) type = "canva";
        else if (t.matches(".*\\b(excel|planilla|planillas|hoja de calculo|hojas de calculo|xlsx|spreadsheet)\\b.*")) type = "xlsx";
        else if (t.matches(".*\\bcsv\\b.*")) type = "csv";
        else if (t.matches(".*\\b(txt|archivo de texto|archivo txt|bloc de notas)\\b.*")) type = "txt";
        else if (t.matches(".*\\b(power ?points?|presentacion|presentaciones|diapositivas|diapos|pptx?)\\b.*")) type = "pptx";
        else if (t.matches(".*\\b(grafico|graficos|grafica|graficas|chart)\\b.*")) type = "chart";
        else if (t.matches("^(?:haz|hazme|crea|creame|genera|generame|quiero|necesito)\\b.*\\b(video|videos|clip|animacion)\\b.*")
                && !t.matches(".*\\b(graba|grabame|camara|youtube|tiktok)\\b.*")) type = "video";
        if (type == null) return null;
        if (type.matches("xlsx|csv|txt")) {
            if (t.matches(".*\\b(mis notas|las notas)\\b(?! (de|del|en|que saque|que me saque|que tengo en)\\b).*")) return new String[]{type, NOTES};
            if (t.matches(".*\\blista de (compras|las compras|supermercado)\\b.*")) return new String[]{type, SHOPPING};
            if (t.matches("^" + verbs + " (eso|esto|lo ultimo|lo que dijiste|la respuesta|tu respuesta"
                    + "|la ultima respuesta|lo anterior)\\b.*")) return new String[]{type, LAST};
        }
        String s = t.replaceFirst("^" + verbs + " ", "")
                .replaceAll("\\b(en|a|como|para) (un |una |el |la )?(archivo |documento )?(de )?(excel|canva|csv|txt|planilla|hoja de calculo)$", "")
                .replaceAll("\\s+", " ").trim();
        String prev;
        do {
            prev = s;
            s = s.replaceFirst("^(un|una|unos|unas|el|la|me|mi|de|en|tipo|formato|corto|corta|buen|buena|lindo|linda"
                    + "|power ?points?|presentacion|presentaciones|diapositivas|diapos|pptx?|grafico|graficos|grafica"
                    + "|graficas|chart|video|videos|clip|animacion|de barras|de lineas|de torta|circular|con"
                    + "|excel|planilla|planillas|hoja de calculo|hojas de calculo|xlsx|spreadsheet|csv|txt|archivo de texto|archivo txt|archivo|texto"
                    + "|bloc de notas|canva|en canva|diseno|disenos) ", "");
        } while (!s.equals(prev));
        s = s.replaceFirst("^(sobre|acerca de|acerca del|del tema|de|del|con|que muestre|que explique|para|que hable de) ", "")
                .replaceFirst("^(el|la|los|las) (?=\\S+ (de|del)\\b)", "")
                .replaceAll("\\s+", " ").trim();
        if (s.matches("(power ?points?|presentacion|diapositivas|pptx?|grafico|grafica|video|clip|animacion|excel|planilla"
                + "|hoja de calculo|csv|txt|archivo de texto|canva|diseno)")) s = "";
        return new String[]{type, s};
    }

    // ------------------------------------------------------------ instalar, desinstalar, borrar

    /** "instala spotify", "descárgame la app de duolingo". Devuelve el nombre de la app. */
    static String installRequest(String t) {
        Matcher m = Pattern.compile("^(?:instala|instalame|instalar|descarga|descargame)"
                + "(?: la app| la aplicacion| el juego)?(?: de)? (.+?)(?: de la play store| desde la play store"
                + "| de play store| en el telefono| en mi telefono)?$").matcher(t);
        if (!m.matches()) return null;
        String name = m.group(1).trim();
        // «instala una app de recetas», «descarga un juego de fútbol»: se busca en la Play Store.
        Matcher any = Pattern.compile("^(?:una app|una aplicacion)(?: de| para| que)? (.{2,})$").matcher(name);
        if (any.matches()) return any.group(1).trim();
        any = Pattern.compile("^un juego(?: de| para)? (.{2,})$").matcher(name);
        if (any.matches()) return "juego de " + any.group(1).trim();
        // "descarga el pdf" o "descarga la imagen" no es instalar una app.
        if (name.matches("(el|la|los|las|un|una|eso|esto) .*|.*\\b(pdf|word|imagen|foto|archivo|cancion|video"
                + "|musica|documento)\\b.*")) {
            return null;
        }
        return name.isEmpty() ? null : name;
    }

    /** Apps conocidas: nombre como se dice -> paquete en la Play Store (para ir directo a su página). */
    private static final String[][] KNOWN = {
            {"whatsapp", "com.whatsapp"}, {"whatsapp business", "com.whatsapp.w4b"}, {"instagram", "com.instagram.android"},
            {"facebook", "com.facebook.katana"}, {"messenger", "com.facebook.orca"}, {"tiktok", "com.zhiliaoapp.musically"},
            {"spotify", "com.spotify.music"}, {"youtube", "com.google.android.youtube"}, {"youtube music", "com.google.android.apps.youtube.music"},
            {"netflix", "com.netflix.mediaclient"}, {"disney", "com.disney.disneyplus"}, {"disney plus", "com.disney.disneyplus"},
            {"prime video", "com.amazon.avod.thirdpartyclient"}, {"max", "com.wbd.stream"}, {"twitch", "tv.twitch.android.app"},
            {"telegram", "org.telegram.messenger"}, {"discord", "com.discord"}, {"snapchat", "com.snapchat.android"},
            {"x", "com.twitter.android"}, {"twitter", "com.twitter.android"}, {"threads", "com.instagram.barcelona"},
            {"pinterest", "com.pinterest"}, {"reddit", "com.reddit.frontpage"}, {"linkedin", "com.linkedin.android"},
            {"gmail", "com.google.android.gm"}, {"google maps", "com.google.android.apps.maps"}, {"maps", "com.google.android.apps.maps"},
            {"waze", "com.waze"}, {"uber", "com.ubercab"}, {"uber eats", "com.ubercab.eats"}, {"didi", "com.sdu.didi.psnger"},
            {"cabify", "com.cabify.rider"}, {"rappi", "com.grability.rappi"}, {"pedidos ya", "com.pedidosya"},
            {"pedidosya", "com.pedidosya"}, {"mercado libre", "com.mercadolibre"}, {"mercadolibre", "com.mercadolibre"},
            {"mercado pago", "com.mercadopago.wallet"}, {"duolingo", "com.duolingo"}, {"canva", "com.canva.editor"},
            {"capcut", "com.lemon.lvoverseas"}, {"google drive", "com.google.android.apps.docs"}, {"drive", "com.google.android.apps.docs"},
            {"google fotos", "com.google.android.apps.photos"}, {"fotos", "com.google.android.apps.photos"},
            {"chrome", "com.android.chrome"}, {"zoom", "us.zoom.videomeetings"}, {"teams", "com.microsoft.teams"},
            {"word", "com.microsoft.office.word"}, {"excel", "com.microsoft.office.excel"}, {"powerpoint", "com.microsoft.office.powerpoint"},
            {"outlook", "com.microsoft.office.outlook"}, {"google docs", "com.google.android.apps.docs.editors.docs"},
            {"documentos de google", "com.google.android.apps.docs.editors.docs"},
            {"hojas de calculo de google", "com.google.android.apps.docs.editors.sheets"},
            {"google sheets", "com.google.android.apps.docs.editors.sheets"}, {"brawl stars", "com.supercell.brawlstars"},
            {"clash royale", "com.supercell.clashroyale"}, {"clash of clans", "com.supercell.clashofclans"},
            {"minecraft", "com.mojang.minecraftpe"}, {"roblox", "com.roblox.client"}, {"free fire", "com.dts.freefireth"},
            {"among us", "com.innersloth.spacemafia"}, {"subway surfers", "com.kiloo.subwaysurf"},
            {"candy crush", "com.king.candycrushsaga"}, {"fortnite", "com.epicgames.fortnite"}, {"pokemon go", "com.nianticlabs.pokemongo"},
            {"chatgpt", "com.openai.chatgpt"}, {"gemini", "com.google.android.apps.bard"}, {"shazam", "com.shazam.android"},
            {"tuya", "com.tuya.smart"}, {"smart life", "com.tuya.smartlife"}, {"google home", "com.google.android.apps.chromecast.app"},
            {"amazon", "com.amazon.mShop.android.shopping"}, {"aliexpress", "com.alibaba.aliexpresshd"}, {"temu", "com.einnovation.temu"},
            {"shein", "com.zzkko"}, {"steam", "com.valvesoftware.android.steam.community"}, {"vlc", "org.videolan.vlc"},
            {"google lens", "com.google.ar.lens"}, {"google traductor", "com.google.android.apps.translate"},
            {"traductor de google", "com.google.android.apps.translate"}, {"strava", "com.strava"},
    };

    /** Paquete de una app conocida por su nombre, o null. */
    static String knownPackage(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
        String sq = n.replace(" ", "");
        for (String[] k : KNOWN) {
            if (k[0].equals(n) || k[0].replace(" ", "").equals(sq)) return k[1];
        }
        return null;
    }

    /** "desinstala tiktok", "borra la app de facebook". */
    static String uninstallRequest(String t) {
        Matcher m = Pattern.compile("^(?:desinstala|desinstalame|desinstalar|quita|elimina|borra|saca)"
                + "(?: la app| la aplicacion| el juego)(?: de)? (.+)$").matcher(t);
        if (m.matches()) return m.group(1).trim();
        m = Pattern.compile("^(?:desinstala|desinstalame|desinstalar) (?:a )?(.+)$").matcher(t);
        return m.matches() ? m.group(1).trim() : null;
    }

    /**
     * Qué archivo borrar: "photo", "screenshot", o algo creado por Jueves:
     * "image", "pdf", "docx", "last" (lo último, de cualquier tipo). Null si no es eso.
     */
    static String deleteRequest(String t) {
        if (!t.matches("^(borra|borrame|elimina|eliminame|bota|botame|quita|suprime)\\b.*")) return null;
        if (t.matches(".*\\b(ultima|ultimo) (foto|fotografia)\\b.*") || t.matches(".*\\bla foto que (saque|tome)\\b.*")) {
            return "photo";
        }
        if (t.matches(".*\\b(captura|pantallazo|screenshot|captura de pantalla)\\b.*")) return "screenshot";
        if (t.matches(".*\\b(imagen|dibujo)\\b.*")) return "image";
        if (t.matches(".*\\bpdf\\b.*")) return "pdf";
        if (t.matches(".*\\b(word|documento)\\b.*")) return "docx";
        if (t.matches(".*\\blo (ultimo|que) (que )?(hiciste|creaste)\\b.*")) return "last";
        return null;
    }

    // ------------------------------------------------------------ calendario

    /**
     * {título, año, mes, día, hora, minuto} para "agenda dentista el viernes a las 10",
     * "recuérdame en el calendario reunión mañana a las 5 de la tarde". Null si no es un evento.
     */
    static Object[] calendarEvent(String t, Calendar now) {
        Matcher m = Pattern.compile("^(?:agenda|agendame|agendar|anota en el calendario|pon en el calendario"
                + "|crea un evento|crea una cita|agrega al calendario|agrega en el calendario)"
                + "(?: el evento| un evento| una cita| una reunion)? (.+)$").matcher(t);
        if (!m.matches()) return null;
        String rest = m.group(1);
        Calendar day = (Calendar) now.clone();
        boolean dayGiven = false;
        String[] dias = {"domingo", "lunes", "martes", "miercoles", "jueves", "viernes", "sabado"};
        if (rest.matches(".*\\bpasado mañana\\b.*")) {
            day.add(Calendar.DAY_OF_MONTH, 2);
            rest = rest.replaceFirst("\\bpasado mañana\\b", " ");
            dayGiven = true;
        } else if (rest.replaceAll("\\b(de|en|por) la mañana\\b", " ").matches(".*\\bmañana\\b.*")) {
            // «mañana en la mañana»: el primer «mañana» es el día
            day.add(Calendar.DAY_OF_MONTH, 1);
            rest = rest.replaceFirst("(?<!\\b(?:de|en|por) la )\\bmañana\\b", " ");
            dayGiven = true;
        } else if (rest.matches(".*\\bhoy\\b.*")) {
            rest = rest.replaceFirst("\\bhoy\\b", " ");
            dayGiven = true;
        } else {
            for (int d = 0; d < 7; d++) {
                Matcher w = Pattern.compile("\\b(?:el |este |el proximo |proximo )?" + dias[d] + "\\b").matcher(rest);
                if (w.find()) {
                    int diff = (d + 1 - day.get(Calendar.DAY_OF_WEEK) + 7) % 7;
                    if (diff == 0) diff = 7;
                    day.add(Calendar.DAY_OF_MONTH, diff);
                    rest = rest.substring(0, w.start()) + " " + rest.substring(w.end());
                    dayGiven = true;
                    break;
                }
            }
            Matcher dm = Pattern.compile("\\bel (\\d{1,2})(?: de (enero|febrero|marzo|abril|mayo|junio|julio|agosto"
                    + "|septiembre|setiembre|octubre|noviembre|diciembre))?\\b").matcher(TextTools.wordsToDigits(rest));
            if (!dayGiven && dm.find()) {
                int dd = Integer.parseInt(dm.group(1));
                if (dd >= 1 && dd <= 31) {
                    if (dm.group(2) != null) {
                        String[] meses = {"enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto",
                                "septiembre", "octubre", "noviembre", "diciembre"};
                        String mes = dm.group(2).equals("setiembre") ? "septiembre" : dm.group(2);
                        for (int k = 0; k < 12; k++) if (meses[k].equals(mes)) day.set(Calendar.MONTH, k);
                    }
                    day.set(Calendar.DAY_OF_MONTH, dd);
                    if (day.before(now) && dm.group(2) == null) day.add(Calendar.MONTH, 1);
                    else if (day.before(now)) day.add(Calendar.YEAR, 1);
                    rest = TextTools.wordsToDigits(rest).replaceFirst("\\bel \\d{1,2}( de [a-z]+)?\\b", " ");
                    dayGiven = true;
                }
            }
        }
        int[] hm = TextTools.parseClock(rest);
        if (hm != null) {
            boolean partGiven = rest.matches(".*\\b(de|en|por) la (mañana|tarde|noche|madrugada)\\b.*")
                    || rest.matches(".*\\b(am|pm)\\b.*");
            // "a las 5" para una cita casi siempre es en la tarde.
            if (!partGiven && hm[0] >= 1 && hm[0] <= 7) hm[0] += 12;
            rest = TextTools.wordsToDigits(rest).replaceFirst("\\b(a|para) (las|la) \\d{1,2}( \\d{1,2})?"
                    + "( y media| y cuarto| menos cuarto| y \\d{1,2})?( (de|en|por) la (mañana|tarde|noche|madrugada)| am| pm)?", " ");
        }
        if (!dayGiven && hm == null) return null;
        String title = rest.replaceAll("\\s+", " ").trim().replaceFirst("^(para|que|de) ", "");
        if (title.isEmpty()) title = "Evento";
        return new Object[]{Creator.capital(title), day.get(Calendar.YEAR), day.get(Calendar.MONTH),
                day.get(Calendar.DAY_OF_MONTH), hm == null ? -1 : hm[0], hm == null ? 0 : hm[1]};
    }

    // ------------------------------------------------------------ cronómetro

    private static long watchStart;

    static String stopwatch(String t, long nowMs) {
        if (!t.matches(".*\\bcronometro\\b.*")) return null;
        if (t.matches(".*\\b(inicia|empieza|comienza|parte|activa|pon|prende|arranca)\\b.*")) {
            watchStart = nowMs;
            return "Cronómetro andando.";
        }
        if (watchStart == 0) {
            if (t.matches("^(el |un |pon el |ponme el |ponme un )?cronometro( por favor)?$")) {
                watchStart = nowMs;
                return "Cronómetro andando. Dime «para el cronómetro» cuando quieras.";
            }
            return "El cronómetro no está andando. Di: inicia el cronómetro.";
        }
        long secs = (nowMs - watchStart) / 1000;
        String time = TextTools.durationText((int) Math.max(1, secs));
        if (t.matches(".*\\b(para|deten|detén|termina|apaga|stop|frena)\\b.*")) {
            watchStart = 0;
            return "Cronómetro detenido en " + time + ".";
        }
        return "Lleva " + time + ".";
    }

    // ------------------------------------------------------------ llamar, ir, ajustes

    /** Nombre o número a llamar: "llama a mamá" -> "mama". */
    static String callTarget(String t) {
        Matcher m = Pattern.compile("^(?:llama|llamame|llamale|marca|marcale|haz una llamada|telefonea)"
                + "(?: a| al)? (.+)$").matcher(t);
        if (!m.matches()) return null;
        return m.group(1).replaceAll("^(mi|la|el) ", "").trim();
    }

    /** {destino, "nav" o "map"} para "llévame a la Plaza de Armas", "dónde queda el Costanera". */
    static String[] place(String t) {
        Matcher m = Pattern.compile("^(?:llevame|llevame a|como llego|como llegar|navega|navegar|ruta|guiame)"
                + "(?: a| al| hasta| hacia| para)? (.+)$").matcher(t);
        if (m.matches()) return new String[]{m.group(1).replaceFirst("^(a|al) ", ""), "nav"};
        m = Pattern.compile("^(?:donde queda|donde esta|muestrame en el mapa|busca en el mapa|mapa de|ubicacion de)"
                + "(?: el| la| los| las)? (.+)$").matcher(t);
        if (m.matches() && !m.group(1).matches("(mi|mis|el|la) .*(telefono|celular|cargador|llaves)")) {
            return new String[]{m.group(1), "map"};
        }
        return null;
    }

    /** Qué pantalla de ajustes abrir: "wifi", "bluetooth", "datos", "avion", "brillo", "sonido". */
    static String settingsPanel(String t) {
        if (t.matches("^(el )?(modo )?no molestar$|^(el )?modo (silencio|avion)$")) return t.contains("avion") ? "avion" : "sonido";
        if (!t.matches(".*\\b(prende|enciende|apaga|activa|desactiva|abre|conecta|desconecta|pon|quita|sube|baja|cambia)\\b.*")) {
            return null;
        }
        if (t.matches(".*\\b(wifi|wi fi|wi-fi|internet inalambrico)\\b.*")) return "wifi";
        if (t.matches(".*\\bbluetooth\\b.*")) return "bluetooth";
        if (t.matches(".*\\b(datos moviles|los datos|datos)\\b.*")) return "datos";
        if (t.matches(".*\\bmodo avion\\b.*")) return "avion";
        if (t.matches(".*\\bbrillo\\b.*")) return "brillo";
        if (t.matches(".*\\b(no molestar|modo silencio)\\b.*")) return "sonido";
        return null;
    }

    static boolean whereAmI(String t) {
        return t.matches(".*\\b(donde estoy|en que calle estoy|cual es mi ubicacion|mi ubicacion actual|en que parte estoy)\\b.*");
    }

    static boolean camera(String t) {
        return t.matches("^(toma|tomame|saca|sacame|tomate|sacate) (una )?(foto|selfie|fotografia)( .*)?$")
                || t.matches("^(abre|abreme|abrir) (la )?camara$");
    }

    static boolean video(String t) {
        return t.matches("^(graba|grabame|empieza a grabar) (un )?video( .*)?$");
    }

    static boolean summarizeScreen(String t) {
        return t.matches("^que (tengo|hay|sale|dice) en (la|mi) pantalla$|^que dice (la|mi) pantalla$") || t.matches(".*\\b(resume|resumeme|explica|explicame|traduce|traduceme|que opinas de) (la pantalla|lo que hay en la pantalla|lo que sale en la pantalla|esto|esta pagina|este mensaje|este texto)\\b.*");
    }

    static String today(Date d) {
        return new SimpleDateFormat("d 'de' MMMM", TextTools.ES).format(d);
    }
}
