package com.jueves.asistente;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;

import java.util.Arrays;
import java.util.Random;

/**
 * Las próximas 24 horas de tu barrio en 3D: al centro unas cuadras, y
 * alrededor un anillo con una columna por hora. Según lo que elijas, la
 * altura es la probabilidad de lluvia, la temperatura, la calidad del aire o
 * el índice UV. Sobre el barrio se ve cómo va a estar la hora elegida: si
 * llueve caen gotas, si está nublado pasan nubes, si el aire está malo se
 * pone neblinoso, y si el UV está alto el sol brilla más.
 */
public class WeatherView extends Orbit3D {

    interface Listener {
        void onHour(int hour);
    }

    static final int RAIN = 0, TEMP = 1, AIR = 2, UV = 3;
    private static final int ICE = 0x27DDEE, SUN = 0xFFC76A;

    private Forecast data;
    private int start, hour, mode = RAIN;
    private Listener listener;
    private final float[][] blocks = new float[21][];   // x, z, ancho, fondo, alto (5x5 sin las 4 esquinas)
    private final float[][] drops = new float[160][];
    private final float[][] dust = new float[70][];
    private final float[] colX = new float[24], colY = new float[24];
    private final Path poly = new Path();
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Integer[] order = new Integer[21];

    public WeatherView(Context c) {
        this(c, null);
    }

