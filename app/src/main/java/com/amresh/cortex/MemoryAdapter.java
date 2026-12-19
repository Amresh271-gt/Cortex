package com.amresh.cortex;

import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

public class MemoryAdapter extends RecyclerView.Adapter<MemoryAdapter.Holder> {

    public interface Listener {
        /** Tapping the row opens the read-only view. */
        void onView(Memory memory);

        /** Long press: the options (pin, reminder, copy, edit, delete) are shown by the screen. */
        void onLongPress(Memory memory);
    }

    private final List<Memory> items = new ArrayList<>();
    private final Listener listener;

    public MemoryAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setItems(List<Memory> memories) {
        items.clear();
        if (memories != null) items.addAll(memories);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_memory, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        final Memory m = items.get(position);
        h.title.setText(m.pinned ? "📌 " + m.title : m.title);

        if (m.content != null && !m.content.trim().isEmpty()) {
            h.content.setText(m.content);
            h.content.setVisibility(View.VISIBLE);
        } else {
            h.content.setVisibility(View.GONE);
        }

        boolean hasTag = m.tag != null && !m.tag.trim().isEmpty();
        String tagText = hasTag ? m.tag : h.itemView.getContext().getString(R.string.mem_untagged);
        String meta = h.itemView.getContext().getString(R.string.mem_meta_format,
                tagText, DateFormat.format("d MMM yyyy", m.createdAt));
        if (m.remindAt > 0) {
            meta += "  ·  🔔 " + DateFormat.format("d MMM, h:mm a", m.remindAt);
        }
        h.meta.setText(meta);

        h.itemView.setOnClickListener(v -> listener.onView(m));
        h.itemView.setOnLongClickListener(v -> {
            listener.onLongPress(m);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView content;
        final TextView meta;

        Holder(View v) {
            super(v);
            title = v.findViewById(R.id.tvMemTitle);
            content = v.findViewById(R.id.tvMemContent);
            meta = v.findViewById(R.id.tvMemMeta);
        }
    }
}
