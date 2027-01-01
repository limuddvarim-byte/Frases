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
    /** Corta a resposta da tradução. */
    volatile boolean truncate = false;
    /** O que as conferências respondem (null = está tudo certo). */
    volatile JSONObject glossCheck, contextCheck;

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

    /** Uma conferência (o segundo pedido, que relê a resposta do primeiro). */
    static boolean isCheck(Call c) {
        JSONObject text = c.body == null ? null : c.body.optJSONObject("text");
        return text != null && text.optJSONObject("format") != null && text.optJSONObject("format").optString("name").endsWith("_check");
    }

    /** O último pedido, sem contar as conferências. */
    synchronized Call last() {
        for (int i = calls.size() - 1; i >= 0; i--) if (!isCheck(calls.get(i))) return calls.get(i);
        return null;
    }

    /** Os textos enviados nas conferências. */
    synchronized List<String> checks() {
        List<String> out = new ArrayList<>();
        for (Call c : calls) if (isCheck(c)) out.add(c.body.optString("input"));
        return out;
    }

    /** A primeira linha mandada para a tradução linha a linha ("1. ..."). */
    static String translatedLine(JSONObject body) {
        Matcher m = Pattern.compile("(?m)^1\\. (.*)$").matcher(body == null ? "" : body.optString("input", ""));
        return m.find() ? m.group(1) : null;
    }

    /** Quantos pedidos, sem contar as conferências. */
    synchronized int count(String path) {
        int n = 0;
        for (Call c : calls) if (c.path.equals(path) && !isCheck(c)) n++;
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

    /** "Como entender": pares de parte e explicação. */
    private static JSONArray notes(String... wd) throws JSONException {
        JSONArray a = new JSONArray();
        for (int i = 0; i < wd.length; i += 2) a.put(new JSONObject().put("w", wd[i]).put("d", wd[i + 1]));
        return a;
    }

    /**
     * A tradução de uma linha: os blocos pela estrutura (o português de cada um é um pedaço da frase
     * natural), a frase natural e o "como entender": {t, c, n}.
     */
    private static JSONObject line(String t, JSONArray n, JSONObject... c) throws JSONException {
        JSONArray a = new JSONArray();
        for (JSONObject k : c) a.put(k);
        return new JSONObject().put("t", t).put("c", a).put("n", n);
    }

    /** A outra tradução de "take off" (o pedido de outra tradução possível). */
    private static JSONObject other(JSONObject g) throws JSONException {
        JSONArray c = g.getJSONArray("c");
        for (int i = 0; i < c.length(); i++) {
            JSONObject b = c.getJSONObject(i);
            b.put("p", b.getString("p").replace("ir embora", "dar o fora"));
        }
        return g.put("t", g.getString("t").replace("ir embora", "dar o fora"));
    }

    private static JSONObject gloss(String line) throws JSONException {
        String low = line.toLowerCase(Locale.ROOT);
        if (low.equals("i don't know what you're talking about.")) {
            return line("Não sei do que você está falando.",
                    notes("don't", "“do” + “not”; o “do” só ajuda a negar e não se traduz.",
                            "talking about", "“talk about” é falar sobre algo; o “about” vira o “do” de “do que”."),
                    chunk("I don't know", "Não sei", 0), chunk("what", "do que", 0), chunk("you're talking about.", "você está falando.", 0));
        }
        if (low.equals("i gotta **take off** now, see ya!")) {
            return line("Tenho que ir embora agora, até mais!",
                    notes("gotta", "jeito falado de “got to”: ter que.",
                            "take off", "“take” (pegar) + “off” (para fora); juntas, falando de uma pessoa, querem dizer ir embora."),
                    chunk("I gotta", "Tenho que", 0), chunk("take off", "ir embora", 1), chunk("now,", "agora,", 0), chunk("see ya!", "até mais!", 1));
        }
        if (low.equals("it's not **rocket science**, you know.")) {
            return line("Não é nenhum bicho de sete cabeças, sabe?",
                    notes("rocket science", "ao pé da letra, “ciência de foguetes”; quer dizer algo muito difícil. “Not rocket science” = não é difícil."),
                    chunk("It's not", "Não é", 0), chunk("rocket science,", "nenhum bicho de sete cabeças,", 1), chunk("you know.", "sabe.", 1));
        }
        if (low.equals("she has a red car.")) {
            return line("Ela tem um carro vermelho.", notes(), chunk("She has", "Ela tem", 0), chunk("a red car.", "um carro vermelho.", 0));
        }
        if (low.equals("ask not whence the thunder comes.")) {
            return line("Não pergunte de onde vem o trovão.",
                    notes("Ask not", "jeito antigo e poético de dizer “Don't ask” (não pergunte).",
                            "whence", "palavra antiga para “de onde”; hoje se diz “where ... from”."),
                    chunk("Ask not", "Não pergunte", 0), chunk("whence", "de onde", 0), chunk("the thunder", "o trovão", 0), chunk("comes.", "vem.", 0));
        }
        // Exemplos do gerador (o ícone de tradução de cada exemplo)
        if (low.equals("the dog barked, so i **backed away**.")) {
            return line("O cachorro latiu, então eu me afastei.",
                    notes("backed away", "“back” (para trás) + “away” (para longe); juntas querem dizer se afastar, dar uns passos para trás."),
                    chunk("The dog barked,", "O cachorro latiu,", 0), chunk("so I", "então eu", 0), chunk("backed away.", "me afastei.", 1));
        }
        if (low.equals("he **backed away** from the snake.")) {
            return line("Ele se afastou da cobra.", notes("backed away", "“back” + “away”: se afastar de algo, andando para trás."),
                    chunk("He", "Ele", 0), chunk("backed away", "se afastou", 1), chunk("from the snake.", "da cobra.", 0));
        }
        if (low.equals("does she know you?")) {
            return line("Ela conhece você?", notes("Does", "só mostra que a frase é uma pergunta; não tem tradução."),
                    chunk("Does she know", "Ela conhece", 0), chunk("you?", "você?", 0));
        }
        String[] words = line.replace("**", "").trim().split("\\s+");
        JSONArray out = new JSONArray();
        StringBuilder t = new StringBuilder();
        for (String e : words) {
            out.put(chunk(e, e.toLowerCase(Locale.ROOT), 0));
            t.append(t.length() > 0 ? " " : "").append(e.toLowerCase(Locale.ROOT));
        }
        return new JSONObject().put("t", t.toString()).put("c", out).put("n", new JSONArray());
    }

    // Gerador de exemplos de uso: alguns termos com exemplos de verdade (para as capturas de tela)
    private static JSONObject sense(String d, String... ex) throws JSONException {
        return new JSONObject().put("d", d).put("ex", new JSONArray(java.util.Arrays.asList(ex)));
    }

    private static JSONArray knownExamples(String t) throws JSONException {
        switch (t) {
            case "back away":
                return new JSONArray().put(sense("To move backward from something, often because you are afraid.",
                        "The dog barked, so I [[backed away]].",
                        "He [[backed away]] from the snake.",
                        "When the stranger shouted, Mia [[backed away]] slowly.",
                        "The horse kicked at the fence, and the children [[backed away]] in fear.",
                        "As the flames spread across the kitchen, everyone [[backed away]] from the doorway and called for help."));
            case "pick":
                return new JSONArray()
                        .put(sense("To choose someone or something from a group.", "You can [[pick]] any seat you like.", "Maya [[picked]] the blue jacket because it matched her shoes.", "We need to [[pick]] a date for the trip, so check your calendar and tell me what works."))
                        .put(sense("To take or remove something with your fingers.", "He [[picked]] a flower.", "She [[picked]] the loose thread from her sweater before leaving.", "I [[picked]] the splinter out of my finger with tweezers, then cleaned the tiny cut."))
                        .put(sense("To harvest fruit or crops by hand.", "We [[picked]] apples at the farm.", "They [[pick]] strawberries every summer.", "The farm lets visitors [[pick]] their own berries, then pay for what they take home."));
            case "keep on":
                // Sem as marcas [[ ]]: o app procura o termo no exemplo
                return new JSONArray().put(sense("To continue doing something.", "Please keep on talking.", "He kept on working after dinner.", "Keep on trying, friend."));
            default:
                return null;
        }
    }

    private static JSONObject examples(String input) throws JSONException {
        Matcher tm = Pattern.compile("(?m)^Term: (.*)$").matcher(input);
        Matcher dm = Pattern.compile("(?m)^Definition: (.*)$").matcher(input);
        Matcher nm = Pattern.compile("(?m)^Examples per meaning: (\\d+)$").matcher(input);
        String term = tm.find() ? tm.group(1) : "";
        String def = dm.find() ? dm.group(1) : "(none)";
        int n = nm.find() ? Integer.parseInt(nm.group(1)) : 3;
        String t = term.toLowerCase(Locale.ROOT);
        if (t.equals("blorfing") || t.equals("pegar")) {
            return no(t.equals("pegar") ? "not_english" : "unknown_term", t.equals("pegar")
                    ? "“Pegar” is a Portuguese word, not an English term." : "“Blorfing” is not a recognized English word or expression.");
        }
        if (!def.equals("(none)") && Pattern.compile("[áéíóúãõç]|\\b(se|de|com|para|algo)\\b", Pattern.CASE_INSENSITIVE).matcher(def).find()) {
            return no("not_english", "The definition is in Portuguese; please write it in English.");
        }
        if (t.equals("pick") && (def.contains("cook") || def.contains("oven"))) {
            return no("wrong_definition", "“Pick” means to choose or select, not to cook food in an oven.");
        }
        JSONArray known = knownExamples(t);
        if (known == null) known = new JSONArray().put(sense("A meaning of “" + term + "”."));
        JSONArray senses = new JSONArray();
        for (int i = 0; i < known.length(); i++) {
            JSONObject s = known.getJSONObject(i);
            JSONArray ex = s.getJSONArray("ex");
            JSONArray out = new JSONArray();
            // Um exemplo a mais do que o pedido: o app corta
            for (int k = 0; k < n + 1; k++) out.put(k < ex.length() ? ex.getString(k) : "Example " + (k + 1) + " with [[" + term + "]].");
            senses.put(new JSONObject().put("c", t.contains(" ") ? "phrasal verb" : "verb").put("d", def.equals("(none)") ? s.getString("d") : def)
                    .put("p", t.equals("pick") ? "/pɪk/" : t.equals("back away") ? "/ˌbæk əˈweɪ/" : "[tɜrm]")
                    .put("u", def.equals("(none)") ? "How people use “" + term + "”." : "").put("ex", out));
            if (!def.equals("(none)")) break;
        }
        return new JSONObject().put("ok", true).put("why", "none").put("note", "").put("senses", senses);
    }

    private static JSONObject no(String why, String note) throws JSONException {
        return new JSONObject().put("ok", false).put("why", why).put("note", note).put("senses", new JSONArray());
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
            while (m.find()) {
                JSONObject g = gloss(m.group(2));
                // "Line N again": outra tradução possível (Refazer numa frase já traduzida)
                if (input.contains("Line " + m.group(1) + " again")) g = other(g);
                l.put(new JSONObject().put("i", Integer.parseInt(m.group(1))).put("t", g.getString("t")).put("c", g.getJSONArray("c")).put("n", g.getJSONArray("n")));
            }
            out = new JSONObject().put("l", l);
            cut = truncate;
        } else if (name.equals("gloss_check")) {
            // A conferência do sentido: nada a corrigir, a não ser o que o teste pedir
            out = glossCheck != null ? glossCheck : new JSONObject().put("ok", true).put("why", "").put("fix", new JSONArray());
        } else if (name.equals("define")) {
            // Definição em inglês: um item para cada palavra
            Matcher l = Pattern.compile("(?m)^Line: (.*)$").matcher(input);
            String line = l.find() ? l.group(1).replace("**", "") : "";
            JSONArray n = new JSONArray();
            Matcher w = Pattern.compile("[\\p{L}\\p{N}'’]+").matcher(line);
            while (w.find()) n.put(new JSONObject().put("w", w.group()).put("d", "Definition of " + w.group() + "."));
            out = new JSONObject().put("s", "").put("m", "Easier: " + line).put("n", n);
        } else if (name.equals("parts")) {
            // Estrutura em partes: "take off" é uma parte só; o resto, palavra por palavra
            Matcher l = Pattern.compile("(?m)^Line: (.*)$").matcher(input);
            Matcher w = Pattern.compile("take off|[\\p{L}\\p{N}'’]+").matcher(l.find() ? l.group(1).replace("**", "") : "");
            JSONArray n = new JSONArray();
            while (w.find()) n.put(new JSONObject().put("w", w.group()).put("k", w.group().equals("take off") ? "phrasal verb" : "word").put("d", "About " + w.group() + "."));
            out = new JSONObject().put("s", "").put("n", n);
        } else if (name.equals("define_check") || name.equals("parts_check")) {
            out = new JSONObject().put("ok", true).put("why", "").put("fix", new JSONArray());
        } else if (name.equals("grammar")) {
            Matcher m = Pattern.compile("(?m)^Marked: (.*)$").matcher(input);
            out = new JSONObject().put("m", "").put("f", m.find() ? m.group(1) : "").put("g", "phrasal verb").put("u", "verb + particle")
                    .put("d", "“Off” completes the verb.").put("ex", "We took off early.");
        } else if (name.equals("context_check") || name.equals("grammar_check")) {
            Matcher m = Pattern.compile("(?m)^Answer to check: (.*)$").matcher(input);
            out = m.find() ? new JSONObject(m.group(1)).put("m", "").put("ok", true) : new JSONObject();
            if (contextCheck != null) out = contextCheck;
        } else if (name.equals("context")) {
            // Entender significado: a parte entre [[ e ]]; em português vem a tradução, em inglês não
            boolean pt = body.optString("instructions", "").contains("the explanation, in Brazilian Portuguese");
            Matcher m = Pattern.compile("(?m)^Marked: (.*)$").matcher(input);
            String sel = m.find() ? m.group(1) : "";
            String low = sel.toLowerCase(Locale.ROOT);
            // "take" e "gott" são só um pedaço: a resposta traz a estrutura inteira
            String f = low.equals("take") ? "take off" : low.equals("gott") ? "gotta" : sel;
            if (f.equalsIgnoreCase("take off")) {
                out = new JSONObject().put("m", "").put("f", f).put("tr", "ir embora").put("d", pt
                        ? (low.equals("take") ? "“Take” faz parte de “take off”, um" : "“Take off” é um")
                        + " phrasal verb: aqui quer dizer ir embora. Quando vir “take off” falando de uma pessoa, pense em sair de um lugar."
                        : (low.equals("take") ? "“Take” is part of “take off”, a" : "“Take off” is a")
                        + " phrasal verb: here it means to leave. When you see “take off” about a person, think of leaving a place.")
                        .put("ex", "We took off right after lunch.");
            } else if (f.equals("gotta")) {
                out = new JSONObject().put("m", "").put("f", f).put("tr", "tenho que").put("d", pt
                        ? "“Gott” é o começo de “gotta”, o jeito falado de “got to”: quer dizer “ter que”. Quando vir “gotta” antes de um verbo, pense em obrigação."
                        : "“Gott” is the start of “gotta”, the spoken form of “got to”: it means “have to”. When you see “gotta” before a verb, think of something you must do.")
                        .put("ex", "I gotta go now.");
            } else {
                out = new JSONObject().put("m", "").put("f", f).put("tr", "tradução de “" + sel + "”")
                        .put("d", pt ? "Explicação em português de “" + sel + "” nesta frase." : "“" + sel + "” explained in simple English.")
                        .put("ex", "An example with “" + sel + "”.");
            }
            // O formato em inglês não tem tradução
            if (!pt) out.remove("tr");
        } else if (name.equals("examples_check")) {
            // A conferência das definições: nada a corrigir
            out = new JSONObject().put("fix", new JSONArray()).put("ex", new JSONArray());
        } else if (name.equals("examples")) {
            out = examples(input);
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
