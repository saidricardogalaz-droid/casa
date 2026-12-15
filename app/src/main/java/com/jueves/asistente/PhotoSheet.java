package com.jueves.asistente;

import android.app.Activity;
import android.app.Dialog;
import android.content.ContentUris;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Size;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * La hoja del «+» del chat: sube desde abajo con tus fotos recientes en una cuadrícula.
 * Tocas una y aparece su número en un círculo; arriba sale «Agregar 1 foto». También
 * lleva a todas tus fotos, a un archivo o a las ideas. Se arrastra hacia abajo para cerrarla.
 */
final class PhotoSheet {

    interface Host {
        void add(List<Uri> photos);

        void allPhotos();

        void files();

        void ideas();

        void askPermission();
    }

    /** Solo para las pruebas: miniaturas de mentira en vez de las fotos del teléfono. */
    static List<Bitmap> testTiles;

    private static final int RECENT = 60;

    private final Activity a;
    private final Host host;
    private final int max;
    private final float d;
    private final Dialog dialog;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private final List<Uri> chosen = new ArrayList<>();
    private final List<TextView> badges = new ArrayList<>();
    private final List<Uri> uris = new ArrayList<>();
    private LinearLayout sheet;
    private TextView add;
    private TextView title;
    private boolean closing;

    private PhotoSheet(Activity a, int max, Host host) {
        this.a = a;
        this.host = host;
        this.max = Math.max(1, max);
        this.d = a.getResources().getDisplayMetrics().density;
        dialog = new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
    }

    static PhotoSheet show(Activity a, int max, Host host) {
        PhotoSheet s = new PhotoSheet(a, max, host);
        s.build();
        return s;
    }

    static boolean canRead(Activity a) {
        String perm = Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_IMAGES"
                : android.Manifest.permission.READ_EXTERNAL_STORAGE;
        return a.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    private int dp(float v) {
        return Math.round(v * d);
    }

    private void build() {
        FrameLayout root = new FrameLayout(a);
        root.setOnClickListener(v -> close());

        sheet = new LinearLayout(a);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setClickable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(a.getColor(R.color.surface));
        bg.setStroke(dp(1), 0x3327DDEE);
        float r = dp(26);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheet.setBackground(bg);
        sheet.setPadding(0, dp(10), 0, 0);

        // la manilla para arrastrar
        View grip = new View(a);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x55E6F4F7);
        g.setCornerRadius(dp(3));
        grip.setBackground(g);
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(dp(40), dp(5));
        gl.gravity = Gravity.CENTER_HORIZONTAL;
        sheet.addView(grip, gl);

        // arriba: X, título y «Agregar N fotos»
        FrameLayout head = new FrameLayout(a);
        head.setPadding(dp(14), dp(10), dp(14), dp(8));
        ImageView x = new ImageView(a);
        x.setImageResource(R.drawable.ic_close);
        x.setColorFilter(a.getColor(R.color.text));
        x.setPadding(dp(10), dp(10), dp(10), dp(10));
        x.setBackgroundResource(R.drawable.btn_round);
        x.setContentDescription("Cerrar");
        x.setOnClickListener(v -> close());
        head.addView(x, new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.START | Gravity.CENTER_VERTICAL));
        title = new TextView(a);
        title.setText("Mandarle algo");
        title.setTextColor(a.getColor(R.color.text));
        title.setTextSize(17);
        title.setTypeface(Fonts.wideBold(a));
        head.addView(title, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        add = new TextView(a);
        add.setTextColor(0xFF03080D);
        add.setTextSize(15);
        add.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        add.setGravity(Gravity.CENTER);
        add.setPadding(dp(18), 0, dp(18), 0);
        GradientDrawable ab = new GradientDrawable();
        ab.setColor(a.getColor(R.color.text));
        ab.setCornerRadius(dp(24));
        add.setBackground(ab);
        add.setVisibility(View.INVISIBLE);
        add.setOnClickListener(v -> {
            if (chosen.isEmpty()) return;
            List<Uri> out = new ArrayList<>(chosen);
            close();
            host.add(out);
        });
        head.addView(add, new FrameLayout.LayoutParams(-2, dp(44), Gravity.END | Gravity.CENTER_VERTICAL));
        sheet.addView(head);

        // atajos
        LinearLayout shortcuts = new LinearLayout(a);
        shortcuts.setPadding(dp(14), 0, dp(14), dp(12));
        shortcuts.addView(shortcut(R.drawable.ic_image, "Todas tus fotos", () -> {
            close();
            host.allPhotos();
        }));
        shortcuts.addView(shortcut(R.drawable.ic_attach, "Un archivo", () -> {
            close();
            host.files();
        }));
        shortcuts.addView(shortcut(R.drawable.ic_star, "Ideas", () -> {
            close();
            host.ideas();
        }));
        sheet.addView(shortcuts);

        // la cuadrícula de fotos recientes
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        GridLayout grid = new GridLayout(a);
        grid.setColumnCount(3);
        grid.setPadding(dp(2), 0, dp(2), dp(16));
        sv.addView(grid);
        int h = Math.round(a.getResources().getDisplayMetrics().heightPixels * 0.42f);
        sheet.addView(sv, new LinearLayout.LayoutParams(-1, h));

        TextView note = new TextView(a);
        note.setTextColor(a.getColor(R.color.muted));
        note.setTextSize(12);
        note.setPadding(dp(18), dp(4), dp(18), dp(14));
        note.setText("Jueves lo mira con Gemini: se manda a Google con tu pregunta. Hasta " + max
                + (max == 1 ? " cosa" : " cosas") + " más en este mensaje.");
        sheet.addView(note);

        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        root.addView(sheet, sl);
        dragToClose(grip, head);

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setDimAmount(0.55f);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            if (Build.VERSION.SDK_INT >= 31) {
                w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                w.getAttributes().setBlurBehindRadius(dp(18));
            }
            w.setWindowAnimations(0);
        }
        dialog.setOnDismissListener(di -> io.shutdownNow());
        dialog.show();

