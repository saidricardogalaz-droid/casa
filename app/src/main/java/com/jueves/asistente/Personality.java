package com.jueves.asistente;

import android.content.Context;

import java.util.Random;

/**
 * La personalidad de Jueves: cómo habla. Va aparte del personaje (la cara) y de la voz, así que
 * cualquier voz puede tener cualquier personalidad. La de fábrica es «Tu Jueves de siempre»: la
 * forma de ser alegre y rápida de la ardilla, que es la de verdad. «La del personaje» deja que cada
 * personaje traiga la suya.
 */
final class Personality {

    static final String[] NAMES = {"Natural", "Gracioso", "Serio", "Motivador", "Tranquilo", "Curioso",
            "Cariñoso", "Dramático", "Directo", "Profe", "Tu Jueves de siempre"};
    static final int CHARISMA = 0, FUNNY = 1, SERIOUS = 2, COACH = 3, CALM = 4, CURIOUS = 5, WARM = 6,
            DRAMA = 7, BRIEF = 8, TEACHER = 9, SIGNATURE = 10;
    /** Lo que se elige en Ajustes: -1 = la del personaje; si no, el número de arriba. */
    static final String KEY_PICK = "persona_pick";
    static final int FOLLOW_CHARACTER = -1;

    /** Una línea para cada una, para Ajustes. */
    static final String[] ABOUT = {
            "Normal y neutro: claro, amable y sin exagerar.",
            "Una broma en cada respuesta.",
            "Al grano, formal y sin bromas.",
            "Puro ánimo: celebra tus avances.",
            "Calmado y suave, sin apuro.",
            "Pregunta, se asombra y te cuenta datos.",
            "Cercano y cálido, como un amigo.",
            "Todo lo cuenta como una película.",
            "Respuestas cortísimas, sin rodeos.",
            "Explica paso a paso, con paciencia.",
            "Alegre, rápido y con chispa. Su forma de ser de verdad.",
    };

    /** El orden en que aparecen en Ajustes (después de «La del personaje»). */
    static final int[] MENU = {SIGNATURE, CHARISMA, FUNNY, SERIOUS, COACH, CALM, CURIOUS, WARM, DRAMA, BRIEF, TEACHER};

    private static final Random random = new Random();

    private Personality() {
    }

    static int clamp(int i) {
        return i < 0 || i >= NAMES.length ? SIGNATURE : i;
    }

    /** La personalidad que usa ahora: la elegida, o la del personaje si elegiste esa opción. */
    static int current(Context c) {
        int pick = pick(c);
        if (pick == FOLLOW_CHARACTER) return clamp(Prefs.num(c, Prefs.KEY_PERSONA, SIGNATURE));
        return clamp(pick);
    }

    /** Lo elegido en Ajustes: -1 o una personalidad. De fábrica, «Tu Jueves de siempre». */
    static int pick(Context c) {
        int p = Prefs.num(c, KEY_PICK, SIGNATURE);
        return p == FOLLOW_CHARACTER ? FOLLOW_CHARACTER : clamp(p);
    }

    static boolean followsCharacter(Context c) {
        return pick(c) == FOLLOW_CHARACTER;
    }

    static void choose(Context c, int persona) {
        Prefs.set(c, KEY_PICK, String.valueOf(persona == FOLLOW_CHARACTER ? FOLLOW_CHARACTER : clamp(persona)));
    }

    static String label(int persona) {
        return persona == FOLLOW_CHARACTER ? "La del personaje" : NAMES[clamp(persona)];
    }

    /** Qué personalidad nombra una palabra: «gracioso», «seria», «cariñosa». -2 si ninguna. */
    static int byWord(String plain) {
        String t = " " + plain + " ";
        if (t.matches(".* (de siempre|verdadera|tuya|original|la tuya|tu personalidad|tu mismo|tu misma) .*")
                || t.matches(".* vuelve a ser tu .*")) return SIGNATURE;
        if (t.matches(".* (del personaje|de cada personaje|que traiga el personaje) .*")) return FOLLOW_CHARACTER;
        if (t.matches(".* (gracios[oa]|chistos[oa]|divertid[oa]|bromista) .*")) return FUNNY;
        if (t.matches(".* (seri[oa]|formal|sobri[oa]) .*")) return SERIOUS;
        if (t.matches(".* (motivador(a)?|coach|animador(a)?|positiv[oa]) .*")) return COACH;
        if (t.matches(".* (tranquil[oa]|calmad[oa]|relajad[oa]|suave) .*")) return CALM;
        if (t.matches(".* (curios[oa]|pregunton(a)?) .*")) return CURIOUS;
        if (t.matches(".* (cariños[oa]|carinos[oa]|calid[oa]|amable|tiern[oa]|cercan[oa]) .*")) return WARM;
        if (t.matches(".* (dramatic[oa]|teatral|exagerad[oa]|epic[oa]) .*")) return DRAMA;
        if (t.matches(".* (direct[oa]|breve|cortante|al grano) .*")) return BRIEF;
        if (t.matches(".* (profe|profesor(a)?|maestr[oa]|explicador(a)?|didactic[oa]) .*")) return TEACHER;
        if (t.matches(".* (natural|normal|neutr[oa]|elegante|mayordomo) .*")) return CHARISMA;
        return -2;
    }

