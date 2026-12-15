package com.jueves.asistente;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.provider.AlarmClock;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Locale;

/**
 * Alarma y temporizador con el diseño de Jueves: ruedas grandes para elegir la hora, atajos
 * de un toque, los días que se repite y un nombre opcional. Se lo pasan directo a la app de
 * reloj del teléfono, igual que cuando se lo pides hablando.
 */
final class ClockSheets {

    private ClockSheets() {
    }

    private static final String KEY_LAST_ALARM = "last_alarm";

    // ------------------------------------------------------------ alarma

    static void alarm(Activity a) {
        final float dp = a.getResources().getDisplayMetrics().density;
        LinearLayout body = column(a);

        // La hora: dos ruedas y los dos puntos al medio
        LinearLayout wheels = new LinearLayout(a);
        wheels.setGravity(Gravity.CENTER);
        final WheelView hours = new WheelView(a);
        hours.setRange(0, 23);
        final WheelView mins = new WheelView(a);
        mins.setRange(0, 59);
        TextView colon = label(a, ":", 34, R.color.muted);
        colon.setTypeface(Fonts.light(a));
        colon.setPadding(Math.round(4 * dp), 0, Math.round(4 * dp), Math.round(3 * dp));
        wheels.addView(hours);
        wheels.addView(colon);
        wheels.addView(mins);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1, -2);
        wlp.topMargin = Math.round(12 * dp);
        body.addView(wheels, wlp);

        final TextView when = label(a, "", 14, R.color.accent2);
        when.setGravity(Gravity.CENTER);
        when.setTypeface(Fonts.mono(a));
        when.setPadding(0, Math.round(6 * dp), 0, Math.round(14 * dp));
        body.addView(when, new LinearLayout.LayoutParams(-1, -2));

