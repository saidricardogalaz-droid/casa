package com.jueves.asistente;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;

/**
 * Easter egg: «¿en honor a quién se hizo esta app?» → «Por Maximiliano Constancio», y las fotos de
 * assets/honor pasan lento, con fundido y un zoom suave, mientras suena el toque de silencio en trompeta
 * (hecha aquí mismo con sonido sintetizado, sin archivos de audio). Se cierra tocando.
 *
 * Para quitarlo: pon ON en false, o borra este archivo, la carpeta assets/honor y su línea en
 * CommandHandler y en el manifiesto.
 */
public class HonorActivity extends Activity {

    /** El interruptor del easter egg. */
    static final boolean ON = true;
    static final String NAME = "Maximiliano Constancio";
    private static final int PHOTOS = 9;
    private static final long EACH = 4300, FADE = 1300;

    /**
     * La llave: solo se guarda la huella SHA-256 de la contraseña (en minúsculas, sin espacios y sin
     * punto final), nunca la contraseña. Mientras esté vacía, el homenaje se abre sin pedir nada.
     */
    static final String KEY_HASH = "";
    /** Se marca en este celular cuando alguien escribió bien la contraseña una vez: desde ahí, huella. */
    static final String KEY_OPENED = "honor_ok";

    private final Handler main = new Handler(Looper.getMainLooper());
    private ImageView[] frames = new ImageView[2];
    private int shown = -1, current = 0;
    private TextView card1, card2;
    private LinearLayout card;
    private AudioTrack track;
    private volatile boolean done;

    /** «en honor a quién se hizo esta app», «a quién está dedicada», «por quién hiciste esta aplicación». */
    static boolean asks(String t) {
        if (!ON) return false;
        return t.matches(".*\\b(en honor a|en honor de|dedicad[ao] a|dedicas?|por) quien\\b.*\\b(app|aplicacion|jueves|esto|hiciste|hicieron|creaste|crearon|hizo|creo)\\b.*")
                || t.matches(".*\\ba quien (esta|va|fue) dedicad[ao]\\b.*")
                || t.matches(".*\\b(a quien|para quien) (le )?(dedicas|dedicaste|hiciste|creaste) (esta|la|tu)? ?(app|aplicacion)\\b.*")
                || t.matches(".*\\ben honor a quien\\b.*");
    }

    static void open(Context c) {
        c.startActivity(new Intent(c, HonorActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        CrashLog.install(this);
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        w.setStatusBarColor(Color.BLACK);
        w.setNavigationBarColor(Color.BLACK);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        for (int i = 0; i < 2; i++) {
            ImageView v = new ImageView(this);
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            v.setAlpha(0f);
            frames[i] = v;
            root.addView(v, new FrameLayout.LayoutParams(-1, -1));
        }
        View shade = new View(this);
        shade.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xCC000000, 0x00000000, 0x00000000}));
        root.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card1 = text("EN HONOR A", 13, 0xFF27DDEE, 0.34f);
        card2 = text(NAME.toUpperCase(java.util.Locale.ROOT), 26, Color.WHITE, 0.08f);
        card2.setShadowLayer(dp(18), 0, 0, 0xCC27DDEE);
        card.addView(card1);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(12);
        card.addView(card2, lp);
        card.setAlpha(0f);
        root.addView(card, new FrameLayout.LayoutParams(-1, -1));

        TextView hint = text("Toca para cerrar", 11, 0x88FFFFFF, 0.1f);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hl.bottomMargin = dp(26);
        root.addView(hint, hl);

