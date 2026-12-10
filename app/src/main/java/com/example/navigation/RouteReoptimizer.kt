package com.example.navigation

import android.content.Context
import com.example.ai.RoadRoutingEngine
import com.example.data.local.AddressNormalizer
import com.example.ai.RouteOptimizationResult
import com.example.ai.WayStoneAiService
import com.example.data.local.CourierRouteEntity
import com.example.data.local.DeliveryStopEntity
import com.example.data.local.WayStoneRepository
import org.json.JSONArray
import org.json.JSONObject

sealed interface RouteReoptimizeOutcome {
    data class Success(
        val updatedRoute: CourierRouteEntity,
        val updatedPendingStops: List<DeliveryStopEntity>,
        val nextTargetStop: DeliveryStopEntity?,
        val result: RouteOptimizationResult
    ) : RouteReoptimizeOutcome

    data class NoStops(val reason: String) : RouteReoptimizeOutcome
}

/**
 * Shared route optimization & mid-route re-optimization helper invoked both from
 * [com.example.ui.WayStoneViewModel] (Giro tab) and [com.example.overlay.FloatingNavOverlayService]
 * (floating overlay widget over Google Maps).
 */
object RouteReoptimizer {

    suspend fun optimizeOrReoptimize(
        context: Context,
        repository: WayStoneRepository,
        aiService: WayStoneAiService,
        route: CourierRouteEntity,
        isOnline: Boolean,
        personalApiKey: String,
        userLat: Double?,
        userLng: Double?,
        fromCurrentPosition: Boolean,
        activeStopFallback: DeliveryStopEntity? = null
    ): RouteReoptimizeOutcome {
        val rawStops = repository.getStopsForRouteOnce(route.id)
        if (rawStops.isEmpty()) {
            return RouteReoptimizeOutcome.NoStops("Aggiungi almeno una fermata prima di ottimizzare.")
        }

        val pendingStops = rawStops.filter { !it.isDelivered }
        val deliveredStops = rawStops.filter { it.isDelivered }
        if (pendingStops.isEmpty()) {
            return RouteReoptimizeOutcome.NoStops(
                "Tutte le fermate risultano consegnate: riattiva una fermata per ricalcolare."
            )
        }

        val icyRoads = repository.getActiveIcyRoadsOnce()

        // Prioritize learned/imported local coordinates before invoking geocoder/routing
        val enrichedPending = pendingStops.map { s ->
            if (s.mapsSourceTitle == "MANUAL_PIN" || AddressNormalizer.isPlaceholderAddress(s.address)) {
                s
            } else {
                val learned = repository.findLearnedCoordinate(s.address, incrementUsage = false)
                if (learned != null) {
                    val needsApply = !s.isAddressFound ||
                        s.latitude == null ||
                        s.longitude == null ||
                        kotlin.math.abs(s.latitude - learned.latitude) > 1e-5 ||
                        kotlin.math.abs(s.longitude - learned.longitude) > 1e-5
                    if (needsApply) {
                        repository.findLearnedCoordinate(s.address, incrementUsage = true)
                        s.copy(
                            latitude = learned.latitude,
                            longitude = learned.longitude,
                            isAddressFound = true,
                            mapsSourceTitle = "LEARNED"
                        )
                    } else {
                        s
                    }
                } else {
                    s
                }
            }
        }
        val enrichedById = enrichedPending.associateBy { it.id }

        val effectiveStartAddress: String
        val effectiveStartLat: Double?
        val effectiveStartLng: Double?
        if (fromCurrentPosition) {
            val anchorLat = userLat
                ?: activeStopFallback?.latitude
                ?: route.startLat
            val anchorLng = userLng
                ?: activeStopFallback?.longitude
                ?: route.startLng
            effectiveStartLat = anchorLat
            effectiveStartLng = anchorLng
            effectiveStartAddress = if (anchorLat == null || anchorLng == null) {
                route.startAddress
            } else {
                ""
            }
        } else {
            effectiveStartAddress = route.startAddress
            effectiveStartLat = route.startLat
            effectiveStartLng = route.startLng
        }

        val result = aiService.optimizeRoute(
            context = context,
            startAddress = effectiveStartAddress,
            startLat = effectiveStartLat,
            startLng = effectiveStartLng,
            endAddress = route.endAddress,
            endLat = route.endLat,
            endLng = route.endLng,
            stops = enrichedPending,
            icyRoads = icyRoads,
            isOnline = isOnline,
            userLat = userLat,
            userLng = userLng,
            personalApiKey = personalApiKey
        )

        val byId = result.orderedStops.associateBy { it.stopId }
        val updatedPending = pendingStops.map { orig ->
            val base = enrichedById[orig.id] ?: orig
            val out = byId[orig.id]
            if (out != null) {
                base.copy(
                    orderIndex = out.orderIndex,
                    latitude = out.latitude,
                    longitude = out.longitude,
                    isAddressFound = out.isAddressFound,
                    iceWarning = out.iceWarning,
                    address = out.normalizedAddress ?: base.address,
                    needsAiRecheck = base.needsAiRecheck || !out.isAddressFound
                )
            } else {
                base
            }
        }

        val baseDeliveredOrder = updatedPending.size
        val preservedDelivered = deliveredStops.mapIndexed { idx, stop ->
            stop.copy(orderIndex = baseDeliveredOrder + idx)
        }
        repository.updateStops(updatedPending + preservedDelivered)

        val sourcesArr = JSONArray()
        result.mapsSources.forEach { src ->
            sourcesArr.put(
                JSONObject().apply {
                    put("title", src.title)
                    put("uri", src.uri)
                    put("placeId", src.placeId)
                }
            )
        }

        val updatedRoute = route.copy(
            startLat = result.startLat,
            startLng = result.startLng,
            endLat = result.endLat,
            endLng = result.endLng,
            estimatedDriveMinutes = result.estimatedDriveMinutes,
            optimizationSummary = result.summary,
            mapsSourcesJson = sourcesArr.toString(),
            routePolylineJson = RoadRoutingEngine.encodeRoutePolyline(result.routePolyline),
            lastOptimizedAt = System.currentTimeMillis()
        )
        repository.updateRoute(updatedRoute)

        val sortedPending = WayStoneOverlayCoordinator.pendingStops(updatedPending)
        val nextTarget = sortedPending.firstOrNull { it.isAddressFound } ?: sortedPending.firstOrNull()

        return RouteReoptimizeOutcome.Success(
            updatedRoute = updatedRoute,
            updatedPendingStops = sortedPending,
            nextTargetStop = nextTarget,
            result = result
        )
    }
}