        // Días que se repite
        body.addView(caption(a, "SE REPITE"));
        final String[] dayNames = {"L", "M", "M", "J", "V", "S", "D"};
        final int[] dayIds = {Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY,
                Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY};
        final boolean[] on = new boolean[7];
        LinearLayout days = new LinearLayout(a);
        days.setGravity(Gravity.CENTER);
        final TextView[] dayViews = new TextView[7];
        final Runnable[] refresh = new Runnable[1];
        for (int i = 0; i < 7; i++) {
            final int idx = i;
            TextView d = label(a, dayNames[i], 15, R.color.text);
            d.setTypeface(Fonts.medium(a));
            d.setGravity(Gravity.CENTER);
            d.setContentDescription(new String[]{"lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo"}[i]);
            d.setOnClickListener(v -> {
                on[idx] = !on[idx];
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                refresh[0].run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Math.round(40 * dp), 1);
            lp.setMargins(Math.round(2.5f * dp), 0, Math.round(2.5f * dp), 0);
            days.addView(d, lp);
            dayViews[i] = d;
        }
        body.addView(days, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout dayShort = chipsRow(a);
        final TextView weekdays = chip(a, "Lun a vie");
        final TextView everyday = chip(a, "Todos");
        final TextView once = chip(a, "Una vez");
        dayShort.addView(once);
        dayShort.addView(weekdays);
        dayShort.addView(everyday);
        once.setOnClickListener(v -> {
            java.util.Arrays.fill(on, false);
            refresh[0].run();
        });
        weekdays.setOnClickListener(v -> {
            for (int i = 0; i < 7; i++) on[i] = i < 5;
            refresh[0].run();
        });
        everyday.setOnClickListener(v -> {
            java.util.Arrays.fill(on, true);
            refresh[0].run();
        });
        body.addView(scroll(a, dayShort));

        // Atajos
        body.addView(caption(a, "ATAJOS"));
        LinearLayout quick = chipsRow(a);
        final int[][] presets = {{6, 0}, {6, 30}, {7, 0}, {7, 30}, {8, 0}};
        TextView in30 = chip(a, "En 30 min");
        TextView in60 = chip(a, "En 1 hora");
        quick.addView(in30);
        quick.addView(in60);
        in30.setOnClickListener(v -> setIn(hours, mins, 30));
        in60.setOnClickListener(v -> setIn(hours, mins, 60));
        for (int[] p : presets) {
            TextView c = chip(a, String.format(Locale.ROOT, "%d:%02d", p[0], p[1]));
            c.setOnClickListener(v -> {
                hours.setValue(p[0], true);
                mins.setValue(p[1], true);
            });
            quick.addView(c);
        }
        body.addView(scroll(a, quick));

        // Nombre
        final EditText name = field(a, "Nombre (opcional)");
        body.addView(name);

        refresh[0] = () -> {
            int count = 0;
            for (int i = 0; i < 7; i++) {
                dayViews[i].setBackground(round(on[i] ? a.getColor(R.color.accent) : 0x00000000, 20 * dp,
                        on[i] ? 0 : a.getColor(R.color.line), dp));
                dayViews[i].setTextColor(on[i] ? 0xFF03080D : a.getColor(R.color.text));
                if (on[i]) count++;
            }
            once.setSelected(count == 0);
            weekdays.setSelected(count == 5 && on[0] && on[4] && !on[5]);
            everyday.setSelected(count == 7);
            for (TextView t : new TextView[]{once, weekdays, everyday}) styleChip(a, t);
            when.setText(whenText(hours.value(), mins.value(), on));
        };
        WheelView.Listener l = (w, v) -> refresh[0].run();
        hours.setListener(l);
        mins.setListener(l);

        // Parte en la última hora que usaste, o en una hora redonda cercana.
        int[] last = lastAlarm(a);
        Calendar now = Calendar.getInstance();
        if (last != null) {
            hours.setValue(last[0], false);
            mins.setValue(last[1], false);
        } else {
            now.add(Calendar.MINUTE, 60);
            hours.setValue(now.get(Calendar.HOUR_OF_DAY), false);
            mins.setValue(0, false);
        }
        refresh[0].run();

        new JDialog.Builder(a)
                .setIcon(R.drawable.ic_alarm)
                .setTitle("Nueva alarma")
                .setView(body)
                .setPositiveButton("Poner alarma", (d, w) -> {
                    int h = hours.value(), m = mins.value();
                    ArrayList<Integer> list = new ArrayList<>();
                    for (int i = 0; i < 7; i++) if (on[i]) list.add(dayIds[i]);
                    String label = name.getText().toString().trim();
                    Intent i = new Intent(AlarmClock.ACTION_SET_ALARM)
                            .putExtra(AlarmClock.EXTRA_HOUR, h)
                            .putExtra(AlarmClock.EXTRA_MINUTES, m)
                            .putExtra(AlarmClock.EXTRA_MESSAGE, label.isEmpty() ? "Jueves" : label)
                            .putExtra(AlarmClock.EXTRA_SKIP_UI, true);
                    if (!list.isEmpty()) i.putExtra(AlarmClock.EXTRA_DAYS, list);
                    Prefs.set(a, KEY_LAST_ALARM, h + ":" + m);
                    if (start(a, i)) {
                        Aviso.make(a, "Alarma a las " + TextTools.clockText(h, m) + ". " + whenText(h, m, on),
                                Toast.LENGTH_LONG).show();
                        Sounds.play(a, Sounds.DONE);
                    } else {
                        Aviso.make(a, "No encontré una app de reloj en el teléfono.", Toast.LENGTH_LONG).show();
                    }
                })
                .setNeutralButton("Ver mis alarmas", (d, w) -> {
                    if (!start(a, new Intent(AlarmClock.ACTION_SHOW_ALARMS)))
                        Aviso.make(a, "No encontré una app de reloj en el teléfono.", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    interface TimeChosen { void on(int h, int m); }

    /** Elegir una hora con las mismas ruedas de la alarma (en vez del reloj de Android). */
    static void pickTime(Activity a, String title, int icon, int h0, int m0, String ok, TimeChosen done) {
        final float dp = a.getResources().getDisplayMetrics().density;
        LinearLayout body = column(a);
        LinearLayout wheels = new LinearLayout(a);
        wheels.setGravity(Gravity.CENTER);
        final WheelView hours = new WheelView(a);
        hours.setRange(0, 23);
        final WheelView mins = new WheelView(a);
        mins.setRange(0, 59);
        TextView colon = label(a, ":", 34, R.color.muted);
        colon.setTypeface(Fonts.light(a));
        colon.setPadding(Math.round(4 * dp), 0, Math.round(4 * dp), Math.round(3 * dp));
        wheels.addView(hours);
        wheels.addView(colon);
        wheels.addView(mins);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1, -2);
        wlp.topMargin = Math.round(12 * dp);
        body.addView(wheels, wlp);
        hours.setValue(h0, false);
        mins.setValue(m0, false);
        new JDialog.Builder(a)
                .setIcon(icon)
                .setTitle(title)
                .setView(body)
                .setPositiveButton(ok, (d, w) -> done.on(hours.value(), mins.value()))
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private static void setIn(WheelView hours, WheelView mins, int minutes) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.MINUTE, minutes);
        hours.setValue(c.get(Calendar.HOUR_OF_DAY), true);
        mins.setValue(c.get(Calendar.MINUTE), true);
    }

    private static int[] lastAlarm(Activity a) {
        String s = Prefs.get(a, KEY_LAST_ALARM, "");
        String[] p = s.split(":");
        if (p.length != 2) return null;
        try {
            int h = Integer.parseInt(p[0]), m = Integer.parseInt(p[1]);
            return h >= 0 && h < 24 && m >= 0 && m < 60 ? new int[]{h, m} : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** "Suena en 7 h 12 min" o "Suena lunes a viernes". */
    static String whenText(int h, int m, boolean[] on) {
        int count = 0;
        for (boolean b : on) if (b) count++;
        if (count == 7) return "Suena todos los días";
        if (count == 5 && on[0] && on[1] && on[2] && on[3] && on[4]) return "Suena de lunes a viernes";
        if (count == 2 && on[5] && on[6]) return "Suena los fines de semana";
        if (count > 0) {
            String[] names = {"lun", "mar", "mié", "jue", "vie", "sáb", "dom"};
            StringBuilder b = new StringBuilder("Suena ");
            int k = 0;
            for (int i = 0; i < 7; i++) {
                if (!on[i]) continue;
                if (k > 0) b.append(k == count - 1 ? " y " : ", ");
                b.append(names[i]);
                k++;
            }
            return b.toString();
        }
        Calendar now = Calendar.getInstance();
        Calendar at = (Calendar) now.clone();
        at.set(Calendar.HOUR_OF_DAY, h);
        at.set(Calendar.MINUTE, m);
        at.set(Calendar.SECOND, 0);
        if (!at.after(now)) at.add(Calendar.DAY_OF_MONTH, 1);
        long mins = (at.getTimeInMillis() - now.getTimeInMillis() + 59_999) / 60_000;
        long hh = mins / 60, mm = mins % 60;
        String in = hh == 0 ? mm + " min" : mm == 0 ? hh + (hh == 1 ? " hora" : " horas") : hh + " h " + mm + " min";
        return "Suena en " + in;
    }

    // ------------------------------------------------------------ temporizador

    static void timer(Activity a) {
        final float dp = a.getResources().getDisplayMetrics().density;
        LinearLayout body = column(a);

        LinearLayout wheels = new LinearLayout(a);
        wheels.setGravity(Gravity.CENTER);
        final WheelView hh = new WheelView(a);
        hh.setRange(0, 23);
        final WheelView mm = new WheelView(a);
        mm.setRange(0, 59);
        final WheelView ss = new WheelView(a);
        ss.setRange(0, 59);
        int narrow = Math.round(70 * dp);
        wheels.addView(hh, new LinearLayout.LayoutParams(narrow, -2));
        wheels.addView(unit(a, "h"));
        wheels.addView(mm, new LinearLayout.LayoutParams(narrow, -2));
        wheels.addView(unit(a, "min"));
        wheels.addView(ss, new LinearLayout.LayoutParams(narrow, -2));
        wheels.addView(unit(a, "s"));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1, -2);
        wlp.topMargin = Math.round(12 * dp);
        body.addView(wheels, wlp);

        final TextView total = label(a, "", 14, R.color.accent2);
        total.setGravity(Gravity.CENTER);
        total.setTypeface(Fonts.mono(a));
        total.setPadding(0, Math.round(6 * dp), 0, Math.round(14 * dp));
        body.addView(total, new LinearLayout.LayoutParams(-1, -2));

        body.addView(caption(a, "ATAJOS"));
        LinearLayout quick = chipsRow(a);
        final int[] presets = {60, 180, 300, 600, 900, 1200, 1800, 3600};
        final String[] names = {"1 min", "3 min", "5 min", "10 min", "15 min", "20 min", "30 min", "1 hora"};
        for (int i = 0; i < presets.length; i++) {
            final int sec = presets[i];
            TextView c = chip(a, names[i]);
            c.setOnClickListener(v -> {
                hh.setValue(sec / 3600, true);
                mm.setValue(sec % 3600 / 60, true);
                ss.setValue(sec % 60, true);
            });
            quick.addView(c);
        }
        body.addView(scroll(a, quick));

        final EditText name = field(a, "¿Para qué? (opcional)");
        body.addView(name);

        Runnable refresh = () -> {
            int sec = hh.value() * 3600 + mm.value() * 60 + ss.value();
            if (sec == 0) {
                total.setText("Elige cuánto tiempo");
                return;
            }
            Calendar end = Calendar.getInstance();
            end.add(Calendar.SECOND, sec);
            total.setText(String.format(Locale.ROOT, "%s · termina a las %d:%02d", TextTools.durationText(sec),
                    end.get(Calendar.HOUR_OF_DAY), end.get(Calendar.MINUTE)));
        };
        WheelView.Listener l = (w, v) -> refresh.run();
        hh.setListener(l);
        mm.setListener(l);
        ss.setListener(l);
        int last = 300;
        try {
            last = Integer.parseInt(Prefs.get(a, "last_timer", "300"));
        } catch (NumberFormatException ignored) {
        }
        if (last <= 0 || last >= 86400) last = 300;
        hh.setValue(last / 3600, false);
        mm.setValue(last % 3600 / 60, false);
        ss.setValue(last % 60, false);
        refresh.run();

        new JDialog.Builder(a)
                .setIcon(R.drawable.ic_q_timer)
                .setTitle("Temporizador")
                .setView(body)
                .setPositiveButton("Empezar", (d, w) -> {
                    int sec = hh.value() * 3600 + mm.value() * 60 + ss.value();
                    if (sec <= 0) {
                        Aviso.make(a, "Elige al menos un segundo.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String label = name.getText().toString().trim();
                    Prefs.set(a, "last_timer", String.valueOf(sec));
                    Intent i = new Intent(AlarmClock.ACTION_SET_TIMER)
                            .putExtra(AlarmClock.EXTRA_LENGTH, sec)
                            .putExtra(AlarmClock.EXTRA_MESSAGE, label.isEmpty() ? "Jueves" : label)
                            .putExtra(AlarmClock.EXTRA_SKIP_UI, true);
                    if (start(a, i)) {
                        Aviso.make(a, "Temporizador de " + TextTools.durationText(sec)
                                + (label.isEmpty() ? "" : " para " + label) + ".", Toast.LENGTH_LONG).show();
                        Sounds.play(a, Sounds.DONE);
                    } else {
                        Aviso.make(a, "No encontré una app de reloj en el teléfono.", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ------------------------------------------------------------ piezas

    private static boolean start(Activity a, Intent i) {
        try {
            if (i.resolveActivity(a.getPackageManager()) == null) return false;
            a.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static LinearLayout column(Activity a) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(0, Math.round(8 * a.getResources().getDisplayMetrics().density), 0, 0);
        return l;
    }

    static TextView label(Activity a, String s, float sp, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(a.getColor(color));
        return t;
    }

    static TextView unit(Activity a, String s) {
        TextView t = label(a, s, 13, R.color.muted);
        t.setTypeface(Fonts.mono(a));
        t.setPadding(0, 0, Math.round(6 * a.getResources().getDisplayMetrics().density), 0);
        return t;
    }

    static TextView caption(Activity a, String s) {
        TextView t = label(a, s, 11, R.color.muted);
        t.setTypeface(Fonts.mono(a));
        t.setLetterSpacing(0.12f);
        float dp = a.getResources().getDisplayMetrics().density;
        t.setPadding(Math.round(2 * dp), Math.round(10 * dp), 0, Math.round(8 * dp));
        return t;
    }

    static LinearLayout chipsRow(Activity a) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    static HorizontalScrollView scroll(Activity a, View inside) {
        HorizontalScrollView s = new HorizontalScrollView(a);
        s.setHorizontalScrollBarEnabled(false);
        s.setOverScrollMode(View.OVER_SCROLL_NEVER);
        s.addView(inside);
        return s;
    }

    static TextView chip(Activity a, String s) {
        float dp = a.getResources().getDisplayMetrics().density;
        TextView t = label(a, s, 14, R.color.text);
        t.setTypeface(Fonts.medium(a));
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Math.round(14 * dp), 0, Math.round(14 * dp), 0);
        t.setMinHeight(Math.round(36 * dp));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Math.round(36 * dp));
        lp.rightMargin = Math.round(8 * dp);
        t.setLayoutParams(lp);
        styleChip(a, t);
        t.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN)
                v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(70).start();
            else if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP
                    || e.getActionMasked() == android.view.MotionEvent.ACTION_CANCEL)
                v.animate().scaleX(1f).scaleY(1f).setDuration(160).start();
            return false;
        });
        return t;
    }

    static void styleChip(Activity a, TextView t) {
        float dp = a.getResources().getDisplayMetrics().density;
        boolean sel = t.isSelected();
        t.setBackground(round(sel ? 0x2627DDEE : 0xFF0A1F29, 18 * dp, a.getColor(sel ? R.color.accent : R.color.line), dp));
        t.setTextColor(a.getColor(sel ? R.color.accent : R.color.text));
    }

    static EditText field(Activity a, String hint) {
        float dp = a.getResources().getDisplayMetrics().density;
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        e.setTextColor(a.getColor(R.color.text));
        e.setHintTextColor(a.getColor(R.color.muted));
        e.setBackground(round(0xFF0A141B, 16 * dp, a.getColor(R.color.line), dp));
        e.setPadding(Math.round(16 * dp), Math.round(12 * dp), Math.round(16 * dp), Math.round(12 * dp));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Math.round(16 * dp);
        e.setLayoutParams(lp);
        return e;
    }

    static GradientDrawable round(int fill, float radius, int stroke, float dp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        if (stroke != 0) g.setStroke(Math.max(1, Math.round(dp)), stroke);
        return g;
    }
}
