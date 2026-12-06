package com.rascunhodefrases.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Sincroniza de verdade, por HTTP, com um servidor rodando (por exemplo o da pasta cloudflare/ com
 * Miniflare) onde o app de computador já mandou uma frase. Só roda com RF_SYNC_URL e RF_SYNC_CODE.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LiveServerTest {
    @Test
    public void syncsWithRealServer() throws Exception {
        String url = System.getenv("RF_SYNC_URL"), code = System.getenv("RF_SYNC_CODE");
        assumeTrue("sem servidor de teste", url != null && code != null);
        Context ctx = ApplicationProvider.getApplicationContext();
        PhraseDb db = PhraseDb.forTest(ctx, "live.db");
        Prefs prefs = Prefs.forTest(ctx, "live");
        prefs.setSyncConfig(url, code);
        SyncClient.Transport http = new SyncClient.HttpTransport();

        SyncClient.Result r = SyncClient.syncOnce(db, prefs, http);
        assertEquals(1, r.phrases);
        Phrase fromPc = db.active().get(0);
        assertEquals("I really mean it", fromPc.plain);
        assertEquals("really", SpanCodec.decode(fromPc.content).toString().substring(2, 8));
        assertEquals(12, prefs.dailyGoal());
        assertTrue(prefs.allResetAt() > 0);

        db.insert(SpanCodec.encode("from phone"), "from phone", System.currentTimeMillis());
        db.setStatus(fromPc.id, Phrase.LEARNED, System.currentTimeMillis());
        prefs.resetCounters(false);
        r = SyncClient.syncOnce(db, prefs, http);
        assertEquals(3, r.sent);
        assertEquals(0, db.countDirty());
        assertNotNull(db.findByUid(fromPc.uid));
    }
}
