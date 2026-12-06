package com.rascunhodefrases.app;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaPlayer;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Onde ficam os áudios das frases, um mp3 por frase com o texto no nome: dentro do app (até escolher
 * uma pasta) ou numa pasta do celular escolhida nas configurações, pelo seletor de pastas do Android.
 * Tudo aqui lê e grava arquivos: chame fora da thread principal.
 */
abstract class AudioStore {
    /** Os áudios do app que estão na pasta (relê a pasta). */
    abstract Set<String> list() throws IOException;

    /** O áudio está na pasta (pela última leitura ou gravação)? */
    abstract boolean has(String name);

    /** A pasta responde? (conferido antes de gerar um áudio, para não gastar créditos à toa) */
    abstract boolean ready();

    abstract void write(String name, byte[] data) throws IOException;

    abstract byte[] read(String name) throws IOException;

    abstract void delete(String name);

    abstract void setDataSource(Context c, MediaPlayer mp, String name) throws IOException;

    /** O mesmo lugar? (trocar para a mesma pasta não move nada) */
    abstract boolean same(AudioStore other);

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    /** Uma pasta de arquivos comum (a de dentro do app). */
    static final class Files extends AudioStore {
        final File dir;

        Files(File dir) {
            this.dir = dir;
        }

        @Override
        Set<String> list() {
            Set<String> out = new HashSet<>();
            File[] files = dir.listFiles();
            if (files != null) for (File f : files) if (ElevenLabs.isAudioFile(f.getName()) && f.length() > 0) out.add(f.getName());
            return out;
        }

        @Override
        boolean has(String name) {
            return new File(dir, name).length() > 0;
        }

        @Override
        boolean ready() {
            return dir.isDirectory() || dir.mkdirs();
        }

        @Override
        void write(String name, byte[] data) throws IOException {
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("sem pasta");
            File f = new File(dir, name);
            File tmp = new File(dir, name + ".tmp");
            try (FileOutputStream os = new FileOutputStream(tmp)) {
                os.write(data);
            }
            if (!tmp.renameTo(f)) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                throw new IOException("não deu para gravar");
            }
        }

        @Override
        byte[] read(String name) throws IOException {
            try (InputStream in = new FileInputStream(new File(dir, name))) {
                return readAll(in);
            }
        }

        @Override
        void delete(String name) {
            //noinspection ResultOfMethodCallIgnored
            new File(dir, name).delete();
        }

        @Override
        void setDataSource(Context c, MediaPlayer mp, String name) throws IOException {
            mp.setDataSource(new File(dir, name).getAbsolutePath());
        }

