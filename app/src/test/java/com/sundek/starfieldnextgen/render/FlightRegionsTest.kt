package com.sundek.starfieldnextgen.render

import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlightRegionsTest {
    @Test fun noUnrelatedPeaksBetweenGalaxies() {
        val route = FlightRegions()
        route.sample(null, 12000)
        assertEquals(4000, route.starTarget(12000))
        assertEquals(40, route.starTarget(120))
        assertEquals(0, route.starTarget(0))
        assertEquals(0, route.systemTarget(0))
        assertEquals(1, route.systemTarget(10))
        assertEquals(0, route.associations + route.localStars + route.fieldStars)
        assertEquals(0f, route.activity, 0f)
        assertEquals(0f, route.gas, 0f)
    }

    @Test fun diskAndLocalStarsShareTheSliderAndFollowTheVisiblePlane() {
        val route = FlightRegions()
        val kinds = mutableSetOf<GalaxyKind>()
        var peaked = false
        var seenOutside = false
        val rng = Random(13)
        repeat(48) {
            val g = GalaxyFlight(0, rng)
            kinds.add(g.kind)
            val arm = checkNotNull(g.crossing)
            var previous = 1f / 3f
            while (arm === g.crossing) {
                for (capacity in listOf(120, 4201, 12000)) {
                    route.sample(g, capacity)
                    val count = route.starTarget(capacity) + route.associations + route.fieldStars + route.localStars
                    assertEquals((capacity * route.density).roundToInt(), count)
                    assertTrue(count in capacity / 3..capacity)
                    assertTrue(route.localStars <= ArmField.STARS)
                    assertTrue(route.associations <= GalaxyLayer.KNOT_COUNT)
                    assertEquals(g.axis, route.bandAngle, 0f)
                    if (count == capacity) peaked = true
                    if (arm.light == 0f && arm.diskLight == 0f) {
                        assertEquals((capacity / 3f).roundToInt(), count)
                        assertEquals(0f, route.activity, 0f)
                        seenOutside = true
                    }
                }
                assertTrue(abs(previous - route.density) < 0.04f)
                previous = route.density
                g.advance(1f / 30f)
            }
        }
        assertEquals(GalaxyKind.entries.toSet(), kinds)
        assertTrue(peaked && seenOutside)
    }

    @Test fun aRepeatedViewKeepsTheSameEnvironmentAtDifferentFrameRates() {
        val slow = GalaxyFlight(0, Random(95))
        val fast = GalaxyFlight(0, Random(95))
        val a = FlightRegions()
        val b = FlightRegions()
        repeat(300) {
            repeat(120) { slow.advance(1f / 120f) }
            repeat(30) { fast.advance(1f / 30f) }
            a.sample(slow, 5400)
            b.sample(fast, 5400)
            assertEquals(a.density, b.density, 0.0001f)
            assertEquals(a.activity, b.activity, 0.0001f)
            assertEquals(a.bandAngle, b.bandAngle, 0.0001f)
        }
    }
}
