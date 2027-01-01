package com.rascunhodefrases.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;

import androidx.test.core.app.ApplicationProvider;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * ChatGPT pela API da OpenAI: revisão, tradução embaixo de cada parte, meaning e consumo de tokens.
 * As mesmas regras e instruções do teste do computador (desktop/test/gpt.test.js).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@LooperMode(LooperMode.Mode.PAUSED)
public class GptTest {
    /** O mesmo valor do teste do computador: as instruções têm de ser idênticas nos dois apps. */
    private static final String GPT_PROMPTS_HASH = "868c33203327e67a";
    /** Identificador de expressões e Selecionador de contexto: o mesmo valor do teste do computador. */
    private static final String CONTEXT_PROMPTS_HASH = "840a04585eea43ee";
    /** Resumo das instruções do gerador de exemplos (o mesmo no teste do computador). */
    private static final String EXAMPLES_PROMPT_HASH = "83bd2810933cb400", EXAMPLES_CHECK_HASH = "3e81714ff59bf679";

    private Context ctx;
    private Prefs prefs;
    private FakeOpenAi fake;
    private OpenAi.Http real;
    private final List<OpenAi.Usage> used = java.util.Collections.synchronizedList(new ArrayList<>());
    private final OpenAi.UsageListener usage = used::add;
    /** Frases criadas pelo teste: saem da lista no fim (o banco é o mesmo nos outros testes). */
    private final List<Long> made = new ArrayList<>();

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
        prefs = Prefs.get(ctx);
        AiAudioTest.useTestKey();
        // Do B2 em diante nem toda palavra precisa de explicação (as respostas de mentira são curtas)
        prefs.setLevel("B2");
        fake = new FakeOpenAi();
        real = OpenAi.http;
        OpenAi.http = fake;
        // As novas tentativas vêm na hora
        Gpt.tryWaits = new long[]{0, 0};
        prefs.resetGptUsage(0);
        prefs.setGptBalance(0);
    }

    @After
    public void tearDown() {
        PhraseDb db = PhraseDb.get(ctx);
        for (long id : made) db.setStatus(id, Phrase.DELETED, System.currentTimeMillis());
        OpenAi.http = real;
        Gpt.tryWaits = new long[]{1500, 5000};
        prefs.setExprEnabled(false);
        prefs.setCtxEnabled(false);
        prefs.setCtxLang("pt");
        prefs.setLevel("A1");
        prefs.setTranslateEnabled(false);
        prefs.setGptKey(null);
        prefs.setGptBalance(0);
        prefs.resetGptUsage(0);
    }

    static String rich(String text, Object... marks) {
        SpannableStringBuilder sb = new SpannableStringBuilder(text);
        for (int i = 0; i < marks.length; i += 2) {
            String w = (String) marks[i];
            int a = text.indexOf(w);
            Object span = "u".equals(marks[i + 1]) ? new UnderlineSpan() : new StyleSpan(android.graphics.Typeface.BOLD);
            sb.setSpan(span, a, a + w.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return SpanCodec.encode(sb);
    }

    private static String sha16(String s) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : d) hex.append(String.format("%02x", b));
        return hex.substring(0, 16);
    }

    // ---------- Pedidos ----------

    @Test
    public void requestsAlwaysUseTheModelWithATokenLimitAndTranslationsThinkFirst() throws Exception {
        TypoFixer.Result r = TypoFixer.review(FakeOpenAi.KEY, "I dont know what your talking about.", usage);
        assertEquals("I don't know what you're talking about.", r.corrected);
        assertEquals(2, r.fixes.size());
        assertEquals("apostrophe", r.fixes.get(0).kind);
        JSONObject b = fake.last().body;
        assertEquals("/v1/responses", fake.last().path);
        assertEquals("gpt-6-luna", b.getString("model"));
        assertEquals("gpt-6-luna", OpenAi.MODEL);
        assertEquals("none", b.getJSONObject("reasoning").getString("effort"));
        assertFalse(b.getBoolean("store"));
        assertTrue(b.getInt("max_output_tokens") <= 300);
        JSONObject format = b.getJSONObject("text").getJSONObject("format");
        assertEquals("json_schema", format.getString("type"));
        assertTrue(format.getBoolean("strict"));
        assertEquals(Gpt.SYSTEM_PROMPT, b.getString("instructions"));
        assertEquals("<phrase>I dont know what your talking about.</phrase>", b.getString("input"));
        // Os tokens gastos vão para o consumo
        assertEquals(1, used.size());
        assertTrue(used.get(0).input > 0 && used.get(0).output > 0);
        // A tradução e as explicações pensam antes de responder; o raciocínio ganha um espaço próprio no limite
        assertEquals("medium", Gpt.TRANSLATE.effort);
        assertEquals("medium", Gpt.TRANSLATE_CHECK.effort);
        assertEquals("low", Gpt.contextAsk("pt").effort);
        assertEquals("medium", Gpt.contextCheckAsk("pt").effort);
        assertEquals("low", Gpt.MEANING.effort);
        assertEquals("none", Gpt.EXAMPLES.effort);
        assertEquals("medium", Gpt.EXAMPLES_TEACH.effort);
        assertEquals("medium", Gpt.EXAMPLES_CHECK.effort);
        assertEquals(100 + OpenAi.REASONING_ROOM, OpenAi.buildRequest(Gpt.TRANSLATE, "x", 100, "medium").getInt("max_output_tokens"));
    }

    /** Modo estrito da OpenAI: todo objeto lista todas as propriedades em required e não aceita outras. */
    private static void assertStrict(JSONObject schema, String where) throws Exception {
        if ("object".equals(schema.optString("type"))) {
            assertFalse(where, schema.getBoolean("additionalProperties"));
            JSONObject props = schema.getJSONObject("properties");
            JSONArray req = schema.getJSONArray("required");
            assertEquals(where, props.length(), req.length());
            for (int i = 0; i < req.length(); i++) assertTrue(where, props.has(req.getString(i)));
            for (Iterator<String> it = props.keys(); it.hasNext(); ) {
                String k = it.next();
                assertStrict(props.getJSONObject(k), where + "." + k);
            }
        } else if ("array".equals(schema.optString("type"))) {
            assertStrict(schema.getJSONObject("items"), where + "[]");
        }
    }

    @Test
    public void responseFormatsFollowStrictMode() throws Exception {
        assertStrict(Gpt.reviewSchema(), "proofread");
        assertStrict(Gpt.translateSchema(), "gloss");
        assertStrict(Gpt.translateCheckSchema(), "gloss_check");
        assertStrict(Gpt.contextCheckSchema("pt"), "context_check");
        assertStrict(Gpt.contextCheckSchema("en"), "context_check");
        assertStrict(Gpt.meaningSchema(), "meaning");
    }

    @Test
    public void instructionsAreTheSameAsTheDesktopApp() throws Exception {
        assertEquals(GPT_PROMPTS_HASH, sha16(String.join("\n---\n", Gpt.SYSTEM_PROMPT, Gpt.TRANSLATE_PROMPT, Gpt.TRANSLATE_CHECK_PROMPT, Gpt.MEANING_PROMPT)));
        assertTrue(Gpt.TRANSLATE_PROMPT.contains("phrasal verb, idiom"));
        assertTrue(Gpt.MEANING_PROMPT.contains("simple English"));
    }

    @Test
    public void smallLimitsAndSomePhrasesAtTheSameTime() {
        assertEquals(4, Gpt.BATCH);
        // Blocos, frase natural e cada palavra explicada
        assertTrue(Gpt.translateLimit(Arrays.asList("I gotta take off now, see ya!")) < 1600);
        String[] many = new String[8];
        Arrays.fill(many, "xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx");
        assertTrue(Gpt.translateLimit(Arrays.asList(many)) <= 16000);
        assertTrue(Gpt.meaningLimit(Arrays.asList("take off")) <= 300);
        assertTrue(Gpt.reviewLimit("hi") <= 210);
    }

    /** O pedido de outra tradução tem as mesmas palavras no computador (gpt.test.js, "Refazer numa frase traduzida"). */
    private static final String ALT_INPUT_HASH = "1f7d375e92d0ac90";

    @Test
    public void alternativeTranslationAsksForAnotherMeaning() throws Exception {
        List<Gpt.Chunk> tr = Gpt.chunksFrom("[{\"e\":\"She saw\",\"p\":\"Ela viu\",\"x\":0},{\"e\":\"her  duck.\",\"p\":\"o pato\\ndela.\",\"x\":0},{\"t\":\"Ela viu o pato dela.\"}]");
        Gpt.Previous prev = Gpt.previousOf(tr);
        assertEquals("Ela viu o pato dela.", prev.t);
        assertEquals(2, prev.c.size());
        assertEquals("her duck.", prev.c.get(1)[0]);
        assertEquals("o pato dela.", prev.c.get(1)[1]);
        // Sem a frase natural guardada, vale o português dos blocos
        assertEquals("Ela viu o pato dela.", Gpt.previousOf(tr.subList(0, 2)).t);
        assertNull(Gpt.previousOf(null));
        assertNull(Gpt.previousOf(new ArrayList<>()));
        String input = Gpt.translateInput(Arrays.asList("Hi", "She saw her duck."), Arrays.asList(null, prev), null, "A1");
        assertTrue(input.startsWith("Level: A1\n1. Hi\n2. She saw her duck.\nLine 2 again: the learner asked for another translation"));
        assertTrue(input.contains("Previous: t: \"Ela viu o pato dela.\" c: \"She saw\" = \"Ela viu\"; \"her duck.\" = \"o pato dela.\". Give a different possible translation of line 2."));
        assertTrue(input.endsWith("Do not repeat the previous translation. Follow all the rules."));
        assertEquals(4, input.split("\n").length);
        // Sem tradução anterior, o pedido é o de sempre
        assertEquals("Level: C1\n1. Hi", Gpt.translateInput(Arrays.asList("Hi"), Arrays.asList((Gpt.Previous) null), null, "c1"));
        assertEquals(ALT_INPUT_HASH, sha16(input));
    }

    @Test
    public void sentTextIsOneLineWithBoldAndUnderlineMarked() {
        String c = rich("I gotta take off\nnow, see ya!", "take off", "b", "see ya", "u");
        assertEquals("I gotta **take off** now, **see ya**!", Gpt.lineFor(c));
        assertEquals("Level: A1\n1. Hi\n2. I gotta **take off** now, **see ya**!", Gpt.translateInput(Arrays.asList("Hi", Gpt.lineFor(c)), null, null, null));
        assertEquals("Sentence: I gotta **take off** now, **see ya**!\nExplain: **take off**; **see ya**", Gpt.meaningInput(c));
        assertNull(Gpt.meaningInput(rich("Nothing marked")));
    }

    @Test
    public void translationEachPhraseInItsOwnRequest() throws Exception {
        List<Gpt.Translated> got = Gpt.translateLines(FakeOpenAi.KEY,
                Arrays.asList("I don't know what you're talking about.", Gpt.lineFor(rich("I gotta take off now, see ya!", "take off", "b"))), null, "B2", usage);
        // Uma frase por pedido (sem misturar com as outras), e a conferência do sentido de cada uma
        assertEquals(2, fake.count("/v1/responses"));
        assertEquals(2, fake.checks().size());
        assertEquals(2, got.size());
        // Os blocos pela estrutura, a frase natural no fim e o "como entender"
        assertEquals("I don't know", got.get(0).c.get(0).e);
        assertEquals("Não sei", got.get(0).c.get(0).p);
        assertEquals("do que", got.get(0).c.get(1).p);
        assertFalse(got.get(0).c.get(2).x);
        assertTrue(got.get(0).c.get(3).whole);
        assertEquals("Não sei do que você está falando.", got.get(0).c.get(3).p);
        assertEquals("don't", got.get(0).n.get(0).w);
        assertEquals("talking about", got.get(0).n.get(1).w);
        assertEquals("take off", got.get(1).c.get(1).e);
        assertEquals("ir embora", got.get(1).c.get(1).p);
        assertTrue(got.get(1).c.get(1).x);
        assertEquals(5, got.get(1).c.size());
        assertEquals(2, got.get(1).n.size());
        assertEquals("gloss", fake.last().body.getJSONObject("text").getJSONObject("format").getString("name"));
        assertEquals(Gpt.TRANSLATE_PROMPT, fake.last().body.getString("instructions"));
    }

    @Test
    public void meaningInEnglishForEachHighlight() throws Exception {
        List<Gpt.Meaning> m = Gpt.meaning(FakeOpenAi.KEY, rich("I gotta take off now, see ya!", "take off", "u"), "A1", usage);
        assertEquals(1, m.size());
        assertEquals("take off", m.get(0).w);
        assertTrue(m.get(0).d.startsWith("To leave a place"));
        assertEquals("It's late, so I'm going to take off.", m.get(0).ex);
        try {
            Gpt.meaning(FakeOpenAi.KEY, rich("Nothing marked here"), "A1", usage);
            fail();
        } catch (OpenAi.AiException e) {
            assertTrue(e.getMessage().contains("negrito ou sublinhado"));
        }
    }

    @Test
    public void oddAnswersEmptyPartsLeaveAndMissingLinesStayUntranslated() throws Exception {
        JSONObject o = new JSONObject("{\"l\":[{\"i\":2,\"t\":\"Oi\",\"c\":[{\"e\":\"Hi\",\"p\":\"Oi\",\"x\":0},{\"e\":\"\",\"p\":\"\",\"x\":0}]},{\"i\":9,\"t\":\"\",\"c\":[]}]}");
        List<Gpt.Translated> got = Gpt.parseTranslation(o, Arrays.asList("Go", "Hi"));
        assertNull(got.get(0));
        assertEquals(2, got.get(1).c.size());
        assertTrue(got.get(1).c.get(1).whole);
        assertTrue("sem \"n\": nada a explicar", got.get(1).n.isEmpty());
        // "Como entender" com lixo: só fica o que tem a parte e a explicação
        JSONObject withNotes = new JSONObject("{\"l\":[{\"i\":1,\"t\":\"Oi\",\"c\":[{\"e\":\"Hi\",\"p\":\"Oi\",\"x\":0}],\"n\":[{\"w\":\"**Hi**\",\"d\":\" cumprimento \"},{\"w\":\"\",\"d\":\"x\"},5]}]}");
        List<Gpt.Note> n = Gpt.parseTranslation(withNotes, Arrays.asList("Hi")).get(0).n;
        assertEquals(1, n.size());
        assertEquals("Hi", n.get(0).w);
        assertEquals("cumprimento", n.get(0).d);
        assertNull(Gpt.cleanChunks(new JSONArray("[{\"e\":\"\",\"p\":\"só português\",\"x\":0}]")));
        assertNull(Gpt.cleanMeaning(new JSONArray("[{\"w\":\"\",\"d\":\"x\",\"ex\":\"\"}]")));
        assertEquals("take off", Gpt.cleanChunks(new JSONArray("[{\"e\":\"**take off**\",\"p\":\"ir\",\"x\":1}]")).get(0).e);
    }

    private static JSONArray chunks(String... epx) throws Exception {
        JSONArray a = new JSONArray();
        for (int i = 0; i < epx.length; i += 3) a.put(new JSONObject().put("e", epx[i]).put("p", epx[i + 1]).put("x", Integer.parseInt(epx[i + 2])));
        return a;
    }

    @Test
    public void structureBlocksStayAsTheyCameWithTheNaturalSentenceAtTheEnd() throws Exception {
        // A frase do usuário: cada bloco com o seu sentido, mesmo que juntos não formem a frase natural
        String t = "Eles literalmente já tinham me dado uma surra daquelas antes.";
        List<Gpt.Chunk> got = Gpt.chunksForLine("They had literally beat the pants off me before.", t,
                chunks("They had literally", "Eles tinham literalmente", "0", "beat the pants off me", "me dado uma surra daquelas", "1", "before.", "antes.", "0"));
        assertEquals(4, got.size());
        assertEquals("me dado uma surra daquelas", got.get(1).p);
        assertTrue(got.get(1).x);
        assertTrue(got.get(3).whole);
        assertEquals(t, got.get(3).p);
        // Sem a tradução inteira: os blocos como vieram
        assertEquals(1, Gpt.chunksForLine("Go away", "", chunks("Go away", "Vá embora", "1")).size());
        // Sem blocos: a linha inteira num bloco só (sem as marcas **), com a frase natural
        List<Gpt.Chunk> one = Gpt.chunksForLine("I **take off** now", "Eu vou embora agora", new JSONArray());
        assertEquals(1, one.size());
        assertEquals("I take off now", one.get(0).e);
        assertEquals("Eu vou embora agora", one.get(0).p);
        assertNull(Gpt.chunksForLine("Go", "", new JSONArray()));
        assertEquals("ação", Gpt.lettersOnly("  Ação!? "));
        // Uma frase natural que veio junto dos blocos não sobra no meio deles
        List<Gpt.Chunk> go = Gpt.chunksForLine("Go", "Vá", chunks("Go", "Vá", "0").put(new JSONObject().put("t", "Outra")));
        assertEquals(2, go.size());
        assertFalse(go.get(0).whole);
        assertEquals("Vá", go.get(1).p);
        // A frase natural guardada como {"t": ...}: lida e gravada de volta igual (a primeira vale; lixo sai)
        String json = "[{\"e\":\"She has\",\"p\":\"Ela tem\",\"x\":0},{\"e\":\"a red car.\",\"p\":\"um carro vermelho.\",\"x\":0},{\"t\":\"Ela tem um carro vermelho.\"}]";
        List<Gpt.Chunk> stored = Gpt.chunksFrom(json.replace("}]", "},{\"t\":\"outra\"},{\"t\":5}]"));
        assertEquals(3, stored.size());
        assertTrue(stored.get(2).whole);
        assertEquals("Ela tem um carro vermelho.", stored.get(2).p);
        assertEquals(json, Gpt.chunksJson(stored).toString());
        assertNull(Gpt.cleanChunks(new JSONArray("[{\"t\":\"só a frase\"}]")));
        // As instruções: ler a frase toda, o que a pessoa quis dizer, a tradução natural, cada palavra e os blocos
        assertTrue(Gpt.TRANSLATE_PROMPT.contains("Always read the WHOLE line before you translate anything"));
        assertTrue(Gpt.TRANSLATE_PROMPT.contains("one item for each word, so that the student can understand every piece"));
        assertTrue(Gpt.TRANSLATE_PROMPT.contains("Reading all the \"p\" in order must give exactly \"t\""));
        // O ChatGPT escreve nessa ordem: o que a pessoa quis dizer ("s", não é guardado), a frase natural, o
        // sentido de cada palavra e os blocos
        JSONObject line = Gpt.translateSchema().getJSONObject("properties").getJSONObject("l").getJSONObject("items");
        assertEquals("[\"i\",\"s\",\"t\",\"n\",\"c\"]", line.getJSONArray("required").toString());
        assertEquals("[\"i\",\"s\",\"t\",\"n\",\"c\"]", line.getJSONObject("properties").names().toString());
        assertEquals("[\"e\",\"x\",\"l\",\"p\"]", line.getJSONObject("properties").getJSONObject("c").getJSONObject("items").getJSONObject("properties").names().toString());
        // O ao pé da letra de uma expressão fica guardado; vazio, não aparece
        List<Gpt.Chunk> lit = Gpt.cleanChunks(new JSONArray("[{\"e\":\"Get a grip!\",\"x\":1,\"l\":\" pegue  um aperto \",\"p\":\"Se controla!\"},{\"e\":\"Go\",\"x\":0,\"l\":\"\",\"p\":\"Vá\"}]"));
        assertEquals("pegue um aperto", lit.get(0).l);
        assertEquals("", lit.get(1).l);
        assertEquals("[{\"e\":\"Get a grip!\",\"p\":\"Se controla!\",\"x\":1,\"l\":\"pegue um aperto\"},{\"e\":\"Go\",\"p\":\"Vá\",\"x\":0}]", Gpt.chunksJson(lit).toString());
    }

    @Test
    public void openAiErrorsBecomePortugueseMessages() {
        OpenAi.AiException e = OpenAi.errorFrom(429, "{\"error\":{\"message\":\"You exceeded your current quota\",\"code\":\"insufficient_quota\"}}");
        assertTrue(e.keyProblem);
        assertTrue(e.getMessage().contains("sem créditos"));
        e = OpenAi.errorFrom(404, "{\"error\":{\"message\":\"The model `gpt-6-luna` does not exist\",\"code\":\"model_not_found\"}}");
        assertTrue(e.keyProblem);
        assertTrue(e.getMessage().contains("gpt-6-luna"));
        e = OpenAi.errorFrom(429, "{\"error\":{\"message\":\"Rate limit reached\",\"code\":\"rate_limit_exceeded\"}}");
        assertFalse(e.keyProblem);
        assertTrue(e.getMessage().contains("Muitos pedidos"));
        assertTrue(OpenAi.errorFrom(503, "").getMessage().contains("problemas"));
        assertTrue(OpenAi.errorFrom(400, "{\"error\":{\"message\":\"Bad thing\"}}").getMessage().contains("Bad thing"));
    }

    @Test
    public void wrongKeyNoKeyAndCutAnswer() throws Exception {
        try {
            OpenAi.checkKey(fake, "sk-errada-0000000000000");
            fail();
        } catch (OpenAi.AiException e) {
            assertTrue(e.keyProblem);
            assertTrue(e.getMessage().contains("não aceitou"));
        }
        OpenAi.checkKey(fake, FakeOpenAi.KEY);
        assertEquals("/v1/models/gpt-6-luna", fake.last().path);
        assertEquals("GET", fake.last().method);
        try {
            Gpt.review(null, "hi", usage);
            fail();
        } catch (OpenAi.AiException e) {
            assertTrue(e.keyProblem);
        }
        fake.truncate = true;
        try {
            Gpt.translateLines(FakeOpenAi.KEY, Arrays.asList("one two", "three four"), null, "B2", usage);
            fail();
        } catch (OpenAi.AiException e) {
            assertTrue(e.retry);
        }
        // Mesmo cortadas, as respostas gastaram tokens (três tentativas de cada linha)
        assertEquals(6, used.size());
    }

    @Test
    public void modelThatRefusesNoReasoningIsAskedAgainWithTheMinimum() throws Exception {
        fake.rejectNoReasoning = true;
        TypoFixer.Result r = TypoFixer.review(FakeOpenAi.KEY, "Hello there", usage);
        assertEquals("Hello there", r.corrected);
        assertEquals(2, fake.count("/v1/responses"));
        assertEquals("low", fake.last().body.getJSONObject("reasoning").getString("effort"));
    }

    @Test
    public void costInDollarsAtTheModelPrice() {
        assertEquals(0.10, new OpenAi.Usage(1_000_000, 0, 0).cost(), 1e-12);
        assertEquals(0.50, new OpenAi.Usage(0, 0, 1_000_000).cost(), 1e-12);
        assertEquals(0.01, new OpenAi.Usage(1_000_000, 1_000_000, 0).cost(), 1e-12);
        OpenAi.Usage u = OpenAi.usageOf(new JSONObject() {{
            try {
                put("usage", new JSONObject("{\"input_tokens\":10,\"input_tokens_details\":{\"cached_tokens\":4},\"output_tokens\":7}"));
            } catch (Exception ignored) {
                // não acontece
            }
        }});
        assertEquals(10, u.input);
        assertEquals(4, u.cached);
        assertEquals(7, u.output);
        assertEquals("sk-abc123", OpenAi.cleanKey(" \"sk-abc​123 \"\n"));
        assertTrue(OpenAi.isOldKey("sk-ant-api03-x"));
    }

    // ---------- Na tela ----------

    @Test
    public void translationAlignedUnderEachPart() {
        String text = "I gotta take off now,\nsee ya!";
        List<Gpt.Chunk> chunks = Arrays.asList(new Gpt.Chunk("I gotta", "Eu tenho que", false), new Gpt.Chunk("take off", "ir embora", true),
                new Gpt.Chunk("now,", "agora,", false), new Gpt.Chunk("see ya!", "até mais!", true));
        List<Gloss.Part> parts = Gloss.align(text, chunks);
        assertNotNull(parts);
        int[][] want = {{0, 8}, {8, 17}, {17, 22}, {22, 29}};
        for (int i = 0; i < want.length; i++) {
            assertEquals(want[i][0], parts.get(i).start);
            assertEquals(want[i][1], parts.get(i).end);
        }
        assertTrue(parts.get(1).x);
        // Aspas trocadas pelo ChatGPT ainda batem
        assertNotNull(Gloss.align("Don’t do that", Arrays.asList(new Gpt.Chunk("Don't", "Não", false), new Gpt.Chunk("do that", "faça isso", false))));
        // Faltou um pedaço: a tradução vai inteira embaixo da frase
        assertNull(Gloss.align("Don't do that", Arrays.asList(new Gpt.Chunk("Don't", "Não", false))));
        assertEquals("Eu tenho que ir embora agora, até mais!", Gloss.fullTranslation(chunks));
        // A frase natural embaixo de todos os blocos, só quando diz algo diferente dos blocos juntos
        List<Gpt.Chunk> with = new java.util.ArrayList<>(chunks);
        with.add(Gpt.Chunk.whole("Tenho que ir embora agora, até mais!"));
        assertEquals("Tenho que ir embora agora, até mais!", Gloss.wholeLine(with));
        List<Gpt.Chunk> same = new java.util.ArrayList<>(chunks);
        same.add(Gpt.Chunk.whole("Eu tenho que ir embora agora, até mais!"));
        assertEquals("a mesma tradução não aparece duas vezes", "", Gloss.wholeLine(same));
        // Um bloco só com a mesma tradução também não se repete
        assertEquals("", Gloss.wholeLine(Arrays.asList(new Gpt.Chunk("Hi", "Oi", false), Gpt.Chunk.whole("Oi."))));
        assertEquals("Oi, tudo bem?", Gloss.wholeLine(Arrays.asList(new Gpt.Chunk("Hi there", "Olá", false), Gpt.Chunk.whole("Oi, tudo bem?"))));
        // Como entender: o título e cada parte com a explicação
        CharSequence nt = Gloss.notesText(Arrays.asList(new Gpt.Note("had beat", "“had” + ação = algo que já tinha acontecido."), new Gpt.Note("Does", "só mostra a pergunta.")));
        assertEquals("COMO ENTENDER\nhad beat: “had” + ação = algo que já tinha acontecido.\nDoes: só mostra a pergunta.", nt.toString());
        assertEquals("", Gloss.notesText(null).toString());
        assertEquals("", Gloss.notesText(new java.util.ArrayList<>()).toString());
        with.set(4, Gpt.Chunk.whole("Tenho que ir, até!"));
        assertEquals("Tenho que ir, até!", Gloss.fullTranslation(with));
    }

    @Test
    public void naturalSentenceShowsWhenThePiecesDoNotFormIt() {
        List<Gpt.Chunk> car = Arrays.asList(new Gpt.Chunk("She", "Ela", false), new Gpt.Chunk("has", "tem", false), new Gpt.Chunk("a", "um", false),
                new Gpt.Chunk("red", "vermelho", false), new Gpt.Chunk("car.", "carro.", false), Gpt.Chunk.whole("Ela tem um carro vermelho."));
        List<Gloss.Part> parts = Gloss.align("She has a red car.", car);
        assertEquals("a frase natural não fica embaixo de nenhuma palavra", 5, parts.size());
        assertEquals("vermelho", parts.get(3).p);
        assertEquals(10, parts.get(3).start);
        assertEquals("Ela tem um carro vermelho.", Gloss.wholeLine(car));
        assertEquals("Ela tem um carro vermelho.", Gloss.wholeTranslation(car));
        assertEquals("", Gloss.wholeTranslation(car.subList(0, 5)));
        // Sem tradução no português: o papel entre parênteses
        assertTrue(Gloss.isRole("(pergunta)"));
        assertTrue(Gloss.isRole(" (passado)? "));
        assertFalse(Gloss.isRole("(eu) vou"));
        assertFalse(Gloss.isRole("vou"));
        assertFalse(Gloss.isRole("()"));
    }

    private static Gpt.Chunk w(String e, String p) {
        return new Gpt.Chunk(e, p, false);
    }

    private static List<List<String>> spans(Gloss.Placed pl) {
        List<List<String>> out = new ArrayList<>();
        for (Gloss.BlockPlace b : pl.blocks) {
            List<String> one = new ArrayList<>();
            for (int[] x : b.spans) one.add(pl.t.substring(x[0], x[1]) + x[2]);
            out.add(one);
        }
        return out;
    }

    @Test
    public void eachBlockFindsItsPieceOfTheNaturalSentence() {
        // As mesmas regras do app de computador: "I don't think" vira dois pedaços ("Acho" e "não")
        Gloss.Placed think = Gloss.placePieces(Arrays.asList(w("I don't think", "Acho … não"), w("he's coming.", "ele … vem."), Gpt.Chunk.whole("Acho que ele não vem.")));
        assertTrue(think.all);
        assertTrue(think.reordered);
        assertEquals("[[Acho1, não3], [ele2, vem4]]", spans(think).toString());
        Gloss.Placed about = Gloss.placePieces(Arrays.asList(w("I don't know", "Não sei"), w("what", "que"), w("you're talking", "você está falando."), w("about.", "do"),
                Gpt.Chunk.whole("Não sei do que você está falando.")));
        assertEquals("[[Não sei1], [que3], [você está falando4], [do2]]", spans(about).toString());
        Gloss.Placed same = Gloss.placePieces(Arrays.asList(w("Does", "—"), w("she know", "Ela sabe"), w("your name?", "o seu nome?"), Gpt.Chunk.whole("Ela sabe o seu nome?")));
        assertFalse(same.reordered);
        assertTrue(same.blocks.get(0).dash);
        assertTrue(Gloss.placePieces(Arrays.asList(w("I can see", "eu possa vê"), w("them!", "-las!"), Gpt.Chunk.whole("Mãos onde eu possa vê-las!"))).all);
        assertFalse(Gloss.placePieces(Arrays.asList(w("It could", "Pode ser"), w("add up to", "somar"), Gpt.Chunk.whole("Isso pode somar."))).all);
        assertEquals("[[que1], [que2]]", spans(Gloss.placePieces(Arrays.asList(w("a", "que"), w("b", "que"), Gpt.Chunk.whole("Acho que sim, mas que coisa.")))).toString());
        assertNull(Gloss.placePieces(Arrays.asList(w("Hi", "Oi"))));
        assertEquals(Arrays.asList("Acho", "não"), Gloss.pieceTexts("Acho … não"));
        assertEquals(Arrays.asList("Espera"), Gloss.pieceTexts("Espera..."));
        assertTrue(Gloss.isDash("—") && Gloss.isDash(" - ") && Gloss.isDash(".") && Gloss.isDash("") && !Gloss.isDash("não"));
        // O bloco sabe qual bloco é (para o destaque) e traz o ao pé da letra
        List<Gloss.Part> parts = Gloss.align("Get a grip!", Arrays.asList(new Gpt.Chunk("Get a grip!", "Se controla!", true, "pegue um aperto"), Gpt.Chunk.whole("Se controla!")));
        assertEquals(0, parts.get(0).i);
        assertEquals("pegue um aperto", parts.get(0).l);
    }

    @Test
    public void meaningIsItalicWithTheExpressionHighlighted() {
        CharSequence t = Gloss.meaningText(ctx, Arrays.asList(new Gpt.Meaning("take off", "To leave.", "I'll take off.")));
        assertEquals("take off: To leave. Example: “I'll take off.”", t.toString());
        Spanned s = (Spanned) t;
        boolean italic = false;
        for (StyleSpan st : s.getSpans(0, s.length(), StyleSpan.class)) {
            if (st.getStyle() == android.graphics.Typeface.ITALIC || st.getStyle() == android.graphics.Typeface.BOLD_ITALIC) {
                if (s.getSpanStart(st) == 0 && s.getSpanEnd(st) == s.length()) italic = true;
            }
        }
        assertTrue("a explicação inteira fica em itálico", italic);
    }

    @Test
    public void usageTokensDollarsAndWhatTheBalanceStillBuys() {
        Gloss.Summary none = Gloss.summary(prefs.gptUsage(), 0, 0);
        assertTrue(none.left < 0);
        prefs.addGptUsage(new OpenAi.Usage(30000, 0, 20000), 1000);
        prefs.countTranslated(100, 0.012);
        Prefs.GptUsage u = prefs.gptUsage();
        assertEquals(50000, u.tokens());
        assertEquals(0.013, u.cost, 1e-12);
        assertEquals(1000, u.since);
        prefs.setGptBalance(5);
        prefs.addGptUsage(new OpenAi.Usage(1_000_000, 0, 1_800_000), 2000);
        assertEquals(1.0, prefs.gptBalanceUsed(), 1e-9);
        Gloss.Summary s = Gloss.summary(prefs.gptUsage(), prefs.gptBalance(), prefs.gptBalanceUsed());
        assertEquals(4.0, s.left, 1e-9);
        Prefs.GptUsage u2 = prefs.gptUsage();
        assertEquals(2_850_000, u2.tokens());
        assertEquals(1.013, u2.cost, 1e-9);
        assertEquals((long) Math.floor(s.left / (u2.cost / u2.tokens())), s.tokensLeft);
        assertEquals((long) Math.floor(4 / (0.012 / 100)), s.phrasesLeft);
        prefs.resetGptUsage(3000);
        assertEquals(0, prefs.gptUsage().tokens());
        assertEquals(5.0, prefs.gptBalance(), 1e-9);
        assertEquals("15,4 milhões", Gloss.count(15384615));
        assertEquals("45,3 mil", Gloss.count(45300));
        assertEquals("812", Gloss.count(812));
        assertEquals("US$ 0,00", Gloss.usd(0));
        assertEquals("US$ 0,013", Gloss.usd(0.013));
        assertEquals("US$ 0,10", Gloss.price(0.10));
        assertEquals("1234,50", Gloss.money(1234.5));
        assertEquals(5.0, Gloss.parseUsd("5"), 1e-9);
        assertEquals(5.5, Gloss.parseUsd("5,50"), 1e-9);
        assertEquals(5.5, Gloss.parseUsd("US$ 5.50"), 1e-9);
        assertEquals(1234.56, Gloss.parseUsd("1.234,56"), 1e-9);
        assertEquals(1234.56, Gloss.parseUsd("1,234.56"), 1e-9);
        assertEquals(0, Gloss.parseUsd(""), 1e-9);
        assertEquals(-1, Gloss.parseUsd("cinco"), 1e-9);
    }

    @Test
    public void openAiKeyIsSeparateAndTheOldKeyGoesAway() {
        assertFalse(prefs.hasGptKey());
        prefs.setTranslateEnabled(true);
        assertFalse("sem chave a tradução não liga", prefs.translateOn());
        assertTrue(prefs.setGptKey(FakeOpenAi.KEY));
        assertEquals(FakeOpenAi.KEY, prefs.gptKey());
        prefs.setTranslateEnabled(true);
        assertTrue(prefs.translateOn());
        prefs.setGptKey(null);
        assertFalse(prefs.hasGptKey());
        assertFalse(prefs.translateOn());
    }

    // ---------- Banco e sincronização ----------

    @Test
    public void translationAndMeaningAreStoredAndSynced() throws Exception {
        PhraseDb db = PhraseDb.get(ctx);
        long id = db.insert(rich("Go home " + UUID.randomUUID()), "Go home", 1000);
        made.add(id);
        Phrase p = db.find(id);
        db.markClean(p.uid, p.modified);
        db.setExtra(id, "tr", "[{\"e\":\"Go\",\"p\":\"Vá\",\"x\":0}]", 2000);
        JSONObject rec = null;
        for (JSONObject r : db.dirtyRecords()) if (r.getString("id").equals(p.uid)) rec = r;
        assertNotNull(rec);
        assertEquals("Vá", rec.getJSONObject("data").getJSONArray("tr").getJSONObject(0).getString("p"));
        assertTrue(rec.getJSONObject("data").isNull("mn"));
        Phrase after = db.find(id);
        assertTrue(after.modified > p.modified);

        // Do outro aparelho: chega com a tradução e o meaning
        String uid = UUID.randomUUID().toString();
        JSONObject data = new JSONObject().put("content", rich("Take off")).put("plain", "Take off").put("created", 5000)
                .put("status", 0).put("statusAt", 0)
                .put("tr", new JSONArray("[{\"e\":\"Take off\",\"p\":\"Decolar\",\"x\":1}]"))
                .put("mn", new JSONArray("[{\"w\":\"take off\",\"d\":\"To leave.\",\"ex\":\"\"}]"));
        assertTrue(db.applyRemote(uid, 5000, data));
        Phrase got = db.findByUid(uid);
        made.add(got.id);
        assertEquals("Decolar", Gpt.chunksFrom(got.tr).get(0).p);
        assertEquals("take off", Gpt.meaningFrom(got.mn).get(0).w);

        // Do app antigo (sem "tr" e "mn"), mesmo texto: fica o que já estava aqui
        JSONObject old = new JSONObject(data.toString());
        old.remove("tr");
        old.remove("mn");
        old.put("status", 1).put("statusAt", 6000);
        assertTrue(db.applyRemote(uid, 6000, old));
        got = db.findByUid(uid);
        assertEquals(Phrase.LEARNED, got.status);
        assertNotNull(got.tr);
        assertNotNull(got.mn);

        // Do app novo com null: a tradução foi tirada no outro aparelho
        JSONObject cleared = new JSONObject(old.toString()).put("tr", JSONObject.NULL).put("mn", JSONObject.NULL);
        assertTrue(db.applyRemote(uid, 7000, cleared));
        got = db.findByUid(uid);
        assertNull(got.tr);
        assertNull(got.mn);
    }

    @Test
    public void translateJobKeepsGoingWhenTheAnswersAreCut() throws Exception {
        PhraseDb db = PhraseDb.get(ctx);
        prefs.setGptKey(FakeOpenAi.KEY);
        String tag = UUID.randomUUID().toString().substring(0, 6);
        List<Phrase> list = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            String t = "Phrase number " + i + " " + tag;
            long id = db.insert(rich(t), t, 1000 + i);
            made.add(id);
            list.add(db.find(id));
        }
        fake.truncate = true;
        GptJobs jobs = GptJobs.get(ctx);
        int[] result = {-1, -1};
        jobs.setListener(new GptJobs.Listener() {
            @Override
            public void onTranslateProgress(int done, int total) {
            }

            @Override
            public void onTranslateFinished(int made, int failed, int total, boolean cancelled, String error, boolean keyProblem) {
                result[0] = made;
                result[1] = failed;
            }

            @Override
            public void onMeaningFinished(long id, String error, boolean keyProblem) {
            }
        });
        assertTrue(jobs.translate(list, false));
        AiAudioTest.waitFor(() -> result[0] >= 0);
        jobs.setListener(null);
        assertEquals(0, result[0]);
        assertEquals(5, result[1]);
        for (Phrase p : list) assertNull(db.find(p.id).tr);
        // Três tentativas de cada frase, com mais espaço a cada vez; os tokens das respostas cortadas também contam
        assertEquals(15, fake.count("/v1/responses"));
        assertTrue(prefs.gptUsage().calls >= 5);
    }

    @Test
    public void translateJobNeverResendsAPhraseAlreadyTranslatedInTheDatabase() throws Exception {
        PhraseDb db = PhraseDb.get(ctx);
        prefs.setGptKey(FakeOpenAi.KEY);
        String tag = UUID.randomUUID().toString().substring(0, 6);
        List<Phrase> stale = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            String t = "Stale phrase " + i + " " + tag;
            long id = db.insert(rich(t), t, 2000 + i);
            made.add(id);
            stale.add(db.find(id));
        }
        // Traduzida enquanto a tela estava parada: a lista na tela ainda mostra sem tradução
        String old = "[{\"e\":\"Stale phrase 0 " + tag + "\",\"p\":\"Frase velha\",\"x\":0}]";
        db.setExtra(stale.get(0).id, "tr", old, System.currentTimeMillis());
        assertNull(stale.get(0).tr);
        fake.calls.clear();
        GptJobs jobs = GptJobs.get(ctx);
        int[] result = {-1, -1, -1};
        jobs.setListener(new GptJobs.Listener() {
            @Override
            public void onTranslateProgress(int done, int total) {
            }

            @Override
            public void onTranslateFinished(int made, int failed, int total, boolean cancelled, String error, boolean keyProblem) {
                result[0] = made;
                result[1] = failed;
                result[2] = total;
            }

            @Override
            public void onMeaningFinished(long id, String error, boolean keyProblem) {
            }
        });
        assertTrue(jobs.translate(stale, false));
        AiAudioTest.waitFor(() -> result[0] >= 0);
        jobs.setListener(null);
        assertEquals(2, result[0]);
        assertEquals(2, result[2]);
        int sent = 0;
        for (FakeOpenAi.Call c : fake.calls) {
            if (!c.path.equals("/v1/responses") || FakeOpenAi.isCheck(c)) continue;
            sent++;
            String body = c.body.toString();
            assertFalse(body.contains("Stale phrase 0 " + tag));
            assertTrue(body.contains("Stale phrase 1 " + tag) || body.contains("Stale phrase 2 " + tag));
        }
        assertEquals(2, sent);
        // A tradução que já existia ficou como estava
        assertEquals(old, db.find(stale.get(0).id).tr);
    }

    /** Sem internet (ou com o app fechado no meio), a frase nova fica na fila e é traduzida depois, sozinha. */
    @Test
    public void autoTranslationWaitsAndTriesAgain() throws Exception {
        PhraseDb db = PhraseDb.get(ctx);
        prefs.setGptKey(FakeOpenAi.KEY);
        prefs.setTranslateAuto(true);
        GptJobs jobs = GptJobs.get(ctx);
        String t = "Auto phrase " + UUID.randomUUID().toString().substring(0, 6);
        long id = db.insert(rich(t), t, 3000);
        made.add(id);
        OpenAi.http = (method, url, key, body) -> {
            throw new java.io.IOException("sem internet");
        };
        jobs.translateNew(id);
        AiAudioTest.waitFor(() -> !jobs.translating());
        assertNull(db.find(id).tr);
        assertTrue(jobs.autoWaiting());
        assertTrue("avisa na primeira vez", jobs.autoFirst());
        assertEquals("guardada no celular, e a falta de internet não conta como erro", Integer.valueOf(0), prefs.autoQueue().get(id));
        // A segunda tentativa vem sozinha, em silêncio
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(GptJobs.AUTO_WAITS[0]));
        AiAudioTest.waitFor(() -> !jobs.translating());
        assertTrue(jobs.autoWaiting());
        assertFalse(jobs.autoFirst());
        // A internet voltou
        OpenAi.http = fake;
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(GptJobs.AUTO_WAITS[1]));
        AiAudioTest.waitFor(() -> !jobs.translating() && db.find(id).tr != null);
        assertFalse(jobs.autoWaiting());
        assertTrue(prefs.autoQueue().isEmpty());
        // Resposta que vem sempre cortada: desiste depois de algumas vezes
        String t2 = "Auto phrase " + UUID.randomUUID().toString().substring(0, 6);
        long id2 = db.insert(rich(t2), t2, 4000);
        made.add(id2);
        fake.truncate = true;
        jobs.translateNew(id2);
        for (int i = 0; i < GptJobs.AUTO_TRIES; i++) {
            AiAudioTest.waitFor(() -> !jobs.translating());
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMinutes(10));
        }
        AiAudioTest.waitFor(() -> !jobs.translating());
        assertFalse(jobs.autoWaiting());
        assertTrue(prefs.autoQueue().isEmpty());
        fake.truncate = false;
        prefs.setTranslateAuto(false);
    }

    // ---------- Identificador de expressões e Selecionador de contexto ----------

    @Test
    public void learnPromptsMatchTheComputer() throws Exception {
        assertEquals("10853257cfbc6a30", sha16(String.join("\n---\n", Gpt.DEFINE_PROMPT, Gpt.DEFINE_CHECK_PROMPT,
                Gpt.grammarPrompt(), Gpt.grammarCheckPrompt())));
        assertEquals("[\"m\",\"f\",\"g\",\"u\",\"d\",\"ex\"]", Gpt.grammarSchema().getJSONArray("required").toString());
        String json = Gpt.notesJson(java.util.Collections.singletonList(new Gpt.Note("In other words", "x", true))).toString();
        assertTrue(Gpt.isDefinition(json));
        assertFalse(Gpt.isDefinition("[{\"w\":\"a\",\"d\":\"b\"}]"));
    }

    @Test
    public void partsComeWithTheirKindAndThePromptsMatchTheComputer() throws Exception {
        assertEquals("2cee7011dae48104", sha16(Gpt.PARTS_PROMPT + "\n---\n" + Gpt.PARTS_CHECK_PROMPT));
        List<Gpt.Note> n = Gpt.partsLines(FakeOpenAi.KEY, java.util.Collections.singletonList("We take off soon."), "A1", usage).get(0).n;
        assertEquals(3, n.size());
        assertEquals("take off", n.get(1).w);
        assertEquals("phrasal verb", n.get(1).k);
        String json = Gpt.notesJson(n).toString();
        assertTrue(Gpt.isDefinition(json));
        assertTrue(Gpt.isParts(json));
        assertEquals("continua depois da sincronização", json, Gpt.notesJson(Gpt.notesFrom(json)).toString());
        assertFalse(Gpt.isParts("[{\"w\":\"a\",\"d\":\"b\",\"en\":1}]"));
        assertEquals("STRUCTURE IN PARTS\nWe (word): About We.\ntake off (phrasal verb): About take off.\nsoon (word): About soon.", Gloss.notesText(n).toString());
        assertEquals("phrasal verb", Gpt.cleanKind(" (Phrasal  verb). "));
    }

    @Test
    public void contextPromptsMatchTheComputerAndTranslateOnlyInPortuguese() throws Exception {
        assertEquals(CONTEXT_PROMPTS_HASH, sha16(String.join("\n---\n", Gpt.contextPrompt("pt"), Gpt.contextPrompt("en"), Gpt.contextCheckPrompt("pt"), Gpt.contextCheckPrompt("en"))));
        // Inglês: sem tradução, tudo em inglês
        assertTrue(Gpt.contextPrompt("pt").contains("the explanation, in Brazilian Portuguese"));
        assertFalse(Gpt.contextPrompt("en").contains("\"tr\""));
        assertFalse(Gpt.contextCheckPrompt("en").contains("\"tr\""));
        assertEquals("pt", Gpt.explainLang("fr"));
        assertEquals("en", Gpt.explainLang("en"));
        // Tudo obrigatório (modo estrito); a estrutura vem antes da explicação
        assertEquals("[\"m\",\"f\",\"tr\",\"d\",\"ex\"]", Gpt.contextSchema("pt").getJSONArray("required").toString());
        assertEquals("[\"m\",\"f\",\"d\",\"ex\"]", Gpt.contextSchema("en").getJSONArray("required").toString());
        assertTrue(Gpt.CONTEXT_LIMIT <= 700);
        // Explicações antigas do Identificador (guardadas): limpas e gravadas de volta iguais
        assertNull(Gpt.cleanNotes(null));
        String json = "[{\"w\":\"Go\",\"d\":\"Ir.\"}]";
        assertEquals(json, Gpt.notesJson(Gpt.notesFrom("[{\"w\":\"\",\"d\":\"x\"},{\"w\":\"**Go**\",\"d\":\"Ir.\"}]")).toString());
    }

    @Test
    public void selectedPartGoesMarkedAndComesBackExplained() throws Exception {
        // A parte marcada vai sozinha e dentro da frase, entre [[ e ]]
        assertEquals("Marked: d\nSentence: I'[[d]] have gone there.", Gpt.contextInput("I'd have gone there.", 2, 3)[0]);
        assertEquals("Marked: take off\nSentence: I gotta [[take off]] now", Gpt.contextInput("I gotta take off now", 7, 17)[0]);
        assertNull("só espaço não dá para explicar", Gpt.contextInput("Hello  world", 5, 7));
        assertEquals("Marked: go\nSentence: go and [[go]]", Gpt.contextInput("go and go", 7, 9)[0]);
        // Em português: a tradução e a explicação; a parte marcada já é a estrutura inteira
        Gpt.Understood pt = Gpt.understand(FakeOpenAi.KEY, "I gotta take off now, see ya!", 8, 16, "pt", "A1", usage);
        assertEquals("take off", pt.s);
        assertEquals("a estrutura inteira só aparece se for maior que a parte marcada", "", pt.f);
        assertEquals("ir embora", pt.tr);
        assertTrue(pt.d.contains("phrasal verb: aqui quer dizer ir embora"));
        assertEquals("We took off right after lunch.", pt.ex);
        FakeOpenAi.Call last = fake.last();
        assertEquals("context", last.body.getJSONObject("text").getJSONObject("format").getString("name"));
        assertEquals("Level: A1\nMarked: take off\nSentence: I gotta [[take off]] now, see ya!", last.body.getString("input"));
        // Só um pedaço ("take" de "take off"): a estrutura inteira vem junto
        Gpt.Understood piece = Gpt.understand(FakeOpenAi.KEY, "I gotta take off now, see ya!", 8, 12, "pt", "A1", usage);
        assertEquals("take off", piece.f);
        assertEquals("ir embora", piece.tr);
        assertTrue(piece.d.startsWith("“Take” faz parte de “take off”"));
        // Em inglês: sem tradução, tudo em inglês
        Gpt.Understood en = Gpt.understand(FakeOpenAi.KEY, "I gotta take off now, see ya!", 2, 6, "en", "A1", usage);
        assertEquals("gott", en.s);
        assertEquals("gotta", en.f);
        assertEquals("", en.tr);
        assertTrue(en.d.contains("the spoken form of “got to”"));
        last = fake.last();
        JSONObject schema = last.body.getJSONObject("text").getJSONObject("format").getJSONObject("schema");
        assertEquals("[\"m\",\"f\",\"d\",\"ex\"]", schema.getJSONArray("required").toString());
        try {
            Gpt.understand(FakeOpenAi.KEY, "Hi there", 2, 3, "pt", "A1", usage);
            fail();
        } catch (OpenAi.AiException e) {
            assertTrue(e.getMessage().startsWith("Selecione uma palavra"));
        }
    }

    @Test
    public void understandIsCheckedAndTheStructureMustBeInTheSentence() throws Exception {
        // As mesmas regras do computador (gpt.test.js, "a conferência corrige a explicação errada")
        fake.contextCheck = new JSONObject("{\"m\":\"\",\"ok\":false,\"f\":\"turned ... down\",\"tr\":\"recusou\",\"d\":\"Dizer não a uma oferta.\",\"ex\":\"He turned the offer down.\"}");
        String text = "She turned the job down.";
        Gpt.Understood got = Gpt.understand(FakeOpenAi.KEY, text, 4, 10, "pt", "A1", usage);
        assertEquals("turned", got.s);
        assertEquals("turned ... down", got.f);
        assertEquals("recusou", got.tr);
        assertTrue(fake.checks().get(0).startsWith("Level: A1\nMarked: turned\nSentence: She [[turned]] the job down.\nAnswer to check: {"));
        // Está certa: fica a primeira resposta
        fake.contextCheck.put("ok", true);
        assertEquals("tradução de “turned”", Gpt.understand(FakeOpenAi.KEY, text, 4, 10, "pt", "A1", usage).tr);
        assertEquals("turned ... down", Gpt.structureIn(text, 4, 10, "turned … down"));
        assertEquals("turned the job down", Gpt.structureIn(text, 4, 10, "Turned The Job Down!"));
        assertEquals("putting off", Gpt.structureIn("I'm putting off it", 4, 11, "putting ... off"));
        assertEquals("", Gpt.structureIn(text, 4, 10, "turn down"));
        assertEquals("", Gpt.structureIn(text, 11, 14, "turned ... down"));
        assertEquals("take off", Gpt.structureIn("take it, then take off", 14, 18, "take off"));
        assertEquals("Don’t", Gpt.structureIn("Don’t go", 0, 5, "don't"));
    }

    @Test
    public void levelIsKeptAndEveryWordIsExplainedUntilB1() throws Exception {
        prefs.setLevel("c1");
        assertEquals("C1", prefs.level());
        prefs.setLevel("Z9");
        assertEquals("A1", prefs.level());
        assertTrue(Gpt.explainsEveryWord("B1") && !Gpt.explainsEveryWord("B2"));
        List<Gpt.Note> n = Arrays.asList(new Gpt.Note("I'm", "x"), new Gpt.Note("let ... down", "x"));
        assertEquals(Arrays.asList("gonna", "you"), Gpt.missingWords("I’m gonna let you down.", n));
        // A tradução da palavra vai na frente da explicação; sem tradução, só a explicação
        List<Gpt.Note> c = Gpt.cleanNotes(new JSONArray("[{\"w\":\"life.\",\"p\":\"vida.\",\"d\":\"O tempo que se vive.\"},{\"w\":\"does\",\"p\":\"—\",\"d\":\"Só faz a pergunta.\"}]"));
        assertEquals("life", c.get(0).w);
        assertEquals("vida — O tempo que se vive.", c.get(0).d);
        assertEquals("Só faz a pergunta.", c.get(1).d);
        // No A1, uma palavra sem explicação pede de novo; continuando, fica como veio
        List<Gpt.Translated> got = Gpt.translateLines(FakeOpenAi.KEY, Arrays.asList("Does she know you?"), null, "A1", usage);
        assertEquals(1 + Gpt.TRANSLATE_RETRIES, fake.count("/v1/responses"));
        assertTrue(fake.last().body.getString("input").contains("some words of the line had no item in \"n\""));
        assertNotNull(got.get(0));
    }

    @Test
    public void senseCheckFixesTheWrongExplanationAndAsksAgainForTheWrongSense() throws Exception {
        fake.glossCheck = new JSONObject("{\"ok\":true,\"why\":\"\",\"fix\":[{\"k\":1,\"p\":\"—\",\"d\":\"Só abre a pergunta.\"},{\"k\":9,\"p\":\"x\",\"d\":\"x\"}]}");
        List<Gpt.Translated> got = Gpt.translateLines(FakeOpenAi.KEY, Arrays.asList("Does she know you?"), null, "B2", usage);
        assertEquals("Só abre a pergunta.", got.get(0).n.get(0).d);
        assertEquals("Level: B2\nLine: Does she know you?\nt: Ela conhece você?\nItems:\n1. Does = só mostra que a frase é uma pergunta; não tem tradução.", fake.checks().get(0));
        fake.glossCheck = new JSONObject("{\"ok\":false,\"why\":\"it is about knowing.\",\"fix\":[]}");
        Gpt.translateLines(FakeOpenAi.KEY, Arrays.asList("Does she know you?"), null, "B2", usage);
        assertTrue(fake.last().body.getString("input").endsWith("was wrong because it did not mean the same as the line: it is about knowing.. Follow all the rules."));
    }

    @Test
    public void identifierAsksNothingAndNewNotesReplaceTheOldOnes() throws Exception {
        PhraseDb db = PhraseDb.get(ctx);
        prefs.setGptKey(FakeOpenAi.KEY);
        String text = "I gotta take off now, see ya!";
        long id = db.insert(rich(text, "take off", "b"), text, 3000);
        made.add(id);
        // Configurações: o Identificador liga a tradução; ligar um desliga o outro
        prefs.setExprEnabled(true);
        assertTrue(prefs.translateOn());
        assertTrue(prefs.exprOn());
        prefs.setCtxEnabled(true);
        assertTrue(prefs.ctxOn());
        assertFalse(prefs.exprOn());
        prefs.setExprEnabled(true);
        assertFalse(prefs.ctxOn());
        prefs.setCtxLang("xx");
        assertEquals("pt", prefs.ctxLang());
        prefs.setCtxLang("en");
        assertEquals("en", prefs.ctxLang());
        // O "como entender" ("nt") é guardado e sincronizado; do app antigo (sem o campo), fica o
        // daqui; do outro aparelho, vem o de lá
        db.setExtra(id, "nt", "[{\"w\":\"take off\",\"d\":\"Ir embora.\"}]", 3001);
        Phrase old = db.find(id);
        JSONObject rec = null;
        for (JSONObject r : db.dirtyRecords()) if (r.getString("id").equals(old.uid)) rec = r;
        assertNotNull(rec);
        assertEquals("take off", rec.getJSONObject("data").getJSONArray("nt").getJSONObject(0).getString("w"));
        JSONObject d = rec.getJSONObject("data");
        d.remove("nt");
        db.applyRemote(old.uid, old.modified + 10, d);
        assertEquals(old.nt, db.find(id).nt);
        d.put("nt", new JSONArray("[{\"w\":\"take off\",\"d\":\"Sair.\"}]"));
        db.applyRemote(old.uid, old.modified + 20, d);
        assertEquals("Sair.", Gpt.notesFrom(db.find(id).nt).get(0).d);
        // Traduzir com o Identificador ligado: só o pedido da tradução, igual ao de sempre (o
        // Identificador não pede nada ao ChatGPT); o "como entender" novo entra no lugar do antigo
        GptJobs jobs = GptJobs.get(ctx);
        int[] result = {-1};
        jobs.setListener(new GptJobs.Listener() {
            @Override
            public void onTranslateProgress(int done, int total) {
            }

            @Override
            public void onTranslateFinished(int made, int failed, int total, boolean cancelled, String error, boolean keyProblem) {
                result[0] = made;
            }

            @Override
            public void onMeaningFinished(long id, String error, boolean keyProblem) {
            }
        });
        int before = fake.count("/v1/responses");
        assertTrue(jobs.translate(Arrays.asList(db.find(id)), true));
        AiAudioTest.waitFor(() -> result[0] >= 0);
        jobs.setListener(null);
        assertEquals(1, result[0]);
        assertEquals(before + 1, fake.count("/v1/responses"));
        assertEquals("gloss", fake.last().body.getJSONObject("text").getJSONObject("format").getString("name"));
        assertEquals(Gpt.TRANSLATE_PROMPT, fake.last().body.getString("instructions"));
        Phrase got = db.find(id);
        assertNotNull(got.tr);
        List<Gpt.Note> nt = Gpt.notesFrom(got.nt);
        assertEquals(2, nt.size());
        assertEquals("gotta", nt.get(0).w);
        // Sem tradução, sem Identificador
        prefs.setTranslateEnabled(false);
        assertFalse(prefs.exprOn());
    }

    @Test
    public void understandJobExplainsTheSelectionInTheChosenLanguage() throws Exception {
        PhraseDb db = PhraseDb.get(ctx);
        prefs.setGptKey(FakeOpenAi.KEY);
        prefs.setCtxEnabled(true);
        prefs.setCtxLang("en");
        String text = "I gotta take off now, see ya!";
        long id = db.insert(rich(text, "take off", "b"), text, 3100);
        made.add(id);
        Gpt.Understood[] got = {null};
        String[] err = {null};
        GptJobs.get(ctx).understand(db.find(id), 8, 16, false, (g, e, kp) -> {
            got[0] = g;
            err[0] = e == null ? "" : e;
        });
        AiAudioTest.waitFor(() -> err[0] != null);
        assertEquals("", err[0]);
        assertTrue(got[0].d.contains("here it means to leave"));
        assertEquals("em inglês, sem tradução", "", got[0].tr);
        assertEquals("", got[0].f);
        assertTrue("conta no consumo", prefs.gptUsage().calls >= 1);
    }

    // ---------- Gerador de exemplos de uso ----------

    @Test
    public void examplesPromptMatchesTheComputerAndAsksLittle() throws Exception {
        assertEquals(EXAMPLES_PROMPT_HASH, sha16(Gpt.EXAMPLES_PROMPT));
        assertEquals(EXAMPLES_CHECK_HASH, sha16(Gpt.EXAMPLES_CHECK_PROMPT));
        // Definição errada, termo que não existe ou definição em português: nenhum exemplo
        assertTrue(Gpt.EXAMPLES_PROMPT.contains("never write examples when there is a problem"));
        assertTrue(Gpt.EXAMPLES_PROMPT.contains("wrong_definition"));
        assertTrue(Gpt.EXAMPLES_PROMPT.contains("from short and easy to long and hard"));
        assertFalse("as instruções vão em inglês", java.util.regex.Pattern.compile("[áéíóúãõç]").matcher(Gpt.EXAMPLES_PROMPT).find());
        assertEquals("Term: back away\nDefinition: (none)\nExamples per meaning: 5\nLevel: A1", Gpt.examplesInput("  back   away ", "", 5, null));
        assertEquals("Term: pick\nDefinition: to choose\nExamples per meaning: 20", Gpt.examplesInput("pick", "to choose", 99, "B2"));
        assertEquals("Term: pick\nDefinition: (none)\nExamples per meaning: 5\nLevel: B2", Gpt.examplesInput("pick", "", 0, "B2"));
        assertEquals(700, Gpt.examplesLimit(5, true));
        assertEquals(8460, Gpt.examplesLimit(20, false));
        assertEquals("[\"ok\",\"why\",\"note\",\"senses\"]", Gpt.examplesSchema().getJSONArray("required").toString());
    }

    @Test
    public void examplesWithAndWithoutDefinitionComeCutToTheAskedCount() throws Exception {
        Examples.Result one = Gpt.examples(FakeOpenAi.KEY, "back away", "to move backwards because you are afraid", 3, "B1", usage);
        assertTrue(one.ok);
        assertEquals(1, one.senses.size());
        assertEquals("a resposta trouxe 4: o app mostra só os 3 pedidos", 3, one.senses.get(0).ex.size());
        assertEquals("The dog barked, so I [[backed away]].", one.senses.get(0).ex.get(0));
        JSONObject body = fake.last().body;
        assertEquals("examples", body.getJSONObject("text").getJSONObject("format").getString("name"));
        assertEquals("Term: back away\nDefinition: to move backwards because you are afraid\nExamples per meaning: 3", body.getString("input"));
        assertEquals("a pronúncia vem também com a definição da pessoa", "/ˌbæk əˈweɪ/", one.senses.get(0).p);
        assertEquals(400 + 3 * 60, body.getInt("max_output_tokens"));
        assertFalse(used.isEmpty());
        // Sem definição: um grupo para cada significado, cada um com a quantidade pedida
        Examples.Result many = Gpt.examples(FakeOpenAi.KEY, "pick", "", 2, "B1", usage);
        assertEquals(3, many.senses.size());
        assertEquals("To choose someone or something from a group.", many.senses.get(0).d);
        assertEquals("To harvest fruit or crops by hand.", many.senses.get(2).d);
        for (Examples.Sense s : many.senses) assertEquals(2, s.ex.size());
        // É o ChatGPT que ensina o significado: pensa antes, diz como usar e outro pedido confere
        for (Examples.Sense s : many.senses) assertEquals("How people use “pick”.", s.u);
        assertEquals("", one.senses.get(0).u);
        assertEquals("medium", fake.last().body.getJSONObject("reasoning").getString("effort"));
        assertEquals(300 + 6 * (2 * 60 + 160) + OpenAi.REASONING_ROOM, fake.last().body.getInt("max_output_tokens"));
        FakeOpenAi.Call check = fake.calls.get(fake.calls.size() - 1);
        assertTrue(FakeOpenAi.isCheck(check));
        assertTrue(check.body.getString("input").startsWith("Term: pick\nLevel: B1\n\nMeaning 1\nc: verb\nd: To choose someone or something from a group.\np: /pɪk/\nu: How people use “pick”.\n1. You can [[pick]] any seat you like.\n2. "));
    }

    private static Examples.Sense sense(String d) {
        return new Examples.Sense("noun", d, "/pik/", "uso", Arrays.asList("I [[pick]] it.", "We [[pick]] it."));
    }

    @Test
    public void definitionCheckFixesWrongTextsAndDropsMeaningsThatDoNotExist() throws Exception {
        List<Examples.Sense> got = Examples.fixSenses(Arrays.asList(sense("um"), sense("dois"), sense("três")), new JSONObject(
                "{\"fix\":[{\"k\":1,\"drop\":false,\"c\":\"Verb.\",\"d\":\"To choose.\",\"p\":\"[pɪk]\",\"u\":\"\"},{\"k\":2,\"drop\":true,\"d\":\"\",\"u\":\"\"},{\"k\":9,\"drop\":true,\"d\":\"x\",\"u\":\"x\"}],"
                        + "\"ex\":[{\"k\":3,\"n\":2,\"s\":\"They [[picked]] apples.\"},{\"k\":3,\"n\":7,\"s\":\"x\"},{\"k\":1,\"n\":1,\"s\":\" \"}]}"));
        assertEquals(2, got.size());
        assertEquals("verb", got.get(0).c);
        assertEquals("noun", got.get(1).c);
        assertEquals("To choose.", got.get(0).d);
        assertEquals("/pɪk/", got.get(0).p);
        assertEquals("/pik/", got.get(1).p);
        assertEquals("uso", got.get(0).u);
        assertEquals("I [[pick]] it.", got.get(0).ex.get(0));
        assertEquals("três", got.get(1).d);
        assertEquals(Arrays.asList("I [[pick]] it.", "They [[picked]] apples."), got.get(1).ex);
        // Nunca fica sem nenhum significado
        assertEquals(1, Examples.fixSenses(Arrays.asList(sense("um")), new JSONObject("{\"fix\":[{\"k\":1,\"drop\":true,\"d\":\"\",\"u\":\"\"}]}")).size());
    }

    /** O que passa sozinho é pedido de novo; a resposta que não coube volta com mais espaço; chave errada não repete. */
    @Test
    public void translationThatFailedForAWhileIsAskedAgain() throws Exception {
        JSONObject oi = new JSONObject("{\"l\":[{\"i\":7,\"t\":\"Oi.\",\"c\":[{\"e\":\"Hi.\",\"p\":\"Oi.\",\"x\":0}],\"n\":[]}]}");
        Scripted good = new Scripted(oi);
        List<Integer> limits = new ArrayList<>();
        ElevenLabs.Reply[] first = new ElevenLabs.Reply[3];
        OpenAi.http = (method, url, key, json) -> {
            try {
                JSONObject b = new JSONObject(json);
                if (b.getJSONObject("text").getJSONObject("format").getString("name").equals("gloss")) {
                    limits.add(b.getInt("max_output_tokens"));
                    int k = limits.size() - 1;
                    if (k < first.length && first[k] != null) return first[k];
                }
            } catch (org.json.JSONException e) {
                throw new IllegalStateException(e);
            }
            return good.send(method, url, key, json);
        };
        ElevenLabs.Reply busy = new ElevenLabs.Reply(429, "{}".getBytes(StandardCharsets.UTF_8));
        first[0] = first[1] = busy;
        // Uma linha só: vale mesmo com outro número
        assertEquals("Oi.", Gloss.wholeTranslation(Gpt.translateLines(FakeOpenAi.KEY, Arrays.asList("Hi."), null, "B2", null).get(0).c));
        assertEquals(3, limits.size());
        limits.clear();
        first[0] = new ElevenLabs.Reply(200, "{\"status\":\"incomplete\",\"incomplete_details\":{\"reason\":\"max_output_tokens\"},\"output\":[]}".getBytes(StandardCharsets.UTF_8));
        first[1] = null;
        assertNotNull(Gpt.translateLines(FakeOpenAi.KEY, Arrays.asList("Hi."), null, "B2", null).get(0));
        assertEquals(OpenAi.REASONING_ROOM, limits.get(1) - limits.get(0));
        limits.clear();
        first[0] = new ElevenLabs.Reply(401, "{\"error\":{\"code\":\"invalid_api_key\"}}".getBytes(StandardCharsets.UTF_8));
        try {
            Gpt.translateLines(FakeOpenAi.KEY, Arrays.asList("Hi."), null, "B2", null);
            fail();
        } catch (OpenAi.AiException e) {
            assertTrue(e.keyProblem);
        }
        assertEquals(1, limits.size());
    }

    @Test
    public void wrongOrPortugueseDefinitionOrUnknownTermGiveNoExamples() throws Exception {
        Examples.Result wrong = Gpt.examples(FakeOpenAi.KEY, "pick", "to cook food in an oven", 3, "B1", usage);
        assertFalse(wrong.ok);
        assertEquals("wrong_definition", wrong.why);
        assertTrue(wrong.senses.isEmpty());
        assertEquals("Essa definição não está certa para “pick”. Os exemplos não foram gerados, para você não aprender errado.", wrong.error);
        assertEquals("“Pick” means to choose or select, not to cook food in an oven.", wrong.note);
        Examples.Result pt = Gpt.examples(FakeOpenAi.KEY, "back away", "se afastar de algo com medo", 3, "B1", usage);
        assertEquals("not_english", pt.why);
        assertTrue(pt.error.startsWith("Escreva em inglês"));
        Examples.Result unknown = Gpt.examples(FakeOpenAi.KEY, "blorfing", "", 3, "B1", usage);
        assertEquals("unknown_term", unknown.why);
        assertTrue(unknown.error.startsWith("“blorfing” não parece uma palavra"));
        // Antes de pedir: termo vazio ou grande demais (nada vai para a OpenAI)
        int before = fake.count("/v1/responses");
        assertThrowsMessage("Escreva uma palavra", () -> Gpt.examples(FakeOpenAi.KEY, "   ", "", 3, "B1", usage));
        assertThrowsMessage("até 80 letras", () -> Gpt.examples(FakeOpenAi.KEY, new String(new char[81]).replace('\0', 'x'), "", 3, "B1", usage));
        assertThrowsMessage("até 300 letras", () -> Gpt.examples(FakeOpenAi.KEY, "pick", new String(new char[301]).replace('\0', 'y'), 3, "B1", usage));
        assertEquals(before, fake.count("/v1/responses"));
    }

    private interface ThrowingCall {
        void run() throws Exception;
    }

    private static void assertThrowsMessage(String part, ThrowingCall c) {
        try {
            c.run();
        } catch (OpenAi.AiException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(part));
            return;
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        throw new AssertionError("devia recusar: " + part);
    }

    @Test
    public void examplePaletteAnyColorAndTranslationText() {
        // A mesma paleta do computador: 5 linhas de 12 cores
        assertEquals(5, Examples.PALETTE.length);
        for (String[] row : Examples.PALETTE) {
            assertEquals(12, row.length);
            for (String c : row) assertEquals(c, Examples.hex(c));
        }
        String[] custom = Examples.color("#0E7490");
        assertEquals("custom", custom[0]);
        assertEquals("Personalizada · #0E7490", custom[1]);
        assertEquals("#0e7490", custom[2]);
        assertEquals("Azul", Examples.color("#2557d6")[1]);
        assertEquals("#0e7490", Examples.colorValue("0e7490"));
        assertEquals("purple", Examples.colorValue("purple"));
        assertEquals("blue", Examples.colorValue("#zzzzzz"));
        assertEquals(0xFF0E7490, Examples.colorInt("#0e7490"));
        assertEquals(1, Math.round(Examples.contrastOnWhite(0xFFFFFFFF)));
        assertEquals(21, Math.round(Examples.contrastOnWhite(0xFF000000)));
        assertTrue(Examples.tooLight(0xFFFBBF24));
        assertFalse(Examples.tooLight(0xFF2557D6));
        for (String[] c : Examples.COLORS) assertFalse(c[1], Examples.tooLight(android.graphics.Color.parseColor(c[2])));
        // O exemplo vai para a tradução linha a linha com a expressão entre ** (a parte para entender)
        assertEquals("Can you **pick** me **up**?", Examples.forTranslation("Can you [[pick]] me [[up]]?", ""));
        assertEquals("Please **keep on** talking.", Examples.forTranslation("Please keep on talking.", "keep on"));
        assertEquals("No mark here.", Examples.forTranslation("No mark here.", ""));
        CharSequence st = Examples.styledText("He [[backed away]].", "back away", "b", 0xFF15803D);
        assertEquals("He backed away.", st.toString());
        assertEquals("He backed away.", Examples.plain("He [[backed away]]."));
    }

    @Test
    public void exampleTextMarksTheTermAndSettingsStayValid() {
        List<Examples.Seg> s = Examples.segments("Can you [[pick]] me [[up]]?", "");
        assertEquals(5, s.size());
        assertEquals("pick", s.get(1).t);
        assertTrue(s.get(1).m);
        assertEquals(" me ", s.get(2).t);
        assertFalse(s.get(2).m);
        assertTrue(s.get(3).m);
        // Sem marcas: procura o termo; marcas soltas somem
        List<Examples.Seg> f = Examples.segments("Please Keep on talking.", "keep on");
        assertEquals("Keep on", f.get(1).t);
        assertTrue(f.get(1).m);
        assertEquals("He kept on working", Examples.segments("He kept on [[working", "keep on").get(0).t);
        assertEquals("Can you pick me up?", Examples.plain("Can you [[pick]] me [[up]]?"));
        assertEquals(5, Examples.clampCount(0));
        assertEquals(20, Examples.clampCount(99));
        assertEquals(1, Examples.clampCount(1));
        assertEquals("blue", Examples.color("nada")[0]);
        assertEquals("#7C3AED", Examples.color("purple")[2]);
        assertEquals("u", Examples.mark("x"));
        assertEquals("b", Examples.mark("b"));
        // As preferências guardam só valores válidos; sem a chave, o gerador não liga
        Prefs prefs = Prefs.get(ApplicationProvider.getApplicationContext());
        prefs.setExamplesMark("x");
        prefs.setExamplesColor("pink");
        prefs.setExamplesCount(500);
        assertEquals("u", prefs.examplesMark());
        assertEquals("blue", prefs.examplesColor());
        assertEquals(20, prefs.examplesCount());
        prefs.setExamplesMark("b");
        prefs.setExamplesColor("green");
        assertEquals("b", prefs.examplesMark());
        assertEquals("green", prefs.examplesColor());
        // Cor da paleta: guardada como #rrggbb (uma cor pronta volta a ser a chave dela)
        prefs.setExamplesColor("#0E7490");
        assertEquals("#0e7490", prefs.examplesColor());
        prefs.setExamplesColor("#15803D");
        assertEquals("green", prefs.examplesColor());
        prefs.setExamplesColor("#12345");
        assertEquals("blue", prefs.examplesColor());
        prefs.setExamplesMark("u");
        prefs.setExamplesColor("blue");
        prefs.setExamplesCount(Examples.DEFAULT);
        // O texto na tela: número, itálico, cor e a expressão em negrito
        CharSequence t = Examples.styled(2, "He [[backed away]].", "back away", "b", 0xFF15803D, 0xFF5B6170);
        assertEquals("2 - He backed away.", t.toString());
        android.text.Spanned sp = (android.text.Spanned) t;
        boolean bold = false;
        for (android.text.style.StyleSpan st : sp.getSpans(0, sp.length(), android.text.style.StyleSpan.class)) {
            if (st.getStyle() == android.graphics.Typeface.BOLD_ITALIC && t.subSequence(sp.getSpanStart(st), sp.getSpanEnd(st)).toString().equals("backed away")) bold = true;
        }
        assertTrue(bold);
        assertEquals(0, ((android.text.Spanned) Examples.styled(1, "He [[backed away]].", "", "u", 0, 0)).getSpans(0, 5, android.text.style.UnderlineSpan.class).length);
    }

    // ---------- Tradução que veio faltando um pedaço (as mesmas regras do teste do computador) ----------

    /** OpenAI de mentira que devolve, a cada pedido de tradução, a próxima resposta da lista (null = sem internet). */
    private static final class Scripted implements OpenAi.Http {
        final List<JSONObject> answers;
        /** O que a conferência do sentido diz. */
        boolean fine = true;
        final List<String> asked = new ArrayList<>(), checked = new ArrayList<>();

        Scripted(JSONObject... answers) {
            this.answers = Arrays.asList(answers);
        }

        @Override
        public synchronized ElevenLabs.Reply send(String method, String url, String key, String jsonBody) throws java.io.IOException {
            try {
                JSONObject body = new JSONObject(jsonBody);
                // A conferência do sentido: está tudo certo
                boolean check = body.getJSONObject("text").getJSONObject("format").getString("name").equals("gloss_check");
                (check ? checked : asked).add(body.getString("input"));
                JSONObject next = check ? new JSONObject().put("ok", fine).put("why", fine ? "" : "it stops at die.").put("fix", new JSONArray())
                        : answers.get(Math.min(asked.size() - 1, answers.size() - 1));
                if (next == null) throw new java.io.IOException("offline");
                JSONObject resp = new JSONObject().put("status", "completed")
                        .put("output", new JSONArray().put(new JSONObject().put("type", "message")
                                .put("content", new JSONArray().put(new JSONObject().put("type", "output_text").put("text", next.toString())))))
                        .put("usage", new JSONObject().put("input_tokens", 100).put("output_tokens", 50));
                return new ElevenLabs.Reply(200, resp.toString().getBytes(StandardCharsets.UTF_8));
            } catch (org.json.JSONException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static final String DIE = "They're about to die. They should be scared.";

    private static JSONArray blocks(String... ep) throws Exception {
        JSONArray a = new JSONArray();
        for (int i = 0; i < ep.length; i += 2) a.put(new JSONObject().put("e", ep[i]).put("p", ep[i + 1]).put("x", 0));
        return a;
    }

    private static JSONArray dieBlocks(int n) throws Exception {
        String[] all = {"They're about to", "Eles estão prestes a", "die.", "morrer.", "They should be", "Deveriam estar", "scared.", "com medo."};
        return blocks(Arrays.copyOf(all, n * 2));
    }

    private static JSONObject answer(String t, JSONArray c) throws Exception {
        return new JSONObject().put("l", new JSONArray().put(new JSONObject().put("i", 1).put("t", t).put("c", c).put("n", new JSONArray())));
    }

    private static List<Gpt.Chunk> chunks(String t, JSONArray c) throws Exception {
        List<Gpt.Chunk> out = new ArrayList<>();
        for (int i = 0; i < c.length(); i++) out.add(new Gpt.Chunk(c.getJSONObject(i).getString("e"), c.getJSONObject(i).getString("p"), false));
        if (t != null) out.add(Gpt.Chunk.whole(t));
        return out;
    }

    @Test
    public void translationCheckCoversWholeLineWholeSentenceAndNegations() throws Exception {
        assertEquals(2, Gpt.sentenceCount(DIE));
        assertEquals(1, Gpt.sentenceCount("Certo, o seguinte: você me ajuda."));
        assertEquals(2, Gpt.sentenceCount("\"I'll be back,\" he said. And left"));
        assertEquals(2, Gpt.sentenceCount("Wait... what?"));
        assertEquals(4, Gpt.negations("Não sei, nunca vi nada. Sem bilhete. Nãotem"));
        assertEquals(6, Gpt.englishNegations("No, no. That's not how it works. Y'all ain’t seen nothin' yet. Nobody. Notebook, knot."));
        // A resposta que o usuário viu: parou na primeira frase (blocos e frase natural)
        Gpt.Check r = Gpt.checkTranslation(DIE, chunks("Eles estão prestes a morrer.", dieBlocks(2)), null);
        assertEquals(0, r.grade, 0);
        assertEquals("cut", r.why);
        assertEquals(2, Gpt.checkTranslation(DIE, chunks("Eles estão prestes a morrer. Deveriam estar com medo.", dieBlocks(4)), null).grade, 0);
        // Só a frase natural parou no meio; só os blocos pararam no meio
        assertEquals(1, Gpt.checkTranslation(DIE, chunks("Eles estão prestes a morrer.", dieBlocks(4)), null).grade, 0);
        assertEquals(1, Gpt.checkTranslation(DIE, chunks("Eles estão prestes a morrer. Deveriam estar com medo.", dieBlocks(2)), null).grade, 0);
        // Frase natural mais curta, mas com as mesmas frases: está certa
        assertEquals(2, Gpt.checkTranslation("Took you long enough.", chunks("Até que enfim!", blocks("Took you long enough.", "Até que enfim!")), null).grade, 0);
        assertEquals(2, Gpt.checkTranslation("Okay, here's the deal. You help me.",
                chunks("Certo, o seguinte: você me ajuda.", blocks("Okay,", "Certo,", "here's the deal.", "o seguinte:", "You help me.", "você me ajuda.")), null).grade, 0);
        // Um bloco perdeu o "não": diria o contrário da frase
        Gpt.Check neg = Gpt.checkTranslation("Back off! This is none of your business.",
                chunks("Cai fora! Isso não é da sua conta.", blocks("Back off!", "Cai fora!", "This is", "Isso é", "none of your business.", "da sua conta.")), null);
        assertEquals(1, neg.grade, 0);
        assertEquals("negation", neg.why);
        // O português de um bloco que não está na frase natural
        Gpt.Check piece = Gpt.checkTranslation(DIE, chunks("Eles estão prestes a morrer. Deveriam estar com medo.",
                blocks("They're about to", "Eles estão prestes a", "die.", "morrer.", "They should be", "Eles deveriam estar", "scared.", "com medo.")), null);
        assertEquals(1, piece.grade, 0);
        assertEquals("order", piece.why);
        assertTrue(Gpt.fixNote(1, "order").contains("joined in order did not give exactly \"t\""));
        // Um bloco sem português
        assertEquals("order", Gpt.checkTranslation("I can't put up with it.",
                chunks("Não aguento isso.", blocks("I can't", "Não aguento", "put up with", "—", "it.", "isso.")), null).why);
        // Uma palavra sem explicação
        assertEquals("words", Gpt.checkTranslation("Go home.", chunks("Vá para casa.", blocks("Go", "Vá", "home.", "para casa.")),
                Arrays.asList(new Gpt.Note("Go", "ir"))).why);
        // O "não" só na frase natural de uma expressão que não tem "not" no inglês: está certa
        assertEquals(2, Gpt.checkTranslation("Nice try.", chunks("Boa tentativa, mas não.", blocks("Nice try.", "Boa tentativa, mas não.")), null).grade, 0);
        assertEquals(2, Gpt.checkTranslation("I can't wait.", chunks("Mal posso esperar.", blocks("I can't wait.", "Mal posso esperar.")), null).grade, 0);
        assertEquals(0, Gpt.checkTranslation(DIE, null, null).grade, 0);
        assertEquals(2, Gpt.checkTranslation("I **can't stand** him.", chunks("Eu não suporto ele.", blocks("I can't stand", "Eu não suporto", "him.", "ele.")), null).grade, 0);
    }

    @Test
    public void cutTranslationIsAskedAgainAloneWithWhatWasMissing() throws Exception {
        JSONObject first = answer("Eles estão prestes a morrer.", dieBlocks(2));
        Scripted s = new Scripted(first, answer("Eles estão prestes a morrer. Deveriam estar com medo.", dieBlocks(4)));
        OpenAi.http = s;
        int[] spent = {0};
        List<Gpt.Translated> got = Gpt.translateLines(FakeOpenAi.KEY, Arrays.asList(DIE), null, "B2", u -> spent[0]++);
        assertEquals(2, s.asked.size());
        // O que veio cortado nem vai para a conferência do sentido
        assertEquals(1, s.checked.size());
        assertEquals(3, spent[0]);
        assertTrue(s.asked.get(1).startsWith("Level: B2\n1. " + DIE + "\nLine 1 again: your last answer for line 1 was wrong because it stopped before the end of the line"));
        assertEquals(5, got.get(0).c.size());
        assertEquals("Eles estão prestes a morrer. Deveriam estar com medo.", Gloss.wholeTranslation(got.get(0).c));
        assertNotNull(Gloss.align(DIE, got.get(0).c));
    }

    @Test
    public void onePhraseWithErrorDoesNotStopTheOthers() throws Exception {
        Gpt.tryWaits = new long[0];
        OpenAi.http = new Scripted(null, answer("Oi.", blocks("Hi.", "Oi.")));
        List<Gpt.Translated> got = Gpt.translateLines(FakeOpenAi.KEY, Arrays.asList("Hi.", "Hi."), null, "B2", null);
        // As duas vão ao mesmo tempo: uma (qualquer uma) falhou
        assertEquals(1, (got.get(0) == null ? 1 : 0) + (got.get(1) == null ? 1 : 0));
    }

    @Test
    public void translationStillCutStaysUntranslated() throws Exception {
        JSONObject cut = answer("Eles estão prestes a morrer.", dieBlocks(2));
        Gpt.tryWaits = new long[0];
        Scripted s = new Scripted(cut);
        s.fine = false;
        OpenAi.http = s;
        assertNull(Gpt.translateLines(FakeOpenAi.KEY, Arrays.asList(DIE), null, "B2", null).get(0));
        assertEquals(1 + Gpt.TRANSLATE_RETRIES, s.asked.size());
        assertEquals("só a última vai para a conferência", 1, s.checked.size());
        // Parecia cortada (bem mais curta), mas a conferência diz que a frase natural diz tudo: fica
        OpenAi.http = new Scripted(answer("Ei, vamos!", blocks("Hey, hey.", "Ei,")));
        assertEquals("Ei, vamos!", Gloss.wholeTranslation(Gpt.translateLines(FakeOpenAi.KEY, Arrays.asList("Hey, hey. Come on, everybody. Let's get going."), null, "B2", null).get(0).c));
        // Na segunda tentativa a internet caiu: fica o melhor que já veio (os blocos, sem a frase natural cortada)
        Scripted s2 = new Scripted(answer("Eles estão prestes a morrer.", dieBlocks(4)), null);
        OpenAi.http = s2;
        List<Gpt.Chunk> c = Gpt.translateLines(FakeOpenAi.KEY, Arrays.asList(DIE), null, "B2", null).get(0).c;
        assertEquals(2, s2.asked.size());
        assertEquals(4, c.size());
        assertEquals("", Gloss.wholeTranslation(c));
        // No primeiro pedido, o erro vale
        OpenAi.http = new Scripted((JSONObject) null);
        try {
            Gpt.translateLines(FakeOpenAi.KEY, Arrays.asList(DIE), null, "B2", null);
            fail();
        } catch (OpenAi.AiException e) {
            assertTrue(e.getMessage().contains("Sem conexão"));
        }
    }

    @Test
    public void blockThatLostNegationIsAskedAgainElseTheBlocksStay() throws Exception {
        String line = "Back off! This is none of your business.";
        String t = "Cai fora! Isso não é da sua conta.";
        JSONObject bad = answer(t, blocks("Back off!", "Cai fora!", "This is", "Isso é", "none of your business.", "da sua conta."));
        JSONObject good = answer(t, blocks("Back off!", "Cai fora!", "This is none of your business.", "Isso não é da sua conta."));
        Scripted s = new Scripted(bad, good);
        OpenAi.http = s;
        List<Gpt.Chunk> c = Gpt.translateLines(FakeOpenAi.KEY, Arrays.asList(line), null, "B2", null).get(0).c;
        assertTrue(s.asked.get(1).contains("Line 1 again: your last answer for line 1 was wrong because a block lost a negation"));
        assertEquals(3, c.size());
        assertEquals("Isso não é da sua conta.", c.get(1).p);
        Scripted s2 = new Scripted(bad);
        OpenAi.http = s2;
        List<Gpt.Chunk> one = Gpt.translateLines(FakeOpenAi.KEY, Arrays.asList(line), null, "B2", null).get(0).c;
        assertEquals(3, s2.asked.size());
        // Continuou sem o "não": ficam os blocos (o alinhamento) e a frase natural, que tem o "não"
        assertEquals(4, one.size());
        assertEquals("This is", one.get(1).e);
        assertEquals(t, Gloss.wholeTranslation(one));
        // Refazer: o pedido de outra tradução continua junto do aviso
        Scripted s3 = new Scripted(bad, good);
        OpenAi.http = s3;
        Gpt.translateLines(FakeOpenAi.KEY, Arrays.asList(line), Arrays.asList(new Gpt.Previous("Sai!", new ArrayList<>())), "B2", null);
        assertTrue(s3.asked.get(1).matches("(?s).*Line 1 again: the learner asked for another translation.*\nLine 1 again: your last answer.*"));
    }
}
