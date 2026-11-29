package com.zmanim.alarm;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class AlarmRingActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                            | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                            | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            );
        }

        String zmanKey = getIntent().getStringExtra("zmanKey");
        int attempt = getIntent().getIntExtra("attemptNumber", 1);
        int maxRepeats = getIntent().getIntExtra("maxRepeats", 3);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#121212"));
        root.setPadding(48, 48, 48, 48);

        TextView title = new TextView(this);
        title.setText(zmanKey != null ? zmanKey : "Zmanim Alarm");
        title.setTextColor(Color.WHITE);
        title.setTextSize(28f);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Ring " + attempt + " of " + maxRepeats);
        subtitle.setTextColor(Color.LTGRAY);
        subtitle.setTextSize(18f);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, 16, 0, 64);
        root.addView(subtitle);

        Button snoozeBtn = new Button(this);
        snoozeBtn.setText("SNOOZE");
        snoozeBtn.setTextSize(20f);
        snoozeBtn.setBackgroundColor(Color.parseColor("#FF9800"));
        snoozeBtn.setTextColor(Color.BLACK);
        snoozeBtn.setPadding(32, 32, 32, 32);
        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        btnParams.setMargins(0, 0, 0, 32);
        snoozeBtn.setLayoutParams(btnParams);
        snoozeBtn.setOnClickListener(v -> {
            Intent i = new Intent(this, AlarmService.class);
            i.setAction(AlarmService.ACTION_SNOOZE);
            startService(i);
            finish();
        });
        root.addView(snoozeBtn);

        Button dismissBtn = new Button(this);
        dismissBtn.setText("DISMISS");
        dismissBtn.setTextSize(20f);
        dismissBtn.setBackgroundColor(Color.parseColor("#E53935"));
        dismissBtn.setTextColor(Color.WHITE);
        dismissBtn.setPadding(32, 32, 32, 32);
        dismissBtn.setLayoutParams(btnParams);
        dismissBtn.setOnClickListener(v -> {
            Intent i = new Intent(this, AlarmService.class);
            i.setAction(AlarmService.ACTION_DISMISS);
            startService(i);
            finish();
        });
        root.addView(dismissBtn);

        setContentView(root);
    }
}
