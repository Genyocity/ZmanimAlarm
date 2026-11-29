package com.zmanim.alarm;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.HashSet;
import java.util.Set;

public class AlarmStorage {

    private static final String PREFS_NAME = "zmanim_alarm_prefs";

    public static class AlarmConfig {
        public final String zmanKey;
        public boolean enabled;
        public int minutesBefore;
        public Set<Integer> activeDays; // 1 = Monday ... 7 = Sunday (java.time.DayOfWeek)
        public String audioUri;         // Content URI for MP3/audio on device, or empty for default
        public int blareSeconds;        // How long alarm rings each time
        public int snoozeMinutes;       // Minutes between repeats/snoozes
        public int maxRepeats;          // Max number of times alarm can go off
        public int volumePercent;       // Volume level 10 to 100 (default 95%)

        public AlarmConfig(String zmanKey, boolean enabled, int minutesBefore, Set<Integer> activeDays,
                           String audioUri, int blareSeconds, int snoozeMinutes, int maxRepeats,
                           int volumePercent) {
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

    public static void saveAlarmConfig(Context context, AlarmConfig config) {
        Set<String> dayStrings = new HashSet<>();
        for (Integer d : config.activeDays) {
            dayStrings.add(String.valueOf(d));
        }
        String prefix = "alarm_" + config.zmanKey + "_";
        getPrefs(context).edit()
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

    public static AlarmConfig getAlarmConfig(Context context, String zmanKey) {
        SharedPreferences prefs = getPrefs(context);
        String prefix = "alarm_" + zmanKey + "_";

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

        return new AlarmConfig(zmanKey, enabled, minutesBefore, activeDays, audioUri,
                blareSeconds, snoozeMinutes, maxRepeats, volumePercent);
    }
}
