package com.jueves.asistente;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import java.util.Random;

/**
 * La cara de un personaje: dos ojos que pestañean, miran para los lados, se ríen
 * cuando habla y miran para arriba cuando está pensando.
 *
 * Con fondo (en las tarjetas) dibuja un brillo suave del color del personaje;
 * sin fondo (en el chat) son solo los ojos. Cada personaje se mueve a su manera.
 */
public class EyesView extends View {

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bg = new Paint();
    private final RectF r = new RectF();
    private final Path path = new Path();
    private final Random random = new Random();
    private final float dp;

    private int shape = Characters.ROUND, color = 0xFF27DDEE;
    private boolean backdrop = true, dim;
    private long talkUntil, thinkUntil, nextBlink, nextLook, lastFrame;
    private float blink = 1f;       // 1 abierto, 0 cerrado
    private float lookX, lookY, goalX, goalY, talk, pulse;
    private float bgH = -1;
    private final RadialGradient[] glowShader = new RadialGradient[2];
    private final int[] glowRgb = {-1, -1};
    private final android.graphics.Matrix glowMatrix = new android.graphics.Matrix();

    /**
     * Cómo se mueve cada personaje. Por columna: espera mínima y extra entre miradas (ms),
     * rapidez de los ojos, alcance horizontal y vertical, pestañeo (espera mínima, extra y
     * duración en ms), probabilidad de pestañeo doble, rebote suave (alto y vueltas por
     * segundo), rapidez al hablar, apertura máxima, balanceo en grados y si salta de golpe.
     */
    private static final float[][] MOTION = {
            // look, +rnd, ease, rx,  ry,   blink, +rnd, dur, dbl,  bob,  hz,  talk, open, sway, snap
            {900, 2600, 7, 1.0f, 0.6f, 1800, 3200, 150, .25f, 0, 0, 18, 1, 0, 0},        // Jueves
            {350, 800, 13, 1.2f, 0.8f, 1400, 2000, 120, .35f, .05f, 2.4f, 24, 1, 0, 0},   // Chispa
            {2600, 3400, 3, .55f, .15f, 3000, 3000, 170, 0, 0, 0, 10, 1, 0, 0},          // Mayordomo
            {700, 1200, 9, 1.0f, 0.5f, 1700, 2500, 130, .3f, .12f, 1.8f, 20, 1, 0, 0},    // Coach
            {2400, 3000, 1.8f, .7f, .3f, 2600, 3000, 420, 0, .04f, .3f, 9, .72f, 0, 0},   // Calma
            {1800, 2200, 2.5f, 1.1f, .12f, 2400, 3000, 200, .1f, 0, 0, 12, 1, 0, 0},      // Narrador
            {600, 1300, 99, 1.0f, 0.5f, 2600, 4000, 90, 0, 0, 0, 16, 1, 0, 1},           // Robot
            {180, 450, 18, 1.1f, 0.7f, 1100, 1500, 100, .4f, .03f, 6, 28, 1, 0, 0},      // Ardilla
            {2600, 3000, 2, .6f, .3f, 2600, 2600, 380, 0, .05f, .45f, 8, 1, 4, 0},        // Gigante
            {800, 1600, 6, 1.0f, 0.6f, 2000, 3000, 160, .2f, .04f, .7f, 14, 1, 7, 0},     // Alien
    };

    private float[] motion() {
        return MOTION[Math.max(0, Math.min(MOTION.length - 1, shape))];
    }

    public EyesView(Context c) {
        this(c, null);
    }

    public EyesView(Context c, AttributeSet a) {
        super(c, a);
        dp = getResources().getDisplayMetrics().density;
        long now = SystemClock.uptimeMillis();
        nextBlink = now + 800 + random.nextInt(2500);
        nextLook = now + 600 + random.nextInt(1500);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        bgH = -1;
    }

    void setCharacter(Characters.Char ch) {
        shape = ch.eyes;
        color = ch.color;
        bgH = -1;
        invalidate();
    }

