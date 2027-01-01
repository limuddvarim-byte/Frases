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
 * Gerador de exemplos de uso: as cores que a pessoa pode escolher (prontas ou na paleta), a quantidade de exemplos e o texto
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

    /**
     * A paleta de cores: 12 tons (colunas), do mais claro ao mais escuro (linhas). Qualquer outra cor
     * também vale (guardada como "#rrggbb"). A mesma do app de computador.
     */
    public static final String[][] PALETTE = {
            {"#ef4444", "#f97316", "#f59e0b", "#22c55e", "#14b8a6", "#06b6d4", "#0ea5e9", "#3b82f6", "#6366f1", "#8b5cf6", "#ec4899", "#6b7280"},
            {"#dc2626", "#ea580c", "#d97706", "#16a34a", "#0d9488", "#0891b2", "#0284c7", "#2563eb", "#4f46e5", "#7c3aed", "#db2777", "#4b5563"},
            {"#b91c1c", "#c2410c", "#b45309", "#15803d", "#0f766e", "#0e7490", "#0369a1", "#1d4ed8", "#4338ca", "#6d28d9", "#be185d", "#374151"},
            {"#991b1b", "#9a3412", "#92400e", "#166534", "#115e59", "#155e75", "#075985", "#1e40af", "#3730a3", "#5b21b6", "#9d174d", "#1f2937"},
            {"#7f1d1d", "#7c2d12", "#78350f", "#14532d", "#134e4a", "#164e63", "#0c4a6e", "#1e3a8a", "#312e81", "#4c1d95", "#831843", "#111827"},
    };

    private static final Pattern HEX = Pattern.compile("^#?([0-9a-fA-F]{6})$");

    /** "#rrggbb" em minúsculas, ou "" se não for uma cor. */
    public static String hex(String v) {
        if (v == null) return "";
        Matcher m = HEX.matcher(v.trim());
        return m.matches() ? "#" + m.group(1).toLowerCase(Locale.ROOT) : "";
    }

    /** {chave, nome, cor} de uma cor pronta ou de uma cor da paleta ("custom"). */
    public static String[] color(String key) {
        String h = hex(key);
        if (!h.isEmpty()) {
            for (String[] c : COLORS) if (c[2].equalsIgnoreCase(h)) return c;
            return new String[]{"custom", "Personalizada · " + h.toUpperCase(Locale.ROOT), h};
        }
        for (String[] c : COLORS) if (c[0].equals(key)) return c;
        return COLORS[0];
    }

    /** O que fica guardado: a chave de uma cor pronta ou "#rrggbb". */
    public static String colorValue(String key) {
        String[] c = color(key);
        return "custom".equals(c[0]) ? c[2] : c[0];
    }

    public static int colorInt(String key) {
        return android.graphics.Color.parseColor(color(key)[2]);
    }

    /** A cor dos exemplos como aparece no tema de agora. */
    static int shownColor(String key) {
        return Night.fg(colorInt(key));
    }

    /** Contraste da cor com o fundo branco (1 a 21). Abaixo de 3, o texto fica difícil de ler. */
    public static double contrastOnWhite(int color) {
        double l = 0.2126 * lin((color >> 16) & 0xff) + 0.7152 * lin((color >> 8) & 0xff) + 0.0722 * lin(color & 0xff);
        return 1.05 / (l + 0.05);
    }

    static double lin(int v) {
        double c = v / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    public static boolean tooLight(int color) {
        return contrastOnWhite(color) < 3;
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

    /** O exemplo sem número, em itálico, na cor escolhida e com a expressão destacada (em cima da tradução). */
    public static CharSequence styledText(String text, String term, String mark, int color) {
        SpannableStringBuilder b = new SpannableStringBuilder();
        for (Seg s : segments(text, term)) {
            int a = b.length();
            b.append(s.t);
            if (s.m) {
                Object span = "b".equals(mark(mark)) ? new StyleSpan(Typeface.BOLD_ITALIC) : new UnderlineSpan();
                b.setSpan(span, a, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        b.setSpan(new StyleSpan(Typeface.ITALIC), 0, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new ForegroundColorSpan(color), 0, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return b;
    }

    /** O exemplo do jeito que vai para a tradução linha a linha: a expressão entre ** (a parte para entender). */
    public static String forTranslation(String text, String term) {
        StringBuilder b = new StringBuilder();
        for (Seg s : segments(text, term)) b.append(s.m ? "**" + s.t + "**" : s.t);
        return b.toString();
    }

    /** Por que os exemplos não foram gerados, em português (a nota do ChatGPT, em inglês, vem embaixo). */
    public static String problem(String why, String term) {
        String t = "“" + AiPrompts.oneLine(term) + "”";
        if ("wrong_definition".equals(why)) return "Essa definição não está certa para " + t + ". Os exemplos não foram gerados, para você não aprender errado.";
        if ("not_english".equals(why)) return "Escreva em inglês: a palavra ou expressão e a definição precisam estar em inglês.";
        return t + " não parece uma palavra, expressão ou phrasal verb do inglês. Confira como está escrito.";
    }

    /** Um significado: o que o termo é (c: "adjective"), a definição, a pronúncia (p), como usar (só quando a definição é do ChatGPT) e os exemplos (com as marcas [[ ]]). */
    public static final class Sense {
        public final String c, d, p, u;
        public final List<String> ex;

        Sense(String c, String d, String p, String u, List<String> ex) {
            this.c = c;
            this.d = d;
            this.p = p;
            this.u = u;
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

        /** A mesma resposta com outros significados (os conferidos). */
        Result with(List<Sense> s) {
            return new Result(ok, why, note, error, s);
        }
    }

    /** A transcrição fonética, sempre entre barras ("" quando não veio). */
    static String ipa(JSONObject o) {
        String t = AiPrompts.oneLine((o.isNull("p") ? "" : o.optString("p", "")).replaceAll("[/\\[\\]]", " "));
        if (t.length() > 120) t = t.substring(0, 120);
        return t.isEmpty() ? "" : "/" + t + "/";
    }

    /** O que o termo é naquele significado: "adjective", "phrasal verb"... ("" quando não veio). */
    private static String wordClass(JSONObject o) {
        String t = AiPrompts.oneLine((o.isNull("c") ? "" : o.optString("c", "")).replaceAll("[()\\[\\]/.\"]", " "));
        return (t.length() > 40 ? t.substring(0, 40) : t).trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static String field(JSONObject o, String k, int max) {
        String v = o.isNull(k) ? "" : AiPrompts.oneLine(o.optString(k, ""));
        return v.length() > max ? v.substring(0, max) : v;
    }

    /**
     * Os significados depois da conferência: troca a classe, a definição, a pronúncia, o uso e os exemplos errados (k e n contam a
     * partir de 1) e tira o significado que o termo não tem (menos quando não sobraria nenhum).
     */
    static List<Sense> fixSenses(List<Sense> senses, JSONObject check) {
        List<Sense> out = new ArrayList<>(senses);
        java.util.Set<Integer> drop = new java.util.HashSet<>();
        JSONArray fix = check == null ? null : check.optJSONArray("fix");
        for (int i = 0; fix != null && i < fix.length(); i++) {
            JSONObject f = fix.optJSONObject(i);
            int k = f == null ? -1 : f.optInt("k", 0) - 1;
            if (k < 0 || k >= out.size()) continue;
            if (f.optBoolean("drop", false)) drop.add(k);
            Sense s = out.get(k);
            String c = wordClass(f), d = field(f, "d", 400), p = ipa(f), u = field(f, "u", 500);
            out.set(k, new Sense(c.isEmpty() ? s.c : c, d.isEmpty() ? s.d : d, p.isEmpty() ? s.p : p, u.isEmpty() ? s.u : u, s.ex));
        }
        JSONArray bad = check == null ? null : check.optJSONArray("ex");
        for (int i = 0; bad != null && i < bad.length(); i++) {
            JSONObject f = bad.optJSONObject(i);
            int k = f == null ? -1 : f.optInt("k", 0) - 1, n = f == null ? -1 : f.optInt("n", 0) - 1;
            if (k < 0 || k >= out.size() || n < 0 || n >= out.get(k).ex.size()) continue;
            String e = AiPrompts.oneLine(f.optString("s", ""));
            if (plain(e).trim().isEmpty()) continue;
            Sense s = out.get(k);
            List<String> ex = new ArrayList<>(s.ex);
            ex.set(n, e);
            out.set(k, new Sense(s.c, s.d, s.p, s.u, ex));
        }
        List<Sense> kept = new ArrayList<>();
        for (int k = 0; k < out.size(); k++) if (!drop.contains(k)) kept.add(out.get(k));
        return kept.isEmpty() ? out : kept;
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
            String d = field(s, "d", 400), u = hasDef ? "" : field(s, "u", 500);
            List<String> ex = new ArrayList<>();
            JSONArray a = s.optJSONArray("ex");
            for (int k = 0; a != null && k < a.length() && ex.size() < want; k++) {
                String e = AiPrompts.oneLine(a.optString(k, ""));
                if (!plain(e).trim().isEmpty()) ex.add(e);
            }
            if (!ex.isEmpty()) senses.add(new Sense(wordClass(s), d, ipa(s), u, ex));
        }
        return new Result(true, "none", "", "", senses);
    }
}
