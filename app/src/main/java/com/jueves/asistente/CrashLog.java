package com.jueves.asistente;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Si algo falla, guarda qué pasó (solo en este teléfono). En Ajustes aparece
 * «Hubo un error» para copiarlo y pasárselo a quien lo arregle.
 *
 * Además, un error en la pantalla ya no cierra Jueves: se guarda, se cierra solo esa
 * pantalla si hace falta y aparece un aviso. Si fallara muchas veces seguidas, se deja
 * que Android cierre la app para no quedar en un círculo de errores.
 */
final class CrashLog {

    private static final String FILE = "ultimo-error.txt";
    private static volatile boolean installed;

    private CrashLog() {
    }

    static void install(Context ctx) {
        if (installed) return;
        installed = true;
        final Context app = ctx.getApplicationContext();
        final Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            save(app, thread, error);
            // Un trabajo de fondo que falla no tiene por qué cerrar la app.
            if (thread != Looper.getMainLooper().getThread() && !(error instanceof OutOfMemoryError)) return;
            if (before != null) before.uncaughtException(thread, error);
        });
        if (app instanceof Application) {
            ((Application) app).registerActivityLifecycleCallbacks(new Tracker());
        }
        if (!"robolectric".equals(Build.FINGERPRINT)) guardMainThread(app);
    }

    /** Pantallas abiertas, para saber cuál cerrar si una falla al abrirse. */
    private static final List<WeakReference<Activity>> open = new ArrayList<>();
    private static WeakReference<Activity> starting;
    private static final long[] recent = new long[5];
    private static int recentAt;

    private static final class Tracker implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityPreCreated(Activity a, Bundle b) {
            starting = new WeakReference<>(a);
        }
        @Override public void onActivityCreated(Activity a, Bundle b) {
            open.add(new WeakReference<>(a));
            starting = null;
        }
        @Override public void onActivityStarted(Activity a) { }
        @Override public void onActivityResumed(Activity a) { }
        @Override public void onActivityPaused(Activity a) { }
        @Override public void onActivityStopped(Activity a) { }
        @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
        @Override public void onActivityDestroyed(Activity a) {
            for (int i = open.size() - 1; i >= 0; i--) {
                Activity x = open.get(i).get();
                if (x == null || x == a) open.remove(i);
            }
        }
    }

    /**
     * Mantiene vivo el hilo de la pantalla: si algo lanza un error ahí, se atrapa en vez de
     * cerrar la app. Es la misma idea que usan algunas apps grandes para no cerrarse.
     */
    private static void guardMainThread(Context app) {
        new Handler(Looper.getMainLooper()).post(() -> {
            //noinspection InfiniteLoopStatement
            while (true) {
                try {
                    Looper.loop();
                } catch (Throwable e) {
                    save(app, Thread.currentThread(), e);
                    long now = SystemClock.uptimeMillis();
                    long oldest = recent[recentAt];
                    recent[recentAt] = now;
                    recentAt = (recentAt + 1) % recent.length;
                    // Cinco errores en menos de 10 segundos: mejor dejar que Android reinicie la app.
                    if (oldest != 0 && now - oldest < 10_000 || e instanceof OutOfMemoryError) {
                        Thread.UncaughtExceptionHandler h = Thread.getDefaultUncaughtExceptionHandler();
                        if (h != null) h.uncaughtException(Thread.currentThread(), e);
                        return;
                    }
                    recover(e);
                }
            }
        });
    }

    private static void recover(Throwable e) {
        Activity top = null;
        for (int i = open.size() - 1; i >= 0 && top == null; i--) {
            Activity a = open.get(i).get();
            if (a != null && !a.isFinishing() && !a.isDestroyed()) top = a;
        }
        String trace = Log.getStackTraceString(e);
        boolean opening = trace.contains("performLaunchActivity") || trace.contains("handleLaunchActivity")
                || trace.contains("performCreate") || trace.contains("performStart") || trace.contains("performResume")
                || trace.contains("handleResumeActivity") || trace.contains("handleStartActivity")
                // Si falla al dibujar, fallaría en cada cuadro: mejor cerrar esa pantalla.
                || trace.contains("performTraversals");
        Activity broken = starting != null ? starting.get() : null;
        if (opening) {
            Activity a = broken != null ? broken : top;
            starting = null;
            if (a != null && !a.isFinishing()) {
                try {
                    a.finish();
                } catch (Throwable ignored) {
                }
            }
            if (a == top) top = null;
            for (int i = open.size() - 1; i >= 0 && top == null; i--) {
                Activity x = open.get(i).get();
                if (x != null && x != a && !x.isFinishing() && !x.isDestroyed()) top = x;
            }
        }
        if (top != null) {
            final Activity show = top;
            new Handler(Looper.getMainLooper()).post(() -> {
                try {
                    Aviso.make(show, opening ? "Esa pantalla tuvo un error y la cerré. Quedó guardado en Ajustes."
                            : "Algo falló, pero sigo funcionando. Quedó guardado en Ajustes.", Toast.LENGTH_LONG).show();
                } catch (Throwable ignored) {
                }
            });
        }
    }

    private static void save(Context app, Thread thread, Throwable error) {
        try {
            File out = new File(app.getFilesDir(), FILE);
            StringWriter sw = new StringWriter();
            error.printStackTrace(new PrintWriter(sw));
            String trace = sw.toString();
            if (trace.length() > 7000) trace = trace.substring(0, 7000) + "\n…";
            String text = "Jueves " + version(app) + " · Android " + Build.VERSION.RELEASE + " (" + Build.VERSION.SDK_INT + ") · "
                    + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                    + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date())
                    + " · hilo " + thread.getName() + "\n\n" + trace;
            try (FileOutputStream os = new FileOutputStream(out)) {
                os.write(text.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
    }

    /** Para guardar un error que se atrapó a mano (y no cerró nada). */
    static void note(Context c, Throwable e) {
        Log.w("Jueves", "Error atrapado", e);
        save(c.getApplicationContext(), Thread.currentThread(), e);
    }

    private static String version(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    static boolean has(Context c) {
        return new File(c.getFilesDir(), FILE).isFile();
    }

    static String read(Context c) {
        try {
            byte[] b = java.nio.file.Files.readAllBytes(new File(c.getFilesDir(), FILE).toPath());
            return new String(b, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    static void clear(Context c) {
        //noinspection ResultOfMethodCallIgnored
        new File(c.getFilesDir(), FILE).delete();
    }
}
