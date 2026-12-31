package com.sundek.starfieldnextgen.render

import java.util.Random
import kotlin.math.abs
import kotlin.math.max
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GalaxyFlightTest {
    @Test fun closeDiskSpansTheShortAxisBeforeTheCoreLeavesTheFrame() {
        val random = Random(103)
        repeat(48) {
            val galaxy = GalaxyFlight(0, random)
            while (galaxy.depth > 0.205f) galaxy.advance(1f / 30f)
            assertTrue(galaxy.prepare(1080, 2342))
            assertEquals(1f, galaxy.opacity, 0f)
            assertTrue(abs(galaxy.clipX(0f, 0f)) < galaxy.depth)
            assertTrue(abs(galaxy.clipY(0f, 0f)) < galaxy.depth)
            val dx = (galaxy.clipX(1f, 0f) - galaxy.clipX(0f, 0f)) * 1080
            val dy = (galaxy.clipY(1f, 0f) - galaxy.clipY(0f, 0f)) * 2342
            val diameter = kotlin.math.sqrt(dx * dx + dy * dy) / galaxy.depth
            assertTrue(diameter > 1.35f * 1080)
        }
    }

    @Test fun spinVariesByDiskAndRadiusWhileTheAxisStaysFixed() {
        val directions = mutableSetOf<Boolean>()
        val speeds = mutableSetOf<Int>()
        val random = Random(123)
        repeat(48) {
            val g = GalaxyFlight(0, random)
            g.prepare(1080, 2342)
            val x = g.clipX(0.4f, 0.7f)
            val y = g.clipY(0.4f, 0.7f)
            g.advance(8f)
            assertEquals(x, g.clipX(0.4f, 0.7f), 0f)
            assertEquals(y, g.clipY(0.4f, 0.7f), 0f)
            val inner = g.rotationAt(0.1f)
            val rim = g.rotationAt(0.9f)
            assertTrue(inner * rim > 0f && abs(inner) > 2f * abs(rim))
            val degrees = Math.toDegrees(abs(inner).toDouble()) * 0.65 / (0.54f - g.depth)
            assertTrue(degrees in 8.0..10.5)
            directions.add(inner > 0f)
            speeds.add((degrees * 10).toInt())
        }
        assertEquals(2, directions.size)
        assertTrue(speeds.size > 8)
    }

    @Test fun styleChangesOnlyAffectFutureSpinAndNewPassesStartFresh() {
        val g = GalaxyFlight(0, Random(13))
        g.advance(2f)
        val first = g.rotation
        g.advance(0f, 0.12f)
        assertEquals(first, g.rotation, 0f)
        g.advance(2f, 0.12f)
        assertEquals(1.12f * first, g.rotation, 0.000001f)
        val seed = g.seed
        repeat(300) { if (g.seed == seed) g.advance(0.05f) }
        assertTrue(g.seed != seed)
        assertTrue(abs(g.rotation) < 0.001f)
    }

    @Test fun nearRimExpandsFasterThanFarRim() {
        val g = GalaxyFlight(0, Random(42))
        g.prepare(1080, 2342)
        val near = if (g.clipW(1f) < g.clipW(-1f)) 1f else -1f
        val startNear = g.clipW(near)
        val startFar = g.clipW(-near)
        g.advance(8f)
        // The apparent width along u varies as 1/w, unlike the old uniformly scaled quad.
        assertTrue(startNear / g.clipW(near) > startFar / g.clipW(-near) + 0.1f)
        assertTrue(g.clipW(0f, 0.1f) > g.clipW(0f, -0.1f))
        assertTrue(g.clipX(0f, 0f, 0.1f) != g.clipX(0f, 0f, -0.1f))
    }

    @Test fun cameraMotionIsIndependentOfFrameRateAcrossMultiplePasses() {
        fun simulate(fps: Int): GalaxyFlight {
            val g = GalaxyFlight(0, Random(34))
            repeat(90 * fps) { g.advance(1f / fps) }
            return g
        }
        val reference = simulate(30)
        for (fps in listOf(60, 90, 120)) {
            val g = simulate(fps)
            assertEquals(reference.seed, g.seed, 0f)
            assertEquals(reference.depth, g.depth, 0.0002f)
            assertEquals(reference.rotation, g.rotation, 0.0001f)
        }
    }

    @Test fun visibleRimsStayInFrontAndRecyclingIsInvisible() {
        val g = GalaxyFlight(0, Random(17))
        var passes = 0
        repeat(30 * 300) {
            val previous = g.opacity
            val seed = g.seed
            g.advance(1f / 30f)
            if (g.seed != seed) {
                assertTrue(previous < 0.002f && g.opacity < 0.002f)
                passes++
            }
            assertTrue(g.clipW(-1f) > 0f && g.clipW(1f) > 0f)
            val visible = g.prepare(1080, 2342)
            for (v in -1..1) {
                val y = g.clipY(0f, v.toFloat())
                val x = g.clipX(0f, v.toFloat())
                if (max(abs(x), abs(y)) < g.clipW(v.toFloat())) assertTrue(visible)
            }
        }
        assertTrue(passes >= 10)
    }

    @Test fun rotatingTheSurfaceKeepsTheDiskScaleInPixels() {
        val g = GalaxyFlight(0, Random(19))
        g.prepare(1080, 2342)
        val x = (g.clipX(1f, 0f) - g.clipX(0f, 0f)) * 1080
        val y = (g.clipY(1f, 0f) - g.clipY(0f, 0f)) * 2342
        g.prepare(2342, 1080)
        assertEquals(x, (g.clipX(1f, 0f) - g.clipX(0f, 0f)) * 2342, 0.001f)
        assertEquals(y, (g.clipY(1f, 0f) - g.clipY(0f, 0f)) * 1080, 0.001f)
    }
}
