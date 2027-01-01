package com.rascunhodefrases.app;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Pergunta para qual baralho do Anki os cards vão: os baralhos do AnkiDroid (se a pessoa permitir), os já usados
 * aqui ou um nome novo.
 */
final class AnkiDeckDialog {
    static final String PERMISSION = "com.ichi2.anki.permission.READ_WRITE_DATABASE";
    private static final Uri DECKS = Uri.parse("content://com.ichi2.anki.flashcards/decks");

    private AnkiDeckDialog() {
    }

    interface Picked {
        void deck(String name);
    }

    /** turnAudioOn: quando o áudio das frases está desligado, o botão que leva às configurações (null = sem botão). */
    static void show(Activity a, CharSequence msg, String send, Picked cb, Runnable turnAudioOn) {
        Prefs prefs = Prefs.get(a);
        List<String> used = prefs.ankiDecks();
        List<String> names = new ArrayList<>();

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(a, 24), Ui.dp(a, 12), Ui.dp(a, 24), 0);
        box.addView(small(a, "Baralho"));
        EditText input = new EditText(a);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setTextColor(Ui.color(a, R.color.ink));
        input.setTextSize(16);
        input.setText(used.isEmpty() ? AnkiPackage.DECK : used.get(0));
        input.setContentDescription("Baralho do Anki");
        input.setTag("deckName");
        box.addView(input);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setTag("deckList");
        box.addView(list);
        TextView ask = row(a, "Mostrar os meus baralhos do AnkiDroid", true);
        ask.setTag("deckAsk");
        ask.setOnClickListener(v -> ActivityCompat.requestPermissions(a, new String[]{PERMISSION}, 0));
        box.addView(ask);
        TextView hint = small(a, "Escolha um baralho ou escreva o nome de um novo. Um card que já está no Anki continua no baralho em que está.");
        hint.setPadding(0, Ui.dp(a, 8), 0, 0);
        box.addView(hint);
        ScrollView scroll = new ScrollView(a);
        scroll.addView(box);

        Runnable render = () -> {
            String typed = input.getText().toString().trim().toLowerCase(Locale.ROOT);
            boolean exact = false;
            for (String n : names) exact |= n.toLowerCase(Locale.ROOT).equals(typed);
            list.removeAllViews();
            for (String n : names) {
                String low = n.toLowerCase(Locale.ROOT);
                // Escrevendo um nome: só os parecidos. Com um baralho da lista escolhido: todos
                if (!exact && !low.contains(typed)) continue;
                TextView t = row(a, n.replace("::", " › "), low.equals(typed));
                t.setSelected(low.equals(typed));
                t.setOnClickListener(v -> input.setText(n));
                list.addView(t);
            }
        };
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int x, int y, int z) {
            }

            @Override
            public void onTextChanged(CharSequence s, int x, int y, int z) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                render.run();
            }
        });
        Runnable load = () -> {
            boolean here = installed(a), allowed = ContextCompat.checkSelfPermission(a, PERMISSION) == PackageManager.PERMISSION_GRANTED;
            ask.setVisibility(here && !allowed ? View.VISIBLE : View.GONE);
            merge(names, used, Collections.emptyList());
            render.run();
            if (!allowed) return;
            new Thread(() -> {
                List<String> decks = decks(a.getApplicationContext());
                input.post(() -> {
                    merge(names, used, decks);
                    render.run();
                });
            }).start();
        };

        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(a)
                .setTitle("Enviar ao Anki")
                .setMessage(msg)
                .setView(scroll)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton(send, (d, w) -> cb.deck(AnkiPackage.cleanDeck(input.getText().toString())));
        if (turnAudioOn != null) b.setNeutralButton("Ligar o áudio", (d, w) -> turnAudioOn.run());
        b.show();
        load.run();
        // A resposta da permissão: a janela volta a ter o foco
        ViewTreeObserver.OnWindowFocusChangeListener back = focus -> {
            if (focus && ask.getVisibility() == View.VISIBLE) load.run();
        };
        scroll.getViewTreeObserver().addOnWindowFocusChangeListener(back);
    }

    /** Sem repetir: os já usados, os do AnkiDroid e o do app. */
    private static void merge(List<String> names, List<String> used, List<String> decks) {
        List<String> all = new ArrayList<>(used);
        all.addAll(decks);
        all.add(AnkiPackage.DECK);
        names.clear();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String n : all) if (seen.add(n.toLowerCase(Locale.ROOT))) names.add(n);
    }

    private static boolean installed(Context c) {
        try {
            c.getPackageManager().getPackageInfo(AnkiSender.ANKIDROID, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** Os nomes dos baralhos do AnkiDroid (vazio se ele não responder). */
    private static List<String> decks(Context c) {
        List<String> out = new ArrayList<>();
        try (Cursor q = c.getContentResolver().query(DECKS, null, null, null, null)) {
            int k = q == null ? -1 : q.getColumnIndex("deck_name");
            while (k >= 0 && q.moveToNext()) if (q.getString(k) != null) out.add(q.getString(k));
        } catch (RuntimeException e) {
            // dá para escrever o nome
        }
        Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    private static TextView small(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(13);
        t.setTextColor(Ui.color(c, R.color.muted));
        return t;
    }

    private static TextView row(Context c, String text, boolean strong) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(15);
        t.setMinHeight(Ui.dp(c, 44));
        t.setGravity(android.view.Gravity.CENTER_VERTICAL);
        t.setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 8), 0);
        t.setTextColor(Ui.color(c, strong ? R.color.blue : R.color.ink));
        if (strong) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setBackgroundResource(R.drawable.bg_menu_item);
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }
}