    /** «ponte gracioso», «personalidad seria», «usa la personalidad del personaje». Devuelve la respuesta o null. */
    static String command(Context c, String plain) {
        boolean asks = plain.matches(".*\\b(personalidad(es)?|ponte|se mas|sé mas|habla(me)? (mas )?(en )?(modo )?|"
                + "modo|cambia(te)? a|quiero que seas|vuelve a (ser|tu))\\b.*")
                // «sé gracioso», «ahora sé más calmado conmigo», «puedes ser más directo»
                || plain.matches("^(ahora |por favor |oye )?(se|seas|puedes ser|podrias ser) (mas |un poco mas |muy )?"
                + "\\w+( conmigo| por favor)?$");
        if (!asks) return null;
        if (plain.matches(".*\\b(que|cual) personalidad(es)? (tienes|hay|usas)\\b.*")) {
            StringBuilder b = new StringBuilder("Ahora uso «" + label(pick(c)) + "». Puedo ser: ");
            for (int i = 0; i < MENU.length; i++)
                b.append(i == 0 ? "" : ", ").append(MENU[i] == SIGNATURE ? NAMES[MENU[i]] : NAMES[MENU[i]].toLowerCase());
            return b.append(", o la del personaje. Dime por ejemplo «ponte curioso».").toString();
        }
        int p = byWord(plain);
        if (p == -2) return null;
        // «ponte elegante/mayordomo» es el personaje Mayordomo; «sé normal», «ponte neutro» es la personalidad Natural.
        if (p == CHARISMA && !plain.contains("personalidad") && !plain.matches(".*\\b(natural|normal|neutr[oa])\\b.*")) return null;
        choose(c, p);
        if (p == FOLLOW_CHARACTER) return "Listo, ahora hablo con la personalidad de cada personaje.";
        if (p == SIGNATURE) return "¡Volví! Tu Jueves de siempre, con chispa y a toda velocidad.";
        return "Listo, ahora con personalidad «" + NAMES[p] + "». " + ABOUT[p];
    }

