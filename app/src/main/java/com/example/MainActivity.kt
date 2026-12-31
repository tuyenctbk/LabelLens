package com.example

import com.example.review.InAppReviewAndShareManager

import androidx.activity.result.contract.ActivityResultContracts
import com.example.update.InAppUpdateController
import com.example.update.InAppUpdateHost

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.annotation.StringRes
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.GeminiLabelDecoder
import com.example.ai.UsageQuotaManager
import com.example.analytics.AppEventTracker
import com.example.analytics.EngagementPromptType
import com.example.auth.isFirebaseConfigured
import com.example.auth.signOut
import com.example.data.LabelLensRepository
import com.example.data.LocalDataStore
import com.example.firebase.configureAppCheck
import com.example.system.ACTION_OFFLINE_SCAN
import com.example.system.ACTION_QUICK_SCAN
import com.example.ui.LabelLensViewModel
import com.example.ui.ScanSessionState
import com.example.ui.UiState
import com.example.ui.components.AiPlanAndByokSheet
import com.example.ui.components.AnimatedSplashOverlay
import com.example.ui.components.EngagementPromptSheet
import com.example.ui.components.SmartQuotaRecoverySheet
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CompareScansScreen
import com.example.ui.screens.FamilyShieldScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.ScanHistoryScreen
import com.example.ui.screens.ScanResultScreen
import com.example.ui.screens.ScannerScreen
import com.example.ui.screens.SkincareShelfScreen
import com.example.ui.theme.LabelLensTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private enum class AppTab(
    val route: String,
    @StringRes val labelRes: Int,
    val activeIcon: ImageVector,
    val inactiveIcon: ImageVector
) {
    SCAN("scanner", R.string.nav_scan, Icons.Rounded.DocumentScanner, Icons.Outlined.DocumentScanner),
    SHIELD("family_shield", R.string.nav_shield, Icons.Rounded.Shield, Icons.Outlined.Shield),
    SHELF("skincare_shelf", R.string.nav_shelf, Icons.Rounded.Spa, Icons.Outlined.Spa),
    HISTORY("scan_history", R.string.nav_history, Icons.Rounded.History, Icons.Outlined.History)
}

private data class LaunchActionRequest(
    val skipSplash: Boolean = false,
    val forceOfflineMode: Boolean = false,
    val nonce: Int = 0
)

class MainActivity : ComponentActivity() {
    private lateinit var inAppReviewAndShareManager: InAppReviewAndShareManager

    private lateinit var inAppUpdateController: InAppUpdateController

    private val inAppUpdateLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        inAppUpdateController.handleActivityResult(result.resultCode)
    }


    private val launchRequestState = mutableStateOf(LaunchActionRequest())
    private var launchNonce = 0
    private lateinit var eventTracker: AppEventTracker

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        inAppReviewAndShareManager = InAppReviewAndShareManager(this).also {
            it.recordAppLaunch()
        }
        inAppUpdateController = InAppUpdateController(this).also {
            it.attach(inAppUpdateLauncher)
        }
        inAppUpdateController.checkForUpdates(manual = false, autoLaunchFlow = true)
        // STEP 1: Configure Firebase App Check with launch intent BEFORE any UI, ViewModel, or Firebase call
        configureAppCheck(this, intent)

        eventTracker = AppEventTracker(applicationContext)
        if (savedInstanceState == null) {
            // Log session start ONLY; anti-annoyance engine never shows Rate/Share popups at startup
            eventTracker.recordSessionStart()
        }

        handleLaunchIntent(intent)

        enableEdgeToEdge()

        setContent {
            InAppUpdateHost(controller = inAppUpdateController) {

            val isDark = isSystemInDarkTheme()
            LabelLensTheme(darkTheme = isDark) {
                LabelLensAppRoot(
                    launchRequest = launchRequestState.value,
                    eventTracker = eventTracker,
                    onUpdateSystemBars = { useDarkScrim ->
                        val style = if (useDarkScrim || isDark) {
                            SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                        } else {
                            SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                        }
                        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    }
                )
            }
        
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        val action = intent?.action
        val isQuick = action == ACTION_QUICK_SCAN || action == ACTION_OFFLINE_SCAN
        if (isQuick) {
            launchNonce++
            launchRequestState.value = LaunchActionRequest(
                skipSplash = true,
                forceOfflineMode = action == ACTION_OFFLINE_SCAN,
                nonce = launchNonce
            )
        }
    }

    override fun onStart() {
        super.onStart()
        if (::inAppUpdateController.isInitialized) inAppUpdateController.onStart()
    }

    override fun onResume() {
        super.onResume()
        if (::inAppUpdateController.isInitialized) inAppUpdateController.resumeStalledUpdateIfNeeded()
    }

    override fun onStop() {
        if (::inAppUpdateController.isInitialized) inAppUpdateController.onStop()
        super.onStop()
    }

    override fun onDestroy() {
        if (::inAppUpdateController.isInitialized) inAppUpdateController.onDestroy()
        super.onDestroy()
    }
}

