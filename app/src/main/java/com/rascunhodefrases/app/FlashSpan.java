package com.rascunhodefrases.app;

import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.text.style.UpdateAppearance;

/** Fundo temporário que pisca sobre o trecho que acabou de ser formatado (não é salvo). */
public final class FlashSpan extends CharacterStyle implements UpdateAppearance {
    public float alpha = 1f;

    @Override
    public void updateDrawState(TextPaint tp) {
        int a = Math.round(0x8C * alpha);
        tp.bgColor = (a << 24) | 0x00B7C7F2;
    }
}
