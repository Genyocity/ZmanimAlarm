package com.zmanim.alarm;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

public class AlarmService extends Service {

    public static final String ACTION_DISMISS = "com.zmanim.alarm.ACTION_DISMISS";
    public static final String ACTION_SNOOZE = "com.zmanim.alarm.ACTION_SNOOZE";
    private static final String CHANNEL_ID = "zmanim_alarm_channel";

    private MediaPlayer mediaPlayer;
    private PowerManager.WakeLock wakeLock;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String currentZmanKey;
    private String currentAlarmId;
    private int currentAttempt = 1;
    private boolean userInteracted = false;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

        String action = intent.getAction();
        if (ACTION_DISMISS.equals(action)) {
            userInteracted = true;
            stopAudioAndCleanup();
            if (currentZmanKey != null && currentAlarmId != null) {
                AlarmStorage.AlarmConfig cfg = AlarmStorage.getAlarmById(this, currentZmanKey, currentAlarmId);
                if (cfg != null) AlarmScheduler.scheduleNextForAlarm(this, cfg);
            }
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_SNOOZE.equals(action)) {
            userInteracted = true;
            stopAudioAndCleanup();
            if (currentZmanKey != null && currentAlarmId != null) {
                AlarmStorage.AlarmConfig cfg = AlarmStorage.getAlarmById(this, currentZmanKey, currentAlarmId);
                if (cfg != null) {
                    if (currentAttempt < cfg.maxRepeats) {
                        AlarmScheduler.scheduleSnoozeOrRepeat(this, currentZmanKey, currentAlarmId, currentAttempt + 1, cfg.snoozeMinutes);
                    } else {
                        AlarmScheduler.scheduleNextForAlarm(this, cfg);
                    }
                }
            }
            stopSelf();
            return START_NOT_STICKY;
        }

        currentZmanKey = intent.getStringExtra("zmanKey");
        currentAlarmId = intent.getStringExtra("alarmId");
        currentAttempt = intent.getIntExtra("attemptNumber", 1);
        userInteracted = false;

        if (currentZmanKey == null || currentAlarmId == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

        AlarmStorage.AlarmConfig config = AlarmStorage.getAlarmById(this, currentZmanKey, currentAlarmId);
        if (config == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

        String displayTitle = (config.label != null && !config.label.trim().isEmpty())
                ? config.label.trim() + " (" + currentZmanKey + ")"
                : currentZmanKey + " (" + config.minutesBefore + "m before)";

        acquireWakeLock();
        createNotificationChannel();
        startForeground(1001, buildNotification(displayTitle, currentAttempt, config.maxRepeats));

        Intent ringUi = new Intent(this, AlarmRingActivity.class);
        ringUi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        ringUi.putExtra("zmanKey", displayTitle);
        ringUi.putExtra("attemptNumber", currentAttempt);
        ringUi.putExtra("maxRepeats", config.maxRepeats);
        startActivity(ringUi);

        startLoudAudio(config);

        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(() -> {
            if (!userInteracted) {
                stopAudioAndCleanup();
                if (currentAttempt < config.maxRepeats) {
                    AlarmScheduler.scheduleSnoozeOrRepeat(this, currentZmanKey, currentAlarmId, currentAttempt + 1, config.snoozeMinutes);
                } else {
                    AlarmScheduler.scheduleNextForAlarm(this, config);
                }
                stopSelf();
            }
        }, config.blareSeconds * 1000L);

        return START_NOT_STICKY;
    }

    private void startLoudAudio(AlarmStorage.AlarmConfig config) {
        stopAudioAndCleanup();

        int pct = Math.max(10, Math.min(100, config.loudnessPercent));
        float scalar = pct / 100.0f;

        AudioManager audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (audioManager != null) {
            int maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM);
            int targetVol = Math.max(1, Math.round(maxVol * scalar));
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, targetVol, 0);
        }

        Uri soundUri = null;
        if (config.audioUri != null && !config.audioUri.isEmpty()) {
            soundUri = Uri.parse(config.audioUri);
        }
        if (soundUri == null) {
            soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        }

        try {
            mediaPlayer = new MediaPlayer();
            mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            mediaPlayer.setDataSource(this, soundUri);
            mediaPlayer.setVolume(scalar, scalar);
            mediaPlayer.setLooping(true);
            mediaPlayer.prepare();
            mediaPlayer.start();
        } catch (Exception e) {
            try {
                mediaPlayer = new MediaPlayer();
                mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
                mediaPlayer.setDataSource(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
                mediaPlayer.setVolume(scalar, scalar);
                mediaPlayer.setLooping(true);
                mediaPlayer.prepare();
                mediaPlayer.start();
            } catch (Exception ignored) {
            }
        }
    }

    private void stopAudioAndCleanup() {
        handler.removeCallbacksAndMessages(null);
        if (mediaPlayer != null) {
            try {
                if (mediaPlayer.isPlaying()) mediaPlayer.stop();
                mediaPlayer.release();
            } catch (Exception ignored) {
            }
            mediaPlayer = null;
        }
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
    }

    private void acquireWakeLock() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ZmanimAlarm::RingWakeLock");
            wakeLock.acquire(5 * 60 * 1000L);
        }
    }

    private Notification buildNotification(String displayTitle, int attempt, int maxRepeats) {
        Intent dismissIntent = new Intent(this, AlarmService.class).setAction(ACTION_DISMISS);
        PendingIntent dismissPi = PendingIntent.getService(this, 1, dismissIntent, PendingIntent.FLAG_IMMUTABLE);

        Intent snoozeIntent = new Intent(this, AlarmService.class).setAction(ACTION_SNOOZE);
        PendingIntent snoozePi = PendingIntent.getService(this, 2, snoozeIntent, PendingIntent.FLAG_IMMUTABLE);

        Intent fullScreenIntent = new Intent(this, AlarmRingActivity.class);
        fullScreenIntent.putExtra("zmanKey", displayTitle);
        fullScreenIntent.putExtra("attemptNumber", attempt);
        fullScreenIntent.putExtra("maxRepeats", maxRepeats);
        PendingIntent fullScreenPi = PendingIntent.getActivity(this, 3, fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        return builder
                .setContentTitle("Zmanim Alarm: " + displayTitle)
                .setContentText("Ring " + attempt + " of " + maxRepeats)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setFullScreenIntent(fullScreenPi, true)
                .addAction(new Notification.Action.Builder(null, "Snooze", snoozePi).build())
                .addAction(new Notification.Action.Builder(null, "Dismiss", dismissPi).build())
                .setOngoing(true)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Zmanim Alarms", NotificationManager.IMPORTANCE_HIGH);
            channel.setSound(null, null);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(channel);
        }
    }

    @Override
    public void onDestroy() {
        stopAudioAndCleanup();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
