package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.WayStoneAiService
import com.example.data.local.WayStoneDatabase
import com.example.data.local.WayStoneRepository
import com.example.navigation.RouteReoptimizeOutcome
import com.example.navigation.RouteReoptimizer
import com.example.ui.WayStoneViewModel
import com.example.ui.screens.RouteScreen
import com.example.ui.theme.WayStoneTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RouteReoptimizerAndRecoveryTest {

    @get:Rule
    val composeRule = createComposeRule()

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

    @Test
    fun routeReoptimizer_fromCurrentPosition_ordersPendingFromUserCoordsAndPreservesDeliveredStops() = runBlocking {
        val initialRoute = repository.ensureInitialRoute().copy(
            startAddress = "Deposito Nord",
            startLat = 45.1200,
            startLng = 7.6800
        )
        repository.updateRoute(initialRoute)

        // Delivered stop should remain delivered and excluded from pending optimization order
        val deliveredId = repository.addOrMergeStopWithParcel(
            routeId = initialRoute.id,
            address = "Via Milano 10, Torino",
            recipientName = "Giulio Neri",
            phoneNumber = "",
            code39 = "1111111111111",
            parcelType = "PACCO",
            inTrunk = false,
            details = "",
            ambiguousPositions = "",
            latitude = 45.0850,
            longitude = 7.6850
        )
        val deliveredStop = repository.getStopById(deliveredId)!!
        db.deliveryStopDao().updateStop(
            deliveredStop.copy(isDelivered = true, deliveredAt = 1_700_000_000_000L)
        )

        // Far North pending stop (close to original startLat/startLng, far from current GPS)
        val farNorthStopId = repository.addOrMergeStopWithParcel(
            routeId = initialRoute.id,
            address = "Via Stradella 200, Torino",
            recipientName = "Anna Verdi",
            phoneNumber = "",
            code39 = "2222222222222",
            parcelType = "PACCO",
            inTrunk = false,
            details = "",
            ambiguousPositions = "",
            latitude = 45.1150,
            longitude = 7.6810
        )

        // Near South pending stop (very close to driver's current wrong-turn GPS position)
        val nearSouthStopId = repository.addOrMergeStopWithParcel(
            routeId = initialRoute.id,
            address = "Corso Unione Sovietica 500, Torino",
            recipientName = "Marco Blu",
            phoneNumber = "",
            code39 = "3333333333333",
            parcelType = "PACCO",
            inTrunk = false,
            details = "",
            ambiguousPositions = "",
            latitude = 45.0120,
            longitude = 7.6410
        )

        val outcome = RouteReoptimizer.optimizeOrReoptimize(
            context = app,
            repository = repository,
            aiService = WayStoneAiService(),
            route = initialRoute,
            isOnline = false,
            personalApiKey = "",
            userLat = 45.0100,
            userLng = 7.6400,
            fromCurrentPosition = true,
            activeStopFallback = null
        )

        assertTrue(outcome is RouteReoptimizeOutcome.Success)
        val success = outcome as RouteReoptimizeOutcome.Success
        assertEquals(2, success.updatedPendingStops.size)
        assertEquals(nearSouthStopId, success.updatedPendingStops.first().id)
        assertEquals(farNorthStopId, success.updatedPendingStops.last().id)
        assertEquals(nearSouthStopId, success.nextTargetStop?.id)

        // Delivered stop stays delivered in DB
        val reloadedDelivered = repository.getStopById(deliveredId)!!
        assertTrue(reloadedDelivered.isDelivered)
        assertNotNull(reloadedDelivered.deliveredAt)
    }

    @Test
    fun repository_reenableStop_clearsDeliveredAndTimestamp() = runBlocking {
        val route = repository.ensureInitialRoute()
        val stopId = repository.addOrMergeStopWithParcel(
            routeId = route.id,
            address = "Via Po 15, Torino",
            recipientName = "Luca Rossi",
            phoneNumber = "",
            code39 = "4444444444444",
            parcelType = "PACCO",
            inTrunk = false,
            details = "",
            ambiguousPositions = "",
            latitude = 45.0670,
            longitude = 7.6930
        )
        val created = repository.getStopById(stopId)!!
        db.deliveryStopDao().updateStop(created.copy(isDelivered = true, deliveredAt = 1_700_000_000_000L))
        assertTrue(repository.getStopById(stopId)!!.isDelivered)

        val restored = repository.reenableStop(stopId)
        assertNotNull(restored)
        assertFalse(restored!!.isDelivered)
        assertNull(restored.deliveredAt)
        assertFalse(repository.getStopById(stopId)!!.isDelivered)
    }

    @Test
    fun routeScreen_showsReoptimizeAndReenableControlsAndRestoresViaPicker() {
        val singletonDb = WayStoneDatabase.getInstance(app)
        val singletonRepo = WayStoneRepository(singletonDb, app)

        val (pendingStopId, deliveredStop1Id, deliveredStop2Id) = runBlocking {
            withContext(Dispatchers.IO) {
                singletonDb.clearAllTables()
                val route = singletonRepo.ensureInitialRoute()
            val pId = singletonRepo.addOrMergeStopWithParcel(
                routeId = route.id,
                address = "Via Roma 22, Torino",
                recipientName = "Elena Viola",
                phoneNumber = "",
                code39 = "5555555555551",
                parcelType = "PACCO",
                inTrunk = false,
                details = "",
                ambiguousPositions = "",
                latitude = 45.0703,
                longitude = 7.6869
            )
            val d1 = singletonRepo.addOrMergeStopWithParcel(
                routeId = route.id,
                address = "Via Nizza 90, Torino",
                recipientName = "Paolo Gialli",
                phoneNumber = "",
                code39 = "5555555555552",
                parcelType = "PACCO",
                inTrunk = false,
                details = "",
                ambiguousPositions = "",
                latitude = 45.0520,
                longitude = 7.6750
            )
            val d2 = singletonRepo.addOrMergeStopWithParcel(
                routeId = route.id,
                address = "Corso Francia 180, Torino",
                recipientName = "Sara Rosa",
                phoneNumber = "",
                code39 = "5555555555553",
                parcelType = "PACCO",
                inTrunk = false,
                details = "",
                ambiguousPositions = "",
                latitude = 45.0760,
                longitude = 7.6400
            )
            singletonDb.deliveryStopDao().updateStop(
                singletonRepo.getStopById(d1)!!.copy(isDelivered = true, deliveredAt = 1000L)
            )
            singletonDb.deliveryStopDao().updateStop(
                singletonRepo.getStopById(d2)!!.copy(isDelivered = true, deliveredAt = 2000L)
            )
                Triple(pId, d1, d2)
            }
        }

        val vm = WayStoneViewModel(app)
        composeRule.setContent {
            WayStoneTheme(darkTheme = false) {
                RouteScreen(
                    viewModel = vm,
                    onNavigateToScanner = {}
                )
            }
        }

        // Scroll to NavigationAndVoiceControlBar recovery controls
        composeRule.waitUntil(timeoutMillis = 5000) {
            runCatching {
                composeRule.onNode(hasScrollAction())
                    .performScrollToNode(hasTestTag("reoptimize_from_here_button"))
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("reoptimize_from_here_button").assertIsDisplayed()
        composeRule.onNodeWithTag("control_reenable_stop_button").assertIsDisplayed()

        // Verify per-card "Riattiva fermata" button is rendered for delivered stop
        composeRule.waitUntil(timeoutMillis = 5000) {
            runCatching {
                composeRule.onNode(hasScrollAction())
                    .performScrollToNode(hasTestTag("reenable_stop_button_$deliveredStop1Id"))
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("reenable_stop_button_$deliveredStop1Id").assertExists()

        // Scroll back to top controls and tap "Riattiva (2)" to open picker dialog
        composeRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("control_reenable_stop_button"))
        composeRule.onNodeWithTag("control_reenable_stop_button").performClick()

        composeRule.onNodeWithTag("reenable_stop_picker_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("picker_reenable_stop_$deliveredStop2Id").performClick()
        composeRule.waitForIdle()
        assertTrue(
            composeRule.onAllNodes(hasTestTag("reenable_stop_picker_dialog"))
                .fetchSemanticsNodes()
                .isEmpty()
        )

        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.waitForIdle()
            runBlocking {
                singletonRepo.getStopById(deliveredStop2Id)?.isDelivered == false &&
                    singletonRepo.getStopById(pendingStopId)?.isDelivered == false
            }
        }
        assertFalse(runBlocking { singletonRepo.getStopById(deliveredStop2Id)!!.isDelivered })
    }
}
