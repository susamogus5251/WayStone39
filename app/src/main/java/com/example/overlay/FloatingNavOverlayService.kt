package com.example.overlay

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.example.MainActivity
import com.example.R
import com.example.ai.WayStoneAiService
import com.example.data.local.CourierRouteEntity
import com.example.data.local.DeliveryStopEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.ScannedParcelEntity
import com.example.data.local.WayStoneDatabase
import com.example.data.local.WayStoneRepository
import com.example.navigation.RouteReoptimizeOutcome
import com.example.navigation.RouteReoptimizer
import com.example.navigation.WayStoneOverlayCoordinator
import com.example.notifications.WayStoneNotificationHelper
import com.example.util.DeviceHelpers
import com.example.util.WayStoneSfx
import com.example.util.WayStoneSoundController
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

@OptIn(ExperimentalCoroutinesApi::class)
class FloatingNavOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var observeJob: Job? = null
    private var soundController: WayStoneSoundController? = null

    private var currentRouteEntity: CourierRouteEntity? = null
    private var currentPendingStops: List<DeliveryStopEntity> = emptyList()
    private var currentDeliveredStops: List<DeliveryStopEntity> = emptyList()
    private var currentParcelsByStopId: Map<Long?, List<ScannedParcelEntity>> = emptyMap()
    private var currentActiveStop: DeliveryStopEntity? = null
    private var currentIsDarkMode: Boolean = false
    private var currentIsOnlineMode: Boolean = true
    private var isReoptimizing: Boolean = false
    private var lastForegroundAddress: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        WayStoneOverlayCoordinator.setOverlayServiceRunning(true)
        soundController = WayStoneSoundController(this)
        startOverlayForeground(activeAddress = lastForegroundAddress, pendingCount = 0)

        if (!DeviceHelpers.hasOverlayPermission(this)) {
            WayStoneOverlayCoordinator.stopTandemNav()
            stopSelf()
            return
        }

        attachOverlayWindow()
        startObservingRouteAndPreferences()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == WayStoneNotificationHelper.ACTION_STOP_OVERLAY) {
            WayStoneOverlayCoordinator.stopTandemNav()
            stopSelf()
            return START_NOT_STICKY
        }

        startOverlayForeground(activeAddress = lastForegroundAddress, pendingCount = currentPendingStops.size)

        if (!DeviceHelpers.hasOverlayPermission(this)) {
            WayStoneOverlayCoordinator.stopTandemNav()
            stopSelf()
            return START_NOT_STICKY
        }

        if (overlayView == null) {
            attachOverlayWindow()
        }
        if (observeJob == null || observeJob?.isActive != true) {
            startObservingRouteAndPreferences()
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val wm = windowManager ?: return
        val view = overlayView ?: return
        val params = layoutParams ?: return
        try {
            params.width = computeOverlayWidthPx()
            clampPositionToScreen(params)
            wm.updateViewLayout(view, params)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        observeJob?.cancel()
        observeJob = null
        detachOverlayWindow()
        soundController?.release()
        soundController = null
        serviceScope.cancel()
        WayStoneOverlayCoordinator.setOverlayServiceRunning(false)
        super.onDestroy()
    }

    private fun startOverlayForeground(activeAddress: String, pendingCount: Int) {
        val notification = WayStoneNotificationHelper.buildOverlayForegroundNotification(
            context = this,
            activeAddress = activeAddress,
            pendingCount = pendingCount
        )
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(
                this,
                WayStoneNotificationHelper.OVERLAY_NOTIFICATION_ID,
                notification,
                fgType
            )
        } catch (_: Exception) {
            // Safely handle unexpected startForeground edge cases on restricted background states
            stopSelf()
        }
    }

    @SuppressLint("InflateParams", "ClickableViewAccessibility")
    private fun attachOverlayWindow() {
        if (overlayView != null) return
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: run {
            stopSelf()
            return
        }
        windowManager = wm

        val view = LayoutInflater.from(this).inflate(R.layout.overlay_navigation_widget, null)
        val prefs = getSharedPreferences(PREFS_OVERLAY_POS, Context.MODE_PRIVATE)
        val widthPx = computeOverlayWidthPx()
        val screenWidth = resources.displayMetrics.widthPixels
        val defaultX = ((screenWidth - widthPx) / 2).coerceAtLeast(dpToPx(8))
        val defaultY = dpToPx(84)

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            widthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt(KEY_POS_X, defaultX)
            y = prefs.getInt(KEY_POS_Y, defaultY)
            clampPositionToScreen(this)
        }

        setupClicksAndDrag(view, params, wm)

        try {
            wm.addView(view, params)
            overlayView = view
            layoutParams = params
        } catch (_: Exception) {
            overlayView = null
            layoutParams = null
            stopSelf()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupClicksAndDrag(
        view: View,
        params: WindowManager.LayoutParams,
        wm: WindowManager
    ) {
        val prevButton = view.findViewById<ImageButton>(R.id.overlay_prev_button)
        val nextButton = view.findViewById<ImageButton>(R.id.overlay_next_button)
        val voiceButton = view.findViewById<ImageButton>(R.id.overlay_voice_button)
        val doneButton = view.findViewById<ImageButton>(R.id.overlay_done_button)
        val closeButton = view.findViewById<ImageButton>(R.id.overlay_close_button)
        val reoptimizeButton = view.findViewById<View>(R.id.overlay_reoptimize_button)
        val reenableButton = view.findViewById<View>(R.id.overlay_reenable_button)
        val dragHeader = view.findViewById<View>(R.id.overlay_drag_header)
        val destContainer = view.findViewById<View>(R.id.overlay_destination_container)

        prevButton.setOnClickListener {
            handleStepStop(forward = false)
        }

        nextButton.setOnClickListener {
            handleStepStop(forward = true)
        }

        voiceButton.setOnClickListener {
            handleToggleVoice()
        }

        doneButton.setOnClickListener {
            handleMarkDelivered()
        }

        reoptimizeButton.setOnClickListener {
            handleReoptimizeFromHere()
        }

        reenableButton.setOnClickListener {
            handleReenableLastStop()
        }

        closeButton.setOnClickListener {
            soundController?.play(WayStoneSfx.MENU_CLOSE)
            WayStoneOverlayCoordinator.stopTandemNav()
            stopSelf()
        }

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        fun attachDragListener(target: View, onSingleTap: (() -> Unit)? = null) {
            var startX = 0
            var startY = 0
            var initialTouchX = 0f
            var initialTouchY = 0f
            var isDragging = false

            target.setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        isDragging = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - initialTouchX).toInt()
                        val dy = (event.rawY - initialTouchY).toInt()
                        if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                            isDragging = true
                        }
                        if (isDragging) {
                            params.x = startX + dx
                            params.y = startY + dy
                            clampPositionToScreen(params)
                            try {
                                wm.updateViewLayout(view, params)
                            } catch (_: Exception) {
                            }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (isDragging) {
                            saveOverlayPosition(params.x, params.y)
                        } else {
                            onSingleTap?.invoke()
                        }
                        isDragging = false
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        if (isDragging) {
                            saveOverlayPosition(params.x, params.y)
                        }
                        isDragging = false
                        true
                    }
                    else -> false
                }
            }
        }

        attachDragListener(dragHeader)
        attachDragListener(destContainer) {
            openWayStoneRouteScreen()
        }
    }

    private fun handleStepStop(forward: Boolean) {
        val pending = currentPendingStops
        if (pending.isEmpty()) {
            Toast.makeText(this, "Nessuna fermata rimasta nel giro.", Toast.LENGTH_SHORT).show()
            return
        }

        val currentId = currentActiveStop?.id ?: WayStoneOverlayCoordinator.activeStopId.value
        val target = if (forward) {
            WayStoneOverlayCoordinator.resolveNextPendingStop(pending, currentId)
        } else {
            WayStoneOverlayCoordinator.resolvePreviousPendingStop(pending, currentId)
        } ?: return

        soundController?.play(if (forward) WayStoneSfx.NAV_SELECT else WayStoneSfx.PEBBLE_TAP)
        WayStoneOverlayCoordinator.startTandemNav(target.id)
        WayStoneOverlayCoordinator.armMapsExitAutoConfirm()
        DeviceHelpers.openInGoogleMaps(
            context = this,
            latitude = target.latitude,
            longitude = target.longitude,
            address = target.address,
            navigationMode = true
        )
    }

    private fun handleMarkDelivered() {
        val active = currentActiveStop ?: return
        val db = WayStoneDatabase.getInstance(applicationContext)
        serviceScope.launch {
            soundController?.play(WayStoneSfx.DELIVERY_DING)
            val remainingAfter = withContext(Dispatchers.IO) {
                db.deliveryStopDao().updateStop(
                    active.copy(
                        isDelivered = true,
                        deliveredAt = System.currentTimeMillis()
                    )
                )
                val allStops = db.deliveryStopDao().getStopsForRouteOnce(active.routeId)
                WayStoneOverlayCoordinator.pendingStops(allStops)
            }
            val next = remainingAfter.firstOrNull()
            if (next != null) {
                WayStoneOverlayCoordinator.startTandemNav(next.id)
                WayStoneOverlayCoordinator.armMapsExitAutoConfirm()
                DeviceHelpers.openInGoogleMaps(
                    context = this@FloatingNavOverlayService,
                    latitude = next.latitude,
                    longitude = next.longitude,
                    address = next.address,
                    navigationMode = true
                )
            } else {
                soundController?.play(WayStoneSfx.DESTINATION_REACHED)
                WayStoneOverlayCoordinator.setActiveStopId(null)
                Toast.makeText(
                    this@FloatingNavOverlayService,
                    "Ultima fermata segnata! Usa Riattiva se hai sbagliato.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun handleReenableLastStop() {
        val lastDelivered = currentDeliveredStops.firstOrNull()
        if (lastDelivered == null) {
            Toast.makeText(this, "Nessuna fermata da riattivare.", Toast.LENGTH_SHORT).show()
            return
        }
        val db = WayStoneDatabase.getInstance(applicationContext)
        val repository = WayStoneRepository(db, applicationContext)
        serviceScope.launch {
            val restored = withContext(Dispatchers.IO) {
                repository.reenableStop(lastDelivered.id)
            } ?: return@launch
            soundController?.play(WayStoneSfx.NAV_SELECT)
            WayStoneOverlayCoordinator.startTandemNav(restored.id)
            WayStoneOverlayCoordinator.armMapsExitAutoConfirm()
            DeviceHelpers.openInGoogleMaps(
                context = this@FloatingNavOverlayService,
                latitude = restored.latitude,
                longitude = restored.longitude,
                address = restored.address,
                navigationMode = true
            )
            Toast.makeText(
                this@FloatingNavOverlayService,
                "Riattivata: ${restored.address.ifBlank { "Fermata" }}",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun handleReoptimizeFromHere() {
        if (isReoptimizing) return
        val route = currentRouteEntity ?: return
        if (currentPendingStops.isEmpty()) {
            Toast.makeText(
                this,
                "Nessuna fermata residua da ricalcolare.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        isReoptimizing = true
        refreshOverlayControls()
        soundController?.play(WayStoneSfx.ROUTE_SPARK)

        val db = WayStoneDatabase.getInstance(applicationContext)
        val repository = WayStoneRepository(db, applicationContext)
        val prefsRepo = PreferencesRepository(applicationContext)
        val aiService = WayStoneAiService()
        val fallbackActiveStop = currentActiveStop

        serviceScope.launch {
            try {
                val hasFine = ContextCompat.checkSelfPermission(
                    this@FloatingNavOverlayService,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                val hasCoarse = ContextCompat.checkSelfPermission(
                    this@FloatingNavOverlayService,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED

                val coords = if (hasFine || hasCoarse) {
                    withTimeoutOrNull(2_500L) {
                        DeviceHelpers.getCurrentCoordinates(this@FloatingNavOverlayService)
                    }
                } else {
                    null
                }

                val uid = try {
                    FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
                } catch (_: Exception) {
                    ""
                }
                val personalKey = if (uid.isNotBlank()) {
                    try {
                        prefsRepo.observePersonalApiKey(uid).first()
                    } catch (_: Exception) {
                        ""
                    }
                } else {
                    ""
                }

                val outcome = withContext(Dispatchers.IO) {
                    RouteReoptimizer.optimizeOrReoptimize(
                        context = applicationContext,
                        repository = repository,
                        aiService = aiService,
                        route = route,
                        isOnline = currentIsOnlineMode,
                        personalApiKey = personalKey,
                        userLat = coords?.latitude,
                        userLng = coords?.longitude,
                        fromCurrentPosition = true,
                        activeStopFallback = fallbackActiveStop
                    )
                }

                when (outcome) {
                    is RouteReoptimizeOutcome.Success -> {
                        val nextTarget = outcome.nextTargetStop
                        if (nextTarget != null) {
                            soundController?.play(WayStoneSfx.NAV_SELECT)
                            WayStoneOverlayCoordinator.startTandemNav(nextTarget.id)
                            WayStoneOverlayCoordinator.armMapsExitAutoConfirm()
                            DeviceHelpers.openInGoogleMaps(
                                context = this@FloatingNavOverlayService,
                                latitude = nextTarget.latitude,
                                longitude = nextTarget.longitude,
                                address = nextTarget.address,
                                navigationMode = true
                            )
                        }
                        Toast.makeText(
                            this@FloatingNavOverlayService,
                            "Giro ricalcolato dalla posizione attuale",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    is RouteReoptimizeOutcome.NoStops -> {
                        Toast.makeText(
                            this@FloatingNavOverlayService,
                            outcome.reason,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            } catch (_: Exception) {
                Toast.makeText(
                    this@FloatingNavOverlayService,
                    "Errore durante il ricalcolo del giro.",
                    Toast.LENGTH_SHORT
                ).show()
            } finally {
                isReoptimizing = false
                refreshOverlayControls()
            }
        }
    }

    private fun handleToggleVoice() {
        val hasAudio = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasAudio) {
            Toast.makeText(
                this,
                "Concedi il permesso microfono per usare i comandi vocali.",
                Toast.LENGTH_SHORT
            ).show()
            openWayStoneRouteScreen(requestMicPermission = true)
            return
        }
        soundController?.play(WayStoneSfx.SWITCH_FLIP)
        WayStoneOverlayCoordinator.requestVoiceToggle()
    }

    private fun openWayStoneRouteScreen(requestMicPermission: Boolean = false) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(WayStoneNotificationHelper.EXTRA_OPEN_SECTION, WayStoneNotificationHelper.SECTION_ROUTE)
            if (requestMicPermission) {
                putExtra(EXTRA_REQUEST_MIC_PERMISSION, true)
            }
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private data class RouteOverlayData(
        val route: CourierRouteEntity?,
        val pendingStops: List<DeliveryStopEntity>,
        val deliveredStops: List<DeliveryStopEntity>,
        val parcelsByStopId: Map<Long?, List<ScannedParcelEntity>>
    )

    private data class OverlayRenderState(
        val data: RouteOverlayData,
        val activeStopId: Long?,
        val isDarkMode: Boolean,
        val isOnlineMode: Boolean,
        val soundEnabled: Boolean,
        val isVoiceListening: Boolean
    )

    private fun startObservingRouteAndPreferences() {
        observeJob?.cancel()
        val db = WayStoneDatabase.getInstance(applicationContext)
        val prefsRepo = PreferencesRepository(applicationContext)

        val routeDataFlow = db.courierRouteDao().observeCurrentRoute().flatMapLatest { route ->
            if (route == null) {
                flowOf(RouteOverlayData(null, emptyList(), emptyList(), emptyMap()))
            } else {
                combine(
                    db.deliveryStopDao().observeStopsForRoute(route.id),
                    db.scannedParcelDao().observeParcelsForRoute(route.id)
                ) { stops, parcels ->
                    RouteOverlayData(
                        route = route,
                        pendingStops = WayStoneOverlayCoordinator.pendingStops(stops),
                        deliveredStops = stops
                            .filter { it.isDelivered }
                            .sortedWith(
                                compareByDescending<DeliveryStopEntity> { it.deliveredAt ?: 0L }
                                    .thenByDescending { it.id }
                            ),
                        parcelsByStopId = parcels.groupBy { it.stopId }
                    )
                }
            }
        }

        observeJob = serviceScope.launch {
            combine(
                routeDataFlow,
                WayStoneOverlayCoordinator.activeStopId,
                prefsRepo.preferencesFlow,
                WayStoneOverlayCoordinator.isVoiceListening
            ) { routeData, activeId, prefs, isVoiceListening ->
                OverlayRenderState(
                    data = routeData,
                    activeStopId = activeId,
                    isDarkMode = prefs.isDarkMode,
                    isOnlineMode = prefs.isOnlineMode,
                    soundEnabled = prefs.soundEffectsEnabled,
                    isVoiceListening = isVoiceListening
                )
            }.collectLatest { state ->
                soundController?.enabled = state.soundEnabled
                currentRouteEntity = state.data.route
                currentPendingStops = state.data.pendingStops
                currentDeliveredStops = state.data.deliveredStops
                currentParcelsByStopId = state.data.parcelsByStopId
                currentIsDarkMode = state.isDarkMode
                currentIsOnlineMode = state.isOnlineMode

                val activeStop = WayStoneOverlayCoordinator.resolveActiveStop(
                    pending = state.data.pendingStops,
                    currentStopId = state.activeStopId
                )
                currentActiveStop = activeStop
                if (activeStop != null && state.activeStopId != activeStop.id) {
                    WayStoneOverlayCoordinator.setActiveStopId(activeStop.id)
                }

                renderOverlay(
                    pendingStops = state.data.pendingStops,
                    deliveredStops = state.data.deliveredStops,
                    activeStop = activeStop,
                    parcels = activeStop?.let { state.data.parcelsByStopId[it.id].orEmpty() }.orEmpty(),
                    isDarkMode = state.isDarkMode,
                    isVoiceListening = state.isVoiceListening
                )

                val addr = activeStop?.address.orEmpty()
                if (addr != lastForegroundAddress) {
                    lastForegroundAddress = addr
                    startOverlayForeground(
                        activeAddress = addr,
                        pendingCount = state.data.pendingStops.size
                    )
                }
            }
        }
    }

    private fun refreshOverlayControls() {
        val active = currentActiveStop
        renderOverlay(
            pendingStops = currentPendingStops,
            deliveredStops = currentDeliveredStops,
            activeStop = active,
            parcels = active?.let { currentParcelsByStopId[it.id].orEmpty() }.orEmpty(),
            isDarkMode = currentIsDarkMode,
            isVoiceListening = WayStoneOverlayCoordinator.isVoiceListening.value
        )
    }

    private fun renderOverlay(
        pendingStops: List<DeliveryStopEntity>,
        deliveredStops: List<DeliveryStopEntity>,
        activeStop: DeliveryStopEntity?,
        parcels: List<ScannedParcelEntity>,
        isDarkMode: Boolean,
        isVoiceListening: Boolean
    ) {
        val view = overlayView ?: return
        val root = view.findViewById<LinearLayout>(R.id.overlay_root)
        val badgeText = view.findViewById<TextView>(R.id.overlay_badge_text)
        val addressText = view.findViewById<TextView>(R.id.overlay_destination_address)
        val subtitleText = view.findViewById<TextView>(R.id.overlay_destination_subtitle)
        val prevBtn = view.findViewById<ImageButton>(R.id.overlay_prev_button)
        val nextBtn = view.findViewById<ImageButton>(R.id.overlay_next_button)
        val voiceBtn = view.findViewById<ImageButton>(R.id.overlay_voice_button)
        val doneBtn = view.findViewById<ImageButton>(R.id.overlay_done_button)
        val closeBtn = view.findViewById<ImageButton>(R.id.overlay_close_button)
        val quickRow = view.findViewById<LinearLayout>(R.id.overlay_quick_actions_row)
        val reoptimizeBtn = view.findViewById<LinearLayout>(R.id.overlay_reoptimize_button)
        val reoptimizeIcon = view.findViewById<ImageView>(R.id.overlay_reoptimize_icon)
        val reoptimizeText = view.findViewById<TextView>(R.id.overlay_reoptimize_text)
        val reenableBtn = view.findViewById<LinearLayout>(R.id.overlay_reenable_button)
        val reenableIcon = view.findViewById<ImageView>(R.id.overlay_reenable_icon)
        val reenableText = view.findViewById<TextView>(R.id.overlay_reenable_text)

        root.setBackgroundResource(
            if (isDarkMode) R.drawable.bg_overlay_widget_dark else R.drawable.bg_overlay_widget_light
        )
        prevBtn.setBackgroundResource(
            if (isDarkMode) R.drawable.bg_overlay_arrow_dark else R.drawable.bg_overlay_arrow_light
        )
        nextBtn.setBackgroundResource(
            if (isDarkMode) R.drawable.bg_overlay_arrow_dark else R.drawable.bg_overlay_arrow_light
        )
        voiceBtn.setBackgroundResource(
            if (isVoiceListening) {
                if (isDarkMode) R.drawable.bg_overlay_check_dark else R.drawable.bg_overlay_check_light
            } else {
                if (isDarkMode) R.drawable.bg_notif_secondary_dark else R.drawable.bg_notif_secondary_light
            }
        )
        voiceBtn.setImageResource(
            if (isVoiceListening) R.drawable.ic_ws_overlay_mic else R.drawable.ic_ws_overlay_mic_off
        )
        voiceBtn.contentDescription = getString(
            if (isVoiceListening) R.string.overlay_voice_on_cd else R.string.overlay_voice_off_cd
        )
        doneBtn.setBackgroundResource(
            if (isDarkMode) R.drawable.bg_overlay_check_dark else R.drawable.bg_overlay_check_light
        )
        closeBtn.setBackgroundResource(
            if (isDarkMode) R.drawable.bg_notif_secondary_dark else R.drawable.bg_notif_secondary_light
        )
        reoptimizeBtn.setBackgroundResource(
            if (isDarkMode) R.drawable.bg_overlay_arrow_dark else R.drawable.bg_overlay_arrow_light
        )
        reenableBtn.setBackgroundResource(
            if (isDarkMode) R.drawable.bg_notif_secondary_dark else R.drawable.bg_notif_secondary_light
        )

        val emeraldColor = if (isDarkMode) COLOR_DARK_EMERALD else COLOR_LIGHT_EMERALD
        val primaryTextColor = if (isDarkMode) COLOR_DARK_TEXT else COLOR_LIGHT_TEXT
        val subTextColor = if (isDarkMode) COLOR_DARK_SUBTEXT else COLOR_LIGHT_SUBTEXT
        val onEmeraldColor = if (isDarkMode) COLOR_DARK_ON_EMERALD else COLOR_LIGHT_ON_EMERALD

        badgeText.setTextColor(emeraldColor)
        addressText.setTextColor(primaryTextColor)
        subtitleText.setTextColor(subTextColor)

        prevBtn.setColorFilter(emeraldColor, PorterDuff.Mode.SRC_IN)
        nextBtn.setColorFilter(emeraldColor, PorterDuff.Mode.SRC_IN)
        voiceBtn.setColorFilter(
            if (isVoiceListening) onEmeraldColor else primaryTextColor,
            PorterDuff.Mode.SRC_IN
        )
        doneBtn.setColorFilter(onEmeraldColor, PorterDuff.Mode.SRC_IN)
        closeBtn.setColorFilter(primaryTextColor, PorterDuff.Mode.SRC_IN)
        reoptimizeIcon.setColorFilter(emeraldColor, PorterDuff.Mode.SRC_IN)
        reoptimizeText.setTextColor(primaryTextColor)
        reenableIcon.setColorFilter(primaryTextColor, PorterDuff.Mode.SRC_IN)
        reenableText.setTextColor(primaryTextColor)

        val showReoptimize = pendingStops.isNotEmpty()
        val showReenable = deliveredStops.isNotEmpty()

        reoptimizeBtn.visibility = if (showReoptimize) View.VISIBLE else View.GONE
        reoptimizeBtn.isEnabled = !isReoptimizing
        reoptimizeBtn.alpha = if (isReoptimizing) 0.55f else 1f
        reoptimizeText.text = if (isReoptimizing) {
            "Ricalcolo..."
        } else {
            getString(R.string.overlay_reoptimize_label)
        }

        reenableBtn.visibility = if (showReenable) View.VISIBLE else View.GONE
        (reenableBtn.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            val targetMargin = if (showReoptimize) dpToPx(8) else 0
            if (lp.marginStart != targetMargin) {
                lp.marginStart = targetMargin
                reenableBtn.layoutParams = lp
            }
        }
        reenableText.text = if (showReenable && !showReoptimize) {
            "Riattiva ultima fermata"
        } else {
            getString(R.string.overlay_reenable_label)
        }
        quickRow.visibility = if (showReoptimize || showReenable) View.VISIBLE else View.GONE

        if (activeStop == null) {
            badgeText.text = "WAYSTONE39 • GIRO COMPLETATO"
            addressText.text = "Nessuna fermata rimasta"
            subtitleText.visibility = View.GONE
            prevBtn.isEnabled = false
            nextBtn.isEnabled = false
            doneBtn.visibility = View.GONE
            prevBtn.alpha = 0.4f
            nextBtn.alpha = 0.4f
        } else {
            val idx = pendingStops.indexOfFirst { it.id == activeStop.id }.let { if (it < 0) 0 else it }
            val pacchi = parcels.count { it.parcelType == "PACCO" }.let { if (parcels.isEmpty()) 1 else it }
            val racc = parcels.count { it.parcelType == "RACCOMANDATA" }
            val trunk = parcels.count { it.inTrunk }
            val trunkTag = if (trunk > 0) " • ${trunk}B" else ""
            val pinFlag = if (!activeStop.isAddressFound) " • PIN?" else ""
            badgeText.text = "${idx + 1}/${pendingStops.size} • ${pacchi}P ${racc}R$trunkTag$pinFlag"

            addressText.text = activeStop.address.ifBlank { "Fermata #${idx + 1}" }

            val recipient = activeStop.recipientName.trim()
            if (recipient.isNotBlank()) {
                subtitleText.text = recipient
                subtitleText.visibility = View.VISIBLE
            } else {
                subtitleText.visibility = View.GONE
            }

            prevBtn.isEnabled = true
            nextBtn.isEnabled = true
            prevBtn.alpha = 1f
            nextBtn.alpha = 1f
            doneBtn.visibility = View.VISIBLE
        }
    }

    private fun detachOverlayWindow() {
        val wm = windowManager
        val view = overlayView
        if (wm != null && view != null) {
            try {
                wm.removeViewImmediate(view)
            } catch (_: Exception) {
                try {
                    wm.removeView(view)
                } catch (_: Exception) {
                }
            }
        }
        overlayView = null
        layoutParams = null
    }

    private fun computeOverlayWidthPx(): Int {
        val screenWidth = resources.displayMetrics.widthPixels
        return minOf(screenWidth - dpToPx(20), dpToPx(368)).coerceAtLeast(dpToPx(240))
    }

    private fun clampPositionToScreen(params: WindowManager.LayoutParams) {
        val dm = resources.displayMetrics
        val maxX = (dm.widthPixels - params.width).coerceAtLeast(0)
        val maxY = (dm.heightPixels - dpToPx(176)).coerceAtLeast(0)
        params.x = params.x.coerceIn(0, maxX)
        params.y = params.y.coerceIn(dpToPx(24), maxY.coerceAtLeast(dpToPx(24)))
    }

    private fun saveOverlayPosition(x: Int, y: Int) {
        getSharedPreferences(PREFS_OVERLAY_POS, Context.MODE_PRIVATE).edit {
            putInt(KEY_POS_X, x)
            putInt(KEY_POS_Y, y)
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    companion object {
        const val EXTRA_REQUEST_MIC_PERMISSION = "extra_request_mic_permission"

        private const val PREFS_OVERLAY_POS = "waystone_overlay_pos"
        private const val KEY_POS_X = "pos_x"
        private const val KEY_POS_Y = "pos_y"

        private const val COLOR_DARK_EMERALD = 0xFF3AD992.toInt()
        private const val COLOR_DARK_TEXT = 0xFFF2F6F4.toInt()
        private const val COLOR_DARK_SUBTEXT = 0xFFB0BCB7.toInt()
        private const val COLOR_DARK_ON_EMERALD = 0xFF07291B.toInt()

        private const val COLOR_LIGHT_EMERALD = 0xFF0E9462.toInt()
        private const val COLOR_LIGHT_TEXT = 0xFF151E1B.toInt()
        private const val COLOR_LIGHT_SUBTEXT = 0xFF51635D.toInt()
        private const val COLOR_LIGHT_ON_EMERALD = 0xFFFFFFFF.toInt()

        fun start(context: Context) {
            if (!DeviceHelpers.hasOverlayPermission(context)) return
            val intent = Intent(context, FloatingNavOverlayService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, FloatingNavOverlayService::class.java))
            } catch (_: Exception) {
            }
        }
    }
}
