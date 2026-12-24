package com.rascunhodefrases.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** O que funciona sem internet, no próprio celular: ler texto de imagem e corrigir inglês. */
public final class Offline {
    private Offline() {
    }

    private static final String TAG = "Offline";
    /** Endereço que só existe dentro do app: a página da gramática vem dos arquivos do APK. */
    private static final String HOST = "https://offline.rascunho.invalid/";
    /** Na primeira vez o corretor de gramática ainda vai abrir; depois é bem mais rápido. */
    static long grammarWaitS = 15;
    private static final int MAX_SIDE = 2600;

    private static Words words;
    private static Reader reader;

    private static byte[] asset(Context c, String name) throws IOException {
        try (InputStream in = c.getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(1 << 16, in.available()));
            byte[] b = new byte[1 << 16];
            for (int n = in.read(b); n > 0; n = in.read(b)) out.write(b, 0, n);
            return out.toByteArray();
        }
    }

    public static synchronized Words words(Context c) throws IOException {
        if (words == null) words = new Words(asset(c, "words.txt"));
        return words;
    }

    /** Lê as linhas de texto da imagem, já limpas. Demora: chame fora da tela. */
    static List<OcrImageView.Line> read(Context c, Bitmap bmp) throws Exception {
        Words w = words(c);
        double k = Math.min(1, MAX_SIDE / (double) Math.max(bmp.getWidth(), bmp.getHeight()));
        int iw = (int) Math.max(1, Math.round(bmp.getWidth() * k)), ih = (int) Math.max(1, Math.round(bmp.getHeight() * k));
        Bitmap small = k < 1 ? Bitmap.createScaledBitmap(bmp, iw, ih, true) : bmp;
        int[] px = new int[iw * ih];
        small.getPixels(px, 0, iw, 0, 0, iw, ih);
        if (small != bmp) small.recycle();
        List<OcrImageView.Line> out = new ArrayList<>();
        synchronized (Offline.class) {
            if (reader == null) reader = new Reader(asset(c, "ocr/det.onnx"), asset(c, "ocr/rec.onnx"));
            for (Reader.Line l : reader.read(px, iw, ih, w)) {
                out.add(new OcrImageView.Line(l.text, new Rect((int) (l.left / k), (int) (l.top / k), (int) (l.right / k), (int) (l.bottom / k)), false));
            }
        }
        return out;
    }

    /** Corrige palavras e gramática, no mesmo formato da revisão com o ChatGPT. Chame fora da tela. */
    static TypoFixer.Result fix(Context c, String text) throws IOException {
        TypoFixer.Result r = words(c).fix(text);
        try {
            String json = Grammar.ask(c.getApplicationContext(), r.corrected).get(grammarWaitS, TimeUnit.SECONDS);
            return withGrammar(r, json);
        } catch (Throwable t) {
            // Sem a gramática (celular com o WebView antigo, por exemplo), ficam as palavras
            Log.w(TAG, "gramática", t);
            return r;
        }
    }

    static TypoFixer.Result withGrammar(TypoFixer.Result r, String json) throws org.json.JSONException {
        JSONObject o = new JSONObject(json);
        List<TypoFixer.Fix> fixes = new ArrayList<>(r.fixes);
        JSONArray a = o.getJSONArray("fixes");
        for (int i = 0; i < a.length(); i++) {
            JSONObject f = a.getJSONObject(i);
            fixes.add(new TypoFixer.Fix(f.getString("original"), f.getString("fixed"), f.getString("kind")));
        }
        return new TypoFixer.Result(o.getString("text"), fixes);
    }

    /** O Harper é em WebAssembly: roda numa página sem tela, com os arquivos do próprio app e sem internet. */
    private static final class Grammar {
        private static WebView web;
        private static boolean ready;
        /** O WebView deste celular não abre o corretor: não adianta esperar por ele de novo. */
        private static volatile Throwable broken;
        private static int next;
        /** Os pedidos: [número, texto] e a resposta. Só a linha da tela mexe aqui. */
        private static final List<Object[]> waiting = new ArrayList<>();

        static CompletableFuture<String> ask(Context app, String text) {
            CompletableFuture<String> f = new CompletableFuture<>();
            if (broken != null) {
                f.completeExceptionally(broken);
                return f;
            }
            new Handler(Looper.getMainLooper()).post(() -> {
                try {
                    if (web == null) open(app);
                    Object[] job = {next++, text, f};
                    waiting.add(job);
                    if (ready) send(job);
                } catch (Throwable t) {
                    close(t);
                    f.completeExceptionally(t);
                }
            });
            return f;
        }

        private static void send(Object[] job) {
            web.evaluateJavascript("fix(" + job[0] + "," + JSONObject.quote((String) job[1]) + ")", null);
        }

        /** Desmonta tudo; o próximo pedido abre de novo. */
        private static void close(Throwable why) {
            for (Object[] job : waiting) future(job).completeExceptionally(why);
            waiting.clear();
            ready = false;
            if (web != null) web.destroy();
            web = null;
        }

        @SuppressWarnings("unchecked")
        private static CompletableFuture<String> future(Object[] job) {
            return (CompletableFuture<String>) job[2];
        }

        @SuppressLint("SetJavaScriptEnabled")
        private static void open(Context app) {
            web = new WebView(app);
            web.getSettings().setJavaScriptEnabled(true);
            web.getSettings().setAllowFileAccess(false);
            web.getSettings().setAllowContentAccess(false);
            web.addJavascriptInterface(new Bridge(web), "Bridge");
            web.setWebViewClient(new WebViewClient() {
                @Override
                public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                    // Nada sai para a internet: ou é um arquivo do app, ou não existe
                    String url = r.getUrl().toString();
                    try {
                        if (url.startsWith(HOST)) {
                            String name = url.substring(HOST.length());
                            String type = name.endsWith(".html") ? "text/html" : name.endsWith(".wasm") ? "application/wasm" : "text/javascript";
                            return new WebResourceResponse(type, name.endsWith(".wasm") ? null : "utf-8", app.getAssets().open(name));
                        }
                    } catch (IOException e) {
                        Log.w(TAG, name(url), e);
                    }
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, new ByteArrayInputStream(new byte[0]));
                }

                private String name(String url) {
                    return "não está no app: " + url;
                }

                @Override
                public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                    if (v == web) close(new IllegalStateException("o WebView parou"));
                    return true;
                }
            });
            web.loadUrl(HOST + "grammar.html");
        }

        /** Por onde a página responde. */
        private static final class Bridge {
            private final WebView from;
            private final Handler main = new Handler(Looper.getMainLooper());

            Bridge(WebView from) {
                this.from = from;
            }

            @JavascriptInterface
            public void ready() {
                main.post(() -> {
                    if (from != web) return;
                    ready = true;
                    for (Object[] job : waiting) send(job);
                });
            }

            @JavascriptInterface
            public void failed(String why) {
                main.post(() -> {
                    if (from != web) return;
                    broken = new IllegalStateException(why);
                    close(broken);
                });
            }

            @JavascriptInterface
            public void done(int id, String json, String error) {
                main.post(() -> {
                    for (int i = 0; i < waiting.size(); i++) {
                        if ((int) waiting.get(i)[0] != id) continue;
                        CompletableFuture<String> f = future(waiting.remove(i));
                        if (json != null) f.complete(json);
                        else f.completeExceptionally(new IllegalStateException(error));
                        return;
                    }
                });
            }
        }
    }
}
