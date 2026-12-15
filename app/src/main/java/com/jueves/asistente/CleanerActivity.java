package com.jueves.asistente;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.AttributeSet;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * «Limpiar celular»: muestra lo que más pesa por categoría (fotos, videos, capturas, grandes,
 * descargas, documentos, audios, instaladores y apps). Marcas lo que no quieres y Jueves pregunta
 * antes de borrar. Fotos, videos y audios se van a la papelera de Android (30 días para recuperarlos);
 * los archivos sueltos se borran para siempre y Jueves lo dice antes. Las apps las desinstala Android
 * con su propio aviso.
 */
public class CleanerActivity extends Activity {

    static final String EXTRA_KIND = "kind";

    private static final int REQ_TRASH = 61, REQ_MEDIA = 62, REQ_UNINSTALL = 63;
    private static final int PAGE = 120;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService thumbs = Executors.newFixedThreadPool(2);

    private TextView state, how, summary;
    private Bar bar;
    private LinearLayout chips, list;
    private ProgressBar progress;
    private Button btnA, btnB;

    private final Map<String, List<Cleaner.Item>> found = new HashMap<>();
    private final Map<String, TextView> chipFor = new HashMap<>();
    private List<Cleaner.Item> filesScan;          // documentos, descargas, instaladores y grandes
    private String kind = Cleaner.PHOTOS;
    private boolean oldest;
    private int shown;
    private List<Cleaner.Item> pendingDelete;
    private Cleaner.Item pendingApp;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_cleaner);
        state = findViewById(R.id.cleanState);
        how = findViewById(R.id.cleanHow);
        summary = findViewById(R.id.cleanSummary);
        bar = findViewById(R.id.cleanBar);
        chips = findViewById(R.id.cleanChips);
        list = findViewById(R.id.cleanList);
        progress = findViewById(R.id.cleanProgress);
        btnA = findViewById(R.id.cleanA);
        btnB = findViewById(R.id.cleanB);
        findViewById(R.id.btnBack).setOnClickListener(v -> onBackPressed());

        for (String k : Cleaner.KINDS) {
            TextView c = (TextView) getLayoutInflater().inflate(R.layout.chip_need, chips, false);
            c.setText(k);
            c.setOnClickListener(v -> {
                MainActivity.press(v);
                pick(k);
            });
            chips.addView(c);
            chipFor.put(k, c);
        }
        btnB.setOnClickListener(v -> {
            MainActivity.press(v);
            if (kind.equals(Cleaner.APPS)) {
                oldest = !oldest;
                show();
            } else {
                toggleAll();
            }
        });
        btnA.setOnClickListener(v -> {
            MainActivity.press(v);
            askDelete();
        });
        String want = getIntent().getStringExtra(EXTRA_KIND);
        if (want != null) kind = want;
        storage();
        pick(kind);
    }

    @Override
    protected void onResume() {
        super.onResume();
        storage();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        thumbs.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        super.onBackPressed();
        overridePendingTransition(R.anim.jv_close_enter, R.anim.jv_close_exit);
        Sounds.play(this, Sounds.CLOSE);
    }

    private void storage() {
        long[] s = Cleaner.storage();
        state.setText(Cleaner.storageLine());
        bar.set(s[0] <= 0 ? 0 : (float) (s[0] - s[1]) / s[0]);
    }

    // ------------------------------------------------------------------ categorías

    private void pick(String k) {
        kind = k;
        for (Map.Entry<String, TextView> e : chipFor.entrySet()) e.getValue().setSelected(e.getKey().equals(k));
        TextView chip = chipFor.get(k);
        if (chip != null) chip.getParent().requestChildFocus(chip, chip);
        how.setText(howFor(k));
        btnB.setText(k.equals(Cleaner.APPS) ? "Más antiguas" : "Marcar todo");
        if (k.equals(Cleaner.APPS)) oldest = false;
        list.removeAllViews();
        summary.setText("");
        if (!allowed(k)) return;
        List<Cleaner.Item> have = found.get(k);
        if (have != null) {
            show();
            return;
        }
        busy(true);
        summary.setText(k.equals(Cleaner.APPS) ? "Revisando tus apps…" : "Buscando…");
        Bg.run(io, () -> {
            List<Cleaner.Item> got = load(k);
            main.post(() -> {
                found.put(k, got);
                label(k);
                busy(false);
                if (kind.equals(k)) show();
            });
        });
    }

    private List<Cleaner.Item> load(String k) {
        switch (k) {
            case Cleaner.PHOTOS: case Cleaner.VIDEOS: case Cleaner.SHOTS: case Cleaner.AUDIO:
                return Cleaner.media(this, k);
            case Cleaner.APPS:
                return Cleaner.apps(this);
            default:
                if (filesScan == null) filesScan = Cleaner.walk(20000);
                List<Cleaner.Item> out = Cleaner.only(filesScan, k);
                Cleaner.sort(out, false);
                return out;
        }
    }

    private void label(String k) {
        List<Cleaner.Item> l = found.get(k);
        TextView c = chipFor.get(k);
        if (l == null || c == null) return;
        c.setText(l.isEmpty() ? k : k + " · " + Cleaner.size(Cleaner.total(l)));
    }

    private static String howFor(String k) {
        switch (k) {
            case Cleaner.PHOTOS: return "Tus fotos de la más pesada a la más liviana. Toca para marcar, mantén para verla. Lo que borres queda 30 días en la papelera.";
            case Cleaner.VIDEOS: return "Los videos son lo que más ocupa. Toca para marcar, mantén para verlo. Quedan 30 días en la papelera.";
            case Cleaner.SHOTS: return "Capturas de pantalla, casi siempre se pueden borrar. Toca para marcar, mantén para verla.";
            case Cleaner.BIG: return "Archivos de 50 MB o más, estén donde estén. Lo que borres aquí se borra para siempre.";
            case Cleaner.DOWNLOADS: return "Lo que bajaste de internet o de WhatsApp. Se borra para siempre, así que revisa antes.";
            case Cleaner.DOCS: return "PDF, Word, Excel y otros documentos. Mantén para abrir uno. Se borran para siempre.";
            case Cleaner.AUDIO: return "Audios y música guardados. Toca para marcar, mantén para escucharlo.";
            case Cleaner.APKS: return "Instaladores de apps que ya no sirven una vez instalada la app. Se pueden borrar tranquilo.";
            default: return "Las apps que instalaste, de la más pesada a la más liviana. Toca una para desinstalarla; mantén para ver sus detalles y borrar su caché.";
        }
    }

    // ------------------------------------------------------------------ permisos

    private boolean allowed(String k) {
        boolean media = k.equals(Cleaner.PHOTOS) || k.equals(Cleaner.VIDEOS) || k.equals(Cleaner.SHOTS) || k.equals(Cleaner.AUDIO);
        if (k.equals(Cleaner.APPS)) {
            btnA.setEnabled(false);
            btnA.setText("Toca una app");
            return true;
        }
        if (media) {
            String perm = mediaPermission(k);
            if (checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) return true;
            needs("Para ver tus " + k.toLowerCase() + " necesito permiso. Solo los miro aquí en el teléfono.",
                    "Dar permiso", () -> requestPermissions(new String[]{perm}, REQ_MEDIA));
            return false;
        }
        if (Cleaner.canSeeFiles(this)) return true;
        if (Build.VERSION.SDK_INT >= 30) {
            needs("Para ver documentos y descargas, Android pide darle a Jueves «Acceso a todos los archivos». "
                            + "Se abre Ajustes: activa el interruptor y vuelve.",
                    "Abrir Ajustes", () -> {
                        try {
                            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Exception e) {
                            startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                        }
                    });
        } else {
            needs("Para ver documentos y descargas necesito permiso para leer tus archivos.",
                    "Dar permiso", () -> requestPermissions(
                            new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_MEDIA));
        }
        return false;
    }

    private static String mediaPermission(String k) {
        if (Build.VERSION.SDK_INT < 33) return android.Manifest.permission.READ_EXTERNAL_STORAGE;
        if (k.equals(Cleaner.VIDEOS)) return android.Manifest.permission.READ_MEDIA_VIDEO;
        if (k.equals(Cleaner.AUDIO)) return android.Manifest.permission.READ_MEDIA_AUDIO;
        return android.Manifest.permission.READ_MEDIA_IMAGES;
    }

    private void needs(String text, String button, Runnable go) {
        list.removeAllViews();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.card);
        card.setPadding(dp(20), dp(18), dp(20), dp(18));
        TextView t = text(text, 14, R.color.text);
        card.addView(t);
        Button b = new Button(this, null, 0, R.style.Action);
        b.setText(button);
        b.setGravity(android.view.Gravity.CENTER);
        b.setPadding(dp(16), 0, dp(16), 0);
        b.setOnClickListener(v -> go.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(48));
        lp.topMargin = dp(14);
        card.addView(b, lp);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.topMargin = dp(10);
        list.addView(card, cp);
        btnA.setEnabled(false);
        btnA.setText("Borrar");
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MEDIA) pick(kind);
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        // Vuelve de Ajustes con el acceso a archivos recién dado.
        if (found.get(kind) == null) pick(kind);
    }

    // ------------------------------------------------------------------ lista

    private void show() {
        list.removeAllViews();
        shown = 0;
        List<Cleaner.Item> items = found.get(kind);
        if (items == null) return;
        Cleaner.sort(items, oldest);
        if (items.isEmpty()) {
            summary.setText("No hay nada aquí");
            TextView t = text(kind.equals(Cleaner.APKS) ? "No hay instaladores sueltos. Bien."
                    : "No encontré " + kind.toLowerCase() + ".", 14, R.color.muted);
            t.setPadding(dp(4), dp(18), dp(4), 0);
            list.addView(t);
            update();
            return;
        }
        more(items);
        update();
    }

    private void more(List<Cleaner.Item> items) {
        int end = Math.min(items.size(), shown + PAGE);
        long now = System.currentTimeMillis();
        if (list.getChildCount() > 0 && list.getChildAt(list.getChildCount() - 1).getTag() == "more") {
            list.removeViewAt(list.getChildCount() - 1);
        }
        for (int i = shown; i < end; i++) list.addView(row(items.get(i), now));
        shown = end;
        if (shown < items.size()) {
            TextView m = text("Ver más (" + (items.size() - shown) + ")", 14, R.color.accent);
            m.setTag("more");
            m.setGravity(Gravity.CENTER);
            m.setPadding(0, dp(16), 0, dp(16));
            m.setOnClickListener(v -> more(items));
            list.addView(m);
        }
    }

    private View row(Cleaner.Item it, long now) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackgroundResource(R.drawable.row_bg);
        r.setPadding(dp(10), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = dp(6);
        r.setLayoutParams(rp);

        ImageView icon = new ImageView(this);
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        icon.setClipToOutline(true);
        icon.setBackgroundResource(R.drawable.row_bg);
        r.addView(icon, new LinearLayout.LayoutParams(dp(48), dp(48)));
        thumb(it, icon);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
        tp.leftMargin = dp(12);
        TextView name = text(it.name, 14, R.color.text);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        texts.addView(name);
        String when = Cleaner.ago(it.time, now);
        String sub = Cleaner.size(it.size) + (when.isEmpty() ? "" : " · " + (it.pkg != null ? "actualizada " : "") + when);
        TextView meta = text(sub, 12, R.color.muted);
        meta.setTypeface(Fonts.mono(this));
        texts.addView(meta);
        r.addView(texts, tp);

        if (it.pkg != null) {
            TextView go = text("Desinstalar", 13, R.color.danger);
            go.setPadding(dp(8), dp(8), 0, dp(8));
            r.addView(go);
            r.setOnClickListener(v -> {
                MainActivity.press(v);
                askUninstall(it);
            });
            r.setOnLongClickListener(v -> {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + it.pkg)));
                return true;
            });
            return r;
        }

        CheckBox box = new CheckBox(this);
        box.setChecked(it.checked);
        box.setButtonDrawable(R.drawable.check_box);
        box.setButtonTintList(null);
        box.setMinWidth(0);
        box.setMinHeight(0);
        box.setClickable(false);
        r.addView(box);
        r.setOnClickListener(v -> {
            it.checked = !it.checked;
            box.setChecked(it.checked);
            update();
        });
        r.setOnLongClickListener(v -> {
            open(it);
            return true;
        });
        return r;
    }

    private void thumb(Cleaner.Item it, ImageView icon) {
        if (it.pkg != null) {
            try {
                icon.setImageDrawable(getPackageManager().getApplicationIcon(it.pkg));
                icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                icon.setBackground(null);
            } catch (Exception ignored) {
            }
            return;
        }
        icon.setImageResource(it.video ? R.drawable.ic_sky : it.kind.equals(Cleaner.AUDIO) ? R.drawable.ic_speaker
                : it.kind.equals(Cleaner.APKS) ? R.drawable.ic_stat : R.drawable.ic_pen);
        icon.setScaleType(ImageView.ScaleType.CENTER);
        icon.setImageTintList(getColorStateList(R.color.muted));
        if (Build.VERSION.SDK_INT < 29 || !(it.image || it.video)) return;
        Bg.run(thumbs, () -> {
            Bitmap b = null;
            try {
                Size s = new Size(dp(96), dp(96));
                if (it.uri != null) b = getContentResolver().loadThumbnail(it.uri, s, null);
                else if (it.image) b = android.media.ThumbnailUtils.createImageThumbnail(it.file, s, null);
                else b = android.media.ThumbnailUtils.createVideoThumbnail(it.file, s, null);
            } catch (Exception ignored) {
            }
            Bitmap done = b;
            if (done != null) main.post(() -> {
                icon.setImageTintList(null);
                icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
                icon.setImageBitmap(done);
            });
        });
    }

    private void open(Cleaner.Item it) {
        try {
            Uri u = it.uri;
            String type = null;
            if (u == null) {
                u = androidFileUri(it.file);
                type = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(Cleaner.ext(it.name));
            }
            Intent v = new Intent(Intent.ACTION_VIEW);
            if (type != null) v.setDataAndType(u, type);
            else v.setData(u);
            v.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(v);
        } catch (Exception e) {
            Aviso.make(this, "No tengo una app para abrir eso", Toast.LENGTH_SHORT).show();
        }
    }

    /** Un archivo suelto se abre a través de la galería de Android si está ahí; si no, no se puede compartir directo. */
    private Uri androidFileUri(java.io.File f) {
        String[] cols = {MediaStore.MediaColumns._ID};
        Uri files = MediaStore.Files.getContentUri("external");
        try (android.database.Cursor c = getContentResolver().query(files, cols,
                MediaStore.MediaColumns.DATA + "=?", new String[]{f.getAbsolutePath()}, null)) {
            if (c != null && c.moveToFirst()) return android.content.ContentUris.withAppendedId(files, c.getLong(0));
        } catch (Exception ignored) {
        }
        throw new IllegalStateException("sin uri");
    }

    private List<Cleaner.Item> checked() {
        List<Cleaner.Item> out = new ArrayList<>();
        List<Cleaner.Item> items = found.get(kind);
        if (items != null) for (Cleaner.Item i : items) if (i.checked) out.add(i);
        return out;
    }

    private void update() {
        List<Cleaner.Item> items = found.get(kind);
        if (items == null) return;
        if (kind.equals(Cleaner.APPS)) {
            summary.setText(items.size() + " apps · " + Cleaner.size(Cleaner.total(items)));
            btnA.setEnabled(false);
            btnA.setText("Toca una app");
            btnB.setText(oldest ? "Más pesadas" : "Más antiguas");
            return;
        }
        List<Cleaner.Item> sel = checked();
        summary.setText(items.size() + " archivos · " + Cleaner.size(Cleaner.total(items))
                + (sel.isEmpty() ? "" : "   ·   marcaste " + sel.size()));
        btnA.setEnabled(!sel.isEmpty());
        btnA.setText(sel.isEmpty() ? "Borrar" : "Borrar " + Cleaner.size(Cleaner.total(sel)));
        boolean all = !items.isEmpty() && sel.size() == items.size();
        btnB.setText(all ? "Desmarcar" : "Marcar todo");
    }

    private void toggleAll() {
        List<Cleaner.Item> items = found.get(kind);
        if (items == null || items.isEmpty()) return;
        boolean all = checked().size() == items.size();
        for (Cleaner.Item i : items) i.checked = !all;
        int keep = shown;
        show();
        while (shown < keep && shown < items.size()) more(items);
    }

    // ------------------------------------------------------------------ borrar

    private void askDelete() {
        List<Cleaner.Item> sel = checked();
        if (sel.isEmpty()) return;
        boolean forever = false;
        for (Cleaner.Item i : sel) if (i.uri == null) forever = true;
        String what = sel.size() == 1 ? "«" + sel.get(0).name + "»" : sel.size() + " archivos";
        String msg = "Voy a borrar " + what + " (" + Cleaner.size(Cleaner.total(sel)) + "). "
                + (forever ? "Se borran para siempre, no van a la papelera."
                : Build.VERSION.SDK_INT >= 30 ? "Quedan 30 días en la papelera de la Galería por si te arrepientes."
                : "Android te va a preguntar otra vez.");
        new JDialog.Builder(this)
                .setTitle("¿Lo borro?")
                .setMessage(msg)
                .setPositiveButton("Borrar", (d, w) -> delete(sel))
                .setNegativeButton("No", null)
                .show();
    }

    private void delete(List<Cleaner.Item> sel) {
        List<Uri> media = new ArrayList<>();
        List<Cleaner.Item> files = new ArrayList<>();
        for (Cleaner.Item i : sel) {
            if (i.uri != null) media.add(i.uri);
            else files.add(i);
        }
        int gone = 0;
        List<String> paths = new ArrayList<>();
        for (Cleaner.Item i : files) {
            if (i.file.delete()) {
                gone++;
                paths.add(i.file.getAbsolutePath());
                forget(i);
            }
        }
        if (!paths.isEmpty()) MediaScannerConnection.scanFile(this, paths.toArray(new String[0]), null, null);
        if (files.size() > 0) {
            Aviso.make(this, gone == files.size() ? "Listo, borré " + gone
                    : "Borré " + gone + " de " + files.size(), Toast.LENGTH_SHORT).show();
        }
        if (!media.isEmpty()) {
            pendingDelete = new ArrayList<>();
            for (Cleaner.Item i : sel) if (i.uri != null) pendingDelete.add(i);
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    PendingIntent pi = MediaStore.createTrashRequest(getContentResolver(), media, true);
                    startIntentSenderForResult(pi.getIntentSender(), REQ_TRASH, null, 0, 0, 0);
                    return;
                } catch (Exception e) {
                    Aviso.make(this, "Android no me dejó borrarlas", Toast.LENGTH_SHORT).show();
                }
            } else {
                int n = 0;
                for (Cleaner.Item i : pendingDelete) {
                    try {
                        if (getContentResolver().delete(i.uri, null, null) > 0) {
                            n++;
                            forget(i);
                        }
                    } catch (Exception ignored) {
                    }
                }
                pendingDelete = null;
                Aviso.make(this, n == media.size() ? "Listo, borré " + n : "Borré " + n + " de " + media.size(),
                        Toast.LENGTH_SHORT).show();
            }
        }
        afterDelete();
    }

    /** Lo saca de todas las categorías donde aparecía. */
    private void forget(Cleaner.Item gone) {
        for (List<Cleaner.Item> l : found.values()) {
            for (int i = l.size() - 1; i >= 0; i--) {
                Cleaner.Item x = l.get(i);
                boolean same = gone.uri != null ? gone.uri.equals(x.uri)
                        : x.file != null && x.file.getPath().equals(gone.file.getPath());
                if (same) l.remove(i);
            }
        }
        if (filesScan != null && gone.file != null) {
            for (int i = filesScan.size() - 1; i >= 0; i--) {
                if (filesScan.get(i).file.getPath().equals(gone.file.getPath())) filesScan.remove(i);
            }
        }
    }

    private void afterDelete() {
        for (String k : found.keySet()) label(k);
        storage();
        show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_TRASH) {
            if (resultCode == RESULT_OK && pendingDelete != null) {
                for (Cleaner.Item i : pendingDelete) forget(i);
                Aviso.make(this, "Listo, a la papelera. Quedan 30 días ahí.", Toast.LENGTH_SHORT).show();
            }
            pendingDelete = null;
            afterDelete();
        } else if (requestCode == REQ_UNINSTALL && pendingApp != null) {
            Cleaner.Item app = pendingApp;
            pendingApp = null;
            boolean still;
            try {
                getPackageManager().getPackageInfo(app.pkg, 0);
                still = true;
            } catch (Exception e) {
                still = false;
            }
            if (!still) {
                List<Cleaner.Item> apps = found.get(Cleaner.APPS);
                if (apps != null) apps.remove(app);
                Aviso.make(this, "Listo, desinstalé " + app.name, Toast.LENGTH_SHORT).show();
                afterDelete();
            }
        }
    }

    // ------------------------------------------------------------------ apps

    private void askUninstall(Cleaner.Item app) {
        new JDialog.Builder(this)
                .setTitle("¿Desinstalo " + app.name + "?")
                .setMessage("Se borra la app y lo que guardaba en el teléfono. Después Android te pregunta otra vez para confirmar.")
                .setPositiveButton("Desinstalar", (d, w) -> {
                    pendingApp = app;
                    try {
                        startActivityForResult(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.pkg)),
                                REQ_UNINSTALL);
                    } catch (Exception e) {
                        pendingApp = null;
                        Aviso.make(this, "Android no me dejó abrir el aviso para desinstalar", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("No", null)
                .show();
    }

    // ------------------------------------------------------------------ utilidades

    private void busy(boolean on) {
        progress.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
    }

    private TextView text(String s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(getColor(color));
        if (regular == null) regular = getResources().getFont(R.font.grotesk_regular);
        t.setTypeface(regular);
        return t;
    }

    private android.graphics.Typeface regular;

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** Barra de almacenamiento: azul hielo lo usado; ámbar si ya pasa el 85 %. */
    public static class Bar extends View {
        private final Paint back = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float target, shown;

        public Bar(Context c, AttributeSet a) {
            super(c, a);
            back.setColor(c.getColor(R.color.line));
        }

        void set(float used) {
            target = Math.max(0, Math.min(1, used));
            fill.setColor(getContext().getColor(target >= 0.85f ? R.color.accent2 : R.color.accent));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float h = getHeight(), rad = h / 2f;
            r.set(0, 0, getWidth(), h);
            c.drawRoundRect(r, rad, rad, back);
            shown += (target - shown) * 0.12f;
            if (Math.abs(target - shown) > 0.002f) postInvalidateOnAnimation();
            else shown = target;
            if (shown > 0) {
                r.set(0, 0, Math.max(h, getWidth() * shown), h);
                c.drawRoundRect(r, rad, rad, fill);
            }
        }
    }
}
