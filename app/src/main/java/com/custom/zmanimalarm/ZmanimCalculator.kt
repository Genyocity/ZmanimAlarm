package com.custom.zmanimalarm

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.*

enum class ZmanType(val label: String) {
    SUNRISE("Sunrise (Hanetz)"),
    SHEMA_GRA("Kriat Shema (GRA)"),
    TEFILA_GRA("Sof Zman Tefila (GRA)"),
    MIDDAY("Midday (Chatzot)"),
    MINCHA_GEDOLA_GRA("Mincha Gedola (6.5 Proportional Hrs)"),
    MINCHA_GEDOLA_FIXED("Mincha Gedola (Midday + 30m)"),
    SUNSET("Sunset (Shkiah)"),
    MIDNIGHT("Midnight (Chatzot HaLayla)")
}

data class DailyZmanim(
    val date: LocalDate,
    val isDst: Boolean,
    val dstTransitionNote: String?,
    val times: Map<ZmanType, ZonedDateTime?>
)

object ZmanimCalculator {

    private val timeFormatter = DateTimeFormatter.ofPattern("hh:mm:ss a")

    fun formatTime(zdt: ZonedDateTime?): String {
        return zdt?.format(timeFormatter) ?: "N/A"
    }

    fun calculateForDate(
        date: LocalDate,
        latitude: Double,
        longitude: Double,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): DailyZmanim {
        val sunrise = calculateSolarEvent(date, latitude, longitude, zoneId, isSunrise = true)
        val sunset = calculateSolarEvent(date, latitude, longitude, zoneId, isSunrise = false)

        // Check DST status and whether clocks change on this date
        val startOfDay = date.atStartOfDay(zoneId)
        val nextDayStart = date.plusDays(1).atStartOfDay(zoneId)
        val rules = zoneId.rules
        val isDst = rules.isDaylightSavings(startOfDay.plusHours(12).toInstant())
        val transition = rules.nextTransition(startOfDay.toInstant())
        val dstNote = if (transition != null && transition.instant.isBefore(nextDayStart.toInstant())) {
            val diffMinutes = (transition.offsetAfter.totalSeconds - transition.offsetBefore.totalSeconds) / 60
            val direction = if (diffMinutes > 0) "Forward +${diffMinutes}m" else "Back ${diffMinutes}m"
            "Clock Change Today ($direction at ${transition.dateTimeBefore.toLocalTime()})"
        } else {
            null
        }

        val times = mutableMapOf<ZmanType, ZonedDateTime?>()
        times[ZmanType.SUNRISE] = sunrise
        times[ZmanType.SUNSET] = sunset

        if (sunrise != null && sunset != null) {
            val dayMillis = java.time.Duration.between(sunrise, sunset).toMillis()
            val shaahZmanisMillis = dayMillis / 12.0

            val shemaGra = sunrise.plusNanos((shaahZmanisMillis * 3.0 * 1_000_000).toLong())
            val tefilaGra = sunrise.plusNanos((shaahZmanisMillis * 4.0 * 1_000_000).toLong())
            val midday = sunrise.plusNanos((shaahZmanisMillis * 6.0 * 1_000_000).toLong())
            val minchaGra = sunrise.plusNanos((shaahZmanisMillis * 6.5 * 1_000_000).toLong())
            val minchaFixed = midday.plusMinutes(30)

            // Astronomical Midnight: midpoint between today's sunset and tomorrow's sunrise
            val tomorrowSunrise = calculateSolarEvent(date.plusDays(1), latitude, longitude, zoneId, isSunrise = true)
            val midnight = if (tomorrowSunrise != null) {
                val nightMillis = java.time.Duration.between(sunset, tomorrowSunrise).toMillis()
                sunset.plusNanos((nightMillis / 2.0 * 1_000_000).toLong())
            } else {
                midday.plusHours(12)
            }

            times[ZmanType.SHEMA_GRA] = shemaGra
            times[ZmanType.TEFILA_GRA] = tefilaGra
            times[ZmanType.MIDDAY] = midday
            times[ZmanType.MINCHA_GEDOLA_GRA] = minchaGra
            times[ZmanType.MINCHA_GEDOLA_FIXED] = minchaFixed
            times[ZmanType.MIDNIGHT] = midnight
        }

        return DailyZmanim(date, isDst, dstNote, times)
    }

    /**
     * Standard NOAA Solar Calculation (Zenith = 90.8333 degrees for official sunrise/sunset)
     */
    private fun calculateSolarEvent(
        date: LocalDate,
        lat: Double,
        lon: Double,
        zoneId: ZoneId,
        isSunrise: Boolean
    ): ZonedDateTime? {
        val zenith = 90.8333
        val dayOfYear = date.dayOfYear.toDouble()
        val lngHour = lon / 15.0

        val t = if (isSunrise) {
            dayOfYear + ((6.0 - lngHour) / 24.0)
        } else {
            dayOfYear + ((18.0 - lngHour) / 24.0)
        }

        val m = (0.9856 * t) - 3.289

        var l = m + (1.916 * sin(Math.toRadians(m))) + (0.020 * sin(Math.toRadians(2 * m))) + 282.634
        l = normalizeDegrees(l)

        var ra = Math.toDegrees(atan(0.91764 * tan(Math.toRadians(l))))
        ra = normalizeDegrees(ra)

        val lQuadrant = floor(l / 90.0) * 90.0
        val raQuadrant = floor(ra / 90.0) * 90.0
        ra = (ra + (lQuadrant - raQuadrant)) / 15.0

        val sinDec = 0.39782 * sin(Math.toRadians(l))
        val cosDec = cos(asin(sinDec))

        val cosH = (cos(Math.toRadians(zenith)) - (sinDec * sin(Math.toRadians(lat)))) /
                (cosDec * cos(Math.toRadians(lat)))

        if (cosH > 1.0 || cosH < -1.0) return null // Polar day/night

        var h = if (isSunrise) {
            360.0 - Math.toDegrees(acos(cosH))
        } else {
            Math.toDegrees(acos(cosH))
        }
        h /= 15.0

        val localMeanTime = h + ra - (0.06571 * t) - 6.622
        var utcHours = localMeanTime - lngHour
        while (utcHours < 0.0) utcHours += 24.0
        while (utcHours >= 24.0) utcHours -= 24.0

        val baseUtcMidnight = date.atStartOfDay(ZoneId.of("UTC")).toInstant()
        val exactUtcMillis = baseUtcMidnight.toEpochMilli() + (utcHours * 3600_000.0).toLong()

        // Adjust if UTC rollover shifted the local calendar date
        var result = ZonedDateTime.ofInstant(Instant.ofEpochMilli(exactUtcMillis), zoneId)
        if (result.toLocalDate().isBefore(date)) {
            result = result.plusDays(1)
        } else if (result.toLocalDate().isAfter(date)) {
            result = result.minusDays(1)
        }
        return result
    }

    private fun normalizeDegrees(deg: Double): Double {
        var res = deg % 360.0
        if (res < 0.0) res += 360.0
        return res
    }
}
