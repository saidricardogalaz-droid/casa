package com.jueves.asistente;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.hardware.SensorManager;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Apuntar al cielo: levantas el teléfono y ves en la pantalla lo que hay en
 * esa parte del cielo, con sus nombres: estrellas brillantes, la Cruz del
 * Sur, Orión con las Tres Marías, el Escorpión, los planetas, la luna y la
 * Estación Espacial si está pasando. Lo que queda al centro del círculo te lo
 * cuenta abajo. Si el teléfono no tiene giroscopio, se mueve con el dedo.
 */
public class StarView extends View {

    interface Listener {
        void onTarget(String name, String info);
    }

    static final class Obj {
        String name, info;
        double az, alt, mag;
        int color;
        int kind;   // 0 estrella, 1 planeta, 2 luna, 3 sol, 4 estación
    }

    private static final int ICE = 0x27DDEE;

    private final float dp;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bg = new Paint();
    private final Path ground = new Path();
    private final ScaleGestureDetector scaler;

    private double lat = -33.45, lon = -70.66;
    private Astro.Tle iss;
    private final List<Obj> objs = new ArrayList<>();
    private long builtAt;
    private double sunAlt;
    private Listener listener;
    private String lastTarget = "";
    private String goal;

    // hacia dónde mira la cámara: adelante, derecha y arriba (este, norte, arriba)
    private final float[] fwd = {0, 1, 0}, right = {1, 0, 0}, up = {0, 0, 1};
    private final float[] rot = new float[9];
    private boolean sensor;
    private long lastSensor;
    private float manAz = 180, manAlt = 35;
    private float fov = 70;
    private float lastX, lastY;
    private float sx, sy;

    public StarView(Context c) {
        this(c, null);
    }

