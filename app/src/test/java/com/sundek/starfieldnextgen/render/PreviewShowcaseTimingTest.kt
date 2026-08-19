package com.sundek.starfieldnextgen.render

import com.sundek.starfieldnextgen.settings.PreviewObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewShowcaseTimingTest {
    @Test
    fun holdsPresentedObjectForDefaultTwelveRenderedSeconds() {
        val timing = PreviewShowcaseTiming()
        timing.begin(PreviewObject.SUPERNOVA, PreviewObject.PULSAR)

        assertTrue(timing.isHolding)
        assertTrue(timing.isHolding(PreviewObject.SUPERNOVA))
        assertFalse(timing.isHolding(PreviewObject.PULSAR))
        assertNull(timing.update(11.75f, PreviewObject.PULSAR))
        assertEquals(
            PreviewObject.SUPERNOVA,
            timing.update(0.25f, PreviewObject.PULSAR)
        )
        assertFalse(timing.isHolding)
    }

    @Test
    fun manualRequestReplacementEndsHoldImmediately() {
        val timing = PreviewShowcaseTiming()
        timing.begin(PreviewObject.PULSAR, PreviewObject.PLANETARY_NEBULA)

        assertEquals(
            PreviewObject.PULSAR,
            timing.update(0.01f, PreviewObject.COMET)
        )
        assertFalse(timing.isHolding)
    }

    @Test
    fun finalObjectCanHoldWithNoPendingRequest() {
        val timing = PreviewShowcaseTiming(1f)
        timing.begin(PreviewObject.GALAXY_SCALE_LENS, null)

        assertNull(timing.update(0.5f, null))
        assertEquals(
            PreviewObject.GALAXY_SCALE_LENS,
            timing.update(0.5f, null)
        )
    }
}