        @Override
        boolean same(AudioStore other) {
            return other instanceof Files && ((Files) other).dir.getAbsoluteFile().equals(dir.getAbsoluteFile());
        }
    }

    /** Uma pasta do celular escolhida pelo seletor de pastas (Storage Access Framework). */
    static final class Tree extends AudioStore {
        final Context context;
        final Uri tree;
        private final String treeId;
        /** Nome do arquivo → id do documento, da última leitura da pasta. */
        private final Map<String, String> ids = new ConcurrentHashMap<>();
        private volatile boolean listed;

        Tree(Context c, Uri tree) {
            this.context = c.getApplicationContext();
            this.tree = tree;
            this.treeId = DocumentsContract.getTreeDocumentId(tree);
        }

        private ContentResolver resolver() {
            return context.getContentResolver();
        }

        private Uri doc(String id) {
            return DocumentsContract.buildDocumentUriUsingTree(tree, id);
        }

        @Override
        Set<String> list() throws IOException {
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId);
            String[] cols = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE};
            Set<String> out = new HashSet<>();
            Map<String, String> found = new ConcurrentHashMap<>();
            try (Cursor c = resolver().query(children, cols, (android.os.Bundle) null, null)) {
                if (c == null) throw new IOException("pasta indisponível");
                while (c.moveToNext()) {
                    String id = c.getString(0), name = c.getString(1);
                    if (id == null || !ElevenLabs.isAudioFile(name)) continue;
                    found.put(name, id);
                    if (c.isNull(2) || c.getLong(2) > 0) out.add(name);
                }
            } catch (SecurityException | IllegalArgumentException | IllegalStateException e) {
                // sem permissão (pasta apagada ou acesso retirado)
                throw new IOException("sem acesso à pasta", e);
            }
            // Sem esvaziar antes: quem pergunta ao mesmo tempo não vê a pasta vazia
            ids.keySet().retainAll(found.keySet());
            ids.putAll(found);
            listed = true;
            return out;
        }

        /** Lê a pasta na primeira vez que precisar (para não gravar de novo o que já existe). */
        private void ensureListed() {
            if (listed) return;
            try {
                list();
            } catch (IOException ignored) {
                // quem gravar vai ver o erro
            }
        }

        @Override
        boolean has(String name) {
            ensureListed();
            return ids.containsKey(name);
        }

        @Override
        boolean ready() {
            try {
                list();
                return true;
            } catch (IOException e) {
                return false;
            }
        }

        @Override
        synchronized void write(String name, byte[] data) throws IOException {
            ensureListed();
            try {
                String id = ids.get(name);
                if (id != null) {
                    try {
                        writeTo(doc(id), data);
                        return;
                    } catch (FileNotFoundException e) {
                        ids.remove(name); // apagado por fora: cria de novo
                    }
                }
                Uri made = DocumentsContract.createDocument(resolver(), doc(treeId), "audio/mpeg", name);
                if (made == null) throw new IOException("não deu para criar o arquivo");
                try {
                    writeTo(made, data);
                } catch (IOException | RuntimeException e) {
                    try {
                        DocumentsContract.deleteDocument(resolver(), made);
                    } catch (IOException | RuntimeException ignored) {
                        // fica o arquivo vazio; é lido como "sem áudio"
                    }
                    throw e;
                }
                ids.put(name, DocumentsContract.getDocumentId(made));
            } catch (SecurityException | IllegalArgumentException | IllegalStateException e) {
                throw new IOException("sem acesso à pasta", e);
            }
        }

        private void writeTo(Uri uri, byte[] data) throws IOException {
            OutputStream os;
            try {
                os = resolver().openOutputStream(uri, "wt");
            } catch (IllegalArgumentException | UnsupportedOperationException e) {
                os = resolver().openOutputStream(uri, "w");
            }
            if (os == null) throw new IOException("não deu para gravar");
            try (OutputStream o = os) {
                o.write(data);
            }
        }

        @Override
        byte[] read(String name) throws IOException {
            ensureListed();
            String id = ids.get(name);
            if (id == null) throw new FileNotFoundException(name);
            try (InputStream in = resolver().openInputStream(doc(id))) {
                if (in == null) throw new FileNotFoundException(name);
                return readAll(in);
            } catch (SecurityException | IllegalArgumentException e) {
                throw new IOException("sem acesso à pasta", e);
            }
        }

        @Override
        void delete(String name) {
            String id = ids.remove(name);
            if (id == null) return;
            try {
                DocumentsContract.deleteDocument(resolver(), doc(id));
            } catch (IOException | RuntimeException ignored) {
                // fica onde está
            }
        }

        @Override
        void setDataSource(Context c, MediaPlayer mp, String name) throws IOException {
            ensureListed();
            String id = ids.get(name);
            if (id == null) throw new FileNotFoundException(name);
            mp.setDataSource(c, doc(id));
        }

        @Override
        boolean same(AudioStore other) {
            return other instanceof Tree && ((Tree) other).tree.equals(tree);
        }

        /**
         * Nome da pasta para mostrar nas configurações, por exemplo "Music/Rascunho de Frases"
         * (lê a pasta quando não dá para saber pelo endereço).
         */
        String label() {
            int colon = treeId.indexOf(':');
            if ("com.android.externalstorage.documents".equals(tree.getAuthority()) && colon >= 0) {
                String vol = treeId.substring(0, colon), path = treeId.substring(colon + 1);
                String where = "primary".equals(vol) ? "Memória do celular" : "Cartão de memória";
                return path.isEmpty() ? where : "primary".equals(vol) ? path : where + "/" + path;
            }
            try (Cursor c = resolver().query(doc(treeId), new String[]{Document.COLUMN_DISPLAY_NAME}, (android.os.Bundle) null, null)) {
                if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
            } catch (RuntimeException ignored) {
                // sem nome
            }
            return "Pasta escolhida";
        }
    }
}
