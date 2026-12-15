package com.jueves.asistente;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Tu barrio en 3D: los edificios de OpenStreetMap levantados con su altura,
 * las calles y una columna de luz sobre cada lugar (verde si está abierto,
 * rojo si está cerrado, azul si no se sabe). Tú eres el punto ámbar.
 *
 * Un dedo gira y cambia la inclinación, dos dedos acercan, y tocar una
 * columna la elige.
 *
 * En modo guía se ve otra cosa: una flecha 3D grande sobre una brújula que
 * apunta hacia donde tienes que caminar, según hacia dónde mira el teléfono.
 */
public class CityView extends View {

    interface Listener {
        void onSelect(Places.Place place);
    }

    private static final int ICE = 0x27DDEE, AMBER = 0xFFB547, OPEN = 0x4CFFB0, CLOSED = 0xFF6B6B;

    private final float dp;
    private final float touchSlop;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sky = new Paint();
    private final Path path = new Path();
    private final RectF box = new RectF();
    private final ScaleGestureDetector scaler;

    private Places.Area area;
    private Places.Place selected;
    private float parkX = Float.NaN, parkZ = Float.NaN;
    private Listener listener;

    // Cámara: mira al punto (tx, tz) desde arriba con giro yaw e inclinación pitch.
    private float tx, tz, goalX, goalZ;
    private float yaw = 0f, pitch = 0.95f, zoom = 520f, goalZoom = 520f;
    private float heading = Float.NaN;   // hacia dónde mira el teléfono, en grados
    private boolean headingUp;

    // Guía.
    private boolean guide;
    private String guideName = "";
    private float guideDist = Float.NaN, guideBearing;
    private float arrowAngle;            // suave
    private float fx, fy, fd;             // última proyección

    private long lastFrame;
    private boolean running;
    private float downX, downY, lastX, lastY;
    private boolean dragging, scaling;

    // Para no rearmar todo en cada cuadro: los edificios se ordenan cuando cambia la cámara.
    private Integer[] order = new Integer[0];
    private float[] bDepth = new float[0];
    private Bitmap cache;
    private boolean dirty = true;
    private float cYaw, cPitch, cZoom, cTx, cTz;

    public CityView(Context context) {
        this(context, null);
    }

