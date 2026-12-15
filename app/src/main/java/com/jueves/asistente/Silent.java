package com.jueves.asistente;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/**
 * Órdenes sin escribir y sin hablar: un dibujo hecho con el dedo (DrawActivity) o una seña con la
 * mano frente a la cámara (LookActivity, modo Señas). Nada está programado de antes: Gemini mira el
 * dibujo o la seña, dice qué orden cree que es y Jueves la hace como si se la hubieras dicho.
 *
 * Lo que manda mensajes, llama, compra o borra no se hace así: eso se confirma de palabra o escrito.
 */
final class Silent {

    /** Lo que entendió: la orden («pon una alarma a las 7») y cómo la entendió («un reloj con un 7»). */
    static final class Guess {
        final String order, saw;
        final boolean stop;
        /** Lo que leyó escrito a mano, tal cual (vacío si era un dibujo sin letras). */
        String read = "";

        Guess(String order, String saw, boolean stop) {
            this.order = order;
            this.saw = saw;
            this.stop = stop;
        }
    }

    private Silent() {
    }

    private static final String COMMON = "Jueves es un asistente del teléfono: pone alarmas y temporizadores, prende y apaga "
            + "luces de la casa, la linterna, sube o baja el volumen y el brillo, dice el clima y la hora, pone música, "
            + "abre apps (YouTube, Spotify, WhatsApp, la cámara), abre sus partes (el mapa, notas, mis lugares), anota "
            + "cosas, crea imágenes y responde preguntas. "
            + "Responde SOLO un JSON: {\"orden\": \"...\", \"vi\": \"...\"}. «orden» es la orden en español, corta, "
            + "como la diría una persona en voz alta (por ejemplo «pon una alarma a las 7», «prende la luz», «pon "
            + "música», «abre el mapa», «¿va a llover hoy?»). «vi» es lo que viste, en pocas palabras (por ejemplo "
            + "«un reloj con un 7»). Si no hay una orden clara, responde {\"orden\": \"\", \"vi\": \"...\"}. "
            + "No inventes órdenes de mandar mensajes, llamar, comprar ni borrar.";

    static String drawingPrompt() {
        return "Te muestran un dibujo hecho con el dedo en la pantalla del teléfono. Es una orden para Jueves, sin "
                + "palabras: interprétala como lo haría un amigo atento. Ejemplos: un reloj con un número es una alarma a "
                + "esa hora; un reloj de arena con un número es un temporizador de esos minutos; una ampolleta o bombilla es "
                + "prender la luz (tachada, apagarla); una nota musical es poner música; una nube con gotas es "
                + "preguntar si va a llover; un sol es el clima; una flecha hacia arriba o abajo junto a un parlante es "
                + "subir o bajar el volumen; una casa es abrir Mi casa; un mapa o un alfiler es abrir el mapa; un signo "
                + "de pregunta con algo dibujado es preguntar qué es eso. "
                + "MUY IMPORTANTE, si hay letras o números escritos a mano: léelos con calma, palabra por palabra y "
                + "letra por letra, siguiendo los trazos aunque estén torcidos, unidos o desordenados. Es letra de "
                + "dedo en una pantalla, así que las letras salen grandes y feas: piensa qué palabra en español con "
                + "sentido es la más probable (por ejemplo «alrma» es «alarma», «pon musica» es «pon música»), y "
                + "fíjate bien en los números que se confunden (1 y 7, 4 y 9, 0 y 6, 5 y S, 2 y Z). Puede tener varias "
                + "líneas: léelas de arriba hacia abajo. Si está escrito, la orden es lo que dice, completada para "
                + "que se entienda (por ejemplo «alarma 7» es «pon una alarma a las 7»). En ese caso agrega al JSON "
                + "\"leí\": \"...\" con el texto exacto que leíste, ya corregido. " + COMMON;
    }

    static String gesturePrompt() {
        return "Te muestran dos fotos de la cámara de adelante: la primera durante un gesto y la segunda al final. "
                + "Alguien le hace una seña con la mano a Jueves, sin hablar, como una orden. Interprétala como lo "
                + "haría un amigo atento, mirando la mano, los dedos y hacia dónde apunta. Ejemplos: pulgar arriba es "
                + "decir que sí o que está bien; mostrar dedos seguidos de un gesto de reloj o tocarse la muñeca es una "
                + "alarma o un temporizador de esos minutos; apuntar a una lámpara es prender la luz; el dedo índice en "
                + "los labios es silenciar a Jueves; una mano haciendo como que escribe es abrir notas; hacer música "
                + "con la mano (como tocar guitarra) es poner música; la mano sobre los ojos como visera es preguntar "
                + "el clima. Si muestra un papel o una pantalla con algo escrito, la orden es lo que dice (por ejemplo «alarma 7» es poner una "
                + "alarma a las 7). Si muestra un objeto a propósito, piensa qué querría: un vaso vacío es recordarle tomar agua "
                + "en una hora, un libro es un temporizador de lectura de 25 minutos, unas llaves es preguntar si va a llover "
                + "antes de salir. Las manos juntas bajo la cara como almohada es «buenas noches, pon el modo no molestar». "
                + "La palma abierta hacia la cámara, quieta, es «alto»: en ese caso responde "
                + "{\"orden\": \"ALTO\", \"vi\": \"la palma abierta\"}. Si solo se ve una cara, nadie o un movimiento sin "
                + "intención, no hay orden. " + COMMON;
    }

    /** Pregunta a Gemini (o al respaldo) qué orden es. Lanza GeminiException si no se pudo. */
    static Guess interpret(String key, String system, List<byte[]> jpegs) throws Exception {
        JSONArray extra = new JSONArray();
        for (byte[] j : jpegs) extra.put(Gemini.jpegPart(j));
        String r = Gemini.lookManyQuick(key, system, "¿Qué orden es?", extra);
        return parse(r);
    }

    static Guess parse(String r) {
        if (r == null) return new Guess("", "", false);
        int a = r.indexOf('{'), b = r.lastIndexOf('}');
        String order = "", saw = "", readText = "";
        if (a >= 0 && b > a) {
            try {
                JSONObject o = new JSONObject(r.substring(a, b + 1));
                order = o.optString("orden", "").trim();
                saw = o.optString("vi", "").trim();
                readText = o.optString("leí", o.optString("lei", "")).trim();
            } catch (Exception ignored) {
            }
        }
        boolean stop = order.equalsIgnoreCase("ALTO");
        if (stop) order = "";
        order = order.replaceAll("[«»\"]", "").replaceAll("\\s+", " ").trim();
        if (order.length() > 160) order = order.substring(0, 160);
        Guess g = new Guess(order, saw, stop);
        g.read = readText.replaceAll("[«»\"]", "").trim();
        return g;
    }

    /** Lo que no se hace con una seña o un dibujo: mandar, llamar, comprar, borrar. */
    static boolean needsWords(String order) {
        String t = CommandHandler.norm(order);
        return t.matches(".*\\b(manda\\w*|envia\\w*|whatsapp|llama\\w*|marca\\w*|mensaje\\w*|correo\\w*|mail|"
                + "compra\\w*|paga\\w*|transfier\\w*|borra\\w*|elimina\\w*|publica\\w*|comparte\\w*)\\b.*");
    }
}
