package com.jueves.asistente;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lee las fechas que guardaste ("el cumpleaños de mi mamá es el 4 de mayo") para el buenos días. */
final class Birthdays {

    private Birthdays() {
    }

    private static final String[] MONTHS = {"enero", "febrero", "marzo", "abril", "mayo", "junio", "julio",
            "agosto", "septiembre", "octubre", "noviembre", "diciembre"};

    /** {día, mes 1..12} o null. Entiende "4 de mayo", "mayo 4", "04/05" y "4-5". */
    static int[] parse(String text) {
        String t = Places.plain(text).replace("setiembre", "septiembre");
        for (int m = 0; m < 12; m++) {
            Matcher a = Pattern.compile("\\b(\\d{1,2})\\s*(?:de\\s+)?" + MONTHS[m]).matcher(t);
            if (a.find()) return ok(Integer.parseInt(a.group(1)), m + 1);
            Matcher b = Pattern.compile(MONTHS[m] + "\\s+(\\d{1,2})\\b").matcher(t);
            if (b.find()) return ok(Integer.parseInt(b.group(1)), m + 1);
        }
        Matcher n = Pattern.compile("\\b(\\d{1,2})\\s*[/.-]\\s*(\\d{1,2})\\b").matcher(text);
        if (n.find()) return ok(Integer.parseInt(n.group(1)), Integer.parseInt(n.group(2)));
        return null;
    }

    private static int[] ok(int d, int m) {
        return d >= 1 && d <= 31 && m >= 1 && m <= 12 ? new int[]{d, m} : null;
    }

    /** "Hoy es el cumpleaños de Ana." si alguna fecha guardada cae hoy (o mañana), o null. */
    static String today(List<Memory.Fact> facts, long now) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        int d = c.get(Calendar.DAY_OF_MONTH), m = c.get(Calendar.MONTH) + 1;
        c.add(Calendar.DAY_OF_MONTH, 1);
        int d2 = c.get(Calendar.DAY_OF_MONTH), m2 = c.get(Calendar.MONTH) + 1;
        String todayLine = null, tomorrowLine = null;
        for (Memory.Fact f : facts) {
            if (!Memory.FECHAS.equals(f.branch)) continue;
            int[] dm = parse(f.value);
            if (dm == null) continue;
            String what = f.label.toLowerCase(Locale.ROOT).startsWith("tu ") ? "tu " + f.label.substring(3)
                    : "el " + Character.toLowerCase(f.label.charAt(0)) + f.label.substring(1);
            if (dm[0] == d && dm[1] == m && todayLine == null) {
                todayLine = f.label.startsWith("Tu cumplea") ? "Y hoy es tu cumpleaños. ¡Feliz cumpleaños!" : "Ojo, hoy es " + what + ".";
            } else if (dm[0] == d2 && dm[1] == m2 && tomorrowLine == null) {
                tomorrowLine = "Mañana es " + what + ".";
            }
        }
        return todayLine != null ? todayLine : tomorrowLine;
    }
}
