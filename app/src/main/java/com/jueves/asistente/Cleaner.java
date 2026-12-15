package com.jueves.asistente;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.provider.MediaStore;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Busca lo que ocupa espacio en el teléfono para «Limpiar celular»: fotos, videos, capturas, audios,
 * documentos, descargas, instaladores sueltos, archivos grandes y apps. Solo lee; borrar lo hace
 * CleanerActivity y siempre después de preguntarte.
 */
final class Cleaner {

    private Cleaner() {}

    static final String PHOTOS = "Fotos", VIDEOS = "Videos", SHOTS = "Capturas", AUDIO = "Audios",
            DOCS = "Documentos", DOWNLOADS = "Descargas", APKS = "Instaladores", BIG = "Grandes", APPS = "Apps";

    static final String[] KINDS = {PHOTOS, VIDEOS, SHOTS, BIG, DOWNLOADS, DOCS, AUDIO, APKS, APPS};

    /** Archivos de 50 MB o más cuentan como grandes. */
    static final long BIG_BYTES = 50L * 1024 * 1024;

    static final class Item {
        String name, kind, pkg;
        long size, time;          // time en milisegundos
        Uri uri;                  // si viene de la galería (va a la papelera)
        File file;                // si es un archivo suelto (se borra para siempre)
        boolean image, video, checked;
    }

    // ------------------------------------------------------------------ texto

    static String size(long b) {
        if (b < 1024) return b + " B";
        double kb = b / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return (mb < 10 ? String.format(Locale.US, "%.1f MB", mb) : String.format(Locale.US, "%.0f MB", mb)).replace('.', ',');
        return String.format(Locale.US, "%.1f GB", mb / 1024.0).replace('.', ',');
    }

    static String ago(long time, long now) {
        if (time <= 0) return "";
        long days = (now - time) / 86400000L;
        if (days < 1) return "hoy";
        if (days < 2) return "ayer";
        if (days < 31) return "hace " + days + " días";
        long months = days / 30;
        if (months < 12) return months == 1 ? "hace 1 mes" : "hace " + months + " meses";
        long years = days / 365;
        return years == 1 ? "hace 1 año" : "hace " + years + " años";
    }

    static long total(List<Item> items) {
        long t = 0;
        for (Item i : items) t += i.size;
        return t;
    }

    /** {total, libre} del almacenamiento interno. */
    static long[] storage() {
        try {
            StatFs s = new StatFs(Environment.getDataDirectory().getPath());
            return new long[]{s.getTotalBytes(), s.getAvailableBytes()};
        } catch (Exception e) {
            return new long[]{0, 0};
        }
    }

    static String storageLine() {
        long[] s = storage();
        if (s[0] <= 0) return "";
        return "Libre: " + size(s[1]) + " de " + size(s[0]);
    }

    /** Lo que dice Jueves cuando le preguntas por el espacio. */
    static String spaceAnswer() {
        long[] s = storage();
        if (s[0] <= 0) return "No pude ver el espacio del teléfono.";
        int used = (int) Math.round(100.0 * (s[0] - s[1]) / s[0]);
        String line = "Te quedan " + size(s[1]) + " libres de " + size(s[0]) + ", usas el " + used + " %.";
        if (used >= 90) line += " Está casi lleno, te abro Limpiar celular para ver qué pesa más.";
        else if (used >= 75) line += " Te abro Limpiar celular por si quieres hacer espacio.";
        else line += " Te abro Limpiar celular igual, por si quieres ordenar.";
        return line;
    }

    // ------------------------------------------------------------------ qué es cada archivo

