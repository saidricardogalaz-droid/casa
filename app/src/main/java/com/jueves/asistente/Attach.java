package com.jueves.asistente;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Fotos, videos y archivos que le mandas a Jueves en el chat. Se copian a la memoria
 * privada de la app (así se pueden volver a abrir) y, al preguntar, van a Gemini junto
 * con tu mensaje. Solo se mandan a Google cuando hay clave de Gemini.
 */
final class Attach {

    /** Lo más grande que se puede adjuntar (un video largo pesa mucho y gasta tus datos). */
    static final long MAX_BYTES = 100L * 1024 * 1024;
    /** Hasta este tamaño va dentro de la pregunta; más grande se sube aparte a Gemini. */
    static final long INLINE_BYTES = 7L * 1024 * 1024;
    /** Cuántos adjuntos por mensaje. */
    static final int MAX_ITEMS = 4;

    static final class Item {
        final String mime;
        final long size;
        final String name;
        final String path;

        Item(String mime, long size, String name, String path) {
            this.mime = mime == null || mime.isEmpty() ? "application/octet-stream" : mime;
            this.size = size;
            this.name = name;
            this.path = path;
        }

        boolean image() {
            return mime.startsWith("image/");
        }

        boolean video() {
            return mime.startsWith("video/");
        }

        boolean audio() {
            return mime.startsWith("audio/");
        }

        File file() {
            return new File(path);
        }

        /** «FOTO», «VIDEO», «PDF»… para la tarjeta del chat. */
        String kind() {
            if (image()) return "FOTO";
            if (video()) return "VIDEO";
            if (audio()) return "AUDIO";
            String ext = ext(name);
            if (mime.equals("application/pdf")) return "PDF";
            if (ext.equals("docx") || ext.equals("doc")) return "WORD";
            if (ext.equals("xlsx") || ext.equals("xls") || ext.equals("csv")) return "PLANILLA";
            if (ext.equals("pptx") || ext.equals("ppt")) return "PRESENTACIÓN";
            if (isText(this)) return "TEXTO";
            return ext.isEmpty() ? "ARCHIVO" : ext.toUpperCase(Locale.ROOT);
        }

        String mark() {
            return "⟦adj:" + mime + ";" + size + ";" + clean(name) + ";" + path + "⟧";
        }
    }

    private static final Pattern MARK = Pattern.compile("⟦adj:([^;⟧]*);(\\d+);([^;⟧]*);([^⟧]*)⟧");

    private Attach() {
    }

    private static String clean(String s) {
        return s == null ? "archivo" : s.replaceAll("[;⟦⟧\\n|]", " ").trim();
    }

    /** Tu mensaje con los adjuntos marcados al final (así se guarda en la conversación). */
    static String join(String text, List<Item> items) {
        StringBuilder b = new StringBuilder(text == null ? "" : text.trim());
        for (Item i : items) {
            if (b.length() > 0) b.append('\n');
            b.append(i.mark());
        }
        return b.toString();
    }

    /** Los adjuntos de un mensaje guardado. */
    static List<Item> items(String heard) {
        List<Item> out = new ArrayList<>();
        if (heard == null || heard.indexOf('⟦') < 0) return out;
        Matcher m = MARK.matcher(heard);
        while (m.find()) {
            long size = 0;
            try {
                size = Long.parseLong(m.group(2));
            } catch (NumberFormatException ignored) {
            }
            out.add(new Item(m.group(1), size, m.group(3), m.group(4)));
        }
        return out;
    }

    /** Solo lo que escribiste, sin las marcas de los adjuntos. */
    static String text(String heard) {
        if (heard == null) return "";
        if (heard.indexOf('⟦') < 0) return heard;
        return MARK.matcher(heard).replaceAll("").replaceAll("\\n{2,}", "\n").trim();
    }