private const val PREFS_SESSION = "labellens_session_mode"
private const val KEY_LOCAL_MODE = "use_local_offline_mode"

@Composable
private fun LabelLensAppRoot(
    launchRequest: LaunchActionRequest,
    eventTracker: AppEventTracker,
    onUpdateSystemBars: (useDarkScrim: Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val firebaseAvailable = remember(context) { isFirebaseConfigured(context) }
    val sessionPrefs = remember(context) {
        context.applicationContext.getSharedPreferences(PREFS_SESSION, Context.MODE_PRIVATE)
    }

    var currentUser by remember {
        mutableStateOf(if (firebaseAvailable) runCatching { Firebase.auth.currentUser }.getOrNull() else null)
    }
    var localGuestMode by rememberSaveable {
        mutableStateOf(sessionPrefs.getBoolean(KEY_LOCAL_MODE, false))
    }
    var showSplash by rememberSaveable { mutableStateOf(!launchRequest.skipSplash) }
    var showOnboarding by rememberSaveable {
        mutableStateOf(!launchRequest.skipSplash && !eventTracker.hasCompletedOnboarding())
    }

    LaunchedEffect(showSplash) {
        onUpdateSystemBars(showSplash)
    }

    LaunchedEffect(launchRequest.nonce) {
        if (launchRequest.skipSplash) {
            showSplash = false
            showOnboarding = false
        }
    }

    DisposableEffect(firebaseAvailable) {
        if (!firebaseAvailable) {
            onDispose {}
        } else {
            val listener = FirebaseAuth.AuthStateListener { auth ->
                currentUser = auth.currentUser
            }
            Firebase.auth.addAuthStateListener(listener)
            onDispose { Firebase.auth.removeAuthStateListener(listener) }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val user = currentUser
        val activeUserId = user?.uid ?: if (localGuestMode) LocalDataStore.LOCAL_GUEST_UID else null
        val isLocalSession = user == null && localGuestMode

        if (showOnboarding) {
            OnboardingScreen(
                onComplete = { skipped ->
                    eventTracker.markOnboardingCompleted(skipped)
                    showOnboarding = false
                }
            )
        } else if (activeUserId == null) {
            AuthScreen(
                onAuthSuccess = {
                    if (firebaseAvailable) {
                        currentUser = runCatching { Firebase.auth.currentUser }.getOrNull()
                    }
                },
                onContinueOffline = {
                    sessionPrefs.edit().putBoolean(KEY_LOCAL_MODE, true).apply()
                    localGuestMode = true
                }
            )
        } else {
            key(activeUserId) {
                AuthenticatedShell(
                    currentUserId = activeUserId,
                    isLocalSession = isLocalSession,
                    launchRequest = launchRequest,
                    eventTracker = eventTracker,
                    onReplayOnboarding = { showOnboarding = true },
                    onExitLocalSession = {
                        sessionPrefs.edit().putBoolean(KEY_LOCAL_MODE, false).apply()
                        localGuestMode = false
                    }
                )
            }
        }

        AnimatedVisibility(
            visible = showSplash,
            exit = fadeOut(tween(420)) + scaleOut(targetScale = 1.04f, animationSpec = tween(420))
        ) {
            AnimatedSplashOverlay(onFinished = { showSplash = false })
        }
    }
}

@Composable
private fun AuthenticatedShell(
    currentUserId: String,
    isLocalSession: Boolean,
    launchRequest: LaunchActionRequest,
    eventTracker: AppEventTracker,
    onReplayOnboarding: () -> Unit,
    onExitLocalSession: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: LabelLensViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val repository: LabelLensRepository
                val quotaManager: UsageQuotaManager
                val databaseId = app.getString(R.string.firestore_database_id).trim()
                if (isLocalSession || !isFirebaseConfigured(app) || databaseId.isEmpty()) {
                    val localStore = LocalDataStore(app, currentUserId)
                    repository = LabelLensRepository(db = null, auth = null, localStore = localStore)
                    quotaManager = UsageQuotaManager(app, db = null, userId = currentUserId)
                } else {
                    val db = FirebaseFirestore.getInstance(databaseId)
                    repository = LabelLensRepository(db)
                    quotaManager = UsageQuotaManager(app, db, currentUserId)
                }
                LabelLensViewModel(
                    repository = repository,
                    decoder = GeminiLabelDecoder(),
                    quotaManager = quotaManager,
                    eventTracker = eventTracker,
                    currentUserId = currentUserId,
                    appContext = app
                )
            }
        }
    )

    val profilesState by viewModel.profilesState.collectAsStateWithLifecycle()
    val shelfState by viewModel.shelfState.collectAsStateWithLifecycle()
    val scansState by viewModel.scansState.collectAsStateWithLifecycle()
    val scanSession by viewModel.scanSession.collectAsStateWithLifecycle()
    val quotaState by viewModel.quotaState.collectAsStateWithLifecycle()
    val recoveryPrompt by viewModel.recoveryPrompt.collectAsStateWithLifecycle()
    val activeEngagementPrompt by viewModel.activeEngagementPrompt.collectAsStateWithLifecycle()
    val telemetrySummary by viewModel.telemetrySummary.collectAsStateWithLifecycle()
    val webVerifyState by viewModel.webVerifyState.collectAsStateWithLifecycle()
    val labelQaMessages by viewModel.labelQaMessages.collectAsStateWithLifecycle()
    val labelQaLoading by viewModel.labelQaLoading.collectAsStateWithLifecycle()
    val offlineTravelMode by viewModel.offlineTravelMode.collectAsStateWithLifecycle()
    val ocrScript by viewModel.ocrScript.collectAsStateWithLifecycle()
    val comparePair by viewModel.comparePair.collectAsStateWithLifecycle()
    val compareAnchor by viewModel.compareAnchor.collectAsStateWithLifecycle()
    val snackbarMsg by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    var showPlanSheet by rememberSaveable { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(snackbarMsg) {
        val msg = snackbarMsg
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    var currentTab by rememberSaveable { mutableStateOf(AppTab.SCAN) }
    var lastHandledNonce by rememberSaveable { mutableIntStateOf(0) }

    // Honor App Shortcut & Quick Settings Tile launches immediately
    LaunchedEffect(launchRequest.nonce) {
        if (launchRequest.nonce > lastHandledNonce) {
            lastHandledNonce = launchRequest.nonce
            currentTab = AppTab.SCAN
            viewModel.closeCompare()
            viewModel.dismissScanResult()
            if (launchRequest.forceOfflineMode) {
                viewModel.setOfflineTravelMode(true)
            }
        }
    }

    BackHandler(
        enabled = currentTab != AppTab.SCAN &&
            scanSession !is ScanSessionState.Decoded &&
            comparePair == null
    ) {
        currentTab = AppTab.SCAN
    }

    val activeProfiles = (profilesState as? UiState.Success)?.data ?: emptyList()
    val historyScans = (scansState as? UiState.Success)?.data ?: emptyList()

    Box(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!useNavigationRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            AppTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                val tabLabel = stringResource(tab.labelRes)
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.activeIcon else tab.inactiveIcon,
                                            contentDescription = tabLabel
                                        )
                                    },
                                    label = { Text(tabLabel) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("nav_${tab.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavigationRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            AppTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                val tabLabel = stringResource(tab.labelRes)
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.activeIcon else tab.inactiveIcon,
                                            contentDescription = tabLabel
                                        )
                                    },
                                    label = { Text(tabLabel) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("nav_${tab.route}")
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        AnimatedContent(
                            targetState = currentTab,
                            transitionSpec = {
                                fadeIn(tween(200)) togetherWith fadeOut(tween(150))
                            },
                            label = "tabTransition"
                        ) { tab ->
                            when (tab) {
                                AppTab.SCAN -> ScannerScreen(
                                    profiles = activeProfiles,
                                    scanSession = scanSession,
                                    quota = quotaState,
                                    offlineTravelMode = offlineTravelMode,
                                    ocrScript = ocrScript,
                                    compareAnchor = compareAnchor,
                                    onToggleOfflineMode = viewModel::setOfflineTravelMode,
                                    onSelectOcrScript = viewModel::setOcrScript,
                                    onEnableEcoLite = { viewModel.setEcoLiteMode(true) },
                                    onOpenPlanSheet = { showPlanSheet = true },
                                    onCancelCompareAnchor = viewModel::cancelCompareAnchor,
                                    onToggleProfile = viewModel::toggleProfileActive,
                                    onManageShieldClick = { currentTab = AppTab.SHIELD },
                                    onDecodeBitmap = viewModel::decodeImageLabel,
                                    onDecodeText = viewModel::decodeTextLabel,
                                    onLookupBarcode = viewModel::lookupBarcode,
                                    onDismissError = viewModel::dismissScanResult,
                                    onSignOutClick = {
                                        if (isLocalSession) {
                                            onExitLocalSession()
                                        } else {
                                            signOut(credentialManager = credentialManager, scope = scope)
                                        }
                                    }
                                )

                                AppTab.SHIELD -> FamilyShieldScreen(
                                    profilesState = profilesState,
                                    onSaveProfile = viewModel::saveProfile,
                                    onToggleActive = viewModel::toggleProfileActive,
                                    onDeleteProfile = viewModel::deleteProfile
                                )

                                AppTab.SHELF -> SkincareShelfScreen(
                                    shelfState = shelfState,
                                    onSaveProduct = viewModel::saveShelfProduct,
                                    onDeleteProduct = viewModel::deleteShelfProduct
                                )

                                AppTab.HISTORY -> ScanHistoryScreen(
                                    scansState = scansState,
                                    onOpenScan = viewModel::openHistoryScan,
                                    onCompareScans = viewModel::openCompare,
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onDeleteScan = viewModel::deleteScan
                                )
                            }
                        }
                    }
                }
            }
        }

        // Animated Slide-Up Full-Screen Scan Result Overlay
        val decodedState = scanSession as? ScanSessionState.Decoded
        AnimatedVisibility(
            visible = decodedState != null && comparePair == null,
            enter = slideInVertically(
                initialOffsetY = { it / 6 },
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
            ) + fadeIn(tween(220)),
            exit = slideOutVertically(
                targetOffsetY = { it / 6 },
                animationSpec = tween(180)
            ) + fadeOut(tween(180))
        ) {
            if (decodedState != null) {
                ScanResultScreen(
                    scan = decodedState.scan,
                    previewBitmap = decodedState.previewBitmap,
                    highlights = decodedState.highlights,
                    isOfflineScan = decodedState.isOfflineScan,
                    fromBarcode = decodedState.fromBarcode,
                    executionTier = decodedState.executionTier,
                    quota = quotaState,
                    webVerifyState = webVerifyState,
                    qaMessages = labelQaMessages,
                    qaLoading = labelQaLoading,
                    historyScans = historyScans,
                    shareText = viewModel.buildShareableCardText(decodedState.scan),
                    onClose = viewModel::dismissScanResult,
                    onToggleFavorite = { viewModel.toggleFavorite(decodedState.scan) },
                    onRename = { newName -> viewModel.renameScan(decodedState.scan, newName) },
                    onAddToShelf = { viewModel.addScannedProductToShelf(decodedState.scan) },
                    onUpgradeWithDeepAi = { viewModel.upgradeWithDeepAi(decodedState) },
                    onVerifyOnline = { viewModel.verifyCurrentScanOnline() },
                    onUnlockLiveSearch = { viewModel.openSearchRecoveryPrompt() },
                    onAskQuestion = { q, forceLocal -> viewModel.askLabelQuestion(q, forceLocal) },
                    onCompareWithScan = { other -> viewModel.openCompare(decodedState.scan, other) },
                    onArmCompareNextScan = {
                        currentTab = AppTab.SCAN
                        viewModel.armCompareWithNextScan(decodedState.scan)
                    },
                    onOpenSafeSwap = viewModel::openHistoryScan,
                    onVerdictShared = viewModel::recordVerdictCardShared
                )
            }
        }

        // Animated Side-by-Side Product Comparison Overlay
        val activeCompare = comparePair
        AnimatedVisibility(
            visible = activeCompare != null,
            enter = slideInVertically(
                initialOffsetY = { it / 6 },
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
            ) + fadeIn(tween(220)),
            exit = slideOutVertically(
                targetOffsetY = { it / 6 },
                animationSpec = tween(180)
            ) + fadeOut(tween(180))
        ) {
            if (activeCompare != null) {
                CompareScansScreen(
                    left = activeCompare.left,
                    right = activeCompare.right,
                    onClose = viewModel::closeCompare,
                    onOpenDetail = viewModel::openHistoryScan
                )
            }
        }

        // Stage 2 Smart Quota Recovery Sheet (on 100% exhaustion or 429 rate-limit)
        val activeRecovery = recoveryPrompt
        if (activeRecovery != null) {
            SmartQuotaRecoverySheet(
                request = activeRecovery,
                quota = quotaState,
                activeProfileCount = activeProfiles.count { it.active },
                onDismiss = viewModel::dismissRecoveryPrompt,
                onClaimGraceAndRetry = {
                    viewModel.claimGraceCredits()
                    viewModel.dismissRecoveryPrompt()
                    activeRecovery.onRetryCloud()
                },
                onEnableEcoAndRetry = {
                    viewModel.setEcoLiteMode(true)
                    viewModel.dismissRecoveryPrompt()
                    activeRecovery.onRetryCloud()
                },
                onRunLocalAlternative = {
                    viewModel.dismissRecoveryPrompt()
                    activeRecovery.onRunLocalAlternative()
                },
                onOpenByokSettings = {
                    viewModel.dismissRecoveryPrompt()
                    showPlanSheet = true
                }
            )
        }

        // AI Plan, Eco Lite Mode, Grace Credits, BYOK, & App Community Sheet
        if (showPlanSheet) {
            AiPlanAndByokSheet(
                quota = quotaState,
                activeProfileCount = activeProfiles.count { it.active },
                currentByokKey = viewModel.currentByokApiKey(),
                telemetrySummary = telemetrySummary,
                onDismiss = { showPlanSheet = false },
                onToggleEcoLite = viewModel::setEcoLiteMode,
                onClaimGraceCredits = viewModel::claimGraceCredits,
                onSaveByokKey = { key ->
                    viewModel.saveByokApiKey(key)
                    showPlanSheet = false
                },
                onClearByokKey = viewModel::clearByokApiKey,
                onShareApp = {
                    showPlanSheet = false
                    viewModel.triggerManualPrompt(EngagementPromptType.SHARE)
                },
                onRateApp = {
                    showPlanSheet = false
                    viewModel.triggerManualPrompt(EngagementPromptType.RATE)
                },
                onCheckUpdates = {
                    showPlanSheet = false
                    viewModel.triggerManualPrompt(EngagementPromptType.UPDATE)
                },
                onReplayOnboarding = {
                    showPlanSheet = false
                    onReplayOnboarding()
                }
            )
        }

        // Smart Minimal-Frequency Engagement Popup (Rate / Share / Update)
        val engagementPrompt = activeEngagementPrompt
        if (engagementPrompt != null && activeRecovery == null && !showPlanSheet) {
            EngagementPromptSheet(
                prompt = engagementPrompt,
                onAccept = { detail ->
                    viewModel.onEngagementPromptAccepted(engagementPrompt.type, detail)
                },
                onDismiss = {
                    viewModel.onEngagementPromptDismissed(engagementPrompt.type)
                },
                onOptOutForever = {
                    viewModel.onEngagementPromptOptOutForever(engagementPrompt.type)
                },
                onSubmitPrivateFeedback = { stars, comment ->
                    viewModel.onSubmitPrivateFeedback(stars, comment)
                }
            )
        }
    }
}
