package com.jueves.asistente;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * «Abre el mapa», «llévame a los ajustes de voz», «muéstrame mis lugares»: lleva a cualquier parte
 * de Jueves por voz. Devuelve a dónde ir (para MainActivity.EXTRA_GO) y cómo decirlo.
 */
final class Sections {

    private Sections() {
    }

    /** {nombres que lo llaman (regex), destino, cómo se dice}. */
    private static final String[][] PLACES = {
            {"mapa|mapa 3d|mapa de jueves|tu mapa|mapa de tiendas|tiendas|tiendas cerca|lugares cerca|que hay cerca|cerca de ti|cerca de mi", "tile:tileNearby", "Cerca de ti"},
            {"mis lugares|lugares guardados|lugares", "tile:tileSpots", "tus lugares"},
            {"notas|nota|notas y lista|lista|listas|lista de compras|mis notas", "tile:tileLists", "tus notas"},
            {"red neuronal|tu red neuronal|mi red neuronal|lo que sabes de mi|lo que sabes|tu memoria|memoria|arbol", "tile:tileMemory", "tu red neuronal"},
            {"mi casa|casa|luces|mis luces|ampolletas", "tile:tileHome", "Mi casa"},
            {"sol y luna|sol|luna", "tile:tileSky", "el sol y la luna"},
            {"lluvia y aire|lluvia|calidad del aire|aire|pronostico", "tile:tileWeather", "la lluvia y el aire"},
            {"sismos|temblores|terremotos", "tile:tileQuakes", "los sismos"},
            {"temporizador|timer|cronometro", "tile:tileTimer", "el temporizador"},
            {"alarmas|alarma|mis alarmas", "tile:tileAlarm", "las alarmas"},
            {"recorrido|recorrido de mi casa", "tile:tileTour", "el recorrido"},
            {"dibujo|dibujar|dibuja una orden|pizarra|modo dibujo", "tile:tileDraw", "la pizarra para dibujar órdenes"},
            {"se[nñ]as|modo se[nñ]as|modo de se[nñ]as|camara de se[nñ]as|gestos|modo gestos", "tile:tileSigns", "el modo Señas"},
            {"inicio|pantalla de inicio|portada", "page:0", "el inicio"},
            {"chat|conversacion|nuestro chat|el chat de jueves", "page:1", "el chat"},
            {"panel|herramientas|tus herramientas|mini apps|apps de jueves", "page:2", "el panel"},
            {"ajustes de jueves|tus ajustes|configuracion de jueves|tu configuracion", "page:3", "tus ajustes"},
            {"ayuda|que puedes hacer|guia", "page:4", "la ayuda"},
            {"personajes|personaje|voces|voz|tu voz|personaje y voz|ajustes de (?:la )?voz|ajustes de voces|ajustes del personaje", "set:0", "Personaje y voz"},
            {"idiomas|idioma|ajustes de idioma", "set:1", "Idioma"},
            {"como te llamo|palabras para despertarte|como te despierto", "set:2", "Cómo lo llamas"},
            {"sonidos|ajustes de sonido|ajustes de conversacion", "set:3", "Conversación y sonidos"},
            {"inteligencia|claves|clave de gemini|claves de gemini|respaldo gratis|groq|claves de groq|ajustes de (?:la )?inteligencia", "set:4", "Inteligencia"},
            {"ciudad|ajustes de ciudad|ajustes de musica|ajustes de la musica", "set:5", "Ciudad y música"},
            {"manejar apps|permisos de apps", "set:6", "Manejar apps"},
            {"jueves en el pc|ajustes del pc|conexion con el pc|conectar el pc|el pc|pc|computador", "setpc", "Jueves en el PC"},
            {"mis creaciones|creaciones|lo que creaste|lo que has creado", "creations", "tus creaciones"},
    };

    private static final Pattern ASK = Pattern.compile(
            "^(?:jueves )?(?:(?:me )?(?:puedes|podrias) )?(?:abre|abreme|abrir|abri|conecta|conectar|muestrame|mostrame|ensename|ense[nñ]ame|llevame (?:a|al)|"
                    + "lleva me a|anda (?:a|al)|ve (?:a|al)|vamos (?:a|al)|ir (?:a|al)|entra (?:a|al)|entrar a|pasa (?:a|al)|quiero ver|quiero ir (?:a|al))"
                    + " (.+?)(?: porfa| por favor)?$");

    /** {destino, cómo se dice} o null si no es una parte de Jueves. */
    static String[] route(String t) {
        if (t == null) return null;
        Matcher m = ASK.matcher(t.trim());
        if (!m.matches()) return null;
        String full = m.group(1).trim();
        // «Llévame a casa» o «vamos a la casa» es ir a tu casa con el mapa, no abrir Mi casa.
        boolean travel = t.trim().matches("^(?:jueves )?(?:(?:me )?(?:puedes|podrias) )?(?:llevame|lleva me|anda|ve|vamos|ir|quiero ir) (?:a|al) .*");
        String bare = full.replaceFirst("^(?:el|la|los|las|al|a) ", "");
        String plain = bare.replaceFirst("^(?:mi|mis|tu|tus) ", "").replaceFirst(" de jueves$", "");
        for (String what : new String[]{bare, bare.replaceFirst(" de jueves$", ""), plain}) {
            for (String[] p : PLACES) {
                if (what.matches("(?:" + p[0] + ")")) {
                    if (travel && p[1].equals("tile:tileHome")) return null;
                    return new String[]{p[1], p[2]};
                }
            }
        }
        return null;
    }

    /** Lo que dice al llevarte. */
    static String say(String name) {
        String to = ("a " + name).replaceFirst("^a el ", "al ");
        String[] o = {"Te llevo " + to + ".", "Aquí tienes " + name + ".", "Listo, " + name + "."};
        return o[(int) (System.nanoTime() % o.length)];
    }
}
