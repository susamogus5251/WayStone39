package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "courier_routes",
    indices = [
        Index(value = ["isArchived", "isActive"], name = "idx_courier_routes_archived_active")
    ]
)
data class CourierRouteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val startAddress: String = "",
    val startLat: Double? = null,
    val startLng: Double? = null,
    val endAddress: String = "",
    val endLat: Double? = null,
    val endLng: Double? = null,
    val isActive: Boolean = false,
    val isArchived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val archivedAt: Long? = null,
    val avgStopMinutes: Int = 4,
    val estimatedDriveMinutes: Int = 0,
    val optimizationSummary: String = "",
    val mapsSourcesJson: String = "",
    val routePolylineJson: String = "",
    val lastOptimizedAt: Long = 0L
)

@Entity(
    tableName = "delivery_stops",
    indices = [
        Index(value = ["routeId", "orderIndex"], name = "idx_delivery_stops_route_order"),
        Index(value = ["routeId", "isDelivered"], name = "idx_delivery_stops_route_delivered")
    ]
)
data class DeliveryStopEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routeId: Long,
    val orderIndex: Int = 0,
    val address: String,
    val recipientName: String = "",
    val phoneNumber: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val isAddressFound: Boolean = false,
    val isDelivered: Boolean = false,
    val deliveredAt: Long? = null,
    val mapsSourceUri: String = "",
    val mapsSourceTitle: String = "",
    val iceWarning: String = "",
    val notes: String = "",
    val scanImagePath: String = "",
    val needsAiRecheck: Boolean = false
)

@Entity(
    tableName = "scanned_parcels",
    indices = [
        Index(value = ["routeId"], name = "idx_scanned_parcels_route"),
        Index(value = ["stopId"], name = "idx_scanned_parcels_stop"),
        Index(value = ["dayKey"], name = "idx_scanned_parcels_day")
    ]
)
data class ScannedParcelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routeId: Long? = null,
    val stopId: Long? = null,
    val code39: String,
    val parcelName: String,
    val parcelType: String = "PACCO", // "PACCO" or "RACCOMANDATA"
    val inTrunk: Boolean = false,
    val recipientName: String = "",
    val phoneNumber: String = "",
    val details: String = "",
    val ambiguousPositions: String = "", // format: "idx:A/B|idx2:0/O"
    val createdAt: Long = System.currentTimeMillis(),
    val dayKey: String, // yyyy-MM-dd
    val scanImagePath: String = ""
)

@Entity(tableName = "phone_contacts")
data class PhoneContactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phoneNumber: String,
    val address: String,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "icy_roads",
    indices = [
        Index(value = ["isActive"], name = "idx_icy_roads_active")
    ]
)
data class IcyRoadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pointA: String,
    val pointB: String,
    val notes: String = "",
    val latA: Double? = null,
    val lngA: Double? = null,
    val latB: Double? = null,
    val lngB: Double? = null,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val zoneType: String = "SEGMENT", // "SEGMENT" or "BRUSH"
    val brushRadiusMeters: Double = 90.0,
    val zonePointsJson: String = ""
)

@Entity(
    tableName = "delivery_history",
    indices = [
        Index(value = ["dayKey", "completedAt"], name = "idx_delivery_history_day_completed")
    ]
)
data class DeliveryHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routeName: String,
    val totalDeliveries: Int,
    val pacchiCount: Int,
    val raccomandateCount: Int,
    val completedAt: Long = System.currentTimeMillis(),
    val dayKey: String
)

@Entity(
    tableName = "learned_addresses",
    indices = [
        Index(value = ["updatedAt"], name = "idx_learned_addresses_updated")
    ]
)
data class LearnedAddressEntity(
    @PrimaryKey val normalizedKey: String,
    val displayAddress: String,
    val latitude: Double,
    val longitude: Double,
    val recipientHint: String = "",
    val source: String = "MANUAL", // "MANUAL" or "IMPORTED"
    val correctionCount: Int = 1,
    val usageCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

