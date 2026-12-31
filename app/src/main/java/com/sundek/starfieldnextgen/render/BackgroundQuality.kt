package com.sundek.starfieldnextgen.render

/** Weight of the half-resolution sky. Use wall time even in reduced-motion mode. */
internal class BackgroundQuality {
    private var adaptiveHalf = false
    private var recovery = 0f
    private var progress = -1f

    fun advance(quality: Float, forceHalf: Boolean, dt: Float): Float {
        // A downgrade makes frames cheaper. Require a full three-second
        // performance window of headroom before restoring native detail.
        if (quality < 0.94f) adaptiveHalf = true
        if (adaptiveHalf && quality >= 0.98f) {
            recovery += dt
            if (recovery >= 3f) adaptiveHalf = false
        } else {
            recovery = 0f
        }

        val half = forceHalf || adaptiveHalf
        // Start directly in the selected mode. Reverse an in-progress fade in place.
        progress = when {
            progress < 0f -> if (half) 1f else 0f
            half -> (progress + dt / 0.6f).coerceAtMost(1f)
            else -> (progress - dt / 0.6f).coerceAtLeast(0f)
        }
        return progress * progress * (3f - 2f * progress)
    }
}
