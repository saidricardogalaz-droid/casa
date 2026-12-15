package com.jueves.asistente;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Los sismos cerca de ti, en un corte de la tierra en 3D: arriba la
 * superficie con anillos de distancia, y abajo cada sismo como una esfera a
 * su profundidad real, unida con una línea al punto de la superficie donde
 * se originó. Más grande es más fuerte; rojo es de la última hora, ámbar de
 * hoy y celeste más viejo. En Chile se ve clarito cómo los sismos van más
 * hondo hacia la cordillera.
 */
public class QuakeView extends Orbit3D {

    interface Listener {
        void onSelect(Quakes.Quake q);
    }

    private static final int ICE = 0x27DDEE, AMBER = 0xFFB547, RED = 0xFF6B6B, EARTH_TOP = 0x23323A,
            EARTH_LOW = 0x0D1519;

    private final Path path = new Path();
    private final RectF box = new RectF();
    private final Paint dash = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ball = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<Quakes.Quake> quakes = new ArrayList<>();
    private Quakes.Quake selected;
    private Listener listener;
    private float radiusKm = 400;
    private final List<float[]> drawn = new ArrayList<>();   // {x, y, índice}

    public QuakeView(Context c) {
        this(c, null);
    }

    public QuakeView(Context c, AttributeSet a) {
        super(c, a);
        dash.setStyle(Paint.Style.STROKE);
        dash.setPathEffect(new DashPathEffect(new float[]{3 * dp, 4 * dp}, 0));
        pitch = 0.42f;
        zoom = goalZoom = 3.3f;
        minZoom = 1.6f;
        maxZoom = 7f;
        maxPitch = 1.35f;
        centerY = 0.40f;
        autoSpin = 0.05f;
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setQuakes(List<Quakes.Quake> list) {
        quakes = new ArrayList<>(list);
        float far = 150;
        for (Quakes.Quake q : quakes) far = Math.max(far, q.distKm);
        float[] steps = {200, 300, 400, 600, 900};
        radiusKm = steps[steps.length - 1];
        for (float s : steps) if (far <= s * 0.95f) {
            radiusKm = s;
            break;
        }
        if (selected != null && !quakes.contains(selected)) selected = null;
    }

    void select(Quakes.Quake q) {
        selected = q;
    }

    private float depthScale() {
        return 1.4f / radiusKm;
    }

    @Override
    protected void draw3D(Canvas c, float t, float dt) {
        float ds = depthScale();
        float floor = -Math.max(0.3f, 300 * ds);
        int n = 64;

        // ---- el bloque de tierra: solo las paredes que dan hacia ti
        project(0, 0, 0);
        float centerDepth = sd;
        for (int i = 0; i < n; i++) {
            double a0 = i * 2 * Math.PI / n, a1 = (i + 1) * 2 * Math.PI / n;
            float x0 = (float) Math.sin(a0), z0 = (float) Math.cos(a0), x1 = (float) Math.sin(a1), z1 = (float) Math.cos(a1);
            if (!project((x0 + x1) / 2, 0, (z0 + z1) / 2) || sd > centerDepth) continue;
            float near = nearness(sd);
            path.reset();
            if (!project(x0, 0, z0)) continue;
            path.moveTo(sx, sy);
            project(x1, 0, z1);
            path.lineTo(sx, sy);
            project(x1, floor, z1);
            path.lineTo(sx, sy);
            project(x0, floor, z0);
            path.lineTo(sx, sy);
            path.close();
            float light = 0.55f + 0.45f * (float) Math.max(0, Math.cos((a0 + a1) / 2 - (Math.PI * 1.25 - yaw)));
            fill.setColor(argb(mix(EARTH_LOW, EARTH_TOP, light * 0.8f), 0.92f));
            fill.setShader(null);
            c.drawPath(path, fill);
            // capas de profundidad cada 100 km
            stroke.setStrokeWidth(dp * 0.8f);
            for (int k = 1; k * 100 * ds <= -floor + 1e-4; k++) {
                float y = -k * 100 * ds;
                project(x0, y, z0);
                float ax = sx, ay = sy;
                project(x1, y, z1);
                stroke.setColor(argb(ICE, 0.10f + 0.08f * near));
                c.drawLine(ax, ay, sx, sy, stroke);
            }
        }
        // etiquetas de profundidad en el borde más cercano a la derecha
        text.setTextSize(10 * dp);
        text.setTextAlign(Paint.Align.LEFT);
        float best = -1;
        double bestA = 0;
        for (int i = 0; i < 360; i += 6) {
            double a = Math.toRadians(i);
            if (!project((float) Math.sin(a), 0, (float) Math.cos(a))) continue;
            if (sd < centerDepth && sx > best) {
                best = sx;
                bestA = a;
            }
        }
        if (best > 0) {
            for (int k = 1; k * 100 * ds <= -floor + 1e-4; k++) {
                project((float) Math.sin(bestA), -k * 100 * ds, (float) Math.cos(bestA));
                text.setColor(argb(0x8FB3C2, 0.8f));
                c.drawText(k * 100 + " km", sx + 6 * dp, sy + 4 * dp, text);
            }
        }

        // ---- la superficie
        path.reset();
        boolean first = true;
        for (int i = 0; i <= n; i++) {
            double a = i * 2 * Math.PI / n;
            if (!project((float) Math.sin(a), 0, (float) Math.cos(a))) continue;
            if (first) path.moveTo(sx, sy);
            else path.lineTo(sx, sy);
            first = false;
        }
        path.close();
        fill.setColor(argb(0x0E2230, 0.72f));
        c.drawPath(path, fill);
        stroke.setColor(argb(ICE, 0.55f));
        stroke.setStrokeWidth(1.4f * dp);
        c.drawPath(path, stroke);

        // anillos de distancia
        float stepKm = radiusKm <= 300 ? 100 : radiusKm <= 600 ? 200 : 300;
        text.setTextAlign(Paint.Align.CENTER);
        for (float r = stepKm; r < radiusKm - 1; r += stepKm) {
            float k = r / radiusKm;
            ring(c, k, argb(ICE, 0.16f));
            if (project(0, 0, -k)) {     // etiqueta hacia el sur
                text.setColor(argb(0x8FB3C2, 0.75f));
                c.drawText(String.format(Locale.ROOT, "%d km", (int) r), sx, sy - 3 * dp, text);
            }
        }
        // ejes y puntos cardinales
        stroke.setStrokeWidth(dp * 0.8f);
        stroke.setColor(argb(ICE, 0.12f));
        line3(c, -1, 0, 0, 1, 0, 0);
        line3(c, 0, 0, -1, 0, 0, 1);
        String[] card = {"N", "E", "S", "O"};
        text.setTextSize(12 * dp);
        for (int i = 0; i < 4; i++) {
            double a = i * Math.PI / 2;
            if (!project(1.1f * (float) Math.sin(a), 0, 1.1f * (float) Math.cos(a))) continue;
            text.setColor(i == 0 ? 0xFFFF5A66 : argb(0xE6F4F7, 0.75f));
            c.drawText(card[i], sx, sy + 4 * dp, text);
        }

        // ---- los sismos, del fondo hacia adelante
        long now = System.currentTimeMillis();
        List<Object[]> order = new ArrayList<>();
        for (int i = 0; i < quakes.size(); i++) {
            Quakes.Quake q = quakes.get(i);
            if (!project(q.x / radiusKm, -q.depthKm * ds, q.z / radiusKm)) continue;
            order.add(new Object[]{sd, i});
        }
        Collections.sort(order, (a, b) -> Float.compare((Float) b[0], (Float) a[0]));
        drawn.clear();
        for (Object[] o : order) {
            int i = (Integer) o[1];
            Quakes.Quake q = quakes.get(i);
            float x = q.x / radiusKm, z = q.z / radiusKm, y = -q.depthKm * ds;
            long age = now - q.time;
            int col = age < 3600_000L ? RED : age < 86400_000L ? AMBER : ICE;
            boolean sel = q == selected;
            // línea a la superficie y marca arriba
            if (!project(x, 0, z)) continue;
            float ex = sx, ey = sy;
            project(x, y, z);
            float near = nearness(sd);
            dash.setColor(argb(col, sel ? 0.9f : 0.35f + 0.25f * near));
            dash.setStrokeWidth((sel ? 1.6f : 1f) * dp);
            c.drawLine(ex, ey, sx, sy, dash);
            fill.setShader(null);
            fill.setColor(argb(col, 0.55f));
            c.drawCircle(ex, ey, 2.2f * dp, fill);
            if (age < 3600_000L) {          // el más nuevo late en la superficie
                float ph = (t * 0.7f + i * 0.13f) % 1f;
                ring(c, 0.02f + ph * 0.14f, x, z, argb(col, 0.6f * (1 - ph)));
                project(x, y, z);
            }
            float r = (3f + Math.max(0, q.mag - 2.5f) * 3.2f) * dp * (zoom / Math.max(0.5f, sd)) * 0.9f;
            r = clamp(r, 3 * dp, 34 * dp);
            ball.setShader(new RadialGradient(sx - r * 0.35f, sy - r * 0.35f, r * 1.4f,
                    new int[]{argb(0xFFFFFF, 0.95f), argb(col, 0.95f), argb(mix(col, 0x000000, 0.55f), 0.9f)},
                    new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(sx, sy, r, ball);
            fill.setColor(argb(col, 0.12f + 0.1f * near));
            c.drawCircle(sx, sy, r * 1.9f, fill);
            if (sel) {
                stroke.setColor(0xFFFFFFFF);
                stroke.setStrokeWidth(1.6f * dp);
                c.drawCircle(sx, sy, r + 4 * dp, stroke);
                label(c, Quakes.mag(q.mag), sx, sy - r - 10 * dp);
            }
            drawn.add(new float[]{sx, sy, i, r});
        }

        // ---- tú
        if (project(0, 0, 0)) {
            float ph = (t % 1.8f) / 1.8f;
            ring(c, 0.015f + ph * 0.06f, 0, 0, argb(AMBER, 0.7f * (1 - ph)));
            project(0, 0, 0);
            fill.setColor(0xFF000000 | AMBER);
            c.drawCircle(sx, sy, 5 * dp, fill);
            stroke.setColor(0xFFFFFFFF);
            stroke.setStrokeWidth(1.5f * dp);
            c.drawCircle(sx, sy, 5 * dp, stroke);
            text.setTextSize(11 * dp);
            text.setColor(0xFFFFD08A);
            c.drawText("Tú", sx, sy - 10 * dp, text);
        }
    }

    private void ring(Canvas c, float r, int color) {
        ring(c, r, 0, 0, color);
    }

    private void ring(Canvas c, float r, float cx, float cz, int color) {
        path.reset();
        boolean first = true;
        for (int i = 0; i <= 48; i++) {
            double a = i * 2 * Math.PI / 48;
            if (!project(cx + r * (float) Math.sin(a), 0, cz + r * (float) Math.cos(a))) continue;
            if (first) path.moveTo(sx, sy);
            else path.lineTo(sx, sy);
            first = false;
        }
        stroke.setColor(color);
        stroke.setStrokeWidth(dp);
        c.drawPath(path, stroke);
    }

    private void line3(Canvas c, float x0, float y0, float z0, float x1, float y1, float z1) {
        if (!project(x0, y0, z0)) return;
        float ax = sx, ay = sy;
        if (!project(x1, y1, z1)) return;
        c.drawLine(ax, ay, sx, sy, stroke);
    }

    private void label(Canvas c, String s, float x, float y) {
        text.setTextSize(12 * dp);
        float w = text.measureText(s);
        box.set(x - w / 2 - 7 * dp, y - 14 * dp, x + w / 2 + 7 * dp, y + 5 * dp);
        fill.setShader(null);
        fill.setColor(0xE606111A);
        c.drawRoundRect(box, 9 * dp, 9 * dp, fill);
        text.setColor(0xFFFFFFFF);
        c.drawText(s, x, y, text);
    }

    @Override
    protected void onTap(float x, float y) {
        float best = 32 * dp;
        Quakes.Quake pick = null;
        for (float[] d : drawn) {
            float dist = (float) Math.hypot(d[0] - x, d[1] - y) - d[3] * 0.5f;
            if (dist < best) {
                best = dist;
                pick = quakes.get((int) d[2]);
            }
        }
        if (pick != null) {
            selected = pick;
            if (listener != null) listener.onSelect(pick);
        }
    }
}
