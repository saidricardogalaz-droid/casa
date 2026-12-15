package com.jueves.asistente;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.OverScroller;

/**
 * Una rueda de números como la de los relojes: se gira con el dedo, frena sola y se acomoda
 * en el número más cercano. El del centro se ve grande y claro; los de arriba y abajo se
 * desvanecen. Da vueltas sin fin (después del 59 viene el 0).
 */
final class WheelView extends View {

    interface Listener {
        void changed(WheelView w, int value);
    }

    private final float dp;
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fade = new Paint();
    private final Paint band = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final OverScroller scroller;
    private final int minFling, maxFling;
    private VelocityTracker tracker;

    private int min = 0, max = 59;
    private float offset;          // en filas: 0 = el primer número al centro
    private float lastY;
    private int lastTick = Integer.MIN_VALUE;
    private Listener listener;
    private final float rowH;
    private int textColor, mutedColor, accent;

    WheelView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        rowH = 46 * dp;
        scroller = new OverScroller(c);
        ViewConfiguration vc = ViewConfiguration.get(c);
        minFling = vc.getScaledMinimumFlingVelocity();
        maxFling = vc.getScaledMaximumFlingVelocity();
        textColor = c.getColor(R.color.text);
        mutedColor = c.getColor(R.color.muted);
        accent = c.getColor(R.color.accent);
        big.setTypeface(Fonts.light(c));
        big.setTextAlign(Paint.Align.CENTER);
        band.setColor(0x1427DDEE);
        setHapticFeedbackEnabled(true);
        setFocusable(true);
    }

    void setRange(int min, int max) {
        this.min = min;
        this.max = max;
        invalidate();
    }

    void setListener(Listener l) {
        listener = l;
    }

    int value() {
        int n = max - min + 1;
        int i = Math.round(offset) % n;
        if (i < 0) i += n;
        return min + i;
    }

    /** Lleva la rueda a un valor; con animación si ya se estaba viendo. */
    void setValue(int v, boolean animate) {
        int n = max - min + 1;
        int target = v - min;
        float cur = offset;
        int base = (int) Math.floor(cur / n) * n;
        float best = base + target;
        for (int k = -1; k <= 1; k++) {
            float cand = base + k * n + target;
            if (Math.abs(cand - cur) < Math.abs(best - cur)) best = cand;
        }
        scroller.forceFinished(true);
        if (animate && isShown()) {
            scroller.startScroll(0, Math.round(cur * rowH), 0, Math.round((best - cur) * rowH), 420);
        } else {
            offset = best;
        }
        lastTick = value();
        invalidate();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = resolveSize(Math.round(84 * dp), wSpec);
        int h = resolveSize(Math.round(rowH * 5), hSpec);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        // Arriba y abajo se funden con el fondo de la tarjeta.
        fade.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xFF071722, 0x00071722, 0x00071722, 0xFF071722},
                new float[]{0f, 0.36f, 0.64f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        if (scroller.computeScrollOffset()) {
            offset = scroller.getCurrY() / rowH;
            postInvalidateOnAnimation();
        } else if (Math.abs(offset - Math.round(offset)) > 0.001f && tracker == null) {
            snap();
        }
        tick();
        int w = getWidth(), h = getHeight();
        float cy = h / 2f;
        c.drawRoundRect(new RectF(4 * dp, cy - rowH / 2, w - 4 * dp, cy + rowH / 2), 14 * dp, 14 * dp, band);
        int n = max - min + 1;
        int first = (int) Math.floor(offset) - 3;
        for (int i = first; i <= first + 7; i++) {
            float y = cy + (i - offset) * rowH;
            float dist = Math.abs(y - cy) / rowH;          // 0 en el centro
            if (dist > 2.6f) continue;
            int idx = ((i % n) + n) % n;
            float near = Math.max(0f, 1f - dist);
            big.setTextSize((22 + 14 * near) * dp);
            big.setColor(blend(mutedColor, near > 0.5f ? accent : textColor, near));
            big.setAlpha((int) (255 * Math.max(0.25f, 1f - dist * 0.32f)));
            String s = String.format(java.util.Locale.ROOT, "%02d", min + idx);
            c.drawText(s, w / 2f, y - (big.descent() + big.ascent()) / 2, big);
        }
        c.drawRect(0, 0, w, h, fade);
    }

    private static int blend(int a, int b, float t) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return 0xFF000000 | ((int) (ar + (br - ar) * t) << 16) | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }

    private void tick() {
        int v = value();
        if (v != lastTick) {
            if (lastTick != Integer.MIN_VALUE) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (listener != null) listener.changed(this, v);
            }
            lastTick = v;
        }
    }

    private void snap() {
        float target = Math.round(offset);
        scroller.startScroll(0, Math.round(offset * rowH), 0, Math.round((target - offset) * rowH), 220);
        postInvalidateOnAnimation();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                scroller.forceFinished(true);
                if (tracker != null) tracker.recycle();
                tracker = VelocityTracker.obtain();
                tracker.addMovement(e);
                lastY = e.getY();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (tracker != null) tracker.addMovement(e);
                offset -= (e.getY() - lastY) / rowH;
                lastY = e.getY();
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                float vy = 0;
                if (tracker != null) {
                    tracker.addMovement(e);
                    tracker.computeCurrentVelocity(1000, maxFling);
                    vy = tracker.getYVelocity();
                    tracker.recycle();
                    tracker = null;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_UP && Math.abs(vy) > minFling) {
                    // Calcula dónde frenaría y lo deja justo en un número.
                    float travel = -vy * 0.32f / rowH;
                    float target = Math.round(offset + travel);
                    int ms = (int) Math.min(900, 250 + Math.abs(travel) * 40);
                    scroller.startScroll(0, Math.round(offset * rowH), 0, Math.round((target - offset) * rowH), ms);
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP
                        && Math.abs(e.getEventTime() - e.getDownTime()) < 200) {
                    // Un toque arriba o abajo del centro avanza uno.
                    float rows = (e.getY() - getHeight() / 2f) / rowH;
                    float target = Math.round(offset + Math.round(rows));
                    scroller.startScroll(0, Math.round(offset * rowH), 0, Math.round((target - offset) * rowH), 240);
                    if (Math.round(rows) != 0) performClick();
                } else {
                    snap();
                }
                invalidate();
                return true;
            }
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
