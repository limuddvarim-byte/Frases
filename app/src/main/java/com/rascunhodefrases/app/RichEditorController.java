package com.rascunhodefrases.app;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Editor de texto rico: negrito, itálico, sublinhado, riscado, cor, marca-texto e tamanho,
 * aplicados por letra, seleção, palavra ou texto inteiro, com desfazer/refazer.
 */
public final class RichEditorController {
    public enum Mode {LETTER, SELECTION, WORD, ALL}

    static final int BOLD = 0, ITALIC = 1, UNDER = 2, STRIKE = 3;

    static final int[] TEXT_COLORS = {0, 0xFF2557D6, 0xFFC2410C, 0xFF0F766E, 0xFF7C3AED, 0xFFBE185D, 0xFFDC2626, 0xFF8A5A2B};
    static final String[] TEXT_COLOR_NAMES = {"Preto (padrão)", "Azul", "Laranja", "Verde", "Roxo", "Rosa", "Vermelho", "Marrom"};
    static final int[] HIGHLIGHTS = {0, 0xFFFFE58F, 0xFFBBF7D0, 0xFFBFDBFE, 0xFFFBCFE8, 0xFFFED7AA, 0xFFE9D5FF};
    static final String[] HIGHLIGHT_NAMES = {"Sem marca-texto", "Amarelo", "Verde", "Azul", "Rosa", "Laranja", "Lilás"};
    static final int[] ALTERNATE = {0xFF2557D6, 0xFFC2410C, 0xFF0F766E, 0xFF7C3AED, 0xFFBE185D};
    static final int[] CUSTOM = {
            0xFF16181D, 0xFF4B5563, 0xFF9CA3AF, 0xFF1E3A8A, 0xFF2563EB,
            0xFF0EA5E9, 0xFF0891B2, 0xFF0D9488, 0xFF15803D, 0xFF65A30D,
            0xFFCA8A04, 0xFFD97706, 0xFFEA580C, 0xFFB91C1C, 0xFFE11D48,
            0xFFDB2777, 0xFFC026D3, 0xFF9333EA, 0xFF6D28D9, 0xFF78350F};
    static final float[] SIZES = {0.85f, 1f, 1.3f, 1.6f};
    static final String[] SIZE_NAMES = {"Pequeno", "Normal", "Grande", "Enorme"};

    public interface Listener {
        void onContentChanged();
    }

    private final Activity activity;
    private final RichEditText et;
    private final MaterialButton btnBold, btnItalic, btnUnderline, btnStrike, btnSize, btnClear, btnAlternate;
    private final MaterialButtonToggleGroup modeGroup;
    private final LinearLayout colorRow, highlightRow;
    private final ImageButton btnUndo, btnRedo;
    private final TextView charCount;
    private final List<View> colorViews = new ArrayList<>();
    private final List<View> highlightViews = new ArrayList<>();
    private View customColorView;
    private int lastCustomColor = 0;

    private Mode mode = Mode.SELECTION;
    private Listener listener;

    // Formatação "pendente": vale para o que for digitado a seguir quando não há nada selecionado.
    private final Boolean[] pending = new Boolean[4];
    private Integer pendingFg, pendingBg;
    private Float pendingSize;
    private int pendingAnchor = -1;

    private boolean editing, restoring;
    private int insStart = -1, insCount = 0;

    private static final class Snap {
        final String json;
        final int s, e;

        Snap(String json, int s, int e) {
            this.json = json;
            this.s = s;
            this.e = e;
        }
    }

    private final ArrayDeque<Snap> undo = new ArrayDeque<>();
    private final ArrayDeque<Snap> redo = new ArrayDeque<>();
    private long lastEditTime = 0;

