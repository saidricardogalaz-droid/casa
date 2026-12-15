package com.jueves.asistente;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tu casa en 3D, vista desde arriba como una maqueta: una pieza por cada
 * lugar donde tienes ampolletas o enchufes. Las que están prendidas brillan
 * y tiran luz al piso. Tocas una pieza y se prenden o se apagan todas las de
 * ahí. Las piezas salen del nombre que les pusiste en la app Tuya
 * ("Luz cocina", "Lámpara pieza"…).
 */
public class HouseView extends Orbit3D {

    interface Listener {
        void onRoom(int index);
    }

    static final class Room {
        final String name;
        final List<Home.Device> devices = new ArrayList<>();
        float x, z, w, d;

        Room(String n) {
            name = n;
        }

        boolean on() {
            for (Home.Device d : devices) if (d.on) return true;
            return false;
        }
    }

    private static final String[][] WORDS = {
            {"Living", "living|sala|estar|salon|tele"},
            {"Pieza", "pieza|dormitorio|habitacion|cuarto|cama|velador"},
            {"Cocina", "cocina"},
            {"Baño", "bano"},
            {"Comedor", "comedor|mesa"},
            {"Patio", "patio|jardin|terraza|balcon|exterior|entrada|pasillo"},
            {"Escritorio", "escritorio|oficina|estudio|escritura"},
    };

    /** Agrupa los equipos por pieza según su nombre. */
    static List<Room> rooms(List<Home.Device> all) {
        Map<String, Room> map = new LinkedHashMap<>();
        for (Home.Device d : all) {
            String n = Places.plain(d.name == null ? "" : d.name);
            String room = "Otros";
            for (String[] w : WORDS) {
                if (n.matches(".*\\b(" + w[1] + ")\\w*\\b.*")) {
                    room = w[0];
                    break;
                }
            }
            Room r = map.get(room);
            if (r == null) map.put(room, r = new Room(room));
            r.devices.add(d);
        }
        return new ArrayList<>(map.values());
    }

    private static final int ICE = 0x27DDEE, WARM = 0xFFD08A;

