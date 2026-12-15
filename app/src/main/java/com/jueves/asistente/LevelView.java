package com.jueves.asistente;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.View;

import java.util.Locale;

/**
 * Nivel de burbuja en 3D. Con el teléfono acostado es un plato redondo que
 * se inclina igual que la superficie (exagerado para que se note) con la
 * burbuja corriendo hacia el lado alto; con el teléfono parado es un tubo.
 * Cuando queda derecho se pone verde y vibra una vez.
 */
public class LevelView extends View {

    interface Listener {
        void onReading(String mode, float degrees, boolean level);
    }

    private static final int ICE = 0x27DDEE, OK = 0x3EE08F, AMBER = 0xFFB547;

    private final float dp;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF box = new RectF();

    private float gx, gy, gz = 9.81f;          // suavizado
    private float offX, offY, offEdge;         // calibración
    private boolean frozen, wasLevel;
    private float shownX, shownY, shownEdge;
    private Listener listener;
    private long lastReport;
    private float sx, sy;

    public LevelView(Context c) {
        this(c, null);
    }

    public LevelView(Context c, android.util.AttributeSet a) {
        super(c, a);
        dp = getResources().getDisplayMetrics().density;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        big.setTypeface(Fonts.light(c));
        big.setTextAlign(Paint.Align.CENTER);
        small.setTypeface(Fonts.medium(c));
        small.setTextAlign(Paint.Align.CENTER);
    }

    void setListener(Listener l) {
        listener = l;
    }

    /** Lectura del acelerómetro o del sensor de gravedad (m/s²). */
    void onGravity(float x, float y, float z) {
        if (frozen) return;
        float k = 0.18f;
        gx += (x - gx) * k;
        gy += (y - gy) * k;
        gz += (z - gz) * k;
    }

    boolean flat() {
        float g = (float) Math.sqrt(gx * gx + gy * gy + gz * gz);
        return g > 0 && Math.abs(gz) / g > 0.78f;
    }

    /** Inclinación hacia la derecha y hacia arriba, en grados (acostado). */
    private float tiltX() {
        float g = norm();
        return (float) Math.toDegrees(Math.asin(clamp(gx / g, -1, 1))) - offX;
    }

    private float tiltY() {
        float g = norm();
        return (float) Math.toDegrees(Math.asin(clamp(gy / g, -1, 1))) - offY;
    }

    /** Parado: cuánto se aleja del vertical u horizontal más cercano. */
    private float edge() {
        float a = (float) Math.toDegrees(Math.atan2(gx, gy));
        float nearest = Math.round(a / 90f) * 90f;
        return a - nearest - offEdge;
    }

    private float norm() {
        float g = (float) Math.sqrt(gx * gx + gy * gy + gz * gz);
        return g == 0 ? 9.81f : g;
    }

    void calibrate() {
        offX = offY = offEdge = 0;
        if (flat()) {
            offX = tiltX();
            offY = tiltY();
        } else {
            offEdge = edge();
        }
    }

    void resetCalibration() {
        offX = offY = offEdge = 0;
    }

    boolean isCalibrated() {
        return offX != 0 || offY != 0 || offEdge != 0;
    }

    void setFrozen(boolean f) {
        frozen = f;
    }

