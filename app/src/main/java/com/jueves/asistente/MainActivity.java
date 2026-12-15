package com.jueves.asistente;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.Switch;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** La pantalla de Jueves: cinco pestañas (inicio, chat, explorar, útil y ajustes) y la ayuda con el «?» de arriba. */
public class MainActivity extends Activity implements AssistantService.StatusListener {

    private static final int REQ_MIC = 1;
    private static final int REQ_LOCATION = 2;
    private static final int REQ_CONTACTS = 3;
    private static final int REQ_STORAGE = 4;
    private static final int REQ_PHOTOS = 5;

    private static final String HELP =
            "Di «jueves» (o «oye jueves») y luego la orden. También puedes tocar Hablar en la pestaña Voz "
                    + "o escribirle en la pestaña Chat. Puedes unir dos con una «y»: qué hora es y dime el clima.\n\n"
                    + "Conversar (mejor con una clave de Gemini)\n"
                    + "• Cualquier pregunta: ¿por qué el cielo es azul? · Explícame la fotosíntesis\n"
                    + "• Hola · ¿Cómo estás? · ¿Quién eres? · Cuéntame un chiste · Dato curioso\n"
                    + "• Hazme un código en Python que adivine un número (queda en el chat, listo para copiar)\n"
                    + "• Toca + en el chat para mandarle fotos, videos o archivos y preguntarle por ellos\n"
                    + "• Bajo cada respuesta está Copiar. Mantén apretado un mensaje para ponerle un sticker\n"
                    + "• Repite eso · ¿Qué dijiste? · «Chao» o «gracias» terminan la conversación sin apagar a Jueves\n\n"
                    + "Jueves ve (en el Panel)\n"
                    + "• Mira mi pantalla: juega tranquilo y pregunta «¿con lo que tengo puedo craftear una mesa de encantamiento?»\n"
                    + "• Abre la cámara · ¿Qué es esto? · Cámara de adelante · Saca una foto · Graba un video\n"
                    + "• Te voy a mostrar mi casa: dime «esta es la cocina» y recuerdo lo que hay. ¿Dónde está la plancha?\n"
                    + "• Relata lo que juego: mira tu pantalla y comenta solo, sin que le hables · Deja de relatar\n"
                    + "• Deja de mirar · Olvida mi casa\n\n"
                    + "Sin hablar ni escribir\n"
                    + "• Dibuja una orden (Panel): dibuja un sol, una nube con gotas o una alarma y Jueves entiende qué quieres\n"
                    + "• Señas (Panel): haz un gesto frente a la cámara, muéstrale un papel escrito o un objeto. "
                    + "Antes de hacerlo te dice qué entendió: asiente para seguir o niega para cancelar\n"
                    + "• Sin tocar el teléfono: pasa la mano dos veces sobre la parte de arriba de la pantalla y se abren las Señas\n"
                    + "• Responde por escrito: Jueves deja de hablar y la respuesta llega como mensaje de chat, "
                    + "junto con lo que pediste. «Vuelve a hablar» lo deshace\n"
                    + "• Mensajes, llamadas, compras y borrar siempre necesitan tu voz o tu dedo, para no equivocarse\n\n"
                    + "Abrir cualquier parte\n"
                    + "• Abre el mapa · Muéstrame mis notas · Llévame a mi casa · Abre los sismos · Abre la ayuda\n"
                    + "• Abre los ajustes de voz · Muéstrame mis creaciones · Abre el recorrido de la casa\n\n"
                    + "Gemini y Groq: claves y voces (en Ajustes > Inteligencia y Personaje y voz)\n"
                    + "• Puedes guardar hasta 10 claves gratis. Si una se queda sin cupo, sigo con la siguiente\n"
                    + "• Respaldo gratis: con claves de Groq (hasta 10) sigo conversando cuando Gemini se agota\n"
                    + "• Voces de Gemini: tocas Oír para escucharlas y Usar para elegir una. Si no hay cupo o internet, "
                    + "sigo con la voz sin internet o la del teléfono\n\n"
                    + "La Gaceta de Jueves (el diario)\n"
                    + "• Abre el diario · Muéstrame el diario de deportes · Abre la gaceta de economía\n"
                    + "• Toca un titular para leer la nota completa en su medio. «Leer titulares» te los lee\n\n"
                    + "Crear (en el chat o hablando)\n"
                    + "• Dibuja un gato astronauta · Hazme un logo de una pizzería · Un fondo de pantalla de la luna\n"
                    + "• Hazme un PDF sobre los volcanes para el colegio · Hazme un Word con mis notas\n"
                    + "• Hazme un PowerPoint sobre el sistema solar (con portada y gráficos que se pueden editar)\n"
                    + "• Hazme un gráfico de la población de Chile · Un gráfico de torta del agua de la Tierra\n"
                    + "• Hazme un Excel de mis gastos del mes · Una planilla de notas del colegio\n"
                    + "• Con tu clave de Gemini, las imágenes van primero con Nano Banana si tu clave lo trae\n"
                    + "• Pasa eso a PDF (guarda la última respuesta) · Abre la última imagen · Compártelo\n\n"
                    + "Leer en voz alta\n"
                    + "• Léeme esto: (y pegas el texto) · Pega un texto y al final escribe «léelo por mí»\n"
                    + "• Léeme eso (lo último que te dije) · Lee la pantalla · Lee lo que copié\n\n"
                    + "Información\n"
                    + "• ¿Qué hora es? · ¿Qué hora es en Tokio? · ¿Qué día es hoy?\n"
                    + "• Dime el clima · ¿Va a llover mañana? · ¿Llevo paraguas? · ¿Necesito bloqueador?\n"
                    + "• Dime las noticias · ¿Quién fue Gabriela Mistral? · Traduce buenos días al inglés\n"
                    + "• ¿A cuánto está el dólar? · Convierte 5 millas a kilómetros · ¿Cuánto falta para Navidad?\n\n"
                    + "Organizarte\n"
                    + "• Pon una alarma a las 7 y media · Temporizador de 10 minutos · Cronómetro\n"
                    + "• Recuérdame en 20 minutos sacar la ropa · Recuérdame comprar pan cuando llegue al súper\n"
                    + "• Recuérdame mañana llamar a mi abuela · ¿Qué tengo mañana? (abre tu calendario en ese día)\n"
                    + "• Buenos días (te digo la hora, el día que viene, tu alarma y si hay un cumpleaños)\n"
                    + "• Agenda dentista el viernes a las 10 · Anota que tengo que comprar pan · Lee mis notas\n"
                    + "• Agrega leche y huevos a la lista · ¿Qué hay en la lista?\n\n"
                    + "Cerca de ti, en 3D\n"
                    + "• ¿Dónde compro pan? · Farmacia cerca · ¿Dónde hay un cajero? · ¿Qué hay cerca?\n"
                    + "• Guarda dónde estacioné · Llévame al auto · Guarda el gimnasio aquí · Llévame al gimnasio\n\n"
                    + "Cielo, Tierra y clima\n"
                    + "• ¿Tembló hoy? · ¿A qué hora se pone el sol? · ¿Cómo está la luna? · Muéstrame el cielo\n"
                    + "• ¿Qué estrella es esa? · ¿Cuándo pasa la Estación Espacial? · Muéstrame el mundo · La lluvia en 3D\n\n"
                    + "Tu red neuronal: lo que sé de ti (se guarda solo en este teléfono)\n"
                    + "• Me llamo Matías · Mi cumpleaños es el 3 de mayo · Me gusta el fútbol\n"
                    + "• ¿Cómo me llamo? · ¿Qué sabes de mí? · Muéstrame tu red neuronal · Olvida mi edad\n\n"
                    + "Mi casa (Tuya, Smart Life, Philips Hue, WiZ, Yeelight, Govee o Shelly)\n"
                    + "• Prende la luz · Apaga la luz del living · Apaga todo · Luz al 30 por ciento · Luz cálida\n"
                    + "• Si tu luz Tuya es solo Bluetooth, Jueves le habla directo: deja el teléfono cerca de ella\n\n"
                    + "Teléfono y apps\n"
                    + "• Abre WhatsApp · Manda un WhatsApp a mamá diciendo que voy tarde · Llama a mamá\n"
                    + "• Abre el wifi · Prende la linterna · ¿Cuánta batería tengo? · Limpia el celular\n"
                    + "• Instala Duolingo · Desinstala TikTok · Borra la última foto (siempre te pregunta antes)\n\n"
                    + "Jueves en el PC (en Ajustes > Jueves en el PC)\n"
                    + "• Abre Spotify en el PC · Manda al PC que abra el navegador\n\n"
                    + "Música y más\n"
                    + "• Pon Binks' Sake · Pausa · Siguiente · Sube el volumen\n"
                    + "• Elige entre pizza o sushi · Un número del 1 al 100 · Lanza una moneda · Tira un dado\n\n"
                    + "Silenciar y apagar\n"
                    + "• Toca el planeta para activar o apagar a Jueves · Di «silénciate» o «modo colegio»\n"
                    + "• Mientras habla: «oye jueves» para otra orden, «cállate», o toca el planeta\n\n"
                    + "Personajes (en Ajustes > Personaje y voz)\n"
                    + "• Ponte en modo coach · Cambia a Chispa · Personaje robot · Vuelve a ser Jueves\n\n"
                    + "Personalidad (en Ajustes > Personaje y voz)\n"
                    + "• Sé más serio · Sé gracioso · Sé normal · Ponte motivador · ¿Qué personalidades tienes?\n"
                    + "• Vuelve a ser tú: Tu Jueves de siempre, alegre y con chispa";

    // Los índices viejos se mantienen (0 Inicio, 1 Chat, 2 Crear, 3 Ajustes, 4 Ayuda) y Explorar y Útil van al final.
    /** Voz, Chat y Panel van en la barra de abajo; Ajustes y Ayuda se abren desde arriba. */
    private static final int[] TABS = {R.id.tabHome, R.id.tabChat, R.id.tabPanel};
    private static final int[] PAGES = {R.id.pageHome, R.id.pageChat, R.id.pagePanel, R.id.pageSettings, R.id.pageHelp};
    /** La última pestaña de abajo, para volver desde Ajustes o Ayuda. */
    private int lastTab;
    private int page = 0;
    private LinearLayout chatList;
    private EditText etChat;
    private TextView typing;
    /** true mientras van apareciendo los mensajes de una respuesta, uno tras otro. */
    private boolean revealing;
    /** Sube cada vez que se redibuja el chat, para cortar una respuesta que iba apareciendo. */
    private int chatGen;
    private EditText etCreate;
    private TextView createOut;
    private LinearLayout creationsList;
    private View creationsEmpty;
    private Spinner spPersona;
    private TextView geminiNote;
    private String pendingCreate;

    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView planetHint;
    private TextView status;
    private TextView heard;
    private TextView locationNote;
    private View cardPerms;
    private View overlayNote;
    private View btnOverlay;
    private View batteryNote;
    private View btnBattery;
    private EditText etWake;
    private EditText etCity;
    private EditText etMusic;
    private EditText etMac;
    private CommandHandler tester;
    private EditText etGemini;
    private Spinner spVoice;
    private Spinner spStyle;
    private Switch swConfirm;
    private Switch swInterrupt;
    private TextView accessNote;
    private TextToSpeech voiceTest;
    private boolean voiceReady;
    private final List<String> voiceNames = new ArrayList<>();
    private ReactorView reactor;
    private TextView hudClock;
    private TextView hudState;
    private TextView title;
    private View liveDot;
    private ObjectAnimator dotBlink;
    private TextView readout;
    private TextView forecastNote;
    private String weatherNow = "";
    private long forecastAt;
    private final SimpleDateFormat clockFmt = new SimpleDateFormat("EEEE  •  d MMM", new Locale("es", "CL"));
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEEE, d 'de' MMMM", new Locale("es", "CL"));
    /** La fecha y hora de arriba, y la línea de batería y alarma, cada minuto. */
    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            showClock();
            updateReadout();
            if (System.currentTimeMillis() - forecastAt > 30 * 60 * 1000) loadForecast();
            main.postDelayed(this, 60000 - (System.currentTimeMillis() % 60000) + 50);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        PcLink.start(this);
        setContentView(R.layout.activity_main);

        planetHint = findViewById(R.id.planetHint);
        status = findViewById(R.id.status);
        heard = findViewById(R.id.heard);
        locationNote = findViewById(R.id.locationNote);
        cardPerms = findViewById(R.id.cardPerms);
        overlayNote = findViewById(R.id.overlayNote);
        btnOverlay = findViewById(R.id.btnOverlay);
        batteryNote = findViewById(R.id.batteryNote);
        btnBattery = findViewById(R.id.btnBattery);
        etWake = findViewById(R.id.etWake);
        etCity = findViewById(R.id.etCity);
        etMusic = findViewById(R.id.etMusic);
        etMac = findViewById(R.id.etMac);
        buildHelp(findViewById(R.id.help));
        reactor = findViewById(R.id.reactor);
        hudClock = findViewById(R.id.hudClock);
        hudState = findViewById(R.id.hudState);
        title = findViewById(R.id.title);
        liveDot = findViewById(R.id.liveDot);
        readout = findViewById(R.id.readout);
        forecastNote = findViewById(R.id.forecastNote);
        forecastNote.setOnClickListener(v -> {
            if (Prefs.get(this, Prefs.KEY_LAT, "").isEmpty() && CommandHandler.lastKnownLocation(this) == null) {
                forecastNote.setText("Buscando tu ubicación...");
                onUseLocation();
            }
        });
        title.setText(greetingFull());
        reactor.setCore(true);
        setupPanel();
        findViewById(R.id.tileNearby).setOnClickListener(v -> {
            press(v);
            openPlaces(null);
        });
        findViewById(R.id.tileLook).setOnClickListener(v -> {
            press(v);
            LookActivity.open(this, false);
        });
        findViewById(R.id.tileScreen).setOnClickListener(v -> {
            press(v);
            watchScreen();
        });
        findViewById(R.id.tileDraw).setOnClickListener(v -> {
            press(v);
            DrawActivity.open(this);
            overridePendingTransition(R.anim.jv_open, R.anim.jv_open_back);
        });
        findViewById(R.id.tileSigns).setOnClickListener(v -> {
            press(v);
            LookActivity.openSigns(this);
        });
        findViewById(R.id.tileTour).setOnClickListener(v -> {
            press(v);
            LookActivity.open(this, true);
        });
        mini(R.id.tileSplit, "cuenta");
        mini(R.id.tileDecide, "decide");
        mini(R.id.tileFocus, "enfoque");
        mini(R.id.tileKey, "clave");
        tool(R.id.tileQuakes, ToolActivity.QUAKES);
        tool(R.id.tileSky, ToolActivity.SKY);
        tool(R.id.tileLevel, ToolActivity.LEVEL);
        tool(R.id.tileMemory, ToolActivity.MEMORY);
        tool(R.id.tileStars, ToolActivity.STARS);
        tool(R.id.tileIss, ToolActivity.ISS);
        tool(R.id.tileGlobe, ToolActivity.GLOBE);
        tool(R.id.tileWeather, ToolActivity.WEATHER);
        tool(R.id.tileHome, ToolActivity.HOUSE);
        findViewById(R.id.tileLists).setOnClickListener(v -> {
            press(v);
            Sheets.lists(this);
        });
        findViewById(R.id.btnHelp).setOnClickListener(v -> {
            press(v);
            showPage(page == 4 ? lastTab : 4, true);
        });
        findViewById(R.id.btnSettings).setOnClickListener(v -> {
            press(v);
            showPage(page == 3 ? lastTab : 3, true);
        });
        findViewById(R.id.tileTimer).setOnClickListener(v -> {
            press(v);
            pickTimer();
        });
        findViewById(R.id.tileAlarm).setOnClickListener(v -> {
            press(v);
            pickAlarm();
        });
        findViewById(R.id.tileTorch).setOnClickListener(v -> {
            press(v);
            torchOn = !torchOn;
            v.setSelected(torchOn);
            quick(torchOn ? "prende la linterna" : "apaga la linterna");
        });
        findViewById(R.id.tileClean).setOnClickListener(v -> {
            press(v);
            startActivity(new Intent(this, CleanerActivity.class));
            overridePendingTransition(R.anim.jv_open, R.anim.jv_open_back);
        });
        findViewById(R.id.tileRead).setOnClickListener(v -> {
            press(v);
            startActivity(new Intent(this, ReaderActivity.class).putExtra(ReaderActivity.EXTRA_MODE, ReaderActivity.MODE_READ));
            overridePendingTransition(R.anim.jv_open, R.anim.jv_open_back);
        });
        findViewById(R.id.tileTranslate).setOnClickListener(v -> {
            press(v);
            startActivity(new Intent(this, ReaderActivity.class).putExtra(ReaderActivity.EXTRA_MODE, ReaderActivity.MODE_TRANSLATE));
            overridePendingTransition(R.anim.jv_open, R.anim.jv_open_back);
        });
        findViewById(R.id.tileSpots).setOnClickListener(v -> {
            press(v);
            Sheets.places(this);
        });
        setupTalk();
        setupMute();

        etWake.setText(Prefs.get(this, Prefs.KEY_WAKE, Prefs.DEF_WAKE));
        etCity.setText(Prefs.get(this, Prefs.KEY_CITY, ""));
        etMusic.setText(Prefs.get(this, Prefs.KEY_MUSIC, Prefs.DEF_MUSIC));
        etMac.setText(Prefs.get(this, Prefs.KEY_MAC, ""));
        etGemini = findViewById(R.id.etGemini);
        spVoice = findViewById(R.id.spVoice);
        spStyle = findViewById(R.id.spStyle);
        JDialog.asSheet(spVoice, "Voz del teléfono");
        JDialog.asSheet(spStyle, "Estilo de voz");
        swConfirm = findViewById(R.id.swConfirm);
        swInterrupt = findViewById(R.id.swInterrupt);
        accessNote = findViewById(R.id.accessNote);
        etGemini.setText(Prefs.get(this, Prefs.KEY_GEMINI, ""));
        // Siempre pregunta antes de actuar: el interruptor solo lo muestra.
        swConfirm.setChecked(true);
        swConfirm.setEnabled(false);
        swInterrupt.setChecked(Prefs.on(this, Prefs.KEY_INTERRUPT, true));
        swInterrupt.setOnCheckedChangeListener((b, on) -> Prefs.set(this, Prefs.KEY_INTERRUPT, on ? "1" : "0"));
        setupTalkExtras();
        bindSwitch(R.id.swShortWake, Prefs.KEY_SHORT_WAKE, true, on -> {
            if (AssistantService.running)
                startService(new Intent(this, AssistantService.class).setAction(AssistantService.ACTION_RELOAD));
        });
        bindSwitch(R.id.swShowTalk, Prefs.KEY_SHOW_TALK, true, on -> refresh());
        bindSwitch(R.id.swSpeakPrivate, Prefs.KEY_SPEAK_PRIVATE, false, null);
        bindSwitch(R.id.swVoiceReply, Prefs.KEY_VOICE_REPLY, true, on -> showVoiceReply());
        bindSwitch(R.id.swWave, Wave.KEY, true, null);
        bindSwitch(R.id.swFollowUp, Prefs.KEY_FOLLOW_UP, true, null);
        bindSwitch(R.id.swMemoryAi, Prefs.KEY_MEMORY_AI, true, null);
        bindSwitch(R.id.swSounds, Sounds.KEY, true, on -> {
            if (on) Sounds.play(this, Sounds.DONE);
        });
        Switch swHeard = findViewById(R.id.swHeard);
        swHeard.setChecked(Prefs.on(this, Prefs.KEY_SHOW_HEARD, false));
        swHeard.setOnCheckedChangeListener((b, on) -> {
            Prefs.set(this, Prefs.KEY_SHOW_HEARD, on ? "1" : "0");
            refresh();
        });
        setupVoices();
        buildNeuralVoices();
        findViewById(R.id.btnGeminiHelp).setOnClickListener(v -> openGeminiKeyPage());
        findViewById(R.id.btnAccess).setOnClickListener(v -> onAppControl());
        findViewById(R.id.btnVoiceTest).setOnClickListener(v -> testVoice());
        findViewById(R.id.btnMoreVoices).setOnClickListener(v -> moreVoices());
        // Tocar el planeta: si Jueves está hablando, se calla; si no, lo activa o lo apaga.
        findViewById(R.id.reactor).setOnClickListener(v -> {
            if (AssistantService.running && AssistantService.mood == 3) {
                startService(new Intent(this, AssistantService.class).setAction(AssistantService.ACTION_TAP));
            } else {
                onToggle();
            }
        });
        showLocationNote();

        tester = new CommandHandler(this, false);
        // En el chat, los avisos de "dame un momento" aparecen en la burbuja de Jueves.
        tester.setProgress(text -> {
            if (typing != null) {
                typingDots = false;
                typing.setCompoundDrawablesRelative(null, null, null, null);
                typing.setText(text);
            }
            if (createOut != null && page == 2) createOut.setText(text);
        });

