package com.example

import com.example.ai.RoadRoutingEngine
import com.example.data.local.IcyRoadEntity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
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

    @Test
    fun decodePolyline5MatchesKnownCoordinates() {
        // Known Google Encoded Polyline5 string for (~38.5,-120.2), (~40.7,-120.95), (~43.252,-126.453)
        val encoded = "_p~iF~ps|U_ulLnnqC_mqNvxq`@"
        val decoded = RoadRoutingEngine.decodePolyline5(encoded)
        assertEquals(3, decoded.size)
        assertEquals(38.5, decoded[0].first, 1e-4)
        assertEquals(-120.2, decoded[0].second, 1e-4)
        assertEquals(40.7, decoded[1].first, 1e-4)
        assertEquals(-120.95, decoded[1].second, 1e-4)
        assertEquals(43.252, decoded[2].first, 1e-4)
        assertEquals(-126.453, decoded[2].second, 1e-4)
    }

    @Test
    fun normalizeItalianAddressExpandsAbbreviationsAndStripsIntercomNotes() {
        val raw = "V.le Europa 12, int. 4B piano 2 citofono Rossi"
        val normalized = RoadRoutingEngine.normalizeItalianAddress(raw)
        assertTrue(normalized.startsWith("Viale Europa 12"))
        assertFalse(normalized.contains("citofono", ignoreCase = true))
        assertFalse(normalized.contains("piano", ignoreCase = true))
        assertEquals("Piazza Garibaldi 5", RoadRoutingEngine.normalizeItalianAddress("P.zza Garibaldi 5"))
        assertEquals("Corso Vittorio Emanuele 88", RoadRoutingEngine.normalizeItalianAddress("C.so Vittorio Emanuele 88"))
    }

    @Test
    fun heldKarpHandles13StopsExactly() {
        // 13 stops arranged out of order along a line from Start(7.60) -> End(7.75)
        val stopOffsets = listOf(12, 1, 9, 4, 11, 2, 7, 13, 3, 10, 5, 8, 6)
        val points = buildList {
            add(45.00 to 7.60) // Start
            stopOffsets.forEach { k -> add(45.00 to (7.60 + k * 0.01)) }
            add(45.00 to 7.75) // End
        }
        val matrix = RoadRoutingEngine.buildOfflineCostMatrix(points, emptyList())
        val order = RoadRoutingEngine.solveOptimalStopOrder(
            stopCount = 13,
            hasStart = true,
            hasEnd = true,
            costMatrix = matrix
        )
        assertEquals(13, order.size)
        val orderedLngs = order.map { points[1 + it].second }
        assertEquals(orderedLngs.sorted(), orderedLngs)
    }

    @Test
    fun heuristic2OptOrOptUntangles18StopsCleanly() {
        // 18 stops along a line, shuffled — multi-start NN + 2-opt + Or-opt should sort them monotonically
        val stopOffsets = listOf(17, 3, 14, 1, 9, 12, 6, 18, 2, 15, 8, 4, 11, 16, 5, 10, 7, 13)
        val points = buildList {
            add(45.00 to 7.60) // Start
            stopOffsets.forEach { k -> add(45.00 to (7.60 + k * 0.005)) }
            add(45.00 to 7.72) // End
        }
        val matrix = RoadRoutingEngine.buildOfflineCostMatrix(points, emptyList())
        val order = RoadRoutingEngine.solveOptimalStopOrder(
            stopCount = 18,
            hasStart = true,
            hasEnd = true,
            costMatrix = matrix
        )
        assertEquals(18, order.size)
        assertEquals(18, order.toSet().size)
        val orderedLngs = order.map { points[1 + it].second }
        assertEquals(orderedLngs.sorted(), orderedLngs)
    }

    @Test
    fun normalizeItalianAddressHandlesSingleLetterViaAndRegione() {
        assertEquals("Via Roma 12", RoadRoutingEngine.normalizeItalianAddress("V. Roma 12"))
        assertEquals("Piazza Castello 4", RoadRoutingEngine.normalizeItalianAddress("Pza Castello 4"))
        assertEquals("Regione San Lorenzo 3", RoadRoutingEngine.normalizeItalianAddress("Reg. San Lorenzo 3"))
    }

    @Test
    fun formatNominatimCandidateExtractsStreetHouseNumberPostcodeAndCity() {
        val obj = JSONObject(
            """
            {
              "lat": "45.0703",
              "lon": "7.6869",
              "display_name": "12, Via Roma, Centro, Torino, Piemonte, 10121, Italia",
              "address": {
                "road": "Via Roma",
                "house_number": "12",
                "postcode": "10121",
                "city": "Torino"
              }
            }
            """.trimIndent()
        )
        val candidate = RoadRoutingEngine.formatNominatimCandidate(obj)
        assertNotNull(candidate)
        assertEquals("Via Roma 12, 10121 Torino", candidate?.displayAddress)
        assertEquals(45.0703, candidate!!.latitude, 1e-4)
        assertEquals(7.6869, candidate.longitude, 1e-4)
    }

    @Test
    fun buildItalianGeocodeQueriesGeneratesProgressiveFallbackVariants() {
        val queries = RoadRoutingEngine.buildItalianGeocodeQueries("V.le Europa 12/A, IT-10121 Torino (TO), Italia")
        assertTrue(queries.isNotEmpty())
        assertTrue(queries[0].startsWith("Viale Europa 12/A"))
        assertFalse(queries[0].contains("Italia"))
        assertTrue(queries.any { it.contains("Viale Europa 12, 10121 Torino") })
        assertTrue(queries.any { it == "Viale Europa, Torino" || it == "Viale Europa, 10121 Torino" })
    }

    @Test
    fun normalizeItalianAddressHandlesOcrTyposAndFusedCivics() {
        assertEquals("Via Garibaldi 18, 10122 Torino", RoadRoutingEngine.normalizeItalianAddress("V1a Garibaldi18, 10122 Torino, Italia"))
        assertEquals("Piazzetta Reale 3", RoadRoutingEngine.normalizeItalianAddress("P.tta Reale 3"))
        assertEquals("Largo Brescia 4", RoadRoutingEngine.normalizeItalianAddress("Lgo Brescia 4"))
    }

    @Test
    fun formatPhotonCandidateExtractsFeatureCoordinatesAndFiltersForeignCountries() {
        val validFeature = JSONObject(
            """
            {
              "geometry": { "type": "Point", "coordinates": [7.6869, 45.0703] },
              "properties": {
                "countrycode": "IT",
                "street": "Via Roma",
                "housenumber": "12",
                "postcode": "10121",
                "city": "Torino"
              }
            }
            """.trimIndent()
        )
        val candidate = RoadRoutingEngine.formatPhotonCandidate(validFeature)
        assertNotNull(candidate)
        assertEquals("Via Roma 12, 10121 Torino", candidate?.displayAddress)
        assertEquals("Photon OSM", candidate?.sourceLabel)
        assertEquals(45.0703, candidate!!.latitude, 1e-4)
        assertEquals(7.6869, candidate.longitude, 1e-4)

        val foreignFeature = JSONObject(
            """
            {
              "geometry": { "type": "Point", "coordinates": [-73.985, 40.748] },
              "properties": {
                "countrycode": "US",
                "street": "Via Roma",
                "city": "New York"
              }
            }
            """.trimIndent()
        )
        assertEquals(null, RoadRoutingEngine.formatPhotonCandidate(foreignFeature))
    }
}
