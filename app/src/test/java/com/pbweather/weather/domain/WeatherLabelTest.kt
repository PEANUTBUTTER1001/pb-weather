package com.pbweather.weather.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class WeatherLabelTest {
    @Test fun `mid term KMA wording maps to symbols`() {
        val cases = mapOf(
            "맑음" to SkyCondition.CLEAR,
            "구름많음" to SkyCondition.PARTLY,
            "구름많고 비" to SkyCondition.RAIN,
            "구름많고 눈" to SkyCondition.SNOW,
            "구름많고 비/눈" to SkyCondition.SLEET,
            "구름많고 소나기" to SkyCondition.RAIN,
            "흐림" to SkyCondition.CLOUDY,
            "흐리고 비" to SkyCondition.RAIN,
            "흐리고 눈" to SkyCondition.SNOW,
            "흐리고 비/눈" to SkyCondition.SLEET,
            "흐리고 눈/비" to SkyCondition.SLEET,
            "흐리고 소나기" to SkyCondition.RAIN
        )
        cases.forEach { (label, expected) -> assertEquals(label, expected, WeatherCondition.fromLabel(label)) }
    }

    @Test fun `short term enum names and blanks`() {
        assertEquals(SkyCondition.CLEAR, WeatherCondition.fromLabel("CLEAR"))
        assertEquals(SkyCondition.SLEET, WeatherCondition.fromLabel("SLEET"))
        assertEquals(SkyCondition.UNKNOWN, WeatherCondition.fromLabel(null))
        assertEquals(SkyCondition.UNKNOWN, WeatherCondition.fromLabel("  "))
        assertEquals(SkyCondition.UNKNOWN, WeatherCondition.fromLabel("알수없음"))
    }
}
