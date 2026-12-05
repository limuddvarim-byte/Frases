package com.rascunhodefrases.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Looper;
import android.text.Editable;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@LooperMode(LooperMode.Mode.PAUSED)
public class ScreensTest {
    private Context ctx;

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
        Prefs.get(ctx).setAiEnabled(false);
        Prefs.get(ctx).setAnimations(false);
    }

    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void mainScreenFormatsSavesCopiesAndDeletes() {
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                RecyclerView list = a.findViewById(R.id.list);
                list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY));
                list.layout(0, 0, 1080, 2200);
                idle();

                TextView total = a.findViewById(R.id.totalNumber);
                assertEquals("0", total.getText().toString());

                // Abre o editor
                a.findViewById(R.id.editorHeader).performClick();
                idle();
                assertEquals(View.VISIBLE, a.findViewById(R.id.editorPanel).getVisibility());

                RichEditText et = a.findViewById(R.id.editText);
                et.setText("Break a leg tonight");
                // Modo palavra: cursor dentro de "leg" e negrito
                a.findViewById(R.id.modeWord).performClick();
                et.setSelection(9);
                a.findViewById(R.id.btnBold).performClick();
                Editable e = et.getText();
                StyleSpan[] bold = e.getSpans(0, e.length(), StyleSpan.class);
                assertEquals(1, bold.length);
                assertEquals(Typeface.BOLD, bold[0].getStyle());
                assertEquals("leg", e.subSequence(e.getSpanStart(bold[0]), e.getSpanEnd(bold[0])).toString());

                // Modo tudo: cor laranja em tudo, depois itálico
                a.findViewById(R.id.modeAll).performClick();
                android.widget.LinearLayout colors = a.findViewById(R.id.colorRow);
                colors.getChildAt(2).performClick();
                a.findViewById(R.id.btnItalic).performClick();
                e = et.getText();
                ForegroundColorSpan[] fg = e.getSpans(0, e.length(), ForegroundColorSpan.class);
                assertEquals(1, fg.length);
                assertEquals(0, e.getSpanStart(fg[0]));
                assertEquals(e.length(), e.getSpanEnd(fg[0]));

                // Desfazer volta sem o itálico
                a.findViewById(R.id.btnUndo).performClick();
                e = et.getText();
                int italic = 0;
                for (StyleSpan s : e.getSpans(0, e.length(), StyleSpan.class)) if (s.getStyle() == Typeface.ITALIC) italic++;
                assertEquals(0, italic);

                // Modo letra: alterna cores
                a.findViewById(R.id.btnAlternate).performClick();

                // Salvar (IA desligada): vai direto para a lista
                a.findViewById(R.id.btnSave).performClick();
                idle();
                assertEquals("", et.getText().toString());
                assertEquals("1", total.getText().toString());
                List<Phrase> active = PhraseDb.get(a).active();
                assertEquals(1, active.size());
                assertTrue(active.get(0).content.contains("\"b\""));

                list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY));
                list.layout(0, 0, 1080, 2200);
                idle();
                RecyclerView.ViewHolder vh = list.findViewHolderForAdapterPosition(1);
                assertNotNull(vh);

                // Toque copia
                vh.itemView.findViewById(R.id.card).performClick();
                ClipboardManager cm = a.getSystemService(ClipboardManager.class);
                assertEquals("Break a leg tonight", cm.getPrimaryClip().getItemAt(0).getText().toString());

                // Toque longo abre o menu com Informações
                vh.itemView.findViewById(R.id.card).performLongClick();
                idle();

                // Apagar -> Frase aprendida
                PhraseDb.get(a).setStatus(active.get(0).id, Phrase.LEARNED, System.currentTimeMillis());
                long[] d = PhraseDb.today();
                assertEquals(1, PhraseDb.get(a).countTotal(d[0], d[1]));
                assertEquals(1, PhraseDb.get(a).countLearned(d[0], d[1]));
            });
        }
    }

    @Test
    public void animatedFlowMenuInfoAndDeleteSheet() {
        Prefs.get(ctx).setAnimations(true);
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                RecyclerView list = a.findViewById(R.id.list);
                Runnable layout = () -> {
                    list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY));
                    list.layout(0, 0, 1080, 2200);
                    Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));
                };
                layout.run();
                int before = PhraseDb.get(a).active().size();
                TextView learnedView = a.findViewById(R.id.learnedNumber);
                long[] d = PhraseDb.today();
                int learned0 = PhraseDb.get(a).countLearned(d[0], d[1]);

                a.findViewById(R.id.editorHeader).performClick();
                layout.run();
                RichEditText et = a.findViewById(R.id.editText);
                et.setText("It's not rocket science");
                a.findViewById(R.id.modeSelection).performClick();
                et.setSelection(9, 23);
                a.findViewById(R.id.btnUnderline).performClick();
                ((android.widget.LinearLayout) a.findViewById(R.id.highlightRow)).getChildAt(1).performClick();
                a.findViewById(R.id.btnSize).performClick();
                layout.run();
                a.findViewById(R.id.btnSave).performClick();
                layout.run();
                assertEquals(before + 1, PhraseDb.get(a).active().size());

                list.scrollToPosition(1);
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
                RecyclerView.ViewHolder vh = list.findViewHolderForAdapterPosition(1);
                assertNotNull(vh);
                View card = vh.itemView.findViewById(R.id.card);
                card.performLongClick();
                layout.run();
                android.app.Dialog menu = org.robolectric.shadows.ShadowDialog.getLatestDialog();
                assertNotNull(menu);
                assertTrue(menu.isShowing());
                menu.findViewById(R.id.menuInfo).performClick();
                layout.run();
                android.app.Dialog info = org.robolectric.shadows.ShadowDialog.getLatestDialog();
                assertNotNull(info);
                TextView date = info.findViewById(R.id.infoDate);
                assertEquals(new java.text.SimpleDateFormat("dd/MM/yyyy").format(new java.util.Date()), date.getText().toString());
                info.findViewById(R.id.infoClose).performClick();

                vh.itemView.findViewById(R.id.btnDelete).performClick();
                layout.run();
                android.app.Dialog sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog();
                assertTrue(sheet instanceof com.google.android.material.bottomsheet.BottomSheetDialog);
                sheet.findViewById(R.id.optLearned).performClick();
                layout.run();
                assertEquals(before, PhraseDb.get(a).active().size());
                assertEquals(learned0 + 1, PhraseDb.get(a).countLearned(d[0], d[1]));
                assertEquals(String.valueOf(learned0 + 1), learnedView.getText().toString());

                // Fecha o editor com animação
                a.findViewById(R.id.editorHeader).performClick();
                layout.run();
                assertEquals(View.GONE, a.findViewById(R.id.editorPanel).getVisibility());
            });
        }
        Prefs.get(ctx).setAnimations(false);
    }

    @Test
    public void ocrScreenOpens() {
        com.google.mlkit.common.sdkinternal.MlKitContext.initializeIfNeeded(ctx);
        try (ActivityScenario<OcrActivity> sc = ActivityScenario.launch(OcrActivity.class)) {
            sc.onActivity(a -> {
                idle();
                assertNotNull(a.findViewById(R.id.ocrImage));
                assertEquals(false, a.findViewById(R.id.btnUse).isEnabled());
            });
        }
    }

    @Test
    public void typoDeleteRemovesFromTotal() {
        PhraseDb db = PhraseDb.get(ctx);
        long[] d = PhraseDb.today();
        int total0 = db.countTotal(d[0], d[1]);
        int learned0 = db.countLearned(d[0], d[1]);
        int active0 = db.active().size();
        long now = System.currentTimeMillis();
        long a = db.insert(SpanCodec.encode("one"), "one", now);
        long b = db.insert(SpanCodec.encode("two"), "two", now);
        db.setStatus(a, Phrase.DELETED, now);
        db.setStatus(b, Phrase.LEARNED, now);
        // "one" (erro de digitação) sai do total; "two" (aprendida) continua no total e soma +1 em aprendidas
        assertEquals(total0 + 1, db.countTotal(d[0], d[1]));
        assertEquals(learned0 + 1, db.countLearned(d[0], d[1]));
        assertEquals(active0, db.active().size());
    }

    @Test
    public void otherScreensOpen() {
        try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
            sc.onActivity(a -> {
                a.findViewById(R.id.btnGoalPlus).performClick();
                assertEquals(11, Prefs.get(a).dailyGoal());
                a.findViewById(R.id.rowMerge).performClick();
                assertEquals(false, Prefs.get(a).mergeLines());
            });
        }
        for (int mode : new int[]{LockActivity.MODE_SET, LockActivity.MODE_UNLOCK, LockActivity.MODE_CHANGE}) {
            Intent i = new Intent(ctx, LockActivity.class).putExtra(LockActivity.EXTRA_MODE, mode);
            try (ActivityScenario<LockActivity> sc = ActivityScenario.launch(i)) {
                sc.onActivity(a -> assertNotNull(a.findViewById(R.id.keypad)));
            }
        }
        Intent r = new Intent(ctx, ReviewActivity.class).putExtra(ReviewActivity.EXTRA_CONTENT, SpanCodec.encode("I dont know"));
        try (ActivityScenario<ReviewActivity> sc = ActivityScenario.launch(r)) {
            sc.onActivity(a -> assertEquals("I dont know", ((TextView) a.findViewById(R.id.origText)).getText().toString()));
        }
    }

    @Test
    public void pinSetAndUnlockFlow() {
        Intent i = new Intent(ctx, LockActivity.class).putExtra(LockActivity.EXTRA_MODE, LockActivity.MODE_SET);
        try (ActivityScenario<LockActivity> sc = ActivityScenario.launchActivityForResult(i)) {
            sc.onActivity(a -> {
                int[] keys = {R.id.key1, R.id.key2, R.id.key3, R.id.key4};
                for (int k : keys) a.findViewById(k).performClick();
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300));
                assertEquals("Confirme o PIN", ((TextView) a.findViewById(R.id.lockSubtitle)).getText().toString());
                for (int k : keys) a.findViewById(k).performClick();
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300));
            });
            assertEquals(android.app.Activity.RESULT_OK, sc.getResult().getResultCode());
        }
        assertTrue(Prefs.get(ctx).checkPin("1234"));
        assertTrue(!Prefs.get(ctx).checkPin("4321"));
    }
}
