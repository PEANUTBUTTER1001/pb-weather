package com.pbweather.weather.ui.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.pbweather.weather.R
import com.pbweather.weather.domain.SkyCondition
import com.pbweather.weather.ui.components.WeatherSymbol
import com.pbweather.weather.ui.components.skyLabel
import com.pbweather.weather.ui.theme.Dims
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Motion limits for the hero symbol; slow, small and never flashing (WCAG 2.3.1). */
object SymbolMotion {
    /** 5°/s: one revolution every 72 s. */
    const val RAY_REVOLUTION_MS = 72_000
    const val CORE_BREATH_MS = 4_000
    const val CORE_BREATH_SCALE = 1.02f
    const val CLOUD_DRIFT_MS = 8_000
    const val CLOUD_DRIFT_UNITS = 1f
    const val RAIN_FALL_MS = 1_100
    const val RAIN_FALL_UNITS = 2.5f
    const val SNOW_FALL_MS = 2_400
    const val SNOW_FALL_UNITS = 3.5f
    const val SNOW_SWAY_UNITS = .8f
    const val VIEWPORT_UNITS = 32f

    /** 0..1 position within a repeating cycle of [periodMs] at [seconds]. */
    fun phase(seconds: Float, periodMs: Int): Float = ((seconds * 1000f / periodMs) % 1f + 1f) % 1f

    /** Smooth back-and-forth between -1 and 1 (no hard turnarounds). */
    fun swing(seconds: Float, periodMs: Int): Float = sin(phase(seconds, periodMs) * 2f * PI.toFloat())

    /** Fade in over the first fifth and out over the last third of a fall; no on/off steps. */
    fun fallAlpha(t: Float): Float = when {
        t < .2f -> t / .2f
        t > .67f -> (1f - t) / .33f
        else -> 1f
    }
}

/**
 * Hero weather symbol built from the same vector shapes as [WeatherSymbol], split into layers so the sun
 * turns slowly, clouds drift and precipitation falls. [time] is the hero's frame clock in seconds; it is read
 * only inside draw layers, so the symbol repaints on the hero's throttled frames without recomposing.
 * With [animate] false it renders the static symbol.
 */
@Composable
fun AnimatedWeatherSymbol(sky: SkyCondition, animate: Boolean, time: () -> Float, modifier: Modifier = Modifier, size: Dp = Dims.symbol) {
    if (!animate || sky == SkyCondition.UNKNOWN) {
        WeatherSymbol(sky, modifier)
        return
    }
    val label = skyLabel(sky)
    val unit = with(LocalDensity.current) { (size / SymbolMotion.VIEWPORT_UNITS).toPx() }
    Box(modifier.size(size).semantics { contentDescription = label }) {
        when (sky) {
            SkyCondition.CLEAR -> {
                Layer(R.drawable.design_weather_layer_sun_rays) {
                    rotationZ =
                        SymbolMotion.phase(time(), SymbolMotion.RAY_REVOLUTION_MS) * 360f
                }
                Layer(R.drawable.design_weather_layer_sun_core) { breathe(time()) }
            }
            SkyCondition.PARTLY -> {
                Layer(R.drawable.design_weather_layer_partly_sun) {
                    // Pivot on the small sun (12.5, 12 in the 32-unit viewport).
                    transformOrigin = TransformOrigin(12.5f / 32f, 12f / 32f)
                    breathe(time())
                }
                Layer(R.drawable.design_weather_layer_partly_cloud) {
                    translationX = SymbolMotion.swing(time(), SymbolMotion.CLOUD_DRIFT_MS) * SymbolMotion.CLOUD_DRIFT_UNITS * unit
                }
            }
            SkyCondition.CLOUDY -> Layer(R.drawable.design_weather_layer_cloud) {
                translationX = SymbolMotion.swing(time(), SymbolMotion.CLOUD_DRIFT_MS) * SymbolMotion.CLOUD_DRIFT_UNITS * unit
            }
            SkyCondition.RAIN -> {
                Falling(R.drawable.design_weather_layer_rain_drops, SymbolMotion.RAIN_FALL_MS, SymbolMotion.RAIN_FALL_UNITS, 0f, unit, time)
                StormCloud(unit, time)
            }
            SkyCondition.SLEET -> {
                Falling(
                    R.drawable.design_weather_layer_sleet_drops,
                    SymbolMotion.RAIN_FALL_MS,
                    SymbolMotion.RAIN_FALL_UNITS,
                    0f,
                    unit,
                    time
                )
                Falling(
                    R.drawable.design_weather_layer_sleet_flake,
                    SymbolMotion.SNOW_FALL_MS,
                    SymbolMotion.SNOW_FALL_UNITS,
                    SymbolMotion.SNOW_SWAY_UNITS,
                    unit,
                    time
                )
                StormCloud(unit, time)
            }
            SkyCondition.SNOW -> {
                Falling(
                    R.drawable.design_weather_layer_snow_flakes,
                    SymbolMotion.SNOW_FALL_MS,
                    SymbolMotion.SNOW_FALL_UNITS,
                    SymbolMotion.SNOW_SWAY_UNITS,
                    unit,
                    time
                )
                StormCloud(unit, time)
            }
            SkyCondition.UNKNOWN -> Unit
        }
    }
}

private fun GraphicsLayerScope.breathe(seconds: Float) {
    val scale =
        1f +
            (SymbolMotion.CORE_BREATH_SCALE - 1f) * (
                1f - cos(
                    SymbolMotion.phase(seconds, SymbolMotion.CORE_BREATH_MS) * 2f * PI.toFloat()
                )
                ) /
            2f
    scaleX = scale
    scaleY = scale
}

@Composable private fun BoxScope.Layer(@DrawableRes resource: Int, transform: GraphicsLayerScope.() -> Unit) {
    Image(painterResource(resource), null, Modifier.matchParentSize().graphicsLayer(transform))
}

@Composable private fun BoxScope.StormCloud(unit: Float, time: () -> Float) {
    Layer(R.drawable.design_weather_layer_storm_cloud) {
        translationX = SymbolMotion.swing(time(), SymbolMotion.CLOUD_DRIFT_MS) * SymbolMotion.CLOUD_DRIFT_UNITS * .6f * unit
    }
}

/** Two copies half a cycle apart: each falls a short distance and fades, so the stream never pauses. */
@Composable private fun BoxScope.Falling(
    @DrawableRes resource: Int,
    periodMs: Int,
    fallUnits: Float,
    swayUnits: Float,
    unit: Float,
    time: () -> Float
) {
    for (offset in listOf(0f, .5f)) {
        Layer(resource) {
            val t = (SymbolMotion.phase(time(), periodMs) + offset) % 1f
            translationY = (t - .35f) * fallUnits * unit
            translationX = sin(t * 2f * PI.toFloat()) * swayUnits * unit
            alpha = SymbolMotion.fallAlpha(t)
        }
    }
}