    public RichEditorController(Activity a, View root) {
        activity = a;
        et = root.findViewById(R.id.editText);
        btnBold = root.findViewById(R.id.btnBold);
        btnItalic = root.findViewById(R.id.btnItalic);
        btnUnderline = root.findViewById(R.id.btnUnderline);
        btnStrike = root.findViewById(R.id.btnStrike);
        btnSize = root.findViewById(R.id.btnSize);
        btnClear = root.findViewById(R.id.btnClear);
        btnAlternate = root.findViewById(R.id.btnAlternate);
        modeGroup = root.findViewById(R.id.modeGroup);
        colorRow = root.findViewById(R.id.colorRow);
        highlightRow = root.findViewById(R.id.highlightRow);
        btnUndo = root.findViewById(R.id.btnUndo);
        btnRedo = root.findViewById(R.id.btnRedo);
        charCount = root.findViewById(R.id.charCount);

        // Sublinhado e riscado desenhados no próprio botão
        btnUnderline.setPaintFlags(btnUnderline.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        btnStrike.setPaintFlags(btnStrike.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);

        btnBold.setOnClickListener(v -> toggle(BOLD, v));
        btnItalic.setOnClickListener(v -> toggle(ITALIC, v));
        btnUnderline.setOnClickListener(v -> toggle(UNDER, v));
        btnStrike.setOnClickListener(v -> toggle(STRIKE, v));
        btnClear.setOnClickListener(v -> clearFormatting(v));
        btnSize.setOnClickListener(this::showSizeMenu);
        btnAlternate.setOnClickListener(v -> alternateColors(v));
        btnUndo.setOnClickListener(v -> undo());
        btnRedo.setOnClickListener(v -> redo());

        btnAlternate.setText(alternateLabel());
        btnAlternate.setIconResource(R.drawable.ic_palette);
        btnAlternate.setIconTint(ColorStateList.valueOf(Ui.color(a, R.color.ink2)));
        btnAlternate.setIconPadding(Ui.dp(a, 10));

        modeGroup.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            if (id == R.id.modeLetter) mode = Mode.LETTER;
            else if (id == R.id.modeWord) mode = Mode.WORD;
            else if (id == R.id.modeAll) mode = Mode.ALL;
            else mode = Mode.SELECTION;
            int[] r = range();
            if (r != null) flash(r[0], r[1]);
            updateToolbar();
        });

        buildSwatches();

