package com.jueves.asistente;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;

import java.util.Calendar;

/**
 * El cielo de donde estás, como una cúpula en 3D: el camino del sol de hoy
 * con sus horas, el sol y la luna (con su fase) en la hora elegida, y al
 * medio un palito de un metro con su sombra, para ver hacia dónde va a dar
 * la sombra en el patio o a qué hora entra el sol por la ventana.
 *
 * Con "mirar con el teléfono", la cúpula gira con la brújula: lo que está
 * adelante en la pantalla es lo que tienes adelante en la vida real.
 */
public class SkyView extends Orbit3D {

    private static final int SUN = 0xFFC76A, ICE = 0x27DDEE, MOON = 0xE6F4F7, GROUND = 0x0F2A2A;

    private final Path path = new Path();
    private final Path lit = new Path();
    private final Paint dash = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private double lat = -33.45, lon = -70.66;
    private long time = System.currentTimeMillis();
    private boolean follow;
    private float heading;
    private Astro.Pass pass;
    private Astro.Tle iss;

    public SkyView(Context c) {
        this(c, null);
    }

    public SkyView(Context c, AttributeSet a) {
        super(c, a);
        dash.setStyle(Paint.Style.STROKE);
        dash.setPathEffect(new DashPathEffect(new float[]{2 * dp, 5 * dp}, 0));
        pitch = 0.38f;
        zoom = goalZoom = 3.1f;
        minZoom = 2f;
        maxZoom = 6f;
        minPitch = 0.05f;
        maxPitch = 1.4f;
        centerY = 0.50f;
        autoSpin = 0.03f;
        setBackgroundColors(0xFF06121C, 0xFF020508);
    }

    void setPlace(double lat, double lon) {
        this.lat = lat;
        this.lon = lon;
    }

    void setTime(long ms) {
        time = ms;
    }

    long getTime() {
        return time;
    }

    /** Que la cúpula gire con la brújula del teléfono. */
    void setFollow(boolean on) {
        follow = on;
        autoSpin = on ? 0 : 0.03f;
    }

    boolean isFollow() {
        return follow;
    }

    /** Dibuja el camino de un paso de la Estación Espacial por tu cielo. */
    void setPass(Astro.Pass p, Astro.Tle t) {
        pass = p;
        iss = t;
    }

    void setHeading(float deg) {
        heading = deg;
    }

    /** Punto de la cúpula para azimut y altura en grados. */
    private boolean sky(double az, double alt, float r) {
        double a = Math.toRadians(az), h = Math.toRadians(alt);
        return project((float) (r * Math.cos(h) * Math.sin(a)), (float) (r * Math.sin(h)),
                (float) (r * Math.cos(h) * Math.cos(a)));
    }

