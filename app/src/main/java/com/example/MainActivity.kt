package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.local.BotPreferencesRepository
import com.example.data.remote.BaleBotService
import com.example.data.repository.LeatherAiRepository
import com.example.data.repository.LocalShopRepository
import com.example.data.repository.ShopRepository
import com.example.firebase.configureAppCheck
import com.example.firebase.signOutUser
import com.example.ui.CharmYarViewModel
import com.example.ui.DataState
import com.example.ui.screens.AiConsultantScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.AutoReplyScreen
import com.example.ui.screens.BotSettingsDialog
import com.example.ui.screens.BroadcastMediaScreen
import com.example.ui.screens.CatalogScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.HtmlExportDialog
import com.example.ui.screens.PaymentsScreen
import com.example.ui.theme.CharmYarTheme
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

private data class NavDestination(
    val index: Int,
    val labelRes: Int,
    val icon: ImageVector,
    val tag: String
)

private val NAV_DESTINATIONS = listOf(
    NavDestination(0, R.string.nav_dashboard, Icons.Default.Dashboard, "nav_tab_dashboard"),
    NavDestination(1, R.string.nav_catalog, Icons.Default.Inventory2, "nav_tab_catalog"),
    NavDestination(2, R.string.nav_autoreply, Icons.Default.Bolt, "nav_tab_autoreply"),
    NavDestination(3, R.string.nav_broadcast, Icons.Default.Campaign, "nav_tab_broadcast"),
    NavDestination(4, R.string.nav_ai, Icons.Default.AutoAwesome, "nav_tab_ai"),
    NavDestination(5, R.string.nav_payments, Icons.Default.CreditCard, "nav_tab_payments")
)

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
    val isFirebaseInitialized = remember(context) {
        FirebaseApp.getApps(context.applicationContext).isNotEmpty()
    }

    if (!isFirebaseInitialized) {
        key("local_device_mode") {
            AuthenticatedBotWorkspace(
                currentUserId = "local_device_mode",
                useLocalStore = true
            )
        }
        return
    }

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    if (currentUser == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        val uid = currentUser!!.uid
        key(uid) {
            AuthenticatedBotWorkspace(
                currentUserId = uid,
                useLocalStore = false
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedBotWorkspace(
    currentUserId: String,
    useLocalStore: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: CharmYarViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val repo = if (useLocalStore) {
                    LocalShopRepository(context.applicationContext)
                } else {
                    ShopRepository(context.applicationContext)
                }
                CharmYarViewModel(
                    appContext = context.applicationContext,
                    shopRepository = repo,
                    aiRepository = LeatherAiRepository(),
                    baleService = BaleBotService(),
                    preferencesRepository = BotPreferencesRepository(context.applicationContext)
                )
            }
        }
    )

    val productsState by viewModel.productsState.collectAsStateWithLifecycle()
    val autoRepliesState by viewModel.autoRepliesState.collectAsStateWithLifecycle()
    val paymentLinksState by viewModel.paymentLinksState.collectAsStateWithLifecycle()
    val broadcastsState by viewModel.broadcastsState.collectAsStateWithLifecycle()
    val contactsState by viewModel.contactsState.collectAsStateWithLifecycle()
    val botSettings by viewModel.botSettings.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val incomingMessages by viewModel.incomingMessages.collectAsStateWithLifecycle()
    val isFetchingUpdates by viewModel.isFetchingUpdates.collectAsStateWithLifecycle()
    val webhookStatus by viewModel.webhookStatus.collectAsStateWithLifecycle()
    val broadcastProgress by viewModel.broadcastProgress.collectAsStateWithLifecycle()
    val aiMessages by viewModel.aiMessages.collectAsStateWithLifecycle()
    val aiStreamState by viewModel.aiStreamState.collectAsStateWithLifecycle()
    val generatedCaption by viewModel.generatedCaption.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusyAction.collectAsStateWithLifecycle()

    val products = (productsState as? DataState.Success)?.data.orEmpty()
    val autoReplies = (autoRepliesState as? DataState.Success)?.data.orEmpty()
    val paymentLinks = (paymentLinksState as? DataState.Success)?.data.orEmpty()
    val broadcasts = (broadcastsState as? DataState.Success)?.data.orEmpty()
    val contacts = (contactsState as? DataState.Success)?.data.orEmpty()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showHtmlDialog by remember { mutableStateOf(false) }
    var exportedHtml by remember { mutableStateOf("") }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    // Surface Firestore stream errors without crashing Compose
    val firstStreamError = listOf(
        productsState, autoRepliesState, paymentLinksState, broadcastsState, contactsState
    ).filterIsInstance<DataState.Error>().firstOrNull()?.message

    LaunchedEffect(firstStreamError) {
        if (!firstStreamError.isNullOrBlank()) {
            snackbarHostState.showSnackbar(firstStreamError)
        }
    }

    BackHandler(enabled = selectedTab != 0) {
        selectedTab = 0
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 700.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = when (selectedTab) {
                                0 -> botSettings.shopName.ifBlank { stringResource(R.string.app_name) }
                                1 -> "کاتالوگ محصولات چرم طبیعی"
                                2 -> "پاسخ خودکار و شمارشگر"
                                3 -> "پیام انبوه، ارسال و دریافت عکس"
                                4 -> "مشاور هوشمند فروش چرم AI"
                                else -> "لینک پرداخت و فاکتور بله"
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
                            onClick = { showSettingsDialog = true },
                            modifier = Modifier.testTag("topbar_bot_settings_btn")
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.bot_settings))
                        }
                    }
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        NAV_DESTINATIONS.forEach { dest ->
                            NavigationBarItem(
                                selected = selectedTab == dest.index,
                                onClick = { selectedTab = dest.index },
                                icon = { Icon(dest.icon, contentDescription = stringResource(dest.labelRes)) },
                                label = {
                                    Text(
                                        text = stringResource(dest.labelRes),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(dest.tag)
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
                if (useNavRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        NAV_DESTINATIONS.forEach { dest ->
                            NavigationRailItem(
                                selected = selectedTab == dest.index,
                                onClick = { selectedTab = dest.index },
                                icon = { Icon(dest.icon, contentDescription = stringResource(dest.labelRes)) },
                                label = { Text(stringResource(dest.labelRes), style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag(dest.tag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (selectedTab) {
                        0 -> DashboardScreen(
                            settings = botSettings,
                            products = products,
                            autoReplies = autoReplies,
                            paymentLinks = paymentLinks,
                            broadcasts = broadcasts,
                            contacts = contacts,
                            isBusy = isBusy,
                            onOpenSettings = { showSettingsDialog = true },
                            onOpenHtmlExport = {
                                exportedHtml = viewModel.buildHtmlReport()
                                showHtmlDialog = true
                            },
                            onSeedTemplates = { viewModel.seedStarterTemplates() },
                            onNavigateToTab = { selectedTab = it },
                            onSignOut = {
                                if (!useLocalStore) {
                                    signOutUser(credentialManager, scope)
                                }
                            }
                        )
                        1 -> CatalogScreen(
                            products = products,
                            contacts = contacts,
                            generatedCaption = generatedCaption,
                            isBusy = isBusy,
                            onSaveProduct = { viewModel.saveProduct(it) },
                            onDeleteProduct = { viewModel.deleteProduct(it) },
                            onGenerateCaption = { viewModel.generateCaptionForProduct(it) },
                            onClearCaption = { viewModel.clearGeneratedCaption() },
                            onSendToBale = { prod, chatId -> viewModel.sendProductCardToBale(prod, chatId) }
                        )
                        2 -> AutoReplyScreen(
                            rules = autoReplies,
                            onSaveRule = { viewModel.saveAutoReply(it) },
                            onToggleRule = { id, active -> viewModel.toggleAutoReply(id, active) },
                            onDeleteRule = { viewModel.deleteAutoReply(it) },
                            onTestMessage = { msg -> viewModel.testAutoReplyInput(msg) }
                        )
                        3 -> BroadcastMediaScreen(
                            contacts = contacts,
                            broadcasts = broadcasts,
                            incomingMessages = incomingMessages,
                            broadcastProgress = broadcastProgress,
                            isFetchingUpdates = isFetchingUpdates,
                            isBusy = isBusy,
                            onLaunchBroadcast = { title, text, seg, extra, uri, url, payUrl ->
                                viewModel.launchBroadcast(title, text, seg, extra, uri, url, payUrl)
                            },
                            onFetchUpdates = { autoRespond -> viewModel.fetchBaleUpdates(autoRespond) },
                            onReplyToMessage = { chatId, text, uri ->
                                viewModel.replyToBaleMessage(chatId, text, uri)
                            },
                            onAiReplyToCustomer = { msg -> viewModel.generateAndSendAiReplyToCustomer(msg) },
                            onAddContact = { viewModel.addContact(it) },
                            onDeleteContact = { viewModel.deleteContact(it) },
                            onCheckChannelMembers = { viewModel.checkChannelMembersCount(it) }
                        )
                        4 -> AiConsultantScreen(
                            messages = aiMessages,
                            streamState = aiStreamState,
                            contacts = contacts,
                            onSendPrompt = { prompt, uri -> viewModel.sendAiConsultationMessage(prompt, uri) },
                            onSaveAsAutoReply = { title, kw, reply ->
                                viewModel.saveAiResponseAsAutoReply(title, kw, reply)
                            },
                            onSendTextToBale = { chatId, reply ->
                                viewModel.replyToBaleMessage(chatId, reply)
                            },
                            onClearChat = { viewModel.clearAiChat() }
                        )
                        5 -> PaymentsScreen(
                            links = paymentLinks,
                            products = products,
                            contacts = contacts,
                            defaultGatewayUrl = botSettings.defaultCardOrGateway,
                            isBusy = isBusy,
                            onCreateLink = { viewModel.createPaymentLink(it) },
                            onMarkStatus = { id, st -> viewModel.markPaymentStatus(id, st) },
                            onDeleteLink = { viewModel.deletePaymentLink(it) },
                            onSendToBale = { viewModel.sendPaymentToBale(it) }
                        )
                    }
                }
            }
        }
    }

    if (showSettingsDialog) {
        BotSettingsDialog(
            initial = botSettings,
            webhookStatus = webhookStatus,
            isBusy = isBusy,
            onDismiss = { showSettingsDialog = false },
            onSave = { updated, verify -> viewModel.saveBotSettings(updated, verify) },
            onRegisterCommands = { viewModel.registerDefaultBaleCommands() },
            onRefreshWebhook = { viewModel.refreshWebhookInfo() },
            onUpdateWebhook = { url -> viewModel.updateWebhook(url) }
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
}
