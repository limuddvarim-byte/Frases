package com.rascunhodefrases.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** Banco de dados local das frases. Fica no celular e é mantido nas atualizações do app. */
public final class PhraseDb extends SQLiteOpenHelper {
    private static PhraseDb instance;

    public static synchronized PhraseDb get(Context c) {
        if (instance == null) instance = new PhraseDb(c.getApplicationContext());
        return instance;
    }

    private PhraseDb(Context c) {
        super(c, "frases.db", null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE phrases ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "content TEXT NOT NULL,"
                + "plain TEXT NOT NULL,"
                + "created_at INTEGER NOT NULL,"
                + "status INTEGER NOT NULL DEFAULT 0,"
                + "status_at INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE INDEX idx_phrases_status ON phrases(status)");
        db.execSQL("CREATE INDEX idx_phrases_created ON phrases(created_at)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Versão 1: nada para migrar ainda. Novas versões do banco devem migrar aqui sem apagar dados.
    }

    public long insert(String content, String plain, long now) {
        ContentValues v = new ContentValues();
        v.put("content", content);
        v.put("plain", plain);
        v.put("created_at", now);
        v.put("status", Phrase.ACTIVE);
        v.put("status_at", 0);
        return getWritableDatabase().insert("phrases", null, v);
    }

    public List<Phrase> active() {
        List<Phrase> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, content, plain, created_at, status, status_at FROM phrases WHERE status = 0 ORDER BY created_at DESC, id DESC",
                null)) {
            while (c.moveToNext()) out.add(read(c));
        }
        return out;
    }

    public Phrase find(long id) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, content, plain, created_at, status, status_at FROM phrases WHERE id = ?",
                new String[]{String.valueOf(id)})) {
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
        return p;
    }

    public void setStatus(long id, int status, long now) {
        ContentValues v = new ContentValues();
        v.put("status", status);
        v.put("status_at", now);
        getWritableDatabase().update("phrases", v, "id = ?", new String[]{String.valueOf(id)});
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
