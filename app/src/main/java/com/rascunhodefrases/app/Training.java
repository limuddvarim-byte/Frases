package com.rascunhodefrases.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Aba de treino: as frases que já têm áudio, tocadas uma depois da outra (de cima para baixo, como na
 * lista), cada uma quantas vezes a pessoa escolher; e, como função de teste, a palavra que o áudio está
 * falando. A mesma lógica do app de computador (desktop/renderer/lib/training.mjs), com os mesmos números.
 */
final class Training {
    static final int REPEAT_MIN = 1;
    static final int REPEAT_MAX = 10;
    /** Pausa entre as repetições de uma frase e entre uma frase e a próxima (ms). */
    static final long GAP_REPEAT_MS = 600;
    static final long GAP_NEXT_MS = 1000;
    /** Repetições guardadas no máximo. */
    static final int REPEATS_MAX_KEPT = 2000;

    private Training() {
    }

    /** Quantas vezes tocar (1 a 10). */
    static int clampRepeat(double n) {
        if (Double.isNaN(n) || Double.isInfinite(n)) return REPEAT_MIN;
        long v = Math.round(n);
        return (int) Math.max(REPEAT_MIN, Math.min(REPEAT_MAX, v));
    }

    static int clampRepeat(Object o) {
        if (o instanceof Number) return clampRepeat(((Number) o).doubleValue());
        if (o instanceof String) {
            try {
                return clampRepeat(Double.parseDouble(((String) o).trim()));
            } catch (NumberFormatException e) {
                return REPEAT_MIN;
            }
        }
        return REPEAT_MIN;
    }

