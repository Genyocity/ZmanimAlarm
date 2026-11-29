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
        public boolean enabled;
        public int minutesBefore;
        public Set<Integer> activeDays; // 1 = Monday ... 7 = Sunday (java.time.DayOfWeek)
        public String audioUri;         // Content URI for MP3/audio on device, or empty for default
        public int blareSeconds;        // How long alarm rings each time (loud)
        public int snoozeMinutes;       // Minutes between repeats/snoozes
        public int maxRepeats;          // Max number of times alarm can go off
        public int volumePercent;       // Loudness level 10..100 (default 95)

        public AlarmConfig(String alarmId, String zmanKey, boolean enabled, int minutesBefore, Set<Integer> activeDays,
                           String audioUri, int blareSeconds, int snoozeMinutes, int maxRepeats, int volumePercent) {
            this.alarmId = alarmId;
            this.zmanKey = zmanKey;
            this.enabled = enabled;
            this.minutesBefore = minutesBefore;
            this.activeDays = activeDays;
            this.audioUri = audioUri;
            this.blareSeconds = blareSeconds;
            this.snoozeMinutes = snoozeMinutes;
            this.maxRepeats = maxRepeats;
            this.volumePercent = volumePercent;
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
        return Double.parseDouble(getPrefs(context).getString("lat", "40.7128")); // Default NYC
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
        String listKey = "alarm_ids_" + zmanKey;
        String rawIds = prefs.getString(listKey, null);

        List<AlarmConfig> result = new ArrayList<>();
        if (rawIds == null) {
            // Migrate legacy single-alarm data if present, otherwise create 1 default alarm
            String defaultId = "default";
            String legacyPrefix = "alarm_" + zmanKey + "_";
            if (prefs.contains(legacyPrefix + "enabled")) {
                AlarmConfig migrated = readConfigByPrefix(prefs, defaultId, zmanKey, legacyPrefix);
                saveAlarmConfig(context, migrated);
                result.add(migrated);
            } else {
                AlarmConfig initial = new AlarmConfig(defaultId, zmanKey, false, 15, defaultAllDays(), "", 30, 5, 3, 95);
                saveAlarmConfig(context, initial);
                result.add(initial);
            }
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
                if (cfg != null) {
                    result.add(cfg);
                }
            }
        }
        return result;
    }

    public static AlarmConfig getAlarmById(Context context, String zmanKey, String alarmId) {
        SharedPreferences prefs = getPrefs(context);
        String prefix = "alarm_item_" + zmanKey + "_" + alarmId + "_";
        if (!prefs.contains(prefix + "minutesBefore") && !prefs.contains(prefix + "enabled")) {
            return new AlarmConfig(alarmId, zmanKey, false, 15, defaultAllDays(), "", 30, 5, 3, 95);
        }
        return readConfigByPrefix(prefs, alarmId, zmanKey, prefix);
    }

    private static AlarmConfig readConfigByPrefix(SharedPreferences prefs, String alarmId, String zmanKey, String prefix) {
        boolean enabled = prefs.getBoolean(prefix + "enabled", false);
        int minutesBefore = prefs.getInt(prefix + "minutesBefore", 15);
        String audioUri = prefs.getString(prefix + "audioUri", "");
        int blareSeconds = prefs.getInt(prefix + "blareSeconds", 30);
        int snoozeMinutes = prefs.getInt(prefix + "snoozeMinutes", 5);
        int maxRepeats = prefs.getInt(prefix + "maxRepeats", 3);
        int volumePercent = prefs.getInt(prefix + "volumePercent", 95);

        Set<String> defaultDays = new HashSet<>();
        for (int i = 1; i <= 7; i++) defaultDays.add(String.valueOf(i));

        Set<String> savedDays = prefs.getStringSet(prefix + "days", defaultDays);
        Set<Integer> activeDays = new HashSet<>();
        if (savedDays != null) {
            for (String s : savedDays) {
                activeDays.add(Integer.parseInt(s));
            }
        }

        return new AlarmConfig(alarmId, zmanKey, enabled, minutesBefore, activeDays, audioUri, blareSeconds, snoozeMinutes, maxRepeats, volumePercent);
    }

    public static void saveAlarmConfig(Context context, AlarmConfig config) {
        SharedPreferences prefs = getPrefs(context);
        String listKey = "alarm_ids_" + config.zmanKey;
        String rawIds = prefs.getString(listKey, "");
        List<String> idList = new ArrayList<>();
        if (rawIds != null && !rawIds.trim().isEmpty()) {
            for (String s : rawIds.split(",")) {
                if (!s.trim().isEmpty()) idList.add(s.trim());
            }
        }
        if (!idList.contains(config.alarmId)) {
            idList.add(config.alarmId);
        }

        Set<String> dayStrings = new HashSet<>();
        for (Integer d : config.activeDays) {
            dayStrings.add(String.valueOf(d));
        }

        String prefix = "alarm_item_" + config.zmanKey + "_" + config.alarmId + "_";
        prefs.edit()
                .putString(listKey, joinIds(idList))
                .putBoolean(prefix + "enabled", config.enabled)
                .putInt(prefix + "minutesBefore", config.minutesBefore)
                .putStringSet(prefix + "days", dayStrings)
                .putString(prefix + "audioUri", config.audioUri == null ? "" : config.audioUri)
                .putInt(prefix + "blareSeconds", config.blareSeconds)
                .putInt(prefix + "snoozeMinutes", config.snoozeMinutes)
                .putInt(prefix + "maxRepeats", config.maxRepeats)
                .putInt(prefix + "volumePercent", config.volumePercent)
                .apply();
    }

    public static AlarmConfig createNewAlarmForZman(Context context, String zmanKey, int defaultMinutesBefore) {
        String newId = UUID.randomUUID().toString().substring(0, 8);
        AlarmConfig cfg = new AlarmConfig(newId, zmanKey, true, defaultMinutesBefore, defaultAllDays(), "", 30, 5, 3, 95);
        saveAlarmConfig(context, cfg);
        return cfg;
    }

    public static void deleteAlarm(Context context, String zmanKey, String alarmId) {
        SharedPreferences prefs = getPrefs(context);
        String listKey = "alarm_ids_" + zmanKey;
        String rawIds = prefs.getString(listKey, "");
        List<String> idList = new ArrayList<>();
        if (rawIds != null && !rawIds.trim().isEmpty()) {
            for (String s : rawIds.split(",")) {
                String clean = s.trim();
                if (!clean.isEmpty() && !clean.equals(alarmId)) {
                    idList.add(clean);
                }
            }
        }
        String prefix = "alarm_item_" + zmanKey + "_" + alarmId + "_";
        prefs.edit()
                .putString(listKey, joinIds(idList))
                .remove(prefix + "enabled")
                .remove(prefix + "minutesBefore")
                .remove(prefix + "days")
                .remove(prefix + "audioUri")
                .remove(prefix + "blareSeconds")
                .remove(prefix + "snoozeMinutes")
                .remove(prefix + "maxRepeats")
                .remove(prefix + "volumePercent")
                .apply();
    }

    private static String joinIds(List<String> ids) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(ids.get(i));
        }
        return sb.toString();
    }
}
