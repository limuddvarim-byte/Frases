package com.rascunhodefrases.app;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.GridLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSmoothScroller;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Treino: as frases da lista que já têm áudio, sem tradução nem explicação. O play do meio toca todas,
 * de cima para baixo, cada uma quantas vezes foi pedida (1 a 10); o ▶ de cada frase toca só ela. A frase
 * que está tocando fica com o contorno azul e a lista acompanha. Dá para esconder as frases (só os
 * áudios) e trocar a voz. Função de teste (configurações): a palavra que o áudio está falando fica marcada.
 */
public class TrainingActivity extends AppCompatActivity implements PhraseAudio.BatchListener {
    static final class Item {
        final Phrase p;
        final String key, text;
        boolean pending;

        Item(Phrase p) {
            this.p = p;
            key = p.uid != null && !p.uid.isEmpty() ? p.uid : "id:" + p.id;
            text = p.plain != null ? p.plain : SpanCodec.plain(p.content);
        }
    }

    /** O que está tocando: a frase, a repetição de agora e se é só ela. */
    private static final class Run {
        int i, round;
        final boolean one;
        int[][] times;
        int word = -1;

        Run(int i, boolean one) {
            this.i = i;
            this.round = 1;
            this.one = one;
        }
    }

    private Prefs prefs;
    private PhraseAudio audio;
    private PhraseDb db;
    final List<Item> items = new ArrayList<>();
    private RecyclerView list;
    private LinearLayoutManager lm;
    private Adapter adapter;
    private TextView sub, btnVoice, playLabel, emptyTitle, emptyText;
    private ImageButton btnHide, btnPlayAll;
    private View emptyBox;
    private MaterialButton emptyBtn;
    private ProgressBar emptyProgress;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Run run;
    /** Gerando os áudios com a voz nova (as frases do treino de antes da troca). */
    private Set<String> regen;
    private int regenDone, regenTotal;
    /** Baixando os áudios pelo botão da tela vazia. */
    private boolean downloading;
    private BottomSheetDialog repeatSheet;
    private final Runnable stepper = this::step;
    private final Runnable ticker = this::tick;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_training);
        Ui.edgeToEdge(this, findViewById(R.id.root));
        prefs = Prefs.get(this);
        audio = PhraseAudio.get(this);
        db = PhraseDb.get(this);
        sub = findViewById(R.id.trainSub);
        btnVoice = findViewById(R.id.btnVoice);
        btnHide = findViewById(R.id.btnHide);
        btnPlayAll = findViewById(R.id.btnPlayAll);
        playLabel = findViewById(R.id.playLabel);
        emptyBox = findViewById(R.id.emptyBox);
        emptyTitle = findViewById(R.id.emptyTitle);
        emptyText = findViewById(R.id.emptyText);
        emptyBtn = findViewById(R.id.emptyBtn);
        emptyProgress = findViewById(R.id.emptyProgress);
        list = findViewById(R.id.trainList);
        lm = new LinearLayoutManager(this);
        list.setLayoutManager(lm);
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setItemAnimator(null);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        btnVoice.setOnClickListener(v -> pickVoice());
        btnHide.setOnClickListener(v -> setHidden(!prefs.trainHideText()));
        btnPlayAll.setOnClickListener(v -> {
            if (run != null) stopRun();
            else start(0, false);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        audio.setBatchListener(this);
        if (regen != null && !audio.batchRunning()) regen = null;
        if (downloading && !audio.batchRunning()) downloading = false;
        load();
    }

    @Override
    protected void onPause() {
        super.onPause();
        audio.setBatchListener(null);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Saiu da tela (não só perdeu o foco, como na tela dividida): para de tocar
        stopRun();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
    }

    // ---------- Frases ----------

    private boolean busy() {
        return regen != null || downloading;
    }

    /** Relê a pasta dos áudios e mostra as frases que têm áudio (na ordem da lista: a mais nova em cima). */
    void load() {
        if (!audio.on()) {
            items.clear();
            adapter.notifyDataSetChanged();
            showEmpty("O áudio das frases está desligado.", "Ligue em Configurações → Áudio das frases para ouvir as frases aqui.",
                    "Abrir as configurações", () -> startActivity(new Intent(this, SettingsActivity.class)));
            bindHead();
            return;
        }
        audio.refresh(this::fill);
    }

    private void fill() {
        if (isFinishing() || isDestroyed()) return;
        if (run != null) return;
        items.clear();
        for (Phrase p : db.active()) {
            Item it = new Item(p);
            boolean has = audio.has(it.text);
            if (has || (regen != null && regen.contains(it.key))) {
                it.pending = !has;
                items.add(it);
            }
        }
        adapter.notifyDataSetChanged();
        if (items.isEmpty()) {
            int all = db.active().size();
            if (downloading) {
                showEmpty("Baixando os áudios…", audio.batchTotal() > 0 ? audio.batchDone() + " de " + audio.batchTotal() : "", null, null);
                emptyProgress.setVisibility(View.VISIBLE);
            } else {
                showEmpty("Nenhuma frase com áudio ainda.",
                        all > 0 ? "Baixe o áudio das frases da lista para treinar aqui." : "Escreva uma frase na tela inicial para começar.",
                        all > 0 ? "Baixar o áudio das frases" : null, this::downloadAll);
            }
        } else {
            emptyBox.setVisibility(View.GONE);
            list.setVisibility(View.VISIBLE);
        }
        bindHead();
    }

    private void showEmpty(String title, String text, String btn, Runnable action) {
        list.setVisibility(View.GONE);
        emptyBox.setVisibility(View.VISIBLE);
        emptyProgress.setVisibility(View.GONE);
        emptyTitle.setText(title);
        emptyText.setText(text);
        emptyText.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        emptyBtn.setVisibility(btn == null ? View.GONE : View.VISIBLE);
        if (btn != null) {
            emptyBtn.setText(btn);
            emptyBtn.setOnClickListener(v -> action.run());
        }
    }

    private void downloadAll() {
        if (audio.batchRunning()) return;
        List<String> texts = new ArrayList<>();
        for (Phrase p : db.active()) texts.add(p.plain != null ? p.plain : SpanCodec.plain(p.content));
        if (texts.isEmpty()) return;
        downloading = true;
        audio.downloadAll(texts);
        fill();
    }

    private void bindHead() {
        boolean hidden = prefs.trainHideText();
        btnHide.setImageResource(hidden ? R.drawable.ic_eye : R.drawable.ic_eye_off);
        btnHide.setImageTintList(ColorStateList.valueOf(Ui.color(this, hidden ? R.color.blue : R.color.muted)));
        btnHide.setBackgroundResource(hidden ? R.drawable.bg_examples_chip : R.drawable.bg_icon_button);
        btnHide.setContentDescription(hidden ? "Mostrar as frases" : "Esconder as frases (só os áudios)");
        boolean on = audio.on();
        btnVoice.setVisibility(on ? View.VISIBLE : View.GONE);
        btnHide.setVisibility(on ? View.VISIBLE : View.GONE);
        String voice = prefs.ttsVoiceName().isEmpty() ? "Voz" : prefs.ttsVoiceName();
        btnVoice.setText(voice);
        btnVoice.setContentDescription("Voz dos áudios: " + voice + ". Toque para trocar");
        boolean playing = run != null;
        btnPlayAll.setImageResource(playing ? R.drawable.ic_stop : R.drawable.ic_play);
        btnPlayAll.setPadding(Ui.dp(this, playing ? 22 : 20), Ui.dp(this, 20), Ui.dp(this, playing ? 22 : 18), Ui.dp(this, 20));
        btnPlayAll.setActivated(playing);
        btnPlayAll.setEnabled(!items.isEmpty() && regen == null);
        playLabel.setText(playing ? (run.one ? "Parar esta frase" : "Parar") : "Tocar todas");
        btnPlayAll.setContentDescription(playing ? (run.one ? "Parar esta frase" : "Parar o treino") : "Tocar todas as frases, de cima para baixo");
        int n = items.size();
        if (regen != null) {
            sub.setText("Gerando os áudios com a voz " + (prefs.ttsVoiceName().isEmpty() ? "nova" : prefs.ttsVoiceName()) + ": " + regenDone + " de " + regenTotal);
        } else if (n > 0) {
            sub.setText(n + (n == 1 ? " frase com áudio" : " frases com áudio") + " · o ▶ de cada frase toca só ela; o play de baixo toca todas");
        } else {
            sub.setText("");
        }
        if (playing) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    int repeatOf(Item it) {
        Integer r = prefs.trainRepeats().get(it.key);
        return r == null ? 1 : Training.clampRepeat(r);
    }

    private int[] counts() {
        Map<String, Integer> all = prefs.trainRepeats();
        int[] out = new int[items.size()];
        for (int i = 0; i < out.length; i++) {
            Integer r = all.get(items.get(i).key);
            out[i] = r == null ? 1 : r;
        }
        return out;
    }

    private void setHidden(boolean v) {
        prefs.setTrainHideText(v);
        adapter.notifyDataSetChanged();
        bindHead();
        Ui.pill(this, v ? "Frases escondidas: só os áudios" : "Frases à mostra", v ? R.drawable.ic_eye_off : R.drawable.ic_eye);
    }

    // ---------- Tocar ----------

    void start(int i, boolean one) {
        stopRun();
        if (i < 0 || i >= items.size()) return;
        run = new Run(i, one);
        bindHead();
        step();
    }

    void playOne(int i) {
        if (run != null && run.one && run.i == i) {
            stopRun();
            return;
        }
        start(i, true);
    }

    void stopRun() {
        Run was = run;
        run = null;
        handler.removeCallbacks(stepper);
        handler.removeCallbacks(ticker);
        if (was != null) {
            audio.stop();
            adapter.notifyDataSetChanged();
            bindHead();
        }
    }

    private void step() {
        Run r = run;
        if (r == null || r.i >= items.size()) {
            stopRun();
            return;
        }
        Item it = items.get(r.i);
        r.times = null;
        r.word = -1;
        adapter.notifyDataSetChanged();
        if (r.round == 1) scrollTo(r.i);
        audio.play(it.text, "train:" + it.key, new PhraseAudio.PlayListener() {
            @Override
            public void onLoading() {
                if (run == r) Ui.pill(TrainingActivity.this, "Gerando o áudio…", R.drawable.ic_speaker);
            }

            @Override
            public void onStart() {
                if (run != r) return;
                if (prefs.wordHighlight() && !prefs.trainHideText()) {
                    r.times = audio.wordTimes(it.text);
                    handler.removeCallbacks(ticker);
                    handler.post(ticker);
                }
            }

            @Override
            public void onFinished() {
                if (run != r) return;
                handler.removeCallbacks(ticker);
                r.word = -1;
                int[] next = Training.nextStep(r.i, r.round, counts(), r.one);
                if (next == null) {
                    stopRun();
                    if (!r.one) Ui.pill(TrainingActivity.this, "Fim do treino", R.drawable.ic_listen);
                    return;
                }
                long gap = next[0] == r.i ? Training.GAP_REPEAT_MS : Training.GAP_NEXT_MS;
                r.i = next[0];
                r.round = next[1];
                adapter.notifyDataSetChanged();
                handler.postDelayed(stepper, gap);
            }

            @Override
            public void onStop() {
                // Parou por fora (outro áudio começou): o treino para também
                if (run == r) stopRun();
            }

            @Override
            public void onError(String error) {
                if (run != r) return;
                stopRun();
                Ui.pill(TrainingActivity.this, error, R.drawable.ic_speaker);
            }
        });
    }

    /** A lista acompanha: a frase que vai tocar fica no meio da tela. */
    private void scrollTo(int i) {
        if (!Ui.animationsOn(this)) {
            lm.scrollToPositionWithOffset(i, Math.max(0, list.getHeight() / 3));
            return;
        }
        LinearSmoothScroller s = new LinearSmoothScroller(this) {
            @Override
            public int calculateDtToFit(int viewStart, int viewEnd, int boxStart, int boxEnd, int snapPreference) {
                return (boxStart + (boxEnd - boxStart) / 2) - (viewStart + (viewEnd - viewStart) / 2);
            }
        };
        s.setTargetPosition(i);
        lm.startSmoothScroll(s);
    }

    /** Função de teste: marca a palavra que o áudio está falando. */
    private void tick() {
        Run r = run;
        if (r == null) return;
        int pos = audio.positionMs();
        if (pos >= 0) {
            Item it = items.get(r.i);
            if (r.times == null) {
                int d = audio.durationMs();
                if (d > 0) r.times = Training.estimateTimes(it.text, d);
            }
            int k = r.times == null ? -1 : Training.wordAt(r.times, pos);
            if (k != r.word) {
                r.word = k;
                adapter.notifyItemChanged(r.i, "word");
            }
        }
        handler.postDelayed(ticker, 30);
    }

    // ---------- Repetições ----------

    void showRepeat(int i) {
        if (i < 0 || i >= items.size()) return;
        Item it = items.get(i);
        int cur = repeatOf(it);
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 20);
        box.setPadding(pad, Ui.dp(this, 8), pad, Ui.dp(this, 24));
        TextView title = new TextView(this);
        title.setText("Repetir esta frase");
        title.setTextSize(18);
        title.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.inter_semibold));
        title.setTextColor(Ui.color(this, R.color.ink));
        box.addView(title);
        TextView what = new TextView(this);
        what.setText(prefs.trainHideText() ? "Áudio " + (i + 1) : it.text);
        what.setTextColor(Ui.color(this, R.color.muted));
        what.setTextSize(14);
        what.setMaxLines(2);
        what.setEllipsize(android.text.TextUtils.TruncateAt.END);
        what.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 14));
        box.addView(what);
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(5);
        grid.setContentDescription("Quantas vezes tocar esta frase");
        for (int n = Training.REPEAT_MIN; n <= Training.REPEAT_MAX; n++) {
            final int v = n;
            TextView b = new TextView(this);
            b.setText(n + "×");
            b.setGravity(android.view.Gravity.CENTER);
            b.setTextSize(15);
            b.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.inter_semibold));
            boolean sel = n == cur;
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(Ui.dp(this, 12));
            bg.setColor(Ui.color(this, sel ? R.color.blue : R.color.chip));
            b.setBackground(bg);
            b.setTextColor(Ui.color(this, sel ? R.color.on_accent : R.color.ink));
            b.setSelected(sel);
            b.setContentDescription(n == 1 ? "1 vez" : n + " vezes");
            b.setTag("rep" + n);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.height = Ui.dp(this, 48);
            int m = Ui.dp(this, 4);
            lp.setMargins(m, m, m, m);
            b.setLayoutParams(lp);
            b.setOnClickListener(x -> {
                sheet.dismiss();
                setRepeat(it, v);
            });
            grid.addView(b);
        }
        box.addView(grid);
        sheet.setContentView(box);
        sheet.setOnDismissListener(d -> {
            if (repeatSheet == sheet) repeatSheet = null;
        });
        repeatSheet = sheet;
        sheet.show();
    }

    private void setRepeat(Item it, int n) {
        Set<String> keep = new HashSet<>();
        for (Phrase p : db.active()) keep.add(new Item(p).key);
        keep.add(it.key);
        prefs.setTrainRepeats(Training.withRepeat(prefs.trainRepeats(), it.key, n, keep));
        adapter.notifyDataSetChanged();
    }

    // ---------- Voz ----------

    /** Trocar a voz: os áudios das frases do treino são gerados de novo com a voz nova. */
    private void pickVoice() {
        stopRun();
        if (!prefs.hasElevenKey()) return;
        String before = prefs.ttsVoiceId();
        List<Item> snapshot = new ArrayList<>(items);
        VoicePicker.show(this, new VoicePicker.Listener() {
            @Override
            public void picked(ElevenLabs.Voice voice) {
                bindHead();
                if (prefs.ttsVoiceId().equals(before) || snapshot.isEmpty()) return;
                if (audio.batchRunning()) {
                    Ui.pill(TrainingActivity.this, "Espere terminar de baixar os áudios da lista para trocar a voz aqui", R.drawable.ic_speaker);
                    load();
                    return;
                }
                List<String> texts = new ArrayList<>();
                Set<String> keys = new HashSet<>();
                int missing = 0;
                for (Item it : snapshot) {
                    texts.add(it.text);
                    keys.add(it.key);
                    if (!audio.has(it.text)) missing++;
                }
                if (missing == 0) {
                    Ui.pill(TrainingActivity.this, "Voz trocada: " + voice.name + " · as frases já tinham áudio com esta voz", R.drawable.ic_speaker);
                    load();
                    return;
                }
                regen = keys;
                regenDone = 0;
                regenTotal = missing;
                audio.downloadAll(texts);
                fill();
            }

            @Override
            public void closed(boolean picked) {
                bindHead();
            }
        });
    }

    // ---------- Progresso dos áudios (voz nova ou o botão da tela vazia) ----------

    @Override
    public void onProgress(int done, int total) {
        if (regen != null) {
            regenDone = done;
            regenTotal = total;
            for (Item it : items) it.pending = !audio.has(it.text);
            adapter.notifyDataSetChanged();
            bindHead();
        } else if (downloading && items.isEmpty()) {
            emptyText.setVisibility(View.VISIBLE);
            emptyText.setText(done + " de " + total);
        }
    }

    @Override
    public void onFilesChanged() {
        if (run == null && !busy()) fill();
    }

    @Override
    public void onFinished(int made, int missing, boolean cancelled, String error, boolean keyProblem, boolean folderProblem) {
        boolean wasRegen = regen != null;
        regen = null;
        downloading = false;
        String n = made == 1 ? "1 áudio novo" : made + " áudios novos";
        if (error != null) Ui.pill(this, made > 0 ? error + " (" + n + " antes)" : error, R.drawable.ic_speaker);
        else if (cancelled) Ui.pill(this, "Parado: " + n, R.drawable.ic_speaker);
        else if (wasRegen) Ui.pill(this, "Voz trocada: " + n, R.drawable.ic_speaker);
        else Ui.pill(this, made == 1 ? "Áudio pronto em 1 frase" : "Áudio pronto em " + made + " frases", R.drawable.ic_speaker);
        load();
    }

    // ---------- Lista ----------

    final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override
        public int getItemCount() {
            return items.size();
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            return new RecyclerView.ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_train, parent, false)) {
            };
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder h, int pos, List<Object> payloads) {
            if (payloads.contains("word")) bindText(h.itemView, pos);
            else onBindViewHolder(h, pos);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder h, int pos) {
            Item it = items.get(pos);
            View card = h.itemView;
            boolean on = run != null && run.i == pos;
            boolean single = on && run.one;
            card.setActivated(on);
            card.setAlpha(it.pending ? 0.5f : 1f);
            ImageButton play = card.findViewById(R.id.tcPlay);
            play.setActivated(on);
            play.setImageResource(single ? R.drawable.ic_stop : R.drawable.ic_play);
            play.setImageTintList(ColorStateList.valueOf(Ui.color(TrainingActivity.this, on ? R.color.on_accent : R.color.blue)));
            play.setEnabled(!it.pending);
            int r = repeatOf(it);
            play.setContentDescription(single ? "Parar esta frase" : "Tocar só esta frase" + (r > 1 ? " (" + r + " vezes)" : ""));
            play.setOnClickListener(v -> {
                int p = h.getBindingAdapterPosition();
                if (p != RecyclerView.NO_POSITION) playOne(p);
            });
            TextView rep = card.findViewById(R.id.tcRep);
            rep.setText(on && r > 1 ? run.round + "/" + r : r + "×");
            rep.setSelected(r > 1);
            int repColor = Ui.color(TrainingActivity.this, r > 1 ? R.color.blue : R.color.faint);
            rep.setTextColor(repColor);
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(rep, ColorStateList.valueOf(repColor));
            rep.setContentDescription("Repetir: " + r + (r == 1 ? " vez" : " vezes") + ". Toque para mudar");
            rep.setOnClickListener(v -> {
                int p = h.getBindingAdapterPosition();
                if (p != RecyclerView.NO_POSITION) showRepeat(p);
            });
            bindText(card, pos);
        }

        private void bindText(View card, int pos) {
            Item it = items.get(pos);
            boolean on = run != null && run.i == pos;
            TextView text = card.findViewById(R.id.tcText);
            if (prefs.trainHideText()) {
                text.setText("Áudio " + (pos + 1));
                text.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(TrainingActivity.this, R.font.inter_semibold));
                text.setTextColor(Ui.color(TrainingActivity.this, on ? R.color.blue : R.color.muted));
                return;
            }
            text.setTypeface(Typeface.DEFAULT);
            text.setTextColor(Ui.color(TrainingActivity.this, R.color.ink));
            int k = on ? run.word : -1;
            List<int[]> words = Training.wordSpans(it.text);
            if (k < 0 || k >= words.size()) {
                text.setText(it.text);
                return;
            }
            SpannableString s = new SpannableString(it.text);
            int[] w = words.get(k);
            s.setSpan(new BackgroundColorSpan(Ui.color(TrainingActivity.this, R.color.blue_sel)), w[0], w[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new ForegroundColorSpan(Ui.color(TrainingActivity.this, R.color.blue_dark)), w[0], w[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setText(s);
        }
    }

    // ---------- Para os testes ----------

    int playingIndex() {
        return run == null ? -1 : run.i;
    }

    int playingRound() {
        return run == null ? 0 : run.round;
    }

    int highlightedWord() {
        return run == null ? -1 : run.word;
    }

    BottomSheetDialog repeatSheet() {
        return repeatSheet;
    }
}
