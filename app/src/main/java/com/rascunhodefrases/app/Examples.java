package com.rascunhodefrases.app;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gerador de exemplos de uso: as cores que a pessoa pode escolher, a quantidade de exemplos e o texto
 * de cada exemplo com a palavra/expressão marcada (o ChatGPT devolve a expressão entre [[ e ]]).
 * As mesmas regras do app de computador (desktop/renderer/lib/examples.mjs).
 */
public final class Examples {
    private Examples() {
    }

    /** {chave, nome, cor}: a primeira é a padrão (o azul do app). */
    public static final String[][] COLORS = {
            {"blue", "Azul", "#2557D6"},
            {"black", "Preto", "#16181D"},
            {"gray", "Cinza", "#5B6170"},
            {"green", "Verde", "#15803D"},
            {"orange", "Laranja", "#C2410C"},
            {"purple", "Roxo", "#7C3AED"},
            {"red", "Vermelho", "#B91C1C"},
    };

    public static String[] color(String key) {
        for (String[] c : COLORS) if (c[0].equals(key)) return c;
        return COLORS[0];
    }

    public static int colorInt(String key) {
        return android.graphics.Color.parseColor(color(key)[2]);
    }

    /** Destaque da expressão: "u" (sublinhado) ou "b" (negrito). */
    public static String mark(String v) {
        return "b".equals(v) ? "b" : "u";
    }

    public static final int MIN = 1, MAX = 20, DEFAULT = 5;
    /** Até quantos significados vêm quando não há definição. */
    public static final int SENSES = 6;
    public static final int TERM_MAX = 80, DEF_MAX = 300;

    public static int clampCount(int n) {
        return n > 0 ? Math.max(MIN, Math.min(MAX, n)) : DEFAULT;
    }

    /** Um pedaço do exemplo: m = é a palavra/expressão pedida. */
    public static final class Seg {
        public final String t;
        public final boolean m;

        Seg(String t, boolean m) {
            this.t = t;
            this.m = m;
        }
    }

    private static final Pattern MARK = Pattern.compile("\\[\\[(.+?)\\]\\]");

    private static void push(List<Seg> out, String t, boolean m) {
        t = t.replace("[[", "").replace("]]", "");
        if (t.isEmpty()) return;
        if (!out.isEmpty() && out.get(out.size() - 1).m == m) {
            Seg last = out.remove(out.size() - 1);
            out.add(new Seg(last.t + t, m));
        } else out.add(new Seg(t, m));
    }

    /** O exemplo em pedaços. Usa as marcas [[ ]]; se não vierem, procura o termo (sem diferenciar maiúsculas). */
    public static List<Seg> segments(String text, String term) {
        String s = AiPrompts.oneLine(text);
        List<Seg> out = new ArrayList<>();
        Matcher m = MARK.matcher(s);
        int at = 0;
        boolean any = false;
        while (m.find()) {
            push(out, s.substring(at, m.start()), false);
            push(out, m.group(1), true);
            any = true;
            at = m.end();
        }
        push(out, s.substring(at), false);
        if (any || out.isEmpty()) return out;
        String plain = out.get(0).t;
        String want = AiPrompts.oneLine(term).toLowerCase(Locale.ROOT);
        int i = want.isEmpty() ? -1 : plain.toLowerCase(Locale.ROOT).indexOf(want);
        if (i < 0) return out;
        List<Seg> got = new ArrayList<>();
        if (i > 0) got.add(new Seg(plain.substring(0, i), false));
        got.add(new Seg(plain.substring(i, i + want.length()), true));
        if (i + want.length() < plain.length()) got.add(new Seg(plain.substring(i + want.length()), false));
        return got;
    }

    /** O exemplo sem as marcas (para copiar). */
    public static String plain(String text) {
        StringBuilder b = new StringBuilder();
        for (Seg s : segments(text, "")) b.append(s.t);
        return b.toString();
    }

    /** "1 - " e o exemplo em itálico, na cor escolhida, com a expressão sublinhada ou em negrito. */
    public static CharSequence styled(int number, String text, String term, String mark, int color, int numberColor) {
        SpannableStringBuilder b = new SpannableStringBuilder();
        String num = number + " - ";
        b.append(num);
        b.setSpan(new ForegroundColorSpan(numberColor), 0, num.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int start = b.length();
        for (Seg s : segments(text, term)) {
            int a = b.length();
            b.append(s.t);
            if (s.m) {
                Object span = "b".equals(mark(mark)) ? new StyleSpan(Typeface.BOLD_ITALIC) : new UnderlineSpan();
                b.setSpan(span, a, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        b.setSpan(new StyleSpan(Typeface.ITALIC), start, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new ForegroundColorSpan(color), start, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return b;
    }

    /** Por que os exemplos não foram gerados, em português (a nota do ChatGPT, em inglês, vem embaixo). */
    public static String problem(String why, String term) {
        String t = "“" + AiPrompts.oneLine(term) + "”";
        if ("wrong_definition".equals(why)) return "Essa definição não está certa para " + t + ". Os exemplos não foram gerados, para você não aprender errado.";
        if ("not_english".equals(why)) return "Escreva em inglês: a palavra ou expressão e a definição precisam estar em inglês.";
        return t + " não parece uma palavra, expressão ou phrasal verb do inglês. Confira como está escrito.";
    }

    /** Um significado e os exemplos dele (com as marcas [[ ]]). */
    public static final class Sense {
        public final String d;
        public final List<String> ex;

        Sense(String d, List<String> ex) {
            this.d = d;
            this.ex = Collections.unmodifiableList(ex);
        }
    }

    /** Os exemplos ou, quando o ChatGPT recusou, o porquê (why), a nota em inglês e a mensagem em português. */
    public static final class Result {
        public final boolean ok;
        public final String why, note, error;
        public final List<Sense> senses;

        Result(boolean ok, String why, String note, String error, List<Sense> senses) {
            this.ok = ok;
            this.why = why;
            this.note = note;
            this.error = error;
            this.senses = Collections.unmodifiableList(senses);
        }
    }

    /** A resposta já limpa: corta em n exemplos por significado (e em 1 significado quando há definição). */
    static Result parse(JSONObject o, int n, boolean hasDef, String term) {
        if (o == null || !o.optBoolean("ok", false)) {
            String why = o == null ? "" : o.optString("why", "");
            if (!"unknown_term".equals(why) && !"not_english".equals(why) && !"wrong_definition".equals(why)) why = "unknown_term";
            String note = o == null ? "" : AiPrompts.oneLine(o.optString("note", ""));
            if (note.length() > 400) note = note.substring(0, 400);
            return new Result(false, why, note, problem(why, term), new ArrayList<>());
        }
        int want = clampCount(n);
        List<Sense> senses = new ArrayList<>();
        JSONArray list = o.optJSONArray("senses");
        int max = hasDef ? 1 : SENSES;
        for (int i = 0; list != null && i < list.length() && i < max; i++) {
            JSONObject s = list.optJSONObject(i);
            if (s == null) continue;
            String d = AiPrompts.oneLine(s.optString("d", ""));
            if (d.length() > 200) d = d.substring(0, 200);
            List<String> ex = new ArrayList<>();
            JSONArray a = s.optJSONArray("ex");
            for (int k = 0; a != null && k < a.length() && ex.size() < want; k++) {
                String e = AiPrompts.oneLine(a.optString(k, ""));
                if (!plain(e).trim().isEmpty()) ex.add(e);
            }
            if (!ex.isEmpty()) senses.add(new Sense(d, ex));
        }
        return new Result(true, "none", "", "", senses);
    }
}
