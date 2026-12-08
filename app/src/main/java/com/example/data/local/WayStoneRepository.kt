package com.example.data.local

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DuplicateContactPair(
    val primary: PhoneContactEntity,
    val duplicate: PhoneContactEntity,
    val reason: String
)

class WayStoneRepository(private val db: WayStoneDatabase) {
    private val routeDao = db.courierRouteDao()
    private val stopDao = db.deliveryStopDao()
    private val parcelDao = db.scannedParcelDao()
    private val contactDao = db.phoneContactDao()
    private val icyRoadDao = db.icyRoadDao()
    private val historyDao = db.deliveryHistoryDao()

    val activeRoutes: Flow<List<CourierRouteEntity>> = routeDao.observeActiveRoutes()
    val currentRoute: Flow<CourierRouteEntity?> = routeDao.observeCurrentRoute()
    val allParcels: Flow<List<ScannedParcelEntity>> = parcelDao.observeAllParcels()
    val allContacts: Flow<List<PhoneContactEntity>> = contactDao.observeAllContacts()
    val allIcyRoads: Flow<List<IcyRoadEntity>> = icyRoadDao.observeAllIcyRoads()
    val allHistory: Flow<List<DeliveryHistoryEntity>> = historyDao.observeAllHistory()

    fun observeStopsForRoute(routeId: Long): Flow<List<DeliveryStopEntity>> =
        stopDao.observeStopsForRoute(routeId)

    fun observeParcelsForRoute(routeId: Long): Flow<List<ScannedParcelEntity>> =
        parcelDao.observeParcelsForRoute(routeId)

    suspend fun ensureInitialRoute(): CourierRouteEntity = db.withTransaction {
        val current = routeDao.getCurrentRouteOnce()
        if (current != null) return@withTransaction current
        val id = routeDao.insertRoute(
            CourierRouteEntity(
                name = "Giro Principale",
                isActive = true
            )
        )
        routeDao.getRouteById(id) ?: CourierRouteEntity(
            id = id,
            name = "Giro Principale",
            isActive = true
        )
    }

    suspend fun createAndActivateRoute(
        name: String,
        startAddress: String,
        endAddress: String,
        avgStopMinutes: Int
    ): Long = db.withTransaction {
        routeDao.clearActiveFlags()
        routeDao.insertRoute(
            CourierRouteEntity(
                name = name.ifBlank { "Giro ${todayKey()}" },
                startAddress = startAddress,
                endAddress = endAddress,
                isActive = true,
                avgStopMinutes = avgStopMinutes
            )
        )
    }

    suspend fun switchActiveRoute(routeId: Long) = db.withTransaction {
        routeDao.clearActiveFlags()
        routeDao.setActiveFlag(routeId)
    }

    suspend fun updateRoute(route: CourierRouteEntity) = routeDao.updateRoute(route)

    suspend fun deleteRoute(route: CourierRouteEntity) = db.withTransaction {
        parcelDao.unlinkParcelsForRoute(route.id)
        stopDao.deleteStopsForRoute(route.id)
        routeDao.deleteRoute(route)
        val remaining = routeDao.getCurrentRouteOnce()
        if (remaining == null) {
            ensureInitialRoute()
        }
    }

    suspend fun getStopsForRouteOnce(routeId: Long): List<DeliveryStopEntity> =
        stopDao.getStopsForRouteOnce(routeId)

