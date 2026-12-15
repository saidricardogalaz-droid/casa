package com.jueves.asistente;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.CRC32;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Habla directo con ampolletas y enchufes Tuya / Smart Life por el wifi de tu
 * casa, sin pasar por internet. Sirve para las versiones 3.3, 3.4 y 3.5 del
 * protocolo. Cada equipo necesita su "clave local", que Tuya entrega una sola
 * vez por su página para desarrolladores (ver TuyaCloud).
 *
 * Basado en cómo lo hace tinytuya (MIT, Jason Cox), escrito de nuevo en Java.
 */
final class TuyaLocal {

    static int port = 6668;   // el puerto de siempre; cambia solo en las pruebas
    private static final int P55 = 0x000055AA, S55 = 0x0000AA55, P66 = 0x00006699, S66 = 0x00009966;
    private static final int SESS_START = 3, SESS_RESP = 4, SESS_FINISH = 5, CONTROL = 7, DP_QUERY = 10,
            CONTROL_NEW = 13, DP_QUERY_NEW = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    /** Lo que se sabe de un equipo para hablarle. */
    static final class Target {
        String id, key, ip;
        String version = "3.3";

        Target(String id, String key, String ip, String version) {
            this.id = id;
            this.key = key;
            this.ip = ip;
            if (version != null && !version.isEmpty()) this.version = version;
        }
    }

    private final Target t;
    private final byte[] realKey;
    private byte[] key;
    private int seq = 1;
    private Socket socket;
    private InputStream in;
    private OutputStream out;
    private final double ver;

    private TuyaLocal(Target target) {
        t = target;
        realKey = target.key.getBytes(StandardCharsets.UTF_8);
        key = realKey;
        double v;
        try {
            v = Double.parseDouble(target.version);
        } catch (NumberFormatException e) {
            v = 3.3;
        }
        ver = v;
    }

    /** Cambia valores (dps) del equipo. Devuelve lo que contestó, o null. */
    static JSONObject set(Target target, JSONObject dps) throws Exception {
        TuyaLocal d = new TuyaLocal(target);
        try {
            d.open();
            byte[] json;
            if (d.ver >= 3.4) {
                JSONObject j = new JSONObject();
                j.put("protocol", 5);
                j.put("t", System.currentTimeMillis() / 1000);
                j.put("data", new JSONObject().put("dps", dps));
                json = compact(j);
                return d.request(CONTROL_NEW, json);
            }
            JSONObject j = new JSONObject();
            j.put("devId", target.id);
            j.put("uid", target.id);
            j.put("t", String.valueOf(System.currentTimeMillis() / 1000));
            j.put("dps", dps);
            return d.request(CONTROL, compact(j));
        } finally {
            d.close();
        }
    }

    /** Pide el estado (dps) del equipo. */
    static JSONObject status(Target target) throws Exception {
        TuyaLocal d = new TuyaLocal(target);
        try {
            d.open();
            if (d.ver >= 3.4) return d.request(DP_QUERY_NEW, "{}".getBytes(StandardCharsets.UTF_8));
            JSONObject j = new JSONObject();
            j.put("gwId", target.id);
            j.put("devId", target.id);
            j.put("uid", target.id);
            j.put("t", String.valueOf(System.currentTimeMillis() / 1000));
            return d.request(DP_QUERY, compact(j));
        } finally {
            d.close();
        }
    }

