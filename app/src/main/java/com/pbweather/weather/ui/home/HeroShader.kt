package com.pbweather.weather.ui.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.view.Choreographer
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.core.graphics.ColorUtils
import com.pbweather.weather.ui.theme.Palette
import com.pbweather.weather.ui.theme.ThemeMode

/** Safe wrapper capturing runtime shader compilation failures without crashing UI rendering. */
internal class HeroShaderFallbackState<T>(factory: () -> T) {
    val instance: T?
    val failed: Boolean

    init {
        val result = runCatching(factory)
        instance = result.getOrNull()
        failed = result.isFailure
    }
}

/** The three v2 passes; any compile failure falls back to the static gradient. */
@RequiresApi(33)
internal class HeroShaderSet {
    private val state = HeroShaderFallbackState {
        Triple(
            RuntimeShader(HeroShaderSource.SKY),
            RuntimeShader(HeroShaderSource.CLOUDS),
            RuntimeShader(HeroShaderSource.OVERLAY)
        )
    }
    val sky get() = state.instance?.first
    val clouds get() = state.instance?.second
    val overlay get() = state.instance?.third
    var failed = state.failed
}

/**
 * Text and symbol positions inside the hero, read live at draw time so scrolling never recomposes.
 * Texts register [LayoutCoordinates]; the view converts them to its own pixel space each frame.
 */
class HeroShield {
    internal val texts = LinkedHashMap<Any, LayoutCoordinates>()
    internal var symbol: LayoutCoordinates? = null
    internal var hero: LayoutCoordinates? = null

    /** True while the hero background animates; the symbol follows it so both start and stop together. */
    var animating by androidx.compose.runtime.mutableStateOf(false)
        internal set

    /**
     * Seconds on the hero's own frame clock. The symbol reads it in its draw layer, so both repaint on the
     * same throttled frames (30 fps on MEDIUM) instead of the symbol forcing a full 60 fps redraw.
     */
    var frameTime by androidx.compose.runtime.mutableFloatStateOf(0f)
        internal set
}

/** Provided by the home hero so its texts and symbol can register without extra parameters. */
val LocalHeroShield = androidx.compose.runtime.staticCompositionLocalOf<HeroShield?> { null }

/** Marks this text block as needing protection from bright or busy effects behind it. */
@androidx.compose.runtime.Composable
fun androidx.compose.ui.Modifier.heroShield(): androidx.compose.ui.Modifier {
    val shield = LocalHeroShield.current ?: return this
    val key = androidx.compose.runtime.remember { Any() }
    androidx.compose.runtime.DisposableEffect(shield, key) { onDispose { shield.texts.remove(key) } }
    return this.then(androidx.compose.ui.Modifier.onGloballyPositioned { shield.texts[key] = it })
}

/** Marks the weather symbol so the sun glow sits behind it. */
@androidx.compose.runtime.Composable
fun androidx.compose.ui.Modifier.heroSymbol(): androidx.compose.ui.Modifier {
    val shield = LocalHeroShield.current ?: return this
    androidx.compose.runtime.DisposableEffect(shield) { onDispose { shield.symbol = null } }
    return this.then(androidx.compose.ui.Modifier.onGloballyPositioned { shield.symbol = it })
}

/**
 * Hardware-accelerated View rendering the AGSL v2 hero via Choreographer without Compose invalidations:
 * sky (full resolution) → clouds (reduced-resolution compositing layer) → rain/snow/fog/shields (full).
 */
@RequiresApi(33)
internal class HeroShaderView(context: Context) : View(context) {
    private val shaders = HeroShaderSet()
    private val skyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val layerPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val cloudNode = RenderNode("heroClouds").apply { setUseCompositingLayer(true, layerPaint) }
    private val skyNode = RenderNode("heroSky").apply { setUseCompositingLayer(true, layerPaint) }
    private val shieldValues = FloatArray(HeroShaderSource.MAX_SHIELDS * 4)

    private var scene = HeroScene.from(com.pbweather.weather.domain.SkyCondition.CLEAR, null, null, null, null)
    private var mode = ThemeMode.LIGHT
    private var palette = Palette.INDIGO
    private var startColor = 0
    private var bottomColor = 0
    private var accentColor = 0
    private var tier = HeroMotionTier.STATIC
    private var active = false
    private var shield: HeroShield? = null
    private var density = context.resources.displayMetrics.density

    private var elapsedSec = 0f
    private var lastFrameNanos = 0L
    private var running = false

