package com.rascunhodefrases.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pedidos ao ChatGPT que rodam em segundo plano e continuam se a tela girar: traduzir as frases que
 * ainda não têm tradução (várias por pedido, para gastar menos) e o meaning de uma frase. Guarda o
 * resultado no banco, soma os tokens no consumo e pede uma sincronização.
 */
public final class GptJobs {
    private static GptJobs instance;

    public static synchronized GptJobs get(Context c) {
        if (instance == null) instance = new GptJobs(c.getApplicationContext());
        return instance;
    }

    public interface Listener {
        void onTranslateProgress(int done, int total);

        void onTranslateFinished(int made, int failed, int total, boolean cancelled, String error, boolean keyProblem);

        void onMeaningFinished(long id, String error, boolean keyProblem);
    }

    private final Context app;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    /** O "Entender significado" não espera a tradução das frases terminar. */
    private final ExecutorService quick = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Listener listener;
    private volatile boolean running, cancel;
    /** A tradução andando é a automática (de frases novas); lastAuto: a que acabou de terminar. */
    private volatile boolean auto, lastAuto;
    /** A última tradução foi o pedido de outra tradução (Refazer numa frase já traduzida). */
    private volatile boolean lastAlt;
    private volatile int lastKind;
    /** Os jeitos de explicar uma frase: a tradução, a definição em inglês ou a estrutura em partes (em inglês). */
    public static final int TR = 0, DEF = 1, PARTS = 2;
    /** Espera antes de cada nova tentativa da automática; depois da última, repete ela. */
    static final long[] AUTO_WAITS = {5_000, 30_000, 120_000, 600_000};
    /** Respostas erradas que a mesma frase aguenta (falta de internet não conta). */
    static final int AUTO_TRIES = 4;
    /**
     * Frases novas esperando a tradução automática → respostas erradas (só na linha principal). Fica guardada
     * no celular, e a frase só sai traduzida: a fila tenta de novo sozinha se a internet cair, se a resposta
     * vier errada ou se o app fechar no meio. As regras são as de desktop/main/autoqueue.js.
     */
    private final java.util.LinkedHashMap<Long, Integer> autoQueue;
    private final Runnable autoAgain = this::kickAuto;
    /** Falhas seguidas da automática; autoWaiting: vai tentar de novo sozinha; autoFirst: foi a primeira falha. */
    private int autoMisses;
    private boolean autoWaiting, autoFirst;
    private volatile int done, total;
    private volatile long meaningFor = -1;

