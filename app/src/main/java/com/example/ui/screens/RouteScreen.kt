package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ai.AddressLookupCandidate
import com.example.ai.MapsSourceLink
import com.example.ai.RoadRoutingEngine
import com.example.data.local.CourierRouteEntity
import com.example.data.local.DeliveryStopEntity
import com.example.data.local.ScannedParcelEntity
import com.example.data.local.UserPreferences
import com.example.ui.StopWithParcels
import com.example.ui.WayStoneViewModel
import com.example.ui.components.AppIcons
import com.example.ui.components.CreditsWatermarkFooter
import com.example.ui.components.InAppMapPreview
import com.example.ui.components.MapPinPickerDialog
import com.example.ui.components.RealTimeAddressField
import com.example.ui.components.ScanImageInspectorDialog
import com.example.ui.components.ScanImageThumbnailBadge
import com.example.ui.components.WayStoneArtIcon
import com.example.ui.components.WayStoneIcon
import com.example.ui.theme.LocalWayStoneColors
import com.example.util.DeviceHelpers
import com.example.util.LocalWayStoneSound
import com.example.util.UserCoordinates
import com.example.util.WayStoneSfx
import com.example.util.playSfx
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteScreen(
    viewModel: WayStoneViewModel,
    onNavigateToScanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sfx = LocalWayStoneSound.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val routes by viewModel.activeRoutes.collectAsStateWithLifecycle()
    val currentRoute by viewModel.currentRoute.collectAsStateWithLifecycle()
    val stopsWithParcels by viewModel.stopsWithParcels.collectAsStateWithLifecycle()
    val icyRoads by viewModel.allIcyRoads.collectAsStateWithLifecycle()
    val userLocation by viewModel.userLocation.collectAsStateWithLifecycle()
    val isNavigating by viewModel.isNavigatingRoute.collectAsStateWithLifecycle()
    val activePopupStop by viewModel.showDeliveryPopupForStop.collectAsStateWithLifecycle()
    val arrivedAtStopId by viewModel.arrivedAtStopId.collectAsStateWithLifecycle()
    val mapsSources by viewModel.mapsSources.collectAsStateWithLifecycle()
    val needsReoptimize by viewModel.needsReoptimizeAfterFix.collectAsStateWithLifecycle()
    val isUserSignedIn by viewModel.isUserSignedIn.collectAsStateWithLifecycle()
    val hasPersonalApiKey by viewModel.hasPersonalApiKey.collectAsStateWithLifecycle()
    val learnedAddresses by viewModel.learnedAddresses.collectAsStateWithLifecycle()
    val isRecheckingAi by viewModel.isRecheckingAi.collectAsStateWithLifecycle()
    val aiRecheckProgress by viewModel.aiRecheckProgress.collectAsStateWithLifecycle()
    val isOptimizingRoute by viewModel.isOptimizingRoute.collectAsStateWithLifecycle()

    val isVoiceListening by viewModel.voiceHelper.isSessionActive.collectAsStateWithLifecycle()
    val lastHeardSpeech by viewModel.voiceHelper.lastHeardText.collectAsStateWithLifecycle()
    val voiceError by viewModel.voiceHelper.voiceError.collectAsStateWithLifecycle()

    val routePolyline = remember(currentRoute?.routePolylineJson) {
        RoadRoutingEngine.decodeRoutePolyline(currentRoute?.routePolylineJson.orEmpty())
    }

    var showRoutesList by remember { mutableStateOf(false) }
    var showConfigPanel by remember { mutableStateOf(false) }
    var showAddStopDialog by remember { mutableStateOf(false) }
    var showNewRouteDialog by remember { mutableStateOf(false) }
    var stopToPickOnMap by remember { mutableStateOf<DeliveryStopEntity?>(null) }
    var pendingEditedAddressForMapPin by remember { mutableStateOf<String?>(null) }
    var inspectingStopItem by remember { mutableStateOf<StopWithParcels?>(null) }
    var showMapsSourcesExpanded by remember { mutableStateOf(false) }
    var showReenablePickerDialog by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var hasOverlayPermission by remember { mutableStateOf(DeviceHelpers.hasOverlayPermission(context)) }
    var hasAccessibilityAutoConfirm by remember {
        mutableStateOf(DeviceHelpers.isMapsAutoConfirmAccessibilityEnabled(context))
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = DeviceHelpers.hasOverlayPermission(context)
                hasAccessibilityAutoConfirm = DeviceHelpers.isMapsAutoConfirmAccessibilityEnabled(context)
                viewModel.ensureOverlayRunningIfEligible()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) viewModel.refreshUserLocation()
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.setVoiceCommandsListening(true)
    }

    fun requestCenterOnUser() {
        val hasFine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            viewModel.refreshUserLocation()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    fun toggleVoiceAssistant() {
        if (isVoiceListening) {
            viewModel.setVoiceCommandsListening(false)
        } else {
            val hasAudio = ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasAudio) {
                viewModel.setVoiceCommandsListening(true)
            } else {
                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val pendingStops = stopsWithParcels.filter { !it.stop.isDelivered }
    val deliveredStops = remember(stopsWithParcels) {
        stopsWithParcels
            .filter { it.stop.isDelivered }
            .sortedWith(
                compareByDescending<StopWithParcels> { it.stop.deliveredAt ?: 0L }
                    .thenByDescending { it.stop.id }
            )
    }
    val unfoundCount = stopsWithParcels.count { !it.stop.isAddressFound }
    val flaggedCount = stopsWithParcels.count { it.stop.needsAiRecheck }
    val unflaggedUnfoundCount = stopsWithParcels.count { !it.stop.isAddressFound && !it.stop.needsAiRecheck }
    val totalPacchi = stopsWithParcels.sumOf { it.pacchiCount }
    val totalRaccomandate = stopsWithParcels.sumOf { it.raccomandateCount }

    var currentMinuteTick by remember { mutableLongStateOf(System.currentTimeMillis() / 60_000L) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            currentMinuteTick = System.currentTimeMillis() / 60_000L
        }
    }

    val estimatedStopMinutesTotal = pendingStops.size * prefs.avgStopMinutes
    val driveMinutes = currentRoute?.estimatedDriveMinutes ?: (pendingStops.size * 4)
    val totalRemainingMinutes = driveMinutes + estimatedStopMinutesTotal
    val etaFormatted = remember(totalRemainingMinutes, currentMinuteTick) {
        val cal = Calendar.getInstance().apply { add(Calendar.MINUTE, totalRemainingMinutes) }
        SimpleDateFormat("HH:mm", Locale.ITALY).format(cal.time)
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // 1. Hero Map Preview with overlapping rounded sheet cap (granular items below keep LazyColumn scroll-to-node exact)
            item(key = "hero_map") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(262.dp)
                ) {
                    InAppMapPreview(
                        stops = stopsWithParcels,
                        icyRoads = icyRoads,
                        startLat = currentRoute?.startLat,
                        startLng = currentRoute?.startLng,
                        endLat = currentRoute?.endLat,
                        endLng = currentRoute?.endLng,
                        userLocation = userLocation,
                        isOnline = prefs.isOnlineMode,
                        isDarkTheme = prefs.isDarkMode,
                        onCenterOnUserRequest = { requestCenterOnUser() },
                        routePolyline = routePolyline,
                        routeVersion = currentRoute?.lastOptimizedAt ?: 0L,
                        activeStopId = if (isNavigating) activePopupStop?.stop?.id else null,
                        cornerRadius = 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(258.dp)
                            .align(Alignment.TopCenter)
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp)
                            .align(Alignment.BottomCenter)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(42.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.outline)
                            )
                        }
                    }
                }
            }

            // 2. Bordered AI Optimize card
            item(key = "optimize_card") {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                                viewModel.optimizeCurrentRoute()
                            }
                            .testTag("optimize_route_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp)
                        ) {
                            Icon(
                                AppIcons.AltRoute,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = if (needsReoptimize) {
                                    "Fermate corrette! Tocca qui per ricalcolare strada più veloce e breve."
                                } else {
                                    "Ottimizza su strade più veloci e brevi (aggira strade bloccate)."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            if (!isUserSignedIn) {
                item(key = "login_banner") {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    sfx.playSfx(WayStoneSfx.MENU_OPEN)
                                    viewModel.openLoginRequiredDialog()
                                }
                                .testTag("login_required_banner")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AccountCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Senza login: mappe online, routing stradale e widget Maps attivi. Accedi con Google solo per l'AI.",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = {
                                        sfx.playSfx(WayStoneSfx.MENU_OPEN)
                                        viewModel.openLoginRequiredDialog()
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Accedi", softWrap = false)
                                }
                            }
                        }
                    }
                }
            } else if (prefs.isOnlineMode && !hasPersonalApiKey) {
                item(key = "personal_key_banner") {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    sfx.playSfx(WayStoneSfx.MENU_OPEN)
                                    viewModel.openPersonalKeyDialog()
                                }
                                .testTag("personal_ai_key_prompt_banner")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Icon(
                                    imageVector = AppIcons.Key,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Collega la tua chiave Google AI Studio per scansioni AI con il tuo account (il percorso usa 0 token AI).",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = {
                                        sfx.playSfx(WayStoneSfx.MENU_OPEN)
                                        viewModel.openPersonalKeyDialog()
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Imposta", softWrap = false)
                                }
                            }
                        }
                    }
                }
            }

            // Primary 2-column action dock (Nuova fermata | Scansiona)
            item(key = "primary_actions") {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.MENU_OPEN)
                                showAddStopDialog = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("add_stop_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Nuova fermata", softWrap = false, maxLines = 1, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(6.dp))
                            WayStoneArtIcon(
                                icon = WayStoneIcon.FERMATA_PIN,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.SCAN_SHUTTER)
                                onNavigateToScanner()
                            },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("quick_scan_button")
                        ) {
                            WayStoneArtIcon(
                                icon = WayStoneIcon.CODE_BTN,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Scansiona", softWrap = false, maxLines = 1, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Unified Route summary, route switcher & configuration card
            item(key = "route_metrics_card") {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
                    RouteMetricsAndConfigCard(
                        route = currentRoute,
                        routes = routes,
                        prefs = prefs,
                        pendingCount = pendingStops.size,
                        totalCount = stopsWithParcels.size,
                        totalPacchi = totalPacchi,
                        totalRaccomandate = totalRaccomandate,
                        totalRemainingMinutes = totalRemainingMinutes,
                        etaFormatted = etaFormatted,
                        learnedCount = learnedAddresses.size,
                        showRoutesList = showRoutesList,
                        showConfig = showConfigPanel,
                        onToggleRoutesList = {
                            sfx.playSfx(if (!showRoutesList) WayStoneSfx.MENU_OPEN else WayStoneSfx.MENU_CLOSE)
                            showRoutesList = !showRoutesList
                        },
                        onToggleConfig = {
                            sfx.playSfx(if (!showConfigPanel) WayStoneSfx.MENU_OPEN else WayStoneSfx.MENU_CLOSE)
                            showConfigPanel = !showConfigPanel
                        },
                        onNewRoute = {
                            sfx.playSfx(WayStoneSfx.MENU_OPEN)
                            showNewRouteDialog = true
                        },
                        onSelectRoute = {
                            sfx.playSfx(WayStoneSfx.NAV_SELECT)
                            viewModel.switchRoute(it)
                        },
                        onArchiveRoute = {
                            sfx.playSfx(WayStoneSfx.DELIVERY_DING)
                            viewModel.archiveCurrentRouteNow()
                        },
                        onDeleteRoute = { r ->
                            sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                            viewModel.deleteRoute(r)
                        },
                        onOpenLearnedArchive = {
                            sfx.playSfx(WayStoneSfx.MENU_OPEN)
                            viewModel.openLearnedArchiveDialog()
                        },
                        onUpdateConfig = { name, start, end, useGps ->
                            if (useGps) requestCenterOnUser()
                            viewModel.updateCurrentRouteConfig(name, start, end, useGps)
                        },
                        onUpdateAvgStopMinutes = { viewModel.setAvgStopMinutes(it) },
                        onUpdateAutoArchive = { enabled, h, m -> viewModel.setAutoArchive(enabled, h, m) }
                    )
                }
            }

            // Navigation + Voice Helper card
            item(key = "nav_voice_controls") {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
                    NavigationAndVoiceControlBar(
                        isNavigating = isNavigating,
                        preferredNavEngine = prefs.preferredNavEngine,
                        floatingOverlayEnabled = prefs.floatingOverlayEnabled,
                        hasOverlayPermission = hasOverlayPermission,
                        hasAccessibilityAutoConfirm = hasAccessibilityAutoConfirm,
                        isVoiceListening = isVoiceListening,
                        lastHeardSpeech = lastHeardSpeech,
                        voiceError = voiceError,
                        activeStop = activePopupStop,
                        hasPendingStops = pendingStops.isNotEmpty(),
                        isOptimizingRoute = isOptimizingRoute,
                        deliveredCount = deliveredStops.size,
                        onSelectNavEngine = { engine -> viewModel.setPreferredNavEngine(engine) },
                        onToggleFloatingOverlay = { enabled -> viewModel.setFloatingOverlayEnabled(enabled) },
                        onRequestOverlayPermission = { DeviceHelpers.openOverlayPermissionSettings(context) },
                        onRequestAccessibilityAutoConfirm = { DeviceHelpers.openAccessibilitySettings(context) },
                        onShowOverlayNow = { viewModel.ensureOverlayRunningIfEligible() },
                        onStartNavigation = { viewModel.startInAppNavigation(announce = true) },
                        onOpenMultiStopGoogleMaps = {
                            val waypoints = pendingStops.mapNotNull { item ->
                                val lat = item.stop.latitude
                                val lng = item.stop.longitude
                                if (lat != null && lng != null) lat to lng else null
                            }
                            val fallbackAddr = pendingStops.firstOrNull()?.stop?.address.orEmpty()
                            DeviceHelpers.openMultiStopRouteInGoogleMaps(
                                context = context,
                                waypoints = waypoints,
                                destinationAddressFallback = fallbackAddr
                            )
                        },
                        onStopNavigation = { viewModel.stopInAppNavigation() },
                        onToggleVoice = { toggleVoiceAssistant() },
                        onConfirmDelivery = { viewModel.confirmActiveStopDelivery() },
                        onPreviousStop = { viewModel.goToPreviousStop() },
                        onNextStop = { viewModel.advanceToNextStop() },
                        onReoptimizeFromHere = { viewModel.reoptimizeRouteFromCurrentLocation() },
                        onReenableStopsClick = {
                            if (deliveredStops.size == 1) {
                                viewModel.reenableStop(deliveredStops.first().stop)
                            } else if (deliveredStops.size > 1) {
                                showReenablePickerDialog = true
                            }
                        }
                    )
                }
            }

            if (mapsSources.isNotEmpty()) {
                item(key = "maps_sources") {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
                        GoogleMapsAttributionCard(
                            sources = mapsSources,
                            expanded = showMapsSourcesExpanded,
                            onToggleExpand = {
                                sfx.playSfx(if (!showMapsSourcesExpanded) WayStoneSfx.MENU_OPEN else WayStoneSfx.MENU_CLOSE)
                                showMapsSourcesExpanded = !showMapsSourcesExpanded
                            }
                        )
                    }
                }
            }

            if (unfoundCount > 0 || flaggedCount > 0 || isRecheckingAi) {
                item(key = "ai_recheck_banner") {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
                        Surface(
                            color = if (unfoundCount > 0) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
                            },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                1.dp,
                                if (unfoundCount > 0) {
                                    MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                                } else {
                                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("route_ai_recheck_banner")
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = if (unfoundCount > 0) Icons.Filled.Warning else AppIcons.Flag,
                                        contentDescription = null,
                                        tint = if (unfoundCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = when {
                                            unfoundCount > 0 && flaggedCount > 0 ->
                                                "$unfoundCount indirizzi non trovati ($flaggedCount flaggate per AI). Puoi flaggare qualsiasi fermata per un 2° tentativo."
                                            unfoundCount > 0 ->
                                                "$unfoundCount indirizzi non trovati in cima: tocca 'Posiziona su mappa' o chiedi un 2° tentativo AI."
                                            else ->
                                                "$flaggedCount fermate flaggate per ricontrollo AI."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (unfoundCount > 0) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onTertiaryContainer
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                val recheckProg = aiRecheckProgress
                                if (recheckProg != null && recheckProg.total > 0) {
                                    val fraction = (recheckProg.processed.toFloat() / recheckProg.total.toFloat()).coerceIn(0f, 1f)
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = "Ricontrollo AI: ${recheckProg.processed}/${recheckProg.total}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        LinearProgressIndicator(
                                            progress = { fraction },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(4.dp))
                                        )
                                    }
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (unflaggedUnfoundCount > 0) {
                                        OutlinedButton(
                                            onClick = {
                                                sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                                viewModel.flagAllUnfoundStopsForAiRecheck()
                                            },
                                            enabled = !isRecheckingAi,
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("flag_unfound_ai_button")
                                        ) {
                                            Icon(AppIcons.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Flagga non trovati", fontSize = 12.sp, softWrap = false, maxLines = 1)
                                        }
                                    }
                                    if (flaggedCount > 0) {
                                        Button(
                                            onClick = {
                                                sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                                                viewModel.recheckFlaggedStopsWithAi()
                                            },
                                            enabled = !isRecheckingAi,
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1.2f)
                                                .heightIn(min = 48.dp)
                                                .testTag("recheck_flagged_ai_button")
                                        ) {
                                            if (isRecheckingAi) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(15.dp),
                                                    strokeWidth = 2.dp,
                                                    color = MaterialTheme.colorScheme.onPrimary
                                                )
                                            } else {
                                                Icon(AppIcons.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                            }
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                text = if (isRecheckingAi) "AI..." else "Ricontrolla AI ($flaggedCount)",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                softWrap = false,
                                                maxLines = 1
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                sfx.playSfx(WayStoneSfx.SOFT_POP)
                                                viewModel.clearAllAiRecheckFlags()
                                            },
                                            enabled = !isRecheckingAi,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("clear_ai_flags_button")
                                        ) {
                                            Text("Azzera", fontSize = 12.sp, softWrap = false)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Stops Checklist
            if (stopsWithParcels.isEmpty()) {
                item(key = "empty_stops_card") {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
                        EmptyStopsCard(
                            onAddStop = {
                                sfx.playSfx(WayStoneSfx.MENU_OPEN)
                                showAddStopDialog = true
                            },
                            onScanLabel = {
                                sfx.playSfx(WayStoneSfx.SCAN_SHUTTER)
                                onNavigateToScanner()
                            }
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = stopsWithParcels,
                    key = { _, item -> item.stop.id },
                    contentType = { _, _ -> "stop_card" }
                ) { index, item ->
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
                        StopChecklistCard(
                            displayIndex = index + 1,
                            item = item,
                            isSelectedStop = isNavigating && activePopupStop?.stop?.id == item.stop.id,
                            onSelectStop = if (isNavigating && !item.stop.isDelivered && item.stop.isAddressFound) {
                                {
                                    sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                    viewModel.selectActiveStop(item)
                                }
                            } else null,
                            onToggleDelivered = {
                                sfx.playSfx(if (!item.stop.isDelivered) WayStoneSfx.DELIVERY_DING else WayStoneSfx.PEBBLE_TAP)
                                viewModel.toggleStopDelivered(item.stop)
                            },
                            onToggleParcelTrunk = { parcel ->
                                sfx.playSfx(WayStoneSfx.SOFT_POP)
                                viewModel.toggleParcelInTrunk(parcel)
                            },
                            onChangeParcelType = { parcel, newType ->
                                sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                viewModel.updateParcelType(parcel, newType)
                            },
                            onChangeStopParcelType = { stopItem, newType ->
                                sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                viewModel.setStopParcelType(stopItem, newType)
                            },
                            onOpenGoogleMaps = {
                                sfx.playSfx(WayStoneSfx.NAV_SELECT)
                                DeviceHelpers.openInGoogleMaps(
                                    context = context,
                                    latitude = item.stop.latitude,
                                    longitude = item.stop.longitude,
                                    address = item.stop.address,
                                    navigationMode = false
                                )
                            },
                            onNavigatePreferred = {
                                sfx.playSfx(WayStoneSfx.NAV_SELECT)
                                viewModel.selectActiveStop(item)
                            },
                            preferredNavEngine = prefs.preferredNavEngine,
                            isRecheckingAi = isRecheckingAi,
                            onToggleAiRecheckFlag = {
                                sfx.playSfx(WayStoneSfx.SOFT_POP)
                                viewModel.toggleStopAiRecheckFlag(item.stop)
                            },
                            onRecheckSingleStopWithAi = {
                                sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                                viewModel.recheckSingleStopWithAi(item.stop, item.parcels)
                            },
                            onInspectScanImage = {
                                sfx.playSfx(WayStoneSfx.MENU_OPEN)
                                inspectingStopItem = item
                            },
                            onFixOnMap = {
                                sfx.playSfx(WayStoneSfx.MENU_OPEN)
                                pendingEditedAddressForMapPin = null
                                stopToPickOnMap = item.stop
                            },
                            onReenableStop = {
                                sfx.playSfx(WayStoneSfx.NAV_SELECT)
                                viewModel.reenableStop(item.stop)
                            },
                            onDeleteStop = {
                                sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                viewModel.deleteStop(item.stop)
                            }
                        )
                    }
                }
            }

            item {
                Spacer(Modifier.height(10.dp))
                CreditsWatermarkFooter()
            }
        }

        // Dynamic "Consegna effettuata" Floating Popup during active navigation
        val currentPopupStop = activePopupStop
        if (isNavigating && currentPopupStop != null) {
            ActiveDeliveryPopupBanner(
                item = currentPopupStop,
                isAtDestination = arrivedAtStopId == currentPopupStop.stop.id,
                isVoiceListening = isVoiceListening,
                onToggleVoice = { toggleVoiceAssistant() },
                onMarkDelivered = { viewModel.confirmActiveStopDelivery() },
                onPreviousStop = { viewModel.goToPreviousStop() },
                onNextStop = { viewModel.advanceToNextStop() },
                onOpenGoogleMaps = { viewModel.selectActiveStop(currentPopupStop) },
                onClose = { viewModel.stopInAppNavigation() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp)
            )
        }
    }

    stopToPickOnMap?.let { targetStop ->
        val matchingItem = stopsWithParcels.firstOrNull { it.stop.id == targetStop.id }
        val resolvedImagePath = matchingItem?.bestScanImagePath?.ifBlank { targetStop.scanImagePath }
            ?: targetStop.scanImagePath
        val stopForPicker = pendingEditedAddressForMapPin
            ?.takeIf { it.isNotBlank() }
            ?.let { targetStop.copy(address = it) }
            ?: targetStop
        MapPinPickerDialog(
            stop = stopForPicker,
            userLocation = userLocation,
            isOnline = prefs.isOnlineMode,
            isDarkTheme = prefs.isDarkMode,
            onCenterOnUserRequest = { requestCenterOnUser() },
            onConfirmCoordinates = { lat, lng, updatedAddr ->
                viewModel.fixStopCoordinatesOnMap(targetStop, lat, lng, updatedAddr)
                pendingEditedAddressForMapPin = null
                stopToPickOnMap = null
            },
            onDismiss = {
                pendingEditedAddressForMapPin = null
                stopToPickOnMap = null
            },
            scanImagePath = resolvedImagePath,
            onInspectScanImage = if (resolvedImagePath.isNotBlank() && matchingItem != null) {
                {
                    pendingEditedAddressForMapPin = null
                    stopToPickOnMap = null
                    inspectingStopItem = matchingItem
                }
            } else null,
            onSearchAddress = { q -> viewModel.searchAddressLive(q) }
        )
    }

    inspectingStopItem?.let { currentItem ->
        val targetItem = stopsWithParcels.firstOrNull { it.stop.id == currentItem.stop.id } ?: currentItem
        val primaryParcel = targetItem.parcels.firstOrNull()
        ScanImageInspectorDialog(
            imagePath = targetItem.bestScanImagePath,
            initialAddress = targetItem.stop.address,
            initialRecipient = targetItem.stop.recipientName,
            initialPhone = targetItem.stop.phoneNumber,
            initialDetails = targetItem.stop.notes.ifBlank {
                primaryParcel?.details.orEmpty()
            },
            initialParcelType = primaryParcel?.parcelType ?: "PACCO",
            initialInTrunk = targetItem.parcels.any { it.inTrunk },
            showCode39Field = false,
            showParcelTypeSelector = true,
            isOnline = prefs.isOnlineMode,
            isRecheckingAi = isRecheckingAi,
            onSearchAddress = { q -> viewModel.searchAddressLive(q) },
            onOpenMapPin = { currentAddr ->
                pendingEditedAddressForMapPin = currentAddr
                stopToPickOnMap = targetItem.stop
            },
            onRetryWithAi = {
                sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                viewModel.recheckSingleStopWithAi(targetItem.stop, targetItem.parcels)
            },
            onSaveCorrections = { _, addr, rec, phone, details, parcelType, inTrunk, selLat, selLng ->
                viewModel.correctScannedStopAndParcel(
                    stop = targetItem.stop,
                    parcels = targetItem.parcels,
                    editedAddress = addr,
                    editedRecipient = rec,
                    editedPhone = phone,
                    editedDetails = details,
                    editedParcelType = parcelType,
                    editedInTrunk = inTrunk,
                    overrideLat = selLat,
                    overrideLng = selLng
                )
                inspectingStopItem = null
            },
            onDismiss = { inspectingStopItem = null }
        )
    }

    if (showAddStopDialog) {
        AddManualStopDialog(
            userLocation = userLocation,
            isOnline = prefs.isOnlineMode,
            isDarkTheme = prefs.isDarkMode,
            onCenterOnUserRequest = { requestCenterOnUser() },
            onSearchAddress = { q -> viewModel.searchAddressLive(q) },
            onDismiss = { showAddStopDialog = false },
            onConfirm = { addr, rec, phone, type, trunk, details, lat, lng ->
                sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                viewModel.addManualStop(
                    address = addr,
                    recipientName = rec,
                    phoneNumber = phone,
                    parcelType = type,
                    inTrunk = trunk,
                    details = details,
                    manualLat = lat,
                    manualLng = lng
                )
                showAddStopDialog = false
            }
        )
    }

    if (showNewRouteDialog) {
        NewRouteDialog(
            onDismiss = { showNewRouteDialog = false },
            onCreate = { name, start, end ->
                sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                viewModel.createNewRoute(name, start, end)
                showNewRouteDialog = false
            }
        )
    }

    if (showReenablePickerDialog && deliveredStops.isNotEmpty()) {
        ReenableStopPickerDialog(
            deliveredStops = deliveredStops,
            onReenableStop = { target ->
                sfx.playSfx(WayStoneSfx.NAV_SELECT)
                viewModel.reenableStop(target)
                showReenablePickerDialog = false
            },
            onDismiss = { showReenablePickerDialog = false }
        )
    }
}

