package com.sundek.starfieldnextgen.wallpaper

import android.content.Context
import android.content.SharedPreferences
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import com.sundek.starfieldnextgen.render.GlStarfieldRenderer
import com.sundek.starfieldnextgen.settings.PreviewPresentation
import com.sundek.starfieldnextgen.settings.StarfieldPrefs
import java.util.Locale
import java.util.Random

/** All EGL and scheduling state belongs to this looper. No periodic work while idle. */
internal class GlWallpaperThread(
    private val appContext: Context,
    private val surface: Surface,
    private val prefs: SharedPreferences,
    private val allowPreviewTestRequests: Boolean,
    private val onStats: ((Int, Int, Int) -> Unit)?,
    private val onPresented: (GlWallpaperThread, PreviewPresentation) -> Unit
) : HandlerThread("StarfieldNextGen-OpenGL"), Choreographer.FrameCallback {
    private companion object {
        const val TAG = "GlWallpaperThread"
        const val MIN_PERFORMANCE_SCALE = 0.70f
        const val STATS_LOG_NS = 3_000_000_000L
    }

    private val main = Handler(Looper.getMainLooper())
    private val policy = FramePolicy()
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private val flight = GlStarfieldRenderer.Flight(Random().nextLong())
    private var renderer: GlStarfieldRenderer? = null
    private var preferEs31 = true
    private var es31Failed = false
    private var checkFirstFrame = false
    private var frameRateHintFps = -1
    private var performanceScale = 1f
    private var platformFrameCapFps = 0
    private var frameCapProbeWindows = 0
    private var width = 0
    private var height = 0
    private var resizeRequested = false
    private var settingsReloadRequested = true
    private var powerSave = false
    private var debugStats = false
    private var adaptiveQuality = true
    private var requested = 60
    private var behavior = StarfieldPrefs.POWER_SAVE_PAUSE
    private var explicitPreview = false
    private var target = -1
    private var lastFrame = 0L
    private var windowStart = 0L
    private var frameCount = 0
    private var missed = 0
    private var drawTotal = 0L
    private var frameTotal = 0L
    private var maxDraw = 0L
    private var maxFrame = 0L
    private var consecutiveFailures = 0
    private var releasePending = false
    private var needsStill = true
    @Volatile private var visible = false
    @Volatile private var stopped = false
    init { start() }
    private val handler = Handler(looper)
    private val choreographer by lazy { Choreographer.getInstance() }
    private val release = Runnable {
        releasePending = false
        releaseGlResources()
    }
    private val retry = Runnable { schedule() }
    private val reloadTask = Runnable {
        settingsReloadRequested = true
        needsStill = true
        schedule()
    }

    fun powerChanged(enabled: Boolean) {
        handler.post { powerSave = enabled; schedule() }
    }

    fun thermalChanged(status: Int) {
        handler.post {
            policy.updateThermal(status, System.nanoTime())
            schedule()
        }
    }

    fun resize(w: Int, h: Int) {
        handler.post {
            consecutiveFailures = 0
            width = w
            height = h
            resizeRequested = true
            needsStill = true
            schedule()
        }
    }

    fun reload() {
        handler.removeCallbacks(reloadTask)
        handler.post(reloadTask)
    }

    fun setVisible(value: Boolean) {
        visible = value
        handler.post {
            if (value) {
                consecutiveFailures = 0
                settingsReloadRequested = true
                needsStill = true
                clearPlatformFrameCap()
            }
            schedule()
        }
    }

    fun shutdown() {
        stopped = true
        handler.postAtFrontOfQueue {
            choreographer.removeFrameCallback(this)
            releaseGlResources()
            quit()
        }
        try {
            join(800)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun idle() {
        lastFrame = 0L
        windowStart = 0L
        policy.resetCadence()
        if (!releasePending && renderer != null) {
            releasePending = true
            handler.postDelayed(release, 15_000L)
        }
    }

    private fun schedule() {
        choreographer.removeFrameCallback(this)
        handler.removeCallbacks(retry)
        if (stopped || !visible || width <= 0 || height <= 0 || !surface.isValid) return idle()
        if (settingsReloadRequested) {
            val advanced = prefs.getBoolean(StarfieldPrefs.KEY_ES31, true)
            if (advanced != preferEs31) {
                preferEs31 = advanced
                es31Failed = false
                releaseGlResources()
                lastFrame = 0L
                windowStart = 0L
            }
            val newRequested = StarfieldPrefs.targetFps(prefs)
            val adaptive = StarfieldPrefs.adaptiveQualityEnabled(prefs)
            if (requested != newRequested || adaptiveQuality != adaptive) {
                clearPlatformFrameCap()
                performanceScale = 1f
                windowStart = 0L
            }
            requested = newRequested
            behavior = StarfieldPrefs.powerSaveBehavior(prefs)
            debugStats = StarfieldPrefs.debugStatsEnabled(prefs)
            adaptiveQuality = adaptive
            explicitPreview = allowPreviewTestRequests && StarfieldPrefs.previewObjectRequested(prefs) != null
        }
        handler.removeCallbacks(release)
        releasePending = false
        choreographer.postFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (stopped || !visible || !surface.isValid) return idle()
        val limit = policy.fps(System.nanoTime(), requested, powerSave, behavior, explicitPreview)
        val fps = if (platformFrameCapFps > 0) minOf(limit, platformFrameCapFps) else limit
        if (fps != target) {
            windowStart = 0L
            target = fps
            if (fps == 0) publishStats(0, 0)
        }
        applyFrameRateHint()
        if (limit == 0 && !needsStill) return idle()
        if (fps > 0 && !policy.due(frameTimeNanos, fps)) {
            choreographer.postFrameCallback(this)
            return
        }
        try {
            render(frameTimeNanos)
            consecutiveFailures = 0
        } catch (e: RuntimeException) {
            Log.w(TAG, "Surface draw failed, rebuilding GL resources", e)
            releaseGlResources()
            lastFrame = 0L
            windowStart = 0L
            settingsReloadRequested = true
            needsStill = true
            // Give a lost surface time to recover. A persistent driver error must
            // eventually wait for a lifecycle or settings change, like other idle work.
            if (!stopped && visible && consecutiveFailures < 4) {
                handler.postDelayed(retry, 500L shl consecutiveFailures)
                consecutiveFailures++
            } else {
                idle()
            }
            return
        }
        needsStill = false
        if (fps == 0 || stopped || !visible) idle() else choreographer.postFrameCallback(this)
    }

    private fun render(vsync: Long) {
        ensureGlResources()
        val current = checkNotNull(renderer)
        if (resizeRequested) {
            resizeRequested = false
            current.resize(width, height)
        }
        if (settingsReloadRequested) {
            settingsReloadRequested = false
            current.reloadSettings()
        }
        current.setPerformanceScale(requestedPerformanceScale())
        val dt = if (lastFrame == 0L) 1f / 60f else (vsync - lastFrame) / 1_000_000_000f
        lastFrame = vsync
        val start = System.nanoTime()
        current.draw(dt)
        if (checkFirstFrame) {
            checkFirstFrame = false
            val errorCode = GLES20.glGetError()
            if (errorCode != GLES20.GL_NO_ERROR) {
                es31Failed = true
                error("First ES 3.1 draw failed (0x${errorCode.toString(16)}), reverting to ES 2")
            }
        }
        val drawNs = System.nanoTime() - start
        if (!EGL14.eglSwapBuffers(eglDisplay, eglSurface)) {
            error("eglSwapBuffers failed: 0x${EGL14.eglGetError().toString(16)}")
        }
        val totalNs = System.nanoTime() - start
        if (allowPreviewTestRequests && !stopped && visible) {
            current.onFramePresented()?.let { result ->
                explicitPreview = false
                main.post { onPresented(this, result) }
            }
        }
        if ((debugStats || adaptiveQuality || onStats != null) && target > 0) recordFrame(current, vsync, drawNs, totalNs)
    }

    private fun recordFrame(current: GlStarfieldRenderer, vsync: Long, drawNs: Long, totalNs: Long) {
        if (windowStart == 0L) {
            windowStart = vsync
            frameCount = 0
            missed = 0
            drawTotal = 0
            frameTotal = 0
            maxDraw = 0
            maxFrame = 0
            return
        }
        val targetNs = 1_000_000_000L / target
        if (totalNs > targetNs + 1_000_000L) missed++
        frameCount++
        drawTotal += drawNs
        frameTotal += totalNs
        maxDraw = maxOf(maxDraw, drawNs)
        maxFrame = maxOf(maxFrame, totalNs)
        val elapsed = vsync - windowStart
        if (elapsed < STATS_LOG_NS) return
        val actual = frameCount * 1e9 / elapsed
        if (!updatePlatformFrameCap(actual, requested, target, current)) {
            performanceScale = nextPerformanceScale(actual, target, drawTotal / frameCount, targetNs, missed, frameCount)
        }
        publishStats(kotlin.math.round(actual).toInt(), (requestedPerformanceScale() * 100f).toInt())
        if (debugStats) logPerfStats(elapsed, frameCount, missed, drawTotal, frameTotal, maxDraw, maxFrame, targetNs, current.snapshotStats())
        windowStart = 0L
    }

    private fun publishStats(actual: Int, quality: Int) {
        val callback = onStats ?: return
        val configured = requested
        main.post { if (!stopped && visible) callback(actual, configured, quality) }
    }

    private fun logPerfStats(
        windowNs: Long,
        frameCount: Int,
        missedFrames: Int,
        drawTotalNs: Long,
        frameTotalNs: Long,
        maxDrawNs: Long,
        maxFrameNs: Long,
        targetNs: Long,
        rendererStats: GlStarfieldRenderer.RendererStats
    ) {
        if (frameCount <= 0 || windowNs <= 0L) return
        val actualFps = frameCount * 1_000_000_000.0 / windowNs.toDouble()
        val targetFps = (1_000_000_000L / targetNs.coerceAtLeast(1L)).toInt()
        Log.i(
            TAG,
            String.format(
                Locale.US,
                "perf fps=%.1f/%d request=%d cap=%d frameMs=%.2f/%.2f drawMs=%.2f/%.2f missed=%d quality=%.2f size=%dx%d powerSave=%s cpuVisible=%d gpuSubmitted=%d stars=%d/%d planets=%d flybys=%d/%d/%d flybyPlanets=%d dust=%d nebulas=%d comets=%d blackHoles=%d lenses=%d supernovas=%d/%d pulsars=%d planetaryNebulas=%d flares=%d novae=%d eclipsing=%d deep=%d galaxies=%d clusters=%d/%d remnants=%d protostars=%d bow=%d wr=%d galaxyLenses=%d asteroids=%d rogues=%d extinction=%s resolved=%d/%d droppedBodies=%d",
                actualFps,
                targetFps,
                requested,
                platformFrameCapFps,
                nsToMs(frameTotalNs / frameCount),
                nsToMs(maxFrameNs),
                nsToMs(drawTotalNs / frameCount),
                nsToMs(maxDrawNs),
                missedFrames,
                rendererStats.qualityScale,
                width,
                height,
                powerSave,
                rendererStats.visibleStars,
                rendererStats.gpuStars,
                rendererStats.renderedStars,
                rendererStats.configuredStars,
                rendererStats.visiblePlanets,
                rendererStats.visibleFlybySystems,
                rendererStats.renderedFlybySystems,
                rendererStats.configuredFlybySystems,
                rendererStats.visibleFlybyPlanets,
                rendererStats.visibleDust,
                rendererStats.visibleNebulas,
                rendererStats.visibleComets,
                rendererStats.activeBlackHoles,
                rendererStats.activeBlackHoleLenses,
                rendererStats.activeSupernovas,
                rendererStats.totalSupernovas,
                rendererStats.visiblePulsars,
                rendererStats.visiblePlanetaryNebulas,
                rendererStats.activeStellarFlares,
                rendererStats.activeNovae,
                rendererStats.visibleEclipsingBinaries,
                rendererStats.visibleDeepSkyObjects,
                rendererStats.visibleGalaxies,
                rendererStats.visibleOpenClusters,
                rendererStats.visibleGlobularClusters,
                rendererStats.visibleSupernovaRemnants,
                rendererStats.visibleProtostars,
                rendererStats.visibleBowShocks,
                rendererStats.visibleWolfRayetSystems,
                rendererStats.visibleGalaxyLenses,
                rendererStats.visibleAsteroids,
                rendererStats.visibleRoguePlanets,
                rendererStats.dustExtinctionActive,
                rendererStats.resolvedPlanets,
                rendererStats.resolvedComets,
                rendererStats.droppedResolvedBodies
            )
        )
    }

    private fun nsToMs(ns: Long): Double = ns / 1_000_000.0

    private fun nextPerformanceScale(
        actualFps: Double,
        targetFps: Int,
        averageDrawNs: Long,
        targetNs: Long,
        missedFrames: Int,
        frameCount: Int
    ): Float {
        if (!adaptiveQuality || frameCount <= 0) return 1f
        val drawLoad = averageDrawNs.toDouble() / targetNs.coerceAtLeast(1L).toDouble()
        val missRatio = missedFrames.toDouble() / frameCount.toDouble()
        val next = when {
            drawLoad > 1.45 || actualFps < targetFps * 0.78 -> performanceScale - 0.08f
            drawLoad > 1.10 || missRatio > 0.30 -> performanceScale - 0.04f
            drawLoad < 0.72 && missRatio < 0.04 && actualFps >= targetFps * 0.92 -> performanceScale + 0.04f
            drawLoad < 0.84 && missRatio < 0.12 -> performanceScale + 0.02f
            else -> performanceScale
        }
        return next.coerceIn(MIN_PERFORMANCE_SCALE, 1f)
    }

    private fun requestedPerformanceScale(): Float {
        return minOf(if (adaptiveQuality) performanceScale else 1f, policy.qualityCeiling)
    }

    private fun updatePlatformFrameCap(
        actualFps: Double,
        requestedFps: Int,
        targetFps: Int,
        currentRenderer: GlStarfieldRenderer
    ): Boolean {
        if (!adaptiveQuality || requestedFps <= 60 || targetFps <= 60 || policy.qualityCeiling < 1f) {
            frameCapProbeWindows = 0
            return false
        }
        val looksLikeSixtyHzSurface = actualFps in 54.0..68.0
        val qualityBottomedOut = performanceScale <= MIN_PERFORMANCE_SCALE + 0.01f
        if (looksLikeSixtyHzSurface && qualityBottomedOut) {
            frameCapProbeWindows++
            if (frameCapProbeWindows >= 2) {
                platformFrameCapFps = 60
                frameCapProbeWindows = 0
                frameRateHintFps = -1
                performanceScale = 1f
                currentRenderer.setPerformanceScale(requestedPerformanceScale())
                Log.i(TAG, "Using stable 60 FPS fallback; requested $requestedFps FPS is not being delivered by the wallpaper surface")
                return true
            }
        } else {
            frameCapProbeWindows = 0
        }
        return false
    }

    private fun clearPlatformFrameCap() {
        platformFrameCapFps = 0
        frameCapProbeWindows = 0
        frameRateHintFps = -1
    }

    private fun applyFrameRateHint() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val fps = target
        if (fps == frameRateHintFps) return
        try {
            surface.setFrameRate(fps.toFloat(), Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
            frameRateHintFps = fps
            Log.i(TAG, "Requested wallpaper surface frame rate: $fps FPS")
        } catch (t: RuntimeException) {
            frameRateHintFps = fps
            Log.w(TAG, "Unable to request wallpaper surface frame rate: $fps FPS", t)
        }
    }

    private fun ensureGlResources() {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
            initEgl()
            resizeRequested = true
        }
        if (renderer == null) {
            renderer = GlStarfieldRenderer(appContext, allowPreviewTestRequests,
                flight = flight, preferEs31 = preferEs31 && !es31Failed).also {
                it.init()
                checkFirstFrame = it.usingEs31
                it.setPerformanceScale(requestedPerformanceScale())
            }
            settingsReloadRequested = true
        }
    }

    private fun releaseGlResources() {
        renderer?.release()
        renderer = null
        releaseEgl()
    }

    private fun initEgl() {
        if (!preferEs31 || es31Failed) return createEgl(2)
        try {
            createEgl(3)
        } catch (error: RuntimeException) {
            Log.w(TAG, "ES 3 context unavailable, retrying ES 2", error)
            es31Failed = true
            releaseEgl()
            createEgl(2)
        }
    }

    private fun createEgl(clientVersion: Int) {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) throw RuntimeException("Unable to get EGL display")

        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
            throw RuntimeException("Unable to initialize EGL: 0x${Integer.toHexString(EGL14.eglGetError())}")
        }

        val attribList = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, if (clientVersion == 3) 0x40 else EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 0,
            EGL14.EGL_STENCIL_SIZE, 0,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, configs.size, numConfigs, 0) || numConfigs[0] <= 0) {
            throw RuntimeException("Unable to choose EGL config: 0x${Integer.toHexString(EGL14.eglGetError())}")
        }
        val eglConfig = configs[0] ?: throw RuntimeException("EGL config was null")

        val contextAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, clientVersion,
            EGL14.EGL_NONE
        )
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
        if (eglContext == EGL14.EGL_NO_CONTEXT) {
            throw RuntimeException("Unable to create EGL context: 0x${Integer.toHexString(EGL14.eglGetError())}")
        }

        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, surface, surfaceAttribs, 0)
        if (eglSurface == EGL14.EGL_NO_SURFACE) {
            throw RuntimeException("Unable to create EGL window surface: 0x${Integer.toHexString(EGL14.eglGetError())}")
        }

        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            throw RuntimeException("Unable to make EGL context current: 0x${Integer.toHexString(EGL14.eglGetError())}")
        }
        EGL14.eglSwapInterval(eglDisplay, 1)
    }

    private fun releaseEgl() {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) return
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
            if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglTerminate(eglDisplay)
        }
        eglSurface = EGL14.EGL_NO_SURFACE
        eglContext = EGL14.EGL_NO_CONTEXT
        eglDisplay = EGL14.EGL_NO_DISPLAY
    }
}
