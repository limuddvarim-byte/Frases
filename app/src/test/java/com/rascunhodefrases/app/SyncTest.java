package com.rascunhodefrases.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.core.app.ApplicationProvider;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Sincronização do celular com um servidor de mentira que segue as mesmas regras do Worker. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SyncTest {
    private Context ctx;

    /** Servidor em memória: guarda a versão mais nova de cada registro e numera as gravações (seq). */
    static final class FakeServer implements SyncClient.Transport {
        final Map<String, JSONObject> records = new LinkedHashMap<>();
        final List<JSONObject> calls = new ArrayList<>();
        long seq = 0;
        int page = 500;
        String lastUrl, lastAuth;

        @Override
        public SyncClient.Reply post(String url, String bearer, String body, int timeoutMs) {
            try {
                lastUrl = url;
                lastAuth = bearer;
                JSONObject b = new JSONObject(body);
                calls.add(b);
                JSONArray in = b.getJSONArray("changes");
                JSONArray stored = new JSONArray();
                List<String> rejected = new ArrayList<>();
                for (int i = 0; i < in.length(); i++) {
                    JSONObject c = in.getJSONObject(i);
                    JSONObject old = records.get(c.getString("id"));
                    if (old != null && old.getLong("modified") >= c.getLong("modified")) {
                        rejected.add(c.getString("id"));
                        continue;
                    }
                    JSONObject r = new JSONObject(c.toString()).put("seq", ++seq);
                    records.remove(c.getString("id"));
                    records.put(c.getString("id"), r);
                    stored.put(c.getString("id"));
                }
                long since = b.getLong("since");
                List<JSONObject> out = new ArrayList<>();
                for (JSONObject r : records.values()) if (r.getLong("seq") > since) out.add(r);
                out.sort((x, y) -> Long.compare(x.optLong("seq"), y.optLong("seq")));
                boolean more = out.size() > page;
                if (more) out = new ArrayList<>(out.subList(0, page));
                // Como o Worker: com mais páginas, o "seq" é o do último registro desta página
                long replySeq = more ? out.get(page - 1).getLong("seq") : seq;
                Set<String> sent = new HashSet<>();
                for (JSONObject r : out) sent.add(r.getString("id"));
                for (String id : rejected) if (!sent.contains(id)) out.add(records.get(id));
                JSONObject res = new JSONObject().put("seq", replySeq).put("more", more).put("stored", stored)
                        .put("changes", new JSONArray(out));
                return new SyncClient.Reply(200, res.toString());
            } catch (JSONException e) {
                throw new RuntimeException(e);
            }
        }

        void reset() {
            records.clear();
            seq = 0;
        }
    }

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
    }

    private static JSONObject phraseRecord(String id, long modified, String plain, int status, long statusAt) throws JSONException {
        return new JSONObject().put("id", id).put("kind", "phrase").put("modified", modified)
                .put("data", new JSONObject().put("content", "{\"t\":\"" + plain + "\",\"s\":[]}")
                        .put("plain", plain).put("created", modified).put("status", status).put("statusAt", statusAt));
    }

    @Test
    public void oldDatabaseGetsIdsAndKeepsEveryPhrase() {
        // Banco da versão anterior do app (sem sincronização)
        SQLiteDatabase old = SQLiteDatabase.openOrCreateDatabase(ctx.getDatabasePath("old.db"), null);
        old.execSQL("CREATE TABLE phrases (id INTEGER PRIMARY KEY AUTOINCREMENT, content TEXT NOT NULL, plain TEXT NOT NULL,"
                + " created_at INTEGER NOT NULL, status INTEGER NOT NULL DEFAULT 0, status_at INTEGER NOT NULL DEFAULT 0)");
        old.execSQL("INSERT INTO phrases (content, plain, created_at, status, status_at) VALUES ('{}', 'a', 1000, 0, 0)");
        old.execSQL("INSERT INTO phrases (content, plain, created_at, status, status_at) VALUES ('{}', 'b', 2000, 1, 5000)");
        old.setVersion(1);
        old.close();

        PhraseDb db = PhraseDb.forTest(ctx, "old.db");
        assertEquals(1, db.active().size());
        Phrase a = db.find(1), b = db.find(2);
        assertNotNull(a.uid);
        assertNotEquals(a.uid, b.uid);
        assertEquals(1000, a.modified);
        assertEquals(5000, b.modified);
        assertEquals("todas vão para o servidor na primeira vez", 2, db.dirtyRecords().size());
        db.close();
    }

    @Test
    public void phoneAndComputerEndUpEqual() throws Exception {
        FakeServer srv = new FakeServer();
        PhraseDb a = PhraseDb.forTest(ctx, "a.db"), b = PhraseDb.forTest(ctx, "b.db");
        Prefs pa = Prefs.forTest(ctx, "a"), pb = Prefs.forTest(ctx, "b");
        String code = SyncClient.newCode();
        pa.setSyncConfig("https://x.workers.dev", code);
        pb.setSyncConfig("https://x.workers.dev", code);

        long now = System.currentTimeMillis();
        long id1 = a.insert("{\"t\":\"one\",\"s\":[]}", "one", now);
        a.insert("{\"t\":\"two\",\"s\":[]}", "two", now + 1);
        pa.setDailyGoal(7);
        pa.resetCounters(false);
        SyncClient.Result r = SyncClient.syncOnce(a, pa, srv);
        assertEquals(4, r.sent);
        assertEquals(0, a.dirtyRecords().size());
        assertEquals(0, pa.dirtySettingRecords().size());
        assertEquals(code, srv.lastAuth);
        assertEquals("https://x.workers.dev/v1/sync", srv.lastUrl);

        r = SyncClient.syncOnce(b, pb, srv);
        assertEquals(2, r.phrases);
        assertEquals(2, r.settings);
        assertEquals(2, b.active().size());
        assertEquals("two", b.active().get(0).plain);
        assertEquals(7, pb.dailyGoal());
        assertEquals(pa.dayResetAt(), pb.dayResetAt());
        assertEquals("o que chegou não volta para o servidor", 0, b.dirtyRecords().size());

        // O outro aparelho marca como aprendida; este recebe
        String uid1 = a.find(id1).uid;
        b.setStatus(b.findByUid(uid1).id, Phrase.LEARNED, now + 100);
        SyncClient.syncOnce(b, pb, srv);
        r = SyncClient.syncOnce(a, pa, srv);
        assertEquals(1, r.phrases);
        assertEquals(Phrase.LEARNED, a.find(id1).status);
        assertEquals(1, a.active().size());

        // Rodada sem mudanças não manda nada
        int before = srv.calls.size();
        SyncClient.syncOnce(a, pa, srv);
        assertEquals(0, srv.calls.get(before).getJSONArray("changes").length());
        assertTrue(pa.syncLastAt() > 0);
        assertEquals("", pa.syncError());
    }

    @Test
    public void computerRecordFormatIsUnderstood() throws Exception {
        // O mesmo formato que o app de computador manda (ver desktop/main/store.js)
        FakeServer srv = new FakeServer();
        srv.records.put("d-1", phraseRecord("d-1", 3000, "from desktop", 0, 0).put("seq", ++srv.seq));
        srv.records.put("allReset", new JSONObject().put("id", "allReset").put("kind", "setting").put("modified", 4000)
                .put("data", new JSONObject().put("value", 3500)).put("seq", ++srv.seq));
        srv.records.put("future", new JSONObject().put("id", "future").put("kind", "something-new").put("modified", 1)
                .put("data", new JSONObject()).put("seq", ++srv.seq));
        PhraseDb db = PhraseDb.forTest(ctx, "c.db");
        Prefs p = Prefs.forTest(ctx, "c");
        p.setSyncConfig("https://x.workers.dev", SyncClient.newCode());
        SyncClient.syncOnce(db, p, srv);
        Phrase got = db.findByUid("d-1");
        assertEquals("from desktop", got.plain);
        assertEquals(3000, got.createdAt);
        assertEquals(3500, p.allResetAt());
        assertEquals(3, p.syncLastSeq());
    }

    @Test
    public void newerVersionWins() throws Exception {
        FakeServer srv = new FakeServer();
        PhraseDb db = PhraseDb.forTest(ctx, "d.db");
        Prefs p = Prefs.forTest(ctx, "d");
        p.setSyncConfig("https://x.workers.dev", SyncClient.newCode());
        long id = db.insert("{\"t\":\"x\",\"s\":[]}", "x", 5000);
        String uid = db.find(id).uid;
        // No servidor já tem uma versão mais nova (apagada no computador)
        srv.records.put(uid, phraseRecord(uid, 9999, "x", Phrase.DELETED, 9999).put("seq", ++srv.seq));
        SyncClient.syncOnce(db, p, srv);
        assertEquals(Phrase.DELETED, db.find(id).status);
        assertEquals(0, db.countDirty());
        // E uma versão mais velha vinda de fora não desfaz a daqui
        assertFalse(db.applyRemote(uid, 100, phraseRecord(uid, 100, "x", Phrase.ACTIVE, 0).getJSONObject("data")));
        assertEquals(Phrase.DELETED, db.find(id).status);
    }

    @Test
    public void emptyServerGetsEverythingAgainAndPagesAreFollowed() throws Exception {
        FakeServer srv = new FakeServer();
        srv.page = 2;
        PhraseDb db = PhraseDb.forTest(ctx, "e.db");
        Prefs p = Prefs.forTest(ctx, "e");
        p.setSyncConfig("https://x.workers.dev", SyncClient.newCode());
        for (int i = 0; i < 5; i++) db.insert("{}", "p" + i, 1000 + i);
        SyncClient.syncOnce(db, p, srv);
        assertEquals(5, srv.records.size());
        assertEquals(5, p.syncLastSeq());

        // Servidor apagado; outro aparelho começa a usar o servidor novo
        srv.reset();
        srv.post("u", "c", new JSONObject().put("since", 0).put("changes", new JSONArray()
                .put(phraseRecord("other", 1, "o", 0, 0))).toString(), 0);
        SyncClient.Result r = SyncClient.syncOnce(db, p, srv);
        assertEquals("as cinco daqui voltaram para o servidor", 6, srv.records.size());
        assertEquals(1, r.phrases);
        assertNotNull(db.findByUid("other"));
        assertEquals(6, p.syncLastSeq());
    }

    @Test
    public void errorsBecomeClearMessagesAndNothingIsLost() {
        PhraseDb db = PhraseDb.forTest(ctx, "f.db");
        Prefs p = Prefs.forTest(ctx, "f");
        p.setSyncConfig("https://x.workers.dev", SyncClient.newCode());
        db.insert("{}", "x", 1000);
        expectError(db, p, (u, c, body, t) -> new SyncClient.Reply(401, "no"), "recusou o código", true);
        expectError(db, p, (u, c, body, t) -> new SyncClient.Reply(404, ""), "Endereço do servidor errado", true);
        expectError(db, p, (u, c, body, t) -> new SyncClient.Reply(200, "<html>"), "não parece ser o servidor", true);
        expectError(db, p, (u, c, body, t) -> new SyncClient.Reply(503, ""), "erro 503", false);
        expectError(db, p, (u, c, body, t) -> {
            throw new IOException("offline");
        }, "Sem conexão", false);
        assertEquals("fica para a próxima", 1, db.countDirty());
        // Sem servidor configurado: não faz nada
        Prefs off = Prefs.forTest(ctx, "off");
        try {
            assertTrue(SyncClient.syncOnce(db, off, (u, c, body, t) -> {
                throw new AssertionError("não devia chamar o servidor");
            }).skipped);
        } catch (SyncClient.SyncException e) {
            fail(e.getMessage());
        }
    }

    private static void expectError(PhraseDb db, Prefs p, SyncClient.Transport t, String part, boolean auth) {
        try {
            SyncClient.syncOnce(db, p, t);
            fail("devia dar erro: " + part);
        } catch (SyncClient.SyncException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(part));
            assertEquals(auth, e.auth);
        }
    }

    @Test
    public void appServerIsTheDefaultAndCanBeChanged() {
        assertEquals("https://rascunho-sync.limuddvarim.workers.dev", SyncClient.DEFAULT_URL);
        Prefs p = Prefs.forTest(ctx, "default");
        assertEquals(SyncClient.DEFAULT_URL, p.syncUrl());
        assertFalse("desligada até ter um código", p.syncOn());
        p.setSyncConfig("", "AAAA-BBBB-CCCC-DDDD");
        assertEquals("vazio = padrão", SyncClient.DEFAULT_URL, p.syncUrl());
        assertTrue(p.syncOn());
        p.setSyncConfig("https://outro.workers.dev", "AAAA-BBBB-CCCC-DDDD");
        assertEquals("https://outro.workers.dev", p.syncUrl());
        // Desligar apaga só o código: o endereço escolhido continua
        p.setSyncConfig(p.syncUrl(), "");
        assertFalse(p.syncOn());
        assertEquals("https://outro.workers.dev", p.syncUrl());
        p.setSyncConfig(SyncClient.DEFAULT_URL, "");
        assertEquals(SyncClient.DEFAULT_URL, p.syncUrl());
    }

    @Test
    public void changingServerOrCodeSendsEverythingAgain() {
        Prefs p = Prefs.forTest(ctx, "g");
        assertTrue(p.setSyncConfig("https://x.workers.dev", "AAAA-BBBB-CCCC-DDDD"));
        p.setSyncLastSeq(42);
        assertFalse(p.setSyncConfig("https://x.workers.dev", "AAAA-BBBB-CCCC-DDDD"));
        assertEquals(42, p.syncLastSeq());
        assertTrue(p.setSyncConfig("https://x.workers.dev", "EEEE-BBBB-CCCC-DDDD"));
        assertEquals(0, p.syncLastSeq());
    }

    @Test
    public void resetCountersWithoutDeletingPhrases() {
        PhraseDb db = PhraseDb.forTest(ctx, "h.db");
        Prefs p = Prefs.forTest(ctx, "h");
        long[] d = PhraseDb.today();
        long old = d[0] - 3 * 86_400_000L;
        long a = db.insert("{}", "old", old);
        db.setStatus(a, Phrase.LEARNED, old + 10);
        long b = db.insert("{}", "today", d[0] + 1000);
        db.setStatus(b, Phrase.LEARNED, d[0] + 2000);
        assertEquals(2, db.countAllTotal(p.allResetAt()));
        assertEquals(2, db.countAllLearned(p.allResetAt()));
        assertEquals(d[0], p.todayFrom(d[0]));

        p.resetCounters(false);
        assertTrue(p.dayResetAt() > d[0]);
        long from = p.todayFrom(d[0]);
        assertEquals(0, db.countTotal(from, d[1]));
        assertEquals(0, db.countLearned(from, d[1]));
        assertEquals("todos os tempos não muda", 2, db.countAllTotal(p.allResetAt()));

        p.resetCounters(true);
        assertEquals(0, db.countAllTotal(p.allResetAt()));
        assertEquals(0, db.countAllLearned(p.allResetAt()));
        assertNotNull("nenhuma frase apagada", db.find(a));
        assertNotNull(db.find(b));
        assertEquals(Phrase.LEARNED, db.find(b).status);
        assertEquals(2, p.dirtySettingRecords().size());
        // Zerar duas vezes seguidas: a hora sempre cresce (o outro aparelho recebe a mais nova)
        long first = p.allResetAt();
        p.resetCounters(true);
        assertTrue(p.allResetAt() > first);
    }

    @Test
    public void codeAndAddressHelpers() {
        String c = SyncClient.newCode();
        assertTrue(c, c.matches("^[A-HJ-NP-Z2-9]{4}(-[A-HJ-NP-Z2-9]{4}){4}$"));
        assertEquals("ABCD-EFGH-JKMN-PQRS", SyncClient.formatCode("abcd efgh-jkmn pqrs"));
        assertFalse(SyncClient.codeOk("abcd"));
        assertTrue(SyncClient.codeOk(c));
        assertEquals("https://rascunho-sync.eu.workers.dev", SyncClient.normalizeUrl("rascunho-sync.eu.workers.dev/"));
        assertEquals("https://x.workers.dev", SyncClient.normalizeUrl("  HTTPS://X.workers.dev/v1/sync "));
        assertEquals("http://localhost:8787", SyncClient.normalizeUrl("http://localhost:8787"));
        assertEquals("", SyncClient.normalizeUrl(""));
    }
}
