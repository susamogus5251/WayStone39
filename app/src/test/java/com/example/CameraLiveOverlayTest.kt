package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.example.ai.LiveBarcodeBox
import com.example.ai.LiveCameraHighlight
import com.example.ai.LiveDetectionKind
import com.example.ai.LiveOcrLineBox
import com.example.ai.WayStoneAiService
import com.example.ui.screens.CameraLiveHighlightsOverlay
import com.google.mlkit.vision.barcode.common.Barcode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CameraLiveOverlayTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun classifyLiveHighlights_sanitizesControlCharsAndNormalizesBounds() {
        val ai = WayStoneAiService()
        val highlights = ai.classifyLiveHighlights(
            barcodes = listOf(
                LiveBarcodeBox(
                    rawValue = "\u001D01987654321098\r\nEXTRA",
                    format = Barcode.FORMAT_CODE_128,
                    left = 540f,
                    top = 310f,
                    right = 120f, // intentionally swapped
                    bottom = 200f // intentionally swapped
                ),
                LiveBarcodeBox(
                    rawValue = "BADNAN1234",
                    format = Barcode.FORMAT_CODE_39,
                    left = Float.NaN,
                    top = 10f,
                    right = 100f,
                    bottom = 50f
                )
            ),
            ocrBlocks = listOf(
                listOf(
                    LiveOcrLineBox(
                        text = "DESTINATARIO: Via Po 14, Torino",
                        left = 10f,
                        top = 40f,
                        right = 280f,
                        bottom = 80f
                    )
                )
            )
        )

        val barcode = highlights.first { it.kind == LiveDetectionKind.BARCODE }
        assertFalse(barcode.value.contains('\u001D'))
        assertFalse(barcode.value.contains('\n'))
        assertFalse(barcode.label.contains('\u001D'))
        assertTrue(barcode.left <= barcode.right)
        assertTrue(barcode.top <= barcode.bottom)
        assertEquals(1, highlights.count { it.kind == LiveDetectionKind.BARCODE })
    }

    @Test
    fun overlay_rendersEdgeOutOfBoundsNaNAndControlCharHighlightsWithoutCrash() {
        val stressHighlights = listOf(
            // Edge box that previously crashed coerceIn(l + 8f, size.width - 2f)
            LiveCameraHighlight(
                left = 2000f,
                top = 2000f,
                right = 2400f,
                bottom = 2200f,
                label = "CODE39 • ABC123456789",
                value = "ABC123456789",
                kind = LiveDetectionKind.BARCODE
            ),
            // Partially overlapping right/bottom edge without corners
            LiveCameraHighlight(
                left = 880f,
                top = 640f,
                right = 1400f,
                bottom = 900f,
                label = "CODICE • \u001DXYZ998877\n",
                value = "XYZ998877",
                kind = LiveDetectionKind.BARCODE
            ),
            // Highlight with 4 corners extending outside viewport
            LiveCameraHighlight(
                left = 120f,
                top = 120f,
                right = 460f,
                bottom = 260f,
                corners = listOf(
                    -30f to 120f,
                    460f to 100f,
                    470f to 270f,
                    -20f to 260f
                ),
                label = "DEST • Via Roma 10, Torino",
                value = "Via Roma 10, Torino",
                kind = LiveDetectionKind.RECIPIENT_ADDR
            ),
            // Completely negative / off-screen left
            LiveCameraHighlight(
                left = -300f,
                top = -200f,
                right = -20f,
                bottom = -10f,
                label = "OFFSCREEN",
                value = "OFFSCREEN",
                kind = LiveDetectionKind.CODE39_TEXT
            ),
            // NaN coordinates (should be safely skipped)
            LiveCameraHighlight(
                left = Float.NaN,
                top = 10f,
                right = 100f,
                bottom = 50f,
                label = "NAN",
                value = "NAN",
                kind = LiveDetectionKind.CODE39_TEXT
            )
        )

        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(width = 300.dp, height = 220.dp)) {
                    CameraLiveHighlightsOverlay(
                        liveHighlights = stressHighlights,
                        primaryRecognizedCode = "ABC123456789",
                        torchEnabled = false,
                        onToggleTorch = {},
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        composeRule.onNodeWithTag("camera_live_highlights_canvas").assertExists()
        composeRule.onNodeWithTag("camera_live_code_pill").assertIsDisplayed()
        composeRule.onNodeWithText("Pronto: ABC123456789").assertIsDisplayed()
    }

    @Test
    fun overlay_rendersSafelyInsideTinyZeroishBounds() {
        val tinyHighlight = listOf(
            LiveCameraHighlight(
                left = 0f,
                top = 0f,
                right = 120f,
                bottom = 40f,
                label = "CODE39 • TINY001122",
                value = "TINY001122",
                kind = LiveDetectionKind.BARCODE
            )
        )

        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(4.dp)) {
                    CameraLiveHighlightsOverlay(
                        liveHighlights = tinyHighlight,
                        primaryRecognizedCode = "TINY001122",
                        torchEnabled = true,
                        onToggleTorch = {},
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        composeRule.onNodeWithTag("camera_live_highlights_canvas").assertExists()
    }
}
