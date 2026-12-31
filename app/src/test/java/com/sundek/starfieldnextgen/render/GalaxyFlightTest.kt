package com.sundek.starfieldnextgen.render

import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GalaxyFlightTest {
    @Test fun centralDiskSpansTheShortAxisBeforeTheCoreLeavesTheFrame() {
        val random = Random(103)
        repeat(48) {
            val galaxy = GalaxyFlight(0, random)
            assertTrue(galaxy.crossing != null)
            while (galaxy.projectedW(0f) > 0.205f) galaxy.advance(1f / 30f)
            assertTrue(galaxy.prepare(1080, 2342))
            assertEquals(1f, galaxy.opacity, 0f)
            assertTrue(abs(galaxy.clipX(0f, 0f)) < galaxy.depth)
            assertTrue(abs(galaxy.clipY(0f, 0f)) < galaxy.depth)
            val dx = (galaxy.clipX(1f, 0f) - galaxy.clipX(0f, 0f)) * 1080
            val dy = (galaxy.clipY(1f, 0f) - galaxy.clipY(0f, 0f)) * 2342
            val diameter = hypot(dx, dy) / galaxy.projectedW(0f)
            assertTrue(diameter > 1.35f * 1080)
        }
    }

    @Test fun centralCoreStaysInFrameUntilTheStarFieldSurroundsTheCamera() {
        // Seed 14 used to launch a near-center miss. Seed 42 crossed the disk
        // but its nucleus left the frame long before the arm stars appeared.
        for (seed in 0L..127L) {
            val g = GalaxyFlight(0, Random(Random(seed).nextLong()))
            var passes = 0
            var entered = false
            var previous = 0f
            for (frame in 0..(600 * 30)) {
                val arm = checkNotNull(g.crossing)
                if (seed % 2L == 0L) g.prepare(1080, 2342) else g.prepare(2342, 1080)
                val center = max(abs(g.clipX(0f, 0f)), abs(g.clipY(0f, 0f))) / g.projectedW(0f)
                if (arm.diskLight > 0f) {
                    assertTrue("Core hit the edge on seed $seed", center < 0.83f)
                    if (previous > 0f) {
                        assertTrue("Core jumped on seed $seed", abs(center - previous) * 30 < 0.08f)
                    }
                    previous = center
                }
                if (arm.distance > 0f && arm.diskLight < 0.5f) {
                    assertTrue("Empty handoff on seed $seed", arm.light > 0.52f)
                    entered = true
                }
                g.advance(1f / 30f)
                if (arm !== g.crossing) {
                    assertTrue(entered)
                    if (++passes == 2) break
                    entered = false
                    previous = 0f
                }
            }
            assertEquals(2, passes)
        }
    }

    @Test fun sightLineStaysOnTheSameArmThroughThePlaneAndOutTheFarSide() {
        val g = GalaxyFlight(0, Random(42))
        val arm = checkNotNull(g.crossing)
        val seed = g.seed
        val radius = hypot(arm.u, arm.v)
        assertTrue(radius in 0.18f..0.35f)
        assertEquals(0f, arm.density, 0f)
        var inside = false
        var exited = false
        for (frame in 0..(300 * 60)) {
            if (g.seed != seed) break
            if (frame % 2 == 0) g.prepare(1080, 2342) else g.prepare(2342, 1080)
            assertEquals(0f, g.clipX(arm.u, arm.v), 0.000001f)
            assertEquals(0f, g.clipY(arm.u, arm.v), 0.000001f)
            val w = g.clipW(arm.v)
            if (abs(w) < 0.001f) {
                inside = true
                assertEquals(1f, arm.density, 0.001f)
                assertEquals(0f, arm.diskLight, 0f)
                val angle = GalaxyFlight.spiralAngle(radius, seed) + g.rotationAt(radius)
                val phase = kotlin.math.atan2(arm.v, arm.u) - angle
                assertTrue(abs(kotlin.math.sin(phase)) < 0.08f)
            }
            if (w < 0f && arm.light == 0f) exited = true
            g.advance(1f / 60f)
        }
        assertTrue(inside && exited && g.seed != seed)
    }

    @Test fun crossingsTripleThe253PathAtTheSameTravelSpeed() {
        fun timeInside(inclination: Float): Float {
            val arm = ArmCrossing(0.4f, 0f, inclination, kotlin.math.sqrt(1f - inclination * inclination), 0.1044f)
            var frames = 0
            for (frame in 0..(300 * 60)) {
                val remaining = 0.54f - 0.028f * frame / 60f
                arm.advanceTo(arm.depthAt(remaining))
                if (arm.density > 0.5f) frames++
            }
            assertEquals(0f, arm.light, 0f)
            return frames / 60f
        }
        val faceOn = timeInside(0.9f)
        val shallow = timeInside(0.2f)
        // At a steep angle the half-density height is (0.08 + 0.45) / 2.
        // At a shallow angle the ray reaches the rim much sooner.
        val oldFaceOn = 2f * 0.265f / 0.9f * 0.1044f / (0.028f * 0.4f)
        // At 0.2 inclination the vertical and radial tapers overlap.
        // The v2.5.3 half-density edge solves vertical(d) * radial(d) = 0.5.
        val oldShallow = 2f * 0.82234216f * 0.1044f / (0.028f * 0.4f)
        assertEquals(3f, faceOn / (4f * oldFaceOn), 0.002f)
        assertEquals(3f, shallow / (4f * oldShallow), 0.002f)
    }

    @Test fun localMotionKeepsItsSpeedAcrossTheExtendedInterior() {
        val arm = ArmCrossing(0.25f, 0f, 0.8f, 0.6f, 0.1044f)
        arm.advanceTo(arm.intersection)
        // Step through two full disk radii beyond the original plane.
        for (i in 1..200) {
            val before = arm.distance
            arm.advanceTo(arm.intersection - i * 0.01f * 0.1044f)
            assertEquals(0.01f, before - arm.distance, 0.00001f)
            assertTrue(arm.light > 0.5f)
            assertEquals(0f, arm.diskLight, 0f)
        }
        arm.advanceTo(arm.depthAt(arm.end))
        assertEquals(0f, arm.light, 0f)
    }

    @Test fun sidePassesStayOutsideTheCenterAtLaunchAndAfterRecycling() {
        val rng = Random(102)
        repeat(60) { index ->
            val g = GalaxyFlight(1 + index % 5, rng)
            repeat(400) {
                if (it % 2 == 0) g.prepare(1080, 2342) else g.prepare(2342, 1080)
                assertTrue(g.crossing == null)
                val center = max(abs(g.clipX(0f, 0f)), abs(g.clipY(0f, 0f))) / g.projectedW(0f)
                assertTrue("Side pass appeared central", center >= 0.439f)
                g.advance(0.25f)
            }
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
        repeat(6000) { if (g.seed == seed) g.advance(0.05f) }
        assertTrue(g.seed != seed)
        assertTrue(abs(g.rotation) < 0.001f)
    }

    @Test fun nearRimExpandsFasterThanFarRim() {
        val g = GalaxyFlight(0, Random(42))
        g.prepare(1080, 2342)
        val near = if (g.clipW(1f) < g.clipW(-1f)) 1f else -1f
        val startNear = g.projectedW(near)
        val startFar = g.projectedW(-near)
        g.advance(8f)
        // The apparent width along u varies as 1/w, unlike the old uniformly scaled quad.
        assertTrue(startNear / g.projectedW(near) > startFar / g.projectedW(-near) + 0.1f)
        assertTrue(g.clipW(0f, 0.1f) > g.clipW(0f, -0.1f))
        assertTrue(g.clipX(0f, 0f, 0.1f) != g.clipX(0f, 0f, -0.1f))
    }

    @Test fun cameraMotionIsIndependentOfFrameRateAcrossMultiplePasses() {
        fun simulate(fps: Int): GalaxyFlight {
            val g = GalaxyFlight(0, Random(34))
            repeat(360 * fps) { g.advance(1f / fps) }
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
                val g = GalaxyFlight(1, Random(0))
                assertTrue(g.crossing == null)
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
                repeat(30 * 1000) {
                    val seed = g.seed
                    val visible = g.prepare(width, height)
                    if (g.crossing == null) assertTrue(g.clipW(-1f) > 0f && g.clipW(1f) > 0f)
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
        val g = GalaxyFlight(1, Random(0))
        assertTrue(g.crossing == null)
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
                assertEquals(g.brightness, g.opacity, 0f)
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
