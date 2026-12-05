package com.rascunhodefrases.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import androidx.core.content.FileProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Procura uma versão nova nas releases do GitHub, baixa o APK e abre o instalador (instala por cima). */
public final class UpdateChecker {
    private UpdateChecker() {
    }

    public static final class Info {
        public final int versionCode;
        public final String versionName;
        public final String apkUrl;
        public final long size;

        Info(int versionCode, String versionName, String apkUrl, long size) {
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.apkUrl = apkUrl;
            this.size = size;
        }
    }

    public interface CheckListener {
        void onResult(Info newer, String error);
    }

    public interface DownloadListener {
        void onProgress(int percent);

        void onDone(File apk, String error);
    }

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long DAY = 24L * 60 * 60 * 1000;

    /** Uma vez por dia, sem avisar nada se não houver versão nova. */
    public static void dailySilentCheck(Activity a) {
        Prefs p = Prefs.get(a);
        long now = System.currentTimeMillis();
        if (now - p.lastUpdateCheck() < DAY) return;
        p.setLastUpdateCheck(now);
        check((newer, error) -> {
            if (newer != null && !a.isFinishing() && !a.isDestroyed()) offer(a, newer);
        });
    }

    public static void check(CheckListener l) {
        IO.execute(() -> {
            Info info = null;
            String error = null;
            try {
                info = fetchLatest();
            } catch (Exception e) {
                error = "Não deu para verificar agora. Confira a internet.";
            }
            Info i = info;
            String err = error;
            MAIN.post(() -> l.onResult(i != null && i.versionCode > BuildConfig.VERSION_CODE ? i : null, err));
        });
    }

    private static Info fetchLatest() throws Exception {
        URL url = new URL("https://api.github.com/repos/" + BuildConfig.GITHUB_REPO + "/releases/latest");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "RascunhoDeFrases-Android");
        try {
            int code = c.getResponseCode();
            if (code == 404) return null;
            if (code != 200) throw new IllegalStateException("HTTP " + code);
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            JSONObject o = new JSONObject(sb.toString());
            String tag = o.optString("tag_name");
            Matcher m = Pattern.compile("(\\d+)\\D*$").matcher(tag);
            if (!m.find()) return null;
            int vc = Integer.parseInt(m.group(1));
            JSONArray assets = o.optJSONArray("assets");
            if (assets == null) return null;
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                String name = a.optString("name");
                if (name.endsWith(".apk")) {
                    return new Info(vc, tag.startsWith("v") ? tag.substring(1) : tag, a.optString("browser_download_url"), a.optLong("size"));
                }
            }
            return null;
        } finally {
            c.disconnect();
        }
    }

    /** Pergunta se quer atualizar agora. */
    public static void offer(Activity a, Info info) {
        new MaterialAlertDialogBuilder(a)
                .setTitle("Nova versão disponível")
                .setMessage("A versão " + info.versionName + " está pronta. Ela instala por cima desta, sem apagar suas frases.")
                .setPositiveButton("Atualizar", (d, w) -> downloadWithDialog(a, info))
                .setNegativeButton("Depois", null)
                .show();
    }

    public static void downloadWithDialog(Activity a, Info info) {
        com.google.android.material.progressindicator.LinearProgressIndicator lp =
                new com.google.android.material.progressindicator.LinearProgressIndicator(a);
        lp.setMax(100);
        lp.setIndeterminate(true);
        lp.setTrackCornerRadius(Ui.dp(a, 3));
        android.widget.FrameLayout wrap = new android.widget.FrameLayout(a);
        int pad = Ui.dp(a, 24);
        wrap.setPadding(pad, Ui.dp(a, 12), pad, 0);
        wrap.addView(lp);
        androidx.appcompat.app.AlertDialog dlg = new MaterialAlertDialogBuilder(a)
                .setTitle("Baixando versão " + info.versionName)
                .setView(wrap)
                .setCancelable(false)
                .show();
        download(a, info, new DownloadListener() {
            @Override
            public void onProgress(int percent) {
                if (lp.isIndeterminate()) {
                    lp.setIndeterminate(false);
                }
                lp.setProgressCompat(percent, true);
            }

            @Override
            public void onDone(File apk, String error) {
                if (dlg.isShowing()) dlg.dismiss();
                if (apk != null) install(a, apk);
                else Ui.pill(a, error);
            }
        });
    }

    public static void download(Activity a, Info info, DownloadListener l) {
        File dir = new File(a.getCacheDir(), "updates");
        IO.execute(() -> {
            File out = new File(dir, "RascunhoDeFrases-" + info.versionName + ".apk");
            try {
                if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("pasta");
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) //noinspection ResultOfMethodCallIgnored
                    f.delete();
                HttpURLConnection c = (HttpURLConnection) new URL(info.apkUrl).openConnection();
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent", "RascunhoDeFrases-Android");
                try {
                    int code = c.getResponseCode();
                    if (code != 200) throw new IllegalStateException("HTTP " + code);
                    long total = c.getContentLengthLong() > 0 ? c.getContentLengthLong() : info.size;
                    try (InputStream in = c.getInputStream(); OutputStream os = new FileOutputStream(out)) {
                        byte[] buf = new byte[64 * 1024];
                        long done = 0;
                        int lastPct = -1, n;
                        while ((n = in.read(buf)) > 0) {
                            os.write(buf, 0, n);
                            done += n;
                            if (total > 0) {
                                int pct = (int) (done * 100 / total);
                                if (pct != lastPct) {
                                    lastPct = pct;
                                    MAIN.post(() -> l.onProgress(pct));
                                }
                            }
                        }
                    }
                } finally {
                    c.disconnect();
                }
                MAIN.post(() -> l.onDone(out, null));
            } catch (Exception e) {
                //noinspection ResultOfMethodCallIgnored
                out.delete();
                MAIN.post(() -> l.onDone(null, "O download falhou. Tente de novo."));
            }
        });
    }

    public static void install(Activity a, File apk) {
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            new MaterialAlertDialogBuilder(a)
                    .setTitle("Permitir instalar a atualização")
                    .setMessage("O Android precisa que você permita que o Rascunho de Frases instale atualizações. Ative a opção na próxima tela, volte e toque em “Instalar”.")
                    .setPositiveButton("Abrir ajuste", (d, w) -> {
                        App.skipNextLock = true;
                        a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + a.getPackageName())));
                    })
                    .setNeutralButton("Instalar", (d, w) -> install(a, apk))
                    .setNegativeButton("Cancelar", null)
                    .show();
            return;
        }
        Uri uri = FileProvider.getUriForFile(a, a.getPackageName() + ".files", apk);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        App.skipNextLock = true;
        try {
            a.startActivity(i);
        } catch (Exception e) {
            App.skipNextLock = false;
            Ui.pill(a, "Não deu para abrir o instalador");
        }
    }
}
