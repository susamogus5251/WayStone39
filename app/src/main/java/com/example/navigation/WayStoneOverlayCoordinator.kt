package com.example.navigation

import com.example.data.local.DeliveryStopEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Coordinates active stop selection & Google Maps tandem navigation state
 * between [com.example.ui.WayStoneViewModel] and [com.example.overlay.FloatingNavOverlayService].
 */
object WayStoneOverlayCoordinator {

    private val _isTandemNavActive = MutableStateFlow(false)
    val isTandemNavActive: StateFlow<Boolean> = _isTandemNavActive.asStateFlow()

    private val _activeStopId = MutableStateFlow<Long?>(null)
    val activeStopId: StateFlow<Long?> = _activeStopId.asStateFlow()

    private val _isOverlayServiceRunning = MutableStateFlow(false)
    val isOverlayServiceRunning: StateFlow<Boolean> = _isOverlayServiceRunning.asStateFlow()

    fun startTandemNav(initialStopId: Long?) {
        _isTandemNavActive.value = true
        _activeStopId.value = initialStopId
    }

    fun setActiveStopId(stopId: Long?) {
        _activeStopId.value = stopId
    }

    fun stopTandemNav() {
        _isTandemNavActive.value = false
        _activeStopId.value = null
    }

    fun setOverlayServiceRunning(running: Boolean) {
        _isOverlayServiceRunning.value = running
    }

    fun sortStopsForNavigation(stops: List<DeliveryStopEntity>): List<DeliveryStopEntity> {
        return stops.sortedWith(
            compareBy<DeliveryStopEntity> { it.isAddressFound }
                .thenBy { it.isDelivered }
                .thenBy { it.orderIndex }
                .thenBy { it.id }
        )
    }

    fun pendingStops(stops: List<DeliveryStopEntity>): List<DeliveryStopEntity> {
        return sortStopsForNavigation(stops).filter { !it.isDelivered }
    }

    fun resolveActiveStop(
        pending: List<DeliveryStopEntity>,
        currentStopId: Long?
    ): DeliveryStopEntity? {
        if (pending.isEmpty()) return null
        if (currentStopId != null) {
            pending.firstOrNull { it.id == currentStopId }?.let { return it }
        }
        return pending.firstOrNull()
    }

    fun resolveNextPendingStop(
        pending: List<DeliveryStopEntity>,
        currentStopId: Long?
    ): DeliveryStopEntity? {
        if (pending.isEmpty()) return null
        val idx = if (currentStopId != null) {
            pending.indexOfFirst { it.id == currentStopId }
        } else {
            -1
        }
        val nextIdx = if (idx < 0) 0 else (idx + 1) % pending.size
        return pending[nextIdx]
    }

    fun resolvePreviousPendingStop(
        pending: List<DeliveryStopEntity>,
        currentStopId: Long?
    ): DeliveryStopEntity? {
        if (pending.isEmpty()) return null
        val idx = if (currentStopId != null) {
            pending.indexOfFirst { it.id == currentStopId }
        } else {
            0
        }.let { if (it < 0) 0 else it }
        val prevIdx = (idx - 1 + pending.size) % pending.size
        return pending[prevIdx]
    }
}
