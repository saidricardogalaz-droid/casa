package com.jueves.asistente;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/** Tu ubicación actual, una vez, con un tope de tiempo. Si no llega, usa la última conocida. */
final class Locator {

    interface Callback {
        void got(Location location);   // null si no se pudo
    }

    private Locator() {
    }

    static boolean hasFine(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean hasAny(Context c) {
        return hasFine(c) || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Por qué no hubo ubicación la última vez, en palabras, para decírselo a la persona. */
    static volatile String why = "";

    /** La razón de que no haya ubicación: sin permiso, ubicación apagada o sin señal. */
    static String reason(Context c) {
        if (!hasAny(c)) return "Jueves no tiene permiso de ubicación. Dáselo en Ajustes del teléfono, Apps, Jueves, Permisos.";
        try {
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            if (lm != null && Build.VERSION.SDK_INT >= 28 && !lm.isLocationEnabled())
                return "La ubicación del teléfono está apagada. Actívala en la barra de arriba y prueba de nuevo.";
        } catch (Exception ignored) {
        }
        return "No llegó la señal de ubicación. Si estás adentro, acércate a una ventana o activa el wifi, y prueba de nuevo.";
    }

    /**
     * Pide la ubicación a la vez al GPS, a la red (wifi y antenas) y al proveedor combinado del
     * teléfono, y se queda con la primera buena. Adentro de una casa el GPS solo casi nunca
     * responde: antes eso dejaba «Cerca de ti» sin cargar.
     */
    @SuppressWarnings({"MissingPermission", "deprecation"})
    static void current(Context ctx, Callback cb) {
        final Handler main = new Handler(Looper.getMainLooper());
        final Location fallback = CommandHandler.lastKnownLocation(ctx);
        final LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        why = "";
        if (lm == null || !hasAny(ctx)) {
            if (fallback == null) why = reason(ctx);
            cb.got(fallback);
            return;
        }
        // Una ubicación de hace menos de un minuto sirve tal cual.
        if (fallback != null && System.currentTimeMillis() - fallback.getTime() < 60_000
                && fallback.getAccuracy() < 60) {
            cb.got(fallback);
            return;
        }
        final java.util.List<String> providers = new java.util.ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31 && enabled(lm, LocationManager.FUSED_PROVIDER)) providers.add(LocationManager.FUSED_PROVIDER);
        if (hasFine(ctx) && enabled(lm, LocationManager.GPS_PROVIDER)) providers.add(LocationManager.GPS_PROVIDER);
        if (enabled(lm, LocationManager.NETWORK_PROVIDER)) providers.add(LocationManager.NETWORK_PROVIDER);
        if (providers.isEmpty()) {
            if (fallback == null) why = reason(ctx);
            cb.got(fallback);
            return;
        }
        final boolean[] done = {false};
        final int[] answered = {0};
        final Location[] best = {null};
        final java.util.List<LocationListener> listeners = new java.util.ArrayList<>();
        final Runnable[] finish = new Runnable[1];
        final java.util.function.Consumer<Location> end = l -> {
            if (done[0]) return;
            done[0] = true;
            main.removeCallbacks(finish[0]);
            for (LocationListener x : listeners) {
                try {
                    lm.removeUpdates(x);
                } catch (Exception ignored) {
                }
            }
            Location out = l != null ? l : best[0] != null ? best[0] : fallback;
            if (out == null) why = reason(ctx);
            cb.got(out);
        };
        final java.util.function.Consumer<Location> got = l -> {
            if (done[0]) return;
            answered[0]++;
            if (l != null && (best[0] == null || l.getAccuracy() < best[0].getAccuracy())) best[0] = l;
            // Buena precisión: listo. Si ya respondieron todos, se queda con la mejor que hubo.
            if (l != null && l.getAccuracy() <= 120) end.accept(l);
            else if (answered[0] >= providers.size()) end.accept(null);
        };
        finish[0] = () -> end.accept(null);
        main.postDelayed(finish[0], 15000);
        int asked = 0;
        for (String p : providers) {
            try {
                if (Build.VERSION.SDK_INT >= 30) {
                    lm.getCurrentLocation(p, null, ctx.getMainExecutor(), l -> main.post(() -> got.accept(l)));
                } else {
                    LocationListener listener = new LocationListener() {
                        @Override
                        public void onLocationChanged(Location l) {
                            got.accept(l);
                        }

                        @Override
                        public void onStatusChanged(String pr, int st, Bundle b) {
                        }

                        @Override
                        public void onProviderEnabled(String pr) {
                        }

                        @Override
                        public void onProviderDisabled(String pr) {
                            got.accept(null);
                        }
                    };
                    listeners.add(listener);
                    lm.requestSingleUpdate(p, listener, Looper.getMainLooper());
                }
                asked++;
            } catch (Exception e) {
                answered[0]++;
            }
        }
        if (asked == 0) end.accept(null);
    }

    private static boolean enabled(LocationManager lm, String p) {
        try {
            return lm.isProviderEnabled(p);
        } catch (Exception e) {
            return false;
        }
    }

    /** Metros entre dos puntos. */
    static float distance(double lat1, double lon1, double lat2, double lon2) {
        float[] r = new float[1];
        Location.distanceBetween(lat1, lon1, lat2, lon2, r);
        return r[0];
    }

    /** Grados desde el norte para ir del punto 1 al 2. */
    static float bearing(double lat1, double lon1, double lat2, double lon2) {
        float[] r = new float[2];
        Location.distanceBetween(lat1, lon1, lat2, lon2, r);
        return (r[1] + 360) % 360;
    }
}
