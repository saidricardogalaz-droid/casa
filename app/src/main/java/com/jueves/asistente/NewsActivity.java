package com.jueves.asistente;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * La Gaceta de Jueves: las noticias del día con aspecto de diario impreso.
 *
 * Trae los titulares de Google Noticias (Chile, en español), los limpia (nunca muestra HTML)
 * y los ordena como una portada: una nota principal, sus titulares relacionados y el resto.
 * Tocar un titular lo abre completo en el navegador. «Leer titulares» los dice en voz alta.
 */
public class NewsActivity extends Activity {

    static final String EXTRA_SECTION = "section";

    static final String[][] SECTIONS = {
            {"Portada", ""}, {"Chile", "NATION"}, {"Mundo", "WORLD"}, {"Deportes", "SPORTS"},
            {"Economía", "BUSINESS"}, {"Tecnología", "TECHNOLOGY"}, {"Ciencia", "SCIENCE"},
            {"Salud", "HEALTH"}, {"Espectáculos", "ENTERTAINMENT"},
    };
    private static final String TAIL = "hl=es-419&gl=CL&ceid=CL:es-419";

    // Colores del papel
    static final int PAPER = 0xFFF3EEE4, PAPER2 = 0xFFEAE3D5, INK = 0xFF1B1712, INK2 = 0xFF5A5247,
            RED = 0xFF9A1E1E, RULE = 0xFF2B251E;

    /** Una nota del diario, ya limpia. */
    static final class Item {
        String title = "", link = "", source = "";
        long time;
        final List<String[]> related = new ArrayList<>();   // {titular, medio}
    }

    private static final Map<String, List<Item>> cache = new HashMap<>();
    private static final Map<String, Long> cacheAt = new HashMap<>();

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private Speaker speaker;
    private boolean reading;

