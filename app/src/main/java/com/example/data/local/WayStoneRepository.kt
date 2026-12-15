package com.example.data.local

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DuplicateContactPair(
    val primary: PhoneContactEntity,
    val duplicate: PhoneContactEntity,
    val reason: String
)

class WayStoneRepository(
    private val db: WayStoneDatabase,
    private val appContext: Context? = null
) {
    private val routeDao = db.courierRouteDao()
    private val stopDao = db.deliveryStopDao()
    private val parcelDao = db.scannedParcelDao()
    private val contactDao = db.phoneContactDao()
    private val icyRoadDao = db.icyRoadDao()
    private val historyDao = db.deliveryHistoryDao()
    private val learnedDao = db.learnedAddressDao()

    val activeRoutes: Flow<List<CourierRouteEntity>> = routeDao.observeActiveRoutes()
    val currentRoute: Flow<CourierRouteEntity?> = routeDao.observeCurrentRoute()
    val allParcels: Flow<List<ScannedParcelEntity>> = parcelDao.observeAllParcels()
    val allContacts: Flow<List<PhoneContactEntity>> = contactDao.observeAllContacts()
    val allIcyRoads: Flow<List<IcyRoadEntity>> = icyRoadDao.observeAllIcyRoads()
    val allHistory: Flow<List<DeliveryHistoryEntity>> = historyDao.observeAllHistory()
    val allLearnedAddresses: Flow<List<LearnedAddressEntity>> = learnedDao.observeAllLearned()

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

    suspend fun deleteRoute(route: CourierRouteEntity) {
        val (candidatePaths, remainingPaths) = db.withTransaction {
            val stopPaths = stopDao.getStopsForRouteOnce(route.id)
                .mapNotNull { it.scanImagePath.takeIf { p -> p.isNotBlank() } }
            parcelDao.unlinkParcelsForRoute(route.id)
            stopDao.deleteStopsForRoute(route.id)
            routeDao.deleteRoute(route)
            val remaining = routeDao.getCurrentRouteOnce()
            if (remaining == null) {
                ensureInitialRoute()
            }
            val stillUsed = (stopDao.getAllImagePathsOnce() + parcelDao.getAllImagePathsOnce()).toSet()
            stopPaths to stillUsed
        }
        flushDeletedImages(candidatePaths, remainingPaths)
    }

    suspend fun getStopsForRouteOnce(routeId: Long): List<DeliveryStopEntity> =
        stopDao.getStopsForRouteOnce(routeId)

    private fun mergeDistinctNotes(existingNotes: String, incomingNotes: String): String {
        val parts = (existingNotes.split("•", "\n") + incomingNotes.split("•", "\n"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (parts.isEmpty()) return ""
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<String>()
        parts.forEach { part ->
            val key = part.lowercase(Locale.ITALIAN)
            if (seen.add(key)) result.add(part)
        }
        return result.joinToString(" • ")
    }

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
        mapsSourceTitle: String = "",
        scanImagePath: String = "",
        createParcelWhenNoCode: Boolean = false,
        needsAiRecheck: Boolean = false
    ): Long = db.withTransaction {
        val cleanAddress = address.trim()
        val cleanRecipient = recipientName.trim()
        val cleanPhone = phoneNumber.trim()
        val cleanDetails = details.trim()
        val normalizedType = if (parcelType.equals("RACCOMANDATA", ignoreCase = true)) "RACCOMANDATA" else "PACCO"
        val normalizedTrunk = normalizedType == "PACCO" && inTrunk
        val isRealAddress = cleanAddress.isNotEmpty() && !AddressNormalizer.isPlaceholderAddress(cleanAddress)
        val existingStops = stopDao.getStopsForRouteOnce(routeId)
        val matchingStop = if (isRealAddress) {
            existingStops.firstOrNull { it.address.equals(cleanAddress, ignoreCase = true) }
        } else {
            null
        }
        val cleanImagePath = scanImagePath.trim()
        val stopId = if (matchingStop != null) {
            val updated = matchingStop.copy(
                recipientName = matchingStop.recipientName.ifBlank { cleanRecipient },
                phoneNumber = matchingStop.phoneNumber.ifBlank { cleanPhone },
                notes = mergeDistinctNotes(matchingStop.notes, cleanDetails),
                latitude = matchingStop.latitude ?: latitude,
                longitude = matchingStop.longitude ?: longitude,
                isAddressFound = matchingStop.isAddressFound || (latitude != null && longitude != null && isRealAddress),
                scanImagePath = matchingStop.scanImagePath.ifBlank { cleanImagePath },
                needsAiRecheck = matchingStop.needsAiRecheck || needsAiRecheck
            )
            stopDao.updateStop(updated)
            matchingStop.id
        } else {
            stopDao.insertStop(
                DeliveryStopEntity(
                    routeId = routeId,
                    orderIndex = existingStops.size,
                    address = if (isRealAddress) cleanAddress else "Indirizzo da verificare",
                    recipientName = cleanRecipient,
                    phoneNumber = cleanPhone,
                    notes = cleanDetails,
                    latitude = latitude,
                    longitude = longitude,
                    isAddressFound = latitude != null && longitude != null && isRealAddress,
                    mapsSourceUri = mapsSourceUri,
                    mapsSourceTitle = mapsSourceTitle,
                    scanImagePath = cleanImagePath,
                    needsAiRecheck = needsAiRecheck
                )
            )
        }

        val cleanCode = com.example.util.Code39Encoder.sanitizeCode39(code39)
        if (cleanCode.isNotBlank() || createParcelWhenNoCode) {
            parcelDao.insertParcel(
                ScannedParcelEntity(
                    routeId = routeId,
                    stopId = stopId,
                    code39 = cleanCode,
                    parcelName = if (isRealAddress) cleanAddress else "Indirizzo non rilevato",
                    parcelType = normalizedType,
                    inTrunk = normalizedTrunk,
                    recipientName = cleanRecipient,
                    phoneNumber = cleanPhone,
                    details = cleanDetails,
                    ambiguousPositions = ambiguousPositions,
                    dayKey = todayKey(),
                    scanImagePath = cleanImagePath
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
        val uniqueIds = ids.distinct()
        if (uniqueIds.isEmpty()) return
        val (candidatePaths, remainingPaths) = db.withTransaction {
            val doomedPaths = mutableListOf<String>()
            for (batch in uniqueIds.chunked(450)) {
                val doomed = parcelDao.getParcelsByIdsOnce(batch)
                doomed.forEach { parcel ->
                    if (parcel.scanImagePath.isNotBlank()) doomedPaths.add(parcel.scanImagePath)
                }
                parcelDao.deleteParcelsByIds(batch)
            }
            val stillUsed = (stopDao.getAllImagePathsOnce() + parcelDao.getAllImagePathsOnce()).toSet()
            doomedPaths to stillUsed
        }
        flushDeletedImages(candidatePaths, remainingPaths)
    }

    suspend fun getStopById(id: Long): DeliveryStopEntity? = stopDao.getStopById(id)

    suspend fun updateStop(stop: DeliveryStopEntity) = stopDao.updateStop(stop)

    suspend fun updateStops(stops: List<DeliveryStopEntity>) = stopDao.updateStops(stops)

    suspend fun toggleStopAiRecheckFlag(stop: DeliveryStopEntity) =
        stopDao.updateStop(stop.copy(needsAiRecheck = !stop.needsAiRecheck))

    suspend fun flagUnfoundStopsForAiRecheck(routeId: Long): Int =
        stopDao.flagUnfoundStopsForAiRecheck(routeId)

    suspend fun clearAllAiRecheckFlags(routeId: Long) =
        stopDao.clearAiRecheckFlagsForRoute(routeId)

    suspend fun reenableStop(stopId: Long): DeliveryStopEntity? {
        val current = stopDao.getStopById(stopId) ?: return null
        val updated = current.copy(
            isDelivered = false,
            deliveredAt = null
        )
        stopDao.updateStop(updated)
        return updated
    }

    suspend fun deleteStop(stop: DeliveryStopEntity) {
        val (candidatePaths, remainingPaths) = db.withTransaction {
            parcelDao.unlinkParcelsForStop(stop.id)
            stopDao.deleteStop(stop)
            val stillUsed = (stopDao.getAllImagePathsOnce() + parcelDao.getAllImagePathsOnce()).toSet()
            listOfNotNull(stop.scanImagePath.takeIf { it.isNotBlank() }) to stillUsed
        }
        flushDeletedImages(candidatePaths, remainingPaths)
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

    suspend fun archiveRouteToHistory(route: CourierRouteEntity): DeliveryHistoryEntity? {
        val archiveTime = System.currentTimeMillis()
        val (historyEntry, candidatePaths, remainingPaths) = db.withTransaction {
            val stops = stopDao.getStopsForRouteOnce(route.id)
            val parcels = parcelDao.getParcelsForRouteOnce(route.id)
            val deliveredStops = stops.count { it.isDelivered }
            val totalDeliveries = if (parcels.isNotEmpty()) parcels.size else deliveredStops.coerceAtLeast(stops.size)
            val pacchiCount = parcels.count { it.parcelType == "PACCO" }.let {
                if (it == 0 && parcels.isEmpty()) deliveredStops else it
            }
            val raccomandateCount = parcels.count { it.parcelType == "RACCOMANDATA" }

            val stopPaths = stops.mapNotNull { it.scanImagePath.takeIf { p -> p.isNotBlank() } }
            val parcelPaths = parcels.mapNotNull { it.scanImagePath.takeIf { p -> p.isNotBlank() } }
            val unlinkedPaths = parcelDao.getUnlinkedImagePathsUpToOnce(archiveTime)

            val historyEntry = DeliveryHistoryEntity(
                routeName = route.name,
                totalDeliveries = totalDeliveries,
                pacchiCount = pacchiCount,
                raccomandateCount = raccomandateCount,
                completedAt = archiveTime,
                dayKey = todayKey()
            )
            historyDao.insertHistory(historyEntry)
            routeDao.updateRoute(
                route.copy(
                    isArchived = true,
                    isActive = false,
                    archivedAt = archiveTime
                )
            )
            stopDao.clearImagePathsForRoute(route.id)
            parcelDao.clearImagePathsForRoute(route.id)
            parcelDao.clearUnlinkedImagePathsUpTo(archiveTime)
            ensureInitialRoute()

            val stillUsed = (stopDao.getAllImagePathsOnce() + parcelDao.getAllImagePathsOnce()).toSet()
            Triple(historyEntry, stopPaths + parcelPaths + unlinkedPaths, stillUsed)
        }
        flushDeletedImages(candidatePaths, remainingPaths, purgeOrphans = true)
        return historyEntry
    }

    private suspend fun flushDeletedImages(
        candidatePaths: List<String>,
        remainingDbPaths: Set<String>,
        purgeOrphans: Boolean = false
    ) {
        val ctx = appContext ?: return
        val toDelete = candidatePaths.filter { it.isNotBlank() && it !in remainingDbPaths }
        if (toDelete.isEmpty() && !purgeOrphans) return
        withContext(Dispatchers.IO) {
            if (toDelete.isNotEmpty()) {
                ScanImageStorage.flushImagesForPaths(ctx, toDelete)
            }
            if (purgeOrphans) {
                ScanImageStorage.flushUnreferencedImages(ctx, remainingDbPaths)
            }
        }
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

    // --- Learned Address Coordinates Archive ---

    suspend fun saveLearnedCoordinate(
        address: String,
        latitude: Double,
        longitude: Double,
        recipientHint: String = "",
        source: String = "MANUAL"
    ): LearnedAddressEntity? {
        if (!AddressNormalizer.isValidCoordinatePair(latitude, longitude)) return null
        val key = AddressNormalizer.normalizeKey(address)
        if (key.isBlank()) return null
        val now = System.currentTimeMillis()
        val display = AddressNormalizer.cleanDisplayAddress(address)
        return db.withTransaction {
            val existing = learnedDao.getByKey(key)
            val entry = if (existing != null) {
                existing.copy(
                    displayAddress = display.ifBlank { existing.displayAddress },
                    latitude = latitude,
                    longitude = longitude,
                    recipientHint = recipientHint.trim().ifBlank { existing.recipientHint },
                    source = source,
                    correctionCount = existing.correctionCount + 1,
                    updatedAt = now
                )
            } else {
                LearnedAddressEntity(
                    normalizedKey = key,
                    displayAddress = display,
                    latitude = latitude,
                    longitude = longitude,
                    recipientHint = recipientHint.trim(),
                    source = source,
                    correctionCount = 1,
                    usageCount = 0,
                    createdAt = now,
                    updatedAt = now
                )
            }
            learnedDao.upsert(entry)
            entry
        }
    }

    suspend fun findLearnedCoordinate(
        address: String,
        incrementUsage: Boolean = true
    ): LearnedAddressEntity? {
        val key = AddressNormalizer.normalizeKey(address)
        if (key.isBlank()) return null

        val exact = learnedDao.getByKey(key)
        val matched = exact ?: run {
            val noCivicKey = AddressNormalizer.stripCivicSuffixFromKey(key)
            val exactNoCivic = if (noCivicKey.isNotBlank() && noCivicKey != key) {
                learnedDao.getByKey(noCivicKey)
            } else null
            exactNoCivic ?: run {
                val strippedQuery = AddressNormalizer.stripCapFromKey(noCivicKey.ifBlank { key })
                if (strippedQuery.length < 4) null
                else {
                    val all = learnedDao.getAllLearnedOnce()
                    val candidates = all.filter { entry ->
                        AddressNormalizer.stripCapFromKey(
                            AddressNormalizer.stripCivicSuffixFromKey(entry.normalizedKey)
                        ) == strippedQuery
                    }
                    if (candidates.size == 1) candidates.first() else null
                }
            }
        }

        if (matched != null && incrementUsage) {
            learnedDao.incrementUsage(matched.normalizedKey)
        }
        return matched
    }

    suspend fun getAllLearnedAddressesOnce(): List<LearnedAddressEntity> =
        learnedDao.getAllLearnedOnce()

    suspend fun importAndMergeLearnedAddresses(
        incoming: List<LearnedAddressEntity>,
        strategy: ArchiveMergeStrategy,
        skippedInvalidCount: Int = 0
    ): ArchiveMergeResult = db.withTransaction {
        val existing = learnedDao.getAllLearnedOnce()
        val mergeResult = LearnedAddressArchiveCodec.mergeEntries(
            existing = existing,
            incoming = incoming,
            strategy = strategy,
            skippedInvalidCount = skippedInvalidCount
        )
        learnedDao.upsertAll(mergeResult.mergedEntries)
        mergeResult
    }

    suspend fun deleteLearnedAddress(normalizedKey: String) =
        learnedDao.deleteByKey(normalizedKey)

    suspend fun clearLearnedAddresses() =
        learnedDao.clearAll()

    companion object {
        fun todayKey(): String =
            SimpleDateFormat("yyyy-MM-dd", Locale.ITALY).format(Date())

        fun dayKeyForTimestamp(ts: Long): String =
            SimpleDateFormat("yyyy-MM-dd", Locale.ITALY).format(Date(ts))
    }
}
