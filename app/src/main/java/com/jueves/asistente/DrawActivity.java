package com.jueves.asistente;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * «Dibuja una orden»: sin escribir y sin hablar. Dibujas con el dedo (un reloj con un 7, una
 * bombilla, una nota musical) y Jueves entiende qué quieres y lo hace. Nada está programado de
 * antes: el dibujo va a Gemini con tu clave, que dice qué orden es. Antes de hacerla te muestra lo
 * que entendió, con unos segundos para cancelar.
 */
public class DrawActivity extends Activity {

    private final Handler main = new Handler(Looper.getMainLooper());
    private Pad pad;
    private TextView hint, card, answer;
    private View cancelBtn, bar;
    private boolean busy, closed;
    private CommandHandler commands;
    private Runnable pending;

    static void open(Context c) {
        c.startActivity(new Intent(c, DrawActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        CrashLog.install(this);
        Window w = getWindow();
        w.setStatusBarColor(0xFF050B10);
        w.setNavigationBarColor(0xFF050B10);
        commands = new CommandHandler(this, false);
        build();
    }

    @Override
    protected void onDestroy() {
        closed = true;
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF050B10);
        GridBackgroundView grid = new GridBackgroundView(this);
        root.addView(grid, new FrameLayout.LayoutParams(-1, -1));

        pad = new Pad(this);
        root.addView(pad, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setPadding(dp(20), dp(34), dp(20), dp(10));
        LinearLayout bar1 = new LinearLayout(this);
        bar1.setGravity(Gravity.CENTER_VERTICAL);
        TextView close = pill("Cerrar", false);
        close.setOnClickListener(v -> finish());
        bar1.addView(close);
        TextView t = new TextView(this);
        t.setText("DIBUJA UNA ORDEN");
        t.setTypeface(Fonts.wide(this));
        t.setTextColor(Color.WHITE);
        t.setTextSize(12);
        t.setLetterSpacing(0.16f);
        t.setGravity(Gravity.CENTER);
        bar1.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        TextView clear = pill("Borrar", false);
        clear.setOnClickListener(v -> {
            Sounds.play(this, Sounds.CLOSE);
            reset();
        });
        bar1.addView(clear);
        top.addView(bar1);
        hint = new TextView(this);
        hint.setText("Sin escribir y sin hablar: dibuja con el dedo lo que quieres. Un reloj con un 7 es una alarma, "
                + "una bombilla prende la luz, una nota musical pone música, una nube con gotas pregunta si llueve.");
        hint.setTextColor(getColor(R.color.muted));
        hint.setTextSize(13.5f);
        hint.setLineSpacing(0, 1.15f);
        hint.setPadding(dp(4), dp(14), dp(4), 0);
        top.addView(hint);
        root.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(16), dp(10), dp(16), dp(26));
        card = new TextView(this);
        card.setTextColor(Color.WHITE);
        card.setTextSize(15.5f);
        card.setLineSpacing(0, 1.15f);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackgroundResource(R.drawable.bubble_jueves);
        card.setVisibility(View.GONE);
        bottom.addView(card, new LinearLayout.LayoutParams(-1, -2));
        bar = new View(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(getColor(R.color.accent));
        bg.setCornerRadius(dp(2));
        bar.setBackground(bg);
        bar.setPivotX(0f);
        bar.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, dp(3));
        blp.topMargin = dp(8);
        bottom.addView(bar, blp);
        answer = new TextView(this);
        answer.setTextColor(Color.WHITE);
        answer.setTextSize(15);
        answer.setPadding(dp(4), dp(10), dp(4), 0);
        answer.setVisibility(View.GONE);
        bottom.addView(answer);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        row.setPadding(0, dp(12), 0, 0);
        TextView cancel = pill("Cancelar", false);
        cancel.setOnClickListener(v -> cancelPending());
        cancel.setVisibility(View.GONE);
        cancelBtn = cancel;
        row.addView(cancel);
        TextView go = pill("Listo, entiéndelo", true);
        go.setOnClickListener(v -> send());
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-2, -2);
        glp.leftMargin = dp(10);
        row.addView(go, glp);
        bottom.addView(row);
        root.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        setContentView(root);
    }

