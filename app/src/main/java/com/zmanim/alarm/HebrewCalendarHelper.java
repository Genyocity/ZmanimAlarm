package com.zmanim.alarm;

import android.icu.util.Calendar;
import android.icu.util.HebrewCalendar;
import android.icu.util.ULocale;
import java.time.LocalDate;

public class HebrewCalendarHelper {

    private static final String[] HEBREW_MONTHS_REGULAR = {
            "Tishrei", "Cheshvan", "Kislev", "Tevet", "Shevat", "Adar",
            "Adar II", "Nisan", "Iyar", "Sivan", "Tammuz", "Av", "Elul"
    };

    private static final String[] HEBREW_MONTHS_LEAP = {
            "Tishrei", "Cheshvan", "Kislev", "Tevet", "Shevat", "Adar I",
            "Adar II", "Nisan", "Iyar", "Sivan", "Tammuz", "Av", "Elul"
    };

    public static String formatHebrewDate(LocalDate date) {
        try {
            HebrewCalendar hc = new HebrewCalendar(new ULocale("en_US@calendar=hebrew"));
            hc.clear();
            hc.set(Calendar.YEAR, date.getYear());
            hc.set(Calendar.MONTH, date.getMonthValue() - 1);
            hc.set(Calendar.DAY_OF_MONTH, date.getDayOfMonth());

            // Convert from Gregorian fields properly via java.util.Date
            java.util.GregorianCalendar gc = new java.util.GregorianCalendar(
                    date.getYear(), date.getMonthValue() - 1, date.getDayOfMonth(), 12, 0);
            hc.setTime(gc.getTime());

            int hDay = hc.get(Calendar.DAY_OF_MONTH);
            int hMonth = hc.get(Calendar.MONTH);
            int hYear = hc.get(Calendar.YEAR);

            boolean isLeap = isHebrewLeapYear(hYear);
            String monthName;
            if (hMonth >= 0 && hMonth < HEBREW_MONTHS_LEAP.length) {
                monthName = isLeap ? HEBREW_MONTHS_LEAP[hMonth] : HEBREW_MONTHS_REGULAR[hMonth];
            } else {
                monthName = "";
            }
            return hDay + " " + monthName + " " + hYear;
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean isHebrewLeapYear(int year) {
        return ((7 * year) + 1) % 19 < 7;
    }
}
