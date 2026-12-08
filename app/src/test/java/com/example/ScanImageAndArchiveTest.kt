package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import com.example.data.local.ScanImageStorage
import com.example.data.local.ScannedParcelEntity
import com.example.data.local.WayStoneDatabase
import com.example.data.local.WayStoneRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScanImageAndArchiveTest {

    private lateinit var context: Context
    private lateinit var db: WayStoneDatabase
    private lateinit var repository: WayStoneRepository

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, WayStoneDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = WayStoneRepository(db, context)
    }

    @After
    fun tearDown() {
        ScanImageStorage.flushUnreferencedImages(context, emptySet())
        db.close()
    }

    private fun createDummyBitmap(color: Int): Bitmap {
        return Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888).apply {
            eraseColor(color)
        }
    }

    @Test
    fun failedAndSuccessfulScansKeepImagesAndFlushCompletelyOnTripArchive() = runBlocking {
        val route = repository.ensureInitialRoute()

        val foundBitmap = createDummyBitmap(Color.BLUE)
        val unfoundBitmap = createDummyBitmap(Color.RED)
        val standaloneFailedBitmap = createDummyBitmap(Color.GREEN)

        val foundPath = ScanImageStorage.saveScanBitmap(context, foundBitmap)
        val unfoundPath = ScanImageStorage.saveScanBitmap(context, unfoundBitmap)
        val standalonePath = ScanImageStorage.saveScanBitmap(context, standaloneFailedBitmap)

        foundBitmap.recycle()
        unfoundBitmap.recycle()
        standaloneFailedBitmap.recycle()

        assertNotNull(foundPath)
        assertNotNull(unfoundPath)
        assertNotNull(standalonePath)
        assertTrue(ScanImageStorage.imageExists(foundPath!!))
        assertTrue(ScanImageStorage.imageExists(unfoundPath!!))
        assertTrue(ScanImageStorage.imageExists(standalonePath!!))

        // 1. Successful scan attached to route + parcel
        repository.addOrMergeStopWithParcel(
            routeId = route.id,
            address = "Via Po 12, Torino",
            recipientName = "Mario Rossi",
            phoneNumber = "3331122334",
            code39 = "1122334455667",
            parcelType = "PACCO",
            inTrunk = false,
            details = "",
            ambiguousPositions = "",
            latitude = 45.0703,
            longitude = 7.6869,
            scanImagePath = foundPath
        )

        // 2. Unfound address attempt attached as separate placeholder stop + unfound parcel
        repository.addOrMergeStopWithParcel(
            routeId = route.id,
            address = "",
            recipientName = "",
            phoneNumber = "",
            code39 = "NONRILEVATO12",
            parcelType = "PACCO",
            inTrunk = false,
            details = "",
            ambiguousPositions = "",
            latitude = null,
            longitude = null,
            scanImagePath = unfoundPath
        )

        // 3. Unlinked failed scan saved solely in Codes
        val standaloneId = repository.insertStandaloneParcel(
            ScannedParcelEntity(
                routeId = null,
                stopId = null,
                code39 = "MANCATO000001",
                parcelName = "Indirizzo non rilevato",
                parcelType = "PACCO",
                dayKey = WayStoneRepository.todayKey(),
                scanImagePath = standalonePath
            )
        )

        val stopsBeforeArchive = repository.getStopsForRouteOnce(route.id)
        assertEquals(2, stopsBeforeArchive.size)
        assertTrue(stopsBeforeArchive.any { it.address == "Indirizzo da verificare" && it.scanImagePath == unfoundPath })
        assertTrue(stopsBeforeArchive.any { it.address == "Via Po 12, Torino" && it.scanImagePath == foundPath })

        // Archive the route -> all images flushed from disk & DB paths cleared
        repository.archiveRouteToHistory(route)

        assertFalse(File(foundPath).exists())
        assertFalse(File(unfoundPath).exists())
        assertFalse(File(standalonePath).exists())

        val archivedStops = repository.getStopsForRouteOnce(route.id)
        assertTrue(archivedStops.all { it.scanImagePath.isBlank() })

        val allParcels = repository.allParcels.first()
        assertTrue(allParcels.all { it.scanImagePath.isBlank() })
        assertEquals("", repository.getParcelById(standaloneId)?.scanImagePath)
    }

    @Test
    fun deletingStopOrParcelFlushesItsAttachedScanImageOnly() = runBlocking {
        val route = repository.ensureInitialRoute()
        val bmp1 = createDummyBitmap(Color.CYAN)
        val bmp2 = createDummyBitmap(Color.MAGENTA)
        val path1 = ScanImageStorage.saveScanBitmap(context, bmp1)!!
        val path2 = ScanImageStorage.saveScanBitmap(context, bmp2)!!
        bmp1.recycle()
        bmp2.recycle()

        val stop1Id = repository.addOrMergeStopWithParcel(
            routeId = route.id,
            address = "Via Roma 1, Torino",
            recipientName = "A",
            phoneNumber = "",
            code39 = "AAAA111122223",
            parcelType = "PACCO",
            inTrunk = false,
            details = "",
            ambiguousPositions = "",
            latitude = 45.07,
            longitude = 7.68,
            scanImagePath = path1
        )
        repository.addOrMergeStopWithParcel(
            routeId = route.id,
            address = "Via Milano 2, Torino",
            recipientName = "B",
            phoneNumber = "",
            code39 = "BBBB111122223",
            parcelType = "PACCO",
            inTrunk = false,
            details = "",
            ambiguousPositions = "",
            latitude = 45.08,
            longitude = 7.69,
            scanImagePath = path2
        )

        val stop1 = repository.getStopById(stop1Id)!!
        val parcels = repository.allParcels.first()
        val parcel1 = parcels.first { it.code39 == "AAAA111122223" }

        // Delete stop1, then delete parcel1 (which still references path1)
        repository.deleteStop(stop1)
        assertTrue("Still referenced by parcel1", File(path1).exists())
        assertTrue(File(path2).exists())

        repository.deleteParcelsByIds(listOf(parcel1.id))
        assertFalse("No remaining DB references to path1", File(path1).exists())
        assertTrue("Unrelated path2 remains intact", File(path2).exists())
    }
}
