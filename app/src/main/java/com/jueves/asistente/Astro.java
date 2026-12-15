package com.jueves.asistente;

import java.util.ArrayList;
import java.util.List;

/**
 * Lo del cielo que no es el sol ni la luna: estrellas brillantes, planetas,
 * el punto de la Tierra donde el sol está justo arriba (para el globo) y la
 * Estación Espacial a partir de sus elementos orbitales (TLE).
 *
 * Todo se calcula en el teléfono. Los planetas usan los elementos aproximados
 * del JPL (buenos a menos de un grado en estos años); la Estación usa una
 * órbita de Kepler con la deriva por el achatamiento de la Tierra, que acierta
 * los pasos por un par de minutos con elementos del día.
 */
final class Astro {

    private Astro() {
    }

    static final double RAD = Math.PI / 180;
    private static final double EARTH_KM = 6378.137, MU = 398600.4418, J2 = 1.08262668e-3;
    private static final double OBL = 23.43928 * RAD;

    static double days(long ms) {
        return ms / 86400000.0 + 2440587.5 - 2451545.0;
    }

    /** Hora sideral de Greenwich, en radianes. */
    static double gmst(long ms) {
        double d = days(ms);
        double g = (280.46061837 + 360.98564736629 * d) % 360;
        if (g < 0) g += 360;
        return g * RAD;
    }

    /** {azimut desde el norte, altura} en grados para ascensión recta (horas) y declinación (grados). */
    static double[] altAz(double raH, double decD, long ms, double lat, double lon) {
        double ha = gmst(ms) + lon * RAD - raH * 15 * RAD;
        double dec = decD * RAD, phi = lat * RAD;
        double alt = Math.asin(Math.sin(phi) * Math.sin(dec) + Math.cos(phi) * Math.cos(dec) * Math.cos(ha));
        double az = Math.atan2(-Math.sin(ha) * Math.cos(dec),
                Math.cos(phi) * Math.sin(dec) - Math.sin(phi) * Math.cos(dec) * Math.cos(ha));
        double a = Math.toDegrees(az);
        return new double[]{(a + 360) % 360, Math.toDegrees(alt)};
    }

    // ------------------------------------------------------------------ sol

    /** {ascensión recta en horas, declinación en grados} del sol. */
    static double[] sunRaDec(long ms) {
        double n = days(ms);
        double l = (280.460 + 0.9856474 * n) * RAD, g = (357.528 + 0.9856003 * n) * RAD;
        double lam = l + (1.915 * Math.sin(g) + 0.020 * Math.sin(2 * g)) * RAD;
        double eps = (23.439 - 0.0000004 * n) * RAD;
        double ra = Math.atan2(Math.cos(eps) * Math.sin(lam), Math.cos(lam));
        double dec = Math.asin(Math.sin(eps) * Math.sin(lam));
        return new double[]{((Math.toDegrees(ra) + 360) % 360) / 15, Math.toDegrees(dec)};
    }

    /** {latitud, longitud} del punto de la Tierra que tiene el sol justo encima. */
    static double[] subsolar(long ms) {
        double[] s = sunRaDec(ms);
        double lon = s[0] * 15 - Math.toDegrees(gmst(ms));
        lon = ((lon + 540) % 360) - 180;
        return new double[]{s[1], lon};
    }

    // ------------------------------------------------------------------ planetas

    static final String[] PLANETS = {"Mercurio", "Venus", "Marte", "Júpiter", "Saturno"};
    /** Brillo típico, solo para el tamaño del punto. */
    static final double[] PLANET_MAG = {0, -4.2, 0.6, -2.3, 0.7};
    static final int[] PLANET_COLOR = {0xD8CFC0, 0xFFF4D6, 0xFF9C6B, 0xFFE2B0, 0xF2D99A};

