package com.jueves.asistente;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.os.Bundle;

/**
 * Al poner un widget de Jueves (o al tocar «Reconfigurar» manteniéndolo apretado):
 * eliges qué muestra. Se puede cambiar cuantas veces quieras.
 */
public class WidgetSetupActivity extends Activity {

    private int id = AppWidgetManager.INVALID_APPWIDGET_ID;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent in = getIntent();
        if (in != null && in.getExtras() != null) {
            id = in.getExtras().getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        }
        // si lo cierras sin elegir, el widget queda como venía
        setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id));
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish();
            return;
        }
        String[] keys = {JuevesWidget.SHOW_NOTES, JuevesWidget.SHOW_SHOPPING, JuevesWidget.SHOW_DAY};
        String[] names = {"Tus notas", "La lista de compras", "Solo la hora y el día"};
        String now = Prefs.get(this, JuevesWidget.showKey(id), "");
        int sel = -1;
        for (int i = 0; i < keys.length; i++) if (keys[i].equals(now)) sel = i;
        new JDialog.Builder(this)
                .setTitle("¿Qué muestra este widget?")
                .setMessage("Cuando lo agrandas, aparece la lista que elijas. Lo puedes achicar hasta un botón o agrandar hasta 4x4.")
                .setItems(names, (d, which) -> {
                    Prefs.set(this, JuevesWidget.showKey(id), keys[which]);
                    JuevesWidget.draw(this, AppWidgetManager.getInstance(this), id);
                    finish();
                })
                .setSelected(sel)
                .setNegativeButton("Así está bien", (d, w) -> finish())
                .setOnDismissListener(d -> {
                    if (!isFinishing()) {
                        JuevesWidget.draw(this, AppWidgetManager.getInstance(this), id);
                        finish();
                    }
                })
                .show();
    }
}
