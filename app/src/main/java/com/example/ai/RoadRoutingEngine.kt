package com.example.ai

import android.content.Context
import android.util.Log
import android.util.LruCache
import com.example.data.local.DeliveryStopEntity
import com.example.data.local.IcyRoadEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val ROUTING_TAG = "RoadRoutingEngine"

data class OsrmMatrix(
    val durationsSec: Array<DoubleArray>,
    val distancesMeters: Array<DoubleArray>
)

data class OsrmRouteResult(
    val polyline: List<Pair<Double, Double>>,
    val durationMinutes: Int,
    val distanceKm: Double
)

data class AddressLookupCandidate(
    val displayAddress: String,
    val latitude: Double,
    val longitude: Double,
    val sourceLabel: String = ""
)

object RoadRoutingEngine {

    private val routeMemCache = LruCache<String, OsrmRouteResult>(32)
    private val tableMemCache = LruCache<String, OsrmMatrix>(16)

    private val nominatimMutex = Mutex()
    @Volatile
    private var lastNominatimRequestMs: Long = 0L

    private val italianStreetAbbrevRegex = listOf(
        Regex("(?i)\\bv1a\\b") to "Via",
        Regex("(?i)\\bvla\\b") to "Via",
        Regex("(?i)\\bv\\.le\\b\\.?") to "Viale",
        Regex("(?i)\\bvle\\b\\.?") to "Viale",
        Regex("(?i)\\bv\\.lo\\b\\.?") to "Vicolo",
        Regex("(?i)\\bvlo\\b\\.?") to "Vicolo",
        Regex("(?i)\\bp\\.zza\\b\\.?") to "Piazza",
        Regex("(?i)\\bp\\.za\\b\\.?") to "Piazza",
        Regex("(?i)\\bpzza\\b\\.?") to "Piazza",
        Regex("(?i)\\bpza\\b\\.?") to "Piazza",
        Regex("(?i)\\bp\\.tta\\b\\.?") to "Piazzetta",
        Regex("(?i)\\bptta\\b\\.?") to "Piazzetta",
        Regex("(?i)\\bp\\.le\\b\\.?") to "Piazzale",
        Regex("(?i)\\bc\\.so\\b\\.?") to "Corso",
        Regex("(?i)\\bc/so\\b\\.?") to "Corso",
        Regex("(?i)\\bcso\\b\\.?") to "Corso",
        Regex("(?i)\\bl\\.go\\b\\.?") to "Largo",
        Regex("(?i)\\blgo\\b\\.?") to "Largo",
        Regex("(?i)\\bcirc\\.ne\\b\\.?") to "Circonvallazione",
        Regex("(?i)\\bc\\.ne\\b\\.?") to "Circonvallazione",
        Regex("(?i)\\bfraz\\.?") to "Frazione",
        Regex("(?i)\\bloc\\.?") to "Località",
        Regex("(?i)\\bc\\.da\\b\\.?") to "Contrada",
        Regex("(?i)\\breg\\.(?=\\s*[A-Za-zÀ-ÿ])") to "Regione ",
        Regex("(?i)\\bborg\\.(?=\\s*[A-Za-zÀ-ÿ])") to "Borgata ",
        Regex("(?i)\\bcasc\\.(?=\\s*[A-Za-zÀ-ÿ])") to "Cascina ",
        Regex("(?i)\\bstr\\.(?=\\s*[A-Za-zÀ-ÿ])") to "Strada ",
        Regex("(?i)\\bvic\\.(?=\\s*[A-Za-zÀ-ÿ])") to "Vicolo ",
        Regex("(?i)\\btrav\\.(?=\\s*[A-Za-zÀ-ÿ])") to "Traversa ",
        Regex("(?i)\\bs\\.s\\.\\s*") to "Strada Statale ",
        Regex("(?i)\\bs\\.p\\.\\s*") to "Strada Provinciale ",
        Regex("(?i)\\bs\\.r\\.\\s*") to "Strada Regionale ",
        Regex("(?i)\\bs\\.c\\.\\s*") to "Strada Comunale ",
        Regex("(?i)(?:^|(?<=[,\\-:]\\s{0,2}))v[./]\\s*(?=[A-Za-zÀ-ÿ])") to "Via "
    )

    private val deliveryNoiseSuffixRegex = Regex(
        "(?i)\\s*(?:,|\\(|-)?\\s*(?:citofono|campanello|piano|scala|interno|int\\.?|presso|c/o|cancello|portineria)\\b.*$"
    )
    private val trailingCountryRegex = Regex("(?i)(?:,\\s*|\\s+)(?:italia|italy)\\s*$")
    private val fusedCivicRegex = Regex("(?<=\\p{L}{3})(\\d{1,4}(?:/[A-Za-z]{1,2})?)\\b")
    private val itCapPrefixRegex = Regex("(?i)\\bIT[\\s-]+(\\d{5})\\b")
    private val civicSuffixRegex = Regex("(?i)(\\b\\d{1,4})\\s*(?:/\\s*[A-Za-z]{1,2}|\\s+(?:bis|ter|quater|rosso|nero))\\b")
    private val sncRegex = Regex("(?i)(?:,\\s*|\\s+)\\bs\\.?n\\.?c\\.?\\b")
    private val capWordRegex = Regex("\\b\\d{5}\\b")
    private val standaloneCivicNumberRegex = Regex("(?i)^(?:n[°.]?|nr\\.?|num\\.?)?\\s*\\d{1,4}(?:\\s*/\\s*[a-z]{1,2})?$")

    fun normalizeItalianAddress(raw: String): String {
        var clean = raw
            .replace(deliveryNoiseSuffixRegex, "")
            .replace(trailingCountryRegex, "")
            .replace(itCapPrefixRegex, "$1")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trimEnd(',', '-', ';')
            .trim()
        for ((pattern, replacement) in italianStreetAbbrevRegex) {
            clean = clean.replace(pattern, replacement)
        }
        clean = clean.replace(fusedCivicRegex, " $1")
        clean = clean.replace(Regex("\\s+"), " ").trim()
        return clean
    }

    fun isPlausibleItalyCoordinate(lat: Double, lng: Double): Boolean {
        return lat.isFinite() && lng.isFinite() && lat in 35.0..47.6 && lng in 6.5..19.0
    }

