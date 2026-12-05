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
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.exifinterface.media.ExifInterface;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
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

/** Leitor de texto: tira foto ou escolhe da galeria, acha as linhas e deixa escolher quais usar. */
public class OcrActivity extends AppCompatActivity {
    private OcrImageView image;
    private View emptyState;
    private TextView statusPill, selCount, previewText;
    private MaterialButton btnSelectAll, btnUse, btnRetake;
    private MaterialSwitch switchMerge;
    private MaterialButtonToggleGroup sourceGroup;
    private View aiHint;
    private Uri photoUri;
    private boolean fromShare;
    private boolean useGallery;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextRecognizer recognizer;

    private ActivityResultLauncher<Uri> takePicture;
    private ActivityResultLauncher<PickVisualMediaRequest> pickImage;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ocr);
        Ui.edgeToEdge(this, findViewById(R.id.root));
        recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);

        image = findViewById(R.id.ocrImage);
        emptyState = findViewById(R.id.emptyState);
        statusPill = findViewById(R.id.statusPill);
        selCount = findViewById(R.id.selCount);
        previewText = findViewById(R.id.previewText);
        btnSelectAll = findViewById(R.id.btnSelectAll);
        btnUse = findViewById(R.id.btnUse);
        btnRetake = findViewById(R.id.btnRetake);
        switchMerge = findViewById(R.id.switchMerge);
        sourceGroup = findViewById(R.id.sourceGroup);
        aiHint = findViewById(R.id.aiHint);

        switchMerge.setChecked(Prefs.get(this).mergeLines());
        aiHint.setVisibility(Prefs.get(this).aiEnabled() ? View.VISIBLE : View.GONE);
        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.rowMerge).setOnClickListener(v -> switchMerge.toggle());
        switchMerge.setOnCheckedChangeListener((b, on) -> updatePreview());
        image.setListener(this::updatePreview);
        btnSelectAll.setOnClickListener(v -> {
            boolean all = true;
            for (OcrImageView.Line l : image.lines()) all &= l.selected;
            image.setAllSelected(!all);
        });
        findViewById(R.id.srcCamera).setOnClickListener(v -> {
            useGallery = false;
            openCamera();
        });
        findViewById(R.id.srcGallery).setOnClickListener(v -> {
            useGallery = true;
            openGallery();
        });
        btnRetake.setOnClickListener(v -> {
            if (useGallery) openGallery();
            else openCamera();
        });
        btnUse.setOnClickListener(v -> useText());

        takePicture = registerForActivityResult(new ActivityResultContracts.TakePicture(), ok -> {
            if (Boolean.TRUE.equals(ok) && photoUri != null) load(photoUri, true);
        });
        pickImage = registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
            if (uri != null) load(uri, false);
        });

        if (savedInstanceState != null) {
            photoUri = savedInstanceState.getParcelable("photo");
            useGallery = savedInstanceState.getBoolean("gallery");
        }
        sourceGroup.check(useGallery ? R.id.srcGallery : R.id.srcCamera);

        Intent i = getIntent();
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            fromShare = true;
            Uri u = Build.VERSION.SDK_INT >= 33 ? i.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class) : i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null && savedInstanceState == null) {
                useGallery = true;
                sourceGroup.check(R.id.srcGallery);
                load(u, false);
            }
        } else if (savedInstanceState == null) {
            image.post(this::openCamera);
        }
        updatePreview();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putParcelable("photo", photoUri);
        out.putBoolean("gallery", useGallery);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
        recognizer.close();
    }

    private void openCamera() {
        sourceGroup.check(R.id.srcCamera);
        try {
            File dir = new File(getCacheDir(), "images");
            if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("cache");
            File[] old = dir.listFiles();
            if (old != null) for (File f : old) //noinspection ResultOfMethodCallIgnored
                f.delete();
            File f = new File(dir, "foto_" + System.currentTimeMillis() + ".jpg");
            photoUri = FileProvider.getUriForFile(this, getPackageName() + ".files", f);
            App.skipNextLock = true;
            takePicture.launch(photoUri);
        } catch (ActivityNotFoundException e) {
            App.skipNextLock = false;
            Ui.pill(this, "Nenhum app de câmera encontrado");
        } catch (Exception e) {
            App.skipNextLock = false;
            Ui.pill(this, "Não deu para abrir a câmera");
        }
    }

    private void openGallery() {
        sourceGroup.check(R.id.srcGallery);
        try {
            App.skipNextLock = true;
            pickImage.launch(new PickVisualMediaRequest.Builder()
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

    private void load(Uri uri, boolean camera) {
        emptyState.setVisibility(View.GONE);
        showStatus("Lendo texto…");
        image.setScanning(true);
        io.execute(() -> {
            Bitmap bmp = decode(uri);
            main.post(() -> {
                if (isFinishing()) return;
                if (bmp == null) {
                    image.setScanning(false);
                    showStatus(null);
                    emptyState.setVisibility(View.VISIBLE);
                    Ui.pill(this, "Não deu para abrir a imagem");
                    return;
                }
                image.setBitmap(bmp);
                if (Ui.animationsOn(this)) {
                    image.setAlpha(0f);
                    image.animate().alpha(1f).setDuration(250).start();
                }
                recognize(bmp);
            });
        });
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

    private void recognize(Bitmap bmp) {
        recognizer.process(InputImage.fromBitmap(bmp, 0))
                .addOnSuccessListener(text -> {
                    if (isFinishing()) return;
                    image.setScanning(false);
                    List<OcrImageView.Line> lines = new ArrayList<>();
                    for (Text.TextBlock block : text.getTextBlocks()) {
                        for (Text.Line line : block.getLines()) {
                            Rect r = line.getBoundingBox();
                            String t = line.getText().trim();
                            if (r == null || t.isEmpty()) continue;
                            lines.add(new OcrImageView.Line(t, r, false));
                        }
                    }
                    Collections.sort(lines, (a, b) -> {
                        int ay = a.box.centerY(), by = b.box.centerY();
                        int tol = Math.min(a.box.height(), b.box.height()) / 2;
                        if (Math.abs(ay - by) > tol) return Integer.compare(ay, by);
                        return Integer.compare(a.box.left, b.box.left);
                    });
                    preselect(lines, bmp.getHeight());
                    image.setLines(lines);
                    if (lines.isEmpty()) {
                        showStatus("Nenhum texto encontrado");
                    } else {
                        showStatus(null);
                    }
                    updatePreview();
                })
                .addOnFailureListener(e -> {
                    if (isFinishing()) return;
                    image.setScanning(false);
                    showStatus("Não deu para ler o texto");
                });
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
        List<String> sel = new ArrayList<>();
        for (OcrImageView.Line l : image.lines()) if (l.selected) sel.add(l.text);
        return join(sel, switchMerge.isChecked());
    }

    /** Junta as linhas: com espaço (legenda numa frase só) ou uma por linha. */
    static String join(List<String> lines, boolean merge) {
        StringBuilder sb = new StringBuilder();
        for (String raw : lines) {
            String t = raw.trim().replaceAll("\\s+", " ");
            if (t.isEmpty()) continue;
            if (sb.length() == 0) {
                sb.append(t);
            } else if (merge) {
                int last = sb.length() - 1;
                boolean hyphenBreak = sb.charAt(last) == '-' && last > 0 && Character.isLetter(sb.charAt(last - 1))
                        && Character.isLowerCase(t.charAt(0));
                if (hyphenBreak) sb.deleteCharAt(last).append(t);
                else sb.append(' ').append(t);
            } else {
                sb.append('\n').append(t);
            }
        }
        return sb.toString();
    }

    private void updatePreview() {
        List<OcrImageView.Line> lines = image.lines();
        int total = lines.size(), sel = 0;
        for (OcrImageView.Line l : lines) if (l.selected) sel++;
        if (total == 0) {
            selCount.setText(image.hasBitmap() ? "Nenhuma linha de texto" : "Toque nos textos para escolher");
            btnSelectAll.setVisibility(View.GONE);
        } else {
            SpannableStringBuilder sb = new SpannableStringBuilder("Toque nos textos · ");
            int st = sb.length();
            sb.append(String.valueOf(sel)).append(" de ").append(String.valueOf(total));
            sb.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(sel == 1 ? " selecionado" : " selecionados");
            selCount.setText(sb);
            btnSelectAll.setVisibility(View.VISIBLE);
            btnSelectAll.setText(sel == total ? "Limpar seleção" : "Selecionar tudo");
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
        btnUse.setEnabled(!text.isEmpty());
        btnRetake.setText(useGallery ? "Outra imagem" : "Nova foto");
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
