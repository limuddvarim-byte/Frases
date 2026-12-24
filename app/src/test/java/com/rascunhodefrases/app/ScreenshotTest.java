package com.rascunhodefrases.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import java.util.List;

/** Gera imagens das telas em app/build/screenshots (só para conferir o visual; não roda no GitHub). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class ScreenshotTest {
    /** RF_THEME=amoled: as mesmas fotos no tema Preto AMOLED (na pasta screenshots-amoled). */
    private static final String THEME = System.getenv("RF_THEME") == null ? "light" : System.getenv("RF_THEME");
    private static final String DIR = "light".equals(THEME) ? "build/screenshots" : "build/screenshots-" + THEME;

    @Before
    public void theme() {
        Prefs.get(ApplicationProvider.getApplicationContext()).setTheme(THEME);
    }


    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
    }

    private static void save(View v, String name) throws Exception {
        View root = v.getRootView();
        Bitmap b = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor("light".equals(THEME) ? Color.WHITE : Color.BLACK);
        root.draw(c);
        File dir = new File(DIR);
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        try (FileOutputStream os = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, os);
        }
    }

    private static void saveWithKeyboard(View v, String name, int ime) throws Exception {
        View root = v.getRootView();
        Bitmap b = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor("light".equals(THEME) ? Color.WHITE : Color.BLACK);
        root.draw(c);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFF1F2329);
        c.drawRect(0, root.getHeight() - ime, root.getWidth(), root.getHeight(), p);
        p.setColor(0xFF9AA0AC);
        p.setTextSize(42);
        p.setTextAlign(android.graphics.Paint.Align.CENTER);
        c.drawText("(teclado)", root.getWidth() / 2f, root.getHeight() - ime / 2f, p);
        File dir = new File(DIR);
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        try (FileOutputStream os = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, os);
        }
    }

    private static void seed(Context ctx) {
        PhraseDb db = PhraseDb.get(ctx);
        if (!db.active().isEmpty()) return;
        long now = System.currentTimeMillis();
        String[][] phrases = {{"It's not rocket science, you know.", "15", "30"}, {"I'll take it with a grain of salt.", "20", "33"}, {"You've got to be kidding me.", "16", "27"}};
        for (int i = 0; i < 7; i++) db.setStatus(db.insert(SpanCodec.encode("x"), "x", now - 1000L * i), Phrase.LEARNED, now);
        // as três frases da lista
        for (String[] p : phrases) {
            SpannableStringBuilder sb = new SpannableStringBuilder(p[0]);
            int a = Integer.parseInt(p[1]), e = Integer.parseInt(p[2]);
            sb.setSpan(new StyleSpan(Typeface.BOLD), a, e, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(p[0].startsWith("I'll") ? 0xFF2557D6 : 0xFFC2410C), a, e, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
            db.insert(SpanCodec.encode(sb), sb.toString(), now);
        }
    }

    private static String bold(String text, String... words) {
        SpannableStringBuilder sb = new SpannableStringBuilder(text);
        for (String w : words) {
            int a = text.indexOf(w);
            sb.setSpan(new StyleSpan(Typeface.BOLD), a, a + w.length(), Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(0xFFC2410C), a, a + w.length(), Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
        }
        return SpanCodec.encode(sb);
    }

    private static void scrollTo(android.app.Activity a, int rowId) {
        View card = (View) a.findViewById(rowId).getParent();
        // As opções do "Auxílio de aprendizado" ficam na página delas
        View learn = a.findViewById(R.id.learnScroll);
        for (android.view.ViewParent p = card.getParent(); p != null; p = p.getParent()) {
            if (p != learn) continue;
            a.findViewById(R.id.rowLearn).performClick();
            idle();
            ((androidx.core.widget.NestedScrollView) learn).scrollTo(0, Math.max(0, a.findViewById(rowId).getTop() - 140));
            idle();
            return;
        }
        ((androidx.core.widget.NestedScrollView) a.findViewById(R.id.scroll)).scrollTo(0, card.getTop() - 140);
        idle();
    }

    /** ChatGPT de mentira: botão Traduzir, tradução embaixo de cada parte, meaning e o consumo. */
    @Test
    public void chatGpt() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        Prefs prefs = Prefs.get(ctx);
        prefs.setAnimations(false);
        prefs.setLastUpdateCheck(System.currentTimeMillis());
        prefs.setDraft(null);
        AiAudioTest.useTestKey();
        FakeOpenAi fake = new FakeOpenAi();
        fake.delayMs = 150;
        OpenAi.Http real = OpenAi.http;
        OpenAi.http = fake;
        // Com o áudio ligado também: o botão Traduzir fica entre o alto-falante e a contagem
        PhraseAudio.get(ctx).http = new FakeEleven();
        prefs.setElevenKey(FakeEleven.KEY);
        prefs.setTtsVoice("voz-sarah", "Sarah");
        prefs.setTtsEnabled(true);
        prefs.setGptKey(FakeOpenAi.KEY);
        prefs.setLevel("B2"); // as respostas de mentira não explicam cada palavra, como o A1 pede
        prefs.setTranslateEnabled(true);
        prefs.resetGptUsage(System.currentTimeMillis());
        prefs.setGptBalance(5);
        // Só as frases deste teste na lista (as outras voltam no fim)
        PhraseDb db = PhraseDb.get(ctx);
        java.util.List<Long> hidden = new java.util.ArrayList<>();
        long now = System.currentTimeMillis();
        for (Phrase p : db.active()) {
            hidden.add(p.id);
            db.setStatus(p.id, Phrase.DELETED, now);
        }
        java.util.List<Long> mine = new java.util.ArrayList<>();
        mine.add(db.insert(bold("It's not rocket science, you know.", "rocket science"), "It's not rocket science, you know.", now - 2000));
        mine.add(db.insert(SpanCodec.encode("I don't know what you're talking about."), "I don't know what you're talking about.", now - 1000));
        mine.add(db.insert(SpanCodec.encode("Ask not whence the thunder comes."), "Ask not whence the thunder comes.", now - 4000));
        mine.add(db.insert(SpanCodec.encode("She has a red car."), "She has a red car.", now - 3000));
        mine.add(db.insert(bold("I gotta take off now, see ya!", "take off"), "I gotta take off now, see ya!", now));
        try {
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    try {
                        idle();
                        save(a.getWindow().getDecorView(), "12_botao_traduzir");
                        a.findViewById(R.id.btnTranslate).performClick();
                        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
                        save(a.getWindow().getDecorView(), "12b_traduzindo");
                        AiAudioTest.waitFor(() -> !GptJobs.get(a).translating());
                        idle();
                        save(a.getWindow().getDecorView(), "13_traducao");
                        RecyclerView list = a.findViewById(R.id.list);
                        // Mais embaixo: grupos onde o português muda a ordem ("a red car", "Ask not")
                        list.scrollToPosition(list.getAdapter().getItemCount() - 1);
                        idle();
                        save(a.getWindow().getDecorView(), "13c_grupos_de_palavras");
                        list.scrollToPosition(0);
                        idle();
                        RecyclerView.ViewHolder vh = list.findViewHolderForAdapterPosition(1);
                        vh.itemView.findViewById(R.id.card).performLongClick();
                        idle();
                        Dialog menu = ShadowDialog.getLatestDialog();
                        save(menu.getWindow().getDecorView(), "14_menu_meaning");
                        menu.findViewById(R.id.menuMeaning).performClick();
                        idle();
                        AiAudioTest.waitFor(() -> GptJobs.get(a).meaningFor() < 0 && fake.count("/v1/responses") >= 2);
                        idle();
                        save(a.getWindow().getDecorView(), "15_meaning");
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
            }
            try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
                sc.onActivity(a -> {
                    try {
                        idle();
                        scrollTo(a, R.id.rowFixer);
                        save(a.getWindow().getDecorView(), "16_chatgpt_config");
                        scrollTo(a, R.id.rowGptUsed);
                        save(a.getWindow().getDecorView(), "17_consumo_chatgpt");
                        a.findViewById(R.id.rowGptBalance).performClick();
                        idle();
                        save(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "18_saldo_openai");
                        ShadowDialog.getLatestDialog().dismiss();
                        idle();
                        a.findViewById(R.id.rowApiKey).performClick();
                        idle();
                        save(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "19_chave_openai");
                        ShadowDialog.getLatestDialog().dismiss();
                        idle();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
            }
        } finally {
            OpenAi.http = real;
            prefs.setGptKey(null);
            prefs.setGptBalance(0);
            prefs.resetGptUsage(0);
            long t = System.currentTimeMillis();
            for (long id : mine) db.setStatus(id, Phrase.DELETED, t);
            for (long id : hidden) db.setStatus(id, Phrase.ACTIVE, t);
        }
    }

    @Test
    public void expressionsAndContext() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        Prefs prefs = Prefs.get(ctx);
        prefs.setAnimations(false);
        prefs.setLastUpdateCheck(System.currentTimeMillis());
        prefs.setDraft(null);
        AiAudioTest.useTestKey();
        FakeOpenAi fake = new FakeOpenAi();
        OpenAi.Http real = OpenAi.http;
        OpenAi.http = fake;
        prefs.setGptKey(FakeOpenAi.KEY);
        prefs.setLevel("B2"); // as respostas de mentira não explicam cada palavra, como o A1 pede
        prefs.setExprEnabled(true);
        prefs.setCtxLang("pt");
        PhraseDb db = PhraseDb.get(ctx);
        java.util.List<Long> hidden = new java.util.ArrayList<>();
        long now = System.currentTimeMillis();
        for (Phrase p : db.active()) {
            hidden.add(p.id);
            db.setStatus(p.id, Phrase.DELETED, now);
        }
        java.util.List<Long> mine = new java.util.ArrayList<>();
        mine.add(db.insert(SpanCodec.encode("I don't know what you're talking about."), "I don't know what you're talking about.", now - 1000));
        long take = db.insert(bold("I gotta take off now, see ya!", "take off"), "I gotta take off now, see ya!", now);
        mine.add(take);
        try {
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    try {
                        idle();
                        a.findViewById(R.id.btnTranslate).performClick();
                        AiAudioTest.waitFor(() -> !GptJobs.get(a).translating());
                        idle();
                        save(a.getWindow().getDecorView(), "20_identificador_de_expressoes");
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
            }
            try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
                sc.onActivity(a -> {
                    try {
                        idle();
                        scrollTo(a, R.id.rowTranslate);
                        save(a.getWindow().getDecorView(), "21_config_identificador_e_selecionador");
                        a.findViewById(R.id.rowCtx).performClick();
                        idle();
                        save(a.getWindow().getDecorView(), "21b_config_selecionador_ligado");
                        a.findViewById(R.id.rowCtxLang).performClick();
                        idle();
                        save(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "21c_idioma_das_explicacoes");
                        ShadowDialog.getLatestDialog().dismiss();
                        idle();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
            }
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    try {
                        idle();
                        RecyclerView list = a.findViewById(R.id.list);
                        RecyclerView.ViewHolder vh = list.findViewHolderForAdapterPosition(1);
                        a.onUnderstand(db.find(take), 8, 16, false, vh.itemView.findViewById(R.id.card));
                        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
                        Dialog d = ShadowDialog.getLatestDialog();
                        TextView text = d.findViewById(R.id.understandText);
                        AiAudioTest.waitFor(() -> text.getVisibility() == View.VISIBLE);
                        idle();
                        save(d.getWindow().getDecorView(), "22_entender_significado");
                        d.dismiss();
                        idle();
                        // Em inglês e só um pedaço ("take" de "take off"): a estrutura inteira, sem tradução
                        prefs.setCtxLang("en");
                        a.onUnderstand(db.find(take), 8, 12, false, vh.itemView.findViewById(R.id.card));
                        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
                        Dialog d2 = ShadowDialog.getLatestDialog();
                        TextView text2 = d2.findViewById(R.id.understandText);
                        AiAudioTest.waitFor(() -> text2.getVisibility() == View.VISIBLE);
                        idle();
                        save(d2.getWindow().getDecorView(), "22b_entender_significado_em_ingles");
                        d2.dismiss();
                        idle();
                        // Explicação com gramática
                        prefs.setCtxLang("pt");
                        a.onUnderstand(db.find(take), 8, 16, true, vh.itemView.findViewById(R.id.card));
                        Dialog d3 = ShadowDialog.getLatestDialog();
                        AiAudioTest.waitFor(() -> { idle(); return d3.findViewById(R.id.understandText).getVisibility() == View.VISIBLE; });
                        save(d3.getWindow().getDecorView(), "22c_explicacao_com_gramatica");
                        d3.dismiss();
                        idle();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
            }
        } finally {
            OpenAi.http = real;
            prefs.setCtxEnabled(false);
            prefs.setExprEnabled(false);
            prefs.setCtxLang("pt");
            prefs.setTranslateEnabled(false);
            prefs.setGptKey(null);
            prefs.resetGptUsage(0);
            long t = System.currentTimeMillis();
            for (long id : mine) db.setStatus(id, Phrase.DELETED, t);
            for (long id : hidden) db.setStatus(id, Phrase.ACTIVE, t);
        }
    }

    /** Gerador de exemplos de uso: o botão ao lado de "Frases", as configurações, os campos e só os exemplos. */
    @Test
    public void examplesGenerator() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        Prefs prefs = Prefs.get(ctx);
        prefs.setAnimations(false);
        prefs.setLastUpdateCheck(System.currentTimeMillis());
        prefs.setDraft(null);
        seed(ctx);
        AiAudioTest.useTestKey();
        FakeOpenAi fake = new FakeOpenAi();
        OpenAi.Http real = OpenAi.http;
        OpenAi.http = fake;
        prefs.setGptKey(FakeOpenAi.KEY);
        prefs.setLevel("B2"); // as respostas de mentira não explicam cada palavra, como o A1 pede
        prefs.setExamplesEnabled(true);
        prefs.setExamplesMark("b");
        prefs.setExamplesColor("green");
        try {
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    try {
                        idle();
                        save(a.getWindow().getDecorView(), "23_botao_exemplos_de_uso");
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
            }
            try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
                sc.onActivity(a -> {
                    try {
                        idle();
                        scrollTo(a, R.id.rowExamples);
                        save(a.getWindow().getDecorView(), "23b_config_gerador_de_exemplos");
                        a.findViewById(R.id.rowExColor).performClick();
                        idle();
                        save(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "23c_cor_dos_exemplos");
                        ShadowDialog.getLatestDialog().dismiss();
                        idle();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
            }
            try (ActivityScenario<ExamplesActivity> sc = ActivityScenario.launch(ExamplesActivity.class)) {
                sc.onActivity(a -> {
                    try {
                        idle();
                        ((android.widget.EditText) a.findViewById(R.id.termInput)).setText("back away");
                        ((android.widget.EditText) a.findViewById(R.id.defInput)).setText("to move backwards away from something because you are afraid");
                        a.findViewById(R.id.root).requestFocus();
                        idle();
                        save(a.getWindow().getDecorView(), "23d_gerador_de_exemplos");
                        a.findViewById(R.id.btnGenerate).performClick();
                        android.view.ViewGroup list = a.findViewById(R.id.resultsList);
                        AiAudioTest.waitFor(() -> list.getChildCount() > 0);
                        idle();
                        save(a.getWindow().getDecorView(), "23e_exemplos_com_definicao");
                        // O ícone de tradução nos dois primeiros exemplos
                        for (int i = 0; i < 2; i++) {
                            View row = list.getChildAt(i);
                            row.findViewWithTag("tr").performClick();
                            AiAudioTest.waitFor(() -> row.findViewWithTag("gloss").getVisibility() == View.VISIBLE);
                        }
                        idle();
                        save(a.getWindow().getDecorView(), "23e2_exemplo_traduzido");
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
            }
            // Sublinhado no azul do app (o padrão), sem definição: separados por significado
            prefs.setExamplesMark("u");
            prefs.setExamplesColor("blue");
            try (ActivityScenario<ExamplesActivity> sc = ActivityScenario.launch(ExamplesActivity.class)) {
                sc.onActivity(a -> {
                    try {
                        idle();
                        ((android.widget.EditText) a.findViewById(R.id.termInput)).setText("pick");
                        a.findViewById(R.id.btnMinus).performClick();
                        a.findViewById(R.id.btnMinus).performClick();
                        a.findViewById(R.id.btnGenerate).performClick();
                        android.view.ViewGroup list = a.findViewById(R.id.resultsList);
                        AiAudioTest.waitFor(() -> list.getChildCount() > 0);
                        idle();
                        save(a.getWindow().getDecorView(), "23f_exemplos_por_significado");
                        a.findViewById(R.id.btnNew).performClick();
                        ((android.widget.EditText) a.findViewById(R.id.defInput)).setText("to cook food in an oven");
                        a.findViewById(R.id.btnGenerate).performClick();
                        AiAudioTest.waitFor(() -> a.findViewById(R.id.errorBox).getVisibility() == View.VISIBLE);
                        a.findViewById(R.id.root).requestFocus();
                        idle();
                        save(a.getWindow().getDecorView(), "23g_exemplos_definicao_errada");
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
            }
        } finally {
            OpenAi.http = real;
            prefs.setExamplesEnabled(false);
            prefs.setExamplesMark("u");
            prefs.setExamplesColor("blue");
            prefs.setExamplesCount(Examples.DEFAULT);
            prefs.setGptKey(null);
            prefs.resetGptUsage(0);
        }
    }

    /** Treino: a lista, tocando (com a palavra falada), só os áudios e as repetições; e o topo num celular estreito. */
    @Test
    public void training() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        Prefs prefs = Prefs.get(ctx);
        prefs.setAnimations(false);
        prefs.setLastUpdateCheck(System.currentTimeMillis());
        AiAudioTest.useTestKey();
        FakeEleven fake = new FakeEleven();
        PhraseAudio.get(ctx).http = fake;
        prefs.setElevenKey(FakeEleven.KEY);
        prefs.setTtsVoice("lib-maya-na-conta", "Maya - calm teacher");
        prefs.setTtsEnabled(true);
        prefs.setAudioFolderAsked();
        AiAudioTest.clearAudio(ctx);
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(ds -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(2400, 0));
        PhraseDb db = PhraseDb.get(ctx);
        for (Phrase p : db.active()) db.setStatus(p.id, Phrase.LEARNED, System.currentTimeMillis());
        String[] texts = {"Break a leg tonight!", "IT COULD ADD UP TO A LOT OF MONEY.", "What is with all the fuckin' padlocks?",
                "I don't know what you're talking about.", "We're gonna get you cleaned up."};
        long t = System.currentTimeMillis() - 10_000;
        List<String> all = new java.util.ArrayList<>();
        for (int i = 0; i < texts.length; i++) {
            db.insert(SpanCodec.encode(texts[i]), texts[i], t + i * 1000L);
            all.add(texts[i]);
        }
        boolean[] done = {false};
        PhraseAudio.get(ctx).setBatchListener(new PhraseAudio.BatchListener() {
            @Override
            public void onProgress(int d, int total) {
            }

            @Override
            public void onFinished(int made, int missing, boolean cancelled, String error, boolean keyProblem, boolean folderProblem) {
                done[0] = true;
            }
        });
        PhraseAudio.get(ctx).downloadAll(all);
        AiAudioTest.waitFor(() -> done[0]);
        PhraseAudio.get(ctx).setBatchListener(null);
        java.util.Map<String, Integer> reps = new java.util.HashMap<>();
        prefs.setTrainRepeats(reps);
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                try {
                    idle();
                    save(a.getWindow().getDecorView(), "treino_0_topo");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
        try (ActivityScenario<TrainingActivity> sc = ActivityScenario.launch(TrainingActivity.class)) {
            sc.onActivity(a -> {
                try {
                    AiAudioTest.waitFor(() -> a.items.size() == 5);
                    idle();
                    prefs.setTrainRepeats(Training.withRepeat(prefs.trainRepeats(), a.items.get(1).key, 3, null));
                    a.findViewById(R.id.trainList).getRootView().requestLayout();
                    ((RecyclerView) a.findViewById(R.id.trainList)).getAdapter().notifyDataSetChanged();
                    idle();
                    save(a.getWindow().getDecorView(), "treino_1_lista");
                    prefs.setWordHighlight(true);
                    a.start(1, false);
                    Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1100));
                    save(a.getWindow().getDecorView(), "treino_2_tocando");
                    a.stopRun();
                    a.findViewById(R.id.btnHide).performClick();
                    a.start(3, true);
                    Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
                    save(a.getWindow().getDecorView(), "treino_3_so_audios");
                    a.stopRun();
                    a.findViewById(R.id.btnHide).performClick();
                    a.showRepeat(1);
                    idle();
                    save(a.repeatSheet().getWindow().getDecorView(), "treino_4_repeticoes");
                    a.repeatSheet().dismiss();
                    idle();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        } finally {
            prefs.setWordHighlight(false);
            prefs.setTrainHideText(false);
            prefs.setTrainRepeats(new java.util.HashMap<>());
        }
        try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
            sc.onActivity(a -> {
                try {
                    idle();
                    View row = a.findViewById(R.id.rowWordHighlight);
                    androidx.core.widget.NestedScrollView scroll = a.findViewById(R.id.scroll);
                    android.graphics.Rect r = new android.graphics.Rect();
                    row.getDrawingRect(r);
                    scroll.offsetDescendantRectToMyCoords(row, r);
                    scroll.scrollTo(0, Math.max(0, r.top + scroll.getScrollY() - 900));
                    idle();
                    save(a.getWindow().getDecorView(), "treino_5_configuracoes");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }

    /** O topo num celular estreito (360 dp): o título e os quatro botões cabem. */
    @Test
    @Config(sdk = 34, qualifiers = "w360dp-h780dp-xhdpi")
    public void narrowHeader() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        Prefs.get(ctx).setAnimations(false);
        Prefs.get(ctx).setLastUpdateCheck(System.currentTimeMillis());
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                try {
                    idle();
                    save(a.getWindow().getDecorView(), "treino_6_topo_estreito");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }

    @Test
    public void screens() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        Prefs.get(ctx).setAnimations(false);
        Prefs.get(ctx).setLastUpdateCheck(System.currentTimeMillis());
        Prefs.get(ctx).setAiEnabled(true);
        Prefs.get(ctx).setDraft(null);
        seed(ctx);
        // Áudio ligado com um ElevenLabs de mentira: o alto-falante aparece ao lado da contagem
        AiAudioTest.useTestKey();
        FakeEleven fake = new FakeEleven();
        PhraseAudio.get(ctx).http = fake;
        Prefs.get(ctx).setElevenKey(FakeEleven.KEY);
        Prefs.get(ctx).setTtsVoice("voz-sarah", "Sarah");
        Prefs.get(ctx).setTtsEnabled(true);
        AiAudioTest.clearAudio(ctx);
        Prefs.get(ctx).forgetAudioFolderAsked();
        // Pastas do celular de mentira, para escolher a pasta dos áudios
        File docs = java.nio.file.Files.createTempDirectory("pastas").toFile();
        FakeDocs.install(docs);
        android.net.Uri musicFolder = FakeDocs.tree("Music/Rascunho de Frases");

        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                try {
                    idle();
                    save(a.getWindow().getDecorView(), "1_inicio");
                    a.findViewById(R.id.editorHeader).performClick();
                    idle();
                    RichEditText et = a.findViewById(R.id.editText);
                    et.setText("Break a leg tonight!");
                    android.widget.LinearLayout colors = a.findViewById(R.id.colorRow);
                    et.setSelection(8, 11);
                    a.findViewById(R.id.btnBold).performClick();
                    colors.getChildAt(1).performClick();
                    // uma cor por letra em "tonight", escolhidas uma a uma
                    int[] pick = {2, 3, 4, 5, 1, 2, 3};
                    for (int i = 0; i < pick.length; i++) {
                        et.setSelection(12 + i, 13 + i);
                        colors.getChildAt(pick[i]).performClick();
                    }
                    et.requestFocus();
                    et.setSelection(14, 15);
                    idle();
                    // Teclado simulado (o Robolectric não desenha o teclado de verdade)
                    View root = a.findViewById(R.id.root);
                    int ime = (int) (300 * a.getResources().getDisplayMetrics().density);
                    androidx.core.view.ViewCompat.dispatchApplyWindowInsets(root, new androidx.core.view.WindowInsetsCompat.Builder()
                            .setInsets(androidx.core.view.WindowInsetsCompat.Type.ime(), androidx.core.graphics.Insets.of(0, 0, 0, ime))
                            .setVisible(androidx.core.view.WindowInsetsCompat.Type.ime(), true).build());
                    idle();
                    saveWithKeyboard(a.getWindow().getDecorView(), "2_editor_teclado", ime);
                    androidx.core.view.ViewCompat.dispatchApplyWindowInsets(root, new androidx.core.view.WindowInsetsCompat.Builder().build());
                    idle();
                    ((com.google.android.material.button.MaterialButtonToggleGroup) a.findViewById(R.id.paletteGroup)).check(R.id.palHighlight);
                    idle();
                    save(a.getWindow().getDecorView(), "2_editor");

                    RecyclerView list = a.findViewById(R.id.list);
                    a.findViewById(R.id.editorHeader).performClick();
                    idle();
                    RecyclerView.ViewHolder vh = list.findViewHolderForAdapterPosition(1);
                    vh.itemView.findViewById(R.id.btnDelete).performClick();
                    idle();
                    Dialog sheet = ShadowDialog.getLatestDialog();
                    save(sheet.getWindow().getDecorView(), "3_apagar_folha");
                    sheet.dismiss();
                    idle();
                    vh.itemView.findViewById(R.id.card).performLongClick();
                    idle();
                    Dialog menu = ShadowDialog.getLatestDialog();
                    save(menu.getWindow().getDecorView(), "4_menu");
                    menu.findViewById(R.id.menuInfo).performClick();
                    idle();
                    save(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "5_informacoes");
                    ShadowDialog.getLatestDialog().dismiss();
                    idle();
                    // Alto-falante: na primeira vez pergunta onde guardar, depois baixa o áudio de todas as frases
                    a.findViewById(R.id.btnTts).performClick();
                    idle();
                    Dialog where = ShadowDialog.getLatestDialog();
                    save(where.getWindow().getDecorView(), "1c_onde_guardar");
                    ((androidx.appcompat.app.AlertDialog) where).getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
                    idle();
                    Intent pickFolder = Shadows.shadowOf(a).getNextStartedActivityForResult().intent;
                    Shadows.shadowOf(a).receiveResult(pickFolder, android.app.Activity.RESULT_OK, new Intent().setData(musicFolder));
                    AiAudioTest.waitFor(() -> !PhraseAudio.get(a).inApp() && !PhraseAudio.get(a).batchRunning() && fake.count("/v1/text-to-speech/") > 0);
                    Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
                    save(a.getWindow().getDecorView(), "1b_audio_pronto");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }

        try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
            sc.onActivity(a -> {
                try {
                    idle();
                    save(a.getWindow().getDecorView(), "6_configuracoes");
                    // Contadores e sincronização
                    View card = (View) a.findViewById(R.id.rowCountToday).getParent();
                    ((androidx.core.widget.NestedScrollView) a.findViewById(R.id.scroll)).scrollTo(0, card.getTop() - 140);
                    idle();
                    save(a.getWindow().getDecorView(), "6b_contadores_sincronizacao");
                    a.findViewById(R.id.btnResetAll).performClick();
                    idle();
                    save(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "6c_zerar");
                    ShadowDialog.getLatestDialog().dismiss();
                    // Apagar frases: de um dia (a lista dos dias) ou de todos os dias
                    View del = (View) a.findViewById(R.id.rowDeleteDay).getParent();
                    ((androidx.core.widget.NestedScrollView) a.findViewById(R.id.scroll)).scrollTo(0, del.getTop() - 140);
                    idle();
                    save(a.getWindow().getDecorView(), "6c2_apagar_frases");
                    if (a.findViewById(R.id.btnDeleteDay).isEnabled()) {
                        a.findViewById(R.id.btnDeleteDay).performClick();
                        idle();
                        save(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "6c3_apagar_frases_de_um_dia");
                        ShadowDialog.getLatestDialog().dismiss();
                    }
                    ((androidx.core.widget.NestedScrollView) a.findViewById(R.id.scroll)).scrollTo(0, card.getTop() - 140);
                    idle();
                    a.findViewById(R.id.rowSync).performClick();
                    idle();
                    Dialog d = ShadowDialog.getLatestDialog();
                    d.findViewById(R.id.btnNewCode).performClick();
                    idle();
                    save(d.getWindow().getDecorView(), "6d_sincronizacao");
                    d.dismiss();
                    idle();
                    // Áudio das frases (ElevenLabs)
                    View audioCard = (View) a.findViewById(R.id.rowTts).getParent();
                    ((androidx.core.widget.NestedScrollView) a.findViewById(R.id.scroll)).scrollTo(0, audioCard.getTop() - 140);
                    idle();
                    save(a.getWindow().getDecorView(), "6e_audio");
                    a.findViewById(R.id.rowElevenKey).performClick();
                    idle();
                    save(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "6f_chave_elevenlabs");
                    // A mesma janela com o teclado aberto (só a parte de cima da tela sobra)
                    View keyDecor = ShadowDialog.getLatestDialog().getWindow().getDecorView();
                    keyDecor.measure(View.MeasureSpec.makeMeasureSpec(keyDecor.getWidth(), View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec((int) (300 * a.getResources().getDisplayMetrics().density), View.MeasureSpec.AT_MOST));
                    keyDecor.layout(0, 0, keyDecor.getWidth(), keyDecor.getMeasuredHeight());
                    Bitmap small = Bitmap.createBitmap(keyDecor.getWidth(), keyDecor.getMeasuredHeight(), Bitmap.Config.ARGB_8888);
                    Canvas sc2 = new Canvas(small);
                    sc2.drawColor(Color.LTGRAY);
                    keyDecor.draw(sc2);
                    try (FileOutputStream os = new FileOutputStream(new File(DIR, "6f2_chave_com_teclado.png"))) {
                        small.compress(Bitmap.CompressFormat.PNG, 100, os);
                    }
                    ShadowDialog.getLatestDialog().dismiss();
                    idle();
                    a.findViewById(R.id.rowVoice).performClick();
                    idle();
                    Dialog sheet = ShadowDialog.getLatestDialog();
                    RecyclerView voices = sheet.findViewById(R.id.voiceList);
                    AiAudioTest.waitFor(() -> voices.getAdapter().getItemCount() == 2);
                    idle();
                    save(sheet.getWindow().getDecorView(), "6g_vozes");
                    ((com.google.android.material.button.MaterialButtonToggleGroup) sheet.findViewById(R.id.voiceTabs)).check(R.id.tabLibrary);
                    AiAudioTest.waitFor(() -> fake.count("/v1/shared-voices") > 0 && voices.getAdapter().getItemCount() == 2);
                    idle();
                    save(sheet.getWindow().getDecorView(), "6h_biblioteca");
                    sheet.dismiss();
                    idle();
                    a.findViewById(R.id.rowAudioFolder).performClick();
                    idle();
                    save(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "6i_pasta_dos_audios");
                    ShadowDialog.getLatestDialog().dismiss();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }

        Intent lock = new Intent(ctx, LockActivity.class).putExtra(LockActivity.EXTRA_MODE, LockActivity.MODE_UNLOCK);
        try (ActivityScenario<LockActivity> sc = ActivityScenario.launch(lock)) {
            sc.onActivity(a -> {
                try {
                    a.findViewById(R.id.key2).performClick();
                    a.findViewById(R.id.key5).performClick();
                    idle();
                    save(a.getWindow().getDecorView(), "7_bloqueio");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }

        Intent review = new Intent(ctx, ReviewActivity.class).putExtra(ReviewActivity.EXTRA_CONTENT,
                SpanCodec.encode("I never thougth I'd see y0u again, not after everything we've been trough."));
        try (ActivityScenario<ReviewActivity> sc = ActivityScenario.launch(review)) {
            sc.onActivity(a -> {
                try {
                    // Simula a resposta da IA (sem rede)
                    java.lang.reflect.Method m = ReviewActivity.class.getDeclaredMethod("onResult", TypoFixer.Result.class);
                    m.setAccessible(true);
                    m.invoke(a, TypoFixer.parse("{\"corrected\":\"I never thought I'd see you again, not after everything we've been through.\",\"changes\":["
                            + "{\"original\":\"thougth\",\"fixed\":\"thought\",\"kind\":\"spelling\"},{\"original\":\"y0u\",\"fixed\":\"you\",\"kind\":\"ocr\"},"
                            + "{\"original\":\"trough\",\"fixed\":\"through\",\"kind\":\"spelling\"}]}", ""));
                    idle();
                    save(a.getWindow().getDecorView(), "8_revisao_ia");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }

        com.google.mlkit.common.sdkinternal.MlKitContext.initializeIfNeeded(ctx);
        try (ActivityScenario<OcrActivity> sc = ActivityScenario.launch(OcrActivity.class)) {
            sc.onActivity(a -> {
                try {
                    // Imagem de exemplo com "legenda" desenhada, linhas simuladas
                    Bitmap bmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(bmp);
                    c.drawColor(0xFF1C2230);
                    android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                    p.setColor(Color.WHITE);
                    p.setTextSize(44);
                    p.setTextAlign(android.graphics.Paint.Align.CENTER);
                    c.drawText("I never thought I'd see you again,", 640, 560, p);
                    c.drawText("not after everything we've been through.", 640, 620, p);
                    p.setTextSize(30);
                    p.setColor(0xFF9BE7B8);
                    c.drawText("EXIT", 1180, 70, p);
                    OcrImageView iv = a.findViewById(R.id.ocrImage);
                    iv.setBitmap(bmp);
                    java.util.List<OcrImageView.Line> lines = new java.util.ArrayList<>();
                    lines.add(new OcrImageView.Line("EXIT", new android.graphics.Rect(1145, 40, 1215, 80), false));
                    lines.add(new OcrImageView.Line("I never thought I'd see you again,", new android.graphics.Rect(285, 522, 995, 572), true));
                    lines.add(new OcrImageView.Line("not after everything we've been through.", new android.graphics.Rect(245, 582, 1035, 632), true));
                    iv.setLines(lines);
                    a.findViewById(R.id.emptyState).setVisibility(View.GONE);
                    java.lang.reflect.Method m = OcrActivity.class.getDeclaredMethod("updatePreview");
                    m.setAccessible(true);
                    m.invoke(a);
                    idle();
                    a.findViewById(R.id.viewTools).setVisibility(View.VISIBLE);
                    iv.fitToText(false);
                    idle();
                    save(a.getWindow().getDecorView(), "9_ocr");
                    java.lang.reflect.Method b = OcrActivity.class.getDeclaredMethod("buildLinesList");
                    b.setAccessible(true);
                    b.invoke(a);
                    a.findViewById(R.id.btnViewMode).performClick();
                    idle();
                    save(a.getWindow().getDecorView(), "10_ocr_lista");
                    // Tela cheia: só a imagem, com a barra para usar o texto
                    a.findViewById(R.id.btnViewMode).performClick();
                    a.findViewById(R.id.btnFullscreen).performClick();
                    idle();
                    iv.fitToText(false);
                    idle();
                    save(a.getWindow().getDecorView(), "11_ocr_tela_cheia");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }
}