    @Override
    protected void draw3D(Canvas c, float t, float dt) {
        if (follow) {
            // La cámara mira hacia donde apunta el teléfono (yaw 0 = mirando al norte).
            float goal = (float) Math.toRadians(heading);
            float d = (float) (((goal - yaw) % (2 * Math.PI) + 3 * Math.PI) % (2 * Math.PI) - Math.PI);
            yaw += d * Math.min(1, dt * 5);
        }
        Sky.Pos sun = Sky.sun(time, lat, lon);
        float day = clamp((float) (sun.altitude + 6) / 12f, 0, 1);

        // ---- piso
        path.reset();
        boolean first = true;
        for (int i = 0; i <= 64; i++) {
            double a = i * 2 * Math.PI / 64;
            if (!project((float) Math.sin(a) * 1.25f, 0, (float) Math.cos(a) * 1.25f)) continue;
            if (first) path.moveTo(sx, sy);
            else path.lineTo(sx, sy);
            first = false;
        }
        path.close();
        fill.setShader(null);
        fill.setColor(argb(mix(0x08151A, GROUND, day), 0.95f));
        c.drawPath(path, fill);

        // ---- cielo: un brillo según la hora
        if (sky(sun.azimuth, Math.max(sun.altitude, 2), 1)) {
            float sxx = sx, syy = sy;
            glow.setShader(new RadialGradient(sxx, syy, getWidth() * (0.5f + 0.4f * day),
                    argb(mix(0xFF7A3D, 0x27DDEE, day), 0.10f + 0.18f * day), 0, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, getWidth(), getHeight(), glow);
        }

        // ---- cúpula: anillos de altura y arcos norte-sur, este-oeste
        for (int alt : new int[]{0, 30, 60}) {
            circle(c, alt, alt == 0 ? argb(ICE, 0.55f) : argb(ICE, 0.13f), alt == 0 ? 1.4f : 0.8f);
        }
        stroke.setStrokeWidth(0.8f * dp);
        for (int az : new int[]{0, 90}) {
            path.reset();
            first = true;
            for (int h = 0; h <= 180; h += 5) {
                double azz = h <= 90 ? az : az + 180;
                double alt = h <= 90 ? h : 180 - h;
                if (!sky(azz, alt, 1)) continue;
                if (first) path.moveTo(sx, sy);
                else path.lineTo(sx, sy);
                first = false;
            }
            stroke.setColor(argb(ICE, 0.10f));
            c.drawPath(path, stroke);
        }
        String[] card = {"N", "NE", "E", "SE", "S", "SO", "O", "NO"};
        text.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < 8; i++) {
            if (!sky(i * 45, 0, 1.13f)) continue;
            text.setTextSize((i % 2 == 0 ? 13 : 10) * dp);
            text.setColor(i == 0 ? 0xFFFF5A66 : argb(0xE6F4F7, i % 2 == 0 ? 0.8f : 0.45f));
            c.drawText(card[i], sx, sy + 4 * dp, text);
        }

        // ---- camino del sol de hoy, con las horas
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(time);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        long start = cal.getTimeInMillis();
        path.reset();
        first = true;
        float lastX = 0, lastY = 0;
        boolean lastUp = false;
        stroke.setStrokeWidth(2.2f * dp);
        for (int m = 0; m <= 24 * 60; m += 10) {
            Sky.Pos p = Sky.sun(start + m * 60000L, lat, lon);
            if (!sky(p.azimuth, p.altitude, 1)) {
                first = true;
                continue;
            }
            boolean up = p.altitude > -0.5;
            if (!first) {
                if (up && lastUp) {
                    stroke.setColor(argb(SUN, 0.75f));
                    c.drawLine(lastX, lastY, sx, sy, stroke);
                } else {
                    dash.setColor(argb(SUN, 0.22f));
                    dash.setStrokeWidth(1.2f * dp);
                    c.drawLine(lastX, lastY, sx, sy, dash);
                }
            }
            if (m % 60 == 0 && up) {
                float hx = sx, hy = sy;
                fill.setColor(argb(SUN, 0.9f));
                c.drawCircle(hx, hy, 2.2f * dp, fill);
                int hour = m / 60;
                if (hour % 2 == 0) {
                    text.setTextSize(10 * dp);
                    text.setColor(argb(0xFFE0B0, 0.85f));
                    c.drawText(String.valueOf(hour), hx, hy - 7 * dp, text);
                }
            }
            lastX = sx;
            lastY = sy;
            lastUp = up;
            first = false;
        }

        // ---- el palito de 1 m y su sombra
        float stick = 0.16f;
        if (sun.altitude > 0.5) {
            double len = stick / Math.tan(Math.toRadians(sun.altitude));
            len = Math.min(len, 1.15);
            double sa = Math.toRadians(sun.azimuth + 180);
            if (project(0, 0, 0)) {
                float ax = sx, ay = sy;
                if (project((float) (len * Math.sin(sa)), 0, (float) (len * Math.cos(sa)))) {
                    stroke.setStrokeWidth(5 * dp);
                    stroke.setColor(argb(0x000000, 0.55f));
                    c.drawLine(ax, ay, sx, sy, stroke);
                }
            }
        }
        if (project(0, 0, 0)) {
            float ax = sx, ay = sy;
            project(0, stick, 0);
            stroke.setStrokeWidth(3 * dp);
            stroke.setColor(0xFFE6F4F7);
            c.drawLine(ax, ay, sx, sy, stroke);
            fill.setColor(0xFFFFB547);
            c.drawCircle(sx, sy, 3.5f * dp, fill);
        }

        // ---- la Estación Espacial: su paso y dónde va ahora
        if (pass != null) {
            float lx = 0, ly = 0;
            boolean had = false;
            for (int i = 0; i < pass.track.size(); i++) {
                double[] p = pass.track.get(i);
                boolean ok = sky(p[0], p[1], 1);
                if (ok && had) {
                    if (p[2] > 0) {
                        stroke.setStrokeWidth(2.6f * dp);
                        stroke.setColor(argb(0xB79CFF, 0.9f));
                        c.drawLine(lx, ly, sx, sy, stroke);
                    } else {
                        dash.setColor(argb(0xB79CFF, 0.45f));
                        dash.setStrokeWidth(1.6f * dp);
                        c.drawLine(lx, ly, sx, sy, dash);
                    }
                }
                lx = sx;
                ly = sy;
                had = ok;
            }
            text.setTextSize(11 * dp);
            text.setColor(0xFFD8CCFF);
            if (sky(pass.startAz, 10, 1)) pill(c, "aparece " + Sky.hm(pass.start), sx, sy + 18 * dp);
            if (sky(pass.endAz, 10, 1)) pill(c, "se va " + Sky.hm(pass.end), sx, sy + 18 * dp);
            if (sky(pass.peakAz, pass.maxAlt, 1)) c.drawText(Math.round(pass.maxAlt) + "°", sx, sy - 10 * dp, text);
        }
        if (iss != null) {
            double[] l = Astro.issLook(iss, time, lat, lon);
            if (l[1] > 0 && sky(l[0], l[1], 1)) {
                glow.setShader(new RadialGradient(sx, sy, 14 * dp, argb(0xB79CFF, 0.6f), 0, Shader.TileMode.CLAMP));
                c.drawCircle(sx, sy, 14 * dp, glow);
                fill.setColor(0xFFE6DCFF);
                c.drawRect(sx - 6 * dp, sy - 1.2f * dp, sx + 6 * dp, sy + 1.2f * dp, fill);
                c.drawCircle(sx, sy, 2.5f * dp, fill);
            }
        }

        // ---- la luna
        Sky.Pos mp = Sky.moon(time, lat, lon);
        if (sky(mp.azimuth, mp.altitude, 1)) {
            float a = mp.altitude < 0 ? 0.35f : 1f;
            drawMoon(c, sx, sy, 9 * dp, Sky.moonPhase(time), a);
        }

        // ---- el sol
        if (sky(sun.azimuth, sun.altitude, 1)) {
            float a = sun.altitude < 0 ? 0.35f : 1f;
            float r = 10 * dp;
            glow.setShader(new RadialGradient(sx, sy, r * 4, argb(SUN, 0.55f * a), 0, Shader.TileMode.CLAMP));
            c.drawCircle(sx, sy, r * 4, glow);
            fill.setColor(argb(0xFFE7B0, a));
            c.drawCircle(sx, sy, r, fill);
            // rayo hasta el palito
            if (sun.altitude > 0) {
                float bx = sx, by = sy;
                project(0, stick, 0);
                dash.setColor(argb(SUN, 0.35f));
                dash.setStrokeWidth(dp);
                c.drawLine(bx, by, sx, sy, dash);
            }
        }
    }

