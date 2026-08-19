package com.sundek.starfieldnextgen.render

import com.sundek.starfieldnextgen.settings.AstronomyStyle
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class AstronomySceneRulesTest {
    @Test
    fun nearbyBalancedPopulationIsRedDwarfDominated() {
        var redDwarfs = 0
        val samples = 10_000
        for (i in 0 until samples) {
            val roll = (i + 0.5f) / samples.toFloat()
            if (AstronomySceneRules.balancedNearbyStar(roll) == AstronomySceneRules.StellarClass.RED_DWARF) {
                redDwarfs++
            }
        }

        assertEquals(6_000, redDwarfs)
    }

    @Test
    fun strictNearbyPopulationFurtherFavorsRedDwarfs() {
        val balanced = (0 until 10_000).count {
            AstronomySceneRules.balancedNearbyStar((it + 0.5f) / 10_000f) ==
                AstronomySceneRules.StellarClass.RED_DWARF
        }
        val strict = (0 until 10_000).count {
            AstronomySceneRules.strictNearbyStar((it + 0.5f) / 10_000f) ==
                AstronomySceneRules.StellarClass.RED_DWARF
        }

        assertTrue(strict > balanced)
        assertEquals(7_300, strict)
    }

    @Test
    fun planetsShareProgradeDirectionAndInnerPlanetsMoveFaster() {
        val inner = AstronomySceneRules.orbitSpeed(0.8f, 1.0f, direction = -1f)
        val middle = AstronomySceneRules.orbitSpeed(1.4f, 1.0f, direction = -1f)
        val outer = AstronomySceneRules.orbitSpeed(2.2f, 1.0f, direction = -1f)

        assertTrue(inner < 0f && middle < 0f && outer < 0f)
        assertTrue(abs(inner) > abs(middle))
        assertTrue(abs(middle) > abs(outer))
    }

    @Test
    fun tailDirectionIsNormalizedAndPointsAwayFromHost() {
        val direction = AstronomySceneRules.awayFromHost(
            objectX = 4f,
            objectY = 6f,
            hostX = 1f,
            hostY = 2f
        )

        assertEquals(1f, sqrt(direction.x * direction.x + direction.y * direction.y), 0.00001f)
        assertTrue(direction.x > 0f)
        assertTrue(direction.y > 0f)
    }

    @Test
    fun planetMorphologyProgressesFromRockyToGiants() {
        assertEquals(AstronomySceneRules.PlanetClass.ROCKY, AstronomySceneRules.planetClass(0, 5))
        assertEquals(AstronomySceneRules.PlanetClass.GAS_GIANT, AstronomySceneRules.planetClass(2, 5))
        assertEquals(AstronomySceneRules.PlanetClass.ICE_GIANT, AstronomySceneRules.planetClass(4, 5))
    }

    @Test
    fun resolvedBodyBuffersRemainExplicitlyCapped() {
        assertEquals(48, ResolvedBodyRenderer.MAX_PLANETS)
        assertEquals(8, ResolvedBodyRenderer.MAX_COMETS)
        assertEquals(18, DEEP_SKY_OBJECT_CAPACITY)
        assertEquals(108, DEEP_SKY_VERTEX_CAPACITY)
    }

    @Test
    fun seededStrictGenerationProducesFarFewerTransientEvents() {
        val random = Random(0x5eedL)
        var balancedEvents = 0
        var strictEvents = 0
        val baseChance = 0.04f
        repeat(100_000) {
            val roll = random.nextFloat()
            if (roll < baseChance * AstronomySceneRules.transientRarityScale(AstronomyStyle.BALANCED)) {
                balancedEvents++
            }
            if (roll < baseChance * AstronomySceneRules.transientRarityScale(AstronomyStyle.STRICT)) {
                strictEvents++
            }
        }

        assertTrue(balancedEvents > 3_500)
        assertTrue(strictEvents in 150..350)
        assertTrue(strictEvents * 10 < balancedEvents)
    }

    @Test
    fun seededChildrenAlwaysReferenceAValidHost() {
        val random = Random(0xC0FFEEL)
        val hostCount = 17
        repeat(10_000) {
            val host = AstronomySceneRules.hostIndex(random.nextFloat(), hostCount)
            assertTrue(host in 0 until hostCount)
        }
    }

    @Test
    fun strictForegroundRateIsLowerThanBalancedCompression() {
        assertEquals(
            0.20f,
            AstronomySceneRules.foregroundEncounterRate(AstronomyStyle.BALANCED, 0.20f),
            0.00001f
        )
        assertEquals(
            0.044f,
            AstronomySceneRules.foregroundEncounterRate(AstronomyStyle.STRICT, 0.20f),
            0.00001f
        )
    }

    @Test
    fun smallInclinationJitterKeepsPlanetsInOneSharedPlane() {
        val sharedTilt = 0.56f
        val tilts = (-3..3).map {
            AstronomySceneRules.orbitalPlaneTilt(sharedTilt, it * 0.01f, 0.10f)
        }

        assertTrue(tilts.maxOrNull()!! - tilts.minOrNull()!! <= 0.061f)
    }
}