    private List<Room> list = new ArrayList<>();
    private Listener listener;
    private final Path poly = new Path();
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] lit = new float[16];
    private final float[] tapX = new float[16], tapY = new float[16];
    private int busy = -1;

    public HouseView(Context c) {
        this(c, null);
    }

    public HouseView(Context c, AttributeSet a) {
        super(c, a);
        pitch = 0.95f;
        zoom = goalZoom = 3.2f;
        minZoom = 2f;
        maxZoom = 6f;
        minPitch = 0.35f;
        maxPitch = 1.4f;
        centerY = 0.48f;
        autoSpin = 0.02f;
        yaw = 0.35f;
        setBackgroundColors(0xFF0A1218, 0xFF030608);
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setRooms(List<Room> rooms) {
        list = rooms;
        int n = Math.min(rooms.size(), 16);
        int cols = n <= 2 ? n : n <= 4 ? 2 : 3;
        int rows = (n + cols - 1) / Math.max(1, cols);
        float cw = 0.78f, cd = 0.62f;
        for (int i = 0; i < n; i++) {
            Room r = rooms.get(i);
            int cx = i % cols, cz = i / cols;
            r.w = cw - 0.04f;
            r.d = cd - 0.04f;
            r.x = (cx - (cols - 1) / 2f) * cw;
            r.z = ((rows - 1) / 2f - cz) * cd;
        }
    }

    void setBusy(int i) {
        busy = i;
    }

    @Override
    protected void draw3D(Canvas c, float t, float dt) {
        int n = Math.min(list.size(), 16);
        // base de la casa
        if (n > 0) {
            float minX = 9, maxX = -9, minZ = 9, maxZ = -9;
            for (int i = 0; i < n; i++) {
                Room r = list.get(i);
                minX = Math.min(minX, r.x - r.w / 2);
                maxX = Math.max(maxX, r.x + r.w / 2);
                minZ = Math.min(minZ, r.z - r.d / 2);
                maxZ = Math.max(maxZ, r.z + r.d / 2);
            }
            quad(c, minX - 0.06f, minZ - 0.06f, maxX + 0.06f, maxZ + 0.06f, -0.01f, 0xFF0B1A21, argb(ICE, 0.25f));
        }
        for (int i = 0; i < n; i++) {
            Room r = list.get(i);
            boolean on = r.on();
            lit[i] += ((on ? 1 : 0) - lit[i]) * Math.min(1, dt * 5);
            float l = lit[i];
            int floor = 0xFF000000 | mix(0x10232C, 0x4A3A22, l);
            quad(c, r.x - r.w / 2, r.z - r.d / 2, r.x + r.w / 2, r.z + r.d / 2, 0, floor,
                    argb(mix(ICE, WARM, l), 0.35f + 0.4f * l));
            // charco de luz en el piso
            if (l > 0.02f && project(r.x, 0, r.z)) {
                float rad = Math.min(r.w, r.d) * 0.9f * Math.min(getWidth(), getHeight()) / sd * 0.45f;
                glow.setShader(new RadialGradient(sx, sy, rad, argb(WARM, 0.45f * l), 0, Shader.TileMode.CLAMP));
                c.drawCircle(sx, sy, rad, glow);
            }
            // paredes bajas
            walls(c, r, argb(mix(ICE, WARM, l), 0.22f + 0.3f * l));
            // la ampolleta colgando
            float h = 0.28f;
            if (project(r.x, h + 0.08f, r.z)) {
                float ax = sx, ay = sy;
                project(r.x, h, r.z);
                stroke.setStrokeWidth(dp);
                stroke.setColor(argb(0xE6F4F7, 0.35f));
                c.drawLine(ax, ay, sx, sy, stroke);
                float pulse = i == busy ? 0.5f + 0.5f * (float) Math.sin(t * 8) : 1;
                if (l > 0.02f) {
                    glow.setShader(new RadialGradient(sx, sy, 26 * dp, argb(WARM, 0.75f * l * pulse), 0, Shader.TileMode.CLAMP));
                    c.drawCircle(sx, sy, 26 * dp, glow);
                }
                fill.setColor(0xFF000000 | mix(0x2E3A42, 0xFFE9B8, l));
                c.drawCircle(sx, sy, 5.5f * dp, fill);
                tapX[i] = sx;
                tapY[i] = sy;
            }
        }
        // Los nombres al final, para que ninguna pared los tape.
        for (int i = 0; i < n; i++) {
            Room r = list.get(i);
            boolean on = r.on();
            if (project(r.x, 0.02f, r.z - r.d / 2 + 0.1f)) {
                text.setTextAlign(Paint.Align.CENTER);
                text.setTextSize(12 * dp);
                text.setColor(on ? 0xFFFFE0A8 : 0xCCE6F4F7);
                c.drawText(r.name, sx, sy, text);
                text.setTextSize(9.5f * dp);
                text.setColor(0x99E6F4F7);
                int k = r.devices.size();
                c.drawText(k + (k == 1 ? " equipo" : " equipos") + (on ? " · luz prendida" : ""), sx, sy + 12 * dp, text);
            }
        }
    }

    private void quad(Canvas c, float x0, float z0, float x1, float z1, float y, int fillColor, int line) {
        poly.reset();
        float[][] p = {{x0, z0}, {x1, z0}, {x1, z1}, {x0, z1}};
        for (int i = 0; i < 4; i++) {
            if (!project(p[i][0], y, p[i][1])) return;
            if (i == 0) poly.moveTo(sx, sy);
            else poly.lineTo(sx, sy);
        }
        poly.close();
        fill.setShader(null);
        fill.setColor(fillColor);
        c.drawPath(poly, fill);
        stroke.setStrokeWidth(dp);
        stroke.setColor(line);
        c.drawPath(poly, stroke);
    }

    private void walls(Canvas c, Room r, int color) {
        float x0 = r.x - r.w / 2, x1 = r.x + r.w / 2, z0 = r.z - r.d / 2, z1 = r.z + r.d / 2, h = 0.1f;
        float[][] p = {{x0, z0}, {x1, z0}, {x1, z1}, {x0, z1}};
        stroke.setStrokeWidth(dp);
        stroke.setColor(color);
        for (int i = 0; i < 4; i++) {
            if (!project(p[i][0], h, p[i][1])) continue;
            float ax = sx, ay = sy;
            if (project(p[i][0], 0, p[i][1])) c.drawLine(ax, ay, sx, sy, stroke);
            int j = (i + 1) % 4;
            if (project(p[j][0], h, p[j][1])) c.drawLine(ax, ay, sx, sy, stroke);
        }
    }

    @Override
    protected void onTap(float x, float y) {
        int best = -1;
        float bestD = 60 * dp;
        for (int i = 0; i < Math.min(list.size(), 16); i++) {
            float d = (float) Math.hypot(tapX[i] - x, tapY[i] - y);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        if (best >= 0 && listener != null) listener.onRoom(best);
    }
}