    public WeatherView(Context c, AttributeSet a) {
        super(c, a);
        pitch = 0.62f;
        zoom = goalZoom = 3.4f;
        minZoom = 2.2f;
        maxZoom = 6f;
        minPitch = 0.2f;
        maxPitch = 1.35f;
        centerY = 0.52f;
        autoSpin = 0.025f;
        Random r = new Random(7);
        int k = 0;
        for (int gx = -2; gx <= 2 && k < blocks.length; gx++) {
            for (int gz = -2; gz <= 2 && k < blocks.length; gz++) {
                if (Math.abs(gx) == 2 && Math.abs(gz) == 2) continue;
                float x = gx * 0.2f, z = gz * 0.2f;
                blocks[k++] = new float[]{x + (r.nextFloat() - 0.5f) * 0.03f, z + (r.nextFloat() - 0.5f) * 0.03f,
                        0.06f + r.nextFloat() * 0.05f, 0.06f + r.nextFloat() * 0.05f, 0.04f + r.nextFloat() * r.nextFloat() * 0.22f};
            }
        }
        for (int i = 0; i < drops.length; i++) {
            double an = r.nextDouble() * 2 * Math.PI, d = Math.sqrt(r.nextDouble()) * 0.6;
            drops[i] = new float[]{(float) (Math.sin(an) * d), (float) (Math.cos(an) * d), r.nextFloat()};
        }
        for (int i = 0; i < dust.length; i++) {
            double an = r.nextDouble() * 2 * Math.PI, d = Math.sqrt(r.nextDouble()) * 0.7;
            dust[i] = new float[]{(float) (Math.sin(an) * d), (float) (Math.cos(an) * d), r.nextFloat() * 0.5f, r.nextFloat()};
        }
        setBackgroundColors(0xFF071219, 0xFF020508);
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setForecast(Forecast f, int startIndex) {
        data = f;
        start = startIndex;
        hour = 0;
    }

    void setMode(int m) {
        mode = m;
    }

    void setHour(int h) {
        hour = Math.max(0, Math.min(23, h));
    }

    int getHour() {
        return hour;
    }

    private int idx(int h) {
        if (data == null) return -1;
        int i = start + h;
        return i < data.time.length ? i : -1;
    }

    private double value(int h, int m) {
        int i = idx(h);
        if (i < 0) return Double.NaN;
        switch (m) {
            case TEMP:
                return data.temp[i];
            case AIR:
                return data.aqi[i];
            case UV:
                return data.uv[i];
            default:
                return data.pop[i];
        }
    }

    /** De 0 a 1 para la altura de la columna. */
    private float level(double v) {
        if (Double.isNaN(v)) return 0;
        switch (mode) {
            case TEMP:
                return clamp((float) (v + 2) / 38f, 0.03f, 1);
            case AIR:
                return clamp((float) v / 200f, 0.03f, 1);
            case UV:
                return clamp((float) v / 12f, 0.03f, 1);
            default:
                return clamp((float) v / 100f, 0.03f, 1);
        }
    }

    private int color(double v) {
        if (Double.isNaN(v)) return 0x56626B;
        switch (mode) {
            case TEMP:
                return v < 10 ? 0x7AB8FF : v < 18 ? 0x27DDEE : v < 26 ? 0xFFD27A : v < 31 ? 0xFFA14A : 0xFF6B5B;
            case AIR:
                return v <= 50 ? 0x4CFFB0 : v <= 100 ? 0xFFE27A : v <= 150 ? 0xFFA14A : v <= 200 ? 0xFF6B6B : 0xC86BFF;
            case UV:
                return v < 3 ? 0x4CFFB0 : v < 6 ? 0xFFE27A : v < 8 ? 0xFFA14A : v < 11 ? 0xFF6B6B : 0xC86BFF;
            default:
                return v < 20 ? 0x3E6E85 : v < 45 ? 0x5CB8E1 : v < 70 ? 0x27DDEE : 0x9FF2FF;
        }
    }

    static String unit(int mode, double v) {
        if (Double.isNaN(v)) return "sin dato";
        switch (mode) {
            case TEMP:
                return Math.round(v) + "°";
            case AIR:
                return String.valueOf(Math.round(v));
            case UV:
                return "UV " + Math.round(v);
            default:
                return Math.round(v) + "%";
        }
    }

    @Override
    protected void draw3D(Canvas c, float t, float dt) {
        int sel = idx(hour);

        // ---- base del barrio
        poly.reset();
        boolean first = true;
        for (int i = 0; i <= 48; i++) {
            double a = i * 2 * Math.PI / 48;
            if (!project((float) Math.sin(a) * 0.62f, 0, (float) Math.cos(a) * 0.62f)) continue;
            if (first) poly.moveTo(sx, sy);
            else poly.lineTo(sx, sy);
            first = false;
        }
        poly.close();
        fill.setShader(null);
        fill.setColor(0xF00C1E26);
        c.drawPath(poly, fill);
        stroke.setStrokeWidth(dp);
        stroke.setColor(argb(ICE, 0.35f));
        c.drawPath(poly, stroke);

        // ---- cuadras, de atrás hacia adelante
        float[] depth = new float[blocks.length];
        for (int i = 0; i < blocks.length; i++) {
            order[i] = i;
            depth[i] = project(blocks[i][0], 0, blocks[i][1]) ? sd : 0;
        }
        Arrays.sort(order, (a, b) -> Float.compare(depth[b], depth[a]));
        boolean wet = sel >= 0 && Forecast.rainy(data.pop[sel], data.rain[sel]);
        for (Integer i : order) drawBlock(c, blocks[i], wet);

        // ---- anillo de horas
        stroke.setStrokeWidth(0.8f * dp);
        stroke.setColor(argb(ICE, 0.15f));
        first = true;
        poly.reset();
        for (int i = 0; i <= 64; i++) {
            double a = i * 2 * Math.PI / 64;
            if (!project((float) Math.sin(a), 0, (float) Math.cos(a))) continue;
            if (first) poly.moveTo(sx, sy);
            else poly.lineTo(sx, sy);
            first = false;
        }
        c.drawPath(poly, stroke);
        text.setTextAlign(Paint.Align.CENTER);
        for (int h = 0; h < 24; h++) {
            double a = -Math.PI + h * 2 * Math.PI / 24;   // la hora actual queda al frente
            float x = (float) Math.sin(a), z = (float) Math.cos(a);
            double v = value(h, mode);
            float lv = level(v), height = 0.05f + lv * 0.75f;
            boolean on = h == hour;
            if (!project(x, 0, z)) continue;
            float bx = sx, by = sy;
            colX[h] = bx;
            colY[h] = by;
            if (!project(x, height, z)) continue;
            int col = color(v);
            stroke.setStrokeWidth((on ? 7 : 4.5f) * dp);
            stroke.setColor(argb(col, on ? 1f : 0.55f));
            c.drawLine(bx, by, sx, sy, stroke);
            fill.setColor(argb(col, on ? 1f : 0.8f));
            c.drawCircle(sx, sy, (on ? 3.5f : 2.2f) * dp, fill);
            if (on) {
                text.setTextSize(13 * dp);
                text.setColor(0xFFFFFFFF);
                c.drawText(unit(mode, v), sx, sy - 9 * dp, text);
            }
            if (on || h % 3 == 0) {
                int i = idx(h);
                if (i >= 0) {
                    text.setTextSize((on ? 12 : 9.5f) * dp);
                    text.setColor(on ? 0xFFFFE0A8 : argb(0xE6F4F7, 0.5f));
                    c.drawText(h == 0 ? "ahora" : Forecast.hourOf(data.time[i]) + "h", bx, by + 14 * dp, text);
                }
            }
        }

        if (sel < 0) return;

        // ---- sol y UV
        double uv = data.uv[sel];
        if (!Double.isNaN(uv) && uv > 0.3) {
            if (project(-0.5f, 1.25f, 0.6f)) {
                float s = clamp((float) uv / 11f, 0.15f, 1);
                glow.setShader(new RadialGradient(sx, sy, (30 + 60 * s) * dp, argb(mode == UV ? color(uv) : SUN, 0.45f * s + 0.1f),
                        0, Shader.TileMode.CLAMP));
                c.drawCircle(sx, sy, (30 + 60 * s) * dp, glow);
                fill.setColor(0xFFFFE7B0);
                c.drawCircle(sx, sy, 6 * dp, fill);
            }
        }

        // ---- nubes
        double cloud = data.cloud[sel];
        if (!Double.isNaN(cloud) && cloud > 10) {
            int n = (int) (cloud / 14);
            for (int i = 0; i < n; i++) {
                float a = (float) (i * 2.4 + t * 0.05);
                float x = (float) Math.sin(a) * 0.38f, z = (float) Math.cos(a) * 0.38f;
                if (!project(x, 0.95f + (i % 3) * 0.05f, z)) continue;
                float r = (26 + (i % 4) * 8) * dp / sd * 3;
                int tint = wet ? 0x6E7E8A : 0xD7E6EE;
                glow.setShader(new RadialGradient(sx, sy, r, argb(tint, 0.35f), 0, Shader.TileMode.CLAMP));
                c.drawCircle(sx, sy, r, glow);
            }
        }

        // ---- lluvia
        if (wet) {
            double mm = Double.isNaN(data.rain[sel]) ? 0.5 : data.rain[sel];
            int n = (int) Math.min(drops.length, 30 + mm * 60);
            stroke.setStrokeWidth(1.1f * dp);
            stroke.setColor(argb(0x9FDBFF, 0.7f));
            for (int i = 0; i < n; i++) {
                float y = 0.95f - ((drops[i][2] + t * 0.9f) % 1f) * 0.95f;
                if (!project(drops[i][0], y, drops[i][1])) continue;
                float x0 = sx, y0 = sy;
                if (!project(drops[i][0] + 0.01f, y + 0.07f, drops[i][1])) continue;
                c.drawLine(x0, y0, sx, sy, stroke);
            }
        }

        // ---- aire: neblina y partículas
        double aqi = data.aqi[sel];
        if (!Double.isNaN(aqi) && aqi > 50) {
            float haze = clamp((float) (aqi - 50) / 150f, 0, 1);
            if (project(0, 0.25f, 0)) {
                glow.setShader(new RadialGradient(sx, sy, getWidth() * 0.45f, argb(0xC9A77A, 0.28f * haze), 0, Shader.TileMode.CLAMP));
                c.drawCircle(sx, sy, getWidth() * 0.45f, glow);
            }
            int n = (int) (dust.length * haze);
            fill.setColor(argb(0xE8D2B0, 0.5f));
            for (int i = 0; i < n; i++) {
                float y = dust[i][2] + 0.05f * (float) Math.sin(t * 0.7 + dust[i][3] * 6);
                if (project(dust[i][0], y, dust[i][1])) c.drawCircle(sx, sy, 1.3f * dp, fill);
            }
        }
    }

    private void drawBlock(Canvas c, float[] b, boolean wet) {
        float x = b[0], z = b[1], w = b[2] / 2, d = b[3] / 2, h = b[4];
        float[][] top = {{x - w, h, z - d}, {x + w, h, z - d}, {x + w, h, z + d}, {x - w, h, z + d}};
        float[][] bot = {{x - w, 0, z - d}, {x + w, 0, z - d}, {x + w, 0, z + d}, {x - w, 0, z + d}};
        // caras laterales: se dibujan todas, las de atrás quedan tapadas por las de adelante
        float[] fd = new float[4];
        Integer[] fo = {0, 1, 2, 3};
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            fd[i] = project((bot[i][0] + bot[j][0]) / 2, h / 2, (bot[i][2] + bot[j][2]) / 2) ? sd : 0;
        }
        Arrays.sort(fo, (a, bb) -> Float.compare(fd[bb], fd[a]));
        for (int i : fo) {
            int j = (i + 1) % 4;
            poly.reset();
            if (!project(bot[i][0], 0, bot[i][2])) return;
            poly.moveTo(sx, sy);
            project(bot[j][0], 0, bot[j][2]);
            poly.lineTo(sx, sy);
            project(top[j][0], h, top[j][2]);
            poly.lineTo(sx, sy);
            project(top[i][0], h, top[i][2]);
            poly.lineTo(sx, sy);
            poly.close();
            fill.setColor(i % 2 == 0 ? 0xFF102A35 : 0xFF0D222C);
            c.drawPath(poly, fill);
        }
        poly.reset();
        for (int i = 0; i < 4; i++) {
            project(top[i][0], h, top[i][2]);
            if (i == 0) poly.moveTo(sx, sy);
            else poly.lineTo(sx, sy);
        }
        poly.close();
        fill.setColor(wet ? 0xFF1E4A5C : 0xFF183B48);
        c.drawPath(poly, fill);
        stroke.setStrokeWidth(0.7f * dp);
        stroke.setColor(argb(ICE, 0.35f));
        c.drawPath(poly, stroke);
    }

    @Override
    protected void onTap(float x, float y) {
        int best = -1;
        float bestD = 34 * dp;
        for (int h = 0; h < 24; h++) {
            float d = (float) Math.hypot(colX[h] - x, colY[h] - y);
            if (d < bestD) {
                bestD = d;
                best = h;
            }
        }
        if (best >= 0) {
            hour = best;
            if (listener != null) listener.onHour(best);
        }
    }
}
