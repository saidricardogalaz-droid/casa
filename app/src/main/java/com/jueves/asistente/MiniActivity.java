package com.jueves.asistente;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Toast;

/**
 * Las mini apps de Jueves: páginas HTML, CSS y JavaScript que vienen dentro de la app
 * (assets/mini) y se abren aquí. No usan internet: solo pueden pedirle a Jueves que vibre,
 * copie, hable o muestre un aviso.
 */
public class MiniActivity extends Activity {
    /** Mini apps ocultas por ahora. Pon true para que vuelvan (y quita visibility="gone" en activity_main.xml). */
    static final boolean ON = false;


    static final String EXTRA_APP = "app";

    /** Las mini apps que hay: archivo, nombre y qué hace. */
    static final String[][] APPS = {
            {"cuenta", "Dividir la cuenta", "Con propina, entre todos"},
            {"decide", "Decide por mí", "Ruleta, moneda y dado"},
            {"enfoque", "Modo enfoque", "Bloques de trabajo con descanso"},
            {"clave", "Claves seguras", "Se crean en tu teléfono"},
    };

    private WebView web;
    private Speaker speaker;
    private final Handler main = new Handler(Looper.getMainLooper());

    static void open(Context c, String app) {
        c.startActivity(new Intent(c, MiniActivity.class).putExtra(EXTRA_APP, app)
                .addFlags(c instanceof Activity ? 0 : Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    static String nameOf(String app) {
        for (String[] a : APPS) if (a[0].equals(app)) return a[1];
        return null;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setStatusBarColor(0xFF03080D);
        getWindow().setNavigationBarColor(0xFF03080D);
        String app = getIntent().getStringExtra(EXTRA_APP);
        if (nameOf(app) == null) app = APPS[0][0];

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF03080D);
        web = new WebView(this);
        web.setBackgroundColor(Color.TRANSPARENT);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setDomStorageEnabled(true);
        s.setBlockNetworkLoads(true);
        s.setSupportZoom(false);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                // Solo sus propias páginas; nada de salir a internet.
                return !r.getUrl().toString().startsWith("file:///android_asset/mini/");
            }
        });
        web.addJavascriptInterface(new Bridge(), "Jueves");
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));

        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_close);
        back.setColorFilter(getColor(R.color.text));
        int p = dp(10);
        back.setPadding(p, p, p, p);
        back.setBackgroundResource(R.drawable.btn_round);
        back.setContentDescription("Cerrar");
        back.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.TOP | Gravity.END);
        bl.setMargins(0, dp(14), dp(14), 0);
        root.addView(back, bl);
        setContentView(root);

        web.loadUrl("file:///android_asset/mini/" + app + ".html");
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(220).start();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onBackPressed() {
        super.onBackPressed();
        overridePendingTransition(R.anim.jv_close_enter, R.anim.jv_close_exit);
        Sounds.play(this, Sounds.CLOSE);
    }

    @Override
    protected void onDestroy() {
        if (speaker != null) speaker.shutdown();
        if (web != null) {
            web.removeJavascriptInterface("Jueves");
            web.destroy();
        }
        super.onDestroy();
    }

    /** Lo único que una mini app le puede pedir a Jueves. */
    final class Bridge {
        @JavascriptInterface
        public void vibrate(int ms) {
            Vibrator v = getSystemService(Vibrator.class);
            if (v == null || !v.hasVibrator()) return;
            long t = Math.max(5, Math.min(800, ms));
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(t, VibrationEffect.DEFAULT_AMPLITUDE));
        }

        @JavascriptInterface
        public void copy(String text) {
            if (text == null) return;
            String t = text.length() > 2000 ? text.substring(0, 2000) : text;
            main.post(() -> {
                ClipboardManager cm = getSystemService(ClipboardManager.class);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Jueves", t));
            });
        }

        @JavascriptInterface
        public void say(String text) {
            if (text == null || text.trim().isEmpty() || Mute.on(MiniActivity.this)) return;
            String t = text.length() > 300 ? text.substring(0, 300) : text;
            main.post(() -> {
                if (isFinishing()) return;
                if (speaker == null) speaker = new Speaker(MiniActivity.this);
                speaker.say(t, () -> {
                });
            });
        }

        @JavascriptInterface
        public void note(String text) {
            if (text == null) return;
            String t = text.length() > 120 ? text.substring(0, 120) : text;
            main.post(() -> Aviso.make(MiniActivity.this, t, Toast.LENGTH_SHORT).show());
        }
    }
}
