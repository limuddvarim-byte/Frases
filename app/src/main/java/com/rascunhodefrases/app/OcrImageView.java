package com.rascunhodefrases.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * Mostra a foto com uma caixa em volta de cada linha de texto encontrada; toque para escolher quais usar.
 * Dá para ampliar com dois dedos e arrastar a imagem ampliada.
 */
public class OcrImageView extends View {
    public static final class Line {
        public final String text;
        public final Rect box;
        public boolean selected;
        float progress;

        public Line(String text, Rect box, boolean selected) {
            this.text = text;
            this.box = box;
            this.selected = selected;
            this.progress = selected ? 1f : 0f;
        }
    }

    public interface Listener {
        void onSelectionChanged();
    }

    public interface ZoomListener {
        void onZoomChanged(boolean zoomed);
    }

    static final float MAX_ZOOM = 6f;

    private Bitmap bitmap;
    private final List<Line> lines = new ArrayList<>();
    private Listener listener;
    private ZoomListener zoomListener;
    /** Imagem inteira centralizada (zoom 1). */
    private final Matrix base = new Matrix();
    /** base + zoom/arraste do usuário. */
    private final Matrix matrix = new Matrix();
    private float zoom = 1f, tx = 0f, ty = 0f;
    private boolean lastZoomed;
    private ValueAnimator zoomAnim;

    private final Path clip = new Path();
    private float corner = -1f;
    private final RectF tmp = new RectF();
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint selFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint offFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint offStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint check = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scan = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path ck = new Path();
    private final float d;
    private boolean scanning;
    private float scanPos;
    private ValueAnimator scanAnim;

    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestures;

    public OcrImageView(Context c, AttributeSet a) {
        super(c, a);
        d = getResources().getDisplayMetrics().density;
        selFill.setColor(0x522557D6);
        selStroke.setStyle(Paint.Style.STROKE);
        selStroke.setStrokeWidth(2f * d);
        selStroke.setColor(0xFF6F9BFF);
        offFill.setColor(0x10FFFFFF);
        offStroke.setStyle(Paint.Style.STROKE);
        offStroke.setStrokeWidth(1.5f * d);
        offStroke.setColor(0xB3FFFFFF);
        offStroke.setPathEffect(new DashPathEffect(new float[]{5 * d, 4 * d}, 0));
        badge.setColor(0xFF2557D6);
        badgeRing.setColor(0xFFFFFFFF);
        check.setStyle(Paint.Style.STROKE);
        check.setStrokeWidth(1.8f * d);
        check.setStrokeCap(Paint.Cap.ROUND);
        check.setStrokeJoin(Paint.Join.ROUND);
        check.setColor(0xFFFFFFFF);
        setClickable(true);

        scaleDetector = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector det) {
                stopZoomAnim();
                return bitmap != null;
            }

