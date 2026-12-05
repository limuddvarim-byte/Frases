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
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.LinearInterpolator;

import java.util.ArrayList;
import java.util.List;

/** Mostra a foto com uma caixa em volta de cada linha de texto encontrada; toque para escolher quais usar. */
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

    private Bitmap bitmap;
    private final List<Line> lines = new ArrayList<>();
    private Listener listener;
    private final Matrix matrix = new Matrix();
    private final Path clip = new Path();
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
    private final float d;
    private boolean scanning;
    private float scanPos;
    private ValueAnimator scanAnim;
    private float downX, downY;
    private final int slop;

    public OcrImageView(Context c, AttributeSet a) {
        super(c, a);
        d = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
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
        check.setStrokeWidth(2f * d);
        check.setStrokeCap(Paint.Cap.ROUND);
        check.setStrokeJoin(Paint.Join.ROUND);
        check.setColor(0xFFFFFFFF);
        setClickable(true);
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setBitmap(Bitmap b) {
        bitmap = b;
        lines.clear();
        computeMatrix();
        invalidate();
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
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        clip.reset();
        clip.addRoundRect(new RectF(0, 0, w, h), 20 * d, 20 * d, Path.Direction.CW);
        computeMatrix();
    }

    private void computeMatrix() {
        matrix.reset();
        if (bitmap == null || getWidth() == 0 || getHeight() == 0) return;
        float s = Math.min(getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight());
        float dx = (getWidth() - bitmap.getWidth() * s) / 2f;
        float dy = (getHeight() - bitmap.getHeight() * s) / 2f;
        matrix.setScale(s, s);
        matrix.postTranslate(dx, dy);
    }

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
        float rad = 6 * d;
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
            float br = 9 * d * (0.4f + 0.6f * p);
            float bx = r.right, by = r.top;
            badgeRing.setAlpha(Math.round(255 * p));
            badge.setAlpha(Math.round(255 * p));
            check.setAlpha(Math.round(255 * p));
            c.drawCircle(bx, by, br + 2 * d, badgeRing);
            c.drawCircle(bx, by, br, badge);
            float k = br * 0.45f;
            Path ck = new Path();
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

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (lines.isEmpty()) return super.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                return true;
            case MotionEvent.ACTION_UP:
                if (Math.abs(e.getX() - downX) < slop && Math.abs(e.getY() - downY) < slop) {
                    Line hit = null;
                    float best = Float.MAX_VALUE;
                    for (Line l : lines) {
                        RectF r = new RectF(mapped(l));
                        r.inset(-8 * d, -6 * d);
                        if (r.contains(e.getX(), e.getY())) {
                            float area = r.width() * r.height();
                            if (area < best) {
                                best = area;
                                hit = l;
                            }
                        }
                    }
                    if (hit != null) {
                        animateLine(hit, !hit.selected);
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        if (listener != null) listener.onSelectionChanged();
                    }
                    performClick();
                }
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
