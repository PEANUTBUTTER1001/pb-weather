package com.pbweather.weather.ui.home

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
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
}

/**
 * Hero weather symbol built from the same vector shapes as [WeatherSymbol], split into layers so the sun
 * turns slowly, clouds drift and precipitation falls. With [animate] false it renders the static symbol.
 */
@Composable
fun AnimatedWeatherSymbol(sky: SkyCondition, animate: Boolean, modifier: Modifier = Modifier, size: Dp = Dims.symbol) {
    if (!animate || sky == SkyCondition.UNKNOWN) {
        WeatherSymbol(sky, modifier)
        return
    }
    val label = skyLabel(sky)
    val unit = with(LocalDensity.current) { (size / SymbolMotion.VIEWPORT_UNITS).toPx() }
    val motion = rememberInfiniteTransition(label = "heroSymbol")
    Box(modifier.size(size).semantics { contentDescription = label }) {
        when (sky) {
            SkyCondition.CLEAR -> {
                val rays = motion.linear(360f, SymbolMotion.RAY_REVOLUTION_MS)
                val breath = motion.pingPong(1f, SymbolMotion.CORE_BREATH_SCALE, SymbolMotion.CORE_BREATH_MS)
                Layer(R.drawable.design_weather_layer_sun_rays) { rotationZ = rays.value }
                Layer(R.drawable.design_weather_layer_sun_core) {
                    scaleX = breath.value
                    scaleY = breath.value
                }
            }
            SkyCondition.PARTLY -> {
                val breath = motion.pingPong(1f, SymbolMotion.CORE_BREATH_SCALE, SymbolMotion.CORE_BREATH_MS)
                val drift = motion.pingPong(-SymbolMotion.CLOUD_DRIFT_UNITS, SymbolMotion.CLOUD_DRIFT_UNITS, SymbolMotion.CLOUD_DRIFT_MS)
                Layer(R.drawable.design_weather_layer_partly_sun) {
                    // Pivot on the small sun (12.5, 12 in the 32-unit viewport).
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(12.5f / 32f, 12f / 32f)
                    scaleX = breath.value
                    scaleY = breath.value
                }
                Layer(R.drawable.design_weather_layer_partly_cloud) { translationX = drift.value * unit }
            }
            SkyCondition.CLOUDY -> {
                val drift = motion.pingPong(-SymbolMotion.CLOUD_DRIFT_UNITS, SymbolMotion.CLOUD_DRIFT_UNITS, SymbolMotion.CLOUD_DRIFT_MS)
                Layer(R.drawable.design_weather_layer_cloud) { translationX = drift.value * unit }
            }
            SkyCondition.RAIN -> {
                Falling(
                    motion,
                    R.drawable.design_weather_layer_rain_drops,
                    SymbolMotion.RAIN_FALL_MS,
                    SymbolMotion.RAIN_FALL_UNITS,
                    0f,
                    unit
                )
                StormCloud(motion, unit)
            }
            SkyCondition.SLEET -> {
                Falling(
                    motion,
                    R.drawable.design_weather_layer_sleet_drops,
                    SymbolMotion.RAIN_FALL_MS,
                    SymbolMotion.RAIN_FALL_UNITS,
                    0f,
                    unit
                )
                Falling(
                    motion,
                    R.drawable.design_weather_layer_sleet_flake,
                    SymbolMotion.SNOW_FALL_MS,
                    SymbolMotion.SNOW_FALL_UNITS,
                    SymbolMotion.SNOW_SWAY_UNITS,
                    unit
                )
                StormCloud(motion, unit)
            }
            SkyCondition.SNOW -> {
                Falling(
                    motion,
                    R.drawable.design_weather_layer_snow_flakes,
                    SymbolMotion.SNOW_FALL_MS,
                    SymbolMotion.SNOW_FALL_UNITS,
                    SymbolMotion.SNOW_SWAY_UNITS,
                    unit
                )
                StormCloud(motion, unit)
            }
            SkyCondition.UNKNOWN -> Unit
        }
    }
}

@Composable private fun androidx.compose.foundation.layout.BoxScope.Layer(
    @DrawableRes resource: Int,
    transform: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit
) {
    Image(painterResource(resource), null, Modifier.matchParentSize().graphicsLayer(transform))
}

@Composable private fun androidx.compose.foundation.layout.BoxScope.StormCloud(motion: InfiniteTransition, unit: Float) {
    val drift = motion.pingPong(-SymbolMotion.CLOUD_DRIFT_UNITS * .6f, SymbolMotion.CLOUD_DRIFT_UNITS * .6f, SymbolMotion.CLOUD_DRIFT_MS)
    Layer(R.drawable.design_weather_layer_storm_cloud) { translationX = drift.value * unit }
}

/** Two copies half a cycle apart: each falls a short distance and fades, so the stream never pauses. */
@Composable private fun androidx.compose.foundation.layout.BoxScope.Falling(
    motion: InfiniteTransition,
    @DrawableRes resource: Int,
    periodMs: Int,
    fallUnits: Float,
    swayUnits: Float,
    unit: Float
) {
    val phase = motion.linear(1f, periodMs)
    for (offset in listOf(0f, .5f)) {
        Layer(resource) {
            val t = (phase.value + offset) % 1f
            translationY = (t - .35f) * fallUnits * unit
            translationX = kotlin.math.sin(t * 2f * Math.PI.toFloat()) * swayUnits * unit
            // Fade in over the first fifth and out over the last third; no hard on/off steps.
            alpha = when {
                t < .2f -> t / .2f
                t > .67f -> (1f - t) / .33f
                else -> 1f
            }
        }
    }
}

@Composable private fun InfiniteTransition.linear(target: Float, periodMs: Int): State<Float> =
    animateFloat(0f, target, infiniteRepeatable(tween(periodMs, easing = LinearEasing)), label = "linear")

@Composable private fun InfiniteTransition.pingPong(from: Float, to: Float, periodMs: Int): State<Float> =
    animateFloat(from, to, infiniteRepeatable(tween(periodMs / 2), RepeatMode.Reverse), label = "pingPong")