    /** Para títulos y búsquedas: tu texto, o «Foto», «Video»… si mandaste solo eso. */
    static String label(String heard) {
        String t = text(heard);
        if (!t.isEmpty()) return t;
        List<Item> it = items(heard);
        if (it.isEmpty()) return "";
        String k = it.get(0).kind();
        return k.charAt(0) + k.substring(1).toLowerCase(Locale.ROOT) + (it.size() > 1 ? " y " + (it.size() - 1) + " más" : "");
    }

    /** Lo que ve Gemini en el historial: tu texto y qué adjuntaste. */
    static String forAi(String heard) {
        List<Item> it = items(heard);
        String t = text(heard);
        if (it.isEmpty()) return t;
        StringBuilder b = new StringBuilder(t);
        b.append(t.isEmpty() ? "" : " ").append("(Adjuntó: ");
        for (int i = 0; i < it.size(); i++) {
            if (i > 0) b.append(", ");
            b.append(it.get(i).kind().toLowerCase(Locale.ROOT)).append(' ').append(it.get(i).name);
        }
        return b.append(')').toString();
    }

    static String sizeText(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return Math.max(1, bytes / 1024) + " KB";
        double mb = bytes / (1024.0 * 1024.0);
        return (mb < 10 ? String.format(Locale.ROOT, "%.1f", mb).replace('.', ',') : String.valueOf(Math.round(mb))) + " MB";
    }

