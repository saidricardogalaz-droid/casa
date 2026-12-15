package com.jueves.asistente;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;

/**
 * Dos pasadas de la mano por encima del teléfono (sobre el sensor de cercanía, arriba de la
 * pantalla) abren el modo Señas: así le das órdenes sin tocarlo y sin hablar. Funciona mientras
 * Jueves está escuchando de fondo. Se apaga en Ajustes > Conversación y sonidos.
 */
final class Wave implements SensorEventListener {

    static final String KEY = "wave_signs";

    private final Context ctx;
    private SensorManager sm;
    private Sensor prox;
    private boolean near;
    private long nearAt, firstPass;

    Wave(Context c) {
        ctx = c.getApplicationContext();
    }

    void start() {
        sm = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
        prox = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_PROXIMITY);
        if (prox != null) sm.registerListener(this, prox, SensorManager.SENSOR_DELAY_NORMAL);
    }

    void stop() {
        if (sm != null) sm.unregisterListener(this);
        sm = null;
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        boolean n = e.values[0] < Math.min(5f, prox.getMaximumRange());
        long now = SystemClock.uptimeMillis();
        if (n && !near) {
            nearAt = now;
        } else if (!n && near) {
            // Una pasada: cerca menos de 0,7 s (en el bolsillo queda tapado mucho más).
            if (now - nearAt < 700) {
                if (firstPass != 0 && now - firstPass < 1800) {
                    firstPass = 0;
                    passTwice();
                } else {
                    firstPass = now;
                }
            } else {
                firstPass = 0;
            }
        }
        near = n;
    }

    private void passTwice() {
        if (Mute.on(ctx) || !Prefs.on(ctx, KEY, true)) return;
        // En una llamada la cara tapa el sensor una y otra vez: ahí no cuenta como seña.
        android.media.AudioManager am = (android.media.AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am != null && (am.getMode() == android.media.AudioManager.MODE_IN_CALL
                || am.getMode() == android.media.AudioManager.MODE_IN_COMMUNICATION
                || am.getMode() == android.media.AudioManager.MODE_RINGTONE)) return;
        Sounds.play(ctx, Sounds.PING);
        if (android.os.Build.VERSION.SDK_INT >= 29 && !android.provider.Settings.canDrawOverlays(ctx)) {
            // Sin el permiso de mostrarse encima, Android no deja abrir pantallas desde atrás: aviso.
            askTap();
            return;
        }
        try {
            LookActivity.openSigns(ctx);
        } catch (Exception e) {
            askTap();
        }
    }

    private void askTap() {
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            nm.createNotificationChannel(new android.app.NotificationChannel("jueves_texto", "Respuestas por escrito",
                    android.app.NotificationManager.IMPORTANCE_HIGH));
            android.content.Intent i = new android.content.Intent(ctx, LookActivity.class)
                    .putExtra(LookActivity.EXTRA_MODE, LookActivity.MODE_SIGNS)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(ctx, 77, i,
                    android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);
            android.app.Notification n = new android.app.Notification.Builder(ctx, "jueves_texto")
                    .setSmallIcon(R.drawable.ic_hand)
                    .setContentTitle("Señas")
                    .setContentText("Toca para abrir la cámara de señas. Para que se abra sola, permite «Mostrar encima» en Ajustes.")
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .setTimeoutAfter(20000)
                    .build();
            nm.notify(4471, n);
        } catch (Exception ignored) {
        }
    }

    /** Para probar sin sensor: una pasada (cerca y lejos). */
    void pass(long nearMs) {
        long now = SystemClock.uptimeMillis();
        nearAt = now - nearMs;
        near = true;
        long saved = nearAt;
        if (nearMs < 700) {
            if (firstPass != 0 && now - firstPass < 1800) {
                firstPass = 0;
                passTwice();
            } else firstPass = now;
        } else firstPass = 0;
        near = false;
        nearAt = saved;
    }

    @Override
    public void onAccuracyChanged(Sensor s, int a) {
    }
}
