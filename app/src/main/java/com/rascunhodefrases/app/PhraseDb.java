package com.rascunhodefrases.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.UUID;

/**
 * Banco de dados local das frases. Fica no celular e é mantido nas atualizações do app.
 * Cada frase tem um "uid" (o mesmo em todos os aparelhos) e uma marca "dirty" enquanto a mudança
 * ainda não foi para o servidor de sincronização.
 */
public final class PhraseDb extends SQLiteOpenHelper {
    private static PhraseDb instance;

    public static synchronized PhraseDb get(Context c) {
        if (instance == null) instance = new PhraseDb(c.getApplicationContext());
        return instance;
    }

    /** Para os testes: um banco separado, sem mexer no do app. */
    static PhraseDb forTest(Context c, String name) {
        return new PhraseDb(c.getApplicationContext(), name);
    }

    private PhraseDb(Context c) {
        this(c, "frases.db");
    }

    private PhraseDb(Context c, String name) {
        super(c, name, null, 4);
    }

    private static final String COLS = "id, content, plain, created_at, status, status_at, uid, modified, tr, mn, nt";

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE phrases ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "content TEXT NOT NULL,"
                + "plain TEXT NOT NULL,"
                + "created_at INTEGER NOT NULL,"
                + "status INTEGER NOT NULL DEFAULT 0,"
                + "status_at INTEGER NOT NULL DEFAULT 0,"
                + "uid TEXT,"
                + "modified INTEGER NOT NULL DEFAULT 0,"
                + "dirty INTEGER NOT NULL DEFAULT 1,"
                + "tr TEXT,"
                + "mn TEXT,"
                + "nt TEXT)");
        db.execSQL("CREATE INDEX idx_phrases_status ON phrases(status)");
        db.execSQL("CREATE INDEX idx_phrases_created ON phrases(created_at)");
        db.execSQL("CREATE UNIQUE INDEX idx_phrases_uid ON phrases(uid)");
        db.execSQL("CREATE INDEX idx_phrases_dirty ON phrases(dirty)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            // Versão 2 (sincronização): cada frase ganha um id que vale em todos os aparelhos.
            // Nenhuma frase é apagada; todas ficam marcadas para ir ao servidor na primeira vez.
            db.execSQL("ALTER TABLE phrases ADD COLUMN uid TEXT");
            db.execSQL("ALTER TABLE phrases ADD COLUMN modified INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE phrases ADD COLUMN dirty INTEGER NOT NULL DEFAULT 1");
            try (Cursor c = db.rawQuery("SELECT id, created_at, status_at FROM phrases", null)) {
                while (c.moveToNext()) {
                    ContentValues v = new ContentValues();
                    v.put("uid", UUID.randomUUID().toString());
                    v.put("modified", Math.max(1, Math.max(c.getLong(1), c.getLong(2))));
                    db.update("phrases", v, "id = ?", new String[]{String.valueOf(c.getLong(0))});
                }
            }
            db.execSQL("CREATE UNIQUE INDEX idx_phrases_uid ON phrases(uid)");
            db.execSQL("CREATE INDEX idx_phrases_dirty ON phrases(dirty)");
        }
        if (oldVersion < 3) {
            // Versão 3 (ChatGPT): tradução de cada parte e meaning, em JSON
            db.execSQL("ALTER TABLE phrases ADD COLUMN tr TEXT");
            db.execSQL("ALTER TABLE phrases ADD COLUMN mn TEXT");
        }
        if (oldVersion < 4) {
            // Versão 4 (Identificador de expressões): explicações das expressões, em JSON
            db.execSQL("ALTER TABLE phrases ADD COLUMN nt TEXT");
        }
    }

    public long insert(String content, String plain, long now) {
        ContentValues v = new ContentValues();
        v.put("content", content);
        v.put("plain", plain);
        v.put("created_at", now);
        v.put("status", Phrase.ACTIVE);
        v.put("status_at", 0);
        v.put("uid", UUID.randomUUID().toString());
        v.put("modified", now);
        v.put("dirty", 1);
        return getWritableDatabase().insert("phrases", null, v);
    }

    public List<Phrase> active() {
        List<Phrase> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + COLS + " FROM phrases WHERE status = 0 ORDER BY created_at DESC, id DESC",
                null)) {
            while (c.moveToNext()) out.add(read(c));
        }
        return out;
    }

    public Phrase find(long id) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + COLS + " FROM phrases WHERE id = ?",
                new String[]{String.valueOf(id)})) {
            return c.moveToNext() ? read(c) : null;
        }
    }

    public Phrase findByUid(String uid) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + COLS + " FROM phrases WHERE uid = ?", new String[]{uid})) {
            return c.moveToNext() ? read(c) : null;
        }
    }

    private static Phrase read(Cursor c) {
        Phrase p = new Phrase();
        p.id = c.getLong(0);
        p.content = c.getString(1);
        p.plain = c.getString(2);
        p.createdAt = c.getLong(3);
        p.status = c.getInt(4);
        p.statusAt = c.getLong(5);
        p.uid = c.getString(6);
        p.modified = c.getLong(7);
        p.tr = c.isNull(8) ? null : c.getString(8);
        p.mn = c.isNull(9) ? null : c.getString(9);
        p.nt = c.isNull(10) ? null : c.getString(10);
        return p;
    }

    public void setStatus(long id, int status, long now) {
        // "modified" sempre cresce, mesmo se o relógio do celular voltar: assim a mudança vence no servidor
        getWritableDatabase().execSQL(
                "UPDATE phrases SET status = ?, status_at = ?, modified = MAX(?, modified + 1), dirty = 1 WHERE id = ?",
                new Object[]{status, now, now, id});
    }

    /**
     * Apaga de uma vez as frases da lista com esses ids (as aprendidas ou já apagadas ficam como estão).
     * Vai para o computador pela sincronização. Devolve quantas foram apagadas.
     */
    public int deleteMany(List<Long> ids, long now) {
        SQLiteDatabase w = getWritableDatabase();
        int n = 0;
        w.beginTransaction();
        try {
            android.database.sqlite.SQLiteStatement st = w.compileStatement(
                    "UPDATE phrases SET status = 2, status_at = ?, modified = MAX(?, modified + 1), dirty = 1 WHERE id = ? AND status = 0");
            for (Long id : ids) {
                st.clearBindings();
                st.bindLong(1, now);
                st.bindLong(2, now);
                st.bindLong(3, id);
                n += st.executeUpdateDelete();
            }
            w.setTransactionSuccessful();
        } finally {
            w.endTransaction();
        }
        return n;
    }

    /**
     * Guarda a tradução ("tr"), o meaning ("mn") ou as explicações do Identificador de expressões
     * ("nt") de uma frase (JSON; null apaga). Vai para o computador pela sincronização.
     */
    public void setExtra(long id, String which, String json, long now) {
        if (!"tr".equals(which) && !"mn".equals(which) && !"nt".equals(which)) return;
        getWritableDatabase().execSQL(
                "UPDATE phrases SET " + which + " = ?, modified = MAX(?, modified + 1), dirty = 1 WHERE id = ?",
                new Object[]{json, now, id});
    }

    // ---------- Sincronização ----------

    /** Frases que mudaram aqui e ainda não foram para o servidor, no formato do servidor. */
    public List<JSONObject> dirtyRecords() {
        List<JSONObject> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + COLS + " FROM phrases WHERE dirty = 1 ORDER BY modified, id", null)) {
            while (c.moveToNext()) {
                Phrase p = read(c);
                try {
                    JSONObject data = new JSONObject()
                            .put("content", p.content)
                            .put("plain", p.plain)
                            .put("created", p.createdAt)
                            .put("status", p.status)
                            .put("statusAt", p.statusAt)
                            // Vão sempre (null = sem): assim tirar a tradução também chega no computador
                            .put("tr", jsonOrNull(p.tr))
                            .put("mn", jsonOrNull(p.mn))
                            .put("nt", jsonOrNull(p.nt));
                    out.add(new JSONObject()
                            .put("id", p.uid)
                            .put("kind", "phrase")
                            .put("modified", p.modified)
                            .put("data", data));
                } catch (JSONException ignored) {
                    // Não acontece: só números e textos
                }
            }
        }
        return out;
    }

    private static Object jsonOrNull(String json) {
        if (json == null || json.isEmpty()) return JSONObject.NULL;
        try {
            return new JSONArray(json);
        } catch (JSONException e) {
            return JSONObject.NULL;
        }
    }

    private static String cleanTr(Object v) {
        java.util.List<Gpt.Chunk> c = v instanceof JSONArray ? Gpt.cleanChunks((JSONArray) v) : null;
        return c == null ? null : Gpt.chunksJson(c).toString();
    }

    private static String cleanNt(Object v) {
        java.util.List<Gpt.Note> n = v instanceof JSONArray ? Gpt.cleanNotes((JSONArray) v) : null;
        return n == null ? null : Gpt.notesJson(n).toString();
    }

    private static String cleanMn(Object v) {
        java.util.List<Gpt.Meaning> m = v instanceof JSONArray ? Gpt.cleanMeaning((JSONArray) v) : null;
        return m == null ? null : Gpt.meaningJson(m).toString();
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    /** Depois de enviar: limpa a marca, se a frase não mudou de novo enquanto enviava. */
    public void markClean(String uid, long modified) {
        getWritableDatabase().execSQL("UPDATE phrases SET dirty = 0 WHERE uid = ? AND modified = ?",
                new Object[]{uid, modified});
    }

    /** Servidor novo ou apagado: tudo volta a ser enviado. */
    public void markAllDirty() {
        getWritableDatabase().execSQL("UPDATE phrases SET dirty = 1");
    }

    public int countDirty() {
        return (int) DatabaseUtils.longForQuery(getReadableDatabase(),
                "SELECT COUNT(*) FROM phrases WHERE dirty = 1", null);
    }

    /**
     * Aplica uma frase vinda de outro aparelho. A versão mais nova vence.
     * @return true se algo mudou aqui (para atualizar a tela)
     */
    public boolean applyRemote(String uid, long modified, JSONObject d) {
        if (uid == null || uid.isEmpty() || d == null) return false;
        int status = d.optInt("status", Phrase.ACTIVE);
        if (status != Phrase.ACTIVE && status != Phrase.LEARNED && status != Phrase.DELETED) status = Phrase.ACTIVE;
        ContentValues v = new ContentValues();
        v.put("content", d.optString("content", ""));
        v.put("plain", d.optString("plain", ""));
        long created = d.optLong("created", 0);
        v.put("created_at", created > 0 ? created : modified);
        v.put("status", status);
        v.put("status_at", d.optLong("statusAt", 0));
        v.put("modified", modified);
        v.put("dirty", 0);
        String tr = cleanTr(d.opt("tr")), mn = cleanMn(d.opt("mn")), nt = cleanNt(d.opt("nt"));
        SQLiteDatabase db = getWritableDatabase();
        Phrase old = findByUid(uid);
        if (old == null) {
            v.put("uid", uid);
            v.put("tr", tr);
            v.put("mn", mn);
            v.put("nt", nt);
            return db.insert("phrases", null, v) != -1;
        }
        if (old.modified > modified) return false;
        // Veio de um aparelho com o app antigo (sem tradução nem meaning): fica o que já estava aqui
        if (old.content.equals(v.getAsString("content"))) {
            if (tr == null && !d.has("tr")) tr = old.tr;
            if (mn == null && !d.has("mn")) mn = old.mn;
            if (nt == null && !d.has("nt")) nt = old.nt;
        }
        v.put("tr", tr);
        v.put("mn", mn);
        v.put("nt", nt);
        db.update("phrases", v, "id = ?", new String[]{String.valueOf(old.id)});
        return !(old.content.equals(v.getAsString("content")) && old.status == status
                && old.statusAt == v.getAsLong("status_at") && old.createdAt == v.getAsLong("created_at")
                && same(old.tr, tr) && same(old.mn, mn) && same(old.nt, nt));
    }

    /** Frases adicionadas no período, menos as apagadas por erro de digitação. */
    public int countTotal(long from, long to) {
        return (int) DatabaseUtils.longForQuery(getReadableDatabase(),
                "SELECT COUNT(*) FROM phrases WHERE created_at >= ? AND created_at < ? AND status != 2",
                new String[]{String.valueOf(from), String.valueOf(to)});
    }

    /** Frases marcadas como aprendidas no período. */
    public int countLearned(long from, long to) {
        return (int) DatabaseUtils.longForQuery(getReadableDatabase(),
                "SELECT COUNT(*) FROM phrases WHERE status = 1 AND status_at >= ? AND status_at < ?",
                new String[]{String.valueOf(from), String.valueOf(to)});
    }

    /** Desde o último "zerar todos os tempos" (0 = desde sempre). */
    public int countAllTotal(long from) {
        return (int) DatabaseUtils.longForQuery(getReadableDatabase(),
                "SELECT COUNT(*) FROM phrases WHERE created_at >= ? AND status != 2",
                new String[]{String.valueOf(from)});
    }

    public int countAllLearned(long from) {
        return (int) DatabaseUtils.longForQuery(getReadableDatabase(),
                "SELECT COUNT(*) FROM phrases WHERE status = 1 AND status_at >= ?",
                new String[]{String.valueOf(from)});
    }

    public int countActive() {
        return (int) DatabaseUtils.longForQuery(getReadableDatabase(),
                "SELECT COUNT(*) FROM phrases WHERE status = 0", null);
    }

    /** Início e fim (exclusivo) do dia de hoje, no horário do celular. */
    public static long[] today() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        long start = c.getTimeInMillis();
        c.add(Calendar.DAY_OF_MONTH, 1);
        return new long[]{start, c.getTimeInMillis()};
    }

    public static boolean isToday(long time) {
        long[] d = today();
        return time >= d[0] && time < d[1];
    }
}
