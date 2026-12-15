package com.jueves.asistente;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.GeomagneticField;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * Tiendas cerca de ti en 3D.
 *
 * Arriba eliges qué necesitas (farmacia, pan, bencina...), al medio ves el
 * barrio en 3D con los lugares como columnas de luz (verdes si están abiertos,
 * rojas si están cerrados) y abajo el lugar elegido con sus horarios. "Guíame"
 * pone una flecha 3D que apunta hacia el lugar mientras caminas. También
 * guarda dónde dejaste el auto y te lleva de vuelta.
 *
 * Extras del Intent: "need" (la etiqueta, como "Farmacia"), "query" (lo que
 * dijiste, por ejemplo "dónde compro pan") y "mode" ("park_save" o "park_go").
 */
public class PlacesActivity extends Activity implements SensorEventListener {

    static final String EXTRA_NEED = "need";
    static final String EXTRA_QUERY = "query";
    static final String EXTRA_MODE = "mode";
    static final String MODE_PARK_SAVE = "park_save";
    static final String MODE_PARK_GO = "park_go";
    static final String MODE_SPOT_GO = "spot_go";
    static final String EXTRA_SPOT = "spot";

    private static final int REQ_LOCATION = 41;
    /** Vibración de "listo" (la de Android 11+ o una larga en teléfonos anteriores). */
    private static final int CONFIRM = android.os.Build.VERSION.SDK_INT >= 30
            ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.LONG_PRESS;

    private final Handler main = new Handler(Looper.getMainLooper());
    private CityView city;
    private TextView state;
    private TextView kind;
    private TextView name;
    private TextView info;
    private View actions;
    private TextView btnGuide;
    private View btnCall;
    private View btnCar;
    private View btnCompass;
    private LinearLayout chips;

    private Places.Need need = Places.ALL;
    private String mode;
    private Location here;
    private Places.Area area;
    private Places.Place chosen;
    private int searchId;

    // Brújula
    private SensorManager sensors;
    private final float[] rot = new float[9];
    private final float[] orient = new float[3];
    private float declination;
    private float heading = Float.NaN;