    boolean isFrozen() {
        return frozen;
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        fill.setShader(new LinearGradient(0, 0, 0, h, 0xFF071019, 0xFF03070A, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, fill);
        fill.setShader(null);
        boolean flat = flat();
        float k = 0.25f;
        shownX += (tiltX() - shownX) * k;
        shownY += (tiltY() - shownY) * k;
        shownEdge += (edge() - shownEdge) * k;
        float deg = flat ? (float) Math.hypot(shownX, shownY) : Math.abs(shownEdge);
        boolean level = deg < 0.5f;
        if (level && !wasLevel) performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        wasLevel = level;
        int col = level ? OK : deg < 2 ? AMBER : ICE;

        if (flat) drawDish(c, w, h, col);
        else drawTube(c, w, h, col);

        // número grande
        big.setTextSize(64 * dp);
        big.setColor(argb(level ? OK : 0xE6F4F7, 1));
        String n = String.format(Locale.ROOT, "%.1f°", deg).replace(".", ",");
        c.drawText(n, w / 2f, h * 0.27f, big);
        small.setTextSize(14 * dp);
        small.setColor(argb(level ? OK : 0x7E96A3, 1));
        String sub = level ? "Está derecho" : flat ? lean(shownX, shownY) : (shownEdge > 0 ? "Baja el lado izquierdo" : "Baja el lado derecho");
        if (frozen) sub = "Medida fijada";
        c.drawText(sub, w / 2f, h * 0.27f + 28 * dp, small);

        long now = SystemClock.uptimeMillis();
        if (listener != null && now - lastReport > 250) {
            lastReport = now;
            listener.onReading(flat ? "flat" : "edge", deg, level);
        }
        postInvalidateOnAnimation();
    }

    private static String lean(float x, float y) {
        // la burbuja va al lado alto, así que hay que bajar ese lado
        String side = Math.abs(x) > Math.abs(y) ? (x > 0 ? "derecho" : "izquierdo") : (y > 0 ? "de arriba" : "de abajo");
        return "Baja el lado " + side;
    }

    // ------------------------------------------------------------ plato (acostado)

    private float ax, az;   // inclinación visual del plato, radianes

    private boolean project(float x, float y, float z, float cx, float cy, float scale) {
        // girar el plato
        float ca = (float) Math.cos(ax), sa = (float) Math.sin(ax);
        float y1 = y * ca - z * sa, z1 = y * sa + z * ca;
        float cz = (float) Math.cos(az), szz = (float) Math.sin(az);
        float x2 = x * cz - y1 * szz, y2 = x * szz + y1 * cz;
        // cámara fija mirando desde arriba y adelante
        float p = 0.95f, sp = (float) Math.sin(p), cp = (float) Math.cos(p), dist = 3.4f;
        float py = y2 - dist * sp, pz = z1 + dist * cp;
        float yy = py * cp + pz * sp, zz = -py * sp + pz * cp;
        if (zz < 0.1f) return false;
        sx = cx + x2 * scale / zz;
        sy = cy - yy * scale / zz;
        return true;
    }

    private void drawDish(Canvas c, int w, int h, int col) {
        float cx = w / 2f, cy = h * 0.58f, scale = Math.min(w, h * 0.7f) * 1.55f;
        float maxTilt = 0.42f;
        ax += (clamp(-shownY * 0.06f, -maxTilt, maxTilt) - ax) * 0.3f;
        az += (clamp(-shownX * 0.06f, -maxTilt, maxTilt) - az) * 0.3f;
        int n = 72;
        float thick = 0.12f;
        // borde (lado que se ve)
        for (int i = 0; i < n; i++) {
            double a0 = i * 2 * Math.PI / n, a1 = (i + 1) * 2 * Math.PI / n;
            path.reset();
            project((float) Math.sin(a0), 0, (float) Math.cos(a0), cx, cy, scale);
            path.moveTo(sx, sy);
            project((float) Math.sin(a1), 0, (float) Math.cos(a1), cx, cy, scale);
            path.lineTo(sx, sy);
            project((float) Math.sin(a1), -thick, (float) Math.cos(a1), cx, cy, scale);
            path.lineTo(sx, sy);
            project((float) Math.sin(a0), -thick, (float) Math.cos(a0), cx, cy, scale);
            path.lineTo(sx, sy);
            path.close();
            float shade = 0.35f + 0.65f * (float) Math.max(0, -Math.cos((a0 + a1) / 2));
            fill.setColor(argb(mix(0x0E1D27, 0x2A4A5C, shade), 1));
            c.drawPath(path, fill);
        }
        // cara de arriba
        path.reset();
        for (int i = 0; i <= n; i++) {
            double a = i * 2 * Math.PI / n;
            project((float) Math.sin(a), 0, (float) Math.cos(a), cx, cy, scale);
            if (i == 0) path.moveTo(sx, sy);
            else path.lineTo(sx, sy);
        }
        path.close();
        fill.setColor(0xFF0A1A24);
        c.drawPath(path, fill);
        stroke.setStrokeWidth(1.6f * dp);
        stroke.setColor(argb(col, 0.8f));
        c.drawPath(path, stroke);
        // anillos guía de 1°, 3° y 6°
        for (float r : new float[]{0.18f, 0.45f, 0.78f}) {
            path.reset();
            for (int i = 0; i <= 48; i++) {
                double a = i * 2 * Math.PI / 48;
                project(r * (float) Math.sin(a), 0, r * (float) Math.cos(a), cx, cy, scale);
                if (i == 0) path.moveTo(sx, sy);
                else path.lineTo(sx, sy);
            }
            stroke.setStrokeWidth(dp);
            stroke.setColor(argb(ICE, r < 0.2f ? 0.5f : 0.18f));
            c.drawPath(path, stroke);
        }
        project(-1, 0, 0, cx, cy, scale);
        float l0 = sx, l1 = sy;
        project(1, 0, 0, cx, cy, scale);
        stroke.setColor(argb(ICE, 0.12f));
        c.drawLine(l0, l1, sx, sy, stroke);
        project(0, 0, -1, cx, cy, scale);
        l0 = sx;
        l1 = sy;
        project(0, 0, 1, cx, cy, scale);
        c.drawLine(l0, l1, sx, sy, stroke);
        // burbuja: corre hacia el lado alto (x a la derecha, z hacia arriba de la pantalla)
        float bx = clamp(shownX / 8f, -1, 1), bz = clamp(shownY / 8f, -1, 1);
        float len = (float) Math.hypot(bx, bz);
        if (len > 0.85f) {
            bx *= 0.85f / len;
            bz *= 0.85f / len;
        }
        project(bx, 0.02f, bz, cx, cy, scale);
        bubble(c, sx, sy, 24 * dp, col);
    }

    // ------------------------------------------------------------ tubo (parado)

    private void drawTube(Canvas c, int w, int h, int col) {
        float cx = w / 2f, cy = h * 0.58f;
        float len = w * 0.82f, rad = 34 * dp;
        c.save();
        c.rotate(-shownEdge, cx, cy);
        box.set(cx - len / 2, cy - rad, cx + len / 2, cy + rad);
        fill.setShader(new LinearGradient(0, cy - rad, 0, cy + rad,
                new int[]{0xFF2A4A5C, 0xFF0A1A24, 0xFF0A141B}, new float[]{0, 0.45f, 1}, Shader.TileMode.CLAMP));
        c.drawRoundRect(box, rad, rad, fill);
        fill.setShader(null);
        stroke.setStrokeWidth(1.6f * dp);
        stroke.setColor(argb(col, 0.8f));
        c.drawRoundRect(box, rad, rad, stroke);
        stroke.setColor(argb(ICE, 0.5f));
        stroke.setStrokeWidth(dp);
        float gap = 30 * dp;
        c.drawLine(cx - gap, cy - rad * 0.7f, cx - gap, cy + rad * 0.7f, stroke);
        c.drawLine(cx + gap, cy - rad * 0.7f, cx + gap, cy + rad * 0.7f, stroke);
        float off = clamp(-shownEdge / 8f, -1, 1) * (len / 2 - rad);
        bubble(c, cx + off, cy - rad * 0.18f, rad * 0.62f, col);
        c.restore();
    }

    private void bubble(Canvas c, float x, float y, float r, int col) {
        fill.setShader(new RadialGradient(x, y + r * 0.6f, r * 1.6f, argb(0x000000, 0.45f), 0, Shader.TileMode.CLAMP));
        c.drawCircle(x, y + r * 0.6f, r * 1.4f, fill);
        fill.setShader(new RadialGradient(x - r * 0.35f, y - r * 0.4f, r * 1.3f,
                new int[]{0xFFFFFFFF, argb(col, 0.95f), argb(mix(col, 0x000000, 0.5f), 0.95f)},
                new float[]{0, 0.4f, 1}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r, fill);
        fill.setShader(null);
        fill.setColor(argb(0xFFFFFF, 0.8f));
        c.drawCircle(x - r * 0.35f, y - r * 0.4f, r * 0.18f, fill);
    }

    static float clamp(float v, float a, float b) {
        return v < a ? a : (v > b ? b : v);
    }

    static int argb(int rgb, float a) {
        return ((int) (clamp(a, 0, 1) * 255) << 24) | (rgb & 0xFFFFFF);
    }

    static int mix(int a, int b, float t) {
        return Orbit3D.mix(a, b, t);
    }
}
