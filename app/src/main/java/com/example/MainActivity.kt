package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import com.example.ui.components.CompactBottomNavigationBar
import com.example.ui.components.CompactNavItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.local.database.entities.FollowUpScheduleEntity
import com.example.data.model.PaymentStatus
import com.example.firebase.configureAppCheck
import com.example.firebase.signOutUser
import com.example.ui.CharmYarViewModel
import com.example.ui.DataState
import com.example.ui.components.ConflictResolutionDialog
import com.example.ui.navigation.AppRoute
import com.example.ui.screens.AiConsultantScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.BackupRestoreErrorDialog
import com.example.ui.screens.BackupRestorePreviewDialog
import com.example.ui.screens.BroadcastMediaScreen
import com.example.ui.screens.CatalogAndKnowledgeHubScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.FinanceAndSettingsScreen
import com.example.ui.screens.HtmlExportDialog
import com.example.ui.screens.settings.SettingsScreen
import com.example.ui.theme.CharmYarTheme
import com.example.ui.theme.atelierColors
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent BEFORE any UI, ViewModel, or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            CharmYarTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    CharmYarAppRoot()
                }
            }
        }
    }
}

@Composable
private fun CharmYarAppRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appContainer = remember(context) {
        (context.applicationContext as CharmYarApplication).container
    }
    val prefsRepo = appContainer.preferencesRepository
    val localModeEnabled by prefsRepo.localModeFlow.collectAsStateWithLifecycle(initialValue = false)

    val isFirebaseInitialized = remember(context) {
        FirebaseApp.getApps(context.applicationContext).isNotEmpty()
    }

    if (!isFirebaseInitialized) {
        key("local_device_mode") {
            AuthenticatedBotWorkspace(
                currentUserId = "local_device_mode",
                useLocalStore = true,
                onExitLocalMode = null
            )
        }
        return
    }

    val firebaseAuth = remember(isFirebaseInitialized) {
        if (isFirebaseInitialized) runCatching { Firebase.auth }.getOrNull() else null
    }

    if (firebaseAuth == null) {
        key("local_device_mode") {
            AuthenticatedBotWorkspace(
                currentUserId = "local_device_mode",
                useLocalStore = true,
                onExitLocalMode = null
            )
        }
        return
    }

    var currentUser by remember(firebaseAuth) {
        mutableStateOf(runCatching { firebaseAuth.currentUser }.getOrNull())
    }

    DisposableEffect(firebaseAuth) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = runCatching { auth.currentUser }.getOrNull()
        }
        runCatching { firebaseAuth.addAuthStateListener(listener) }
        onDispose {
            runCatching { firebaseAuth.removeAuthStateListener(listener) }
        }
    }

    val activeUser = currentUser
    when {
        activeUser != null -> {
            val uid = activeUser.uid
            key(uid) {
                AuthenticatedBotWorkspace(
                    currentUserId = uid,
                    useLocalStore = false,
                    onExitLocalMode = null
                )
            }
        }
        localModeEnabled -> {
            key("local_device_mode") {
                AuthenticatedBotWorkspace(
                    currentUserId = "local_device_mode",
                    useLocalStore = true,
                    onExitLocalMode = {
                        scope.launch { prefsRepo.setLocalModeEnabled(false) }
                    }
                )
            }
        }
        else -> {
            AuthScreen(
                onAuthSuccess = {
                    scope.launch { prefsRepo.setLocalModeEnabled(false) }
                    currentUser = runCatching { firebaseAuth.currentUser }.getOrNull()
                },
                onContinueLocal = {
                    scope.launch { prefsRepo.setLocalModeEnabled(true) }
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedBotWorkspace(
    currentUserId: String,
    useLocalStore: Boolean = false,
    onExitLocalMode: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val appContainer = remember(context) {
        (context.applicationContext as CharmYarApplication).container
    }

    LaunchedEffect(useLocalStore) {
        appContainer.setActiveStoreMode(useLocalStore)
    }

    val viewModel: CharmYarViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                appContainer.setActiveStoreMode(useLocalStore)
                CharmYarViewModel(
                    appContext = context.applicationContext,
                    appContainer = appContainer,
                    offlineShopRepository = appContainer.offlineFirstShopRepository,
                    shopRepository = appContainer.offlineFirstShopRepository
                )
            }
        }
    )

    // Runtime notification permission for Android 13+ background polling foreground service
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.setLiveAutoPolling(true)
    }

    val toggleLivePollingWithPermission: (Boolean) -> Unit = { enable ->
        if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                viewModel.setLiveAutoPolling(true)
            } else {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            viewModel.setLiveAutoPolling(enable)
        }
    }

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startVoiceRecording()
        }
    }

    val startVoiceTrainingWithPermission: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.startVoiceRecording()
        } else {
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.ensureDefaultKnowledgeFolders()
    }

    // SAF JSON Backup & Restore launchers (ZERO storage permissions)
    val backupExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            viewModel.exportBackupToUri(uri)
        }
    }

    val backupRestoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.prepareBackupRestorePreviewFromUri(uri)
        }
    }

    val productsState by viewModel.productsState.collectAsStateWithLifecycle()
    val autoRepliesState by viewModel.autoRepliesState.collectAsStateWithLifecycle()
    val paymentLinksState by viewModel.paymentLinksState.collectAsStateWithLifecycle()
    val broadcastsState by viewModel.broadcastsState.collectAsStateWithLifecycle()
    val contactsState by viewModel.contactsState.collectAsStateWithLifecycle()
    val botSettings by viewModel.botSettings.collectAsStateWithLifecycle()
    val aiTrainingItems by viewModel.aiTrainingItems.collectAsStateWithLifecycle()
    val messageTemplates by viewModel.messageTemplates.collectAsStateWithLifecycle()
    val contentDrafts by viewModel.contentDrafts.collectAsStateWithLifecycle()
    val studioPostState by viewModel.studioPostState.collectAsStateWithLifecycle()
    val studioImageState by viewModel.studioImageState.collectAsStateWithLifecycle()
    val crmThreads by viewModel.crmThreads.collectAsStateWithLifecycle()
    val pendingChannelProducts by viewModel.pendingChannelProducts.collectAsStateWithLifecycle()
    val customerAnalysisMap by viewModel.customerAnalysisMap.collectAsStateWithLifecycle()
    val customerNeedProfiles by viewModel.customerNeedProfiles.collectAsStateWithLifecycle()
    val customersMap by viewModel.customersMap.collectAsStateWithLifecycle()
    val ordersList by viewModel.ordersList.collectAsStateWithLifecycle()
    val financialEvents by viewModel.financialEvents.collectAsStateWithLifecycle()
    val crmMetaMap by viewModel.crmMetaMap.collectAsStateWithLifecycle()
    val followUpSchedulesMap by viewModel.followUpSchedulesMap.collectAsStateWithLifecycle()
    val isLiveAutoResponderActive by viewModel.isLiveAutoResponderActive.collectAsStateWithLifecycle()
    val pollingServiceState by viewModel.pollingServiceState.collectAsStateWithLifecycle()
    val broadcastState by viewModel.broadcastState.collectAsStateWithLifecycle()
    val isRecordingVoice by viewModel.isRecordingVoice.collectAsStateWithLifecycle()
    val recordedVoicePreviewPath by viewModel.recordedVoicePreviewPath.collectAsStateWithLifecycle()
    val playingAudioKey by viewModel.playingAudioKey.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val isFetchingUpdates by viewModel.isFetchingUpdates.collectAsStateWithLifecycle()
    val webhookStatus by viewModel.webhookStatus.collectAsStateWithLifecycle()
    val aiMessages by viewModel.aiMessages.collectAsStateWithLifecycle()
    val aiStreamState by viewModel.aiStreamState.collectAsStateWithLifecycle()
    val generatedCaption by viewModel.generatedCaption.collectAsStateWithLifecycle()
    val voiceDispatchLogs by viewModel.voiceDispatchLogs.collectAsStateWithLifecycle()
    val dynamicGeminiTtsModels by viewModel.dynamicGeminiTtsModels.collectAsStateWithLifecycle()
    val isLoadingGeminiTtsModels by viewModel.isLoadingGeminiTtsModels.collectAsStateWithLifecycle()
    val knowledgeFolders by viewModel.knowledgeFolders.collectAsStateWithLifecycle()
    val folderedKnowledgeEntries by viewModel.folderedKnowledgeEntries.collectAsStateWithLifecycle()
    val knowledgeLastStatus by viewModel.knowledgeLastStatus.collectAsStateWithLifecycle()
    val channelStatuses by viewModel.channelStatuses.collectAsStateWithLifecycle()
    val channelLogs by viewModel.channelLogs.collectAsStateWithLifecycle()
    val channelPublishLogs by viewModel.channelPublishLogs.collectAsStateWithLifecycle()
    val scheduledChannelPosts by viewModel.scheduledChannelPosts.collectAsStateWithLifecycle()
    val managedGroups by viewModel.managedGroups.collectAsStateWithLifecycle()
    val definedGroupAdmins by viewModel.definedGroupAdmins.collectAsStateWithLifecycle()
    val pendingGroupLearnings by viewModel.pendingGroupLearnings.collectAsStateWithLifecycle()
    val cachedImageModels by viewModel.cachedImageModels.collectAsStateWithLifecycle()
    val isLoadingImageModels by viewModel.isLoadingImageModels.collectAsStateWithLifecycle()
    val imageModelsError by viewModel.imageModelsError.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusyAction.collectAsStateWithLifecycle()
    val pendingBackupRestorePreview by viewModel.pendingBackupRestorePreview.collectAsStateWithLifecycle()
    val backupRestoreError by viewModel.backupRestoreError.collectAsStateWithLifecycle()
    val knowledgeSyncStatuses by viewModel.knowledgeSyncStatuses.collectAsStateWithLifecycle()
    val pendingKnowledgeSyncCount by viewModel.pendingKnowledgeSyncCount.collectAsStateWithLifecycle()
    val serverStatsState by viewModel.serverStatsState.collectAsStateWithLifecycle()
    val serverOrdersState by viewModel.serverOrdersState.collectAsStateWithLifecycle()
    val activeResponderBanner by viewModel.activeResponderBanner.collectAsStateWithLifecycle()
    val serverSyncState by viewModel.serverSyncState.collectAsStateWithLifecycle()
    val syncOutboxPendingCount by viewModel.syncOutboxPendingCount.collectAsStateWithLifecycle()
    val unresolvedSyncConflicts by viewModel.unresolvedSyncConflicts.collectAsStateWithLifecycle()
    val isServerSyncing by viewModel.isServerSyncing.collectAsStateWithLifecycle()

    val products = (productsState as? DataState.Success)?.data.orEmpty()
    val autoReplies = (autoRepliesState as? DataState.Success)?.data.orEmpty()
    val paymentLinks = (paymentLinksState as? DataState.Success)?.data.orEmpty()
    val broadcasts = (broadcastsState as? DataState.Success)?.data.orEmpty()
    val contacts = (contactsState as? DataState.Success)?.data.orEmpty()

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val activeRoute = AppRoute.fromRoute(backStackEntry?.destination?.route)

    val navigateToTopLevel: (AppRoute) -> Unit = remember(navController) {
        { destination ->
            navController.navigate(destination.route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    var showConflictDialog by rememberSaveable { mutableStateOf(false) }
    var showHtmlDialog by rememberSaveable { mutableStateOf(false) }
    var exportedHtml by remember { mutableStateOf("") }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    val firstStreamError = listOf(
        productsState, autoRepliesState, paymentLinksState, broadcastsState, contactsState
    ).filterIsInstance<DataState.Error>().firstOrNull()?.message

    LaunchedEffect(firstStreamError) {
        if (!firstStreamError.isNullOrBlank()) {
            snackbarHostState.showSnackbar(firstStreamError)
        }
    }

    val badgeCountFor: (AppRoute) -> Int = { route ->
        when (route) {
            AppRoute.Home -> unresolvedSyncConflicts.size
            AppRoute.Chats -> crmThreads.count { it.isUnread }.takeIf { it > 0 } ?: crmThreads.size
            AppRoute.CatalogKnowledge -> pendingChannelProducts.size.takeIf { it > 0 } ?: products.size
            AppRoute.Orders -> {
                val pendingReceipts = financialEvents.count {
                    it.financeStatus == FinancialEventEntity.STATUS_AWAITING_RECEIPT_APPROVAL
                }
                if (pendingReceipts > 0) pendingReceipts else paymentLinks.count { it.statusEnum() == PaymentStatus.PENDING }
            }
            AppRoute.Settings -> 0
        }
    }

    val signOutAction: (() -> Unit)? = if (useLocalStore) {
        onExitLocalMode
    } else {
        { signOutUser(credentialManager, scope) }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // Responsive Atelier Shell: Phone (<600dp) CompactBottomNavigationBar, Tablet/Foldable (>=600dp) NavigationRail + max 720dp pane
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = if (activeRoute == AppRoute.Home) {
                                botSettings.shopName.ifBlank { stringResource(R.string.app_name) }
                            } else {
                                stringResource(activeRoute.topBarTitleRes)
                            },
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    actions = {
                        IconButton(
                            onClick = {
                                exportedHtml = viewModel.buildHtmlReport()
                                showHtmlDialog = true
                            },
                            modifier = Modifier.testTag("topbar_html_export_btn")
                        ) {
                            Icon(Icons.Default.Code, contentDescription = stringResource(R.string.export_html))
                        }
                        IconButton(
                            onClick = { navigateToTopLevel(AppRoute.Settings) },
                            modifier = Modifier.testTag("topbar_bot_settings_btn")
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.bot_settings))
                        }
                    }
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    val navItems = AppRoute.topLevelTabs.map { dest ->
                        CompactNavItem(
                            id = dest.route,
                            label = stringResource(dest.labelRes),
                            icon = dest.icon,
                            badgeCount = badgeCountFor(dest),
                            testTag = dest.testTag
                        )
                    }
                    CompactBottomNavigationBar(
                        items = navItems,
                        selectedId = activeRoute.route,
                        onSelect = { routeId ->
                            navigateToTopLevel(AppRoute.fromRoute(routeId))
                        }
                    )
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        AppRoute.topLevelTabs.forEach { dest ->
                            val count = badgeCountFor(dest)
                            NavigationRailItem(
                                selected = activeRoute == dest,
                                onClick = { navigateToTopLevel(dest) },
                                icon = {
                                    NavTabIconWithBadge(
                                        dest = dest,
                                        count = count
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(dest.labelRes),
                                        style = MaterialTheme.typography.labelSmall,
                                        softWrap = true,
                                        maxLines = 2,
                                        overflow = TextOverflow.Visible
                                    )
                                },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val paneModifier = if (useNavRail) {
                        Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp)
                            .fillMaxSize()
                    } else {
                        Modifier.fillMaxSize()
                    }

                    NavHost(
                        navController = navController,
                        startDestination = AppRoute.Home.route,
                        modifier = paneModifier
                    ) {
                        composable(AppRoute.Home.route) {
                            DashboardScreen(
                                settings = botSettings,
                                products = products,
                                autoReplies = autoReplies,
                                paymentLinks = paymentLinks,
                                broadcasts = broadcasts,
                                contacts = contacts,
                                crmThreads = crmThreads,
                                pendingChannelProductsCount = pendingChannelProducts.size,
                                isLiveAutoResponderActive = isLiveAutoResponderActive,
                                isBusy = isBusy,
                                onToggleLiveAutoResponder = toggleLivePollingWithPermission,
                                onToggleBotModule = { aiAuto, autoVoice, customRules, smartPhoto, inlineBtns, autoPay, autoChannel ->
                                    viewModel.toggleBotModuleStatus(
                                        aiAutoAssistEnabled = aiAuto,
                                        autoVoiceReplyEnabled = autoVoice,
                                        customRulesEnabled = customRules,
                                        smartCatalogPhotoReplyEnabled = smartPhoto,
                                        inlineButtonsEnabled = inlineBtns,
                                        autoSendPaymentInfoEnabled = autoPay,
                                        autoImportChannelProductsEnabled = autoChannel
                                    )
                                },
                                onFetchUpdatesNow = { viewModel.fetchBaleUpdates(autoRespondMatches = true) },
                                onOpenSettings = { navigateToTopLevel(AppRoute.Settings) },
                                onOpenHtmlExport = {
                                    exportedHtml = viewModel.buildHtmlReport()
                                    showHtmlDialog = true
                                },
                                onSeedTemplates = { viewModel.seedStarterTemplates() },
                                onNavigateToRoute = navigateToTopLevel,
                                onSignOut = signOutAction,
                                serverStatsState = serverStatsState,
                                onRefreshServerStats = { viewModel.refreshServerStatsAndOrders() },
                                activeResponderBanner = activeResponderBanner,
                                serverSyncState = serverSyncState,
                                syncOutboxPendingCount = syncOutboxPendingCount,
                                unresolvedConflicts = unresolvedSyncConflicts,
                                isServerSyncing = isServerSyncing,
                                onSyncServerNow = { viewModel.syncServerNow() },
                                onOpenConflictsDialog = { showConflictDialog = true }
                            )
                        }

                        composable(AppRoute.Chats.route) {
                            BroadcastMediaScreen(
                                contacts = contacts,
                                broadcasts = broadcasts,
                                products = products,
                                crmThreads = crmThreads,
                                customerAnalysisMap = customerAnalysisMap,
                                pollingServiceState = pollingServiceState,
                                broadcastState = broadcastState,
                                broadcastRateLimitMs = botSettings.broadcastRateLimitMs,
                                isFetchingUpdates = isFetchingUpdates,
                                isLiveAutoResponderActive = isLiveAutoResponderActive,
                                isRecordingVoice = isRecordingVoice,
                                recordedVoicePreviewPath = recordedVoicePreviewPath,
                                playingAudioKey = playingAudioKey,
                                isBusy = isBusy,
                                onSetLiveAutoPolling = toggleLivePollingWithPermission,
                                onLaunchBroadcast = { title, text, seg, extra, uri, url, payUrl, voiceFile, rateMs ->
                                    viewModel.launchBroadcast(title, text, seg, extra, uri, url, payUrl, voiceFile, rateMs)
                                },
                                onUpdateBroadcastRateLimit = { viewModel.updateBroadcastRateLimit(it) },
                                onPauseBroadcast = { viewModel.pauseBroadcast() },
                                onResumeBroadcast = { viewModel.resumeBroadcast() },
                                onCancelBroadcast = { viewModel.cancelBroadcast() },
                                onFetchUpdates = { autoRespond -> viewModel.fetchBaleUpdates(autoRespond) },
                                onToggleStar = { viewModel.toggleThreadStar(it) },
                                onMarkRead = { chatId, epoch -> viewModel.markThreadRead(chatId, epoch) },
                                onMarkUnread = { viewModel.markThreadUnread(it) },
                                onSendCrmReply = { chatId, name, user, text, prod, uri ->
                                    viewModel.sendTextWithProductPhotoToBale(chatId, name, user, text, prod, uri)
                                },
                                onAiReplyToCustomer = { msg, voice ->
                                    viewModel.generateAndSendAiReplyToCustomer(msg, alsoSendVoice = voice)
                                },
                                onAnalyzeCrmThread = { viewModel.analyzeCrmThread(it) },
                                onStartVoiceRecording = { viewModel.startVoiceRecording() },
                                onStopVoiceRecordingForPreview = { viewModel.stopVoiceRecordingForPreview() },
                                onSendVoicePreview = { chatId, name, user, caption ->
                                    viewModel.sendRecordedVoicePreviewToBale(chatId, name, user, caption)
                                },
                                onDiscardVoicePreview = { viewModel.discardVoicePreview() },
                                onCancelVoiceRecording = { viewModel.cancelVoiceRecording() },
                                onTogglePlayAudio = { key, src -> viewModel.togglePlayAudio(key, src) },
                                onAddContact = { viewModel.addContact(it) },
                                onDeleteContact = { viewModel.deleteContact(it) },
                                onCheckChannelMembers = { viewModel.checkChannelMembersCount(it) },
                                customerNeedProfiles = customerNeedProfiles,
                                onSaveCustomerNeedProfile = { chatId, recipient, gender, age, prodType, usage, priority, color, size, carry, budget, neededBy ->
                                    viewModel.saveManualCustomerNeedProfile(
                                        chatId = chatId,
                                        recipient = recipient,
                                        consumerGender = gender,
                                        ageGroup = age,
                                        productType = prodType,
                                        usage = usage,
                                        priority = priority,
                                        colorAndMatching = color,
                                        sizeAndFootWidth = size,
                                        carrySize = carry,
                                        budget = budget,
                                        neededBy = neededBy
                                    )
                                },
                                customersMap = customersMap,
                                crmMetaMap = crmMetaMap,
                                followUpSchedulesMap = followUpSchedulesMap,
                                onSaveCrmMeta = { chatId, stage, hotness, notes, birthdayOptIn ->
                                    viewModel.saveCrmMeta(chatId, stage, hotness, notes, birthdayOptIn)
                                },
                                onStopFollowUp = { chatId ->
                                    viewModel.stopFollowUpManually(chatId)
                                },
                                aiConsultantContent = {
                                    AiConsultantScreen(
                                        messages = aiMessages,
                                        streamState = aiStreamState,
                                        contacts = contacts,
                                        crmThreads = crmThreads,
                                        products = products,
                                        trainingItems = aiTrainingItems,
                                        onSendPrompt = { prompt, uri -> viewModel.sendAiConsultationMessage(prompt, uri) },
                                        onExpandResponse = { viewModel.expandAiResponse(it) },
                                        onRunSellerCoaching = { viewModel.runSellerSalesCoaching() },
                                        onSpeakAdvice = { viewModel.speakAiText(it) },
                                        onSendVoiceAdviceToBale = { chatId, name, user, text ->
                                            viewModel.sendAiTextAsVoiceToBale(chatId, name, user, text)
                                        },
                                        onSendTextWithPhotoToBale = { chatId, name, user, text, prod, uri ->
                                            viewModel.sendTextWithProductPhotoToBale(chatId, name, user, text, prod, uri)
                                        },
                                        onSaveAsAutoReply = { title, kw, reply ->
                                            viewModel.saveAiResponseAsAutoReply(title, kw, reply)
                                        },
                                        onSaveTrainingItem = { viewModel.saveAiTrainingItem(it) },
                                        onToggleTrainingItem = { id, en -> viewModel.toggleAiTrainingItem(id, en) },
                                        onDeleteTrainingItem = { viewModel.deleteAiTrainingItem(it) },
                                        onClearChat = { viewModel.clearAiChat() },
                                        playingAudioKey = playingAudioKey,
                                        knowledgeSyncStatuses = knowledgeSyncStatuses,
                                        onSyncAllToServer = { viewModel.syncAllKnowledgeToServer() }
                                    )
                                }
                            )
                        }

                        composable(AppRoute.CatalogKnowledge.route) {
                            CatalogAndKnowledgeHubScreen(
                                productsState = productsState,
                                products = products,
                                contacts = contacts,
                                botSettings = botSettings,
                                pendingChannelProducts = pendingChannelProducts,
                                generatedCaption = generatedCaption,
                                isBusy = isBusy,
                                isLiveAutoResponderActive = isLiveAutoResponderActive,
                                rules = autoReplies,
                                templates = messageTemplates,
                                contentDrafts = contentDrafts,
                                studioPostState = studioPostState,
                                studioImageState = studioImageState,
                                channelStatuses = channelStatuses,
                                channelLogs = channelLogs,
                                channelPublishLogs = channelPublishLogs,
                                scheduledChannelPosts = scheduledChannelPosts,
                                knowledgeFolders = knowledgeFolders,
                                folderedKnowledgeEntries = folderedKnowledgeEntries,
                                knowledgeLastStatus = knowledgeLastStatus,
                                isRecordingKnowledgeVoice = isRecordingVoice,
                                knowledgeSyncStatuses = knowledgeSyncStatuses,
                                pendingKnowledgeSyncCount = pendingKnowledgeSyncCount,
                                onRetryProducts = { viewModel.seedStarterTemplates() },
                                onToggleLiveAutoResponder = toggleLivePollingWithPermission,
                                onUpdateAutoReplyToggles = { custom, catalog, buttons, payment ->
                                    viewModel.updateAutoReplyBehaviorToggles(
                                        customRulesEnabled = custom,
                                        smartCatalogPhotoReplyEnabled = catalog,
                                        inlineButtonsEnabled = buttons,
                                        autoSendPaymentInfoEnabled = payment
                                    )
                                },
                                onSaveProduct = { viewModel.saveProduct(it) },
                                onDeleteProduct = { viewModel.deleteProduct(it) },
                                onGenerateCaption = { viewModel.generateCaptionForProduct(it) },
                                onClearCaption = { viewModel.clearGeneratedCaption() },
                                onSendToBale = { prod, chatId -> viewModel.sendProductCardToBale(prod, chatId) },
                                onSyncWebsiteApi = { url, key, secret ->
                                    viewModel.syncCatalogFromWebsiteApi(url, key, secret)
                                },
                                onAttachProductPhoto = { prod, uri ->
                                    viewModel.attachProductPhotoFromUri(prod, uri)
                                },
                                onSeedSampleProducts = { viewModel.seedStarterTemplates() },
                                onSaveProductSourceChannels = { raw, enabled ->
                                    viewModel.saveProductSourceChannels(raw, enabled)
                                },
                                onVerifyBaleChannel = { ch, cb ->
                                    viewModel.verifyBaleChannelAccess(ch, cb)
                                },
                                onScanBaleChannelsNow = { viewModel.scanBaleChannelsForProducts() },
                                onRefreshChannelAdminStatuses = { viewModel.refreshChannelAdminStatuses() },
                                onExtractFromChannelPost = { ch, text, uri ->
                                    viewModel.extractProductFromPastedChannelPost(ch, text, uri)
                                },
                                onApprovePendingProduct = { draft, edited ->
                                    viewModel.approvePendingChannelProduct(draft, edited)
                                },
                                onApproveAllPendingProducts = { viewModel.approveAllPendingChannelProducts() },
                                onRejectPendingProduct = { viewModel.rejectPendingChannelProduct(it) },
                                onPublishProductToChannel = { prod, channel, caption, btns ->
                                    viewModel.publishProductToChannel(prod, channel, caption, btns)
                                },
                                onScheduleProductToChannel = { prod, channel, caption, btns, schedMs ->
                                    viewModel.scheduleProductToChannel(prod, channel, caption, btns, schedMs)
                                },
                                onCancelScheduledChannelPost = { postId ->
                                    viewModel.cancelScheduledChannelPost(postId)
                                },
                                onIngestKnowledgeText = { txt, folderId ->
                                    viewModel.ingestKnowledgeText(txt, folderId)
                                },
                                onStartKnowledgeVoice = startVoiceTrainingWithPermission,
                                onStopKnowledgeVoice = { folderId ->
                                    viewModel.stopVoiceRecordingAndIngestKnowledge(folderId)
                                },
                                onCancelKnowledgeVoice = { viewModel.cancelVoiceRecording() },
                                onCreateKnowledgeFolder = { viewModel.createKnowledgeFolder(it) },
                                onEditKnowledgeItem = { id, title, content, folderId, kw ->
                                    viewModel.editKnowledgeItem(id, title, content, folderId, kw)
                                },
                                onMoveKnowledgeItem = { id, folderId ->
                                    viewModel.moveKnowledgeItem(id, folderId)
                                },
                                onToggleKnowledgeItem = { id, en ->
                                    viewModel.toggleKnowledgeItem(id, en)
                                },
                                onDeleteKnowledgeItem = { viewModel.deleteKnowledgeItem(it) },
                                onSyncAllKnowledgeToServer = { viewModel.syncAllKnowledgeToServer() },
                                onSaveRule = { viewModel.saveAutoReply(it) },
                                onToggleRule = { id, active -> viewModel.toggleAutoReply(id, active) },
                                onDeleteRule = { viewModel.deleteAutoReply(it) },
                                onTestMessage = { msg -> viewModel.testAutoReplyInput(msg) },
                                onSaveTemplate = { viewModel.saveMessageTemplate(it) },
                                onDeleteTemplate = { viewModel.deleteMessageTemplate(it) },
                                onGenerateStudioPost = { tpl, tone, topic, prod ->
                                    viewModel.generateStudioPost(tpl, tone, topic, prod)
                                },
                                onGenerateStudioImage = { prompt, style ->
                                    viewModel.generateStudioImage(prompt, style)
                                },
                                onClearStudioImage = { viewModel.clearStudioImage() },
                                onSaveContentDraft = { viewModel.saveContentDraft(it) },
                                onDeleteContentDraft = { viewModel.deleteContentDraft(it) },
                                onReportAiContent = { viewModel.reportAiContentIssue(it) },
                                onPublishStudioToBale = { chatId, title, body, isAi, isFlagged, bitmap, draftId ->
                                    viewModel.publishStudioContentToBale(
                                        targetChatId = chatId,
                                        title = title,
                                        body = body,
                                        isAiGenerated = isAi,
                                        isFlaggedOrReported = isFlagged,
                                        posterBitmap = bitmap,
                                        draftIdToMarkPublished = draftId
                                    )
                                }
                            )
                        }

                        composable(AppRoute.Orders.route) {
                            FinanceAndSettingsScreen(
                                links = paymentLinks,
                                products = products,
                                contacts = contacts,
                                crmThreads = crmThreads,
                                settings = botSettings,
                                isBusy = isBusy,
                                onCreateLink = { viewModel.createPaymentLink(it) },
                                onMarkStatus = { id, st -> viewModel.markPaymentStatus(id, st) },
                                onAdvanceOrderStatus = { order, target, postal ->
                                    viewModel.advanceOrderStatus(order, target, postal)
                                },
                                onDeleteLink = { viewModel.deletePaymentLink(it) },
                                onSendToBale = { viewModel.sendPaymentToBale(it) },
                                onOpenBotSettings = { navigateToTopLevel(AppRoute.Settings) },
                                financialEvents = financialEvents,
                                orders = ordersList,
                                customersMap = customersMap,
                                onChangeFinancialEventStatus = { eventId, newStatus ->
                                    viewModel.updateFinancialEventStatus(eventId, newStatus)
                                },
                                onApproveReceipt = { ev ->
                                    viewModel.approveReceiptAndMarkPaid(ev)
                                },
                                onRejectReceipt = { ev, reason ->
                                    viewModel.rejectReceipt(ev, reason)
                                },
                                serverOrdersState = serverOrdersState,
                                onRefreshServerOrders = { viewModel.refreshServerStatsAndOrders() }
                            )
                        }

                        composable(AppRoute.Settings.route) {
                            SettingsScreen(
                                settings = botSettings,
                                webhookStatus = webhookStatus,
                                pollingState = pollingServiceState,
                                channelStatuses = channelStatuses,
                                paymentLinks = paymentLinks,
                                productsCount = products.size,
                                contactsCount = contacts.size,
                                activeFollowUpCount = followUpSchedulesMap.values.count { it.status == FollowUpScheduleEntity.STATUS_ACTIVE },
                                pendingFinancialCount = financialEvents.count { it.financeStatus != FinancialEventEntity.STATUS_PAID },
                                knowledgeFolders = knowledgeFolders,
                                knowledgeEntries = folderedKnowledgeEntries,
                                knowledgeLastStatus = knowledgeLastStatus,
                                dynamicGeminiTtsModels = dynamicGeminiTtsModels,
                                isLoadingGeminiTtsModels = isLoadingGeminiTtsModels,
                                voiceDispatchLogs = voiceDispatchLogs,
                                cachedImageModels = cachedImageModels,
                                isLoadingImageModels = isLoadingImageModels,
                                imageModelsError = imageModelsError,
                                isSignedInCloud = !useLocalStore,
                                isBusy = isBusy,
                                onClose = null,
                                onSaveSettings = { updated, verify, clearedSecrets ->
                                    viewModel.saveBotSettings(updated, verify, clearedSecrets)
                                },
                                onToggleLivePolling = toggleLivePollingWithPermission,
                                onRegisterCommands = { viewModel.registerDefaultBaleCommands() },
                                onRefreshWebhook = { viewModel.refreshWebhookInfo() },
                                onUpdateWebhook = { url -> viewModel.updateWebhook(url) },
                                onVerifyChannel = { ch, cb -> viewModel.verifyBaleChannelAccess(ch, cb) },
                                onTestAiConnection = { url, key, model, provider, cb ->
                                    viewModel.testGapGptConnection(url, key, model, provider, cb)
                                },
                                onRefreshGeminiTtsModels = { viewModel.refreshGeminiTtsModels() },
                                onPreviewTtsVoice = { cfg, cb ->
                                    viewModel.previewTtsVoice(draftTts = cfg, onStatus = cb)
                                },
                                onSaveDefaultTtsConfig = { cfg ->
                                    viewModel.saveDefaultTtsConfig(cfg)
                                },
                                onRefreshImageModels = { cb ->
                                    viewModel.refreshAvailableImageModels(onResult = cb)
                                },
                                onSaveImageModel = { modelId ->
                                    viewModel.saveSelectedImageModel(modelId)
                                },
                                onTestGatewayLink = { url, cb ->
                                    viewModel.testGatewayLink(url, cb)
                                },
                                onSaveNeedsDiscoverySettings = { cfg ->
                                    viewModel.saveNeedsDiscoverySettings(cfg)
                                },
                                onSaveFollowUpSettings = { cfg ->
                                    viewModel.saveFollowUpSettings(cfg)
                                },
                                onIngestKnowledgeText = { txt, folderId ->
                                    viewModel.ingestKnowledgeText(txt, folderId)
                                },
                                onExportJsonBackup = {
                                    backupExportLauncher.launch("charmyar-bale-backup.json")
                                },
                                onRestoreJsonBackup = {
                                    backupRestoreLauncher.launch(arrayOf("application/json", "*/*"))
                                },
                                onOpenHtmlExport = {
                                    exportedHtml = viewModel.buildHtmlReport()
                                    showHtmlDialog = true
                                },
                                onTriggerCloudSync = { viewModel.triggerCloudSync() },
                                onSaveChannelPostTemplateConfig = { cfg ->
                                    viewModel.saveChannelPostTemplateConfig(cfg)
                                },
                                managedGroups = managedGroups,
                                definedGroupAdmins = definedGroupAdmins,
                                pendingGroupLearnings = pendingGroupLearnings,
                                onAddOrUpdateManagedGroup = { id, title, mode, auth, learning ->
                                    viewModel.addOrUpdateManagedGroup(id, title, mode, auth, learning)
                                },
                                onSetManagedGroupMode = { id, mode, auth ->
                                    viewModel.setManagedGroupMode(id, mode, auth)
                                },
                                onSetManagedGroupLearning = { id, enabled ->
                                    viewModel.setManagedGroupLearningEnabled(id, enabled)
                                },
                                onRemoveManagedGroup = { id ->
                                    viewModel.removeManagedGroup(id)
                                },
                                onAddGroupAdmin = { ident, name ->
                                    viewModel.addDefinedGroupAdmin(ident, name)
                                },
                                onRemoveGroupAdmin = { adminId ->
                                    viewModel.removeDefinedGroupAdmin(adminId)
                                },
                                onApproveGroupLearning = { learningId ->
                                    viewModel.approvePendingGroupLearning(learningId)
                                },
                                onRejectGroupLearning = { learningId ->
                                    viewModel.rejectPendingGroupLearning(learningId)
                                },
                                pendingKnowledgeSyncCount = pendingKnowledgeSyncCount,
                                onTestServerConnection = { url, key, cb ->
                                    viewModel.testBotServerConnection(url, key, cb)
                                },
                                activeResponderBanner = activeResponderBanner,
                                onSelectResponderMode = { mode -> viewModel.setResponderMode(mode) },
                                serverSyncState = serverSyncState,
                                syncOutboxPendingCount = syncOutboxPendingCount,
                                unresolvedConflicts = unresolvedSyncConflicts,
                                isServerSyncing = isServerSyncing,
                                onSyncServerNow = { viewModel.syncServerNow() },
                                onSyncAllSnapshotToServer = { viewModel.syncAllSnapshotToServer() },
                                onOpenConflictsDialog = { showConflictDialog = true },
                                onSignOut = signOutAction
                            )
                        }
                    }
                }
            }
        }
    }

    if (showConflictDialog) {
        ConflictResolutionDialog(
            conflicts = unresolvedSyncConflicts,
            onKeepPhone = { viewModel.resolveConflictKeepPhone(it) },
            onUseServer = { viewModel.resolveConflictUseServer(it) },
            onDismiss = { showConflictDialog = false }
        )
    }

    if (showHtmlDialog) {
        HtmlExportDialog(
            htmlContent = exportedHtml,
            onDismiss = { showHtmlDialog = false },
            onCopied = {
                showHtmlDialog = false
            }
        )
    }

    pendingBackupRestorePreview?.let { preview ->
        BackupRestorePreviewDialog(
            preview = preview,
            isBusy = isBusy,
            onConfirm = { viewModel.confirmPendingBackupRestore() },
            onDismiss = { viewModel.dismissPendingBackupRestore() }
        )
    }

    backupRestoreError?.let { errorMessage ->
        BackupRestoreErrorDialog(
            errorMessage = errorMessage,
            onDismiss = { viewModel.clearBackupRestoreError() }
        )
    }
}

@Composable
private fun NavTabIconWithBadge(
    dest: AppRoute,
    count: Int
) {
    val label = stringResource(dest.labelRes)
    val badgeRed = MaterialTheme.atelierColors.navBadgeRed
    if (count > 0) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = badgeRed,
                    contentColor = Color.White
                ) {
                    Text(
                        text = if (count > 99) "99+" else count.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        ) {
            Icon(dest.icon, contentDescription = label)
        }
    } else {
        Icon(dest.icon, contentDescription = label)
    }
}
