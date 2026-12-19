package com.amresh.cortex;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

/**
 * Fires when a reminder alarm goes off and shows the notification.
 *  - Task: after the FIRST reminder, one second reminder is set if the task is still not done.
 *  - Schedule entry added by hand: the same two reminders.
 *  - Memory: one reminder only, at the time that was told or set.
 */
public class ReminderReceiver extends BroadcastReceiver {

    public static final String CHANNEL_ID = "task_reminders";

    public static void createChannel(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, ctx.getString(R.string.notif_channel),
                    NotificationManager.IMPORTANCE_HIGH);
            ch.enableVibration(true);
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        final int kind = intent.getIntExtra(AlarmScheduler.EXTRA_KIND, AlarmScheduler.KIND_TASK);
        final long id = intent.getLongExtra(AlarmScheduler.EXTRA_ID, 0);
        final String fallbackTitle = intent.getStringExtra(AlarmScheduler.EXTRA_TITLE);
        final boolean repeat = intent.getBooleanExtra(AlarmScheduler.EXTRA_REPEAT, false);
        final Context app = ctx.getApplicationContext();
        final PendingResult result = goAsync();

        AppDatabase.IO.execute(() -> {
            try {
                if (kind == AlarmScheduler.KIND_SCHEDULE) {
                    handleEntry(app, id, fallbackTitle, repeat);
                } else if (kind == AlarmScheduler.KIND_MEMORY) {
                    handleMemory(app, id, fallbackTitle);
                } else {
                    handleTask(app, id, fallbackTitle, repeat);
                }
            } finally {
                result.finish();
            }
        });
    }

    // ----------------------------------------------------------------- task

    private static void handleTask(Context app, long id, String fallbackTitle, boolean repeat) {
        Task t = AppDatabase.get(app).taskDao().getById(id);
        // The task was finished, deleted or removed after this alarm was set: stay quiet.
        if (t == null || t.done || t.deletedAt > 0) return;

        String title = (t.title != null && !t.title.isEmpty())
                ? t.title : (fallbackTitle == null ? "" : fallbackTitle);

        createChannel(app);
        showNotification(app, AlarmScheduler.KIND_TASK, id,
                app.getString(repeat ? R.string.notif_title_again : R.string.notif_title),
                title, title, MainActivity.TAB_TASKS);

        // One second reminder only: it is not repeated again.
        if (!repeat && Prefs.isSecondReminderOn(app)) {
            AlarmScheduler.scheduleRepeat(app, t, secondReminderTime(app));
        }
    }

    // ------------------------------------------------------ schedule entry

    private static void handleEntry(Context app, long id, String fallbackTitle, boolean repeat) {
        ScheduleEntry e = AppDatabase.get(app).scheduleDao().getById(id);
        // Removed, finished, moved to the bin, or it belongs to a task (the task has its own alarm).
        if (e == null || e.taskId > 0 || e.done || e.hidden || e.archivedAt > 0) return;

        String title = (e.title != null && !e.title.isEmpty())
                ? e.title : (fallbackTitle == null ? "" : fallbackTitle);

        createChannel(app);
        showNotification(app, AlarmScheduler.KIND_SCHEDULE, id,
                app.getString(repeat ? R.string.notif_title_schedule_again : R.string.notif_title_schedule),
                title, title, MainActivity.TAB_SCHEDULE);

        if (!repeat && Prefs.isSecondReminderOn(app)) {
            AlarmScheduler.scheduleEntryRepeat(app, e, secondReminderTime(app));
        }
    }

    // --------------------------------------------------------------- memory

    private static void handleMemory(Context app, long id, String fallbackTitle) {
        Memory m = AppDatabase.get(app).memoryDao().getById(id);
        // Deleted, or its reminder was cleared: stay quiet.
        if (m == null || m.remindAt <= 0) return;

        String title = (m.title != null && !m.title.isEmpty())
                ? m.title : (fallbackTitle == null ? "" : fallbackTitle);
        String big = title;
        if (m.content != null && !m.content.trim().isEmpty()) big = title + "\n" + m.content.trim();

        createChannel(app);
        showNotification(app, AlarmScheduler.KIND_MEMORY, id,
                app.getString(R.string.notif_title_memory), title, big, MainActivity.TAB_MEMORY);
        // Memories get one reminder only, no second one.
    }

    // --------------------------------------------------------------- shared

    private static long secondReminderTime(Context app) {
        return System.currentTimeMillis() + Prefs.getSecondReminderGapMin(app) * 60L * 1000L;
    }

    private static void showNotification(Context ctx, int kind, long id, String heading,
                                         String text, String bigText, int tab) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        int code = AlarmScheduler.requestCode(kind, id);

        // Tapping the notification opens the tab it belongs to.
        Intent open = new Intent(ctx, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        open.putExtra(MainActivity.EXTRA_TAB, tab);
        PendingIntent content = PendingIntent.getActivity(ctx, code, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification n = new NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(heading)
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(bigText))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setAutoCancel(true)
                .setContentIntent(content)
                .build();

        NotificationManagerCompat.from(ctx).notify(code, n);
    }
}
