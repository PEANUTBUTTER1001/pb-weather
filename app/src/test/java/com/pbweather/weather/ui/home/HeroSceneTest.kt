package com.pbweather.weather.ui.home

import com.pbweather.weather.domain.ObservedWeather
import com.pbweather.weather.domain.Precipitation
import com.pbweather.weather.domain.PrecipitationKind
import com.pbweather.weather.domain.SkyCondition
import com.pbweather.weather.ui.theme.ThemeMode
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeroSceneTest {
    private val kst = ZoneId.of("Asia/Seoul")
    private fun at(hour: Int) = LocalDateTime.of(2026, 12, 1, hour, 0).atZone(kst).toInstant().toEpochMilli()

    @Test fun `sky decides sun and cloud weights`() {
        val clear = HeroScene.from(SkyCondition.CLEAR, null, null, null, null)
        assertEquals(1f, clear.sunVisibility, 0f)
        assertEquals(0f, clear.cloudCover, 0f)
        val cloudy = HeroScene.from(SkyCondition.CLOUDY, null, null, null, null)
        assertEquals(0f, cloudy.sunVisibility, 0f)
        assertTrue(cloudy.cloudCover > .8f)
        assertEquals(0f, cloudy.rain, 0f)
    }

    @Test fun `precipitation intensity follows the hourly amount`() {
        assertEquals(0f, HeroScene.intensity(null), 0f)
        assertEquals(0f, HeroScene.intensity(Precipitation("강수없음", PrecipitationKind.NONE)), 0f)
        assertEquals(.25f, HeroScene.intensity(Precipitation("0.1mm", PrecipitationKind.EXACT, 0.1)), .01f)
        assertEquals(.5f, HeroScene.intensity(Precipitation("3mm", PrecipitationKind.EXACT, 3.0)), .01f)
        assertEquals(1f, HeroScene.intensity(Precipitation("30~50mm", PrecipitationKind.RANGE)), 0f)
        val light = HeroScene.from(
            SkyCondition.RAIN,
            ObservedWeather(precipitation = Precipitation("0.5", PrecipitationKind.EXACT, 0.5)),
            null,
            null,
            null
        )
        val heavy = HeroScene.from(
            SkyCondition.RAIN,
            ObservedWeather(precipitation = Precipitation("12", PrecipitationKind.EXACT, 12.0)),
            null,
            null,
            null
        )
        assertTrue(heavy.rain > light.rain)
        val unreported = HeroScene.from(SkyCondition.SNOW, null, null, null, null)
        assertEquals(.45f, unreported.snow, 0f)
        val sleet = HeroScene.from(SkyCondition.SLEET, null, null, null, null)
        assertTrue(sleet.rain > 0f && sleet.snow > 0f)
    }

    @Test fun `wind blows toward the opposite of the reported direction`() {
        val westerly = HeroScene.from(SkyCondition.RAIN, ObservedWeather(windMs = 10.0, windDirection = 270.0), null, null, null)
        assertTrue("west wind flows right", westerly.windX > 0.4f)
        val easterly = HeroScene.from(SkyCondition.RAIN, ObservedWeather(windMs = 10.0, windDirection = 90.0), null, null, null)
        assertTrue("east wind flows left", easterly.windX < -0.4f)
        val calm = HeroScene.from(SkyCondition.RAIN, ObservedWeather(windMs = 0.0, windDirection = 270.0), null, null, null)
        assertEquals(0f, calm.windX, 0f)
    }

    @Test fun `humidity above eighty percent adds fog`() {
        assertEquals(0f, HeroScene.from(SkyCondition.CLOUDY, ObservedWeather(humidity = 70.0), null, null, null).fog, 0f)
        assertEquals(.8f, HeroScene.from(SkyCondition.CLOUDY, ObservedWeather(humidity = 100.0), null, null, null).fog, .001f)
    }

    @Test fun `sun elevation comes from the clock and coordinates`() {
        val noon = HeroScene.from(SkyCondition.CLEAR, null, at(12), 37.5, 127.0)
        val night = HeroScene.from(SkyCondition.CLEAR, null, at(23), 37.5, 127.0)
        assertTrue(noon.sunElevation > 20f)
        assertTrue(night.sunElevation < -20f)
        assertEquals(0f, HeroMotionPolicy.dayPhase(noon.sunElevation), 0f)
        assertEquals(2f, HeroMotionPolicy.dayPhase(night.sunElevation), 0f)
        assertEquals(1f, HeroMotionPolicy.dayPhase(0f), 0f)
    }

    @Test fun `lerp blends weights and switches the sky at half way`() {
        val a = HeroScene.from(SkyCondition.CLEAR, null, null, null, null)
        val b = HeroScene.from(SkyCondition.RAIN, null, null, null, null)
        val mid = HeroScene.lerp(a, b, .5f)
        assertEquals((a.cloudCover + b.cloudCover) / 2, mid.cloudCover, .001f)
        assertEquals(SkyCondition.RAIN, mid.sky)
        assertEquals(SkyCondition.CLEAR, HeroScene.lerp(a, b, .49f).sky)
        assertEquals(a, HeroScene.lerp(a, b, -1f))
        assertEquals(1500, HeroScene.TRANSITION_MILLIS)
    }

    @Test fun `thermal pressure steps the tier down then stops it`() {
        val base = HeroMotionSignals(35, ThemeMode.LIGHT, SkyCondition.CLEAR, true, 1f, false, false, 12288L, 8)
        assertEquals(HeroMotionTier.HIGH, HeroMotionPolicy.resolve(base))
        assertEquals(HeroMotionTier.MEDIUM, HeroMotionPolicy.resolve(base.copy(thermalStatus = 2)))
        assertEquals(HeroMotionTier.STATIC, HeroMotionPolicy.resolve(base.copy(thermalStatus = 3)))
        val budget = base.copy(totalMemoryMb = 3072L)
        assertEquals(HeroMotionTier.MEDIUM, HeroMotionPolicy.resolve(budget))
        assertEquals(HeroMotionTier.STATIC, HeroMotionPolicy.resolve(budget.copy(thermalStatus = 2)))
    }

    @Test fun `frame pacing tolerates vsync jitter`() {
        val medium = HeroMotionPolicy.frameIntervalNanos(HeroMotionTier.MEDIUM)
        assertTrue(HeroMotionPolicy.frameDue(33_300_000L, medium))
        assertTrue(!HeroMotionPolicy.frameDue(16_700_000L, medium))
        val high = HeroMotionPolicy.frameIntervalNanos(HeroMotionTier.HIGH)
        assertTrue(HeroMotionPolicy.frameDue(16_600_000L, high))
        assertTrue(HeroMotionPolicy.frameDue(0L, HeroMotionPolicy.frameIntervalNanos(HeroMotionTier.STATIC)).not())
    }
}
