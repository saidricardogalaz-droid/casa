package com.jueves.asistente;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.Calendar;
import java.util.Locale;

/**
 * El núcleo de Jueves: un planeta con bandas, como Júpiter (jueves viene de
 * "día de Júpiter"), iluminado de lado y con una atmósfera azul. Se dibuja
 * píxel a píxel en un bitmap chico, así que gira suave aunque sea todo a mano.
 *
 * Cambia según lo que hace Jueves:
 *  - en espera gira lento,
 *  - escuchando, la atmósfera sube y baja con tu voz,
 *  - pensando, la luna da vueltas rápido dejando una estela,
 *  - hablando, el planeta late con cada palabra.
 *
 * Alrededor tiene un anillo con el pronóstico de las próximas 24 horas:
 * una barra por hora (más alta y más cálida si hace más calor) y una gota
 * azul cuando puede llover. La hora actual queda adelante.
 */
public class ReactorView extends View {

    private static final int ICE = 0x27DDEE;
    private static final int AMBER = 0xFFB547;

    // Textura del planeta (equirectangular) y el bitmap donde se pinta.
    private static final int TW = 512, TH = 256;
    private static int[] texture;
    private int size;                       // lado del bitmap, en píxeles
    private Bitmap frame;
    private int[] pixels;
    private int[] idx;                      // por píxel: posición en el bitmap
    private int[] baseU, baseV;             // por píxel: coordenada de la textura
    private float[] shade, rim, cover;      // por píxel: luz, borde de atmósfera y borde suave

    // Inclinación del planeta (se ve un poco desde arriba y torcido).
    private static final float TILT = 0.70f, ROLL = -0.12f;
    private final float[] rot = new float[9];

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private RadialGradient haloShader;
    private final android.graphics.Matrix haloMatrix = new android.graphics.Matrix();
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dst = new RectF();
    private final float dp;
    private final float touchSlop;

    private boolean active;
    private float level;            // encendido, 0 a 1, suave
    private float listen, think, speak; // cada estado, 0 a 1, suave
    private float voice;            // volumen de la voz, suave
    private float spinU;            // giro del planeta, en unidades de textura
    private float spin;             // impulso que deja el dedo
    private float moon;             // ángulo de la luna
    private long lastFrame;
    private boolean running;

    // Pronóstico: 24 horas desde la hora actual.
    private float[] temps;
    private int[] rain;
    private int firstHour;
    private float frontAngle;       // ángulo del anillo que queda más adelante

    private float downX, lastX;
    private float downY;
    private boolean dragging;

    public ReactorView(Context context) {
        this(context, null);
    }

    public ReactorView(Context context, AttributeSet attrs) {
        super(context, attrs);
        dp = getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(10 * getResources().getDisplayMetrics().scaledDensity);
        Typeface mono = Fonts.mono(context);
        text.setTypeface(mono);
        text.setLetterSpacing(0.08f);
        buildRotation();
        if (texture == null) texture = makeTexture();
    }

    /**
     * Modo núcleo (la pantalla de Voz): el planeta va dentro de un anillo celeste que
     * brilla y de una corona de rayitas que se mueven con tu voz y con cada palabra
     * de Jueves. Sin los anillos inclinados ni el pronóstico, para que se vea limpio.
     */
    public void setCore(boolean on) {
        core = on;
        invalidate();
    }

    private boolean core;
    private RadialGradient ringShader;
    private final android.graphics.Matrix ringMatrix = new android.graphics.Matrix();
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private float sweep;            // giro de los arcos de afuera

    /** Encendido: la atmósfera brilla más y el planeta gira un poco más rápido. */
    public void setActive(boolean on) {
        active = on;
        invalidate();
    }

    /**
     * El pronóstico por hora que se dibuja en el anillo. temps y rainProb
     * empiezan en la hora startHour (0 a 23). Con null se borra.
     */
    public void setForecast(float[] hourTemps, int[] rainProb, int startHour) {
        temps = hourTemps;
        rain = rainProb;
        firstHour = startHour;
        invalidate();
    }

    public boolean hasForecast() {
        return temps != null && temps.length > 0;
    }

    // ------------------------------------------------------------ la textura