    private TextView pill(String text, boolean primary) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(primary ? 0xFF03141A : Color.WHITE);
        t.setTextSize(14);
        t.setTypeface(Fonts.bold(this));
        t.setPadding(dp(18), dp(11), dp(18), dp(11));
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(22));
        int accent = getColor(R.color.accent);
        if (primary) d.setColor(accent);
        else {
            d.setColor(0x660B1A24);
            d.setStroke(dp(1), (accent & 0x00FFFFFF) | 0x66000000);
        }
        t.setBackground(d);
        return t;
    }

    private void reset() {
        cancelPending();
        pad.clear();
        card.setVisibility(View.GONE);
        answer.setVisibility(View.GONE);
        hint.animate().alpha(1f).setDuration(200).start();
    }

    // ------------------------------------------------------------ entender el dibujo

    /** Si dejas de dibujar un momento, lo manda solo. */
    private final Runnable autoSend = this::send;

    void strokeEnded() {
        main.removeCallbacks(autoSend);
        // Con muchos trazos seguro estás escribiendo: le da más tiempo para terminar la palabra.
        main.postDelayed(autoSend, pad.strokes() >= 4 ? 2600 : 1800);
    }

    void strokeStarted() {
        main.removeCallbacks(autoSend);
        if (hint.getAlpha() > 0.5f) hint.animate().alpha(0.25f).setDuration(250).start();
        if (pending != null) cancelPending();
    }

    private void send() {
        main.removeCallbacks(autoSend);
        if (busy || closed || pad.isEmpty()) return;
        String key = Prefs.get(this, Prefs.KEY_GEMINI, "");
        if (key.isEmpty() && GeminiKeys.all(this).isEmpty() && !Groq.hasKey()) {
            show("Para entender dibujos necesito una clave gratis de Gemini. Se pone en Ajustes, Inteligencia.", null);
            return;
        }
        busy = true;
        Sounds.play(this, Sounds.SEND);
        pad.pulse();
        show("Mirando tu dibujo…", null);
        byte[] jpeg = pad.export();
        new Thread(() -> {
            Silent.Guess g;
            String err = null;
            try {
                g = Silent.interpret(key, Silent.drawingPrompt(), Collections.singletonList(jpeg));
            } catch (Throwable e) {
                g = null;
                err = e instanceof Gemini.GeminiException ? e.getMessage() : "No pude entender el dibujo. Revisa el internet.";
            }
            final Silent.Guess fg = g;
            final String fe = err;
            main.post(() -> {
                busy = false;
                if (closed) return;
                if (fg == null) {
                    Sounds.play(this, Sounds.ERROR);
                    show(fe, null);
                } else if (fg.order.isEmpty()) {
                    Sounds.play(this, Sounds.ERROR);
                    show("Veo " + (fg.saw.isEmpty() ? "algo" : fg.saw) + ", pero no sé qué orden es. Prueba con un "
                            + "dibujo más simple o agrégale una palabra.", null);
                } else if (Silent.needsWords(fg.order)) {
                    show("Entendí «" + fg.order + "». Eso prefiero confirmarlo contigo: dímelo o escríbelo en el chat.", null);
                } else {
                    confirm(fg);
                }
            });
        }).start();
    }

    /** Muestra lo que entendió y lo hace en 3 segundos, salvo que toques Cancelar. */
    private void confirm(Silent.Guess g) {
        Sounds.play(this, Sounds.OPEN);
        String how = !g.read.isEmpty() ? "Leí «" + g.read + "».\n" : g.saw.isEmpty() ? "" : "Veo " + g.saw + ".\n";
        show(how + "Voy a: " + g.order, null);
        cancelBtn.setVisibility(View.VISIBLE);
        bar.setVisibility(View.VISIBLE);
        bar.setScaleX(1f);
        bar.animate().scaleX(0f).setDuration(3000).setInterpolator(null).start();
        pending = () -> {
            pending = null;
            cancelBtn.setVisibility(View.GONE);
            bar.setVisibility(View.INVISIBLE);
            run(g.order);
        };
        main.postDelayed(pending, 3000);
    }

    private void cancelPending() {
        if (pending != null) main.removeCallbacks(pending);
        pending = null;
        bar.animate().cancel();
        bar.setVisibility(View.INVISIBLE);
        cancelBtn.setVisibility(View.GONE);
        if (card.getVisibility() == View.VISIBLE && card.getText().toString().contains("Voy a:")) {
            show("Listo, no lo hago. Dibuja otra cosa cuando quieras.", null);
        }
    }

    private void run(String order) {
        answer.setVisibility(View.VISIBLE);
        answer.setText("…");
        commands.handle(order, said -> main.post(() -> {
            if (closed) return;
            String r = Talk.display(said == null || said.isEmpty() ? "Hecho." : said);
            Prefs.addHistory(this, "(dibujo) " + order, r);
            Sounds.play(this, r.startsWith("No ") ? Sounds.ERROR : Sounds.DONE);
            typeOut(answer, r);
            pad.fadeOut();
        }));
    }

    private void show(String text, Runnable after) {
        card.setVisibility(View.VISIBLE);
        card.setText(text);
        card.setAlpha(0f);
        card.setTranslationY(dp(14));
        card.animate().alpha(1f).translationY(0f).setDuration(320)
                .setInterpolator(new OvershootInterpolator(1.2f)).withEndAction(after).start();
    }

    /** La respuesta aparece escribiéndose, como en un chat. */
    private void typeOut(TextView tv, String text) {
        final int[] i = {0};
        final int step = Math.max(1, text.length() / 60);
        Runnable r = new Runnable() {
            @Override
            public void run() {
                if (closed) return;
                i[0] = Math.min(text.length(), i[0] + step);
                tv.setText(text.substring(0, i[0]));
                if (i[0] < text.length()) main.postDelayed(this, 16);
            }
        };
        r.run();
    }

    // ------------------------------------------------------------ el lienzo

    /** Trazos cian con brillo; se exportan en negro sobre blanco, que Gemini lee mejor. */
    static final class Pad extends View {
        private final List<Path> paths = new ArrayList<>();
        private Path now;
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float lx, ly;

        Pad(Context c) {
            super(c);
            float d = getResources().getDisplayMetrics().density;
            for (Paint p : new Paint[]{glow, line}) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);
            }
            glow.setColor(0x4427DDEE);
            glow.setStrokeWidth(16 * d);
            line.setColor(0xFFB8F6FF);
            line.setStrokeWidth(4.5f * d);
        }

        int strokes() {
            return paths.size();
        }

        boolean isEmpty() {
            return paths.isEmpty();
        }

        void clear() {
            paths.clear();
            now = null;
            setAlpha(1f);
            invalidate();
        }

        void pulse() {
            animate().scaleX(0.97f).scaleY(0.97f).setDuration(120).withEndAction(() ->
                    animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(new OvershootInterpolator(3f)).start()).start();
        }

        void fadeOut() {
            animate().alpha(0.18f).setDuration(900).setInterpolator(new DecelerateInterpolator()).start();
        }

        @Override
        protected void onDraw(Canvas c) {
            for (Path p : paths) {
                c.drawPath(p, glow);
                c.drawPath(p, line);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (getAlpha() < 0.9f) clear();
                    now = new Path();
                    now.moveTo(x, y);
                    paths.add(now);
                    lx = x;
                    ly = y;
                    ((DrawActivity) getContext()).strokeStarted();
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (now != null) {
                        now.quadTo(lx, ly, (x + lx) / 2, (y + ly) / 2);
                        lx = x;
                        ly = y;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (now != null) now.lineTo(x, y);
                    now = null;
                    ((DrawActivity) getContext()).strokeEnded();
                    break;
                default:
                    break;
            }
            invalidate();
            return true;
        }

        /**
         * El dibujo recortado y centrado, negro sobre blanco. Respeta la forma: si escribiste una palabra
         * (ancha y baja) sale ancha, no aplastada en un cuadrado, para que las letras se lean bien.
         */
        byte[] export() {
            RectF all = new RectF();
            RectF r = new RectF();
            for (int i = 0; i < paths.size(); i++) {
                paths.get(i).computeBounds(r, true);
                if (i == 0) all.set(r);
                else all.union(r);
            }
            float w = Math.max(1f, all.width()), h = Math.max(1f, all.height());
            float aspect = Math.max(0.5f, Math.min(3f, w / h));
            int outW = aspect >= 1 ? 1024 : Math.round(1024 * aspect);
            int outH = aspect >= 1 ? Math.round(1024 / aspect) : 1024;
            outW = Math.max(outW, 320);
            outH = Math.max(outH, 320);
            Bitmap bm = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            c.drawColor(Color.WHITE);
            float scale = Math.min(outW * 0.86f / w, outH * 0.80f / h);
            Matrix m = new Matrix();
            m.postTranslate(-all.centerX(), -all.centerY());
            m.postScale(scale, scale);
            m.postTranslate(outW / 2f, outH / 2f);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(Color.BLACK);
            p.setStrokeWidth(Math.max(5f, Math.min(12f, line.getStrokeWidth() * scale)));
            Path out = new Path();
            for (Path path : paths) {
                out.reset();
                path.transform(m, out);
                c.drawPath(out, p);
            }
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            bm.compress(Bitmap.CompressFormat.JPEG, 90, o);
            bm.recycle();
            return o.toByteArray();
        }
    }
}
