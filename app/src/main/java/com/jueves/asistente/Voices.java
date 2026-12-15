package com.jueves.asistente;

import android.content.Context;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Voces de Jueves: cuál voz en español usar y con qué estilo (tono y velocidad).
 * Se guarda en los ajustes; el servicio lo aplica antes de cada respuesta.
 */
final class Voices {

    /** Nombre visible, velocidad, tono. */
    static final String[][] STYLES = {
            {"Normal", "1.0", "1.0"},
            {"Grave", "0.95", "0.7"},
            {"Aguda", "1.05", "1.4"},
            {"Robot", "0.9", "0.55"},
            {"Rápida", "1.4", "1.0"},
            {"Tranquila", "0.8", "0.95"},
            {"Narrador", "0.9", "0.82"},
            {"Ardilla", "1.25", "1.9"},
            {"Gigante", "0.85", "0.5"},
            {"Alienígena", "1.1", "1.65"},
    };

    /** Voces en español que trae el teléfono; las llena el servicio o la pantalla al iniciar su voz. */
    static volatile List<String> available = new ArrayList<>();

    private Voices() {
    }

    /** Idioma de las voces que se listan (ver Lang). */
    static volatile String lang = "es";

    static List<Voice> spanishVoices(TextToSpeech tts) {
        List<Voice> out = new ArrayList<>();
        try {
            if (tts.getVoices() == null) return out;
            for (Voice v : tts.getVoices()) {
                if (v == null || v.getLocale() == null) continue;
                if (!lang.equals(v.getLocale().getLanguage())) continue;
                if (v.getFeatures() != null && v.getFeatures().contains("notInstalled")) continue;
                out.add(v);
            }
        } catch (Exception ignored) {
        }
        // Primero las sin internet; después las de Chile/Latinoamérica y las de mejor calidad.
        Collections.sort(out, (a, b) -> {
            // Las que funcionan sin internet van primero: las de internet a veces se quedan calladas.
            if (a.isNetworkConnectionRequired() != b.isNetworkConnectionRequired()) {
                return a.isNetworkConnectionRequired() ? 1 : -1;
            }
            int ca = rank(a);
            int cb = rank(b);
            if (ca != cb) return ca - cb;
            if (a.getQuality() != b.getQuality()) return b.getQuality() - a.getQuality();
            return a.getName().compareTo(b.getName());
        });
        List<String> names = new ArrayList<>();
        for (Voice v : out) names.add(v.getName());
        available = names;
        return out;
    }

    private static int rank(Voice v) {
        String c = v.getLocale().getCountry();
        int r = "CL".equals(c) ? 0 : "US".equals(c) || "MX".equals(c) || "419".equals(c) ? 1 : "ES".equals(c) ? 3 : 2;
        return r;
    }

    /** La voz en español más natural que tenga el teléfono (o null si no hay ninguna). */
    static Voice best(TextToSpeech tts) {
        List<Voice> all = spanishVoices(tts);
        return all.isEmpty() ? null : all.get(0);
    }

    /** "Voz 2 · México · sin internet" */
    static String label(Voice v, int index) {
        String country = v.getLocale().getDisplayCountry(new Locale("es"));
        if (country == null || country.isEmpty()) country = "español";
        return "Voz " + (index + 1) + " · " + country
                + (v.getQuality() >= Voice.QUALITY_VERY_HIGH ? " · muy natural"
                : v.getQuality() >= Voice.QUALITY_HIGH ? " · natural" : "")
                + (v.isNetworkConnectionRequired() ? " · con internet" : " · sin internet");
    }

    static int styleIndex(Context c) {
        String name = Prefs.get(c, Prefs.KEY_STYLE, "Normal");
        for (int i = 0; i < STYLES.length; i++) if (STYLES[i][0].equals(name)) return i;
        return 0;
    }

    /** La velocidad elegida (estilo del personaje por lo que pediste con «habla más rápido»). */
    static float speed(Context c) {
        float speed = Float.parseFloat(STYLES[styleIndex(c)][1]);
        try {
            speed *= Float.parseFloat(Prefs.get(c, Prefs.KEY_SPEED, "1"));
        } catch (NumberFormatException ignored) {
        }
        return Math.max(0.5f, Math.min(2.2f, speed));
    }

    /** El tono del estilo elegido (1 es normal). */
    static float pitch(Context c) {
        try {
            return Math.max(0.5f, Math.min(2f, Float.parseFloat(STYLES[styleIndex(c)][2])));
        } catch (RuntimeException e) {
            return 1f;
        }
    }

    /** Aplica la voz y el estilo guardados. Si la voz guardada ya no está, deja la del teléfono. */
    static void apply(Context c, TextToSpeech tts) {
        String[] style = STYLES[styleIndex(c)];
        float speed = Float.parseFloat(style[1]);
        try {
            speed *= Float.parseFloat(Prefs.get(c, Prefs.KEY_SPEED, "1"));
        } catch (NumberFormatException ignored) {
        }
        tts.setSpeechRate(Math.max(0.5f, Math.min(2.2f, speed)));
        tts.setPitch(Float.parseFloat(style[2]));
        lang = Lang.active(c).code;
        String wanted = Prefs.get(c, Prefs.KEY_VOICE, "");
        if (!wanted.isEmpty() && !wantedFits(tts, wanted)) wanted = "";
        if (wanted.isEmpty()) {
            // Sin una voz elegida, usa la más natural en español que haya (mejor que la de fábrica).
            try {
                Voice pick = best(tts);
                if (pick == null) pick = tts.getDefaultVoice();
                if (pick != null && !pick.equals(tts.getVoice()) && lang.equals(pick.getLocale().getLanguage())) {
                    tts.setVoice(pick);
                }
            } catch (Exception ignored) {
            }
            return;
        }
        try {
            Voice current = tts.getVoice();
            if (current != null && wanted.equals(current.getName())) return;
            for (Voice v : tts.getVoices()) {
                // Una voz elegida en otro idioma no sirve: queda la más natural del idioma de Jueves.
                if (v != null && wanted.equals(v.getName()) && v.getLocale() != null
                        && lang.equals(v.getLocale().getLanguage())) {
                    tts.setVoice(v);
                    return;
                }
            }
        } catch (Exception ignored) {
        }
    }

