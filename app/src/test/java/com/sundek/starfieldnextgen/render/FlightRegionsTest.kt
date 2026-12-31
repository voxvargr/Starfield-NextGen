package com.sundek.starfieldnextgen.render

import java.util.Random
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlightRegionsTest {
    @Test fun gapsAndDenseBandsRepeatWithoutAbruptChangesOrExceedingCapacity() {
        val route = FlightRegions(Random(34))
        val headings = mutableSetOf<Float>()
        var gaps = 0
        var peaks = 0
        var previous = route.starTarget(12000)
        var previousSystems = route.systemTarget(56)
        repeat(12000) {
            route.advance(0.01f)
            val stars = route.starTarget(12000)
            val systems = route.systemTarget(56)
            assertTrue(stars in 1..12000 && systems in 1..56)
            assertTrue(abs(stars - previous) < 70)
            assertTrue(abs(systems - previousSystems) <= 1)
            if (stars < 900 && previous >= 900) gaps++
            if (stars == 12000 && previous < 12000) {
                peaks++
                headings.add(route.bandAngle)
            }
            previous = stars
            previousSystems = systems
        }
        assertTrue(gaps >= 5 && peaks >= 5 && headings.size >= 5)
    }

    @Test fun equalTravelYieldsTheSameRegionRegardlessOfFrameRateOrSpeed() {
        val slow = FlightRegions(Random(42))
        val fast = FlightRegions(Random(42))
        repeat(300) {
            repeat(120) { slow.advance(0.16f / 120f) }
            repeat(15) { fast.advance(0.32f / 30f) }
            assertEquals(slow.starTarget(5400).toFloat(), fast.starTarget(5400).toFloat(), 1f)
            assertEquals(slow.systemTarget(40), fast.systemTarget(40))
            assertEquals(slow.bandAngle, fast.bandAngle, 0.00001f)
        }
    }

    @Test fun sparseRegionsLeaveRoomForAPreviewHostAtMinimumSettings() {
        val route = FlightRegions(Random(15))
        var quiet = false
        repeat(1000) {
            route.advance(0.01f)
            assertEquals(0, route.starTarget(0))
            assertEquals(0, route.systemTarget(0))
            if (route.starTarget(120) < 10 && route.systemTarget(10) == 1) quiet = true
        }
        assertTrue(quiet)
    }
}
