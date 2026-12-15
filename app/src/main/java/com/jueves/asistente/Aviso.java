package com.jueves.asistente;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Los avisos cortos ("Copiado", "Listo, borré 3") con el estilo de Jueves: una píldora oscura
 * que sube suave desde abajo, en vez del globo gris de Android. Se usa como Toast:
 * {@code Aviso.make(this, "Copiado", Toast.LENGTH_SHORT).show()}.
 * Fuera de una pantalla de Jueves (desde el servicio) usa el aviso normal de Android.
 */
final class Aviso {

    private static final Object TAG = new Object();

    private final Context c;
    private final CharSequence text;
    private final boolean longer;

    private Aviso(Context c, CharSequence text, int length) {
        this.c = c;
        this.text = text;
        this.longer = length == Toast.LENGTH_LONG;
    }

    static Aviso make(Context c, CharSequence text, int length) {
        return new Aviso(c, text, length);
    }

    void show() {
        if (!(c instanceof Activity) || ((Activity) c).isFinishing() || ((Activity) c).isDestroyed()) {
            Toast.makeText(c, text, longer ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
            return;
        }
        final Activity a = (Activity) c;
        a.runOnUiThread(() -> showIn(a));
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    private void showIn(Activity a) {
        View content = a.findViewById(android.R.id.content);
        if (!(content instanceof FrameLayout)) {
            Toast.makeText(a, text, longer ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
            return;
        }
        final FrameLayout root = (FrameLayout) content;
        // Uno a la vez: el nuevo reemplaza al anterior
        for (int i = root.getChildCount() - 1; i >= 0; i--) {
            if (root.getChildAt(i).getTag() == TAG) root.removeViewAt(i);
        }

        LinearLayout pill = new LinearLayout(a);
        pill.setTag(TAG);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(16), dp(12), dp(18), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF20A1F29);
        bg.setCornerRadius(dp(22));
        bg.setStroke(dp(1), a.getColor(R.color.line));
        pill.setBackground(bg);
        pill.setElevation(dp(12));

        View dot = new View(a);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(a.getColor(R.color.accent));
        dot.setBackground(d);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dlp.rightMargin = dp(10);
        pill.addView(dot, dlp);

        TextView t = new TextView(a);
        t.setText(text);
        t.setTextColor(a.getColor(R.color.text));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        t.setTypeface(Fonts.medium(a));
        t.setLineSpacing(dp(2), 1f);
        t.setMaxLines(4);
        pill.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int bottom = dp(110);   // encima de la barra de pestañas
        WindowInsets in = root.getRootWindowInsets();
        if (in != null) bottom += in.getSystemWindowInsetBottom() / 2;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = bottom;
        lp.leftMargin = dp(24);
        lp.rightMargin = dp(24);
        root.addView(pill, lp);
        pill.setOnClickListener(v -> hide(root, pill));

        pill.setAlpha(0f);
        pill.setTranslationY(dp(24));
        pill.setScaleX(0.96f);
        pill.setScaleY(0.96f);
        pill.animate().alpha(1f).translationY(0).scaleX(1f).scaleY(1f)
                .setDuration(260).setInterpolator(new DecelerateInterpolator(2f)).start();
        pill.postDelayed(() -> hide(root, pill), longer ? 3600 : 2200);
    }

    private void hide(FrameLayout root, View pill) {
        if (pill.getParent() == null) return;
        pill.animate().alpha(0f).translationY(dp(16)).setDuration(220)
                .withEndAction(() -> root.removeView(pill)).start();
    }
}