    /** Sin el brillo ni las líneas de fondo (para ponerlo chico en el chat). */
    void setBackdrop(boolean on) {
        backdrop = on;
        invalidate();
    }

    /** Apagado (tarjeta no elegida): un poco más tenue. */
    void setDim(boolean d) {
        dim = d;
        invalidate();
    }

    void talkFor(long ms) {
        talkUntil = SystemClock.uptimeMillis() + ms;
        thinkUntil = 0;
        invalidate();
    }

    void think(boolean on) {
        thinkUntil = on ? SystemClock.uptimeMillis() + 60_000 : 0;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 0 : Math.min(0.05f, (now - lastFrame) / 1000f);
        lastFrame = now;
        step(now, dt);
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        if (backdrop) {
            if (bgH != h) {
                bg.setShader(new RadialGradient(w / 2f, h * 0.55f, Math.max(w, h) * 0.75f,
                        mix(0xFF0B151D, color, 0.14f), 0xFF0B151D, Shader.TileMode.CLAMP));
                bgH = h;
            }
            r.set(0, 0, w, h);
            c.drawRoundRect(r, 14 * dp, 14 * dp, bg);
        }

        float[] m = motion();
        float u = Math.min(w / 5.6f, h / 2.6f);
        double tt = now / 1000.0;
        float bob = m[9] * u * (float) Math.sin(tt * m[10] * 2 * Math.PI);
        float cx = w / 2f + lookX * 0.32f * u, cy = h * 0.5f + lookY * 0.22f * u - bob;
        float gap = u * 0.95f;
        int col = dim ? (color & 0x00FFFFFF) | 0x99000000 : color;
        float bounce = 1f + 0.12f * talk * (float) Math.sin(tt * m[11]);
        float open = Math.max(0.08f, Math.min(m[12] + 0.28f * talk, blink)) * bounce;
        float sway = m[13] * (float) Math.sin(tt * 1.3);
        c.save();
        c.rotate(sway, w / 2f, h / 2f);

        for (int side = -1; side <= 1; side += 2) {
            float ex = cx + side * gap;
            if (backdrop || !dim) {
                float gr = u * 1.25f * (1 + 0.15f * pulse);
                // Un solo degradado por color, movido y escalado: nada de objetos nuevos en cada cuadro.
                int rgb = col & 0x00FFFFFF, k = side < 0 ? 0 : 1;   // uno por ojo
                if (glowShader[k] == null || glowRgb[k] != rgb) {
                    glowShader[k] = new RadialGradient(0, 0, 1f, 0xFF000000 | rgb, rgb, Shader.TileMode.CLAMP);
                    glowRgb[k] = rgb;
                }
                glowMatrix.setScale(gr, gr);
                glowMatrix.postTranslate(ex, cy);
                glowShader[k].setLocalMatrix(glowMatrix);
                glow.setShader(glowShader[k]);
                glow.setAlpha(Math.min(255, (int) (dim ? 0x30 : 0x55 + 0x30 * talk)));
                c.drawCircle(ex, cy, gr, glow);
            }
            fill.setColor(col);
            // el alien mueve cada ojo por su cuenta
            float ey = shape == Characters.ALIEN ? cy + side * 0.12f * u * (float) Math.sin(tt * 2.1) : cy;
            eye(c, side, ex, ey, u, open);
        }
        c.restore();
        // Los que no están elegidos se mueven igual, pero a menos cuadros (gasta menos batería).
        if (dim && talk < 0.01f) postInvalidateDelayed(45);
        else postInvalidateOnAnimation();
    }