    // a, e, I, L, perihelio, nodo; y sus cambios por siglo (JPL, 1800 a 2050).
    private static final double[][] EL = {
            {0.38709927, 0.20563593, 7.00497902, 252.25032350, 77.45779628, 48.33076593},
            {0.72333566, 0.00677672, 3.39467605, 181.97909950, 131.60246718, 76.67984255},
            {1.52371034, 0.09339410, 1.84969142, -4.55343205, -23.94362959, 49.55953891},
            {5.20288700, 0.04838624, 1.30439695, 34.39644051, 14.72847983, 100.47390909},
            {9.53667594, 0.05386179, 2.48599187, 49.95424423, 92.59887831, 113.66242448},
            {1.00000261, 0.01671123, -0.00001531, 100.46457166, 102.93768193, 0},
    };
    private static final double[][] RATE = {
            {0.00000037, 0.00001906, -0.00594749, 149472.67411175, 0.16047689, -0.12534081},
            {0.00000390, -0.00004107, -0.00078890, 58517.81538729, 0.00268329, -0.27769418},
            {0.00001847, 0.00007882, -0.00813131, 19140.30268499, 0.44441088, -0.29257343},
            {-0.00011607, -0.00013253, -0.00183714, 3034.74612775, 0.21252668, 0.20469106},
            {-0.00125060, -0.00050991, 0.00193609, 1222.49362201, -0.41897216, -0.28867794},
            {0.00000562, -0.00004392, -0.01294668, 35999.37244981, 0.32327364, 0},
    };

    /** Posición en la eclíptica, en unidades astronómicas, centrada en el sol. */
    private static double[] helio(int k, double cy) {
        double[] e = EL[k], r = RATE[k];
        double a = e[0] + r[0] * cy, ec = e[1] + r[1] * cy, inc = (e[2] + r[2] * cy) * RAD;
        double L = e[3] + r[3] * cy, peri = e[4] + r[4] * cy, node = e[5] + r[5] * cy;
        double w = (peri - node) * RAD, m = ((L - peri) % 360) * RAD, om = node * RAD;
        double ea = kepler(m, ec);
        double xp = a * (Math.cos(ea) - ec), yp = a * Math.sqrt(1 - ec * ec) * Math.sin(ea);
        double cw = Math.cos(w), sw = Math.sin(w), co = Math.cos(om), so = Math.sin(om), ci = Math.cos(inc), si = Math.sin(inc);
        return new double[]{
                (cw * co - sw * so * ci) * xp + (-sw * co - cw * so * ci) * yp,
                (cw * so + sw * co * ci) * xp + (-sw * so + cw * co * ci) * yp,
                (sw * si) * xp + (cw * si) * yp};
    }

    static double kepler(double m, double e) {
        double ea = m + e * Math.sin(m);
        for (int i = 0; i < 12; i++) ea -= (ea - e * Math.sin(ea) - m) / (1 - e * Math.cos(ea));
        return ea;
    }

    /** {ascensión recta en horas, declinación en grados, distancia en UA} de un planeta visto desde la Tierra. */
    static double[] planet(int i, long ms) {
        double cy = days(ms) / 36525;
        double[] p = helio(i, cy), t = helio(5, cy);
        double x = p[0] - t[0], y = p[1] - t[1], z = p[2] - t[2];
        double ye = y * Math.cos(OBL) - z * Math.sin(OBL), ze = y * Math.sin(OBL) + z * Math.cos(OBL);
        double ra = Math.atan2(ye, x), dec = Math.atan2(ze, Math.hypot(x, ye));
        return new double[]{((Math.toDegrees(ra) + 360) % 360) / 15, Math.toDegrees(dec), Math.sqrt(x * x + y * y + z * z)};
    }

    // ------------------------------------------------------------------ estrellas

