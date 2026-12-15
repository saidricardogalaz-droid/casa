package com.jueves.asistente;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.ParcelUuid;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Habla por Bluetooth con equipos Tuya que no tienen wifi (las ampolletas
 * "solo Bluetooth"). Usa el protocolo Bluetooth de Tuya de punto a punto:
 * mensajes cifrados con la clave local que da la nube de Tuya.
 *
 * Sin garantía: hay ampolletas Tuya que usan "Bluetooth Mesh" (otro idioma
 * distinto); con esas Jueves lo detecta y lo dice en vez de quedarse pegado.
 */
final class TuyaBle {

    private TuyaBle() {
    }

    static final UUID SERVICE_ADV = UUID.fromString("0000a201-0000-1000-8000-00805f9b34fb");
    static final UUID SERVICE = UUID.fromString("00001910-0000-1000-8000-00805f9b34fb");
    static final UUID NOTIFY = UUID.fromString("00002b10-0000-1000-8000-00805f9b34fb");
    static final UUID WRITE = UUID.fromString("00002b11-0000-1000-8000-00805f9b34fb");
    static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    // Bluetooth Mesh (el otro idioma, que Jueves no habla)
    static final UUID MESH_PROV = UUID.fromString("00001827-0000-1000-8000-00805f9b34fb");
    static final UUID MESH_PROXY = UUID.fromString("00001828-0000-1000-8000-00805f9b34fb");
    static final int MANUFACTURER = 0x07D0;

    static final int CODE_INFO = 0x0000, CODE_PAIR = 0x0001, CODE_DPS = 0x0002, CODE_DPS_V4 = 0x0027;
    static final int GATT_MTU = 20;

    static final String MESH = "mesh", NOT_FOUND = "no la encontré", NO_PERMISSION = "permiso", OFF = "apagado";

    // ------------------------------------------------------------ piezas puras (con pruebas)

    /** CRC-16 (el mismo de Modbus) que usa Tuya al final de cada mensaje. */
    static int crc16(byte[] data, int len) {
        int crc = 0xFFFF;
        for (int i = 0; i < len; i++) {
            crc ^= data[i] & 0xFF;
            for (int b = 0; b < 8; b++) {
                boolean odd = (crc & 1) != 0;
                crc >>>= 1;
                if (odd) crc ^= 0xA001;
            }
        }
        return crc & 0xFFFF;
    }

