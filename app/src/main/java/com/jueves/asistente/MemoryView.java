package com.jueves.asistente;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * La red neuronal de lo que Jueves sabe de ti, en 3D. Al centro está el núcleo de Jueves;
 * alrededor, una neurona por tema (tú, gustos, tu gente, fechas, lugares, otros), y pegados
 * a cada tema, los recuerdos como neuronas chicas. Por las sinapsis viajan señales de luz.
 * Se gira con el dedo y se acerca con dos dedos. Tocar un tema lo destaca; tocar un recuerdo lo elige;
 * tocar el vacío vuelve a la vista completa.
 */
public class MemoryView extends Orbit3D {

    interface Listener {
        void onPick(Memory.Fact f);

        /** Se tocó un tema (o null: se soltó el tema y se ve todo). */
        void onTopic(String branch);
    }

    private static final int ICE = 0x27DDEE, AMBER = 0xF2B35B, DEEP = 0x050F18;
    static final int[] TOPIC_COLORS = {0x27DDEE, 0xF2B35B, 0xF28DB5, 0x3EE08F, 0xA9A1FF, 0x7E96A3};

    private final Path path = new Path();
    private final RectF box = new RectF();
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<Memory.Fact> facts = new ArrayList<>();
    private Memory.Fact selected;
    private String topic;              // tema destacado, o null
    private Listener listener;
    private final List<float[]> drawn = new ArrayList<>();   // {x, y, índice (>=0 recuerdo, <0 tema -1-k), radio}
    private final List<Node> nodes = new ArrayList<>();
    private final List<Node[]> links = new ArrayList<>();
    private final float[][] dust = new float[70][3];
    private float grow = 0;
    // etiquetas: se juntan en cada cuadro y se ponen al final, de la más importante a la menos, sin encimarse
    private final List<Object[]> pending = new ArrayList<>();   // {texto, x, y, color, alpha, strong, prioridad}
    private final List<RectF> placed = new ArrayList<>();
    private float focusX, focusY, focusZ, goalX, goalY, goalZ;

    static final class Node {
        float x, y, z;
        int color, index = -1, topicIndex;
        String label, branch;
        int count;
        boolean isTopic, core;
        float sx, sy, sd;
        boolean visible;
    }

    private final Node core = new Node();

    public MemoryView(Context c) {
        this(c, null);
    }

    public MemoryView(Context c, AttributeSet a) {
        super(c, a);
        pitch = 0.32f;
        minPitch = -0.9f;
        maxPitch = 1.2f;
        zoom = goalZoom = 3.9f;
        minZoom = 2.2f;
        maxZoom = 8f;
        centerY = 0.37f;
        autoSpin = 0.1f;
        setBackgroundColors(0xFF061019, 0xFF02060A);
        core.core = true;
        core.color = ICE;
        core.label = "Jueves";
        // polvo de fondo: puntos quietos en una esfera grande, como el orbe de Jueves
        java.util.Random r = new java.util.Random(7);
        for (float[] d : dust) {
            double u = r.nextDouble() * 2 - 1, th = r.nextDouble() * Math.PI * 2;
            double rad = 2.4 + r.nextDouble() * 1.6, s = Math.sqrt(1 - u * u);
            d[0] = (float) (s * Math.cos(th) * rad);
            d[1] = (float) (u * rad);
            d[2] = (float) (s * Math.sin(th) * rad);
        }
    }

    void setListener(Listener l) {
        listener = l;
    }

    // ------------------------------------------------------------ luces vivas

    // lo último que dijo Jueves (lo avisa la voz): sus líneas se encienden siguiendo la frase
    private static volatile String heard = "";
    private static volatile long heardAt;
    private long heardSeen;
    private final java.util.Set<Integer> lit = new java.util.HashSet<>();
    private long litAt;
    // recuerdos que acaban de nacer: su conexión brilla un momento
    private final java.util.Map<String, Long> born = new java.util.HashMap<>();
    private boolean firstLoad = true;

    static void said(String text) {
        if (text == null) return;
        heard = text;
        heardAt = android.os.SystemClock.uptimeMillis();
    }

    private static String key(Memory.Fact f) {
        return f.label + "\u0000" + f.value;
    }

