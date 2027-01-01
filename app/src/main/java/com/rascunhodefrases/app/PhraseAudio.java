package com.rascunhodefrases.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Áudio das frases (ElevenLabs): gera, guarda e toca. Cada frase vira um mp3 com o texto no nome, na
 * pasta escolhida nas configurações (ou dentro do app, até escolher), então cada frase gasta
 * créditos do ElevenLabs só na primeira vez. Respostas sempre na thread principal.
 */
public final class PhraseAudio {
    public interface Done<T> {
        /** {@code error} é null quando deu certo. */
        void done(T value, String error, boolean keyProblem);
    }

    public interface PlayListener {
        /** O áudio ainda não existia e está sendo gerado. */
        default void onLoading() {
        }

        void onStart();

        void onStop();

        /** Tocou até o fim (parar antes chama só {@link #onStop()}). */
        default void onFinished() {
            onStop();
        }

        void onError(String error);
    }

    public interface BatchListener {
        void onProgress(int done, int total);

        /** {@code folderProblem}: não deu para gravar na pasta dos áudios (escolher outra). */
        void onFinished(int made, int missing, boolean cancelled, String error, boolean keyProblem, boolean folderProblem);

        /** A lista de áudios da pasta mudou (releu a pasta ou trocou de pasta). */
        default void onFilesChanged() {
        }
    }

    private static PhraseAudio instance;

    private final Context app;
    private final Prefs prefs;
    /** Dentro do app: a pasta até escolher outra, e onde ficavam os áudios antigos (com um código no nome). */
    private final File inAppDir, cacheDir;
    /** Tempo de cada palavra dos áudios gerados com a função de teste ligada (aba de treino). */
    private final File timesDir;
    private volatile AudioStore store;
    /** Os áudios que estão na pasta (lidos fora da thread principal, para o alto-falante saber se falta algum). */
    private volatile Set<String> names = ConcurrentHashMap.newKeySet();
    /** Gravados desde que a pasta começou a ser relida (para não sumirem da lista). */
    private final Set<String> recent = ConcurrentHashMap.newKeySet();
    private volatile boolean folderOk = true;
    /** Um para tocar e escolher voz, outro para baixar todas: ouvir não espera o download. */
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService batchWorker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    ElevenLabs.Http http = new ElevenLabs.HttpTransport();

    private MediaPlayer player;
    private boolean started;
    private PlayListener playing;
    private Object playingTag;
    private int playToken;

    private volatile boolean cancel;
    private boolean batchRunning;
    private int batchDone, batchTotal;
    private BatchListener batchListener;

    public static synchronized PhraseAudio get(Context c) {
        if (instance == null) instance = new PhraseAudio(c.getApplicationContext());
        return instance;
    }

    private PhraseAudio(Context c) {
        app = c;
        prefs = Prefs.get(c);
        inAppDir = new File(c.getFilesDir(), "audio");
        timesDir = new File(c.getFilesDir(), "timings");
        cacheDir = c.getCacheDir();
        store = storeFor(prefs.audioFolder());
        refresh();
    }

    private AudioStore storeFor(String folder) {
        if (folder != null && !folder.isEmpty()) {
            try {
                return new AudioStore.Tree(app, Uri.parse(folder));
            } catch (IllegalArgumentException e) {
                // endereço que não é de pasta: fica dentro do app
            }
        }
        return new AudioStore.Files(inAppDir);
    }

    /** A pasta de dentro do app (para os testes). */
    File inAppDir() {
        return inAppDir;
    }

    /** Ligado nas configurações, com chave e voz. */
    public boolean on() {
        return prefs.ttsOn();
    }

    /** Nome do arquivo do áudio da frase, com a voz de agora. */
    public String fileName(String text) {
        return ElevenLabs.audioFileName(prefs.ttsVoiceId(), text);
    }

    public boolean has(String text) {
        return !prefs.ttsVoiceId().isEmpty() && names.contains(fileName(text));
    }

    /** O mp3 da frase, com a voz de agora (lê o arquivo: chame fora da thread principal). */
    byte[] bytes(String text) throws IOException {
        return store.read(fileName(text));
    }

    /** Os áudios estão dentro do app (nenhuma pasta escolhida)? */
    public boolean inApp() {
        return store instanceof AudioStore.Files;
    }

