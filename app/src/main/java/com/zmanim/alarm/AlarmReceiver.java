package com.zmanim.alarm;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

public class AlarmReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;

        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)
                || "android.intent.action.TIME_SET".equals(action)) {
            AlarmScheduler.rescheduleAll(context);
            return;
        }

        if ("com.zmanim.alarm.TRIGGER_ALARM".equals(action)) {
            String zmanKey = intent.getStringExtra("zmanKey");
            String alarmId = intent.getStringExtra("alarmId");
            if (alarmId == null) alarmId = "default";
            int attemptNumber = intent.getIntExtra("attemptNumber", 1);
            if (zmanKey == null) return;

            Intent serviceIntent = new Intent(context, AlarmService.class);
            serviceIntent.putExtra("zmanKey", zmanKey);
            serviceIntent.putExtra("alarmId", alarmId);
            serviceIntent.putExtra("attemptNumber", attemptNumber);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent);
            } else {
                context.startService(serviceIntent);
            }
        }
    }
}
