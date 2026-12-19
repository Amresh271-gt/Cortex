package com.amresh.cortex;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;

import org.json.JSONException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Profile: name (used in the greeting), date and time of birth, the life counter, Preferences
 * (theme, accent colour, second reminder, spoken replies) and Data (backup, restore, recycle bin).
 * The life counter only changes when the user taps Update, and it shows when it was last updated.
 */
public class ProfileActivity extends AppCompatActivity {

    private static final int[] NIGHT_MODES = {
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            AppCompatDelegate.MODE_NIGHT_NO,
            AppCompatDelegate.MODE_NIGHT_YES
    };

    /** Choices for the second reminder gap, in minutes. 0 means off. */
    private static final int[] SECOND_GAPS = {0, 10, 15, 30, 45, 60};

    private AppDatabase db;

    private EditText etName;
    private Button btnDate, btnTime;
    private TextView tvDays, tvBreakdown, tvHours, tvStamp;
    private TextView tvThemeValue, tvAccentValue, tvSecondValue, tvSpokenValue;

    /** Birth date chosen on screen (midnight), or 0 when none. */
    private long birthDate;
    /** Time of birth as minutes after midnight, or -1 when not given. */
    private int birthMinutes = -1;

    private final ActivityResultLauncher<String> exportLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/json"), uri -> {
                if (uri != null) doExport(uri);
            });

    private final ActivityResultLauncher<String[]> importLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) doImport(uri);
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.apply(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profile);
        setTitle(R.string.profile_title);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }
        db = AppDatabase.get(this);

        etName = findViewById(R.id.etProfileName);
        btnDate = findViewById(R.id.btnBirthDate);
        btnTime = findViewById(R.id.btnBirthTime);
        tvDays = findViewById(R.id.tvLifeDays);
        tvBreakdown = findViewById(R.id.tvLifeBreakdown);
        tvHours = findViewById(R.id.tvLifeHours);
        tvStamp = findViewById(R.id.tvLifeStamp);

        etName.setText(Prefs.getName(this));

        long birth = Prefs.getBirthMillis(this);
        if (birth > 0) {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(birth);
            if (Prefs.hasBirthTime(this)) {
                birthMinutes = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
            }
            birthDate = ScheduleManager.startOfDay(birth);
        }
        showBirth();
        showLife();

        btnDate.setOnClickListener(v -> pickDate());
        btnTime.setOnClickListener(v -> pickTime());
        findViewById(R.id.btnBirthTimeClear).setOnClickListener(v -> {
            birthMinutes = -1;
            showBirth();
        });
        findViewById(R.id.btnProfileSave).setOnClickListener(v -> {
            save();
            Toast.makeText(this, R.string.profile_saved, Toast.LENGTH_SHORT).show();
            showLife();
        });
        findViewById(R.id.btnLifeUpdate).setOnClickListener(v -> {
            save();
            if (Prefs.getBirthMillis(this) <= 0) {
                Toast.makeText(this, R.string.life_need_birth, Toast.LENGTH_LONG).show();
                return;
            }
            Prefs.setLifeUpdatedAt(this, System.currentTimeMillis());
            showLife();
        });

        buildRows();
        refreshValues();
    }

    // ---------------------------------------------------- preferences + data rows

    private void buildRows() {
        ViewGroup prefs = findViewById(R.id.prefsContainer);
        tvThemeValue = addRow(prefs, R.string.menu_theme_mode, v -> showThemeModeDialog());
        tvAccentValue = addRow(prefs, R.string.menu_accent, v -> showAccentDialog());
        tvSecondValue = addRow(prefs, R.string.menu_second_reminder, v -> showSecondReminderDialog());
        tvSpokenValue = addRow(prefs, R.string.menu_spoken, v -> showSpokenDialog());

        ViewGroup data = findViewById(R.id.dataContainer);
        addRow(data, R.string.menu_backup, v -> {
            String stamp = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
            exportLauncher.launch("Cortex-backup-" + stamp + ".json");
        });
        addRow(data, R.string.menu_restore, v -> importLauncher.launch(new String[]{"*/*"}));
        addRow(data, R.string.menu_bin, v -> startActivity(new Intent(this, BinActivity.class)));
    }

    /** Adds a tappable row (label + current value) and returns its value text. */
    private TextView addRow(ViewGroup parent, int labelRes, View.OnClickListener onClick) {
        View row = getLayoutInflater().inflate(R.layout.item_setting_row, parent, false);
        ((TextView) row.findViewById(R.id.tvRowLabel)).setText(labelRes);
        row.setOnClickListener(onClick);
        parent.addView(row);
        return row.findViewById(R.id.tvRowValue);
    }

    /** Shows the current choice under each preference row. */
    private void refreshValues() {
        int night = Prefs.getNightMode(this);
        String[] modes = {getString(R.string.mode_system), getString(R.string.mode_light), getString(R.string.mode_dark)};
        String modeText = modes[0];
        for (int i = 0; i < NIGHT_MODES.length; i++) {
            if (NIGHT_MODES[i] == night) modeText = modes[i];
        }
        tvThemeValue.setText(modeText);

        String[] accents = accentNames();
        int a = Prefs.getAccent(this);
        tvAccentValue.setText(a >= 0 && a < accents.length ? accents[a] : accents[0]);

        tvSecondValue.setText(Prefs.isSecondReminderOn(this)
                ? getString(R.string.second_after, Prefs.getSecondReminderGapMin(this))
                : getString(R.string.second_off));

        tvSpokenValue.setText(Prefs.isSpokenOn(this) ? R.string.spoken_on : R.string.spoken_off);
    }

    private String[] accentNames() {
        return new String[]{
                getString(R.string.accent_purple), getString(R.string.accent_teal),
                getString(R.string.accent_blue), getString(R.string.accent_orange),
                getString(R.string.accent_pink)
        };
    }

    // ------------------------------------------------------- preference dialogs

    private void showThemeModeDialog() {
        int current = Prefs.getNightMode(this);
        int checked = 0;
        for (int i = 0; i < NIGHT_MODES.length; i++) {
            if (NIGHT_MODES[i] == current) checked = i;
        }
        String[] names = {
                getString(R.string.mode_system), getString(R.string.mode_light), getString(R.string.mode_dark)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.menu_theme_mode)
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    Prefs.setNightMode(this, NIGHT_MODES[which]);
                    d.dismiss();
                    AppCompatDelegate.setDefaultNightMode(NIGHT_MODES[which]); // recreates the screens
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showAccentDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.menu_accent)
                .setSingleChoiceItems(accentNames(), Prefs.getAccent(this), (d, which) -> {
                    Prefs.setAccent(this, which);
                    d.dismiss();
                    recreate(); // the main screen rebuilds itself when you go back to it
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** Choose how long after the first reminder the second one comes (or turn it off). */
    private void showSecondReminderDialog() {
        int current = Prefs.isSecondReminderOn(this) ? Prefs.getSecondReminderGapMin(this) : 0;
        int checked = -1;
        String[] names = new String[SECOND_GAPS.length];
        for (int i = 0; i < SECOND_GAPS.length; i++) {
            int m = SECOND_GAPS[i];
            if (m == 0) {
                names[i] = getString(R.string.second_off);
            } else if (m == Prefs.DEFAULT_SECOND_GAP_MIN) {
                names[i] = getString(R.string.second_after_default, m);
            } else {
                names[i] = getString(R.string.second_after, m);
            }
            if (m == current) checked = i;
        }

        new AlertDialog.Builder(this)
                .setTitle(R.string.menu_second_reminder)
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    int m = SECOND_GAPS[which];
                    if (m == 0) {
                        Prefs.setSecondReminderOn(this, false);
                        Toast.makeText(this, R.string.second_set_off, Toast.LENGTH_SHORT).show();
                    } else {
                        Prefs.setSecondReminderOn(this, true);
                        Prefs.setSecondReminderGapMin(this, m);
                        Toast.makeText(this, getString(R.string.second_set_on, m), Toast.LENGTH_SHORT).show();
                    }
                    d.dismiss();
                    refreshValues();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showSpokenDialog() {
        String[] names = {getString(R.string.spoken_on), getString(R.string.spoken_off)};
        int checked = Prefs.isSpokenOn(this) ? 0 : 1;
        new AlertDialog.Builder(this)
                .setTitle(R.string.menu_spoken)
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    Prefs.setSpokenOn(this, which == 0);
                    d.dismiss();
                    refreshValues();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ------------------------------------------------------------- birth

    private void pickDate() {
        Calendar c = Calendar.getInstance();
        if (birthDate > 0) c.setTimeInMillis(birthDate);
        else c.set(c.get(Calendar.YEAR) - 20, Calendar.JANUARY, 1);
        DatePickerDialog d = new DatePickerDialog(this, (dp, year, month, day) -> {
            Calendar picked = Calendar.getInstance();
            picked.set(year, month, day, 0, 0, 0);
            picked.set(Calendar.MILLISECOND, 0);
            birthDate = picked.getTimeInMillis();
            showBirth();
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        d.getDatePicker().setMaxDate(System.currentTimeMillis());
        d.show();
    }

    private void pickTime() {
        int h = birthMinutes >= 0 ? birthMinutes / 60 : 12;
        int m = birthMinutes >= 0 ? birthMinutes % 60 : 0;
        new TimePickerDialog(this, (tp, hour, minute) -> {
            birthMinutes = hour * 60 + minute;
            showBirth();
        }, h, m, DateFormat.is24HourFormat(this)).show();
    }

    private void showBirth() {
        btnDate.setText(birthDate > 0
                ? DateFormat.format("d MMMM yyyy", birthDate).toString()
                : getString(R.string.profile_set_date));
        if (birthMinutes >= 0) {
            Calendar c = Calendar.getInstance();
            c.set(Calendar.HOUR_OF_DAY, birthMinutes / 60);
            c.set(Calendar.MINUTE, birthMinutes % 60);
            btnTime.setText(DateFormat.format("h:mm a", c).toString());
        } else {
            btnTime.setText(R.string.profile_set_time);
        }
    }

    /** The full birth moment: the chosen date plus the time of birth (midnight if no time was given). */
    private long birthMoment() {
        if (birthDate <= 0) return 0;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(birthDate);
        if (birthMinutes >= 0) {
            c.set(Calendar.HOUR_OF_DAY, birthMinutes / 60);
            c.set(Calendar.MINUTE, birthMinutes % 60);
        }
        return c.getTimeInMillis();
    }

    private void save() {
        Prefs.setName(this, etName.getText().toString());
        Prefs.setBirth(this, birthMoment(), birthMinutes >= 0);
    }

    // ------------------------------------------------------ life counter

    private void showLife() {
        long updatedAt = Prefs.getLifeUpdatedAt(this);
        long birth = Prefs.getBirthMillis(this);
        LifeCounter.Result r = (updatedAt > 0 && birth > 0) ? LifeCounter.compute(birth, updatedAt) : null;

        if (r == null) {
            tvDays.setText(R.string.life_not_updated);
            tvBreakdown.setText("");
            tvHours.setText("");
            tvStamp.setText("");
            return;
        }
        tvDays.setText(getString(R.string.life_days, r.totalDays));
        tvBreakdown.setText(getString(R.string.life_breakdown, r.years, r.months, r.days, r.hours, r.minutes));
        tvHours.setText(getString(R.string.life_hours, r.totalHours));
        tvStamp.setText(getString(R.string.life_last_updated,
                DateFormat.format("d MMM yyyy, h:mm a", updatedAt)));
    }

    // ------------------------------------------------------- backup/restore

    private void doExport(final Uri uri) {
        final Context app = getApplicationContext();
        AppDatabase.IO.execute(() -> {
            try {
                List<Task> all = db.taskDao().getAll();
                List<Memory> memories = db.memoryDao().getAll();
                String json = BackupManager.export(app, all, memories);
                try (OutputStream os = getContentResolver().openOutputStream(uri, "wt")) {
                    if (os == null) throw new IOException("No output stream");
                    os.write(json.getBytes(StandardCharsets.UTF_8));
                }
                toast(getString(R.string.backup_done_mem, all.size(), memories.size()));
            } catch (Exception e) {
                toast(getString(R.string.backup_failed));
            }
        });
    }

    /** Restores a Cortex backup, or a backup made by the old Task Reminder app. */
    private void doImport(final Uri uri) {
        final Context app = getApplicationContext();
        AppDatabase.IO.execute(() -> {
            try {
                String json = readAll(uri);
                final BackupManager.Result r = BackupManager.importJson(app, db, json);
                runOnUiThread(() -> applyRestoredSettings(r));
                toast(getString(R.string.restore_done_mem, r.added, r.skipped, r.memAdded, r.memSkipped));
            } catch (JSONException e) {
                toast(getString(R.string.restore_bad_file));
            } catch (Exception e) {
                toast(getString(R.string.restore_failed));
            }
        });
    }

    private String readAll(Uri uri) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("No input stream");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 5 * 1024 * 1024) throw new IOException("File too large");
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private void applyRestoredSettings(BackupManager.Result r) {
        boolean recreateNeeded = false;
        if (r.userName != null) {
            Prefs.setName(this, r.userName);
            etName.setText(r.userName);
        }
        if (r.accent != null && r.accent != Prefs.getAccent(this)) {
            Prefs.setAccent(this, r.accent);
            recreateNeeded = true;
        }
        if (r.nightMode != null && r.nightMode != Prefs.getNightMode(this)) {
            Prefs.setNightMode(this, r.nightMode);
            AppCompatDelegate.setDefaultNightMode(r.nightMode); // recreates the screens itself
            recreateNeeded = false;
        }
        if (recreateNeeded) recreate();
        else refreshValues();
    }

    private void toast(final String message) {
        runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_LONG).show());
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Keep the name and birth details even if the screen is left without tapping Save.
        save();
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();
        return true;
    }
}
