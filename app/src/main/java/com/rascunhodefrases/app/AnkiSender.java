package com.rascunhodefrases.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Monta o pacote do Anki com as frases traduzidas, fora da thread principal, e abre no AnkiDroid. */
final class AnkiSender {
    static final String ANKIDROID = "com.ichi2.anki";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    private AnkiSender() {
    }

    interface Done {
        /** Na thread principal. silent = quantos cards foram sem áudio; error = null quando deu certo. */
        void done(File file, int cards, int silent, String error);
    }

    static void build(Context c, List<Phrase> phrases, boolean withAudio, Done cb) {
        Context app = c.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        PhraseAudio audio = PhraseAudio.get(app);
        Prefs prefs = Prefs.get(app);
        String voice = prefs.ttsVoiceId();
        IO.execute(() -> {
            try {
                List<AnkiPackage.Card> cards = new ArrayList<>();
                List<AnkiPackage.Media> media = new ArrayList<>();
                java.util.Set<String> added = new java.util.HashSet<>();
                int silent = 0;
                for (Phrase p : phrases) {
                    String text = textOf(p);
                    String name = "";
                    if (withAudio && audio.has(text)) {
                        name = "rascunho-" + ElevenLabs.audioKey(voice, text) + ".mp3";
                        if (added.add(name)) media.add(new AnkiPackage.Media(name, () -> audio.bytes(text)));
                    } else silent++;
                    cards.add(AnkiPackage.cardOf(p, name));
                }
                org.json.JSONObject sent = prefs.ankiSent();
                AnkiPackage.stamp(cards, sent, System.currentTimeMillis() / 1000);
                File dir = new File(app.getCacheDir(), "anki");
                // O pacote do envio anterior já foi importado
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) f.delete();
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("sem espaço");
                File file = new File(dir, "Rascunho de Frases " + System.currentTimeMillis() + ".apkg");
                AnkiPackage.write(file, cards, media, System.currentTimeMillis());
                prefs.setAnkiSent(sent);
                int s = silent;
                main.post(() -> cb.done(file, cards.size(), s, null));
            } catch (IOException | RuntimeException e) {
                main.post(() -> cb.done(null, 0, 0, "Não deu para montar os cards do Anki. Veja se o celular tem espaço livre."));
            }
        });
    }

    static String textOf(Phrase p) {
        return p.plain != null ? p.plain : SpanCodec.plain(p.content);
    }

    /** Abre o pacote no AnkiDroid, que pergunta se é para importar. false = não está instalado. */
    static boolean open(Activity a, File file) {
        Intent i = new Intent(Intent.ACTION_VIEW)
                .setPackage(ANKIDROID)
                .setDataAndType(uri(a, file), "application/apkg")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        return start(a, i);
    }

    /** Sem o AnkiDroid: manda o arquivo para outro lugar (Drive, e-mail...), para importar no Anki depois. */
    static boolean share(Activity a, File file) {
        Uri uri = uri(a, file);
        Intent i = new Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri("", uri));
        return start(a, Intent.createChooser(i, "Enviar o arquivo do Anki"));
    }

    /** A página do AnkiDroid na loja. */
    static boolean store(Activity a) {
        return start(a, new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + ANKIDROID)));
    }

    private static Uri uri(Context c, File f) {
        return FileProvider.getUriForFile(c, c.getPackageName() + ".files", f);
    }

    private static boolean start(Activity a, Intent i) {
        App.skipNextLock = true;
        try {
            a.startActivity(i);
            return true;
        } catch (RuntimeException e) {
            App.skipNextLock = false;
            return false;
        }
    }
}
