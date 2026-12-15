package com.jueves.asistente;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lo que Jueves sabe de ti: tu nombre, tus gustos, tu gente, tus fechas.
 * Lo aprende cuando se lo cuentas ("me llamo Matías", "mi comida favorita es
 * la pizza") y se guarda solo en este teléfono. Lo puedes ver como un árbol,
 * cambiar y borrar.
 */
final class Memory {

    private Memory() {
    }

    static final String YO = "yo", GUSTOS = "gustos", PERSONAS = "personas", FECHAS = "fechas",
            LUGARES = "lugares", OTROS = "otros";
    static final String[] BRANCHES = {YO, GUSTOS, PERSONAS, FECHAS, LUGARES, OTROS};

    static final class Fact {
        final String branch, label, value;
        final long time;

        Fact(String branch, String label, String value, long time) {
            this.branch = branch;
            this.label = label;
            this.value = value;
            this.time = time;
        }
    }

    static String branchName(String b) {
        switch (b) {
            case YO:
                return "Tú";
            case GUSTOS:
                return "Gustos";
            case PERSONAS:
                return "Tu gente";
            case FECHAS:
                return "Fechas";
            case LUGARES:
                return "Lugares";
            default:
                return "Otros";
        }
    }

    // ------------------------------------------------------------ guardar

    static synchronized List<Fact> list(Context c) {
        List<Fact> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Prefs.get(c, Prefs.KEY_MEMORY, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject j = a.getJSONObject(i);
                out.add(new Fact(j.optString("b", OTROS), j.optString("l"), j.optString("v"), j.optLong("t")));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void save(Context c, List<Fact> list) {
        JSONArray a = new JSONArray();
        for (Fact f : list) {
            try {
                a.put(new JSONObject().put("b", f.branch).put("l", f.label).put("v", f.value).put("t", f.time));
            } catch (Exception ignored) {
            }
        }
        Prefs.set(c, Prefs.KEY_MEMORY, a.toString());
    }

    /** Guarda un dato. Si ya había uno con el mismo nombre (por ejemplo "Nombre"), lo reemplaza. */
    static synchronized Fact put(Context c, String branch, String label, String value) {
        List<Fact> all = list(c);
        String k = TextTools.norm(label);
        boolean many = (branch.equals(GUSTOS) && (k.equals("te gusta") || k.equals("no te gusta"))) || k.equals("dato");
        for (int i = all.size() - 1; i >= 0; i--) {
            Fact f = all.get(i);
            if (TextTools.norm(f.label).equals(k)
                    && (!many || TextTools.norm(f.value).equals(TextTools.norm(value)))) {
                all.remove(i);
            }
        }
        Fact f = new Fact(branch, label, value, System.currentTimeMillis());
        all.add(f);
        while (all.size() > 120) all.remove(0);
        save(c, all);
        return f;
    }

    static synchronized void remove(Context c, Fact f) {
        List<Fact> all = list(c);
        for (int i = all.size() - 1; i >= 0; i--) {
            Fact o = all.get(i);
            if (o.label.equals(f.label) && o.value.equals(f.value)) all.remove(i);
        }
        save(c, all);
    }

    /** "olvida mi edad" → "edad". Null si no es un pedido de olvidar algo de lo que sabe de ti. */
    static String forgetTarget(String t) {
        Matcher m = FORGET.matcher(t);
        if (!m.matches() || t.contains("lugar") || t.contains("nota") || t.contains("conversacion")) return null;
        return m.group(1);
    }

    /** Lo que borraría forget(), sin borrar nada, para preguntar antes. */
    static synchronized List<Fact> matching(Context c, String what) {
        List<Fact> out = new ArrayList<>();
        String w = TextTools.norm(what);
        for (Fact f : list(c)) {
            if (TextTools.norm(f.label).contains(w) || TextTools.norm(f.value).contains(w)) out.add(f);
        }
        if (out.isEmpty()) {
            // «olvida que me gusta el rock» → «rock»
            String core = w.replaceFirst("^que ", "").replaceFirst("^(no )?(me|le) (gusta|gustan|encanta|encantan) ", "")
                    .replaceFirst("^(mi|mis|el|la|los|las) ", "").trim();
            if (!core.isEmpty() && !core.equals(w)) {
                for (Fact f : list(c)) {
                    if (TextTools.norm(f.value).contains(core) || TextTools.norm(f.label).contains(core)) out.add(f);
                }
            }
        }
        return out;
    }

    static synchronized int forget(Context c, String what) {
        List<Fact> all = list(c);
        int n = 0;
        String w = TextTools.norm(what);
        for (int i = all.size() - 1; i >= 0; i--) {
            Fact f = all.get(i);
            if (TextTools.norm(f.label).contains(w) || TextTools.norm(f.value).contains(w)) {
                all.remove(i);
                n++;
            }
        }
        save(c, all);
        return n;
    }

    static Fact find(Context c, String label) {
        String k = TextTools.norm(label);
        List<Fact> all = list(c);
        for (int i = all.size() - 1; i >= 0; i--) if (TextTools.norm(all.get(i).label).equals(k)) return all.get(i);
        return null;
    }

    /** Elige la rama según de qué se trata el dato. */
    static String branchFor(String label) {
        return classify(label);
    }

    private static final String[][] HEADS = {
            {YO, "nombre|apodo|edad|trabajo|pega|estudio|estudios|curso|colegio|liceo|universidad|carrera|signo|altura|estatura|peso|talla|profesion|ocupacion|idioma|alergia|alergias|sangre"},
            {GUSTOS, "favorit\\w*|gusta|gustan|encanta|encantan|odio|odia|prefiero|hobby|pasatiempo|deporte|equipo|banda|cantante|pelicula|serie|juego|comida|color|musica|libro|anime"},
            {FECHAS, "cumplea[nñ]os|cumple|aniversario|fecha|dia|santo|graduacion|vacaciones|prueba|examen|cita|reunion|feriado"},
            {PERSONAS, "mama|papa|madre|padre|hermano|hermana|hermanos|polola|pololo|novia|novio|pareja|esposa|esposo|hijo|hija|hijos|perro|perra|gato|gata|mascota|amigo|amiga|amigos|abuelo|abuela|tio|tia|primo|prima|jefe|jefa|profe|profesor|profesora|vecino|vecina|compa[nñ]ero|compa[nñ]era|suegra|suegro|cu[nñ]ado|cu[nñ]ada|sobrino|sobrina"},
            {LUGARES, "vivo|vive|ciudad|casa|barrio|comuna|pais|direccion|calle|departamento|depto|region|pueblo|oficina|gimnasio"},
    };
    private static final Pattern DATE = Pattern.compile("\\b(\\d{1,2} de (enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|setiembre|octubre|noviembre|diciembre)"
            + "|\\d{1,2}[/-]\\d{1,2}([/-]\\d{2,4})?|cumple a[nñ]os|cumple el|cumplea[nñ]os)\\b");

    /**
     * Elige la rama entendiendo la frase, no por una palabra suelta: manda la palabra
     * principal, que en español va primero ("cumpleaños de mi mamá" es una fecha, "la
     * comida favorita de mi papá" es un gusto, "mi mamá se llama Ana" es tu gente).
     * Si la frase trae una fecha de calendario, es una fecha.
     */
    static String classify(String text) {
        String l = " " + TextTools.norm(text == null ? "" : text) + " ";
        if (DATE.matcher(l).find()) return FECHAS;
        String best = OTROS;
        int bestAt = Integer.MAX_VALUE;
        for (String[] h : HEADS) {
            Matcher m = Pattern.compile("\\b(" + h[1] + ")\\b").matcher(l);
            if (m.find() && m.start() < bestAt) {
                bestAt = m.start();
                best = h[0];
            }
        }
        // "mi mamá vive en Talca": la persona es de quien se habla, pero el dato es un lugar
        if (best.equals(PERSONAS) && l.matches(".*\\b(vive|vivia|esta) en\\b.*")) return LUGARES;
        if (l.matches(".*\\b(le gusta|le encanta|me gusta|me encanta|favorit\\w*)\\b.*")) return GUSTOS;
        return best;
    }

    /** Pasa un recuerdo a otra rama (lo toca la persona en la Red neuronal). */
    static synchronized Fact move(Context c, Fact f, String branch) {
        List<Fact> all = list(c);
        Fact moved = null;
        for (int i = 0; i < all.size(); i++) {
            Fact o = all.get(i);
            if (o.label.equals(f.label) && o.value.equals(f.value) && moved == null) {
                moved = new Fact(branch, o.label, o.value, o.time);
                all.set(i, moved);
            }
        }
        if (moved != null) save(c, all);
        return moved;
    }

    // ------------------------------------------------------------ entender

    private static final String NAME = "([a-zñ]+(?: [a-zñ]+){0,2})";
    private static final Pattern MY_NAME = Pattern.compile("^(?:me llamo|mi nombre es|soy) " + NAME + "$");
    private static final Pattern CALL_ME = Pattern.compile("^(?:llamame|puedes llamarme|quiero que me digas|dime solo) " + NAME + "$");
    private static final Pattern AGE = Pattern.compile("^(?:tengo) (\\d{1,3}) a[nñ]os$");
    private static final Pattern LIVE = Pattern.compile("^(?:vivo en|soy de) (.{2,40})$");
    private static final Pattern STUDY = Pattern.compile("^(?:estudio|trabajo) (?:en )?(.{2,50})$");
    private static final Pattern FAV = Pattern.compile("^mi ([\\wñ]+(?: [\\wñ]+)?) favorit[oa] es (?:el |la |los |las )?(.{1,50})$");
    private static final Pattern LIKE = Pattern.compile("^(no )?me (gusta|gustan|encanta|encantan) (?:mucho |harto )?(el |la |los |las |)(.{2,50})$");
    private static final Pattern HATE = Pattern.compile("^odio (?:el |la |los |las |)(.{2,50})$");
    private static final Pattern PERSON = Pattern.compile("^mi (mama|papa|hermano|hermana|polola|pololo|novia|novio|esposa|esposo|hijo|hija|perro|perra|gato|gata|mascota|mejor amigo|mejor amiga|abuelo|abuela|jefe|profe|profesor|profesora) se llama " + NAME + "$");
    private static final Pattern BDAY = Pattern.compile("^mi cumplea[nñ]os es (?:el )?(.{3,30})$");
    private static final Pattern BDAY_OF = Pattern.compile("^el cumplea[nñ]os de (?:mi )?([\\wñ]+(?: [\\wñ]+)?) es (?:el )?(.{3,30})$");
    private static final Pattern REMEMBER = Pattern.compile("^(?:guarda en tu memoria|guarda en mi memoria|recuerda siempre|aprende) (?:que )?(.{3,120})$");
    private static final Pattern MY_IS = Pattern.compile("^mi ([\\wñ]+(?: [\\wñ]+)?) es (?:el |la |un |una )?(.{1,50})$");

    /**
     * Si te está contando algo de ti, lo guarda y devuelve qué contestar.
     * plain es el texto normalizado; raw son tus palabras con tildes (puede ser null).
     */
    static String learn(Context c, String plain, String raw) {
        Matcher m;
        if ((m = MY_NAME.matcher(plain)).matches() && !looksLikeNotAName(m.group(1))) {
            String n = proper(original(raw, m.group(1)));
            put(c, YO, "Nombre", n);
            return "Mucho gusto, " + n + ". Me lo guardo.";
        }
        if ((m = CALL_ME.matcher(plain)).matches()) {
            String n = proper(original(raw, m.group(1)));
            put(c, YO, "Cómo te digo", n);
            return "Dale, desde ahora te digo " + n + ".";
        }
        if ((m = AGE.matcher(plain)).matches()) {
            put(c, YO, "Edad", m.group(1) + " años");
            return "Anotado: " + m.group(1) + " años.";
        }
        if ((m = PERSON.matcher(plain)).matches()) {
            String who = personLabel(m.group(1));
            String n = proper(original(raw, m.group(2)));
            put(c, PERSONAS, who, n);
            return "Listo, " + who.toLowerCase(Locale.ROOT) + " se llama " + n + ". Me lo guardo.";
        }
        if ((m = BDAY.matcher(plain)).matches()) {
            put(c, FECHAS, "Tu cumpleaños", original(raw, m.group(1)));
            return "Me guardo tu cumpleaños: " + original(raw, m.group(1)) + ".";
        }
        if ((m = BDAY_OF.matcher(plain)).matches()) {
            String who = cap(original(raw, m.group(1)));
            put(c, FECHAS, "Cumpleaños de " + who, original(raw, m.group(2)));
            boolean kin = m.group(1).matches("(mama|papa|madre|padre|hermano|hermana|abuelo|abuela|tio|tia|primo|prima|hijo|hija|"
                    + "novia|novio|pareja|esposa|esposo|polola|pololo|mejor amigo|mejor amiga|amigo|amiga|jefe|jefa|profe|"
                    + "profesor|profesora|perro|perra|gato|gata|suegra|suegro)");
            return "Listo, el cumpleaños de " + (kin ? "tu " + original(raw, m.group(1)).toLowerCase(Locale.ROOT) : who)
                    + " es " + dayWithArticle(original(raw, m.group(2))) + ".";
        }
        if ((m = FAV.matcher(plain)).matches()) {
            String what = original(raw, m.group(1));
            String v = original(raw, m.group(2));
            put(c, GUSTOS, cap(what) + " favorito", v);
            return "Buena elección. Me guardo que tu " + what + " favorito es " + v + ".";
        }
        if ((m = LIKE.matcher(plain)).matches()) {
            boolean no = m.group(1) != null;
            String v = original(raw, m.group(4));
            String art = m.group(3) == null ? "" : m.group(3);
            boolean many = m.group(2).endsWith("n");
            put(c, GUSTOS, no ? "No te gusta" : "Te gusta", v);
            return no ? "Anotado, nada de " + v + "." : "Anotado, te gusta" + (many ? "n " : " ") + art + v + ".";
        }
        if ((m = HATE.matcher(plain)).matches()) {
            String v = original(raw, m.group(1));
            put(c, GUSTOS, "No te gusta", v);
            return "Anotado, nada de " + v + ".";
        }
        if ((m = LIVE.matcher(plain)).matches()) {
            String v = proper(original(raw, m.group(1)));
            put(c, LUGARES, "Dónde vives", v);
            return "Me guardo que eres de " + v + ".";
        }
        if ((m = STUDY.matcher(plain)).matches() && !plain.startsWith("trabajo de") && !plain.contains(" para ")) {
            boolean study = plain.startsWith("estudio");
            String v = original(raw, m.group(1));
            put(c, YO, study ? "Estudia" : "Trabaja", v);
            return "Anotado, " + (study ? "estudias " : "trabajas en ") + v + ".";
        }
        if ((m = REMEMBER.matcher(plain)).matches()) {
            String v = cap(original(raw, m.group(1)));
            put(c, classify(v), "Dato", v);
            return "Me lo guardo: " + v + ".";
        }
        if ((m = MY_IS.matcher(plain)).matches() && !plain.contains("favorit")) {
            String what = original(raw, m.group(1));
            if (what.matches("(?i)(numero|n[uú]mero|clave|contrase[nñ]a|rut|tarjeta|cuenta|pin|pregunta|duda|problema|idea|celular|telefono|tel[eé]fono|wifi|internet|bateria|bater[ií]a).*")) return null;
            String v = original(raw, m.group(2));
            put(c, branchFor(what), cap(what), v);
            return "Me lo guardo: tu " + what + " es " + v + ".";
        }
        return null;
    }

    private static boolean looksLikeNotAName(String n) {
        return n.matches(".*\\b(yo|el|la|un|una|tu|de|muy|bueno|malo|feliz|chileno|chilena|estudiante)\\b.*")
                || n.split(" ").length > 3;
    }

    private static String personLabel(String w) {
        switch (w) {
            case "mama":
                return "Tu mamá";
            case "papa":
                return "Tu papá";
            case "mejor amigo":
                return "Tu mejor amigo";
            case "mejor amiga":
                return "Tu mejor amiga";
            default:
                return "Tu " + w;
        }
    }

    /** Busca en tus palabras originales (con tildes) el pedazo que corresponde. */
    static String original(String raw, String plain) {
        if (raw == null || raw.isEmpty()) return plain;
        String[] words = raw.trim().split("\\s+");
        String[] want = plain.split(" ");
        for (int i = 0; i + want.length <= words.length; i++) {
            boolean ok = true;
            for (int k = 0; k < want.length && ok; k++) {
                ok = TextTools.norm(words[i + k]).equals(want[k]);
            }
            if (ok) {
                StringBuilder b = new StringBuilder();
                for (int k = 0; k < want.length; k++) {
                    if (k > 0) b.append(' ');
                    b.append(words[i + k].replaceAll("[.,;:!?¡¿]+$", ""));
                }
                return b.toString();
            }
        }
        return plain;
    }

    static String proper(String s) {
        StringBuilder b = new StringBuilder();
        for (String w : s.split(" ")) {
            if (w.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            boolean small = w.matches("(?i)(de|del|la|los|las|y)");
            b.append(small ? w.toLowerCase(Locale.ROOT) : w.substring(0, 1).toUpperCase(Locale.ROOT) + w.substring(1));
        }
        return b.toString();
    }

    /** «3 de mayo» → «el 3 de mayo»; lo que ya trae artículo o no empieza con número queda igual. */
    static String dayWithArticle(String day) {
        String d = day == null ? "" : day.trim();
        return d.matches("^\\d.*") ? "el " + d : d;
    }

    static String cap(String s) {
        return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
    }

    // ------------------------------------------------------------ preguntar

    private static final Pattern ASK_NAME = Pattern.compile(".*\\b(como me llamo|cual es mi nombre|sabes mi nombre|sabes como me llamo)\\b.*");
    private static final Pattern ASK_ALL = Pattern.compile(".*\\b(que sabes de mi|que recuerdas de mi|que te acuerdas de mi|mi memoria|lo que sabes de mi|muestrame lo que sabes|arbol|red neuronal|tu red|mi red)\\b.*");
    private static final Pattern FORGET = Pattern.compile("^(?:olvida|borra de tu memoria|borra de mi memoria|olvidate de) (?:que |lo de |mi |el |la )?(.{2,40})$");
    private static final Pattern ASK_ONE = Pattern.compile("^(?:cual es|cuando es|como se llama|sabes cual es|sabes como se llama|te acuerdas de) (?:mi |el |la )?(.{2,40})$");

    /** Preguntas sobre lo que sabe de ti. Devuelve {acción, texto}: say o tree. */
    static String[] answer(Context c, String t) {
        if (ASK_NAME.matcher(t).matches()) {
            Fact f = find(c, "Nombre");
            return new String[]{"say", f == null ? "Todavía no me lo dices. Dime «me llamo…» y me lo guardo."
                    : "Te llamas " + f.value + "."};
        }
        if (ASK_ALL.matcher(t).matches()) {
            List<Fact> all = list(c);
            if (all.isEmpty()) return new String[]{"tree", "Todavía no sé nada de ti. Cuéntame, por ejemplo: me llamo Matías."};
            StringBuilder b = new StringBuilder("Sé " + all.size() + (all.size() == 1 ? " cosa" : " cosas") + " de ti. ");
            int n = 0;
            for (int i = all.size() - 1; i >= 0 && n < 4; i--, n++) {
                Fact f = all.get(i);
                b.append(f.label).append(": ").append(f.value).append(". ");
            }
            b.append("Te muestro tu red neuronal.");
            return new String[]{"tree", b.toString()};
        }
        Matcher m = ASK_ONE.matcher(t);
        if (m.matches()) {
            String w = m.group(1).replaceAll("\\b(favorito|favorita)\\b", "").replaceAll("\\bmi\\b", "tu")
                    .replaceAll("\\bmis\\b", "tus").replaceAll("\\s+", " ").trim();
            List<Fact> all = list(c);
            for (int i = all.size() - 1; i >= 0; i--) {
                Fact f = all.get(i);
                String l = TextTools.norm(f.label);
                String l2 = l.replaceAll("\\b(tu|tus|mi|mis)\\b", " ").replaceAll("\\s+", " ").trim();
                String w2 = w.replaceAll("\\b(tu|tus|mi|mis)\\b", " ").replaceAll("\\s+", " ").trim();
                if (!w.isEmpty() && (l.contains(w) || w.contains(l.replace("tu ", ""))
                        || (!w2.isEmpty() && !l2.isEmpty() && ((w2.length() >= 4 && l2.contains(w2)) || (l2.length() >= 8 && w2.contains(l2)))))) {
                    return new String[]{"say", f.label + ": " + f.value + "."};
                }
            }
        }
        return null;
    }

    /** Un resumen corto para que Gemini sepa con quién habla (solo si lo dejas en Ajustes). */
    static String forAi(Context c) {
        if (!Prefs.on(c, Prefs.KEY_MEMORY_AI, true)) return "";
        List<Fact> all = list(c);
        if (all.isEmpty()) return "";
        StringBuilder b = new StringBuilder("Datos que la persona te contó de sí misma: ");
        int n = 0;
        for (int i = all.size() - 1; i >= 0 && n < 25; i--, n++) {
            Fact f = all.get(i);
            b.append(f.label).append(": ").append(f.value).append("; ");
        }
        return b.toString().trim();
    }
}
