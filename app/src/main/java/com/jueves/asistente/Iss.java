package com.jueves.asistente;

import android.content.Context;

import java.util.List;

/**
 * Los elementos orbitales de la Estación Espacial, de CelesTrak (gratis, sin
 * registro). Se guardan medio día en el teléfono; lo único que sale es el
 * pedido de la órbita, nunca tu ubicación.
 */
final class Iss {

    private Iss() {
    }

    private static final String KEY = "iss_tle", KEY_AT = "iss_tle_at";
    static final String URL = "https://celestrak.org/NORAD/elements/gp.php?CATNR=25544&FORMAT=tle";

    /** Bloquea: llámalo fuera del hilo principal. Null si no hay datos ni conexión. */
    static Astro.Tle load(Context c) {
        long now = System.currentTimeMillis();
        String saved = Prefs.get(c, KEY, "");
        long at = 0;
        try {
            at = Long.parseLong(Prefs.get(c, KEY_AT, "0"));
        } catch (NumberFormatException ignored) {
        }
        if (!saved.isEmpty() && now - at < 12 * 3600_000L) return Astro.parseTle(saved);
        try {
            String fresh = Knowledge.httpGet(URL);
            if (Astro.parseTle(fresh) != null) {
                Prefs.set(c, KEY, fresh.trim());
                Prefs.set(c, KEY_AT, String.valueOf(now));
                return Astro.parseTle(fresh);
            }
        } catch (Exception ignored) {
        }
        Astro.Tle old = saved.isEmpty() ? null : Astro.parseTle(saved);
        return old != null && now - old.epoch < 6 * 86400_000L ? old : null;
    }

    /** Lo que dice Jueves cuando le preguntas cuándo pasa. */
    static String answer(Astro.Tle t, long now, double lat, double lon) {
        if (t == null) return "No pude bajar la órbita de la Estación Espacial. Revisa tu internet.";
        double[] look = Astro.issLook(t, now, lat, lon);
        if (look[1] > 10) {
            double sunAlt = Sky.sun(now, lat, lon).altitude;
            return "¡Está pasando ahora! Búscala al " + Sky.direction(look[0]) + ", a " + Math.round(look[1]) + "° de alto"
                    + (look[2] > 0 && sunAlt < -6 ? ". Es un punto brillante que no parpadea." : ", aunque con esta luz no se ve.");
        }
        List<Astro.Pass> list = Astro.passes(t, now, 96, lat, lon);
        Astro.Pass p = Astro.nextVisible(list);
        if (p != null) return "Se va a ver " + Character.toLowerCase(Astro.passText(p, now).charAt(0))
                + Astro.passText(p, now).substring(1) + " Es un punto brillante que cruza sin parpadear.";
        if (!list.isEmpty()) return "En los próximos 4 días pasa, pero de día o en sombra, así que no se va a ver. "
                + "El próximo paso es " + Character.toLowerCase(Astro.passText(list.get(0), now).charAt(0))
                + Astro.passText(list.get(0), now).substring(1);
        return "En los próximos 4 días no pasa por encima de ti.";
    }
}
