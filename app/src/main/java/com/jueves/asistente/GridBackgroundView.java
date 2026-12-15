package com.jueves.asistente;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * El fondo de Jueves: negro azulado con una cuadrícula celeste muy fina, que
 * se ve más donde hay luz y se pierde hacia los bordes. Arriba al centro hay un
 * brillo suave que respira despacio, y cada tanto una franja de luz baja por la
 * pantalla, como un escáner. Todo muy tenue: es un fondo, no tiene que distraer.
 *
 * La cuadrícula se dibuja una sola vez en un bitmap; en cada cuadro solo se
 * pintan el brillo y la franja, así gasta poco.
 */
public class GridBackgroundView extends View {

    private static final int CYAN = 0x27DDEE;

    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint band = new Paint();
    private final Paint vignette = new Paint();
    private final float dp;
    private Bitmap grid;
    private LinearGradient bandShader;
    private final android.graphics.Matrix bandMatrix = new android.graphics.Matrix();
    private boolean running;
    /** Dónde va el brillo, de 0 a 1 en alto. En Voz queda detrás del núcleo. */
    private float glowY = 0.34f;

    public GridBackgroundView(Context context) {
        this(context, null);
    }

    public GridBackgroundView(Context context, AttributeSet attrs) {
        super(context, attrs);
        dp = getResources().getDisplayMetrics().density;
    }

    /** Mueve el brillo de fondo (por ejemplo, detrás del núcleo en la pantalla de voz). */
    public void setGlowY(float y) {
        if (Math.abs(y - glowY) < 0.001f) return;
        glowY = y;
        if (getWidth() > 0) makeShaders(getWidth(), getHeight());
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (w <= 0 || h <= 0) return;
        grid = makeGrid(w, h, dp);
        makeShaders(w, h);
    }

    private void makeShaders(int w, int h) {
        float r = Math.max(w, h) * 0.55f;
        glow.setShader(new RadialGradient(w / 2f, h * glowY, r,
                new int[]{alpha(CYAN, 0x2E), alpha(CYAN, 0x12), 0}, new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP));
        vignette.setShader(new RadialGradient(w / 2f, h * 0.45f, (float) Math.hypot(w, h) * 0.62f,
                new int[]{0, 0, 0xB0000000}, new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
    }

    /**
     * La cuadrícula: celdas de 22dp centradas, líneas de un píxel. Más visibles al
     * centro y arriba, casi invisibles en las esquinas. Cada cuatro celdas, una línea
     * un poco más marcada, como en un plano.
     */
    static Bitmap makeGrid(int w, int h, float dp) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(0xFF03080D);
        float cell = 22 * dp;
        Paint line = new Paint();
        line.setStrokeWidth(Math.max(1f, dp * 0.5f));
        float r = (float) Math.hypot(w, h) * 0.6f;
        Paint thin = new Paint(line), bold = new Paint(line);
        thin.setShader(new RadialGradient(w / 2f, h * 0.3f, r,
                new int[]{alpha(CYAN, 0x24), alpha(CYAN, 0x12), alpha(CYAN, 0x06)}, new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
        bold.setShader(new RadialGradient(w / 2f, h * 0.3f, r,
                new int[]{alpha(CYAN, 0x3A), alpha(CYAN, 0x1C), alpha(CYAN, 0x0A)}, new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
        float x0 = (w / 2f) % cell;
        int i = (int) Math.floor(-(w / 2f) / cell);
        for (float x = x0; x <= w; x += cell, i++) c.drawLine(x, 0, x, h, (i % 4 == 0) ? bold : thin);
        int j = 0;
        for (float y = cell * 0.5f; y <= h; y += cell, j++) c.drawLine(0, y, w, y, (j % 4 == 0) ? bold : thin);
        // Puntitos donde se cruzan las líneas marcadas.
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setShader(bold.getShader());
        i = (int) Math.floor(-(w / 2f) / cell);
        for (float x = x0; x <= w; x += cell, i++) {
            if (i % 4 != 0) continue;
            j = 0;
            for (float y = cell * 0.5f; y <= h; y += cell, j++) if (j % 4 == 0) c.drawCircle(x, y, 1.3f * dp, dot);
        }
        return b;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        postInvalidateOnAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        running = visibility == VISIBLE;
        if (running) postInvalidateOnAnimation();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (grid == null || grid.getWidth() != w || grid.getHeight() != h) {
            grid = makeGrid(w, h, dp);
            makeShaders(w, h);
        }
        float t = SystemClock.uptimeMillis() / 1000f;
        c.drawBitmap(grid, 0, 0, bmp);

        // El brillo respira despacio.
        glow.setAlpha((int) (205 + 50 * Math.sin(t * 0.5)));
        c.drawRect(0, 0, w, h, glow);

        // Una franja de luz que baja cada 9 segundos.
        float p = (t % 9f) / 9f;
        float y = -h * 0.15f + p * h * 1.3f;
        float bh = 90 * dp;
        if (bandShader == null) {
            bandShader = new LinearGradient(0, 0, 0, bh, new int[]{0, alpha(CYAN, 0x0E), 0},
                    new float[]{0f, 0.85f, 1f}, Shader.TileMode.CLAMP);
            band.setShader(bandShader);
        }
        bandMatrix.setTranslate(0, y - bh);
        bandShader.setLocalMatrix(bandMatrix);
        c.drawRect(0, y - bh, w, y, band);

        c.drawRect(0, 0, w, h, vignette);
        // A 30 cuadros basta: es un fondo.
        if (running) postInvalidateDelayed(33);
    }

    private static int alpha(int rgb, int a) {
        return (a << 24) | (rgb & 0xFFFFFF);
    }
}