    /** Qué recuerdos nombra la frase (por sus palabras de 4 letras o más, o el dato entero). */
    static java.util.Set<Integer> mentioned(List<Memory.Fact> facts, String text) {
        java.util.Set<Integer> out = new java.util.HashSet<>();
        String said = " " + TextTools.norm(text) + " ";
        if (said.trim().isEmpty()) return out;
        for (int i = 0; i < facts.size(); i++) {
            Memory.Fact f = facts.get(i);
            String v = TextTools.norm(f.value);
            if (v.length() >= 3 && said.contains(" " + v + " ")) {
                out.add(i);
                continue;
            }
            for (String w : v.split("[^a-z0-9ñ]+")) {
                if (w.length() >= 4 && said.contains(" " + w + " ")) {
                    out.add(i);
                    break;
                }
            }
        }
        return out;
    }

    /** 0..1: cuánto brilla el camino de un recuerdo nombrado (sube rápido y se apaga en 3 s). */
    private float litLevel(long now) {
        long a = now - litAt;
        if (lit.isEmpty() || a > 3200) return 0;
        if (a < 220) return a / 220f;
        return 1 - (a - 220) / 2980f;
    }

    void setFacts(List<Memory.Fact> list) {
        long now = android.os.SystemClock.uptimeMillis();
        java.util.Set<String> before = new java.util.HashSet<>();
        for (Memory.Fact f : facts) before.add(key(f));
        for (Memory.Fact f : list) if (!firstLoad && !before.contains(key(f))) born.put(key(f), now);
        firstLoad = false;
        facts = new ArrayList<>(list);
        lit.clear();
        if (selected != null) {
            boolean still = false;
            for (Memory.Fact f : facts) if (f.label.equals(selected.label) && f.value.equals(selected.value)) still = true;
            if (!still) selected = null;
        }
        build();
        grow = 0;
    }

    /** Destaca un tema (o null para ver todo) y lleva la cámara hacia él. */
    void focusTopic(String branch) {
        topic = branch;
        goalX = goalY = goalZ = 0;
        if (branch != null) {
            for (Node n : nodes) {
                if (n.isTopic && n.branch.equals(branch)) {
                    // el centro del tema y sus recuerdos (un poco hacia afuera del núcleo)
                    goalX = n.x * 1.18f;
                    goalY = n.y;
                    goalZ = n.z * 1.18f;
                }
            }
            goalZoom = Math.max(minZoom, 2.9f);
        } else {
            goalZoom = 3.9f;
        }
    }

    String focusedTopic() {
        return topic;
    }

    /** Neuronas = recuerdos guardados. */
    int neurons() {
        return facts.size();
    }

    /** Sinapsis = conexiones que se dibujan (núcleo con temas, temas con recuerdos y recuerdos vecinos). */
    int synapses() {
        return links.size();
    }

    /** Temas con al menos un recuerdo. */
    int topicsUsed() {
        int n = 0;
        for (Node t : nodes) if (t.isTopic && t.count > 0) n++;
        return n;
    }

    static int topicColor(String branch) {
        for (int k = 0; k < Memory.BRANCHES.length; k++) if (Memory.BRANCHES[k].equals(branch)) return TOPIC_COLORS[k];
        return TOPIC_COLORS[TOPIC_COLORS.length - 1];
    }