    suspend fun addOrMergeStopWithParcel(
        routeId: Long,
        address: String,
        recipientName: String,
        phoneNumber: String,
        code39: String,
        parcelType: String,
        inTrunk: Boolean,
        details: String,
        ambiguousPositions: String,
        latitude: Double? = null,
        longitude: Double? = null,
        mapsSourceUri: String = "",
        mapsSourceTitle: String = ""
    ): Long = db.withTransaction {
        val cleanAddress = address.trim()
        val existingStops = stopDao.getStopsForRouteOnce(routeId)
        val matchingStop = existingStops.firstOrNull {
            it.address.equals(cleanAddress, ignoreCase = true) && cleanAddress.isNotEmpty()
        }
        val stopId = if (matchingStop != null) {
            val updated = matchingStop.copy(
                recipientName = matchingStop.recipientName.ifBlank { recipientName },
                phoneNumber = matchingStop.phoneNumber.ifBlank { phoneNumber },
                latitude = matchingStop.latitude ?: latitude,
                longitude = matchingStop.longitude ?: longitude,
                isAddressFound = matchingStop.isAddressFound || (latitude != null && longitude != null)
            )
            stopDao.updateStop(updated)
            matchingStop.id
        } else {
            stopDao.insertStop(
                DeliveryStopEntity(
                    routeId = routeId,
                    orderIndex = existingStops.size,
                    address = cleanAddress.ifBlank { "Indirizzo da verificare" },
                    recipientName = recipientName.trim(),
                    phoneNumber = phoneNumber.trim(),
                    latitude = latitude,
                    longitude = longitude,
                    isAddressFound = latitude != null && longitude != null && cleanAddress.isNotBlank(),
                    mapsSourceUri = mapsSourceUri,
                    mapsSourceTitle = mapsSourceTitle
                )
            )
        }

        if (code39.isNotBlank()) {
            parcelDao.insertParcel(
                ScannedParcelEntity(
                    routeId = routeId,
                    stopId = stopId,
                    code39 = code39.uppercase(Locale.ROOT),
                    parcelName = cleanAddress.ifBlank { "Senza indirizzo" },
                    parcelType = parcelType,
                    inTrunk = inTrunk,
                    recipientName = recipientName.trim(),
                    phoneNumber = phoneNumber.trim(),
                    details = details.trim(),
                    ambiguousPositions = ambiguousPositions,
                    dayKey = todayKey()
                )
            )
        }
        stopId
    }

    suspend fun insertStandaloneParcel(parcel: ScannedParcelEntity): Long =
        parcelDao.insertParcel(parcel)

    suspend fun getParcelById(id: Long): ScannedParcelEntity? = parcelDao.getParcelById(id)

    suspend fun updateParcel(parcel: ScannedParcelEntity) = parcelDao.updateParcel(parcel)

    suspend fun deleteParcelsByIds(ids: List<Long>) {
        if (ids.isNotEmpty()) parcelDao.deleteParcelsByIds(ids)
    }

    suspend fun getStopById(id: Long): DeliveryStopEntity? = stopDao.getStopById(id)

    suspend fun updateStop(stop: DeliveryStopEntity) = stopDao.updateStop(stop)

    suspend fun updateStops(stops: List<DeliveryStopEntity>) = stopDao.updateStops(stops)

    suspend fun deleteStop(stop: DeliveryStopEntity) = db.withTransaction {
        parcelDao.unlinkParcelsForStop(stop.id)
        stopDao.deleteStop(stop)
    }

    suspend fun insertContact(contact: PhoneContactEntity): Long = contactDao.insertContact(contact)

    suspend fun updateContact(contact: PhoneContactEntity) = contactDao.updateContact(contact)

    suspend fun deleteContact(contact: PhoneContactEntity) = contactDao.deleteContact(contact)

