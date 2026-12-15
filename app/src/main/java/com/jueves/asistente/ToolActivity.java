package com.jueves.asistente;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Las herramientas 3D que no son el mapa de tiendas: sismos cerca de ti, el
 * cielo de hoy, el nivel de burbuja y la red neuronal de lo que Jueves sabe de ti.
 */
public class ToolActivity extends Activity implements SensorEventListener {

    static final String EXTRA_TOOL = "tool";
    static final String QUAKES = "quakes";
    static final String SKY = "sky";
    static final String LEVEL = "level";
    static final String MEMORY = "memory";
    static final String GLOBE = "globe";
    static final String WEATHER = "weather";
    static final String STARS = "stars";
    static final String ISS = "iss";
    static final String HOUSE = "house";

    private static final int REQ_LOCATION = 31;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private String tool;
    private FrameLayout stage;
    private TextView title, state, kind, name, info, footer;
    private View actions, btnTool;
    private TextView btnA, btnB;
    private LinearLayout chips;
    private SeekBar seek;
    private SensorManager sensors;

    // sismos
    private QuakeView quakeView;
    private Quakes.Result quakeData;
    private boolean week, onlyStrong;
    private Quakes.Quake picked;

    // cielo
    private SkyView skyView;
    private double lat = Double.NaN, lon;
    private long dayStart;
    private float heading = Float.NaN;
    private final float[] rot = new float[9], orient = new float[3];

    // nivel
    private LevelView levelView;

