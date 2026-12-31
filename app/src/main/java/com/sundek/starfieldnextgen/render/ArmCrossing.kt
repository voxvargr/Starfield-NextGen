package com.sundek.starfieldnextgen.render

import kotlin.math.abs
import kotlin.math.hypot

/** A straight ray through (u, v) in a disk. Distances below are in disk radii. */
internal class ArmCrossing(
    val u: Float,
    val v: Float,
    private val inclination: Float,
    private val tilt: Float,
    private val depthRadius: Float,
    val kind: GalaxyKind = GalaxyKind.SPIRAL,
    val seed: Float = 0f,
    val axis: Float = 0f
) {
    val intersection = -v * tilt * depthRadius
    var distance = 0f
        private set
    var density = 0f
        private set
    var light = 0f
        private set
    var concentration = 0f
        private set
    var diskLight = 1f
        private set

    // Extend the dense chord behind the first arm. Measure its two sides
    // separately, since an oblique flight can leave through the radial rim.
    private val extraDistance = (THICKNESS - 1f) * (halfDensityEdge(1f) + halfDensityEdge(-1f))

    // Ease into the stellar field, then continue through the plane and out
    // the far side. The last halo stars are behind the camera before recycling.
    val end = START - RAMP - (CRUISE_DEPTH + (1.5f + extraDistance) * depthRadius) / SPEED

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
        concentration = kind.concentration(distance, seed)
        // Resolve the material just ahead before reaching the dense midplane.
        light = 0.55f * density + 0.30f * densityAt(distance - 0.25f) +
            0.15f * densityAt(distance - 0.55f)
        // Replace the distant sheet with depth-resolved light near the eye.
        diskLight = smooth(0.02f, 0.42f, distance)
    }

    private fun densityAt(d: Float): Float {
        // Only the density envelope stretches. Keep the actual distance for
        // parallax so each new star and cloud still passes at flight speed.
        return when {
            d > 0f -> diskDensity(d)
            d < -extraDistance -> diskDensity(d + extraDistance)
            else -> 1f
        }
    }

    private fun halfDensityEdge(direction: Float): Float {
        // The smooth vertical and radial falloffs overlap. Solve their product
        // once per encounter, outside the per-frame update.
        var low = 0f
        var high = 2f
        repeat(14) {
            val mid = (low + high) * 0.5f
            if (diskDensity(direction * mid) > 0.5f) low = mid else high = mid
        }
        return (low + high) * 0.5f
    }

    private fun diskDensity(d: Float): Float {
        // Resolve the ray into travel along the disk and height above it.
        // At shallow angles the radial edge can be reached before the top of the layer.
        val radius = hypot(u, v - d * tilt)
        val height = abs(d) * inclination
        return (1f - smooth(0.08f, 0.45f, height)) * (1f - smooth(0.72f, 1.12f, radius))
    }

    private companion object {
        // v2.5.3 ran at four times the original half-density chord.
        const val THICKNESS = 4f * 3f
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
