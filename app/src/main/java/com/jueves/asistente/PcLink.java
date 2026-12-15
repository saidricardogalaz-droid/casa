package com.jueves.asistente;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Jueves en el PC: el celular y el PC comparten lo que Jueves sabe de ti, las notas y la lista de
 * compras, y se mandan órdenes ("abre Spotify en el PC"). Se emparejan con el código que muestra el
 * PC. En el mismo wifi se hablan directo; si no, por ntfy.sh (gratis), siempre cifrado con ese código.
 * Es el mismo protocolo que Link.cs en el PC.
 */
final class PcLink {

    private PcLink() {
    }

    static final String KEY_CODE = "pc_code", KEY_ON = "pc_on", KEY_SINCE = "pc_since", KEY_SNAP = "pc_snap",
            KEY_DEL = "pc_del", KEY_NAME = "pc_name", KEY_IP = "pc_ip", KEY_SEEN = "pc_seen";
    private static final String NTFY = "https://ntfy.sh/";
    private static final int TCP = 47821, UDP = 47822;
    private static final long DAY = 24L * 60 * 60 * 1000;

    interface Reply {
        void done(String text);
    }

    static volatile String lastError = "";
    private static volatile Context app;
    private static volatile PcCrypto crypto;
    private static volatile boolean running;
    private static volatile Thread listener, watcher;
    private static volatile HttpURLConnection stream;
    private static volatile long lanMissUntil;
    private static volatile String lastHash = "";
    private static Handler ui;

    private static synchronized Handler main() {
        if (ui == null) ui = new Handler(Looper.getMainLooper());
        return ui;
    }
    private static final Map<String, Reply> waiting = new ConcurrentHashMap<>();
    private static final LinkedHashSet<String> seen = new LinkedHashSet<>();

    // ------------------------------------------------------------ encender y apagar

    static boolean paired(Context c) {
        return PcCrypto.valid(Prefs.get(c, KEY_CODE, "")) && Prefs.on(c, KEY_ON, true);
    }

    static boolean connected(Context c) {
        return paired(c) && System.currentTimeMillis() - lastSeen(c) < 15 * 60 * 1000;
    }