    private void build() {
        nodes.clear();
        links.clear();
        Memory.Fact name = null;
        for (Memory.Fact f : facts) if (f.label.equals("Nombre")) name = f;
        core.label = "Jueves";
        int nt = Memory.BRANCHES.length;
        for (int k = 0; k < nt; k++) {
            String b = Memory.BRANCHES[k];
            Node t = new Node();
            t.isTopic = true;
            t.branch = b;
            t.topicIndex = k;
            t.color = TOPIC_COLORS[k];
            for (Memory.Fact f : facts) if (f.branch.equals(b)) t.count++;
            t.label = Memory.branchName(b);
            if (Memory.YO.equals(b) && name != null) t.label = name.value;
            // los temas en un anillo inclinado, alternando arriba y abajo: se ve como una red, no como un plato
            double ang = k * 2 * Math.PI / nt + 0.35;
            t.x = (float) Math.sin(ang) * 1.15f;
            t.z = (float) Math.cos(ang) * 1.15f;
            t.y = (k % 2 == 0 ? 0.32f : -0.28f);
            nodes.add(t);
            links.add(new Node[]{core, t});

            List<Integer> mine = new ArrayList<>();
            for (int i = 0; i < facts.size(); i++) if (facts.get(i).branch.equals(b)) mine.add(i);
            Collections.reverse(mine);     // lo más nuevo, primero
            int n = Math.min(mine.size(), 14);
            Node prev = null, first = null;
            // recuerdos sobre una media esfera que mira hacia afuera del núcleo
            float ox = t.x / 1.15f, oz = t.z / 1.15f;
            for (int i = 0; i < n; i++) {
                Node m = new Node();
                m.index = mine.get(i);
                m.branch = b;
                m.color = t.color;
                m.topicIndex = k;
                Memory.Fact f = facts.get(m.index);
                m.label = f.value.length() > 22 ? f.value.substring(0, 21) + "…" : f.value;
                double golden = Math.PI * (3 - Math.sqrt(5));
                double yy = n == 1 ? 0 : 1 - 2.0 * (i + 0.5) / n;
                double rr = Math.sqrt(Math.max(0, 1 - yy * yy));
                double th = golden * i;
                float lx = (float) (Math.cos(th) * rr), lz = (float) (Math.sin(th) * rr), ly = (float) yy;
                // empuja hacia afuera, para que no se crucen con el núcleo
                float out = 0.55f + 0.18f * (i % 3) / 2f;
                float radius = 0.42f + 0.04f * Math.min(n, 10);
                m.x = t.x + (lx * 0.6f + ox * out) * radius;
                m.y = t.y + ly * radius * 0.8f;
                m.z = t.z + (lz * 0.6f + oz * out) * radius;
                nodes.add(m);
                links.add(new Node[]{t, m});
                if (prev != null && i % 2 == 1) links.add(new Node[]{prev, m});
                if (first == null) first = m;
                prev = m;
            }
            if (n >= 4) links.add(new Node[]{prev, first});
        }
        // los temas vecinos también se tocan (una red, no una estrella)
        for (int k = 0; k < nt; k++) {
            Node a = null, b = null;
            for (Node x : nodes) {
                if (x.isTopic && x.topicIndex == k) a = x;
                if (x.isTopic && x.topicIndex == (k + 1) % nt) b = x;
            }
            if (a != null && b != null && (a.count > 0 && b.count > 0)) links.add(new Node[]{a, b});
        }
    }

    private boolean put(Node n, float g) {
        float x = n.core ? 0 : n.x * g, y = n.core ? 0 : n.y * g, z = n.core ? 0 : n.z * g;
        n.visible = project(x - focusX, y - focusY, z - focusZ);
        n.sx = sx;
        n.sy = sy;
        n.sd = sd;
        return n.visible;
    }

    private float dim(Node n) {
        if (topic == null || n.core) return 1;
        return topic.equals(n.branch) ? 1 : 0.22f;
    }

