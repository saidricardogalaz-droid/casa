package com.jueves.asistente;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * El candado de la conexión con Jueves en el PC. Igual que en el PC (Link.cs): con el código de
 * emparejamiento se sacan el canal y las dos claves; cada mensaje va comprimido, cifrado y firmado,
 * así nadie más lo puede leer ni cambiar. No usa nada de Android para poder probarse solo.
 */
final class PcCrypto {

    final String topic;
    private final byte[] aes, mac;

    private PcCrypto(String topic, byte[] aes, byte[] mac) {
        this.topic = topic;
        this.aes = aes;
        this.mac = mac;
    }

    /** "juev-abcd-..." → "JUEVABCD...": solo letras y números, en mayúsculas. */
    static String normal(String code) {
        StringBuilder b = new StringBuilder();
        if (code != null) for (char c : code.toUpperCase(Locale.ROOT).toCharArray())
            if (Character.isLetterOrDigit(c)) b.append(c);
        return b.toString();
    }

    /** Un código válido: JUEV y 16 letras o números más. */
    static boolean valid(String code) {
        String n = normal(code);
        return n.length() == 20 && n.startsWith("JUEV");
    }

    static PcCrypto of(String code) {
        try {
            String n = normal(code);
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            String topic = "jueves-" + hex(sha.digest(("t:" + n).getBytes(StandardCharsets.UTF_8))).substring(0, 20);
            byte[] aes = sha.digest(("k:" + n).getBytes(StandardCharsets.UTF_8));
            byte[] mac = sha.digest(("m:" + n).getBytes(StandardCharsets.UTF_8));
            return new PcCrypto(topic, aes, mac);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * La llave para comparar datos con el PC: minúsculas, sin tildes (la ñ pasa a n) y solo letras,
     * números y espacios. Tiene que dar lo mismo que Text.Key en el PC.
     */
    static String key(String s) {
        if (s == null) return "";
        String t = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return t.replaceAll("[^a-z0-9 ]+", " ").replaceAll("\\s+", " ").trim();
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format(Locale.ROOT, "%02x", x & 0xff));
        return s.toString();
    }

    String seal(String json) {
        try {
            Deflater z = new Deflater(Deflater.BEST_COMPRESSION, true);
            z.setInput(json.getBytes(StandardCharsets.UTF_8));
            z.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            while (!z.finished()) out.write(buf, 0, z.deflate(buf));
            z.end();
            byte[] iv = new byte[16];
            new SecureRandom().nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aes, "AES"), new IvParameterSpec(iv));
            byte[] ct = c.doFinal(out.toByteArray());
            byte[] body = new byte[16 + ct.length];
            System.arraycopy(iv, 0, body, 0, 16);
            System.arraycopy(ct, 0, body, 16, ct.length);
            Mac h = Mac.getInstance("HmacSHA256");
            h.init(new SecretKeySpec(mac, "HmacSHA256"));
            byte[] tag = h.doFinal(body);
            byte[] all = Arrays.copyOf(body, body.length + 32);
            System.arraycopy(tag, 0, all, body.length, 32);
            return Base64.getEncoder().encodeToString(all);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** El JSON, o null si no viene de tu PC (firma mala o código distinto). */
    String open(String wire) {
        try {
            byte[] all = Base64.getDecoder().decode(wire.trim());
            if (all.length < 16 + 16 + 32) return null;
            byte[] body = Arrays.copyOf(all, all.length - 32);
            byte[] tag = Arrays.copyOfRange(all, all.length - 32, all.length);
            Mac h = Mac.getInstance("HmacSHA256");
            h.init(new SecretKeySpec(mac, "HmacSHA256"));
            if (!MessageDigest.isEqual(h.doFinal(body), tag)) return null;
            Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aes, "AES"), new IvParameterSpec(body, 0, 16));
            byte[] plain = c.doFinal(body, 16, body.length - 16);
            Inflater z = new Inflater(true);
            // Con nowrap, Inflater pide un byte de relleno al final para terminar bien.
            byte[] in = Arrays.copyOf(plain, plain.length + 1);
            z.setInput(in);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            while (!z.finished()) {
                int n = z.inflate(buf);
                if (n == 0 && (z.needsInput() || z.needsDictionary())) break;
                out.write(buf, 0, n);
                if (out.size() > 4_000_000) return null;
            }
            z.end();
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }
}
