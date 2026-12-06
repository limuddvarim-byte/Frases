package com.rascunhodefrases.app;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Cliente da sincronização com o servidor no Cloudflare (pasta cloudflare/ do repositório).
 * O mesmo protocolo do app de computador: envia o que mudou aqui e recebe o que mudou nos outros
 * aparelhos. Em cada registro fica a versão mais nova ("modified" maior).
 */
public final class SyncClient {
    /** Servidor do app no Cloudflare. Vem preenchido; dá para trocar nas configurações. */
    public static final String DEFAULT_URL = "https://rascunho-sync.limuddvarim.workers.dev";
    /** Sem 0/O, 1/I/L, para não confundir ao digitar. */
    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final int BATCH = 200;
    private static final int TIMEOUT_MS = 20000;

    private SyncClient() {
    }

    /** Como o pedido chega ao servidor (nos testes, um servidor de mentira). */
    public interface Transport {
        Reply post(String url, String bearer, String body, int timeoutMs) throws IOException;
    }

    public static final class Reply {
        public final int status;
        public final String body;

        public Reply(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    public static final class Result {
        /** Registros gravados no servidor. */
        public int sent;
        /** Frases que mudaram aqui (chegaram ou mudaram em outro aparelho). */
        public int phrases;
        /** Configurações que mudaram aqui (meta, zerar contadores). */
        public int settings;
        public boolean skipped;
    }

    public static final class SyncException extends Exception {
        /** Endereço ou código errados: não adianta tentar de novo sem mudar. */
        public final boolean auth;

        SyncException(String message, boolean auth) {
            super(message);
            this.auth = auth;
        }
    }

    /** Uma rodada completa: envia tudo o que está marcado aqui e recebe tudo o que mudou lá. */
    public static Result syncOnce(PhraseDb db, Prefs prefs, Transport t) throws SyncException {
        Result r = new Result();
        String url = prefs.syncUrl(), code = prefs.syncCode();
        if (url.isEmpty() || code.isEmpty()) {
            r.skipped = true;
            return r;
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            long since = prefs.syncLastSeq();
            List<JSONObject> pending = new ArrayList<>(db.dirtyRecords());
            pending.addAll(prefs.dirtySettingRecords());
            boolean reset = false;
            int next = 0;
            for (int round = 0; round < 10000; round++) {
                List<JSONObject> batch = pending.subList(next, Math.min(pending.size(), next + BATCH));
                next += batch.size();
                JSONObject res = post(t, url, code, since, batch);
                long seq = res.optLong("seq", 0);
                if (seq < since) {
                    // O servidor tem menos do que este celular já viu: espaço novo ou apagado. Reenvia tudo.
                    reset = true;
                    break;
                }
                for (JSONObject c : batch) {
                    String id = c.optString("id");
                    long modified = c.optLong("modified");
                    if ("phrase".equals(c.optString("kind"))) db.markClean(id, modified);
                    else prefs.markSettingClean(id, modified);
                }
                JSONArray stored = res.optJSONArray("stored");
                r.sent += stored == null ? 0 : stored.length();
                apply(db, prefs, res.optJSONArray("changes"), r);
                since = seq;
                prefs.setSyncLastSeq(since);
                if (!res.optBoolean("more", false) && next >= pending.size()) break;
            }
            if (!reset) break;
            prefs.setSyncLastSeq(0);
            db.markAllDirty();
            prefs.markAllSettingsDirty();
        }
        prefs.setSyncResult(System.currentTimeMillis(), "");
        return r;
    }

    private static void apply(PhraseDb db, Prefs prefs, JSONArray changes, Result r) {
        if (changes == null) return;
        for (int i = 0; i < changes.length(); i++) {
            JSONObject c = changes.optJSONObject(i);
            if (c == null) continue;
            String id = c.optString("id", "");
            long modified = c.optLong("modified", 0);
            JSONObject data = c.optJSONObject("data");
            String kind = c.optString("kind", "");
            if ("phrase".equals(kind)) {
                if (db.applyRemote(id, modified, data)) r.phrases++;
            } else if ("setting".equals(kind)) {
                if (prefs.applyRemoteSetting(id, modified, data)) r.settings++;
            }
        }
    }

    private static JSONObject post(Transport t, String url, String code, long since, List<JSONObject> changes)
            throws SyncException {
        String body;
        try {
            body = new JSONObject().put("since", since).put("changes", new JSONArray(changes)).toString();
        } catch (JSONException e) {
            throw new SyncException("Erro ao preparar a sincronização.", false);
        }
        Reply rep;
        try {
            rep = t.post(url + "/v1/sync", code, body, TIMEOUT_MS);
        } catch (IOException e) {
            throw new SyncException("Sem conexão com o servidor de sincronização.", false);
        }
        if (rep.status == 401) throw new SyncException("O servidor recusou o código de sincronização.", true);
        if (rep.status == 404) {
            throw new SyncException("Endereço do servidor errado (não é o servidor do Rascunho de Frases).", true);
        }
        if (rep.status < 200 || rep.status >= 300) {
            throw new SyncException("O servidor respondeu com erro " + rep.status + ".", false);
        }
        try {
            JSONObject json = new JSONObject(rep.body);
            if (json.optJSONArray("changes") == null || !(json.opt("seq") instanceof Number)) throw new JSONException("");
            return json;
        } catch (JSONException e) {
            throw new SyncException("O endereço não parece ser o servidor do Rascunho de Frases.", true);
        }
    }

    // ---------- Código e endereço ----------

    /** Código novo: 20 letras/números em grupos de 4 (≈ 98 bits, impossível de adivinhar). */
    public static String newCode() {
        SecureRandom rnd = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            sb.append(ALPHABET.charAt(rnd.nextInt(ALPHABET.length())));
            if (i % 4 == 3 && i < 19) sb.append('-');
        }
        return sb.toString();
    }

