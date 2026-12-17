package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.example.crm.CrmFolder
import com.example.data.local.database.entities.SyncConflictEntity
import com.example.data.local.database.entities.SyncStateEntity
import com.example.data.model.ActiveResponderBannerInfo
import com.example.data.model.ActiveResponderStatus
import com.example.data.model.BotSettings
import com.example.data.model.GatewayType
import com.example.data.model.ProductCategory
import com.example.data.model.ResponderMode
import com.example.service.SyncCollection
import com.example.service.PollingServiceState
import com.example.ui.components.CompactBottomNavigationBar
import com.example.ui.components.CompactNavItem
import com.example.ui.components.CompactWrappingChipGroup
import com.example.ui.components.CompactWrappingTabBar
import com.example.ui.components.ConflictResolutionDialog
import com.example.ui.components.ResponderModeSettingsCard
import com.example.ui.components.WrappingChipLabel
import com.example.ui.screens.ActiveResponderBannerCard
import com.example.ui.screens.ServerHealthAndSyncHomeCard
import com.example.ui.screens.settings.SettingsGroupKey
import com.example.ui.screens.settings.SettingsScreen
import com.example.ui.theme.CharmYarTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies that the 5-tab Bazoyar navigation, sub-tab bars, Home sync dashboard,
 * 4-group Settings filter chips, responder confirmation dialog, and conflict modal
 * render cleanly on a narrow 360dp phone screen at large accessibility font scales (1.5x–1.8x)
 * in RTL Persian layout — with ZERO horizontal scrolling and ZERO horizontal clipping.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-xhdpi")
