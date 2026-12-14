package com.rascunhodefrases.app;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * OpenAI de mentira para os testes, com as respostas do teste do computador
 * (desktop/test/fake-openai.mjs): conferir a chave, revisar, traduzir e explicar.
 */
final class FakeOpenAi implements OpenAi.Http {
    static final String KEY = "sk-teste-openai";

    static final class Call {
        final String method, path;
        final JSONObject body;

        Call(String method, String path, JSONObject body) {
            this.method = method;
            this.path = path;
            this.body = body;
        }
    }

    final List<Call> calls = new ArrayList<>();
    /** Espera antes de responder (para ver o progresso na tela). */
    volatile long delayMs = 0;
    /** Recusa o "sem raciocínio" (como um modelo que exige um mínimo). */
    volatile boolean rejectNoReasoning = false;
    /** Corta a resposta da tradução quando há mais que isso de linhas no pedido. */
    volatile int truncateAbove = Integer.MAX_VALUE;

    private static ElevenLabs.Reply json(int status, String body) {
        return new ElevenLabs.Reply(status, body.getBytes(StandardCharsets.UTF_8));
    }

    private static ElevenLabs.Reply error(int status, String message, String code) {
        try {
            return json(status, new JSONObject().put("error", new JSONObject()
                    .put("message", message).put("type", "invalid_request_error").put("code", code == null ? JSONObject.NULL : code)).toString());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    synchronized Call last() {
        return calls.isEmpty() ? null : calls.get(calls.size() - 1);
    }

    synchronized int count(String path) {
        int n = 0;
        for (Call c : calls) if (c.path.equals(path)) n++;
        return n;
    }

    @Override
    public ElevenLabs.Reply send(String method, String url, String key, String jsonBody) {
        String path = url.replace(OpenAi.API, "/v1");
        JSONObject body = null;
        try {
            if (jsonBody != null) body = new JSONObject(jsonBody);
        } catch (JSONException e) {
            return error(400, "We could not parse the JSON body of your request.", null);
        }
        synchronized (this) {
            calls.add(new Call(method, path, body));
        }
        if (delayMs > 0) {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        if (!KEY.equals(key)) return error(401, "Incorrect API key provided: " + key + ".", "invalid_api_key");
        if (path.equals("/v1/models/" + OpenAi.MODEL) && "GET".equals(method)) {
            return json(200, "{\"id\":\"" + OpenAi.MODEL + "\",\"object\":\"model\",\"owned_by\":\"openai\"}");
        }
        if (path.equals("/v1/responses") && "POST".equals(method) && body != null) {
            try {
                if (rejectNoReasoning && "none".equals(body.getJSONObject("reasoning").optString("effort"))) {
                    return error(400, "Unsupported value: 'reasoning.effort' does not support 'none' with this model.", "unsupported_value");
                }
                JSONObject r = respond(body);
                if (r != null) return json(200, r.toString());
            } catch (JSONException e) {
                return error(400, "Bad request: " + e.getMessage(), null);
            }
        }
        return error(404, "Not found", null);
    }

    private static JSONObject chunk(String e, String p, int x) throws JSONException {
        return new JSONObject().put("e", e).put("p", p).put("x", x);
    }

    /** A tradução de uma linha, em grupos pequenos de palavras, com a frase natural: {t, c}. */
    private static JSONObject line(String t, JSONObject... c) throws JSONException {
        JSONArray a = new JSONArray();
        for (JSONObject k : c) a.put(k);
        return new JSONObject().put("t", t).put("c", a);
    }

    private static JSONObject gloss(String line) throws JSONException {
        String low = line.toLowerCase(Locale.ROOT);
        if (low.equals("i don't know what you're talking about.")) {
            return line("Eu não sei do que você está falando.", chunk("I", "Eu", 0), chunk("don't know", "não sei", 0),
                    chunk("what you're talking about.", "do que você está falando.", 1));
        }
        if (low.equals("i gotta **take off** now, see ya!")) {
            return line("Eu tenho que ir embora agora, até mais!", chunk("I", "Eu", 0), chunk("gotta", "tenho que", 0),
                    chunk("take off", "ir embora", 1), chunk("now,", "agora,", 0), chunk("see ya!", "até mais!", 1));
        }
        if (low.equals("it's not **rocket science**, you know.")) {
            return line("Não é nenhum bicho de sete cabeças, sabe.", chunk("It's not", "Não é", 0),
                    chunk("rocket science,", "nenhum bicho de sete cabeças,", 1), chunk("you know.", "sabe.", 1));
        }
        if (low.equals("she has a red car.")) {
            return line("Ela tem um carro vermelho.", chunk("She", "Ela", 0), chunk("has", "tem", 0), chunk("a red car.", "um carro vermelho.", 0));
        }
        if (low.equals("ask not whence the thunder comes.")) {
            return line("Não pergunte de onde vem o trovão.", chunk("Ask not", "Não pergunte", 0), chunk("whence", "de onde", 0),
                    chunk("the thunder comes.", "vem o trovão.", 0));
        }
        // Uma resposta fora das regras (uma palavra por parte): os pedaços não formam a frase natural
        if (low.equals("does she know you?")) {
            return line("Ela conhece você?", chunk("Does", "(pergunta)", 0), chunk("she", "ela", 0), chunk("know", "conhece", 0),
                    chunk("you?", "você?", 0));
        }
        String[] words = line.replace("**", "").trim().split("\\s+");
        JSONArray out = new JSONArray();
        StringBuilder t = new StringBuilder();
        for (String e : words) {
            out.put(chunk(e, e.toLowerCase(Locale.ROOT), 0));
            t.append(t.length() > 0 ? " " : "").append(e.toLowerCase(Locale.ROOT));
        }
        return new JSONObject().put("t", t.toString()).put("c", out);
    }

    private JSONObject respond(JSONObject body) throws JSONException {
        String name = body.getJSONObject("text").getJSONObject("format").getString("name");
        String input = body.optString("input", "");
        JSONObject out;
        boolean cut = false;
        if (name.equals("proofread")) {
            Matcher m = Pattern.compile("<phrase>([\\s\\S]*)</phrase>").matcher(input);
            String phrase = m.find() ? m.group(1) : input;
            out = phrase.equals("I dont know what your talking about.")
                    ? new JSONObject().put("corrected", "I don't know what you're talking about.").put("changes", new JSONArray()
                    .put(new JSONObject().put("original", "dont").put("fixed", "don't").put("kind", "apostrophe"))
                    .put(new JSONObject().put("original", "your").put("fixed", "you're").put("kind", "spelling")))
                    : new JSONObject().put("corrected", phrase).put("changes", new JSONArray());
        } else if (name.equals("gloss")) {
            JSONArray l = new JSONArray();
            Matcher m = Pattern.compile("(?m)^(\\d+)\\. (.*)$").matcher(input);
            int lines = 0;
            while (m.find()) {
                lines++;
                JSONObject g = gloss(m.group(2));
                l.put(new JSONObject().put("i", Integer.parseInt(m.group(1))).put("t", g.getString("t")).put("c", g.getJSONArray("c")));
            }
            out = new JSONObject().put("l", l);
            cut = lines > truncateAbove;
        } else if (name.equals("gloss_notes")) {
            // Identificador de expressões: explica as partes que são expressões, no idioma pedido
            boolean pt = body.optString("instructions", "").contains("deeper explanation in Brazilian Portuguese");
            JSONArray l = new JSONArray();
            Matcher m = Pattern.compile("(?m)^(\\d+)\\. (.*)$").matcher(input);
            while (m.find()) {
                JSONObject g = gloss(m.group(2));
                JSONArray c = g.getJSONArray("c");
                JSONArray n = new JSONArray();
                for (int k = 0; k < c.length(); k++) {
                    JSONObject ch = c.getJSONObject(k);
                    if (ch.getInt("x") != 1) continue;
                    String w = ch.getString("e").replaceAll("[.,!?]+$", "");
                    String d = w.equalsIgnoreCase("take off")
                            ? (pt ? "Ir embora de um lugar, geralmente rápido. É informal e muito comum na fala." : "To leave a place, often quickly. It is informal and very common in speech.")
                            : (pt ? "Explicação em português de \"" + w + "\"." : "\"" + w + "\" explained in simple English.");
                    n.put(new JSONObject().put("w", w).put("d", d));
                }
                l.put(new JSONObject().put("i", Integer.parseInt(m.group(1))).put("t", g.getString("t")).put("c", c).put("n", n));
            }
            out = new JSONObject().put("l", l);
        } else if (name.equals("context")) {
            // Entender significado: a parte entre [[ e ]], no idioma pedido
            boolean pt = body.optString("instructions", "").contains("marked part, in Brazilian Portuguese");
            Matcher m = Pattern.compile("(?m)^Marked: (.*)$").matcher(input);
            String sel = m.find() ? m.group(1) : "";
            out = sel.equalsIgnoreCase("take off")
                    ? new JSONObject().put("s", sel).put("d", pt
                    ? "“Take off” é um phrasal verb: aqui quer dizer ir embora. Quando vir “take off” falando de uma pessoa, pense em sair de um lugar."
                    : "“Take off” is a phrasal verb: here it means to leave. When you see “take off” about a person, think of leaving a place.")
                    .put("ex", "We took off right after lunch.")
                    : new JSONObject().put("s", sel).put("d", pt ? "Explicação em português de “" + sel + "” nesta frase." : "“" + sel + "” explained in simple English.")
                    .put("ex", "An example with “" + sel + "”.");
        } else if (name.equals("meaning")) {
            Matcher em = Pattern.compile("(?m)Explain: (.*)$").matcher(input);
            JSONArray arr = new JSONArray();
            if (em.find()) {
                Matcher w = Pattern.compile("\\*\\*(.+?)\\*\\*").matcher(em.group(1));
                while (w.find()) {
                    String word = w.group(1);
                    arr.put(word.equalsIgnoreCase("take off")
                            ? new JSONObject().put("w", word).put("d", "To leave a place, often quickly. Here the speaker means they have to go now.")
                            .put("ex", "It's late, so I'm going to take off.")
                            : new JSONObject().put("w", word).put("d", "\"" + word + "\" explained in simple English for this sentence.")
                            .put("ex", "An example with \"" + word + "\"."));
                }
            }
            out = new JSONObject().put("m", arr);
        } else {
            return null;
        }
        String text = out.toString();
        if (cut) text = text.substring(0, text.length() / 2);
        int in = 60 + (int) Math.ceil((body.optString("instructions", "").length() + input.length()) / 4.0);
        JSONObject r = new JSONObject()
                .put("id", "resp_teste")
                .put("object", "response")
                .put("status", cut ? "incomplete" : "completed")
                .put("model", body.optString("model"))
                .put("output", new JSONArray().put(new JSONObject().put("type", "message").put("role", "assistant")
                        .put("content", new JSONArray().put(new JSONObject().put("type", "output_text").put("text", text)))))
                .put("usage", new JSONObject()
                        .put("input_tokens", in)
                        .put("input_tokens_details", new JSONObject().put("cached_tokens", 0))
                        .put("output_tokens", (int) Math.ceil(text.length() / 4.0))
                        .put("output_tokens_details", new JSONObject().put("reasoning_tokens", 0)));
        if (cut) r.put("incomplete_details", new JSONObject().put("reason", "max_output_tokens"));
        return r;
    }
}
