package com.jueves.asistente;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;

import java.io.InputStream;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * La Tierra en 3D, hecha de puntitos: el lado de día iluminado, la noche en
 * azul, la línea donde está amaneciendo o atardeciendo, las ciudades con su
 * hora, dónde estás tú y, si hay datos, la Estación Espacial dando la vuelta.
 *
 * Se gira con el dedo, se acerca con dos dedos y al tocar una ciudad te dice
 * su hora, si allá es de día y a cuántos kilómetros queda.
 */
public class GlobeView extends Orbit3D {

    interface Listener {
        void onCity(int index);
    }

    /** Toque en cualquier punto que no es una ciudad. */
    interface PointListener {
        void onPoint(double lat, double lon);
    }

    /** Nombre, latitud, longitud, zona horaria. */
    static final Object[][] CITIES = {
            {"Santiago", -33.45, -70.67, "America/Santiago"},
            {"Buenos Aires", -34.60, -58.38, "America/Argentina/Buenos_Aires"},
            {"Lima", -12.05, -77.04, "America/Lima"},
            {"Bogotá", 4.71, -74.07, "America/Bogota"},
            {"Ciudad de México", 19.43, -99.13, "America/Mexico_City"},
            {"Nueva York", 40.71, -74.00, "America/New_York"},
            {"Los Ángeles", 34.05, -118.24, "America/Los_Angeles"},
            {"Toronto", 43.65, -79.38, "America/Toronto"},
            {"São Paulo", -23.55, -46.63, "America/Sao_Paulo"},
            {"Isla de Pascua", -27.11, -109.35, "Pacific/Easter"},
            {"Punta Arenas", -53.16, -70.91, "America/Punta_Arenas"},
            {"Honolulu", 21.31, -157.86, "Pacific/Honolulu"},
            {"Madrid", 40.42, -3.70, "Europe/Madrid"},
            {"Londres", 51.51, -0.13, "Europe/London"},
            {"París", 48.86, 2.35, "Europe/Paris"},
            {"Berlín", 52.52, 13.40, "Europe/Berlin"},
            {"Roma", 41.90, 12.50, "Europe/Rome"},
            {"Estambul", 41.01, 28.98, "Europe/Istanbul"},
            {"Moscú", 55.76, 37.62, "Europe/Moscow"},
            {"El Cairo", 30.04, 31.24, "Africa/Cairo"},
            {"Lagos", 6.52, 3.38, "Africa/Lagos"},
            {"Johannesburgo", -26.20, 28.05, "Africa/Johannesburg"},
            {"Dubái", 25.20, 55.27, "Asia/Dubai"},
            {"Nueva Delhi", 28.61, 77.21, "Asia/Kolkata"},
            {"Bangkok", 13.76, 100.50, "Asia/Bangkok"},
            {"Pekín", 39.90, 116.40, "Asia/Shanghai"},
            {"Seúl", 37.57, 126.98, "Asia/Seoul"},
            {"Tokio", 35.68, 139.69, "Asia/Tokyo"},
            {"Sídney", -33.87, 151.21, "Australia/Sydney"},
            {"Auckland", -36.85, 174.76, "Pacific/Auckland"},
    };

    /** Países y apodos que llevan a una ciudad de la lista. */
    private static final String[][] ALIASES = {
            {"japon", "Tokio"}, {"china", "Pekín"}, {"espana", "Madrid"}, {"inglaterra", "Londres"},
            {"reino unido", "Londres"}, {"francia", "París"}, {"alemania", "Berlín"}, {"rusia", "Moscú"},
            {"egipto", "El Cairo"}, {"nigeria", "Lagos"}, {"sudafrica", "Johannesburgo"}, {"emiratos", "Dubái"},
            {"india", "Nueva Delhi"}, {"tailandia", "Bangkok"}, {"corea", "Seúl"}, {"australia", "Sídney"},
            {"nueva zelanda", "Auckland"}, {"hawai", "Honolulu"}, {"argentina", "Buenos Aires"}, {"peru", "Lima"},
            {"colombia", "Bogotá"}, {"mexico", "Ciudad de México"}, {"estados unidos", "Nueva York"},
            {"brasil", "São Paulo"}, {"canada", "Toronto"}, {"italia", "Roma"}, {"turquia", "Estambul"},
            {"chile", "Santiago"}, {"rapa nui", "Isla de Pascua"}, {"magallanes", "Punta Arenas"},
            {"california", "Los Ángeles"},
    };

