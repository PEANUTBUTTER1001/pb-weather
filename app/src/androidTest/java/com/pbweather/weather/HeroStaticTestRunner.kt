package com.pbweather.weather

import android.os.Bundle
import androidx.test.runner.AndroidJUnitRunner
import com.pbweather.weather.ui.home.HeroMotionPolicy
import com.pbweather.weather.ui.home.HeroMotionTier

/**
 * Pins the hero background to STATIC for every instrumented test. The animated hero posts a frame callback
 * each vsync, which keeps the main looper from idling and made Espresso time out (AppNotIdleException).
 * Hero animation tests opt back in with an explicit tier override.
 */
class HeroStaticTestRunner : AndroidJUnitRunner() {
    override fun onCreate(arguments: Bundle?) {
        HeroMotionPolicy.forcedTier = HeroMotionTier.STATIC
        super.onCreate(arguments)
    }
}