        root.setOnClickListener(v -> finish());
        setContentView(root);
        if (locked()) {
            lock(root);
            return;
        }
        begin();
    }

    /** Primero el nombre, después las fotos, y al final el nombre otra vez abajo. */
    private void begin() {
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(1600).setInterpolator(new DecelerateInterpolator()).start();
        main.postDelayed(() -> {
            card.animate().alpha(0f).setDuration(900).start();
            next();
        }, 3600);
        new Thread(this::playFanfare, "fanfarria").start();
    }

    // ------------------------------------------------------------ la llave

    boolean locked() {
        return !KEY_HASH.isEmpty();
    }

    /** Lo que se compara: minúsculas, sin espacios y sin punto final. */
    static String normal(String typed) {
        if (typed == null) return "";
        String t = typed.toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", "");
        while (t.endsWith(".")) t = t.substring(0, t.length() - 1);
        return t;
    }

    static String sha256(String s) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format(java.util.Locale.ROOT, "%02x", x & 0xff));
            return b.toString();
        } catch (Exception e) {
            return "";
        }
    }

    static boolean right(String typed, String hash) {
        String n = normal(typed);
        return !n.isEmpty() && !hash.isEmpty() && java.security.MessageDigest.isEqual(
                sha256(n).getBytes(java.nio.charset.StandardCharsets.US_ASCII), hash.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }

    static boolean fingerReady(Context c) {
        return "1".equals(Prefs.get(c, KEY_OPENED, ""));
    }

    private LinearLayout lockView;

    /** La pantalla bajo llave: el nombre, una línea, la contraseña y, si ya se abrió aquí antes, la huella. */
    private void lock(FrameLayout root) {
        root.setOnClickListener(null);
        lockView = new LinearLayout(this);
        lockView.setOrientation(LinearLayout.VERTICAL);
        lockView.setGravity(Gravity.CENTER);
        lockView.setPadding(dp(30), 0, dp(30), 0);
        lockView.setBackgroundColor(Color.BLACK);

        TextView top = text("RECUERDOS BAJO LLAVE", 12, 0xFF27DDEE, 0.3f);
        TextView name = text(NAME.toUpperCase(java.util.Locale.ROOT), 22, Color.WHITE, 0.08f);
        name.setShadowLayer(dp(16), 0, 0, 0xAA27DDEE);
        TextView say = new TextView(this);
        say.setText("Para ver su homenaje necesitas la contraseña secreta de " + NAME + ".");
        say.setTextColor(0xCCFFFFFF);
        say.setTextSize(14);
        say.setGravity(Gravity.CENTER);
        say.setLineSpacing(0, 1.2f);

        android.widget.EditText field = new android.widget.EditText(this);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setHint("Contraseña secreta");
        field.setHintTextColor(0x66FFFFFF);
        field.setTextColor(Color.WHITE);
        field.setSingleLine(true);
        field.setGravity(Gravity.CENTER);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        android.graphics.drawable.GradientDrawable box = new android.graphics.drawable.GradientDrawable();
        box.setColor(0xFF07131C);
        box.setCornerRadius(dp(14));
        box.setStroke(dp(1), 0x5527DDEE);
        field.setBackground(box);
        field.setPadding(dp(16), dp(14), dp(16), dp(14));

        TextView wrong = new TextView(this);
        wrong.setTextColor(0xFFFF8A80);
        wrong.setTextSize(13);
        wrong.setGravity(Gravity.CENTER);

        TextView open = button("Abrir", true);
        Runnable check = () -> {
            if (right(field.getText().toString(), KEY_HASH)) {
                Prefs.set(this, KEY_OPENED, "1");
                hideKeyboard(field);
                unlock();
            } else {
                field.setText("");
                wrong.setText("Esa no es. Inténtalo de nuevo.");
                lockView.animate().translationX(dp(8)).setDuration(60).withEndAction(() ->
                        lockView.animate().translationX(-dp(6)).setDuration(60).withEndAction(() ->
                                lockView.animate().translationX(0).setDuration(80).start()).start()).start();
            }
        };
        open.setOnClickListener(v -> check.run());
        field.setOnEditorActionListener((v, id, e) -> {
            check.run();
            return true;
        });

        lockView.addView(top);
        lockView.addView(name, margin(-2, dp(10)));
        lockView.addView(say, margin(-1, dp(18)));
        lockView.addView(field, margin(-1, dp(26)));
        lockView.addView(wrong, margin(-1, dp(10)));
        lockView.addView(open, margin(-1, dp(8)));
        if (fingerReady(this) && android.os.Build.VERSION.SDK_INT >= 28) {
            TextView finger = button("Abrir con mi huella", false);
            finger.setOnClickListener(v -> askFinger());
            lockView.addView(finger, margin(-1, dp(10)));
        }
        TextView back = text("Volver", 12, 0x88FFFFFF, 0.1f);
        back.setPadding(dp(24), dp(12), dp(24), dp(12));
        back.setOnClickListener(v -> finish());
        lockView.addView(back, margin(-2, dp(14)));

        lockView.setAlpha(0f);
        root.addView(lockView, new FrameLayout.LayoutParams(-1, -1));
        lockView.animate().alpha(1f).setDuration(700).setInterpolator(new DecelerateInterpolator()).start();
        if (fingerReady(this) && android.os.Build.VERSION.SDK_INT >= 28) main.postDelayed(this::askFinger, 500);
    }

    private LinearLayout.LayoutParams margin(int width, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, -2);
        p.topMargin = top;
        return p;
    }

    private TextView button(String label, boolean main) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(15);
        b.setGravity(Gravity.CENTER);
        b.setTextColor(main ? 0xFF021018 : 0xFF27DDEE);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(dp(14));
        if (main) g.setColor(0xFF27DDEE);
        else g.setStroke(dp(1), 0x8827DDEE);
        b.setBackground(g);
        b.setPadding(dp(16), dp(14), dp(16), dp(14));
        b.setTypeface(Fonts.wide(this));
        return b;
    }

    private void hideKeyboard(View v) {
        try {
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(v.getWindowToken(), 0);
        } catch (Throwable ignored) {
        }
    }

    /** La huella del dueño de este celular (o su bloqueo de pantalla si no tiene huella). */
    private void askFinger() {
        if (android.os.Build.VERSION.SDK_INT < 28 || isFinishing() || lockView == null || lockView.getParent() == null) return;
        try {
            android.hardware.biometrics.BiometricPrompt.Builder b = new android.hardware.biometrics.BiometricPrompt.Builder(this)
                    .setTitle("Recuerdos bajo llave")
                    .setSubtitle(NAME);
            b.setNegativeButton("Usar contraseña", getMainExecutor(), (d, w) -> { });
            b.build().authenticate(new android.os.CancellationSignal(), getMainExecutor(),
                    new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult r) {
                            unlock();
                        }
                    });
        } catch (Throwable e) {
            CrashLog.note(this, e);
        }
    }

    private void unlock() {
        if (lockView == null || isFinishing()) return;
        View gone = lockView;
        lockView = null;
        gone.animate().alpha(0f).setDuration(600).withEndAction(() -> {
            if (gone.getParent() instanceof FrameLayout) ((FrameLayout) gone.getParent()).removeView(gone);
            View root = findViewById(android.R.id.content);
            if (root instanceof FrameLayout && ((FrameLayout) root).getChildCount() > 0)
                ((FrameLayout) root).getChildAt(0).setOnClickListener(v -> finish());
            begin();
        }).start();
    }

    private TextView text(String s, float sp, int color, float spacing) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(sp);
        t.setTypeface(Fonts.wide(this));
        t.setLetterSpacing(spacing);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(24), 0, dp(24), 0);
        return t;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private Bitmap load(int n) {
        try (InputStream in = getAssets().open("honor/" + n + ".jpg")) {
            return BitmapFactory.decodeStream(in);
        } catch (Exception e) {
            return null;
        }
    }

    private void next() {
        if (isFinishing() || done) return;
        shown++;
        if (shown >= PHOTOS) {
            ending();
            return;
        }
        Bitmap bmp = load(shown + 1);
        ImageView in = frames[current], out = frames[1 - current];
        current = 1 - current;
        in.setImageBitmap(bmp);
        in.animate().cancel();
        in.setScaleX(1f);
        in.setScaleY(1f);
        in.setTranslationX(0);
        in.setAlpha(0f);
        float dir = shown % 2 == 0 ? 1f : -1f;
        android.animation.ObjectAnimator fadeIn = android.animation.ObjectAnimator.ofFloat(in, View.ALPHA, 0f, 1f);
        fadeIn.setDuration(FADE);
        fadeIn.setInterpolator(new DecelerateInterpolator());
        // Zoom lento y un leve paseo de lado, como en los documentales.
        android.animation.ObjectAnimator drift = android.animation.ObjectAnimator.ofPropertyValuesHolder(in,
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.13f),
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.13f),
                android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_X, 0f, dir * dp(14)));
        drift.setDuration(EACH + FADE);
        drift.setInterpolator(new LinearInterpolator());
        fadeIn.start();
        drift.start();
        out.animate().alpha(0f).setDuration(FADE).start();
        main.postDelayed(this::next, EACH);
    }

    private void ending() {
        for (ImageView v : frames) v.animate().alpha(0.25f).setDuration(1500).start();
        card.animate().alpha(1f).setDuration(1500).start();
        main.postDelayed(() -> {
            if (!isFinishing()) finish();
        }, 9000);
    }

    // ------------------------------------------------------------ la trompeta (toque de silencio)

    private static final int RATE = 32000;

    /**
     * El toque de silencio («Taps»): la trompeta lenta de los funerales y de los memes de
     * «descansa en paz». Melodía tradicional de dominio público, tocada nota a nota aquí mismo.
     * {nota (0 Sol grave, 1 Do, 2 Mi, 3 Sol agudo), segundos}. -1 es respirar.
     */
    private static final double[][] TAPS = {
            {0, 1.1}, {0, 0.38}, {1, 3.7}, {-1, 0.6},
            {0, 1.1}, {1, 0.38}, {2, 3.7}, {-1, 0.6},
            {0, 1.1}, {1, 0.38}, {2, 1.5}, {0, 1.1}, {1, 0.38}, {2, 1.5}, {0, 1.1}, {1, 0.38}, {2, 3.7}, {-1, 0.6},
            {1, 1.1}, {2, 0.38}, {3, 4.2}, {-1, 0.6},
            {2, 1.1}, {1, 0.38}, {0, 3.7}, {-1, 0.6},
            {0, 1.1}, {0, 0.38}, {1, 6.0},
    };
    /** Las notas de una corneta en Si bemol: Fa4, Si bemol 4, Re5 y Fa5. */
    private static final int[] BUGLE = {65, 70, 74, 77};

    static short[] render() {
        double total = 1.0;
        for (double[] n : TAPS) total += n[1];
        int len = (int) (RATE * (total + 3.5));
        float[] mix = new float[len];
        double t = 1.0;
        for (double[] n : TAPS) {
            if (n[0] >= 0) bugle(mix, t, n[1], BUGLE[(int) n[0]]);
            t += n[1];
        }
        // Eco de sala grande, como en una ceremonia al aire libre.
        int[] taps = {(int) (0.083 * RATE), (int) (0.149 * RATE), (int) (0.231 * RATE), (int) (0.367 * RATE)};
        float[] gains = {0.30f, 0.22f, 0.16f, 0.11f};
        float[] wet = new float[len];
        for (int i = 0; i < len; i++) {
            float v = mix[i];
            for (int k = 0; k < taps.length; k++) if (i >= taps[k]) v += (mix[i - taps[k]] + wet[i - taps[k]] * 0.35f) * gains[k];
            wet[i] = v - mix[i];
        }
        for (int i = 0; i < len; i++) mix[i] += wet[i];
        float peak = 0;
        for (float v : mix) peak = Math.max(peak, Math.abs(v));
        float g = peak > 0 ? 0.85f / peak : 1f;
        short[] out = new short[len];
        for (int i = 0; i < len; i++) out[i] = (short) Math.round(Math.max(-1, Math.min(1, mix[i] * g)) * 32000);
        return out;
    }

    /** Una nota de corneta sola: entra soplada, crece un poco y en las largas tiene vibrato y se apaga despacio. */
    private static void bugle(float[] mix, double start, double dur, int midi) {
        double f = 440 * Math.pow(2, (midi - 69) / 12.0);
        double tail = dur > 1 ? 0.45 : 0.06;
        int a = (int) (start * RATE), n = (int) ((dur + tail) * RATE);
        double[] phase = new double[12];
        for (int i = 0; i < n && a + i < mix.length; i++) {
            double s = i / (double) RATE;
            double attack = Math.min(1, s / 0.045);
            double swell = dur > 1 ? 0.8 + 0.2 * Math.sin(Math.PI * Math.min(1, s / dur)) : 1;
            double release = s < dur - 0.04 ? 1 : Math.max(0, 1 - (s - (dur - 0.04)) / (tail + 0.04));
            double env = attack * swell * release;
            double bright = Math.min(1, s / 0.06) * (0.75 + 0.25 * swell);
            double vib = s > 0.6 ? 1 + 0.005 * Math.sin(2 * Math.PI * 5.2 * s) * Math.min(1, (s - 0.6) / 0.8) : 1;
            double scoop = s < 0.05 ? 1 - 0.012 * (1 - s / 0.05) : 1;   // entra un poquito abajo, como un trompetista
            double v = 0;
            for (int h = 1; h <= 11; h++) {
                double amp = Math.pow(0.68, h - 1) * (h == 1 ? 0.75 : 1) * (h > 2 ? bright : 1);
                phase[h] += 2 * Math.PI * f * h * vib * scoop / RATE;
                v += amp * Math.sin(phase[h]);
            }
            mix[a + i] += (float) (v * env * 0.3);
        }
    }

    private void playFanfare() {
        try {
            short[] pcm = render();
            AudioTrack t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.length * 2)
                    .build();
            t.write(pcm, 0, pcm.length);
            // Suena una vez, mientras pasan las fotos (unos 45 segundos).
            if (done) {
                t.release();
                return;
            }
            track = t;
            t.play();
        } catch (Throwable e) {
            CrashLog.note(this, e);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (isFinishing()) stopMusic();
    }

    @Override
    protected void onDestroy() {
        stopMusic();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void stopMusic() {
        done = true;
        AudioTrack t = track;
        track = null;
        if (t != null) {
            try {
                t.stop();
            } catch (Throwable ignored) {
            }
            t.release();
        }
    }
}
