package com.example

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.ai.RoadRoutingEngine
import com.example.data.local.DeliveryStopEntity
import com.example.data.local.IcyRoadEntity
import com.example.data.local.WayStoneDatabase
import com.example.data.local.WayStoneRepository
import com.example.ui.WayStoneViewModel
import com.example.ui.components.BlockedZoneDrawDialog
import com.example.ui.screens.IcyRoadsScreen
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
class DrawnBlockedZoneTest {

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
    fun encodeAndDecodeBrushStrokes_roundTripsValidPointsAndDropsInvalid() {
        val strokes = listOf(
            listOf(45.0703 to 7.6869, Double.NaN to 7.69, 45.0750 to 7.6920),
            listOf(99.0 to 7.70), // invalid latitude dropped
            listOf(45.0800 to 7.7000)
        )
        val encoded = RoadRoutingEngine.encodeBrushStrokes(strokes)
        val decoded = RoadRoutingEngine.decodeBrushStrokes(encoded)

        assertEquals(2, decoded.size)
        assertEquals(2, decoded[0].size)
        assertEquals(1, decoded[1].size)
        assertEquals(45.0703, decoded[0][0].first, 1e-6)
        assertEquals(7.6869, decoded[0][0].second, 1e-6)
    }

    @Test
    fun routingEngine_avoidsDrawnTerritoryRespectingBrushRadius() {
        // Painted territory centered between West (45.070, 7.680) and East (45.070, 7.700)
        val brushZone = IcyRoadEntity(
            pointA = "Zona boschiva chiusa",
            pointB = "Disegnata (2 punti)",
            notes = "Zona boschiva chiusa",
            latA = 45.0695,
            lngA = 7.6900,
            latB = 45.0705,
            lngB = 7.6900,
            isActive = true,
            zoneType = "BRUSH",
            brushRadiusMeters = 250.0,
            zonePointsJson = RoadRoutingEngine.encodeBrushStrokes(
                listOf(listOf(45.0695 to 7.6900, 45.0705 to 7.6900))
            )
        )

        assertTrue(RoadRoutingEngine.hasResolvableGeometry(brushZone))

        // Direct segment cutting through center conflicts with painted territory
        assertTrue(
            RoadRoutingEngine.segmentConflictsWithIcyRoad(
                45.0700, 7.6800,
                45.0700, 7.7000,
                brushZone
            )
        )

        // Segment passing well north (~1.1 km away) does NOT conflict
        assertFalse(
            RoadRoutingEngine.segmentConflictsWithIcyRoad(
                45.0800, 7.6800,
                45.0800, 7.7000,
                brushZone
            )
        )

        // Offline detour polyline should insert an intermediate bypass waypoint outside the painted zone
        val poly = RoadRoutingEngine.buildOfflineRoutePolyline(
            waypoints = listOf(45.0700 to 7.6800, 45.0700 to 7.7000),
            icyRoads = listOf(brushZone)
        )
        assertEquals(3, poly.size)
        val detour = poly[1]
        assertTrue(
            "Expected detour waypoint outside painted zone latitude/longitude",
            kotlin.math.abs(detour.first - 45.0700) > 0.002 || kotlin.math.abs(detour.second - 7.6900) > 0.002
        )

        // Stop placed inside painted territory receives zone warning
        val insideStop = DeliveryStopEntity(
            routeId = 1L,
            address = "Località Isolata",
            latitude = 45.0700,
            longitude = 7.6905,
            isAddressFound = true
        )
        val warning = RoadRoutingEngine.findStopIcyWarning(insideStop, listOf(brushZone))
        assertTrue(warning.contains("Zona boschiva chiusa"))
    }

