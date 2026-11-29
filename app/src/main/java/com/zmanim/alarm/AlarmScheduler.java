package com.zmanim.alarm;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

public class AlarmScheduler {

    public static final String[] ALL_ZMAN_KEYS = {
            "Sunrise (Hanetz)",
            "Kriat Shema (GRA)",
            "Sof Zman Tefila (GRA)",
            "Midday (Chatzot)",
            "Mincha Gedola (6.5 Hrs)",
            "Mincha Gedola (+30 Min)",
            "Sunset (Shkiah)",
            "Tzeit (Geonim / 18m)",
            "Midnight (Chatzot Layla)"
    };

    public static void rescheduleAll(Context context) {
        for (String key : ALL_ZMAN_KEYS) {
            List<AlarmStorage.AlarmConfig> alarms = AlarmStorage.getAlarmsForZman(context, key);
            for (AlarmStorage.AlarmConfig cfg : alarms) {
                scheduleAlarm(context, cfg);
            }
        }
    }

    public static ZonedDateTime getNextTriggerTime(Context context, AlarmStorage.AlarmConfig config) {
        if (config == null || !config.enabled || config.activeDays.isEmpty()) {
            return null;
        }

        double lat = AlarmStorage.getLatitude(context);
        double lon = AlarmStorage.getLongitude(context);
        ZoneId zoneId = ZoneId.systemDefault();
        ZonedDateTime now = ZonedDateTime.now(zoneId);
        LocalDate today = now.toLocalDate();

        for (int offsetDays = 0; offsetDays <= 14; offsetDays++) {
            LocalDate candidateDate = today.plusDays(offsetDays);
            int dayOfWeek = candidateDate.getDayOfWeek().getValue();

            if (!config.activeDays.contains(dayOfWeek)) {
                continue;
            }

            ZmanimCalculator.DailyZmanim zmanim = ZmanimCalculator.calculate(candidateDate, lat, lon, zoneId);
            Map<String, ZonedDateTime> map = zmanim.asOrderedMap();
            ZonedDateTime targetZman = map.get(config.zmanKey);

            if (targetZman != null) {
                ZonedDateTime triggerTime = targetZman.minusMinutes(config.minutesBefore);
                if (triggerTime.isAfter(now.plusSeconds(2))) {
                    return triggerTime;
                }
            }
        }
        return null;
    }

    public static ZonedDateTime scheduleAlarm(Context context, AlarmStorage.AlarmConfig config) {
        if (config == null) return null;
        cancelAlarm(context, config.zmanKey, config.alarmId);

        ZonedDateTime triggerTime = getNextTriggerTime(context, config);
        if (triggerTime != null) {
            setExactAlarm(context, config.zmanKey, config.alarmId, triggerTime.toInstant().toEpochMilli(), 1);
        }
        return triggerTime;
    }

    public static void scheduleSnoozeOrRepeat(Context context, String zmanKey, String alarmId, int nextAttemptNumber, int delayMinutes) {
        long triggerMillis = System.currentTimeMillis() + (delayMinutes * 60_000L);
        setExactAlarm(context, zmanKey, alarmId, triggerMillis, nextAttemptNumber);
    }

    private static int buildRequestCode(String zmanKey, String alarmId) {
        return Math.abs((zmanKey + "::" + alarmId).hashCode());
    }

    private static void setExactAlarm(Context context, String zmanKey, String alarmId, long triggerAtMillis, int attemptNumber) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return;

        Intent intent = new Intent(context, AlarmReceiver.class);
        intent.setAction("com.zmanim.alarm.TRIGGER_ALARM");
        intent.putExtra("zmanKey", zmanKey);
        intent.putExtra("alarmId", alarmId);
        intent.putExtra("attemptNumber", attemptNumber);

        int requestCode = buildRequestCode(zmanKey, alarmId);
        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent);
        } else {
            AlarmManager.AlarmClockInfo info = new AlarmManager.AlarmClockInfo(triggerAtMillis, pendingIntent);
            alarmManager.setAlarmClock(info, pendingIntent);
        }
    }

    public static void cancelAlarm(Context context, String zmanKey, String alarmId) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return;

        Intent intent = new Intent(context, AlarmReceiver.class);
        intent.setAction("com.zmanim.alarm.TRIGGER_ALARM");
        int requestCode = buildRequestCode(zmanKey, alarmId);
        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        alarmManager.cancel(pendingIntent);
    }
}
