package com.amresh.cortex;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * One day of the schedule as a simple list. Long press an entry for its options.
 * Entries added by hand get a notification (at their time, or 9:00 am when they have no time).
 */
public class ScheduleDayFragment extends Fragment implements ScheduleAdapter.Listener {

    private static final String ARG_DAY = "day_start";

    private long dayStart;
    private AppDatabase db;

    public static ScheduleDayFragment newInstance(long dayStart) {
        ScheduleDayFragment f = new ScheduleDayFragment();
        Bundle b = new Bundle();
        b.putLong(ARG_DAY, dayStart);
        f.setArguments(b);
        return f;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_schedule_day, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        dayStart = requireArguments().getLong(ARG_DAY);
        db = AppDatabase.get(requireContext());

        TextView tvDate = view.findViewById(R.id.tvScheduleDate);
        final TextView tvEmpty = view.findViewById(R.id.tvScheduleEmpty);
        tvDate.setText(DateFormat.format("EEEE, d MMMM yyyy", dayStart));

        RecyclerView rv = view.findViewById(R.id.rvSchedule);
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        final ScheduleAdapter adapter = new ScheduleAdapter(this);
        rv.setAdapter(adapter);

        db.scheduleDao().observeDay(dayStart).observe(getViewLifecycleOwner(), entries -> {
            adapter.setEntries(entries);
            tvEmpty.setVisibility(entries == null || entries.isEmpty() ? View.VISIBLE : View.GONE);
        });

        view.findViewById(R.id.btnScheduleAdd).setOnClickListener(v -> showEntryDialog(null));
    }

    // ------------------------------------------------------- long press menu

    @Override
    public void onLongPress(final ScheduleEntry entry) {
        final boolean fromTask = entry.taskId > 0;
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();

        labels.add(getString(entry.done ? R.string.schedule_mark_undone : R.string.schedule_mark_done));
        actions.add(() -> toggleDone(entry));

        if (!fromTask) {
            // Entries from a task are edited in the Tasks tab; only hand-made ones are changed here.
            labels.add(getString(R.string.schedule_edit));
            actions.add(() -> showEntryDialog(entry));
            labels.add(getString(R.string.schedule_move));
            actions.add(() -> showMoveDialog(entry));
        }

        labels.add(getString(fromTask ? R.string.schedule_remove : R.string.schedule_remove_entry));
        actions.add(() -> remove(entry));

        new AlertDialog.Builder(requireContext())
                .setTitle(entry.title)
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .show();
    }

    // ------------------------------------------------------------ add / edit

    /** Opens the add/edit dialog. Pass null to add a new entry on this day. */
    private void showEntryDialog(@Nullable final ScheduleEntry existing) {
        final Context app = requireContext().getApplicationContext();
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_add_schedule, null);
        final EditText etTitle = view.findViewById(R.id.etSchedTitle);
        final TextView tvTime = view.findViewById(R.id.tvSchedTime);
        Button btnPick = view.findViewById(R.id.btnSchedPickTime);
        Button btnClear = view.findViewById(R.id.btnSchedClearTime);

        final long[] time = {0};
        if (existing != null) {
            etTitle.setText(existing.title);
            etTitle.setSelection(etTitle.getText().length());
            time[0] = existing.timeMillis;
        }
        showTime(tvTime, time[0]);

