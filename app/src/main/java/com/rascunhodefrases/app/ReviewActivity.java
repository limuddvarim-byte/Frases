package com.rascunhodefrases.app;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Mostra a frase original, a sugestão corrigida pela IA e a lista de correções para escolher. */
public class ReviewActivity extends AppCompatActivity {
    public static final String EXTRA_CONTENT = "content";
    public static final String EXTRA_ACTION = "action";
    public static final String ACTION_SAVE = "save";
    public static final String ACTION_SAVE_FIXED = "save_fixed";
    public static final String ACTION_EDIT = "edit";

    private enum State {LOADING, RESULT, NO_CHANGES, ERROR}

    private SpannableStringBuilder original;
    private String originalPlain;
    private final List<WordDiff.Change> changes = new ArrayList<>();
    private final List<Boolean> checked = new ArrayList<>();
    private State state = State.LOADING;
    private int requestId = 0;
    private boolean keyProblem;

    private TextView origText, suggestText, suggestLabel, changesTitle, errorText, errorTitle;
    private View loadingBox, resultBox, errorBox, arrow, suggestCard;
    private LinearLayout changesList;
    private MaterialButton btnAccept, btnKeep, btnEdit;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_review);
        Ui.edgeToEdge(this, findViewById(R.id.root));
        String json = getIntent().getStringExtra(EXTRA_CONTENT);
        original = SpanCodec.decode(json);
        originalPlain = original.toString();

        origText = findViewById(R.id.origText);
        suggestText = findViewById(R.id.suggestText);
        suggestLabel = findViewById(R.id.suggestLabel);
        changesTitle = findViewById(R.id.changesTitle);
        errorText = findViewById(R.id.errorText);
        errorTitle = findViewById(R.id.errorTitle);
        loadingBox = findViewById(R.id.loadingBox);
        resultBox = findViewById(R.id.resultBox);
        errorBox = findViewById(R.id.errorBox);
        arrow = findViewById(R.id.arrow);
        suggestCard = findViewById(R.id.suggestCard);
        changesList = findViewById(R.id.changesList);
        btnAccept = findViewById(R.id.btnAccept);
        btnKeep = findViewById(R.id.btnKeep);
        btnEdit = findViewById(R.id.btnEdit);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        btnAccept.setOnClickListener(v -> onAccept());
        btnKeep.setOnClickListener(v -> finishWith(ACTION_SAVE, original));
        btnEdit.setOnClickListener(v -> finishWith(ACTION_EDIT, state == State.RESULT ? applied(false) : original));

        origText.setText(original);
        if (Prefs.get(this).fixOffline()) {
            ((TextView) findViewById(R.id.reviewTitle)).setText("Correção sem internet");
            ((TextView) findViewById(R.id.loadingTitle)).setText("Revisando…");
            ((TextView) findViewById(R.id.loadingSub)).setText("Procurando erros de palavras, pontuação e gramática");
            ((TextView) findViewById(R.id.noteText)).setText("Corrige palavras, espaços, pontuação e gramática no próprio celular, sem gastar nada. Desmarque o que não quiser mudar: a formatação fica como está.");
        }
        start();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        requestId++;
        io.shutdownNow();
    }

    private void start() {
        state = State.LOADING;
        render();
        boolean offline = Prefs.get(this).fixOffline();
        String key = offline ? null : Prefs.get(this).gptKey();
        int myId = ++requestId;
        io.execute(() -> {
            TypoFixer.Result result = null;
            TypoFixer.ReviewException error = null;
            try {
                result = offline ? Offline.fix(getApplicationContext(), originalPlain) : TypoFixer.review(key, originalPlain, u -> Prefs.get(this).addGptUsage(u, System.currentTimeMillis()));
            } catch (TypoFixer.ReviewException e) {
                error = e;
            } catch (Throwable t) {
                error = null;
                result = null;
            }
            TypoFixer.Result r = result;
            TypoFixer.ReviewException err = error;
            main.post(() -> {
                if (myId != requestId || isFinishing()) return;
                if (r != null) onResult(r);
                else onError(err != null ? err.getMessage() : "Não deu para revisar agora.", err != null && err.keyProblem);
            });
        });
    }

    private void onResult(TypoFixer.Result r) {
        changes.clear();
        checked.clear();
        changes.addAll(WordDiff.diff(originalPlain, r.corrected));
        for (WordDiff.Change c : changes) {
            c.kind = kindFor(c, r.fixes);
            checked.add(true);
        }
        state = changes.isEmpty() ? State.NO_CHANGES : State.RESULT;
        render();
        if (state == State.NO_CHANGES) {
            main.postDelayed(() -> {
                if (!isFinishing() && state == State.NO_CHANGES) finishWith(ACTION_SAVE, original);
            }, 1100);
        }
    }

    private void onError(String message, boolean keyProblem) {
        this.keyProblem = keyProblem;
        errorText.setText(message);
        state = State.ERROR;
        render();
    }

    private String kindFor(WordDiff.Change c, List<TypoFixer.Fix> fixes) {
        String orig = originalPlain.substring(c.start, c.end).trim();
        String rep = c.replacement.trim();
        for (TypoFixer.Fix f : fixes) {
            String fo = f.original.trim(), ff = f.fixed.trim();
            if ((!fo.isEmpty() && !orig.isEmpty() && (fo.equals(orig) || orig.contains(fo) || fo.contains(orig)))
                    || (!ff.isEmpty() && ff.equals(rep))) {
                return label(f.kind);
            }
        }
        if (!orig.equals(rep) && orig.equalsIgnoreCase(rep)) return label("capital");
        if (orig.matches(".*\\d.*")) return label("ocr");
        if (orig.replace(" ", "").equalsIgnoreCase(rep.replace(" ", ""))) return label("spacing");
        return label("spelling");
    }

    private static String label(String kind) {
        switch (kind == null ? "" : kind.toLowerCase(Locale.ROOT)) {
            case "ocr":
                return "leitura OCR";
            case "apostrophe":
                return "apóstrofo";
            case "spacing":
                return "espaço";
            case "duplicate":
                return "repetida";
            case "spelling":
                return "ortografia";
            case "grammar":
                return "gramática";
            case "agreement":
                return "concordância";
            case "punctuation":
                return "pontuação";
            case "capital":
                return "maiúscula";
            default:
                return "correção";
        }
    }

    // ---------- Tela ----------

    private void render() {
        loadingBox.setVisibility(state == State.LOADING ? View.VISIBLE : View.GONE);
        resultBox.setVisibility(state == State.RESULT || state == State.NO_CHANGES ? View.VISIBLE : View.GONE);
        errorBox.setVisibility(state == State.ERROR ? View.VISIBLE : View.GONE);

        switch (state) {
            case LOADING:
                origText.setText(original);
                btnAccept.setText("Aceitar e salvar");
                btnAccept.setEnabled(false);
                btnKeep.setText("Salvar sem revisar");
                btnEdit.setText("Editar");
                break;
            case ERROR:
                origText.setText(original);
                errorTitle.setText(keyProblem ? "Problema com a chave da API" : "Não deu para revisar");
                btnAccept.setEnabled(true);
                btnAccept.setText(keyProblem ? "Abrir configurações" : "Tentar de novo");
                btnKeep.setText("Salvar sem revisar");
                btnEdit.setText("Editar");
                Ui.shake(errorBox);
                break;
            case NO_CHANGES:
                origText.setText(original);
                suggestLabel.setText("Nenhum erro encontrado · salvando…");
                suggestLabel.setTextColor(Ui.color(this, R.color.teal));
                setLabelIcon(R.drawable.ic_check, R.color.teal);
                suggestText.setText(original);
                changesTitle.setVisibility(View.GONE);
                changesList.removeAllViews();
                btnAccept.setText("Salvar");
                btnAccept.setEnabled(true);
                btnKeep.setText("Manter original");
                Ui.staggerIn(arrow, suggestCard);
                break;
            case RESULT:
                suggestLabel.setText("Sugestão corrigida");
                suggestLabel.setTextColor(Ui.color(this, R.color.blue));
                setLabelIcon(R.drawable.ic_sparkle, R.color.blue);
                btnAccept.setText("Aceitar e salvar");
                btnAccept.setEnabled(true);
                btnKeep.setText("Manter original");
                btnEdit.setText("Editar");
                buildChangeList();
                updateTexts();
                Ui.staggerIn(arrow, suggestCard, changesTitle, changesList);
                break;
        }
    }

    private void setLabelIcon(int icon, int color) {
        android.graphics.drawable.Drawable d = androidx.core.content.ContextCompat.getDrawable(this, icon);
        if (d == null) return;
        d = d.mutate();
        d.setTint(Ui.color(this, color));
        int s = Ui.dp(this, 16);
        d.setBounds(0, 0, s, s);
        suggestLabel.setCompoundDrawablesRelative(d, null, null, null);
    }

    private void buildChangeList() {
        changesList.removeAllViews();
        changesTitle.setVisibility(View.VISIBLE);
        LayoutInflater inf = LayoutInflater.from(this);
        for (int i = 0; i < changes.size(); i++) {
            WordDiff.Change c = changes.get(i);
            View row = inf.inflate(R.layout.item_change, changesList, false);
            CheckBox cb = row.findViewById(R.id.changeCheck);
            TextView text = row.findViewById(R.id.changeText);
            TextView kind = row.findViewById(R.id.changeKind);
            String[] shown = WordDiff.shown(c, originalPlain);
            String from = shown[0], to = shown[1];
            SpannableStringBuilder sb = new SpannableStringBuilder();
            int s0 = sb.length();
            sb.append(from.isEmpty() ? "(espaço)" : from);
            sb.setSpan(new StrikethroughSpan(), s0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(Ui.color(this, R.color.orange_dark)), s0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append("  →  ");
            int s1 = sb.length();
            sb.append(to.isEmpty() ? "(removida)" : to);
            sb.setSpan(new StyleSpan(Typeface.BOLD), s1, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setText(sb);
            kind.setText(c.kind);
            cb.setChecked(checked.get(i));
            int idx = i;
            row.setContentDescription("Trocar " + (from.isEmpty() ? "espaço" : from) + " por " + (to.isEmpty() ? "nada" : to) + ", " + c.kind);
            row.setOnClickListener(v -> {
                boolean now = !checked.get(idx);
                checked.set(idx, now);
                cb.setChecked(now);
                androidx.core.view.ViewCompat.setStateDescription(row, now ? "marcada" : "desmarcada");
                updateTexts();
                Ui.pop(cb);
            });
            androidx.core.view.ViewCompat.setStateDescription(row, checked.get(i) ? "marcada" : "desmarcada");
            changesList.addView(row);
        }
    }

    private int checkedCount() {
        int n = 0;
        for (boolean b : checked) if (b) n++;
        return n;
    }

    private void updateTexts() {
        // Original com os erros marcados
        SpannableStringBuilder o = new SpannableStringBuilder(original);
        for (int i = 0; i < changes.size(); i++) {
            WordDiff.Change c = changes.get(i);
            if (!checked.get(i) || c.end <= c.start) continue;
            o.setSpan(new BackgroundColorSpan(Ui.color(this, R.color.orange_mark)), c.start, c.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            o.setSpan(new ForegroundColorSpan(Ui.color(this, R.color.orange_dark)), c.start, c.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            o.setSpan(new StrikethroughSpan(), c.start, c.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        origText.setText(o);
        suggestText.setText(applied(true));
        int n = checkedCount();
        changesTitle.setText(changes.size() == 1 ? "1 correção" : changes.size() + " correções");
        btnAccept.setText(n == 0 ? "Salvar sem correções" : n == changes.size() ? "Aceitar e salvar" : "Aceitar " + n + " e salvar");
    }

    /** Frase com as correções marcadas aplicadas, mantendo a formatação original. */
    private SpannableStringBuilder applied(boolean highlight) {
        SpannableStringBuilder sb = new SpannableStringBuilder(original);
        List<WordDiff.Change> sel = new ArrayList<>();
        for (int i = 0; i < changes.size(); i++) if (checked.get(i)) sel.add(changes.get(i));
        List<int[]> ranges = WordDiff.apply(sb, sel);
        if (highlight) {
            for (int[] r : ranges) {
                if (r[1] <= r[0]) continue;
                sb.setSpan(new BackgroundColorSpan(Ui.color(this, R.color.blue_sel)), r[0], r[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new ForegroundColorSpan(Ui.color(this, R.color.blue_dark)), r[0], r[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new StyleSpan(Typeface.BOLD), r[0], r[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return sb;
    }

    private void onAccept() {
        switch (state) {
            case ERROR:
                if (keyProblem) {
                    startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_OPEN_API_KEY, true));
                } else {
                    start();
                }
                break;
            case NO_CHANGES:
                finishWith(ACTION_SAVE, original);
                break;
            case RESULT:
                finishWith(checkedCount() > 0 ? ACTION_SAVE_FIXED : ACTION_SAVE, applied(false));
                break;
            default:
                break;
        }
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        // Voltou das configurações depois de arrumar a chave: tenta de novo.
        if (state == State.ERROR && keyProblem && Prefs.get(this).hasGptKey()) start();
    }

    private void finishWith(String action, CharSequence content) {
        requestId++;
        SpannableStringBuilder clean = SpanCodec.trim(new SpannableStringBuilder(content));
        Intent data = new Intent();
        data.putExtra(EXTRA_ACTION, action);
        data.putExtra(EXTRA_CONTENT, SpanCodec.encode(clean));
        setResult(RESULT_OK, data);
        finish();
    }
}
