package com.jueves.asistente;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sismos cerca de ti, del servicio geológico de Estados Unidos (USGS), que
 * es gratis, no pide clave y tiene todos los sismos de 2,5 o más del mundo,
 * Chile incluido, unos minutos después de que pasan.
 *
 * Lo que sale de tu teléfono: nada tuyo. Se baja la lista entera y Jueves
 * filtra en el teléfono los que quedan cerca de ti.
 */
final class Quakes {

    private Quakes() {
    }

    static final String FEED_DAY = "https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/2.5_day.geojson";
    static final String FEED_WEEK = "https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/2.5_week.geojson";

    /** Hasta dónde cuenta como "cerca". */
    static final float RADIUS_KM = 900;

    static final class Quake {
        String id, place, url;
        double lat, lon;
        float mag, depthKm, distKm, bearing;
        float x, z;          // km al este y al norte de ti
        long time;
        boolean tsunami;
    }

    static final class Result {
        double lat, lon;
        long fetched;
        final List<Quake> quakes = new ArrayList<>();   // del más nuevo al más viejo

        Quake latest() {
            return quakes.isEmpty() ? null : quakes.get(0);
        }

        Quake strongest() {
            Quake s = null;
            for (Quake q : quakes) if (s == null || q.mag > s.mag) s = q;
            return s;
        }

        /** El más cercano entre los de las últimas horas. */
        Quake nearestSince(long since) {
            Quake n = null;
            for (Quake q : quakes) if (q.time >= since && (n == null || q.distKm < n.distKm)) n = q;
            return n;
        }
    }

    // ------------------------------------------------------------ bajar

    static Result fetch(Context ctx, double lat, double lon, boolean week) throws Exception {
        File cache = new File(ctx.getCacheDir(), week ? "quakes_week.json" : "quakes_day.json");
        String json = null;
        if (cache.exists() && System.currentTimeMillis() - cache.lastModified() < 3 * 60_000) json = read(cache);
        if (json == null) {
            json = Knowledge.httpGet(week ? FEED_WEEK : FEED_DAY);
            write(cache, json);
        }
        return parse(json, lat, lon);
    }

    static Result parse(String json, double lat, double lon) throws Exception {
        Result r = new Result();
        r.lat = lat;
        r.lon = lon;
        r.fetched = System.currentTimeMillis();
        JSONArray fs = new JSONObject(json).optJSONArray("features");
        if (fs == null) return r;
        double kx = Math.cos(Math.toRadians(lat)) * 111.32, kz = 110.54;
        for (int i = 0; i < fs.length(); i++) {
            JSONObject f = fs.optJSONObject(i);
            if (f == null) continue;
            JSONObject p = f.optJSONObject("properties"), g = f.optJSONObject("geometry");
            if (p == null || g == null) continue;
            JSONArray c = g.optJSONArray("coordinates");
            if (c == null || c.length() < 2 || p.isNull("mag")) continue;
            if ("quarry blast".equals(p.optString("type")) || "explosion".equals(p.optString("type"))) continue;
            Quake q = new Quake();
            q.lon = c.optDouble(0);
            q.lat = c.optDouble(1);
            q.depthKm = (float) Math.max(0, c.optDouble(2, 10));
            q.mag = (float) p.optDouble("mag");
            q.time = p.optLong("time");
            q.id = f.optString("id");
            q.url = p.optString("url", null);
            q.tsunami = p.optInt("tsunami", 0) == 1;
            q.place = spanishPlace(p.optString("place", ""));
            q.distKm = Locator.distance(lat, lon, q.lat, q.lon) / 1000f;
            if (q.distKm > RADIUS_KM) continue;
            q.bearing = Locator.bearing(lat, lon, q.lat, q.lon);
            double dLon = q.lon - lon;
            if (dLon > 180) dLon -= 360;
            if (dLon < -180) dLon += 360;
            q.x = (float) (dLon * kx);
            q.z = (float) ((q.lat - lat) * kz);
            r.quakes.add(q);
        }
        Collections.sort(r.quakes, (a, b) -> Long.compare(b.time, a.time));
        return r;
    }

    // ------------------------------------------------------------ texto

    private static final Pattern NEAR = Pattern.compile("^(\\d+(?:\\.\\d+)?)\\s*km\\s+([NSEW]{1,3})\\s+of\\s+(.+)$");

