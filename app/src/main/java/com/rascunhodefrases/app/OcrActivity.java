package com.rascunhodefrases.app;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.method.ScrollingMovementMethod;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.exifinterface.media.ExifInterface;
import androidx.transition.AutoTransition;
import androidx.transition.TransitionManager;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * Leitor de texto: tira foto ou escolhe da galeria, acha as linhas e deixa escolher quais usar.
 * Aceita até duas fotos: a segunda é a continuação da legenda e completa a frase da primeira.
 */
public class OcrActivity extends AppCompatActivity {
    private OcrImageView image;
    private View emptyState;
    private TextView statusPill, selCount, previewText, zoomHint;
    private MaterialButton btnSelectAll, btnUse, btnViewMode;
    private MaterialSwitch switchMerge;
    private View aiHint, viewTools, btnFit, linesScroll;
    private LinearLayout linesList;
    private ViewGroup root;
    private View topBar, panel, bottomBar, imageArea, fsBar;
    private ImageButton btnFullscreen;
    private TextView fsCount, fsSelectAll;
    private MaterialButton fsUse;
    private OnBackPressedCallback exitFullscreen;
    /** Foto que a câmera vai gravar (sobrevive se o Android fechar o app enquanto a câmera está aberta). */
    private Uri photoUri;
    private String photoPath;

    static final int MAX_PHOTOS = 2;

    /** Uma das fotos, com as linhas que foram achadas nela. */
    private static final class Shot {
        /** Guardada para recarregar se a tela for recriada (girar o celular, falta de memória). */
        Uri uri;
        Bitmap bmp;
        List<OcrImageView.Line> lines = new ArrayList<>();
        boolean loading;
        String status;
        /** Cada carregamento ganha um número; resultados de carregamentos antigos são ignorados. */
        int seq;
        /** Seleção salva, aplicada quando a imagem é recarregada depois de recriar a tela. */
        boolean[] restoreSel;
    }

    /** As fotos, na ordem da legenda: uma ou duas (sem imagem ainda = escolhendo). */
    private final List<Shot> shots = new ArrayList<>();
    /** Qual das fotos está na tela. */
    private int cur;
    private int loadSeq;
    private View photoBar, btnSwapPhotos, btnRemovePhoto;
    private TextView emptyText;
    private MaterialButton btnAddPhoto;
    private MaterialButton[] photoTabs;
    /** Tela cheia e lista salvas, aplicadas quando a imagem é recarregada depois de recriar a tela. */
    private boolean restoreFull, restoreList;
    private boolean fromShare;
    private boolean listMode;
    private boolean fullscreen;
    /** Só para testes: substitui o leitor de texto do ML Kit. */
    static Function<Bitmap, List<OcrImageView.Line>> testReader;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextRecognizer recognizer;

