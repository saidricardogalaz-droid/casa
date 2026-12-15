package com.jueves.asistente;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Dos herramientas en una pantalla:
 * - Leer en voz alta: pegas un texto o un enlace (o eliges texto en otra app y tocas «Leer con Jueves»)
 *   y lo lee marcando la frase en la que va. Se puede pausar y cambiar la velocidad.
 * - Traductor: escribes o hablas en español y lo dice en otro idioma; con «Ellos hablan» la otra
 *   persona contesta en su idioma y Jueves te lo dice en español. Sirve para conversar.
 */
public class ReaderActivity extends Activity {

    static final String EXTRA_MODE = "mode";
    static final String EXTRA_TEXT = "text";
    static final String EXTRA_LANG = "lang";
    static final String MODE_READ = "read";
    static final String MODE_TRANSLATE = "translate";

    private static final int REQ_ME = 41, REQ_THEM = 42;
    private static final Locale ES = new Locale("es", "CL");

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private boolean translate;
    private TextToSpeech tts;
    private boolean ttsReady;

    private TextView title, state, how, kind, out, footer;
    private EditText input;
    private LinearLayout chips, card;
    private ScrollView scroll;
    private ProgressBar progress;
    private Button btnA, btnB, micMe, micThem;

    // lectura
    private String reading = "";
    private List<int[]> parts = new ArrayList<>();
    private int at = 0;
    private boolean playing;
    private float rate = 1f;