    private static String dir16(String d) {
        switch (d) {
            case "N": return "norte";
            case "NNE": return "nornoreste";
            case "NE": return "noreste";
            case "ENE": return "estenoreste";
            case "E": return "este";
            case "ESE": return "estesureste";
            case "SE": return "sureste";
            case "SSE": return "sursureste";
            case "S": return "sur";
            case "SSW": return "sursuroeste";
            case "SW": return "suroeste";
            case "WSW": return "oestesuroeste";
            case "W": return "oeste";
            case "WNW": return "oestenoroeste";
            case "NW": return "noroeste";
            case "NNW": return "nornoroeste";
            default: return d;
        }
    }

    /** "35 km WNW of Valparaíso, Chile" pasa a "a 35 km al oestenoroeste de Valparaíso". */
    static String spanishPlace(String place) {
        String p = place.trim().replaceAll(",\\s*Chile$", "");
        p = p.replace(" region", "").replace("Region", "Región");
        if (p.startsWith("offshore ")) return "frente a la costa de " + p.substring(9);
        if (p.startsWith("near the coast of ")) return "cerca de la costa de " + p.substring(18);
        Matcher m = NEAR.matcher(p);
        if (m.find()) {
            String km = m.group(1).replace(".", ",");
            return "a " + km + " km al " + dir16(m.group(2)) + " de " + m.group(3);
        }
        return p.isEmpty() ? "lugar sin nombre" : "en " + p;
    }

    static String mag(float m) {
        return String.format(Locale.ROOT, "%.1f", m).replace(".", ",");
    }

    static String ago(long time, long now) {
        long min = Math.max(0, (now - time) / 60000);
        if (min < 1) return "recién";
        if (min < 60) return "hace " + min + (min == 1 ? " minuto" : " minutos");
        long h = min / 60;
        if (h < 24) return "hace " + h + (h == 1 ? " hora" : " horas");
        long d = h / 24;
        return "hace " + d + (d == 1 ? " día" : " días");
    }

    static String km(float k) {
        return k < 10 ? "menos de 10 km" : Math.round(k / 5f) * 5 + " km";
    }

    /** Una línea para la ficha: "4,3 · hace 25 minutos · 40 km al oeste de ti". */
    static String line(Quake q, long now) {
        return mag(q.mag) + " · " + ago(q.time, now) + " · " + km(q.distKm) + " al " + Sky.direction(q.bearing)
                + " de ti";
    }

    /** Qué tan fuerte, en palabras. Es lo que dice la escala, no lo que sentiste tú. */
    static String strength(float m) {
        if (m < 3.5) return "leve";
        if (m < 4.5) return "suave";
        if (m < 5.5) return "moderado";
        if (m < 6.5) return "fuerte";
        if (m < 7.5) return "muy fuerte";
        return "terremoto";
    }

    /** Lo que responde Jueves a "¿tembló?". */
    static String answer(Result r, long now) {
        Quake near = r.nearestSince(now - 3 * 3600_000L);
        Quake last = r.latest();
        if (last == null) {
            return "En las últimas 24 horas no hubo sismos de 2,5 o más a menos de " + (int) RADIUS_KM + " km de ti.";
        }
        Quake q = near != null && near.distKm < 300 ? near : last;
        StringBuilder s = new StringBuilder();
        boolean recent = q.time > now - 3 * 3600_000L;
        if (recent) s.append("Sí. ").append(cap(ago(q.time, now))).append(" hubo uno ");
        else s.append("No en las últimas horas. El último fue ").append(ago(q.time, now)).append(": uno ");
        s.append(strength(q.mag)).append(" de ").append(mag(q.mag)).append(", a ").append(km(q.distKm))
                .append(" al ").append(Sky.direction(q.bearing)).append(" de ti (").append(q.place)
                .append("), con ").append(Math.round(q.depthKm)).append(" km de profundidad.");
        if (q.tsunami) s.append(" Por su tamaño, revisa los avisos del SHOA y de SENAPRED.");
        int today = 0;
        for (Quake x : r.quakes) if (x.time > now - 86400_000L) today++;
        if (today > 1) s.append(" En total hubo ").append(today).append(" cerca de ti en 24 horas.");
        return s.toString();
    }

    private static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String read(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int n = 0;
            while (n < b.length) {
                int k = in.read(b, n, b.length - n);
                if (k < 0) break;
                n += k;
            }
            return new String(b, 0, n, StandardCharsets.UTF_8);
        }
    }

    private static void write(File f, String s) {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(s.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }
}