    @Override
    protected void draw3D(Canvas c, float t, float dt) {
        if (nodes.isEmpty()) build();
        grow = Math.min(1, grow + dt * 1.2f);
        float g = 1 - (1 - grow) * (1 - grow) * (1 - grow);
        float k = Math.min(1, dt * 4);
        focusX += (goalX - focusX) * k;
        focusY += (goalY - focusY) * k;
        focusZ += (goalZ - focusZ) * k;
        drawn.clear();
        pending.clear();

        // polvo
        for (float[] d : dust) {
            if (!project(d[0] - focusX, d[1] - focusY, d[2] - focusZ)) continue;
            float near = nearness(sd);
            fill.setShader(null);
            fill.setColor(Orbit3D.argb(ICE, 0.08f + 0.22f * near));
            c.drawCircle(sx, sy, (0.8f + 1.2f * near) * dp, fill);
        }

        put(core, g);
        for (Node n : nodes) put(n, g);

        // lo que acaba de decir Jueves enciende sus caminos
        long now = android.os.SystemClock.uptimeMillis();
        if (heardAt != heardSeen) {
            heardSeen = heardAt;
            if (now - heardAt < 4000) {
                lit.clear();
                lit.addAll(mentioned(facts, heard));
                litAt = now;
            }
        }
        float shine = litLevel(now);
        java.util.Set<String> litBranches = new java.util.HashSet<>();
        if (shine > 0) for (int i : lit) if (i < facts.size()) litBranches.add(facts.get(i).branch);

        // sinapsis y señales
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < links.size(); i++) {
            Node a = links.get(i)[0], b = links.get(i)[1];
            if (!a.visible || !b.visible) continue;
            float near = nearness((a.sd + b.sd) / 2);
            float d = Math.min(dim(a), dim(b));
            boolean main = a.core;
            boolean side = a.isTopic && b.isTopic;
            int col = main ? b.color : b.color;
            path.reset();
            path.moveTo(a.sx, a.sy);
            float mx = (a.sx + b.sx) / 2, my = (a.sy + b.sy) / 2 - (main ? 6 : 3) * dp;
            path.quadTo(mx, my, b.sx, b.sy);
            stroke.setStrokeWidth((main ? 1.8f : side ? 0.8f : 1.1f) * dp);
            stroke.setColor(Orbit3D.argb(col, d * (side ? 0.16f : (main ? 0.35f : 0.22f) + 0.3f * near)));
            c.drawPath(path, stroke);
            // camino encendido: núcleo → tema → recuerdo que nombró
            float on = 0;
            if (shine > 0 && !side) {
                if (main && litBranches.contains(b.branch)) on = shine;
                else if (b.index >= 0 && lit.contains(b.index)) on = shine;
            }
            // conexión nueva: un brillo corto cuando nace el recuerdo
            if (b.index >= 0 && b.index < facts.size()) {
                Long at = born.get(key(facts.get(b.index)));
                if (at != null) {
                    float age = (now - at) / 1400f;
                    if (age >= 1) born.remove(key(facts.get(b.index)));
                    else on = Math.max(on, (1 - age) * (1 - age));
                }
            }
            if (on > 0.01f) {
                stroke.setStrokeWidth((main ? 3.2f : 2.4f) * dp);
                stroke.setColor(Orbit3D.argb(col, d * 0.55f * on));
                c.drawPath(path, stroke);
                stroke.setStrokeWidth(1.1f * dp);
                stroke.setColor(Orbit3D.argb(0xFFFFFF, d * 0.75f * on));
                c.drawPath(path, stroke);
            }
            // la señal: un punto de luz que viaja del centro hacia afuera
            if (!side && grow >= 1) {
                float speed = main ? 0.45f : 0.6f;
                float p = (t * speed + i * 0.37f) % 1f;
                float u = 1 - p;
                float px = u * u * a.sx + 2 * u * p * mx + p * p * b.sx;
                float py = u * u * a.sy + 2 * u * p * my + p * p * b.sy;
                float fade = (float) Math.sin(Math.PI * p);
                glow.setShader(new RadialGradient(px, py, 7 * dp, Orbit3D.argb(col, d * 0.7f * fade), 0,
                        Shader.TileMode.CLAMP));
                c.drawCircle(px, py, 7 * dp, glow);
                fill.setShader(null);
                fill.setColor(Orbit3D.argb(0xFFFFFF, d * 0.9f * fade));
                c.drawCircle(px, py, 1.4f * dp, fill);
            }
        }

        // neuronas, del fondo hacia adelante
        List<Node> order = new ArrayList<>(nodes);
        Collections.sort(order, (p, q) -> Float.compare(q.sd, p.sd));
        for (Node n : order) {
            if (!n.visible) continue;
            float near = nearness(n.sd);
            float d = dim(n);
            if (n.isTopic) drawTopic(c, n, t, near, d);
            else drawMemory(c, n, t, near, d);
        }

