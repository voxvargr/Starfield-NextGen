package com.sundek.starfieldnextgen.render

import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt

/** One route drives both the visible disk and every local population. */
internal class FlightRegions {
    var armStrength = 0f
        private set
    var bandAngle = 0f
        private set
    var density = OUTSIDE
        private set
    var activity = 0f
        private set
    var gas = 0f
        private set
    var associations = 0
        private set
    var localStars = 0
        private set
    var fieldStars = 0
        private set
    var groupVisibility = 1f
        private set

    // Keep the fast-moving population stable. The additional slots resolve into
    // associations on approach, and into local stars as the disk fills the sky.
    fun starTarget(capacity: Int) = (capacity * OUTSIDE).roundToInt()
    fun systemTarget(capacity: Int) = (capacity * (0.08f + 0.92f * activity))
        .roundToInt().coerceAtLeast(min(1, capacity))

    fun sample(g: GalaxyFlight?, capacity: Int) {
        val arm = g?.crossing
        val disk = arm?.diskLight ?: 1f
        val halo = if (g != null) (1f - smooth(0.22f, 0.54f, g.depth)) * disk else 0f
        armStrength = arm?.light ?: 0f
        bandAngle = g?.axis ?: 0f
        val kind = g?.kind ?: GalaxyKind.SPIRAL
        val peak = arm?.concentration ?: 0f
        val fill = armStrength * peak
        // A distant spiral can resolve into clusters before the local stars arrive.
        val approach = 0.30f * halo
        density = OUTSIDE + (1f - OUTSIDE) * (approach + (1f - approach) * fill)
        activity = (0.12f * halo + 0.88f * fill).coerceIn(0f, 1f)
        gas = kind.gas * activity
        val extra = (capacity * density).roundToInt() - starTarget(capacity)
        associations = min(GalaxyLayer.KNOT_COUNT, (extra * disk * 0.68f).roundToInt())
        localStars = min(ArmField.STARS, ((extra - associations) * (0.36f + 0.64f * disk)).roundToInt())
        fieldStars = extra - associations - localStars
        // Distant groups are tied to this encounter. Leave long quiet runs
        // between groups, including some isolated approaches.
        groupVisibility = if (g == null) 0f else {
            val companions = smooth(0.18f, 0.44f, (g.seed * 13f) % 1f)
            val arrival = (1f - smooth(0.44f, 0.94f, g.depth)) * maxOf(disk, armStrength)
            (0.07f + 0.93f * companions * arrival) * (1f - 0.89f * armStrength)
        }
    }

    companion object {
        // Soften the moving boundary of a density budget instead of popping
        // dozens of fully lit points on the same frame.
        fun visibility(index: Int, count: Int) = smooth(0f, maxOf(1f, count * 0.12f), (count - index).toFloat())

        const val OUTSIDE = 1f / 3f

        fun smooth(low: Float, high: Float, value: Float): Float {
            val t = ((value - low) / (high - low)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}

// IDs are also consumed by the disk fragment shader.
internal enum class GalaxyKind(val gas: Float, val warmth: Float) {
    SPIRAL(1f, 0.12f),
    BARRED(0.92f, 0.28f),
    ELLIPTICAL(0.04f, 0.92f),
    IRREGULAR(1.1f, 0.08f),
    DWARF(0.48f, 0.46f);

    companion object {
        fun forSeed(seed: Float) = when {
            seed < 0.42f -> SPIRAL
            seed < 0.66f -> BARRED
            seed < 0.79f -> ELLIPTICAL
            seed < 0.90f -> IRREGULAR
            else -> DWARF
        }
    }

    fun concentration(distance: Float, seed: Float): Float {
        // Unequal gaps between associations, anchored to the same world depth
        // as the gas. An old spheroid has very little banding.
        val waves = (0.5f + 0.34f * cos(distance * 7.4f) +
            0.16f * cos(distance * 13.1f + seed * 6.28f)).coerceIn(0f, 1f)
        val knot = FlightRegions.smooth(0.10f, 0.83f, waves)
        return when (this) {
            ELLIPTICAL -> 0.78f + 0.16f * knot
            IRREGULAR -> 0.31f + 0.69f * knot
            DWARF -> 0.33f + 0.42f * knot
            BARRED -> 0.56f + 0.44f * knot
            SPIRAL -> 0.49f + 0.51f * knot
        }
    }
}
