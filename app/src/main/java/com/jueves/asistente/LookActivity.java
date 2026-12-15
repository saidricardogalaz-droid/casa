package com.jueves.asistente;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Size;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * La cámara de Jueves: ves la cámara en vivo, le preguntas por voz qué es lo que apuntas y te
 * contesta hablando, en una conversación seguida. Saca fotos, graba videos y cambia entre la cámara
 * de atrás y la de adelante (también por voz). Con el modo «casa» le muestras tu casa pieza por
 * pieza y recuerda qué hay en cada una (solo el texto, en este teléfono).
 *
 * Lo que ve va a Gemini con tu clave solo cuando le preguntas algo o guardas una pieza: una imagen
 * por pregunta, no un video entero, para cuidar el cupo gratis.
 */
public class LookActivity extends Activity {

    static final String EXTRA_MODE = "modo";
    static final String MODE_HOME = "casa";
    /** Señas: la cámara de adelante mira tu mano y Jueves hace lo que le indicas, sin tocar ni hablar. */
    static final String MODE_SIGNS = "senas";
    static final String EXTRA_ASK = "pregunta";

    private static final int REQ_PERMS = 41;

    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread camThread;
    private Handler cam;

    private TextureView preview;
    private TextView answer, status, title, recBadge;
    private ImageView micIcon;
    private View micButton, flipButton, shotButton, videoButton;
    private LinearLayout chips;

    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader jpegReader;
    private MediaRecorder recorder;
    private Uri videoUri;
    private ParcelFileDescriptor videoFd;
    private File videoFile;
    private Size previewSize, videoSize;
    private int sensorDeg = 90;
    private boolean front;
    private boolean recording;
    private long recordStart;

    private SpeechRecognizer recognizer;
    private Speaker speaker;
    private boolean listening, thinking, conversation, closed;
    private boolean homeMode, signMode;
    private CommandHandler commands;
    private String pendingRoom;
    private final List<String[]> talk = new ArrayList<>();   // {quien, texto}

    static void open(Context c, boolean home) {
        Intent i = new Intent(c, LookActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (home) i.putExtra(EXTRA_MODE, MODE_HOME);
        c.startActivity(i);
    }

    static void openSigns(Context c) {
        c.startActivity(new Intent(c, LookActivity.class).putExtra(EXTRA_MODE, MODE_SIGNS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        CrashLog.install(this);
        if (b == null) Sounds.play(this, Sounds.OPEN);
        homeMode = MODE_HOME.equals(getIntent().getStringExtra(EXTRA_MODE));
        signMode = MODE_SIGNS.equals(getIntent().getStringExtra(EXTRA_MODE));
        front = signMode || Prefs.on(this, "look_front", false) && !homeMode;
        if (signMode) commands = new CommandHandler(this, false);
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        w.setStatusBarColor(Color.BLACK);
        w.setNavigationBarColor(Color.BLACK);
        build();
        speaker = new Speaker(this);
        speaker.warmUp();
        conversation = Prefs.on(this, "look_seguido", true);
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.CAMERA);
        if (!signMode && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.RECORD_AUDIO);
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), REQ_PERMS);
        hello();
    }

    private void hello() {
        if (signMode) {
            answer.setText("Apoya el teléfono con la pantalla hacia ti y muéstrame una seña, un papel escrito o un objeto. "
                    + "Te digo lo que entendí: asiente con la cabeza para hacerlo o niega para cancelar.");
            status.setText(Prefs.get(this, Prefs.KEY_GEMINI, "").isEmpty() && GeminiKeys.all(this).isEmpty() && !Groq.hasKey()
                    ? "Para entender señas necesito una clave de Gemini (Ajustes, Inteligencia)."
                    : "Mirando…");
            return;
        }
        String hi = homeMode
                ? "Muéstrame tu casa pieza por pieza. Dime «esta es la cocina» o toca Guardar pieza, y recuerdo lo que hay."
                : "Apunta a algo y pregúntame qué es. Sigo escuchando después de responder; di «gracias» para parar.";
        answer.setText(hi);
        status.setText(Prefs.get(this, Prefs.KEY_GEMINI, "").isEmpty() && GeminiKeys.all(this).isEmpty()
                ? "Para que te diga qué ve necesito una clave de Gemini (Ajustes, Inteligencia). Fotos y videos funcionan igual."
                : "Toca el micrófono o una sugerencia.");
    }

    // ------------------------------------------------------------------ pantalla

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private GradientDrawable round(int color, int radius, int stroke, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        if (stroke > 0) g.setStroke(stroke, strokeColor);
        return g;
    }

