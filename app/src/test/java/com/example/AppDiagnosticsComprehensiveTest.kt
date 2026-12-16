package com.example

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.database.sqlite.SQLiteException
import android.graphics.Bitmap
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.ai.WayStoneAiService
import com.example.crash.WayStoneCrashReporter
import com.example.auth.LoginRequiredForAiDialog
import com.example.data.local.DeliveryStopEntity
import com.example.data.local.IcyRoadEntity
import com.example.data.local.LearnedAddressEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.ScanImageStorage
import com.example.data.local.ScannedParcelEntity
import com.example.data.local.WayStoneDatabase
import com.example.data.local.WayStoneRepository
import com.example.ui.NavSection
import com.example.ui.StopWithParcels
import com.example.ui.WayStoneViewModel
import com.example.ui.components.CrashRecoveryDialog
import com.example.ui.components.CreditsDisclaimerDialog
import com.example.ui.components.InAppMapPreview
import com.example.ui.components.LearnedArchiveDialog
import com.example.ui.screens.CodesScreen
import com.example.ui.screens.HistoryAnalyticsScreen
import com.example.ui.screens.IcyRoadsScreen
import com.example.ui.screens.RouteScreen
import com.example.ui.screens.ScannerCode39Screen
import com.example.ui.theme.WayStoneTheme
import com.example.util.Code39Encoder
import com.example.util.VoiceCommand
import com.example.util.VoiceNavigationHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONException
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
import java.io.File
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppDiagnosticsComprehensiveTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var db: WayStoneDatabase
    private lateinit var repository: WayStoneRepository

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        WayStoneCrashReporter.resetForTest(app)
        db = Room.inMemoryDatabaseBuilder(app, WayStoneDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = WayStoneRepository(db, app)
    }

    @After
    fun tearDown() {
        WayStoneCrashReporter.resetForTest(app)
        db.close()
    }

    // --- 1. Crash Reporter & First-Launch Recovery Diagnostics ---

    @Test
    fun crashReporter_uncaughtHandlerPersistsSynchronouslyAndDelegates() {
        var delegatedCalled = false
        var delegatedThrowable: Throwable? = null
        val previousHandler = Thread.UncaughtExceptionHandler { _, e ->
            delegatedCalled = true
            delegatedThrowable = e
        }

        val original = Thread.getDefaultUncaughtExceptionHandler()
        try {
            Thread.setDefaultUncaughtExceptionHandler(previousHandler)
            WayStoneCrashReporter.install(app)
            WayStoneCrashReporter.recordScreen("SCANNER")
            WayStoneCrashReporter.recordAction("Scansione batch galleria (5 foto)")

            val testCrash = OutOfMemoryError("bitmap 8192x8192 allocation failed")
            Thread.getDefaultUncaughtExceptionHandler()
                ?.uncaughtException(Thread.currentThread(), testCrash)

            assertTrue("Previous uncaught handler must still be notified", delegatedCalled)
            assertEquals(testCrash, delegatedThrowable)

            val saved = WayStoneCrashReporter.peekPendingCrash(app)
            assertNotNull("Crash report must be persisted synchronously", saved)
            assertEquals("OutOfMemoryError", saved!!.exceptionClass)
            assertEquals("SCANNER", saved.lastScreen)
            assertEquals("Scansione batch galleria (5 foto)", saved.lastAction)
            assertTrue(saved.userExplanation.contains("Memoria esaurita", ignoreCase = true))
            assertTrue(saved.technicalDetails.contains("OutOfMemoryError"))

            WayStoneCrashReporter.clearPendingCrash(app)
            assertNull(WayStoneCrashReporter.peekPendingCrash(app))
        } finally {
            WayStoneCrashReporter.resetForTest(app)
            Thread.setDefaultUncaughtExceptionHandler(original)
        }
    }

    @Test
    fun crashReporter_explainsAllMajorExceptionCategoriesInPlainItalian() {
        val cases = listOf(
            OutOfMemoryError("heap") to "Memoria esaurita",
            SecurityException("CAMERA denied") to "Permesso mancante",
            SQLiteException("too many SQL variables") to "archivio locale",
            WindowManager.BadTokenException("token invalid") to "widget flottante",
            UnknownHostException("github.com") to "Connessione di rete",
            JSONException("Unterminated string") to "Dati non validi",
            IllegalStateException("Camera closed prematurely") to "fotocamera",
            IllegalStateException("State machine invalid transition") to "stato imprevisto"
        )

        WayStoneCrashReporter.recordScreen("ROUTE")
        WayStoneCrashReporter.recordAction("Test diagnostico")
        cases.forEach { (throwable, expectedSnippet) ->
            val explanation = WayStoneCrashReporter.buildUserExplanation(throwable)
            assertTrue(
                "Expected '$expectedSnippet' in explanation '$explanation' for ${throwable::class.java.simpleName}",
                explanation.contains(expectedSnippet, ignoreCase = true)
            )
            assertTrue("Explanation should include section name", explanation.contains("Giro"))
        }
    }

    @Test
    fun crashRecoveryDialog_displaysExplanationCopiesAndDismissesOnce() {
        WayStoneCrashReporter.recordScreen("CODES")
        WayStoneCrashReporter.recordAction("Esportazione PNG")
        val report = WayStoneCrashReporter.recordCrashSync(
            app,
            RuntimeException("Impossibile scrivere file PNG temporaneo")
        )
        var visible by mutableStateOf(true)
        var dismissedCount = 0

        composeRule.setContent {
            WayStoneTheme(darkTheme = false) {
                if (visible) {
                    CrashRecoveryDialog(
                        report = report,
                        onDismiss = {
                            WayStoneCrashReporter.clearPendingCrash(app)
                            visible = false
                            dismissedCount++
                        }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("crash_recovery_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("crash_recovery_explanation_text")
            .assertTextContains("Chiusura inaspettata", substring = true)

        composeRule.onNodeWithTag("crash_recovery_toggle_technical").performClick()
        composeRule.onNodeWithTag("crash_recovery_toggle_technical")
            .assertTextContains("Nascondi", substring = true)
        assertTrue(
            composeRule.onAllNodesWithText("RuntimeException", substring = true)
                .fetchSemanticsNodes().size >= 2
        )

        composeRule.onNodeWithTag("crash_recovery_copy_button").performClick()
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clipText = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue(clipText.contains("WayStone39"))
        assertTrue(clipText.contains("CODES"))

        composeRule.onNodeWithTag("crash_recovery_dismiss_button").performClick()
        assertEquals(1, dismissedCount)
        assertNull(WayStoneCrashReporter.peekPendingCrash(app))
        assertTrue(composeRule.onAllNodesWithTag("crash_recovery_dialog").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun mainActivity_firstLaunchAfterCrashShowsDialogOnlyOnce() {
        WayStoneCrashReporter.recordScreen("SCANNER")
        WayStoneCrashReporter.recordAction("Scansione videocamera live")
        WayStoneCrashReporter.recordCrashSync(
            app,
            IllegalStateException("Preview surface detached")
        )

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitUntil(timeoutMillis = 8_000L) {
                composeRule.onAllNodesWithTag("crash_recovery_dialog")
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
            composeRule.onNodeWithTag("crash_recovery_explanation_text")
                .assertTextContains("Preview surface detached", substring = true)
            composeRule.onNodeWithTag("crash_recovery_dismiss_button").performClick()
            composeRule.waitForIdle()
            assertNull(
                "Pending crash report must be cleared once dismissed",
                WayStoneCrashReporter.peekPendingCrash(app)
            )
        }

        // Second launch must NOT display the crash dialog again
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitForIdle()
            assertTrue(
                "Crash recovery dialog must not reappear on clean next launch",
                composeRule.onAllNodesWithTag("crash_recovery_dialog").fetchSemanticsNodes().isEmpty()
            )
        }
    }

    // --- 2. Database, SQLite Limits & Storage Diagnostics ---

    @Test
    fun repository_bulkDeleteOver1000ParcelsSucceedsViaChunking() = runBlocking {
        val insertedIds = mutableListOf<Long>()
        val scanDir = ScanImageStorage.imageDir(app).apply { mkdirs() }
        val dummyFile = File(scanDir, "ws_test_bulk.jpg").apply { writeText("img") }

        repeat(1050) { idx ->
            val id = repository.insertStandaloneParcel(
                ScannedParcelEntity(
                    routeId = null,
                    code39 = "BULK${idx.toString().padStart(5, '0')}",
                    parcelName = "Via Test $idx, Torino",
                    parcelType = if (idx % 2 == 0) "PACCO" else "RACCOMANDATA",
                    dayKey = WayStoneRepository.todayKey(),
                    scanImagePath = if (idx == 0) dummyFile.absolutePath else ""
                )
            )
            insertedIds.add(id)
        }

        repository.deleteParcelsByIds(insertedIds)
        val remaining = repository.allParcels.first()
        assertEquals(0, remaining.size)
        assertFalse("Associated snapshot file should be cleaned after bulk delete", dummyFile.exists())
    }

    @Test
    fun repository_historyArchiveAndMigration7To8DropContactsCleanly() = runBlocking {
        val routeId = repository.createAndActivateRoute(
            name = "Giro Diagnostico",
            startAddress = "Via Roma 1, Torino",
            endAddress = "Via Po 10, Torino",
            avgStopMinutes = 5
        )
        repository.addOrMergeStopWithParcel(
            routeId = routeId,
            address = "Corso Francia 20, Torino",
            recipientName = "Luca Bianchi",
            code39 = "WS390001122",
            parcelType = "PACCO",
            inTrunk = true,
            details = "Citofono 4",
            ambiguousPositions = "",
            latitude = 45.075,
            longitude = 7.655
        )

        val activeRoute = repository.currentRoute.first()!!
        val archived = repository.archiveRouteToHistory(activeRoute)
        assertNotNull(archived)
        assertEquals(1, archived!!.totalDeliveries)
        assertEquals(1, archived.pacchiCount)
        assertEquals(1, repository.allHistory.first().size)

        // Verify v7 -> v8 SQLite migration drops phone_contacts, removes phoneNumber columns, and keeps rows intact
        val migrationDbName = "waystone_migration_7_8_test.db"
        app.deleteDatabase(migrationDbName)
        val dbFile = app.getDatabasePath(migrationDbName)
        dbFile.parentFile?.mkdirs()
        val legacySql = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        legacySql.use { sql ->
            sql.execSQL("CREATE TABLE IF NOT EXISTS `courier_routes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `startAddress` TEXT NOT NULL, `startLat` REAL, `startLng` REAL, `endAddress` TEXT NOT NULL, `endLat` REAL, `endLng` REAL, `isActive` INTEGER NOT NULL, `isArchived` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `archivedAt` INTEGER, `avgStopMinutes` INTEGER NOT NULL, `estimatedDriveMinutes` INTEGER NOT NULL, `optimizationSummary` TEXT NOT NULL, `mapsSourcesJson` TEXT NOT NULL, `routePolylineJson` TEXT NOT NULL, `lastOptimizedAt` INTEGER NOT NULL)")
            sql.execSQL("CREATE INDEX IF NOT EXISTS `idx_courier_routes_archived_active` ON `courier_routes` (`isArchived`, `isActive`)")
            sql.execSQL("CREATE TABLE IF NOT EXISTS `delivery_stops` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `routeId` INTEGER NOT NULL, `orderIndex` INTEGER NOT NULL, `address` TEXT NOT NULL, `recipientName` TEXT NOT NULL, `phoneNumber` TEXT NOT NULL, `latitude` REAL, `longitude` REAL, `isAddressFound` INTEGER NOT NULL, `isDelivered` INTEGER NOT NULL, `deliveredAt` INTEGER, `mapsSourceUri` TEXT NOT NULL, `mapsSourceTitle` TEXT NOT NULL, `iceWarning` TEXT NOT NULL, `notes` TEXT NOT NULL, `scanImagePath` TEXT NOT NULL, `needsAiRecheck` INTEGER NOT NULL)")
            sql.execSQL("CREATE TABLE IF NOT EXISTS `scanned_parcels` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `routeId` INTEGER, `stopId` INTEGER, `code39` TEXT NOT NULL, `parcelName` TEXT NOT NULL, `parcelType` TEXT NOT NULL, `inTrunk` INTEGER NOT NULL, `recipientName` TEXT NOT NULL, `phoneNumber` TEXT NOT NULL, `details` TEXT NOT NULL, `ambiguousPositions` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `dayKey` TEXT NOT NULL, `scanImagePath` TEXT NOT NULL)")
            sql.execSQL("CREATE TABLE IF NOT EXISTS `phone_contacts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `phoneNumber` TEXT NOT NULL, `address` TEXT NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
            sql.execSQL("CREATE TABLE IF NOT EXISTS `icy_roads` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `pointA` TEXT NOT NULL, `pointB` TEXT NOT NULL, `notes` TEXT NOT NULL, `latA` REAL, `lngA` REAL, `latB` REAL, `lngB` REAL, `isActive` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `zoneType` TEXT NOT NULL, `brushRadiusMeters` REAL NOT NULL, `zonePointsJson` TEXT NOT NULL)")
            sql.execSQL("CREATE INDEX IF NOT EXISTS `idx_icy_roads_active` ON `icy_roads` (`isActive`)")
            sql.execSQL("CREATE TABLE IF NOT EXISTS `delivery_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `routeName` TEXT NOT NULL, `totalDeliveries` INTEGER NOT NULL, `pacchiCount` INTEGER NOT NULL, `raccomandateCount` INTEGER NOT NULL, `completedAt` INTEGER NOT NULL, `dayKey` TEXT NOT NULL)")
            sql.execSQL("CREATE INDEX IF NOT EXISTS `idx_delivery_history_day_completed` ON `delivery_history` (`dayKey`, `completedAt`)")
            sql.execSQL("CREATE TABLE IF NOT EXISTS `learned_addresses` (`normalizedKey` TEXT NOT NULL, `displayAddress` TEXT NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `recipientHint` TEXT NOT NULL, `source` TEXT NOT NULL, `correctionCount` INTEGER NOT NULL, `usageCount` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`normalizedKey`))")
            sql.execSQL("CREATE INDEX IF NOT EXISTS `idx_learned_addresses_updated` ON `learned_addresses` (`updatedAt`)")

            sql.execSQL("INSERT INTO `courier_routes` VALUES (1, 'Giro V7', 'Via Start 1', NULL, NULL, '', NULL, NULL, 1, 0, 1000, NULL, 4, 0, '', '', '', 0)")
            sql.execSQL("INSERT INTO `delivery_stops` VALUES (10, 1, 0, 'Via Roma 12, Torino', 'Giulia Bianchi', '3471234567', 45.07, 7.68, 1, 0, NULL, '', '', '', 'Scala B', '', 0)")
            sql.execSQL("INSERT INTO `scanned_parcels` VALUES (20, 1, 10, 'WS7890', 'Via Roma 12, Torino', 'PACCO', 1, 'Giulia Bianchi', '3471234567', 'Scala B', '', 1000, '2026-12-16', '')")
            sql.execSQL("INSERT INTO `phone_contacts` VALUES (1, 'Giulia Bianchi', '3471234567', 'Via Roma 12', '', 1000)")
            sql.version = 7
        }

        val migratedDb = Room.databaseBuilder(app, WayStoneDatabase::class.java, migrationDbName)
            .addMigrations(WayStoneDatabase.MIGRATION_7_8)
            .allowMainThreadQueries()
            .build()
        try {
            val migratedStops = migratedDb.deliveryStopDao().getStopsForRouteOnce(1L)
            assertEquals(1, migratedStops.size)
            assertEquals("Via Roma 12, Torino", migratedStops.first().address)
            assertEquals("Giulia Bianchi", migratedStops.first().recipientName)
            assertEquals("Scala B", migratedStops.first().notes)

            val migratedParcels = migratedDb.scannedParcelDao().observeAllParcels().first()
            assertEquals(1, migratedParcels.size)
            assertEquals("WS7890", migratedParcels.first().code39)

            val writable = migratedDb.openHelper.writableDatabase
            writable.query("SELECT name FROM sqlite_master WHERE type='table' AND name='phone_contacts'").use { cursor ->
                assertFalse("phone_contacts table must be dropped in v8", cursor.moveToFirst())
            }
            writable.query("PRAGMA table_info(`delivery_stops`)").use { cursor ->
                val cols = mutableListOf<String>()
                while (cursor.moveToNext()) cols += cursor.getString(1)
                assertFalse("delivery_stops must not contain phoneNumber column", "phoneNumber" in cols)
            }
            writable.query("PRAGMA table_info(`scanned_parcels`)").use { cursor ->
                val cols = mutableListOf<String>()
                while (cursor.moveToNext()) cols += cursor.getString(1)
                assertFalse("scanned_parcels must not contain phoneNumber column", "phoneNumber" in cols)
            }
        } finally {
            migratedDb.close()
            app.deleteDatabase(migrationDbName)
        }
    }

    @Test
    fun preferencesRepository_persistsAndRecoversCleanly() = runBlocking {
        val repo = PreferencesRepository(app)
        repo.setUpdateSchedule(enabled = true, frequencyHours = 12, hour = 7, minute = 30)
        repo.setPersonalApiKey("uid_diag_test", "AIzaSyDiagnosticTestKey12345")
        val prefs = repo.preferencesFlow.first()
        assertTrue(prefs.autoUpdateEnabled)
        assertEquals(12, prefs.updateFrequencyHours)
        assertEquals(7, prefs.updateCheckHour)
        assertEquals(30, prefs.updateCheckMinute)
        assertEquals("AIzaSyDiagnosticTestKey12345", repo.observePersonalApiKey("uid_diag_test").first())
    }

    // --- 3. Scanner Barcode, Storage, Offline Routing & Voice Command Diagnostics ---

    @Test
    fun code39AndImageStorage_handleOversizedAndMalformedInputsSafely() {
        val clean = Code39Encoder.sanitizeCode39("ab*12?\$z")
        assertEquals("AB12\$Z", clean)
        val bars = Code39Encoder.encodeBars(clean)
        assertTrue(bars.isNotEmpty())

        val rendered = Code39Encoder.renderLabelBitmap(clean, "Destinatario Test", "Via Milano 5, Torino", "RACCOMANDATA")
        assertEquals(1080, rendered.width)
        assertEquals(560, rendered.height)
        val savedPath = ScanImageStorage.saveScanBitmap(app, rendered)
        rendered.recycle()

        assertNotNull(savedPath)
        assertTrue(ScanImageStorage.imageExists(savedPath!!))
        val decoded = ScanImageStorage.decodeBoundedBitmap(savedPath, maxDim = 400)
        assertNotNull(decoded)
        assertTrue(maxOf(decoded!!.width, decoded.height) <= 400)
        decoded.recycle()

        assertNull("Non-existent path must return null safely", ScanImageStorage.decodeBoundedBitmap("/does/not/exist.jpg"))
        ScanImageStorage.flushUnreferencedImages(app, emptySet())
        assertFalse(ScanImageStorage.imageExists(savedPath))
    }

    @Test
    fun offlineRoutingAndVoiceParser_processEdgeInputsSafely() = runBlocking {
        val ai = WayStoneAiService()
        val stops = listOf(
            DeliveryStopEntity(
                id = 1L,
                routeId = 1L,
                address = "Indirizzo da verificare",
                isAddressFound = false
            ),
            DeliveryStopEntity(
                id = 2L,
                routeId = 1L,
                address = "Via Po 30, Torino",
                latitude = 45.067,
                longitude = 7.694,
                isAddressFound = true
            ),
            DeliveryStopEntity(
                id = 3L,
                routeId = 1L,
                address = "Via Roma 5, Torino",
                latitude = 45.070,
                longitude = 7.686,
                isAddressFound = true
            )
        )
        val icy = listOf(
            IcyRoadEntity(
                id = 99L,
                pointA = "Ponte Ghiacciato Nord",
                pointB = "Ponte Ghiacciato Sud",
                latA = 45.068,
                lngA = 7.689,
                latB = 45.069,
                lngB = 7.691,
                isActive = true
            )
        )

        val result = ai.optimizeRoute(
            context = app,
            startAddress = "Partenza",
            startLat = 45.071,
            startLng = 7.684,
            endAddress = "",
            endLat = null,
            endLng = null,
            stops = stops,
            icyRoads = icy,
            isOnline = false,
            userLat = null,
            userLng = null,
            personalApiKey = ""
        )

        assertFalse(result.usedOnlineAi)
        assertEquals(3, result.orderedStops.size)
        // Unfound stop should stay at index 0 for manual pin review
        assertEquals(1L, result.orderedStops.first().stopId)
        assertFalse(result.orderedStops.first().isAddressFound)

        val voice = VoiceNavigationHelper(app) {}
        assertEquals(VoiceCommand.MarkDelivered, voice.parseCommand("consegna fatta"))
        assertEquals(VoiceCommand.NextStop, voice.parseCommand("prossima fermata"))
        assertEquals(VoiceCommand.PreviousStop, voice.parseCommand("fermata precedente"))
        assertEquals(VoiceCommand.CheckTrunk, voice.parseCommand("controlla baule"))
        assertEquals(VoiceCommand.RepeatStop, voice.parseCommand("ripeti indirizzo"))
        assertEquals(VoiceCommand.OpenMaps, voice.parseCommand("apri mappa"))
        assertEquals(VoiceCommand.PauseVoice, voice.parseCommand("stop voce"))
        voice.release()
    }

    // --- 4. Map Preview & All 5 Screens Compose Diagnostic Renders ---

    @Test
    fun inAppMapPreview_handlesNaNAndExtremeCoordinatesWithoutCrash() {
        val malformedStops = listOf(
            StopWithParcels(
                stop = DeliveryStopEntity(
                    id = 1L,
                    routeId = 1L,
                    address = "Corrotto NaN",
                    latitude = Double.NaN,
                    longitude = Double.POSITIVE_INFINITY,
                    isAddressFound = true
                ),
                parcels = emptyList()
            ),
            StopWithParcels(
                stop = DeliveryStopEntity(
                    id = 2L,
                    routeId = 1L,
                    address = "Via Roma 1, Torino",
                    latitude = 45.0703,
                    longitude = 7.6869,
                    isAddressFound = true
                ),
                parcels = emptyList()
            )
        )
        composeRule.setContent {
            WayStoneTheme(darkTheme = false) {
                Box(modifier = Modifier.size(340.dp)) {
                    InAppMapPreview(
                        stops = malformedStops,
                        icyRoads = listOf(
                            IcyRoadEntity(
                                id = 1L,
                                pointA = "Corso Bad Nord",
                                pointB = "Corso Bad Sud",
                                latA = Double.NaN,
                                lngA = 7.6,
                                latB = 45.0,
                                lngB = 7.7,
                                isActive = true
                            )
                        ),
                        startLat = Double.NaN,
                        startLng = Double.NaN,
                        endLat = 999.0,
                        endLng = 999.0,
                        userLocation = null,
                        isOnline = false,
                        isDarkTheme = false,
                        onCenterOnUserRequest = {},
                        routePolyline = listOf(Double.NaN to 7.6, 45.07 to 7.68),
                        routeVersion = 2L,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        composeRule.onNodeWithTag("map_zoom_in_button").performClick()
        composeRule.onNodeWithTag("map_zoom_out_button").performClick()
        composeRule.onNodeWithTag("map_center_user_button").performClick()
    }

    @Test
    fun allFiveScreens_renderCleanlyUnderViewModel() {
        assertEquals(5, NavSection.entries.size)
        val vm = WayStoneViewModel(app)
        var currentSection by mutableStateOf(NavSection.ROUTE)

        composeRule.setContent {
            WayStoneTheme(darkTheme = false) {
                Box(modifier = Modifier.fillMaxSize()) {
                    when (currentSection) {
                        NavSection.ROUTE -> RouteScreen(viewModel = vm, onNavigateToScanner = {})
                        NavSection.SCANNER -> ScannerCode39Screen(viewModel = vm, onEditorVisibilityChanged = {})
                        NavSection.CODES -> CodesScreen(viewModel = vm, onNavigateToScanner = {})
                        NavSection.ICY_ROADS -> IcyRoadsScreen(viewModel = vm)
                        NavSection.HISTORY -> HistoryAnalyticsScreen(viewModel = vm)
                    }
                }
            }
        }

        NavSection.entries.forEach { section ->
            composeRule.runOnIdle {
                currentSection = section
                vm.selectSection(section)
            }
            composeRule.waitForIdle()
        }
    }

    @Test
    fun learnedArchiveDialog_bottomCloseAlwaysVisibleAndPopulatedShowsClear() {
        var dismissed = false
        var entries by mutableStateOf<List<LearnedAddressEntity>>(emptyList())

        composeRule.setContent {
            WayStoneTheme(darkTheme = false) {
                LearnedArchiveDialog(
                    entries = entries,
                    lastMergeResult = null,
                    onExportArchive = {},
                    onShareArchive = {},
                    onImportArchives = { _, _ -> },
                    onDeleteEntry = {},
                    onClearAll = {},
                    onDismissMergeBanner = {},
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithTag("learned_archive_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("Chiudi").assertIsDisplayed()

        composeRule.runOnIdle {
            entries = listOf(
                LearnedAddressEntity(
                    normalizedKey = "viaroma10torino",
                    displayAddress = "Via Roma 10, Torino",
                    latitude = 45.07,
                    longitude = 7.68,
                    recipientHint = "Mario Rossi",
                    source = "MANUAL",
                    correctionCount = 1,
                    usageCount = 2
                )
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("learned_archive_list")
            .performScrollToNode(hasTestTag("learned_entry_card"))
        composeRule.onNodeWithTag("learned_entry_card").assertIsDisplayed()
        composeRule.onNodeWithTag("clear_learned_archive_button").assertIsDisplayed()
        composeRule.onNodeWithText("Chiudi").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun creditsDisclaimerDialog_andLoginRequiredDialog_bottomActionsDisplayedAndClickable() {
        var creditsDismissed by mutableStateOf(false)
        var loginDismissed by mutableStateOf(false)

        composeRule.setContent {
            WayStoneTheme(darkTheme = false) {
                if (!creditsDismissed) {
                    CreditsDisclaimerDialog(onDismiss = { creditsDismissed = true })
                } else if (!loginDismissed) {
                    LoginRequiredForAiDialog(
                        onAuthSuccess = {},
                        onDismiss = { loginDismissed = true }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("credits_disclaimer_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("close_credits_disclaimer_button")
            .assertIsDisplayed()
            .performClick()
        assertTrue(creditsDismissed)

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("login_required_ai_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("dismiss_login_required_dialog_button")
            .assertIsDisplayed()
            .performClick()
        assertTrue(loginDismissed)
    }
}
