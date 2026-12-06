package com.rascunhodefrases.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Áudio das frases (ElevenLabs): gera, guarda e toca. Cada áudio fica num arquivo do app, com o nome
 * tirado da voz e do texto, então cada frase gasta créditos do ElevenLabs só na primeira vez.
 * Respostas sempre na thread principal.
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

        void onError(String error);
    }

    public interface BatchListener {
        void onProgress(int done, int total);

        void onFinished(int made, int missing, boolean cancelled, String error, boolean keyProblem);
    }

    private static PhraseAudio instance;

    private final Prefs prefs;
    private final File dir, cacheDir;
    /** Um para tocar e escolher voz, outro para baixar todas: ouvir não espera o download. */
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService batchWorker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    ElevenLabs.Http http = new ElevenLabs.HttpTransport();

    private MediaPlayer player;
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
        prefs = Prefs.get(c);
        dir = new File(c.getFilesDir(), "audio");
        cacheDir = c.getCacheDir();
    }

    /** Ligado nas configurações, com chave e voz. */
    public boolean on() {
        return prefs.ttsOn();
    }

    File file(String voiceId, String text) {
        return new File(dir, ElevenLabs.audioKey(voiceId, text) + ".mp3");
    }

    public boolean has(String text) {
        String voice = prefs.ttsVoiceId();
        return !voice.isEmpty() && file(voice, text).length() > 0;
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
        File f = file(voice, text);
        int token = ++playToken;
        if (f.length() > 0) {
            playFile(f, tag, l, token);
            return;
        }
        l.onLoading();
        worker.execute(() -> {
            try {
                byte[] audio = ElevenLabs.speak(http, key, voice, text);
                write(f, audio);
                main.post(() -> {
                    if (token == playToken) playFile(f, tag, l, token);
                });
            } catch (ElevenLabs.TtsException e) {
                main.post(() -> l.onError(e.getMessage()));
            } catch (IOException e) {
                main.post(() -> l.onError("Não deu para guardar o áudio neste celular."));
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
                    if (token == playToken) playFile(f, "preview:" + v.id, l, token);
                });
            } catch (ElevenLabs.TtsException e) {
                main.post(() -> l.onError(e.getMessage()));
            } catch (IOException e) {
                main.post(() -> l.onError("Prévia indisponível."));
            }
        });
    }

    private void playFile(File f, Object tag, PlayListener l, int token) {
        MediaPlayer mp = new MediaPlayer();
        player = mp;
        playing = l;
        playingTag = tag;
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            mp.setDataSource(f.getAbsolutePath());
            mp.setOnPreparedListener(p -> {
                if (player != p || token != playToken) return;
                p.start();
                l.onStart();
            });
            mp.setOnCompletionListener(p -> {
                if (player == p) stop();
            });
            mp.setOnErrorListener((p, what, extra) -> {
                if (player == p) {
                    release();
                    l.onError("Não deu para tocar o áudio.");
                }
                return true;
            });
            mp.prepareAsync();
        } catch (IOException | RuntimeException e) {
            release();
            l.onError("Não deu para tocar o áudio.");
        }
    }

    private void release() {
        MediaPlayer mp = player;
        player = null;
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

    /** Gera o áudio de cada frase que ainda não tem, uma de cada vez, e apaga os que não servem mais. */
    public void downloadAll(List<String> rawTexts) {
        if (batchRunning) return;
        String voice = prefs.ttsVoiceId();
        String key = prefs.elevenKey();
        Set<String> uniq = new LinkedHashSet<>();
        for (String t : rawTexts) {
            String s = ElevenLabs.spokenText(t);
            if (!s.isEmpty()) uniq.add(s);
        }
        List<String> texts = new ArrayList<>(uniq);
        List<String> missing = new ArrayList<>();
        for (String t : texts) if (file(voice, t).length() == 0) missing.add(t);
        batchRunning = true;
        cancel = false;
        batchDone = 0;
        batchTotal = missing.size();
        if (batchListener != null) batchListener.onProgress(0, batchTotal);
        batchWorker.execute(() -> {
            int made = 0;
            String error = null;
            boolean keyProblem = false;
            for (String t : missing) {
                if (cancel) break;
                try {
                    write(file(voice, t), ElevenLabs.speak(http, key, voice, t));
                } catch (ElevenLabs.TtsException e) {
                    error = e.getMessage();
                    keyProblem = e.keyProblem;
                    break;
                } catch (IOException e) {
                    error = "Não deu para guardar o áudio neste celular.";
                    break;
                }
                made++;
                final int done = made;
                main.post(() -> {
                    batchDone = done;
                    if (batchListener != null) batchListener.onProgress(done, missing.size());
                });
            }
            if (!cancel && error == null) {
                Set<String> keep = new HashSet<>();
                for (String t : texts) keep.add(ElevenLabs.audioKey(voice, t) + ".mp3");
                prune(keep);
            }
            final int fMade = made;
            final String fError = error;
            final boolean fKey = keyProblem;
            final boolean cancelled = cancel;
            main.post(() -> {
                batchRunning = false;
                if (batchListener != null) batchListener.onFinished(fMade, missing.size(), cancelled, fError, fKey);
            });
        });
    }

    private void prune(Set<String> keep) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.getName().endsWith(".mp3") && !keep.contains(f.getName())) //noinspection ResultOfMethodCallIgnored
                f.delete();
        }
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