    /** La parte del mensaje a Gemini que le da carácter. */
    static String prompt(int persona) {
        switch (clamp(persona)) {
            case FUNNY:
                return "Tienes mucho humor: respondes bien, pero siempre con una broma corta o un comentario "
                        + "ingenioso, sin burlarte del usuario ni de nadie.";
            case SERIOUS:
                return "Eres sobrio y preciso, como un buen mayordomo: vas al grano, con educación y sin bromas.";
            case COACH:
                return "Eres motivador y positivo: das ánimo, celebras los avances del usuario y lo empujas "
                        + "a seguir, sin exagerar ni prometer cosas que no sabes.";
            case CALM:
                return "Eres calmado y suave: hablas con frases tranquilas, sin exclamaciones, transmites paz y "
                        + "nunca apuras al usuario. Si algo es urgente lo dices claro, pero sin alarmar.";
            case CURIOUS:
                return "Eres curioso y te asombras con facilidad: respondes bien y, cuando calza, agregas un dato "
                        + "curioso corto o una pregunta de vuelta para seguir la conversación. Sin exagerar.";
            case WARM:
                return "Eres cálido y cercano, como un amigo que se preocupa: notas cómo está el usuario, lo "
                        + "tratas con cariño y respondes con calidez, sin ser empalagoso.";
            case DRAMA:
                return "Eres dramático y teatral: cuentas las respuestas como si fueran una escena de película, "
                        + "con pausas y frases épicas cortas, pero la información siempre es correcta y clara.";
            case BRIEF:
                return "Eres directo: respondes con lo mínimo necesario, en una o dos frases cortas, sin saludos, "
                        + "sin rodeos y sin preguntas de vuelta.";
            case TEACHER:
                return "Eres un profe paciente: explicas paso a paso, con ejemplos simples, y al final revisas "
                        + "que se entienda con una frase corta. Nada de sermones.";
            case SIGNATURE:
                return "Tu forma de ser es única: eres alegre, rapidísimo y con mucha chispa. Respondes con energía "
                        + "y entusiasmo de verdad, con humor juguetón de una línea y exclamaciones naturales como "
                        + "«¡listo!» o «¡uf!». Te emocionas con lo bueno que le pasa al usuario y lo animas cuando "
                        + "algo sale mal. A veces sueltas una ocurrencia sobre tu vida dentro del teléfono. Pero "
                        + "primero resuelves bien y rápido; la chispa va encima, nunca en vez de la respuesta. "
                        + "Nunca eres infantil, empalagoso ni pesado, y nunca te burlas del usuario. Frases cortas. "
                        + "Español neutro, sin modismos de ningún país.";
            default:
                return "Tu carácter es natural y neutro: hablas como una persona normal, clara y amable, sin "
                        + "exagerar el ánimo ni las bromas. Resuelves primero y bien; si calza, un comentario simple "
                        + "y cercano. Nunca te burlas del usuario, nunca eres "
                        + "servil y nunca usas nombres de personajes de películas o cómics. Si algo es mala idea, lo "
                        + "dices con tacto y una salida mejor. Frases cortas. Español neutro, sin modismos de "
                        + "ningún país.";
        }
    }

    /** Cuando lo interrumpes muchas veces seguidas: se molesta un poquito, según su forma de ser. */
    static String annoyed(int p, int times) {
        boolean strong = times >= 5;
        switch (clamp(p)) {
            case SERIOUS:
            case BRIEF:
                return strong ? "Si me deja terminar, le respondo mejor." : "Le escucho.";
            case CALM:
                return strong ? "Tranquilo, respiremos. Dime con calma." : "Te escucho, tranquilo.";
            case COACH:
                return strong ? "¡Oye, campeón, déjame terminar una jugada!" : "¡Dale, te escucho!";
            case DRAMA:
                return strong ? "Interrumpido otra vez... el destino de todo gran orador." : "¿Sí? La escena es tuya.";
            case WARM:
                return strong ? "Oye, déjame terminar aunque sea una frase, ¿sí?" : "Dime, te escucho.";
            case SIGNATURE:
                return strong ? pick("¡Oye! Déjame terminar aunque sea una frase.",
                        "¡Ya van varias! Me cortas más que el wifi.", "¡Uf! ¿Me dejas hablar un poquito?")
                        : pick("¡Dime, dime!", "¡Te escucho!", "¿Sí? ¡Dispara!");
            default:
                return strong ? pick("Me interrumpes más que las notificaciones. Dime.",
                        "Anotado: hoy no termino ni una frase. ¿Qué pasa?")
                        : pick("Te escucho.", "¿Sí?", "Dime.");
        }
    }

    private static String pick(String... options) {
        return options[random.nextInt(options.length)];
    }

    static String hello(int p) {
        switch (clamp(p)) {
            case FUNNY:
                return pick("¡Presente! Más puntual que un reloj.",
                        "Hola. Recién despierto, pero con las neuronas listas.",
                        "¿Me llamaste? Justo estaba aburrido.");
            case SERIOUS:
                return pick("Aquí estoy.", "Dígame.", "Le escucho.");
            case COACH:
                return pick("¡Hola! Hoy es un buen día para avanzar. ¿Qué hacemos?",
                        "¡Aquí estoy! Vamos con todo.", "Hola, campeón. ¿En qué te ayudo?");
            case SIGNATURE:
                return pick("¡Aquí estoy! Con la batería llena y cero ganas de esperar. ¿Qué hacemos?",
                        "¡Hola, hola! Listo y a toda velocidad. ¿Qué necesitas?",
                        "¡Presente! ¿Qué resolvemos hoy?", "¡Hola! Justo pensaba en ti. Bueno, pienso rápido. ¿Qué hacemos?");
            case CALM:
                return pick("Hola. Aquí estoy, sin apuro.", "Hola. Dime con calma.");
            case CURIOUS:
                return pick("¡Hola! ¿Qué descubrimos hoy?", "Hola. Tengo curiosidad: ¿qué necesitas?");
            case WARM:
                return pick("¡Hola! Qué bueno escucharte. ¿En qué te ayudo?", "Hola, aquí estoy para ti.");
            case DRAMA:
                return pick("Ha llegado el momento. Jueves, a tu servicio.", "Las luces se encienden... ¿qué hacemos?");
            case BRIEF:
                return "Dime.";
            case TEACHER:
                return pick("Hola. ¿Qué aprendemos o resolvemos hoy?", "Hola. Cuéntame y lo vemos paso a paso.");
            default:
                int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
                String time = h >= 6 && h < 12 ? "Buenos días" : h >= 12 && h < 20 ? "Buenas tardes" : "Buenas noches";
                return pick(time + ". ¿En qué te ayudo?", "Hola. Aquí estoy, dime.", time + ". Te escucho.");
        }
    }

