package com.amresh.cortex;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.floatingactionbutton.FloatingActionButton;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * Right tab: facts and info. Search, tag filter, pin, copy.
 * Tapping a memory opens it for reading; long press shows the options (pin, reminder, copy,
 * edit, delete). A memory only sends a notification when a reminder time was told or set.
 */
public class MemoryFragment extends Fragment implements MemoryAdapter.Listener {

    private AppDatabase db;
    private MemoryAdapter adapter;
    private EditText etSearch;
    private ChipGroup chipGroup;
    private TextView tvEmpty;

    private List<Memory> all = new ArrayList<>();
    /** Currently selected tag filter, or null for "All". */
    private String selectedTag = null;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_memory, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        db = AppDatabase.get(requireContext());

        etSearch = view.findViewById(R.id.etSearchMemory);
        chipGroup = view.findViewById(R.id.chipGroupTags);
        tvEmpty = view.findViewById(R.id.tvMemoryEmpty);
        FloatingActionButton fab = view.findViewById(R.id.fabAddMemory);

        RecyclerView rv = view.findViewById(R.id.rvMemory);
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new MemoryAdapter(this);
        rv.setAdapter(adapter);

        db.memoryDao().observeAll().observe(getViewLifecycleOwner(), list -> {
            all = list == null ? new ArrayList<>() : list;
            render();
        });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override
            public void afterTextChanged(Editable s) {
                render();
            }
        });

        fab.setOnClickListener(v -> showEditDialog(null));
    }

    // ------------------------------------------------------------ rendering

    /** Rebuilds the tag chips and applies search + tag filter to the list. */
    private void render() {
        // Distinct tags, case-insensitive, sorted.
        TreeSet<String> tags = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Memory m : all) {
            if (m.tag != null && !m.tag.trim().isEmpty()) tags.add(m.tag.trim());
        }
        if (selectedTag != null && !tags.contains(selectedTag)) selectedTag = null;

        chipGroup.removeAllViews();
        if (!tags.isEmpty()) {
            addChip(getString(R.string.mem_all_tags), null);
            for (String t : tags) addChip(t, t);
        }

        String q = etSearch.getText().toString().trim().toLowerCase(Locale.getDefault());
        List<Memory> shown = new ArrayList<>();
        for (Memory m : all) {
            if (selectedTag != null) {
                if (m.tag == null || !m.tag.trim().equalsIgnoreCase(selectedTag)) continue;
            }
            if (!q.isEmpty() && !matches(m, q)) continue;
            shown.add(m);
        }
        adapter.setItems(shown);

        if (shown.isEmpty()) {
            tvEmpty.setText(all.isEmpty() ? R.string.mem_empty : R.string.mem_no_match);
            tvEmpty.setVisibility(View.VISIBLE);
        } else {
            tvEmpty.setVisibility(View.GONE);
        }
    }

    private static boolean matches(Memory m, String q) {
        return contains(m.title, q) || contains(m.content, q) || contains(m.tag, q);
    }

    private static boolean contains(String s, String q) {
        return s != null && s.toLowerCase(Locale.getDefault()).contains(q);
    }

    private void addChip(String label, final String tag) {
        Chip chip = new Chip(requireContext());
        chip.setText(label);
        chip.setCheckable(true);
        boolean isSelected = (tag == null && selectedTag == null)
                || (tag != null && tag.equalsIgnoreCase(selectedTag));
        chip.setChecked(isSelected);
        chip.setOnClickListener(v -> {
            // Tapping the active tag again goes back to "All".
            if (tag != null && tag.equalsIgnoreCase(selectedTag)) {
                selectedTag = null;
            } else {
                selectedTag = tag;
            }
            render();
        });
        chipGroup.addView(chip);
    }

    // -------------------------------------------------------------- actions

    /** Read-only view: the whole memory, nothing can be changed by accident. */
    @Override
    public void onView(final Memory memory) {
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_view_memory, null);
        TextView tvMeta = view.findViewById(R.id.tvViewMeta);
        TextView tvContent = view.findViewById(R.id.tvViewContent);

        boolean hasTag = memory.tag != null && !memory.tag.trim().isEmpty();
        String tagText = hasTag ? memory.tag : getString(R.string.mem_untagged);
        tvMeta.setText(getString(R.string.mem_meta_format,
                tagText, DateFormat.format("d MMM yyyy", memory.createdAt)));

        if (memory.remindAt > 0) {
            tvMeta.append("\n" + getString(R.string.mem_reminder_label,
                    DateFormat.format("EEE, d MMM yyyy, h:mm a", memory.remindAt)));
        }

        boolean hasContent = memory.content != null && !memory.content.trim().isEmpty();
        tvContent.setText(hasContent ? memory.content : getString(R.string.mem_no_content));

        new AlertDialog.Builder(requireContext())
                .setTitle(memory.title)
                .setView(view)
                .setPositiveButton(R.string.edit, (d, w) -> showEditDialog(memory))
                .setNeutralButton(R.string.copy, (d, w) -> copy(memory))
                .setNegativeButton(R.string.close, null)
                .show();
    }

    /** Long press on a memory: pin, reminder, copy, edit, delete. */
    @Override
    public void onLongPress(final Memory memory) {
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();

        labels.add(getString(memory.pinned ? R.string.mem_opt_unpin : R.string.mem_pin));
        actions.add(() -> togglePin(memory));

        labels.add(getString(memory.remindAt > 0 ? R.string.mem_opt_change_reminder : R.string.mem_opt_set_reminder));
        actions.add(() -> startReminderFlow(memory));

        if (memory.remindAt > 0) {
            labels.add(getString(R.string.mem_opt_clear_reminder));
            actions.add(() -> {
                applyReminder(memory, 0);
                Toast.makeText(requireContext(), R.string.mem_reminder_cleared, Toast.LENGTH_SHORT).show();
            });
        }

        labels.add(getString(R.string.copy));
        actions.add(() -> copy(memory));
        labels.add(getString(R.string.edit));
        actions.add(() -> showEditDialog(memory));
        labels.add(getString(R.string.delete));
        actions.add(() -> confirmDelete(memory));

        new AlertDialog.Builder(requireContext())
                .setTitle(memory.title)
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .show();
    }

    private void togglePin(final Memory memory) {
        memory.pinned = !memory.pinned;
        AppDatabase.IO.execute(() -> db.memoryDao().update(memory));
    }

    private void copy(Memory memory) {
        String text = (memory.content != null && !memory.content.trim().isEmpty())
                ? memory.content : memory.title;
        ClipboardManager cm = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(memory.title, text));
            Toast.makeText(requireContext(), R.string.mem_copied, Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmDelete(final Memory memory) {
        final Context app = requireContext().getApplicationContext();
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.mem_delete_title)
                .setMessage(R.string.mem_delete_msg)
                .setPositiveButton(R.string.mem_delete_yes, (d, w) -> {
                    AppDatabase.IO.execute(() -> {
                        AlarmScheduler.cancelMemory(app, memory);
                        db.memoryDao().delete(memory);
                    });
                    Toast.makeText(requireContext(), R.string.mem_deleted, Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ------------------------------------------------------------- reminders

    /**
     * Set / change reminder. If the memory's own text mentions a time ("... tomorrow at 10 am"),
     * that time is offered first; otherwise the date and time are picked by hand.
     */
    private void startReminderFlow(final Memory memory) {
        String text = memory.title + (memory.content == null ? "" : " " + memory.content);
        final long found = TimeParser.parse(text).dueMillis;
        if (found > System.currentTimeMillis()) {
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.mem_remind_found_title)
                    .setMessage(getString(R.string.mem_remind_found_msg,
                            DateFormat.format("EEE, d MMM yyyy, h:mm a", found)))
                    .setPositiveButton(R.string.mem_remind_use, (d, w) -> {
                        applyReminder(memory, found);
                        toastReminderSet(found);
                    })
                    .setNeutralButton(R.string.mem_remind_other, (d, w) -> pickReminder(memory))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        } else {
            pickReminder(memory);
        }
    }

    private void pickReminder(final Memory memory) {
        pickDateTime(memory.remindAt, picked -> {
            applyReminder(memory, picked);
            toastReminderSet(picked);
        });
    }

    private void toastReminderSet(long millis) {
        Toast.makeText(requireContext(), getString(R.string.mem_reminder_set,
                DateFormat.format("EEE, d MMM, h:mm a", millis)), Toast.LENGTH_SHORT).show();
    }

    /** Saves the reminder time (0 = none) and sets or cancels the alarm. */
    private void applyReminder(final Memory memory, long millis) {
        final Context app = requireContext().getApplicationContext();
        memory.remindAt = millis;
        AppDatabase.IO.execute(() -> {
            AlarmScheduler.cancelMemory(app, memory);
            db.memoryDao().update(memory);
            AlarmScheduler.scheduleMemory(app, memory);
        });
    }

    private interface TimeCallback {
        void onPicked(long millis);
    }

    /** Date picker followed by a time picker. Only a time in the future is accepted. */
    private void pickDateTime(long initial, final TimeCallback callback) {
        final Calendar c = Calendar.getInstance();
        if (initial > System.currentTimeMillis()) c.setTimeInMillis(initial);
        DatePickerDialog d = new DatePickerDialog(requireContext(), (dp, year, month, day) ->
                new TimePickerDialog(requireContext(), (tp, hour, minute) -> {
                    Calendar picked = Calendar.getInstance();
                    picked.set(year, month, day, hour, minute, 0);
                    picked.set(Calendar.MILLISECOND, 0);
                    if (picked.getTimeInMillis() <= System.currentTimeMillis()) {
                        Toast.makeText(requireContext(), R.string.mem_remind_past, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    callback.onPicked(picked.getTimeInMillis());
                }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE),
                        DateFormat.is24HourFormat(requireContext())).show(),
                c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        d.getDatePicker().setMinDate(System.currentTimeMillis() - 1000);
        d.show();
    }

    /** Opens the add/edit dialog. Pass null to add a new memory. */
    private void showEditDialog(final Memory existing) {
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_edit_memory, null);
        final EditText etTitle = view.findViewById(R.id.etMemTitle);
        final EditText etContent = view.findViewById(R.id.etMemContent);
        final EditText etTag = view.findViewById(R.id.etMemTag);
        final CheckBox cbPinned = view.findViewById(R.id.cbMemPinned);
        final TextView tvRemind = view.findViewById(R.id.tvMemRemind);
        Button btnRemindSet = view.findViewById(R.id.btnMemRemindSet);
        Button btnRemindClear = view.findViewById(R.id.btnMemRemindClear);
        final Context app = requireContext().getApplicationContext();

        // Reminder chosen in this dialog (0 = none). It is only saved when Save is tapped.
        final long[] remind = {existing == null ? 0 : existing.remindAt};
        showRemind(tvRemind, remind[0]);
        btnRemindSet.setOnClickListener(v -> pickDateTime(remind[0], picked -> {
            remind[0] = picked;
            showRemind(tvRemind, picked);
        }));
        btnRemindClear.setOnClickListener(v -> {
            remind[0] = 0;
            showRemind(tvRemind, 0);
        });

        if (existing != null) {
            etTitle.setText(existing.title);
            etTitle.setSelection(etTitle.getText().length());
            etContent.setText(existing.content == null ? "" : existing.content);
            etTag.setText(existing.tag == null ? "" : existing.tag);
            cbPinned.setChecked(existing.pinned);
        } else if (selectedTag != null) {
            etTag.setText(selectedTag); // new memory inherits the tag you are browsing
        }

        final AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(existing == null ? R.string.mem_add : R.string.mem_edit)
                .setView(view)
                .setPositiveButton(R.string.save, null)
                .setNegativeButton(R.string.cancel, null)
                .create();
        dialog.show();

        // Set here so a missing title keeps the dialog open instead of closing it.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String title = etTitle.getText().toString().trim();
            if (title.isEmpty()) {
                Toast.makeText(requireContext(), R.string.mem_title_required, Toast.LENGTH_SHORT).show();
                return;
            }
            String content = etContent.getText().toString().trim();
            String tag = etTag.getText().toString().trim();
            long now = System.currentTimeMillis();

            final Memory m = existing != null ? existing : new Memory();
            m.title = title;
            m.content = content;
            m.tag = tag.isEmpty() ? null : tag;
            m.pinned = cbPinned.isChecked();
            m.updatedAt = now;
            m.remindAt = remind[0];
            if (existing == null) m.createdAt = now;

            AppDatabase.IO.execute(() -> {
                if (existing == null) {
                    m.id = db.memoryDao().insert(m);
                } else {
                    AlarmScheduler.cancelMemory(app, m);
                    db.memoryDao().update(m);
                }
                AlarmScheduler.scheduleMemory(app, m);
            });
            Toast.makeText(requireContext(), R.string.mem_saved, Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        });
    }

    private void showRemind(TextView tv, long millis) {
        if (millis > 0) {
            tv.setText(getString(R.string.mem_reminder_label,
                    DateFormat.format("EEE, d MMM yyyy, h:mm a", millis)));
        } else {
            tv.setText(R.string.mem_reminder_none);
        }
    }
}