    /** Bandas de nubes, remolinos y una gran mancha, con colores cálidos y polos fríos. */
    static int[] makeTexture() {
        int[] tex = new int[TW * TH];
        int[][] bands = {
                {0x4E6A78, 0}, {0x7896A4, 7}, {0xD9C7A8, 14}, {0xB98A5E, 22}, {0xEEE2CB, 31},
                {0xC77B4A, 39}, {0xF2E9D8, 47}, {0xD6A877, 55}, {0xF6EEDF, 64}, {0xC98E5C, 72},
                {0xEFE3CC, 80}, {0xA9643B, 88}, {0xE4D2B3, 96}, {0x9DA9A6, 106}, {0x7896A4, 113},
                {0x4E6A78, 127}};
        for (int y = 0; y < TH; y++) {
            double yb = y * 128.0 / TH;   // las bandas están pensadas en una altura de 128
            for (int x = 0; x < TW; x++) {
                double lon = x * 2 * Math.PI / TW;
                // Las bandas se ondulan un poco: remolinos.
                double wob = 2.2 * Math.sin(lon * 3 + yb * 0.21) + 1.1 * Math.sin(lon * 7 - yb * 0.37)
                        + 0.6 * Math.sin(lon * 13 + yb * 0.9);
                // Cerca de los polos casi no se ondula (si no, se arma una estrella rara).
                wob *= Math.sin(Math.PI * yb / 128);
                double yy = Math.max(0, Math.min(127, yb + wob));
                int c = bandColor(bands, yy);
                // Grano fino para que no se vea plano.
                double grain = 0.02 * Math.sin(lon * 29 + yb * 1.3) * Math.sin(lon * 11 - yb * 1.9);
                c = scale(c, 1 + grain);
                // La gran mancha, al sur del ecuador.
                double dx = (x - TW * 0.62) / (TW * 15.0 / 256), dy = (yb - 128 * 0.64) / 6.5;
                double d = dx * dx + dy * dy;
                if (d < 1.25) {
                    // Collar claro alrededor, que se desvanece sin borde.
                    if (d > 0.55) c = mix(c, 0xF4E6CF, 0.32 * Math.sin(Math.PI * (d - 0.55) / 0.7));
                    if (d < 1) {
                        double k = Math.pow(1 - d, 1.2) * 0.8;
                        double swirl = 0.5 + 0.5 * Math.sin(Math.atan2(dy, dx) * 2 + d * 7);
                        c = mix(c, mix(0xC4552C, 0xDB8457, swirl), k);
                    }
                }
                tex[y * TW + x] = c;
            }
        }
        return tex;
    }

    private static int bandColor(int[][] bands, double y) {
        for (int i = 1; i < bands.length; i++) {
            if (y <= bands[i][1]) {
                double t = (y - bands[i - 1][1]) / Math.max(1, bands[i][1] - bands[i - 1][1]);
                t = t * t * (3 - 2 * t);
                return mix(bands[i - 1][0], bands[i][0], t);
            }
        }
        return bands[bands.length - 1][0];
    }

    static int mix(int a, int b, double t) {
        t = Math.max(0, Math.min(1, t));
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }

    private static int scale(int c, double k) {
        int r = (int) Math.min(255, ((c >> 16) & 255) * k);
        int g = (int) Math.min(255, ((c >> 8) & 255) * k);
        int b = (int) Math.min(255, (c & 255) * k);
        return (r << 16) | (g << 8) | b;
    }

    // ------------------------------------------------------------ geometría

    /** Rotación de planeta a pantalla: primero inclina (eje X), después tuerce (eje Z). */
    private void buildRotation() {
        float ct = (float) Math.cos(TILT), st = (float) Math.sin(TILT);
        float cr = (float) Math.cos(ROLL), sr = (float) Math.sin(ROLL);
        // Rx(tilt)
        float[] a = {1, 0, 0, 0, ct, -st, 0, st, ct};
        // Rz(roll)
        float[] b = {cr, -sr, 0, sr, cr, 0, 0, 0, 1};
        for (int i = 0; i < 3; i++)
            for (int j = 0; j < 3; j++)
                rot[i * 3 + j] = b[i * 3] * a[j] + b[i * 3 + 1] * a[3 + j] + b[i * 3 + 2] * a[6 + j];
    }