    public CityView(Context context, AttributeSet attrs) {
        super(context, attrs);
        dp = getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        text.setTypeface(Fonts.medium(context));
        text.setTextSize(12 * getResources().getDisplayMetrics().scaledDensity);
        big.setTypeface(Fonts.light(context));
        big.setTextAlign(Paint.Align.CENTER);
        scaler = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                goalZoom = zoom = clamp(zoom / d.getScaleFactor(), 140f, 1400f);
                invalidate();
                return true;
            }
        });
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setArea(Places.Area a) {
        area = a;
        selected = null;
        goalX = goalZ = 0;
        float far = 260;
        if (a != null && !a.places.isEmpty()) far = Math.max(260, Math.min(1200, a.places.get(0).dist * 2.2f));
        goalZoom = far;
        order = new Integer[a == null ? 0 : a.buildings.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        bDepth = new float[order.length];
        dirty = true;
        invalidate();
    }

    Places.Area getArea() {
        return area;
    }

    /** Elige un lugar y mueve la cámara para que se vean tú y él. */
    void select(Places.Place p) {
        selected = p;
        if (p != null) {
            goalX = p.x * 0.5f;
            goalZ = p.z * 0.5f;
            goalZoom = clamp(p.dist * 1.7f + 160, 220, 1400);
        }
        dirty = true;
        invalidate();
    }

    Places.Place getSelected() {
        return selected;
    }

    /** Dónde dejaste el auto, en metros desde ti (NaN si no hay). */
    void setParking(float x, float z) {
        parkX = x;
        parkZ = z;
        dirty = true;
        invalidate();
    }

    void setHeading(float deg) {
        heading = deg;
        if (headingUp || guide) invalidate();
    }

    /** El mapa gira con el teléfono (como una brújula). */
    void setHeadingUp(boolean on) {
        headingUp = on;
        invalidate();
    }

    boolean isHeadingUp() {
        return headingUp;
    }

    void setGuide(boolean on, String name) {
        guide = on;
        guideName = name == null ? "" : name;
        invalidate();
    }

    boolean isGuide() {
        return guide;
    }

    /** Distancia y rumbo al destino, desde donde estás ahora. */
    void setGuideTarget(float dist, float bearing) {
        guideDist = dist;
        guideBearing = bearing;
        invalidate();
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    // ------------------------------------------------------------ dedo

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        scaler.onTouchEvent(e);
        if (e.getPointerCount() > 1) {
            scaling = true;
            dragging = false;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = e.getX();
                downY = lastY = e.getY();
                dragging = scaling = false;
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (scaling) return true;
                float x = e.getX(), y = e.getY();
                if (!dragging && Math.hypot(x - downX, y - downY) > touchSlop) {
                    dragging = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (dragging && !guide) {
                    yaw -= (x - lastX) / getWidth() * 220f;
                    pitch = clamp(pitch + (y - lastY) / getHeight() * 1.6f, 0.35f, 1.45f);
                    headingUp = false;
                    invalidate();
                }
                lastX = x;
                lastY = y;
                return true;
            }
            case MotionEvent.ACTION_UP:
                if (!dragging && !scaling) tap(e.getX(), e.getY());
                dragging = scaling = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = scaling = false;
                return true;
        }
        return true;
    }

    private void tap(float x, float y) {
        if (guide || area == null) return;
        Places.Place best = null;
        float bestD = 34 * dp;
        float cx = getWidth() / 2f, cy = getHeight() * 0.56f;
        for (Places.Place p : area.places) {
            if (!project(p.x, pinHeight(p), p.z, cx, cy)) continue;
            float d = (float) Math.hypot(fx - x, fy - y);
            if (d < bestD) {
                bestD = d;
                best = p;
            }
            // También sirve tocar la base.
            if (project(p.x, 0, p.z, cx, cy)) {
                d = (float) Math.hypot(fx - x, fy - y);
                if (d < bestD) {
                    bestD = d;
                    best = p;
                }
            }
        }
        if (best != null) {
            performClick();
            select(best);
            if (listener != null) listener.onSelect(best);
        }
    }

    @Override
    public boolean performClick() {
        performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
        return super.performClick();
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
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        sky.setShader(new LinearGradient(0, 0, 0, h, new int[]{0xFF03070B, 0xFF071723, 0xFF03070B},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        cache = null;
        dirty = true;
    }

    // ------------------------------------------------------------ 3D

    private float cyw, syw, cp, sp, focal;

    /** Proyecta un punto (x este, y arriba, z norte, en metros). Deja el resultado en fx, fy, fd. */
    private boolean project(float x, float y, float z, float cx, float cy) {
        float dx = x - tx, dz = z - tz;
        float rx = dx * cyw - dz * syw;
        float rz = dx * syw + dz * cyw;
        float depth = zoom + rz * cp - y * sp;
        if (depth < 8f) return false;
        float up = y * cp + rz * sp;
        fd = depth;
        fx = cx + rx * focal / depth;
        fy = cy - up * focal / depth;
        return true;
    }

    private void setCamera() {
        float a = (float) Math.toRadians(yaw);
        cyw = (float) Math.cos(a);
        syw = (float) Math.sin(a);
        cp = (float) Math.cos(pitch);
        sp = (float) Math.sin(pitch);
        focal = Math.max(getWidth(), getHeight()) * 0.9f;
    }

    private static float pinHeight(Places.Place p) {
        return 26f;
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 0 : Math.min(0.05f, (now - lastFrame) / 1000f);
        lastFrame = now;
        float t = now / 1000f;
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;

        c.drawRect(0, 0, w, h, sky);
        if (guide) {
            drawGuide(c, w, h, t, dt);
            if (running) postInvalidateOnAnimation();
            return;
        }

        // Movimientos suaves de la cámara.
        float k = Math.min(1f, dt * 4f);
        tx += (goalX - tx) * k;
        tz += (goalZ - tz) * k;
        if (!scaling) zoom += (goalZoom - zoom) * k;
        if (headingUp && !Float.isNaN(heading)) {
            float diff = ((heading - yaw) % 360 + 540) % 360 - 180;
            yaw += diff * Math.min(1f, dt * 5f);
        }
        setCamera();

        float cx = w / 2f, cy = h * 0.56f;
        boolean moved = Math.abs(cYaw - yaw) > 0.05f || Math.abs(cPitch - pitch) > 0.002f
                || Math.abs(cZoom - zoom) > 0.5f || Math.abs(cTx - tx) > 0.2f || Math.abs(cTz - tz) > 0.2f;
        if (cache == null) cache = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        if (dirty || moved) {
            cache.eraseColor(0);
            Canvas cc = new Canvas(cache);
            drawGround(cc, cx, cy);
            if (area != null) {
                drawRoads(cc, cx, cy);
                drawBuildings(cc, cx, cy);
            }
            cYaw = yaw;
            cPitch = pitch;
            cZoom = zoom;
            cTx = tx;
            cTz = tz;
            dirty = false;
        }
        c.drawBitmap(cache, 0, 0, null);

        drawMe(c, cx, cy, t);
        if (!Float.isNaN(parkX)) drawPark(c, cx, cy, t);
        if (area != null) drawPins(c, cx, cy, t);
        drawCompass(c, w);

        if (running) postInvalidateOnAnimation();
    }

    /** Una cuadrícula en el piso cada 50 metros, que se desvanece a lo lejos. */
    private void drawGround(Canvas c, float cx, float cy) {
        stroke.setStrokeWidth(1f * dp);
        int range = 900, step = 50;
        float bx = Math.round(tx / step) * step, bz = Math.round(tz / step) * step;
        for (int i = -range; i <= range; i += step) {
            groundLine(c, bx + i, bz - range, bx + i, bz + range, cx, cy);
            groundLine(c, bx - range, bz + i, bx + range, bz + i, cx, cy);
        }
    }

    private void groundLine(Canvas c, float x0, float z0, float x1, float z1, float cx, float cy) {
        int n = 12;
        float px = 0, py = 0;
        boolean has = false;
        for (int s = 0; s <= n; s++) {
            float x = x0 + (x1 - x0) * s / n, z = z0 + (z1 - z0) * s / n;
            if (project(x, 0, z, cx, cy)) {
                if (has) {
                    float a = clamp(1f - (fd - zoom * 0.4f) / (zoom * 2.2f), 0f, 1f);
                    stroke.setColor(((int) (26 * a) << 24) | ICE);
                    c.drawLine(px, py, fx, fy, stroke);
                }
                px = fx;
                py = fy;
                has = true;
            } else {
                has = false;
            }
        }
    }

    private void drawRoads(Canvas c, float cx, float cy) {
        for (Places.Road r : area.roads) {
            path.reset();
            boolean started = false;
            float dsum = 0;
            int cnt = 0;
            for (int i = 0; i < r.x.length; i++) {
                if (project(r.x[i], 0, r.z[i], cx, cy)) {
                    if (!started) path.moveTo(fx, fy);
                    else path.lineTo(fx, fy);
                    started = true;
                    dsum += fd;
                    cnt++;
                } else {
                    started = false;
                }
            }
            if (cnt < 2) continue;
            float avg = dsum / cnt;
            float width = (r.major ? 14f : 8f) * focal / avg;
            stroke.setStrokeWidth(Math.max(1f, width));
            stroke.setColor(r.major ? 0x2E27DDEE : 0x1C27DDEE);
            c.drawPath(path, stroke);
            stroke.setStrokeWidth(Math.max(0.6f, width * 0.12f));
            stroke.setColor(r.major ? 0x66FFB547 : 0x3327DDEE);
            c.drawPath(path, stroke);
        }
    }

    private final float[] bx = new float[64], by = new float[64], tyv = new float[64], bd = new float[64];

    private void drawBuildings(Canvas c, float cx, float cy) {
        // Del más lejano al más cercano.
        int n = area.buildings.size();
        for (int i = 0; i < n; i++) {
            Places.Building b = area.buildings.get(i);
            float dx = b.cx - tx, dz = b.cz - tz;
            bDepth[i] = dx * syw + dz * cyw;
        }
        Arrays.sort(order, (a, b2) -> Float.compare(bDepth[b2], bDepth[a]));
        // Luz que viene del noroeste.
        float lx = -0.6f, lz = 0.8f;
        for (Integer oi : order) {
            Places.Building b = area.buildings.get(oi);
            int m = Math.min(b.x.length, 64);
            boolean ok = true;
            for (int i = 0; i < m; i++) {
                if (!project(b.x[i], 0, b.z[i], cx, cy)) {
                    ok = false;
                    break;
                }
                bx[i] = fx;
                by[i] = fy;
                bd[i] = fd;
                project(b.x[i], b.height, b.z[i], cx, cy);
                tyv[i] = fy;
            }
            if (!ok) continue;
            float fade = clamp(1.25f - bd[0] / (zoom * 2.6f), 0.15f, 1f);
            float sign = polygonSign(b);
            // Paredes: dibuja solo las que miran a la cámara (el borde de abajo va en un sentido).
            for (int i = 0; i < m - 1; i++) {
                float ex = bx[i + 1] - bx[i];
                // Normal de la pared en el mundo, para sombrear.
                float wx = b.z[i + 1] - b.z[i], wz = -(b.x[i + 1] - b.x[i]);
                float len = (float) Math.hypot(wx, wz);
                if (len < 0.01f) continue;
                wx /= len;
                wz /= len;
                // ¿Mira hacia la cámara? Comparando con la dirección hacia ella.
                float camDirX = -syw, camDirZ = -cyw;   // hacia la cámara, que está detrás del punto que mira
                float facing = wx * camDirX + wz * camDirZ;
                if (facing * sign < -0.02f) continue;
                float lit = 0.45f + 0.55f * Math.max(0f, (wx * lx + wz * lz) * sign);
                int base = shade(0x12324A, lit);
                fill.setColor(((int) (235 * fade) << 24) | base);
                path.reset();
                path.moveTo(bx[i], by[i]);
                path.lineTo(bx[i + 1], by[i + 1]);
                path.lineTo(bx[i + 1], tyv[i + 1]);
                path.lineTo(bx[i], tyv[i]);
                path.close();
                c.drawPath(path, fill);
                if (Math.abs(ex) > 0) {
                    stroke.setStrokeWidth(0.7f * dp);
                    stroke.setColor(((int) (60 * fade) << 24) | ICE);
                    c.drawLine(bx[i], tyv[i], bx[i], by[i], stroke);
                }
            }
            // Techo.
            path.reset();
            for (int i = 0; i < m; i++) {
                project(b.x[i], b.height, b.z[i], cx, cy);
                if (i == 0) path.moveTo(fx, fy);
                else path.lineTo(fx, fy);
            }
            path.close();
            float tall = clamp(b.height / 40f, 0f, 1f);
            fill.setColor(((int) (245 * fade) << 24) | ReactorView.mix(0x1C4760, 0x2A6A86, tall));
            c.drawPath(path, fill);
            stroke.setStrokeWidth(1f * dp);
            stroke.setColor(((int) (150 * fade) << 24) | ICE);
            c.drawPath(path, stroke);
        }
    }

    /** +1 si el contorno va contra el reloj (visto desde arriba), -1 si va a favor. */
    private static float polygonSign(Places.Building b) {
        float s = 0;
        for (int i = 0; i < b.x.length - 1; i++) s += b.x[i] * b.z[i + 1] - b.x[i + 1] * b.z[i];
        return s >= 0 ? 1f : -1f;
    }

    private static int shade(int rgb, float k) {
        int r = (int) Math.min(255, ((rgb >> 16) & 255) * k * 1.6f);
        int g = (int) Math.min(255, ((rgb >> 8) & 255) * k * 1.6f);
        int b = (int) Math.min(255, (rgb & 255) * k * 1.6f);
        return (r << 16) | (g << 8) | b;
    }

    private void drawMe(Canvas c, float cx, float cy, float t) {
        if (!project(0, 0, 0, cx, cy)) return;
        float x = fx, y = fy;
        float p = (t * 0.8f) % 1f;
        // Ondas en el piso.
        for (int k = 0; k < 2; k++) {
            float q = (p + k * 0.5f) % 1f;
            float r = 40 * q;
            groundCircle(c, 0, 0, r, cx, cy, ((int) (160 * (1 - q)) << 24) | AMBER, 1.5f * dp);
        }
        // Cono hacia donde miras.
        if (!Float.isNaN(heading)) {
            float a = (float) Math.toRadians(heading);
            float l = 34;
            path.reset();
            path.moveTo(x, y);
            for (int s = -1; s <= 1; s += 2) {
                float aa = a + s * 0.35f;
                if (project((float) Math.sin(aa) * l, 0, (float) Math.cos(aa) * l, cx, cy)) path.lineTo(fx, fy);
            }
            path.close();
            fill.setColor(0x55FFB547);
            c.drawPath(path, fill);
        }
        fill.setColor(0xFF03070B);
        c.drawCircle(x, y, 8 * dp, fill);
        fill.setColor(0xFF000000 | AMBER);
        c.drawCircle(x, y, 5.5f * dp, fill);
    }

    private void groundCircle(Canvas c, float x0, float z0, float r, float cx, float cy, int color, float width) {
        path.reset();
        boolean first = true;
        for (int i = 0; i <= 36; i++) {
            double a = i * Math.PI * 2 / 36;
            if (!project(x0 + (float) Math.cos(a) * r, 0, z0 + (float) Math.sin(a) * r, cx, cy)) continue;
            if (first) path.moveTo(fx, fy);
            else path.lineTo(fx, fy);
            first = false;
        }
        stroke.setStrokeWidth(width);
        stroke.setColor(color);
        c.drawPath(path, stroke);
    }

    private void drawPark(Canvas c, float cx, float cy, float t) {
        if (!project(parkX, 0, parkZ, cx, cy)) return;
        float bx0 = fx, by0 = fy;
        if (!project(parkX, 18, parkZ, cx, cy)) return;
        stroke.setStrokeWidth(2 * dp);
        stroke.setColor(0xCCDDF4FF);
        c.drawLine(bx0, by0, fx, fy, stroke);
        box.set(fx - 10 * dp, fy - 20 * dp, fx + 10 * dp, fy);
        fill.setColor(0xFFDDF4FF);
        c.drawRoundRect(box, 4 * dp, 4 * dp, fill);
        text.setColor(0xFF03070B);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Fonts.bold(getContext()));
        c.drawText("P", fx, fy - 6 * dp, text);
        text.setTypeface(Fonts.medium(getContext()));
    }

    private final List<Places.Place> visible = new ArrayList<>();

    private void drawPins(Canvas c, float cx, float cy, float t) {
        visible.clear();
        visible.addAll(area.places);
        // Lejos primero.
        final float sy = syw, cyy = cyw;
        visible.sort((a, b) -> Float.compare((b.x - tx) * sy + (b.z - tz) * cyy, (a.x - tx) * sy + (a.z - tz) * cyy));
        int labels = 0;
        for (Places.Place p : visible) {
            boolean sel = p == selected;
            int col = sel ? AMBER : Boolean.TRUE.equals(p.open) ? OPEN : Boolean.FALSE.equals(p.open) ? CLOSED : ICE;
            if (!project(p.x, 0, p.z, cx, cy)) continue;
            float x0 = fx, y0 = fy, d0 = fd;
            float hgt = pinHeight(p) * (sel ? 1.5f + 0.1f * (float) Math.sin(t * 4) : 1f);
            if (!project(p.x, hgt, p.z, cx, cy)) continue;
            float scale = clamp(zoom / d0, 0.45f, 1.6f);
            // Columna de luz con degradado.
            stroke.setShader(new LinearGradient(x0, y0, fx, fy, (0xFF << 24) | col, (0x10 << 24) | col, Shader.TileMode.CLAMP));
            stroke.setStrokeWidth((sel ? 4f : 2.5f) * dp * scale);
            c.drawLine(x0, y0, fx, fy, stroke);
            stroke.setShader(null);
            // Base en el piso.
            groundCircle(c, p.x, p.z, sel ? 9 : 5, cx, cy, (0xAA << 24) | col, 1.2f * dp);
            // Cabeza.
            float r = (sel ? 7f : 4.5f) * dp * scale;
            fill.setShader(new RadialGradient(fx, fy, r * 2.6f, (0x88 << 24) | col, 0, Shader.TileMode.CLAMP));
            c.drawCircle(fx, fy, r * 2.6f, fill);
            fill.setShader(null);
            fill.setColor((0xFF << 24) | col);
            c.drawCircle(fx, fy, r, fill);
            if (sel || labels < 3 && !Boolean.FALSE.equals(p.open)) {
                drawLabel(c, p, fx, fy - r - 6 * dp, sel, col);
                if (!sel) labels++;
            }
        }
    }

    private void drawLabel(Canvas c, Places.Place p, float x, float y, boolean sel, int col) {
        String name = p.name.length() > 22 ? p.name.substring(0, 21) + "…" : p.name;
        String sub = Places.distance(p.dist).replace(" metros", " m").replace(" kilómetros", " km");
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize((sel ? 13 : 11) * getResources().getDisplayMetrics().scaledDensity);
        float tw = Math.max(text.measureText(name), text.measureText(sub)) + 18 * dp;
        float th = (sel ? 38 : 32) * dp;
        // Arriba van el título y los botones: ahí no se dibujan etiquetas que tapen.
        if (y - th < 118 * dp) {
            if (!sel) return;
            y = 118 * dp + th;
        }
        x = Math.max(tw / 2 + 6 * dp, Math.min(getWidth() - tw / 2 - 6 * dp, x));
        box.set(x - tw / 2, y - th, x + tw / 2, y);
        fill.setColor(sel ? 0xF2101C26 : 0xD9081119);
        c.drawRoundRect(box, 6 * dp, 6 * dp, fill);
        stroke.setStrokeWidth(1 * dp);
        stroke.setColor((sel ? 0xCC : 0x55) << 24 | col);
        c.drawRoundRect(box, 6 * dp, 6 * dp, stroke);
        text.setColor(0xFFDDF4FF);
        c.drawText(name, box.left + 9 * dp, box.top + th * 0.45f, text);
        text.setColor((0xDD << 24) | col);
        text.setTypeface(Fonts.mono(getContext()));
        text.setTextSize(10 * getResources().getDisplayMetrics().scaledDensity);
        c.drawText(sub, box.left + 9 * dp, box.bottom - 7 * dp, text);
        text.setTypeface(Fonts.medium(getContext()));
    }

    /** La N de la brújula en una esquina, girando con el mapa. */
    private void drawCompass(Canvas c, int w) {
        float x = w - 30 * dp, y = 30 * dp, r = 16 * dp;
        fill.setColor(0xCC081119);
        c.drawCircle(x, y, r, fill);
        stroke.setStrokeWidth(1 * dp);
        stroke.setColor(0x6627DDEE);
        c.drawCircle(x, y, r, stroke);
        float a = (float) Math.toRadians(-yaw);
        float nx = (float) Math.sin(a), ny = -(float) Math.cos(a);
        stroke.setStrokeWidth(2 * dp);
        stroke.setColor(0xFFFF6B6B);
        c.drawLine(x, y, x + nx * r * 0.7f, y + ny * r * 0.7f, stroke);
        stroke.setColor(0x88DDF4FF);
        c.drawLine(x, y, x - nx * r * 0.5f, y - ny * r * 0.5f, stroke);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(9 * getResources().getDisplayMetrics().scaledDensity);
        text.setColor(0xFFDDF4FF);
        c.drawText("N", x + nx * (r + 9 * dp), y + ny * (r + 9 * dp) + 3 * dp, text);
    }

    // ------------------------------------------------------------ guía

    /**
     * La flecha 3D: está acostada sobre una brújula vista en perspectiva y
     * apunta hacia el destino, corrigiendo según hacia dónde miras.
     */
    private void drawGuide(Canvas c, int w, int h, float t, float dt) {
        float cx = w / 2f, cy = h * 0.52f;
        float rel = Float.isNaN(heading) ? guideBearing : guideBearing - heading;
        float diff = ((rel - arrowAngle) % 360 + 540) % 360 - 180;
        arrowAngle += diff * Math.min(1f, dt * 6f);
        boolean ahead = Math.abs(((rel % 360) + 540) % 360 - 180) < 15;
        boolean arrived = !Float.isNaN(guideDist) && guideDist < 25;
        int col = arrived ? OPEN : ahead ? OPEN : AMBER;

        float R = Math.min(w, h) * 0.36f;
        float tilt = 0.9f;   // cuánto se acuesta la brújula
        float ct = (float) Math.cos(tilt), st = (float) Math.sin(tilt);

        // Disco de la brújula, con marcas. "Adelante" del teléfono es arriba.
        fill.setShader(new RadialGradient(cx, cy, R * 1.3f, 0x3327DDEE, 0, Shader.TileMode.CLAMP));
        box.set(cx - R * 1.3f, cy - R * 1.3f * ct, cx + R * 1.3f, cy + R * 1.3f * ct);
        c.drawOval(box, fill);
        fill.setShader(null);
        for (int i = 0; i < 72; i++) {
            float a = (float) Math.toRadians(i * 5 - (Float.isNaN(heading) ? 0 : heading));
            boolean card = i % 18 == 0;
            float r0 = R * (card ? 0.86f : i % 2 == 0 ? 0.92f : 0.95f);
            float x0 = cx + (float) Math.sin(a) * r0, y0 = cy - (float) Math.cos(a) * r0 * ct;
            float x1 = cx + (float) Math.sin(a) * R, y1 = cy - (float) Math.cos(a) * R * ct;
            stroke.setStrokeWidth((card ? 2f : 1f) * dp);
            stroke.setColor(i == 0 ? 0xFFFF6B6B : (card ? 0xCC27DDEE : 0x5527DDEE));
            c.drawLine(x0, y0, x1, y1, stroke);
            if (card) {
                String[] n = {"N", "E", "S", "O"};
                text.setTextAlign(Paint.Align.CENTER);
                text.setTextSize(11 * getResources().getDisplayMetrics().scaledDensity);
                text.setColor(i == 0 ? 0xFFFF6B6B : 0xAADDF4FF);
                float xr = cx + (float) Math.sin(a) * R * 1.12f, yr = cy - (float) Math.cos(a) * R * 1.12f * ct;
                c.drawText(n[i / 18], xr, yr + 4 * dp, text);
            }
        }

        // La flecha: un galón extruido, con cara de arriba y costados.
        float a = (float) Math.toRadians(arrowAngle);
        float[][] shape = {{0, 1.0f}, {0.55f, 0.05f}, {0.22f, 0.18f}, {0.22f, -0.75f}, {-0.22f, -0.75f},
                {-0.22f, 0.18f}, {-0.55f, 0.05f}};
        float L = R * 0.72f, thick = 14 * dp;
        float bob = (float) Math.sin(t * 2.4f) * 4 * dp;
        int n = shape.length;
        float[] sx = new float[n], sy = new float[n];
        for (int i = 0; i < n; i++) {
            float px = shape[i][0] * L, pz = shape[i][1] * L;
            float rx = px * (float) Math.cos(a) + pz * (float) Math.sin(a);
            float rz = -px * (float) Math.sin(a) + pz * (float) Math.cos(a);
            sx[i] = cx + rx;
            sy[i] = cy - rz * ct - thick - 10 * dp + bob;
        }
        // Sombra en el piso.
        path.reset();
        for (int i = 0; i < n; i++) {
            float yy = sy[i] + thick + 10 * dp - bob;
            if (i == 0) path.moveTo(sx[i], yy);
            else path.lineTo(sx[i], yy);
        }
        path.close();
        fill.setColor(0x66000000);
        c.drawPath(path, fill);
        // Costados (los que miran hacia abajo en pantalla se ven).
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float ex = sx[j] - sx[i], ey = sy[j] - sy[i];
            // El contorno va en sentido del reloj en pantalla: los bordes de abajo van de derecha a izquierda.
            if (ex >= 0) continue;
            path.reset();
            path.moveTo(sx[i], sy[i]);
            path.lineTo(sx[j], sy[j]);
            path.lineTo(sx[j], sy[j] + thick);
            path.lineTo(sx[i], sy[i] + thick);
            path.close();
            fill.setColor((0xFF << 24) | shade(col, 0.32f + 0.18f * (ey / (float) Math.hypot(ex, ey) + 1)));
            c.drawPath(path, fill);
        }
        // Cara de arriba con brillo.
        path.reset();
        for (int i = 0; i < n; i++) {
            if (i == 0) path.moveTo(sx[i], sy[i]);
            else path.lineTo(sx[i], sy[i]);
        }
        path.close();
        fill.setShader(new LinearGradient(cx - L, cy - L, cx + L, cy + L, (0xFF << 24) | ReactorView.mix(col, 0xFFFFFF, 0.35),
                (0xFF << 24) | col, Shader.TileMode.CLAMP));
        c.drawPath(path, fill);
        fill.setShader(null);
        stroke.setStrokeWidth(1.2f * dp);
        stroke.setColor(0xAAFFFFFF);
        c.drawPath(path, stroke);

        // Textos.
        big.setColor(0xFFDDF4FF);
        big.setTextSize(44 * getResources().getDisplayMetrics().scaledDensity);
        String dist = Float.isNaN(guideDist) ? "…" : guideDist < 1000
                ? Math.round(guideDist) + " m" : String.format(Locale.US, "%.1f km", guideDist / 1000f);
        c.drawText(arrived ? "Llegaste" : dist, cx, h * 0.14f, big);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(14 * getResources().getDisplayMetrics().scaledDensity);
        text.setColor(0xFF8FB3C2);
        c.drawText(guideName, cx, h * 0.14f + 26 * dp, text);
        text.setColor((0xFF << 24) | col);
        String hint;
        if (Float.isNaN(heading)) hint = "Sin brújula: la flecha mira al norte de arriba";
        else if (arrived) hint = "Estás a menos de 25 metros";
        else if (ahead) hint = "Sigue derecho";
        else {
            float r = ((rel % 360) + 540) % 360 - 180;
            hint = r > 0 ? "Gira a la derecha" : "Gira a la izquierda";
        }
        c.drawText(hint, cx, h * 0.9f, text);
    }
}
