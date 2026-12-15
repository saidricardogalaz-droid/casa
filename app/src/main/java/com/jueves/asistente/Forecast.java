package com.jueves.asistente;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * El pronóstico hora por hora de Open-Meteo (gratis y sin registro): lluvia,
 * nubes, temperatura, viento, índice UV y calidad del aire. Solo se mandan
 * las coordenadas redondeadas de tu barrio.
 *
 * Con eso Jueves responde "¿llevo paraguas?", "¿qué me pongo?", "¿a qué hora
 * tiendo la ropa?" o "¿necesito bloqueador?".
 */
final class Forecast {

    long[] time;
    double[] temp, feels, pop, rain, cloud, uv, wind;
    int[] code;
    double[] aqi, pm25;
    double max, min, maxTomorrow, minTomorrow;
    String place = "";

    static String weatherUrl(double lat, double lon) {
        return "https://api.open-meteo.com/v1/forecast?latitude=" + round(lat) + "&longitude=" + round(lon)
                + "&hourly=temperature_2m,apparent_temperature,precipitation_probability,precipitation,cloud_cover,"
                + "uv_index,weather_code,wind_speed_10m"
                + "&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=3";
    }

    static String airUrl(double lat, double lon) {
        return "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=" + round(lat) + "&longitude=" + round(lon)
                + "&hourly=us_aqi,pm2_5&timezone=auto&forecast_days=3";
    }

    /** Dos decimales: unos 1 km, suficiente para el barrio y sin dar la dirección exacta. */
    private static String round(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    static Forecast fetch(double lat, double lon) throws Exception {
        Forecast f = parse(Knowledge.httpGet(weatherUrl(lat, lon)));
        try {
            f.addAir(Knowledge.httpGet(airUrl(lat, lon)));
        } catch (Exception ignored) {
            // sin calidad del aire, el resto igual sirve
        }
        return f;
    }

    static Forecast parse(String json) throws Exception {
        JSONObject o = new JSONObject(json);
        int offset = o.optInt("utc_offset_seconds", 0);
        JSONObject h = o.getJSONObject("hourly");
        JSONArray t = h.getJSONArray("time");
        Forecast f = new Forecast();
        int n = t.length();
        f.time = new long[n];
        for (int i = 0; i < n; i++) f.time[i] = parseTime(t.getString(i), offset);
        f.temp = arr(h, "temperature_2m", n);
        f.feels = arr(h, "apparent_temperature", n);
        f.pop = arr(h, "precipitation_probability", n);
        f.rain = arr(h, "precipitation", n);
        f.cloud = arr(h, "cloud_cover", n);
        f.uv = arr(h, "uv_index", n);
        f.wind = arr(h, "wind_speed_10m", n);
        double[] codes = arr(h, "weather_code", n);
        f.code = new int[n];
        for (int i = 0; i < n; i++) f.code[i] = (int) codes[i];
        JSONObject d = o.optJSONObject("daily");
        if (d != null) {
            f.max = d.getJSONArray("temperature_2m_max").optDouble(0, Double.NaN);
            f.min = d.getJSONArray("temperature_2m_min").optDouble(0, Double.NaN);
            f.maxTomorrow = d.getJSONArray("temperature_2m_max").optDouble(1, Double.NaN);
            f.minTomorrow = d.getJSONArray("temperature_2m_min").optDouble(1, Double.NaN);
        }
        f.aqi = new double[n];
        f.pm25 = new double[n];
        java.util.Arrays.fill(f.aqi, Double.NaN);
        java.util.Arrays.fill(f.pm25, Double.NaN);
        return f;
    }

    void addAir(String json) throws Exception {
        JSONObject o = new JSONObject(json);
        int offset = o.optInt("utc_offset_seconds", 0);
        JSONObject h = o.getJSONObject("hourly");
        JSONArray t = h.getJSONArray("time");
        JSONArray a = h.optJSONArray("us_aqi"), p = h.optJSONArray("pm2_5");
        for (int i = 0; i < t.length(); i++) {
            int k = index(parseTime(t.getString(i), offset));
            if (k < 0 || time[k] != parseTime(t.getString(i), offset)) continue;
            if (a != null) aqi[k] = a.isNull(i) ? Double.NaN : a.optDouble(i, Double.NaN);
            if (p != null) pm25[k] = p.isNull(i) ? Double.NaN : p.optDouble(i, Double.NaN);
        }
    }

    private static double[] arr(JSONObject h, String key, int n) {
        double[] v = new double[n];
        JSONArray a = h.optJSONArray(key);
        for (int i = 0; i < n; i++) v[i] = a == null || a.isNull(i) ? Double.NaN : a.optDouble(i, Double.NaN);
        return v;
    }

    static long parseTime(String s, int offsetSec) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.parse(s).getTime() - offsetSec * 1000L;
    }

