package com.example

import android.content.Intent
import com.example.ai.MissingPersonalAiKeyException
import com.example.ai.WayStoneAiService
import com.example.data.local.DeliveryStopEntity
import com.example.data.local.UserPreferences
import com.example.navigation.TandemNavCommand
import com.example.navigation.WayStoneOverlayCoordinator
import com.example.util.DeviceHelpers
import com.example.util.VoiceCommand
import com.example.util.VoiceNavigationHelper
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FloatingNavTandemTest {

    @Before
    fun resetCoordinator() {
        WayStoneOverlayCoordinator.stopTandemNav()
    }

    @Test
    fun overlayCoordinator_wrapsNextAndPreviousAcrossPendingStopsOnly() {
        val stops = listOf(
            DeliveryStopEntity(
                id = 10L,
                routeId = 1L,
                address = "Via Roma 1, Torino",
                orderIndex = 0,
                isDelivered = false,
                isAddressFound = true,
                latitude = 45.0703,
                longitude = 7.6869
            ),
            DeliveryStopEntity(
                id = 20L,
                routeId = 1L,
                address = "Via Garibaldi 12, Torino",
                orderIndex = 1,
                isDelivered = true,
                isAddressFound = true,
                latitude = 45.0725,
                longitude = 7.6790
            ),
            DeliveryStopEntity(
                id = 30L,
                routeId = 1L,
                address = "Corso Francia 99, Torino",
                orderIndex = 2,
                isDelivered = false,
                isAddressFound = false
            ),
            DeliveryStopEntity(
                id = 40L,
                routeId = 1L,
                address = "Via Po 44, Torino",
                orderIndex = 3,
                isDelivered = false,
                isAddressFound = true,
                latitude = 45.0680,
                longitude = 7.6910
            )
        )

        val pending = WayStoneOverlayCoordinator.pendingStops(stops)
        // Unfound stops come first, delivered stops are excluded
        assertEquals(listOf(30L, 10L, 40L), pending.map { it.id })

        val active = WayStoneOverlayCoordinator.resolveActiveStop(pending, null)
        assertEquals(30L, active?.id)

        val next1 = WayStoneOverlayCoordinator.resolveNextPendingStop(pending, 30L)
        assertEquals(10L, next1?.id)

        val next2 = WayStoneOverlayCoordinator.resolveNextPendingStop(pending, 10L)
        assertEquals(40L, next2?.id)

        // Wrap around from last pending to first pending
        val wrappedNext = WayStoneOverlayCoordinator.resolveNextPendingStop(pending, 40L)
        assertEquals(30L, wrappedNext?.id)

        // Wrap backwards from first pending to last pending
        val wrappedPrev = WayStoneOverlayCoordinator.resolvePreviousPendingStop(pending, 30L)
        assertEquals(40L, wrappedPrev?.id)

        val prevFrom40 = WayStoneOverlayCoordinator.resolvePreviousPendingStop(pending, 40L)
        assertEquals(10L, prevFrom40?.id)
    }

    @Test
    fun googleMapsNavigationIntent_setsInterruptionFlagsAndNavigationUri() {
        val navIntent = DeviceHelpers.buildGoogleMapsIntent(
            latitude = 45.0703,
            longitude = 7.6869,
            address = "Via Roma 1, Torino",
            navigationMode = true
        )

        assertEquals(Intent.ACTION_VIEW, navIntent.action)
        assertEquals("com.google.android.apps.maps", navIntent.`package`)
        assertEquals("google.navigation:q=45.0703,7.6869&mode=d", navIntent.data.toString())

        val expectedFlags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP
        assertEquals(expectedFlags, navIntent.flags and expectedFlags)

        val fallbackAddrIntent = DeviceHelpers.buildGoogleMapsIntent(
            latitude = null,
            longitude = null,
            address = "Via Po 44, Torino",
            navigationMode = true
        )
        assertTrue(fallbackAddrIntent.data.toString().startsWith("google.navigation:q=Via%20Po"))
        assertTrue(fallbackAddrIntent.data.toString().endsWith("&mode=d"))
    }

    @Test
    fun userPreferences_keepsOnlineFeaturesEnabledByDefaultForTandemMaps() {
        val defaults = UserPreferences()
        assertTrue(defaults.isOnlineMode)
        assertEquals("GOOGLE_MAPS", defaults.preferredNavEngine)
        assertTrue(defaults.floatingOverlayEnabled)
        assertTrue(defaults.useAiScan)
    }

    @Test
    fun aiService_allowsOnlineRouteOptimizationWithoutApiKeyWhileGatingGeminiVision() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val aiService = WayStoneAiService()

        // Empty route or pre-pinned stops optimize with zero AI key required
        val emptyResult = aiService.optimizeRoute(
            context = context,
            startAddress = "",
            startLat = 45.07,
            startLng = 7.68,
            endAddress = "",
            endLat = null,
            endLng = null,
            stops = emptyList(),
            icyRoads = emptyList(),
            isOnline = true,
            userLat = 45.07,
            userLng = 7.68,
            personalApiKey = ""
        )
        assertFalse(emptyResult.usedOnlineAi)
        assertNotNull(emptyResult.summary)

        // Gemini label vision strictly requires personal API key when useOnlineAi = true
        val dummyBitmap = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
        var thrownMissingKey: MissingPersonalAiKeyException? = null
        try {
            aiService.analyzeLabelImage(
                bitmap = dummyBitmap,
                isOnline = true,
                personalApiKey = ""
            )
        } catch (e: MissingPersonalAiKeyException) {
            thrownMissingKey = e
        } finally {
            dummyBitmap.recycle()
        }
        assertNotNull(thrownMissingKey)
    }

    @Test
    fun overlayCoordinator_transitionsStartAndStopCleanly() {
        assertFalse(WayStoneOverlayCoordinator.isTandemNavActive.value)
        assertNull(WayStoneOverlayCoordinator.activeStopId.value)

        WayStoneOverlayCoordinator.startTandemNav(99L)
        assertTrue(WayStoneOverlayCoordinator.isTandemNavActive.value)
        assertEquals(99L, WayStoneOverlayCoordinator.activeStopId.value)

        WayStoneOverlayCoordinator.stopTandemNav()
        assertFalse(WayStoneOverlayCoordinator.isTandemNavActive.value)
        assertNull(WayStoneOverlayCoordinator.activeStopId.value)
    }

    @Test
    fun overlayCoordinator_voiceListeningAndToggleRequestSync() = runBlocking {
        assertFalse(WayStoneOverlayCoordinator.isVoiceListening.value)

        WayStoneOverlayCoordinator.setVoiceListening(true)
        assertTrue(WayStoneOverlayCoordinator.isVoiceListening.value)

        val received = kotlinx.coroutines.CompletableDeferred<Unit>()
        val collector = launch(kotlinx.coroutines.Dispatchers.Unconfined) {
            WayStoneOverlayCoordinator.voiceToggleRequests.collect {
                if (!received.isCompleted) received.complete(Unit)
            }
        }
        try {
            WayStoneOverlayCoordinator.requestVoiceToggle()
            kotlinx.coroutines.withTimeout(2_000L) {
                received.await()
            }
        } finally {
            collector.cancel()
            WayStoneOverlayCoordinator.setVoiceListening(false)
        }
        assertFalse(WayStoneOverlayCoordinator.isVoiceListening.value)
    }

    @Test
    fun voiceNavigationHelper_parsesPreviousAndNextStopCommands() {
        val context = RuntimeEnvironment.getApplication()
        val helper = VoiceNavigationHelper(context) {}
        try {
            assertEquals(VoiceCommand.PreviousStop, helper.parseCommand("Indietro"))
            assertEquals(VoiceCommand.PreviousStop, helper.parseCommand("vai alla fermata precedente"))
            assertEquals(VoiceCommand.PreviousStop, helper.parseCommand("torna indietro"))
            assertEquals(VoiceCommand.PreviousStop, helper.parseCommand("destinazione precedente"))

            assertEquals(VoiceCommand.NextStop, helper.parseCommand("Avanti"))
            assertEquals(VoiceCommand.NextStop, helper.parseCommand("prossima fermata"))
            assertEquals(VoiceCommand.MarkDelivered, helper.parseCommand("Consegna fatta"))
        } finally {
            helper.release()
        }
    }

    @Test
    fun pipAndNotification_tandemNavCommandsEmitPrevDoneNextAndManifestSupportsPip() = runBlocking {
        val received = mutableListOf<TandemNavCommand>()
        val allThree = kotlinx.coroutines.CompletableDeferred<Unit>()
        val collector = launch(kotlinx.coroutines.Dispatchers.Unconfined) {
            WayStoneOverlayCoordinator.tandemNavCommands.collect { cmd ->
                received += cmd
                if (received.size >= 3 && !allThree.isCompleted) {
                    allThree.complete(Unit)
                }
            }
        }
        try {
            WayStoneOverlayCoordinator.dispatchTandemNavCommand(TandemNavCommand.PREV)
            WayStoneOverlayCoordinator.dispatchTandemNavCommand(TandemNavCommand.DONE)
            WayStoneOverlayCoordinator.dispatchTandemNavCommand(TandemNavCommand.NEXT)
            kotlinx.coroutines.withTimeout(2_000L) {
                allThree.await()
            }
        } finally {
            collector.cancel()
        }
        assertEquals(
            listOf(TandemNavCommand.PREV, TandemNavCommand.DONE, TandemNavCommand.NEXT),
            received
        )

        val context = RuntimeEnvironment.getApplication()
        val pm = context.packageManager
        org.robolectric.Shadows.shadowOf(pm).setSystemFeature(
            android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE,
            true
        )
        assertTrue(DeviceHelpers.supportsPictureInPicture(context))
        assertTrue(DeviceHelpers.hasOverlayPermission(context))

        val activityInfo = pm.getActivityInfo(
            android.content.ComponentName(context, MainActivity::class.java),
            0
        )
        assertEquals(
            android.content.pm.ActivityInfo.CONFIG_SCREEN_SIZE or
                android.content.pm.ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
                android.content.pm.ActivityInfo.CONFIG_SCREEN_LAYOUT or
                android.content.pm.ActivityInfo.CONFIG_ORIENTATION,
            activityInfo.configChanges and (
                android.content.pm.ActivityInfo.CONFIG_SCREEN_SIZE or
                    android.content.pm.ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
                    android.content.pm.ActivityInfo.CONFIG_SCREEN_LAYOUT or
                    android.content.pm.ActivityInfo.CONFIG_ORIENTATION
                )
        )
    }
}