@Composable
private fun RouteSelectorStrip(
    routes: List<CourierRouteEntity>,
    currentRoute: CourierRouteEntity?,
    onSelectRoute: (Long) -> Unit,
    onNewRoute: () -> Unit,
    onArchiveRoute: () -> Unit,
    onDeleteRoute: (CourierRouteEntity) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            routes.forEach { route ->
                val selected = route.id == currentRoute?.id
                FilterChip(
                    selected = selected,
                    onClick = { onSelectRoute(route.id) },
                    label = { Text(route.name, softWrap = false) },
                    trailingIcon = if (selected && routes.size > 1) {
                        {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = "Elimina giro",
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { onDeleteRoute(route) }
                            )
                        }
                    } else null
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            FilledTonalButton(
                onClick = onNewRoute,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("new_route_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Nuovo giro", softWrap = false, maxLines = 1, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onArchiveRoute,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("archive_route_button")
            ) {
                Icon(AppIcons.Archive, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Archivia", softWrap = false, maxLines = 1, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun RouteMetricsAndConfigCard(
    route: CourierRouteEntity?,
    routes: List<CourierRouteEntity>,
    prefs: UserPreferences,
    pendingCount: Int,
    totalCount: Int,
    totalPacchi: Int,
    totalRaccomandate: Int,
    totalRemainingMinutes: Int,
    etaFormatted: String,
    learnedCount: Int,
    showRoutesList: Boolean,
    showConfig: Boolean,
    onToggleRoutesList: () -> Unit,
    onToggleConfig: () -> Unit,
    onNewRoute: () -> Unit,
    onSelectRoute: (Long) -> Unit,
    onArchiveRoute: () -> Unit,
    onDeleteRoute: (CourierRouteEntity) -> Unit,
    onOpenLearnedArchive: () -> Unit,
    onUpdateConfig: (String, String, String, Boolean) -> Unit,
    onUpdateAvgStopMinutes: (Int) -> Unit,
    onUpdateAutoArchive: (Boolean, Int, Int) -> Unit
) {
    val sfx = LocalWayStoneSound.current
    val semantic = LocalWayStoneColors.current
    var nameInput by remember(route?.id, route?.name) { mutableStateOf(route?.name.orEmpty()) }
    var startInput by remember(route?.id, route?.startAddress) { mutableStateOf(route?.startAddress.orEmpty()) }
    var endInput by remember(route?.id, route?.endAddress) { mutableStateOf(route?.endAddress.orEmpty()) }
    var archiveHour by remember(prefs.autoArchiveHour) { mutableIntStateOf(prefs.autoArchiveHour) }
    var archiveMinute by remember(prefs.autoArchiveMinute) { mutableIntStateOf(prefs.autoArchiveMinute) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = route?.name ?: "Giro Principale",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$pendingCount/$totalCount rimaste • Fine $etaFormatted (~${totalRemainingMinutes}m)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(6.dp))
                FilterChip(
                    selected = showRoutesList,
                    onClick = onToggleRoutesList,
                    leadingIcon = {
                        WayStoneArtIcon(
                            icon = WayStoneIcon.LIST,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("Giri (${routes.size})", softWrap = false, fontSize = 12.sp) },
                    modifier = Modifier.testTag("toggle_routes_list_button")
                )
                IconButton(
                    onClick = onToggleConfig,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("toggle_route_config_button")
                ) {
                    Icon(
                        imageVector = AppIcons.Tune,
                        contentDescription = "Configura giro",
                        tint = if (showConfig) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    color = semantic.paccoContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        WayStoneArtIcon(
                            icon = WayStoneIcon.PACCO,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Pacchi: $totalPacchi", style = MaterialTheme.typography.labelMedium, color = semantic.paccoAccent, softWrap = false)
                    }
                }
                Surface(
                    color = semantic.raccomandataContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        WayStoneArtIcon(
                            icon = WayStoneIcon.RACCOMANDATA,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Raccomandate: $totalRaccomandate", style = MaterialTheme.typography.labelMedium, color = semantic.raccomandataAccent, softWrap = false)
                    }
                }
            }

            AnimatedVisibility(
                visible = showRoutesList,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    Spacer(Modifier.height(10.dp))
                    RouteSelectorStrip(
                        routes = routes,
                        currentRoute = route,
                        onSelectRoute = onSelectRoute,
                        onNewRoute = onNewRoute,
                        onArchiveRoute = onArchiveRoute,
                        onDeleteRoute = onDeleteRoute
                    )
                }
            }

            AnimatedVisibility(
                visible = showConfig,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Nome del giro") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = startInput,
                            onValueChange = { startInput = it },
                            label = { Text("Partenza") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        IconButton(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.NAV_SELECT)
                                onUpdateConfig(nameInput, startInput, endInput, true)
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(AppIcons.MyLocation, contentDescription = "Usa posizione attuale", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = endInput,
                        onValueChange = { endInput = it },
                        label = { Text("Arrivo / Deposito finale") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Icon(AppIcons.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Durata media fermata:", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        IconButton(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.SOFT_POP)
                                onUpdateAvgStopMinutes(prefs.avgStopMinutes - 1)
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Text("-", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        }
                        Text("${prefs.avgStopMinutes} min", style = MaterialTheme.typography.labelLarge)
                        IconButton(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.SOFT_POP)
                                onUpdateAvgStopMinutes(prefs.avgStopMinutes + 1)
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Text("+", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Archiviazione automatica", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Ogni giorno alle ${String.format(Locale.ITALY, "%02d:%02d", archiveHour, archiveMinute)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.SOFT_POP)
                                archiveHour = (archiveHour + 1) % 24
                                onUpdateAutoArchive(prefs.autoArchiveEnabled, archiveHour, archiveMinute)
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Text("+1h", style = MaterialTheme.typography.labelMedium)
                        }
                        Switch(
                            checked = prefs.autoArchiveEnabled,
                            onCheckedChange = {
                                sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                                onUpdateAutoArchive(it, archiveHour, archiveMinute)
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onOpenLearnedArchive,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("route_learned_archive_button")
                    ) {
                        Icon(
                            imageVector = AppIcons.EditLocationAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Archivio coordinate salvate ($learnedCount)",
                            style = MaterialTheme.typography.labelLarge,
                            softWrap = false,
                            maxLines = 1
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            sfx.playSfx(WayStoneSfx.DELIVERY_DING)
                            onUpdateConfig(nameInput, startInput, endInput, false)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Salva configurazione giro", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun GoogleMapsAttributionCard(
    sources: List<MapsSourceLink>,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val context = LocalContext.current
    val sfx = LocalWayStoneSound.current
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onToggleExpand)
            ) {
                Icon(Icons.Filled.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Fonti • ", style = MaterialTheme.typography.bodySmall)
                Text("Google Maps", fontSize = 13.sp, fontWeight = FontWeight.Normal, maxLines = 1)
                Spacer(Modifier.weight(1f))
                Text("${sources.size} luoghi", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Icon(if (expanded) AppIcons.ExpandLess else AppIcons.ExpandMore, contentDescription = null)
            }
            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                    sources.forEach { src ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    sfx.playSfx(WayStoneSfx.NAV_SELECT)
                                    DeviceHelpers.openUrl(context, src.uri)
                                }
                                .padding(vertical = 4.dp, horizontal = 4.dp)
                        ) {
                            Text(
                                text = src.title,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                textDecoration = TextDecoration.Underline,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(AppIcons.OpenInNew, contentDescription = "Apri fonte Google Maps", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NavigationAndVoiceControlBar(
    isNavigating: Boolean,
    preferredNavEngine: String,
    floatingOverlayEnabled: Boolean,
    hasOverlayPermission: Boolean,
    hasAccessibilityAutoConfirm: Boolean,
    isVoiceListening: Boolean,
    lastHeardSpeech: String,
    voiceError: String?,
    activeStop: StopWithParcels?,
    hasPendingStops: Boolean,
    isOptimizingRoute: Boolean = false,
    deliveredCount: Int = 0,
    onSelectNavEngine: (String) -> Unit,
    onToggleFloatingOverlay: (Boolean) -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestAccessibilityAutoConfirm: () -> Unit,
    onShowOverlayNow: () -> Unit,
    onStartNavigation: () -> Unit,
    onOpenMultiStopGoogleMaps: () -> Unit,
    onStopNavigation: () -> Unit,
    onToggleVoice: () -> Unit,
    onConfirmDelivery: () -> Unit,
    onPreviousStop: () -> Unit,
    onNextStop: () -> Unit,
    onReoptimizeFromHere: () -> Unit = {},
    onReenableStopsClick: () -> Unit = {}
) {
    val sfx = LocalWayStoneSound.current
    var showMapsOptions by remember(hasOverlayPermission) { mutableStateOf(!hasOverlayPermission) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.dp,
            if (isNavigating) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("nav_engine_selector")
            ) {
                SegmentedButton(
                    selected = preferredNavEngine != "GOOGLE_MAPS",
                    onClick = {
                        sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                        onSelectNavEngine("IN_APP")
                    },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    modifier = Modifier.testTag("nav_mode_in_app_button")
                ) {
                    Text(stringResource(R.string.nav_mode_in_app), softWrap = false, maxLines = 1, fontSize = 12.sp)
                }
                SegmentedButton(
                    selected = preferredNavEngine == "GOOGLE_MAPS",
                    onClick = {
                        sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                        onSelectNavEngine("GOOGLE_MAPS")
                    },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    modifier = Modifier.testTag("nav_mode_google_maps_button")
                ) {
                    Text(stringResource(R.string.nav_mode_google_maps), softWrap = false, maxLines = 1, fontSize = 12.sp)
                }
            }

            if (preferredNavEngine == "GOOGLE_MAPS") {
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (!hasOverlayPermission) MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                        val widgetStatus = when {
                            !hasOverlayPermission -> "Overlay: Permesso mancante"
                            floatingOverlayEnabled -> "Widget ON"
                            else -> "Widget OFF"
                        }
                        val autoConfirmStatus = if (hasAccessibilityAutoConfirm) "Auto-uscita ON" else "Auto-uscita OFF"

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    sfx.playSfx(if (!showMapsOptions) WayStoneSfx.MENU_OPEN else WayStoneSfx.MENU_CLOSE)
                                    showMapsOptions = !showMapsOptions
                                }
                                .padding(vertical = 2.dp)
                                .testTag("maps_options_toggle_row")
                        ) {
                            Icon(
                                imageVector = AppIcons.Layers,
                                contentDescription = null,
                                tint = if (!hasOverlayPermission) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Opzioni Google Maps",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "$widgetStatus • $autoConfirmStatus",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (!hasOverlayPermission) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = if (showMapsOptions) AppIcons.ExpandLess else AppIcons.ExpandMore,
                                contentDescription = if (showMapsOptions) "Comprimi opzioni Maps" else "Espandi opzioni Maps",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        AnimatedVisibility(
                            visible = showMapsOptions,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 8.dp)
                            ) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                                // 1. Floating Overlay status / toggle
                                if (!hasOverlayPermission) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "Consenti 'Mostra sopra altre app' per le frecce sopra Maps.",
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f)
                                        )
                                        FilledTonalButton(
                                            onClick = {
                                                sfx.playSfx(WayStoneSfx.MENU_OPEN)
                                                onRequestOverlayPermission()
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("grant_overlay_permission_button")
                                        ) {
                                            Text("Consenti", softWrap = false, fontSize = 12.sp)
                                        }
                                    }
                                } else {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Widget flottante su Google Maps",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "Frecce ◀ ▶, voce e conferma restando su Maps",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Switch(
                                            checked = floatingOverlayEnabled,
                                            onCheckedChange = {
                                                sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                                                onToggleFloatingOverlay(it)
                                            },
                                            modifier = Modifier.testTag("floating_overlay_switch")
                                        )
                                    }
                                    if (isNavigating && floatingOverlayEnabled) {
                                        TextButton(
                                            onClick = {
                                                sfx.playSfx(WayStoneSfx.NAV_SELECT)
                                                onShowOverlayNow()
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("show_overlay_now_button")
                                        ) {
                                            Text("Mostra widget flottante ora", fontSize = 12.sp, softWrap = false)
                                        }
                                    }
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                                // 2. Accessibility auto-confirm
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = if (hasAccessibilityAutoConfirm) Icons.Filled.CheckCircle else AppIcons.Directions,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Conferma automatica uscita su Maps",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = if (hasAccessibilityAutoConfirm) {
                                                "Conferma da solo 'Uscire dalla navigazione?' al cambio meta."
                                            } else {
                                                "Attiva Accessibilità per confermare il popup di uscita al cambio meta."
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (!hasAccessibilityAutoConfirm) {
                                        FilledTonalButton(
                                            onClick = {
                                                sfx.playSfx(WayStoneSfx.MENU_OPEN)
                                                onRequestAccessibilityAutoConfirm()
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("enable_maps_auto_confirm_button")
                                        ) {
                                            Text("Attiva", softWrap = false, fontSize = 12.sp)
                                        }
                                    } else {
                                        Text(
                                            text = "Attivo",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.testTag("maps_auto_confirm_active_badge")
                                        )
                                    }
                                }

                                if (hasPendingStops) {
                                    OutlinedButton(
                                        onClick = {
                                            sfx.playSfx(WayStoneSfx.NAV_SELECT)
                                            onOpenMultiStopGoogleMaps()
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("open_multistop_gmaps_button")
                                    ) {
                                        Icon(AppIcons.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Apri giro multi-tappa su Google Maps", softWrap = false, maxLines = 1, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = {
                        sfx.playSfx(if (isNavigating) WayStoneSfx.PEBBLE_TAP else WayStoneSfx.ROUTE_SPARK)
                        if (isNavigating) onStopNavigation() else onStartNavigation()
                    },
                    enabled = isNavigating || hasPendingStops,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    colors = if (isNavigating) {
                        ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    } else ButtonDefaults.buttonColors(),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("toggle_in_app_navigation_button")
                ) {
                    if (isNavigating) {
                        Icon(AppIcons.Navigation, contentDescription = null, modifier = Modifier.size(18.dp))
                    } else {
                        WayStoneArtIcon(
                            icon = WayStoneIcon.AVVIA,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = when {
                            isNavigating -> "Termina giro"
                            preferredNavEngine == "GOOGLE_MAPS" -> "Avvia con Maps"
                            else -> "Avvia giro"
                        },
                        softWrap = false,
                        maxLines = 1
                    )
                }

                FilledTonalButton(
                    onClick = {
                        sfx.playSfx(WayStoneSfx.SOFT_POP)
                        onToggleVoice()
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    colors = if (isVoiceListening) {
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    } else ButtonDefaults.filledTonalButtonColors(),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("voice_assistant_toggle_button")
                ) {
                    if (isVoiceListening) {
                        Icon(
                            imageVector = AppIcons.Mic,
                            contentDescription = "Assistente vocale mani libere",
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        WayStoneArtIcon(
                            icon = WayStoneIcon.VOCE,
                            contentDescription = "Assistente vocale mani libere",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(if (isVoiceListening) "Voce attiva" else "Voce guida", softWrap = false, maxLines = 1)
                }
            }

            if (hasPendingStops || deliveredCount > 0) {
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (hasPendingStops) {
                        FilledTonalButton(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                                onReoptimizeFromHere()
                            },
                            enabled = !isOptimizingRoute,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("reoptimize_from_here_button")
                        ) {
                            if (isOptimizingRoute) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(AppIcons.AltRoute, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isOptimizingRoute) "Ricalcolo..." else "Ricalcola da qui",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                softWrap = false,
                                maxLines = 1
                            )
                        }
                    }
                    if (deliveredCount > 0) {
                        OutlinedButton(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.NAV_SELECT)
                                onReenableStopsClick()
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("control_reenable_stop_button")
                        ) {
                            Icon(AppIcons.Undo, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Riattiva ($deliveredCount)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                softWrap = false,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (isVoiceListening || lastHeardSpeech.isNotBlank() || voiceError != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = voiceError
                        ?: if (lastHeardSpeech.isNotBlank()) "Rilevato: \"$lastHeardSpeech\""
                        else "Comandi: \"Consegna fatta\", \"Avanti\", \"Indietro\", \"Fermata precedente\", \"Baule\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (voiceError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (isNavigating && activeStop != null) {
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                onPreviousStop()
                            }
                            .testTag("control_previous_stop_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = AppIcons.ArrowPrev,
                                contentDescription = stringResource(R.string.overlay_prev_cd),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = activeStop.stop.address,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${activeStop.pacchiCount} pacchi • ${activeStop.raccomandateCount} racc.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                sfx.playSfx(WayStoneSfx.NAV_SELECT)
                                onNextStop()
                            }
                            .testTag("control_next_stop_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = AppIcons.ArrowNext,
                                contentDescription = stringResource(R.string.overlay_next_cd),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        sfx.playSfx(WayStoneSfx.DELIVERY_DING)
                        onConfirmDelivery()
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 11.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Consegna fatta", softWrap = false, maxLines = 1)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StopChecklistCard(
    displayIndex: Int,
    item: StopWithParcels,
    isSelectedStop: Boolean,
    preferredNavEngine: String,
    isRecheckingAi: Boolean,
    onSelectStop: (() -> Unit)?,
    onToggleDelivered: () -> Unit,
    onToggleParcelTrunk: (ScannedParcelEntity) -> Unit,
    onChangeParcelType: (ScannedParcelEntity, String) -> Unit,
    onChangeStopParcelType: (StopWithParcels, String) -> Unit,
    onOpenGoogleMaps: () -> Unit,
    onNavigatePreferred: () -> Unit,
    onToggleAiRecheckFlag: () -> Unit,
    onRecheckSingleStopWithAi: () -> Unit,
    onInspectScanImage: (() -> Unit)?,
    onFixOnMap: () -> Unit,
    onReenableStop: () -> Unit = {},
    onDeleteStop: () -> Unit
) {
    val stop = item.stop
    val semantic = LocalWayStoneColors.current
    val isUnfound = !stop.isAddressFound

    val borderStroke = when {
        isUnfound -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.error)
        stop.needsAiRecheck -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.tertiary)
        isSelectedStop -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        stop.isDelivered -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        border = borderStroke,
        colors = CardDefaults.cardColors(
            containerColor = when {
                isUnfound -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                isSelectedStop -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                stop.isDelivered -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                else -> MaterialTheme.colorScheme.surface
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                when {
                    isUnfound -> Modifier.clickable(onClick = onFixOnMap)
                    onSelectStop != null -> Modifier.clickable(onClick = onSelectStop)
                    else -> Modifier
                }
            )
            .testTag("stop_card_${stop.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = when {
                        isUnfound -> MaterialTheme.colorScheme.error
                        stop.isDelivered -> MaterialTheme.colorScheme.outline
                        else -> MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (isUnfound) "!" else "#$displayIndex",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    if (isUnfound) {
                        Text(
                            text = "INDIRIZZO NON TROVATO • TOCCA PER PIAZZARE",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = stop.address,
                        style = MaterialTheme.typography.titleSmall.copy(
                            textDecoration = if (!isUnfound) TextDecoration.Underline else TextDecoration.None
                        ),
                        color = when {
                            stop.isDelivered -> MaterialTheme.colorScheme.onSurfaceVariant
                            isUnfound -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.clickable(onClick = if (isUnfound) onFixOnMap else onOpenGoogleMaps)
                    )
                    if (stop.recipientName.isNotBlank()) {
                        Text(
                            text = stop.recipientName + if (stop.phoneNumber.isNotBlank()) " • ${stop.phoneNumber}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (item.bestScanImagePath.isNotBlank() && onInspectScanImage != null) {
                    ScanImageThumbnailBadge(
                        imagePath = item.bestScanImagePath,
                        onClick = onInspectScanImage,
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .testTag("stop_scan_thumb_${stop.id}")
                    )
                }
                Checkbox(
                    checked = stop.isDelivered,
                    onCheckedChange = { onToggleDelivered() },
                    modifier = Modifier.testTag("stop_checkbox_${stop.id}")
                )
            }

            Spacer(Modifier.height(6.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (item.pacchiCount > 0 || item.raccomandateCount == 0) {
                    Surface(color = semantic.paccoContainer, shape = RoundedCornerShape(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            WayStoneArtIcon(icon = WayStoneIcon.PACCO, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "${item.pacchiCount} ${if (item.pacchiCount == 1) "Pacco" else "Pacchi"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = semantic.paccoAccent,
                                softWrap = false
                            )
                        }
                    }
                }
                if (item.raccomandateCount > 0) {
                    Surface(color = semantic.raccomandataContainer, shape = RoundedCornerShape(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            WayStoneArtIcon(icon = WayStoneIcon.RACCOMANDATA, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "${item.raccomandateCount} ${if (item.raccomandateCount == 1) "Raccomandata" else "Raccomandate"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = semantic.raccomandataAccent,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            if (item.parcels.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item.parcels.forEach { parcel ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = parcel.code39.ifBlank { "Fermata manuale" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (parcel.parcelType == "PACCO") {
                                    FilterChip(
                                        selected = parcel.inTrunk,
                                        onClick = { onToggleParcelTrunk(parcel) },
                                        label = { Text("Nel baule", fontSize = 11.sp, softWrap = false) },
                                        leadingIcon = { Icon(AppIcons.Luggage, contentDescription = null, modifier = Modifier.size(14.dp)) },
                                        modifier = Modifier.testTag("trunk_toggle_${parcel.id}")
                                    )
                                }
                            }
                            SingleChoiceSegmentedButtonRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("parcel_type_toggle_${parcel.id}")
                            ) {
                                SegmentedButton(
                                    selected = parcel.parcelType == "PACCO",
                                    onClick = { onChangeParcelType(parcel, "PACCO") },
                                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                                ) {
                                    Text("Pacco", fontSize = 12.sp, softWrap = false)
                                }
                                SegmentedButton(
                                    selected = parcel.parcelType == "RACCOMANDATA",
                                    onClick = { onChangeParcelType(parcel, "RACCOMANDATA") },
                                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                                ) {
                                    Text("Raccomandata", fontSize = 12.sp, softWrap = false)
                                }
                            }
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stop_type_toggle_${stop.id}")
                ) {
                    SegmentedButton(
                        selected = true,
                        onClick = { onChangeStopParcelType(item, "PACCO") },
                        shape = SegmentedButtonDefaults.itemShape(0, 2)
                    ) {
                        Text("Pacco", fontSize = 12.sp, softWrap = false)
                    }
                    SegmentedButton(
                        selected = false,
                        onClick = { onChangeStopParcelType(item, "RACCOMANDATA") },
                        shape = SegmentedButtonDefaults.itemShape(1, 2)
                    ) {
                        Text("Raccomandata", fontSize = 12.sp, softWrap = false)
                    }
                }
            }

            if (stop.iceWarning.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stop.iceWarning,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                FilterChip(
                    selected = stop.needsAiRecheck,
                    onClick = onToggleAiRecheckFlag,
                    leadingIcon = {
                        Icon(
                            imageVector = if (stop.needsAiRecheck) AppIcons.Flag else AppIcons.OutlinedFlag,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = if (stop.needsAiRecheck) "Flaggata AI" else "Flagga AI",
                            fontSize = 11.sp,
                            softWrap = false,
                            maxLines = 1
                        )
                    },
                    colors = if (stop.needsAiRecheck) {
                        FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.tertiary
                        )
                    } else {
                        FilterChipDefaults.filterChipColors()
                    },
                    modifier = Modifier.testTag("flag_stop_ai_button_${stop.id}")
                )

                FilledTonalButton(
                    onClick = onRecheckSingleStopWithAi,
                    enabled = !isRecheckingAi,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    colors = if (isUnfound || stop.needsAiRecheck) {
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    } else {
                        ButtonDefaults.filledTonalButtonColors()
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("recheck_stop_ai_button_${stop.id}")
                ) {
                    Icon(AppIcons.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("2° AI", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, softWrap = false, maxLines = 1)
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (stop.isDelivered) {
                    FilledTonalButton(
                        onClick = onReenableStop,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("reenable_stop_button_${stop.id}")
                    ) {
                        Icon(AppIcons.Undo, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Riattiva fermata", softWrap = false, maxLines = 1, fontWeight = FontWeight.SemiBold)
                    }
                } else if (isUnfound) {
                    Button(
                        onClick = onFixOnMap,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(AppIcons.EditLocationAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Posiziona su mappa", softWrap = false)
                    }
                } else {
                    OutlinedButton(
                        onClick = onOpenGoogleMaps,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Filled.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Maps", softWrap = false)
                    }
                    FilledTonalButton(
                        onClick = onNavigatePreferred,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(AppIcons.Directions, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (preferredNavEngine == "GOOGLE_MAPS") "Naviga Maps" else stringResource(R.string.nav_mode_in_app),
                            softWrap = false,
                            maxLines = 1
                        )
                    }
                }
                if (onInspectScanImage != null) {
                    IconButton(
                        onClick = onInspectScanImage,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("edit_stop_button_${stop.id}")
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = "Correggi indirizzo, dettagli o tipo")
                    }
                }
                IconButton(
                    onClick = onFixOnMap,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(AppIcons.EditLocationAlt, contentDescription = "Modifica pin su mappa")
                }
                IconButton(
                    onClick = onDeleteStop,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = "Rimuovi fermata")
                }
            }
        }
    }
}

@Composable
private fun ActiveDeliveryPopupBanner(
    item: StopWithParcels,
    isAtDestination: Boolean,
    isVoiceListening: Boolean,
    onToggleVoice: () -> Unit,
    onMarkDelivered: () -> Unit,
    onPreviousStop: () -> Unit,
    onNextStop: () -> Unit,
    onOpenGoogleMaps: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sfx = LocalWayStoneSound.current
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp,
        shadowElevation = 10.dp,
        border = BorderStroke(
            2.dp,
            if (isAtDestination) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (isAtDestination) "DESTINAZIONE RAGGIUNTA" else "NAVIGAZIONE ATTIVA",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isAtDestination) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        sfx.playSfx(WayStoneSfx.SOFT_POP)
                        onToggleVoice()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (isVoiceListening) AppIcons.Mic else AppIcons.MicOff,
                        contentDescription = "Microfono comandi vocali",
                        tint = if (isVoiceListening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = {
                        sfx.playSfx(WayStoneSfx.MENU_CLOSE)
                        onClose()
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Chiudi") }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.stop.address,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Pacchi: ${item.pacchiCount} • Raccomandate: ${item.raccomandateCount}" +
                            if (item.trunkCount > 0) " • ${item.trunkCount} nel baule!" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = {
                        sfx.playSfx(WayStoneSfx.NAV_SELECT)
                        onOpenGoogleMaps()
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Filled.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Maps", softWrap = false, maxLines = 1)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                            onPreviousStop()
                        }
                        .testTag("popup_previous_stop_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = AppIcons.ArrowPrev,
                            contentDescription = stringResource(R.string.overlay_prev_cd),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Button(
                    onClick = {
                        sfx.playSfx(WayStoneSfx.DELIVERY_DING)
                        onMarkDelivered()
                    },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("popup_delivery_done_button")
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Consegna fatta", softWrap = false, maxLines = 1)
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            sfx.playSfx(WayStoneSfx.NAV_SELECT)
                            onNextStop()
                        }
                        .testTag("popup_next_stop_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = AppIcons.ArrowNext,
                            contentDescription = stringResource(R.string.overlay_next_cd),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyStopsCard(
    onAddStop: () -> Unit,
    onScanLabel: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp)
        ) {
            WayStoneArtIcon(
                icon = WayStoneIcon.MASCOT_PLUS,
                contentDescription = null,
                modifier = Modifier.size(52.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text("Nessuna fermata nel giro attivo", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Scansiona le etichette con la fotocamera o aggiungi una fermata manuale.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onAddStop,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text("Inserisci", softWrap = false)
                }
                Button(
                    onClick = onScanLabel,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text("Scansiona", softWrap = false)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddManualStopDialog(
    userLocation: UserCoordinates?,
    isOnline: Boolean,
    isDarkTheme: Boolean,
    onCenterOnUserRequest: () -> Unit,
    onSearchAddress: suspend (String) -> List<AddressLookupCandidate>,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String, String, Boolean, String, Double?, Double?) -> Unit
) {
    val sfx = LocalWayStoneSound.current
    var address by remember { mutableStateOf("") }
    var recipient by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var parcelType by remember { mutableStateOf("PACCO") }
    var inTrunk by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf("") }
    var pickedCoords by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var showMapPicker by remember { mutableStateOf(false) }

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
                .imePadding()
                .padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 760.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp)
                    ) {
                        Text(
                            text = "Aggiungi fermata",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.MENU_CLOSE)
                                onDismiss()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("manual_stop_close_button")
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Chiudi")
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        RealTimeAddressField(
                            value = address,
                            onValueChange = { next ->
                                address = next
                                pickedCoords = null
                            },
                            onSearchAddress = onSearchAddress,
                            onCandidateSelected = { candidate ->
                                sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                pickedCoords = candidate.latitude to candidate.longitude
                            },
                            onOpenMapPicker = {
                                sfx.playSfx(WayStoneSfx.MENU_OPEN)
                                showMapPicker = true
                            },
                            isOnline = isOnline,
                            pinnedCoordinates = pickedCoords,
                            label = "Indirizzo completo (via, civico, città)",
                            placeholder = "Es. Via Roma 12, Torino",
                            testTagPrefix = "manual_stop_address",
                            fieldTestTag = "manual_stop_address_input"
                        )

                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("manual_stop_type_selector")
                        ) {
                            SegmentedButton(
                                selected = parcelType == "PACCO",
                                onClick = {
                                    sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                    parcelType = "PACCO"
                                },
                                shape = SegmentedButtonDefaults.itemShape(0, 2)
                            ) {
                                Text("Pacco", softWrap = false)
                            }
                            SegmentedButton(
                                selected = parcelType == "RACCOMANDATA",
                                onClick = {
                                    sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                    parcelType = "RACCOMANDATA"
                                    inTrunk = false
                                },
                                shape = SegmentedButtonDefaults.itemShape(1, 2)
                            ) {
                                Text("Raccomandata", softWrap = false)
                            }
                        }

                        if (parcelType == "PACCO") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = inTrunk,
                                    onCheckedChange = {
                                        sfx.playSfx(WayStoneSfx.SOFT_POP)
                                        inTrunk = it
                                    }
                                )
                                Text("Pacco nel baule")
                            }
                        }

                        OutlinedTextField(
                            value = recipient,
                            onValueChange = { recipient = it },
                            label = { Text("Destinatario (opzionale)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            label = { Text("Telefono (opzionale)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = details,
                            onValueChange = { details = it },
                            label = { Text("Dettagli (citofono, note)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.MENU_OPEN)
                                showMapPicker = true
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("manual_stop_map_button")
                        ) {
                            Icon(AppIcons.EditLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Imposta posizione su mappa", softWrap = false)
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            TextButton(
                                onClick = {
                                    sfx.playSfx(WayStoneSfx.MENU_CLOSE)
                                    onDismiss()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Text("Annulla", softWrap = false)
                            }
                            Button(
                                onClick = {
                                    if (address.isNotBlank() || pickedCoords != null) {
                                        val finalAddr = address.trim().ifBlank {
                                            pickedCoords?.let { (lat, lng) ->
                                                String.format(Locale.US, "Pin manuale %.5f, %.5f", lat, lng)
                                            }.orEmpty()
                                        }
                                        onConfirm(
                                            finalAddr,
                                            recipient,
                                            phone,
                                            parcelType,
                                            inTrunk,
                                            details,
                                            pickedCoords?.first,
                                            pickedCoords?.second
                                        )
                                    }
                                },
                                enabled = address.isNotBlank() || pickedCoords != null,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1.4f)
                                    .height(48.dp)
                                    .testTag("manual_stop_confirm_button")
                            ) {
                                Text("Aggiungi", softWrap = false)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMapPicker) {
        val draftStop = DeliveryStopEntity(
            id = -1L,
            routeId = 0L,
            address = address.trim().ifBlank { "Indirizzo manuale" },
            recipientName = recipient.trim(),
            phoneNumber = phone.trim(),
            latitude = pickedCoords?.first,
            longitude = pickedCoords?.second,
            isAddressFound = pickedCoords != null
        )
        MapPinPickerDialog(
            stop = draftStop,
            userLocation = userLocation,
            isOnline = isOnline,
            isDarkTheme = isDarkTheme,
            onCenterOnUserRequest = onCenterOnUserRequest,
            onSearchAddress = onSearchAddress,
            onConfirmCoordinates = { lat, lng, updatedAddr ->
                pickedCoords = lat to lng
                if (updatedAddr.isNotBlank() && updatedAddr != "Indirizzo manuale") {
                    address = updatedAddr
                }
                showMapPicker = false
            },
            onDismiss = { showMapPicker = false }
        )
    }
}

@Composable
private fun NewRouteDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String, String) -> Unit
) {
    val sfx = LocalWayStoneSound.current
    var name by remember { mutableStateOf("") }
    var start by remember { mutableStateOf("") }
    var end by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Crea nuovo giro") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nome giro (es. Zona Valle)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = start, onValueChange = { start = it }, label = { Text("Punto di partenza") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = end, onValueChange = { end = it }, label = { Text("Punto di arrivo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, start, end) },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Crea Giro") }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    sfx.playSfx(WayStoneSfx.MENU_CLOSE)
                    onDismiss()
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Annulla") }
        }
    )
}

@Composable
private fun ReenableStopPickerDialog(
    deliveredStops: List<StopWithParcels>,
    onReenableStop: (DeliveryStopEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val sfx = LocalWayStoneSound.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Riattiva una fermata") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Seleziona la fermata saltata o consegnata per sbaglio per riportarla nel giro:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                deliveredStops.forEach { item ->
                    val stop = item.stop
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onReenableStop(stop) }
                            .testTag("picker_reenable_stop_${stop.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.Undo,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stop.address.ifBlank { "Fermata senza indirizzo" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitle = buildString {
                                    if (stop.recipientName.isNotBlank()) {
                                        append(stop.recipientName)
                                        append(" • ")
                                    }
                                    append("${item.pacchiCount}P ${item.raccomandateCount}R")
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = {
                    sfx.playSfx(WayStoneSfx.MENU_CLOSE)
                    onDismiss()
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Chiudi", softWrap = false)
            }
        },
        modifier = Modifier.testTag("reenable_stop_picker_dialog")
    )
}