    /** Nombre, ascensión recta (h), declinación (°), brillo (magnitud), y una línea que la cuenta. */
    static final Object[][] STARS = {
            {"Sirio", 6.7525, -16.716, -1.46, "La estrella más brillante de todo el cielo."},
            {"Canopus", 6.3992, -52.696, -0.74, "La segunda más brillante. Desde Chile se ve casi toda la noche."},
            {"Alfa Centauri", 14.6600, -60.834, -0.27, "El sistema de estrellas más cercano: su luz tarda 4 años en llegar."},
            {"Arturo", 14.2610, 19.182, -0.05, "Una gigante naranja, la más brillante del norte."},
            {"Vega", 18.6156, 38.784, 0.03, "Blanca y azulada, muy baja desde Chile."},
            {"Capella", 5.2782, 45.998, 0.08, "Amarilla como el sol, se ve baja hacia el norte."},
            {"Rigel", 5.2423, -8.202, 0.13, "El pie de Orión, una supergigante azul."},
            {"Proción", 7.6550, 5.225, 0.34, "Está cerca: su luz tarda 11 años en llegar."},
            {"Achernar", 1.6286, -57.237, 0.46, "El final del río Eridano. Gira tan rápido que está achatada."},
            {"Betelgeuse", 5.9195, 7.407, 0.50, "El hombro rojo de Orión, una supergigante que algún día va a explotar."},
            {"Hadar", 14.0637, -60.373, 0.61, "Junto a Alfa Centauri forma los punteros que señalan la Cruz del Sur."},
            {"Altair", 19.8464, 8.868, 0.76, "Gira sobre sí misma en menos de 9 horas."},
            {"Acrux", 12.4433, -63.099, 0.76, "El pie de la Cruz del Sur."},
            {"Aldebarán", 4.5987, 16.509, 0.86, "El ojo rojo de Tauro."},
            {"Antares", 16.4901, -26.432, 0.96, "El corazón rojo del Escorpión."},
            {"Espiga", 13.4199, -11.161, 0.97, "La más brillante de Virgo."},
            {"Pólux", 7.7553, 28.026, 1.14, "Uno de los gemelos de Géminis."},
            {"Fomalhaut", 22.9608, -29.622, 1.16, "Sola en una parte vacía del cielo de primavera."},
            {"Deneb", 20.6905, 45.280, 1.25, "Muy lejana y enorme; desde Chile casi no sube."},
            {"Mimosa", 12.7954, -59.689, 1.25, "El brazo izquierdo de la Cruz del Sur."},
            {"Régulo", 10.1395, 11.967, 1.35, "El corazón del León."},
            {"Adhara", 6.9771, -28.972, 1.50, "Parte del Can Mayor, junto a Sirio."},
            {"Cástor", 7.5767, 31.888, 1.58, "El otro gemelo de Géminis."},
            {"Gacrux", 12.5194, -57.113, 1.63, "La punta de arriba de la Cruz del Sur, algo rojiza."},
            {"Shaula", 17.5601, -37.104, 1.62, "El aguijón del Escorpión."},
            {"Bellatrix", 5.4189, 6.350, 1.64, "El otro hombro de Orión."},
            {"Miaplacidus", 9.2200, -69.717, 1.67, "Muy al sur; desde Chile nunca se esconde."},
            {"Alnilam", 5.6036, -1.202, 1.69, "La del medio de las Tres Marías."},
            {"Alnitak", 5.6793, -1.943, 1.77, "Una de las Tres Marías."},
            {"Mintaka", 5.5334, -0.299, 2.23, "Una de las Tres Marías."},
            {"Saiph", 5.7959, -9.670, 2.06, "La otra rodilla de Orión."},
            {"Alnair", 22.1372, -46.961, 1.74, "La más brillante de la Grulla."},
            {"Wezen", 7.1399, -26.393, 1.83, "Parte del Can Mayor."},
            {"Sargas", 17.6219, -42.998, 1.86, "La curva de la cola del Escorpión."},
            {"Kaus Australis", 18.4029, -34.385, 1.85, "La más brillante de Sagitario, la tetera."},
            {"Avior", 8.3752, -59.510, 1.86, "Parte de la Falsa Cruz."},
            {"Peacock", 20.4275, -56.735, 1.94, "La del Pavo Real."},
            {"Polaris", 2.5303, 89.264, 1.98, "La estrella del norte. Desde Chile no se ve."},
            {"Imai", 12.2524, -58.749, 2.79, "El brazo derecho de la Cruz del Sur."},
            {"Dschubba", 16.0056, -22.622, 2.29, "La frente del Escorpión."},
            {"Acrab", 16.0906, -19.806, 2.62, "Una de las pinzas del Escorpión."},
            {"Larawag", 16.8361, -34.293, 2.29, "El cuerpo del Escorpión."},
            {"Lesath", 17.5127, -37.296, 2.70, "Junto a Shaula, en el aguijón."},
            {"Kappa Scorpii", 17.7081, -39.030, 2.39, "Parte de la cola del Escorpión."},
            {"Eta Scorpii", 17.2025, -43.239, 3.32, "Parte de la cola del Escorpión."},
            {"Mu Scorpii", 16.8645, -38.048, 3.00, "Parte del cuerpo del Escorpión."},
            {"Tau Scorpii", 16.5980, -28.216, 2.82, "Justo bajo Antares."},
            {"Sigma Scorpii", 16.3531, -25.593, 2.89, "Justo sobre Antares."},
            {"Ginan", 12.3560, -60.401, 3.59, "La quinta estrella de la Cruz del Sur, la más chica."},
    };

