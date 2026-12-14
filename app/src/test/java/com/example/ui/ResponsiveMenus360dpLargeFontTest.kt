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
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilterChip
import com.example.ui.theme.CharmYarTheme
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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.example.crm.CrmFolder
import com.example.data.model.GatewayType
import com.example.data.model.ProductCategory
import com.example.ui.components.CompactBottomNavigationBar
import com.example.ui.components.CompactNavItem
import com.example.ui.components.CompactWrappingChipGroup
import com.example.ui.components.CompactWrappingTabBar
import com.example.ui.components.WrappingChipLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies that all navigation bars, sub-tab bars, and filter chip strips render cleanly on a
 * narrow 360dp phone screen at both normal (1.0x) and large accessibility font scales (1.6x–1.8x)
 * in RTL Persian layout — with ZERO horizontal scrolling and ZERO horizontal clipping.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-xhdpi")
class ResponsiveMenus360dpLargeFontTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val viewportWidth: Dp = 360.dp

    private val fiveBottomNavItems = listOf(
        CompactNavItem("dashboard", "پیشخوان", Icons.Default.Dashboard, 0, "nav_tab_dashboard"),
        CompactNavItem("catalog", "محصولات", Icons.Default.Inventory2, 0, "nav_tab_catalog"),
        CompactNavItem("messaging", "پیام و ارسال", Icons.Default.Forum, 4, "nav_tab_messaging"),
        CompactNavItem("intel", "خودکار و AI", Icons.Default.AutoAwesome, 0, "nav_tab_intelligence"),
        CompactNavItem("finance", "مالی و تنظیمات", Icons.Default.AccountBalanceWallet, 2, "nav_tab_finance_settings")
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
        var clickedId = "dashboard"
        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(density = currentDensity.density, fontScale = 1.0f)
            ) {
                CharmYarTheme {
                    var selected by remember { mutableStateOf("dashboard") }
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
        composeRule.onNodeWithTag("nav_tab_finance_settings").performClick()
        composeRule.waitForIdle()
        assertEquals("finance", clickedId)
    }

    @Test
    fun bottomNavigation_360dp_largeFont1_6x_switchesToTwoRowGridWithZeroClipping() {
        var clickedId = "dashboard"
        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(density = currentDensity.density, fontScale = 1.6f)
            ) {
                CharmYarTheme {
                    var selected by remember { mutableStateOf("dashboard") }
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

        // Must switch to 2-row grid at large font scale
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

        composeRule.onNodeWithTag("nav_tab_messaging").performClick()
        composeRule.waitForIdle()
        assertEquals("messaging", clickedId)
    }

    @Test
    fun hubSubTabs_360dp_largeFont1_6x_allTabsVisibleAndWrappedWithoutHorizontalScroll() {
        val intelTabs = listOf(
            CompactNavItem("0", "مشاور AI", Icons.Default.AutoAwesome, 0, "intel_subtab_ai"),
            CompactNavItem("1", "پاسخ‌های من", Icons.Default.Bolt, 12, "intel_subtab_autoreply"),
            CompactNavItem("2", "قالب‌های پیام", Icons.Default.Description, 6, "intel_subtab_templates"),
            CompactNavItem("3", "استودیو محتوا", Icons.Default.MovieFilter, 0, "intel_subtab_studio"),
            CompactNavItem("4", "آموزش ربات", Icons.Default.School, 9, "intel_subtab_knowledge")
        )
        val financeTabs = listOf(
            CompactNavItem("0", "فاکتور و پرداخت", Icons.Default.CreditCard, 5, "finance_subtab_payments"),
            CompactNavItem("3", "تأیید رسید", Icons.AutoMirrored.Filled.ReceiptLong, 2, "finance_subtab_ledger"),
            CompactNavItem("1", "تنظیمات ربات", Icons.Default.Settings, 0, "finance_subtab_settings"),
            CompactNavItem("2", "صدا", Icons.Default.RecordVoiceOver, 0, "finance_subtab_voice")
        )

        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(density = currentDensity.density, fontScale = 1.6f)
            ) {
                CharmYarTheme {
                    var selectedIntel by remember { mutableStateOf("0") }
                    var selectedFinance by remember { mutableStateOf("0") }
                    Column(modifier = Modifier.width(viewportWidth)) {
                        CompactWrappingTabBar(
                            items = intelTabs,
                            selectedId = selectedIntel,
                            onSelect = { selectedIntel = it },
                            containerTag = "intel_subtab_bar"
                        )
                        Spacer(Modifier.height(8.dp))
                        CompactWrappingTabBar(
                            items = financeTabs,
                            selectedId = selectedFinance,
                            onSelect = { selectedFinance = it },
                            containerTag = "finance_subtab_bar"
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val intelRowTops = mutableSetOf<Int>()
        intelTabs.forEach { tab ->
            val (top, _) = assertWithin360dpAndTouchTarget(
                composeRule.onNodeWithTag(tab.testTag),
                tab.testTag
            )
            intelRowTops.add((top / 16f).toInt())
        }
        assertTrue(
            "Intelligence 5 tabs must wrap onto >= 2 rows at 360dp/1.6x font, tops=$intelRowTops",
            intelRowTops.size >= 2
        )

        val financeRowTops = mutableSetOf<Int>()
        financeTabs.forEach { tab ->
            val (top, _) = assertWithin360dpAndTouchTarget(
                composeRule.onNodeWithTag(tab.testTag),
                tab.testTag
            )
            financeRowTops.add((top / 16f).toInt())
        }
        assertTrue(
            "Finance 4 tabs must wrap onto >= 2 rows at 360dp/1.6x font, tops=$financeRowTops",
            financeRowTops.size >= 2
        )
    }

    @Test
    fun messagingTabsAndAllFilterChips_360dp_largeFont1_8x_wrapWithZeroOverflow() {
        val messagingTabs = listOf(
            CompactNavItem("0", "صندوق جدید", Icons.Default.Inbox, 3, "messaging_tab_crm"),
            CompactNavItem("1", "ارسال انبوه", Icons.AutoMirrored.Filled.Send, 0, "messaging_tab_broadcast"),
            CompactNavItem("2", "مخاطبین", Icons.Default.Groups, 18, "messaging_tab_contacts")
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
                            items = messagingTabs,
                            selectedId = selectedTab,
                            onSelect = { selectedTab = it }
                        )
                        Spacer(Modifier.height(6.dp))
                        // 6 CRM folders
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
                        // 8 Payment Gateways + "همه ۸ روش"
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
                        // Product Categories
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

        // Every single messaging tab is visible and within 360dp at 1.8x font scale
        messagingTabs.forEach { tab ->
            assertWithin360dpAndTouchTarget(
                composeRule.onNodeWithTag(tab.testTag),
                tab.testTag
            )
        }

        // Every single CRM folder chip is immediately visible without horizontal scrolling
        val crmTops = mutableSetOf<Int>()
        CrmFolder.entries.forEach { folder ->
            val tag = "crm_folder_${folder.name.lowercase()}"
            val node = composeRule.onNodeWithTag(tag)
            node.assertIsDisplayed()
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue("[$tag] must fit inside 360dp: ${bounds.left}..${bounds.right}",
                bounds.left.value >= -0.5f && bounds.right.value <= viewportWidth.value + 0.5f)
            crmTops.add((bounds.top.value / 16f).toInt())
        }
        assertTrue("CRM folders must wrap across >= 2 rows at 360dp/1.8x font", crmTops.size >= 2)

        // Every single Payment Gateway chip is immediately visible without horizontal scrolling
        val gwTops = mutableSetOf<Int>()
        GatewayType.PRIMARY_EIGHT.forEach { gw ->
            val tag = "gateway_filter_${gw.name}"
            val node = composeRule.onNodeWithTag(tag)
            node.assertIsDisplayed()
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue("[$tag] must fit inside 360dp: ${bounds.left}..${bounds.right}",
                bounds.left.value >= -0.5f && bounds.right.value <= viewportWidth.value + 0.5f)
            gwTops.add((bounds.top.value / 16f).toInt())
        }
        assertTrue("8 Payment gateways must wrap across >= 2 rows at 360dp/1.8x font", gwTops.size >= 2)

        // Every single Product Category chip is immediately visible without horizontal scrolling
        ProductCategory.entries.forEach { cat ->
            val tag = "cat_${cat.name.lowercase()}"
            val node = composeRule.onNodeWithTag(tag)
            node.assertIsDisplayed()
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue("[$tag] must fit inside 360dp: ${bounds.left}..${bounds.right}",
                bounds.left.value >= -0.5f && bounds.right.value <= viewportWidth.value + 0.5f)
        }
    }
}