    static String ext(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    static boolean isDoc(String name) {
        switch (ext(name)) {
            case "pdf": case "doc": case "docx": case "xls": case "xlsx": case "ppt": case "pptx":
            case "txt": case "odt": case "ods": case "odp": case "rtf": case "csv": case "epub":
            case "pages": case "key": case "numbers": case "md":
                return true;
            default:
                return false;
        }
    }

    static boolean isApk(String name) {
        String e = ext(name);
        return e.equals("apk") || e.equals("apks") || e.equals("xapk");
    }

    static boolean isShot(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        return p.contains("screenshot") || p.contains("captura");
    }

    // ------------------------------------------------------------------ galería

    /** Fotos (sin capturas), capturas, videos o audios, desde la galería del teléfono. */
    static List<Item> media(Context c, String kind) {
        List<Item> out = new ArrayList<>();
        Uri base;
        if (kind.equals(VIDEOS)) base = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        else if (kind.equals(AUDIO)) base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        else base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        boolean q = Build.VERSION.SDK_INT >= 29;
        String pathCol = q ? MediaStore.MediaColumns.RELATIVE_PATH : MediaStore.MediaColumns.DATA;
        String[] cols = {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED, pathCol};
        ContentResolver r = c.getContentResolver();
        try (Cursor cur = r.query(base, cols, null, null, MediaStore.MediaColumns.SIZE + " DESC")) {
            if (cur == null) return out;
            while (cur.moveToNext()) {
                String path = cur.getString(4);
                if (path == null) path = "";
                boolean shot = isShot(path);
                if (kind.equals(PHOTOS) && shot) continue;
                if (kind.equals(SHOTS) && !shot) continue;
                Item i = new Item();
                i.kind = kind;
                i.uri = ContentUris.withAppendedId(base, cur.getLong(0));
                i.name = cur.getString(1) == null ? "Sin nombre" : cur.getString(1);
                i.size = cur.getLong(2);
                i.time = cur.getLong(3) * 1000L;
                i.image = base == MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                i.video = kind.equals(VIDEOS);
                out.add(i);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    // ------------------------------------------------------------------ archivos sueltos

    /** Si Jueves puede ver todos los archivos (documentos, descargas, instaladores). */
    static boolean canSeeFiles(Context c) {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return c.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Recorre la memoria del teléfono una vez y reparte los archivos en documentos, descargas,
     * instaladores y grandes. No entra a carpetas ocultas ni a Android/data (ahí están los datos
     * de otras apps y borrarlos las rompe).
     */
    static List<Item> walk(int limit) {
        List<Item> out = new ArrayList<>();
        File root = Environment.getExternalStorageDirectory();
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        walk(root, root, downloads, 0, out, limit);
        return out;
    }

    private static void walk(File dir, File root, File downloads, int depth, List<Item> out, int limit) {
        if (depth > 9 || out.size() >= limit) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (out.size() >= limit) return;
            String name = f.getName();
            if (name.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (depth == 0 && name.equals("Android")) continue;
                walk(f, root, downloads, depth + 1, out, limit);
                continue;
            }
            long size = f.length();
            boolean inDownloads = downloads != null && f.getPath().startsWith(downloads.getPath() + "/");
            String kind = null;
            if (isApk(name)) kind = APKS;
            else if (inDownloads) kind = DOWNLOADS;
            else if (isDoc(name)) kind = DOCS;
            if (kind == null && size < BIG_BYTES) continue;
            Item i = new Item();
            i.file = f;
            i.name = name;
            i.size = size;
            i.time = f.lastModified();
            String e = ext(name);
            i.image = e.equals("jpg") || e.equals("jpeg") || e.equals("png") || e.equals("webp") || e.equals("heic");
            i.video = e.equals("mp4") || e.equals("mkv") || e.equals("mov") || e.equals("3gp") || e.equals("webm");
            i.kind = kind == null ? BIG : kind;
            out.add(i);
            // Un documento o descarga muy pesado también aparece en Grandes.
            if (kind != null && size >= BIG_BYTES) {
                Item b = copy(i);
                b.kind = BIG;
                out.add(b);
            }
        }
    }

    static Item copy(Item i) {
        Item b = new Item();
        b.name = i.name; b.kind = i.kind; b.pkg = i.pkg; b.size = i.size; b.time = i.time;
        b.uri = i.uri; b.file = i.file; b.image = i.image; b.video = i.video;
        return b;
    }

    static List<Item> only(List<Item> all, String kind) {
        List<Item> out = new ArrayList<>();
        for (Item i : all) if (kind.equals(i.kind)) out.add(i);
        return out;
    }

    // ------------------------------------------------------------------ apps

    /** Apps que instalaste tú (las que tienen ícono y no vienen con el teléfono). */
    static List<Item> apps(Context c) {
        List<Item> out = new ArrayList<>();
        PackageManager pm = c.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : pm.queryIntentActivities(launcher, 0)) {
            String pkg = ri.activityInfo.packageName;
            if (!seen.add(pkg) || pkg.equals(c.getPackageName())) continue;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                        && (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0) continue;
                Item i = new Item();
                i.kind = APPS;
                i.pkg = pkg;
                i.name = String.valueOf(ai.loadLabel(pm));
                long size = new File(ai.sourceDir).length();
                if (ai.splitSourceDirs != null) for (String s : ai.splitSourceDirs) size += new File(s).length();
                i.size = size;
                i.time = pm.getPackageInfo(pkg, 0).lastUpdateTime;
                out.add(i);
            } catch (Exception ignored) {
            }
        }
        sort(out, false);
        return out;
    }

    /** Ordena por peso (o por antigüedad, lo más viejo primero). */
    static void sort(List<Item> items, boolean oldest) {
        Collections.sort(items, (a, b) -> oldest ? Long.compare(a.time, b.time) : Long.compare(b.size, a.size));
    }

    // ------------------------------------------------------------------ por voz

    /** "limpia el celular", "libera espacio", "¿cuánto espacio me queda?". */
    static boolean asks(String plain) {
        return plain.matches(".*\\b(limpia|limpiar|limpiame|libera|liberar|liberame|haz|hacer|hazme) "
                + "(el |mi )?(celular|telefono|espacio|memoria|almacenamiento).*")
                || plain.matches(".*\\b(cuanto|cuanta) (espacio|memoria|almacenamiento) (me )?(queda|tengo|hay|libre).*")
                || plain.matches(".*\\b(tengo|me queda) (poco|harto) (espacio|almacenamiento|memoria).*")
                || plain.matches(".*\\b(que|lo que) (es lo que )?(ocupa|pesa) (mas )?(espacio|en el celular|en mi celular).*")
                || plain.matches(".*\\b(abre|abrir) (el )?limpia(dor| celular).*")
                || plain.matches(".*\\b(mis|los) (documentos|archivos|descargas)\\b.*(ver|borra|limpia|muestra).*")
                || plain.matches(".*\\b(ver|muestrame|borra|borrar|limpia) (mis|los) (documentos|archivos|descargas)\\b.*");
    }

    /** A qué categoría abrir según lo que dijiste. */
    static String kindFor(String plain) {
        if (plain.contains("documento") || plain.contains("pdf")) return DOCS;
        if (plain.contains("descarga")) return DOWNLOADS;
        if (plain.contains("video")) return VIDEOS;
        if (plain.contains("captura")) return SHOTS;
        if (plain.contains("app") || plain.contains("aplicacion")) return APPS;
        return null;
    }
}
