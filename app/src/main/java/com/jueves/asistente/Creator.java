package com.jueves.asistente;

import android.Manifest;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Crea archivos: PDF y Word (docx) a partir de un texto, e imágenes a partir de una
 * descripción. Todo queda en el teléfono, en Descargas/Jueves (documentos) y en
 * Imágenes/Jueves (imágenes).
 *
 * El texto de los documentos usa un formato simple:
 *   "# Título", "## Sección", "- punto de lista", y párrafos normales.
 */
final class Creator {

    static final String PDF = "application/pdf";
    static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    static final String JPG = "image/jpeg";
    static final String CSV = "text/csv";
    static final String TXT = "text/plain";

    /** Error que se dice en voz alta tal cual. */
    static final class CreateException extends Exception {
        boolean waitFirst;
        CreateException(String message) {
            super(message);
        }
    }

    private interface Writer {
        void write(OutputStream out) throws Exception;
    }

    private Creator() {
    }

    static String capital(String s) {
        String t = s == null ? "" : s.trim();
        if (t.isEmpty()) return "Documento de Jueves";
        return Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }

    /** Nombre de archivo seguro: "La fotosíntesis" -> "La fotosíntesis 2026-12-12 21-50". */
    static String fileName(String title, String ext) {
        String base = title.replaceAll("[\\\\/:*?\"<>|\\n\\r\\t]", " ").replaceAll("\\s+", " ").trim();
        if (base.length() > 50) base = base.substring(0, 50).trim();
        if (base.isEmpty()) base = "Jueves";
        return base + " " + new SimpleDateFormat("yyyy-MM-dd HH-mm", TextTools.ES).format(new Date()) + "." + ext;
    }

    // ------------------------------------------------------------ PDF y Word

    static Uri pdf(Context ctx, String text, String fallbackTitle) throws Exception {
        final List<Doc.Block> blocks = Doc.parse(text, fallbackTitle);
        String name = fileName(blocks.get(0).text, "pdf");
        Uri uri = save(ctx, name, PDF, false, out -> Doc.writePdf(ctx, blocks, out));
        remember(ctx, uri, name, PDF);
        return uri;
    }

    static Uri docx(Context ctx, String text, String fallbackTitle) throws Exception {
        final List<Doc.Block> blocks = Doc.parse(text, fallbackTitle);
        String name = fileName(blocks.get(0).text, "docx");
        Uri uri = save(ctx, name, DOCX, false, out -> Doc.writeDocx(blocks, out));
        remember(ctx, uri, name, DOCX);
        return uri;
    }

    // ------------------------------------------------------------ PowerPoint y gráficos

    static Uri pptx(Context ctx, Slides.Deck deck) throws Exception {
        String name = fileName(deck.title, "pptx");
        Uri uri = save(ctx, name, Slides.MIME, false, out -> Slides.write(deck, out));
        remember(ctx, uri, name, Slides.MIME);
        return uri;
    }

    // ------------------------------------------------------------ Excel, CSV y texto

    static Uri xlsx(Context ctx, Xlsx.Book book) throws Exception {
        String name = fileName(book.title, "xlsx");
        Uri uri = save(ctx, name, Xlsx.MIME, false, out -> Xlsx.write(book, out));
        remember(ctx, uri, name, Xlsx.MIME);
        return uri;
    }

