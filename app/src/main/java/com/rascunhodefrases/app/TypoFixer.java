package com.rascunhodefrases.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Pede ao ChatGPT (gpt-6-luna, pela API da OpenAI) para corrigir só os erros de digitação de uma frase
 * em inglês. As instruções estão em {@link Gpt}, as mesmas do app de computador.
 */
public final class TypoFixer {
    private TypoFixer() {
    }

    public static final String MODEL = OpenAi.MODEL;

    public static final class Fix {
        public final String original;
        public final String fixed;
        public final String kind;

        Fix(String original, String fixed, String kind) {
            this.original = original;
            this.fixed = fixed;
            this.kind = kind;
        }
    }

    public static final class Result {
        public final String corrected;
        public final List<Fix> fixes;

        Result(String corrected, List<Fix> fixes) {
            this.corrected = corrected;
            this.fixes = fixes;
        }
    }

    public static final class ReviewException extends Exception {
        public final boolean keyProblem;

        ReviewException(String message, boolean keyProblem) {
            super(message);
            this.keyProblem = keyProblem;
        }
    }

    /** Roda em segundo plano (faz chamada de rede). Os tokens gastos vão para o consumo. */
    public static Result review(String apiKey, String phrase, OpenAi.UsageListener usage) throws ReviewException {
        try {
            return parse(Gpt.review(apiKey, phrase, usage), phrase);
        } catch (OpenAi.AiException e) {
            throw new ReviewException(e.getMessage(), e.keyProblem);
        } catch (RuntimeException e) {
            throw new ReviewException("Não deu para revisar agora (" + e.getClass().getSimpleName() + ").", false);
        }
    }

    static Result parse(String json, String phrase) throws ReviewException {
        try {
            return parse(new JSONObject(json.trim()), phrase);
        } catch (Exception e) {
            throw new ReviewException("A resposta da IA veio num formato inesperado. Tente de novo.", false);
        }
    }

    static Result parse(JSONObject o, String phrase) {
        String corrected = o.optString("corrected", phrase);
        if (corrected.trim().isEmpty()) corrected = phrase;
        List<Fix> fixes = new ArrayList<>();
        JSONArray arr = o.optJSONArray("changes");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject c = arr.optJSONObject(i);
                if (c == null) continue;
                fixes.add(new Fix(c.optString("original"), c.optString("fixed"), c.optString("kind", "other")));
            }
        }
        return new Result(corrected, fixes);
    }
}