    private static final int ICE = 0x27DDEE, SUN = 0xFFC76A, NIGHT = 0x2E5C8A, DAY = 0xCFEFFF, HOME = 0xFFB547;

    private float[] land;          // x, y, z de cada puntito de tierra
    private final float[][] buckets = new float[6][];
    private final int[] counts = new int[6];
    private final Paint dots = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path disc = new Path();
    /** El mar en puntos parejos (esfera de Fibonacci): azul de día, casi negro de noche. */
    private static final int SEA = 2600;
    private final float[] sea = new float[SEA * 3];
    private final float[][] seaBuf = {new float[SEA * 2], new float[SEA * 2], new float[SEA * 2]};
    private static final int[] SEA_COL = {0xFF1B5378, 0xFF0F2B3F, 0xFF02070B};
    private float maxLight, minLight, dayX, dayY, nightX, nightY;
    private long time = System.currentTimeMillis();
    private boolean live = true;
    private double homeLat = Double.NaN, homeLon;
    private int selected = -1;
    private Astro.Tle iss;
    private Listener listener;
    private PointListener pointListener;
    private byte[] landBits;
    private double pickLat = Double.NaN, pickLon;
    private final float[] cityX = new float[CITIES.length], cityY = new float[CITIES.length];
    private final boolean[] cityFront = new boolean[CITIES.length];

    public GlobeView(Context c) {
        this(c, null);
    }

    public GlobeView(Context c, AttributeSet a) {
        super(c, a);
        pitch = -0.35f;
        minPitch = -1.25f;
        maxPitch = 1.25f;
        zoom = goalZoom = 3.3f;
        minZoom = 1.8f;
        maxZoom = 6f;
        centerY = 0.46f;
        autoSpin = 0.05f;
        yaw = (float) Math.toRadians(70.67);
        dots.setStrokeCap(Paint.Cap.ROUND);
        dots.setStyle(Paint.Style.STROKE);
        setBackgroundColors(0xFF061019, 0xFF020407);
        double ga = Math.PI * (3 - Math.sqrt(5));
        for (int i = 0; i < SEA; i++) {
            double y = 1 - 2 * (i + 0.5) / SEA, r = Math.sqrt(1 - y * y), ang = i * ga;
            sea[i * 3] = (float) (r * Math.cos(ang));
            sea[i * 3 + 1] = (float) y;
            sea[i * 3 + 2] = (float) (r * Math.sin(ang));
        }
        loadLand(c);
    }

    private void loadLand(Context c) {
        byte[] bits = new byte[2025];
        try (InputStream in = c.getResources().openRawResource(R.raw.land_mask)) {
            int off = 0, n;
            while (off < bits.length && (n = in.read(bits, off, bits.length - off)) > 0) off += n;
        } catch (Exception e) {
            land = new float[0];
            return;
        }
        float[] tmp = new float[5400 * 3];
        int k = 0;
        for (int j = 0; j < 90; j++) {
            double lat = 89 - j * 2;
            int step = (int) Math.max(1, Math.round(1 / Math.max(0.15, Math.cos(Math.toRadians(lat)))));
            for (int i = 0; i < 180; i += step) {
                int b = j * 180 + i;
                if ((bits[b >> 3] >> (b & 7) & 1) == 0) continue;
                float[] p = point(lat, -179 + i * 2, 1);
                if (k + 3 > tmp.length) break;
                tmp[k++] = p[0];
                tmp[k++] = p[1];
                tmp[k++] = p[2];
            }
        }
        landBits = bits;
        land = new float[k];
        System.arraycopy(tmp, 0, land, 0, k);
        for (int i = 0; i < buckets.length; i++) buckets[i] = new float[k / 3 * 2];
    }

