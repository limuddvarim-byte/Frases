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

/**
 * ChatGPT pela API da OpenAI (Responses API). Sempre o modelo gpt-6-luna, com respostas em JSON. A
 * tradução e as explicações pedem raciocínio (o ChatGPT interpreta a frase antes de responder); a revisão
 * e os exemplos, não. O mesmo jeito do app de computador (desktop/main/openai.js): mesmo modelo, mesmos limites, mesmas mensagens.
 */
public final class OpenAi {
    public static final String API = "https://api.openai.com/v1";
    public static final String MODEL = "gpt-6-luna";
    /** Preço do gpt-6-luna em dólares por 1 milhão de tokens. */
    public static final double PRICE_INPUT = 0.10, PRICE_CACHED = 0.01, PRICE_OUTPUT = 0.50;
    private static final int TIMEOUT_MS = 120000;
    /** Espaço para o raciocínio: ele conta no limite de tokens da resposta (só se paga o que for usado). */
    static final int REASONING_ROOM = 6000;

    private OpenAi() {
    }

    /** Como o pedido chega à OpenAI (nos testes, uma OpenAI de mentira). */
    public interface Http {
        ElevenLabs.Reply send(String method, String url, String key, String jsonBody) throws IOException;
    }

    public static final class AiException extends Exception {
        /** Chave errada, sem créditos ou sem acesso ao modelo: precisa mudar nas configurações. */
        public final boolean keyProblem;
        /** A resposta não coube: vale tentar de novo com menos frases por pedido. */
        public final boolean retry;
        final int status;
        /** Passa sozinho: internet, excesso de pedidos ou problema na OpenAI. */
        public final boolean temporary;

        AiException(String message, boolean keyProblem, int status, boolean retry) {
            this(message, keyProblem, status, retry, !keyProblem && (status == 429 || status >= 500));
        }

        AiException(String message, boolean keyProblem, int status, boolean retry, boolean temporary) {
            super(message);
            this.temporary = temporary;
            this.keyProblem = keyProblem;
            this.status = status;
            this.retry = retry;
        }

        AiException(String message) {
            this(message, false, 0, false);
        }
    }

    /** Tokens gastos num pedido: entrada (dos quais em cache) e saída. */
    public static final class Usage {
        public final long input, cached, output;

        public Usage(long input, long cached, long output) {
            this.input = Math.max(0, input);
            this.cached = Math.max(0, Math.min(this.input, cached));
            this.output = Math.max(0, output);
        }

        /** Quanto custou, em dólares. */
        public double cost() {
            return ((input - cached) * PRICE_INPUT + cached * PRICE_CACHED + output * PRICE_OUTPUT) / 1e6;
        }
    }

    /** Recebe os tokens gastos a cada pedido (para o consumo nas configurações). */
    public interface UsageListener {
        void onUsage(Usage u);
    }

    /** Um pedido: o nome do formato, as instruções, o formato JSON da resposta e quanto raciocínio usar. */
    public static final class Prompt {
        final String name, instructions, effort;
        final JSONObject schema;

        Prompt(String name, String instructions, JSONObject schema) {
            this(name, instructions, schema, "none");
        }

        Prompt(String name, String instructions, JSONObject schema, String effort) {
            this.effort = effort;
            this.name = name;
            this.instructions = instructions;
            this.schema = schema;
        }
    }

    /** A chave como foi colada, sem espaços, quebras de linha, caracteres invisíveis e aspas nas pontas. */
    public static String cleanKey(String raw) {
        return ElevenLabs.cleanKey(raw);
    }

    /** Chave da Anthropic guardada por uma versão antiga do app: não serve para o ChatGPT. */
    public static boolean isOldKey(String key) {
        return key != null && key.startsWith("sk-ant-");
    }

    static Usage usageOf(JSONObject resp) {
        JSONObject u = resp == null ? null : resp.optJSONObject("usage");
        if (u == null) return new Usage(0, 0, 0);
        JSONObject d = u.optJSONObject("input_tokens_details");
        return new Usage(u.optLong("input_tokens", 0), d == null ? 0 : d.optLong("cached_tokens", 0), u.optLong("output_tokens", 0));
    }