    @Test
    fun migration6To7_addsBrushColumnsAndPreservesExistingIcyRoadRows() {
        val dbFile = app.getDatabasePath("migration_6_7_test.db")
        if (dbFile.exists()) dbFile.delete()

        val sqliteDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqliteDb.execSQL(
            """
            CREATE TABLE `icy_roads` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `pointA` TEXT NOT NULL,
                `pointB` TEXT NOT NULL,
                `notes` TEXT NOT NULL,
                `latA` REAL,
                `lngA` REAL,
                `latB` REAL,
                `lngB` REAL,
                `isActive` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        sqliteDb.execSQL(
            """
            INSERT INTO `icy_roads` (`pointA`, `pointB`, `notes`, `latA`, `lngA`, `latB`, `lngB`, `isActive`, `createdAt`)
            VALUES ('Colle Braida', 'Giaveno', 'Ghiaccio', 45.05, 7.33, 45.04, 7.35, 1, 1000)
            """.trimIndent()
        )
        sqliteDb.close()

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(app)
                .name(dbFile.name)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(6) {
                    override fun onCreate(db: SupportSQLiteDatabase) {}
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        val writable = helper.writableDatabase
        WayStoneDatabase.MIGRATION_6_7.migrate(writable)

        val cursor = writable.query("SELECT pointA, zoneType, brushRadiusMeters, zonePointsJson FROM icy_roads")
        assertTrue(cursor.moveToFirst())
        assertEquals("Colle Braida", cursor.getString(0))
        assertEquals("SEGMENT", cursor.getString(1))
        assertEquals(90.0, cursor.getDouble(2), 1e-6)
        assertEquals("", cursor.getString(3))
        cursor.close()
        helper.close()
        dbFile.delete()
    }

    @Test
    fun blockedZoneDrawDialog_adjustsBrushSliderAndDrawsAndSavesTerritory() {
        var savedStrokes: List<List<Pair<Double, Double>>> = emptyList()
        var savedRadius = 0.0
        var savedNotes = ""

        composeRule.setContent {
            WayStoneTheme(darkTheme = false) {
                BlockedZoneDrawDialog(
                    icyRoads = emptyList(),
                    userLocation = null,
                    isOnline = false,
                    isDarkTheme = false,
                    onCenterOnUserRequest = {},
                    onSaveZone = { strokes, radius, notes ->
                        savedStrokes = strokes
                        savedRadius = radius
                        savedNotes = notes
                    },
                    onDismiss = {}
                )
            }
        }

        // Initially save button is disabled until user draws on the map
        composeRule.onNodeWithTag("save_drawn_zone_button").assertIsNotEnabled()

        // Adjust brush size slider toward upper range (> 110m default)
        composeRule.onNodeWithTag("draw_zone_brush_slider")
            .performScrollTo()
            .performTouchInput {
                down(Offset(width * 0.88f, centerY))
                up()
            }
        composeRule.onNodeWithTag("draw_zone_brush_size_label")
            .performScrollTo()
            .assertIsDisplayed()

        // Draw a stroke across the interactive map canvas
        composeRule.onNodeWithTag("draw_zone_map_canvas")
            .performScrollTo()
            .performTouchInput {
                down(centerLeft)
                moveTo(center)
                moveTo(centerRight)
                up()
            }

        // Save button is now enabled and emits drawn geo strokes + chosen radius
        composeRule.onNodeWithTag("save_drawn_zone_button")
            .assertIsEnabled()
            .performClick()

        assertTrue(savedStrokes.isNotEmpty())
        assertTrue(savedStrokes.first().size >= 2)
        assertTrue(savedRadius > 150.0)
    }

    @Test
    fun icyRoadsScreen_canOpenDrawDialogAndSaveDrawnZone() = runBlocking {
        val singletonDao = WayStoneDatabase.getInstance(app).icyRoadDao()
        val vm = WayStoneViewModel(app)
        composeRule.setContent {
            WayStoneTheme(darkTheme = false) {
                IcyRoadsScreen(viewModel = vm)
            }
        }

        composeRule.onNodeWithTag("open_draw_icy_zone_button")
            .assertIsDisplayed()
            .performClick()

        composeRule.onNodeWithTag("draw_zone_map_canvas").assertIsDisplayed()
        composeRule.onNodeWithTag("draw_zone_map_canvas").performTouchInput {
            down(centerLeft)
            moveTo(center)
            moveTo(centerRight)
            up()
        }
        composeRule.onNodeWithTag("save_drawn_zone_button").performClick()

        composeRule.waitUntil(timeoutMillis = 3000L) {
            runBlocking { singletonDao.getActiveIcyRoadsOnce().any { it.zoneType == "BRUSH" } }
        }
        val brushRoad = singletonDao.getActiveIcyRoadsOnce().first { it.zoneType == "BRUSH" }
        assertTrue(RoadRoutingEngine.decodeBrushStrokes(brushRoad.zonePointsJson).isNotEmpty())
        singletonDao.deleteIcyRoad(brushRoad)
    }
}
