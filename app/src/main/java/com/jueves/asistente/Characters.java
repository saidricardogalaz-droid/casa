package com.jueves.asistente;

import android.content.Context;

/**
 * Los personajes de Jueves: cada uno junta una forma de hablar (personalidad), un
 * estilo de voz (tono y velocidad) y una cara con ojos propios. Elegir uno cambia
 * las tres cosas de una vez; Jueves sigue respondiendo a «jueves».
 */
final class Characters {

    static final String KEY = "character";

    /** Forma de los ojos. */
    static final int ROUND = 0, OVAL = 1, BAR = 2, HAPPY = 3, SLEEPY = 4, WIDE = 5, PIXEL = 6, DOT = 7, BIG = 8, ALIEN = 9;

    static final class Char {
        final String name, line, about, style, sample;
        final int persona, eyes, color;

        Char(String name, String line, String about, int persona, String style, int eyes, int color, String sample) {
            this.name = name;
            this.line = line;
            this.about = about;
            this.persona = persona;
            this.style = style;
            this.eyes = eyes;
            this.color = color;
            this.sample = sample;
        }
    }

    static final Char[] ALL = {
            new Char("Jueves", "El de siempre.", "Tu asistente de siempre, leal, rápido y alegre.", Personality.CHARISMA, "Normal",
                    ROUND, 0xFF27DDEE, "Hola, soy Jueves. Todo en orden por aquí. ¿Qué resolvemos hoy?"),
            new Char("Chispa", "El que te saca una risa.", "Rápido y con una broma en cada respuesta.", Personality.FUNNY,
                    "Rápida", OVAL, 0xFFFF9A3D, "¡Hola! Soy Chispa. Respondo rápido y con broma incluida, sin cobro extra."),
            new Char("Mayordomo", "Formal y preciso.", "Va al grano, con educación y sin bromas.", Personality.SERIOUS,
                    "Grave", BAR, 0xFFFFC76A, "Buenas. A su servicio. Dígame qué necesita y me encargo."),
            new Char("Coach", "Puro ánimo.", "Celebra tus avances y te empuja a seguir.", Personality.COACH,
                    "Aguda", HAPPY, 0xFF7CF29A, "¡Hola, campeón! Hoy avanzamos sí o sí. ¿Con qué empezamos?"),
            new Char("Calma", "Sin apuro.", "Habla despacio y suave. Ideal de noche.", Personality.CALM,
                    "Tranquila", SLEEPY, 0xFFB79CFF, "Hola. Tranquilo, vamos de a poco. Aquí estoy."),
            new Char("Narrador", "Como en un documental.", "Voz pausada que cuenta todo con estilo.", Personality.DRAMA,
                    "Narrador", WIDE, 0xFFE6F4F7, "En un teléfono cualquiera, un asistente despierta. Su nombre: Jueves."),
            new Char("Robot", "Bip, bup.", "Voz de máquina y frases cortas.", Personality.BRIEF,
                    "Robot", PIXEL, 0xFFFF7A8A, "Sistema en línea. Unidad Jueves lista para recibir órdenes."),
            new Char("Ardilla", "Voz finita y acelerada.", "Su forma de ser es la de Jueves de verdad: alegre y con chispa.", Personality.SIGNATURE,
                    "Ardilla", DOT, 0xFFFF7AC8, "¡Hola hola! Soy la ardilla. Tengo nueces y ganas de ayudar."),
            new Char("Gigante", "Grave y lento.", "Como un oso amable.", Personality.WARM,
                    "Gigante", BIG, 0xFF8FB3C8, "Hoooola. Soy grande, pero tranquilo. ¿Qué hacemos?"),
            new Char("Alien", "Viene de otro planeta.", "Y se le nota en la voz.", Personality.CURIOUS,
                    "Alienígena", ALIEN, 0xFFB6FF5C, "Saludos, terrícola. Vengo en paz y con wifi."),
    };

    private Characters() {
    }

    /** El personaje elegido. Si nunca eligió uno, busca el que calza con su voz y personalidad. */
    static int current(Context c) {
        int i = Prefs.num(c, KEY, -1);
        if (i >= 0 && i < ALL.length) return i;
        int persona = Personality.clamp(Prefs.num(c, Prefs.KEY_PERSONA, Personality.SIGNATURE));
        String style = Prefs.get(c, Prefs.KEY_STYLE, "Normal");
        for (int k = 0; k < ALL.length; k++) {
            if (ALL[k].persona == persona && ALL[k].style.equals(style)) return k;
        }
        for (int k = 0; k < ALL.length; k++) if (ALL[k].style.equals(style)) return k;
        return 0;
    }

    static void choose(Context c, int i) {
        Char ch = ALL[i];
        Prefs.set(c, KEY, String.valueOf(i));
        Prefs.set(c, Prefs.KEY_PERSONA, String.valueOf(ch.persona));
        Prefs.set(c, Prefs.KEY_STYLE, ch.style);
    }

    /** "ponte en modo coach", "cambia a chispa", "personaje robot". Devuelve la respuesta o null. */
    static String command(Context c, String plain) {
        if (plain.matches(".*\\b(jueves normal|el de siempre|modo normal|personaje jueves|vuelve a ser (el )?jueves)\\b.*")) {
            choose(c, 0);
            return "Listo, vuelvo a ser el Jueves de siempre.";
        }
        if (!plain.matches(".*\\b(modo|personaje|ponte|cambia(te)? a|se tu|quiero a|habla como|cambia de personaje)\\b.*")) return null;
        for (int i = 1; i < ALL.length; i++) {
            String n = Places.plain(ALL[i].name);
            if (plain.matches(".*\\b" + n + "\\b.*")) {
                choose(c, i);
                return "Listo, ahora soy " + ALL[i].name + ". " + ALL[i].about;
            }
        }
        if (plain.matches(".*\\b(cambia de personaje|otro personaje|siguiente personaje)\\b.*")) {
            int next = (current(c) + 1) % ALL.length;
            choose(c, next);
            return "Listo, ahora soy " + ALL[next].name + ". " + ALL[next].about;
        }
        return null;
    }
}
