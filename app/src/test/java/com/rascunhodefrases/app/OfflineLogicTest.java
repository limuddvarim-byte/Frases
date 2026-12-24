package com.rascunhodefrases.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Leitor de imagens e corretor sem internet, com os mesmos exemplos do app de computador. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class OfflineLogicTest {
    private static final File DESKTOP = new File("../desktop");
    private static Words words;

    @BeforeClass
    public static void open() throws Exception {
        words = new Words(Files.readAllBytes(new File(DESKTOP, "shared/words.txt").toPath()));
    }

    @Test
    public void wordsMatchDesktop() throws Exception {
        assertTrue(words.size() > 250000);
        JSONObject cases = new JSONObject(new String(Files.readAllBytes(new File(DESKTOP, "test/fixtures/words.json").toPath()), StandardCharsets.UTF_8));
        for (String kind : new String[]{"clean", "fix"}) {
            JSONArray list = cases.getJSONArray(kind);
            assertTrue(list.length() > 30);
            for (int i = 0; i < list.length(); i++) {
                String from = list.getJSONArray(i).getString(0), to = list.getJSONArray(i).getString(1);
                assertEquals(from, to, kind.equals("clean") ? words.clean(from) : words.fix(from).corrected);
            }
        }
        TypoFixer.Result r = words.fix("I recieve it.");
        assertEquals(1, r.fixes.size());
        assertEquals("receive", r.fixes.get(0).fixed);
        assertEquals("spelling", r.fixes.get(0).kind);
    }

    @Test
    public void readsSubtitles() throws Exception {
        try (Reader reader = new Reader(Files.readAllBytes(new File(DESKTOP, "shared/ocr/det.onnx").toPath()), Files.readAllBytes(new File(DESKTOP, "shared/ocr/rec.onnx").toPath()))) {
            assertEquals(Arrays.asList("I don't know what you're talking about.", "We need to get out of here now!"), lines(reader, "legenda-lisa"));
            assertEquals(Arrays.asList("Is this all I'm gonna get?", "Illness is no excuse, Bill."), lines(reader, "legenda-fundo-colorido"));
            assertEquals(Arrays.asList("- Who is it?", "- It's me, I'll be right there."), lines(reader, "legenda-dialogo"));
            assertTrue(reader.read(new int[200 * 100], 200, 100, words).isEmpty());
        }
    }

    private static List<String> lines(Reader reader, String name) throws Exception {
        Bitmap b = BitmapFactory.decodeFile(new File(DESKTOP, "test/fixtures/" + name + ".png").getPath());
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        List<String> out = new ArrayList<>();
        for (Reader.Line l : reader.read(px, w, h, words)) {
            assertTrue(l.right > l.left && l.bottom > l.top && l.right <= w && l.bottom <= h);
            out.add(l.text);
        }
        return out;
    }

    @Test
    public void dropsSpecks() {
        assertEquals("", Reader.keep("Hello", 0.4, words));
        assertEquals("", Reader.keep("O", 0.9, words));
        assertEquals("", Reader.keep("—", 0.9, words));
        assertEquals("It's me.", Reader.keep(" It's  me. ", 0.98, words));
    }

    @Test
    public void joinsWordsAndGrammar() throws Exception {
        TypoFixer.Result r = Offline.withGrammar(words.fix("She dont like it."),
                "{\"text\":\"She doesn't like it.\",\"fixes\":[{\"original\":\"don't\",\"fixed\":\"doesn't\",\"kind\":\"agreement\"}]}");
        assertEquals("She doesn't like it.", r.corrected);
        assertEquals(2, r.fixes.size());
        assertEquals("agreement", r.fixes.get(1).kind);
    }

    /** Um ponto ou um espaço sozinho aparece junto da palavra do lado. */
    @Test
    public void showsPunctuationWithItsWord() {
        String src = "no i  go home.she stays";
        TypoFixer.Result r = words.fix(src);
        assertEquals("No, I go home. She stays.", r.corrected);
        List<WordDiff.Change> all = WordDiff.diff(src, r.corrected);
        for (WordDiff.Change c : all) {
            String[] s = WordDiff.shown(c, src);
            assertTrue(s[0] + "|" + s[1], s[0].matches(".*[a-zA-Z].*") && s[1].matches(".*[a-zA-Z].*"));
        }
        assertEquals("stays.", WordDiff.shown(all.get(all.size() - 1), src)[1]);
    }
}
