package com.jueves.asistente;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.DisplayMetrics;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

/**
 * «Mira mi pantalla»: Jueves ve la pantalla del teléfono mientras juegas o usas otra app.
 * Android pide permiso cada vez (el aviso de «Empezar a grabar o transmitir») y muestra un
 * aviso fijo mientras mira. Nada se graba: solo guarda en memoria la última imagen, y cuando le
 * preguntas algo esa imagen va a Gemini junto con tu pregunta. Se apaga con «deja de mirar» o
 * desde el aviso.
 */
public final class ScreenWatch extends Service {

    static final int REQ = 7301;
    private static final String CHANNEL = "jueves_pantalla";
    private static final String STOP = "com.jueves.asistente.DEJAR_DE_MIRAR";
    private static final int NOTE_ID = 7302;

    private static volatile ScreenWatch running;
    private static volatile Bitmap last;
    private static volatile long lastAt;

    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private HandlerThread thread;
    private Handler handler;
    private DisplayManager.DisplayListener turned;
    private int curW, curH;
    private long lastCopy;

    /** Solo para las pruebas: hace como que mira esta imagen. */
    private static volatile boolean testOn;

    static void forTest(Bitmap b) {
        testOn = b != null;
        last = b;
    }

    /** true mientras Jueves mira la pantalla. */
    static boolean on() {
        return running != null || testOn;
    }

    /** Pide el permiso de Android para mirar la pantalla. La respuesta llega a {@link #onResult}. */
    static void ask(Activity a) {
        MediaProjectionManager m = a.getSystemService(MediaProjectionManager.class);
        a.startActivityForResult(m.createScreenCaptureIntent(), REQ);
    }