    static byte[] varint(int value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (value > 0x7F) {
            out.write((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.write(value);
        return out.toByteArray();
    }

    static byte[] md5(byte[] data) {
        try {
            return MessageDigest.getInstance("MD5").digest(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] loginKey(String localKey) {
        return md5(first6(localKey));
    }

    static byte[] sessionKey(String localKey, byte[] srand) {
        byte[] k = first6(localKey);
        byte[] both = Arrays.copyOf(k, k.length + srand.length);
        System.arraycopy(srand, 0, both, k.length, srand.length);
        return md5(both);
    }

    static byte[] first6(String localKey) {
        String k = localKey.length() > 6 ? localKey.substring(0, 6) : localKey;
        return k.getBytes(StandardCharsets.UTF_8);
    }

    static byte[] aes(int mode, byte[] key, byte[] iv, byte[] data) throws Exception {
        Cipher c = Cipher.getInstance("AES/CBC/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
        return c.doFinal(data);
    }

    /** Arma un mensaje: cabecera + datos + crc, relleno, cifrado y cortado en trozos de 20 bytes. */
    static List<byte[]> frame(int seq, int responseTo, int code, byte[] data, byte[] key, int flag,
                              int protocol, byte[] iv) throws Exception {
        ByteBuffer raw = ByteBuffer.allocate(12 + data.length + 2 + 16);
        raw.putInt(seq).putInt(responseTo).putShort((short) code).putShort((short) data.length).put(data);
        byte[] head = Arrays.copyOf(raw.array(), raw.position());
        raw.putShort((short) crc16(head, head.length));
        int len = raw.position();
        int padded = (len + 15) / 16 * 16;
        byte[] plain = Arrays.copyOf(raw.array(), padded);
        byte[] enc = aes(Cipher.ENCRYPT_MODE, key, iv, plain);
        byte[] all = new byte[1 + 16 + enc.length];
        all[0] = (byte) flag;
        System.arraycopy(iv, 0, all, 1, 16);
        System.arraycopy(enc, 0, all, 17, enc.length);

        List<byte[]> out = new ArrayList<>();
        int pos = 0, n = 0;
        while (pos < all.length) {
            ByteArrayOutputStream p = new ByteArrayOutputStream();
            p.write(varint(n), 0, varint(n).length);
            if (n == 0) {
                byte[] l = varint(all.length);
                p.write(l, 0, l.length);
                p.write((protocol << 4) & 0xFF);
            }
            int take = Math.min(GATT_MTU - p.size(), all.length - pos);
            p.write(all, pos, take);
            out.add(p.toByteArray());
            pos += take;
            n++;
        }
        return out;
    }

    /** Un mensaje que llegó, ya descifrado. */
    static final class Packet {
        int seq, responseTo, code;
        byte[] data;
    }

    /** Junta los trozos que van llegando hasta tener el mensaje entero. */
    static final class Joiner {
        private ByteArrayOutputStream buf;
        private int expected = -1, next = 0;

        /** Devuelve el mensaje entero (aún cifrado) o null si faltan trozos. */
        byte[] add(byte[] part) {
            int[] pos = {0};
            int n = readVarint(part, pos);
            if (n == 0) {
                buf = new ByteArrayOutputStream();
                expected = readVarint(part, pos);
                pos[0]++; // versión del protocolo
                next = 0;
            } else if (buf == null || n != next) {
                buf = null;
                return null;
            }
            next = n + 1;
            buf.write(part, pos[0], part.length - pos[0]);
            if (buf.size() >= expected) {
                byte[] whole = Arrays.copyOf(buf.toByteArray(), expected);
                buf = null;
                return whole;
            }
            return null;
        }
    }

    static int readVarint(byte[] b, int[] pos) {
        int value = 0, shift = 0;
        while (pos[0] < b.length) {
            int x = b[pos[0]++] & 0xFF;
            value |= (x & 0x7F) << shift;
            if ((x & 0x80) == 0) break;
            shift += 7;
        }
        return value;
    }

    /** Descifra un mensaje entero; keys[4] = clave de entrada, keys[5] = clave de la sesión. */
    static Packet open(byte[] whole, byte[] loginKey, byte[] sessionKey) throws Exception {
        int flag = whole[0] & 0xFF;
        byte[] key = flag == 4 ? loginKey : flag == 5 ? sessionKey : null;
        if (key == null) throw new Exception("clave desconocida " + flag);
        byte[] iv = Arrays.copyOfRange(whole, 1, 17);
        byte[] plain = aes(Cipher.DECRYPT_MODE, key, iv, Arrays.copyOfRange(whole, 17, whole.length));
        ByteBuffer b = ByteBuffer.wrap(plain);
        Packet p = new Packet();
        p.seq = b.getInt();
        p.responseTo = b.getInt();
        p.code = b.getShort() & 0xFFFF;
        int len = b.getShort() & 0xFFFF;
        if (len > plain.length - 14) throw new Exception("mensaje cortado");
        p.data = Arrays.copyOfRange(plain, 12, 12 + len);
        int crc = ((plain[12 + len] & 0xFF) << 8) | (plain[13 + len] & 0xFF);
        if (crc != crc16(plain, 12 + len)) throw new Exception("mensaje dañado");
        return p;
    }

    /** Arma los datos de una orden (formato 3): número, tipo, largo y valor de cada función. */
    static byte[] dps(JSONArray items, boolean v4) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (v4) {
            // formato 4: empieza con 0 y el largo va en dos bytes
            out.write(0);
        }
        for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            int id = it.optInt("dp");
            int type = it.optInt("type");
            byte[] v = value(type, it.opt("value"));
            out.write(id);
            out.write(type);
            if (v4) out.write((v.length >> 8) & 0xFF);
            out.write(v.length & 0xFF);
            out.write(v, 0, v.length);
        }
        return out.toByteArray();
    }

    static byte[] value(int type, Object v) {
        switch (type) {
            case 1: // sí / no
                return new byte[]{(byte) (Boolean.TRUE.equals(v) || "true".equals(String.valueOf(v)) ? 1 : 0)};
            case 2: { // número
                int n = v instanceof Number ? ((Number) v).intValue() : Integer.parseInt(String.valueOf(v));
                return ByteBuffer.allocate(4).putInt(n).array();
            }
            case 4: { // lista de opciones: va el número de la opción
                int n = v instanceof Number ? ((Number) v).intValue() : Integer.parseInt(String.valueOf(v));
                if (n > 0xFFFF) return ByteBuffer.allocate(4).putInt(n).array();
                if (n > 0xFF) return ByteBuffer.allocate(2).putShort((short) n).array();
                return new byte[]{(byte) n};
            }
            default: // texto
                return String.valueOf(v).getBytes(StandardCharsets.UTF_8);
        }
    }

    /** Convierte la orden de Jueves (códigos de la nube) en funciones con número y tipo. */
    static JSONArray items(Home.Device d, JSONObject codes) {
        JSONArray out = new JSONArray();
        JSONObject types = d.extra.optJSONObject("types");
        JSONObject enums = d.extra.optJSONObject("enums");
        Iterator<String> it = codes.keys();
        while (it.hasNext()) {
            String code = it.next();
            String dp = d.dps.optString(code, "");
            if (dp.isEmpty() || dp.equals("null")) continue;
            Object v = Home.localValue(code, codes.opt(code));
            String t = types != null ? types.optString(code, "") : "";
            int type;
            if (t.equalsIgnoreCase("Boolean") || v instanceof Boolean) type = 1;
            else if (t.equalsIgnoreCase("Enum")) {
                type = 4;
                JSONArray range = enums != null ? enums.optJSONArray(code) : null;
                int idx = 0;
                if (range != null) for (int i = 0; i < range.length(); i++) {
                    if (range.optString(i).equals(String.valueOf(v))) idx = i;
                }
                v = idx;
            } else if (t.equalsIgnoreCase("Integer") || v instanceof Number) type = 2;
            else type = 3;
            try {
                out.put(new JSONObject().put("dp", Integer.parseInt(dp)).put("type", type).put("value", v));
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    /** Saca el número de equipo (uuid) que va escondido en el aviso Bluetooth. */
    static String uuidFromAdvert(byte[] serviceData, byte[] manufacturer) {
        if (serviceData == null || manufacturer == null || serviceData.length < 2 || manufacturer.length < 22) return null;
        try {
            byte[] product = Arrays.copyOfRange(serviceData, 1, serviceData.length);
            byte[] key = md5(product);
            byte[] enc = Arrays.copyOfRange(manufacturer, 6, 6 + 16);
            byte[] plain = aes(Cipher.DECRYPT_MODE, key, key, enc);
            int end = 0;
            while (end < plain.length && plain[end] != 0) end++;
            return new String(plain, 0, end, StandardCharsets.US_ASCII);
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------ Bluetooth de verdad

    static boolean allowed(Context c) {
        if (Build.VERSION.SDK_INT >= 31) {
            return c.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                    && c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        }
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    static String[] permissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            return new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT};
        }
        return new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }

    /** Para mostrarle a la persona: qué pasó si no resultó. */
    static String explain(String err) {
        if (err == null) return null;
        switch (err) {
            case MESH:
                return "esa luz usa Bluetooth Mesh, y eso solo lo maneja la app Tuya o un gateway Bluetooth de Tuya";
            case NOT_FOUND:
                return "no la encontré por Bluetooth. Acércate a la luz, revisa que esté con corriente y que la app Tuya esté cerrada";
            case NO_PERMISSION:
                return "me falta el permiso de Bluetooth. Ábreme en Mi casa y te lo pido";
            case OFF:
                return "tienes el Bluetooth apagado";
            default:
                return "no respondió por Bluetooth (" + err + ")";
        }
    }

    /** Manda la orden por Bluetooth. Devuelve null si resultó, o el problema. */
    static String send(Context c, Home.Device d, JSONObject codes) {
        try {
            return sendNow(c, d, codes);
        } catch (SecurityException e) {
            return NO_PERMISSION;
        } catch (Throwable e) {
            return "no respondió por Bluetooth. Acércate a la luz y prueba de nuevo";
        }
    }

    @SuppressLint("MissingPermission")
    private static String sendNow(Context c, Home.Device d, JSONObject codes) {
        String uuid = d.extra.optString("uuid", "");
        if (uuid.isEmpty() || d.key.isEmpty()) return "faltan datos de la nube; vuelve a traer tus equipos";
        if (!allowed(c)) return NO_PERMISSION;
        BluetoothManager bm = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter ad = bm != null ? bm.getAdapter() : null;
        if (ad == null || !ad.isEnabled()) return OFF;
        JSONArray items = items(d, codes);
        if (items.length() == 0) return "no sé qué número tiene esa función";

        String mac = d.extra.optString("mac", "");
        String found = mac.isEmpty() ? null : mac;
        if (found == null) {
            String[] r = scan(ad, uuid, 7000);
            if (r[1] != null) return r[1];
            found = r[0];
            try {
                d.extra.put("mac", found);
            } catch (Exception ignored) {
            }
        }
        String err = talk(c, ad.getRemoteDevice(found), d, uuid, items);
        if (err != null && !mac.isEmpty()) {
            // a lo mejor cambió de dirección: la busco otra vez
            String[] r = scan(ad, uuid, 6000);
            if (r[0] != null && !r[0].equals(mac)) {
                try {
                    d.extra.put("mac", r[0]);
                } catch (Exception ignored) {
                }
                err = talk(c, ad.getRemoteDevice(r[0]), d, uuid, items);
            }
        }
        return err;
    }

    /** Busca la ampolleta: devuelve {dirección, null} o {null, problema}. */
    @SuppressLint("MissingPermission")
    private static String[] scan(BluetoothAdapter ad, String uuid, long ms) {
        BluetoothLeScanner sc = ad.getBluetoothLeScanner();
        if (sc == null) return new String[]{null, OFF};
        final String[] hit = {null};
        final boolean[] mesh = {false};
        final List<String> tuyas = new ArrayList<>();
        final Object lock = new Object();
        ScanCallback cb = new ScanCallback() {
            @Override
            public void onScanResult(int type, ScanResult r) {
                ScanRecord rec = r.getScanRecord();
                if (rec == null) return;
                String addr = r.getDevice().getAddress();
                byte[] sd = rec.getServiceData(new ParcelUuid(SERVICE_ADV));
                byte[] md = rec.getManufacturerSpecificData(MANUFACTURER);
                synchronized (lock) {
                    if (sd != null || md != null) {
                        if (!tuyas.contains(addr)) tuyas.add(addr);
                        if (uuid.equals(uuidFromAdvert(sd, md))) {
                            hit[0] = addr;
                            lock.notifyAll();
                        }
                    }
                    List<ParcelUuid> ids = rec.getServiceUuids();
                    if (ids != null && (ids.contains(new ParcelUuid(MESH_PROV)) || ids.contains(new ParcelUuid(MESH_PROXY)))) {
                        mesh[0] = true;
                    }
                }
            }
        };
        try {
            sc.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb);
            long end = System.currentTimeMillis() + ms;
            synchronized (lock) {
                while (hit[0] == null && System.currentTimeMillis() < end) lock.wait(Math.max(1, end - System.currentTimeMillis()));
            }
        } catch (Exception e) {
            return new String[]{null, String.valueOf(e.getMessage())};
        } finally {
            try {
                sc.stopScan(cb);
            } catch (Exception ignored) {
            }
        }
        synchronized (lock) {
            if (hit[0] != null) return new String[]{hit[0], null};
            // si hay un solo equipo Tuya por Bluetooth cerca, es casi seguro ese
            if (tuyas.size() == 1) return new String[]{tuyas.get(0), null};
            if (mesh[0]) return new String[]{null, MESH};
        }
        return new String[]{null, NOT_FOUND};
    }

    /** Conecta, entra con la clave, se empareja y manda la orden. */
    @SuppressLint("MissingPermission")
    private static String talk(Context c, BluetoothDevice dev, Home.Device d, String uuid, JSONArray items) {
        final BlockingQueue<Object> events = new LinkedBlockingQueue<>();
        final Joiner joiner = new Joiner();
        BluetoothGattCallback cb = new BluetoothGattCallback() {
            @Override
            public void onConnectionStateChange(BluetoothGatt g, int status, int state) {
                events.add(state == BluetoothProfile.STATE_CONNECTED ? "connected" : "gone");
            }

            @Override
            public void onServicesDiscovered(BluetoothGatt g, int status) {
                events.add("services");
            }

            @Override
            public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor desc, int status) {
                events.add("notify");
            }

            @Override
            public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic ch, int status) {
                events.add("wrote");
            }

            @Override
            @SuppressWarnings("deprecation")
            public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch) {
                byte[] whole = joiner.add(ch.getValue());
                if (whole != null) events.add(whole);
            }
        };
        BluetoothGatt g = null;
        try {
            g = dev.connectGatt(c, false, cb, BluetoothDevice.TRANSPORT_LE);
            if (!"connected".equals(wait(events, 9000, "connected"))) return "no se dejó conectar";
            g.discoverServices();
            if (wait(events, 6000, "services") == null) return "no mostró sus servicios";
            BluetoothGattService s = g.getService(SERVICE);
            if (s == null) {
                if (g.getService(MESH_PROXY) != null || g.getService(MESH_PROV) != null) return MESH;
                return "no es un equipo Bluetooth de Tuya";
            }
            BluetoothGattCharacteristic notify = s.getCharacteristic(NOTIFY), write = s.getCharacteristic(WRITE);
            if (notify == null || write == null) return "no es un equipo Bluetooth de Tuya";
            g.setCharacteristicNotification(notify, true);
            BluetoothGattDescriptor desc = notify.getDescriptor(CCCD);
            if (desc != null) {
                setValue(desc);
                g.writeDescriptor(desc);
                wait(events, 3000, "notify");
            }

            byte[] login = loginKey(d.key);
            Session st = new Session(g, write, events, login);
            // 1) pide sus datos: de ahí sale la clave de esta conversación
            Packet info = st.ask(CODE_INFO, new byte[0], 4);
            if (info == null || info.data.length < 12) return "no contestó al saludo";
            st.protocol = info.data[2] & 0xFF;
            st.session = sessionKey(d.key, Arrays.copyOfRange(info.data, 6, 12));
            // 2) se empareja (si ya estaba, contesta que sí igual)
            byte[] pair = new byte[44];
            byte[] parts = (uuid + new String(first6(d.key), StandardCharsets.UTF_8) + d.id).getBytes(StandardCharsets.UTF_8);
            System.arraycopy(parts, 0, pair, 0, Math.min(44, parts.length));
            Packet pr = st.ask(CODE_PAIR, pair, 5);
            if (pr == null) return "no aceptó emparejarse";
            if (pr.data.length > 0 && pr.data[0] != 0 && pr.data[0] != 2) return "no aceptó emparejarse";
            // 3) la orden
            boolean v4 = st.protocol >= 4;
            Packet ok = st.ask(v4 ? CODE_DPS_V4 : CODE_DPS, dps(items, v4), 5);
            if (ok == null) return "no confirmó la orden";
            return null;
        } catch (Exception e) {
            return String.valueOf(e.getMessage());
        } finally {
            if (g != null) {
                try {
                    g.disconnect();
                    g.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static void setValue(BluetoothGattDescriptor desc) {
        desc.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
    }

    private static Object wait(BlockingQueue<Object> q, long ms, String want) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (true) {
            long left = end - System.currentTimeMillis();
            if (left <= 0) return null;
            Object o = q.poll(left, TimeUnit.MILLISECONDS);
            if (o == null) return null;
            if ("gone".equals(o)) return "gone";
            if (want.equals(o)) return o;
        }
    }

    /** Una conversación ya conectada. */
    private static final class Session {
        final BluetoothGatt g;
        final BluetoothGattCharacteristic write;
        final BlockingQueue<Object> events;
        final byte[] login;
        byte[] session;
        int protocol = 2, seq = 1;
        final SecureRandom random = new SecureRandom();

        Session(BluetoothGatt g, BluetoothGattCharacteristic write, BlockingQueue<Object> events, byte[] login) {
            this.g = g;
            this.write = write;
            this.events = events;
            this.login = login;
        }

        @SuppressLint("MissingPermission")
        @SuppressWarnings("deprecation")
        Packet ask(int code, byte[] data, int flag) throws Exception {
            byte[] iv = new byte[16];
            random.nextBytes(iv);
            int mySeq = seq++;
            byte[] key = flag == 4 ? login : session;
            for (byte[] part : frame(mySeq, 0, code, data, key, flag, protocol, iv)) {
                write.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
                write.setValue(part);
                if (!g.writeCharacteristic(write)) {
                    Thread.sleep(60);
                    if (!g.writeCharacteristic(write)) throw new Exception("no pude escribirle");
                }
                waitFor("wrote", 1500);
            }
            long end = System.currentTimeMillis() + 6000;
            while (System.currentTimeMillis() < end) {
                Object o = events.poll(end - System.currentTimeMillis(), TimeUnit.MILLISECONDS);
                if (o == null) break;
                if ("gone".equals(o)) throw new Exception("se desconectó");
                if (!(o instanceof byte[])) continue;
                Packet p = open((byte[]) o, login, session);
                if (p.responseTo == mySeq) return p;
            }
            return null;
        }

        private void waitFor(String what, long ms) throws InterruptedException {
            long end = System.currentTimeMillis() + ms;
            List<Object> keep = new ArrayList<>();
            while (System.currentTimeMillis() < end) {
                Object o = events.poll(end - System.currentTimeMillis(), TimeUnit.MILLISECONDS);
                if (o == null) break;
                if (what.equals(o)) break;
                keep.add(o);
            }
            events.addAll(keep);
        }
    }
}
