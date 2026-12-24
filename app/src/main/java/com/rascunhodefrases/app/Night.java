package com.rascunhodefrases.app;

import android.content.Context;
import android.content.res.Configuration;
import android.text.TextPaint;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;

import androidx.appcompat.app.AppCompatDelegate;

/**
 * Tema Preto AMOLED (as cores ficam em values-night). As cores que a pessoa escolheu para o texto e o marca-texto
 * são guardadas como sempre; aqui muda só o que aparece: o texto clareia até dar para ler no preto e o marca-texto
 * escurece. Igual ao nightColor do computador (richtext.mjs).
 */
public final class Night {
    static final String LIGHT = "light", AMOLED = "amoled", AUTO = "auto";

    /** O tema escuro está na tela agora. */
    static volatile boolean on;

    private Night() {
    }

    /** Aplica o tema escolhido (as telas abertas são refeitas quando ele muda). */
    static void apply(String theme) {
        AppCompatDelegate.setDefaultNightMode(AMOLED.equals(theme) ? AppCompatDelegate.MODE_NIGHT_YES
                : AUTO.equals(theme) ? AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM : AppCompatDelegate.MODE_NIGHT_NO);
    }

    static void update(Context c) {
        on = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    static int fg(int color) {
        return on ? adapt(color, false) : color;
    }

    static int bg(int color) {
        return on ? adapt(color, true) : color;
    }

    static int adapt(int color, boolean highlight) {
        int a = color & 0xFF000000;
        int[] base = {(color >> 16) & 255, (color >> 8) & 255, color & 255};
        int max = Math.max(base[0], Math.max(base[1], base[2])), min = Math.min(base[0], Math.min(base[1], base[2]));
        if (!highlight && max - min < 16 && luma(base) < 0.05) return a | 0xF2F4F8;
        // Marca-texto: as cores são pastéis; mais vivas, continuam diferentes entre si depois de escurecer
        if (highlight) for (int i = 0; i < 3; i++) base[i] = Math.max(0, 2 * base[i] - max);
        int[] c = base;
        for (int k = 1; k <= 20 && (highlight ? luma(c) > 0.07 : luma(c) < 0.3); k++) {
            c = new int[3];
            for (int i = 0; i < 3; i++) c[i] = highlight ? base[i] * (20 - k) / 20 : base[i] + (255 - base[i]) * k / 20;
        }
        return a | (c[0] << 16) | (c[1] << 8) | c[2];
    }

    private static double luma(int[] c) {
        return 0.2126 * Examples.lin(c[0]) + 0.7152 * Examples.lin(c[1]) + 0.0722 * Examples.lin(c[2]);
    }

    /** Cor do texto escolhida pela pessoa: getForegroundColor() é a guardada. */
    static final class Ink extends ForegroundColorSpan {
        Ink(int color) {
            super(color);
        }

        @Override
        public void updateDrawState(TextPaint tp) {
            tp.setColor(fg(getForegroundColor()));
        }
    }

    /** Marca-texto escolhido pela pessoa: getBackgroundColor() é a guardada. */
    static final class Mark extends BackgroundColorSpan {
        Mark(int color) {
            super(color);
        }

        @Override
        public void updateDrawState(TextPaint tp) {
            tp.bgColor = bg(getBackgroundColor());
        }
    }
}
