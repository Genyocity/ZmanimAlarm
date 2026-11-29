package com.zmanim.alarm;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

public class ZmanimCalculator {

    private static final double ZENITH = 90.83333333333333; // Official sunrise/sunset zenith (90 deg 50 min)

    public static class DailyZmanim {
        public final LocalDate date;
        public final ZonedDateTime sunrise;
        public final ZonedDateTime sunset;
        public final ZonedDateTime shemaGra;
        public final ZonedDateTime tefilaGra;
        public final ZonedDateTime midday;
        public final ZonedDateTime minchaGedolaProportional; // 6.5 Sha'ot Zmaniyot
        public final ZonedDateTime minchaGedolaFixed30;      // Midday + 30 fixed minutes
        public final ZonedDateTime midnight;
        public final boolean isDst;

        public DailyZmanim(LocalDate date, ZonedDateTime sunrise, ZonedDateTime sunset,
                           ZonedDateTime shemaGra, ZonedDateTime tefilaGra, ZonedDateTime midday,
                           ZonedDateTime minchaGedolaProportional, ZonedDateTime minchaGedolaFixed30,
                           ZonedDateTime midnight, boolean isDst) {
            this.date = date;
            this.sunrise = sunrise;
            this.sunset = sunset;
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
            map.put("Midnight (Chatzot Layla)", midnight);
            return map;
        }
    }

    public static DailyZmanim calculate(LocalDate date, double latitude, double longitude, ZoneId zoneId) {
        ZonedDateTime sunrise = calculateSolarEvent(date, latitude, longitude, zoneId, true);
        ZonedDateTime sunset = calculateSolarEvent(date, latitude, longitude, zoneId, false);

        long dayLengthMillis = sunset.toInstant().toEpochMilli() - sunrise.toInstant().toEpochMilli();
        double shaahZmanisMillis = dayLengthMillis / 12.0;

        ZonedDateTime shemaGra = sunrise.plusNanos((long) (shaahZmanisMillis * 3.0 * 1_000_000));
        ZonedDateTime tefilaGra = sunrise.plusNanos((long) (shaahZmanisMillis * 4.0 * 1_000_000));
        ZonedDateTime midday = sunrise.plusNanos((long) (shaahZmanisMillis * 6.0 * 1_000_000));
        ZonedDateTime minchaProp = sunrise.plusNanos((long) (shaahZmanisMillis * 6.5 * 1_000_000));
        ZonedDateTime minchaFixed = midday.plusMinutes(30);

        // Midnight: 12 solar hours (half of 24h solar day) after solar midday, or midpoint between sunset and next sunrise
        ZonedDateTime nextSunrise = calculateSolarEvent(date.plusDays(1), latitude, longitude, zoneId, true);
        long nightLengthMillis = nextSunrise.toInstant().toEpochMilli() - sunset.toInstant().toEpochMilli();
        ZonedDateTime midnight = sunset.plusNanos((nightLengthMillis / 2) * 1_000_000);

        boolean isDst = zoneId.getRules().isDaylightSavings(midday.toInstant());

        return new DailyZmanim(date, sunrise, sunset, shemaGra, tefilaGra, midday, minchaProp, minchaFixed, midnight, isDst);
    }

    private static ZonedDateTime calculateSolarEvent(LocalDate date, double lat, double lon, ZoneId zoneId, boolean isSunrise) {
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

        double cosH = (Math.cos(Math.toRadians(ZENITH)) - (sinDec * Math.sin(Math.toRadians(lat))))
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
        // Handle date rollover when UTC hour wraps past midnight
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
