package com.rascunhodefrases.app;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;

/** Bolinha de cor da paleta. Mostra um anel azul quando é a cor atual. */
public final class SwatchDrawable extends Drawable {
    public static final int KIND_COLOR = 0;
    public static final int KIND_NONE = 1;
    public static final int KIND_CUSTOM = 2;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint slash = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int kind;
    private final float density;
    private int color;
    private boolean selected;
    private float selProgress;

    public SwatchDrawable(int kind, int color, float density) {
        this.kind = kind;
        this.color = color;
        this.density = density;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1f * density);
        stroke.setColor(0xFFD5D8DF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2.2f * density);
        ring.setColor(0xFF2557D6);
        slash.setStyle(Paint.Style.STROKE);
        slash.setStrokeWidth(2f * density);
        slash.setStrokeCap(Paint.Cap.ROUND);
        slash.setColor(0xFFC2410C);
    }

    public void setColor(int c) {
        color = c;
        invalidateSelf();
    }

    public void setSelectedState(boolean s) {
        selected = s;
        selProgress = s ? 1f : 0f;
        invalidateSelf();
    }

    public void setSelectionProgress(float p) {
        selProgress = p;
        invalidateSelf();
    }

    public boolean isSelectedState() {
        return selected;
    }

    @Override
    protected void onBoundsChange(Rect b) {
        if (kind == KIND_CUSTOM) {
            fill.setShader(new SweepGradient(b.exactCenterX(), b.exactCenterY(),
                    new int[]{0xFFEF4444, 0xFFF59E0B, 0xFF22C55E, 0xFF06B6D4, 0xFF3B82F6, 0xFFA855F7, 0xFFEF4444}, null));
        }
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        float cx = b.exactCenterX(), cy = b.exactCenterY();
        float r = Math.min(b.width(), b.height()) / 2f - 1.5f * density;
        float inner = r - (4.5f * density) * selProgress;
        if (kind != KIND_CUSTOM) fill.setColor(kind == KIND_NONE ? Color.WHITE : color);
        c.drawCircle(cx, cy, inner, fill);
        if (kind == KIND_NONE || isLight(color)) c.drawCircle(cx, cy, inner, stroke);
        if (kind == KIND_NONE) {
            float d = inner * 0.55f;
            c.drawLine(cx - d, cy + d, cx + d, cy - d, slash);
        }
        if (kind == KIND_CUSTOM) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Color.WHITE);
            c.drawCircle(cx, cy, inner * 0.45f, p);
            p.setColor(0xFF16181D);
            p.setStrokeWidth(1.8f * density);
            p.setStrokeCap(Paint.Cap.ROUND);
            float d = inner * 0.22f;
            c.drawLine(cx - d, cy, cx + d, cy, p);
            c.drawLine(cx, cy - d, cx, cy + d, p);
        }
        if (selProgress > 0f) {
            ring.setAlpha(Math.round(255 * selProgress));
            c.drawCircle(cx, cy, r, ring);
        }
    }

    private static boolean isLight(int c) {
        return (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000 > 200;
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
