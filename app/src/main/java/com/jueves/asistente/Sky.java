package com.jueves.asistente;

import java.util.Calendar;
import java.util.Locale;

/**
 * El sol y la luna desde donde estás, sin internet.
 *
 * Las fórmulas son las de SunCalc (Vladimir Agafonkin, licencia BSD), que a
 * su vez vienen de las de astronomía de Paul Schlyter y del Astronomical
 * Almanac: dan las horas con un par de minutos de error, que para saber a qué
 * hora se pone el sol sobra.
 *
 * Ángulos: azimut en grados desde el norte hacia el este (como una brújula),
 * altura en grados sobre el horizonte.
 */
final class Sky {

    private Sky() {
    }

    private static final double RAD = Math.PI / 180, DAY_MS = 86400000.0, J1970 = 2440588, J2000 = 2451545;
    private static final double E = RAD * 23.4397;

    static final class Pos {
        final double azimuth, altitude, distanceKm;

        Pos(double az, double alt, double dist) {
            azimuth = az;
            altitude = alt;
            distanceKm = dist;
        }
    }

    static final class SunTimes {
        /** En milisegundos; NaN si ese día el sol no sale o no se pone. */
        final double sunrise, sunset, noon, goldenEvening, goldenMorningEnd, dusk, dawn;

        SunTimes(double sunrise, double sunset, double noon, double goldenEvening, double goldenMorningEnd,
                 double dusk, double dawn) {
            this.sunrise = sunrise;
            this.sunset = sunset;
            this.noon = noon;
            this.goldenEvening = goldenEvening;
            this.goldenMorningEnd = goldenMorningEnd;
            this.dusk = dusk;
            this.dawn = dawn;
        }
    }

    static final class Moon {
        /** Parte iluminada de 0 a 1, fase de 0 (nueva) a 0.5 (llena) a 1. */
        final double fraction, phase;

        Moon(double fraction, double phase) {
            this.fraction = fraction;
            this.phase = phase;
        }

        boolean waxing() {
            return phase < 0.5;
        }

        String name() {
            double p = phase;
            if (p < 0.03 || p > 0.97) return "Luna nueva";
            if (p < 0.22) return "Luna creciente";
            if (p < 0.28) return "Cuarto creciente";
            if (p < 0.47) return "Gibosa creciente";
            if (p < 0.53) return "Luna llena";
            if (p < 0.72) return "Gibosa menguante";
            if (p < 0.78) return "Cuarto menguante";
            return "Luna menguante";
        }
    }

    // ------------------------------------------------------------ base

    private static double toDays(long ms) {
        return ms / DAY_MS - 0.5 + J1970 - J2000;
    }

    private static double fromJulian(double j) {
        return (j + 0.5 - J1970) * DAY_MS;
    }

    private static double rightAscension(double l, double b) {
        return Math.atan2(Math.sin(l) * Math.cos(E) - Math.tan(b) * Math.sin(E), Math.cos(l));
    }

    private static double declination(double l, double b) {
        return Math.asin(Math.sin(b) * Math.cos(E) + Math.cos(b) * Math.sin(E) * Math.sin(l));
    }

    private static double azimuthRaw(double h, double phi, double dec) {
        return Math.atan2(Math.sin(h), Math.cos(h) * Math.sin(phi) - Math.tan(dec) * Math.cos(phi));
    }

    private static double altitudeRaw(double h, double phi, double dec) {
        return Math.asin(Math.sin(phi) * Math.sin(dec) + Math.cos(phi) * Math.cos(dec) * Math.cos(h));
    }

    private static double sidereal(double d, double lw) {
        return RAD * (280.16 + 360.9856235 * d) - lw;
    }

    private static double meanAnomaly(double d) {
        return RAD * (357.5291 + 0.98560028 * d);
    }

    private static double eclipticLongitude(double m) {
        double c = RAD * (1.9148 * Math.sin(m) + 0.02 * Math.sin(2 * m) + 0.0003 * Math.sin(3 * m));
        return m + c + RAD * 102.9372 + Math.PI;
    }

    /** {declinación, ascensión recta} del sol. */
    private static double[] sunCoords(double d) {
        double l = eclipticLongitude(meanAnomaly(d));
        return new double[]{declination(l, 0), rightAscension(l, 0)};
    }

    /** {declinación, ascensión recta, distancia km} de la luna. */
    private static double[] moonCoords(double d) {
        double l = RAD * (218.316 + 13.176396 * d), m = RAD * (134.963 + 13.064993 * d),
                f = RAD * (93.272 + 13.229350 * d);
        double lon = l + RAD * 6.289 * Math.sin(m), lat = RAD * 5.128 * Math.sin(f);
        double dist = 385001 - 20905 * Math.cos(m);
        return new double[]{declination(lon, lat), rightAscension(lon, lat), dist};
    }

