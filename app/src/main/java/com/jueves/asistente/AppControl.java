package com.jueves.asistente;

import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.ContactsContract;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Cómo entender las órdenes para manejar otras apps, y la búsqueda de contactos para WhatsApp. */
final class AppControl {

    private AppControl() {
    }

    // ------------------------------------------------------------- frases

    private static final Pattern WA_A = Pattern.compile(
            "^(manda|mandale|mandame|envia|enviale|enviar|mandar)( un| una)? (whatsapp|wasap|guasap|mensaje)"
                    + "( por whatsapp| de whatsapp| por wasap)? (a|para) (.+?)"
                    + " (diciendo|diciendole|que diga|que dice|con el texto|que) (.+)$");
    private static final Pattern WA_B = Pattern.compile(
            "^(escribele|escribe|dile|mandale) a (.+?)( por whatsapp| por wasap| en whatsapp)?"
                    + " (que|diciendo|diciendole) (.+)$");

    /** {nombre, mensaje} de "manda un whatsapp a mamá diciendo que voy tarde". Null si no es eso. */
    private static final Pattern WA_NO_TEXT = Pattern.compile(
            "^(manda|mandale|envia|enviale|escribele)( un| una)? (whatsapp|wasap|guasap|mensaje)"
                    + "( por whatsapp| de whatsapp| por wasap)? (a|para) (.+)$");

    /** «mándale un whatsapp a la mamá» sin decir qué: devuelve a quién (para preguntar qué le digo). */
    static String whatsappWho(String t) {
        Matcher m = WA_NO_TEXT.matcher(t);
        return m.matches() ? m.group(6).trim() : null;
    }

    static String[] whatsapp(String t) {
        Matcher m = WA_A.matcher(t);
        if (m.matches()) return new String[]{m.group(6).trim(), m.group(8).replaceFirst("^que ", "").trim()};
        m = WA_B.matcher(t);
        if (m.matches()) {
            String msg = m.group(5).replaceFirst("^que ", "").trim();
            // "dile a mamá que voy tarde" -> el mensaje es "voy tarde"
            return new String[]{m.group(2).trim(), msg};
        }
        return null;
    }

    private static final Pattern TAP = Pattern.compile(
            "^(presiona|pulsa|aprieta|selecciona|haz clic en|haz click en|dale clic a|dale click a|dale a"
                    + "|toca el boton|toca la opcion|toca en|tocale a|toca donde dice)"
                    + "( el boton| la opcion| el| la| en| donde dice)? (.+)$");

    static String tap(String t) {
        Matcher m = TAP.matcher(t);
        return m.matches() ? m.group(3).trim() : null;
    }

    private static final Pattern TYPE = Pattern.compile(
            "^(escribe|escribi|teclea|tipea|pon el texto|escribe el texto)( el texto)? (.+)$");

    static String type(String t) {
        if (t.matches("^(escribe|escribele) a .*")) return null;
        if (CommandHandler.CODE_ASK.matcher(t).matches()) return null;   // "escribe un código..." es para Gemini
        Matcher m = TYPE.matcher(t);
        return m.matches() ? m.group(3).trim() : null;
    }

    /** "forward", "back" o null. */
    static String scroll(String t) {
        if (t.matches(".*\\b(desliza|deslizate|scroll|baja la pantalla|baja la pagina|bajale a la pantalla|mas abajo)\\b.*")
                && !t.matches(".*\\b(arriba|sube)\\b.*")) return "forward";
        if (t.matches(".*\\b(sube la pantalla|sube la pagina|mas arriba|desliza (hacia )?arriba|scroll arriba)\\b.*")) {
            return "back";
        }
        return null;
    }

    /** Acciones de todo el teléfono: atrás, inicio, recientes, notificaciones, pantallazo, bloquear, leer. */
    static String global(String t) {
        if (t.matches("(ve |vuelve |anda |devuelvete |volver )?(hacia )?atras|retrocede|regresa atras")) return "back";
        if (t.matches("(ve|vuelve|anda|volver) (al|a la pantalla de) inicio|pantalla de inicio|inicio|sal de la app|salte de la app|minimiza( la app)?")) {
            return "home";
        }
        if (t.matches(".*\\b(apps recientes|aplicaciones recientes|muestrame las recientes)\\b.*")) return "recents";
        if (t.matches(".*\\b(abre|muestra|muestrame|baja) (las )?notificaciones\\b.*")) return "notifications";
        if (t.matches(".*\\b(captura de pantalla|captura la pantalla|pantallazo|screenshot|sacale foto a la pantalla)\\b.*")) {
            return "screenshot";
        }
        if (t.matches(".*\\b(bloquea|apaga) (el telefono|el celular|la pantalla)\\b.*")) return "lock";
        if (t.matches(".*\\b(lee la pantalla|leeme la pantalla|que dice la pantalla|que hay en la pantalla|que dice aqui)\\b.*")) {
            return "read";
        }
        return null;
    }

    /**
     * Recupera las palabras originales (con tildes y mayúsculas) del final de lo que se dijo,
     * para que el mensaje se mande como lo dijiste y no "normalizado".
     */
    static String original(String raw, String normalizedTail) {
        if (raw == null || normalizedTail.isEmpty()) return normalizedTail;
        String[] words = raw.trim().split("\\s+");
        int n = normalizedTail.split(" ").length;
        for (int extra = 0; extra <= 2 && n + extra <= words.length; extra++) {
            StringBuilder sb = new StringBuilder();
            for (int i = words.length - n - extra; i < words.length; i++) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(words[i]);
            }
            String candidate = sb.toString().replaceAll("^[¿¡\"']+", "");
            if (TextTools.norm(candidate).equals(normalizedTail)) return capitalize(candidate);
        }
        return capitalize(normalizedTail);
    }

    static String capitalize(String s) {
        if (s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ------------------------------------------------------------- teléfonos

    /** Número para WhatsApp: solo dígitos con código de país (56 = Chile si no lo trae). */
    static String whatsappNumber(String raw) {
        String s = raw.replaceAll("[^0-9+]", "");
        if (s.startsWith("+")) return s.substring(1);
        if (s.startsWith("00")) return s.substring(2);
        if (s.startsWith("56") && s.length() >= 11) return s;
        if (s.startsWith("0")) s = s.substring(1);
        return "56" + s;
    }

    /** {nombre, número} de quien se llame así, o varios si no se sabe cuál. Vacío si no está. */
    static List<String[]> findContact(Context c, String spokenName) {
        List<String[]> out = new ArrayList<>();
        if (c.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        String want = TextTools.norm(spokenName).replaceAll("^(mi |la |el )", "");
        Map<String, String> exact = new LinkedHashMap<>();
        Map<String, String> partial = new LinkedHashMap<>();
        try (Cursor cur = c.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.TYPE},
                null, null, null)) {
            if (cur == null) return out;
            while (cur.moveToNext()) {
                String name = cur.getString(0);
                String number = cur.getString(1);
                if (name == null || number == null) continue;
                String n = TextTools.norm(name);
                boolean mobile = cur.getInt(2) == ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE;
                Map<String, String> target = n.equals(want) ? exact
                        : (n.startsWith(want + " ") || n.contains(" " + want + " ") || n.endsWith(" " + want)) ? partial
                        : null;
                if (target == null) continue;
                if (!target.containsKey(name) || mobile) target.put(name, number);
            }
        }
        Map<String, String> best = !exact.isEmpty() ? exact : partial;
        for (Map.Entry<String, String> e : best.entrySet()) out.add(new String[]{e.getKey(), e.getValue()});
        return out;
    }
}
