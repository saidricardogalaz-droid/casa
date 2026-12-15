package com.jueves.asistente;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Dos hojas que juntan cosas que antes estaban repartidas:
 * "Notas y lista" (lista de compras y notas, las mismas que maneja la voz) y
 * "Mis lugares" (el auto, los lugares guardados y los avisos al llegar).
 */
final class Sheets {

    private Sheets() {
    }

    /** Lo que ya marcaste en la lista de compras (se queda abajo, tachado). */
    static final String KEY_SHOPPING_DONE = "shopping_done";

    // =============================================================== notas y lista

    static void lists(Activity a) {
        lists(a, Prefs.get(a, "lists_tab", "compras").equals("notas"));
    }

    private static void lists(Activity a, boolean notes) {
        float dp = a.getResources().getDisplayMetrics().density;
        LinearLayout root = ClockSheets.column(a);

        LinearLayout tabs = ClockSheets.chipsRow(a);
        TextView tShop = ClockSheets.chip(a, "Compras");
        TextView tNotes = ClockSheets.chip(a, "Notas");
        tabs.addView(tShop);
        tabs.addView(tNotes);
        root.addView(tabs);

        LinearLayout addRow = new LinearLayout(a);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        addRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText input = ClockSheets.field(a, "");
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        addRow.setPadding(0, Math.round(14 * dp), 0, 0);
        input.setMinHeight(Math.round(50 * dp));
        addRow.addView(input, new LinearLayout.LayoutParams(0, Math.round(50 * dp), 1f));
        ImageView plus = new ImageView(a);
        plus.setImageResource(R.drawable.ic_plus);
        plus.setColorFilter(0xFF03080D);
        plus.setScaleType(ImageView.ScaleType.CENTER);
        plus.setBackground(ClockSheets.round(a.getColor(R.color.accent), 16 * dp, 0, dp));
        plus.setContentDescription("Agregar");
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(Math.round(50 * dp), Math.round(50 * dp));
        plp.leftMargin = Math.round(8 * dp);
        addRow.addView(plus, plp);
        root.addView(addRow);

        TextView summary = ClockSheets.caption(a, "");
        root.addView(summary);
        LinearLayout rows = new LinearLayout(a);
        rows.setOrientation(LinearLayout.VERTICAL);
        root.addView(rows);
        TextView hint = ClockSheets.label(a, "", 13.5f, R.color.muted);
        hint.setLineSpacing(3 * dp, 1f);
        hint.setPadding(Math.round(2 * dp), Math.round(10 * dp), 0, 0);
        root.addView(hint);

        boolean[] tab = {notes};
        Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            tShop.setSelected(!tab[0]);
            tNotes.setSelected(tab[0]);
            ClockSheets.styleChip(a, tShop);
            ClockSheets.styleChip(a, tNotes);
            input.setHint(tab[0] ? "Escribe una nota" : "Agregar a la lista (leche, pan…)");
            rows.removeAllViews();
            if (tab[0]) fillNotes(a, rows, summary, hint, fill[0]);
            else fillShopping(a, rows, summary, hint, fill[0]);
        };
        tShop.setOnClickListener(v -> {
            tab[0] = false;
            Prefs.set(a, "lists_tab", "compras");
            fill[0].run();
        });
        tNotes.setOnClickListener(v -> {
            tab[0] = true;
            Prefs.set(a, "lists_tab", "notas");
            fill[0].run();
        });
        Runnable add = () -> {
            String t = input.getText().toString().trim();
            if (t.isEmpty()) return;
            if (tab[0]) {
                List<String> n = lines(a, Prefs.KEY_NOTES);
                n.add(t);
                Prefs.set(a, Prefs.KEY_NOTES, String.join("\n", n));
            } else {
                List<String> l = lines(a, Prefs.KEY_SHOPPING);
                List<String> done = lines(a, KEY_SHOPPING_DONE);
                for (String part : t.split("\\s*(?:,| y )\\s*")) {
                    String p = part.trim();
                    if (p.isEmpty()) continue;
                    done.remove(p);
                    if (!l.contains(p)) l.add(p);
                }
                Prefs.set(a, Prefs.KEY_SHOPPING, String.join("\n", l));
                Prefs.set(a, KEY_SHOPPING_DONE, String.join("\n", done));
            }
            input.setText("");
            Sounds.play(a, Sounds.DONE);
            fill[0].run();
        };
        plus.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            add.run();
        });
        input.setOnEditorActionListener((v, id, e) -> {
            add.run();
            return true;
        });
        fill[0].run();

        new JDialog.Builder(a)
                .setIcon(R.drawable.ic_list)
                .setTitle("Notas y lista")
                .setView(root)
                .setNeutralButton("Compartir", (d, w) -> share(a, tab[0]))
                .setPositiveButton("Listo", null)
                .show();
    }

    private static void fillShopping(Activity a, LinearLayout rows, TextView summary, TextView hint, Runnable refill) {
        List<String> todo = lines(a, Prefs.KEY_SHOPPING);
        List<String> done = lines(a, KEY_SHOPPING_DONE);
        done.retainAll(todo);
        List<String> order = new ArrayList<>();
        for (String s : todo) if (!done.contains(s)) order.add(s);
        order.addAll(done);
        summary.setText(todo.isEmpty() ? "" : (todo.size() - done.size()) + " POR COMPRAR"
                + (done.isEmpty() ? "" : " · " + done.size() + " LISTO" + (done.size() == 1 ? "" : "S")));
        summary.setVisibility(todo.isEmpty() ? View.GONE : View.VISIBLE);
        hint.setText(todo.isEmpty()
                ? "La lista está vacía. También puedes decirme «agrega leche y pan a la lista»."
                : "Toca algo para marcarlo. Con la papelera lo sacas de la lista.");
        if (!done.isEmpty()) {
            TextView clear = ClockSheets.chip(a, "Sacar lo marcado");
            clear.setOnClickListener(v -> {
                List<String> keep = lines(a, Prefs.KEY_SHOPPING);
                keep.removeAll(lines(a, KEY_SHOPPING_DONE));
                Prefs.set(a, Prefs.KEY_SHOPPING, String.join("\n", keep));
                Prefs.set(a, KEY_SHOPPING_DONE, "");
                refill.run();
            });
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) clear.getLayoutParams();
            lp.topMargin = Math.round(4 * a.getResources().getDisplayMetrics().density);
            rows.addView(clear);
        }
        for (String item : order) {
            boolean ticked = done.contains(item);
            rows.addView(row(a, item, ticked, true, v -> {
                List<String> d = lines(a, KEY_SHOPPING_DONE);
                if (d.contains(item)) d.remove(item);
                else d.add(item);
                Prefs.set(a, KEY_SHOPPING_DONE, String.join("\n", d));
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                refill.run();
            }, v -> {
                List<String> l = lines(a, Prefs.KEY_SHOPPING);
                l.remove(item);
                Prefs.set(a, Prefs.KEY_SHOPPING, String.join("\n", l));
                refill.run();
            }));
        }
    }

    private static void fillNotes(Activity a, LinearLayout rows, TextView summary, TextView hint, Runnable refill) {
        List<String> notes = lines(a, Prefs.KEY_NOTES);
        summary.setText(notes.size() + (notes.size() == 1 ? " NOTA" : " NOTAS"));
        summary.setVisibility(notes.isEmpty() ? View.GONE : View.VISIBLE);
        hint.setText(notes.isEmpty()
                ? "No tienes notas. También puedes decirme «anota que tengo que llamar al dentista»."
                : "Las más nuevas van arriba. «Léeme mis notas» también funciona.");
        for (int i = notes.size() - 1; i >= 0; i--) {
            final int idx = i;
            rows.addView(row(a, notes.get(i), false, false, null, v -> {
                List<String> n = lines(a, Prefs.KEY_NOTES);
                if (idx < n.size()) n.remove(idx);
                Prefs.set(a, Prefs.KEY_NOTES, String.join("\n", n));
                refill.run();
            }));
        }
    }

    private static void share(Activity a, boolean notes) {
        List<String> items = lines(a, notes ? Prefs.KEY_NOTES : Prefs.KEY_SHOPPING);
        if (!notes) items.removeAll(lines(a, KEY_SHOPPING_DONE));
        if (items.isEmpty()) {
            Aviso.make(a, notes ? "No hay notas para compartir" : "No hay nada por comprar", Toast.LENGTH_SHORT).show();
            return;
        }
        StringBuilder b = new StringBuilder(notes ? "Notas:\n" : "Lista de compras:\n");
        for (String s : items) b.append(notes ? "• " : "☐ ").append(s).append('\n');
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, b.toString().trim());
        try {
            a.startActivity(Intent.createChooser(send, "Compartir"));
        } catch (RuntimeException e) {
            Aviso.make(a, "No encontré una app para compartir", Toast.LENGTH_SHORT).show();
        }
    }

    static List<String> lines(Activity a, String key) {
        String raw = Prefs.get(a, key, "");
        List<String> out = new ArrayList<>();
        if (!raw.isEmpty()) for (String s : raw.split("\n")) if (!s.trim().isEmpty()) out.add(s.trim());
        return out;
    }

    /** Una fila: círculo para marcar (opcional), el texto y la papelera. */
    private static View row(Activity a, String text, boolean ticked, boolean checkable,
                            View.OnClickListener onTap, View.OnClickListener onDelete) {
        float dp = a.getResources().getDisplayMetrics().density;
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(Math.round(50 * dp));
        r.setPadding(Math.round(checkable ? 10 * dp : 16 * dp), Math.round(6 * dp), Math.round(4 * dp), Math.round(6 * dp));
        r.setBackground(ClockSheets.round(ticked ? 0xFF0B151C : 0xFF0A1F29, 16 * dp, a.getColor(R.color.line), dp));
        if (checkable) {
            ImageView box = new ImageView(a);
            box.setScaleType(ImageView.ScaleType.CENTER);
            if (ticked) {
                box.setImageResource(R.drawable.ic_check);
                box.setColorFilter(0xFF03080D);
                box.setBackground(ClockSheets.round(a.getColor(R.color.accent), 12 * dp, 0, dp));
            } else {
                box.setBackground(ClockSheets.round(0, 12 * dp, a.getColor(R.color.muted), 1.5f * dp));
            }
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Math.round(24 * dp), Math.round(24 * dp));
            blp.rightMargin = Math.round(12 * dp);
            r.addView(box, blp);
        }
        TextView t = ClockSheets.label(a, text, 15.5f, ticked ? R.color.muted : R.color.text);
        t.setTypeface(Fonts.medium(a));
        if (ticked) t.setPaintFlags(t.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        if (onDelete != null) {
            ImageView del = new ImageView(a);
            del.setImageResource(R.drawable.ic_trash);
            del.setColorFilter(a.getColor(R.color.muted));
            del.setScaleType(ImageView.ScaleType.CENTER);
            del.setContentDescription("Borrar");
            del.setOnClickListener(onDelete);
            r.addView(del, new LinearLayout.LayoutParams(Math.round(44 * dp), Math.round(44 * dp)));
        }
        if (onTap != null) r.setOnClickListener(onTap);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Math.round(8 * dp);
        r.setLayoutParams(lp);
        return r;
    }

    // =============================================================== mis lugares

    static void places(Activity a) {
        float dp = a.getResources().getDisplayMetrics().density;
        LinearLayout root = ClockSheets.column(a);
        Dialog[] dlg = new Dialog[1];

        // ---- el auto
        root.addView(ClockSheets.caption(a, "TU AUTO"));
        double[] car = PlacesActivity.parking(a);
        LinearLayout carRow = new LinearLayout(a);
        carRow.setOrientation(LinearLayout.VERTICAL);
        carRow.setPadding(Math.round(16 * dp), Math.round(14 * dp), Math.round(16 * dp), Math.round(14 * dp));
        carRow.setBackground(ClockSheets.round(0xFF0A1F29, 18 * dp, a.getColor(R.color.line), dp));
        TextView carText = ClockSheets.label(a, car == null ? "Todavía no guardas dónde estacionaste."
                : "Estacionaste " + PlacesActivity.since(car[2]) + ".", 15, R.color.text);
        carText.setTypeface(Fonts.medium(a));
        carRow.addView(carText);
        LinearLayout carBtns = ClockSheets.chipsRow(a);
        carBtns.setPadding(0, Math.round(12 * dp), 0, 0);
        if (car != null) {
            TextView go = ClockSheets.chip(a, "Llévame al auto");
            go.setSelected(true);
            ClockSheets.styleChip(a, go);
            go.setOnClickListener(v -> open(a, dlg, PlacesActivity.MODE_PARK_GO, null));
            carBtns.addView(go);
        }
        TextView park = ClockSheets.chip(a, "Estacioné aquí");
        park.setOnClickListener(v -> open(a, dlg, PlacesActivity.MODE_PARK_SAVE, null));
        carBtns.addView(park);
        carRow.addView(carBtns);
        root.addView(carRow);

        // ---- lugares guardados
        root.addView(ClockSheets.caption(a, "LUGARES GUARDADOS"));
        LinearLayout spotsBox = new LinearLayout(a);
        spotsBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(spotsBox);
        Runnable[] fillSpots = new Runnable[1];
        fillSpots[0] = () -> {
            spotsBox.removeAllViews();
            List<SavedPlaces.Spot> spots = SavedPlaces.list(a);
            if (spots.isEmpty()) {
                TextView e = ClockSheets.label(a, "Ninguno todavía. Guarda el lugar donde estás, o dime "
                        + "«guarda el gimnasio aquí».", 13.5f, R.color.muted);
                e.setLineSpacing(3 * dp, 1f);
                spotsBox.addView(e);
            }
            for (SavedPlaces.Spot s : spots) {
                View r = row(a, s.name, false, false, v -> open(a, dlg, PlacesActivity.MODE_SPOT_GO, s.name),
                        v -> new JDialog.Builder(a)
                                .setMessage("¿Borro «" + s.name + "» de tus lugares?")
                                .setPositiveButton("Borrar", (x, y) -> {
                                    SavedPlaces.remove(a, s.name);
                                    fillSpots[0].run();
                                })
                                .setNegativeButton("Dejarlo", null)
                                .show());
                spotsBox.addView(r);
            }
        };
        fillSpots[0].run();
        LinearLayout saveRow = new LinearLayout(a);
        saveRow.setOrientation(LinearLayout.HORIZONTAL);
        saveRow.setGravity(Gravity.CENTER_VERTICAL);
        saveRow.setPadding(0, Math.round(10 * dp), 0, 0);
        EditText name = ClockSheets.field(a, "Nombre del lugar");
        name.setMinHeight(Math.round(48 * dp));
        saveRow.addView(name, new LinearLayout.LayoutParams(0, Math.round(48 * dp), 1f));
        TextView saveHere = ClockSheets.chip(a, "Guardar aquí");
        LinearLayout.LayoutParams slp = (LinearLayout.LayoutParams) saveHere.getLayoutParams();
        slp.leftMargin = Math.round(8 * dp);
        slp.rightMargin = 0;
        slp.height = Math.round(48 * dp);
        saveRow.addView(saveHere);
        root.addView(saveRow);
        saveHere.setOnClickListener(v -> {
            String n = SavedPlaces.tidy(name.getText().toString());
            if (n.isEmpty()) {
                name.requestFocus();
                Aviso.make(a, "Primero ponle un nombre", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!Locator.hasAny(a)) {
                a.requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, 61);
                Aviso.make(a, "Dale permiso de ubicación y vuelve a tocar Guardar", Toast.LENGTH_LONG).show();
                return;
            }
            saveHere.setEnabled(false);
            saveHere.setText("Buscando…");
            Locator.current(a, loc -> {
                saveHere.setEnabled(true);
                saveHere.setText("Guardar aquí");
                if (a.isFinishing() || a.isDestroyed()) return;
                if (loc == null) {
                    Aviso.make(a, "No pude saber dónde estás. " + Locator.why, Toast.LENGTH_LONG).show();
                    return;
                }
                SavedPlaces.save(a, n, loc.getLatitude(), loc.getLongitude());
                name.setText("");
                Sounds.play(a, Sounds.DONE);
                Aviso.make(a, "Guardé «" + n + "»", Toast.LENGTH_SHORT).show();
                fillSpots[0].run();
            });
        });

        // ---- avisos al llegar
        root.addView(ClockSheets.caption(a, "AVISOS AL LLEGAR O SALIR"));
        LinearLayout remBox = new LinearLayout(a);
        remBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(remBox);
        Runnable[] fillRem = new Runnable[1];
        fillRem[0] = () -> {
            remBox.removeAllViews();
            List<PlaceReminders.Item> all = PlaceReminders.list(a);
            if (all.isEmpty()) {
                TextView e = ClockSheets.label(a, "Dime «recuérdame comprar pan cuando llegue al súper» o "
                        + "«cuando salga de la casa recuérdame las llaves». El lugar tiene que estar guardado, "
                        + "o puedes decir «aquí».", 13.5f, R.color.muted);
                e.setLineSpacing(3 * dp, 1f);
                remBox.addView(e);
            }
            for (PlaceReminders.Item it : all) {
                String text = (it.arrive ? "Al llegar a " : "Al salir de ") + it.place + ": " + it.text;
                remBox.addView(row(a, text, false, false, null, v -> {
                    PlaceReminders.remove(a, it.id);
                    Aviso.make(a, "Aviso borrado", Toast.LENGTH_SHORT).show();
                    fillRem[0].run();
                }));
            }
        };
        fillRem[0].run();

        dlg[0] = new JDialog.Builder(a)
                .setIcon(R.drawable.ic_star)
                .setTitle("Mis lugares")
                .setView(root)
                .setPositiveButton("Listo", null)
                .show();
    }

    private static void open(Activity a, Dialog[] dlg, String mode, String spot) {
        if (dlg[0] != null) dlg[0].dismiss();
        Intent i = new Intent(a, PlacesActivity.class).putExtra(PlacesActivity.EXTRA_MODE, mode);
        if (spot != null) i.putExtra(PlacesActivity.EXTRA_SPOT, spot);
        a.startActivity(i);
    }
}