    /** A pasta escolhida respondeu da última vez que foi lida? (pode ter sido apagada ou perdido o acesso) */
    public boolean folderOk() {
        return folderOk;
    }

    /** Nome da pasta para mostrar nas configurações. */
    public String folderLabel() {
        if (inApp()) return "Dentro do app";
        String l = prefs.audioFolderLabel();
        return l.isEmpty() ? "Pasta escolhida" : l;
    }

    /** Endereço da pasta escolhida (para abrir no app de arquivos), ou null dentro do app. */
    public Uri folderUri() {
        AudioStore s = store;
        return s instanceof AudioStore.Tree ? ((AudioStore.Tree) s).tree : null;
    }

    private String folderError() {
        return inApp() ? "Não deu para guardar o áudio neste celular. Veja se tem espaço livre."
                : "Não deu para salvar o áudio na pasta “" + folderLabel() + "”. Escolha a pasta de novo em Configurações → Áudio das frases.";
    }

    /** Relê a pasta (dá para apagar ou copiar áudios por fora, no app de arquivos). */
    public void refresh() {
        refresh(null);
    }

    /** Relê a pasta; {@code after} roda na thread principal quando terminar. */
    public void refresh(Runnable after) {
        AudioStore s = store;
        worker.execute(() -> {
            recent.clear();
            Set<String> found = ConcurrentHashMap.newKeySet();
            boolean ok = true;
            try {
                found.addAll(s.list());
            } catch (IOException | RuntimeException e) {
                ok = false;
            }
            final boolean fOk = ok;
            main.post(() -> {
                if (store == s) {
                    found.addAll(recent);
                    names = found;
                    folderOk = fOk;
                    if (batchListener != null) batchListener.onFilesChanged();
                }
                if (after != null) after.run();
            });
        });
    }

    private void saved(String name) {
        recent.add(name);
        names.add(name);
    }

    /**
     * Traz para a pasta o áudio guardado do jeito antigo (dentro do app, com um código no nome),
     * sem gastar créditos de novo.
     */
    private boolean adoptOld(AudioStore s, String voice, String text, String name) throws IOException {
        File old = new File(inAppDir, ElevenLabs.audioKey(voice, text) + ".mp3");
        if (old.length() == 0) return false;
        if (s instanceof AudioStore.Files && ((AudioStore.Files) s).dir.equals(inAppDir)) {
            if (!old.renameTo(new File(inAppDir, name))) throw new IOException("não deu para renomear");
        } else {
            byte[] bytes;
            try (java.io.InputStream in = new java.io.FileInputStream(old)) {
                bytes = AudioStore.readAll(in);
            }
            s.write(name, bytes);
            //noinspection ResultOfMethodCallIgnored
            old.delete();
        }
        return true;
    }

    /** Garante o áudio da frase na pasta: já existe, vem do jeito antigo ou é gerado agora. */
    private void ensure(AudioStore s, String key, String voice, String text, String name, Runnable beforeSpeak)
            throws ElevenLabs.TtsException, IOException {
        if (s.has(name) || adoptOld(s, voice, text, name)) {
            saved(name);
            return;
        }
        if (!s.ready()) throw new IOException("pasta indisponível");
        if (beforeSpeak != null) beforeSpeak.run();
        byte[] audio;
        if (prefs.wordHighlight()) {
            // Função de teste: o mesmo áudio, com o tempo de cada palavra para o treino
            ElevenLabs.Timed r = ElevenLabs.speakWithTimes(http, key, voice, text);
            audio = r.audio;
            int[][] times = Training.timesFromAlignment(ElevenLabs.spokenText(text), r.alignment);
            if (times != null) writeTimes(voice, text, times);
        } else {
            audio = ElevenLabs.speak(http, key, voice, text);
        }
        try {
            s.write(name, audio);
        } catch (RuntimeException e) {
            throw new IOException(e);
        }
        saved(name);
    }

    private File timesFile(String voice, String text) {
        return new File(timesDir, ElevenLabs.audioKey(voice, text) + ".json");
    }