    public StarView(Context c, AttributeSet a) {
        super(c, a);
        dp = getResources().getDisplayMetrics().density;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        text.setTypeface(Fonts.medium(c));
        scaler = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                fov = Math.max(25, Math.min(110, fov / d.getScaleFactor()));
                return true;
            }
        });
        manual();
    }

    void setPlace(double la, double lo) {
        lat = la;
        lon = lo;
        builtAt = 0;
    }

    void setIss(Astro.Tle t) {
        iss = t;
        builtAt = 0;
    }

    void setListener(Listener l) {
        listener = l;
    }

    /** Pone una flecha en el borde hacia ese objeto, hasta que quede al centro. */
    void setGoal(String name) {
        goal = name;
    }

    boolean usingSensor() {
        return sensor && SystemClock.uptimeMillis() - lastSensor < 1500;
    }

    /** Valores del sensor de rotación del teléfono. */
    void onRotation(float[] values) {
        SensorManager.getRotationMatrixFromVector(rot, values);
        float k = sensor ? 0.25f : 1f;
        blend(fwd, -rot[2], -rot[5], -rot[8], k);
        blend(up, rot[1], rot[4], rot[7], k);
        blend(right, rot[0], rot[3], rot[6], k);
        sensor = true;
        lastSensor = SystemClock.uptimeMillis();
    }

    private static void blend(float[] v, float x, float y, float z, float k) {
        v[0] += (x - v[0]) * k;
        v[1] += (y - v[1]) * k;
        v[2] += (z - v[2]) * k;
    }

    private void manual() {
        double a = Math.toRadians(manAz), h = Math.toRadians(manAlt);
        fwd[0] = (float) (Math.cos(h) * Math.sin(a));
        fwd[1] = (float) (Math.cos(h) * Math.cos(a));
        fwd[2] = (float) Math.sin(h);
        right[0] = (float) Math.cos(a);
        right[1] = (float) -Math.sin(a);
        right[2] = 0;
        up[0] = right[1] * fwd[2] - right[2] * fwd[1];
        up[1] = right[2] * fwd[0] - right[0] * fwd[2];
        up[2] = right[0] * fwd[1] - right[1] * fwd[0];
    }

    // ------------------------------------------------------------------ catálogo

    private void build(long now) {
        objs.clear();
        for (Object[] s : Astro.STARS) {
            double[] p = Astro.altAz((Double) s[1], (Double) s[2], now, lat, lon);
            Obj o = new Obj();
            o.name = (String) s[0];
            o.info = (String) s[4];
            o.az = p[0];
            o.alt = p[1];
            o.mag = (Double) s[3];
            o.color = 0xEAF4FF;
            if (o.name.equals("Betelgeuse") || o.name.equals("Antares") || o.name.equals("Aldebarán") || o.name.equals("Arturo")) o.color = 0xFFC9A0;
            if (o.name.equals("Rigel") || o.name.equals("Espiga") || o.name.equals("Acrux") || o.name.equals("Achernar")) o.color = 0xBFD9FF;
            objs.add(o);
        }
        for (int i = 0; i < Astro.PLANETS.length; i++) {
            double[] q = Astro.planet(i, now);
            double[] p = Astro.altAz(q[0], q[1], now, lat, lon);
            Obj o = new Obj();
            o.name = Astro.PLANETS[i];
            o.kind = 1;
            o.az = p[0];
            o.alt = p[1];
            o.mag = Astro.PLANET_MAG[i];
            o.color = Astro.PLANET_COLOR[i];
            o.info = planetInfo(i, q[2]);
            objs.add(o);
        }
        Sky.Pos m = Sky.moon(now, lat, lon);
        Sky.Moon ph = Sky.moonPhase(now);
        Obj moon = new Obj();
        moon.name = "Luna";
        moon.kind = 2;
        moon.az = m.azimuth;
        moon.alt = m.altitude;
        moon.mag = -10;
        moon.color = 0xE6F4F7;
        moon.info = ph.name() + ", " + Math.round(ph.fraction * 100) + "% iluminada. Está a "
                + String.format(java.util.Locale.ROOT, "%,d", Math.round(m.distanceKm)).replace(',', '.') + " km.";
        objs.add(moon);
        Sky.Pos s = Sky.sun(now, lat, lon);
        sunAlt = s.altitude;
        Obj sun = new Obj();
        sun.name = "Sol";
        sun.kind = 3;
        sun.az = s.azimuth;
        sun.alt = s.altitude;
        sun.mag = -26;
        sun.color = 0xFFE7B0;
        sun.info = "No lo mires directo, ni con el teléfono ni con lentes de sol.";
        objs.add(sun);
        if (iss != null) {
            double[] l = Astro.issLook(iss, now, lat, lon);
            Obj o = new Obj();
            o.name = "Estación Espacial";
            o.kind = 4;
            o.az = l[0];
            o.alt = l[1];
            o.mag = -2;
            o.color = 0xD8CCFF;
            o.info = "Está a unos 420 km de altura y da una vuelta a la Tierra cada hora y media."
                    + (l[2] > 0 && sunAlt < -6 ? " Ahora le llega el sol: se ve como un punto que cruza sin parpadear." : "");
            objs.add(o);
        }
        builtAt = now;
    }

    private static String planetInfo(int i, double au) {
        String far = "Está a " + String.format(java.util.Locale.ROOT, "%,d", Math.round(au * 149.6)).replace(',', '.') + " millones de km.";
        switch (i) {
            case 0:
                return "El planeta más cercano al sol. Se ve bajito, cerca del amanecer o el atardecer. " + far;
            case 1:
                return "El lucero: lo más brillante después de la luna. " + far;
            case 2:
                return "El planeta rojo, se nota por su color anaranjado. " + far;
            case 3:
                return "El más grande. Con binoculares se ven hasta 4 de sus lunas. " + far;
            default:
                return "El de los anillos. Con un telescopio chico ya se ven. " + far;
        }
    }

    // ------------------------------------------------------------------ dibujo

    /** Proyecta azimut y altura (grados). False si queda detrás. */
    private boolean proj(double az, double alt) {
        double a = Math.toRadians(az), h = Math.toRadians(alt);
        float x = (float) (Math.cos(h) * Math.sin(a)), y = (float) (Math.cos(h) * Math.cos(a)), z = (float) Math.sin(h);
        float cz = x * fwd[0] + y * fwd[1] + z * fwd[2];
        if (cz < 0.05f) return false;
        float cx = x * right[0] + y * right[1] + z * right[2];
        float cy = x * up[0] + y * up[1] + z * up[2];
        float f = getWidth() / 2f / (float) Math.tan(Math.toRadians(fov / 2));
        sx = getWidth() / 2f + cx / cz * f;
        sy = getHeight() / 2f - cy / cz * f;
        return true;
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = System.currentTimeMillis();
        if (now - builtAt > 2000) build(now);
        if (!usingSensor()) manual();

        float day = Math.max(0, Math.min(1, (float) (sunAlt + 8) / 14f));
        int top = Orbit3D.mix(0x02060C, 0x3D7FB0, day), bottom = Orbit3D.mix(0x0A1622, 0x9CCDE8, day);
        bg.setShader(new LinearGradient(0, 0, 0, getHeight(), 0xFF000000 | top, 0xFF000000 | bottom, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, getWidth(), getHeight(), bg);

        // ---- líneas de altura cada 30°
        stroke.setStrokeWidth(0.7f * dp);
        for (int alt = 30; alt <= 60; alt += 30) line(c, alt, Orbit3D.argb(ICE, 0.07f));

        // ---- constelaciones
        stroke.setStrokeWidth(dp);
        stroke.setColor(Orbit3D.argb(ICE, 0.28f * (1 - day)));
        for (String[] l : Astro.LINES) {
            Obj a = byName(l[0]), b = byName(l[1]);
            if (a == null || b == null) continue;
            if (!proj(a.az, a.alt)) continue;
            float x0 = sx, y0 = sy;
            if (!proj(b.az, b.alt)) continue;
            c.drawLine(x0, y0, sx, sy, stroke);
        }

        // ---- astros
        float tw = SystemClock.uptimeMillis() / 1000f;
        text.setTextAlign(Paint.Align.LEFT);
        Obj target = null;
        double best = 9;
        taken.clear();
        for (int i = 0; i < objs.size(); i++) {
            Obj o = objs.get(i);
            if (!proj(o.az, o.alt)) continue;
            if (sx < -40 || sy < -40 || sx > getWidth() + 40 || sy > getHeight() + 40) continue;
            float below = o.alt < 0 ? 0.35f : 1f;
            float vis = o.kind == 0 ? (1 - day * 0.85f) : 1f;
            float r;
            if (o.kind == 3) r = 13 * dp;
            else if (o.kind == 2) r = 10 * dp;
            else r = Math.max(1.3f * dp, (3.6f - (float) o.mag * 0.85f) * dp);
            float a = below * vis * (o.kind == 0 ? 0.75f + 0.25f * (float) Math.sin(tw * 3 + i) : 1f);
            if (o.kind != 0 || o.mag < 1.5) {
                Paint g = fill;
                g.setShader(new RadialGradient(sx, sy, r * 3.2f, Orbit3D.argb(o.color, 0.35f * a), 0, Shader.TileMode.CLAMP));
                c.drawCircle(sx, sy, r * 3.2f, g);
                g.setShader(null);
            }
            fill.setColor(Orbit3D.argb(o.color, a));
            if (o.kind == 4) {
                c.drawRect(sx - 6 * dp, sy - 1.2f * dp, sx + 6 * dp, sy + 1.2f * dp, fill);
                c.drawCircle(sx, sy, 2.4f * dp, fill);
            } else {
                c.drawCircle(sx, sy, r, fill);
            }
            if (o.kind == 1 || o.kind >= 2 || o.mag < 0.9 || o.name.equals("Alnilam")) {
                text.setTextSize((o.kind == 0 ? 10.5f : 12) * dp);
                text.setColor(Orbit3D.argb(o.kind == 0 ? 0xC9D6E2 : 0xFFE0A8, 0.85f * below));
                String label = o.name.equals("Alnilam") ? "Las Tres Marías" : o.name;
                float lx = sx + r + 5 * dp;
                // si choca con otro nombre, prueba arriba; si tampoco cabe, queda solo el punto
                if (free(lx, sy - 7 * dp, lx + text.measureText(label), sy + 6 * dp)) {
                    c.drawText(label, lx, sy + 4 * dp, text);
                } else if (free(lx, sy - 21 * dp, lx + text.measureText(label), sy - 8 * dp)) {
                    c.drawText(label, lx, sy - 10 * dp, text);
                }
            }
            double d = Math.hypot(sx - getWidth() / 2f, sy - getHeight() / 2f) / (getWidth() / fov);
            double weight = d + (o.kind == 0 ? o.mag * 0.6 : -2);
            if (d < 7 && weight < best && (o.kind != 0 || o.alt > -5)) {
                best = weight;
                target = o;
            }
        }

        // ---- el horizonte y el suelo
        ground.reset();
        boolean first = true;
        for (int az = 0; az <= 360; az += 4) {
            if (!proj(az, 0)) {
                first = true;
                continue;
            }
            if (first) ground.moveTo(sx, sy);
            else ground.lineTo(sx, sy);
            first = false;
        }
        stroke.setStrokeWidth(1.6f * dp);
        stroke.setColor(Orbit3D.argb(0x4CFFB0, 0.55f));
        c.drawPath(ground, stroke);
        String[] card = {"N", "NE", "E", "SE", "S", "SO", "O", "NO"};
        text.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < 8; i++) {
            if (!proj(i * 45, 0)) continue;
            text.setTextSize((i % 2 == 0 ? 14 : 11) * dp);
            text.setColor(i == 0 ? 0xFFFF5A66 : Orbit3D.argb(0xE6F4F7, i % 2 == 0 ? 0.85f : 0.5f));
            c.drawText(card[i], sx, sy - 6 * dp, text);
        }
        // bajo el horizonte, un velo
        if (proj(0, -90)) {
            fill.setShader(new RadialGradient(sx, sy, getHeight() * 1.2f, 0x99061A14, 0x00061A14, Shader.TileMode.CLAMP));
            c.drawCircle(sx, sy, getHeight() * 1.2f, fill);
            fill.setShader(null);
        }

        // ---- mira del centro
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        stroke.setStrokeWidth(1.2f * dp);
        stroke.setColor(Orbit3D.argb(0xFFB547, 0.8f));
        c.drawCircle(cx, cy, 26 * dp, stroke);
        c.drawLine(cx - 34 * dp, cy, cx - 30 * dp, cy, stroke);
        c.drawLine(cx + 30 * dp, cy, cx + 34 * dp, cy, stroke);
        c.drawLine(cx, cy - 34 * dp, cx, cy - 30 * dp, stroke);
        c.drawLine(cx, cy + 30 * dp, cx, cy + 34 * dp, stroke);

        // ---- flecha hacia lo que buscas
        if (goal != null) {
            Obj g = byName(goal);
            if (g != null) drawGuide(c, g);
        }

        String key = target == null ? "" : target.name;
        if (!key.equals(lastTarget) && listener != null) {
            lastTarget = key;
            if (target == null) listener.onTarget(null, null);
            else listener.onTarget(target.name, describe(target));
        }
        postInvalidateOnAnimation();
    }

    private String describe(Obj o) {
        String where = o.alt < 0 ? "Ahora está bajo el horizonte, al " + Sky.direction(o.az) + ". "
                : "Al " + Sky.direction(o.az) + ", a " + Math.round(o.alt) + "° de alto. ";
        String extra = o.kind == 0 && sunAlt > -4 ? " Con la luz del día no se ve, pero está ahí." : "";
        return where + o.info + extra;
    }

    private void drawGuide(Canvas c, Obj g) {
        double a = Math.toRadians(g.az), h = Math.toRadians(g.alt);
        float x = (float) (Math.cos(h) * Math.sin(a)), y = (float) (Math.cos(h) * Math.cos(a)), z = (float) Math.sin(h);
        float cz = x * fwd[0] + y * fwd[1] + z * fwd[2];
        float cx = x * right[0] + y * right[1] + z * right[2];
        float cy = x * up[0] + y * up[1] + z * up[2];
        if (cz > 0.97f) {
            goal = null;   // ya lo tienes al centro
            return;
        }
        float ang = (float) Math.atan2(-cy, cx);
        float rad = Math.min(getWidth(), getHeight()) * 0.38f;
        float px = getWidth() / 2f + (float) Math.cos(ang) * rad, py = getHeight() / 2f + (float) Math.sin(ang) * rad;
        Path p = new Path();
        float s = 14 * dp;
        p.moveTo(px + (float) Math.cos(ang) * s, py + (float) Math.sin(ang) * s);
        p.lineTo(px + (float) Math.cos(ang + 2.5) * s, py + (float) Math.sin(ang + 2.5) * s);
        p.lineTo(px + (float) Math.cos(ang - 2.5) * s, py + (float) Math.sin(ang - 2.5) * s);
        p.close();
        fill.setColor(0xFFFFB547);
        c.drawPath(p, fill);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(12 * dp);
        text.setColor(0xFFFFE0A8);
        c.drawText(g.name, px - (float) Math.cos(ang) * 22 * dp, py - (float) Math.sin(ang) * 22 * dp + 4 * dp, text);
    }

    private void line(Canvas c, int alt, int color) {
        ground.reset();
        boolean first = true;
        for (int az = 0; az <= 360; az += 6) {
            if (!proj(az, alt)) {
                first = true;
                continue;
            }
            if (first) ground.moveTo(sx, sy);
            else ground.lineTo(sx, sy);
            first = false;
        }
        stroke.setColor(color);
        c.drawPath(ground, stroke);
    }

    Obj byName(String n) {
        for (Obj o : objs) if (o.name.equalsIgnoreCase(n)) return o;
        return null;
    }

    /** Busca en la frase un astro conocido ("dónde está júpiter"). */
    static String findName(String plain) {
        for (String p : Astro.PLANETS) if (plain.contains(Places.plain(p))) return p;
        for (Object[] s : Astro.STARS) {
            String n = Places.plain((String) s[0]);
            if (n.length() > 3 && plain.matches(".*\\b" + n + "\\b.*")) return (String) s[0];
        }
        if (plain.matches(".*\\b(cruz del sur)\\b.*")) return "Acrux";
        if (plain.matches(".*\\b(tres marias|orion)\\b.*")) return "Alnilam";
        if (plain.matches(".*\\b(escorpion)\\b.*")) return "Antares";
        if (plain.matches(".*\\b(lucero)\\b.*")) return "Venus";
        if (plain.matches(".*\\b(estacion espacial|iss)\\b.*")) return "Estación Espacial";
        return null;
    }

    // ------------------------------------------------------------------ dedo

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        scaler.onTouchEvent(e);
        if (usingSensor() || e.getPointerCount() > 1) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = e.getX();
                lastY = e.getY();
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                float k = fov / getWidth();
                manAz = ((manAz - (e.getX() - lastX) * k) % 360 + 360) % 360;
                manAlt = Math.max(-20, Math.min(89, manAlt + (e.getY() - lastY) * k));
                lastX = e.getX();
                lastY = e.getY();
                return true;
            default:
                return true;
        }
    }

    private final java.util.ArrayList<android.graphics.RectF> taken = new java.util.ArrayList<>();

    private boolean free(float l, float t, float r, float b) {
        for (android.graphics.RectF o : taken) if (l < o.right && r > o.left && t < o.bottom && b > o.top) return false;
        taken.add(new android.graphics.RectF(l, t, r, b));
        return true;
    }
}