    private static String bare(String raw) {
        return raw == null ? "" : raw.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    /** "abcd efgh..." → "ABCD-EFGH-..." (aceita colar com ou sem traços). */
    public static String formatCode(String raw) {
        return bare(raw).replaceAll("(.{4})(?=.)", "$1-");
    }

    public static boolean codeOk(String raw) {
        int n = bare(raw).length();
        return n >= 16 && n <= 64;
    }

    /** Aceita "rascunho-sync.x.workers.dev", com ou sem https:// e barra no fim. Inválido → "". */
    public static String normalizeUrl(String raw) {
        String u = raw == null ? "" : raw.trim();
        if (u.isEmpty()) return "";
        if (!u.matches("(?i)^https?://.*")) u = "https://" + u;
        try {
            URL url = new URL(u);
            String host = url.getHost();
            if (host == null || host.isEmpty() || host.contains(" ")) return "";
            String port = url.getPort() == -1 ? "" : ":" + url.getPort();
            return url.getProtocol().toLowerCase(Locale.ROOT) + "://" + host.toLowerCase(Locale.ROOT) + port;
        } catch (IOException e) {
            return "";
        }
    }

    /** O transporte de verdade: HTTPS com HttpURLConnection. */
    public static final class HttpTransport implements Transport {
        @Override
        public Reply post(String url, String bearer, String body, int timeoutMs) throws IOException {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            try {
                c.setRequestMethod("POST");
                c.setConnectTimeout(timeoutMs);
                c.setReadTimeout(timeoutMs);
                c.setDoOutput(true);
                c.setUseCaches(false);
                c.setRequestProperty("Authorization", "Bearer " + bearer);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setRequestProperty("Accept", "application/json");
                byte[] out = body.getBytes(StandardCharsets.UTF_8);
                c.setFixedLengthStreamingMode(out.length);
                try (OutputStream os = c.getOutputStream()) {
                    os.write(out);
                }
                int status = c.getResponseCode();
                InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
                return new Reply(status, read(in));
            } finally {
                c.disconnect();
            }
        }

        private static String read(InputStream in) throws IOException {
            if (in == null) return "";
            try (InputStream is = in) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                    if (bo.size() > 8 * 1024 * 1024) throw new IOException("Resposta grande demais");
                }
                return bo.toString("UTF-8");
            }
        }
    }
}
