package com.jueves.asistente;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Deja que otra app (la galería, un lector de PDF) abra un adjunto del chat, solo para
 * mirarlo y solo cuando tú lo tocas. Nadie más puede leer la carpeta.
 */
public class AttachProvider extends ContentProvider {

    static final String AUTHORITY = "com.jueves.asistente.adjuntos";

    static Uri uriFor(File f) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(f.getName()).build();
    }

    private File fileOf(Uri uri) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (name == null || name.contains("/") || name.contains("..") || getContext() == null)
            throw new FileNotFoundException("no");
        File f = new File(Attach.folder(getContext()), name);
        try {
            if (!f.getCanonicalPath().startsWith(Attach.folder(getContext()).getCanonicalPath() + File.separator))
                throw new FileNotFoundException("no");
        } catch (java.io.IOException e) {
            throw new FileNotFoundException("no");
        }
        if (!f.isFile()) throw new FileNotFoundException(name);
        return f;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && !mode.equals("r")) throw new FileNotFoundException("solo lectura");
        return ParcelFileDescriptor.open(fileOf(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        String name = uri.getLastPathSegment();
        String m = name == null ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(Attach.ext(name));
        return m == null ? "application/octet-stream" : m;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        File f;
        try {
            f = fileOf(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        String shown = f.getName().replaceFirst("^\\d+_", "");
        MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        c.addRow(new Object[]{shown, f.length()});
        return c;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        return 0;
    }
}