    /** Mensagem em português a partir da resposta de erro da OpenAI. */
    static AiException errorFrom(int status, String body) {
        JSONObject e = null;
        try {
            e = new JSONObject(body == null ? "" : body).optJSONObject("error");
        } catch (JSONException ignored) {
            // sem detalhes
        }
        String code = e == null ? "" : e.optString("code", "");
        if (code.isEmpty() || "null".equals(code)) code = e == null ? "" : e.optString("type", "");
        String msg = e == null ? "" : e.optString("message", "");
        String low = msg.toLowerCase(java.util.Locale.ROOT);
        if ("insufficient_quota".equals(code) || (status == 429 && (low.contains("quota") || low.contains("billing") || low.contains("credit")))) {
            return new AiException("A conta da OpenAI está sem créditos. Adicione créditos em platform.openai.com (Billing).", true, status, false);
        }
        if (status == 401 || "invalid_api_key".equals(code)) {
            return new AiException("A OpenAI não aceitou a chave. Confira se ela foi copiada inteira (começa com sk-).", true, status, false);
        }
        if ("model_not_found".equals(code) || (status == 404 && low.contains("model"))) {
            return new AiException("Essa chave não tem acesso ao modelo " + MODEL + ". Confira o projeto da chave em platform.openai.com (Limits → Model usage).", true, status, false);
        }
        if ("unsupported_country_region_territory".equals(code)) {
            return new AiException("A OpenAI não atende a região de onde o pedido saiu.", false, status, false);
        }
        if (status == 403) {
            return new AiException("Essa chave da OpenAI não tem permissão para usar o modelo. Use uma chave com permissão “All” ou com acesso a Responses.", true, status, false);
        }
        if (status == 429) return new AiException("Muitos pedidos à OpenAI em pouco tempo. Espere um pouco e tente de novo.", false, status, false);
        if (status >= 500) return new AiException("A OpenAI está com problemas agora. Tente de novo em instantes.", false, status, false);
        String shortMsg = msg.length() > 160 ? msg.substring(0, 160) + "…" : msg;
        return new AiException(shortMsg.isEmpty() ? "A OpenAI respondeu com erro " + status + "." : "A OpenAI recusou o pedido (" + shortMsg + ").", false, status, false);
    }

    private static JSONObject call(Http h, String key, String method, String path, String body) throws AiException {
        if (key == null || key.trim().isEmpty()) throw new AiException("Coloque a chave da API da OpenAI nas configurações.", true, 0, false);
        ElevenLabs.Reply r;
        try {
            r = h.send(method, API + path, key.trim(), body);
        } catch (IOException e) {
            throw new AiException("Sem conexão com a OpenAI. Confira a internet e tente de novo.", false, 0, false, true);
        }
        if (r.status < 200 || r.status >= 300) throw errorFrom(r.status, r.text());
        try {
            return new JSONObject(r.text());
        } catch (JSONException e) {
            throw new AiException("Resposta estranha da OpenAI. Tente de novo.");
        }
    }

    /** Confere a chave (e o acesso ao modelo) sem gastar tokens. Roda em segundo plano. */
    public static void checkKey(Http h, String key) throws AiException {
        call(h, key, "GET", "/models/" + MODEL, null);
    }

