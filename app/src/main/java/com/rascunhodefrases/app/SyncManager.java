package com.rascunhodefrases.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Roda a sincronização em segundo plano, uma rodada de cada vez, e avisa as telas quando termina.
 * As telas pedem uma rodada ao abrir, depois de cada mudança e a cada minuto enquanto estão abertas.
 */
public final class SyncManager {
    public interface Listener {
        default void onSyncStart() {
        }

        /** Na thread principal. {@code result} é null quando deu erro. */
        void onSyncDone(SyncClient.Result result, String error);
    }

    private static SyncManager instance;

    private final PhraseDb db;
    private final Prefs prefs;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Runnable kick = this::start;
    private boolean running, again;
    SyncClient.Transport transport = new SyncClient.HttpTransport();

    public static synchronized SyncManager get(Context c) {
        if (instance == null) instance = new SyncManager(c.getApplicationContext());
        return instance;
    }

    private SyncManager(Context c) {
        db = PhraseDb.get(c);
        prefs = Prefs.get(c);
    }

    public boolean enabled() {
        return prefs.syncOn();
    }

    public boolean isRunning() {
        return running;
    }

    public void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    /** Pede uma rodada daqui a {@code delayMs} (várias mudanças seguidas viram uma rodada só). */
    public void request(long delayMs) {
        if (!enabled()) return;
        main.removeCallbacks(kick);
        main.postDelayed(kick, Math.max(0, delayMs));
    }

    /** Novo servidor ou novo código: tudo daqui vai de novo para lá. */
    public void configure(String url, String code) {
        if (prefs.setSyncConfig(url, code)) {
            db.markAllDirty();
            prefs.markAllSettingsDirty();
        }
        request(0);
    }

    /** Desliga apagando só o código; o endereço do servidor continua. */
    public void disable() {
        main.removeCallbacks(kick);
        prefs.setSyncConfig(prefs.syncUrl(), "");
    }

    private void start() {
        if (!enabled()) return;
        if (running) {
            again = true;
            return;
        }
        running = true;
        for (Listener l : listeners) l.onSyncStart();
        worker.execute(() -> {
            SyncClient.Result result = null;
            String error = null;
            try {
                result = SyncClient.syncOnce(db, prefs, transport);
            } catch (SyncClient.SyncException e) {
                error = e.getMessage();
            } catch (RuntimeException e) {
                error = "Erro na sincronização. Tente de novo.";
            }
            if (error != null) prefs.setSyncResult(0, error);
            final SyncClient.Result r = result;
            final String err = error;
            main.post(() -> {
                running = false;
                for (Listener l : listeners) l.onSyncDone(r, err);
                if (again) {
                    again = false;
                    request(0);
                }
            });
        });
    }
}