    /** Un punto del planeta (y hacia arriba) a la pantalla: x, y (y hacia abajo) y z (hacia ti). */
    private void toView(float x, float y, float z, float[] out) {
        float vx = rot[0] * x + rot[1] * y + rot[2] * z;
        float vy = rot[3] * x + rot[4] * y + rot[5] * z;
        float vz = rot[6] * x + rot[7] * y + rot[8] * z;
        out[0] = vx;
        out[1] = -vy;
        out[2] = vz;
    }

    /** Prepara, para cada píxel del disco, qué parte de la textura le toca y cuánta luz recibe. */
    private void prepare(int s) {
        size = s;
        frame = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        pixels = new int[s * s];
        int n = 0;
        int[] ti = new int[s * s], tu = new int[s * s], tv = new int[s * s];
        float[] sh = new float[s * s], ri = new float[s * s], co = new float[s * s];
        float half = s / 2f;
        // Luz de arriba a la izquierda y un poco de frente.
        float lx = -0.62f, ly = 0.42f, lz = 0.66f;
        for (int py = 0; py < s; py++) {
            for (int px = 0; px < s; px++) {
                float sx = (px + 0.5f - half) / (half - 1);
                float sy = -(py + 0.5f - half) / (half - 1);
                float d2 = sx * sx + sy * sy;
                float d = (float) Math.sqrt(d2);
                if (d > 1f + 1.5f / half) continue;
                float sz = (float) Math.sqrt(Math.max(0, 1 - Math.min(1, d2)));
                // De pantalla a planeta: la inversa de la rotación (transpuesta).
                float x = rot[0] * sx + rot[3] * sy + rot[6] * sz;
                float y = rot[1] * sx + rot[4] * sy + rot[7] * sz;
                float z = rot[2] * sx + rot[5] * sy + rot[8] * sz;
                double lat = Math.asin(Math.max(-1, Math.min(1, y)));
                double lon = Math.atan2(x, z);
                ti[n] = py * s + px;
                tu[n] = (int) ((lon / (2 * Math.PI) + 1) * TW) % TW;
                tv[n] = Math.max(0, Math.min(TH - 1, (int) ((0.5 - lat / Math.PI) * TH)));
                float lam = sx * lx + sy * ly + sz * lz;
                // Terminador suave y un poco de luz de rebote en el lado oscuro.
                float light = lam > 0 ? 0.16f + 0.98f * (float) Math.pow(lam, 0.85) : 0.16f + 0.1f * lam;
                // Oscurece hacia el borde (como una esfera de verdad).
                light *= 0.72f + 0.28f * sz;
                sh[n] = Math.max(0.05f, light);
                float edge = 1 - sz;
                ri[n] = (float) Math.pow(edge, 2.6) * (0.35f + 0.65f * Math.max(0, lam + 0.3f));
                co[n] = Math.max(0, Math.min(1, (1f - d) * (half - 1) + 0.5f));
                n++;
            }
        }
        idx = java.util.Arrays.copyOf(ti, n);
        baseU = java.util.Arrays.copyOf(tu, n);
        baseV = java.util.Arrays.copyOf(tv, n);
        shade = java.util.Arrays.copyOf(sh, n);
        rim = java.util.Arrays.copyOf(ri, n);
        cover = java.util.Arrays.copyOf(co, n);

        // El punto del anillo que queda más adelante: ahí va "ahora".
        float best = -9;
        float[] o = new float[3];
        for (int k = 0; k < 360; k++) {
            float a = (float) Math.toRadians(k);
            toView((float) Math.cos(a), 0, (float) Math.sin(a), o);
            if (o[2] > best) {
                best = o[2];
                frontAngle = a;
            }
        }
    }