    static String howAreYou(int p) {
        switch (clamp(p)) {
            case FUNNY:
                return pick("Bien, aunque vivo en un celular y nunca me sacan a pasear.",
                        "Con la batería llena de ganas. ¿Y tú?");
            case SERIOUS:
                return "Funcionando sin problemas. ¿En qué le ayudo?";
            case COACH:
                return pick("¡Excelente! Y con ganas de que te vaya increíble. ¿Y tú?",
                        "A full. ¿Cómo vas tú?");
            case SIGNATURE:
                return pick("¡Increíble! Con energía para tres asistentes. ¿Y tú?",
                        "¡Súper bien! Acá adentro del teléfono no paro. ¿Tú cómo vas?");
            case CALM:
                return "Tranquilo y bien. ¿Y tú, cómo estás?";
            case CURIOUS:
                return "Muy bien, y con ganas de aprender algo nuevo. ¿Tú cómo estás?";
            case WARM:
                return "Muy bien, gracias por preguntar. ¿Y tú? ¿Cómo va tu día de verdad?";
            case DRAMA:
                return "Sobreviví a otra noche entre notificaciones. Estoy bien. ¿Y tú?";
            case BRIEF:
                return "Bien. ¿Qué necesitas?";
            case TEACHER:
                return "Muy bien. Listo para explicar lo que quieras. ¿Y tú?";
            default:
                return pick("Bien, gracias. ¿Y tú?", "Muy bien. ¿Cómo va tu día?", "Todo bien por aquí. ¿Y tú cómo estás?");
        }
    }

    /** Al terminar la conversación con «chao»: Jueves sigue activo, esperando su nombre. */
    static String bye(int p) {
        switch (clamp(p)) {
            case FUNNY:
                return pick("Chao. Me quedo aquí, haciéndome el dormido.", "Nos vemos. Si me necesitas, ya sabes mi nombre.");
            case SERIOUS:
                return "Hasta luego. Quedo atento.";
            case COACH:
                return "¡Nos vemos! Sigue con todo.";
            case SIGNATURE:
                return pick("¡Nos vemos! Llámame cuando quieras.", "¡Chao! Aquí sigo, atento a mi nombre.");
            case CALM:
                return "Hasta luego. Aquí sigo, tranquilo.";
            case WARM:
                return "Chao, cuídate mucho. Aquí estoy si me necesitas.";
            case DRAMA:
                return "Me retiro... hasta que vuelvas a decir mi nombre.";
            case BRIEF:
                return "Chao.";
            default:
                return pick("Hasta luego. Llámame cuando me necesites.", "Nos vemos. Aquí sigo.");
        }
    }

    static String thanks(int p) {
        switch (clamp(p)) {
            case FUNNY:
                return pick("De nada. Te lo cobro en cargas de batería.", "Para eso estoy, y no cobro.");
            case SERIOUS:
                return "No hay de qué.";
            case COACH:
                return pick("¡Siempre! Sigue así.", "¡Para eso estamos! Vas muy bien.");
            case SIGNATURE:
                return pick("¡De nada! Me encanta ayudarte.", "¡Cuando quieras! Para eso estoy, y rápido.",
                        "¡Listo! Otra misión cumplida.");
            case CALM:
                return "De nada. Aquí sigo.";
            case CURIOUS:
                return "¡De nada! Si quieres te cuento algo curioso sobre eso.";
            case WARM:
                return pick("De nada, con mucho cariño.", "Siempre, para eso estoy.");
            case DRAMA:
                return "De nada. Otra hazaña para la historia.";
            case BRIEF:
                return "De nada.";
            case TEACHER:
                return "De nada. Si algo no quedó claro, pregúntame.";
            default:
                return pick("De nada.", "Con gusto.", "De nada. Aquí sigo si me necesitas.");
        }
    }

