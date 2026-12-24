package com.rascunhodefrases.app;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Limpeza do texto lido de imagens e correção de palavras em inglês, sem internet. O vocabulário (words.txt)
 * tem cerca de 280 mil palavras, com quantas vezes cada uma aparece em legendas de filmes.
 * As regras são as mesmas do app de computador (desktop/shared/words.mjs, onde estão explicadas em detalhe), e
 * os testes dos dois usam os mesmos exemplos.
 */
public final class Words {
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}]+(?:['’][\\p{L}]+)*");
    private static final Map<String, String> APOSTROPHE = new HashMap<>();
    private static final String SAME_SHAPE = "CKOPSUVWXZ";
    private static final Set<String> MAYBE_NAME = set("will chase carol chance christian chip chuck cliff colt cash candy crystal olive opal otto pat penny peg pop pa summer sunny sky skip "
            + "sue victor violet vera wade ward west woody kitty kit captain colonel sergeant sir santa saint uncle professor president pastor "
            + "officer prince princess king chief coach state states street school church park city club county company station world war union "
            + "united university cross white south zoo valley sheriff senator secretary congress court christ christmas scotch swiss polish pole "
            + "poles cuban college center prime minister price stone wood woods wolf snow storm star stars swift shaw page parker porter potter pope "
            + "powers king kings knight o ok us usa pc uk xbox china turkey sunday saturday spring sun stark oscar constitution commander corporal "
            + "private super superior supreme volume chapter part plan code operation project phase point section zone unit x v c k");
    private static final String LONE_OK = "aiounry";
    private static final Set<String> LETTER_AFTER = set("plan vitamin letter letters option type grade section exhibit hepatitis group team unit gate class model level malcolm mr mrs ms agent form row the an a");
    private static final Set<String> AFTER_I = set("am was have had do did don't didn't can can't could couldn't will won't would wouldn't should shouldn't know think want need love like "
            + "hate mean guess just never always really still got get see saw said say told tell thought knew feel felt hope swear wish believe "
            + "remember understand promise ain't gotta wanna haven't wasn't must might may went go came come made make");
    private static final Set<String> SMALL = set("a i i'm i'll i've i'd the to of and is it in on for you my me we he she they that this what not be are was do don't can so at with your his her if but or as all out up no it's you're");
    private static final String VOWELS = "aeiouy";

    static {
        String[] pairs = ("dont don't doesnt doesn't didnt didn't isnt isn't arent aren't wasnt wasn't werent weren't "
                + "couldnt couldn't wouldnt wouldn't shouldnt shouldn't havent haven't hasnt hasn't hadnt hadn't "
                + "aint ain't cant can't wont won't im I'm ive I've youre you're youve you've youll you'll "
                + "theyre they're theyve they've theyll they'll weve we've thats that's whats what's hes he's "
                + "alot a_lot alots a_lot infact in_fact atleast at_least aswell as_well eachother each_other incase in_case noone no_one "
                + "shes she's whos who's theres there's heres here's wheres where's itll it'll yall y'all").split(" ");
        for (int i = 0; i < pairs.length; i += 2) APOSTROPHE.put(pairs[i], pairs[i + 1].replace('_', ' '));
    }

    private static final Pattern NUMBER_LOW = Pattern.compile("\\d+(?:st|nd|rd|th|s|am|pm|k|m|d)?");
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:st|nd|rd|th|s|am|pm|k|m|d)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAIL = Pattern.compile("s|ll|d|ve|re|m|am|all");
    private static final Pattern NOT = Pattern.compile("don|doesn|didn|isn|aren|wasn|weren|couldn|wouldn|shouldn|haven|hasn|hadn|ain|can|won|mustn|needn|mightn|shan|daren|oughtn");
    private static final Pattern ODD_WORDS = Pattern.compile("o'clock|c'mon|ma'am|y'all'd|y'know|d'you|who'd've|i'd've|o'\\w+|d'\\w+");
    private static final Pattern LONE_BAR = Pattern.compile("(^|[\\s\"(-])[|!1](?=(?:'(?:m|ll|ve|d)\\b| ([\\p{L}']+)))");
    private static final Pattern SYMBOLS = Pattern.compile("(^|\\s)[|\\\\/_~^*=+<>{}\\[\\]«»°®©•·¢§¥€£¬¦]+(?=\\s|$)");
    private static final Pattern L_FOR_I = Pattern.compile("l(?:['’](?:m|ll|ve|d)|t|t['’](?:s|ll|d)|f|n|s|sn['’]t)?");
    private static final Pattern MIXED_OK = Pattern.compile("^(?:Mc|Mac|O['’]|D['’]|De|Di|La|Le|Van|i(?=[A-Z])|[A-Z]{2,}(?:['’]?s)?$)");
    private static final Pattern LETTERS = Pattern.compile("[\\p{L}'’]+");
    private static final Pattern START_CAP = Pattern.compile("[.!?:\"'“(\\[♪#/-]\\s*$");
    private static final Pattern START_FIX = Pattern.compile("(?:^|[.!?\"]\\s*)$");
    private static final Pattern START_LETS = Pattern.compile("(?:^|[.!?,;:\"-]\\s*)$");
    // Pontuação: explicadas no words.mjs
    private static final Pattern WEB = Pattern.compile("://|www\\.|\\S@\\S");
    private static final Pattern OPENER = Pattern.compile("((?:^|[.!?]\\s+)[\"'“(-]*\\s*)(yes|yeah|yep|no|nope|well|oh|okay|ok|actually|anyway|by the way) (?=(?:i|i'm|i'll|i've|i'd|he|he's|he'll|she|she's|she'll|it|it's|it'll|we|we're|we'll|we've|they|they're|they'll|that|that's|there|there's|this|don't|let's|you|you're|you'll)(?![\\p{L}']))", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern TAG = Pattern.compile("(?<=\\p{L}\\s)([\\p{L}\\p{N}']+) ((?:don't|doesn't|didn't|isn't|aren't|wasn't|weren't|won't|wouldn't|couldn't|shouldn't|can't|haven't|hasn't|hadn't) (?:i|you|he|she|it|we|they)\\s*[.?!]?\\s*)$", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern BUT = Pattern.compile("((?:[\\p{L}\\p{N}']+ ){2}[\\p{L}\\p{N}']+) (but (?:i|i'm|i'll|i've|i'd|he|he's|he'll|she|she's|she'll|it|it's|it'll|we|we're|we'll|we've|they|they're|they'll|that|that's|there|there's|this|don't|let's|you|you're)(?![\\p{L}']))", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern NAMES = Pattern.compile("(?<![\\p{L}'@#])(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|january|february|september|october|november|december|english|american|brazilian|portuguese|brazil|america|europe|england|christmas)(?![\\p{L}])");
    private static final Pattern LEAD = Pattern.compile("^(?:(?:and|but|so|well|hey|oh|ok|okay|yes|yeah|no|wait|then)[, ]+)+", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern ASK = Pattern.compile("^(?:(?:what|where|when|why|who|how|which|whose)(?: (?:time|day|year|kind of \\p{L}+|else|much|many|many \\p{L}+|long|old|far|often|big|come))? (?:do|does|did|is|are|was|were|am|can|could|will|would|should|have|has|don't|doesn't|didn't|isn't|aren't|wasn't|weren't|can't|couldn't|won't|wouldn't|shouldn't|haven't|hasn't)(?![\\p{L}'])(?! (?:done|over|important))|(?:who|what|where|how|when)['’]s |(?:do|have|don't|haven't) (?:i|you|we|they)(?![\\p{L}'])(?! (?:dare|ever|worry))|(?!do |have |don't |haven't )(?:do|does|did|is|are|was|were|am|can|could|will|would|should|have|has|don't|doesn't|didn't|isn't|aren't|wasn't|weren't|can't|couldn't|won't|wouldn't|shouldn't|haven't|hasn't) (?:i|you|he|she|it|we|they|this|that|there|your|my|anybody|anyone|someone|somebody)(?![\\p{L}']))", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern ASK_TAG = Pattern.compile(", (?:don't|doesn't|didn't|isn't|aren't|wasn't|weren't|won't|wouldn't|couldn't|shouldn't|can't|haven't|hasn't|hadn't) (?:i|you|he|she|it|we|they)[.\\s]*$", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern FIRST = Pattern.compile("^((?:- *|[\"'“(])*)(\\p{Ll})(\\p{Ll}*)(?![\\p{L}\\p{N}])");
    private static final Pattern NEXT = Pattern.compile("([\\p{L}\\p{N}.]+)([.!?])(\\s+[\"“(-]?)(\\p{Ll})(\\p{Ll}*)(?![\\p{L}\\p{N}])");
    private static final Pattern NO_END = Pattern.compile("([\\p{L}\\p{N}])(\\s*)$");
    private static final Pattern DOT_END = Pattern.compile("([\\p{L}\\p{N}])\\.(\\s*)$");
    private static final Set<String> NOT_TAG = set("why and or but if that what when how because so where who which then well yes no oh");
    private static final Set<String> NOT_BUT = set("nothing anything everything all anyone everyone nobody none not no can't couldn't who");
    private static final Set<String> SHORT = set("mr mrs ms dr st vs etc jr sr prof");
    private static final Pattern STRETCHED = Pattern.compile("(.)\\1\\1");

    /** O arquivo inteiro, e uma tabela com o lugar de cada palavra nele: gasta muito menos memória que um mapa. */
    private final byte[] file;
    private final int[] table = new int[1 << 20];
    private int size;
    private final List<List<String>> byLength = new ArrayList<>();
    private final Map<String, Integer> common = new HashMap<>();

    public Words(byte[] text) {
        file = text;
        Arrays.fill(table, -1);
        for (int at = 0; at < text.length; ) {
            int tab = at;
            while (tab < text.length && text[tab] != '\t' && text[tab] != '\n') tab++;
            int end = tab;
            int n = 0;
            while (end < text.length && text[end] != '\n') {
                if (text[end] >= '0' && text[end] <= '9' && end > tab) n = n * 10 + text[end] - '0';
                end++;
            }
            if (tab > at && tab < text.length && text[tab] == '\t') {
                int h = 0;
                boolean name = false;
                for (int i = at; i < tab; i++) {
                    name |= text[i] >= 'A' && text[i] <= 'Z';
                    h = h * 31 + low(text[i]);
                }
                int k = slot(h);
                while (table[k] >= 0) k = (k + 1) & (table.length - 1);
                table[k] = at;
                size++;
                if (n >= 15 && !name) {
                    String w = new String(text, at, tab - at, StandardCharsets.UTF_8);
                    while (byLength.size() <= w.length()) byLength.add(new ArrayList<>());
                    byLength.get(w.length()).add(w);
                    common.put(w, n);
                }
            }
            at = end + 1;
        }
    }

    public int size() {
        return size;
    }

    private static int low(byte b) {
        return b >= 'A' && b <= 'Z' ? b + 32 : b;
    }

    private int slot(int h) {
        return (h ^ (h >>> 15)) & (table.length - 1);
    }

    /** Onde a palavra (em minúsculas) está no arquivo; -1 se não está. */
    private int find(String w) {
        byte[] key = w.getBytes(StandardCharsets.UTF_8);
        int h = 0;
        for (byte b : key) h = h * 31 + b;
        for (int k = slot(h); table[k] >= 0; k = (k + 1) & (table.length - 1)) {
            int at = table[k], i = 0;
            while (i < key.length && at + i < file.length && low(file[at + i]) == key[i]) i++;
            if (i == key.length && at + i < file.length && file[at + i] == '\t') return at;
        }
        return -1;
    }

    private static String lower(String w) {
        return w.toLowerCase(Locale.ROOT);
    }

    /** Quantas vezes a palavra aparece nas legendas; -1 se não existe. */
    int freq(String w) {
        int at = find(lower(w));
        if (at < 0) return -1;
        while (file[at] != '\t') at++;
        int n = 0;
        for (at++; at < file.length && file[at] >= '0' && file[at] <= '9'; at++) n = n * 10 + file[at] - '0';
        return n;
    }

    /** Se é um nome próprio: "Paris", "Susan". */
    private boolean isName(String low) {
        int at = find(low);
        if (at < 0) return false;
        for (; file[at] != '\t'; at++) if (file[at] >= 'A' && file[at] <= 'Z') return true;
        return false;
    }

    boolean known(String w) {
        String low = lower(w).replace('’', '\'');
        if (low.length() >= 5 && low.endsWith("in") && freq(low + "g") >= 20) return true;
        if (find(low) >= 0 || NUMBER_LOW.matcher(low).matches()) return true;
        int q = low.indexOf('\'');
        if (q < 1) return false;
        String a = low.substring(0, q), b = low.substring(q + 1);
        if (TAIL.matcher(b).matches()) return find(a) >= 0 || a.equals("y") || a.equals("ma");
        if (b.equals("t")) return NOT.matcher(a).matches();
        return ODD_WORDS.matcher(low).matches();
    }

    // ---------- Texto lido de uma imagem ----------

    /** Arruma os enganos de quem lê imagem: "l" no lugar de "I", maiúsculas do nada, letras e riscos soltos. */
    public String clean(String text) {
        StringBuilder out = new StringBuilder();
        for (String l : text.split("\n", -1)) {
            String c = cleanLine(l);
            if (c.isEmpty()) continue;
            if (out.length() > 0) out.append('\n');
            out.append(c);
        }
        return out.toString();
    }

    private static String oneSpace(String s) {
        return s.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
    }

    private String cleanLine(String line) {
        String s = oneSpace(line.replaceAll("[‘`´]", "'").replaceAll("[“”]", "\""));
        Matcher m = LONE_BAR.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            boolean me = m.group(2) == null || AFTER_I.contains(lower(m.group(2)));
            m.appendReplacement(sb, Matcher.quoteReplacement(me ? m.group(1) + "I" : m.group()));
        }
        s = m.appendTail(sb).toString();
        s = oneSpace(SYMBOLS.matcher(s).replaceAll("$1"));
        int letters = 0, uppers = 0;
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isLetter(s.charAt(i))) continue;
            letters++;
            if (isUpper(s.charAt(i))) uppers++;
        }
        boolean upperLine = uppers > letters * 0.6;
        String all = s;
        m = TOKEN.matcher(all);
        sb = new StringBuffer();
        while (m.find()) m.appendReplacement(sb, Matcher.quoteReplacement(cleanWord(m.group(), all, m.start(), upperLine)));
        s = dropStray(m.appendTail(sb).toString());
        return oneSpace(lowerCase(s, upperLine));
    }

    private static char at(String s, int i) {
        return i >= 0 && i < s.length() ? s.charAt(i) : 0;
    }

    private String cleanWord(String w, String all, int at, boolean upperLine) {
        // Letras soletradas ("l-o-l'd") ficam
        if (Character.isLetter(w.charAt(0)) && (w.length() == 1 || w.charAt(1) == '\'' || w.charAt(1) == '’')
                && ((at(all, at - 1) == '-' && Character.isLetter(at(all, at - 2))) || at(all, at + 1) == '-')) return w;
        if (!upperLine) w = w.replaceAll("(['’])(?:II|Il|lI)$", "$1ll");
        if (!upperLine && L_FOR_I.matcher(w).matches()) return "I" + w.substring(1);
        if (NUMBER.matcher(w).matches()) return w;
        boolean odd = !allUpper(w) && !w.substring(1).equals(lower(w.substring(1))) && !MIXED_OK.matcher(w).find();
        if (!odd && known(w)) return w;
        List<String> variants = new ArrayList<>();
        String[] tries = {upperLine ? w.toUpperCase(Locale.ROOT) : w, w.replace('I', 'l'),
                upperLine ? w.replaceAll("[l1]", "I") : w.replaceAll("^[l1]", "I"),
                w.replace('0', 'o').replace('1', 'l').replace('5', 's').replace('8', 'B'),
                w.replace('0', 'o').replace('1', 'i').replace('5', 's'),
                w.replace("rn", "m"), w.replaceAll("(?i)vv", "w"), w.replace("ii", "ll"), w.replace("li", "ll")};
        boolean digits = w.matches(".*\\d.*");
        for (String v : tries) {
            add(variants, v, w);
            // A maiúscula do meio da palavra: "wHat" vira "what", "WHaT" vira "WHAT"
            if (odd || digits) add(variants, upperLine ? v.toUpperCase(Locale.ROOT) : v.charAt(0) + lower(v.substring(1)), w);
        }
        if (!variants.isEmpty()) {
            List<String> good = new ArrayList<>();
            if (odd && !upperLine) for (String v : variants) if (v.substring(1).equals(lower(v.substring(1)))) good.add(v);
            String best = null;
            for (String v : good.isEmpty() ? variants : good) if (best == null || freq(v) > freq(best)) best = v;
            if (freq(best) >= 5 || best.contains("'")) return best;
        }
        // Duas palavras coladas: "goingto", "Idon't"
        if (w.length() >= 5 && (isLower(w.charAt(0)) || w.charAt(0) == 'I' && w.charAt(1) >= 'a' && w.charAt(1) <= 'z')) {
            String two = split(w);
            return two.isEmpty() ? w : two;
        }
        return w;
    }

    private void add(List<String> variants, String v, String w) {
        if (!v.equals(w) && LETTERS.matcher(v).matches() && known(v)) variants.add(v);
    }

    /** Duas palavras muito usadas coladas ("goingto", "ofthe"), separadas; uma delas tem de ser das miúdas. */
    private String split(String w) {
        final int min = 2000;
        String best = "";
        int top = 0;
        for (int i = 1; i < w.length(); i++) {
            String a = w.substring(0, i), b = w.substring(i);
            if (a.length() == 1 && !a.equals("a") && !a.equals("I")) continue;
            if (b.length() == 1 || !isLower(b.charAt(0)) || a.endsWith("'") || b.startsWith("'")) continue;
            if (!SMALL.contains(lower(a)) && !SMALL.contains(b)) continue;
            int fa = a.contains("'") && known(a) ? min : freq(a), fb = b.contains("'") && known(b) ? min : freq(b);
            int f = Math.min(fa, fb);
            if (f >= min && f > top) {
                top = f;
                best = a + " " + b;
            }
        }
        return best;
    }

    private static boolean lone(String[] parts, int i, String after) {
        if (i < 0 || i >= parts.length) return false;
        String p = parts[i];
        return !p.isEmpty() && Character.isLetter(p.charAt(0)) && (p.length() == 1 || p.length() == 2 && after.indexOf(p.charAt(1)) >= 0);
    }

    private static boolean pronoun(String p) {
        return p.length() == 1 && "aiAI".contains(p);
    }

    /** Tira as letras soltas que não querem dizer nada ("I don't x know"). */
    private String dropStray(String s) {
        String[] parts = s.split(" ", -1);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (!stray(parts, i)) out.append(out.length() > 0 ? " " : "").append(parts[i]);
        }
        return out.toString();
    }

    private static boolean stray(String[] parts, int i) {
        if (!lone(parts, i, ",;:")) return false;
        char c = parts[i].charAt(0);
        if (LONE_OK.indexOf(Character.toLowerCase(c)) >= 0) return false;
        // Letras soltas em sequência ("a b c", "F B I") são soletradas
        if (lone(parts, i - 1, ",;:.") && !pronoun(parts[i - 1])) return false;
        if (lone(parts, i + 1, ",;:.") && !pronoun(parts[i + 1])) return false;
        if (isLower(c)) return true;
        if (i > 0 && i < parts.length - 1) return false;
        if (i == 0) return true;
        String before = parts[i - 1];
        if (LETTER_AFTER.contains(lower(before.replaceAll("[^\\p{L}\\p{N}']", "")))) return false;
        boolean me = before.startsWith("I") && (before.length() == 1 || !Character.isLetterOrDigit(before.charAt(1)));
        return before.isEmpty() || !Character.isUpperCase(before.charAt(0)) || me;
    }

    /** A maiúscula do nada no meio da frase ("I don't know What you want"), só nas letras de mesmo desenho. */
    private String lowerCase(String s, boolean upperLine) {
        if (upperLine) return s;
        List<int[]> list = new ArrayList<>();
        Matcher m = TOKEN.matcher(s);
        int caps = 0;
        while (m.find()) {
            list.add(new int[]{m.start(), m.end()});
            if (isUpper(s.charAt(m.start()))) caps++;
        }
        // Título: quase todas as palavras com maiúscula
        if (list.size() > 2 && caps > list.size() * 0.6) return s;
        StringBuilder out = new StringBuilder(s);
        for (int i = 0; i < list.size(); i++) {
            int from = list.get(i)[0];
            String w = s.substring(from, list.get(i)[1]), low = lower(w);
            if (starts(s, list, i) || SAME_SHAPE.indexOf(w.charAt(0)) < 0 || !w.substring(1).equals(low.substring(1))
                    || w.length() < 2 || MAYBE_NAME.contains(low)) continue;
            if (w.matches(".*['’]s") && !low.matches("(?:what|who|where|when|why|how|she|it)['’]s")) continue;
            String base = low.replaceAll("['’].*$", "");
            if (freq(base) < 300 || isName(base)) continue;
            // Ao lado de outra maiúscula costuma ser nome ("Central Park")
            if (capNear(s, list, i - 1) || capNear(s, list, i + 1)) continue;
            out.setCharAt(from, low.charAt(0));
        }
        return out.toString();
    }

    private static boolean starts(String s, List<int[]> list, int i) {
        return i == 0 || START_CAP.matcher(s.substring(0, list.get(i)[0])).find();
    }

    private static boolean capNear(String s, List<int[]> list, int j) {
        if (j < 0 || j >= list.size() || starts(s, list, j)) return false;
        String w = s.substring(list.get(j)[0], list.get(j)[1]);
        return isUpper(w.charAt(0)) && !w.matches("I(?:['’].*)?");
    }

    // ---------- Correção de palavras ----------

    /** Corrige as palavras que não existem, as aspas que faltam e os espaços. */
    public TypoFixer.Result fix(String src) {
        List<TypoFixer.Fix> fixes = new ArrayList<>();
        Matcher m = TOKEN.matcher(src);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String w = m.group();
            String[] now = fixWord(w, src, m.start());
            if (now != null && !now[0].equals(w)) fixes.add(new TypoFixer.Fix(w, now[0], now[1]));
            m.appendReplacement(sb, Matcher.quoteReplacement(now == null ? w : now[0]));
        }
        String s = m.appendTail(sb).toString();
        return new TypoFixer.Result(punctuate(s, fixes), fixes);
    }

    /** As trocas de uma regra: o que entra no lugar do que ela achou. */
    private interface Swap {
        String of(Matcher m);
    }

    private static String go(String s, Pattern p, Swap to, String kind, String was, String now, List<TypoFixer.Fix> fixes) {
        Matcher m = p.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String out = to.of(m);
            if (!out.equals(m.group())) fixes.add(new TypoFixer.Fix(was, now, kind));
            m.appendReplacement(sb, Matcher.quoteReplacement(out));
        }
        return m.appendTail(sb).toString();
    }

    /** Uma regra que devolve só pedaços do que achou: "$1" e "$2". */
    private static String go(String s, String p, String to, String kind, String now, List<TypoFixer.Fix> fixes) {
        return go(s, Pattern.compile(p), m -> {
            String out = to;
            for (int n = 1; n <= m.groupCount(); n++) out = out.replace("$" + n, m.group(n) == null ? "" : m.group(n));
            return out;
        }, kind, "", now, fixes);
    }

    /** Espaços, pontuação e maiúsculas (a explicação de cada regra está no words.mjs). */
    private static String punctuate(String text, List<TypoFixer.Fix> fixes) {
        if (WEB.matcher(text).find()) return text;
        String s = text;
        s = go(s, "(\\S)[ \\u00a0]{2,}(?=\\S)", "$1 ", "spacing", "", fixes);
        s = go(s, "([\\p{L}\\p{N}'\")]) +([,.!?;:]+)(?=\\s|$)", "$1$2", "spacing", "", fixes);
        s = go(s, ",(?: *,)+", ",", "punctuation", ",", fixes);
        s = go(s, "([\\p{L}\\p{N}'\")]) +([,;]|[!?]+|\\.(?!\\.))(?=\\p{L})", "$1$2 ", "spacing", "", fixes);
        s = go(s, "\\( +(?=\\S)", "(", "spacing", "", fixes);
        s = go(s, "([^\\s(]) +\\)", "$1)", "spacing", "", fixes);
        s = go(s, "([\\p{L}\\p{N}])([,;])(?=\\p{L})", "$1$2 ", "spacing", "", fixes);
        s = go(s, "(\\p{Ll}{2}|\\bI)(\\.+)(?=\\p{Lu}\\p{Ll}|I\\b)", "$1$2 ", "spacing", "", fixes);
        s = go(s, "(\\p{Ll}{2}\\.)(?=\\p{Ll}{2})(?!(?:com|net|org|br|io|tv|co|gov|edu|app|js|exe|txt|pdf|jpg|png|mp3|mp4)(?!\\p{L}))", "$1 ", "spacing", "", fixes);
        s = go(s, "(\\p{L})([!?]+)(?=\\p{L})", "$1$2 ", "spacing", "", fixes);
        s = go(s, ",(?=[.!?])", "", "punctuation", "", fixes);
        s = go(s, "(^|[^.!?])\\.\\.(?![.!?])", "$1...", "punctuation", "...", fixes);
        s = go(s, "\\.{4,}", "...", "punctuation", "...", fixes);
        s = go(s, "\\?\\.(?!\\.)", "?", "punctuation", "?", fixes);
        s = go(s, OPENER, m -> m.group(1) + m.group(2) + ", ", "punctuation", "", ",", fixes);
        s = go(s, TAG, m -> NOT_TAG.contains(lower(m.group(1))) ? m.group() : m.group(1) + ", " + m.group(2), "punctuation", "", ",", fixes);
        s = go(s, BUT, m -> NOT_BUT.contains(lower(m.group(1).substring(m.group(1).lastIndexOf(' ') + 1))) ? m.group() : m.group(1) + ", " + m.group(2), "punctuation", "", ",", fixes);
        s = go(s, NAMES, m -> capital(m.group()), "capital", "", "", fixes);
        int count = 0;
        Matcher words = TOKEN.matcher(s);
        while (words.find()) count++;
        String[] parts = s.trim().split("[.!?]\\s+|\\n", -1);
        String last = LEAD.matcher(parts[parts.length - 1].replaceAll("^[-\"'“(\\s]+", "")).replaceFirst("");
        boolean ask = ASK.matcher(last).find() || ASK_TAG.matcher(last).find();
        boolean whole = count >= 3 || count == 2 && ask;
        if (whole || s.trim().matches("(?s).*[.!?]")) {
            s = go(s, FIRST, m -> m.group(1) + m.group(2).toUpperCase(Locale.ROOT) + m.group(3), "capital", "", "", fixes);
        }
        s = go(s, NEXT, m -> m.group(2).equals(".") && (m.group(1).contains(".") || SHORT.contains(lower(m.group(1)))) ? m.group()
                : m.group(1) + m.group(2) + m.group(3) + m.group(4).toUpperCase(Locale.ROOT) + m.group(5), "capital", "", "", fixes);
        if (whole) {
            String end = ask ? "?" : ".";
            if (NO_END.matcher(s).find()) s = go(s, NO_END, m -> m.group(1) + end + m.group(2), "punctuation", "", end, fixes);
            else if (ask) s = go(s, DOT_END, m -> m.group(1) + "?" + m.group(2), "punctuation", ".", "?", fixes);
        }
        return s;
    }

    private String[] fixWord(String w, String src, int at) {
        String low = lower(w);
        if (w.equals("i")) return new String[]{"I", "spelling"};
        if (w.matches("i['’](?:m|ll|ve|d)")) return new String[]{"I" + w.substring(1), "spelling"};
        String full = APOSTROPHE.get(low);
        if (full != null && (w.equals(low) || w.equals(capital(low)))) {
            return new String[]{w.equals(low) ? full : capital(full), full.contains(" ") ? "spacing" : "apostrophe"};
        }
        if (low.equals("lets") && START_LETS.matcher(src.substring(0, at)).find()) return new String[]{w.substring(0, 3) + "'s", "apostrophe"};
        String best = suggest(w, src, at);
        return best.isEmpty() ? null : new String[]{best, best.contains(" ") ? "spacing" : "spelling"};
    }

    /** A palavra certa para uma que não existe; "" quando existe ou não há uma parecida o bastante. */
    private String suggest(String w, String all, int at) {
        String low = lower(w).replace('’', '\'');
        if (w.length() < 3 || !low.matches("[a-z']+")) return "";
        // Sigla ou nome próprio desconhecido, e palavra esticada ("nooo"): ficam
        if (allUpper(w) || STRETCHED.matcher(low).find() || !w.substring(1).equals(low.substring(1))) return "";
        if (isUpper(w.charAt(0)) && !START_FIX.matcher(all.substring(0, at)).find()) return "";
        // "nothin'": o "g" que falta é o jeito de falar
        char next = at(all, at + w.length());
        if ((next == '\'' || next == '’') && low.endsWith("in") && known(low + "g")) return "";
        boolean known = known(low);
        if (known && freq(low) != 0) return "";
        int q = low.indexOf('\'');
        if (q >= 0) {
            if (known) return "";
            String head = low.substring(0, q), base = suggest(head, head, 0), tail = low.substring(q);
            return !base.isEmpty() && !base.contains(" ") && tail.matches("'(?:s|ll|d|ve|re)") ? sameCase(w, base + tail) : "";
        }
        double limit = known ? 0.6 : low.length() <= 4 ? 1 : low.length() <= 7 ? 1.7 : 2.2;
        int min = known ? 5000 : 15;
        String best = "";
        double top = Double.NEGATIVE_INFINITY;
        for (int n = Math.max(2, low.length() - 2); n <= low.length() + 2 && n < byLength.size(); n++) {
            for (String c : byLength.get(n)) {
                int f = common.get(c);
                if (f < min) continue;
                double d = distance(low, c, limit);
                if (d > limit) continue;
                double score = Math.log(f) - 5 * d;
                if (score > top) {
                    top = score;
                    best = c;
                }
            }
        }
        if (best.isEmpty() && !known) best = split(low);
        // Palavra curta tem muitas vizinhas, e no começo da frase pode ser um nome: só com muita certeza
        if (!best.isEmpty() && !best.contains(" ")) {
            double d = distance(low, best, 9);
            if (low.length() <= 3 && d > 0.6) return "";
            if (low.length() == 4 && top < 4) return "";
            if (isUpper(w.charAt(0)) && (d > 1 || top < (low.length() >= 7 ? 3 : 5))) return "";
        }
        return best.isEmpty() ? "" : sameCase(w, best);
    }

    private static String sameCase(String w, String fixed) {
        return isUpper(w.charAt(0)) ? capital(fixed) : fixed;
    }

    /** A diferença entre duas palavras: trocar a ordem de duas letras ou dobrar uma letra pesa menos. */
    static double distance(String a, String b, double limit) {
        int n = a.length(), m = b.length();
        double[] p2 = new double[m + 1], p1 = new double[m + 1], row = new double[m + 1];
        for (int j = 0; j <= m; j++) p1[j] = j * 0.9 + (j > 0 ? 0.4 : 0);
        for (int i = 1; i <= n; i++) {
            row[0] = i * 0.9 + 0.4;
            double low = row[0];
            char x = a.charAt(i - 1);
            for (int j = 1; j <= m; j++) {
                char y = b.charAt(j - 1);
                double v = p1[j - 1];
                if (x != y) v += (VOWELS.indexOf(x) >= 0 && VOWELS.indexOf(y) >= 0 ? 0.7 : 1) + (i == 1 && j == 1 ? 0.6 : 0);
                double del = p1[j] + (i > 1 && x == a.charAt(i - 2) ? 0.4 : 0.9), ins = row[j - 1] + (j > 1 && y == b.charAt(j - 2) ? 0.4 : 0.9);
                v = Math.min(v, Math.min(del, ins));
                if (i > 1 && j > 1 && x == b.charAt(j - 2) && a.charAt(i - 2) == y && x != y) v = Math.min(v, p2[j - 2] + 0.6);
                row[j] = v;
                if (v < low) low = v;
            }
            // Uma troca de ordem ainda pode vir da linha anterior
            if (low - 0.4 > limit) return limit + 1;
            double[] t = p2;
            p2 = p1;
            p1 = row;
            row = t;
        }
        return p1[m];
    }

    private static Set<String> set(String s) {
        return new HashSet<>(Arrays.asList(s.split(" ")));
    }

    private static boolean isUpper(char c) {
        return c != Character.toLowerCase(c);
    }

    private static boolean isLower(char c) {
        return c != Character.toUpperCase(c);
    }

    private static boolean allUpper(String w) {
        return w.equals(w.toUpperCase(Locale.ROOT)) && !w.equals(lower(w));
    }

    private static String capital(String w) {
        return w.substring(0, 1).toUpperCase(Locale.ROOT) + w.substring(1);
    }
}
