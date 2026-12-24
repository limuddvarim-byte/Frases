package com.rascunhodefrases.app;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;

/**
 * Controla o bloqueio por PIN/biometria: quando o app volta do segundo plano
 * (depois do tempo escolhido nas configurações), pede o desbloqueio.
 */
public class App extends Application implements Application.ActivityLifecycleCallbacks {
    /** Ligue antes de abrir a câmera, a galeria ou o instalador, para não pedir o PIN na volta. */
    public static boolean skipNextLock = false;

    private static boolean unlocked = false;
    private int started = 0;
    private long backgroundAt = 0;

    @Override
    public void onCreate() {
        super.onCreate();
        Night.apply(Prefs.get(this).theme());
        registerActivityLifecycleCallbacks(this);
    }

    public static void markUnlocked() {
        unlocked = true;
    }

    public static void relock() {
        unlocked = false;
    }

    @Override
    public void onActivityStarted(Activity activity) {
        started++;
        if (started == 1 && backgroundAt > 0) {
            long away = SystemClock.elapsedRealtime() - backgroundAt;
            Prefs p = Prefs.get(this);
            if (skipNextLock) {
                skipNextLock = false;
            } else if (away >= p.lockAfterMs()) {
                unlocked = false;
            }
        }
    }

    @Override
    public void onActivityResumed(Activity activity) {
        Night.update(activity);
        if (activity instanceof LockActivity) return;
        Prefs p = Prefs.get(this);
        if (p.lockEnabled() && !unlocked) {
            Intent i = new Intent(activity, LockActivity.class);
            i.putExtra(LockActivity.EXTRA_MODE, LockActivity.MODE_UNLOCK);
            i.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
            activity.startActivity(i);
            activity.overridePendingTransition(0, 0);
        }
    }

    @Override
    public void onActivityStopped(Activity activity) {
        started = Math.max(0, started - 1);
        // Refazer a tela (troca de tema) não é sair do app: não pede o PIN
        if (started == 0 && !activity.isChangingConfigurations()) backgroundAt = SystemClock.elapsedRealtime();
    }

    @Override
    public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
        Night.update(activity);
    }

    @Override
    public void onActivityPaused(Activity activity) {
    }

    @Override
    public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
    }

    @Override
    public void onActivityDestroyed(Activity activity) {
    }
}
