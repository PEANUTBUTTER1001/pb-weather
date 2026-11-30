package com.pbweather.weather.core.time

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SolarPositionTest {
    private val kst = ZoneId.of("Asia/Seoul")
    private val seoulLat = 37.5665
    private val seoulLon = 126.978

    private fun minutesApart(actual: ZonedDateTime, expected: LocalTime) =
        abs(actual.toLocalTime().toSecondOfDay() - expected.toSecondOfDay()) / 60.0

    @Test fun `seoul solstice sunrise and sunset within two minutes`() {
        val june = requireNotNull(SolarPosition.sunriseSunset(LocalDate.of(2026, 6, 21), seoulLat, seoulLon, kst))
        assertTrue(minutesApart(june.first, LocalTime.of(5, 11)) <= 2.0)
        assertTrue(minutesApart(june.second, LocalTime.of(19, 57)) <= 2.0)
        val december = requireNotNull(SolarPosition.sunriseSunset(LocalDate.of(2026, 12, 21), seoulLat, seoulLon, kst))
        assertTrue(minutesApart(december.first, LocalTime.of(7, 43)) <= 2.0)
        assertTrue(minutesApart(december.second, LocalTime.of(17, 17)) <= 2.0)
    }

    @Test fun `noon elevation matches latitude and declination`() {
        fun maxElevation(date: LocalDate): Double = (0 until 24 * 12).maxOf { step ->
            val at = date.atStartOfDay(kst).plusMinutes(step * 5L).toInstant().toEpochMilli()
            SolarPosition.elevation(at, seoulLat, seoulLon)
        }
        assertEquals(75.87, maxElevation(LocalDate.of(2026, 6, 21)), 0.5)
        assertEquals(29.00, maxElevation(LocalDate.of(2026, 12, 21)), 0.5)
    }

    @Test fun `night is below the horizon and noon above`() {
        val day = LocalDate.of(2026, 12, 1)
        val midnight = day.atTime(0, 30).atZone(kst).toInstant().toEpochMilli()
        val noon = day.atTime(12, 30).atZone(kst).toInstant().toEpochMilli()
        assertTrue(SolarPosition.elevation(midnight, seoulLat, seoulLon) < -30)
        assertTrue(SolarPosition.elevation(noon, seoulLat, seoulLon) > 25)
    }
}