    // Guía a pie
    private LocationManager lm;
    private LocationListener guideListener;
    private double targetLat, targetLon;
    private String targetName;
    private boolean arrived;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_places);
        city = findViewById(R.id.city);
        state = findViewById(R.id.placesState);
        kind = findViewById(R.id.placeKind);
        name = findViewById(R.id.placeName);
        info = findViewById(R.id.placeInfo);
        actions = findViewById(R.id.placeActions);
        btnGuide = findViewById(R.id.btnGuide);
        btnCall = findViewById(R.id.btnCall);
        btnCar = findViewById(R.id.btnCar);
        btnCompass = findViewById(R.id.btnCompass);
        chips = findViewById(R.id.needChips);
        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);

        Intent in = getIntent();
        mode = in.getStringExtra(EXTRA_MODE);
        if (in.getStringExtra(EXTRA_NEED) != null) need = Places.needByLabel(in.getStringExtra(EXTRA_NEED));
        else if (in.getStringExtra(EXTRA_QUERY) != null) need = Places.needFor(in.getStringExtra(EXTRA_QUERY));
        if (need == null) need = Places.ALL;

        findViewById(R.id.btnBack).setOnClickListener(v -> onBackPressed());
        btnCompass.setOnClickListener(v -> {
            boolean on = !city.isHeadingUp();
            city.setHeadingUp(on);
            btnCompass.setActivated(on);
            press(v);
            Aviso.make(this, on ? "El mapa gira con tu teléfono" : "Mapa con el norte arriba",
                    Toast.LENGTH_SHORT).show();
        });
        city.setListener(this::show);
        findViewById(R.id.btnGo).setOnClickListener(v -> openDirections());
        btnGuide.setOnClickListener(v -> {
            press(v);
            if (city.isGuide()) stopGuide();
            else if (chosen != null) startGuide(chosen.lat, chosen.lon, chosen.name);
        });
        btnCall.setOnClickListener(v -> {
            if (chosen == null || chosen.phone == null) return;
            startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + chosen.phone.replace(" ", ""))));
        });
        findViewById(R.id.btnPark).setOnClickListener(v -> {
            press(v);
            saveParking();
        });
        btnCar.setOnClickListener(v -> {
            press(v);
            goToCar();
        });

        buildChips();
        showParking();
        entrance();

        if (Locator.hasAny(this)) start();
        else requestPermissions(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_LOCATION) return;
        if (Locator.hasAny(this)) {
            start();
        } else {
            state.setText("Sin permiso de ubicación");
            name.setText("No sé dónde estás");
            info.setText("Para ver lo que hay cerca necesito tu ubicación. Puedes darle el permiso a Jueves en "
                    + "Ajustes del teléfono, en Aplicaciones.");
        }
    }

    /** Lo primero al tener permiso: según cómo se abrió, busca, guarda el auto o te guía a él. */
    private void start() {
        if (MODE_PARK_SAVE.equals(mode)) {
            saveParking();
        } else if (MODE_PARK_GO.equals(mode)) {
            goToCar();
        } else if (MODE_SPOT_GO.equals(mode)) {
            goToSpot(getIntent().getStringExtra(EXTRA_SPOT));
        }
        mode = null;
        search();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (sensors != null) {
            Sensor s = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
            if (s != null) sensors.registerListener(this, s, SensorManager.SENSOR_DELAY_UI);
        }
        if (city.isGuide()) listenLocation();
    }

    @Override
    protected void onPause() {
        if (sensors != null) sensors.unregisterListener(this);
        stopLocation();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (city.isGuide()) {
            stopGuide();
            return;
        }
        super.onBackPressed();
        overridePendingTransition(R.anim.jv_close_enter, R.anim.jv_close_exit);
        Sounds.play(this, Sounds.CLOSE);
    }

    // ------------------------------------------------------------ chips de arriba

    private void buildChips() {
        chips.removeAllViews();
        addChip(Places.ALL);
        for (Places.Need n : Places.NEEDS) addChip(n);
    }

    private void addChip(Places.Need n) {
        TextView chip = (TextView) getLayoutInflater().inflate(R.layout.chip_need, chips, false);
        chip.setText(n.label);
        chip.setSelected(n == need);
        chip.setOnClickListener(v -> {
            if (n == need && area != null) return;
            press(v);
            need = n;
            for (int i = 0; i < chips.getChildCount(); i++) chips.getChildAt(i).setSelected(chips.getChildAt(i) == v);
            search();
        });
        chips.addView(chip);
        if (n == need) chips.post(() -> {
            View sv = (View) chips.getParent();
            sv.scrollTo(Math.max(0, chip.getLeft() - (int) (16 * getResources().getDisplayMetrics().density)), 0);
        });
    }

    // ------------------------------------------------------------ buscar

    /** Si el mapa no llega a tiempo, lo dice y deja reintentar (nunca queda en «Buscando…»). */
    private final Runnable slow = () -> {
        if (area == null && !isFinishing()) info.setText("El servidor del mapa está lento. Sigo intentando con otros…");
    };

    private void failed(String title, String why) {
        main.removeCallbacks(slow);
        state.setText(title);
        if (area == null) {
            name.setText("No pude cargar el mapa");
            info.setText(why + "\nToca aquí para intentarlo de nuevo.");
            info.setOnClickListener(v -> {
                info.setOnClickListener(null);
                search();
            });
        } else {
            Aviso.make(this, why, Toast.LENGTH_LONG).show();
        }
    }

    private void search() {
        final int id = ++searchId;
        main.removeCallbacks(slow);
        main.postDelayed(slow, 15000);
        state.setText("Buscando " + (need == Places.ALL ? "lo que hay" : need.label.toLowerCase(Locale.ROOT))
                + " cerca de ti…");
        if (area == null) {
            kind.setText("");
            name.setText("Buscando…");
            info.setText("Estoy viendo dónde estás.");
            actions.setVisibility(View.GONE);
        }
        Locator.current(this, loc -> {
            if (id != searchId || isFinishing()) return;
            if (loc == null) {
                main.removeCallbacks(slow);
                state.setText("Sin ubicación");
                name.setText("No sé dónde estás");
                info.setText((Locator.why.isEmpty() ? "Activa la ubicación del teléfono." : Locator.why) + " Toca aquí para intentarlo de nuevo.");
                info.setOnClickListener(v -> {
                    info.setOnClickListener(null);
                    search();
                });
                return;
            }
            here = loc;
            declination = new GeomagneticField((float) loc.getLatitude(), (float) loc.getLongitude(),
                    (float) loc.getAltitude(), System.currentTimeMillis()).getDeclination();
            final Places.Need asked = need;
            new Thread(() -> {
                Places.Area a = null;
                try {
                    a = Places.fetch(this, loc.getLatitude(), loc.getLongitude(), asked);
                } catch (Throwable e) {
                    CrashLog.note(this, e);
                }
                final Places.Area got = a;
                main.post(() -> {
                    if (id != searchId || isFinishing()) return;
                    if (got == null) {
                        String why = Places.lastError;
                        failed("Sin conexión con el mapa",
                                "Los servidores de OpenStreetMap no respondieron. Revisa tu internet."
                                        + (why == null ? "" : "\nDetalle: " + why + "."));
                        return;
                    }
                    try {
                        showArea(got);
                    } catch (Throwable e) {
                        CrashLog.note(this, e);
                        failed("No pude dibujar el mapa", "Algo en los datos del mapa salió mal.");
                    }
                });
            }).start();
        });
    }

    private void showArea(Places.Area a) {
        main.removeCallbacks(slow);
        info.setOnClickListener(null);
        area = a;
        city.setArea(a);
        showParking();
        int n = a.places.size();
        String what = need == Places.ALL ? "lugares" : need.label.toLowerCase(Locale.ROOT);
        state.setText(n == 0 ? "Nada en " + Places.distance(Places.searchRadius(need))
                : n + (n == 1 ? " lugar" : " " + (need == Places.ALL ? "lugares" : "resultados"))
                + " · toca una columna");
        Places.Place best = Places.best(a);
        if (best == null) {
            chosen = null;
            kind.setText(need.label);
            name.setText("No encontré " + what + " cerca");
            info.setText("OpenStreetMap no tiene " + what + " registrados a menos de "
                    + Places.distance(Places.searchRadius(need)) + ". Prueba con otra cosa arriba.");
            actions.setVisibility(View.GONE);
            return;
        }
        city.select(best);
        show(best);
    }

    /** Muestra un lugar en el panel de abajo. */
    private void show(Places.Place p) {
        chosen = p;
        kind.setText(p.kind);
        name.setText(p.name);
        StringBuilder s = new StringBuilder();
        s.append(Places.distance(p.dist)).append(" al ").append(Places.direction(p.bearing))
                .append(" · unos ").append(Math.max(1, Math.round(p.dist / 75f))).append(" min a pie");
        if (p.hoursText != null) s.append('\n').append(p.hoursText);
        if (p.street != null) s.append('\n').append(p.street);
        info.setText(s);
        info.setTextColor(getColor(R.color.muted));
        btnCall.setVisibility(p.phone == null ? View.GONE : View.VISIBLE);
        btnGuide.setText("Guíame");
        if (actions.getVisibility() != View.VISIBLE) {
            actions.setVisibility(View.VISIBLE);
            actions.setAlpha(0f);
            actions.animate().alpha(1f).setDuration(250).start();
        }
        View sheet = findViewById(R.id.sheet);
        sheet.animate().cancel();
        sheet.setTranslationY(10 * getResources().getDisplayMetrics().density);
        sheet.animate().translationY(0).setDuration(280).setInterpolator(new DecelerateInterpolator(2f)).start();
    }

    // ------------------------------------------------------------ cómo llegar

    private void openDirections() {
        if (chosen == null) return;
        String ll = chosen.lat + "," + chosen.lon;
        Intent[] tries = {
                new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + ll + "&mode=w")),
                new Intent(Intent.ACTION_VIEW, Uri.parse("geo:" + ll + "?q=" + ll + "(" + Uri.encode(chosen.name) + ")")),
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&travelmode=walking&destination=" + ll)),
        };
        for (Intent i : tries) {
            try {
                startActivity(i);
                return;
            } catch (Exception ignored) {
            }
        }
        Aviso.make(this, "No tengo una app de mapas para abrirlo", Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------ guía con flecha 3D

    private void startGuide(double lat, double lon, String label) {
        if (!Locator.hasAny(this)) return;
        targetLat = lat;
        targetLon = lon;
        targetName = label;
        arrived = false;
        city.setGuide(true, label);
        btnGuide.setText("Terminar");
        state.setText("Guiándote a pie");
        if (here != null) updateGuide(here);
        listenLocation();
        if (sensors == null || sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) == null) {
            Aviso.make(this, "Tu teléfono no tiene brújula: la flecha se ajusta al caminar",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void stopGuide() {
        stopLocation();
        city.setGuide(false, null);
        btnGuide.setText("Guíame");
        if (area != null) showArea(area);
        else state.setText("Cerca de ti");
    }

    @SuppressWarnings("MissingPermission")
    private void listenLocation() {
        if (guideListener != null || lm == null || !Locator.hasAny(this)) return;
        guideListener = new LocationListener() {
            @Override
            public void onLocationChanged(Location l) {
                here = l;
                updateGuide(l);
            }

            @Override
            public void onStatusChanged(String p, int s, Bundle b) {
            }

            @Override
            public void onProviderEnabled(String p) {
            }

            @Override
            public void onProviderDisabled(String p) {
            }
        };
        try {
            if (Locator.hasFine(this) && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 1, guideListener, Looper.getMainLooper());
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000, 3, guideListener, Looper.getMainLooper());
            }
        } catch (Exception e) {
            guideListener = null;
        }
    }

    private void stopLocation() {
        if (guideListener != null && lm != null) {
            try {
                lm.removeUpdates(guideListener);
            } catch (Exception ignored) {
            }
        }
        guideListener = null;
    }

    private void updateGuide(Location l) {
        if (!city.isGuide()) return;
        float d = Locator.distance(l.getLatitude(), l.getLongitude(), targetLat, targetLon);
        float b = Locator.bearing(l.getLatitude(), l.getLongitude(), targetLat, targetLon);
        city.setGuideTarget(d, b);
        if (d < 15 && !arrived) {
            arrived = true;
            city.performHapticFeedback(CONFIRM);
            Aviso.make(this, "Llegaste a " + targetName, Toast.LENGTH_SHORT).show();
        } else if (d > 30) {
            arrived = false;
        }
    }

    // ------------------------------------------------------------ brújula

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() != Sensor.TYPE_ROTATION_VECTOR) return;
        SensorManager.getRotationMatrixFromVector(rot, e.values);
        SensorManager.getOrientation(rot, orient);
        float deg = (float) Math.toDegrees(orient[0]) + declination;
        deg = (deg + 360) % 360;
        // Un filtro suave para que la flecha no tiemble.
        if (Float.isNaN(heading)) heading = deg;
        else {
            float diff = ((deg - heading) % 360 + 540) % 360 - 180;
            heading = (heading + diff * 0.25f + 360) % 360;
        }
        city.setHeading(heading);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    // ------------------------------------------------------------ el auto

    private void saveParking() {
        Locator.current(this, loc -> {
            if (loc == null) {
                Aviso.make(this, "No pude saber dónde estás. " + Locator.why, Toast.LENGTH_LONG).show();
                return;
            }
            here = loc;
            saveParking(this, loc);
            showParking();
            city.performHapticFeedback(CONFIRM);
            Aviso.make(this, "Listo, guardé dónde dejaste el auto", Toast.LENGTH_SHORT).show();
        });
    }

    static void saveParking(android.content.Context c, Location loc) {
        Prefs.set(c, Prefs.KEY_PARKING, loc.getLatitude() + "," + loc.getLongitude() + "," + System.currentTimeMillis());
    }

    /** {lat, lon, hora} del auto, o null si no hay. */
    static double[] parking(android.content.Context c) {
        String[] p = Prefs.get(c, Prefs.KEY_PARKING, "").split(",");
        if (p.length < 3) return null;
        try {
            return new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2])};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** "hace 25 minutos", "a las 14:10". */
    static String since(double time) {
        long mins = (long) ((System.currentTimeMillis() - time) / 60000);
        if (mins < 1) return "recién";
        if (mins < 60) return "hace " + mins + (mins == 1 ? " minuto" : " minutos");
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis((long) time);
        String hour = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date((long) time));
        return (mins < 24 * 60 ? "a las " : "el " + then.get(Calendar.DAY_OF_MONTH) + " a las ") + hour;
    }

    private void showParking() {
        double[] p = parking(this);
        btnCar.setVisibility(p == null ? View.GONE : View.VISIBLE);
        if (p == null || area == null) {
            city.setParking(Float.NaN, Float.NaN);
            return;
        }
        double kx = Math.cos(Math.toRadians(area.lat)) * 111320.0, kz = 110540.0;
        city.setParking((float) ((p[1] - area.lon) * kx), (float) ((p[0] - area.lat) * kz));
    }

    private void goToCar() {
        double[] p = parking(this);
        if (p == null) {
            Aviso.make(this, "Todavía no me has dicho dónde estacionaste", Toast.LENGTH_SHORT).show();
            return;
        }
        chosen = null;
        kind.setText("Tu auto");
        name.setText("Donde estacionaste");
        info.setText("Lo guardaste " + since(p[2]) + ".");
        actions.setVisibility(View.VISIBLE);
        btnCall.setVisibility(View.GONE);
        startGuide(p[0], p[1], "tu auto");
    }

    /** Flecha hacia uno de tus lugares con nombre ("casa", "la pega"). */
    private void goToSpot(String spotName) {
        SavedPlaces.Spot spot = spotName == null ? null : SavedPlaces.find(this, spotName);
        if (spot == null) {
            Aviso.make(this, "No tengo ese lugar guardado", Toast.LENGTH_SHORT).show();
            return;
        }
        chosen = null;
        kind.setText("Tu lugar");
        name.setText(spot.name);
        info.setText("Uno de tus lugares guardados.");
        actions.setVisibility(View.VISIBLE);
        btnCall.setVisibility(View.GONE);
        startGuide(spot.lat, spot.lon, spot.name);
    }

    // ------------------------------------------------------------ detalles

    private void entrance() {
        float d = getResources().getDisplayMetrics().density;
        View sheet = findViewById(R.id.sheet);
        sheet.setTranslationY(160 * d);
        sheet.animate().translationY(0).setStartDelay(150).setDuration(600)
                .setInterpolator(new DecelerateInterpolator(2.5f)).start();
        city.setAlpha(0f);
        city.animate().alpha(1f).setDuration(700).start();
    }

    private static void press(View v) {
        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(70).withEndAction(() ->
                v.animate().scaleX(1f).scaleY(1f).setDuration(180).start()).start();
    }
}
