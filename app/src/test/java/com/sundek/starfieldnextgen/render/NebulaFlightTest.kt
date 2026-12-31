package com.sundek.starfieldnextgen.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NebulaFlightTest {
    @Test fun movementIsSlowerAtEveryDepthAndEasesNearTheCamera() {
        var previous = 1f
        for (i in 340 downTo 14) {
            val speed = NebulaFlight.travelScale(i / 100f)
            assertTrue(speed in 0.37f..0.53f && speed <= previous)
            previous = speed
        }
        assertEquals(0.38f, previous, 0.0001f)
    }

    @Test fun recycledCloudsStartInvisibleAndFadeInOverSeconds() {
        for (fps in listOf(30, 60, 90, 120)) {
            val dt = 1f / fps
            var progress = 0f
            var depth = 2.45f
            var light = NebulaFlight.entryLight(progress, depth)
            assertEquals(0f, light, 0f)
            repeat(6 * fps) { i ->
                val step = 0.20f * dt * NebulaFlight.travelScale(depth)
                depth -= step
                progress = NebulaFlight.advanceFade(progress, dt, step)
                val next = NebulaFlight.entryLight(progress, depth)
                assertTrue(next >= light && next - light < 0.01f)
                light = next
                if (i + 1 == fps) assertTrue(light < 0.08f)
                if (i + 1 == 3 * fps) assertEquals(0.5f, light, 0.001f)
            }
            assertEquals(1f, light, 0.001f)
        }
    }

    @Test fun qualityRecoveryDoesNotPopNearbyCloudsIntoView() {
        var weight = 1f
        repeat(61) { weight = NebulaFlight.adjustPopulation(weight, false, 1f / 60f) }
        assertEquals(0f, weight, 0f)
        repeat(120) { weight = NebulaFlight.adjustPopulation(weight, true, 1f / 60f) }
        assertEquals(0.5f, weight, 0.001f)
    }
}
