package com.jueves.asistente;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Luces y enchufes de otras marcas, además de Tuya / Smart Life. Todas se
 * manejan directo por el wifi de la casa, sin cuentas ni claves:
 *
 * - Philips Hue: por su puente (hay que apretar el botón del puente una vez).
 * - WiZ (también Philips WiZ): por UDP, puerto 38899.
 * - Yeelight: por TCP, puerto 55443 (hay que activar «Control LAN» en su app).
 * - Govee: por UDP, puertos 4001 a 4003 (hay que activar «LAN Control» en su app).
 * - Shelly: por HTTP, sus enchufes, relés, dimmers y ampolletas.
 *
 * Nada de esto pasa por internet: los mensajes van solo a equipos de tu wifi.
 */
final class Lights {

    private Lights() {
    }

    static final String[] BRANDS = {"Philips Hue", "WiZ", "Yeelight", "Govee", "Shelly"};

    /** Un puente Hue que todavía no le da permiso a Jueves. */
    static final class Bridge {
        final String ip, id, name;

        Bridge(String ip, String id, String name) {
            this.ip = ip;
            this.id = id;
            this.name = name;
        }
    }

    /** Lo que encontró una búsqueda. */
    static final class Scan {
        final List<Home.Device> devices = Collections.synchronizedList(new ArrayList<>());
        final List<Bridge> bridges = Collections.synchronizedList(new ArrayList<>());
    }

    interface Progress {
        void step(String text);
    }

    // ------------------------------------------------------------ buscar

    /** Busca en el wifi luces de todas las marcas a la vez. Tarda unos segundos. */
    static Scan scan(Context c, Progress p) {
        Scan out = new Scan();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        pool.execute(() -> safe(() -> scanWiz(out)));
        pool.execute(() -> safe(() -> scanYeelight(out)));
        pool.execute(() -> safe(() -> scanGovee(out)));
        pool.execute(() -> safe(() -> scanHttp(c, out, p)));
        pool.shutdown();
        try {
            pool.awaitTermination(25, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
        // Hue: si ya hay permiso guardado, trae sus luces de una vez
        for (Bridge b : new ArrayList<>(out.bridges)) {
            String user = Prefs.get(c, hueKey(b.id), "");
            if (user.isEmpty()) continue;
            try {
                out.devices.addAll(hueLights(b, user));
                out.bridges.remove(b);
            } catch (Exception e) {
                // el permiso ya no sirve (se reseteó el puente): hay que apretar el botón otra vez
                Prefs.set(c, hueKey(b.id), "");
            }
        }
        return out;
    }

    private interface Job {
        void run() throws Exception;
    }

    private static void safe(Job j) {
        try {
            j.run();
        } catch (Exception ignored) {
        }
    }

    /** Junta lo encontrado con lo que ya estaba guardado: no duplica y no pierde el nombre ni el estado. */
    static int merge(Context c, List<Home.Device> found) {
        List<Home.Device> all = Home.list(c);
        int added = 0;
        for (Home.Device f : found) {
            Home.Device same = null;
            for (Home.Device d : all) if (d.id.equals(f.id)) same = d;
            if (same == null) {
                all.add(f);
                added++;
            } else {
                same.ip = f.ip;
                same.extra = f.extra;
                same.category = f.category;
                same.online = true;
            }
        }
        Home.save(c, all);
        return added;
    }

    private static Home.Device device(String brand, String id, String name, String ip, String category) {
        Home.Device d = new Home.Device();
        d.brand = brand;
        d.id = brand + ":" + id;
        d.name = name;
        d.ip = ip;
        d.category = category;
        return d;
    }

    // ------------------------------------------------------------ WiZ

    private static void scanWiz(Scan out) throws Exception {
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            s.setSoTimeout(500);
            byte[] ask = "{\"method\":\"getPilot\",\"params\":{}}".getBytes(StandardCharsets.UTF_8);
            List<String> seen = new ArrayList<>();
            long end = System.currentTimeMillis() + 3500;
            int sent = 0;
            byte[] buf = new byte[1024];
            while (System.currentTimeMillis() < end) {
                if (sent < 3) {
                    s.send(new DatagramPacket(ask, ask.length, InetAddress.getByName("255.255.255.255"), 38899));
                    sent++;
                }
                DatagramPacket r = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(r);
                } catch (SocketTimeoutException e) {
                    continue;
                }
                String ip = r.getAddress().getHostAddress();
                if (seen.contains(ip)) continue;
                seen.add(ip);
                JSONObject res = new JSONObject(new String(r.getData(), 0, r.getLength(), StandardCharsets.UTF_8))
                        .optJSONObject("result");
                if (res == null) continue;
                String mac = res.optString("mac", ip);
                String module = "";
                try {
                    JSONObject cfg = new JSONObject(udp(ip, 38899,
                            "{\"method\":\"getSystemConfig\",\"params\":{}}", 800)).optJSONObject("result");
                    if (cfg != null) module = cfg.optString("moduleName", "").toUpperCase(Locale.ROOT);
                } catch (Exception ignored) {
                }
                boolean colour = module.isEmpty() || module.contains("RGB");
                boolean ct = module.isEmpty() || module.contains("RGB") || module.contains("TW");
                boolean plug = module.contains("SOCKET") || module.contains("PLUG");
                Home.Device d = device("wiz", mac, "WiZ " + tail(mac), ip, plug ? "plug" : colour ? "color" : "light");
                d.extra.put("ct", ct && !plug);
                d.on = res.optBoolean("state");
                d.brightPct = res.optInt("dimming", 100);
                out.devices.add(d);
            }
        }
    }

