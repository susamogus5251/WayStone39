package com.example

import android.Manifest
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.auth.GoogleAuthGateScreen
import com.example.auth.LoginRequiredForAiDialog
import com.example.auth.PersonalApiKeySetupScreen
import com.example.auth.attemptAutoSignIn
import com.example.auth.safeFirebaseAuth
import com.example.auth.signOutGoogleAccount
import com.example.crash.WayStoneCrashReporter
import com.example.data.local.LocalAiSession
import com.example.data.local.PreferencesRepository
import com.example.data.local.WayStoneRepository
import com.example.navigation.WayStoneOverlayCoordinator
import com.example.notifications.WayStoneNotificationHelper
import com.example.ui.ApiKeySetupStage
import com.example.ui.AsyncActionState
import com.example.ui.NavSection
import com.example.ui.WayStoneViewModel
import com.example.ui.components.AppTutorial
import com.example.ui.components.AppUpdateDialog
import com.example.ui.components.CrashRecoveryDialog
import com.example.ui.components.CreditsDisclaimerDialog
import com.example.ui.components.FloatingContextualTutorialCard
import com.example.ui.components.LearnedArchiveDialog
import com.example.ui.components.PersonalAiKeyDialog
import com.example.ui.components.PipNavigationOverlayCard
import com.example.ui.components.WayStoneArtIcon
import com.example.ui.components.WayStoneDrawerContent
import com.example.ui.components.WayStoneIcon
import com.example.ui.components.WayStoneTopBar
import com.example.ui.components.shouldShowTutorial
import com.example.ui.screens.CodesScreen
import com.example.ui.screens.HistoryAnalyticsScreen
import com.example.ui.screens.IcyRoadsScreen
import com.example.ui.screens.PhonebookScreen
import com.example.ui.screens.RouteScreen
import com.example.ui.screens.ScannerCode39Screen
import com.example.ui.theme.WayStoneTheme
import com.example.update.GitHubUpdateManager
import com.example.update.UpdateCheckState
import com.example.update.UpdateInstallState
import com.example.util.DeviceHelpers
import com.example.util.LocalWayStoneSound
import com.example.util.WayStoneSfx
import com.example.util.WayStoneSoundController
import com.example.util.playSfx
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import com.example.ui.components.AppIcons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.key
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    companion object {
        const val ACTION_PIP_PREV = "com.example.pip.ACTION_PIP_PREV"
        const val ACTION_PIP_DONE = "com.example.pip.ACTION_PIP_DONE"
        const val ACTION_PIP_NEXT = "com.example.pip.ACTION_PIP_NEXT"
        private const val REQ_PIP_PREV = 4101
        private const val REQ_PIP_DONE = 4102
        private const val REQ_PIP_NEXT = 4103
    }

    private var latestIntentState by mutableStateOf<Intent?>(null)
    private var intentDispatchNonce by mutableIntStateOf(0)
    private var isInPipModeState by mutableStateOf(false)
    private var shouldAutoEnterPip by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WayStoneCrashReporter.install(applicationContext)

        // STEP 1: Configure App Check with launch intent before any UI or Firebase operations
        configureAppCheck(this, intent)
        latestIntentState = intent
        intentDispatchNonce++

        enableEdgeToEdge()
        setContent {
            val activityContext = this@MainActivity
            var pendingCrashReport by remember {
                mutableStateOf(WayStoneCrashReporter.peekPendingCrash(activityContext))
            }
            val auth = remember { safeFirebaseAuth(activityContext) }
            val appPrefsRepo = remember(activityContext) { PreferencesRepository(activityContext.applicationContext) }
            val localAiSession by appPrefsRepo.localAiSessionFlow.collectAsStateWithLifecycle(initialValue = LocalAiSession())
            var currentUser by remember { mutableStateOf(auth?.currentUser) }
            val scope = rememberCoroutineScope()
            val credentialManager = remember(activityContext) { CredentialManager.create(activityContext) }

            DisposableEffect(auth) {
                if (auth == null) {
                    onDispose {}
                } else {
                    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
                        currentUser = firebaseAuth.currentUser
                    }
                    auth.addAuthStateListener(listener)
                    onDispose { auth.removeAuthStateListener(listener) }
                }
            }

            LaunchedEffect(auth) {
                if (auth != null && auth.currentUser == null) {
                    attemptAutoSignIn(
                        context = activityContext,
                        credentialManager = credentialManager,
                        onAuthSuccess = { currentUser = auth.currentUser },
                        onUnauthenticated = { currentUser = null },
                        scope = scope
                    )
                }
            }

            var skippedLogin by rememberSaveable { mutableStateOf(false) }

            val signedInUid = currentUser?.uid ?: localAiSession.uid.takeIf { it.isNotBlank() }
            if (signedInUid == null && !skippedLogin) {
                LaunchedEffect(Unit) {
                    WayStoneCrashReporter.recordScreen("LOGIN")
                }
                WayStoneTheme(darkTheme = false) {
                    GoogleAuthGateScreen(
                        onAuthSuccess = {
                            currentUser = safeFirebaseAuth(activityContext)?.currentUser
                            scope.launch { appPrefsRepo.clearLocalAiSession() }
                        },
                        onSkipLogin = { skippedLogin = true },
                        onActivateLocalAiKey = { apiKey, accountLabel ->
                            scope.launch {
                                appPrefsRepo.activateLocalAiSession(apiKey, accountLabel)
                                skippedLogin = false
                            }
                        }
                    )
                    pendingCrashReport?.let { crashReport ->
                        CrashRecoveryDialog(
                            report = crashReport,
                            onDismiss = {
                                WayStoneCrashReporter.clearPendingCrash(activityContext)
                                pendingCrashReport = null
                            }
                        )
                    }
                }
            } else {
                val vmKey = signedInUid ?: "guest"
                key(vmKey) {
                    val vm: WayStoneViewModel = viewModel(key = vmKey)
                    val prefs by vm.preferences.collectAsStateWithLifecycle()

                    LaunchedEffect(intentDispatchNonce) {
                        val targetSection = latestIntentState?.getStringExtra(WayStoneNotificationHelper.EXTRA_OPEN_SECTION)
                        when (targetSection) {
                            WayStoneNotificationHelper.SECTION_SCANNER -> {
                                vm.selectSection(NavSection.SCANNER)
                                latestIntentState?.removeExtra(WayStoneNotificationHelper.EXTRA_OPEN_SECTION)
                            }
                            WayStoneNotificationHelper.SECTION_ROUTE -> {
                                vm.selectSection(NavSection.ROUTE)
                                latestIntentState?.removeExtra(WayStoneNotificationHelper.EXTRA_OPEN_SECTION)
                            }
                        }
                        if (latestIntentState?.getBooleanExtra(WayStoneNotificationHelper.EXTRA_OPEN_UPDATE_DIALOG, false) == true) {
                            latestIntentState?.removeExtra(WayStoneNotificationHelper.EXTRA_OPEN_UPDATE_DIALOG)
                            vm.openUpdateDialog()
                            vm.checkForUpdatesManually()
                        }
                    }

                    val setupStage by vm.apiKeySetupStage.collectAsStateWithLifecycle()
                    val userEmail by vm.currentUserEmail.collectAsStateWithLifecycle()
                    val userDisplayName by vm.currentUserDisplayName.collectAsStateWithLifecycle()

                    WayStoneTheme(darkTheme = prefs.isDarkMode) {
                        when (setupStage) {
                            ApiKeySetupStage.Loading -> {
                                Surface(
                                    color = MaterialTheme.colorScheme.background,
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        CircularProgressIndicator()
                                    }
                                }
                            }
                            ApiKeySetupStage.NeedsInput -> {
                                LaunchedEffect(Unit) {
                                    WayStoneCrashReporter.recordScreen("API_SETUP")
                                }
                                BackHandler {
                                    vm.skipPersonalApiKeySetup()
                                }
                                PersonalApiKeySetupScreen(
                                    userEmail = userEmail,
                                    userDisplayName = userDisplayName,
                                    onSaveApiKey = { key -> vm.completeSetupWithPersonalApiKey(key) },
                                    onSkipForNow = { vm.skipPersonalApiKeySetup() },
                                    onSwitchGoogleAccount = {
                                        skippedLogin = false
                                        scope.launch {
                                            appPrefsRepo.clearLocalAiSession()
                                        }
                                        signOutGoogleAccount(credentialManager, scope) {
                                            currentUser = null
                                        }
                                    }
                                )
                            }
                            ApiKeySetupStage.Ready -> {
                                WayStoneApp(
                                    viewModel = vm,
                                    isInPipMode = isInPipModeState,
                                    onSyncPipParams = { autoEnter -> syncPipParams(autoEnter) },
                                    onEnterPipMode = { enterPipModeSafely() },
                                    onResetSkipLogin = { skippedLogin = false }
                                )
                            }
                        }

                        pendingCrashReport?.let { crashReport ->
                            CrashRecoveryDialog(
                                report = crashReport,
                                onDismiss = {
                                    WayStoneCrashReporter.clearPendingCrash(activityContext)
                                    pendingCrashReport = null
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        latestIntentState = intent
        intentDispatchNonce++
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipModeState = isInPictureInPictureMode
        WayStoneOverlayCoordinator.setOverlayServiceRunning(isInPictureInPictureMode)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S &&
            shouldAutoEnterPip &&
            !isInPipModeState
        ) {
            enterPipModeSafely()
        }
    }

    private fun syncPipParams(autoEnter: Boolean) {
        shouldAutoEnterPip = autoEnter
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            DeviceHelpers.supportsPictureInPicture(this)
        ) {
            try {
                setPictureInPictureParams(buildPipParams(autoEnter))
            } catch (_: Exception) {
            }
        }
    }

    private fun enterPipModeSafely() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            DeviceHelpers.supportsPictureInPicture(this) &&
            !isInPipModeState
        ) {
            try {
                enterPictureInPictureMode(buildPipParams(shouldAutoEnterPip))
            } catch (_: Exception) {
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPipParams(autoEnter: Boolean): PictureInPictureParams {
        val prevAction = RemoteAction(
            Icon.createWithResource(this, R.drawable.ic_ws_arrow_prev),
            "◀",
            getString(R.string.overlay_prev_cd),
            buildPipActionPendingIntent(ACTION_PIP_PREV, REQ_PIP_PREV)
        )
        val doneAction = RemoteAction(
            Icon.createWithResource(this, R.drawable.ic_ws_overlay_check),
            "✓",
            getString(R.string.overlay_done_cd),
            buildPipActionPendingIntent(ACTION_PIP_DONE, REQ_PIP_DONE)
        )
        val nextAction = RemoteAction(
            Icon.createWithResource(this, R.drawable.ic_ws_arrow_next),
            "▶",
            getString(R.string.overlay_next_cd),
            buildPipActionPendingIntent(ACTION_PIP_NEXT, REQ_PIP_NEXT)
        )
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(listOf(prevAction, doneAction, nextAction))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun buildPipActionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(action).setPackage(packageName)
        return PendingIntent.getBroadcast(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

@Composable
fun WayStoneApp(
    viewModel: WayStoneViewModel,
    isInPipMode: Boolean = false,
    onSyncPipParams: (Boolean) -> Unit = {},
    onEnterPipMode: () -> Unit = {},
    onResetSkipLogin: () -> Unit = {}
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val selectedSection by viewModel.selectedSection.collectAsStateWithLifecycle()
    val actionState by viewModel.actionState.collectAsStateWithLifecycle()
    val stopsWithParcels by viewModel.stopsWithParcels.collectAsStateWithLifecycle()
    val allParcels by viewModel.allParcels.collectAsStateWithLifecycle()
    val pendingContact by viewModel.pendingContactSuggestion.collectAsStateWithLifecycle()
    val activeScanResult by viewModel.activeScanResult.collectAsStateWithLifecycle()
    val isUserSignedIn by viewModel.isUserSignedIn.collectAsStateWithLifecycle()
    val currentUserEmail by viewModel.currentUserEmail.collectAsStateWithLifecycle()
    val currentUserDisplayName by viewModel.currentUserDisplayName.collectAsStateWithLifecycle()
    val personalApiKey by viewModel.personalApiKey.collectAsStateWithLifecycle()
    val hasPersonalApiKey by viewModel.hasPersonalApiKey.collectAsStateWithLifecycle()
    val showPersonalKeyDialog by viewModel.showPersonalKeyDialog.collectAsStateWithLifecycle()
    val showLoginRequiredDialog by viewModel.showLoginRequiredDialog.collectAsStateWithLifecycle()
    val updateCheckState by viewModel.updateCheckState.collectAsStateWithLifecycle()
    val updateInstallState by viewModel.updateInstallState.collectAsStateWithLifecycle()
    val showUpdateDialog by viewModel.showUpdateDialog.collectAsStateWithLifecycle()
    val learnedAddresses by viewModel.learnedAddresses.collectAsStateWithLifecycle()
    val showLearnedArchiveDialog by viewModel.showLearnedArchiveDialog.collectAsStateWithLifecycle()
    val lastArchiveMergeResult by viewModel.lastArchiveMergeResult.collectAsStateWithLifecycle()

    val todayKey = remember { WayStoneRepository.todayKey() }
    val todayCodesCount = remember(allParcels, todayKey) {
        allParcels.count { it.dayKey == todayKey }
    }
    val pendingScannerCount by viewModel.pendingScannerItemsCount.collectAsStateWithLifecycle()

    LaunchedEffect(selectedSection) {
        WayStoneCrashReporter.recordScreen(selectedSection.name)
    }

    var scannerEditorOpen by remember { mutableStateOf(false) }
    var showCreditsDisclaimer by remember { mutableStateOf(false) }
    var requestedInitialNotifPermission by rememberSaveable { mutableStateOf(false) }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val soundController = remember(context) { WayStoneSoundController(context) }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.onUnknownSourcesPermissionReturned(context)
    }

    DisposableEffect(lifecycleOwner, updateInstallState) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME &&
                updateInstallState is UpdateInstallState.NeedsUnknownSourcesPermission
            ) {
                viewModel.onUnknownSourcesPermissionReturned(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.setPersistentNotificationEnabled(true)
            viewModel.refreshPersistentNotification()
            Toast.makeText(context, "Notifica persistente attivata", Toast.LENGTH_SHORT).show()
        } else {
            viewModel.setPersistentNotificationEnabled(false)
            Toast.makeText(context, "Permesso notifiche non concesso", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(prefs.persistentNotificationEnabled) {
        if (prefs.persistentNotificationEnabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !WayStoneNotificationHelper.hasNotificationPermission(context) &&
            !requestedInitialNotifPermission
        ) {
            requestedInitialNotifPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (prefs.persistentNotificationEnabled) {
            viewModel.refreshPersistentNotification()
        }
    }

    fun handleTogglePersistentNotification() {
        if (prefs.persistentNotificationEnabled) {
            viewModel.setPersistentNotificationEnabled(false)
            Toast.makeText(context, "Notifica persistente disattivata", Toast.LENGTH_SHORT).show()
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !WayStoneNotificationHelper.hasNotificationPermission(context)
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.setPersistentNotificationEnabled(true)
                Toast.makeText(context, "Notifica persistente attivata", Toast.LENGTH_SHORT).show()
            }
        }
    }
    LaunchedEffect(prefs.soundEffectsEnabled) {
        soundController.enabled = prefs.soundEffectsEnabled
    }
    LaunchedEffect(viewModel) {
        viewModel.destinationReachedEvent.collect {
            soundController.play(WayStoneSfx.DESTINATION_REACHED)
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.enterPipModeEvent.collect {
            onEnterPipMode()
        }
    }
    DisposableEffect(soundController) {
        onDispose { soundController.release() }
    }

    val isNavigating by viewModel.isNavigatingRoute.collectAsStateWithLifecycle()
    val activePopupStop by viewModel.showDeliveryPopupForStop.collectAsStateWithLifecycle()
    val pendingStops = stopsWithParcels.filter { !it.stop.isDelivered }
    val resolvedPipStop = activePopupStop?.let { current ->
        pendingStops.firstOrNull { it.stop.id == current.stop.id }
    } ?: pendingStops.firstOrNull()
    val resolvedPipIndex = resolvedPipStop?.let { target ->
        pendingStops.indexOfFirst { it.stop.id == target.stop.id }.takeIf { it >= 0 }?.plus(1)
    } ?: 0

    val canAutoEnterPip = !showCreditsDisclaimer &&
        !showPersonalKeyDialog &&
        !showLoginRequiredDialog &&
        !showUpdateDialog &&
        !showLearnedArchiveDialog &&
        isNavigating &&
        prefs.preferredNavEngine == "GOOGLE_MAPS" &&
        prefs.floatingOverlayEnabled &&
        pendingStops.isNotEmpty()

    LaunchedEffect(canAutoEnterPip) {
        onSyncPipParams(canAutoEnterPip)
    }
    DisposableEffect(Unit) {
        onDispose { onSyncPipParams(false) }
    }

    DisposableEffect(context, viewModel) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    when (intent?.action) {
                        MainActivity.ACTION_PIP_PREV -> viewModel.goToPreviousStop()
                        MainActivity.ACTION_PIP_DONE -> viewModel.confirmActiveStopDelivery()
                        MainActivity.ACTION_PIP_NEXT -> viewModel.advanceToNextStop()
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(MainActivity.ACTION_PIP_PREV)
                addAction(MainActivity.ACTION_PIP_DONE)
                addAction(MainActivity.ACTION_PIP_NEXT)
            }
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            onDispose {
                try {
                    context.unregisterReceiver(receiver)
                } catch (_: Exception) {
                }
            }
        } else {
            onDispose {}
        }
    }

    if (isInPipMode) {
        PipNavigationOverlayCard(
            activeStop = resolvedPipStop,
            activeIndexOneBased = resolvedPipIndex,
            totalPendingCount = pendingStops.size
        )
        return
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val saveableStateHolder = rememberSaveableStateHolder()

    val activeTutorial: AppTutorial? = remember(
        prefs,
        selectedSection,
        stopsWithParcels,
        scannerEditorOpen,
        activeScanResult,
        drawerState.isOpen
    ) {
        if (drawerState.isOpen || prefs.tutorialsDisabledAll) {
            null
        } else {
            when (selectedSection) {
                NavSection.ROUTE -> when {
                    stopsWithParcels.any { !it.stop.isAddressFound } &&
                        prefs.shouldShowTutorial(AppTutorial.ROUTE_UNFOUND_FIX) -> AppTutorial.ROUTE_UNFOUND_FIX
                    prefs.shouldShowTutorial(AppTutorial.ROUTE_OVERVIEW) -> AppTutorial.ROUTE_OVERVIEW
                    stopsWithParcels.isNotEmpty() &&
                        prefs.shouldShowTutorial(AppTutorial.ROUTE_CHECKLIST_VOICE) -> AppTutorial.ROUTE_CHECKLIST_VOICE
                    else -> null
                }
                NavSection.SCANNER -> when {
                    (scannerEditorOpen || activeScanResult != null) &&
                        prefs.shouldShowTutorial(AppTutorial.SCANNER_EDITOR_TIPS) -> AppTutorial.SCANNER_EDITOR_TIPS
                    prefs.shouldShowTutorial(AppTutorial.SCANNER_INTRO) -> AppTutorial.SCANNER_INTRO
                    else -> null
                }
                NavSection.CODES -> if (prefs.shouldShowTutorial(AppTutorial.CODES_INTRO)) AppTutorial.CODES_INTRO else null
                NavSection.ICY_ROADS -> if (prefs.shouldShowTutorial(AppTutorial.ICY_ROADS_INTRO)) AppTutorial.ICY_ROADS_INTRO else null
                NavSection.HISTORY -> if (prefs.shouldShowTutorial(AppTutorial.HISTORY_INTRO)) AppTutorial.HISTORY_INTRO else null
                NavSection.PHONEBOOK -> if (prefs.shouldShowTutorial(AppTutorial.PHONEBOOK_INTRO)) AppTutorial.PHONEBOOK_INTRO else null
            }
        }
    }

    BackHandler(enabled = drawerState.isOpen || selectedSection != NavSection.ROUTE) {
        if (drawerState.isOpen) {
            scope.launch { drawerState.close() }
        } else {
            viewModel.selectSection(NavSection.ROUTE)
        }
    }

    LaunchedEffect(actionState) {
        if (actionState is AsyncActionState.Success) {
            delay(4000L)
            viewModel.clearActionState()
        }
    }

    val drawerLayoutDirection = if (prefs.drawerOnRight) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(
        LocalWayStoneSound provides soundController,
        LocalLayoutDirection provides drawerLayoutDirection
    ) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = true,
            drawerContent = {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    WayStoneDrawerContent(
                        selectedSection = selectedSection,
                        prefs = prefs,
                        isUserSignedIn = isUserSignedIn,
                        userEmail = currentUserEmail,
                        userDisplayName = currentUserDisplayName,
                        hasPersonalApiKey = hasPersonalApiKey,
                        updateCheckState = updateCheckState,
                        learnedCoordinatesCount = learnedAddresses.size,
                        onSelectSection = { section ->
                            viewModel.selectSection(section)
                            scope.launch { drawerState.close() }
                        },
                        onCloseDrawer = {
                            scope.launch { drawerState.close() }
                        },
                        onToggleDarkMode = { viewModel.toggleDarkMode() },
                        onToggleOnline = { viewModel.toggleOnlineMode() },
                        onToggleSoundEffects = { viewModel.toggleSoundEffects() },
                        onToggleFloatingOverlay = {
                            viewModel.setFloatingOverlayEnabled(!prefs.floatingOverlayEnabled)
                        },
                        onSetDrawerSide = { onRight -> viewModel.setDrawerOnRight(onRight) },
                        onOpenPersonalApiKeyDialog = {
                            scope.launch { drawerState.close() }
                            viewModel.openPersonalKeyDialog()
                        },
                        onSignInGoogle = {
                            scope.launch { drawerState.close() }
                            viewModel.openLoginRequiredDialog()
                        },
                        onSignOutGoogle = {
                            scope.launch { drawerState.close() }
                            onResetSkipLogin()
                            viewModel.clearLocalAiSession()
                            signOutGoogleAccount(
                                credentialManager = credentialManager,
                                scope = scope
                            )
                        },
                        onOpenLearnedArchive = {
                            scope.launch { drawerState.close() }
                            viewModel.openLearnedArchiveDialog()
                        },
                        onOpenUpdateDialog = {
                            scope.launch { drawerState.close() }
                            viewModel.openUpdateDialog()
                        },
                        onCheckUpdatesNow = {
                            val current = updateCheckState
                            if (current is UpdateCheckState.UpdateAvailable) {
                                scope.launch { drawerState.close() }
                                viewModel.openUpdateDialog()
                                viewModel.downloadAndInstallUpdate(context)
                            } else {
                                viewModel.checkForUpdatesManually()
                            }
                        },
                        onDismissDrawerTutorial = { viewModel.markTutorialSeen(AppTutorial.DRAWER_INTRO.id) },
                        onSkipAllTutorials = { viewModel.skipAllTutorials() },
                        onResetTutorials = {
                            viewModel.resetTutorials()
                            scope.launch { drawerState.close() }
                        },
                        onOpenCreditsDisclaimer = {
                            scope.launch { drawerState.close() }
                            showCreditsDisclaimer = true
                        }
                    )
                }
            }
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                val swipeThresholdPx = with(LocalDensity.current) { 42.dp.toPx() }
                Scaffold(
                    topBar = {
                        WayStoneTopBar(
                            prefs = prefs,
                            onOpenDrawer = {
                                scope.launch {
                                    if (drawerState.isOpen) drawerState.close() else drawerState.open()
                                }
                            },
                            onToggleOnline = { viewModel.toggleOnlineMode() },
                            onToggleDarkMode = { viewModel.toggleDarkMode() },
                            onTogglePersistentNotification = { handleTogglePersistentNotification() }
                        )
                    },
                    containerColor = MaterialTheme.colorScheme.background
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .pointerInput(drawerState, prefs.drawerOnRight) {
                                var cumulativeDx = 0f
                                var triggered = false
                                val openRightward = !prefs.drawerOnRight
                                detectHorizontalDragGestures(
                                    onDragStart = {
                                        cumulativeDx = 0f
                                        triggered = false
                                    },
                                    onDragEnd = {
                                        cumulativeDx = 0f
                                        triggered = false
                                    },
                                    onDragCancel = {
                                        cumulativeDx = 0f
                                        triggered = false
                                    },
                                    onHorizontalDrag = { change, dragAmount ->
                                        if (!change.isConsumed && !triggered && drawerState.isClosed) {
                                            val deltaY = kotlin.math.abs(change.position.y - change.previousPosition.y)
                                            if (kotlin.math.abs(dragAmount) > deltaY * 1.1f) {
                                                cumulativeDx += dragAmount
                                                val matches = if (openRightward) {
                                                    cumulativeDx > swipeThresholdPx
                                                } else {
                                                    cumulativeDx < -swipeThresholdPx
                                                }
                                                if (matches) {
                                                    triggered = true
                                                    soundController.play(WayStoneSfx.MENU_OPEN)
                                                    scope.launch { drawerState.open() }
                                                }
                                            }
                                        }
                                    }
                                )
                            }
                    ) {
                        WayStoneQuickNavBar(
                            selectedSection = selectedSection,
                            pendingStopsCount = pendingStops.size,
                            pendingScannerCount = pendingScannerCount,
                            todayCodesCount = todayCodesCount,
                            onSelectSection = { section -> viewModel.selectSection(section) }
                        )

                        AnimatedVisibility(visible = actionState !is AsyncActionState.Idle) {
                            ActionStatusBanner(
                                state = actionState,
                                actionLabel = if (selectedSection == NavSection.SCANNER && actionState is AsyncActionState.Success) {
                                    "Apri Codici"
                                } else null,
                                onAction = if (selectedSection == NavSection.SCANNER && actionState is AsyncActionState.Success) {
                                    {
                                        viewModel.clearActionState()
                                        viewModel.selectSection(NavSection.CODES)
                                    }
                                } else null,
                                onDismiss = { viewModel.clearActionState() }
                            )
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            Crossfade(
                                targetState = selectedSection,
                                animationSpec = tween(durationMillis = 150),
                                label = "section_crossfade"
                            ) { section ->
                                saveableStateHolder.SaveableStateProvider(section.name) {
                                    when (section) {
                                        NavSection.ROUTE -> RouteScreen(
                                            viewModel = viewModel,
                                            onNavigateToScanner = { viewModel.selectSection(NavSection.SCANNER) }
                                        )
                                        NavSection.SCANNER -> ScannerCode39Screen(
                                            viewModel = viewModel,
                                            onEditorVisibilityChanged = { scannerEditorOpen = it },
                                            onNavigateToCodes = { viewModel.selectSection(NavSection.CODES) },
                                            onNavigateToRoute = { viewModel.selectSection(NavSection.ROUTE) },
                                            handlePendingContactLocally = false
                                        )
                                        NavSection.CODES -> CodesScreen(
                                            viewModel = viewModel,
                                            onNavigateToScanner = { viewModel.selectSection(NavSection.SCANNER) }
                                        )
                                        NavSection.PHONEBOOK -> PhonebookScreen(viewModel = viewModel)
                                        NavSection.ICY_ROADS -> IcyRoadsScreen(viewModel = viewModel)
                                        NavSection.HISTORY -> HistoryAnalyticsScreen(viewModel = viewModel)
                                    }
                                }
                            }

                            FloatingContextualTutorialCard(
                                tutorial = activeTutorial,
                                onDismissCurrent = { tut -> viewModel.markTutorialSeen(tut.id) },
                                onSkipAll = { viewModel.skipAllTutorials() },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 24.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreditsDisclaimer) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            CreditsDisclaimerDialog(onDismiss = { showCreditsDisclaimer = false })
        }
    }

    if (showPersonalKeyDialog) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            PersonalAiKeyDialog(
                userEmail = currentUserEmail,
                currentApiKey = personalApiKey,
                onSave = { key -> viewModel.savePersonalApiKey(key) },
                onDismiss = { viewModel.dismissPersonalKeyDialog() }
            )
        }
    }

    if (showLoginRequiredDialog) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            LoginRequiredForAiDialog(
                onAuthSuccess = {
                    if (safeFirebaseAuth(context)?.currentUser != null) {
                        viewModel.clearLocalAiSession()
                    }
                    viewModel.dismissLoginRequiredDialog()
                },
                onDismiss = { viewModel.dismissLoginRequiredDialog() },
                onActivateLocalAiKey = { apiKey, accountLabel ->
                    viewModel.activateLocalAiSession(apiKey, accountLabel)
                }
            )
        }
    }

    if (showUpdateDialog) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            AppUpdateDialog(
                prefs = prefs,
                updateCheckState = updateCheckState,
                updateInstallState = updateInstallState,
                onCheckNow = { viewModel.checkForUpdatesManually() },
                onDownloadAndInstall = { viewModel.downloadAndInstallUpdate(context) },
                onRequestInstallPermission = {
                    runCatching {
                        unknownSourcesLauncher.launch(GitHubUpdateManager.buildInstallPermissionIntent(context))
                    }.onFailure {
                        Toast.makeText(context, "Apri Impostazioni per consentire l'installazione in-app.", Toast.LENGTH_SHORT).show()
                    }
                },
                onRetryInstallApk = { viewModel.retryInstallApk(context) },
                onSaveSchedule = { enabled, frequencyHours, hour, minute ->
                    viewModel.setUpdateSchedule(enabled, frequencyHours, hour, minute)
                },
                onDismiss = { viewModel.dismissUpdateDialog() }
            )
        }
    }

    if (showLearnedArchiveDialog) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            LearnedArchiveDialog(
                entries = learnedAddresses,
                lastMergeResult = lastArchiveMergeResult,
                onExportArchive = { uri -> viewModel.exportLearnedArchiveToUri(uri) },
                onShareArchive = { onReady -> viewModel.shareLearnedArchiveFile(onReady) },
                onImportArchives = { uris, strategy -> viewModel.importAndIntegrateArchiveUris(uris, strategy) },
                onDeleteEntry = { key -> viewModel.deleteLearnedAddress(key) },
                onClearAll = { viewModel.clearLearnedAddresses() },
                onDismissMergeBanner = { viewModel.clearLastArchiveMergeResult() },
                onDismiss = { viewModel.dismissLearnedArchiveDialog() }
            )
        }
    }

    pendingContact?.let { suggestion ->
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            AlertDialog(
                onDismissRequest = { viewModel.dismissContactSuggestion() },
                title = { Text("Salvare in Rubrica?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Numero rilevato durante la scansione:")
                        Text("Nome: ${suggestion.name}", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Telefono: ${suggestion.phoneNumber}",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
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
}

@Composable
private fun WayStoneQuickNavBar(
    selectedSection: NavSection,
    pendingStopsCount: Int,
    pendingScannerCount: Int,
    todayCodesCount: Int,
    onSelectSection: (NavSection) -> Unit
) {
    val sfx = LocalWayStoneSound.current
    val items = listOf(
        Triple(
            NavSection.ROUTE,
            if (pendingStopsCount > 0) "Giro ($pendingStopsCount)" else "Giro",
            WayStoneIcon.GIRO
        ),
        Triple(
            NavSection.SCANNER,
            if (pendingScannerCount > 0) "Scansione ($pendingScannerCount)" else "Scansione",
            WayStoneIcon.SCANSIONE
        ),
        Triple(
            NavSection.CODES,
            if (todayCodesCount > 0) "Codici ($todayCodesCount)" else "Codici",
            WayStoneIcon.CODICI
        )
    )
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                items.forEach { (section, label, icon) ->
                    val selected = selectedSection == section
                    Surface(
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                if (!selected) {
                                    sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                    onSelectSection(section)
                                }
                            }
                            .testTag("quick_nav_${section.name.lowercase()}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
                        ) {
                            WayStoneArtIcon(
                                icon = icon,
                                contentDescription = label,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        }
    }
}

@Composable
private fun ActionStatusBanner(
    state: AsyncActionState,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val (bg, fg) = when (state) {
        is AsyncActionState.Loading -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        is AsyncActionState.Success -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        is AsyncActionState.Error -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        AsyncActionState.Idle -> return
    }

    val text = when (state) {
        is AsyncActionState.Loading -> state.message
        is AsyncActionState.Success -> state.message
        is AsyncActionState.Error -> state.message
        AsyncActionState.Idle -> ""
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            when (state) {
                is AsyncActionState.Loading -> CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = fg,
                    modifier = Modifier.size(18.dp)
                )
                is AsyncActionState.Success -> Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(18.dp)
                )
                is AsyncActionState.Error -> Icon(
                    AppIcons.Error,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(18.dp)
                )
                AsyncActionState.Idle -> {}
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = fg,
                modifier = Modifier.weight(1f)
            )
            if (actionLabel != null && onAction != null && state is AsyncActionState.Success) {
                TextButton(
                    onClick = onAction,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("banner_go_to_codes_button")
                ) {
                    Text(
                        text = actionLabel,
                        fontWeight = FontWeight.Bold,
                        color = fg,
                        softWrap = false
                    )
                }
            }
            if (state !is AsyncActionState.Loading) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Chiudi avviso",
                        tint = fg,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