        // sube desde abajo, con un frenado suave
        sheet.setTranslationY(h + dp(260));
        sheet.animate().translationY(0).setDuration(340).setInterpolator(new DecelerateInterpolator(2.2f)).start();

        fill(grid);
    }

    private View shortcut(int icon, String text, Runnable go) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextColor(a.getColor(R.color.text));
        t.setTextSize(13);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(8), dp(12), dp(8), dp(10));
        t.setBackgroundResource(R.drawable.card);
        android.graphics.drawable.Drawable ic = a.getDrawable(icon);
        if (ic != null) {
            ic = ic.mutate();
            ic.setTint(a.getColor(R.color.accent));
            ic.setBounds(0, 0, dp(22), dp(22));
            t.setCompoundDrawablesRelative(null, ic, null, null);
            t.setCompoundDrawablePadding(dp(6));
        }
        t.setOnClickListener(v -> {
            MainActivity.press(v);
            go.run();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.leftMargin = dp(4);
        lp.rightMargin = dp(4);
        t.setLayoutParams(lp);
        return t;
    }

    private void fill(GridLayout grid) {
        int side = (a.getResources().getDisplayMetrics().widthPixels - dp(4)) / 3 - dp(4);
        if (testTiles != null) {
            for (int i = 0; i < testTiles.size(); i++) {
                Uri u = Uri.parse("content://prueba/foto/" + i);
                uris.add(u);
                grid.addView(tile(u, side, testTiles.get(i)));
            }
            return;
        }
        if (!canRead(a)) {
            grid.setColumnCount(1);
            TextView ask = new TextView(a);
            ask.setText("Para mostrarte aquí tus últimas fotos necesito permiso para verlas.\nNo salen de tu teléfono "
                    + "hasta que eliges una.\n\nToca aquí para darlo");
            ask.setTextColor(a.getColor(R.color.text));
            ask.setTextSize(14);
            ask.setGravity(Gravity.CENTER);
            ask.setLineSpacing(0, 1.2f);
            ask.setPadding(dp(18), dp(28), dp(18), dp(28));
            ask.setBackgroundResource(R.drawable.card);
            ask.setOnClickListener(v -> {
                close();
                host.askPermission();
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = a.getResources().getDisplayMetrics().widthPixels - dp(32);
            lp.setMargins(dp(14), dp(6), dp(14), dp(6));
            grid.addView(ask, lp);
            return;
        }
        io.execute(() -> {
            List<Uri> found = new ArrayList<>();
            Uri base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            try (Cursor c = a.getContentResolver().query(base, new String[]{MediaStore.Images.Media._ID}, null, null,
                    MediaStore.Images.Media.DATE_ADDED + " DESC")) {
                while (c != null && c.moveToNext() && found.size() < RECENT) {
                    found.add(ContentUris.withAppendedId(base, c.getLong(0)));
                }
            } catch (Throwable ignored) {
            }
            main.post(() -> {
                if (!dialog.isShowing()) return;
                if (found.isEmpty()) {
                    grid.setColumnCount(1);
                    TextView none = new TextView(a);
                    none.setText("No encontré fotos en el teléfono. Prueba con «Todas tus fotos».");
                    none.setTextColor(a.getColor(R.color.muted));
                    none.setPadding(dp(18), dp(24), dp(18), dp(24));
                    grid.addView(none);
                    return;
                }
                for (Uri u : found) {
                    uris.add(u);
                    grid.addView(tile(u, side, null));
                }
            });
        });
    }

    private View tile(Uri u, int side, Bitmap ready) {
        FrameLayout box = new FrameLayout(a);
        ImageView img = new ImageView(a);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        img.setBackgroundColor(a.getColor(R.color.surface2));
        img.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(10));
            }
        });
        img.setClipToOutline(true);
        box.addView(img, new FrameLayout.LayoutParams(-1, -1));
        if (ready != null) img.setImageBitmap(ready);
        else io.execute(() -> {
            Bitmap b = null;
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    b = a.getContentResolver().loadThumbnail(u, new Size(side, side), null);
                } else {
                    b = MediaStore.Images.Thumbnails.getThumbnail(a.getContentResolver(), ContentUris.parseId(u),
                            MediaStore.Images.Thumbnails.MINI_KIND, null);
                }
            } catch (Throwable ignored) {
            }
            final Bitmap got = b;
            main.post(() -> {
                if (got == null) return;
                img.setAlpha(0f);
                img.setImageBitmap(got);
                img.animate().alpha(1f).setDuration(180).start();
            });
        });

        // el borde celeste y el número cuando está elegida
        View ring = new View(a);
        GradientDrawable rg = new GradientDrawable();
        rg.setColor(0x2627DDEE);
        rg.setStroke(dp(3), a.getColor(R.color.accent));
        rg.setCornerRadius(dp(10));
        ring.setBackground(rg);
        ring.setVisibility(View.INVISIBLE);
        box.addView(ring, new FrameLayout.LayoutParams(-1, -1));

        TextView badge = new TextView(a);
        badge.setTextColor(0xFF03080D);
        badge.setTextSize(13);
        badge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable bb = new GradientDrawable();
        bb.setShape(GradientDrawable.OVAL);
        bb.setColor(a.getColor(R.color.accent));
        bb.setStroke(dp(2), 0xFFFFFFFF);
        badge.setBackground(bb);
        badge.setTag(u);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP | Gravity.START);
        bl.setMargins(dp(7), dp(7), 0, 0);
        badge.setVisibility(View.INVISIBLE);
        box.addView(badge, bl);
        badges.add(badge);

        // el circulito vacío que invita a elegir
        View hint = new View(a);
        GradientDrawable hb = new GradientDrawable();
        hb.setShape(GradientDrawable.OVAL);
        hb.setColor(0x33000000);
        hb.setStroke(dp(2), 0xDDFFFFFF);
        hint.setBackground(hb);
        box.addView(hint, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP | Gravity.START) {{
            setMargins(dp(8), dp(8), 0, 0);
        }});

        box.setContentDescription("Foto " + (uris.indexOf(u) + 1));
        box.setOnClickListener(v -> {
            MainActivity.press(v);
            boolean on = !chosen.contains(u);
            if (on && chosen.size() >= max) {
                Aviso.make(a, "Puedes mandar hasta " + max + (max == 1 ? " cosa" : " cosas") + " más.", 0).show();
                return;
            }
            if (on) chosen.add(u);
            else chosen.remove(u);
            ring.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
            hint.setVisibility(on ? View.INVISIBLE : View.VISIBLE);
            img.animate().scaleX(on ? 0.9f : 1f).scaleY(on ? 0.9f : 1f).setDuration(200)
                    .setInterpolator(new DecelerateInterpolator()).start();
            if (on) {
                badge.setVisibility(View.VISIBLE);
                badge.setScaleX(0.2f);
                badge.setScaleY(0.2f);
                badge.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(new OvershootInterpolator(2.4f)).start();
            } else {
                badge.setVisibility(View.INVISIBLE);
            }
            renumber();
        });
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = side;
        lp.height = side;
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        box.setLayoutParams(lp);
        return box;
    }

    /** Pone los números en el orden en que las elegiste y muestra u oculta «Agregar». */
    private void renumber() {
        for (TextView b : badges) {
            int i = chosen.indexOf((Uri) b.getTag());
            if (i >= 0) b.setText(String.valueOf(i + 1));
        }
        int n = chosen.size();
        if (n == 0) {
            title.animate().alpha(1f).setDuration(180).start();
            if (add.getVisibility() == View.VISIBLE) {
                add.animate().alpha(0f).scaleX(0.8f).scaleY(0.8f).setDuration(150)
                        .withEndAction(() -> add.setVisibility(View.INVISIBLE)).start();
            }
            return;
        }
        add.setText(n == 1 ? "Agregar 1 foto" : "Agregar " + n + " fotos");
        title.animate().alpha(0f).setDuration(150).start();
        if (add.getVisibility() != View.VISIBLE) {
            add.setVisibility(View.VISIBLE);
            add.setAlpha(0f);
            add.setScaleX(0.8f);
            add.setScaleY(0.8f);
            add.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240)
                    .setInterpolator(new OvershootInterpolator(1.6f)).start();
        }
    }

    /** Se arrastra la hoja hacia abajo para cerrarla, como un cajón. */
    private void dragToClose(View... handles) {
        final float[] start = new float[1];
        View.OnTouchListener l = (v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    start[0] = e.getRawY();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    sheet.setTranslationY(Math.max(0, e.getRawY() - start[0]));
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (sheet.getTranslationY() > dp(110)) close();
                    else sheet.animate().translationY(0).setDuration(200).start();
                    return true;
            }
            return false;
        };
        for (View h : handles) h.setOnTouchListener(l);
    }

    void close() {
        if (closing) return;
        closing = true;
        sheet.animate().translationY(sheet.getHeight() + dp(40)).setDuration(230)
                .setInterpolator(new android.view.animation.AccelerateInterpolator(1.6f))
                .withEndAction(() -> {
                    try {
                        dialog.dismiss();
                    } catch (Exception ignored) {
                    }
                }).start();
    }

    boolean isShowing() {
        return dialog.isShowing();
    }
}
