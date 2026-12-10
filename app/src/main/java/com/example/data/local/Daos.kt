package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CourierRouteDao {
    @Query("SELECT * FROM courier_routes WHERE isArchived = 0 ORDER BY isActive DESC, createdAt DESC")
    fun observeActiveRoutes(): Flow<List<CourierRouteEntity>>

    @Query("SELECT * FROM courier_routes WHERE isActive = 1 AND isArchived = 0 LIMIT 1")
    fun observeCurrentRoute(): Flow<CourierRouteEntity?>

    @Query("SELECT * FROM courier_routes WHERE isActive = 1 AND isArchived = 0 LIMIT 1")
    suspend fun getCurrentRouteOnce(): CourierRouteEntity?

    @Query("SELECT * FROM courier_routes WHERE id = :id")
    suspend fun getRouteById(id: Long): CourierRouteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRoute(route: CourierRouteEntity): Long

    @Update
    suspend fun updateRoute(route: CourierRouteEntity)

    @Query("UPDATE courier_routes SET isActive = 0 WHERE isArchived = 0")
    suspend fun clearActiveFlags()

    @Query("UPDATE courier_routes SET isActive = 1 WHERE id = :id")
    suspend fun setActiveFlag(id: Long)

    @Delete
    suspend fun deleteRoute(route: CourierRouteEntity)
}

@Dao
interface DeliveryStopDao {
    @Query("SELECT * FROM delivery_stops WHERE routeId = :routeId ORDER BY isAddressFound ASC, isDelivered ASC, orderIndex ASC, id ASC")
    fun observeStopsForRoute(routeId: Long): Flow<List<DeliveryStopEntity>>

    @Query("SELECT * FROM delivery_stops WHERE routeId = :routeId ORDER BY orderIndex ASC, id ASC")
    suspend fun getStopsForRouteOnce(routeId: Long): List<DeliveryStopEntity>

    @Query("SELECT * FROM delivery_stops WHERE id = :id")
    suspend fun getStopById(id: Long): DeliveryStopEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStop(stop: DeliveryStopEntity): Long

    @Update
    suspend fun updateStop(stop: DeliveryStopEntity)

    @Update
    suspend fun updateStops(stops: List<DeliveryStopEntity>)

    @Delete
    suspend fun deleteStop(stop: DeliveryStopEntity)

    @Query("DELETE FROM delivery_stops WHERE routeId = :routeId")
    suspend fun deleteStopsForRoute(routeId: Long)

    @Query("UPDATE delivery_stops SET scanImagePath = '' WHERE routeId = :routeId")
    suspend fun clearImagePathsForRoute(routeId: Long)

    @Query("SELECT scanImagePath FROM delivery_stops WHERE scanImagePath != ''")
    suspend fun getAllImagePathsOnce(): List<String>

    @Query("UPDATE delivery_stops SET needsAiRecheck = 1 WHERE routeId = :routeId AND isAddressFound = 0")
    suspend fun flagUnfoundStopsForAiRecheck(routeId: Long): Int

    @Query("UPDATE delivery_stops SET needsAiRecheck = 0 WHERE routeId = :routeId")
    suspend fun clearAiRecheckFlagsForRoute(routeId: Long)
}

@Dao
interface ScannedParcelDao {
    @Query("SELECT * FROM scanned_parcels ORDER BY createdAt DESC")
    fun observeAllParcels(): Flow<List<ScannedParcelEntity>>

    @Query("SELECT * FROM scanned_parcels WHERE routeId = :routeId ORDER BY createdAt DESC")
    fun observeParcelsForRoute(routeId: Long): Flow<List<ScannedParcelEntity>>

    @Query("SELECT * FROM scanned_parcels WHERE stopId = :stopId")
    suspend fun getParcelsForStopOnce(stopId: Long): List<ScannedParcelEntity>

    @Query("SELECT * FROM scanned_parcels WHERE routeId = :routeId")
    suspend fun getParcelsForRouteOnce(routeId: Long): List<ScannedParcelEntity>

    @Query("SELECT * FROM scanned_parcels WHERE id = :id LIMIT 1")
    suspend fun getParcelById(id: Long): ScannedParcelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertParcel(parcel: ScannedParcelEntity): Long

    @Update
    suspend fun updateParcel(parcel: ScannedParcelEntity)

