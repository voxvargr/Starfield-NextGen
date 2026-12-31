package com.sundek.starfieldnextgen.render

import java.util.Random
import kotlin.math.abs
import kotlin.math.max
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GalaxyFlightTest {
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
