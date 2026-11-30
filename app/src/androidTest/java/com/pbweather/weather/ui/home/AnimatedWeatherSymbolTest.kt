package com.pbweather.weather.ui.home

import android.graphics.Bitmap
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.pbweather.weather.domain.SkyCondition
import com.pbweather.weather.ui.theme.Palette
import com.pbweather.weather.ui.theme.ThemeMode
import com.pbweather.weather.ui.theme.WeatherTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AnimatedWeatherSymbolTest {
    @get:Rule val compose = createComposeRule()

    private val sky = mutableStateOf(SkyCondition.CLEAR)
    private val animate = mutableStateOf(true)
    private val clock = mutableFloatStateOf(0f)

    private fun show() {
        compose.setContent {
            WeatherTheme(ThemeMode.LIGHT, Palette.INDIGO) {
                AnimatedWeatherSymbol(sky.value, animate.value, time = { clock.floatValue })
            }
        }
    }

    private fun frames(condition: SkyCondition, moving: Boolean): Pair<Bitmap, Bitmap> {
        compose.runOnUiThread {
            sky.value = condition
            animate.value = moving
            clock.floatValue = 0.2f
        }
        val first = compose.onRoot().captureToImage().asAndroidBitmap()
        compose.runOnUiThread { clock.floatValue = 0.9f }
        val second = compose.onRoot().captureToImage().asAndroidBitmap()
        return first to second
    }

    @Test fun everyWeatherMovesWithTheClockAndStopsWhenStatic() {
        show()
        val skies = listOf(
            SkyCondition.CLEAR,
            SkyCondition.PARTLY,
            SkyCondition.CLOUDY,
            SkyCondition.RAIN,
            SkyCondition.SLEET,
            SkyCondition.SNOW
        )
        for (condition in skies) {
            val (a, b) = frames(condition, moving = true)
            assertFalse("$condition should change between frames", a.sameAs(b))
        }
        for (condition in skies) {
            val (a, b) = frames(condition, moving = false)
            assertTrue("$condition must stay still", a.sameAs(b))
        }
    }

    @Test fun motionStaysSlowSmallAndSmooth() {
        val raysDegreesPerSecond = 360f / (SymbolMotion.RAY_REVOLUTION_MS / 1000f)
        assertTrue(raysDegreesPerSecond <= 6f)
        assertTrue(SymbolMotion.CORE_BREATH_SCALE <= 1.02f)
        // Precipitation cycles fade in and out and none is shorter than 1/3 s, so nothing flashes above 3 Hz.
        assertTrue(SymbolMotion.RAIN_FALL_MS >= 334 && SymbolMotion.SNOW_FALL_MS >= 334)
        assertEquals(0f, SymbolMotion.fallAlpha(0f), 0f)
        assertEquals(1f, SymbolMotion.fallAlpha(.5f), 0f)
        assertEquals(.25f, SymbolMotion.phase(18f, SymbolMotion.RAY_REVOLUTION_MS), .0001f)
    }
}