    private void step(long now, float dt) {
        boolean thinking = now < thinkUntil;
        boolean talking = now < talkUntil;
        talk += ((talking ? 1 : 0) - talk) * Math.min(1, dt * 8);
        pulse = 0.5f + 0.5f * (float) Math.sin(now / 1000f * (talking ? 7 : 1.6f));
        // pestañeo
        float[] m = motion();
        if (now >= nextBlink) {
            float k = (now - nextBlink) / m[7];
            if (k >= 1) {
                blink = 1;
                nextBlink = now + (random.nextFloat() < m[8] ? 220 : (long) m[5] + random.nextInt((int) m[6]));  // a veces doble
            } else {
                blink = Math.abs(1 - 2 * k);
            }
        }
        // mirada
        if (thinking) {
            goalX = 0.6f * (float) Math.sin(now / 900f);
            goalY = -0.9f;
        } else if (now >= nextLook) {
            boolean center = random.nextInt(3) == 0 || talking;
            goalX = center ? 0 : (random.nextFloat() * 2 - 1) * m[3];
            goalY = center ? 0 : (random.nextFloat() * 2 - 1) * m[4];
            if (m[14] > 0) {   // el robot mira en pasos: izquierda, centro o derecha
                goalX = Math.round(goalX) * 0.9f;
                goalY = Math.round(goalY * 2) / 2f;
            }
            nextLook = now + (long) m[0] + random.nextInt((int) m[1]);
        }
        float ease = Math.min(1, dt * m[2]);
        lookX += (goalX - lookX) * ease;
        lookY += (goalY - lookY) * ease;
    }

    private void eye(Canvas c, int side, float x, float y, float u, float open) {
        switch (shape) {
            case Characters.OVAL:
                oval(c, x, y, 0.85f * u, 1.15f * u * open);
                break;
            case Characters.BAR:
                rrect(c, x, y, 1.3f * u, 0.42f * u * open, 0.2f * u);
                break;
            case Characters.HAPPY: {
                float hw = 0.6f * u, hh = 0.55f * u * Math.max(0.3f, open);
                fill.setStyle(Paint.Style.STROKE);
                fill.setStrokeWidth(0.3f * u);
                fill.setStrokeCap(Paint.Cap.ROUND);
                r.set(x - hw, y - hh * 0.4f, x + hw, y + hh * 1.6f);
                c.drawArc(r, 200, 140, false, fill);
                fill.setStyle(Paint.Style.FILL);
                break;
            }
            case Characters.SLEEPY:
                rrect(c, x, y + 0.18f * u, 1.1f * u, 0.46f * u * open, 0.23f * u);
                break;
            case Characters.WIDE:
                oval(c, x, y, 1.3f * u, 0.7f * u * open);
                break;
            case Characters.PIXEL: {
                float s = 0.27f * u, g = 0.05f * u;
                for (int i = -1; i <= 1; i++) {
                    for (int j = -1; j <= 1; j++) {
                        if (open < 0.5f && j != 0) continue;
                        float px = x + i * (s + g), py = y + j * (s + g) * Math.max(0.3f, open);
                        c.drawRect(px - s / 2, py - s / 2, px + s / 2, py + s / 2, fill);
                    }
                }
                break;
            }
            case Characters.DOT:
                oval(c, x, y, 0.8f * u, 0.8f * u * open);
                break;
            case Characters.BIG: {
                float rr = 0.62f * u;
                c.save();
                c.clipRect(x - rr, y - rr * 0.35f, x + rr, y + rr);
                oval(c, x, y, 2 * rr, 2 * rr * open);
                c.restore();
                break;
            }
            case Characters.ALIEN:
                c.save();
                c.rotate(side * -22, x, y);
                oval(c, x, y, 1.25f * u, 0.62f * u * open);
                c.restore();
                break;
            default:
                rrect(c, x, y, 1.0f * u, 1.15f * u * open, 0.36f * u);
        }
    }

    private void oval(Canvas c, float x, float y, float w, float h) {
        r.set(x - w / 2, y - h / 2, x + w / 2, y + h / 2);
        c.drawOval(r, fill);
    }

    private void rrect(Canvas c, float x, float y, float w, float h, float rad) {
        r.set(x - w / 2, y - h / 2, x + w / 2, y + h / 2);
        float k = Math.min(rad, h / 2);
        c.drawRoundRect(r, k, k, fill);
    }

    private static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int br = (b >> 16) & 255, bgc = (b >> 8) & 255, bb = b & 255;
        return 0xFF000000 | ((int) (ar + (br - ar) * t) << 16) | ((int) (ag + (bgc - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }
}
