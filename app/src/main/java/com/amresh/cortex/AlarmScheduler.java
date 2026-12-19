package com.amresh.cortex;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Sets and cancels the reminder alarms. Three kinds of reminder exist:
 * a task (first reminder at its due time, plus one second reminder if still not done),
 * a schedule entry added by hand (same two reminders), and a memory (one reminder only).
 * See ReminderReceiver for what happens when an alarm fires.
 */
public class AlarmScheduler {

    public static final String EXTRA_ID = "task_id";
    public static final String EXTRA_TITLE = "task_title";
    public static final String EXTRA_REPEAT = "is_repeat";
    public static final String EXTRA_KIND = "kind";

    public static final int KIND_TASK = 0;
    public static final int KIND_SCHEDULE = 1;
    public static final int KIND_MEMORY = 2;

    /** The second reminder uses a different action so it is a separate alarm from the first. */
    private static final String ACTION_REPEAT = "com.amresh.cortex.REPEAT_REMINDER";

    /**
     * Each kind gets its own range of request codes so alarms never clash:
     * tasks keep their id (as in earlier versions), schedule entries use even negative
     * numbers and memories use odd negative numbers.
     */
    public static int requestCode(int kind, long id) {
        switch (kind) {
            case KIND_SCHEDULE:
                return -(int) (id * 2);
            case KIND_MEMORY:
                return -(int) (id * 2 + 1);
            default:
                return (int) id;
        }
    }

    private static PendingIntent pendingIntent(Context ctx, int kind, long id, String title,
                                               boolean repeat, int extraFlags) {
        Intent i = new Intent(ctx, ReminderReceiver.class);
        if (repeat) i.setAction(ACTION_REPEAT);
        i.putExtra(EXTRA_KIND, kind);
        i.putExtra(EXTRA_ID, id);
        i.putExtra(EXTRA_TITLE, title);
        i.putExtra(EXTRA_REPEAT, repeat);
        return PendingIntent.getBroadcast(ctx, requestCode(kind, id), i,
                PendingIntent.FLAG_IMMUTABLE | extraFlags);
    }

    private static void set(Context ctx, int kind, long id, String title,
                            long triggerMillis, boolean repeat) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = pendingIntent(ctx, kind, id, title, repeat,
                PendingIntent.FLAG_UPDATE_CURRENT);

        boolean exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms();
        if (exactAllowed) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi);
        } else {
            // Exact-alarm permission not granted: still fire, just possibly a few minutes late.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi);
        }
    }

    private static void cancel(Context ctx, int kind, long id, String title) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        am.cancel(pendingIntent(ctx, kind, id, title, false, PendingIntent.FLAG_UPDATE_CURRENT));
        am.cancel(pendingIntent(ctx, kind, id, title, true, PendingIntent.FLAG_UPDATE_CURRENT));
    }

    // ----------------------------------------------------------------- tasks

    /** First reminder, at the task's due time. */
    public static void schedule(Context ctx, Task task) {
        if (task.dueMillis <= System.currentTimeMillis() || task.done) return;
        set(ctx, KIND_TASK, task.id, task.title, task.dueMillis, false);
    }

    /** Second reminder, at the given time. */
    public static void scheduleRepeat(Context ctx, Task task, long triggerMillis) {
        if (task.done || task.deletedAt > 0) return;
        set(ctx, KIND_TASK, task.id, task.title, triggerMillis, true);
    }

    /** Cancels both the first and the second reminder of a task. */
    public static void cancel(Context ctx, Task task) {
        cancel(ctx, KIND_TASK, task.id, task.title);
    }

    // ------------------------------------------------- schedule entries (manual)

    /**
     * First reminder of an entry the user added by hand: at its time, or at 9:00 am of its day
     * when it has no time. Entries that come from a task are skipped, the task has its own reminder.
     */
    public static void scheduleEntry(Context ctx, ScheduleEntry e) {
        if (e.taskId > 0 || e.done || e.hidden || e.archivedAt > 0) return;
        long at = ScheduleManager.reminderTime(e);
        if (at <= System.currentTimeMillis()) return;
        set(ctx, KIND_SCHEDULE, e.id, e.title, at, false);
    }

    public static void scheduleEntryRepeat(Context ctx, ScheduleEntry e, long triggerMillis) {
        if (e.taskId > 0 || e.done || e.hidden || e.archivedAt > 0) return;
        set(ctx, KIND_SCHEDULE, e.id, e.title, triggerMillis, true);
    }

    /** Cancels both the first and the second reminder of a schedule entry. */
    public static void cancelEntry(Context ctx, ScheduleEntry e) {
        cancel(ctx, KIND_SCHEDULE, e.id, e.title);
    }

    // ---------------------------------------------------------------- memories

    /** One reminder at the time that was told or set. Nothing is scheduled without a future time. */
    public static void scheduleMemory(Context ctx, Memory m) {
        if (m.remindAt <= System.currentTimeMillis()) return;
        set(ctx, KIND_MEMORY, m.id, m.title, m.remindAt, false);
    }

    public static void cancelMemory(Context ctx, Memory m) {
        cancel(ctx, KIND_MEMORY, m.id, m.title);
    }
}
