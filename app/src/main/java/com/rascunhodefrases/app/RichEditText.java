package com.rascunhodefrases.app;

import android.content.Context;
import android.content.Intent;
import android.util.AttributeSet;
import android.view.ActionMode;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.ViewParent;

import androidx.appcompat.widget.AppCompatEditText;

/** Campo de texto que avisa quando o cursor/seleção muda (para atualizar a barra de formatação). */
public class RichEditText extends AppCompatEditText {
    public interface SelectionListener {
        void onSelectionChanged(int start, int end);
    }

    private SelectionListener selectionListener;

    public RichEditText(Context context) {
        super(context);
        init();
    }

    public RichEditText(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public RichEditText(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    /** No próprio editor, "Enviar frase p/ app" não faz sentido (duplicaria o texto): tira do menu. */
    private void init() {
        setCustomSelectionActionModeCallback(new ActionMode.Callback() {
            @Override
            public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                return true;
            }

            @Override
            public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                return hideOwnItems(menu, getContext().getPackageName());
            }

            @Override
            public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                return false;
            }

            @Override
            public void onDestroyActionMode(ActionMode mode) {
            }
        });
    }

    static boolean hideOwnItems(Menu menu, String pkg) {
        boolean changed = false;
        for (int i = 0; i < menu.size(); i++) {
            MenuItem item = menu.getItem(i);
            Intent in = item.getIntent();
            // Só o item que abre este próprio app; as opções de outros apps continuam no menu
            if (item.isVisible() && in != null && in.getComponent() != null
                    && pkg.equals(in.getComponent().getPackageName())) {
                item.setVisible(false);
                changed = true;
            }
        }
        return changed;
    }

    public void setSelectionListener(SelectionListener l) {
        selectionListener = l;
    }

    /** Quando o texto é maior que a caixa, arrastar dentro dela rola o texto, e não a lista. */
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        ViewParent p = getParent();
        int a = e.getActionMasked();
        if (p != null) {
            if (a == MotionEvent.ACTION_DOWN) {
                p.requestDisallowInterceptTouchEvent(canScrollVertically(1) || canScrollVertically(-1));
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                p.requestDisallowInterceptTouchEvent(false);
            }
        }
        return super.onTouchEvent(e);
    }

    @Override
    protected void onSelectionChanged(int selStart, int selEnd) {
        super.onSelectionChanged(selStart, selEnd);
        if (selectionListener != null) selectionListener.onSelectionChanged(selStart, selEnd);
    }
}
