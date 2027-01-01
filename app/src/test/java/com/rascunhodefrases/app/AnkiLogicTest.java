package com.rascunhodefrases.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Pacote do Anki: Front com a formatação e o áudio, Back com a tradução, e mais nada (como desktop/test/anki.test.js). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@LooperMode(LooperMode.Mode.PAUSED)
public class AnkiLogicTest {
    private static final String TEXT = "I gotta take off <now>,\nsee ya!";
    // O mesmo HTML no computador (desktop/test/anki.test.js)
    private static final String HTML =
            "<span style=\"color: rgb(194, 65, 12)\">I</span> <i>gotta</i> <b>take </b><b><u>off</u></b> &lt;now&gt;,<br>"
                    + "<span style=\"color: rgb(22, 24, 29); background-color: rgb(255, 229, 143)\">see</span> <s>ya</s><span style=\"font-size: 130%\">!</span>";
    private static final String TR = "[{\"e\":\"I gotta take off now,\",\"p\":\"Tenho que ir\",\"x\":0},{\"e\":\"see ya!\",\"p\":\"até mais!\",\"x\":0},{\"t\":\"Tenho que ir & até mais!\"}]";

    private static JSONArray span(String kind, String word, Object... more) {
        int a = TEXT.indexOf(word);
        JSONArray s = new JSONArray().put(kind).put(a).put(a + word.length());
        for (Object o : more) s.put(o);
        return s;
    }

    private static String content() throws Exception {
        return new JSONObject().put("t", TEXT).put("s", new JSONArray()
                .put(span("b", "take off")).put(span("u", "off")).put(span("i", "gotta")).put(span("x", "ya"))
                .put(span("bg", "see", 0xFFFFE58F)).put(span("fg", "I", 0xFFC2410C)).put(span("sz", "!", 1.3))).toString();
    }

    private static Phrase phrase(String uid) throws Exception {
        Phrase p = new Phrase();
        p.uid = uid;
        p.content = content();
        p.plain = TEXT;
        p.tr = TR;
        return p;
    }

