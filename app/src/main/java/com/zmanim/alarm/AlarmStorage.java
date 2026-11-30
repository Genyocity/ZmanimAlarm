package com.zmanim.alarm;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class AlarmStorage {

    private static final String PREFS_NAME = "zmanim_alarm_prefs";

    public static class AlarmConfig {
        public final String id;
        public final String zmanKey;
        public String label;
        public boolean enabled;
        public int minutesBefore;
        public Set<Integer> activeDays; // 1 = Mon ... 7 = Sun
        public String audioUri;
        public int blareSeconds;
        public int snoozeMinutes;
        public int maxRepeats;
        public int loudnessPercent;

        public AlarmConfig(String id, String zmanKey, String label, boolean enabled, int minutesBefore,
                           Set<Integer> activeDays, String audioUri, int blareSeconds,
                           int snoozeMinutes, int maxRepeats, int loudnessPercent) {
            this.id = id;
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
        String listKey = "alarms_list_" + zmanKey;
        String rawJson = prefs.getString(listKey, null);

        List<AlarmConfig> result = new ArrayList<>();
        if (rawJson != null) {
            try {
                JSONArray arr = new JSONArray(rawJson);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.getJSONObject(i);
                    Set<Integer> days = new HashSet<>();
                    JSONArray daysArr = obj.optJSONArray("days");
                    if (daysArr != null) {
                        for (int d = 0; d < daysArr.length(); d++) {
                            days.add(daysArr.getInt(d));
                        }
                    } else {
                        days = defaultAllDays();
                    }
                    result.add(new AlarmConfig(
                            obj.optString("id", UUID.randomUUID().toString()),
                            zmanKey,
                            obj.optString("label", ""),
                            obj.optBoolean("enabled", false),
                            obj.optInt("minutesBefore", 15),
                            days,
                            obj.optString("audioUri", ""),
                            obj.optInt("blareSeconds", 30),
                            obj.optInt("snoozeMinutes", 5),
                            obj.optInt("maxRepeats", 3),
                            obj.optInt("loudnessPercent", 95)
                    ));
                }
                return result;
            } catch (Exception ignored) {
            }
        }

        // Migrate legacy single-alarm settings or create default single alarm
        String prefix = "alarm_" + zmanKey + "_";
        boolean enabled = prefs.getBoolean(prefix + "enabled", false);
        int minutesBefore = prefs.getInt(prefix + "minutesBefore", 15);
        String audioUri = prefs.getString(prefix + "audioUri", "");
        int blareSeconds = prefs.getInt(prefix + "blareSeconds", 30);
        int snoozeMinutes = prefs.getInt(prefix + "snoozeMinutes", 5);
        int maxRepeats = prefs.getInt(prefix + "maxRepeats", 3);
        int loudness = prefs.getInt(prefix + "loudnessPercent", 95);

        Set<String> defaultDaysStr = new HashSet<>();
        for (int i = 1; i <= 7; i++) defaultDaysStr.add(String.valueOf(i));
        Set<String> savedDays = prefs.getStringSet(prefix + "days", defaultDaysStr);
        Set<Integer> activeDays = new HashSet<>();
        if (savedDays != null) {
            for (String s : savedDays) activeDays.add(Integer.parseInt(s));
        }

        AlarmConfig initial = new AlarmConfig(
                UUID.randomUUID().toString(),
                zmanKey,
                "",
                enabled,
                minutesBefore,
                activeDays,
                audioUri,
                blareSeconds,
                snoozeMinutes,
                maxRepeats,
                loudness
        );
        result.add(initial);
        saveAlarmsForZman(context, zmanKey, result);
        return result;
    }

    public static void saveAlarmsForZman(Context context, String zmanKey, List<AlarmConfig> list) {
        JSONArray arr = new JSONArray();
        for (AlarmConfig cfg : list) {
            try {
                JSONObject obj = new JSONObject();
                obj.put("id", cfg.id);
                obj.put("label", cfg.label == null ? "" : cfg.label);
                obj.put("enabled", cfg.enabled);
                obj.put("minutesBefore", cfg.minutesBefore);
                JSONArray daysArr = new JSONArray();
                for (Integer d : cfg.activeDays) daysArr.put(d);
                obj.put("days", daysArr);
                obj.put("audioUri", cfg.audioUri == null ? "" : cfg.audioUri);
                obj.put("blareSeconds", cfg.blareSeconds);
                obj.put("snoozeMinutes", cfg.snoozeMinutes);
                obj.put("maxRepeats", cfg.maxRepeats);
                obj.put("loudnessPercent", cfg.loudnessPercent);
                arr.put(obj);
            } catch (Exception ignored) {
            }
        }
        getPrefs(context).edit().putString("alarms_list_" + zmanKey, arr.toString()).apply();
    }

    public static AlarmConfig addNewAlarm(Context context, String zmanKey) {
        List<AlarmConfig> list = getAlarmsForZman(context, zmanKey);
        int nextOffset = 15 + (list.size() * 10);
        AlarmConfig created = new AlarmConfig(
                UUID.randomUUID().toString(),
                zmanKey,
                "",
                false,
                nextOffset,
                defaultAllDays(),
                "",
                30,
                5,
                3,
                95
        );
        list.add(created);
        saveAlarmsForZman(context, zmanKey, list);
        return created;
    }

    public static void saveSingleAlarm(Context context, AlarmConfig updated) {
        List<AlarmConfig> list = getAlarmsForZman(context, updated.zmanKey);
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(updated.id)) {
                list.set(i, updated);
                found = true;
                break;
            }
        }
        if (!found) list.add(updated);
        saveAlarmsForZman(context, updated.zmanKey, list);
    }

    public static void deleteAlarm(Context context, String zmanKey, String alarmId) {
        List<AlarmConfig> list = getAlarmsForZman(context, zmanKey);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(alarmId)) {
                list.remove(i);
                break;
            }
        }
        saveAlarmsForZman(context, zmanKey, list);
    }

    public static AlarmConfig findAlarmById(Context context, String zmanKey, String alarmId) {
        List<AlarmConfig> list = getAlarmsForZman(context, zmanKey);
        for (AlarmConfig cfg : list) {
            if (cfg.id.equals(alarmId)) return cfg;
        }
        return list.isEmpty() ? null : list.get(0);
    }

    public static List<AlarmConfig> getAllAlarms(Context context) {
        List<AlarmConfig> all = new ArrayList<>();
        for (String key : AlarmScheduler.ALL_ZMAN_KEYS) {
            all.addAll(getAlarmsForZman(context, key));
        }
        return all;
    }
}
