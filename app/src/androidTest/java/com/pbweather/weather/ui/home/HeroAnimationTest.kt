package com.pbweather.weather.ui.home

import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.test.platform.app.InstrumentationRegistry
import com.pbweather.weather.domain.ObservedWeather
import com.pbweather.weather.domain.SkyCondition
import com.pbweather.weather.ui.design.PrototypeFixtures
import com.pbweather.weather.ui.theme.Palette
import com.pbweather.weather.ui.theme.ThemeMode
import com.pbweather.weather.ui.theme.WeatherTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HeroAnimationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun activeShaderAnimatesForHighAndMediumTiers() {
        if (Build.VERSION.SDK_INT < HeroMotionPolicy.MIN_AGSL_SDK) return
        val sky = mutableStateOf(SkyCondition.CLEAR)
        val tier = mutableStateOf(HeroMotionTier.HIGH)
        compose.setContent {
            WeatherTheme(ThemeMode.LIGHT, Palette.INDIGO) {
                Box(Modifier.size(320.dp, 300.dp)) {
                    HeroWeather(
                        sky = sky.value,
                        mode = ThemeMode.LIGHT,
                        palette = Palette.INDIGO,
                        scene = testScene(sky.value, 6.5, 40f),
                        motionEnabled = true,
                        isVisible = true,
                        tierOverride = tier.value
                    )
                }
            }
        }
        val cases = listOf(
            HeroMotionTier.HIGH to SkyCondition.CLEAR,
            HeroMotionTier.MEDIUM to SkyCondition.RAIN,
            HeroMotionTier.HIGH to SkyCondition.SNOW
        )
        for ((targetTier, condition) in cases) {
            compose.runOnUiThread {
                tier.value = targetTier
                sky.value = condition
            }
            compose.waitForIdle()
            val first = compose.onRoot().captureToImage().asAndroidBitmap()
            SystemClock.sleep(500)
            val later = compose.onRoot().captureToImage().asAndroidBitmap()
            assertFalse("Expected AGSL animation frame change for $targetTier/$condition", first.sameAs(later))
        }
    }

    @Test fun staticHighContrastDisabledAndHiddenRemainStatic() {
        val mode = mutableStateOf(ThemeMode.LIGHT)
        val motionEnabled = mutableStateOf(true)
        val visible = mutableStateOf(true)
        val tier = mutableStateOf(HeroMotionTier.STATIC)
        compose.setContent {
            WeatherTheme(mode.value, Palette.INDIGO) {
                Box(Modifier.size(320.dp, 300.dp)) {
                    HeroWeather(
                        sky = SkyCondition.RAIN,
                        mode = mode.value,
                        palette = Palette.INDIGO,
                        scene = testScene(SkyCondition.RAIN, 8.0, 40f),
                        motionEnabled = motionEnabled.value,
                        isVisible = visible.value,
                        tierOverride = tier.value
                    )
                }
            }
        }
        val cases = listOf(
            Triple(ThemeMode.LIGHT, true, true) to HeroMotionTier.STATIC,
            Triple(ThemeMode.HIGH_CONTRAST, true, true) to HeroMotionTier.HIGH,
            Triple(ThemeMode.LIGHT, false, true) to HeroMotionTier.HIGH,
            Triple(ThemeMode.LIGHT, true, false) to HeroMotionTier.HIGH
        )
        for ((flags, targetTier) in cases) {
            compose.runOnUiThread {
                mode.value = flags.first
                motionEnabled.value = flags.second
                visible.value = flags.third
                tier.value = targetTier
            }
            compose.waitForIdle()
            val first = compose.onRoot().captureToImage().asAndroidBitmap()
            SystemClock.sleep(450)
            val later = compose.onRoot().captureToImage().asAndroidBitmap()
            assertTrue("Expected static hero for $flags/$targetTier", first.sameAs(later))
        }
    }

    @Test fun allSkyConditionsAndThemesRenderAndCaptureReadabilitySamples() {
        val sky = mutableStateOf(SkyCondition.CLEAR)
        val mode = mutableStateOf(ThemeMode.LIGHT)
        val elevation = mutableStateOf(40f)
        val active = mutableStateOf(false)
        compose.setContent {
            WeatherTheme(mode.value, Palette.INDIGO) {
                Box(Modifier.size(320.dp, 300.dp).testTag("sky-box")) {
                    HeroWeather(
                        sky = sky.value,
                        mode = mode.value,
                        palette = Palette.INDIGO,
                        scene = testScene(sky.value, 5.4, elevation.value),
                        motionEnabled = true,
                        isVisible = true,
                        tierOverride = when {
                            !active.value -> HeroMotionTier.STATIC
                            mode.value == ThemeMode.DARK -> HeroMotionTier.MEDIUM
                            else -> HeroMotionTier.HIGH
                        }
                    )
                }
            }
        }
        val box = compose.onNodeWithTag("sky-box").fetchSemanticsNode().let {
            androidx.compose.ui.geometry.Rect(it.positionOnScreen, it.size.toSize())
        }
        val directory = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)!!
            .resolve("agsl-shader").apply { mkdirs() }
        // Day, twilight and night sun heights for every sky and theme.
        val phases = listOf("DAY" to 40f, "TWILIGHT" to 2f, "NIGHT" to -30f)
        for (theme in ThemeMode.entries) {
            for (condition in SkyCondition.entries) {
                for ((phase, height) in phases) {
                    // Settle while static (idle sync works), then animate and screenshot without waiting for idle.
                    compose.runOnUiThread {
                        active.value = false
                        mode.value = theme
                        sky.value = condition
                        elevation.value = height
                    }
                    compose.waitForIdle()
                    compose.runOnUiThread { active.value = true }
                    compose.mainClock.advanceTimeBy(HeroScene.TRANSITION_MILLIS.toLong() + 100L)
                    SystemClock.sleep(400)
                    val screen = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
                    val frame = Bitmap.createBitmap(
                        screen,
                        box.left.toInt().coerceAtLeast(0),
                        box.top.toInt().coerceAtLeast(0),
                        box.width.toInt().coerceAtMost(screen.width - box.left.toInt().coerceAtLeast(0)),
                        box.height.toInt().coerceAtMost(screen.height - box.top.toInt().coerceAtLeast(0))
                    )
                    directory.resolve("${theme.name}-${condition.name}-$phase.png").outputStream().use {
                        frame.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                }
            }
        }
    }

    @Test fun homeHeroTextRemainsVisibleOverActiveShader() {
        val base = PrototypeFixtures.state()
        val nowData = base.data.forecast.now.data!!
        val hourlyData = base.data.forecast.hourly.data!!
        val mode = mutableStateOf(ThemeMode.LIGHT)
        val skyCode = mutableStateOf(1)
        val ptyCode = mutableStateOf(0)
        val heroTier = mutableStateOf(HeroMotionTier.STATIC)
        compose.setContent {
            val hours = hourlyData.hours.mapIndexed { idx, hour ->
                if (idx == 0) hour.copy(sky = skyCode.value, precipitationType = ptyCode.value) else hour
            }
            val fixture = base.copy(
                data = base.data.copy(
                    forecast = base.data.forecast.copy(
                        now = base.data.forecast.now.copy(
                            data = nowData.copy(precipitationType = ptyCode.value)
                        ),
                        hourly = base.data.forecast.hourly.copy(
                            data = hourlyData.copy(hours = hours)
                        )
                    )
                )
            )
            WeatherTheme(mode.value, Palette.INDIGO) {
                Surface(color = WeatherTheme.colors.ground, contentColor = WeatherTheme.colors.text) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalHeroTierOverride provides heroTier.value) {
                        HomeScreen(
                            state = fixture,
                            mode = mode.value,
                            palette = Palette.INDIGO,
                            list = rememberLazyListState(),
                            hoursList = rememberLazyListState(),
                            selectedHour = null,
                            onHour = {},
                            onDetails = {},
                            onHistory = {},
                            onRetry = {}
                        )
                    }
                }
            }
        }
        val directory = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)!!
            .resolve("agsl-shader").apply { mkdirs() }
        val samples = listOf(
            "CLEAR" to (1 to 0),
            "CLOUDY" to (4 to 0),
            "RAIN" to (4 to 1),
            "SNOW" to (4 to 3)
        )
        for (theme in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            for ((label, codes) in samples) {
                // Lay out while static (idle sync works), record every hero text box, then animate.
                compose.runOnUiThread {
                    heroTier.value = HeroMotionTier.STATIC
                    mode.value = theme
                    skyCode.value = codes.first
                    ptyCode.value = codes.second
                }
                compose.waitForIdle()
                val hero = compose.onNodeWithTag("home-hero").fetchSemanticsNode()
                val heroBox = androidx.compose.ui.geometry.Rect(hero.positionOnScreen, hero.size.toSize())
                val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
                    .fetchSemanticsNodes()
                    .map { androidx.compose.ui.geometry.Rect(it.positionOnScreen, it.size.toSize()) }
                    .filter { it.width > 0f && it.height > 0f && heroBox.contains(it.center) }
                assertTrue(texts.isNotEmpty())
                directory.resolve("home-${theme.name}-$label.json").writeText(
                    org.json.JSONArray(texts.map { org.json.JSONArray(listOf(it.left, it.top, it.right, it.bottom)) }).toString()
                )
                // Static baseline of the same layout: the contrast check compares each text box against it.
                requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()).let { frame ->
                    directory.resolve("home-${theme.name}-$label-static.png").outputStream().use {
                        frame.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                }
                compose.runOnUiThread { heroTier.value = HeroMotionTier.HIGH }
                // The active shader posts a frame every vsync, so Espresso never sees an idle looper here:
                // let Compose apply the state with its own clock, then screenshot without an idle sync.
                compose.mainClock.advanceTimeBy(HeroScene.TRANSITION_MILLIS.toLong() + 100L)
                SystemClock.sleep(600)
                repeat(CONTRAST_FRAMES) { index ->
                    val frame = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
                    val name = if (index == 0) "home-${theme.name}-$label.png" else "home-${theme.name}-$label-$index.png"
                    directory.resolve(name).outputStream().use { frame.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    SystemClock.sleep(300)
                }
            }
        }
    }
}

private fun testScene(sky: SkyCondition, windMs: Double, sunElevation: Float) =
    HeroScene.from(sky, ObservedWeather(windMs = windMs), null, null, null).copy(sunElevation = sunElevation)

/** Frames sampled per weather for the text contrast check (about 1.5 s of animation). */
private const val CONTRAST_FRAMES = 5
