package com.jueves.asistente;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/**
 * Varias claves gratis de Gemini. La principal es la de siempre (Prefs.KEY_GEMINI); las demás se
 * guardan aparte. Si una se queda sin cupo, Gemini pasa sola a la siguiente. Todo queda solo en el
 * teléfono.
 */
final class GeminiKeys {

    static final String KEY_MORE = "gemini_more";
    static final int MAX = 10;

    private GeminiKeys() {
    }

    /** Todas las claves, la principal primero, sin repetidas. */
    static List<String> all(Context c) {
        List<String> out = new ArrayList<>();
        add(out, Prefs.get(c, Prefs.KEY_GEMINI, ""));
        for (String k : Prefs.get(c, KEY_MORE, "").split("\n")) add(out, k);
        return out;
    }

    private static void add(List<String> out, String k) {
        k = clean(k);
        if (!k.isEmpty() && !out.contains(k)) out.add(k);
    }

    static String clean(String k) {
        return k == null ? "" : k.replaceAll("\\s", "");
    }

    /** Las claves extra (sin la principal). */
    static List<String> extra(Context c) {
        List<String> all = all(c);
        String main = clean(Prefs.get(c, Prefs.KEY_GEMINI, ""));
        all.remove(main);
        return all;
    }

    /** Suma una clave. Si no hay principal, queda como principal. Devuelve false si ya estaba o no cabe. */
    static boolean addKey(Context c, String k) {
        k = clean(k);
        if (k.isEmpty()) return false;
        List<String> all = all(c);
        if (all.contains(k) || all.size() >= MAX) return false;
        if (clean(Prefs.get(c, Prefs.KEY_GEMINI, "")).isEmpty()) {
            Prefs.set(c, Prefs.KEY_GEMINI, k);
        } else {
            List<String> more = extra(c);
            more.add(k);
            Prefs.set(c, KEY_MORE, String.join("\n", more));
        }
        load(c);
        return true;
    }

    /** Borra una clave. Si era la principal, la siguiente pasa a ser la principal. */
    static void remove(Context c, String k) {
        k = clean(k);
        List<String> all = all(c);
        all.remove(k);
        Prefs.set(c, Prefs.KEY_GEMINI, all.isEmpty() ? "" : all.get(0));
        Prefs.set(c, KEY_MORE, all.size() > 1 ? String.join("\n", all.subList(1, all.size())) : "");
        load(c);
    }

    /** Para mostrarla sin que se lea entera: «AIza…x3F9». */
    static String mask(String k) {
        k = clean(k);
        if (k.length() <= 8) return "••••";
        return k.substring(0, 4) + " •••• " + k.substring(k.length() - 4);
    }

    /** Le pasa las claves a Gemini (en cada proceso que pregunte). */
    static void load(Context c) {
        List<String> all = all(c);
        // Si borraste la principal a mano, la siguiente toma su lugar.
        if (!all.isEmpty() && clean(Prefs.get(c, Prefs.KEY_GEMINI, "")).isEmpty()) {
            Prefs.set(c, Prefs.KEY_GEMINI, all.get(0));
            Prefs.set(c, KEY_MORE, all.size() > 1 ? String.join("\n", all.subList(1, all.size())) : "");
        }
        Gemini.keyring = all;
        Groq.load(c);
    }
}
