package dev.prep.geofence

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * This suite IS the spec. Center is a pickup point in Bangalore, radius 60 m. Deltas are
 * sized so each test isolates one behaviour. The theme: **a single fix inside is not an
 * arrival, and a car on the boundary is not a departure.**
 */
class GeofenceDetectorTest {

    private val fence = Geofence(centerLat = 12.9716, centerLng = 77.5946, radiusMeters = 60.0)
    private val t0 = 1_785_000_000_000L

    /** dLat 0.0003 ≈ 33 m (inside 60), 0.00063 ≈ 70 m (past 60, within 78 hysteresis),
     *  0.001 ≈ 111 m (well outside). */
    private fun fix(dLat: Double, accuracyMeters: Double? = 10.0, at: Long) =
        GeoFix(fence.centerLat + dLat, fence.centerLng, accuracyMeters, at)

    private fun step(state: GeofenceState, fix: GeoFix) = GeofenceDetector.step(state, fence, fix)

    // ------------------------------------------------------------------- arrival

    @Nested
    inner class Arrival {

        @Test
        fun `a single fix inside starts a dwell but does not fire arrival`() {
            val (state, event) = step(GeofenceState.Outside, fix(dLat = 0.0003, at = t0))
            assertEquals(GeofenceState.Approaching(t0), state)
            assertNull(event, "one inside fix is not an arrival")
        }

        @Test
        fun `staying inside past the dwell fires arrival exactly once`() {
            val (approaching, _) = step(GeofenceState.Outside, fix(dLat = 0.0003, at = t0))
            val (inside, event) = step(approaching, fix(dLat = 0.0003, at = t0 + GeofenceDetector.DWELL_MS))
            assertEquals(GeofenceState.Inside, inside)
            assertEquals(GeofenceEvent.ARRIVED, event)

            // A further inside fix fires nothing.
            val (still, none) = step(inside, fix(dLat = 0.0002, at = t0 + GeofenceDetector.DWELL_MS + 5_000))
            assertEquals(GeofenceState.Inside, still)
            assertNull(none)
        }

        @Test
        fun `a spike inside then back out never fires arrival`() {
            val (approaching, _) = step(GeofenceState.Outside, fix(dLat = 0.0003, at = t0))
            val (state, event) = step(approaching, fix(dLat = 0.001, at = t0 + 4_000))
            assertEquals(GeofenceState.Outside, state, "the spike fell back out before the dwell")
            assertNull(event)
        }
    }

    // ------------------------------------------------------------------ accuracy

    @Nested
    inner class AccuracyGate {

        @Test
        fun `a fix too coarse to trust moves nothing`() {
            val (state, event) = step(GeofenceState.Outside, fix(dLat = 0.0003, accuracyMeters = 80.0, at = t0))
            assertEquals(GeofenceState.Outside, state, "a 80 m fix can't confirm a 60 m fence")
            assertNull(event)
        }

        @Test
        fun `a fix with unknown accuracy moves nothing`() {
            val (state, event) = step(GeofenceState.Outside, fix(dLat = 0.0003, accuracyMeters = null, at = t0))
            assertEquals(GeofenceState.Outside, state)
            assertNull(event)
        }
    }

    // ------------------------------------------------------- departure & hysteresis

    @Nested
    inner class DepartureAndHysteresis {

        @Test
        fun `sitting just past the fence but within the exit hysteresis does not depart`() {
            val (state, event) = step(GeofenceState.Inside, fix(dLat = 0.00063, at = t0))
            assertEquals(GeofenceState.Inside, state, "70 m is past 60 but within the 78 m exit radius")
            assertNull(event)
        }

        @Test
        fun `crossing beyond the exit radius and dwelling fires departure`() {
            val (leaving, _) = step(GeofenceState.Inside, fix(dLat = 0.001, at = t0))
            assertEquals(GeofenceState.Leaving(t0), leaving)
            val (outside, event) = step(leaving, fix(dLat = 0.001, at = t0 + GeofenceDetector.DWELL_MS))
            assertEquals(GeofenceState.Outside, outside)
            assertEquals(GeofenceEvent.DEPARTED, event)
        }

        @Test
        fun `bouncing back inside during the leaving dwell cancels the departure`() {
            val (leaving, _) = step(GeofenceState.Inside, fix(dLat = 0.001, at = t0))
            val (state, event) = step(leaving, fix(dLat = 0.0003, at = t0 + 3_000))
            assertEquals(GeofenceState.Inside, state)
            assertNull(event, "it came back within hysteresis; no departure")
        }
    }
}