    /** Pares de estrellas (por nombre) que se unen con una línea: Cruz del Sur, Orión, Escorpión. */
    static final String[][] LINES = {
            {"Acrux", "Gacrux"}, {"Mimosa", "Imai"},
            {"Alfa Centauri", "Hadar"},
            {"Betelgeuse", "Bellatrix"}, {"Betelgeuse", "Alnitak"}, {"Bellatrix", "Mintaka"},
            {"Alnitak", "Alnilam"}, {"Alnilam", "Mintaka"}, {"Alnitak", "Saiph"}, {"Mintaka", "Rigel"},
            {"Acrab", "Dschubba"}, {"Dschubba", "Sigma Scorpii"}, {"Sigma Scorpii", "Antares"},
            {"Antares", "Tau Scorpii"}, {"Tau Scorpii", "Larawag"}, {"Larawag", "Mu Scorpii"},
            {"Mu Scorpii", "Eta Scorpii"}, {"Eta Scorpii", "Sargas"}, {"Sargas", "Kappa Scorpii"},
            {"Kappa Scorpii", "Shaula"}, {"Shaula", "Lesath"},
            {"Sirio", "Adhara"}, {"Adhara", "Wezen"},
    };

    static int star(String name) {
        for (int i = 0; i < STARS.length; i++) if (STARS[i][0].equals(name)) return i;
        return -1;
    }

    // ------------------------------------------------------------------ estación espacial

    static final class Tle {
        long epoch;
        double inc, raan, ecc, argp, ma, n, ndot;   // radianes y radianes por minuto
    }

