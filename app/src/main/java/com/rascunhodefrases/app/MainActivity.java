package com.rascunhodefrases.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.net.Uri;
import android.text.Html;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.SpannedString;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity implements PhraseAdapter.Callbacks, SyncManager.Listener, PhraseAudio.BatchListener, GptJobs.Listener {
    public static final String EXTRA_OCR_TEXT = "ocr_text";
    /** Texto enviado pelo menu de copiar e colar de outro app ("Enviar frase p/ app"). */
    public static final String EXTRA_EDITOR_TEXT = "editor_text";
    private static final Locale PT_BR = new Locale("pt", "BR");

    private PhraseDb db;
    private Prefs prefs;
    private RecyclerView list;
    private PhraseAdapter adapter;
    private RichEditorController editor;

    private TextView dateText, totalNumber, learnedNumber, rateNumber, goalText, statusChip, rateLine, listCount, emptyText, editorLabel;
    private LinearProgressIndicator goalBar;
    private View editorCard, editorHeader, editorPanel, plusBox, chevron, btnUndo, btnRedo, btnDiscard, formatBar;
    private MaterialSwitch switchAi;

    private boolean expanded = false;
    private int shownTotal = -1, shownLearned = -1, shownRate = -1;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable midnight = this::onNewDay;
    /** Com o app aberto, sincroniza a cada minuto (as frases do computador chegam sozinhas). */
    private final Runnable syncTick = new Runnable() {
        @Override
        public void run() {
            sync.request(0);
            handler.postDelayed(this, 60_000);
        }
    };
    private SyncManager sync;
    private PhraseAudio audio;
    private ImageButton btnTts;
    private TextView ttsProgress;
    private GptJobs gpt;
    private ImageButton btnTranslate;
    /** Gerador de exemplos de uso (ao lado de "Frases"): só com ele ligado nas configurações. */
    private ImageButton btnExamples;
    /** Frases esperando os áudios que faltam para ir ao Anki (null = nenhuma). */
    private List<Phrase> ankiWaiting;
    /** O baralho escolhido para elas. */
    private String ankiDeck;
    private TextView trProgress;
    private ActivityResultLauncher<Intent> ocrLauncher;
    private ActivityResultLauncher<Intent> reviewLauncher;
    private ActivityResultLauncher<Uri> folderLauncher;
    private Dialog menuDialog;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        db = PhraseDb.get(this);
        prefs = Prefs.get(this);
        sync = SyncManager.get(this);
        audio = PhraseAudio.get(this);
        gpt = GptJobs.get(this);
        Ui.edgeToEdge(this, findViewById(R.id.root));

        list = findViewById(R.id.list);
        dateText = findViewById(R.id.dateText);
        list.setLayoutManager(new LinearLayoutManager(this));
        View header = LayoutInflater.from(this).inflate(R.layout.item_header, list, false);
        totalNumber = header.findViewById(R.id.totalNumber);
        learnedNumber = header.findViewById(R.id.learnedNumber);
        rateNumber = header.findViewById(R.id.rateNumber);
        goalText = header.findViewById(R.id.goalText);
        statusChip = header.findViewById(R.id.statusChip);
        goalBar = header.findViewById(R.id.goalBar);
        rateLine = header.findViewById(R.id.rateLine);
        // Tocar nos contadores esconde; a barra que fica no lugar mostra de novo
        View statsCard = header.findViewById(R.id.statsCard), statsBar = header.findViewById(R.id.statsBar);
        Runnable bindStats = () -> {
            statsCard.setVisibility(prefs.statsHidden() ? View.GONE : View.VISIBLE);
            statsBar.setVisibility(prefs.statsHidden() ? View.VISIBLE : View.GONE);
        };
        statsCard.setOnClickListener(v -> {
            prefs.setStatsHidden(true);
            bindStats.run();
        });
        statsBar.setOnClickListener(v -> {
            prefs.setStatsHidden(false);
            bindStats.run();
        });
        ViewCompat.replaceAccessibilityAction(statsCard, androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK, "esconder os contadores", null);
        bindStats.run();
        listCount = header.findViewById(R.id.listCount);
        btnTts = header.findViewById(R.id.btnTts);
        ttsProgress = header.findViewById(R.id.ttsProgress);
        btnTts.setOnClickListener(v -> onTtsAll());
        btnTranslate = header.findViewById(R.id.btnTranslate);
        trProgress = header.findViewById(R.id.trProgress);
        btnTranslate.setOnClickListener(v -> onTranslateAll());
        btnExamples = header.findViewById(R.id.btnExamples);
        btnExamples.setOnClickListener(v -> startActivity(new Intent(this, ExamplesActivity.class)));
        header.findViewById(R.id.btnAnki).setOnClickListener(v -> sendToAnki(adapter.items()));
        emptyText = header.findViewById(R.id.emptyText);
        editorCard = header.findViewById(R.id.editorCard);
        editorHeader = header.findViewById(R.id.editorHeader);
        editorPanel = header.findViewById(R.id.editorPanel);
        editorLabel = header.findViewById(R.id.editorLabel);
        plusBox = header.findViewById(R.id.plusIcon);
        chevron = header.findViewById(R.id.chevron);
        btnUndo = header.findViewById(R.id.btnUndo);
        btnRedo = header.findViewById(R.id.btnRedo);
        btnDiscard = header.findViewById(R.id.btnDiscard);
        switchAi = header.findViewById(R.id.switchAi);
        formatBar = findViewById(R.id.formatBar);

        editor = new RichEditorController(this, header, formatBar);
        editor.setListener(() -> {
            updateEditorLabel();
            if (editor.editText().hasFocus()) revealEditor(false);
        });
        editor.editText().setOnFocusChangeListener((v, has) -> {
            if (has && expanded) list.postDelayed(() -> revealEditor(true), 250);
        });
        // Quando o teclado abre ou fecha, a lista muda de altura: ajusta a caixa de texto e rola até ela.
        list.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t == ob - ot) return;
            updateEditorMaxHeight();
            if (expanded && editor.editText().hasFocus()) revealAfterLayout(true);
        });

        adapter = new PhraseAdapter(this);
        ConcatAdapter concat = new ConcatAdapter(new ConcatAdapter.Config.Builder()
                .setIsolateViewTypes(false)
                .setStableIdMode(ConcatAdapter.Config.StableIdMode.SHARED_STABLE_IDS)
                .build(), new HeaderAdapter(header), adapter);
        list.setAdapter(concat);
        list.setItemViewCacheSize(6);
        setupAnimator();

        findViewById(R.id.btnCamera).setOnClickListener(v -> ocrLauncher.launch(new Intent(this, OcrActivity.class)));
        findViewById(R.id.btnTrain).setOnClickListener(v -> startActivity(new Intent(this, TrainingActivity.class)));
        findViewById(R.id.btnSettings).setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        View btnSplit = findViewById(R.id.btnSplit);
        btnSplit.setOnClickListener(v -> SplitScreen.open(this));
        btnSplit.setOnLongClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            SplitScreen.chooseDefault(this, null);
            return true;
        });
        editorHeader.setOnClickListener(v -> setExpanded(!expanded, true));
        formatBar.findViewById(R.id.btnSave).setOnClickListener(v -> onSave());
        btnDiscard.setOnClickListener(v -> onDiscard());
        switchAi.setOnCheckedChangeListener((b, on) -> prefs.setAiEnabled(on));

        ocrLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
            if (r.getResultCode() == RESULT_OK && r.getData() != null) {
                String t = r.getData().getStringExtra(EXTRA_OCR_TEXT);
                if (t != null) putTextInEditor(t);
            }
        });
        // Pasta dos áudios escolhida na primeira vez (ou depois de um erro na pasta): baixa em seguida
        folderLauncher = registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), uri -> {
            if (uri == null) {
                prefs.setAudioFolderAsked();
                startTtsAll();
                return;
            }
            AudioFolder.use(this, uri, this::startTtsAll);
        });
        reviewLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
            if (r.getResultCode() != RESULT_OK || r.getData() == null) return;
            String json = r.getData().getStringExtra(ReviewActivity.EXTRA_CONTENT);
            String action = r.getData().getStringExtra(ReviewActivity.EXTRA_ACTION);
            if (json == null) return;
            if (ReviewActivity.ACTION_EDIT.equals(action)) {
                editor.setContent(SpanCodec.decode(json), true);
                setExpanded(true, true);
            } else {
                savePhrase(json, ReviewActivity.ACTION_SAVE_FIXED.equals(action));
            }
        });

        String draft = prefs.draft();
        if (draft != null) editor.setContent(SpanCodec.decode(draft), false);
        if (savedInstanceState != null && savedInstanceState.getBoolean("expanded")) setExpanded(true, false);
        updateEditorLabel();

        adapter.setItems(db.active());
        refreshCounters(false);
        // Só na primeira abertura: ao recriar a tela (ou abrir pelos recentes) o texto já foi colocado
        boolean fromHistory = (getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0;
        if (savedInstanceState == null && !fromHistory) handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    /** Texto compartilhado de outro app, enviado pelo menu de copiar e colar, ou vindo do leitor de imagem. */
    private void handleIntent(Intent i) {
        if (i == null) return;
        String text = null;
        if (Intent.ACTION_SEND.equals(i.getAction()) && "text/plain".equals(i.getType())) {
            text = i.getStringExtra(Intent.EXTRA_TEXT);
        } else if (i.hasExtra(EXTRA_OCR_TEXT)) {
            text = i.getStringExtra(EXTRA_OCR_TEXT);
        } else if (i.hasExtra(EXTRA_EDITOR_TEXT)) {
            text = i.getStringExtra(EXTRA_EDITOR_TEXT);
        }
        if (text != null && !text.trim().isEmpty()) {
            putTextInEditor(text.trim());
            i.removeExtra(EXTRA_OCR_TEXT);
            i.removeExtra(EXTRA_EDITOR_TEXT);
            i.removeExtra(Intent.EXTRA_TEXT);
        }
    }

    private void putTextInEditor(String t) {
        if (editor.isEmpty()) editor.setContent(t, true);
        else editor.append(t);
        list.scrollToPosition(0);
        setExpanded(true, true);
        Ui.pill(this, "Texto colocado no editor");
    }

    @Override
    protected void onRestoreInstanceState(Bundle in) {
        super.onRestoreInstanceState(in);
        editor.themeColors();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("expanded", expanded);
    }

    @Override
    protected void onResume() {
        super.onResume();
        switchAi.setChecked(prefs.aiEnabled());
        dateText.setText(todayLabel());
        refreshCounters(true);
        setupAnimator();
        scheduleMidnight();
        UpdateChecker.dailySilentCheck(this);
        sync.addListener(this);
        handler.removeCallbacks(syncTick);
        handler.post(syncTick);
        audio.setBatchListener(this);
        audio.refresh(null);
        bindTts();
        gpt.setListener(this);
        gpt.resumeAuto();
        adapter.setShowTranslation(prefs.translateOn());
        adapter.setShowExpressions(prefs.exprOn());
        adapter.setSelectable(prefs.ctxOn());
        btnExamples.setVisibility(prefs.examplesOn() ? View.VISIBLE : View.GONE);
        // A tradução (ou o meaning) pode ter terminado com o app fechado: a lista vem do banco de novo,
        // senão as frases traduzidas apareceriam sem tradução e iriam de novo para o ChatGPT
        adapter.replaceAll(db.active());
        bindTranslate();
        // Os áudios para o Anki podem ter terminado com o app fechado
        if (ankiWaiting != null && !audio.batchRunning()) {
            List<Phrase> waiting = ankiWaiting;
            ankiWaiting = null;
            if (missingAudio(waiting) == 0) openInAnki(waiting, true);
            else Ui.pill(this, "Faltam áudios: toque no Anki para enviar de novo", R.drawable.ic_send);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(midnight);
        handler.removeCallbacks(syncTick);
        sync.removeListener(this);
        audio.setBatchListener(null);
        gpt.setListener(null);
        audio.stop();
        prefs.setDraft(editor.isEmpty() ? null : SpanCodec.encode(editor.content()));
    }

    @Override
    public void onBackPressed() {
        if (expanded) {
            setExpanded(false, true);
            return;
        }
        super.onBackPressed();
    }

    private void setupAnimator() {
        if (!Ui.animationsOn(this)) {
            list.setItemAnimator(null);
            return;
        }
        DefaultItemAnimator a = new DefaultItemAnimator();
        a.setAddDuration(280);
        a.setRemoveDuration(200);
        a.setMoveDuration(280);
        a.setChangeDuration(0);
        a.setSupportsChangeAnimations(false);
        list.setItemAnimator(a);
    }

    // ---------- Sincronização ----------

    @Override
    public void onSyncDone(SyncClient.Result r, String error) {
        if (r == null || isFinishing()) return;
        if (r.phrases > 0) {
            adapter.replaceAll(db.active());
            Ui.pill(this, r.phrases == 1 ? "1 frase atualizada de outro aparelho"
                    : r.phrases + " frases atualizadas de outro aparelho", R.drawable.ic_cloud);
        }
        if (r.phrases > 0 || r.settings > 0) refreshCounters(true);
    }

    // ---------- Data e contadores ----------

    private String todayLabel() {
        String s = new SimpleDateFormat("EEEE, d 'de' MMMM", PT_BR).format(new Date());
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private void scheduleMidnight() {
        handler.removeCallbacks(midnight);
        long[] d = PhraseDb.today();
        handler.postDelayed(midnight, Math.max(1000, d[1] - System.currentTimeMillis() + 500));
    }

    private void onNewDay() {
        dateText.setText(todayLabel());
        refreshCounters(true);
        scheduleMidnight();
    }

    private void refreshCounters(boolean animate) {
        long[] d = PhraseDb.today();
        // Depois de "Zerar" nas configurações, só conta o que veio depois (nenhuma frase é apagada)
        long from = prefs.todayFrom(d[0]);
        int total = db.countTotal(from, d[1]);
        int learned = db.countLearned(from, d[1]);
        int goal = prefs.dailyGoal();
        int rate = total == 0 ? (learned > 0 ? 100 : 0) : Math.min(100, Math.round(learned * 100f / total));
        boolean anim = animate && Ui.animationsOn(this);

        countTo(totalNumber, shownTotal, total, "", anim);
        countTo(learnedNumber, shownLearned, learned, "", anim);
        countTo(rateNumber, shownRate, rate, "%", anim);
        shownTotal = total;
        shownLearned = learned;
        shownRate = rate;

        SpannableStringBuilder g = new SpannableStringBuilder("Meta: ");
        int st = g.length();
        g.append(String.valueOf(learned)).append(" de ").append(String.valueOf(goal));
        g.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), st, g.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        g.append(" aprendidas");
        goalText.setText(g);

        boolean hit = learned >= goal;
        String chip = hit ? "Meta batida!" : "Faltam " + (goal - learned);
        if (!chip.contentEquals(statusChip.getText())) {
            statusChip.setText(chip);
            statusChip.setTextColor(Ui.color(this, hit ? R.color.teal : R.color.orange));
            statusChip.setBackground(androidx.core.content.ContextCompat.getDrawable(this, R.drawable.bg_chip));
            statusChip.setBackgroundTintList(ColorStateList.valueOf(Ui.color(this, hit ? R.color.teal_tint : R.color.orange_tint)));
            if (anim) Ui.pop(statusChip);
        }
        int progress = Math.min(100, Math.round(learned * 100f / goal));
        goalBar.setIndicatorColor(Ui.color(this, hit ? R.color.teal : R.color.orange));
        goalBar.setProgressCompat(progress, anim);

        String verdict = hit ? "aprendendo bastante!" : rate >= 50 ? "bom ritmo, continue" : "abaixo da meta";
        rateLine.setText(learned + (learned == 1 ? " aprendida" : " aprendidas") + " ÷ " + total + " no total = " + rate + "% · " + verdict);

        int n = adapter.getItemCount();
        listCount.setText(n == 1 ? "1 frase" : n + " frases");
        emptyText.setVisibility(n == 0 ? View.VISIBLE : View.GONE);
        bindTts();
        bindTranslate();
    }

    // ---------- ChatGPT: tradução embaixo das partes e meaning ----------

    /** Os nomes de cada jeito de explicar (GptJobs.TR, DEF e PARTS): no botão, no menu da frase e nos avisos. */
    private static final String[] KIND_NAMES = {"Tradução linha a linha", "Definição em inglês", "Estrutura em partes (inglês)"};
    private static final String[] KIND_THE = {"a tradução linha a linha", "a definição em inglês", "a estrutura em partes (inglês)"};
    private static final String[] KIND_BY = {"pela tradução linha a linha", "pela definição em inglês", "pela estrutura em partes (inglês)"};
    private static final String[] KIND_GONE = {"Tradução linha a linha tirada", "Definição em inglês tirada", "Estrutura em partes tirada"};

    /** O que a frase tem: PARTS, DEF ou TR (também sem nada). */
    private static int kindOf(Phrase p) {
        return p.parts() ? GptJobs.PARTS : p.defined() ? GptJobs.DEF : GptJobs.TR;
    }

    /** Botão Traduzir entre a contagem de frases e o alto-falante: só com a tradução ligada. */
    private void bindTranslate() {
        if (btnTranslate == null) return;
        boolean def = prefs.explainKind() != GptJobs.TR;
        boolean on = prefs.translateOn() || def;
        String what = KIND_NAMES[prefs.explainKind()];
        btnTranslate.setVisibility(on ? View.VISIBLE : View.GONE);
        boolean busy = on && gpt.translating();
        trProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
        if (!on) return;
        int missing = 0, n = 0;
        for (Phrase p : adapter.items()) {
            n++;
            if (!p.explained()) missing++;
        }
        boolean done = !busy && n > 0 && missing == 0;
        btnTranslate.setImageResource(busy ? R.drawable.ic_stop : R.drawable.ic_translate);
        int pad = Ui.dp(this, busy ? 10 : 8);
        btnTranslate.setPadding(pad, pad, pad, pad);
        btnTranslate.setImageTintList(ColorStateList.valueOf(Ui.color(this, busy || done ? R.color.translation : R.color.muted)));
        trProgress.setText(busy && gpt.total() > 0 ? gpt.done() + "/" + gpt.total() : "…");
        btnTranslate.setContentDescription(busy ? what + ": " + gpt.done() + " de " + gpt.total() + ". Toque para parar"
                : missing > 0 ? (missing == 1 ? what + " da frase que ainda não tem" : what + " das " + missing + " frases que ainda não têm")
                : "Todas as frases já têm " + (def ? "tradução ou explicação em inglês" : "tradução linha a linha") + ". Toque para refazer todas");
    }

    private void onTranslateAll() {
        if (gpt.translating()) {
            gpt.cancel();
            return;
        }
        List<Phrase> items = adapter.items();
        if (items.isEmpty()) {
            Ui.pill(this, "Nenhuma frase na lista", R.drawable.ic_translate);
            return;
        }
        boolean any = false;
        for (Phrase p : items) any |= !p.explained();
        if (!any) {
            // Todas já têm tradução: pergunta antes de gastar tokens de novo
            int n = items.size();
            new MaterialAlertDialogBuilder(this)
                    .setTitle(prefs.explainKind() != GptJobs.TR ? "Refazer as explicações de todas?" : "Refazer a tradução linha a linha de todas?")
                    .setMessage(prefs.explainKind() != GptJobs.TR ? "Todas as frases já têm a tradução ou uma explicação em inglês. Cada uma refaz a que tem (gasta tokens). Para uma frase só: segure a frase."
                            : (n == 1 ? "A frase já tem tradução linha a linha" : "As " + n + " frases já têm tradução linha a linha")
                            + ". Refazer troca as traduções (gasta tokens). Para uma frase só: segure a frase → Refazer a tradução linha a linha.")
                    .setPositiveButton("Refazer", (d, w) -> {
                        if (gpt.translating()) return;
                        // As traduções escondidas (com a tradução desligada) ficam como estão
                        List<Phrase> again = new ArrayList<>();
                        for (Phrase p : adapter.items()) if (p.defined() || prefs.translateOn()) again.add(p);
                        gpt.translate(again, true);
                        bindTranslate();
                    })
                    .setNegativeButton("Cancelar", null)
                    .show();
            return;
        }
        if (Ui.animationsOn(this)) Ui.pop(btnTranslate);
        gpt.translate(items, false);
        bindTranslate();
    }

    private void translateOne(Phrase p, int kind) {
        if (gpt.translating()) {
            Ui.pill(this, "Espere terminar a tradução linha a linha que está andando", R.drawable.ic_translate);
            return;
        }
        if (kind != GptJobs.TR) {
            gpt.explainOne(p, kind);
        } else if (p.tr != null) {
            // Refazer: pede outra tradução possível, mandando a que não fez sentido
            gpt.translateAgain(p);
        } else {
            gpt.explainOne(p, GptJobs.TR);
        }
        bindTranslate();
    }

    private void askMeaning(Phrase p) {
        Ui.pill(this, "Pedindo o meaning ao ChatGPT…", R.drawable.ic_book);
        gpt.meaning(p);
    }

    private void clearExtra(Phrase p, String which) {
        int kind = kindOf(p);
        db.setExtra(p.id, which, null, System.currentTimeMillis());
        // As explicações do Identificador de expressões saem junto com a tradução
        if ("tr".equals(which)) db.setExtra(p.id, "nt", null, System.currentTimeMillis());
        sync.request(0);
        adapter.replaceAll(db.active());
        bindTranslate();
        Ui.pill(this, "tr".equals(which) ? KIND_GONE[kind] : "Meaning tirado", R.drawable.ic_check);
    }

    /** Selecionador de contexto: pop-up quadrado com a explicação da parte selecionada. */
    @Override
    public void onUnderstand(Phrase p, int start, int end, boolean grammar, View card) {
        String text = SpanCodec.decode(p.content).toString();
        int a = Math.max(0, Math.min(text.length(), start)), b = Math.max(a, Math.min(text.length(), end));
        String sel = text.substring(a, b).trim();
        if (Gpt.lettersOnly(sel).isEmpty()) {
            Ui.pill(this, "Selecione uma palavra, um pedaço da palavra ou uma parte da frase", R.drawable.ic_highlighter);
            return;
        }
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_understand, null);
        ((TextView) v.findViewById(R.id.understandSel)).setText("“" + sel + "”");
        String title = grammar ? "Explicação com gramática" : "Entender significado";
        ((TextView) v.findViewById(R.id.understandTitle)).setText(title);
        ((android.widget.ImageView) v.findViewById(R.id.understandIcon)).setImageResource(grammar ? R.drawable.ic_layers : R.drawable.ic_book);
        android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        d.setContentView(v);
        v.findViewById(R.id.understandClose).setOnClickListener(x -> d.dismiss());
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            // Quadrado: a mesma largura e altura, cabendo na tela
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int side = Math.min(Math.min(dm.widthPixels, dm.heightPixels) - Ui.dp(this, 48), Ui.dp(this, 380));
            w.setLayout(side, side);
        }
        d.show();
        // A gramática vem sempre em inglês, seja qual for o idioma do Selecionador
        boolean en = grammar || "en".equals(prefs.ctxLang());
        gpt.understand(p, a, b, grammar, (got, error, keyProblem) -> {
            if (!d.isShowing()) return;
            v.findViewById(R.id.understandWait).setVisibility(View.GONE);
            if (got != null) {
                // Só um pedaço de uma estrutura maior: a estrutura inteira vem primeiro
                if (!got.f.isEmpty()) {
                    TextView f = v.findViewById(R.id.understandFull);
                    f.setText(Gloss.labelled(en ? "Complete structure: " : "Estrutura completa: ", "“" + got.f + "”"));
                    f.setVisibility(View.VISIBLE);
                }
                // A gramática: o nome da estrutura e como ela se forma
                if (!got.g.isEmpty()) {
                    TextView g = v.findViewById(R.id.understandGrammar);
                    g.setText(Gloss.labelled("Grammar: ", got.g));
                    g.setVisibility(View.VISIBLE);
                }
                if (!got.u.isEmpty()) {
                    TextView u = v.findViewById(R.id.understandPattern);
                    u.setText(Gloss.labelled("How it is built: ", got.u));
                    u.setVisibility(View.VISIBLE);
                }
                // Em português, a tradução; em inglês, só a explicação
                if (!en && !got.tr.isEmpty()) {
                    TextView tr = v.findViewById(R.id.understandTranslation);
                    tr.setText(Gloss.labelled("Tradução: ", got.tr));
                    tr.setVisibility(View.VISIBLE);
                }
                TextView t = v.findViewById(R.id.understandText);
                t.setText(got.d);
                t.setVisibility(View.VISIBLE);
                if (!got.ex.isEmpty()) {
                    TextView ex = v.findViewById(R.id.understandExample);
                    ex.setText("Example: “" + got.ex + "”");
                    ex.setVisibility(View.VISIBLE);
                }
            } else if (keyProblem) {
                d.dismiss();
                gptError(title, error, true);
            } else {
                TextView e = v.findViewById(R.id.understandError);
                e.setText(error);
                e.setVisibility(View.VISIBLE);
            }
        });
    }

    /** Erro do ChatGPT: se for a chave ou os créditos, oferece abrir as configurações. */
    private void gptError(String title, String error, boolean keyProblem) {
        if (keyProblem) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(title)
                    .setMessage(error)
                    .setPositiveButton("Configurar", (d, w) -> startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_OPEN_API_KEY, true)))
                    .setNegativeButton("Agora não", null)
                    .show();
        } else Ui.pill(this, error, R.drawable.ic_translate);
    }

    @Override
    public void onTranslateProgress(int done, int total) {
        bindTranslate();
    }

    @Override
    public void onTranslateFinished(int made, int failed, int total, boolean cancelled, String error, boolean keyProblem) {
        adapter.replaceAll(db.active());
        bindTranslate();
        boolean en = prefs.explainKind() != GptJobs.TR;
        if (gpt.lastAuto()) {
            // Automática: só avisa quando algo deu errado, e uma vez só enquanto ela tenta de novo sozinha
            if (gpt.autoWaiting() && !keyProblem) {
                if (gpt.autoFirst() && error != null) Ui.pill(this, en ? "A frase nova ainda não tem a explicação em inglês · o app tenta de novo sozinho" : "A frase nova ainda não foi traduzida · o app tenta de novo sozinho", R.drawable.ic_translate);
            } else if (gpt.autoWaiting() && !gpt.autoFirst()) {
                return;
            } else if (error != null) gptError(KIND_NAMES[prefs.explainKind()], error, keyProblem);
            else if (!cancelled && failed > 0) Ui.pill(this, en ? "A explicação da frase nova não veio · segure a frase → " + KIND_NAMES[prefs.explainKind()] : "A tradução linha a linha da frase nova não veio · segure a frase → Tradução linha a linha", R.drawable.ic_translate);
            return;
        }
        int last = gpt.lastKind();
        if (last != GptJobs.TR) {
            if (error != null) gptError(KIND_NAMES[last], error, keyProblem);
            else if (made == 0 && !cancelled) Ui.pill(this, "O ChatGPT não mandou " + KIND_THE[last] + ". Tente de novo.", R.drawable.ic_book);
            else if (total == 1) Ui.pill(this, KIND_NAMES[last] + " embaixo da frase", R.drawable.ic_book);
            else Ui.pill(this, (made == 1 ? "1 frase explicada" : made + " frases explicadas") + (failed > 0 && !cancelled ? " · " + failed + " sem resposta, toque no botão de novo" : ""), R.drawable.ic_book);
            return;
        }
        String n = made == 1 ? "1 frase traduzida" : made + " frases traduzidas";
        if (error != null) gptError("Tradução linha a linha", made > 0 ? error + "\n\n" + n + " antes disso." : error, keyProblem);
        else if (cancelled) Ui.pill(this, "Parado: " + n, R.drawable.ic_translate);
        else if (made == 0) Ui.pill(this, "O ChatGPT não mandou a tradução linha a linha. Tente de novo.", R.drawable.ic_translate);
        else if (failed > 0) Ui.pill(this, n + " · " + failed + " sem resposta, toque no botão de novo", R.drawable.ic_translate);
        else if (gpt.lastAlt()) Ui.pill(this, "Outra tradução linha a linha: o ChatGPT tentou outro sentido", R.drawable.ic_translate);
        else Ui.pill(this, made == 1 ? "Frase traduzida" : n, R.drawable.ic_translate);
    }

    @Override
    public void onMeaningFinished(long id, String error, boolean keyProblem) {
        if (error != null) {
            gptError("Meaning", error, keyProblem);
            return;
        }
        adapter.replaceAll(db.active());
        Ui.pill(this, "Meaning embaixo da frase", R.drawable.ic_book);
    }

    // ---------- Áudio das frases (ElevenLabs) ----------

    private List<String> activeTexts() {
        List<String> out = new ArrayList<>();
        for (Phrase p : adapter.items()) out.add(p.plain != null ? p.plain : SpanCodec.plain(p.content));
        return out;
    }

    /** Alto-falante depois da contagem de frases: só com o áudio ligado nas configurações. */
    private void bindTts() {
        boolean on = audio.on();
        btnTts.setVisibility(on ? View.VISIBLE : View.GONE);
        boolean busy = on && audio.batchRunning();
        ttsProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
        if (!on) return;
        boolean done = !busy && audio.allCached(activeTexts());
        btnTts.setImageResource(busy ? R.drawable.ic_stop : R.drawable.ic_speaker);
        btnTts.setPadding(Ui.dp(this, busy ? 10 : 8), Ui.dp(this, busy ? 10 : 8), Ui.dp(this, busy ? 10 : 8), Ui.dp(this, busy ? 10 : 8));
        btnTts.setImageTintList(ColorStateList.valueOf(Ui.color(this, busy ? R.color.blue : done ? R.color.teal : R.color.muted)));
        ttsProgress.setText(busy && audio.batchTotal() > 0 ? audio.batchDone() + "/" + audio.batchTotal() : "…");
        String voice = prefs.ttsVoiceName().isEmpty() ? "escolhida" : prefs.ttsVoiceName();
        btnTts.setContentDescription(busy ? "Baixando áudios: " + audio.batchDone() + " de " + audio.batchTotal() + ". Toque para parar"
                : done ? "Todas as frases já têm áudio, voz " + voice + ". Para ouvir, segure uma frase"
                : "Baixar o áudio de todas as frases, voz " + voice);
    }

    private void onTtsAll() {
        if (audio.batchRunning()) {
            audio.cancelBatch();
            return;
        }
        if (activeTexts().isEmpty()) {
            Ui.pill(this, "Nenhuma frase na lista", R.drawable.ic_speaker);
            return;
        }
        if (audio.inApp() && !prefs.audioFolderAsked()) {
            askAudioFolder();
            return;
        }
        startTtsAll();
    }

    private void startTtsAll() {
        List<String> texts = activeTexts();
        if (texts.isEmpty() || audio.batchRunning()) return;
        if (Ui.animationsOn(this)) Ui.pop(btnTts);
        audio.downloadAll(texts);
        bindTts();
    }

    /** Na primeira vez: onde guardar os áudios? (dá para mudar depois nas configurações) */
    private void askAudioFolder() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Onde guardar os áudios?")
                .setMessage("Cada frase vira um arquivo mp3 com o texto no nome. Escolha uma pasta do celular (por exemplo, dentro de Music) para ver os arquivos e usar em outros apps, ou deixe dentro do app.\n\nDá para mudar depois em Configurações → Áudio das frases.")
                .setPositiveButton("Escolher pasta", (d, w) -> pickAudioFolder())
                .setNegativeButton("Dentro do app", (d, w) -> {
                    prefs.setAudioFolderAsked();
                    startTtsAll();
                })
                .show();
    }

    private void pickAudioFolder() {
        try {
            folderLauncher.launch(AudioFolder.startAt());
        } catch (ActivityNotFoundException e) {
            prefs.setAudioFolderAsked();
            Ui.pill(this, "Este celular não tem o seletor de pastas: os áudios ficam dentro do app", R.drawable.ic_folder);
            startTtsAll();
        }
    }

    @Override
    public void onProgress(int done, int total) {
        bindTts();
    }

    @Override
    public void onFilesChanged() {
        bindTts();
    }

    @Override
    public void onFinished(int made, int missing, boolean cancelled, String error, boolean keyProblem, boolean folderProblem) {
        bindTts();
        List<Phrase> forAnki = ankiWaiting;
        ankiWaiting = null;
        if (forAnki != null && error == null) {
            if (cancelled) Ui.pill(this, "Envio ao Anki parado", R.drawable.ic_send);
            else openInAnki(forAnki, true);
            return;
        }
        String n = made == 1 ? "1 áudio baixado" : made + " áudios baixados";
        if (error != null && folderProblem) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Pasta dos áudios")
                    .setMessage(error + (made > 0 ? "\n\n" + (made == 1 ? "1 áudio foi baixado antes disso." : made + " áudios foram baixados antes disso.") : ""))
                    .setPositiveButton("Escolher pasta", (d, w) -> pickAudioFolder())
                    .setNegativeButton("Agora não", null)
                    .show();
        } else if (error != null && keyProblem) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Áudio das frases")
                    .setMessage(error + (made > 0 ? "\n\n" + (made == 1 ? "1 áudio foi baixado antes disso." : made + " áudios foram baixados antes disso.") : ""))
                    .setPositiveButton("Configurar", (d, w) -> startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_OPEN_ELEVEN_KEY, true)))
                    .setNegativeButton("Agora não", null)
                    .show();
        } else if (error != null) {
            Ui.pill(this, made > 0 ? error + " (" + n + " antes)" : error, R.drawable.ic_speaker);
        } else if (cancelled) {
            Ui.pill(this, "Parado: " + n, R.drawable.ic_speaker);
        } else if (missing == 0) {
            Ui.pill(this, "Todas as frases já tinham áudio", R.drawable.ic_speaker);
        } else {
            String ready = "Áudio pronto em " + made + (made == 1 ? " frase" : " frases");
            Ui.pill(this, audio.inApp() ? ready + " · segure uma frase para ouvir" : ready + " · arquivos em " + audio.folderLabel(), R.drawable.ic_speaker);
            if (Ui.animationsOn(this)) Ui.pop(btnTts);
        }
    }

    // ---------- Anki ----------

    private int missingAudio(List<Phrase> list) {
        int n = 0;
        for (Phrase p : list) {
            String t = AnkiSender.textOf(p);
            // Só com símbolos não há o que falar
            if (!ElevenLabs.spokenText(t).isEmpty() && !audio.has(t)) n++;
        }
        return n;
    }

    /**
     * Envia ao Anki as frases que têm tradução: gera os áudios que faltam e abre o pacote no AnkiDroid. Enviar de
     * novo não duplica: cada frase é sempre o mesmo card.
     */
    private void sendToAnki(List<Phrase> all) {
        if (all.isEmpty()) {
            Ui.pill(this, "Nenhuma frase na lista", R.drawable.ic_send);
            return;
        }
        List<Phrase> ready = new ArrayList<>();
        for (Phrase p : all) if (!AnkiPackage.translation(p).isEmpty()) ready.add(p);
        if (ready.isEmpty()) {
            Ui.pill(this, "Só vão para o Anki as frases com tradução. Traduza as frases primeiro.", R.drawable.ic_translate);
            return;
        }
        if (audio.batchRunning()) {
            Ui.pill(this, "Espere terminar de baixar os áudios e envie de novo", R.drawable.ic_speaker);
            return;
        }
        boolean sound = audio.on();
        int n = ready.size(), left = all.size() - n, missing = sound ? missingAudio(ready) : 0;
        StringBuilder msg = new StringBuilder(n == 1 ? "1 frase vai virar card: a frase na frente e a tradução atrás."
                : n + " frases vão virar cards: a frase na frente e a tradução atrás.");
        if (left > 0) msg.append(left == 1 ? " 1 frase sem tradução fica de fora." : " " + left + " frases sem tradução ficam de fora.");
        if (!sound) msg.append("\n\nO áudio das frases está desligado: os cards vão sem áudio.");
        else if (missing > 0) msg.append("\n\n").append(missing == 1 ? "1 áudio ainda não existe e vai ser gerado" : missing + " áudios ainda não existem e vão ser gerados").append(" no ElevenLabs (gasta créditos).");
        AnkiDeckDialog.show(this, msg, sound ? "Enviar" : "Enviar sem áudio", deck -> {
            ankiDeck = deck;
            if (missing == 0) {
                openInAnki(ready, sound);
                return;
            }
            if (audio.batchRunning()) return;
            ankiWaiting = ready;
            List<String> texts = new ArrayList<>();
            for (Phrase p : ready) texts.add(AnkiSender.textOf(p));
            audio.downloadAll(texts);
            bindTts();
        }, sound ? null : () -> startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_OPEN_ELEVEN_KEY, true)));
    }

    private void openInAnki(List<Phrase> ready, boolean sound) {
        AnkiSender.build(this, ready, sound, ankiDeck, (file, cards, silent, error) -> AnkiSender.finish(this, file, cards, silent, error));
    }

    private void playPhrase(Phrase p, View card) {
        if (audio.isPlaying(p.uid != null ? p.uid : p.id)) {
            audio.stop();
            return;
        }
        String text = p.plain != null ? p.plain : SpanCodec.plain(p.content);
        audio.play(text, p.uid != null ? p.uid : p.id, new PhraseAudio.PlayListener() {
            @Override
            public void onLoading() {
                Ui.pill(MainActivity.this, "Gerando o áudio…", R.drawable.ic_speaker);
                card.setAlpha(0.7f);
            }

            @Override
            public void onStart() {
                card.setAlpha(1f);
                setSpeaking(card, true);
                bindTts();
            }

            @Override
            public void onStop() {
                card.setAlpha(1f);
                setSpeaking(card, false);
            }

            @Override
            public void onError(String error) {
                card.setAlpha(1f);
                setSpeaking(card, false);
                Ui.pill(MainActivity.this, error, R.drawable.ic_speaker);
            }
        });
    }

    /** Contorno verde na frase enquanto o áudio toca. */
    private void setSpeaking(View card, boolean on) {
        if (!on) {
            if (card.getTag(R.id.tag_speaking) != null) card.setForeground(null);
            card.setTag(R.id.tag_speaking, null);
            return;
        }
        android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
        gd.setCornerRadius(Ui.dp(this, 16));
        gd.setStroke(Ui.dp(this, 2), Ui.color(this, R.color.teal));
        card.setForeground(gd);
        card.setTag(R.id.tag_speaking, Boolean.TRUE);
    }

    // ---------- Pedir à IA (ChatGPT, Claude, Gemini) ----------

    /**
     * Manda o pedido (em inglês) para o app da IA; sem o app, abre o site. O pedido também fica
     * copiado, para colar se o app não preencher sozinho.
     */
    void askAi(AiPrompts.Target t, String prompt) {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        cm.setPrimaryClip(ClipData.newPlainText("Pedido para a IA", prompt));
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, prompt)
                .setPackage(t.pkg);
        try {
            startActivity(send);
            Ui.pill(this, "Abrindo o " + t.name + " · o pedido também ficou copiado", R.drawable.ic_chat);
            return;
        } catch (ActivityNotFoundException | SecurityException e) {
            // app não instalado: vai pelo site
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(t.webUrl(prompt))).addCategory(Intent.CATEGORY_BROWSABLE));
            Ui.pill(this, t.prefills ? "Abrindo o " + t.name + " com o pedido" : "Abrindo o " + t.name + ": cole o pedido e envie", R.drawable.ic_chat);
        } catch (ActivityNotFoundException e) {
            Ui.pill(this, "Não deu para abrir o " + t.name + ". O pedido ficou copiado.", R.drawable.ic_chat);
        }
    }

    private void countTo(TextView tv, int from, int to, String suffix, boolean anim) {
        if (!anim || from < 0 || from == to) {
            tv.setText(to + suffix);
            return;
        }
        ValueAnimator va = ValueAnimator.ofInt(from, to);
        va.setDuration(Math.min(700, 180 + 60L * Math.abs(to - from)));
        va.setInterpolator(new DecelerateInterpolator());
        va.addUpdateListener(a -> tv.setText(a.getAnimatedValue() + suffix));
        va.start();
        Ui.pop(tv);
    }

    // ---------- Editor ----------

    private void updateEditorLabel() {
        if (expanded) {
            editorLabel.setText("Nova frase");
            editorLabel.setTextColor(Ui.color(this, R.color.ink));
        } else if (!editor.isEmpty()) {
            editorLabel.setText("Continuar rascunho…");
            editorLabel.setTextColor(Ui.color(this, R.color.ink2));
        } else {
            editorLabel.setText("Escrever nova frase…");
            editorLabel.setTextColor(Ui.color(this, R.color.muted));
        }
    }

    private void setExpanded(boolean exp, boolean animate) {
        if (expanded == exp) {
            if (exp) focusEditor();
            return;
        }
        expanded = exp;
        updateEditorLabel();
        ViewCompat.setStateDescription(editorHeader, exp ? "aberto" : "fechado");
        editorHeader.setContentDescription(exp ? "Fechar editor" : "Abrir editor de frase");
        boolean anim = animate && Ui.animationsOn(this);
        ViewGroup.LayoutParams lp = editorPanel.getLayoutParams();

        if (!anim) {
            editorPanel.setVisibility(exp ? View.VISIBLE : View.GONE);
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            editorPanel.setLayoutParams(lp);
            plusBox.setRotation(exp ? 45f : 0f);
            chevron.setRotation(exp ? 180f : 0f);
            btnUndo.setVisibility(exp ? View.VISIBLE : View.GONE);
            btnRedo.setVisibility(exp ? View.VISIBLE : View.GONE);
            btnDiscard.setVisibility(exp ? View.VISIBLE : View.GONE);
            formatBar.setVisibility(exp ? View.VISIBLE : View.GONE);
        } else {
            Object running = editorPanel.getTag(R.id.tag_anim);
            if (running instanceof ValueAnimator) ((ValueAnimator) running).cancel();
            int width = editorCard.getWidth() > 0 ? editorCard.getWidth() : list.getWidth();
            editorPanel.setVisibility(View.VISIBLE);
            editorPanel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int full = editorPanel.getMeasuredHeight();
            int start = exp ? 0 : editorPanel.getHeight();
            int end = exp ? full : 0;
            ValueAnimator va = ValueAnimator.ofInt(start, end);
            va.setDuration(exp ? 340 : 260);
            va.setInterpolator(new DecelerateInterpolator(1.8f));
            va.addUpdateListener(a -> {
                lp.height = (int) a.getAnimatedValue();
                editorPanel.setLayoutParams(lp);
            });
            va.addListener(new AnimatorListenerAdapter() {
                boolean cancelled;

                @Override
                public void onAnimationCancel(Animator animation) {
                    cancelled = true;
                }

                @Override
                public void onAnimationEnd(Animator animation) {
                    editorPanel.setTag(R.id.tag_anim, null);
                    if (cancelled) return;
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    editorPanel.setLayoutParams(lp);
                    if (!exp) editorPanel.setVisibility(View.GONE);
                    else list.post(() -> revealEditor(true));
                }
            });
            editorPanel.setTag(R.id.tag_anim, va);
            editorPanel.setAlpha(exp ? 0f : 1f);
            editorPanel.animate().alpha(exp ? 1f : 0f).setDuration(exp ? 320 : 180).start();
            va.start();

            plusBox.animate().rotation(exp ? 45f : 0f).setDuration(320).setInterpolator(new OvershootInterpolator(2f)).start();
            chevron.animate().rotation(exp ? 180f : 0f).setDuration(300).setInterpolator(new DecelerateInterpolator()).start();
            fade(btnUndo, exp);
            fade(btnRedo, exp);
            fade(btnDiscard, exp);
            slideBar(exp);
        }
        editor.updateUndoButtons();
        if (exp) {
            focusEditor();
        } else {
            WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), editor.editText());
            c.hide(WindowInsetsCompat.Type.ime());
            editor.editText().clearFocus();
        }
    }

    private void fade(View v, boolean in) {
        v.animate().cancel();
        if (in) {
            v.setVisibility(View.VISIBLE);
            v.setScaleX(0.6f);
            v.setScaleY(0.6f);
            v.setAlpha(0f);
            v.animate().scaleX(1f).scaleY(1f).alpha(v.isEnabled() ? 1f : 0.35f).setDuration(220).setListener(null).start();
        } else {
            v.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(150).setListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    v.setVisibility(View.GONE);
                    v.animate().setListener(null);
                }
            }).start();
        }
    }

    /** Barra de formatação entra de baixo para cima (e sai do mesmo jeito). */
    private void slideBar(boolean show) {
        formatBar.animate().cancel();
        float off = Ui.dp(this, 48);
        if (show) {
            formatBar.setVisibility(View.VISIBLE);
            formatBar.setAlpha(0f);
            formatBar.setTranslationY(off);
            formatBar.animate().alpha(1f).translationY(0).setDuration(260)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).setListener(null).start();
        } else {
            formatBar.animate().alpha(0f).translationY(off).setDuration(180)
                    .setListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            formatBar.animate().setListener(null);
                            if (!expanded) formatBar.setVisibility(View.GONE);
                            formatBar.setTranslationY(0);
                            formatBar.setAlpha(1f);
                        }
                    }).start();
        }
    }

    /** A caixa de texto nunca fica mais alta que o espaço livre: o resto rola dentro dela. */
    private void updateEditorMaxHeight() {
        int h = list.getHeight();
        if (h == 0) return;
        int head = editorHeader.getHeight() > 0 ? editorHeader.getHeight() : Ui.dp(this, 56);
        int max = Math.max(Ui.dp(this, 96), h - head - Ui.dp(this, 40));
        RichEditText et = editor.editText();
        if (et.getMaxHeight() != max) et.setMaxHeight(max);
    }

    /** Espera a lista terminar de se reorganizar (nova altura da caixa) e então rola até o editor. */
    private void revealAfterLayout(boolean smooth) {
        android.view.ViewTreeObserver vto = list.getViewTreeObserver();
        vto.addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                list.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                list.post(() -> revealEditor(smooth));
            }
        });
    }

    /** Rola a lista para mostrar o cabeçalho do editor e a caixa de texto inteira acima do teclado. */
    void revealEditor(boolean smooth) {
        if (!expanded || list.getHeight() == 0) return;
        RichEditText et = editor.editText();
        if (et.isLayoutRequested() || list.isLayoutRequested()) {
            revealAfterLayout(smooth);
            return;
        }
        if (!et.isAttachedToWindow() || et.getParent() == null || editorCard.getParent() == null) {
            list.scrollToPosition(0);
            list.post(() -> revealEditor(false));
            return;
        }
        Rect card = new Rect(0, 0, editorCard.getWidth(), editorCard.getHeight());
        // Retângulo visível da caixa (o texto pode estar rolado dentro dela)
        Rect box = new Rect(et.getScrollX(), et.getScrollY(), et.getScrollX() + et.getWidth(), et.getScrollY() + et.getHeight());
        try {
            list.offsetDescendantRectToMyCoords(editorCard, card);
            list.offsetDescendantRectToMyCoords(et, box);
        } catch (IllegalArgumentException e) {
            return;
        }
        int h = list.getHeight();
        int gap = Ui.dp(this, 8);
        int top = card.top - gap;
        int bottom = box.bottom + Ui.dp(this, 22);
        if (bottom - top > h) top = box.top - gap;
        int dy = 0;
        if (top < 0) dy = top;
        else if (bottom > h) dy = Math.min(bottom - h, top);
        if (dy != 0) {
            if (smooth && Ui.animationsOn(this)) list.smoothScrollBy(0, dy);
            else list.scrollBy(0, dy);
        }
        int sel = et.getSelectionEnd();
        if (sel >= 0) et.bringPointIntoView(sel);
    }

    private void focusEditor() {
        RichEditText et = editor.editText();
        et.requestFocus();
        et.postDelayed(() -> {
            if (!expanded) return;
            WindowCompat.getInsetsController(getWindow(), et).show(WindowInsetsCompat.Type.ime());
        }, 120);
    }

    private void onDiscard() {
        if (editor.isEmpty()) {
            setExpanded(false, true);
            return;
        }
        editor.clear(true);
        prefs.setDraft(null);
        Ui.pill(this, "Rascunho descartado (use ↶ para voltar)");
    }

    // ---------- Salvar ----------

    private void onSave() {
        SpannableStringBuilder content = SpanCodec.trim(editor.content());
        if (content.toString().trim().isEmpty()) {
            Ui.shake(editor.editText());
            Ui.pill(this, "Escreva uma frase primeiro");
            return;
        }
        String json = SpanCodec.encode(content);
        if (!prefs.aiEnabled()) {
            savePhrase(json, false);
        } else {
            Intent i = new Intent(this, ReviewActivity.class);
            i.putExtra(ReviewActivity.EXTRA_CONTENT, json);
            reviewLauncher.launch(i);
        }
    }

    private void savePhrase(String json, boolean fixed) {
        long now = System.currentTimeMillis();
        long id = db.insert(json, SpanCodec.plain(json), now);
        Phrase p = db.find(id);
        if (p == null) return;
        editor.clear(false);
        prefs.setDraft(null);
        updateEditorLabel();
        adapter.addFirst(p);
        LinearLayoutManager lm = (LinearLayoutManager) list.getLayoutManager();
        if (lm != null && lm.findFirstVisibleItemPosition() <= 1) list.scrollToPosition(0);
        refreshCounters(true);
        sync.request(1500);
        Ui.pill(this, fixed ? "Frase corrigida e salva" : "Frase salva", R.drawable.ic_check);
        // Tradução linha a linha automática: a frase nova já vai para o ChatGPT
        if (prefs.explainNew()) {
            gpt.translateNew(id);
            bindTranslate();
        }
    }

    // ---------- Ações das frases ----------

    @Override
    public void onCopy(Phrase p, View card) {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        CharSequence cs = adapter.display(p);
        String html = Html.toHtml(new SpannedString(cs), Html.TO_HTML_PARAGRAPH_LINES_CONSECUTIVE);
        cm.setPrimaryClip(ClipData.newHtmlText("Frase", cs.toString(), html));
        flashCard(card);
        // Sempre o aviso do app (no Android 13 ou mais novo, alguns celulares não mostram nada ao copiar)
        Ui.pill(this, "Frase copiada", R.drawable.ic_copy);
    }

    private void flashCard(View card) {
        if (!Ui.animationsOn(this)) return;
        android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
        gd.setCornerRadius(Ui.dp(this, 16));
        gd.setColor(Ui.color(this, R.color.blue_sel));
        card.setForeground(gd);
        gd.setAlpha(0);
        ValueAnimator va = ValueAnimator.ofInt(0, 150, 0);
        va.setDuration(520);
        va.addUpdateListener(a -> gd.setAlpha((int) a.getAnimatedValue()));
        va.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                card.setForeground(null);
            }
        });
        va.start();
    }

    @Override
    public void onMenu(Phrase p, View card) {
        card.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        if (menuDialog != null && menuDialog.isShowing()) return;
        Dialog d = new Dialog(this, R.style.Theme_Rascunho_Overlay);
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_phrase_menu, null);
        d.setContentView(v);
        Window w = d.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            WindowCompat.setDecorFitsSystemWindows(w, false);
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
            WindowInsetsControllerCompat c = WindowCompat.getInsetsController(w, v);
            c.setAppearanceLightStatusBars(!Night.on);
            c.setAppearanceLightNavigationBars(!Night.on);
        }
        View scrim = v.findViewById(R.id.menuScrim);
        View content = v.findViewById(R.id.menuContent);
        TextView phrase = v.findViewById(R.id.menuPhrase);
        View box = v.findViewById(R.id.menuBox);
        phrase.setText(adapter.display(p));
        content.setVisibility(View.INVISIBLE);

        Runnable close = () -> dismissMenu(d, scrim, content, box, null);
        scrim.setOnClickListener(x -> close.run());
        v.findViewById(R.id.menuInfo).setOnClickListener(x -> dismissMenu(d, scrim, content, box, () -> showInfo(p)));
        boolean tts = audio.on();
        v.findViewById(R.id.menuListen).setVisibility(tts ? View.VISIBLE : View.GONE);
        v.findViewById(R.id.menuListenLine).setVisibility(tts ? View.VISIBLE : View.GONE);
        v.findViewById(R.id.menuListen).setOnClickListener(x -> dismissMenu(d, scrim, content, box, () -> playPhrase(p, card)));
        // ChatGPT pela API: traduzir esta frase e o meaning (com negrito ou sublinhado)
        boolean tr = prefs.translateOn();
        boolean marked = !AiPrompts.highlightParts(p.content).isEmpty();
        TextView menuTranslate = v.findViewById(R.id.menuTranslate);
        TextView menuMeaning = v.findViewById(R.id.menuMeaning);
        menuTranslate.setVisibility(tr ? View.VISIBLE : View.GONE);
        menuTranslate.setText(p.tr != null ? "Refazer a tradução linha a linha" : "Tradução linha a linha");
        menuTranslate.setOnClickListener(x -> dismissMenu(d, scrim, content, box, () -> translateOne(p, GptJobs.TR)));
        // Definição em inglês e estrutura em partes: a que está ligada, ou a que a frase já tem (para refazer e tirar)
        boolean defined = p.defined(), canDefine = defined || prefs.explainKind() != GptJobs.TR;
        int[] kindIds = {0, R.id.menuDefine, R.id.menuParts};
        for (int k = GptJobs.DEF; k <= GptJobs.PARTS; k++) {
            int kind = k;
            boolean has = kindOf(p) == kind;
            TextView item = v.findViewById(kindIds[kind]);
            item.setVisibility(has || prefs.explainKind() == kind ? View.VISIBLE : View.GONE);
            item.setText(has ? "Refazer " + KIND_THE[kind] : p.explained() ? "Trocar " + KIND_BY[kind] : KIND_NAMES[kind]);
            item.setOnClickListener(x -> dismissMenu(d, scrim, content, box, () -> translateOne(p, kind)));
        }
        ((TextView) v.findViewById(R.id.menuClearDef)).setText("Tirar " + KIND_THE[kindOf(p)]);
        v.findViewById(R.id.menuClearDef).setVisibility(defined ? View.VISIBLE : View.GONE);
        v.findViewById(R.id.menuClearDef).setOnClickListener(x -> dismissMenu(d, scrim, content, box, () -> clearExtra(p, "tr")));
        v.findViewById(R.id.menuClearTr).setVisibility(tr && p.tr != null ? View.VISIBLE : View.GONE);
        v.findViewById(R.id.menuClearTr).setOnClickListener(x -> dismissMenu(d, scrim, content, box, () -> clearExtra(p, "tr")));
        menuMeaning.setVisibility(marked ? View.VISIBLE : View.GONE);
        menuMeaning.setText(p.mn != null ? "Meaning de novo" : "Meaning (em inglês)");
        menuMeaning.setOnClickListener(x -> dismissMenu(d, scrim, content, box, () -> {
            if (!prefs.hasGptKey()) gptError("Meaning", "Coloque a chave da API da OpenAI nas configurações para ver o meaning.", true);
            else askMeaning(p);
        }));
        v.findViewById(R.id.menuClearMn).setVisibility(p.mn != null ? View.VISIBLE : View.GONE);
        v.findViewById(R.id.menuClearMn).setOnClickListener(x -> dismissMenu(d, scrim, content, box, () -> clearExtra(p, "mn")));
        v.findViewById(R.id.menuAnki).setVisibility(p.tr != null ? View.VISIBLE : View.GONE);
        v.findViewById(R.id.menuAnki).setOnClickListener(x -> dismissMenu(d, scrim, content, box, () -> sendToAnki(java.util.Collections.singletonList(p))));
        v.findViewById(R.id.menuGptLine).setVisibility(tr || p.tr != null || canDefine || marked || p.mn != null ? View.VISIBLE : View.GONE);
        String review = AiPrompts.reviewPrompt(p.content);
        int[] reviewIds = {R.id.aiReviewChatgpt, R.id.aiReviewClaude, R.id.aiReviewGemini};
        int[] meaningIds = {R.id.aiMeaningChatgpt, R.id.aiMeaningClaude, R.id.aiMeaningGemini};
        boolean bold = AiPrompts.hasBold(p.content);
        String meaning = bold ? AiPrompts.meaningPrompt(p.content) : null;
        v.findViewById(R.id.aiMeaningGroup).setVisibility(bold ? View.VISIBLE : View.GONE);
        for (int i = 0; i < AiPrompts.TARGETS.length; i++) {
            AiPrompts.Target t = AiPrompts.TARGETS[i];
            v.findViewById(reviewIds[i]).setOnClickListener(x -> dismissMenu(d, scrim, content, box, () -> askAi(t, review)));
            v.findViewById(meaningIds[i]).setOnClickListener(x -> dismissMenu(d, scrim, content, box, () -> askAi(t, meaning)));
        }
        d.setOnCancelListener(x -> menuDialog = null);
        d.setOnDismissListener(x -> menuDialog = null);
        menuDialog = d;
        d.show();

        v.post(() -> {
            int[] cardLoc = new int[2];
            int[] rootLoc = new int[2];
            card.getLocationOnScreen(cardLoc);
            v.getLocationOnScreen(rootLoc);
            WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(v);
            int topInset = insets != null ? insets.getInsets(WindowInsetsCompat.Type.systemBars()).top : 0;
            int bottomInset = insets != null ? insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom : 0;
            int y = cardLoc[1] - rootLoc[1];
            int h = content.getHeight();
            int maxY = v.getHeight() - bottomInset - h - Ui.dp(this, 12);
            y = Math.max(topInset + Ui.dp(this, 12), Math.min(y, maxY));
            content.setTranslationY(y);
            content.setTranslationX(cardLoc[0] - rootLoc[0] - Ui.dp(this, 20));
            content.setVisibility(View.VISIBLE);
            if (Ui.animationsOn(this)) {
                scrim.setAlpha(0f);
                scrim.animate().alpha(1f).setDuration(200).start();
                phrase.setScaleX(0.97f);
                phrase.setScaleY(0.97f);
                phrase.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(new OvershootInterpolator(2f)).start();
                box.setPivotX(0);
                box.setPivotY(0);
                box.setAlpha(0f);
                box.setScaleX(0.85f);
                box.setScaleY(0.85f);
                box.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(60).setDuration(240)
                        .setInterpolator(new OvershootInterpolator(1.6f)).start();
            }
        });
    }

    private void dismissMenu(Dialog d, View scrim, View content, View box, Runnable after) {
        if (!Ui.animationsOn(this)) {
            d.dismiss();
            if (after != null) after.run();
            return;
        }
        scrim.animate().alpha(0f).setDuration(160).start();
        box.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setStartDelay(0).setDuration(140).start();
        content.animate().alpha(0f).setDuration(170).withEndAction(() -> {
            d.dismiss();
            if (after != null) after.run();
        }).start();
    }

    private void showInfo(Phrase p) {
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_info, null);
        ((TextView) v.findViewById(R.id.infoPhrase)).setText(adapter.display(p));
        Date when = new Date(p.createdAt);
        ((TextView) v.findViewById(R.id.infoDate)).setText(new SimpleDateFormat("dd/MM/yyyy", PT_BR).format(when));
        ((TextView) v.findViewById(R.id.infoTime)).setText(new SimpleDateFormat("HH:mm", PT_BR).format(when));
        AlertDialog d = new MaterialAlertDialogBuilder(this).setView(v).create();
        v.findViewById(R.id.infoClose).setOnClickListener(x -> d.dismiss());
        d.show();
    }

    @Override
    public void onDelete(Phrase p, View card) {
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        View v = LayoutInflater.from(this).inflate(R.layout.sheet_delete, null);
        sheet.setContentView(v);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);
        ((TextView) v.findViewById(R.id.sheetPhrase)).setText(quoted(adapter.display(p)));
        boolean today = PhraseDb.isToday(p.createdAt);
        ((TextView) v.findViewById(R.id.learnedSub)).setText(today
                ? "Sai da lista e soma +1 em aprendidas. Continua contando no total de hoje."
                : "Sai da lista e soma +1 em aprendidas hoje.");
        ((TextView) v.findViewById(R.id.typoSub)).setText(today
                ? "Teve erro de digitação. Sai do total de hoje e não conta como aprendida."
                : "Teve erro de digitação. Sai da lista e não conta como aprendida.");
        v.findViewById(R.id.optLearned).setOnClickListener(x -> {
            sheet.dismiss();
            removePhrase(p, card, Phrase.LEARNED);
        });
        v.findViewById(R.id.optTypo).setOnClickListener(x -> {
            sheet.dismiss();
            removePhrase(p, card, Phrase.DELETED);
        });
        v.findViewById(R.id.btnCancel).setOnClickListener(x -> sheet.dismiss());
        sheet.show();
    }

    private CharSequence quoted(CharSequence cs) {
        SpannableStringBuilder sb = new SpannableStringBuilder("“");
        sb.append(cs).append("”");
        return sb;
    }

    private void removePhrase(Phrase p, View card, int status) {
        db.setStatus(p.id, status, System.currentTimeMillis());
        sync.request(1500);
        Runnable done = () -> {
            adapter.remove(p.id);
            refreshCounters(true);
            if (status == Phrase.LEARNED) {
                Ui.pill(this, "+1 aprendida", R.drawable.ic_check);
                Ui.pop(learnedNumber);
            } else {
                Ui.pill(this, "Frase apagada", R.drawable.ic_trash);
            }
        };
        if (!Ui.animationsOn(this) || card.getParent() == null || !card.isAttachedToWindow()) {
            done.run();
            return;
        }
        float dx = (status == Phrase.LEARNED ? 1 : -1) * card.getWidth() * 1.1f;
        card.animate().translationX(dx).alpha(0f).setDuration(260)
                .setInterpolator(new android.view.animation.AccelerateInterpolator(1.4f))
                .withEndAction(done).start();
    }
}
