# 🌅 Zmanim Alarm — Offline Astronomical Zmanim & Dynamic Alarm App

**Zmanim Alarm** is a lightweight, 100% offline Android app that calculates daily Zmanim using pure astronomical math and automatically adjusts your alarms every single day—without internet access, third-party libraries, or manual daily adjustments.

---

## ✨ Key Features

### 1. Pure-Math Astronomical Zmanim Engine
* **Zero Internet Required:** Built with standalone NOAA solar position equations—works indefinitely offline, year after year, even on a device with no data plan.
* **Daily Times Calculated:**
  * **Sunrise** (*Hanetz HaChamah*)
  * **Kriat Shema (GRA)** *(3 proportional hours after sunrise)*
  * **Sof Zman Tefila (GRA)** *(4 proportional hours after sunrise)*
  * **Midday** (*Chatzot* — 6 proportional hours after sunrise)
  * **Mincha Gedola (Proportional)** *(6.5 proportional hours after sunrise)*
  * **Mincha Gedola (Fixed)** *(Midday + 30 fixed minutes)*
  * **Sunset** (*Shkiah*)
  * **Tzeit HaKochavim (8.5°)** *(Nightfall — sun 8.5° below the horizon)*
  * **Midnight** (*Chatzot HaLayla* — midpoint between sunset and the next day's sunrise)
* **Look Ahead Forever + Clock Change Alerts:** Browse any date a full calendar year (or decades) ahead. Automatically detects Daylight Saving Time (DST) transitions and highlights the exact dates when clocks spring forward or fall back.

### 2. Smart Rolling Alarms (Set Once, Runs Forever)
* **Dynamic Daily Offset:** Set an alarm **X minutes before** any Zman. As sunrise and sunset shift each day, your alarm time shifts automatically.
* **Flexible Schedules:** Run alarms every day, select specific days of the week (Mon–Sun), or toggle individual Zmanim on and off.
* **Reboot & Timezone Resilient:** Automatically reschedules all active alarms if your phone restarts or changes timezones.

### 3. Loud Custom Audio & Strict Snooze Controls
* **Your Own Sounds:** Pick any `.mp3`, `.ogg`, or audio file stored on your phone (or use the built-in system alarm tone).
* **Full Alarm Volume:** Routes audio directly through Android's `STREAM_ALARM` at maximum alarm volume so you never sleep through a Zman.
* **Customizable Blare & Repeat Loop:**
  * Set **how many seconds** the alarm blares each time.
  * Set **how many minutes** to wait between rings/snoozes.
  * Set the **maximum number of times** the alarm can go off before stopping.

### 4. Travel-Ready Location Controls
* **Auto-GPS Mode:** Automatically updates your coordinates when you travel to a new city and open the app.
* **Manual Lock Mode:** Enter custom latitude/longitude coordinates for any destination—or lock your location so opening the app elsewhere never overwrites your chosen city.

---

## 📲 How to Download & Install the APK

You do **not** need Android Studio or a computer to build this app—GitHub compiles the `.apk` automatically in the cloud:

1. Click the **Actions** tab at the top of this repository.
2. Select the latest successful **Build Android APK** workflow run.
3. Scroll down to the **Artifacts** section and download **`ZmanimAlarm-APK`**.
4. Unzip the downloaded file on your Android phone and tap **`ZmanimAlarm.apk`** to install (allow *"Install from unknown sources"* if prompted).

---

## ⚙️ First-Time Setup Tips on Android

To ensure alarms fire reliably on time:
1. **Grant Location & Notification Permissions** when prompted on first launch.
2. **Allow Alarms & Reminders:** On Android 12+, enable *"Allow setting alarms and reminders"* for **Zmanim Alarm** in your phone's App Info settings.
3. **Disable Battery Optimization (Recommended):** Set battery usage to **Unrestricted** for **Zmanim Alarm** so aggressive phone battery savers never delay background alarm scheduling.

---

## 🛠️ Technical Architecture

* **Language:** 100% Pure Java (`minSdk 26` / Android 8.0+ through `targetSdk 34` / Android 14+)
* **Dependencies:** **Zero external libraries**—built strictly using native Android SDK APIs (`AlarmManager.setAlarmClock`, `MediaPlayer`, `ForegroundService`, `LocationManager`, `java.time.ZoneId`, and `SharedPreferences`).
* **Build Pipeline:** Automated compilation via GitHub Actions using `aapt2`, `javac`, `d8`, `zipalign`, and `apksigner`.
