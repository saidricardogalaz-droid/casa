package com.jueves.asistente;

import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;

/**
 * Cuántos cuadros por segundo dibujan las animaciones. Cuando algo se mueve de verdad (te escucha,
 * piensa, habla o lo arrastras) va a 60; en reposo basta con 30, que a la vista es igual de suave
 * para algo que gira lento y gasta la mitad de batería. Con el ahorro de batería del teléfono, 20.
 */
final class Frames {

    private Frames() {
    }

    private static volatile boolean saver;
    private static long checkedAt;

    static boolean saver(Context c) {
        long now = SystemClock.uptimeMillis();
        if (now - checkedAt > 5000) {
            checkedAt = now;
            try {
                PowerManager pm = c.getSystemService(PowerManager.class);
                saver = pm != null && pm.isPowerSaveMode();
            } catch (Exception e) {
                saver = false;
            }
        }
        return saver;
    }

    /** Pide el siguiente cuadro: enseguida si hay movimiento vivo, con calma si está quieto. */
    static void next(View v, boolean lively) {
        if (lively && !saver(v.getContext())) v.postInvalidateOnAnimation();
        else v.postInvalidateDelayed(saver(v.getContext()) ? (lively ? 33 : 50) : 33);
    }
}