    private int section;
    private LinearLayout body, pills;
    private TextView sectionLabel, btnRead;
    private ScrollView scroll;
    private List<Item> shown = new ArrayList<>();
    private int load;   // cada carga nueva invalida la anterior

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(PAPER);
            getWindow().setNavigationBarColor(PAPER);
        }
        if (Build.VERSION.SDK_INT >= 26) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        speaker = new Speaker(this);
        section = sectionIndex(getIntent().getStringExtra(EXTRA_SECTION));
        build();
        selectSection(section, false);
    }

    @Override
    protected void onDestroy() {
        load++;
        if (speaker != null) speaker.shutdown();
        io.shutdownNow();
        super.onDestroy();
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopReading();
    }

    static int sectionIndex(String s) {
        if (s == null) return 0;
        String t = TextTools.norm(s);
        for (int i = 0; i < SECTIONS.length; i++) {
            if (TextTools.norm(SECTIONS[i][0]).startsWith(t) || t.startsWith(TextTools.norm(SECTIONS[i][0]))
                    || SECTIONS[i][1].equalsIgnoreCase(s)) return i;
        }
        if (t.startsWith("deport") || t.startsWith("futbol")) return 3;
        if (t.startsWith("econom") || t.startsWith("negocio")) return 4;
        if (t.startsWith("tecno")) return 5;
        if (t.startsWith("farandula") || t.startsWith("entret")) return 8;
        if (t.startsWith("internacional")) return 2;
        if (t.startsWith("nacional")) return 1;
        return 0;
    }

    // ------------------------------------------------------------------ la página

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private TextView text(String s, float sp, int color, Typeface tf) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(tf);
        return t;
    }

    private static final Typeface SERIF = Typeface.create("serif", Typeface.NORMAL);
    private static final Typeface SERIF_B = Typeface.create("serif", Typeface.BOLD);
    private static final Typeface SERIF_I = Typeface.create("serif", Typeface.ITALIC);
    private static final Typeface SANS_B = Typeface.create("sans-serif", Typeface.BOLD);
    private static final Typeface SANS = Typeface.create("sans-serif", Typeface.NORMAL);

    private View rule(int heightDp, int topDp, int bottomDp) {
        View v = new View(this);
        v.setBackgroundColor(RULE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Math.max(1, heightDp == 0 ? 1 : dp(heightDp)));
        lp.topMargin = dp(topDp);
        lp.bottomMargin = dp(bottomDp);
        v.setLayoutParams(lp);
        return v;
    }

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(PAPER);

        scroll = new ScrollView(this);
        scroll.setId(R.id.scroll);
        scroll.setFillViewport(true);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(14), dp(20), dp(40));
        page.setBackgroundColor(PAPER);
        scroll.addView(page);
        root.addView(scroll);

        // Barra de arriba: edición y cerrar
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView edition = text("EDICIÓN DIGITAL  ·  CHILE", 10.5f, RED, SANS_B);
        edition.setLetterSpacing(0.18f);
        top.addView(edition, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView close = text("✕", 20, INK, SANS);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("Cerrar el diario");
        close.setOnClickListener(v -> finish());
        top.addView(close, new LinearLayout.LayoutParams(dp(44), dp(44)));
        page.addView(top);

        // Cabecera
        TextView name = text("La Gaceta de Jueves", 33, INK, SERIF_B);
        name.setGravity(Gravity.CENTER);
        name.setLetterSpacing(-0.01f);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        page.addView(name);
        TextView motto = text("Lo que pasa hoy, contado sin apuro", 12.5f, INK2, SERIF_I);
        motto.setGravity(Gravity.CENTER);
        page.addView(motto);
        page.addView(rule(0, 10, 3));
        page.addView(rule(2, 0, 6));

        LinearLayout dateRow = new LinearLayout(this);
        String date = new SimpleDateFormat("EEEE, d 'de' MMMM 'de' yyyy", new Locale("es", "CL")).format(new Date());
        TextView dateT = text(Memory.cap(date), 12.5f, INK, SERIF);
        dateRow.addView(dateT, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        sectionLabel = text("", 12.5f, RED, SERIF_I);
        dateRow.addView(sectionLabel);
        page.addView(dateRow);
        page.addView(rule(0, 6, 12));

        // Secciones
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        pills = new LinearLayout(this);
        for (int i = 0; i < SECTIONS.length; i++) {
            final int idx = i;
            TextView p = text(SECTIONS[i][0], 13.5f, INK, SANS_B);
            p.setPadding(dp(14), dp(7), dp(14), dp(7));
            p.setOnClickListener(v -> selectSection(idx, false));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            pills.addView(p, lp);
        }
        hs.addView(pills);
        page.addView(hs);

        // Acciones
        LinearLayout actions = new LinearLayout(this);
        actions.setPadding(0, dp(12), 0, dp(4));
        btnRead = action("Leer titulares");
        btnRead.setOnClickListener(v -> toggleRead());
        actions.addView(btnRead);
        TextView refresh = action("Actualizar");
        refresh.setOnClickListener(v -> selectSection(section, true));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.leftMargin = dp(10);
        actions.addView(refresh, rl);
        page.addView(actions);

        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        page.addView(body);

        page.addView(rule(0, 24, 8));
        TextView foot = text("Titulares de Google Noticias. Toca uno para leer la nota completa en su medio.",
                11.5f, INK2, SERIF_I);
        foot.setGravity(Gravity.CENTER);
        page.addView(foot);

        setContentView(root);
    }

    private TextView action(String s) {
        TextView t = text(s, 13, INK, SANS_B);
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(4));
        g.setStroke(dp(1), RULE);
        t.setBackground(g);
        return t;
    }

    private void paintPills() {
        for (int i = 0; i < pills.getChildCount(); i++) {
            TextView p = (TextView) pills.getChildAt(i);
            boolean on = i == section;
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(40));
            g.setColor(on ? INK : Color.TRANSPARENT);
            g.setStroke(dp(1), on ? INK : 0x55332B22);
            p.setBackground(g);
            p.setTextColor(on ? PAPER : INK);
        }
        sectionLabel.setText(SECTIONS[section][0]);
    }

    private void selectSection(int idx, boolean fresh) {
        stopReading();
        section = idx;
        paintPills();
        final int my = ++load;
        String key = SECTIONS[idx][1];
        Long at = cacheAt.get(key);
        if (!fresh && at != null && System.currentTimeMillis() - at < 10 * 60_000L && cache.get(key) != null) {
            show(cache.get(key));
            return;
        }
        body.removeAllViews();
        TextView wait = text("Imprimiendo la edición…", 16, INK2, SERIF_I);
        wait.setGravity(Gravity.CENTER);
        wait.setPadding(0, dp(40), 0, dp(40));
        body.addView(wait);
        final String url = urlFor(key);
        try {
            io.execute(() -> {
                List<Item> items;
                try {
                    items = parse(Knowledge.httpGet(url));
                } catch (Exception e) {
                    items = null;
                }
                final List<Item> got = items;
                main.post(() -> {
                    if (my != load || isFinishing()) return;
                    if (got == null || got.isEmpty()) {
                        showError(got == null);
                        return;
                    }
                    cache.put(key, got);
                    cacheAt.put(key, System.currentTimeMillis());
                    show(got);
                });
            });
        } catch (Exception ignored) {
            // la pantalla se está cerrando
        }
    }

    static String urlFor(String topic) {
        if (topic == null || topic.isEmpty()) return "https://news.google.com/rss?" + TAIL;
        return "https://news.google.com/rss/headlines/section/topic/" + topic + "?" + TAIL;
    }

    private void showError(boolean net) {
        body.removeAllViews();
        TextView t = text(net ? "No pude traer las noticias. Revisa tu internet y toca Actualizar."
                : "Esta sección no trajo titulares por ahora. Prueba otra o toca Actualizar.", 16, INK, SERIF);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(36), 0, dp(36));
        body.addView(t);
    }

    private void show(List<Item> items) {
        shown = items;
        body.removeAllViews();
        long now = System.currentTimeMillis();
        int n = items.size();

        // Nota principal
        Item lead = items.get(0);
        body.addView(kicker(lead.source, 14));
        TextView h = text(lead.title, 27, INK, SERIF_B);
        h.setLineSpacing(0, 1.05f);
        h.setPadding(0, dp(4), 0, dp(6));
        body.addView(h);
        body.addView(meta(lead, now));
        h.setOnClickListener(v -> open(lead.link));
        int rel = 0;
        for (String[] r : lead.related) {
            if (rel >= 3) break;
            if (TextTools.norm(r[0]).equals(TextTools.norm(lead.title))) continue;
            TextView t = text("▪  " + r[0] + (r[1].isEmpty() ? "" : "  ·  " + r[1]), 14, INK2, SERIF);
            t.setPadding(0, dp(6), 0, 0);
            body.addView(t);
            rel++;
        }

        // Notas con más espacio
        int big = Math.min(n, 7);
        for (int i = 1; i < big; i++) {
            final Item it = items.get(i);
            body.addView(rule(0, 16, 12));
            body.addView(kicker(it.source, 0));
            TextView t = text(it.title, 19, INK, SERIF_B);
            t.setLineSpacing(0, 1.05f);
            t.setPadding(0, dp(3), 0, dp(5));
            t.setOnClickListener(v -> open(it.link));
            body.addView(t);
            body.addView(meta(it, now));
        }

        // Más titulares
        if (n > big) {
            body.addView(rule(2, 22, 10));
            TextView more = text("MÁS TITULARES", 12, RED, SANS_B);
            more.setLetterSpacing(0.2f);
            more.setPadding(0, 0, 0, dp(4));
            body.addView(more);
            for (int i = big; i < Math.min(n, 25); i++) {
                final Item it = items.get(i);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(0, dp(10), 0, dp(10));
                TextView t = text(it.title, 15.5f, INK, SERIF);
                row.addView(t);
                TextView m = text(metaText(it, now), 11.5f, INK2, SANS);
                m.setPadding(0, dp(3), 0, 0);
                row.addView(m);
                row.setOnClickListener(v -> open(it.link));
                body.addView(row);
                if (i < Math.min(n, 25) - 1) {
                    View line = rule(0, 0, 0);
                    line.setAlpha(0.25f);
                    body.addView(line);
                }
            }
        }
        scroll.scrollTo(0, 0);
    }

    private TextView kicker(String source, int top) {
        TextView k = text(source.isEmpty() ? "NOTICIAS" : source.toUpperCase(new Locale("es")), 11, RED, SANS_B);
        k.setLetterSpacing(0.12f);
        k.setPadding(0, dp(top), 0, 0);
        return k;
    }

    /** Bajo un titular con su medio arriba: solo cuándo salió. */
    private TextView meta(Item it, long now) {
        String ago = ago(it.time, now);
        return text(ago.isEmpty() ? "Hoy" : Memory.cap(ago), 12, INK2, SERIF_I);
    }

    static String metaText(Item it, long now) {
        String ago = ago(it.time, now);
        if (it.source.isEmpty()) return ago;
        if (ago.isEmpty()) return it.source;
        return it.source + "  ·  " + ago;
    }

    static String ago(long t, long now) {
        if (t <= 0) return "";
        long m = (now - t) / 60_000L;
        if (m < 1) return "recién";
        if (m < 60) return "hace " + m + " min";
        long h = m / 60;
        if (h < 24) return "hace " + h + (h == 1 ? " hora" : " horas");
        long d = h / 24;
        if (d == 1) return "ayer";
        return "hace " + d + " días";
    }

    private void open(String link) {
        if (link == null || !link.startsWith("https://")) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link)));
        } catch (Exception e) {
            Aviso.make(this, "No encontré un navegador para abrir la nota", 0).show();
        }
    }

    // ------------------------------------------------------------------ leer en voz alta

    private void toggleRead() {
        if (reading) {
            stopReading();
            return;
        }
        if (shown.isEmpty()) return;
        List<String> titles = new ArrayList<>();
        for (int i = 0; i < Math.min(5, shown.size()); i++) titles.add(shown.get(i).title);
        reading = true;
        btnRead.setText("Detener");
        speaker.say(Knowledge.speakHeadlines("Titulares de " + SECTIONS[section][0], titles), () -> {
            reading = false;
            if (btnRead != null) btnRead.setText("Leer titulares");
        });
    }

    private void stopReading() {
        if (speaker != null) speaker.stop();
        reading = false;
        if (btnRead != null) btnRead.setText("Leer titulares");
    }

    // ------------------------------------------------------------------ limpiar el RSS

    private static final Pattern ITEM = Pattern.compile("<item>(.*?)</item>", Pattern.DOTALL);
    private static final Pattern LI = Pattern.compile("<li>(.*?)</li>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern A = Pattern.compile("<a\\b[^>]*>(.*?)</a>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern FONT = Pattern.compile("<font\\b[^>]*>(.*?)</font>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private static String tag(String xml, String name) {
        Matcher m = Pattern.compile("<" + name + "\\b[^>]*>(.*?)</" + name + ">", Pattern.DOTALL).matcher(xml);
        return m.find() ? m.group(1) : "";
    }

    private static String cdata(String s) {
        return s.replace("<![CDATA[", "").replace("]]>", "");
    }

    /** Quita etiquetas y entidades: lo que queda es solo texto. */
    static String plain(String html) {
        if (html == null) return "";
        String s = Knowledge.unescape(cdata(html));
        // Las entidades pueden venir dos veces (&amp;quot;).
        if (s.contains("&")) s = Knowledge.unescape(s);
        s = s.replaceAll("(?is)<(script|style)\\b.*?</\\1>", " ")
                .replaceAll("(?s)<[^>]*>", " ")
                .replace('\u00A0', ' ')
                .replaceAll("\\s+", " ")
                .trim();
        return s;
    }

    /** Lee el RSS de Google Noticias y lo deja listo para mostrar. Nunca deja HTML. */
    static List<Item> parse(String xml) {
        List<Item> out = new ArrayList<>();
        if (xml == null) return out;
        SimpleDateFormat rfc = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
        Matcher m = ITEM.matcher(xml);
        List<String> seen = new ArrayList<>();
        while (m.find()) {
            String raw = m.group(1);
            Item it = new Item();
            it.source = plain(tag(raw, "source"));
            String title = plain(tag(raw, "title"));
            if (!it.source.isEmpty() && title.endsWith(" - " + it.source)) {
                title = title.substring(0, title.length() - it.source.length() - 3).trim();
            } else {
                int dash = title.lastIndexOf(" - ");
                if (dash > 15 && title.length() - dash < 45) {
                    if (it.source.isEmpty()) it.source = title.substring(dash + 3).trim();
                    title = title.substring(0, dash).trim();
                }
            }
            if (title.isEmpty()) continue;
            String key = TextTools.norm(title);
            if (seen.contains(key)) continue;
            seen.add(key);
            it.title = title;
            String link = plain(tag(raw, "link"));
            it.link = link.startsWith("https://") ? link : "";
            try {
                Date d = rfc.parse(plain(tag(raw, "pubDate")));
                if (d != null) it.time = d.getTime();
            } catch (Exception ignored) {
            }
            // La descripción trae una lista de notas relacionadas en HTML escapado.
            String desc = Knowledge.unescape(cdata(tag(raw, "description")));
            Matcher li = LI.matcher(desc);
            while (li.find() && it.related.size() < 5) {
                String part = li.group(1);
                Matcher a = A.matcher(part);
                String t = a.find() ? plain(a.group(1)) : plain(part);
                Matcher f = FONT.matcher(part);
                String src = f.find() ? plain(f.group(1)) : "";
                if (!t.isEmpty() && !src.isEmpty() && t.endsWith(src)) t = t.substring(0, t.length() - src.length()).trim();
                if (!t.isEmpty()) it.related.add(new String[]{t, src});
            }
            out.add(it);
        }
        return out;
    }
}
