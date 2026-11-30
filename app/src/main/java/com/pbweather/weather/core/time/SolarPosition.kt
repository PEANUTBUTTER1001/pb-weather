package com.pbweather.weather.core.time

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * NOAA solar position approximation (no network). Drives the hero sky by the real sun height at the
 * selected grid point instead of fixed clock bands. Accuracy is about a minute for Korean latitudes.
 */
object SolarPosition {
    private const val DAY_MS = 86_400_000.0
    private const val RISE_ZENITH = 90.833

    private data class SunState(val declination: Double, val equationOfTimeMinutes: Double)

    private fun Double.rad() = this * PI / 180.0
    private fun Double.deg() = this * 180.0 / PI
    private fun Double.wrap360() = ((this % 360.0) + 360.0) % 360.0

    private fun sun(epochMillis: Long): SunState {
        val julianDay = epochMillis / DAY_MS + 2440587.5
        val t = (julianDay - 2451545.0) / 36525.0
        val meanLongitude = (280.46646 + t * (36000.76983 + t * 0.0003032)).wrap360()
        val meanAnomaly = 357.52911 + t * (35999.05029 - 0.0001537 * t)
        val eccentricity = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)
        val center = sin(meanAnomaly.rad()) * (1.914602 - t * (0.004817 + 0.000014 * t)) +
            sin((2 * meanAnomaly).rad()) * (0.019993 - 0.000101 * t) +
            sin((3 * meanAnomaly).rad()) * 0.000289
        val omega = 125.04 - 1934.136 * t
        val apparentLongitude = meanLongitude + center - 0.00569 - 0.00478 * sin(omega.rad())
        val meanObliquity = 23.0 + (26.0 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60.0) / 60.0
        val obliquity = meanObliquity + 0.00256 * cos(omega.rad())
        val declination = asin(sin(obliquity.rad()) * sin(apparentLongitude.rad())).deg()
        val y = tan((obliquity / 2).rad()).let { it * it }
        val l0 = meanLongitude.rad()
        val m = meanAnomaly.rad()
        val equation = 4.0 * (
            y * sin(2 * l0) - 2 * eccentricity * sin(m) + 4 * eccentricity * y * sin(m) * cos(2 * l0) -
                0.5 * y * y * sin(4 * l0) - 1.25 * eccentricity * eccentricity * sin(2 * m)
            ).deg()
        return SunState(declination, equation)
    }

    /** Geometric sun elevation in degrees (−90..90) at [epochMillis] for a point east-positive in longitude. */
    fun elevation(epochMillis: Long, latitude: Double, longitude: Double): Double {
        val state = sun(epochMillis)
        val utcMinutes = Math.floorMod(epochMillis, DAY_MS.toLong()) / 60_000.0
        val trueSolarMinutes = utcMinutes + state.equationOfTimeMinutes + 4.0 * longitude
        val hourAngle = trueSolarMinutes / 4.0 - 180.0
        val cosZenith = sin(latitude.rad()) * sin(state.declination.rad()) +
            cos(latitude.rad()) * cos(state.declination.rad()) * cos(hourAngle.rad())
        return 90.0 - acos(cosZenith.coerceIn(-1.0, 1.0)).deg()
    }

    /** Sunrise and sunset (upper limb with refraction) for [date] in [zone]; null during polar day or night. */
    fun sunriseSunset(date: LocalDate, latitude: Double, longitude: Double, zone: ZoneId): Pair<ZonedDateTime, ZonedDateTime>? {
        val midnightUtc = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        fun event(rising: Boolean): ZonedDateTime? {
            // Two passes: estimate at local noon, then refine at the event time.
            var minutes = 720.0 - 4.0 * longitude
            repeat(2) {
                val state = sun(midnightUtc + (minutes * 60_000).toLong())
                val cosHourAngle = cos(RISE_ZENITH.rad()) / (cos(latitude.rad()) * cos(state.declination.rad())) -
                    tan(latitude.rad()) * tan(state.declination.rad())
                if (cosHourAngle !in -1.0..1.0) return null
                val hourAngle = acos(cosHourAngle).deg()
                val noon = 720.0 - 4.0 * longitude - state.equationOfTimeMinutes
                minutes = if (rising) noon - 4.0 * hourAngle else noon + 4.0 * hourAngle
            }
            return Instant.ofEpochMilli(midnightUtc + (minutes * 60_000).toLong()).atZone(zone)
        }
        val rise = event(true) ?: return null
        val set = event(false) ?: return null
        return rise to set
    }
}
