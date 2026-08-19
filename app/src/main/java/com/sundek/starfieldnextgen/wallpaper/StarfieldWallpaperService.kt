package com.sundek.starfieldnextgen.wallpaper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import android.widget.Toast
import com.sundek.starfieldnextgen.render.GlStarfieldRenderer
import com.sundek.starfieldnextgen.settings.PreviewPresentation
import com.sundek.starfieldnextgen.settings.StarfieldPrefs
import java.util.Locale

class StarfieldWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = StarfieldEngine()

    private inner class StarfieldEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {
        private val prefs = StarfieldPrefs.prefs(this@StarfieldWallpaperService)
        private val mainHandler = Handler(Looper.getMainLooper())
        private var renderThread: GlWallpaperThread? = null
        private var previewToast: Toast? = null
        private var visible = false
        private var lastWidth = 1
        private var lastHeight = 1
        private var receiverRegistered = false

        private val powerReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                renderThread?.setPowerSave(isPowerSaveMode())
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            prefs.registerOnSharedPreferenceChangeListener(this)
            registerPowerReceiver()
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            startRenderThread(holder.surface)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            lastWidth = width.coerceAtLeast(1)
            lastHeight = height.coerceAtLeast(1)
            renderThread?.setSize(lastWidth, lastHeight)
        }

        override fun onVisibilityChanged(isVisible: Boolean) {
            visible = isVisible
            renderThread?.setPaused(!isVisible)
            if (isVisible) {
                // The preview engine and the applied home/lock wallpaper engine are separate instances.
                // Some launchers keep the applied engine alive while settings are changed in preview,
                // so force a fresh preference read whenever the real wallpaper becomes visible again.
                renderThread?.requestSettingsReload()
            } else {
                clearPreviewAnnouncement()
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            stopRenderThread()
            clearPreviewAnnouncement()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            stopRenderThread()
            mainHandler.removeCallbacksAndMessages(null)
            previewToast?.cancel()
            previewToast = null
            prefs.unregisterOnSharedPreferenceChangeListener(this)
            unregisterPowerReceiver()
            super.onDestroy()
        }

        override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
            renderThread?.requestSettingsReload()
        }

        private fun startRenderThread(surface: Surface) {
            stopRenderThread()
            renderThread = GlWallpaperThread(
                appContext = this@StarfieldWallpaperService.applicationContext,
                surface = surface,
                prefs = prefs,
                allowPreviewTestRequests = isPreview,
                onPreviewPresented = ::showPreviewPresentation
            ).also {
                it.setSize(lastWidth, lastHeight)
                it.setPaused(!visible)
                it.setPowerSave(isPowerSaveMode())
                it.start()
            }
        }

        private fun stopRenderThread() {
            val thread = renderThread ?: return
            renderThread = null
            thread.requestStop()
            try {
                thread.join(800)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }

        private fun showPreviewPresentation(presentation: PreviewPresentation) {
            mainHandler.post {
                if (!visible) return@post
                previewToast?.cancel()
                previewToast = Toast.makeText(
                    this@StarfieldWallpaperService.applicationContext,
                    presentation.announcementText,
                    Toast.LENGTH_LONG
                ).also { it.show() }
            }
        }

        private fun clearPreviewAnnouncement() {
            mainHandler.removeCallbacksAndMessages(null)
            previewToast?.cancel()
            previewToast = null
        }

        private fun registerPowerReceiver() {
            val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(powerReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(powerReceiver, filter)
            }
            receiverRegistered = true
        }

        private fun unregisterPowerReceiver() {
            if (!receiverRegistered) return
            try {
                unregisterReceiver(powerReceiver)
            } catch (_: IllegalArgumentException) {
                // Already unregistered by the framework during teardown.
            }
            receiverRegistered = false
        }

        private fun isPowerSaveMode(): Boolean {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            return powerManager.isPowerSaveMode
        }
    }

    private class GlWallpaperThread(
        private val appContext: android.content.Context,
        private val surface: Surface,
        private val prefs: SharedPreferences,
        private val allowPreviewTestRequests: Boolean,
        private val onPreviewPresented: (PreviewPresentation) -> Unit
    ) : Thread("StarfieldNextGen-OpenGL") {
        private companion object {
            const val TAG = "GlWallpaperThread"
            const val IDLE_RELEASE_NS = 15_000_000_000L
            const val STATS_LOG_NS = 3_000_000_000L
            const val FRAME_MISS_TOLERANCE_NS = 1_000_000L
            const val MIN_PERFORMANCE_SCALE = 0.70f
            // A preview request may arrive while "pause in power saver" is active. Keep the
            // preview engine awake after the request is consumed so the forced object remains
            // visible instead of presenting a single frame and immediately returning to idle.
            const val PREVIEW_OBJECT_POWER_OVERRIDE_NS = 29_000_000_000L
        }

        @Volatile private var running = true
        @Volatile private var paused = true
        @Volatile private var powerSave = false
        @Volatile private var width = 1
        @Volatile private var height = 1
        @Volatile private var settingsReloadRequested = true
        @Volatile private var resizeRequested = true
        @Volatile private var debugStats = StarfieldPrefs.debugStatsEnabled(prefs)
        @Volatile private var adaptiveQuality = StarfieldPrefs.adaptiveQualityEnabled(prefs)

        private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        private var renderer: GlStarfieldRenderer? = null
        private var frameRateHintFps = 0
        private var performanceScale = 1f
        private var platformFrameCapFps = 0
        private var frameCapProbeWindows = 0
        private var lastRequestedFps = StarfieldPrefs.effectiveFps(prefs, powerSave).coerceAtLeast(1)

        fun requestStop() {
            running = false
            interrupt()
        }

        fun setPaused(value: Boolean) {
            paused = value
            if (!value) settingsReloadRequested = true
            interrupt()
        }

        fun setPowerSave(value: Boolean) {
            powerSave = value
            settingsReloadRequested = true
            interrupt()
        }

        fun setSize(newWidth: Int, newHeight: Int) {
            width = newWidth.coerceAtLeast(1)
            height = newHeight.coerceAtLeast(1)
            resizeRequested = true
            interrupt()
        }

        fun requestSettingsReload() {
            settingsReloadRequested = true
            interrupt()
        }

        override fun run() {
            var lastFrameNs = 0L
            var idleSinceNs = 0L
            val startNs = System.nanoTime()
            var statsWindowStartNs = 0L
            var statsFrameCount = 0
            var statsMissedFrames = 0
            var statsDrawTotalNs = 0L
            var statsFrameTotalNs = 0L
            var statsMaxDrawNs = 0L
            var statsMaxFrameNs = 0L
            var previewObjectPowerOverrideUntilNs = 0L
            try {
                while (running) {
                    val loopNowNs = System.nanoTime()
                    // previewObjectRequested() also recognizes the legacy supernova and pulsar
                    // flags, so old settings screens retain the same wake-up behavior.
                    val previewObjectPending = allowPreviewTestRequests &&
                        StarfieldPrefs.previewObjectRequested(prefs) != null
                    if (!paused && previewObjectPending) {
                        previewObjectPowerOverrideUntilNs = maxOf(
                            previewObjectPowerOverrideUntilNs,
                            loopNowNs + PREVIEW_OBJECT_POWER_OVERRIDE_NS
                        )
                    }
                    val previewObjectPowerOverride =
                        allowPreviewTestRequests && loopNowNs < previewObjectPowerOverrideUntilNs
                    val shouldIdle = paused ||
                        !surface.isValid ||
                        (StarfieldPrefs.shouldPauseForPowerSave(prefs, powerSave) && !previewObjectPowerOverride)

                    if (shouldIdle) {
                        statsWindowStartNs = 0L
                        statsFrameCount = 0
                        statsMissedFrames = 0
                        statsDrawTotalNs = 0L
                        statsFrameTotalNs = 0L
                        statsMaxDrawNs = 0L
                        statsMaxFrameNs = 0L
                        val nowNs = System.nanoTime()
                        if (idleSinceNs == 0L) idleSinceNs = nowNs
                        lastFrameNs = 0L
                        if (nowNs - idleSinceNs >= IDLE_RELEASE_NS) {
                            releaseGlResources()
                        }
                        sleepQuietly(80L)
                        continue
                    }
                    idleSinceNs = 0L

                    try {
                        ensureGlResources()
                    } catch (t: Throwable) {
                        Log.w(TAG, "Unable to initialize OpenGL wallpaper resources; retrying", t)
                        releaseGlResources()
                        resizeRequested = true
                        settingsReloadRequested = true
                        lastFrameNs = 0L
                        sleepQuietly(250L)
                        continue
                    }
                    applyFrameRateHint()
                    val currentRenderer = renderer ?: continue

                    if (resizeRequested) {
                        resizeRequested = false
                        currentRenderer.resize(width, height)
                    }

                    val beforeFrameNs = System.nanoTime()
                    if (settingsReloadRequested) {
                        settingsReloadRequested = false
                        currentRenderer.reloadSettings()
                        var resetStats = false
                        val newRequestedFps = requestedFrameRate()
                        if (newRequestedFps != lastRequestedFps) {
                            lastRequestedFps = newRequestedFps
                            clearPlatformFrameCap()
                            performanceScale = 1f
                            currentRenderer.setPerformanceScale(requestedPerformanceScale())
                            resetStats = true
                        }
                        val newAdaptiveQuality = StarfieldPrefs.adaptiveQualityEnabled(prefs)
                        if (newAdaptiveQuality != adaptiveQuality) {
                            adaptiveQuality = newAdaptiveQuality
                            clearPlatformFrameCap()
                            performanceScale = 1f
                            currentRenderer.setPerformanceScale(requestedPerformanceScale())
                            resetStats = true
                            Log.i(TAG, "Adaptive quality ${if (adaptiveQuality) "enabled" else "disabled"}")
                        }
                        val newDebugStats = StarfieldPrefs.debugStatsEnabled(prefs)
                        if (newDebugStats != debugStats) {
                            debugStats = newDebugStats
                            resetStats = true
                            Log.i(TAG, "Performance stats ${if (debugStats) "enabled" else "disabled"}")
                        }
                        if (resetStats) {
                            statsWindowStartNs = 0L
                            statsFrameCount = 0
                            statsMissedFrames = 0
                            statsDrawTotalNs = 0L
                            statsFrameTotalNs = 0L
                            statsMaxDrawNs = 0L
                            statsMaxFrameNs = 0L
                        }
                    }

                    val frameStartNs = beforeFrameNs
                    val dt = if (lastFrameNs == 0L) 1f / 60f else (frameStartNs - lastFrameNs) / 1_000_000_000f
                    lastFrameNs = frameStartNs
                    val timeSeconds = (frameStartNs - startNs) / 1_000_000_000f

                    val drawStartNs = System.nanoTime()
                    currentRenderer.draw(dt, timeSeconds)
                    val drawElapsedNs = System.nanoTime() - drawStartNs
                    if (!EGL14.eglSwapBuffers(eglDisplay, eglSurface)) {
                        val eglError = EGL14.eglGetError()
                        Log.w(TAG, "eglSwapBuffers failed: 0x${Integer.toHexString(eglError)}")
                        // Any failed swap may leave the display, surface, or context in
                        // an unusable state. Rebuild all three instead of spinning on it.
                        releaseGlResources()
                        resizeRequested = true
                        settingsReloadRequested = true
                        lastFrameNs = 0L
                        sleepQuietly(200L)
                    } else {
                        if (running && !paused && surface.isValid) {
                            currentRenderer.onFramePresented()?.let(onPreviewPresented)
                        }
                    }

                    val frameElapsedNs = System.nanoTime() - frameStartNs
                    val targetNs = targetFrameNs()
                    // Adaptive quality needs the same rolling frame window as optional
                    // diagnostics. Keep measuring when logging is off so the default-on
                    // quality controller can actually react to missed frames.
                    if (debugStats || adaptiveQuality) {
                        if (statsWindowStartNs == 0L) statsWindowStartNs = frameStartNs
                        statsFrameCount++
                        statsDrawTotalNs += drawElapsedNs
                        statsFrameTotalNs += frameElapsedNs
                        statsMaxDrawNs = maxOf(statsMaxDrawNs, drawElapsedNs)
                        statsMaxFrameNs = maxOf(statsMaxFrameNs, frameElapsedNs)
                        if (frameElapsedNs > targetNs + FRAME_MISS_TOLERANCE_NS) statsMissedFrames++
                        val windowNs = frameStartNs - statsWindowStartNs
                        if (windowNs >= STATS_LOG_NS) {
                            val actualFps = statsFrameCount * 1_000_000_000.0 / windowNs.toDouble()
                            val requestedFps = requestedFrameRate()
                            val targetFps = (1_000_000_000L / targetNs.coerceAtLeast(1L)).toInt()
                            val capChanged = updatePlatformFrameCap(actualFps, requestedFps, targetFps, currentRenderer)
                            if (!capChanged) {
                                performanceScale = nextPerformanceScale(
                                    actualFps = actualFps,
                                    targetFps = targetFps,
                                    averageDrawNs = statsDrawTotalNs / statsFrameCount.coerceAtLeast(1),
                                    targetNs = targetNs,
                                    missedFrames = statsMissedFrames,
                                    frameCount = statsFrameCount
                                )
                            }
                            currentRenderer.setPerformanceScale(requestedPerformanceScale())
                            if (debugStats) {
                                logPerfStats(
                                    windowNs = windowNs,
                                    frameCount = statsFrameCount,
                                    missedFrames = statsMissedFrames,
                                    drawTotalNs = statsDrawTotalNs,
                                    frameTotalNs = statsFrameTotalNs,
                                    maxDrawNs = statsMaxDrawNs,
                                    maxFrameNs = statsMaxFrameNs,
                                    targetNs = targetNs,
                                    rendererStats = currentRenderer.snapshotStats()
                                )
                            }
                            statsWindowStartNs = frameStartNs
                            statsFrameCount = 0
                            statsMissedFrames = 0
                            statsDrawTotalNs = 0L
                            statsFrameTotalNs = 0L
                            statsMaxDrawNs = 0L
                            statsMaxFrameNs = 0L
                        }
                    }
                    val delayNs = (targetNs - frameElapsedNs).coerceAtLeast(0L)
                    if (delayNs > 0L) sleepNanos(delayNs)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "OpenGL wallpaper thread crashed", t)
            } finally {
                releaseGlResources()
            }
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
                    "perf fps=%.1f/%d request=%d cap=%d frameMs=%.2f/%.2f drawMs=%.2f/%.2f missed=%d quality=%.2f size=%dx%d powerSave=%s stars=%d/%d/%d planets=%d flybys=%d/%d/%d flybyPlanets=%d dust=%d nebulas=%d comets=%d blackHoles=%d lenses=%d supernovas=%d/%d pulsars=%d planetaryNebulas=%d flares=%d novae=%d eclipsing=%d deep=%d galaxies=%d clusters=%d/%d remnants=%d protostars=%d bow=%d wr=%d galaxyLenses=%d asteroids=%d rogues=%d extinction=%s resolved=%d/%d droppedBodies=%d",
                    actualFps,
                    targetFps,
                    requestedFrameRate(),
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
            return if (adaptiveQuality) performanceScale else 1f
        }

        private fun updatePlatformFrameCap(
            actualFps: Double,
            requestedFps: Int,
            targetFps: Int,
            currentRenderer: GlStarfieldRenderer
        ): Boolean {
            if (!adaptiveQuality || requestedFps <= 60 || targetFps <= 60) {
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
                    frameRateHintFps = 0
                    performanceScale = 1f
                    currentRenderer.setPerformanceScale(requestedPerformanceScale())
                    Log.i(TAG, "Using stable 60 FPS fallback; requested $requestedFps FPS is not being delivered by the wallpaper surface")
                    return true
                }
            } else if (actualFps >= requestedFps * 0.88) {
                frameCapProbeWindows = 0
                if (platformFrameCapFps != 0) {
                    platformFrameCapFps = 0
                    frameRateHintFps = 0
                    Log.i(TAG, "Cleared wallpaper surface FPS fallback")
                }
            } else {
                frameCapProbeWindows = 0
            }
            return false
        }

        private fun clearPlatformFrameCap() {
            platformFrameCapFps = 0
            frameCapProbeWindows = 0
            frameRateHintFps = 0
        }

        private fun requestedFrameRate(): Int {
            return StarfieldPrefs.effectiveFps(prefs, powerSave).coerceAtLeast(1)
        }

        private fun activeFrameRate(): Int {
            val requested = requestedFrameRate()
            val cap = platformFrameCapFps
            return if (cap in 1 until requested) cap else requested
        }

        private fun targetFrameNs(): Long {
            val fps = activeFrameRate()
            return (1_000_000_000L / fps).coerceAtLeast(1L)
        }

        private fun applyFrameRateHint() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            val fps = activeFrameRate()
            if (fps == frameRateHintFps) return
            try {
                surface.setFrameRate(fps.toFloat(), Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
                frameRateHintFps = fps
                Log.i(TAG, "Requested wallpaper surface frame rate: $fps FPS")
            } catch (t: Throwable) {
                frameRateHintFps = fps
                Log.w(TAG, "Unable to request wallpaper surface frame rate: $fps FPS", t)
            }
        }

        private fun sleepQuietly(ms: Long) {
            try {
                sleep(ms)
            } catch (_: InterruptedException) {
                // Used to wake the render thread after lifecycle/settings changes.
            }
        }

        private fun sleepNanos(ns: Long) {
            val millis = ns / 1_000_000L
            val nanos = (ns % 1_000_000L).toInt()
            try {
                sleep(millis, nanos)
            } catch (_: InterruptedException) {
                // Used to wake the render thread after lifecycle/settings changes.
            }
        }

        private fun ensureGlResources() {
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
                initEgl()
                resizeRequested = true
            }
            if (renderer == null) {
                renderer = GlStarfieldRenderer(appContext, allowPreviewTestRequests).also {
                    it.init()
                    it.resize(width, height)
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
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) throw RuntimeException("Unable to get EGL display")

            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
                throw RuntimeException("Unable to initialize EGL: 0x${Integer.toHexString(EGL14.eglGetError())}")
            }

            val attribList = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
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
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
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
}
