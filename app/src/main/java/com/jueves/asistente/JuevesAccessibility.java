package com.jueves.asistente;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Las "manos" de Jueves dentro de otras apps: tocar botones, escribir,
 * deslizar, ir atrás y apretar Enviar en WhatsApp.
 *
 * Android solo lo deja funcionar si tú lo activas a mano en
 * Ajustes > Accesibilidad > Jueves. Jueves no guarda ni manda a ningún lado
 * lo que ve en la pantalla: solo lo lee en el momento para encontrar el botón.
 */
public class JuevesAccessibility extends AccessibilityService {

    private static volatile JuevesAccessibility instance;
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // No hace falta mirar los eventos: Jueves solo actúa cuando le das una orden.
    }

    @Override
    public void onInterrupt() {
    }

    static boolean isOn() {
        return instance != null;
    }

    /** true si el usuario activó el servicio en Ajustes (aunque todavía no esté conectado). */
    static boolean isEnabled(Context c) {
        if (instance != null) return true;
        String list = Settings.Secure.getString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return list != null && list.contains(c.getPackageName() + "/");
    }

    // ------------------------------------------------------------- acciones

    interface Done {
        void done(boolean ok);
    }

    static boolean global(int action) {
        JuevesAccessibility s = instance;
        return s != null && s.performGlobalAction(action);
    }

    static boolean back() {
        return global(GLOBAL_ACTION_BACK);
    }

    static boolean home() {
        return global(GLOBAL_ACTION_HOME);
    }

    static boolean recents() {
        return global(GLOBAL_ACTION_RECENTS);
    }

    static boolean notifications() {
        return global(GLOBAL_ACTION_NOTIFICATIONS);
    }

    static boolean screenshot() {
        return Build.VERSION.SDK_INT >= 28 && global(GLOBAL_ACTION_TAKE_SCREENSHOT);
    }

    static boolean lockScreen() {
        return Build.VERSION.SDK_INT >= 28 && global(GLOBAL_ACTION_LOCK_SCREEN);
    }

    /** Toca el botón o texto que se llame como lo que dijiste. */
    static boolean tap(String label) {
        JuevesAccessibility s = instance;
        if (s == null) return false;
        AccessibilityNodeInfo root = s.getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo node = findByLabel(root, label);
        return node != null && click(node);
    }

    /**
     * Toca un punto de la pantalla (x e y de 0 a 1). Sirve en juegos, donde los botones no tienen
     * nombre: Jueves mira la pantalla, ubica el botón y lo toca.
     */
    static boolean tapAt(float fx, float fy) {
        JuevesAccessibility s = instance;
        if (s == null || fx < 0 || fx > 1 || fy < 0 || fy > 1) return false;
        try {
            android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
            android.view.WindowManager wm = s.getSystemService(android.view.WindowManager.class);
            //noinspection deprecation
            wm.getDefaultDisplay().getRealMetrics(dm);
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(fx * dm.widthPixels, fy * dm.heightPixels);
            android.accessibilityservice.GestureDescription g = new android.accessibilityservice.GestureDescription.Builder()
                    .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 60))
                    .build();
            return s.dispatchGesture(g, null, null);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Escribe en el campo de texto que tenga el cursor, o en el primero que haya. */
    static boolean type(String text) {
        JuevesAccessibility s = instance;
        if (s == null) return false;
        AccessibilityNodeInfo root = s.getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (field == null || !field.isEditable()) field = first(root, AccessibilityNodeInfo::isEditable);
        if (field == null) return false;
        CharSequence old = field.getText();
        String value = old == null || TextUtils.isEmpty(old) || field.isShowingHintText()
                ? text : old + " " + text;
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }

    /** Desliza la lista que se vea en pantalla: forward = hacia abajo. */
    static boolean scroll(boolean forward) {
        JuevesAccessibility s = instance;
        if (s == null) return false;
        AccessibilityNodeInfo root = s.getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo list = first(root, AccessibilityNodeInfo::isScrollable);
        return list != null && list.performAction(forward
                ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
    }

    /** Los textos que se ven en pantalla, para leerlos en voz alta. */
    static String screenText(int max) {
        JuevesAccessibility s = instance;
        if (s == null) return null;
        AccessibilityNodeInfo root = s.getRootInActiveWindow();
        if (root == null) return "";
        StringBuilder out = new StringBuilder();
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        while (!queue.isEmpty() && out.length() < max) {
            AccessibilityNodeInfo n = queue.poll();
            if (n == null || !n.isVisibleToUser()) continue;
            if (n.isPassword()) continue;   // nunca lee claves
            CharSequence t = n.getText();
            if (t != null && t.toString().trim().length() > 0 && !n.isShowingHintText()) {
                out.append(t.toString().trim()).append(". ");
            }
            for (int i = 0; i < n.getChildCount(); i++) queue.add(n.getChild(i));
        }
        return out.toString().trim();
    }

    /**
     * Espera a que aparezca el botón Enviar de WhatsApp (hasta 10 segundos) y lo toca.
     * Se usa después de abrir el chat con el mensaje ya escrito.
     */
    static void pressWhatsAppSend(Done done) {
        JuevesAccessibility s = instance;
        if (s == null) {
            done.done(false);
            return;
        }
        s.trySend(done, 0);
    }

    private void trySend(Done done, int attempt) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null && root.getPackageName() != null
                && root.getPackageName().toString().startsWith("com.whatsapp")) {
            AccessibilityNodeInfo send = null;
            for (String id : new String[]{"com.whatsapp:id/send", "com.whatsapp.w4b:id/send"}) {
                List<AccessibilityNodeInfo> found = root.findAccessibilityNodeInfosByViewId(id);
                if (found != null && !found.isEmpty()) {
                    send = found.get(0);
                    break;
                }
            }
            if (send == null) {
                send = first(root, n -> {
                    CharSequence d = n.getContentDescription();
                    if (d == null) return false;
                    String x = TextTools.norm(d.toString());
                    return x.equals("enviar") || x.equals("send");
                });
            }
            if (send != null && click(send)) {
                done.done(true);
                return;
            }
        }
        if (attempt >= 20) {
            done.done(false);
            return;
        }
        main.postDelayed(() -> trySend(done, attempt + 1), 500);
    }

    // ------------------------------------------------------------- buscar en la pantalla

    private interface Test {
        boolean ok(AccessibilityNodeInfo n);
    }

    private static AccessibilityNodeInfo first(AccessibilityNodeInfo root, Test test) {
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        while (!queue.isEmpty()) {
            AccessibilityNodeInfo n = queue.poll();
            if (n == null) continue;
            if (n.isVisibleToUser() && test.ok(n)) return n;
            for (int i = 0; i < n.getChildCount(); i++) queue.add(n.getChild(i));
        }
        return null;
    }

    /** Busca primero un nombre igual y, si no hay, uno que lo contenga. */
    static AccessibilityNodeInfo findByLabel(AccessibilityNodeInfo root, String label) {
        String want = TextTools.norm(label);
        if (want.isEmpty()) return null;
        List<AccessibilityNodeInfo> contains = new ArrayList<>();
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        while (!queue.isEmpty()) {
            AccessibilityNodeInfo n = queue.poll();
            if (n == null) continue;
            if (n.isVisibleToUser()) {
                String name = TextTools.norm(String.valueOf(n.getText() != null ? n.getText()
                        : n.getContentDescription() != null ? n.getContentDescription() : ""));
                if (!name.isEmpty()) {
                    if (name.equals(want)) return n;
                    if (name.contains(want)) contains.add(n);
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) queue.add(n.getChild(i));
        }
        return contains.isEmpty() ? null : contains.get(0);
    }

    /** Toca el elemento o, si no se puede tocar, el contenedor que sí se pueda. */
    private static boolean click(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo n = node;
        for (int depth = 0; n != null && depth < 6; depth++) {
            if (n.isClickable() && n.isEnabled()) return n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            n = n.getParent();
        }
        return false;
    }

    static String lower(String s) {
        return s.toLowerCase(new Locale("es"));
    }
}