    private View roundButton(int icon, String desc, int size, boolean primary, View.OnClickListener l) {
        FrameLayout f = new FrameLayout(this);
        int accent = getColor(R.color.accent);
        f.setBackground(primary ? round(accent, size / 2, 0, 0)
                : round(0x99061520, size / 2, dp(1), (accent & 0x00FFFFFF) | 0x66000000));
        ImageView i = new ImageView(this);
        i.setImageResource(icon);
        i.setImageTintList(ColorStateList.valueOf(primary ? 0xFF021418 : Color.WHITE));
        f.addView(i, new FrameLayout.LayoutParams(size * 11 / 24, size * 11 / 24, Gravity.CENTER));
        f.setContentDescription(desc);
        f.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            l.onClick(v);
        });
        f.setTag(i);
        return f;
    }

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        preview = new TextureView(this);
        root.addView(preview, new FrameLayout.LayoutParams(-1, -1));
        preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) {
                openCamera();
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {
                fit();
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture s) {
            }
        });

        // Arriba: cerrar, título y cambiar de cámara
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(14), dp(30), dp(14), dp(10));
        top.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xCC000000, 0x00000000}));
        top.addView(roundButton(R.drawable.ic_close, "Cerrar", dp(42), false, v -> finish()),
                new LinearLayout.LayoutParams(dp(42), dp(42)));
        title = new TextView(this);
        title.setText(signMode ? "SEÑAS" : homeMode ? "RECORRIDO DE TU CASA" : "JUEVES MIRA");
        title.setTypeface(Fonts.wide(this));
        title.setTextColor(Color.WHITE);
        title.setTextSize(12);
        title.setLetterSpacing(0.14f);
        title.setGravity(Gravity.CENTER);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        flipButton = roundButton(R.drawable.ic_flip, "Cambiar de cámara", dp(42), false, v -> flip());
        top.addView(flipButton, new LinearLayout.LayoutParams(dp(42), dp(42)));
        root.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        recBadge = new TextView(this);
        recBadge.setTextColor(Color.WHITE);
        recBadge.setTypeface(Fonts.mono(this));
        recBadge.setTextSize(13);
        recBadge.setPadding(dp(12), dp(5), dp(12), dp(5));
        recBadge.setBackground(round(0xE6D7263D, dp(14), 0, 0));
        recBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        rlp.topMargin = dp(86);
        root.addView(recBadge, rlp);

        // Abajo: lo que dice Jueves, sugerencias y botones
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(14), dp(40), dp(14), dp(22));
        bottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xF2000000, 0xB3000000, 0x00000000}));

        answer = new TextView(this);
        answer.setTextColor(Color.WHITE);
        answer.setTextSize(16);
        answer.setLineSpacing(0, 1.18f);
        answer.setPadding(dp(16), dp(12), dp(16), dp(12));
        answer.setBackgroundResource(R.drawable.bubble_jueves);
        answer.setMaxLines(7);
        answer.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bottom.addView(answer, new LinearLayout.LayoutParams(-1, -2));

        status = new TextView(this);
        status.setTextColor(getColor(R.color.muted));
        status.setTextSize(12.5f);
        status.setPadding(dp(4), dp(8), dp(4), dp(8));
        bottom.addView(status);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(this);
        hs.addView(chips);
        bottom.addView(hs, new LinearLayout.LayoutParams(-1, -2));
        if (signMode) {
            chip("Cancelar", this::cancelSign);
            chip("Ejemplos de señas", () -> answer.setText("Pulgar arriba: sí. Tres dedos y tocarte la muñeca: alarma o "
                    + "temporizador de 3 minutos. Apuntar a la lámpara: prender la luz. Dedo en los labios: silenciar. "
                    + "Mano como visera: el clima. Como tocar guitarra: música. Palma abierta quieta: alto."));
        } else if (homeMode) {
            chip("Guardar esta pieza", () -> saveRoom(null));
            chip("¿Qué piezas conoces?", () -> showRooms());
            chip("¿Qué hay aquí?", () -> ask("¿Qué hay en esta pieza?"));
        } else {
            chip("¿Qué es esto?", () -> ask("¿Qué es esto?"));
            chip("Léeme lo que dice", () -> ask("Léeme el texto que se ve, tal cual."));
            chip("¿Cuánto cuesta algo así?", () -> ask("¿Cuánto cuesta más o menos algo así? Da un rango aproximado y aclara que es una estimación."));
            chip("Recorrido de la casa", () -> {
                finish();
                open(this, true);
            });
        }

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        row.setPadding(0, dp(12), 0, 0);
        shotButton = roundButton(R.drawable.ic_camera, "Sacar foto", dp(56), false, v -> takePhoto());
        micButton = roundButton(R.drawable.ic_mic, "Hablar", dp(76), true, v -> {
            if (listening) stopListening();
            else if (speaker != null && thinking) status.setText("Estoy pensando…");
            else {
                speaker.stop();
                listen();
            }
        });
        micIcon = (ImageView) micButton.getTag();
        videoButton = roundButton(R.drawable.ic_video, "Grabar video", dp(56), false, v -> toggleVideo());
        LinearLayout.LayoutParams side = new LinearLayout.LayoutParams(dp(56), dp(56));
        side.leftMargin = side.rightMargin = dp(22);
        row.addView(shotButton, side);
        row.addView(micButton, new LinearLayout.LayoutParams(dp(76), dp(76)));
        row.addView(videoButton, new LinearLayout.LayoutParams(side));
        bottom.addView(row);
        if (signMode) {
            row.setVisibility(View.GONE);
            flipButton.setVisibility(View.INVISIBLE);
            signRing = new View(this);
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setStroke(dp(3), getColor(R.color.accent));
            signRing.setBackground(ring);
            signRing.setAlpha(0.35f);
            FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(dp(220), dp(220), Gravity.CENTER);
            root.addView(signRing, rl);
        }
        root.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        setContentView(root);
    }

    private void chip(String text, Runnable r) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(13.5f);
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        int accent = getColor(R.color.accent);
        t.setBackground(round(0x99061520, dp(18), dp(1), (accent & 0x00FFFFFF) | 0x66000000));
        t.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            r.run();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(8);
        chips.addView(t, lp);
    }

    // ------------------------------------------------------------------ cámara

    @Override
    protected void onResume() {
        super.onResume();
        closed = false;
        if (AssistantService.running) {
            startService(new Intent(this, AssistantService.class).setAction(AssistantService.ACTION_YIELD));
        }
        if (camThread == null) {
            camThread = new HandlerThread("jueves-camara");
            camThread.start();
            cam = new Handler(camThread.getLooper());
        }
        if (preview.isAvailable()) openCamera();
        if (signMode) main.postDelayed(watch, 1200);
    }

    @Override
    protected void onPause() {
        closed = true;
        main.removeCallbacks(watch);
        cancelSign();
        if (recording) stopVideo();
        stopListening();
        if (speaker != null) speaker.stop();
        closeCamera();
        if (camThread != null) {
            camThread.quitSafely();
            camThread = null;
            cam = null;
        }
        if (AssistantService.running) {
            startService(new Intent(this, AssistantService.class).setAction(AssistantService.ACTION_RESUME));
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (recognizer != null) recognizer.destroy();
        recognizer = null;
        if (speaker != null) speaker.shutdown();
        super.onDestroy();
    }

    private String cameraId(CameraManager m) throws CameraAccessException {
        String fallback = null;
        for (String id : m.getCameraIdList()) {
            Integer f = m.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
            if (f == null) continue;
            if (fallback == null) fallback = id;
            if (front && f == CameraCharacteristics.LENS_FACING_FRONT) return id;
            if (!front && f == CameraCharacteristics.LENS_FACING_BACK) return id;
        }
        return fallback;
    }

    /** El tamaño más grande que no pasa del límite y tiene la forma 16:9 o 4:3. */
    static Size pick(Size[] sizes, int maxLong, boolean wide) {
        Size best = null;
        for (Size s : sizes) {
            int l = Math.max(s.getWidth(), s.getHeight()), sh = Math.min(s.getWidth(), s.getHeight());
            if (l > maxLong) continue;
            float r = (float) l / sh;
            boolean ok = wide ? Math.abs(r - 16f / 9f) < 0.05f : Math.abs(r - 4f / 3f) < 0.05f;
            if (!ok) continue;
            if (best == null || (long) s.getWidth() * s.getHeight() > (long) best.getWidth() * best.getHeight())
                best = s;
        }
        if (best == null) {
            for (Size s : sizes) {
                if (Math.max(s.getWidth(), s.getHeight()) > maxLong) continue;
                if (best == null || (long) s.getWidth() * s.getHeight() > (long) best.getWidth() * best.getHeight())
                    best = s;
            }
        }
        return best != null ? best : sizes[0];
    }

    private void openCamera() {
        if (closed || device != null || cam == null) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        CameraManager m = getSystemService(CameraManager.class);
        try {
            String id = cameraId(m);
            if (id == null) {
                status.setText("Este teléfono no tiene una cámara que pueda usar.");
                return;
            }
            CameraCharacteristics ch = m.getCameraCharacteristics(id);
            Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorDeg = so == null ? 90 : so;
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            previewSize = pick(map.getOutputSizes(SurfaceTexture.class), 1920, true);
            videoSize = pick(map.getOutputSizes(MediaRecorder.class), 1920, true);
            Size photo = pick(map.getOutputSizes(ImageFormat.JPEG), 4096, false);
            jpegReader = ImageReader.newInstance(photo.getWidth(), photo.getHeight(), ImageFormat.JPEG, 2);
            jpegReader.setOnImageAvailableListener(this::savePhoto, cam);
            main.post(this::fit);
            m.openCamera(id, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice d) {
                    if (closed) {
                        d.close();
                        return;
                    }
                    device = d;
                    startPreview(false);
                }

                @Override
                public void onDisconnected(CameraDevice d) {
                    d.close();
                    device = null;
                }

                @Override
                public void onError(CameraDevice d, int error) {
                    d.close();
                    device = null;
                    main.post(() -> status.setText("La cámara está ocupada por otra app. Ciérrala y vuelve a intentar."));
                }
            }, cam);
        } catch (Throwable e) {
            CrashLog.note(this, e);
            status.setText("No pude abrir la cámara.");
        }
    }

    /** La vista de la cámara llena la pantalla sin deformarse (corta los bordes que sobran). */
    private void fit() {
        if (previewSize == null) return;
        float vw = preview.getWidth(), vh = preview.getHeight();
        if (vw == 0 || vh == 0) return;
        float content = (float) Math.min(previewSize.getWidth(), previewSize.getHeight())
                / Math.max(previewSize.getWidth(), previewSize.getHeight());   // ancho/alto en vertical
        float sx = 1f, sy = 1f;
        if (vw / vh > content) sy = (vw / content) / vh;
        else sx = (vh * content) / vw;
        Matrix mx = new Matrix();
        mx.setScale(sx, sy, vw / 2f, vh / 2f);
        preview.setTransform(mx);
    }

    private void startPreview(boolean withRecorder) {
        CameraDevice d = device;
        if (d == null || !preview.isAvailable()) return;
        try {
            if (session != null) {
                session.close();
                session = null;
            }
            SurfaceTexture st = preview.getSurfaceTexture();
            st.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            Surface view = new Surface(st);
            List<Surface> outs = new ArrayList<>();
            outs.add(view);
            final CaptureRequest.Builder req = d.createCaptureRequest(withRecorder
                    ? CameraDevice.TEMPLATE_RECORD : CameraDevice.TEMPLATE_PREVIEW);
            req.addTarget(view);
            if (withRecorder && recorder != null) {
                outs.add(recorder.getSurface());
                req.addTarget(recorder.getSurface());
            } else if (jpegReader != null) {
                outs.add(jpegReader.getSurface());
            }
            req.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
            req.set(CaptureRequest.CONTROL_AF_MODE, withRecorder
                    ? CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO : CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            d.createCaptureSession(outs, new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession s) {
                    if (device == null) return;
                    session = s;
                    try {
                        s.setRepeatingRequest(req.build(), null, cam);
                        if (withRecorder && recorder != null) {
                            recorder.start();
                            main.post(LookActivity.this::onRecordingStarted);
                        }
                    } catch (Throwable e) {
                        CrashLog.note(LookActivity.this, e);
                        if (withRecorder) main.post(() -> failVideo());
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession s) {
                    main.post(() -> {
                        if (withRecorder) failVideo();
                        else status.setText("La cámara no quiso partir. Cierra y vuelve a abrir.");
                    });
                }
            }, cam);
        } catch (Throwable e) {
            CrashLog.note(this, e);
            if (withRecorder) main.post(this::failVideo);
        }
    }

    private void closeCamera() {
        try {
            if (session != null) session.close();
        } catch (Throwable ignored) {
        }
        session = null;
        if (device != null) device.close();
        device = null;
        if (jpegReader != null) jpegReader.close();
        jpegReader = null;
    }

    private void flip() {
        if (recording) {
            say("Primero termino de grabar.");
            return;
        }
        front = !front;
        Prefs.set(this, "look_front", front ? "1" : "0");
        closeCamera();
        flipButton.animate().rotationBy(180).setDuration(300).start();
        if (cam != null) cam.post(this::openCamera);
        status.setText(front ? "Cámara de adelante." : "Cámara de atrás.");
    }

    private void setFront(boolean f) {
        if (front != f) flip();
        else status.setText(front ? "Ya estoy con la cámara de adelante." : "Ya estoy con la cámara de atrás.");
    }

    // ------------------------------------------------------------------ fotos

    private void takePhoto() {
        CameraDevice d = device;
        CameraCaptureSession s = session;
        if (d == null || s == null || jpegReader == null) {
            if (recording) {
                photoFromPreview();
                return;
            }
            status.setText("La cámara todavía está partiendo.");
            return;
        }
        try {
            CaptureRequest.Builder r = d.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            r.addTarget(jpegReader.getSurface());
            r.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            r.set(CaptureRequest.JPEG_ORIENTATION, sensorDeg);
            r.set(CaptureRequest.JPEG_QUALITY, (byte) 95);
            s.capture(r.build(), null, cam);
            flash();
        } catch (Throwable e) {
            CrashLog.note(this, e);
            photoFromPreview();
        }
    }

    private void flash() {
        preview.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        Sounds.play(this, Sounds.PICK);
        preview.animate().alpha(0.2f).setDuration(70).withEndAction(() -> preview.animate().alpha(1f).setDuration(160).start()).start();
    }

    /** Si la foto normal no se puede (por ejemplo grabando), guarda lo que se ve en pantalla. */
    private void photoFromPreview() {
        Bitmap b = preview.getBitmap();
        if (b == null) return;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 94, out);
        flash();
        byte[] bytes = out.toByteArray();
        if (cam != null) cam.post(() -> storePhoto(bytes));
    }

    private void savePhoto(ImageReader r) {
        Image img = r.acquireLatestImage();
        if (img == null) return;
        try {
            ByteBuffer buf = img.getPlanes()[0].getBuffer();
            byte[] bytes = new byte[buf.remaining()];
            buf.get(bytes);
            storePhoto(bytes);
        } finally {
            img.close();
        }
    }

    private static String stamp() {
        return new SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.ROOT).format(new Date());
    }

    private void storePhoto(byte[] bytes) {
        try {
            String name = "Jueves " + stamp() + ".jpg";
            Uri uri;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/Jueves");
                uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (uri == null) throw new IllegalStateException("sin lugar");
                try (OutputStream o = getContentResolver().openOutputStream(uri)) {
                    o.write(bytes);
                }
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "Jueves");
                dir.mkdirs();
                File f = new File(dir, name);
                try (OutputStream o = new java.io.FileOutputStream(f)) {
                    o.write(bytes);
                }
                android.media.MediaScannerConnection.scanFile(this, new String[]{f.getPath()}, null, null);
            }
            main.post(() -> {
                status.setText("Foto guardada en Fotos, carpeta Jueves.");
                Aviso.make(this, "Foto guardada", 0).show();
            });
        } catch (Throwable e) {
            CrashLog.note(this, e);
            main.post(() -> status.setText("No pude guardar la foto."));
        }
    }

    // ------------------------------------------------------------------ videos

    private void toggleVideo() {
        if (recording) stopVideo();
        else startVideo();
    }

    private void startVideo() {
        if (device == null || videoSize == null) {
            status.setText("La cámara todavía está partiendo.");
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERMS);
            return;
        }
        stopListening();
        speaker.stop();
        try {
            String name = "Jueves " + stamp() + ".mp4";
            MediaRecorder r = Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(this) : new MediaRecorder();
            r.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
            r.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Video.Media.DISPLAY_NAME, name);
                v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/Jueves");
                v.put(MediaStore.Video.Media.IS_PENDING, 1);
                videoUri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
                videoFd = getContentResolver().openFileDescriptor(videoUri, "w");
                r.setOutputFile(videoFd.getFileDescriptor());
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "Jueves");
                dir.mkdirs();
                videoFile = new File(dir, name);
                r.setOutputFile(videoFile.getPath());
            }
            r.setVideoEncodingBitRate(videoSize.getWidth() >= 1920 ? 16_000_000 : 8_000_000);
            r.setVideoFrameRate(30);
            r.setVideoSize(videoSize.getWidth(), videoSize.getHeight());
            r.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setAudioEncodingBitRate(128_000);
            r.setAudioSamplingRate(44_100);
            r.setOrientationHint(sensorDeg);
            r.prepare();
            recorder = r;
            if (cam != null) cam.post(() -> startPreview(true));
        } catch (Throwable e) {
            CrashLog.note(this, e);
            failVideo();
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!recording) return;
            long s = (System.currentTimeMillis() - recordStart) / 1000;
            recBadge.setText(String.format(Locale.ROOT, "● GRABANDO  %d:%02d", s / 60, s % 60));
            main.postDelayed(this, 500);
        }
    };

    private void onRecordingStarted() {
        recording = true;
        recordStart = System.currentTimeMillis();
        recBadge.setVisibility(View.VISIBLE);
        main.post(tick);
        ((ImageView) videoButton.getTag()).setImageResource(R.drawable.ic_stop);
        videoButton.setBackground(round(0xFFD7263D, dp(28), 0, 0));
        status.setText("Grabando. Toca el botón rojo para terminar.");
    }

    private void stopVideo() {
        if (!recording && recorder == null) return;
        recording = false;
        main.removeCallbacks(tick);
        recBadge.setVisibility(View.GONE);
        boolean ok = true;
        try {
            if (session != null) {
                session.stopRepeating();
                session.abortCaptures();
            }
        } catch (Throwable ignored) {
        }
        try {
            if (recorder != null) recorder.stop();
        } catch (Throwable e) {
            ok = false;   // muy corto: Android no alcanzó a guardar nada
        }
        finishVideoFile(ok);
        ((ImageView) videoButton.getTag()).setImageResource(R.drawable.ic_video);
        int accent = getColor(R.color.accent);
        videoButton.setBackground(round(0x99061520, dp(28), dp(1), (accent & 0x00FFFFFF) | 0x66000000));
        status.setText(ok ? "Video guardado en Fotos, carpeta Jueves." : "El video quedó muy corto y no se guardó.");
        if (ok) Aviso.make(this, "Video guardado", 0).show();
        if (!closed && cam != null) cam.post(() -> startPreview(false));
    }

    private void finishVideoFile(boolean ok) {
        try {
            if (recorder != null) recorder.release();
        } catch (Throwable ignored) {
        }
        recorder = null;
        try {
            if (videoFd != null) videoFd.close();
        } catch (Throwable ignored) {
        }
        videoFd = null;
        if (videoUri != null) {
            try {
                if (ok) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Video.Media.IS_PENDING, 0);
                    getContentResolver().update(videoUri, v, null, null);
                } else {
                    getContentResolver().delete(videoUri, null, null);
                }
            } catch (Throwable ignored) {
            }
            videoUri = null;
        }
        if (videoFile != null) {
            if (ok) android.media.MediaScannerConnection.scanFile(this, new String[]{videoFile.getPath()}, null, null);
            else videoFile.delete();
            videoFile = null;
        }
    }

    private void failVideo() {
        recording = false;
        finishVideoFile(false);
        recBadge.setVisibility(View.GONE);
        status.setText("Esta cámara no quiso grabar video. Prueba con la otra cámara.");
        if (!closed && cam != null) cam.post(() -> startPreview(false));
    }

    // ------------------------------------------------------------------ escuchar y hablar

    private void listen() {
        if (closed || recording || listening) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERMS);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.setText("Este teléfono no tiene el reconocimiento de voz de Google. Usa las sugerencias.");
            return;
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override
                public void onReadyForSpeech(Bundle p) {
                    status.setText("Te escucho…");
                }

                @Override
                public void onBeginningOfSpeech() {
                }

                @Override
                public void onRmsChanged(float rms) {
                    float s = 1f + Math.max(0f, Math.min(10f, rms)) / 40f;
                    micButton.setScaleX(s);
                    micButton.setScaleY(s);
                }

                @Override
                public void onBufferReceived(byte[] b) {
                }

                @Override
                public void onEndOfSpeech() {
                }

                @Override
                public void onError(int error) {
                    listeningOff();
                    if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        status.setText("No escuché nada. Toca el micrófono cuando quieras.");
                    } else {
                        status.setText("No pude escuchar bien. Toca el micrófono de nuevo.");
                    }
                }

                @Override
                public void onResults(Bundle r) {
                    listeningOff();
                    ArrayList<String> said = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (said != null && !said.isEmpty()) heard(said.get(0));
                }

                @Override
                public void onPartialResults(Bundle p) {
                    ArrayList<String> said = p.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (said != null && !said.isEmpty() && !said.get(0).isEmpty()) status.setText("«" + said.get(0) + "»");
                }

                @Override
                public void onEvent(int t, Bundle b) {
                }
            });
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Lang.recognizerTag(this));
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        try {
            recognizer.startListening(i);
            listening = true;
            micIcon.setImageResource(R.drawable.ic_stop);
            Sounds.play(this, Sounds.LISTEN);
        } catch (Throwable e) {
            CrashLog.note(this, e);
            listeningOff();
        }
    }

    private void listeningOff() {
        listening = false;
        micButton.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
        micIcon.setImageResource(R.drawable.ic_mic);
    }

    private void stopListening() {
        if (recognizer != null && listening) {
            try {
                recognizer.cancel();
            } catch (Throwable ignored) {
            }
        }
        if (listening) listeningOff();
    }

    private void say(String text) {
        answer.setText(text);
        if (Mute.on(this)) {
            afterSpeaking();
            return;
        }
        speaker.say(text, this::afterSpeaking);
    }

    private void afterSpeaking() {
        if (closed || recording) return;
        if (conversation) main.postDelayed(this::listen, 350);
    }

    private static final Pattern ROOM = Pattern.compile(
            "^(?:y )?(?:esta|este|esto|aca|aqui) es (?:el|la|mi|nuestra|nuestro|los|las)? ?(.{2,40})$");

    /** Lo que dijo, en orden: órdenes de la cámara primero, y si no, una pregunta sobre lo que ve. */
    void heard(String raw) {
        String t = Places.plain(raw);
        if (t.matches("(gracias|muchas gracias|listo|eso es todo|nada mas|chao|adios|ya esta)( jueves)?")) {
            conversation = false;
            say("Cuando quieras. Toca el micrófono si necesitas algo más.");
            conversation = Prefs.on(this, "look_seguido", true);
            return;
        }
        if (t.matches(".*(cierra|sal de|salir de) (la )?camara.*")) {
            finish();
            return;
        }
        if (t.matches(".*(camara (de )?(adelante|frontal|delantera)|selfie|date vuelta hacia mi|mirame).*")) {
            setFront(true);
            main.postDelayed(this::afterSpeaking, 600);
            return;
        }
        if (t.matches(".*(camara (de )?(atras|trasera|principal)).*")) {
            setFront(false);
            main.postDelayed(this::afterSpeaking, 600);
            return;
        }
        if (t.matches(".*(cambia|voltea|gira|da vuelta)( (la|de))? camara.*")) {
            flip();
            main.postDelayed(this::afterSpeaking, 600);
            return;
        }
        if (t.matches(".*(saca(me)?|toma(me)?|tomate|sacate) (una |la )?(foto|fotografia|selfie).*|^foto$")) {
            takePhoto();
            say("Listo, foto guardada.");
            return;
        }
        if (t.matches(".*(graba|grabame|empieza a grabar|filma|graba un video|haz un video).*")) {
            say("Grabando. Toca el botón rojo para terminar.");
            main.postDelayed(this::startVideo, 1800);
            return;
        }
        if (homeMode) {
            Matcher m = ROOM.matcher(t);
            if (m.matches()) {
                saveRoom(m.group(1).trim());
                return;
            }
            if (t.matches(".*(guarda|recuerda|anota) (esta|esta pieza|este lugar|esto).*")) {
                saveRoom(null);
                return;
            }
        }
        ask(raw);
    }

    private String key() {
        return Prefs.get(this, Prefs.KEY_GEMINI, "");
    }

    private boolean noKey() {
        if (!key().isEmpty() || !GeminiKeys.all(this).isEmpty()) return false;
        say("Para decirte qué veo necesito una clave de Gemini. Se pone gratis en Ajustes, Inteligencia.");
        return true;
    }

    /** Lo que se ve ahora, en JPG de 1024 px de lado largo: se lee bien y no pesa. */
    private byte[] frame() {
        Bitmap b = preview.getBitmap(preview.getWidth() > preview.getHeight() ? 1024 : 576,
                preview.getWidth() > preview.getHeight() ? 576 : 1024);
        if (b == null) return null;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 85, out);
        b.recycle();
        return out.toByteArray();
    }

    private String recent() {
        StringBuilder b = new StringBuilder();
        int from = Math.max(0, talk.size() - 8);
        for (int i = from; i < talk.size(); i++) b.append(talk.get(i)[0]).append(": ").append(talk.get(i)[1]).append('\n');
        return b.toString();
    }

    private String system() {
        String s = "Eres Jueves, un mayordomo digital ingenioso y amable, con humor seco. Estás viendo en vivo lo que "
                + "muestra la cámara del teléfono del usuario (la " + (front ? "de adelante, así que probablemente es él" : "de atrás")
                + "). La imagen adjunta es lo que se ve justo ahora. Responde en español neutro, hablado y natural, en 1 a 3 "
                + "frases cortas, sin listas ni símbolos, porque lo vas a decir en voz alta. Si te preguntan qué es algo, di "
                + "qué es con un detalle útil (marca o modelo si se nota, para qué sirve, un dato curioso). Si no se ve bien, "
                + "pide que acerque la cámara o encienda la luz. No inventes lo que no se ve.";
        String home = HomeMap.forAi(this);
        if (!home.isEmpty()) s += " " + home;
        return s;
    }

    private int askGen;

    void ask(String question) {
        if (thinking) return;
        if (noKey()) return;
        byte[] img = frame();
        if (img == null) {
            say("Todavía no veo nada. Dame un segundo a que parta la cámara.");
            return;
        }
        thinking = true;
        status.setText("Mirando…");
        answer.setText("…");
        String before = recent();
        talk.add(new String[]{"Usuario", question});
        final String q = (before.isEmpty() ? "" : "Lo que hablamos recién:\n" + before + "\n") + "Ahora pregunta: " + question;
        final int myAsk = ++askGen;
        // Nunca más «Mirando…» para siempre: a los 35 segundos se suelta y avisa.
        main.postDelayed(() -> {
            if (!thinking || askGen != myAsk || closed) return;
            thinking = false;
            askGen++;
            status.setText("Toca el micrófono para seguir.");
            say("Gemini se está demorando mucho. Prueba de nuevo en un momento.");
        }, 35000);
        new Thread(() -> {
            String a;
            try {
                a = Gemini.forSpeech(Gemini.lookQuick(key(), system(), q, img));
            } catch (Throwable e) {
                a = e.getMessage() != null && e instanceof Gemini.GeminiException ? e.getMessage()
                        : "No pude preguntarle a Gemini. Revisa el internet y vuelve a intentar.";
            }
            final String said = a;
            main.post(() -> {
                if (askGen != myAsk) return;   // ya se soltó por demorarse
                thinking = false;
                if (closed) return;
                talk.add(new String[]{"Jueves", said});
                status.setText(conversation ? "Sigo escuchando cuando termine de hablar." : "Toca el micrófono para seguir.");
                say(said);
            });
        }).start();
    }

    // ------------------------------------------------------------------ señas

    private View signRing;
    private int[] lastLum;
    private boolean moving;
    private long moveStart, stillSince, lastSent;
    private byte[] midFrame;
    private Runnable signPending;
    /** Dónde cambió la imagen (para asentir o negar con la cabeza). */
    private float cx = -1, cy = -1;
    private final List<float[]> track = new ArrayList<>();

    /** Cuánto cambió la imagen (0 a 255) entre dos miradas de 24×32 píxeles: barato y en el teléfono. */
    private int motion() {
        Bitmap b = preview.getBitmap(24, 32);
        if (b == null) return 0;
        int[] px = new int[24 * 32];
        b.getPixels(px, 0, 24, 0, 0, 24, 32);
        b.recycle();
        int[] lum = new int[px.length];
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            lum[i] = (((c >> 16) & 255) * 3 + ((c >> 8) & 255) * 6 + (c & 255)) / 10;
        }
        int d = 0;
        if (lastLum != null) {
            long sum = 0, wx = 0, wy = 0;
            for (int i = 0; i < lum.length; i++) {
                int v = Math.abs(lum[i] - lastLum[i]);
                sum += v;
                if (v > 18) {
                    wx += (long) (i % 24) * v;
                    wy += (long) (i / 24) * v;
                }
            }
            d = (int) (sum / lum.length);
            long w = 0;
            for (int i = 0; i < lum.length; i++) {
                int v = Math.abs(lum[i] - lastLum[i]);
                if (v > 18) w += v;
            }
            if (w > 0) {
                cx = wx / (float) w;
                cy = wy / (float) w;
            } else {
                cx = cy = -1;
            }
        }
        lastLum = lum;
        return d;
    }

    /** Mira cada 250 ms: cuando mueves la mano y luego la dejas quieta, eso es una seña. */
    private final Runnable watch = new Runnable() {
        @Override
        public void run() {
            if (closed || !signMode) return;
            main.postDelayed(this, 250);
            if (device == null || !preview.isAvailable()) return;
            int d = motion();
            long now = android.os.SystemClock.uptimeMillis();
            if (signRing != null) {
                float a = Math.min(1f, 0.3f + d / 20f);
                signRing.setAlpha(a);
                signRing.setScaleX(1f + Math.min(0.25f, d / 60f));
                signRing.setScaleY(signRing.getScaleX());
            }
            if (signPending != null) {
                // Mientras muestro lo que entendí: asentir lo hace altiro, negar o mover la mano lo cancela.
                if (cx >= 0 && d > 3) track.add(new float[]{cx, cy});
                String head = headMove();
                if ("si".equals(head)) {
                    Runnable r = signPending;
                    cancelSign();
                    status.setText("Asentiste: lo hago.");
                    r.run();
                } else if ("no".equals(head)) {
                    cancelSign();
                    status.setText("Negaste con la cabeza, así que no lo hice.");
                } else if (d > 22) {
                    cancelSign();
                    status.setText("Moviste la mano, así que no lo hice.");
                }
                return;
            }
            if (thinking) return;
            if (d > 9) {
                if (!moving) {
                    moving = true;
                    moveStart = now;
                    midFrame = null;
                }
                if (midFrame == null && now - moveStart > 350) midFrame = frame();
                stillSince = 0;
            } else if (moving) {
                if (stillSince == 0) stillSince = now;
                if (now - stillSince > 800) {
                    moving = false;
                    boolean real = stillSince - moveStart > 450;
                    if (real && now - lastSent > 5000) {
                        lastSent = now;
                        readSign();
                    }
                }
            }
        }
    };

    private void readSign() {
        if (noKey()) return;
        byte[] end = frame();
        if (end == null) return;
        List<byte[]> shots = new ArrayList<>();
        if (midFrame != null) shots.add(midFrame);
        shots.add(end);
        thinking = true;
        status.setText("Viendo tu seña…");
        Sounds.play(this, Sounds.PICK);
        new Thread(() -> {
            Silent.Guess g = null;
            String err = null;
            try {
                g = Silent.interpret(key(), Silent.gesturePrompt(), shots);
            } catch (Throwable e) {
                err = e instanceof Gemini.GeminiException ? e.getMessage() : "No pude preguntarle a Gemini. Revisa el internet.";
            }
            final Silent.Guess fg = g;
            final String fe = err;
            main.post(() -> {
                thinking = false;
                if (closed) return;
                if (fg == null) {
                    status.setText(fe);
                } else if (fg.stop) {
                    status.setText("Alto, entendido.");
                } else if (fg.order.isEmpty()) {
                    status.setText("Mirando…" + (fg.saw.isEmpty() ? "" : " (vi " + fg.saw + ", sin orden)"));
                } else if (Silent.needsWords(fg.order)) {
                    answer.setText("Entendí «" + fg.order + "». Eso prefiero confirmarlo contigo, de palabra o escrito.");
                } else {
                    Sounds.play(this, Sounds.OPEN);
                    answer.setText((fg.saw.isEmpty() ? "" : "Veo " + fg.saw + ".\n") + "Voy a: " + fg.order
                            + "\nAsiente para hacerlo ya, o niega para cancelar.");
                    track.clear();
                    status.setText("Lo hago en 3 segundos…");
                    signPending = () -> {
                        signPending = null;
                        runSign(fg.order);
                    };
                    main.postDelayed(signPending, 3000);
                }
            });
        }).start();
    }

    private void cancelSign() {
        if (signPending != null) main.removeCallbacks(signPending);
        signPending = null;
        track.clear();
    }

    /** «si» si la cabeza subió y bajó, «no» si fue de lado a lado, null si no está claro todavía. */
    private String headMove() {
        String r = headMove(track);
        if (r != null) track.clear();
        return r;
    }

    static String headMove(List<float[]> t) {
        if (t.size() < 4) return null;
        int from = Math.max(0, t.size() - 8);
        float minX = 99, maxX = -1, minY = 99, maxY = -1;
        int turnsX = 0, turnsY = 0;
        float lastDx = 0, lastDy = 0;
        for (int i = from; i < t.size(); i++) {
            float[] p = t.get(i);
            minX = Math.min(minX, p[0]);
            maxX = Math.max(maxX, p[0]);
            minY = Math.min(minY, p[1]);
            maxY = Math.max(maxY, p[1]);
            if (i > from) {
                float dx = p[0] - t.get(i - 1)[0], dy = p[1] - t.get(i - 1)[1];
                if (Math.abs(dx) > 0.8f) {
                    if (lastDx != 0 && Math.signum(dx) != Math.signum(lastDx)) turnsX++;
                    lastDx = dx;
                }
                if (Math.abs(dy) > 0.8f) {
                    if (lastDy != 0 && Math.signum(dy) != Math.signum(lastDy)) turnsY++;
                    lastDy = dy;
                }
            }
        }
        float rx = maxX - minX, ry = maxY - minY;
        if (turnsY >= 1 && ry > 2.5f && ry > rx * 1.6f) return "si";
        if (turnsX >= 1 && rx > 2.5f && rx > ry * 1.6f) return "no";
        return null;
    }

    private void runSign(String order) {
        status.setText("Haciéndolo…");
        commands.handle(order, said -> main.post(() -> {
            if (closed) return;
            String r = Talk.display(said == null || said.isEmpty() ? "Hecho." : said);
            Prefs.addHistory(this, "(seña) " + order, r);
            Sounds.play(this, r.startsWith("No ") ? Sounds.ERROR : Sounds.DONE);
            answer.setText(r);
            status.setText("Mirando…");
            lastLum = null;
        }));
    }

    // ------------------------------------------------------------------ recorrido de la casa

    private void saveRoom(String name) {
        if (thinking) return;
        if (noKey()) return;
        byte[] img = frame();
        if (img == null) return;
        thinking = true;
        status.setText("Guardando lo que veo…");
        answer.setText("…");
        pendingRoom = name;
        new Thread(() -> {
            String reply;
            try {
                String js = Gemini.lookQuick(key(), "Ayudas a recordar cómo es una casa. Mira la foto de una pieza y responde "
                                + "SOLO un JSON, sin texto antes ni después, así: {\"pieza\":\"cocina\",\"nota\":\"una frase de cómo es\","
                                + "\"cosas\":[\"refrigerador gris a la izquierda\",\"mesa redonda de madera\"]}. En \"cosas\" pon de 5 a 20 "
                                + "objetos que de verdad se ven, cada uno con un detalle de color o lugar para encontrarlo después. "
                                + "Español neutro.",
                        name == null ? "¿Qué pieza es y qué hay?" : "Esta pieza es: " + name + ". ¿Qué hay?", img);
                int a = js.indexOf('{'), z = js.lastIndexOf('}');
                JSONObject o = new JSONObject(js.substring(a, z + 1));
                String room = name != null ? name : o.optString("pieza", "pieza sin nombre");
                List<String> things = new ArrayList<>();
                JSONArray arr = o.optJSONArray("cosas");
                if (arr != null) for (int i = 0; i < arr.length(); i++) things.add(arr.optString(i));
                HomeMap.Room r = HomeMap.add(this, room, o.optString("nota"), things);
                reply = "Guardé " + r.name.toLowerCase(Locale.ROOT) + ". Veo " + (things.isEmpty() ? "poco"
                        : String.join(", ", things.subList(0, Math.min(4, things.size())))
                        + (things.size() > 4 ? " y " + (things.size() - 4) + " cosas más" : ""))
                        + ". Muéstrame otro rincón o la siguiente pieza.";
            } catch (Gemini.GeminiException e) {
                reply = e.getMessage();
            } catch (Throwable e) {
                reply = "No pude guardar esta pieza. Prueba de nuevo con más luz.";
            }
            final String said = reply;
            main.post(() -> {
                thinking = false;
                if (closed) return;
                status.setText(HomeMap.summary(this));
                say(said);
            });
        }).start();
    }

    private void showRooms() {
        List<HomeMap.Room> rooms = HomeMap.list(this);
        if (rooms.isEmpty()) {
            say(HomeMap.summary(this));
            return;
        }
        CharSequence[] names = new CharSequence[rooms.size()];
        for (int i = 0; i < rooms.size(); i++) names[i] = rooms.get(i).name + " · " + rooms.get(i).things.size() + " cosas";
        new JDialog.Builder(this)
                .setTitle("Tu casa en Jueves")
                .setIcon(R.drawable.ic_tour)
                .setItems(names, (d, which) -> {
                    HomeMap.Room r = rooms.get(which);
                    new JDialog.Builder(this)
                            .setTitle(r.name)
                            .setIcon(R.drawable.ic_tour)
                            .setMessage((r.note == null || r.note.isEmpty() ? "" : r.note + "\n\n") + "• " + String.join("\n• ", r.things))
                            .setPositiveButton("Listo", null)
                            .setNeutralButton("Olvidar esta pieza", (d2, w2) -> {
                                HomeMap.remove(this, r.name);
                                status.setText(HomeMap.summary(this));
                            })
                            .show();
                })
                .setPositiveButton("Cerrar", null)
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_PERMS) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            if (preview.isAvailable()) openCamera();
        } else {
            status.setText("Sin el permiso de cámara no puedo ver. Lo puedes dar en Ajustes de Android, Apps, Jueves.");
        }
    }
}
