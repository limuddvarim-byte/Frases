package com.rascunhodefrases.app;

import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Envio das frases ao Anki: um pacote .apkg com um card por frase (Front = a frase com a formatação e o áudio
 * do ElevenLabs no fim; Back = a tradução), que o AnkiDroid importa. O formato é o do Anki antigo (um banco
 * SQLite dentro de um zip), que todas as versões abrem. O computador faz igual (desktop/main/anki.js).
 */
final class AnkiPackage {
    // Sempre os mesmos (e iguais aos do computador): enviar de novo atualiza os cards em vez de duplicar
    static final String DECK = "Rascunho de Frases";
    static final long DECK_ID = 1735700400001L, MODEL_ID = 1735700400002L;
    /** O texto da frase em cima de um marca-texto (as cores são claras, também no modo noturno do Anki). */
    private static final String INK = "rgb(22, 24, 29)";
    private static final String CARD_CSS = ".card {\n  font-family: arial;\n  font-size: 20px;\n  text-align: center;\n  color: black;\n  background-color: white;\n}\n";

    private AnkiPackage() {
    }

    /** Um card: guid é o uid da frase (o mesmo no celular e no computador); mod, quando ele mudou, em segundos. */
    static final class Card {
        final String guid, front, back;
        long mod;

        Card(String guid, String front, String back) {
            this.guid = guid;
            this.front = front;
            this.back = back;
        }
    }

    interface Bytes {
        byte[] read() throws IOException;
    }

    /** Um áudio do pacote; os bytes só são lidos na hora de gravar. */
    static final class Media {
        final String name;
        final Bytes bytes;

        Media(String name, Bytes bytes) {
            this.name = name;
            this.bytes = bytes;
        }
    }

    // ---------- O card de uma frase ----------

    /** O estilo de uma letra da frase. */
    private static final class Style {
        boolean b, i, u, x;
        int fg, bg;
        double sz = 1;

        boolean same(Style o) {
            return b == o.b && i == o.i && u == o.u && x == o.x && fg == o.fg && bg == o.bg && sz == o.sz;
        }
    }