    /** Punto en la esfera: x al este, y arriba (polo norte), z de modo que la longitud 0 mira a la cámara. */
    static float[] point(double lat, double lon, float r) {
        double a = Math.toRadians(lat), b = Math.toRadians(lon);
        return new float[]{(float) (r * Math.cos(a) * Math.sin(b)), (float) (r * Math.sin(a)),
                (float) (-r * Math.cos(a) * Math.cos(b))};
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setPointListener(PointListener l) {
        pointListener = l;
    }

    /** Si en ese punto hay tierra según el mapa de puntitos (2 grados de detalle). */
    boolean isLand(double lat, double lon) {
        if (landBits == null) return true;
        int j = (int) Math.round((89 - lat) / 2), i = (int) Math.round((lon + 179) / 2);
        j = Math.max(0, Math.min(89, j));
        i = ((i % 180) + 180) % 180;
        int b = j * 180 + i;
        return (landBits[b >> 3] >> (b & 7) & 1) != 0;
    }

    /** Marca un punto tocado (NaN para borrarlo). */
    void pick(double lat, double lon) {
        pickLat = lat;
        pickLon = lon;
        if (!Double.isNaN(lat)) {
            selected = -1;
            autoSpin = 0;
        }
    }

    void setHome(double lat, double lon) {
        homeLat = lat;
        homeLon = lon;
        yaw = (float) Math.toRadians(-lon);
        pitch = (float) clamp((float) Math.toRadians(lat) * 0.7f, minPitch, maxPitch);
    }

    void setIss(Astro.Tle t) {
        iss = t;
    }

    /** Mostrar otra hora (para ver dónde va a ser de noche). */
    void setTime(long ms, boolean isLive) {
        time = ms;
        live = isLive;
    }

    long getTime() {
        return live ? System.currentTimeMillis() : time;
    }

    void select(int i) {
        selected = i;
        if (i >= 0) pickLat = Double.NaN;
        if (i >= 0) {
            autoSpin = 0;
            double lon = (Double) CITIES[i][2];
            targetYaw = (float) Math.toRadians(-lon);
        }
    }

    private float targetYaw = Float.NaN;

    @Override
    protected void draw3D(Canvas c, float t, float dt) {
        long now = getTime();
        if (!Float.isNaN(targetYaw)) {
            float d = (float) (((targetYaw - yaw) % (2 * Math.PI) + 3 * Math.PI) % (2 * Math.PI) - Math.PI);
            yaw += d * Math.min(1, dt * 3);
            if (Math.abs(d) < 0.002f || now - lastTouch < 300) targetYaw = Float.NaN;
        }
        double[] ss = Astro.subsolar(now);
        float[] sun = point(ss[0], ss[1], 1);

        float cyw = (float) Math.cos(yaw), syw = (float) Math.sin(yaw);
        float cp = (float) Math.cos(pitch), sp = (float) Math.sin(pitch);
        float camX = -zoom * cp * syw, camY = zoom * sp, camZ = -zoom * cp * cyw;

        // ---- el océano y la atmósfera
        float f = Math.min(getWidth(), getHeight() * 0.8f) * 1.15f;
        float radius = (float) (f / Math.sqrt(zoom * zoom - 1));
        if (!project(0, 0, 0)) return;
        float cx = sx, cy = sy;
        glow.setShader(new RadialGradient(cx, cy, radius * 1.25f,
                new int[]{argb(ICE, 0.0f), argb(ICE, 0.0f), argb(ICE, 0.16f), 0},
                new float[]{0f, 0.78f, 0.82f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, radius * 1.25f, glow);
        glow.setShader(new RadialGradient(cx - radius * 0.3f, cy - radius * 0.35f, radius * 1.4f,
                0xFF0E2A3E, 0xFF040B12, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, radius, glow);
        // brillo del lado de día
        c.save();
        disc.reset();
        disc.addCircle(cx, cy, radius, Path.Direction.CW);
        c.clipPath(disc);
        // el mar: de día azul, en la franja del amanecer y el atardecer a medias, de noche casi negro
        int[] sc = new int[3];
        maxLight = -2;
        minLight = 2;
        for (int i = 0; i < SEA; i++) {
            float x = sea[i * 3], y = sea[i * 3 + 1], z = sea[i * 3 + 2];
            float facing = x * camX + y * camY + z * camZ;
            if (facing < 0.9f) continue;
            if (!project(x, y, z)) continue;
            float light = x * sun[0] + y * sun[1] + z * sun[2];
            if (facing > 1 + (zoom - 1) * 0.3f) {   // lejos del borde, para que la palabra se lea bien
                if (light > maxLight) {
                    maxLight = light;
                    dayX = sx;
                    dayY = sy;
                }
                if (light < minLight) {
                    minLight = light;
                    nightX = sx;
                    nightY = sy;
                }
            }
            int b = light > 0.1f ? 0 : light > -0.1f ? 1 : 2;
            seaBuf[b][sc[b]++] = sx;
            seaBuf[b][sc[b]++] = sy;
        }
        dots.setStrokeWidth(radius * 0.11f);
        for (int b = 2; b >= 0; b--) {
            if (sc[b] == 0) continue;
            dots.setColor(SEA_COL[b]);
            c.drawPoints(seaBuf[b], 0, sc[b], dots);
        }
        if (project(sun[0] * 1.6f, sun[1] * 1.6f, sun[2] * 1.6f)) {
            glow.setShader(new RadialGradient(sx, sy, radius * 1.6f, argb(0x27DDEE, 0.22f), 0, Shader.TileMode.CLAMP));
            c.drawCircle(sx, sy, radius * 1.6f, glow);
        }
        c.restore();
        stroke.setStrokeWidth(1.2f * dp);
        stroke.setColor(argb(ICE, 0.35f));
        c.drawCircle(cx, cy, radius, stroke);

        // ---- tierra en puntitos: de día, amaneciendo, de noche; y más tenue en el borde
        for (int i = 0; i < counts.length; i++) counts[i] = 0;
        for (int i = 0; i + 2 < land.length; i += 3) {
            float x = land[i], y = land[i + 1], z = land[i + 2];
            float facing = x * camX + y * camY + z * camZ;
            if (facing < 1.02f) continue;
            if (!project(x, y, z)) continue;
            float light = x * sun[0] + y * sun[1] + z * sun[2];
            int b = light > 0.08f ? 0 : light > -0.08f ? 1 : 2;
            if (facing < 1.35f) b += 3;
            float[] arr = buckets[b];
            arr[counts[b]++] = sx;
            arr[counts[b]++] = sy;
        }
        float size = Math.max(1.6f * dp, radius / 70f);
        int[] colors = {DAY, SUN, NIGHT};
        for (int b = 0; b < 6; b++) {
            if (counts[b] == 0) continue;
            dots.setStrokeWidth(size);
            dots.setColor(argb(colors[b % 3], b < 3 ? (b == 2 ? 0.75f : 0.92f) : 0.38f));
            c.drawPoints(buckets[b], 0, counts[b], dots);
        }

        // ---- la línea del amanecer y el atardecer
        float[] u = norm(cross(sun, new float[]{0, 1, 0}));
        float[] v = cross(sun, u);
        stroke.setStrokeWidth(1.4f * dp);
        float px = 0, py = 0;
        boolean had = false;
        for (int i = 0; i <= 96; i++) {
            double a = i * 2 * Math.PI / 96;
            float x = (float) (u[0] * Math.cos(a) + v[0] * Math.sin(a)) * 1.005f;
            float y = (float) (u[1] * Math.cos(a) + v[1] * Math.sin(a)) * 1.005f;
            float z = (float) (u[2] * Math.cos(a) + v[2] * Math.sin(a)) * 1.005f;
            boolean front = x * camX + y * camY + z * camZ > 1.0f && project(x, y, z);
            if (front && had) {
                stroke.setColor(argb(SUN, 0.45f));
                c.drawLine(px, py, sx, sy, stroke);
            }
            px = sx;
            py = sy;
            had = front;
        }

        // ---- el sol, si queda de este lado
        if (sun[0] * camX + sun[1] * camY + sun[2] * camZ > 1.0f && project(sun[0], sun[1], sun[2])) {
            glow.setShader(new RadialGradient(sx, sy, 22 * dp, argb(SUN, 0.6f), 0, Shader.TileMode.CLAMP));
            c.drawCircle(sx, sy, 22 * dp, glow);
            fill.setColor(0xFFFFE7B0);
            c.drawCircle(sx, sy, 4 * dp, fill);
        }


        // ---- la Estación Espacial y su camino
        if (iss != null) drawIss(c, now, camX, camY, camZ, t);

        // ---- de tu casa a la ciudad elegida
        if (!Double.isNaN(homeLat) && selected >= 0) {
            float[] a = point(homeLat, homeLon, 1), b = point((Double) CITIES[selected][1], (Double) CITIES[selected][2], 1);
            float ang = (float) Math.acos(clamp(a[0] * b[0] + a[1] * b[1] + a[2] * b[2], -1, 1));
            had = false;
            for (int i = 0; i <= 48; i++) {
                float s = i / 48f;
                float[] p = slerp(a, b, ang, s);
                float lift = 1 + 0.18f * ang / (float) Math.PI * (float) Math.sin(Math.PI * s);
                float x = p[0] * lift, y = p[1] * lift, z = p[2] * lift;
                boolean front = x * camX + y * camY + z * camZ > 1.0f && project(x, y, z);
                if (front && had) {
                    float pulse = 0.5f + 0.5f * (float) Math.sin(t * 3 - s * 8);
                    stroke.setColor(argb(HOME, 0.35f + 0.45f * pulse));
                    stroke.setStrokeWidth(2 * dp);
                    c.drawLine(px, py, sx, sy, stroke);
                }
                px = sx;
                py = sy;
                had = front;
            }
        }

        // ---- ciudades (los nombres no se tapan: si uno choca con otro, queda solo el punto)
        taken.clear();
        if (selected >= 0) {
            float[] p = point((Double) CITIES[selected][1], (Double) CITIES[selected][2], 1.01f);
            if (p[0] * camX + p[1] * camY + p[2] * camZ > 1.05f && project(p[0], p[1], p[2])) {
                text.setTextSize(13 * dp);
                float w = text.measureText(CITIES[selected][0] + "  " + clock(selected, now));
                taken.add(new RectF(sx + 4 * dp, sy - 10 * dp, sx + 8 * dp + w, sy + 7 * dp));
            }
        }
        text.setTextAlign(Paint.Align.LEFT);
        for (int i = 0; i < CITIES.length; i++) {
            float[] p = point((Double) CITIES[i][1], (Double) CITIES[i][2], 1.01f);
            float facing = p[0] * camX + p[1] * camY + p[2] * camZ;
            cityFront[i] = facing > 1.05f && project(p[0], p[1], p[2]);
            if (!cityFront[i]) continue;
            cityX[i] = sx;
            cityY[i] = sy;
            boolean on = i == selected;
            boolean day = p[0] * sun[0] + p[1] * sun[1] + p[2] * sun[2] > 0;
            fill.setColor(on ? 0xFFFFB547 : day ? 0xFFE9F8FF : 0xFFFFD98A);
            c.drawCircle(sx, sy, (on ? 4 : 2.4f) * dp, fill);
            if (!day && !on) {
                glow.setShader(new RadialGradient(sx, sy, 7 * dp, argb(0xFFD98A, 0.35f), 0, Shader.TileMode.CLAMP));
                c.drawCircle(sx, sy, 7 * dp, glow);
            }
            if (on || facing > 1.6f) {
                text.setTextSize((on ? 13 : 10.5f) * dp);
                String label = CITIES[i][0] + "  " + clock(i, now);
                if (!on && !free(sx + 4 * dp, sy - 8 * dp, sx + 8 * dp + text.measureText(label), sy + 6 * dp)) continue;
                text.setColor(on ? 0xFFFFE0A8 : argb(0xE6F4F7, 0.7f));
                c.drawText(label, sx + 6 * dp, sy + 4 * dp, text);
            }
        }

        // ---- "Día" y "Noche" en la parte más de día y la más de noche que se ve, si no tapan una ciudad
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(12.5f * dp);
        if (maxLight > 0.15f && free(dayX - 16 * dp, dayY - 12 * dp, dayX + 16 * dp, dayY + 4 * dp)) {
            text.setColor(0xFFFFE7B0);
            c.drawText("Día", dayX, dayY, text);
        }
        if (minLight < -0.15f && free(nightX - 24 * dp, nightY - 12 * dp, nightX + 24 * dp, nightY + 4 * dp)) {
            text.setColor(argb(0xB9C8E8, 0.9f));
            c.drawText("Noche", nightX, nightY, text);
        }
        text.setTextAlign(Paint.Align.LEFT);

        // ---- punto tocado
        if (!Double.isNaN(pickLat)) {
            float[] p = point(pickLat, pickLon, 1.01f);
            if (p[0] * camX + p[1] * camY + p[2] * camZ > 1.0f && project(p[0], p[1], p[2])) {
                float ph = (t * 0.9f) % 1f;
                stroke.setStrokeWidth(1.6f * dp);
                stroke.setColor(argb(ICE, 0.9f * (1 - ph)));
                c.drawCircle(sx, sy, (5 + 12 * ph) * dp, stroke);
                stroke.setColor(0xFF27DDEE);
                c.drawCircle(sx, sy, 5 * dp, stroke);
                fill.setColor(0xFFE9F8FF);
                c.drawCircle(sx, sy, 2 * dp, fill);
            }
        }

        // ---- tú
        if (!Double.isNaN(homeLat)) {
            float[] p = point(homeLat, homeLon, 1.01f);
            if (p[0] * camX + p[1] * camY + p[2] * camZ > 1.0f && project(p[0], p[1], p[2])) {
                float ph = (t * 0.8f) % 1f;
                stroke.setStrokeWidth(1.5f * dp);
                stroke.setColor(argb(HOME, 0.8f * (1 - ph)));
                c.drawCircle(sx, sy, (4 + 14 * ph) * dp, stroke);
                fill.setColor(0xFFFFB547);
                c.drawCircle(sx, sy, 4 * dp, fill);
            }
        }
    }

    private void drawIss(Canvas c, long now, float camX, float camY, float camZ, float t) {
        float px = 0, py = 0;
        boolean had = false;
        for (int m = -40; m <= 50; m += 2) {
            double[] g = Astro.issGround(iss, now + m * 60_000L);
            float[] p = point(g[0], g[1], 1 + (float) (g[2] / 6378));
            boolean front = p[0] * camX + p[1] * camY + p[2] * camZ > 1.0f && project(p[0], p[1], p[2]);
            if (front && had) {
                stroke.setStrokeWidth(1.2f * dp);
                stroke.setColor(argb(0xB79CFF, m < 0 ? 0.18f : 0.5f));
                c.drawLine(px, py, sx, sy, stroke);
            }
            px = sx;
            py = sy;
            had = front;
        }
        double[] g = Astro.issGround(iss, now);
        float[] p = point(g[0], g[1], 1 + (float) (g[2] / 6378));
        if (p[0] * camX + p[1] * camY + p[2] * camZ > 1.0f && project(p[0], p[1], p[2])) {
            float blink = 0.6f + 0.4f * (float) Math.sin(t * 4);
            glow.setShader(new RadialGradient(sx, sy, 12 * dp, argb(0xB79CFF, 0.5f * blink), 0, Shader.TileMode.CLAMP));
            c.drawCircle(sx, sy, 12 * dp, glow);
            fill.setColor(0xFFE6DCFF);
            c.drawRect(sx - 5 * dp, sy - 1 * dp, sx + 5 * dp, sy + 1 * dp, fill);
            c.drawCircle(sx, sy, 2.2f * dp, fill);
            text.setTextSize(10.5f * dp);
            text.setColor(0xFFD8CCFF);
            c.drawText("Estación Espacial", sx + 8 * dp, sy - 6 * dp, text);
        }
    }

    @Override
    protected void onTap(float x, float y) {
        int best = -1;
        float bestD = 30 * dp;
        for (int i = 0; i < CITIES.length; i++) {
            if (!cityFront[i]) continue;
            float d = (float) Math.hypot(cityX[i] - x, cityY[i] - y);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        if (best >= 0) {
            selected = best;
            pickLat = Double.NaN;
            if (listener != null) listener.onCity(best);
            return;
        }
        // Ningún nombre cerca: busca qué punto del mundo quedó bajo el dedo.
        float cyw = (float) Math.cos(yaw), syw = (float) Math.sin(yaw);
        float cp = (float) Math.cos(pitch), sp = (float) Math.sin(pitch);
        float camX = -zoom * cp * syw, camY = zoom * sp, camZ = -zoom * cp * cyw;
        double bLat = Double.NaN, bLon = 0;
        float bD = 26 * dp;
        for (int la = -88; la <= 88; la += 2) {
            for (int lo = -180; lo < 180; lo += 2) {
                float[] p = point(la, lo, 1);
                if (p[0] * camX + p[1] * camY + p[2] * camZ < 1.0f || !project(p[0], p[1], p[2])) continue;
                float d = (float) Math.hypot(sx - x, sy - y);
                if (d < bD) {
                    bD = d;
                    bLat = la;
                    bLon = lo;
                }
            }
        }
        if (!Double.isNaN(bLat)) {
            // afina a medio grado alrededor del mejor
            double fLat = bLat, fLon = bLon;
            for (double la = bLat - 1.5; la <= bLat + 1.5; la += 0.5) {
                for (double lo = bLon - 1.5; lo <= bLon + 1.5; lo += 0.5) {
                    float[] p = point(la, lo, 1);
                    if (!project(p[0], p[1], p[2])) continue;
                    float d = (float) Math.hypot(sx - x, sy - y);
                    if (d < bD) {
                        bD = d;
                        fLat = la;
                        fLon = lo;
                    }
                }
            }
            pick(fLat, fLon);
            if (pointListener != null) pointListener.onPoint(fLat, fLon);
        }
    }

    /** La ciudad de la lista más cercana a un punto: {índice, km}. */
    static double[] nearestCity(double lat, double lon) {
        int best = 0;
        double km = Double.MAX_VALUE;
        for (int i = 0; i < CITIES.length; i++) {
            double d = Locator.distance(lat, lon, (Double) CITIES[i][1], (Double) CITIES[i][2]) / 1000.0;
            if (d < km) {
                km = d;
                best = i;
            }
        }
        return new double[]{best, km};
    }

    // ------------------------------------------------------------------ texto

    static String clock(int i, long ms) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone((String) CITIES[i][3]));
        c.setTimeInMillis(ms);
        return String.format(Locale.ROOT, "%d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    /** Busca una ciudad o un país en la frase. -1 si no hay. */
    static int find(String plain) {
        for (int i = 0; i < CITIES.length; i++) {
            String n = Places.plain((String) CITIES[i][0]);
            if (plain.matches(".*\\b" + n + "\\b.*")) return i;
        }
        for (String[] a : ALIASES) {
            if (plain.matches(".*\\b" + a[0] + "\\b.*")) {
                for (int i = 0; i < CITIES.length; i++) if (CITIES[i][0].equals(a[1])) return i;
            }
        }
        return -1;
    }

    /** Diferencia de horas con tu zona, en palabras. */
    static String offsetText(int i, long ms) {
        int there = TimeZone.getTimeZone((String) CITIES[i][3]).getOffset(ms);
        int here = TimeZone.getDefault().getOffset(ms);
        int min = (there - here) / 60000;
        if (min == 0) return "la misma hora que tú";
        int h = Math.abs(min) / 60, m = Math.abs(min) % 60;
        String amount = h > 0 ? h + (h == 1 ? " hora" : " horas") + (m > 0 ? " y " + m + " minutos" : "") : m + " minutos";
        return amount + (min > 0 ? " más que tú" : " menos que tú");
    }

    /** Texto para la ficha: hora, si es de día y la distancia. */
    static String cityInfo(int i, long ms, double homeLat, double homeLon) {
        double lat = (Double) CITIES[i][1], lon = (Double) CITIES[i][2];
        double alt = Sky.sun(ms, lat, lon).altitude;
        String light = alt > 6 ? "Allá es de día" : alt > -6 ? (localHour(i, ms) < 12 ? "Allá está amaneciendo" : "Allá está atardeciendo")
                : "Allá es de noche";
        StringBuilder b = new StringBuilder(light).append(", ").append(offsetText(i, ms)).append('.');
        if (!Double.isNaN(homeLat)) {
            float km = Locator.distance(homeLat, homeLon, lat, lon) / 1000f;
            if (km > 30) {
                b.append("\nQueda a ").append(String.format(Locale.ROOT, "%,d", Math.round(km)).replace(',', '.'))
                        .append(" km de ti; en avión, unas ").append(Math.max(1, Math.round(km / 800 + 0.5))).append(" horas.");
            } else {
                b.append("\nEstás ahí mismo.");
            }
        }
        return b.toString();
    }

    private static int localHour(int i, long ms) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone((String) CITIES[i][3]));
        c.setTimeInMillis(ms);
        return c.get(Calendar.HOUR_OF_DAY);
    }

    // ------------------------------------------------------------------ vectores

    private static float[] cross(float[] a, float[] b) {
        return new float[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static float[] norm(float[] a) {
        float l = (float) Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]);
        if (l < 1e-6f) return new float[]{1, 0, 0};
        return new float[]{a[0] / l, a[1] / l, a[2] / l};
    }

    private static float[] slerp(float[] a, float[] b, float ang, float s) {
        if (ang < 1e-4f) return a;
        float wa = (float) (Math.sin((1 - s) * ang) / Math.sin(ang)), wb = (float) (Math.sin(s * ang) / Math.sin(ang));
        return new float[]{a[0] * wa + b[0] * wb, a[1] * wa + b[1] * wb, a[2] * wa + b[2] * wb};
    }

    private final java.util.ArrayList<RectF> taken = new java.util.ArrayList<>();

    /** true si el rectángulo no choca con un nombre ya escrito (y lo reserva). */
    private boolean free(float l, float t, float r, float b) {
        for (RectF o : taken) if (l < o.right && r > o.left && t < o.bottom && b > o.top) return false;
        taken.add(new RectF(l, t, r, b));
        return true;
    }
}