    /** CSV con punto y coma y coma decimal, como lo abre Excel en español; con BOM para las tildes. */
    static Uri csv(Context ctx, Xlsx.Book book) throws Exception {
        String name = fileName(book.title, "csv");
        final String body = csvText(book.sheets.get(0));
        Uri uri = save(ctx, name, CSV, false, out -> {
            out.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
            out.write(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        });
        remember(ctx, uri, name, CSV);
        return uri;
    }

    static String csvText(Xlsx.Sheet s) {
        StringBuilder b = new StringBuilder();
        for (int c = 0; c < s.columns.size(); c++) b.append(c > 0 ? ";" : "").append(csvCell(s.columns.get(c)));
        b.append("\r\n");
        for (List<Object> row : s.rows) {
            for (int c = 0; c < s.columns.size(); c++) {
                Object v = c < row.size() ? row.get(c) : "";
                Double d = Xlsx.number(v);
                String t = d != null ? (d == Math.rint(d) ? String.valueOf(d.longValue()) : String.valueOf(d).replace('.', ','))
                        : String.valueOf(v);
                b.append(c > 0 ? ";" : "").append(csvCell(t));
            }
            b.append("\r\n");
        }
        return b.toString();
    }

    private static String csvCell(String t) {
        if (t.contains(";") || t.contains("\"") || t.contains("\n") || t.contains("\r")) {
            return "\"" + t.replace("\"", "\"\"") + "\"";
        }
        return t;
    }

    /** Un .txt simple: título, secciones en mayúscula y puntos con guion. */
    static Uri txt(Context ctx, String text, String fallbackTitle) throws Exception {
        final List<Doc.Block> blocks = Doc.parse(text, fallbackTitle);
        String name = fileName(blocks.get(0).text, "txt");
        final String body = plain(text);
        Uri uri = save(ctx, name, TXT, false, out -> out.write(body.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        remember(ctx, uri, name, TXT);
        return uri;
    }

    static String plain(String md) {
        StringBuilder b = new StringBuilder();
        for (String line : md.replace("\r", "").split("\n")) {
            String l = line.replaceAll("\\*\\*(.+?)\\*\\*", "$1").replaceAll("(?<![\\w*])\\*(\\S.*?)\\*", "$1");
            if (l.startsWith("## ")) b.append("\n").append(l.substring(3).trim().toUpperCase(new java.util.Locale("es"))).append("\n");
            else if (l.startsWith("# ")) {
                String t = l.substring(2).trim();
                b.append(t).append("\n").append(new String(new char[Math.min(60, t.length())]).replace('\0', '=')).append("\n");
            } else if (l.startsWith("* ")) b.append("- ").append(l.substring(2)).append("\n");
            else b.append(l).append("\n");
        }
        return b.toString().replaceAll("\n{3,}", "\n\n").trim() + "\n";
    }

    /** Abre el archivo en Canva si está instalado (Canva importa PowerPoint gratis). */
    static boolean openInCanva(Context ctx, Uri uri, String mime) {
        Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).setPackage("com.canva.editor")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(i);
            return true;
        } catch (Exception e) {
            Intent send = new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                    .setPackage("com.canva.editor")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                ctx.startActivity(send);
                return true;
            } catch (Exception e2) {
                return false;
            }
        }
    }

    /** Guarda una imagen ya hecha (un gráfico) en Imágenes/Jueves. */
    static Uri picture(Context ctx, byte[] jpeg, String title) throws Exception {
        String name = fileName(capital(title), "jpg");
        Uri uri = save(ctx, name, JPG, true, out -> out.write(jpeg));
        remember(ctx, uri, name, JPG);
        return uri;
    }

    /** Qué hizo la última imagen: "nano" (Nano Banana con tu clave) o "free" (el servicio gratis). */
    static volatile String lastEngine = "free";