    private static Map<String, byte[]> unzip(InputStream in) throws Exception {
        Map<String, byte[]> out = new HashMap<>();
        try (ZipInputStream z = new ZipInputStream(in)) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) out.put(e.getName(), AudioStore.readAll(z));
        }
        return out;
    }

    private static SQLiteDatabase collection(File dir, Map<String, byte[]> files) throws Exception {
        File f = new File(dir, "lido.anki2");
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(files.get("collection.anki2"));
        }
        return SQLiteDatabase.openDatabase(f.getPath(), null, SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
    }

    @Test
    public void frontKeepsTheFormatting() throws Exception {
        assertEquals(HTML, AnkiPackage.frontHtml(content()));
        AnkiPackage.Card c = AnkiPackage.cardOf(phrase("uid-1"), "a.mp3");
        assertEquals("uid-1", c.guid);
        assertEquals(HTML + " [sound:a.mp3]", c.front);
        assertEquals("Tenho que ir &amp; até mais!", c.back);
        assertEquals(HTML, AnkiPackage.cardOf(phrase("uid-1"), "").front);
    }

    /** Os mesmos cards do computador (desktop/test/anki.test.js). */
    @Test
    public void expressionsAreStrongOnBothSides() throws Exception {
        Phrase p = new Phrase();
        p.uid = "u";
        p.plain = "You gotta turn it down, pal!";
        p.content = new JSONObject().put("t", p.plain).put("s", new JSONArray().put(new JSONArray().put("i").put(10).put(14))).toString();
        String blocks = "{\"e\":\"You gotta\",\"p\":\"Você tem que\",\"x\":0},{\"e\":\"turn it down,\",\"p\":\"recusar\",\"x\":1},{\"e\":\"pal!\",\"p\":\"amigo\",\"x\":0}";
        p.tr = "[" + blocks + ",{\"t\":\"Amigo, você tem que recusar & já!\"}]";
        AnkiPackage.Card c = AnkiPackage.cardOf(p, "a.mp3");
        assertEquals("You gotta <b><i><u>turn</u></i></b><b><u> it down</u></b>, pal! [sound:a.mp3]", c.front);
        assertEquals("Amigo, você tem que <b><u>recusar</u></b> &amp; já!", c.back);
        // Tradução antiga, sem a frase natural
        assertEquals("Você tem que <b><u>recusar</u></b> amigo", AnkiPackage.backHtml(Gpt.chunksFrom("[" + blocks + "]")));
        // O português em pedaços separados: cada um destacado
        assertEquals("<b><u>Deixou</u></b>-me <b><u>na mão</u></b>.", AnkiPackage.backHtml(Gpt.chunksFrom(
                "[{\"e\":\"let down\",\"p\":\"deixou … na mão\",\"x\":1},{\"e\":\"me\",\"p\":\"me\",\"x\":0},{\"t\":\"Deixou-me na mão.\"}]")));
    }

    /** O mesmo card do computador (desktop/test/anki.test.js). */
    @Test
    public void exampleCardHasTheDefinitionWithThePronunciation() {
        Examples.Sense s = new Examples.Sense("phrasal verb", "To move backward & go.", "/ˌbæk əˈweɪ/", "", Collections.emptyList());
        String ex = "He [[backed away]] from the <snake>.";
        AnkiPackage.Card c = AnkiPackage.exampleCard("back away", ex, s, "u", "a.mp3");
        assertEquals("ex-46994b811c8011816ea5", c.guid);
        assertEquals("He <u>backed away</u> from the &lt;snake&gt;. [sound:a.mp3]", c.front);
        assertEquals("<div><b>back away</b> <span style=\"color: rgb(120, 126, 138)\">/ˌbæk əˈweɪ/</span> <i style=\"color: rgb(120, 126, 138)\">phrasal verb</i></div><div style=\"margin-top: 10px\">To move backward &amp; go.</div>", c.back);
        assertTrue(AnkiPackage.exampleCard("back away", ex, s, "b", "a.mp3").front.startsWith("He <b>backed away</b> from"));
    }

    @Test
    public void deckNameIsCleanAndHasItsOwnNumber() {
        assertEquals("Inglês::Phrasal verbs", AnkiPackage.cleanDeck("  Inglês ::  Phrasal   verbs :: "));
        assertEquals(AnkiPackage.DECK, AnkiPackage.cleanDeck(" :: "));
        assertEquals(AnkiPackage.DECK, AnkiPackage.cleanDeck(null));
        assertEquals(AnkiPackage.DECK_ID, AnkiPackage.deckId(AnkiPackage.DECK));
        assertEquals(1615028492535L, AnkiPackage.deckId("Inglês"));
    }

    @Test
    public void sameCardKeepsItsTimeAndAChangedOneGetsNewer() {
        JSONObject sent = new JSONObject();
        AnkiPackage.Card a = new AnkiPackage.Card("x", "f", "b"), b = new AnkiPackage.Card("x", "f", "outra");
        AnkiPackage.stamp(Collections.singletonList(a), sent, 100);
        assertEquals(100, a.mod);
        AnkiPackage.stamp(Collections.singletonList(a), sent, 200);
        assertEquals(100, a.mod);
        AnkiPackage.stamp(Collections.singletonList(b), sent, 50);
        assertEquals("relógio atrasado", 101, b.mod);
    }

    @Test
    public void packageHasOneNoteTypeWithFrontAndBackNoTagsAndTheAudio() throws Exception {
        File dir = new File(ApplicationProvider.getApplicationContext().getCacheDir(), "anki-teste");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        byte[] mp3 = "ID3 de mentira".getBytes(StandardCharsets.UTF_8);
        List<AnkiPackage.Card> cards = Arrays.asList(AnkiPackage.cardOf(phrase("uid-1"), "a.mp3"), AnkiPackage.cardOf(phrase("uid-2"), ""));
        AnkiPackage.stamp(cards, new JSONObject(), 1700000000L);
        File out = new File(dir, "t.apkg");
        AnkiPackage.write(out, cards, Collections.singletonList(new AnkiPackage.Media("a.mp3", () -> mp3)), 1700000000000L, AnkiPackage.DECK);
        assertFalse("o banco temporário sai", new File(out.getPath() + ".anki2").exists());
        Map<String, byte[]> files = unzip(new FileInputStream(out));
        assertEquals(new java.util.TreeSet<>(Arrays.asList("0", "collection.anki2", "media")), new java.util.TreeSet<>(files.keySet()));
        assertEquals("{\"0\":\"a.mp3\"}", new String(files.get("media"), StandardCharsets.UTF_8));
        assertArrayEquals(mp3, files.get("0"));
        SQLiteDatabase db = collection(dir, files);
        try (Cursor c = db.rawQuery("SELECT guid, mid, tags, flds, mod FROM notes ORDER BY id", null)) {
            assertEquals(2, c.getCount());
            c.moveToFirst();
            assertEquals("uid-1", c.getString(0));
            assertEquals(AnkiPackage.MODEL_ID, c.getLong(1));
            assertEquals("", c.getString(2));
            assertEquals(HTML + " [sound:a.mp3]\u001fTenho que ir &amp; até mais!", c.getString(3));
            assertEquals(1700000000L, c.getLong(4));
        }
        try (Cursor c = db.rawQuery("SELECT count(*), min(did), max(did) FROM cards", null)) {
            c.moveToFirst();
            assertEquals(2, c.getInt(0));
            assertEquals(AnkiPackage.DECK_ID, c.getLong(1));
            assertEquals(AnkiPackage.DECK_ID, c.getLong(2));
        }
        db.close();
        JSONObject m = AnkiPackage.models().getJSONObject(String.valueOf(AnkiPackage.MODEL_ID));
        assertEquals(2, m.getJSONArray("flds").length());
        assertEquals("Front", m.getJSONArray("flds").getJSONObject(0).getString("name"));
        assertEquals("Back", m.getJSONArray("flds").getJSONObject(1).getString("name"));
        assertEquals(1, m.getJSONArray("tmpls").length());
        assertEquals("{{Front}}", m.getJSONArray("tmpls").getJSONObject(0).getString("qfmt"));
        assertEquals("{{Back}}", m.getJSONArray("tmpls").getJSONObject(0).getString("afmt"));
        // Para conferir com o Anki de verdade, fora do teste
        String keep = System.getenv("ANKI_OUT");
        if (keep != null) try (FileOutputStream o = new FileOutputStream(keep); InputStream in = new FileInputStream(out)) {
            o.write(AudioStore.readAll(in));
        }
    }

    private static void clearPackages(Context ctx) {
        // Cada teste tem a própria pasta temporária, e o FileProvider guarda a do primeiro
        Map<?, ?> roots = org.robolectric.util.ReflectionHelpers.getStaticField(androidx.core.content.FileProvider.class, "sCache");
        roots.clear();
        File[] old = new File(ctx.getCacheDir(), "anki").listFiles();
        if (old != null) for (File f : old) assertTrue(f.delete());
    }

    /** No gerador: o ▶ gera o áudio e toca; o Anki leva o exemplo com o áudio, mesmo sem ter tocado. */
    @Test
    public void examplePlaysAndGoesToAnkiAlwaysWithAudio() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        Prefs prefs = Prefs.get(ctx);
        prefs.setAnimations(false);
        prefs.setLastUpdateCheck(System.currentTimeMillis());
        AiAudioTest.useTestKey();
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(ds -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(1500, 0));
        PhraseAudio audio = PhraseAudio.get(ctx);
        ElevenLabs.Http realTts = audio.http;
        audio.http = new FakeEleven();
        AiAudioTest.clearAudio(ctx);
        OpenAi.Http realGpt = OpenAi.http;
        OpenAi.http = new FakeOpenAi();
        prefs.setGptKey(FakeOpenAi.KEY);
        prefs.setExamplesEnabled(true);
        prefs.setExamplesMark("b");
        clearPackages(ctx);
        try (ActivityScenario<ExamplesActivity> sc = ActivityScenario.launch(ExamplesActivity.class)) {
            sc.onActivity(a -> {
                ((android.widget.EditText) a.findViewById(R.id.termInput)).setText("back away");
                a.findViewById(R.id.btnGenerate).performClick();
                android.view.ViewGroup list = a.findViewById(R.id.resultsList);
                AiAudioTest.waitFor(() -> list.getChildCount() > 2);
                android.view.View first = list.getChildAt(1), second = list.getChildAt(2);
                // Sem a voz: explica, sem gerar nada
                first.findViewWithTag("anki").performClick();
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
                AlertDialog off = (AlertDialog) ShadowDialog.getLatestDialog();
                assertTrue(((TextView) off.findViewById(android.R.id.message)).getText().toString().contains("ElevenLabs"));
                off.dismiss();
                prefs.setElevenKey(FakeEleven.KEY);
                prefs.setTtsVoice("voz-sarah", "Sarah");
                prefs.setTtsEnabled(true);
                first.findViewWithTag("play").performClick();
                AiAudioTest.waitFor(() -> "Parar".contentEquals(first.findViewWithTag("play").getContentDescription()));
                assertTrue(audio.has("The dog barked, so I backed away."));
                first.findViewWithTag("play").performClick();
                assertEquals("Ouvir o exemplo", first.findViewWithTag("play").getContentDescription().toString());
                String text = "He backed away from the snake.";
                assertFalse(audio.has(text));
                second.findViewWithTag("anki").performClick();
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
                AlertDialog d = (AlertDialog) ShadowDialog.getLatestDialog();
                ((android.widget.EditText) d.getWindow().getDecorView().findViewWithTag("deckName")).setText("Exemplos");
                d.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
                Intent[] got = {null};
                AiAudioTest.waitFor(() -> (got[0] = Shadows.shadowOf(a).getNextStartedActivity()) != null);
                assertEquals(AnkiSender.ANKIDROID, got[0].getPackage());
                assertTrue(audio.has(text));
                try {
                    File[] made = new File(ctx.getCacheDir(), "anki").listFiles();
                    assertEquals(1, made.length);
                    Map<String, byte[]> files = unzip(new FileInputStream(made[0]));
                    assertArrayEquals(audio.bytes(text), files.get("0"));
                    SQLiteDatabase c = collection(ctx.getCacheDir(), files);
                    try (Cursor q = c.rawQuery("SELECT flds FROM notes", null)) {
                        assertEquals(1, q.getCount());
                        q.moveToFirst();
                        assertTrue(q.getString(0), q.getString(0).startsWith("He <b>backed away</b> from the snake. [sound:rascunho-"));
                        assertTrue(q.getString(0), q.getString(0).contains("/ˌbæk əˈweɪ/") && q.getString(0).contains("To move backward from something, often because you are afraid."));
                    }
                    c.close();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        } finally {
            audio.http = realTts;
            OpenAi.http = realGpt;
            prefs.setTtsEnabled(false);
            prefs.setTtsVoice("", "");
            prefs.setElevenKey(null);
            prefs.setExamplesEnabled(false);
            prefs.setExamplesMark("u");
            prefs.setGptKey(null);
            App.skipNextLock = false;
        }
    }

    /** O botão do Anki: gera o áudio que falta e abre no AnkiDroid só as frases traduzidas. */
    @Test
    public void buttonMakesTheMissingAudioAndOpensAnkiDroid() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        Prefs prefs = Prefs.get(ctx);
        prefs.setAnimations(false);
        prefs.setLastUpdateCheck(System.currentTimeMillis());
        PhraseDb db = PhraseDb.get(ctx);
        for (Phrase p : db.active()) db.setStatus(p.id, Phrase.DELETED, System.currentTimeMillis());
        String with = "Break a leg " + System.nanoTime(), without = "No translation " + System.nanoTime();
        long id = db.insert(GptTest.rich(with, "leg", "b"), with, 1000), id2 = db.insert(GptTest.rich(without), without, 2000);
        db.setExtra(id, "tr", "[{\"e\":\"" + with + "\",\"p\":\"Boa sorte\",\"x\":0},{\"t\":\"Boa sorte\"}]", 1500);
        String uid = db.find(id).uid;
        AiAudioTest.useTestKey();
        PhraseAudio audio = PhraseAudio.get(ctx);
        ElevenLabs.Http real = audio.http;
        audio.http = new FakeEleven();
        prefs.setAudioFolderAsked();
        clearPackages(ctx);
        prefs.setElevenKey(FakeEleven.KEY);
        prefs.setTtsVoice("voz-sarah", "Sarah");
        prefs.setTtsEnabled(true);
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
                a.findViewById(R.id.btnAnki).performClick();
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
                AlertDialog d = (AlertDialog) ShadowDialog.getLatestDialog();
                String msg = ((TextView) d.findViewById(android.R.id.message)).getText().toString();
                android.widget.EditText deck = d.getWindow().getDecorView().findViewWithTag("deckName");
                assertEquals(AnkiPackage.DECK, deck.getText().toString());
                deck.setText("Inglês::Verbos");
                assertTrue(msg, msg.startsWith("1 frase vai virar card") && msg.contains("1 frase sem tradução fica de fora") && msg.contains("1 áudio ainda não existe"));
                d.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
                Intent[] got = {null};
                AiAudioTest.waitFor(() -> (got[0] = Shadows.shadowOf(a).getNextStartedActivity()) != null);
                assertEquals(Intent.ACTION_VIEW, got[0].getAction());
                assertEquals(AnkiSender.ANKIDROID, got[0].getPackage());
                assertEquals("application/apkg", got[0].getType());
                assertTrue((got[0].getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
                assertTrue(audio.has(with));
                assertFalse("só o que vai para o Anki gasta créditos", audio.has(without));
                File[] made = new File(ctx.getCacheDir(), "anki").listFiles();
                assertEquals(1, made.length);
                try {
                    Map<String, byte[]> files = unzip(new FileInputStream(made[0]));
                    String name = new JSONObject(new String(files.get("media"), StandardCharsets.UTF_8)).getString("0");
                    assertArrayEquals(audio.bytes(with), files.get("0"));
                    SQLiteDatabase c = collection(ctx.getCacheDir(), files);
                    try (Cursor q = c.rawQuery("SELECT guid, flds FROM notes", null)) {
                        assertEquals(1, q.getCount());
                        q.moveToFirst();
                        assertEquals(uid, q.getString(0));
                        assertEquals(with.replace("leg", "<b>leg</b>") + " [sound:" + name + "]\u001fBoa sorte", q.getString(1));
                    }
                    try (Cursor q = c.rawQuery("SELECT did FROM cards", null)) {
                        q.moveToFirst();
                        assertEquals(AnkiPackage.deckId("Inglês::Verbos"), q.getLong(0));
                    }
                    c.close();
                    assertEquals("o próximo envio já vem com ele", "Inglês::Verbos", prefs.ankiDecks().get(0));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        } finally {
            audio.http = real;
            prefs.setTtsEnabled(false);
            prefs.setTtsVoice("", "");
            prefs.setElevenKey(null);
            App.skipNextLock = false;
            db.setStatus(id, Phrase.DELETED, System.currentTimeMillis());
            db.setStatus(id2, Phrase.DELETED, System.currentTimeMillis());
        }
    }
}
