package com.rascunhodefrases.app;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Lista de frases salvas. Toque copia, toque longo abre o menu, "Apagar" abre as duas opções. */
public final class PhraseAdapter extends RecyclerView.Adapter<PhraseAdapter.VH> {
    public interface Callbacks {
        void onCopy(Phrase p, View card);

        void onMenu(Phrase p, View card);

        void onDelete(Phrase p, View card);
    }

    private final List<Phrase> items = new ArrayList<>();
    private final Map<Long, CharSequence> cache = new HashMap<>();
    private final Callbacks cb;
    /** Tradução do ChatGPT ligada: mostra o português embaixo de cada parte. */
    private boolean showTr;

    public PhraseAdapter(Callbacks cb) {
        this.cb = cb;
        setHasStableIds(true);
    }

    public void setShowTranslation(boolean on) {
        if (on == showTr) return;
        showTr = on;
        notifyDataSetChanged();
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    public void setItems(List<Phrase> list) {
        items.clear();
        items.addAll(list);
        notifyDataSetChanged();
    }

    /** Troca a lista pela nova (vinda da sincronização), animando só o que entrou, saiu ou mudou. */
    public void replaceAll(List<Phrase> next) {
        List<Phrase> old = new ArrayList<>(items);
        DiffUtil.DiffResult d = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return old.size();
            }

            @Override
            public int getNewListSize() {
                return next.size();
            }

            @Override
            public boolean areItemsTheSame(int o, int n) {
                return old.get(o).id == next.get(n).id;
            }

            @Override
            public boolean areContentsTheSame(int o, int n) {
                Phrase a = old.get(o), b = next.get(n);
                return a.content.equals(b.content) && same(a.tr, b.tr) && same(a.mn, b.mn);
            }
        });
        for (Phrase p : next) {
            int i = indexOf(p.id);
            if (i >= 0 && !items.get(i).content.equals(p.content)) cache.remove(p.id);
        }
        items.clear();
        items.addAll(next);
        d.dispatchUpdatesTo(this);
    }

    public void addFirst(Phrase p) {
        items.add(0, p);
        notifyItemInserted(0);
    }

    /** As frases da lista, na ordem. */
    public List<Phrase> items() {
        return new ArrayList<>(items);
    }

    public int indexOf(long id) {
        for (int i = 0; i < items.size(); i++) if (items.get(i).id == id) return i;
        return -1;
    }

    public void remove(long id) {
        int i = indexOf(id);
        if (i < 0) return;
        items.remove(i);
        cache.remove(id);
        notifyItemRemoved(i);
    }

    public CharSequence display(Phrase p) {
        CharSequence cs = cache.get(p.id);
        if (cs == null) {
            cs = SpanCodec.decode(p.content);
            cache.put(p.id, cs);
        }
        return cs;
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @Override
    public long getItemId(int position) {
        return items.get(position).id;
    }

    @Override
    public int getItemViewType(int position) {
        return R.layout.item_phrase;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_phrase, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Phrase p = items.get(position);
        h.card.setTranslationX(0f);
        h.card.setAlpha(1f);
        if (h.card.getTag(R.id.tag_speaking) != null) {
            h.card.setForeground(null);
            h.card.setTag(R.id.tag_speaking, null);
        }
        CharSequence rich = display(p);
        List<Gpt.Chunk> tr = showTr ? Gpt.chunksFrom(p.tr) : null;
        List<Gloss.Part> parts = tr == null ? null : Gloss.align(rich.toString(), tr);
        if (parts != null) {
            h.text.setVisibility(View.GONE);
            h.gloss.setVisibility(View.VISIBLE);
            h.gloss.show(rich, parts);
        } else {
            h.gloss.setVisibility(View.GONE);
            h.gloss.removeAllViews();
            h.text.setVisibility(View.VISIBLE);
            h.text.setText(tr == null ? rich : Gloss.withFullTranslation(h.text.getContext(), rich, tr));
        }
        List<Gpt.Meaning> mn = Gpt.meaningFrom(p.mn);
        h.meaning.setVisibility(mn == null ? View.GONE : View.VISIBLE);
        h.meaning.setText(mn == null ? "" : Gloss.meaningText(h.meaning.getContext(), mn));
        String extra = (tr != null ? ". Tradução linha a linha: " + Gloss.fullTranslation(tr) : "") + (mn != null ? ". Meaning: " + h.meaning.getText() : "");
        h.card.setContentDescription(rich + extra + ". Toque para copiar, segure para mais opções.");
        h.card.setOnClickListener(v -> cb.onCopy(p, h.card));
        h.card.setOnLongClickListener(v -> {
            cb.onMenu(p, h.card);
            return true;
        });
        h.delete.setOnClickListener(v -> cb.onDelete(p, h.card));
        h.delete.setContentDescription("Apagar frase");
    }

    static final class VH extends RecyclerView.ViewHolder {
        final View card;
        final TextView text, meaning;
        final Gloss.FlowView gloss;
        final MaterialButton delete;

        VH(View v) {
            super(v);
            card = v.findViewById(R.id.card);
            text = v.findViewById(R.id.phraseText);
            gloss = v.findViewById(R.id.glossView);
            meaning = v.findViewById(R.id.meaningText);
            delete = v.findViewById(R.id.btnDelete);
        }
    }
}
