package com.rascunhodefrases.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.View;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;

/** Gera imagens das telas em app/build/screenshots (só para conferir o visual; não roda no GitHub). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class ScreenshotTest {

    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
    }

    private static void save(View v, String name) throws Exception {
        View root = v.getRootView();
        Bitmap b = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Color.WHITE);
        root.draw(c);
        File dir = new File("build/screenshots");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        try (FileOutputStream os = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, os);
        }
    }

    private static void seed(Context ctx) {
        PhraseDb db = PhraseDb.get(ctx);
        if (!db.active().isEmpty()) return;
        long now = System.currentTimeMillis();
        String[][] phrases = {{"It's not rocket science, you know.", "15", "30"}, {"I'll take it with a grain of salt.", "20", "33"}, {"You've got to be kidding me.", "16", "27"}};
        for (int i = 0; i < 7; i++) db.setStatus(db.insert(SpanCodec.encode("x"), "x", now - 1000L * i), Phrase.LEARNED, now);
        // as três frases da lista
        for (String[] p : phrases) {
            SpannableStringBuilder sb = new SpannableStringBuilder(p[0]);
            int a = Integer.parseInt(p[1]), e = Integer.parseInt(p[2]);
            sb.setSpan(new StyleSpan(Typeface.BOLD), a, e, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(p[0].startsWith("I'll") ? 0xFF2557D6 : 0xFFC2410C), a, e, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
            db.insert(SpanCodec.encode(sb), sb.toString(), now);
        }
    }

    @Test
    public void screens() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        Prefs.get(ctx).setAnimations(false);
        Prefs.get(ctx).setAiEnabled(true);
        Prefs.get(ctx).setDraft(null);
        seed(ctx);

        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                try {
                    idle();
                    save(a.getWindow().getDecorView(), "1_inicio");
                    a.findViewById(R.id.editorHeader).performClick();
                    idle();
                    RichEditText et = a.findViewById(R.id.editText);
                    et.setText("Break a leg tonight!");
                    a.findViewById(R.id.modeWord).performClick();
                    et.setSelection(9);
                    a.findViewById(R.id.btnBold).performClick();
                    ((android.widget.LinearLayout) a.findViewById(R.id.colorRow)).getChildAt(1).performClick();
                    a.findViewById(R.id.modeAll).performClick();
                    a.findViewById(R.id.modeLetter).performClick();
                    et.setSelection(12, 19);
                    a.findViewById(R.id.btnAlternate).performClick();
                    et.setSelection(9);
                    idle();
                    save(a.getWindow().getDecorView(), "2_editor");

                    RecyclerView list = a.findViewById(R.id.list);
                    a.findViewById(R.id.editorHeader).performClick();
                    idle();
                    RecyclerView.ViewHolder vh = list.findViewHolderForAdapterPosition(1);
                    vh.itemView.findViewById(R.id.btnDelete).performClick();
                    idle();
                    Dialog sheet = ShadowDialog.getLatestDialog();
                    save(sheet.getWindow().getDecorView(), "3_apagar_folha");
                    sheet.dismiss();
                    idle();
                    vh.itemView.findViewById(R.id.card).performLongClick();
                    idle();
                    Dialog menu = ShadowDialog.getLatestDialog();
                    save(menu.getWindow().getDecorView(), "4_menu");
                    menu.findViewById(R.id.menuInfo).performClick();
                    idle();
                    save(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "5_informacoes");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }

        try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
            sc.onActivity(a -> {
                try {
                    idle();
                    save(a.getWindow().getDecorView(), "6_configuracoes");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }

        Intent lock = new Intent(ctx, LockActivity.class).putExtra(LockActivity.EXTRA_MODE, LockActivity.MODE_UNLOCK);
        try (ActivityScenario<LockActivity> sc = ActivityScenario.launch(lock)) {
            sc.onActivity(a -> {
                try {
                    a.findViewById(R.id.key2).performClick();
                    a.findViewById(R.id.key5).performClick();
                    idle();
                    save(a.getWindow().getDecorView(), "7_bloqueio");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }

        Intent review = new Intent(ctx, ReviewActivity.class).putExtra(ReviewActivity.EXTRA_CONTENT,
                SpanCodec.encode("I never thougth I'd see y0u again, not after everything we've been trough."));
        try (ActivityScenario<ReviewActivity> sc = ActivityScenario.launch(review)) {
            sc.onActivity(a -> {
                try {
                    // Simula a resposta da IA (sem rede)
                    java.lang.reflect.Method m = ReviewActivity.class.getDeclaredMethod("onResult", TypoFixer.Result.class);
                    m.setAccessible(true);
                    m.invoke(a, TypoFixer.parse("{\"corrected\":\"I never thought I'd see you again, not after everything we've been through.\",\"changes\":["
                            + "{\"original\":\"thougth\",\"fixed\":\"thought\",\"kind\":\"spelling\"},{\"original\":\"y0u\",\"fixed\":\"you\",\"kind\":\"ocr\"},"
                            + "{\"original\":\"trough\",\"fixed\":\"through\",\"kind\":\"spelling\"}]}", ""));
                    idle();
                    save(a.getWindow().getDecorView(), "8_revisao_ia");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }

        com.google.mlkit.common.sdkinternal.MlKitContext.initializeIfNeeded(ctx);
        try (ActivityScenario<OcrActivity> sc = ActivityScenario.launch(OcrActivity.class)) {
            sc.onActivity(a -> {
                try {
                    // Imagem de exemplo com "legenda" desenhada, linhas simuladas
                    Bitmap bmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(bmp);
                    c.drawColor(0xFF1C2230);
                    android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                    p.setColor(Color.WHITE);
                    p.setTextSize(44);
                    p.setTextAlign(android.graphics.Paint.Align.CENTER);
                    c.drawText("I never thought I'd see you again,", 640, 560, p);
                    c.drawText("not after everything we've been through.", 640, 620, p);
                    p.setTextSize(30);
                    p.setColor(0xFF9BE7B8);
                    c.drawText("EXIT", 1180, 70, p);
                    OcrImageView iv = a.findViewById(R.id.ocrImage);
                    iv.setBitmap(bmp);
                    java.util.List<OcrImageView.Line> lines = new java.util.ArrayList<>();
                    lines.add(new OcrImageView.Line("EXIT", new android.graphics.Rect(1145, 40, 1215, 80), false));
                    lines.add(new OcrImageView.Line("I never thought I'd see you again,", new android.graphics.Rect(285, 522, 995, 572), true));
                    lines.add(new OcrImageView.Line("not after everything we've been through.", new android.graphics.Rect(245, 582, 1035, 632), true));
                    iv.setLines(lines);
                    a.findViewById(R.id.emptyState).setVisibility(View.GONE);
                    java.lang.reflect.Method m = OcrActivity.class.getDeclaredMethod("updatePreview");
                    m.setAccessible(true);
                    m.invoke(a);
                    idle();
                    save(a.getWindow().getDecorView(), "9_ocr");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }
}
