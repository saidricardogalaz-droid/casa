package com.jueves.asistente;

/**
 * Reconoce las frases de las herramientas 3D: sismos, cielo, nivel y tus
 * lugares con nombre. Devuelve {acción, dato} o null.
 *
 * Acciones: quake, quakes_map, sun (dato "set" o "rise"), moon, sky, level,
 * spot_save (dato: nombre), spot_go (dato: nombre, solo si existe), spot_list,
 * spot_forget (dato: nombre), globe (dato: ciudad), iss, stars (dato: astro), umbrella, uv y
 * clothes (dato: "0" hoy o "1" mañana), weather_map, air, laundry, house, lights.
 */
final class Tools {

    private Tools() {
    }

    static String[] ask(String text) {
        String t = Places.plain(text);
        if (t.isEmpty()) return null;

        // ---- tus lugares
        String here = "(este lugar|esta ubicacion|mi ubicacion|donde estoy|aqui|aca|esto)";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "^(?:guarda|guardame|marca|anota|recuerda) " + here + " como (.+)$").matcher(t);
        if (m.matches()) return new String[]{"spot_save", m.group(2)};
        m = java.util.regex.Pattern.compile("^(?:guarda|guardame|marca) (.+?) (?:aqui|aca|en este lugar|donde estoy)$").matcher(t);
        if (m.matches() && !m.group(1).matches(".*(estacione|auto|carro|coche|moto|camioneta|nota).*")) {
            return new String[]{"spot_save", m.group(1)};
        }
        m = java.util.regex.Pattern.compile("^(?:aqui|aca|este lugar) es (.+)$").matcher(t);
        if (m.matches()) return new String[]{"spot_save", m.group(1)};
        if (t.matches("^(mis lugares|lugares guardados|que lugares (tengo|guardaste|tienes guardados)|muestrame mis lugares)$")) {
            return new String[]{"spot_list", ""};
        }
        m = java.util.regex.Pattern.compile("^(?:borra|olvida|elimina) (?:el lugar|mi lugar|el sitio) (.+)$").matcher(t);
        if (m.matches()) return new String[]{"spot_forget", m.group(1)};
        m = java.util.regex.Pattern.compile("^(?:llevame|guiame|vamos|volvamos|como (?:vuelvo|llego|regreso)|como volver)"
                + "(?: a| al| hasta| hacia| para)? (.+)$").matcher(t);
        if (m.matches()) return new String[]{"spot_go", m.group(1).replaceFirst("^(a|al) ", "")};

        // ---- sismos
        if (t.matches(".*\\b(tiembla|temblo|temblando|esta temblando)\\b.*")
                || t.matches(".*\\b(hubo|ha habido|hay|fue) (un |algun )?(temblor|sismo|terremoto)\\b.*")
                || t.matches(".*\\bultimo (temblor|sismo)\\b.*")
                || t.matches("^(los )?(sismos|temblores)( de hoy| cerca| recientes| de la semana| en 3d)?$")
                || t.matches("^(un |el )?(temblor|sismo)\\??$")) {
            if (t.matches(".*\\b(que hago|que hacer|como (me )?protejo|como actuar|mochila)\\b.*")) return null;
            boolean map = t.matches(".*\\b(muestrame|mapa|3d|ver|semana)\\b.*");
            return new String[]{map ? "quakes_map" : "quake", ""};
        }
        if (t.matches(".*\\b(mapa de (los )?(sismos|temblores)|sismos en 3d)\\b.*")) return new String[]{"quakes_map", ""};

        // ---- cielo
        if (t.matches(".*\\b(a que hora|cuando|hora)( se)? (se pone el sol|atardece|oscurece|anochece|se esconde el sol)\\b.*")
                || t.matches(".*\\b(cuanta luz (me |nos )?queda|cuanto (sol|dia) queda|hora dorada|atardecer de hoy)\\b.*")
                || t.matches("^(atardecer|puesta de sol|a que hora es el atardecer)$")
                || t.matches("^(se pone el sol|atardece|oscurece|anochece|se esconde el sol)( hoy)? (a que hora|cuando)$")) {
            return new String[]{"sun", "set"};
        }
        if (t.matches(".*\\b(a que hora|cuando)( se)? (sale el sol|amanece|aclara)\\b.*")
                || t.matches("^(amanecer|salida del sol|a que hora es el amanecer)$")
                || t.matches("^(sale el sol|amanece|aclara)( ma[nñ]ana| hoy)? (a que hora|cuando)$")) {
            return new String[]{"sun", "rise"};
        }
        if (t.matches(".*\\b(muestrame el cielo|cielo en 3d|mapa del cielo|donde esta el sol|donde esta la luna|donde sale la luna|ver el cielo)\\b.*")) {
            return new String[]{"sky", ""};
        }
        if (t.matches(".*\\bluna\\b.*") && t.matches(".*\\b(fase|como esta|llena|nueva|hoy|esta noche|sale|creciente|menguante|que luna)\\b.*")
                && !t.matches(".*\\b(cancion|pelicula|pon|reproduce|toca)\\b.*")) {
            return new String[]{"moon", ""};
        }

