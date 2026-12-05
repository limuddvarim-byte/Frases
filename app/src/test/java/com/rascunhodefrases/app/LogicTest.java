package com.rascunhodefrases.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;

import com.anthropic.core.ObjectMappers;
import com.anthropic.models.beta.messages.MessageCreateParams;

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
    public void typoFixerRequestShape() throws Exception {
        MessageCreateParams p = TypoFixer.buildParams("I dont know");
        String body = ObjectMappers.jsonMapper().writeValueAsString(p._body());
        assertTrue(body, body.contains("\"model\":\"claude-opus-5-5\""));
        assertTrue(body, body.contains("\"fallbacks\":\"default\""));
        assertTrue(body, body.contains("\"effort\":\"low\""));
        assertTrue(body, body.contains("\"json_schema\""));
        assertTrue(body, body.contains("<phrase>I dont know</phrase>"));
        assertTrue(body, body.contains("\"additionalProperties\":false"));
        assertTrue(p._headers().values("anthropic-beta").toString(), p._headers().values("anthropic-beta").toString().contains("server-side-fallback-2026-07-01"));
        System.out.println("REQUEST BODY: " + body.substring(0, Math.min(400, body.length())) + "…");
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
}