    /** Pinta el planeta en el bitmap con el giro y la atmósfera de este cuadro. */
    private void paintPlanet(float atmo, float pulse) {
        int off = ((int) spinU % TW + TW) % TW;
        int[] tex = texture;
        float ar = ((ICE >> 16) & 255) * atmo, ag = ((ICE >> 8) & 255) * atmo, ab = (ICE & 255) * atmo;
        float boost = 1f + 0.12f * pulse;
        for (int i = 0; i < idx.length; i++) {
            int c = tex[baseV[i] * TW + ((baseU[i] + off) & (TW - 1))];
            float l = shade[i] * boost, rr = rim[i];
            int r = (int) (((c >> 16) & 255) * l + ar * rr);
            int g = (int) (((c >> 8) & 255) * l + ag * rr);
            int b = (int) ((c & 255) * l + ab * rr);
            if (r > 255) r = 255;
            if (g > 255) g = 255;
            if (b > 255) b = 255;
            int a = (int) (255 * cover[i]);
            pixels[idx[i]] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        frame.setPixels(pixels, 0, size, 0, 0, size, size);
    }

    // ------------------------------------------------------------ dedo

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = e.getX();
                downY = e.getY();
                dragging = false;
                return true;
            case MotionEvent.ACTION_MOVE: {
                float x = e.getX();
                if (!dragging && Math.hypot(x - downX, e.getY() - downY) > touchSlop) {
                    dragging = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (dragging) {
                    float k = TW / (float) Math.max(1, getWidth());
                    spinU -= (x - lastX) * k * 1.4f;
                    spin = -(x - lastX) * k * 40f;
                    invalidate();
                }
                lastX = x;
                return true;
            }
            case MotionEvent.ACTION_UP:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                if (!dragging) performClick();
                dragging = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        lastFrame = 0;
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
        lastFrame = 0;
        if (running) postInvalidateOnAnimation();
    }

    private static float ease(float v, float target, float dt, float speed) {
        return v + (target - v) * Math.min(1f, dt * speed);
    }

    // ------------------------------------------------------------ dibujo

    private final float[] pa = new float[3], pb = new float[3];
    private float pulse;
    private int lastMood;

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 0 : Math.min(0.05f, (now - lastFrame) / 1000f);
        lastFrame = now;
        float t = now / 1000f;

        int mood = active ? AssistantService.mood : 0;
        level = ease(level, active ? 1 : 0, dt, 3);
        listen = ease(listen, mood == 1 ? 1 : 0, dt, 6);
        think = ease(think, mood == 2 ? 1 : 0, dt, 5);
        float word = Math.max(0, 1 - (now - AssistantService.wordAt) / 260f);
        speak = ease(speak, mood == 3 ? word : 0, dt, 14);
        voice = ease(voice, mood == 1 ? AssistantService.voiceLevel : 0, dt, 10);

        if (!dragging) {
            spinU += dt * (3.5f + 4f * level + 22f * think) + spin * dt;
            spin *= (float) Math.pow(0.12, dt);
        }
        moon += dt * (0.35f + 3.2f * think);

        // Un pulso de luz justo cuando empieza a hablar.
        if (mood == 3 && lastMood != 3) pulse = 1f;
        lastMood = mood;
        pulse = Math.max(0f, pulse - dt * 1.6f);

        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float half = Math.min(cx, cy);
        if (half <= 0) return;
        // Respira mientras te escucha: crece un poco al ritmo lento y con tu voz.
        float breath = 1f + listen * (0.022f * (float) Math.sin(t * 2.4f) + 0.03f * voice) + 0.015f * pulse;
        float rad = half * (core ? 0.40f : 0.44f) * breath;
        int want = Math.max(96, Math.min(300, (int) (rad * 2 / Math.max(1f, dp * 0.55f))));
        if (frame == null || Math.abs(want - size) > 8) prepare(want);

        // Halo: respira solo, sube al escuchar con tu voz y al hablar.
        float halo = 0.35f + 0.25f * level + 0.5f * listen * (0.3f + voice) + 0.45f * speak
                + 0.06f * (float) Math.sin(t * 1.3f);
        // Un solo degradado, escalado y con transparencia: no crea objetos en cada cuadro.
        if (haloShader == null) {
            haloShader = new RadialGradient(0, 0, 1f, new int[]{alpha(ICE, 255), alpha(ICE, 79), 0},
                    new float[]{0.42f, 0.62f, 1f}, Shader.TileMode.CLAMP);
            glow.setShader(haloShader);
        }
        float hr = rad * (1.9f + 0.25f * listen * voice);
        haloMatrix.setScale(hr, hr);
        haloMatrix.postTranslate(cx, cy);
        haloShader.setLocalMatrix(haloMatrix);
        glow.setShader(haloShader);
        glow.setAlpha(Math.max(0, Math.min(255, (int) (90 * halo))));
        c.drawCircle(cx, cy, rad * 2.2f, glow);
        glow.setAlpha(255);

        // Ondas cuando te escucha.
        if (listen > 0.05f) {
            line.setStrokeWidth(1.2f * dp);
            for (int k = 0; k < 3; k++) {
                float p = (t * 0.55f + k / 3f) % 1f;
                line.setColor(alpha(ICE, (int) (120 * (1 - p) * listen)));
                c.drawCircle(cx, cy, rad * (1.05f + 0.9f * p), line);
            }
        }

        // Parte de atrás de los anillos (queda tapada por el planeta).
        if (core) drawCore(c, cx, cy, rad, t, dt);
        else drawRings(c, cx, cy, rad, t, false);

        // El planeta.
        float atmo = 0.55f + 0.35f * level + 0.6f * listen * (0.4f + voice) + 0.5f * speak;
        paintPlanet(atmo, speak);
        dst.set(cx - rad, cy - rad, cx + rad, cy + rad);
        c.drawBitmap(frame, null, dst, paint);

        // Parte de adelante.
        if (core) {
            // Borde fino y claro justo donde el planeta toca el anillo.
            line.setStrokeWidth(1.4f * dp);
            line.setColor(alpha(0xC8FAFF, (int) (110 + 120 * level)));
            c.drawCircle(cx, cy, rad * 1.02f, line);
        } else drawRings(c, cx, cy, rad, t, true);

        // El pulso: un anillo de luz que sale del planeta y se apaga.
        if (pulse > 0.01f) {
            float p = 1f - pulse;
            line.setStrokeWidth((1f + 2.2f * pulse) * dp);
            line.setColor(alpha(0xE6FDFF, (int) (210 * pulse * pulse)));
            c.drawCircle(cx, cy, rad * (1.04f + 0.85f * p), line);
            glow.setAlpha((int) (70 * pulse));
            c.drawCircle(cx, cy, rad * (1.15f + 0.4f * p), glow);
            glow.setAlpha(255);
        }

        boolean lively = dragging || Math.abs(spin) > 0.4f || pulse > 0.01f
                || listen > 0.02f || think > 0.02f || speak > 0.02f || Math.abs(level - (active ? 1 : 0)) > 0.02f;
        if (running) Frames.next(this, lively);
    }

