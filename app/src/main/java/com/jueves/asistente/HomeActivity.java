package com.jueves.asistente;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Mi casa: prender, apagar y cambiar de color tus luces y enchufes. Tuya / Smart
 * Life (por el wifi y, si no responden, por internet) y Philips Hue, WiZ,
 * Yeelight, Govee y Shelly (solo por el wifi, sin cuentas; ver Lights).
 */
public class HomeActivity extends Activity {

    static final String TUYA_PAGE = "https://platform.tuya.com/";

    private static final int[][] SWATCHES = {
            {0, 0xFFFF5A4E}, {30, 0xFFFF9A3C}, {55, 0xFFFFD84A}, {120, 0xFF5BE37A}, {195, 0xFF5CC8FF},
            {230, 0xFF4E6BFF}, {275, 0xFFA66BFF}, {330, 0xFFFF6BB5},
    };

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private LinearLayout list;
    private TextView state;
    private View setup, allRow;
    private boolean tuyaOpen;
    private float dp;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_home);
        dp = getResources().getDisplayMetrics().density;
        list = findViewById(R.id.homeList);
        state = findViewById(R.id.homeState);
        setup = findViewById(R.id.homeSetup);
        allRow = findViewById(R.id.homeAll);
        findViewById(R.id.btnBack).setOnClickListener(v -> onBackPressed());
        findViewById(R.id.btnScan).setOnClickListener(v -> {
            MainActivity.press(v);
            wifiScan();
            if (Home.hasCloud(this)) refreshFromCloud(false);
        });
        findViewById(R.id.btnWifiScan).setOnClickListener(v -> {
            MainActivity.press(v);
            wifiScan();
        });
        findViewById(R.id.btnTuyaOpen).setOnClickListener(v -> {
            MainActivity.press(v);
            startWizard(true);
        });
        findViewById(R.id.btnWifiOpen).setOnClickListener(v -> {
            MainActivity.press(v);
            startWizard(false);
        });
        findViewById(R.id.btnAllOn).setOnClickListener(v -> all(true));
        findViewById(R.id.btnAllOff).setOnClickListener(v -> all(false));
        findViewById(R.id.btnWizBack).setOnClickListener(v -> {
            MainActivity.press(v);
            if (step == 0) closeWizard();
            else showStep(step - 1);
        });
        findViewById(R.id.btnWizNext).setOnClickListener(v -> {
            MainActivity.press(v);
            if (step >= steps().length - 1) closeWizard();
            else showStep(step + 1);
        });
        findViewById(R.id.btnTuyaPage).setOnClickListener(v -> {
            MainActivity.press(v);
            Runnable r = steps()[step].action;
            if (r != null) r.run();
        });
        findViewById(R.id.btnTuyaPaste).setOnClickListener(v -> {
            MainActivity.press(v);
            pasteKey();
        });
        Spinner region = findViewById(R.id.spTuyaRegion);
        JDialog.asSheet(region, "Región del proyecto");
        String[] names = new String[TuyaCloud.REGIONS.length];
        int sel = 0;
        String saved = Prefs.get(this, Prefs.KEY_TUYA_REGION, "us");
        for (int i = 0; i < names.length; i++) {
            names[i] = TuyaCloud.REGIONS[i][1];
            if (TuyaCloud.REGIONS[i][0].equals(saved)) sel = i;
        }
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, R.layout.spinner_item, names);
        ad.setDropDownViewResource(R.layout.spinner_drop);
        region.setAdapter(ad);
        region.setSelection(sel);
        EditText id = findViewById(R.id.etTuyaId), secret = findViewById(R.id.etTuyaSecret);
        id.setText(Prefs.get(this, Prefs.KEY_TUYA_ID, ""));
        secret.setText(Prefs.get(this, Prefs.KEY_TUYA_SECRET, ""));
        findViewById(R.id.btnTuyaSave).setOnClickListener(v -> {
            MainActivity.press(v);
            Prefs.set(this, Prefs.KEY_TUYA_ID, id.getText().toString());
            Prefs.set(this, Prefs.KEY_TUYA_SECRET, secret.getText().toString());
            Prefs.set(this, Prefs.KEY_TUYA_REGION, TuyaCloud.REGIONS[region.getSelectedItemPosition()][0]);
            refreshFromCloud(true);
        });
        render();
    }

    // ------------------------------------------------------------ paso a paso

    /** Un paso: título, explicación y, si tiene, un botón que hace algo (abrir la página, buscar). */
    private static final class Step {
        final String title, body, actionLabel;
        final Runnable action;
        final boolean fields;

        Step(String title, String body, String actionLabel, Runnable action, boolean fields) {
            this.title = title;
            this.body = body;
            this.actionLabel = actionLabel;
            this.action = action;
            this.fields = fields;
        }
    }

    private boolean tuyaFlow = true;
    private int step;

    private Step[] steps() {
        if (tuyaFlow) return new Step[]{
                new Step("Antes de empezar",
                        "Esto se hace una sola vez y toma unos 10 minutos. Tuya pide un permiso gratis para que otra app, "
                                + "en este caso Jueves, maneje tus equipos.\n\n"
                                + "Necesitas:\n• Tus luces ya agregadas en la app Tuya o Smart Life.\n"
                                + "• Un computador o un segundo teléfono para un paso (ahí vas a escanear un código).\n\n"
                                + "Si tu bombilla es solo Bluetooth (en la app Tuya aparece el ícono de Bluetooth o dice «Sin conexión» "
                                + "cuando te alejas), no tiene wifi: igual conéctala aquí, porque Tuya me da su clave y la manejo "
                                + "por Bluetooth cuando estás cerca.",
                        null, null, false),
                new Step("Crea tu cuenta de Tuya para desarrolladores",
                        "Toca el botón, elige «Sign Up» y crea una cuenta gratis. Puede ser el mismo correo de tu app Tuya. "
                                + "La página está en inglés, pero te digo qué tocar en cada paso.",
                        "Abrir la página de Tuya", this::openTuyaPage, false),
                new Step("Crea el proyecto",
                        "En el menú de la izquierda toca Cloud, después Development y el botón «Create Cloud Project». Llénalo así:\n\n"
                                + "• Project Name: Jueves\n• Industry: Smart Home\n• Development Method: Smart Home\n"
                                + "• Data Center: Western America (para Chile y Sudamérica)\n\n"
                                + "Toca Create. Si después te muestra una lista de servicios (API), deja los que vienen marcados y toca Authorize.",
                        "Abrir la página de Tuya", this::openTuyaPage, false),
                new Step("Une tu app de Tuya al proyecto",
                        "En el proyecto entra a la pestaña Devices, después Link App Account y Add App Account. Va a salir un código QR.\n\n"
                                + "En el teléfono abre la app Tuya o Smart Life, toca «Yo» (abajo a la derecha) y el ícono de escanear "
                                + "(arriba a la derecha). Escanea el código y confirma.\n\n"
                                + "El código tiene que estar en otra pantalla (un computador u otro teléfono), porque este mismo teléfono no se puede escanear a sí mismo.",
                        "Abrir la app Tuya", this::openTuyaApp, false),
                new Step("Copia tus dos claves",
                        "Vuelve a la pestaña Overview del proyecto. Copia el «Access ID» (también se llama Client ID) y pégalo abajo. "
                                + "Después copia el «Access Secret» (Client Secret) y pégalo en el segundo campo.\n\n"
                                + "La región es la que elegiste en el paso 3: Western America es «América».",
                        null, null, true),
                new Step("Listo",
                        Home.hasCloud(this) ? "Tu cuenta de Tuya quedó conectada. Tus equipos aparecen arriba: tócalos para "
                                + "prenderlos o di «Jueves, prende la luz de mi pieza»."
                                : "Todavía no se conectó. Vuelve al paso anterior, revisa que las claves estén bien copiadas y toca «Probar y traer mis equipos».",
                        null, null, false),
        };
        return new Step[]{
                new Step("Prepara tus luces",
                        "Según la marca, en su propia app:\n\n"
                                + "• Philips Hue: ten cerca el puente, te voy a pedir que aprietes su botón.\n"
                                + "• WiZ: en Ajustes, activa «Permitir comunicación local».\n"
                                + "• Yeelight: en cada luz, activa «Control LAN».\n"
                                + "• Govee: en cada luz, entra a sus ajustes y activa «LAN Control».\n"
                                + "• Shelly: no hay que hacer nada.",
                        null, null, false),
                new Step("El mismo wifi",
                        "El teléfono tiene que estar conectado al wifi de la casa (no a datos móviles), el mismo de las luces. "
                                + "Las luces tienen que estar con corriente: el interruptor de la pared encendido.",
                        "Abrir ajustes de wifi", () -> {
                            try {
                                startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS));
                            } catch (Exception ignored) {
                            }
                        }, false),
                new Step("Buscar tus luces",
                        "Toca el botón y espera unos segundos. Las que encuentre aparecen arriba, listas para usar.",
                        "Buscar luces ahora", this::wifiScan, false),
        };
    }

    private void startWizard(boolean tuya) {
        tuyaFlow = tuya;
        tuyaOpen = true;
        setup.setVisibility(View.VISIBLE);
        ((TextView) findViewById(R.id.homeSetupNote)).setText(tuya
                ? "Las claves quedan solo en este teléfono. Jueves las usa para bajar la lista de tus equipos y la clave de cada "
                + "uno; después les habla directo por tu wifi (o por Bluetooth). Si un equipo no responde, le manda la orden por internet a Tuya."
                : "");
        showStep(tuya && Home.hasCloud(this) ? 5 : 0);
        setup.post(() -> ((android.widget.ScrollView) findViewById(R.id.homeScroll)).smoothScrollTo(0, setup.getTop()));
    }

    private void closeWizard() {
        tuyaOpen = false;
        setup.setVisibility(View.GONE);
    }

    private void showStep(int i) {
        Step[] all = steps();
        step = Math.max(0, Math.min(i, all.length - 1));
        Step s = all[step];
        ((TextView) findViewById(R.id.wizStep)).setText("Paso " + (step + 1) + " de " + all.length);
        ((TextView) findViewById(R.id.wizTitle)).setText(s.title);
        ((TextView) findViewById(R.id.homeSteps)).setText(s.body);
        Button act = findViewById(R.id.btnTuyaPage);
        act.setVisibility(s.action == null ? View.GONE : View.VISIBLE);
        if (s.actionLabel != null) act.setText(s.actionLabel);
        findViewById(R.id.wizFields).setVisibility(s.fields ? View.VISIBLE : View.GONE);
        ((Button) findViewById(R.id.btnWizBack)).setText(step == 0 ? "Cerrar" : "Atrás");
        Button next = findViewById(R.id.btnWizNext);
        next.setText(step == all.length - 1 ? "Terminar" : "Siguiente");
        next.setVisibility(s.fields ? View.GONE : View.VISIBLE);
        LinearLayout dots = findViewById(R.id.wizDots);
        dots.removeAllViews();
        for (int k = 0; k < all.length; k++) {
            View d = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (4 * dp), 1f);
            lp.setMargins((int) (2 * dp), 0, (int) (2 * dp), 0);
            d.setLayoutParams(lp);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(2 * dp);
            g.setColor(getColor(k <= step ? R.color.accent : R.color.line));
            d.setBackground(g);
            dots.addView(d);
        }
        View card = findViewById(R.id.homeSetup);
        card.setAlpha(0.4f);
        card.setTranslationX(14 * dp);
        card.animate().alpha(1f).translationX(0).setDuration(240).start();
    }

    private void openTuyaPage() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(TUYA_PAGE)));
        } catch (Exception e) {
            Aviso.make(this, "No encontré un navegador para abrir la página", Toast.LENGTH_SHORT).show();
        }
    }

    private void openTuyaApp() {
        for (String pkg : new String[]{"com.tuya.smart", "com.tuya.smartlife"}) {
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) {
                try {
                    startActivity(i);
                    return;
                } catch (Exception ignored) {
                }
            }
        }
        Aviso.make(this, "No encontré la app Tuya ni Smart Life en este teléfono", Toast.LENGTH_LONG).show();
    }

    /** Pega lo copiado en el primer campo vacío (o en el que tiene el foco). */
    private void pasteKey() {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        CharSequence t = null;
        try {
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            }
        } catch (Exception ignored) {
        }
        if (t == null || t.toString().trim().isEmpty()) {
            Aviso.make(this, "No hay nada copiado. Copia la clave en la página de Tuya y vuelve.", Toast.LENGTH_LONG).show();
            return;
        }
        String v = t.toString().trim();
        EditText id = findViewById(R.id.etTuyaId), secret = findViewById(R.id.etTuyaSecret);
        EditText target = secret.hasFocus() ? secret : id.hasFocus() ? id
                : id.getText().toString().trim().isEmpty() ? id : secret;
        target.setText(v);
        Aviso.make(this, target == id ? "Pegué el Access ID. Ahora copia el Access Secret." : "Pegué el Access Secret",
                Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        super.onBackPressed();
        overridePendingTransition(R.anim.jv_close_enter, R.anim.jv_close_exit);
        Sounds.play(this, Sounds.CLOSE);
    }

    /** Busca luces de otras marcas en el wifi y agrega las nuevas. */
    private void wifiScan() {
        if (Lights.subnet(this) == null) {
            state.setText("Conéctate al wifi de la casa");
            Aviso.make(this, "Para buscar luces, el teléfono tiene que estar en el wifi de la casa", Toast.LENGTH_LONG).show();
            return;
        }
        state.setText("Buscando luces en tu wifi…");
        findViewById(R.id.btnWifiScan).setEnabled(false);
        Bg.run(io, () -> {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiManager.MulticastLock lock = wm == null ? null : wm.createMulticastLock("jueves_luces");
            Lights.Scan found;
            try {
                if (lock != null) lock.acquire();
                found = Lights.scan(this, null);
            } finally {
                if (lock != null && lock.isHeld()) lock.release();
            }
            int added = Lights.merge(this, found.devices);
            int total = found.devices.size();
            List<Lights.Bridge> bridges = found.bridges;
            main.post(() -> {
                if (isFinishing()) return;
                findViewById(R.id.btnWifiScan).setEnabled(true);
                render();
                if (total == 0 && bridges.isEmpty()) {
                    state.setText("No encontré luces de esas marcas");
                    ((TextView) findViewById(R.id.brandsNote)).setText("No encontré luces de Hue, WiZ, Yeelight, Govee ni Shelly. "
                            + "Revisa que estén prendidas y en el mismo wifi que el teléfono. En Yeelight y Govee hay que activar "
                            + "el control por LAN en su app. Si son de Tuya o Smart Life, toca «Tengo Tuya o Smart Life».");
                } else if (total > 0) {
                    state.setText(added > 0 ? "Encontré " + added + (added == 1 ? " luz nueva" : " luces nuevas")
                            : "Están todas, actualicé dónde está cada una");
                }
                for (Lights.Bridge b : bridges) askHue(b);
            });
        });
    }

    /** El puente Hue da permiso solo si aprietas su botón redondo justo antes. */
    private void askHue(Lights.Bridge b) {
        new JDialog.Builder(this)
                .setTitle("Encontré tu puente Hue")
                .setMessage("Aprieta el botón redondo de arriba del puente y después toca Listo. Tienes 30 segundos.")
                .setPositiveButton("Listo", (dlg, w) -> {
                    state.setText("Pidiendo permiso al puente…");
                    Bg.run(io, () -> {
                        String err = Lights.huePair(this, b);
                        int added = 0;
                        String fail = err;
                        if (err == null) {
                            try {
                                added = Lights.merge(this, Lights.hueLights(b, Prefs.get(this, "hue_user_" + b.id, "")));
                            } catch (Exception e) {
                                fail = "el puente dio permiso, pero no me mostró las luces";
                            }
                        }
                        int fAdded = added;
                        String fFail = fail;
                        main.post(() -> {
                            if (isFinishing()) return;
                            render();
                            if (fFail == null) {
                                state.setText("Hue conectado: " + fAdded + (fAdded == 1 ? " luz nueva" : " luces nuevas"));
                            } else if (fFail.equals("button")) {
                                Aviso.make(this, "El puente no vio el botón apretado. Apriétalo y toca Listo de nuevo.", Toast.LENGTH_LONG).show();
                                askHue(b);
                            } else {
                                state.setText("No se pudo con Hue");
                                Aviso.make(this, "Hue: " + fFail, Toast.LENGTH_LONG).show();
                            }
                        });
                    });
                })
                .setNegativeButton("Ahora no", null)
                .show();
    }

    private void refreshFromCloud(boolean fromSetup) {
        if (!Home.hasCloud(this)) {
            if (fromSetup) {
                Aviso.make(this, "Faltan las dos claves: el Access ID y el Access Secret", Toast.LENGTH_LONG).show();
                return;
            }
            startWizard(true);
            state.setText("Falta conectar tu cuenta de Tuya");
            return;
        }
        state.setText("Trayendo tus equipos…");
        Bg.run(io, () -> {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiManager.MulticastLock lock = wm == null ? null : wm.createMulticastLock("jueves_casa");
            try {
                if (lock != null) lock.acquire();
                int n = Home.importAll(this);
                main.post(() -> {
                    render();
                    if (n == 0) state.setText("Tuya no tiene equipos en esa cuenta");
                    if (fromSetup && n > 0) Aviso.make(this, "Listo, traje " + n + (n == 1 ? " equipo" : " equipos"), Toast.LENGTH_SHORT).show();
                    if (fromSetup && tuyaOpen && tuyaFlow) showStep(5);
                });
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "No pude conectar con Tuya." : e.getMessage();
                main.post(() -> {
                    state.setText("No se pudo");
                    if (fromSetup || tuyaOpen) {
                        tuyaFlow = true;
                        tuyaOpen = true;
                        setup.setVisibility(View.VISIBLE);
                        showStep(4);
                        ((TextView) findViewById(R.id.homeSetupNote)).setText(msg);
                    } else {
                        Aviso.make(this, msg, Toast.LENGTH_LONG).show();
                    }
                });
            } finally {
                if (lock != null && lock.isHeld()) lock.release();
            }
        });
    }

    private boolean askedBle;

    private void render() {
        List<Home.Device> devices = Home.list(this);
        list.removeAllViews();
        allRow.setVisibility(devices.size() > 1 ? View.VISIBLE : View.GONE);
        setup.setVisibility(tuyaOpen ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.brandsEyebrow)).setText(devices.isEmpty() ? "Conectar luces" : "Agregar más");
        ((TextView) findViewById(R.id.brandsTitle)).setText(devices.isEmpty() ? "¿Con qué app prendes tus luces hoy?" : "¿Tienes más luces?");
        if (devices.isEmpty()) {
            state.setText("Luces y enchufes");
            return;
        }
        int local = 0, ble = 0;
        for (Home.Device d : devices) {
            if (d.local()) local++;
            if (Home.bluetoothOnly(d)) ble++;
        }
        state.setText(devices.size() + (devices.size() == 1 ? " equipo" : " equipos") + " · "
                + local + " por wifi" + (ble > 0 ? " · " + ble + " por Bluetooth" : ""));
        // las de solo Bluetooth necesitan este permiso para que Jueves las busque
        if (ble > 0 && !TuyaBle.allowed(this) && !askedBle) {
            askedBle = true;
            requestPermissions(TuyaBle.permissions(), 77);
        }
        for (Home.Device d : devices) list.addView(card(d));
    }

    private View card(Home.Device d) {
        LinearLayout card = (LinearLayout) getLayoutInflater().inflate(R.layout.card_device, list, false);
        TextView name = card.findViewById(R.id.devName), kind = card.findViewById(R.id.devKind);
        Button power = card.findViewById(R.id.devPower);
        SeekBar bright = card.findViewById(R.id.devBright);
        LinearLayout colours = card.findViewById(R.id.devColours);
        View glow = card.findViewById(R.id.devGlow);
        name.setText(d.name);
        kind.setText((d.isLight() ? "Luz" : "Enchufe") + " · " + Lights.brandName(d.brand)
                + " · " + (d.local() ? "por wifi" : Home.bluetoothOnly(d) ? "por Bluetooth" : "por internet")
                + (d.online || Home.bluetoothOnly(d) ? "" : " · desconectado"));
        card.setOnLongClickListener(v -> {
            new JDialog.Builder(this)
                    .setTitle("¿Quitar «" + d.name + "»?")
                    .setMessage("Jueves deja de manejarla. La puedes volver a buscar cuando quieras.")
                    .setPositiveButton("Quitar", (dlg, w) -> {
                        Home.remove(this, d.id);
                        render();
                    })
                    .setNegativeButton("Cancelar", null)
                    .show();
            return true;
        });
        paint(d, power, glow);
        power.setOnClickListener(v -> {
            MainActivity.press(v);
            send(d, Home.power(d, !d.on), power, glow);
        });
        if (d.isLight() && d.brightCode() != null) {
            bright.setVisibility(View.VISIBLE);
            bright.setMax(100);
            bright.setProgress(d.brightPct);
            bright.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar s, int p, boolean u) {
                }

                @Override
                public void onStartTrackingTouch(SeekBar s) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar s) {
                    send(d, Home.brightness(d, Math.max(1, s.getProgress())), power, glow);
                }
            });
        }
        if (d.isLight() && (d.colourCode() != null || d.tempCode() != null)) {
            colours.setVisibility(View.VISIBLE);
            if (d.tempCode() != null) {
                colours.addView(swatch(0xFFFFC98A, v -> send(d, Home.white(d, 0), power, glow)));
                colours.addView(swatch(0xFFF4F7FF, v -> send(d, Home.white(d, 100), power, glow)));
            }
            if (d.colourCode() != null) {
                for (int[] s : SWATCHES) colours.addView(swatch(s[1], v -> send(d, Home.colour(d, s[0], 100), power, glow)));
            }
        }
        return card;
    }

    private View swatch(int color, View.OnClickListener l) {
        View v = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        g.setStroke((int) dp, 0x33FFFFFF);
        v.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (30 * dp), (int) (30 * dp));
        lp.rightMargin = (int) (9 * dp);
        lp.gravity = Gravity.CENTER_VERTICAL;
        v.setLayoutParams(lp);
        v.setOnClickListener(x -> {
            MainActivity.press(x);
            l.onClick(x);
        });
        return v;
    }

    private void paint(Home.Device d, Button power, View glow) {
        power.setText(d.on ? "Apagar" : "Prender");
        power.setActivated(d.on);
        glow.setAlpha(d.on ? 0.35f + 0.65f * d.brightPct / 100f : 0.08f);
    }

    private void send(Home.Device d, Home.Order o, Button power, View glow) {
        state.setText("Mandando a " + d.name + "…");
        Bg.run(io, () -> {
            String err = Home.apply(this, d, o);
            main.post(() -> {
                if (err == null) {
                    state.setText("Listo");
                    paint(d, power, glow);
                } else {
                    state.setText("No se pudo");
                    Aviso.make(this, d.name + ": " + err, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void all(boolean on) {
        state.setText(on ? "Prendiendo todo…" : "Apagando todo…");
        Bg.run(io, () -> {
            int ok = 0, n = 0;
            for (Home.Device d : Home.list(this)) {
                n++;
                if (Home.apply(this, d, Home.power(d, on)) == null) ok++;
            }
            int fOk = ok, fN = n;
            main.post(() -> {
                render();
                state.setText(fOk == fN ? "Listo" : fOk + " de " + fN + " respondieron");
            });
        });
    }
}