    /** Pasa un PNG (lo que devuelve Gemini) a JPEG de buena calidad, que es lo que guarda Jueves. */
    static byte[] toJpeg(byte[] any) {
        if (any != null && any.length > 2 && (any[0] & 0xFF) == 0xFF && (any[1] & 0xFF) == 0xD8) return any;
        android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeByteArray(any, 0, any == null ? 0 : any.length);
        if (bm == null) return null;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, out);
        bm.recycle();
        return out.toByteArray();
    }

    /** La forma que pide Gemini según lo que dijiste. */
    static String aspect(String shape) {
        String s = shape == null ? "" : shape.toLowerCase(java.util.Locale.ROOT);
        if (s.matches(".*(fondo de pantalla|wallpaper|vertical|para el celular|historia de instagram|para el telefono|poster|afiche).*")) return "9:16";
        if (s.matches(".*(horizontal|portada|banner|paisaje|para el computador|presentacion|youtube|fondo para el pc).*")) return "16:9";
        return "1:1";
    }

    /**
     * Imagen para la portada de una presentación: primero Nano Banana con tu clave, si no el servicio gratis.
     * null si ninguno respondió a tiempo (la presentación sale igual, con los anillos de Jueves).
     */
    static byte[] coverImage(String key, String englishPrompt) {
        if (englishPrompt == null || englishPrompt.trim().isEmpty()) return null;
        String prompt = withQuality(englishPrompt) + ", no text, no letters";
        if (key != null && !key.isEmpty()) {
            byte[] b = Gemini.nanoBanana(key, prompt, "4:5", null);
            if (b != null) return toJpeg(b);
        }
        try {
            return fetchImage(prompt, 1024, 1280, key == null || key.isEmpty(), System.currentTimeMillis() + 60_000);
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------ imágenes

    private static final Random random = new Random();

    /**
     * Pide la imagen a Pollinations (gratis y sin cuenta). Puede tardar un rato, y sin cuenta
     * deja hacer una imagen cada cerca de un minuto.
     * @param englishPrompt la descripción, mejor en inglés
     * @param title cómo se llama el archivo (en español)
     */
    static Uri image(Context ctx, String englishPrompt, String title) throws Exception {
        return image(ctx, englishPrompt, title, "", false);
    }

    /**
     * @param shape lo que pediste, para elegir la forma: vertical para fondos de pantalla, horizontal para portadas
     * @param enhance true si no hay Gemini: el servicio mejora la descripción por su cuenta
     */
    static Uri image(Context ctx, String englishPrompt, String title, String shape, boolean enhance) throws Exception {
        return image(ctx, englishPrompt, title, shape, enhance, null);
    }

    /** Con tu clave de Gemini prueba primero Nano Banana; si tu clave no lo trae, usa el servicio gratis. */
    static Uri image(Context ctx, String englishPrompt, String title, String shape, boolean enhance, String key)
            throws Exception {
        if (key != null && !key.isEmpty()) {
            byte[] nano = Gemini.nanoBanana(key, withQuality(englishPrompt), aspect(shape), null);
            byte[] jpg = nano == null ? null : toJpeg(nano);
            if (jpg != null) {
                lastEngine = "nano";
                String name = fileName(capital(title), "jpg");
                Uri uri = save(ctx, name, JPG, true, out -> out.write(jpg));
                remember(ctx, uri, name, JPG);
                return uri;
            }
        }
        lastEngine = "free";
        String s = shape == null ? "" : shape.toLowerCase(java.util.Locale.ROOT);
        // Tamaño grande primero; si el servicio no lo acepta, el de siempre.
        int[][] sizes = {{1536, 1536}, {1024, 1024}};
        if (s.matches(".*(fondo de pantalla|wallpaper|vertical|para el celular|historia de instagram|para el telefono|poster|afiche).*")) {
            sizes = new int[][]{{1152, 2048}, {768, 1344}};
        } else if (s.matches(".*(horizontal|portada|banner|paisaje|para el computador|presentacion|youtube|fondo para el pc).*")) {
            sizes = new int[][]{{2048, 1152}, {1344, 768}};
        }
        String prompt = withQuality(englishPrompt);
        byte[] bytes = null;
        CreateException last = null;
        long deadline = System.currentTimeMillis() + 170_000;
        for (int attempt = 0; attempt < 3 && bytes == null; attempt++) {
            int[] size = sizes[Math.min(attempt, sizes.length - 1)];
            try {
                bytes = fetchImage(prompt, size[0], size[1], enhance, deadline);
            } catch (CreateException e) {
                last = e;
                if (e.waitFirst || System.currentTimeMillis() > deadline - 20_000) break;
            } catch (java.io.IOException e) {
                last = new CreateException("El servicio de imágenes no respondió a tiempo. Prueba otra vez.");
                if (System.currentTimeMillis() > deadline - 20_000) break;
            }
        }
        if (bytes == null) throw last != null ? last : new CreateException("No pude hacer la imagen.");
        String name = fileName(capital(title), "jpg");
        final byte[] ready = bytes;
        Uri uri = save(ctx, name, JPG, true, out -> out.write(ready));
        remember(ctx, uri, name, JPG);
        return uri;
    }

    /** Lo que pide nitidez y buen acabado, sin repetir lo que la descripción ya dice. */
    static String withQuality(String prompt) {
        String p = prompt == null ? "" : prompt.trim().replaceAll("[\\s.,]+$", "");
        String low = p.toLowerCase(java.util.Locale.ROOT);
        StringBuilder b = new StringBuilder(p);
        if (!low.contains("detail")) b.append(", highly detailed");
        if (!low.contains("sharp")) b.append(", sharp focus, crisp clean edges");
        if (!low.contains("resolution")) b.append(", high resolution");
        b.append(", masterful composition, no watermark, no blur, no artifacts");
        return b.toString();
    }

    private static byte[] fetchImage(String prompt, int w, int h, boolean enhance, long deadline) throws Exception {
        String url = "https://image.pollinations.ai/prompt/" + URLEncoder.encode(prompt, "UTF-8")
                .replace("+", "%20")
                + "?width=" + w + "&height=" + h + "&model=flux&safe=true&nologo=true&private=true"
                + (enhance ? "&enhance=true" : "") + "&seed=" + random.nextInt(1000000);
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout((int) Math.max(20_000, Math.min(120_000, deadline - System.currentTimeMillis())));
        c.setRequestProperty("User-Agent", "Jueves/3 (Android)");
        try {
            int code = c.getResponseCode();
            if (code == 402 || code == 429) {
                CreateException e = new CreateException("Hay que esperar un poco entre imagen e imagen. Prueba en un minuto.");
                e.waitFirst = true;
                throw e;
            }
            if (code / 100 != 2) throw new CreateException("El servicio de imágenes dio un error " + code + ".");
            String type = c.getContentType();
            if (type == null || !type.startsWith("image/")) {
                throw new CreateException("El servicio de imágenes no devolvió una imagen.");
            }
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] chunk = new byte[16384];
                int n;
                while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
                byte[] bytes = buf.toByteArray();
                if (bytes.length < 1000) throw new CreateException("La imagen llegó vacía. Prueba otra vez.");
                return bytes;
            }
        } finally {
            c.disconnect();
        }
    }

    // ------------------------------------------------------------ guardar y abrir

    /**
     * Guarda en Descargas/Jueves o en Imágenes/Jueves y devuelve un Uri que otras apps pueden abrir.
     */
    private static Uri save(Context ctx, String name, String mime, boolean picture, Writer writer)
            throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH,
                    (picture ? Environment.DIRECTORY_PICTURES : Environment.DIRECTORY_DOWNLOADS) + "/Jueves");
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri collection = picture ? MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    : MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            Uri uri = ctx.getContentResolver().insert(collection, v);
            if (uri == null) throw new CreateException("No pude guardar el archivo.");
            try (OutputStream out = ctx.getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new CreateException("No pude guardar el archivo.");
                writer.write(out);
            } catch (Exception e) {
                ctx.getContentResolver().delete(uri, null, null);
                throw e;
            }
            v.clear();
            v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            ctx.getContentResolver().update(uri, v, null, null);
            return uri;
        }
        // Android 8 y 9: carpeta pública, con permiso de almacenamiento.
        if (ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            throw new CreateException("Necesito permiso para guardar archivos. Abre Jueves, ve a Crear y toca Crear una vez.");
        }
        File dir = new File(Environment.getExternalStoragePublicDirectory(
                picture ? Environment.DIRECTORY_PICTURES : Environment.DIRECTORY_DOWNLOADS), "Jueves");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new CreateException("No pude crear la carpeta Jueves.");
        File f = new File(dir, name);
        try (OutputStream out = new FileOutputStream(f)) {
            writer.write(out);
        }
        final Uri[] found = {null};
        CountDownLatch done = new CountDownLatch(1);
        MediaScannerConnection.scanFile(ctx, new String[]{f.getAbsolutePath()}, new String[]{mime},
                (path, uri) -> {
                    found[0] = uri;
                    done.countDown();
                });
        done.await(8, TimeUnit.SECONDS);
        if (found[0] == null) throw new CreateException("Lo guardé en " + f.getParent() + ", pero no lo puedo abrir.");
        return found[0];
    }

    /** Abre el archivo con la app que corresponda. false si no hay ninguna. */
    static boolean open(Context ctx, Uri uri, String mime) {
        Intent i = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Comparte el archivo (WhatsApp, Drive, correo...). */
    static boolean share(Context ctx, Uri uri, String mime) {
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType(mime)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            ctx.startActivity(Intent.createChooser(send, "Compartir").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static String where(String mime) {
        return JPG.equals(mime) ? "Imágenes, carpeta Jueves" : "Descargas, carpeta Jueves";
    }

    // ------------------------------------------------------------ lista de creaciones

    /** Guarda las últimas 20 creaciones: "uri|nombre|tipo" por línea. */
    private static synchronized void remember(Context ctx, Uri uri, String name, String mime) {
        String old = Prefs.get(ctx, Prefs.KEY_CREATIONS, "");
        StringBuilder out = new StringBuilder(uri + "|" + name.replace("|", " ") + "|" + mime + "|" + System.currentTimeMillis());
        String[] lines = old.isEmpty() ? new String[0] : old.split("\n");
        for (int i = 0; i < lines.length && i < 19; i++) out.append('\n').append(lines[i]);
        Prefs.set(ctx, Prefs.KEY_CREATIONS, out.toString());
    }

    /** Saca un archivo de la lista (por ejemplo, porque se borró). */
    static synchronized void forget(Context ctx, String uri) {
        StringBuilder out = new StringBuilder();
        for (String[] c : recent(ctx)) {
            if (c[0].equals(uri)) continue;
            if (out.length() > 0) out.append('\n');
            out.append(c[0]).append('|').append(c[1]).append('|').append(c[2]);
            if (c.length > 3) out.append('|').append(c[3]);
        }
        Prefs.set(ctx, Prefs.KEY_CREATIONS, out.toString());
    }

    /** {uri, nombre, tipo} de lo último creado, lo más nuevo primero. */
    static List<String[]> recent(Context ctx) {
        List<String[]> out = new ArrayList<>();
        String all = Prefs.get(ctx, Prefs.KEY_CREATIONS, "");
        if (all.isEmpty()) return out;
        for (String line : all.split("\n")) {
            String[] p = line.split("\\|", 4);
            if (p.length >= 3) out.add(p);
        }
        return out;
    }

    /** Lo creado entre dos momentos, lo más antiguo primero: para mostrarlo en el chat junto a su mensaje. */
    static List<String[]> between(Context ctx, long from, long to) {
        return between(recent(ctx), from, to);
    }

    /** Igual, pero con la lista ya leída (al dibujar un chat largo se lee una sola vez). */
    static List<String[]> between(List<String[]> all, long from, long to) {
        List<String[]> out = new ArrayList<>();
        for (String[] c : all) {
            if (c.length < 4) continue;
            try {
                long t = Long.parseLong(c[3].trim());
                if (t > from && t <= to) out.add(0, c);
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    static int color(String mime) {
        return JPG.equals(mime) ? Color.rgb(255, 181, 71) : PDF.equals(mime) ? Color.rgb(255, 120, 120)
                : Slides.MIME.equals(mime) ? Color.rgb(255, 140, 80)
                : Xlsx.MIME.equals(mime) || CSV.equals(mime) ? Color.rgb(70, 200, 120)
                : TXT.equals(mime) ? Color.rgb(170, 180, 200) : Color.rgb(61, 160, 255);
    }

    static String label(String mime) {
        return JPG.equals(mime) ? "IMAGEN" : PDF.equals(mime) ? "PDF" : Slides.MIME.equals(mime) ? "POWERPOINT"
                : Xlsx.MIME.equals(mime) ? "EXCEL" : CSV.equals(mime) ? "CSV" : TXT.equals(mime) ? "TEXTO" : "WORD";
    }
}