class ResponsiveMenus360dpLargeFontTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val viewportWidth: Dp = 360.dp

    private val fiveBottomNavItems = listOf(
        CompactNavItem("route_home", "خانه", Icons.Default.Home, 0, "nav_tab_home"),
        CompactNavItem("route_chats", "گفتگوها", Icons.Default.Forum, 4, "nav_tab_chats"),
        CompactNavItem("route_catalog_knowledge", "محصولات و آموزش", Icons.Default.Inventory2, 0, "nav_tab_catalog_knowledge"),
        CompactNavItem("route_orders", "سفارش‌ها", Icons.AutoMirrored.Filled.ReceiptLong, 2, "nav_tab_orders"),
        CompactNavItem("route_settings", "تنظیمات", Icons.Default.Settings, 0, "nav_tab_settings")
    )

    private fun assertWithin360dpAndTouchTarget(
        node: SemanticsNodeInteraction,
        tag: String,
        minHeightDp: Float = 48f
    ): Pair<Float, Float> {
        node.assertIsDisplayed()
        val bounds = node.getUnclippedBoundsInRoot()
        assertTrue(
            "[$tag] left (${bounds.left}) must be >= 0dp (no horizontal clip)",
            bounds.left.value >= -0.5f
        )
        assertTrue(
            "[$tag] right (${bounds.right}) must be <= ${viewportWidth.value}dp (no overflow off 360dp screen)",
            bounds.right.value <= viewportWidth.value + 0.5f
        )
        assertTrue(
            "[$tag] height (${bounds.height}) must be >= ${minHeightDp}dp for touch target / full text",
            bounds.height.value >= minHeightDp - 0.5f
        )
        return bounds.top.value to bounds.bottom.value
    }

    @Test
    fun bottomNavigation_360dp_normalFont1_0x_allFiveTabsVisibleInSingleRow() {
        var clickedId = "route_home"
        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(density = currentDensity.density, fontScale = 1.0f)
            ) {
                CharmYarTheme {
                    var selected by remember { mutableStateOf("route_home") }
                    Box(modifier = Modifier.width(viewportWidth)) {
                        CompactBottomNavigationBar(
                            items = fiveBottomNavItems,
                            selectedId = selected,
                            onSelect = {
                                selected = it
                                clickedId = it
                            }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("bottom_nav_single_row").assertIsDisplayed()
        fiveBottomNavItems.forEach { item ->
            assertWithin360dpAndTouchTarget(
                composeRule.onNodeWithTag(item.testTag),
                item.testTag
            )
        }
        composeRule.onNodeWithTag("nav_tab_settings").performClick()
        composeRule.waitForIdle()
        assertEquals("route_settings", clickedId)
    }

    @Test
    fun bottomNavigation_360dp_largeFont1_6x_switchesToTwoRowGridWithZeroClipping() {
        var clickedId = "route_home"
        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(density = currentDensity.density, fontScale = 1.6f)
            ) {
                CharmYarTheme {
                    var selected by remember { mutableStateOf("route_home") }
                    Box(modifier = Modifier.width(viewportWidth)) {
                        CompactBottomNavigationBar(
                            items = fiveBottomNavItems,
                            selectedId = selected,
                            onSelect = {
                                selected = it
                                clickedId = it
                            }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("bottom_nav_two_row_grid").assertIsDisplayed()

        val rowTops = mutableSetOf<Int>()
        fiveBottomNavItems.forEach { item ->
            val (top, _) = assertWithin360dpAndTouchTarget(
                composeRule.onNodeWithTag(item.testTag),
                item.testTag
            )
            rowTops.add((top / 10f).toInt())
        }
        assertTrue(
            "Expected 5 bottom tabs to wrap into 2 rows at 1.6x font scale, got distinct tops: $rowTops",
            rowTops.size >= 2
        )

        composeRule.onNodeWithTag("nav_tab_orders").performClick()
        composeRule.waitForIdle()
        assertEquals("route_orders", clickedId)
    }

    @Test
    fun hubSubTabs_360dp_largeFont1_6x_allTabsVisibleAndWrappedWithoutHorizontalScroll() {
        val catalogKnowledgeTabs = listOf(
            CompactNavItem("0", "محصولات", Icons.Default.Inventory2, 12, "catalog_subtab_products"),
            CompactNavItem("1", "آموزش ربات", Icons.Default.School, 9, "catalog_subtab_knowledge"),
            CompactNavItem("2", "پاسخ خودکار", Icons.Default.Bolt, 5, "catalog_subtab_autoreply"),
            CompactNavItem("3", "قالب‌ها", Icons.Default.Description, 6, "catalog_subtab_templates"),
            CompactNavItem("4", "استودیو", Icons.Default.MovieFilter, 0, "catalog_subtab_studio")
        )
        val ordersTabs = listOf(
            CompactNavItem("0", "سفارش و پرداخت", Icons.Default.CreditCard, 5, "orders_subtab_list"),
            CompactNavItem("1", "تأیید رسید", Icons.AutoMirrored.Filled.ReceiptLong, 2, "orders_subtab_ledger")
        )

        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(density = currentDensity.density, fontScale = 1.6f)
            ) {
                CharmYarTheme {
                    var selectedCatalog by remember { mutableStateOf("0") }
                    var selectedOrder by remember { mutableStateOf("0") }
                    Column(modifier = Modifier.width(viewportWidth)) {
                        CompactWrappingTabBar(
                            items = catalogKnowledgeTabs,
                            selectedId = selectedCatalog,
                            onSelect = { selectedCatalog = it },
                            containerTag = "catalog_knowledge_subtab_bar"
                        )
                        Spacer(Modifier.height(8.dp))
                        CompactWrappingTabBar(
                            items = ordersTabs,
                            selectedId = selectedOrder,
                            onSelect = { selectedOrder = it },
                            containerTag = "orders_subtab_bar"
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val catalogTops = mutableSetOf<Int>()
        catalogKnowledgeTabs.forEach { tab ->
            val (top, _) = assertWithin360dpAndTouchTarget(
                composeRule.onNodeWithTag(tab.testTag),
                tab.testTag
            )
            catalogTops.add((top / 16f).toInt())
        }
        assertTrue(
            "Catalog & Knowledge 5 tabs must wrap onto >= 2 rows at 360dp/1.6x font, tops=$catalogTops",
            catalogTops.size >= 2
        )

        ordersTabs.forEach { tab ->
            assertWithin360dpAndTouchTarget(
                composeRule.onNodeWithTag(tab.testTag),
                tab.testTag
            )
        }
    }

    @Test
    fun chatsTabsAndAllFilterChips_360dp_largeFont1_8x_wrapWithZeroOverflow() {
        val chatsTabs = listOf(
            CompactNavItem("0", "صندوق جدید", Icons.Default.Inbox, 3, "messaging_tab_crm"),
            CompactNavItem("1", "ارسال انبوه", Icons.AutoMirrored.Filled.Send, 0, "messaging_tab_broadcast"),
            CompactNavItem("2", "مخاطبین", Icons.Default.Groups, 18, "messaging_tab_contacts"),
            CompactNavItem("3", "مشاور AI", Icons.Default.AutoAwesome, 0, "chats_tab_ai")
        )

        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(density = currentDensity.density, fontScale = 1.8f)
            ) {
                CharmYarTheme {
                    var selectedTab by remember { mutableStateOf("0") }
                    Column(modifier = Modifier.width(viewportWidth)) {
                        CompactWrappingTabBar(
                            items = chatsTabs,
                            selectedId = selectedTab,
                            onSelect = { selectedTab = it },
                            containerTag = "chats_subtab_bar"
                        )
                        Spacer(Modifier.height(6.dp))
                        CompactWrappingChipGroup(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("crm_folders_wrap_group")
                        ) {
                            CrmFolder.entries.forEach { folder ->
                                FilterChip(
                                    selected = folder == CrmFolder.ALL,
                                    onClick = {},
                                    label = { WrappingChipLabel("${folder.faLabel} (3)") },
                                    modifier = Modifier.testTag("crm_folder_${folder.name.lowercase()}")
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        CompactWrappingChipGroup(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("payments_gateway_wrap_group")
                        ) {
                            GatewayType.PRIMARY_EIGHT.forEach { gw ->
                                FilterChip(
                                    selected = gw == GatewayType.ZARINPAL,
                                    onClick = {},
                                    label = { WrappingChipLabel(gw.faLabel) },
                                    modifier = Modifier.testTag("gateway_filter_${gw.name}")
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        CompactWrappingChipGroup(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("catalog_category_wrap_group")
                        ) {
                            ProductCategory.entries.forEach { cat ->
                                FilterChip(
                                    selected = false,
                                    onClick = {},
                                    label = { WrappingChipLabel(cat.faLabel) },
                                    modifier = Modifier.testTag("cat_${cat.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val chatsTops = mutableSetOf<Int>()
        chatsTabs.forEach { tab ->
            val (top, _) = assertWithin360dpAndTouchTarget(
                composeRule.onNodeWithTag(tab.testTag),
                tab.testTag
            )
            chatsTops.add((top / 16f).toInt())
        }
        assertTrue("Chats 4 tabs must wrap across >= 2 rows at 360dp/1.8x font", chatsTops.size >= 2)

        val crmTops = mutableSetOf<Int>()
        CrmFolder.entries.forEach { folder ->
            val tag = "crm_folder_${folder.name.lowercase()}"
            val node = composeRule.onNodeWithTag(tag)
            node.assertIsDisplayed()
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue(
                "[$tag] must fit inside 360dp: ${bounds.left}..${bounds.right}",
                bounds.left.value >= -0.5f && bounds.right.value <= viewportWidth.value + 0.5f
            )
            crmTops.add((bounds.top.value / 16f).toInt())
        }
        assertTrue("CRM folders must wrap across >= 2 rows at 360dp/1.8x font", crmTops.size >= 2)

        val gwTops = mutableSetOf<Int>()
        GatewayType.PRIMARY_EIGHT.forEach { gw ->
            val tag = "gateway_filter_${gw.name}"
            val node = composeRule.onNodeWithTag(tag)
            node.assertIsDisplayed()
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue(
                "[$tag] must fit inside 360dp: ${bounds.left}..${bounds.right}",
                bounds.left.value >= -0.5f && bounds.right.value <= viewportWidth.value + 0.5f
            )
            gwTops.add((bounds.top.value / 16f).toInt())
        }
        assertTrue("8 Payment gateways must wrap across >= 2 rows at 360dp/1.8x font", gwTops.size >= 2)

        ProductCategory.entries.forEach { cat ->
            val tag = "cat_${cat.name.lowercase()}"
            val node = composeRule.onNodeWithTag(tag)
            node.assertIsDisplayed()
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue(
                "[$tag] must fit inside 360dp: ${bounds.left}..${bounds.right}",
                bounds.left.value >= -0.5f && bounds.right.value <= viewportWidth.value + 0.5f
            )
        }
    }

    @Test
    fun homeSyncDashboardCards_360dp_largeFont1_5x_showMissingFeaturesOutboxConflictsWithinWidth() {
        val sampleSettings = BotSettings(
            botServerUrl = "https://bot.example.com",
            serverAdminKey = "admin-key-123"
        )
        val syncState = SyncStateEntity(
            lastSyncEpochMs = 1_760_000_000_000L,
            lastHealthCheckEpochMs = 1_760_000_000_000L,
            serverVersion = "2.1.0",
            healthFeaturesCsv = "sync,media,send",
            botRunning = true,
            lastSyncErrorFa = "خطا در ارسال یکی از آیتم‌ها",
            serverReachable = true
        )

        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(density = currentDensity.density, fontScale = 1.5f)
            ) {
                CharmYarTheme {
                    Column(modifier = Modifier.width(viewportWidth)) {
                        ActiveResponderBannerCard(
                            banner = ActiveResponderBannerInfo(
                                status = ActiveResponderStatus.SERVER_ACTIVE,
                                titleFa = "الان چه کسی پاسخ می‌دهد: سرور (پاسخ‌گوی اصلی)",
                                subtitleFa = "پاسخ‌گویی در بله با سرور است."
                            ),
                            onOpenSettings = {}
                        )
                        Spacer(Modifier.height(8.dp))
                        ServerHealthAndSyncHomeCard(
                            settings = sampleSettings,
                            syncState = syncState,
                            pendingOutboxCount = 4,
                            unresolvedConflictsCount = 1,
                            isSyncing = false,
                            isStatsLoading = false,
                            onSyncNow = {},
                            onRefreshStats = {},
                            onOpenConflicts = {},
                            onOpenSettings = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        assertWithin360dpAndTouchTarget(composeRule.onNodeWithTag("home_responder_banner"), "home_responder_banner")
        assertWithin360dpAndTouchTarget(composeRule.onNodeWithTag("home_server_sync_card"), "home_server_sync_card")
        composeRule.onNodeWithText("ویس: هنوز روی سرور فعال نیست").assertIsDisplayed()
        composeRule.onNodeWithText("ارسال انبوه: هنوز روی سرور فعال نیست").assertIsDisplayed()
        composeRule.onNodeWithTag("home_outbox_count_text").assertIsDisplayed()
        composeRule.onNodeWithTag("home_sync_error_box").assertIsDisplayed()
        assertWithin360dpAndTouchTarget(composeRule.onNodeWithTag("home_open_conflicts_btn"), "home_open_conflicts_btn")
        assertWithin360dpAndTouchTarget(composeRule.onNodeWithTag("home_sync_now_btn"), "home_sync_now_btn")
        assertWithin360dpAndTouchTarget(composeRule.onNodeWithTag("home_refresh_stats_btn"), "home_refresh_stats_btn")
    }

    @Test
    fun responderModeSettingsCard_phoneOptionRequiresDuplicateWarningConfirmation() {
        var selectedMode: ResponderMode? = null
        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(density = currentDensity.density, fontScale = 1.4f)
            ) {
                CharmYarTheme {
                    val settings = BotSettings(responderMode = ResponderMode.SERVER.name)
                    Box(modifier = Modifier.width(viewportWidth)) {
                        ResponderModeSettingsCard(
                            settings = settings,
                            activeBanner = settings.resolveActiveResponderBanner(false),
                            onSelectMode = { selectedMode = it }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("responder_mode_phone").performClick()
        composeRule.waitForIdle()

        // Must show confirmation AlertDialog first without switching yet
        assertEquals(null, selectedMode)
        composeRule.onNodeWithTag("phone_responder_warning_dialog").assertIsDisplayed()
        assertWithin360dpAndTouchTarget(
            composeRule.onNodeWithTag("confirm_phone_responder_btn"),
            "confirm_phone_responder_btn"
        )
        composeRule.onNodeWithTag("confirm_phone_responder_btn").performClick()
        composeRule.waitForIdle()

        assertEquals(ResponderMode.PHONE, selectedMode)
    }

    @Test
    fun conflictResolutionDialog_displaysPhoneAndServerVersionsAndInvokesActions() {
        var keptPhoneId: String? = null
        var usedServerId: String? = null
        val conflict = SyncConflictEntity(
            id = "conflict-1",
            collection = SyncCollection.PRODUCTS,
            recordUuid = "uuid-prod-1",
            localId = "p1",
            recordTitle = "کیف دوشی چرم طبیعی",
            localUpdatedAt = "2026-12-17T10:00:00Z",
            serverUpdatedAt = "2026-12-17T10:05:00Z",
            localJson = """{"title":"کیف دوشی چرم طبیعی","priceToman":1850000}""",
            serverJson = """{"title":"کیف دوشی چرم طبیعی","priceToman":2100000}""",
            summaryFa = "هر دو سمت قیمت را تغییر داده‌اند"
        )

        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(density = currentDensity.density, fontScale = 1.4f)
            ) {
                CharmYarTheme {
                    ConflictResolutionDialog(
                        conflicts = listOf(conflict),
                        onKeepPhone = { keptPhoneId = it },
                        onUseServer = { usedServerId = it },
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("conflict_resolution_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("conflict_item_conflict-1").assertIsDisplayed()
        composeRule.onNodeWithTag("conflict_keep_phone_conflict-1").performClick()
        composeRule.waitForIdle()
        assertEquals("conflict-1", keptPhoneId)

        composeRule.onNodeWithTag("conflict_use_server_conflict-1").performClick()
        composeRule.waitForIdle()
        assertEquals("conflict-1", usedServerId)
    }

    @Test
    fun settingsScreen_360dp_largeFont1_5x_fourGroupsVisibleAndAdvancedCollapsedByDefault() {
        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(density = currentDensity.density, fontScale = 1.5f)
            ) {
                CharmYarTheme {
                    Box(modifier = Modifier.width(viewportWidth)) {
                        SettingsScreen(
                            settings = BotSettings(),
                            webhookStatus = null,
                            pollingState = PollingServiceState(),
                            channelStatuses = emptyList(),
                            paymentLinks = emptyList(),
                            productsCount = 0,
                            contactsCount = 0,
                            activeFollowUpCount = 0,
                            pendingFinancialCount = 0,
                            knowledgeFolders = emptyList(),
                            knowledgeEntries = emptyList(),
                            knowledgeLastStatus = "",
                            dynamicGeminiTtsModels = emptyList(),
                            isLoadingGeminiTtsModels = false,
                            voiceDispatchLogs = emptyList(),
                            cachedImageModels = emptyList(),
                            isLoadingImageModels = false,
                            imageModelsError = null,
                            isSignedInCloud = false,
                            isBusy = false,
                            onSaveSettings = { _, _, _ -> },
                            onToggleLivePolling = {},
                            onRegisterCommands = {},
                            onRefreshWebhook = {},
                            onUpdateWebhook = {},
                            onVerifyChannel = { _, cb -> cb(true, "ok") },
                            onTestAiConnection = { _, _, _, _, cb -> cb(true, "ok") },
                            onRefreshGeminiTtsModels = {},
                            onPreviewTtsVoice = { _, cb -> cb(true, "ok") },
                            onSaveDefaultTtsConfig = {},
                            onRefreshImageModels = {},
                            onSaveImageModel = {},
                            onTestGatewayLink = { _, cb -> cb(true, "ok") },
                            onSaveNeedsDiscoverySettings = {},
                            onSaveFollowUpSettings = {},
                            onIngestKnowledgeText = { _, _ -> },
                            onExportJsonBackup = {},
                            onRestoreJsonBackup = {},
                            onOpenHtmlExport = {},
                            onTriggerCloudSync = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        SettingsGroupKey.entries.forEach { group ->
            assertWithin360dpAndTouchTarget(
                composeRule.onNodeWithTag("settings_group_chip_${group.tagSuffix}"),
                "settings_group_chip_${group.tagSuffix}"
            )
        }

        // Advanced group cards (e.g., GroupAssistant) stay collapsed until explicitly opened or searched
        assertEquals(
            0,
            composeRule.onAllNodesWithText("دستیار هوشمند در گروه‌های بله").fetchSemanticsNodes().size
        )
    }
}