        planetHint.setOnClickListener(v -> onToggle());
        btnOverlay.setOnClickListener(v -> askOverlay());
        btnBattery.setOnClickListener(v -> askBattery());
        findViewById(R.id.btnLocation).setOnClickListener(v -> onUseLocation());
        findViewById(R.id.btnSave).setOnClickListener(v -> {
            savePrefs();
            Aviso.make(this, "Ajustes guardados", Toast.LENGTH_SHORT).show();
        });
        // La pestaña se muestra al final: al girar el celular volvía directo al chat antes de armarlo y la app se cerraba.
        setupTabs();
        setupChat();
        setupCreate();
        setupPersona();
        setupCharacters();
        setupLanguages();
        setupSettingsNav();
        watchKeyboard();
        findViewById(R.id.btnGeminiSave).setOnClickListener(v -> testGeminiKey());
        findViewById(R.id.btnGeminiAdd).setOnClickListener(v -> addGeminiKey());
        findViewById(R.id.btnGroqSave).setOnClickListener(v -> saveGroqKey());
        findViewById(R.id.btnGroqHelp).setOnClickListener(v -> openGroqKeyPage());
        GeminiKeys.load(this);
        Gemini.ctxHome = getApplicationContext();
        showKeyRows();
        showGroqNote(null);
        ((EditText) findViewById(R.id.etGroq)).addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence a, int b, int c, int d) {
            }

            @Override
            public void onTextChanged(CharSequence a, int b, int c, int d) {
            }

            @Override
            public void afterTextChanged(android.text.Editable e) {

            }
        });
        findViewById(R.id.btnPhotos).setOnClickListener(v -> askPhotos());
        findViewById(R.id.btnGroqClear).setOnClickListener(v -> clearGroqKeys());

        dotBlink = ObjectAnimator.ofFloat(liveDot, View.ALPHA, 1f, 0.35f);
        dotBlink.setDuration(700);
        dotBlink.setRepeatMode(ValueAnimator.REVERSE);
        dotBlink.setRepeatCount(ValueAnimator.INFINITE);

        int startPage = savedInstanceState == null ? 0 : savedInstanceState.getInt("page", 0);
        page = -1;
        showPage(startPage < 0 || startPage >= PAGES.length ? 0 : startPage, false);
        if (savedInstanceState == null) playIntro();
        if (savedInstanceState == null) handleGo(getIntent());
    }

    /** Lo que llega de los atajos del ícono (manteniéndolo apretado) y del widget. */
    static final String ACTION_GO = "com.jueves.asistente.GO";
    static final String EXTRA_GO = "go";

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleGo(intent);
    }

    private void handleGo(Intent in) {
        if (in == null || !ACTION_GO.equals(in.getAction())) return;
        String go = in.getStringExtra(EXTRA_GO);
        if (go == null) return;
        in.setAction(null);   // que no se repita al girar o volver
        // Un momento para que termine de armarse la pantalla.
        main.postDelayed(() -> {
            if (isFinishing()) return;
            switch (go) {
                case "talk": findViewById(R.id.btnTalk).performClick(); break;
                case "write": findViewById(R.id.btnTalkWrite).performClick(); break;
                case "timer": showPage(2, false); findViewById(R.id.tileTimer).performClick(); break;
                case "lists": showPage(2, false); findViewById(R.id.tileLists).performClick(); break;
                case "alarm": showPage(2, false); findViewById(R.id.tileAlarm).performClick(); break;
                case "screen": watchScreen(); break;
                default: goTo(go); break;
            }
        }, 450);
    }

    /** Lleva a una parte de Jueves (lo pide la voz con «abre el mapa»): la resalta y la abre. */
    private void goTo(String go) {
        if (go.startsWith("page:")) {
            int p = Integer.parseInt(go.substring(5));
            if (p != page) showPage(p, true);
            Sounds.play(this, Sounds.SWOOSH);
            return;
        }
        if (go.startsWith("set:")) {
            if (page != 3) showPage(3, true);
            int sec = Integer.parseInt(go.substring(4));
            main.postDelayed(() -> openSettingsSection(sec, true), 260);
            Sounds.play(this, Sounds.SWOOSH);
            return;
        }
        if (go.equals("setpc")) {
            if (page != 3) showPage(3, true);
            main.postDelayed(() -> {
                if (!isFinishing()) PcLink.dialog(this, this::buildSettingsIndex);
            }, 320);
            return;
        }
        if (go.equals("creations")) {
            if (page != 2) showPage(2, true);
            final View target = findViewById(R.id.creationsList);
            main.postDelayed(() -> spotlight(target, null), 320);
            return;
        }
        if (go.startsWith("tile:")) {
            int id = getResources().getIdentifier(go.substring(5), "id", getPackageName());
            final View tile = id == 0 ? null : findViewById(id);
            if (tile == null) return;
            if (page != 2) showPage(2, true);
            main.postDelayed(() -> spotlight(tile, tile::performClick), 320);
        }
    }

    /** Lleva la vista a la pantalla, la hace latir con un brillo y después la abre. */
    private void spotlight(View v, Runnable then) {
        if (v == null || isFinishing()) return;
        ScrollView sc = findViewById(R.id.scroll);
        if (sc != null) {
            int[] a = new int[2];
            int[] b = new int[2];
            v.getLocationInWindow(a);
            sc.getLocationInWindow(b);
            int y = sc.getScrollY() + a[1] - b[1] - sc.getHeight() / 3;
            sc.smoothScrollTo(0, Math.max(0, y));
        }
        Sounds.play(this, Sounds.PING);
        v.animate().cancel();
        v.animate().scaleX(1.08f).scaleY(1.08f).setDuration(180).setStartDelay(260)
                .setInterpolator(new DecelerateInterpolator(2f))
                .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(260).setStartDelay(0)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(2.2f))
                        .withEndAction(() -> {
                            if (then != null && !isFinishing()) then.run();
                        }).start())
                .start();
        // Un destello cian que crece y se apaga detrás de la tarjeta.
        android.graphics.drawable.GradientDrawable glow = new android.graphics.drawable.GradientDrawable();
        glow.setCornerRadius(dp(18));
        glow.setStroke(Math.round(dp(2)), 0xFF27DDEE);
        glow.setColor(0x2227DDEE);
        v.getOverlay().clear();
        glow.setBounds(0, 0, v.getWidth(), v.getHeight());
        v.getOverlay().add(glow);
        android.animation.ValueAnimator va = android.animation.ValueAnimator.ofInt(255, 0);
        va.setStartDelay(260);
        va.setDuration(900);
        va.addUpdateListener(an -> glow.setAlpha((int) an.getAnimatedValue()));
        va.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                v.getOverlay().remove(glow);
            }
        });
        va.start();
    }

    // ------------------------------------------------------------ animaciones de la pantalla

    /** Al abrir: todo aparece suave, de arriba hacia abajo, y la barra de pestañas sube. */
    private void playIntro() {
        title.setText(greetingFull());

        ViewGroup content = findViewById(R.id.content);
        for (int i = 0; i < content.getChildCount(); i++) {
            View child = content.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            child.setAlpha(0f);
            child.setTranslationY(14 * getResources().getDisplayMetrics().density);
            child.animate().alpha(1f).translationY(0f).setStartDelay(60L * i).setDuration(400)
                    .setInterpolator(new DecelerateInterpolator(2f)).start();
        }
        if (page != 1) animateCards((ViewGroup) findViewById(PAGES[page]), 450);
        View nav = findViewById(R.id.nav);
        nav.setTranslationY(120 * getResources().getDisplayMetrics().density);
        nav.animate().translationY(0f).setStartDelay(300).setDuration(600)
                .setInterpolator(new DecelerateInterpolator(2.5f)).start();
    }

    /** Las tarjetas de una página entran apenas inclinadas y se enderezan, una tras otra. */
    private void animateCards(ViewGroup pageView, long delay) {
        float density = getResources().getDisplayMetrics().density;
        int n = 0;
        for (int i = 0; i < pageView.getChildCount(); i++) {
            View child = pageView.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            child.animate().cancel();
            child.setAlpha(0f);
            child.setTranslationY(22 * density);
            child.setCameraDistance(12000 * density);
            child.setPivotY(0f);
            child.setRotationX(-10f);
            child.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .rotationX(0f)
                    .setStartDelay(delay + 70L * n++)
                    .setDuration(520)
                    .setInterpolator(new DecelerateInterpolator(2f))
                    .start();
        }
    }

    /** «Buenas noches, Said»: el saludo con tu nombre si Jueves lo sabe. */
    private String greetingFull() {
        Memory.Fact f = Memory.find(this, "Nombre");
        String name = f == null || f.value == null ? "" : f.value.trim();
        if (name.isEmpty()) return greeting();
        return greeting() + ", " + Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    /** La hora grande de Voz (con los dos puntos tenues) y la fecha, y lo mismo en Panel. */
    private void showClock() {
        Date now = new Date();
        String hm = new SimpleDateFormat("HH:mm", Locale.US).format(now);
        android.text.SpannableString big = new android.text.SpannableString(hm);
        big.setSpan(new android.text.style.ForegroundColorSpan(0x6627DDEE), 2, 3, 0);
        ((TextView) findViewById(R.id.bigClock)).setText(big);
        ((TextView) findViewById(R.id.panelClock)).setText(big);
        hudClock.setText(clockFmt.format(now).replace(".", ""));
        String d = dateFmt.format(now);
        ((TextView) findViewById(R.id.panelDate)).setText(Character.toUpperCase(d.charAt(0)) + d.substring(1));
        title.setText(greetingFull());
    }

    /** "Buenos días", "Buenas tardes" o "Buenas noches" según la hora. */
    private static String greeting() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (h >= 6 && h < 12) return "Buenos días";
        if (h >= 12 && h < 20) return "Buenas tardes";
        return "Buenas noches";
    }

    /** Un toque se siente: vibra apenas y el botón se hunde un poco. */
    static void press(View v) {
        v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
        v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(70).withEndAction(() ->
                v.animate().scaleX(1f).scaleY(1f).setDuration(200)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(2f)).start()).start();
    }

    private interface OnSwitch {
        void changed(boolean on);
    }

    private void bindSwitch(int id, String key, boolean def, OnSwitch after) {
        Switch sw = findViewById(id);
        sw.setChecked(Prefs.on(this, key, def));
        sw.setOnCheckedChangeListener((b, on) -> {
            Prefs.set(this, key, on ? "1" : "0");
            if (after != null) after.changed(on);
        });
    }

    private TextView lastCopy;
    private Object lastCopyTurn;
    private String lastCopyText = "";

    /** «Mira mi pantalla»: pide el permiso de Android, o deja de mirar si ya estaba mirando. */
    void watchScreen() {
        if (ScreenWatch.on()) {
            ScreenWatch.stop(this);
            Aviso.make(this, "Dejé de mirar tu pantalla", Toast.LENGTH_SHORT).show();
            main.postDelayed(this::refresh, 300);
            return;
        }
        new JDialog.Builder(this)
                .setTitle("¿Miro tu pantalla?")
                .setIcon(R.drawable.ic_screen)
                .setMessage("Mientras juegas o usas otra app, di «oye jueves» y pregúntame lo que quieras: "
                        + "¿qué puedo craftear con lo que tengo?, ¿qué dice aquí?, ¿dónde toco?\n\n"
                        + "Android te va a preguntar si dejas que Jueves vea la pantalla y mostrará un aviso mientras miro. "
                        + "No grabo nada: cuando me preguntas, mando la imagen de ese momento a Gemini con tu clave.")
                .setView(screenOptions())
                .setPositiveButton("Empezar", (d, w) -> ScreenWatch.ask(this))
                .setNegativeButton("Ahora no", null)
                .show();
    }

    /** El interruptor del modo relator, dentro de la pregunta «¿Miro tu pantalla?». */
    private View screenOptions() {
        View v = getLayoutInflater().inflate(R.layout.dialog_screen, null);
        Switch sw = v.findViewById(R.id.swNarrate);
        sw.setChecked(Narrator.wanted(this));
        sw.setOnCheckedChangeListener((b, on) -> Narrator.set(this, on));
        return v;
    }

    /** La ayuda en bloques: un título celeste por tema y cada ejemplo en su fila. */
    private void buildHelp(LinearLayout box) {
        if (box == null) return;
        box.removeAllViews();
        String[] blocks = HELP.split("\n\n");
        for (int b = 0; b < blocks.length; b++) {
            String[] lines = blocks[b].split("\n");
            int start = 0;
            if (b > 0) {
                // «Título (dónde está)»: el título en mayúsculas y el paréntesis abajo, chico y normal.
                String head = lines[0], where = null;
                int par = head.indexOf(" (");
                if (par > 0 && head.endsWith(")")) {
                    where = head.substring(par + 2, head.length() - 1);
                    head = head.substring(0, par);
                }
                TextView t = new TextView(this);
                t.setText(head.toUpperCase(Locale.ROOT));
                t.setTextColor(getColor(R.color.accent));
                t.setTypeface(Fonts.wide(this));
                t.setTextSize(10.5f);
                t.setLetterSpacing(0.12f);
                t.setPadding(0, dp(b == 1 ? 14 : 20), 0, dp(where == null ? 8 : 2));
                box.addView(t);
                if (where != null) {
                    TextView w = new TextView(this);
                    w.setText(Character.toUpperCase(where.charAt(0)) + where.substring(1));
                    w.setTextColor(getColor(R.color.muted));
                    w.setTextSize(12f);
                    w.setPadding(0, 0, 0, dp(8));
                    box.addView(w);
                }
                start = 1;
            }
            for (int i = start; i < lines.length; i++) {
                String line = lines[i].startsWith("• ") ? lines[i].substring(2) : lines[i];
                TextView t = new TextView(this);
                t.setText(line);
                t.setTextColor(getColor(b == 0 ? R.color.muted : R.color.text));
                t.setTextSize(b == 0 ? 13.5f : 14f);
                t.setLineSpacing(0, 1.2f);
                if (b > 0) {
                    t.setBackgroundResource(R.drawable.card);
                    t.setPadding(dp(14), dp(10), dp(14), dp(10));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                    lp.bottomMargin = dp(6);
                    t.setLayoutParams(lp);
                }
                box.addView(t);
            }
        }
    }

    /** Abre una mini app (HTML y JavaScript dentro de Jueves). */
    private void mini(int id, String app) {
        View v = findViewById(id);
        if (v == null) return;
        v.setOnClickListener(x -> {
            press(x);
            MiniActivity.open(this, app);
        });
    }

    private void tool(int tileId, String which) {
        findViewById(tileId).setOnClickListener(v -> {
            press(v);
            startActivity(new Intent(this, ToolActivity.class).putExtra(ToolActivity.EXTRA_TOOL, which));
            overridePendingTransition(R.anim.jv_open, R.anim.jv_open_back);
        });
    }

    // ------------------------------------------------------------ hablar desde Inicio

    private void setupMute() {
        findViewById(R.id.btnMute).setOnClickListener(v -> {
            press(v);
            if (Mute.on(this)) {
                findViewById(R.id.btnUnmute).performClick();
                return;
            }
            Mute.set(this, true);
            Sounds.play(this, Sounds.MUTE_ON);
            Aviso.make(this, "Jueves silenciado: no escucha, no habla ni avisa", Toast.LENGTH_SHORT).show();
            main.postDelayed(this::refresh, 300);
        });
        findViewById(R.id.btnUnmute).setOnClickListener(v -> {
            press(v);
            confirmReactivate(this::unmute);
        });
    }

    private void unmute() {
        {
            Mute.set(this, false);
            Sounds.play(this, Sounds.MUTE_OFF);
            Aviso.make(this, "Jueves activo de nuevo", Toast.LENGTH_SHORT).show();
            refresh();
        }
    }

    private void setupTalk() {
        findViewById(R.id.btnTalk).setOnClickListener(v -> {
            press(v);
            // Si Jueves está hablando, el botón del centro es Detener: lo hace callar.
            if (AssistantService.running && AssistantService.mood == 3) {
                startService(new Intent(this, AssistantService.class).setAction(AssistantService.ACTION_TAP));
                return;
            }
            talk();
        });
        findViewById(R.id.btnEnd).setOnClickListener(v -> {
            press(v);
            if (AssistantService.running) onToggle();
            else Aviso.make(this, "Jueves ya está en pausa", Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.btnTalkWrite).setOnClickListener(v -> {
            press(v);
            showPage(1, true);
            etChat.requestFocus();
            android.view.inputmethod.InputMethodManager im =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (im != null) im.showSoftInput(etChat, 0);
        });
        findViewById(R.id.btnTalkVoice).setOnClickListener(v -> {
            press(v);
            boolean on = !Prefs.on(this, Prefs.KEY_VOICE_REPLY, true);
            Prefs.set(this, Prefs.KEY_VOICE_REPLY, on ? "1" : "0");
            Switch sw = findViewById(R.id.swVoiceReply);
            if (sw != null && sw.isChecked() != on) sw.setChecked(on);
            showVoiceReply();
            Aviso.make(this, on ? "Te respondo hablando" : "Te respondo solo con texto, sin hablar",
                    Toast.LENGTH_SHORT).show();
        });
        showVoiceReply();
    }

    private void showVoiceReply() {
        boolean on = Prefs.on(this, Prefs.KEY_VOICE_REPLY, true);
        findViewById(R.id.talkVoiceIcon).setActivated(on);
        findViewById(R.id.talkVoiceIcon).setAlpha(on ? 1f : 0.55f);
        ((TextView) findViewById(R.id.talkVoiceText)).setText(on ? "Con voz" : "Sin voz");
    }

    /** Botón "Hablar": te escucha al tiro, sin tener que decir «jueves». */
    private void talk() {
        if (Mute.on(this)) {
            Aviso.make(this, "Jueves está silenciado. Toca Activar arriba.", Toast.LENGTH_SHORT).show();
            return;
        }
        // El pitido suena al tiro, al tocar; el servicio no lo repite.
        Sounds.play(this, Sounds.LISTEN);
        if (AssistantService.running) {
            startService(new Intent(this, AssistantService.class).setAction(AssistantService.ACTION_LISTEN));
            return;
        }
        listenAfterStart = true;
        onToggle();
    }

    private boolean listenAfterStart;

    private void openPlaces(String mode) {
        Intent i = new Intent(this, PlacesActivity.class);
        if (mode != null) i.putExtra(PlacesActivity.EXTRA_MODE, mode);
        startActivity(i);
        overridePendingTransition(R.anim.jv_open, R.anim.jv_open_back);
    }

    // ------------------------------------------------------------ batería, alarma y pronóstico

    private void updateReadout() {
        List<String> parts = new ArrayList<>();
        android.os.BatteryManager bm = (android.os.BatteryManager) getSystemService(BATTERY_SERVICE);
        if (bm != null) {
            int pct = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
            if (pct > 0 && pct <= 100) parts.add("Batería " + pct + "%" + (bm.isCharging() ? ", cargando" : ""));
        }
        android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
        android.app.AlarmManager.AlarmClockInfo next = am == null ? null : am.getNextAlarmClock();
        if (next != null && next.getTriggerTime() - System.currentTimeMillis() < 24L * 3600 * 1000) {
            parts.add("Alarma " + new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(next.getTriggerTime())));
        }
        // El clima ya se ve grande en la tarjeta del Panel.
        readout.setText(android.text.TextUtils.join("  ·  ", parts));
        readout.setVisibility(parts.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /**
     * El pronóstico de las próximas 24 horas (Open-Meteo, gratis y sin clave) para el anillo
     * alrededor del planeta. Usa la ubicación guardada o la última que conoce el teléfono.
     */
    private void loadForecast() {
        double lat, lon;
        // Si escribió una ciudad, manda la ciudad (al usar la ubicación, la ciudad se borra).
        Location live = Prefs.get(this, Prefs.KEY_CITY, "").trim().isEmpty() ? CommandHandler.lastKnownLocation(this) : null;
        if (live != null) {
            lat = live.getLatitude();
            lon = live.getLongitude();
        } else {
            try {
                if (!Prefs.get(this, Prefs.KEY_CITY, "").trim().isEmpty()) throw new NumberFormatException("ciudad");
                lat = Double.parseDouble(Prefs.get(this, Prefs.KEY_LAT, ""));
                lon = Double.parseDouble(Prefs.get(this, Prefs.KEY_LON, ""));
            } catch (NumberFormatException e) {
                final String city = Prefs.get(this, Prefs.KEY_CITY, "").trim();
                if (!city.isEmpty()) {
                    // Sin ubicación pero con ciudad escrita: busco la ciudad (Open-Meteo, gratis) y sigo con ella.
                    forecastAt = System.currentTimeMillis();
                    new Thread(() -> {
                        try {
                            JSONArray res = new JSONObject(Knowledge.httpGet(
                                    "https://geocoding-api.open-meteo.com/v1/search?count=1&language=es&name="
                                            + java.net.URLEncoder.encode(city, "UTF-8"))).optJSONArray("results");
                            if (res == null || res.length() == 0) {
                                main.post(() -> {
                                    if (!reactor.hasForecast()) forecastNote.setText("No encontré «" + city
                                            + "». Revisa la ciudad en Ajustes o toca aquí para usar tu ubicación.");
                                });
                                return;
                            }
                            JSONObject pl = res.getJSONObject(0);
                            fetchForecast(pl.getDouble("latitude"), pl.getDouble("longitude"));
                        } catch (Exception ex) {
                            forecastAt = System.currentTimeMillis() - 25 * 60 * 1000;
                        }
                    }).start();
                    return;
                }
                if (!reactor.hasForecast()) {
                    forecastNote.setText("Toca aquí para usar tu ubicación y ver el pronóstico de las próximas 24 horas.");
                }
                return;
            }
        }
        forecastAt = System.currentTimeMillis();
        final double fla = lat, flo = lon;
        new Thread(() -> fetchForecast(fla, flo)).start();
    }

    /** Baja las próximas 24 horas (corre fuera del hilo principal). */
    private void fetchForecast(double lat, double lon) {
        final String url = String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f"
                + "&hourly=temperature_2m,precipitation_probability&forecast_days=2&timezone=auto", lat, lon);
        {
            try {
                JSONObject h = new JSONObject(Knowledge.httpGet(url)).getJSONObject("hourly");
                JSONArray times = h.getJSONArray("time");
                JSONArray temp = h.getJSONArray("temperature_2m");
                JSONArray rain = h.optJSONArray("precipitation_probability");
                String nowKey = new SimpleDateFormat("yyyy-MM-dd'T'HH", Locale.US).format(new Date());
                int start = 0;
                for (int i = 0; i < times.length(); i++) {
                    if (times.getString(i).startsWith(nowKey)) {
                        start = i;
                        break;
                    }
                }
                int n = Math.min(24, times.length() - start);
                if (n < 6) return;
                final float[] t = new float[n];
                final int[] r = new int[n];
                for (int i = 0; i < n; i++) {
                    t[i] = (float) temp.optDouble(start + i, Double.NaN);
                    r[i] = rain == null ? 0 : rain.optInt(start + i, 0);
                }
                final int hour0 = Integer.parseInt(times.getString(start).substring(11, 13));
                main.post(() -> showForecast(t, r, hour0));
            } catch (Exception e) {
                forecastAt = System.currentTimeMillis() - 25 * 60 * 1000;   // reintenta en 5 minutos
            }
        }
    }

    private void showForecast(float[] t, int[] r, int hour0) {
        if (isFinishing()) return;
        float now = Float.NaN;
        for (float v : t) if (!Float.isNaN(v)) { now = v; break; }
        if (Float.isNaN(now)) return;
        for (int i = 0; i < t.length; i++) if (Float.isNaN(t[i])) t[i] = i > 0 ? t[i - 1] : now;
        ((TextView) findViewById(R.id.panelTemp)).setText(Math.round(now) + "°");
        View row = findViewById(R.id.panelWxRow);
        if (row != null && row.getVisibility() != View.VISIBLE) {
            // La temperatura aparece solo cuando ya la sé (antes se veía «--°»).
            row.setAlpha(0f);
            row.setVisibility(View.VISIBLE);
            row.animate().alpha(1f).setDuration(420).start();
        }
        reactor.setForecast(t, r, hour0);
        int hi = 0, lo = 0, wet = -1;
        for (int i = 0; i < t.length; i++) {
            if (t[i] > t[hi]) hi = i;
            if (t[i] < t[lo]) lo = i;
            if (r[i] >= 40 && (wet < 0 || r[i] > r[wet])) wet = i;
        }
        weatherNow = Math.round(t[0]) + "°";
        StringBuilder s = new StringBuilder();
        s.append("Máx ").append(Math.round(t[hi])).append("° a las ").append((hour0 + hi) % 24).append(":00");
        s.append("  ·  mín ").append(Math.round(t[lo])).append("°");
        if (wet >= 0) s.append("  ·  lluvia ").append(r[wet]).append("% a las ").append((hour0 + wet) % 24).append(":00");
        else s.append("  ·  sin lluvia");
        forecastNote.setText(s);
        updateReadout();
        JuevesWidget.save(this, weatherNow, s.toString().replace("  ·  ", " · "));
    }

    // ------------------------------------------------------------ pestañas

    // ------------------------------------------------------------ "Rápido" (en Útil)

    private boolean torchOn;

    /** Hace una orden como si se la hubieras dicho, y muestra lo que contestó. */
    private void quick(String order) {
        tester.handle(order, said -> main.post(() -> {
            String r = Talk.plain(said == null ? "" : said);
            if (!r.isEmpty()) Aviso.make(this, r, Toast.LENGTH_LONG).show();
            Sounds.play(this, r.startsWith("No ") ? Sounds.ERROR : Sounds.DONE);
        }));
    }

    private void pickTimer() {
        ClockSheets.timer(this);
    }

    private void pickAlarm() {
        ClockSheets.alarm(this);
    }

    private void setupTabs() {
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            findViewById(TABS[i]).setOnClickListener(v -> showPage(idx, true));
            // El ícono va pegado al texto, los dos al centro de la pestaña.
            TextView tab = findViewById(TABS[i]);
            tab.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> hugIcon((TextView) v));
        }
    }

    private static void hugIcon(TextView t) {
        android.graphics.drawable.Drawable[] d = t.getCompoundDrawablesRelative();
        if (d[0] == null || t.getWidth() == 0) return;
        float text = t.getPaint().measureText(t.getText().toString());
        int pad = (int) Math.max(0, (t.getWidth() - text - d[0].getBounds().width() - t.getCompoundDrawablePadding()) / 2f);
        if (Math.abs(t.getPaddingStart() - pad) > 1) {
            t.setPaddingRelative(pad, t.getPaddingTop(), pad, t.getPaddingBottom());
        }
    }

    private void showPage(int idx, boolean animate) {
        boolean changed = idx != page;
        final int from = page;
        if (idx < TABS.length) lastTab = idx;
        if (changed && page == 3 && etGemini != null) savePrefs();   // lo escrito en Ajustes no se pierde al cambiar de pestaña
        page = idx;
        if (changed && idx != 1) stopChatVoice();
        for (int i = 0; i < PAGES.length; i++) {
            View pv = findViewById(PAGES[i]);
            pv.setVisibility(i == idx ? View.VISIBLE : View.GONE);
            if (i != idx || !animate) {
                // si quedó a medio entrar, vuelve entera (si no, al volver se vería transparente)
                pv.animate().cancel();
                pv.setAlpha(1f);
                pv.setTranslationX(0f);
                pv.setTranslationY(0f);
            }
            if (i < TABS.length) findViewById(TABS[i]).setSelected(i == idx);
        }
        findViewById(R.id.btnSettings).setActivated(idx == 3);
        findViewById(R.id.btnHelp).setActivated(idx == 4);
        // El brillo del fondo queda detrás del núcleo en Voz, y más arriba en lo demás.
        ((GridBackgroundView) findViewById(R.id.gridBg)).setGlowY(idx == 0 ? 0.36f : 0.16f);
        if (idx <= 2) startVoiceTick();
        // El chat tiene su propia pantalla (arriba fijo, mensajes con su scroll y la caja abajo).
        findViewById(R.id.scroll).setVisibility(idx == 1 ? View.GONE : View.VISIBLE);
        if (idx != 1) hideKeyboard();
        if (idx == 1) loadChat();
        if (idx == 2) loadCreations();
        if (idx == 3 && changed) openSettingsSection(-1, false);
        if (animate) {
            ((ScrollView) findViewById(R.id.scroll)).scrollTo(0, 0);
            // La página entra desde el lado de la pestaña que tocaste, corriéndose y apareciendo a la vez.
            float side = dp(idx > from ? 34 : -34);
            if (changed && idx == 1) {
                View chat = findViewById(R.id.pageChat);
                chat.setAlpha(0f);
                chat.setTranslationX(side);
                chat.animate().alpha(1f).translationX(0f).setDuration(300)
                        .setInterpolator(new DecelerateInterpolator(2.2f)).start();
            } else if (changed) {
                animateCards((ViewGroup) findViewById(PAGES[idx]), 0);
                View pg = findViewById(PAGES[idx]);
                pg.setAlpha(0f);
                pg.setTranslationX(side);
                pg.animate().alpha(1f).translationX(0f).setDuration(340)
                        .setInterpolator(new DecelerateInterpolator(2.4f)).start();
            }
            if (changed) Sounds.play(this, Sounds.SWOOSH);
            View tab = findViewById(idx < TABS.length ? TABS[idx] : idx == 3 ? R.id.btnSettings : R.id.btnHelp);
            tab.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80).withEndAction(() ->
                    tab.animate().scaleX(1f).scaleY(1f).setDuration(220)
                            .setInterpolator(new android.view.animation.OvershootInterpolator(3f)).start()).start();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("page", page);
    }

    @Override
    protected void onStart() {
        super.onStart();
        AssistantService.listener = this;
        refresh();
        main.removeCallbacks(clockTick);
        clockTick.run();
    }

    /** true mientras la pantalla de Jueves está a la vista (el modo relator no comenta su propia app). */
    static volatile boolean onTop;

    @Override
    protected void onPause() {
        onTop = false;
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        onTop = true;
        refresh();   // al volver de la pantalla de permisos
        startVoiceTick();
        PlaceReminders.registerAll(this);
        refreshAccess();
        // Las conversaciones nuevas por voz las carga refresh(), sin cortar una respuesta a medias.
        if (page == 2) loadCreations();
    }

    @Override
    protected void onStop() {
        if (AssistantService.listener == this) AssistantService.listener = null;
        main.removeCallbacks(clockTick);
        main.removeCallbacks(voiceTick);
        dotBlink.cancel();
        if (samplePlaying) NeuralVoice.stop();
        stopChatVoice();
        if (page == 3 && etGemini != null) savePrefs();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (voiceTest != null) voiceTest.shutdown();
        if (chatSpeaker != null) chatSpeaker.shutdown();
        tester.shutdown();
        super.onDestroy();
    }

    @Override
    public void onAssistantChanged() {
        main.post(this::refresh);
    }

    // ------------------------------------------------------------ Voz: estado, botón del centro y cronómetro

    /** Cuándo empezó la conversación (0 si no hay una). */
    private long convStart;
    /** La última vez que Jueves estaba escuchando, pensando o hablando. */
    private long convLast;
    private int shownMood = -1;

    private final Runnable voiceTick = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || page != 0 && page != 1 && page != 2) return;
            showMood();
            main.postDelayed(this, 250);
        }
    };

    private void startVoiceTick() {
        main.removeCallbacks(voiceTick);
        main.post(voiceTick);
    }

    /**
     * Arriba: En línea, Escuchando, Pensando, Hablando o En pausa. En Voz: el botón del
     * centro pasa a Detener mientras habla, y «En conversación» cuenta el tiempo.
     */
    private void showMood() {
        boolean on = AssistantService.running;
        int mood = on ? AssistantService.mood : -1;
        long now = SystemClock.elapsedRealtime();
        if (mood > 0) {
            if (convStart == 0 || now - convLast > 8000) convStart = now;
            convLast = now;
        } else if (convStart != 0 && now - convLast > 8000) {
            convStart = 0;
        }
        View pill = findViewById(R.id.convPill);
        if (convStart != 0) {
            long s = (now - convStart) / 1000;
            ((TextView) findViewById(R.id.convTime)).setText(String.format(Locale.US, "%02d:%02d", s / 60, s % 60));
            if (pill.getVisibility() != View.VISIBLE) {
                pill.setVisibility(View.VISIBLE);
                pill.setAlpha(0f);
                pill.animate().alpha(1f).setDuration(250).start();
            }
        } else if (pill.getVisibility() == View.VISIBLE) {
            pill.setVisibility(View.INVISIBLE);
        }
        // En el chat, mientras Gemini piensa o escribe, el estado de arriba lo dice también.
        int chat = page == 1 && chatBusy() ? (revealing ? 5 : 4) : 0;
        int key = (mood + 2) * 10 + chat + (Mute.on(this) ? 100 : 0) + (page == 1 ? 1000 : 0);
        if (key == shownMood) return;
        shownMood = key;
        String state;
        int dot;
        switch (mood) {
            case 1: state = "Escuchando"; dot = R.drawable.live_dot; break;
            case 2: state = "Pensando"; dot = R.drawable.live_dot_busy; break;
            case 3: state = "Hablando"; dot = R.drawable.live_dot_busy; break;
            case 0: state = "En línea"; dot = R.drawable.live_dot; break;
            default: state = "En pausa"; dot = R.drawable.live_dot_off; break;
        }
        if (chat == 4) {
            state = "Pensando";
            dot = R.drawable.live_dot_busy;
        } else if (chat == 5) {
            state = "Escribiendo";
            dot = R.drawable.live_dot_busy;
        } else if (Mute.on(this)) {
            state = "Silenciado";
            dot = R.drawable.live_dot_busy;
        } else if (mood < 0 && page == 1) {
            // En el chat Jueves responde aunque la escucha esté apagada.
            state = "En línea";
            dot = R.drawable.live_dot;
        }
        hudState.setText(state);
        hudState.setTextColor(getColor(dot == R.drawable.live_dot_off ? R.color.muted : R.color.text));
        liveDot.setBackgroundResource(dot);
        // El punto late suave mientras escucha, piensa o habla.
        boolean pulse = mood > 0 || chat > 0;
        if (pulse && !dotBlink.isStarted()) {
            dotBlink.start();
        } else if (!pulse && dotBlink.isStarted()) {
            dotBlink.cancel();
            liveDot.setAlpha(1f);
        }
        boolean speaking = mood == 3;
        ImageView icon = findViewById(R.id.talkIcon);
        icon.setActivated(speaking);
        icon.setImageResource(speaking ? R.drawable.ic_stop_light : R.drawable.ic_mic);
        icon.setContentDescription(speaking ? "Detener" : "Hablar");
        ((TextView) findViewById(R.id.talkLabel)).setText(speaking ? "Detener" : "Hablar");
    }

    // ------------------------------------------------------------ Panel

    private void setupPanel() {
        findViewById(R.id.btnPanelPersona).setOnClickListener(v -> {
            press(v);
            showPage(3, true);
            openSettingsSection(0, true);
        });
        findViewById(R.id.panelPersona).setOnClickListener(v -> findViewById(R.id.btnPanelPersona).performClick());
        findViewById(R.id.panelWeather).setOnClickListener(v -> {
            press(v);
            startActivity(new Intent(this, ToolActivity.class).putExtra(ToolActivity.EXTRA_TOOL, ToolActivity.WEATHER));
            overridePendingTransition(R.anim.jv_open, R.anim.jv_open_back);
        });
        findViewById(R.id.tileNews).setOnClickListener(v -> {
            press(v);
            startActivity(new Intent(this, NewsActivity.class));
            overridePendingTransition(R.anim.jv_open, R.anim.jv_open_back);
        });
        phoneTile(R.id.tileVolDown, "baja el volumen");
        phoneTile(R.id.tileVolUp, "sube el volumen");
        phoneTile(R.id.tileBright, "cambia el brillo");
        phoneTile(R.id.tileWifi, "abre el wifi");
        phoneTile(R.id.tileBt, "abre el bluetooth");
        phoneTile(R.id.tileData, "abre los datos");
        showPersona();
    }

    private void phoneTile(int id, String order) {
        findViewById(id).setOnClickListener(v -> {
            press(v);
            quick(order);
        });
    }

    /** La ficha del personaje en Panel: sus ojos, su nombre y cómo es. */
    private void showPersona() {
        Characters.Char ch = Characters.ALL[Characters.current(this)];
        EyesView eyes = findViewById(R.id.panelEyes);
        eyes.setCharacter(ch);
        ((TextView) findViewById(R.id.panelPersonaName)).setText(ch.name);
        ((TextView) findViewById(R.id.panelPersonaLine)).setText(ch.line);
        String city = Prefs.get(this, Prefs.KEY_CITY, "").trim();
        ((TextView) findViewById(R.id.panelCity)).setText(city);
    }

    // ------------------------------------------------------------ encender / apagar

    private void onToggle() {
        // Pequeño "latido" del planeta al tocarlo, con una vibración corta.
        reactor.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        reactor.animate().cancel();
        reactor.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90)
                .withEndAction(() -> reactor.animate().scaleX(1f).scaleY(1f).setDuration(300)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(2.5f)).start())
                .start();
        if (AssistantService.running) {
            Sounds.play(this, Sounds.POWER_OFF);
            stopService(new Intent(this, AssistantService.class));
            main.postDelayed(this::refresh, 300);
            return;
        }
        if (Mute.on(this)) {
            Aviso.make(this, "Jueves está silenciado. Toca Activar arriba.", Toast.LENGTH_SHORT).show();
            return;
        }
        confirmReactivate(this::turnOn);
    }

    /** "¿Seguro que quieres volver a activar a Jueves?" antes de prenderlo (no la primera vez). */
    private void confirmReactivate(Runnable yes) {
        if (!Prefs.on(this, "was_on", false)) {
            yes.run();
            return;
        }
        new JDialog.Builder(this)
                .setTitle("¿Seguro que quieres volver a activar a Jueves?")
                .setIcon(R.drawable.ic_mic)
                .setMessage("Va a volver a escucharte cuando digas «Jueves».")
                .setPositiveButton("Activar", (d, w) -> yes.run())
                .setNegativeButton("Ahora no", null)
                .show();
    }

    private void turnOn() {
        savePrefs();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[]{
                        Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS}, REQ_MIC);
            } else {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            }
            return;
        }
        startAssistant();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_STORAGE) {
            if (pendingCreate != null && grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                runCreate(pendingCreate);
            } else {
                createOut.setText("Sin ese permiso no puedo guardar archivos en este teléfono.");
            }
            pendingCreate = null;
            return;
        }
        if (requestCode == REQ_PHOTOS) {
            boolean ok = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (photosForSheet) {
                photosForSheet = false;
                if (ok) showAttachSheet();
                else pick(true);
                return;
            }
            Aviso.make(this, ok ? "Listo, ya puedo encontrar tu última foto"
                    : "Sin permiso no puedo borrar fotos", Toast.LENGTH_SHORT).show();
            return;
        }
        if (requestCode == REQ_CONTACTS) {
            openAccessibilitySettings();
            return;
        }
        if (requestCode == REQ_LOCATION) {
            if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                findLocation();
            } else {
                locationNote.setText("Sin permiso de ubicación. Puedes escribir tu ciudad arriba.");
                if (!reactor.hasForecast()) forecastNote.setText("Sin permiso de ubicación no puedo ver el pronóstico. "
                        + "Toca aquí para intentarlo de nuevo.");
            }
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startAssistant();
        } else {
            Aviso.make(this, "Sin micrófono Jueves no puede escucharte", Toast.LENGTH_LONG).show();
        }
    }

    private void startAssistant() {
        Prefs.set(this, "was_on", "1");
        Intent i = new Intent(this, AssistantService.class);
        if (listenAfterStart) i.setAction(AssistantService.ACTION_LISTEN);
        else Sounds.play(this, Sounds.POWER_ON);
        listenAfterStart = false;
        startForegroundService(i);
        main.postDelayed(this::refresh, 300);
    }

    /** Bajo el planeta: lo último que dijiste y lo que te contestó, como burbujas de chat. */
    private void showTalk(boolean on) {
        View box = findViewById(R.id.talkBox);
        if (!Prefs.on(this, Prefs.KEY_SHOW_TALK, true)) {
            box.setVisibility(View.GONE);
            return;
        }
        String me = on ? AssistantService.lastHeard : "", said = on ? AssistantService.lastReply : "";
        if (me.isEmpty() && said.isEmpty()) {
            List<Prefs.Turn> h = Prefs.history(this);
            if (!h.isEmpty()) {
                Prefs.Turn last = h.get(h.size() - 1);
                me = Attach.label(last.heard);
                said = Talk.display(last.said);
            }
        }
        boolean show = !me.isEmpty() || !said.isEmpty();
        TextView tMe = findViewById(R.id.talkMe), tJ = findViewById(R.id.talkJueves);
        boolean changed = !me.equals(tMe.getText().toString()) || !said.equals(tJ.getText().toString());
        tMe.setText(me);
        tJ.setText(said.isEmpty() && !me.isEmpty() ? "…" : said);
        tMe.setVisibility(me.isEmpty() ? View.GONE : View.VISIBLE);
        findViewById(R.id.talkMeLabel).setVisibility(me.isEmpty() ? View.GONE : View.VISIBLE);
        if (show && (box.getVisibility() != View.VISIBLE || changed)) {
            box.setVisibility(View.VISIBLE);
            box.setAlpha(0f);
            box.setTranslationY(10 * getResources().getDisplayMetrics().density);
            box.animate().alpha(1f).translationY(0f).setDuration(280).start();
        } else if (!show) {
            box.setVisibility(View.GONE);
        }
    }

    private int chatShown;
    /** Chat incógnito: vive solo en la pantalla, no se guarda y Jueves no aprende nada de ti. */
    private boolean incognito;
    private final List<Prefs.Turn> ghost = new ArrayList<>();

    private void refresh() {
        TextView screenTile = findViewById(R.id.tileScreen);
        if (screenTile != null) screenTile.setText(ScreenWatch.on() ? "Dejar de mirar" : "Mi pantalla");
        boolean on = AssistantService.running;
        boolean muted = Mute.on(this);
        findViewById(R.id.muteBar).setVisibility(muted ? View.VISIBLE : View.GONE);
        findViewById(R.id.muteIcon).setActivated(muted);
        ((ImageView) findViewById(R.id.muteIcon)).setImageResource(muted ? R.drawable.ic_speaker : R.drawable.ic_mute);
        ((TextView) findViewById(R.id.muteText)).setText(muted ? "Activar" : "Silenciar");
        findViewById(R.id.btnEnd).setAlpha(on ? 1f : 0.45f);
        long[] space = Cleaner.storage();
        if (space[0] > 0) {
            ((TextView) findViewById(R.id.cleanLine)).setText(Cleaner.storageLine());
            ((CleanerActivity.Bar) findViewById(R.id.cleanMini)).set((float) (space[0] - space[1]) / space[0]);
        }
        planetHint.setActivated(on);
        planetHint.setText(muted ? "Jueves está silenciado"
                : on ? "Jueves activo · toca el planeta para apagarlo" : "Toca el planeta para activar a Jueves");
        planetHint.setTextColor(getColor(on ? R.color.ok : R.color.text));
        status.setText(on ? AssistantService.statusText
                : "O toca Hablar para preguntarle algo ahora.");
        reactor.setActive(on);
        shownMood = -9;   // que vuelva a pintar el estado de arriba
        showMood();

        // Lo que entendió solo se muestra si lo activas en Ajustes. La respuesta no se muestra: la dice.
        StringBuilder log = new StringBuilder();
        if (Prefs.on(this, Prefs.KEY_SHOW_HEARD, false) && !AssistantService.lastHeard.isEmpty()) {
            log.append("Entendí: ").append(AssistantService.lastHeard);
        }
        heard.setText(log);
        heard.setVisibility(View.GONE);
        showTalk(on);
        // Si hablaste por voz con la app abierta en el Chat, la conversación aparece sola.
        if (page == 1 && !incognito && typing == null && !revealing
                && Prefs.get(this, Prefs.KEY_HISTORY, "").hashCode() != chatShown) loadChat();

        boolean overlayOk = Settings.canDrawOverlays(this);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        boolean batteryOk = pm.isIgnoringBatteryOptimizations(getPackageName());
        overlayNote.setVisibility(overlayOk ? View.GONE : View.VISIBLE);
        btnOverlay.setVisibility(overlayOk ? View.GONE : View.VISIBLE);
        batteryNote.setVisibility(batteryOk ? View.GONE : View.VISIBLE);
        btnBattery.setVisibility(batteryOk ? View.GONE : View.VISIBLE);
        cardPerms.setVisibility(overlayOk && batteryOk ? View.GONE : View.VISIBLE);
    }

    // -------------------------------------------------------------------- permisos

    private void askOverlay() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            Aviso.make(this, "Búscalo en Ajustes: Mostrar sobre otras apps", Toast.LENGTH_LONG).show();
        }
    }

    private void askBattery() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception e2) {
                Aviso.make(this, "Búscalo en Ajustes: Batería, sin restricciones", Toast.LENGTH_LONG).show();
            }
        }
    }

    // ------------------------------------------------------------------- ubicación

    private void onUseLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
            return;
        }
        findLocation();
    }

    private void findLocation() {
        locationNote.setText("Buscando tu ubicación...");
        Location last = CommandHandler.lastKnownLocation(this);
        if (last != null) {
            saveLocation(last);
            return;
        }
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                lm.getCurrentLocation(LocationManager.NETWORK_PROVIDER, null, getMainExecutor(), loc -> {
                    if (loc != null) saveLocation(loc);
                    else noLocation();
                });
            } else {
                lm.requestSingleUpdate(LocationManager.NETWORK_PROVIDER, this::saveLocation, Looper.getMainLooper());
            }
        } catch (SecurityException | IllegalArgumentException e) {
            noLocation();
        }
    }

    private void noLocation() {
        locationNote.setText("No pude saber dónde estás. Activa la ubicación del teléfono "
                + "o escribe tu ciudad arriba.");
        if (!reactor.hasForecast()) forecastNote.setText("No pude saber dónde estás. Activa la ubicación del "
                + "teléfono y toca aquí de nuevo.");
    }

    private void saveLocation(Location loc) {
        Prefs.set(this, Prefs.KEY_LAT, String.valueOf(loc.getLatitude()));
        Prefs.set(this, Prefs.KEY_LON, String.valueOf(loc.getLongitude()));
        // Si hay ubicación, la ciudad escrita sobra: se borra para que mande la ubicación.
        etCity.setText("");
        Prefs.set(this, Prefs.KEY_CITY, "");
        Prefs.set(this, Prefs.KEY_PLACE, "tu zona");
        showLocationNote();
        loadForecast();
        // El nombre del lugar se busca aparte porque puede tardar.
        new Thread(() -> {
            String place = null;
            try {
                if (Geocoder.isPresent()) {
                    List<Address> list = new Geocoder(this, new Locale("es"))
                            .getFromLocation(loc.getLatitude(), loc.getLongitude(), 1);
                    if (list != null && !list.isEmpty()) {
                        Address a = list.get(0);
                        place = a.getLocality() != null ? a.getLocality() : a.getSubAdminArea();
                    }
                }
            } catch (Exception ignored) {
            }
            if (place != null && !place.trim().isEmpty()) {
                Prefs.set(this, Prefs.KEY_PLACE, place);
                main.post(this::showLocationNote);
            }
        }).start();
    }

    private void showLocationNote() {
        boolean saved = !Prefs.get(this, Prefs.KEY_LAT, "").isEmpty();
        String place = Prefs.get(this, Prefs.KEY_PLACE, "tu zona");
        locationNote.setText(saved ? "Ubicación guardada: " + place + "." : "");
        locationNote.setVisibility(saved ? View.VISIBLE : View.GONE);
    }

    // --------------------------------------------------------------------- ajustes

    private void savePrefs() {
        Prefs.set(this, Prefs.KEY_GEMINI, etGemini.getText().toString().replaceAll("\\s", ""));
        Prefs.set(this, Prefs.KEY_WAKE, etWake.getText().toString());
        String oldCity = Prefs.get(this, Prefs.KEY_CITY, "");
        Prefs.set(this, Prefs.KEY_CITY, etCity.getText().toString());
        if (!oldCity.trim().equalsIgnoreCase(etCity.getText().toString().trim())) {
            forecastAt = 0;
            loadForecast();
        }
        Prefs.set(this, Prefs.KEY_MUSIC, etMusic.getText().toString());
        Prefs.set(this, Prefs.KEY_MAC, etMac.getText().toString());
        markLanguage();   // con o sin clave de Gemini cambia lo que dice la nota del idioma
        GeminiKeys.load(this);
    }

    /** Ajustes > Inteligencia: suma otra clave de Gemini y la prueba. */
    private void addGeminiKey() {
        EditText et = findViewById(R.id.etGeminiMore);
        final String k = GeminiKeys.clean(et.getText().toString());
        if (k.isEmpty()) {
            showGeminiNote("Pega la clave en el cuadro de arriba y toca Agregar.");
            return;
        }
        if (GeminiKeys.all(this).contains(k)) {
            showGeminiNote("Esa clave ya está guardada.");
            return;
        }
        if (!GeminiKeys.addKey(this, k)) {
            showGeminiNote("Ya tienes " + GeminiKeys.MAX + " claves, el máximo. Borra una para sumar otra.");
            return;
        }
        et.setText("");
        etGemini.setText(Prefs.get(this, Prefs.KEY_GEMINI, ""));
        showKeyRows();
        buildSettingsIndex();
        showGeminiNote("Probando la clave nueva...");
        new Thread(() -> {
            String note;
            try {
                Gemini.testKey(k);
                note = "● Clave agregada y funciona. Ahora tienes " + GeminiKeys.all(this).size() + ".";
            } catch (Gemini.GeminiException e) {
                note = "○ La guardé, pero respondió: " + e.getMessage();
            } catch (Exception e) {
                note = "○ La guardé, pero no pude probarla. Revisa la conexión a internet.";
            }
            final String n = note;
            main.post(() -> showGeminiNote(n));
        }).start();
    }

    /** La lista de claves extra, cada una tapada y con su botón para borrarla. */
    private void showKeyRows() {
        LinearLayout box = findViewById(R.id.geminiKeys);
        if (box == null) return;
        box.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        for (final String k : GeminiKeys.extra(this)) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(Math.round(12 * d), Math.round(6 * d), Math.round(4 * d), Math.round(6 * d));
            row.setBackgroundResource(R.drawable.field);
            TextView t = new TextView(this);
            t.setText(GeminiKeys.mask(k));
            t.setTypeface(Fonts.mono(this));
            t.setTextColor(getColor(R.color.text));
            t.setTextSize(14);
            row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            TextView del = new TextView(this);
            del.setText("Borrar");
            del.setTextColor(getColor(R.color.danger));
            del.setTextSize(14);
            del.setGravity(android.view.Gravity.CENTER);
            del.setPadding(Math.round(14 * d), Math.round(10 * d), Math.round(14 * d), Math.round(10 * d));
            del.setOnClickListener(v -> new JDialog.Builder(this)
                    .setTitle("¿Borro esta clave?")
                    .setMessage(GeminiKeys.mask(k) + " se borra de este teléfono. Las otras siguen funcionando.")
                    .setNegativeButton("No", null)
                    .setPositiveButton("Borrar", (dd, w) -> {
                        GeminiKeys.remove(this, k);
                        showKeyRows();
                        buildSettingsIndex();
                    })
                    .show());
            row.addView(del);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Math.round(6 * d);
            box.addView(row, lp);
        }
    }


    // ------------------------------------------------------------ ajustes: índice y secciones

    private static final int[] SET_SECTIONS = {R.id.secVoice, R.id.secLang, R.id.secWake, R.id.secTalk,
            R.id.secAi, R.id.secPlace, R.id.secApps};
    private int setOpen = -1;   // -1: se ve el índice

    /** Arma el índice de Ajustes: grupos de filas con ícono, nombre, valor actual y flecha. */
    private void buildSettingsIndex() {
        LinearLayout index = findViewById(R.id.setIndex);
        if (index == null) return;
        index.removeAllViews();
        boolean key = !Prefs.get(this, Prefs.KEY_GEMINI, "").trim().isEmpty();
        String wake = Prefs.get(this, Prefs.KEY_WAKE, Prefs.DEF_WAKE).split(",")[0].trim();
        String city = Prefs.get(this, Prefs.KEY_CITY, "").trim();
        boolean access = JuevesAccessibility.isEnabled(this);

        addSetGroup(index, "JUEVES", new Object[][]{
                {R.drawable.ic_speaker, "Personaje y voz", voiceSummary(), 0},
                {R.drawable.ic_translate, "Idioma", Lang.chosen(this).own, 1},
                {R.drawable.ic_mic, "Cómo lo llamas", wake.isEmpty() ? "oye jueves" : "«" + wake + "»", 2},
        });
        addSetGroup(index, "CONVERSACIÓN", new Object[][]{
                {R.drawable.ic_tab_chat, "Conversación y sonidos", Prefs.on(this, "sounds", true) ? "Con sonidos" : "Sin sonidos", 3},
                {R.drawable.ic_star, "Inteligencia", key ? (GeminiKeys.all(this).size() > 1 ? GeminiKeys.all(this).size() + " claves de Gemini" : "Gemini conectado") : (Groq.hasKey() ? "Solo Groq" : "Sin clave"), 4},
        });
        addSetGroup(index, "TU TELÉFONO", new Object[][]{
                {R.drawable.ic_pin, "Ciudad y música", city.isEmpty() ? "Por ubicación" : city, 5},
                {R.drawable.ic_tab_tools, "Manejar apps", access ? "Activado" : "Desactivado", 6},
        });
        // Jueves en el PC: emparejar con el código que muestra el PC
        index.addView(setLabel("TU PC"));
        LinearLayout pcBox = setBox();
        View pcRow = setRow(R.drawable.ic_pc, "Jueves en el PC", PcLink.summary(this), true);
        pcRow.setOnClickListener(v -> {
            press(v);
            PcLink.dialog(this, this::buildSettingsIndex);
        });
        pcBox.addView(pcRow);
        index.addView(pcBox);

        index.addView(setLabel("JUEVES VE"));
        LinearLayout seeBox = setBox();
        int rooms = HomeMap.list(this).size();
        View homeRow = setRow(R.drawable.ic_tour, "Lo que vi de tu casa",
                rooms == 0 ? "Nada todavía. Haz un recorrido desde el Panel" : rooms + (rooms == 1 ? " pieza guardada, solo en este teléfono" : " piezas guardadas, solo en este teléfono"), true);
        homeRow.setOnClickListener(v -> {
            press(v);
            if (HomeMap.list(this).isEmpty()) {
                LookActivity.open(this, true);
                return;
            }
            new JDialog.Builder(this)
                    .setTitle("Lo que vi de tu casa")
                    .setIcon(R.drawable.ic_tour)
                    .setMessage(HomeMap.summary(this) + "\n\nSolo guardo el texto (qué pieza es y qué hay), nunca las fotos.")
                    .setPositiveButton("Seguir el recorrido", (d, w) -> LookActivity.open(this, true))
                    .setNeutralButton("Olvidar todo", (d, w) -> {
                        HomeMap.clear(this);
                        buildSettingsIndex();
                        Aviso.make(this, "Olvidé el recorrido de tu casa", Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton("Cerrar", null)
                    .show();
        });
        seeBox.addView(homeRow);
        index.addView(seeBox);
        if (CrashLog.has(this)) {
            index.addView(setLabel("AYUDA"));
            LinearLayout box = setBox();
            View row = setRow(R.drawable.ic_help, "Hubo un error", "Toca para copiar qué pasó", true);
            row.setOnClickListener(v -> new JDialog.Builder(this)
                    .setTitle("Hubo un error")
                    .setMessage("Guardé qué pasó, solo en este teléfono. Cópialo y pégaselo a Claude en el chat de Jueves para que lo arregle.")
                    .setPositiveButton("Copiar", (d, w) -> {
                        android.content.ClipboardManager cb = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        if (cb != null) cb.setPrimaryClip(android.content.ClipData.newPlainText("Error de Jueves", CrashLog.read(this)));
                        Aviso.make(this, "Copiado", Toast.LENGTH_SHORT).show();
                    })
                    .setNeutralButton("Borrarlo", (d, w) -> {
                        CrashLog.clear(this);
                        buildSettingsIndex();
                    })
                    .setNegativeButton("Cerrar", null)
                    .show());
            box.addView(row);
            index.addView(box);
        }
    }

    private TextView setLabel(String text) {
        TextView l = new TextView(this);
        l.setText(text);
        l.setTextColor(0xFF7E96A3);
        l.setTextSize(13);
        l.setLetterSpacing(0.06f);
        l.setTypeface(Fonts.medium(this));
        l.setPadding(dp(6), dp(22), 0, dp(8));
        return l;
    }

    private LinearLayout setBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.set_box);
        box.setClipToOutline(true);
        return box;
    }

    private void addSetGroup(LinearLayout index, String label, Object[][] rows) {
        index.addView(setLabel(label));
        LinearLayout box = setBox();
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) box.addView(setDivider());
            final int sec = (Integer) rows[i][3];
            View row = setRow((Integer) rows[i][0], (String) rows[i][1], (String) rows[i][2], true);
            row.setOnClickListener(v -> {
                press(v);
                openSettingsSection(sec, true);
            });
            box.addView(row);
        }
        index.addView(box);
    }

    private View setDivider() {
        View line = new View(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.8f)));
        lp.leftMargin = dp(64);
        line.setLayoutParams(lp);
        line.setBackgroundColor(0xFF0F3640);
        return line;
    }

    /** Una fila: círculo con ícono, título y valor; a la derecha la flecha (o nada si es interruptor). */
    private LinearLayout setRow(int icon, String title, String value, boolean chevron) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        row.setMinimumHeight(dp(64));
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        row.setForeground(getDrawable(tv.resourceId));

        android.widget.ImageView ic = new android.widget.ImageView(this);
        ic.setImageResource(icon);
        ic.setBackgroundResource(R.drawable.set_icon);
        ic.setImageTintList(android.content.res.ColorStateList.valueOf(0xFF27DDEE));
        ic.setPadding(dp(8), dp(8), dp(8), dp(8));
        row.addView(ic, new LinearLayout.LayoutParams(dp(38), dp(38)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1f);
        tp.leftMargin = dp(12);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(0xFFE6F4F7);
        t.setTextSize(15.5f);
        t.setTypeface(Fonts.medium(this));
        texts.addView(t);
        if (value != null && !value.isEmpty()) {
            TextView v = new TextView(this);
            v.setText(value);
            v.setTextColor(0xFF7E96A3);
            v.setTextSize(13);
            v.setMaxLines(2);
            v.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(v);
        }
        row.addView(texts, tp);

        if (chevron) {
            android.widget.ImageView ch = new android.widget.ImageView(this);
            ch.setImageResource(R.drawable.ic_chevron);
            ch.setImageTintList(android.content.res.ColorStateList.valueOf(0xFF52646F));
            row.addView(ch, new LinearLayout.LayoutParams(dp(18), dp(18)));
        }
        return row;
    }

    private static final String[][] SET_NAMES = {
            {"Personaje y voz", "Elige cómo se ve y cómo suena"},
            {"Idioma", "En qué idioma te habla"},
            {"Cómo lo llamas", "Las frases que lo despiertan"},
            {"Conversación y sonidos", "Cómo te habla y qué te muestra"},
            {"Inteligencia", "Claves de Gemini y Groq, y su memoria"},
            {"Ciudad y música", "Para el clima, la música y encender tu computador"},
            {"Manejar apps", "Que toque y escriba por ti, siempre preguntando"},
    };

    /** Abre una sección (o vuelve al índice con -1), con un deslizamiento suave. */
    private void openSettingsSection(int sec, boolean animate) {
        View index = findViewById(R.id.setIndex);
        if (index == null) return;
        if (sec < 0 && setOpen >= 0) {
            savePrefs();
        }
        setOpen = sec;
        if (sec < 0) buildSettingsIndex();
        index.setVisibility(sec < 0 ? View.VISIBLE : View.GONE);
        findViewById(R.id.setFoot).setVisibility(sec < 0 ? View.VISIBLE : View.GONE);
        for (int i = 0; i < SET_SECTIONS.length; i++)
            findViewById(SET_SECTIONS[i]).setVisibility(i == sec ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.setTitle)).setText(sec < 0 ? "Ajustes" : SET_NAMES[sec][0]);
        ((TextView) findViewById(R.id.setSub)).setText(sec < 0 ? "Cómo es, cómo te habla y qué puede hacer" : SET_NAMES[sec][1]);
        findViewById(R.id.setBack).setVisibility(sec < 0 ? View.GONE : View.VISIBLE);
        if (sec == 6) refreshAccess();
        if (sec == 0) {
            buildNeuralVoices();
            buildGeminiVoices();
        }
        View shown = sec < 0 ? index : findViewById(SET_SECTIONS[sec]);
        if (animate) {
            ((ScrollView) findViewById(R.id.scroll)).scrollTo(0, 0);
            shown.setAlpha(0f);
            shown.setTranslationX(dp(sec < 0 ? -24 : 24));
            shown.animate().alpha(1f).translationX(0f).setDuration(260)
                    .setInterpolator(new DecelerateInterpolator(2f)).start();
        }
    }

    private void setupSettingsNav() {
        findViewById(R.id.setBack).setOnClickListener(v -> openSettingsSection(-1, true));
        openSettingsSection(-1, false);
    }

    // ------------------------------------------------------------ chat

    private void setupChat() {
        chatList = findViewById(R.id.chatList);
        etChatSearch = findViewById(R.id.etChatSearch);
        etChatSearch.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence a, int b, int c, int d) {
            }

            @Override
            public void onTextChanged(CharSequence a, int b, int c, int d) {
            }

            @Override
            public void afterTextChanged(android.text.Editable e) {
                main.removeCallbacks(searchChat);
                main.postDelayed(searchChat, 250);
            }
        });
        etChat = findViewById(R.id.etChat);
        // La flechita para volver a lo último aparece cuando subes a leer mensajes anteriores.
        ScrollView chatSv = findViewById(R.id.chatScroll);
        View down = findViewById(R.id.btnChatDown);
        chatSv.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            View body = chatSv.getChildAt(0);
            boolean far = body != null && body.getHeight() - (y + chatSv.getHeight()) > dp(320);
            if (far == (down.getVisibility() == View.VISIBLE)) return;
            down.animate().cancel();
            if (far) {
                down.setVisibility(View.VISIBLE);
                down.setAlpha(0f);
                down.setTranslationY(dp(10));
                down.animate().alpha(1f).translationY(0f).setDuration(180).start();
            } else {
                down.animate().alpha(0f).translationY(dp(10)).setDuration(150)
                        .withEndAction(() -> down.setVisibility(View.GONE)).start();
            }
        });
        down.setOnClickListener(v -> {
            press(v);
            View body = chatSv.getChildAt(0);
            if (body != null) chatSv.smoothScrollTo(0, body.getHeight());
        });
        findViewById(R.id.btnSend).setOnClickListener(v -> {
            if (chatBusy()) stopChat();
            else sendChat();
        });
        etChat.setOnEditorActionListener((v, action, e) -> {
            sendChat();
            return true;
        });
        // Enviar se ve apagado mientras no hay nada escrito (y siempre encendido si sirve para Detener).
        etChat.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence a, int b, int c, int d) {
            }

            @Override
            public void onTextChanged(CharSequence a, int b, int c, int d) {
            }

            @Override
            public void afterTextChanged(android.text.Editable e) {
                dimSend();
            }
        });
        dimSend();
        findViewById(R.id.btnMic).setOnClickListener(v -> {
            press(v);
            dictate();
        });
        LinearLayout chips = findViewById(R.id.chatChips);
        for (String idea : CHAT_IDEAS) {
            TextView chip = (TextView) getLayoutInflater().inflate(R.layout.chip_need, chips, false);
            chip.setText(idea);
            chip.setOnClickListener(v -> {
                press(v);
                etChat.setText(idea);
                sendChat();
            });
            chips.addView(chip);
        }
        findViewById(R.id.btnChats).setOnClickListener(v -> {
            press(v);
            showChats(findViewById(R.id.chatsPanel).getVisibility() != View.VISIBLE);
        });
        findViewById(R.id.btnGhost).setOnClickListener(v -> {
            press(v);
            if (typing != null || revealing) return;
            setIncognito(!incognito);
            Sounds.play(this, Sounds.PICK);
            showChats(false);
            loadChat();
            etChat.requestFocus();
        });
        View.OnClickListener fresh = v -> {
            press(v);
            if (typing != null || revealing) return;
            setIncognito(false);
            Chats.startNew(this);
            Gemini.forget();
            Sounds.play(this, Sounds.PICK);
            showChats(false);
            loadChat();
            etChat.requestFocus();
        };
        findViewById(R.id.btnNewChat).setOnClickListener(fresh);
        findViewById(R.id.btnNewChat2).setOnClickListener(fresh);
        findViewById(R.id.btnIdeas).setOnClickListener(v -> {
            press(v);
            View box = findViewById(R.id.chatChipsBox);
            if (box.getVisibility() == View.VISIBLE) toggleIdeas(false);
            else showAttachSheet();
        });
    }

    @Override
    public void onBackPressed() {
        View panel = findViewById(R.id.chatsPanel);
        if (panel != null && panel.getVisibility() == View.VISIBLE) {
            showChats(false);   // atrás cierra el menú de conversaciones
            return;
        }
        if (page == 3 && setOpen >= 0) {
            openSettingsSection(-1, true);   // atrás vuelve al índice de Ajustes
            return;
        }
        if (page >= TABS.length) {
            showPage(lastTab, true);   // desde Ajustes o Ayuda, atrás vuelve a la pestaña de antes
            return;
        }
        super.onBackPressed();
    }

    /** Prende o apaga el chat incógnito. Al salir, lo que se habló ahí se borra. */
    private void setIncognito(boolean on) {
        if (on != incognito) Gemini.forget();
        incognito = on;
        // Lo que adjuntaste en incógnito se borra del teléfono al salir.
        for (Prefs.Turn t : ghost) for (Attach.Item it : Attach.items(t.heard)) new java.io.File(it.path).delete();
        ghost.clear();
        if (tester != null) tester.setIncognito(on);
        ImageButton b = findViewById(R.id.btnGhost);
        if (b != null) {
            b.setActivated(on);
            b.setColorFilter(getColor(on ? R.color.accent : R.color.text));
        }
        View pill = findViewById(R.id.chatTitle);
        if (pill != null) pill.setBackgroundResource(on ? R.drawable.chat_pill_ghost : R.drawable.chat_pill);
        etChat.setHint(on ? "Escribe en incógnito" : "Escríbele a Jueves");
        renderTray();
    }

    /** El menú de conversaciones tapa el chat, como un cajón; se cierra con el mismo botón. */
    private void showChats(boolean open) {
        View panel = findViewById(R.id.chatsPanel);
        if (panel == null) return;
        panel.setVisibility(open ? View.VISIBLE : View.GONE);
        findViewById(R.id.chatsScroll).setVisibility(open ? View.VISIBLE : View.GONE);
        findViewById(R.id.chatScrollBox).setVisibility(open ? View.GONE : View.VISIBLE);
        findViewById(R.id.chatComposer).setVisibility(open ? View.GONE : View.VISIBLE);
        if (open) {
            findViewById(R.id.chatChipsBox).setVisibility(View.GONE);
            findViewById(R.id.btnIdeas).setActivated(false);
            hideKeyboard();
        }
        findViewById(R.id.btnChats).setActivated(open);
        if (open) {
            panel.setAlpha(0f);
            panel.setTranslationX(-dp(30));
            panel.animate().alpha(1f).translationX(0f).setDuration(220).start();
            refreshChats();
        }
    }

    /** "Buenas tardes, Said" con los ojos del personaje, cuando la conversación está vacía. */
    private void showEmpty(boolean empty) {
        View box = findViewById(R.id.chatEmpty);
        if (box == null) return;
        box.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (!empty) return;
        EyesView hero = findViewById(R.id.chatHeroEyes);
        if (hero != null) hero.setCharacter(Characters.ALL[Characters.current(this)]);
        if (incognito) {
            ((TextView) findViewById(R.id.chatHello)).setText("Chat incógnito");
            ((TextView) findViewById(R.id.chatHelloSub)).setText("Esta conversación no se guarda, no aparece en tus "
                    + "conversaciones y Jueves no aprende ni usa nada de ti aquí. Se borra al salir.");
            return;
        }
        Memory.Fact name = Memory.find(this, "Nombre");
        String hello = greeting() + (name != null && name.value != null && !name.value.isEmpty() ? ", " + name.value : "");
        ((TextView) findViewById(R.id.chatHello)).setText(hello);
        boolean others = !Chats.entries(this).isEmpty();
        ((TextView) findViewById(R.id.chatHelloSub)).setText(others
                ? "Me acuerdo de lo que sé de ti, así que partimos de ahí. ¿Qué hacemos?"
                : "Pregúntame lo que quieras o pídeme algo, como «hazme un PDF sobre los dinosaurios».");
        EyesView eyes = findViewById(R.id.chatHeroEyes);
        if (eyes != null) eyes.setCharacter(Characters.ALL[Characters.current(this)]);
    }

    /** La lista de conversaciones: tocar abre, el tachito borra (pregunta antes). */
    private void refreshChats() {
        LinearLayout box = findViewById(R.id.chatsList);
        if (box == null) return;
        box.removeAllViews();
        List<Chats.Chat> all = Chats.find(this, etChatSearch.getText().toString());
        if (all.isEmpty()) {
            TextView none = new TextView(this);
            none.setText("No encontré esa palabra en tus conversaciones.");
            none.setTextColor(getColor(R.color.muted));
            none.setTextSize(13);
            none.setPadding(dp(4), dp(8), dp(4), dp(8));
            box.addView(none);
            return;
        }
        for (Chats.Chat ch : all) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(R.drawable.chat_row);
            row.setActivated(ch.active);
            row.setPadding(dp(12), dp(8), dp(4), dp(8));
            LinearLayout words = new LinearLayout(this);
            words.setOrientation(LinearLayout.VERTICAL);
            TextView t = new TextView(this);
            t.setText(ch.title);
            t.setTextSize(14.5f);
            t.setTypeface(Fonts.medium(this));
            t.setTextColor(getColor(R.color.text));
            t.setMaxLines(1);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            words.addView(t);
            TextView d = new TextView(this);
            d.setText(ch.active ? "Abierta ahora" : dayLabel(ch.time));
            d.setTextSize(12);
            d.setTextColor(getColor(ch.active ? R.color.accent : R.color.muted));
            words.addView(d);
            row.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            android.widget.ImageButton del = new android.widget.ImageButton(this);
            del.setImageResource(R.drawable.ic_trash);
            del.setImageTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.muted)));
            del.setBackgroundResource(R.drawable.btn_icon);
            del.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            del.setPadding(dp(9), dp(9), dp(9), dp(9));
            del.setContentDescription("Borrar esta conversación");
            del.setOnClickListener(v -> new JDialog.Builder(this)
                    .setTitle("¿Borro esta conversación?")
                    .setMessage("«" + ch.title + "» se borra para siempre. Lo que Jueves sabe de ti no se borra.")
                    .setNegativeButton("No", null)
                    .setPositiveButton("Sí, borrar", (dd, w) -> {
                        if (typing != null || revealing) stopChat();   // la respuesta pendiente no cae en otra conversación
                        setIncognito(false);
                        Chats.delete(this, ch.id);
                        Gemini.forget();
                        loadChat();
                        refreshChats();
                    })
                    .show());
            row.addView(del, new LinearLayout.LayoutParams(dp(38), dp(38)));
            row.setOnClickListener(v -> {
                if (typing != null || revealing) return;
                press(v);
                setIncognito(false);
                if (!ch.active) {
                    Chats.open(this, ch.id);
                    Gemini.forget();
                    Sounds.play(this, Sounds.PICK);
                }
                showChats(false);
                loadChat();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(2);
            box.addView(row, lp);
        }
    }

    private EditText etChatSearch;
    private final Runnable searchChat = this::refreshChats;

    private static final String[] CHAT_IDEAS = {
            "¿Qué hora es?", "Dime el clima", "Farmacia cerca", "Dato curioso", "Dime las noticias",
            "Cuéntame un chiste", "¿Tembló hoy?", "¿Qué sabes de mí?", "Prende la luz",
            "Hazme un código en Python que adivine un número", "Dibuja un gato astronauta",
    };
    private static final int REQ_DICTATE = 77;

    /** Dictar en el chat con el reconocedor de voz del teléfono. */
    private void dictate() {
        Intent i = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, Lang.recognizerTag(this))
                .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, Lang.active(this).listening);
        try {
            startActivityForResult(i, REQ_DICTATE);
        } catch (Exception e) {
            Aviso.make(this, "Este teléfono no tiene dictado. Usa el teclado o di «oye jueves».",
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == ScreenWatch.REQ) {
            if (ScreenWatch.onResult(this, resultCode, data)) {
                if (!AssistantService.running && !Mute.on(this)) startAssistant();
                Aviso.make(this, Narrator.wanted(this)
                        ? "Estoy mirando tu pantalla. Abre tu juego: voy comentando solo"
                        : "Estoy mirando tu pantalla. Abre tu juego y di «oye jueves»", Toast.LENGTH_LONG).show();
                main.postDelayed(() -> moveTaskToBack(true), 900);
            } else {
                Aviso.make(this, "Sin ese permiso no puedo ver tu pantalla", Toast.LENGTH_LONG).show();
            }
            refresh();
            return;
        }
        if ((requestCode == REQ_MEDIA || requestCode == REQ_FILES) && resultCode == RESULT_OK && data != null) {
            List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            if (!uris.isEmpty()) {
                if (page != 1) showPage(1, false);
                addToTray(uris);
            }
            return;
        }
        if (requestCode != REQ_DICTATE || resultCode != RESULT_OK || data == null) return;
        ArrayList<String> said = data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
        if (said == null || said.isEmpty()) return;
        etChat.setText(said.get(0));
        chatByVoice = true;   // lo dijiste hablando: te contesta hablando
        sendChat();
    }

    /** Los tres puntitos de "escribiendo" mientras Jueves piensa. */
    private final Runnable dots = new Runnable() {
        int step;

        @Override
        public void run() {
            if (typing == null || !typingDots) return;
            // Si tarda, dice en qué está (sobre todo al crear un documento o una imagen).
            String f = dotsSince > 0 && System.currentTimeMillis() - dotsSince > 2500 && waitLabel != null ? waitLabel : "";
            if (!f.contentEquals(typing.getText())) typing.setText(f);
            main.postDelayed(this, 400);
        }
    };
    private boolean typingDots;
    private long dotsSince;
    private String waitLabel;

    /** Qué decir mientras espera, según lo que pediste. */
    static String waitLabel(String asked) {
        String p = Places.plain(asked);
        if (p.matches(".*\\b(pdf|word|documento|informe|trabajo|resumen|guia|carta)\\b.*") && p.matches(".*\\b(haz|hazme|crea|creame|escribe|escribeme|arma|armame|genera|pasa|pasalo|pasame)\\b.*"))
            return "pensando bien tu documento";
        if (p.matches(".*\\b(dibuja|dibujame|imagen|logo|fondo de pantalla|ilustracion|sticker)\\b.*"))
            return "dibujando";
        return "pensando";
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** La respuesta aparece de a poco, como si la escribiera (rápido, para no aburrir). */
    private void typeOut(TextView b, CharSequence text, Runnable done) {
        final int total = text.length();
        final String plain = text.toString();
        // Nunca más de ~1,2 segundos escribiendo, aunque la respuesta sea larga.
        final int stepChars = Math.max(3, total / 36);
        final int[] shown = {0};
        final int gen = chatGen;
        final boolean[] finished = {false};
        b.setText("");
        Runnable r = new Runnable() {
            @Override
            public void run() {
                if (gen != chatGen || finished[0]) return;
                int next = Math.min(total, shown[0] + stepChars);
                // corta en un espacio para que las palabras no aparezcan a medias
                if (next < total) {
                    int sp = plain.indexOf(' ', next);
                    if (sp > 0 && sp - next < 12) next = sp;
                }
                shown[0] = next;
                b.setText(text.subSequence(0, shown[0]));
                followTyping();
                if (shown[0] < total) main.postDelayed(this, 33);
                else {
                    finished[0] = true;
                    if (done != null) done.run();
                }
            }
        };
        skipTyping = () -> {
            if (finished[0] || gen != chatGen) return;
            finished[0] = true;
            main.removeCallbacks(r);
            b.setText(text);
            followTyping();
            if (done != null) done.run();
        };
        main.post(r);
    }

    /** Muestra de una la respuesta que se está escribiendo (al tocar el chat o el botón de parar). */
    private Runnable skipTyping;

    /** Una vuelta de la conversación: su hora (para guardar el sticker) y la burbuja que lo lleva. */
    private static final class TurnRef {
        final long time;
        String react;
        FrameLayout last;

        TurnRef(long time, String react) {
            this.time = time;
            this.react = react == null ? "" : react;
        }
    }

    /** Lo que sabe cada burbuja para el menú de stickers y copiar. */
    private static final class Msg {
        final String copy;
        final TurnRef turn;
        final boolean jueves;

        Msg(String copy, TurnRef turn, boolean jueves) {
            this.copy = copy;
            this.turn = turn;
            this.jueves = jueves;
        }
    }

    /** Muestra el historial (voz y texto), lo más viejo arriba, con la fecha y lo que buscas. */
    private void loadChat() {
        chatGen++;
        revealing = false;
        typingDots = false;
        main.removeCallbacks(dots);
        main.removeCallbacks(chatWatchdog);
        chatList.removeAllViews();
        typing = null;
        showSendState();
        String raw = Prefs.get(this, Prefs.KEY_HISTORY, "");
        chatShown = raw.hashCode();
        List<Prefs.Turn> all = incognito ? new ArrayList<>(ghost) : Prefs.parseHistory(raw);
        String find = "";   // la búsqueda ahora es en la lista de conversaciones
        TextView sub = findViewById(R.id.chatSub);
        if (sub != null) sub.setText(incognito ? "Incógnito" : all.isEmpty() ? "Jueves" : Chats.titleOf(raw));
        View chipsBox = findViewById(R.id.chatChipsBox);
        if (chipsBox != null) chipsBox.setVisibility(all.isEmpty() ? View.VISIBLE : View.GONE);
        View ideas = findViewById(R.id.btnIdeas);
        if (ideas != null) ideas.setActivated(false);
        showEmpty(all.isEmpty());
        if (all.isEmpty()) return;
        String lastDay = "";
        int shown = 0;
        long prev = 0;
        // Una conversación muy larga se abre con lo último; lo anterior aparece al tocar «Ver anteriores».
        int skip = showAllChat ? 0 : Math.max(0, all.size() - 40);
        if (skip > 0) olderButton(skip);
        List<String[]> files = Creator.recent(this);
        bulkRows = true;
        int index = 0;
        for (Prefs.Turn turn : all) {
            if (index++ < skip) {
                prev = turn.time;
                continue;
            }
            long from = prev;
            prev = turn.time;
            if (!find.isEmpty() && !TextTools.norm(Attach.label(turn.heard) + " " + Talk.plain(turn.said)).contains(find)) continue;
            String day = dayLabel(turn.time);
            if (!day.equals(lastDay)) {
                dateDivider(day);
                lastDay = day;
            }
            TurnRef ref = new TurnRef(turn.time, turn.react);
            FrameLayout mine = showMine(Attach.text(turn.heard), Attach.items(turn.heard));
            if (turn.voice && mine.getChildAt(0) instanceof TextView) {
                ((TextView) mine.getChildAt(0)).setCompoundDrawablesRelativeWithIntrinsicBounds(micTag(), null, null, null);
            }
            setChip(mine, Talk.react(turn.said), false);
            int i = 0;
            for (String part : Talk.parts(turn.said)) ref.last = juevesBubble(part, ref, i++ == 0 ? 8 : 3, false);
            if (ref.last != null) setChip(ref.last, ref.react, false);
            if (find.isEmpty() && turn.time > 0) for (String[] f : Creator.between(files, from, turn.time + 5000)) fileCard(f);
            shown++;
        }
        bulkRows = false;
        showAllChat = false;
        // Al abrir, salta al final sin animación (antes se deslizaba por todo el historial).
        ScrollView sv = findViewById(R.id.chatScroll);
        if (sv != null) sv.post(() -> sv.scrollTo(0, sv.getChildAt(0).getHeight()));
    }

    private boolean bulkRows, showAllChat;

    /** «Ver N mensajes anteriores», arriba de una conversación larga. */
    private void olderButton(int hidden) {
        TextView b = new TextView(this);
        b.setText("Ver " + hidden + (hidden == 1 ? " mensaje anterior" : " mensajes anteriores"));
        b.setTextSize(13);
        b.setTextColor(getColor(R.color.accent));
        b.setTypeface(Fonts.medium(this));
        b.setBackgroundResource(R.drawable.day_pill);
        b.setPadding(dp(14), dp(7), dp(14), dp(7));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        lp.topMargin = dp(10);
        b.setOnClickListener(v -> {
            if (chatBusy()) return;
            press(v);
            ScrollView sv = findViewById(R.id.chatScroll);
            showAllChat = true;
            loadChat();
            if (sv != null) sv.post(() -> sv.scrollTo(0, 0));
        });
        chatList.addView(b, lp);
    }

    private android.graphics.drawable.Drawable micTag() {
        android.graphics.drawable.Drawable d = getDrawable(R.drawable.ic_mic).mutate();
        int px = dp(14);
        d.setBounds(0, 0, px, px);
        d.setTint(getColor(R.color.accent));
        android.graphics.drawable.InsetDrawable in = new android.graphics.drawable.InsetDrawable(d, 0, 0, px / 2, 0);
        in.setBounds(0, 0, px + px / 2, px);
        return in;
    }

    /** "Hoy", "Ayer", "lunes 7 de diciembre"; las conversaciones antiguas no tienen fecha. */
    private static String dayLabel(long time) {
        if (time <= 0) return "Antes";
        java.util.Calendar c = java.util.Calendar.getInstance();
        java.util.Calendar t = java.util.Calendar.getInstance();
        t.setTimeInMillis(time);
        int today = c.get(java.util.Calendar.YEAR) * 400 + c.get(java.util.Calendar.DAY_OF_YEAR);
        int that = t.get(java.util.Calendar.YEAR) * 400 + t.get(java.util.Calendar.DAY_OF_YEAR);
        if (today == that) return "Hoy";
        if (today - that == 1) return "Ayer";
        return new java.text.SimpleDateFormat("EEEE d 'de' MMMM", TextTools.ES).format(t.getTime());
    }

    private void dateDivider(String text) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(11);
        v.setAllCaps(true);
        v.setLetterSpacing(0.12f);
        v.setTypeface(Fonts.mono(this));
        v.setTextColor(getColor(R.color.muted));
        v.setBackgroundResource(R.drawable.day_pill);
        v.setPadding(dp(10), dp(4), dp(10), dp(4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        lp.topMargin = dp(16);
        lp.bottomMargin = dp(2);
        chatList.addView(v, lp);
    }

    private TextView bubbleText(String text, boolean mine) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(15);
        b.setLineSpacing(0, 1.15f);
        b.setTextColor(getColor(R.color.text));
        // Como en las apps de IA: tu mensaje en burbuja; lo de Jueves, texto limpio a todo lo ancho.
        int w = getResources().getDisplayMetrics().widthPixels;
        if (mine) {
            b.setBackgroundResource(R.drawable.bubble_me);
            b.setPadding(dp(16), dp(11), dp(16), dp(11));
            b.setMaxWidth((int) (w * 0.76f));
            b.setTextColor(0xFFEAF2F5);
        } else {
            b.setText(pretty(text));
            b.setBackgroundResource(R.drawable.bubble_jueves);
            b.setPadding(dp(16), dp(12), dp(16), dp(12));
            b.setMaxWidth((int) (w * 0.84f));
            b.setTextSize(15.5f);
            b.setLineSpacing(0, 1.25f);
        }
        return b;
    }


    private static final java.util.regex.Pattern NUMBERED = java.util.regex.Pattern.compile("^\\s*(\\d{1,2})[.)]\\s+(.*)");

    /** Lo de Jueves se lee mejor: las listas con viñetas y sangría, y los títulos cortos en negrita. */
    private CharSequence pretty(String text) {
        if (text == null) return "";
        android.text.SpannableStringBuilder out = new android.text.SpannableStringBuilder();
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int start = out.length();
            java.util.regex.Matcher num = NUMBERED.matcher(line);
            if (line.matches("^\\s*- .*")) {
                out.append(line.replaceFirst("^\\s*- ", ""));
                out.setSpan(android.os.Build.VERSION.SDK_INT >= 28
                                ? new android.text.style.BulletSpan(dp(10), getColor(R.color.accent), dp(2.5f))
                                : new android.text.style.BulletSpan(dp(10), getColor(R.color.accent)),
                        start, out.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (num.matches()) {
                String n = num.group(1) + ".  ";
                out.append(n).append(num.group(2));
                out.setSpan(new android.text.style.ForegroundColorSpan(getColor(R.color.accent)),
                        start, start + n.length() - 2, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new android.text.style.LeadingMarginSpan.Standard(0, dp(18)),
                        start, out.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                out.append(line);
                // Una línea corta que termina en «:» es un título: en negrita.
                String tr = line.trim();
                if (tr.endsWith(":") && tr.length() > 2 && tr.length() < 48 && !tr.contains("http"))
                    out.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                            start, out.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (i < lines.length - 1) out.append('\n');
        }
        return out;
    }

    /** Pone una burbuja en su fila; la fila deja lugar para el sticker en la esquina. */
    private FrameLayout row(View b, boolean mine, int top, Msg m) {
        FrameLayout row = new FrameLayout(this);
        row.setTag(m);
        row.setClipChildren(false);
        row.addView(b, new FrameLayout.LayoutParams(b.getLayoutParams() != null
                ? b.getLayoutParams().width : ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = mine ? android.view.Gravity.END : android.view.Gravity.START;
        lp.topMargin = dp(top);
        chatList.addView(row, lp);
        if (!bulkRows) {   // al abrir una conversación no se anima cada mensaje (eso la ponía lenta)
            row.setAlpha(0f);
            row.setTranslationY(dp(10));
            row.setScaleX(0.98f);
            row.setScaleY(0.98f);
            row.setPivotX(mine ? dp(300) : 0);
            row.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(240)
                    .setInterpolator(new DecelerateInterpolator(2f)).start();
        }
        if (m != null) longPress(b, row, m);
        // Bajo cada respuesta de Jueves, «Copiar» a la vista, como en las apps de IA.
        if (m != null && m.jueves && m.copy != null && !m.copy.trim().isEmpty()) {
            TextView copy = new TextView(this);
            copy.setTag("copy");
            copy.setText("Copiar");
            copy.setTextSize(12.5f);
            copy.setTextColor(getColor(R.color.muted));
            copy.setGravity(android.view.Gravity.CENTER_VERTICAL);
            android.graphics.drawable.Drawable ic = getDrawable(R.drawable.ic_copy);
            if (ic != null) {
                ic = ic.mutate();
                ic.setBounds(0, 0, dp(14), dp(14));
                ic.setTint(getColor(R.color.muted));
                copy.setCompoundDrawablesRelative(ic, null, null, null);
                copy.setCompoundDrawablePadding(dp(6));
            }
            copy.setPadding(dp(8), dp(4), dp(10), dp(4));
            copy.setContentDescription("Copiar la respuesta");
            // Un mensaje en varias burbujas lleva «Copiar» solo bajo la última.
            String full = m.copy;
            if (lastCopy != null && lastCopyTurn == m.turn && lastCopy.getParent() instanceof FrameLayout) {
                full = lastCopyText + "\n\n" + m.copy;
                FrameLayout prev = (FrameLayout) lastCopy.getParent();
                prev.removeView(lastCopy);
                View pb = prev.getChildAt(0);
                FrameLayout.LayoutParams pl = (FrameLayout.LayoutParams) pb.getLayoutParams();
                if (prev.findViewWithTag("chip") == null) pl.bottomMargin = 0;
                pb.setLayoutParams(pl);
            }
            lastCopy = copy;
            lastCopyTurn = m.turn;
            lastCopyText = full;
            final String all = full;
            copy.setOnClickListener(v -> {
                copyText(all, false);
                copy.setText("Copiado");
                main.postDelayed(() -> copy.setText("Copiar"), 1400);
            });
            FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(26));
            cl.gravity = android.view.Gravity.BOTTOM | android.view.Gravity.START;
            row.addView(copy, cl);
            FrameLayout.LayoutParams bl = (FrameLayout.LayoutParams) b.getLayoutParams();
            bl.bottomMargin = dp(28);
            b.setLayoutParams(bl);
        }
        return row;
    }

    /** Tu burbuja (o el saludo de Jueves). */
    private FrameLayout bubble(String text, boolean mine) {
        TextView b = bubbleText(text, mine);
        return row(b, mine, 8, new Msg(text, new TurnRef(0, ""), !mine));
    }

    /** Un mensaje de Jueves: texto, o texto con bloques de código. */
    private FrameLayout juevesBubble(String part, TurnRef turn, int top, boolean typing) {
        List<String[]> segs = Talk.segments(part);
        View b;
        if (segs.size() <= 1 && (segs.isEmpty() || segs.get(0)[0].equals("t"))) {
            b = bubbleText(segs.isEmpty() ? part : segs.get(0)[1], false);
        } else {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setBackgroundResource(R.drawable.bubble_jueves);
            box.setPadding(dp(12), dp(12), dp(12), dp(12));
            box.setLayoutParams(new ViewGroup.LayoutParams(
                    (int) (getResources().getDisplayMetrics().widthPixels * 0.86f), ViewGroup.LayoutParams.WRAP_CONTENT));
            for (String[] s : segs) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = box.getChildCount() == 0 ? 0 : dp(8);
                if (s[0].equals("c")) {
                    box.addView(codeBox(s[1], s[2]), lp);
                } else {
                    TextView t = new TextView(this);
                    t.setText(pretty(s[1]));
                    t.setTextSize(15);
                    t.setLineSpacing(0, 1.15f);
                    t.setTextColor(getColor(R.color.text));
                    t.setPadding(dp(2), 0, dp(2), 0);
                    box.addView(t, lp);
                }
            }
            b = box;
        }
        return row(b, false, top, new Msg(copyOf(part), turn, true));
    }

    /** El texto de un mensaje para copiar: el código va sin las comillas ```. */
    private static String copyOf(String part) {
        StringBuilder out = new StringBuilder();
        for (String[] s : Talk.segments(part)) {
            if (out.length() > 0) out.append("\n\n");
            out.append(s[0].equals("c") ? s[2] : s[1]);
        }
        return out.length() == 0 ? part : out.toString();
    }

    /** Un bloque de código con el lenguaje, colores suaves y un botón chico para copiarlo. */
    private View codeBox(String lang, String code) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.code_box);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        head.setPadding(dp(12), dp(4), dp(4), 0);
        TextView l = new TextView(this);
        l.setText(lang.isEmpty() ? "código" : lang.toLowerCase(Locale.ROOT));
        l.setTypeface(Fonts.mono(this));
        l.setTextSize(10.5f);
        l.setLetterSpacing(0.08f);
        l.setTextColor(getColor(R.color.muted));
        head.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        android.widget.ImageView copy = new android.widget.ImageView(this);
        copy.setImageResource(R.drawable.ic_copy);
        copy.setPadding(dp(7), dp(7), dp(7), dp(7));
        copy.setContentDescription("Copiar código");
        android.util.TypedValue tv = new android.util.TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)) {
            copy.setBackgroundResource(tv.resourceId);
        }
        copy.setOnClickListener(v -> {
            copyText(code, true);
            copy.setImageResource(R.drawable.ic_check);
            main.postDelayed(() -> copy.setImageResource(R.drawable.ic_copy), 1400);
        });
        head.addView(copy, new LinearLayout.LayoutParams(dp(32), dp(32)));
        box.addView(head);
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        TextView c = new TextView(this);
        c.setText(highlight(code));
        c.setTypeface(Fonts.mono(this));
        c.setTextSize(12.5f);
        c.setLineSpacing(0, 1.2f);
        c.setTextColor(0xFFCFE3EC);
        c.setPadding(dp(12), 0, dp(14), dp(12));
        hs.addView(c);
        box.addView(hs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return box;
    }

    private static final java.util.regex.Pattern CODE_COLORS = java.util.regex.Pattern.compile(
            "(//[^\\n]*|#(?![0-9a-fA-F]{3,8}\\b)[^\\n]*|/\\*[\\s\\S]*?\\*/)"           // comentarios
                    + "|(\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*')"           // textos
                    + "|\\b(def|return|if|elif|else|for|while|import|from|class|function|const|let|var|public"
                    + "|private|static|void|int|float|double|boolean|bool|new|true|false|null|None|True|False"
                    + "|in|and|or|not|try|catch|except|finally|async|await|print|console|fun|val|String)\\b"
                    + "|\\b(\\d+(?:\\.\\d+)?)\\b");

    /** Colores suaves para que el código se lea fácil: comentarios, textos, palabras clave y números. */
    private CharSequence highlight(String code) {
        android.text.SpannableString s = new android.text.SpannableString(code);
        java.util.regex.Matcher m = CODE_COLORS.matcher(code);
        while (m.find()) {
            int color = m.group(1) != null ? 0xFF5E7383 : m.group(2) != null ? 0xFFF2B35B
                    : m.group(3) != null ? 0xFF27DDEE : 0xFFB69CFF;
            s.setSpan(new android.text.style.ForegroundColorSpan(color), m.start(), m.end(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return s;
    }

    /** Mantener apretado abre la barrita; vale en la burbuja y en lo que tiene adentro. */
    private void longPress(View v, FrameLayout row, Msg m) {
        v.setOnLongClickListener(x -> {
            showMsgMenu(row, m);
            return true;
        });
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (!(c instanceof android.widget.ImageView)) longPress(c, row, m);
            }
        }
    }

    /** El sticker en la esquina de una burbuja ("" lo saca). */
    private void setChip(FrameLayout row, String emoji, boolean pop) {
        if (row == null) return;
        View b = row.getChildAt(0);
        View old = row.findViewWithTag("chip");
        FrameLayout.LayoutParams bl = (FrameLayout.LayoutParams) b.getLayoutParams();
        int base = row.findViewWithTag("copy") != null ? dp(28) : 0;
        if (emoji == null || emoji.isEmpty()) {
            if (old != null) row.removeView(old);
            bl.bottomMargin = base;
            b.setLayoutParams(bl);
            return;
        }
        TextView chip = old instanceof TextView ? (TextView) old : null;
        if (chip == null) {
            chip = new TextView(this);
            chip.setTag("chip");
            chip.setBackgroundResource(R.drawable.react_chip);
            chip.setTextSize(13);
            chip.setIncludeFontPadding(false);
            chip.setPadding(dp(7), dp(3), dp(7), dp(4));
            Msg m = (Msg) row.getTag();
            boolean mine = m != null && !m.jueves;
            FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cl.gravity = android.view.Gravity.BOTTOM | (mine ? android.view.Gravity.START : android.view.Gravity.END);
            cl.setMarginStart(dp(10));
            cl.setMarginEnd(dp(10));
            row.addView(chip, cl);
            if (m != null) chip.setOnClickListener(v -> showMsgMenu(row, m));
        }
        chip.setText(emoji);
        bl.bottomMargin = Math.max(base, dp(15));
        b.setLayoutParams(bl);
        if (pop) {
            chip.setScaleX(0.2f);
            chip.setScaleY(0.2f);
            chip.animate().scaleX(1f).scaleY(1f).setDuration(340)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(3f)).start();
        }
    }

    /**
     * La barrita al mantener apretado: en los mensajes de Jueves, los stickers; en todos, Copiar.
     * Aparece justo arriba del mensaje (o abajo si no cabe) y se va al tocar fuera.
     */
    private void showMsgMenu(FrameLayout row, Msg m) {
        View anchor = row.getChildAt(0);
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        bar.setBackgroundResource(R.drawable.react_bar);
        bar.setPadding(dp(6), dp(4), dp(6), dp(4));
        android.widget.PopupWindow pop = new android.widget.PopupWindow(bar,
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pop.setOutsideTouchable(true);
        pop.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
        pop.setElevation(dp(12));
        if (m.jueves && m.turn.time > 0) {
            for (String e : Talk.REACTIONS) {
                TextView t = new TextView(this);
                t.setText(e);
                t.setTextSize(21);
                t.setGravity(android.view.Gravity.CENTER);
                t.setIncludeFontPadding(false);
                if (e.equals(m.turn.react)) t.setBackgroundResource(R.drawable.react_sel);
                t.setOnClickListener(v -> {
                    pop.dismiss();
                    react(m.turn, e.equals(m.turn.react) ? "" : e);
                });
                bar.addView(t, new LinearLayout.LayoutParams(dp(40), dp(40)));
            }
            View sep = new View(this);
            sep.setBackgroundColor(getColor(R.color.line));
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(dp(1), dp(22));
            sl.setMargins(dp(4), 0, dp(2), 0);
            bar.addView(sep, sl);
        }
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.HORIZONTAL);
        copy.setGravity(android.view.Gravity.CENTER_VERTICAL);
        copy.setPadding(dp(8), 0, dp(10), 0);
        android.widget.ImageView ic = new android.widget.ImageView(this);
        ic.setImageResource(R.drawable.ic_copy);
        ic.setColorFilter(getColor(R.color.text));
        copy.addView(ic, new LinearLayout.LayoutParams(dp(17), dp(17)));
        TextView ct = new TextView(this);
        ct.setText("Copiar");
        ct.setTextSize(13.5f);
        ct.setTextColor(getColor(R.color.text));
        ct.setTypeface(Fonts.medium(this));
        ct.setPadding(dp(6), 0, 0, 0);
        copy.addView(ct);
        copy.setOnClickListener(v -> {
            pop.dismiss();
            copyText(m.copy, false);
        });
        bar.addView(copy, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));

        bar.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int w = bar.getMeasuredWidth(), h = bar.getMeasuredHeight();
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int[] at = new int[2];
        anchor.getLocationOnScreen(at);
        int x = m.jueves ? at[0] : at[0] + anchor.getWidth() - w;
        x = Math.max(dp(8), Math.min(screenW - w - dp(8), x));
        int y = at[1] - h - dp(8);
        boolean below = y < dp(90);
        if (below) y = at[1] + anchor.getHeight() + dp(8);
        pop.setAnimationStyle(0);
        pop.showAtLocation(row, android.view.Gravity.NO_GRAVITY, x, y);
        anchor.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        bar.setPivotX(m.jueves ? dp(24) : w - dp(24));
        bar.setPivotY(below ? 0 : h);
        bar.setAlpha(0f);
        bar.setScaleX(0.86f);
        bar.setScaleY(0.86f);
        bar.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(170)
                .setInterpolator(new DecelerateInterpolator()).start();
        anchor.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90)
                .withEndAction(() -> anchor.animate().scaleX(1f).scaleY(1f).setDuration(160).start()).start();
    }

    /** Tu sticker en la respuesta de Jueves: queda guardado en el teléfono con la conversación. */
    private void react(TurnRef turn, String emoji) {
        turn.react = emoji == null ? "" : emoji;
        Prefs.setReaction(this, turn.time, turn.react);
        chatShown = Prefs.get(this, Prefs.KEY_HISTORY, "").hashCode();
        setChip(turn.last, turn.react, true);
    }

    private void copyText(String text, boolean code) {
        android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
        if (cm == null) return;
        cm.setPrimaryClip(android.content.ClipData.newPlainText(code ? "Código de Jueves" : "Jueves", text));
        // Desde Android 13 el teléfono ya muestra su propio aviso de "copiado".
        if (Build.VERSION.SDK_INT < 33) {
            Aviso.make(this, code ? "Código copiado" : "Copiado", Toast.LENGTH_SHORT).show();
        }
    }

    /** Puntitos de "escribiendo" en una burbuja de Jueves. */
    private TextView dotsBubble(int top) {
        TextView t = bubbleText("", false);
        t.setTextColor(getColor(R.color.muted));
        t.setCompoundDrawablesRelative(new TypingDots(getResources().getDisplayMetrics().density), null, null, null);
        t.setCompoundDrawablePadding(dp(10));
        t.setGravity(android.view.Gravity.CENTER_VERTICAL);
        t.setContentDescription("Jueves está escribiendo");
        row(t, false, top, null);
        typing = t;
        typingDots = true;
        dotsSince = System.currentTimeMillis();
        main.removeCallbacks(dots);
        main.postDelayed(dots, 320);
        showSendState();
        return t;
    }

    private void removeDots(TextView t) {
        typingDots = false;
        main.removeCallbacks(dots);
        if (typing == t) typing = null;
        if (t != null && t.getParent() != null) chatList.removeView((View) t.getParent());
        showSendState();
    }

    /** Jueves está pensando o escribiendo la respuesta. */
    private boolean chatBusy() {
        return typing != null || revealing;
    }

    private boolean sendShowsStop;

    /** Mientras piensa o escribe, el botón de enviar pasa a ser «Detener» (un cuadradito). */
    private void dimSend() {
        View send = findViewById(R.id.btnSend);
        if (send == null || etChat == null) return;
        boolean on = chatBusy() || etChat.getText().toString().trim().length() > 0 || !tray.isEmpty();
        send.setAlpha(on ? 1f : 0.45f);
    }

    private void showSendState() {
        ImageButton send = findViewById(R.id.btnSend);
        if (send == null) return;
        dimSend();
        boolean stop = chatBusy();
        if (stop == sendShowsStop) return;
        sendShowsStop = stop;
        send.animate().cancel();
        send.animate().scaleX(0.6f).scaleY(0.6f).setDuration(90).withEndAction(() -> {
            send.setImageResource(stop ? R.drawable.ic_stop : R.drawable.ic_arrow_up);
            send.setContentDescription(stop ? "Detener" : "Enviar");
            send.animate().scaleX(1f).scaleY(1f).setDuration(180)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(2.5f)).start();
        }).start();
    }

    private int askId;

    /** Detener: si está pensando, deja la pregunta sin respuesta; si está escribiendo, la muestra entera. */
    private void stopChat() {
        askId++;
        stopChatVoice();
        Gemini.cancel();
        main.removeCallbacks(chatWatchdog);
        EyesView eyesNow = findViewById(R.id.chatEyes);
        if (eyesNow != null) eyesNow.think(false);
        if (revealing) {
            loadChat();   // ya estaba guardada: aparece completa, sin esperar
            return;
        }
        if (typing != null) {
            tester.cancelPending();
            removeDots(typing);
            giveBackAsk();
            TextView note = bubbleText("Detenido. Te dejé tu mensaje abajo por si quieres mandarlo de nuevo.", false);
            note.setTextColor(getColor(R.color.muted));
            note.setTextSize(13.5f);
            row(note, false, 4, null);
            scrollToEnd();
        }
        showSendState();
    }

    /** Lo último que preguntaste mientras Jueves pensaba (para devolvértelo si se corta). */
    private String pendingAsk = "";

    private void giveBackAsk() {
        if (!pendingAsk.isEmpty() && etChat.getText().toString().trim().isEmpty()) {
            etChat.setText(pendingAsk);
            etChat.setSelection(etChat.length());
        }
        pendingAsk = "";
        if (!pendingFiles.isEmpty() && tray.isEmpty()) {
            tray.addAll(pendingFiles);
            renderTray();
        }
        pendingFiles = new ArrayList<>();
    }

    /** Lo que adjuntaste en el último mensaje (para devolvértelo si lo detienes). */
    private List<Attach.Item> pendingFiles = new ArrayList<>();

    /** Si la respuesta nunca llega (Gemini lento o caído), el chat no queda pegado esperando. */
    private final Runnable chatWatchdog = () -> {
        if (typing == null || revealing) return;
        askId++;
        tester.cancelPending();
        removeDots(typing);
        EyesView eyesNow = findViewById(R.id.chatEyes);
        if (eyesNow != null) eyesNow.think(false);
        giveBackAsk();
        Gemini.cancel();
        TextView note = bubbleText("Esto se demoró demasiado y lo dejé ahí. Tu mensaje quedó abajo para mandarlo de nuevo.", false);
        note.setTextColor(getColor(R.color.muted));
        row(note, false, 4, null);
        Sounds.play(this, Sounds.PICK);
        scrollToEnd();
    };

    /** El mensaje que se va a mandar lo dictaste con el micrófono. */
    private boolean chatByVoice;
    private Speaker chatSpeaker;

    /** En el chat, si le hablaste, Jueves contesta en voz alta y vuelve a escucharte (conversación seguida). */
    private void speakInChat(String said, String full, String asked, boolean byVoice) {
        if (!Prefs.on(this, Prefs.KEY_VOICE_REPLY, true) || Mute.on(this)) return;
        String spoken = Talk.isPrivate(said) ? "Te lo dejé escrito aquí." : Talk.speech(full);
        if (spoken.trim().isEmpty()) spoken = "Listo.";
        if (chatSpeaker == null) chatSpeaker = new Speaker(this);
        if (Speaker.volumeOff(this)) {
            Aviso.make(this, "Tienes el volumen en cero. Súbelo para oír a Jueves.", Toast.LENGTH_LONG).show();
        }
        // Si escribiste, no te abre el micrófono después: solo te lee la respuesta.
        final boolean goOn = byVoice && Prefs.on(this, Prefs.KEY_FOLLOW_UP, true) && AssistantService.closing(asked) == null;
        EyesView eyes = findViewById(R.id.chatEyes);
        chatSpeaker.say(spoken, new Speaker.Events() {
            @Override
            public void onBeat() {
                if (eyes != null) eyes.talkFor(400);
            }

            @Override
            public void onDone() {
                if (!goOn || page != 1 || isFinishing() || isDestroyed()) return;
                listenAgain(0);
            }
        });
    }

    /** Vuelve a abrir el micrófono del chat apenas termina de mostrar la respuesta. */
    private void listenAgain(int tries) {
        main.postDelayed(() -> {
            if (page != 1 || isFinishing() || isDestroyed() || etChat.getText().length() > 0) return;
            if (typing != null || revealing) {
                if (tries < 12) listenAgain(tries + 1);
                return;
            }
            dictate();
        }, 450);
    }

    private void stopChatVoice() {
        if (chatSpeaker != null) chatSpeaker.stop();
    }

    private void sendChat() {
        final boolean byVoice = chatByVoice;
        chatByVoice = false;
        stopChatVoice();
        String text = etChat.getText().toString().trim();
        if (text.isEmpty() && tray.isEmpty()) return;
        if (typing != null || revealing) return;   // espera la respuesta anterior
        if (preparing > 0) {
            Aviso.make(this, "Espera un segundo, estoy preparando lo que adjuntaste.", Toast.LENGTH_SHORT).show();
            return;
        }
        savePrefs();
        etChat.setText("");
        final List<Attach.Item> files = new ArrayList<>(tray);
        tray.clear();
        renderTray();
        final String heardText = Attach.join(text, files);
        showEmpty(false);   // saca el saludo del centro
        View ideas = findViewById(R.id.btnIdeas);
        if (ideas != null) ideas.setActivated(false);
        final FrameLayout mine = showMine(text, files);
        Sounds.play(this, Sounds.SEND);
        EyesView eyesNow = findViewById(R.id.chatEyes);
        if (eyesNow != null) eyesNow.think(true);
        waitLabel = files.isEmpty() ? waitLabel(text) : files.size() == 1 && files.get(0).video() ? "mirando tu video"
                : files.size() == 1 && files.get(0).image() ? "mirando tu foto" : "revisando lo que mandaste";
        final TextView answer = dotsBubble(8);
        final int gen = chatGen;
        final int myAsk = ++askId;
        pendingAsk = text;
        pendingFiles = new ArrayList<>(files);
        main.removeCallbacks(chatWatchdog);
        main.postDelayed(chatWatchdog, !files.isEmpty() ? 260000 : "pensando".equals(waitLabel) ? 100000 : 200000);
        final long asked = System.currentTimeMillis();
        scrollToEnd();
        View chipsBox = findViewById(R.id.chatChipsBox);
        if (chipsBox != null) chipsBox.setVisibility(View.GONE);
        // sigue el hilo de esta conversación (la incógnita vive solo en la pantalla)
        Gemini.seed(incognito ? new ArrayList<>(ghost.subList(Math.max(0, ghost.size() - 8), ghost.size()))
                : Chats.recent(this, 8));
        final boolean secret = incognito;
        CommandHandler.Reply got = said -> {
            if (myAsk != askId) return;   // la detuviste o se demoró demasiado: no se muestra ni se guarda
            pendingAsk = "";
            pendingFiles = new ArrayList<>();
            main.removeCallbacks(chatWatchdog);
            String reply = Talk.unmark(said);   // en el chat escrito no se lee en voz alta, así que va tal cual
            String full = Talk.autoReact(text, reply == null || reply.isEmpty() ? "Hecho." : reply);
            long time;
            if (secret) {
                if (!incognito) {   // saliste del incógnito mientras pensaba: no queda nada
                    removeDots(answer);
                    return;
                }
                time = System.currentTimeMillis();
                ghost.add(new Prefs.Turn(heardText, full, time, false));
            } else {
                time = Prefs.addHistory(this, heardText, full);
            }
            if (gen != chatGen) {   // se redibujó el chat mientras pensaba: muestra todo de una
                if (page == 1) loadChat();
                return;
            }
            if (!secret) chatShown = Prefs.get(this, Prefs.KEY_HISTORY, "").hashCode();
            TextView sub = findViewById(R.id.chatSub);
            if (sub != null) sub.setText(secret ? "Incógnito" : Chats.titleOf(Prefs.get(this, Prefs.KEY_HISTORY, "")));
            removeDots(answer);
            Sounds.play(this, Sounds.REPLY);
            if (eyesNow != null) eyesNow.talkFor(900 + Math.min(4000, full.length() * 25L));
            revealing = true;
            // Jueves reacciona a tu mensaje justo cuando empieza a contestar.
            String jr = Talk.react(full);
            if (jr != null) setChip(mine, jr, true);
            reveal(Talk.parts(full), 0, new TurnRef(time, ""), gen);
            // Escrito también responde hablando si activaste «El chat responde hablando».
            if (byVoice || Prefs.on(this, Prefs.KEY_CHAT_SPEAKS, false)) speakInChat(said, full, text, byVoice);
            // lo que hizo (PDF, Word o imagen) aparece en el chat, después de su respuesta
            final List<String[]> made = Creator.between(this, asked - 1, System.currentTimeMillis() + 1000);
            if (!made.isEmpty()) {
                int wait = 600;
                for (String p : Talk.parts(full)) wait += 500 + Math.min(900, p.length() * 9) + p.length() * 18;
                main.postDelayed(() -> {
                    if (gen != chatGen) return;
                    Sounds.play(this, Sounds.DONE);
                    for (String[] f : made) fileCard(f);
                    scrollToEnd();
                }, wait);
            }
        };
        if (files.isEmpty()) tester.handle(text, got);
        else tester.handleFiles(text, files, got);
    }

    // ------------------------------------------------------------ adjuntos

    private static final int REQ_MEDIA = 78;
    private static final int REQ_FILES = 79;
    /** Lo que vas a mandar en el próximo mensaje. */
    private final List<Attach.Item> tray = new ArrayList<>();
    /** Cuántos adjuntos se están copiando todavía. */
    private int preparing;

    /** El «+» del chat: una hoja que sube con tus fotos recientes, más archivos e ideas. */
    private void showAttachSheet() {
        hideKeyboard();
        if (chatBusy()) return;
        int left = Attach.MAX_ITEMS - tray.size() - preparing;
        if (left <= 0) {
            Aviso.make(this, "Puedes mandar hasta 4 cosas por mensaje.", Toast.LENGTH_SHORT).show();
            return;
        }
        PhotoSheet.show(this, left, new PhotoSheet.Host() {
            @Override
            public void add(List<Uri> photos) {
                addToTray(photos);
            }

            @Override
            public void allPhotos() {
                pick(true);
            }

            @Override
            public void files() {
                pick(false);
            }

            @Override
            public void ideas() {
                toggleIdeas(true);
            }

            @Override
            public void askPermission() {
                photosForSheet = true;
                askPhotos();
            }
        });
    }

    /** Al dar el permiso de fotos desde la hoja del «+», se vuelve a abrir con las fotos. */
    private boolean photosForSheet;

    private void toggleIdeas(boolean show) {
        View box = findViewById(R.id.chatChipsBox);
        View ideas = findViewById(R.id.btnIdeas);
        if (box == null) return;
        box.setVisibility(show ? View.VISIBLE : View.GONE);
        if (ideas != null) ideas.setActivated(show);
        if (show) scrollToEnd();
    }

    private void pick(boolean media) {
        int left = Attach.MAX_ITEMS - tray.size();
        if (left <= 0) {
            Aviso.make(this, "Puedes mandar hasta 4 cosas por mensaje.", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i;
        if (media && Build.VERSION.SDK_INT >= 33) {
            // El selector de fotos de Android: no pide permisos y solo ve lo que eliges.
            i = new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES);
            if (left > 1) i.putExtra(android.provider.MediaStore.EXTRA_PICK_IMAGES_MAX, Math.min(left, android.provider.MediaStore.getPickImagesMaxLimit()));
        } else if (media) {
            i = new Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"})
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, left > 1);
        } else {
            i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, left > 1);
        }
        try {
            startActivityForResult(i, media ? REQ_MEDIA : REQ_FILES);
        } catch (Exception e) {
            try {
                startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType(media ? "image/*" : "*/*")
                        .addCategory(Intent.CATEGORY_OPENABLE), media ? REQ_MEDIA : REQ_FILES);
            } catch (Exception again) {
                Aviso.make(this, "No encontré cómo elegir archivos en este teléfono.", Toast.LENGTH_LONG).show();
            }
        }
    }

    /** Copia lo elegido a la memoria de Jueves y lo pone en la bandeja, listo para mandar. */
    private void addToTray(List<Uri> uris) {
        int room = Attach.MAX_ITEMS - tray.size() - preparing;
        if (uris.size() > room) {
            Aviso.make(this, "Puse " + Math.max(0, room) + ". Son hasta 4 cosas por mensaje.", Toast.LENGTH_SHORT).show();
            uris = uris.subList(0, Math.max(0, room));
        }
        for (Uri u : uris) {
            preparing++;
            renderTray();
            new Thread(() -> {
                Attach.Item item = null;
                String problem = null;
                try {
                    item = Attach.copy(this, u);
                } catch (Attach.TooBig e) {
                    problem = e.getMessage();
                } catch (Throwable e) {
                    CrashLog.note(this, e);
                    problem = "No pude leer ese archivo. Prueba con otro.";
                }
                final Attach.Item done = item;
                final String why = problem;
                main.post(() -> {
                    preparing = Math.max(0, preparing - 1);
                    if (isFinishing() || isDestroyed()) return;
                    if (done != null) tray.add(done);
                    if (why != null) Aviso.make(this, why, Toast.LENGTH_LONG).show();
                    renderTray();
                    if (done != null && !Attach.supported(done)) {
                        Aviso.make(this, "Ojo: todavía no sé leer archivos ." + Attach.ext(done.name)
                                + ". Sí fotos, videos, audios, PDF, Word, Excel, PowerPoint y texto.", Toast.LENGTH_LONG).show();
                    }
                });
            }).start();
        }
        etChat.requestFocus();
    }

    /** La bandeja sobre la caja de texto: una miniatura por adjunto, con su X para quitarlo. */
    private void renderTray() {
        LinearLayout list = findViewById(R.id.chatTrayList);
        View box = findViewById(R.id.chatTray);
        if (list == null || box == null) return;
        list.removeAllViews();
        for (Attach.Item it : new ArrayList<>(tray)) list.addView(trayChip(it));
        for (int i = 0; i < preparing; i++) {
            TextView wait = new TextView(this);
            wait.setText("Preparando…");
            wait.setTextSize(12);
            wait.setTextColor(getColor(R.color.muted));
            wait.setGravity(android.view.Gravity.CENTER);
            wait.setBackgroundResource(R.drawable.tray_item);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(96), dp(64));
            lp.rightMargin = dp(8);
            list.addView(wait, lp);
        }
        boolean show = !tray.isEmpty() || preparing > 0;
        box.setVisibility(show ? View.VISIBLE : View.GONE);
        etChat.setHint(show ? "Pregúntale algo sobre esto (o manda así)" : incognito ? "Escribe en incógnito" : "Escríbele a Jueves");
        dimSend();
    }

    private View trayChip(Attach.Item it) {
        FrameLayout box = new FrameLayout(this);
        boolean visual = it.image() || it.video();
        View body;
        if (visual) {
            android.widget.ImageView img = new android.widget.ImageView(this);
            img.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            img.setBackgroundResource(R.drawable.tray_item);
            img.setClipToOutline(true);
            loadThumb(it, img, dp(64));
            body = img;
            box.addView(img, new FrameLayout.LayoutParams(dp(64), dp(64)));
            if (it.video()) {
                android.widget.ImageView play = new android.widget.ImageView(this);
                play.setImageResource(R.drawable.ic_play);
                play.setBackgroundResource(R.drawable.play_badge);
                play.setPadding(dp(5), dp(5), dp(5), dp(5));
                FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(dp(24), dp(24), android.view.Gravity.CENTER);
                box.addView(play, pl);
            }
        } else {
            LinearLayout card = fileRow(it, false);
            card.setBackgroundResource(R.drawable.tray_item);
            card.setPadding(dp(10), 0, dp(26), 0);
            body = card;
            box.addView(card, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(64)));
        }
        body.setContentDescription(it.kind().toLowerCase(java.util.Locale.ROOT) + " " + it.name);
        body.setOnClickListener(v -> openAttachment(it));
        android.widget.ImageView x = new android.widget.ImageView(this);
        x.setImageResource(R.drawable.ic_close);
        x.setBackgroundResource(R.drawable.tray_x);
        x.setPadding(dp(4), dp(4), dp(4), dp(4));
        x.setContentDescription("Quitar " + it.name);
        x.setOnClickListener(v -> {
            press(v);
            tray.remove(it);
            new java.io.File(it.path).delete();
            renderTray();
        });
        FrameLayout.LayoutParams xl = new FrameLayout.LayoutParams(dp(22), dp(22), android.view.Gravity.TOP | android.view.Gravity.END);
        xl.topMargin = dp(3);
        xl.rightMargin = dp(3);
        box.addView(x, xl);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(64));
        lp.rightMargin = dp(8);
        box.setLayoutParams(lp);
        return box;
    }

    /** Ícono, tipo, nombre y tamaño de un archivo (para la bandeja y para el chat). */
    private LinearLayout fileRow(Attach.Item it, boolean big) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(android.view.Gravity.CENTER_VERTICAL);
        int color = it.audio() ? 0xFFB79CFF : it.kind().equals("PDF") ? 0xFFFF8A7A : it.kind().equals("WORD") ? 0xFF7AB8FF
                : it.kind().equals("PLANILLA") ? 0xFF6FE0A0 : it.kind().equals("PRESENTACIÓN") ? 0xFFF2B35B : getColor(R.color.accent);
        android.widget.ImageView icon = new android.widget.ImageView(this);
        icon.setImageResource(it.audio() ? R.drawable.ic_speaker : R.drawable.ic_file);
        icon.setImageTintList(android.content.res.ColorStateList.valueOf(color));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(color & 0x24FFFFFF);
        icon.setBackground(bg);
        int pad = big ? dp(10) : dp(8);
        icon.setPadding(pad, pad, pad, pad);
        int size = big ? dp(44) : dp(38);
        card.addView(icon, new LinearLayout.LayoutParams(size, size));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(this);
        name.setText(it.name);
        name.setTextColor(getColor(R.color.text));
        name.setTextSize(big ? 14.5f : 13);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        name.setMaxWidth(big ? (int) (getResources().getDisplayMetrics().widthPixels * 0.5f) : dp(120));
        TextView info = new TextView(this);
        info.setText(it.kind() + " · " + Attach.sizeText(it.size));
        info.setTextColor(color);
        info.setTextSize(11);
        info.setLetterSpacing(0.06f);
        info.setTypeface(Fonts.mono(this));
        words.addView(name);
        words.addView(info);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wl.leftMargin = dp(10);
        card.addView(words, wl);
        return card;
    }

    private void loadThumb(Attach.Item it, android.widget.ImageView into, int px) {
        new Thread(() -> {
            android.graphics.Bitmap b = Attach.thumb(it, px);
            if (b != null) main.post(() -> into.setImageBitmap(b));
        }).start();
    }

    /** Tus adjuntos (a la derecha, como tus mensajes) y después tu texto. Devuelve la última fila. */
    private FrameLayout showMine(String text, List<Attach.Item> files) {
        FrameLayout last = null;
        int top = 8;
        for (Attach.Item it : files) {
            last = attachRow(it, top);
            top = 4;
        }
        if (text != null && !text.isEmpty()) {
            TextView b = bubbleText(text, true);
            last = row(b, true, top, new Msg(text, new TurnRef(0, ""), false));
        }
        if (last == null) last = bubble("…", true);
        return last;
    }

    /** Una foto o video que mandaste, grande; o la tarjeta de un archivo. Toca para abrirlo. */
    private FrameLayout attachRow(Attach.Item it, int top) {
        int w = getResources().getDisplayMetrics().widthPixels;
        View view;
        if (it.image() || it.video()) {
            FrameLayout card = new FrameLayout(this);
            android.widget.ImageView img = new android.widget.ImageView(this);
            img.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            img.setBackgroundResource(R.drawable.tray_item);
            img.setClipToOutline(true);
            int width = Math.min((int) (w * 0.62f), dp(260));
            FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(width, (int) (width * 0.75f));
            card.addView(img, il);
            new Thread(() -> {
                android.graphics.Bitmap b = Attach.thumb(it, dp(240));
                String dur = it.video() ? Attach.duration(it) : "";
                main.post(() -> {
                    if (b != null) {
                        float ratio = b.getHeight() / (float) Math.max(1, b.getWidth());
                        il.height = (int) Math.max(width * 0.56f, Math.min(width * 1.33f, width * ratio));
                        img.setLayoutParams(il);
                        img.setImageBitmap(b);
                    } else {
                        img.setImageResource(it.video() ? R.drawable.ic_play : R.drawable.ic_image);
                        img.setScaleType(android.widget.ImageView.ScaleType.CENTER);
                        img.setImageTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.muted)));
                    }
                    if (!dur.isEmpty()) {
                        TextView d = new TextView(this);
                        d.setText(dur);
                        d.setTextSize(11);
                        d.setTextColor(0xFFEAF2F5);
                        d.setTypeface(Fonts.mono(this));
                        d.setBackgroundResource(R.drawable.play_badge);
                        d.setPadding(dp(8), dp(2), dp(8), dp(2));
                        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.BOTTOM | android.view.Gravity.START);
                        dl.leftMargin = dp(8);
                        dl.bottomMargin = dp(8);
                        card.addView(d, dl);
                    }
                });
            }).start();
            if (it.video()) {
                android.widget.ImageView play = new android.widget.ImageView(this);
                play.setImageResource(R.drawable.ic_play);
                play.setBackgroundResource(R.drawable.play_badge);
                play.setPadding(dp(11), dp(11), dp(11), dp(11));
                card.addView(play, new FrameLayout.LayoutParams(dp(46), dp(46), android.view.Gravity.CENTER));
            }
            card.setLayoutParams(new ViewGroup.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT));
            view = card;
        } else {
            LinearLayout card = fileRow(it, true);
            card.setBackgroundResource(R.drawable.bubble_me);
            card.setPadding(dp(12), dp(10), dp(16), dp(10));
            view = card;
        }
        view.setContentDescription(it.kind().toLowerCase(java.util.Locale.ROOT) + " " + it.name + ", toca para abrir");
        view.setOnClickListener(v -> {
            press(v);
            openAttachment(it);
        });
        view.setOnLongClickListener(v -> {
            shareAttachment(it);
            return true;
        });
        return row(view, true, top, null);
    }

    private void openAttachment(Attach.Item it) {
        if (!new java.io.File(it.path).isFile()) {
            Aviso.make(this, "Ese archivo ya no está guardado en Jueves.", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(Attach.uri(it), it.mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(i);
        } catch (Exception e) {
            Aviso.make(this, "No hay una app para abrir este tipo de archivo.", Toast.LENGTH_SHORT).show();
        }
    }

    private void shareAttachment(Attach.Item it) {
        if (!new java.io.File(it.path).isFile()) return;
        Intent i = new Intent(Intent.ACTION_SEND).setType(it.mime).putExtra(Intent.EXTRA_STREAM, Attach.uri(it))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(i, "Compartir " + it.name));
        } catch (Exception ignored) {
        }
    }

    /** Una tarjeta en el chat con lo que hizo Jueves: toca para abrir, mantén apretado para compartir. */
    private void fileCard(String[] c) {
        final Uri uri = Uri.parse(c[0]);
        final String mime = c[2];
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(android.view.Gravity.CENTER_VERTICAL);
        card.setBackgroundResource(R.drawable.bubble_jueves);
        card.setPadding(dp(10), dp(10), dp(14), dp(10));
        card.setLayoutParams(new ViewGroup.LayoutParams((int) (getResources().getDisplayMetrics().widthPixels * 0.78f),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        boolean picture = Creator.JPG.equals(mime);
        android.widget.ImageView thumb = new android.widget.ImageView(this);
        thumb.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        thumb.setClipToOutline(true);
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setCornerRadius(dp(12));
        shape.setColor(Creator.color(mime) & 0x33FFFFFF);
        thumb.setBackground(shape);
        int size = picture ? dp(72) : dp(46);
        card.addView(thumb, new LinearLayout.LayoutParams(size, size));
        if (picture) {
            new Thread(() -> {
                try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                    android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                    o.inSampleSize = 4;
                    android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(in, null, o);
                    if (bm != null) main.post(() -> thumb.setImageBitmap(bm));
                } catch (Exception ignored) {
                }
            }).start();
        } else {
            thumb.setImageResource(Slides.MIME.equals(mime) ? R.drawable.ic_chart : R.drawable.ic_pen);
            thumb.setPadding(dp(12), dp(12), dp(12), dp(12));
            thumb.setImageTintList(android.content.res.ColorStateList.valueOf(Creator.color(mime)));
        }
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView kind = new TextView(this);
        kind.setText(Creator.label(mime));
        kind.setTextColor(Creator.color(mime));
        kind.setTextSize(11);
        kind.setLetterSpacing(0.12f);
        kind.setTypeface(android.graphics.Typeface.MONOSPACE);
        TextView name = new TextView(this);
        name.setText(c[1]);
        name.setTextColor(getColor(R.color.text));
        name.setTextSize(15);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView hint = new TextView(this);
        hint.setText("Toca para abrir · mantén para compartir");
        hint.setTextColor(getColor(R.color.muted));
        hint.setTextSize(12);
        words.addView(kind);
        words.addView(name);
        words.addView(hint);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        wl.leftMargin = dp(12);
        card.addView(words, wl);
        card.setOnClickListener(v -> {
            press(v);
            if (!Creator.open(this, uri, mime)) {
                Aviso.make(this, "No pude abrirlo. Puede que lo hayas borrado.", Toast.LENGTH_SHORT).show();
            }
        });
        card.setOnLongClickListener(v -> {
            Creator.share(this, uri, mime);
            return true;
        });
        row(card, false, 6, null);
    }

    /** Los mensajes de una respuesta van apareciendo uno tras otro, con puntitos entre medio. */
    private void reveal(List<String> parts, int i, TurnRef turn, int gen) {
        if (gen != chatGen) return;
        if (i >= parts.size()) {
            revealing = false;
            showSendState();
            scrollToEnd();
            return;
        }
        String part = parts.get(i);
        FrameLayout row = juevesBubble(part, turn, i == 0 ? 8 : 3, true);
        turn.last = row;
        Runnable next = () -> {
            if (gen != chatGen) return;
            if (i + 1 >= parts.size()) {
                revealing = false;
                showSendState();
                scrollToEnd();
                return;
            }
            TextView d = dotsBubble(3);
            scrollToEnd();
            int wait = 450 + Math.min(900, parts.get(i + 1).length() * 9);
            main.postDelayed(() -> {
                if (gen != chatGen) return;
                removeDots(d);
                reveal(parts, i + 1, turn, gen);
            }, wait);
        };
        View b = row.getChildAt(0);
        if (b instanceof TextView) typeOut((TextView) b, new android.text.SpannableString(((TextView) b).getText()), next);
        else main.postDelayed(next, 350);
        scrollToEnd();
    }

    private void scrollToEnd() {
        ScrollView sv = findViewById(R.id.chatScroll);
        if (sv == null) return;
        sv.post(() -> {
            View body = sv.getChildAt(0);
            int bottom = body.getHeight() - sv.getHeight();
            if (bottom <= sv.getScrollY()) return;
            // Muy lejos (al abrir una conversación larga) salta; cerca, se desliza suave.
            if (bottom - sv.getScrollY() > sv.getHeight() * 2) sv.scrollTo(0, bottom);
            else sv.smoothScrollTo(0, bottom);
        });
    }

    /** Mientras escribe la respuesta, la sigue solo si estás mirando el final (si subiste a leer, no te mueve). */
    private void followTyping() {
        ScrollView sv = findViewById(R.id.chatScroll);
        if (sv == null) return;
        View body = sv.getChildAt(0);
        int bottom = body.getHeight() - sv.getHeight();
        if (bottom - sv.getScrollY() < dp(160)) sv.scrollTo(0, Math.max(0, bottom));
    }

    private void hideKeyboard() {
        if (etChat == null) return;
        android.view.inputmethod.InputMethodManager im =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(etChat.getWindowToken(), 0);
    }

    private boolean keyboardOpen;

    /**
     * Con el teclado abierto se esconde la barra de pestañas y la caja de escribir queda pegada
     * al teclado; al cerrarlo vuelve todo. Sin esto la barra tapaba la caja y el chat "se pegaba".
     */
    private void watchKeyboard() {
        View root = findViewById(android.R.id.content);
        View nav = findViewById(R.id.nav);
        View composer = findViewById(R.id.chatComposer);
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            android.graphics.Rect r = new android.graphics.Rect();
            root.getWindowVisibleDisplayFrame(r);
            int full = root.getRootView().getHeight();
            boolean open = full - r.bottom > full * 0.18f;
            int navSpace = nav.getHeight() > 0 ? nav.getHeight() + dp(14) + dp(10) : dp(96);
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) composer.getLayoutParams();
            int want = open ? dp(10) : navSpace;
            if (lp.bottomMargin != want) {
                lp.bottomMargin = want;
                composer.setLayoutParams(lp);
            }
            if (open == keyboardOpen) return;
            keyboardOpen = open;
            nav.setVisibility(open ? View.GONE : View.VISIBLE);
            if (open && page == 1) scrollToEnd();
        });
    }

    // ------------------------------------------------------------ crear

    private void setupCreate() {
        etCreate = findViewById(R.id.etCreate);
        createOut = findViewById(R.id.createOut);
        creationsList = findViewById(R.id.creationsList);
        creationsEmpty = findViewById(R.id.creationsEmpty);
        findViewById(R.id.btnMakeImage).setOnClickListener(v -> make("dibuja "));
        findViewById(R.id.btnMakePdf).setOnClickListener(v -> make("hazme un pdf sobre "));
        findViewById(R.id.btnMakeWord).setOnClickListener(v -> make("hazme un word sobre "));
        findViewById(R.id.btnMakeSlides).setOnClickListener(v -> make("hazme un powerpoint sobre "));
        findViewById(R.id.btnMakeChart).setOnClickListener(v -> make("hazme un grafico de "));
    }

    private void make(String verb) {
        String what = etCreate.getText().toString().trim();
        if (what.isEmpty()) {
            createOut.setText("Primero escribe de qué lo quieres.");
            return;
        }
        savePrefs();
        // En Android 8 y 9 hace falta permiso para guardar en Descargas e Imágenes.
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingCreate = verb + what;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
            return;
        }
        runCreate(verb + what);
    }

    private void runCreate(String order) {
        createOut.setText("Trabajando en eso...");
        tester.handle(order, said -> {
            String reply = Talk.unmark(said);
            createOut.setText(reply == null || reply.isEmpty() ? "Listo." : reply);
            Prefs.addHistory(this, order, reply);
            loadCreations();
        });
    }

    private void loadCreations() {
        creationsList.removeAllViews();
        List<String[]> items = Creator.recent(this);
        creationsEmpty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        float d = getResources().getDisplayMetrics().density;
        for (String[] c : items) {
            TextView row = new TextView(this);
            String kind = Creator.label(c[2]);
            android.text.SpannableString label = new android.text.SpannableString(kind + "   " + c[1]);
            label.setSpan(new android.text.style.ForegroundColorSpan(Creator.color(c[2])), 0, kind.length(), 0);
            label.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, kind.length(), 0);
            row.setText(label);
            row.setTextColor(getColor(R.color.text));
            row.setTextSize(14);
            row.setSingleLine(true);
            row.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            row.setBackgroundResource(R.drawable.row_bg);
            row.setPadding((int) (12 * d), (int) (12 * d), (int) (12 * d), (int) (12 * d));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = (int) (8 * d);
            final Uri uri = Uri.parse(c[0]);
            final String mime = c[2];
            row.setOnClickListener(v -> {
                if (!Creator.open(this, uri, mime)) {
                    Aviso.make(this, "No pude abrirlo. Puede que lo hayas borrado.", Toast.LENGTH_SHORT).show();
                }
            });
            row.setOnLongClickListener(v -> {
                Creator.share(this, uri, mime);
                return true;
            });
            creationsList.addView(row, lp);
        }
        if (!items.isEmpty()) {
            TextView tip = new TextView(this);
            tip.setText("Toca para abrir. Mantén apretado para compartir.");
            tip.setTextColor(getColor(R.color.muted));
            tip.setTextSize(12);
            tip.setPadding(0, (int) (10 * d), 0, 0);
            creationsList.addView(tip);
        }
    }

    // ------------------------------------------------------------ personalidad y fotos

    /** Ajustes de conversación nuevos: cuánto dura, si se enoja, volumen propio y chat que habla. */
    private void setupTalkExtras() {
        Spinner talk = findViewById(R.id.spTalkLong);
        if (talk != null) {
            JDialog.asSheet(talk, "Cuánto te sigue escuchando");
            List<String> names = new ArrayList<>();
            java.util.Collections.addAll(names, AssistantService.TALK_NAMES);
            talk.setAdapter(adapter(names));
            talk.setSelection(Math.max(0, Math.min(2, Prefs.num(this, Prefs.KEY_TALK_LONG, 1))));
            talk.setOnItemSelectedListener(new Picked(pos -> Prefs.set(this, Prefs.KEY_TALK_LONG, String.valueOf(pos))));
        }
        bindSwitch(R.id.swMoody, Prefs.KEY_MOODY, true, on -> { });
        bindSwitch(R.id.swChatSpeaks, Prefs.KEY_CHAT_SPEAKS, false, on -> { });
        bindSwitch(R.id.swOwnVolume, Prefs.KEY_OWN_VOLUME, false, on -> {
            if (!on) return;
            android.media.AudioManager am = getSystemService(android.media.AudioManager.class);
            if (am != null && am.getStreamVolume(android.media.AudioManager.STREAM_ALARM) == 0) {
                am.setStreamVolume(android.media.AudioManager.STREAM_ALARM,
                        Math.max(1, am.getStreamMaxVolume(android.media.AudioManager.STREAM_ALARM) / 2), android.media.AudioManager.FLAG_SHOW_UI);
            }
            Aviso.make(this, "Listo. Jueves ahora suena con el volumen de alarma: puedes dejar el juego en silencio.", Toast.LENGTH_LONG).show();
        });
    }

    private void setupPersona() {
        spPersona = findViewById(R.id.spPersona);
        JDialog.asSheet(spPersona, "Personalidad");
        List<String> names = new ArrayList<>();
        names.add("La del personaje");
        for (int p : Personality.MENU) names.add(Personality.NAMES[p]);
        spPersona.setAdapter(adapter(names));
        int pick = Personality.pick(this);
        int at = 0;
        for (int k = 0; k < Personality.MENU.length; k++) if (Personality.MENU[k] == pick) at = k + 1;
        spPersona.setSelection(at);
        showPersonaAbout();
        spPersona.setOnItemSelectedListener(new Picked(pos -> {
            Personality.choose(this, pos == 0 ? Personality.FOLLOW_CHARACTER : Personality.MENU[pos - 1]);
            showPersonaAbout();
        }));
        View test = findViewById(R.id.btnPersonaTest);
        if (test != null) test.setOnClickListener(v -> {
            press(v);
            speakLine(Personality.hello(Personality.current(this)), Characters.current(this));
        });
        geminiNote = findViewById(R.id.geminiNote);
        showGeminiNote(null);
    }

    private void showGeminiNote(String text) {
        if (text == null) {
            text = Prefs.get(this, Prefs.KEY_GEMINI, "").isEmpty()
                    ? "○ Sin clave: respondo solo lo básico." : "● Clave guardada.";
        }
        geminiNote.setText(text);
    }

    private void testGeminiKey() {
        savePrefs();
        final String key = Prefs.get(this, Prefs.KEY_GEMINI, "");
        if (key.isEmpty()) {
            showGeminiNote("Pega tu clave primero. Toca «Sacar mi clave gratis» si no tienes una.");
            return;
        }
        showGeminiNote("Probando la clave...");
        new Thread(() -> {
            String note;
            try {
                Gemini.testKey(key);
                note = "● Funciona. Ya respondo casi cualquier cosa.";
            } catch (Gemini.GeminiException e) {
                note = "○ " + e.getMessage();
            } catch (Exception e) {
                note = "○ No pude probarla. Revisa la conexión a internet.";
            }
            final String n = note;
            main.post(() -> showGeminiNote(n));
        }).start();
    }

    private void askPhotos() {
        String perm = Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_IMAGES"
                : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) {
            Aviso.make(this, "Ya tengo permiso para ver tus fotos", Toast.LENGTH_SHORT).show();
            return;
        }
        requestPermissions(new String[]{perm}, REQ_PHOTOS);
    }

    // ------------------------------------------------------------ Gemini

    private void openGeminiKeyPage() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")));
            Aviso.make(this, "Toca «Create API key», cópiala y pégala aquí.", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Aviso.make(this, "Abre aistudio.google.com/apikey en el navegador", Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------ respaldo gratis (Groq)

    private void showGroqNote(String text) {
        TextView n = findViewById(R.id.groqNote);
        if (n == null) return;
        java.util.List<String> saved = Groq.split(Prefs.get(this, Groq.KEY, ""));
        if (text == null) {
            if (saved.isEmpty()) {
                text = "";
            } else {
                StringBuilder b = new StringBuilder(saved.size() == 1 ? "● 1 clave guardada: " : "● " + saved.size() + " claves guardadas: ");
                for (int i = 0; i < saved.size(); i++) b.append(i == 0 ? "" : ", ").append(GeminiKeys.mask(saved.get(i)));
                b.append(". Si una se agota, sigo con la siguiente. Para agregar otra, pégala y toca Guardar.");
                text = b.toString();
            }
        }
        n.setText(text);
        n.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        Button clear = findViewById(R.id.btnGroqClear);
        if (clear != null) {
            clear.setText(saved.size() == 1 ? "Quitar la clave de Groq" : "Quitar las claves de Groq");
            clear.setVisibility(saved.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    private void saveGroqKey() {
        EditText et = findViewById(R.id.etGroq);
        final java.util.List<String> fresh = Groq.split(et.getText().toString());
        final java.util.List<String> saved = Groq.split(Prefs.get(this, Groq.KEY, ""));
        if (fresh.isEmpty()) {
            if (saved.isEmpty()) {
                showGroqNote("Pega tu clave primero. Toca «Sacar mi clave gratis de Groq» si no tienes una.");
            } else {
                showGroqNote(null);
                Aviso.make(this, "Pega otra clave para agregarla", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        addGroqKeys(fresh, saved);
    }

    private void clearGroqKeys() {
        final java.util.List<String> saved = Groq.split(Prefs.get(this, Groq.KEY, ""));
        if (saved.isEmpty()) { showGroqNote(null); return; }
        {
            new JDialog.Builder(this)
                    .setTitle(saved.size() == 1 ? "¿Quito el respaldo gratis?" : "¿Quito las " + saved.size() + " claves de Groq?")
                    .setMessage("Se borran de este teléfono. Si Gemini llega a su límite, te aviso como antes.")
                    .setNegativeButton("No", null)
                    .setPositiveButton("Quitar", (d, w) -> {
                        Prefs.set(this, Groq.KEY, "");
                        Groq.load(this);
                        showGroqNote(null);
                    })
                    .show();
        }
    }

    private void addGroqKeys(final java.util.List<String> fresh, final java.util.List<String> saved) {
        EditText et = findViewById(R.id.etGroq);
        java.util.List<String> all = new java.util.ArrayList<>(saved);
        for (String k : fresh) if (!all.contains(k)) all.add(k);
        while (all.size() > Groq.MAX_KEYS) all.remove(0);
        Prefs.set(this, Groq.KEY, android.text.TextUtils.join(",", all));
        Groq.load(this);
        et.setText("");
        showGroqNote(fresh.size() == 1 ? "Probando la clave..." : "Probando las claves...");
        new Thread(() -> {
            int ok = 0;
            for (String k : fresh) if (Groq.test(k)) ok++;
            final int good = ok;
            main.post(() -> {
                showGroqNote(null);
                TextView n = findViewById(R.id.groqNote);
                String head = good == fresh.size()
                        ? (fresh.size() == 1 ? "● Funciona. " : "● Las " + fresh.size() + " funcionan. ")
                        : good == 0 ? "○ La guardé, pero no respondió. Revisa que esté completa y que haya internet. "
                        : "○ Funcionan " + good + " de " + fresh.size() + ". Revisa las otras. ";
                if (n != null) n.setText(head + n.getText());
            });
        }).start();
    }

    private void openGroqKeyPage() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Groq.KEY_PAGE)));
            Aviso.make(this, "Entra con tu cuenta, toca «Create API Key», cópiala y pégala aquí.", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Aviso.make(this, "Abre console.groq.com/keys en el navegador", Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------ manejar apps

    private void onAppControl() {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            // Los contactos sirven para saber a qué número mandar el WhatsApp.
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, REQ_CONTACTS);
            return;
        }
        openAccessibilitySettings();
    }

    private void openAccessibilitySettings() {
        if (JuevesAccessibility.isEnabled(this)) {
            Aviso.make(this, "El manejo de apps ya está activado", Toast.LENGTH_SHORT).show();
            refreshAccess();
            return;
        }
        Aviso.make(this, "Busca Jueves (o Apps instaladas > Jueves) y actívalo", Toast.LENGTH_LONG).show();
        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
    }

    private void refreshAccess() {
        boolean on = JuevesAccessibility.isEnabled(this);
        boolean contacts = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED;
        accessNote.setText(on
                ? (contacts ? "● Activado" : "● Activado, pero sin permiso de contactos para WhatsApp")
                : "○ Desactivado");
        findViewById(R.id.btnAccess).setVisibility(on && contacts ? View.GONE : View.VISIBLE);
    }

    // ------------------------------------------------------------ voces

    private void setupVoices() {
        List<String> styles = new ArrayList<>();
        for (String[] st : Voices.STYLES) styles.add(st[0]);
        spStyle.setAdapter(adapter(styles));
        spStyle.setSelection(Voices.styleIndex(this));
        spStyle.setOnItemSelectedListener(new Picked(pos -> Prefs.set(this, Prefs.KEY_STYLE, Voices.STYLES[pos][0])));

        List<String> loading = new ArrayList<>();
        loading.add("Automática (la más natural)");
        spVoice.setAdapter(adapter(loading));
        voiceTest = new TextToSpeech(this, status -> {
            if (status != TextToSpeech.SUCCESS) return;
            Lang.applyTo(this, voiceTest);
            Voices.lang = Lang.active(this).code;
            List<Voice> voices = Voices.spanishVoices(voiceTest);
            List<String> labels = new ArrayList<>();
            labels.add("Automática (la más natural)");
            voiceNames.clear();
            voiceNames.add("");
            for (int i = 0; i < voices.size(); i++) {
                labels.add(Voices.label(voices.get(i), i));
                voiceNames.add(voices.get(i).getName());
            }
            voiceReady = true;
            main.post(() -> {
                spVoice.setAdapter(adapter(labels));
                int sel = voiceNames.indexOf(Prefs.get(this, Prefs.KEY_VOICE, ""));
                spVoice.setSelection(Math.max(0, sel));
                spVoice.setOnItemSelectedListener(new Picked(pos ->
                        Prefs.set(this, Prefs.KEY_VOICE, voiceNames.get(pos))));
            });
        });
    }


    // ------------------------------------------------------------ voces mejores (Piper)

    private boolean samplePlaying;

    /** Lo que muestra el índice de Ajustes: el personaje y, si hay, la voz mejor que usa. */
    private String voiceSummary() {
        String name = Characters.ALL[Characters.current(this)].name;
        String g = GeminiVoice.chosen(this);
        if (!g.isEmpty() && !GeminiKeys.all(this).isEmpty()) return name + " · voz " + g + " de Gemini";
        NeuralVoice.V v = NeuralVoice.find(NeuralVoice.chosen(this));
        return v == null ? name : name + " · voz de " + v.title;
    }

    /** Prueba con la voz mejor si hay una elegida. Devuelve false para que use la del teléfono. */
    private boolean speakNeural(String text) {
        if (NeuralVoice.chosen(this).isEmpty()) return false;
        if ((NeuralVoice.speaking() || GeminiVoice.speaking()) && !samplePlaying) return true;   // Jueves está hablando: no lo cortes
        if (voiceTest != null) voiceTest.stop();
        samplePlaying = true;
        return NeuralVoice.speak(this, text, new NeuralVoice.Listener() {
            @Override
            public void onBeat() {
            }

            @Override
            public void onDone() {
                samplePlaying = false;
            }

            @Override
            public void onError() {
                samplePlaying = false;
                main.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Aviso.make(MainActivity.this, "Esa voz no me funcionó en este teléfono. Te hablo con la del teléfono.",
                            Toast.LENGTH_LONG).show();
                    if (voiceReady) {
                        Lang.applyTo(MainActivity.this, voiceTest);
                        Voices.apply(MainActivity.this, voiceTest);
                        sampleSay(text, TextToSpeech.QUEUE_FLUSH, null, "prueba");
                    }
                });
            }
        });
    }

    private boolean allGeminiVoices;
    private String geminiPlaying = "";

    /**
     * La caja «Voces de Gemini»: Charon, Kore, Puck… cada una con Oír y Usar. Hablan con tu clave
     * gratis; cuando se acaba el cupo, Jueves sigue con la voz de arriba sin que hagas nada.
     */
    private void buildGeminiVoices() {
        LinearLayout list = findViewById(R.id.geminiVoiceList);
        TextView note = findViewById(R.id.geminiVoiceNote);
        if (list == null || note == null) return;
        list.removeAllViews();
        boolean key = !GeminiKeys.all(this).isEmpty();
        String using = GeminiVoice.chosen(this);
        String rest = GeminiVoice.restText(this);
        if (!key) {
            note.setText("Las voces más naturales, las mismas de Gemini. Necesitan tu clave gratis de Gemini (Ajustes > Inteligencia).");
        } else if (using.isEmpty()) {
            note.setText("Las voces más naturales, con tu clave de Gemini. El plan gratis da pocas respuestas habladas por día: "
                    + "cuando se acaban, Jueves sigue solo con la voz de arriba. Cada muestra gasta cupo una sola vez.");
        } else {
            note.setText("Jueves habla con " + using + " de Gemini" + (rest.isEmpty() ? "" : " (" + rest + ")")
                    + ". Si se acaba el cupo o no hay internet, sigue con la voz de arriba.");
        }
        list.addView(geminiVoiceRow(null, "No usar", "Solo la voz de arriba", using.isEmpty(), key));
        int shown = 0;
        for (String[] v : GeminiVoice.VOICES) {
            boolean on = v[0].equals(using);
            if (!allGeminiVoices && shown >= 10 && !on) continue;
            list.addView(setDivider());
            list.addView(geminiVoiceRow(v[0], v[0], v[1] + (v[2].equals("m") ? " · grave" : " · aguda"), on, key));
            shown++;
        }
        if (!allGeminiVoices) {
            TextView more = pill("Ver las " + GeminiVoice.VOICES.length + " voces", false);
            more.setOnClickListener(x -> {
                allGeminiVoices = true;
                buildGeminiVoices();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(38));
            lp.topMargin = dp(10);
            list.addView(more, lp);
        }
    }

    private View geminiVoiceRow(String name, String title, String sub, boolean inUse, boolean key) {
        boolean saved = name != null && GeminiVoice.sampleFile(this, name).isFile();
        LinearLayout row = setRow(name == null ? R.drawable.ic_mic : R.drawable.ic_speaker, title,
                sub + (saved ? " · muestra guardada" : ""), false);
        if (name != null && (key || saved)) {
            TextView hear = pill(name.equals(geminiPlaying) ? "Sonando…" : "Oír", false);
            hear.setContentDescription("Oír la voz " + name);
            hear.setOnClickListener(x -> playGeminiSample(name));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(34));
            lp.rightMargin = dp(6);
            row.addView(hear, lp);
        }
        TextView act = pill(inUse ? "En uso" : "Usar", inUse);
        if (!inUse) {
            act.setOnClickListener(x -> {
                if (name != null && !key) {
                    showPage(3, false);
                    openSettingsSection(4, false);
                    Aviso.make(this, "Primero pega tu clave gratis de Gemini", Toast.LENGTH_LONG).show();
                    return;
                }
                GeminiVoice.choose(this, name);
                Sounds.play(this, Sounds.PICK);
                buildGeminiVoices();
                buildSettingsIndex();
                if (name != null) playGeminiSample(name);
            });
        }
        row.addView(act, new LinearLayout.LayoutParams(-2, dp(34)));
        return row;
    }

    private void playGeminiSample(String name) {
        if (!geminiPlaying.isEmpty()) {
            GeminiVoice.stop();
            boolean same = geminiPlaying.equals(name);
            geminiPlaying = "";
            buildGeminiVoices();
            if (same) return;
        }
        if (mutedNote()) return;
        if (voiceTest != null) voiceTest.stop();
        NeuralVoice.stop();
        boolean saved = GeminiVoice.sampleFile(this, name).isFile();
        geminiPlaying = name;
        boolean started = GeminiVoice.sample(this, name, new GeminiVoice.Listener() {
            @Override
            public void onBeat() {
            }

            @Override
            public void onDone() {
                geminiPlaying = "";
                if (!isFinishing()) buildGeminiVoices();
            }

            @Override
            public void onError() {
                geminiPlaying = "";
                if (isFinishing()) return;
                buildGeminiVoices();
                String rest = GeminiVoice.restText(MainActivity.this);
                Aviso.make(MainActivity.this, !rest.isEmpty()
                        ? "Gemini no tiene cupo de voz ahora (" + rest + "). Prueba más tarde."
                        : "No pude traer la voz. Revisa tu internet y tu clave de Gemini.", Toast.LENGTH_LONG).show();
            }
        });
        if (!started) {
            geminiPlaying = "";
            Aviso.make(this, "Primero pega tu clave gratis de Gemini", Toast.LENGTH_LONG).show();
        } else if (!saved) {
            Aviso.make(this, "Pidiendo la voz " + name + " a Gemini…", Toast.LENGTH_SHORT).show();
        }
        buildGeminiVoices();
    }

    /** La caja «Voces mejores»: la del teléfono y cada voz Piper con Bajar, Usar o Borrar. */
    private void buildNeuralVoices() {
        LinearLayout list = findViewById(R.id.neuralList);
        TextView note = findViewById(R.id.neuralNote);
        if (list == null || note == null) return;
        list.removeAllViews();
        if (!NeuralVoice.supported()) {
            note.setText("Tu teléfono no puede usar estas voces: piden un teléfono de 64 bits. Jueves sigue con la voz del teléfono, que funciona igual.");
            return;
        }
        boolean spanish = Lang.active(this).isSpanish();
        note.setText(spanish
                ? "Voces mucho más naturales que suenan dentro de Jueves, sin internet. Se bajan una sola vez (mejor con wifi)."
                : "Estas voces hablan solo en español. Con " + Lang.chosen(this).own + " Jueves usa la voz del teléfono.");
        String using = Prefs.get(this, NeuralVoice.KEY, "");
        if (using.isEmpty() || NeuralVoice.find(using) == null || !NeuralVoice.installed(this, using)) using = "";
        if (spanish && !using.isEmpty())
            note.setText("Jueves habla con la voz " + NeuralVoice.find(using).title
                    + ", sin internet. La voz del teléfono de arriba queda de respaldo por si algo falla.");

        list.addView(neuralRow(null, "Voz del teléfono", "La de siempre, sin bajar nada", using.isEmpty()));
        for (NeuralVoice.V v : NeuralVoice.ALL) {
            list.addView(setDivider());
            list.addView(neuralRow(v, v.title, v.sub, v.id.equals(using)));
        }
    }

    private View neuralRow(NeuralVoice.V v, String title, String sub, boolean inUse) {
        boolean have = v == null || NeuralVoice.installed(this, v.id);
        boolean busy = v != null && v.id.equals(NeuralVoice.downloading);
        String value = v == null ? sub : sub + " · " + (have ? "lista en el teléfono" : v.mb + " MB");
        LinearLayout row = setRow(v == null ? R.drawable.ic_mic : R.drawable.ic_speaker, title, value, false);

        if (v != null && have && !inUse) {
            TextView del = pill("Borrar", false);
            del.setContentDescription("Borrar la voz " + title);
            del.setOnClickListener(x -> new JDialog.Builder(this)
                    .setTitle("¿Borrar la voz " + title + "?")
                    .setMessage("Libera unos " + (v.mb + 40) + " MB. La puedes volver a bajar cuando quieras.")
                    .setPositiveButton("Borrar", (d, w) -> {
                        NeuralVoice.delete(this, v.id);
                        buildNeuralVoices();
                    })
                    .setNegativeButton("Cancelar", null)
                    .show());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(34));
            lp.rightMargin = dp(6);
            row.addView(del, lp);
        }

        TextView act;
        if (inUse) {
            act = pill("En uso", true);
        } else if (busy) {
            act = pill("Bajando…", false);
            act.setOnClickListener(x -> NeuralVoice.cancelDownload());
            act.setContentDescription("Cancelar la descarga");
            neuralBusy = act;
        } else if (have) {
            act = pill("Usar", false);
            act.setOnClickListener(x -> {
                NeuralVoice.choose(this, v == null ? "" : v.id);
                if (v != null) NeuralVoice.warmUp(this);
                else NeuralVoice.release();
                Sounds.play(this, Sounds.PICK);
                buildNeuralVoices();
                if (Lang.active(this).isSpanish()) speakSample(Characters.current(this));
            });
        } else {
            act = pill("Bajar", false);
            act.setOnClickListener(x -> startNeuralDownload(v));
        }
        row.addView(act, new LinearLayout.LayoutParams(-2, dp(34)));
        return row;
    }

    private TextView neuralBusy;

    private TextView pill(String text, boolean on) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13.5f);
        t.setTypeface(Fonts.medium(this));
        t.setGravity(android.view.Gravity.CENTER);
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setBackgroundResource(R.drawable.chip_select);
        t.setSelected(on);
        t.setTextColor(on ? getColor(R.color.accent) : 0xFFE6F4F7);
        return t;
    }

    private void startNeuralDownload(NeuralVoice.V v) {
        if (!NeuralVoice.downloading.isEmpty()) {
            Aviso.make(this, "Ya estoy bajando otra voz. Espera que termine.", Toast.LENGTH_SHORT).show();
            return;
        }
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        boolean metered = cm != null && cm.isActiveNetworkMetered();
        String msg = "Pesa unos " + v.mb + " MB y se baja una sola vez desde GitHub, donde están publicadas estas voces libres."
                + " Solo se pide el archivo: no se manda nada tuyo."
                + (metered ? "\n\nEstás con datos móviles. Mejor espera a tener wifi." : "");
        new JDialog.Builder(this)
                .setTitle("¿Bajar la voz " + v.title + "?")
                .setMessage(msg)
                .setPositiveButton("Bajar", (d, w) -> {
                    NeuralVoice.download(this, v, new NeuralVoice.Progress() {
                        @Override
                        public void at(int percent) {
                            if (neuralBusy != null && neuralBusy.isAttachedToWindow())
                                neuralBusy.setText(percent >= NeuralVoice.PREPARING ? "Preparando…" : percent + " % · Cancelar");
                        }

                        @Override
                        public void done(String error) {
                            neuralBusy = null;
                            if (isFinishing() || isDestroyed()) return;
                            if (error == null) {
                                NeuralVoice.choose(MainActivity.this, v.id);
                                NeuralVoice.warmUp(MainActivity.this);
                                Sounds.play(MainActivity.this, Sounds.PICK);
                                Aviso.make(MainActivity.this, "Lista. Jueves ya habla con la voz " + v.title + ".", Toast.LENGTH_LONG).show();
                            } else {
                                Aviso.make(MainActivity.this, error, Toast.LENGTH_LONG).show();
                            }
                            buildNeuralVoices();
                            if (error == null && Lang.active(MainActivity.this).isSpanish())
                                speakSample(Characters.current(MainActivity.this));
                        }
                    });
                    buildNeuralVoices();
                })
                .setNegativeButton("Ahora no", null)
                .show();
    }

    private void testVoice() {
        if (!voiceReady && NeuralVoice.chosen(this).isEmpty()) {
            Aviso.make(this, "La voz todavía se está cargando", Toast.LENGTH_SHORT).show();
            return;
        }
        int i = Characters.current(this);
        speakSample(i);
    }

    // ------------------------------------------------------------ personajes

    private final List<EyesView> charEyes = new ArrayList<>();
    private final List<LinearLayout> charCards = new ArrayList<>();
    private final List<TextView> charBadges = new ArrayList<>();

    /** Las tarjetas de personajes en Ajustes: dos por fila, con sus ojos moviéndose. */
    private void setupCharacters() {
        LinearLayout grid = findViewById(R.id.charGrid);
        if (grid == null) return;
        grid.removeAllViews();
        charEyes.clear();
        charCards.clear();
        charBadges.clear();
        LinearLayout row = null;
        for (int i = 0; i < Characters.ALL.length; i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rp.topMargin = dp(10);
                grid.addView(row, rp);
            }
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (i % 2 == 1) cp.leftMargin = dp(10);
            row.addView(charCard(i), cp);
        }
        markCharacter();
        EyesView chat = findViewById(R.id.chatEyes);
        if (chat != null) {
            chat.setBackdrop(false);
            chat.setCharacter(Characters.ALL[Characters.current(this)]);
        }
    }

    private LinearLayout charCard(int i) {
        Characters.Char ch = Characters.ALL[i];
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(6), dp(6), dp(6), dp(12));
        FrameLayout top = new FrameLayout(this);
        EyesView eyes = new EyesView(this);
        eyes.setCharacter(ch);
        top.addView(eyes, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(84)));
        // elegido: un circulito con un visto, del color del personaje
        TextView badge = new TextView(this);
        badge.setText("✓");
        badge.setGravity(android.view.Gravity.CENTER);
        badge.setTypeface(Fonts.medium(this));
        badge.setTextSize(11);
        badge.setTextColor(0xFF03080D);
        android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
        pill.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        pill.setColor(ch.color);
        badge.setBackground(pill);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(dp(20), dp(20),
                android.view.Gravity.TOP | android.view.Gravity.END);
        bp.setMargins(0, dp(7), dp(7), 0);
        top.addView(badge, bp);
        card.addView(top);

        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(8), dp(10), dp(8), 0);
        TextView name = new TextView(this);
        name.setText(ch.name);
        name.setTypeface(Fonts.medium(this));
        name.setTextSize(15);
        name.setTextColor(getColor(R.color.text));
        words.addView(name);
        TextView line = new TextView(this);
        line.setText(ch.line);
        line.setTextSize(12.5f);
        line.setTextColor(getColor(R.color.muted));
        line.setPadding(0, dp(2), 0, 0);
        words.addView(line);
        card.addView(words);

        card.setOnClickListener(v -> {
            press(v);
            Sounds.play(this, Sounds.PICK);
            Characters.choose(this, i);
            showPersonaAbout();
            if (spStyle != null) spStyle.setSelection(Voices.styleIndex(this));
            markCharacter();
            EyesView chat = findViewById(R.id.chatEyes);
            if (chat != null) chat.setCharacter(ch);
            EyesView hero = findViewById(R.id.chatHeroEyes);
            if (hero != null) hero.setCharacter(ch);
            speakSample(i);
        });
        charEyes.add(eyes);
        charCards.add(card);
        charBadges.add(badge);
        return card;
    }

    /** Cada personaje en su cuadro; el elegido con borde de su color y un visto. */
    private void markCharacter() {
        int sel = Characters.current(this);
        for (int k = 0; k < charCards.size(); k++) {
            boolean on = k == sel;
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setCornerRadius(dp(20));
            g.setColor(on ? 0xFF13212B : getColor(R.color.surface2));
            g.setStroke(on ? dp(1.5f) : dp(1), on ? Characters.ALL[k].color : 0xFF2A3D4B);
            charCards.get(k).setBackground(g);
            charBadges.get(k).setVisibility(on ? View.VISIBLE : View.GONE);
            charEyes.get(k).setDim(!on);
        }
        TextView about = findViewById(R.id.charAbout);
        if (about != null) {
            Characters.Char ch = Characters.ALL[sel];
            about.setText(ch.name + ": " + ch.about);
        }
    }

    // ------------------------------------------------------------ idioma

    private final List<LinearLayout> langRows = new ArrayList<>();

    /** Ajustes > Idioma: una fila por idioma, cada una en su cuadro, la elegida marcada. */
    private void setupLanguages() {
        LinearLayout list = findViewById(R.id.langList);
        if (list == null) return;
        list.removeAllViews();
        langRows.clear();
        for (Lang.L l : Lang.ALL) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);
            row.setLayoutParams(lp);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView own = new TextView(this);
            own.setText(l.own);
            own.setTextColor(getColor(R.color.text));
            own.setTextSize(16);
            TextView es = new TextView(this);
            es.setText(l.isSpanish() ? "Como siempre" : Character.toUpperCase(l.spanish.charAt(0)) + l.spanish.substring(1));
            es.setTextColor(getColor(R.color.muted));
            es.setTextSize(13);
            texts.addView(own);
            texts.addView(es);
            TextView ok = new TextView(this);
            ok.setText("✓");
            ok.setTextColor(getColor(R.color.accent));
            ok.setTextSize(18);
            row.addView(texts);
            row.addView(ok);
            row.setTag(ok);
            row.setOnClickListener(v -> {
                Lang.set(this, l.code);
                Sounds.play(this, Sounds.PICK);
                markLanguage();
                if (voiceTest != null) voiceTest.shutdown();
                voiceReady = false;
                setupVoices();   // las voces del teléfono para el idioma nuevo
                buildNeuralVoices();
            });
            list.addView(row);
            langRows.add(row);
        }
        markLanguage();
    }

    private void markLanguage() {
        Lang.L chosen = Lang.chosen(this);
        for (int k = 0; k < langRows.size(); k++) {
            boolean on = Lang.ALL[k] == chosen;
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setCornerRadius(dp(18));
            g.setColor(on ? 0xFF13212B : getColor(R.color.surface2));
            g.setStroke(on ? dp(1.5f) : dp(1), on ? getColor(R.color.accent) : 0xFF2A3D4B);
            langRows.get(k).setBackground(g);
            ((View) langRows.get(k).getTag()).setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        }
        TextView note = findViewById(R.id.langNote);
        if (note == null) return;
        boolean key = !Prefs.get(this, Prefs.KEY_GEMINI, "").isEmpty();
        if (chosen.isSpanish()) {
            note.setText("«Oye jueves» y «cállate» se dicen en español en todos los idiomas.");
        } else if (!key) {
            note.setText("Para hablar en " + chosen.spanish + " Jueves usa Gemini. Pon tu clave gratis más arriba; "
                    + "mientras tanto sigue en español.");
        } else {
            note.setText("Listo: te escucha y te responde en " + chosen.spanish + ". «Oye jueves» y «cállate» "
                    + "se siguen diciendo en español. Si no suena bien, toca «Descargar más voces» y baja la voz de "
                    + chosen.spanish + ".");
        }
    }

    /** El personaje dice su frase y sus ojos "hablan" mientras tanto. */
    private void showPersonaAbout() {
        TextView about = findViewById(R.id.personaAbout);
        if (about == null) return;
        if (Personality.followsCharacter(this)) {
            int now = Personality.current(this);
            about.setText("Cada personaje trae la suya. Ahora: " + Personality.NAMES[now] + ". " + Personality.ABOUT[now]);
        } else {
            about.setText(Personality.ABOUT[Personality.current(this)]);
        }
    }

    private void speakSample(int i) {
        Characters.Char ch = Characters.ALL[i];
        // Con una personalidad propia elegida, el personaje se presenta con esa forma de hablar.
        String text = Personality.followsCharacter(this) || Personality.current(this) == ch.persona
                ? ch.sample : Personality.hello(Personality.current(this));
        speakLine(text, i);
    }

    /** Con Jueves silenciado no suena ni la muestra; lo dice una vez por pantalla para que no parezca roto. */
    private long mutedToldAt;

    private boolean mutedNote() {
        if (!Mute.on(this)) return false;
        long now = System.currentTimeMillis();
        if (now - mutedToldAt > 8000) {
            mutedToldAt = now;
            Aviso.make(this, "Jueves está silenciado, así que no suena nada. Actívalo en Inicio para escucharlo.", Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    /** La voz del teléfono para las muestras de Ajustes, callada si Jueves está silenciado. */
    private void sampleSay(String text, int mode, Bundle params, String id) {
        if (voiceTest == null || Mute.on(this)) return;
        voiceTest.speak(text, mode, params, id);
    }

    /** Dice una frase de prueba con la voz elegida y mueve los ojos del personaje. */
    private void speakLine(String sample, int i) {
        long ms = 600 + sample.length() * 70L;
        if (i < charEyes.size()) charEyes.get(i).talkFor(ms);
        EyesView chat = findViewById(R.id.chatEyes);
        if (chat != null) chat.talkFor(ms);
        if (mutedNote()) return;
        Lang.L lang = Lang.active(this);
        if (speakNeural(lang.isSpanish() ? sample : lang.hello)) return;
        if (!voiceReady) return;
        Lang.applyTo(this, voiceTest);
        Voices.apply(this, voiceTest);
        sampleSay(lang.isSpanish() ? sample : lang.hello, TextToSpeech.QUEUE_FLUSH, null, "prueba");
    }

    /** Abre la pantalla de Android para bajar más voces en español. */
    private void moreVoices() {
        Intent install = new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(install);
            Aviso.make(this, "Elige " + Lang.chosen(this).own + " y descarga las voces que quieras. Después vuelve a Jueves.",
                    Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            try {
                startActivity(new Intent("com.android.settings.TTS_SETTINGS"));
            } catch (Exception e2) {
                Aviso.make(this, "Ve a Ajustes > Sistema > Idiomas > Salida de texto a voz",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private ArrayAdapter<String> adapter(List<String> items) {
        ArrayAdapter<String> a = new ArrayAdapter<>(this, R.layout.spinner_item, items);
        a.setDropDownViewResource(R.layout.spinner_drop);
        return a;
    }

    private interface OnPick {
        void picked(int position);
    }

    private static final class Picked implements AdapterView.OnItemSelectedListener {
        private final OnPick pick;

        Picked(OnPick pick) {
            this.pick = pick;
        }

        @Override
        public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
            pick.picked(position);
        }

        @Override
        public void onNothingSelected(AdapterView<?> parent) {
        }
    }
}