    private static double compass(double azRaw) {
        double a = Math.toDegrees(azRaw) + 180;
        return ((a % 360) + 360) % 360;
    }

    // ------------------------------------------------------------ posiciones

    static Pos sun(long ms, double lat, double lon) {
        double lw = RAD * -lon, phi = RAD * lat, d = toDays(ms);
        double[] c = sunCoords(d);
        double h = sidereal(d, lw) - c[1];
        return new Pos(compass(azimuthRaw(h, phi, c[0])), Math.toDegrees(altitudeRaw(h, phi, c[0])), 149598000);
    }

    static Pos moon(long ms, double lat, double lon) {
        double lw = RAD * -lon, phi = RAD * lat, d = toDays(ms);
        double[] c = moonCoords(d);
        double h = sidereal(d, lw) - c[1];
        double alt = altitudeRaw(h, phi, c[0]);
        // refracción: la luna se ve un poco más alta cerca del horizonte
        double a = Math.max(alt, 0);
        alt += 0.0002967 / Math.tan(a + 0.00312536 / (a + 0.08901179));
        return new Pos(compass(azimuthRaw(h, phi, c[0])), Math.toDegrees(alt), c[2]);
    }

    static Moon moonPhase(long ms) {
        double d = toDays(ms);
        double[] s = sunCoords(d), m = moonCoords(d);
        double sdist = 149598000;
        double phi = Math.acos(Math.sin(s[0]) * Math.sin(m[0]) + Math.cos(s[0]) * Math.cos(m[0]) * Math.cos(s[1] - m[1]));
        double inc = Math.atan2(sdist * Math.sin(phi), m[2] - sdist * Math.cos(phi));
        double angle = Math.atan2(Math.cos(s[0]) * Math.sin(s[1] - m[1]),
                Math.sin(s[0]) * Math.cos(m[0]) - Math.cos(s[0]) * Math.sin(m[0]) * Math.cos(s[1] - m[1]));
        double fraction = (1 + Math.cos(inc)) / 2;
        double phase = 0.5 + 0.5 * inc * (angle < 0 ? -1 : 1) / Math.PI;
        return new Moon(fraction, phase);
    }

    // ------------------------------------------------------------ horas del sol

    private static final double J0 = 0.0009;

    private static double transitJ(double ds, double m, double l) {
        return J2000 + ds + 0.0053 * Math.sin(m) - 0.0069 * Math.sin(2 * l);
    }

    /** Horas del sol para el día que contiene ms (según la hora local del teléfono). */
    static SunTimes sunTimes(long ms, double lat, double lon) {
        // mediodía local de ese día, para no caer en el día anterior
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        c.set(Calendar.HOUR_OF_DAY, 12);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        long noonLocal = c.getTimeInMillis();
        double lw = RAD * -lon, phi = RAD * lat, d = toDays(noonLocal);
        double n = Math.round(d - J0 - lw / (2 * Math.PI));
        double ds = J0 + lw / (2 * Math.PI) + n;
        double m = meanAnomaly(ds), l = eclipticLongitude(m), dec = declination(l, 0);
        double jNoon = transitJ(ds, m, l);
        double[] rs0833 = riseSet(-0.833, phi, dec, lw, n, m, l, jNoon);
        double[] rs6 = riseSet(6, phi, dec, lw, n, m, l, jNoon);
        double[] rsCivil = riseSet(-6, phi, dec, lw, n, m, l, jNoon);
        return new SunTimes(rs0833[0], rs0833[1], fromJulian(jNoon), rs6[1], rs6[0], rsCivil[1], rsCivil[0]);
    }

    private static double[] riseSet(double hDeg, double phi, double dec, double lw, double n, double m, double l,
                                    double jNoon) {
        double cosw = (Math.sin(hDeg * RAD) - Math.sin(phi) * Math.sin(dec)) / (Math.cos(phi) * Math.cos(dec));
        if (cosw < -1 || cosw > 1) return new double[]{Double.NaN, Double.NaN};
        double w = Math.acos(cosw);
        double a = J0 + (w + lw) / (2 * Math.PI) + n;
        double jSet = transitJ(a, m, l);
        double jRise = jNoon - (jSet - jNoon);
        return new double[]{fromJulian(jRise), fromJulian(jSet)};
    }

    // ------------------------------------------------------------ luna: sale, se pone, llena

