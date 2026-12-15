package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.concurrent.ConcurrentHashMap

@Database(
    entities = [
        CourierRouteEntity::class,
        DeliveryStopEntity::class,
        ScannedParcelEntity::class,
        PhoneContactEntity::class,
        IcyRoadEntity::class,
        DeliveryHistoryEntity::class,
        LearnedAddressEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class WayStoneDatabase : RoomDatabase() {
    abstract fun courierRouteDao(): CourierRouteDao
    abstract fun deliveryStopDao(): DeliveryStopDao
    abstract fun scannedParcelDao(): ScannedParcelDao
    abstract fun phoneContactDao(): PhoneContactDao
    abstract fun icyRoadDao(): IcyRoadDao
    abstract fun deliveryHistoryDao(): DeliveryHistoryDao
    abstract fun learnedAddressDao(): LearnedAddressDao

    companion object {
        private val instances = ConcurrentHashMap<String, WayStoneDatabase>()

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_courier_routes_archived_active` ON `courier_routes` (`isArchived`, `isActive`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_delivery_stops_route_order` ON `delivery_stops` (`routeId`, `orderIndex`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_delivery_stops_route_delivered` ON `delivery_stops` (`routeId`, `isDelivered`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_scanned_parcels_route` ON `scanned_parcels` (`routeId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_scanned_parcels_stop` ON `scanned_parcels` (`stopId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_scanned_parcels_day` ON `scanned_parcels` (`dayKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_icy_roads_active` ON `icy_roads` (`isActive`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_delivery_history_day_completed` ON `delivery_history` (`dayKey`, `completedAt`)")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `courier_routes` ADD COLUMN `routePolylineJson` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `courier_routes` ADD COLUMN `lastOptimizedAt` INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `learned_addresses` (
                        `normalizedKey` TEXT NOT NULL,
                        `displayAddress` TEXT NOT NULL,
                        `latitude` REAL NOT NULL,
                        `longitude` REAL NOT NULL,
                        `recipientHint` TEXT NOT NULL DEFAULT '',
                        `source` TEXT NOT NULL DEFAULT 'MANUAL',
                        `correctionCount` INTEGER NOT NULL DEFAULT 1,
                        `usageCount` INTEGER NOT NULL DEFAULT 0,
                        `createdAt` INTEGER NOT NULL DEFAULT 0,
                        `updatedAt` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`normalizedKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `idx_learned_addresses_updated` ON `learned_addresses` (`updatedAt`)"
                )
            }
        }

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `delivery_stops` ADD COLUMN `scanImagePath` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `scanned_parcels` ADD COLUMN `scanImagePath` TEXT NOT NULL DEFAULT ''")
            }
        }

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `delivery_stops` ADD COLUMN `needsAiRecheck` INTEGER NOT NULL DEFAULT 0")
            }
        }

        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `icy_roads` ADD COLUMN `zoneType` TEXT NOT NULL DEFAULT 'SEGMENT'")
                db.execSQL("ALTER TABLE `icy_roads` ADD COLUMN `brushRadiusMeters` REAL NOT NULL DEFAULT 90.0")
                db.execSQL("ALTER TABLE `icy_roads` ADD COLUMN `zonePointsJson` TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): WayStoneDatabase {
            val appContext = context.applicationContext ?: context
            val dbFile = appContext.getDatabasePath("waystone39.db")
            dbFile.parentFile?.mkdirs()
            val key = runCatching { dbFile.canonicalPath }.getOrElse { dbFile.absolutePath }
            return instances[key] ?: synchronized(this) {
                instances[key] ?: Room.databaseBuilder(
                    appContext,
                    WayStoneDatabase::class.java,
                    "waystone39.db"
                )
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7
                    )
                    .build()
                    .also { instances[key] = it }
            }
        }
    }
}