    private static byte[] compact(JSONObject j) {
        return j.toString().getBytes(StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------ conexión

    private void open() throws Exception {
        socket = new Socket();
        socket.connect(new InetSocketAddress(t.ip, port), 3000);
        socket.setSoTimeout(4000);
        in = socket.getInputStream();
        out = socket.getOutputStream();
        if (ver >= 3.4) negotiate();
    }

    private void close() {
        try {
            if (socket != null) socket.close();
        } catch (Exception ignored) {
        }
    }

    private void negotiate() throws Exception {
        byte[] localNonce = new byte[16];
        RANDOM.nextBytes(localNonce);
        key = realKey;
        send(SESS_START, localNonce);
        Msg r = readMsg(SESS_RESP);
        byte[] p = r.payload;
        if (ver < 3.5) p = ecbDecrypt(realKey, p, true);
        if (p.length < 48) throw new Exception("respuesta corta al negociar");
        byte[] remoteNonce = Arrays.copyOfRange(p, 0, 16);
        byte[] check = hmac(realKey, localNonce);
        if (!Arrays.equals(check, Arrays.copyOfRange(p, 16, 48))) throw new Exception("clave local incorrecta");
        send(SESS_FINISH, hmac(realKey, remoteNonce));
        byte[] x = new byte[16];
        for (int i = 0; i < 16; i++) x[i] = (byte) (localNonce[i] ^ remoteNonce[i]);
        if (ver < 3.5) {
            key = ecbEncrypt(realKey, x, false);
        } else {
            byte[] enc = gcmEncrypt(realKey, Arrays.copyOfRange(localNonce, 0, 12), x, null);
            key = Arrays.copyOfRange(enc, 0, 16);
        }
    }

    private JSONObject request(int cmd, byte[] json) throws Exception {
        send(cmd, json);
        long until = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < until) {
            Msg m;
            try {
                m = readMsg(-1);
            } catch (SocketTimeoutException e) {
                break;
            }
            JSONObject j = decode(m.payload);
            if (j != null) return j;
            if (m.cmd == cmd && m.retcode == 0 && (cmd == CONTROL || cmd == CONTROL_NEW)) {
                // algunos equipos responden vacío y después mandan el estado; seguimos esperando un poco
                until = Math.min(until, System.currentTimeMillis() + 1200);
            }
        }
        return new JSONObject();
    }

    private JSONObject decode(byte[] p) {
        try {
            if (p.length == 0) return null;
            if (ver == 3.4) p = ecbDecrypt(key, p, true);
            String vb = t.version;
            if (p.length >= 15 && new String(p, 0, 3, StandardCharsets.US_ASCII).startsWith("3.")) {
                p = Arrays.copyOfRange(p, 15, p.length);
            }
            if (ver < 3.4 && (p.length == 0 || p[0] != '{')) p = ecbDecrypt(key, p, true);
            String s = new String(p, StandardCharsets.UTF_8).trim();
            int a = s.indexOf('{');
            if (a < 0) return null;
            JSONObject j = new JSONObject(s.substring(a));
            if (!j.has("dps") && j.optJSONObject("data") != null && j.getJSONObject("data").has("dps")) {
                j.put("dps", j.getJSONObject("data").getJSONObject("dps"));
            }
            return j;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------ mensajes

    private void send(int cmd, byte[] payload) throws Exception {
        boolean header = cmd != DP_QUERY && cmd != DP_QUERY_NEW && cmd != SESS_START && cmd != SESS_FINISH;
        byte[] vh = versionHeader();
        byte[] data;
        if (ver >= 3.5) {
            byte[] raw = header ? concat(vh, payload) : payload;
            data = pack66(seq++, cmd, raw, key);
        } else if (ver >= 3.4) {
            byte[] raw = header ? concat(vh, payload) : payload;
            data = pack55(seq++, cmd, ecbEncrypt(key, raw, true), key);
        } else {
            byte[] enc = ecbEncrypt(key, payload, true);
            data = pack55(seq++, cmd, header ? concat(vh, enc) : enc, null);
        }
        out.write(data);
        out.flush();
    }

    private byte[] versionHeader() {
        byte[] vh = new byte[15];
        byte[] v = t.version.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(v, 0, vh, 0, Math.min(3, v.length));
        return vh;
    }

    static final class Msg {
        int seq, cmd, retcode;
        byte[] payload;
    }

    private Msg readMsg(int wantCmd) throws Exception {
        for (int tries = 0; tries < 6; tries++) {
            byte[] head = readFully(4);
            int prefix = ByteBuffer.wrap(head).getInt();
            Msg m;
            if (prefix == P55) {
                byte[] rest = readFully(12);
                ByteBuffer b = ByteBuffer.wrap(rest);
                int s = b.getInt(), c = b.getInt(), len = b.getInt();
                if (len < 0 || len > 0x10000) throw new Exception("largo raro");
                byte[] body = readFully(len);
                m = unpack55(concat(head, rest), body, ver >= 3.4 ? key : null);
                m.seq = s;
                m.cmd = c;
            } else if (prefix == P66) {
                byte[] rest = readFully(14);
                ByteBuffer b = ByteBuffer.wrap(rest);
                b.getShort();
                int s = b.getInt(), c = b.getInt(), len = b.getInt();
                if (len < 28 || len > 0x10000) throw new Exception("largo raro");
                byte[] body = readFully(len + 4);
                m = unpack66(rest, body, key);
                m.seq = s;
                m.cmd = c;
            } else {
                throw new Exception("respuesta desconocida");
            }
            if (wantCmd < 0 || m.cmd == wantCmd) return m;
        }
        throw new Exception("no llegó la respuesta");
    }

    private byte[] readFully(int n) throws Exception {
        byte[] b = new byte[n];
        int got = 0;
        while (got < n) {
            int r = in.read(b, got, n - got);
            if (r < 0) throw new Exception("se cortó la conexión");
            got += r;
        }
        return b;
    }

    static byte[] pack55(int seq, int cmd, byte[] payload, byte[] hmacKey) throws Exception {
        int endLen = hmacKey != null ? 36 : 8;
        ByteBuffer b = ByteBuffer.allocate(16 + payload.length + endLen);
        b.putInt(P55).putInt(seq).putInt(cmd).putInt(payload.length + endLen).put(payload);
        byte[] soFar = Arrays.copyOf(b.array(), 16 + payload.length);
        if (hmacKey != null) {
            b.put(hmac(hmacKey, soFar));
        } else {
            CRC32 crc = new CRC32();
            crc.update(soFar);
            b.putInt((int) crc.getValue());
        }
        b.putInt(S55);
        return b.array();
    }

    static Msg unpack55(byte[] header, byte[] body, byte[] hmacKey) throws Exception {
        int endLen = hmacKey != null ? 36 : 8;
        if (body.length < endLen + 4) throw new Exception("mensaje corto");
        Msg m = new Msg();
        m.retcode = ByteBuffer.wrap(body, 0, 4).getInt();
        // el código de respuesta no siempre viene: si el resto empieza con "{" o "3.", no lo hay
        int start = 4;
        if (body[0] != 0 || body[1] != 0 || body[2] != 0) {
            start = 0;
            m.retcode = 0;
        }
        m.payload = Arrays.copyOfRange(body, start, body.length - endLen);
        return m;
    }

    static byte[] pack66(int seq, int cmd, byte[] raw, byte[] key) throws Exception {
        int len = raw.length + 12 + 16;
        ByteBuffer h = ByteBuffer.allocate(18);
        h.putInt(P66).putShort((short) 0).putInt(seq).putInt(cmd).putInt(len);
        byte[] header = h.array();
        byte[] iv = new byte[12];
        RANDOM.nextBytes(iv);
        byte[] enc = gcmEncrypt(key, iv, raw, Arrays.copyOfRange(header, 4, 18));
        ByteBuffer b = ByteBuffer.allocate(18 + 12 + enc.length + 4);
        b.put(header).put(iv).put(enc).putInt(S66);
        return b.array();
    }

    static Msg unpack66(byte[] rest14, byte[] body, byte[] key) throws Exception {
        byte[] iv = Arrays.copyOfRange(body, 0, 12);
        byte[] enc = Arrays.copyOfRange(body, 12, body.length - 4);
        byte[] raw = gcmDecrypt(key, iv, enc, rest14);
        Msg m = new Msg();
        if (raw.length >= 4 && raw[0] == 0 && raw[1] == 0) {
            m.retcode = ByteBuffer.wrap(raw, 0, 4).getInt();
            m.payload = Arrays.copyOfRange(raw, 4, raw.length);
        } else {
            m.payload = raw;
        }
        return m;
    }

    // ------------------------------------------------------------ cifrado

    static byte[] ecbEncrypt(byte[] key, byte[] data, boolean pad) throws Exception {
        Cipher c = Cipher.getInstance(pad ? "AES/ECB/PKCS5Padding" : "AES/ECB/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"));
        return c.doFinal(data);
    }

    static byte[] ecbDecrypt(byte[] key, byte[] data, boolean pad) throws Exception {
        if (data.length % 16 != 0) throw new Exception("largo cifrado raro");
        Cipher c = Cipher.getInstance("AES/ECB/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"));
        byte[] raw = c.doFinal(data);
        if (pad && raw.length > 0) {
            int n = raw[raw.length - 1] & 0xFF;
            if (n >= 1 && n <= 16) raw = Arrays.copyOf(raw, raw.length - n);
        }
        return raw;
    }

    static byte[] gcmEncrypt(byte[] key, byte[] iv, byte[] data, byte[] aad) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        if (aad != null) c.updateAAD(aad);
        return c.doFinal(data);   // cifrado + etiqueta de 16 bytes
    }

