package com.sundek.starfieldnextgen.wallpaper

import com.sundek.starfieldnextgen.settings.StarfieldPrefs
import kotlin.math.min

/** Shared by the preview and the installed wallpaper. Never writes the user's limits. */
internal class FramePolicy {
    private var thermalLimit = 120
    private var recoveryAt = Long.MAX_VALUE
    private var coolLimit = 120
    private var previewUntil = Long.MIN_VALUE
    private var previewPending = false
    private var nextFrame = 0L
    private var lastFps = 0

    fun updateThermal(status: Int, now: Long) {
        // PowerManager.THERMAL_STATUS_MODERATE and SEVERE, available from API 29.
        coolLimit = when {
            status >= 3 -> 30
            status == 2 -> 60
            else -> 120
        }
        if (coolLimit <= thermalLimit) {
            thermalLimit = coolLimit
            recoveryAt = Long.MAX_VALUE
        } else if (recoveryAt == Long.MAX_VALUE) {
            recoveryAt = now + 30_000_000_000L
        }
    }

    fun fps(
        now: Long, requested: Int, powerSave: Boolean, behavior: String,
        previewRequested: Boolean
    ): Int {
        if (now >= recoveryAt) {
            thermalLimit = coolLimit
            recoveryAt = Long.MAX_VALUE
        }
        // A request that never reaches the surface must not keep Battery Saver awake.
        if (previewRequested && !previewPending) previewUntil = now + 29_000_000_000L
        previewPending = previewRequested
        val limit = when {
            !powerSave || behavior == StarfieldPrefs.POWER_SAVE_IGNORE -> thermalLimit
            behavior == StarfieldPrefs.POWER_SAVE_PAUSE && now >= previewUntil -> 0
            else -> 30
        }
        return min(requested, limit)
    }

    val qualityCeiling: Float
        get() = when (thermalLimit) {
            30 -> 0.70f
            60 -> 0.90f
            else -> 1f
        }

    fun resetCadence() { nextFrame = 0L }

    /** Accumulate fractional display intervals (e.g. 60 fps on 90 Hz) without drift. */
    fun due(vsync: Long, fps: Int): Boolean {
        if (fps <= 0) return false
        val step = 1_000_000_000L / fps
        if (fps != lastFps || nextFrame == 0L || vsync - nextFrame >= step) {
            lastFps = fps
            nextFrame = vsync
        }
        if (vsync + 500_000L < nextFrame) return false
        nextFrame += step
        return true
    }
}
