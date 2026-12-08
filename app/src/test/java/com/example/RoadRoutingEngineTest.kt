package com.example

import com.example.ai.RoadRoutingEngine
import com.example.data.local.IcyRoadEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoadRoutingEngineTest {

    @Test
    fun polylineEncodeDecodeRoundTripPreservesCoordinates() {
        val pts = listOf(
            45.0703 to 7.6869,
            45.0751 to 7.6912,
            45.0810 to 7.6990
        )
        val encoded = RoadRoutingEngine.encodeRoutePolyline(pts)
        val decoded = RoadRoutingEngine.decodeRoutePolyline(encoded)
        assertEquals(pts.size, decoded.size)
        pts.zip(decoded).forEach { (expected, actual) ->
            assertEquals(expected.first, actual.first, 1e-6)
            assertEquals(expected.second, actual.second, 1e-6)
        }
    }

    @Test
    fun heldKarpFindsOptimalOrderWithStartAndEnd() {
        // Points: Start (0,0), Stop0 (0, 10km east), Stop1 (0, 3km east), Stop2 (0, 6km east), End (0, 12km east)
        val points = listOf(
            45.000 to 7.600, // Start
            45.000 to 7.720, // Stop 0 (~9.4 km)
            45.000 to 7.635, // Stop 1 (~2.7 km)
            45.000 to 7.675, // Stop 2 (~5.9 km)
            45.000 to 7.750  // End   (~11.8 km)
        )
        val matrix = RoadRoutingEngine.buildOfflineCostMatrix(points, emptyList())
        val order = RoadRoutingEngine.solveOptimalStopOrder(
            stopCount = 3,
            hasStart = true,
            hasEnd = true,
            costMatrix = matrix
        )
        assertEquals(listOf(1, 2, 0), order)
    }

    @Test
    fun heuristicSolverHandlesMoreThanTwelveStops() {
        val points = buildList {
            add(45.00 to 7.60) // Start
            // Add 14 stops deliberately shuffled out of longitude order
            val stopIndices = listOf(13, 2, 10, 0, 8, 5, 12, 1, 7, 3, 11, 4, 9, 6)
            for (idx in stopIndices) {
                add(45.00 to (7.61 + idx * 0.01))
            }
        }
        val matrix = RoadRoutingEngine.buildOfflineCostMatrix(points, emptyList())
        val order = RoadRoutingEngine.solveOptimalStopOrder(
            stopCount = 14,
            hasStart = true,
            hasEnd = false,
            costMatrix = matrix
        )
        assertEquals(14, order.size)
        assertEquals(14, order.toSet().size)
        // First stop visited from Start (7.60) should be the westernmost one (7.61)
        val firstCoordLng = points[1 + order.first()].second
        assertEquals(7.61, firstCoordLng, 1e-6)
    }

    @Test
    fun segmentConflictDetectsBlockedIcyRoadAndBuildsDetour() {
        val icyRoad = IcyRoadEntity(
            id = 1L,
            pointA = "Via Bloccata Nord",
            pointB = "Via Bloccata Sud",
            latA = 45.060,
            lngA = 7.680,
            latB = 45.060,
            lngB = 7.700,
            isActive = true
        )
        val intersects = RoadRoutingEngine.segmentConflictsWithIcyRoad(
            lat1 = 45.055,
            lng1 = 7.690,
            lat2 = 45.065,
            lng2 = 7.690,
            road = icyRoad
        )
        assertTrue(intersects)

        val farAway = RoadRoutingEngine.segmentConflictsWithIcyRoad(
            lat1 = 45.120,
            lng1 = 7.690,
            lat2 = 45.130,
            lng2 = 7.690,
            road = icyRoad
        )
        assertFalse(farAway)

        val polyline = RoadRoutingEngine.buildOfflineRoutePolyline(
            waypoints = listOf(45.055 to 7.690, 45.065 to 7.690),
            icyRoads = listOf(icyRoad),
            context = null
        )
        assertTrue("Expected detour waypoint inserted around blocked road", polyline.size >= 3)
    }
}