    static String ext(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        return dot < 0 || dot == name.length() - 1 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------ copiar a la app

    static File folder(Context c) {
        File f = new File(c.getFilesDir(), "adjuntos");
        if (!f.exists()) f.mkdirs();
        return f;
    }

    /** Lo que se puede decir de por qué no se adjuntó. */
    static final class TooBig extends Exception {
        TooBig(String m) {
            super(m);
        }
    }

    /**
     * Copia lo que elegiste a la memoria de Jueves. Las fotos grandes se achican (se ven igual y
     * pesan mucho menos al mandarlas). Hay que llamarlo fuera del hilo principal.
     */
    static Item copy(Context c, Uri uri) throws Exception {
        ContentResolver cr = c.getContentResolver();
        String mime = cr.getType(uri);
        String name = null;
        long size = -1;
        try (Cursor q = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (q != null && q.moveToFirst()) {
                int n = q.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int s = q.getColumnIndex(OpenableColumns.SIZE);
                if (n >= 0) name = q.getString(n);
                if (s >= 0 && !q.isNull(s)) size = q.getLong(s);
            }
        } catch (Exception ignored) {
        }
        if (name == null || name.trim().isEmpty()) {
            String last = uri.getLastPathSegment();
            name = last == null ? "archivo" : last.replaceAll(".*/", "");
        }
        name = clean(name);
        if (mime == null || mime.equals("application/octet-stream")) {
            String guess = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext(name));
            if (guess != null) mime = guess;
        }
        if (mime == null) mime = "application/octet-stream";
        if (size > MAX_BYTES) throw new TooBig(name + " pesa " + sizeText(size) + ". Lo máximo es " + sizeText(MAX_BYTES) + ".");
        trim(c);
        String safe = name.replaceAll("[^A-Za-z0-9._ -]", "_");
        File out = new File(folder(c), System.currentTimeMillis() + "_" + safe);
        if (mime.startsWith("image/") && !mime.equals("image/gif") && shrink(cr, uri, out)) {
            if (!name.toLowerCase(Locale.ROOT).endsWith(".jpg")) name = name.replaceAll("\\.[^.]*$", "") + ".jpg";
            return new Item("image/jpeg", out.length(), name, out.getAbsolutePath());
        }
        long n = 0;
        try (InputStream in = cr.openInputStream(uri); OutputStream o = new FileOutputStream(out)) {
            if (in == null) throw new java.io.FileNotFoundException(name);
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) {
                n += r;
                if (n > MAX_BYTES) {
                    o.close();
                    out.delete();
                    throw new TooBig(name + " pesa más de " + sizeText(MAX_BYTES) + ", que es lo máximo.");
                }
                o.write(buf, 0, r);
            }
        }
        return new Item(mime, n, name, out.getAbsolutePath());
    }

    /** Una foto de 12 megapíxeles se pasa a unos 2000 px: Gemini la ve igual de bien y sube en un segundo. */
    private static boolean shrink(ContentResolver cr, Uri uri, File out) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = cr.openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, o);
            }
            if (o.outWidth <= 0) return false;
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= 2000) sample *= 2;
            BitmapFactory.Options d = new BitmapFactory.Options();
            d.inSampleSize = sample;
            Bitmap bm;
            try (InputStream in = cr.openInputStream(uri)) {
                bm = BitmapFactory.decodeStream(in, null, d);
            }
            if (bm == null) return false;
            int rot = rotation(cr, uri);
            if (rot != 0) {
                android.graphics.Matrix m = new android.graphics.Matrix();
                m.postRotate(rot);
                Bitmap r = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
                if (r != bm) bm.recycle();
                bm = r;
            }
            try (OutputStream os = new FileOutputStream(out)) {
                bm.compress(Bitmap.CompressFormat.JPEG, 88, os);
            }
            bm.recycle();
            return out.length() > 0;
        } catch (Throwable e) {
            out.delete();
            return false;
        }
    }

    /** Las fotos del teléfono guardan su giro aparte; sin esto quedarían de lado. */
    private static int rotation(ContentResolver cr, Uri uri) {
        try (InputStream in = cr.openInputStream(uri)) {
            if (in == null) return 0;
            android.media.ExifInterface e = new android.media.ExifInterface(in);
            int o = e.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
            return o == 6 ? 90 : o == 3 ? 180 : o == 8 ? 270 : 0;
        } catch (Throwable e) {
            return 0;
        }
    }

    /** No deja que la carpeta pase de 400 MB: borra los adjuntos más antiguos. */
    static void trim(Context c) {
        File[] all = folder(c).listFiles();
        if (all == null) return;
        Arrays.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        long total = 0;
        for (File f : all) total += f.length();
        for (File f : all) {
            if (total < 400L * 1024 * 1024) break;
            total -= f.length();
            f.delete();
        }
    }

    // ------------------------------------------------------------ lo que entiende Gemini

    /** Gemini mira fotos, videos, audios y PDF directamente. */
    static boolean geminiReads(Item i) {
        String m = i.mime;
        return m.startsWith("image/") || m.startsWith("video/") || m.startsWith("audio/") || m.equals("application/pdf");
    }

    private static final List<String> TEXT_EXT = Arrays.asList("txt", "md", "csv", "tsv", "json", "xml", "html", "htm",
            "css", "js", "ts", "java", "kt", "py", "c", "cpp", "h", "cs", "go", "rs", "rb", "php", "swift", "sql", "sh",
            "yml", "yaml", "ini", "log", "srt", "vtt", "tex", "gradle", "properties", "bat", "lua", "dart");

    static boolean isText(Item i) {
        return i.mime.startsWith("text/") || i.mime.equals("application/json") || i.mime.equals("application/xml")
                || i.mime.equals("application/javascript") || TEXT_EXT.contains(ext(i.name));
    }

    static boolean isOffice(Item i) {
        String e = ext(i.name);
        return e.equals("docx") || e.equals("pptx") || e.equals("xlsx");
    }

    /** Si Jueves puede mandarle esto a Gemini de alguna forma. */
    static boolean supported(Item i) {
        return geminiReads(i) || isText(i) || isOffice(i);
    }

    /** El texto de un archivo de texto o de Office (Word, PowerPoint, Excel), hasta unos 60 mil caracteres. */
    static String readText(Item i) throws Exception {
        String out;
        if (isOffice(i)) out = office(i.file(), ext(i.name));
        else {
            try (InputStream in = new FileInputStream(i.file())) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[16 * 1024];
                int r;
                while ((r = in.read(buf)) > 0 && b.size() < 400_000) b.write(buf, 0, r);
                out = b.toString("UTF-8");
            }
        }
        if (out.length() > 60000) out = out.substring(0, 60000) + "\n[… sigue, lo corté por largo]";
        return out;
    }

    /** Saca el texto de un .docx, .pptx o .xlsx (son zips con XML adentro). */
    static String office(File f, String ext) throws Exception {
        StringBuilder b = new StringBuilder();
        try (ZipFile z = new ZipFile(f)) {
            List<String> names = new ArrayList<>();
            java.util.Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) names.add(en.nextElement().getName());
            List<String> want = new ArrayList<>();
            if (ext.equals("docx")) want.add("word/document.xml");
            else if (ext.equals("xlsx")) want.add("xl/sharedStrings.xml");
            else {
                for (String n : names) if (n.matches("ppt/slides/slide\\d+\\.xml")) want.add(n);
                want.sort((a, c) -> Integer.compare(num(a), num(c)));
            }
            int slide = 0;
            for (String n : want) {
                ZipEntry e = z.getEntry(n);
                if (e == null) continue;
                String xml;
                try (InputStream in = z.getInputStream(e)) {
                    ByteArrayOutputStream o = new ByteArrayOutputStream();
                    byte[] buf = new byte[16 * 1024];
                    int r;
                    while ((r = in.read(buf)) > 0 && o.size() < 3_000_000) o.write(buf, 0, r);
                    xml = o.toString("UTF-8");
                }
                if (ext.equals("pptx")) b.append("\n[Diapositiva ").append(++slide).append("]\n");
                b.append(xmlText(xml, ext));
            }
        }
        return b.toString().trim();
    }

    private static int num(String s) {
        try {
            return Integer.parseInt(s.replaceAll("\\D", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    static String xmlText(String xml, String ext) {
        String s = xml.replaceAll("</w:p>|</a:p>|</si>", "\n").replaceAll("<w:tab/>", "\t").replaceAll("<w:br/>", "\n")
                .replaceAll("<[^>]+>", "");
        s = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
        return s.replaceAll("[ \\t]+\\n", "\n").replaceAll("\\n{3,}", "\n\n").trim() + "\n";
    }

    /** Lee el archivo entero (solo para los chicos, que van dentro de la pregunta). */
    static byte[] bytes(Item i) throws Exception {
        try (InputStream in = new FileInputStream(i.file())) {
            ByteArrayOutputStream b = new ByteArrayOutputStream((int) Math.max(1024, i.size));
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) b.write(buf, 0, r);
            return b.toByteArray();
        }
    }

    /** Una miniatura para la tarjeta: la foto achicada o un cuadro del video. Puede devolver null. */
    static Bitmap thumb(Item i, int px) {
        try {
            if (i.image()) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(i.path, o);
                int sample = 1;
                while (Math.min(o.outWidth, o.outHeight) / (sample * 2) >= px) sample *= 2;
                BitmapFactory.Options d = new BitmapFactory.Options();
                d.inSampleSize = sample;
                return BitmapFactory.decodeFile(i.path, d);
            }
            if (i.video()) {
                android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
                try {
                    r.setDataSource(i.path);
                    Bitmap b = r.getFrameAtTime(500_000);
                    if (b == null) return null;
                    float k = px / (float) Math.max(1, Math.min(b.getWidth(), b.getHeight()));
                    if (k >= 1) return b;
                    return Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * k), Math.round(b.getHeight() * k), true);
                } finally {
                    try {
                        r.release();
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** Cuánto dura un video o audio, "1:24". Vacío si no se sabe. */
    static String duration(Item i) {
        if (!i.video() && !i.audio()) return "";
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        try {
            r.setDataSource(i.path);
            String d = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d == null) return "";
            long s = Long.parseLong(d) / 1000;
            return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
        } catch (Throwable e) {
            return "";
        } finally {
            try {
                r.release();
            } catch (Exception ignored) {
            }
        }
    }

    /** Para abrirlo con otra app (galería, lector de PDF…). */
    static Uri uri(Item i) {
        return AttachProvider.uriFor(new File(i.path));
    }
}
