package com.sundek.starfieldnextgen.render

import com.sundek.starfieldnextgen.settings.AstronomyStyle
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

/** Pure, deterministic astronomy rules shared by generation and unit tests. */
internal object AstronomySceneRules {
    enum class StellarClass {
        WARM_WHITE,
        YELLOW_ORANGE,
        ORANGE_RED,
        RED_DWARF,
        BLUE_WHITE,
        HOT_BLUE,
        WHITE_DWARF,
        RED_GIANT,
        BLUE_GIANT,
        BROWN_DWARF,
        NEUTRON
    }

    enum class PlanetClass {
        ROCKY,
        GAS_GIANT,
        ICE_GIANT
    }

    data class Direction(val x: Float, val y: Float)

    /**
     * A brightness-limited distant field: low-mass stars remain common, while
     * intrinsically bright white/blue stars are overrepresented among visible points.
     */
    fun balancedDistantStar(roll: Float): StellarClass {
        val r = roll.coerceIn(0f, 0.999999f)
        return when {
            r < 0.24f -> StellarClass.WARM_WHITE
            r < 0.43f -> StellarClass.YELLOW_ORANGE
            r < 0.57f -> StellarClass.ORANGE_RED
            r < 0.79f -> StellarClass.RED_DWARF
            r < 0.89f -> StellarClass.BLUE_WHITE
            r < 0.925f -> StellarClass.HOT_BLUE
            r < 0.960f -> StellarClass.WHITE_DWARF
            r < 0.982f -> StellarClass.RED_GIANT
            r < 0.991f -> StellarClass.BLUE_GIANT
            r < 0.997f -> StellarClass.BROWN_DWARF
            else -> StellarClass.NEUTRON
        }
    }

    /** A nearby, number-weighted sample dominated by M and K dwarfs. */
    fun balancedNearbyStar(roll: Float): StellarClass {
        val r = roll.coerceIn(0f, 0.999999f)
        return when {
            r < 0.60f -> StellarClass.RED_DWARF
            r < 0.78f -> StellarClass.ORANGE_RED
            r < 0.88f -> StellarClass.YELLOW_ORANGE
            r < 0.93f -> StellarClass.WARM_WHITE
            r < 0.955f -> StellarClass.WHITE_DWARF
            r < 0.970f -> StellarClass.BLUE_WHITE
            r < 0.980f -> StellarClass.HOT_BLUE
            r < 0.988f -> StellarClass.RED_GIANT
            r < 0.993f -> StellarClass.BLUE_GIANT
            r < 0.998f -> StellarClass.BROWN_DWARF
            else -> StellarClass.NEUTRON
        }
    }

    /** Strict mode pushes the nearby distribution closer to the local stellar census. */
    fun strictNearbyStar(roll: Float): StellarClass {
        val r = roll.coerceIn(0f, 0.999999f)
        return when {
            r < 0.73f -> StellarClass.RED_DWARF
            r < 0.86f -> StellarClass.ORANGE_RED
            r < 0.92f -> StellarClass.YELLOW_ORANGE
            r < 0.95f -> StellarClass.WARM_WHITE
            r < 0.972f -> StellarClass.WHITE_DWARF
            r < 0.982f -> StellarClass.BLUE_WHITE
            r < 0.988f -> StellarClass.HOT_BLUE
            r < 0.993f -> StellarClass.RED_GIANT
            r < 0.996f -> StellarClass.BLUE_GIANT
            r < 0.999f -> StellarClass.BROWN_DWARF
            else -> StellarClass.NEUTRON
        }
    }

    fun planetClass(ordinal: Int, count: Int): PlanetClass {
        if (count <= 1) return PlanetClass.ROCKY
        val fraction = ordinal.coerceIn(0, count - 1).toFloat() / (count - 1).coerceAtLeast(1).toFloat()
        return when {
            fraction < 0.42f -> PlanetClass.ROCKY
            fraction < 0.78f -> PlanetClass.GAS_GIANT
            else -> PlanetClass.ICE_GIANT
        }
    }

    /** Kepler-like relative angular velocity; callers choose one shared prograde sign. */
    fun orbitSpeed(orbitRadius: Float, baseSpeed: Float, direction: Float = 1f): Float {
        val safeRadius = orbitRadius.coerceAtLeast(0.20f)
        val safeDirection = if (direction < 0f) -1f else 1f
        return safeDirection * abs(baseSpeed) / safeRadius.pow(1.5f)
    }

    /** Unit vector pointing from the illuminating host toward the object. */
    fun awayFromHost(objectX: Float, objectY: Float, hostX: Float, hostY: Float): Direction {
        val dx = objectX - hostX
        val dy = objectY - hostY
        val length = sqrt(dx * dx + dy * dy)
        if (length <= 0.00001f) return Direction(1f, 0f)
        return Direction(dx / length, dy / length)
    }

    fun transientRarityScale(style: AstronomyStyle): Float = when (style) {
        AstronomyStyle.CINEMATIC, AstronomyStyle.BALANCED -> 1f
        AstronomyStyle.STRICT -> 0.06f
    }

    fun foregroundEncounterRate(style: AstronomyStyle, configuredRate: Float): Float {
        val rate = configuredRate.coerceIn(0f, 1f)
        return when (style) {
            AstronomyStyle.CINEMATIC -> rate * 1.10f
            AstronomyStyle.BALANCED -> rate
            AstronomyStyle.STRICT -> rate * 0.22f
        }.coerceIn(0f, 1f)
    }

    fun hostIndex(roll: Float, hostCount: Int): Int {
        if (hostCount <= 1) return 0
        val unit = roll.coerceIn(0f, 0.999999f)
        return (unit * hostCount.toFloat()).toInt().coerceIn(0, hostCount - 1)
    }

    fun orbitalPlaneTilt(sharedTilt: Float, inclinationJitter: Float, minimum: Float): Float =
        (sharedTilt + inclinationJitter).coerceIn(minimum, 1f)
}