            @Override
            public boolean onScale(ScaleGestureDetector det) {
                zoomBy(det.getScaleFactor(), det.getFocusX(), det.getFocusY());
                return true;
            }
        });
        scaleDetector.setQuickScaleEnabled(false);
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (zoom <= 1.001f || scaleDetector.isInProgress()) return false;
                stopZoomAnim();
                tx -= dx;
                ty -= dy;
                clampAndApply();
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                tapAt(e.getX(), e.getY());
                return true;
            }
        });
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setZoomListener(ZoomListener l) {
        zoomListener = l;
    }

    public void setBitmap(Bitmap b) {
        bitmap = b;
        lines.clear();
        stopZoomAnim();
        zoom = 1f;
        tx = ty = 0f;
        computeBase();
        clampAndApply();
    }

    public boolean hasBitmap() {
        return bitmap != null;
    }

    public void setLines(List<Line> l) {
        lines.clear();
        lines.addAll(l);
        invalidate();
    }

    public List<Line> lines() {
        return lines;
    }

    public void setAllSelected(boolean sel) {
        for (Line l : lines) animateLine(l, sel);
        if (listener != null) listener.onSelectionChanged();
    }

    /** Liga/desliga uma linha (usado também pela lista de textos). */
    public void setSelected(Line l, boolean sel) {
        animateLine(l, sel);
        if (listener != null) listener.onSelectionChanged();
    }

    public float zoom() {
        return zoom;
    }

    public void setScanning(boolean on) {
        scanning = on;
        if (scanAnim != null) scanAnim.cancel();
        if (on && Ui.animationsOn(getContext())) {
            scanAnim = ValueAnimator.ofFloat(0f, 1f);
            scanAnim.setDuration(1400);
            scanAnim.setRepeatCount(ValueAnimator.INFINITE);
            scanAnim.setRepeatMode(ValueAnimator.REVERSE);
            scanAnim.setInterpolator(new LinearInterpolator());
            scanAnim.addUpdateListener(a -> {
                scanPos = (float) a.getAnimatedValue();
                invalidate();
            });
            scanAnim.start();
        }
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (scanAnim != null) scanAnim.cancel();
        stopZoomAnim();
    }

    // ---------- Zoom ----------

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        rebuildClip();
        // Mantém o mesmo ponto da imagem no centro, com o mesmo zoom
        float[] center = null;
        if (bitmap != null && ow > 0 && oh > 0) {
            Matrix inv = new Matrix();
            if (matrix.invert(inv)) {
                center = new float[]{ow / 2f, oh / 2f};
                inv.mapPoints(center);
            }
        }
        computeBase();
        if (center != null) {
            base.mapPoints(center);
            tx = w / 2f - center[0] * zoom;
            ty = h / 2f - center[1] * zoom;
        }
        clampAndApply();
    }

    /** Cantos arredondados da imagem (0 em tela cheia). */
    public void setCornerRadius(float px) {
        if (px == corner) return;
        corner = px;
        rebuildClip();
        invalidate();
    }

    private void rebuildClip() {
        clip.reset();
        float r = corner < 0 ? 20 * d : corner;
        clip.addRoundRect(new RectF(0, 0, getWidth(), getHeight()), r, r, Path.Direction.CW);
    }

    private void computeBase() {
        base.reset();
        if (bitmap == null || getWidth() == 0 || getHeight() == 0) return;
        float s = Math.min(getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight());
        float dx = (getWidth() - bitmap.getWidth() * s) / 2f;
        float dy = (getHeight() - bitmap.getHeight() * s) / 2f;
        base.setScale(s, s);
        base.postTranslate(dx, dy);
    }

    private void zoomBy(float k, float fx, float fy) {
        float nz = Math.max(1f, Math.min(MAX_ZOOM, zoom * k));
        k = nz / zoom;
        tx = fx - (fx - tx) * k;
        ty = fy - (fy - ty) * k;
        zoom = nz;
        clampAndApply();
    }

    /** Não deixa a imagem sair da área: centraliza quando sobra espaço, senão encosta nas bordas. */
    private void clampAndApply() {
        if (bitmap != null && getWidth() > 0) {
            RectF r = new RectF(0, 0, bitmap.getWidth(), bitmap.getHeight());
            base.mapRect(r);
            float l = r.left * zoom + tx, t = r.top * zoom + ty;
            float rw = r.width() * zoom, rh = r.height() * zoom;
            float w = getWidth(), h = getHeight();
            if (rw <= w) tx += (w - rw) / 2f - l;
            else if (l > 0) tx -= l;
            else if (l + rw < w) tx += w - (l + rw);
            if (rh <= h) ty += (h - rh) / 2f - t;
            else if (t > 0) ty -= t;
            else if (t + rh < h) ty += h - (t + rh);
        }
        matrix.set(base);
        matrix.postScale(zoom, zoom);
        matrix.postTranslate(tx, ty);
        boolean zoomed = zoom > 1.02f;
        if (zoomed != lastZoomed) {
            lastZoomed = zoomed;
            if (zoomListener != null) zoomListener.onZoomChanged(zoomed);
        }
        invalidate();
    }

    private void stopZoomAnim() {
        if (zoomAnim != null) {
            zoomAnim.cancel();
            zoomAnim = null;
        }
    }

    /** Volta a mostrar a imagem inteira. */
    public void resetZoom(boolean animate) {
        animateTo(1f, 0f, 0f, animate);
    }

    /**
     * Enquadra os textos encontrados (com uma folga), para eles já aparecerem maiores.
     * Não amplia mais que 3x nem quando os textos já ocupam quase tudo.
     */
    public void fitToText(boolean animate) {
        if (bitmap == null || lines.isEmpty() || getWidth() == 0) return;
        RectF u = null;
        for (Line l : lines) {
            if (u == null) u = new RectF(l.box);
            else u.union(l.box.left, l.box.top, l.box.right, l.box.bottom);
        }
        if (u == null) return;
        base.mapRect(u);
        float pad = 18 * d;
        u.inset(-pad, -pad);
        float w = getWidth(), h = getHeight();
        float z = Math.min(w / u.width(), h / u.height());
        z = Math.max(1f, Math.min(3f, z));
        if (z < 1.15f) return;
        float ntx = w / 2f - u.centerX() * z;
        float nty = h / 2f - u.centerY() * z;
        animateTo(z, ntx, nty, animate);
    }

    private void animateTo(float z, float ntx, float nty, boolean animate) {
        stopZoomAnim();
        if (!animate || !Ui.animationsOn(getContext())) {
            zoom = z;
            tx = ntx;
            ty = nty;
            clampAndApply();
            return;
        }
        float z0 = zoom, x0 = tx, y0 = ty;
        zoomAnim = ValueAnimator.ofFloat(0f, 1f);
        zoomAnim.setDuration(420);
        zoomAnim.setInterpolator(new DecelerateInterpolator(1.6f));
        zoomAnim.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            zoom = z0 + (z - z0) * f;
            tx = x0 + (ntx - x0) * f;
            ty = y0 + (nty - y0) * f;
            clampAndApply();
        });
        zoomAnim.start();
    }

    // ---------- Desenho ----------

    private RectF mapped(Line l) {
        tmp.set(l.box);
        matrix.mapRect(tmp);
        tmp.inset(-4 * d, -3 * d);
        return tmp;
    }

    @Override
    protected void onDraw(Canvas c) {
        c.save();
        c.clipPath(clip);
        if (bitmap != null) {
            c.drawBitmap(bitmap, matrix, bmpPaint);
            for (Line l : lines) drawLine(c, l);
        }
        if (scanning) {
            float y = getHeight() * (0.08f + 0.84f * scanPos);
            float band = 46 * d;
            scan.setShader(new LinearGradient(0, y - band, 0, y, 0x002557D6, 0x6A6F9BFF, Shader.TileMode.CLAMP));
            c.drawRect(0, y - band, getWidth(), y, scan);
            scan.setShader(null);
            scan.setColor(0xFFB7C7F2);
            c.drawRect(0, y - 1.5f * d, getWidth(), y + 0.5f * d, scan);
        }
        c.restore();
    }

    private void drawLine(Canvas c, Line l) {
        RectF r = mapped(l);
        float rad = Math.min(6 * d, r.height() / 2f);
        float p = l.progress;
        if (p < 1f) {
            offFill.setAlpha(Math.round(16 * (1 - p)));
            offStroke.setAlpha(Math.round(179 * (1 - p)));
            c.drawRoundRect(r, rad, rad, offFill);
            c.drawRoundRect(r, rad, rad, offStroke);
        }
        if (p > 0f) {
            selFill.setAlpha(Math.round(0x52 * p));
            selStroke.setAlpha(Math.round(255 * p));
            c.drawRoundRect(r, rad, rad, selFill);
            c.drawRoundRect(r, rad, rad, selStroke);
            // Selo de "marcado" proporcional à linha, para não cobrir os textos vizinhos
            float full = Math.max(5 * d, Math.min(8 * d, r.height() * 0.38f));
            float br = full * (0.4f + 0.6f * p);
            float bx = r.right, by = r.top;
            badgeRing.setAlpha(Math.round(255 * p));
            badge.setAlpha(Math.round(255 * p));
            check.setAlpha(Math.round(255 * p));
            c.drawCircle(bx, by, br + 1.5f * d, badgeRing);
            c.drawCircle(bx, by, br, badge);
            float k = br * 0.45f;
            ck.reset();
            ck.moveTo(bx - k, by);
            ck.lineTo(bx - k * 0.25f, by + k * 0.75f);
            ck.lineTo(bx + k, by - k * 0.6f);
            c.drawPath(ck, check);
        }
    }

    private void animateLine(Line l, boolean sel) {
        if (l.selected == sel) return;
        l.selected = sel;
        if (!Ui.animationsOn(getContext())) {
            l.progress = sel ? 1f : 0f;
            invalidate();
            return;
        }
        ValueAnimator va = ValueAnimator.ofFloat(l.progress, sel ? 1f : 0f);
        va.setDuration(200);
        va.addUpdateListener(a -> {
            l.progress = (float) a.getAnimatedValue();
            invalidate();
        });
        va.start();
    }

    // ---------- Toque ----------

    /**
     * Linha tocada: a menor caixa que contém o dedo (com folga); se nenhuma, a mais próxima
     * até 22dp de distância. Assim dá para acertar linhas pequenas.
     */
    Line hitTest(float x, float y) {
        Line hit = null;
        float best = Float.MAX_VALUE;
        for (Line l : lines) {
            RectF r = new RectF(mapped(l));
            r.inset(-6 * d, -5 * d);
            if (r.contains(x, y)) {
                float area = r.width() * r.height();
                if (area < best) {
                    best = area;
                    hit = l;
                }
            }
        }
        if (hit != null) return hit;
        float max = 22 * d;
        best = max * max;
        for (Line l : lines) {
            RectF r = mapped(l);
            float dx = Math.max(Math.max(r.left - x, 0), x - r.right);
            float dy = Math.max(Math.max(r.top - y, 0), y - r.bottom);
            float dist = dx * dx + dy * dy;
            if (dist <= best) {
                best = dist;
                hit = l;
            }
        }
        return hit;
    }

    private void tapAt(float x, float y) {
        Line hit = hitTest(x, y);
        if (hit != null) {
            animateLine(hit, !hit.selected);
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            if (listener != null) listener.onSelectionChanged();
        }
        performClick();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (bitmap == null) return super.onTouchEvent(e);
        scaleDetector.onTouchEvent(e);
        gestures.onTouchEvent(e);
        if (e.getPointerCount() > 1 || zoom > 1.001f) {
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
