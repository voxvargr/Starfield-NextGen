package com.sundek.starfieldnextgen.wallpaper

import com.sundek.starfieldnextgen.settings.StarfieldPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FramePolicyTest {
    @Test fun matchesDisplayRatesWithoutLongTermDrift() {
        for (hz in listOf(60, 90, 120)) {
            for (requested in listOf(30, 60, 90, 120)) {
                val policy = FramePolicy()
                val presented = (0 until hz * 60).count {
                    policy.due(1_000_000_000L + it * 1_000_000_000L / hz, requested)
                }
                assertEquals("$requested fps on $hz Hz", minOf(requested, hz) * 60, presented)
            }
        }
    }

    @Test fun noCatchUpBurstAfterASlowFrameOrResume() {
        val policy = FramePolicy()
        assertTrue(policy.due(1_000_000_000L, 30))
        assertTrue(policy.due(1_150_000_000L, 30))
        assertFalse(policy.due(1_158_333_333L, 30))
        policy.resetCadence()
        assertTrue(policy.due(1_166_666_666L, 30))
    }

    @Test fun pauseOnlyWakesForExplicitPreviewAndReturnsToIdle() {
        val policy = FramePolicy()
        fun rate(time: Long, preview: Boolean = false) =
            policy.fps(time, 120, true, StarfieldPrefs.POWER_SAVE_PAUSE, preview)
        assertEquals(0, rate(1))
        assertEquals(30, rate(2, true))
        assertEquals(30, rate(22_000_000_000))
        assertEquals(0, rate(29_000_000_002))
        assertFalse(policy.due(30_000_000_000, 0))
        assertEquals(30, policy.fps(31_000_000_000, 120, true, StarfieldPrefs.POWER_SAVE_CAP_30, false))
    }

    @Test fun aStuckRequestCannotRenewItsOwnPowerOverride() {
        val policy = FramePolicy()
        fun rate(second: Long, pending: Boolean) =
            policy.fps(second * 1_000_000_000L, 60, true, StarfieldPrefs.POWER_SAVE_PAUSE, pending)
        assertEquals(30, rate(0, true))
        assertEquals(30, rate(28, true))
        assertEquals(0, rate(29, true))
        assertEquals(0, rate(30, false))
        assertEquals(30, rate(31, true))
    }

    @Test fun thermalRecoveryRequiresSustainedCoolingEvenWithSaverIgnored() {
        val policy = FramePolicy()
        fun rate(seconds: Long) =
            policy.fps(seconds * 1_000_000_000L, 120, true, StarfieldPrefs.POWER_SAVE_IGNORE, false)
        policy.updateThermal(3, 0L)
        assertEquals(30, rate(0))
        assertEquals(0.7f, policy.qualityCeiling, 0.001f)
        policy.updateThermal(0, 1_000_000_000L)
        assertEquals(30, rate(28))
        policy.updateThermal(4, 29_000_000_000L)
        policy.updateThermal(2, 30_000_000_000L)
        assertEquals(30, rate(31))
        assertEquals(60, rate(60))
        policy.updateThermal(0, 62_000_000_000L)
        assertEquals(120, rate(92))
    }
}