    /**
     * Generates progressive geocoding fallback queries from strictest (exact street+civic+CAP+city)
     * down to civic-relaxed, CAP-relaxed, and road-level queries to maximize geocoder hit rate.
     */
    fun buildItalianGeocodeQueries(rawAddress: String): List<String> {
        val trimmed = rawAddress.trim()
        if (trimmed.length < 3) return emptyList()
        val norm = normalizeItalianAddress(trimmed).ifBlank { trimmed }
        val withoutProv = norm.replace(Regex("\\s*\\([A-Za-z]{2}\\)"), "").replace(Regex("\\s+"), " ").trim()

        val out = LinkedHashSet<String>()
        out.add(norm)
        if (withoutProv.isNotBlank()) out.add(withoutProv)

        // 2. Relax house number qualifier: "Via Roma 12/A" -> "Via Roma 12", drop "SNC"
        val bareCivic = withoutProv
            .replace(civicSuffixRegex, "$1")
            .replace(sncRegex, "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (bareCivic.isNotBlank()) out.add(bareCivic)

        // 3. Relax CAP in case OCR misread a CAP digit while city is valid (requires >= 2 comma-separated or spaced parts)
        if (capWordRegex.containsMatchIn(bareCivic)) {
            val noCap = bareCivic.replace(capWordRegex, " ").replace(Regex("\\s*,\\s*,"), ",").replace(Regex("\\s+"), " ").trim()
            if (noCap.length >= 6) out.add(noCap)
        }

        // 4. Street-level fallback (remove civic number) so user lands right on the street instead of 0,0
        val parts = bareCivic.split(',').map { it.trim() }.filter { it.isNotBlank() }
        if (parts.size >= 2) {
            val streetPart = parts[0]
            val tokens = streetPart.split(' ').toMutableList()
            if (tokens.size >= 2 && standaloneCivicNumberRegex.matches(tokens.last())) {
                tokens.removeAt(tokens.lastIndex)
                val streetOnly = tokens.joinToString(" ")
                val cityPart = parts.drop(1).joinToString(", ")
                if (streetOnly.length >= 4 && cityPart.isNotBlank()) {
                    out.add("$streetOnly, $cityPart")
                    val cityNoCap = cityPart.replace(capWordRegex, "").replace(Regex("\\s+"), " ").trim()
                    if (cityNoCap.length >= 3 && cityNoCap != cityPart) {
                        out.add("$streetOnly, $cityNoCap")
                    }
                }
            }
        }

        return out.filter { it.length >= 3 }.take(5)
    }

    fun encodeRoutePolyline(points: List<Pair<Double, Double>>): String {
        if (points.isEmpty()) return ""
        val arr = JSONArray()
        for ((lat, lng) in points) {
            arr.put(JSONArray().put(lat).put(lng))
        }
        return arr.toString()
    }

    fun decodeRoutePolyline(json: String): List<Pair<Double, Double>> {
        if (json.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val pair = arr.optJSONArray(i) ?: continue
                    if (pair.length() >= 2) {
                        val lat = pair.optDouble(0)
                        val lng = pair.optDouble(1)
                        if (!lat.isNaN() && !lng.isNaN()) {
                            add(lat to lng)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun encodeBrushStrokes(strokes: List<List<Pair<Double, Double>>>): String {
        val cleaned = strokes.mapNotNull { stroke ->
            val pts = stroke.filter { (lat, lng) ->
                lat.isFinite() && lng.isFinite() && abs(lat) <= 85.1 && abs(lng) <= 180.0
            }
            if (pts.isEmpty()) null else pts
        }
        if (cleaned.isEmpty()) return ""
        val root = JSONArray()
        for (stroke in cleaned) {
            val arr = JSONArray()
            for ((lat, lng) in stroke) {
                arr.put(JSONArray().put(lat).put(lng))
            }
            root.put(arr)
        }
        return root.toString()
    }

    fun decodeBrushStrokes(json: String): List<List<Pair<Double, Double>>> {
        if (json.isBlank()) return emptyList()
        return try {
            val root = JSONArray(json)
            buildList {
                for (sIdx in 0 until root.length()) {
                    val strokeArr = root.optJSONArray(sIdx) ?: continue
                    val stroke = buildList {
                        for (pIdx in 0 until strokeArr.length()) {
                            val pair = strokeArr.optJSONArray(pIdx) ?: continue
                            if (pair.length() >= 2) {
                                val lat = pair.optDouble(0)
                                val lng = pair.optDouble(1)
                                if (lat.isFinite() && lng.isFinite() && abs(lat) <= 85.1 && abs(lng) <= 180.0) {
                                    add(lat to lng)
                                }
                            }
                        }
                    }
                    if (stroke.isNotEmpty()) add(stroke)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun brushRadiusKm(road: IcyRoadEntity): Double =
        (road.brushRadiusMeters.takeIf { it.isFinite() } ?: 90.0).coerceIn(20.0, 600.0) / 1000.0

    fun hasResolvableGeometry(road: IcyRoadEntity): Boolean {
        if (road.zonePointsJson.isNotBlank() && decodeBrushStrokes(road.zonePointsJson).any { it.isNotEmpty() }) {
            return true
        }
        return road.latA != null && road.lngA != null && road.latB != null && road.lngB != null
    }

    /**
     * Decodes OSRM / Google Encoded Polyline (precision 1e5).
     * ~6-8x smaller cellular payload than GeoJSON coordinates.
     */
    fun decodePolyline5(encoded: String): List<Pair<Double, Double>> {
        if (encoded.isEmpty()) return emptyList()
        val result = ArrayList<Pair<Double, Double>>(encoded.length / 4 + 2)
        var index = 0
        val len = encoded.length
        var lat = 0
        var lng = 0

        while (index < len) {
            var shift = 0
            var acc = 0
            var b: Int
            do {
                if (index >= len) return result
                b = encoded[index++].code - 63
                acc = acc or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            val dLat = if ((acc and 1) != 0) (acc shr 1).inv() else (acc shr 1)
            lat += dLat

            shift = 0
            acc = 0
            do {
                if (index >= len) return result
                b = encoded[index++].code - 63
                acc = acc or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            val dLng = if ((acc and 1) != 0) (acc shr 1).inv() else (acc shr 1)
            lng += dLng

            result.add((lat / 1e5) to (lng / 1e5))
        }
        return result
    }

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2.0) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2.0)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    fun manhattanRoadKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val midLatRad = Math.toRadians((lat1 + lat2) / 2.0)
        val dyKm = abs(lat2 - lat1) * 111.32
        val dxKm = abs(lon2 - lon1) * 111.32 * cos(midLatRad).coerceAtLeast(0.1)
        // Real road network sits between Euclidean & L1 Manhattan
        val euclidean = hypot(dxKm, dyKm)
        return 0.56 * euclidean + 0.44 * (dxKm + dyKm) * 0.85
    }

    fun estimateHopMinutes(roadKm: Double): Double {
        if (roadKm <= 0.01) return 0.0
        // Smooth speed progression from dense urban centers (22 km/h) up to provincial roads (58 km/h)
        val avgSpeedKmh = (22.0 + 13.0 * ln(1.0 + roadKm)).coerceIn(22.0, 58.0)
        return (roadKm / avgSpeedKmh) * 60.0 + 0.35
    }

    fun pointToSegmentDistanceKm(
        pLat: Double,
        pLng: Double,
        aLat: Double,
        aLng: Double,
        bLat: Double,
        bLng: Double
    ): Double {
        val refLatRad = Math.toRadians((aLat + bLat + pLat) / 3.0)
        val kx = 111.32 * cos(refLatRad).coerceAtLeast(0.1)
        val ky = 111.32

        val ax = aLng * kx
        val ay = aLat * ky
        val bx = bLng * kx
        val by = bLat * ky
        val px = pLng * kx
        val py = pLat * ky

        val dx = bx - ax
        val dy = by - ay
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-9) return hypot(px - ax, py - ay)
        val t = (((px - ax) * dx + (py - ay) * dy) / lenSq).coerceIn(0.0, 1.0)
        val projX = ax + t * dx
        val projY = ay + t * dy
        return hypot(px - projX, py - projY)
    }

    private fun orientation(ax: Double, ay: Double, bx: Double, by: Double, cx: Double, cy: Double): Int {
        val v = (by - ay) * (cx - bx) - (bx - ax) * (cy - by)
        return when {
            abs(v) < 1e-11 -> 0
            v > 0 -> 1
            else -> 2
        }
    }

    private fun onSegment(ax: Double, ay: Double, bx: Double, by: Double, cx: Double, cy: Double): Boolean {
        return bx <= maxOf(ax, cx) + 1e-9 && bx >= minOf(ax, cx) - 1e-9 &&
            by <= maxOf(ay, cy) + 1e-9 && by >= minOf(ay, cy) - 1e-9
    }

    fun segmentsIntersect(
        a1Lat: Double,
        a1Lng: Double,
        a2Lat: Double,
        a2Lng: Double,
        b1Lat: Double,
        b1Lng: Double,
        b2Lat: Double,
        b2Lng: Double
    ): Boolean {
        val o1 = orientation(a1Lng, a1Lat, a2Lng, a2Lat, b1Lng, b1Lat)
        val o2 = orientation(a1Lng, a1Lat, a2Lng, a2Lat, b2Lng, b2Lat)
        val o3 = orientation(b1Lng, b1Lat, b2Lng, b2Lat, a1Lng, a1Lat)
        val o4 = orientation(b1Lng, b1Lat, b2Lng, b2Lat, a2Lng, a2Lat)

        if (o1 != o2 && o3 != o4) return true
        if (o1 == 0 && onSegment(a1Lng, a1Lat, b1Lng, b1Lat, a2Lng, a2Lat)) return true
        if (o2 == 0 && onSegment(a1Lng, a1Lat, b2Lng, b2Lat, a2Lng, a2Lat)) return true
        if (o3 == 0 && onSegment(b1Lng, b1Lat, a1Lng, a1Lat, b2Lng, b2Lat)) return true
        if (o4 == 0 && onSegment(b1Lng, b1Lat, a2Lng, a2Lat, b2Lng, b2Lat)) return true
        return false
    }

    fun segmentConflictsWithIcyRoad(
        lat1: Double,
        lng1: Double,
        lat2: Double,
        lng2: Double,
        road: IcyRoadEntity,
        proximityKm: Double = 0.16
    ): Boolean {
        if (!road.isActive) return false
        val brushStrokes = if (road.zoneType == "BRUSH" || road.zonePointsJson.isNotBlank()) {
            decodeBrushStrokes(road.zonePointsJson)
        } else emptyList()

        if (brushStrokes.isNotEmpty()) {
            val hitRadiusKm = maxOf(proximityKm, brushRadiusKm(road))
            for (stroke in brushStrokes) {
                if (stroke.size == 1) {
                    val pt = stroke.first()
                    if (pointToSegmentDistanceKm(pt.first, pt.second, lat1, lng1, lat2, lng2) <= hitRadiusKm) {
                        return true
                    }
                } else {
                    for (k in 0 until stroke.size - 1) {
                        val a = stroke[k]
                        val b = stroke[k + 1]
                        if (segmentsIntersect(lat1, lng1, lat2, lng2, a.first, a.second, b.first, b.second)) {
                            return true
                        }
                        val minDist = minOf(
                            pointToSegmentDistanceKm(a.first, a.second, lat1, lng1, lat2, lng2),
                            pointToSegmentDistanceKm(b.first, b.second, lat1, lng1, lat2, lng2),
                            pointToSegmentDistanceKm(lat1, lng1, a.first, a.second, b.first, b.second),
                            pointToSegmentDistanceKm(lat2, lng2, a.first, a.second, b.first, b.second)
                        )
                        if (minDist <= hitRadiusKm) return true
                    }
                }
            }
            return false
        }

        val aLat = road.latA ?: return false
        val aLng = road.lngA ?: return false
        val bLat = road.latB ?: return false
        val bLng = road.lngB ?: return false
        if (segmentsIntersect(lat1, lng1, lat2, lng2, aLat, aLng, bLat, bLng)) return true
        val minDist = minOf(
            pointToSegmentDistanceKm(aLat, aLng, lat1, lng1, lat2, lng2),
            pointToSegmentDistanceKm(bLat, bLng, lat1, lng1, lat2, lng2),
            pointToSegmentDistanceKm(lat1, lng1, aLat, aLng, bLat, bLng),
            pointToSegmentDistanceKm(lat2, lng2, aLat, aLng, bLat, bLng)
        )
        return minDist <= proximityKm
    }

    fun findStopIcyWarning(stop: DeliveryStopEntity, icyRoads: List<IcyRoadEntity>): String {
        val addrLower = stop.address.lowercase(Locale.ITALIAN)
        for (road in icyRoads) {
            if (!road.isActive) continue
            val brushStrokes = if (road.zoneType == "BRUSH" || road.zonePointsJson.isNotBlank()) {
                decodeBrushStrokes(road.zonePointsJson)
            } else emptyList()

            if (brushStrokes.isNotEmpty()) {
                val sLat = stop.latitude
                val sLng = stop.longitude
                if (sLat != null && sLng != null) {
                    val thresholdKm = brushRadiusKm(road) + 0.04
                    val insideBrush = brushStrokes.any { stroke ->
                        if (stroke.size == 1) {
                            haversineKm(sLat, sLng, stroke.first().first, stroke.first().second) <= thresholdKm
                        } else {
                            (0 until stroke.size - 1).any { idx ->
                                val a = stroke[idx]
                                val b = stroke[idx + 1]
                                pointToSegmentDistanceKm(sLat, sLng, a.first, a.second, b.first, b.second) <= thresholdKm
                            }
                        }
                    }
                    if (insideBrush) {
                        val label = road.notes.ifBlank { road.pointA }
                        return "Attenzione zona bloccata/da evitare: $label"
                    }
                }
                continue
            }

            val a = road.pointA.lowercase(Locale.ITALIAN)
            val b = road.pointB.lowercase(Locale.ITALIAN)
            val nameMatch = (a.length >= 4 && a in addrLower) || (b.length >= 4 && b in addrLower)
            val geoMatch = if (stop.latitude != null && stop.longitude != null &&
                road.latA != null && road.lngA != null && road.latB != null && road.lngB != null
            ) {
                pointToSegmentDistanceKm(
                    stop.latitude, stop.longitude,
                    road.latA, road.lngA, road.latB, road.lngB
                ) <= 0.15
            } else false

            if (nameMatch || geoMatch) {
                return "Attenzione tratto bloccato/da evitare: ${road.pointA} → ${road.pointB}"
            }
        }
        return ""
    }

    fun buildOfflineCostMatrix(
        points: List<Pair<Double, Double>>,
        icyRoads: List<IcyRoadEntity>
    ): Array<DoubleArray> {
        val n = points.size
        val matrix = Array(n) { DoubleArray(n) }
        val activeIcy = icyRoads.filter { it.isActive && hasResolvableGeometry(it) }
        for (i in 0 until n) {
            val (lat1, lng1) = points[i]
            for (j in 0 until n) {
                if (i == j) continue
                val (lat2, lng2) = points[j]
                val roadKm = manhattanRoadKm(lat1, lng1, lat2, lng2)
                val estMin = estimateHopMinutes(roadKm)
                var icyHits = 0
                for (r in activeIcy.indices) {
                    if (segmentConflictsWithIcyRoad(lat1, lng1, lat2, lng2, activeIcy[r], proximityKm = 0.16)) {
                        icyHits++
                    }
                }
                val penalty = icyHits * 45.0
                // Combined fastest + shortest road objective
                matrix[i][j] = 0.65 * estMin + 0.35 * (roadKm * 1.5) + penalty
            }
        }
        return matrix
    }

    fun buildOnlineCostMatrix(
        points: List<Pair<Double, Double>>,
        osrmMatrix: OsrmMatrix,
        icyRoads: List<IcyRoadEntity>
    ): Array<DoubleArray> {
        val n = points.size
        val matrix = Array(n) { DoubleArray(n) }
        val activeIcy = icyRoads.filter { it.isActive && hasResolvableGeometry(it) }
        for (i in 0 until n) {
            val (lat1, lng1) = points[i]
            for (j in 0 until n) {
                if (i == j) continue
                val durMin = osrmMatrix.durationsSec[i][j] / 60.0
                val distKm = osrmMatrix.distancesMeters[i][j] / 1000.0
                val (lat2, lng2) = points[j]
                var icyHits = 0
                for (r in activeIcy.indices) {
                    if (segmentConflictsWithIcyRoad(lat1, lng1, lat2, lng2, activeIcy[r], proximityKm = 0.14)) {
                        icyHits++
                    }
                }
                val penalty = icyHits * 45.0
                matrix[i][j] = 0.65 * durMin + 0.35 * (distKm * 1.5) + penalty
            }
        }
        return matrix
    }

    /**
     * Solves optimal open/anchored path through all stop indices [stopOffset ..< stopOffset + stopCount].
     * Uses exact Held-Karp dynamic programming for <= 13 stops, and multi-start NN + 2-opt + Or-opt (1 & 2 nodes) for > 13.
     */
    fun solveOptimalStopOrder(
        stopCount: Int,
        hasStart: Boolean,
        hasEnd: Boolean,
        costMatrix: Array<DoubleArray>
    ): List<Int> {
        if (stopCount <= 0) return emptyList()
        val stopOffset = if (hasStart) 1 else 0
        val endIndex = if (hasEnd) stopOffset + stopCount else -1
        if (stopCount == 1) return listOf(0)

        if (stopCount <= 13) {
            return solveHeldKarp(stopCount, stopOffset, hasStart, endIndex, costMatrix)
        }
        return solveHeuristic2OptOrOpt(stopCount, stopOffset, hasStart, endIndex, costMatrix)
    }

    private fun solveHeldKarp(
        n: Int,
        offset: Int,
        hasStart: Boolean,
        endIndex: Int,
        cost: Array<DoubleArray>
    ): List<Int> {
        val fullMask = (1 shl n) - 1
        val numMasks = 1 shl n
        val dp = DoubleArray(numMasks * n) { Double.POSITIVE_INFINITY }
        val parent = IntArray(numMasks * n) { -1 }

        for (i in 0 until n) {
            val mask = 1 shl i
            dp[mask * n + i] = if (hasStart) cost[0][offset + i] else 0.0
        }

        for (mask in 1 until fullMask) {
            val baseRow = mask * n
            var remLast = mask
            while (remLast != 0) {
                val last = Integer.numberOfTrailingZeros(remLast)
                remLast = remLast and (remLast - 1)
                val curCost = dp[baseRow + last]
                if (!curCost.isFinite()) continue

                val lastRow = cost[offset + last]
                var unset = fullMask xor mask
                while (unset != 0) {
                    val next = Integer.numberOfTrailingZeros(unset)
                    val bit = 1 shl next
                    unset = unset and (unset - 1)
                    val candidate = curCost + lastRow[offset + next]
                    val slot = (mask or bit) * n + next
                    if (candidate < dp[slot]) {
                        dp[slot] = candidate
                        parent[slot] = last
                    }
                }
            }
        }

        var bestLast = 0
        var bestTotal = Double.POSITIVE_INFINITY
        val fullRow = fullMask * n
        for (last in 0 until n) {
            val tail = if (endIndex >= 0) cost[offset + last][endIndex] else 0.0
            val total = dp[fullRow + last] + tail
            if (total < bestTotal) {
                bestTotal = total
                bestLast = last
            }
        }

        val order = IntArray(n)
        var mask = fullMask
        var cur = bestLast
        for (idx in n - 1 downTo 0) {
            order[idx] = cur
            val prev = parent[mask * n + cur]
            mask = mask xor (1 shl cur)
            cur = prev
        }
        return order.toList()
    }

    private fun pathTotalCostArray(
        order: IntArray,
        offset: Int,
        hasStart: Boolean,
        endIndex: Int,
        cost: Array<DoubleArray>
    ): Double {
        if (order.isEmpty()) return 0.0
        var sum = if (hasStart) cost[0][offset + order[0]] else 0.0
        for (i in 0 until order.size - 1) {
            sum += cost[offset + order[i]][offset + order[i + 1]]
        }
        if (endIndex >= 0) {
            sum += cost[offset + order[order.size - 1]][endIndex]
        }
        return sum
    }

    /**
     * Zero-allocation primitive IntArray local search:
     * - Multi-start Nearest Neighbor (+ farthest-end seeds)
     * - Full asymmetric-aware 2-opt segment reversals
     * - Or-opt 1-node & 2-node contiguous block relocations (O(1) edge-delta evaluation)
     */
    private fun solveHeuristic2OptOrOpt(
        n: Int,
        offset: Int,
        hasStart: Boolean,
        endIndex: Int,
        cost: Array<DoubleArray>
    ): List<Int> {
        // Candidate start stops: if anchored to start, try nearest 3 initial picks; else up to 8 spread seeds
        val seeds = if (hasStart) {
            (0 until n).sortedBy { cost[0][offset + it] }.take(minOf(3, n))
        } else {
            val count = minOf(n, 8)
            (0 until count).map { (it * n) / count }.distinct()
        }

        var bestOrder = IntArray(n) { it }
        var bestCost = Double.POSITIVE_INFINITY
        val route = IntArray(n)
        val used = BooleanArray(n)

        for (firstStop in seeds) {
            used.fill(false)
            route[0] = firstStop
            used[firstStop] = true
            var curMatrixIdx = offset + firstStop

            for (step in 1 until n) {
                var bestNext = -1
                var bestEdge = Double.POSITIVE_INFINITY
                val row = cost[curMatrixIdx]
                for (cand in 0 until n) {
                    if (!used[cand]) {
                        val c = row[offset + cand]
                        if (c < bestEdge) {
                            bestEdge = c
                            bestNext = cand
                        }
                    }
                }
                route[step] = bestNext
                used[bestNext] = true
                curMatrixIdx = offset + bestNext
            }

            // Iterative 2-opt + Or-opt(1, 2) until local optimum
            var pass = 0
            var anyImproved = true
            while (anyImproved && pass < 24) {
                anyImproved = false
                pass++

                // 1. 2-opt segment reversal (exact evaluation supporting asymmetric road costs)
                var opt2Improved = true
                while (opt2Improved) {
                    opt2Improved = false
                    for (i in 0 until n - 1) {
                        for (j in i + 1 until n) {
                            // Compute delta between reversing route[i..j] and keeping route[i..j]
                            val prevNode = if (i > 0) offset + route[i - 1] else if (hasStart) 0 else -1
                            val nextNode = if (j < n - 1) offset + route[j + 1] else endIndex

                            var oldCost = 0.0
                            var newCost = 0.0
                            if (prevNode >= 0) {
                                oldCost += cost[prevNode][offset + route[i]]
                                newCost += cost[prevNode][offset + route[j]]
                            }
                            for (k in i until j) {
                                val a = offset + route[k]
                                val b = offset + route[k + 1]
                                oldCost += cost[a][b]
                                newCost += cost[b][a]
                            }
                            if (nextNode >= 0) {
                                oldCost += cost[offset + route[j]][nextNode]
                                newCost += cost[offset + route[i]][nextNode]
                            }

                            if (newCost + 1e-6 < oldCost) {
                                var l = i
                                var r = j
                                while (l < r) {
                                    val tmp = route[l]
                                    route[l] = route[r]
                                    route[r] = tmp
                                    l++
                                    r--
                                }
                                opt2Improved = true
                                anyImproved = true
                            }
                        }
                    }
                }

                // 2. Or-opt: relocate block of length 1 or 2 nodes in O(1) edge-delta time
                for (blockLen in 1..2) {
                    if (n <= blockLen + 1) continue
                    var orOptImproved = true
                    while (orOptImproved) {
                        orOptImproved = false
                        var i = 0
                        while (i <= n - blockLen) {
                            val blockStart = offset + route[i]
                            val blockEnd = offset + route[i + blockLen - 1]
                            val prevNode = if (i > 0) offset + route[i - 1] else if (hasStart) 0 else -1
                            val nextNode = if (i + blockLen < n) offset + route[i + blockLen] else endIndex

                            val removeOut =
                                (if (prevNode >= 0) cost[prevNode][blockStart] else 0.0) +
                                    (if (nextNode >= 0) cost[blockEnd][nextNode] else 0.0)
                            val bridgeIn =
                                if (prevNode >= 0 && nextNode >= 0) cost[prevNode][nextNode] else 0.0
                            val removalDelta = bridgeIn - removeOut

                            var bestInsertGap = -1
                            var bestTotalDelta = -1e-6

                            // Evaluate inserting block before element at gap `g` (in original index coords, excluding i..i+blockLen)
                            for (g in 0..n) {
                                if (g in i..(i + blockLen)) continue
                                val insPrev = when {
                                    g == 0 -> if (hasStart) 0 else -1
                                    g == i + blockLen -> prevNode // handled by exclusion anyway
                                    else -> offset + route[g - 1]
                                }
                                val insNext = if (g < n) offset + route[g] else endIndex

                                val cutOld = if (insPrev >= 0 && insNext >= 0) cost[insPrev][insNext] else 0.0
                                val addNew =
                                    (if (insPrev >= 0) cost[insPrev][blockStart] else 0.0) +
                                        (if (insNext >= 0) cost[blockEnd][insNext] else 0.0)
                                val delta = removalDelta + (addNew - cutOld)
                                if (delta < bestTotalDelta) {
                                    bestTotalDelta = delta
                                    bestInsertGap = g
                                }
                            }

                            if (bestInsertGap >= 0) {
                                val b0 = route[i]
                                val b1 = if (blockLen == 2) route[i + 1] else -1
                                if (bestInsertGap < i) {
                                    // Shift [bestInsertGap .. i-1] right by blockLen
                                    for (k in i - 1 downTo bestInsertGap) {
                                        route[k + blockLen] = route[k]
                                    }
                                    route[bestInsertGap] = b0
                                    if (blockLen == 2) route[bestInsertGap + 1] = b1
                                } else {
                                    // bestInsertGap > i + blockLen
                                    val shiftCount = bestInsertGap - (i + blockLen)
                                    for (k in 0 until shiftCount) {
                                        route[i + k] = route[i + blockLen + k]
                                    }
                                    val target = bestInsertGap - blockLen
                                    route[target] = b0
                                    if (blockLen == 2) route[target + 1] = b1
                                }
                                orOptImproved = true
                                anyImproved = true
                                // Restart from index 0 after mutation
                                i = 0
                                continue
                            }
                            i++
                        }
                    }
                }
            }

            val finalCost = pathTotalCostArray(route, offset, hasStart, endIndex, cost)
            if (finalCost < bestCost) {
                bestCost = finalCost
                bestOrder = route.copyOf()
            }
        }

        return bestOrder.toList()
    }

    fun buildOfflineRoutePolyline(
        waypoints: List<Pair<Double, Double>>,
        icyRoads: List<IcyRoadEntity>,
        context: Context? = null
    ): List<Pair<Double, Double>> {
        if (waypoints.size < 2) return waypoints
        val activeIcy = icyRoads.filter { it.isActive && hasResolvableGeometry(it) }
        // Check if exact sequence + active icy state was previously cached from OSRM
        getCachedOsrmRoute(context, waypoints, activeIcy)?.let { cached ->
            if (cached.polyline.size >= 2) return cached.polyline
        }

        val result = mutableListOf<Pair<Double, Double>>()
        result.add(waypoints.first())

        for (i in 0 until waypoints.size - 1) {
            val p1 = waypoints[i]
            val p2 = waypoints[i + 1]
            val conflicting = activeIcy.firstOrNull { road ->
                segmentConflictsWithIcyRoad(p1.first, p1.second, p2.first, p2.second, road, proximityKm = 0.16)
            }
            if (conflicting != null) {
                val detour = computeDetourAroundBlockedRoad(p1, p2, conflicting)
                if (detour != null) {
                    result.add(detour)
                }
            }
            result.add(p2)
        }
        return result
    }

    /**
     * Evaluates detours past BOTH ends of a blocked segment or around a painted BRUSH territory
     * perimeter, returning the shortest non-conflicting detour waypoint.
     */
    private fun computeDetourAroundBlockedRoad(
        p1: Pair<Double, Double>,
        p2: Pair<Double, Double>,
        road: IcyRoadEntity
    ): Pair<Double, Double>? {
        val brushStrokes = if (road.zoneType == "BRUSH" || road.zonePointsJson.isNotBlank()) {
            decodeBrushStrokes(road.zonePointsJson)
        } else emptyList()

        if (brushStrokes.isNotEmpty()) {
            val allPts = brushStrokes.flatten()
            if (allPts.isEmpty()) return null
            val minLat = allPts.minOf { it.first }
            val maxLat = allPts.maxOf { it.first }
            val minLng = allPts.minOf { it.second }
            val maxLng = allPts.maxOf { it.second }
            val cLat = (minLat + maxLat) / 2.0
            val cLng = (minLng + maxLng) / 2.0
            val cosLat = cos(Math.toRadians(cLat)).coerceAtLeast(0.2)
            val radiusKm = brushRadiusKm(road)
            val clearanceKm = radiusKm + 0.18
            val dLat = clearanceKm / 111.32
            val dLng = clearanceKm / (111.32 * cosLat)

            val outerN = (maxLat + dLat) to cLng
            val outerS = (minLat - dLat) to cLng
            val outerE = cLat to (maxLng + dLng)
            val outerW = cLat to (minLng - dLng)
            val outerNE = (maxLat + dLat) to (maxLng + dLng)
            val outerNW = (maxLat + dLat) to (minLng - dLng)
            val outerSE = (minLat - dLat) to (maxLng + dLng)
            val outerSW = (minLat - dLat) to (minLng - dLng)

            val segDLat = p2.first - p1.first
            val segDLng = p2.second - p1.second
            val segMag = hypot(segDLat, segDLng).coerceAtLeast(1e-5)
            val perpOffset = ((maxOf(maxLat - minLat, maxLng - minLng) / 2.0) + maxOf(dLat, dLng))
            val midLat = (p1.first + p2.first) / 2.0
            val midLng = (p1.second + p2.second) / 2.0
            val perp1 = (midLat - (segDLng / segMag) * perpOffset) to (midLng + (segDLat / segMag) * perpOffset)
            val perp2 = (midLat + (segDLng / segMag) * perpOffset) to (midLng - (segDLat / segMag) * perpOffset)

            val candidates = listOf(outerN, outerS, outerE, outerW, outerNE, outerNW, outerSE, outerSW, perp1, perp2)
            var bestCand: Pair<Double, Double>? = null
            var bestScore = Double.POSITIVE_INFINITY
            val checkRadiusKm = (radiusKm * 0.92).coerceAtLeast(0.03)
            for (cand in candidates) {
                val leg1Bad = segmentConflictsWithIcyRoad(p1.first, p1.second, cand.first, cand.second, road, proximityKm = checkRadiusKm)
                val leg2Bad = segmentConflictsWithIcyRoad(cand.first, cand.second, p2.first, p2.second, road, proximityKm = checkRadiusKm)
                val totalLen = manhattanRoadKm(p1.first, p1.second, cand.first, cand.second) +
                    manhattanRoadKm(cand.first, cand.second, p2.first, p2.second)
                val score = totalLen + (if (leg1Bad || leg2Bad) 50.0 else 0.0)
                if (score < bestScore) {
                    bestScore = score
                    bestCand = cand
                }
            }
            return bestCand
        }

        val aLat = road.latA ?: return null
        val aLng = road.lngA ?: return null
        val bLat = road.latB ?: return null
        val bLng = road.lngB ?: return null

        val dLat = aLat - bLat
        val dLng = aLng - bLng
        val mag = hypot(dLat, dLng).coerceAtLeast(1e-5)
        val step = 0.0024 // ~260m clearance past blocked endpoint

        val candA = (aLat + (dLat / mag) * step) to (aLng + (dLng / mag) * step)
        val candB = (bLat - (dLat / mag) * step) to (bLng - (dLng / mag) * step)

        val candidates = listOf(candA, candB)
        var bestCand: Pair<Double, Double>? = null
        var bestScore = Double.POSITIVE_INFINITY

        for (cand in candidates) {
            val leg1Bad = segmentsIntersect(p1.first, p1.second, cand.first, cand.second, aLat, aLng, bLat, bLng)
            val leg2Bad = segmentsIntersect(cand.first, cand.second, p2.first, p2.second, aLat, aLng, bLat, bLng)
            val totalLen = manhattanRoadKm(p1.first, p1.second, cand.first, cand.second) +
                manhattanRoadKm(cand.first, cand.second, p2.first, p2.second)
            val score = totalLen + (if (leg1Bad || leg2Bad) 50.0 else 0.0)
            if (score < bestScore) {
                bestScore = score
                bestCand = cand
            }
        }
        return bestCand
    }

    private fun tableCacheKey(points: List<Pair<Double, Double>>): String =
        points.joinToString(";") { (lat, lng) ->
            String.format(Locale.US, "%.4f,%.4f", lat, lng)
        }

    suspend fun fetchOsrmTable(points: List<Pair<Double, Double>>): OsrmMatrix? {
        if (points.size < 2 || points.size > 60) return null
        val key = tableCacheKey(points)
        tableMemCache.get(key)?.let { return it }

        return withContext(Dispatchers.IO) {
            try {
                val coordsStr = points.joinToString(";") { (lat, lng) ->
                    String.format(Locale.US, "%.6f,%.6f", lng, lat)
                }
                val url = "https://router.project-osrm.org/table/v1/driving/$coordsStr?annotations=duration,distance"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "WayStone39/1.0 (waystone39mailbox@gmail.com)")
                    .build()
                AppNetwork.routingClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val body = resp.body?.string() ?: return@withContext null
                    val json = JSONObject(body)
                    if (json.optString("code") != "Ok") return@withContext null
                    val durArr = json.optJSONArray("durations") ?: return@withContext null
                    val distArr = json.optJSONArray("distances") ?: return@withContext null
                    val n = points.size
                    val durations = Array(n) { DoubleArray(n) }
                    val distances = Array(n) { DoubleArray(n) }
                    for (i in 0 until n) {
                        val dRow = durArr.optJSONArray(i) ?: return@withContext null
                        val sRow = distArr.optJSONArray(i) ?: return@withContext null
                        for (j in 0 until n) {
                            val dur = if (dRow.isNull(j)) Double.NaN else dRow.optDouble(j)
                            val dst = if (sRow.isNull(j)) Double.NaN else sRow.optDouble(j)
                            if (dur.isNaN() || dst.isNaN()) {
                                val fallbackKm = manhattanRoadKm(
                                    points[i].first, points[i].second,
                                    points[j].first, points[j].second
                                )
                                durations[i][j] = estimateHopMinutes(fallbackKm) * 60.0
                                distances[i][j] = fallbackKm * 1000.0
                            } else {
                                durations[i][j] = dur
                                distances[i][j] = dst
                            }
                        }
                    }
                    OsrmMatrix(durations, distances).also { tableMemCache.put(key, it) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(ROUTING_TAG, "OSRM table fetch failed, will use fallback", e)
                null
            }
        }
    }

    suspend fun fetchOsrmRoutePolyline(
        waypoints: List<Pair<Double, Double>>,
        icyRoads: List<IcyRoadEntity>,
        context: Context? = null
    ): OsrmRouteResult? {
        if (waypoints.size < 2) return null
        val activeIcy = icyRoads.filter { it.isActive && hasResolvableGeometry(it) }

        // Cache hit: zero network bandwidth & instant response!
        getCachedOsrmRoute(context, waypoints, activeIcy)?.let { cached ->
            if (cached.polyline.size >= 2) return cached
        }

        return withContext(Dispatchers.IO) {
            try {
                val combinedPolyline = mutableListOf<Pair<Double, Double>>()
                var totalDurSec = 0.0
                var totalDistM = 0.0

                // Query alternatives ONLY when active icy roads exist so normal routes transfer ~75% less data
                val requestAlternatives = activeIcy.isNotEmpty()

                fun queryOsrmChunk(chunk: List<Pair<Double, Double>>, askAlts: Boolean): Triple<List<Pair<Double, Double>>, Double, Double>? {
                    val coordsStr = chunk.joinToString(";") { (lat, lng) ->
                        String.format(Locale.US, "%.6f,%.6f", lng, lat)
                    }
                    // overview=simplified + geometries=polyline cuts JSON payload size by ~6x vs overview=full&geometries=geojson
                    val url = "https://router.project-osrm.org/route/v1/driving/$coordsStr?overview=simplified&geometries=polyline&alternatives=$askAlts"
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "WayStone39/1.0 (waystone39mailbox@gmail.com)")
                        .build()

                    return AppNetwork.routingClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val body = resp.body?.string() ?: return@use null
                        val json = JSONObject(body)
                        if (json.optString("code") != "Ok") return@use null
                        val routesArr = json.optJSONArray("routes") ?: return@use null
                        if (routesArr.length() == 0) return@use null

                        var bestPoly: List<Pair<Double, Double>>? = null
                        var bestScore = Double.POSITIVE_INFINITY
                        var bestDur = 0.0
                        var bestDist = 0.0

                        for (rIdx in 0 until routesArr.length()) {
                            val rObj = routesArr.optJSONObject(rIdx) ?: continue
                            val dur = rObj.optDouble("duration", 0.0)
                            val dist = rObj.optDouble("distance", 0.0)
                            val encodedGeom = rObj.optString("geometry", "")
                            val pts = decodePolyline5(encodedGeom)
                            if (pts.size < 2) continue
                            val conflicts = countPolylineIcyConflicts(pts, activeIcy)
                            val score = (dur / 60.0) + conflicts * 120.0
                            if (score < bestScore) {
                                bestScore = score
                                bestPoly = pts
                                bestDur = dur
                                bestDist = dist
                            }
                        }
                        bestPoly?.let { Triple(it, bestDur, bestDist) }
                    }
                }

                // Chunk waypoints into overlapping legs of max 25 coords to stay well within URL limits
                var startIdx = 0
                while (startIdx < waypoints.size - 1) {
                    val endIdx = minOf(startIdx + 24, waypoints.size - 1)
                    val chunk = waypoints.subList(startIdx, endIdx + 1)

                    var chunkResult = queryOsrmChunk(chunk, requestAlternatives) ?: return@withContext null

                    // If an active icy road still intersects the best OSRM route, attempt detour via clear waypoint(s)
                    if (activeIcy.isNotEmpty() && countPolylineIcyConflicts(chunkResult.first, activeIcy) > 0 && chunk.size <= 16) {
                        val detouredChunk = buildDetouredWaypointsForOsrm(chunk, activeIcy)
                        if (detouredChunk.size > chunk.size && detouredChunk.size <= 25) {
                            val altResult = queryOsrmChunk(detouredChunk, askAlts = false)
                            if (altResult != null &&
                                countPolylineIcyConflicts(altResult.first, activeIcy) < countPolylineIcyConflicts(chunkResult.first, activeIcy)
                            ) {
                                chunkResult = altResult
                            }
                        }
                    }

                    val (pts, dur, dist) = chunkResult
                    if (combinedPolyline.isEmpty()) {
                        combinedPolyline.addAll(pts)
                    } else {
                        combinedPolyline.addAll(pts.drop(1))
                    }
                    totalDurSec += dur
                    totalDistM += dist
                    startIdx = endIdx
                }

                if (combinedPolyline.size < 2) return@withContext null
                val result = OsrmRouteResult(
                    polyline = downsampleIfTooDense(combinedPolyline, maxPoints = 400),
                    durationMinutes = (totalDurSec / 60.0).toInt().coerceAtLeast(1),
                    distanceKm = totalDistM / 1000.0
                )
                cacheOsrmRoute(context, waypoints, activeIcy, result)
                result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(ROUTING_TAG, "OSRM route fetch failed", e)
                null
            }
        }
    }

    private fun buildDetouredWaypointsForOsrm(
        chunk: List<Pair<Double, Double>>,
        activeIcy: List<IcyRoadEntity>
    ): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>(chunk.size + 4)
        out.add(chunk.first())
        for (i in 0 until chunk.size - 1) {
            val p1 = chunk[i]
            val p2 = chunk[i + 1]
            val conflicting = activeIcy.firstOrNull { road ->
                segmentConflictsWithIcyRoad(p1.first, p1.second, p2.first, p2.second, road, proximityKm = 0.16)
            }
            if (conflicting != null) {
                computeDetourAroundBlockedRoad(p1, p2, conflicting)?.let { out.add(it) }
            }
            out.add(p2)
        }
        return out
    }

    private fun countPolylineIcyConflicts(
        polyline: List<Pair<Double, Double>>,
        icyRoads: List<IcyRoadEntity>
    ): Int {
        if (icyRoads.isEmpty() || polyline.size < 2) return 0
        var count = 0
        val step = (polyline.size / 150).coerceAtLeast(1)
        for (road in icyRoads) {
            var hit = false
            var i = 0
            while (i < polyline.size - 1) {
                val nextIdx = minOf(i + step, polyline.size - 1)
                if (segmentConflictsWithIcyRoad(
                        polyline[i].first, polyline[i].second,
                        polyline[nextIdx].first, polyline[nextIdx].second,
                        road,
                        proximityKm = 0.08
                    )
                ) {
                    hit = true
                    break
                }
                i += step
            }
            if (hit) count++
        }
        return count
    }

    private fun downsampleIfTooDense(
        points: List<Pair<Double, Double>>,
        maxPoints: Int
    ): List<Pair<Double, Double>> {
        if (points.size <= maxPoints) return points
        val result = ArrayList<Pair<Double, Double>>(maxPoints)
        val step = (points.size - 1).toDouble() / (maxPoints - 1)
        for (i in 0 until maxPoints - 1) {
            result.add(points[(i * step).toInt()])
        }
        result.add(points.last())
        return result
    }

    private fun routeCacheKey(
        waypoints: List<Pair<Double, Double>>,
        activeIcy: List<IcyRoadEntity> = emptyList()
    ): String {
        val wpStr = waypoints.joinToString(";") { (lat, lng) ->
            String.format(Locale.US, "%.4f,%.4f", lat, lng)
        }
        val icyStr = activeIcy
            .filter { it.isActive && hasResolvableGeometry(it) }
            .sortedBy { it.id }
            .joinToString("|") {
                if (it.zoneType == "BRUSH" || it.zonePointsJson.isNotBlank()) {
                    "B:${it.brushRadiusMeters.toInt()}:${it.zonePointsJson.hashCode()}"
                } else {
                    String.format(Locale.US, "S:%.3f,%.3f-%.3f,%.3f", it.latA, it.lngA, it.latB, it.lngB)
                }
            }
        val raw = if (icyStr.isEmpty()) wpStr else "$wpStr#$icyStr"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun cacheOsrmRoute(
        context: Context?,
        waypoints: List<Pair<Double, Double>>,
        activeIcy: List<IcyRoadEntity>,
        result: OsrmRouteResult
    ) {
        val key = routeCacheKey(waypoints, activeIcy)
        routeMemCache.put(key, result)
        if (context == null) return
        try {
            val dir = File(context.cacheDir, "osrm_routes").apply { mkdirs() }
            val existingFiles = dir.listFiles()
            if (existingFiles != null && existingFiles.size > 32) {
                existingFiles.sortedBy { it.lastModified() }
                    .take(existingFiles.size - 24)
                    .forEach { it.delete() }
            }
            val file = File(dir, "$key.json")
            val obj = JSONObject().apply {
                put("durationMinutes", result.durationMinutes)
                put("distanceKm", result.distanceKm)
                put("polyline", JSONArray(encodeRoutePolyline(result.polyline)))
            }
            file.writeText(obj.toString())
        } catch (_: Exception) {
        }
    }

    private fun getCachedOsrmRoute(
        context: Context?,
        waypoints: List<Pair<Double, Double>>,
        activeIcy: List<IcyRoadEntity> = emptyList()
    ): OsrmRouteResult? {
        val key = routeCacheKey(waypoints, activeIcy)
        routeMemCache.get(key)?.let { return it }
        if (context == null) return null
        return try {
            val file = File(context.cacheDir, "osrm_routes/$key.json")
            if (!file.exists()) return null
            val obj = JSONObject(file.readText())
            val poly = decodeRoutePolyline(obj.optJSONArray("polyline")?.toString().orEmpty())
            if (poly.size < 2) return null
            OsrmRouteResult(
                polyline = poly,
                durationMinutes = obj.optInt("durationMinutes", 0),
                distanceKm = obj.optDouble("distanceKm", 0.0)
            ).also { routeMemCache.put(key, it) }
        } catch (_: Exception) {
            null
        }
    }

    internal fun formatNominatimCandidate(item: JSONObject): AddressLookupCandidate? {
        val lat = item.optString("lat").toDoubleOrNull() ?: return null
        val lng = item.optString("lon").toDoubleOrNull() ?: return null
        val addrObj = item.optJSONObject("address")
        val formatted = if (addrObj != null) {
            val road = listOf("road", "pedestrian", "footway", "residential", "living_street", "path", "street", "square", "neighbourhood")
                .firstNotNullOfOrNull { key -> addrObj.optString(key).trim().takeIf { it.isNotBlank() } }
                .orEmpty()
            val houseNumber = addrObj.optString("house_number").trim()
            val postcode = addrObj.optString("postcode").trim()
            val city = listOf("city", "town", "village", "municipality", "hamlet")
                .firstNotNullOfOrNull { key -> addrObj.optString(key).trim().takeIf { it.isNotBlank() } }
                .orEmpty()
            val streetPart = when {
                road.isNotBlank() && houseNumber.isNotBlank() -> "$road $houseNumber"
                road.isNotBlank() -> road
                else -> ""
            }
            val cityPart = listOf(postcode, city).filter { it.isNotBlank() }.joinToString(" ")
            listOf(streetPart, cityPart).filter { it.isNotBlank() }.joinToString(", ")
        } else ""

        val display = formatted.ifBlank {
            item.optString("display_name")
                .split(',')
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.equals("Italia", ignoreCase = true) && !it.equals("Italy", ignoreCase = true) }
                .take(3)
                .joinToString(", ")
        }
        if (display.isBlank()) return null
        return AddressLookupCandidate(
            displayAddress = display,
            latitude = lat,
            longitude = lng,
            sourceLabel = "OpenStreetMap"
        )
    }

    internal fun formatPhotonCandidate(feature: JSONObject): AddressLookupCandidate? {
        val geom = feature.optJSONObject("geometry") ?: return null
        val coords = geom.optJSONArray("coordinates") ?: return null
        if (coords.length() < 2) return null
        val lng = coords.optDouble(0, Double.NaN)
        val lat = coords.optDouble(1, Double.NaN)
        if (!lat.isFinite() || !lng.isFinite()) return null

        val props = feature.optJSONObject("properties") ?: return null
        val countryCode = props.optString("countrycode", "").trim()
        if (countryCode.isNotBlank() && !countryCode.equals("IT", ignoreCase = true) && !isPlausibleItalyCoordinate(lat, lng)) {
            return null
        }
        val street = props.optString("street").trim().ifBlank { props.optString("name").trim() }
        val houseNumber = props.optString("housenumber").trim()
        val postcode = props.optString("postcode").trim()
        val city = listOf("city", "town", "village", "locality", "county")
            .firstNotNullOfOrNull { k -> props.optString(k).trim().takeIf { it.isNotBlank() } }
            .orEmpty()

        val streetPart = when {
            street.isNotBlank() && houseNumber.isNotBlank() -> "$street $houseNumber"
            street.isNotBlank() -> street
            else -> ""
        }
        val cityPart = listOf(postcode, city).filter { it.isNotBlank() }.joinToString(" ")
        val display = listOf(streetPart, cityPart).filter { it.isNotBlank() }.joinToString(", ")
            .ifBlank { props.optString("name").trim() }
        if (display.isBlank()) return null

        return AddressLookupCandidate(
            displayAddress = display,
            latitude = lat,
            longitude = lng,
            sourceLabel = "Photon OSM"
        )
    }

    suspend fun searchPhotonCandidates(
        address: String,
        nearLat: Double? = null,
        nearLng: Double? = null,
        limit: Int = 5
    ): List<AddressLookupCandidate> {
        val queries = buildItalianGeocodeQueries(address).take(3)
        if (queries.isEmpty()) return emptyList()
        val safeLimit = limit.coerceIn(1, 8)
        val biasParams = if (nearLat != null && nearLng != null) {
            String.format(Locale.US, "&lat=%.4f&lon=%.4f", nearLat, nearLng)
        } else ""

        return withContext(Dispatchers.IO) {
            for (q in queries) {
                try {
                    val encoded = URLEncoder.encode(q, "UTF-8")
                    val url = "https://photon.komoot.io/api/?q=$encoded&limit=$safeLimit&lang=it$biasParams"
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "WayStone39/1.4 (waystone39mailbox@gmail.com)")
                        .build()
                    val hits = AppNetwork.routingClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use emptyList()
                        val body = resp.body?.string() ?: return@use emptyList()
                        val features = JSONObject(body).optJSONArray("features") ?: return@use emptyList()
                        buildList {
                            for (i in 0 until features.length()) {
                                val obj = features.optJSONObject(i) ?: continue
                                formatPhotonCandidate(obj)?.let { add(it) }
                            }
                        }
                    }
                    if (hits.isNotEmpty()) return@withContext hits
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(ROUTING_TAG, "Photon search failed for $q", e)
                }
            }
            emptyList()
        }
    }

    suspend fun searchNominatimCandidates(
        address: String,
        nearLat: Double? = null,
        nearLng: Double? = null,
        limit: Int = 5
    ): List<AddressLookupCandidate> {
        val queries = buildItalianGeocodeQueries(address).take(3)
        if (queries.isEmpty()) return emptyList()

        val viewboxParam = if (nearLat != null && nearLng != null) {
            val dLat = 0.65
            val dLng = 0.85
            String.format(
                Locale.US,
                "&viewbox=%.4f,%.4f,%.4f,%.4f&bounded=0",
                nearLng - dLng,
                nearLat + dLat,
                nearLng + dLng,
                nearLat - dLat
            )
        } else ""

        val safeLimit = limit.coerceIn(1, 8)
        return withContext(Dispatchers.IO) {
            for (q in queries) {
                try {
                    val encoded = URLEncoder.encode(q, "UTF-8")
                    val url = "https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1&limit=$safeLimit&countrycodes=it$viewboxParam&q=$encoded"
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "WayStone39/1.4 (waystone39mailbox@gmail.com)")
                        .build()
                    val hits = nominatimMutex.withLock {
                        val now = System.currentTimeMillis()
                        val waitMs = 900L - (now - lastNominatimRequestMs)
                        if (waitMs > 0L) delay(waitMs)
                        lastNominatimRequestMs = System.currentTimeMillis()
                        AppNetwork.routingClient.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@use emptyList()
                            val body = resp.body?.string() ?: return@use emptyList()
                            val arr = JSONArray(body)
                            buildList {
                                for (i in 0 until arr.length()) {
                                    val obj = arr.optJSONObject(i) ?: continue
                                    formatNominatimCandidate(obj)?.let { add(it) }
                                }
                            }
                        }
                    }
                    if (hits.isNotEmpty()) return@withContext hits
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(ROUTING_TAG, "Nominatim search failed for $q", e)
                }
            }
            emptyList()
        }
    }

    suspend fun geocodeWithNominatim(
        address: String,
        nearLat: Double? = null,
        nearLng: Double? = null
    ): Pair<Double, Double>? {
        return searchNominatimCandidates(address, nearLat, nearLng, limit = 1)
            .firstOrNull()
            ?.let { it.latitude to it.longitude }
    }
}