    // memoria
    private MemoryView memoryView;
    private Memory.Fact chosen;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_tool);
        stage = findViewById(R.id.stage);
        title = findViewById(R.id.toolTitle);
        state = findViewById(R.id.toolState);
        kind = findViewById(R.id.toolKind);
        name = findViewById(R.id.toolName);
        info = findViewById(R.id.toolInfo);
        footer = findViewById(R.id.toolFooter);
        actions = findViewById(R.id.toolActions);
        btnA = findViewById(R.id.btnToolA);
        btnB = findViewById(R.id.btnToolB);
        btnTool = findViewById(R.id.btnTool);
        chips = findViewById(R.id.toolChips);
        seek = findViewById(R.id.toolSeek);
        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
        findViewById(R.id.btnBack).setOnClickListener(v -> onBackPressed());
        findViewById(R.id.toolFold).setOnClickListener(v -> {
            MainActivity.press(v);
            setFolded(!folded);
        });
        findViewById(R.id.btnHow).setOnClickListener(v -> {
            MainActivity.press(v);
            if (howBubble != null) hideHow();
            else showHow();
        });

        tool = getIntent().getStringExtra(EXTRA_TOOL);
        if (tool == null) tool = QUAKES;
        switch (tool) {
            case SKY:
                setupSky();
                break;
            case LEVEL:
                setupLevel();
                break;
            case MEMORY:
                setupMemory();
                break;
            case GLOBE:
                setupGlobe();
                break;
            case WEATHER:
                setupWeather();
                break;
            case STARS:
                setupStars();
                break;
            case ISS:
                setupIss();
                break;
            case HOUSE:
                setupHouse();
                break;
            default:
                setupQuakes();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (LEVEL.equals(tool)) {
            Sensor g = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
            if (g == null) g = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (g != null) sensors.registerListener(this, g, SensorManager.SENSOR_DELAY_GAME);
        }
        if (SKY.equals(tool) && skyView != null && skyView.isFollow()) startCompass();
        if (MEMORY.equals(tool) && memoryView != null) memoryView.setFacts(Memory.list(this));
        if (STARS.equals(tool) && starView != null) startCompass();
        if (HOUSE.equals(tool) && houseView != null) loadRooms();
    }

    @Override
    protected void onPause() {
        sensors.unregisterListener(this);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (howBubble != null) {
            hideHow();
            return;
        }
        super.onBackPressed();
        overridePendingTransition(R.anim.jv_close_enter, R.anim.jv_close_exit);
        Sounds.play(this, Sounds.CLOSE);
    }

    private void addStage(View v) {
        stage.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private TextView chip(String label, boolean on, View.OnClickListener l) {
        TextView c = (TextView) getLayoutInflater().inflate(R.layout.chip_need, chips, false);
        c.setText(label);
        c.setSelected(on);
        c.setOnClickListener(v -> {
            MainActivity.press(v);
            l.onClick(v);
        });
        chips.addView(c);
        return c;
    }

    /** El texto del panel de abajo se puede achicar para que no tape la vista (botón arriba a la derecha). */
    private boolean folded;
    private boolean helpShown;
    /** La ayuda de esta pantalla: va en la burbuja «?» de arriba, no en el panel. */
    private String howTitle, howText;
    private View howBubble;

    private void showSheet(String k, String n, String i) {
        helpShown = HOW.equals(k);
        if (helpShown) {
            // La ayuda va a la burbuja; el panel queda solo con lo que se toca (botones, la barra de la hora).
            boolean first = howTitle == null;
            howTitle = n;
            howText = i;
            View b = findViewById(R.id.btnHow);
            if (b != null) b.setVisibility(View.VISIBLE);
            kind.setText("");
            name.setText("");
            info.setText("");
            setFolded(false);
            if (first && !Prefs.on(this, "how_seen_" + tool, false)) {
                // La primera vez en cada sección se abre sola, una sola vez.
                stage.postDelayed(() -> {
                    if (!isFinishing() && howBubble == null) showHow();
                }, 700);
            }
            return;
        }
        kind.setText(k);
        name.setText(n);
        info.setText(i);
        setFolded(false);
    }

    private static final String HOW = "Cómo usarlo";

    private void setFolded(boolean f) {
        folded = f;
        boolean hasName = name.getText() != null && name.getText().length() > 0;
        boolean hasInfo = info.getText() != null && info.getText().length() > 0;
        boolean hasKind = kind.getText() != null && kind.getText().length() > 0;
        boolean text = !helpShown && (hasName || hasInfo || hasKind);
        name.setVisibility(!text || f || !hasName ? View.GONE : View.VISIBLE);
        info.setVisibility(!text || f || !hasInfo ? View.GONE : View.VISIBLE);
        footer.setVisibility(helpShown || f || footer.getText().length() == 0 ? View.GONE : View.VISIBLE);
        TextView fold = findViewById(R.id.toolFold);
        View row = (View) kind.getParent();
        row.setVisibility(text ? View.VISIBLE : View.GONE);
        if (fold != null) fold.setText(f ? "Mostrar" : "Ocultar");
        fitSheet();
    }

    /** Si el panel de abajo se quedó sin nada que mostrar, se esconde para no tapar la vista. */
    private void fitSheet() {
        View sheet = findViewById(R.id.toolSheet);
        if (sheet == null) return;
        boolean any = ((View) kind.getParent()).getVisibility() == View.VISIBLE
                || actions.getVisibility() == View.VISIBLE || seek.getVisibility() == View.VISIBLE
                || footer.getVisibility() == View.VISIBLE;
        sheet.setVisibility(any ? View.VISIBLE : View.GONE);
    }

    /** Abre la burbuja de ayuda: sale desde el «?» con una colita que lo apunta. */
    private void showHow() {
        if (howTitle == null || howBubble != null) return;
        Prefs.set(this, "how_seen_" + tool, "1");
        final android.widget.FrameLayout root = (android.widget.FrameLayout) stage.getParent();
        final View anchor = findViewById(R.id.btnHow);
        float dp = getResources().getDisplayMetrics().density;

        android.widget.FrameLayout scrim = new android.widget.FrameLayout(this);
        scrim.setBackgroundColor(0x99030709);
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> hideHow());

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(android.view.Gravity.RIGHT);
        col.setClickable(true);   // tocar adentro no la cierra

        // La colita que apunta al «?»
        View tail = new View(this);
        android.graphics.drawable.GradientDrawable tg = new android.graphics.drawable.GradientDrawable();
        tg.setColor(0xFF0A1F29);
        tg.setStroke(Math.round(dp), getColor(R.color.line));
        tail.setBackground(tg);
        tail.setRotation(45);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(Math.round(16 * dp), Math.round(16 * dp));
        tlp.rightMargin = Math.round(15 * dp);
        tlp.bottomMargin = Math.round(-9 * dp);
        col.addView(tail, tlp);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * dp);
        card.setPadding(pad, Math.round(18 * dp), pad, Math.round(16 * dp));
        android.graphics.drawable.GradientDrawable cg = new android.graphics.drawable.GradientDrawable();
        cg.setColor(0xFF0A1F29);
        cg.setCornerRadius(24 * dp);
        cg.setStroke(Math.round(dp), getColor(R.color.line));
        card.setBackground(cg);
        card.setElevation(12 * dp);

        TextView eyebrow = new TextView(this);
        eyebrow.setText("CÓMO SE USA");
        eyebrow.setTextColor(getColor(R.color.accent));
        eyebrow.setTextSize(11.5f);
        eyebrow.setLetterSpacing(0.12f);
        eyebrow.setTypeface(Fonts.mono(this));
        card.addView(eyebrow);

        TextView t = new TextView(this);
        t.setText(howTitle);
        t.setTextColor(getColor(R.color.text));
        t.setTextSize(19);
        t.setTypeface(Fonts.medium(this));
        t.setPadding(0, Math.round(6 * dp), 0, 0);
        card.addView(t);

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        if (howText != null && howText.length() > 0) {
            TextView m = new TextView(this);
            m.setText(howText);
            m.setTextColor(getColor(R.color.muted));
            m.setTextSize(14.5f);
            m.setLineSpacing(3 * dp, 1f);
            m.setPadding(0, Math.round(8 * dp), 0, 0);
            body.addView(m);
        }
        if (footer.getText().length() > 0) {
            TextView f = new TextView(this);
            f.setText(footer.getText());
            f.setTextColor(getColor(R.color.muted));
            f.setAlpha(0.75f);
            f.setTextSize(12.5f);
            f.setLineSpacing(2 * dp, 1f);
            f.setPadding(0, Math.round(12 * dp), 0, 0);
            body.addView(f);
        }
        sv.addView(body);
        card.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        sv.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            int max = (int) (getResources().getDisplayMetrics().heightPixels * 0.45f);
            if (sv.getHeight() > max) {
                sv.getLayoutParams().height = max;
                sv.requestLayout();
            }
        });

        TextView ok = new TextView(this);
        ok.setText("Entendido");
        ok.setGravity(android.view.Gravity.CENTER);
        ok.setTextColor(0xFF021418);
        ok.setTextSize(15);
        ok.setTypeface(Fonts.medium(this));
        android.graphics.drawable.GradientDrawable og = new android.graphics.drawable.GradientDrawable();
        og.setColor(getColor(R.color.accent));
        og.setCornerRadius(24 * dp);
        ok.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33FFFFFF), og, null));
        ok.setOnClickListener(v -> {
            MainActivity.press(v);
            hideHow();
        });
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Math.round(46 * dp));
        olp.topMargin = Math.round(16 * dp);
        card.addView(ok, olp);
        col.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // Justo debajo del «?»
        int[] at = new int[2], rootAt = new int[2];
        int top = Math.round(80 * dp), right = Math.round(16 * dp);
        if (anchor != null && anchor.getVisibility() == View.VISIBLE) {
            anchor.getLocationInWindow(at);
            root.getLocationInWindow(rootAt);
            top = at[1] - rootAt[1] + anchor.getHeight() + Math.round(2 * dp);
            right = root.getWidth() - (at[0] - rootAt[0] + anchor.getWidth()) - Math.round(0 * dp);
            tlp.rightMargin = Math.max(Math.round(8 * dp), anchor.getWidth() / 2 - Math.round(8 * dp));
        }
        android.widget.FrameLayout.LayoutParams clp = new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.TOP);
        clp.topMargin = top;
        clp.leftMargin = Math.round(16 * dp);
        clp.rightMargin = Math.max(Math.round(8 * dp), right);
        scrim.addView(col, clp);
        root.addView(scrim, new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        howBubble = scrim;

        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(180).start();
        col.setPivotX(root.getWidth() - clp.leftMargin - clp.rightMargin - Math.round(24 * dp));
        col.setPivotY(0);
        col.setScaleX(0.85f);
        col.setScaleY(0.85f);
        col.animate().scaleX(1f).scaleY(1f).setDuration(260)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.4f)).start();
    }

    private void fitSheetLater() {
        if (stage != null) stage.post(this::fitSheet);
    }

    private void hideHow() {
        final View b = howBubble;
        if (b == null) return;
        howBubble = null;
        b.animate().alpha(0f).setDuration(160).withEndAction(() -> {
            if (b.getParent() instanceof ViewGroup) ((ViewGroup) b.getParent()).removeView(b);
        }).start();
    }

    private void buttons(String a, View.OnClickListener la, String b, View.OnClickListener lb) {
        actions.setVisibility(a == null ? View.GONE : View.VISIBLE);
        if (a != null) {
            btnA.setText(a);
            btnA.setOnClickListener(v -> {
                MainActivity.press(v);
                la.onClick(v);
            });
        }
        fitSheetLater();
        btnB.setVisibility(b == null ? View.GONE : View.VISIBLE);
        if (b != null) {
            btnB.setText(b);
            btnB.setOnClickListener(v -> {
                MainActivity.press(v);
                lb.onClick(v);
            });
        }
    }

    // ------------------------------------------------------------------ ubicación

    private interface Where {
        void at(double lat, double lon);
    }

    private Where pendingWhere;

    private void locate(Where w) {
        if (!Locator.hasAny(this)) {
            pendingWhere = w;
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
            return;
        }
        Locator.current(this, loc -> {
            if (loc != null) {
                w.at(loc.getLatitude(), loc.getLongitude());
                return;
            }
            String la = Prefs.get(this, Prefs.KEY_LAT, ""), lo = Prefs.get(this, Prefs.KEY_LON, "");
            try {
                w.at(Double.parseDouble(la), Double.parseDouble(lo));
            } catch (NumberFormatException e) {
                state.setText("Sin ubicación");
                showSheet("", "No pude saber dónde estás", "Revisa que la ubicación del teléfono esté encendida y vuelve a abrir esto.");
            }
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_LOCATION || pendingWhere == null) return;
        Where w = pendingWhere;
        pendingWhere = null;
        if (Locator.hasAny(this)) {
            locate(w);
            return;
        }
        String la = Prefs.get(this, Prefs.KEY_LAT, ""), lo = Prefs.get(this, Prefs.KEY_LON, "");
        try {
            w.at(Double.parseDouble(la), Double.parseDouble(lo));
        } catch (NumberFormatException e) {
            state.setText("Sin permiso");
            showSheet("", "Necesito tu ubicación", "Sin ella no sé qué tienes cerca. Puedes darla en Ajustes, Ubicación.");
        }
    }

    // --------------------------------------------------------------------- sismos

    private void setupQuakes() {
        title.setText("Sismos cerca");
        quakeView = new QuakeView(this);
        addStage(quakeView);
        quakeView.setListener(q -> {
            picked = q;
            showQuake();
        });
        week = getIntent().getBooleanExtra("week", true);
        chip("Hoy", !week, v -> {
            week = false;
            refreshChips(v);
            loadQuakes();
        });
        chip("Esta semana", week, v -> {
            week = true;
            refreshChips(v);
            loadQuakes();
        });
        TextView strong = chip("4 o más", false, null);
        strong.setOnClickListener(v -> {
            MainActivity.press(v);
            onlyStrong = !onlyStrong;
            v.setSelected(onlyStrong);
            applyQuakes();
        });
        footer.setText("Toca un círculo para ver cuándo fue y a cuánto quedó de ti. Datos públicos del Servicio Geológico de EE.UU. (USGS), de 2,5 hacia arriba. "
                + "Solo se baja la lista: tu ubicación no sale del teléfono.");
        showSheet("", "Buscando sismos…", "");
        loadQuakes();
    }

    private void refreshChips(View on) {
        for (int i = 0; i < 2 && i < chips.getChildCount(); i++) chips.getChildAt(i).setSelected(chips.getChildAt(i) == on);
    }

    private void loadQuakes() {
        state.setText("Actualizando");
        locate((la, lo) -> Bg.run(io, () -> {
            try {
                Quakes.Result r = Quakes.fetch(this, la, lo, week);
                main.post(() -> {
                    quakeData = r;
                    picked = null;
                    applyQuakes();
                });
            } catch (Exception e) {
                main.post(() -> {
                    state.setText("Sin conexión");
                    showSheet("", "No pude bajar los sismos", "Revisa tu internet e inténtalo de nuevo.");
                    buttons("Reintentar", v -> loadQuakes(), null, null);
                });
            }
        }));
    }

    private void applyQuakes() {
        if (quakeData == null) return;
        long now = System.currentTimeMillis();
        long since = now - (week ? 7 : 1) * 86400_000L;
        List<Quakes.Quake> list = new ArrayList<>();
        for (Quakes.Quake q : quakeData.quakes) {
            if (q.time < since) continue;
            if (onlyStrong && q.mag < 4) continue;
            list.add(q);
        }
        quakeView.setQuakes(list);
        state.setText(list.size() + (list.size() == 1 ? " sismo" : " sismos"));
        if (picked == null || !list.contains(picked)) picked = list.isEmpty() ? null : list.get(0);
        if (picked != null) quakeView.select(picked);
        showQuake();
    }

    private void showQuake() {
        long now = System.currentTimeMillis();
        if (picked == null) {
            showSheet("Nada cerca", "Sin sismos de 2,5 o más", week
                    ? "En los últimos 7 días no hubo a menos de 900 km de ti."
                    : "En las últimas 24 horas no hubo a menos de 900 km de ti.");
            buttons("Actualizar", v -> loadQuakes(), null, null);
            return;
        }
        Quakes.Quake q = picked;
        String k = q == quakeData.latest() ? "El más reciente" : "Sismo";
        String n = "Magnitud " + Quakes.mag(q.mag) + ", " + Quakes.strength(q.mag);
        String i = Quakes.ago(q.time, now).substring(0, 1).toUpperCase(Locale.ROOT) + Quakes.ago(q.time, now).substring(1)
                + ", a " + Quakes.km(q.distKm) + " al " + Sky.direction(q.bearing) + " de ti, "
                + Math.round(q.depthKm) + " km bajo tierra.\nEpicentro: "
                + (q.place.startsWith("en ") ? q.place.substring(3) : q.place) + ".";
        if (q.tsunami && q.mag >= 6) i += "\nPor su tamaño, revisa los avisos del SHOA y de SENAPRED.";
        showSheet(k, n, i);
        buttons("Actualizar", v -> loadQuakes(), q.url == null || q.url.isEmpty() ? null : "Ver detalle",
                v -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(q.url)));
                    } catch (Exception ignored) {
                    }
                });
    }

    // ---------------------------------------------------------------------- cielo

    private void setupSky() {
        title.setText("El cielo de hoy");
        skyView = new SkyView(this);
        addStage(skyView);
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        dayStart = cal.getTimeInMillis();
        seek.setVisibility(View.VISIBLE); fitSheetLater();
        seek.setMax(288);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (!user) return;
                skyView.setTime(dayStart + p * 5 * 60_000L);
                showSky();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        btnTool.setVisibility(View.VISIBLE);
        btnTool.setOnClickListener(v -> {
            MainActivity.press(v);
            boolean on = !skyView.isFollow();
            skyView.setFollow(on);
            v.setSelected(on);
            if (on) startCompass();
            else sensors.unregisterListener(this);
            state.setText(on ? "Apunta el teléfono" : "Arrastra para girar");
        });
        chip("Sol", true, v -> {
        });
        footer.setText("Se calcula en tu teléfono, sin internet. Mueve la barra o toca «Elegir una hora» para ver el cielo a una hora exacta.");
        showSheet("", "Calculando…", "");
        locate((la, lo) -> {
            lat = la;
            lon = lo;
            skyView.setPlace(la, lo);
            now();
        });
        state.setText("Arrastra para girar");
        chips.setVisibility(View.GONE);
    }

    private void now() {
        long t = System.currentTimeMillis();
        skyView.setTime(t);
        seek.setProgress((int) ((t - dayStart) / (5 * 60_000L)));
        showSky();
    }

    private void showSky() {
        if (Double.isNaN(lat)) return;
        long t = skyView.getTime();
        long realNow = System.currentTimeMillis();
        boolean isNow = Math.abs(t - realNow) < 6 * 60_000L;
        Sky.Pos sun = Sky.sun(t, lat, lon);
        Sky.SunTimes st = Sky.sunTimes(t, lat, lon);
        Sky.Moon moon = Sky.moonPhase(t);
        String when = isNow ? "Ahora" : "A las " + Sky.hm(t);
        String n;
        StringBuilder i = new StringBuilder();
        if (sun.altitude > 0) {
            n = "Sol al " + Sky.direction(sun.azimuth) + ", " + Math.round(sun.altitude) + "° de alto";
            double shadow = 1 / Math.tan(Math.toRadians(Math.max(sun.altitude, 1)));
            i.append("Algo de 1 metro da una sombra de ")
                    .append(shadow > 20 ? "más de 20 metros" : String.format(Locale.ROOT, "%.1f metros", shadow).replace(".", ","))
                    .append(", hacia el ").append(Sky.direction((sun.azimuth + 180) % 360)).append(".\n");
        } else {
            n = sun.altitude > -6 ? "El sol se acaba de ir" : "Es de noche";
        }
        if (!Double.isNaN(st.sunrise)) {
            i.append("Amanece ").append(Sky.hm(st.sunrise)).append(", se pone ").append(Sky.hm(st.sunset))
                    .append(". Luz dorada desde ").append(Sky.hm(st.goldenEvening)).append(".\n");
        }
        i.append(moon.name()).append(", ")
                .append(Math.round(moon.fraction * 100)).append("% iluminada.");
        showSheet(when, n, i.toString());
        if (isNow) buttons("Elegir una hora", v -> pickSkyTime(), null, null);
        else buttons("Volver a ahora", v -> now(), "Otra hora", v -> pickSkyTime());
    }

    /** Hora exacta: además de la barra, se puede escribir o elegir la hora con el reloj. */
    private void pickSkyTime() {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(skyView.getTime());
        ClockSheets.pickTime(this, "¿A qué hora quieres ver el cielo?", R.drawable.ic_stars,
                c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), "Ver el cielo", (h, m) -> {
            long t = dayStart + h * 3_600_000L + m * 60_000L;
            skyView.setTime(t);
            seek.setProgress((int) ((t - dayStart) / (5 * 60_000L)));
            Sounds.play(this, Sounds.PICK);
            showSky();
        });
    }

    private void startCompass() {
        Sensor s = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        if (s != null) sensors.registerListener(this, s, SensorManager.SENSOR_DELAY_UI);
    }

    // ---------------------------------------------------------------------- nivel

    private void setupLevel() {
        title.setText("Nivel");
        levelView = new LevelView(this);
        addStage(levelView);
        chips.setVisibility(View.GONE);
        levelView.setListener((mode, deg, level) -> {
            String k = "flat".equals(mode) ? "Acostado" : "De canto";
            state.setText(k);
        });
        showSheet("Cómo usarlo", "Apóyalo en lo que quieras medir",
                "Acostado mide una repisa o una mesa. De canto mide un cuadro o una pared. Si tu teléfono tiene la cámara que sobresale, calíbralo primero en algo que sepas que está derecho.");
        levelButtons();
        footer.setText("Apoya el teléfono en la repisa o el cuadro: cuando la burbuja queda al centro, está derecho. Usa el sensor del teléfono, nada sale de aquí.");
    }

    private void levelButtons() {
        buttons(levelView.isCalibrated() ? "Quitar calibración" : "Calibrar", v -> {
            if (levelView.isCalibrated()) levelView.resetCalibration();
            else levelView.calibrate();
            levelButtons();
        }, levelView.isFrozen() ? "Soltar" : "Fijar medida", v -> {
            levelView.setFrozen(!levelView.isFrozen());
            levelButtons();
        });
    }

    // -------------------------------------------------------------------- memoria

    private void setupMemory() {
        title.setText("Red neuronal");
        memoryView = new MemoryView(this);
        addStage(memoryView);
        chips.setVisibility(View.GONE);
        memoryView.setListener(new MemoryView.Listener() {
            @Override
            public void onPick(Memory.Fact f) {
                chosen = f;
                showFact();
            }

            @Override
            public void onTopic(String branch) {
                chosen = null;
                showFact();
            }
        });
        footer.setText("Arrastra para girar, pellizca para acercar. Toca un tema para verlo y un recuerdo para cambiarlo o borrarlo. "
                + "Se guarda solo en este teléfono.");
        memoryView.setFacts(Memory.list(this));
        chosen = null;
        showFact();
    }

    private void showFact() {
        List<Memory.Fact> all = Memory.list(this);
        state.setText(all.size() + (all.size() == 1 ? " dato" : " datos"));
        if (chosen == null) {
            String focus = memoryView.focusedTopic();
            if (focus != null) {
                StringBuilder b = new StringBuilder();
                int n = 0;
                for (Memory.Fact f : all) {
                    if (!f.branch.equals(focus)) continue;
                    if (n < 8) b.append(n == 0 ? "" : "\n").append("• ").append(f.label).append(": ").append(f.value);
                    n++;
                }
                if (n > 8) b.append("\n… y ").append(n - 8).append(" más.");
                showSheet("Red neuronal · " + Memory.branchName(focus),
                        n == 0 ? "Nada en este tema todavía" : n + (n == 1 ? " recuerdo" : " recuerdos"),
                        n == 0 ? "Cuéntale algo a Jueves sobre esto y aparece aquí." : b.toString());
                buttons("Agregar", v -> editFact(null), "Ver todo", v -> {
                    memoryView.focusTopic(null);
                    showFact();
                });
                return;
            }
            int used = memoryView.topicsUsed();
            String stats = memoryView.neurons() + (memoryView.neurons() == 1 ? " neurona · " : " neuronas · ")
                    + memoryView.synapses() + " sinapsis · " + used + (used == 1 ? " tema" : " temas");
            showSheet("Red neuronal", all.isEmpty() ? "Todavía no hay recuerdos" : stats,
                    all.isEmpty() ? "Cuéntame algo, por ejemplo «me llamo Matías» o «mi comida favorita es la pizza»."
                            : topicLine(all));
            buttons("Agregar", v -> editFact(null), null, null);
            return;
        }
        Memory.Fact f = chosen;
        showSheet(Memory.branchName(f.branch), f.label, f.value);
        buttons("Mover de tema", v -> moveFact(f), "Cambiar o borrar", v -> editFact(f));
    }

    /** Pasa el recuerdo a otro tema: un toque en el tema nuevo y listo. */
    private void moveFact(Memory.Fact f) {
        String[] names = new String[Memory.BRANCHES.length];
        int here = 0;
        for (int i = 0; i < names.length; i++) {
            names[i] = Memory.branchName(Memory.BRANCHES[i]);
            if (Memory.BRANCHES[i].equals(f.branch)) here = i;
        }
        new JDialog.Builder(this)
                .setTitle("¿A qué tema lo paso?")
                .setItems(names, (d, which) -> {
                    String to = Memory.BRANCHES[which];
                    if (to.equals(f.branch)) return;
                    Memory.Fact moved = Memory.move(this, f, to);
                    if (moved != null) chosen = moved;
                    memoryView.setFacts(Memory.list(this));
                    showFact();
                    Aviso.make(this, "Lo pasé a " + Memory.branchName(to), Toast.LENGTH_SHORT).show();
                })
                .setSelected(here)
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void deleteFact(Memory.Fact f) {
        new JDialog.Builder(this)
                .setTitle("¿Borro este dato?")
                .setMessage("«" + f.label + ": " + f.value + "». Si lo borro, ya no me voy a acordar.")
                .setPositiveButton("Sí, borrar", (d, w) -> {
                    Memory.remove(this, f);
                    chosen = null;
                    memoryView.setFacts(Memory.list(this));
                    showFact();
                })
                .setNegativeButton("No", null)
                .show();
    }

    /** "Tú 2 · Gustos 3 · Tu gente 1…": cuántos recuerdos tiene cada tema. */
    private static String topicLine(List<Memory.Fact> all) {
        StringBuilder b = new StringBuilder();
        for (String br : Memory.BRANCHES) {
            int n = 0;
            for (Memory.Fact f : all) if (f.branch.equals(br)) n++;
            if (b.length() > 0) b.append(" · ");
            b.append(Memory.branchName(br)).append(' ').append(n);
        }
        return b + ". Toca un tema para verlo de cerca.";
    }

    private void editFact(Memory.Fact f) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        android.widget.EditText label = new android.widget.EditText(this);
        label.setHint("Qué es (por ejemplo: Nombre, Comida favorita)");
        android.widget.EditText value = new android.widget.EditText(this);
        value.setHint("El dato (por ejemplo: Matías)");
        if (f != null) {
            label.setText(f.label);
            value.setText(f.value);
        }
        box.addView(label);
        box.addView(value);
        new JDialog.Builder(this)
                .setTitle(f == null ? "Agregar un dato" : "Cambiar dato")
                .setView(box)
                .setPositiveButton("Guardar", (d, w) -> {
                    String l = label.getText().toString().trim(), v = value.getText().toString().trim();
                    if (l.isEmpty() || v.isEmpty()) return;
                    // si no cambió el nombre del dato, se queda en el tema donde estaba (por si lo moviste)
                    String branch = f != null && f.label.equals(l) ? f.branch : Memory.branchFor(l + " " + v);
                    if (f != null) Memory.remove(this, f);
                    chosen = Memory.put(this, branch, l, v);
                    memoryView.setFacts(Memory.list(this));
                    showFact();
                })
                .setNegativeButton("Cancelar", null)
                .setNeutralButton(f == null ? null : "Borrar", f == null ? null : (d, w) -> deleteFact(f))
                .show();
    }

    // ------------------------------------------------------------------- el mundo

    private GlobeView globeView;
    private double homeLat = Double.NaN, homeLon;
    private long globeBase;

    private void setupGlobe() {
        title.setText("El mundo ahora");
        globeView = new GlobeView(this);
        addStage(globeView);
        chips.setVisibility(View.GONE);
        globeView.setListener(this::showCity);
        globeView.setPointListener(this::showPoint);
        globeBase = System.currentTimeMillis();
        seek.setVisibility(View.VISIBLE); fitSheetLater();
        seek.setMax(96);
        seek.setProgress(0);
        seek.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (!user) return;
                globeView.setTime(System.currentTimeMillis() + p * 15 * 60_000L, p == 0);
                state.setText(p == 0 ? "Ahora" : "En " + Sky.duration(p * 15 * 60_000.0));
            }
        });
        state.setText("Gira con el dedo");
        footer.setText("La hora y el día y la noche se calculan en tu teléfono. El clima del punto que tocas viene de "
                + "Open-Meteo (solo se manda ese punto) y la Estación Espacial de CelesTrak. Tu ubicación no sale del teléfono.");
        showSheet("Cómo usarlo", GLOBE_HOW_TITLE, GLOBE_HOW);
        // el panel no queda vacío: una línea de qué hacer (la ayuda completa sigue en la burbuja «?»)
        showSheet("El mundo", "Toca una ciudad o un punto",
                "Te digo qué hora es allá, si es de día y qué clima hace. La barra adelanta las horas.");
        buttons(null, null, null, null);
        double[] home = knownPlace();
        if (home != null) {
            homeLat = home[0];
            homeLon = home[1];
            globeView.setHome(home[0], home[1]);
        }
        String want = getIntent().getStringExtra("city");
        if (want != null) {
            int i = GlobeView.find(Places.plain(want));
            if (i >= 0) showCity(i);
        }
        Bg.run(io, () -> {
            Astro.Tle t = Iss.load(this);
            main.post(() -> globeView.setIss(t));
        });
    }

    /** La ubicación que ya se conoce, sin pedir permiso ni prender el GPS. */
    private double[] knownPlace() {
        android.location.Location l = CommandHandler.lastKnownLocation(this);
        if (l != null) return new double[]{l.getLatitude(), l.getLongitude()};
        try {
            return new double[]{Double.parseDouble(Prefs.get(this, Prefs.KEY_LAT, "")),
                    Double.parseDouble(Prefs.get(this, Prefs.KEY_LON, ""))};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static final String GLOBE_HOW_TITLE = "Gira el mundo para cualquier lado";
    private static final String GLOBE_HOW = "Toca una ciudad o cualquier punto y te digo qué hora es allá, si es de día, "
            + "qué clima hace y a cuánto queda. Sirve para saber a qué hora llamar a alguien, cuándo es un partido o "
            + "si en un juego online tus amigos de otro país están despiertos. El mar azul es donde es de día y el casi negro donde es de noche; las lucecitas amarillas son ciudades de noche. La barra adelanta las horas.";
    private int globeAsk;

    private void showCity(int i) {
        globeView.select(i);
        long t = globeView.getTime();
        String base = GlobeView.cityInfo(i, t, homeLat, homeLon);
        showSheet("Hora en el mundo", GlobeView.CITIES[i][0] + "  ·  " + GlobeView.clock(i, t), base + "\nViendo el clima allá…");
        globeHomeButton();
        weatherAt((Double) GlobeView.CITIES[i][1], (Double) GlobeView.CITIES[i][2], null, base);
    }

    /** Un punto cualquiera: hora local, clima, si es mar o tierra y qué ciudad queda cerca. */
    private void showPoint(double lat, double lon) {
        double[] near = GlobeView.nearestCity(lat, lon);
        String city = (String) GlobeView.CITIES[(int) near[0]][0];
        boolean land = globeView.isLand(lat, lon);
        String where = near[1] < 60 ? "En " + city
                : (land ? "Tierra firme" : "En el mar") + ", a " + km(near[1]) + " de " + city;
        StringBuilder b = new StringBuilder(where).append('.');
        if (!Double.isNaN(homeLat)) {
            double k = Locator.distance(homeLat, homeLon, lat, lon) / 1000.0;
            b.append(k < 30 ? "\nEs donde estás tú." : "\nQueda a " + km(k) + " de ti.");
        }
        String coords = String.format(Locale.ROOT, "%.1f° %s, %.1f° %s", Math.abs(lat), lat >= 0 ? "N" : "S",
                Math.abs(lon), lon >= 0 ? "E" : "O");
        showSheet("Punto del mundo  ·  " + coords, "Viendo la hora allá…", b.toString());
        globeHomeButton();
        weatherAt(lat, lon, coords, b.toString());
    }

    private static String km(double k) {
        return String.format(Locale.ROOT, "%,d", Math.round(k)).replace(',', '.') + " km";
    }

    private void globeHomeButton() {
        buttons(Double.isNaN(homeLat) ? null : "Volver a mi casa", v -> {
            globeView.select(-1);
            globeView.pick(Double.NaN, 0);
            globeView.setHome(homeLat, homeLon);
            showSheet("Cómo usarlo", GLOBE_HOW_TITLE, GLOBE_HOW);
            buttons(null, null, null, null);
        }, null, null);
    }

    /** Clima de ahora y hora local en un punto, de Open-Meteo. Si coords no es null, también pone la hora como título. */
    private void weatherAt(double lat, double lon, String coords, String base) {
        final int ask = ++globeAsk;
        Bg.run(io, () -> {
            String line, clock = null;
            try {
                org.json.JSONObject j = new org.json.JSONObject(Knowledge.httpGet(String.format(Locale.ROOT,
                        "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f"
                                + "&current=temperature_2m,weather_code,is_day&daily=sunrise,sunset&timezone=auto&forecast_days=1",
                        lat, lon)));
                org.json.JSONObject now = j.getJSONObject("current");
                long off = j.optLong("utc_offset_seconds", 0) * 1000L;
                java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
                c.setTimeInMillis(globeView.getTime() + off);
                clock = String.format(Locale.ROOT, "Allá son las %d:%02d", c.get(java.util.Calendar.HOUR_OF_DAY),
                        c.get(java.util.Calendar.MINUTE));
                org.json.JSONObject d = j.optJSONObject("daily");
                String sun = "";
                if (d != null) {
                    String up = d.getJSONArray("sunrise").optString(0, ""), down = d.getJSONArray("sunset").optString(0, "");
                    if (up.length() >= 16 && down.length() >= 16) {
                        sun = " Sol: sale " + trimHour(up.substring(11, 16)) + " y se pone " + trimHour(down.substring(11, 16)) + ".";
                    }
                }
                line = "Ahora allá: " + Math.round(now.getDouble("temperature_2m")) + "°, "
                        + CommandHandler.sky(now.optInt("weather_code", -1)) + "." + sun;
            } catch (Exception e) {
                line = "No pude ver el clima allá. Revisa la conexión.";
            }
            final String l = line, cl = clock;
            main.post(() -> {
                if (ask != globeAsk || isFinishing()) return;
                if (coords != null) showSheet("Punto del mundo  ·  " + coords, cl != null ? cl : "Punto del mundo", base + "\n" + l);
                else info.setText(base + "\n" + l);
            });
        });
    }

    private static String trimHour(String hhmm) {
        return hhmm.startsWith("0") ? hhmm.substring(1) : hhmm;
    }

    private abstract static class SimpleSeek implements SeekBar.OnSeekBarChangeListener {
        @Override
        public void onStartTrackingTouch(SeekBar s) {
        }

        @Override
        public void onStopTrackingTouch(SeekBar s) {
        }
    }

    // ------------------------------------------------------------------- clima

    private WeatherView weatherView;
    private Forecast forecast;
    private int wMode = WeatherView.RAIN;

    private void setupWeather() {
        title.setText("Lluvia, aire y sol");
        weatherView = new WeatherView(this);
        addStage(weatherView);
        wMode = getIntent().getIntExtra("mode", WeatherView.RAIN);
        String[] names = {"Lluvia", "Temperatura", "Aire", "UV"};
        for (int m = 0; m < names.length; m++) {
            final int mm = m;
            chip(names[m], m == wMode, v -> {
                wMode = mm;
                for (int i = 0; i < chips.getChildCount(); i++) chips.getChildAt(i).setSelected(chips.getChildAt(i) == v);
                weatherView.setMode(mm);
                showWeather();
            });
        }
        weatherView.setMode(wMode);
        weatherView.setListener(h -> {
            seek.setProgress(h);
            showWeather();
        });
        seek.setVisibility(View.VISIBLE); fitSheetLater();
        seek.setMax(23);
        seek.setProgress(0);
        seek.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (!user) return;
                weatherView.setHour(p);
                showWeather();
            }
        });
        state.setText("Toca una hora");
        footer.setText("Pronóstico de Open-Meteo, gratis. Solo sale la ubicación redondeada de tu barrio (más o menos 1 km).");
        showSheet("Cómo usarlo", "Cada columna es una hora",
                "La de adelante es ahora. Toca otra o mueve la barra, y arriba eliges si ver lluvia, temperatura, aire o UV.");
        loadWeather();
    }

    private void loadWeather() {
        state.setText("Actualizando");
        locate((la, lo) -> Bg.run(io, () -> {
            try {
                Forecast f = Forecast.fetch(la, lo);
                main.post(() -> {
                    forecast = f;
                    weatherView.setForecast(f, Math.max(0, f.index(System.currentTimeMillis())));
                    state.setText("Toca una hora");
                    showWeather();
                });
            } catch (Exception e) {
                main.post(() -> {
                    state.setText("Sin conexión");
                    showSheet("", "No pude bajar el pronóstico", "Revisa tu internet e inténtalo de nuevo.");
                    buttons("Reintentar", v -> loadWeather(), null, null);
                });
            }
        }));
    }

    private void showWeather() {
        if (forecast == null) return;
        long now = System.currentTimeMillis();
        int h = weatherView.getHour();
        int i = Math.max(0, forecast.index(now)) + h;
        if (i >= forecast.time.length) return;
        String when = h == 0 ? "Ahora" : "A las " + Forecast.hourOf(forecast.time[i]);
        String n, info;
        switch (wMode) {
            case WeatherView.TEMP:
                n = Math.round(forecast.temp[i]) + "°" + (Double.isNaN(forecast.feels[i]) || Math.abs(forecast.feels[i] - forecast.temp[i]) < 2
                        ? "" : ", se siente como " + Math.round(forecast.feels[i]) + "°");
                info = forecast.clothesAnswer(now, 0);
                break;
            case WeatherView.AIR:
                n = Double.isNaN(forecast.aqi[i]) ? "Sin dato del aire" : "Aire " + Forecast.aqiName(forecast.aqi[i]) + " (" + Math.round(forecast.aqi[i]) + ")";
                info = forecast.airAnswer(now);
                break;
            case WeatherView.UV:
                n = Double.isNaN(forecast.uv[i]) ? "Sin dato de UV" : "UV " + Math.round(forecast.uv[i]) + ", " + Forecast.uvName(forecast.uv[i]);
                info = forecast.uvAnswer(now, 0);
                break;
            default:
                boolean wet = Forecast.rainy(forecast.pop[i], forecast.rain[i]);
                n = wet ? Math.round(forecast.pop[i]) + "% de lluvia" + (forecast.rain[i] > 0 ? ", " + String.format(Locale.ROOT, "%.1f", forecast.rain[i]).replace('.', ',') + " mm" : "")
                        : Double.isNaN(forecast.pop[i]) ? "Sin dato" : "Sin lluvia (" + Math.round(forecast.pop[i]) + "%)";
                info = forecast.rainAnswer(now, 0);
        }
        showSheet(when, n, info);
        buttons(h == 0 ? null : "Volver a ahora", v -> {
            weatherView.setHour(0);
            seek.setProgress(0);
            showWeather();
        }, "¿Tiendo ropa?", v -> showSheet("Para tender", "La mejor hora", forecast.laundryAnswer(System.currentTimeMillis())));
    }

    // ------------------------------------------------------------------ estrellas

    private StarView starView;

    private void setupStars() {
        title.setText("Apunta al cielo");
        starView = new StarView(this);
        addStage(starView);
        chips.setVisibility(View.GONE);
        state.setText("Levanta el teléfono");
        footer.setText("Se calcula en tu teléfono con la hora y tu ubicación. Solo la órbita de la Estación Espacial viene de internet.");
        starView.setListener((n, i) -> {
            if (n == null) starsHelp();
            else showSheet("En la mira", n, i);
        });
        starsHelp();
        buttons("Buscar…", v -> pickGoal(), null, null);
        String goal = getIntent().getStringExtra("goal");
        if (goal != null) starView.setGoal(goal);
        locate((la, lo) -> starView.setPlace(la, lo));
        Bg.run(io, () -> {
            Astro.Tle t = Iss.load(this);
            main.post(() -> starView.setIss(t));
        });
        if (sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) == null) state.setText("Muévelo con el dedo");
    }

    private void starsHelp() {
        showSheet("Cómo usarlo", "Apunta el teléfono al cielo",
                "Lo que quede dentro del círculo te lo cuento aquí. Con dos dedos acercas. Si quieres encontrar algo, toca Buscar.");
    }

    private void pickGoal() {
        final String[] shown = {"La luna", "Venus (el lucero)", "Marte", "Júpiter", "Saturno", "La Cruz del Sur",
                "Las Tres Marías", "Sirio", "Antares", "La Estación Espacial"};
        final String[] names = {"Luna", "Venus", "Marte", "Júpiter", "Saturno", "Acrux", "Alnilam", "Sirio", "Antares", "Estación Espacial"};
        new JDialog.Builder(this)
                .setTitle("¿Qué buscas?")
                .setItems(shown, (d, w) -> {
                    starView.setGoal(names[w]);
                    state.setText("Sigue la flecha");
                })
                .show();
    }

    // ------------------------------------------------------------ estación espacial

    private List<Astro.Pass> issPasses = new ArrayList<>();
    private int issShown;
    private Astro.Tle issTle;

    private void setupIss() {
        title.setText("Estación Espacial");
        skyView = new SkyView(this);
        addStage(skyView);
        chips.setVisibility(View.GONE);
        state.setText("Arrastra para girar");
        footer.setText("La órbita viene de CelesTrak, gratis, y el paso se calcula en tu teléfono. Puede correrse un par de minutos.");
        showSheet("", "Calculando sus pasos…", "");
        loadIss();
    }

    private void loadIss() {
        locate((la, lo) -> {
            lat = la;
            lon = lo;
            skyView.setPlace(la, lo);
            Bg.run(io, () -> {
                Astro.Tle t = Iss.load(this);
                List<Astro.Pass> list = t == null ? new ArrayList<>() : Astro.passes(t, System.currentTimeMillis(), 96, la, lo);
                main.post(() -> {
                    issTle = t;
                    if (t == null) {
                        showSheet("", "No pude bajar su órbita", "Revisa tu internet e inténtalo de nuevo.");
                        buttons("Reintentar", v -> loadIss(), null, null);
                        return;
                    }
                    issPasses = new ArrayList<>();
                    for (Astro.Pass p : list) if (p.visible) issPasses.add(p);
                    if (issPasses.isEmpty()) issPasses = list;
                    issShown = 0;
                    showPass();
                });
            });
        });
    }

    private void showPass() {
        long now = System.currentTimeMillis();
        if (issPasses.isEmpty()) {
            skyView.setPass(null, issTle);
            showSheet("Próximos 4 días", "No pasa por encima de ti", "Vuelve a mirar en unos días.");
            buttons(null, null, null, null);
            return;
        }
        Astro.Pass p = issPasses.get(issShown);
        skyView.setPass(p, issTle);
        skyView.setTime(p.peak);
        String k = p.visible ? (issShown == 0 ? "Próximo paso que se ve" : "Otro paso que se ve") : "Próximo paso (no se ve)";
        // El día y la hora ya van en el título: el texto parte por cómo cruza.
        String says = Astro.passText(p, now);
        int cut = says.indexOf(": ");
        if (cut > 0) says = Character.toUpperCase(says.charAt(cut + 2)) + says.substring(cut + 3);
        String info = says + (p.visible
                ? "\nSe ve como un punto brillante que cruza sin parpadear, más rápido que un avión. La línea llena es cuando se ve."
                : "\nEn estos días pasa de día o en la sombra de la Tierra, así que no se alcanza a ver.");
        showSheet(k, Astro.when(p.start, now) + " a las " + Sky.hm(p.start), info);
        buttons(issPasses.size() > 1 ? "Siguiente paso" : null, v -> {
            issShown = (issShown + 1) % issPasses.size();
            showPass();
        }, "Buscarla en el cielo", v -> startActivity(new Intent(this, ToolActivity.class)
                .putExtra(EXTRA_TOOL, STARS).putExtra("goal", "Estación Espacial")));
    }

    // ------------------------------------------------------------------ mi casa

    private HouseView houseView;
    private List<HouseView.Room> rooms = new ArrayList<>();
    private boolean demo;

    private void setupHouse() {
        title.setText("Mi casa");
        houseView = new HouseView(this);
        addStage(houseView);
        chips.setVisibility(View.GONE);
        state.setText("Toca una pieza");
        footer.setText("Les habla a tus luces por el wifi (las de Tuya, si no responden, por su nube). Las piezas salen del nombre de cada equipo.");
        houseView.setListener(this::toggleRoom);
        loadRooms();
    }

    private void loadRooms() {
        List<Home.Device> all = Home.list(this);
        demo = all.isEmpty();
        if (demo) {
            all = new ArrayList<>();
            for (String n : new String[]{"Luz living", "Lámpara pieza", "Luz cocina"}) {
                Home.Device d = new Home.Device();
                d.name = n;
                d.on = n.contains("living");
                all.add(d);
            }
        }
        rooms = HouseView.rooms(all);
        houseView.setRooms(rooms);
        if (demo) {
            showSheet("Así se va a ver", "Todavía no conectas tus luces",
                    "Esto es un ejemplo. En Mi casa conectas tus luces una vez y aparecen tus piezas de verdad.");
        } else {
            showSheet("Cómo usarlo", "Toca una pieza para prender o apagar",
                    "Se prenden o se apagan todas las luces de esa pieza. Si una quedó en Otros, ponle el nombre de la pieza en la app de tus luces.");
        }
        buttons("Ajustes de la casa", v -> startActivity(new Intent(this, HomeActivity.class)),
                demo ? null : "Apagar todo", v -> allRooms(false));
    }

    private void toggleRoom(int i) {
        if (i >= rooms.size()) return;
        HouseView.Room r = rooms.get(i);
        boolean on = !r.on();
        if (demo) {
            for (Home.Device d : r.devices) d.on = on;
            showSheet("Ejemplo", r.name + (on ? " prendida" : " apagada"), "Cuando conectes tus luces, esto las prende de verdad.");
            return;
        }
        houseView.setBusy(i);
        state.setText((on ? "Prendiendo " : "Apagando ") + r.name.toLowerCase(Locale.ROOT));
        Bg.run(io, () -> {
            String err = null;
            int ok = 0;
            for (Home.Device d : r.devices) {
                String e = Home.apply(this, d, Home.power(d, on));
                if (e == null) ok++;
                else err = e;
            }
            final String fe = err;
            final int fok = ok;
            main.post(() -> {
                houseView.setBusy(-1);
                state.setText("Toca una pieza");
                if (fok == 0) showSheet(r.name, "No respondió", fe == null ? "" : "Detalle: " + fe + ".");
                else showSheet(r.name, on ? "Prendida" : "Apagada", fok < r.devices.size() ? "Uno de los equipos no respondió." : "");
            });
        });
    }

    private void allRooms(boolean on) {
        for (int i = 0; i < rooms.size(); i++) if (rooms.get(i).on() != on) toggleRoom(i);
    }

    // -------------------------------------------------------------------- sensores

    @Override
    public void onSensorChanged(SensorEvent e) {
        int type = e.sensor.getType();
        if ((type == Sensor.TYPE_GRAVITY || type == Sensor.TYPE_ACCELEROMETER) && levelView != null) {
            levelView.onGravity(e.values[0], e.values[1], e.values[2]);
        } else if (type == Sensor.TYPE_ROTATION_VECTOR && starView != null) {
            starView.onRotation(e.values);
            if (starView.usingSensor() && !"Moviendo el teléfono".contentEquals(state.getText())) state.setText("Moviendo el teléfono");
        } else if (type == Sensor.TYPE_ROTATION_VECTOR && skyView != null) {
            SensorManager.getRotationMatrixFromVector(rot, e.values);
            SensorManager.getOrientation(rot, orient);
            float deg = (float) ((Math.toDegrees(orient[0]) + 360) % 360);
            if (Float.isNaN(heading)) heading = deg;
            float diff = ((deg - heading) % 360 + 540) % 360 - 180;
            heading = (heading + diff * 0.2f + 360) % 360;
            skyView.setHeading(heading);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }
}
