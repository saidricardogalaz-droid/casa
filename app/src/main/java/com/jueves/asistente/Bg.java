package com.jueves.asistente;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

/** Manda trabajo a un hilo de fondo sin cerrar la app si la pantalla ya se fue. */
final class Bg {
    private Bg() {
    }

    static void run(ExecutorService pool, Runnable r) {
        if (pool == null || pool.isShutdown()) return;
        try {
            pool.execute(() -> {
                try {
                    r.run();
                } catch (Throwable t) {
                    android.util.Log.w("Jueves", "Falló un trabajo de fondo", t);
                }
            });
        } catch (RejectedExecutionException ignored) {
        }
    }
}