    /** O corpo do pedido: instruções, o texto, o formato JSON da resposta e o limite de tokens. */
    static JSONObject buildRequest(Prompt p, String input, int maxTokens, String effort) {
        try {
            return new JSONObject()
                    .put("model", MODEL)
                    .put("instructions", p.instructions)
                    .put("input", input)
                    .put("reasoning", new JSONObject().put("effort", effort))
                    .put("text", new JSONObject().put("format", new JSONObject()
                            .put("type", "json_schema")
                            .put("name", p.name)
                            .put("strict", true)
                            .put("schema", p.schema)))
                    .put("max_output_tokens", maxTokens + ("none".equals(effort) ? 0 : REASONING_ROOM))
                    .put("store", false);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** O texto da resposta (ou o motivo de não ter vindo). */
    static String outputText(JSONObject resp) throws AiException {
        StringBuilder text = new StringBuilder(), refusal = new StringBuilder();
        JSONArray out = resp.optJSONArray("output");
        for (int i = 0; out != null && i < out.length(); i++) {
            JSONObject item = out.optJSONObject(i);
            if (item == null || !"message".equals(item.optString("type"))) continue;
            JSONArray content = item.optJSONArray("content");
            for (int k = 0; content != null && k < content.length(); k++) {
                JSONObject c = content.optJSONObject(k);
                if (c == null) continue;
                if ("output_text".equals(c.optString("type"))) text.append(c.optString("text", ""));
                else if ("refusal".equals(c.optString("type"))) refusal.append(c.optString("refusal", ""));
            }
        }
        if ("incomplete".equals(resp.optString("status"))) {
            JSONObject d = resp.optJSONObject("incomplete_details");
            String why = d == null ? "" : d.optString("reason", "");
            if ("max_output_tokens".equals(why)) throw new AiException("A resposta não coube no limite. Tente de novo.", false, 0, true);
            if ("content_filter".equals(why)) throw new AiException("A OpenAI não quis responder sobre esta frase.");
        }
        if (text.length() == 0 && refusal.length() > 0) throw new AiException("A OpenAI não quis responder sobre esta frase.");
        if (text.length() == 0) throw new AiException("A OpenAI não mandou resposta. Tente de novo.");
        return text.toString();
    }

    /** Um pedido ao ChatGPT. Devolve a resposta já lida do JSON. Roda em segundo plano. */
    public static JSONObject ask(Http h, String key, Prompt p, String input, int maxTokens, UsageListener listener) throws AiException {
        JSONObject resp;
        try {
            resp = call(h, key, "POST", "/responses", buildRequest(p, input, maxTokens, p.effort).toString());
        } catch (AiException e) {
            // Modelo que não aceita esse tanto de raciocínio: tenta uma vez com o mínimo que ele aceitar
            String m = e.getMessage() == null ? "" : e.getMessage();
            if (e.status == 400 && (m.contains("reasoning") || m.contains("effort"))) {
                resp = call(h, key, "POST", "/responses", buildRequest(p, input, maxTokens, "low").toString());
            } else throw e;
        }
        if (listener != null) listener.onUsage(usageOf(resp));
        String text = outputText(resp);
        try {
            return new JSONObject(text);
        } catch (JSONException e) {
            throw new AiException("A resposta da OpenAI veio num formato inesperado. Tente de novo.", false, 0, true);
        }
    }

    /** O transporte de verdade: HTTPS com HttpURLConnection. */
    public static final class HttpTransport implements Http {
        @Override
        public ElevenLabs.Reply send(String method, String url, String key, String jsonBody) throws IOException {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            try {
                c.setRequestMethod(method);
                c.setConnectTimeout(TIMEOUT_MS);
                c.setReadTimeout(TIMEOUT_MS);
                c.setUseCaches(false);
                c.setRequestProperty("Authorization", "Bearer " + key);
                c.setRequestProperty("Accept", "application/json");
                if (jsonBody != null) {
                    byte[] out = jsonBody.getBytes(StandardCharsets.UTF_8);
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    c.setFixedLengthStreamingMode(out.length);
                    try (OutputStream os = c.getOutputStream()) {
                        os.write(out);
                    }
                }
                int status = c.getResponseCode();
                InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
                return new ElevenLabs.Reply(status, read(in));
            } finally {
                c.disconnect();
            }
        }

        private static byte[] read(InputStream in) throws IOException {
            if (in == null) return new byte[0];
            try (InputStream is = in) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = is.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                    if (bo.size() > 4 * 1024 * 1024) throw new IOException("Resposta grande demais");
                }
                return bo.toByteArray();
            }
        }
    }

    /** O transporte usado pelo app (os testes trocam por uma OpenAI de mentira). */
    static volatile Http http = new HttpTransport();
}