    /** La voz guardada existe y habla el idioma de Jueves. */
    private static boolean wantedFits(TextToSpeech tts, String wanted) {
        try {
            for (Voice v : tts.getVoices()) {
                if (v != null && wanted.equals(v.getName())) {
                    return v.getLocale() != null && lang.equals(v.getLocale().getLanguage());
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    // ------------------------------------------------- órdenes de voz

    /** "cambia de voz", "voz robot", "habla más rápido". Devuelve la respuesta o null. */
    static String command(Context c, String t) {
        String neural = neuralCommand(c, t);
        if (neural != null) return neural;
        for (String[] s : STYLES) {
            String n = TextTools.norm(s[0]);
            if (t.matches(".*\\b(voz|habla con voz|ponte|pon la voz) " + n + "\\b.*")
                    || t.matches(".*\\bvoz (de )?" + n + "\\b.*")) {
                Prefs.set(c, Prefs.KEY_STYLE, s[0]);
                Prefs.set(c, Characters.KEY, "");   // el personaje se vuelve a calcular con la voz nueva
                return "Listo, ahora hablo con voz " + s[0].toLowerCase(new Locale("es")) + ".";
            }
        }
        if (t.matches(".*\\b(habla|hablame|habla un poco)( mas)? (rapido|ligero)\\b.*")) {
            return speed(c, 1.15f, "Listo, hablo más rápido.");
        }
        if (t.matches(".*\\b(habla|hablame|habla un poco)( mas)? (lento|despacio)\\b.*")) {
            return speed(c, 1f / 1.15f, "Listo, hablo más despacio.");
        }
        if (t.matches(".*\\b(cambia (de|la|tu) voz|otra voz|siguiente voz|cambiate la voz)\\b.*")) {
            List<String> list = available;
            if (list.isEmpty()) return "Tu teléfono tiene una sola voz en español.";
            int i = list.indexOf(Prefs.get(c, Prefs.KEY_VOICE, ""));
            int next = (i + 1) % list.size();
            Prefs.set(c, Prefs.KEY_VOICE, list.get(next));
            return "Listo, esta es la voz " + (next + 1) + " de " + list.size() + ".";
        }
        return null;
    }

    /** «voz argentina», «voz de México», «voz del teléfono» y «cambia de voz» entre las voces mejores bajadas. */
    private static String neuralCommand(Context c, String t) {
        if (!NeuralVoice.supported() || !Lang.active(c).isSpanish()) return null;
        List<String> have = new ArrayList<>();
        for (NeuralVoice.V v : NeuralVoice.ALL) if (NeuralVoice.installed(c, v.id)) have.add(v.id);
        if (t.matches(".*\\b(voz|pon la voz|usa la voz|habla con la voz) (del|de tu) telefono\\b.*")) {
            NeuralVoice.choose(c, "");
            NeuralVoice.release();
            return "Listo, vuelvo a la voz del teléfono.";
        }
        NeuralVoice.V wanted = null;
        for (NeuralVoice.V v : NeuralVoice.ALL) {
            String place = TextTools.norm(v.title.split(",")[0]);   // argentina, mexico, espana
            boolean asked = t.matches(".*\\b(voz|pon la voz|usa la voz|habla con la voz|habla con voz) (de )?" + place + "\\b.*")
                    || (place.equals("espana") && t.matches(".*\\bvoz (espanola|de espana)\\b.*"))
                    || (place.equals("mexico") && t.matches(".*\\bvoz mexicana\\b.*"));
            if (!asked) continue;
            if (wanted == null) wanted = v;
            if (NeuralVoice.installed(c, v.id)) { wanted = v; break; }   // si hay dos del mismo país, la que ya está bajada
        }
        if (wanted != null) {
            if (!NeuralVoice.installed(c, wanted.id))
                return "Esa voz todavía no está bajada. Entra a Ajustes, Personaje y voz, y toca Bajar en «" + wanted.title + "».";
            NeuralVoice.choose(c, wanted.id);
            NeuralVoice.warmUp(c);
            return "Listo, ahora hablo con la voz " + wanted.title + ".";
        }
        if (!have.isEmpty() && t.matches(".*\\b(cambia (de|la|tu) voz|otra voz|siguiente voz|cambiate la voz)\\b.*")) {
            have.add(0, "");   // también la del teléfono
            int i = have.indexOf(NeuralVoice.chosen(c));
            String next = have.get((Math.max(0, i) + 1) % have.size());
            NeuralVoice.choose(c, next);
            if (next.isEmpty()) {
                NeuralVoice.release();
                return "Listo, ahora con la voz del teléfono.";
            }
            NeuralVoice.warmUp(c);
            return "Listo, ahora con la voz " + NeuralVoice.find(next).title + ".";
        }
        return null;
    }

    private static String speed(Context c, float factor, String ok) {
        float now;
        try {
            now = Float.parseFloat(Prefs.get(c, Prefs.KEY_SPEED, "1"));
        } catch (NumberFormatException e) {
            now = 1f;
        }
        float next = Math.max(0.6f, Math.min(1.8f, now * factor));
        Prefs.set(c, Prefs.KEY_SPEED, String.format(Locale.US, "%.2f", next));
        return ok;
    }
}
