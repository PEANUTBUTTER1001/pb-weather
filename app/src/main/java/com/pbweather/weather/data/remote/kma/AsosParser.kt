package com.pbweather.weather.data.remote.kma

import com.pbweather.weather.core.time.ReleaseTimeCalculator
import com.pbweather.weather.data.remote.number
import com.pbweather.weather.data.remote.text
import com.pbweather.weather.domain.DailyObservation
import com.pbweather.weather.domain.DataKind
import com.pbweather.weather.domain.DateRange
import com.pbweather.weather.domain.Provider
import com.pbweather.weather.domain.SourceMeta
import java.time.LocalDate
import kotlinx.serialization.json.JsonObject

object AsosParser {
    /** Marks rows parsed with the blank-means-dry rule so older cached nulls can be fetched once more. */
    const val RAIN_RULE = "rain2"

    /** True for a cached row whose missing rainfall came from the earlier blank-means-missing parser. */
    fun needsRainReparse(observation: DailyObservation): Boolean =
        observation.precipitation == null && !observation.meta.version.endsWith("_$RAIN_RULE")

    /**
     * Daily rainfall. ASOS leaves `sumRn` and `sumRnDur` both blank on days without precipitation, while
     * trace days carry `sumRn = 0.0` with a duration (live evidence: docs/evidence/ASOS_RAINFALL). So a blank
     * amount with a present-but-blank duration is 0.0 mm; a blank amount with a duration, an unparsable
     * value or a response without the duration field stays missing (null).
     */
    fun rainfall(row: JsonObject): Double? {
        row.number("sumRn")?.let { return it.takeIf { value -> value >= 0 } }
        val amount = row.text("sumRn")
        val duration = row.text("sumRnDur")
        return if (amount.isNullOrBlank() && "sumRnDur" in row && duration.isNullOrBlank()) 0.0 else null
    }

    fun observations(items: List<JsonObject>, station: String, range: DateRange, receivedAt: Long): List<DailyObservation> =
        items.mapNotNull { row ->
            if (row.text("stnId") != station) return@mapNotNull null
            val date = runCatching { LocalDate.parse(row.text("tm")) }.getOrNull() ?: return@mapNotNull null
            if (date < range.start || date > range.end) return@mapNotNull null
            val begin = date.atStartOfDay(ReleaseTimeCalculator.KST).toInstant().toEpochMilli()
            val meta = SourceMeta(
                Provider.KMA,
                DataKind.HISTORY,
                station,
                receivedAt,
                validFrom = begin,
                validTo = begin + 86400000,
                version = "${station}_${date}_$RAIN_RULE"
            )
            DailyObservation(
                station, date.toString(), row.number("avgTa"), row.number("maxTa"), row.number("minTa"),
                rainfall(row), row.number("avgWs")?.takeIf { it >= 0 },
                row.number("avgRhm")?.takeIf { it in 0.0..100.0 }, meta
            )
        }.distinctBy { it.date }.sortedBy { it.date }
}
