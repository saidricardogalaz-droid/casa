package com.jueves.asistente;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Recordatorios por lugar: "recuérdame comprar pan cuando llegue al super" o
 * "cuando salga de la casa recuérdame llevar las llaves". Usa los lugares que
 * guardaste con nombre ("guarda este lugar como super") y el aviso de
 * cercanía del propio teléfono, que gasta muy poca batería. Todo queda en el
 * teléfono; cuando llegas sale una notificación y el recordatorio se borra.
 */
final class PlaceReminders {

    private PlaceReminders() {
    }

    static final String KEY = "place_reminders";
    static final String CHANNEL = "lugares";
    static final float RADIUS_M = 150;

    static final class Item {
        int id;
        String text, place;
        double lat, lon;
        boolean arrive;
    }

    // ------------------------------------------------------------------ frases

    private static final String WHEN_IN = "(?:cuando|apenas|en cuanto|al) (?:llegue|este|entre|estemos|lleguemos|llegar|estar|vuelva|regrese|pase) (?:a |al |en |en el |en la |a la |por |por el |por la )?";
    private static final String WHEN_OUT = "(?:cuando|apenas|en cuanto|al) (?:salga|me vaya|salgamos|salir|irme) (?:de |del |de la )?";
    private static final Pattern A = Pattern.compile("^(?:recuerdame|recordarme|avisame|acuerdame) (?:que |de )?(.+?) (" + WHEN_IN + "|" + WHEN_OUT + ")(.+)$");
    private static final Pattern B = Pattern.compile("^(" + WHEN_IN + "|" + WHEN_OUT + ")(.+?),? (?:recuerdame|avisame|acuerdame) (?:que |de )?(.+)$");

    private static final Pattern D = Pattern.compile("^(?:recuerdame|avisame|acuerdame) (" + WHEN_IN + "|" + WHEN_OUT + ")"
            + "((?:mi |la |el )?(?:casa|trabajo|pega|oficina|colegio|liceo|escuela|universidad|u|super|supermercado|gimnasio|gym"
            + "|mall|farmacia|feria|iglesia|clinica|hospital|parque|playa|plaza)(?: de \\w+)?) (.{3,})$");
    // «recuérdame en la casa sacar la basura»: al llegar a ese lugar.
    private static final Pattern E = Pattern.compile("^(?:recuerdame|avisame|acuerdame) (en )"
            + "((?:mi |la |el )?(?:casa|trabajo|pega|oficina|colegio|liceo|escuela|universidad|super|supermercado|gimnasio|gym"
            + "|mall|farmacia|feria|iglesia|clinica|hospital|parque|playa|plaza)(?: de \\w+)?) (?!\\d)(.{3,})$");
    private static final Pattern C = Pattern.compile("^(?:recuerdame|avisame|acuerdame) (" + WHEN_IN + "|" + WHEN_OUT + ")(.+?) (?:que|de|para) (.+)$");

    /** {qué recordar, lugar, "1" al llegar o "0" al salir}, o null. */
    static String[] parse(String plain) {
        String t = plain.replaceAll("[,.]", " ").replaceAll("\\s+", " ").trim();
        Matcher m = A.matcher(t);
        if (m.matches()) return new String[]{task(m.group(1)), clean(m.group(3)), m.group(2).matches(".*(salga|vaya|salir|irme).*") ? "0" : "1"};
        m = B.matcher(t);
        if (m.matches()) return new String[]{task(m.group(3)), clean(m.group(2)), m.group(1).matches(".*(salga|vaya|salir|irme).*") ? "0" : "1"};
        m = C.matcher(t);
        if (m.matches()) return new String[]{task(m.group(3)), clean(m.group(2)), m.group(1).matches(".*(salga|vaya|salir|irme).*") ? "0" : "1"};
        // «recuérdame cuando llegue a la casa comprar pan»: el lugar es una o dos palabras, lo demás es la tarea.
        m = D.matcher(t);
        if (m.matches()) return new String[]{task(m.group(3)), clean(m.group(2)), m.group(1).matches(".*(salga|vaya|salir|irme).*") ? "0" : "1"};
        m = E.matcher(t);
        if (m.matches()) return new String[]{task(m.group(3)), clean(m.group(2)), "1"};
        return null;
    }

    private static String task(String s) {
        return s.trim().replaceFirst("^(tengo que|debo|hay que) ", "");
    }

    private static String clean(String place) {
        return place.replaceFirst("^(mi|el|la|los|las) ", "").replaceAll("\\b(por favor|jueves)\\b", "").trim();
    }

    static boolean isHere(String place) {
        return place.matches("(aqui|aca|este lugar|esta ubicacion|donde estoy)");
    }

    static boolean asksList(String plain) {
        return plain.matches(".*\\b(recordatorios (de|por) lugar|que recordatorios (tengo|hay) (de|por|con) lugar|que me ibas a recordar al llegar)\\b.*");
    }

    static boolean asksClear(String plain) {
        return plain.matches(".*\\b(borra|elimina|quita|cancela)( todos)? (los )?recordatorios (de|por) lugar\\b.*");
    }

    // ------------------------------------------------------------------ guardar

