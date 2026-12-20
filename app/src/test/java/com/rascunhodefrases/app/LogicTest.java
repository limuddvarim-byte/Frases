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
}
