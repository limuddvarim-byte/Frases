package com.rascunhodefrases.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.net.Uri;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;

import androidx.test.core.app.ApplicationProvider;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.io.File;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.List;

import javax.crypto.spec.SecretKeySpec;

/** Pedidos para a IA (revisar e significado do negrito) e áudio das frases com o ElevenLabs. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@LooperMode(LooperMode.Mode.PAUSED)
public class AiAudioTest {
    private Context ctx;
    private Prefs prefs;
    private FakeEleven fake;

    static void useTestKey() {
        if (SecretStore.testKey != null) return;
        byte[] k = new byte[32];
        new SecureRandom().nextBytes(k);
        SecretStore.testKey = new SecretKeySpec(k, "AES");
    }

    /** Volta a guardar dentro do app e apaga os áudios guardados (a pasta é a mesma em todos os testes). */
    static void clearAudio(Context ctx) {
        PhraseAudio audio = PhraseAudio.get(ctx);
        if (!audio.inApp()) {
            boolean[] back = {false};
            audio.setFolder(null, (n, e, k) -> back[0] = true);
            waitFor(() -> back[0]);
        }
        Prefs.get(ctx).setAudioFolder("", "");
        File[] files = audio.inAppDir().listFiles();
        //noinspection ResultOfMethodCallIgnored
        if (files != null) for (File f : files) f.delete();
        boolean[] done = {false};
        audio.refresh(() -> done[0] = true);
        waitFor(() -> done[0]);
    }

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
        prefs = Prefs.get(ctx);
        useTestKey();
        fake = new FakeEleven();
        PhraseAudio.get(ctx).http = fake;
        clearAudio(ctx);
    }

    @After
    public void tearDown() {
        prefs.setElevenKey(null);
        prefs.setTtsVoice("", "");
    }

    static String rich(String text, String... bold) {
        SpannableStringBuilder sb = new SpannableStringBuilder(text);
        for (String w : bold) {
            int a = text.indexOf(w);
            sb.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), a, a + w.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return SpanCodec.encode(sb);
    }

    // A mesma frase de exemplo e os mesmos textos esperados estão no teste do computador (desktop/test/tts.test.js)
    private static final String SAMPLE = rich("I really look forward to seeing you\nnext week", "look forward");

    @Test
    public void reviewPromptIsInEnglishAndAsksForEnglish() {
        assertEquals(String.join("\n",
                "Please proofread this English sentence. Correct any grammar, spelling and punctuation mistakes, if there are any, keeping my original meaning and wording as much as possible.",
                "",
                "Sentence: \"I really look forward to seeing you next week\"",
                "",
                "Reply only in English, in this format:",
                "Corrected sentence: (the corrected sentence, or the same sentence if it is already correct)",
                "Changes: (each change with a short explanation of why it was needed, or \"No mistakes found.\")"),
                AiPrompts.reviewPrompt(SAMPLE));
    }

    @Test
    public void meaningPromptAsksToFixWrongOrIncompleteExpression() {
        assertEquals(Arrays.asList("look forward"), AiPrompts.boldParts(SAMPLE));
        assertEquals("I really **look forward** to seeing you next week", AiPrompts.withBoldMarks(SAMPLE));
        assertEquals(String.join("\n",
                "I am learning English. In the sentence below, I marked in bold the expression I want to understand: \"look forward\".",
                "",
                "Sentence: \"I really **look forward** to seeing you next week\"",
                "",
                "Please:",
                "1. Check whether the bold expression is correct and complete as used in this sentence. If it is wrong or incomplete (for example, a missing word or particle, or the wrong preposition), correct it and show the full expression and the corrected sentence.",
                "2. Explain what it means in this context, in simple English.",
                "3. Give 2 more example sentences using it with the same meaning.",
                "",
                "Reply only in English."),
                AiPrompts.meaningPrompt(SAMPLE));
    }

    @Test
    public void meaningPromptWithTwoExpressions() {
        String p = AiPrompts.meaningPrompt(rich("He gave up smoking and took up running", "gave up", "took up"));
        assertTrue(p.contains("the expressions I want to understand: \"gave up\" and \"took up\"."));
        assertTrue(p.contains("Sentence: \"He **gave up** smoking and **took up** running\""));
        assertTrue(p.contains("Check whether each bold expression is correct"));
        assertTrue(p.contains("Explain what each one means"));
        assertFalse(AiPrompts.hasBold(rich("a b c")));
        assertTrue(AiPrompts.hasBold(SAMPLE));
    }

    @Test
    public void chatGptAndClaudeGetThePromptInTheAddress() {
        String prompt = AiPrompts.reviewPrompt(SAMPLE);
        AiPrompts.Target gpt = AiPrompts.TARGETS[0], claude = AiPrompts.TARGETS[1], gemini = AiPrompts.TARGETS[2];
        assertEquals("com.openai.chatgpt", gpt.pkg);
        assertEquals("com.anthropic.claude", claude.pkg);
        assertEquals("com.google.android.apps.bard", gemini.pkg);
        Uri g = Uri.parse(gpt.webUrl(prompt));
        assertEquals("chatgpt.com", g.getHost());
        assertEquals(prompt, g.getQueryParameter("q"));
        Uri c = Uri.parse(claude.webUrl(prompt));
        assertEquals("/new", c.getPath());
        assertEquals(prompt, c.getQueryParameter("q"));
        assertEquals("https://gemini.google.com/app", gemini.webUrl(prompt));
        assertFalse(gemini.prefills);
    }

    @Test
    public void elevenLabsVoicesLibraryAddAndSpeak() throws Exception {
        List<ElevenLabs.Voice> voices = ElevenLabs.listVoices(fake, FakeEleven.KEY);
        assertEquals("voz-sarah", voices.get(0).id);
        assertEquals("voz-george", voices.get(1).id);
        assertEquals("feminina · jovem · americano · confident · entertainment tv", voices.get(0).info);
        assertEquals("masculina · meia-idade · britânico · warm · narrative story", voices.get(1).info);
        assertEquals("/v2/voices", fake.last().path);
        assertEquals("100", fake.last().param("page_size"));

        ElevenLabs.Page lib = ElevenLabs.searchLibrary(fake, FakeEleven.KEY, "calm", 0);
        assertEquals(1, lib.voices.size());
        ElevenLabs.Voice maya = lib.voices.get(0);
        assertEquals("lib-maya", maya.id);
        assertEquals("dono-1", maya.ownerId);
        assertTrue(maya.fromLibrary());
        assertFalse(maya.added);
        assertEquals("feminina · jovem · americano · calm · informative educational", maya.info);
        assertEquals("en", fake.last().param("language"));
        assertEquals("calm", fake.last().param("search"));

        String id = ElevenLabs.addLibraryVoice(fake, FakeEleven.KEY, "dono-1", "lib-maya", "Maya");
        assertEquals("lib-maya-na-conta", id);
        assertEquals("Maya", new JSONObject(fake.last().body).getString("new_name"));

        byte[] audio = ElevenLabs.speak(fake, FakeEleven.KEY, id, "  Hello,\n  world  ");
        assertTrue(audio.length > 100);
        FakeEleven.Call call = fake.last();
        assertEquals("/v1/text-to-speech/lib-maya-na-conta", call.path);
        assertEquals("mp3_44100_128", call.param("output_format"));
        JSONObject body = new JSONObject(call.body);
        assertEquals("Hello, world", body.getString("text"));
        assertEquals("eleven_multilingual_v2", body.getString("model_id"));
    }

    @Test
    public void elevenLabsErrorsInPortuguese() {
        try {
            ElevenLabs.listVoices(fake, "chave-errada");
            fail();
        } catch (ElevenLabs.TtsException e) {
            assertTrue(e.keyProblem);
            assertTrue(e.getMessage().contains("recusou a chave"));
        }
        try {
            ElevenLabs.listVoices(fake, "");
            fail();
        } catch (ElevenLabs.TtsException e) {
            assertTrue(e.keyProblem);
        }
        assertTrue(ElevenLabs.errorFrom(401, "{\"detail\":{\"status\":\"quota_exceeded\",\"message\":\"This request exceeds your quota.\"}}").getMessage().contains("créditos do ElevenLabs acabaram"));
        assertTrue(ElevenLabs.errorFrom(401, "{\"detail\":{\"status\":\"missing_permissions\",\"message\":\"x\"}}").getMessage().contains("não tem uma permissão que o app precisa"));
        assertTrue(ElevenLabs.errorFrom(400, "{\"detail\":{\"status\":\"voice_not_found\",\"message\":\"x\"}}").getMessage().contains("Escolha outra"));
        assertTrue(ElevenLabs.errorFrom(402, "{\"detail\":{\"status\":\"free_users_not_allowed\",\"message\":\"Free users cannot use library voices via the API\"}}").getMessage().contains("plano grátis"));
        assertTrue(ElevenLabs.errorFrom(429, "{\"detail\":{\"status\":\"too_many_concurrent_requests\",\"message\":\"busy\"}}").getMessage().contains("Tente de novo"));
        assertEquals("ElevenLabs: field required", ElevenLabs.errorFrom(422, "{\"detail\":[{\"msg\":\"field required\"}]}").getMessage());
        assertTrue(ElevenLabs.errorFrom(500, "<html>").getMessage().contains("problemas agora"));
    }

    @Test
    public void keyWithoutVoicesPermissionSaysWhatToTurnOn() {
        try {
            ElevenLabs.listVoices(fake, FakeEleven.NO_VOICES_KEY);
            fail();
        } catch (ElevenLabs.TtsException e) {
            assertTrue(e.keyProblem);
            assertTrue(e.getMessage(), e.getMessage().contains("foi reconhecida, mas não tem a permissão Voices (leitura)"));
            assertTrue(e.getMessage().contains("Developers → API Keys"));
            assertFalse(e.getMessage().contains("recusou"));
        }
        // Mesmo sem o código, pela mensagem
        assertTrue(ElevenLabs.errorFrom(403, "{\"detail\":{\"message\":\"Missing permission text_to_speech for this API key\"}}").getMessage().contains("não tem a permissão Text to Speech"));
        // Chave recusada mostra o que o ElevenLabs disse
        assertTrue(ElevenLabs.errorFrom(401, "{\"detail\":{\"status\":\"invalid_api_key\",\"message\":\"Invalid API key\"}}").getMessage().contains("recusou a chave (“Invalid API key”)"));
    }

    /**
     * O Android usa o ICU nas expressões regulares, que não aceita (?U) nem UNICODE_CHARACTER_CLASS: o app
     * fecha no celular, mas nos testes (Java do computador) funciona. Por isso, nada disso no código do app.
     */
    @Test
    public void noRegexFlagsThatCrashOnAndroid() throws Exception {
        java.nio.file.Path root = java.nio.file.Paths.get("src/main/java");
        assertTrue("rodar a partir da pasta app", java.nio.file.Files.isDirectory(root));
        List<java.nio.file.Path> files;
        try (java.util.stream.Stream<java.nio.file.Path> w = java.nio.file.Files.walk(root)) {
            files = w.filter(f -> f.toString().endsWith(".java")).collect(java.util.stream.Collectors.toList());
        }
        assertTrue(files.size() > 10);
        for (java.nio.file.Path f : files) {
            List<String> lines = java.nio.file.Files.readAllLines(f, java.nio.charset.StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i).trim();
                if (line.startsWith("*") || line.startsWith("//") || line.startsWith("/*")) continue;
                assertFalse(f.getFileName() + ":" + (i + 1) + " usa (?U)", line.contains("(?U"));
                assertFalse(f.getFileName() + ":" + (i + 1) + " usa UNICODE_CHARACTER_CLASS", line.contains("UNICODE_CHARACTER_CLASS"));
            }
        }
    }

    @Test
    public void specialSpacesBecomeOneSpaceLikeOnTheComputer() {
        assertEquals("a b c d", AiPrompts.oneLine("  a\u00A0\u00A0b\u3000c\u2028d\n\t "));
        assertEquals("", AiPrompts.oneLine(" \n\u00A0 "));
        assertEquals("Hello world", ElevenLabs.spokenText("\uFEFFHello\r\n world\u202F"));
        // Mesmo arquivo de áudio que o computador calcula para "Hello world"
        assertEquals("f2d0b2ea30272f3c459b07d52646267b", ElevenLabs.audioKey("voz-sarah", "\u00A0Hello\u3000world\n"));
        assertEquals("I really **look forward** to it", AiPrompts.withBoldMarks(rich("I really\u00A0look forward\u00A0to it", "look forward\u00A0")));
        assertTrue(AiPrompts.reviewPrompt(rich("Hi\u00A0there\nfriend")).contains("Sentence: \"Hi there friend\""));
    }

    @Test
    public void pastedKeyIsCleaned() {
        assertEquals("sk_abc123", ElevenLabs.cleanKey("  sk_abc123\n"));
        assertEquals("sk_abc123", ElevenLabs.cleanKey("\u200Bsk_abc\u200D123\uFEFF"));
        assertEquals("sk_abc123", ElevenLabs.cleanKey("“sk_abc 123”"));
        assertEquals("sk_abc123", ElevenLabs.cleanKey("'sk_abc123'"));
        assertEquals("", ElevenLabs.cleanKey(null));
    }

    @Test
    public void previewOnlyFromKnownHosts() throws Exception {
        assertTrue(ElevenLabs.fetchPreview(fake, "https://storage.googleapis.com/eleven-public-prod/teste/sarah.mp3").length > 100);
        for (String bad : new String[]{"https://exemplo.com/x.mp3", "http://storage.googleapis.com/x.mp3", "https://storage.googleapis.com.exemplo.com/x.mp3"}) {
            try {
                ElevenLabs.fetchPreview(fake, bad);
                fail(bad);
            } catch (ElevenLabs.TtsException expected) {
                // recusado
            }
        }
    }

    @Test
    public void audioFileNameMatchesTheDesktopApp() {
        // Mesmo valor que o app do computador calcula (main/tts.js audioKey)
        assertEquals("f2d0b2ea30272f3c459b07d52646267b", ElevenLabs.audioKey("voz-sarah", "Hello   world"));
        assertEquals(ElevenLabs.audioKey("v", "Hello world"), ElevenLabs.audioKey("v", " Hello\nworld "));
        assertFalse(ElevenLabs.audioKey("v1", "Hello").equals(ElevenLabs.audioKey("v2", "Hello")));
    }

    @Test
    public void audioOnlyWithKeyAndVoice() {
        assertFalse(prefs.ttsOn());
        prefs.setTtsEnabled(true);
        assertFalse("sem voz não liga", prefs.ttsEnabled());
        assertTrue(prefs.setElevenKey(FakeEleven.KEY));
        assertEquals(FakeEleven.KEY, prefs.elevenKey());
        prefs.setTtsVoice("voz-sarah", "Sarah");
        prefs.setTtsEnabled(true);
        assertTrue(prefs.ttsOn());
        assertEquals("Sarah", prefs.ttsVoiceName());
        // Sem a chave, desliga
        prefs.setElevenKey(null);
        assertFalse(prefs.hasElevenKey());
        assertFalse(prefs.ttsOn());
        assertFalse(prefs.ttsEnabled());
        // Sem voz, desliga
        prefs.setElevenKey(FakeEleven.KEY);
        prefs.setTtsEnabled(true);
        prefs.setTtsVoice("", "");
        assertFalse(prefs.ttsEnabled());
        // A chave fica criptografada
        assertFalse(ctx.getSharedPreferences("secure", Context.MODE_PRIVATE).getAll().toString().contains(FakeEleven.KEY));
    }

    /** Espera o trabalho em segundo plano e roda o que ele mandou para a tela. */
    static void waitFor(java.util.function.BooleanSupplier done) {
        long end = System.currentTimeMillis() + 10_000;
        while (!done.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("demorou demais");
            try {
                Thread.sleep(15);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

    /** Ouve o download de todas as frases: progresso e resultado. */
    static final class Batch implements PhraseAudio.BatchListener {
        int progress;
        Object[] finished = new Object[6];

        @Override
        public void onProgress(int done, int total) {
            progress = done;
        }

        @Override
        public void onFinished(int made, int missing, boolean cancelled, String error, boolean keyProblem, boolean folderProblem) {
            finished = new Object[]{made, missing, cancelled, error, keyProblem, folderProblem};
        }

        boolean done() {
            return finished[0] != null;
        }

        void reset() {
            finished = new Object[6];
        }
    }

    private static void writeBytes(File f, byte[] b) {
        //noinspection ResultOfMethodCallIgnored
        f.getParentFile().mkdirs();
        try {
            java.nio.file.Files.write(f.toPath(), b);
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static List<String> namesIn(File dir) {
        String[] n = dir.list();
        List<String> out = new java.util.ArrayList<>(n == null ? java.util.Collections.emptyList() : Arrays.asList(n));
        java.util.Collections.sort(out);
        return out;
    }

    @Test
    public void downloadAllMakesOneMp3PerPhraseNamedAfterIt() {
        PhraseAudio audio = PhraseAudio.get(ctx);
        prefs.setElevenKey(FakeEleven.KEY);
        prefs.setTtsVoice("voz-sarah", "Sarah");
        prefs.setTtsEnabled(true);
        assertTrue(audio.on());
        assertTrue(audio.inApp());
        assertEquals("Dentro do app", audio.folderLabel());

        Batch b = new Batch();
        audio.setBatchListener(b);
        File dir = audio.inAppDir();
        // Um áudio de uma frase que não está mais na lista (aprendida ou apagada)
        File gone = new File(dir, ElevenLabs.audioFileName("voz-sarah", "Old phrase"));
        writeBytes(gone, new byte[]{1, 2, 3});
        // Um áudio guardado do jeito antigo (com um código no nome): vira arquivo com o texto, sem gastar créditos
        File legacy = new File(dir, ElevenLabs.audioKey("voz-sarah", "It's not rocket science") + ".mp3");
        writeBytes(legacy, new byte[]{4, 5, 6});
        List<String> texts = Arrays.asList("Break a leg", "It's not rocket science", "Break  a leg");
        assertFalse(audio.allCached(texts));
        audio.downloadAll(texts);
        assertTrue(audio.batchRunning());
        waitFor(b::done);
        assertEquals(2, b.finished[0]);
        assertEquals(2, b.finished[1]);
        assertEquals(false, b.finished[2]);
        assertNull(b.finished[3]);
        assertEquals(2, b.progress);
        assertFalse(audio.batchRunning());
        assertTrue(audio.allCached(texts));
        assertEquals("só a frase sem áudio gastou créditos", 1, fake.count("/v1/text-to-speech/"));
        assertEquals(Arrays.asList(
                ElevenLabs.audioFileName("voz-sarah", "Break a leg"),
                ElevenLabs.audioFileName("voz-sarah", "It's not rocket science"),
                ElevenLabs.audioFileName("voz-sarah", "Old phrase")), namesIn(dir));
        assertTrue("nada é apagado", gone.exists());
        assertTrue(namesIn(dir).get(0).startsWith("Break a leg - "));

        // De novo: nada a baixar
        b.reset();
        audio.downloadAll(texts);
        waitFor(b::done);
        assertEquals(0, b.finished[0]);
        assertEquals(0, b.finished[1]);
        assertEquals(1, fake.count("/v1/text-to-speech/"));

        // Apagado por fora (no app de arquivos): depois de reler a pasta, baixa de novo
        assertTrue(new File(dir, ElevenLabs.audioFileName("voz-sarah", "Break a leg")).delete());
        boolean[] read = {false};
        audio.refresh(() -> read[0] = true);
        waitFor(() -> read[0]);
        assertFalse(audio.has("Break a leg"));

        // Créditos acabaram: para no erro, com a mensagem em português
        b.reset();
        audio.downloadAll(Arrays.asList("Break a leg", "My quota phrase", "Third phrase"));
        waitFor(b::done);
        assertEquals(1, b.finished[0]);
        assertTrue(((String) b.finished[3]).contains("créditos"));
        assertEquals(false, b.finished[4]);
        assertEquals(false, b.finished[5]);

        // Outra voz: outro áudio
        prefs.setTtsVoice("voz-george", "George");
        assertFalse(audio.has("Break a leg"));
        audio.setBatchListener(null);
    }

    // Os mesmos exemplos estão no teste do computador (desktop/test/tts.test.js NAME_SAMPLES)
    @Test
    public void audioFileNameLikeOnTheComputer() {
        String[][] samples = {
                {"Break a leg", "Break a leg - 1aaf21b3.mp3"},
                {"  What's up?\n", "What's up - 048e863d.mp3"},
                {"a/b: c*d? \"e\" <f>|g\\h", "a b c d e f g h - 99ad4634.mp3"},
                {"...Hidden.  ", "Hidden - e74a6a7e.mp3"},
                {"", "frase - ae52d1a5.mp3"},
                {"This is a very long phrase that goes well beyond the eighty character limit for names", "This is a very long phrase that goes well beyond the eighty character limit for - 82134c6c.mp3"},
        };
        for (String[] s : samples) assertEquals(s[0], s[1], ElevenLabs.audioFileName("voz-sarah", s[0]));
        assertFalse(ElevenLabs.audioFileName("voz-george", "Break a leg").equals(ElevenLabs.audioFileName("voz-sarah", "Break a leg")));
        assertEquals("Break a leg - 1aaf21b3.mp3", ElevenLabs.audioFileName("voz-sarah", "Break   a\tleg"));
        // Corta antes de um emoji partido ao meio
        StringBuilder a79 = new StringBuilder();
        for (int i = 0; i < 79; i++) a79.append('a');
        assertEquals(a79.toString(), ElevenLabs.audioFileName("v", a79 + "\uD83D\uDE00b").split(" - ")[0]);
        assertTrue(ElevenLabs.isAudioFile("Break a leg - 1aaf21b3.mp3"));
        assertFalse(ElevenLabs.isAudioFile("my song.mp3"));
        assertFalse(ElevenLabs.isAudioFile("Break a leg - 1AAF21B3.mp3"));
    }

    @Test
    public void chosenFolderGetsTheAudiosAndTheOldOnesMoveThere() throws Exception {
        java.nio.file.Path tmp = java.nio.file.Files.createTempDirectory("pastas");
        FakeDocs.install(tmp.toFile());
        PhraseAudio audio = PhraseAudio.get(ctx);
        prefs.setElevenKey(FakeEleven.KEY);
        prefs.setTtsVoice("voz-sarah", "Sarah");
        prefs.setTtsEnabled(true);
        Batch b = new Batch();
        audio.setBatchListener(b);
        // Primeiro dentro do app
        audio.downloadAll(Arrays.asList("Break a leg"));
        waitFor(b::done);
        assertEquals(1, b.finished[0]);

        // Escolhe uma pasta do celular: o áudio vai para lá; outros arquivos da pasta ficam como estão
        Uri tree = FakeDocs.tree("Music/Rascunho de Frases");
        File folder = new File(tmp.toFile(), "Music/Rascunho de Frases");
        writeBytes(new File(folder, "my song.mp3"), new byte[]{9});
        Integer[] moved = {null};
        String[] err = {null};
        audio.setFolder(tree, (n, e, k) -> {
            moved[0] = n == null ? -1 : n;
            err[0] = e;
        });
        waitFor(() -> moved[0] != null);
        assertNull(err[0]);
        assertEquals(1, (int) moved[0]);
        assertFalse(audio.inApp());
        assertEquals(tree.toString(), prefs.audioFolder());
        assertEquals("Rascunho de Frases", audio.folderLabel());
        assertEquals(Arrays.asList(ElevenLabs.audioFileName("voz-sarah", "Break a leg"), "my song.mp3"), namesIn(folder));
        assertEquals(java.util.Collections.emptyList(), namesIn(audio.inAppDir()));
        assertTrue(audio.has("Break a leg"));

        // Os próximos áudios já vão para a pasta escolhida
        b.reset();
        audio.downloadAll(Arrays.asList("Break a leg", "It's not rocket science"));
        waitFor(b::done);
        assertEquals(1, b.finished[0]);
        assertNull(b.finished[3]);
        File made = new File(folder, ElevenLabs.audioFileName("voz-sarah", "It's not rocket science"));
        assertEquals(2048, made.length());
        assertEquals(3, namesIn(folder).size());

        // Relida a pasta (o app voltou para a tela), continua sabendo o que já tem
        boolean[] read = {false};
        audio.refresh(() -> read[0] = true);
        waitFor(() -> read[0]);
        assertTrue(audio.folderOk());
        assertTrue(audio.allCached(Arrays.asList("Break a leg", "It's not rocket science")));

        // A pasta foi apagada no app de arquivos: avisa, sem gastar créditos
        int spent = fake.count("/v1/text-to-speech/");
        File aside = new File(tmp.toFile(), "guardada");
        assertTrue(folder.renameTo(aside));
        b.reset();
        audio.downloadAll(Arrays.asList("Fourth phrase"));
        waitFor(b::done);
        assertEquals(true, b.finished[5]);
        assertEquals(spent, fake.count("/v1/text-to-speech/"));
        assertTrue(aside.renameTo(folder));

        // A pasta parou de aceitar arquivos: avisa para escolher outra
        FakeDocs.readOnly = true;
        b.reset();
        audio.downloadAll(Arrays.asList("Third phrase"));
        waitFor(b::done);
        assertEquals(0, b.finished[0]);
        assertEquals(true, b.finished[5]);
        assertTrue((String) b.finished[3], ((String) b.finished[3]).contains("Escolha a pasta de novo em Configurações → Áudio das frases"));
        FakeDocs.readOnly = false;

        // Voltar para dentro do app: os áudios voltam juntos
        moved[0] = null;
        audio.setFolder(null, (n, e, k) -> moved[0] = n == null ? -1 : n);
        waitFor(() -> moved[0] != null);
        assertEquals(2, (int) moved[0]);
        assertTrue(audio.inApp());
        assertEquals("", prefs.audioFolder());
        assertEquals(Arrays.asList("my song.mp3"), namesIn(folder));
        assertTrue(audio.allCached(Arrays.asList("Break a leg", "It's not rocket science")));
        audio.setBatchListener(null);
    }

    @Test
    public void folderThatOnlyReadsIsRefused() throws Exception {
        java.nio.file.Path tmp = java.nio.file.Files.createTempDirectory("pastas");
        FakeDocs.install(tmp.toFile());
        Uri tree = FakeDocs.tree("Outra");
        FakeDocs.readOnly = true;
        PhraseAudio audio = PhraseAudio.get(ctx);
        String[] err = {null};
        audio.setFolder(tree, (n, e, k) -> err[0] = e == null ? "" : e);
        waitFor(() -> err[0] != null);
        assertEquals("Não dá para salvar arquivos nessa pasta. Escolha outra.", err[0]);
        assertTrue(audio.inApp());
        FakeDocs.readOnly = false;
    }

    @Test
    public void pickingALibraryVoiceAddsItToTheAccount() {
        PhraseAudio audio = PhraseAudio.get(ctx);
        prefs.setElevenKey(FakeEleven.KEY);
        ElevenLabs.Page[] page = new ElevenLabs.Page[1];
        audio.library("calm", 0, (p, error, keyProblem) -> page[0] = p);
        waitFor(() -> page[0] != null);
        String[] picked = new String[1];
        audio.pick(page[0].voices.get(0), (id, error, keyProblem) -> picked[0] = id);
        waitFor(() -> picked[0] != null);
        assertEquals("lib-maya-na-conta", picked[0]);
        assertEquals("lib-maya-na-conta", prefs.ttsVoiceId());
        assertEquals("Maya - calm teacher", prefs.ttsVoiceName());

        // Chave errada: avisa que o problema é a chave
        String[] err = new String[1];
        boolean[] key = new boolean[1];
        audio.checkKey("chave-errada-1234567890", (v, error, keyProblem) -> {
            err[0] = error;
            key[0] = keyProblem;
        });
        waitFor(() -> err[0] != null);
        assertTrue(key[0]);
    }
}
