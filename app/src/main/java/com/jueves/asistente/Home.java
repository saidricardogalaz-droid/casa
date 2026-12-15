package com.jueves.asistente;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mi casa: tus ampolletas y enchufes Tuya / Smart Life.
 * Guarda la lista en el teléfono y entiende órdenes como "apaga la luz del
 * living", "pon la luz en azul" o "luz al 30".
 */
final class Home {

    private Home() {
    }

    /** Un equipo de la casa. */
    static final class Device {
        String id, name, key = "", ip = "", version = "3.3", category = "";
        // marca: "tuya" (Tuya / Smart Life) o una de Lights: hue, wiz, yeelight, govee, shelly
        String brand = "tuya";
        // datos propios de cada marca (usuario del puente Hue, tipo de Shelly, si tiene blanco cálido/frío…)
        JSONObject extra = new JSONObject();
        boolean online = true;
        // código de la función -> número (dp) para hablarle por el wifi
        JSONObject dps = new JSONObject();
        // rangos: código -> {min, max}
        JSONObject ranges = new JSONObject();
        // último estado conocido
        boolean on;
        int brightPct = 100;

        boolean tuya() {
            return brand.equals("tuya");
        }

        boolean isLight() {
            if (!tuya()) return !category.equals("plug");
            return category.equals("dj") || category.equals("dd") || category.equals("xdd") || category.equals("fwd")
                    || category.equals("dc") || has("switch_led");
        }

        boolean isPlug() {
            return !isLight();
        }

        boolean has(String code) {
            return dps.has(code);
        }

        String switchCode() {
            if (!tuya()) return "on";
            for (String c : new String[]{"switch_led", "switch_1", "switch", "led_switch"}) if (has(c)) return c;
            return isLight() ? "switch_led" : "switch_1";
        }

        String brightCode() {
            if (!tuya()) return isLight() ? "bright" : null;
            for (String c : new String[]{"bright_value_v2", "bright_value", "bright_value_1"}) if (has(c)) return c;
            return null;
        }

        String colourCode() {
            if (!tuya()) return category.equals("color") ? "hsv" : null;
            for (String c : new String[]{"colour_data_v2", "colour_data"}) if (has(c)) return c;
            return null;
        }

        String tempCode() {
            if (!tuya()) return extra.optBoolean("ct") ? "ct" : null;
            for (String c : new String[]{"temp_value_v2", "temp_value"}) if (has(c)) return c;
            return null;
        }

        int min(String code, int def) {
            JSONObject r = ranges.optJSONObject(code);
            return r == null ? def : r.optInt("min", def);
        }

        int max(String code, int def) {
            JSONObject r = ranges.optJSONObject(code);
            return r == null ? def : r.optInt("max", def);
        }

        boolean local() {
            if (!tuya()) return !ip.isEmpty();
            return !key.isEmpty() && !ip.isEmpty();
        }

        JSONObject toJson() throws Exception {
            JSONObject j = new JSONObject();
            j.put("id", id).put("name", name).put("key", key).put("ip", ip).put("version", version)
                    .put("category", category).put("dps", dps).put("ranges", ranges).put("on", on)
                    .put("bright", brightPct).put("online", online).put("brand", brand).put("extra", extra);
            return j;
        }

        static Device fromJson(JSONObject j) {
            Device d = new Device();
            d.id = j.optString("id");
            d.name = j.optString("name", "Equipo");
            d.key = j.optString("key", "");
            d.ip = j.optString("ip", "");
            d.version = j.optString("version", "3.3");
            d.category = j.optString("category", "");
            JSONObject x = j.optJSONObject("dps");
            if (x != null) d.dps = x;
            x = j.optJSONObject("ranges");
            if (x != null) d.ranges = x;
            d.on = j.optBoolean("on");
            d.brightPct = j.optInt("bright", 100);
            d.online = j.optBoolean("online", true);
            d.brand = j.optString("brand", "tuya");
            x = j.optJSONObject("extra");
            if (x != null) d.extra = x;
            return d;
        }
    }

    // ------------------------------------------------------------ lista guardada

    static synchronized List<Device> list(Context c) {
        List<Device> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Prefs.get(c, Prefs.KEY_HOME, "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Device.fromJson(a.getJSONObject(i)));
        } catch (Exception ignored) {
        }
        return out;
    }

    static synchronized void save(Context c, List<Device> list) {
        JSONArray a = new JSONArray();
        for (Device d : list) {
            try {
                a.put(d.toJson());
            } catch (Exception ignored) {
            }
        }
        Prefs.set(c, Prefs.KEY_HOME, a.toString());
    }

