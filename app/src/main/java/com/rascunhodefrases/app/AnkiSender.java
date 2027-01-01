package com.rascunhodefrases.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.core.content.FileProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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

    /** Os cards das frases, no baralho escolhido. */
    static void build(Context c, List<Phrase> phrases, boolean withAudio, String deck, Done cb) {
        PhraseAudio audio = PhraseAudio.get(c);
        String voice = Prefs.get(c).ttsVoiceId();
        pack(c, deck, cb, (cards, media) -> {
            Set<String> added = new HashSet<>();
            int silent = 0;
            for (Phrase p : phrases) {
                String text = textOf(p);
                String name = "";
                if (withAudio && audio.has(text)) {
                    name = mediaName(voice, text);
                    if (added.add(name)) media.add(new AnkiPackage.Media(name, () -> audio.bytes(text)));
                } else silent++;
                cards.add(AnkiPackage.cardOf(p, name));
            }
            return silent;
        });
    }

    /** O card de um exemplo do gerador. Vai sempre com o áudio: se a pessoa ainda não ouviu, é gerado agora. */
    static void buildExample(Context c, String term, String ex, Examples.Sense sense, String deck, Done cb) {
        PhraseAudio audio = PhraseAudio.get(c);
        String text = Examples.plain(ex), voice = Prefs.get(c).ttsVoiceId(), mark = Prefs.get(c).examplesMark();
        audio.prepare(text, (ok, error, keyProblem) -> {
            if (error != null) {
                cb.done(null, 0, 0, error);
                return;
            }
            pack(c, deck, cb, (cards, media) -> {
                String name = mediaName(voice, text);
                media.add(new AnkiPackage.Media(name, () -> audio.bytes(text)));
                cards.add(AnkiPackage.exampleCard(term, ex, sense, mark, name));
                return 0;
            });
        });
    }

    private interface Fill {
        /** Põe os cards e os áudios; devolve quantos ficaram sem áudio. */
        int into(List<AnkiPackage.Card> cards, List<AnkiPackage.Media> media);
    }

    private static String mediaName(String voice, String text) {
        return "rascunho-" + ElevenLabs.audioKey(voice, text) + ".mp3";
    }

    private static void pack(Context c, String rawDeck, Done cb, Fill fill) {
        Context app = c.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        Prefs prefs = Prefs.get(app);
        String deck = AnkiPackage.cleanDeck(rawDeck);
        IO.execute(() -> {
            try {
                List<AnkiPackage.Card> cards = new ArrayList<>();
                List<AnkiPackage.Media> media = new ArrayList<>();
                int silent = fill.into(cards, media);
                long now = System.currentTimeMillis();
                org.json.JSONObject sent = prefs.ankiSent();
                AnkiPackage.stamp(cards, sent, now / 1000);
                File dir = new File(app.getCacheDir(), "anki");
                // Os pacotes antigos já foram importados (os de agora há pouco podem estar abertos no AnkiDroid)
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) if (now - f.lastModified() > 3600_000) f.delete();
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("sem espaço");
                File file = new File(dir, "Rascunho de Frases " + now + ".apkg");
                AnkiPackage.write(file, cards, media, now, deck);
                prefs.setAnkiSent(sent);
                prefs.useAnkiDeck(deck);
                main.post(() -> cb.done(file, cards.size(), silent, null));
            } catch (IOException | RuntimeException e) {
                main.post(() -> cb.done(null, 0, 0, "Não deu para montar os cards do Anki. Veja se o celular tem espaço livre."));
            }
        });
    }

    /** O resultado na tela: abre o AnkiDroid ou, sem ele, oferece instalar ou compartilhar o arquivo. */
    static void finish(Activity a, File file, int cards, int silent, String error) {
        if (a.isFinishing() || a.isDestroyed()) return;
        if (error != null) {
            Ui.pill(a, error, R.drawable.ic_send);
            return;
        }
        if (open(a, file)) {
            Ui.pill(a, (cards == 1 ? "1 card" : cards + " cards") + (silent > 0 && silent < cards ? " (" + silent + " sem áudio)" : "")
                    + " no Anki, em “" + Prefs.get(a).ankiDecks().get(0) + "”: confirme a importação", R.drawable.ic_send);
            return;
        }
        new MaterialAlertDialogBuilder(a)
                .setTitle("AnkiDroid não encontrado")
                .setMessage("Instale o AnkiDroid neste celular e envie de novo, ou compartilhe o arquivo para importar no Anki de outro aparelho.")
                .setPositiveButton("Instalar", (d, w) -> store(a))
                .setNeutralButton("Compartilhar arquivo", (d, w) -> share(a, file))
                .setNegativeButton("Agora não", null)
                .show();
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
