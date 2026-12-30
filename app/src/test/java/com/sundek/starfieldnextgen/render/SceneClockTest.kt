package com.sundek.starfieldnextgen.render

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Test

class SceneClockTest {
    @Test fun continuousOrbitsCrossTheOldFourMinuteBoundaryInBothDirections() {
        val clock = SceneClock()
        clock.advance(239.99f)
        val speeds = listOf(-1.15f, 0.34f, 2.737f)
        val before = speeds.map { clock.angle(5.1f, it) }
        val sky = clock.backdropPhase
        clock.advance(0.02f)
        for ((i, speed) in speeds.withIndex()) {
            val expected = before[i] + speed * 0.02f
            val actual = clock.angle(5.1f, speed)
            assertEquals(sin(expected), sin(actual), 0.00001f)
            assertEquals(cos(expected), cos(actual), 0.00001f)
        }
        assertEquals(sin(sky + 0.0036f), sin(clock.backdropPhase), 0.00001f)
    }

    @Test fun longSessionRetainsSubFramePrecision() {
        val clock = SceneClock()
        clock.advance(24f * 3600f)
        val before = clock.angle(0f, 1.15f)
        clock.advance(1f / 120f)
        assertEquals(cos(before + 1.15f / 120f), cos(clock.angle(0f, 1.15f)), 0.00001f)
    }
}
