package com.jueves.asistente;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;

import java.util.ArrayList;
import java.util.List;

/**
 * Jueves en la pantalla de inicio del teléfono. Se puede agrandar o achicar
 * (de 1x1 hasta 4x4) y cambia de diseño según el espacio:
 * chico = solo el botón Hablar (y la hora si cabe); ancho = hora, fecha, el día
 * y dos botones; grande = además tus notas o tu lista de compras y tres botones.
 * Qué lista muestra se elige al ponerlo o con «Reconfigurar».
 * El clima es el último que vio la app, así que no gasta batería.
 */
public class JuevesWidget extends AppWidgetProvider {

    private static final String KEY_NOW = "widget_now";
    private static final String KEY_LINE = "widget_line";
    static final String SHOW_NOTES = "notes", SHOW_SHOPPING = "shopping", SHOW_DAY = "day";

    /** El que viene grande, con la lista. */
    public static class Big extends JuevesWidget {
    }

    /** El botón solo, de 1x1. */
    public static class Mini extends JuevesWidget {
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) draw(c, m, id);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle options) {
        draw(c, m, id);   // lo agrandaste o achicaste: cambia de diseño
    }

    @Override
    public void onDeleted(Context c, int[] ids) {
        for (int id : ids) Prefs.set(c, showKey(id), "");
    }

    static String showKey(int id) {
        return "widget_show_" + id;
    }

    /** Qué lista muestra este widget (lo que elegiste, o notas en el grande y el día en los demás). */
    static String showFor(Context c, int id, boolean big) {
        String s = Prefs.get(c, showKey(id), "");
        if (s.isEmpty()) return big ? SHOW_NOTES : SHOW_DAY;
        return s;
    }

    static void draw(Context c, AppWidgetManager m, int id) {
        try {
            Bundle o = m.getAppWidgetOptions(id);
            int w = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH);
            int h = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT);
            boolean big = false;
            android.appwidget.AppWidgetProviderInfo info = m.getAppWidgetInfo(id);
            if (info != null && info.provider != null && info.provider.getClassName().endsWith("$Big")) big = true;
            boolean mini = info != null && info.provider != null && info.provider.getClassName().endsWith("$Mini");
            m.updateAppWidget(id, build(c, id, w, h, big, mini));
        } catch (Exception ignored) {
            // Un widget que no se pudo dibujar no debe cerrar nada.
        }
    }

    /** Guarda el clima de ahora y redibuja los widgets que haya puestos. */
    static void save(Context c, String now, String line) {
        Prefs.set(c, KEY_NOW, now == null ? "" : now);
        Prefs.set(c, KEY_LINE, line == null ? "" : line);
        refresh(c);
    }

    static void refresh(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            if (m == null) return;
            for (Class<?> k : new Class<?>[]{JuevesWidget.class, Big.class, Mini.class}) {
                int[] ids = m.getAppWidgetIds(new ComponentName(c, k));
                if (ids != null) for (int id : ids) draw(c, m, id);
            }
        } catch (Exception ignored) {
        }
    }

    /** Qué diseño le toca según su tamaño en dp: 0 chico, 1 ancho, 2 grande. */
    static int shape(int widthDp, int heightDp, boolean big, boolean mini) {
        if (widthDp <= 0 || heightDp <= 0) return mini ? 0 : big ? 2 : 1;   // aún sin medidas: el de fábrica
        if (widthDp < 180) return 0;
        if (heightDp < 240) return 1;   // la lista necesita alto: más bajo queda el del día, sin cortar los botones
        return 2;
    }

    /** Cuántas líneas de la lista caben en el grande. */
    static int listLines(int heightDp) {
        if (heightDp <= 0) return 4;
        return Math.max(1, Math.min(12, (heightDp - 230) / 20 + 1));
    }

    static RemoteViews build(Context c, int id, int widthDp, int heightDp, boolean big, boolean mini) {
        int shape = shape(widthDp, heightDp, big, mini);
        String show = showFor(c, id, big || shape == 2);
        if (shape == 2 && show.equals(SHOW_DAY)) shape = 1;   // elegiste solo el día: no hace falta la lista
        int layout = shape == 0 ? R.layout.widget_jueves_small : shape == 1 ? R.layout.widget_jueves : R.layout.widget_jueves_big;
        RemoteViews v = new RemoteViews(c.getPackageName(), layout);
        v.setOnClickPendingIntent(R.id.wRoot, go(c, null, 0));
        v.setOnClickPendingIntent(R.id.wTalk, go(c, "talk", 1));
        if (shape == 0) {
            // la hora solo si el widget es más ancho que el botón
            v.setViewVisibility(R.id.wClock, widthDp >= 110 ? View.VISIBLE : View.GONE);
            return v;
        }
        String now = Prefs.get(c, KEY_NOW, "");
        String line = Prefs.get(c, KEY_LINE, "");
        v.setTextViewText(R.id.wTemp, now);
        v.setTextViewText(R.id.wLine, line.isEmpty() ? "Toca para abrir Jueves" : line);
        v.setOnClickPendingIntent(R.id.wWrite, go(c, "write", 2));
        if (shape == 2) {
            boolean shopping = show.equals(SHOW_SHOPPING);
            List<String> items = lines(c, shopping ? Prefs.KEY_SHOPPING : Prefs.KEY_NOTES);
            v.setTextViewText(R.id.wListTitle, (shopping ? "Por comprar" : "Tus notas")
                    + (items.isEmpty() ? "" : " · " + items.size()));
            v.setTextViewText(R.id.wList, listText(items, listLines(heightDp), shopping));
            v.setInt(R.id.wList, "setMaxLines", listLines(heightDp));
            v.setOnClickPendingIntent(R.id.wLists, go(c, "lists", 3));
        }
        return v;
    }

    static List<String> lines(Context c, String key) {
        List<String> out = new ArrayList<>();
        String raw = Prefs.get(c, key, "");
        if (!raw.isEmpty()) for (String s : raw.split("\n")) if (!s.trim().isEmpty()) out.add(s.trim());
        return out;
    }

    static String listText(List<String> items, int max, boolean shopping) {
        if (items.isEmpty()) return shopping ? "Nada por comprar. Dile «Jueves, agrega pan a la lista»."
                : "Sin notas. Dile «Jueves, anota que…».";
        StringBuilder b = new StringBuilder();
        int n = Math.min(items.size(), max);
        for (int i = 0; i < n; i++) {
            if (i > 0) b.append('\n');
            if (i == n - 1 && items.size() > n) {
                b.append("… y ").append(items.size() - n + 1).append(" más");
                break;
            }
            b.append(shopping ? "○  " : "•  ").append(items.get(i));
        }
        return b.toString();
    }

    private static PendingIntent go(Context c, String what, int code) {
        Intent i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (what != null) i.setAction(MainActivity.ACTION_GO).putExtra(MainActivity.EXTRA_GO, what);
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
