package com.rascunhodefrases.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.provider.DocumentsContract;

/**
 * Escolher a pasta dos áudios das frases (o seletor de pastas do Android) e abrir a pasta no app de
 * arquivos. Usado nas configurações e na primeira vez que baixa os áudios.
 */
final class AudioFolder {
    private AudioFolder() {
    }

    /** Onde o seletor de pastas começa: a pasta Música do celular. */
    static Uri startAt() {
        return DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Music");
    }

    /**
     * Guarda o acesso à pasta escolhida (vale depois de reiniciar o celular) e leva para ela os
     * áudios que já existem. {@code after} roda quando terminar (com sucesso ou não).
     */
    static void use(Activity a, Uri tree, Runnable after) {
        if (tree == null) {
            if (after != null) after.run();
            return;
        }
        int rw = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        try {
            a.getContentResolver().takePersistableUriPermission(tree, rw);
        } catch (RuntimeException e) {
            // sem acesso permanente: a gravação logo abaixo avisa se não der
        }
        PhraseAudio audio = PhraseAudio.get(a);
        Uri old = audio.folderUri();
        Ui.pill(a, "Levando os áudios para a pasta…", R.drawable.ic_folder);
        audio.setFolder(tree, (moved, error, k) -> {
            if (error != null) {
                Ui.pill(a, error, R.drawable.ic_folder);
            } else {
                release(a, old, tree);
                Ui.pill(a, moved != null && moved > 0
                        ? "Áudios em " + audio.folderLabel() + " · " + moved + (moved == 1 ? " áudio foi para lá" : " áudios foram para lá")
                        : "Os áudios vão ficar em " + audio.folderLabel(), R.drawable.ic_folder);
            }
            if (after != null) after.run();
        });
    }

    /** Volta a guardar dentro do app (leva os áudios junto). */
    static void useInApp(Activity a, Runnable after) {
        PhraseAudio audio = PhraseAudio.get(a);
        Uri old = audio.folderUri();
        audio.setFolder(null, (moved, error, k) -> {
            if (error != null) {
                Ui.pill(a, error, R.drawable.ic_folder);
            } else {
                release(a, old, null);
                Ui.pill(a, moved != null && moved > 0
                        ? "Áudios dentro do app · " + moved + (moved == 1 ? " áudio voltou" : " áudios voltaram")
                        : "Os áudios vão ficar dentro do app", R.drawable.ic_folder);
            }
            if (after != null) after.run();
        });
    }

    /** Devolve o acesso à pasta antiga (o Android limita quantas pastas um app guarda). */
    private static void release(Activity a, Uri old, Uri now) {
        if (old == null || old.equals(now)) return;
        try {
            a.getContentResolver().releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (RuntimeException ignored) {
            // já não tinha
        }
    }

    /** Abre a pasta escolhida no app de arquivos do celular. */
    static void open(Activity a) {
        PhraseAudio audio = PhraseAudio.get(a);
        Uri tree = audio.folderUri();
        if (tree == null) {
            Ui.pill(a, "Os áudios estão dentro do app. Escolha uma pasta para ver os arquivos.", R.drawable.ic_folder);
            return;
        }
        Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        Intent view = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(doc, DocumentsContract.Document.MIME_TYPE_DIR)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            a.startActivity(view);
        } catch (ActivityNotFoundException | SecurityException e) {
            Ui.pill(a, "Abra o app Arquivos e vá até " + audio.folderLabel(), R.drawable.ic_folder);
        }
    }
}
