package com.rascunhodefrases.app;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Pedidos prontos para mandar uma frase ao ChatGPT, ao Claude ou ao Gemini: revisar a gramática e a
 * pontuação, ou explicar o significado da expressão em negrito. Em inglês, pedindo resposta em inglês.
 * Os mesmos textos do app de computador (desktop/renderer/lib/prompts.mjs): os testes dos dois conferem
 * a mesma frase de exemplo.
 */
public final class AiPrompts {
    private AiPrompts() {
    }

    /** Onde abrir o pedido: o app (se estiver instalado) ou o site. */
    public static final class Target {
        public final String id, name, pkg;
        private final String web;
        /** O site aceita o pedido no endereço (?q=). O Gemini não: o pedido fica copiado para colar. */
        public final boolean prefills;

        Target(String id, String name, String pkg, String web, boolean prefills) {
            this.id = id;
            this.name = name;
            this.pkg = pkg;
            this.web = web;
            this.prefills = prefills;
        }

        public String webUrl(String prompt) {
            return prefills ? web + Uri.encode(prompt) : web;
        }
    }

    public static final Target[] TARGETS = {
            new Target("chatgpt", "ChatGPT", "com.openai.chatgpt", "https://chatgpt.com/?q=", true),
            new Target("claude", "Claude", "com.anthropic.claude", "https://claude.ai/new?q=", true),
            new Target("gemini", "Gemini", "com.google.android.apps.bard", "https://gemini.google.com/app", false),
    };

    // ---------- Texto e negrito da frase (formato do SpanCodec) ----------

    private static final class Rich {
        final String text;
        final boolean[] bold;
        /** Negrito ou sublinhado: o que a tradução e o meaning do ChatGPT destacam. */
        final boolean[] marked;

        Rich(String json) {
            String t = "";
            boolean[] b = new boolean[0], m = new boolean[0];
            try {
                JSONObject o = new JSONObject(json == null ? "" : json);
                t = o.optString("t", "");
                b = new boolean[t.length()];
                m = new boolean[t.length()];
                JSONArray arr = o.optJSONArray("s");
                for (int i = 0; arr != null && i < arr.length(); i++) {
                    JSONArray e = arr.optJSONArray(i);
                    if (e == null || e.length() < 3) continue;
                    String kind = e.optString(0);
                    boolean isBold = "b".equals(kind) || "bi".equals(kind);
                    if (!isBold && !"u".equals(kind)) continue;
                    int a = Math.max(0, Math.min(t.length(), e.optInt(1)));
                    int z = Math.max(0, Math.min(t.length(), e.optInt(2)));
                    for (int k = a; k < z; k++) {
                        if (isBold) b[k] = true;
                        m[k] = true;
                    }
                }
            } catch (JSONException ex) {
                t = json == null ? "" : json;
                b = new boolean[t.length()];
                m = new boolean[t.length()];
            }
            text = t;
            bold = b;
            marked = m;
        }
    }

    /** O texto da frase, sem formatação. */
    public static String plainText(String json) {
        return new Rich(json).text;
    }

    /**
     * Espaço, tabulação, quebra de linha ou espaço especial: os mesmos que o \\s do JavaScript, para o
     * texto sair igual ao do app de computador. Sem expressão regular: o Android não aceita (?U).
     */
    public static boolean isSpace(char c) {
        return c == ' ' || (c >= '\t' && c <= '\r') || c == '\u00A0' || c == '\u1680' || (c >= '\u2000' && c <= '\u200A')
                || c == '\u2028' || c == '\u2029' || c == '\u202F' || c == '\u205F' || c == '\u3000' || c == '\uFEFF';
    }

