package com.jueves.asistente;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * Lo que comparten las vistas 3D que se giran con el dedo (sismos, cielo y
 * memoria): una cámara que orbita alrededor del centro, la proyección en
 * perspectiva, el giro lento cuando nadie toca y el toque para elegir.
 *
 * Mundo: x al este, y hacia arriba, z al norte.
 */
abstract class Orbit3D extends View {

    protected final float dp;
    protected final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bg = new Paint();
    private final ScaleGestureDetector scaler;
    private final float slop;

    protected float yaw = 0.6f, pitch = 0.55f, zoom = 3f, goalZoom = 3f;
    protected float minZoom = 1.2f, maxZoom = 8f, minPitch = 0.08f, maxPitch = 1.45f;
    protected float autoSpin = 0.06f;          // radianes por segundo cuando nadie toca
    protected float centerY = 0.45f;           // dónde queda el centro, en fracción del alto
    protected float sx, sy, sd;                // última proyección (pantalla y profundidad)
    protected long lastTouch;
    private long lastFrame;
    private float downX, downY, lastX, lastY;
    private boolean moved, scaling;
    private int bgTop, bgBottom;

    Orbit3D(Context c, AttributeSet a) {
        super(c, a);
        dp = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        text.setTypeface(Fonts.medium(c));
        text.setTextSize(12 * getResources().getDisplayMetrics().scaledDensity);
        scaler = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                goalZoom = zoom = clamp(zoom / d.getScaleFactor(), minZoom, maxZoom);
                return true;
            }
        });
        setBackgroundColors(0xFF071019, 0xFF03070A);
    }

    void setBackgroundColors(int top, int bottom) {
        bgTop = top;
        bgBottom = bottom;
        bg.setShader(null);
    }

    /** Proyecta un punto del mundo. Devuelve false si queda detrás de la cámara. */
    protected boolean project(float x, float y, float z) {
        float cy = (float) Math.cos(yaw), syw = (float) Math.sin(yaw);
        float xr = x * cy - z * syw, zr = x * syw + z * cy;
        float sp = (float) Math.sin(pitch), cp = (float) Math.cos(pitch);
        float py = y - zoom * sp, pz = zr + zoom * cp;
        float yy = py * cp + pz * sp, zz = -py * sp + pz * cp;
        if (zz < 0.05f) return false;
        float f = Math.min(getWidth(), getHeight() * 0.8f) * 1.15f;
        sx = getWidth() / 2f + xr * f / zz;
        sy = getHeight() * centerY - yy * f / zz;
        sd = zz;
        return true;
    }

    /** Qué tan cerca de la cámara queda un punto: 0 al fondo, 1 adelante (para el brillo). */
    protected float nearness(float depth) {
        return clamp((zoom + 1.2f - depth) / 2.4f, 0, 1);
    }

    protected abstract void draw3D(Canvas c, float t, float dt);

    /** Toque sin arrastrar, en coordenadas de pantalla. */
    protected void onTap(float x, float y) {
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 0 : Math.min(0.05f, (now - lastFrame) / 1000f);
        lastFrame = now;
        if (bg.getShader() == null && getHeight() > 0) {
            bg.setShader(new LinearGradient(0, 0, 0, getHeight(), bgTop, bgBottom, Shader.TileMode.CLAMP));
        }
        c.drawRect(0, 0, getWidth(), getHeight(), bg);
        if (now - lastTouch > 4000) yaw += autoSpin * dt;
        zoom += (goalZoom - zoom) * Math.min(1, dt * 6);
        draw3D(c, now / 1000f, dt);
        Frames.next(this, now - lastTouch < 1500 || Math.abs(goalZoom - zoom) > 0.002f);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        scaler.onTouchEvent(e);
        lastTouch = SystemClock.uptimeMillis();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = e.getX();
                downY = lastY = e.getY();
                moved = false;
                scaling = false;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                scaling = true;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (scaling || e.getPointerCount() > 1) return true;
                if (Math.abs(e.getX() - downX) > slop || Math.abs(e.getY() - downY) > slop) moved = true;
                if (moved) {
                    // El mundo (o la escena) sigue al dedo: arrastras a la derecha y gira a la derecha.
                    yaw += (e.getX() - lastX) * 0.008f;
                    pitch = clamp(pitch + (e.getY() - lastY) * 0.005f, minPitch, maxPitch);
                }
                lastX = e.getX();
                lastY = e.getY();
                return true;
            case MotionEvent.ACTION_UP:
                if (!moved && !scaling) {
                    performClick();
                    onTap(e.getX(), e.getY());
                }
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    static float clamp(float v, float a, float b) {
        return v < a ? a : (v > b ? b : v);
    }

    static int argb(int rgb, float a) {
        return ((int) (clamp(a, 0, 1) * 255) << 24) | (rgb & 0xFFFFFF);
    }

    static int mix(int a, int b, float t) {
        t = clamp(t, 0, 1);
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }
}
