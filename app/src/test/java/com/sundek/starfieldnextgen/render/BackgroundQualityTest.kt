package com.sundek.starfieldnextgen.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundQualityTest {
    @Test fun bothDirectionsEaseBetweenSinglePassEndpointsAtEveryFrameRate() {
        for (fps in listOf(30, 60, 90, 120)) {
            val dt = 1f / fps
            val quality = BackgroundQuality()
            var previous = quality.advance(1f, false, dt)
            assertEquals(0f, previous, 0f)
            for (half in listOf(true, false)) {
                repeat(fps) { frame ->
                    val next = quality.advance(1f, half, dt)
                    val change = if (half) next - previous else previous - next
                    assertTrue(change in 0f..(2.51f * dt))
                    if (frame + 1 == fps * 3 / 10) assertEquals(0.5f, next, 0.001f)
                    previous = next
                }
                assertEquals(if (half) 1f else 0f, previous, 0f)
            }
        }
    }

    @Test fun shortRecoveriesCannotBounceBetweenResolutions() {
        val quality = BackgroundQuality()
        fun step(scale: Float) = quality.advance(scale, false, 0.05f)
        assertEquals(0f, step(1f), 0f)
        assertTrue(step(0.93f) in 0.001f..0.03f)
        repeat(15) { step(0.96f) }
        repeat(3) {
            repeat(50) { assertEquals(1f, step(1f), 0f) }
            assertEquals(1f, step(0.97f), 0f)
        }
        repeat(65) { step(1f) }
        assertTrue(step(1f) in 0.2f..0.7f)
        repeat(12) { step(1f) }
        assertEquals(0f, step(1f), 0f)
    }

    @Test fun forcedHalfStartsImmediatelyAndCanReverseDuringAFade() {
        val quality = BackgroundQuality()
        fun step(half: Boolean) = quality.advance(1f, half, 0.05f)
        assertEquals(1f, step(true), 0f)
        repeat(5) { step(false) }
        val midpoint = step(false)
        assertEquals(0.5f, midpoint, 0.001f)
        assertTrue(step(true) in 0.51f..0.64f)
        assertEquals(midpoint, step(false), 0.001f)
    }
}