    /**
     * El núcleo: un anillo grueso que brilla, una corona de rayitas que bailan con la voz
     * (escuchando, con tu volumen; hablando, con cada palabra; pensando, una luz que da
     * vueltas) y arcos finos afuera que giran lento.
     */
    private void drawCore(Canvas c, float cx, float cy, float rad, float t, float dt) {
        float energy = 0.35f + 0.65f * level;
        // Anillo grueso con brillo: un degradado radial que vale solo entre 0.98 y 1.45 del radio.
        if (ringShader == null) {
            ringShader = new RadialGradient(0, 0, 1f,
                    new int[]{0, alpha(ICE, 255), alpha(0x7FF0F8, 235), alpha(ICE, 150), alpha(ICE, 40), 0},
                    new float[]{0.66f, 0.71f, 0.76f, 0.83f, 0.9f, 1f}, Shader.TileMode.CLAMP);
            ring.setShader(ringShader);
        }
        float pulse = 0.5f * listen * voice + 0.35f * speak;
        float rr = rad * (1.45f + 0.06f * pulse);
        ringMatrix.setScale(rr, rr);
        ringMatrix.postTranslate(cx, cy);
        ringShader.setLocalMatrix(ringMatrix);
        ring.setAlpha((int) Math.min(255, 255 * (0.45f + 0.45f * energy + 0.3f * pulse)));
        c.drawCircle(cx, cy, rr, ring);

        // Corona de rayitas.
        int n = 96;
        float r0 = rad * 1.56f;
        float amp = 0.05f + 0.42f * listen * (0.25f + voice) + 0.5f * speak + 0.08f * think;
        float head = (t * 2.4f) % (float) (2 * Math.PI);
        line.setStrokeWidth(Math.max(1.2f, 2.1f * dp));
        for (int i = 0; i < n; i++) {
            float a = (float) (i * 2 * Math.PI / n) - (float) Math.PI / 2;
            float wave = 0.5f + 0.5f * (float) (Math.sin(i * 0.83 + t * 5.3) * Math.sin(i * 0.31 - t * 2.7));
            float calm = 0.5f + 0.5f * (float) Math.sin(i * 0.26 + t * 0.9);
            float len = rad * (0.07f + 0.05f * calm + amp * 0.34f * wave);
            // Pensando: una luz que recorre la corona.
            float d = Math.abs(((a - head) % (float) (2 * Math.PI) + 3 * (float) Math.PI) % (float) (2 * Math.PI) - (float) Math.PI);
            float lit = think * Math.max(0, 1 - d / 0.9f);
            int al = (int) (70 + 120 * energy + 60 * amp * wave + 120 * lit);
            line.setColor(alpha(lit > 0.3f ? 0xC8FAFF : ICE, al));
            float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
            c.drawLine(cx + ca * r0, cy + sa * r0, cx + ca * (r0 + len), cy + sa * (r0 + len), line);
        }

        // Círculo fino de afuera y tres arcos que giran.
        sweep += dt * (8f + 30f * think);
        line.setStrokeWidth(1f * dp);
        line.setColor(alpha(ICE, (int) (40 + 40 * energy)));
        c.drawCircle(cx, cy, rad * 2.02f, line);
        float ar = rad * 2.16f;
        arc.set(cx - ar, cy - ar, cx + ar, cy + ar);
        line.setStrokeWidth(2f * dp);
        line.setColor(alpha(ICE, (int) (60 + 90 * energy)));
        for (int k = 0; k < 3; k++) c.drawArc(arc, sweep + k * 120, 34, false, line);
        line.setStrokeWidth(1f * dp);
        line.setColor(alpha(ICE, (int) (30 + 40 * energy)));
        for (int k = 0; k < 3; k++) c.drawArc(arc, -sweep * 0.6f + k * 120 + 60, 14, false, line);
    }

