package com.pbweather.weather.ui.home

import android.app.ActivityManager
import android.content.Context
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pbweather.weather.domain.SkyCondition
import com.pbweather.weather.ui.theme.Palette
import com.pbweather.weather.ui.theme.ThemeMode
import com.pbweather.weather.ui.theme.WeatherTheme
import com.pbweather.weather.ui.theme.heroColor

/**
 * Renders the home hero weather background using Android 13+ AGSL shaders via a dedicated
 * Choreographer-driven View for active tiers, or a static gradient fallback otherwise.
 */
@Composable
fun HeroWeather(
    sky: SkyCondition,
    mode: ThemeMode,
    palette: Palette,
    modifier: Modifier = Modifier,
    scene: HeroScene = HeroScene.from(sky, null, null, null, null),
    motionEnabled: Boolean = true,
    isVisible: Boolean = true,
    tierOverride: HeroMotionTier? = LocalHeroTierOverride.current,
    shield: HeroShield? = LocalHeroShield.current
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = WeatherTheme.colors
    val ground = colors.ground
    val start = heroColor(mode, palette, sky)
    val accent = colors.accent

    var animatorScale by remember(context) { mutableFloatStateOf(readAnimatorScale(context)) }
    var powerSave by remember(context) { mutableStateOf(readPowerSave(context)) }
    var thermal by remember(context) { mutableIntStateOf(readThermal(context)) }
    var resumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    DisposableEffect(context, lifecycleOwner) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                animatorScale = readAnimatorScale(context)
            }
        }
        runCatching {
            context.contentResolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
                false,
                observer
            )
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> {
                    resumed = true
                    animatorScale = readAnimatorScale(context)
                    powerSave = readPowerSave(context)
                }
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_PAUSE -> {
                    resumed = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        val thermalListener = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            PowerManager.OnThermalStatusChangedListener { thermal = it }.also { listener ->
                runCatching { context.getSystemService(PowerManager::class.java)?.addThermalStatusListener(listener) }
            }
        } else {
            null
        }
        onDispose {
            runCatching { context.contentResolver.unregisterContentObserver(observer) }
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && thermalListener != null) {
                runCatching { context.getSystemService(PowerManager::class.java)?.removeThermalStatusListener(thermalListener) }
            }
        }
    }

    val hardware = remember(context) { readDeviceHardware(context) }
    val resolvedPolicyTier = HeroMotionPolicy.resolve(
        HeroMotionSignals(
            sdkInt = Build.VERSION.SDK_INT,
            mode = mode,
            sky = sky,
            userEnabled = motionEnabled,
            animatorScale = animatorScale,
            powerSave = powerSave,
            lowRam = hardware.lowRam,
            totalMemoryMb = hardware.totalMemoryMb,
            cpuCores = hardware.cpuCores,
            thermalStatus = thermal
        )
    )
    val tier = if (Build.VERSION.SDK_INT < HeroMotionPolicy.MIN_AGSL_SDK ||
        mode == ThemeMode.HIGH_CONTRAST ||
        sky == SkyCondition.UNKNOWN ||
        !motionEnabled
    ) {
        HeroMotionTier.STATIC
    } else {
        tierOverride ?: HeroMotionPolicy.forcedTier ?: resolvedPolicyTier
    }

    // Weather changes blend over TRANSITION_MILLIS instead of cutting between scenes.
    var from by remember { mutableStateOf(scene) }
    var to by remember { mutableStateOf(scene) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(scene) {
        if (scene != to) {
            from = HeroScene.lerp(from, to, progress.value)
            to = scene
            progress.snapTo(0f)
            progress.animateTo(1f, tween(HeroScene.TRANSITION_MILLIS, easing = LinearOutSlowInEasing))
        }
    }
    val current = HeroScene.lerp(from, to, progress.value)
    val animating = Build.VERSION.SDK_INT >= HeroMotionPolicy.MIN_AGSL_SDK && tier != HeroMotionTier.STATIC && resumed && isVisible
    SideEffect { shield?.animating = animating }

    if (Build.VERSION.SDK_INT >= HeroMotionPolicy.MIN_AGSL_SDK && tier != HeroMotionTier.STATIC) {
        val startArgb = start.toArgb()
        val groundArgb = ground.toArgb()
        val accentArgb = accent.toArgb()
        val active = resumed && isVisible
        AndroidView(
            factory = { ctx -> HeroShaderView(ctx) },
            update = { view ->
                view.update(
                    scene = current,
                    mode = mode,
                    palette = palette,
                    startColor = startArgb,
                    bottomColor = groundArgb,
                    accentColor = accentArgb,
                    tier = tier,
                    active = active,
                    shield = shield
                )
            },
            modifier = modifier.fillMaxSize().onGloballyPositioned { shield?.hero = it }
        )
    } else {
        Spacer(
            modifier.fillMaxSize().drawWithCache {
                val gradient = Brush.verticalGradient(listOf(start, ground))
                val bottomAlpha = if (mode == ThemeMode.DARK) {
                    floatArrayOf(.78f, .8f, .8f, .8f)[palette.ordinal]
                } else {
                    floatArrayOf(.74f, .78f, .76f, .78f)[palette.ordinal]
                }
                val scrim = Brush.verticalGradient(
                    listOf(ground.copy(alpha = if (mode == ThemeMode.DARK) .12f else .08f), ground.copy(alpha = bottomAlpha)),
                    endY = size.height * .92f
                )
                onDrawBehind {
                    drawRect(gradient)
                    if (mode != ThemeMode.HIGH_CONTRAST) drawRect(scrim)
                }
            }
        )
    }
}

private data class DeviceHardwareInfo(val lowRam: Boolean, val totalMemoryMb: Long, val cpuCores: Int)

private fun readDeviceHardware(context: Context): DeviceHardwareInfo {
    val am = context.getSystemService(ActivityManager::class.java)
    val info = ActivityManager.MemoryInfo()
    am?.getMemoryInfo(info)
    return DeviceHardwareInfo(
        lowRam = am?.isLowRamDevice == true,
        totalMemoryMb = info.totalMem / (1024L * 1024L),
        cpuCores = Runtime.getRuntime().availableProcessors()
    )
}

private fun readAnimatorScale(context: Context): Float = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
}.getOrDefault(1f)

private fun readThermal(context: Context): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
    runCatching { context.getSystemService(PowerManager::class.java)?.currentThermalStatus ?: 0 }.getOrDefault(0)
} else {
    0
}

/** Lets a screen-level test or preview pin the hero tier without threading a parameter through HomeScreen. */
val LocalHeroTierOverride = staticCompositionLocalOf<HeroMotionTier?> { null }

private fun readPowerSave(context: Context): Boolean = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