    static String escape(String t) {
        return t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String css(int argb) {
        int a = argb >>> 24;
        String rgb = ((argb >> 16) & 255) + ", " + ((argb >> 8) & 255) + ", " + (argb & 255);
        return a == 255 ? "rgb(" + rgb + ")" : "rgba(" + rgb + ", " + Math.round(a / 255.0 * 1000) / 1000.0 + ")";
    }

    /** A frase em HTML, com a formatação do app (negrito, itálico, sublinhado, riscado, cores e tamanho). */
    static String frontHtml(String content) {
        return frontHtml(content, new ArrayList<>());
    }

    /** marks = {a, b}: o que também vai em negrito e sublinhado. */
    private static String frontHtml(String content, List<int[]> marks) {
        String text = SpanCodec.plain(content);
        int n = text.length();
        Style[] st = new Style[n];
        for (int k = 0; k < n; k++) st[k] = new Style();
        JSONArray spans = null;
        try {
            spans = new JSONObject(content).optJSONArray("s");
        } catch (JSONException e) {
            // só o texto
        }
        for (int q = 0; spans != null && q < spans.length(); q++) {
            JSONArray e = spans.optJSONArray(q);
            if (e == null || e.length() < 3) continue;
            int a = Math.max(0, Math.min(n, e.optInt(1))), b = Math.max(0, Math.min(n, e.optInt(2)));
            String kind = e.optString(0);
            for (int k = a; k < b; k++) {
                switch (kind) {
                    case "b": st[k].b = true; break;
                    case "i": st[k].i = true; break;
                    case "bi": st[k].b = st[k].i = true; break;
                    case "u": st[k].u = true; break;
                    case "x": st[k].x = true; break;
                    case "fg": st[k].fg = e.optInt(3); break;
                    case "bg": st[k].bg = e.optInt(3); break;
                    case "sz": st[k].sz = e.optDouble(3, 1); break;
                    default: break;
                }
            }
        }
        for (int[] m : marks) for (int k = Math.max(0, m[0]); k < Math.min(n, m[1]); k++) st[k].b = st[k].u = true;
        StringBuilder html = new StringBuilder();
        for (int a = 0; a < n; ) {
            int b = a + 1;
            while (b < n && st[b].same(st[a])) b++;
            Style s = st[a];
            String t = escape(text.substring(a, b)).replace("\n", "<br>");
            if (s.x) t = "<s>" + t + "</s>";
            if (s.u) t = "<u>" + t + "</u>";
            if (s.i) t = "<i>" + t + "</i>";
            if (s.b) t = "<b>" + t + "</b>";
            List<String> css = new ArrayList<>();
            if (s.fg != 0 || s.bg != 0) css.add("color: " + (s.fg != 0 ? css(s.fg) : INK));
            if (s.bg != 0) css.add("background-color: " + css(s.bg));
            if (Math.abs(s.sz - 1) > 0.001) css.add("font-size: " + Math.round(s.sz * 100) + "%");
            html.append(css.isEmpty() ? t : "<span style=\"" + String.join("; ", css) + "\">" + t + "</span>");
            a = b;
        }
        return html.toString().trim();
    }

    /** A tradução da frase, sem nada mais ("" quando ela não tem tradução). */
    static String translation(Phrase p) {
        return p.tr == null ? "" : Gloss.fullTranslation(Gpt.chunksFrom(p.tr));
    }

    /** Onde ficam as expressões na frase em inglês: {a, b}, sem a pontuação das pontas. */
    private static List<int[]> expressionMarks(String content, List<Gpt.Chunk> chunks) {
        String text = SpanCodec.plain(content);
        List<int[]> out = new ArrayList<>();
        List<Gloss.Part> parts = Gloss.align(text, chunks);
        if (parts == null) return out;
        for (Gloss.Part s : parts) {
            if (!s.x) continue;
            int a = s.start, b = s.end;
            while (a < b && !Character.isLetterOrDigit(text.charAt(a))) a++;
            while (b > a && !Character.isLetterOrDigit(text.charAt(b - 1))) b--;
            if (a < b) out.add(new int[]{a, b});
        }
        return out;
    }

    private static String strong(String t) {
        return "<b><u>" + escape(t) + "</u></b>";
    }

    /** A tradução em HTML, com o português de cada expressão também em negrito e sublinhado. */
    static String backHtml(List<Gpt.Chunk> chunks) {
        if (chunks == null) return "";
        List<Gpt.Chunk> blocks = new ArrayList<>();
        for (Gpt.Chunk c : chunks) if (!c.whole) blocks.add(c);
        String t = Gloss.wholeTranslation(chunks);
        if (t.isEmpty()) {
            // Traduções antigas, sem a frase natural: o português de cada bloco
            List<String> ps = new ArrayList<>();
            for (Gpt.Chunk c : blocks) {
                String p = c.p.trim();
                if (!p.isEmpty()) ps.add(c.x && !Gloss.isDash(p) ? strong(p) : escape(p));
            }
            return String.join(" ", ps);
        }
        List<int[]> spans = new ArrayList<>();
        Gloss.Placed placed = Gloss.placePieces(chunks);
        for (int i = 0; placed != null && i < placed.blocks.size(); i++) if (blocks.get(i).x) spans.addAll(placed.blocks.get(i).spans);
        spans.sort((x, y) -> x[0] - y[0]);
        StringBuilder html = new StringBuilder();
        int cur = 0;
        for (int[] s : spans) {
            html.append(escape(t.substring(cur, s[0]))).append(strong(t.substring(s[0], s[1])));
            cur = s[1];
        }
        return html.append(escape(t.substring(cur))).toString();
    }

    /** O card de uma frase traduzida. audio = o nome do mp3 no Anki ("" = sem áudio). */
    static Card cardOf(Phrase p, String audio) {
        List<Gpt.Chunk> tr = p.tr == null ? null : Gpt.chunksFrom(p.tr);
        return new Card(p.uid, frontHtml(p.content, expressionMarks(p.content, tr)) + (audio.isEmpty() ? "" : " [sound:" + audio + "]"), backHtml(tr));
    }

    /**
     * O card de um exemplo de uso: na frente, o exemplo com a expressão em negrito ou sublinhada e o áudio; atrás,
     * a expressão com a transcrição fonética e a classe ("adjective") e, embaixo, a definição em inglês.
     */
    static Card exampleCard(String term, String ex, Examples.Sense s, String mark, String audio) {
        String tag = "b".equals(mark) ? "b" : "u";
        StringBuilder front = new StringBuilder();
        for (Examples.Seg g : Examples.segments(ex, term)) {
            front.append(g.m ? "<" + tag + ">" + escape(g.t) + "</" + tag + ">" : escape(g.t));
        }
        String back = "<div><b>" + escape(term) + "</b>" + (s.p.isEmpty() ? "" : " <span style=\"color: rgb(120, 126, 138)\">" + escape(s.p) + "</span>")
                + (s.c.isEmpty() ? "" : " <i style=\"color: rgb(120, 126, 138)\">" + escape(s.c) + "</i>") + "</div>"
                + "<div style=\"margin-top: 10px\">" + escape(s.d) + "</div>";
        // O mesmo exemplo é sempre o mesmo card, nos dois apps
        String guid = "ex-" + sha1(term.toLowerCase(Locale.ROOT) + "\u001f" + Examples.plain(ex)).substring(0, 20);
        return new Card(guid, front + " [sound:" + audio + "]", back);
    }

    /** O nome do baralho como o Anki aceita ("" ou inválido = o do app). "Inglês::Frases" é um sub-baralho. */
    static String cleanDeck(String name) {
        List<String> parts = new ArrayList<>();
        for (String p : (name == null ? "" : name).replaceAll("[\\s\"\\x00-\\x1f]+", " ").split("::")) if (!p.trim().isEmpty()) parts.add(p.trim());
        String d = String.join("::", parts);
        if (d.length() > 100) d = d.substring(0, 100).trim();
        return d.isEmpty() ? DECK : d;
    }

    /** O número do baralho: o Anki junta pelo nome, mas cada nome precisa do seu. */
    static long deckId(String name) {
        return name.equals(DECK) ? DECK_ID : name.equals("Default") ? 1 : 1600000000000L + Long.parseLong(sha1(name.toLowerCase(Locale.ROOT)).substring(0, 9), 16);
    }

    private static String sha1(String s) {
        try {
            StringBuilder sb = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8))) sb.append(String.format(Locale.ROOT, "%02x", b));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Quando cada card mudou: o Anki só troca o card que já tem por um mais novo. Um card igual ao do último
     * envio fica com a mesma hora, e o que a pessoa mudou nele dentro do Anki continua. sent = {guid: [resumo, hora]},
     * atualizado aqui.
     */
    static void stamp(List<Card> cards, JSONObject sent, long nowSec) {
        for (Card c : cards) {
            String sig = sha1(c.front + "\u001f" + c.back).substring(0, 16);
            JSONArray old = sent.optJSONArray(c.guid);
            long before = old == null ? 0 : old.optLong(1, 0);
            c.mod = old != null && sig.equals(old.optString(0)) ? before : Math.max(nowSec, before + 1);
            try {
                sent.put(c.guid, new JSONArray().put(sig).put(c.mod));
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    // ---------- O pacote ----------

    private static final String[] SCHEMA = {
            "CREATE TABLE col (id integer primary key, crt integer not null, mod integer not null, scm integer not null, ver integer not null, dty integer not null, usn integer not null, ls integer not null, conf text not null, models text not null, decks text not null, dconf text not null, tags text not null)",
            "CREATE TABLE notes (id integer primary key, guid text not null, mid integer not null, mod integer not null, usn integer not null, tags text not null, flds text not null, sfld integer not null, csum integer not null, flags integer not null, data text not null)",
            "CREATE TABLE cards (id integer primary key, nid integer not null, did integer not null, ord integer not null, mod integer not null, usn integer not null, type integer not null, queue integer not null, due integer not null, ivl integer not null, factor integer not null, reps integer not null, lapses integer not null, left integer not null, odue integer not null, odid integer not null, flags integer not null, data text not null)",
            "CREATE TABLE revlog (id integer primary key, cid integer not null, usn integer not null, ease integer not null, ivl integer not null, lastIvl integer not null, factor integer not null, time integer not null, type integer not null)",
            "CREATE TABLE graves (usn integer not null, oid integer not null, type integer not null)",
            "CREATE INDEX ix_notes_usn ON notes (usn)",
            "CREATE INDEX ix_cards_usn ON cards (usn)",
            "CREATE INDEX ix_revlog_usn ON revlog (usn)",
            "CREATE INDEX ix_cards_nid ON cards (nid)",
            "CREATE INDEX ix_cards_sched ON cards (did, queue, due)",
            "CREATE INDEX ix_revlog_cid ON revlog (cid)",
            "CREATE INDEX ix_notes_csum ON notes (csum)"
    };

    private static JSONObject field(String name, int ord) throws JSONException {
        return new JSONObject().put("name", name).put("ord", ord).put("sticky", false).put("rtl", false).put("font", "Arial").put("size", 20).put("media", new JSONArray());
    }

    private static JSONArray list(Object... v) {
        JSONArray a = new JSONArray();
        for (Object o : v) a.put(o);
        return a;
    }

    private static JSONObject deck(long id, String name) throws JSONException {
        JSONObject d = new JSONObject().put("id", id).put("name", name).put("mod", 0).put("usn", 0).put("desc", "").put("dyn", 0)
                .put("collapsed", false).put("browserCollapsed", false).put("conf", 1).put("extendNew", 10).put("extendRev", 50);
        for (String k : new String[]{"newToday", "revToday", "lrnToday", "timeToday"}) d.put(k, list(0, 0));
        return d;
    }

    static JSONObject models() throws JSONException {
        JSONObject tmpl = new JSONObject().put("name", "Card 1").put("ord", 0)
                // Só a frase na frente e só a tradução atrás, sem nenhuma linha a mais
                .put("qfmt", "{{Front}}").put("afmt", "{{Back}}").put("bqfmt", "").put("bafmt", "").put("did", JSONObject.NULL);
        return new JSONObject().put(String.valueOf(MODEL_ID), new JSONObject()
                .put("id", MODEL_ID).put("name", DECK).put("type", 0).put("mod", 1735700400).put("usn", -1).put("sortf", 0).put("did", DECK_ID)
                .put("tags", new JSONArray()).put("vers", new JSONArray()).put("css", CARD_CSS)
                .put("flds", list(field("Front", 0), field("Back", 1)))
                .put("tmpls", list(tmpl))
                .put("req", list(list(0, "any", list(0))))
                .put("latexPre", "\\documentclass[12pt]{article}\n\\special{papersize=3in,5in}\n\\usepackage{amssymb,amsmath}\n\\pagestyle{empty}\n\\setlength{\\parindent}{0in}\n\\begin{document}\n")
                .put("latexPost", "\\end{document}"));
    }

    private static JSONObject conf() throws JSONException {
        return new JSONObject().put("activeDecks", list(1)).put("curDeck", 1).put("newSpread", 0).put("collapseTime", 1200).put("timeLim", 0)
                .put("estTimes", true).put("dueCounts", true).put("curModel", String.valueOf(MODEL_ID)).put("nextPos", 1)
                .put("sortType", "noteFld").put("sortBackwards", false).put("addToCur", true);
    }

    private static JSONObject deckConf() throws JSONException {
        return new JSONObject().put("1", new JSONObject().put("id", 1).put("name", "Default").put("mod", 0).put("usn", 0)
                .put("maxTaken", 60).put("autoplay", true).put("timer", 0).put("replayq", true)
                .put("new", new JSONObject().put("bury", true).put("delays", list(1, 10)).put("initialFactor", 2500).put("ints", list(1, 4, 7)).put("order", 1).put("perDay", 20).put("separate", true))
                .put("rev", new JSONObject().put("bury", true).put("ease4", 1.3).put("fuzz", 0.05).put("ivlFct", 1).put("maxIvl", 36500).put("minSpace", 1).put("perDay", 200))
                .put("lapse", new JSONObject().put("delays", list(10)).put("leechAction", 0).put("leechFails", 8).put("minInt", 1).put("mult", 0)));
    }

    /** O primeiro campo sem HTML (é por ele que o Anki ordena e acha repetidos). */
    private static String sortField(String html) {
        return html.replace("<br>", " ").replaceAll("<[^>]*>", "").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&");
    }

    private static void writeCollection(File file, List<Card> cards, long now, String deckName) throws JSONException {
        SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(), null,
                SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.CREATE_IF_NECESSARY | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
        try {
            db.beginTransaction();
            try {
                for (String q : SCHEMA) db.execSQL(q);
                long did = deckId(deckName);
                JSONObject decks = new JSONObject().put("1", deck(1, "Default")).put(String.valueOf(did), deck(did, deckName));
                db.execSQL("INSERT INTO col VALUES (1, ?, ?, ?, 11, 0, 0, 0, ?, ?, ?, ?, '{}')",
                        new Object[]{now / 1000, now, now, conf().toString(), models().toString(), decks.toString(), deckConf().toString()});
                for (int i = 0; i < cards.size(); i++) {
                    Card c = cards.get(i);
                    long id = now + i;
                    String sf = sortField(c.front);
                    db.execSQL("INSERT INTO notes VALUES (?, ?, ?, ?, -1, '', ?, ?, ?, 0, '')",
                            new Object[]{id, c.guid, MODEL_ID, c.mod, c.front + "\u001f" + c.back, sf, Long.parseLong(sha1(sf).substring(0, 8), 16)});
                    db.execSQL("INSERT INTO cards VALUES (?, ?, ?, 0, ?, -1, 0, 0, ?, 0, 0, 0, 0, 0, 0, 0, 0, '')",
                            new Object[]{id, id, did, c.mod, i + 1});
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } finally {
            db.close();
        }
    }

    private static void entry(ZipOutputStream z, String name, byte[] data) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(data);
        z.closeEntry();
    }

    /** Grava o pacote em out (o banco temporário fica ao lado dele e sai no fim). */
    static void write(File out, List<Card> cards, List<Media> media, long now, String deckName) throws IOException {
        File col = new File(out.getPath() + ".anki2");
        try {
            writeCollection(col, cards, now, deckName);
            try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(out))) {
                try (InputStream in = new FileInputStream(col)) {
                    entry(z, "collection.anki2", AudioStore.readAll(in));
                }
                JSONObject names = new JSONObject();
                for (int i = 0; i < media.size(); i++) {
                    names.put(String.valueOf(i), media.get(i).name);
                    entry(z, String.valueOf(i), media.get(i).bytes.read());
                }
                entry(z, "media", names.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (JSONException | RuntimeException e) {
            throw new IOException(e);
        } finally {
            SQLiteDatabase.deleteDatabase(col);
        }
    }
}