    static byte[] gcmDecrypt(byte[] key, byte[] iv, byte[] encAndTag, byte[] aad) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        if (aad != null) c.updateAAD(aad);
        return c.doFinal(encAndTag);
    }

    static byte[] hmac(byte[] key, byte[] data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    static byte[] concat(byte[] a, byte[] b) {
        byte[] r = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    // ------------------------------------------------------------ buscar en el wifi

    /** Un equipo que avisó que está en tu wifi. */
    static final class Found {
        String id, ip, version, productKey;
    }

    private static byte[] udpKey() throws Exception {
        return MessageDigest.getInstance("MD5").digest("yGAdlopoPVldABfn".getBytes(StandardCharsets.US_ASCII));
    }

    /** Lee un aviso por UDP. Devuelve null si no es de un equipo Tuya. */
    static Found parseBroadcast(byte[] data, int len, String fromIp) {
        try {
            byte[] d = Arrays.copyOf(data, len);
            byte[] k = udpKey();
            String json;
            int prefix = d.length >= 4 ? ByteBuffer.wrap(d).getInt() : 0;
            if (prefix == P55) {
                int plen = ByteBuffer.wrap(d, 12, 4).getInt();
                byte[] body = Arrays.copyOfRange(d, 16, 16 + plen);
                Msg m = unpack55(null, body, null);
                byte[] p = m.payload;
                if (p.length > 0 && p[0] == '{') json = new String(p, StandardCharsets.UTF_8);
                else json = new String(ecbDecrypt(k, p, true), StandardCharsets.UTF_8);
            } else if (prefix == P66) {
                byte[] rest = Arrays.copyOfRange(d, 4, 18);
                int plen = ByteBuffer.wrap(d, 14, 4).getInt();
                byte[] body = Arrays.copyOfRange(d, 18, 18 + plen + 4);
                Msg m = unpack66(rest, body, k);
                json = new String(m.payload, StandardCharsets.UTF_8);
            } else {
                json = new String(ecbDecrypt(k, d, true), StandardCharsets.UTF_8);
            }
            json = json.trim().replace("\u0000", "");
            int a = json.indexOf('{');
            if (a < 0) return null;
            JSONObject j = new JSONObject(json.substring(a));
            Found f = new Found();
            f.id = j.optString("gwId", j.optString("devId", ""));
            f.ip = j.optString("ip", fromIp);
            f.version = j.optString("version", "3.3");
            f.productKey = j.optString("productKey", "");
            return f.id.isEmpty() ? null : f;
        } catch (Exception e) {
            return null;
        }
    }

    /** Escucha unos segundos los avisos que los equipos Tuya mandan solos. */
    static List<Found> scan(int millis) {
        List<Found> found = new ArrayList<>();
        List<Thread> threads = new ArrayList<>();
        for (int port : new int[]{6666, 6667, 7000}) {
            Thread th = new Thread(() -> {
                try (DatagramSocket s = new DatagramSocket(null)) {
                    s.setReuseAddress(true);
                    s.setBroadcast(true);
                    s.bind(new InetSocketAddress(port));
                    s.setSoTimeout(400);
                    long until = System.currentTimeMillis() + millis;
                    byte[] buf = new byte[2048];
                    while (System.currentTimeMillis() < until) {
                        DatagramPacket p = new DatagramPacket(buf, buf.length);
                        try {
                            s.receive(p);
                        } catch (SocketTimeoutException e) {
                            continue;
                        }
                        Found f = parseBroadcast(p.getData(), p.getLength(), p.getAddress().getHostAddress());
                        if (f == null) continue;
                        synchronized (found) {
                            boolean dup = false;
                            for (Found o : found) if (o.id.equals(f.id)) dup = true;
                            if (!dup) found.add(f);
                        }
                    }
                } catch (Exception ignored) {
                }
            });
            th.start();
            threads.add(th);
        }
        for (Thread th : threads) {
            try {
                th.join(millis + 1500);
            } catch (InterruptedException ignored) {
            }
        }
        return found;
    }
}