        btnPick.setOnClickListener(v -> {
            Calendar c = Calendar.getInstance();
            if (time[0] > 0) c.setTimeInMillis(time[0]);
            new TimePickerDialog(requireContext(), (tp, hour, minute) -> {
                Calendar picked = Calendar.getInstance();
                picked.setTimeInMillis(dayStart);
                picked.set(Calendar.HOUR_OF_DAY, hour);
                picked.set(Calendar.MINUTE, minute);
                picked.set(Calendar.SECOND, 0);
                picked.set(Calendar.MILLISECOND, 0);
                time[0] = picked.getTimeInMillis();
                showTime(tvTime, time[0]);
            }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE),
                    DateFormat.is24HourFormat(requireContext())).show();
        });
        btnClear.setOnClickListener(v -> {
            time[0] = 0;
            showTime(tvTime, 0);
        });

        final AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(existing == null ? R.string.schedule_add_title : R.string.schedule_edit_title)
                .setView(view)
                .setPositiveButton(R.string.save, null)
                .setNegativeButton(R.string.cancel, null)
                .create();
        dialog.show();

        // Set here so an empty title keeps the dialog open.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String title = etTitle.getText().toString().trim();
            if (title.isEmpty()) {
                Toast.makeText(requireContext(), R.string.empty_task, Toast.LENGTH_SHORT).show();
                return;
            }
            final ScheduleEntry e = existing != null ? existing : new ScheduleEntry();
            e.dayStart = dayStart;
            e.timeMillis = time[0];
            e.title = title;
            e.taskId = 0; // added by hand, not in the task list
            AppDatabase.IO.execute(() -> {
                if (existing == null) {
                    e.id = db.scheduleDao().insert(e);
                } else {
                    AlarmScheduler.cancelEntry(app, e);
                    db.scheduleDao().update(e);
                }
                AlarmScheduler.scheduleEntry(app, e);
            });
            dialog.dismiss();
        });
    }

    private void showTime(TextView tv, long millis) {
        if (millis > 0) {
            tv.setText(DateFormat.format("h:mm a", millis));
        } else {
            tv.setText(R.string.schedule_any_time);
        }
    }

    // -------------------------------------------------------- move to a day

    /** Picks another day inside the 7-day window and moves the entry there. */
    private void showMoveDialog(final ScheduleEntry entry) {
        final Context app = requireContext().getApplicationContext();
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(entry.dayStart);
        long today = ScheduleManager.startOfDay(System.currentTimeMillis());

        DatePickerDialog d = new DatePickerDialog(requireContext(), (dp, year, month, day) -> {
            Calendar picked = Calendar.getInstance();
            picked.set(year, month, day, 0, 0, 0);
            picked.set(Calendar.MILLISECOND, 0);
            final long newDay = picked.getTimeInMillis();
            if (newDay == entry.dayStart) return;

            entry.dayStart = newDay;
            if (entry.timeMillis > 0) {
                entry.timeMillis = ScheduleManager.shiftToDay(entry.timeMillis, newDay);
            }
            AppDatabase.IO.execute(() -> {
                AlarmScheduler.cancelEntry(app, entry);
                db.scheduleDao().update(entry);
                AlarmScheduler.scheduleEntry(app, entry);
            });
            Toast.makeText(app, getString(R.string.schedule_moved,
                    DateFormat.format("EEE, d MMM", newDay)), Toast.LENGTH_SHORT).show();
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        d.getDatePicker().setMinDate(today);
        d.getDatePicker().setMaxDate(ScheduleManager.addDays(today, ScheduleManager.DAYS - 1));
        d.show();
    }

    // ---------------------------------------------------------- done / remove

    private void toggleDone(final ScheduleEntry entry) {
        final Context app = requireContext().getApplicationContext();
        final boolean newDone = !entry.done;
        AppDatabase.IO.execute(() -> {
            if (entry.taskId > 0) {
                // The entry mirrors a task, so the task itself is marked (and its reminders follow).
                Task t = db.taskDao().getById(entry.taskId);
                if (t == null) return;
                t.done = newDone;
                db.taskDao().update(t);
                if (newDone) {
                    AlarmScheduler.cancel(app, t);
                } else {
                    AlarmScheduler.schedule(app, t);
                }
            }
            entry.done = newDone;
            db.scheduleDao().update(entry);
            if (entry.taskId == 0) {
                if (newDone) {
                    AlarmScheduler.cancelEntry(app, entry);
                } else {
                    AlarmScheduler.scheduleEntry(app, entry);
                }
            }
        });
    }

    private void remove(final ScheduleEntry entry) {
        final Context app = requireContext().getApplicationContext();
        if (entry.taskId > 0) {
            // Task entry: hide it from the schedule only. The task stays in the task list.
            entry.hidden = true;
            AppDatabase.IO.execute(() -> db.scheduleDao().update(entry));
            Toast.makeText(app, R.string.schedule_removed_task, Toast.LENGTH_SHORT).show();
        } else {
            AppDatabase.IO.execute(() -> {
                AlarmScheduler.cancelEntry(app, entry);
                db.scheduleDao().delete(entry);
            });
            Toast.makeText(app, R.string.schedule_removed, Toast.LENGTH_SHORT).show();
        }
    }
}