    private static String wiz(Home.Device d, Home.Order o) throws Exception {
        JSONObject params = new JSONObject();
        Object on = o.codes.opt("on");
        if (on instanceof Boolean) params.put("state", on);
        if (o.codes.has("bright")) params.put("dimming", Math.max(10, o.codes.getInt("bright")));
        JSONObject hsv = o.codes.optJSONObject("hsv");
        if (hsv != null) {
            int[] rgb = Home.hsvToRgb(hsv.optInt("h"), hsv.optInt("s", 100) / 100f, 1f);
            params.put("r", rgb[0]).put("g", rgb[1]).put("b", rgb[2]);
        }
        if (o.codes.has("ct")) params.put("temp", 2200 + 43 * o.codes.getInt("ct"));
        String msg = new JSONObject().put("method", "setPilot").put("params", params).toString();
        String r = null;
        for (int i = 0; i < 3 && r == null; i++) {
            try {
                r = udp(d.ip, 38899, msg, 700);
            } catch (Exception ignored) {
            }
        }
        if (r == null) throw new Exception("no respondió por el wifi");
        return null;
    }

    // ------------------------------------------------------------ Yeelight

    private static void scanYeelight(Scan out) throws Exception {
        String ask = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1982\r\nMAN: \"ssdp:discover\"\r\nST: wifi_bulb\r\n\r\n";
        byte[] b = ask.getBytes(StandardCharsets.US_ASCII);
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(500);
            List<String> seen = new ArrayList<>();
            long end = System.currentTimeMillis() + 3500;
            int sent = 0;
            byte[] buf = new byte[2048];
            while (System.currentTimeMillis() < end) {
                if (sent < 3) {
                    s.send(new DatagramPacket(b, b.length, InetAddress.getByName("239.255.255.250"), 1982));
                    sent++;
                }
                DatagramPacket r = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(r);
                } catch (SocketTimeoutException e) {
                    continue;
                }
                String text = new String(r.getData(), 0, r.getLength(), StandardCharsets.UTF_8);
                String id = header(text, "id");
                if (id.isEmpty() || seen.contains(id)) continue;
                seen.add(id);
                String support = " " + header(text, "support") + " ";
                String name = header(text, "name");
                String model = header(text, "model");
                boolean colour = support.contains(" set_hsv ") || support.contains(" set_rgb ");
                Home.Device d = device("yeelight", id, name.isEmpty() ? "Yeelight " + (model.isEmpty() ? tail(id) : model) : name,
                        r.getAddress().getHostAddress(), colour ? "color" : "light");
                d.extra.put("ct", support.contains(" set_ct_abx "));
                d.on = header(text, "power").equals("on");
                try {
                    d.brightPct = Integer.parseInt(header(text, "bright"));
                } catch (Exception ignored) {
                }
                out.devices.add(d);
            }
        }
    }

    private static String header(String text, String name) {
        for (String line : text.split("\r\n")) {
            int i = line.indexOf(':');
            if (i > 0 && line.substring(0, i).trim().equalsIgnoreCase(name)) return line.substring(i + 1).trim();
        }
        return "";
    }

    private static String yeelight(Home.Device d, Home.Order o) throws Exception {
        List<String> cmds = new ArrayList<>();
        Object on = o.codes.opt("on");
        boolean turningOff = Boolean.FALSE.equals(on);
        if (on instanceof Boolean) cmds.add(cmd("set_power", new JSONArray().put(turningOff ? "off" : "on").put("smooth").put(300)));
        if (!turningOff) {
            if (o.codes.has("bright")) cmds.add(cmd("set_bright", new JSONArray().put(o.codes.getInt("bright")).put("smooth").put(300)));
            JSONObject hsv = o.codes.optJSONObject("hsv");
            if (hsv != null) cmds.add(cmd("set_hsv", new JSONArray().put(hsv.optInt("h") % 360).put(hsv.optInt("s", 100)).put("smooth").put(300)));
            if (o.codes.has("ct")) cmds.add(cmd("set_ct_abx", new JSONArray().put(2700 + 38 * o.codes.getInt("ct")).put("smooth").put(300)));
        }
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(d.ip, 55443), 1500);
            s.setSoTimeout(1500);
            OutputStream w = s.getOutputStream();
            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            for (String c : cmds) {
                w.write((c + "\r\n").getBytes(StandardCharsets.UTF_8));
                w.flush();
                String line = r.readLine();
                if (line != null && line.contains("\"error\"")) {
                    JSONObject e = new JSONObject(line).optJSONObject("error");
                    if (e != null) return "la luz dijo que no (" + e.optString("message", "error") + ")";
                }
            }
        } catch (java.net.ConnectException e) {
            return "no me deja entrar. Activa «Control LAN» de esa luz en la app Yeelight";
        }
        return null;
    }

    private static int yeeId = 1;

    private static String cmd(String method, JSONArray params) throws Exception {
        return new JSONObject().put("id", yeeId++).put("method", method).put("params", params).toString();
    }

    // ------------------------------------------------------------ Govee

    private static void scanGovee(Scan out) throws Exception {
        try (MulticastSocket listen = new MulticastSocket(null)) {
            listen.setReuseAddress(true);
            listen.bind(new InetSocketAddress(4002));
            listen.setSoTimeout(500);
            byte[] ask = "{\"msg\":{\"cmd\":\"scan\",\"data\":{\"account_topic\":\"reserve\"}}}".getBytes(StandardCharsets.UTF_8);
            List<String> seen = new ArrayList<>();
            long end = System.currentTimeMillis() + 3500;
            int sent = 0;
            byte[] buf = new byte[1024];
            try (DatagramSocket send = new DatagramSocket()) {
                while (System.currentTimeMillis() < end) {
                    if (sent < 3) {
                        send.send(new DatagramPacket(ask, ask.length, InetAddress.getByName("239.255.255.250"), 4001));
                        sent++;
                    }
                    DatagramPacket r = new DatagramPacket(buf, buf.length);
                    try {
                        listen.receive(r);
                    } catch (SocketTimeoutException e) {
                        continue;
                    }
                    JSONObject data = new JSONObject(new String(r.getData(), 0, r.getLength(), StandardCharsets.UTF_8))
                            .getJSONObject("msg").optJSONObject("data");
                    if (data == null) continue;
                    String id = data.optString("device", "");
                    if (id.isEmpty() || seen.contains(id)) continue;
                    seen.add(id);
                    String ip = data.optString("ip", r.getAddress().getHostAddress());
                    String sku = data.optString("sku", "");
                    Home.Device d = device("govee", id, "Govee " + (sku.isEmpty() ? tail(id) : sku), ip, "color");
                    d.extra.put("ct", true);
                    out.devices.add(d);
                }
            }
        }
    }

    private static String govee(Home.Device d, Home.Order o) throws Exception {
        List<JSONObject> msgs = new ArrayList<>();
        Object on = o.codes.opt("on");
        boolean off = Boolean.FALSE.equals(on);
        if (on instanceof Boolean) msgs.add(govee("turn", new JSONObject().put("value", off ? 0 : 1)));
        if (!off) {
            if (o.codes.has("bright")) msgs.add(govee("brightness", new JSONObject().put("value", o.codes.getInt("bright"))));
            JSONObject hsv = o.codes.optJSONObject("hsv");
            if (hsv != null) {
                int[] rgb = Home.hsvToRgb(hsv.optInt("h"), hsv.optInt("s", 100) / 100f, 1f);
                msgs.add(govee("colorwc", new JSONObject().put("color",
                        new JSONObject().put("r", rgb[0]).put("g", rgb[1]).put("b", rgb[2])).put("colorTemInKelvin", 0)));
            }
            if (o.codes.has("ct")) {
                msgs.add(govee("colorwc", new JSONObject().put("color",
                        new JSONObject().put("r", 0).put("g", 0).put("b", 0)).put("colorTemInKelvin", 2700 + 38 * o.codes.getInt("ct"))));
            }
        }
        // Govee no contesta las órdenes: se mandan dos veces por si una se pierde
        try (DatagramSocket s = new DatagramSocket()) {
            InetAddress to = InetAddress.getByName(d.ip);
            for (int k = 0; k < 2; k++) {
                for (JSONObject m : msgs) {
                    byte[] b = m.toString().getBytes(StandardCharsets.UTF_8);
                    s.send(new DatagramPacket(b, b.length, to, 4003));
                    Thread.sleep(60);
                }
            }
        }
        return null;
    }

    private static JSONObject govee(String cmd, JSONObject data) throws Exception {
        return new JSONObject().put("msg", new JSONObject().put("cmd", cmd).put("data", data));
    }

    // ------------------------------------------------------------ Shelly y Hue (por HTTP)

    /** Prueba cada dirección de tu wifi que tenga el puerto 80 abierto: ahí viven los Shelly y los puentes Hue. */
    private static void scanHttp(Context c, Scan out, Progress p) throws Exception {
        String base = subnet(c);
        if (base == null) return;
        ExecutorService pool = Executors.newFixedThreadPool(40);
        for (int i = 1; i < 255; i++) {
            final String ip = base + i;
            pool.execute(() -> {
                try (Socket s = new Socket()) {
                    s.connect(new InetSocketAddress(ip, 80), 400);
                } catch (Exception e) {
                    return;
                }
                safe(() -> probeShelly(ip, out));
                safe(() -> probeHue(ip, out));
            });
        }
        pool.shutdown();
        pool.awaitTermination(20, TimeUnit.SECONDS);
    }

    /** "192.168.1." de tu wifi, o null si no estás conectado a uno. */
    static String subnet(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            LinkProperties lp = n == null ? null : cm.getLinkProperties(n);
            if (lp == null) return null;
            for (LinkAddress a : lp.getLinkAddresses()) {
                if (a.getAddress() instanceof Inet4Address && !a.getAddress().isLoopbackAddress()) {
                    String ip = a.getAddress().getHostAddress();
                    if (!a.getAddress().isSiteLocalAddress()) continue;   // solo redes de casa
                    return ip.substring(0, ip.lastIndexOf('.') + 1);
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static void probeShelly(String ip, Scan out) throws Exception {
        JSONObject info = new JSONObject(http("GET", "http://" + ip + "/shelly", null, 1500));
        if (info.has("gen") && info.optInt("gen") >= 2) {
            JSONObject st = new JSONObject(http("GET", "http://" + ip + "/rpc/Shelly.GetStatus", null, 1500));
            String kind = st.has("rgbw:0") ? "rgbw" : st.has("rgb:0") ? "rgb" : st.has("light:0") ? "light" : st.has("switch:0") ? "switch" : "";
            if (kind.isEmpty()) return;
            String name = info.optString("name", "");
            if (name.isEmpty() || name.equals("null")) name = "Shelly " + info.optString("app", tail(info.optString("id", ip)));
            Home.Device d = device("shelly", info.optString("id", ip), name, ip,
                    kind.startsWith("rgb") ? "color" : kind.equals("light") ? "light" : "plug");
            d.extra.put("gen", 2).put("kind", kind);
            JSONObject now = st.optJSONObject(kind + ":0");
            if (now != null) {
                d.on = now.optBoolean("output");
                d.brightPct = now.optInt("brightness", 100);
            }
            out.devices.add(d);
            return;
        }
        String type = info.optString("type", "");
        if (type.isEmpty()) return;
        String mac = info.optString("mac", ip);
        String name = "";
        try {
            name = new JSONObject(http("GET", "http://" + ip + "/settings", null, 1500)).optString("name", "");
        } catch (Exception ignored) {
        }
        if (name.isEmpty() || name.equals("null")) name = "Shelly " + type;
        String kind;
        String category;
        if (type.startsWith("SHBLB") || type.startsWith("SHCB")) {
            kind = "bulb";
            category = "color";
        } else if (type.startsWith("SHRGBW")) {
            kind = "rgbw";
            category = "color";
        } else if (type.startsWith("SHDM") || type.startsWith("SHBDUO") || type.startsWith("SHVIN")) {
            kind = "dimmer";
            category = "light";
        } else {
            kind = "relay";
            category = "plug";
        }
        Home.Device d = device("shelly", mac, name, ip, category);
        d.extra.put("gen", 1).put("kind", kind).put("ct", kind.equals("bulb") || type.startsWith("SHBDUO"));
        out.devices.add(d);
    }

    private static String shelly(Home.Device d, Home.Order o) throws Exception {
        String kind = d.extra.optString("kind", "relay");
        Object on = o.codes.opt("on");
        boolean off = Boolean.FALSE.equals(on);
        JSONObject hsv = o.codes.optJSONObject("hsv");
        int[] rgb = hsv == null ? null : Home.hsvToRgb(hsv.optInt("h"), hsv.optInt("s", 100) / 100f, 1f);
        StringBuilder url = new StringBuilder("http://").append(d.ip);
        if (d.extra.optInt("gen", 1) >= 2) {
            String m = kind.equals("rgbw") ? "RGBW" : kind.equals("rgb") ? "RGB" : kind.equals("light") ? "Light" : "Switch";
            url.append("/rpc/").append(m).append(".Set?id=0&on=").append(!off);
            if (!off && o.codes.has("bright") && !m.equals("Switch")) url.append("&brightness=").append(o.codes.getInt("bright"));
            if (!off && rgb != null && m.startsWith("RGB")) url.append("&rgb=%5B").append(rgb[0]).append(',').append(rgb[1]).append(',').append(rgb[2]).append("%5D");
        } else if (kind.equals("relay")) {
            url.append("/relay/0?turn=").append(off ? "off" : "on");
        } else if (kind.equals("rgbw")) {
            url.append("/color/0?turn=").append(off ? "off" : "on");
            if (!off && o.codes.has("bright")) url.append("&gain=").append(o.codes.getInt("bright"));
            if (!off && rgb != null) url.append("&red=").append(rgb[0]).append("&green=").append(rgb[1]).append("&blue=").append(rgb[2]).append("&white=0");
        } else {
            url.append("/light/0?turn=").append(off ? "off" : "on");
            if (!off && kind.equals("bulb") && rgb != null) {
                url.append("&mode=color&red=").append(rgb[0]).append("&green=").append(rgb[1]).append("&blue=").append(rgb[2]);
            }
            if (!off && o.codes.has("ct")) url.append(kind.equals("bulb") ? "&mode=white" : "").append("&temp=").append(3000 + 35 * o.codes.getInt("ct"));
            if (!off && o.codes.has("bright")) url.append(kind.equals("bulb") && rgb != null ? "&gain=" : "&brightness=").append(o.codes.getInt("bright"));
        }
        http("GET", url.toString(), null, 2500);
        return null;
    }

    private static void probeHue(String ip, Scan out) throws Exception {
        JSONObject cfg = new JSONObject(http("GET", "http://" + ip + "/api/config", null, 1500));
        String id = cfg.optString("bridgeid", "");
        if (id.isEmpty()) return;
        out.bridges.add(new Bridge(ip, id, cfg.optString("name", "Puente Hue")));
    }

    private static String hueKey(String bridgeId) {
        return "hue_user_" + bridgeId;
    }

    /**
     * Pide permiso al puente. Devuelve null si funcionó, o qué falta. El puente
     * solo da permiso en los 30 segundos después de apretar su botón redondo.
     */
    static String huePair(Context c, Bridge b) {
        try {
            JSONArray r = new JSONArray(http("POST", "http://" + b.ip + "/api",
                    "{\"devicetype\":\"jueves#telefono\"}", 3000));
            JSONObject first = r.getJSONObject(0);
            JSONObject ok = first.optJSONObject("success");
            if (ok != null) {
                Prefs.set(c, hueKey(b.id), ok.getString("username"));
                return null;
            }
            JSONObject e = first.optJSONObject("error");
            if (e != null && e.optInt("type") == 101) return "button";
            return e == null ? "el puente no contestó bien" : e.optString("description", "el puente dijo que no");
        } catch (Exception e) {
            return "no pude hablar con el puente";
        }
    }

    /** Las luces de un puente con permiso. */
    static List<Home.Device> hueLights(Bridge b, String user) throws Exception {
        String body = http("GET", "http://" + b.ip + "/api/" + user + "/lights", null, 3000);
        if (body.trim().startsWith("[")) throw new Exception("sin permiso");
        JSONObject all = new JSONObject(body);
        List<Home.Device> out = new ArrayList<>();
        Iterator<String> it = all.keys();
        while (it.hasNext()) {
            String n = it.next();
            JSONObject l = all.getJSONObject(n);
            String type = l.optString("type", "").toLowerCase(Locale.ROOT);
            String cat = type.contains("plug") || type.contains("on/off") ? "plug" : type.contains("color light") ? "color" : "light";
            Home.Device d = device("hue", b.id + "-" + n, l.optString("name", "Hue " + n), b.ip, cat);
            d.extra.put("user", user).put("n", n).put("bridge", b.id)
                    .put("ct", type.contains("extended") || type.contains("temperature"));
            JSONObject st = l.optJSONObject("state");
            if (st != null) {
                d.on = st.optBoolean("on");
                d.brightPct = Math.max(1, Math.round(st.optInt("bri", 254) * 100f / 254));
                d.online = st.optBoolean("reachable", true);
            }
            out.add(d);
        }
        return out;
    }

    private static String hue(Home.Device d, Home.Order o) throws Exception {
        JSONObject st = new JSONObject();
        Object on = o.codes.opt("on");
        if (on instanceof Boolean) st.put("on", on);
        boolean off = Boolean.FALSE.equals(on);
        if (!off) {
            if (o.codes.has("bright")) st.put("bri", Math.max(1, Math.round(o.codes.getInt("bright") * 254 / 100f)));
            JSONObject hsv = o.codes.optJSONObject("hsv");
            if (hsv != null) {
                st.put("hue", Math.round(hsv.optInt("h") % 360 * 65535f / 360)).put("sat", Math.round(hsv.optInt("s", 100) * 254 / 100f));
            }
            if (o.codes.has("ct")) st.put("ct", 500 - Math.round(347 * o.codes.getInt("ct") / 100f));
            if (st.has("hue") || st.has("ct") || st.has("bri")) st.put("transitiontime", 3);
        }
        String r = http("PUT", "http://" + d.ip + "/api/" + d.extra.optString("user") + "/lights/"
                + d.extra.optString("n") + "/state", st.toString(), 2500);
        if (r.contains("\"error\"")) {
            if (r.contains("unauthorized")) return "el puente Hue ya no me da permiso. En Mi casa toca Buscar en mi wifi y aprieta el botón del puente";
            if (r.contains("not reachable") || r.contains("off")) return "el puente no la alcanza (¿está desenchufada?)";
            return "el puente dijo que no";
        }
        return null;
    }

    // ------------------------------------------------------------ mandar

    /** Manda la orden a una luz que no es Tuya. Devuelve null si salió bien, o el problema. */
    static String apply(Home.Device d, Home.Order o) {
        if (d.ip.isEmpty()) return "no sé en qué parte de tu wifi está. En Mi casa toca Buscar en mi wifi";
        try {
            switch (d.brand) {
                case "wiz":
                    return wiz(d, o);
                case "yeelight":
                    return yeelight(d, o);
                case "govee":
                    return govee(d, o);
                case "shelly":
                    return shelly(d, o);
                case "hue":
                    return hue(d, o);
                default:
                    return "no conozco esa marca";
            }
        } catch (Exception e) {
            return "no respondió por el wifi. Revisa que el teléfono esté en el mismo wifi que la luz";
        }
    }

    static String brandName(String brand) {
        switch (brand) {
            case "hue":
                return "Philips Hue";
            case "wiz":
                return "WiZ";
            case "yeelight":
                return "Yeelight";
            case "govee":
                return "Govee";
            case "shelly":
                return "Shelly";
            default:
                return "Tuya";
        }
    }

    // ------------------------------------------------------------ ayudantes

    private static String tail(String id) {
        String s = id.replace(":", "").replace("-", "");
        return s.length() <= 4 ? s : s.substring(s.length() - 4).toUpperCase(Locale.ROOT);
    }

    private static String udp(String ip, int port, String msg, int timeout) throws Exception {
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(timeout);
            byte[] b = msg.getBytes(StandardCharsets.UTF_8);
            s.send(new DatagramPacket(b, b.length, InetAddress.getByName(ip), port));
            byte[] buf = new byte[1024];
            DatagramPacket r = new DatagramPacket(buf, buf.length);
            s.receive(r);
            return new String(r.getData(), 0, r.getLength(), StandardCharsets.UTF_8);
        }
    }

    /**
     * HTTP mínimo por un socket, solo para equipos de tu wifi (Shelly y Hue no
     * tienen https). Así Android no tiene que permitir http en toda la app.
     */
    private static String http(String method, String url, String body, int timeout) throws Exception {
        URL u = new URL(url);
        if (!InetAddress.getByName(u.getHost()).isSiteLocalAddress()) throw new Exception("solo equipos de la casa");
        byte[] data = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        String path = u.getFile().isEmpty() ? "/" : u.getFile();
        StringBuilder req = new StringBuilder();
        req.append(method).append(' ').append(path).append(" HTTP/1.0\r\n")
                .append("Host: ").append(u.getHost()).append("\r\n")
                .append("Connection: close\r\n");
        if (body != null) {
            req.append("Content-Type: application/json\r\n").append("Content-Length: ").append(data.length).append("\r\n");
        }
        req.append("\r\n");
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(u.getHost(), u.getPort() > 0 ? u.getPort() : 80), timeout);
            s.setSoTimeout(timeout);
            OutputStream o = s.getOutputStream();
            o.write(req.toString().getBytes(StandardCharsets.US_ASCII));
            o.write(data);
            o.flush();
            InputStream in = s.getInputStream();
            java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int k;
            while ((k = in.read(buf)) > 0 && all.size() < 256 * 1024) all.write(buf, 0, k);
            String text = new String(all.toByteArray(), StandardCharsets.UTF_8);
            int end = text.indexOf("\r\n\r\n");
            String head = end < 0 ? text : text.substring(0, end);
            String[] first = head.split("\r\n", 2)[0].split(" ");
            int code = first.length > 1 ? Integer.parseInt(first[1].trim()) : 0;
            if (code >= 400 || code == 0) throw new Exception("HTTP " + code);
            return end < 0 ? "" : text.substring(end + 4);
        }
    }
}