    private ActivityResultLauncher<Uri> takePicture;
    private ActivityResultLauncher<PickVisualMediaRequest> pickImage, pickImages;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ocr);
        root = findViewById(R.id.root);
        Ui.edgeToEdge(this, root);
        recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);

        image = findViewById(R.id.ocrImage);
        emptyState = findViewById(R.id.emptyState);
        statusPill = findViewById(R.id.statusPill);
        selCount = findViewById(R.id.selCount);
        previewText = findViewById(R.id.previewText);
        btnSelectAll = findViewById(R.id.btnSelectAll);
        btnUse = findViewById(R.id.btnUse);
        switchMerge = findViewById(R.id.switchMerge);
        aiHint = findViewById(R.id.aiHint);
        viewTools = findViewById(R.id.viewTools);
        btnFit = findViewById(R.id.btnFit);
        btnViewMode = findViewById(R.id.btnViewMode);
        linesScroll = findViewById(R.id.linesScroll);
        linesList = findViewById(R.id.linesList);
        zoomHint = findViewById(R.id.zoomHint);
        topBar = findViewById(R.id.ocrTopBar);
        panel = findViewById(R.id.ocrPanel);
        bottomBar = findViewById(R.id.bottomBar);
        imageArea = findViewById(R.id.imageArea);
        fsBar = findViewById(R.id.fsBar);
        btnFullscreen = findViewById(R.id.btnFullscreen);
        fsCount = findViewById(R.id.fsCount);
        fsSelectAll = findViewById(R.id.fsSelectAll);
        fsUse = findViewById(R.id.fsUse);
        emptyText = findViewById(R.id.emptyText);
        photoBar = findViewById(R.id.photoBar);
        btnAddPhoto = findViewById(R.id.btnAddPhoto);
        photoTabs = new MaterialButton[]{findViewById(R.id.tabPhoto1), findViewById(R.id.tabPhoto2)};
        btnSwapPhotos = findViewById(R.id.btnSwapPhotos);
        btnRemovePhoto = findViewById(R.id.btnRemovePhoto);
        shots.add(new Shot());
        btnAddPhoto.setOnClickListener(v -> addSecond());
        for (int i = 0; i < photoTabs.length; i++) {
            final int n = i;
            photoTabs[i].setOnClickListener(v -> showShot(n));
        }
        btnSwapPhotos.setOnClickListener(v -> swapShots());
        btnRemovePhoto.setOnClickListener(v -> removeShot());
        previewText.setMovementMethod(new ScrollingMovementMethod());

        switchMerge.setChecked(Prefs.get(this).mergeLines());
        aiHint.setVisibility(Prefs.get(this).aiEnabled() ? View.VISIBLE : View.GONE);
        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.rowMerge).setOnClickListener(v -> switchMerge.toggle());
        switchMerge.setOnCheckedChangeListener((b, on) -> updatePreview());
        image.setListener(this::updatePreview);
        image.setZoomListener(zoomed -> fadeView(btnFit, zoomed && !listMode));
        btnFit.setOnClickListener(v -> image.resetZoom(true));
        btnViewMode.setOnClickListener(v -> setListMode(!listMode));
        btnSelectAll.setOnClickListener(v -> toggleAll());
        fsSelectAll.setOnClickListener(v -> toggleAll());
        btnFullscreen.setOnClickListener(v -> setFullscreen(!fullscreen, true));
        fsUse.setOnClickListener(v -> useText());
        exitFullscreen = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                setFullscreen(false, true);
            }
        };
        getOnBackPressedDispatcher().addCallback(this, exitFullscreen);
        findViewById(R.id.srcCamera).setOnClickListener(v -> openCamera());
        findViewById(R.id.srcGallery).setOnClickListener(v -> openGallery());
        findViewById(R.id.emptyCamera).setOnClickListener(v -> openCamera());
        findViewById(R.id.emptyGallery).setOnClickListener(v -> openGallery());
        btnUse.setOnClickListener(v -> useText());

        takePicture = registerForActivityResult(new ActivityResultContracts.TakePicture(), ok -> {
            if (photoUri == null) return;
            // Alguns apps de câmera gravam a foto mas não avisam que deu certo: confere o arquivo também.
            boolean saved = Boolean.TRUE.equals(ok) || (photoPath != null && new File(photoPath).length() > 0);
            if (saved) load(photoUri, false);
        });
        pickImage = registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
            if (uri != null) load(uri, false);
        });
        pickImages = registerForActivityResult(new ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS), this::loadAll);

        if (savedInstanceState != null) {
            photoUri = savedInstanceState.getParcelable("photo");
            photoPath = savedInstanceState.getString("photoPath");
            String[] prev = savedInstanceState.getStringArray("photos");
            if (prev != null && prev.length > 0) {
                restoreFull = savedInstanceState.getBoolean("full");
                restoreList = savedInstanceState.getBoolean("list");
                while (shots.size() < prev.length) shots.add(new Shot());
                cur = Math.min(savedInstanceState.getInt("cur"), shots.size() - 1);
                // Se a câmera também mandar uma foto nova, ela substitui a que está na tela (seq).
                for (int k = 0; k < prev.length; k++) {
                    shots.get(k).restoreSel = savedInstanceState.getBooleanArray("sel" + k);
                    if (prev[k] != null) loadInto(shots.get(k), Uri.parse(prev[k]), true);
                }
                display();
            }
        }

        Intent i = getIntent();
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            fromShare = true;
            Uri u = Build.VERSION.SDK_INT >= 33 ? i.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class) : i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null && savedInstanceState == null) {
                load(u, false);
            }
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
            fromShare = true;
            List<Uri> us = Build.VERSION.SDK_INT >= 33 ? i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri.class) : i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (us != null && savedInstanceState == null) loadAll(us);
        }
        // Abre na escolha: Câmera ou Galeria (não abre a câmera direto)
        updatePreview();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putParcelable("photo", photoUri);
        out.putString("photoPath", photoPath);
        String[] uris = new String[shots.size()];
        for (int k = 0; k < uris.length; k++) {
            Shot sh = shots.get(k);
            uris[k] = sh.uri != null ? sh.uri.toString() : null;
            List<OcrImageView.Line> lines = linesOf(sh);
            boolean[] sel = new boolean[lines.size()];
            for (int i = 0; i < sel.length; i++) sel[i] = lines.get(i).selected;
            out.putBooleanArray("sel" + k, sh.loading ? sh.restoreSel : sel);
        }
        out.putStringArray("photos", uris);
        out.putInt("cur", cur);
        out.putBoolean("full", fullscreen || (shown().loading && restoreFull));
        out.putBoolean("list", listMode || (shown().loading && restoreList));
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // Alguns aparelhos mostram as barras do sistema de novo ao voltar de outra tela
        if (hasFocus && fullscreen) applySystemBars(true);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacksAndMessages(null);
        io.shutdownNow();
        try {
            recognizer.close();
        } catch (Exception ignored) {
            // já fechado
        }
    }

    private boolean gone() {
        return isFinishing() || isDestroyed();
    }

    private void toggleAll() {
        boolean all = true;
        for (OcrImageView.Line l : image.lines()) all &= l.selected;
        image.setAllSelected(!all);
    }

    private void openCamera() {
        try {
            File dir = new File(getCacheDir(), "images");
            if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("cache");
            // Apaga fotos antigas, menos as que estão em uso (para elas voltarem se a tela for recriada)
            List<String> keep = new ArrayList<>();
            for (Shot sh : shots) if (sh.uri != null) keep.add(sh.uri.getLastPathSegment());
            File[] old = dir.listFiles();
            if (old != null) for (File f : old) {
                if (!keep.contains(f.getName())) //noinspection ResultOfMethodCallIgnored
                    f.delete();
            }
            File f = new File(dir, "foto_" + System.currentTimeMillis() + ".jpg");
            photoUri = FileProvider.getUriForFile(this, getPackageName() + ".files", f);
            photoPath = f.getAbsolutePath();
            App.skipNextLock = true;
            takePicture.launch(photoUri);
        } catch (ActivityNotFoundException e) {
            App.skipNextLock = false;
            Ui.pill(this, "Nenhum app de câmera encontrado");
        } catch (Exception e) {
            App.skipNextLock = false;
            android.util.Log.w("OcrActivity", "camera", e);
            Ui.pill(this, "Não deu para abrir a câmera");
        }
    }

    private void openGallery() {
        try {
            App.skipNextLock = true;
            // Com a outra foto já na tela, escolhe só a que falta; senão dá para marcar as duas de uma vez
            boolean other = shots.size() > 1 && shots.get(1 - cur).uri != null;
            (other ? pickImage : pickImages).launch(new PickVisualMediaRequest.Builder()
                    .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                    .build());
        } catch (ActivityNotFoundException e) {
            App.skipNextLock = false;
            Ui.pill(this, "Nenhuma galeria encontrada");
        }
    }

    private void showStatus(String s) {
        if (s == null) {
            statusPill.setVisibility(View.GONE);
            return;
        }
        statusPill.setText(s);
        if (statusPill.getVisibility() != View.VISIBLE) {
            statusPill.setVisibility(View.VISIBLE);
            Ui.pop(statusPill);
        }
    }

    // ---------- As fotos (uma ou duas) ----------

    private Shot shown() {
        return shots.get(cur);
    }

    /** As linhas da foto que está na tela são as da imagem; as da outra ficam guardadas nela. */
    private List<OcrImageView.Line> linesOf(Shot sh) {
        return sh == shown() ? image.lines() : sh.lines;
    }

    /** Abre o lugar da segunda foto, para escolher entre Câmera e Galeria. */
    private void addSecond() {
        if (shots.size() >= MAX_PHOTOS) return;
        shown().lines = new ArrayList<>(image.lines());
        shots.add(new Shot());
        cur = 1;
        display();
    }

    private void showShot(int n) {
        if (n == cur || n >= shots.size()) return;
        shown().lines = new ArrayList<>(image.lines());
        cur = n;
        display();
    }

    private void swapShots() {
        if (shots.size() < 2) return;
        Collections.swap(shots, 0, 1);
        cur = 1 - cur;
        updatePreview();
    }

    /** Tira a foto que está na tela e mostra a outra. */
    private void removeShot() {
        if (shots.size() < 2) return;
        shots.remove(cur);
        cur = 0;
        display();
    }

    /** Põe na tela a foto escolhida, do jeito que ela está (lendo, pronta ou ainda sem imagem). */
    private void display() {
        Shot sh = shown();
        image.animate().cancel();
        image.setAlpha(1f);
        image.setBitmap(sh.bmp);
        image.setLines(sh.lines);
        image.setScanning(sh.loading);
        showStatus(sh.status);
        boolean empty = sh.uri == null;
        emptyText.setText(shots.size() > 1 && cur == 1
                ? "Agora a segunda foto: a continuação da legenda"
                : "Tire uma foto ou escolha uma imagem com texto em inglês");
        emptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
        viewTools.animate().cancel();
        viewTools.setAlpha(1f);
        viewTools.setScaleX(1f);
        viewTools.setScaleY(1f);
        viewTools.setVisibility(sh.lines.isEmpty() ? View.GONE : View.VISIBLE);
        if (sh.lines.isEmpty()) setListMode(false);
        buildLinesList();
        updatePreview();
        fitLater(sh, false, 60);
    }

    private void fitLater(Shot sh, boolean animate, int delay) {
        image.postDelayed(() -> {
            if (!gone() && sh == shown()) image.fitToText(animate);
        }, delay);
    }

    /** Uma ou duas fotos de uma vez: a mais antiga é o começo da legenda. */
    private void loadAll(List<Uri> picked) {
        List<Uri> uris = new ArrayList<>();
        for (Uri u : picked) if (u != null) uris.add(u);
        if (uris.isEmpty()) return;
        if (uris.size() == 1) {
            load(uris.get(0), false);
            return;
        }
        if (uris.size() > MAX_PHOTOS) {
            Ui.pill(this, "São no máximo duas fotos: usei as duas primeiras");
            uris = new ArrayList<>(uris.subList(0, MAX_PHOTOS));
        }
        if (takenLater(uris.get(0), uris.get(1))) Collections.reverse(uris);
        setFullscreen(false, false);
        shots.clear();
        cur = 0;
        for (int i = 0; i < uris.size(); i++) shots.add(new Shot());
        for (int i = 0; i < uris.size(); i++) loadInto(shots.get(i), uris.get(i), false);
        display();
    }

    /** A foto {@code a} é mais nova que a {@code b}? Sem data nas duas, fica a ordem em que vieram. */
    private boolean takenLater(Uri a, Uri b) {
        for (String col : new String[]{"datetaken", "last_modified", "date_modified"}) {
            long x = date(a, col), y = date(b, col);
            if (x > 0 && y > 0 && x != y) return x > y;
        }
        return false;
    }

    private long date(Uri u, String col) {
        try (android.database.Cursor c = getContentResolver().query(u, null, null, null, null)) {
            if (c == null || !c.moveToFirst()) return 0;
            int i = c.getColumnIndex(col);
            return i < 0 || c.isNull(i) ? 0 : c.getLong(i);
        } catch (Exception e) {
            return 0;
        }
    }

    /** Abre a imagem no lugar da que está na tela. */
    private void load(Uri uri, boolean restoring) {
        if (!restoring && shots.size() == 1) setFullscreen(false, false);
        loadInto(shown(), uri, restoring);
        setListMode(false);
        display();
    }

    /**
     * Abre a imagem e procura o texto. {@code restoring}: recarrega, sem avisos, a imagem que já estava
     * na tela antes de a tela ser recriada.
     */
    private void loadInto(Shot sh, Uri uri, boolean restoring) {
        final int seq = ++loadSeq;
        sh.seq = seq;
        if (!restoring) {
            sh.restoreSel = null;
            if (sh == shown()) restoreFull = restoreList = false;
        }
        sh.uri = uri;
        sh.bmp = null;
        sh.lines = new ArrayList<>();
        sh.loading = true;
        sh.status = "Lendo texto…";
        try {
            io.execute(() -> {
                Bitmap bmp = decode(uri);
                main.post(() -> {
                    if (stale(sh, seq)) return;
                    if (bmp == null) {
                        openFailed(sh);
                        if (!restoring) Ui.pill(this, "Não deu para abrir a imagem");
                        return;
                    }
                    sh.bmp = bmp;
                    if (sh == shown()) {
                        image.setBitmap(bmp);
                        if (Ui.animationsOn(this) && !restoring) {
                            image.setAlpha(0f);
                            image.animate().alpha(1f).setDuration(250).start();
                        }
                    }
                    recognize(bmp, sh, seq, restoring);
                });
            });
        } catch (Exception e) {
            openFailed(sh);
        }
    }

    private boolean stale(Shot sh, int seq) {
        return seq != sh.seq || !shots.contains(sh) || gone();
    }

    private void openFailed(Shot sh) {
        sh.uri = null;
        sh.loading = false;
        sh.status = null;
        if (sh == shown()) display();
        else updatePreview();
    }

    private Bitmap decode(Uri uri) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, o);
            }
            int max = Math.max(o.outWidth, o.outHeight);
            int sample = 1;
            while (max / sample > 2400) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            Bitmap b;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                b = BitmapFactory.decodeStream(in, null, o2);
            }
            if (b == null) return null;
            int rotation = 0;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in != null) {
                    ExifInterface ex = new ExifInterface(in);
                    rotation = ex.getRotationDegrees();
                }
            } catch (Exception ignored) {
                // sem dados EXIF
            }
            if (rotation != 0) {
                android.graphics.Matrix m = new android.graphics.Matrix();
                m.postRotate(rotation);
                Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
                if (r != b) b.recycle();
                b = r;
            }
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    private void recognize(Bitmap bmp, Shot sh, int seq, boolean restoring) {
        if (testReader != null) {
            List<OcrImageView.Line> found = testReader.apply(bmp);
            main.post(() -> showLines(found, bmp.getHeight(), sh, seq, restoring));
            return;
        }
        Runnable own = () -> {
            try {
                List<OcrImageView.Line> found = Offline.read(getApplicationContext(), bmp);
                main.post(() -> showLines(found, bmp.getHeight(), sh, seq, restoring));
            } catch (Throwable t) {
                // Se o leitor do app não abrir neste celular, lê com o do Google
                android.util.Log.w("OcrActivity", "leitor", t);
                main.post(() -> recognizeWithGoogle(bmp, sh, seq, restoring));
            }
        };
        try {
            io.execute(own);
        } catch (Exception e) {
            readFailed(sh, seq);
        }
    }

    private void recognizeWithGoogle(Bitmap bmp, Shot sh, int seq, boolean restoring) {
        if (stale(sh, seq)) return;
        try {
            Words words = Offline.words(this);
            recognizer.process(InputImage.fromBitmap(bmp, 0))
                    .addOnSuccessListener(text -> {
                        List<OcrImageView.Line> found = new ArrayList<>();
                        for (Text.TextBlock block : text.getTextBlocks()) {
                            for (Text.Line line : block.getLines()) {
                                Rect r = line.getBoundingBox();
                                String t = words.clean(line.getText());
                                if (r == null || t.isEmpty()) continue;
                                found.add(new OcrImageView.Line(t, r, false));
                            }
                        }
                        showLines(found, bmp.getHeight(), sh, seq, restoring);
                    })
                    .addOnFailureListener(e -> readFailed(sh, seq));
        } catch (Exception e) {
            readFailed(sh, seq);
        }
    }

    private void readFailed(Shot sh, int seq) {
        if (stale(sh, seq)) return;
        sh.loading = false;
        sh.status = "Não deu para ler o texto";
        if (sh == shown()) {
            image.setScanning(false);
            showStatus(sh.status);
        }
        updatePreview();
    }

    private void showLines(List<OcrImageView.Line> lines, int height, Shot sh, int seq, boolean restoring) {
        if (stale(sh, seq)) return;
        sh.loading = false;
        Collections.sort(lines, (a, b) -> {
            int ay = a.box.centerY(), by = b.box.centerY();
            int tol = Math.min(a.box.height(), b.box.height()) / 2;
            if (Math.abs(ay - by) > tol) return Integer.compare(ay, by);
            return Integer.compare(a.box.left, b.box.left);
        });
        boolean[] saved = restoring ? sh.restoreSel : null;
        if (saved != null && saved.length == lines.size()) {
            for (int i = 0; i < saved.length; i++) {
                lines.get(i).selected = saved[i];
                lines.get(i).progress = saved[i] ? 1f : 0f;
            }
        } else {
            preselect(lines, height);
        }
        sh.restoreSel = null;
        sh.lines = lines;
        sh.status = lines.isEmpty() ? "Nenhum texto encontrado" : null;
        if (sh != shown()) {
            updatePreview();
            return;
        }
        image.setScanning(false);
        image.setLines(lines);
        buildLinesList();
        if (lines.isEmpty()) {
            showStatus(sh.status);
        } else {
            showStatus(null);
            if (restoring) {
                viewTools.setVisibility(View.VISIBLE);
                setFullscreen(restoreFull, false);
                setListMode(restoreList);
            } else {
                fadeView(viewTools, true);
                // Abre a imagem em tela cheia para ficar mais fácil tocar nos textos
                setFullscreen(true, true);
                showZoomHint();
            }
            // Já aproxima a parte da foto que tem texto (depois que a tela cheia terminar de abrir)
            fitLater(sh, !restoring, restoring ? 60 : 320);
        }
        updatePreview();
    }

    /** Tela cheia: só a imagem, com uma barra embaixo para escolher e usar o texto. */
    private void setFullscreen(boolean on, boolean animate) {
        if (fullscreen == on) return;
        fullscreen = on;
        exitFullscreen.setEnabled(on);
        if (animate && Ui.animationsOn(this)) {
            AutoTransition t = new AutoTransition();
            t.setDuration(240);
            TransitionManager.beginDelayedTransition(root, t);
        }
        int vis = on ? View.GONE : View.VISIBLE;
        topBar.setVisibility(vis);
        panel.setVisibility(vis);
        bottomBar.setVisibility(vis);
        fsBar.setVisibility(on ? View.VISIBLE : View.GONE);

        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) imageArea.getLayoutParams();
        int m = on ? 0 : Ui.dp(this, 12);
        lp.setMarginStart(m);
        lp.setMarginEnd(m);
        imageArea.setLayoutParams(lp);
        if (on) imageArea.setBackgroundColor(0xFF0B0D12);
        else imageArea.setBackgroundResource(R.drawable.bg_image_area);
        image.setCornerRadius(on ? 0f : -1f);
        root.setBackgroundColor(on ? 0xFF0B0D12 : Ui.color(this, R.color.bg));

        // A lista e o aviso de zoom não podem ficar escondidos atrás da barra de baixo
        int barSpace = on ? Ui.dp(this, 84) : 0;
        linesScroll.setPadding(linesScroll.getPaddingLeft(), linesScroll.getPaddingTop(),
                linesScroll.getPaddingRight(), Ui.dp(this, 8) + barSpace);
        FrameLayout.LayoutParams hp = (FrameLayout.LayoutParams) zoomHint.getLayoutParams();
        hp.bottomMargin = Ui.dp(this, 12) + barSpace;
        zoomHint.setLayoutParams(hp);

        btnFullscreen.setImageResource(on ? R.drawable.ic_fullscreen_exit : R.drawable.ic_fullscreen);
        btnFullscreen.setContentDescription(on ? "Sair da tela cheia" : "Abrir a imagem em tela cheia");
        btnFullscreen.setTooltipText(btnFullscreen.getContentDescription());
        applySystemBars(on);
    }

    private void applySystemBars(boolean full) {
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), root);
        c.setAppearanceLightStatusBars(!full && !Night.on);
        c.setAppearanceLightNavigationBars(!full && !Night.on);
        if (full) {
            c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            c.hide(WindowInsetsCompat.Type.systemBars());
        } else {
            c.show(WindowInsetsCompat.Type.systemBars());
        }
    }

    private void fadeView(View v, boolean show) {
        if ((v.getVisibility() == View.VISIBLE) == show) return;
        v.animate().cancel();
        if (!Ui.animationsOn(this)) {
            v.setVisibility(show ? View.VISIBLE : View.GONE);
            return;
        }
        if (show) {
            v.setVisibility(View.VISIBLE);
            v.setAlpha(0f);
            v.setScaleX(0.85f);
            v.setScaleY(0.85f);
            v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).withEndAction(null).start();
        } else {
            v.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(150)
                    .withEndAction(() -> v.setVisibility(View.GONE)).start();
        }
    }

    private void showZoomHint() {
        zoomHint.animate().cancel();
        zoomHint.setVisibility(View.VISIBLE);
        zoomHint.setAlpha(0f);
        zoomHint.animate().alpha(1f).setStartDelay(500).setDuration(250).withEndAction(() ->
                zoomHint.animate().alpha(0f).setStartDelay(2800).setDuration(300)
                        .withEndAction(() -> zoomHint.setVisibility(View.GONE)).start()).start();
    }

    /** Alterna entre a foto com as caixas e a lista com os textos em letra grande. */
    private void setListMode(boolean on) {
        if (listMode == on) return;
        listMode = on;
        btnViewMode.setText(on ? "Imagem" : "Lista");
        btnViewMode.setIconResource(on ? R.drawable.ic_image : R.drawable.ic_list);
        btnViewMode.setContentDescription(on ? "Ver textos na imagem" : "Ver textos em lista");
        fadeView(btnFit, !on && image.zoom() > 1.02f);
        zoomHint.setVisibility(View.GONE);
        if (on) {
            refreshLinesList();
            linesScroll.setVisibility(View.VISIBLE);
            if (Ui.animationsOn(this)) {
                linesScroll.setAlpha(0f);
                linesScroll.setTranslationY(Ui.dp(this, 24));
                linesScroll.animate().alpha(1f).translationY(0).setDuration(240).withEndAction(null).start();
            }
        } else if (linesScroll.getVisibility() == View.VISIBLE) {
            if (Ui.animationsOn(this)) {
                linesScroll.animate().alpha(0f).translationY(Ui.dp(this, 24)).setDuration(180)
                        .withEndAction(() -> linesScroll.setVisibility(View.GONE)).start();
            } else {
                linesScroll.setVisibility(View.GONE);
            }
        }
    }

    private void buildLinesList() {
        linesList.removeAllViews();
        LayoutInflater inf = LayoutInflater.from(this);
        for (OcrImageView.Line l : image.lines()) {
            View row = inf.inflate(R.layout.item_ocr_line, linesList, false);
            ((TextView) row.findViewById(R.id.lineText)).setText(l.text);
            row.setTag(l);
            row.setOnClickListener(v -> {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                image.setSelected(l, !l.selected);
            });
            linesList.addView(row);
        }
        refreshLinesList();
    }

    private void refreshLinesList() {
        for (int i = 0; i < linesList.getChildCount(); i++) {
            View row = linesList.getChildAt(i);
            OcrImageView.Line l = (OcrImageView.Line) row.getTag();
            CheckBox cb = row.findViewById(R.id.lineCheck);
            row.setSelected(l.selected);
            if (cb.isChecked() != l.selected) cb.setChecked(l.selected);
            row.setContentDescription(l.text + (l.selected ? ", selecionado" : ", não selecionado"));
        }
    }

    /** Legendas costumam ficar na parte de baixo da tela: já deixa essas linhas marcadas. */
    private static void preselect(List<OcrImageView.Line> lines, int height) {
        if (lines.size() <= 3) {
            for (OcrImageView.Line l : lines) {
                l.selected = true;
                l.progress = 1f;
            }
            return;
        }
        boolean any = false;
        for (OcrImageView.Line l : lines) {
            if (l.box.centerY() > height * 0.55f) {
                l.selected = true;
                l.progress = 1f;
                any = true;
            }
        }
        if (!any) {
            for (OcrImageView.Line l : lines) {
                l.selected = true;
                l.progress = 1f;
            }
        }
    }

    private String buildText() {
        List<List<String>> parts = new ArrayList<>();
        for (Shot sh : shots) {
            List<String> sel = new ArrayList<>();
            for (OcrImageView.Line l : linesOf(sh)) if (l.selected) sel.add(l.text);
            parts.add(sel);
        }
        return joinPhotos(parts, switchMerge.isChecked());
    }

    /**
     * Junta o texto das fotos: a segunda continua a frase da primeira, na mesma linha. As reticências que
     * a legenda usa só para dizer "continua" ("I knew…" / "…you'd come") saem.
     */
    static String joinPhotos(List<List<String>> parts, boolean merge) {
        String out = "";
        for (List<String> p : parts) {
            String t = join(p, merge);
            if (t.isEmpty()) continue;
            if (out.isEmpty()) {
                out = t;
                continue;
            }
            String rest = t.replaceFirst("^(?:\\.{2,}|…)\\s*", "");
            if (!rest.isEmpty() && !rest.equals(t)) {
                String head = out.replaceFirst("\\s*(?:\\.{2,}|…)$", "");
                if (!head.isEmpty()) out = head;
                t = rest;
            }
            out = glue(out, t);
        }
        return out;
    }

    /** Põe {@code b} depois de {@code a} com um espaço, ou sem nada quando a palavra foi partida por um hífen. */
    private static String glue(String a, String b) {
        int last = a.length() - 1;
        boolean hyphenBreak = last > 0 && a.charAt(last) == '-' && Character.isLetter(a.charAt(last - 1))
                && Character.isLowerCase(b.charAt(0));
        return hyphenBreak ? a.substring(0, last) + b : a + ' ' + b;
    }

    /** Junta as linhas: com espaço (legenda numa frase só) ou uma por linha. */
    static String join(List<String> lines, boolean merge) {
        String out = "";
        for (String raw : lines) {
            String t = raw.trim().replaceAll("\\s+", " ");
            if (t.isEmpty()) continue;
            if (out.isEmpty()) out = t;
            else out = merge ? glue(out, t) : out + '\n' + t;
        }
        return out;
    }

    /** Os botões das fotos: "2ª foto" com uma só; com duas, qual está na tela, trocar a ordem e tirar. */
    private void updatePhotoBar() {
        boolean two = shots.size() > 1;
        photoBar.setVisibility(two || image.hasBitmap() ? View.VISIBLE : View.GONE);
        btnAddPhoto.setVisibility(two ? View.GONE : View.VISIBLE);
        for (int i = 0; i < photoTabs.length; i++) {
            MaterialButton b = photoTabs[i];
            b.setVisibility(two ? View.VISIBLE : View.GONE);
            b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(i == cur ? 0xFF2557D6 : 0xB3161A24));
            b.setSelected(i == cur);
            b.setContentDescription("Foto " + (i + 1) + (i == cur ? ", na tela" : ""));
        }
        btnSwapPhotos.setVisibility(two && shots.get(0).uri != null && shots.get(1).uri != null ? View.VISIBLE : View.GONE);
        btnRemovePhoto.setVisibility(two ? View.VISIBLE : View.GONE);
        btnRemovePhoto.setContentDescription("Tirar a foto " + (cur + 1));
    }

    private void updatePreview() {
        updatePhotoBar();
        String which = shots.size() > 1 ? "Foto " + (cur + 1) + ": " : "";
        List<OcrImageView.Line> lines = image.lines();
        int total = lines.size(), sel = 0;
        for (OcrImageView.Line l : lines) if (l.selected) sel++;
        if (total == 0) {
            String none = image.hasBitmap() ? "nenhuma linha de texto" : which.isEmpty() ? "toque nos textos para escolher"
                    : shown().loading ? "lendo…" : "escolha a imagem";
            selCount.setText(which.isEmpty() ? Character.toUpperCase(none.charAt(0)) + none.substring(1) : which + none);
            fsCount.setText(selCount.getText());
            btnSelectAll.setVisibility(View.GONE);
            fsSelectAll.setVisibility(View.GONE);
        } else {
            SpannableStringBuilder sb = new SpannableStringBuilder();
            sb.append(which).append(String.valueOf(sel)).append(" de ").append(String.valueOf(total));
            sb.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(total == 1 ? " linha selecionada" : " linhas selecionadas");
            selCount.setText(sb);
            fsCount.setText(sb);
            String all = sel == total ? "Limpar seleção" : "Selecionar tudo";
            btnSelectAll.setVisibility(View.VISIBLE);
            btnSelectAll.setText(all);
            fsSelectAll.setVisibility(View.VISIBLE);
            fsSelectAll.setText(all);
        }
        image.setContentDescription(total == 0 ? "Imagem" : "Imagem com " + total + " linhas de texto, " + sel + " selecionadas");
        String text = buildText();
        if (text.isEmpty()) {
            previewText.setText("Nenhum texto selecionado");
            previewText.setTextColor(Ui.color(this, R.color.faint));
        } else {
            previewText.setText(text);
            previewText.setTextColor(Ui.color(this, R.color.ink));
        }
        previewText.scrollTo(0, 0);
        // Espera a leitura das duas fotos, para a frase não ir pela metade
        boolean ready = !text.isEmpty();
        for (Shot sh : shots) ready &= !sh.loading;
        btnUse.setEnabled(ready);
        fsUse.setEnabled(ready);
        refreshLinesList();
    }

    private void useText() {
        String text = buildText();
        if (text.isEmpty()) return;
        if (fromShare || getCallingActivity() == null) {
            Intent i = new Intent(this, MainActivity.class);
            i.putExtra(MainActivity.EXTRA_OCR_TEXT, text);
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
        } else {
            setResult(RESULT_OK, new Intent().putExtra(MainActivity.EXTRA_OCR_TEXT, text));
        }
        finish();
    }
}