    private GptJobs(Context app) {
        this.app = app;
        autoQueue = Prefs.get(app).autoQueue();
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public boolean translating() {
        return running;
    }

    /** A tradução que acabou de terminar era a automática (de uma frase nova). */
    public boolean lastAuto() {
        return lastAuto;
    }

    public boolean lastAlt() {
        return lastAlt;
    }

    /**
     * Tradução linha a linha automática: a frase nova vai para o ChatGPT logo depois de salvar. Se uma
     * tradução já estiver andando, espera a vez (as frases novas vão juntas no mesmo pedido).
     */
    public void translateNew(long id) {
        autoQueue.put(id, 0);
        Prefs.get(app).setAutoQueue(autoQueue);
        kickAuto();
    }

    /** Ao abrir o app ou voltar para ele: traduz o que ficou esperando. */
    public void resumeAuto() {
        kickAuto();
    }

    /** A automática falhou, mas vai tentar de novo sozinha. */
    public boolean autoWaiting() {
        return autoWaiting;
    }

    public boolean autoFirst() {
        return autoFirst;
    }

    private void kickAuto() {
        if (running || autoQueue.isEmpty()) return;
        main.removeCallbacks(autoAgain);
        if (!Prefs.get(app).explainNew()) autoQueue.clear();
        List<Phrase> list = pruneAuto();
        if (!list.isEmpty()) translate(list, false, true);
    }

    /** Tira da fila as que já têm tradução (pelo botão ou pela sincronização) e as apagadas; devolve as outras. */
    private List<Phrase> pruneAuto() {
        List<Phrase> list = new ArrayList<>();
        PhraseDb db = PhraseDb.get(app);
        for (long id : new ArrayList<>(autoQueue.keySet())) {
            Phrase p = db.find(id);
            if (p != null && p.status == Phrase.ACTIVE && !p.explained()) list.add(p);
            else autoQueue.remove(id);
        }
        Prefs.get(app).setAutoQueue(autoQueue);
        return list;
    }

    /** Depois de uma tradução automática: o que não veio continua na fila. Devolve de quantas frases desistiu. */
    private int settleAuto(List<Phrase> sent, boolean cancelled, boolean temporary, boolean keyProblem) {
        pruneAuto();
        int left = 0, gaveUp = 0;
        for (Phrase p : sent) {
            Integer before = autoQueue.get(p.id);
            if (before == null) continue;
            int tries = before + (temporary || keyProblem ? 0 : 1);
            if (cancelled || tries >= AUTO_TRIES) {
                autoQueue.remove(p.id);
                gaveUp++;
            } else {
                autoQueue.put(p.id, tries);
                left++;
            }
        }
        Prefs.get(app).setAutoQueue(autoQueue);
        autoFirst = autoMisses == 0;
        autoWaiting = left > 0;
        autoMisses = autoWaiting ? autoMisses + 1 : 0;
        if (autoWaiting && !keyProblem) main.postDelayed(autoAgain, AUTO_WAITS[Math.min(autoMisses, AUTO_WAITS.length) - 1]);
        // Frases que chegaram enquanto estas eram traduzidas
        if (autoQueue.size() > left) main.post(autoAgain);
        return gaveUp;
    }

    public int done() {
        return done;
    }

    public int total() {
        return total;
    }

    /** Frase com o meaning sendo pedido agora (-1 = nenhuma). */
    public long meaningFor() {
        return meaningFor;
    }

    public void cancel() {
        cancel = true;
    }

    private OpenAi.UsageListener usage(double[] cost) {
        Prefs prefs = Prefs.get(app);
        return u -> {
            // Os pedidos de várias frases terminam em linhas diferentes
            if (cost != null) {
                synchronized (cost) {
                    cost[0] += u.cost();
                }
            }
            prefs.addGptUsage(u, System.currentTimeMillis());
        };
    }

    /** Traduz as frases (com force, traduz de novo as que já têm tradução). */
    public boolean translate(List<Phrase> phrases, boolean force) {
        return translate(phrases, force, false, false);
    }

    /**
     * Refazer a tradução de uma frase já traduzida: manda a anterior e pede outra tradução possível (o sentido
     * não bateu com o contexto). Se a frase não tiver mais tradução no banco, traduz normalmente.
     */
    public boolean translateAgain(Phrase phrase) {
        List<Phrase> one = new ArrayList<>();
        one.add(phrase);
        return translate(one, true, false, true);
    }

    /** Uma frase só, do jeito que a pessoa pediu: TR, DEF ou PARTS. */
    public boolean explainOne(Phrase phrase, int kind) {
        return translate(java.util.Collections.singletonList(phrase), true, false, false, kind);
    }

    /** O jeito da última rodada: TR, DEF ou PARTS. */
    public int lastKind() {
        return lastKind;
    }

    private boolean translate(List<Phrase> phrases, boolean force, boolean isAuto) {
        return translate(phrases, force, isAuto, false);
    }

    private boolean translate(List<Phrase> phrases, boolean force, boolean isAuto, boolean alt) {
        return translate(phrases, force, isAuto, alt, alt ? TR : null);
    }

    /**
     * kind: TR, DEF ou PARTS; null = cada frase refaz o que já tem, e as que não têm
     * nada seguem a configuração.
     */
    private boolean translate(List<Phrase> phrases, boolean force, boolean isAuto, boolean alt, Integer kind) {
        if (running) return false;
        auto = isAuto;
        List<Phrase> todo = new ArrayList<>();
        PhraseDb store = PhraseDb.get(app);
        for (Phrase shown : phrases) {
            // Do banco, não da tela: a lista na tela pode estar desatualizada
            Phrase p = store.find(shown.id);
            if (p == null || p.status != Phrase.ACTIVE || (!force && p.explained())) continue;
            if (AiPrompts.oneLine(p.plain != null ? p.plain : SpanCodec.plain(p.content)).isEmpty()) continue;
            todo.add(p);
        }
        running = true;
        cancel = false;
        done = 0;
        total = todo.size();
        String key = Prefs.get(app).gptKey();
        int kindOn = Prefs.get(app).explainKind();
        io.execute(() -> {
            int made = 0, failed = 0;
            String error = null;
            boolean keyProblem = false, temporary = false;
            PhraseDb db = PhraseDb.get(app);
            Prefs prefs = Prefs.get(app);
            for (int k = 0; k < todo.size() && !cancel; ) {
                int span = Math.min(Gpt.BATCH, todo.size() - k);
                // Lê de novo antes de mandar: a frase pode ter sido traduzida (ou apagada) no meio do
                // caminho, por exemplo pela sincronização. Assim nada já traduzido vai de novo ao ChatGPT.
                List<Phrase> group = new ArrayList<>();
                for (Phrase p : todo.subList(k, k + span)) {
                    Phrase now = db.find(p.id);
                    if (now != null && now.status == Phrase.ACTIVE && (force || !now.explained())) group.add(now);
                }
                if (group.isEmpty()) {
                    k += span;
                    done = k;
                    continue;
                }
                List<String> lines = new ArrayList<>();
                List<Gpt.Previous> prev = alt ? new ArrayList<>() : null;
                List<Integer> kinds = new ArrayList<>();
                for (Phrase p : group) {
                    kinds.add(kind != null ? kind : p.tr != null ? Integer.valueOf(TR) : p.defined() ? Integer.valueOf(p.parts() ? PARTS : DEF) : Integer.valueOf(prefs.explainKind()));
                }
                for (Phrase p : group) {
                    lines.add(Gpt.lineFor(p.content));
                    // Outra tradução: vai junto a que a pessoa já tem, para o ChatGPT não repetir
                    if (prev != null) prev.add(Gpt.previousOf(Gpt.chunksFrom(p.tr)));
                }
                double[] cost = {0};
                List<Gpt.Translated> got;
                try {
                    got = explain(key, lines, prev, kinds, prefs.level(), usage(cost));
                } catch (OpenAi.AiException e) {
                    // As respostas vieram cortadas: estas ficam sem tradução, e as próximas continuam
                    if (!e.retry) {
                        error = e.getMessage();
                        keyProblem = e.keyProblem;
                        temporary = e.temporary;
                        break;
                    }
                    got = java.util.Arrays.asList(new Gpt.Translated[group.size()]);
                } catch (RuntimeException e) {
                    error = "Não deu para traduzir agora (" + e.getClass().getSimpleName() + ").";
                    break;
                }
                int ok = 0;
                long now = System.currentTimeMillis();
                for (int i = 0; i < group.size(); i++) {
                    if (got.get(i) != null) {
                        // Os blocos com a frase natural e o "como entender" das partes difíceis
                        db.setExtra(group.get(i).id, "tr", got.get(i).c == null ? null : Gpt.chunksJson(got.get(i).c).toString(), now);
                        db.setExtra(group.get(i).id, "nt", Gpt.notesJson(got.get(i).n).toString(), now);
                        ok++;
                    } else failed++;
                }
                made += ok;
                // Para estimar quantas frases ainda dá para traduzir com o saldo
                if (ok > 0) prefs.countTranslated(ok, cost[0]);
                k += span;
                done = k;
                main.post(() -> {
                    if (listener != null) listener.onTranslateProgress(done, total);
                });
            }
            if (made > 0) SyncManager.get(app).request(0);
            int m = made, f = failed;
            String err = error;
            boolean kp = keyProblem, passes = temporary;
            boolean stopped = cancel;
            main.post(() -> {
                running = false;
                lastAuto = isAuto;
                lastAlt = alt;
                lastKind = kind != null ? kind : kindOn;
                int missed = isAuto ? settleAuto(todo, stopped, passes, kp) : f;
                if (listener != null) listener.onTranslateFinished(m, missed, todo.size(), stopped, err, kp);
                // Frases novas que chegaram enquanto a tradução pelo botão andava
                if (!isAuto) kickAuto();
            });
        });
        return true;
    }

    /** Cada linha do seu jeito: a tradução, a definição em inglês ou a estrutura em partes. Se um dos pedidos falhar, vale o que o outro trouxe. */
    private static List<Gpt.Translated> explain(String key, List<String> lines, List<Gpt.Previous> prev, List<Integer> kinds, String level,
                                                OpenAi.UsageListener usage) throws OpenAi.AiException {
        return Gpt.eachLine(lines, i -> {
            List<String> one = java.util.Collections.singletonList(lines.get(i));
            int kind = kinds.get(i);
            return (kind == DEF ? Gpt.defineLines(key, one, level, usage)
                    : kind == PARTS ? Gpt.partsLines(key, one, level, usage)
                    : Gpt.translateLines(key, one, prev == null ? null : java.util.Collections.singletonList(prev.get(i)), level, usage)).get(0);
        });
    }

    /** Resposta do "Entender significado" (na linha principal). */
    public interface UnderstandCallback {
        void onUnderstood(Gpt.Understood got, String error, boolean keyProblem);
    }

    /**
     * Selecionador de contexto: explica a parte selecionada (start..end no texto da frase), no idioma
     * escolhido nas configurações; com grammar, explica a gramática dela. Não guarda nada: a explicação aparece num pop-up.
     */
    public void understand(Phrase p, int start, int end, boolean grammar, UnderstandCallback cb) {
        Prefs prefs = Prefs.get(app);
        String key = prefs.gptKey();
        String lang = prefs.ctxLang();
        String text = SpanCodec.decode(p.content).toString();
        quick.execute(() -> {
            Gpt.Understood got = null;
            String error = null;
            boolean keyProblem = false;
            try {
                got = Gpt.understand(key, text, start, end, lang, prefs.level(), grammar, usage(null));
            } catch (OpenAi.AiException e) {
                error = e.getMessage();
                keyProblem = e.keyProblem;
            } catch (RuntimeException e) {
                error = "Não deu para explicar agora (" + e.getClass().getSimpleName() + ").";
            }
            Gpt.Understood g = got;
            String err = error;
            boolean kp = keyProblem;
            main.post(() -> cb.onUnderstood(g, err, kp));
        });
    }

    /** Resposta do gerador de exemplos (na linha principal): os exemplos, ou o erro. */
    public interface ExamplesCallback {
        void onExamples(Examples.Result got, String error, boolean keyProblem);
    }

    /** Gerador de exemplos de uso: tudo vai e volta em inglês. Não guarda nada. */
    public void examples(String term, String def, int n, ExamplesCallback cb) {
        String key = Prefs.get(app).gptKey();
        io.execute(() -> {
            Examples.Result got = null;
            String error = null;
            boolean keyProblem = false;
            try {
                got = Gpt.examples(key, term, def, n, Prefs.get(app).level(), usage(null));
            } catch (OpenAi.AiException e) {
                error = e.getMessage();
                keyProblem = e.keyProblem;
            } catch (RuntimeException e) {
                error = "Não deu para gerar os exemplos agora (" + e.getClass().getSimpleName() + ").";
            }
            Examples.Result g = got;
            String err = error;
            boolean kp = keyProblem;
            main.post(() -> cb.onExamples(g, err, kp));
        });
    }

    public interface LineCallback {
        void onLine(Gpt.Translated got, String error, boolean keyProblem);
    }

    /** Tradução linha a linha de um exemplo do gerador (não fica guardada: só aparece embaixo dele). */
    public void translateLine(String line, LineCallback cb) {
        String key = Prefs.get(app).gptKey();
        io.execute(() -> {
            Gpt.Translated got = null;
            String error = null;
            boolean keyProblem = false;
            try {
                List<Gpt.Translated> r = Gpt.translateLines(key, java.util.Collections.singletonList(line), null, Prefs.get(app).level(), usage(null));
                got = r.isEmpty() ? null : r.get(0);
                if (got == null) error = "A tradução não veio. Tente de novo.";
            } catch (OpenAi.AiException e) {
                error = e.getMessage();
                keyProblem = e.keyProblem;
            } catch (RuntimeException e) {
                error = "Não deu para traduzir o exemplo agora (" + e.getClass().getSimpleName() + ").";
            }
            Gpt.Translated g = got;
            String err = error;
            boolean kp = keyProblem;
            main.post(() -> cb.onLine(g, err, kp));
        });
    }

    /** O meaning do que está em negrito ou sublinhado na frase. */
    public void meaning(Phrase p) {
        meaningFor = p.id;
        String key = Prefs.get(app).gptKey();
        io.execute(() -> {
            String error = null;
            boolean keyProblem = false;
            try {
                List<Gpt.Meaning> m = Gpt.meaning(key, p.content, Prefs.get(app).level(), usage(null));
                PhraseDb.get(app).setExtra(p.id, "mn", Gpt.meaningJson(m).toString(), System.currentTimeMillis());
                SyncManager.get(app).request(0);
            } catch (OpenAi.AiException e) {
                error = e.getMessage();
                keyProblem = e.keyProblem;
            } catch (RuntimeException e) {
                error = "Não deu para pedir o meaning agora (" + e.getClass().getSimpleName() + ").";
            }
            String err = error;
            boolean kp = keyProblem;
            main.post(() -> {
                meaningFor = -1;
                if (listener != null) listener.onMeaningFinished(p.id, err, kp);
            });
        });
    }
}
