package com.example

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.WayStoneDatabase
import com.example.data.local.WayStoneRepository
import com.example.ui.BatchCropSpec
import com.example.ui.NavSection
import com.example.ui.WayStoneViewModel
import com.example.ui.screens.CropDragMode
import com.example.ui.screens.FreeformCropBounds
import com.example.ui.screens.applyFreeformCropDrag
import com.example.ui.screens.hitTestCropDragMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScannerSessionAndCategoryTest {

    private lateinit var app: Application
    private lateinit var db: WayStoneDatabase
    private lateinit var repository: WayStoneRepository

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, WayStoneDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = WayStoneRepository(db, app)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun awaitUiCondition(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(app.mainLooper).idle()
            if (condition()) return
            delay(25L)
        }
        Shadows.shadowOf(app.mainLooper).idle()
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", condition())
    }

    @Test
    fun `pending scans live codes crop specs and draft survive tab switches`() = runBlocking {
        val vm = WayStoneViewModel(app)
        Shadows.shadowOf(app.mainLooper).idle()

        val capture = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        vm.addPendingCameraCapture(capture)
        vm.recordLiveScannedCodes(listOf("trk-001122", "AB99887766"))
        vm.addPendingGalleryUris(listOf(Uri.parse("content://media/external/images/media/42")))
        vm.setPendingGalleryCropSpec(
            0,
            BatchCropSpec(xFrac = 0.1f, yFrac = 0.2f, wFrac = 0.8f, hFrac = 0.3f)
        )
        vm.updateScannerDraft {
            it.copy(
                isEditorOpen = true,
                code39 = "TRK-001122",
                addressName = "Via Roma 12, 10121 Torino TO",
                recipientName = "Mario Rossi",
                phoneNumber = "3471234567",
                details = "Scala B"
            )
        }

        // Switch across unrelated tabs and back to scanner
        vm.selectSection(NavSection.CODES)
        vm.selectSection(NavSection.ROUTE)
        vm.selectSection(NavSection.PHONEBOOK)
        vm.selectSection(NavSection.SCANNER)

        assertEquals(1, vm.pendingCameraCaptures.value.size)
        assertEquals(listOf("TRK-001122", "AB99887766"), vm.pendingLiveScannedCodes.value)
        assertEquals(1, vm.pendingGalleryUris.value.size)
        val spec = vm.pendingGalleryCropSpecs.value[0]
        assertNotNull(spec)
        assertEquals(0.8f, spec!!.wFrac, 0.001f)
        assertEquals(0.3f, spec.hFrac, 0.001f)
        assertNotEquals(spec.wFrac, spec.hFrac)
        assertTrue(vm.scannerDraft.value.hasUnsavedContent())
        assertEquals("Mario Rossi", vm.scannerDraft.value.recipientName)
        awaitUiCondition { vm.pendingScannerItemsCount.value >= 4 }

        // Applying a live code populates editor and removes only that chip
        vm.applyLiveScannedCodeToDraft("AB99887766")
        assertEquals("AB99887766", vm.scannerDraft.value.code39)
        assertEquals(listOf("TRK-001122"), vm.pendingLiveScannedCodes.value)

        // Explicit discard/clear resets pending state
        vm.discardCurrentScannerDraft()
        vm.clearAllPendingScans()
        assertFalse(vm.scannerDraft.value.hasUnsavedContent())
        assertTrue(vm.pendingCameraCaptures.value.isEmpty())
        assertTrue(vm.pendingLiveScannedCodes.value.isEmpty())
        assertTrue(vm.pendingGalleryUris.value.isEmpty())
    }

    @Test
    fun `freeform cropper resizes horizontally and vertically independently without 1to1 lock`() {
        val imageRect = Rect(0f, 0f, 1000f, 800f)
        val startBounds = FreeformCropBounds(left = 200f, top = 200f, width = 300f, height = 300f)

        // Hit-test middle of right edge -> RIGHT mode, drags width only while keeping height fixed
        val rightMode = hitTestCropDragMode(
            start = Offset(500f, 350f),
            bounds = startBounds,
            cornerRadiusPx = 30f,
            edgeTolerancePx = 30f
        )
        assertEquals(CropDragMode.RIGHT, rightMode)
        val stretchedHorizontally = applyFreeformCropDrag(
            mode = rightMode,
            bounds = startBounds,
            dragDelta = Offset(220f, 150f),
            targetEdgePoint = Offset(720f, 500f),
            imageRect = imageRect,
            minSidePx = 64f
        )
        assertEquals(520f, stretchedHorizontally.width, 0.1f)
        assertEquals(300f, stretchedHorizontally.height, 0.1f)

        // Hit-test middle of top edge -> TOP mode, shrinks height independently while keeping width fixed
        val topMode = hitTestCropDragMode(
            start = Offset(460f, 200f),
            bounds = stretchedHorizontally,
            cornerRadiusPx = 30f,
            edgeTolerancePx = 30f
        )
        assertEquals(CropDragMode.TOP, topMode)
        val resizedVertically = applyFreeformCropDrag(
            mode = topMode,
            bounds = stretchedHorizontally,
            dragDelta = Offset(90f, 120f),
            targetEdgePoint = Offset(550f, 320f),
            imageRect = imageRect,
            minSidePx = 64f
        )
        assertEquals(520f, resizedVertically.width, 0.1f)
        assertEquals(180f, resizedVertically.height, 0.1f)
        assertNotEquals(resizedVertically.width, resizedVertically.height)

        // Bottom-right corner resize supports non-square aspect ratio too
        val cornerMode = hitTestCropDragMode(
            start = Offset(720f, 500f),
            bounds = resizedVertically,
            cornerRadiusPx = 30f,
            edgeTolerancePx = 30f
        )
        assertEquals(CropDragMode.BOTTOM_RIGHT, cornerMode)
        val wideBanner = applyFreeformCropDrag(
            mode = cornerMode,
            bounds = resizedVertically,
            dragDelta = Offset(180f, -80f),
            targetEdgePoint = Offset(900f, 420f),
            imageRect = imageRect,
            minSidePx = 64f
        )
        assertEquals(700f, wideBanner.width, 0.1f)
        assertEquals(100f, wideBanner.height, 0.1f)
    }

    @Test
    fun `repository addOrMergeStopWithParcel persists notes and never leaks recipient into address`() = runBlocking {
        val route = repository.ensureInitialRoute()

        val stopId1 = repository.addOrMergeStopWithParcel(
            routeId = route.id,
            address = "Via Roma 12, 10121 Torino TO",
            recipientName = "Giulia Bianchi",
            phoneNumber = "3471234567",
            code39 = "ldv-1001",
            parcelType = "RACCOMANDATA",
            inTrunk = true,
            details = "Scala B",
            ambiguousPositions = ""
        )

        val stopId2 = repository.addOrMergeStopWithParcel(
            routeId = route.id,
            address = "Via Roma 12, 10121 Torino TO",
            recipientName = "",
            phoneNumber = "",
            code39 = "ldv-1002",
            parcelType = "PACCO",
            inTrunk = true,
            details = "Citofono Rossi",
            ambiguousPositions = ""
        )
        assertEquals(stopId1, stopId2)

        val stop = repository.getStopById(stopId1)!!
        assertEquals("Via Roma 12, 10121 Torino TO", stop.address)
        assertEquals("Giulia Bianchi", stop.recipientName)
        assertEquals("3471234567", stop.phoneNumber)
        assertEquals("Scala B • Citofono Rossi", stop.notes)

        val parcels = repository.allParcels.first()
        val p1 = parcels.first { it.code39 == "LDV-1001" }
        assertEquals("RACCOMANDATA", p1.parcelType)
        assertFalse(p1.inTrunk)
        assertEquals("Via Roma 12, 10121 Torino TO", p1.parcelName)

        repository.addOrMergeStopWithParcel(
            routeId = route.id,
            address = "",
            recipientName = "Solo Destinatario",
            phoneNumber = "3339988776",
            code39 = "NOADDR99",
            parcelType = "PACCO",
            inTrunk = false,
            details = "Piano 1",
            ambiguousPositions = ""
        )
        val noAddrParcel = repository.allParcels.first().first { it.code39 == "NOADDR99" }
        assertEquals("Indirizzo non rilevato", noAddrParcel.parcelName)
        assertEquals("Solo Destinatario", noAddrParcel.recipientName)
        assertEquals("3339988776", noAddrParcel.phoneNumber)
        assertEquals("Piano 1", noAddrParcel.details)
    }

    @Test
    fun `viewModel saveScannedParcel updates all categories on both parcel and linked stop`() = runBlocking {
        val vm = WayStoneViewModel(app)
        val parcelCollector = launch { vm.allParcels.collect {} }
        val stopCollector = launch { vm.stopsWithParcels.collect {} }
        try {
            Shadows.shadowOf(app.mainLooper).idle()

            vm.saveScannedParcel(
                code39 = "ab12345",
                parcelName = "Corso Francia 50, 10143 Torino TO",
                parcelType = "PACCO",
                inTrunk = true,
                recipientName = "Elena Conti",
                phoneNumber = "3481122334",
                details = "Interno 4",
                ambiguousPositions = "",
                addToActiveRoute = true
            )
            awaitUiCondition { vm.allParcels.value.any { it.code39 == "AB12345" } }

            val savedParcel = vm.allParcels.value.first { it.code39 == "AB12345" }
            assertEquals("Corso Francia 50, 10143 Torino TO", savedParcel.parcelName)
            assertEquals("Elena Conti", savedParcel.recipientName)
            assertEquals("3481122334", savedParcel.phoneNumber)
            assertEquals("Interno 4", savedParcel.details)
            assertTrue(savedParcel.inTrunk)
            assertNotNull(savedParcel.stopId)

            vm.saveScannedParcel(
                existingParcelId = savedParcel.id,
                code39 = "AB12345",
                parcelName = "Corso Francia 50, 10143 Torino TO",
                parcelType = "RACCOMANDATA",
                inTrunk = true,
                recipientName = "Elena Conti-Verdi",
                phoneNumber = "3495566778",
                details = "Citofono 12",
                ambiguousPositions = "",
                addToActiveRoute = true
            )
            awaitUiCondition {
                vm.allParcels.value.any { it.id == savedParcel.id && it.recipientName == "Elena Conti-Verdi" }
            }

            val updatedParcel = vm.allParcels.value.first { it.id == savedParcel.id }
            assertEquals("RACCOMANDATA", updatedParcel.parcelType)
            assertFalse(updatedParcel.inTrunk)
            assertEquals("3495566778", updatedParcel.phoneNumber)
            assertEquals("Citofono 12", updatedParcel.details)

            awaitUiCondition {
                vm.stopsWithParcels.value.any { it.stop.id == updatedParcel.stopId && it.stop.recipientName == "Elena Conti-Verdi" }
            }
            val syncedStop = vm.stopsWithParcels.value.first { it.stop.id == updatedParcel.stopId }.stop
            assertEquals("3495566778", syncedStop.phoneNumber)
            assertEquals("Citofono 12", syncedStop.notes)
        } finally {
            parcelCollector.cancel()
            stopCollector.cancel()
        }
    }
}
