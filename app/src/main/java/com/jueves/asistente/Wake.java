package com.jueves.asistente;

import java.util.List;

/**
 * Decide si lo que escuchó Vosk es para despertar a Jueves.
 *
 * Además de las frases largas ("oye jueves"), se puede llamar con solo "jueves". Para que no salte
 * con "nos vemos el jueves" o "cada jueves voy al gimnasio", Vosk también reconoce las palabras que
 * suelen ir antes del día (el, este, los, próximo, cada...). Si "jueves" viene después de una de
 * ellas, o en medio de una frase, es el día y no un llamado. Si va al principio, o después de
 * "oye", "hola", "ey" o una sola palabra que Vosk no conoce ("eh", "dime"), es para él.
 */
final class Wake {
    static final String SHORT = "jueves";

    /** Palabras que convierten "jueves" en el día de la semana cuando van justo antes. */
    static final String[] CONTEXT = {"el", "este", "esta", "los", "las", "próximo", "proximo", "cada", "del", "ese",
            "hasta", "al", "un", "otro", "de", "es", "hoy", "mañana", "manana", "pasado", "todos", "desde", "para",
            "a", "y", "o", "sea", "era", "fue", "como", "que", "en", "lunes", "martes", "miércoles", "miercoles",
            "viernes", "sábado", "sabado", "domingo"};
    /** Palabras para llamar que pueden ir antes de "jueves". */
    static final String[] CALLS = {"oye", "hola", "ey", "hey", "ok", "okey", "oiga", "buenas", "buenos", "ya", "bueno",
            "che", "dime", "escucha", "eh", "ah"};
    /** Lo que hace que "jueves" sea un día aunque vaya primero: "jueves santo", "jueves pasado". */
    static final String[] AFTER = {"santo", "pasado", "próximo", "proximo",
            // «jueves dieciocho de diciembre»: con el número del día es la fecha, no un llamado
            "primero", "uno", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez", "once", "doce",
            "trece", "catorce", "quince", "dieciséis", "dieciseis", "diecisiete", "dieciocho", "diecinueve", "veinte",
            "veintiuno", "veintidós", "veintidos", "veintitrés", "veintitres", "veinticuatro", "veinticinco", "veintiséis",
            "veintiseis", "veintisiete", "veintiocho", "veintinueve", "treinta"};

    private Wake() {
    }

    /** Las palabras extra que se agregan a la "gramática" de Vosk para poder decidir bien. */
    static void addGrammar(org.json.JSONArray grammar) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String[] list : new String[][]{CONTEXT, CALLS, AFTER}) {
            for (String w : list) if (seen.add(w)) grammar.put(w);
        }
    }

    /**
     * @param raw      texto tal como lo da Vosk (puede traer "[unk]")
     * @param heard    el mismo texto normalizado (CommandHandler.norm)
     * @param phrases  frases largas normalizadas
     * @param shortOn  si está activado "jueves" a secas
     * @param finished true para el resultado completo, false para el parcial (se decide igual: así
     *                 «jueves» solo despierta apenas lo dices, sin esperar el silencio)
     */
    static boolean matches(String raw, String heard, List<String> phrases, boolean shortOn, boolean finished) {
        if (heard == null || heard.isEmpty()) return false;
        for (String phrase : phrases) {
            if (!phrase.isEmpty() && (" " + heard + " ").contains(" " + phrase + " ")) return true;
        }
        if (!shortOn || raw == null) return false;
        return isCall(raw, finished);
    }

    /** ¿Este "jueves" es un llamado? (ver la explicación de la clase) */
    static boolean isCall(String raw, boolean finished) {
        String[] words = CommandHandler.norm(raw.trim()).split("\\s+");
        int at = -1;
        for (int i = 0; i < words.length; i++) {
            if (words[i].equals(SHORT)) {
                at = i;
                break;
            }
        }
        if (at < 0) return false;
        int unknown = 0;
        for (int i = 0; i < at; i++) {
            String w = words[i];
            if (w.isEmpty()) continue;
            if (w.equals("unk")) {
                unknown++;
                continue;
            }
            if (in(w, CONTEXT)) return false;
            if (!in(w, CALLS)) unknown++;
        }
        // Una palabra desconocida antes vale si después le pides algo ("eh jueves, pon música");
        // "juntémonos jueves" termina en el día, así que no es un llamado.
        if (unknown > 1) return false;
        boolean last = at + 1 >= words.length;
        if (unknown == 1 && last) return false;
        if (!last && in(words[at + 1], AFTER)) {
            // «jueves cinco por cinco» sí es un llamado; «jueves dieciocho (de diciembre)» es la fecha.
            boolean number = !in(words[at + 1], new String[]{"santo", "pasado", "próximo", "proximo"});
            if (!number) return false;
            String next = at + 2 < words.length ? words[at + 2] : "";
            return !(next.isEmpty() || next.equals("de") || next.equals("del") || next.equals("y") || next.equals("a")
                    || next.equals("en") || next.equals("tengo") || next.equals("hay") || next.equals("voy"));
        }
        return true;
    }

    /**
     * Un parcial que termina justo en «jueves»: puede venir «santo» o «pasado». Jueves espera un
     * instante (WAIT ms) a ver el parcial siguiente antes de despertar.
     */
    static boolean endsOnName(String raw) {
        String[] words = CommandHandler.norm(raw == null ? "" : raw.trim()).split("\\s+");
        return words.length > 0 && words[words.length - 1].equals(SHORT);
    }

    static final long WAIT = 400;

    private static boolean in(String w, String[] list) {
        String n = CommandHandler.norm(w);
        for (String x : list) if (CommandHandler.norm(x).equals(n)) return true;
        return false;
    }
}
