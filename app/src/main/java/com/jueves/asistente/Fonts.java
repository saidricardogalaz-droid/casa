package com.jueves.asistente;

import android.content.Context;
import android.graphics.Typeface;

/** Las letras de Jueves: Space Grotesk para textos, JetBrains Mono para datos y Orbitron (ancha) para títulos y la hora. */
final class Fonts {
    private static Typeface mono, monoBold, light, medium, bold, wide, wideBold;

    private Fonts() {
    }

    private static Typeface load(Context c, int id, Typeface fallback) {
        try {
            Typeface t = c.getResources().getFont(id);
            return t != null ? t : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    static Typeface mono(Context c) {
        if (mono == null) mono = load(c, R.font.mono_regular, Typeface.MONOSPACE);
        return mono;
    }

    static Typeface monoBold(Context c) {
        if (monoBold == null) monoBold = load(c, R.font.mono_bold, Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        return monoBold;
    }

    static Typeface light(Context c) {
        if (light == null) light = load(c, R.font.grotesk_light, Typeface.create("sans-serif-light", Typeface.NORMAL));
        return light;
    }

    static Typeface medium(Context c) {
        if (medium == null) medium = load(c, R.font.grotesk_medium, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return medium;
    }

    static Typeface bold(Context c) {
        if (bold == null) bold = load(c, R.font.grotesk_bold, Typeface.DEFAULT_BOLD);
        return bold;
    }

    /** Letra ancha y geométrica para etiquetas de sección y el nombre de Jueves. */
    static Typeface wide(Context c) {
        if (wide == null) wide = load(c, R.font.orbitron_medium, medium(c));
        return wide;
    }

    /** La ancha en negrita: el reloj grande y el nombre JUEVES. */
    static Typeface wideBold(Context c) {
        if (wideBold == null) wideBold = load(c, R.font.orbitron_bold, bold(c));
        return wideBold;
    }
}