    /** {sale, se pone} de la luna en las próximas 24 h desde ms; NaN si no pasa. */
    static double[] moonRiseSet(long ms, double lat, double lon) {
        double rise = Double.NaN, set = Double.NaN;
        long step = 10 * 60000L;
        double prev = moon(ms, lat, lon).altitude - 0.133;
        for (long t = ms + step; t <= ms + 86400000L; t += step) {
            double h = moon(t, lat, lon).altitude - 0.133;
            if (prev < 0 && h >= 0 && Double.isNaN(rise)) rise = t - step * h / (h - prev);
            if (prev >= 0 && h < 0 && Double.isNaN(set)) set = t - step * h / (h - prev);
            prev = h;
        }
        return new double[]{rise, set};
    }

    /** Cuándo es la próxima luna llena (o nueva, con full=false), en ms. */
    static long nextPhase(long ms, boolean full) {
        double target = full ? 0.5 : 0.0;
        double prev = shift(moonPhase(ms).phase, target);
        for (long t = ms + 3600000L; t < ms + 31L * 86400000L; t += 3600000L) {
            double p = shift(moonPhase(t).phase, target);
            if (prev < 0 && p >= 0) return t;
            prev = p;
        }
        return -1;
    }

    private static double shift(double phase, double target) {
        double x = phase - target;
        if (x > 0.5) x -= 1;
        if (x < -0.5) x += 1;
        return x;
    }

    // ------------------------------------------------------------ texto

    static String hm(double ms) {
        if (Double.isNaN(ms)) return "--";
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis((long) ms);
        return String.format(Locale.ROOT, "%d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    static String duration(double ms) {
        long min = Math.round(ms / 60000.0);
        if (min < 60) return min + (min == 1 ? " minuto" : " minutos");
        long h = min / 60, m = min % 60;
        String hs = h + (h == 1 ? " hora" : " horas");
        return m == 0 ? hs : hs + " y " + m + (m == 1 ? " minuto" : " minutos");
    }

    static String direction(double az) {
        String[] n = {"norte", "noreste", "este", "sureste", "sur", "suroeste", "oeste", "noroeste"};
        return n[(int) Math.round(((az % 360) + 360) % 360 / 45) % 8];
    }

    static String dayName(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        String[] d = {"domingo", "lunes", "martes", "miércoles", "jueves", "viernes", "sábado"};
        return d[c.get(Calendar.DAY_OF_WEEK) - 1] + " " + c.get(Calendar.DAY_OF_MONTH);
    }

    /** Lo que dice Jueves cuando le preguntas por el sol. */
    static String sunAnswer(long now, double lat, double lon, String kind) {
        SunTimes t = sunTimes(now, lat, lon);
        if (Double.isNaN(t.sunset)) return "Hoy el sol no sale ni se pone donde estás.";
        if ("rise".equals(kind)) {
            if (now < t.sunrise) return "Hoy amanece a las " + hm(t.sunrise) + ".";
            return "Mañana amanece a las " + hm(sunTimes(now + 86400000L, lat, lon).sunrise) + ".";
        }
        if (now < t.sunrise) {
            return "Todavía es de noche. Amanece a las " + hm(t.sunrise) + " y se pone a las " + hm(t.sunset) + ".";
        }
        if (now > t.sunset) {
            SunTimes tm = sunTimes(now + 86400000L, lat, lon);
            return "Ya se puso, a las " + hm(t.sunset) + ". Mañana amanece a las " + hm(tm.sunrise) + ".";
        }
        String s = "El sol se pone a las " + hm(t.sunset) + ". Te quedan " + duration(t.sunset - now) + " de luz";
        if (now < t.goldenEvening) s += ", y la luz dorada para fotos empieza a las " + hm(t.goldenEvening);
        return s + ".";
    }

    static String moonAnswer(long now, double lat, double lon) {
        Moon m = moonPhase(now);
        int pct = (int) Math.round(m.fraction * 100);
        StringBuilder s = new StringBuilder(m.name() + ", iluminada al " + pct + "%. ");
        Pos p = moon(now, lat, lon);
        double[] rs = moonRiseSet(now, lat, lon);
        if (p.altitude > 0) {
            s.append("Ahora está en el cielo, hacia el ").append(direction(p.azimuth));
            if (!Double.isNaN(rs[1])) s.append(", y se pone a las ").append(hm(rs[1]));
            s.append(". ");
        } else if (!Double.isNaN(rs[0])) {
            s.append("Sale a las ").append(hm(rs[0])).append(" por el ").append(direction(moon((long) rs[0], lat, lon).azimuth)).append(". ");
        }
        boolean nearFull = m.phase > 0.47 && m.phase < 0.53;
        if (!nearFull) {
            long full = nextPhase(now, true);
            if (full > 0) s.append("La próxima luna llena es el ").append(dayName(full)).append(".");
        }
        return s.toString().trim();
    }
}
