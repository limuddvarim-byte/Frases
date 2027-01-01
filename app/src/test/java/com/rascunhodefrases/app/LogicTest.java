package com.rascunhodefrases.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LogicTest {

    /** Tema Preto AMOLED: as mesmas cores do computador (lib.test.js); a cor guardada não muda. */
    @Test
    public void nightColorsMatchTheComputer() {
        int[] text = {0xFF2557D6, 0xFFC2410C, 0xFF0F766E, 0xFF16181D, 0xFF1E3A8A, 0xFF9CA3AF, 0xFF78350F}, textNight = {0xFF7C9AE6, 0xFFD78361, 0xFF63A5A0, 0xFFF2F4F8, 0xFF8E9CC4, 0xFF9CA3AF, 0xFFB48F7B};
        for (int i = 0; i < text.length; i++) assertEquals(textNight[i], Night.adapt(text[i], false));
        int[] mark = {0xFFFFE58F, 0xFFBBF7D0, 0xFFBFDBFE, 0xFFE9D5FF}, markNight = {0xFF59470A, 0xFF264A32, 0xFF334965, 0xFF544466};
        for (int i = 0; i < mark.length; i++) assertEquals(markNight[i], Night.adapt(mark[i], true));
        boolean was = Night.on;
        try {
            Night.on = true;
            String json = "{\"t\":\"ab\",\"s\":[[\"fg\",0,1,-14329898],[\"bg\",1,2,-6769]]}";
            SpannableStringBuilder s = SpanCodec.decode(json);
            assertEquals(json, SpanCodec.encode(s));
            android.text.TextPaint tp = new android.text.TextPaint();
            s.getSpans(0, 1, ForegroundColorSpan.class)[0].updateDrawState(tp);
            assertEquals(textNight[0], tp.getColor());
        } finally {
            Night.on = was;
        }
    }

    @Test
    public void spanCodecRoundTrip() {
        SpannableStringBuilder sb = new SpannableStringBuilder("Break a leg tonight!");
        sb.setSpan(new StyleSpan(Typeface.BOLD), 8, 11, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
        sb.setSpan(new StyleSpan(Typeface.BOLD_ITALIC), 0, 5, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
        sb.setSpan(new ForegroundColorSpan(0xFFC2410C), 12, 19, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
        // Sublinhado temporário do teclado (composição): não pode ser salvo
        sb.setSpan(new UnderlineSpan(), 0, 5, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE | Spanned.SPAN_COMPOSING);
        String json = SpanCodec.encode(sb);
        SpannableStringBuilder back = SpanCodec.decode(json);
        assertEquals("Break a leg tonight!", back.toString());
        assertEquals(0, back.getSpans(0, back.length(), UnderlineSpan.class).length);
        assertEquals(2, back.getSpans(0, back.length(), StyleSpan.class).length);
        ForegroundColorSpan[] fg = back.getSpans(0, back.length(), ForegroundColorSpan.class);
        assertEquals(1, fg.length);
        assertEquals(12, back.getSpanStart(fg[0]));
        assertEquals(19, back.getSpanEnd(fg[0]));
        assertEquals(0xFFC2410C, fg[0].getForegroundColor());
        assertEquals("Break a leg tonight!", SpanCodec.plain(json));
    }

    @Test
    public void spanCodecTolerantOfBadJson() {
        assertEquals("", SpanCodec.decode(null).toString());
        assertEquals("not json", SpanCodec.decode("not json").toString());
    }

    @Test
    public void diffFindsWordFixesAndKeepsFormatting() {
        String orig = "I never thougth I'd see y0u again";
        String fixed = "I never thought I'd see you again";
        List<WordDiff.Change> ch = WordDiff.diff(orig, fixed);
        assertEquals(2, ch.size());
        assertEquals("thougth", orig.substring(ch.get(0).start, ch.get(0).end));
        assertEquals("thought", ch.get(0).replacement);
        assertEquals("y0u", orig.substring(ch.get(1).start, ch.get(1).end));

        SpannableStringBuilder sb = new SpannableStringBuilder(orig);
        sb.setSpan(new StyleSpan(Typeface.BOLD), 8, 15, Spanned.SPAN_EXCLUSIVE_INCLUSIVE); // "thougth"
        sb.setSpan(new ForegroundColorSpan(0xFF2557D6), 24, 33, Spanned.SPAN_EXCLUSIVE_INCLUSIVE); // "y0u again"
        List<int[]> ranges = WordDiff.apply(sb, ch);
        assertEquals(fixed, sb.toString());
        StyleSpan bold = sb.getSpans(0, sb.length(), StyleSpan.class)[0];
        assertEquals("thought", sb.subSequence(sb.getSpanStart(bold), sb.getSpanEnd(bold)).toString());
        ForegroundColorSpan blue = sb.getSpans(0, sb.length(), ForegroundColorSpan.class)[0];
        assertEquals("you again", sb.subSequence(sb.getSpanStart(blue), sb.getSpanEnd(blue)).toString());
        assertEquals("thought", fixed.substring(ranges.get(0)[0], ranges.get(0)[1]));
        assertEquals("you", fixed.substring(ranges.get(1)[0], ranges.get(1)[1]));
    }

    @Test
    public void diffMergesSpacingAndDuplicates() {
        List<WordDiff.Change> a = WordDiff.diff("I m here", "I'm here");
        assertEquals(1, a.size());
        SpannableStringBuilder sb = new SpannableStringBuilder("I m here");
        WordDiff.apply(sb, a);
        assertEquals("I'm here", sb.toString());

        List<WordDiff.Change> b = WordDiff.diff("the the cat", "the cat");
        assertEquals(1, b.size());
        SpannableStringBuilder sb2 = new SpannableStringBuilder("the the cat");
        WordDiff.apply(sb2, b);
        assertEquals("the cat", sb2.toString());

        assertEquals(0, WordDiff.diff("Nothing to fix.", "Nothing to fix.").size());

        // Aplicar só parte das correções
        String o = "dont you thinck so";
        List<WordDiff.Change> c = WordDiff.diff(o, "don't you think so");
        assertEquals(2, c.size());
        SpannableStringBuilder sb3 = new SpannableStringBuilder(o);
        WordDiff.apply(sb3, c.subList(1, 2));
        assertEquals("dont you think so", sb3.toString());
    }

    /** Duas fotos: a segunda completa a frase da primeira. */
    @Test
    public void ocrSecondPhotoContinuesThePhrase() {
        List<String> none = java.util.Collections.emptyList();
        assertEquals("I never thought I'd see you again, not after everything.", OcrActivity.joinPhotos(Arrays.asList(
                Arrays.asList("I never thought", "I'd see you again,"), Arrays.asList("not after everything.")), true));
        assertEquals("one\ntwo three\nfour", OcrActivity.joinPhotos(Arrays.asList(Arrays.asList("one", "two"), Arrays.asList("three", "four")), false));
        assertEquals("I always knew you'd come back.", OcrActivity.joinPhotos(Arrays.asList(Arrays.asList("I always knew..."), Arrays.asList("...you'd come back.")), true));
        assertEquals("I thought… Never mind.", OcrActivity.joinPhotos(Arrays.asList(Arrays.asList("I thought…"), Arrays.asList("Never mind.")), true));
        assertEquals("unbelievable", OcrActivity.joinPhotos(Arrays.asList(Arrays.asList("unbeliev-"), Arrays.asList("able")), true));
        assertEquals("... …", OcrActivity.joinPhotos(Arrays.asList(Arrays.asList("..."), Arrays.asList("…")), true));
        assertEquals("only this", OcrActivity.joinPhotos(Arrays.asList(none, Arrays.asList("only this")), true));
    }

    @Test
    public void ocrJoinMergesSubtitleLines() {
        List<String> lines = Arrays.asList("I never thought I'd see you again,", "not after everything  we've been through.");
        assertEquals("I never thought I'd see you again, not after everything we've been through.", OcrActivity.join(lines, true));
        assertEquals("I never thought I'd see you again,\nnot after everything we've been through.", OcrActivity.join(lines, false));
        assertEquals("everything is fine", OcrActivity.join(Arrays.asList("every-", "thing is fine"), true));
        assertEquals("- Hi! - Hello.", OcrActivity.join(Arrays.asList("- Hi!", "- Hello."), true));
    }

    @Test
    public void typoFixerParsesStructuredOutput() throws Exception {
        TypoFixer.Result r = TypoFixer.parse("{\"corrected\":\"I don't know\",\"changes\":[{\"original\":\"dont\",\"fixed\":\"don't\",\"kind\":\"apostrophe\"}]}", "I dont know");
        assertEquals("I don't know", r.corrected);
        assertEquals(1, r.fixes.size());
        assertEquals("apostrophe", r.fixes.get(0).kind);
    }

    @Test
    public void textFromSelectionMenuBecomesOnePhrase() {
        assertEquals("I never thought I'd see you again", SendToEditorActivity.clean("  I never thought\nI'd see you \u00A0 again \n"));
        assertEquals("Break a leg!", SendToEditorActivity.clean("Break a leg!"));
        assertEquals("", SendToEditorActivity.clean(" \n "));
        assertEquals("", SendToEditorActivity.clean(null));
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 5000; i++) big.append('a');
        assertEquals(SendToEditorActivity.MAX_CHARS, SendToEditorActivity.clean(big).length());
    }

    private static long at(int y, int m, int d, int h) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.clear();
        c.set(y, m - 1, d, h, 0, 0);
        return c.getTimeInMillis();
    }

    private static Phrase phrase(long id, long created, int status) {
        Phrase p = new Phrase();
        p.id = id;
        p.createdAt = created;
        p.status = status;
        return p;
    }

    @Test
    public void deletePhrasesOfADayGroupsTheListByDayNewestFirst() {
        long now = at(2026, 12, 14, 15);
        List<Phrase> list = Arrays.asList(
                phrase(1, at(2026, 12, 14, 9), Phrase.ACTIVE),
                phrase(2, at(2026, 12, 14, 0), Phrase.ACTIVE),
                phrase(3, at(2026, 12, 13, 23), Phrase.ACTIVE),
                phrase(4, at(2026, 12, 11, 8), Phrase.ACTIVE),
                // Aprendidas e apagadas não estão na lista: não entram
                phrase(5, at(2026, 12, 11, 9), Phrase.LEARNED),
                phrase(6, at(2026, 12, 10, 9), Phrase.DELETED),
                phrase(7, at(2025, 1, 3, 10), Phrase.ACTIVE));
        List<Days.Group> days = Days.groups(list, now);
        assertEquals(4, days.size());
        assertEquals("Hoje", days.get(0).label);
        assertEquals(Arrays.asList(1L, 2L), days.get(0).ids);
        assertEquals(at(2026, 12, 14, 0), days.get(0).start);
        assertEquals("Ontem", days.get(1).label);
        assertEquals(Arrays.asList(3L), days.get(1).ids);
        assertEquals("Sexta-feira, 11 de dezembro", days.get(2).label);
        assertEquals(Arrays.asList(4L), days.get(2).ids);
        assertEquals("Sexta-feira, 3 de janeiro de 2025", days.get(3).label);
        assertTrue(Days.groups(new java.util.ArrayList<>(), now).isEmpty());
        // Virada do mês
        assertEquals("Ontem", Days.label(at(2026, 11, 30, 0), at(2026, 12, 1, 8)));
    }

    // ---------- Aba de treino (os mesmos números do teste do computador: desktop/test/training.test.js) ----------

    private static java.util.Map<String, Object> map(Object... kv) {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @Test
    public void trainingRepeats() {
        assertEquals(1, Training.clampRepeat(0));
        assertEquals(10, Training.clampRepeat(11));
        assertEquals(3, Training.clampRepeat((Object) "3"));
        assertEquals(1, Training.clampRepeat((Object) "x"));
        assertEquals(map("a", 3, "c", 10), new java.util.LinkedHashMap<String, Object>(Training.cleanRepeats(map("a", 3, "b", 1, "c", 40, "", 2, "d", "x"))));
        java.util.Map<String, Integer> r = new java.util.LinkedHashMap<>();
        r.put("a", 3);
        assertEquals("{\"a\":3,\"b\":5}", Training.repeatsToJson(Training.withRepeat(r, "b", 5, null)));
        r.put("b", 5);
        assertEquals("{\"a\":3}", Training.repeatsToJson(Training.withRepeat(r, "b", 1, null)));
        // Só ficam as das frases que ainda existem
        java.util.Map<String, Integer> old = new java.util.LinkedHashMap<>();
        old.put("velha", 4);
        old.put("a", 3);
        assertEquals("{\"a\":3,\"b\":2}", Training.repeatsToJson(Training.withRepeat(old, "b", 2, new java.util.HashSet<>(Arrays.asList("a", "b")))));
        // Guardado: lido de volta igual; estragado vira vazio
        assertEquals(Training.withRepeat(old, "b", 2, null), Training.repeatsFromJson(Training.repeatsToJson(Training.withRepeat(old, "b", 2, null))));
        assertTrue(Training.repeatsFromJson("[1,2").isEmpty());
    }

    @Test
    public void trainingPlayOrder() {
        int[] counts = {1, 3, 2};
        List<String> seq = new java.util.ArrayList<>();
        for (int[] at = {0, 1}; at != null; at = Training.nextStep(at[0], at[1], counts, false)) seq.add(at[0] + "." + at[1]);
        assertEquals(Arrays.asList("0.1", "1.1", "1.2", "1.3", "2.1", "2.2"), seq);
        // Só uma frase: repete só ela
        assertTrue(Arrays.equals(new int[]{1, 2}, Training.nextStep(1, 1, counts, true)));
        assertEquals(null, Training.nextStep(1, 3, counts, true));
        // Diminuir as repetições no meio já vale
        assertTrue(Arrays.equals(new int[]{2, 1}, Training.nextStep(1, 2, new int[]{1, 1, 2}, false)));
        assertEquals(null, Training.nextStep(0, 1, new int[]{1}, false));
    }

    private static String times(int[][] t) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < t.length; i++) sb.append(i > 0 ? ", " : "").append("[").append(t[i][0]).append(", ").append(t[i][1]).append("]");
        return sb.append("]").toString();
    }

    @Test
    public void trainingWords() {
        assertEquals("[[2, 3], [4, 9], [10, 14], [15, 18], [19, 22]]", times(Training.wordSpans("  I gotta\ttake off\nnow ").toArray(new int[0][])));
        assertTrue(Training.wordSpans("   ").isEmpty());
        assertEquals("[[80, 234], [234, 436], [436, 735], [735, 937], [937, 1139], [1139, 1533], [1533, 1687]]",
                times(Training.estimateTimes("We are gonna get you cleaned up.", 2000)));
        assertEquals("[[60, 231], [364, 588], [802, 1026], [1026, 1197]]", times(Training.estimateTimes("Hi, Bob! It’s me.", 1500)));
        // Aspas sozinhas não fazem pausa
        assertEquals("[[40, 249], [249, 588], [588, 731], [731, 940]]", times(Training.estimateTimes("He said \" go", 1000)));
        assertEquals(0, Training.estimateTimes("Hi", 0).length);
        assertEquals(0, Training.estimateTimes("", 1000).length);
    }

    @Test
    public void trainingAlignment() throws Exception {
        org.json.JSONObject al = new org.json.JSONObject()
                .put("characters", new org.json.JSONArray(Arrays.asList("H", "i", ",", " ", "y", "o", "u", "!")))
                .put("character_start_times_seconds", new org.json.JSONArray("[0, 0.1, 0.2, 0.3, 0.35, 0.45, 0.55, 0.6]"))
                .put("character_end_times_seconds", new org.json.JSONArray("[0.1, 0.2, 0.3, 0.35, 0.45, 0.55, 0.6, 0.7]"));
        assertEquals("[[0, 300], [350, 700]]", times(Training.timesFromAlignment("Hi, you!", al)));
        // Não bate com as palavras da frase, ou veio estragado: não usa
        assertEquals(null, Training.timesFromAlignment("Hi there you", al));
        org.json.JSONObject cut = new org.json.JSONObject(al.toString());
        cut.getJSONArray("characters").remove(0);
        assertEquals(null, Training.timesFromAlignment("Hi, you!", cut));
        assertEquals(null, Training.timesFromAlignment("Hi", null));
        assertEquals("[[0, 300], [350, 700]]", times(Training.cleanTimes(new org.json.JSONArray("[[0, 300], [350, 700]]"))));
        assertEquals(null, Training.cleanTimes(new org.json.JSONArray("[[300, 100]]")));
        assertEquals(null, Training.cleanTimes(new org.json.JSONArray("[\"x\"]")));
        // A palavra falada em cada momento
        int[][] w = {{100, 300}, {400, 700}};
        assertEquals(-1, Training.wordAt(w, 50));
        assertEquals(0, Training.wordAt(w, 100));
        assertEquals(0, Training.wordAt(w, 350));
        assertEquals(1, Training.wordAt(w, 900));
        assertEquals(-1, Training.wordAt(new int[0][], 100));
    }
}
