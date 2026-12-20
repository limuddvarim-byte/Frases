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

/**
 * Gerador de exemplos de uso: a palavra, expressão ou phrasal verb, a definição em inglês (opcional) e
 * a quantidade. Depois de gerar, a tela mostra só os exemplos: numerados, em itálico, na cor escolhida
 * nas configurações, com a expressão sublinhada ou em negrito. Sem definição, separados por significado.
 */
public class ExamplesActivity extends AppCompatActivity {
    private Prefs prefs;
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
        SpannableStringBuilder def = new SpannableStringBuilder("Definição (em inglês, opcional)");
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
        resultsScroll.setVisibility(View.GONE);
        resultsList.removeAllViews();
        formScroll.setVisibility(View.VISIBLE);
        btnNew.setVisibility(View.GONE);
        title.setText("Exemplos de uso");
        termInput.requestFocus();
        termInput.setSelection(termInput.getText().length());
    }

    /** Só os exemplos. Sem definição: o significado (em inglês, curto) em cima de cada grupo. */
    private void showResults(String term, boolean hasDef, Examples.Result got) {
        showing = true;
        resultsList.removeAllViews();
        String mark = prefs.examplesMark();
        int color = Examples.colorInt(prefs.examplesColor());
        int muted = Ui.color(this, R.color.muted);
        boolean first = true;
        for (Examples.Sense s : got.senses) {
            if (!hasDef && !s.d.isEmpty()) {
                TextView h = new TextView(this);
                h.setText(s.d);
                h.setTextColor(muted);
                h.setTextSize(13);
                h.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.inter_semibold));
                h.setPadding(Ui.dp(this, 10), Ui.dp(this, first ? 4 : 18), Ui.dp(this, 10), Ui.dp(this, 4));
                h.setTag("sense");
                resultsList.addView(h);
            }
            first = false;
            for (int i = 0; i < s.ex.size(); i++) {
                String ex = s.ex.get(i);
                TextView t = new TextView(this);
                t.setText(Examples.styled(i + 1, ex, term, mark, color, muted));
                t.setTextSize(16.5f);
                t.setLineSpacing(0, 1.2f);
                t.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.inter));
                t.setTextColor(color);
                t.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
                t.setBackgroundResource(R.drawable.bg_example_row);
                t.setTag("example");
                String plain = Examples.plain(ex);
                t.setContentDescription((i + 1) + ". " + plain);
                t.setOnClickListener(v -> copy(plain));
                resultsList.addView(t);
            }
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
