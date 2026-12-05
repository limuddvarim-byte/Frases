package com.rascunhodefrases.app;

import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

/** Primeiro item da lista: contadores e editor. É criado uma vez só e nunca é recriado. */
public final class HeaderAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private final View header;

    public HeaderAdapter(View header) {
        this.header = header;
        setHasStableIds(true);
    }

    @Override
    public long getItemId(int position) {
        return Long.MIN_VALUE;
    }

    @Override
    public int getItemViewType(int position) {
        return R.layout.item_header;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (header.getParent() instanceof ViewGroup) ((ViewGroup) header.getParent()).removeView(header);
        header.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return new RecyclerView.ViewHolder(header) {
        };
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
    }

    @Override
    public int getItemCount() {
        return 1;
    }
}
