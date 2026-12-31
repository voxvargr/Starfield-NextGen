package com.sundek.starfieldnextgen.render

import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot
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
        repeat(1800) { if (g.seed == seed) g.advance(0.05f) }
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
            repeat(210 * fps) { g.advance(1f / fps) }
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

    @Test fun projectedDriftSlowsGentlyAndNeverStallsAfterTheCoreExits() {
        for (fps in listOf(30, 60, 90, 120)) {
            for ((width, height) in listOf(1080 to 2342, 2342 to 1080)) {
                val g = GalaxyFlight(0, Random(42))
                val seed = g.seed
                val dt = 1f / fps
                fun distance() = hypot(g.clipX(0f, 0f) * width, g.clipY(0f, 0f) * height) / (2f * g.depth)
                var peak = 0f
                var previous = 0f
                var afterEdge = 0
                for (frame in 0 until 90 * fps) {
                    if (g.seed != seed || !g.prepare(width, height)) break
                    val before = distance()
                    g.advance(dt)
                    val speed = (distance() - before) / dt
                    peak = max(peak, speed)
                    if (max(abs(g.clipX(0f, 0f)), abs(g.clipY(0f, 0f))) > g.depth) {
                        afterEdge++
                        assertTrue("Exit accelerated at $fps FPS", speed <= previous + peak * 0.005f)
                        assertTrue("Glide stalled", speed > 0.78f * peak)
                    }
                    previous = speed
                }
                assertTrue(afterEdge > 2 * fps)
                assertEquals(0.8f, previous / peak, 0.01f)
            }
        }
    }

    @Test fun allGalaxiesClearTheViewBeforeRecyclingWithoutANearFade() {
        for ((width, height) in listOf(1080 to 2342, 2342 to 1080, 1080 to 1080)) {
            repeat(6) { index ->
                val g = GalaxyFlight(index, Random(17L + index))
                var passes = 0
                repeat(30 * 360) {
                    val seed = g.seed
                    val visible = g.prepare(width, height)
                    assertTrue(g.clipW(-1f) > 0f && g.clipW(1f) > 0f)
                    if (g.depth < 0.8f && visible) assertEquals(g.brightness, g.opacity, 0f)
                    for (v in -1..1) {
                        val y = g.clipY(0f, v.toFloat())
                        val x = g.clipX(0f, v.toFloat())
                        if (max(abs(x), abs(y)) < g.clipW(v.toFloat())) assertTrue(visible)
                    }
                    g.advance(1f / 30f)
                    if (g.seed != seed) {
                        assertTrue("Old disk or halo still on screen", !visible)
                        assertTrue("New galaxy popped into view", g.opacity < 0.002f)
                        passes++
                    }
                }
                assertTrue(passes >= 3)
            }
        }
    }

    @Test fun spiralArmsContinueThroughTheEdgeAfterCorePasses() {
        val g = GalaxyFlight(0, Random(42))
        val seed = g.seed
        var armFrames = 0
        var centerFrames = 0
        while (seed == g.seed) {
            g.prepare(1080, 2342)
            val center = max(abs(g.clipX(0f, 0f)), abs(g.clipY(0f, 0f)))
            if (center < g.depth) centerFrames++
            else if ((0..31).any {
                val angle = it * (Math.PI * 2 / 32)
                val u = 0.7f * kotlin.math.cos(angle).toFloat()
                val v = 0.7f * kotlin.math.sin(angle).toFloat()
                max(abs(g.clipX(u, v)), abs(g.clipY(u, v))) < g.clipW(v)
            }) {
                assertEquals(1f, g.opacity, 0f)
                armFrames++
            }
            g.advance(1f / 60f)
        }
        assertTrue(centerFrames > 11 * 60)
        assertTrue("Visible arm should linger for seconds", armFrames > 2 * 60)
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