    private void circle(Canvas c, double alt, int color, float w) {
        path.reset();
        boolean first = true;
        for (int i = 0; i <= 72; i++) {
            if (!sky(i * 5, alt, 1)) continue;
            if (first) path.moveTo(sx, sy);
            else path.lineTo(sx, sy);
            first = false;
        }
        stroke.setColor(color);
        stroke.setStrokeWidth(w * dp);
        c.drawPath(path, stroke);
    }

    /** La luna con su parte iluminada. En el hemisferio sur la creciente se ilumina por la izquierda. */
    private void drawMoon(Canvas c, float x, float y, float r, Sky.Moon m, float alpha) {
        glow.setShader(new RadialGradient(x, y, r * 3, argb(MOON, 0.25f * alpha), 0, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r * 3, glow);
        fill.setColor(argb(0x2A3540, alpha));
        c.drawCircle(x, y, r, fill);
        boolean rightLit = m.waxing() == (lat >= 0);
        float f = (float) m.fraction;
        lit.reset();
        // media luna del lado iluminado
        lit.addArc(x - r, y - r, x + r, y + r, rightLit ? -90 : 90, 180);
        lit.close();
        Path ell = new Path();
        float rx = Math.abs(1 - 2 * f) * r;
        ell.addOval(x - rx, y - r, x + rx, y + r, Path.Direction.CW);
        if (f > 0.5f) lit.op(ell, Path.Op.UNION);
        else lit.op(ell, Path.Op.DIFFERENCE);
        fill.setColor(argb(MOON, alpha));
        c.drawPath(lit, fill);
    }

    private final Paint pillBg = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** Texto con un fondo oscuro, para que se lea aunque pase una línea por detrás. */
    private void pill(Canvas c, String s, float x, float y) {
        float w = text.measureText(s);
        float left = text.getTextAlign() == Paint.Align.CENTER ? x - w / 2 : x;
        pillBg.setColor(0xD903080D);
        c.drawRoundRect(left - 6 * dp, y - text.getTextSize(), left + w + 6 * dp, y + 5 * dp, 8 * dp, 8 * dp, pillBg);
        c.drawText(s, x, y, text);
    }
}
