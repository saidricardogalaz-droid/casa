package com.jueves.asistente;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Tus lugares con nombre: casa, la pega, el gimnasio, donde vive tu abuela.
 * Se guardan solo en el teléfono, y con "llévame a casa" Jueves te pone la
 * flecha 3D hacia ellos.
 */
final class SavedPlaces {

    private SavedPlaces() {
    }

    static final int MAX = 30;

    static final class Spot {
        final String name;
        final double lat, lon;
        final long time;

        Spot(String name, double lat, double lon, long time) {
            this.name = name;
            this.lat = lat;
            this.lon = lon;
            this.time = time;
        }
    }

    static List<Spot> list(Context c) {
        return decode(Prefs.get(c, Prefs.KEY_SAVED, ""));
    }

    static List<Spot> decode(String raw) {
        List<Spot> out = new ArrayList<>();
        for (String line : raw.split("\n")) {
            String[] p = line.split("\t");
            if (p.length < 4) continue;
            try {
                out.add(new Spot(p[0], Double.parseDouble(p[1]), Double.parseDouble(p[2]), Long.parseLong(p[3])));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    static String encode(List<Spot> spots) {
        StringBuilder b = new StringBuilder();
        for (Spot s : spots) {
            if (b.length() > 0) b.append('\n');
            b.append(s.name.replace("\t", " ").replace("\n", " ")).append('\t')
                    .append(String.format(Locale.ROOT, "%.6f\t%.6f\t%d", s.lat, s.lon, s.time));
        }
        return b.toString();
    }

    /** Lo guarda (o lo reemplaza si ya había uno con ese nombre). */
    static void save(Context c, String name, double lat, double lon) {
        Prefs.set(c, Prefs.KEY_SAVED, encode(put(list(c), name, lat, lon, System.currentTimeMillis())));
    }

    static List<Spot> put(List<Spot> spots, String name, double lat, double lon, long time) {
        String n = tidy(name);
        List<Spot> out = new ArrayList<>();
        out.add(new Spot(n, lat, lon, time));
        for (Spot s : spots) if (!same(s.name, n)) out.add(s);
        while (out.size() > MAX) out.remove(out.size() - 1);
        return out;
    }

    static boolean remove(Context c, String name) {
        List<Spot> all = list(c), keep = new ArrayList<>();
        for (Spot s : all) if (!same(s.name, name)) keep.add(s);
        if (keep.size() == all.size()) return false;
        Prefs.set(c, Prefs.KEY_SAVED, encode(keep));
        return true;
    }

    static Spot find(Context c, String name) {
        return find(list(c), name);
    }

    /** Busca por nombre sin fijarse en tildes, mayúsculas ni "mi", "la", "el". */
    static Spot find(List<Spot> spots, String name) {
        String n = key(name);
        if (n.isEmpty()) return null;
        for (Spot s : spots) if (key(s.name).equals(n)) return s;
        for (Spot s : spots) {
            String k = key(s.name);
            if (k.length() >= 3 && (k.startsWith(n) || n.startsWith(k))) return s;
        }
        return null;
    }

    static boolean same(String a, String b) {
        return key(a).equals(key(b));
    }

    static String key(String s) {
        return Places.plain(s).replaceAll("^(mi|mis|la|el|los|las|donde|lo de|la casa de) ", "").trim();
    }

    /** "mi casa" queda "casa", "la pega" queda "pega", con la primera letra igual. */
    static String tidy(String name) {
        String n = name.trim().replaceAll("[.!?¡¿]+$", "").replaceAll("\\s+", " ");
        n = n.replaceFirst("(?i)^(mi|el|la|los|las) ", "");
        return n.isEmpty() ? "lugar" : n;
    }
}