    static synchronized void remove(Context c, String id) {
        List<Device> all = list(c);
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).id.equals(id)) all.remove(i);
        save(c, all);
    }

    static synchronized void update(Context c, Device d) {
        List<Device> all = list(c);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(d.id)) all.set(i, d);
        }
        save(c, all);
    }

    static boolean hasCloud(Context c) {
        return !Prefs.get(c, Prefs.KEY_TUYA_ID, "").isEmpty() && !Prefs.get(c, Prefs.KEY_TUYA_SECRET, "").isEmpty();
    }

    static TuyaCloud cloud(Context c) {
        return new TuyaCloud(Prefs.get(c, Prefs.KEY_TUYA_REGION, "us"), Prefs.get(c, Prefs.KEY_TUYA_ID, ""),
                Prefs.get(c, Prefs.KEY_TUYA_SECRET, ""));
    }

    /**
     * Baja tus equipos desde Tuya (nombre, tipo, clave local y qué número
     * tiene cada función) y después busca en el wifi en qué dirección está cada uno.
     */
    static int importAll(Context c) throws Exception {
        TuyaCloud cloud = cloud(c);
        List<JSONObject> raw = cloud.devices();
        List<Device> old = list(c);
        List<Device> out = new ArrayList<>();
        for (JSONObject r : raw) {
            Device d = new Device();
            d.id = r.optString("id");
            d.name = r.optString("name", "Equipo").trim();
            d.key = r.optString("local_key", "");
            d.category = r.optString("category", "");
            d.online = r.optBoolean("online", true);
            // las que son solo Bluetooth se reconocen por este número
            if (!r.optString("uuid", "").isEmpty()) d.extra.put("uuid", r.optString("uuid"));
            for (Device o : old) {
                if (o.id.equals(d.id)) {
                    d.ip = o.ip;
                    d.version = o.version;
                    d.on = o.on;
                    d.brightPct = o.brightPct;
                    // dónde la encontré por Bluetooth la última vez
                    if (!o.extra.optString("mac", "").isEmpty()) {
                        try {
                            d.extra.put("mac", o.extra.optString("mac"));
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
            try {
                JSONObject spec = cloud.specifications(d.id);
                mapSpecs(d, spec.optJSONArray("functions"));
                mapSpecs(d, spec.optJSONArray("status"));
            } catch (Exception e) {
                // sin el mapa igual se puede usar por internet
            }
            JSONArray status = r.optJSONArray("status");
            if (status != null) readStatus(d, status);
            out.add(d);
        }
        // las luces de otras marcas se quedan como estaban
        for (Device o : old) if (!o.tuya()) out.add(o);
        // dónde está cada uno en tu wifi
        for (TuyaLocal.Found f : TuyaLocal.scan(6000)) {
            for (Device d : out) {
                if (d.id.equals(f.id)) {
                    d.ip = f.ip;
                    d.version = f.version;
                }
            }
        }
        save(c, out);
        return out.size();
    }

    static void mapSpecs(Device d, JSONArray a) throws Exception {
        if (a == null) return;
        for (int i = 0; i < a.length(); i++) {
            JSONObject f = a.getJSONObject(i);
            String code = f.optString("code");
            if (code.isEmpty() || d.dps.has(code)) continue;
            d.dps.put(code, String.valueOf(f.opt("dp_id")));
            // tipo y lista de opciones: para hablarle por Bluetooth hay que mandar cada valor con su tipo
            String type = f.optString("type", "");
            if (!type.isEmpty()) {
                JSONObject types = d.extra.optJSONObject("types");
                if (types == null) d.extra.put("types", types = new JSONObject());
                types.put(code, type);
            }
            String values = f.optString("values", "");
            if (values.startsWith("{")) {
                try {
                    JSONObject v = new JSONObject(values);
                    if (v.has("min") && v.has("max")) {
                        d.ranges.put(code, new JSONObject().put("min", v.getInt("min")).put("max", v.getInt("max")));
                    }
                    if (v.optJSONArray("range") != null) {
                        JSONObject enums = d.extra.optJSONObject("enums");
                        if (enums == null) d.extra.put("enums", enums = new JSONObject());
                        enums.put(code, v.getJSONArray("range"));
                    }
                } catch (Exception ignored) {
                }
            }
        }
    }

    static void readStatus(Device d, JSONArray status) {
        for (int i = 0; i < status.length(); i++) {
            JSONObject s = status.optJSONObject(i);
            if (s == null) continue;
            String code = s.optString("code");
            if (code.equals(d.switchCode())) d.on = s.optBoolean("value");
            if (code.equals(d.brightCode())) {
                int min = d.min(code, 10), max = d.max(code, 1000);
                d.brightPct = Math.round(100f * (s.optInt("value", max) - min) / Math.max(1, max - min));
            }
        }
    }

    // ------------------------------------------------------------ mandar órdenes

    /** Una orden para un equipo: qué cambiar, con códigos y valores de Tuya. */
    static final class Order {
        final JSONObject codes = new JSONObject();   // código -> valor (como en la nube)

        Order put(String code, Object v) {
            try {
                codes.put(code, v);
            } catch (Exception ignored) {
            }
            return this;
        }
    }

    static Order power(Device d, boolean on) {
        return new Order().put(d.switchCode(), on);
    }

    static Order brightness(Device d, int pct) {
        if (!d.tuya()) return new Order().put("on", true).put("bright", Math.max(1, Math.min(100, pct)));
        String b = d.brightCode();
        Order o = new Order().put(d.switchCode(), true);
        if (b == null) return o;
        int min = d.min(b, b.endsWith("v2") ? 10 : 25), max = d.max(b, b.endsWith("v2") ? 1000 : 255);
        int v = min + Math.round((max - min) * Math.max(1, Math.min(100, pct)) / 100f);
        if (d.has("work_mode")) o.put("work_mode", "white");
        return o.put(b, v);
    }

    /** Color por tono (0-360) y saturación (0-100). */
    static Order colour(Device d, int hue, int sat) {
        if (!d.tuya()) {
            Order o = new Order().put("on", true);
            try {
                o.put("hsv", new JSONObject().put("h", hue).put("s", sat));
            } catch (Exception ignored) {
            }
            return o;
        }
        String cc = d.colourCode();
        Order o = new Order().put(d.switchCode(), true);
        if (cc == null) return o;
        if (d.has("work_mode")) o.put("work_mode", "colour");
        boolean v2 = cc.endsWith("v2");
        try {
            int max = v2 ? 1000 : 255;
            int bright = Math.max(max / 10, Math.round(max * d.brightPct / 100f));
            JSONObject hsv = new JSONObject().put("h", hue).put("s", Math.round(max * sat / 100f)).put("v", bright);
            o.put(cc, hsv);
        } catch (Exception ignored) {
        }
        return o;
    }

    /** Blanco: 0 es lo más cálido, 100 lo más frío. */
    static Order white(Device d, int coldPct) {
        if (!d.tuya()) return new Order().put("on", true).put("ct", Math.max(0, Math.min(100, coldPct)));
        String tc = d.tempCode();
        Order o = new Order().put(d.switchCode(), true);
        if (d.has("work_mode")) o.put("work_mode", "white");
        if (tc == null) return o;
        int min = d.min(tc, 0), max = d.max(tc, tc.endsWith("v2") ? 1000 : 255);
        return o.put(tc, min + Math.round((max - min) * coldPct / 100f));
    }

    /** Pasa un valor de la nube al formato que espera el equipo por el wifi. */
    static Object localValue(String code, Object v) {
        if (!(v instanceof JSONObject)) return v;
        JSONObject hsv = (JSONObject) v;
        int h = hsv.optInt("h"), s = hsv.optInt("s"), val = hsv.optInt("v");
        if (code.equals("colour_data_v2")) return String.format(Locale.ROOT, "%04x%04x%04x", h, s, val);
        // formato viejo: rrggbb0hhhssvv
        int[] rgb = hsvToRgb(h, s / 255f, val / 255f);
        return String.format(Locale.ROOT, "%02x%02x%02x0%03x%02x%02x", rgb[0], rgb[1], rgb[2], h, s, val);
    }

    static int[] hsvToRgb(float h, float s, float v) {
        float c = v * s, x = c * (1 - Math.abs((h / 60f) % 2 - 1)), m = v - c;
        float r, g, b;
        if (h < 60) { r = c; g = x; b = 0; }
        else if (h < 120) { r = x; g = c; b = 0; }
        else if (h < 180) { r = 0; g = c; b = x; }
        else if (h < 240) { r = 0; g = x; b = c; }
        else if (h < 300) { r = x; g = 0; b = c; }
        else { r = c; g = 0; b = x; }
        return new int[]{Math.round((r + m) * 255), Math.round((g + m) * 255), Math.round((b + m) * 255)};
    }

    /**
     * Manda la orden: primero por el wifi (rápido y sin internet), y si no
     * responde, por internet con la API de Tuya. Devuelve null si salió bien, o el problema.
     */
    static String apply(Context c, Device d, Order o) {
        if (!d.tuya()) {
            String err = Lights.apply(d, o);
            if (err == null) remember(c, d, o);
            return err;
        }
        String localError = null;
        if (d.local() && d.dps.length() > 0) {
            try {
                JSONObject dps = new JSONObject();
                Iterator<String> it = o.codes.keys();
                while (it.hasNext()) {
                    String code = it.next();
                    String dp = d.dps.optString(code, "");
                    if (dp.isEmpty() || dp.equals("null")) continue;
                    dps.put(dp, localValue(code, o.codes.get(code)));
                }
                if (dps.length() > 0) {
                    TuyaLocal.set(new TuyaLocal.Target(d.id, d.key, d.ip, d.version), dps);
                    remember(c, d, o);
                    return null;
                }
            } catch (Exception e) {
                localError = "no respondió por el wifi";
            }
        }
        // solo Bluetooth (sin wifi ni gateway): la nube la ve desconectada, así que le hablo directo
        String bleError = null;
        if (bluetoothOnly(d)) {
            bleError = TuyaBle.send(c, d, o.codes);
            if (bleError == null) {
                remember(c, d, o);
                return null;
            }
            update(c, d);
        }
        if (hasCloud(c) && bleError == null) {
            try {
                JSONArray cmds = new JSONArray();
                Iterator<String> it = o.codes.keys();
                while (it.hasNext()) {
                    String code = it.next();
                    cmds.put(new JSONObject().put("code", code).put("value", o.codes.get(code)));
                }
                cloud(c).send(d.id, cmds);
                remember(c, d, o);
                return null;
            } catch (Exception e) {
                return e.getMessage();
            }
        }
        if (bleError != null) return TuyaBle.explain(bleError);
        return localError != null ? localError : "no sé cómo hablarle todavía";
    }

    /** Equipo Tuya que solo tiene Bluetooth: tiene número Bluetooth, no está en el wifi y la nube no lo ve. */
    static boolean bluetoothOnly(Device d) {
        return d.tuya() && !d.extra.optString("uuid", "").isEmpty() && d.ip.isEmpty() && !d.online;
    }

    private static void remember(Context c, Device d, Order o) {
        Object sw = o.codes.opt(d.switchCode());
        if (sw instanceof Boolean) d.on = (Boolean) sw;
        String b = d.brightCode();
        if (!d.tuya()) {
            if (o.codes.has("bright")) d.brightPct = o.codes.optInt("bright", d.brightPct);
        } else if (b != null && o.codes.has(b)) {
            int min = d.min(b, 10), max = d.max(b, 1000);
            d.brightPct = Math.round(100f * (o.codes.optInt(b) - min) / Math.max(1, max - min));
        }
        update(c, d);
    }

    // ------------------------------------------------------------ voz

    private static final Pattern ON = Pattern.compile("\\b(prende|prendeme|prender|enciende|encender|enciendeme|activa)\\b");
    private static final Pattern OFF = Pattern.compile("\\b(apaga|apagame|apagar|desactiva)\\b");
    private static final Pattern THING = Pattern.compile("\\b(luz|luces|ampolleta|ampolletas|foco|focos|lampara|lamparas|enchufe|enchufes|ventilador|tele|todo|todas|todos)\\b");
    private static final Pattern PCT = Pattern.compile("\\b(\\d{1,3})\\s*(%|por ciento|porciento)?");
    private static final String[][] COLOURS = {
            {"roj", "0"}, {"naranj", "30"}, {"amarill", "55"}, {"verde", "120"}, {"celeste", "195"},
            {"azul", "230"}, {"morad", "275"}, {"violeta", "275"}, {"lila", "285"}, {"rosad", "330"}, {"rosa", "330"},
            {"fucsia", "310"}, {"calipso", "180"}, {"turquesa", "175"},
    };

    /**
     * Si el texto es una orden para la casa, devuelve {acción, nombre, valor}.
     * acción: on, off, bright, up, down, colour, warm, cold, list.
     */
    static String[] ask(String t) {
        if (t.contains("linterna") || t.contains("flash") || t.contains("pantalla") || t.contains("bluetooth")
                || t.contains("wifi") || t.contains("datos")) return null;
        // «recuérdame pagar la luz», «anota la cuenta de la luz»: no es una orden para la casa.
        if (t.matches("^(oye )?(recuerdame|recordarme|avisame|anota|apunta|agenda|agendame|agrega|pon en la lista)\\b.*")
                || t.matches(".*\\b(pagar|paga|pague|cuenta|boleta|recibo|corte|cortaron|cortan|se corto) (de )?la luz\\b.*")) return null;
        boolean thing = THING.matcher(t).find();
        if (t.matches(".*\\b(que|cuales) (equipos|luces|ampolletas|enchufes) (tengo|hay)\\b.*")
                || t.matches(".*\\bmi casa\\b.*") && t.matches(".*\\b(abre|muestra|muestrame|ver)\\b.*")) {
            return new String[]{"list", "", ""};
        }
        if (!thing) return null;
        String name = target(t);
        if (OFF.matcher(t).find()) return new String[]{"off", name, ""};
        Matcher m = PCT.matcher(t);
        boolean light = t.contains("luz") || t.contains("luces") || t.contains("ampolleta") || t.contains("foco") || t.contains("lampara");
        if (light) {
            for (String[] c : COLOURS) if (t.contains(c[0])) return new String[]{"colour", name, c[1]};
            if (t.contains("blanc") && !t.contains("calid") && !t.contains("fri")) return new String[]{"cold", name, "60"};
            if (t.contains("calid") || t.contains("amarillent") || t.contains("tenue")) return new String[]{"warm", name, "0"};
            if (t.contains("fria") || t.contains("frio")) return new String[]{"cold", name, "100"};
            if (t.matches(".*\\b(baja|bajale|menos|mas baja|bajita)\\b.*")) return new String[]{"down", name, ""};
            if (t.matches(".*\\b(sube|subele|mas fuerte|mas alta|aumenta)\\b.*")) return new String[]{"up", name, ""};
            if (t.matches(".*\\b(al maximo|a full|a tope)\\b.*")) return new String[]{"bright", name, "100"};
            if (t.matches(".*\\b(al minimo)\\b.*")) return new String[]{"bright", name, "5"};
            if (m.find() && (t.contains(" al ") || t.contains(" a ") || t.contains("%") || t.contains("ciento"))) {
                return new String[]{"bright", name, m.group(1)};
            }
        }
        if (ON.matcher(t).find()) return new String[]{"on", name, ""};
        return null;
    }

    /** "la luz del living" -> "living"; "la luz" -> "". */
    static String target(String t) {
        Matcher m = Pattern.compile("\\b(?:luz|luces|ampolleta|foco|lampara|enchufe)\\s+(?:del|de la|de los|de las|de mi|de el|de)\\s+([a-z0-9 ]+)").matcher(t);
        if (m.find()) {
            String n = m.group(1).replaceAll("\\b(en|al|a|con|por favor|porfa|color)\\b.*$", "").trim();
            return n;
        }
        if (t.matches(".*\\b(todo|todas|todos|las luces|todas las luces)\\b.*")) return "*";
        if (t.contains("enchufe")) return "enchufe";
        if (t.contains("ventilador")) return "ventilador";
        if (t.contains("tele")) return "tele";
        return "";
    }

    /** Qué equipos calzan con el nombre que dijiste. */
    static List<Device> pick(List<Device> all, String name, boolean lightWords) {
        List<Device> out = new ArrayList<>();
        if (name.equals("*")) {
            out.addAll(all);
            return out;
        }
        if (name.equals("enchufe")) {
            for (Device d : all) if (d.isPlug()) out.add(d);
            return out;
        }
        if (!name.isEmpty()) {
            for (Device d : all) if (TextTools.norm(d.name).contains(name)) out.add(d);
            if (out.isEmpty()) {
                for (Device d : all) {
                    for (String w : name.split(" ")) {
                        if (w.length() >= 4 && TextTools.norm(d.name).contains(w)) {
                            out.add(d);
                            break;
                        }
                    }
                }
            }
            return out;
        }
        for (Device d : all) if (!lightWords || d.isLight()) out.add(d);
        return out;
    }

    private static final String[] COLOUR_WORDS = {"rojo", "naranjo", "amarillo", "verde", "celeste", "azul",
            "morado", "violeta", "lila", "rosado", "rosado", "fucsia", "calipso", "turquesa"};

    static String colourName(int hue) {
        for (int i = 0; i < COLOURS.length; i++) if (Integer.parseInt(COLOURS[i][1]) == hue) return COLOUR_WORDS[i];
        return "ese color";
    }
}