    // traductor
    private int lang = 0;
    private boolean reverse;          // false: español → idioma; true: idioma → español
    private String lastOut = "", lastOutTag = "";
    private TextView dirChip;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_reader);
        title = findViewById(R.id.readTitle);
        state = findViewById(R.id.readState);
        how = findViewById(R.id.readHow);
        kind = findViewById(R.id.readKind);
        out = findViewById(R.id.readOut);
        footer = findViewById(R.id.readFooter);
        input = findViewById(R.id.readInput);
        chips = findViewById(R.id.readChips);
        card = findViewById(R.id.readCard);
        scroll = findViewById(R.id.readScroll);
        progress = findViewById(R.id.readProgress);
        btnA = findViewById(R.id.readA);
        btnB = findViewById(R.id.readB);
        micMe = findViewById(R.id.micMe);
        micThem = findViewById(R.id.micThem);
        findViewById(R.id.btnBack).setOnClickListener(v -> onBackPressed());

        Intent in = getIntent();
        String cls = in.getComponent() == null ? "" : in.getComponent().getClassName();
        translate = MODE_TRANSLATE.equals(in.getStringExtra(EXTRA_MODE)) || cls.endsWith("TranslateText");
        String incoming = in.getStringExtra(EXTRA_TEXT);
        if (incoming == null && in.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT) != null) {
            incoming = in.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT).toString();
        }
        if (incoming == null && Intent.ACTION_SEND.equals(in.getAction())) {
            incoming = in.getStringExtra(Intent.EXTRA_TEXT);
        }
        lang = ReadText.langIndex(in.getStringExtra(EXTRA_LANG));

        tts = new TextToSpeech(this, status -> main.post(() -> {
            ttsReady = status == TextToSpeech.SUCCESS;
            if (ttsReady) {
                tts.setOnUtteranceProgressListener(listener);
                spanishVoice();
            } else {
                state.setText("Sin voz en el teléfono");
            }
        }));

        if (translate) setupTranslate(incoming);
        else setupRead(incoming);
        if (Mute.on(this)) state.setText("Jueves está silenciado");
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        neuralGen++;
        NeuralVoice.stop();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }

    private boolean pasted;

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // Android deja leer lo copiado solo cuando la pantalla ya está al frente.
        if (hasFocus && !pasted && !translate && getIntent().getBooleanExtra("paste", false)) {
            pasted = true;
            paste();
            if (input.getText().length() > 0) main.postDelayed(this::readOrPause, 500);
        }
    }

    @Override
    public void onBackPressed() {
        super.onBackPressed();
        overridePendingTransition(R.anim.jv_close_enter, R.anim.jv_close_exit);
        Sounds.play(this, Sounds.CLOSE);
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

    private void selectOnly(TextView pick, int from) {
        for (int i = from; i < chips.getChildCount(); i++) chips.getChildAt(i).setSelected(chips.getChildAt(i) == pick);
    }

    private void busy(boolean on) {
        progress.setIndeterminate(on);
        progress.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
    }

    private boolean muted() {
        if (!Mute.on(this)) return false;
        Aviso.make(this, "Jueves está silenciado. Actívalo en Inicio para que hable.", Toast.LENGTH_SHORT).show();
        return true;
    }

    private void spanishVoice() {
        if (!ttsReady) return;
        tts.setLanguage(ES);
        Voices.apply(this, tts);
        tts.setSpeechRate(rate);
    }

    // ============================================================== leer en voz alta

    private void setupRead(String incoming) {
        title.setText("Leer en voz alta");
        how.setText("Pega un texto o un enlace y toca Leer. En otras apps, elige un texto y toca «Leer con Jueves».");
        footer.setText(NeuralVoice.chosen(this).isEmpty()
                ? "Lee con la voz de tu teléfono, sin internet. Solo si pegas un enlace se baja esa página."
                : "Lee con tu voz mejor, sin internet. Solo si pegas un enlace se baja esa página.");
        input.setHint("Pega aquí un texto o un enlace");
        kind.setText("Leyendo");
        state.setText("Listo para leer");
        chip("Lento", false, v -> speed(0.8f, (TextView) v));
        chip("Normal", true, v -> speed(1f, (TextView) v));
        chip("Rápido", false, v -> speed(1.3f, (TextView) v));
        chip("Más rápido", false, v -> speed(1.6f, (TextView) v));
        btnA.setText("Leer");
        btnA.setOnClickListener(v -> {
            MainActivity.press(v);
            readOrPause();
        });
        btnB.setText("Pegar");
        btnB.setOnClickListener(v -> {
            MainActivity.press(v);
            paste();
        });
        out.setOnClickListener(v -> {
            // tocar el texto mientras lee lo pausa, como en un libro
            if (playing) pause();
        });
        if (incoming != null && !incoming.trim().isEmpty()) {
            input.setText(incoming.trim());
            main.postDelayed(this::readOrPause, 700);
        }
    }

    private void speed(float r, TextView c) {
        rate = r;
        selectOnly(c, 0);
        if (ttsReady) tts.setSpeechRate(rate);
        if (playing) {
            if (ttsReady) tts.stop();
            neuralGen++;
            NeuralVoice.stop();
            speakFrom(at);
        }
    }

    private void paste() {
        ClipboardManager cb = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        ClipData clip = cb == null ? null : cb.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0 || clip.getItemAt(0).coerceToText(this) == null) {
            Aviso.make(this, "No hay nada copiado", Toast.LENGTH_SHORT).show();
            return;
        }
        input.setText(clip.getItemAt(0).coerceToText(this).toString().trim());
        input.setSelection(input.getText().length());
    }

    private void readOrPause() {
        if (playing) {
            pause();
            return;
        }
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            Aviso.make(this, "Primero pega o escribe algo", Toast.LENGTH_SHORT).show();
            return;
        }
        if (muted()) return;
        if (!text.equals(reading) && !text.equals(lastUrl)) {
            if (ReadText.isUrl(text)) {
                fetchPage(text);
                return;
            }
            load(text, "Leyendo");
        }
        speakFrom(at >= parts.size() ? 0 : at);
    }

    private String lastUrl = "";

    private void fetchPage(String url) {
        busy(true);
        state.setText("Bajando la página...");
        btnA.setEnabled(false);
        io.execute(() -> {
            String[] page = null;
            try {
                page = ReadText.pageText(Knowledge.httpGet(url.trim()));
            } catch (Exception ignored) {
            }
            final String[] p = page;
            main.post(() -> {
                busy(false);
                btnA.setEnabled(true);
                if (p == null || p[1].length() < 40) {
                    state.setText("No pude bajar esa página");
                    Aviso.make(this, "Esa página no me dejó leerla. Copia el texto y pégalo.", Toast.LENGTH_LONG).show();
                    return;
                }
                lastUrl = url.trim();
                load(p[1], p[0].isEmpty() ? "Página" : p[0]);
                speakFrom(0);
            });
        });
    }

    private void load(String text, String label) {
        reading = text;
        parts = ReadText.sentences(text);
        at = 0;
        kind.setText(label);
        card.setVisibility(View.VISIBLE);
        out.setText(text);
        input.setVisibility(View.GONE);
        btnB.setText("Otro texto");
        btnB.setOnClickListener(v -> {
            MainActivity.press(v);
            if (ttsReady) tts.stop();
            neuralGen++;
            NeuralVoice.stop();
            playing = false;
            reading = "";
            lastUrl = "";
            card.setVisibility(View.GONE);
            input.setVisibility(View.VISIBLE);
            input.setText("");
            btnA.setText("Leer");
            btnB.setText("Pegar");
            btnB.setOnClickListener(w -> {
                MainActivity.press(w);
                paste();
            });
            progress.setVisibility(View.INVISIBLE);
            state.setText("Listo para leer");
        });
    }

    private void speakFrom(int i) {
        if (!useSystem && !parts.isEmpty() && speakNeural(i)) return;
        if (!ttsReady || parts.isEmpty()) {
            state.setText("La voz todavía no está lista");
            return;
        }
        spanishVoice();
        playing = true;
        btnA.setText("Pausa");
        progress.setIndeterminate(false);
        progress.setVisibility(View.VISIBLE);
        for (int k = i; k < parts.size(); k++) {
            int[] p = parts.get(k);
            tts.speak(reading.substring(p[0], p[1]), k == i ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, null, "s" + k);
        }
        mark(i, -1, -1);
    }

    /** Con una voz mejor bajada, lee con ella (sin internet) y va marcando cada frase. */
    private boolean speakNeural(int i) {
        if (NeuralVoice.chosen(this).isEmpty() || Mute.on(this)) return false;
        List<String> todo = new ArrayList<>();
        for (int k = i; k < parts.size(); k++) {
            int[] p = parts.get(k);
            todo.add(reading.substring(p[0], p[1]));
        }
        if (ttsReady) tts.stop();
        final int from = i;
        final int gen = ++neuralGen;
        boolean ok = NeuralVoice.speakParts(this, todo, rate, new NeuralVoice.Listener() {
            @Override
            public void onBeat() {
            }

            @Override
            public void onPart(int k) {
                if (gen == neuralGen && playing) mark(from + k, -1, -1);
            }

            @Override
            public void onDone() {
                if (gen != neuralGen || !playing) return;
                playing = false;
                at = 0;
                btnA.setText("Leer de nuevo");
                progress.setProgress(1000);
                state.setText("Terminé");
                out.setText(reading);
            }

            @Override
            public void onError() {
                if (gen != neuralGen || !playing) return;
                neuralGen++;
                playing = false;
                // la voz mejor no pudo: sigue con la del teléfono
                if (ttsReady) {
                    useSystem = true;
                    speakFrom(at);
                    useSystem = false;
                }
            }
        });
        if (!ok) return false;
        playing = true;
        btnA.setText("Pausa");
        progress.setIndeterminate(false);
        progress.setVisibility(View.VISIBLE);
        mark(i, -1, -1);
        return true;
    }

    private int neuralGen;
    private boolean useSystem;

    private void pause() {
        playing = false;
        neuralGen++;
        NeuralVoice.stop();
        if (ttsReady) tts.stop();
        btnA.setText("Seguir");
        state.setText("En pausa · frase " + (at + 1) + " de " + parts.size());
    }

    /** Marca la frase que va leyendo y, dentro de ella, la palabra. */
    private void mark(int i, int ws, int we) {
        if (i < 0 || i >= parts.size()) return;
        at = i;
        int[] p = parts.get(i);
        SpannableString s = new SpannableString(reading);
        s.setSpan(new ForegroundColorSpan(getColor(R.color.muted)), 0, reading.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new ForegroundColorSpan(getColor(R.color.text)), p[0], p[1], Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (ws >= 0 && p[0] + we <= p[1]) {
            s.setSpan(new BackgroundColorSpan(0x3327DDEE), p[0] + ws, p[0] + we, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new ForegroundColorSpan(getColor(R.color.accent)), p[0] + ws, p[0] + we, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        out.setText(s);
        progress.setProgress((int) (1000L * p[0] / Math.max(1, reading.length())));
        state.setText("Leyendo · frase " + (i + 1) + " de " + parts.size());
        // que la frase quede a la vista
        if (ws < 0 && out.getLayout() != null) {
            int y = out.getLayout().getLineTop(out.getLayout().getLineForOffset(p[0]));
            scroll.smoothScrollTo(0, Math.max(0, card.getTop() + out.getTop() + y - scroll.getHeight() / 3));
        }
    }

    private final UtteranceProgressListener listener = new UtteranceProgressListener() {
        @Override
        public void onStart(String id) {
            if (id.startsWith("s")) {
                final int i = Integer.parseInt(id.substring(1));
                main.post(() -> {
                    if (playing) mark(i, -1, -1);
                });
            }
        }

        @Override
        public void onRangeStart(String id, int start, int end, int frame) {
            if (!id.startsWith("s")) return;
            final int i = Integer.parseInt(id.substring(1));
            main.post(() -> {
                if (playing) mark(i, start, end);
            });
        }

        @Override
        public void onDone(String id) {
            if (id.startsWith("s") && Integer.parseInt(id.substring(1)) == parts.size() - 1) {
                main.post(() -> {
                    playing = false;
                    at = 0;
                    btnA.setText("Leer de nuevo");
                    progress.setProgress(1000);
                    state.setText("Terminé");
                    out.setText(reading);
                });
            }
            if (id.equals("tr")) main.post(ReaderActivity.this::spanishVoice);
        }

        @Override
        public void onError(String id) {
        }
    };

    // ==================================================================== traductor

    private void setupTranslate(String incoming) {
        title.setText("Traductor");
        how.setText("Escribe o toca Yo hablo y lo digo en el otro idioma. Cuando te respondan, toca Ellos hablan.");
        footer.setText(Prefs.get(this, Prefs.KEY_GEMINI, "").isEmpty()
                ? "Traduce MyMemory, gratis y sin clave. Sale solo el texto que traduces. Tiene un límite por día."
                : "Traduce Gemini con tu clave, y MyMemory si falla. Sale solo el texto que traduces.");
        input.setHint("Escribe en español");
        kind.setText("Traducción");
        state.setText("Español → " + ReadText.LANGS[lang][0]);
        dirChip = chip("⇄  Al revés", false, v -> {
            reverse = !reverse;
            v.setSelected(reverse);
            showDirection();
        });
        for (int i = 0; i < ReadText.LANGS.length; i++) {
            final int k = i;
            chip(ReadText.LANGS[i][0], i == lang, v -> {
                lang = k;
                selectOnly((TextView) v, 1);
                showDirection();
            });
        }
        btnA.setText("Traducir");
        btnA.setOnClickListener(v -> {
            MainActivity.press(v);
            String t = input.getText().toString().trim();
            if (t.isEmpty()) {
                Aviso.make(this, "Escribe algo para traducir", Toast.LENGTH_SHORT).show();
                return;
            }
            run(t, reverse, false);
        });
        btnB.setText("Escuchar");
        btnB.setOnClickListener(v -> {
            MainActivity.press(v);
            if (lastOut.isEmpty()) {
                Aviso.make(this, "Primero traduce algo", Toast.LENGTH_SHORT).show();
                return;
            }
            say(lastOut, lastOutTag);
        });
        findViewById(R.id.readMics).setVisibility(View.VISIBLE);
        micMe.setOnClickListener(v -> {
            MainActivity.press(v);
            listen(REQ_ME, "es-CL", "Habla en español");
        });
        micThem.setOnClickListener(v -> {
            MainActivity.press(v);
            listen(REQ_THEM, ReadText.LANGS[lang][2], "Que hable la otra persona");
        });
        showDirection();
        if (incoming != null && !incoming.trim().isEmpty()) {
            input.setText(incoming.trim());
            main.postDelayed(() -> run(incoming.trim(), false, false), 400);
        }
    }

    private void showDirection() {
        String l = ReadText.LANGS[lang][0];
        state.setText(reverse ? l + " → Español" : "Español → " + l);
        input.setHint(reverse ? "Escribe en " + l.toLowerCase(ES) : "Escribe en español");
        micMe.setText("Yo hablo");
        micThem.setText("Ellos hablan");
        dirChip.setText(reverse ? "⇄  " + l + " → Español" : "⇄  Al revés");
    }

    private void listen(int req, String tag, String prompt) {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt);
        try {
            startActivityForResult(i, req);
        } catch (Exception e) {
            Aviso.make(this, "No encontré el reconocimiento de voz del teléfono", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;
        ArrayList<String> heard = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (heard == null || heard.isEmpty()) return;
        String t = heard.get(0);
        input.setText(t);
        run(t, requestCode == REQ_THEM, true);
    }

    /** fromForeign: lo dijo la otra persona en su idioma y va al español. */
    private void run(String text, boolean fromForeign, boolean speak) {
        final String[] l = ReadText.LANGS[lang];
        final String from = fromForeign ? l[1] : "es", to = fromForeign ? "es" : l[1];
        busy(true);
        btnA.setEnabled(false);
        state.setText("Traduciendo...");
        io.execute(() -> {
            Translate.Result result = null;
            String why = "";
            try {
                result = Translate.run(this, text, from, to);
            } catch (Exception e) {
                why = String.valueOf(e.getMessage());
            }
            final Translate.Result res = result;
            final String fail = why;
            main.post(() -> {
                busy(false);
                btnA.setEnabled(true);
                showDirection();
                if (res == null || res.text.isEmpty()) {
                    state.setText("No pude traducir");
                    String msg = "limite".equals(fail)
                            ? "El traductor gratis llegó a su límite de hoy. Con tu clave de Gemini en Ajustes traduzco sin límite."
                            : "malo".equals(fail)
                            ? "No me salió una traducción confiable. Con tu clave de Gemini en Ajustes traduzco mucho mejor."
                            : "No pude traducir. Revisa el internet y prueba de nuevo.";
                    Aviso.make(this, msg, Toast.LENGTH_LONG).show();
                    return;
                }
                final String r = res.text;
                final boolean toSpanish = res.to.equals("es");
                final String tag = toSpanish ? "es-CL" : l[2];
                lastOut = r;
                lastOutTag = tag;
                card.setVisibility(View.VISIBLE);
                kind.setText(res.swapped
                        ? (toSpanish ? "Ya estaba en " + l[0].toLowerCase(ES) + ". En español" : "Ya estaba en español. En " + l[0].toLowerCase(ES))
                        : fromForeign ? "Te dijo, en español" : "En " + l[0].toLowerCase(ES));
                SpannableString s = new SpannableString(r + "\n\n" + text);
                s.setSpan(new android.text.style.RelativeSizeSpan(0.72f), r.length(), s.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                s.setSpan(new ForegroundColorSpan(getColor(R.color.muted)), r.length(), s.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                s.setSpan(new android.text.style.StyleSpan(Typeface.NORMAL), 0, r.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setText(s);
                if (speak || fromForeign) say(r, tag);
            });
        });
    }

    private void say(String text, String tag) {
        if (muted()) return;
        if (!ttsReady) {
            Aviso.make(this, "La voz todavía no está lista", Toast.LENGTH_SHORT).show();
            return;
        }
        if (tag.startsWith("es")) {
            spanishVoice();
        } else {
            int ok = tts.setLanguage(Locale.forLanguageTag(tag));
            if (ok == TextToSpeech.LANG_MISSING_DATA || ok == TextToSpeech.LANG_NOT_SUPPORTED) {
                Aviso.make(this, "Tu teléfono no tiene voz en ese idioma. Se agrega gratis en los ajustes de Android, en Texto a voz.",
                        Toast.LENGTH_LONG).show();
                spanishVoice();
                return;
            }
            tts.setSpeechRate(0.95f);
        }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "tr");
    }
}
