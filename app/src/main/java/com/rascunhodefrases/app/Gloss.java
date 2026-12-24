package com.rascunhodefrases.app;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Tradução embaixo de cada parte da frase (no azul do app, com as expressões em laranja), o meaning
 * em itálico e as contas do consumo do ChatGPT. As mesmas regras do app de computador
 * (desktop/renderer/lib/gloss.mjs).
 */
public final class Gloss {
    private Gloss() {
    }

    /**
     * Um pedaço da frase [start, end) com a tradução embaixo; l = ao pé da letra; i = qual bloco é,
     * contando só os blocos.
     */
    public static final class Part {
        public final int start, end, i;
        public final String p, l;
        public final boolean x;

        Part(int start, int end, String p, boolean x, String l, int i) {
            this.start = start;
            this.end = end;
            this.p = p;
            this.x = x;
            this.l = l;
            this.i = i;
        }
    }

    // Aspas e traços que o ChatGPT às vezes troca: contam como iguais
    private static char same(char c) {
        switch (c) {
            case '’':
            case '‘':
            case '`':
            case '´':
                return '\'';
            case '“':
            case '”':
            case '„':
                return '"';
            case '–':
            case '—':
                return '-';
            case '…':
                return '.';
            default:
                return c;
        }
    }

    /** Texto comparável: minúsculas, aspas iguais e espaços juntos; at[i] diz de onde veio cada letra. */
    private static final class Folded {
        final String out;
        final int[] at;

        Folded(String s) {
            StringBuilder o = new StringBuilder();
            int[] a = new int[s.length() + 1];
            int n = 0;
            boolean space = false;
            for (int i = 0; i < s.length(); i++) {
                char ch = s.charAt(i);
                if (AiPrompts.isSpace(ch)) {
                    if (!space && o.length() > 0) {
                        o.append(' ');
                        a[n++] = i;
                    }
                    space = true;
                    continue;
                }
                space = false;
                o.append(Character.toLowerCase(same(ch)));
                a[n++] = i;
            }
            if (o.length() > 0 && o.charAt(o.length() - 1) == ' ') {
                o.setLength(o.length() - 1);
                n--;
            }
            out = o.toString();
            at = a;
        }
    }