    static synchronized List<Item> list(Context c) {
        return decode(Prefs.get(c, KEY, ""));
    }

    static List<Item> decode(String raw) {
        List<Item> out = new ArrayList<>();
        for (String line : raw.split("\n")) {
            String[] p = line.split("\t");
            if (p.length < 6) continue;
            try {
                Item i = new Item();
                i.id = Integer.parseInt(p[0]);
                i.arrive = p[1].equals("1");
                i.lat = Double.parseDouble(p[2]);
                i.lon = Double.parseDouble(p[3]);
                i.place = p[4];
                i.text = p[5];
                out.add(i);
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    static String encode(List<Item> list) {
        StringBuilder b = new StringBuilder();
        for (Item i : list) {
            b.append(i.id).append('\t').append(i.arrive ? "1" : "0").append('\t').append(i.lat).append('\t').append(i.lon)
                    .append('\t').append(i.place.replace('\t', ' ')).append('\t').append(i.text.replace('\t', ' ').replace('\n', ' ')).append('\n');
        }
        return b.toString();
    }

    static synchronized Item add(Context c, String text, String place, double lat, double lon, boolean arrive) {
        List<Item> all = list(c);
        int id = 1;
        for (Item i : all) id = Math.max(id, i.id + 1);
        Item it = new Item();
        it.id = id;
        it.text = text;
        it.place = place;
        it.lat = lat;
        it.lon = lon;
        it.arrive = arrive;
        all.add(it);
        Prefs.set(c, KEY, encode(all));
        register(c, it);
        return it;
    }

    static synchronized void remove(Context c, int id) {
        List<Item> all = list(c);
        List<Item> keep = new ArrayList<>();
        for (Item i : all) {
            if (i.id == id) unregister(c, i);
            else keep.add(i);
        }
        Prefs.set(c, KEY, encode(keep));
    }

    static synchronized int clear(Context c) {
        List<Item> all = list(c);
        for (Item i : all) unregister(c, i);
        Prefs.set(c, KEY, "");
        return all.size();
    }

    // ------------------------------------------------------------------ aviso del teléfono

    static boolean canWatch(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Si el teléfono puede avisar con la app cerrada (Android 10 en adelante lo pide aparte). */
    static boolean canWatchClosed(Context c) {
        return Build.VERSION.SDK_INT < 29
                || c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private static PendingIntent intent(Context c, Item i) {
        Intent in = new Intent(c, Receiver.class).putExtra("id", i.id).setAction("jueves.lugar." + i.id);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        return PendingIntent.getBroadcast(c, 4000 + i.id, in, flags);
    }

    @SuppressWarnings("MissingPermission")
    static void register(Context c, Item i) {
        if (!canWatch(c)) return;
        try {
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            lm.addProximityAlert(i.lat, i.lon, RADIUS_M, -1, intent(c, i));
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("MissingPermission")
    private static void unregister(Context c, Item i) {
        try {
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            lm.removeProximityAlert(intent(c, i));
        } catch (Exception ignored) {
        }
    }

    /** Vuelve a poner los avisos (al abrir la app o después de reiniciar el teléfono). */
    static void registerAll(Context c) {
        for (Item i : list(c)) register(c, i);
    }

    static String listText(Context c) {
        List<Item> all = list(c);
        if (all.isEmpty()) return "No tienes recordatorios por lugar.";
        StringBuilder b = new StringBuilder(all.size() == 1 ? "Tienes uno: " : "Tienes " + all.size() + ": ");
        for (int k = 0; k < all.size() && k < 5; k++) {
            Item i = all.get(k);
            if (k > 0) b.append(k == Math.min(all.size(), 5) - 1 ? " y " : "; ");
            b.append(i.text).append(i.arrive ? " al llegar a " : " al salir de ").append(i.place);
        }
        return b.append('.').toString();
    }

    /** Recibe el aviso de cercanía y muestra la notificación. */
    public static class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent in) {
            if (Intent.ACTION_BOOT_COMPLETED.equals(in.getAction())) {
                registerAll(c);
                return;
            }
            int id = in.getIntExtra("id", -1);
            boolean entering = in.getBooleanExtra(LocationManager.KEY_PROXIMITY_ENTERING, true);
            Item hit = null;
            for (Item i : list(c)) if (i.id == id) hit = i;
            if (hit == null || hit.arrive != entering || Mute.on(c)) return;
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Recordatorios por lugar", NotificationManager.IMPORTANCE_HIGH));
            Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            PendingIntent tap = PendingIntent.getActivity(c, 5000 + id, open, PendingIntent.FLAG_IMMUTABLE);
            android.app.Notification n = new android.app.Notification.Builder(c, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle((hit.arrive ? "Llegaste a " : "Saliste de ") + hit.place)
                    .setContentText("Te recuerdo: " + hit.text)
                    .setStyle(new android.app.Notification.BigTextStyle().bigText("Te recuerdo: " + hit.text))
                    .setContentIntent(tap)
                    .setAutoCancel(true)
                    .build();
            try {
                nm.notify(6000 + id, n);
            } catch (SecurityException ignored) {
            }
            remove(c, id);
        }
    }
}
