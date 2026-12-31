package com.sundek.starfieldnextgen.render

import kotlin.math.abs
import kotlin.math.hypot

/** A straight ray through (u, v) in a disk. Distances below are in disk radii. */
internal class ArmCrossing(
    val u: Float,
    val v: Float,
    private val inclination: Float,
    private val tilt: Float,
    private val depthRadius: Float
) {
    val intersection = -v * tilt * depthRadius
    var distance = 0f
        private set
    var density = 0f
        private set
    var light = 0f
        private set
    var diskLight = 1f
        private set

    // Ease into the stellar field, then continue through the plane and out
    // the far side. The last halo stars are behind the camera before recycling.
    val end = START - RAMP - (CRUISE_DEPTH + 1.5f * depthRadius) / SPEED

    fun depthAt(remaining: Float): Float {
        val progress = START - remaining
        return when {
            progress <= 0f -> remaining
            progress < RAMP -> remaining + (1f - SPEED) * progress * progress / (2f * RAMP)
            else -> CRUISE_DEPTH - SPEED * (progress - RAMP)
        }
    }

    fun advanceTo(depth: Float) {
        distance = (depth - intersection) / depthRadius
        density = densityAt(distance)
        // Resolve the material just ahead before reaching the dense midplane.
        light = 0.55f * density + 0.30f * densityAt(distance - 0.25f) +
            0.15f * densityAt(distance - 0.55f)
        // Replace the distant sheet with depth-resolved light near the eye.
        diskLight = smooth(0.02f, 0.42f, distance)
    }

    private fun densityAt(d: Float): Float {
        // Resolve the ray into travel along the disk and height above it.
        // At shallow angles the radial edge can be reached before the top of the layer.
        val radius = hypot(u, v - d * tilt)
        val height = abs(d) * inclination
        return (1f - smooth(0.08f, 0.45f, height)) * (1f - smooth(0.72f, 1.12f, radius))
    }

    private companion object {
        const val START = 0.18f
        const val RAMP = 0.10f
        const val SPEED = 0.40f
        const val CRUISE_DEPTH = START - RAMP * (1f + SPEED) * 0.5f

        fun smooth(low: Float, high: Float, value: Float): Float {
            val t = ((value - low) / (high - low)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}