    suspend fun findDuplicateContacts(): List<DuplicateContactPair> {
        val contacts = contactDao.getAllContactsOnce()
        val pairs = mutableListOf<DuplicateContactPair>()
        val seen = mutableSetOf<Pair<Long, Long>>()
        for (i in contacts.indices) {
            for (j in i + 1 until contacts.size) {
                val a = contacts[i]
                val b = contacts[j]
                val normPhoneA = a.phoneNumber.filter { it.isDigit() }
                val normPhoneB = b.phoneNumber.filter { it.isDigit() }
                val reason = when {
                    normPhoneA.length >= 6 && normPhoneA == normPhoneB -> "Stesso numero di telefono"
                    a.name.isNotBlank() && a.name.equals(b.name, ignoreCase = true) &&
                        a.address.equals(b.address, ignoreCase = true) -> "Stesso nome e indirizzo"
                    a.address.isNotBlank() && a.address.equals(b.address, ignoreCase = true) &&
                        normPhoneA.isNotEmpty() && normPhoneA == normPhoneB -> "Stesso indirizzo"
                    else -> null
                }
                if (reason != null) {
                    val key = minOf(a.id, b.id) to maxOf(a.id, b.id)
                    if (seen.add(key)) {
                        pairs.add(DuplicateContactPair(a, b, reason))
                    }
                }
            }
        }
        return pairs
    }

    suspend fun mergeContacts(primary: PhoneContactEntity, duplicate: PhoneContactEntity) {
        db.withTransaction {
            val merged = primary.copy(
                name = primary.name.ifBlank { duplicate.name },
                phoneNumber = primary.phoneNumber.ifBlank { duplicate.phoneNumber },
                address = primary.address.ifBlank { duplicate.address },
                notes = listOf(primary.notes, duplicate.notes)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" • ")
            )
            contactDao.updateContact(merged)
            contactDao.deleteContact(duplicate)
        }
    }

    suspend fun insertIcyRoad(road: IcyRoadEntity): Long = icyRoadDao.insertIcyRoad(road)

    suspend fun updateIcyRoad(road: IcyRoadEntity) = icyRoadDao.updateIcyRoad(road)

    suspend fun deleteIcyRoad(road: IcyRoadEntity) = icyRoadDao.deleteIcyRoad(road)

    suspend fun getActiveIcyRoadsOnce(): List<IcyRoadEntity> = icyRoadDao.getActiveIcyRoadsOnce()

    suspend fun archiveRouteToHistory(route: CourierRouteEntity): DeliveryHistoryEntity? = db.withTransaction {
        val stops = stopDao.getStopsForRouteOnce(route.id)
        val parcels = parcelDao.getParcelsForRouteOnce(route.id)
        val deliveredStops = stops.count { it.isDelivered }
        val totalDeliveries = if (parcels.isNotEmpty()) parcels.size else deliveredStops.coerceAtLeast(stops.size)
        val pacchiCount = parcels.count { it.parcelType == "PACCO" }.let {
            if (it == 0 && parcels.isEmpty()) deliveredStops else it
        }
        val raccomandateCount = parcels.count { it.parcelType == "RACCOMANDATA" }

        val historyEntry = DeliveryHistoryEntity(
            routeName = route.name,
            totalDeliveries = totalDeliveries,
            pacchiCount = pacchiCount,
            raccomandateCount = raccomandateCount,
            completedAt = System.currentTimeMillis(),
            dayKey = todayKey()
        )
        historyDao.insertHistory(historyEntry)
        routeDao.updateRoute(
            route.copy(
                isArchived = true,
                isActive = false,
                archivedAt = System.currentTimeMillis()
            )
        )
        ensureInitialRoute()
        historyEntry
    }

    suspend fun recordSingleDeliveryInHistory(
        routeName: String,
        pacchi: Int,
        raccomandate: Int
    ) {
        historyDao.insertHistory(
            DeliveryHistoryEntity(
                routeName = routeName,
                totalDeliveries = pacchi + raccomandate,
                pacchiCount = pacchi,
                raccomandateCount = raccomandate,
                completedAt = System.currentTimeMillis(),
                dayKey = todayKey()
            )
        )
    }

    suspend fun clearHistory() = historyDao.clearAllHistory()

    companion object {
        fun todayKey(): String =
            SimpleDateFormat("yyyy-MM-dd", Locale.ITALY).format(Date())

        fun dayKeyForTimestamp(ts: Long): String =
            SimpleDateFormat("yyyy-MM-dd", Locale.ITALY).format(Date(ts))
    }
}
