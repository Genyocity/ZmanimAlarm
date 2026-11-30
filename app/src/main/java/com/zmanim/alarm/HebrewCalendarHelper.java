package com.zmanim.alarm;

import android.icu.util.HebrewCalendar;
import android.icu.util.ULocale;
import java.time.LocalDate;

public class HebrewCalendarHelper {

    private static final String[] MONTHS_REGULAR = {
            "Tishrei", "Cheshvan", "Kislev", "Tevet", "Shevat", "Adar",
            "Nisan", "Iyar", "Sivan", "Tammuz", "Av", "Elul"
    };

    private static final String[] MONTHS_LEAP = {
            "Tishrei", "Cheshvan", "Kislev", "Tevet", "Shevat", "Adar I", "Adar II",
            "Nisan", "Iyar", "Sivan", "Tammuz", "Av", "Elul"
    };

    public static String getHebrewDateString(LocalDate date) {
        HebrewCalendar hc = new HebrewCalendar(ULocale.ENGLISH);
        hc.set(date.getYear(), date.getMonthValue() - 1, date.getDayOfMonth(), 12, 0, 0);

        int day = hc.get(HebrewCalendar.DAY_OF_MONTH);
        int month = hc.get(HebrewCalendar.MONTH);
        int year = hc.get(HebrewCalendar.YEAR);

        boolean isLeap = isHebrewLeapYear(year);
        String monthName = getMonthName(month, isLeap);

        return day + " " + monthName + " " + year;
    }

    private static boolean isHebrewLeapYear(int year) {
        return ((7 * year + 1) % 19) < 7;
    }

    private static String getMonthName(int icuMonth, boolean isLeap) {
        // ICU HebrewCalendar months: TISHRI=0, HESHVAN=1, KISLEV=2, TEVET=3, SHEVAT=4, ADAR_1=5, ADAR=6, NISAN=7, IYAR=8, SIVAN=9, TAMUZ=10, AV=11, ELUL=12
        switch (icuMonth) {
            case HebrewCalendar.TISHRI: return "Tishrei";
            case HebrewCalendar.HESHVAN: return "Cheshvan";
            case HebrewCalendar.KISLEV: return "Kislev";
            case HebrewCalendar.TEVET: return "Tevet";
            case HebrewCalendar.SHEVAT: return "Shevat";
            case HebrewCalendar.ADAR_1: return "Adar I";
            case HebrewCalendar.ADAR: return isLeap ? "Adar II" : "Adar";
            case HebrewCalendar.NISAN: return "Nisan";
            case HebrewCalendar.IYAR: return "Iyar";
            case HebrewCalendar.SIVAN: return "Sivan";
            case HebrewCalendar.TAMUZ: return "Tammuz";
            case HebrewCalendar.AV: return "Av";
            case HebrewCalendar.ELUL: return "Elul";
            default: return "Hebrew Month";
        }
    }
}