        // ---- nivel
        if (t.matches("^(abre |pon |usa |activa )?(el |un )?nivel( de burbuja)?$")
                || t.matches(".*\\b(nivel de burbuja|esta (derecho|recto|nivelado|chueco|torcido)|quiero nivelar|nivelar (el|la|un|una|esto))\\b.*")) {
            return new String[]{"level", ""};
        }

        // ---- el mundo
        if (t.matches(".*\\b(globo terraqueo|el globo|planeta tierra|la tierra en 3d|el mundo en 3d|mapa del mundo"
                + "|muestrame el mundo|hora en el mundo|horas del mundo|donde es de noche|donde es de dia)\\b.*")) {
            int c = GlobeView.find(t);
            return new String[]{"globe", c >= 0 ? (String) GlobeView.CITIES[c][0] : ""};
        }

        // ---- estación espacial
        if (t.matches(".*\\b(estacion espacial|la iss|la eei)\\b.*")) {
            return new String[]{t.matches(".*\\b(apunta|muestrame donde|buscala|en el cielo ahora)\\b.*") ? "stars" : "iss",
                    "Estación Espacial"};
        }

        // ---- apuntar al cielo
        String star = StarView.findName(t);
        if (t.matches(".*\\b(que estrella es|que estrella|que planeta es|que es ese punto|que hay en el cielo|apunta al cielo"
                + "|apuntar al cielo|mapa de (las )?estrellas|ver las estrellas|muestrame las estrellas|constelaciones)\\b.*")
                || (star != null && t.matches(".*\\b(donde esta|donde estan|donde queda|como encuentro|como veo|se ve|muestrame|busca|buscame)\\b.*"))) {
            return new String[]{"stars", star == null ? "" : star};
        }

        // ---- lluvia, aire, UV y ropa (pronóstico por hora)
        boolean tomorrow = t.matches(".*\\bmanana\\b.*") && !t.matches(".*\\b(esta|en la|por la|de la) manana\\b.*");
        String day = tomorrow ? "1" : "0";
        if (t.matches(".*\\b(paraguas|sombrilla|me voy a mojar|va a llover|llovera|lloviendo|a que hora llueve|cuando llueve)\\b.*")) {
            return new String[]{"umbrella", day};
        }
        if (t.matches(".*\\b(lluvia en 3d|muestrame la lluvia|pronostico por hora|clima por hora|clima en 3d|el tiempo por hora)\\b.*")) {
            return new String[]{"weather_map", "0"};
        }
        if (t.matches(".*\\b(calidad del aire|como esta el aire|contaminacion|smog|esta contaminado|aire limpio|preemergencia|alerta ambiental)\\b.*")) {
            return new String[]{"air", ""};
        }
        if (t.matches(".*\\b(indice uv|radiacion uv|rayos uv|el uv|bloqueador|protector solar|bloqueador solar|me voy a quemar|radiacion)\\b.*")) {
            return new String[]{"uv", day};
        }
        if (t.matches(".*\\b(que me pongo|que ropa (me pongo|uso|llevo)|como me visto|como me abrigo|me abrigo|llevo chaqueta|llevo parka|necesito chaqueta)\\b.*")) {
            return new String[]{"clothes", day};
        }
        if (t.matches(".*\\b(tender (la )?ropa|tiendo (la )?ropa|secar (la )?ropa|se seca la ropa|lavar (la )?ropa hoy)\\b.*")) {
            return new String[]{"laundry", ""};
        }

        // ---- la casa en 3d
        if (t.matches(".*\\b(mi casa en 3d|muestrame (mi|la) casa|la casa en 3d|que luces (estan|hay|quedaron) (prendidas|encendidas)"
                + "|quedo alguna luz|deje (alguna )?luz|hay luces prendidas)\\b.*")) {
            return new String[]{t.matches(".*\\b(que luces|quedo|deje|hay luces)\\b.*") ? "lights" : "house", ""};
        }
        return null;
    }
}
