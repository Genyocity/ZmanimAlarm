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
import android.view.View;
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
import java.util.List;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {

    private static final int REQ_PERMISSIONS = 100;
    private static final int REQ_PICK_AUDIO = 200;

    private LocalDate selectedDate = LocalDate.now();
    private LinearLayout zmanimListContainer;
    private TextView dateHeaderText;
    private TextView hebrewDateHeaderText;
    private TextView dstBannerText;
    private TextView locationText;
    private Switch autoGpsSwitch;

    // Collapsible Halakha Yomit section views
    private boolean halakhaExpanded = false;
    private Button halakhaToggleBtn;
    private LinearLayout halakhaContentBox;
    private TextView halakhaTitleView;
    private TextView halakhaHebrewView;
    private TextView halakhaEnglishView;
    private TextView halakhaStatusView;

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
        locBtnRow.setPadding(0, 4, 0, 20);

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

        // Gregorian & Hebrew Date Navigation Bar
        dateHeaderText = new TextView(this);
        dateHeaderText.setTextSize(20f);
        dateHeaderText.setTypeface(null, Typeface.BOLD);
        dateHeaderText.setGravity(Gravity.CENTER);
        root.addView(dateHeaderText);

        hebrewDateHeaderText = new TextView(this);
        hebrewDateHeaderText.setTextSize(16f);
        hebrewDateHeaderText.setTypeface(null, Typeface.BOLD);
        hebrewDateHeaderText.setTextColor(Color.parseColor("#1A237E"));
        hebrewDateHeaderText.setGravity(Gravity.CENTER);
        hebrewDateHeaderText.setPadding(0, 4, 0, 8);
        root.addView(hebrewDateHeaderText);

        LinearLayout dateNavRow = new LinearLayout(this);
        dateNavRow.setOrientation(LinearLayout.HORIZONTAL);
        dateNavRow.setGravity(Gravity.CENTER);
        dateNavRow.setPadding(0, 4, 0, 12);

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

        // Collapsible Halakha Yomit Section (Page-by-Page Mishnah Berurah, 14d back + 30d ahead)
        LinearLayout halakhaCard = new LinearLayout(this);
        halakhaCard.setOrientation(LinearLayout.VERTICAL);
        halakhaCard.setBackgroundColor(Color.parseColor("#FFF8E1"));
        halakhaCard.setPadding(16, 12, 16, 12);
        LinearLayout.LayoutParams halakhaCardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        halakhaCardParams.setMargins(0, 14, 0, 6);
        halakhaCard.setLayoutParams(halakhaCardParams);

        halakhaToggleBtn = new Button(this);
        halakhaToggleBtn.setAllCaps(false);
        halakhaToggleBtn.setTextSize(15f);
        halakhaToggleBtn.setTypeface(null, Typeface.BOLD);
        halakhaToggleBtn.setOnClickListener(v -> {
            halakhaExpanded = !halakhaExpanded;
            refreshHalakhaSection();
        });
        halakhaCard.addView(halakhaToggleBtn);

        halakhaContentBox = new LinearLayout(this);
        halakhaContentBox.setOrientation(LinearLayout.VERTICAL);
        halakhaContentBox.setPadding(12, 12, 12, 8);
        halakhaContentBox.setVisibility(View.GONE);

        halakhaTitleView = new TextView(this);
        halakhaTitleView.setTextSize(16f);
        halakhaTitleView.setTypeface(null, Typeface.BOLD);
        halakhaTitleView.setTextColor(Color.parseColor("#4E342E"));
        halakhaContentBox.addView(halakhaTitleView);

        halakhaHebrewView = new TextView(this);
        halakhaHebrewView.setTextSize(16f);
        halakhaHebrewView.setTextColor(Color.parseColor("#1B1B1B"));
        halakhaHebrewView.setPadding(0, 12, 0, 12);
        halakhaContentBox.addView(halakhaHebrewView);

        halakhaEnglishView = new TextView(this);
        halakhaEnglishView.setTextSize(14f);
        halakhaEnglishView.setTextColor(Color.parseColor("#333333"));
        halakhaEnglishView.setPadding(0, 4, 0, 10);
        halakhaContentBox.addView(halakhaEnglishView);

        halakhaStatusView = new TextView(this);
        halakhaStatusView.setTextSize(12f);
        halakhaStatusView.setTextColor(Color.parseColor("#6D4C41"));
        halakhaContentBox.addView(halakhaStatusView);

        halakhaCard.addView(halakhaContentBox);
        root.addView(halakhaCard);

        // Container for Zmanim cards
        zmanimListContainer = new LinearLayout(this);
        zmanimListContainer.setOrientation(LinearLayout.VERTICAL);
        zmanimListContainer.setPadding(0, 14, 0, 0);
        root.addView(zmanimListContainer);

        setContentView(scrollView);
        requestPermissionsAndFetchLocation(AlarmStorage.isAutoGpsEnabled(this), false);
        checkExactAlarmPermission();
        HalakhaYomitProvider.ensureRollingBufferSynced(this, () -> runOnUiThread(this::refreshHalakhaSection));
        refreshDisplay();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (AlarmStorage.isAutoGpsEnabled(this)) {
            fetchFreshLocation(false);
        }
        HalakhaYomitProvider.ensureRollingBufferSynced(this, () -> runOnUiThread(this::refreshHalakhaSection));
        refreshDisplay();
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopActiveLocationUpdates();
    }

    private void refreshHalakhaSection() {
        HalakhaYomitProvider.DailyHalakha item = HalakhaYomitProvider.getForDate(this, selectedDate);
        String arrow = halakhaExpanded ? "▼ " : "▶ ";
        halakhaToggleBtn.setText(arrow + "Halakha Yomit (Mishnah Berurah — " + item.rangeTag + ")");
        halakhaTitleView.setText(item.referenceTitle);
        halakhaHebrewView.setText(item.hebrewText);
        halakhaEnglishView.setText(item.englishText);
        int cachedCount = HalakhaYomitProvider.getCachedDayCount(this);
        halakhaStatusView.setText(item.isLiveFetched
                ? "Synced from Mishnah Berurah (" + cachedCount + " days cached: 14d back + 30d ahead)"
                : "Offline starter entry (connect online once to sync full sequential Mishnah Berurah)");
        halakhaContentBox.setVisibility(halakhaExpanded ? View.VISIBLE : View.GONE);
    }

    private void refreshDisplay() {
        double lat = AlarmStorage.getLatitude(this);
        double lon = AlarmStorage.getLongitude(this);
        String modeTag = AlarmStorage.isAutoGpsEnabled(this) ? "[Auto-GPS]" : "[Manual Locked]";
        locationText.setText(String.format("%s %.4f, %.4f (%s)", modeTag, lat, lon, ZoneId.systemDefault().getId()));

        DateTimeFormatter dateFmt = DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy");
        dateHeaderText.setText(selectedDate.format(dateFmt));
        hebrewDateHeaderText.setText(HebrewCalendarHelper.formatHebrewDate(selectedDate));

        refreshHalakhaSection();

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

        zmanimListContainer.removeAllViews();
        DateTimeFormatter nextTriggerFmt = DateTimeFormatter.ofPattern("EEE, MMM d 'at' hh:mm:ss a");

        for (Map.Entry<String, ZonedDateTime> entry : daily.asOrderedMap().entrySet()) {
            String zmanKey = entry.getKey();
            ZonedDateTime time = entry.getValue();
            List<AlarmStorage.AlarmConfig> alarms = AlarmStorage.getAlarmsForZman(this, zmanKey);

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(24, 20, 24, 20);
            card.setBackgroundColor(Color.parseColor("#F5F5F5"));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            params.setMargins(0, 0, 0, 18);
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

            for (int i = 0; i < alarms.size(); i++) {
                AlarmStorage.AlarmConfig cfg = alarms.get(i);

                LinearLayout alarmBox = new LinearLayout(this);
                alarmBox.setOrientation(LinearLayout.VERTICAL);
                alarmBox.setBackgroundColor(Color.WHITE);
                alarmBox.setPadding(16, 12, 16, 12);
                LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );
                boxParams.setMargins(0, 10, 0, 4);
                alarmBox.setLayoutParams(boxParams);

                String displayTitle = (cfg.label != null && !cfg.label.trim().isEmpty())
                        ? cfg.label.trim()
                        : ("Alarm #" + (i + 1));

                TextView alarmSummary = new TextView(this);
                if (cfg.enabled) {
                    alarmSummary.setText(displayTitle + " — ON (" + cfg.minutesBefore + "m before)\n"
                            + "Loudness " + cfg.loudnessPercent + "% | Blare " + cfg.blareSeconds
                            + "s | Snooze " + cfg.snoozeMinutes + "m (max " + cfg.maxRepeats + "x)");
                    alarmSummary.setTextColor(Color.parseColor("#0D47A1"));
                } else {
                    alarmSummary.setText(displayTitle + " — OFF (" + cfg.minutesBefore + "m before)");
                    alarmSummary.setTextColor(Color.GRAY);
                }
                alarmBox.addView(alarmSummary);

                if (cfg.enabled) {
                    ZonedDateTime nextTrigger = AlarmScheduler.findNextTriggerTime(this, cfg);
                    TextView nextRunView = new TextView(this);
                    if (nextTrigger != null) {
                        nextRunView.setText("Next ring: " + nextTrigger.format(nextTriggerFmt));
                        nextRunView.setTextColor(Color.parseColor("#2E7D32"));
                    } else {
                        nextRunView.setText("Next ring: No days selected");
                        nextRunView.setTextColor(Color.parseColor("#C62828"));
                    }
                    nextRunView.setTypeface(null, Typeface.BOLD);
                    nextRunView.setPadding(0, 4, 0, 6);
                    alarmBox.addView(nextRunView);
                }

                LinearLayout actionRow = new LinearLayout(this);
                actionRow.setOrientation(LinearLayout.HORIZONTAL);

                Button editBtn = new Button(this);
                editBtn.setText("Edit Alarm");
                editBtn.setOnClickListener(v -> showAlarmConfigDialog(cfg));
                actionRow.addView(editBtn);

                if (alarms.size() > 1) {
                    Button deleteBtn = new Button(this);
                    deleteBtn.setText("Delete");
                    deleteBtn.setTextColor(Color.parseColor("#C62828"));
                    deleteBtn.setOnClickListener(v -> {
                        AlarmScheduler.cancelAlarmById(this, cfg.alarmId);
                        AlarmStorage.deleteAlarm(this, zmanKey, cfg.alarmId);
                        refreshDisplay();
                    });
                    actionRow.addView(deleteBtn);
                }

                alarmBox.addView(actionRow);
                card.addView(alarmBox);
            }

            Button addAlarmBtn = new Button(this);
            addAlarmBtn.setText("+ Add Another Alarm for " + zmanKey);
            addAlarmBtn.setOnClickListener(v -> {
                AlarmStorage.AlarmConfig created = AlarmStorage.addNewAlarm(this, zmanKey);
                showAlarmConfigDialog(created);
            });
            card.addView(addAlarmBtn);

            zmanimListContainer.addView(card);
        }
    }

    private void showAlarmConfigDialog(AlarmStorage.AlarmConfig cfg) {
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

        TextView labelTitle = new TextView(this);
        labelTitle.setText("Custom Alarm Name / Label:");
        labelTitle.setPadding(0, 14, 0, 4);
        layout.addView(labelTitle);

        EditText labelInput = new EditText(this);
        labelInput.setHint("e.g. Wake Up, Put on Tallit, Shema Final Call");
        labelInput.setText(cfg.label != null ? cfg.label : "");
        layout.addView(labelInput);

        EditText minBeforeInput = addLabeledNumberInput(layout, "Minutes before Zman:", cfg.minutesBefore);
        EditText blareSecInput = addLabeledNumberInput(layout, "Blare duration (seconds):", cfg.blareSeconds);
        EditText snoozeMinInput = addLabeledNumberInput(layout, "Minutes between rings/snooze:", cfg.snoozeMinutes);
        EditText maxRepeatsInput = addLabeledNumberInput(layout, "Max number of times it goes off:", cfg.maxRepeats);

        final int[] selectedLoudness = {cfg.loudnessPercent};
        TextView loudnessLabel = new TextView(this);
        loudnessLabel.setText("Blast Loudness Level: " + selectedLoudness[0] + "%");
        loudnessLabel.setPadding(0, 16, 0, 4);
        layout.addView(loudnessLabel);

        SeekBar loudnessSeek = new SeekBar(this);
        loudnessSeek.setMax(90); // 10% to 100%
        loudnessSeek.setProgress(Math.max(0, Math.min(90, selectedLoudness[0] - 10)));
        loudnessSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                selectedLoudness[0] = progress + 10;
                loudnessLabel.setText("Blast Loudness Level: " + selectedLoudness[0] + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        layout.addView(loudnessSeek);

        TextView daysLabel = new TextView(this);
        daysLabel.setText("Days of the Week (Jewish Week: Sun – Sat):");
        daysLabel.setPadding(0, 16, 0, 8);
        layout.addView(daysLabel);

        // Jewish week order: Sun (7), Mon (1), Tue (2), Wed (3), Thu (4), Fri (5), Sat (6)
        String[] dayNames = {
                "Sun (Yom Rishon)",
                "Mon (Yom Sheni)",
                "Tue (Yom Shlishi)",
                "Wed (Yom Revi'i)",
                "Thu (Yom Chamishi)",
                "Fri (Yom Shishi)",
                "Sat (Shabbat)"
        };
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
                .setTitle("Alarm: " + cfg.zmanKey)
                .setView(scroll)
                .setPositiveButton("Save", (dialog, which) -> {
                    Set<Integer> selectedDays = new HashSet<>();
                    for (int i = 0; i < 7; i++) {
                        if (dayBoxes[i].isChecked()) {
                            selectedDays.add(isoDayValues[i]);
                        }
                    }
                    AlarmStorage.AlarmConfig updated = new AlarmStorage.AlarmConfig(
                            cfg.alarmId,
                            cfg.zmanKey,
                            labelInput.getText().toString().trim(),
                            enabledSwitch.isChecked(),
                            parseIntSafe(minBeforeInput.getText().toString(), 15),
                            selectedDays,
                            pendingAudioUri,
                            Math.max(5, parseIntSafe(blareSecInput.getText().toString(), 30)),
                            Math.max(1, parseIntSafe(snoozeMinInput.getText().toString(), 5)),
                            Math.max(1, parseIntSafe(maxRepeatsInput.getText().toString(), 3)),
                            selectedLoudness[0]
                    );
                    AlarmStorage.saveSingleAlarm(this, updated);
                    ZonedDateTime nextTrigger = AlarmScheduler.scheduleNextForAlarm(this, updated);
                    if (updated.enabled && nextTrigger != null) {
                        Toast.makeText(this, "Next ring: " + nextTrigger.format(DateTimeFormatter.ofPattern("EEE MMM d, hh:mm:ss a")), Toast.LENGTH_LONG).show();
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            dlg.getDatePicker().setFirstDayOfWeek(Calendar.SUNDAY);
        }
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
