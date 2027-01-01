package com.rascunhodefrases.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Looper;
import android.text.Editable;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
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
import org.robolectric.shadows.ShadowDialog;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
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
        // Sem procurar atualização no GitHub durante os testes (o aviso apareceria no meio deles)
        Prefs.get(ctx).setLastUpdateCheck(System.currentTimeMillis());
        // O FileProvider guarda a pasta do app de um teste anterior (cada teste tem outra pasta)
        try {
            java.lang.reflect.Field f = androidx.core.content.FileProvider.class.getDeclaredField("sCache");
            f.setAccessible(true);
            ((java.util.Map<?, ?>) f.get(null)).clear();
        } catch (Exception ignored) {
            // versão sem cache
        }
    }

    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    /** Tema Preto AMOLED: escolhido nas configurações, a tela é refeita com o fundo #000000, sem pedir o PIN. */
    @Test
    public void amoledThemeIsTrueBlack() {
        Prefs prefs = Prefs.get(ctx);
        try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
            sc.onActivity(a -> {
                idle();
                assertFalse(Night.on);
                assertEquals("Claro", ((TextView) a.findViewById(R.id.themeValue)).getText().toString());
                a.findViewById(R.id.rowTheme).performClick();
                idle();
                androidx.appcompat.app.AlertDialog d = (androidx.appcompat.app.AlertDialog) ShadowDialog.getLatestDialog();
                d.getListView().performItemClick(d.getListView().getChildAt(1), 1, 1);
                idle();
            });
            assertEquals("amoled", prefs.theme());
            sc.recreate();
            sc.onActivity(a -> {
                idle();
                assertTrue(Night.on);
                assertEquals("Preto AMOLED", ((TextView) a.findViewById(R.id.themeValue)).getText().toString());
                assertEquals(0xFF000000, Ui.color(a, R.color.bg));
                assertEquals(0xFF000000, ((android.graphics.drawable.ColorDrawable) a.findViewById(R.id.root).getBackground()).getColor());
            });
        } finally {
            prefs.setTheme("light");
            Night.on = false;
        }
    }

    /** Tocar nos contadores esconde; a barra mostra de novo; a escolha fica guardada. */
    @Test
    public void countersHideAndComeBack() {
        for (boolean hidden : new boolean[]{false, true}) {
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    idle();
                    View card = a.findViewById(R.id.statsCard), bar = a.findViewById(R.id.statsBar);
                    assertEquals(hidden ? View.GONE : View.VISIBLE, card.getVisibility());
                    assertEquals(hidden ? View.VISIBLE : View.GONE, bar.getVisibility());
                    (hidden ? bar : card).performClick();
                    assertEquals(hidden ? View.VISIBLE : View.GONE, card.getVisibility());
                    assertEquals(hidden ? View.GONE : View.VISIBLE, bar.getVisibility());
                    assertEquals(!hidden, Prefs.get(a).statsHidden());
                });
            }
        }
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

                assertEquals(View.VISIBLE, a.findViewById(R.id.formatBar).getVisibility());

                RichEditText et = a.findViewById(R.id.editText);
                et.setText("Break a leg tonight");
                // Seleciona "leg" (como com o seletor do Android) e aplica negrito
                et.setSelection(8, 11);
                a.findViewById(R.id.btnBold).performClick();
                Editable e = et.getText();
                StyleSpan[] bold = e.getSpans(0, e.length(), StyleSpan.class);
                assertEquals(1, bold.length);
                assertEquals(Typeface.BOLD, bold[0].getStyle());
                assertEquals("leg", e.subSequence(e.getSpanStart(bold[0]), e.getSpanEnd(bold[0])).toString());

                // A seleção continua depois de aplicar (dá para combinar estilos)
                assertEquals(8, et.getSelectionStart());
                assertEquals(11, et.getSelectionEnd());

                // Seleciona tudo: cor laranja em tudo, depois itálico
                et.selectAll();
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

                // Uma cor em cada letra: seleciona a letra, toca na cor; depois outra letra, outra cor
                et.setSelection(0, 1);
                colors.getChildAt(1).performClick();
                et.setSelection(2, 3);
                colors.getChildAt(3).performClick();
                e = et.getText();
                assertEquals(RichEditorController.TEXT_COLORS[1], colorAt(e, 0));
                assertEquals(RichEditorController.TEXT_COLORS[2], colorAt(e, 1));
                assertEquals(RichEditorController.TEXT_COLORS[3], colorAt(e, 2));
                assertEquals(RichEditorController.TEXT_COLORS[2], colorAt(e, 3));

                // Sem seleção: o negrito vale para o que for digitado em seguida
                et.setSelection(et.length());
                a.findViewById(R.id.btnBold).performClick();
                et.getText().append("!");
                e = et.getText();
                boolean lastBold = false;
                for (StyleSpan sp : e.getSpans(e.length() - 1, e.length(), StyleSpan.class)) {
                    if (sp.getStyle() == Typeface.BOLD && e.getSpanEnd(sp) == e.length()) lastBold = true;
                }
                assertTrue(lastBold);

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
                list.scrollToPosition(1);
                idle();
                RecyclerView.ViewHolder vh = list.findViewHolderForAdapterPosition(1);
                assertNotNull(vh);

                // Toque copia
                vh.itemView.findViewById(R.id.card).performClick();
                ClipboardManager cm = a.getSystemService(ClipboardManager.class);
                assertEquals("Break a leg tonight!", cm.getPrimaryClip().getItemAt(0).getText().toString());
                // O aviso "Frase copiada" aparece sempre (também no Android 13 ou mais novo)
                TextView copied = ((ViewGroup) a.findViewById(android.R.id.content)).findViewWithTag("rf_pill");
                assertNotNull(copied);
                assertEquals("Frase copiada", copied.getText().toString());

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
                assertEquals(View.GONE, a.findViewById(R.id.formatBar).getVisibility());
            });
        }
        Prefs.get(ctx).setAnimations(false);
    }

    /** Estilo de quem cobre a letra i: cor, negrito ou sublinhado (o que o editor aplica). */
    private static boolean styledAt(Spanned s, int i) {
        for (Object sp : s.getSpans(i, i + 1, Object.class)) {
            if (s.getSpanStart(sp) > i || s.getSpanEnd(sp) <= i) continue;
            if (sp instanceof ForegroundColorSpan || sp instanceof android.text.style.UnderlineSpan) return true;
            if (sp instanceof StyleSpan && ((StyleSpan) sp).getStyle() != Typeface.NORMAL) return true;
        }
        return false;
    }

    private static boolean boldAt(Spanned s, int i) {
        for (StyleSpan sp : s.getSpans(i, i + 1, StyleSpan.class)) {
            if (s.getSpanStart(sp) <= i && s.getSpanEnd(sp) > i && sp.getStyle() == Typeface.BOLD) return true;
        }
        return false;
    }

    /** Depois de colorir, negritar e sublinhar uma seleção, o que for digitado em seguida sai no estilo padrão. */
    @Test
    public void typingAfterFormattedSelectionIsPlain() {
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                RecyclerView list = a.findViewById(R.id.list);
                list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY));
                list.layout(0, 0, 1080, 2200);
                idle();
                a.findViewById(R.id.editorHeader).performClick();
                idle();
                RichEditText et = a.findViewById(R.id.editText);
                et.setText("Hello world");
                et.setSelection(6, 11);
                android.widget.LinearLayout colors = a.findViewById(R.id.colorRow);
                colors.getChildAt(1).performClick();
                a.findViewById(R.id.btnBold).performClick();
                a.findViewById(R.id.btnUnderline).performClick();

                // Cursor no fim e digita: sai sem cor, sem negrito e sem sublinhado
                et.setSelection(et.length());
                et.getText().insert(et.length(), " again");
                Editable e = et.getText();
                assertEquals("Hello world again", e.toString());
                for (int i = 11; i < e.length(); i++) assertTrue("letra " + i + " sem estilo", !styledAt(e, i));
                assertEquals(RichEditorController.TEXT_COLORS[1], colorAt(e, 10));
                assertTrue(boldAt(e, 10));
                assertTrue(!styledAt(e, 5));

                // Teclado que reescreve a palavra inteira ao digitar colado nela ("world" -> "worlds")
                et.getText().replace(6, 11, "worlds");
                e = et.getText();
                assertEquals("Hello worlds again", e.toString());
                assertTrue("a letra nova sai no padrão", !styledAt(e, 11));
                assertEquals(RichEditorController.TEXT_COLORS[1], colorAt(e, 10));
                assertTrue(boldAt(e, 6));

                // Digitar no meio da palavra colorida continua com a cor dela
                et.getText().insert(8, "X");
                e = et.getText();
                assertEquals("Hello woXrlds again", e.toString());
                assertEquals(RichEditorController.TEXT_COLORS[1], colorAt(e, 8));
                assertTrue(boldAt(e, 8));

                // Correção automática dentro da palavra mantém o estilo ("woXrld" -> "world")
                et.getText().replace(6, 12, "world");
                e = et.getText();
                assertEquals("Hello worlds again", e.toString());
                for (int i = 6; i < 11; i++) assertEquals(RichEditorController.TEXT_COLORS[1], colorAt(e, i));
                assertTrue(!styledAt(e, 11));

                // Digitar antes da palavra colorida também sai no padrão
                et.getText().insert(6, "big ");
                e = et.getText();
                for (int i = 6; i < 10; i++) assertTrue(!styledAt(e, i));
                assertEquals(RichEditorController.TEXT_COLORS[1], colorAt(e, 10));

                // Mas se a pessoa ligar o negrito sem seleção, o que digitar sai em negrito
                et.setSelection(et.length());
                a.findViewById(R.id.btnBold).performClick();
                et.getText().insert(et.length(), "!");
                e = et.getText();
                assertTrue(boldAt(e, e.length() - 1));
                assertEquals(0, colorAt(e, e.length() - 1));
            });
        }
    }

    /**
     * Tirar a foto e voltar: o Android pode recriar a tela enquanto a câmera está aberta
     * (girar o celular, pouca memória). A foto tem que abrir mesmo assim, sem travar.
     */
    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void cameraPhotoSurvivesRecreation() throws Exception {
        com.google.mlkit.common.sdkinternal.MlKitContext.initializeIfNeeded(ctx);
        OcrActivity.testReader = bmp -> {
            java.util.List<OcrImageView.Line> l = new java.util.ArrayList<>();
            l.add(new OcrImageView.Line("I never thought I'd see you again,", new android.graphics.Rect(100, 400, 700, 440), false));
            l.add(new OcrImageView.Line("not after everything.", new android.graphics.Rect(160, 460, 640, 500), false));
            return l;
        };
        try (ActivityScenario<OcrActivity> sc = ActivityScenario.launch(OcrActivity.class)) {
            final int[] rc = new int[1];
            final android.net.Uri[] photo = new android.net.Uri[1];
            sc.onActivity(a -> {
                idle();
                // Abre na escolha entre Câmera e Galeria, sem abrir a câmera sozinho
                assertEquals(null, Shadows.shadowOf(a).getNextStartedActivityForResult());
                assertEquals(View.VISIBLE, a.findViewById(R.id.emptyState).getVisibility());
                assertEquals(View.VISIBLE, a.findViewById(R.id.emptyCamera).getVisibility());
                assertEquals(View.VISIBLE, a.findViewById(R.id.emptyGallery).getVisibility());
                a.findViewById(R.id.emptyCamera).performClick();
                org.robolectric.shadows.ShadowActivity.IntentForResult ifr = Shadows.shadowOf(a).getNextStartedActivityForResult();
                assertNotNull("abre a câmera", ifr);
                assertEquals(android.provider.MediaStore.ACTION_IMAGE_CAPTURE, ifr.intent.getAction());
                rc[0] = ifr.requestCode;
                photo[0] = ifr.intent.getParcelableExtra(android.provider.MediaStore.EXTRA_OUTPUT);
            });
            assertNotNull(photo[0]);

            // A câmera grava a foto no arquivo combinado
            java.io.File f = new java.io.File(new java.io.File(ctx.getCacheDir(), "images"), photo[0].getLastPathSegment());
            android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(800, 600, android.graphics.Bitmap.Config.ARGB_8888);
            new android.graphics.Canvas(bmp).drawColor(0xFF1C2230);
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
            }
            Shadows.shadowOf(ctx.getContentResolver()).registerInputStreamSupplier(photo[0], () -> {
                try {
                    return new java.io.FileInputStream(f);
                } catch (java.io.FileNotFoundException ex) {
                    throw new RuntimeException(ex);
                }
            });

            // O Android recria a tela enquanto a câmera está aberta, e depois entrega o resultado
            sc.recreate();
            sc.onActivity(a -> a.getActivityResultRegistry().dispatchResult(rc[0], android.app.Activity.RESULT_OK, new Intent()));
            waitFor(sc, a -> ((OcrImageView) a.findViewById(R.id.ocrImage)).lines().size() == 2);
            sc.onActivity(a -> {
                OcrImageView iv = a.findViewById(R.id.ocrImage);
                assertTrue(iv.hasBitmap());
                // Abre direto em tela cheia, com a barra para usar o texto
                assertEquals(View.VISIBLE, a.findViewById(R.id.fsBar).getVisibility());
                assertEquals(View.GONE, a.findViewById(R.id.ocrTopBar).getVisibility());
                assertEquals(View.GONE, a.findViewById(R.id.ocrPanel).getVisibility());
                assertTrue(a.findViewById(R.id.fsUse).isEnabled());
                // Desmarca a primeira linha
                iv.setSelected(iv.lines().get(0), false);
            });

            // Girar o celular com a foto aberta: a imagem, a seleção e a tela cheia voltam
            sc.recreate();
            waitFor(sc, a -> ((OcrImageView) a.findViewById(R.id.ocrImage)).lines().size() == 2);
            sc.onActivity(a -> {
                OcrImageView iv = a.findViewById(R.id.ocrImage);
                assertTrue(iv.hasBitmap());
                assertTrue(!iv.lines().get(0).selected);
                assertTrue(iv.lines().get(1).selected);
                assertEquals(View.VISIBLE, a.findViewById(R.id.fsBar).getVisibility());
                assertEquals("1 de 2 linhas selecionadas", ((TextView) a.findViewById(R.id.fsCount)).getText().toString());

                // Voltar sai da tela cheia (e não fecha a tela)
                a.getOnBackPressedDispatcher().onBackPressed();
                idle();
                assertTrue(!a.isFinishing());
                assertEquals(View.VISIBLE, a.findViewById(R.id.ocrPanel).getVisibility());
                assertEquals(View.GONE, a.findViewById(R.id.fsBar).getVisibility());

                // O botão de tela cheia abre de novo
                a.findViewById(R.id.btnFullscreen).performClick();
                idle();
                assertEquals(View.VISIBLE, a.findViewById(R.id.fsBar).getVisibility());

                // Usar texto manda só a linha marcada
                a.findViewById(R.id.fsUse).performClick();
                Intent next = Shadows.shadowOf(a).getNextStartedActivity();
                assertNotNull(next);
                assertEquals("not after everything.", next.getStringExtra(MainActivity.EXTRA_OCR_TEXT));
            });
        } finally {
            OcrActivity.testReader = null;
        }
    }

    private static android.net.Uri photoFile(String name, int width) throws Exception {
        java.io.File f = new java.io.File(ctx().getCacheDir(), name);
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(width, 600, android.graphics.Bitmap.Config.ARGB_8888);
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
        }
        android.net.Uri u = android.net.Uri.parse("content://fotos/" + name);
        Shadows.shadowOf(ctx().getContentResolver()).registerInputStreamSupplier(u, () -> {
            try {
                return new java.io.FileInputStream(f);
            } catch (java.io.FileNotFoundException ex) {
                throw new RuntimeException(ex);
            }
        });
        return u;
    }

    private static android.content.Context ctx() {
        return androidx.test.core.app.ApplicationProvider.getApplicationContext();
    }

    /** Duas fotos compartilhadas de uma vez: a segunda completa a frase, e tudo volta se a tela for recriada. */
    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void secondPhotoCompletesThePhrase() throws Exception {
        com.google.mlkit.common.sdkinternal.MlKitContext.initializeIfNeeded(ctx);
        // A largura diz qual é a foto
        OcrActivity.testReader = bmp -> {
            java.util.List<OcrImageView.Line> l = new java.util.ArrayList<>();
            if (bmp.getWidth() == 800) {
                l.add(new OcrImageView.Line("I always knew", new android.graphics.Rect(100, 400, 700, 440), false));
                l.add(new OcrImageView.Line("that one day...", new android.graphics.Rect(160, 460, 640, 500), false));
            } else {
                l.add(new OcrImageView.Line("...you'd come back.", new android.graphics.Rect(160, 460, 640, 500), false));
            }
            return l;
        };
        java.util.ArrayList<android.net.Uri> us = new java.util.ArrayList<>();
        us.add(photoFile("a.png", 800));
        us.add(photoFile("b.png", 700));
        Intent share = new Intent(ctx, OcrActivity.class).setAction(Intent.ACTION_SEND_MULTIPLE).setType("image/*");
        share.putParcelableArrayListExtra(Intent.EXTRA_STREAM, us);
        String whole = "I always knew that one day you'd come back.";
        try (ActivityScenario<OcrActivity> sc = ActivityScenario.launch(share)) {
            java.util.function.Predicate<OcrActivity> both = a -> whole.contentEquals(((TextView) a.findViewById(R.id.previewText)).getText());
            waitFor(sc, both);
            sc.onActivity(a -> {
                OcrImageView iv = a.findViewById(R.id.ocrImage);
                assertEquals(2, iv.lines().size());
                assertTrue(a.findViewById(R.id.fsUse).isEnabled());
                assertEquals(View.VISIBLE, a.findViewById(R.id.photoBar).getVisibility());
                assertEquals(View.GONE, a.findViewById(R.id.btnAddPhoto).getVisibility());
                a.findViewById(R.id.tabPhoto2).performClick();
                idle();
                assertEquals(1, iv.lines().size());
                assertEquals("Foto 2: 1 de 1 linha selecionada", ((TextView) a.findViewById(R.id.fsCount)).getText().toString());
            });

            sc.recreate();
            waitFor(sc, both);
            sc.onActivity(a -> {
                OcrImageView iv = a.findViewById(R.id.ocrImage);
                assertEquals("continua na segunda foto", 1, iv.lines().size());
                // Trocar a ordem
                a.findViewById(R.id.btnSwapPhotos).performClick();
                assertEquals("...you'd come back. I always knew that one day...", ((TextView) a.findViewById(R.id.previewText)).getText().toString());
                a.findViewById(R.id.btnSwapPhotos).performClick();
                // Tirar a segunda: volta a ser uma foto só, e dá para pôr outra
                a.findViewById(R.id.btnRemovePhoto).performClick();
                idle();
                assertEquals(2, iv.lines().size());
                assertEquals("I always knew that one day...", ((TextView) a.findViewById(R.id.previewText)).getText().toString());
                a.findViewById(R.id.btnAddPhoto).performClick();
                idle();
                assertEquals(View.VISIBLE, a.findViewById(R.id.emptyState).getVisibility());
                assertTrue(!iv.hasBitmap());
                // Com a primeira já escolhida, a galeria pede só uma
                a.findViewById(R.id.emptyGallery).performClick();
                org.robolectric.shadows.ShadowActivity.IntentForResult ifr = Shadows.shadowOf(a).getNextStartedActivityForResult();
                assertNotNull("abre a galeria", ifr);
                a.getActivityResultRegistry().dispatchResult(ifr.requestCode, android.app.Activity.RESULT_OK, new Intent().setData(us.get(1)));
            });
            waitFor(sc, both);
            sc.onActivity(a -> {
                a.findViewById(R.id.fsUse).performClick();
                Intent next = Shadows.shadowOf(a).getNextStartedActivity();
                assertNotNull(next);
                assertEquals(whole, next.getStringExtra(MainActivity.EXTRA_OCR_TEXT));
            });
        } finally {
            OcrActivity.testReader = null;
        }
    }

    /** A câmera que grava a foto mas responde "cancelado" também funciona; foto vazia não trava. */
    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void cameraOddResultsDoNotCrash() throws Exception {
        com.google.mlkit.common.sdkinternal.MlKitContext.initializeIfNeeded(ctx);
        OcrActivity.testReader = bmp -> new java.util.ArrayList<>();
        try (ActivityScenario<OcrActivity> sc = ActivityScenario.launch(OcrActivity.class)) {
            final int[] rc = new int[1];
            final android.net.Uri[] photo = new android.net.Uri[1];
            sc.onActivity(a -> {
                idle();
                a.findViewById(R.id.emptyCamera).performClick();
                org.robolectric.shadows.ShadowActivity.IntentForResult ifr = Shadows.shadowOf(a).getNextStartedActivityForResult();
                rc[0] = ifr.requestCode;
                photo[0] = ifr.intent.getParcelableExtra(android.provider.MediaStore.EXTRA_OUTPUT);
            });
            // Foto vazia (a câmera criou o arquivo e não gravou nada) com "deu certo": mostra o aviso, sem travar
            java.io.File f = new java.io.File(new java.io.File(ctx.getCacheDir(), "images"), photo[0].getLastPathSegment());
            assertTrue(f.createNewFile());
            Shadows.shadowOf(ctx.getContentResolver()).registerInputStreamSupplier(photo[0], () -> {
                try {
                    return new java.io.FileInputStream(f);
                } catch (java.io.FileNotFoundException ex) {
                    throw new RuntimeException(ex);
                }
            });
            sc.onActivity(a -> a.getActivityResultRegistry().dispatchResult(rc[0], android.app.Activity.RESULT_OK, new Intent()));
            waitFor(sc, a -> a.findViewById(R.id.emptyState).getVisibility() == View.VISIBLE);

            // Outra foto: a câmera grava, mas responde "cancelado". Abre mesmo assim
            final int[] rc2 = new int[1];
            final android.net.Uri[] photo2 = new android.net.Uri[1];
            sc.onActivity(a -> {
                a.findViewById(R.id.emptyCamera).performClick();
                org.robolectric.shadows.ShadowActivity.IntentForResult ifr = Shadows.shadowOf(a).getNextStartedActivityForResult();
                rc2[0] = ifr.requestCode;
                photo2[0] = ifr.intent.getParcelableExtra(android.provider.MediaStore.EXTRA_OUTPUT);
            });
            java.io.File f2 = new java.io.File(new java.io.File(ctx.getCacheDir(), "images"), photo2[0].getLastPathSegment());
            android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(400, 300, android.graphics.Bitmap.Config.ARGB_8888);
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(f2)) {
                bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out);
            }
            Shadows.shadowOf(ctx.getContentResolver()).registerInputStreamSupplier(photo2[0], () -> {
                try {
                    return new java.io.FileInputStream(f2);
                } catch (java.io.FileNotFoundException ex) {
                    throw new RuntimeException(ex);
                }
            });
            sc.onActivity(a -> a.getActivityResultRegistry().dispatchResult(rc2[0], android.app.Activity.RESULT_CANCELED, null));
            waitFor(sc, a -> ((OcrImageView) a.findViewById(R.id.ocrImage)).hasBitmap()
                    && "Nenhum texto encontrado".contentEquals(((TextView) a.findViewById(R.id.statusPill)).getText()));
            sc.onActivity(a -> {
                // Sem texto: não entra em tela cheia
                assertEquals(View.GONE, a.findViewById(R.id.fsBar).getVisibility());
                assertTrue(!a.isFinishing());
                // Cancelou de verdade (sem foto nova): continua mostrando a imagem anterior
                a.findViewById(R.id.srcCamera).performClick();
                org.robolectric.shadows.ShadowActivity.IntentForResult ifr = Shadows.shadowOf(a).getNextStartedActivityForResult();
                a.getActivityResultRegistry().dispatchResult(ifr.requestCode, android.app.Activity.RESULT_CANCELED, null);
                idle();
                assertTrue(((OcrImageView) a.findViewById(R.id.ocrImage)).hasBitmap());
                // A foto que está na tela não foi apagada ao abrir a câmera de novo
                assertTrue(f2.exists());
                // Mais uma foto, e a tela fecha no meio da leitura: o resultado atrasado é ignorado
                a.findViewById(R.id.srcCamera).performClick();
                ifr = Shadows.shadowOf(a).getNextStartedActivityForResult();
                java.io.File f3 = new java.io.File(new java.io.File(ctx.getCacheDir(), "images"),
                        ((android.net.Uri) ifr.intent.getParcelableExtra(android.provider.MediaStore.EXTRA_OUTPUT)).getLastPathSegment());
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(f3)) {
                    bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out);
                } catch (java.io.IOException ex) {
                    throw new RuntimeException(ex);
                }
                a.getActivityResultRegistry().dispatchResult(ifr.requestCode, android.app.Activity.RESULT_OK, new Intent());
            });
        } finally {
            OcrActivity.testReader = null;
        }
        idle();
    }

    private static void waitFor(ActivityScenario<OcrActivity> sc, java.util.function.Predicate<OcrActivity> done) throws InterruptedException {
        final boolean[] ok = new boolean[1];
        for (int i = 0; i < 250 && !ok[0]; i++) {
            Thread.sleep(20);
            idle();
            sc.onActivity(a -> ok[0] = done.test(a));
        }
        assertTrue("esperou a imagem carregar", ok[0]);
    }

    /** "Enviar frase p/ app" no menu de copiar e colar de outros apps: o texto vai direto para o editor. */
    @Test
    public void sendToEditorFromTextSelectionMenu() {
        // O Android encontra a opção para o menu de texto selecionado
        Intent q = new Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain");
        boolean listed = false;
        for (android.content.pm.ResolveInfo ri : ctx.getPackageManager().queryIntentActivities(q, 0)) {
            if (SendToEditorActivity.class.getName().equals(ri.activityInfo.name)) {
                listed = true;
                // O nome que aparece no menu
                assertEquals("Enviar frase p/ app", ri.loadLabel(ctx.getPackageManager()).toString());
            }
        }
        assertTrue("aparece no menu de copiar e colar", listed);

        Intent pt = new Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
                .setClassName(ctx, SendToEditorActivity.class.getName())
                .putExtra(Intent.EXTRA_PROCESS_TEXT, "  Break a leg!  ")
                .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true);
        SendToEditorActivity send = org.robolectric.Robolectric.buildActivity(SendToEditorActivity.class, pt).create().get();
        assertTrue("não fica aberta", send.isFinishing());
        Intent next = Shadows.shadowOf(send).getNextStartedActivity();
        assertNotNull(next);
        assertEquals(MainActivity.class.getName(), next.getComponent().getClassName());
        assertEquals("Break a leg!", next.getStringExtra(MainActivity.EXTRA_EDITOR_TEXT));
        assertTrue((next.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);

        // Nada selecionado: não abre nada
        SendToEditorActivity empty = org.robolectric.Robolectric.buildActivity(SendToEditorActivity.class,
                new Intent(Intent.ACTION_PROCESS_TEXT).putExtra(Intent.EXTRA_PROCESS_TEXT, "   ")).create().get();
        assertEquals(null, Shadows.shadowOf(empty).getNextStartedActivity());

        // O app abre com o texto no editor
        Prefs.get(ctx).setDraft(null);
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(next)) {
            sc.onActivity(a -> {
                idle();
                RichEditText et = a.findViewById(R.id.editText);
                assertEquals("Break a leg!", et.getText().toString());
                assertEquals(View.VISIBLE, a.findViewById(R.id.editorPanel).getVisibility());
                // Recriar a tela não cola o texto de novo
            });
            sc.recreate();
            sc.onActivity(a -> {
                idle();
                RichEditText et = a.findViewById(R.id.editText);
                assertEquals("Break a leg!", et.getText().toString());
            });
        }

        // No próprio editor a opção fica escondida (só a do Rascunho, as de outros apps continuam)
        android.view.Menu m = new android.widget.PopupMenu(ctx, new View(ctx)).getMenu();
        m.add(0, 0, 0, "Copiar");
        m.add(0, 0, 100, "Enviar frase p/ app").setIntent(new Intent().setClassName(ctx.getPackageName(), SendToEditorActivity.class.getName()));
        m.add(0, 0, 101, "Traduzir").setIntent(new Intent().setClassName("com.example.translate", "com.example.translate.Process"));
        assertTrue(RichEditText.hideOwnItems(m, ctx.getPackageName()));
        assertTrue(m.getItem(0).isVisible());
        assertTrue(!m.getItem(1).isVisible());
        assertTrue(m.getItem(2).isVisible());
    }

    /** App padrão da tela dividida: o atalho da tela inicial abre ele direto, ao lado. */
    @Test
    public void splitShortcutOpensDefaultApp() {
        android.content.ComponentName cn = new android.content.ComponentName("com.example.notes", "com.example.notes.Main");
        Shadows.shadowOf(ctx.getPackageManager()).addActivityIfNotPresent(cn);
        android.content.IntentFilter launcher = new android.content.IntentFilter(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        try {
            Shadows.shadowOf(ctx.getPackageManager()).addIntentFilterForActivity(cn, launcher);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
        Prefs.get(ctx).setSplitApp(cn.flattenToString());
        assertEquals(cn, SplitScreen.defaultApp(ctx));
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                a.findViewById(R.id.btnSplit).performClick();
                Intent next = Shadows.shadowOf(a).getNextStartedActivity();
                assertNotNull(next);
                assertEquals(cn, next.getComponent());
                assertTrue((next.getFlags() & Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT) != 0);
            });
        }
        // App desinstalado: volta a perguntar
        Prefs.get(ctx).setSplitApp("com.gone/.Main");
        assertEquals(null, SplitScreen.defaultApp(ctx));
        Prefs.get(ctx).setSplitApp(null);
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                a.findViewById(R.id.btnSplit).performClick();
                idle();
                android.app.Dialog d = org.robolectric.shadows.ShadowDialog.getLatestDialog();
                assertNotNull("pergunta qual app abrir", d);
                assertTrue(d.isShowing());
            });
        }
    }

    private static void layoutList(RecyclerView list) {
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 2200);
        idle();
    }

    /** O cartão da frase na posição (a 0 é o cabeçalho), rolando até ela. */
    private static View cardAt(RecyclerView list, int pos) {
        layoutList(list);
        list.scrollToPosition(pos);
        idle();
        RecyclerView.ViewHolder vh = list.findViewHolderForAdapterPosition(pos);
        if (vh == null) {
            // A janela de teste é pequena: mede a lista maior, sem deixar a janela refazer o tamanho
            list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY));
            list.layout(0, 0, 1080, 2200);
            vh = list.findViewHolderForAdapterPosition(pos);
        }
        assertNotNull(vh);
        return vh.itemView.findViewById(R.id.card);
    }

    private static void registerActivity(Context ctx, String pkg, android.content.IntentFilter filter) {
        android.content.ComponentName cn = new android.content.ComponentName(pkg, pkg + ".Main");
        Shadows.shadowOf(ctx.getPackageManager()).addActivityIfNotPresent(cn);
        try {
            Shadows.shadowOf(ctx.getPackageManager()).addIntentFilterForActivity(cn, filter);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    /**
     * Segurar a frase: o menu manda o pedido (em inglês) para o ChatGPT, o Claude ou o Gemini. Com o
     * app da IA instalado, vai para ele; sem o app, abre o site. O pedido também fica copiado.
     */
    @Test
    public void phraseMenuSendsEnglishPromptsToAiApps() {
        String content = AiAudioTest.rich("I really look forward to seeing you\nnext week", "look forward");
        PhraseDb.get(ctx).insert(content, "I really look forward to seeing you\nnext week", System.currentTimeMillis());
        android.content.IntentFilter share = new android.content.IntentFilter(Intent.ACTION_SEND);
        share.addCategory(Intent.CATEGORY_DEFAULT);
        try {
            share.addDataType("text/plain");
        } catch (android.content.IntentFilter.MalformedMimeTypeException e) {
            throw new RuntimeException(e);
        }
        registerActivity(ctx, "com.openai.chatgpt", share); // só o ChatGPT instalado
        android.content.IntentFilter web = new android.content.IntentFilter(Intent.ACTION_VIEW);
        web.addCategory(Intent.CATEGORY_DEFAULT);
        web.addCategory(Intent.CATEGORY_BROWSABLE);
        web.addDataScheme("https");
        registerActivity(ctx, "com.example.browser", web);
        Shadows.shadowOf((android.app.Application) ctx).checkActivities(true);
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                RecyclerView list = a.findViewById(R.id.list);
                layoutList(list);
                View card = cardAt(list, 1);
                ClipboardManager cm = a.getSystemService(ClipboardManager.class);

                // Sem áudio ligado: o menu não tem "Escutar áudio"
                card.performLongClick();
                idle();
                android.app.Dialog menu = ShadowDialog.getLatestDialog();
                assertEquals(View.GONE, menu.findViewById(R.id.menuListen).getVisibility());
                assertEquals(View.VISIBLE, menu.findViewById(R.id.aiReviewGroup).getVisibility());
                assertEquals(View.VISIBLE, menu.findViewById(R.id.aiMeaningGroup).getVisibility());

                // Revisar no ChatGPT: vai para o app, com o pedido
                menu.findViewById(R.id.aiReviewChatgpt).performClick();
                idle();
                Intent next = Shadows.shadowOf(a).getNextStartedActivity();
                assertEquals(Intent.ACTION_SEND, next.getAction());
                assertEquals("com.openai.chatgpt", next.getPackage());
                String review = next.getStringExtra(Intent.EXTRA_TEXT);
                assertTrue(review.startsWith("Please proofread this English sentence."));
                assertTrue(review.contains("Sentence: \"I really look forward to seeing you next week\""));
                assertTrue(review.contains("Reply only in English"));
                assertEquals(review, cm.getPrimaryClip().getItemAt(0).getText().toString());

                // Significado no Claude (app não instalado): abre o site com o pedido no endereço
                card.performLongClick();
                idle();
                ShadowDialog.getLatestDialog().findViewById(R.id.aiMeaningClaude).performClick();
                idle();
                next = Shadows.shadowOf(a).getNextStartedActivity();
                assertEquals(Intent.ACTION_VIEW, next.getAction());
                assertEquals("claude.ai", next.getData().getHost());
                String meaning = next.getData().getQueryParameter("q");
                assertTrue(meaning.contains("I marked in bold the expression I want to understand: \"look forward\"."));
                assertTrue(meaning.contains("If it is wrong or incomplete"));
                assertTrue(meaning.endsWith("Reply only in English."));
                assertEquals(meaning, cm.getPrimaryClip().getItemAt(0).getText().toString());

                // Gemini: abre o site; o pedido fica copiado para colar
                card.performLongClick();
                idle();
                ShadowDialog.getLatestDialog().findViewById(R.id.aiReviewGemini).performClick();
                idle();
                next = Shadows.shadowOf(a).getNextStartedActivity();
                assertEquals("https://gemini.google.com/app", next.getDataString());
                assertEquals(review, cm.getPrimaryClip().getItemAt(0).getText().toString());
            });
        } finally {
            Shadows.shadowOf((android.app.Application) ctx).checkActivities(false);
        }
        // Frase sem negrito: só o pedido de revisão
        PhraseDb db = PhraseDb.get(ctx);
        for (Phrase p : db.active()) db.setStatus(p.id, Phrase.LEARNED, System.currentTimeMillis());
        db.insert(SpanCodec.encode("No bold here"), "No bold here", System.currentTimeMillis());
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                RecyclerView list = a.findViewById(R.id.list);
                layoutList(list);
                cardAt(list, 1).performLongClick();
                idle();
                android.app.Dialog menu = ShadowDialog.getLatestDialog();
                assertEquals(View.VISIBLE, menu.findViewById(R.id.aiReviewGroup).getVisibility());
                assertEquals(View.GONE, menu.findViewById(R.id.aiMeaningGroup).getVisibility());
            });
        }
    }

    /** Áudio ligado: o alto-falante depois da contagem baixa o áudio de todas; "Escutar áudio" toca a frase. */
    @Test
    public void speakerDownloadsAllAudioAndMenuPlaysIt() {
        AiAudioTest.useTestKey();
        FakeEleven fake = new FakeEleven();
        PhraseAudio.get(ctx).http = fake;
        AiAudioTest.clearAudio(ctx);
        Prefs prefs = Prefs.get(ctx);
        prefs.forgetAudioFolderAsked();
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(ds -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(1500, 0));
        PhraseDb db = PhraseDb.get(ctx);
        for (Phrase p : db.active()) db.setStatus(p.id, Phrase.LEARNED, System.currentTimeMillis());
        db.insert(SpanCodec.encode("Break a leg"), "Break a leg", System.currentTimeMillis());
        db.insert(SpanCodec.encode("It's not rocket science"), "It's not rocket science", System.currentTimeMillis());
        try {
            // Desligado: sem alto-falante
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    layoutList(a.findViewById(R.id.list));
                    assertEquals(View.GONE, a.findViewById(R.id.btnTts).getVisibility());
                });
            }
            prefs.setElevenKey(FakeEleven.KEY);
            prefs.setTtsVoice("voz-sarah", "Sarah");
            prefs.setTtsEnabled(true);
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    RecyclerView list = a.findViewById(R.id.list);
                    layoutList(list);
                    android.widget.ImageButton btn = a.findViewById(R.id.btnTts);
                    assertEquals(View.VISIBLE, btn.getVisibility());
                    assertEquals("2 frases", ((TextView) a.findViewById(R.id.listCount)).getText().toString());
                    assertTrue(btn.getContentDescription().toString().startsWith("Baixar o áudio de todas as frases"));

                    fake.delayMs = 150;
                    btn.performClick();
                    idle();
                    // Na primeira vez pergunta onde guardar: aqui, dentro do app
                    AlertDialog where = (AlertDialog) ShadowDialog.getLatestDialog();
                    assertTrue(where.isShowing());
                    assertEquals("Onde guardar os áudios?", dialogTitle(where));
                    assertFalse(PhraseAudio.get(a).batchRunning());
                    where.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
                    Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(10));
                    assertTrue(PhraseAudio.get(a).batchRunning());
                    assertEquals(View.VISIBLE, a.findViewById(R.id.ttsProgress).getVisibility());
                    AiAudioTest.waitFor(() -> !PhraseAudio.get(a).batchRunning());
                    fake.delayMs = 0;
                    assertEquals(2, fake.count("/v1/text-to-speech/voz-sarah"));
                    assertEquals(View.GONE, a.findViewById(R.id.ttsProgress).getVisibility());
                    assertTrue(btn.getContentDescription().toString().startsWith("Todas as frases já têm áudio"));

                    // Segurar a frase: "Escutar áudio" toca o áudio guardado (sem gerar de novo)
                    View card = cardAt(list, 1);
                    card.performLongClick();
                    idle();
                    android.app.Dialog menu = ShadowDialog.getLatestDialog();
                    View listen = menu.findViewById(R.id.menuListen);
                    assertEquals(View.VISIBLE, listen.getVisibility());
                    listen.performClick();
                    idle();
                    assertNotNull("a frase fica marcada enquanto toca", card.getTag(R.id.tag_speaking));
                    assertEquals(2, fake.count("/v1/text-to-speech/"));
                    Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3));
                    assertEquals(null, card.getTag(R.id.tag_speaking));
                });
            }
            // Desligado nas configurações: o alto-falante some
            prefs.setTtsEnabled(false);
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    layoutList(a.findViewById(R.id.list));
                    assertEquals(View.GONE, a.findViewById(R.id.btnTts).getVisibility());
                    cardAt(a.findViewById(R.id.list), 1).performLongClick();
                    idle();
                    assertEquals(View.GONE, ShadowDialog.getLatestDialog().findViewById(R.id.menuListen).getVisibility());
                });
            }
        } finally {
            prefs.setElevenKey(null);
            prefs.setTtsVoice("", "");
        }
    }

    /** O cartão de uma frase do Treino (medindo a lista como uma tela de celular). */
    private static View trainCard(TrainingActivity a, int pos) {
        RecyclerView list = a.findViewById(R.id.trainList);
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 2200);
        idle();
        RecyclerView.ViewHolder vh = list.findViewHolderForAdapterPosition(pos);
        assertNotNull(vh);
        return vh.itemView;
    }

    private static String trainText(TrainingActivity a, int pos) {
        return ((TextView) trainCard(a, pos).findViewById(R.id.tcText)).getText().toString();
    }

    private static void idleMs(long ms) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms));
    }

    /**
     * Treino: o fone ao lado da câmera abre as frases que têm áudio (sem tradução nem explicação); o play
     * do meio toca todas de cima para baixo respeitando as repetições; o ▶ de uma frase toca só ela;
     * esconder as frases; a palavra falada (função de teste) e trocar a voz ali mesmo.
     */
    @Test
    public void trainingTabPlaysAllWithRepeatsHidesTextAndChangesVoice() {
        AiAudioTest.useTestKey();
        FakeEleven fake = new FakeEleven();
        PhraseAudio.get(ctx).http = fake;
        AiAudioTest.clearAudio(ctx);
        Prefs prefs = Prefs.get(ctx);
        prefs.setAudioFolderAsked();
        prefs.setTrainRepeats(new java.util.HashMap<>());
        prefs.setTrainHideText(false);
        prefs.setWordHighlight(false);
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(ds -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(1500, 0));
        PhraseDb db = PhraseDb.get(ctx);
        for (Phrase p : db.active()) db.setStatus(p.id, Phrase.LEARNED, System.currentTimeMillis());
        long t = System.currentTimeMillis();
        db.insert(SpanCodec.encode("Break a leg"), "Break a leg", t - 3000);
        db.insert(SpanCodec.encode("It's not rocket science"), "It's not rocket science", t - 2000);
        db.insert(SpanCodec.encode("We are gonna get you cleaned up."), "We are gonna get you cleaned up.", t - 1000);
        List<String> order = Arrays.asList("We are gonna get you cleaned up.", "It's not rocket science", "Break a leg");
        try {
            // O fone fica logo depois da câmera e abre o Treino
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    View cam = a.findViewById(R.id.btnCamera);
                    View train = a.findViewById(R.id.btnTrain);
                    ViewGroup bar = (ViewGroup) cam.getParent();
                    assertEquals(bar.indexOfChild(cam) + 1, bar.indexOfChild(train));
                    assertEquals(View.VISIBLE, train.getVisibility());
                    train.performClick();
                    Intent next = Shadows.shadowOf(a).getNextStartedActivity();
                    assertEquals(TrainingActivity.class.getName(), next.getComponent().getClassName());
                });
            }
            // Áudio desligado: diz onde ligar
            try (ActivityScenario<TrainingActivity> sc = ActivityScenario.launch(TrainingActivity.class)) {
                sc.onActivity(a -> {
                    idle();
                    assertEquals(View.VISIBLE, a.findViewById(R.id.emptyBox).getVisibility());
                    assertEquals("O áudio das frases está desligado.", ((TextView) a.findViewById(R.id.emptyTitle)).getText().toString());
                    assertFalse(a.findViewById(R.id.btnPlayAll).isEnabled());
                });
            }
            prefs.setElevenKey(FakeEleven.KEY);
            prefs.setTtsVoice("voz-sarah", "Sarah");
            prefs.setTtsEnabled(true);
            try (ActivityScenario<TrainingActivity> sc = ActivityScenario.launch(TrainingActivity.class)) {
                sc.onActivity(a -> {
                    // Nenhuma frase com áudio ainda: baixa daqui mesmo
                    AiAudioTest.waitFor(() -> "Nenhuma frase com áudio ainda.".equals(((TextView) a.findViewById(R.id.emptyTitle)).getText().toString()));
                    TextView emptyBtn = a.findViewById(R.id.emptyBtn);
                    assertEquals("Baixar o áudio das frases", emptyBtn.getText().toString());
                    emptyBtn.performClick();
                    AiAudioTest.waitFor(() -> !PhraseAudio.get(a).batchRunning() && a.items.size() == 3);
                    assertEquals(3, fake.count("/v1/text-to-speech/voz-sarah"));
                    assertEquals(View.GONE, a.findViewById(R.id.emptyBox).getVisibility());
                    // As frases da lista, na mesma ordem (a mais nova em cima), só o texto
                    for (int i = 0; i < 3; i++) assertEquals(order.get(i), trainText(a, i));
                    assertEquals("Sarah", ((TextView) a.findViewById(R.id.btnVoice)).getText().toString());
                    assertTrue(((TextView) a.findViewById(R.id.trainSub)).getText().toString().startsWith("3 frases com áudio"));

                    // Repetir a 2ª frase 3 vezes
                    trainCard(a, 1).findViewById(R.id.tcRep).performClick();
                    idle();
                    com.google.android.material.bottomsheet.BottomSheetDialog rep = a.repeatSheet();
                    assertNotNull(rep);
                    assertNotNull(rep.findViewById(android.R.id.content).findViewWithTag("rep10"));
                    rep.findViewById(android.R.id.content).findViewWithTag("rep3").performClick();
                    idle();
                    assertFalse(rep.isShowing());
                    assertEquals(Integer.valueOf(3), prefs.trainRepeats().get(a.items.get(1).key));
                    assertEquals("3×", ((TextView) trainCard(a, 1).findViewById(R.id.tcRep)).getText().toString());
                    assertEquals("1×", ((TextView) trainCard(a, 0).findViewById(R.id.tcRep)).getText().toString());

                    // O play do meio: começa na de cima, com o contorno azul
                    ImageButton playAll = a.findViewById(R.id.btnPlayAll);
                    assertEquals("Tocar todas", ((TextView) a.findViewById(R.id.playLabel)).getText().toString());
                    playAll.performClick();
                    idle();
                    assertEquals(0, a.playingIndex());
                    assertTrue(trainCard(a, 0).isActivated());
                    assertFalse(trainCard(a, 1).isActivated());
                    assertEquals("Parar", ((TextView) a.findViewById(R.id.playLabel)).getText().toString());
                    assertTrue((a.getWindow().getAttributes().flags & android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0);
                    // Fim do áudio (1,5 s) + pausa: a 2ª frase, que toca 3 vezes
                    idleMs(1500 + Training.GAP_NEXT_MS + 50);
                    assertEquals(1, a.playingIndex());
                    assertEquals(1, a.playingRound());
                    assertTrue(trainCard(a, 1).isActivated());
                    idleMs(1500 + Training.GAP_REPEAT_MS + 50);
                    assertEquals(1, a.playingIndex());
                    assertEquals(2, a.playingRound());
                    assertEquals("2/3", ((TextView) trainCard(a, 1).findViewById(R.id.tcRep)).getText().toString());
                    idleMs(1500 + Training.GAP_REPEAT_MS + 50);
                    assertEquals(3, a.playingRound());
                    idleMs(1500 + Training.GAP_NEXT_MS + 50);
                    assertEquals(2, a.playingIndex());
                    // Parar
                    playAll.performClick();
                    idle();
                    assertEquals(-1, a.playingIndex());
                    assertFalse(trainCard(a, 2).isActivated());
                    assertEquals("Tocar todas", ((TextView) a.findViewById(R.id.playLabel)).getText().toString());

                    // Esconder as frases: só os áudios
                    a.findViewById(R.id.btnHide).performClick();
                    idle();
                    assertTrue(prefs.trainHideText());
                    for (int i = 0; i < 3; i++) assertEquals("Áudio " + (i + 1), trainText(a, i));
                    assertEquals("Mostrar as frases", a.findViewById(R.id.btnHide).getContentDescription().toString());

                    // O ▶ de uma frase toca só ela (e para no fim)
                    trainCard(a, 2).findViewById(R.id.tcPlay).performClick();
                    idle();
                    assertEquals(2, a.playingIndex());
                    assertEquals("Parar esta frase", ((TextView) a.findViewById(R.id.playLabel)).getText().toString());
                    idleMs(1500 + Training.GAP_NEXT_MS + 50);
                    assertEquals(-1, a.playingIndex());
                    a.findViewById(R.id.btnHide).performClick();
                    idle();
                    assertEquals(order.get(0), trainText(a, 0));

                    // Função de teste: a palavra que o áudio está falando (tempo estimado nos áudios de antes)
                    prefs.setWordHighlight(true);
                    trainCard(a, 0).findViewById(R.id.tcPlay).performClick();
                    idle();
                    idleMs(100);
                    assertEquals(0, a.highlightedWord());
                    idleMs(700);
                    int mid = a.highlightedWord();
                    assertTrue("a palavra muda com o áudio: " + mid, mid > 0 && mid < 7);
                    CharSequence shown = ((TextView) trainCard(a, 0).findViewById(R.id.tcText)).getText();
                    assertTrue(shown instanceof android.text.Spanned);
                    android.text.style.BackgroundColorSpan[] marks = ((android.text.Spanned) shown).getSpans(0, shown.length(), android.text.style.BackgroundColorSpan.class);
                    assertEquals(1, marks.length);
                    int[] w = Training.wordSpans(order.get(0)).get(mid);
                    assertEquals(w[0], ((android.text.Spanned) shown).getSpanStart(marks[0]));
                    idleMs(1500);
                    assertEquals(-1, a.playingIndex());

                    // Trocar a voz aqui mesmo: os áudios do treino são gerados de novo (com o tempo das palavras)
                    a.findViewById(R.id.btnVoice).performClick();
                    idle();
                    android.app.Dialog sheet = ShadowDialog.getLatestDialog();
                    RecyclerView voices = sheet.findViewById(R.id.voiceList);
                    AiAudioTest.waitFor(() -> voices.getAdapter().getItemCount() == 2);
                    voices.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY));
                    voices.layout(0, 0, 1000, 1200);
                    idle();
                    View george = voices.findViewHolderForAdapterPosition(1).itemView;
                    assertEquals("George", ((TextView) george.findViewById(R.id.voiceName)).getText().toString());
                    george.findViewById(R.id.voicePick).performClick();
                    AiAudioTest.waitFor(() -> !sheet.isShowing() && "voz-george".equals(prefs.ttsVoiceId()));
                    AiAudioTest.waitFor(() -> !PhraseAudio.get(a).batchRunning() && a.items.size() == 3 && !a.items.get(0).pending);
                    idle();
                    assertEquals(3, fake.count("/v1/text-to-speech/voz-george/with-timestamps"));
                    assertEquals("George", ((TextView) a.findViewById(R.id.btnVoice)).getText().toString());
                    int[][] times = PhraseAudio.get(a).wordTimes(order.get(0));
                    assertNotNull("o tempo das palavras ficou guardado", times);
                    assertEquals(7, times.length);
                    // Os áudios com a voz de antes continuam na pasta (dá para voltar sem gastar créditos)
                    assertTrue(new java.io.File(PhraseAudio.get(a).inAppDir(), ElevenLabs.audioFileName("voz-sarah", order.get(0))).exists());
                    assertTrue(new java.io.File(PhraseAudio.get(a).inAppDir(), ElevenLabs.audioFileName("voz-george", order.get(0))).exists());
                });
            }
        } finally {
            prefs.setWordHighlight(false);
            prefs.setTrainHideText(false);
            prefs.setTrainRepeats(new java.util.HashMap<>());
            prefs.setElevenKey(null);
            prefs.setTtsVoice("", "");
        }
    }

    private static String dialogTitle(AlertDialog d) {
        TextView t = d.findViewById(androidx.appcompat.R.id.alertTitle);
        return t == null ? "" : t.getText().toString();
    }

    /** Primeiro download: escolhe uma pasta do celular e os áudios vão para lá, com o texto no nome. */
    @Test
    public void firstDownloadAsksWhereAndUsesTheChosenFolder() throws Exception {
        AiAudioTest.useTestKey();
        FakeEleven fake = new FakeEleven();
        PhraseAudio.get(ctx).http = fake;
        AiAudioTest.clearAudio(ctx);
        java.io.File tmp = java.nio.file.Files.createTempDirectory("pastas").toFile();
        FakeDocs.install(tmp);
        android.net.Uri tree = FakeDocs.tree("Music/Rascunho de Frases");
        java.io.File folder = new java.io.File(tmp, "Music/Rascunho de Frases");
        Prefs prefs = Prefs.get(ctx);
        prefs.forgetAudioFolderAsked();
        PhraseDb db = PhraseDb.get(ctx);
        for (Phrase p : db.active()) db.setStatus(p.id, Phrase.LEARNED, System.currentTimeMillis());
        db.insert(SpanCodec.encode("Break a leg"), "Break a leg", System.currentTimeMillis());
        prefs.setElevenKey(FakeEleven.KEY);
        prefs.setTtsVoice("voz-sarah", "Sarah");
        prefs.setTtsEnabled(true);
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                layoutList(a.findViewById(R.id.list));
                a.findViewById(R.id.btnTts).performClick();
                idle();
                AlertDialog where = (AlertDialog) ShadowDialog.getLatestDialog();
                assertEquals("Onde guardar os áudios?", dialogTitle(where));
                where.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                idle();
                // Abre o seletor de pastas do Android, começando na pasta Música
                Intent pick = Shadows.shadowOf(a).getNextStartedActivityForResult().intent;
                assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, pick.getAction());
                assertEquals(AudioFolder.startAt(), pick.getParcelableExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI));
                Shadows.shadowOf(a).receiveResult(pick, Activity.RESULT_OK, new Intent().setData(tree));
                AiAudioTest.waitFor(() -> !PhraseAudio.get(a).inApp() && !PhraseAudio.get(a).batchRunning() && fake.count("/v1/text-to-speech/") == 1);
                assertEquals(tree.toString(), prefs.audioFolder());
                assertTrue(prefs.audioFolderAsked());
                assertTrue(new java.io.File(folder, ElevenLabs.audioFileName("voz-sarah", "Break a leg")).length() > 0);
                assertTrue(((android.widget.ImageButton) a.findViewById(R.id.btnTts)).getContentDescription().toString().startsWith("Todas as frases já têm áudio"));
                // Da segunda vez não pergunta mais
                a.findViewById(R.id.btnTts).performClick();
                idle();
                AiAudioTest.waitFor(() -> !PhraseAudio.get(a).batchRunning());
                assertTrue("nenhuma pergunta nova", ShadowDialog.getLatestDialog() == where && !where.isShowing());
            });
            // Configurações: mostra a pasta e as opções
            try (ActivityScenario<SettingsActivity> st = ActivityScenario.launch(SettingsActivity.class)) {
                st.onActivity(s -> {
                    idle();
                    assertEquals("Rascunho de Frases", ((TextView) s.findViewById(R.id.audioFolderValue)).getText().toString());
                    s.findViewById(R.id.rowAudioFolder).performClick();
                    idle();
                    AlertDialog d = (AlertDialog) ShadowDialog.getLatestDialog();
                    assertEquals(3, d.getListView().getAdapter().getCount());
                    assertEquals("Escolher outra pasta", d.getListView().getAdapter().getItem(0));
                    assertEquals("Guardar dentro do app", d.getListView().getAdapter().getItem(2));
                    Shadows.shadowOf(d.getListView()).performItemClick(2);
                    AiAudioTest.waitFor(() -> PhraseAudio.get(s).inApp());
                    idle();
                    assertEquals("Dentro do app", ((TextView) s.findViewById(R.id.audioFolderValue)).getText().toString());
                    assertTrue(PhraseAudio.get(s).has("Break a leg"));
                });
            }
        } finally {
            prefs.setElevenKey(null);
            prefs.setTtsVoice("", "");
            AiAudioTest.clearAudio(ctx);
        }
    }

    /** Configurações: ligar o áudio pede a chave (conferida no ElevenLabs) e depois a voz. */
    @Test
    public void settingsTurnOnAudioWithKeyAndLibraryVoice() {
        AiAudioTest.useTestKey();
        FakeEleven fake = new FakeEleven();
        PhraseAudio.get(ctx).http = fake;
        Prefs prefs = Prefs.get(ctx);
        prefs.setElevenKey(null);
        prefs.setTtsVoice("", "");
        try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
            sc.onActivity(a -> {
                com.google.android.material.materialswitch.MaterialSwitch sw = a.findViewById(R.id.switchTts);
                TextView keyValue = a.findViewById(R.id.elevenKeyValue);
                TextView voiceValue = a.findViewById(R.id.voiceValue);
                assertTrue(!sw.isChecked());
                assertEquals("Não configurada", keyValue.getText().toString());
                assertEquals("Nenhuma", voiceValue.getText().toString());

                // Desistir no meio: o botão volta a ficar desligado
                a.findViewById(R.id.rowTts).performClick();
                idle();
                AlertDialog d = (AlertDialog) ShadowDialog.getLatestDialog();
                assertTrue(sw.isChecked());
                d.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
                idle();
                assertTrue(!sw.isChecked());
                assertTrue(!prefs.ttsOn());

                // Ligar: chave errada, depois a certa
                a.findViewById(R.id.rowTts).performClick();
                idle();
                AlertDialog keyDialog = (AlertDialog) ShadowDialog.getLatestDialog();
                com.google.android.material.textfield.TextInputLayout layout = keyDialog.findViewById(R.id.elevenKeyLayout);
                TextView input = keyDialog.findViewById(R.id.elevenKeyInput);
                input.setText("sk_chave_errada_1234567890");
                keyDialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                AiAudioTest.waitFor(() -> layout.getError() != null);
                assertTrue(layout.getError().toString().contains("recusou a chave"));
                assertTrue(keyDialog.isShowing());
                assertTrue(!prefs.hasElevenKey());

                // Com o teclado aberto a janela fica baixa: a caixa da chave e o erro continuam à vista
                View decor = keyDialog.getWindow().getDecorView();
                int w = decor.getWidth() > 0 ? decor.getWidth() : 1080;
                decor.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec((int) (300 * a.getResources().getDisplayMetrics().density), View.MeasureSpec.AT_MOST));
                decor.layout(0, 0, w, decor.getMeasuredHeight());
                android.graphics.Rect seen = new android.graphics.Rect();
                assertTrue("a caixa da chave aparece", input.getGlobalVisibleRect(seen) && seen.height() >= input.getHeight() * 0.9);

                // Chave certa, mas sem a permissão Voices: diz o que ativar no ElevenLabs
                input.setText("  " + FakeEleven.NO_VOICES_KEY + "\n");
                keyDialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                AiAudioTest.waitFor(() -> layout.getError() != null && layout.getError().toString().contains("permissão"));
                assertTrue(layout.getError().toString().contains("não tem a permissão Voices (leitura)"));
                assertTrue(!prefs.hasElevenKey());
                // Colada com espaço e caractere invisível: funciona igual
                input.setText(" \u200B" + FakeEleven.KEY + " ");
                keyDialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                AiAudioTest.waitFor(() -> !keyDialog.isShowing());
                assertEquals(FakeEleven.KEY, prefs.elevenKey());

                // Em seguida, a escolha da voz: as da conta
                android.app.Dialog sheet = ShadowDialog.getLatestDialog();
                assertTrue(sheet instanceof com.google.android.material.bottomsheet.BottomSheetDialog);
                RecyclerView voices = sheet.findViewById(R.id.voiceList);
                AiAudioTest.waitFor(() -> voices.getAdapter().getItemCount() == 2);
                assertTrue(sw.isChecked());

                // Biblioteca: busca "calm" e escolhe a Maya
                ((com.google.android.material.button.MaterialButtonToggleGroup) sheet.findViewById(R.id.voiceTabs)).check(R.id.tabLibrary);
                idle();
                assertEquals(View.VISIBLE, sheet.findViewById(R.id.voiceSearchLayout).getVisibility());
                TextView search = sheet.findViewById(R.id.voiceSearch);
                search.setText("calm");
                search.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
                AiAudioTest.waitFor(() -> voices.getAdapter().getItemCount() == 1 && "calm".equals(fake.last().param("search")));
                voices.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY));
                voices.layout(0, 0, 1000, 1200);
                idle();
                View row = voices.findViewHolderForAdapterPosition(0).itemView;
                assertEquals("Maya - calm teacher", ((TextView) row.findViewById(R.id.voiceName)).getText().toString());
                row.findViewById(R.id.voicePick).performClick();
                AiAudioTest.waitFor(() -> !sheet.isShowing());
                idle();
                assertEquals("lib-maya-na-conta", prefs.ttsVoiceId());
                assertTrue(prefs.ttsOn());
                assertTrue(sw.isChecked());
                assertEquals("Configurada", keyValue.getText().toString());
                assertEquals("Maya - calm teacher", voiceValue.getText().toString());

                // Desligar e ligar de novo: já tem chave e voz, liga direto
                a.findViewById(R.id.rowTts).performClick();
                idle();
                assertTrue(!prefs.ttsOn());
                a.findViewById(R.id.rowTts).performClick();
                idle();
                assertTrue(prefs.ttsOn());

                // Remover a chave desliga o áudio
                a.findViewById(R.id.rowElevenKey).performClick();
                idle();
                ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(DialogInterface.BUTTON_NEUTRAL).performClick();
                idle();
                assertTrue(!prefs.hasElevenKey());
                assertTrue(!prefs.ttsOn());
                assertTrue(!sw.isChecked());
            });
        } finally {
            prefs.setElevenKey(null);
            prefs.setTtsVoice("", "");
        }
    }

    private static int colorAt(Spanned s, int i) {
        for (ForegroundColorSpan sp : s.getSpans(i, i + 1, ForegroundColorSpan.class)) {
            if (s.getSpanStart(sp) <= i && s.getSpanEnd(sp) > i) return sp.getForegroundColor();
        }
        return 0;
    }

    /** Teclado aberto: a barra fica logo acima dele e a caixa de texto aparece inteira acima da barra. */
    @Test
    @Config(sdk = 34, qualifiers = "w393dp-h852dp-xhdpi")
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void keyboardDoesNotCoverEditor() {
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                idle(a);
                a.findViewById(R.id.editorHeader).performClick();
                idle(a);
                RichEditText et = a.findViewById(R.id.editText);
                StringBuilder longText = new StringBuilder();
                for (int i = 0; i < 12; i++) longText.append("This is a long line number ").append(i).append(". ");
                et.setText(longText);
                et.requestFocus();
                et.setSelection(et.length());
                idle(a);

                View root = a.findViewById(R.id.root);
                int ime = (int) (441 * a.getResources().getDisplayMetrics().density);
                androidx.core.view.WindowInsetsCompat ins = new androidx.core.view.WindowInsetsCompat.Builder()
                        .setInsets(androidx.core.view.WindowInsetsCompat.Type.ime(), androidx.core.graphics.Insets.of(0, 0, 0, ime))
                        .setVisible(androidx.core.view.WindowInsetsCompat.Type.ime(), true)
                        .build();
                androidx.core.view.ViewCompat.dispatchApplyWindowInsets(root, ins);
                idle(a);

                View bar = a.findViewById(R.id.formatBar);
                assertEquals(View.VISIBLE, bar.getVisibility());
                int[] rootLoc = new int[2], barLoc = new int[2];
                root.getLocationInWindow(rootLoc);
                bar.getLocationInWindow(barLoc);
                assertEquals(rootLoc[1] + root.getHeight() - ime, barLoc[1] + bar.getHeight());

                RecyclerView list = a.findViewById(R.id.list);
                // retângulo visível da caixa (o texto rola dentro dela)
                android.graphics.Rect box = new android.graphics.Rect(et.getScrollX(), et.getScrollY(),
                        et.getScrollX() + et.getWidth(), et.getScrollY() + et.getHeight());
                list.offsetDescendantRectToMyCoords(et, box);
                assertTrue("caixa começa visível: " + box, box.top >= 0);
                assertTrue("caixa termina acima da barra: " + box + " lista=" + list.getHeight(), box.bottom <= list.getHeight());
                assertTrue("texto longo rola dentro da caixa: h=" + et.getHeight() + " max=" + et.getMaxHeight()
                        + " layout=" + (et.getLayout() == null ? -1 : et.getLayout().getHeight()) + " list=" + list.getHeight()
                        + " len=" + et.length() + " w=" + et.getWidth(),
                        et.canScrollVertically(-1) || et.canScrollVertically(1));
            });
        }
    }

    private static void idle(android.app.Activity a) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));
    }

    /** Leitor de texto: ampliar, voltar à imagem inteira e tocar perto de uma linha pequena. */
    @Test
    public void ocrImageZoomAndTap() {
        OcrImageView iv = new OcrImageView(ctx, null);
        iv.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY));
        iv.layout(0, 0, 800, 900);
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(1600, 1200, android.graphics.Bitmap.Config.ARGB_8888);
        iv.setBitmap(bmp);
        java.util.List<OcrImageView.Line> lines = new java.util.ArrayList<>();
        OcrImageView.Line small = new OcrImageView.Line("tiny", new android.graphics.Rect(700, 600, 760, 612), false);
        lines.add(small);
        lines.add(new OcrImageView.Line("other", new android.graphics.Rect(700, 640, 900, 652), false));
        iv.setLines(lines);
        iv.fitToText(false);
        assertTrue("aproxima a área com texto", iv.zoom() > 1.5f);
        iv.resetZoom(false);
        assertEquals(1f, iv.zoom(), 0.001f);
        // Toque um pouco acima da linha pequena (fora da caixa) ainda acerta ela
        android.graphics.RectF r = new android.graphics.RectF(small.box);
        // zoom 1: escala 0.5, imagem centralizada verticalmente (800x600 dentro de 800x900, deslocada 150)
        float x = r.centerX() * 0.5f, y = r.top * 0.5f + 150 - 14;
        assertEquals(small, iv.hitTest(x, y));
        assertEquals(null, iv.hitTest(20, 20));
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

    /** Tira o "zerar" e a sincronização deste teste das configurações (que ficam na memória entre os testes). */
    private static void forgetSyncAndResets(Prefs p) throws Exception {
        for (String name : new String[]{"s", "secure"}) {
            java.lang.reflect.Field f = Prefs.class.getDeclaredField(name);
            f.setAccessible(true);
            SharedPreferences sp = (SharedPreferences) f.get(p);
            SharedPreferences.Editor e = sp.edit();
            for (String k : sp.getAll().keySet()) if (k.startsWith("sync_") || k.endsWith("_reset_at")) e.remove(k);
            e.commit();
        }
    }

    @Test
    public void settingsDeletePhrasesOfADayAndOfAllDays() throws Exception {
        PhraseDb db = PhraseDb.get(ctx);
        // As frases de outros testes saem da frente e voltam no fim
        List<Long> others = new ArrayList<>();
        for (Phrase p : db.active()) others.add(p.id);
        long now = System.currentTimeMillis();
        for (long o : others) db.setStatus(o, Phrase.DELETED, now);
        long today = Days.startOf(now);
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(today);
        c.add(java.util.Calendar.DAY_OF_MONTH, -1);
        long yesterday = c.getTimeInMillis();
        c.add(java.util.Calendar.DAY_OF_MONTH, -2);
        long older = c.getTimeInMillis();
        long t1 = db.insert(SpanCodec.encode("one today"), "one today", today + 1000);
        long t2 = db.insert(SpanCodec.encode("two today"), "two today", today + 2000);
        long y1 = db.insert(SpanCodec.encode("from yesterday"), "from yesterday", yesterday + 3_600_000);
        long o1 = db.insert(SpanCodec.encode("older one"), "older one", older + 3_600_000);
        long learned = db.insert(SpanCodec.encode("learned today"), "learned today", today + 3000);
        db.setStatus(learned, Phrase.LEARNED, today + 4000);
        String olderLabel = Days.label(older, now);
        try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
            sc.onActivity(a -> {
                idle();
                TextView daySub = a.findViewById(R.id.deleteDaySub), allSub = a.findViewById(R.id.deleteAllSub);
                assertEquals("Escolha o dia · 3 dias com frases na lista", daySub.getText().toString());
                assertEquals("4 frases na lista", allSub.getText().toString());

                // As frases de um dia: a lista dos dias, cada um com quantas frases tem
                a.findViewById(R.id.btnDeleteDay).performClick();
                idle();
                AlertDialog pick = (AlertDialog) ShadowDialog.getLatestDialog();
                android.widget.ListView lv = pick.getListView();
                List<String> items = new ArrayList<>();
                for (int i = 0; i < lv.getAdapter().getCount(); i++) items.add(String.valueOf(lv.getAdapter().getItem(i)));
                assertEquals(Arrays.asList("Hoje · 2 frases", "Ontem · 1 frase", olderLabel + " · 1 frase"), items);
                Shadows.shadowOf(lv).performItemClick(1);
                idle();
                AlertDialog confirm = (AlertDialog) ShadowDialog.getLatestDialog();
                assertTrue(confirm.isShowing());
                TextView msg = confirm.findViewById(android.R.id.message);
                assertEquals("A frase sai da lista e do total. As frases já marcadas como aprendidas continuam contando.", msg.getText().toString());
                confirm.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                idle();
                assertEquals(Phrase.DELETED, db.find(y1).status);
                assertEquals(Phrase.ACTIVE, db.find(t1).status);
                assertEquals(Phrase.ACTIVE, db.find(o1).status);
                assertEquals("3 frases na lista", allSub.getText().toString());
                assertEquals("Escolha o dia · 2 dias com frases na lista", daySub.getText().toString());

                // Todas: Cancelar não apaga nada
                a.findViewById(R.id.btnDeleteAll).performClick();
                idle();
                AlertDialog all = (AlertDialog) ShadowDialog.getLatestDialog();
                all.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
                idle();
                assertEquals(3, db.active().size());
                a.findViewById(R.id.btnDeleteAll).performClick();
                idle();
                all = (AlertDialog) ShadowDialog.getLatestDialog();
                assertEquals("Todas saem da lista e do total. As frases já marcadas como aprendidas continuam contando.",
                        ((TextView) all.findViewById(android.R.id.message)).getText().toString());
                all.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                idle();
                assertTrue(db.active().isEmpty());
                for (long id : new long[]{t1, t2, o1}) assertEquals(Phrase.DELETED, db.find(id).status);
                assertEquals("a aprendida continua aprendida", Phrase.LEARNED, db.find(learned).status);
                assertEquals("Nenhuma frase na lista", allSub.getText().toString());
                assertEquals("Nenhuma frase na lista", daySub.getText().toString());
                assertFalse(a.findViewById(R.id.btnDeleteDay).isEnabled());
                assertFalse(a.findViewById(R.id.btnDeleteAll).isEnabled());
            });
        } finally {
            long t = System.currentTimeMillis();
            db.setStatus(learned, Phrase.DELETED, t);
            for (long o : others) db.setStatus(o, Phrase.ACTIVE, t);
        }
    }

    @Test
    public void settingsResetCountersAndTurnOnSync() throws Exception {
        PhraseDb db = PhraseDb.get(ctx);
        Prefs prefs = Prefs.get(ctx);
        SyncManager sync = SyncManager.get(ctx);
        long now = System.currentTimeMillis();
        long id = db.insert(SpanCodec.encode("hello there"), "hello there", now - 2000);
        db.setStatus(id, Phrase.LEARNED, now - 1000);
        List<JSONObject> sent = new java.util.ArrayList<>();
        sync.transport = (url, code, body, t) -> {
            try {
                sent.add(new JSONObject(body).put("url", url).put("code", code));
            } catch (org.json.JSONException e) {
                throw new RuntimeException(e);
            }
            return new SyncClient.Reply(200, "{\"seq\":3,\"more\":false,\"stored\":[],\"changes\":[]}");
        };
        try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
            sc.onActivity(a -> {
                idle();
                TextView today = a.findViewById(R.id.countTodaySub);
                TextView all = a.findViewById(R.id.countAllSub);
                assertTrue(today.getText().toString(), today.getText().toString().matches("[1-9]\\d* frases? · [1-9]\\d* aprendidas?"));
                String allBefore = all.getText().toString();

                // Zerar hoje: pergunta antes, não apaga nada, só muda a contagem de hoje
                a.findViewById(R.id.btnResetToday).performClick();
                idle();
                AlertDialog confirm = (AlertDialog) ShadowDialog.getLatestDialog();
                confirm.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                idle();
                assertTrue(prefs.dayResetAt() >= now);
                assertTrue(today.getText().toString(), today.getText().toString().startsWith("0 frases · 0 aprendidas · desde "));
                assertEquals(allBefore, all.getText().toString());
                assertEquals(Phrase.LEARNED, db.find(id).status);

                // Ligar a sincronização: o servidor do app já vem preenchido, só falta o código
                a.findViewById(R.id.rowSync).performClick();
                idle();
                AlertDialog dlg = (AlertDialog) ShadowDialog.getLatestDialog();
                TextView urlField = dlg.findViewById(R.id.syncUrlInput);
                com.google.android.material.textfield.TextInputLayout urlLayout = dlg.findViewById(R.id.syncUrlLayout);
                assertEquals("rascunho-sync.limuddvarim.workers.dev", urlField.getText().toString());
                assertTrue("sem botão de voltar ao padrão quando já é o padrão", !urlLayout.isEndIconVisible());
                // Trocar e voltar ao padrão pelo botão do campo
                urlField.setText("Outro-Servidor.workers.dev/");
                assertTrue(urlLayout.isEndIconVisible());
                urlLayout.findViewById(com.google.android.material.R.id.text_input_end_icon).performClick();
                assertEquals("rascunho-sync.limuddvarim.workers.dev", urlField.getText().toString());
                dlg.findViewById(R.id.btnNewCode).performClick();
                String code = ((TextView) dlg.findViewById(R.id.syncCodeInput)).getText().toString();
                assertTrue(SyncClient.codeOk(code));
                dlg.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                idle();
                for (int i = 0; i < 250 && (sync.isRunning() || sent.isEmpty()); i++) {
                    try {
                        Thread.sleep(20);
                    } catch (InterruptedException ignored) {
                        // segue
                    }
                    idle();
                }
                idle();
                assertTrue(prefs.syncOn());
                assertEquals(SyncClient.DEFAULT_URL, prefs.syncUrl());
                assertEquals(1, sent.size());
                try {
                    assertEquals("https://rascunho-sync.limuddvarim.workers.dev/v1/sync", sent.get(0).getString("url"));
                    assertEquals(code, sent.get(0).getString("code"));
                    String changes = sent.get(0).getJSONArray("changes").toString();
                    assertTrue("a frase daqui foi junto", changes.contains("hello there"));
                    assertTrue("o zerar também", changes.contains("dayReset"));
                } catch (org.json.JSONException e) {
                    throw new RuntimeException(e);
                }
                assertEquals(3, prefs.syncLastSeq());
                assertEquals(View.VISIBLE, a.findViewById(R.id.syncOptions).getVisibility());
                String status = ((TextView) a.findViewById(R.id.syncSub)).getText().toString();
                assertTrue(status, status.startsWith("Ligada · sincronizou"));
                assertTrue(((TextView) a.findViewById(R.id.syncCodeSub)).getText().toString().contains("•"));

                a.findViewById(R.id.rowSyncCopy).performClick();
                ClipboardManager cm = a.getSystemService(ClipboardManager.class);
                assertEquals(code, cm.getPrimaryClip().getItemAt(0).getText().toString());
            });
        } finally {
            sync.disable();
            sync.transport = new SyncClient.HttpTransport();
            forgetSyncAndResets(prefs);
        }
    }

    @Test
    public void chatGptKeyTranslateMeaningAndUsage() {
        AiAudioTest.useTestKey();
        FakeOpenAi fake = new FakeOpenAi();
        OpenAi.Http real = OpenAi.http;
        OpenAi.http = fake;
        Prefs prefs = Prefs.get(ctx);
        prefs.setGptKey(null);
        prefs.setGptBalance(0);
        prefs.resetGptUsage(0);
        long[] made = {-1};
        try {
            try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
                sc.onActivity(a -> {
                    com.google.android.material.materialswitch.MaterialSwitch sw = a.findViewById(R.id.switchTranslate);
                    assertTrue(!sw.isChecked());
                    assertEquals("Nenhum ainda", ((TextView) a.findViewById(R.id.gptUsedSub)).getText().toString());
                    // Ligar a tradução sem chave pede a chave; desistir deixa desligada
                    a.findViewById(R.id.rowTranslate).performClick();
                    idle();
                    AlertDialog d = (AlertDialog) ShadowDialog.getLatestDialog();
                    d.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
                    idle();
                    assertTrue(!sw.isChecked());
                    assertTrue(!prefs.translateOn());

                    a.findViewById(R.id.rowTranslate).performClick();
                    idle();
                    AlertDialog keyDialog = (AlertDialog) ShadowDialog.getLatestDialog();
                    com.google.android.material.textfield.TextInputLayout layout = keyDialog.findViewById(R.id.apiKeyLayout);
                    TextView input = keyDialog.findViewById(R.id.apiKeyInput);
                    // Chave da Anthropic (das versões antigas): não serve
                    input.setText("sk-ant-api03-abcdefghijklmnopqrstuvwxyz");
                    keyDialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                    idle();
                    assertTrue(layout.getError().toString().contains("Anthropic"));
                    // Chave errada: a OpenAI recusa (conferida sem gastar tokens)
                    input.setText("sk-proj-chave-errada-1234567890");
                    keyDialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                    AiAudioTest.waitFor(() -> layout.getError() != null);
                    assertTrue(layout.getError().toString().contains("não aceitou a chave"));
                    assertTrue(!prefs.hasGptKey());
                    input.setText(" \u200B" + FakeOpenAi.KEY + "\n");
                    keyDialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                    AiAudioTest.waitFor(() -> !keyDialog.isShowing());
                    idle();
                    assertEquals(FakeOpenAi.KEY, prefs.gptKey());
                    assertTrue(prefs.translateOn());
                    assertTrue(sw.isChecked());
                    assertEquals("Configurada", ((TextView) a.findViewById(R.id.apiKeyValue)).getText().toString());
                    assertEquals(0, fake.count("/v1/responses"));
                });
            }

            long now = System.currentTimeMillis();
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder("I gotta take off now, see ya!");
            sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 8, 16, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            long id = PhraseDb.get(ctx).insert(SpanCodec.encode(sb), sb.toString(), now + 60_000);
            made[0] = id;
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    idle();
                    View btn = a.findViewById(R.id.btnTranslate);
                    assertEquals(View.VISIBLE, btn.getVisibility());
                    btn.performClick();
                    AiAudioTest.waitFor(() -> !GptJobs.get(a).translating());
                    idle();
                    for (Phrase p : PhraseDb.get(a).active()) assertNotNull("todas as frases ganham tradução", p.tr);
                    // Todas traduzidas: o botão pergunta se é para traduzir todas de novo
                    int calls = fake.count("/v1/responses");
                    btn.performClick();
                    idle();
                    AlertDialog again = (AlertDialog) ShadowDialog.getLatestDialog();
                    assertTrue(again.isShowing());
                    again.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
                    idle();
                    assertEquals("Cancelar não gasta tokens", calls, fake.count("/v1/responses"));
                    btn.performClick();
                    idle();
                    ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                    idle();
                    AiAudioTest.waitFor(() -> !GptJobs.get(a).translating());
                    idle();
                    assertTrue("traduziu todas de novo", fake.count("/v1/responses") > calls);
                    assertFalse("refazer todas não pede outra tradução", fake.last().body.optString("input").contains(" again: "));
                    Phrase mine = PhraseDb.get(a).find(id);
                    assertEquals("ir embora", Gpt.chunksFrom(mine.tr).get(1).p);
                    RecyclerView list = a.findViewById(R.id.list);
                    View card = cardAt(list, 1);
                    assertEquals(View.VISIBLE, card.findViewById(R.id.glossView).getVisibility());
                    // Cores: a expressão ("take off" = "ir embora") em laranja, o resto no azul do app
                    android.view.ViewGroup flow = card.findViewById(R.id.glossView);
                    int orange = Ui.color(a, R.color.orange), blue = Ui.color(a, R.color.blue), seen = 0;
                    for (int g = 0; g < flow.getChildCount(); g++) {
                        TextView pt = (TextView) ((android.view.ViewGroup) flow.getChildAt(g)).getChildAt(1);
                        String w = pt.getText().toString();
                        if (w.equals("ir embora")) {
                            assertEquals("expressão em laranja", orange, pt.getCurrentTextColor());
                            seen++;
                        } else if (w.equals("Tenho que") || w.equals("agora,")) {
                            assertEquals("o resto no azul do app", blue, pt.getCurrentTextColor());
                            seen++;
                        }
                    }
                    assertEquals(3, seen);

                    // Meaning do negrito: em itálico, embaixo da frase
                    card.performLongClick();
                    idle();
                    android.app.Dialog menu = ShadowDialog.getLatestDialog();
                    assertEquals("Refazer a tradução linha a linha", ((TextView) menu.findViewById(R.id.menuTranslate)).getText().toString());
                    TextView mm = menu.findViewById(R.id.menuMeaning);
                    assertEquals(View.VISIBLE, mm.getVisibility());
                    mm.performClick();
                    idle();
                    AiAudioTest.waitFor(() -> PhraseDb.get(a).find(id).mn != null && GptJobs.get(a).meaningFor() < 0);
                    idle();
                    assertEquals("take off", Gpt.meaningFrom(PhraseDb.get(a).find(id).mn).get(0).w);
                    TextView meaning = cardAt(list, 1).findViewById(R.id.meaningText);
                    assertEquals(View.VISIBLE, meaning.getVisibility());
                    assertTrue(meaning.getText().toString().startsWith("take off: To leave a place"));
                    // Itálico na explicação inteira
                    Spanned mt = (Spanned) meaning.getText();
                    boolean italic = false;
                    for (StyleSpan st : mt.getSpans(0, mt.length(), StyleSpan.class)) {
                        italic |= st.getStyle() == Typeface.ITALIC && mt.getSpanStart(st) == 0 && mt.getSpanEnd(st) == mt.length();
                    }
                    assertTrue(italic);

                    // Refazer numa frase já traduzida: vai a tradução anterior e volta outra tradução possível
                    cardAt(list, 1).performLongClick();
                    idle();
                    ((android.app.Dialog) ShadowDialog.getLatestDialog()).findViewById(R.id.menuTranslate).performClick();
                    idle();
                    AiAudioTest.waitFor(() -> !GptJobs.get(a).translating());
                    idle();
                    String sent = fake.last().body.optString("input");
                    assertTrue(sent, sent.startsWith("Level: B2\n1. I gotta **take off** now, see ya!\nLine 1 again: "));
                    assertTrue(sent, sent.contains("\"take off\" = \"ir embora\""));
                    assertTrue(GptJobs.get(a).lastAlt());
                    assertEquals("dar o fora", Gpt.chunksFrom(PhraseDb.get(a).find(id).tr).get(1).p);
                });
            }

            try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
                sc.onActivity(a -> {
                    // Corretor: um menu só, com o do celular, o ChatGPT ou nenhum
                    boolean aiBefore = prefs.aiEnabled();
                    String[] names = {"Sem internet", "IA (ChatGPT)", "Desligado"};
                    for (int k : new int[]{0, 2, 1}) {
                        a.findViewById(R.id.rowFixer).performClick();
                        idle();
                        androidx.appcompat.app.AlertDialog menu = (androidx.appcompat.app.AlertDialog) ShadowDialog.getLatestDialog();
                        assertEquals(3, menu.getListView().getAdapter().getCount());
                        menu.getListView().performItemClick(null, k, k);
                        idle();
                        assertEquals(names[k], ((TextView) a.findViewById(R.id.fixerValue)).getText().toString());
                        assertEquals(k != 2, prefs.aiEnabled());
                        if (k != 2) assertEquals(k == 0, prefs.fixOffline());
                    }
                    prefs.setAiEnabled(aiBefore);
                    // Nível de inglês: a escolha muda o nível dos próximos pedidos
                    assertEquals("B2", ((TextView) a.findViewById(R.id.levelValue)).getText().toString());
                    a.findViewById(R.id.rowLevel).performClick();
                    idle();
                    androidx.appcompat.app.AlertDialog levels = (androidx.appcompat.app.AlertDialog) ShadowDialog.getLatestDialog();
                    assertEquals(6, levels.getListView().getAdapter().getCount());
                    levels.getListView().performItemClick(null, 0, 0);
                    idle();
                    assertEquals("A1", prefs.level());
                    assertEquals("A1", ((TextView) a.findViewById(R.id.levelValue)).getText().toString());
                    assertTrue(((TextView) a.findViewById(R.id.levelSub)).getText().toString().startsWith("Não sei nada"));
                    TextView used = a.findViewById(R.id.gptUsedSub);
                    assertTrue(used.getText().toString(), used.getText().toString().contains("de entrada"));
                    assertTrue(used.getText().toString().contains("frases traduzidas") || used.getText().toString().contains("frase traduzida"));
                    // Saldo informado: mostra quanto ainda dá para usar
                    a.findViewById(R.id.rowGptBalance).performClick();
                    idle();
                    AlertDialog bd = (AlertDialog) ShadowDialog.getLatestDialog();
                    ((TextView) bd.findViewById(R.id.balanceInput)).setText("5,50");
                    bd.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                    idle();
                    assertEquals(5.5, prefs.gptBalance(), 1e-9);
                    assertEquals("US$ 5,50", ((TextView) a.findViewById(R.id.gptBalanceValue)).getText().toString());
                    assertTrue(((TextView) a.findViewById(R.id.gptLeftSub)).getText().toString().startsWith("US$ 5,50 de US$ 5,50 · ≈ "));
                    // Zerar a contagem de tokens
                    a.findViewById(R.id.btnResetGpt).performClick();
                    idle();
                    ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                    idle();
                    assertEquals("Nenhum ainda", used.getText().toString());
                    assertEquals(5.5, prefs.gptBalance(), 1e-9);
                });
            }
        } finally {
            OpenAi.http = real;
            prefs.setGptKey(null);
            prefs.setGptBalance(0);
            prefs.resetGptUsage(0);
            // A frase do teste não conta nos outros testes
            if (made[0] > 0) PhraseDb.get(ctx).setStatus(made[0], Phrase.DELETED, System.currentTimeMillis());
        }
    }

    @Test
    public void naturalSentenceUnderThePiecesThatDoNotFormItAndRoleInGray() throws Exception {
        AiAudioTest.useTestKey();
        Prefs prefs = Prefs.get(ctx);
        prefs.setGptKey(FakeOpenAi.KEY);
        prefs.setLevel("B2"); // as respostas de mentira não explicam cada palavra, como o A1 pede
        prefs.setTranslateEnabled(true);
        PhraseDb db = PhraseDb.get(ctx);
        long now = System.currentTimeMillis();
        long car = db.insert(SpanCodec.encode("She has a red car."), "She has a red car.", now + 60_000);
        long q = db.insert(SpanCodec.encode("Does she know you?"), "Does she know you?", now + 50_000);
        db.setExtra(car, "tr", "[{\"e\":\"She\",\"p\":\"Ela\",\"x\":0},{\"e\":\"has\",\"p\":\"tem\",\"x\":0},{\"e\":\"a\",\"p\":\"um\",\"x\":0},"
                + "{\"e\":\"red\",\"p\":\"vermelho\",\"x\":0},{\"e\":\"car.\",\"p\":\"carro.\",\"x\":0},{\"t\":\"Ela tem um carro vermelho.\"}]", now);
        db.setExtra(q, "tr", "[{\"e\":\"Does\",\"p\":\"(pergunta)\",\"x\":0},{\"e\":\"she\",\"p\":\"ela\",\"x\":0},{\"e\":\"know\",\"p\":\"conhece\",\"x\":0},"
                + "{\"e\":\"you?\",\"p\":\"você?\",\"x\":0},{\"t\":\"Ela conhece você?\"}]", now);
        db.setExtra(q, "nt", "[{\"w\":\"Does\",\"d\":\"só mostra que a frase é uma pergunta.\"}]", now);
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                idle();
                RecyclerView list = a.findViewById(R.id.list);
                View carCard = cardAt(list, 1), qCard = cardAt(list, 2);
                // Cada palavra com o português embaixo, e a frase natural embaixo de todas
                android.view.ViewGroup flow = carCard.findViewById(R.id.glossView);
                assertEquals(5, flow.getChildCount());
                TextView red = (TextView) ((android.view.ViewGroup) flow.getChildAt(3)).getChildAt(0);
                TextView vermelho = (TextView) ((android.view.ViewGroup) flow.getChildAt(3)).getChildAt(1);
                assertEquals("red", red.getText().toString());
                // O português muda a ordem: só o pedaço embaixo do bloco (sem número)
                assertEquals("vermelho", vermelho.getText().toString());
                assertEquals("carro.", ((TextView) ((android.view.ViewGroup) flow.getChildAt(4)).getChildAt(1)).getText().toString());
                TextView whole = carCard.findViewById(R.id.wholeText);
                assertEquals(View.VISIBLE, whole.getVisibility());
                assertEquals("Ela tem um carro vermelho.", whole.getText().toString());
                // Tocar num bloco: ele e o pedaço dele na frase natural ficam destacados, e a frase é copiada
                android.content.ClipboardManager cm = a.getSystemService(android.content.ClipboardManager.class);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("x", "nada"));
                flow.getChildAt(3).performClick();
                assertEquals("She has a red car.", cm.getPrimaryClip().getItemAt(0).getText().toString());
                assertNotNull(flow.getChildAt(3).getBackground());
                assertNull(flow.getChildAt(4).getBackground());
                android.text.style.BackgroundColorSpan[] hl = ((Spanned) whole.getText()).getSpans(0, whole.length(), android.text.style.BackgroundColorSpan.class);
                assertEquals(1, hl.length);
                assertEquals("vermelho", whole.getText().subSequence(((Spanned) whole.getText()).getSpanStart(hl[0]), ((Spanned) whole.getText()).getSpanEnd(hl[0])).toString());
                // Alguns segundos depois, o destaque some
                org.robolectric.shadows.ShadowLooper.idleMainLooper(PhraseAdapter.MARK_MS + 100, java.util.concurrent.TimeUnit.MILLISECONDS);
                assertNull(flow.getChildAt(3).getBackground());
                assertFalse(whole.getText() instanceof Spanned && ((Spanned) whole.getText()).getSpans(0, whole.length(), android.text.style.BackgroundColorSpan.class).length > 0);
                // Segurar um bloco abre o menu da frase, como segurar o cartão
                assertTrue(flow.getChildAt(1).performLongClick());
                assertEquals(Ui.color(a, R.color.translation), whole.getCurrentTextColor());
                // Embaixo das palavras e em cima do meaning
                android.view.ViewGroup box = (android.view.ViewGroup) whole.getParent();
                assertTrue(box.indexOfChild(whole) > box.indexOfChild(flow));
                assertTrue(box.indexOfChild(whole) < box.indexOfChild(carCard.findViewById(R.id.meaningText)));
                // "Does" não tem tradução: o papel dele, em cinza e itálico
                android.view.ViewGroup qFlow = qCard.findViewById(R.id.glossView);
                TextView role = (TextView) ((android.view.ViewGroup) qFlow.getChildAt(0)).getChildAt(1);
                assertEquals("(pergunta)", role.getText().toString());
                assertEquals(Ui.color(a, R.color.note), role.getCurrentTextColor());
                StyleSpan[] it = ((Spanned) role.getText()).getSpans(0, role.length(), StyleSpan.class);
                assertTrue("itálico", it.length == 1 && it[0].getStyle() == Typeface.ITALIC);
                TextView ela = (TextView) ((android.view.ViewGroup) qFlow.getChildAt(1)).getChildAt(1);
                assertEquals(Ui.color(a, R.color.translation), ela.getCurrentTextColor());
                assertEquals("Ela conhece você?", ((TextView) qCard.findViewById(R.id.wholeText)).getText().toString());
                // Como entender: embaixo da frase natural e em cima do meaning, em cinza e itálico
                assertEquals(View.GONE, carCard.findViewById(R.id.notesText).getVisibility());
                TextView notes = qCard.findViewById(R.id.notesText);
                assertEquals(View.VISIBLE, notes.getVisibility());
                assertEquals("COMO ENTENDER\nDoes: só mostra que a frase é uma pergunta.", notes.getText().toString());
                assertEquals(Ui.color(a, R.color.note), notes.getCurrentTextColor());
                Spanned ns = (Spanned) notes.getText();
                boolean italic = false;
                for (StyleSpan sp : ns.getSpans(0, ns.length(), StyleSpan.class)) {
                    if (sp.getStyle() == Typeface.ITALIC && ns.getSpanStart(sp) == "COMO ENTENDER\n".length() && ns.getSpanEnd(sp) == ns.length()) italic = true;
                }
                assertTrue("explicações em itálico", italic);
                android.view.ViewGroup qBox = (android.view.ViewGroup) notes.getParent();
                assertTrue(qBox.indexOfChild(notes) > qBox.indexOfChild(qCard.findViewById(R.id.wholeText)));
                assertTrue(qBox.indexOfChild(notes) < qBox.indexOfChild(qCard.findViewById(R.id.meaningText)));
            });
        } finally {
            prefs.setTranslateEnabled(false);
            prefs.setGptKey(null);
            db.setStatus(car, Phrase.DELETED, System.currentTimeMillis());
            db.setStatus(q, Phrase.DELETED, System.currentTimeMillis());
        }
    }

    /** Um ActionMode de mentira, só para apertar os botões do menu da seleção. */
    private static final class FakeMode extends android.view.ActionMode {
        boolean finished;

        @Override public void setTitle(CharSequence t) { }
        @Override public void setTitle(int r) { }
        @Override public void setSubtitle(CharSequence t) { }
        @Override public void setSubtitle(int r) { }
        @Override public void setCustomView(View v) { }
        @Override public void invalidate() { }
        @Override public void finish() { finished = true; }
        @Override public android.view.Menu getMenu() { return null; }
        @Override public CharSequence getTitle() { return null; }
        @Override public CharSequence getSubtitle() { return null; }
        @Override public View getCustomView() { return null; }
        @Override public android.view.MenuInflater getMenuInflater() { return null; }
    }

    /** Identificador de expressões: o texto tem sublinhado. */
    private static boolean underlined(TextView t) {
        CharSequence s = t.getText();
        return s instanceof Spanned && ((Spanned) s).getSpans(0, s.length(), android.text.style.UnderlineSpan.class).length > 0;
    }

    @Test
    public void expressionIdentifierAndContextSelector() {
        AiAudioTest.useTestKey();
        FakeOpenAi fake = new FakeOpenAi();
        OpenAi.Http real = OpenAi.http;
        OpenAi.http = fake;
        Prefs prefs = Prefs.get(ctx);
        prefs.setGptKey(FakeOpenAi.KEY);
        prefs.setLevel("B2"); // as respostas de mentira não explicam cada palavra, como o A1 pede
        prefs.setTranslateEnabled(false);
        prefs.setCtxEnabled(false);
        prefs.setExprEnabled(false);
        long[] made = {-1};
        try {
            try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
                sc.onActivity(a -> {
                    com.google.android.material.materialswitch.MaterialSwitch tr = a.findViewById(R.id.switchTranslate),
                            ex = a.findViewById(R.id.switchExpr), cx = a.findViewById(R.id.switchCtx);
                    assertFalse(ex.isChecked());
                    assertFalse(cx.isChecked());
                    // O Identificador não tem idioma (só o Selecionador tem)
                    assertNotNull(a.findViewById(R.id.rowCtxLang));
                    // Ligar o Identificador também liga a tradução linha a linha
                    a.findViewById(R.id.rowExpr).performClick();
                    idle();
                    assertTrue(prefs.exprOn());
                    assertTrue(prefs.translateOn());
                    assertTrue(ex.isChecked());
                    assertTrue(tr.isChecked());
                    // Os dois não funcionam juntos: ligar o Selecionador desliga o Identificador
                    a.findViewById(R.id.rowCtx).performClick();
                    idle();
                    assertTrue(prefs.ctxOn());
                    assertFalse(prefs.exprOn());
                    assertTrue(cx.isChecked());
                    assertFalse(ex.isChecked());
                    assertTrue("a tradução continua ligada", prefs.translateOn());
                    // Idioma das explicações do Selecionador: Inglês
                    a.findViewById(R.id.rowCtxLang).performClick();
                    idle();
                    AlertDialog langs = (AlertDialog) ShadowDialog.getLatestDialog();
                    langs.getListView().performItemClick(langs.getListView().getChildAt(1), 1, 1);
                    idle();
                    assertEquals("en", prefs.ctxLang());
                    assertEquals("Inglês", ((TextView) a.findViewById(R.id.ctxLangValue)).getText().toString());
                    // E o contrário: ligar o Identificador desliga o Selecionador
                    a.findViewById(R.id.rowExpr).performClick();
                    idle();
                    assertTrue(prefs.exprOn());
                    assertFalse(prefs.ctxOn());
                    assertFalse(cx.isChecked());
                    // Desligar a tradução desliga o Identificador
                    a.findViewById(R.id.rowTranslate).performClick();
                    idle();
                    assertFalse(prefs.translateOn());
                    assertFalse(prefs.exprOn());
                    assertFalse(ex.isChecked());
                    a.findViewById(R.id.rowExpr).performClick();
                    idle();
                    assertTrue(prefs.exprOn());
                });
            }

            long now = System.currentTimeMillis();
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder("I gotta take off now, see ya!");
            sb.setSpan(new StyleSpan(Typeface.BOLD), 8, 16, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            long id = PhraseDb.get(ctx).insert(SpanCodec.encode(sb), sb.toString(), now + 60_000);
            made[0] = id;
            // Identificador de expressões: as expressões (as partes em laranja) ficam sublinhadas em cima
            // (inglês) e embaixo (português); o resto não
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    idle();
                    a.findViewById(R.id.btnTranslate).performClick();
                    AiAudioTest.waitFor(() -> !GptJobs.get(a).translating());
                    idle();
                    Phrase mine = PhraseDb.get(a).find(id);
                    assertNotNull(mine.tr);
                    assertNotNull("o como entender vem com a tradução", mine.nt);
                    assertEquals("só o pedido da tradução", "gloss", fake.last().body.optJSONObject("text").optJSONObject("format").optString("name"));
                    RecyclerView list = a.findViewById(R.id.list);
                    View card = cardAt(list, 1);
                    android.view.ViewGroup flow = card.findViewById(R.id.glossView);
                    assertEquals(4, flow.getChildCount());
                    List<String> underlined = new ArrayList<>();
                    for (int g = 0; g < flow.getChildCount(); g++) {
                        TextView en = (TextView) ((android.view.ViewGroup) flow.getChildAt(g)).getChildAt(0);
                        TextView pt = (TextView) ((android.view.ViewGroup) flow.getChildAt(g)).getChildAt(1);
                        assertEquals("inglês e português juntos", underlined(en), underlined(pt));
                        if (underlined(en)) underlined.add(en.getText() + " = " + pt.getText());
                    }
                    assertEquals(Arrays.asList("take off = ir embora", "see ya! = até mais!"), underlined);
                    // Os blocos já formam a frase natural, na mesma ordem: ela não se repete embaixo
                    assertEquals(View.GONE, card.findViewById(R.id.wholeText).getVisibility());
                    // Sem o Selecionador, o texto não é selecionável
                    TextView en = (TextView) ((android.view.ViewGroup) flow.getChildAt(0)).getChildAt(0);
                    assertFalse(en.isTextSelectable());
                });
            }

            // Selecionador de contexto: o sublinhado do Identificador some e o texto pode ser selecionado
            prefs.setCtxEnabled(true);
            assertFalse(prefs.exprOn());
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    idle();
                    RecyclerView list = a.findViewById(R.id.list);
                    View card = cardAt(list, 1);
                    android.view.ViewGroup flow = card.findViewById(R.id.glossView);
                    TextView takeOff = null;
                    for (int g = 0; g < flow.getChildCount(); g++) {
                        TextView en = (TextView) ((android.view.ViewGroup) flow.getChildAt(g)).getChildAt(0);
                        assertTrue("o inglês pode ser selecionado", en.isTextSelectable());
                        assertFalse("sem sublinhado", underlined(en) || underlined((TextView) ((android.view.ViewGroup) flow.getChildAt(g)).getChildAt(1)));
                        if (en.getText().toString().equals("take off")) takeOff = en;
                    }
                    assertNotNull(takeOff);
                    // O menu da seleção traz "Entender significado"
                    android.view.ActionMode.Callback cb = takeOff.getCustomSelectionActionModeCallback();
                    org.robolectric.fakes.RoboMenu menu = new org.robolectric.fakes.RoboMenu(a);
                    FakeMode mode = new FakeMode();
                    assertTrue(cb.onCreateActionMode(mode, menu));
                    assertEquals("Entender significado", menu.findItem(R.id.action_understand).getTitle().toString());
                    assertEquals("Explicação com gramática", menu.findItem(R.id.action_grammar).getTitle().toString());
                    // A gramática de "take off": o nome da estrutura e como ela se forma
                    android.text.Selection.setSelection((android.text.Spannable) takeOff.getText(), 0, 8);
                    assertTrue(cb.onActionItemClicked(mode, menu.findItem(R.id.action_grammar)));
                    idle();
                    android.app.Dialog gd = ShadowDialog.getLatestDialog();
                    assertEquals("Explicação com gramática", ((TextView) gd.findViewById(R.id.understandTitle)).getText().toString());
                    TextView gg = gd.findViewById(R.id.understandGrammar);
                    AiAudioTest.waitFor(() -> { idle(); return gg.getVisibility() == View.VISIBLE; });
                    assertEquals("Grammar: phrasal verb", gg.getText().toString());
                    assertEquals("How it is built: verb + particle", ((TextView) gd.findViewById(R.id.understandPattern)).getText().toString());
                    gd.dismiss();
                    mode.finished = false;
                    // Seleciona "take" (só um pedaço de "take off") e pede a explicação, em inglês
                    android.text.Selection.setSelection((android.text.Spannable) takeOff.getText(), 0, 4);
                    assertTrue(cb.onActionItemClicked(mode, menu.findItem(R.id.action_understand)));
                    assertTrue(mode.finished);
                    idle();
                    android.app.Dialog d = ShadowDialog.getLatestDialog();
                    assertTrue(d.isShowing());
                    assertEquals("“take”", ((TextView) d.findViewById(R.id.understandSel)).getText().toString());
                    TextView text = d.findViewById(R.id.understandText);
                    AiAudioTest.waitFor(() -> { idle(); return text.getVisibility() == View.VISIBLE; });
                    // A estrutura inteira vem primeiro; em inglês, sem tradução e tudo em inglês
                    TextView full = d.findViewById(R.id.understandFull);
                    assertEquals(View.VISIBLE, full.getVisibility());
                    assertEquals("Complete structure: “take off”", full.getText().toString());
                    assertEquals(Ui.color(a, R.color.note), full.getCurrentTextColor());
                    assertEquals(View.GONE, d.findViewById(R.id.understandTranslation).getVisibility());
                    assertTrue(text.getText().toString(), text.getText().toString().startsWith("“Take” is part of “take off”, a phrasal verb"));
                    assertEquals(Ui.color(a, R.color.note), text.getCurrentTextColor());
                    assertEquals(Typeface.ITALIC, text.getTypeface().getStyle() & Typeface.ITALIC);
                    // O pop-up é quadrado
                    android.view.WindowManager.LayoutParams lp = d.getWindow().getAttributes();
                    assertTrue(lp.width > 0);
                    assertEquals(lp.width, lp.height);
                    d.findViewById(R.id.understandClose).performClick();
                    idle();
                    assertFalse(d.isShowing());

                    // Em português: a frase inteira de "take off"
                    prefs.setCtxLang("pt");
                    a.onUnderstand(PhraseDb.get(a).find(id), 8, 16, false, card);
                    idle();
                    android.app.Dialog d2 = ShadowDialog.getLatestDialog();
                    TextView t2 = d2.findViewById(R.id.understandText);
                    AiAudioTest.waitFor(() -> { idle(); return t2.getVisibility() == View.VISIBLE; });
                    assertTrue(t2.getText().toString(), t2.getText().toString().startsWith("“Take off” é um phrasal verb"));
                    // Em português, a tradução; a parte marcada já é a estrutura inteira
                    TextView tr2 = d2.findViewById(R.id.understandTranslation);
                    assertEquals(View.VISIBLE, tr2.getVisibility());
                    assertEquals("Tradução: ir embora", tr2.getText().toString());
                    assertEquals(Ui.color(a, R.color.note), tr2.getCurrentTextColor());
                    assertEquals(View.GONE, d2.findViewById(R.id.understandFull).getVisibility());
                    assertEquals("Example: “We took off right after lunch.”", ((TextView) d2.findViewById(R.id.understandExample)).getText().toString());
                    d2.dismiss();

                    // Só espaço não vai para a API
                    int calls = fake.count("/v1/responses");
                    a.onUnderstand(PhraseDb.get(a).find(id), 7, 8, false, card);
                    idle();
                    assertEquals(calls, fake.count("/v1/responses"));
                });
            }
        } finally {
            OpenAi.http = real;
            prefs.setCtxEnabled(false);
            prefs.setExprEnabled(false);
            prefs.setTranslateEnabled(false);
            prefs.setCtxLang("pt");
            prefs.setGptKey(null);
            prefs.resetGptUsage(0);
            if (made[0] > 0) PhraseDb.get(ctx).setStatus(made[0], Phrase.DELETED, System.currentTimeMillis());
        }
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

    /** Sem a chave da OpenAI, a revisão é a do próprio celular (aqui, só as palavras: nos testes não há WebView). */
    @Test
    public void reviewWithoutKeyIsOffline() throws Exception {
        assertTrue(Prefs.get(ctx).fixOffline());
        long wait = Offline.grammarWaitS;
        Offline.grammarWaitS = 0;
        Intent r = new Intent(ctx, ReviewActivity.class).putExtra(ReviewActivity.EXTRA_CONTENT, SpanCodec.encode("I dont really recieve it"));
        try (ActivityScenario<ReviewActivity> sc = ActivityScenario.launch(r)) {
            String[] got = new String[3];
            for (int i = 0; i < 200 && !"3 correções".equals(got[1]); i++) {
                Thread.sleep(50);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                sc.onActivity(a -> {
                    got[0] = ((TextView) a.findViewById(R.id.reviewTitle)).getText().toString();
                    got[1] = ((TextView) a.findViewById(R.id.changesTitle)).getText().toString();
                    got[2] = ((TextView) a.findViewById(R.id.suggestText)).getText().toString();
                });
            }
            assertEquals("Correção sem internet", got[0]);
            assertEquals("I don't really receive it.", got[2]);
        } finally {
            Offline.grammarWaitS = wait;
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

    /** Gerador de exemplos de uso: liga nas configurações, botão ao lado de "Frases" e, depois de gerar, só os exemplos. */
    @Test
    public void examplesGeneratorShowsOnlyNumberedExamples() {
        AiAudioTest.useTestKey();
        FakeOpenAi fake = new FakeOpenAi();
        OpenAi.Http real = OpenAi.http;
        OpenAi.http = fake;
        Prefs prefs = Prefs.get(ctx);
        try {
            prefs.setExamplesCount(Examples.DEFAULT);
            // Sem a chave da OpenAI: não liga e não há botão
            prefs.setExamplesEnabled(true);
            assertFalse(prefs.examplesOn());
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> assertEquals(View.GONE, a.findViewById(R.id.btnExamples).getVisibility()));
            }
            prefs.setGptKey(FakeOpenAi.KEY);
            prefs.setLevel("B2"); // as respostas de mentira não explicam cada palavra, como o A1 pede
            try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
                sc.onActivity(a -> {
                    idle();
                    a.findViewById(R.id.rowExamples).performClick();
                    idle();
                    assertTrue(prefs.examplesOn());
                    // Destaque: negrito
                    a.findViewById(R.id.rowExMark).performClick();
                    idle();
                    androidx.appcompat.app.AlertDialog d = (androidx.appcompat.app.AlertDialog) ShadowDialog.getLatestDialog();
                    assertEquals("Sublinhado", d.getListView().getAdapter().getItem(0));
                    Shadows.shadowOf(d.getListView()).performItemClick(1);
                    idle();
                    assertEquals("b", prefs.examplesMark());
                    assertEquals("Negrito", ((TextView) a.findViewById(R.id.exMarkValue)).getText().toString());
                    // Cor: as sete prontas, a paleta e o código de qualquer cor; a padrão é o azul do app
                    View pal = openPalette(a);
                    assertEquals(Examples.COLORS.length, viewsWith(pal, "preset").size());
                    assertEquals(60, ((android.view.ViewGroup) pal.findViewWithTag("exPaletteGrid")).getChildCount());
                    assertEquals("Azul", ((TextView) pal.findViewWithTag("exPaletteName")).getText().toString());
                    assertEquals("2557D6", ((TextView) pal.findViewWithTag("exPaletteHex")).getText().toString());
                    described(pal, "#0E7490").performClick();
                    assertEquals("Personalizada · #0E7490", ((TextView) pal.findViewWithTag("exPaletteName")).getText().toString());
                    assertEquals("0E7490", ((TextView) pal.findViewWithTag("exPaletteHex")).getText().toString());
                    assertEquals(View.GONE, pal.findViewWithTag("exPaletteWarn").getVisibility());
                    ((androidx.appcompat.app.AlertDialog) ShadowDialog.getLatestDialog()).getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
                    idle();
                    assertEquals("#0e7490", prefs.examplesColor());
                    assertEquals("Personalizada · #0E7490", ((TextView) a.findViewById(R.id.exColorValue)).getText().toString());
                    // Código de uma cor clara: avisa; Cancelar não muda nada
                    pal = openPalette(a);
                    ((TextView) pal.findViewWithTag("exPaletteHex")).setText("FBBF24");
                    assertEquals("Personalizada · #FBBF24", ((TextView) pal.findViewWithTag("exPaletteName")).getText().toString());
                    assertEquals(View.VISIBLE, pal.findViewWithTag("exPaletteWarn").getVisibility());
                    ((androidx.appcompat.app.AlertDialog) ShadowDialog.getLatestDialog()).getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick();
                    idle();
                    assertEquals("#0e7490", prefs.examplesColor());
                    // Uma cor pronta: verde
                    pal = openPalette(a);
                    described(pal, "Verde").performClick();
                    ((androidx.appcompat.app.AlertDialog) ShadowDialog.getLatestDialog()).getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
                    idle();
                    assertEquals("green", prefs.examplesColor());
                    assertEquals("Verde", ((TextView) a.findViewById(R.id.exColorValue)).getText().toString());
                    assertEquals("1 - I always pick the window seat.", ((TextView) a.findViewById(R.id.exPreview)).getText().toString());
                });
            }
            // O botão fica logo depois de "Frases" e abre o gerador
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    android.widget.ImageButton chip = a.findViewById(R.id.btnExamples);
                    assertEquals(View.VISIBLE, chip.getVisibility());
                    // Só o ícone: o nome inteiro fica para o leitor de tela
                    assertEquals("Gerador de exemplos de uso", chip.getContentDescription().toString());
                    android.view.ViewGroup row = (android.view.ViewGroup) chip.getParent();
                    assertEquals("Frases", ((TextView) row.getChildAt(row.indexOfChild(chip) - 1)).getText().toString());
                    assertEquals("o Anki fica ao lado", row.indexOfChild(chip) + 1, row.indexOfChild(a.findViewById(R.id.btnAnki)));
                    assertTrue(row.indexOfChild(chip) < row.indexOfChild(a.findViewById(R.id.listCount)));
                    chip.performClick();
                    android.content.Intent next = Shadows.shadowOf(a).getNextStartedActivity();
                    assertEquals(ExamplesActivity.class.getName(), next.getComponent().getClassName());
                });
            }
            try (ActivityScenario<ExamplesActivity> sc = ActivityScenario.launch(ExamplesActivity.class)) {
                sc.onActivity(a -> {
                    TextView count = a.findViewById(R.id.countText);
                    TextView hint = a.findViewById(R.id.countHint);
                    assertEquals("5", count.getText().toString());
                    assertEquals("exemplos para cada significado", hint.getText().toString());
                    ((android.widget.EditText) a.findViewById(R.id.termInput)).setText("back away");
                    ((android.widget.EditText) a.findViewById(R.id.defInput)).setText("to move backwards away from something because you are afraid");
                    assertEquals("exemplos com essa definição", hint.getText().toString());
                    a.findViewById(R.id.btnGenerate).performClick();
                    android.view.ViewGroup list = a.findViewById(R.id.resultsList);
                    AiAudioTest.waitFor(() -> list.getChildCount() > 0);
                    // Só os exemplos: sem os campos, sem título de significado (há definição), numerados
                    assertEquals(View.GONE, a.findViewById(R.id.formScroll).getVisibility());
                    assertEquals(View.VISIBLE, a.findViewById(R.id.resultsScroll).getVisibility());
                    assertEquals(5, list.getChildCount());
                    View first = list.getChildAt(0);
                    assertEquals("example", first.getTag());
                    assertEquals("1 - The dog barked, so I backed away.", exampleText(first));
                    assertTrue(exampleText(list.getChildAt(4)).startsWith("5 - As the flames spread"));
                    assertEquals("back away", ((TextView) a.findViewById(R.id.title)).getText().toString());
                    // Itálico, verde e a expressão em negrito
                    android.text.Spanned sp = (android.text.Spanned) ((TextView) first.findViewWithTag("t")).getText();
                    boolean bold = false, green = false;
                    for (android.text.style.StyleSpan st : sp.getSpans(0, sp.length(), android.text.style.StyleSpan.class)) {
                        if (st.getStyle() == android.graphics.Typeface.BOLD_ITALIC && sp.subSequence(sp.getSpanStart(st), sp.getSpanEnd(st)).toString().equals("backed away")) bold = true;
                    }
                    for (android.text.style.ForegroundColorSpan f : sp.getSpans(0, 6, android.text.style.ForegroundColorSpan.class)) {
                        if (f.getForegroundColor() == 0xFF15803D) green = true;
                    }
                    assertTrue(bold);
                    assertTrue(green);
                    // Tocar copia o exemplo, sem as marcas
                    list.getChildAt(1).performClick();
                    android.content.ClipboardManager cm = a.getSystemService(android.content.ClipboardManager.class);
                    assertEquals("He backed away from the snake.", cm.getPrimaryClip().getItemAt(0).getText().toString());
                    // O ícone de tradução: o português embaixo de cada bloco, a frase natural e o "como entender"
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("x", "nada"));
                    int before = fake.count("/v1/responses");
                    android.widget.ImageButton tr = first.findViewWithTag("tr");
                    assertEquals("Tradução linha a linha", tr.getContentDescription().toString());
                    tr.performClick();
                    Gloss.FlowView flow = first.findViewWithTag("gloss");
                    AiAudioTest.waitFor(() -> flow.getVisibility() == View.VISIBLE);
                    assertEquals("nada", cm.getPrimaryClip().getItemAt(0).getText().toString());
                    assertEquals("The dog barked, so I **backed away**.", FakeOpenAi.translatedLine(fake.last().body));
                    assertEquals(View.GONE, first.findViewWithTag("t").getVisibility());
                    assertEquals(3, flow.getChildCount());
                    android.view.ViewGroup block = (android.view.ViewGroup) flow.getChildAt(2);
                    assertEquals("backed away.", ((TextView) block.getChildAt(0)).getText().toString());
                    assertEquals("me afastei.", ((TextView) block.getChildAt(1)).getText().toString());
                    assertEquals(Ui.color(a, R.color.orange), ((TextView) block.getChildAt(1)).getCurrentTextColor());
                    // O inglês continua em itálico, na cor escolhida, com a expressão em negrito
                    android.text.Spanned en = (android.text.Spanned) ((TextView) block.getChildAt(0)).getText();
                    assertEquals(0xFF15803D, en.getSpans(0, en.length(), android.text.style.ForegroundColorSpan.class)[0].getForegroundColor());
                    // Uma tradução só (embaixo dos blocos), sem repetir a frase inteira; depois o "como entender"
                    assertEquals(View.GONE, first.findViewWithTag("whole").getVisibility());
                    String notes = ((TextView) first.findViewWithTag("notes")).getText().toString();
                    assertTrue(notes, notes.startsWith("COMO ENTENDER\nbacked away: “back” (para trás)"));
                    assertEquals("Esconder a tradução", tr.getContentDescription().toString());
                    // Tocar de novo esconde; a terceira vez mostra de novo sem chamar a API
                    tr.performClick();
                    assertEquals(View.GONE, flow.getVisibility());
                    assertEquals(View.VISIBLE, first.findViewWithTag("t").getVisibility());
                    tr.performClick();
                    assertEquals(View.VISIBLE, flow.getVisibility());
                    assertEquals(before + 1, fake.count("/v1/responses"));
                    // Nova busca: sem definição, separados por significado
                    a.findViewById(R.id.btnNew).performClick();
                    assertEquals(View.VISIBLE, a.findViewById(R.id.formScroll).getVisibility());
                    ((android.widget.EditText) a.findViewById(R.id.termInput)).setText("pick");
                    ((android.widget.EditText) a.findViewById(R.id.defInput)).setText("");
                    a.findViewById(R.id.btnMinus).performClick();
                    a.findViewById(R.id.btnMinus).performClick();
                    assertEquals("3", count.getText().toString());
                    a.findViewById(R.id.btnGenerate).performClick();
                    AiAudioTest.waitFor(() -> list.getChildCount() > 0);
                    List<String> senses = new java.util.ArrayList<>();
                    int examples = 0;
                    for (int i = 0; i < list.getChildCount(); i++) {
                        View t = list.getChildAt(i);
                        if ("sense".equals(t.getTag())) senses.add(((TextView) t).getText().toString());
                        else examples++;
                    }
                    assertEquals(java.util.Arrays.asList("MEANING 1   verb   /pɪk/\nTo choose someone or something from a group.\nHow to use it: How people use “pick”.",
                            "MEANING 2   verb   /pɪk/\nTo take or remove something with your fingers.\nHow to use it: How people use “pick”.",
                            "MEANING 3   verb   /pɪk/\nTo harvest fruit or crops by hand.\nHow to use it: How people use “pick”."), senses);
                    assertEquals(9, examples);
                    assertEquals("1 - He picked a flower.", exampleText(list.getChildAt(5)));
                    assertEquals(3, prefs.examplesCount());
                    // Definição errada: nenhum exemplo e o porquê
                    a.findViewById(R.id.btnNew).performClick();
                    ((android.widget.EditText) a.findViewById(R.id.defInput)).setText("to cook food in an oven");
                    a.findViewById(R.id.btnGenerate).performClick();
                    AiAudioTest.waitFor(() -> a.findViewById(R.id.errorBox).getVisibility() == View.VISIBLE);
                    assertEquals("Essa definição não está certa para “pick”. Os exemplos não foram gerados, para você não aprender errado.",
                            ((TextView) a.findViewById(R.id.errorMsg)).getText().toString());
                    assertEquals("“Pick” means to choose or select, not to cook food in an oven.", ((TextView) a.findViewById(R.id.errorNote)).getText().toString());
                    assertEquals(View.GONE, a.findViewById(R.id.resultsScroll).getVisibility());
                });
            }
        } finally {
            OpenAi.http = real;
            prefs.setExamplesEnabled(false);
            prefs.setExamplesMark("u");
            prefs.setExamplesColor("blue");
            prefs.setExamplesCount(Examples.DEFAULT);
            prefs.setGptKey(null);
            prefs.resetGptUsage(0);
        }
    }

    /** Tradução linha a linha automática: cada frase nova já vai para o ChatGPT ao salvar. */
    /** Definição em inglês: a frase nova vem com o "How to understand", sem português; a tradução antiga fica. */
    @Test
    public void newPhrasesGetEnglishDefinitions() throws Exception {
        AiAudioTest.useTestKey();
        FakeOpenAi fake = new FakeOpenAi();
        OpenAi.Http real = OpenAi.http;
        OpenAi.http = fake;
        Prefs prefs = Prefs.get(ctx);
        boolean ai = prefs.aiEnabled();
        try {
            prefs.setAiEnabled(false);
            prefs.setGptKey(FakeOpenAi.KEY);
            prefs.setLevel("A1");
            prefs.setTranslateAuto(true);
            try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
                sc.onActivity(a -> {
                    idle();
                    // As opções ficam na página "Auxílio de aprendizado"; o voltar sai dela primeiro
                    View learn = a.findViewById(R.id.learnScroll);
                    assertEquals(View.GONE, learn.getVisibility());
                    a.findViewById(R.id.rowLearn).performClick();
                    assertEquals(View.VISIBLE, learn.getVisibility());
                    assertEquals("Auxílio de aprendizado", ((TextView) a.findViewById(R.id.settingsTitle)).getText().toString());
                    a.findViewById(R.id.rowDefine).performClick();
                    idle();
                    assertTrue(prefs.defineOn());
                    assertFalse(prefs.translateAuto());
                    assertTrue(prefs.translateOn());
                    // Só um jeito de cada vez: a estrutura em partes desliga a definição, e o contrário
                    a.findViewById(R.id.rowParts).performClick();
                    idle();
                    assertTrue(prefs.partsOn());
                    assertFalse(prefs.defineOn());
                    assertTrue(((TextView) a.findViewById(R.id.learnSub)).getText().toString().contains("estrutura em partes"));
                    a.findViewById(R.id.rowDefine).performClick();
                    idle();
                    assertFalse(prefs.partsOn());
                    a.findViewById(R.id.btnBack).performClick();
                    assertEquals(View.GONE, learn.getVisibility());
                    assertFalse(a.isFinishing());
                    assertTrue(((TextView) a.findViewById(R.id.learnSub)).getText().toString().contains("definição em inglês"));
                });
            }
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    idle();
                    PhraseDb db = PhraseDb.get(a);
                    a.findViewById(R.id.editorHeader).performClick();
                    idle();
                    ((RichEditText) a.findViewById(R.id.editText)).setText("Hold on tight.");
                    a.findViewById(R.id.btnSave).performClick();
                    AiAudioTest.waitFor(() -> { idle(); return !GptJobs.get(a).translating() && !db.active().isEmpty() && "Hold on tight.".equals(db.active().get(0).plain) && db.active().get(0).defined(); });
                    idle();
                    Phrase p = db.active().get(0);
                    assertNull(p.tr);
                    View card = cardAt(a.findViewById(R.id.list), 1);
                    String notes = ((TextView) card.findViewById(R.id.notesText)).getText().toString();
                    assertTrue(notes, notes.startsWith("HOW TO UNDERSTAND\nIn other words: Easier: Hold on tight."));
                    assertTrue(notes, notes.contains("tight: Definition of tight."));
                });
            }
            // A estrutura em partes: a frase nova vem com o que cada parte é
            prefs.setPartsEnabled(true);
            assertFalse(prefs.defineOn());
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    idle();
                    PhraseDb db = PhraseDb.get(a);
                    a.findViewById(R.id.editorHeader).performClick();
                    idle();
                    ((RichEditText) a.findViewById(R.id.editText)).setText("We take off soon.");
                    a.findViewById(R.id.btnSave).performClick();
                    AiAudioTest.waitFor(() -> { idle(); return !GptJobs.get(a).translating() && "We take off soon.".equals(db.active().get(0).plain) && db.active().get(0).parts(); });
                    idle();
                    assertNull(db.active().get(0).tr);
                    String parts = ((TextView) cardAt(a.findViewById(R.id.list), 1).findViewById(R.id.notesText)).getText().toString();
                    assertTrue(parts, parts.startsWith("STRUCTURE IN PARTS\nWe (word): About We.\ntake off (phrasal verb): About take off."));
                });
            }
        } finally {
            prefs.setDefineEnabled(false);
            prefs.setPartsEnabled(false);
            prefs.setAiEnabled(ai);
            prefs.setGptKey("");
            OpenAi.http = real;
        }
    }

    @Test
    public void autoTranslateTranslatesEachNewPhrase() {
        AiAudioTest.useTestKey();
        FakeOpenAi fake = new FakeOpenAi();
        OpenAi.Http real = OpenAi.http;
        OpenAi.http = fake;
        Prefs prefs = Prefs.get(ctx);
        boolean ai = prefs.aiEnabled();
        try {
            prefs.setAiEnabled(false);
            prefs.setGptKey(FakeOpenAi.KEY);
            prefs.setLevel("B2"); // as respostas de mentira não explicam cada palavra, como o A1 pede
            prefs.setTranslateEnabled(false);
            // Ligar a automática liga a tradução linha a linha junto
            try (ActivityScenario<SettingsActivity> sc = ActivityScenario.launch(SettingsActivity.class)) {
                sc.onActivity(a -> {
                    idle();
                    com.google.android.material.materialswitch.MaterialSwitch auto = a.findViewById(R.id.switchTranslateAuto);
                    assertFalse(auto.isChecked());
                    a.findViewById(R.id.rowTranslateAuto).performClick();
                    idle();
                    assertTrue(prefs.translateAuto());
                    assertTrue(prefs.translateOn());
                    assertTrue(auto.isChecked());
                    assertTrue(((com.google.android.material.materialswitch.MaterialSwitch) a.findViewById(R.id.switchTranslate)).isChecked());
                });
            }
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    idle();
                    a.findViewById(R.id.editorHeader).performClick();
                    idle();
                    RichEditText et = a.findViewById(R.id.editText);
                    PhraseDb db = PhraseDb.get(a);
                    // Salvar já pede a tradução, sem tocar no botão de tradução
                    et.setText("She has a red car.");
                    a.findViewById(R.id.btnSave).performClick();
                    AiAudioTest.waitFor(() -> translated(db, "She has a red car.") && !GptJobs.get(a).translating());
                    assertEquals("She has a red car.", FakeOpenAi.translatedLine(fake.last().body));
                    assertEquals(1, fake.count("/v1/responses"));
                    // Duas frases seguidas: as duas são traduzidas, uma depois da outra
                    et.setText("Does she know you?");
                    a.findViewById(R.id.btnSave).performClick();
                    et.setText("I don't know what you're talking about.");
                    a.findViewById(R.id.btnSave).performClick();
                    AiAudioTest.waitFor(() -> translated(db, "Does she know you?") && translated(db, "I don't know what you're talking about.") && !GptJobs.get(a).translating());
                    assertTrue(fake.count("/v1/responses") <= 3);
                    // Desligar a tradução linha a linha desliga a automática; frase nova sem a automática não vai ao ChatGPT
                    prefs.setTranslateEnabled(false);
                    assertFalse(prefs.translateAuto());
                    prefs.setTranslateEnabled(true);
                    int before = fake.count("/v1/responses");
                    et.setText("We should hang out sometime.");
                    a.findViewById(R.id.btnSave).performClick();
                    idle();
                    assertFalse(GptJobs.get(a).translating());
                    assertEquals(before, fake.count("/v1/responses"));
                    assertFalse(translated(db, "We should hang out sometime."));
                });
            }
        } finally {
            OpenAi.http = real;
            prefs.setTranslateAuto(false);
            prefs.setTranslateEnabled(false);
            prefs.setAiEnabled(ai);
            prefs.setGptKey(null);
            prefs.resetGptUsage(0);
        }
    }

    private static boolean translated(PhraseDb db, String plain) {
        for (Phrase p : db.active()) if (plain.equals(p.plain)) return p.tr != null;
        return false;
    }

    /** O número e o texto de um exemplo do gerador ("1 - The dog barked..."). */
    private static String exampleText(View row) {
        return ((TextView) row.findViewWithTag("n")).getText().toString() + ((TextView) row.findViewWithTag("t")).getText().toString();
    }

    /** Abre a escolha da cor dos exemplos (paleta) e devolve o conteúdo da janela. */
    private static View openPalette(SettingsActivity a) {
        a.findViewById(R.id.rowExColor).performClick();
        idle();
        return ShadowDialog.getLatestDialog().getWindow().getDecorView();
    }

    private static List<View> viewsWith(View root, Object tag) {
        List<View> out = new java.util.ArrayList<>();
        collect(root, tag, out);
        return out;
    }

    private static void collect(View v, Object tag, List<View> out) {
        if (tag.equals(v.getTag())) out.add(v);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), tag, out);
        }
    }

    /** A vista com essa descrição (o nome de uma cor pronta ou o código de uma cor da paleta). */
    private static View described(View root, String desc) {
        java.util.ArrayList<View> out = new java.util.ArrayList<>();
        root.findViewsWithText(out, desc, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertFalse("nada com a descrição " + desc, out.isEmpty());
        return out.get(0);
    }
}
