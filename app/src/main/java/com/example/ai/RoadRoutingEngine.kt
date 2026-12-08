package com.example.ai

import android.content.Context
import android.util.Log
import android.util.LruCache
import com.example.data.local.DeliveryStopEntity
import com.example.data.local.IcyRoadEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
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

object RoadRoutingEngine {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val routeMemCache = LruCache<String, OsrmRouteResult>(32)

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
        return 0.55 * euclidean + 0.45 * (dxKm + dyKm) * 0.85
    }

    fun estimateHopMinutes(roadKm: Double): Double {
        if (roadKm <= 0.01) return 0.0
        val avgSpeedKmh = when {
            roadKm < 1.5 -> 24.0
            roadKm < 5.0 -> 36.0
            else -> 50.0
        }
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
        for (road in icyRoads.filter { it.isActive }) {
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
        val activeIcy = icyRoads.filter { it.isActive && it.latA != null && it.lngA != null && it.latB != null && it.lngB != null }
        for (i in 0 until n) {
            for (j in 0 until n) {
                if (i == j) continue
                val (lat1, lng1) = points[i]
                val (lat2, lng2) = points[j]
                val roadKm = manhattanRoadKm(lat1, lng1, lat2, lng2)
                val estMin = estimateHopMinutes(roadKm)
                val hasIcyConflict = activeIcy.any { road ->
                    segmentConflictsWithIcyRoad(lat1, lng1, lat2, lng2, road, proximityKm = 0.16)
                }
                val penalty = if (hasIcyConflict) 45.0 else 0.0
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
        val activeIcy = icyRoads.filter { it.isActive && it.latA != null && it.lngA != null && it.latB != null && it.lngB != null }
        for (i in 0 until n) {
            for (j in 0 until n) {
                if (i == j) continue
                val durMin = osrmMatrix.durationsSec[i][j] / 60.0
                val distKm = osrmMatrix.distancesMeters[i][j] / 1000.0
                val (lat1, lng1) = points[i]
                val (lat2, lng2) = points[j]
                val hasIcyConflict = activeIcy.any { road ->
                    segmentConflictsWithIcyRoad(lat1, lng1, lat2, lng2, road, proximityKm = 0.14)
                }
                val penalty = if (hasIcyConflict) 45.0 else 0.0
                matrix[i][j] = 0.65 * durMin + 0.35 * (distKm * 1.5) + penalty
            }
        }
        return matrix
    }

    /**
     * Solves optimal open/anchored path through all stop indices [stopOffset ..< stopOffset + stopCount].
     * Uses exact Held-Karp dynamic programming for <= 12 stops, and multi-start NN + 2-opt + Or-opt for > 12.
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

        if (stopCount <= 12) {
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

        for (mask in 1..fullMask) {
            for (last in 0 until n) {
                if ((mask and (1 shl last)) == 0) continue
                val curCost = dp[mask * n + last]
                if (!curCost.isFinite()) continue
                for (next in 0 until n) {
                    if ((mask and (1 shl next)) != 0) continue
                    val nextMask = mask or (1 shl next)
                    val candidate = curCost + cost[offset + last][offset + next]
                    val slot = nextMask * n + next
                    if (candidate < dp[slot]) {
                        dp[slot] = candidate
                        parent[slot] = last
                    }
                }
            }
        }

        var bestLast = 0
        var bestTotal = Double.POSITIVE_INFINITY
        for (last in 0 until n) {
            val tail = if (endIndex >= 0) cost[offset + last][endIndex] else 0.0
            val total = dp[fullMask * n + last] + tail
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

    private fun pathTotalCost(
        order: List<Int>,
        offset: Int,
        hasStart: Boolean,
        endIndex: Int,
        cost: Array<DoubleArray>
    ): Double {
        if (order.isEmpty()) return 0.0
        var sum = if (hasStart) cost[0][offset + order.first()] else 0.0
        for (i in 0 until order.size - 1) {
            sum += cost[offset + order[i]][offset + order[i + 1]]
        }
        if (endIndex >= 0) {
            sum += cost[offset + order.last()][endIndex]
        }
        return sum
    }

    private fun solveHeuristic2OptOrOpt(
        n: Int,
        offset: Int,
        hasStart: Boolean,
        endIndex: Int,
        cost: Array<DoubleArray>
    ): List<Int> {
        val seeds = if (hasStart) listOf(0) else (0 until minOf(n, 8)).toList()
        var bestOrder = (0 until n).toList()
        var bestCost = Double.POSITIVE_INFINITY

        for (seed in seeds) {
            val remaining = (0 until n).toMutableList()
            val route = mutableListOf<Int>()
            var currentNode = if (hasStart) 0 else {
                remaining.remove(seed)
                route.add(seed)
                offset + seed
            }
            while (remaining.isNotEmpty()) {
                val nextStop = remaining.minByOrNull { s -> cost[currentNode][offset + s] }!!
                remaining.remove(nextStop)
                route.add(nextStop)
                currentNode = offset + nextStop
            }

            // 2-opt local improvement
            var improved = true
            while (improved) {
                improved = false
                for (i in 0 until route.size - 1) {
                    for (j in i + 1 until route.size) {
                        val candidate = route.toMutableList()
                        var l = i
                        var r = j
                        while (l < r) {
                            val tmp = candidate[l]
                            candidate[l] = candidate[r]
                            candidate[r] = tmp
                            l++
                            r--
                        }
                        val curC = pathTotalCost(route, offset, hasStart, endIndex, cost)
                        val candC = pathTotalCost(candidate, offset, hasStart, endIndex, cost)
                        if (candC + 1e-6 < curC) {
                            route.clear()
                            route.addAll(candidate)
                            improved = true
                        }
                    }
                }
            }

            // Or-opt single-node relocation
            improved = true
            while (improved) {
                improved = false
                for (i in route.indices) {
                    val item = route[i]
                    val without = route.toMutableList().apply { removeAt(i) }
                    val baseCost = pathTotalCost(route, offset, hasStart, endIndex, cost)
                    for (pos in 0..without.size) {
                        if (pos == i) continue
                        val candidate = without.toMutableList().apply { add(pos, item) }
                        if (pathTotalCost(candidate, offset, hasStart, endIndex, cost) + 1e-6 < baseCost) {
                            route.clear()
                            route.addAll(candidate)
                            improved = true
                            break
                        }
                    }
                    if (improved) break
                }
            }

            val finalCost = pathTotalCost(route, offset, hasStart, endIndex, cost)
            if (finalCost < bestCost) {
                bestCost = finalCost
                bestOrder = route
            }
        }
        return bestOrder
    }

    fun buildOfflineRoutePolyline(
        waypoints: List<Pair<Double, Double>>,
        icyRoads: List<IcyRoadEntity>,
        context: Context? = null
    ): List<Pair<Double, Double>> {
        if (waypoints.size < 2) return waypoints
        // Check if exact sequence was previously cached from OSRM
        getCachedOsrmRoute(context, waypoints)?.let { cached ->
            if (cached.polyline.size >= 2) return cached.polyline
        }

        val activeIcy = icyRoads.filter {
            it.isActive && it.latA != null && it.lngA != null && it.latB != null && it.lngB != null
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

    private fun computeDetourAroundBlockedRoad(
        p1: Pair<Double, Double>,
        p2: Pair<Double, Double>,
        road: IcyRoadEntity
    ): Pair<Double, Double>? {
        val aLat = road.latA ?: return null
        val aLng = road.lngA ?: return null
        val bLat = road.latB ?: return null
        val bLng = road.lngB ?: return null

        val midP1P2Lat = (p1.first + p2.first) / 2.0
        val midP1P2Lng = (p1.second + p2.second) / 2.0
        val distA = haversineKm(midP1P2Lat, midP1P2Lng, aLat, aLng)
        val distB = haversineKm(midP1P2Lat, midP1P2Lng, bLat, bLng)
        // Detour outward past whichever endpoint of the blocked road is closer to the corridor
        val anchor = if (distA <= distB) (aLat to aLng) else (bLat to bLng)
        val other = if (distA <= distB) (bLat to bLng) else (aLat to aLng)
        val dLat = anchor.first - other.first
        val dLng = anchor.second - other.second
        val mag = hypot(dLat, dLng).coerceAtLeast(1e-5)
        // ~240m (~0.0022 deg) past the blocked endpoint
        val step = 0.0022
        return (anchor.first + (dLat / mag) * step) to (anchor.second + (dLng / mag) * step)
    }

    suspend fun fetchOsrmTable(points: List<Pair<Double, Double>>): OsrmMatrix? {
        if (points.size < 2 || points.size > 60) return null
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
                httpClient.newCall(req).execute().use { resp ->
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
                    OsrmMatrix(durations, distances)
                }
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
        val activeIcy = icyRoads.filter {
            it.isActive && it.latA != null && it.lngA != null && it.latB != null && it.lngB != null
        }

        return withContext(Dispatchers.IO) {
            try {
                val combinedPolyline = mutableListOf<Pair<Double, Double>>()
                var totalDurSec = 0.0
                var totalDistM = 0.0

                // Chunk waypoints into overlapping legs of max 25 coords to stay well within URL limits
                var startIdx = 0
                while (startIdx < waypoints.size - 1) {
                    val endIdx = minOf(startIdx + 24, waypoints.size - 1)
                    val chunk = waypoints.subList(startIdx, endIdx + 1)
                    val coordsStr = chunk.joinToString(";") { (lat, lng) ->
                        String.format(Locale.US, "%.6f,%.6f", lng, lat)
                    }
                    val url = "https://router.project-osrm.org/route/v1/driving/$coordsStr?overview=full&geometries=geojson&alternatives=true"
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "WayStone39/1.0 (waystone39mailbox@gmail.com)")
                        .build()

                    val chunkResult = httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val body = resp.body?.string() ?: return@use null
                        val json = JSONObject(body)
                        if (json.optString("code") != "Ok") return@use null
                        val routesArr = json.optJSONArray("routes") ?: return@use null
                        if (routesArr.length() == 0) return@use null

                        // Pick route that avoids active icy roads best while preserving speed
                        var bestPoly: List<Pair<Double, Double>>? = null
                        var bestScore = Double.POSITIVE_INFINITY
                        var bestDur = 0.0
                        var bestDist = 0.0

                        for (rIdx in 0 until routesArr.length()) {
                            val rObj = routesArr.optJSONObject(rIdx) ?: continue
                            val dur = rObj.optDouble("duration", 0.0)
                            val dist = rObj.optDouble("distance", 0.0)
                            val geom = rObj.optJSONObject("geometry") ?: continue
                            val coords = geom.optJSONArray("coordinates") ?: continue
                            val pts = buildList(coords.length()) {
                                for (c in 0 until coords.length()) {
                                    val pt = coords.optJSONArray(c) ?: continue
                                    if (pt.length() >= 2) {
                                        add(pt.getDouble(1) to pt.getDouble(0))
                                    }
                                }
                            }
                            if (pts.size < 2) continue
                            val conflicts = countPolylineIcyConflicts(pts, activeIcy)
                            val score = (dur / 60.0) + conflicts * 100.0
                            if (score < bestScore) {
                                bestScore = score
                                bestPoly = pts
                                bestDur = dur
                                bestDist = dist
                            }
                        }

                        if (bestPoly != null) {
                            Triple(bestPoly, bestDur, bestDist)
                        } else null
                    } ?: return@withContext null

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
                    polyline = downsampleIfTooDense(combinedPolyline, maxPoints = 420),
                    durationMinutes = (totalDurSec / 60.0).toInt().coerceAtLeast(1),
                    distanceKm = totalDistM / 1000.0
                )
                cacheOsrmRoute(context, waypoints, result)
                result
            } catch (e: Exception) {
                Log.w(ROUTING_TAG, "OSRM route fetch failed", e)
                null
            }
        }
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
        val result = mutableListOf<Pair<Double, Double>>()
        val step = (points.size - 1).toDouble() / (maxPoints - 1)
        for (i in 0 until maxPoints - 1) {
            result.add(points[(i * step).toInt()])
        }
        result.add(points.last())
        return result
    }

    private fun routeCacheKey(waypoints: List<Pair<Double, Double>>): String {
        val raw = waypoints.joinToString(";") { (lat, lng) ->
            String.format(Locale.US, "%.4f,%.4f", lat, lng)
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun cacheOsrmRoute(
        context: Context?,
        waypoints: List<Pair<Double, Double>>,
        result: OsrmRouteResult
    ) {
        val key = routeCacheKey(waypoints)
        routeMemCache.put(key, result)
        if (context == null) return
        try {
            val dir = File(context.cacheDir, "osrm_routes").apply { mkdirs() }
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
        waypoints: List<Pair<Double, Double>>
    ): OsrmRouteResult? {
        val key = routeCacheKey(waypoints)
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

    suspend fun geocodeWithNominatim(address: String): Pair<Double, Double>? {
        val trimmed = address.trim()
        if (trimmed.length < 3) return null
        return withContext(Dispatchers.IO) {
            try {
                val encoded = URLEncoder.encode(trimmed, "UTF-8")
                val url = "https://nominatim.openstreetmap.org/search?format=json&limit=1&q=$encoded"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "WayStone39/1.0 (waystone39mailbox@gmail.com)")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val body = resp.body?.string() ?: return@withContext null
                    val arr = JSONArray(body)
                    if (arr.length() == 0) return@withContext null
                    val first = arr.optJSONObject(0) ?: return@withContext null
                    val lat = first.optString("lat").toDoubleOrNull() ?: return@withContext null
                    val lng = first.optString("lon").toDoubleOrNull() ?: return@withContext null
                    lat to lng
                }
            } catch (e: Exception) {
                Log.w(ROUTING_TAG, "Nominatim geocode failed for $trimmed", e)
                null
            }
        }
    }
}