    /** Junta espaços e quebras de linha num espaço só, sem espaços nas pontas. */
    public static String oneLine(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length());
        boolean pending = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (isSpace(c)) {
                pending = out.length() > 0;
                continue;
            }
            if (pending) out.append(' ');
            pending = false;
            out.append(c);
        }
        return out.toString();
    }

    /** Trechos em negrito da frase, na ordem, sem espaços nas pontas. */
    public static List<String> boldParts(String json) {
        Rich r = new Rich(json);
        return partsBy(r.text, r.bold);
    }

    /** Trechos em negrito ou sublinhados (o que o meaning explica). */
    public static List<String> highlightParts(String json) {
        Rich r = new Rich(json);
        return partsBy(r.text, r.marked);
    }

    private static List<String> partsBy(String text, boolean[] on) {
        List<String> out = new ArrayList<>();
        int k = 0, n = text.length();
        while (k < n) {
            if (!on[k]) {
                k++;
                continue;
            }
            int j = k;
            while (j < n && on[j]) j++;
            String part = oneLine(text.substring(k, j));
            if (!part.isEmpty()) out.add(part);
            k = j;
        }
        return out;
    }

    public static boolean hasBold(String json) {
        return !boldParts(json).isEmpty();
    }

    /** A frase numa linha, com o negrito como **palavra**. */
    public static String withBoldMarks(String json) {
        Rich r = new Rich(json);
        return withMarks(r.text, r.bold);
    }

    /** A frase numa linha, com o negrito e o sublinhado como **palavra** (para o ChatGPT pela API). */
    public static String withHighlightMarks(String json) {
        Rich r = new Rich(json);
        return withMarks(r.text, r.marked);
    }

    private static String withMarks(String text, boolean[] on) {
        StringBuilder out = new StringBuilder();
        int k = 0, n = text.length();
        while (k < n) {
            boolean b = on[k];
            int j = k;
            while (j < n && on[j] == b) j++;
            String piece = text.substring(k, j);
            if (!b) {
                out.append(piece);
            } else {
                int s = 0, e = piece.length();
                while (s < e && isSpace(piece.charAt(s))) s++;
                while (e > s && isSpace(piece.charAt(e - 1))) e--;
                if (s == e) out.append(piece);
                else out.append(piece, 0, s).append("**").append(oneLine(piece.substring(s, e))).append("**").append(piece.substring(e));
            }
            k = j;
        }
        return oneLine(out.toString());
    }

    private static String quoteList(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(i == parts.size() - 1 ? " and " : ", ");
            sb.append('"').append(parts.get(i)).append('"');
        }
        return sb.toString();
    }

    /** Revisar gramática, ortografia e pontuação. */
    public static String reviewPrompt(String json) {
        return "Please proofread this English sentence. Correct any grammar, spelling and punctuation mistakes, if there are any, keeping my original meaning and wording as much as possible.\n"
                + "\n"
                + "Sentence: \"" + oneLine(new Rich(json).text) + "\"\n"
                + "\n"
                + "Reply only in English, in this format:\n"
                + "Corrected sentence: (the corrected sentence, or the same sentence if it is already correct)\n"
                + "Changes: (each change with a short explanation of why it was needed, or \"No mistakes found.\")";
    }

    /** Significado da expressão em negrito no contexto da frase (e correção, se estiver errada ou incompleta). */
    public static String meaningPrompt(String json) {
        List<String> parts = boldParts(json);
        boolean many = parts.size() > 1;
        String expr = many ? "expressions" : "expression";
        String each = many ? "each bold expression" : "the bold expression";
        String it = many ? "each one" : "it";
        return "I am learning English. In the sentence below, I marked in bold the " + expr + " I want to understand: " + quoteList(parts) + ".\n"
                + "\n"
                + "Sentence: \"" + withBoldMarks(json) + "\"\n"
                + "\n"
                + "Please:\n"
                + "1. Check whether " + each + " is correct and complete as used in this sentence. If it is wrong or incomplete (for example, a missing word or particle, or the wrong preposition), correct it and show the full " + expr + " and the corrected sentence.\n"
                + "2. Explain what " + (many ? "each one means" : "it means") + " in this context, in simple English.\n"
                + "3. Give 2 more example sentences using " + it + " with the same meaning.\n"
                + "\n"
                + "Reply only in English.";
    }
}