    private var cachedWidth = -1
    private var cachedHeight = -1
    private var cachedStartColor = 0
    private var cachedBottomColor = 0
    private var cachedMode = ThemeMode.LIGHT
    private var cachedPalette = Palette.INDIGO
    private var fallbackGradient: LinearGradient? = null

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            val interval = HeroMotionPolicy.frameIntervalNanos(tier)
            if (lastFrameNanos == 0L) {
                lastFrameNanos = frameTimeNanos
                elapsedSec = HeroMotionPolicy.wrapTimeSeconds(elapsedSec + 0.016f)
                shield?.frameTime = elapsedSec
                invalidate()
            } else if (HeroMotionPolicy.frameDue(frameTimeNanos - lastFrameNanos, interval)) {
                val deltaSec = (frameTimeNanos - lastFrameNanos) / 1_000_000_000f
                lastFrameNanos = frameTimeNanos
                elapsedSec = HeroMotionPolicy.wrapTimeSeconds(elapsedSec + deltaSec)
                shield?.frameTime = elapsedSec
                invalidate()
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun update(
        scene: HeroScene,
        mode: ThemeMode,
        palette: Palette,
        startColor: Int,
        bottomColor: Int,
        accentColor: Int,
        tier: HeroMotionTier,
        active: Boolean,
        shield: HeroShield?
    ) {
        val visualChanged = this.scene != scene ||
            this.mode != mode ||
            this.palette != palette ||
            this.startColor != startColor ||
            this.bottomColor != bottomColor ||
            this.accentColor != accentColor ||
            this.tier != tier
        this.scene = scene
        this.mode = mode
        this.palette = palette
        this.startColor = startColor
        this.bottomColor = bottomColor
        this.accentColor = accentColor
        this.tier = tier
        this.active = active
        this.shield = shield
        syncLoop()
        if (visualChanged) invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        syncLoop()
    }

    override fun onDetachedFromWindow() {
        stopLoop()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cachedWidth = -1
    }

    private fun animated() =
        tier != HeroMotionTier.STATIC && !shaders.failed && scene.sky != com.pbweather.weather.domain.SkyCondition.UNKNOWN

    private fun shouldRun(): Boolean = active && isAttachedToWindow && animated()

    private fun syncLoop() {
        if (shouldRun()) startLoop() else stopLoop()
    }

    private fun startLoop() {
        if (running) return
        running = true
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun stopLoop() {
        if (!running) return
        running = false
        lastFrameNanos = 0L
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }

    private fun ensureGradients(w: Int, h: Int) {
        if (cachedWidth == w &&
            cachedHeight == h &&
            cachedStartColor == startColor &&
            cachedBottomColor == bottomColor &&
            cachedMode == mode &&
            cachedPalette == palette &&
            fallbackGradient != null
        ) {
            return
        }
        val hf = h.toFloat().coerceAtLeast(1f)
        fallbackGradient = LinearGradient(0f, 0f, 0f, hf, startColor, bottomColor, Shader.TileMode.CLAMP)
        val isDark = mode == ThemeMode.DARK
        val bottomAlpha = if (isDark) {
            floatArrayOf(.78f, .8f, .8f, .8f)[palette.ordinal]
        } else {
            floatArrayOf(.74f, .78f, .76f, .78f)[palette.ordinal]
        }
        val topAlpha = if (isDark) .12f else .08f
        val scrimTop = ColorUtils.setAlphaComponent(bottomColor, (topAlpha * 255f).toInt())
        val scrimBottom = ColorUtils.setAlphaComponent(bottomColor, (bottomAlpha * 255f).toInt())
        scrimPaint.shader = LinearGradient(0f, 0f, 0f, hf * .92f, scrimTop, scrimBottom, Shader.TileMode.CLAMP)
        cachedWidth = w
        cachedHeight = h
        cachedStartColor = startColor
        cachedBottomColor = bottomColor
        cachedMode = mode
        cachedPalette = palette
    }

    /** Symbol centre in 0..1 hero space; defaults to the top-right corner where the symbol lives. */
    private fun sunUv(w: Float, h: Float): Pair<Float, Float> {
        val hero = shield?.hero
        val symbol = shield?.symbol
        if (hero != null && symbol != null && hero.isAttached && symbol.isAttached) {
            val box = runCatching { hero.localBoundingBoxOf(symbol, false) }.getOrNull()
            if (box != null) return (box.center.x / w).coerceIn(0f, 1f) to (box.center.y / h).coerceIn(0f, 1f)
        }
        return .82f to .14f
    }

    private fun shieldCount(): Int {
        val hero = shield?.hero ?: return 0
        if (!hero.isAttached) return 0
        var count = 0
        for (coordinates in shield?.texts?.values.orEmpty()) {
            if (count >= HeroShaderSource.MAX_SHIELDS) break
            if (!coordinates.isAttached) continue
            val box = runCatching { hero.localBoundingBoxOf(coordinates, false) }.getOrNull() ?: continue
            shieldValues[count * 4] = box.left
            shieldValues[count * 4 + 1] = box.top
            shieldValues[count * 4 + 2] = box.right
            shieldValues[count * 4 + 3] = box.bottom
            count++
        }
        return count
    }

    private fun drawStatic(canvas: Canvas, w: Float, h: Float) {
        skyPaint.shader = fallbackGradient
        canvas.drawRect(0f, 0f, w, h, skyPaint)
        if (mode != ThemeMode.HIGH_CONTRAST) canvas.drawRect(0f, 0f, w, h, scrimPaint)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        ensureGradients(w, h)
        val wf = w.toFloat()
        val hf = h.toFloat()
        val sky = shaders.sky
        val clouds = shaders.clouds
        val overlay = shaders.overlay
        if (!animated() || sky == null || clouds == null || overlay == null) {
            drawStatic(canvas, wf, hf)
            return
        }
        val drawn = runCatching { drawAnimated(canvas, wf, hf, sky, clouds, overlay) }
        if (drawn.isFailure) {
            // A driver rejecting a uniform or layer must never crash the home screen.
            shaders.failed = true
            stopLoop()
            drawStatic(canvas, wf, hf)
        }
    }

    private fun drawAnimated(canvas: Canvas, wf: Float, hf: Float, sky: RuntimeShader, clouds: RuntimeShader, overlay: RuntimeShader) {
        val dark = if (mode == ThemeMode.DARK) 1f else 0f
        val detail = if (tier == HeroMotionTier.HIGH) 1f else 0f
        val (sunX, sunY) = sunUv(wf, hf)

        // The sky is a smooth gradient plus soft glow: half resolution is visually identical and much cheaper.
        val sw = (wf * SKY_SCALE).toInt().coerceAtLeast(1)
        val sh = (hf * SKY_SCALE).toInt().coerceAtLeast(1)
        val skyLayered = canvas.isHardwareAccelerated
        if (skyLayered) sky.setFloatUniform("uResolution", sw.toFloat(), sh.toFloat()) else sky.setFloatUniform("uResolution", wf, hf)
        sky.setFloatUniform("uTime", elapsedSec)
        sky.setFloatUniform("uSun", scene.sunVisibility)
        sky.setFloatUniform("uCloud", scene.cloudCover)
        sky.setFloatUniform("uElevation", scene.sunElevation)
        sky.setFloatUniform("uDark", dark)
        sky.setFloatUniform("uSunUv", sunX, sunY)
        sky.setColorUniform("uTopColor", startColor)
        sky.setColorUniform("uBottomColor", bottomColor)
        skyPaint.shader = sky
        if (skyLayered) {
            skyNode.setPosition(0, 0, sw, sh)
            val skyRecording = skyNode.beginRecording(sw, sh)
            skyRecording.drawRect(0f, 0f, sw.toFloat(), sh.toFloat(), skyPaint)
            skyNode.endRecording()
            canvas.save()
            canvas.scale(wf / sw, hf / sh)
            canvas.drawRenderNode(skyNode)
            canvas.restore()
        } else {
            canvas.drawRect(0f, 0f, wf, hf, skyPaint)
        }

        if (scene.cloudCover > .01f) {
            val scale = HeroMotionPolicy.cloudScale(tier)
            val cw = (wf * scale).toInt().coerceAtLeast(1)
            val ch = (hf * scale).toInt().coerceAtLeast(1)
            clouds.setFloatUniform("uResolution", cw.toFloat(), ch.toFloat())
            clouds.setFloatUniform("uTime", elapsedSec)
            clouds.setFloatUniform("uCloud", scene.cloudCover)
            clouds.setFloatUniform("uRain", scene.rain)
            clouds.setFloatUniform("uWindX", scene.windX)
            clouds.setFloatUniform("uWindSpeed", scene.windSpeed)
            clouds.setFloatUniform("uDark", dark)
            clouds.setFloatUniform("uDetail", detail)
            clouds.setFloatUniform("uSunUv", sunX, sunY)
            cloudPaint.shader = clouds
            cloudNode.setPosition(0, 0, cw, ch)
            val recording = cloudNode.beginRecording(cw, ch)
            recording.drawRect(0f, 0f, cw.toFloat(), ch.toFloat(), cloudPaint)
            cloudNode.endRecording()
            if (canvas.isHardwareAccelerated) {
                canvas.save()
                canvas.scale(wf / cw, hf / ch)
                canvas.drawRenderNode(cloudNode)
                canvas.restore()
            } else {
                clouds.setFloatUniform("uResolution", wf, hf)
                canvas.drawRect(0f, 0f, wf, hf, cloudPaint)
            }
        }

        val count = if (mode == ThemeMode.HIGH_CONTRAST) 0 else shieldCount()
        overlay.setFloatUniform("uResolution", wf, hf)
        overlay.setFloatUniform("uTime", elapsedSec)
        overlay.setFloatUniform("uRain", scene.rain)
        overlay.setFloatUniform("uSnow", scene.snow)
        overlay.setFloatUniform("uFog", scene.fog)
        overlay.setFloatUniform("uCloud", scene.cloudCover)
        overlay.setFloatUniform("uWindX", scene.windX)
        overlay.setFloatUniform("uWindSpeed", scene.windSpeed)
        overlay.setFloatUniform("uDark", dark)
        overlay.setFloatUniform("uDetail", detail)
        overlay.setFloatUniform("uFeather", SHIELD_FEATHER_DP * density)
        overlay.setFloatUniform("uShieldCount", count.toFloat())
        overlay.setFloatUniform("uShields", shieldValues)
        overlay.setColorUniform("uBottomColor", bottomColor)
        overlay.setColorUniform("uAccentColor", accentColor)
        overlayPaint.shader = overlay
        canvas.drawRect(0f, 0f, wf, hf, overlayPaint)
    }

    private companion object {
        const val SHIELD_FEATHER_DP = 18f
        const val SKY_SCALE = 0.5f
    }
}
