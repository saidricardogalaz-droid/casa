package com.jueves.asistente;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Lo que Jueves recuerda de tu casa después del recorrido con la cámara: cada pieza, cómo es y qué
 * hay en ella. Se guarda solo en este teléfono, sin fotos (solo el texto), y lo borras en Ajustes.
 */
final class HomeMap {

    static final class Room {
        String name;
        String note;
        final List<String> things = new ArrayList<>();
        long at;
    }

    private static final String FILE = "jueves_recorrido";
    private static final String KEY = "piezas";

    private HomeMap() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static synchronized List<Room> list(Context c) {
        List<Room> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString(KEY, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Room r = new Room();
                r.name = o.optString("pieza");
                r.note = o.optString("nota");
                r.at = o.optLong("at");
                JSONArray t = o.optJSONArray("cosas");
                if (t != null) for (int j = 0; j < t.length(); j++) r.things.add(t.getString(j));
                if (!r.name.isEmpty()) out.add(r);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void save(Context c, List<Room> rooms) {
        JSONArray a = new JSONArray();
        try {
            for (Room r : rooms) {
                JSONArray t = new JSONArray();
                for (String s : r.things) t.put(s);
                a.put(new JSONObject().put("pieza", r.name).put("nota", r.note == null ? "" : r.note)
                        .put("at", r.at).put("cosas", t));
            }
        } catch (Exception ignored) {
        }
        prefs(c).edit().putString(KEY, a.toString()).apply();
    }

    static String norm(String s) {
        return Places.plain(s == null ? "" : s).trim();
    }

    /** Suma lo que vio a esa pieza (si ya existía, junta las cosas sin repetirlas). */
    static synchronized Room add(Context c, String name, String note, List<String> things) {
        List<Room> rooms = list(c);
        Room room = null;
        for (Room r : rooms) if (norm(r.name).equals(norm(name))) room = r;
        if (room == null) {
            room = new Room();
            room.name = Creator.capital(name.trim());
            rooms.add(room);
        }
        LinkedHashSet<String> all = new LinkedHashSet<>(room.things);
        for (String t : things) {
            String clean = t == null ? "" : t.trim();
            if (clean.isEmpty()) continue;
            boolean dup = false;
            for (String s : all) if (norm(s).equals(norm(clean))) dup = true;
            if (!dup) all.add(clean);
        }
        room.things.clear();
        room.things.addAll(all);
        while (room.things.size() > 60) room.things.remove(room.things.size() - 1);
        if (note != null && !note.trim().isEmpty()) room.note = note.trim();
        room.at = System.currentTimeMillis();
        save(c, rooms);
        return room;
    }

    static synchronized void remove(Context c, String name) {
        List<Room> rooms = list(c);
        rooms.removeIf(r -> norm(r.name).equals(norm(name)));
        save(c, rooms);
    }

    static synchronized void clear(Context c) {
        prefs(c).edit().remove(KEY).apply();
    }

    /** Para Gemini: un resumen corto de la casa. Vacío si no hay recorrido. */
    static String forAi(Context c) {
        List<Room> rooms = list(c);
        if (rooms.isEmpty()) return "";
        StringBuilder b = new StringBuilder("Lo que el usuario te mostró de su casa con la cámara (úsalo si pregunta "
                + "dónde está algo o qué hay en una pieza; si no lo viste, dilo): ");
        for (Room r : rooms) {
            b.append(r.name).append(": ");
            if (r.note != null && !r.note.isEmpty()) b.append(r.note).append(". ");
            b.append(String.join(", ", r.things)).append(". ");
            if (b.length() > 2400) break;
        }
        return b.toString().trim();
    }

    /** Para leer en voz alta o en el chat. */
    static String summary(Context c) {
        List<Room> rooms = list(c);
        if (rooms.isEmpty()) return "Todavía no me muestras tu casa. Abre Panel, Recorrido de tu casa, y muéstrame pieza por pieza.";
        StringBuilder b = new StringBuilder("Conozco " + rooms.size() + (rooms.size() == 1 ? " pieza" : " piezas") + " de tu casa: ");
        for (int i = 0; i < rooms.size(); i++) {
            if (i > 0) b.append(i == rooms.size() - 1 ? " y " : ", ");
            b.append(rooms.get(i).name.toLowerCase(Locale.ROOT));
        }
        return b.append('.').toString();
    }
}
