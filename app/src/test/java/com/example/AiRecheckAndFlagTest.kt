package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import com.example.data.local.AddressNormalizer
import com.example.data.local.PreferencesRepository
import com.example.data.local.WayStoneDatabase
import com.example.data.local.WayStoneRepository
import com.example.ui.components.ScanImageInspectorDialog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AiRecheckAndFlagTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private lateinit var db: WayStoneDatabase
    private lateinit var repository: WayStoneRepository

    @Before
    fun setupDb() {
        db = Room.inMemoryDatabaseBuilder(
            context,
            WayStoneDatabase::class.java
        )
            .allowMainThreadQueries()
            .build()
        repository = WayStoneRepository(db, context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun stopAiFlagging_toggleBatchFlagUnfoundAndClearWorkInRepository() = runBlocking {
        val route = repository.ensureInitialRoute()
        val foundStopId = repository.addOrMergeStopWithParcel(
            routeId = route.id,
            address = "Via Roma 10, 10121 Torino TO",
            recipientName = "Mario Rossi",
            phoneNumber = "",
            code39 = "1112223334445",
            parcelType = "PACCO",
            inTrunk = false,
            details = "",
            ambiguousPositions = "",
            latitude = 45.0703,
            longitude = 7.6869,
            needsAiRecheck = false
        )
        val unfoundStopId = repository.addOrMergeStopWithParcel(
            routeId = route.id,
            address = "",
            recipientName = "Elena Verdi",
            phoneNumber = "",
            code39 = "5556667778889",
            parcelType = "PACCO",
            inTrunk = false,
            details = "",
            ambiguousPositions = "",
            latitude = null,
            longitude = null,
            needsAiRecheck = false
        )

        val unfoundFlagged = repository.flagUnfoundStopsForAiRecheck(route.id)
        assertEquals(1, unfoundFlagged)

        val foundAfterBatch = repository.getStopById(foundStopId)!!
        val unfoundAfterBatch = repository.getStopById(unfoundStopId)!!
        assertFalse(foundAfterBatch.needsAiRecheck)
        assertTrue(unfoundAfterBatch.needsAiRecheck)

        // User manually flags a located stop too
        repository.toggleStopAiRecheckFlag(foundAfterBatch)
        assertTrue(repository.getStopById(foundStopId)!!.needsAiRecheck)

        repository.clearAllAiRecheckFlags(route.id)
        assertFalse(repository.getStopById(foundStopId)!!.needsAiRecheck)
        assertFalse(repository.getStopById(unfoundStopId)!!.needsAiRecheck)
    }

    @Test
    fun learnedArchive_matchesCivicSuffixVariantWhenBaseAddressIsSaved() = runBlocking {
        repository.saveLearnedCoordinate(
            address = "Via Garibaldi 12, 10122 Torino TO",
            latitude = 45.0725,
            longitude = 7.6815,
            source = "MANUAL_PIN"
        )

        val suffixMatch = repository.findLearnedCoordinate("Via Garibaldi 12/A, 10122 Torino TO")
        assertNotNull(suffixMatch)
        assertEquals(45.0725, suffixMatch!!.latitude, 1e-4)
        assertEquals(7.6815, suffixMatch.longitude, 1e-4)

        val suffixedKey = AddressNormalizer.normalizeKey("Via Garibaldi 12/A, 10122 Torino TO")
        assertEquals("via garibaldi 12 10122 torino to", AddressNormalizer.stripCivicSuffixFromKey(suffixedKey))
    }

    @Test
    fun preferencesRepository_persistsAutoAiFallbackToggle() = runBlocking {
        val prefsRepo = PreferencesRepository(context)
        assertFalse(prefsRepo.preferencesFlow.first().autoAiFallbackOnMissingAddress)
        prefsRepo.setAutoAiFallbackOnMissingAddress(true)
        assertTrue(prefsRepo.preferencesFlow.first().autoAiFallbackOnMissingAddress)
        prefsRepo.setAutoAiFallbackOnMissingAddress(false)
        assertFalse(prefsRepo.preferencesFlow.first().autoAiFallbackOnMissingAddress)
    }

    @Test
    fun scanImageInspectorDialog_displaysAiRetryButtonAndInvokesCallback() {
        var retryClicks = 0
        var dismissClicks = 0

        composeRule.setContent {
            MaterialTheme {
                ScanImageInspectorDialog(
                    imagePath = "",
                    initialAddress = "Via Roma 12, Torino",
                    initialRecipient = "Giulia Bianchi",
                    initialPhone = "",
                    initialDetails = "",
                    isOnline = true,
                    isRecheckingAi = false,
                    onRetryWithAi = { retryClicks++ },
                    onSaveCorrections = { _, _, _, _, _, _, _, _, _ -> },
                    onDismiss = { dismissClicks++ }
                )
            }
        }

        composeRule.onNodeWithTag("scan_inspector_ai_retry_button")
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, retryClicks)
        assertEquals(1, dismissClicks)
    }
}
