package com.rascunhodefrases.app;

import android.text.SpannableStringBuilder;
import android.text.Spanned;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Compara a frase original com a corrigida, palavra por palavra, e aplica as trocas mantendo a formatação. */
public final class WordDiff {
    private WordDiff() {
    }

    public static final class Change {
        public final int start;
        public final int end;
        public final String replacement;
        public String kind = "";
        int rs;
        int re;

        Change(int start, int end, String replacement) {
            this.start = start;
            this.end = end;
            this.replacement = replacement;
        }
    }

    private static final class Tok {
        final int start;
        final int end;
        final String text;

        Tok(int start, int end, String text) {
            this.start = start;
            this.end = end;
            this.text = text;
        }
    }

    /**
     * O que mostrar numa troca: {de, para}. Um ponto, uma vírgula ou um espaço sozinho não diz nada: vai junto
     * a palavra do lado.
     */
    static String[] shown(Change c, String original) {
        String from = original.substring(c.start, c.end), to = c.replacement;
        if (hasWord(from) && hasWord(to)) return new String[]{from.trim(), to.trim()};
        int a = c.start, b = c.end;
        while (a > 0 && !Character.isWhitespace(original.charAt(a - 1))) a--;
        while (b < original.length() && !Character.isWhitespace(original.charAt(b))) b++;
        String left = original.substring(a, c.start), right = original.substring(c.end, b);
        return new String[]{(left + from + right).trim(), (left + to + right).trim()};
    }

    private static boolean hasWord(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isLetterOrDigit(s.charAt(i))) return true;
        return false;
    }

    private static boolean wordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '\'' || c == '’';
    }

    private static List<Tok> tokens(String s) {
        List<Tok> out = new ArrayList<>();
        int i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            int j = i + 1;
            if (wordChar(c)) {
                while (j < n && wordChar(s.charAt(j))) j++;
            } else if (Character.isWhitespace(c)) {
                while (j < n && Character.isWhitespace(s.charAt(j))) j++;
            }
            out.add(new Tok(i, j, s.substring(i, j)));
            i = j;
        }
        return out;
    }

    /** Lista de trocas (posições no texto original) para chegar ao texto corrigido. */
    public static List<Change> diff(String original, String corrected) {
        List<Tok> a = tokens(original);
        List<Tok> b = tokens(corrected);
        int n = a.size(), m = b.size();
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                lcs[i][j] = a.get(i).text.equals(b.get(j).text) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        List<Change> out = new ArrayList<>();
        int i = 0, j = 0;
        int ci = -1, cj = -1;
        while (i < n || j < m) {
            if (i < n && j < m && a.get(i).text.equals(b.get(j).text)) {
                if (ci >= 0) {
                    out.add(make(a, b, ci, i, cj, j, original.length(), corrected.length()));
                    ci = -1;
                }
                i++;
                j++;
            } else {
                if (ci < 0) {
                    ci = i;
                    cj = j;
                }
                if (j < m && (i >= n || lcs[i][j + 1] >= lcs[i + 1][j])) j++;
                else i++;
            }
        }
        if (ci >= 0) out.add(make(a, b, ci, i, cj, j, original.length(), corrected.length()));

        // Junta trocas separadas só por um espaço (ex.: "I m" -> "I'm").
        List<Change> merged = new ArrayList<>();
        for (Change c : out) {
            if (!merged.isEmpty()) {
                Change p = merged.get(merged.size() - 1);
                String between = original.substring(p.end, c.start);
                if (between.length() <= 2 && between.trim().isEmpty()) {
                    Change j2 = new Change(p.start, c.end, corrected.substring(p.rs, c.re));
                    j2.rs = p.rs;
                    j2.re = c.re;
                    merged.set(merged.size() - 1, j2);
                    continue;
                }
            }
            merged.add(c);
        }
        return merged;
    }

    private static Change make(List<Tok> a, List<Tok> b, int i0, int i1, int j0, int j1, int origLen, int corrLen) {
        int start = i0 < a.size() ? a.get(i0).start : origLen;
        int end = i1 > i0 ? a.get(i1 - 1).end : start;
        StringBuilder r = new StringBuilder();
        for (int k = j0; k < j1; k++) r.append(b.get(k).text);
        Change c = new Change(start, end, r.toString());
        c.rs = j0 < b.size() ? b.get(j0).start : corrLen;
        c.re = j1 > j0 ? b.get(j1 - 1).end : c.rs;
        return c;
    }

    /**
     * Aplica as trocas no texto formatado. Uma formatação que cobria pelo menos metade da palavra trocada
     * passa a cobrir a palavra nova inteira. Devolve as posições das palavras novas no resultado.
     */
    public static List<int[]> apply(SpannableStringBuilder sb, List<Change> changes) {
        List<Change> sorted = new ArrayList<>(changes);
        Collections.sort(sorted, (x, y) -> Integer.compare(y.start, x.start));
        for (Change c : sorted) replacePreserving(sb, c.start, c.end, c.replacement);

        List<int[]> ranges = new ArrayList<>();
        Collections.reverse(sorted);
        int shift = 0;
        for (Change c : sorted) {
            int s = c.start + shift;
            ranges.add(new int[]{s, s + c.replacement.length()});
            shift += c.replacement.length() - (c.end - c.start);
        }
        return ranges;
    }

    public static void replacePreserving(SpannableStringBuilder sb, int s, int e, String rep) {
        Object[] spans = sb.getSpans(Math.max(0, s - 1), Math.min(sb.length(), e + 1), Object.class);
        List<Object> touched = new ArrayList<>();
        List<int[]> info = new ArrayList<>();
        for (Object span : spans) {
            int a = sb.getSpanStart(span), b = sb.getSpanEnd(span);
            if (a <= e && b >= s) {
                touched.add(span);
                info.add(new int[]{a, b, sb.getSpanFlags(span)});
                sb.removeSpan(span);
            }
        }
        sb.replace(s, e, rep);
        int len = e - s, newLen = rep.length(), delta = newLen - len;
        for (int k = 0; k < touched.size(); k++) {
            int a = info.get(k)[0], b = info.get(k)[1], flags = info.get(k)[2];
            int overlap = Math.max(0, Math.min(b, e) - Math.max(a, s));
            boolean covers = len == 0 ? (a < s && b > s) : overlap * 2 >= len;
            int na, nb;
            if (a < s) na = a;
            else if (a >= e && !(len == 0 && a == s && covers)) na = a + delta;
            else na = covers ? s : s + newLen;
            if (b > e) nb = b + delta;
            else if (b <= s && !(len == 0 && b == s && covers)) nb = b;
            else nb = covers ? s + newLen : s;
            if (len == 0 && a == s && b == s) continue;
            if (nb > na && na >= 0 && nb <= sb.length()) {
                sb.setSpan(touched.get(k), na, nb, flags & ~Spanned.SPAN_COMPOSING);
            }
        }
    }
}
