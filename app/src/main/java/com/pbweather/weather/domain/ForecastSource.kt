package com.pbweather.weather.domain

import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

data class ForecastState(
    val now: Resource<ObservedWeather> = Resource(),
    val hourly: Resource<ForecastData> = Resource(),
    val weekly: Resource<List<DailyForecast>> = Resource()
)
interface ForecastSource {
    fun observe(region: Region): Flow<ForecastState>
    suspend fun refresh(region: Region)
}
class ObserveForecast @Inject constructor(private val source: ForecastSource) {
    operator fun invoke(region: Region): Flow<ForecastState> = source.observe(region)
    suspend fun refresh(region: Region) = source.refresh(region)
}
enum class SkyCondition { CLEAR, PARTLY, CLOUDY, RAIN, SLEET, SNOW, UNKNOWN }
object WeatherCondition {
    fun from(sky: Int?, precipitationType: Int?): SkyCondition = when (precipitationType) {
        1, 4, 5 -> SkyCondition.RAIN
        2, 6 -> SkyCondition.SLEET
        3, 7 -> SkyCondition.SNOW
        else -> when (sky) {
            1 -> SkyCondition.CLEAR
            3 -> SkyCondition.PARTLY
            4 -> SkyCondition.CLOUDY
            else -> SkyCondition.UNKNOWN
        }
    }

    /**
     * Daily weather label to a symbol: short-term days store enum names, mid-term days store KMA text
     * such as `구름많고 비/눈` or `흐리고 소나기`. Precipitation wording wins over cloud wording.
     */
    fun fromLabel(label: String?): SkyCondition {
        val text = label?.trim().orEmpty()
        if (text.isEmpty()) return SkyCondition.UNKNOWN
        SkyCondition.entries.firstOrNull { it.name == text }?.let { return it }
        return when {
            "비/눈" in text || "눈/비" in text -> SkyCondition.SLEET
            "눈" in text -> SkyCondition.SNOW
            "비" in text || "소나기" in text -> SkyCondition.RAIN
            "흐" in text -> SkyCondition.CLOUDY
            "구름" in text -> SkyCondition.PARTLY
            "맑" in text -> SkyCondition.CLEAR
            else -> SkyCondition.UNKNOWN
        }
    }
}
