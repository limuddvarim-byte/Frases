package com.rascunhodefrases.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * Opção "Enviar frase p/ app" do menu de copiar e colar do Android (o que aparece ao selecionar um
 * texto em qualquer app): manda o texto selecionado direto para o editor do app.
 * Não tem tela própria; só repassa o texto e fecha.
 */
public class SendToEditorActivity extends Activity {
    /** Limite para não colar um texto enorme sem querer. */
    static final int MAX_CHARS = 4000;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String text = clean(getIntent().getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT));
        if (!text.isEmpty()) {
            Intent i = new Intent(this, MainActivity.class)
                    .putExtra(MainActivity.EXTRA_EDITOR_TEXT, text)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            try {
                startActivity(i);
            } catch (Exception ignored) {
                // nada a fazer: o app de origem continua como estava
            }
        }
        // Sem resultado: o texto selecionado no outro app não muda
        finish();
    }

    /**
     * Texto puro (sem a formatação do outro app), numa linha só: uma frase selecionada num PDF ou numa
     * legenda costuma vir quebrada em várias linhas.
     */
    static String clean(CharSequence cs) {
        if (cs == null) return "";
        String t = OcrActivity.join(java.util.Arrays.asList(cs.toString().replace('\u00A0', ' ').split("\\R")), true);
        if (t.length() > MAX_CHARS) t = t.substring(0, MAX_CHARS).trim();
        return t;
    }
}
