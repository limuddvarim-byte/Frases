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
    /** Frases novas esperando a tradução automática (só na linha principal). */
    private final java.util.LinkedHashSet<Long> autoPending = new java.util.LinkedHashSet<>();
    private volatile int done, total;
    private volatile long meaningFor = -1;

    private GptJobs(Context app) {
        this.app = app;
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
        autoPending.add(id);
        kickAuto();
    }

    private void kickAuto() {
        if (running || autoPending.isEmpty()) return;
        List<Phrase> list = new ArrayList<>();
        PhraseDb db = PhraseDb.get(app);
        for (long id : autoPending) {
            Phrase p = db.find(id);
            if (p != null) list.add(p);
        }
        autoPending.clear();
        if (list.isEmpty() || !Prefs.get(app).translateAuto()) return;
        translate(list, false, true);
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

    private boolean translate(List<Phrase> phrases, boolean force, boolean isAuto) {
        return translate(phrases, force, isAuto, false);
    }

    private boolean translate(List<Phrase> phrases, boolean force, boolean isAuto, boolean alt) {
        if (running) return false;
        auto = isAuto;
        List<Phrase> todo = new ArrayList<>();
        PhraseDb store = PhraseDb.get(app);
        for (Phrase shown : phrases) {
            // Do banco, não da tela: a lista na tela pode estar desatualizada
            Phrase p = store.find(shown.id);
            if (p == null || p.status != Phrase.ACTIVE || (!force && p.tr != null)) continue;
            if (AiPrompts.oneLine(p.plain != null ? p.plain : SpanCodec.plain(p.content)).isEmpty()) continue;
            todo.add(p);
        }
        running = true;
        cancel = false;
        done = 0;
        total = todo.size();
        String key = Prefs.get(app).gptKey();
        io.execute(() -> {
            int made = 0, failed = 0;
            String error = null;
            boolean keyProblem = false;
            PhraseDb db = PhraseDb.get(app);
            Prefs prefs = Prefs.get(app);
            for (int k = 0; k < todo.size() && !cancel; ) {
                int span = Math.min(Gpt.BATCH, todo.size() - k);
                // Lê de novo antes de mandar: a frase pode ter sido traduzida (ou apagada) no meio do
                // caminho, por exemplo pela sincronização. Assim nada já traduzido vai de novo ao ChatGPT.
                List<Phrase> group = new ArrayList<>();
                for (Phrase p : todo.subList(k, k + span)) {
                    Phrase now = db.find(p.id);
                    if (now != null && now.status == Phrase.ACTIVE && (force || now.tr == null)) group.add(now);
                }
                if (group.isEmpty()) {
                    k += span;
                    done = k;
                    continue;
                }
                List<String> lines = new ArrayList<>();
                List<Gpt.Previous> prev = alt ? new ArrayList<>() : null;
                for (Phrase p : group) {
                    lines.add(Gpt.lineFor(p.content));
                    // Outra tradução: vai junto a que a pessoa já tem, para o ChatGPT não repetir
                    if (prev != null) prev.add(Gpt.previousOf(Gpt.chunksFrom(p.tr)));
                }
                double[] cost = {0};
                List<Gpt.Translated> got;
                try {
                    got = Gpt.translateLines(key, lines, prev, prefs.level(), usage(cost));
                } catch (OpenAi.AiException e) {
                    // As respostas vieram cortadas: estas ficam sem tradução, e as próximas continuam
                    if (!e.retry) {
                        error = e.getMessage();
                        keyProblem = e.keyProblem;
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
                        db.setExtra(group.get(i).id, "tr", Gpt.chunksJson(got.get(i).c).toString(), now);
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
            boolean kp = keyProblem;
            boolean stopped = cancel;
            main.post(() -> {
                running = false;
                lastAuto = isAuto;
                lastAlt = alt;
                if (listener != null) listener.onTranslateFinished(m, f, todo.size(), stopped, err, kp);
                // Frases novas que chegaram enquanto esta tradução andava
                kickAuto();
            });
        });
        return true;
    }

    /** Resposta do "Entender significado" (na linha principal). */
    public interface UnderstandCallback {
        void onUnderstood(Gpt.Understood got, String error, boolean keyProblem);
    }

    /**
     * Selecionador de contexto: explica a parte selecionada (start..end no texto da frase), no idioma
     * escolhido nas configurações. Não guarda nada: a explicação aparece num pop-up.
     */
    public void understand(Phrase p, int start, int end, UnderstandCallback cb) {
        Prefs prefs = Prefs.get(app);
        String key = prefs.gptKey();
        String lang = prefs.ctxLang();
        String text = SpanCodec.decode(p.content).toString();
        quick.execute(() -> {
            Gpt.Understood got = null;
            String error = null;
            boolean keyProblem = false;
            try {
                got = Gpt.understand(key, text, start, end, lang, prefs.level(), usage(null));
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
                got = Gpt.examples(key, term, def, n, usage(null));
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
