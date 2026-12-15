package com.jueves.asistente;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * "Silenciar Jueves", para el colegio o una reunión: apaga la escucha, no habla, borra sus avisos
 * y no manda notificaciones nuevas hasta que lo vuelvas a activar. Se maneja desde la app, desde
 * el aviso de Jueves y desde los accesos rápidos (bajando la barra de arriba del teléfono).
 */
final class Mute {

    private Mute() {
    }

    static boolean on(Context c) {
        return Prefs.on(c, Prefs.KEY_MUTED, false);
    }

    static void set(Context c, boolean muted) {
        Prefs.set(c, Prefs.KEY_MUTED, muted ? "1" : "0");
        if (muted) {
            if (AssistantService.running) {
                try {
                    c.startService(new Intent(c, AssistantService.class).setAction(AssistantService.ACTION_STOP));
                } catch (Exception e) {
                    c.stopService(new Intent(c, AssistantService.class));
                }
            }
            try {
                c.getSystemService(NotificationManager.class).cancelAll();
            } catch (Exception ignored) {
            }
        }
        try {
            TileService.requestListeningState(c, new ComponentName(c, QuickTile.class));
        } catch (Exception ignored) {
        }
    }

    /** El botón en los accesos rápidos del teléfono: funciona encima de cualquier app. */
    public static class QuickTile extends TileService {
        @Override
        public void onStartListening() {
            show();
        }

        @Override
        public void onClick() {
            set(this, !on(this));
            show();
        }

        private void show() {
            Tile t = getQsTile();
            if (t == null) return;
            boolean muted = on(this);
            t.setState(muted ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            t.setLabel(muted ? "Jueves silenciado" : "Silenciar Jueves");
            if (android.os.Build.VERSION.SDK_INT >= 29) t.setSubtitle(muted ? "Toca para activar" : "Activo");
            t.updateTile();
        }
    }
}
