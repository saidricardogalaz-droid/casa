package com.jueves.asistente;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;

/**
 * Los tres puntos de «escribiendo»: suben y bajan uno tras otro, en cian, con un brillo suave.
 * Se dibuja solo mientras se ve (se vuelve a pedir el dibujo en cada cuadro).
 */
final class TypingDots extends Drawable {

    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float r, gap, jump;
    private final int w, h;
    private final long start = SystemClock.uptimeMillis();

    TypingDots(float density) {
        r = 3.6f * density;
        gap = 11f * density;
        jump = 5f * density;
        w = Math.round(2 * r + 2 * gap + 4 * density);
        h = Math.round(2 * r + 2 * jump + 6 * density);
        dot.setColor(0xFF27DDEE);
        glow.setColor(0x5527DDEE);
        setBounds(0, 0, w, h);
    }

    @Override
    public void draw(Canvas c) {
        float t = (SystemClock.uptimeMillis() - start) / 1000f;
        float cx0 = getBounds().left + r + 2;
        float cy = getBounds().centerY() + jump * 0.4f;
        for (int i = 0; i < 3; i++) {
            // Cada punto salta 0,18 s después del anterior; el ciclo dura 1,2 s.
            float p = (t - i * 0.18f) % 1.2f;
            if (p < 0) p += 1.2f;
            float up = p < 0.6f ? (float) Math.sin(Math.PI * p / 0.6f) : 0f;
            float x = cx0 + i * gap;
            float y = cy - up * jump;
            dot.setAlpha(Math.round(110 + 145 * up));
            glow.setAlpha(Math.round(40 + 70 * up));
            c.drawCircle(x, y, r * (1.8f + 0.4f * up), glow);
            c.drawCircle(x, y, r * (0.9f + 0.15f * up), dot);
        }
        invalidateSelf();
    }

    @Override
    public int getIntrinsicWidth() {
        return w;
    }

    @Override
    public int getIntrinsicHeight() {
        return h;
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
