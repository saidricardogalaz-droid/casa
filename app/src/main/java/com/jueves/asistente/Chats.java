package com.jueves.asistente;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/**
 * Varias conversaciones en el chat, como en cualquier IA. La conversación abierta vive
 * en {@link Prefs#KEY_HISTORY} (así todo lo demás sigue igual); las otras se guardan
 * aparte con su id. Lo que Jueves sabe de ti ({@code Memory}) es uno solo y se usa en
 * todas.
 */
final class Chats {

    static final String KEY_LIST = "chats";          // líneas "id|título|hora"
    static final String KEY_ACTIVE = "chat_active";
    private static final String SLOT = "history_";
    static final int MAX = 40;

    static final class Chat {
        final String id, title;
        final long time;
        final boolean active;

        Chat(String id, String title, long time, boolean active) {
            this.id = id;
            this.title = title;
            this.time = time;
            this.active = active;
        }
    }

    private Chats() {
    }

    /** El id de la conversación abierta; la primera vez se lo pone a la que ya había. */
    static synchronized String active(Context c) {
        String id = Prefs.get(c, KEY_ACTIVE, "");
        if (id.isEmpty()) {
            id = newId();
            Prefs.set(c, KEY_ACTIVE, id);
        }
        return id;
    }

    /** Título: lo primero que le dijiste, corto. */
    static String titleOf(String raw) {
        List<Prefs.Turn> t = Prefs.parseHistory(raw);
        if (t.isEmpty()) return "Conversación nueva";
        String s = Attach.label(t.get(0).heard).replace('\n', ' ').trim();
        if (s.length() > 42) s = s.substring(0, 40).trim() + "…";
        return s.isEmpty() ? "Conversación" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    static long lastTime(String raw) {
        List<Prefs.Turn> t = Prefs.parseHistory(raw);
        return t.isEmpty() ? 0 : t.get(t.size() - 1).time;
    }

    /** Todas, la abierta incluida, de la más reciente a la más antigua. */
    static synchronized List<Chat> list(Context c) {
        String act = active(c);
        String cur = Prefs.get(c, Prefs.KEY_HISTORY, "");
        List<Chat> out = new ArrayList<>();
        out.add(new Chat(act, titleOf(cur), Math.max(1, lastTime(cur)), true));
        for (String[] e : entries(c)) {
            if (e[0].equals(act)) continue;
            long t = 0;
            try {
                t = Long.parseLong(e[2]);
            } catch (NumberFormatException ignored) {
            }
            out.add(new Chat(e[0], Prefs.unescape(e[1]), t, false));
        }
        // la abierta va primero si es nueva; si no, por fecha
        if (!cur.isEmpty()) out.sort((a, b) -> Long.compare(b.time, a.time));
        return out;
    }

    /** Busca en el título y en lo que se habló. */
    static synchronized List<Chat> find(Context c, String query) {
        String q = TextTools.norm(query == null ? "" : query.trim());
        List<Chat> all = list(c);
        if (q.isEmpty()) return all;
        List<Chat> out = new ArrayList<>();
        for (Chat ch : all) {
            String raw = ch.active ? Prefs.get(c, Prefs.KEY_HISTORY, "") : Prefs.get(c, SLOT + ch.id, "");
            StringBuilder b = new StringBuilder(ch.title);
            for (Prefs.Turn t : Prefs.parseHistory(raw)) b.append(' ').append(Attach.label(t.heard)).append(' ').append(Talk.plain(t.said));
            if (TextTools.norm(b.toString()).contains(q)) out.add(ch);
        }
        return out;
    }

    /** Guarda la abierta en su lugar y deja una nueva en blanco. Si la abierta está vacía, se queda en ella. */
    static synchronized void startNew(Context c) {
        if (Prefs.get(c, Prefs.KEY_HISTORY, "").isEmpty()) return;
        stash(c);
        Prefs.set(c, Prefs.KEY_HISTORY, "");
        Prefs.set(c, KEY_ACTIVE, newId());
    }

    /** Abre otra conversación guardada. */
    static synchronized void open(Context c, String id) {
        if (id == null || id.equals(active(c))) return;
        stash(c);
        Prefs.set(c, Prefs.KEY_HISTORY, Prefs.get(c, SLOT + id, ""));
        Prefs.set(c, SLOT + id, "");
        Prefs.set(c, KEY_ACTIVE, id);
        drop(c, id);
    }

    /** Borra una conversación. Si era la abierta, abre la más reciente que quede (o una nueva). */
    static synchronized void delete(Context c, String id) {
        if (id.equals(active(c))) {
            Prefs.set(c, Prefs.KEY_HISTORY, "");
            List<String[]> rest = entries(c);
            if (rest.isEmpty()) {
                Prefs.set(c, KEY_ACTIVE, newId());
            } else {
                String next = rest.get(0)[0];
                Prefs.set(c, Prefs.KEY_HISTORY, Prefs.get(c, SLOT + next, ""));
                Prefs.set(c, SLOT + next, "");
                Prefs.set(c, KEY_ACTIVE, next);
                drop(c, next);
            }
        } else {
            Prefs.set(c, SLOT + id, "");
            drop(c, id);
        }
    }

    /** Las últimas vueltas de la conversación abierta, para que Gemini siga el hilo de esa. */
    static List<Prefs.Turn> recent(Context c, int n) {
        List<Prefs.Turn> all = Prefs.history(c);
        return all.subList(Math.max(0, all.size() - n), all.size());
    }

    // ------------------------------------------------------------------ guardado

    private static void stash(Context c) {
        String cur = Prefs.get(c, Prefs.KEY_HISTORY, "");
        String id = active(c);
        if (cur.isEmpty()) return;
        Prefs.set(c, SLOT + id, cur);
        drop(c, id);
        List<String[]> e = entries(c);
        e.add(0, new String[]{id, Prefs.escape(titleOf(cur)), String.valueOf(lastTime(cur))});
        while (e.size() > MAX) {
            String[] old = e.remove(e.size() - 1);
            Prefs.set(c, SLOT + old[0], "");
        }
        save(c, e);
    }

    private static void drop(Context c, String id) {
        List<String[]> e = entries(c);
        e.removeIf(x -> x[0].equals(id));
        save(c, e);
    }

    static List<String[]> entries(Context c) {
        List<String[]> out = new ArrayList<>();
        String raw = Prefs.get(c, KEY_LIST, "");
        if (raw.isEmpty()) return out;
        for (String line : raw.split("\n")) {
            String[] p = line.split("\\|", -1);
            if (p.length >= 3 && !p[0].isEmpty()) out.add(new String[]{p[0], p[1], p[2]});
        }
        out.sort((a, b) -> Long.compare(parse(b[2]), parse(a[2])));
        return out;
    }

    private static long parse(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static void save(Context c, List<String[]> e) {
        StringBuilder b = new StringBuilder();
        for (String[] x : e) {
            if (b.length() > 0) b.append('\n');
            b.append(x[0]).append('|').append(x[1]).append('|').append(x[2]);
        }
        Prefs.set(c, KEY_LIST, b.toString());
    }

    private static String newId() {
        return "c" + Long.toString(System.currentTimeMillis(), 36);
    }
}
