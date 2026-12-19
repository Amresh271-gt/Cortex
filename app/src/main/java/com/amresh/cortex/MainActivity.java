package com.amresh.cortex;

import android.Manifest;
import android.app.AlarmManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewpager2.adapter.FragmentStateAdapter;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.bottomnavigation.BottomNavigationView;

import java.util.Calendar;
import java.util.List;

/**
 * Cortex main screen: greeting on top, three tabs below (Tasks | Schedule | Memory), switched by
 * tapping the bottom bar or swiping. The only item in the top bar is Profile (settings, backup
 * and the recycle bin are inside it). A small floating button (drag it anywhere) opens the
 * Assistant full screen.
 */
public class MainActivity extends AppCompatActivity {

    /** Extra that tells the screen which tab to open (used by notifications). */
    public static final String EXTRA_TAB = "open_tab";
    public static final int TAB_TASKS = 0;
    public static final int TAB_SCHEDULE = 1;
    public static final int TAB_MEMORY = 2;

    private AppDatabase db;
    private TextView tvGreeting, tvSubtitle;
    private ViewPager2 pager;
    private BottomNavigationView bottomNav;

    /** Accent in use when this screen was built; if it changed in Profile we rebuild on return. */
    private int builtWithAccent;

    private final ActivityResultLauncher<String> notifPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> { });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.apply(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        builtWithAccent = Prefs.getAccent(this);

        db = AppDatabase.get(this);
        ReminderReceiver.createChannel(this);

        // Remove bin items that are older than 15 days.
        AppDatabase.IO.execute(() ->
                db.taskDao().purgeBinOlderThan(System.currentTimeMillis() - AppDatabase.BIN_RETENTION_MILLIS));

        tvGreeting = findViewById(R.id.tvGreeting);
        tvSubtitle = findViewById(R.id.tvSubtitle);

        // "N tasks left" line under the greeting.
        db.taskDao().observeActive().observe(this, this::updateSubtitle);

        setupTabs();
        setupAssistantButton();
        askForPermissions();

        // Past schedules move to the bin and today's tasks are pulled into the schedule.
        final Context app = getApplicationContext();
        AppDatabase.IO.execute(() -> ScheduleManager.sync(app));

        // First start: the name is set up in the profile (it is used in the greeting).
        if (!Prefs.wasNameAsked(this)) {
            Prefs.setNameAsked(this);
            startActivity(new Intent(this, ProfileActivity.class));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Prefs.getAccent(this) != builtWithAccent) {
            recreate(); // accent colour was changed in Profile
            return;
        }
        updateGreeting();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (pager != null) pager.setCurrentItem(requestedTab(), false);
    }

    private int requestedTab() {
        int tab = getIntent() == null ? TAB_TASKS : getIntent().getIntExtra(EXTRA_TAB, TAB_TASKS);
        return tab >= TAB_TASKS && tab <= TAB_MEMORY ? tab : TAB_TASKS;
    }

    // ------------------------------------------------------------------ tabs

    /** Tab order from the user's side: Tasks (left), Schedule (middle), Memory (right). */
    private void setupTabs() {
        pager = findViewById(R.id.pager);
        bottomNav = findViewById(R.id.bottomNav);

        pager.setAdapter(new FragmentStateAdapter((FragmentActivity) this) {
            @NonNull
            @Override
            public Fragment createFragment(int position) {
                switch (position) {
                    case TAB_SCHEDULE:
                        return new ScheduleFragment();
                    case TAB_MEMORY:
                        return new MemoryFragment();
                    default:
                        return new TasksFragment();
                }
            }

            @Override
            public int getItemCount() {
                return 3;
            }
        });

        // Tapping a tab moves the pager ...
        bottomNav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.nav_tasks) {
                pager.setCurrentItem(TAB_TASKS, true);
            } else if (id == R.id.nav_schedule) {
                pager.setCurrentItem(TAB_SCHEDULE, true);
            } else if (id == R.id.nav_memory) {
                pager.setCurrentItem(TAB_MEMORY, true);
            }
            return true;
        });

        // ... and swiping the pager moves the highlighted tab.
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                int id = position == TAB_SCHEDULE ? R.id.nav_schedule
                        : position == TAB_MEMORY ? R.id.nav_memory : R.id.nav_tasks;
                bottomNav.setSelectedItemId(id);
            }
        });

        pager.setCurrentItem(requestedTab(), false);
    }

    // ------------------------------------------------- floating Assistant button

    /**
     * The round button over the screen: a tap opens the Assistant full screen, dragging moves it.
     * Its position is remembered (as a fraction of the screen, so it survives rotation).
     */
    private void setupAssistantButton() {
        final View root = findViewById(R.id.root);
        final View fab = findViewById(R.id.fabAssistant);
        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();

        // Put it back where it was left last time.
        root.post(() -> {
            float fx = Prefs.getFabX(this);
            float fy = Prefs.getFabY(this);
            if (fx >= 0 && fy >= 0) {
                fab.setX(fx * Math.max(0, root.getWidth() - fab.getWidth()));
                fab.setY(fy * Math.max(0, root.getHeight() - fab.getHeight()));
            }
        });

        fab.setOnTouchListener(new View.OnTouchListener() {
            private float downRawX, downRawY, startX, startY;
            private boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = e.getRawX();
                        downRawY = e.getRawY();
                        startX = v.getX();
                        startY = v.getY();
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downRawX;
                        float dy = e.getRawY() - downRawY;
                        if (!dragging && Math.abs(dx) < slop && Math.abs(dy) < slop) return true;
                        dragging = true;
                        float maxX = Math.max(0, root.getWidth() - v.getWidth());
                        float maxY = Math.max(0, root.getHeight() - v.getHeight());
                        v.setX(Math.min(Math.max(0, startX + dx), maxX));
                        v.setY(Math.min(Math.max(0, startY + dy), maxY));
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (dragging) {
                            float freeX = Math.max(1, root.getWidth() - v.getWidth());
                            float freeY = Math.max(1, root.getHeight() - v.getHeight());
                            Prefs.setFabPosition(MainActivity.this, v.getX() / freeX, v.getY() / freeY);
                        } else {
                            v.performClick();
                        }
                        return true;
                    default:
                        return true;
                }
            }
        });
        fab.setOnClickListener(v -> startActivity(new Intent(this, AssistantActivity.class)));
    }

    // ---------------------------------------------------------------- menu

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.menu_profile) {
            startActivity(new Intent(this, ProfileActivity.class));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ------------------------------------------------------ name + greeting

    private void updateGreeting() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        String hello;
        if (hour >= 5 && hour < 12) hello = "Good morning";
        else if (hour >= 12 && hour < 17) hello = "Good afternoon";
        else if (hour >= 17 && hour < 21) hello = "Good evening";
        else hello = "Hello";
        String name = Prefs.getName(this);
        tvGreeting.setText(name.isEmpty() ? hello : hello + ", " + name);
    }

    private void updateSubtitle(List<Task> tasks) {
        int total = tasks == null ? 0 : tasks.size();
        int done = 0;
        if (tasks != null) {
            for (Task t : tasks) if (t.done) done++;
        }
        int left = total - done;
        if (total == 0) {
            tvSubtitle.setText(R.string.subtitle_none);
        } else if (left == 0) {
            tvSubtitle.setText(R.string.subtitle_all_done);
        } else {
            tvSubtitle.setText(getResources().getQuantityString(R.plurals.subtitle_left, left, left));
        }
    }

    // ----------------------------------------------------------- permissions

    private void askForPermissions() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
            if (am != null && !am.canScheduleExactAlarms()) {
                try {
                    startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM));
                } catch (Exception ignored) {
                    // Reminders still work, just not to-the-minute.
                }
            }
        }
    }
}