        et.setSelectionListener((s, e) -> {
            if (!editing && !restoring && (s != e || s != pendingAnchor)) clearPending();
            updateToolbar();
        });
        et.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                editing = true;
                if (restoring) return;
                long now = SystemClock.uptimeMillis();
                if (now - lastEditTime > 700) {
                    pushUndo(snap());
                    redo.clear();
                }
                lastEditTime = now;
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                insStart = start;
                insCount = count;
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!restoring && insCount > 0 && hasPending()) {
                    int a = Math.max(0, Math.min(insStart, s.length()));
                    int b = Math.max(a, Math.min(insStart + insCount, s.length()));
                    Fmt f = Fmt.read(s);
                    applyPendingTo(f, a, b);
                    f.write(s);
                }
                editing = false;
                pendingAnchor = et.getSelectionStart();
                updateCount();
                updateToolbar();
                if (listener != null) listener.onContentChanged();
            }
        });
        updateCount();
        updateToolbar();
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public RichEditText editText() {
        return et;
    }

    // ---------- Conteúdo ----------

    /** Texto atual com a formatação, sem marcas temporárias do teclado. */
    public SpannableStringBuilder content() {
        return SpanCodec.decode(SpanCodec.encode(et.getText()));
    }

    public boolean isEmpty() {
        return et.getText() == null || et.getText().toString().trim().isEmpty();
    }

    public void setContent(CharSequence cs, boolean keepHistory) {
        if (keepHistory) pushUndo(snap());
        else {
            undo.clear();
            redo.clear();
        }
        restoring = true;
        clearPending();
        et.setText(cs);
        et.setSelection(et.length());
        restoring = false;
        lastEditTime = 0;
        updateCount();
        updateToolbar();
    }

    public void append(CharSequence cs) {
        SpannableStringBuilder sb = content();
        int end = sb.length();
        while (end > 0 && Character.isWhitespace(sb.charAt(end - 1))) end--;
        sb.delete(end, sb.length());
        if (sb.length() > 0) sb.append(' ');
        sb.append(cs);
        setContent(sb, true);
    }

    public void clear(boolean keepHistory) {
        setContent("", keepHistory);
    }

    // ---------- Intervalo conforme o modo ----------

    private static boolean wordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '\'' || c == '’' || c == '-';
    }

    int[] range() {
        Editable e = et.getText();
        int len = e == null ? 0 : e.length();
        int s = et.getSelectionStart(), en = et.getSelectionEnd();
        if (s < 0 || en < 0) {
            s = len;
            en = len;
        }
        if (s > en) {
            int t = s;
            s = en;
            en = t;
        }
        switch (mode) {
            case ALL:
                return len == 0 ? null : new int[]{0, len};
            case WORD: {
                if (s != en) {
                    while (s > 0 && wordChar(e.charAt(s - 1))) s--;
                    while (en < len && wordChar(e.charAt(en))) en++;
                    return new int[]{s, en};
                }
                int a = s, b = s;
                while (a > 0 && wordChar(e.charAt(a - 1))) a--;
                while (b < len && wordChar(e.charAt(b))) b++;
                return a < b ? new int[]{a, b} : null;
            }
            case LETTER: {
                if (s != en) return new int[]{s, en};
                if (len == 0) return null;
                int p = s > 0 ? s - 1 : 0;
                if (Character.isWhitespace(e.charAt(p)) && s < len && !Character.isWhitespace(e.charAt(s))) p = s;
                return new int[]{p, p + 1};
            }
            default:
                return s == en ? null : new int[]{s, en};
        }
    }

    private int cursor() {
        int s = et.getSelectionStart();
        return s < 0 ? et.length() : s;
    }

    // ---------- Ações ----------

    private void prepare() {
        et.clearComposingText();
    }

    public void toggle(int attr, View from) {
        haptic(from);
        prepare();
        int[] r = range();
        Editable e = et.getText();
        if (r == null) {
            boolean cur = currentFlag(attr, Fmt.read(e));
            setPendingFlag(attr, !cur);
            Ui.pop(from);
            updateToolbar();
            return;
        }
        recordFormat();
        Fmt f = Fmt.read(e);
        boolean all = f.covered(attr, r[0], r[1]);
        f.setFlag(attr, r[0], r[1], !all);
        f.write(e);
        afterFormat(r, from);
    }

    public void setColor(int color, View from) {
        haptic(from);
        prepare();
        int[] r = range();
        Editable e = et.getText();
        if (r == null) {
            pendingFg = color;
            pendingAnchor = cursor();
            Ui.pop(from);
            updateToolbar();
            return;
        }
        recordFormat();
        Fmt f = Fmt.read(e);
        for (int i = r[0]; i < r[1]; i++) f.fg[i] = color;
        f.write(e);
        afterFormat(r, from);
    }

    public void setHighlight(int color, View from) {
        haptic(from);
        prepare();
        int[] r = range();
        Editable e = et.getText();
        if (r == null) {
            pendingBg = color;
            pendingAnchor = cursor();
            Ui.pop(from);
            updateToolbar();
            return;
        }
        recordFormat();
        Fmt f = Fmt.read(e);
        for (int i = r[0]; i < r[1]; i++) f.bg[i] = color;
        f.write(e);
        afterFormat(r, from);
    }

    public void setSize(float size, View from) {
        prepare();
        int[] r = range();
        Editable e = et.getText();
        if (r == null) {
            pendingSize = size;
            pendingAnchor = cursor();
            updateToolbar();
            return;
        }
        recordFormat();
        Fmt f = Fmt.read(e);
        for (int i = r[0]; i < r[1]; i++) f.sz[i] = size;
        f.write(e);
        afterFormat(r, from);
    }

    public void alternateColors(View from) {
        haptic(from);
        prepare();
        Editable e = et.getText();
        if (e == null || e.length() == 0) {
            Ui.pill(activity, "Escreva algo primeiro");
            return;
        }
        int[] r = range();
        if (r == null) r = new int[]{0, e.length()};
        recordFormat();
        Fmt f = Fmt.read(e);
        int k = 0;
        // Continua a sequência de cores a partir da cor da letra anterior, se ela fizer parte do ciclo.
        if (r[0] > 0) {
            int prev = f.fg[r[0] - 1];
            for (int i = 0; i < ALTERNATE.length; i++) if (ALTERNATE[i] == prev) k = i + 1;
        }
        for (int i = r[0]; i < r[1]; i++) {
            if (Character.isWhitespace(e.charAt(i))) continue;
            f.fg[i] = ALTERNATE[k++ % ALTERNATE.length];
        }
        f.write(e);
        afterFormat(r, from);
    }

    public void clearFormatting(View from) {
        haptic(from);
        prepare();
        clearPending();
        Editable e = et.getText();
        if (e == null || e.length() == 0) {
            updateToolbar();
            return;
        }
        int[] r = range();
        if (r == null) r = new int[]{0, e.length()};
        recordFormat();
        Fmt f = Fmt.read(e);
        for (int i = r[0]; i < r[1]; i++) {
            f.b[i] = f.it[i] = f.u[i] = f.x[i] = false;
            f.fg[i] = 0;
            f.bg[i] = 0;
            f.sz[i] = 1f;
        }
        f.write(e);
        afterFormat(r, from);
    }

    private void afterFormat(int[] r, View from) {
        if (from != null) Ui.pop(from);
        flash(r[0], r[1]);
        lastEditTime = 0;
        updateToolbar();
        updateUndoButtons();
        if (listener != null) listener.onContentChanged();
    }

    private void haptic(View v) {
        if (v != null) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    /** Pisca um fundo azul claro sobre o trecho afetado. */
    private void flash(int a, int b) {
        if (!Ui.animationsOn(activity) || b <= a) return;
        Editable e = et.getText();
        if (e == null || b > e.length()) return;
        for (FlashSpan old : e.getSpans(0, e.length(), FlashSpan.class)) e.removeSpan(old);
        FlashSpan span = new FlashSpan();
        e.setSpan(span, a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        ValueAnimator va = ValueAnimator.ofFloat(1f, 0f);
        va.setDuration(520);
        va.setStartDelay(60);
        va.addUpdateListener(an -> {
            span.alpha = (float) an.getAnimatedValue();
            et.invalidate();
        });
        va.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                Editable cur = et.getText();
                if (cur != null) cur.removeSpan(span);
            }
        });
        va.start();
    }

    // ---------- Pendentes ----------

    private boolean hasPending() {
        for (Boolean b : pending) if (b != null) return true;
        return pendingFg != null || pendingBg != null || pendingSize != null;
    }

    private void clearPending() {
        for (int i = 0; i < pending.length; i++) pending[i] = null;
        pendingFg = null;
        pendingBg = null;
        pendingSize = null;
    }

    private void setPendingFlag(int attr, boolean v) {
        pending[attr] = v;
        pendingAnchor = cursor();
    }

    private void applyPendingTo(Fmt f, int a, int b) {
        for (int i = a; i < b; i++) {
            if (pending[BOLD] != null) f.b[i] = pending[BOLD];
            if (pending[ITALIC] != null) f.it[i] = pending[ITALIC];
            if (pending[UNDER] != null) f.u[i] = pending[UNDER];
            if (pending[STRIKE] != null) f.x[i] = pending[STRIKE];
            if (pendingFg != null) f.fg[i] = pendingFg;
            if (pendingBg != null) f.bg[i] = pendingBg;
            if (pendingSize != null) f.sz[i] = pendingSize;
        }
    }

    /** Estado de um atributo no cursor (o que a próxima letra digitada vai ter). */
    private boolean currentFlag(int attr, Fmt f) {
        if (pending[attr] != null) return pending[attr];
        int c = cursor();
        return c > 0 && c <= f.n && f.flag(attr, c - 1);
    }

    // ---------- Desfazer / refazer ----------

    private Snap snap() {
        return new Snap(SpanCodec.encode(et.getText()), et.getSelectionStart(), et.getSelectionEnd());
    }

    private void pushUndo(Snap s) {
        if (!undo.isEmpty() && undo.peek().json.equals(s.json)) return;
        undo.push(s);
        while (undo.size() > 60) undo.removeLast();
        updateUndoButtons();
    }

    private void recordFormat() {
        pushUndo(snap());
        redo.clear();
    }

    public void undo() {
        if (undo.isEmpty()) return;
        Snap current = snap();
        Snap s = undo.pop();
        if (s.json.equals(current.json) && !undo.isEmpty()) s = undo.pop();
        redo.push(current);
        restore(s);
    }

    public void redo() {
        if (redo.isEmpty()) return;
        undo.push(snap());
        restore(redo.pop());
    }

    private void restore(Snap s) {
        restoring = true;
        clearPending();
        et.setText(SpanCodec.decode(s.json));
        int len = et.length();
        et.setSelection(Math.max(0, Math.min(len, s.s)), Math.max(0, Math.min(len, s.e)));
        restoring = false;
        lastEditTime = 0;
        updateCount();
        updateToolbar();
        updateUndoButtons();
        if (listener != null) listener.onContentChanged();
    }

    public void updateUndoButtons() {
        setEnabledLook(btnUndo, !undo.isEmpty());
        setEnabledLook(btnRedo, !redo.isEmpty());
    }

    private static void setEnabledLook(View v, boolean on) {
        v.setEnabled(on);
        v.animate().alpha(on ? 1f : 0.35f).setDuration(150).start();
    }

    // ---------- Barra de ferramentas ----------

    private void updateCount() {
        int n = et.length();
        charCount.setText(n == 0 ? "" : n == 1 ? "1 caractere" : n + " caracteres");
    }

    void updateToolbar() {
        Editable e = et.getText();
        Fmt f = Fmt.read(e);
        int[] r = range();
        boolean[] on = new boolean[4];
        Integer fg, bg;
        float size;
        if (r == null) {
            for (int a = 0; a < 4; a++) on[a] = currentFlag(a, f);
            int c = cursor();
            boolean has = c > 0 && c <= f.n;
            fg = pendingFg != null ? pendingFg : has ? f.fg[c - 1] : 0;
            bg = pendingBg != null ? pendingBg : has ? f.bg[c - 1] : 0;
            size = pendingSize != null ? pendingSize : has ? f.sz[c - 1] : 1f;
        } else {
            for (int a = 0; a < 4; a++) on[a] = f.covered(a, r[0], r[1]);
            fg = f.uniformFg(r[0], r[1]);
            bg = f.uniformBg(r[0], r[1]);
            Float s = f.uniformSize(r[0], r[1]);
            size = s == null ? -1f : s;
        }
        setActive(btnBold, on[BOLD]);
        setActive(btnItalic, on[ITALIC]);
        setActive(btnUnderline, on[UNDER]);
        setActive(btnStrike, on[STRIKE]);
        setActive(btnSize, size > 0 && Math.abs(size - 1f) > 0.01f);

        boolean matched = false;
        for (int i = 0; i < colorViews.size(); i++) {
            boolean sel = fg != null && TEXT_COLORS[i] == fg;
            matched |= sel;
            setSwatch(colorViews.get(i), sel);
        }
        if (customColorView != null) {
            setSwatch(customColorView, fg != null && !matched);
        }
        for (int i = 0; i < highlightViews.size(); i++) {
            setSwatch(highlightViews.get(i), bg != null && HIGHLIGHTS[i] == bg);
        }
    }

    private void setActive(MaterialButton b, boolean on) {
        Object tag = b.getTag(R.id.tag_anim);
        if (tag instanceof Boolean && (Boolean) tag == on) return;
        b.setTag(R.id.tag_anim, on);
        int bgc = Ui.color(activity, on ? R.color.blue_tint : R.color.chip);
        int fgc = Ui.color(activity, on ? R.color.blue : R.color.ink);
        b.setBackgroundTintList(ColorStateList.valueOf(bgc));
        b.setTextColor(fgc);
        b.setIconTint(ColorStateList.valueOf(fgc));
        b.setStrokeColor(ColorStateList.valueOf(on ? Ui.color(activity, R.color.blue_border) : 0));
        b.setStrokeWidth(on ? Ui.dp(activity, 1) : 0);
        b.setSelected(on);
        androidx.core.view.ViewCompat.setStateDescription(b, on ? "ativado" : "desativado");
    }

    private void setSwatch(View v, boolean sel) {
        SwatchDrawable d = (SwatchDrawable) v.getBackground();
        if (d.isSelectedState() == sel) return;
        d.setSelectedState(sel);
        v.setSelected(sel);
        if (Ui.animationsOn(activity)) {
            ValueAnimator va = ValueAnimator.ofFloat(sel ? 0f : 1f, sel ? 1f : 0f);
            va.setDuration(180);
            va.addUpdateListener(an -> d.setSelectionProgress((float) an.getAnimatedValue()));
            va.start();
        }
    }

    private void buildSwatches() {
        float density = activity.getResources().getDisplayMetrics().density;
        for (int i = 0; i < TEXT_COLORS.length; i++) {
            int c = TEXT_COLORS[i];
            View v = swatch(c == 0 ? new SwatchDrawable(SwatchDrawable.KIND_COLOR, Ui.color(activity, R.color.ink), density)
                    : new SwatchDrawable(SwatchDrawable.KIND_COLOR, c, density), TEXT_COLOR_NAMES[i]);
            v.setOnClickListener(x -> setColor(c, x));
            colorRow.addView(v);
            colorViews.add(v);
        }
        customColorView = swatch(new SwatchDrawable(SwatchDrawable.KIND_CUSTOM, 0, density), "Mais cores");
        customColorView.setOnClickListener(this::showCustomColors);
        colorRow.addView(customColorView);

        for (int i = 0; i < HIGHLIGHTS.length; i++) {
            int c = HIGHLIGHTS[i];
            View v = swatch(new SwatchDrawable(c == 0 ? SwatchDrawable.KIND_NONE : SwatchDrawable.KIND_COLOR, c, density), HIGHLIGHT_NAMES[i]);
            v.setOnClickListener(x -> setHighlight(c, x));
            highlightRow.addView(v);
            highlightViews.add(v);
        }
    }

    private View swatch(SwatchDrawable d, String label) {
        View v = new View(activity);
        int size = Ui.dp(activity, 36);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMarginEnd(Ui.dp(activity, 8));
        v.setLayoutParams(lp);
        v.setBackground(d);
        v.setContentDescription(label);
        v.setClickable(true);
        v.setFocusable(true);
        v.setStateListAnimator(android.animation.AnimatorInflater.loadStateListAnimator(activity, R.animator.press_scale));
        return v;
    }

    private void showCustomColors(View anchor) {
        haptic(anchor);
        GridLayout grid = new GridLayout(activity);
        grid.setColumnCount(5);
        int pad = Ui.dp(activity, 20);
        grid.setPadding(pad, Ui.dp(activity, 8), pad, 0);
        float density = activity.getResources().getDisplayMetrics().density;
        AlertDialog[] dlg = new AlertDialog[1];
        for (int c : CUSTOM) {
            View v = new View(activity);
            int size = Ui.dp(activity, 44);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = size;
            lp.height = size;
            int m = Ui.dp(activity, 5);
            lp.setMargins(m, m, m, m);
            v.setLayoutParams(lp);
            SwatchDrawable d = new SwatchDrawable(SwatchDrawable.KIND_COLOR, c, density);
            d.setSelectedState(c == lastCustomColor);
            v.setBackground(d);
            v.setContentDescription(String.format("Cor #%06X", c & 0xFFFFFF));
            v.setClickable(true);
            v.setStateListAnimator(android.animation.AnimatorInflater.loadStateListAnimator(activity, R.animator.press_scale));
            v.setOnClickListener(x -> {
                lastCustomColor = c;
                if (dlg[0] != null) dlg[0].dismiss();
                setColor(c, customColorView);
            });
            grid.addView(v);
        }
        LinearLayout wrap = new LinearLayout(activity);
        wrap.setGravity(Gravity.CENTER_HORIZONTAL);
        wrap.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dlg[0] = new MaterialAlertDialogBuilder(activity)
                .setTitle("Mais cores")
                .setView(wrap)
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void showSizeMenu(View anchor) {
        haptic(anchor);
        Fmt f = Fmt.read(et.getText());
        int[] r = range();
        Float cur;
        if (r == null) {
            int c = cursor();
            cur = pendingSize != null ? pendingSize : c > 0 && c <= f.n ? f.sz[c - 1] : 1f;
        } else {
            cur = f.uniformSize(r[0], r[1]);
        }
        PopupMenu pm = new PopupMenu(activity, anchor);
        for (int i = 0; i < SIZES.length; i++) {
            pm.getMenu().add(1, i, i, SIZE_NAMES[i]).setCheckable(true)
                    .setChecked(cur != null && Math.abs(cur - SIZES[i]) < 0.01f);
        }
        pm.getMenu().setGroupCheckable(1, true, true);
        pm.setOnMenuItemClickListener(item -> {
            setSize(SIZES[item.getItemId()], anchor);
            return true;
        });
        pm.show();
    }

    private CharSequence alternateLabel() {
        SpannableStringBuilder sb = new SpannableStringBuilder("Alternar ");
        String w = "cores";
        for (int i = 0; i < w.length(); i++) {
            int st = sb.length();
            sb.append(w.charAt(i));
            sb.setSpan(new ForegroundColorSpan(ALTERNATE[i % ALTERNATE.length]), st, st + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        sb.append(" letra a letra");
        return sb;
    }

    // ---------- Formatação por letra ----------

    /** Formatação de cada letra; é lida dos estilos do texto e escrita de volta em blocos contínuos. */
    static final class Fmt {
        final int n;
        final boolean[] b, it, u, x;
        final int[] fg, bg;
        final float[] sz;

        Fmt(int n) {
            this.n = n;
            b = new boolean[n];
            it = new boolean[n];
            u = new boolean[n];
            x = new boolean[n];
            fg = new int[n];
            bg = new int[n];
            sz = new float[n];
            java.util.Arrays.fill(sz, 1f);
        }

        static boolean ours(Spanned s, Object span) {
            if ((s.getSpanFlags(span) & Spanned.SPAN_COMPOSING) != 0) return false;
            Class<?> c = span.getClass();
            return c == StyleSpan.class || c == UnderlineSpan.class || c == StrikethroughSpan.class
                    || c == ForegroundColorSpan.class || c == BackgroundColorSpan.class || c == RelativeSizeSpan.class;
        }

        static Fmt read(Spanned s) {
            int n = s == null ? 0 : s.length();
            Fmt f = new Fmt(n);
            if (n == 0) return f;
            for (Object span : s.getSpans(0, n, Object.class)) {
                if (!ours(s, span)) continue;
                int a = Math.max(0, s.getSpanStart(span)), e = Math.min(n, s.getSpanEnd(span));
                for (int i = a; i < e; i++) {
                    if (span instanceof StyleSpan) {
                        int st = ((StyleSpan) span).getStyle();
                        if ((st & Typeface.BOLD) != 0) f.b[i] = true;
                        if ((st & Typeface.ITALIC) != 0) f.it[i] = true;
                    } else if (span.getClass() == UnderlineSpan.class) {
                        f.u[i] = true;
                    } else if (span instanceof StrikethroughSpan) {
                        f.x[i] = true;
                    } else if (span instanceof ForegroundColorSpan) {
                        f.fg[i] = ((ForegroundColorSpan) span).getForegroundColor();
                    } else if (span instanceof BackgroundColorSpan) {
                        f.bg[i] = ((BackgroundColorSpan) span).getBackgroundColor();
                    } else if (span instanceof RelativeSizeSpan) {
                        f.sz[i] = ((RelativeSizeSpan) span).getSizeChange();
                    }
                }
            }
            return f;
        }

        void write(Editable s) {
            for (Object span : s.getSpans(0, s.length(), Object.class)) {
                if (ours(s, span)) s.removeSpan(span);
            }
            int len = Math.min(n, s.length());
            runsBool(s, b, len, () -> new StyleSpan(Typeface.BOLD));
            runsBool(s, it, len, () -> new StyleSpan(Typeface.ITALIC));
            runsBool(s, u, len, UnderlineSpan::new);
            runsBool(s, x, len, StrikethroughSpan::new);
            int i = 0;
            while (i < len) {
                int j = i;
                while (j < len && fg[j] == fg[i]) j++;
                if (fg[i] != 0) s.setSpan(new ForegroundColorSpan(fg[i]), i, j, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
                i = j;
            }
            i = 0;
            while (i < len) {
                int j = i;
                while (j < len && bg[j] == bg[i]) j++;
                if (bg[i] != 0) s.setSpan(new BackgroundColorSpan(bg[i]), i, j, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
                i = j;
            }
            i = 0;
            while (i < len) {
                int j = i;
                while (j < len && sz[j] == sz[i]) j++;
                if (Math.abs(sz[i] - 1f) > 0.001f) s.setSpan(new RelativeSizeSpan(sz[i]), i, j, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
                i = j;
            }
        }

        interface Maker {
            Object make();
        }

        private static void runsBool(Editable s, boolean[] arr, int len, Maker m) {
            int i = 0;
            while (i < len) {
                if (!arr[i]) {
                    i++;
                    continue;
                }
                int j = i;
                while (j < len && arr[j]) j++;
                s.setSpan(m.make(), i, j, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
                i = j;
            }
        }

        boolean flag(int attr, int i) {
            switch (attr) {
                case BOLD:
                    return b[i];
                case ITALIC:
                    return it[i];
                case UNDER:
                    return u[i];
                default:
                    return x[i];
            }
        }

        void setFlag(int attr, int a, int e, boolean v) {
            boolean[] arr = attr == BOLD ? b : attr == ITALIC ? it : attr == UNDER ? u : x;
            for (int i = Math.max(0, a); i < Math.min(n, e); i++) arr[i] = v;
        }

        /** Verdadeiro se todas as letras (ignorando espaços) do trecho já têm o atributo. */
        boolean covered(int attr, int a, int e) {
            boolean any = false;
            for (int i = Math.max(0, a); i < Math.min(n, e); i++) {
                any = true;
                if (!flag(attr, i)) return false;
            }
            return any;
        }

        Integer uniformFg(int a, int e) {
            Integer v = null;
            for (int i = a; i < Math.min(n, e); i++) {
                if (v == null) v = fg[i];
                else if (v != fg[i]) return null;
            }
            return v;
        }

        Integer uniformBg(int a, int e) {
            Integer v = null;
            for (int i = a; i < Math.min(n, e); i++) {
                if (v == null) v = bg[i];
                else if (v != bg[i]) return null;
            }
            return v;
        }

        Float uniformSize(int a, int e) {
            Float v = null;
            for (int i = a; i < Math.min(n, e); i++) {
                if (v == null) v = sz[i];
                else if (Math.abs(v - sz[i]) > 0.001f) return null;
            }
            return v;
        }
    }
}