    private void writeTimes(String voice, String text, int[][] times) {
        try {
            write(timesFile(voice, text), new org.json.JSONObject().put("w", Training.timesToJson(times)).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException | org.json.JSONException e) {
            // sem os tempos, o treino estima
        }
    }

    /** O tempo de cada palavra do áudio da frase (com a voz de agora), se foi guardado; senão null. */
    public int[][] wordTimes(String text) {
        File f = timesFile(prefs.ttsVoiceId(), text);
        if (f.length() == 0 || f.length() > 200_000) return null;
        try (java.io.InputStream in = new java.io.FileInputStream(f)) {
            String json = new String(AudioStore.readAll(in), java.nio.charset.StandardCharsets.UTF_8);
            return Training.cleanTimes(new org.json.JSONObject(json).optJSONArray("w"));
        } catch (IOException | org.json.JSONException e) {
            return null;
        }
    }

    /** Onde o áudio que está tocando está (ms), ou -1. */
    public int positionMs() {
        if (player == null || !started) return -1;
        try {
            return player.getCurrentPosition();
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /** Duração do áudio que está tocando (ms), ou -1. */
    public int durationMs() {
        if (player == null || !started) return -1;
        try {
            int d = player.getDuration();
            return d > 0 ? d : -1;
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /** Todas as frases já têm áudio (com a voz de agora)? */
    public boolean allCached(List<String> texts) {
        if (texts.isEmpty()) return false;
        for (String t : texts) if (!has(t)) return false;
        return true;
    }

    // ---------- Chave e vozes ----------

    /** Confere a chave pedindo as vozes da conta (as mesmas da tela de escolher voz). */
    public void checkKey(String key, Done<List<ElevenLabs.Voice>> cb) {
        worker.execute(() -> {
            try {
                List<ElevenLabs.Voice> v = ElevenLabs.listVoices(http, key);
                main.post(() -> cb.done(v, null, false));
            } catch (ElevenLabs.TtsException e) {
                main.post(() -> cb.done(null, e.getMessage(), e.keyProblem));
            }
        });
    }

    public void voices(Done<List<ElevenLabs.Voice>> cb) {
        checkKey(prefs.elevenKey(), cb);
    }

    public void library(String query, int page, Done<ElevenLabs.Page> cb) {
        String key = prefs.elevenKey();
        worker.execute(() -> {
            try {
                ElevenLabs.Page p = ElevenLabs.searchLibrary(http, key, query, page);
                main.post(() -> cb.done(p, null, false));
            } catch (ElevenLabs.TtsException e) {
                main.post(() -> cb.done(null, e.getMessage(), e.keyProblem));
            }
        });
    }

    /** Escolhe a voz. Uma voz da biblioteca entra na sua conta do ElevenLabs para poder ser usada. */
    public void pick(ElevenLabs.Voice v, Done<String> cb) {
        String key = prefs.elevenKey();
        worker.execute(() -> {
            try {
                String id = v.fromLibrary() && !v.added ? ElevenLabs.addLibraryVoice(http, key, v.ownerId, v.id, v.name) : v.id;
                main.post(() -> {
                    prefs.setTtsVoice(id, v.name);
                    cb.done(id, null, false);
                });
            } catch (ElevenLabs.TtsException e) {
                main.post(() -> cb.done(null, e.getMessage(), e.keyProblem));
            }
        });
    }

    // ---------- Tocar ----------

    public boolean isPlaying(Object tag) {
        return player != null && tag != null && tag.equals(playingTag);
    }

    /** Toca o áudio da frase; se ainda não existe, gera antes. Tocar de novo a mesma frase para. */
    public void play(String text, Object tag, PlayListener l) {
        stop();
        String voice = prefs.ttsVoiceId();
        String key = prefs.elevenKey();
        String name = ElevenLabs.audioFileName(voice, text);
        AudioStore s = store;
        int token = ++playToken;
        if (names.contains(name) && s.has(name)) {
            playStored(s, name, tag, l, token);
            return;
        }
        worker.execute(() -> {
            try {
                ensure(s, key, voice, text, name, () -> main.post(() -> {
                    if (token == playToken) l.onLoading();
                }));
                main.post(() -> {
                    if (token == playToken) playStored(s, name, tag, l, token);
                    if (batchListener != null) batchListener.onFilesChanged();
                });
            } catch (ElevenLabs.TtsException e) {
                main.post(() -> l.onError(e.getMessage()));
            } catch (IOException e) {
                String msg = folderError();
                main.post(() -> l.onError(msg));
            }
        });
    }

    /** Deixa o áudio pronto sem tocar (para ir ao Anki): se ainda não existe, é gerado agora. */
    void prepare(String text, Done<Boolean> cb) {
        String voice = prefs.ttsVoiceId();
        String key = prefs.elevenKey();
        String name = ElevenLabs.audioFileName(voice, text);
        AudioStore s = store;
        worker.execute(() -> {
            try {
                ensure(s, key, voice, text, name, null);
                main.post(() -> cb.done(true, null, false));
            } catch (ElevenLabs.TtsException e) {
                main.post(() -> cb.done(null, e.getMessage(), e.keyProblem));
            } catch (IOException e) {
                String msg = folderError();
                main.post(() -> cb.done(null, msg, false));
            }
        });
    }

    /** Toca a prévia de uma voz (o exemplo que o ElevenLabs guarda). */
    public void preview(ElevenLabs.Voice v, PlayListener l) {
        stop();
        int token = ++playToken;
        l.onLoading();
        worker.execute(() -> {
            try {
                byte[] audio = ElevenLabs.fetchPreview(http, v.preview);
                File f = new File(cacheDir, "previa-voz.mp3");
                write(f, audio);
                main.post(() -> {
                    if (token == playToken) playWith(mp -> mp.setDataSource(f.getAbsolutePath()), "preview:" + v.id, l, token, null);
                });
            } catch (ElevenLabs.TtsException e) {
                main.post(() -> l.onError(e.getMessage()));
            } catch (IOException e) {
                main.post(() -> l.onError("Prévia indisponível."));
            }
        });
    }

    private interface Source {
        void set(MediaPlayer mp) throws IOException;
    }

    private void playStored(AudioStore s, String name, Object tag, PlayListener l, int token) {
        // Não tocou: o arquivo pode ter sido apagado por fora; relê a pasta para gerar de novo
        playWith(mp -> s.setDataSource(app, mp, name), tag, l, token, this::refresh);
    }

    private void playWith(Source src, Object tag, PlayListener l, int token, Runnable onFail) {
        MediaPlayer mp = new MediaPlayer();
        player = mp;
        playing = l;
        playingTag = tag;
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            src.set(mp);
            mp.setOnPreparedListener(p -> {
                if (player != p || token != playToken) return;
                p.start();
                started = true;
                l.onStart();
            });
            mp.setOnCompletionListener(p -> {
                if (player != p) return;
                playToken++;
                release();
                l.onFinished();
            });
            mp.setOnErrorListener((p, what, extra) -> {
                if (player == p) {
                    release();
                    if (onFail != null) onFail.run();
                    l.onError("Não deu para tocar o áudio.");
                }
                return true;
            });
            mp.prepareAsync();
        } catch (IOException | RuntimeException e) {
            release();
            if (onFail != null) onFail.run();
            l.onError("Não deu para tocar o áudio.");
        }
    }

    private void release() {
        MediaPlayer mp = player;
        player = null;
        started = false;
        playing = null;
        playingTag = null;
        if (mp != null) {
            try {
                mp.release();
            } catch (RuntimeException ignored) {
                // já liberado
            }
        }
    }

    /** Para o que estiver tocando (e avisa quem pediu). */
    public void stop() {
        playToken++;
        PlayListener l = playing;
        if (player == null) return;
        try {
            if (player.isPlaying()) player.stop();
        } catch (RuntimeException ignored) {
            // ainda preparando
        }
        release();
        if (l != null) l.onStop();
    }

    // ---------- Baixar o áudio de todas as frases ----------

    public boolean batchRunning() {
        return batchRunning;
    }

    public int batchDone() {
        return batchDone;
    }

    public int batchTotal() {
        return batchTotal;
    }

    /** Quem mostra o progresso (a tela inicial, enquanto está aberta). */
    public void setBatchListener(BatchListener l) {
        batchListener = l;
    }

    public void cancelBatch() {
        cancel = true;
    }

    /**
     * Gera o áudio de cada frase que ainda não tem, uma de cada vez. Nada é apagado: a pasta é sua
     * (os áudios de frases aprendidas ou apagadas continuam lá).
     */
    public void downloadAll(List<String> rawTexts) {
        if (batchRunning) return;
        String voice = prefs.ttsVoiceId();
        String key = prefs.elevenKey();
        AudioStore s = store;
        Set<String> uniq = new LinkedHashSet<>();
        for (String t : rawTexts) {
            String sp = ElevenLabs.spokenText(t);
            if (!sp.isEmpty()) uniq.add(sp);
        }
        List<String> missing = new ArrayList<>();
        for (String t : uniq) if (!names.contains(ElevenLabs.audioFileName(voice, t))) missing.add(t);
        batchRunning = true;
        cancel = false;
        batchDone = 0;
        batchTotal = missing.size();
        if (batchListener != null) batchListener.onProgress(0, batchTotal);
        batchWorker.execute(() -> {
            int made = 0;
            String error = null;
            boolean keyProblem = false, folderProblem = false;
            for (String t : missing) {
                if (cancel) break;
                try {
                    ensure(s, key, voice, t, ElevenLabs.audioFileName(voice, t), null);
                } catch (ElevenLabs.TtsException e) {
                    error = e.getMessage();
                    keyProblem = e.keyProblem;
                    break;
                } catch (IOException e) {
                    error = folderError();
                    folderProblem = true;
                    break;
                }
                made++;
                final int done = made;
                main.post(() -> {
                    batchDone = done;
                    if (batchListener != null) batchListener.onProgress(done, missing.size());
                });
            }
            final int fMade = made;
            final String fError = error;
            final boolean fKey = keyProblem, fFolder = folderProblem;
            final boolean cancelled = cancel;
            main.post(() -> {
                batchRunning = false;
                if (batchListener != null) batchListener.onFinished(fMade, missing.size(), cancelled, fError, fKey, fFolder);
            });
        });
    }

    // ---------- Pasta dos áudios ----------

    /**
     * Troca a pasta dos áudios ({@code folder} null = dentro do app) e leva para ela os áudios que já
     * existem. Os que já estavam na pasta nova ficam como estão. Responde quantos foram.
     */
    public void setFolder(Uri folder, Done<Integer> cb) {
        if (batchRunning) {
            cb.done(null, "Espere terminar de baixar os áudios para trocar a pasta.", false);
            return;
        }
        AudioStore from = store;
        AudioStore to;
        try {
            to = folder == null ? new AudioStore.Files(inAppDir) : new AudioStore.Tree(app, folder);
        } catch (IllegalArgumentException e) {
            cb.done(null, "Essa pasta não pode ser usada. Escolha outra.", false);
            return;
        }
        worker.execute(() -> {
            Set<String> there = ConcurrentHashMap.newKeySet();
            try {
                there.addAll(to.list());
                // Confere se dá para gravar mesmo (algumas pastas só deixam ler)
                if (to instanceof AudioStore.Tree) {
                    String probe = ".rascunho-teste.tmp";
                    to.write(probe, new byte[]{0});
                    to.delete(probe);
                }
            } catch (IOException | RuntimeException e) {
                main.post(() -> cb.done(null, "Não dá para salvar arquivos nessa pasta. Escolha outra.", false));
                return;
            }
            int moved = 0;
            if (!from.same(to)) {
                Set<String> here;
                try {
                    here = from.list();
                } catch (IOException | RuntimeException e) {
                    here = new LinkedHashSet<>();
                }
                for (String n : here) {
                    if (there.contains(n)) continue;
                    try {
                        to.write(n, from.read(n));
                        from.delete(n);
                        there.add(n);
                        moved++;
                    } catch (IOException | RuntimeException e) {
                        // fica na pasta antiga
                    }
                }
            }
            String label = to instanceof AudioStore.Tree ? ((AudioStore.Tree) to).label() : "";
            final int fMoved = moved;
            main.post(() -> {
                prefs.setAudioFolder(folder == null ? "" : folder.toString(), label);
                store = to;
                names = there;
                folderOk = true;
                if (batchListener != null) batchListener.onFilesChanged();
                cb.done(fMoved, null, false);
            });
        });
    }

    private static void write(File f, byte[] bytes) throws IOException {
        File parent = f.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("sem pasta");
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream os = new FileOutputStream(tmp)) {
            os.write(bytes);
        }
        if (!tmp.renameTo(f)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("não deu para gravar");
        }
    }
}