    /** As repetições guardadas, só as válidas: {id da frase: 2 a 10} (1 é o normal e não precisa guardar). */
    static Map<String, Integer> cleanRepeats(Map<String, ?> o) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (o == null) return out;
        int n = 0;
        for (Map.Entry<String, ?> e : o.entrySet()) {
            if (n >= REPEATS_MAX_KEPT) break;
            String k = e.getKey();
            int r = clampRepeat(e.getValue());
            if (k == null || k.isEmpty() || k.length() > 100 || r == 1) continue;
            out.put(k, r);
            n++;
        }
        return out;
    }

    static Map<String, Integer> repeatsFromJson(String json) {
        Map<String, Object> raw = new LinkedHashMap<>();
        try {
            JSONObject o = new JSONObject(json == null || json.isEmpty() ? "{}" : json);
            for (Iterator<String> it = o.keys(); it.hasNext(); ) {
                String k = it.next();
                raw.put(k, o.opt(k));
            }
        } catch (org.json.JSONException e) {
            // guardado estragado: começa de novo
        }
        return cleanRepeats(raw);
    }

    static String repeatsToJson(Map<String, Integer> repeats) {
        JSONObject o = new JSONObject();
        try {
            for (Map.Entry<String, Integer> e : cleanRepeats(repeats).entrySet()) o.put(e.getKey(), e.getValue());
        } catch (org.json.JSONException ignored) {
            // não acontece com texto e número
        }
        return o.toString();
    }

    /** Muda as repetições de uma frase; só ficam as das frases que ainda existem (ids em {@code keep}). */
    static Map<String, Integer> withRepeat(Map<String, Integer> repeats, String id, int n, Set<String> keep) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : cleanRepeats(repeats).entrySet()) {
            if (keep == null || keep.contains(e.getKey())) out.put(e.getKey(), e.getValue());
        }
        int r = clampRepeat(n);
        if (r == 1) out.remove(id);
        else out.put(id, r);
        return cleanRepeats(out);
    }

    /**
     * Depois de tocar a frase {@code i} pela {@code round}ª vez, a próxima: {i, round}, ou null no fim.
     * {@code counts} são as repetições de cada frase da lista (lidas a cada passo: mudar durante o treino
     * já vale). Tocando só uma frase ({@code one}), repete só ela.
     */
    static int[] nextStep(int i, int round, int[] counts, boolean one) {
        if (i >= 0 && i < counts.length && round < clampRepeat(counts[i])) return new int[]{i, round + 1};
        if (one) return null;
        return i + 1 < counts.length ? new int[]{i + 1, 1} : null;
    }

    /** Os mesmos espaços do \s do JavaScript (para as palavras serem as mesmas nos dois apps). */
    static boolean isSpace(char c) {
        switch (c) {
            case ' ': case '\t': case '\n': case 0x0B: case '\f': case '\r':
            case 0x00A0: case 0x1680: case 0x2028: case 0x2029: case 0x202F: case 0x205F: case 0x3000: case 0xFEFF:
                return true;
            default:
                return c >= 0x2000 && c <= 0x200A;
        }
    }

    /** As palavras da frase: [início, fim) de cada trecho sem espaço, na ordem. */
    static List<int[]> wordSpans(String text) {
        String t = text == null ? "" : text;
        List<int[]> out = new ArrayList<>();
        int k = 0;
        while (k < t.length()) {
            while (k < t.length() && isSpace(t.charAt(k))) k++;
            if (k >= t.length()) break;
            int a = k;
            while (k < t.length() && !isSpace(t.charAt(k))) k++;
            out.add(new int[]{a, k});
        }
        return out;
    }

    private static boolean letterOrNumber(int cp) {
        if (Character.isLetter(cp)) return true;
        int type = Character.getType(cp);
        return type == Character.DECIMAL_DIGIT_NUMBER || type == Character.LETTER_NUMBER || type == Character.OTHER_NUMBER;
    }

    /**
     * Tempo de cada palavra (ms, [início, fim]) quando o áudio não guardou os tempos: proporcional ao
     * número de letras, com uma pausa depois da vírgula e do ponto. Os áudios gerados com a função de
     * teste ligada guardam os tempos de verdade (do ElevenLabs).
     */
    static int[][] estimateTimes(String text, double durationMs) {
        String t = text == null ? "" : text;
        List<int[]> spans = wordSpans(t);
        if (spans.isEmpty() || !(durationMs > 0)) return new int[0][];
        double lead = Math.min(150, durationMs * 0.04);
        double tail = Math.min(250, durationMs * 0.06);
        double[] speak = new double[spans.size()], pause = new double[spans.size()];
        double total = 0;
        for (int i = 0; i < spans.size(); i++) {
            String w = t.substring(spans.get(i)[0], spans.get(i)[1]);
            int letters = 0;
            for (int k = 0; k < w.length(); ) {
                int cp = w.codePointAt(k);
                if (letterOrNumber(cp)) letters++;
                k += Character.charCount(cp);
            }
            String end = w.replaceAll("[\"'”’)\\]]+$", "");
            char last = end.isEmpty() ? 0 : end.charAt(end.length() - 1);
            pause[i] = last == 0 ? 0 : ".!?…".indexOf(last) >= 0 ? 4 : ",;:—–".indexOf(last) >= 0 ? 2.5 : 0;
            speak[i] = Math.max(1, letters) + 1.2;
            total += speak[i] + pause[i];
        }
        double span = durationMs - lead - tail;
        double at = lead;
        int[][] out = new int[spans.size()][];
        for (int i = 0; i < spans.size(); i++) {
            double s = at;
            double e = at + span * speak[i] / total;
            at = e + span * pause[i] / total;
            out[i] = new int[]{(int) Math.round(s), (int) Math.round(e)};
        }
        return out;
    }

    private static boolean blank(String c) {
        for (int i = 0; i < c.length(); i++) if (!isSpace(c.charAt(i))) return false;
        return true;
    }

    /**
     * Tempo de cada palavra a partir do alinhamento letra por letra do ElevenLabs ({characters,
     * character_start_times_seconds, character_end_times_seconds}). Null se não bater com as palavras da frase.
     */
    static int[][] timesFromAlignment(String text, JSONObject al) {
        if (al == null) return null;
        JSONArray chars = al.optJSONArray("characters");
        JSONArray st = al.optJSONArray("character_start_times_seconds");
        JSONArray en = al.optJSONArray("character_end_times_seconds");
        if (chars == null || st == null || en == null) return null;
        int n = chars.length();
        if (n == 0 || n != st.length() || n != en.length()) return null;
        List<int[]> out = new ArrayList<>();
        int[] cur = null;
        for (int i = 0; i < n; i++) {
            String c = chars.optString(i, "");
            if (blank(c)) {
                if (cur != null) out.add(cur);
                cur = null;
                continue;
            }
            double sd = st.optDouble(i, Double.NaN), ed = en.optDouble(i, Double.NaN);
            if (Double.isNaN(sd) || Double.isNaN(ed) || Double.isInfinite(sd) || Double.isInfinite(ed)) return null;
            int s = (int) Math.round(sd * 1000), e = (int) Math.round(ed * 1000);
            if (s < 0) return null;
            if (cur == null) cur = new int[]{s, Math.max(s, e)};
            else cur[1] = Math.max(cur[1], e);
        }
        if (cur != null) out.add(cur);
        return out.size() == wordSpans(text).size() ? out.toArray(new int[0][]) : null;
    }

    /** Tempos guardados, limpos: [[início, fim], ...] em ms. Null se não der para usar. */
    static int[][] cleanTimes(JSONArray w) {
        if (w == null || w.length() == 0 || w.length() > 2000) return null;
        int[][] out = new int[w.length()][];
        for (int i = 0; i < w.length(); i++) {
            JSONArray p = w.optJSONArray(i);
            if (p == null || p.length() != 2) return null;
            double sd = p.optDouble(0, Double.NaN), ed = p.optDouble(1, Double.NaN);
            if (Double.isNaN(sd) || Double.isNaN(ed) || Double.isInfinite(sd) || Double.isInfinite(ed)) return null;
            int s = (int) Math.round(sd), e = (int) Math.round(ed);
            if (s < 0 || e < s) return null;
            out[i] = new int[]{s, e};
        }
        return out;
    }

    static JSONArray timesToJson(int[][] times) {
        JSONArray a = new JSONArray();
        for (int[] p : times) a.put(new JSONArray().put(p[0]).put(p[1]));
        return a;
    }

    /** A palavra que o áudio está falando em {@code ms} (-1 antes da primeira). Entre duas palavras, fica a anterior. */
    static int wordAt(int[][] times, long ms) {
        int k = -1;
        if (times == null) return k;
        for (int i = 0; i < times.length; i++) {
            if (ms >= times[i][0]) k = i;
            else break;
        }
        return k;
    }
}
