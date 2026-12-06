package com.rascunhodefrases.app;

import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsProvider;

import org.robolectric.Robolectric;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/**
 * Pastas do celular de mentira para os testes: faz o papel do seletor de pastas do Android
 * (Storage Access Framework), com os arquivos numa pasta temporária.
 */
public class FakeDocs extends DocumentsProvider {
    static final String AUTH = "com.rascunhodefrases.app.teste.pastas";
    static File root;
    /** Pasta que só deixa ler (como algumas pastas de outros apps). */
    static volatile boolean readOnly;

    private static final String[] COLS = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_FLAGS};

    static void install(File dir) {
        root = dir;
        readOnly = false;
        ProviderInfo info = new ProviderInfo();
        info.authority = AUTH;
        info.exported = true;
        info.grantUriPermissions = true;
        info.readPermission = android.Manifest.permission.MANAGE_DOCUMENTS;
        info.writePermission = android.Manifest.permission.MANAGE_DOCUMENTS;
        Robolectric.buildContentProvider(FakeDocs.class).create(info);
    }

    /** O endereço que o seletor de pastas devolve ao escolher esta pasta. */
    static Uri tree(String path) {
        //noinspection ResultOfMethodCallIgnored
        new File(root, path).mkdirs();
        return DocumentsContract.buildTreeDocumentUri(AUTH, path);
    }

    private static File file(String id) {
        return new File(root, id);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor queryRoots(String[] projection) {
        return new MatrixCursor(projection != null ? projection : new String[]{DocumentsContract.Root.COLUMN_ROOT_ID});
    }

    private static void row(MatrixCursor c, String id) {
        File f = file(id);
        MatrixCursor.RowBuilder r = c.newRow();
        r.add(Document.COLUMN_DOCUMENT_ID, id);
        r.add(Document.COLUMN_DISPLAY_NAME, f.getName());
        r.add(Document.COLUMN_MIME_TYPE, f.isDirectory() ? Document.MIME_TYPE_DIR : "audio/mpeg");
        r.add(Document.COLUMN_SIZE, f.length());
        r.add(Document.COLUMN_FLAGS, readOnly ? 0 : Document.FLAG_SUPPORTS_WRITE | Document.FLAG_SUPPORTS_DELETE | Document.FLAG_DIR_SUPPORTS_CREATE);
    }

    @Override
    public Cursor queryDocument(String id, String[] projection) throws FileNotFoundException {
        if (!file(id).exists()) throw new FileNotFoundException(id);
        MatrixCursor c = new MatrixCursor(projection != null ? projection : COLS);
        row(c, id);
        return c;
    }

    @Override
    public Cursor queryChildDocuments(String parent, String[] projection, String sortOrder) throws FileNotFoundException {
        File[] files = file(parent).listFiles();
        if (files == null) throw new FileNotFoundException(parent);
        MatrixCursor c = new MatrixCursor(projection != null ? projection : COLS);
        for (File f : files) row(c, parent + "/" + f.getName());
        return c;
    }

    @Override
    public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal signal) throws FileNotFoundException {
        if (readOnly && mode.contains("w")) throw new FileNotFoundException("só leitura");
        return ParcelFileDescriptor.open(file(id), ParcelFileDescriptor.parseMode(mode));
    }

    @Override
    public String createDocument(String parent, String mimeType, String displayName) throws FileNotFoundException {
        if (readOnly) throw new FileNotFoundException("só leitura");
        File dir = file(parent);
        File f = new File(dir, displayName);
        // Igual ao Android: nome repetido ganha " (1)"
        for (int i = 1; f.exists(); i++) f = new File(dir, displayName.replace(".mp3", " (" + i + ").mp3"));
        try {
            if (!f.createNewFile()) throw new FileNotFoundException(displayName);
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
        return parent + "/" + f.getName();
    }

    @Override
    public void deleteDocument(String id) throws FileNotFoundException {
        if (!file(id).delete()) throw new FileNotFoundException(id);
    }

    @Override
    public boolean isChildDocument(String parent, String id) {
        return id.startsWith(parent + "/");
    }
}
