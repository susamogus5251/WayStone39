package com.example.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.R
import com.example.ai.AddressLookupCandidate
import com.example.ai.AmbiguousChar
import com.example.ai.LabelScanResult
import com.example.ai.MapsSourceLink
import com.example.ai.MissingPersonalAiKeyException
import com.example.ai.RoadRoutingEngine
import com.example.ai.WayStoneAiService
import com.example.crash.WayStoneCrashReporter
import com.example.data.local.AddressNormalizer
import com.example.data.local.ArchiveMergeResult
import com.example.data.local.ArchiveMergeStrategy
import com.example.data.local.CourierRouteEntity
import com.example.data.local.DeliveryHistoryEntity
import com.example.data.local.DeliveryStopEntity
import com.example.data.local.DuplicateContactPair
import com.example.data.local.IcyRoadEntity
import com.example.data.local.LearnedAddressArchiveCodec
import com.example.data.local.LearnedAddressEntity
import com.example.data.local.LocalAiSession
import com.example.data.local.PhoneContactEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.ScanImageStorage
import com.example.data.local.ScannedParcelEntity
import com.example.data.local.UserPreferences
import com.example.data.local.WayStoneDatabase
import com.example.data.local.WayStoneRepository
import com.example.navigation.RouteReoptimizeOutcome
import com.example.navigation.RouteReoptimizer
import com.example.navigation.WayStoneOverlayCoordinator
import com.example.notifications.WayStoneNotificationHelper
import com.example.update.GitHubUpdateManager
import com.example.update.UpdateCheckState
import com.example.update.UpdateInstallState
import com.example.update.UpdateSchedulerHelper
import com.example.util.Code39Encoder
import com.example.util.DeviceHelpers
import com.example.util.UserCoordinates
import com.example.util.VoiceCommand
import com.example.util.VoiceNavigationHelper
import com.example.auth.safeFirebaseAuth
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.util.Calendar
import java.util.Locale

private const val TAG = "WayStoneViewModel"

enum class NavSection {
    ROUTE,
    SCANNER,
    CODES,
    ICY_ROADS,
    HISTORY,
    PHONEBOOK
}

sealed interface AsyncActionState {
    data object Idle : AsyncActionState
    data class Loading(val message: String) : AsyncActionState
    data class Success(val message: String) : AsyncActionState
    data class Error(val message: String) : AsyncActionState
}

sealed interface ApiKeySetupStage {
    data object Loading : ApiKeySetupStage
    data object NeedsInput : ApiKeySetupStage
    data object Ready : ApiKeySetupStage
}

data class PendingContactSuggestion(
    val name: String,
    val phoneNumber: String,
    val address: String,
    val details: String
)

data class BatchCropSpec(
    val xFrac: Float,
    val yFrac: Float,
    val wFrac: Float,
    val hFrac: Float
)

data class BatchScanProgress(
    val processed: Int,
    val total: Int,
    val failed: Int = 0
)

data class StopWithParcels(
    val stop: DeliveryStopEntity,
    val parcels: List<ScannedParcelEntity>
) {
    val pacchiCount: Int
        get() = parcels.count { it.parcelType == "PACCO" }.let { count ->
            if (parcels.isEmpty()) 1 else count
        }

    val raccomandateCount: Int
        get() = parcels.count { it.parcelType == "RACCOMANDATA" }

    val trunkCount: Int
        get() = parcels.count { it.inTrunk }

    val bestScanImagePath: String
        get() = stop.scanImagePath.ifBlank {
            parcels.firstOrNull { it.scanImagePath.isNotBlank() }?.scanImagePath.orEmpty()
        }
}

data class ScannerDraftState(
    val savedParcelId: Long? = null,
    val isEditorOpen: Boolean = false,
    val code39: String = "",
    val addressName: String = "",
    val parcelType: String = "PACCO",
    val inTrunk: Boolean = false,
    val recipientName: String = "",
    val phoneNumber: String = "",
    val details: String = "",
    val ambiguousChars: List<AmbiguousChar> = emptyList(),
    val addToActiveRoute: Boolean = true,
    val scanImagePath: String = "",
    val manualLat: Double? = null,
    val manualLng: Double? = null
) {
    fun hasUnsavedContent(): Boolean =
        savedParcelId == null && (
            code39.isNotBlank() ||
                addressName.isNotBlank() ||
                recipientName.isNotBlank() ||
                phoneNumber.isNotBlank() ||
                details.isNotBlank() ||
                scanImagePath.isNotBlank()
            )
}

internal object AutoArchiveScheduler {
    sealed interface Decision {
        data class SleepUntil(val delayMs: Long) : Decision
        data object ArchiveNow : Decision
    }

    fun evaluate(
        nowMillis: Long,
        lastAutoArchivedDayKey: String,
        autoArchiveHour: Int,
        autoArchiveMinute: Int,
        routeCreatedAt: Long?,
        stopsCount: Int,
        hasDeliveredStops: Boolean,
        latestStopActivityAt: Long?
    ): Decision {
        val calToday = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, autoArchiveHour.coerceIn(0, 23))
            set(Calendar.MINUTE, autoArchiveMinute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val targetTodayMillis = calToday.timeInMillis
        val todayKey = WayStoneRepository.dayKeyForTimestamp(nowMillis)

        if (lastAutoArchivedDayKey == todayKey) {
            val nextTarget = (calToday.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, 1)
            }.timeInMillis
            return Decision.SleepUntil((nextTarget - nowMillis + 500L).coerceAtLeast(60_000L))
        }

        if (nowMillis < targetTodayMillis) {
            return Decision.SleepUntil((targetTodayMillis - nowMillis + 500L).coerceAtLeast(1_000L))
        }

        val latestActivity = listOfNotNull(routeCreatedAt, latestStopActivityAt).maxOrNull()
        val hasPriorActivityBeforeTarget =
            stopsCount > 0 &&
                hasDeliveredStops &&
                latestActivity != null &&
                latestActivity < targetTodayMillis

        return if (hasPriorActivityBeforeTarget) {
            Decision.ArchiveNow
        } else {
            val nextTarget = (calToday.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, 1)
            }.timeInMillis
            Decision.SleepUntil((nextTarget - nowMillis + 500L).coerceAtLeast(60_000L))
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class WayStoneViewModel(application: Application) : AndroidViewModel(application) {

    private val db = WayStoneDatabase.getInstance(application)
    private val repository = WayStoneRepository(db, application)
    private val prefsRepo = PreferencesRepository(application)
    private val aiService = WayStoneAiService()

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferencesFlow
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserPreferences())

    private val firebaseAuth: FirebaseAuth? = safeFirebaseAuth(application)

