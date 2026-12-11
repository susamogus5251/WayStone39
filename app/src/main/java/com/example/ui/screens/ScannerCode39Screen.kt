package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.LiveCameraHighlight
import com.example.ai.LiveDetectionKind
import com.example.ai.WayStoneAiService
import com.example.data.local.DeliveryStopEntity
import com.example.data.local.WayStoneRepository
import com.example.ui.BatchCropSpec
import com.example.ui.WayStoneViewModel
import com.example.ui.components.AppIcons
import com.example.ui.components.CreditsWatermarkFooter
import com.example.ui.components.MapPinPickerDialog
import com.example.ui.components.RealTimeAddressField
import com.example.ui.components.ScanImageInspectorDialog
import com.example.ui.components.ScanImageThumbnailBadge
import com.example.ui.components.WayStoneArtIcon
import com.example.ui.components.WayStoneIcon
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.util.Code39Encoder
import com.example.util.LocalWayStoneSound
import com.example.util.WayStoneSfx
import com.example.util.playSfx
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private const val MAX_MULTI_PHOTO_SELECTION = 200

@SuppressLint("NewApi")
private fun resolveSafePhotoPickerMaxItems(): Int {
    val hasSystemPickerApi = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ||
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            android.os.ext.SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R) >= 2)
    if (!hasSystemPickerApi) return MAX_MULTI_PHOTO_SELECTION
    return try {
        min(MAX_MULTI_PHOTO_SELECTION, MediaStore.getPickImagesMaxLimit().coerceAtLeast(2))
    } catch (_: Throwable) {
        MAX_MULTI_PHOTO_SELECTION
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerCode39Screen(
    viewModel: WayStoneViewModel,
    onEditorVisibilityChanged: (Boolean) -> Unit = {},
    onNavigateToCodes: () -> Unit = {},
    onNavigateToRoute: () -> Unit = {},
    handlePendingContactLocally: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sfx = LocalWayStoneSound.current
    val scope = rememberCoroutineScope()
    val activeScanResult by viewModel.activeScanResult.collectAsStateWithLifecycle()
    val draft by viewModel.scannerDraft.collectAsStateWithLifecycle()
    val allParcels by viewModel.allParcels.collectAsStateWithLifecycle()
    val batchQueueCount by viewModel.batchQueueCount.collectAsStateWithLifecycle()
    val batchProgress by viewModel.batchProgress.collectAsStateWithLifecycle()
    val pendingContact by viewModel.pendingContactSuggestion.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val userLocation by viewModel.userLocation.collectAsStateWithLifecycle()
    val isUserSignedIn by viewModel.isUserSignedIn.collectAsStateWithLifecycle()
    val isRecheckingAi by viewModel.isRecheckingAi.collectAsStateWithLifecycle()

    val todayKey = remember { WayStoneRepository.todayKey() }
    val todayParcels = remember(allParcels, todayKey) {
        allParcels.filter { it.dayKey == todayKey }
    }
    val todayCount = todayParcels.size
    val latestTodayParcel = todayParcels.firstOrNull()

    var showCameraBatch by remember { mutableStateOf(false) }
    var galleryCropQueue by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var galleryUriQueue by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var showDraftImageInspector by remember { mutableStateOf(false) }
    var showDraftMapPicker by remember { mutableStateOf(false) }
    val hasContactOrDetails = draft.recipientName.isNotBlank() ||
        draft.phoneNumber.isNotBlank() ||
        draft.details.isNotBlank()
    var showContactSection by remember(draft.savedParcelId, hasContactOrDetails) {
        mutableStateOf(hasContactOrDetails)
    }
    var showBarcodePreview by remember(draft.savedParcelId) { mutableStateOf(false) }
    val pickerMaxItems = remember { resolveSafePhotoPickerMaxItems() }

    LaunchedEffect(draft.isEditorOpen) {
        onEditorVisibilityChanged(draft.isEditorOpen)
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.flushScannerDraftToDatabase()
        }
    }

    val multiPhotoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = pickerMaxItems)
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val combinedDistinct = (galleryUriQueue + uris).distinct()
            galleryUriQueue = combinedDistinct.take(MAX_MULTI_PHOTO_SELECTION)
            if (combinedDistinct.size > MAX_MULTI_PHOTO_SELECTION) {
                Toast.makeText(
                    context,
                    "Limite massimo di $MAX_MULTI_PHOTO_SELECTION foto raggiunto.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showCameraBatch = true
        else Toast.makeText(context, "Permesso fotocamera necessario per scansionare.", Toast.LENGTH_SHORT).show()
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxSize()
    ) {
        // Header with compact Manual toggle
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Scansione",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Codice, tipo, contatto e indirizzo in un clic.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = {
                        sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                        viewModel.setScannerEditorOpen(!draft.isEditorOpen)
                    },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = if (draft.isEditorOpen) Icons.Filled.Close else Icons.Filled.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (draft.isEditorOpen) "Chiudi" else "Manuale",
                        softWrap = false,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Direct Shortcut Bar -> Tab Codici (always clear and 1-tap away)
        item {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable {
                        sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                        onNavigateToCodes()
                    }
                    .testTag("scanner_go_to_codes_button")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    WayStoneArtIcon(
                        icon = WayStoneIcon.CODICI,
                        contentDescription = "Vai alla tab Codici",
                        modifier = Modifier.size(26.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (todayCount > 0) "Codici salvati oggi: $todayCount" else "Vai alla tab Codici",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (latestTodayParcel != null) {
                                "Ultimo: ${latestTodayParcel.code39} • ${latestTodayParcel.parcelName}"
                            } else {
                                "Tocca qui per aprire i codici e le etichette scansionate"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.secondary,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "Apri Codici →",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondary,
                            softWrap = false,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // Streamlined Action Box
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(12.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.SCAN_SHUTTER)
                                val granted = ContextCompat.checkSelfPermission(
                                    context, Manifest.permission.CAMERA
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) showCameraBatch = true
                                else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("open_batch_camera_button")
                        ) {
                            WayStoneArtIcon(icon = WayStoneIcon.CAMERA, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Scatta foto", softWrap = false, maxLines = 1, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                multiPhotoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("pick_photo_crop_button")
                        ) {
                            WayStoneArtIcon(icon = WayStoneIcon.GALLERY, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Galleria (200)", softWrap = false, maxLines = 1, fontSize = 13.sp)
                        }
                    }

                    val aiScanActive = isUserSignedIn && prefs.isOnlineMode && prefs.useAiScan
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("scanner_engine_selector")
                    ) {
                        SegmentedButton(
                            selected = !aiScanActive,
                            onClick = {
                                sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                                viewModel.setUseAiScan(false)
                            },
                            shape = SegmentedButtonDefaults.itemShape(0, 2),
                            modifier = Modifier.testTag("scanner_engine_ocr_button")
                        ) {
                            Text("OCR Locale", softWrap = false, maxLines = 1, fontSize = 12.sp)
                        }
                        SegmentedButton(
                            selected = aiScanActive,
                            onClick = {
                                sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                                if (!isUserSignedIn) {
                                    viewModel.openLoginRequiredDialog()
                                } else {
                                    if (!prefs.isOnlineMode) {
                                        viewModel.toggleOnlineMode()
                                    }
                                    viewModel.setUseAiScan(true)
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(1, 2),
                            modifier = Modifier.testTag("scanner_engine_ai_button")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (!isUserSignedIn) {
                                    Icon(
                                        imageVector = AppIcons.Lock,
                                        contentDescription = "Login richiesto per AI Gemini",
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Text("AI Gemini", softWrap = false, maxLines = 1, fontSize = 12.sp)
                            }
                        }
                    }

                    if (!isUserSignedIn) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp)
                                .testTag("scanner_login_required_notice")
                        ) {
                            Text(
                                text = "OCR e mappe funzionano senza login • Google richiesto solo per Gemini.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { viewModel.openLoginRequiredDialog() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.heightIn(min = 40.dp)
                            ) {
                                Text("Accedi", softWrap = false)
                            }
                        }
                    }

                    val activeProgress = batchProgress
                    if (activeProgress != null) {
                        val done = (activeProgress.processed + activeProgress.failed).coerceAtMost(activeProgress.total)
                        val fraction = if (activeProgress.total > 0) done.toFloat() / activeProgress.total.toFloat() else 0f
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Elaborazione: $done / ${activeProgress.total} ($batchQueueCount rimanenti)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { viewModel.cancelBatchScan() },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text("Interrompi", color = MaterialTheme.colorScheme.error, softWrap = false)
                                }
                            }
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp))
                            )
                        }
                    } else if (batchQueueCount > 0) {
                        Text(
                            text = "Elaborazione in corso: $batchQueueCount etichette rimanenti...",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Either Dashed Empty State OR Full CODE39 Reconstruction Editor
        if (!draft.isEditorOpen && activeScanResult == null) {
            item {
                val borderColor = MaterialTheme.colorScheme.outline
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(2.dp)
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        drawRoundRect(
                            color = borderColor,
                            style = Stroke(
                                width = 3f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 12f), 0f)
                            ),
                            cornerRadius = CornerRadius(44f, 44f)
                        )
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 34.dp)
                    ) {
                        WayStoneArtIcon(
                            icon = WayStoneIcon.SCANSIONE,
                            contentDescription = null,
                            modifier = Modifier.size(52.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Nessun elemento in attesa",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (todayCount > 0) {
                                "Hai $todayCount codici salvati oggi. Apri la tab Codici per gestirli o avviare il 2° tentativo AI."
                            } else {
                                "Scatta o seleziona dalla galleria (fino a 200 foto): ogni scansione viene salvata subito nei Codici di oggi."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        if (todayCount > 0) {
                            Spacer(Modifier.height(14.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Button(
                                    onClick = {
                                        sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                        onNavigateToCodes()
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1.2f)
                                        .heightIn(min = 48.dp)
                                        .testTag("scanner_empty_go_to_codes_button")
                                ) {
                                    Text("Apri Codici ($todayCount)", fontWeight = FontWeight.Bold, softWrap = false, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                        onNavigateToRoute()
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(0.9f)
                                        .heightIn(min = 48.dp)
                                        .testTag("scanner_empty_go_to_route_button")
                                ) {
                                    Text("Apri Giro", softWrap = false, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Editor CODE39",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            if (draft.savedParcelId != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = "Salvato auto",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            fontWeight = FontWeight.SemiBold,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }

                        if (draft.scanImagePath.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { showDraftImageInspector = true }
                                    .testTag("scanner_draft_scan_row")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(8.dp)
                                ) {
                                    ScanImageThumbnailBadge(
                                        imagePath = draft.scanImagePath,
                                        onClick = { showDraftImageInspector = true },
                                        size = 48.dp,
                                        modifier = Modifier.testTag("scanner_draft_scan_thumb")
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Foto originale allegata",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Tocca per ingrandire l'etichetta o correggere i campi",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = draft.code39,
                            onValueChange = { raw ->
                                val sanitized = Code39Encoder.sanitizeCode39(raw).take(20)
                                viewModel.updateScannerDraft { it.copy(code39 = sanitized) }
                            },
                            label = { Text("Codice CODE39 (13 caratteri)") },
                            textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("code39_input")
                        )

                        if (draft.ambiguousChars.isNotEmpty()) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "Caratteri ambigui (tocca per correggere):",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        draft.ambiguousChars.take(4).forEach { amb ->
                                            val options = amb.alternatives.split("/").filter { it.isNotBlank() }
                                            options.forEach { alt ->
                                                FilterChip(
                                                    selected = draft.code39.getOrNull(amb.index)?.toString() == alt,
                                                    onClick = {
                                                        if (amb.index in draft.code39.indices) {
                                                            val chars = draft.code39.toCharArray()
                                                            chars[amb.index] = alt.first()
                                                            viewModel.updateScannerDraft { it.copy(code39 = String(chars)) }
                                                        }
                                                    },
                                                    label = { Text("#${amb.index + 1}: $alt", softWrap = false) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val draftLat = draft.manualLat
                        val draftLng = draft.manualLng
                        val draftCoords = if (draftLat != null && draftLng != null) {
                            draftLat to draftLng
                        } else null
                        RealTimeAddressField(
                            value = draft.addressName,
                            onValueChange = { valStr ->
                                viewModel.updateScannerDraft {
                                    it.copy(addressName = valStr, manualLat = null, manualLng = null)
                                }
                            },
                            onSearchAddress = { q -> viewModel.searchAddressLive(q) },
                            onCandidateSelected = { candidate ->
                                viewModel.updateScannerDraft {
                                    it.copy(manualLat = candidate.latitude, manualLng = candidate.longitude)
                                }
                            },
                            onOpenMapPicker = { showDraftMapPicker = true },
                            isOnline = prefs.isOnlineMode,
                            pinnedCoordinates = draftCoords,
                            label = "Indirizzo destinatario",
                            placeholder = "Es. Via Roma 12, Torino",
                            testTagPrefix = "code_address",
                            fieldTestTag = "code_address_name_input"
                        )

                        if (draft.scanImagePath.isNotBlank() || draft.addressName.isNotBlank() || draft.code39.isNotBlank()) {
                            val needsRetryHighlight = draft.addressName.isBlank() || draft.manualLat == null
                            FilledTonalButton(
                                onClick = {
                                    sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                                    viewModel.retryScannerDraftWithAi()
                                },
                                enabled = !isRecheckingAi,
                                shape = RoundedCornerShape(12.dp),
                                colors = if (needsRetryHighlight) {
                                    androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                } else {
                                    androidx.compose.material3.ButtonDefaults.filledTonalButtonColors()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("scanner_retry_ai_button")
                            ) {
                                if (isRecheckingAi) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(AppIcons.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (isRecheckingAi) "2° tentativo AI in corso..." else "2° tentativo AI su etichetta",
                                    fontWeight = FontWeight.SemiBold,
                                    softWrap = false,
                                    maxLines = 1
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                                SegmentedButton(
                                    selected = draft.parcelType == "PACCO",
                                    onClick = {
                                        viewModel.updateScannerDraft { it.copy(parcelType = "PACCO") }
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                                ) { Text("Pacco", softWrap = false) }
                                SegmentedButton(
                                    selected = draft.parcelType == "RACCOMANDATA",
                                    onClick = {
                                        viewModel.updateScannerDraft { it.copy(parcelType = "RACCOMANDATA", inTrunk = false) }
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                                ) { Text("Racc.", softWrap = false) }
                            }
                            if (draft.parcelType == "PACCO") {
                                FilterChip(
                                    selected = draft.inTrunk,
                                    onClick = {
                                        viewModel.updateScannerDraft { it.copy(inTrunk = !it.inTrunk) }
                                    },
                                    leadingIcon = { Icon(AppIcons.Luggage, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text("Nel baule", softWrap = false) }
                                )
                            }
                        }

                        // Collapsible Contact & Notes section (auto-expanded when OCR extracts contact info)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 40.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { showContactSection = !showContactSection }
                                        .padding(horizontal = 4.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Destinatario, telefono & citofono",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (!showContactSection) {
                                            Text(
                                                text = listOf(draft.recipientName, draft.phoneNumber, draft.details)
                                                    .filter { it.isNotBlank() }
                                                    .joinToString(" • ")
                                                    .ifBlank { "Opzionale • tocca per aggiungere" },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Icon(
                                        imageVector = if (showContactSection) AppIcons.ExpandLess else AppIcons.ExpandMore,
                                        contentDescription = if (showContactSection) "Comprimi dettagli" else "Espandi dettagli"
                                    )
                                }

                                AnimatedVisibility(visible = showContactSection) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(top = 8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = draft.recipientName,
                                            onValueChange = { v ->
                                                viewModel.updateScannerDraft { it.copy(recipientName = v) }
                                            },
                                            label = { Text("Nome destinatario") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = draft.phoneNumber,
                                            onValueChange = { v ->
                                                viewModel.updateScannerDraft { it.copy(phoneNumber = v) }
                                            },
                                            label = { Text("Telefono (se rilevato)") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = draft.details,
                                            onValueChange = { v ->
                                                viewModel.updateScannerDraft { it.copy(details = v) }
                                            },
                                            label = { Text("Dettagli (citofono, piano, indicazioni)") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }

                        // Collapsible CODE39 Barcode Preview & Export
                        if (draft.code39.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 40.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { showBarcodePreview = !showBarcodePreview }
                                            .padding(horizontal = 4.dp)
                                    ) {
                                        Text(
                                            text = "Anteprima & export PNG CODE39",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Icon(
                                            imageVector = if (showBarcodePreview) AppIcons.ExpandLess else AppIcons.ExpandMore,
                                            contentDescription = if (showBarcodePreview) "Nascondi barcode" else "Mostra barcode"
                                        )
                                    }

                                    AnimatedVisibility(visible = showBarcodePreview) {
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.padding(top = 8.dp)
                                        ) {
                                            Code39BarcodePreview(
                                                code = draft.code39,
                                                recipient = draft.recipientName,
                                                address = draft.addressName
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                OutlinedButton(
                                                    onClick = {
                                                        scope.launch {
                                                            val uri = withContext(Dispatchers.IO) {
                                                                Code39Encoder.saveBarcodePngToGallery(
                                                                    context, draft.code39, draft.recipientName, draft.addressName, draft.parcelType
                                                                )
                                                            }
                                                            Toast.makeText(
                                                                context,
                                                                if (uri != null) "PNG salvato in Pictures/WayStone39" else "Errore salvataggio PNG",
                                                                Toast.LENGTH_SHORT
                                                            ).show()
                                                        }
                                                    },
                                                    shape = RoundedCornerShape(12.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .heightIn(min = 48.dp)
                                                        .testTag("export_png_button")
                                                ) {
                                                    Icon(AppIcons.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Salva PNG", softWrap = false)
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        scope.launch {
                                                            withContext(Dispatchers.IO) {
                                                                Code39Encoder.shareBarcodePng(
                                                                    context, draft.code39, draft.recipientName, draft.addressName, draft.parcelType
                                                                )
                                                            }
                                                        }
                                                    },
                                                    shape = RoundedCornerShape(12.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .heightIn(min = 48.dp)
                                                ) {
                                                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Condividi", softWrap = false)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                    }
                }
            }
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Switch(
                                checked = draft.addToActiveRoute,
                                onCheckedChange = { checked ->
                                    viewModel.updateScannerDraft { it.copy(addToActiveRoute = checked) }
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Aggiungi subito al giro attivo", style = MaterialTheme.typography.bodyMedium)
                        }

                        Button(
                            onClick = {
                                if (draft.code39.isBlank() && draft.addressName.isBlank()) {
                                    Toast.makeText(context, "Inserisci almeno il codice o l'indirizzo.", Toast.LENGTH_SHORT).show()
                                } else {
                                    viewModel.saveCurrentScannerDraft()
                                    sfx.playSfx(WayStoneSfx.DELIVERY_DING)
                                    onNavigateToCodes()
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(vertical = 14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("save_code39_button")
                        ) {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (draft.savedParcelId != null) {
                                    if (draft.addToActiveRoute) "Conferma e vai ai Codici" else "Salva e vai ai Codici"
                                } else {
                                    "Salva Codice CODE39"
                                },
                                fontWeight = FontWeight.Bold,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

        item { CreditsWatermarkFooter() }
    }

    if (showCameraBatch) {
        BatchCameraScannerDialog(
            onDismiss = { showCameraBatch = false },
            onFinishBatch = { capturedBitmaps, addToRoute ->
                showCameraBatch = false
                if (capturedBitmaps.size == 1 && !addToRoute) {
                    galleryCropQueue = capturedBitmaps
                } else {
                    viewModel.processBatchCaptures(capturedBitmaps, addToRoute)
                }
            },
            onCropSingle = { bmp ->
                showCameraBatch = false
                galleryCropQueue = listOf(bmp)
            }
        )
    }

    if (galleryCropQueue.isNotEmpty()) {
        MultiImageCropQueueDialog(
            bitmaps = galleryCropQueue,
            onFinishSingle = { cropped ->
                galleryCropQueue = emptyList()
                viewModel.analyzeSingleCroppedBitmap(cropped)
            },
            onFinishBatch = { allBitmaps ->
                galleryCropQueue = emptyList()
                viewModel.processBatchCaptures(allBitmaps, draft.addToActiveRoute)
            },
            onDismiss = { galleryCropQueue = emptyList() }
        )
    }

    if (galleryUriQueue.isNotEmpty()) {
        MultiUriBatchCropDialog(
            uris = galleryUriQueue,
            initialAddToRoute = draft.addToActiveRoute,
            canAddMore = galleryUriQueue.size < MAX_MULTI_PHOTO_SELECTION,
            onAddMorePhotos = {
                multiPhotoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onStartBatch = { cropSpecs, addToRoute ->
                val urisToProcess = galleryUriQueue
                galleryUriQueue = emptyList()
                viewModel.updateScannerDraft { it.copy(addToActiveRoute = addToRoute) }
                viewModel.processBatchUris(urisToProcess, cropSpecs, addToRoute)
            },
            onDismiss = { galleryUriQueue = emptyList() }
        )
    }

    if (handlePendingContactLocally) {
        pendingContact?.let { suggestion ->
            AlertDialog(
                onDismissRequest = { viewModel.dismissContactSuggestion() },
                title = { Text("Salvare in Rubrica?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Numero rilevato durante la scansione:")
                        Text("Nome: ${suggestion.name}", fontWeight = FontWeight.SemiBold)
                        Text("Telefono: ${suggestion.phoneNumber}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        if (suggestion.address.isNotBlank()) Text("Indirizzo: ${suggestion.address}")
                    }
                },
                confirmButton = {
                    Button(onClick = { viewModel.confirmSaveContactSuggestion() }) { Text("Salva in Rubrica") }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.dismissContactSuggestion() }) { Text("No, solo codice") }
                }
            )
        }
    }

    if (showDraftImageInspector && draft.scanImagePath.isNotBlank()) {
        ScanImageInspectorDialog(
            imagePath = draft.scanImagePath,
            initialCode39 = draft.code39,
            initialAddress = draft.addressName,
            initialRecipient = draft.recipientName,
            initialPhone = draft.phoneNumber,
            initialDetails = draft.details,
            initialParcelType = draft.parcelType,
            initialInTrunk = draft.inTrunk,
            showCode39Field = true,
            showParcelTypeSelector = true,
            isOnline = prefs.isOnlineMode,
            isRecheckingAi = isRecheckingAi,
            onSearchAddress = { q -> viewModel.searchAddressLive(q) },
            onOpenMapPin = { editedAddr ->
                viewModel.updateScannerDraft {
                    it.copy(addressName = editedAddr.ifBlank { it.addressName })
                }
                showDraftMapPicker = true
            },
            onRetryWithAi = {
                sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                viewModel.retryScannerDraftWithAi()
            },
            onSaveCorrections = { code, addr, rec, phone, details, parcelType, inTrunk, selLat, selLng ->
                viewModel.updateScannerDraft {
                    it.copy(
                        code39 = Code39Encoder.sanitizeCode39(code).take(20).ifBlank { it.code39 },
                        addressName = addr,
                        recipientName = rec,
                        phoneNumber = phone,
                        details = details,
                        parcelType = parcelType,
                        inTrunk = if (parcelType == "PACCO") inTrunk else false,
                        manualLat = selLat ?: if (!addr.equals(it.addressName, ignoreCase = true)) null else it.manualLat,
                        manualLng = selLng ?: if (!addr.equals(it.addressName, ignoreCase = true)) null else it.manualLng
                    )
                }
                showDraftImageInspector = false
            },
            onDismiss = { showDraftImageInspector = false }
        )
    }

    if (showDraftMapPicker) {
        val draftStop = DeliveryStopEntity(
            id = -1L,
            routeId = 0L,
            address = draft.addressName.ifBlank { "Indirizzo scansione" },
            recipientName = draft.recipientName,
            phoneNumber = draft.phoneNumber,
            latitude = draft.manualLat,
            longitude = draft.manualLng,
            isAddressFound = draft.manualLat != null && draft.manualLng != null,
            scanImagePath = draft.scanImagePath
        )
        MapPinPickerDialog(
            stop = draftStop,
            userLocation = userLocation,
            isOnline = prefs.isOnlineMode,
            isDarkTheme = prefs.isDarkMode,
            onCenterOnUserRequest = { viewModel.refreshUserLocation() },
            onSearchAddress = { q -> viewModel.searchAddressLive(q) },
            onConfirmCoordinates = { lat, lng, updatedAddr ->
                viewModel.updateScannerDraft {
                    it.copy(
                        addressName = if (updatedAddr.isNotBlank() && updatedAddr != "Indirizzo scansione") updatedAddr else it.addressName,
                        manualLat = lat,
                        manualLng = lng
                    )
                }
                showDraftMapPicker = false
            },
            onDismiss = { showDraftMapPicker = false },
            scanImagePath = draft.scanImagePath,
            onInspectScanImage = if (draft.scanImagePath.isNotBlank()) {
                {
                    showDraftMapPicker = false
                    showDraftImageInspector = true
                }
            } else null
        )
    }
}

@Composable
fun Code39BarcodePreview(
    code: String,
    recipient: String,
    address: String,
    modifier: Modifier = Modifier
) {
    val bars = remember(code) { Code39Encoder.encodeBars(code) }
    val totalUnits = remember(bars) { bars.sumOf { it.second }.coerceAtLeast(1) }

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(12.dp)) {
            if (recipient.isNotBlank() || address.isNotBlank()) {
                Text(
                    text = listOf(recipient, address).filter { it.isNotBlank() }.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF1F2937),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
            }
            Canvas(modifier = Modifier.fillMaxWidth().height(64.dp)) {
                val unitW = size.width / totalUnits.toFloat()
                var x = 0f
                for ((isBar, units) in bars) {
                    val w = units * unitW
                    if (isBar) drawRect(Color.Black, topLeft = Offset(x, 0f), size = Size(w, size.height))
                    x += w
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "*${Code39Encoder.sanitizeCode39(code)}*",
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = Color.Black
            )
        }
    }
}

@Composable
private fun BatchCameraScannerDialog(
    onDismiss: () -> Unit,
    onFinishBatch: (List<Bitmap>, Boolean) -> Unit,
    onCropSingle: (Bitmap) -> Unit
) {
    val context = LocalContext.current
    val sfx = LocalWayStoneSound.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val capturedBitmaps = remember { mutableStateListOf<Bitmap>() }
    var handedOffBitmaps by remember { mutableStateOf(false) }
    var addToRoute by remember { mutableStateOf(true) }
    var torchEnabled by remember { mutableStateOf(false) }
    var liveHighlights by remember { mutableStateOf<List<LiveCameraHighlight>>(emptyList()) }
    val isDisposed = remember { AtomicBoolean(false) }

    val aiService = remember { WayStoneAiService() }
    val liveBarcodeScanner = remember { WayStoneAiService.createShippingBarcodeScanner() }
    val liveTextRecognizer = remember {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    val cameraController = remember(context) {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.IMAGE_ANALYSIS)
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
            imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
        }
    }

    LaunchedEffect(cameraController, lifecycleOwner) {
        runCatching {
            cameraController.setImageAnalysisAnalyzer(
                analysisExecutor,
                MlKitAnalyzer(
                    listOf(liveBarcodeScanner, liveTextRecognizer),
                    ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED,
                    mainExecutor
                ) { result: MlKitAnalyzer.Result? ->
                    if (result == null || isDisposed.get()) return@MlKitAnalyzer
                    val highlights = runCatching {
                        val barcodes = runCatching { result.getValue(liveBarcodeScanner) }.getOrNull().orEmpty()
                        val textResult = runCatching { result.getValue(liveTextRecognizer) }.getOrNull()
                        aiService.extractLiveOverlayHighlights(barcodes, textResult)
                    }.getOrDefault(emptyList())
                    if (!isDisposed.get()) {
                        liveHighlights = highlights
                    }
                }
            )
            cameraController.bindToLifecycle(lifecycleOwner)
        }
    }

    DisposableEffect(cameraController) {
        onDispose {
            isDisposed.set(true)
            runCatching { cameraController.enableTorch(false) }
            runCatching { cameraController.clearImageAnalysisAnalyzer() }
            runCatching { cameraController.unbind() }
            runCatching { liveBarcodeScanner.close() }
            runCatching { liveTextRecognizer.close() }
            runCatching { analysisExecutor.shutdown() }
            if (!handedOffBitmaps) {
                capturedBitmaps.forEach { bmp ->
                    if (!bmp.isRecycled) bmp.recycle()
                }
                capturedBitmaps.clear()
            }
        }
    }

    val primaryRecognizedCode = remember(liveHighlights) {
        liveHighlights.firstOrNull {
            it.kind == LiveDetectionKind.BARCODE || it.kind == LiveDetectionKind.CODE39_TEXT
        }?.value
            ?.let { WayStoneAiService.sanitizeLiveText(it) }
            ?.takeIf { it.isNotBlank() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 28.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .heightIn(max = 760.dp)
                    .testTag("batch_camera_dialog")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Scansione Multipla (${capturedBitmaps.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "I codici e gli indirizzi riconosciuti vengono evidenziati in tempo reale.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Chiudi")
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 200.dp, max = 330.dp)
                                .height(290.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.Black)
                                .testTag("camera_live_preview_container")
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    PreviewView(ctx).apply {
                                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                        scaleType = PreviewView.ScaleType.FILL_CENTER
                                        controller = cameraController
                                    }
                                },
                                update = { view ->
                                    if (view.controller !== cameraController) {
                                        view.controller = cameraController
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )

                            CameraLiveHighlightsOverlay(
                                liveHighlights = liveHighlights,
                                primaryRecognizedCode = primaryRecognizedCode,
                                torchEnabled = torchEnabled,
                                onToggleTorch = {
                                    val next = !torchEnabled
                                    val hasFlash = runCatching {
                                        cameraController.cameraInfo?.hasFlashUnit() == true
                                    }.getOrDefault(true)
                                    if (hasFlash) {
                                        torchEnabled = next
                                        runCatching { cameraController.enableTorch(next) }
                                    } else {
                                        torchEnabled = false
                                        Toast.makeText(context, "Torcia non disponibile su questo dispositivo.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = addToRoute, onCheckedChange = { addToRoute = it })
                            Text("Aggiungi automaticamente al giro attivo", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 18.dp)
                    ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = {
                                if (capturedBitmaps.size >= 30) {
                                    Toast.makeText(context, "Limite di 30 scatti raggiunto per questa sessione.", Toast.LENGTH_SHORT).show()
                                    return@FilledTonalButton
                                }
                                runCatching {
                                    cameraController.takePicture(
                                        mainExecutor,
                                        object : ImageCapture.OnImageCapturedCallback() {
                                            override fun onCaptureSuccess(image: ImageProxy) {
                                                val rotation = image.imageInfo.rotationDegrees
                                                val bytes = try {
                                                    val buffer = image.planes.firstOrNull()?.buffer
                                                    if (buffer != null) {
                                                        ByteArray(buffer.remaining()).also { buffer.get(it) }
                                                    } else null
                                                } catch (_: Throwable) {
                                                    null
                                                } finally {
                                                    runCatching { image.close() }
                                                }
                                                if (bytes != null && !isDisposed.get()) {
                                                    sfx.playSfx(WayStoneSfx.SCAN_SHUTTER)
                                                    scope.launch {
                                                        val bmp = withContext(Dispatchers.Default) {
                                                            runCatching {
                                                                decodeSampledBitmapFromBytes(bytes, rotation, maxDim = 1600)
                                                            }.getOrNull()
                                                        }
                                                        if (bmp != null) {
                                                            if (!isDisposed.get() && capturedBitmaps.size < 30) {
                                                                capturedBitmaps.add(bmp)
                                                            } else if (!bmp.isRecycled) {
                                                                bmp.recycle()
                                                            }
                                                        }
                                                    }
                                                }
                                            }

                                            override fun onError(exception: ImageCaptureException) {
                                                Toast.makeText(context, "Scatto non riuscito", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    )
                                }.onFailure {
                                    Toast.makeText(context, "Scatto non riuscito", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("camera_shutter_button")
                        ) {
                            Text("Scatta (+1)", softWrap = false)
                        }
                        Button(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                                handedOffBitmaps = true
                                onFinishBatch(capturedBitmaps.toList(), addToRoute)
                            },
                            enabled = capturedBitmaps.isNotEmpty(),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("camera_analyze_batch_button")
                        ) {
                            Text("Analizza (${capturedBitmaps.size})", softWrap = false)
                        }
                    }
                    if (capturedBitmaps.size == 1) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = {
                                handedOffBitmaps = true
                                onCropSingle(capturedBitmaps.first())
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(AppIcons.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Ritaglia foto scattata", softWrap = false)
                        }
                    }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CameraLiveHighlightsOverlay(
    liveHighlights: List<LiveCameraHighlight>,
    primaryRecognizedCode: String?,
    torchEnabled: Boolean,
    onToggleTorch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()

    Box(modifier = modifier.clipToBounds()) {
        // Real-time local recognition framing overlay in high-contrast lighter colors
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .testTag("camera_live_highlights_canvas")
        ) {
            if (size.width < 24f || size.height < 24f) return@Canvas

            val guideAlpha = if (liveHighlights.isEmpty()) 0.38f else 0.16f
            val guideColor = Color(0xFFE2E8F0).copy(alpha = guideAlpha)
            val insetX = size.width * 0.08f
            val insetY = size.height * 0.14f
            val bracketLen = min(28f, min(size.width, size.height) * 0.25f)
            val guideStroke = Stroke(width = 3f, cap = StrokeCap.Round)
            drawPath(
                Path().apply {
                    moveTo(insetX, insetY + bracketLen)
                    lineTo(insetX, insetY)
                    lineTo(insetX + bracketLen, insetY)
                    moveTo(size.width - insetX - bracketLen, insetY)
                    lineTo(size.width - insetX, insetY)
                    lineTo(size.width - insetX, insetY + bracketLen)
                    moveTo(insetX, size.height - insetY - bracketLen)
                    lineTo(insetX, size.height - insetY)
                    lineTo(insetX + bracketLen, size.height - insetY)
                    moveTo(size.width - insetX - bracketLen, size.height - insetY)
                    lineTo(size.width - insetX, size.height - insetY)
                    lineTo(size.width - insetX, size.height - insetY - bracketLen)
                },
                color = guideColor,
                style = guideStroke
            )

            val maxX = (size.width - 2f).coerceAtLeast(10f)
            val maxY = (size.height - 2f).coerceAtLeast(10f)
            val maxLeft = (maxX - 8f).coerceAtLeast(2f)
            val maxTop = (maxY - 8f).coerceAtLeast(2f)
            val labelMaxPx = (size.width - 36f).toInt().coerceAtLeast(48)

            liveHighlights.forEach { hl ->
                if (!hl.left.isFinite() || !hl.top.isFinite() ||
                    !hl.right.isFinite() || !hl.bottom.isFinite()
                ) {
                    return@forEach
                }
                val rawL = min(hl.left, hl.right)
                val rawR = max(hl.left, hl.right)
                val rawT = min(hl.top, hl.bottom)
                val rawB = max(hl.top, hl.bottom)
                if (rawR <= 0f || rawL >= size.width || rawB <= 0f || rawT >= size.height) {
                    return@forEach
                }

                val frameColor = when (hl.kind) {
                    LiveDetectionKind.BARCODE -> Color(0xFFB8FFE3)
                    LiveDetectionKind.CODE39_TEXT -> Color(0xFFFFF3B0)
                    LiveDetectionKind.RECIPIENT_ADDR -> Color(0xFFC8ECFF)
                }
                val fillColor = frameColor.copy(
                    alpha = if (hl.kind == LiveDetectionKind.BARCODE) 0.22f else 0.16f
                )
                val haloColor = Color.Black.copy(alpha = 0.45f)

                val pad = 8f
                val l = (rawL - pad).coerceIn(2f, maxLeft)
                val t = (rawT - pad).coerceIn(2f, maxTop)
                val r = (rawR + pad).coerceIn(min(l + 8f, maxX), maxX)
                val b = (rawB + pad).coerceIn(min(t + 8f, maxY), maxY)
                if (r <= l || b <= t) return@forEach

                val validCorners = hl.corners.size == 4 &&
                    hl.corners.all { it.first.isFinite() && it.second.isFinite() }

                if (validCorners) {
                    val poly = Path().apply {
                        val c0x = hl.corners[0].first.coerceIn(-40f, size.width + 40f)
                        val c0y = hl.corners[0].second.coerceIn(-40f, size.height + 40f)
                        moveTo(c0x, c0y)
                        for (idx in 1 until 4) {
                            val cx = hl.corners[idx].first.coerceIn(-40f, size.width + 40f)
                            val cy = hl.corners[idx].second.coerceIn(-40f, size.height + 40f)
                            lineTo(cx, cy)
                        }
                        close()
                    }
                    drawPath(poly, color = fillColor)
                    drawPath(
                        poly,
                        color = haloColor,
                        style = Stroke(width = 8f, join = StrokeJoin.Round)
                    )
                    drawPath(
                        poly,
                        color = frameColor,
                        style = Stroke(width = 4.5f, join = StrokeJoin.Round)
                    )
                } else {
                    val boxSize = Size(r - l, b - t)
                    val cr = CornerRadius(14f, 14f)
                    drawRoundRect(
                        color = fillColor,
                        topLeft = Offset(l, t),
                        size = boxSize,
                        cornerRadius = cr
                    )
                    drawRoundRect(
                        color = haloColor,
                        topLeft = Offset(l, t),
                        size = boxSize,
                        cornerRadius = cr,
                        style = Stroke(width = 8f)
                    )
                    drawRoundRect(
                        color = frameColor,
                        topLeft = Offset(l, t),
                        size = boxSize,
                        cornerRadius = cr,
                        style = Stroke(width = 4.5f)
                    )
                }

                val safeLabel = WayStoneAiService.sanitizeLiveText(hl.label)
                    .take(32)
                    .ifBlank { "CODICE" }
                val measured = runCatching {
                    textMeasurer.measure(
                        text = safeLabel,
                        style = TextStyle(
                            color = frameColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = JetBrainsMonoFontFamily
                        ),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        constraints = Constraints(maxWidth = labelMaxPx)
                    )
                }.getOrNull() ?: return@forEach

                val pillPadX = 12f
                val pillPadY = 6f
                val pillW = (measured.size.width + pillPadX * 2f).coerceAtMost(size.width - 12f)
                val pillH = (measured.size.height + pillPadY * 2f).coerceAtMost(size.height - 12f)
                if (pillW <= 4f || pillH <= 4f) return@forEach

                val pillX = l.coerceIn(6f, (size.width - pillW - 6f).coerceAtLeast(6f))
                val aboveY = t - pillH - 6f
                val pillY = if (aboveY >= 6f) {
                    aboveY
                } else {
                    (b + 6f).coerceIn(6f, (size.height - pillH - 6f).coerceAtLeast(6f))
                }

                drawRoundRect(
                    color = Color(0xCC0D1719),
                    topLeft = Offset(pillX, pillY),
                    size = Size(pillW, pillH),
                    cornerRadius = CornerRadius(pillH / 2f, pillH / 2f)
                )
                drawRoundRect(
                    color = frameColor.copy(alpha = 0.85f),
                    topLeft = Offset(pillX, pillY),
                    size = Size(pillW, pillH),
                    cornerRadius = CornerRadius(pillH / 2f, pillH / 2f),
                    style = Stroke(width = 2f)
                )
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(pillX + pillPadX, pillY + pillPadY)
                )
            }
        }

        // Top overlay controls: local engine badge + flash toggle
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Surface(
                color = Color(0xB80E1618),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(
                    1.dp,
                    if (liveHighlights.isNotEmpty()) Color(0xFFB8FFE3) else Color.White.copy(alpha = 0.25f)
                )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (liveHighlights.isNotEmpty()) Color(0xFFB8FFE3) else Color(0xFF94A3B8)
                            )
                    )
                    Text(
                        text = if (liveHighlights.isNotEmpty()) {
                            "Rilevati: ${liveHighlights.size}"
                        } else {
                            "Modello locale offline"
                        },
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        softWrap = false
                    )
                }
            }

            Surface(
                color = Color(0xB80E1618),
                shape = CircleShape,
                border = BorderStroke(
                    1.dp,
                    if (torchEnabled) Color(0xFFFFF3B0) else Color.White.copy(alpha = 0.25f)
                )
            ) {
                IconButton(
                    onClick = onToggleTorch,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("camera_torch_toggle")
                ) {
                    Icon(
                        imageVector = if (torchEnabled) AppIcons.FlashOn else AppIcons.FlashOff,
                        contentDescription = if (torchEnabled) "Spegni torcia" else "Accendi torcia",
                        tint = if (torchEnabled) Color(0xFFFFF3B0) else Color.White
                    )
                }
            }
        }

        // Bottom live recognition status pill
        if (primaryRecognizedCode != null) {
            Surface(
                color = Color(0xD90B1A16),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, Color(0xFFB8FFE3)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("camera_live_code_pill")
            ) {
                Text(
                    text = "Pronto: $primaryRecognizedCode",
                    color = Color(0xFFE6FFF4),
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
    var inSampleSize = 1
    val maxSide = maxOf(width, height)
    while (maxSide / inSampleSize > maxDim * 2) {
        inSampleSize *= 2
    }
    return inSampleSize.coerceAtLeast(1)
}

private fun decodeSampledBitmapFromUri(context: Context, uri: Uri, maxDim: Int): Bitmap? {
    fun decodeWithCap(capDim: Int): Bitmap? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val maxSide = maxOf(info.size.width, info.size.height)
                if (maxSide > capDim) {
                    val scale = capDim.toFloat() / maxSide.toFloat()
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1)
                    )
                }
            }
        } else {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            val sampleSize = if (boundsOpts.outWidth > 0 && boundsOpts.outHeight > 0) {
                calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, capDim)
            } else 1
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        }
    }

    return try {
        decodeWithCap(maxDim)
    } catch (_: OutOfMemoryError) {
        try {
            decodeWithCap((maxDim / 2).coerceAtLeast(480))
        } catch (_: Throwable) {
            null
        }
    } catch (_: Throwable) {
        null
    }
}

private fun decodeSampledBitmapFromBytes(bytes: ByteArray, rotationDegrees: Int, maxDim: Int): Bitmap? {
    if (bytes.isEmpty()) return null
    val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
    } catch (_: Throwable) {
        return null
    }
    val initialSample = if (boundsOpts.outWidth > 0 && boundsOpts.outHeight > 0) {
        calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxDim)
    } else 1

    val raw = try {
        BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = initialSample }
        )
    } catch (_: OutOfMemoryError) {
        try {
            BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply { inSampleSize = (initialSample * 2).coerceAtLeast(2) }
            )
        } catch (_: Throwable) {
            null
        }
    } catch (_: Throwable) {
        null
    } ?: return null

    if (rotationDegrees == 0) return raw
    val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
    return try {
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated !== raw && !raw.isRecycled) raw.recycle()
        rotated
    } catch (_: OutOfMemoryError) {
        raw
    } catch (_: Throwable) {
        raw
    }
}

private enum class CropDragMode {
    NONE, MOVE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT
}

private fun computeFitImageRect(container: IntSize, bitmap: Bitmap): Rect {
    if (bitmap.isRecycled || container.width <= 0 || container.height <= 0 || bitmap.width <= 0 || bitmap.height <= 0) {
        return Rect(0f, 0f, container.width.toFloat(), container.height.toFloat())
    }
    val cw = container.width.toFloat()
    val ch = container.height.toFloat()
    val scale = min(cw / bitmap.width.toFloat(), ch / bitmap.height.toFloat())
    val drawnW = bitmap.width * scale
    val drawnH = bitmap.height * scale
    val left = (cw - drawnW) / 2f
    val top = (ch - drawnH) / 2f
    return Rect(left, top, left + drawnW, top + drawnH)
}

@Composable
private fun MultiImageCropQueueDialog(
    bitmaps: List<Bitmap>,
    onFinishSingle: (Bitmap) -> Unit,
    onFinishBatch: (List<Bitmap>) -> Unit,
    onDismiss: () -> Unit
) {
    var currentIndex by remember(bitmaps) { mutableIntStateOf(0) }
    val collectedCropped = remember(bitmaps) { mutableStateListOf<Bitmap>() }
    val handedOutBitmaps = remember(bitmaps) { mutableSetOf<Bitmap>() }
    val currentBitmap = bitmaps.getOrNull(currentIndex) ?: return

    DisposableEffect(bitmaps) {
        onDispose {
            (bitmaps + collectedCropped).forEach { bmp ->
                if (bmp !in handedOutBitmaps && !bmp.isRecycled) {
                    bmp.recycle()
                }
            }
        }
    }

    val density = LocalDensity.current
    val handleHitRadiusPx = with(density) { 36.dp.toPx() }
    val minSquareSidePx = with(density) { 64.dp.toPx() }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val imageRect = remember(containerSize, currentBitmap) {
        computeFitImageRect(containerSize, currentBitmap)
    }

    var sqLeft by remember(currentBitmap) { mutableFloatStateOf(0f) }
    var sqTop by remember(currentBitmap) { mutableFloatStateOf(0f) }
    var sqSide by remember(currentBitmap) { mutableFloatStateOf(0f) }
    var initializedForKey by remember(currentBitmap) { mutableStateOf(false) }
    var hasUserAdjustedCrop by remember(currentBitmap) { mutableStateOf(false) }

    LaunchedEffect(imageRect, currentBitmap) {
        if (imageRect.width > 1f && imageRect.height > 1f && !initializedForKey) {
            val initialSide = (min(imageRect.width, imageRect.height) * 0.94f).coerceAtLeast(
                min(minSquareSidePx, min(imageRect.width, imageRect.height))
            )
            sqSide = initialSide
            sqLeft = imageRect.left + (imageRect.width - initialSide) / 2f
            sqTop = imageRect.top + (imageRect.height - initialSide) / 2f
            initializedForKey = true
        }
    }

    fun cropCurrentSquare(): Bitmap {
        if (currentBitmap.isRecycled || imageRect.width <= 1f || imageRect.height <= 1f || sqSide <= 1f || !hasUserAdjustedCrop) {
            return currentBitmap
        }
        val xFrac = ((sqLeft - imageRect.left) / imageRect.width).coerceIn(0f, 1f)
        val yFrac = ((sqTop - imageRect.top) / imageRect.height).coerceIn(0f, 1f)
        val wFrac = (sqSide / imageRect.width).coerceIn(0f, 1f - xFrac)
        val hFrac = (sqSide / imageRect.height).coerceIn(0f, 1f - yFrac)

        val x = (xFrac * currentBitmap.width).toInt().coerceIn(0, (currentBitmap.width - 1).coerceAtLeast(0))
        val y = (yFrac * currentBitmap.height).toInt().coerceIn(0, (currentBitmap.height - 1).coerceAtLeast(0))
        val w = (wFrac * currentBitmap.width).toInt().coerceIn(1, (currentBitmap.width - x).coerceAtLeast(1))
        val h = (hFrac * currentBitmap.height).toInt().coerceIn(1, (currentBitmap.height - y).coerceAtLeast(1))
        return try {
            Bitmap.createBitmap(currentBitmap, x, y, w, h)
        } catch (_: Throwable) {
            currentBitmap
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 28.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .heightIn(max = 760.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (bitmaps.size > 1) {
                                    "Ritaglia foto ${currentIndex + 1} di ${bitmaps.size}"
                                } else {
                                    "Ritaglia etichetta o CODE39"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Trascina il quadrato per spostarlo o tira un angolo per ridimensionarlo.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Chiudi")
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 200.dp, max = 330.dp)
                                .height(300.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF101415))
                                .onSizeChanged { containerSize = it }
                        ) {
                    if (!currentBitmap.isRecycled) {
                        Image(
                            bitmap = currentBitmap.asImageBitmap(),
                            contentDescription = "Immagine da ritagliare",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(currentBitmap, imageRect) {
                                var dragMode = CropDragMode.NONE
                                var pointerPos = Offset.Zero
                                var grabOffset = Offset.Zero

                                detectDragGestures(
                                    onDragStart = { start ->
                                        pointerPos = start
                                        val tl = Offset(sqLeft, sqTop)
                                        val tr = Offset(sqLeft + sqSide, sqTop)
                                        val bl = Offset(sqLeft, sqTop + sqSide)
                                        val br = Offset(sqLeft + sqSide, sqTop + sqSide)

                                        val dTl = hypot(start.x - tl.x, start.y - tl.y)
                                        val dTr = hypot(start.x - tr.x, start.y - tr.y)
                                        val dBl = hypot(start.x - bl.x, start.y - bl.y)
                                        val dBr = hypot(start.x - br.x, start.y - br.y)

                                        val nearest = listOf(
                                            CropDragMode.TOP_LEFT to dTl,
                                            CropDragMode.TOP_RIGHT to dTr,
                                            CropDragMode.BOTTOM_LEFT to dBl,
                                            CropDragMode.BOTTOM_RIGHT to dBr
                                        ).minByOrNull { it.second }

                                        dragMode = if (nearest != null && nearest.second <= handleHitRadiusPx) {
                                            nearest.first
                                        } else {
                                            CropDragMode.MOVE
                                        }
                                        grabOffset = when (dragMode) {
                                            CropDragMode.TOP_LEFT -> tl - start
                                            CropDragMode.TOP_RIGHT -> tr - start
                                            CropDragMode.BOTTOM_LEFT -> bl - start
                                            CropDragMode.BOTTOM_RIGHT -> br - start
                                            else -> Offset.Zero
                                        }
                                    },
                                    onDragEnd = { dragMode = CropDragMode.NONE },
                                    onDragCancel = { dragMode = CropDragMode.NONE },
                                    onDrag = { change, drag ->
                                        change.consume()
                                        hasUserAdjustedCrop = true
                                        pointerPos += drag
                                        val targetCorner = pointerPos + grabOffset
                                        if (imageRect.width <= 1f || imageRect.height <= 1f) return@detectDragGestures
                                        val minSide = min(minSquareSidePx, min(imageRect.width, imageRect.height))

                                        when (dragMode) {
                                            CropDragMode.MOVE -> {
                                                val maxL = (imageRect.right - sqSide).coerceAtLeast(imageRect.left)
                                                val maxT = (imageRect.bottom - sqSide).coerceAtLeast(imageRect.top)
                                                sqLeft = (sqLeft + drag.x).coerceIn(imageRect.left, maxL)
                                                sqTop = (sqTop + drag.y).coerceIn(imageRect.top, maxT)
                                            }
                                            CropDragMode.BOTTOM_RIGHT -> {
                                                val maxSide = min(imageRect.right - sqLeft, imageRect.bottom - sqTop)
                                                val desired = max(targetCorner.x - sqLeft, targetCorner.y - sqTop)
                                                sqSide = desired.coerceIn(minSide, maxSide.coerceAtLeast(minSide))
                                            }
                                            CropDragMode.TOP_LEFT -> {
                                                val anchorX = sqLeft + sqSide
                                                val anchorY = sqTop + sqSide
                                                val maxSide = min(anchorX - imageRect.left, anchorY - imageRect.top)
                                                val desired = max(anchorX - targetCorner.x, anchorY - targetCorner.y)
                                                val newSide = desired.coerceIn(minSide, maxSide.coerceAtLeast(minSide))
                                                sqSide = newSide
                                                sqLeft = anchorX - newSide
                                                sqTop = anchorY - newSide
                                            }
                                            CropDragMode.TOP_RIGHT -> {
                                                val anchorX = sqLeft
                                                val anchorY = sqTop + sqSide
                                                val maxSide = min(imageRect.right - anchorX, anchorY - imageRect.top)
                                                val desired = max(targetCorner.x - anchorX, anchorY - targetCorner.y)
                                                val newSide = desired.coerceIn(minSide, maxSide.coerceAtLeast(minSide))
                                                sqSide = newSide
                                                sqTop = anchorY - newSide
                                            }
                                            CropDragMode.BOTTOM_LEFT -> {
                                                val anchorX = sqLeft + sqSide
                                                val anchorY = sqTop
                                                val maxSide = min(anchorX - imageRect.left, imageRect.bottom - anchorY)
                                                val desired = max(anchorX - targetCorner.x, targetCorner.y - anchorY)
                                                val newSide = desired.coerceIn(minSide, maxSide.coerceAtLeast(minSide))
                                                sqSide = newSide
                                                sqLeft = anchorX - newSide
                                            }
                                            CropDragMode.NONE -> Unit
                                        }
                                    }
                                )
                            }
                    ) {
                        if (sqSide > 1f) {
                            val scrimColor = Color.Black.copy(alpha = 0.56f)
                            val emerald = Color(0xFF3AD992)
                            val darkCenter = Color(0xFF1C2123)

                            // Scrim around the clear square crop region
                            drawRect(scrimColor, topLeft = Offset.Zero, size = Size(size.width, sqTop.coerceAtLeast(0f)))
                            drawRect(
                                scrimColor,
                                topLeft = Offset(0f, sqTop + sqSide),
                                size = Size(size.width, (size.height - (sqTop + sqSide)).coerceAtLeast(0f))
                            )
                            drawRect(
                                scrimColor,
                                topLeft = Offset(0f, sqTop),
                                size = Size(sqLeft.coerceAtLeast(0f), sqSide)
                            )
                            drawRect(
                                scrimColor,
                                topLeft = Offset(sqLeft + sqSide, sqTop),
                                size = Size((size.width - (sqLeft + sqSide)).coerceAtLeast(0f), sqSide)
                            )

                            // Subtle rule-of-thirds inside square
                            val third = sqSide / 3f
                            val gridColor = emerald.copy(alpha = 0.30f)
                            drawLine(gridColor, Offset(sqLeft + third, sqTop), Offset(sqLeft + third, sqTop + sqSide), strokeWidth = 2f)
                            drawLine(gridColor, Offset(sqLeft + third * 2f, sqTop), Offset(sqLeft + third * 2f, sqTop + sqSide), strokeWidth = 2f)
                            drawLine(gridColor, Offset(sqLeft, sqTop + third), Offset(sqLeft + sqSide, sqTop + third), strokeWidth = 2f)
                            drawLine(gridColor, Offset(sqLeft, sqTop + third * 2f), Offset(sqLeft + sqSide, sqTop + third * 2f), strokeWidth = 2f)

                            // Square border
                            drawRect(
                                color = emerald,
                                topLeft = Offset(sqLeft, sqTop),
                                size = Size(sqSide, sqSide),
                                style = Stroke(width = 6f)
                            )

                            // Draggable corner handles
                            val corners = listOf(
                                Offset(sqLeft, sqTop),
                                Offset(sqLeft + sqSide, sqTop),
                                Offset(sqLeft, sqTop + sqSide),
                                Offset(sqLeft + sqSide, sqTop + sqSide)
                            )
                            corners.forEach { corner ->
                                drawCircle(color = emerald, radius = 18f, center = corner)
                                drawCircle(color = darkCenter, radius = 9f, center = corner)
                            }
                        }
                    }
                    }
                }

                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 18.dp)
                ) {
                    if (bitmaps.size > 1) {
                        OutlinedButton(
                            onClick = {
                                val remaining = bitmaps.drop(currentIndex)
                                val outList = collectedCropped.toList() + remaining
                                handedOutBitmaps.addAll(outList)
                                onFinishBatch(outList)
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                            modifier = Modifier
                                .weight(1.1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Analizza tutte (${bitmaps.size})", softWrap = false, maxLines = 1)
                        }
                        Button(
                            onClick = {
                                collectedCropped.add(cropCurrentSquare())
                                if (currentIndex + 1 < bitmaps.size) {
                                    currentIndex++
                                } else {
                                    val outList = collectedCropped.toList()
                                    handedOutBitmaps.addAll(outList)
                                    onFinishBatch(outList)
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                            modifier = Modifier
                                .weight(0.9f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = if (currentIndex + 1 < bitmaps.size) "Avanti" else "Analizza tutte",
                                softWrap = false,
                                maxLines = 1,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Annulla", softWrap = false)
                        }
                        Button(
                            onClick = {
                                val cropped = cropCurrentSquare()
                                handedOutBitmaps.add(cropped)
                                onFinishSingle(cropped)
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1.4f)
                                .heightIn(min = 48.dp)
                                .testTag("confirm_crop_button")
                        ) {
                            Text(
                                text = if (hasUserAdjustedCrop) "Analizza Ritaglio" else "Analizza foto intera",
                                softWrap = false,
                                maxLines = 1,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun MultiUriBatchCropDialog(
    uris: List<Uri>,
    initialAddToRoute: Boolean,
    canAddMore: Boolean,
    onAddMorePhotos: () -> Unit,
    onStartBatch: (Map<Int, BatchCropSpec>, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var currentIndex by remember { mutableIntStateOf(0) }
    val safeIndex = currentIndex.coerceIn(0, (uris.size - 1).coerceAtLeast(0))
    LaunchedEffect(uris.size) {
        val clamped = currentIndex.coerceIn(0, (uris.size - 1).coerceAtLeast(0))
        if (clamped != currentIndex) currentIndex = clamped
    }

    val currentUri = uris.getOrNull(safeIndex) ?: return
    val cropSpecs = remember { mutableStateMapOf<Int, BatchCropSpec>() }
    var addToRoute by remember { mutableStateOf(initialAddToRoute) }

    var loadedBitmap by remember(currentUri) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(currentUri) { mutableStateOf(true) }

    LaunchedEffect(currentUri) {
        isLoading = true
        val bmp = withContext(Dispatchers.IO) {
            decodeSampledBitmapFromUri(context, currentUri, maxDim = 1080)
        }
        loadedBitmap = bmp
        isLoading = false
    }

    DisposableEffect(loadedBitmap) {
        val bmpToDispose = loadedBitmap
        onDispose {
            if (bmpToDispose != null && !bmpToDispose.isRecycled) {
                bmpToDispose.recycle()
            }
        }
    }

    val density = LocalDensity.current
    val handleHitRadiusPx = with(density) { 36.dp.toPx() }
    val minSquareSidePx = with(density) { 64.dp.toPx() }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val imageRect = remember(containerSize, loadedBitmap) {
        val bmp = loadedBitmap
        if (bmp == null || bmp.isRecycled) Rect.Zero else computeFitImageRect(containerSize, bmp)
    }

    var sqLeft by remember(currentUri) { mutableFloatStateOf(0f) }
    var sqTop by remember(currentUri) { mutableFloatStateOf(0f) }
    var sqSide by remember(currentUri) { mutableFloatStateOf(0f) }
    var initializedForKey by remember(currentUri) { mutableStateOf(false) }
    var hasUserAdjustedCrop by remember(currentUri) { mutableStateOf(false) }

    LaunchedEffect(imageRect, currentUri, loadedBitmap) {
        if (loadedBitmap != null && !loadedBitmap!!.isRecycled && imageRect.width > 1f && imageRect.height > 1f && !initializedForKey) {
            val savedSpec = cropSpecs[safeIndex]
            if (savedSpec != null) {
                sqLeft = imageRect.left + savedSpec.xFrac * imageRect.width
                sqTop = imageRect.top + savedSpec.yFrac * imageRect.height
                sqSide = (savedSpec.wFrac * imageRect.width).coerceAtLeast(
                    min(minSquareSidePx, min(imageRect.width, imageRect.height))
                )
                hasUserAdjustedCrop = true
            } else {
                val initialSide = (min(imageRect.width, imageRect.height) * 0.94f).coerceAtLeast(
                    min(minSquareSidePx, min(imageRect.width, imageRect.height))
                )
                sqSide = initialSide
                sqLeft = imageRect.left + (imageRect.width - initialSide) / 2f
                sqTop = imageRect.top + (imageRect.height - initialSide) / 2f
            }
            initializedForKey = true
        }
    }

    fun captureCurrentSpec(): BatchCropSpec? {
        if (imageRect.width <= 1f || imageRect.height <= 1f || sqSide <= 1f) return null
        val xFrac = ((sqLeft - imageRect.left) / imageRect.width).coerceIn(0f, 1f)
        val yFrac = ((sqTop - imageRect.top) / imageRect.height).coerceIn(0f, 1f)
        val wFrac = (sqSide / imageRect.width).coerceIn(0f, 1f - xFrac)
        val hFrac = (sqSide / imageRect.height).coerceIn(0f, 1f - yFrac)
        return BatchCropSpec(xFrac, yFrac, wFrac, hFrac)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 28.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .heightIn(max = 760.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (uris.size > 1) {
                                    "Foto ${safeIndex + 1} di ${uris.size} (max $MAX_MULTI_PHOTO_SELECTION)"
                                } else {
                                    "Ritaglia etichetta o CODE39"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (uris.size > 1) {
                                    "Puoi avviare subito tutte le ${uris.size} foto o ritagliare solo quelle storte."
                                } else {
                                    "Trascina il quadrato per spostarlo o tira un angolo per ridimensionarlo."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Chiudi")
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 190.dp, max = 310.dp)
                                .height(275.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF101415))
                                .onSizeChanged { containerSize = it }
                        ) {
                    val bmp = loadedBitmap
                    if (isLoading || bmp == null || bmp.isRecycled) {
                        CircularProgressIndicator()
                    } else {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Anteprima foto ${safeIndex + 1}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )

                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(currentUri, imageRect) {
                                    var dragMode = CropDragMode.NONE
                                    var pointerPos = Offset.Zero
                                    var grabOffset = Offset.Zero

                                    detectDragGestures(
                                        onDragStart = { start ->
                                            pointerPos = start
                                            val tl = Offset(sqLeft, sqTop)
                                            val tr = Offset(sqLeft + sqSide, sqTop)
                                            val bl = Offset(sqLeft, sqTop + sqSide)
                                            val br = Offset(sqLeft + sqSide, sqTop + sqSide)

                                            val dTl = hypot(start.x - tl.x, start.y - tl.y)
                                            val dTr = hypot(start.x - tr.x, start.y - tr.y)
                                            val dBl = hypot(start.x - bl.x, start.y - bl.y)
                                            val dBr = hypot(start.x - br.x, start.y - br.y)

                                            val nearest = listOf(
                                                CropDragMode.TOP_LEFT to dTl,
                                                CropDragMode.TOP_RIGHT to dTr,
                                                CropDragMode.BOTTOM_LEFT to dBl,
                                                CropDragMode.BOTTOM_RIGHT to dBr
                                            ).minByOrNull { it.second }

                                            dragMode = if (nearest != null && nearest.second <= handleHitRadiusPx) {
                                                nearest.first
                                            } else {
                                                CropDragMode.MOVE
                                            }
                                            grabOffset = when (dragMode) {
                                                CropDragMode.TOP_LEFT -> tl - start
                                                CropDragMode.TOP_RIGHT -> tr - start
                                                CropDragMode.BOTTOM_LEFT -> bl - start
                                                CropDragMode.BOTTOM_RIGHT -> br - start
                                                else -> Offset.Zero
                                            }
                                        },
                                        onDragEnd = { dragMode = CropDragMode.NONE },
                                        onDragCancel = { dragMode = CropDragMode.NONE },
                                        onDrag = { change, drag ->
                                            change.consume()
                                            hasUserAdjustedCrop = true
                                            pointerPos += drag
                                            val targetCorner = pointerPos + grabOffset
                                            if (imageRect.width <= 1f || imageRect.height <= 1f) return@detectDragGestures
                                            val minSide = min(minSquareSidePx, min(imageRect.width, imageRect.height))

                                            when (dragMode) {
                                                CropDragMode.MOVE -> {
                                                    val maxL = (imageRect.right - sqSide).coerceAtLeast(imageRect.left)
                                                    val maxT = (imageRect.bottom - sqSide).coerceAtLeast(imageRect.top)
                                                    sqLeft = (sqLeft + drag.x).coerceIn(imageRect.left, maxL)
                                                    sqTop = (sqTop + drag.y).coerceIn(imageRect.top, maxT)
                                                }
                                                CropDragMode.BOTTOM_RIGHT -> {
                                                    val maxSide = min(imageRect.right - sqLeft, imageRect.bottom - sqTop)
                                                    val desired = max(targetCorner.x - sqLeft, targetCorner.y - sqTop)
                                                    sqSide = desired.coerceIn(minSide, maxSide.coerceAtLeast(minSide))
                                                }
                                                CropDragMode.TOP_LEFT -> {
                                                    val anchorX = sqLeft + sqSide
                                                    val anchorY = sqTop + sqSide
                                                    val maxSide = min(anchorX - imageRect.left, anchorY - imageRect.top)
                                                    val desired = max(anchorX - targetCorner.x, anchorY - targetCorner.y)
                                                    val newSide = desired.coerceIn(minSide, maxSide.coerceAtLeast(minSide))
                                                    sqSide = newSide
                                                    sqLeft = anchorX - newSide
                                                    sqTop = anchorY - newSide
                                                }
                                                CropDragMode.TOP_RIGHT -> {
                                                    val anchorX = sqLeft
                                                    val anchorY = sqTop + sqSide
                                                    val maxSide = min(imageRect.right - anchorX, anchorY - imageRect.top)
                                                    val desired = max(targetCorner.x - anchorX, anchorY - targetCorner.y)
                                                    val newSide = desired.coerceIn(minSide, maxSide.coerceAtLeast(minSide))
                                                    sqSide = newSide
                                                    sqTop = anchorY - newSide
                                                }
                                                CropDragMode.BOTTOM_LEFT -> {
                                                    val anchorX = sqLeft + sqSide
                                                    val anchorY = sqTop
                                                    val maxSide = min(anchorX - imageRect.left, imageRect.bottom - anchorY)
                                                    val desired = max(anchorX - targetCorner.x, targetCorner.y - anchorY)
                                                    val newSide = desired.coerceIn(minSide, maxSide.coerceAtLeast(minSide))
                                                    sqSide = newSide
                                                    sqLeft = anchorX - newSide
                                                }
                                                CropDragMode.NONE -> Unit
                                            }
                                        }
                                    )
                                }
                        ) {
                            if (sqSide > 1f) {
                                val scrimColor = Color.Black.copy(alpha = 0.56f)
                                val emerald = Color(0xFF3AD992)
                                val darkCenter = Color(0xFF1C2123)

                                drawRect(scrimColor, topLeft = Offset.Zero, size = Size(size.width, sqTop.coerceAtLeast(0f)))
                                drawRect(
                                    scrimColor,
                                    topLeft = Offset(0f, sqTop + sqSide),
                                    size = Size(size.width, (size.height - (sqTop + sqSide)).coerceAtLeast(0f))
                                )
                                drawRect(
                                    scrimColor,
                                    topLeft = Offset(0f, sqTop),
                                    size = Size(sqLeft.coerceAtLeast(0f), sqSide)
                                )
                                drawRect(
                                    scrimColor,
                                    topLeft = Offset(sqLeft + sqSide, sqTop),
                                    size = Size((size.width - (sqLeft + sqSide)).coerceAtLeast(0f), sqSide)
                                )

                                val third = sqSide / 3f
                                val gridColor = emerald.copy(alpha = 0.30f)
                                drawLine(gridColor, Offset(sqLeft + third, sqTop), Offset(sqLeft + third, sqTop + sqSide), strokeWidth = 2f)
                                drawLine(gridColor, Offset(sqLeft + third * 2f, sqTop), Offset(sqLeft + third * 2f, sqTop + sqSide), strokeWidth = 2f)
                                drawLine(gridColor, Offset(sqLeft, sqTop + third), Offset(sqLeft + sqSide, sqTop + third), strokeWidth = 2f)
                                drawLine(gridColor, Offset(sqLeft, sqTop + third * 2f), Offset(sqLeft + sqSide, sqTop + third * 2f), strokeWidth = 2f)

                                drawRect(
                                    color = emerald,
                                    topLeft = Offset(sqLeft, sqTop),
                                    size = Size(sqSide, sqSide),
                                    style = Stroke(width = 6f)
                                )

                                listOf(
                                    Offset(sqLeft, sqTop),
                                    Offset(sqLeft + sqSide, sqTop),
                                    Offset(sqLeft, sqTop + sqSide),
                                    Offset(sqLeft + sqSide, sqTop + sqSide)
                                ).forEach { corner ->
                                    drawCircle(color = emerald, radius = 18f, center = corner)
                                    drawCircle(color = darkCenter, radius = 9f, center = corner)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                ) {
                    Checkbox(checked = addToRoute, onCheckedChange = { addToRoute = it })
                    Text(
                        text = "Aggiungi al giro attivo",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    if (canAddMore) {
                        TextButton(
                            onClick = onAddMorePhotos,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Altre foto", softWrap = false)
                        }
                    }
                }

                if (uris.size > 1) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                    ) {
                        TextButton(
                            onClick = {
                                captureCurrentSpec()?.let { cropSpecs[safeIndex] = it }
                                if (safeIndex > 0) currentIndex = safeIndex - 1
                            },
                            enabled = safeIndex > 0,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text("← Precedente", softWrap = false)
                        }
                        TextButton(
                            onClick = {
                                captureCurrentSpec()?.let { cropSpecs[safeIndex] = it }
                                if (safeIndex + 1 < uris.size) currentIndex = safeIndex + 1
                            },
                            enabled = safeIndex + 1 < uris.size,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Salva ritaglio →", softWrap = false)
                        }
                    }
                }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 18.dp)
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(0.75f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Annulla", softWrap = false)
                    }
                    Button(
                        onClick = {
                            if (hasUserAdjustedCrop || cropSpecs.containsKey(safeIndex)) {
                                captureCurrentSpec()?.let { cropSpecs[safeIndex] = it }
                            }
                            onStartBatch(cropSpecs.toMap(), addToRoute)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1.45f)
                            .heightIn(min = 48.dp)
                            .testTag("confirm_crop_button")
                    ) {
                        Text(
                            text = when {
                                uris.size > 1 -> "Analizza tutte (${uris.size})"
                                hasUserAdjustedCrop || cropSpecs.containsKey(safeIndex) -> "Analizza Ritaglio"
                                else -> "Analizza foto intera"
                            },
                            softWrap = false,
                            maxLines = 1,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        }
    }
}
