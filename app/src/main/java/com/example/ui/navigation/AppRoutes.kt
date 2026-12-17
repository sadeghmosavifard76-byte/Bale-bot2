package com.example.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R

/**
 * Type-safe 5-tab bottom navigation routes:
 * 1) خانه (Home)
 * 2) گفتگوها (Chats, CRM, Broadcast, Contacts, AI Consultant)
 * 3) محصولات و آموزش (Catalog, Knowledge Folders, Auto-Reply Rules, Templates & Studio)
 * 4) سفارش‌ها (Server & Local Orders, Payments, Receipts)
 * 5) تنظیمات (4 modular groups + collapsed Advanced settings)
 */
sealed class AppRoute(
    val route: String,
    @StringRes val labelRes: Int,
    @StringRes val topBarTitleRes: Int,
    val icon: ImageVector,
    val testTag: String
) {
    data object Home : AppRoute(
        route = "route_home",
        labelRes = R.string.nav_home,
        topBarTitleRes = R.string.app_name,
        icon = Icons.Default.Home,
        testTag = "nav_tab_home"
    )

    data object Chats : AppRoute(
        route = "route_chats",
        labelRes = R.string.nav_chats,
        topBarTitleRes = R.string.topbar_chats,
        icon = Icons.Default.Forum,
        testTag = "nav_tab_chats"
    )

    data object CatalogKnowledge : AppRoute(
        route = "route_catalog_knowledge",
        labelRes = R.string.nav_catalog_knowledge,
        topBarTitleRes = R.string.topbar_catalog_knowledge,
        icon = Icons.Default.Inventory2,
        testTag = "nav_tab_catalog_knowledge"
    )

    data object Orders : AppRoute(
        route = "route_orders",
        labelRes = R.string.nav_orders,
        topBarTitleRes = R.string.topbar_orders,
        icon = Icons.Default.ReceiptLong,
        testTag = "nav_tab_orders"
    )

    data object Settings : AppRoute(
        route = "route_settings",
        labelRes = R.string.nav_settings,
        topBarTitleRes = R.string.topbar_settings,
        icon = Icons.Default.Settings,
        testTag = "nav_tab_settings"
    )

    companion object {
        val topLevelTabs: List<AppRoute> = listOf(
            Home,
            Chats,
            CatalogKnowledge,
            Orders,
            Settings
        )

        fun fromRoute(route: String?): AppRoute = when (route) {
            Home.route, "route_dashboard" -> Home
            Chats.route, "route_messaging" -> Chats
            CatalogKnowledge.route, "route_catalog", "route_intelligence" -> CatalogKnowledge
            Orders.route, "route_finance_settings" -> Orders
            Settings.route -> Settings
            else -> Home
        }
    }
}