    private val authUserFlow = callbackFlow {
        val auth = firebaseAuth
        if (auth == null) {
            trySend(null)
            awaitClose { }
        } else {
            trySend(auth.currentUser)
            val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
                trySend(firebaseAuth.currentUser)
            }
            auth.addAuthStateListener(listener)
            awaitClose { auth.removeAuthStateListener(listener) }
        }
    }

    private val localAiSession: StateFlow<LocalAiSession> = prefsRepo.localAiSessionFlow
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, LocalAiSession())

    private val effectiveUidFlow = combine(authUserFlow, localAiSession) { fbUser, local ->
        fbUser?.uid?.takeIf { it.isNotBlank() } ?: local.uid.takeIf { it.isNotBlank() }.orEmpty()
    }.distinctUntilChanged()

    val isUserSignedIn: StateFlow<Boolean> = effectiveUidFlow
        .map { it.isNotBlank() }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            firebaseAuth?.currentUser != null || localAiSession.value.uid.isNotBlank()
        )

    val currentUserEmail: StateFlow<String> = combine(authUserFlow, localAiSession) { fbUser, local ->
        fbUser?.email?.takeIf { it.isNotBlank() } ?: local.email
    }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, firebaseAuth?.currentUser?.email.orEmpty())

    val currentUserDisplayName: StateFlow<String> = combine(authUserFlow, localAiSession) { fbUser, local ->
        fbUser?.displayName?.takeIf { it.isNotBlank() } ?: local.displayName
    }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, firebaseAuth?.currentUser?.displayName.orEmpty())

    val personalApiKey: StateFlow<String> = effectiveUidFlow
        .flatMapLatest { uid ->
            if (uid.isBlank()) flowOf("") else prefsRepo.observePersonalApiKey(uid)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    val hasPersonalApiKey: StateFlow<Boolean> = personalApiKey
        .map { it.isNotBlank() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val apiKeySetupStage: StateFlow<ApiKeySetupStage> = effectiveUidFlow
        .flatMapLatest { uid ->
            if (uid.isBlank()) {
                flowOf(ApiKeySetupStage.Ready)
            } else {
                combine(
                    prefsRepo.observePersonalApiKey(uid),
                    prefsRepo.observePersonalApiKeySetupDone(uid)
                ) { key, setupDone ->
                    if (key.isNotBlank() || setupDone) {
                        ApiKeySetupStage.Ready
                    } else {
                        ApiKeySetupStage.NeedsInput
                    }
                }
            }
        }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            if (firebaseAuth?.currentUser?.uid.isNullOrBlank() && localAiSession.value.uid.isBlank()) {
                ApiKeySetupStage.Ready
            } else {
                ApiKeySetupStage.Loading
            }
        )

    private val _showPersonalKeyDialog = MutableStateFlow(false)
    val showPersonalKeyDialog: StateFlow<Boolean> = _showPersonalKeyDialog.asStateFlow()

    private val _showLoginRequiredDialog = MutableStateFlow(false)
    val showLoginRequiredDialog: StateFlow<Boolean> = _showLoginRequiredDialog.asStateFlow()

    private fun effectivePersonalApiKey(): String =
        if (isUserSignedIn.value) personalApiKey.value else ""

    val activeRoutes: StateFlow<List<CourierRouteEntity>> = repository.activeRoutes
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(10_000), emptyList())

    val currentRoute: StateFlow<CourierRouteEntity?> = repository.currentRoute
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(10_000), null)

    val currentStops: StateFlow<List<DeliveryStopEntity>> = currentRoute
        .flatMapLatest { route ->
            if (route == null) flowOf(emptyList()) else repository.observeStopsForRoute(route.id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val currentRouteParcels: StateFlow<List<ScannedParcelEntity>> = currentRoute
        .flatMapLatest { route ->
            if (route == null) flowOf(emptyList()) else repository.observeParcelsForRoute(route.id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val stopsWithParcels: StateFlow<List<StopWithParcels>> = combine(
        currentStops,
        currentRouteParcels
    ) { stops, parcels ->
        val byStop = parcels.groupBy { it.stopId }
        // Highlight & keep unfound addresses at the very top, then pending, then delivered
        stops.sortedWith(
            compareBy<DeliveryStopEntity> { it.isAddressFound }
                .thenBy { it.isDelivered }
                .thenBy { it.orderIndex }
        ).map { stop ->
            StopWithParcels(
                stop = stop,
                parcels = byStop[stop.id].orEmpty()
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allParcels: StateFlow<List<ScannedParcelEntity>> = repository.allParcels
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allContacts: StateFlow<List<PhoneContactEntity>> = repository.allContacts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allIcyRoads: StateFlow<List<IcyRoadEntity>> = repository.allIcyRoads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allHistory: StateFlow<List<DeliveryHistoryEntity>> = repository.allHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val learnedAddresses: StateFlow<List<LearnedAddressEntity>> = repository.allLearnedAddresses
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _showLearnedArchiveDialog = MutableStateFlow(false)
    val showLearnedArchiveDialog: StateFlow<Boolean> = _showLearnedArchiveDialog.asStateFlow()

    private val _lastArchiveMergeResult = MutableStateFlow<ArchiveMergeResult?>(null)
    val lastArchiveMergeResult: StateFlow<ArchiveMergeResult?> = _lastArchiveMergeResult.asStateFlow()

    private val _selectedSection = MutableStateFlow(NavSection.ROUTE)
    val selectedSection: StateFlow<NavSection> = _selectedSection.asStateFlow()

    private val _actionState = MutableStateFlow<AsyncActionState>(AsyncActionState.Idle)
    val actionState: StateFlow<AsyncActionState> = _actionState.asStateFlow()

    private val _userLocation = MutableStateFlow<UserCoordinates?>(null)
    val userLocation: StateFlow<UserCoordinates?> = _userLocation.asStateFlow()

    private val _activeScanResult = MutableStateFlow<LabelScanResult?>(null)
    val activeScanResult: StateFlow<LabelScanResult?> = _activeScanResult.asStateFlow()

    private val _scannerDraft = MutableStateFlow(ScannerDraftState())
    val scannerDraft: StateFlow<ScannerDraftState> = _scannerDraft.asStateFlow()

    private val _pendingCameraCaptures = MutableStateFlow<List<Bitmap>>(emptyList())
    val pendingCameraCaptures: StateFlow<List<Bitmap>> = _pendingCameraCaptures.asStateFlow()

    private val _pendingCameraAddToRoute = MutableStateFlow(true)
    val pendingCameraAddToRoute: StateFlow<Boolean> = _pendingCameraAddToRoute.asStateFlow()

    private val _pendingLiveScannedCodes = MutableStateFlow<List<String>>(emptyList())
    val pendingLiveScannedCodes: StateFlow<List<String>> = _pendingLiveScannedCodes.asStateFlow()

    private val _pendingGalleryUris = MutableStateFlow<List<Uri>>(emptyList())
    val pendingGalleryUris: StateFlow<List<Uri>> = _pendingGalleryUris.asStateFlow()

    private val _pendingGalleryCropSpecs = MutableStateFlow<Map<Int, BatchCropSpec>>(emptyMap())
    val pendingGalleryCropSpecs: StateFlow<Map<Int, BatchCropSpec>> = _pendingGalleryCropSpecs.asStateFlow()

    private val _pendingGalleryAddToRoute = MutableStateFlow(true)
    val pendingGalleryAddToRoute: StateFlow<Boolean> = _pendingGalleryAddToRoute.asStateFlow()

    private val _pendingCropBitmaps = MutableStateFlow<List<Bitmap>>(emptyList())
    val pendingCropBitmaps: StateFlow<List<Bitmap>> = _pendingCropBitmaps.asStateFlow()

    val pendingScannerItemsCount: StateFlow<Int> = combine(
        _pendingCameraCaptures,
        _pendingLiveScannedCodes,
        _pendingGalleryUris,
        _pendingCropBitmaps,
        _scannerDraft
    ) { captures, liveCodes, galleryUris, cropBitmaps, draft ->
        captures.count { !it.isRecycled } +
            liveCodes.size +
            galleryUris.size +
            cropBitmaps.count { !it.isRecycled } +
            if (draft.hasUnsavedContent()) 1 else 0
    }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    private var draftSyncJob: Job? = null
    private var batchScanJob: Job? = null
    private var aiRecheckJob: Job? = null
    private var updateCheckJob: Job? = null
    private var updateDownloadJob: Job? = null
    private val backgroundGeocodeSemaphore = Semaphore(2)

    private val _updateCheckState = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)
    val updateCheckState: StateFlow<UpdateCheckState> = _updateCheckState.asStateFlow()

    private val _updateInstallState = MutableStateFlow<UpdateInstallState>(UpdateInstallState.Idle)
    val updateInstallState: StateFlow<UpdateInstallState> = _updateInstallState.asStateFlow()

    private val _showUpdateDialog = MutableStateFlow(false)
    val showUpdateDialog: StateFlow<Boolean> = _showUpdateDialog.asStateFlow()

    private val _batchQueueCount = MutableStateFlow(0)
    val batchQueueCount: StateFlow<Int> = _batchQueueCount.asStateFlow()

    private val _batchProgress = MutableStateFlow<BatchScanProgress?>(null)
    val batchProgress: StateFlow<BatchScanProgress?> = _batchProgress.asStateFlow()

    private val _isRecheckingAi = MutableStateFlow(false)
    val isRecheckingAi: StateFlow<Boolean> = _isRecheckingAi.asStateFlow()

    private val _aiRecheckProgress = MutableStateFlow<BatchScanProgress?>(null)
    val aiRecheckProgress: StateFlow<BatchScanProgress?> = _aiRecheckProgress.asStateFlow()

    private val _pendingContactSuggestion = MutableStateFlow<PendingContactSuggestion?>(null)
    val pendingContactSuggestion: StateFlow<PendingContactSuggestion?> = _pendingContactSuggestion.asStateFlow()

    private val _duplicatePairs = MutableStateFlow<List<DuplicateContactPair>>(emptyList())
    val duplicatePairs: StateFlow<List<DuplicateContactPair>> = _duplicatePairs.asStateFlow()

    private val _isNavigatingRoute = MutableStateFlow(false)
    val isNavigatingRoute: StateFlow<Boolean> = _isNavigatingRoute.asStateFlow()

    private val _showDeliveryPopupForStop = MutableStateFlow<StopWithParcels?>(null)
    val showDeliveryPopupForStop: StateFlow<StopWithParcels?> = _showDeliveryPopupForStop.asStateFlow()

    private val _mapsSources = MutableStateFlow<List<MapsSourceLink>>(emptyList())
    val mapsSources: StateFlow<List<MapsSourceLink>> = _mapsSources.asStateFlow()

    private val _needsReoptimizeAfterFix = MutableStateFlow(false)
    val needsReoptimizeAfterFix: StateFlow<Boolean> = _needsReoptimizeAfterFix.asStateFlow()

    private val _destinationReachedEvent = MutableSharedFlow<StopWithParcels>(extraBufferCapacity = 4)
    val destinationReachedEvent: SharedFlow<StopWithParcels> = _destinationReachedEvent.asSharedFlow()

    private val _enterPipModeEvent = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val enterPipModeEvent: SharedFlow<Unit> = _enterPipModeEvent.asSharedFlow()

    private val _arrivedAtStopId = MutableStateFlow<Long?>(null)
    val arrivedAtStopId: StateFlow<Long?> = _arrivedAtStopId.asStateFlow()

    private val arrivedChimeStopIds = mutableSetOf<Long>()

    val voiceHelper = VoiceNavigationHelper(application) { cmd ->
        handleVoiceCommand(cmd)
    }

    init {
        viewModelScope.launch {
            repository.ensureInitialRoute()
            startAutoArchiveWatcher()
        }
        viewModelScope.launch {
            GitHubUpdateManager.cleanupStaleDownloadedApks(getApplication())
            val initialPrefs = prefsRepo.preferencesFlow.first()
            UpdateSchedulerHelper.scheduleUpdateCheck(getApplication(), initialPrefs)
            val knownNewer = initialPrefs.latestKnownVersion.isNotBlank() &&
                GitHubUpdateManager.compareVersions(
                    initialPrefs.latestKnownVersion,
                    BuildConfig.VERSION_NAME
                ) > 0
            if (initialPrefs.isOnlineMode &&
                (knownNewer || (initialPrefs.autoUpdateEnabled && UpdateSchedulerHelper.isUpdateCheckDue(initialPrefs)))
            ) {
                checkForUpdates(isManual = false)
            }
        }
        observePersistentNotificationState()
        observeArrivalProximity()
        observeOverlayCoordinator()
    }

    private fun observeOverlayCoordinator() {
        viewModelScope.launch {
            combine(
                WayStoneOverlayCoordinator.activeStopId,
                stopsWithParcels,
                isNavigatingRoute
            ) { overlayStopId, stops, navigating ->
                if (navigating && overlayStopId != null) {
                    stops.firstOrNull { it.stop.id == overlayStopId && !it.stop.isDelivered }
                } else null
            }.collectLatest { matched ->
                if (matched != null && _showDeliveryPopupForStop.value?.stop?.id != matched.stop.id) {
                    _showDeliveryPopupForStop.value = matched
                }
            }
        }
        viewModelScope.launch {
            var wasTandemActive = WayStoneOverlayCoordinator.isTandemNavActive.value
            WayStoneOverlayCoordinator.isTandemNavActive.collect { isActive ->
                if (wasTandemActive && !isActive &&
                    _isNavigatingRoute.value &&
                    preferences.value.preferredNavEngine == "GOOGLE_MAPS"
                ) {
                    _isNavigatingRoute.value = false
                    _showDeliveryPopupForStop.value = null
                    _arrivedAtStopId.value = null
                    arrivedChimeStopIds.clear()
                    voiceHelper.stopListening()
                }
                wasTandemActive = isActive
            }
        }
        viewModelScope.launch {
            voiceHelper.isSessionActive.collect { active ->
                WayStoneOverlayCoordinator.setVoiceListening(active)
            }
        }
        viewModelScope.launch {
            WayStoneOverlayCoordinator.voiceToggleRequests.collect {
                setVoiceCommandsListening(!voiceHelper.isSessionActive.value)
            }
        }
    }

    private data class NotificationSyncSnapshot(
        val enabled: Boolean,
        val isDarkMode: Boolean,
        val isNavigating: Boolean,
        val activeStop: StopWithParcels?,
        val pendingCount: Int
    )

    private fun observePersistentNotificationState() {
        viewModelScope.launch {
            combine(
                preferences,
                isNavigatingRoute,
                showDeliveryPopupForStop,
                stopsWithParcels
            ) { prefs, navigating, selectedPopupStop, stops ->
                val pending = stops.filter { !it.stop.isDelivered }
                val resolvedActiveStop = if (navigating) {
                    val matched = selectedPopupStop?.let { current ->
                        stops.firstOrNull { it.stop.id == current.stop.id && !it.stop.isDelivered }
                    }
                    matched ?: pending.firstOrNull()
                } else {
                    null
                }
                NotificationSyncSnapshot(
                    enabled = prefs.persistentNotificationEnabled,
                    isDarkMode = prefs.isDarkMode,
                    isNavigating = navigating && resolvedActiveStop != null,
                    activeStop = resolvedActiveStop,
                    pendingCount = pending.size
                )
            }
                .distinctUntilChanged()
                .collectLatest { snap ->
                    if (snap.isNavigating && _showDeliveryPopupForStop.value != snap.activeStop) {
                        _showDeliveryPopupForStop.value = snap.activeStop
                    }
                    WayStoneNotificationHelper.syncNotification(
                        context = getApplication(),
                        enabled = snap.enabled,
                        isDarkMode = snap.isDarkMode,
                        isNavigating = snap.isNavigating,
                        activeStop = snap.activeStop,
                        pendingCount = snap.pendingCount
                    )
                }
        }
    }

    private fun observeArrivalProximity() {
        viewModelScope.launch {
            combine(isNavigatingRoute, showDeliveryPopupForStop) { nav, stop ->
                if (nav) stop else null
            }
                .distinctUntilChanged { a, b ->
                    a?.stop?.id == b?.stop?.id &&
                        a?.stop?.latitude == b?.stop?.latitude &&
                        a?.stop?.longitude == b?.stop?.longitude
                }
                .collectLatest { target ->
                    if (target == null) {
                        _arrivedAtStopId.value = null
                        return@collectLatest
                    }
                    val lat = target.stop.latitude
                    val lng = target.stop.longitude
                    if (lat == null || lng == null) {
                        _arrivedAtStopId.value = null
                        return@collectLatest
                    }
                    while (isActive) {
                        val app = getApplication<Application>()
                        val hasFine = ContextCompat.checkSelfPermission(
                            app,
                            Manifest.permission.ACCESS_FINE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                        val hasCoarse = ContextCompat.checkSelfPermission(
                            app,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!hasFine && !hasCoarse) {
                            return@collectLatest
                        }

                        var nextDelayMs = 15_000L
                        val coords = DeviceHelpers.getCurrentCoordinates(app)
                        if (coords != null) {
                            _userLocation.value = coords
                            val distMeters = WayStoneAiService.haversineKm(
                                coords.latitude,
                                coords.longitude,
                                lat,
                                lng
                            ) * 1000.0
                            if (distMeters <= 70.0) {
                                _arrivedAtStopId.value = target.stop.id
                                if (arrivedChimeStopIds.add(target.stop.id)) {
                                    _destinationReachedEvent.tryEmit(target)
                                }
                                nextDelayMs = 15_000L
                            } else {
                                if (_arrivedAtStopId.value == target.stop.id) {
                                    _arrivedAtStopId.value = null
                                }
                                nextDelayMs = when {
                                    distMeters > 1500.0 -> 30_000L
                                    distMeters > 350.0 -> 15_000L
                                    else -> 8_000L
                                }
                            }
                        } else {
                            nextDelayMs = 20_000L
                        }
                        delay(nextDelayMs)
                    }
                }
        }
    }

    fun selectSection(section: NavSection) {
        _selectedSection.value = section
        WayStoneCrashReporter.recordScreen(section.name)
    }

    fun clearActionState() {
        _actionState.value = AsyncActionState.Idle
    }

    fun toggleDarkMode() {
        viewModelScope.launch {
            prefsRepo.setDarkMode(!preferences.value.isDarkMode)
        }
    }

    fun toggleOnlineMode() {
        viewModelScope.launch {
            prefsRepo.setOnlineMode(!preferences.value.isOnlineMode)
        }
    }

    fun setDrawerOnRight(onRight: Boolean) {
        viewModelScope.launch {
            prefsRepo.setDrawerOnRight(onRight)
        }
    }

    fun toggleSoundEffects() {
        viewModelScope.launch {
            prefsRepo.setSoundEffectsEnabled(!preferences.value.soundEffectsEnabled)
        }
    }

    fun openLoginRequiredDialog() {
        _showLoginRequiredDialog.value = true
    }

    fun dismissLoginRequiredDialog() {
        _showLoginRequiredDialog.value = false
    }

    fun openPersonalKeyDialog() {
        if (!isUserSignedIn.value) {
            _showLoginRequiredDialog.value = true
            return
        }
        _showPersonalKeyDialog.value = true
    }

    fun dismissPersonalKeyDialog() {
        _showPersonalKeyDialog.value = false
    }

    fun savePersonalApiKey(apiKey: String) {
        val uid = firebaseAuth?.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: localAiSession.value.uid.takeIf { it.isNotBlank() }
            .orEmpty()
        if (uid.isBlank()) return
        viewModelScope.launch {
            prefsRepo.setPersonalApiKey(uid, apiKey)
            _showPersonalKeyDialog.value = false
            _actionState.value = if (apiKey.trim().isNotBlank()) {
                AsyncActionState.Success("Chiave Google AI Studio salvata per il tuo account.")
            } else {
                AsyncActionState.Success("Chiave Google AI Studio rimossa.")
            }
        }
    }

    fun completeSetupWithPersonalApiKey(apiKey: String) {
        val uid = firebaseAuth?.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: localAiSession.value.uid.takeIf { it.isNotBlank() }
            .orEmpty()
        if (uid.isBlank()) return
        val cleaned = apiKey.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            prefsRepo.setPersonalApiKey(uid, cleaned)
            prefsRepo.markPersonalApiKeySetupDone(uid, true)
            _showPersonalKeyDialog.value = false
            _actionState.value = AsyncActionState.Success("Chiave Google AI Studio salvata per il tuo account.")
        }
    }

    fun skipPersonalApiKeySetup() {
        val uid = firebaseAuth?.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: localAiSession.value.uid.takeIf { it.isNotBlank() }
            .orEmpty()
        if (uid.isBlank()) return
        viewModelScope.launch {
            prefsRepo.markPersonalApiKeySetupDone(uid, true)
        }
    }

    fun activateLocalAiSession(apiKey: String, accountLabel: String = "") {
        viewModelScope.launch {
            prefsRepo.activateLocalAiSession(apiKey, accountLabel)
            _showLoginRequiredDialog.value = false
            _actionState.value = AsyncActionState.Success("AI Gemini attivata con la tua chiave personale.")
        }
    }

    fun clearLocalAiSession() {
        viewModelScope.launch {
            prefsRepo.clearLocalAiSession()
        }
    }

    fun setPreferredNavEngine(engine: String) {
        viewModelScope.launch {
            prefsRepo.setPreferredNavEngine(engine)
            if (engine != "GOOGLE_MAPS") {
                WayStoneOverlayCoordinator.stopTandemNav()
            } else if (_isNavigatingRoute.value && preferences.value.floatingOverlayEnabled) {
                ensureOverlayRunningIfEligible()
            }
        }
    }

    fun setFloatingOverlayEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setFloatingOverlayEnabled(enabled)
            if (!enabled) {
                WayStoneOverlayCoordinator.stopTandemNav()
            } else if (_isNavigatingRoute.value && preferences.value.preferredNavEngine == "GOOGLE_MAPS") {
                ensureOverlayRunningIfEligible()
            }
        }
    }

    fun ensureOverlayRunningIfEligible() {
        val prefs = preferences.value
        val app = getApplication<Application>()
        if (prefs.preferredNavEngine == "GOOGLE_MAPS" &&
            prefs.floatingOverlayEnabled &&
            _isNavigatingRoute.value &&
            DeviceHelpers.supportsPictureInPicture(app)
        ) {
            val activeId = _showDeliveryPopupForStop.value?.stop?.id
                ?: stopsWithParcels.value.firstOrNull { !it.stop.isDelivered }?.stop?.id
            WayStoneOverlayCoordinator.startTandemNav(activeId)
        }
    }

    fun requestEnterPipMode() {
        val prefs = preferences.value
        val app = getApplication<Application>()
        if (!DeviceHelpers.supportsPictureInPicture(app)) {
            _actionState.value = AsyncActionState.Error(
                "Picture-in-Picture non supportato su questo dispositivo."
            )
            return
        }
        if (prefs.preferredNavEngine != "GOOGLE_MAPS" || !prefs.floatingOverlayEnabled || !_isNavigatingRoute.value) {
            _actionState.value = AsyncActionState.Error(
                "Avvia il giro con Google Maps e attiva la mini-finestra PiP."
            )
            return
        }
        val activeId = _showDeliveryPopupForStop.value?.stop?.id
            ?: stopsWithParcels.value.firstOrNull { !it.stop.isDelivered }?.stop?.id
        WayStoneOverlayCoordinator.startTandemNav(activeId)
        _enterPipModeEvent.tryEmit(Unit)
    }

    fun setUseAiScan(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setUseAiScan(enabled)
        }
    }

    fun setPersistentNotificationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setPersistentNotificationEnabled(enabled)
        }
    }

    fun refreshPersistentNotification() {
        val prefs = preferences.value
        val pending = stopsWithParcels.value.filter { !it.stop.isDelivered }
        val activeStop = if (_isNavigatingRoute.value) {
            val current = _showDeliveryPopupForStop.value
            current?.let { c -> pending.firstOrNull { it.stop.id == c.stop.id } } ?: pending.firstOrNull()
        } else {
            null
        }
        WayStoneNotificationHelper.syncNotification(
            context = getApplication(),
            enabled = prefs.persistentNotificationEnabled,
            isDarkMode = prefs.isDarkMode,
            isNavigating = _isNavigatingRoute.value && activeStop != null,
            activeStop = activeStop,
            pendingCount = pending.size
        )
    }

    fun setAvgStopMinutes(minutes: Int) {
        viewModelScope.launch {
            prefsRepo.setAvgStopMinutes(minutes)
            currentRoute.value?.let { route ->
                repository.updateRoute(route.copy(avgStopMinutes = minutes.coerceIn(1, 45)))
            }
        }
    }

    fun setAutoArchive(enabled: Boolean, hour: Int, minute: Int) {
        viewModelScope.launch {
            prefsRepo.setAutoArchive(enabled, hour, minute)
        }
    }

    fun openUpdateDialog() {
        _showUpdateDialog.value = true
    }

    fun dismissUpdateDialog() {
        _showUpdateDialog.value = false
    }

    fun setUpdateSchedule(enabled: Boolean, frequencyHours: Int, hour: Int, minute: Int) {
        viewModelScope.launch {
            prefsRepo.setUpdateSchedule(enabled, frequencyHours, hour, minute)
            val updated = preferences.value.copy(
                autoUpdateEnabled = enabled,
                updateFrequencyHours = frequencyHours.coerceIn(1, 720),
                updateCheckHour = hour.coerceIn(0, 23),
                updateCheckMinute = minute.coerceIn(0, 59)
            )
            UpdateSchedulerHelper.scheduleUpdateCheck(getApplication(), updated)
        }
    }

    fun checkForUpdatesManually() {
        checkForUpdates(isManual = true, autoInstallIfAvailable = false)
    }

    fun checkAndAutoInstallUpdates(hostContext: Context = getApplication()) {
        val current = _updateCheckState.value
        if (current is UpdateCheckState.UpdateAvailable && current.release.hasDirectApk) {
            downloadAndInstallUpdate(hostContext)
            return
        }
        checkForUpdates(isManual = true, autoInstallIfAvailable = true, hostContext = hostContext)
    }

    private fun checkForUpdates(
        isManual: Boolean,
        autoInstallIfAvailable: Boolean = false,
        hostContext: Context = getApplication()
    ) {
        updateCheckJob?.cancel()
        updateCheckJob = viewModelScope.launch {
            _updateInstallState.value = UpdateInstallState.Idle
            _updateCheckState.value = UpdateCheckState.Checking(0.05f, "Avvio controllo GitHub...")
            val result = GitHubUpdateManager.checkForUpdates { progress, message ->
                _updateCheckState.value = UpdateCheckState.Checking(progress, message)
            }
            _updateCheckState.value = result
            when (result) {
                is UpdateCheckState.UpdateAvailable -> {
                    prefsRepo.recordUpdateCheckResult(
                        checkedAt = result.checkedAt,
                        latestVersion = result.release.versionName,
                        releaseUrl = result.release.htmlUrl
                    )
                    UpdateSchedulerHelper.scheduleUpdateCheck(
                        getApplication(),
                        preferences.value.copy(lastUpdateCheckAt = result.checkedAt)
                    )
                    WayStoneNotificationHelper.showUpdateAvailableNotification(
                        context = getApplication(),
                        versionLabel = result.release.tagName.ifBlank { result.release.versionName },
                        releaseUrl = result.release.htmlUrl
                    )
                    if (autoInstallIfAvailable && result.release.hasDirectApk) {
                        downloadAndInstallUpdate(hostContext)
                    } else if (isManual) {
                        _actionState.value = AsyncActionState.Success(
                            "Nuova versione ${result.release.tagName} trovata (${result.release.sourceLabel})."
                        )
                    }
                }
                is UpdateCheckState.UpToDate -> {
                    prefsRepo.recordUpdateCheckResult(
                        checkedAt = result.checkedAt,
                        latestVersion = result.latestTag,
                        releaseUrl = result.releaseUrl
                    )
                    UpdateSchedulerHelper.scheduleUpdateCheck(
                        getApplication(),
                        preferences.value.copy(lastUpdateCheckAt = result.checkedAt)
                    )
                    if (isManual) {
                        _actionState.value = AsyncActionState.Success(
                            "WayStone39 è già aggiornato (v${result.currentVersion})."
                        )
                    }
                }
                is UpdateCheckState.Error -> {
                    if (isManual) {
                        _actionState.value = AsyncActionState.Error(result.message)
                    }
                }
                else -> Unit
            }
        }
    }

    fun downloadAndInstallUpdate(hostContext: Context = getApplication()) {
        val currentCheck = _updateCheckState.value as? UpdateCheckState.UpdateAvailable ?: return
        val release = currentCheck.release
        val app = getApplication<Application>()

        if (!release.hasDirectApk) {
            DeviceHelpers.openUrl(app, release.htmlUrl.ifBlank { GitHubUpdateManager.RELEASES_PAGE_URL })
            return
        }

        updateDownloadJob?.cancel()
        updateDownloadJob = viewModelScope.launch {
            try {
                _updateInstallState.value = UpdateInstallState.Downloading(
                    progress = 0.02f,
                    downloadedBytes = 0L,
                    totalBytes = release.apkSizeBytes,
                    statusMessage = "Connessione al download GitHub..."
                )
                val apkFile = GitHubUpdateManager.downloadReleaseApk(
                    context = app,
                    release = release
                ) { progress, downloaded, total, message ->
                    _updateInstallState.value = UpdateInstallState.Downloading(
                        progress = progress,
                        downloadedBytes = downloaded,
                        totalBytes = total,
                        statusMessage = message
                    )
                }.getOrElse { err ->
                    _updateInstallState.value = UpdateInstallState.Error(
                        message = err.localizedMessage ?: "Errore durante il download dell'APK da GitHub.",
                        release = release
                    )
                    return@launch
                }

                val compatibilityError = GitHubUpdateManager.inspectDownloadedApkCompatibility(app, apkFile)
                if (compatibilityError != null) {
                    apkFile.delete()
                    _updateInstallState.value = UpdateInstallState.Error(
                        message = compatibilityError,
                        release = release
                    )
                    return@launch
                }

                if (GitHubUpdateManager.canRequestPackageInstalls(app)) {
                    _updateInstallState.value = UpdateInstallState.ReadyToInstall(
                        apkFile = apkFile,
                        release = release
                    )
                    val launched = GitHubUpdateManager.launchApkInstaller(hostContext, apkFile)
                    if (!launched) {
                        _updateInstallState.value = UpdateInstallState.Error(
                            message = "Impossibile avviare l'installer Android. Prova ad aprire la release su GitHub.",
                            release = release
                        )
                    }
                } else {
                    _updateInstallState.value = UpdateInstallState.NeedsUnknownSourcesPermission(
                        apkFile = apkFile,
                        release = release
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("WayStoneViewModel", "Update APK download failed", e)
                _updateInstallState.value = UpdateInstallState.Error(
                    message = e.localizedMessage ?: "Errore durante il download dell'APK da GitHub.",
                    release = release
                )
            }
        }
    }

    fun onUnknownSourcesPermissionReturned(hostContext: Context = getApplication()) {
        val app = getApplication<Application>()
        val state = _updateInstallState.value
        val (apkFile, release) = when (state) {
            is UpdateInstallState.NeedsUnknownSourcesPermission -> state.apkFile to state.release
            is UpdateInstallState.ReadyToInstall -> state.apkFile to state.release
            else -> return
        }
        if (!apkFile.exists()) {
            _updateInstallState.value = UpdateInstallState.Idle
            downloadAndInstallUpdate(hostContext)
            return
        }
        if (GitHubUpdateManager.canRequestPackageInstalls(app)) {
            _updateInstallState.value = UpdateInstallState.ReadyToInstall(apkFile, release)
            val launched = GitHubUpdateManager.launchApkInstaller(hostContext, apkFile)
            if (!launched) {
                _updateInstallState.value = UpdateInstallState.Error(
                    message = "Impossibile avviare l'installer Android.",
                    release = release
                )
            }
        } else {
            _updateInstallState.value = UpdateInstallState.NeedsUnknownSourcesPermission(apkFile, release)
        }
    }

    fun retryInstallApk(hostContext: Context = getApplication()) {
        val app = getApplication<Application>()
        val state = _updateInstallState.value as? UpdateInstallState.ReadyToInstall ?: return
        val apkFile = state.apkFile
        if (!apkFile.exists()) {
            downloadAndInstallUpdate(hostContext)
            return
        }
        if (GitHubUpdateManager.canRequestPackageInstalls(app)) {
            val launched = GitHubUpdateManager.launchApkInstaller(hostContext, apkFile)
            if (!launched) {
                _updateInstallState.value = UpdateInstallState.Error(
                    message = "Impossibile avviare l'installer Android.",
                    release = state.release
                )
            }
        } else {
            _updateInstallState.value = UpdateInstallState.NeedsUnknownSourcesPermission(apkFile, state.release)
        }
    }

    fun markTutorialSeen(tutorialId: String) {
        viewModelScope.launch {
            prefsRepo.markTutorialSeen(tutorialId)
        }
    }

    fun skipAllTutorials() {
        viewModelScope.launch {
            prefsRepo.disableAllTutorials()
        }
    }

    fun resetTutorials() {
        viewModelScope.launch {
            prefsRepo.resetAllTutorials()
            _actionState.value = AsyncActionState.Success("Tutorial riattivati per tutte le funzioni.")
        }
    }

    fun refreshUserLocation(onLocated: ((UserCoordinates) -> Unit)? = null) {
        viewModelScope.launch {
            val coords = DeviceHelpers.getCurrentCoordinates(getApplication())
            if (coords != null) {
                _userLocation.value = coords
                onLocated?.invoke(coords)
            } else {
                _actionState.value = AsyncActionState.Error("Posizione GPS non disponibile. Verifica i permessi e il GPS.")
            }
        }
    }

    private fun startAutoArchiveWatcher() {
        viewModelScope.launch {
            preferences.collectLatest { prefs ->
                if (!prefs.autoArchiveEnabled) return@collectLatest
                while (true) {
                    try {
                        val now = System.currentTimeMillis()
                        val route = currentRoute.value
                        val stops = currentStops.value
                        val decision = AutoArchiveScheduler.evaluate(
                            nowMillis = now,
                            lastAutoArchivedDayKey = prefs.lastAutoArchivedDayKey,
                            autoArchiveHour = prefs.autoArchiveHour,
                            autoArchiveMinute = prefs.autoArchiveMinute,
                            routeCreatedAt = route?.createdAt,
                            stopsCount = stops.size,
                            hasDeliveredStops = stops.any { it.isDelivered },
                            latestStopActivityAt = stops.mapNotNull { it.deliveredAt }.maxOrNull()
                        )
                        when (decision) {
                            is AutoArchiveScheduler.Decision.SleepUntil -> {
                                // Re-check periodically in case stops change near boundary, max 10 min sleep
                                delay(decision.delayMs.coerceAtMost(600_000L))
                            }
                            AutoArchiveScheduler.Decision.ArchiveNow -> {
                                if (route != null) {
                                    repository.archiveRouteToHistory(route)
                                    prefsRepo.setLastAutoArchivedDayKey(WayStoneRepository.todayKey())
                                    _actionState.value = AsyncActionState.Success(
                                        "Giro '${route.name}' archiviato automaticamente nello storico."
                                    )
                                } else {
                                    delay(600_000L)
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Auto-archive scheduler error", e)
                        delay(300_000L)
                    }
                }
            }
        }
    }

    // --- Routes Management ---

    fun createNewRoute(name: String, startAddress: String, endAddress: String) {
        viewModelScope.launch {
            val prefs = preferences.value
            repository.createAndActivateRoute(
                name = name,
                startAddress = startAddress,
                endAddress = endAddress,
                avgStopMinutes = prefs.avgStopMinutes
            )
            _mapsSources.value = emptyList()
            _actionState.value = AsyncActionState.Success("Nuovo giro '$name' creato e attivato.")
        }
    }

    fun switchRoute(routeId: Long) {
        viewModelScope.launch {
            repository.switchActiveRoute(routeId)
            stopInAppNavigation()
            _mapsSources.value = emptyList()
        }
    }

    fun updateCurrentRouteConfig(
        name: String,
        startAddress: String,
        endAddress: String,
        useCurrentAsStart: Boolean = false
    ) {
        viewModelScope.launch {
            val route = currentRoute.value ?: return@launch
            val coords = if (useCurrentAsStart) DeviceHelpers.getCurrentCoordinates(getApplication()) else null
            if (coords != null) _userLocation.value = coords
            repository.updateRoute(
                route.copy(
                    name = name.ifBlank { route.name },
                    startAddress = if (useCurrentAsStart && coords != null) {
                        "Posizione attuale (${String.format(Locale.US, "%.4f, %.4f", coords.latitude, coords.longitude)})"
                    } else {
                        startAddress.trim()
                    },
                    startLat = if (useCurrentAsStart && coords != null) coords.latitude else route.startLat,
                    startLng = if (useCurrentAsStart && coords != null) coords.longitude else route.startLng,
                    endAddress = endAddress.trim()
                )
            )
        }
    }

    fun deleteRoute(route: CourierRouteEntity) {
        viewModelScope.launch {
            val isDeletingActive = currentRoute.value?.id == route.id
            repository.deleteRoute(route)
            if (isDeletingActive) {
                stopInAppNavigation()
                _mapsSources.value = emptyList()
            }
            _actionState.value = AsyncActionState.Success("Giro '${route.name}' eliminato.")
        }
    }

    fun archiveCurrentRouteNow() {
        viewModelScope.launch {
            val route = currentRoute.value ?: return@launch
            repository.archiveRouteToHistory(route)
            stopInAppNavigation()
            _actionState.value = AsyncActionState.Success("Giro '${route.name}' salvato nello storico.")
        }
    }

    // --- Stops & Optimization ---

    suspend fun searchAddressLive(query: String): List<AddressLookupCandidate> {
        val learned = repository.getAllLearnedAddressesOnce()
        return aiService.searchAddressCandidates(
            context = getApplication(),
            query = query,
            isOnline = preferences.value.isOnlineMode,
            nearLat = _userLocation.value?.latitude,
            nearLng = _userLocation.value?.longitude,
            learnedEntries = learned,
            limit = 5
        )
    }

    fun addManualStop(
        address: String,
        recipientName: String,
        phoneNumber: String,
        parcelType: String,
        inTrunk: Boolean,
        code39: String = "",
        details: String = "",
        manualLat: Double? = null,
        manualLng: Double? = null
    ) {
        viewModelScope.launch {
            val route = currentRoute.value ?: repository.ensureInitialRoute()
            val isOnline = preferences.value.isOnlineMode
            var lat: Double? = manualLat
            var lng: Double? = manualLng
            var sourceTitle = if (manualLat != null && manualLng != null) "MANUAL_PIN" else ""

            if (address.isNotBlank() && (lat == null || lng == null)) {
                val learned = repository.findLearnedCoordinate(address)
                if (learned != null) {
                    lat = learned.latitude
                    lng = learned.longitude
                    sourceTitle = "LEARNED"
                } else if (isOnline) {
                    try {
                        _actionState.value = AsyncActionState.Loading("Verifica posizione indirizzo...")
                        val loc = aiService.geocodeRoughCoordinates(
                            context = getApplication(),
                            address = address,
                            isOnline = true,
                            nearLat = _userLocation.value?.latitude,
                            nearLng = _userLocation.value?.longitude,
                            personalApiKey = effectivePersonalApiKey()
                        )
                        if (loc != null) {
                            lat = loc.first
                            lng = loc.second
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Geocode fallback to unfound for manual pin", e)
                    }
                }
            }
            if (manualLat != null && manualLng != null && address.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(address)) {
                repository.saveLearnedCoordinate(
                    address = address,
                    latitude = manualLat,
                    longitude = manualLng,
                    recipientHint = recipientName,
                    source = "MANUAL"
                )
                aiService.rememberManualCoordinates(getApplication(), address, manualLat, manualLng)
            }
            repository.addOrMergeStopWithParcel(
                routeId = route.id,
                address = address,
                recipientName = recipientName,
                phoneNumber = phoneNumber,
                code39 = code39,
                parcelType = parcelType,
                inTrunk = inTrunk,
                details = details,
                ambiguousPositions = "",
                latitude = lat,
                longitude = lng,
                mapsSourceTitle = sourceTitle,
                createParcelWhenNoCode = true
            )
            _actionState.value = when {
                lat == null -> AsyncActionState.Success("Fermata aggiunta in cima per posizionamento manuale su mappa.")
                sourceTitle == "MANUAL_PIN" -> AsyncActionState.Success("Fermata aggiunta con posizione fissata su mappa.")
                sourceTitle == "LEARNED" -> AsyncActionState.Success("Fermata aggiunta usando le coordinate salvate in archivio.")
                else -> AsyncActionState.Success("Fermata aggiunta e localizzata.")
            }
        }
    }

    fun fixStopCoordinatesOnMap(
        stop: DeliveryStopEntity,
        lat: Double,
        lng: Double,
        editedAddress: String? = null
    ) {
        viewModelScope.launch {
            val finalAddress = editedAddress?.trim()?.takeIf { it.isNotBlank() } ?: stop.address.trim()
            val savedEntry = if (!AddressNormalizer.isPlaceholderAddress(finalAddress)) {
                repository.saveLearnedCoordinate(
                    address = finalAddress,
                    latitude = lat,
                    longitude = lng,
                    recipientHint = stop.recipientName,
                    source = "MANUAL"
                )
            } else null

            if (savedEntry != null) {
                aiService.rememberManualCoordinates(getApplication(), finalAddress, lat, lng)
            }

            repository.updateStop(
                stop.copy(
                    address = finalAddress,
                    latitude = lat,
                    longitude = lng,
                    isAddressFound = true,
                    mapsSourceTitle = "MANUAL_PIN"
                )
            )
            _needsReoptimizeAfterFix.value = true
            _actionState.value = AsyncActionState.Success(
                if (savedEntry != null) {
                    "Coordinate salvate per '$finalAddress' e memorizzate per i prossimi giri."
                } else {
                    "Posizione confermata per '$finalAddress'. Premi 'Ottimizza Giro' per integrarla."
                }
            )
        }
    }

    fun correctScannedStopAndParcel(
        stop: DeliveryStopEntity,
        parcels: List<ScannedParcelEntity>,
        editedAddress: String,
        editedRecipient: String,
        editedPhone: String,
        editedDetails: String,
        editedParcelType: String? = null,
        editedInTrunk: Boolean? = null,
        overrideLat: Double? = null,
        overrideLng: Double? = null
    ) {
        viewModelScope.launch {
            val cleanAddress = editedAddress.trim()
            val cleanRecipient = editedRecipient.trim()
            val cleanPhone = editedPhone.trim()
            val cleanDetails = editedDetails.trim()
            val isRealAddress = cleanAddress.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(cleanAddress)
            val finalAddress = if (isRealAddress) cleanAddress else "Indirizzo da verificare"
            val addressChanged = !stop.address.equals(finalAddress, ignoreCase = true)

            var lat = overrideLat ?: if (addressChanged) null else stop.latitude
            var lng = overrideLng ?: if (addressChanged) null else stop.longitude
            var found = (overrideLat != null && overrideLng != null && isRealAddress) ||
                if (addressChanged) false else stop.isAddressFound
            var sourceTitle = when {
                overrideLat != null && overrideLng != null -> "MANUAL_PIN"
                addressChanged -> ""
                else -> stop.mapsSourceTitle
            }

            if (overrideLat != null && overrideLng != null && isRealAddress) {
                repository.saveLearnedCoordinate(
                    address = finalAddress,
                    latitude = overrideLat,
                    longitude = overrideLng,
                    recipientHint = cleanRecipient,
                    source = "MANUAL"
                )
                aiService.rememberManualCoordinates(getApplication(), finalAddress, overrideLat, overrideLng)
            } else if (isRealAddress && (addressChanged || !found)) {
                val learned = repository.findLearnedCoordinate(finalAddress)
                if (learned != null) {
                    lat = learned.latitude
                    lng = learned.longitude
                    found = true
                    sourceTitle = "LEARNED"
                } else if (preferences.value.isOnlineMode) {
                    try {
                        val loc = aiService.geocodeRoughCoordinates(
                            context = getApplication(),
                            address = finalAddress,
                            isOnline = true,
                            nearLat = _userLocation.value?.latitude,
                            nearLng = _userLocation.value?.longitude,
                            personalApiKey = effectivePersonalApiKey()
                        )
                        if (loc != null) {
                            lat = loc.first
                            lng = loc.second
                            found = true
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
            }

            repository.updateStop(
                stop.copy(
                    address = finalAddress,
                    recipientName = cleanRecipient,
                    phoneNumber = cleanPhone,
                    notes = cleanDetails,
                    latitude = lat,
                    longitude = lng,
                    isAddressFound = found,
                    mapsSourceTitle = sourceTitle
                )
            )
            if (parcels.isNotEmpty()) {
                parcels.forEach { parcel ->
                    val nextType = editedParcelType ?: parcel.parcelType
                    val nextTrunk = when {
                        nextType != "PACCO" -> false
                        editedInTrunk != null -> editedInTrunk
                        else -> parcel.inTrunk
                    }
                    repository.updateParcel(
                        parcel.copy(
                            parcelName = if (isRealAddress) finalAddress else parcel.parcelName,
                            parcelType = nextType,
                            inTrunk = nextTrunk,
                            recipientName = cleanRecipient.ifBlank { parcel.recipientName },
                            phoneNumber = cleanPhone.ifBlank { parcel.phoneNumber },
                            details = cleanDetails.ifBlank { parcel.details }
                        )
                    )
                }
            } else if (editedParcelType != null) {
                repository.insertStandaloneParcel(
                    ScannedParcelEntity(
                        routeId = stop.routeId,
                        stopId = stop.id,
                        code39 = "",
                        parcelName = finalAddress,
                        parcelType = editedParcelType,
                        inTrunk = if (editedParcelType == "PACCO") (editedInTrunk ?: false) else false,
                        recipientName = cleanRecipient,
                        phoneNumber = cleanPhone,
                        details = cleanDetails,
                        dayKey = WayStoneRepository.todayKey(),
                        scanImagePath = stop.scanImagePath
                    )
                )
            }
            if (isRealAddress && !found) {
                geocodeAndPinStopInBackground(stop.id, finalAddress)
            }
            if (addressChanged || overrideLat != null) {
                _needsReoptimizeAfterFix.value = true
            }
            _actionState.value = AsyncActionState.Success(
                when {
                    !isRealAddress -> "Dettagli fermata aggiornati."
                    found -> "Dati corretti e fermata localizzata."
                    else -> "Indirizzo corretto per '$finalAddress'. Puoi anche piazzare il pin sulla mappa."
                }
            )
        }
    }

    fun correctScannedParcel(
        parcel: ScannedParcelEntity,
        editedCode39: String,
        editedAddress: String,
        editedRecipient: String,
        editedPhone: String,
        editedDetails: String,
        editedParcelType: String? = null,
        editedInTrunk: Boolean? = null,
        overrideLat: Double? = null,
        overrideLng: Double? = null
    ) {
        viewModelScope.launch {
            val cleanCode = Code39Encoder.sanitizeCode39(editedCode39).ifBlank { parcel.code39 }
            val cleanAddress = editedAddress.trim()
            val cleanRecipient = editedRecipient.trim()
            val cleanPhone = editedPhone.trim()
            val cleanDetails = editedDetails.trim()
            val nextType = if ((editedParcelType ?: parcel.parcelType).equals("RACCOMANDATA", ignoreCase = true)) {
                "RACCOMANDATA"
            } else "PACCO"
            val nextTrunk = when {
                nextType != "PACCO" -> false
                editedInTrunk != null -> editedInTrunk
                else -> parcel.inTrunk
            }
            val isRealAddress = cleanAddress.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(cleanAddress)

            repository.updateParcel(
                parcel.copy(
                    code39 = cleanCode,
                    parcelName = if (isRealAddress) cleanAddress else "Indirizzo non rilevato",
                    parcelType = nextType,
                    inTrunk = nextTrunk,
                    recipientName = cleanRecipient,
                    phoneNumber = cleanPhone,
                    details = cleanDetails
                )
            )

            if (overrideLat != null && overrideLng != null && isRealAddress) {
                repository.saveLearnedCoordinate(
                    address = cleanAddress,
                    latitude = overrideLat,
                    longitude = overrideLng,
                    recipientHint = cleanRecipient,
                    source = "MANUAL"
                )
                aiService.rememberManualCoordinates(getApplication(), cleanAddress, overrideLat, overrideLng)
            }

            val linkedStopId = parcel.stopId
            if (linkedStopId != null) {
                val linkedStop = repository.getStopById(linkedStopId)
                if (linkedStop != null) {
                    val stopParcels = repository.getStopsForRouteOnce(linkedStop.routeId)
                    if (stopParcels.any { it.id == linkedStopId }) {
                        val finalStopAddress = if (isRealAddress) cleanAddress else linkedStop.address
                        val addrChanged = isRealAddress && !linkedStop.address.equals(finalStopAddress, ignoreCase = true)
                        val hasOverrideCoords = overrideLat != null && overrideLng != null && isRealAddress
                        repository.updateStop(
                            linkedStop.copy(
                                address = finalStopAddress,
                                recipientName = cleanRecipient.ifBlank { linkedStop.recipientName.takeIf { parcel.recipientName.isBlank() }.orEmpty() },
                                phoneNumber = cleanPhone.ifBlank { linkedStop.phoneNumber.takeIf { parcel.phoneNumber.isBlank() }.orEmpty() },
                                notes = cleanDetails.ifBlank { linkedStop.notes.takeIf { parcel.details.isBlank() }.orEmpty() },
                                latitude = if (hasOverrideCoords) overrideLat else if (addrChanged) null else linkedStop.latitude,
                                longitude = if (hasOverrideCoords) overrideLng else if (addrChanged) null else linkedStop.longitude,
                                isAddressFound = if (hasOverrideCoords) true else if (addrChanged) false else linkedStop.isAddressFound,
                                mapsSourceTitle = if (hasOverrideCoords) "MANUAL_PIN" else if (addrChanged) "" else linkedStop.mapsSourceTitle,
                                needsAiRecheck = if (isRealAddress) false else linkedStop.needsAiRecheck
                            )
                        )
                        if (!hasOverrideCoords && isRealAddress && (addrChanged || !linkedStop.isAddressFound)) {
                            geocodeAndPinStopInBackground(linkedStop.id, finalStopAddress)
                        }
                        if (addrChanged || hasOverrideCoords) {
                            _needsReoptimizeAfterFix.value = true
                        }
                    }
                }
            }
            _actionState.value = AsyncActionState.Success("Dati scansione aggiornati per ${cleanCode.ifBlank { finalParcelLabel(cleanAddress, nextType) }}.")
        }
    }

    private fun finalParcelLabel(addr: String, type: String): String =
        addr.ifBlank { type.lowercase(Locale.ITALIAN) }

    fun optimizeCurrentRoute() {
        WayStoneCrashReporter.recordAction("Ottimizzazione giro")
        viewModelScope.launch {
            val route = currentRoute.value ?: return@launch
            val rawStops = repository.getStopsForRouteOnce(route.id)
            if (rawStops.isEmpty()) {
                _actionState.value = AsyncActionState.Error("Aggiungi almeno una fermata prima di ottimizzare.")
                return@launch
            }
            val icyRoads = repository.getActiveIcyRoadsOnce()
            val isOnline = preferences.value.isOnlineMode
            _actionState.value = AsyncActionState.Loading(
                if (isOnline) "Calcolo percorso stradale più veloce e breve (evitando strade bloccate)..."
                else "Ottimizzazione percorso stradale offline..."
            )
            try {
                // Prioritize learned/imported local coordinates before invoking geocoder/routing
                val enrichedStops = rawStops.map { s ->
                    if (s.mapsSourceTitle == "MANUAL_PIN" || AddressNormalizer.isPlaceholderAddress(s.address)) {
                        s
                    } else {
                        val learned = repository.findLearnedCoordinate(s.address, incrementUsage = false)
                        if (learned != null) {
                            val needsApply = !s.isAddressFound ||
                                s.latitude == null ||
                                s.longitude == null ||
                                kotlin.math.abs(s.latitude - learned.latitude) > 1e-5 ||
                                kotlin.math.abs(s.longitude - learned.longitude) > 1e-5
                            if (needsApply) {
                                repository.findLearnedCoordinate(s.address, incrementUsage = true)
                                s.copy(
                                    latitude = learned.latitude,
                                    longitude = learned.longitude,
                                    isAddressFound = true,
                                    mapsSourceTitle = "LEARNED"
                                )
                            } else s
                        } else s
                    }
                }
                val enrichedById = enrichedStops.associateBy { it.id }

                val result = aiService.optimizeRoute(
                    context = getApplication(),
                    startAddress = route.startAddress,
                    startLat = route.startLat,
                    startLng = route.startLng,
                    endAddress = route.endAddress,
                    endLat = route.endLat,
                    endLng = route.endLng,
                    stops = enrichedStops,
                    icyRoads = icyRoads,
                    isOnline = isOnline,
                    userLat = _userLocation.value?.latitude,
                    userLng = _userLocation.value?.longitude,
                    personalApiKey = effectivePersonalApiKey()
                )

                val byId = result.orderedStops.associateBy { it.stopId }
                val updatedStops = rawStops.map { orig ->
                    val base = enrichedById[orig.id] ?: orig
                    val out = byId[orig.id]
                    if (out != null) {
                        base.copy(
                            orderIndex = out.orderIndex,
                            latitude = out.latitude,
                            longitude = out.longitude,
                            isAddressFound = out.isAddressFound,
                            iceWarning = out.iceWarning,
                            address = out.normalizedAddress ?: base.address,
                            needsAiRecheck = base.needsAiRecheck || !out.isAddressFound
                        )
                    } else base
                }
                repository.updateStops(updatedStops)

                val sourcesArr = JSONArray()
                result.mapsSources.forEach { src ->
                    sourcesArr.put(
                        org.json.JSONObject().apply {
                            put("title", src.title)
                            put("uri", src.uri)
                            put("placeId", src.placeId)
                        }
                    )
                }

                repository.updateRoute(
                    route.copy(
                        startLat = result.startLat,
                        startLng = result.startLng,
                        endLat = result.endLat,
                        endLng = result.endLng,
                        estimatedDriveMinutes = result.estimatedDriveMinutes,
                        optimizationSummary = result.summary,
                        mapsSourcesJson = sourcesArr.toString(),
                        routePolylineJson = RoadRoutingEngine.encodeRoutePolyline(result.routePolyline),
                        lastOptimizedAt = System.currentTimeMillis()
                    )
                )
                _mapsSources.value = result.mapsSources
                _needsReoptimizeAfterFix.value = false

                val unfoundCount = updatedStops.count { !it.isAddressFound }
                _actionState.value = AsyncActionState.Success(
                    if (unfoundCount > 0) {
                        "${result.summary} ($unfoundCount fermate evidenziate in cima da piazzare sulla mappa)"
                    } else {
                        result.summary
                    }
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Route optimization timeout", e)
                _actionState.value = AsyncActionState.Error(
                    "Ottimizzazione scaduta per timeout. Puoi riprovare o passare in modalità Offline."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Route optimization failed", e)
                _actionState.value = AsyncActionState.Error(
                    e.localizedMessage ?: "Errore durante l'ottimizzazione del percorso."
                )
            }
        }
    }

    fun reoptimizeFromCurrentPosition() {
        WayStoneCrashReporter.recordAction("Ricalcolo percorso dalla posizione attuale")
        viewModelScope.launch {
            val route = currentRoute.value ?: return@launch
            val app = getApplication<Application>()
            val isOnline = preferences.value.isOnlineMode
            _actionState.value = AsyncActionState.Loading(
                "Ricalcolo percorso dalla posizione attuale..."
            )
            try {
                val hasLocPerm = ContextCompat.checkSelfPermission(
                    app,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
                    app,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                if (hasLocPerm) {
                    runCatching { DeviceHelpers.getCurrentCoordinates(app) }
                        .getOrNull()
                        ?.let { _userLocation.value = it }
                }

                when (
                    val outcome = RouteReoptimizer.optimizeOrReoptimize(
                        context = app,
                        repository = repository,
                        aiService = aiService,
                        route = route,
                        isOnline = isOnline,
                        personalApiKey = effectivePersonalApiKey(),
                        userLat = _userLocation.value?.latitude,
                        userLng = _userLocation.value?.longitude,
                        fromCurrentPosition = true,
                        activeStopFallback = _showDeliveryPopupForStop.value?.stop
                    )
                ) {
                    is RouteReoptimizeOutcome.NoStops -> {
                        _actionState.value = AsyncActionState.Error(outcome.reason)
                    }
                    is RouteReoptimizeOutcome.Success -> {
                        _mapsSources.value = outcome.result.mapsSources
                        _needsReoptimizeAfterFix.value = false
                        val nextTarget = outcome.nextTargetStop
                        if (_isNavigatingRoute.value && nextTarget != null) {
                            val currentStops = stopsWithParcels.value
                            val nextItem = currentStops.firstOrNull { it.stop.id == nextTarget.id }
                                ?: StopWithParcels(stop = nextTarget, parcels = emptyList())
                            _showDeliveryPopupForStop.value = nextItem
                            if (preferences.value.preferredNavEngine == "GOOGLE_MAPS") {
                                WayStoneOverlayCoordinator.startTandemNav(nextTarget.id)
                            }
                        }
                        val unfoundCount = outcome.updatedPendingStops.count { !it.isAddressFound }
                        _actionState.value = AsyncActionState.Success(
                            if (unfoundCount > 0) {
                                "Percorso ricalcolato da qui ($unfoundCount fermate senza indirizzo in cima)."
                            } else {
                                "Percorso ricalcolato dalla posizione attuale!"
                            }
                        )
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Mid-route reoptimization timeout", e)
                _actionState.value = AsyncActionState.Error(
                    "Ricalcolo scaduto per timeout. Riprova o passa in modalità Offline."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Mid-route reoptimization failed", e)
                _actionState.value = AsyncActionState.Error(
                    e.localizedMessage ?: "Errore durante il ricalcolo dalla posizione attuale."
                )
            }
        }
    }

    fun reenableStop(stopId: Long) {
        WayStoneCrashReporter.recordAction("Riattivazione fermata consegnata")
        viewModelScope.launch {
            val restored = repository.reenableStop(stopId) ?: return@launch
            _needsReoptimizeAfterFix.value = true
            if (_isNavigatingRoute.value && _showDeliveryPopupForStop.value == null) {
                val restoredItem = stopsWithParcels.value.firstOrNull { it.stop.id == restored.id }
                    ?: StopWithParcels(stop = restored, parcels = emptyList())
                _showDeliveryPopupForStop.value = restoredItem
                if (preferences.value.preferredNavEngine == "GOOGLE_MAPS") {
                    WayStoneOverlayCoordinator.startTandemNav(restored.id)
                }
            }
            _actionState.value = AsyncActionState.Success(
                "Fermata '${restored.address}' riattivata tra le consegne da fare."
            )
        }
    }

    fun toggleStopDelivered(stop: DeliveryStopEntity) {
        viewModelScope.launch {
            val nowDelivered = !stop.isDelivered
            repository.updateStop(
                stop.copy(
                    isDelivered = nowDelivered,
                    deliveredAt = if (nowDelivered) System.currentTimeMillis() else null
                )
            )
            if (nowDelivered && _isNavigatingRoute.value) {
                val nextPending = stopsWithParcels.value.firstOrNull {
                    it.stop.id != stop.id && !it.stop.isDelivered && it.stop.isAddressFound
                } ?: stopsWithParcels.value.firstOrNull {
                    it.stop.id != stop.id && !it.stop.isDelivered
                }
                _showDeliveryPopupForStop.value = nextPending
                if (nextPending != null) {
                    if (preferences.value.preferredNavEngine == "GOOGLE_MAPS") {
                        WayStoneOverlayCoordinator.startTandemNav(nextPending.stop.id)
                    }
                } else {
                    stopInAppNavigation()
                }
            }
        }
    }

    fun toggleParcelInTrunk(parcel: ScannedParcelEntity) {
        viewModelScope.launch {
            repository.updateParcel(parcel.copy(inTrunk = !parcel.inTrunk))
        }
    }

    fun updateParcelType(parcel: ScannedParcelEntity, newType: String) {
        val safeType = if (newType == "RACCOMANDATA") "RACCOMANDATA" else "PACCO"
        if (parcel.parcelType == safeType) return
        viewModelScope.launch {
            repository.updateParcel(
                parcel.copy(
                    parcelType = safeType,
                    inTrunk = if (safeType == "PACCO") parcel.inTrunk else false
                )
            )
        }
    }

    fun setStopParcelType(item: StopWithParcels, newType: String) {
        val safeType = if (newType == "RACCOMANDATA") "RACCOMANDATA" else "PACCO"
        viewModelScope.launch {
            if (item.parcels.isEmpty()) {
                repository.insertStandaloneParcel(
                    ScannedParcelEntity(
                        routeId = item.stop.routeId,
                        stopId = item.stop.id,
                        code39 = "",
                        parcelName = item.stop.address,
                        parcelType = safeType,
                        inTrunk = false,
                        recipientName = item.stop.recipientName,
                        phoneNumber = item.stop.phoneNumber,
                        details = item.stop.notes,
                        dayKey = WayStoneRepository.todayKey(),
                        scanImagePath = item.stop.scanImagePath
                    )
                )
            } else {
                item.parcels.forEach { parcel ->
                    if (parcel.parcelType != safeType) {
                        repository.updateParcel(
                            parcel.copy(
                                parcelType = safeType,
                                inTrunk = if (safeType == "PACCO") parcel.inTrunk else false
                            )
                        )
                    }
                }
            }
        }
    }

    fun toggleStopAiRecheckFlag(stop: DeliveryStopEntity) {
        viewModelScope.launch {
            repository.toggleStopAiRecheckFlag(stop)
        }
    }

    fun flagAllUnfoundStopsForAiRecheck() {
        viewModelScope.launch {
            val route = currentRoute.value ?: return@launch
            val flagged = repository.flagUnfoundStopsForAiRecheck(route.id)
            _actionState.value = if (flagged > 0) {
                AsyncActionState.Success("$flagged fermate non trovate flaggate per ricontrollo AI.")
            } else {
                AsyncActionState.Success("Nessuna fermata senza indirizzo da flaggare.")
            }
        }
    }

    fun clearAllAiRecheckFlags() {
        viewModelScope.launch {
            val route = currentRoute.value ?: return@launch
            repository.clearAllAiRecheckFlags(route.id)
        }
    }

    private fun requireAiRecheckPrereqs(): String? {
        val prefs = preferences.value
        if (!isUserSignedIn.value) {
            _showLoginRequiredDialog.value = true
            _actionState.value = AsyncActionState.Error(
                getApplication<Application>().getString(R.string.google_sign_in_message)
            )
            return null
        }
        if (!prefs.isOnlineMode) {
            _actionState.value = AsyncActionState.Error(
                "Attiva la modalità Online nel menu per usare il ricontrollo AI."
            )
            return null
        }
        val apiKey = effectivePersonalApiKey()
        if (apiKey.isBlank()) {
            _showPersonalKeyDialog.value = true
            _actionState.value = AsyncActionState.Error(
                "Configura la tua chiave Google AI Studio nel menu per avviare il ricontrollo AI."
            )
            return null
        }
        return apiKey
    }

    private suspend fun executeAiRecheckForStop(
        stop: DeliveryStopEntity,
        parcels: List<ScannedParcelEntity>,
        apiKey: String
    ): Boolean {
        val appContext = getApplication<Application>()
        val imagePath = stop.scanImagePath.ifBlank {
            parcels.firstOrNull { it.scanImagePath.isNotBlank() }?.scanImagePath.orEmpty()
        }
        val bitmap: Bitmap? = if (imagePath.isNotBlank()) {
            withContext(Dispatchers.IO) {
                ScanImageStorage.decodeBoundedBitmap(imagePath, maxDim = 1440)
            }
        } else null

        val primaryParcel = parcels.firstOrNull()
        val prevAddress = stop.address.takeUnless { AddressNormalizer.isPlaceholderAddress(it) }.orEmpty()
        val nearLat = stop.latitude ?: _userLocation.value?.latitude ?: currentRoute.value?.startLat
        val nearLng = stop.longitude ?: _userLocation.value?.longitude ?: currentRoute.value?.startLng

        val aiResult = try {
            aiService.recheckLabelOrAddressWithAi(
                bitmap = bitmap,
                previousAddress = prevAddress,
                previousRecipient = stop.recipientName.ifBlank { primaryParcel?.recipientName.orEmpty() },
                previousPhone = stop.phoneNumber.ifBlank { primaryParcel?.phoneNumber.orEmpty() },
                previousDetails = stop.notes.ifBlank { primaryParcel?.details.orEmpty() },
                previousCode39 = primaryParcel?.code39.orEmpty(),
                isUnlocatedOnMap = !stop.isAddressFound,
                nearLat = nearLat,
                nearLng = nearLng,
                personalApiKey = apiKey
            )
        } finally {
            if (bitmap != null && !bitmap.isRecycled) {
                bitmap.recycle()
            }
        }

        val extractedAddr = aiResult.address.trim()
        val candidateAddress = extractedAddr.takeIf {
            it.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(it)
        } ?: prevAddress
        val hasCandidateAddress = candidateAddress.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(candidateAddress)

        val learned = if (hasCandidateAddress) {
            repository.findLearnedCoordinate(candidateAddress)
        } else null

        val coords: Pair<Double, Double>? = when {
            learned != null -> learned.latitude to learned.longitude
            hasCandidateAddress -> runCatching {
                aiService.geocodeRoughCoordinates(
                    context = appContext,
                    address = candidateAddress,
                    isOnline = true,
                    nearLat = nearLat,
                    nearLng = nearLng,
                    personalApiKey = apiKey
                )
            }.getOrNull()
            else -> null
        }

        val resolvedLat = coords?.first
        val resolvedLng = coords?.second
        val isNowFound = resolvedLat != null && resolvedLng != null && hasCandidateAddress
        val addrChanged = hasCandidateAddress && !candidateAddress.equals(stop.address, ignoreCase = true)

        val finalAddress = if (hasCandidateAddress) candidateAddress else stop.address
        val finalRecipient = aiResult.recipientName.trim().ifBlank { stop.recipientName }
        val finalPhone = aiResult.phoneNumber.trim().ifBlank { stop.phoneNumber }
        val finalDetails = aiResult.details.trim().ifBlank { stop.notes }
        val finalSourceTitle = when {
            learned != null -> "LEARNED"
            isNowFound -> "AI_RECHECK"
            else -> stop.mapsSourceTitle
        }

        val updatedStop = stop.copy(
            address = finalAddress,
            recipientName = finalRecipient,
            phoneNumber = finalPhone,
            notes = finalDetails,
            latitude = resolvedLat ?: stop.latitude,
            longitude = resolvedLng ?: stop.longitude,
            isAddressFound = isNowFound || (stop.isAddressFound && !addrChanged),
            mapsSourceTitle = finalSourceTitle,
            needsAiRecheck = !(isNowFound || addrChanged)
        )
        repository.updateStop(updatedStop)

        parcels.forEach { parcel ->
            val updatedCode = if ((parcel.code39.isBlank() || parcel.code39 == "0000000000000") &&
                aiResult.code39.isNotBlank() && aiResult.code39 != "0000000000000"
            ) {
                aiResult.code39
            } else parcel.code39
            val updatedType = if (parcel.parcelType == "PACCO" && aiResult.parcelType == "RACCOMANDATA") {
                "RACCOMANDATA"
            } else parcel.parcelType
            repository.updateParcel(
                parcel.copy(
                    code39 = updatedCode,
                    parcelName = if (hasCandidateAddress) finalAddress else parcel.parcelName,
                    parcelType = updatedType,
                    inTrunk = if (updatedType == "RACCOMANDATA") false else parcel.inTrunk,
                    recipientName = finalRecipient.ifBlank { parcel.recipientName },
                    phoneNumber = finalPhone.ifBlank { parcel.phoneNumber },
                    details = finalDetails.ifBlank { parcel.details }
                )
            )
        }

        if (isNowFound || addrChanged) {
            _needsReoptimizeAfterFix.value = true
        }
        return isNowFound
    }

    fun recheckFlaggedStopsWithAi() {
        val apiKey = requireAiRecheckPrereqs() ?: return
        val route = currentRoute.value ?: return
        val allStops = stopsWithParcels.value
        val flaggedItems = allStops.filter { it.stop.needsAiRecheck }
        if (flaggedItems.isEmpty()) {
            _actionState.value = AsyncActionState.Error("Nessuna fermata flaggata per il ricontrollo AI.")
            return
        }

        WayStoneCrashReporter.recordAction("Ricontrollo AI fermate flaggate (${flaggedItems.size})")
        aiRecheckJob?.cancel()
        aiRecheckJob = viewModelScope.launch {
            _isRecheckingAi.value = true
            val total = flaggedItems.size
            _aiRecheckProgress.value = BatchScanProgress(processed = 0, total = total, failed = 0)
            _actionState.value = AsyncActionState.Loading("Ricontrollo AI in corso (0/$total)...")

            var resolved = 0
            var unresolved = 0
            try {
                flaggedItems.forEachIndexed { idx, item ->
                    if (!isActive) return@forEachIndexed
                    val freshStop = repository.getStopById(item.stop.id) ?: item.stop
                    val ok = try {
                        executeAiRecheckForStop(freshStop, item.parcels, apiKey)
                    } catch (e: MissingPersonalAiKeyException) {
                        throw e
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val msg = e.localizedMessage.orEmpty()
                        if (msg.contains("Chiave Google AI Studio non valida", ignoreCase = true) ||
                            msg.contains("Richiesta AI rifiutata (401)", ignoreCase = true) ||
                            msg.contains("Richiesta AI rifiutata (403)", ignoreCase = true)
                        ) {
                            throw e
                        }
                        Log.w(TAG, "AI recheck failed for stop ${freshStop.id}", e)
                        false
                    }
                    if (ok) resolved++ else unresolved++
                    val done = idx + 1
                    _aiRecheckProgress.value = BatchScanProgress(processed = done, total = total, failed = unresolved)
                    _actionState.value = AsyncActionState.Loading("Ricontrollo AI: $done/$total...")
                }

                // Refresh route stops count summary cleanly
                val currentStops = repository.getStopsForRouteOnce(route.id)
                val remainingUnfound = currentStops.count { !it.isAddressFound }
                _actionState.value = when {
                    resolved > 0 && unresolved == 0 ->
                        AsyncActionState.Success("Ricontrollo AI completato: $resolved fermate localizzate! Tocca 'Ottimizza'.")
                    resolved > 0 ->
                        AsyncActionState.Success("Ricontrollo AI: $resolved fermate risolte, $unresolved ancora da verificare ($remainingUnfound non trovate).")
                    else ->
                        AsyncActionState.Error("Ricontrollo AI completato: nessun nuovo indirizzo trovato su mappa ($unresolved fermate).")
                }
            } catch (e: MissingPersonalAiKeyException) {
                _showPersonalKeyDialog.value = true
                _actionState.value = AsyncActionState.Error(e.message ?: "Chiave Google AI Studio mancante.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionState.value = AsyncActionState.Error(
                    e.localizedMessage ?: "Errore durante il ricontrollo AI delle fermate."
                )
            } finally {
                if (aiRecheckJob === coroutineContext[Job]) {
                    _isRecheckingAi.value = false
                    _aiRecheckProgress.value = null
                }
            }
        }
    }

    fun recheckSingleStopWithAi(stop: DeliveryStopEntity, parcels: List<ScannedParcelEntity>) {
        val apiKey = requireAiRecheckPrereqs() ?: return
        WayStoneCrashReporter.recordAction("Ricontrollo AI singola fermata")
        aiRecheckJob?.cancel()
        aiRecheckJob = viewModelScope.launch {
            _isRecheckingAi.value = true
            _actionState.value = AsyncActionState.Loading("2° tentativo AI in corso per '${stop.address}'...")
            try {
                val freshStop = repository.getStopById(stop.id) ?: stop
                val ok = executeAiRecheckForStop(freshStop, parcels, apiKey)
                _actionState.value = if (ok) {
                    AsyncActionState.Success("2° tentativo AI riuscito: indirizzo aggiornato e localizzato!")
                } else {
                    AsyncActionState.Success("2° tentativo AI completato: verifica o posiziona su mappa se manca il civico.")
                }
            } catch (e: MissingPersonalAiKeyException) {
                _showPersonalKeyDialog.value = true
                _actionState.value = AsyncActionState.Error(e.message ?: "Chiave Google AI Studio mancante.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionState.value = AsyncActionState.Error(
                    e.localizedMessage ?: "Errore durante il 2° tentativo AI."
                )
            } finally {
                if (aiRecheckJob === coroutineContext[Job]) {
                    _isRecheckingAi.value = false
                }
            }
        }
    }

    fun retryScannerDraftWithAi() {
        val apiKey = requireAiRecheckPrereqs() ?: return
        val draft = _scannerDraft.value
        if (draft.scanImagePath.isBlank() && draft.addressName.isBlank()) {
            _actionState.value = AsyncActionState.Error("Scatta una foto o inserisci almeno un indirizzo prima del 2° tentativo AI.")
            return
        }
        WayStoneCrashReporter.recordAction("2° tentativo AI in Editor CODE39")
        aiRecheckJob?.cancel()
        aiRecheckJob = viewModelScope.launch {
            _isRecheckingAi.value = true
            _actionState.value = AsyncActionState.Loading("2° tentativo AI su etichetta...")
            var bitmap: Bitmap? = null
            try {
                bitmap = if (draft.scanImagePath.isNotBlank()) {
                    withContext(Dispatchers.IO) {
                        ScanImageStorage.decodeBoundedBitmap(draft.scanImagePath, maxDim = 1440)
                    }
                } else null
                val nearLat = draft.manualLat ?: _userLocation.value?.latitude ?: currentRoute.value?.startLat
                val nearLng = draft.manualLng ?: _userLocation.value?.longitude ?: currentRoute.value?.startLng
                val aiRes = aiService.recheckLabelOrAddressWithAi(
                    bitmap = bitmap,
                    previousAddress = draft.addressName,
                    previousRecipient = draft.recipientName,
                    previousPhone = draft.phoneNumber,
                    previousDetails = draft.details,
                    previousCode39 = draft.code39,
                    isUnlocatedOnMap = draft.manualLat == null || draft.addressName.isBlank(),
                    nearLat = nearLat,
                    nearLng = nearLng,
                    personalApiKey = apiKey
                )

                val newAddress = aiRes.address.trim().takeIf {
                    it.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(it)
                } ?: draft.addressName
                val hasValidAddress = newAddress.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(newAddress)
                val coords = if (hasValidAddress) {
                    repository.findLearnedCoordinate(newAddress)?.let { it.latitude to it.longitude }
                        ?: runCatching {
                            aiService.geocodeRoughCoordinates(
                                context = getApplication(),
                                address = newAddress,
                                isOnline = true,
                                nearLat = nearLat,
                                nearLng = nearLng,
                                personalApiKey = apiKey
                            )
                        }.getOrNull()
                } else null

                val updatedCode = aiRes.code39.takeIf { it.isNotBlank() && it != "0000000000000" } ?: draft.code39
                val updatedDraft = draft.copy(
                    code39 = updatedCode,
                    addressName = newAddress,
                    parcelType = if (draft.parcelType == "PACCO" && aiRes.parcelType == "RACCOMANDATA") "RACCOMANDATA" else draft.parcelType,
                    inTrunk = if (aiRes.parcelType == "RACCOMANDATA") false else draft.inTrunk,
                    recipientName = aiRes.recipientName.trim().ifBlank { draft.recipientName },
                    phoneNumber = aiRes.phoneNumber.trim().ifBlank { draft.phoneNumber },
                    details = aiRes.details.trim().ifBlank { draft.details },
                    ambiguousChars = if (aiRes.ambiguousChars.isNotEmpty()) aiRes.ambiguousChars else draft.ambiguousChars,
                    manualLat = coords?.first ?: draft.manualLat,
                    manualLng = coords?.second ?: draft.manualLng
                )
                _scannerDraft.value = updatedDraft
                _activeScanResult.value = aiRes
                syncSavedDraftToDatabase(updatedDraft)
                _actionState.value = when {
                    hasValidAddress && coords != null ->
                        AsyncActionState.Success("2° tentativo AI riuscito: '$newAddress' trovato e localizzato!")
                    hasValidAddress ->
                        AsyncActionState.Success("2° tentativo AI ha estratto '$newAddress'. Verifica se necessario.")
                    else ->
                        AsyncActionState.Error("Il 2° tentativo AI non ha trovato un indirizzo valido nell'etichetta.")
                }
            } catch (e: MissingPersonalAiKeyException) {
                _showPersonalKeyDialog.value = true
                _actionState.value = AsyncActionState.Error(e.message ?: "Chiave Google AI Studio mancante.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionState.value = AsyncActionState.Error(
                    e.localizedMessage ?: "Errore durante il 2° tentativo AI."
                )
            } finally {
                if (bitmap != null && !bitmap.isRecycled) bitmap.recycle()
                if (aiRecheckJob === coroutineContext[Job]) {
                    _isRecheckingAi.value = false
                }
            }
        }
    }

    fun retryParcelWithAi(parcel: ScannedParcelEntity) {
        val apiKey = requireAiRecheckPrereqs() ?: return
        WayStoneCrashReporter.recordAction("2° tentativo AI su codice salvato")
        aiRecheckJob?.cancel()
        aiRecheckJob = viewModelScope.launch {
            _isRecheckingAi.value = true
            _actionState.value = AsyncActionState.Loading("2° tentativo AI su etichetta salvata...")
            var bitmap: Bitmap? = null
            try {
                val freshParcel = repository.getParcelById(parcel.id) ?: parcel
                bitmap = if (freshParcel.scanImagePath.isNotBlank()) {
                    withContext(Dispatchers.IO) {
                        ScanImageStorage.decodeBoundedBitmap(freshParcel.scanImagePath, maxDim = 1440)
                    }
                } else null
                val nearLat = _userLocation.value?.latitude ?: currentRoute.value?.startLat
                val nearLng = _userLocation.value?.longitude ?: currentRoute.value?.startLng
                val prevAddr = freshParcel.parcelName.takeUnless { AddressNormalizer.isPlaceholderAddress(it) }.orEmpty()
                val aiRes = aiService.recheckLabelOrAddressWithAi(
                    bitmap = bitmap,
                    previousAddress = prevAddr,
                    previousRecipient = freshParcel.recipientName,
                    previousPhone = freshParcel.phoneNumber,
                    previousDetails = freshParcel.details,
                    previousCode39 = freshParcel.code39,
                    isUnlocatedOnMap = prevAddr.isBlank(),
                    nearLat = nearLat,
                    nearLng = nearLng,
                    personalApiKey = apiKey
                )
                val newAddress = aiRes.address.trim().takeIf {
                    it.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(it)
                } ?: prevAddr
                val hasValidAddress = newAddress.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(newAddress)
                val coords = if (hasValidAddress) {
                    repository.findLearnedCoordinate(newAddress)?.let { it.latitude to it.longitude }
                        ?: runCatching {
                            aiService.geocodeRoughCoordinates(
                                context = getApplication(),
                                address = newAddress,
                                isOnline = true,
                                nearLat = nearLat,
                                nearLng = nearLng,
                                personalApiKey = apiKey
                            )
                        }.getOrNull()
                } else null

                val updatedCode = aiRes.code39.takeIf { it.isNotBlank() && it != "0000000000000" } ?: freshParcel.code39
                val updatedRecipient = aiRes.recipientName.trim().ifBlank { freshParcel.recipientName }
                val updatedPhone = aiRes.phoneNumber.trim().ifBlank { freshParcel.phoneNumber }
                val updatedDetails = aiRes.details.trim().ifBlank { freshParcel.details }
                val updatedType = if (freshParcel.parcelType == "PACCO" && aiRes.parcelType == "RACCOMANDATA") {
                    "RACCOMANDATA"
                } else freshParcel.parcelType

                repository.updateParcel(
                    freshParcel.copy(
                        code39 = updatedCode,
                        parcelName = if (hasValidAddress) newAddress else freshParcel.parcelName,
                        parcelType = updatedType,
                        inTrunk = if (updatedType == "RACCOMANDATA") false else freshParcel.inTrunk,
                        recipientName = updatedRecipient,
                        phoneNumber = updatedPhone,
                        details = updatedDetails
                    )
                )

                val stopId = freshParcel.stopId
                if (stopId != null) {
                    val linkedStop = repository.getStopById(stopId)
                    if (linkedStop != null) {
                        val hasCoords = coords != null && hasValidAddress
                        repository.updateStop(
                            linkedStop.copy(
                                address = if (hasValidAddress) newAddress else linkedStop.address,
                                recipientName = updatedRecipient.ifBlank { linkedStop.recipientName },
                                phoneNumber = updatedPhone.ifBlank { linkedStop.phoneNumber },
                                notes = updatedDetails.ifBlank { linkedStop.notes },
                                latitude = coords?.first ?: linkedStop.latitude,
                                longitude = coords?.second ?: linkedStop.longitude,
                                isAddressFound = hasCoords || linkedStop.isAddressFound,
                                needsAiRecheck = !hasCoords
                            )
                        )
                        if (hasCoords) _needsReoptimizeAfterFix.value = true
                    }
                }

                _actionState.value = when {
                    hasValidAddress && coords != null ->
                        AsyncActionState.Success("2° tentativo AI riuscito: '$newAddress' aggiornato e localizzato.")
                    hasValidAddress ->
                        AsyncActionState.Success("2° tentativo AI ha estratto '$newAddress'.")
                    else ->
                        AsyncActionState.Error("2° tentativo AI completato, ma nessun indirizzo valido rilevato.")
                }
            } catch (e: MissingPersonalAiKeyException) {
                _showPersonalKeyDialog.value = true
                _actionState.value = AsyncActionState.Error(e.message ?: "Chiave Google AI Studio mancante.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionState.value = AsyncActionState.Error(
                    e.localizedMessage ?: "Errore durante il 2° tentativo AI."
                )
            } finally {
                if (bitmap != null && !bitmap.isRecycled) bitmap.recycle()
                if (aiRecheckJob === coroutineContext[Job]) {
                    _isRecheckingAi.value = false
                }
            }
        }
    }

    fun deleteStop(stop: DeliveryStopEntity) {
        viewModelScope.launch {
            val wasActivePopup = _showDeliveryPopupForStop.value?.stop?.id == stop.id
            if (wasActivePopup) {
                _arrivedAtStopId.value = null
            }
            repository.deleteStop(stop)
            if (wasActivePopup && _isNavigatingRoute.value) {
                val nextPending = stopsWithParcels.value
                    .firstOrNull { it.stop.id != stop.id && !it.stop.isDelivered }
                _showDeliveryPopupForStop.value = nextPending
                if (nextPending != null) {
                    if (preferences.value.preferredNavEngine == "GOOGLE_MAPS") {
                        WayStoneOverlayCoordinator.startTandemNav(nextPending.stop.id)
                    }
                } else {
                    stopInAppNavigation()
                }
            }
        }
    }

    // --- Active Navigation & Tandem Google Maps Widget ---

    fun startInAppNavigation(announce: Boolean = true) {
        val stops = stopsWithParcels.value
        val firstPending = stops.firstOrNull { !it.stop.isDelivered }
        if (firstPending == null) {
            _actionState.value = AsyncActionState.Error("Tutte le fermate sono già state consegnate o la lista è vuota.")
            return
        }
        _isNavigatingRoute.value = true
        _showDeliveryPopupForStop.value = firstPending
        launchStopTarget(
            target = firstPending,
            announceInApp = announce && preferences.value.preferredNavEngine != "GOOGLE_MAPS"
        )
    }

    fun stopInAppNavigation() {
        _isNavigatingRoute.value = false
        _showDeliveryPopupForStop.value = null
        _arrivedAtStopId.value = null
        arrivedChimeStopIds.clear()
        voiceHelper.stopListening()
        WayStoneOverlayCoordinator.stopTandemNav()
    }

    fun selectActiveStop(item: StopWithParcels) {
        if (item.stop.isDelivered) return
        _isNavigatingRoute.value = true
        _showDeliveryPopupForStop.value = item
        launchStopTarget(target = item, announceInApp = false)
    }

    fun confirmActiveStopDelivery() {
        val active = _showDeliveryPopupForStop.value
            ?: stopsWithParcels.value.firstOrNull { !it.stop.isDelivered }
            ?: return
        viewModelScope.launch {
            repository.updateStop(
                active.stop.copy(
                    isDelivered = true,
                    deliveredAt = System.currentTimeMillis()
                )
            )
            _arrivedAtStopId.value = null
            val remaining = stopsWithParcels.value.filter { it.stop.id != active.stop.id && !it.stop.isDelivered }
            val next = remaining.firstOrNull()
            _showDeliveryPopupForStop.value = next
            if (next != null) {
                launchStopTarget(target = next, announceInApp = false)
                if (preferences.value.preferredNavEngine != "GOOGLE_MAPS" || voiceHelper.isSessionActive.value) {
                    voiceHelper.speak(
                        "Consegna effettuata. Prossima fermata: ${next.stop.address}. " +
                            "${next.pacchiCount} pacchi, ${next.raccomandateCount} raccomandate."
                    )
                }
            } else {
                _destinationReachedEvent.tryEmit(active)
                voiceHelper.speak("Ultima consegna completata! Giro terminato.")
                stopInAppNavigation()
            }
        }
    }

    fun advanceToNextStop() {
        val current = _showDeliveryPopupForStop.value
        val pending = stopsWithParcels.value.filter { !it.stop.isDelivered }
        if (pending.isEmpty()) {
            voiceHelper.speak("Non ci sono altre fermate da consegnare.")
            return
        }
        val currentIdx = pending.indexOfFirst { it.stop.id == current?.stop?.id }
        val next = pending[(currentIdx + 1) % pending.size]
        _isNavigatingRoute.value = true
        _showDeliveryPopupForStop.value = next
        launchStopTarget(
            target = next,
            announceInApp = preferences.value.preferredNavEngine != "GOOGLE_MAPS" || voiceHelper.isSessionActive.value
        )
    }

    fun goToPreviousStop() {
        val current = _showDeliveryPopupForStop.value
        val pending = stopsWithParcels.value.filter { !it.stop.isDelivered }
        if (pending.isEmpty()) {
            voiceHelper.speak("Non ci sono altre fermate da consegnare.")
            return
        }
        val currentIdx = pending.indexOfFirst { it.stop.id == current?.stop?.id }.let {
            if (it < 0) 0 else it
        }
        val prev = pending[(currentIdx - 1 + pending.size) % pending.size]
        _isNavigatingRoute.value = true
        _showDeliveryPopupForStop.value = prev
        launchStopTarget(
            target = prev,
            announceInApp = preferences.value.preferredNavEngine != "GOOGLE_MAPS" || voiceHelper.isSessionActive.value
        )
    }

    fun setVoiceCommandsListening(enabled: Boolean) {
        val app = getApplication<Application>()
        if (enabled) {
            val hasAudio = ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasAudio) {
                _actionState.value = AsyncActionState.Error(
                    "Permesso microfono necessario per attivare i comandi vocali."
                )
                WayStoneOverlayCoordinator.setVoiceListening(false)
                return
            }
            if (!voiceHelper.isSessionActive.value) {
                voiceHelper.startListening(continuous = true)
            }
        } else {
            if (voiceHelper.isSessionActive.value || voiceHelper.isListening.value) {
                voiceHelper.stopListening()
            }
        }
    }

    private fun launchStopTarget(target: StopWithParcels, announceInApp: Boolean) {
        val prefs = preferences.value
        val app = getApplication<Application>()
        if (prefs.preferredNavEngine == "GOOGLE_MAPS") {
            WayStoneOverlayCoordinator.startTandemNav(target.stop.id)
            DeviceHelpers.openInGoogleMaps(
                context = app,
                latitude = target.stop.latitude,
                longitude = target.stop.longitude,
                address = target.stop.address,
                navigationMode = true
            )
        }
        if (announceInApp) {
            announceStop(target)
        }
    }

    private fun announceStop(item: StopWithParcels) {
        val trunkNote = if (item.trunkCount > 0) " Attenzione: ${item.trunkCount} nel baule." else ""
        voiceHelper.speak(
            "Fermata: ${item.stop.address}. ${item.pacchiCount} pacchi, ${item.raccomandateCount} raccomandate.$trunkNote"
        )
    }

    private fun handleVoiceCommand(cmd: VoiceCommand) {
        when (cmd) {
            VoiceCommand.MarkDelivered -> confirmActiveStopDelivery()
            VoiceCommand.NextStop -> advanceToNextStop()
            VoiceCommand.PreviousStop -> goToPreviousStop()
            VoiceCommand.CheckTrunk -> {
                val active = _showDeliveryPopupForStop.value ?: stopsWithParcels.value.firstOrNull { !it.stop.isDelivered }
                if (active != null) {
                    val trunkParcels = active.parcels.filter { it.inTrunk }
                    if (trunkParcels.isEmpty()) {
                        voiceHelper.speak("Nessun pacco segnalato nel baule per questa fermata.")
                    } else {
                        voiceHelper.speak("Nel baule hai ${trunkParcels.size} pacchi per ${active.stop.address}.")
                    }
                }
            }
            VoiceCommand.RepeatStop -> {
                val active = _showDeliveryPopupForStop.value ?: stopsWithParcels.value.firstOrNull { !it.stop.isDelivered }
                if (active != null) announceStop(active)
            }
            VoiceCommand.OpenMaps -> {
                val active = _showDeliveryPopupForStop.value ?: stopsWithParcels.value.firstOrNull { !it.stop.isDelivered }
                if (active != null) {
                    selectActiveStop(active)
                }
            }
            VoiceCommand.PauseVoice -> {
                voiceHelper.speak("Assistente vocale in pausa.")
            }
        }
    }

    // --- Label Scanning & CODE39 Reconstruction ---

    fun setScannerEditorOpen(open: Boolean) {
        _scannerDraft.value = _scannerDraft.value.copy(isEditorOpen = open)
    }

    fun discardCurrentScannerDraft() {
        draftSyncJob?.cancel()
        val keepAddToRoute = _scannerDraft.value.addToActiveRoute
        _activeScanResult.value = null
        _scannerDraft.value = ScannerDraftState(addToActiveRoute = keepAddToRoute)
    }

    fun addPendingCameraCapture(bitmap: Bitmap) {
        if (bitmap.isRecycled) return
        _pendingCameraCaptures.value = _pendingCameraCaptures.value.filter { !it.isRecycled } + bitmap
    }

    fun removePendingCameraCaptureAt(index: Int) {
        val current = _pendingCameraCaptures.value
        val target = current.getOrNull(index) ?: return
        _pendingCameraCaptures.value = current.filterIndexed { i, _ -> i != index && !current[i].isRecycled }
        if (!target.isRecycled) {
            target.recycle()
        }
    }

    fun setPendingCameraAddToRoute(addToRoute: Boolean) {
        _pendingCameraAddToRoute.value = addToRoute
    }

    fun recordLiveScannedCodes(codes: List<String>) {
        if (codes.isEmpty()) return
        val normalized = codes.mapNotNull { raw ->
            Code39Encoder.sanitizeCode39(raw)
                .take(20)
                .takeIf { it.length >= 4 && it != "0000000000000" }
        }.distinct()
        if (normalized.isEmpty()) return
        val existing = _pendingLiveScannedCodes.value
        val additions = normalized.filter { it !in existing }
        if (additions.isNotEmpty()) {
            _pendingLiveScannedCodes.value = (existing + additions).takeLast(40)
        }
    }

    fun removePendingLiveScannedCode(code: String) {
        val clean = Code39Encoder.sanitizeCode39(code).take(20)
        _pendingLiveScannedCodes.value = _pendingLiveScannedCodes.value.filterNot {
            it.equals(clean, ignoreCase = true) || it.equals(code, ignoreCase = true)
        }
    }

    fun applyLiveScannedCodeToDraft(code: String) {
        val clean = Code39Encoder.sanitizeCode39(code).take(20)
        if (clean.isBlank()) return
        val current = _scannerDraft.value
        val baseDraft = if (current.savedParcelId != null) {
            ScannerDraftState(addToActiveRoute = current.addToActiveRoute)
        } else {
            current
        }
        _scannerDraft.value = baseDraft.copy(
            isEditorOpen = true,
            code39 = clean
        )
        removePendingLiveScannedCode(clean)
    }

    fun consumePendingCameraCaptures(): Pair<List<Bitmap>, Boolean> {
        val captures = _pendingCameraCaptures.value.filter { !it.isRecycled }
        val addToRoute = _pendingCameraAddToRoute.value
        _pendingCameraCaptures.value = emptyList()
        return captures to addToRoute
    }

    fun movePendingCameraCaptureToCropQueue(bitmap: Bitmap? = null) {
        val all = _pendingCameraCaptures.value.filter { !it.isRecycled }
        val chosen = if (bitmap != null && !bitmap.isRecycled) {
            listOf(bitmap)
        } else {
            all
        }
        _pendingCameraCaptures.value = emptyList()
        if (chosen.isNotEmpty()) {
            _pendingCropBitmaps.value = chosen
        }
    }

    fun clearPendingCameraSession(recycleBitmaps: Boolean = true) {
        val toRecycle = _pendingCameraCaptures.value
        _pendingCameraCaptures.value = emptyList()
        _pendingLiveScannedCodes.value = emptyList()
        if (recycleBitmaps) {
            toRecycle.forEach { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }

    fun addPendingGalleryUris(uris: List<Uri>, maxItems: Int = 200): Boolean {
        if (uris.isEmpty()) return false
        val combined = (_pendingGalleryUris.value + uris).distinct()
        val capped = combined.take(maxItems)
        _pendingGalleryUris.value = capped
        return combined.size > maxItems
    }

    fun setPendingGalleryCropSpec(index: Int, spec: BatchCropSpec) {
        _pendingGalleryCropSpecs.value = _pendingGalleryCropSpecs.value + (index to spec)
    }

    fun setPendingGalleryAddToRoute(addToRoute: Boolean) {
        _pendingGalleryAddToRoute.value = addToRoute
    }

    fun consumePendingGalleryBatch(): Triple<List<Uri>, Map<Int, BatchCropSpec>, Boolean> {
        val uris = _pendingGalleryUris.value
        val specs = _pendingGalleryCropSpecs.value
        val addToRoute = _pendingGalleryAddToRoute.value
        _pendingGalleryUris.value = emptyList()
        _pendingGalleryCropSpecs.value = emptyMap()
        return Triple(uris, specs, addToRoute)
    }

    fun clearPendingGalleryUris() {
        _pendingGalleryUris.value = emptyList()
        _pendingGalleryCropSpecs.value = emptyMap()
    }

    fun setPendingCropBitmaps(bitmaps: List<Bitmap>) {
        _pendingCropBitmaps.value = bitmaps.filter { !it.isRecycled }
    }

    fun consumePendingCropBitmaps(recycleRemaining: Boolean = false): List<Bitmap> {
        val list = _pendingCropBitmaps.value.filter { !it.isRecycled }
        _pendingCropBitmaps.value = emptyList()
        if (recycleRemaining) {
            list.forEach { if (!it.isRecycled) it.recycle() }
            return emptyList()
        }
        return list
    }

    fun clearPendingCropBitmaps(recycleBitmaps: Boolean = true) {
        val existing = _pendingCropBitmaps.value
        _pendingCropBitmaps.value = emptyList()
        if (recycleBitmaps) {
            existing.forEach { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }

    fun clearAllPendingScans() {
        clearPendingCameraSession(recycleBitmaps = true)
        clearPendingGalleryUris()
        clearPendingCropBitmaps(recycleBitmaps = true)
    }

    fun updateScannerDraft(transform: (ScannerDraftState) -> ScannerDraftState) {
        val updated = transform(_scannerDraft.value)
        _scannerDraft.value = updated
        if (updated.savedParcelId != null) {
            draftSyncJob?.cancel()
            draftSyncJob = viewModelScope.launch {
                delay(250L)
                syncSavedDraftToDatabase(updated)
            }
        }
    }

    fun flushScannerDraftToDatabase() {
        val current = _scannerDraft.value
        if (current.savedParcelId != null) {
            draftSyncJob?.cancel()
            viewModelScope.launch {
                syncSavedDraftToDatabase(current)
            }
        }
    }

    private fun geocodeAndPinStopInBackground(stopId: Long, address: String) {
        if (AddressNormalizer.isPlaceholderAddress(address)) return
        viewModelScope.launch {
            backgroundGeocodeSemaphore.withPermit {
                try {
                    val learned = repository.findLearnedCoordinate(address)
                    if (learned != null) {
                        val currentStop = repository.getStopById(stopId) ?: return@withPermit
                        if (currentStop.mapsSourceTitle != "MANUAL_PIN" &&
                            (currentStop.address.equals(address.trim(), ignoreCase = true) || currentStop.latitude == null)
                        ) {
                            repository.updateStop(
                                currentStop.copy(
                                    latitude = learned.latitude,
                                    longitude = learned.longitude,
                                    isAddressFound = true,
                                    mapsSourceTitle = "LEARNED",
                                    needsAiRecheck = false
                                )
                            )
                        }
                        return@withPermit
                    }

                    if (!preferences.value.isOnlineMode) return@withPermit
                    val loc = aiService.geocodeRoughCoordinates(
                        context = getApplication(),
                        address = address,
                        isOnline = true,
                        nearLat = _userLocation.value?.latitude,
                        nearLng = _userLocation.value?.longitude,
                        personalApiKey = effectivePersonalApiKey()
                    ) ?: return@withPermit
                    val currentStop = repository.getStopById(stopId) ?: return@withPermit
                    if (currentStop.mapsSourceTitle != "MANUAL_PIN" &&
                        (currentStop.address.equals(address.trim(), ignoreCase = true) || currentStop.latitude == null)
                    ) {
                        repository.updateStop(
                            currentStop.copy(
                                latitude = loc.first,
                                longitude = loc.second,
                                isAddressFound = true,
                                needsAiRecheck = false
                            )
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Background rough geocode failed for $address", e)
                }
            }
        }
    }

    private suspend fun syncSavedDraftToDatabase(draft: ScannerDraftState) {
        val id = draft.savedParcelId ?: return
        val existing = repository.getParcelById(id) ?: return
        val cleanCode = Code39Encoder.sanitizeCode39(draft.code39).ifBlank { "0000000000000" }
        val cleanAddress = draft.addressName.trim()
        val cleanRecipient = draft.recipientName.trim()
        val cleanPhone = draft.phoneNumber.trim()
        val cleanDetails = draft.details.trim()
        val normalizedType = if (draft.parcelType == "RACCOMANDATA") "RACCOMANDATA" else "PACCO"
        val normalizedTrunk = normalizedType == "PACCO" && draft.inTrunk
        val hasRealAddress = cleanAddress.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(cleanAddress)
        val hasManualCoords = draft.manualLat != null && draft.manualLng != null && hasRealAddress
        val cleanName = if (hasRealAddress) cleanAddress else "Indirizzo non rilevato"
        val encodedAmbiguous = LabelScanResult(
            code39 = cleanCode,
            ambiguousChars = draft.ambiguousChars,
            parcelType = normalizedType,
            address = cleanAddress,
            recipientName = cleanRecipient,
            phoneNumber = cleanPhone,
            details = cleanDetails
        ).encodeAmbiguous()

        var targetRouteId = existing.routeId
        var targetStopId = existing.stopId
        if (targetStopId != null) {
            val linkedStop = repository.getStopById(targetStopId)
            if (linkedStop != null) {
                val targetStopAddress = if (hasRealAddress) cleanAddress else linkedStop.address
                val addressChanged = hasRealAddress && !linkedStop.address.equals(targetStopAddress, ignoreCase = true)
                repository.updateStop(
                    linkedStop.copy(
                        address = targetStopAddress,
                        recipientName = cleanRecipient.ifBlank { linkedStop.recipientName.takeIf { existing.recipientName.isBlank() }.orEmpty() },
                        phoneNumber = cleanPhone.ifBlank { linkedStop.phoneNumber.takeIf { existing.phoneNumber.isBlank() }.orEmpty() },
                        notes = cleanDetails.ifBlank { linkedStop.notes.takeIf { existing.details.isBlank() }.orEmpty() },
                        latitude = if (hasManualCoords) draft.manualLat else if (addressChanged) null else linkedStop.latitude,
                        longitude = if (hasManualCoords) draft.manualLng else if (addressChanged) null else linkedStop.longitude,
                        isAddressFound = if (hasManualCoords) true else if (addressChanged) false else linkedStop.isAddressFound,
                        mapsSourceTitle = if (hasManualCoords) "MANUAL_PIN" else if (addressChanged) "" else linkedStop.mapsSourceTitle,
                        scanImagePath = linkedStop.scanImagePath.ifBlank { existing.scanImagePath },
                        needsAiRecheck = if (hasRealAddress) false else linkedStop.needsAiRecheck
                    )
                )
                if (!hasManualCoords && hasRealAddress && (addressChanged || !linkedStop.isAddressFound)) {
                    geocodeAndPinStopInBackground(linkedStop.id, targetStopAddress)
                }
            }
        } else if (draft.addToActiveRoute && hasRealAddress) {
            val route = currentRoute.value ?: repository.ensureInitialRoute()
            targetStopId = repository.addOrMergeStopWithParcel(
                routeId = route.id,
                address = cleanAddress,
                recipientName = cleanRecipient,
                phoneNumber = cleanPhone,
                code39 = "",
                parcelType = normalizedType,
                inTrunk = normalizedTrunk,
                details = cleanDetails,
                ambiguousPositions = encodedAmbiguous,
                latitude = if (hasManualCoords) draft.manualLat else null,
                longitude = if (hasManualCoords) draft.manualLng else null,
                mapsSourceTitle = if (hasManualCoords) "MANUAL_PIN" else "",
                scanImagePath = existing.scanImagePath
            )
            targetRouteId = route.id
            if (!hasManualCoords) {
                geocodeAndPinStopInBackground(targetStopId, cleanAddress)
            }
        }

        repository.updateParcel(
            existing.copy(
                routeId = targetRouteId,
                stopId = targetStopId,
                code39 = cleanCode,
                parcelName = cleanName,
                parcelType = normalizedType,
                inTrunk = normalizedTrunk,
                recipientName = cleanRecipient,
                phoneNumber = cleanPhone,
                details = cleanDetails,
                ambiguousPositions = encodedAmbiguous
            )
        )
        if (cleanCode != "0000000000000") {
            removePendingLiveScannedCode(cleanCode)
        }
    }

    private suspend fun persistFailedScanAttempt(
        savedImagePath: String,
        addToRoute: Boolean,
        reason: String
    ): Pair<Long?, Long?> {
        var targetRouteId: Long? = null
        var targetStopId: Long? = null
        if (addToRoute) {
            val route = currentRoute.value ?: repository.ensureInitialRoute()
            targetRouteId = route.id
            targetStopId = repository.addOrMergeStopWithParcel(
                routeId = route.id,
                address = "",
                recipientName = "",
                phoneNumber = "",
                code39 = "",
                parcelType = "PACCO",
                inTrunk = false,
                details = reason,
                ambiguousPositions = "",
                scanImagePath = savedImagePath,
                needsAiRecheck = true
            )
        }
        val parcelId = repository.insertStandaloneParcel(
            ScannedParcelEntity(
                routeId = targetRouteId,
                stopId = targetStopId,
                code39 = "0000000000000",
                parcelName = "Indirizzo non rilevato",
                parcelType = "PACCO",
                inTrunk = false,
                recipientName = "",
                phoneNumber = "",
                details = reason,
                ambiguousPositions = "",
                dayKey = WayStoneRepository.todayKey(),
                scanImagePath = savedImagePath
            )
        )
        return targetStopId to parcelId
    }

    fun analyzeSingleCroppedBitmap(bitmap: Bitmap, forceCloudAi: Boolean? = null) {
        WayStoneCrashReporter.recordAction("Analisi singola etichetta")
        viewModelScope.launch {
            val prefs = preferences.value
            val useCloudAi = forceCloudAi ?: (isUserSignedIn.value && prefs.isOnlineMode && prefs.useAiScan)
            if (useCloudAi && !isUserSignedIn.value) {
                _showLoginRequiredDialog.value = true
                _actionState.value = AsyncActionState.Error(
                    getApplication<Application>().getString(R.string.google_sign_in_message)
                )
                return@launch
            }
            if (useCloudAi && !prefs.isOnlineMode) {
                _actionState.value = AsyncActionState.Error(
                    "Attiva la modalità Online nel menu per l'AI Gemini, oppure scegli OCR Locale."
                )
                return@launch
            }
            val apiKey = if (useCloudAi) effectivePersonalApiKey() else ""
            if (useCloudAi && apiKey.isBlank()) {
                _showPersonalKeyDialog.value = true
                _actionState.value = AsyncActionState.Error(
                    "Configura la tua chiave Google AI Studio nel menu (o seleziona OCR Locale)."
                )
                return@launch
            }
            val appContext = getApplication<Application>()
            val savedImagePath = withContext(Dispatchers.IO) {
                ScanImageStorage.saveScanBitmap(appContext, bitmap)
            }.orEmpty()
            _actionState.value = AsyncActionState.Loading(
                if (useCloudAi) "Analisi AI Gemini etichetta e ricostruzione CODE39..."
                else "Lettura OCR locale in corso..."
            )
            try {
                val result = aiService.analyzeLabelImage(bitmap, useCloudAi, apiKey)
                val cleanCode = Code39Encoder.sanitizeCode39(result.code39).ifBlank { "0000000000000" }
                val cleanAddress = result.address.trim()
                val hasRealAddress = cleanAddress.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(cleanAddress)
                val addToRoute = _scannerDraft.value.addToActiveRoute

                var targetRouteId: Long? = null
                var targetStopId: Long? = null
                if (addToRoute) {
                    val route = currentRoute.value ?: repository.ensureInitialRoute()
                    targetRouteId = route.id
                    targetStopId = repository.addOrMergeStopWithParcel(
                        routeId = route.id,
                        address = if (hasRealAddress) cleanAddress else "",
                        recipientName = result.recipientName,
                        phoneNumber = result.phoneNumber,
                        code39 = "",
                        parcelType = result.parcelType,
                        inTrunk = false,
                        details = result.details,
                        ambiguousPositions = result.encodeAmbiguous(),
                        scanImagePath = savedImagePath,
                        needsAiRecheck = !hasRealAddress
                    )
                    if (hasRealAddress) {
                        geocodeAndPinStopInBackground(targetStopId, cleanAddress)
                    }
                }

                val parcelLabel = if (hasRealAddress) cleanAddress else "Indirizzo non rilevato"

                val savedId = repository.insertStandaloneParcel(
                    ScannedParcelEntity(
                        routeId = targetRouteId,
                        stopId = targetStopId,
                        code39 = cleanCode,
                        parcelName = parcelLabel,
                        parcelType = result.parcelType,
                        inTrunk = false,
                        recipientName = result.recipientName.trim(),
                        phoneNumber = result.phoneNumber.trim(),
                        details = result.details.trim(),
                        ambiguousPositions = result.encodeAmbiguous(),
                        dayKey = WayStoneRepository.todayKey(),
                        scanImagePath = savedImagePath
                    )
                )
                if (cleanCode != "0000000000000") {
                    removePendingLiveScannedCode(cleanCode)
                }

                _activeScanResult.value = result
                _scannerDraft.value = ScannerDraftState(
                    savedParcelId = savedId,
                    isEditorOpen = true,
                    code39 = if (cleanCode == "0000000000000") "" else cleanCode,
                    addressName = if (hasRealAddress) cleanAddress else "",
                    parcelType = result.parcelType,
                    inTrunk = false,
                    recipientName = result.recipientName,
                    phoneNumber = result.phoneNumber,
                    details = result.details,
                    ambiguousChars = result.ambiguousChars,
                    addToActiveRoute = addToRoute,
                    scanImagePath = savedImagePath
                )
                _actionState.value = AsyncActionState.Success(
                    when {
                        targetStopId != null && hasRealAddress && result.code39.isNotBlank() ->
                            "Salvato nei Codici di oggi e aggiunto alla mappa del giro!"
                        targetStopId != null && !hasRealAddress ->
                            "Indirizzo non rilevato: foto salvata per la correzione manuale."
                        targetStopId != null ->
                            "Etichetta salvata e aggiunta alla mappa. Verifica il CODE39."
                        result.code39.isNotBlank() ->
                            "Codice salvato nei Codici di oggi! Verifica o aggiungi al giro."
                        else ->
                            "Etichetta salvata nei Codici di oggi. Completa o verifica i dati."
                    }
                )
            } catch (e: MissingPersonalAiKeyException) {
                if (savedImagePath.isNotBlank()) ScanImageStorage.deleteImageFile(appContext, savedImagePath)
                _showPersonalKeyDialog.value = true
                _actionState.value = AsyncActionState.Error(
                    e.message ?: "Configura la tua chiave Google AI Studio nel menu (o usa Offline)."
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Label scan timed out", e)
                val addToRoute = _scannerDraft.value.addToActiveRoute
                val (_, parcelId) = if (savedImagePath.isNotBlank()) {
                    persistFailedScanAttempt(savedImagePath, addToRoute, "Timeout analisi AI: verifica dalla foto")
                } else null to null
                _scannerDraft.value = ScannerDraftState(
                    savedParcelId = parcelId,
                    isEditorOpen = savedImagePath.isNotBlank(),
                    addToActiveRoute = addToRoute,
                    scanImagePath = savedImagePath
                )
                _actionState.value = AsyncActionState.Error("Timeout analisi AI: immagine salvata per correzione manuale.")
            } catch (e: CancellationException) {
                if (savedImagePath.isNotBlank()) ScanImageStorage.deleteImageFile(appContext, savedImagePath)
                throw e
            } catch (e: Exception) {
                val msg = e.localizedMessage.orEmpty()
                if (msg.contains("Chiave Google AI Studio non valida", ignoreCase = true) ||
                    msg.contains("Richiesta AI rifiutata (401)", ignoreCase = true) ||
                    msg.contains("Richiesta AI rifiutata (403)", ignoreCase = true)
                ) {
                    if (savedImagePath.isNotBlank()) ScanImageStorage.deleteImageFile(appContext, savedImagePath)
                    _actionState.value = AsyncActionState.Error(msg.ifBlank { "Errore autenticazione AI." })
                } else {
                    Log.e(TAG, "Label scan failed", e)
                    val addToRoute = _scannerDraft.value.addToActiveRoute
                    val (_, parcelId) = if (savedImagePath.isNotBlank()) {
                        persistFailedScanAttempt(savedImagePath, addToRoute, "Scansione non leggibile: verifica dalla foto")
                    } else null to null
                    _scannerDraft.value = ScannerDraftState(
                        savedParcelId = parcelId,
                        isEditorOpen = savedImagePath.isNotBlank(),
                        addToActiveRoute = addToRoute,
                        scanImagePath = savedImagePath
                    )
                    _actionState.value = AsyncActionState.Error(
                        if (savedImagePath.isNotBlank()) {
                            "Lettura non riuscita: foto allegata per inserimento manuale."
                        } else {
                            e.localizedMessage ?: "Errore analisi immagine."
                        }
                    )
                }
            }
        }
    }

    fun cancelBatchScan() {
        batchScanJob?.cancel()
        batchScanJob = null
        val progress = _batchProgress.value
        _batchQueueCount.value = 0
        _batchProgress.value = null
        if (progress != null && progress.processed > 0) {
            _actionState.value = AsyncActionState.Success(
                "Scansione interrotta: ${progress.processed} etichette già salvate nei Codici di oggi."
            )
        } else {
            _actionState.value = AsyncActionState.Idle
        }
    }

    fun processBatchUris(
        uris: List<Uri>,
        cropSpecs: Map<Int, BatchCropSpec>,
        addDirectlyToRoute: Boolean,
        forceCloudAi: Boolean? = null
    ) {
        val boundedUris = uris.take(200)
        if (boundedUris.isEmpty()) return
        WayStoneCrashReporter.recordAction("Scansione batch galleria (${boundedUris.size} foto)")
        batchScanJob?.cancel()
        batchScanJob = viewModelScope.launch {
            val prefs = preferences.value
            val useCloudAi = forceCloudAi ?: (isUserSignedIn.value && prefs.isOnlineMode && prefs.useAiScan)
            if (useCloudAi && !isUserSignedIn.value) {
                _batchQueueCount.value = 0
                _batchProgress.value = null
                _showLoginRequiredDialog.value = true
                _actionState.value = AsyncActionState.Error(
                    getApplication<Application>().getString(R.string.google_sign_in_message)
                )
                return@launch
            }
            if (useCloudAi && !prefs.isOnlineMode) {
                _batchQueueCount.value = 0
                _batchProgress.value = null
                _actionState.value = AsyncActionState.Error(
                    "Attiva la modalità Online nel menu per l'AI Gemini, oppure scegli OCR Locale."
                )
                return@launch
            }
            val apiKey = if (useCloudAi) effectivePersonalApiKey() else ""
            if (useCloudAi && apiKey.isBlank()) {
                _batchQueueCount.value = 0
                _batchProgress.value = null
                _showPersonalKeyDialog.value = true
                _actionState.value = AsyncActionState.Error(
                    "Configura la tua chiave Google AI Studio nel menu (o seleziona OCR Locale)."
                )
                return@launch
            }

            val route = currentRoute.value ?: repository.ensureInitialRoute()
            val total = boundedUris.size
            _batchQueueCount.value = total
            _batchProgress.value = BatchScanProgress(processed = 0, total = total, failed = 0)
            _actionState.value = AsyncActionState.Loading("Scansione multipla in corso (0/$total)...")

            var processed = 0
            var failed = 0
            var firstPhoneSuggestion: PendingContactSuggestion? = null
            var lastResult: LabelScanResult? = null
            var lastSavedId: Long? = null
            var lastImagePath = ""
            val appContext = getApplication<Application>()

            try {
                boundedUris.forEachIndexed { index, uri ->
                    if (!isActive) return@forEachIndexed
                    var bmp: Bitmap? = null
                    var savedImagePath = ""
                    try {
                        bmp = withContext(Dispatchers.IO) {
                            decodeBoundedBitmapForBatch(appContext, uri, cropSpecs[index], maxDim = 1280)
                        }
                        if (bmp == null) {
                            failed++
                        } else {
                            savedImagePath = withContext(Dispatchers.IO) {
                                ScanImageStorage.saveScanBitmap(appContext, bmp)
                            }.orEmpty()
                            lastImagePath = savedImagePath

                            val res = aiService.analyzeLabelImage(bmp, useCloudAi, apiKey)
                            lastResult = res
                            val cleanAddress = res.address.trim()
                            val hasRealAddress = cleanAddress.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(cleanAddress)
                            val addressName = if (hasRealAddress) cleanAddress else "Indirizzo non rilevato"
                            val cleanCode = Code39Encoder.sanitizeCode39(res.code39).ifBlank { "0000000000000" }

                            if (addDirectlyToRoute) {
                                val stopId = repository.addOrMergeStopWithParcel(
                                    routeId = route.id,
                                    address = if (hasRealAddress) cleanAddress else "",
                                    recipientName = res.recipientName,
                                    phoneNumber = res.phoneNumber,
                                    code39 = "",
                                    parcelType = res.parcelType,
                                    inTrunk = false,
                                    details = res.details,
                                    ambiguousPositions = res.encodeAmbiguous(),
                                    latitude = null,
                                    longitude = null,
                                    scanImagePath = savedImagePath,
                                    needsAiRecheck = !hasRealAddress
                                )
                                if (hasRealAddress) {
                                    geocodeAndPinStopInBackground(stopId, cleanAddress)
                                }
                                lastSavedId = repository.insertStandaloneParcel(
                                    ScannedParcelEntity(
                                        routeId = route.id,
                                        stopId = stopId,
                                        code39 = cleanCode,
                                        parcelName = addressName,
                                        parcelType = res.parcelType,
                                        inTrunk = false,
                                        recipientName = res.recipientName.trim(),
                                        phoneNumber = res.phoneNumber.trim(),
                                        details = res.details.trim(),
                                        ambiguousPositions = res.encodeAmbiguous(),
                                        dayKey = WayStoneRepository.todayKey(),
                                        scanImagePath = savedImagePath
                                    )
                                )
                            } else {
                                lastSavedId = repository.insertStandaloneParcel(
                                    ScannedParcelEntity(
                                        routeId = null,
                                        code39 = cleanCode,
                                        parcelName = addressName,
                                        parcelType = res.parcelType,
                                        inTrunk = false,
                                        recipientName = res.recipientName.trim(),
                                        phoneNumber = res.phoneNumber.trim(),
                                        details = res.details.trim(),
                                        ambiguousPositions = res.encodeAmbiguous(),
                                        dayKey = WayStoneRepository.todayKey(),
                                        scanImagePath = savedImagePath
                                    )
                                )
                            }
                            if (cleanCode != "0000000000000") {
                                removePendingLiveScannedCode(cleanCode)
                            }

                            if (firstPhoneSuggestion == null && res.phoneNumber.isNotBlank()) {
                                firstPhoneSuggestion = PendingContactSuggestion(
                                    name = res.recipientName.ifBlank { if (hasRealAddress) cleanAddress else "Contatto da scansione" },
                                    phoneNumber = res.phoneNumber,
                                    address = cleanAddress,
                                    details = res.details
                                )
                            }
                            processed++
                        }
                    } catch (e: MissingPersonalAiKeyException) {
                        if (savedImagePath.isNotBlank()) ScanImageStorage.deleteImageFile(appContext, savedImagePath)
                        throw e
                    } catch (e: CancellationException) {
                        if (savedImagePath.isNotBlank()) ScanImageStorage.deleteImageFile(appContext, savedImagePath)
                        throw e
                    } catch (e: Exception) {
                        val msg = e.localizedMessage.orEmpty()
                        if (msg.contains("Chiave Google AI Studio non valida", ignoreCase = true) ||
                            msg.contains("Richiesta AI rifiutata (401)", ignoreCase = true) ||
                            msg.contains("Richiesta AI rifiutata (403)", ignoreCase = true)
                        ) {
                            if (savedImagePath.isNotBlank()) ScanImageStorage.deleteImageFile(appContext, savedImagePath)
                            throw e
                        }
                        Log.w(TAG, "Failed image #${index + 1} in batch scan; keeping snapshot for manual edit", e)
                        if (savedImagePath.isNotBlank()) {
                            val (_, failedParcelId) = persistFailedScanAttempt(
                                savedImagePath = savedImagePath,
                                addToRoute = addDirectlyToRoute,
                                reason = "Scansione non leggibile: verifica dalla foto"
                            )
                            lastSavedId = failedParcelId
                        }
                        failed++
                    } finally {
                        if (bmp != null && !bmp.isRecycled) {
                            bmp.recycle()
                        }
                    }

                    val doneCount = processed + failed
                    _batchQueueCount.value = (total - doneCount).coerceAtLeast(0)
                    _batchProgress.value = BatchScanProgress(processed = processed, total = total, failed = failed)
                    _actionState.value = AsyncActionState.Loading("Scansione multipla: $doneCount/$total...")
                }

                if (total == 1 && lastSavedId != null) {
                    _activeScanResult.value = lastResult
                    val singleAddress = lastResult?.address?.trim().orEmpty()
                    val singleHasRealAddress = singleAddress.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(singleAddress)
                    _scannerDraft.value = ScannerDraftState(
                        savedParcelId = lastSavedId,
                        isEditorOpen = true,
                        code39 = lastResult?.code39.orEmpty(),
                        addressName = if (singleHasRealAddress) singleAddress else "",
                        parcelType = lastResult?.parcelType ?: "PACCO",
                        inTrunk = false,
                        recipientName = lastResult?.recipientName.orEmpty(),
                        phoneNumber = lastResult?.phoneNumber.orEmpty(),
                        details = lastResult?.details.orEmpty(),
                        ambiguousChars = lastResult?.ambiguousChars.orEmpty(),
                        addToActiveRoute = addDirectlyToRoute,
                        scanImagePath = lastImagePath
                    )
                } else {
                    _activeScanResult.value = null
                }

                if (firstPhoneSuggestion != null) {
                    _pendingContactSuggestion.value = firstPhoneSuggestion
                }
                _actionState.value = if (failed > 0) {
                    AsyncActionState.Success("Scansione completata: $processed lette, $failed salvate con foto per correzione manuale.")
                } else {
                    AsyncActionState.Success("Scansione completata: $processed etichette salvate nei Codici di oggi.")
                }
            } catch (e: MissingPersonalAiKeyException) {
                _showPersonalKeyDialog.value = true
                _actionState.value = AsyncActionState.Error(
                    e.message ?: "Configura la tua chiave Google AI Studio nel menu (o usa Offline)."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Batch URI scan error", e)
                _actionState.value = AsyncActionState.Error(
                    e.localizedMessage ?: "Errore durante la scansione multipla."
                )
            } finally {
                if (batchScanJob === coroutineContext[Job]) {
                    _batchQueueCount.value = 0
                    _batchProgress.value = null
                }
            }
        }
    }

    private fun decodeBoundedBitmapForBatch(
        context: Context,
        uri: Uri,
        cropSpec: BatchCropSpec?,
        maxDim: Int
    ): Bitmap? {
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
                var sampleSize = 1
                val maxSide = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
                while (maxSide > 0 && maxSide / sampleSize > capDim * 2) {
                    sampleSize *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize.coerceAtLeast(1) }
                val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                }
                applyExifOrientationIfNeeded(context, uri, decoded)
            }
        }

        val raw = try {
            decodeWithCap(maxDim)
        } catch (_: OutOfMemoryError) {
            try {
                decodeWithCap((maxDim / 2).coerceAtLeast(480))
            } catch (_: Throwable) {
                null
            }
        } catch (_: Throwable) {
            null
        } ?: return null

        if (cropSpec == null) return raw
        val x = (cropSpec.xFrac * raw.width).toInt().coerceIn(0, (raw.width - 1).coerceAtLeast(0))
        val y = (cropSpec.yFrac * raw.height).toInt().coerceIn(0, (raw.height - 1).coerceAtLeast(0))
        val w = (cropSpec.wFrac * raw.width).toInt().coerceIn(1, (raw.width - x).coerceAtLeast(1))
        val h = (cropSpec.hFrac * raw.height).toInt().coerceIn(1, (raw.height - y).coerceAtLeast(1))
        return try {
            val cropped = Bitmap.createBitmap(raw, x, y, w, h)
            if (cropped !== raw && !raw.isRecycled) raw.recycle()
            cropped
        } catch (_: Throwable) {
            raw
        }
    }

    private fun applyExifOrientationIfNeeded(context: Context, uri: Uri, bitmap: Bitmap?): Bitmap? {
        if (bitmap == null || bitmap.isRecycled) return bitmap
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        return runCatching {
            val matrix = Matrix().apply { postRotate(degrees) }
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap && !bitmap.isRecycled) bitmap.recycle()
            rotated
        }.getOrElse { bitmap }
    }

    fun processBatchCaptures(
        bitmaps: List<Bitmap>,
        addDirectlyToRoute: Boolean,
        forceCloudAi: Boolean? = null
    ) {
        if (bitmaps.isEmpty()) return
        WayStoneCrashReporter.recordAction("Scansione batch fotocamera (${bitmaps.size} scatti)")
        batchScanJob?.cancel()
        batchScanJob = viewModelScope.launch {
            val prefs = preferences.value
            val useCloudAi = forceCloudAi ?: (isUserSignedIn.value && prefs.isOnlineMode && prefs.useAiScan)
            if (useCloudAi && !isUserSignedIn.value) {
                _batchQueueCount.value = 0
                _batchProgress.value = null
                _showLoginRequiredDialog.value = true
                _actionState.value = AsyncActionState.Error(
                    getApplication<Application>().getString(R.string.google_sign_in_message)
                )
                return@launch
            }
            if (useCloudAi && !prefs.isOnlineMode) {
                _batchQueueCount.value = 0
                _batchProgress.value = null
                _actionState.value = AsyncActionState.Error(
                    "Attiva la modalità Online nel menu per l'AI Gemini, oppure scegli OCR Locale."
                )
                return@launch
            }
            val apiKey = if (useCloudAi) effectivePersonalApiKey() else ""
            if (useCloudAi && apiKey.isBlank()) {
                _batchQueueCount.value = 0
                _batchProgress.value = null
                _showPersonalKeyDialog.value = true
                _actionState.value = AsyncActionState.Error(
                    "Configura la tua chiave Google AI Studio nel menu (o seleziona OCR Locale)."
                )
                return@launch
            }

            val route = currentRoute.value ?: repository.ensureInitialRoute()
            val total = bitmaps.size
            _batchQueueCount.value = total
            _batchProgress.value = BatchScanProgress(processed = 0, total = total, failed = 0)
            _actionState.value = AsyncActionState.Loading("Scansione multipla in corso (0/$total)...")
            var processed = 0
            var failed = 0
            var firstPhoneSuggestion: PendingContactSuggestion? = null
            var lastResult: LabelScanResult? = null
            var lastSavedId: Long? = null
            var lastImagePath = ""
            val appContext = getApplication<Application>()

            try {
                for ((index, bmp) in bitmaps.withIndex()) {
                    if (!isActive) break
                    var savedImagePath = ""
                    try {
                        savedImagePath = withContext(Dispatchers.IO) {
                            ScanImageStorage.saveScanBitmap(appContext, bmp)
                        }.orEmpty()
                        lastImagePath = savedImagePath

                        val res = aiService.analyzeLabelImage(bmp, useCloudAi, apiKey)
                        lastResult = res
                        val cleanAddress = res.address.trim()
                        val hasRealAddress = cleanAddress.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(cleanAddress)
                        val addressName = if (hasRealAddress) cleanAddress else "Indirizzo non rilevato"
                        val cleanCode = Code39Encoder.sanitizeCode39(res.code39).ifBlank { "0000000000000" }

                        if (addDirectlyToRoute) {
                            val stopId = repository.addOrMergeStopWithParcel(
                                routeId = route.id,
                                address = if (hasRealAddress) cleanAddress else "",
                                recipientName = res.recipientName,
                                phoneNumber = res.phoneNumber,
                                code39 = "",
                                parcelType = res.parcelType,
                                inTrunk = false,
                                details = res.details,
                                ambiguousPositions = res.encodeAmbiguous(),
                                latitude = null,
                                longitude = null,
                                scanImagePath = savedImagePath,
                                needsAiRecheck = !hasRealAddress
                            )
                            if (hasRealAddress) {
                                geocodeAndPinStopInBackground(stopId, cleanAddress)
                            }
                            lastSavedId = repository.insertStandaloneParcel(
                                ScannedParcelEntity(
                                    routeId = route.id,
                                    stopId = stopId,
                                    code39 = cleanCode,
                                    parcelName = addressName,
                                    parcelType = res.parcelType,
                                    inTrunk = false,
                                    recipientName = res.recipientName.trim(),
                                    phoneNumber = res.phoneNumber.trim(),
                                    details = res.details.trim(),
                                    ambiguousPositions = res.encodeAmbiguous(),
                                    dayKey = WayStoneRepository.todayKey(),
                                    scanImagePath = savedImagePath
                                )
                            )
                        } else {
                            lastSavedId = repository.insertStandaloneParcel(
                                ScannedParcelEntity(
                                    routeId = null,
                                    code39 = cleanCode,
                                    parcelName = addressName,
                                    parcelType = res.parcelType,
                                    inTrunk = false,
                                    recipientName = res.recipientName.trim(),
                                    phoneNumber = res.phoneNumber.trim(),
                                    details = res.details.trim(),
                                    ambiguousPositions = res.encodeAmbiguous(),
                                    dayKey = WayStoneRepository.todayKey(),
                                    scanImagePath = savedImagePath
                                )
                            )
                        }
                        if (cleanCode != "0000000000000") {
                            removePendingLiveScannedCode(cleanCode)
                        }

                        if (firstPhoneSuggestion == null && res.phoneNumber.isNotBlank()) {
                            firstPhoneSuggestion = PendingContactSuggestion(
                                name = res.recipientName.ifBlank { if (hasRealAddress) cleanAddress else "Contatto da scansione" },
                                phoneNumber = res.phoneNumber,
                                address = cleanAddress,
                                details = res.details
                            )
                        }
                        processed++
                    } catch (e: MissingPersonalAiKeyException) {
                        if (savedImagePath.isNotBlank()) ScanImageStorage.deleteImageFile(appContext, savedImagePath)
                        throw e
                    } catch (e: CancellationException) {
                        if (savedImagePath.isNotBlank()) ScanImageStorage.deleteImageFile(appContext, savedImagePath)
                        throw e
                    } catch (e: Exception) {
                        val msg = e.localizedMessage.orEmpty()
                        if (msg.contains("Chiave Google AI Studio non valida", ignoreCase = true) ||
                            msg.contains("Richiesta AI rifiutata (401)", ignoreCase = true) ||
                            msg.contains("Richiesta AI rifiutata (403)", ignoreCase = true)
                        ) {
                            if (savedImagePath.isNotBlank()) ScanImageStorage.deleteImageFile(appContext, savedImagePath)
                            throw e
                        }
                        Log.w(TAG, "Failed capture #${index + 1} in batch scan; keeping snapshot for manual edit", e)
                        if (savedImagePath.isNotBlank()) {
                            val (_, failedParcelId) = persistFailedScanAttempt(
                                savedImagePath = savedImagePath,
                                addToRoute = addDirectlyToRoute,
                                reason = "Scansione non leggibile: verifica dalla foto"
                            )
                            lastSavedId = failedParcelId
                        }
                        failed++
                    } finally {
                        if (!bmp.isRecycled) {
                            bmp.recycle()
                        }
                    }
                    val doneCount = processed + failed
                    _batchQueueCount.value = (total - doneCount).coerceAtLeast(0)
                    _batchProgress.value = BatchScanProgress(processed = processed, total = total, failed = failed)
                    _actionState.value = AsyncActionState.Loading("Scansione multipla: $doneCount/$total...")
                }

                if (total == 1 && lastSavedId != null) {
                    _activeScanResult.value = lastResult
                    val singleAddress = lastResult?.address?.trim().orEmpty()
                    val singleHasRealAddress = singleAddress.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(singleAddress)
                    _scannerDraft.value = ScannerDraftState(
                        savedParcelId = lastSavedId,
                        isEditorOpen = true,
                        code39 = lastResult?.code39.orEmpty(),
                        addressName = if (singleHasRealAddress) singleAddress else "",
                        parcelType = lastResult?.parcelType ?: "PACCO",
                        inTrunk = false,
                        recipientName = lastResult?.recipientName.orEmpty(),
                        phoneNumber = lastResult?.phoneNumber.orEmpty(),
                        details = lastResult?.details.orEmpty(),
                        ambiguousChars = lastResult?.ambiguousChars.orEmpty(),
                        addToActiveRoute = addDirectlyToRoute,
                        scanImagePath = lastImagePath
                    )
                } else {
                    _activeScanResult.value = null
                }

                if (firstPhoneSuggestion != null) {
                    _pendingContactSuggestion.value = firstPhoneSuggestion
                }
                _actionState.value = if (failed > 0) {
                    AsyncActionState.Success("Scansione completata: $processed lette, $failed salvate con foto per correzione manuale.")
                } else {
                    AsyncActionState.Success("Scansione completata: $processed etichette salvate nei Codici di oggi.")
                }
            } catch (e: MissingPersonalAiKeyException) {
                _showPersonalKeyDialog.value = true
                _actionState.value = AsyncActionState.Error(
                    e.message ?: "Configura la tua chiave Google AI Studio nel menu (o usa Offline)."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Batch scan error", e)
                _actionState.value = AsyncActionState.Error(
                    e.localizedMessage ?: "Errore durante la scansione multipla."
                )
            } finally {
                if (batchScanJob === coroutineContext[Job]) {
                    _batchQueueCount.value = 0
                    _batchProgress.value = null
                }
            }
        }
    }

    fun saveCurrentScannerDraft() {
        val draft = _scannerDraft.value
        draftSyncJob?.cancel()
        val encodedAmbiguous = LabelScanResult(
            code39 = draft.code39,
            ambiguousChars = draft.ambiguousChars,
            parcelType = draft.parcelType,
            address = draft.addressName,
            recipientName = draft.recipientName,
            phoneNumber = draft.phoneNumber,
            details = draft.details
        ).encodeAmbiguous()

        saveScannedParcel(
            existingParcelId = draft.savedParcelId,
            code39 = draft.code39.ifBlank { "0000000000000" },
            parcelName = draft.addressName,
            parcelType = draft.parcelType,
            inTrunk = if (draft.parcelType == "PACCO") draft.inTrunk else false,
            recipientName = draft.recipientName,
            phoneNumber = draft.phoneNumber,
            details = draft.details,
            ambiguousPositions = encodedAmbiguous,
            addToActiveRoute = draft.addToActiveRoute,
            manualLat = draft.manualLat,
            manualLng = draft.manualLng
        )
        _scannerDraft.value = ScannerDraftState(addToActiveRoute = draft.addToActiveRoute)
    }

    fun saveScannedParcel(
        code39: String,
        parcelName: String,
        parcelType: String,
        inTrunk: Boolean,
        recipientName: String,
        phoneNumber: String,
        details: String,
        ambiguousPositions: String,
        addToActiveRoute: Boolean,
        existingParcelId: Long? = null,
        manualLat: Double? = null,
        manualLng: Double? = null
    ) {
        viewModelScope.launch {
            val cleanCode = Code39Encoder.sanitizeCode39(code39).ifBlank { "0000000000000" }
            val cleanAddress = parcelName.trim()
            val cleanRecipient = recipientName.trim()
            val cleanPhone = phoneNumber.trim()
            val cleanDetails = details.trim()
            val normalizedType = if (parcelType.equals("RACCOMANDATA", ignoreCase = true)) "RACCOMANDATA" else "PACCO"
            val normalizedTrunk = normalizedType == "PACCO" && inTrunk
            val existing = existingParcelId?.let { repository.getParcelById(it) }
            val hasRealAddress = cleanAddress.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(cleanAddress)
            val savedParcelName = if (hasRealAddress) cleanAddress else "Indirizzo non rilevato"
            val hasManualCoords = manualLat != null && manualLng != null && hasRealAddress
            if (hasManualCoords) {
                repository.saveLearnedCoordinate(
                    address = cleanAddress,
                    latitude = manualLat,
                    longitude = manualLng,
                    recipientHint = cleanRecipient,
                    source = "MANUAL"
                )
                aiService.rememberManualCoordinates(getApplication(), cleanAddress, manualLat, manualLng)
            }

            if (existing != null) {
                var targetRouteId = existing.routeId
                var targetStopId = existing.stopId

                if (targetStopId != null) {
                    val linkedStop = repository.getStopById(targetStopId)
                    if (linkedStop != null) {
                        val nextStopAddress = if (hasRealAddress) cleanAddress else linkedStop.address
                        val addressChanged = hasRealAddress && !linkedStop.address.equals(nextStopAddress, ignoreCase = true)
                        repository.updateStop(
                            linkedStop.copy(
                                address = nextStopAddress,
                                recipientName = cleanRecipient.ifBlank { linkedStop.recipientName.takeIf { existing.recipientName.isBlank() }.orEmpty() },
                                phoneNumber = cleanPhone.ifBlank { linkedStop.phoneNumber.takeIf { existing.phoneNumber.isBlank() }.orEmpty() },
                                notes = cleanDetails.ifBlank { linkedStop.notes.takeIf { existing.details.isBlank() }.orEmpty() },
                                latitude = if (hasManualCoords) manualLat else if (addressChanged) null else linkedStop.latitude,
                                longitude = if (hasManualCoords) manualLng else if (addressChanged) null else linkedStop.longitude,
                                isAddressFound = if (hasManualCoords) true else if (addressChanged) false else linkedStop.isAddressFound,
                                mapsSourceTitle = if (hasManualCoords) "MANUAL_PIN" else if (addressChanged) "" else linkedStop.mapsSourceTitle,
                                needsAiRecheck = if (hasRealAddress) false else linkedStop.needsAiRecheck
                            )
                        )
                        if (!hasManualCoords && hasRealAddress && (addressChanged || !linkedStop.isAddressFound)) {
                            geocodeAndPinStopInBackground(linkedStop.id, nextStopAddress)
                        }
                    }
                } else if (addToActiveRoute && hasRealAddress) {
                    val route = currentRoute.value ?: repository.ensureInitialRoute()
                    var lat: Double? = manualLat
                    var lng: Double? = manualLng
                    var sourceTitle = if (hasManualCoords) "MANUAL_PIN" else ""
                    if (lat == null || lng == null) {
                        val learned = repository.findLearnedCoordinate(cleanAddress)
                        if (learned != null) {
                            lat = learned.latitude
                            lng = learned.longitude
                            sourceTitle = "LEARNED"
                        } else if (preferences.value.isOnlineMode) {
                            try {
                                val loc = aiService.geocodeRoughCoordinates(
                                    getApplication(),
                                    cleanAddress,
                                    true,
                                    _userLocation.value?.latitude,
                                    _userLocation.value?.longitude,
                                    effectivePersonalApiKey()
                                )
                                lat = loc?.first
                                lng = loc?.second
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                            }
                        }
                    }
                    targetStopId = repository.addOrMergeStopWithParcel(
                        routeId = route.id,
                        address = cleanAddress,
                        recipientName = cleanRecipient,
                        phoneNumber = cleanPhone,
                        code39 = "",
                        parcelType = normalizedType,
                        inTrunk = normalizedTrunk,
                        details = cleanDetails,
                        ambiguousPositions = ambiguousPositions,
                        latitude = lat,
                        longitude = lng,
                        mapsSourceTitle = sourceTitle,
                        scanImagePath = existing.scanImagePath
                    )
                    targetRouteId = route.id
                }

                repository.updateParcel(
                    existing.copy(
                        routeId = targetRouteId,
                        stopId = targetStopId,
                        code39 = cleanCode,
                        parcelName = savedParcelName,
                        parcelType = normalizedType,
                        inTrunk = normalizedTrunk,
                        recipientName = cleanRecipient,
                        phoneNumber = cleanPhone,
                        details = cleanDetails,
                        ambiguousPositions = ambiguousPositions
                    )
                )
            } else if (addToActiveRoute && hasRealAddress) {
                val route = currentRoute.value ?: repository.ensureInitialRoute()
                var lat: Double? = manualLat
                var lng: Double? = manualLng
                var sourceTitle = if (hasManualCoords) "MANUAL_PIN" else ""
                if (lat == null || lng == null) {
                    val learned = repository.findLearnedCoordinate(cleanAddress)
                    if (learned != null) {
                        lat = learned.latitude
                        lng = learned.longitude
                        sourceTitle = "LEARNED"
                    } else if (preferences.value.isOnlineMode) {
                        try {
                            val loc = aiService.geocodeRoughCoordinates(
                                getApplication(),
                                cleanAddress,
                                true,
                                _userLocation.value?.latitude,
                                _userLocation.value?.longitude,
                                effectivePersonalApiKey()
                            )
                            lat = loc?.first
                            lng = loc?.second
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                        }
                    }
                }
                repository.addOrMergeStopWithParcel(
                    routeId = route.id,
                    address = cleanAddress,
                    recipientName = cleanRecipient,
                    phoneNumber = cleanPhone,
                    code39 = cleanCode,
                    parcelType = normalizedType,
                    inTrunk = normalizedTrunk,
                    details = cleanDetails,
                    ambiguousPositions = ambiguousPositions,
                    latitude = lat,
                    longitude = lng,
                    mapsSourceTitle = sourceTitle,
                    scanImagePath = existing?.scanImagePath.orEmpty()
                )
            } else {
                repository.insertStandaloneParcel(
                    ScannedParcelEntity(
                        code39 = cleanCode,
                        parcelName = savedParcelName,
                        parcelType = normalizedType,
                        inTrunk = normalizedTrunk,
                        recipientName = cleanRecipient,
                        phoneNumber = cleanPhone,
                        details = cleanDetails,
                        ambiguousPositions = ambiguousPositions,
                        dayKey = WayStoneRepository.todayKey(),
                        scanImagePath = existing?.scanImagePath.orEmpty()
                    )
                )
            }

            if (cleanCode != "0000000000000") {
                removePendingLiveScannedCode(cleanCode)
            }
            // Suggest phonebook save ONLY if a phone number was detected
            if (cleanPhone.isNotBlank()) {
                _pendingContactSuggestion.value = PendingContactSuggestion(
                    name = cleanRecipient.ifBlank { if (hasRealAddress) cleanAddress else "Contatto da scansione" },
                    phoneNumber = cleanPhone,
                    address = if (hasRealAddress) cleanAddress else "",
                    details = cleanDetails
                )
            }
            _activeScanResult.value = null
            _actionState.value = AsyncActionState.Success("Codice $cleanCode salvato.")
        }
    }

    fun updateParcel(parcel: ScannedParcelEntity) {
        viewModelScope.launch {
            repository.updateParcel(parcel)
        }
    }

    fun deleteSelectedParcels(ids: List<Long>) {
        viewModelScope.launch {
            repository.deleteParcelsByIds(ids)
            _actionState.value = AsyncActionState.Success("${ids.size} codici eliminati.")
        }
    }

    fun addSelectedParcelsToActiveRoute(parcels: List<ScannedParcelEntity>) {
        viewModelScope.launch {
            val route = currentRoute.value ?: repository.ensureInitialRoute()
            parcels.forEach { p ->
                val isRealAddress = p.parcelName.isNotBlank() &&
                    !AddressNormalizer.isPlaceholderAddress(p.parcelName) &&
                    !p.parcelName.equals("Indirizzo non rilevato", ignoreCase = true)
                repository.addOrMergeStopWithParcel(
                    routeId = route.id,
                    address = if (isRealAddress) p.parcelName else "",
                    recipientName = p.recipientName,
                    phoneNumber = p.phoneNumber,
                    code39 = "", // parcel already exists, just link stop
                    parcelType = p.parcelType,
                    inTrunk = p.inTrunk,
                    details = p.details,
                    ambiguousPositions = p.ambiguousPositions,
                    scanImagePath = p.scanImagePath
                ).also { stopId ->
                    repository.updateParcel(p.copy(routeId = route.id, stopId = stopId))
                    if (isRealAddress) {
                        geocodeAndPinStopInBackground(stopId, p.parcelName)
                    }
                }
            }
            _actionState.value = AsyncActionState.Success("${parcels.size} invii aggiunti al giro attivo.")
        }
    }

    // --- Phonebook ---

    fun confirmSaveContactSuggestion() {
        val suggestion = _pendingContactSuggestion.value ?: return
        viewModelScope.launch {
            repository.insertContact(
                PhoneContactEntity(
                    name = suggestion.name,
                    phoneNumber = suggestion.phoneNumber,
                    address = suggestion.address,
                    notes = suggestion.details
                )
            )
            _pendingContactSuggestion.value = null
            _actionState.value = AsyncActionState.Success("Contatto salvato in Rubrica.")
        }
    }

    fun dismissContactSuggestion() {
        _pendingContactSuggestion.value = null
    }

    fun addOrUpdateContact(contact: PhoneContactEntity) {
        viewModelScope.launch {
            if (contact.id == 0L) repository.insertContact(contact)
            else repository.updateContact(contact)
        }
    }

    fun deleteContact(contact: PhoneContactEntity) {
        viewModelScope.launch {
            repository.deleteContact(contact)
        }
    }

    fun scanForDuplicateContacts() {
        viewModelScope.launch {
            val found = repository.findDuplicateContacts()
            _duplicatePairs.value = found
            if (found.isEmpty()) {
                _actionState.value = AsyncActionState.Success("Nessun contatto duplicato trovato in rubrica.")
            }
        }
    }

    fun mergeDuplicatePair(pair: DuplicateContactPair) {
        viewModelScope.launch {
            repository.mergeContacts(pair.primary, pair.duplicate)
            _duplicatePairs.value = repository.findDuplicateContacts()
            _actionState.value = AsyncActionState.Success("Contatti uniti.")
        }
    }

    fun dismissDuplicateDialog() {
        _duplicatePairs.value = emptyList()
    }

    // --- Icy Roads Blacklist ---

    fun addIcyRoad(pointA: String, pointB: String, notes: String) {
        if (pointA.isBlank() || pointB.isBlank()) return
        viewModelScope.launch {
            var latA: Double? = null
            var lngA: Double? = null
            var latB: Double? = null
            var lngB: Double? = null
            if (preferences.value.isOnlineMode) {
                try {
                    val a = aiService.geocodeRoughCoordinates(getApplication(), pointA, true, _userLocation.value?.latitude, _userLocation.value?.longitude, effectivePersonalApiKey())
                    val b = aiService.geocodeRoughCoordinates(getApplication(), pointB, true, _userLocation.value?.latitude, _userLocation.value?.longitude, effectivePersonalApiKey())
                    latA = a?.first; lngA = a?.second
                    latB = b?.first; lngB = b?.second
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            repository.insertIcyRoad(
                IcyRoadEntity(
                    pointA = pointA.trim(),
                    pointB = pointB.trim(),
                    notes = notes.trim(),
                    latA = latA,
                    lngA = lngA,
                    latB = latB,
                    lngB = lngB
                )
            )
            _actionState.value = AsyncActionState.Success("Tratto bloccato/da evitare salvato in blacklist.")
        }
    }

    fun addDrawnIcyZone(
        strokes: List<List<Pair<Double, Double>>>,
        brushRadiusMeters: Double,
        notes: String
    ) {
        val validPoints = strokes.flatten().filter { (lat, lng) ->
            lat.isFinite() && lng.isFinite() && lat in -85.0..85.0 && lng in -180.0..180.0
        }
        if (validPoints.isEmpty()) {
            _actionState.value = AsyncActionState.Error("Disegna almeno una zona valida sulla mappa.")
            return
        }
        val encoded = RoadRoutingEngine.encodeBrushStrokes(strokes)
        if (encoded.isBlank()) {
            _actionState.value = AsyncActionState.Error("Disegna almeno una zona valida sulla mappa.")
            return
        }
        val cleanNotes = notes.trim()
        val first = validPoints.first()
        val last = validPoints.last()
        val clampedRadius = brushRadiusMeters.coerceIn(30.0, 2000.0)
        viewModelScope.launch {
            repository.insertIcyRoad(
                IcyRoadEntity(
                    pointA = cleanNotes.ifBlank { "Zona disegnata sulla mappa" },
                    pointB = "Pennello ${clampedRadius.toInt()} m (${validPoints.size} punti)",
                    notes = cleanNotes,
                    latA = first.first,
                    lngA = first.second,
                    latB = last.first,
                    lngB = last.second,
                    isActive = true,
                    zoneType = "BRUSH",
                    brushRadiusMeters = clampedRadius,
                    zonePointsJson = encoded
                )
            )
            _actionState.value = AsyncActionState.Success("Zona da evitare salvata in blacklist.")
        }
    }

    fun toggleIcyRoadActive(road: IcyRoadEntity) {
        viewModelScope.launch {
            repository.updateIcyRoad(road.copy(isActive = !road.isActive))
        }
    }

    fun deleteIcyRoad(road: IcyRoadEntity) {
        viewModelScope.launch {
            repository.deleteIcyRoad(road)
        }
    }

    // --- History ---

    fun clearHistory() {
        viewModelScope.launch {
            repository.clearHistory()
            _actionState.value = AsyncActionState.Success("Storico consegne ripulito.")
        }
    }

    // --- Learned Coordinates Archive (Export / Import / Merge) ---

    fun openLearnedArchiveDialog() {
        _lastArchiveMergeResult.value = null
        _showLearnedArchiveDialog.value = true
    }

    fun dismissLearnedArchiveDialog() {
        _showLearnedArchiveDialog.value = false
    }

    fun clearLastArchiveMergeResult() {
        _lastArchiveMergeResult.value = null
    }

    fun exportLearnedArchiveToUri(uri: Uri) {
        viewModelScope.launch {
            try {
                val entries = repository.getAllLearnedAddressesOnce()
                if (entries.isEmpty()) {
                    _actionState.value = AsyncActionState.Error("L'archivio coordinate è vuoto: correggi almeno una fermata sulla mappa.")
                    return@launch
                }
                val jsonPayload = LearnedAddressArchiveCodec.exportToJson(entries)
                withContext(Dispatchers.IO) {
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("Impossibile aprire il file di destinazione.")
                    out.use { stream ->
                        stream.write(jsonPayload.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    }
                }
                _actionState.value = AsyncActionState.Success(
                    "Archivio esportato (${entries.size} fermate salvate)."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Archive export failed", e)
                _actionState.value = AsyncActionState.Error(
                    e.localizedMessage ?: "Errore durante l'esportazione dell'archivio."
                )
            }
        }
    }

    fun shareLearnedArchiveFile(onReadyUri: (Uri) -> Unit) {
        viewModelScope.launch {
            try {
                val entries = repository.getAllLearnedAddressesOnce()
                if (entries.isEmpty()) {
                    _actionState.value = AsyncActionState.Error("L'archivio coordinate è vuoto: correggi almeno una fermata sulla mappa.")
                    return@launch
                }
                val app = getApplication<Application>()
                val jsonPayload = LearnedAddressArchiveCodec.exportToJson(entries)
                val shareUri = withContext(Dispatchers.IO) {
                    val dir = File(app.cacheDir, "archives").apply { mkdirs() }
                    val file = File(dir, "waystone39_coordinate_${WayStoneRepository.todayKey()}.json")
                    file.writeText(jsonPayload, Charsets.UTF_8)
                    FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                }
                onReadyUri(shareUri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Archive share failed", e)
                _actionState.value = AsyncActionState.Error(
                    e.localizedMessage ?: "Errore nella condivisione dell'archivio."
                )
            }
        }
    }

    fun importAndIntegrateArchiveUris(
        uris: List<Uri>,
        strategy: ArchiveMergeStrategy
    ) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _actionState.value = AsyncActionState.Loading("Lettura e integrazione archivio coordinate...")
            try {
                val app = getApplication<Application>()
                val accumulatedEntries = mutableListOf<LearnedAddressEntity>()
                var skippedTotal = 0
                var filesParsed = 0

                withContext(Dispatchers.IO) {
                    uris.forEach { uri ->
                        val rawJson = app.contentResolver.openInputStream(uri)?.use { stream ->
                            stream.bufferedReader(Charsets.UTF_8).readText()
                        } ?: throw IllegalStateException("Impossibile leggere uno dei file selezionati.")
                        val parsed = LearnedAddressArchiveCodec.parseFromJson(rawJson)
                        accumulatedEntries.addAll(parsed.entries)
                        skippedTotal += parsed.skippedInvalidCount
                        filesParsed++
                    }
                }

                if (accumulatedEntries.isEmpty()) {
                    _actionState.value = AsyncActionState.Error("Nessuna coordinata valida trovata nei file selezionati.")
                    return@launch
                }

                val mergeResult = repository.importAndMergeLearnedAddresses(
                    incoming = accumulatedEntries,
                    strategy = strategy,
                    skippedInvalidCount = skippedTotal
                )
                mergeResult.mergedEntries.forEach { entry ->
                    aiService.rememberManualCoordinates(app, entry.displayAddress, entry.latitude, entry.longitude)
                }
                _lastArchiveMergeResult.value = mergeResult

                val activeRoute = currentRoute.value
                var updatedActiveStops = 0
                if (activeRoute != null) {
                    val stops = repository.getStopsForRouteOnce(activeRoute.id)
                    val updatedList = stops.mapNotNull { stop ->
                        if (stop.isAddressFound && stop.mapsSourceTitle == "MANUAL_PIN") return@mapNotNull null
                        val matched = repository.findLearnedCoordinate(stop.address, incrementUsage = false)
                        if (matched != null &&
                            (!stop.isAddressFound ||
                                stop.latitude == null ||
                                stop.longitude == null ||
                                kotlin.math.abs(stop.latitude - matched.latitude) > 1e-5 ||
                                kotlin.math.abs(stop.longitude - matched.longitude) > 1e-5)
                        ) {
                            updatedActiveStops++
                            stop.copy(
                                latitude = matched.latitude,
                                longitude = matched.longitude,
                                isAddressFound = true,
                                mapsSourceTitle = "LEARNED"
                            )
                        } else null
                    }
                    if (updatedList.isNotEmpty()) {
                        repository.updateStops(updatedList)
                        _needsReoptimizeAfterFix.value = true
                    }
                }

                val activeNote = if (updatedActiveStops > 0) {
                    " ($updatedActiveStops fermate del giro attivo aggiornate)"
                } else ""
                _actionState.value = AsyncActionState.Success(
                    "Integrati $filesParsed archivi: +${mergeResult.addedCount} nuovi, ${mergeResult.updatedCount} aggiornati, ${mergeResult.combinedCount} uniti$activeNote."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Archive import failed", e)
                _actionState.value = AsyncActionState.Error(
                    e.localizedMessage ?: "File archivio non valido o danneggiato."
                )
            }
        }
    }

    fun deleteLearnedAddress(normalizedKey: String) {
        viewModelScope.launch {
            repository.deleteLearnedAddress(normalizedKey)
        }
    }

    fun clearLearnedAddresses() {
        viewModelScope.launch {
            repository.clearLearnedAddresses()
            _lastArchiveMergeResult.value = null
            _actionState.value = AsyncActionState.Success("Archivio coordinate locali svuotato.")
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceHelper.release()
        _pendingCameraCaptures.value.forEach { if (!it.isRecycled) it.recycle() }
        _pendingCameraCaptures.value = emptyList()
        _pendingCropBitmaps.value.forEach { if (!it.isRecycled) it.recycle() }
        _pendingCropBitmaps.value = emptyList()
    }
}