    @Query("SELECT * FROM scanned_parcels WHERE id IN (:ids)")
    suspend fun getParcelsByIdsOnce(ids: List<Long>): List<ScannedParcelEntity>

    @Query("DELETE FROM scanned_parcels WHERE id IN (:ids)")
    suspend fun deleteParcelsByIds(ids: List<Long>)

    @Query("UPDATE scanned_parcels SET routeId = NULL, stopId = NULL WHERE routeId = :routeId")
    suspend fun unlinkParcelsForRoute(routeId: Long)

    @Query("UPDATE scanned_parcels SET stopId = NULL WHERE stopId = :stopId")
    suspend fun unlinkParcelsForStop(stopId: Long)

    @Query("UPDATE scanned_parcels SET scanImagePath = '' WHERE routeId = :routeId")
    suspend fun clearImagePathsForRoute(routeId: Long)

    @Query("SELECT scanImagePath FROM scanned_parcels WHERE routeId IS NULL AND createdAt <= :upToTimestamp AND scanImagePath != ''")
    suspend fun getUnlinkedImagePathsUpToOnce(upToTimestamp: Long): List<String>

    @Query("UPDATE scanned_parcels SET scanImagePath = '' WHERE routeId IS NULL AND createdAt <= :upToTimestamp")
    suspend fun clearUnlinkedImagePathsUpTo(upToTimestamp: Long)

    @Query("SELECT scanImagePath FROM scanned_parcels WHERE scanImagePath != ''")
    suspend fun getAllImagePathsOnce(): List<String>

    @Delete
    suspend fun deleteParcel(parcel: ScannedParcelEntity)
}

@Dao
interface PhoneContactDao {
    @Query("SELECT * FROM phone_contacts ORDER BY name ASC, address ASC")
    fun observeAllContacts(): Flow<List<PhoneContactEntity>>

    @Query("SELECT * FROM phone_contacts")
    suspend fun getAllContactsOnce(): List<PhoneContactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContact(contact: PhoneContactEntity): Long

    @Update
    suspend fun updateContact(contact: PhoneContactEntity)

    @Delete
    suspend fun deleteContact(contact: PhoneContactEntity)

    @Query("DELETE FROM phone_contacts WHERE id IN (:ids)")
    suspend fun deleteContactsByIds(ids: List<Long>)
}

@Dao
interface IcyRoadDao {
    @Query("SELECT * FROM icy_roads ORDER BY isActive DESC, createdAt DESC")
    fun observeAllIcyRoads(): Flow<List<IcyRoadEntity>>

    @Query("SELECT * FROM icy_roads WHERE isActive = 1")
    suspend fun getActiveIcyRoadsOnce(): List<IcyRoadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertIcyRoad(road: IcyRoadEntity): Long

    @Update
    suspend fun updateIcyRoad(road: IcyRoadEntity)

    @Delete
    suspend fun deleteIcyRoad(road: IcyRoadEntity)
}

@Dao
interface DeliveryHistoryDao {
    @Query("SELECT * FROM delivery_history ORDER BY completedAt DESC")
    fun observeAllHistory(): Flow<List<DeliveryHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(entry: DeliveryHistoryEntity): Long

    @Query("DELETE FROM delivery_history")
    suspend fun clearAllHistory()

    @Delete
    suspend fun deleteHistoryEntry(entry: DeliveryHistoryEntity)
}

@Dao
interface LearnedAddressDao {
    @Query("SELECT * FROM learned_addresses ORDER BY updatedAt DESC")
    fun observeAllLearned(): Flow<List<LearnedAddressEntity>>

    @Query("SELECT * FROM learned_addresses ORDER BY updatedAt DESC")
    suspend fun getAllLearnedOnce(): List<LearnedAddressEntity>

    @Query("SELECT * FROM learned_addresses WHERE normalizedKey = :key LIMIT 1")
    suspend fun getByKey(key: String): LearnedAddressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<LearnedAddressEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: LearnedAddressEntity)

    @Query("UPDATE learned_addresses SET usageCount = usageCount + 1 WHERE normalizedKey = :key")
    suspend fun incrementUsage(key: String)

    @Query("DELETE FROM learned_addresses WHERE normalizedKey = :key")
    suspend fun deleteByKey(key: String)

    @Query("DELETE FROM learned_addresses")
    suspend fun clearAll()
}