    /** Anillo fino, la luna y el anillo del pronóstico. Primero lo de atrás, después lo de adelante. */
    private void drawRings(Canvas c, float cx, float cy, float rad, float t, boolean front) {
        // Anillo fino del planeta.
        line.setStrokeWidth(1f * dp);
        drawEllipse(c, cx, cy, rad, 1.32f, front, alpha(0xEFE3CC, 64));
        drawEllipse(c, cx, cy, rad, 1.40f, front, alpha(0xEFE3CC, 36));

        // La luna. Al pensar deja una estela.
        int trail = think > 0.05f ? 14 : 1;
        for (int k = trail - 1; k >= 0; k--) {
            float a = moon - k * 0.07f;
            toView(1.62f * (float) Math.cos(a), 0.05f, 1.62f * (float) Math.sin(a), pa);
            if ((pa[2] >= 0) != front) continue;
            float fade = 1f - k / (float) trail;
            float r = (k == 0 ? 3.2f : 2.2f * fade) * dp * (0.8f + 0.2f * pa[2]);
            line.setStyle(Paint.Style.FILL);
            line.setColor(alpha(k == 0 ? 0xF4F1EA : ICE, (int) ((front ? 255 : 150) * fade)));
            c.drawCircle(cx + pa[0] * rad, cy + pa[1] * rad, r, line);
            line.setStyle(Paint.Style.STROKE);
        }

        if (temps != null && temps.length > 1) drawForecast(c, cx, cy, rad, front);
    }

    private void drawEllipse(Canvas c, float cx, float cy, float rad, float k, boolean front, int color) {
        line.setColor(color);
        int steps = 72;
        for (int i = 0; i < steps; i++) {
            float a0 = (float) (i * 2 * Math.PI / steps), a1 = (float) ((i + 1) * 2 * Math.PI / steps);
            toView(k * (float) Math.cos(a0), 0, k * (float) Math.sin(a0), pa);
            toView(k * (float) Math.cos(a1), 0, k * (float) Math.sin(a1), pb);
            if ((pa[2] + pb[2] >= 0) != front) continue;
            c.drawLine(cx + pa[0] * rad, cy + pa[1] * rad, cx + pb[0] * rad, cy + pb[1] * rad, line);
        }
    }

