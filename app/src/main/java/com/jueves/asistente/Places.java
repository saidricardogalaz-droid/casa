package com.jueves.asistente;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Lugares cerca de ti, sacados de OpenStreetMap (gratis, sin clave).
 *
 * Arma la consulta para Overpass (el buscador de OpenStreetMap) con lo que
 * necesitas ("pan", "una farmacia", "bencina"), lee la respuesta y la deja
 * lista para el mapa 3D: las tiendas con su distancia, dirección y si están
 * abiertas, más los edificios y las calles alrededor.
 *
 * Lo único que sale del teléfono es la consulta, que lleva tu ubicación.
 */
final class Places {

    private Places() {
    }

    /** Una necesidad: cómo la dices y qué etiquetas de OpenStreetMap la cumplen. */
    static final class Need {
        final String label;      // "Farmacia"
        final String article;    // "la farmacia más cerca"
        final String[] words;    // palabras que la activan (sin tildes)
        final String[] tags;     // selectores de Overpass, por ejemplo [amenity=pharmacy]

        Need(String label, String article, String[] words, String... tags) {
            this.label = label;
            this.article = article;
            this.words = words;
            this.tags = tags;
        }
    }

    static final Need ALL = new Need("Todo", "el lugar más cerca", new String[0],
            "[shop]", "[amenity~\"^(pharmacy|fuel|atm|bank|restaurant|cafe|fast_food|clinic|veterinary)$\"]");

    static final Need[] NEEDS = {
            new Need("Farmacia", "la farmacia más cerca",
                    w("farmacia", "farmacias", "remedio", "remedios", "medicamento", "medicamentos", "pastilla",
                            "pastillas", "paracetamol", "ibuprofeno", "jarabe"),
                    "[amenity=pharmacy]", "[shop=chemist]"),
            new Need("Supermercado", "el supermercado más cerca",
                    w("supermercado", "supermercados", "super", "mercaderia", "lider", "jumbo", "unimarc",
                            "tottus", "santa isabel", "acuenta"),
                    "[shop=supermarket]"),
            new Need("Almacén", "el almacén más cerca",
                    w("almacen", "almacenes", "minimarket", "negocio", "bebida", "bebidas", "huevos", "leche",
                            "azucar", "arroz", "fideos", "aceite"),
                    "[shop=convenience]", "[shop=general]", "[shop=supermarket]"),
            new Need("Panadería", "la panadería más cerca",
                    w("pan", "panaderia", "panaderias", "hallulla", "hallullas", "marraqueta", "marraquetas",
                            "pasteleria", "torta", "kuchen"),
                    "[shop=bakery]", "[shop=pastry]"),
            new Need("Ferretería", "la ferretería más cerca",
                    w("ferreteria", "ferreterias", "tornillo", "tornillos", "clavo", "clavos", "herramienta",
                            "herramientas", "pintura", "ampolleta", "ampolletas", "pegamento", "taladro",
                            "sodimac", "easy"),
                    "[shop=hardware]", "[shop=doityourself]", "[shop=paint]"),
            new Need("Bencinera", "la bencinera más cerca",
                    w("bencina", "bencinera", "bencineras", "combustible", "gasolina", "servicentro", "diesel",
                            "copec", "shell", "aramco", "petrobras"),
                    "[amenity=fuel]"),
            new Need("Cajero", "el cajero más cerca",
                    w("cajero", "cajeros", "efectivo", "banco", "bancos", "plata", "sacar plata", "girar plata"),
                    "[amenity=atm]", "[amenity=bank]"),
            new Need("Comida", "el lugar para comer más cerca",
                    w("comer", "comida", "restaurant", "restaurante", "restaurantes", "almorzar", "cenar",
                            "completo", "completos", "sushi", "pizza", "hamburguesa", "empanada", "empanadas",
                            "cafe", "cafeteria"),
                    "[amenity~\"^(restaurant|fast_food|cafe)$\"]"),
            new Need("Verdulería", "la verdulería más cerca",
                    w("verduleria", "verdura", "verduras", "fruta", "frutas", "feria", "palta", "paltas",
                            "tomate", "tomates"),
                    "[shop=greengrocer]", "[amenity=marketplace]"),
            new Need("Carnicería", "la carnicería más cerca",
                    w("carniceria", "carne", "carnes", "pollo", "asado", "longaniza", "choripan"),
                    "[shop=butcher]"),
            new Need("Botillería", "la botillería más cerca",
                    w("botilleria", "botillerias", "cerveza", "cervezas", "vino", "vinos", "pisco", "copete"),
                    "[shop=alcohol]", "[shop=beverages]"),
            new Need("Librería", "la librería más cerca",
                    w("libreria", "papeleria", "cuaderno", "cuadernos", "utiles", "lapiz", "lapices",
                            "fotocopia", "fotocopias", "impresion", "imprimir", "libro", "libros"),
                    "[shop=stationery]", "[shop=books]", "[shop=copyshop]"),
            new Need("Mascotas", "la tienda de mascotas más cerca",
                    w("mascota", "mascotas", "perro", "gato", "veterinaria", "veterinario", "alimento de perro",
                            "comida de perro", "comida de gato", "arena para gato"),
                    "[shop=pet]", "[amenity=veterinary]"),
            new Need("Tecnología", "la tienda de tecnología más cerca",
                    w("cargador", "celular", "celulares", "audifono", "audifonos", "tecnologia", "computador",
                            "notebook", "cable", "pila", "pilas", "carcasa", "lamina"),
                    "[shop=mobile_phone]", "[shop=electronics]", "[shop=computer]"),
            new Need("Ropa", "la tienda de ropa más cerca",
                    w("ropa", "polera", "poleras", "pantalon", "zapatilla", "zapatillas", "zapato", "zapatos",
                            "calcetines", "chaqueta"),
                    "[shop=clothes]", "[shop=shoes]"),
            new Need("Peluquería", "la peluquería más cerca",
                    w("peluqueria", "barberia", "corte de pelo", "cortarme el pelo", "peluquero"),
                    "[shop=hairdresser]"),
            new Need("Salud", "el centro de salud más cerca",
                    w("medico", "doctor", "consultorio", "cesfam", "hospital", "urgencia", "clinica",
                            "dentista"),
                    "[amenity~\"^(clinic|hospital|doctors|dentist)$\"]"),
            new Need("Lavandería", "la lavandería más cerca",
                    w("lavanderia", "lavaseco", "tintoreria"),
                    "[shop=laundry]", "[shop=dry_cleaning]"),
    };

