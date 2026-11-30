package com.pbweather.weather.ui.home

import com.pbweather.weather.core.time.SolarPosition
import com.pbweather.weather.domain.ObservedWeather
import com.pbweather.weather.domain.Precipitation
import com.pbweather.weather.domain.PrecipitationKind
import com.pbweather.weather.domain.SkyCondition
import kotlin.math.PI
import kotlin.math.sin

/**
 * Continuous description of what the hero should depict. Every field is a 0..1 weight (or degrees for
 * [sunElevation], −1..1 for [windX]) so two scenes can be blended during a weather change.
 */
data class HeroScene(
    val sky: SkyCondition,
    val sunVisibility: Float,
    val cloudCover: Float,
    val rain: Float,
    val snow: Float,
    val fog: Float,
    val windX: Float,
    val windSpeed: Float,
    val sunElevation: Float
) {
    companion object {
        /** Seoul city hall; used only when the selected region has no coordinates. */
        const val DEFAULT_LATITUDE = 37.5665
        const val DEFAULT_LONGITUDE = 126.978
        const val TRANSITION_MILLIS = 1500
        private const val DEFAULT_RAIN_INTENSITY = 0.45f
        private const val DEFAULT_ELEVATION = 45f

        fun from(sky: SkyCondition, weather: ObservedWeather?, epochMillis: Long?, latitude: Double?, longitude: Double?): HeroScene {
            val intensity = intensity(weather?.precipitation)
            val wet = sky == SkyCondition.RAIN || sky == SkyCondition.SLEET || sky == SkyCondition.SNOW
            val amount = if (wet) intensity.takeIf { it > 0f } ?: DEFAULT_RAIN_INTENSITY else 0f
            val speed = HeroMotionPolicy.normalizeWind(weather?.windMs)
            // KMA VEC is where the wind blows from; the scene flows toward the opposite side (east = right).
            val toward = weather?.windDirection?.takeIf { it.isFinite() }?.let { (it + 180.0) * PI / 180.0 }
            val windX = toward?.let { (sin(it) * speed).toFloat() } ?: 0f
            val elevation = epochMillis?.takeIf { it > 0 }?.let {
                SolarPosition.elevation(it, latitude ?: DEFAULT_LATITUDE, longitude ?: DEFAULT_LONGITUDE).toFloat()
            } ?: DEFAULT_ELEVATION
            return HeroScene(
                sky = sky,
                sunVisibility = when (sky) {
                    SkyCondition.CLEAR -> 1f
                    SkyCondition.PARTLY -> .55f
                    else -> 0f
                },
                cloudCover = when (sky) {
                    SkyCondition.CLEAR, SkyCondition.UNKNOWN -> 0f
                    SkyCondition.PARTLY -> .45f
                    SkyCondition.CLOUDY -> .85f
                    SkyCondition.RAIN, SkyCondition.SLEET -> .75f
                    SkyCondition.SNOW -> .7f
                },
                rain = when (sky) {
                    SkyCondition.RAIN -> amount
                    SkyCondition.SLEET -> amount * .6f
                    else -> 0f
                },
                snow = when (sky) {
                    SkyCondition.SNOW -> amount
                    SkyCondition.SLEET -> amount * .6f
                    else -> 0f
                },
                fog = weather?.humidity?.takeIf { it.isFinite() }?.let { ((it.toFloat() - 80f) / 20f).coerceIn(0f, 1f) * .8f } ?: 0f,
                windX = windX.coerceIn(-1f, 1f),
                windSpeed = speed,
                sunElevation = elevation
            )
        }

        /** 1-hour precipitation to a 0..1 visual intensity; 0 when nothing usable was reported. */
        fun intensity(value: Precipitation?): Float {
            if (value == null || value.kind == PrecipitationKind.NONE) return 0f
            val mm = value.exactMm ?: when (value.kind) {
                PrecipitationKind.QUALITATIVE -> when (value.text) {
                    "1" -> 0.8
                    "2" -> 4.0
                    "3" -> 12.0
                    else -> null
                }
                else -> Regex("""\d+(?:\.\d+)?""").find(value.text)?.value?.toDoubleOrNull()
            } ?: return 0f
            return (0.25 + mm / 12.0).toFloat().coerceIn(0.25f, 1f)
        }

        fun lerp(a: HeroScene, b: HeroScene, t: Float): HeroScene {
            val k = t.coerceIn(0f, 1f)
            fun mix(x: Float, y: Float) = x + (y - x) * k
            return HeroScene(
                sky = if (k < .5f) a.sky else b.sky,
                sunVisibility = mix(a.sunVisibility, b.sunVisibility),
                cloudCover = mix(a.cloudCover, b.cloudCover),
                rain = mix(a.rain, b.rain),
                snow = mix(a.snow, b.snow),
                fog = mix(a.fog, b.fog),
                windX = mix(a.windX, b.windX),
                windSpeed = mix(a.windSpeed, b.windSpeed),
                sunElevation = mix(a.sunElevation, b.sunElevation)
            )
        }
    }
}