    /** Lo que respondió Android. true si empezó a mirar. */
    static boolean onResult(Context c, int code, Intent data) {
        if (code != Activity.RESULT_OK || data == null) return false;
        Intent i = new Intent(c, ScreenWatch.class).putExtra("code", code).putExtra("data", data);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
        return true;
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, ScreenWatch.class));
    }

    /** La última imagen (sin copiar). Solo para mirarla rápido; no la recicles. */
    static Bitmap latest() {
        return on() ? last : null;
    }

    /**
     * La pantalla de ahora como JPG, lista para mandarla a Gemini. null si no está mirando.
     * Si la pantalla no cambió, devuelve la última imagen que vio.
     */
    static byte[] frame() {
        Bitmap b = last;
        if (!on() || b == null) return null;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        synchronized (ScreenWatch.class) {
            if (b.isRecycled()) return null;
            b.compress(Bitmap.CompressFormat.JPEG, 82, out);
        }
        return out.toByteArray();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startAsForeground();
        if (intent == null || projection != null) return START_NOT_STICKY;
        try {
            MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
            Intent data = Build.VERSION.SDK_INT >= 33
                    ? intent.getParcelableExtra("data", Intent.class) : intent.getParcelableExtra("data");
            projection = m.getMediaProjection(intent.getIntExtra("code", 0), data);
            if (projection == null) {
                stopSelf();
                return START_NOT_STICKY;
            }
            thread = new HandlerThread("jueves-pantalla");
            thread.start();
            Handler h = new Handler(thread.getLooper());
            projection.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    stopSelf();
                }
            }, h);
            handler = h;
            int[] sz = size(this);
            int w = sz[0], hh = sz[1];
            curW = w;
            curH = hh;
            reader = ImageReader.newInstance(w, hh, PixelFormat.RGBA_8888, 2);
            reader.setOnImageAvailableListener(r -> copy(r, w, hh), h);
            display = projection.createVirtualDisplay("Jueves mira", w, hh, sz[2],
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, h);
            // Juegos como Brawl Stars van acostados: al girar el teléfono, la imagen se gira también
            // (si no, el juego quedaba chiquito con franjas negras y Gemini no veía nada).
            turned = new DisplayManager.DisplayListener() {
                @Override public void onDisplayAdded(int id) { }
                @Override public void onDisplayRemoved(int id) { }
                @Override public void onDisplayChanged(int id) {
                    if (id == android.view.Display.DEFAULT_DISPLAY) fit();
                }
            };
            getSystemService(DisplayManager.class).registerDisplayListener(turned, h);
            running = this;
            Narrator.start(this);
        } catch (Throwable e) {
            CrashLog.note(this, e);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    /** Ancho, alto y densidad de la imagen: 960 px de lado largo, en la posición actual del teléfono. */
    static int[] size(Context c) {
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        int sw = dm.widthPixels, sh = dm.heightPixels;
        try {
            android.view.Display d = c.getSystemService(DisplayManager.class).getDisplay(android.view.Display.DEFAULT_DISPLAY);
            android.graphics.Point p = new android.graphics.Point();
            d.getRealSize(p);
            if (p.x > 0 && p.y > 0) {
                sw = p.x;
                sh = p.y;
            }
        } catch (Throwable ignored) {
        }
        // Con 960 px de lado largo se lee bien un inventario y pesa poco para Gemini.
        float scale = Math.min(1f, 960f / Math.max(sw, sh));
        return new int[]{Math.max(2, Math.round(sw * scale) & ~1), Math.max(2, Math.round(sh * scale) & ~1),
                Math.max(1, Math.round(dm.densityDpi * scale))};
    }

    /** Si el teléfono se giró, cambia el tamaño de la imagen para que el juego llene todo el cuadro. */
    private void fit() {
        try {
            if (display == null || projection == null) return;
            int[] sz = size(this);
            int w = sz[0], h = sz[1];
            if (w == curW && h == curH) return;
            curW = w;
            curH = h;
            ImageReader old = reader;
            ImageReader fresh = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
            fresh.setOnImageAvailableListener(r -> copy(r, w, h), handler);
            display.resize(w, h, sz[2]);
            display.setSurface(fresh.getSurface());
            reader = fresh;
            if (old != null) old.close();
        } catch (Throwable e) {
            CrashLog.note(this, e);
        }
    }

    /** Guarda la imagen más nueva, como mucho dos veces por segundo. */
    private void copy(ImageReader r, int w, int h) {
        Image img = null;
        try {
            img = r.acquireLatestImage();
            if (img == null) return;
            long now = System.currentTimeMillis();
            if (now - lastCopy < 500) return;
            lastCopy = now;
            Image.Plane p = img.getPlanes()[0];
            ByteBuffer buf = p.getBuffer();
            int rowPad = p.getRowStride() - p.getPixelStride() * w;
            Bitmap wide = Bitmap.createBitmap(w + rowPad / p.getPixelStride(), h, Bitmap.Config.ARGB_8888);
            wide.copyPixelsFromBuffer(buf);
            Bitmap b = rowPad == 0 ? wide : Bitmap.createBitmap(wide, 0, 0, w, h);
            Bitmap old;
            synchronized (ScreenWatch.class) {
                old = last;
                last = b;
                lastAt = now;
            }
            if (b != wide) wide.recycle();
            if (old != null && old != b) {
                synchronized (ScreenWatch.class) {
                    old.recycle();
                }
            }
        } catch (Throwable e) {
            CrashLog.note(this, e);
        } finally {
            if (img != null) img.close();
        }
    }

    private void startAsForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Jueves mira tu pantalla",
                    NotificationManager.IMPORTANCE_LOW));
        }
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, ScreenWatch.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        Notification n = b.setSmallIcon(R.drawable.ic_eye)
                .setContentTitle("Jueves está mirando tu pantalla")
                .setContentText("Pregúntale lo que quieras sobre lo que ves. No se graba nada.")
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Dejar de mirar", stop).build())
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(NOTE_ID, n);
        }
    }

    @Override
    public void onDestroy() {
        running = null;
        Narrator.stop();
        try {
            if (turned != null) getSystemService(DisplayManager.class).unregisterDisplayListener(turned);
        } catch (Throwable ignored) {
        }
        try {
            if (display != null) display.release();
            if (reader != null) reader.close();
            if (projection != null) projection.stop();
        } catch (Throwable ignored) {
        }
        if (thread != null) thread.quitSafely();
        synchronized (ScreenWatch.class) {
            if (last != null) last.recycle();
            last = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