    /** La hora del pronóstico que contiene este momento. */
    int index(long ms) {
        if (time == null || time.length == 0) return -1;
        for (int i = time.length - 1; i >= 0; i--) if (time[i] <= ms) return i;
        return 0;
    }

    static int hourOf(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return c.get(Calendar.HOUR_OF_DAY);
    }

    /** Las próximas horas, hasta el final del día que se pide (0 hoy, 1 mañana). */
    private int[] range(long now, int day) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.add(Calendar.DAY_OF_YEAR, day);
        c.set(Calendar.HOUR_OF_DAY, day == 0 ? c.get(Calendar.HOUR_OF_DAY) : 6);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        long from = c.getTimeInMillis();
        c.set(Calendar.HOUR_OF_DAY, 23);
        long to = c.getTimeInMillis();
        int a = Math.max(0, index(from)), b = Math.max(a, index(to));
        return new int[]{a, b};
    }

    // ------------------------------------------------------------------ respuestas

    static boolean rainy(double pop, double mm) {
        return (!Double.isNaN(pop) && pop >= 45) || (!Double.isNaN(mm) && mm >= 0.3);
    }

    /** "¿Va a llover?" / "¿Llevo paraguas?" */
    String rainAnswer(long now, int day) {
        int[] r = range(now, day);
        int first = -1, last = -1;
        double top = 0, total = 0;
        for (int i = r[0]; i <= r[1]; i++) {
            if (rainy(pop[i], rain[i])) {
                if (first < 0) first = i;
                last = i;
            }
            if (!Double.isNaN(pop[i])) top = Math.max(top, pop[i]);
            if (!Double.isNaN(rain[i])) total += rain[i];
        }
        String when = day == 0 ? "hoy" : "mañana";
        if (first < 0) {
            if (top >= 25) return "No creo que llueva " + when + ", aunque hay hasta un " + Math.round(top)
                    + "% de probabilidad. Un paraguas chico no está de más.";
            return "No, " + when + " no se ve lluvia. Puedes dejar el paraguas.";
        }
        String span = first == last ? "a las " + hourOf(time[first])
                : "entre las " + hourOf(time[first]) + " y " + until(hourOf(time[last]) + 1);
        String amount = total >= 10 ? "mucha agua" : total >= 2 ? "lluvia normal" : "algo de lluvia";
        return "Sí, lleva paraguas. Se viene " + amount + " " + span + (day == 0 ? "" : " de mañana")
                + ", con hasta " + Math.round(top) + "% de probabilidad.";
    }

    /** "las 18", o "la medianoche" en vez de "las 24". */
    static String until(int h) {
        return h >= 24 ? "la medianoche" : "las " + h;
    }

    /** "¿Necesito bloqueador?" */
    String uvAnswer(long now, int day) {
        int[] r = range(now, day);
        int first = -1, last = -1, peak = -1;
        for (int i = r[0]; i <= r[1]; i++) {
            if (Double.isNaN(uv[i])) continue;
            if (uv[i] >= 3) {
                if (first < 0) first = i;
                last = i;
            }
            if (peak < 0 || uv[i] > uv[peak]) peak = i;
        }
        if (peak < 0) return "No tengo el índice UV ahora.";
        if (first < 0) return day == 0 && hourOf(now) >= 17 ? "A esta hora ya no hace falta bloqueador."
                : "No hace falta bloqueador: el UV no pasa de " + Math.round(uv[peak]) + ".";
        return "Sí, ponte bloqueador entre las " + hourOf(time[first]) + " y " + until(hourOf(time[last]) + 1)
                + ". A las " + hourOf(time[peak]) + " llega a " + Math.round(uv[peak]) + ", " + uvName(uv[peak]) + "."
                + (uv[peak] >= 8 ? " A esa hora mejor a la sombra, con gorro y lentes." : "");
    }

    static String uvName(double v) {
        if (v < 3) return "bajo";
        if (v < 6) return "moderado";
        if (v < 8) return "alto";
        if (v < 11) return "muy alto";
        return "extremo";
    }

    static String aqiName(double v) {
        if (v <= 50) return "buena";
        if (v <= 100) return "regular";
        if (v <= 150) return "mala para personas sensibles";
        if (v <= 200) return "mala";
        if (v <= 300) return "muy mala";
        return "peligrosa";
    }

    /** "¿Cómo está el aire?" */
    String airAnswer(long now) {
        int i = index(now);
        if (i < 0 || Double.isNaN(aqi[i])) return "No tengo la calidad del aire de tu zona ahora.";
        int worst = i;
        int end = Math.min(aqi.length - 1, i + 12);
        for (int k = i; k <= end; k++) if (!Double.isNaN(aqi[k]) && aqi[k] > aqi[worst]) worst = k;
        String s = "El aire está " + aqiName(aqi[i]) + " (índice " + Math.round(aqi[i]) + ")";
        if (!Double.isNaN(pm25[i])) s += ", con " + Math.round(pm25[i]) + " microgramos de material fino";
        s += ".";
        if (worst != i && aqi[worst] > 100 && aqi[worst] - aqi[i] > 15) {
            s += " Empeora hacia las " + hourOf(time[worst]) + ", así que si vas a hacer deporte, mejor antes.";
        } else if (aqi[i] > 100) {
            s += " Mejor no hacer ejercicio afuera por ahora.";
        }
        return s;
    }

    /** "¿Qué me pongo?" */
    String clothesAnswer(long now, int day) {
        int[] r = range(now, day);
        double lo = 99, hi = -99, windTop = 0;
        boolean wet = false;
        for (int i = r[0]; i <= r[1]; i++) {
            double v = Double.isNaN(feels[i]) ? temp[i] : feels[i];
            if (Double.isNaN(v)) continue;
            int h = hourOf(time[i]);
            if (h >= 7 && h <= 22) {
                lo = Math.min(lo, v);
                hi = Math.max(hi, v);
            }
            if (rainy(pop[i], rain[i])) wet = true;
            if (!Double.isNaN(wind[i])) windTop = Math.max(windTop, wind[i]);
        }
        if (hi < -50) return "No tengo el pronóstico para eso.";
        String top;
        if (hi >= 28) top = "ropa liviana y fresca";
        else if (hi >= 22) top = "polera o camisa liviana";
        else if (hi >= 16) top = "algo de manga larga o un polerón";
        else if (hi >= 10) top = "chaqueta";
        else top = "parka y algo abrigado";
        StringBuilder b = new StringBuilder("Te diría ").append(top);
        if (hi - lo >= 9) b.append(", pero lleva algo para la tarde-noche: baja a ").append(Math.round(lo)).append(" grados");
        b.append(". Se va a sentir entre ").append(Math.round(lo)).append(" y ").append(Math.round(hi)).append(" grados");
        if (wet) b.append(", y lleva paraguas");
        if (windTop >= 35) b.append(". Va a haber viento fuerte");
        return b.append('.').toString();
    }

    /** "¿A qué hora tiendo la ropa?": el mejor tramo seco y con sol, hoy o mañana. */
    String laundryAnswer(long now) {
        for (int day = 0; day < 2; day++) {
            int[] r = range(now, day);
            int bestStart = -1, bestLen = 0, start = -1;
            for (int i = r[0]; i <= r[1] + 1; i++) {
                boolean ok = i <= r[1] && hourOf(time[i]) >= 8 && hourOf(time[i]) <= 19
                        && !rainy(pop[i], rain[i]) && (Double.isNaN(pop[i]) || pop[i] < 25);
                if (ok && start < 0) start = i;
                if (!ok && start >= 0) {
                    int len = i - start;
                    if (len > bestLen) {
                        bestLen = len;
                        bestStart = start;
                    }
                    start = -1;
                }
            }
            if (bestLen >= 3) {
                double sun = 0;
                for (int i = bestStart; i < bestStart + bestLen; i++) sun += Double.isNaN(cloud[i]) ? 50 : 100 - cloud[i];
                sun /= bestLen;
                return (day == 0 ? "Hoy" : "Mañana") + " entre las " + hourOf(time[bestStart]) + " y "
                        + until(hourOf(time[bestStart + bestLen - 1]) + 1) + " no llueve"
                        + (sun > 60 ? " y va a haber sol: buen momento para tender." : ", aunque va a estar nublado; se va a secar más lento.");
            }
        }
        return "Hoy y mañana se ve lluvia o humedad casi todo el día. Mejor tender adentro.";
    }

    /** Una línea corta para los buenos días. */
    String morningLine(long now) {
        StringBuilder b = new StringBuilder();
        if (!Double.isNaN(max)) b.append("Hoy máxima de ").append(Math.round(max)).append(" y mínima de ").append(Math.round(min)).append('.');
        String rainTxt = rainAnswer(now, 0);
        if (rainTxt.startsWith("Sí, ")) b.append(' ').append(Character.toUpperCase(rainTxt.charAt(4))).append(rainTxt.substring(5));
        int[] r = range(now, 0);
        double topUv = 0;
        for (int i = r[0]; i <= r[1]; i++) if (!Double.isNaN(uv[i])) topUv = Math.max(topUv, uv[i]);
        if (topUv >= 6) b.append(" El UV llega a ").append(Math.round(topUv)).append(", ").append(uvName(topUv)).append(": bloqueador.");
        int i = index(now);
        if (i >= 0 && !Double.isNaN(aqi[i]) && aqi[i] > 100) b.append(" El aire está ").append(aqiName(aqi[i])).append('.');
        return b.toString().trim();
    }
}
