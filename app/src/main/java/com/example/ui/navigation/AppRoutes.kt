package com.example.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R

/**
 * Type-safe 5-tab navigation routes for Navigation Compose:
 * 1) Dashboard  2) Catalog  3) Messaging (Inbox, CRM, Broadcast)
 * 4) Intelligence & Content (Auto-reply, AI Training, Consultant, Templates, Studio)
 * 5) Finance & Settings (Payments, HTML export, SAF JSON backup, Bot Settings)
 */
sealed class AppRoute(
    val route: String,
    @StringRes val labelRes: Int,
    @StringRes val topBarTitleRes: Int,
    val icon: ImageVector,
    val testTag: String
) {
    data object Dashboard : AppRoute(
        route = "route_dashboard",
        labelRes = R.string.nav_dashboard,
        topBarTitleRes = R.string.app_name,
        icon = Icons.Default.Dashboard,
        testTag = "nav_tab_dashboard"
    )

    data object Catalog : AppRoute(
        route = "route_catalog",
        labelRes = R.string.nav_catalog,
        topBarTitleRes = R.string.topbar_catalog,
        icon = Icons.Default.Inventory2,
        testTag = "nav_tab_catalog"
    )

    data object Messaging : AppRoute(
        route = "route_messaging",
        labelRes = R.string.nav_messaging,
        topBarTitleRes = R.string.topbar_messaging,
        icon = Icons.Default.Forum,
        testTag = "nav_tab_messaging"
    )

    data object Intelligence : AppRoute(
        route = "route_intelligence",
        labelRes = R.string.nav_intelligence,
        topBarTitleRes = R.string.topbar_intelligence,
        icon = Icons.Default.AutoAwesome,
        testTag = "nav_tab_intelligence"
    )

    data object FinanceSettings : AppRoute(
        route = "route_finance_settings",
        labelRes = R.string.nav_finance_settings,
        topBarTitleRes = R.string.topbar_finance_settings,
        icon = Icons.Default.AccountBalanceWallet,
        testTag = "nav_tab_finance_settings"
    )

    companion object {
        val topLevelTabs: List<AppRoute> = listOf(
            Dashboard,
            Catalog,
            Messaging,
            Intelligence,
            FinanceSettings
        )

        fun fromRoute(route: String?): AppRoute =
            topLevelTabs.firstOrNull { it.route == route } ?: Dashboard
    }
}