    /** Lee las dos líneas del formato TLE. Null si no se entiende. */
    static Tle parseTle(String text) {
        String l1 = null, l2 = null;
        for (String l : text.split("\\r?\\n")) {
            if (l.startsWith("1 ") && l.length() >= 64) l1 = l;
            else if (l.startsWith("2 ") && l.length() >= 63) l2 = l;
        }
        if (l1 == null || l2 == null) return null;
        try {
            Tle t = new Tle();
            int yy = Integer.parseInt(l1.substring(18, 20).trim());
            double doy = Double.parseDouble(l1.substring(20, 32).trim());
            int year = yy < 57 ? 2000 + yy : 1900 + yy;
            java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
            c.clear();
            c.set(year, 0, 1, 0, 0, 0);
            t.epoch = c.getTimeInMillis() + Math.round((doy - 1) * 86400000.0);
            t.ndot = Double.parseDouble(l1.substring(33, 43).trim()) * 2 * Math.PI / (1440.0 * 1440.0);
            t.inc = Double.parseDouble(l2.substring(8, 16).trim()) * RAD;
            t.raan = Double.parseDouble(l2.substring(17, 25).trim()) * RAD;
            t.ecc = Double.parseDouble("0." + l2.substring(26, 33).trim());
            t.argp = Double.parseDouble(l2.substring(34, 42).trim()) * RAD;
            t.ma = Double.parseDouble(l2.substring(43, 51).trim()) * RAD;
            t.n = Double.parseDouble(l2.substring(52, 63).trim()) * 2 * Math.PI / 1440.0;
            return t;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Posición inercial en km (ejes del ecuador y del equinoccio). */
    static double[] issEci(Tle t, long ms) {
        double dt = (ms - t.epoch) / 60000.0;   // minutos
        double n = t.n + 2 * t.ndot * dt;
        double a = Math.cbrt(MU * 3600 / (n * n));
        double p = a * (1 - t.ecc * t.ecc);
        double k = 1.5 * J2 * (EARTH_KM / p) * (EARTH_KM / p) * t.n;
        double raan = t.raan - k * Math.cos(t.inc) * dt;
        double argp = t.argp + k * (2 - 2.5 * Math.sin(t.inc) * Math.sin(t.inc)) * dt;
        double m = t.ma + t.n * dt + t.ndot * dt * dt;
        double ea = kepler(m % (2 * Math.PI), t.ecc);
        double xp = a * (Math.cos(ea) - t.ecc), yp = a * Math.sqrt(1 - t.ecc * t.ecc) * Math.sin(ea);
        double cw = Math.cos(argp), sw = Math.sin(argp), co = Math.cos(raan), so = Math.sin(raan);
        double ci = Math.cos(t.inc), si = Math.sin(t.inc);
        return new double[]{
                (cw * co - sw * so * ci) * xp + (-sw * co - cw * so * ci) * yp,
                (cw * so + sw * co * ci) * xp + (-sw * so + cw * co * ci) * yp,
                (sw * si) * xp + (cw * si) * yp};
    }

    /** {latitud, longitud, altura km} del punto bajo la Estación. */
    static double[] issGround(Tle t, long ms) {
        double[] r = issEci(t, ms);
        double g = gmst(ms);
        double x = r[0] * Math.cos(g) + r[1] * Math.sin(g), y = -r[0] * Math.sin(g) + r[1] * Math.cos(g);
        double d = Math.sqrt(x * x + y * y + r[2] * r[2]);
        return new double[]{Math.toDegrees(Math.asin(r[2] / d)), Math.toDegrees(Math.atan2(y, x)), d - EARTH_KM};
    }

    /** {azimut, altura, sunlit (1 o 0)} de la Estación vista desde un lugar. */
    static double[] issLook(Tle t, long ms, double lat, double lon) {
        double[] r = issEci(t, ms);
        double g = gmst(ms) + lon * RAD, phi = lat * RAD;
        double ox = EARTH_KM * Math.cos(phi) * Math.cos(g), oy = EARTH_KM * Math.cos(phi) * Math.sin(g),
                oz = EARTH_KM * Math.sin(phi);
        double dx = r[0] - ox, dy = r[1] - oy, dz = r[2] - oz;
        double s = Math.sin(phi) * Math.cos(g) * dx + Math.sin(phi) * Math.sin(g) * dy - Math.cos(phi) * dz;
        double e = -Math.sin(g) * dx + Math.cos(g) * dy;
        double z = Math.cos(phi) * Math.cos(g) * dx + Math.cos(phi) * Math.sin(g) * dy + Math.sin(phi) * dz;
        double range = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double alt = Math.toDegrees(Math.asin(z / range));
        double az = (Math.toDegrees(Math.atan2(e, -s)) + 360) % 360;
        // ¿le llega el sol? (sombra de la Tierra como cilindro)
        double[] sun = sunRaDec(ms);
        double sr = sun[0] * 15 * RAD, sd = sun[1] * RAD;
        double ux = Math.cos(sd) * Math.cos(sr), uy = Math.cos(sd) * Math.sin(sr), uz = Math.sin(sd);
        double dot = r[0] * ux + r[1] * uy + r[2] * uz;
        double px = r[0] - dot * ux, py = r[1] - dot * uy, pz = r[2] - dot * uz;
        boolean lit = dot > 0 || Math.sqrt(px * px + py * py + pz * pz) > EARTH_KM;
        return new double[]{az, alt, lit ? 1 : 0};
    }

    static final class Pass {
        long start, peak, end;
        double maxAlt, startAz, endAz, peakAz;
        boolean visible;
        /** Puntos {azimut, altura, se ve (1/0)} cada 20 segundos, para dibujar el arco. */
        final List<double[]> track = new ArrayList<>();
    }

    /**
     * Los pasos por encima de 10° en las próximas horas. Se ve a simple vista
     * cuando a la Estación le llega el sol y donde estás ya está oscuro.
     */
    static List<Pass> passes(Tle t, long from, int hours, double lat, double lon) {
        List<Pass> out = new ArrayList<>();
        Pass cur = null;
        long end = from + hours * 3600_000L;
        for (long ms = from; ms < end; ms += 20_000L) {
            double[] l = issLook(t, ms, lat, lon);
            if (l[1] >= 10) {
                if (cur == null) {
                    cur = new Pass();
                    cur.start = ms;
                    cur.startAz = l[0];
                }
                double sunAlt = altAz(sunRaDec(ms)[0], sunRaDec(ms)[1], ms, lat, lon)[1];
                boolean seen = l[2] > 0 && sunAlt < -6;
                if (seen) cur.visible = true;
                cur.track.add(new double[]{l[0], l[1], seen ? 1 : 0});
                if (l[1] > cur.maxAlt) {
                    cur.maxAlt = l[1];
                    cur.peak = ms;
                    cur.peakAz = l[0];
                }
                cur.end = ms;
                cur.endAz = l[0];
            } else if (cur != null) {
                out.add(cur);
                cur = null;
            } else {
                ms += 40_000L;   // lejos de un paso: avanza más rápido
            }
        }
        if (cur != null) out.add(cur);
        return out;
    }

    /** El próximo paso que se puede ver, o null. */
    static Pass nextVisible(List<Pass> list) {
        for (Pass p : list) if (p.visible) return p;
        return null;
    }

    /** "Hoy", "Mañana" o "El lunes 14". */
    static String when(long ms, long now) {
        java.util.Calendar a = java.util.Calendar.getInstance(), b = java.util.Calendar.getInstance();
        a.setTimeInMillis(now);
        b.setTimeInMillis(ms);
        int da = a.get(java.util.Calendar.YEAR) * 400 + a.get(java.util.Calendar.DAY_OF_YEAR);
        int db = b.get(java.util.Calendar.YEAR) * 400 + b.get(java.util.Calendar.DAY_OF_YEAR);
        if (da == db) return "Hoy";
        if (db - da == 1 || (db - da > 300 && b.get(java.util.Calendar.DAY_OF_YEAR) == 1)) return "Mañana";
        return "El " + Sky.dayName(ms);
    }

    /** "El lunes a las 21:43, desde el suroeste hacia el noreste, sube hasta 62°, unos 5 minutos." */
    static String passText(Pass p, long now) {
        String day = when(p.start, now);
        int mins = Math.max(1, Math.round((p.end - p.start) / 60000f));
        String high = p.maxAlt > 70 ? "pasa casi por encima de tu cabeza"
                : p.maxAlt > 40 ? "sube hasta " + Math.round(p.maxAlt) + "°, bien alta"
                : "sube hasta " + Math.round(p.maxAlt) + "°, más bien baja";
        return day + " a las " + Sky.hm(p.start) + ": aparece por el " + Sky.direction(p.startAz) + ", "
                + high + " y se va por el " + Sky.direction(p.endAz) + ". Dura unos " + mins + " minutos.";
    }
}
