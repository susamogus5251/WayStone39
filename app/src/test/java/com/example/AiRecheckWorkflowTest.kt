package com.example

import android.app.Application
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.WayStoneDatabase
import com.example.data.local.WayStoneRepository
import com.example.ui.WayStoneViewModel
import com.example.ui.screens.CodesScreen
import com.example.ui.screens.ScannerCode39Screen
import com.example.ui.theme.WayStoneTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AiRecheckWorkflowTest {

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
    fun repository_supportsFlaggingAnyStopAndClearingFlags() = runBlocking {
        val route = repository.ensureInitialRoute()

        val foundStopId = repository.addOrMergeStopWithParcel(
            routeId = route.id,
            address = "Via Roma 10, Torino",
            recipientName = "Mario Rossi",
            phoneNumber = "",
            code39 = "1234567890123",
            parcelType = "PACCO",
            inTrunk = false,
            details = "Citofono 1",
            ambiguousPositions = "",
            latitude = 45.0703,
            longitude = 7.6869,
            needsAiRecheck = false
        )
        val unfoundStopId = repository.addOrMergeStopWithParcel(
            routeId = route.id,
            address = "",
            recipientName = "",
            phoneNumber = "",
            code39 = "",
            parcelType = "PACCO",
            inTrunk = false,
            details = "",
            ambiguousPositions = "",
            needsAiRecheck = false,
            createParcelWhenNoCode = true
        )

        val foundStop = repository.getStopById(foundStopId)!!
        assertFalse(foundStop.needsAiRecheck)
        repository.toggleStopAiRecheckFlag(foundStop)
        assertTrue(repository.getStopById(foundStopId)!!.needsAiRecheck)

        val newlyFlagged = repository.flagUnfoundStopsForAiRecheck(route.id)
        assertEquals(1, newlyFlagged)
        assertTrue(repository.getStopById(unfoundStopId)!!.needsAiRecheck)
        assertTrue(repository.getStopById(foundStopId)!!.needsAiRecheck)

        repository.clearAllAiRecheckFlags(route.id)
        assertFalse(repository.getStopById(foundStopId)!!.needsAiRecheck)
        assertFalse(repository.getStopById(unfoundStopId)!!.needsAiRecheck)
    }

    @Test
    fun scannerScreen_hidesGlobalAutoAiSwitchAndShowsPerDraftButton() {
        val vm = WayStoneViewModel(app)
        vm.updateScannerDraft {
            it.copy(
                isEditorOpen = true,
                code39 = "AA123456789IT",
                addressName = "Via Garibaldi 18, Torino"
            )
        }
        composeRule.setContent {
            WayStoneTheme(darkTheme = false) {
                ScannerCode39Screen(viewModel = vm)
            }
        }
        composeRule.onNodeWithTag("auto_ai_fallback_switch").assertDoesNotExist()
        composeRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("scanner_retry_ai_button"))
        composeRule.onNodeWithTag("scanner_retry_ai_button").assertExists()
    }

    @Test
    fun codesScreen_showsDedicatedRetryAiButtonPerCodeCard() {
        val singletonRepo = WayStoneRepository(WayStoneDatabase.getInstance(app), app)
        val (parcelId1, parcelId2) = runBlocking {
            val route = singletonRepo.ensureInitialRoute()
            val uniqueA = "CD${(System.nanoTime() % 1_000_000_000L)}A"
            val uniqueB = "CD${(System.nanoTime() % 1_000_000_000L)}B"
            singletonRepo.addOrMergeStopWithParcel(
                routeId = route.id,
                address = "Via Po 15, Torino",
                recipientName = "Marco Verdi",
                phoneNumber = "",
                code39 = uniqueA,
                parcelType = "PACCO",
                inTrunk = false,
                details = "",
                ambiguousPositions = ""
            )
            singletonRepo.addOrMergeStopWithParcel(
                routeId = route.id,
                address = "",
                recipientName = "Elena Neri",
                phoneNumber = "",
                code39 = uniqueB,
                parcelType = "RACCOMANDATA",
                inTrunk = false,
                details = "",
                ambiguousPositions = ""
            )
            val all = singletonRepo.allParcels.first()
            val id1 = all.first { it.code39 == uniqueA }.id
            val id2 = all.first { it.code39 == uniqueB }.id
            id1 to id2
        }

        val vm = WayStoneViewModel(app)
        composeRule.setContent {
            WayStoneTheme(darkTheme = false) {
                CodesScreen(viewModel = vm, onNavigateToScanner = {})
            }
        }

        composeRule.waitUntil(timeoutMillis = 5000) {
            runCatching {
                composeRule.onAllNodes(hasScrollAction()).onFirst()
                    .performScrollToNode(hasTestTag("retry_parcel_ai_button_$parcelId1"))
                composeRule.onNodeWithTag("retry_parcel_ai_button_$parcelId1").assertExists()
                composeRule.onAllNodes(hasScrollAction()).onFirst()
                    .performScrollToNode(hasTestTag("retry_parcel_ai_button_$parcelId2"))
                composeRule.onNodeWithTag("retry_parcel_ai_button_$parcelId2").assertExists()
                true
            }.getOrDefault(false)
        }
    }

    @Test
    fun routeScreen_allowsFlaggingLocatedStopAndShowsBanner() {
        val singletonRepo = WayStoneRepository(WayStoneDatabase.getInstance(app), app)
        val stopId = runBlocking {
            val route = singletonRepo.ensureInitialRoute()
            singletonRepo.addOrMergeStopWithParcel(
                routeId = route.id,
                address = "Corso Vittorio Emanuele 12, Torino",
                recipientName = "Laura Bianchi",
                phoneNumber = "",
                code39 = "9876543210123",
                parcelType = "PACCO",
                inTrunk = false,
                details = "Scala B",
                ambiguousPositions = "",
                latitude = 45.0631,
                longitude = 7.6789,
                needsAiRecheck = false
            )
        }
        val vm = WayStoneViewModel(app)
        composeRule.setContent {
            WayStoneTheme(darkTheme = false) {
                com.example.ui.screens.RouteScreen(
                    viewModel = vm,
                    onNavigateToScanner = {}
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 5000) {
            runCatching {
                composeRule.onNode(hasScrollAction())
                    .performScrollToNode(hasTestTag("recheck_stop_ai_button_$stopId"))
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("recheck_stop_ai_button_$stopId").assertExists()
        composeRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("flag_stop_ai_button_$stopId"))
        composeRule.onNodeWithTag("flag_stop_ai_button_$stopId").performClick()

        composeRule.waitUntil(timeoutMillis = 5000) {
            runCatching {
                composeRule.onNode(hasScrollAction())
                    .performScrollToNode(hasTestTag("route_ai_recheck_banner"))
                composeRule.onNodeWithTag("recheck_flagged_ai_button").assertExists()
                true
            }.getOrDefault(false)
        }
    }

    @Test
    fun scannerScreen_shortcutAndSaveButtonRouteUserToCodesTab() {
        val vm = WayStoneViewModel(app)
        var codesNavCount = 0
        var routeNavCount = 0

        vm.updateScannerDraft {
            it.copy(
                isEditorOpen = true,
                code39 = "8800112233445",
                addressName = "Via Garibaldi 42, 10122 Torino TO"
            )
        }

        composeRule.setContent {
            WayStoneTheme(darkTheme = false) {
                ScannerCode39Screen(
                    viewModel = vm,
                    onNavigateToCodes = { codesNavCount++ },
                    onNavigateToRoute = { routeNavCount++ }
                )
            }
        }

        composeRule.onNodeWithTag("scanner_go_to_codes_button").assertExists().performClick()
        assertEquals(1, codesNavCount)

        composeRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("save_code39_button"))
        composeRule.onNodeWithTag("save_code39_button").performClick()
        assertEquals(2, codesNavCount)
        assertEquals(0, routeNavCount)
    }
}
