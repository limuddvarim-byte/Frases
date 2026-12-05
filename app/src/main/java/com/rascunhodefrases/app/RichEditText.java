package com.rascunhodefrases.app;

import android.content.Context;
import android.util.AttributeSet;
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
    }

    public RichEditText(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public RichEditText(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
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
