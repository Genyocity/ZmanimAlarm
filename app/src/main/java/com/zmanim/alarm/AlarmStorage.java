package com.zmanim.alarm;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class AlarmStorage {

    private static final String PREFS_NAME = "zmanim_alarm_prefs";

    public static class AlarmConfig {
        public final String alarmId;
        public final String zmanKey;
        public String label;
        public boolean enabled;
        public int minutesBefore;
        public Set<Integer> activeDays; // 1 = Monday ... 7 = Sunday
        public String audioUri;
        public int blareSeconds;
        public int snoozeMinutes;
        public int maxRepeats;
        public int loudnessPercent;

        public AlarmConfig(String alarmId, String zmanKey, String label, boolean enabled, int minutesBefore,
                           Set<Integer> activeDays, String audioUri, int blareSeconds,
                           int snoozeMinutes, int maxRepeats, int loudnessPercent) {
            this.alarmId = alarmId;
            this.zmanKey = zmanKey;
            this.label = label == null ? "" : label;
            this.enabled = enabled;
            this.minutesBefore = minutesBefore;
            this.activeDays = activeDays;
            this.audioUri = audioUri == null ? "" : audioUri;
            this.blareSeconds = blareSeconds;
            this.snoozeMinutes = snoozeMinutes;
            this.maxRepeats = maxRepeats;
            this.loudnessPercent = loudnessPercent;
        }
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static void saveLocation(Context context, double lat, double lon) {
        getPrefs(context).edit()
                .putString("lat", String.valueOf(lat))
                .putString("lon", String.valueOf(lon))
                .apply();
    }

    public static double getLatitude(Context context) {
        return Double.parseDouble(getPrefs(context).getString("lat", "40.7128"));
    }

    public static double getLongitude(Context context) {
        return Double.parseDouble(getPrefs(context).getString("lon", "-74.0060"));
    }

    public static void setAutoGpsEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean("auto_gps", enabled).apply();
    }

    public static boolean isAutoGpsEnabled(Context context) {
        return getPrefs(context).getBoolean("auto_gps", true);
    }

    private static Set<Integer> defaultAllDays() {
        Set<Integer> days = new HashSet<>();
        for (int i = 1; i <= 7; i++) days.add(i);
        return days;
    }

    public static List<AlarmConfig> getAlarmsForZman(Context context, String zmanKey) {
        SharedPreferences prefs = getPrefs(context);
        String listKey = "zman_alarm_ids_" + zmanKey;
        String rawIds = prefs.getString(listKey, null);

        List<AlarmConfig> result = new ArrayList<>();

        if (rawIds == null) {
            String legacyPrefix = "alarm_" + zmanKey + "_";
            String defaultId = UUID.randomUUID().toString();
            boolean enabled = prefs.getBoolean(legacyPrefix + "enabled", false);
            int minBefore = prefs.getInt(legacyPrefix + "minutesBefore", 15);
            String audio = prefs.getString(legacyPrefix + "audioUri", "");
            int blare = prefs.getInt(legacyPrefix + "blareSeconds", 30);
            int snooze = prefs.getInt(legacyPrefix + "snoozeMinutes", 5);
            int repeats = prefs.getInt(legacyPrefix + "maxRepeats", 3);
            int loud = prefs.getInt(legacyPrefix + "loudnessPercent", 95);

            Set<String> savedDays = prefs.getStringSet(legacyPrefix + "days", null);
            Set<Integer> activeDays = new HashSet<>();
            if (savedDays != null) {
                for (String s : savedDays) activeDays.add(Integer.parseInt(s));
            } else {
                activeDays = defaultAllDays();
            }

            AlarmConfig initial = new AlarmConfig(defaultId, zmanKey, "", enabled, minBefore,
                    activeDays, audio, blare, snooze, repeats, loud);
            saveSingleAlarm(context, initial);
            prefs.edit().putString(listKey, defaultId).apply();
            result.add(initial);
            return result;
        }

        if (rawIds.trim().isEmpty()) {
            return result;
        }

        String[] ids = rawIds.split(",");
        for (String id : ids) {
            String cleanId = id.trim();
            if (!cleanId.isEmpty()) {
                AlarmConfig cfg = getAlarmById(context, zmanKey, cleanId);
                if (cfg != null) result.add(cfg);
            }
        }
        return result;
    }

    public static AlarmConfig getAlarmById(Context context, String zmanKey, String alarmId) {
        SharedPreferences prefs = getPrefs(context);
        String p = "cfg_" + alarmId + "_";
        if (!prefs.contains(p + "zmanKey") && !prefs.contains(p + "minutesBefore")) {
            return null;
        }
        String label = prefs.getString(p + "label", "");
        boolean enabled = prefs.getBoolean(p + "enabled", false);
        int minutesBefore = prefs.getInt(p + "minutesBefore", 15);
        String audioUri = prefs.getString(p + "audioUri", "");
        int blareSeconds = prefs.getInt(p + "blareSeconds", 30);
        int snoozeMinutes = prefs.getInt(p + "snoozeMinutes", 5);
        int maxRepeats = prefs.getInt(p + "maxRepeats", 3);
        int loudnessPercent = prefs.getInt(p + "loudnessPercent", 95);

        Set<String> savedDays = prefs.getStringSet(p + "days", null);
        Set<Integer> activeDays = new HashSet<>();
        if (savedDays != null) {
            for (String s : savedDays) activeDays.add(Integer.parseInt(s));
        } else {
            activeDays = defaultAllDays();
        }

        return new AlarmConfig(alarmId, zmanKey, label, enabled, minutesBefore,
                activeDays, audioUri, blareSeconds, snoozeMinutes, maxRepeats, loudnessPercent);
    }

    public static void saveSingleAlarm(Context context, AlarmConfig config) {
        Set<String> dayStrings = new HashSet<>();
        for (Integer d : config.activeDays) {
            dayStrings.add(String.valueOf(d));
        }
        String p = "cfg_" + config.alarmId + "_";
        getPrefs(context).edit()
                .putString(p + "zmanKey", config.zmanKey)
                .putString(p + "label", config.label == null ? "" : config.label)
                .putBoolean(p + "enabled", config.enabled)
                .putInt(p + "minutesBefore", config.minutesBefore)
                .putStringSet(p + "days", dayStrings)
                .putString(p + "audioUri", config.audioUri == null ? "" : config.audioUri)
                .putInt(p + "blareSeconds", config.blareSeconds)
                .putInt(p + "snoozeMinutes", config.snoozeMinutes)
                .putInt(p + "maxRepeats", config.maxRepeats)
                .putInt(p + "loudnessPercent", config.loudnessPercent)
                .apply();

        SharedPreferences prefs = getPrefs(context);
        String listKey = "zman_alarm_ids_" + config.zmanKey;
        String rawIds = prefs.getString(listKey, "");
        List<String> idList = new ArrayList<>();
        if (rawIds != null && !rawIds.trim().isEmpty()) {
            for (String s : rawIds.split(",")) {
                if (!s.trim().isEmpty()) idList.add(s.trim());
            }
        }
        if (!idList.contains(config.alarmId)) {
            idList.add(config.alarmId);
            prefs.edit().putString(listKey, String.join(",", idList)).apply();
        }
    }

    public static AlarmConfig addNewAlarm(Context context, String zmanKey) {
        String newId = UUID.randomUUID().toString();
        AlarmConfig created = new AlarmConfig(newId, zmanKey, "", false, 15,
                defaultAllDays(), "", 30, 5, 3, 95);
        saveSingleAlarm(context, created);
        return created;
    }

    public static void deleteAlarm(Context context, String zmanKey, String alarmId) {
        SharedPreferences prefs = getPrefs(context);
        String listKey = "zman_alarm_ids_" + zmanKey;
        String rawIds = prefs.getString(listKey, "");
        List<String> updated = new ArrayList<>();
        if (rawIds != null && !rawIds.trim().isEmpty()) {
            for (String s : rawIds.split(",")) {
                String clean = s.trim();
                if (!clean.isEmpty() && !clean.equals(alarmId)) {
                    updated.add(clean);
                }
            }
        }
        String p = "cfg_" + alarmId + "_";
        prefs.edit()
                .putString(listKey, String.join(",", updated))
                .remove(p + "zmanKey")
                .remove(p + "label")
                .remove(p + "enabled")
                .remove(p + "minutesBefore")
                .remove(p + "days")
                .remove(p + "audioUri")
                .remove(p + "blareSeconds")
                .remove(p + "snoozeMinutes")
                .remove(p + "maxRepeats")
                .remove(p + "loudnessPercent")
                .apply();
    }
}