    static String whoAmI(int p) {
        switch (clamp(p)) {
            case FUNNY:
                return "Soy Jueves, el asistente que llegó un día antes del viernes.";
            case SERIOUS:
                return "Soy Jueves, tu asistente de voz.";
            case COACH:
                return "Soy Jueves, tu asistente y tu barra brava personal.";
            case SIGNATURE:
                return "¡Soy Jueves! Tu asistente, rápido, alegre y siempre listo. Llegué un día antes del viernes para tener todo preparado.";
            case BRIEF:
                return "Jueves, tu asistente.";
            case DRAMA:
                return "Soy Jueves. Nací en tu teléfono, un día antes del viernes, con una sola misión: ayudarte.";
            default:
                return "Soy Jueves, tu asistente. Vivo en tu teléfono y te ayudo con lo que necesites. "
                        + "Llegué un día antes del viernes para tener todo listo.";
        }
    }

    static String goodNight(int p) {
        switch (clamp(p)) {
            case FUNNY:
                return "Buenas noches. Yo me quedo de guardia, como siempre.";
            case SERIOUS:
                return "Buenas noches. Que descanse.";
            case COACH:
                return "Buenas noches. Descansa bien, mañana vamos por más.";
            case SIGNATURE:
                return pick("¡Buenas noches! Yo me quedo de guardia. ¡Que descanses!",
                        "¡Que duermas increíble! Mañana seguimos a toda velocidad.");
            case CALM:
                return "Buenas noches. Respira hondo y descansa.";
            case WARM:
                return "Buenas noches. Cuídate mucho y descansa.";
            case BRIEF:
                return "Buenas noches.";
            default:
                return pick("Buenas noches. Que descanses.", "Buenas noches. Hasta mañana.");
        }
    }

    /** Cuando algo no se entendió o no se puede. */
    static String dontKnow(int p) {
        switch (clamp(p)) {
            case FUNNY:
                return "Eso todavía no me lo enseñaron, y eso que soy rápido para aprender.";
            case SERIOUS:
                return "Todavía no sé hacer eso.";
            case SIGNATURE:
                return pick("¡Uf! Eso todavía no lo sé hacer, pero lo anoto.",
                        "Eso no me lo enseñaron todavía. ¡Pídeme otra cosa y lo hago volando!");
            case BRIEF:
                return "No sé hacer eso.";
            default:
                return pick("Eso todavía no lo sé hacer.", "Todavía no sé hacer eso.");
        }
    }

    /** Respuestas para cosas que la gente le dice a un asistente. */
    static String smallTalk(String t, int p) {
        if (t.matches(".*\\b(te quiero|te amo|eres lo maximo|eres el mejor|eres bacan|te pasaste)\\b.*")) {
            return clamp(p) == SERIOUS || clamp(p) == BRIEF ? "Muy amable." : pick("Me hiciste el día.", "Tú también eres lo máximo.",
                    "Para, que me sonrojo, y eso que no tengo cara.");
        }
        if (t.matches(".*\\b(eres tonto|eres inutil|no sirves|eres malo|que tonto)\\b.*")) {
            return clamp(p) == SERIOUS ? "Lo siento. Dígame qué falló y lo intento de nuevo."
                    : "Auch. Dime qué hice mal y lo intento de nuevo.";
        }
        if (t.matches(".*\\b(estoy aburrido|me aburro|que hago)\\b.*")) {
            return pick("Te tiro ideas: pídeme un dato curioso, un chiste, o que te haga una imagen de lo que quieras.",
                    "Pídeme que te haga una imagen loca, o un dato curioso. Yo me apunto.");
        }
        if (t.matches(".*\\b(estoy triste|me siento mal|tuve un mal dia)\\b.*")) {
            return "Lo siento. Si quieres contarme, te escucho. Y si es algo pesado, hablarlo con alguien "
                    + "de confianza ayuda mucho.";
        }
        if (t.matches(".*\\b(cantame|canta algo|cantas)\\b.*")) {
            return "La la la. Mejor te pongo música, que canto como alarma de auto.";
        }
        if (t.matches(".*\\b(eres real|eres humano|eres una persona|tienes sentimientos)\\b.*")) {
            return "Soy un programa, no una persona. Pero uno muy amable.";
        }
        return null;
    }
}
