package com.zmanim.alarm;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

public class ZmanimCalculator {

    private static final double ZENITH_OFFICIAL = 90.83333333333333; // Official sunrise/sunset (90° 50')
    private static final double ZENITH_TZEIT_8_5 = 98.5;             // Tzeit HaKochavim (8.5° below horizon)

    public static class DailyZmanim {
        public final LocalDate date;
        public final ZonedDateTime sunrise;
        public final ZonedDateTime sunset;
        public final ZonedDateTime tzeit;
        public final ZonedDateTime shemaGra;
        public final ZonedDateTime tefilaGra;
        public final ZonedDateTime midday;
        public final ZonedDateTime minchaGedolaProportional;
        public final ZonedDateTime minchaGedolaFixed30;
        public final ZonedDateTime midnight;
        public final boolean isDst;

        public DailyZmanim(LocalDate date, ZonedDateTime sunrise, ZonedDateTime sunset, ZonedDateTime tzeit,
                           ZonedDateTime shemaGra, ZonedDateTime tefilaGra, ZonedDateTime midday,
                           ZonedDateTime minchaGedolaProportional, ZonedDateTime minchaGedolaFixed30,
                           ZonedDateTime midnight, boolean isDst) {
            this.date = date;
            this.sunrise = sunrise;
            this.sunset = sunset;
            this.tzeit = tzeit;
            this.shemaGra = shemaGra;
            this.tefilaGra = tefilaGra;
            this.midday = midday;
            this.minchaGedolaProportional = minchaGedolaProportional;
            this.minchaGedolaFixed30 = minchaGedolaFixed30;
            this.midnight = midnight;
            this.isDst = isDst;
        }

        public Map<String, ZonedDateTime> asOrderedMap() {
            Map<String, ZonedDateTime> map = new LinkedHashMap<>();
            map.put("Sunrise (Hanetz)", sunrise);
            map.put("Kriat Shema (GRA)", shemaGra);
            map.put("Sof Zman Tefila (GRA)", tefilaGra);
            map.put("Midday (Chatzot)", midday);
            map.put("Mincha Gedola (6.5 Hrs)", minchaGedolaProportional);
            map.put("Mincha Gedola (+30 Min)", minchaGedolaFixed30);
            map.put("Sunset (Shkiah)", sunset);
            map.put("Tzeit HaKochavim (8.5°)", tzeit);
            map.put("Midnight (Chatzot Layla)", midnight);
            return map;
        }
    }

    public static DailyZmanim calculate(LocalDate date, double latitude, double longitude, ZoneId zoneId) {
        ZonedDateTime sunrise = calculateSolarEvent(date, latitude, longitude, zoneId, true, ZENITH_OFFICIAL);
        ZonedDateTime sunset = calculateSolarEvent(date, latitude, longitude, zoneId, false, ZENITH_OFFICIAL);
        ZonedDateTime tzeit = calculateSolarEvent(date, latitude, longitude, zoneId, false, ZENITH_TZEIT_8_5);

        long dayLengthMillis = sunset.toInstant().toEpochMilli() - sunrise.toInstant().toEpochMilli();
        double shaahZmanisMillis = dayLengthMillis / 12.0;

        ZonedDateTime shemaGra = sunrise.plusNanos((long) (shaahZmanisMillis * 3.0 * 1_000_000));
        ZonedDateTime tefilaGra = sunrise.plusNanos((long) (shaahZmanisMillis * 4.0 * 1_000_000));
        ZonedDateTime midday = sunrise.plusNanos((long) (shaahZmanisMillis * 6.0 * 1_000_000));
        ZonedDateTime minchaProp = sunrise.plusNanos((long) (shaahZmanisMillis * 6.5 * 1_000_000));
        ZonedDateTime minchaFixed = midday.plusMinutes(30);

        ZonedDateTime nextSunrise = calculateSolarEvent(date.plusDays(1), latitude, longitude, zoneId, true, ZENITH_OFFICIAL);
        long nightLengthMillis = nextSunrise.toInstant().toEpochMilli() - sunset.toInstant().toEpochMilli();
        ZonedDateTime midnight = sunset.plusNanos((nightLengthMillis / 2) * 1_000_000);

        boolean isDst = zoneId.getRules().isDaylightSavings(midday.toInstant());

        return new DailyZmanim(date, sunrise, sunset, tzeit, shemaGra, tefilaGra, midday, minchaProp, minchaFixed, midnight, isDst);
    }

    private static ZonedDateTime calculateSolarEvent(LocalDate date, double lat, double lon, ZoneId zoneId, boolean isSunrise, double zenith) {
        int dayOfYear = date.getDayOfYear();
        double lngHour = lon / 15.0;
        double t = isSunrise ? dayOfYear + ((6.0 - lngHour) / 24.0) : dayOfYear + ((18.0 - lngHour) / 24.0);

        double m = (0.9856 * t) - 3.289;
        double l = m + (1.916 * Math.sin(Math.toRadians(m))) + (0.020 * Math.sin(Math.toRadians(2 * m))) + 282.634;
        l = normalizeDegrees(l);

        double ra = Math.toDegrees(Math.atan(0.91764 * Math.tan(Math.toRadians(l))));
        ra = normalizeDegrees(ra);

        double lQuadrant = (Math.floor(l / 90.0)) * 90.0;
        double raQuadrant = (Math.floor(ra / 90.0)) * 90.0;
        ra = (ra + (lQuadrant - raQuadrant)) / 15.0;

        double sinDec = 0.39782 * Math.sin(Math.toRadians(l));
        double cosDec = Math.cos(Math.asin(sinDec));

        double cosH = (Math.cos(Math.toRadians(zenith)) - (sinDec * Math.sin(Math.toRadians(lat))))
                / (cosDec * Math.cos(Math.toRadians(lat)));

        if (cosH > 1.0) cosH = 1.0;
        if (cosH < -1.0) cosH = -1.0;

        double h = isSunrise ? 360.0 - Math.toDegrees(Math.acos(cosH)) : Math.toDegrees(Math.acos(cosH));
        h = h / 15.0;

        double localMeanTime = h + ra - (0.06571 * t) - 6.622;
        double ut = normalizeHours(localMeanTime - lngHour);

        int hours = (int) ut;
        double remMinutes = (ut - hours) * 60.0;
        int minutes = (int) remMinutes;
        int seconds = (int) ((remMinutes - minutes) * 60.0);

        ZonedDateTime utcDateTime = ZonedDateTime.of(date, LocalTime.of(hours, minutes, seconds), ZoneId.of("UTC"));
        if (!isSunrise && ut < 12.0 && lon < 0) {
            utcDateTime = utcDateTime.plusDays(1);
        } else if (isSunrise && ut > 12.0 && lon > 0) {
            utcDateTime = utcDateTime.minusDays(1);
        }
        return utcDateTime.withZoneSameInstant(zoneId);
    }

    private static double normalizeDegrees(double deg) {
        deg %= 360.0;
        return deg < 0 ? deg + 360.0 : deg;
    }

    private static double normalizeHours(double hrs) {
        hrs %= 24.0;
        return hrs < 0 ? hrs + 24.0 : hrs;
    }

    public static String formatTime(ZonedDateTime zdt) {
        return zdt.format(DateTimeFormatter.ofPattern("hh:mm:ss a"));
    }
}