        drawCore(c, t);
        placeLabels(c);

    }

    private void drawCore(Canvas c, float t) {
        if (!core.visible) return;
        float x = core.sx, y = core.sy;
        float pulse = 0.5f + 0.5f * (float) Math.sin(t * 2.2f);
        glow.setShader(new RadialGradient(x, y, 46 * dp, Orbit3D.argb(ICE, 0.32f + 0.12f * pulse), 0,
                Shader.TileMode.CLAMP));
        c.drawCircle(x, y, 46 * dp, glow);
        // dos anillos que giran en sentido contrario: el sello de Jueves
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.6f * dp);
        stroke.setColor(Orbit3D.argb(ICE, 0.75f));
        box.set(x - 20 * dp, y - 20 * dp, x + 20 * dp, y + 20 * dp);
        float a1 = (t * 70) % 360;
        c.drawArc(box, a1, 110, false, stroke);
        c.drawArc(box, a1 + 180, 110, false, stroke);
        stroke.setColor(Orbit3D.argb(AMBER, 0.7f));
        stroke.setStrokeWidth(1.2f * dp);
        box.set(x - 26 * dp, y - 26 * dp, x + 26 * dp, y + 26 * dp);
        float a2 = (360 - (t * 45) % 360);
        c.drawArc(box, a2, 60, false, stroke);
        c.drawArc(box, a2 + 120, 60, false, stroke);
        c.drawArc(box, a2 + 240, 60, false, stroke);
        fill.setShader(null);
        fill.setColor(0xFFE6FBFF);
        c.drawCircle(x, y, (8 + 1.5f * pulse) * dp, fill);
        label("JUEVES", x, y + 46 * dp, ICE, 1, true, 10);
    }

    private void drawTopic(Canvas c, Node n, float t, float near, float d) {
        float r = (13 + 4 * near) * dp;
        boolean on = topic != null && topic.equals(n.branch);
        glow.setShader(new RadialGradient(n.sx, n.sy, r * 2.6f, Orbit3D.argb(n.color, d * (on ? 0.5f : 0.25f + 0.15f * near)), 0,
                Shader.TileMode.CLAMP));
        c.drawCircle(n.sx, n.sy, r * 2.6f, glow);
        fill.setShader(null);
        fill.setColor(Orbit3D.argb(DEEP, 0.95f));
        c.drawCircle(n.sx, n.sy, r, fill);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(2 * dp);
        stroke.setColor(Orbit3D.argb(n.color, d * (n.count > 0 ? 1 : 0.55f)));
        c.drawCircle(n.sx, n.sy, r, stroke);
        // órbita punteada alrededor del tema
        stroke.setStrokeWidth(1 * dp);
        stroke.setColor(Orbit3D.argb(n.color, d * 0.45f));
        box.set(n.sx - r - 5 * dp, n.sy - r - 5 * dp, n.sx + r + 5 * dp, n.sy + r + 5 * dp);
        float spin = (t * 40 + n.topicIndex * 50) % 360;
        for (int i = 0; i < 6; i++) c.drawArc(box, spin + i * 60, 22, false, stroke);
        // el número de recuerdos, adentro
        text.setTextSize(12 * dp);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
        text.setColor(Orbit3D.argb(n.color, d));
        c.drawText(String.valueOf(n.count), n.sx, n.sy + 4.5f * dp, text);
        text.setFakeBoldText(false);
        label(n.label.toUpperCase(java.util.Locale.ROOT), n.sx, n.sy + r + 20 * dp, n.color, d, true,
                5 + d + near + (topic != null && topic.equals(n.branch) ? 3 : 0));
        drawn.add(new float[]{n.sx, n.sy, -1 - n.topicIndex, r});
    }

    private void drawMemory(Canvas c, Node n, float t, float near, float d) {
        boolean sel = selected != null && n.index >= 0 && n.index < facts.size() && facts.get(n.index) == selected;
        float beat = 0.5f + 0.5f * (float) Math.sin(t * 3 + n.index);
        float r = (4.5f + 2.5f * near) * dp;
        glow.setShader(new RadialGradient(n.sx, n.sy, r * 3.4f,
                Orbit3D.argb(n.color, d * (sel ? 0.6f : (0.18f + 0.22f * near) * (0.7f + 0.3f * beat))), 0, Shader.TileMode.CLAMP));
        c.drawCircle(n.sx, n.sy, r * 3.4f, glow);
        fill.setShader(null);
        fill.setColor(Orbit3D.argb(n.color, d * (0.55f + 0.45f * near)));
        c.drawCircle(n.sx, n.sy, r, fill);
        fill.setColor(Orbit3D.argb(0xFFFFFF, d * 0.7f));
        c.drawCircle(n.sx, n.sy, r * 0.35f, fill);
        if (sel) {
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(2 * dp);
            stroke.setColor(0xFFFFFFFF);
            c.drawCircle(n.sx, n.sy, r + 5 * dp, stroke);
        }
        boolean show = sel || (topic != null && topic.equals(n.branch)) || (topic == null && near > 0.55f);
        if (show) label(n.label, n.sx, n.sy - r - 8 * dp, 0xC9D6DE, d * (0.5f + 0.5f * near), false,
                (sel ? 9 : 0) + near);
        drawn.add(new float[]{n.sx, n.sy, n.index, r});
    }

    private void label(String s, float x, float y, int color, float alpha, boolean strong, float priority) {
        pending.add(new Object[]{s, x, y, color, alpha, strong, priority});
    }

    private void placeLabels(Canvas c) {
        Collections.sort(pending, (p, q) -> Float.compare((float) q[6], (float) p[6]));
        placed.clear();
        for (Object[] l : pending) {
            String s = (String) l[0];
            float x = (float) l[1], y = (float) l[2];
            boolean strong = (boolean) l[5];
            text.setTextSize((strong ? 10.5f : 12) * dp);
            text.setLetterSpacing(strong ? 0.12f : 0);
            float w = text.measureText(s);
            // que no se corte en los bordes de la pantalla
            float half = w / 2 + 8 * dp;
            x = Math.max(half + 4 * dp, Math.min(getWidth() - half - 4 * dp, x));
            RectF r = new RectF(x - half, y - 13 * dp, x + half, y + 6 * dp);
            boolean free = true;
            for (RectF o : placed) if (RectF.intersects(o, r)) { free = false; break; }
            if (!free) continue;
            placed.add(r);
            drawLabel(c, s, x, y, (int) l[3], (float) l[4], strong);
        }
        text.setLetterSpacing(0);
    }

    private void drawLabel(Canvas c, String s, float x, float y, int color, float alpha, boolean strong) {
        text.setTextSize((strong ? 10.5f : 12) * dp);
        text.setTextAlign(Paint.Align.CENTER);
        text.setLetterSpacing(strong ? 0.12f : 0);
        float w = text.measureText(s);
        box.set(x - w / 2 - 8 * dp, y - 13 * dp, x + w / 2 + 8 * dp, y + 6 * dp);
        fill.setShader(null);
        fill.setColor(Orbit3D.argb(DEEP, Math.min(0.9f, alpha)));
        c.drawRoundRect(box, 9 * dp, 9 * dp, fill);
        text.setColor(Orbit3D.argb(strong ? color : 0xE6F4F7, alpha));
        c.drawText(s, x, y, text);
        text.setLetterSpacing(0);
    }

    private boolean inTopic(int id) {
        if (id < 0) return Memory.BRANCHES[-1 - id].equals(topic);
        return id < facts.size() && facts.get(id).branch.equals(topic);
    }

    @Override
    protected void onTap(float x, float y) {
        int pick = Integer.MIN_VALUE;
        // 1) si el dedo cae dentro de una neurona, gana la de más adelante (la que se dibujó al final);
        //    con un tema destacado, sus recuerdos ganan a los de otros temas
        for (int pass = 0; pass < 2 && pick == Integer.MIN_VALUE; pass++) {
            for (int i = drawn.size() - 1; i >= 0; i--) {
                float[] d = drawn.get(i);
                if (pass == 0 && topic != null && !inTopic((int) d[2])) continue;
                if (Math.hypot(d[0] - x, d[1] - y) <= d[3] + 6 * dp) {
                    pick = (int) d[2];
                    break;
                }
            }
        }
        // 2) si no, la más cercana dentro de un margen cómodo para el dedo
        if (pick == Integer.MIN_VALUE) {
            float best = 22 * dp;
            for (int i = drawn.size() - 1; i >= 0; i--) {
                float[] d = drawn.get(i);
                float dist = (float) Math.hypot(d[0] - x, d[1] - y) - d[3];
                if (dist < best) {
                    best = dist;
                    pick = (int) d[2];
                }
            }
        }
        if (pick >= 0 && pick < facts.size()) {
            selected = facts.get(pick);
            if (listener != null) listener.onPick(selected);
        } else if (pick < 0 && pick != Integer.MIN_VALUE) {
            String b = Memory.BRANCHES[-1 - pick];
            selected = null;
            focusTopic(b.equals(topic) ? null : b);
            if (listener != null) listener.onTopic(topic);
        } else if (topic != null || selected != null) {
            selected = null;
            focusTopic(null);
            if (listener != null) listener.onTopic(null);
        }
    }
}