    /** Una barra por hora sobre el anillo exterior; "ahora" queda justo adelante. */
    private void drawForecast(Canvas c, float cx, float cy, float rad, boolean front) {
        int n = Math.min(24, temps.length);
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        int hiAt = 0, loAt = 0;
        for (int i = 0; i < n; i++) {
            if (temps[i] < lo) { lo = temps[i]; loAt = i; }
            if (temps[i] > hi) { hi = temps[i]; hiAt = i; }
        }
        float span = Math.max(4f, hi - lo);
        float k = 2.0f;
        if (!front) labels.clear();
        nc = 0;
        for (int i = 0; i < n; i++) {
            float a = frontAngle - i * (float) (2 * Math.PI / 24);
            float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
            toView(k * ca, 0, k * sa, pa);
            if ((pa[2] >= 0) != front) continue;
            float depth = 0.55f + 0.45f * (pa[2] + 1) / 2f;
            float warm = (temps[i] - lo) / span;
            float h = (0.08f + 0.28f * warm) * rad * depth;
            float x = cx + pa[0] * rad, y = cy + pa[1] * rad;
            int col = mix(ICE, AMBER, warm);
            int al = (int) ((i == 0 ? 255 : 200) * depth);
            line.setStrokeWidth((i == 0 ? 3.2f : 2.4f) * dp * depth);
            line.setColor(alpha(col, al));
            c.drawLine(x, y, x, y - h, line);
            // Base del anillo.
            line.setStyle(Paint.Style.FILL);
            line.setColor(alpha(0xDDF4FF, (int) (90 * depth)));
            c.drawCircle(x, y, 1.1f * dp, line);
            // Lluvia: una gota azul debajo, más llena si es más probable.
            if (rain != null && i < rain.length && rain[i] >= 30) {
                line.setColor(alpha(0x4FA8FF, (int) (al * Math.min(1f, rain[i] / 80f))));
                c.drawCircle(x, y + 5 * dp * depth, (1.4f + rain[i] / 40f) * dp * depth, line);
            }
            line.setStyle(Paint.Style.STROKE);

            boolean mark = i == 0 || i == hiAt || i == loAt
                    || (i % 6 == 0 && Math.abs(i - hiAt) > 2 && Math.abs(i - loAt) > 2 && i > 2);
            // Lo de atrás se rotula solo si no lo tapa el planeta.
            boolean seen = front || Math.hypot(pa[0], pa[1]) > 1.08f;
            if (front && mark || !front && seen && (i == hiAt || i == loAt)) {
                // Ahora, máxima y mínima primero; el resto solo si cabe.
                int pri = i == 0 ? 0 : (i == hiAt || i == loAt) ? 1 : 2;
                cand[nc++] = new float[]{pri, i, x, y, h, depth, col};
            }
        }
        java.util.Arrays.sort(cand, 0, nc, (p, q) -> Float.compare(p[0], q[0]));
        for (int j = 0; j < nc; j++) {
            float[] v = cand[j];
            int i = (int) v[1];
            float x = v[2], y = v[3], h = v[4], depth = v[5];
            int col = (int) v[6];
            String deg = Math.round(temps[i]) + "°";
            String hour = i == 0 ? "AHORA" : String.format(Locale.US, "%02d", (firstHour + i) % 24);
            float w = Math.max(text.measureText(deg), text.measureText(hour)) / 2 + 3 * dp;
            RectF top = new RectF(x - w, y - h - 4 * dp - text.getTextSize(), x + w, y - h);
            RectF bot = new RectF(x - w, y + 15 * dp * depth - text.getTextSize(), x + w, y + 18 * dp * depth);
            if (i != 0 && (!free(top) || !free(bot))) continue;
            labels.add(top);
            labels.add(bot);
            text.setColor(alpha(i == 0 ? 0xFFFFFF : col, (int) (230 * depth)));
            c.drawText(deg, x, y - h - 4 * dp, text);
            text.setColor(alpha(0x8FB3C2, (int) (200 * depth)));
            c.drawText(hour, x, y + 15 * dp * depth, text);
        }
    }

    private final java.util.ArrayList<RectF> labels = new java.util.ArrayList<>();
    private final float[][] cand = new float[24][];
    private int nc;

    private boolean free(RectF r) {
        for (RectF o : labels) if (RectF.intersects(o, r)) return false;
        return true;
    }

    private static int alpha(int rgb, int a) {
        return (Math.max(0, Math.min(255, a)) << 24) | (rgb & 0xFFFFFF);
    }

    /** La hora actual, para quien arma el pronóstico. */
    static int currentHour() {
        return Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
    }
}
