package com.rascunhodefrases.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

/** Pequenas ajudas de interface usadas em todas as telas. */
public final class Ui {
    private Ui() {
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static boolean animationsOn(Context c) {
        return Prefs.get(c).animations();
    }

    /** Tela de ponta a ponta: aplica as margens das barras do sistema e do teclado à view raiz. */
    public static void edgeToEdge(Activity a, View root) {
        WindowCompat.setDecorFitsSystemWindows(a.getWindow(), false);
        final int l = root.getPaddingLeft(), t = root.getPaddingTop(), r = root.getPaddingRight(), b = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(l + bars.left, t + bars.top, r + bars.right, b + Math.max(bars.bottom, ime.bottom));
            return WindowInsetsCompat.CONSUMED;
        });
    }

    /** Avisinho flutuante em forma de pílula (ex.: "Frase copiada"). */
    public static void pill(Activity a, String text) {
        pill(a, text, 0);
    }

    public static void pill(Activity a, String text, int iconRes) {
        if (a == null || a.isFinishing()) return;
        ViewGroup content = a.findViewById(android.R.id.content);
        if (content == null) return;
        View old = content.findViewWithTag("rf_pill");
        if (old != null) content.removeView(old);

        TextView tv = new TextView(a);
        tv.setTag("rf_pill");
        tv.setText(text);
        tv.setTextColor(color(a, R.color.on_accent));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        Typeface tf = ResourcesCompat.getFont(a, R.font.inter_semibold);
        if (tf != null) tv.setTypeface(tf);
        tv.setBackground(ContextCompat.getDrawable(a, R.drawable.bg_pill));
        int px = dp(a, 18), py = dp(a, 11);
        tv.setPadding(px, py, px, py);
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setElevation(dp(a, 8));
        tv.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        if (iconRes != 0) {
            android.graphics.drawable.Drawable d = ContextCompat.getDrawable(a, iconRes);
            if (d != null) {
                d = d.mutate();
                d.setTint(color(a, R.color.on_accent));
                int s = dp(a, 18);
                d.setBounds(0, 0, s, s);
                tv.setCompoundDrawablesRelative(d, null, null, null);
                tv.setCompoundDrawablePadding(dp(a, 8));
            }
        }

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        int bottom = dp(a, 28);
        WindowInsetsCompat wi = ViewCompat.getRootWindowInsets(content);
        if (wi != null) {
            bottom += Math.max(wi.getInsets(WindowInsetsCompat.Type.systemBars()).bottom,
                    wi.getInsets(WindowInsetsCompat.Type.ime()).bottom);
        }
        // Não cobre a barra de formatação que fica acima do teclado
        View bar = a.findViewById(R.id.formatBar);
        if (bar != null && bar.getVisibility() == View.VISIBLE) bottom += bar.getHeight();
        lp.bottomMargin = bottom;
        content.addView(tv, lp);

        boolean anim = animationsOn(a);
        if (anim) {
            tv.setAlpha(0f);
            tv.setTranslationY(dp(a, 16));
            tv.setScaleX(0.9f);
            tv.setScaleY(0.9f);
            tv.animate().alpha(1f).translationY(0).scaleX(1f).scaleY(1f)
                    .setDuration(260).setInterpolator(new OvershootInterpolator(1.4f)).start();
        }
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (tv.getParent() == null) return;
            if (anim) {
                tv.animate().alpha(0f).translationY(dp(a, 10)).setDuration(200)
                        .setListener(new AnimatorListenerAdapter() {
                            @Override
                            public void onAnimationEnd(Animator animation) {
                                ViewGroup p = (ViewGroup) tv.getParent();
                                if (p != null) p.removeView(tv);
                            }
                        }).start();
            } else {
                ViewGroup p = (ViewGroup) tv.getParent();
                if (p != null) p.removeView(tv);
            }
        }, 1800);
    }

    /** Balança a view para os lados (PIN errado). */
    public static void shake(View v) {
        if (!animationsOn(v.getContext())) return;
        float d = dp(v.getContext(), 10);
        android.animation.ObjectAnimator.ofFloat(v, View.TRANSLATION_X, 0, -d, d, -d * 0.7f, d * 0.7f, -d * 0.3f, d * 0.3f, 0)
                .setDuration(420).start();
    }

    /** Pequeno "pulo" de destaque. */
    public static void pop(View v) {
        if (!animationsOn(v.getContext())) return;
        v.animate().cancel();
        v.setScaleX(0.85f);
        v.setScaleY(0.85f);
        v.animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(new OvershootInterpolator(2.2f)).start();
    }

    /** Entrada suave de uma lista de views, uma depois da outra. */
    public static void staggerIn(View... views) {
        if (views.length == 0 || !animationsOn(views[0].getContext())) return;
        int i = 0;
        for (View v : views) {
            if (v == null) continue;
            v.setAlpha(0f);
            v.setTranslationY(dp(v.getContext(), 14));
            v.animate().alpha(1f).translationY(0).setStartDelay(40L * i++).setDuration(280)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
        }
    }

    public static int color(Context c, int res) {
        return ContextCompat.getColor(c, res);
    }

    public static Resources res(Context c) {
        return c.getResources();
    }
}
