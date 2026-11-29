package com.zmanim.alarm;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.zone.ZoneOffsetTransition;
import java.util.Calendar;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {

    private static final int REQ_PERMISSIONS = 100;
    private static final int REQ_PICK_AUDIO = 200;

    private LocalDate selectedDate = LocalDate.now();
    private LinearLayout zmanimListContainer;
    private TextView dateHeaderText;
    private TextView dstBannerText;
    private TextView locationText;
    private Switch autoGpsSwitch;

    private String pendingAudioUri = "";
    private TextView pendingAudioLabel;
    private LocationListener activeListener;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scrollView = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 32, 32, 48);
        scrollView.addView(root);

        // Location Bar & Auto-GPS Toggle
        locationText = new TextView(this);
        locationText.setTextSize(14f);
        locationText.setTextColor(Color.DKGRAY);
        root.addView(locationText);

        autoGpsSwitch = new Switch(this);
        autoGpsSwitch.setText("Auto-Update GPS when opening app");
        autoGpsSwitch.setChecked(AlarmStorage.isAutoGpsEnabled(this));
        autoGpsSwitch.setPadding(0, 8, 0, 8);
        autoGpsSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            AlarmStorage.setAutoGpsEnabled(this, isChecked);
            refreshDisplay();
            if (isChecked) {
                requestPermissionsAndFetchLocation(true, true);
            }
        });
        root.addView(autoGpsSwitch);

        LinearLayout locBtnRow = new LinearLayout(this);
        locBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        locBtnRow.setPadding(0, 4, 0, 24);

        Button gpsBtn = new Button(this);
        gpsBtn.setText("Refresh GPS Now");
        gpsBtn.setOnClickListener(v -> {
            AlarmStorage.setAutoGpsEnabled(this, true);
            autoGpsSwitch.setChecked(true);
            requestPermissionsAndFetchLocation(true, true);
        });
        locBtnRow.addView(gpsBtn);

        Button manualLocBtn = new Button(this);
        manualLocBtn.setText("Set Manual Lat/Lon");
        manualLocBtn.setOnClickListener(v -> showManualLocationDialog());
        locBtnRow.addView(manualLocBtn);
        root.addView(locBtnRow);

        // Date Navigation Bar (allows looking a full calendar year+ ahead)
        dateHeaderText = new TextView(this);
        dateHeaderText.setTextSize(20f);
        dateHeaderText.setTypeface(null, Typeface.BOLD);
        dateHeaderText.setGravity(Gravity.CENTER);
        root.addView(dateHeaderText);

        LinearLayout dateNavRow = new LinearLayout(this);
        dateNavRow.setOrientation(LinearLayout.HORIZONTAL);
        dateNavRow.setGravity(Gravity.CENTER);
        dateNavRow.setPadding(0, 8, 0, 12);

        Button prevDayBtn = new Button(this);
        prevDayBtn.setText("< Prev");
        prevDayBtn.setOnClickListener(v -> {
            selectedDate = selectedDate.minusDays(1);
            refreshDisplay();
        });
        dateNavRow.addView(prevDayBtn);

        Button pickDateBtn = new Button(this);
        pickDateBtn.setText("Pick Date (1 Yr+)");
        pickDateBtn.setOnClickListener(v -> showDatePicker());
        dateNavRow.addView(pickDateBtn);

        Button todayBtn = new Button(this);
        todayBtn.setText("Today");
        todayBtn.setOnClickListener(v -> {
            selectedDate = LocalDate.now();
            refreshDisplay();
        });
        dateNavRow.addView(todayBtn);

        Button nextDayBtn = new Button(this);
        nextDayBtn.setText("Next >");
        nextDayBtn.setOnClickListener(v -> {
            selectedDate = selectedDate.plusDays(1);
            refreshDisplay();
        });
        dateNavRow.addView(nextDayBtn);
        root.addView(dateNavRow);

        // Clock Change / DST Indicator
        dstBannerText = new TextView(this);
        dstBannerText.setTextSize(14f);
        dstBannerText.setPadding(16, 12, 16, 12);
        dstBannerText.setBackgroundColor(Color.parseColor("#E3F2FD"));
        dstBannerText.setTextColor(Color.parseColor("#0D47A1"));
        root.addView(dstBannerText);

        // Container for Zmanim cards
        zmanimListContainer = new LinearLayout(this);
        zmanimListContainer.setOrientation(LinearLayout.VERTICAL);
        zmanimListContainer.setPadding(0, 20, 0, 0);
        root.addView(zmanimListContainer);

        setContentView(scrollView);
        requestPermissionsAndFetchLocation(AlarmStorage.isAutoGpsEnabled(this), false);
        checkExactAlarmPermission();
        refreshDisplay();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (AlarmStorage.isAutoGpsEnabled(this)) {
            fetchFreshLocation(false);
        }
        refreshDisplay();
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopActiveLocationUpdates();
    }

    private void refreshDisplay() {
        double lat = AlarmStorage.getLatitude(this);
        double lon = AlarmStorage.getLongitude(this);
        String modeTag = AlarmStorage.isAutoGpsEnabled(this) ? "[Auto-GPS]" : "[Manual Locked]";
        locationText.setText(String.format("%s %.4f, %.4f (%s)", modeTag, lat, lon, ZoneId.systemDefault().getId()));

        DateTimeFormatter dateFmt = DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy");
        dateHeaderText.setText(selectedDate.format(dateFmt));

        ZoneId zoneId = ZoneId.systemDefault();
        ZmanimCalculator.DailyZmanim daily = ZmanimCalculator.calculate(selectedDate, lat, lon, zoneId);

        ZonedDateTime dayStart = selectedDate.atStartOfDay(zoneId);
        ZonedDateTime dayEnd = selectedDate.plusDays(1).atStartOfDay(zoneId);
        ZoneOffsetTransition nextTrans = zoneId.getRules().nextTransition(dayStart.toInstant());
        String dstStatus = daily.isDst ? "Daylight Saving Time (Active)" : "Standard Time";
        if (nextTrans != null && nextTrans.getInstant().isBefore(dayEnd.toInstant())) {
            int mins = (nextTrans.getOffsetAfter().getTotalSeconds() - nextTrans.getOffsetBefore().getTotalSeconds()) / 60;
            dstBannerText.setText("CLOCK CHANGE ON THIS DATE (" + (mins > 0 ? "+" : "") + mins + " min) | " + dstStatus);
            dstBannerText.setBackgroundColor(Color.parseColor("#FFF3E0"));
            dstBannerText.setTextColor(Color.parseColor("#E65100"));
        } else if (nextTrans != null) {
            LocalDate transDate = nextTrans.getDateTimeBefore().toLocalDate();
            dstBannerText.setText(dstStatus + " | Next clock change: " + transDate.format(DateTimeFormatter.ofPattern("MMM d, yyyy")));
            dstBannerText.setBackgroundColor(Color.parseColor("#E3F2FD"));
            dstBannerText.setTextColor(Color.parseColor("#0D47A1"));
        } else {
            dstBannerText.setText(dstStatus);
        }

        DateTimeFormatter nextAlarmFmt = DateTimeFormatter.ofPattern("EEE, MMM d 'at' hh:mm:ss a");

        zmanimListContainer.removeAllViews();
        for (Map.Entry<String, ZonedDateTime> entry : daily.asOrderedMap().entrySet()) {
            String zmanKey = entry.getKey();
            ZonedDateTime time = entry.getValue();
            AlarmStorage.AlarmConfig cfg = AlarmStorage.getAlarmConfig(this, zmanKey);

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(24, 20, 24, 20);
            card.setBackgroundColor(Color.parseColor("#F5F5F5"));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            params.setMargins(0, 0, 0, 16);
            card.setLayoutParams(params);

            LinearLayout topRow = new LinearLayout(this);
            topRow.setOrientation(LinearLayout.HORIZONTAL);

            TextView nameView = new TextView(this);
            nameView.setText(zmanKey);
            nameView.setTextSize(16f);
            nameView.setTypeface(null, Typeface.BOLD);
            nameView.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            topRow.addView(nameView);

            TextView timeView = new TextView(this);
            timeView.setText(ZmanimCalculator.formatTime(time));
            timeView.setTextSize(17f);
            timeView.setTypeface(null, Typeface.BOLD);
            timeView.setTextColor(Color.parseColor("#1B5E20"));
            topRow.addView(timeView);
            card.addView(topRow);

            TextView alarmSummary = new TextView(this);
            if (cfg.enabled) {
                ZonedDateTime nextTrigger = AlarmScheduler.getNextTriggerTime(this, zmanKey);
                String nextStr = (nextTrigger != null)
                        ? "Next ring: " + nextTrigger.format(nextAlarmFmt)
                        : "No active days selected";
                alarmSummary.setText("Alarm ON (" + cfg.minutesBefore + "m before | Blast " + cfg.volumePercent + "% | "
                        + cfg.blareSeconds + "s | Snooze " + cfg.snoozeMinutes + "m, max " + cfg.maxRepeats + "x)\n" + nextStr);
                alarmSummary.setTextColor(Color.parseColor("#0D47A1"));
            } else {
                alarmSummary.setText("Alarm OFF");
                alarmSummary.setTextColor(Color.GRAY);
            }
            alarmSummary.setPadding(0, 6, 0, 10);
            card.addView(alarmSummary);

            Button configBtn = new Button(this);
            configBtn.setText("Configure Alarm");
            configBtn.setOnClickListener(v -> showAlarmConfigDialog(zmanKey));
            card.addView(configBtn);

            zmanimListContainer.addView(card);
        }
    }

    private void showAlarmConfigDialog(String zmanKey) {
        AlarmStorage.AlarmConfig cfg = AlarmStorage.getAlarmConfig(this, zmanKey);
        pendingAudioUri = cfg.audioUri;

        ScrollView scroll = new ScrollView(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(36, 24, 36, 24);
        scroll.addView(layout);

        Switch enabledSwitch = new Switch(this);
        enabledSwitch.setText("Enable Alarm");
        enabledSwitch.setChecked(cfg.enabled);
        layout.addView(enabledSwitch);

        EditText minBeforeInput = addLabeledNumberInput(layout, "Minutes before Zman:", cfg.minutesBefore);

        // Blast Loudness Level (10% - 100%, default 95%)
        TextView volumeLabel = new TextView(this);
        volumeLabel.setText("Blast Loudness Level: " + cfg.volumePercent + "%");
        volumeLabel.setPadding(0, 16, 0, 4);
        layout.addView(volumeLabel);

        SeekBar volumeBar = new SeekBar(this);
        volumeBar.setMax(90); // 0..90 mapped to 10%..100%
        volumeBar.setProgress(Math.max(0, Math.min(90, cfg.volumePercent - 10)));
        volumeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                volumeLabel.setText("Blast Loudness Level: " + (progress + 10) + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        layout.addView(volumeBar);

        EditText blareSecInput = addLabeledNumberInput(layout, "Blare duration (seconds):", cfg.blareSeconds);
        EditText snoozeMinInput = addLabeledNumberInput(layout, "Minutes between rings/snooze:", cfg.snoozeMinutes);
        EditText maxRepeatsInput = addLabeledNumberInput(layout, "Max number of times it goes off:", cfg.maxRepeats);

        TextView daysLabel = new TextView(this);
        daysLabel.setText("Days of the Week (Sun - Sat):");
        daysLabel.setPadding(0, 16, 0, 8);
        layout.addView(daysLabel);

        // Jewish week order: Sunday (7) through Shabbat / Saturday (6)
        String[] dayNames = {"Sun (Yom Rishon)", "Mon (Yom Sheni)", "Tue (Yom Shlishi)",
                "Wed (Yom Revi'i)", "Thu (Yom Chamishi)", "Fri (Erev Shabbat)", "Sat (Shabbat)"};
        int[] isoDayValues = {7, 1, 2, 3, 4, 5, 6};
        CheckBox[] dayBoxes = new CheckBox[7];
        LinearLayout daysRow = new LinearLayout(this);
        daysRow.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < 7; i++) {
            CheckBox cb = new CheckBox(this);
            cb.setText(dayNames[i]);
            cb.setChecked(cfg.activeDays.contains(isoDayValues[i]));
            dayBoxes[i] = cb;
            daysRow.addView(cb);
        }
        layout.addView(daysRow);

        pendingAudioLabel = new TextView(this);
        pendingAudioLabel.setText(pendingAudioUri.isEmpty() ? "Sound: Default System Alarm" : "Sound: Custom Audio Selected");
        pendingAudioLabel.setPadding(0, 16, 0, 8);
        layout.addView(pendingAudioLabel);

        Button pickMp3Btn = new Button(this);
        pickMp3Btn.setText("Choose MP3 / Audio File from Phone");
        pickMp3Btn.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("audio/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(intent, REQ_PICK_AUDIO);
        });
        layout.addView(pickMp3Btn);

        new AlertDialog.Builder(this)
                .setTitle("Alarm: " + zmanKey)
                .setView(scroll)
                .setPositiveButton("Save", (dialog, which) -> {
                    Set<Integer> selectedDays = new HashSet<>();
                    for (int i = 0; i < 7; i++) {
                        if (dayBoxes[i].isChecked()) selectedDays.add(isoDayValues[i]);
                    }
                    int chosenVolume = volumeBar.getProgress() + 10;
                    AlarmStorage.AlarmConfig updated = new AlarmStorage.AlarmConfig(
                            zmanKey,
                            enabledSwitch.isChecked(),
                            parseIntSafe(minBeforeInput.getText().toString(), 15),
                            selectedDays,
                            pendingAudioUri,
                            Math.max(5, parseIntSafe(blareSecInput.getText().toString(), 30)),
                            Math.max(1, parseIntSafe(snoozeMinInput.getText().toString(), 5)),
                            Math.max(1, parseIntSafe(maxRepeatsInput.getText().toString(), 3)),
                            chosenVolume
                    );
                    AlarmStorage.saveAlarmConfig(this, updated);
                    ZonedDateTime nextTrigger = AlarmScheduler.scheduleNextForZman(this, zmanKey);
                    if (updated.enabled && nextTrigger != null) {
                        Toast.makeText(this, "Next alarm: " + nextTrigger.format(DateTimeFormatter.ofPattern("EEE MMM d, hh:mm:ss a")), Toast.LENGTH_LONG).show();
                    }
                    refreshDisplay();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private EditText addLabeledNumberInput(LinearLayout parent, String label, int defaultVal) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setPadding(0, 12, 0, 4);
        parent.addView(tv);

        EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setText(String.valueOf(defaultVal));
        parent.addView(et);
        return et;
    }

    private int parseIntSafe(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_AUDIO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            pendingAudioUri = uri.toString();
            if (pendingAudioLabel != null) {
                pendingAudioLabel.setText("Sound: " + uri.getLastPathSegment());
            }
        }
    }

    private void showDatePicker() {
        DatePickerDialog dlg = new DatePickerDialog(
                this,
                (view, year, month, dayOfMonth) -> {
                    selectedDate = LocalDate.of(year, month + 1, dayOfMonth);
                    refreshDisplay();
                },
                selectedDate.getYear(),
                selectedDate.getMonthValue() - 1,
                selectedDate.getDayOfMonth()
        );
        dlg.getDatePicker().setFirstDayOfWeek(Calendar.SUNDAY);
        dlg.show();
    }

    private void showManualLocationDialog() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(36, 24, 36, 24);

        EditText latInput = new EditText(this);
        latInput.setHint("Latitude (e.g. 40.7128)");
        latInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        latInput.setText(String.valueOf(AlarmStorage.getLatitude(this)));
        layout.addView(latInput);

        EditText lonInput = new EditText(this);
        lonInput.setHint("Longitude (e.g. -74.0060)");
        lonInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        lonInput.setText(String.valueOf(AlarmStorage.getLongitude(this)));
        layout.addView(lonInput);

        new AlertDialog.Builder(this)
                .setTitle("Set Custom / Travel Location")
                .setView(layout)
                .setPositiveButton("Save & Lock Location", (d, w) -> {
                    try {
                        double lat = Double.parseDouble(latInput.getText().toString());
                        double lon = Double.parseDouble(lonInput.getText().toString());
                        stopActiveLocationUpdates();
                        AlarmStorage.setAutoGpsEnabled(this, false);
                        autoGpsSwitch.setChecked(false);
                        AlarmStorage.saveLocation(this, lat, lon);
                        AlarmScheduler.rescheduleAll(this);
                        refreshDisplay();
                    } catch (Exception e) {
                        Toast.makeText(this, "Invalid numbers", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void requestPermissionsAndFetchLocation(boolean shouldFetchGps, boolean userTriggered) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.POST_NOTIFICATIONS
            }, REQ_PERMISSIONS);
        } else {
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
            }, REQ_PERMISSIONS);
        }
        if (shouldFetchGps) {
            fetchFreshLocation(userTriggered);
        }
    }

    private void fetchFreshLocation(boolean userTriggered) {
        if (!AlarmStorage.isAutoGpsEnabled(this)) return;
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            if (userTriggered) {
                Toast.makeText(this, "Location permission not granted", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return;

        boolean gpsEnabled = lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
        boolean netEnabled = lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        if (!gpsEnabled && !netEnabled) {
            if (userTriggered) {
                Toast.makeText(this, "Turn on Location Services in phone settings", Toast.LENGTH_LONG).show();
            }
            return;
        }

        if (userTriggered) {
            Toast.makeText(this, "Updating location...", Toast.LENGTH_SHORT).show();
        }

        Location bestCached = null;
        Location gpsCached = gpsEnabled ? lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) : null;
        Location netCached = netEnabled ? lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) : null;
        if (gpsCached != null && netCached != null) {
            bestCached = gpsCached.getTime() >= netCached.getTime() ? gpsCached : netCached;
        } else {
            bestCached = gpsCached != null ? gpsCached : netCached;
        }
        if (bestCached != null) {
            applyNewLocation(bestCached, false);
        }

        stopActiveLocationUpdates();
        activeListener = new LocationListener() {
            @Override
            public void onLocationChanged(Location freshLoc) {
                if (freshLoc != null && AlarmStorage.isAutoGpsEnabled(MainActivity.this)) {
                    applyNewLocation(freshLoc, userTriggered);
                    stopActiveLocationUpdates();
                }
            }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
            @Override public void onProviderEnabled(String provider) {}
            @Override public void onProviderDisabled(String provider) {}
        };

        try {
            if (netEnabled) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0L, 0f, activeListener, Looper.getMainLooper());
            }
            if (gpsEnabled) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, activeListener, Looper.getMainLooper());
            }
        } catch (Exception ignored) {
        }
    }

    private void applyNewLocation(Location loc, boolean showToast) {
        AlarmStorage.saveLocation(this, loc.getLatitude(), loc.getLongitude());
        AlarmScheduler.rescheduleAll(this);
        refreshDisplay();
        if (showToast) {
            Toast.makeText(this, String.format("Location Updated (%.4f, %.4f)", loc.getLatitude(), loc.getLongitude()), Toast.LENGTH_SHORT).show();
        }
    }

    private void stopActiveLocationUpdates() {
        if (activeListener != null) {
            LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (lm != null) {
                try {
                    lm.removeUpdates(activeListener);
                } catch (Exception ignored) {
                }
            }
            activeListener = null;
        }
    }

    private void checkExactAlarmPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(Context.ALARM_SERVICE);
            if (am != null && !am.canScheduleExactAlarms()) {
                Intent intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                startActivity(intent);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (AlarmStorage.isAutoGpsEnabled(this)) {
            fetchFreshLocation(true);
        }
    }
}