    private static boolean hasWord(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isLetterOrDigit(s.charAt(i))) return true;
        return false;
    }

    /**
     * Onde cada parte traduzida fica no texto da frase, cobrindo a frase inteira na ordem. Null se o
     * inglês das partes não bater com a frase (aí a tradução vai inteira embaixo).
     */
    public static List<Part> align(String text, List<Gpt.Chunk> chunks) {
        if (text == null || text.isEmpty() || chunks == null || chunks.isEmpty()) return null;
        Folded f = new Folded(text);
        List<int[]> at = new ArrayList<>();
        List<String> ps = new ArrayList<>();
        List<Boolean> xs = new ArrayList<>();
        List<String> ls = new ArrayList<>();
        int cur = 0, bi = -1;
        for (Gpt.Chunk c : chunks) {
            // A tradução da frase inteira não fica embaixo de nenhuma palavra
            if (c.whole) continue;
            bi++;
            String e = new Folded(c.e.replace("**", "")).out;
            if (e.isEmpty()) {
                // Parte sem inglês: a tradução vai junto da parte anterior
                if (!ps.isEmpty() && !c.p.isEmpty()) ps.set(ps.size() - 1, ps.get(ps.size() - 1) + " " + c.p);
                continue;
            }
            int k = f.out.indexOf(e, cur);
            if (k < 0) return null;
            // Pulou palavras da frase: não serve
            if (hasWord(f.out.substring(cur, k))) return null;
            at.add(new int[]{k, bi});
            ps.add(c.p);
            xs.add(c.x);
            ls.add(c.l);
            cur = k + e.length();
        }
        if (at.isEmpty() || hasWord(f.out.substring(cur))) return null;
        List<Part> out = new ArrayList<>();
        for (int i = 0; i < at.size(); i++) {
            int start = i == 0 ? 0 : f.at[at.get(i)[0]];
            int end = i + 1 < at.size() ? f.at[at.get(i + 1)[0]] : text.length();
            out.add(new Part(start, end, ps.get(i), xs.get(i), ls.get(i), at.get(i)[1]));
        }
        return out;
    }

    /** A tradução natural da frase inteira, guardada junto das palavras ("" nas traduções antigas). */
    public static String wholeTranslation(List<Gpt.Chunk> chunks) {
        if (chunks != null) for (Gpt.Chunk c : chunks) if (c.whole) return c.p.trim();
        return "";
    }

    /**
     * A frase natural, embaixo de todos os blocos. Só aparece quando diz algo diferente do que já está
     * embaixo dos blocos (a mesma tradução duas vezes não ajuda).
     */
    public static String wholeLine(List<Gpt.Chunk> chunks) {
        String whole = wholeTranslation(chunks);
        if (whole.isEmpty()) return "";
        StringBuilder joined = new StringBuilder();
        for (Gpt.Chunk c : chunks) if (!c.whole) joined.append(c.p).append(' ');
        return Gpt.lettersOnly(joined.toString()).equals(Gpt.lettersOnly(whole)) ? "" : whole;
    }

    /** "Como entender" as partes difíceis: o título e cada parte em negrito com a explicação, em itálico. */
    public static CharSequence notesText(List<Gpt.Note> nt) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (nt == null || nt.isEmpty()) return sb;
        sb.append("COMO ENTENDER");
        sb.setSpan(new StyleSpan(Typeface.BOLD), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new android.text.style.RelativeSizeSpan(0.82f), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int body = sb.length() + 1;
        for (Gpt.Note n : nt) {
            sb.append('\n');
            int a = sb.length();
            sb.append(n.w);
            sb.setSpan(new StyleSpan(Typeface.BOLD), a, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(": ").append(n.d);
        }
        sb.setSpan(new StyleSpan(Typeface.ITALIC), body, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    private static final java.util.regex.Pattern ROLE = java.util.regex.Pattern.compile("^\\([^()]+\\)[\\s.,!?;:…\"'”’]*$");

    /** "(pergunta)", "(passado)": a palavra não tem tradução e o português diz o papel dela. */
    public static boolean isRole(String p) {
        return p != null && ROLE.matcher(p.trim()).matches();
    }

    /** "—": o português não diz este bloco (como o "does" que abre uma pergunta). Sem letra nenhuma, também. */
    public static boolean isDash(String p) {
        return Gpt.lettersOnly(p).isEmpty();
    }

    private static final java.util.regex.Pattern WORD = java.util.regex.Pattern.compile("[\\p{L}\\p{N}]+(?:['’][\\p{L}\\p{N}]+)*");
    private static final java.util.regex.Pattern PIECE_SEP = java.util.regex.Pattern.compile("\\s*(?:…|\\.\\.\\.)\\s*");

    /**
     * As palavras de um texto: {a, b} de cada uma (onde fica no texto) e, em ws, a palavra em minúsculas.
     * O hífen separa ("vê-las" = "vê" e "las": o "them" de "see them" é o "-las").
     */
    private static List<int[]> words(String s, List<String> ws) {
        List<int[]> out = new ArrayList<>();
        java.util.regex.Matcher m = WORD.matcher(s == null ? "" : s);
        while (m.find()) {
            out.add(new int[]{m.start(), m.end()});
            ws.add(java.text.Normalizer.normalize(m.group(), java.text.Normalizer.Form.NFC).toLowerCase(Locale.ROOT).replace('’', '\''));
        }
        return out;
    }

    /** Os pedaços da frase natural que um bloco traz: "Acho … não" são dois. */
    public static List<String> pieceTexts(String p) {
        List<String> out = new ArrayList<>();
        for (String x : PIECE_SEP.split(p == null ? "" : p, -1)) {
            String t = x.trim();
            if (!Gpt.lettersOnly(t).isEmpty()) out.add(t);
        }
        return out;
    }

    /** Onde o português de um bloco fica na frase natural: cada pedaço {a, b, posição}. */
    public static final class BlockPlace {
        public final boolean dash;
        boolean found = true;
        public final List<int[]> spans = new ArrayList<>();

        BlockPlace(boolean dash) {
            this.dash = dash;
        }

        public boolean found() {
            return found;
        }
    }

    /**
     * Onde o português de cada bloco fica na frase natural t. all = todo bloco que tem português achou o
     * seu pedaço; reordered = o português põe os pedaços em outra ordem que o inglês.
     */
    public static final class Placed {
        public final String t;
        public final boolean all, reordered;
        public final List<BlockPlace> blocks;

        Placed(String t, boolean all, boolean reordered, List<BlockPlace> blocks) {
            this.t = t;
            this.all = all;
            this.reordered = reordered;
            this.blocks = blocks;
        }
    }

    /** As mesmas regras de placePieces do app de computador (gloss.mjs). Null sem frase natural. */
    public static Placed placePieces(List<Gpt.Chunk> chunks) {
        String t = wholeTranslation(chunks);
        List<Gpt.Chunk> blocks = new ArrayList<>();
        if (chunks != null) for (Gpt.Chunk c : chunks) if (!c.whole) blocks.add(c);
        if (t.isEmpty() || blocks.isEmpty()) return null;
        List<String> tw = new ArrayList<>();
        List<int[]> T = words(t, tw);
        boolean[] taken = new boolean[T.size()];
        List<BlockPlace> res = new ArrayList<>();
        // {bloco, pedaço}, com as palavras de cada pedaço
        List<int[]> todo = new ArrayList<>();
        List<List<String>> todoWords = new ArrayList<>();
        for (int bi = 0; bi < blocks.size(); bi++) {
            String p = blocks.get(bi).p;
            BlockPlace r = new BlockPlace(isDash(p) || isRole(p));
            res.add(r);
            if (r.dash) continue;
            List<String> ps = pieceTexts(p);
            for (int pi = 0; pi < ps.size(); pi++) {
                List<String> w = new ArrayList<>();
                words(ps.get(pi), w);
                todo.add(new int[]{bi, pi, todoWords.size()});
                todoWords.add(w);
            }
        }
        // Os pedaços maiores primeiro: um pedaço curto ("que") não fica com palavras de um maior. Entre dois
        // lugares possíveis, o mais perto de onde o bloco está no inglês.
        todo.sort((x, y) -> {
            int d = todoWords.get(y[2]).size() - todoWords.get(x[2]).size();
            if (d != 0) return d;
            return x[0] != y[0] ? x[0] - y[0] : x[1] - y[1];
        });
        // {bloco, pedaço, primeira palavra, a, b}
        List<int[]> spans = new ArrayList<>();
        for (int[] q : todo) {
            List<String> w = todoWords.get(q[2]);
            double want = ((q[0] + 0.5) / blocks.size()) * T.size() - w.size() / 2.0;
            int best = -1;
            for (int k = 0; k + w.size() <= T.size(); k++) {
                boolean ok = true;
                for (int j = 0; ok && j < w.size(); j++) ok = !taken[k + j] && tw.get(k + j).equals(w.get(j));
                if (ok && (best < 0 || Math.abs(k - want) < Math.abs(best - want))) best = k;
            }
            if (best < 0) {
                res.get(q[0]).found = false;
                continue;
            }
            for (int j = 0; j < w.size(); j++) taken[best + j] = true;
            spans.add(new int[]{q[0], q[1], best, T.get(best)[0], T.get(best + w.size() - 1)[1]});
        }
        boolean all = true;
        for (BlockPlace r : res) if (!r.dash && !r.found) all = false;
        // Na ordem dos blocos (e dos pedaços de cada bloco), só dos blocos que acharam tudo
        List<int[]> kept = new ArrayList<>();
        for (int[] x : spans) if (res.get(x[0]).found) kept.add(x);
        kept.sort((x, y) -> x[0] != y[0] ? x[0] - y[0] : x[1] - y[1]);
        List<int[]> byPos = new ArrayList<>(kept);
        byPos.sort((x, y) -> x[2] - y[2]);
        java.util.Map<int[], Integer> rank = new java.util.IdentityHashMap<>();
        for (int i = 0; i < byPos.size(); i++) rank.put(byPos.get(i), i + 1);
        boolean reordered = false;
        for (int i = 0; i < kept.size(); i++) {
            int[] x = kept.get(i);
            int r = rank.get(x);
            if (i > 0 && r < rank.get(kept.get(i - 1))) reordered = true;
            res.get(x[0]).spans.add(new int[]{x[3], x[4], r});
        }
        return new Placed(t, all, reordered, res);
    }

    /** A posição de um pedaço na frase em português: ① a ⑳, depois (21), (22)... */
    public static String rankMark(int n) {
        return n >= 1 && n <= 20 ? new String(Character.toChars(0x245f + n)) : "(" + n + ")";
    }

    /** A tradução inteira numa linha (quando as partes não se alinham com a frase). */
    public static String fullTranslation(List<Gpt.Chunk> chunks) {
        String whole = wholeTranslation(chunks);
        if (!whole.isEmpty()) return whole;
        StringBuilder sb = new StringBuilder();
        if (chunks == null) return "";
        for (Gpt.Chunk c : chunks) {
            if (c.whole) continue;
            String p = c.p.trim();
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(p);
        }
        return sb.toString();
    }

    /** Meaning: a expressão em laranja e negrito, a explicação e o exemplo, tudo em itálico. */
    public static CharSequence meaningText(Context c, List<Gpt.Meaning> mn) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (mn == null) return sb;
        int orange = Ui.color(c, R.color.orange);
        for (Gpt.Meaning m : mn) {
            if (sb.length() > 0) sb.append('\n');
            int a = sb.length();
            sb.append(m.w);
            sb.setSpan(new ForegroundColorSpan(orange), a, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new StyleSpan(Typeface.BOLD_ITALIC), a, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(": ").append(m.d);
            if (!m.ex.isEmpty()) sb.append(" Example: “").append(m.ex).append("”");
        }
        sb.setSpan(new StyleSpan(Typeface.ITALIC), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    /** Selecionador de contexto: o que fazer com a parte selecionada (início e fim no texto da frase). */
    public interface Selection {
        void understand(int start, int end);

        void menu();
    }

    /**
     * Deixa o texto selecionável, com "Entender significado" no menu da seleção. base = onde este
     * texto começa na frase; limit = até onde vai o inglês (depois pode vir a tradução inteira).
     */
    public static void selectable(TextView tv, int base, int limit, Selection sel) {
        tv.setTextIsSelectable(true);
        tv.setCustomSelectionActionModeCallback(new android.view.ActionMode.Callback() {
            @Override
            public boolean onCreateActionMode(android.view.ActionMode mode, android.view.Menu m) {
                m.add(android.view.Menu.NONE, R.id.action_understand, 0, "Entender significado")
                        .setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS);
                m.add(android.view.Menu.NONE, R.id.action_phrase_menu, 300, "Opções da frase");
                return true;
            }

            @Override
            public boolean onPrepareActionMode(android.view.ActionMode mode, android.view.Menu m) {
                return false;
            }

            @Override
            public boolean onActionItemClicked(android.view.ActionMode mode, android.view.MenuItem item) {
                int s = Math.min(tv.getSelectionStart(), tv.getSelectionEnd());
                int e = Math.max(tv.getSelectionStart(), tv.getSelectionEnd());
                if (item.getItemId() == R.id.action_understand) {
                    mode.finish();
                    sel.understand(base + Math.min(s, limit), base + Math.min(e, limit));
                    return true;
                }
                if (item.getItemId() == R.id.action_phrase_menu) {
                    mode.finish();
                    sel.menu();
                    return true;
                }
                return false;
            }

            @Override
            public void onDestroyActionMode(android.view.ActionMode mode) {
            }
        });
    }

    /** Volta ao normal: o texto não é selecionável e o toque vai para o cartão. */
    public static void notSelectable(TextView tv) {
        tv.setCustomSelectionActionModeCallback(null);
        tv.setOnClickListener(null);
        tv.setTextIsSelectable(false);
        tv.setClickable(false);
        tv.setLongClickable(false);
        tv.setFocusable(false);
    }

    /** A frase (com a formatação) e, na linha de baixo, a tradução inteira no azul do app. */
    public static CharSequence withFullTranslation(Context c, CharSequence rich, List<Gpt.Chunk> chunks) {
        String all = fullTranslation(chunks);
        if (all.isEmpty()) return rich;
        SpannableStringBuilder sb = new SpannableStringBuilder(rich).append('\n');
        int a = sb.length();
        sb.append(all);
        sb.setSpan(new ForegroundColorSpan(Ui.color(c, R.color.translation)), a, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new android.text.style.RelativeSizeSpan(0.85f), a, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    /** O azul do app bem clarinho: o fundo do bloco destacado e do pedaço dele na frase natural. */
    static int markColor(Context c) {
        return (Ui.color(c, R.color.translation) & 0x00FFFFFF) | 0x2E000000;
    }

    /** Os pedaços com a posição de cada um na frase em português: "Acho ① … não ③". */
    static CharSequence withRanks(List<String> pieces, BlockPlace at) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (int k = 0; k < pieces.size(); k++) {
            if (k > 0) sb.append(" … ");
            sb.append(pieces.get(k));
            int a = sb.length();
            sb.append(rankMark(at.spans.get(k)[2]));
            sb.setSpan(new android.text.style.RelativeSizeSpan(0.92f), a, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    /**
     * A frase natural com o pedaço de um bloco destacado (block = -1: sem destaque). Só quando a frase é a
     * mesma em que os pedaços foram localizados.
     */
    public static CharSequence wholeText(Context c, String whole, Placed placed, int block) {
        if (placed == null || block < 0 || block >= placed.blocks.size() || !whole.equals(placed.t)) return whole;
        SpannableStringBuilder sb = new SpannableStringBuilder(whole);
        for (int[] x : placed.blocks.get(block).spans) {
            sb.setSpan(new android.text.style.BackgroundColorSpan(markColor(c)), x[0], x[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    /** "Entender significado": um rótulo e o valor em negrito ("Tradução: ir embora"). */
    public static CharSequence labelled(String label, String value) {
        SpannableStringBuilder sb = new SpannableStringBuilder(label);
        int a = sb.length();
        sb.append(value);
        sb.setSpan(new StyleSpan(Typeface.BOLD_ITALIC), a, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    /** Identificador de expressões: o texto sublinhado (mantendo a formatação que já tinha). */
    static CharSequence underlined(CharSequence t) {
        SpannableStringBuilder sb = new SpannableStringBuilder(t);
        sb.setSpan(new android.text.style.UnderlineSpan(), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    /**
     * As partes lado a lado, quebrando a linha quando não cabem: cada uma com o inglês em cima e o
     * português embaixo, alinhados à esquerda.
     */
    public static final class FlowView extends ViewGroup {
        private final int gapX, gapY;

        public FlowView(Context c) {
            this(c, null);
        }

        public FlowView(Context c, AttributeSet attrs) {
            super(c, attrs);
            gapX = Ui.dp(c, 7);
            gapY = Ui.dp(c, 8);
        }

        /** Toque num bloco: qual bloco é (para destacar o pedaço dele na frase natural). */
        public interface BlockTap {
            void onBlock(int block);
        }

        /** Os blocos mostrados e qual bloco cada um é (para o destaque). */
        private final List<View> cols = new ArrayList<>();
        private final List<Integer> colBlock = new ArrayList<>();

        /** Mostra a frase (já com a formatação) dividida nas partes traduzidas. */
        public void show(CharSequence rich, List<Part> parts) {
            show(rich, parts, null, null, null, null, false, null);
        }

        /**
         * Com placed (onde o português de cada bloco fica na frase natural), cada pedaço ganha a posição dele
         * na frase em português quando a ordem muda. Com sel (Selecionador de contexto), o inglês de cada
         * parte pode ser selecionado. O toque simples vai para onBlock (destacar o bloco) e depois para tap
         * (copiar a frase); o toque longo, para longTap. Com expr (Identificador de expressões), as
         * expressões ficam sublinhadas em cima (inglês) e embaixo (português).
         */
        public void show(CharSequence rich, List<Part> parts, Placed placed, Selection sel, View.OnClickListener tap,
                         View.OnLongClickListener longTap, boolean expr, BlockTap onBlock) {
            removeAllViews();
            cols.clear();
            colBlock.clear();
            Context c = getContext();
            int blue = Ui.color(c, R.color.translation), orange = Ui.color(c, R.color.orange), ink = Ui.color(c, R.color.ink), gray = Ui.color(c, R.color.note);
            boolean numbers = placed != null && placed.all && placed.reordered;
            for (Part s : parts) {
                int a = s.start, b = s.end;
                while (a < b && AiPrompts.isSpace(rich.charAt(a))) a++;
                while (b > a && AiPrompts.isSpace(rich.charAt(b - 1))) b--;
                if (a == b) continue;
                LinearLayout col = new LinearLayout(c);
                col.setOrientation(LinearLayout.VERTICAL);
                TextView en = new TextView(c);
                boolean underline = expr && s.x;
                en.setText(underline ? underlined(rich.subSequence(a, b)) : rich.subSequence(a, b));
                en.setTextColor(ink);
                en.setTextSize(16);
                en.setLineSpacing(0, 1.05f);
                final int block = s.i;
                View.OnClickListener blockTap = onBlock == null ? tap : v -> {
                    onBlock.onBlock(block);
                    if (tap != null) tap.onClick(v);
                };
                if (sel != null) {
                    selectable(en, a, b - a, sel);
                    en.setOnClickListener(blockTap);
                }
                TextView pt = new TextView(c);
                String p = s.p.trim();
                // Phrasal verbs, idioms e outras expressões em laranja; o resto no azul do app; o papel de
                // uma palavra sem tradução, como "(pergunta)", em cinza e itálico; "—" (o português não diz
                // este bloco) em cinza
                boolean role = !s.x && isRole(p);
                boolean dash = !role && isDash(p);
                pt.setTextColor(role || dash ? gray : s.x ? orange : blue);
                pt.setTextSize(13);
                Typeface face = androidx.core.content.res.ResourcesCompat.getFont(c, s.x && !dash ? R.font.inter_bold : R.font.inter_medium);
                pt.setTypeface(face);
                if (role) {
                    // Itálico pelo span (o Android inclina a letra, já que a fonte não tem a versão itálica)
                    SpannableStringBuilder it = new SpannableStringBuilder(p);
                    it.setSpan(new StyleSpan(Typeface.ITALIC), 0, it.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    pt.setText(it);
                } else if (dash) {
                    pt.setText("—");
                } else {
                    BlockPlace at = numbers && s.i >= 0 && s.i < placed.blocks.size() ? placed.blocks.get(s.i) : null;
                    List<String> ps = pieceTexts(p);
                    pt.setText(at != null && at.spans.size() == ps.size() ? withRanks(ps, at) : p.isEmpty() ? " " : p);
                }
                if (underline) pt.setText(underlined(pt.getText()));
                pt.setPadding(0, Ui.dp(c, 1), 0, 0);
                col.addView(en);
                col.addView(pt);
                // Nas expressões, a tradução ao pé da letra numa linha cinza pequena
                String l = s.l == null ? "" : s.l.trim();
                if (s.x && !l.isEmpty() && !Gpt.lettersOnly(l).equals(Gpt.lettersOnly(p))) {
                    TextView lit = new TextView(c);
                    SpannableStringBuilder lt = new SpannableStringBuilder("ao pé da letra: " + l);
                    lt.setSpan(new StyleSpan(Typeface.ITALIC), 0, lt.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    lit.setText(lt);
                    lit.setTextColor(gray);
                    lit.setTextSize(11.5f);
                    lit.setTag("literal");
                    col.addView(lit);
                }
                if (onBlock != null) {
                    col.setOnClickListener(blockTap);
                    if (longTap != null) col.setOnLongClickListener(longTap);
                }
                addView(col);
                cols.add(col);
                colBlock.add(s.i);
            }
        }

        /** Destaca o bloco (fundo azul-claro); -1 tira o destaque. */
        public void highlight(int block) {
            for (int i = 0; i < cols.size(); i++) {
                View col = cols.get(i);
                if (colBlock.get(i) == block && block >= 0) {
                    android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
                    bg.setColor(markColor(getContext()));
                    bg.setCornerRadius(Ui.dp(getContext(), 6));
                    col.setBackground(bg);
                } else {
                    col.setBackground(null);
                }
            }
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int max = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
            if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED) max = Integer.MAX_VALUE / 2;
            int x = 0, y = 0, rowH = 0, widest = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                ch.measure(MeasureSpec.makeMeasureSpec(Math.max(0, max), MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int w = ch.getMeasuredWidth(), h = ch.getMeasuredHeight();
                if (x > 0 && x + w > max) {
                    x = 0;
                    y += rowH + gapY;
                    rowH = 0;
                }
                x += w + gapX;
                rowH = Math.max(rowH, h);
                widest = Math.max(widest, x - gapX);
            }
            int width = MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(widthSpec) : widest + getPaddingLeft() + getPaddingRight();
            setMeasuredDimension(width, y + rowH + getPaddingTop() + getPaddingBottom());
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int max = r - l - getPaddingLeft() - getPaddingRight();
            int x = 0, y = 0, rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                int w = ch.getMeasuredWidth(), h = ch.getMeasuredHeight();
                if (x > 0 && x + w > max) {
                    x = 0;
                    y += rowH + gapY;
                    rowH = 0;
                }
                ch.layout(getPaddingLeft() + x, getPaddingTop() + y, getPaddingLeft() + x + w, getPaddingTop() + y + h);
                x += w + gapX;
                rowH = Math.max(rowH, h);
            }
        }
    }

    // ---------- Consumo do ChatGPT ----------

    /** Contas do consumo: quanto sobra do saldo e quanto ainda dá para usar. */
    public static final class Summary {
        public final Prefs.GptUsage u;
        public final double balance;
        /** Negativo = saldo não informado. */
        public final double left;
        public final long tokensLeft, phrasesLeft;

        Summary(Prefs.GptUsage u, double balance, double left, long tokensLeft, long phrasesLeft) {
            this.u = u;
            this.balance = balance;
            this.left = left;
            this.tokensLeft = tokensLeft;
            this.phrasesLeft = phrasesLeft;
        }
    }

    /** Preço médio por token quando ainda não há histórico: uma tradução gasta mais saída que entrada. */
    private static final double MIX_OUTPUT = 0.6;

    public static Summary summary(Prefs.GptUsage u, double balance, double used) {
        long tokens = u.tokens();
        double perToken = tokens >= 2000 && u.cost > 0 ? u.cost / tokens
                : ((1 - MIX_OUTPUT) * OpenAi.PRICE_INPUT + MIX_OUTPUT * OpenAi.PRICE_OUTPUT) / 1e6;
        double perPhrase = u.phrases >= 3 && u.phrasesCost > 0 ? u.phrasesCost / u.phrases : perToken * 150;
        if (balance <= 0) return new Summary(u, 0, -1, -1, -1);
        double left = Math.max(0, balance - used);
        return new Summary(u, balance, left, (long) Math.floor(left / perToken), (long) Math.floor(left / perPhrase));
    }

    private static final Locale PT_BR = new Locale("pt", "BR");

    private static String dec(double v, int min, int max) {
        NumberFormat f = NumberFormat.getNumberInstance(PT_BR);
        f.setMinimumFractionDigits(min);
        f.setMaximumFractionDigits(max);
        return f.format(v);
    }

    /** 1234567 → "1,2 milhão"; 45300 → "45,3 mil"; 812 → "812". */
    public static String count(long n) {
        n = Math.max(0, n);
        if (n >= 1_000_000_000L) return dec(n / 1e9, 0, 1) + (n >= 2_000_000_000L ? " bilhões" : " bilhão");
        if (n >= 1_000_000L) return dec(n / 1e6, 0, 1) + (n >= 2_000_000L ? " milhões" : " milhão");
        if (n >= 10_000L) return dec(n / 1e3, 0, 1) + " mil";
        return NumberFormat.getIntegerInstance(PT_BR).format(n);
    }

    /** Preço por milhão de tokens: "US$ 0,10". */
    public static String price(double v) {
        return "US$ " + dec(v, 2, 4);
    }

    /** O saldo como a pessoa digita: "5,00". */
    public static String money(double v) {
        return dec(Math.max(0, v), 2, 2).replace(".", "");
    }

    /**
     * O saldo digitado: "5", "5,50", "5.50", "US$ 1.234,56" ou "1,234.56". Devolve -1 se não for um
     * valor.
     */
    public static double parseUsd(String raw) {
        String t = raw == null ? "" : raw.replaceAll("(?i)us\\$|\\$|\\s", "");
        if (t.isEmpty()) return 0;
        if (!t.matches("[0-9.,]+")) return -1;
        int dot = t.lastIndexOf('.'), comma = t.lastIndexOf(',');
        // O último separador com 1 ou 2 casas depois dele é o decimal; os outros separam milhares
        int sep = Math.max(dot, comma);
        String intPart = t, frac = "";
        if (sep >= 0 && t.length() - sep - 1 <= 2 && t.length() - sep - 1 >= 1) {
            intPart = t.substring(0, sep);
            frac = t.substring(sep + 1);
        } else if (sep == t.length() - 1) {
            intPart = t.substring(0, sep);
        }
        intPart = intPart.replace(".", "").replace(",", "");
        if (intPart.isEmpty()) intPart = "0";
        try {
            return Double.parseDouble(intPart + (frac.isEmpty() ? "" : "." + frac));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Dólares: centavos quando dá, mais casas quando o valor é pequeno ("US$ 0,0042"). */
    public static String usd(double v) {
        v = Math.max(0, v);
        int digits = v == 0 || v >= 1 ? 2 : v >= 0.01 ? 3 : 4;
        return "US$ " + dec(v, digits, digits);
    }
}