    private static String[] w(String... words) {
        return words;
    }

    /** Sin tildes y en minúsculas, para comparar palabras. */
    static String plain(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}+", "").replaceAll("[^a-z0-9ñ ]+", " ").replaceAll("\\s+", " ").trim();
    }

    /** Qué necesidad hay en la frase, o null si no se nota ninguna. */
    static Need needFor(String text) {
        String t = " " + plain(text) + " ";
        Need best = null;
        int bestLen = 0;
        for (Need n : NEEDS) {
            for (String word : n.words) {
                if (t.contains(" " + word + " ") && word.length() > bestLen) {
                    best = n;
                    bestLen = word.length();
                }
            }
        }
        return best;
    }

    /**
     * Si la frase pide algo de este mapa, devuelve {qué, cosa}:
     * {"near", "pan"} para "dónde compro pan", {"near", ""} para "qué hay cerca",
     * {"park_save", ""} para "guarda dónde estacioné" y {"park_go", ""} para "dónde dejé el auto".
     * Si no, null.
     */
    static String[] ask(String text) {
        String t = plain(text);
        String car = "(el auto|mi auto|el carro|mi carro|el coche|mi coche|la camioneta|mi camioneta|la moto|mi moto)";
        if (t.matches("^(guarda|recuerda|anota|marca)( donde| que| el lugar donde)? (estacione|deje " + car + ")( aqui| aca)?$")
                || t.matches("^(estacione|deje " + car + ") (aqui|aca)$")) {
            return new String[]{"park_save", ""};
        }
        if (t.matches("^(donde|en que parte) (estacione|deje " + car + "|esta " + car + "|quedo " + car + ")$")
                || t.matches("^(llevame|guiame|vamos|volvamos) (al|a mi|hasta el|hasta mi|hacia el|hacia mi) (auto|carro|coche|camioneta|moto)$")) {
            return new String[]{"park_go", ""};
        }
        if (t.matches("^(que hay|que tiendas hay|que negocios hay|que locales hay)( por)? (cerca|aqui cerca|aca cerca|por aqui|por aca)( de mi| de aqui)?$")
                || t.matches("^(tiendas|negocios|locales|lugares) (cerca|cercanos|cercanas|por aqui|por aca)( de mi)?$")
                || t.matches("^(muestrame|abre|ver) (el mapa de )?(las )?(tiendas|negocios|lugares) (cerca|cercanos|cercanas)$")) {
            return new String[]{"near", ""};
        }
        String thing = null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "^(?:donde|en donde|adonde) (?:puedo |podria |se puede |voy a )?(?:compro|comprar|consigo|conseguir|venden|vende|hay|encuentro|encontrar|queda|esta|cargo|cargar|echo|echar|saco|sacar|como|comer|corto|cortarme|imprimo|imprimir|lavo|lavar)(?: un| una| unos| unas| el| la| los| las)? (.+?)(?: cerca| por aqui| por aca| cerca de aqui| cerca de mi)?$")
                .matcher(t);
        if (m.matches()) thing = m.group(1);
        if (thing == null) {
            m = java.util.regex.Pattern.compile(
                    "^(?:llevame|guiame|como llego)(?: a| al| hasta| hacia)(?: la| el)? (.+?) mas (?:cercana|cercano)$").matcher(t);
            if (m.matches()) thing = m.group(1);
        }
        if (thing == null) {
            m = java.util.regex.Pattern.compile(
                    "^(?:(?:buscame|busca|muestrame|necesito|quiero|hay) )?(?:(?:un|una|unos|unas|el|la|los|las) )?(.+?) "
                            + "(?:mas cercana|mas cercano|cerca de aqui|cerca de mi|cercana|cercano|cercanas|cercanos|cerca|por aqui|por aca)$")
                    .matcher(t);
            if (m.matches()) thing = m.group(1).trim();
        }
        if (thing == null || thing.isEmpty()) return null;
        // "dónde está mi celular" es algo tuyo, no una tienda.
        if (thing.matches("^(mi|mis|tu|tus|su|sus) .*")) return null;
        // "dónde queda Santiago" no es una tienda: solo vale si se nota una necesidad o un verbo de comprar.
        if (needFor(thing) == null && !t.matches(".*\\b(cerca|cercana|cercano|cercanas|cercanos|compro|comprar|"
                + "consigo|conseguir|venden|vende|saco|sacar|cargo|cargar|echo|echar|imprimo|imprimir)\\b.*")) {
            return null;
        }
        return new String[]{"near", thing};
    }

    static Need needByLabel(String label) {
        for (Need n : NEEDS) if (n.label.equals(label)) return n;
        return ALL;
    }

    // ------------------------------------------------------------ datos

    static final class Place {
        String name, kind, hours, phone, street, website;
        double lat, lon;
        float x, z;          // metros desde ti: x hacia el este, z hacia el norte
        float dist;          // metros
        float bearing;       // grados desde el norte, en sentido del reloj
        Boolean open;        // null si no se sabe
        String hoursText;    // "Abierto hasta las 21:00"
    }

    static final class Building {
        float[] x, z;
        float height;
        float cx, cz;
    }

    static final class Road {
        float[] x, z;
        boolean major;
        String name;
    }

    static final class Area {
        double lat, lon;
        Need need;
        long time;
        final List<Place> places = new ArrayList<>();
        final List<Building> buildings = new ArrayList<>();
        final List<Road> roads = new ArrayList<>();
    }

    // ------------------------------------------------------------ la consulta

    static int searchRadius(Need need) {
        return need == ALL ? 600 : 1500;
    }

    /** La consulta para Overpass: lugares que cumplen la necesidad, edificios y calles cercanas. */
    static String query(double lat, double lon, Need need) {
        String at = String.format(Locale.US, "%.6f,%.6f", lat, lon);
        StringBuilder q = new StringBuilder("[out:json][timeout:15];(");
        for (String tag : need.tags) {
            q.append("nwr").append(tag).append("(around:").append(searchRadius(need)).append(',').append(at).append(");");
        }
        q.append(");out tags center 120;");
        q.append("way[building](around:320,").append(at).append(");out geom 700;");
        q.append("way[highway][highway!~\"^(footway|path|steps|cycleway|track|corridor|elevator|proposed|construction|bridleway|platform)$\"]")
                .append("(around:480,").append(at).append(");out tags geom 260;");
        return q.toString();
    }

    // ------------------------------------------------------------ leer la respuesta

    static Area parse(String json, double lat, double lon, Need need, Calendar now) throws Exception {
        Area area = new Area();
        area.lat = lat;
        area.lon = lon;
        area.need = need;
        area.time = now.getTimeInMillis();
        JSONArray els = new JSONObject(json).optJSONArray("elements");
        if (els == null) return area;
        double kx = Math.cos(Math.toRadians(lat)) * 111320.0, kz = 110540.0;
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < els.length(); i++) {
            JSONObject e = els.getJSONObject(i);
            JSONObject tags = e.optJSONObject("tags");
            if (tags == null) tags = new JSONObject();
            JSONArray geom = e.optJSONArray("geometry");
            if (geom != null && geom.length() >= 2) {
                int n = geom.length();
                float[] xs = new float[n], zs = new float[n];
                for (int k = 0; k < n; k++) {
                    JSONObject g = geom.getJSONObject(k);
                    xs[k] = (float) ((g.optDouble("lon") - lon) * kx);
                    zs[k] = (float) ((g.optDouble("lat") - lat) * kz);
                }
                if (tags.has("building") && n >= 4) {
                    Building b = new Building();
                    b.x = xs;
                    b.z = zs;
                    b.height = height(tags);
                    for (int k = 0; k < n; k++) {
                        b.cx += xs[k] / n;
                        b.cz += zs[k] / n;
                    }
                    area.buildings.add(b);
                    continue;
                }
                if (tags.has("highway")) {
                    Road r = new Road();
                    r.x = xs;
                    r.z = zs;
                    String h = tags.optString("highway");
                    r.major = h.matches("^(motorway|trunk|primary|secondary|tertiary)(_link)?$");
                    r.name = tags.optString("name", null);
                    area.roads.add(r);
                    continue;
                }
            }
            double plat, plon;
            if (e.has("lat")) {
                plat = e.getDouble("lat");
                plon = e.getDouble("lon");
            } else if (e.has("center")) {
                JSONObject c = e.getJSONObject("center");
                plat = c.getDouble("lat");
                plon = c.getDouble("lon");
            } else {
                continue;
            }
            String kind = kindOf(tags);
            if (kind == null) continue;
            if (!seen.add(e.optString("type") + e.optLong("id"))) continue;
            Place p = new Place();
            p.kind = kind;
            p.name = firstOf(tags, "name", "brand", "operator");
            if (p.name == null) p.name = kind;
            p.lat = plat;
            p.lon = plon;
            p.x = (float) ((plon - lon) * kx);
            p.z = (float) ((plat - lat) * kz);
            p.dist = (float) Math.hypot(p.x, p.z);
            p.bearing = (float) ((Math.toDegrees(Math.atan2(p.x, p.z)) + 360) % 360);
            p.hours = tags.optString("opening_hours", null);
            p.phone = firstOf(tags, "phone", "contact:phone");
            p.website = firstOf(tags, "website", "contact:website");
            String street = tags.optString("addr:street", "");
            String num = tags.optString("addr:housenumber", "");
            p.street = street.isEmpty() ? null : (street + (num.isEmpty() ? "" : " " + num));
            if (p.hours != null) {
                p.open = openNow(p.hours, now);
                p.hoursText = describeHours(p.hours, now);
            }
            area.places.add(p);
        }
        Collections.sort(area.places, (a, b) -> Float.compare(a.dist, b.dist));
        return area;
    }

    private static String firstOf(JSONObject tags, String... keys) {
        for (String k : keys) {
            String v = tags.optString(k, "").trim();
            if (!v.isEmpty()) return v;
        }
        return null;
    }

    /** Altura del edificio en metros: la que dice el mapa, por pisos, o una típica según el tipo. */
    static float height(JSONObject tags) {
        try {
            String h = tags.optString("height", "").replace(",", ".").replaceAll("[^0-9.]", "");
            if (!h.isEmpty()) return clampH(Float.parseFloat(h));
        } catch (NumberFormatException ignored) {
        }
        try {
            String l = tags.optString("building:levels", "").replaceAll("[^0-9.]", "");
            if (!l.isEmpty()) return clampH(Float.parseFloat(l) * 3.1f + 1f);
        } catch (NumberFormatException ignored) {
        }
        String type = tags.optString("building", "yes");
        switch (type) {
            case "apartments":
            case "office":
            case "hotel":
                return 18f;
            case "commercial":
            case "retail":
            case "supermarket":
            case "school":
            case "hospital":
            case "university":
                return 9f;
            case "church":
                return 14f;
            case "garage":
            case "shed":
            case "roof":
            case "kiosk":
                return 3f;
            default:
                return 6f;
        }
    }

    private static float clampH(float h) {
        return Math.max(2.5f, Math.min(150f, h));
    }

    /** "Farmacia", "Supermercado"... según las etiquetas. Null si no es un lugar que sirva. */
    static String kindOf(JSONObject tags) {
        String shop = tags.optString("shop", "");
        String am = tags.optString("amenity", "");
        switch (am) {
            case "pharmacy": return "Farmacia";
            case "fuel": return "Bencinera";
            case "atm": return "Cajero";
            case "bank": return "Banco";
            case "restaurant": return "Restaurante";
            case "fast_food": return "Comida rápida";
            case "cafe": return "Café";
            case "clinic": return "Centro de salud";
            case "hospital": return "Hospital";
            case "doctors": return "Consulta médica";
            case "dentist": return "Dentista";
            case "veterinary": return "Veterinaria";
            case "marketplace": return "Feria";
            default: break;
        }
        switch (shop) {
            case "": return null;
            case "supermarket": return "Supermercado";
            case "convenience": return "Almacén";
            case "general": return "Almacén";
            case "bakery": return "Panadería";
            case "pastry": return "Pastelería";
            case "hardware": return "Ferretería";
            case "doityourself": return "Ferretería grande";
            case "paint": return "Pinturas";
            case "greengrocer": return "Verdulería";
            case "butcher": return "Carnicería";
            case "alcohol": return "Botillería";
            case "beverages": return "Bebidas";
            case "stationery": return "Librería";
            case "books": return "Libros";
            case "copyshop": return "Fotocopias";
            case "pet": return "Mascotas";
            case "mobile_phone": return "Celulares";
            case "electronics": return "Electrónica";
            case "computer": return "Computación";
            case "clothes": return "Ropa";
            case "shoes": return "Zapatos";
            case "hairdresser": return "Peluquería";
            case "laundry": return "Lavandería";
            case "dry_cleaning": return "Lavaseco";
            case "chemist": return "Perfumería";
            case "kiosk": return "Kiosco";
            case "optician": return "Óptica";
            case "florist": return "Florería";
            case "furniture": return "Muebles";
            case "car_repair": return "Taller";
            case "bicycle": return "Bicicletas";
            case "toys": return "Juguetes";
            case "gift": return "Regalos";
            case "cosmetics": return "Cosméticos";
            case "beauty": return "Belleza";
            case "variety_store": return "Bazar";
            case "department_store": return "Tienda por departamento";
            case "mall": return "Mall";
            case "tobacco": return "Tabaquería";
            case "seafood": return "Pescadería";
            case "deli": return "Rotisería";
            case "confectionery": return "Dulces";
            default: return "Tienda";
        }
    }

    // ------------------------------------------------------------ horarios

    private static final String[] DAYS = {"Mo", "Tu", "We", "Th", "Fr", "Sa", "Su"};
    private static final String[] DAY_NAMES = {"lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo"};

    /**
     * Los tramos abiertos de cada día (0 = lunes), en minutos desde medianoche.
     * Un tramo puede pasar de 1440 si cierra después de medianoche.
     * Null si el horario tiene algo que no se entiende.
     */
    static List<int[]>[] schedule(String oh) {
        @SuppressWarnings("unchecked")
        List<int[]>[] week = new List[7];
        for (int i = 0; i < 7; i++) week[i] = new ArrayList<>();
        // "Mo-Sa 09:00-20:00, Su 10:00-14:00" también se escribe así: la coma separa reglas.
        String s = oh.trim().replaceAll("(\\d)\\s*,\\s*(?=(Mo|Tu|We|Th|Fr|Sa|Su|PH)\\b)", "$1;");
        if (s.equals("24/7")) {
            for (List<int[]> d : week) d.add(new int[]{0, 1440});
            return week;
        }
        for (String rule : s.split(";")) {
            rule = rule.trim();
            if (rule.isEmpty()) continue;
            if (rule.startsWith("PH") || rule.startsWith("SH")) continue;   // feriados: se ignoran
            boolean[] days = new boolean[7];
            String rest = rule;
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("^((?:Mo|Tu|We|Th|Fr|Sa|Su)(?:\\s*-\\s*(?:Mo|Tu|We|Th|Fr|Sa|Su))?(?:\\s*,\\s*(?:Mo|Tu|We|Th|Fr|Sa|Su|PH)(?:\\s*-\\s*(?:Mo|Tu|We|Th|Fr|Sa|Su))?)*)\\s*(.*)$")
                    .matcher(rule);
            if (m.matches()) {
                for (String part : m.group(1).split(",")) {
                    part = part.trim();
                    if (part.equals("PH")) continue;
                    String[] ab = part.split("-");
                    int a = dayIndex(ab[0].trim()), b = ab.length > 1 ? dayIndex(ab[1].trim()) : a;
                    for (int d = a; ; d = (d + 1) % 7) {
                        days[d] = true;
                        if (d == b) break;
                    }
                }
                rest = m.group(2).trim();
            } else {
                java.util.Arrays.fill(days, true);
            }
            List<int[]> spans = new ArrayList<>();
            if (rest.equals("off") || rest.equals("closed")) {
                // cerrado esos días
            } else if (rest.equals("24/7") || rest.isEmpty() && m.matches()) {
                spans.add(new int[]{0, 1440});
            } else {
                for (String span : rest.split(",")) {
                    java.util.regex.Matcher t = java.util.regex.Pattern
                            .compile("^(\\d{1,2}):(\\d{2})\\s*-\\s*(\\d{1,2}):(\\d{2})\\+?$").matcher(span.trim());
                    if (!t.matches()) return null;
                    int from = Integer.parseInt(t.group(1)) * 60 + Integer.parseInt(t.group(2));
                    int to = Integer.parseInt(t.group(3)) * 60 + Integer.parseInt(t.group(4));
                    if (to <= from) to += 1440;   // cierra pasada la medianoche
                    spans.add(new int[]{from, to});
                }
            }
            // Una regla más abajo manda sobre las de arriba para sus días.
            for (int d = 0; d < 7; d++) {
                if (days[d]) {
                    week[d] = new ArrayList<>(spans);
                }
            }
        }
        return week;
    }

    private static int dayIndex(String d) {
        for (int i = 0; i < 7; i++) if (DAYS[i].equals(d)) return i;
        return 0;
    }

    /** 0 = lunes ... 6 = domingo. */
    private static int today(Calendar now) {
        return (now.get(Calendar.DAY_OF_WEEK) + 5) % 7;
    }

    /** ¿Está abierto ahora? Null si el horario no se entiende. */
    static Boolean openNow(String oh, Calendar now) {
        List<int[]>[] week = oh == null ? null : schedule(oh);
        if (week == null) return null;
        int d = today(now);
        int min = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        for (int[] s : week[d]) if (min >= s[0] && min < s[1]) return true;
        // Lo de ayer que sigue abierto pasada la medianoche.
        for (int[] s : week[(d + 6) % 7]) if (s[1] > 1440 && min + 1440 < s[1]) return true;
        return false;
    }

    /** "Abierto hasta las 21:00", "Cerrado, abre a las 9:00", "Abre el lunes a las 10:00". */
    static String describeHours(String oh, Calendar now) {
        List<int[]>[] week = oh == null ? null : schedule(oh);
        if (week == null) return "Horario: " + oh;
        int d = today(now);
        int min = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        if (week[d].size() == 1 && week[d].get(0)[0] == 0 && week[d].get(0)[1] >= 1440) return "Abierto las 24 horas";
        for (int[] s : week[d]) {
            if (min >= s[0] && min < s[1]) return "Abierto hasta las " + clock(s[1]);
        }
        for (int[] s : week[(d + 6) % 7]) {
            if (s[1] > 1440 && min + 1440 < s[1]) return "Abierto hasta las " + clock(s[1]);
        }
        for (int[] s : week[d]) if (s[0] > min) return "Cerrado, abre a las " + clock(s[0]);
        for (int k = 1; k <= 7; k++) {
            int dd = (d + k) % 7;
            if (!week[dd].isEmpty()) {
                String when = k == 1 ? "mañana" : "el " + DAY_NAMES[dd];
                return "Cerrado, abre " + when + " a las " + clock(week[dd].get(0)[0]);
            }
        }
        return "Cerrado";
    }

    private static String clock(int min) {
        min %= 1440;
        return String.format(Locale.US, "%d:%02d", min / 60, min % 60);
    }

    // ------------------------------------------------------------ cómo decirlo

    /** Norte, noreste... a partir de los grados. */
    static String direction(float bearing) {
        String[] dirs = {"norte", "noreste", "este", "sureste", "sur", "suroeste", "oeste", "noroeste"};
        return dirs[Math.round(((bearing % 360) + 360) % 360 / 45f) % 8];
    }

    /** "350 metros", "1,2 kilómetros". */
    static String distance(float m) {
        if (m < 1000) return (Math.round(m / 10f) * 10) + " metros";
        return String.format(new Locale("es", "CL"), "%.1f kilómetros", m / 1000f);
    }

    /** Lo que Jueves dice en voz alta. Prefiere uno abierto si está casi igual de cerca. */
    static String summary(Area area, Need need) {
        Place p = best(area);
        if (p == null) {
            return "No encontré " + (need == ALL ? "tiendas" : need.label.toLowerCase(Locale.ROOT))
                    + " registradas en OpenStreetMap cerca de ti. Te muestro el mapa igual.";
        }
        StringBuilder s = new StringBuilder();
        String what = need == ALL ? "Lo más cerca es " : "Lo más cerca que tengo es ";
        s.append(what).append(p.name);
        if (!p.name.equals(p.kind)) s.append(", ").append(p.kind.toLowerCase(Locale.ROOT));
        s.append(", a ").append(distance(p.dist)).append(" hacia el ").append(direction(p.bearing)).append(". ");
        if (Boolean.TRUE.equals(p.open)) s.append("Está ").append(p.hoursText.substring(0, 1).toLowerCase(Locale.ROOT))
                .append(p.hoursText.substring(1)).append(". ");
        else if (Boolean.FALSE.equals(p.open)) s.append("Ojo, ahora está cerrado. ");
        int more = area.places.size() - 1;
        if (more == 1) s.append("Hay otro lugar más en el mapa.");
        else if (more > 1) s.append("Hay ").append(more).append(" lugares más en el mapa.");
        return s.toString().trim();
    }

    /** El mejor lugar: el más cercano, salvo que uno abierto quede a menos del doble de distancia. */
    static Place best(Area area) {
        if (area.places.isEmpty()) return null;
        Place nearest = area.places.get(0);
        if (!Boolean.FALSE.equals(nearest.open)) return nearest;
        for (Place p : area.places) {
            if (Boolean.TRUE.equals(p.open) && p.dist < nearest.dist * 2 + 150) return p;
        }
        return nearest;
    }

    // ------------------------------------------------------------ red y caché

    private static final String[] SERVERS = {
            "https://overpass-api.de/api/interpreter",
            "https://overpass.private.coffee/api/interpreter",
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
    };
    /** El buscador de direcciones de OpenStreetMap: respaldo si ningún Overpass responde (solo lugares). */
    private static final String NOMINATIM = "https://nominatim.openstreetmap.org/search";
    /** Tope de la búsqueda en Overpass: el mapa nunca se queda pegado en «Buscando…». */
    private static final long DEADLINE = 30_000;
    /** Si a los 7 segundos nadie respondió, se pide también la búsqueda liviana. */
    private static final long LIGHT_AFTER = 7_000;
    private static final String AGENT = "Jueves-asistente/5 (app personal de Android)";

    /** Por qué falló la última búsqueda, en palabras simples. Null si no falló. */
    static volatile String lastError;

    /**
     * Busca en OpenStreetMap. Usa la búsqueda anterior si fue cerca y hace poco.
     *
     * Pregunta a los cuatro servidores de Overpass a la vez y se queda con el primero que
     * responde bien (antes era uno tras otro, y si el primero estaba lento se acababa el tiempo).
     * Si nadie responde, prueba con Nominatim, que da los lugares aunque sin calles ni edificios.
     */
    static Area fetch(Context ctx, double lat, double lon, Need need) throws Exception {
        lastError = null;
        File cache = new File(ctx.getCacheDir(), "lugares.json");
        String key = need.label;
        Area old = null;
        try {
            if (cache.exists()) {
                JSONObject saved = new JSONObject(read(cache));
                double dLat = (saved.getDouble("lat") - lat) * 110540, dLon = (saved.getDouble("lon") - lon) * 111320
                        * Math.cos(Math.toRadians(lat));
                if (key.equals(saved.optString("need")) && Math.hypot(dLat, dLon) < 120) {
                    Area a = parse(saved.getString("data"), saved.getDouble("lat"), saved.getDouble("lon"), need,
                            Calendar.getInstance());
                    if (System.currentTimeMillis() - cache.lastModified() < 30 * 60 * 1000) return a;
                    old = a;
                }
            }
        } catch (Exception ignored) {
        }
        final LinkedBlockingQueue<Object[]> answers = new LinkedBlockingQueue<>();
        String full = "data=" + URLEncoder.encode(query(lat, lon, need), "UTF-8");
        String light = "data=" + URLEncoder.encode(lightQuery(lat, lon, need), "UTF-8");
        long start = System.currentTimeMillis(), end = start + DEADLINE;
        int launched = 0, finished = 0;
        for (String server : SERVERS) {
            ask(server, full, 20000, false, answers);
            launched++;
        }
        boolean lightSent = false;
        Exception last = null;
        while (true) {
            long now = System.currentTimeMillis();
            if (!lightSent && (now - start >= LIGHT_AFTER || finished == launched)) {
                for (String server : SERVERS) {
                    ask(server, light, 15000, true, answers);
                    launched++;
                }
                lightSent = true;
            }
            if (now >= end || (lightSent && finished == launched)) break;
            long wait = (lightSent ? end : Math.min(end, start + LIGHT_AFTER)) - now;
            Object[] r = answers.poll(Math.max(1, wait), TimeUnit.MILLISECONDS);
            if (r == null) continue;
            finished++;
            if (r[0] instanceof Exception) {
                last = (Exception) r[0];
                continue;
            }
            String json = (String) r[0];
            boolean isLight = (Boolean) r[1];
            try {
                Area area = parse(checked(json), lat, lon, need, Calendar.getInstance());
                if (!isLight || area.places.size() > 0 || old == null) {
                    save(cache, lat, lon, key, json);
                    return area;
                }
            } catch (Exception e) {
                last = e;
            }
        }
        // Ningún Overpass respondió: los lugares por Nominatim, sin calles ni edificios.
        try {
            String json = nominatim(lat, lon, need);
            Area area = parse(json, lat, lon, need, Calendar.getInstance());
            if (area.places.size() > 0 || old == null) return area;
        } catch (Exception e) {
            if (last == null) last = e;
        }
        if (old != null) return old;   // mejor el mapa de hace un rato que nada
        lastError = explain(last);
        throw last != null ? last : new Exception("sin respuesta");
    }

    /** Lanza una consulta en su propio hilo y deja la respuesta (o el error) en la cola. */
    private static void ask(String server, String body, int timeout, boolean light, LinkedBlockingQueue<Object[]> to) {
        Thread t = new Thread(() -> {
            Object[] r;
            try {
                r = new Object[]{post(server, body, timeout), light};
            } catch (Throwable e) {
                r = new Object[]{e instanceof Exception ? e : new Exception(e), light};
            }
            to.offer(r);
        }, "jueves-mapa");
        t.setDaemon(true);
        t.start();
    }

    /** Overpass a veces responde 200 con un error dentro («runtime error», «rate_limited») y sin datos. */
    static String checked(String json) throws Exception {
        String head = json.length() > 600 ? json.substring(0, 600) : json;
        if (!head.trim().startsWith("{")) throw new Exception("Overpass no respondió con datos");
        JSONObject o = new JSONObject(json);
        JSONArray els = o.optJSONArray("elements");
        String remark = o.optString("remark", "");
        if ((els == null || els.length() == 0) && remark.toLowerCase(Locale.ROOT).contains("error")) {
            throw new Exception("Overpass: " + remark);
        }
        return json;
    }

    private static void save(File cache, double lat, double lon, String key, String json) {
        try {
            JSONObject save = new JSONObject();
            save.put("lat", lat);
            save.put("lon", lon);
            save.put("need", key);
            save.put("data", json);
            write(cache, save.toString());
        } catch (Exception ignored) {
        }
    }

    /** El error en palabras simples, para mostrarlo bajo el aviso. */
    static String explain(Throwable e) {
        if (e == null) return "no llegó ninguna respuesta";
        String m = String.valueOf(e.getMessage());
        if (e instanceof java.net.SocketTimeoutException) return "los servidores tardaron demasiado";
        if (e instanceof java.net.UnknownHostException) return "no encontré los servidores, ¿hay internet?";
        if (e instanceof javax.net.ssl.SSLException) return "falló la conexión segura con el servidor";
        if (e instanceof java.net.ConnectException) return "el servidor no aceptó la conexión";
        if (m.contains("429")) return "los servidores están muy ocupados (429)";
        if (m.contains("504") || m.contains("503") || m.contains("502")) return "los servidores están saturados";
        if (m.startsWith("Overpass")) return m.length() > 80 ? m.substring(0, 80) + "…" : m;
        return e.getClass().getSimpleName();
    }

    /** Cómo buscar cada necesidad en Nominatim (sus «frases especiales» en inglés). */
    static String phrase(Need need) {
        switch (need.label) {
            case "Farmacia": return "pharmacy";
            case "Supermercado": return "supermarket";
            case "Almacén": return "convenience store";
            case "Panadería": return "bakery";
            case "Ferretería": return "hardware store";
            case "Bencinera": return "fuel";
            case "Cajero": return "atm";
            case "Comida": return "restaurant";
            case "Verdulería": return "greengrocer";
            case "Carnicería": return "butcher";
            case "Botillería": return "off licence";
            case "Librería": return "stationery shop";
            case "Mascotas": return "pet shop";
            case "Tecnología": return "mobile phone shop";
            case "Ropa": return "clothes shop";
            case "Peluquería": return "hairdresser";
            case "Salud": return "clinic";
            case "Lavandería": return "laundry";
            default: return "supermarket";
        }
    }

    /** Busca en Nominatim y lo devuelve con la misma forma que Overpass, para leerlo igual. */
    static String nominatim(double lat, double lon, Need need) throws Exception {
        double r = searchRadius(need);
        double dLat = r / 110540.0, dLon = r / (111320.0 * Math.cos(Math.toRadians(lat)));
        String url = NOMINATIM + "?format=jsonv2&limit=40&bounded=1&extratags=1&addressdetails=1&accept-language=es"
                + "&q=" + URLEncoder.encode(phrase(need), "UTF-8")
                + String.format(Locale.US, "&viewbox=%.6f,%.6f,%.6f,%.6f", lon - dLon, lat + dLat, lon + dLon, lat - dLat);
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(12000);
        c.setRequestProperty("User-Agent", AGENT);
        c.setRequestProperty("Accept", "application/json");
        String text;
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("Nominatim respondió " + code);
            try (InputStream in = c.getInputStream()) {
                text = readAll(in);
            }
        } finally {
            c.disconnect();
        }
        JSONArray found = new JSONArray(text);
        JSONArray els = new JSONArray();
        for (int i = 0; i < found.length(); i++) {
            JSONObject f = found.getJSONObject(i);
            JSONObject tags = new JSONObject();
            String cat = f.optString("category", ""), type = f.optString("type", "");
            if (!cat.isEmpty() && !type.isEmpty()) tags.put(cat, type);
            String nm = f.optString("name", "");
            if (!nm.isEmpty()) tags.put("name", nm);
            JSONObject ad = f.optJSONObject("address");
            if (ad != null) {
                if (ad.has("road")) tags.put("addr:street", ad.optString("road"));
                if (ad.has("house_number")) tags.put("addr:housenumber", ad.optString("house_number"));
            }
            JSONObject ex = f.optJSONObject("extratags");
            if (ex != null) {
                for (String k : new String[]{"opening_hours", "phone", "contact:phone", "website", "brand"}) {
                    if (ex.has(k)) tags.put(k, ex.optString(k));
                }
            }
            JSONObject el = new JSONObject();
            el.put("type", f.optString("osm_type", "node"));
            el.put("id", f.optLong("osm_id", i));
            el.put("lat", Double.parseDouble(f.optString("lat", "0")));
            el.put("lon", Double.parseDouble(f.optString("lon", "0")));
            el.put("tags", tags);
            els.put(el);
        }
        return new JSONObject().put("elements", els).toString();
    }

    /** Búsqueda liviana: solo los lugares y las calles principales (sin edificios). */
    static String lightQuery(double lat, double lon, Need need) {
        String at = String.format(Locale.US, "%.6f,%.6f", lat, lon);
        StringBuilder q = new StringBuilder("[out:json][timeout:12];(");
        for (String tag : need.tags) {
            q.append("nwr").append(tag).append("(around:").append(searchRadius(need)).append(',').append(at).append(");");
        }
        q.append(");out tags center 80;");
        q.append("way[highway~\"^(primary|secondary|tertiary|residential|unclassified|trunk)$\"](around:350,")
                .append(at).append(");out tags geom 120;");
        return q.toString();
    }

    private static String post(String server, String body, int timeout) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(server).openConnection();
        c.setConnectTimeout(Math.min(8000, timeout));
        c.setReadTimeout(timeout);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("User-Agent", AGENT);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        try (OutputStream out = c.getOutputStream()) {
            out.write(body.getBytes("UTF-8"));
        }
        int code = c.getResponseCode();
        if (code != 200) throw new Exception("Overpass respondió " + code);
        try (InputStream in = c.getInputStream()) {
            return readAll(in);
        } finally {
            c.disconnect();
        }
    }

    private static String read(File f) throws Exception {
        try (InputStream in = new FileInputStream(f)) {
            return readAll(in);
        }
    }

    private static void write(File f, String s) throws Exception {
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(s.getBytes("UTF-8"));
        }
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        int n;
        while ((n = in.read(b)) > 0) buf.write(b, 0, n);
        return buf.toString("UTF-8");
    }
}
