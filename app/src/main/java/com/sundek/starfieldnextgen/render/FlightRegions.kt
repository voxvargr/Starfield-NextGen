package com.sundek.starfieldnextgen.render

import java.util.Random
import kotlin.math.roundToInt

/** Vary arrivals with distance flown. Objects already on screen finish their passes. */
internal class FlightRegions(private val random: Random) {
    private var distance = 0.0
    private var outskirts = 0.0
    private var gap = 0.0
    private var approach = 0.0
    private var arm = 0.0
    private var departure = 0.0
    private var end = 0.0
    private var sparse = 0f
    private var heading = 0f
    private var stars = NORMAL
    private var systems = NORMAL

    init {
        nextCrossing()
    }

    private fun nextCrossing() {
        // A new gap width, arm thickness and heading for each crossing.
        outskirts = 1.8 + random.nextDouble() * 1.8
        gap = outskirts + 1.6 + random.nextDouble() * 1.2
        approach = gap + 3.4 + random.nextDouble() * 1.7
        arm = approach + 2.8 + random.nextDouble() * 1.6
        departure = arm + 2.6 + random.nextDouble() * 2.8
        end = departure + 1.8 + random.nextDouble() * 1.6
        sparse = 0.025f + random.nextFloat() * 0.045f
        heading = random.nextFloat() * 1.5f - 0.75f
    }

    fun advance(delta: Float, crossing: Float = 0f) {
        distance += delta
        while (distance >= end) {
            distance -= end
            nextCrossing()
        }
        stars = densityAt(distance)
        // A visible arm fills in an otherwise sparse region, up to the user's
        // normal star budget. Stars already in flight still finish their pass.
        stars += crossing * (1f - stars)
        // Close systems spawn farther away and take longer to arrive. Look ahead by
        // less than the shortest normal stretch, including across a route boundary.
        systems = densityAt(distance + 1.5)
    }

    private fun densityAt(d: Double): Float = when {
        d < outskirts -> NORMAL
        d < gap -> blend(d, outskirts, gap, NORMAL, sparse)
        d < approach -> sparse
        d < arm -> blend(d, approach, arm, sparse, 1f)
        d < departure -> 1f
        d < end -> blend(d, departure, end, 1f, NORMAL)
        else -> NORMAL
    }

    private fun blend(d: Double, start: Double, stop: Double, from: Float, to: Float): Float {
        val t = ((d - start) / (stop - start)).toFloat()
        return from + (to - from) * t * t * (3f - 2f * t)
    }

    fun starTarget(capacity: Int) = (stars * capacity).roundToInt()
    fun systemTarget(capacity: Int) = (systems * capacity).roundToInt().coerceAtLeast(minOf(1, capacity))

    // Concentrate newly born stars into a tilted band. Leave a disabled plane disabled.
    val armStrength get() = ((stars - NORMAL) / (1f - NORMAL)).coerceIn(0f, 1f)
    val bandAngle get() = -0.30f + (heading + 0.30f) * armStrength

    private companion object {
        const val NORMAL = 0.58f
    }
}
