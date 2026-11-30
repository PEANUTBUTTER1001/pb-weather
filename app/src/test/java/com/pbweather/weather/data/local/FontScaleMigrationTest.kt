package com.pbweather.weather.data.local

import com.pbweather.weather.ui.theme.FontSize
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class FontScaleMigrationTest {
    private val json = Json { ignoreUnknownKeys = true }
    private fun legacy(font: String) = FontScaleMigration.migrate(json.decodeFromString<AppPreferences>("""{"font":"$font"}"""))

    @Test fun `old large becomes the new default and others keep their names`() {
        assertEquals("NORMAL", legacy("LARGE").font)
        assertEquals("NORMAL", legacy("NORMAL").font)
        assertEquals("EXTRA_LARGE", legacy("EXTRA_LARGE").font)
        assertEquals(FontScaleMigration.CURRENT, legacy("LARGE").fontScaleRevision)
    }

    @Test fun `migration runs once so a new large choice survives`() {
        val chosen = legacy("NORMAL").copy(font = "LARGE")
        assertEquals("LARGE", FontScaleMigration.migrate(chosen).font)
        val reloaded = json.decodeFromString<AppPreferences>(json.encodeToString(AppPreferences.serializer(), chosen))
        assertEquals("LARGE", FontScaleMigration.migrate(reloaded).font)
    }

    @Test fun `new scale keeps the former large look as default`() {
        assertEquals(1.15f, FontSize.NORMAL.scale, 0.0001f)
        assertEquals(1.15f * 1.15f, FontSize.LARGE.scale, 0.0001f)
        assertEquals(1.15f * 1.3f, FontSize.EXTRA_LARGE.scale, 0.0001f)
    }
}
