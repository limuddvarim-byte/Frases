package com.rascunhodefrases.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.NestedScrollView;

import com.google.android.material.button.MaterialButton;

import java.util.List;

/**
 * Gerador de exemplos de uso: a palavra, expressão ou phrasal verb, a definição em inglês (opcional) e
 * a quantidade. Depois de gerar, a tela mostra só os exemplos: numerados, em itálico, na cor escolhida
 * nas configurações, com a expressão sublinhada ou em negrito. Sem definição, separados por significado.
 */
public class ExamplesActivity extends AppCompatActivity {
    private Prefs prefs;
    private PhraseAudio audio;
    private boolean ankiBusy;
    /** Volta o ▶ do último exemplo tocado ao normal (outro pode ser tocado enquanto ele ainda é gerado). */
    private Runnable playReset = () -> { };
    private TextView title, btnNew, countText, countHint, errorMsg, errorNote;
    private EditText termInput, defInput;
    private ImageButton btnMinus, btnPlus;
    private MaterialButton btnGenerate;
    private View errorBox;
    private NestedScrollView formScroll, resultsScroll;
    private LinearLayout resultsList;
    private int count;
    private boolean busy, showing;
    /** Muda a cada pedido: a resposta de um pedido antigo (ou com a tela fechada) é ignorada. */
    private int request;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_examples);
        Ui.edgeToEdge(this, findViewById(R.id.root));
        prefs = Prefs.get(this);
        audio = PhraseAudio.get(this);
        title = findViewById(R.id.title);
        btnNew = findViewById(R.id.btnNew);
        termInput = findViewById(R.id.termInput);
        defInput = findViewById(R.id.defInput);
        countText = findViewById(R.id.countText);
        countHint = findViewById(R.id.countHint);
        btnMinus = findViewById(R.id.btnMinus);
        btnPlus = findViewById(R.id.btnPlus);
        errorBox = findViewById(R.id.errorBox);
        errorMsg = findViewById(R.id.errorMsg);
        errorNote = findViewById(R.id.errorNote);
        btnGenerate = findViewById(R.id.btnGenerate);
        formScroll = findViewById(R.id.formScroll);
        resultsScroll = findViewById(R.id.resultsScroll);
        resultsList = findViewById(R.id.resultsList);

        // "Definição (em inglês, opcional)": o que está entre parênteses mais fraco
        SpannableStringBuilder def = new SpannableStringBuilder("Definição (em inglês, opcional: sem ela, o app ensina os significados)");
        def.setSpan(new ForegroundColorSpan(Ui.color(this, R.color.muted)), 10, def.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        def.setSpan(new StyleSpan(android.graphics.Typeface.ITALIC), 10, def.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        ((TextView) findViewById(R.id.defLabel)).setText(def);

        count = prefs.examplesCount();
        btnMinus.setOnClickListener(v -> step(-1));
        btnPlus.setOnClickListener(v -> step(1));
        defInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                renderCount();
            }
        });
        defInput.setOnEditorActionListener((v, actionId, e) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE || (e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                generate();
                return true;
            }
            return false;
        });
        btnGenerate.setOnClickListener(v -> generate());
        btnNew.setOnClickListener(v -> showForm());
        findViewById(R.id.btnBack).setOnClickListener(v -> back());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                back();
            }
        });
        renderCount();
        setBusy(false);
        termInput.requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Desligado nas configurações (ou sem a chave): a tela fecha
        if (!prefs.examplesOn()) finish();
    }

    @Override
    protected void onDestroy() {
        request++;
        super.onDestroy();
    }

    @Override
    protected void onPause() {
        super.onPause();
        audio.stop();
    }

    /** Nos exemplos, voltar leva aos campos; nos campos, fecha. */
    private void back() {
        if (showing) showForm();
        else finish();
    }

    private void step(int k) {
        count = Examples.clampCount(count + k);
        renderCount();
    }

    private void renderCount() {
        countText.setText(String.valueOf(count));
        btnMinus.setEnabled(!busy && count > Examples.MIN);
        btnPlus.setEnabled(!busy && count < Examples.MAX);
        btnMinus.setAlpha(btnMinus.isEnabled() ? 1f : 0.4f);
        btnPlus.setAlpha(btnPlus.isEnabled() ? 1f : 0.4f);
        boolean hasDef = defInput.getText().toString().trim().length() > 0;
        countHint.setText(hasDef ? (count == 1 ? "exemplo com essa definição" : "exemplos com essa definição")
                : count == 1 ? "exemplo para cada significado" : "exemplos para cada significado");
    }

    private void setBusy(boolean v) {
        busy = v;
        termInput.setEnabled(!v);
        defInput.setEnabled(!v);
        btnGenerate.setEnabled(!v);
        btnGenerate.setText(v ? "Gerando exemplos…" : "Gerar exemplos");
        renderCount();
    }

    private void showError(String msg, String note) {
        errorMsg.setText(msg);
        errorNote.setText(note == null ? "" : note);
        errorNote.setVisibility(note == null || note.isEmpty() ? View.GONE : View.VISIBLE);
        errorBox.setVisibility(View.VISIBLE);
        if (Ui.animationsOn(this)) Ui.shake(errorBox);
    }

    private void generate() {
        if (busy) return;
        String term = AiPrompts.oneLine(termInput.getText().toString());
        String def = AiPrompts.oneLine(defInput.getText().toString());
        if (term.isEmpty()) {
            if (Ui.animationsOn(this)) Ui.shake(termInput);
            termInput.requestFocus();
            return;
        }
        errorBox.setVisibility(View.GONE);
        hideKeyboard();
        setBusy(true);
        prefs.setExamplesCount(count);
        int n = count;
        int mine = ++request;
        GptJobs.get(this).examples(term, def, n, (got, error, keyProblem) -> {
            if (mine != request || isFinishing() || isDestroyed()) return;
            setBusy(false);
            if (got != null && got.ok) {
                showResults(term, !def.isEmpty(), got);
                return;
            }
            if (got != null) showError(got.error, got.note);
            else showError(error != null ? error : "Não deu para gerar os exemplos agora. Tente de novo.", null);
            if (keyProblem) Ui.pill(this, "Confira a chave da OpenAI nas configurações", R.drawable.ic_key);
        });
    }

    private void showForm() {
        showing = false;
        audio.stop();
        resultsScroll.setVisibility(View.GONE);
        resultsList.removeAllViews();
        formScroll.setVisibility(View.VISIBLE);
        btnNew.setVisibility(View.GONE);
        title.setText("Exemplos de uso");
        termInput.requestFocus();
        termInput.setSelection(termInput.getText().length());
    }

    /** "Meaning 1", o que a palavra é, a pronúncia, a definição em destaque e como usar. */
    private CharSequence senseText(String label, Examples.Sense s) {
        SpannableStringBuilder b = new SpannableStringBuilder(label.toUpperCase(java.util.Locale.ROOT));
        b.setSpan(new ForegroundColorSpan(Ui.color(this, R.color.muted)), 0, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new android.text.style.RelativeSizeSpan(0.8f), 0, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (!s.c.isEmpty()) {
            int c = b.append("   ").length();
            b.append(s.c);
            b.setSpan(new StyleSpan(android.graphics.Typeface.ITALIC), c, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (!s.p.isEmpty()) {
            int p = b.append("   ").length();
            b.append(s.p);
            b.setSpan(new ForegroundColorSpan(Ui.color(this, R.color.muted)), p, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        int a = b.append('\n').length();
        b.append(s.d);
        b.setSpan(new ForegroundColorSpan(Ui.color(this, R.color.ink)), a, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new android.text.style.RelativeSizeSpan(1.1f), a, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), a, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (!s.u.isEmpty()) {
            a = b.append('\n').length();
            b.append("How to use it: ");
            b.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), a, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            b.append(s.u);
        }
        return b;
    }

    /** Só os exemplos. Sem definição: em cima de cada grupo, o significado ensinado (em inglês) e como usar. */
    private void showResults(String term, boolean hasDef, Examples.Result got) {
        showing = true;
        resultsList.removeAllViews();
        String mark = prefs.examplesMark();
        int color = Examples.shownColor(prefs.examplesColor());
        int muted = Ui.color(this, R.color.muted);
        boolean first = true;
        for (Examples.Sense s : got.senses) {
            if (!hasDef && !s.d.isEmpty()) {
                TextView h = new TextView(this);
                h.setText(senseText(got.senses.size() > 1 ? "Meaning " + (got.senses.indexOf(s) + 1) : "Meaning", s));
                h.setTextColor(Ui.color(this, R.color.ink2));
                h.setTextSize(14);
                h.setLineSpacing(0, 1.2f);
                h.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.inter));
                h.setBackgroundResource(R.drawable.bg_note);
                h.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
                h.setTag("sense");
                LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                hp.topMargin = Ui.dp(this, first ? 4 : 20);
                hp.bottomMargin = Ui.dp(this, 4);
                resultsList.addView(h, hp);
            }
            first = false;
            for (int i = 0; i < s.ex.size(); i++) resultsList.addView(exampleRow(i + 1, s.ex.get(i), term, s, mark, color, muted));
        }
        title.setText(term);
        formScroll.setVisibility(View.GONE);
        resultsScroll.setVisibility(View.VISIBLE);
        resultsScroll.scrollTo(0, 0);
        btnNew.setVisibility(View.VISIBLE);
        if (Ui.animationsOn(this)) {
            View[] all = new View[resultsList.getChildCount()];
            for (int i = 0; i < all.length; i++) all[i] = resultsList.getChildAt(i);
            Ui.staggerIn(all);
        }
    }

    /**
     * Um exemplo: o número, o exemplo (tocar copia) e, embaixo, os ícones: ouvir (ElevenLabs), tradução e Anki
     * (um card com o áudio na frente e a definição com a pronúncia atrás). O ícone de tradução pede a tradução linha
     * a linha ao ChatGPT e mostra o português embaixo de cada bloco do exemplo, a frase natural e o
     * "como entender"; tocar de novo volta ao exemplo sozinho (a tradução fica guardada na tela).
     */
    private View exampleRow(int number, String ex, String term, Examples.Sense sense, String mark, int color, int muted) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8));
        row.setBackgroundResource(R.drawable.bg_example_row);
        row.setTag("example");
        String plain = Examples.plain(ex);
        row.setContentDescription(number + ". " + plain);
        row.setOnClickListener(v -> copy(plain));

        TextView num = new TextView(this);
        num.setText(number + " - ");
        num.setTextColor(muted);
        num.setTextSize(16.5f);
        num.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.inter));
        num.setTag("n");
        row.addView(num, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        CharSequence styled = Examples.styledText(ex, term, mark, color);
        TextView t = new TextView(this);
        t.setText(styled);
        t.setTextSize(16.5f);
        t.setLineSpacing(0, 1.2f);
        t.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.inter));
        t.setTextColor(color);
        t.setTag("t");
        body.addView(t);
        Gloss.FlowView flow = new Gloss.FlowView(this);
        flow.setVisibility(View.GONE);
        flow.setPadding(0, Ui.dp(this, 2), 0, 0);
        flow.setTag("gloss");
        body.addView(flow, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView whole = new TextView(this);
        whole.setBackgroundResource(R.drawable.bg_whole_line);
        whole.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.inter_medium));
        whole.setTextColor(Ui.color(this, R.color.translation));
        whole.setTextSize(13.5f);
        whole.setLineSpacing(0, 1.1f);
        whole.setPadding(0, Ui.dp(this, 6), 0, 0);
        whole.setVisibility(View.GONE);
        whole.setTag("whole");
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wp.topMargin = Ui.dp(this, 8);
        body.addView(whole, wp);
        TextView notes = new TextView(this);
        notes.setTextColor(Ui.color(this, R.color.note));
        notes.setTextSize(13.5f);
        notes.setLineSpacing(0, 1.12f);
        notes.setVisibility(View.GONE);
        notes.setTag("notes");
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        np.topMargin = Ui.dp(this, 6);
        body.addView(notes, np);
        row.addView(body, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        android.widget.FrameLayout trBox = new android.widget.FrameLayout(this);
        ImageButton tr = new ImageButton(this);
        tr.setImageResource(R.drawable.ic_translate);
        tr.setBackgroundResource(R.drawable.bg_icon_button);
        tr.setImageTintList(android.content.res.ColorStateList.valueOf(muted));
        tr.setContentDescription("Tradução linha a linha");
        tr.setTag("tr");
        int box = Ui.dp(this, 40);
        trBox.addView(tr, new android.widget.FrameLayout.LayoutParams(box, box));
        android.widget.ProgressBar spin = new android.widget.ProgressBar(this);
        spin.setIndeterminate(true);
        spin.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.color(this, R.color.blue)));
        spin.setVisibility(View.GONE);
        int sp = Ui.dp(this, 20);
        android.widget.FrameLayout.LayoutParams spl = new android.widget.FrameLayout.LayoutParams(sp, sp, android.view.Gravity.CENTER);
        trBox.addView(spin, spl);
        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.addView(playButton(plain, muted), new LinearLayout.LayoutParams(box, box));
        tools.addView(trBox, new LinearLayout.LayoutParams(box, box));
        tools.addView(ankiButton(term, ex, sense), new LinearLayout.LayoutParams(box, box));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, box);
        tl.topMargin = Ui.dp(this, 2);
        // O desenho do primeiro ícone começa na coluna do texto
        tl.leftMargin = -Ui.dp(this, 10);
        body.addView(tools, tl);

        Gpt.Translated[] got = {null};
        boolean[] busy = {false};
        Runnable[] show = new Runnable[1];
        boolean[] on = {false};
        show[0] = () -> {
            boolean blocks = flow.getChildCount() > 0;
            t.setVisibility(on[0] && blocks ? View.GONE : View.VISIBLE);
            flow.setVisibility(on[0] && blocks ? View.VISIBLE : View.GONE);
            whole.setVisibility(on[0] && whole.length() > 0 ? View.VISIBLE : View.GONE);
            notes.setVisibility(on[0] && notes.length() > 0 ? View.VISIBLE : View.GONE);
            tr.setImageTintList(android.content.res.ColorStateList.valueOf(on[0] ? Ui.color(this, R.color.blue) : muted));
            tr.setBackgroundResource(on[0] ? R.drawable.bg_icon_tint_blue : R.drawable.bg_icon_button);
            tr.setContentDescription(on[0] ? "Esconder a tradução" : "Tradução linha a linha");
        };
        tr.setOnClickListener(v -> {
            if (busy[0]) return;
            if (got[0] != null) {
                on[0] = !on[0];
                show[0].run();
                return;
            }
            busy[0] = true;
            tr.setVisibility(View.INVISIBLE);
            spin.setVisibility(View.VISIBLE);
            GptJobs.get(this).translateLine(Examples.forTranslation(ex, term), (g, error, keyProblem) -> {
                busy[0] = false;
                tr.setVisibility(View.VISIBLE);
                spin.setVisibility(View.GONE);
                if (isFinishing() || isDestroyed()) return;
                if (g == null) {
                    Ui.pill(this, error != null ? error : "Não deu para traduzir o exemplo agora", keyProblem ? R.drawable.ic_key : R.drawable.ic_translate);
                    return;
                }
                got[0] = g;
                List<Gloss.Part> parts = Gloss.align(plain, g.c);
                if (parts != null) {
                    // A tradução embaixo dos blocos, a frase natural quando ela diz algo diferente (como nas
                    // frases da lista) e o "como entender". Tocar num bloco destaca o pedaço dele na frase
                    // natural (e copia o exemplo)
                    String wl = Gloss.wholeLine(g.c);
                    Gloss.Placed placed = Gloss.placePieces(g.c);
                    Runnable[] unmark = {null};
                    flow.show(styled, parts, null, cv -> copy(plain), null, false, block -> {
                        if (unmark[0] != null) flow.removeCallbacks(unmark[0]);
                        flow.highlight(block);
                        whole.setText(Gloss.wholeText(this, wl, placed, block));
                        unmark[0] = () -> {
                            flow.highlight(-1);
                            whole.setText(wl);
                        };
                        flow.postDelayed(unmark[0], PhraseAdapter.MARK_MS);
                    });
                    whole.setText(wl);
                } else {
                    whole.setText(Gloss.fullTranslation(g.c));
                }
                notes.setText(g.n == null || g.n.isEmpty() ? "" : Gloss.notesText(g.n));
                on[0] = true;
                show[0].run();
            });
        });
        return row;
    }

    /** O ▶ do exemplo: gera o áudio na primeira vez e toca; tocar de novo para. */
    private ImageButton playButton(String plain, int muted) {
        ImageButton b = new ImageButton(this);
        b.setBackgroundResource(R.drawable.bg_icon_button);
        b.setTag("play");
        String tag = "ex:" + plain;
        java.util.function.Consumer<Boolean> icon = on -> {
            b.setImageResource(on ? R.drawable.ic_stop : R.drawable.ic_play);
            b.setImageTintList(android.content.res.ColorStateList.valueOf(on ? Ui.color(this, R.color.teal) : muted));
            b.setContentDescription(on ? "Parar" : "Ouvir o exemplo");
            b.setAlpha(1f);
        };
        icon.accept(false);
        b.setOnClickListener(v -> {
            if (audio.isPlaying(tag)) {
                audio.stop();
                return;
            }
            if (needAudio()) return;
            playReset.run();
            playReset = () -> icon.accept(false);
            audio.play(plain, tag, new PhraseAudio.PlayListener() {
                @Override
                public void onLoading() {
                    b.setAlpha(0.4f);
                    Ui.pill(ExamplesActivity.this, "Gerando o áudio…", R.drawable.ic_speaker);
                }

                @Override
                public void onStart() {
                    icon.accept(true);
                }

                @Override
                public void onStop() {
                    icon.accept(false);
                }

                @Override
                public void onError(String error) {
                    icon.accept(false);
                    if (!isFinishing() && !isDestroyed()) Ui.pill(ExamplesActivity.this, error, R.drawable.ic_speaker);
                }
            });
        });
        return b;
    }

    /** O ícone do Anki do exemplo: escolhe o baralho e manda o card, sempre com o áudio. */
    private ImageButton ankiButton(String term, String ex, Examples.Sense sense) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(R.drawable.ic_anki);
        b.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        int pad = Ui.dp(this, 8);
        b.setPadding(pad, pad, pad, pad);
        b.setBackgroundResource(R.drawable.bg_icon_button);
        b.setContentDescription("Enviar este exemplo ao Anki");
        b.setTag("anki");
        b.setOnClickListener(v -> {
            if (ankiBusy || needAudio()) return;
            AnkiDeckDialog.show(this, "O exemplo vai na frente, com o áudio; a classe da palavra, a pronúncia e a definição em inglês vão atrás.", "Enviar", deck -> {
                if (ankiBusy) return;
                ankiBusy = true;
                b.setAlpha(0.4f);
                AnkiSender.buildExample(this, term, ex, sense, deck, (file, cards, silent, error) -> {
                    ankiBusy = false;
                    b.setAlpha(1f);
                    AnkiSender.finish(this, file, cards, silent, error);
                });
            }, null);
        });
        return b;
    }

    /** Sem a voz do ElevenLabs: explica e leva às configurações. */
    private boolean needAudio() {
        if (audio.on()) return false;
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Ligar o áudio")
                .setMessage("O áudio dos exemplos usa as vozes do ElevenLabs. Coloque a chave e escolha a voz em Configurações → Áudio das frases.")
                .setNegativeButton("Agora não", null)
                .setPositiveButton("Ligar o áudio", (d, w) -> startActivity(new android.content.Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_OPEN_ELEVEN_KEY, true)))
                .show();
        return true;
    }

    private void copy(String text) {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        cm.setPrimaryClip(ClipData.newPlainText("Exemplo", text));
        Ui.pill(this, "Exemplo copiado", R.drawable.ic_copy);
    }

    private void hideKeyboard() {
        View f = getCurrentFocus();
        if (f == null) return;
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) imm.hideSoftInputFromWindow(f.getWindowToken(), 0);
    }
}