    private static long lastSeen(Context c) {
        try {
            return Long.parseLong(Prefs.get(c, KEY_SEEN, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Lo enciende si hay un PC emparejado. Se puede llamar las veces que sea. */
    static synchronized void start(Context c) {
        app = c.getApplicationContext();
        if (running || !paired(app)) return;
        crypto = PcCrypto.of(Prefs.get(app, KEY_CODE, ""));
        running = true;
        listener = new Thread(PcLink::listen, "jueves-pc-escucha");
        listener.setDaemon(true);
        listener.start();
        watcher = new Thread(PcLink::watch, "jueves-pc-sync");
        watcher.setDaemon(true);
        watcher.start();
    }

    static synchronized void stop() {
        running = false;
        HttpURLConnection h = stream;
        if (h != null) new Thread(h::disconnect).start();
        if (listener != null) listener.interrupt();
        if (watcher != null) watcher.interrupt();
        listener = null;
        watcher = null;
    }

    private static void restart(Context c) {
        stop();
        start(c);
    }

    // ------------------------------------------------------------ lo que se usa desde Jueves

    private static final Pattern SAY = Pattern.compile(
            "^(?:manda(?:le)?|envia(?:le)?|dile|avisale) al? (?:pc|computador|computadora|compu|notebook)"
                    + "(?: que| esto| este mensaje)? (.{2,})$");
    private static final Pattern ON_PC = Pattern.compile(
            ".*\\b(?:en|del|al|a|desde) (?:el |mi )?(?:pc|computador|computadora|compu|notebook)\\b.*");
    private static final Pattern PC_VERB = Pattern.compile(
            "^(?:apaga|apagame|bloquea|bloqueame|suspende|reinicia|silencia|pausa|cierra todo en|toma una captura del?)"
                    + " (?:el |mi |la )?(?:pc|computador|computadora|compu|notebook)$");
    private static final Pattern WAKE = Pattern.compile(
            ".*\\b(?:prende|prender|enciende|encender|despierta)\\b.*");

    /**
     * Si la frase es para el PC ("abre Spotify en el PC", "manda al PC que..."), la manda y contesta.
     * Devuelve false si no es para el PC (o si es prender el PC, que sigue siendo con el wifi).
     */
    static boolean handle(Context c, String t, Reply reply) {
        if (t == null || WAKE.matcher(t).matches()) return false;
        Matcher say = SAY.matcher(t);
        if (say.matches()) {
            if (!paired(c)) {
                reply.done(notPaired());
                return true;
            }
            say(c, say.group(1));
            reply.done("Listo, se lo mandé al PC.");
            return true;
        }
        if (!ON_PC.matcher(t).matches() && !PC_VERB.matcher(t).matches()) return false;
        command(c, t, reply);
        return true;
    }

    private static String notPaired() {
        return "Todavía no conecto el PC. Abre Ajustes, toca Jueves en el PC y escribe el código que te muestra el PC.";
    }

    /** Manda una orden al PC y avisa la respuesta en el hilo principal (espera hasta 40 s). */
    static void command(Context c, String text, Reply reply) {
        if (!paired(c)) {
            main().post(() -> reply.done(notPaired()));
            return;
        }
        start(c);
        JSONObject env = envelope("cmd", text, null, null);
        final String id = env.optString("id");
        waiting.put(id, reply);
        background(() -> send(env, 65000));
        main().postDelayed(() -> {
            Reply r = waiting.remove(id);
            if (r != null) r.done(connected(app)
                    ? "El PC no respondió. Puede que Jueves esté cerrado allá."
                    : "No encuentro el PC. Revisa que esté prendido, con Jueves abierto y con internet.");
        }, 40000);
    }

    /** Un aviso que aparece en el PC. */
    static void say(Context c, String text) {
        start(c);
        if (running) background(() -> send(envelope("say", text, null, null), 10000));
    }

    private static void background(Runnable r) {
        Thread t = new Thread(() -> {
            try {
                r.run();
            } catch (Exception e) {
                lastError = e.getMessage() == null ? "error" : e.getMessage();
            }
        }, "jueves-pc");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------ mensajes

    private static JSONObject envelope(String type, String text, String re, JSONObject data) {
        try {
            return new JSONObject().put("v", 1).put("id", UUID.randomUUID().toString().replace("-", "").substring(0, 12))
                    .put("from", "phone").put("type", type).put("text", text == null ? "" : text)
                    .put("re", re == null ? "" : re).put("data", data == null ? new JSONObject() : data)
                    .put("t", System.currentTimeMillis());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Por el wifi si el PC está en la misma red; si no, por internet. Nunca en el hilo principal. */
    private static void send(JSONObject env, int waitMs) {
        PcCrypto k = crypto;
        if (k == null) return;
        remember(env.optString("id"));
        String wire = k.seal(env.toString());
        String back = lan(wire, waitMs);
        if (back != null) {
            if (!back.trim().isEmpty()) receive(back, true);
            lastError = "";
            return;
        }
        try {
            HttpURLConnection h = (HttpURLConnection) new URL(NTFY + k.topic).openConnection();
            h.setRequestMethod("POST");
            h.setConnectTimeout(15000);
            h.setReadTimeout(15000);
            h.setDoOutput(true);
            h.setRequestProperty("User-Agent", "Jueves-Android/1");
            h.setRequestProperty("X-Cache", "yes");
            byte[] data = wire.getBytes(StandardCharsets.US_ASCII);
            // ntfy pasa los mensajes de más de 4 KB a archivo adjunto; el PC lo baja igual.
            if (data.length > 3900) h.setRequestProperty("X-Filename", "j.txt");
            h.setFixedLengthStreamingMode(data.length);
            try (OutputStream o = h.getOutputStream()) {
                o.write(data);
            }
            h.getResponseCode();
            h.disconnect();
            lastError = "";
        } catch (Exception e) {
            lastError = "No pude mandar al PC: " + e.getMessage();
        }
    }

    private static boolean remember(String id) {
        synchronized (seen) {
            if (!seen.add(id)) return false;
            if (seen.size() > 500) {
                Iterator<String> it = seen.iterator();
                for (int i = 0; i < 250 && it.hasNext(); i++) {
                    it.next();
                    it.remove();
                }
            }
            return true;
        }
    }

    /** Lo que llegó del PC, por cualquier camino. */
    private static void receive(String wire, boolean direct) {
        PcCrypto k = crypto;
        Context c = app;
        if (k == null || c == null) return;
        String json = k.open(wire);
        if (json == null) return;
        JSONObject env;
        try {
            env = new JSONObject(json);
        } catch (Exception e) {
            return;
        }
        if (!"pc".equals(env.optString("from"))) return;
        final String id = env.optString("id");
        if (!remember(id)) return;
        Prefs.set(c, KEY_SEEN, String.valueOf(System.currentTimeMillis()));
        JSONObject data = env.optJSONObject("data");
        if (data == null) data = new JSONObject();
        if (!data.optString("name").isEmpty()) Prefs.set(c, KEY_NAME, data.optString("name"));
        long age = System.currentTimeMillis() - env.optLong("t");
        switch (env.optString("type")) {
            case "ping":
                background(() -> send(envelope("pong", "", id, name()), 10000));
                break;
            case "reply": {
                Reply r = waiting.remove(env.optString("re"));
                String text = env.optString("text");
                if (r != null) main().post(() -> r.done(text));
                break;
            }
            case "say":
                notice(c, env.optString("text"));
                break;
            case "sync":
                merge(c, data);
                if (data.optBoolean("want")) background(() -> send(envelope("sync", "", id, syncData(c, false)), 15000));
                break;
            case "cmd":
                if (age > 120000) break;   // órdenes viejas (celular sin internet) no se hacen tarde
                final String text = env.optString("text");
                main().post(() -> {
                    CommandHandler h = new CommandHandler(c, true);
                    h.fromPc = true;
                    h.handle(text, r -> {
                        h.shutdown();
                        String said = Talk.display(r == null ? "" : r);
                        background(() -> send(envelope("reply", said.isEmpty() ? "Hecho." : said, id, null), 10000));
                    });
                });
                break;
            default:
                break;
        }
    }

    private static JSONObject name() {
        try {
            return new JSONObject().put("name", Build.MANUFACTURER + " " + Build.MODEL);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static void notice(Context c, String text) {
        if (Mute.on(c) || text == null || text.trim().isEmpty()) return;
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("jueves_pc", "Avisos desde el PC",
                    NotificationManager.IMPORTANCE_DEFAULT));
            PendingIntent open = PendingIntent.getActivity(c, 8,
                    new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(c, "jueves_pc")
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle("Desde el PC")
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build();
            nm.notify((int) (System.currentTimeMillis() % 100000) + 7000, n);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------ internet (ntfy)

    private static void listen() {
        String since = Prefs.get(app, KEY_SINCE, "2m");
        long wait = 2000;
        while (running) {
            HttpURLConnection h = null;
            try {
                h = (HttpURLConnection) new URL(NTFY + crypto.topic + "/json?since=" + URLEncoder.encode(since, "UTF-8")).openConnection();
                h.setConnectTimeout(20000);
                h.setReadTimeout(90000);   // ntfy manda un «keepalive» cada 45 s
                h.setRequestProperty("User-Agent", "Jueves-Android/1");
                stream = h;
                BufferedReader r = new BufferedReader(new InputStreamReader(h.getInputStream(), StandardCharsets.UTF_8));
                wait = 2000;
                String line;
                while (running && (line = r.readLine()) != null) {
                    JSONObject m;
                    try {
                        m = new JSONObject(line);
                    } catch (Exception e) {
                        continue;
                    }
                    if (!"message".equals(m.optString("event"))) continue;
                    since = m.optString("id");
                    Prefs.set(app, KEY_SINCE, since);
                    String body = m.optString("message");
                    JSONObject att = m.optJSONObject("attachment");
                    if (att != null && att.optString("url").startsWith(NTFY)) {
                        try {
                            body = get(att.optString("url"));
                        } catch (Exception e) {
                            continue;
                        }
                    }
                    try {
                        receive(body, false);
                    } catch (Exception e) {
                        CrashLog.note(app, e);
                    }
                }
            } catch (Exception e) {
                if (!running) return;
                lastError = "Sin conexión con el servicio de avisos.";
            } finally {
                if (h != null) h.disconnect();
                stream = null;
            }
            if (!sleep(wait)) return;
            wait = Math.min(60000, wait * 2);
        }
    }

    private static String get(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(20000);
        try (InputStream in = h.getInputStream()) {
            return new String(readAll(in, 4_000_000), StandardCharsets.UTF_8);
        } finally {
            h.disconnect();
        }
    }

    private static byte[] readAll(InputStream in, int max) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) {
            o.write(b, 0, n);
            if (o.size() > max) throw new IllegalStateException("muy grande");
        }
        return o.toByteArray();
    }

    private static boolean sleep(long ms) {
        try {
            Thread.sleep(ms);
            return running;
        } catch (InterruptedException e) {
            return false;
        }
    }

    // ------------------------------------------------------------ mismo wifi

    /** Devuelve la respuesta del PC ("" si no mandó nada) o null si no está en el mismo wifi. */
    private static String lan(String wire, int waitMs) {
        if (!Prefs.on(app, "pc_lan", true)) return null;
        String ip = Prefs.get(app, KEY_IP, "");
        if (!ip.isEmpty()) {
            String r = post(ip, wire, waitMs);
            if (r != null) return r;
        }
        if (System.currentTimeMillis() < lanMissUntil) return null;
        String found = discover();
        if (found == null) {
            lanMissUntil = System.currentTimeMillis() + 2 * 60 * 1000;
            return null;
        }
        Prefs.set(app, KEY_IP, found);
        return post(found, wire, waitMs);
    }

    /** Pregunta en el wifi «¿está mi PC?»; contesta solo el PC con el mismo código. */
    private static String discover() {
        String topic = crypto.topic;
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            s.setSoTimeout(1500);
            byte[] ask = ("JUEVES?" + topic).getBytes(StandardCharsets.US_ASCII);
            s.send(new DatagramPacket(ask, ask.length, InetAddress.getByName("255.255.255.255"), UDP));
            byte[] buf = new byte[256];
            long end = System.currentTimeMillis() + 1500;
            while (System.currentTimeMillis() < end) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                s.receive(p);
                String got = new String(p.getData(), 0, p.getLength(), StandardCharsets.US_ASCII);
                if (got.startsWith("JUEVES!" + topic + "|")) return p.getAddress().getHostAddress();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Un POST mínimo al PC (sin HttpURLConnection, que en Android no deja http sin cifrar a mano). */
    private static String post(String ip, String wire, int waitMs) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, TCP), 1500);
            s.setSoTimeout(waitMs);
            byte[] body = wire.getBytes(StandardCharsets.US_ASCII);
            String head = "POST /j HTTP/1.1\r\nHost: " + ip + "\r\nContent-Type: text/plain\r\nContent-Length: "
                    + body.length + "\r\nConnection: close\r\n\r\n";
            OutputStream o = s.getOutputStream();
            o.write(head.getBytes(StandardCharsets.US_ASCII));
            o.write(body);
            o.flush();
            String all = new String(readAll(s.getInputStream(), 4_000_000), StandardCharsets.US_ASCII);
            if (!all.startsWith("HTTP/1.1 200")) return null;
            int at = all.indexOf("\r\n\r\n");
            return at < 0 ? "" : all.substring(at + 4);
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------ misma memoria, notas y lista

    /** Cada 30 s mira si cambió algo en el celular y, si cambió, se lo manda al PC. */
    private static void watch() {
        background(() -> {
            send(envelope("ping", "", null, name()), 10000);
            send(envelope("sync", "", null, syncData(app, true)), 15000);
        });
        lastHash = hash(app);
        while (sleep(30000)) {
            String h = hash(app);
            if (h.equals(lastHash)) continue;
            lastHash = h;
            try {
                send(envelope("sync", "", null, syncData(app, false)), 15000);
            } catch (Exception e) {
                lastError = "No pude mandar los cambios al PC.";
            }
        }
    }

    private static String hash(Context c) {
        return String.valueOf((Prefs.get(c, Prefs.KEY_MEMORY, "") + "\u0001" + Prefs.get(c, Prefs.KEY_NOTES, "")
                + "\u0001" + Prefs.get(c, Prefs.KEY_SHOPPING, "") + "\u0001" + Prefs.get(c, Sheets.KEY_SHOPPING_DONE, "")).hashCode());
    }

    static String factKey(String label, String value) {
        String k = PcCrypto.key(label);
        return k.equals("te gusta") || k.equals("no te gusta") ? k + "|" + PcCrypto.key(value) : k;
    }

    private static List<String> lines(Context c, String key) {
        String raw = Prefs.get(c, key, "");
        List<String> out = new ArrayList<>();
        if (!raw.isEmpty()) for (String s : raw.split("\n")) if (!s.trim().isEmpty()) out.add(s.trim());
        return out;
    }

    private static JSONObject obj(Context c, String key) {
        try {
            return new JSONObject(Prefs.get(c, key, "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static JSONObject part(JSONObject o, String name) {
        JSONObject p = o.optJSONObject(name);
        if (p == null) {
            p = new JSONObject();
            try {
                o.put(name, p);
            } catch (Exception ignored) {
            }
        }
        return p;
    }

    private static void later(JSONObject into, String k, long t) throws Exception {
        if (into.optLong(k, 0) < t) into.put(k, t);
    }

    /**
     * Lo del celular para el PC. Lo que se borró desde la última vez queda anotado como borrado
     * (con la hora), para que en el PC también se borre.
     */
    static synchronized JSONObject syncData(Context c, boolean want) {
        try {
            long now = System.currentTimeMillis();
            JSONObject snap = obj(c, KEY_SNAP), del = obj(c, KEY_DEL);
            JSONObject sf = part(snap, "f"), sn = part(snap, "n"), ss = part(snap, "s");
            JSONObject df = part(del, "f"), dn = part(del, "n"), ds = part(del, "s");
            JSONObject nf = new JSONObject(), nn = new JSONObject(), ns = new JSONObject();

            JSONArray facts = new JSONArray();
            for (Memory.Fact f : Memory.list(c)) {
                facts.put(new JSONObject().put("b", f.branch).put("l", f.label).put("v", f.value).put("t", f.time));
                later(nf, factKey(f.label, f.value), f.time);
            }
            JSONArray notes = new JSONArray();
            for (String x : lines(c, Prefs.KEY_NOTES)) {
                String k = PcCrypto.key(x);
                long t = sn.optLong(k, now);
                notes.put(new JSONObject().put("x", x).put("t", t));
                nn.put(k, t);
            }
            List<String> done = lines(c, Sheets.KEY_SHOPPING_DONE);
            JSONArray shop = new JSONArray();
            for (String x : lines(c, Prefs.KEY_SHOPPING)) {
                String k = PcCrypto.key(x);
                boolean d = done.contains(x);
                JSONArray prev = ss.optJSONArray(k);
                long t = prev == null || (prev.optInt(1) == 1) != d ? now : prev.optLong(0, now);
                shop.put(new JSONObject().put("x", x).put("t", t).put("d", d));
                ns.put(k, new JSONArray().put(t).put(d ? 1 : 0));
            }
            for (Iterator<String> it = sf.keys(); it.hasNext(); ) {
                String k = it.next();
                if (!nf.has(k)) later(df, k, now);
            }
            for (Iterator<String> it = sn.keys(); it.hasNext(); ) {
                String k = it.next();
                if (!nn.has(k)) later(dn, k, now);
            }
            for (Iterator<String> it = ss.keys(); it.hasNext(); ) {
                String k = it.next();
                if (!ns.has(k)) later(ds, k, now);
            }
            prune(df, now);
            prune(dn, now);
            prune(ds, now);
            Prefs.set(c, KEY_SNAP, new JSONObject().put("f", nf).put("n", nn).put("s", ns).toString());
            Prefs.set(c, KEY_DEL, del.toString());

            JSONObject out = new JSONObject().put("facts", facts).put("factDel", df).put("notes", notes)
                    .put("notesDel", dn).put("shop", shop).put("shopDel", ds)
                    .put("name", Build.MANUFACTURER + " " + Build.MODEL).put("want", want);
            String lat = Prefs.get(c, Prefs.KEY_LAT, ""), lon = Prefs.get(c, Prefs.KEY_LON, "");
            if (!lat.isEmpty() && !lon.isEmpty())
                out.put("pos", lat + "," + lon + "|" + Prefs.get(c, Prefs.KEY_CITY, Prefs.get(c, Prefs.KEY_PLACE, "")));
            return out;
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static void prune(JSONObject del, long now) {
        List<String> old = new ArrayList<>();
        for (Iterator<String> it = del.keys(); it.hasNext(); ) {
            String k = it.next();
            if (now - del.optLong(k) > 60 * DAY) old.add(k);
        }
        for (String k : old) del.remove(k);
    }

    /** Junta lo del PC: de cada dato queda lo más nuevo, y lo borrado en el PC se borra acá. */
    static synchronized void merge(Context c, JSONObject d) {
        try {
            syncData(c, false);   // primero anota lo que cambió acá, para no perderlo
            long now = System.currentTimeMillis();
            JSONObject snap = obj(c, KEY_SNAP), del = obj(c, KEY_DEL);
            JSONObject sn = part(snap, "n"), ss = part(snap, "s");
            JSONObject df = part(del, "f"), dn = part(del, "n"), ds = part(del, "s");
            times(d.optJSONObject("factDel"), df);
            times(d.optJSONObject("notesDel"), dn);
            times(d.optJSONObject("shopDel"), ds);

            // Lo que Jueves sabe de ti
            synchronized (Memory.class) {
                List<Memory.Fact> all = Memory.list(c);
                boolean changed = false;
                JSONArray in = d.optJSONArray("facts");
                if (in != null) for (int i = 0; i < in.length(); i++) {
                    JSONObject o = in.optJSONObject(i);
                    if (o == null) continue;
                    String b = o.optString("b", Memory.OTROS), l = o.optString("l"), v = o.optString("v");
                    long t = o.optLong("t");
                    if (l.isEmpty() || v.isEmpty()) continue;
                    String k = factKey(l, v);
                    if (df.optLong(k, 0) >= t) continue;
                    Memory.Fact mine = null;
                    for (Memory.Fact f : all) if (factKey(f.label, f.value).equals(k)) mine = f;
                    if (mine != null && mine.time >= t) continue;
                    if (mine != null && mine.value.equals(v) && mine.branch.equals(b)) continue;
                    for (int j = all.size() - 1; j >= 0; j--)
                        if (factKey(all.get(j).label, all.get(j).value).equals(k)) all.remove(j);
                    all.add(new Memory.Fact(b, l, v, t));
                    changed = true;
                }
                for (int j = all.size() - 1; j >= 0; j--) {
                    Memory.Fact f = all.get(j);
                    String k = factKey(f.label, f.value);
                    if (df.has(k) && f.time <= df.optLong(k)) {
                        all.remove(j);
                        changed = true;
                    }
                }
                if (changed) {
                    while (all.size() > 120) all.remove(0);
                    JSONArray a = new JSONArray();
                    for (Memory.Fact f : all)
                        a.put(new JSONObject().put("b", f.branch).put("l", f.label).put("v", f.value).put("t", f.time));
                    Prefs.set(c, Prefs.KEY_MEMORY, a.toString());
                }
            }

            // Notas
            List<String> notes = lines(c, Prefs.KEY_NOTES);
            mergeLines(d.optJSONArray("notes"), notes, null, sn, dn, false, now);
            Prefs.set(c, Prefs.KEY_NOTES, String.join("\n", notes));

            // Lista de compras (con lo ya comprado)
            List<String> shop = lines(c, Prefs.KEY_SHOPPING);
            List<String> done = lines(c, Sheets.KEY_SHOPPING_DONE);
            mergeLines(d.optJSONArray("shop"), shop, done, ss, ds, true, now);
            Prefs.set(c, Prefs.KEY_SHOPPING, String.join("\n", shop));
            Prefs.set(c, Sheets.KEY_SHOPPING_DONE, String.join("\n", done));

            Prefs.set(c, KEY_DEL, del.toString());
            Prefs.set(c, KEY_SNAP, snap.toString());
            syncData(c, false);   // deja la foto al día, así esto no vuelve al PC como cambio nuevo
            lastHash = hash(c);
        } catch (Exception e) {
            CrashLog.note(c, e);
        }
    }

    private static void times(JSONObject from, JSONObject into) throws Exception {
        if (from == null) return;
        for (Iterator<String> it = from.keys(); it.hasNext(); ) {
            String k = it.next();
            later(into, k, from.optLong(k));
        }
    }

    private static long snapTime(JSONObject snap, String k, boolean withDone, long def) {
        if (withDone) {
            JSONArray a = snap.optJSONArray(k);
            return a == null ? def : a.optLong(0, def);
        }
        return snap.optLong(k, def);
    }

    private static void mergeLines(JSONArray in, List<String> list, List<String> done, JSONObject snap,
                                   JSONObject del, boolean withDone, long now) throws Exception {
        if (in != null) for (int i = 0; i < in.length(); i++) {
            JSONObject o = in.optJSONObject(i);
            if (o == null) continue;
            String x = o.optString("x").trim();
            long t = o.optLong("t");
            boolean d = o.optBoolean("d");
            if (x.isEmpty()) continue;
            String k = PcCrypto.key(x);
            if (del.optLong(k, 0) >= t) continue;
            int at = -1;
            for (int j = 0; j < list.size(); j++) if (PcCrypto.key(list.get(j)).equals(k)) at = j;
            if (at < 0) {
                list.add(x);
            } else {
                if (t <= snapTime(snap, k, withDone, now)) continue;
                String old = list.get(at);
                if (done != null) done.remove(old);
                list.set(at, x);
            }
            if (done != null) {
                done.remove(x);
                if (d) done.add(x);
                snap.put(k, new JSONArray().put(t).put(d ? 1 : 0));
            } else {
                snap.put(k, t);
            }
        }
        for (int j = list.size() - 1; j >= 0; j--) {
            String k = PcCrypto.key(list.get(j));
            if (del.has(k) && snapTime(snap, k, withDone, now) <= del.optLong(k)) {
                if (done != null) done.remove(list.get(j));
                list.remove(j);
                snap.remove(k);
            }
        }
    }

    // ------------------------------------------------------------ Ajustes > Jueves en el PC

    static String summary(Context c) {
        if (!paired(c)) return "Sin conectar";
        String name = Prefs.get(c, KEY_NAME, "tu PC");
        return connected(c) ? "Conectado con " + name : "Emparejado con " + name;
    }

    /** La ventana para emparejar con el código que muestra el PC (o desconectar). */
    static void dialog(Activity a, Runnable after) {
        int pad = (int) (20 * a.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(a);
        box.setPadding(pad, 0, pad, 0);
        EditText code = new EditText(a);
        code.setHint("JUEV-XXXX-XXXX-XXXX-XXXX");
        code.setSingleLine(true);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        code.setTextColor(0xFFE9EEF1);
        code.setHintTextColor(0xFF52646F);
        code.setText(Prefs.get(a, KEY_CODE, ""));
        box.addView(code, new LinearLayout.LayoutParams(-1, -2));
        boolean on = paired(a);
        String msg = (on ? summary(a) + ".\n\n" : "")
                + "En el PC abre Jueves, ve a Celular y copia el código. Escríbelo aquí. "
                + "Así comparten lo que Jueves sabe de ti, las notas y la lista, y le puedes decir "
                + "«abre Spotify en el PC».";
        JDialog.Builder b = new JDialog.Builder(a)
                .setTitle("Jueves en el PC")
                .setMessage(msg)
                .setView(box)
                .setPositiveButton("Conectar", (dlg, w) -> {
                    String c = code.getText().toString().trim();
                    if (!PcCrypto.valid(c)) {
                        Aviso.make(a, "Ese código no me sirve. Revisa que esté completo.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (!PcCrypto.normal(c).equals(PcCrypto.normal(Prefs.get(a, KEY_CODE, "")))) {
                        Prefs.set(a, KEY_SINCE, "2m");
                        Prefs.set(a, KEY_IP, "");
                        Prefs.set(a, KEY_SNAP, "{}");
                        Prefs.set(a, KEY_DEL, "{}");
                    }
                    Prefs.set(a, KEY_CODE, c.toUpperCase(java.util.Locale.ROOT));
                    Prefs.set(a, KEY_ON, "1");
                    restart(a);
                    Aviso.make(a, "Listo. Busco tu PC...", Toast.LENGTH_SHORT).show();
                    if (after != null) after.run();
                })
                .setNegativeButton("Cerrar", null);
        if (on) b.setNeutralButton("Desconectar", (dlg, w) -> {
            Prefs.set(a, KEY_ON, "0");
            stop();
            if (after != null) after.run();
        });
        b.show();
    }
}
