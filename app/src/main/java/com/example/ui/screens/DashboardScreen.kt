package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.AutoReplyRule
import com.example.data.model.BotContact
import com.example.data.model.BotSettings
import com.example.data.model.BroadcastCampaign
import com.example.data.model.CrmCustomerThread
import com.example.data.model.CrmLeadStage
import com.example.data.model.LeatherProduct
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.data.model.formatToman
import com.example.data.remote.ServerStatsDto
import com.example.ui.ServerStatsUiState
import com.example.ui.components.AtelierSectionHeader
import com.example.ui.components.KpiCard
import com.example.ui.components.leatherStitchBorder
import com.example.ui.navigation.AppRoute
import com.example.ui.theme.atelierColors

@Composable
fun DashboardScreen(
    settings: BotSettings,
    products: List<LeatherProduct>,
    autoReplies: List<AutoReplyRule>,
    paymentLinks: List<PaymentLink>,
    broadcasts: List<BroadcastCampaign>,
    contacts: List<BotContact>,
    crmThreads: List<CrmCustomerThread>,
    pendingChannelProductsCount: Int = 0,
    isLiveAutoResponderActive: Boolean,
    isBusy: Boolean,
    onToggleLiveAutoResponder: (Boolean) -> Unit,
    onToggleBotModule: (
        aiAutoAssist: Boolean?,
        autoVoice: Boolean?,
        customRules: Boolean?,
        smartCatalogPhoto: Boolean?,
        inlineButtons: Boolean?,
        autoPaymentInfo: Boolean?,
        autoChannelImport: Boolean?
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    onFetchUpdatesNow: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenHtmlExport: () -> Unit,
    onSeedTemplates: () -> Unit,
    onNavigateToRoute: (AppRoute) -> Unit,
    onSignOut: (() -> Unit)? = null,
    serverStatsState: ServerStatsUiState = ServerStatsUiState.Idle,
    onRefreshServerStats: () -> Unit = {}
) {
    val atelier = MaterialTheme.atelierColors
    val totalAutoReplyHits = autoReplies.sumOf { it.triggerCount }
    val activeRules = autoReplies.count { it.active }
    val paidSum = paymentLinks.filter { it.statusEnum() == PaymentStatus.PAID }.sumOf { it.amountToman }
    val pendingLinks = paymentLinks.count { it.statusEnum() == PaymentStatus.PENDING }
    val hotLeads = crmThreads.count { it.leadStage == CrmLeadStage.HOT_LEAD }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Bazoyar Emerald Circuit Hero Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(206.dp)
                    .clip(MaterialTheme.shapes.large)
                    .leatherStitchBorder(cornerRadius = 24.dp, stitchColor = atelier.stitchGoldStrong)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_bot_hero),
                    contentDescription = stringResource(id = R.string.cd_hero_banner),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(atelier.scrimTop, atelier.scrimBottom)
                            )
                        )
                )

                // Top Row: Live Status Pill + Settings Pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = atelier.scrimPill,
                        shape = RoundedCornerShape(99.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val overallBotLabel = when {
                                !settings.isConfigured -> "ربات غیرفعال"
                                isLiveAutoResponderActive -> "ربات فعال"
                                else -> "آماده (دستی)"
                            }
                            val overallBotColor = when {
                                !settings.isConfigured -> MaterialTheme.colorScheme.error
                                isLiveAutoResponderActive -> atelier.success
                                else -> MaterialTheme.colorScheme.tertiary
                            }
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(overallBotColor)
                            )
                            Text(
                                text = overallBotLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = atelier.onBannerTitle,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = atelier.scrimPill,
                            shape = RoundedCornerShape(99.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .clickable(onClick = onOpenSettings)
                                .testTag("dashboard_bot_settings_btn")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = stringResource(id = R.string.bot_settings),
                                    tint = atelier.goldIconTint,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "تنظیمات",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = atelier.onBannerTitle,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        if (onSignOut != null) {
                            Surface(
                                color = atelier.scrimPill,
                                shape = CircleShape
                            ) {
                                IconButton(
                                    onClick = onSignOut,
                                    modifier = Modifier
                                        .size(34.dp)
                                        .testTag("sign_out_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Logout,
                                        contentDescription = stringResource(id = R.string.sign_out),
                                        tint = atelier.onBannerTitle,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Bottom-Start Shop & Bot Identity
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = settings.shopName.ifBlank { stringResource(R.string.app_name) },
                        style = MaterialTheme.typography.headlineMedium,
                        color = atelier.onBannerTitle,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (settings.isConfigured && settings.botUsername.isNotBlank()) {
                            "@${settings.botUsername.removePrefix("@")} • دستیار هوشمند فروش، ویس و CRM بله"
                        } else {
                            "بازویار • دستیار هوشمند مدیریت فروشگاه، پاسخ خودکار AI و CRM بله"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = atelier.onBannerSubtitle
                    )
                }
            }
        }

        // Bazoyar 2x2 KPI Grid
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    KpiCard(
                        title = "پاسخ خودکار",
                        value = "$totalAutoReplyHits",
                        subtitle = "$activeRules قانون فعال",
                        icon = Icons.Default.Bolt,
                        accent = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onNavigateToRoute(AppRoute.Intelligence) }
                    )
                    KpiCard(
                        title = "محصولات چرم",
                        value = "${products.size}",
                        subtitle = "موجودی کل: ${products.sumOf { it.stockCount }}",
                        icon = Icons.Default.Inventory2,
                        accent = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onNavigateToRoute(AppRoute.Catalog) }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    KpiCard(
                        title = "فاکتور و پرداخت",
                        value = "${paymentLinks.size}",
                        subtitle = "$pendingLinks در انتظار واریز",
                        icon = Icons.Default.CreditCard,
                        accent = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onNavigateToRoute(AppRoute.FinanceSettings) }
                    )
                    KpiCard(
                        title = "مشتریان (CRM)",
                        value = "${crmThreads.size}",
                        subtitle = if (hotLeads > 0) "$hotLeads مشتری داغ خرید" else "${contacts.size} مخاطب ذخیره‌شده",
                        icon = Icons.Default.Forum,
                        accent = atelier.success,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onNavigateToRoute(AppRoute.Messaging) }
                    )
                }
            }
        }

        // External Bale Bot Server Stats Card (`GET /api/stats`)
        item {
            ServerStatsDashboardCard(
                settings = settings,
                state = serverStatsState,
                onRefresh = onRefreshServerStats,
                onOpenSettings = onOpenSettings
            )
        }

        // Bazoyar Live Bot Control Card (Manual Fetch + 24h Background Toggle)
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .leatherStitchBorder(
                        cornerRadius = 18.dp,
                        stitchColor = if (isLiveAutoResponderActive) {
                            atelier.success.copy(alpha = 0.65f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                    ),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isLiveAutoResponderActive) atelier.success.copy(alpha = 0.16f)
                                    else MaterialTheme.colorScheme.primaryContainer
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.SmartToy,
                                contentDescription = null,
                                tint = if (isLiveAutoResponderActive) atelier.success else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "کنترل زنده ربات بله",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isLiveAutoResponderActive) {
                                    "سرویس پاسخگوی خودکار روشن است و پیام‌های مشتریان بررسی می‌شوند."
                                } else {
                                    "پیام‌های جدید مشتریان را دستی بررسی کنید یا پاسخگویی ۲۴ ساعته را روشن نمایید."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Button(
                        onClick = onFetchUpdatesNow,
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("dashboard_fetch_updates_btn"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("بررسی پیام‌ها و پاسخگویی الان", fontWeight = FontWeight.SemiBold)
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "پاسخگویی ۲۴ ساعته در پس‌زمینه (حتی وقتی نیستید)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "پایش هوشمند پیام‌های بله + ارسال خودکار عکس محصول و لینک پرداخت",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = isLiveAutoResponderActive,
                            onCheckedChange = onToggleLiveAutoResponder,
                            modifier = Modifier.testTag("dashboard_live_auto_ai_switch")
                        )
                    }
                }
            }
        }

        // Bot Active/Inactive Per-Module Status Overview
        item {
            BotModulesStatusCard(
                settings = settings,
                isLiveAutoResponderActive = isLiveAutoResponderActive,
                activeRulesCount = activeRules,
                productsCount = products.size,
                pendingChannelProductsCount = pendingChannelProductsCount,
                onToggleLiveAutoResponder = onToggleLiveAutoResponder,
                onToggleBotModule = onToggleBotModule,
                onOpenSettings = onOpenSettings,
                onNavigateToCatalog = { onNavigateToRoute(AppRoute.Catalog) }
            )
        }

        // @BotFather Quick Setup Guide Card when Bot Token is not configured yet
        if (!settings.isConfigured) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .leatherStitchBorder(
                            cornerRadius = 18.dp,
                            stitchColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
                        ),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "راهنمای دریافت توکن از @BotFather بله",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                        Text(
                            text = "۱. در پیام‌رسان بله به بازوی @BotFather پیام بدهید و دستور /newbot را بزنید.\n" +
                                "۲. نام و شناسه ربات فروشگاهی خود را انتخاب کنید تا توکن اختصاصی صادر شود.\n" +
                                "۳. توکن را در بخش تنظیمات وارد کنید تا با رمزنگاری Keystore ذخیره و به بله متصل شود.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        FilledTonalButton(
                            onClick = onOpenSettings,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("dashboard_botfather_setup_btn"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("ورود توکن و اتصال ربات بله")
                        }
                    }
                }
            }
        }

        // Revenue Banner
        if (paidSum > 0L) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .leatherStitchBorder(cornerRadius = 18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "مجموع فروش ثبت‌شده از درگاه‌ها و کیف پول بله",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = formatToman(paidSum),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.CreditCard,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }
        }

        // AI Sales Consultant & Training Spotlight Card
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigateToRoute(AppRoute.Intelligence) }
                    .leatherStitchBorder(cornerRadius = 18.dp)
                    .testTag("dashboard_ai_card"),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_ai_artisan_1796491867064),
                        contentDescription = stringResource(id = R.string.cd_ai_avatar),
                        modifier = Modifier
                            .size(60.dp)
                            .clip(MaterialTheme.shapes.small),
                        contentScale = ContentScale.Crop
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "مشاور هوشمند AI، آموزش و استودیو محتوا",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "پاسخ کوتاه و دقیق از کاتالوگ واقعی، تحلیل ویس مشتری، تولید پوستر و ارسال صوتی مستقیم در بله.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Quick Actions
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AtelierSectionHeader(
                    title = "ابزارهای سریع مدیریت ربات بله",
                    subtitle = "درگاه‌های پرداخت، خروجی HTML و قوانین آماده"
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("open_bot_settings_button"),
                        shape = MaterialTheme.shapes.small
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تنظیمات ربات")
                    }
                    FilledTonalButton(
                        onClick = onOpenHtmlExport,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("open_html_export_button"),
                        shape = MaterialTheme.shapes.small
                    ) {
                        Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(id = R.string.export_html))
                    }
                }
                if (products.size < 20 || autoReplies.isEmpty()) {
                    OutlinedButton(
                        onClick = onSeedTemplates,
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("seed_starter_data_button"),
                        shape = MaterialTheme.shapes.small
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("بارگذاری ۲۰ مدل محصول نمونه چرم و قوانین آماده")
                    }
                }
            }
        }
    }
}

private data class BotModuleRowItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val isActive: Boolean,
    val onToggle: ((Boolean) -> Unit)? = null,
    val onActionClick: (() -> Unit)? = null
)

@Composable
private fun BotModulesStatusCard(
    settings: BotSettings,
    isLiveAutoResponderActive: Boolean,
    activeRulesCount: Int,
    productsCount: Int,
    pendingChannelProductsCount: Int,
    onToggleLiveAutoResponder: (Boolean) -> Unit,
    onToggleBotModule: (
        aiAutoAssist: Boolean?,
        autoVoice: Boolean?,
        customRules: Boolean?,
        smartCatalogPhoto: Boolean?,
        inlineButtons: Boolean?,
        autoPaymentInfo: Boolean?,
        autoChannelImport: Boolean?
    ) -> Unit,
    onOpenSettings: () -> Unit,
    onNavigateToCatalog: () -> Unit
) {
    val atelier = MaterialTheme.atelierColors
    val aiProvider = settings.aiProviderEnum()
    val hasPaymentConfigured = settings.cardNumber.isNotBlank() ||
        settings.paymentProviderToken.isNotBlank() ||
        settings.zarinpalManualUrl.isNotBlank() ||
        settings.idpayManualUrl.isNotBlank() ||
        settings.defaultCardOrGateway.isNotBlank()
    val channels = settings.sourceChannelList()

    val modules = listOf(
        BotModuleRowItem(
            id = "bale_token",
            title = "اتصال به سرور بله (توکن ربات)",
            subtitle = if (settings.isConfigured) {
                "@${settings.botUsername.removePrefix("@").ifBlank { "متصل" }}"
            } else {
                "توکن تنظیم نشده — برای اتصال ضربه بزنید"
            },
            isActive = settings.isConfigured,
            onActionClick = onOpenSettings
        ),
        BotModuleRowItem(
            id = "live_polling",
            title = "پایش ۲۴ ساعته پیام‌ها در پس‌زمینه",
            subtitle = if (isLiveAutoResponderActive) "سرویس زنده در حال دریافت خودکار پیام‌هاست" else "خاموش (فقط بررسی دستی)",
            isActive = isLiveAutoResponderActive,
            onToggle = onToggleLiveAutoResponder
        ),
        BotModuleRowItem(
            id = "ai_engine",
            title = "موتور هوش مصنوعی (${aiProvider.faLabel})",
            subtitle = if (settings.isAiReady()) {
                "مدل فعال: ${settings.activeAiModelLabel()}"
            } else {
                "کلید API برای ${aiProvider.faLabel} وارد نشده است"
            },
            isActive = settings.isAiReady(),
            onActionClick = onOpenSettings
        ),
        BotModuleRowItem(
            id = "ai_auto_reply",
            title = "پاسخگویی خودکار هوش مصنوعی به مشتریان",
            subtitle = if (settings.aiAutoAssistEnabled && settings.isAiReady()) "پاسخ هوشمند بر اساس کاتالوگ واقعی" else "غیرفعال",
            isActive = settings.aiAutoAssistEnabled && settings.isAiReady(),
            onToggle = { onToggleBotModule(it, null, null, null, null, null, null) }
        ),
        BotModuleRowItem(
            id = "custom_rules",
            title = "قوانین پاسخ سریع کلمه‌کلیدی",
            subtitle = "$activeRulesCount قانون فعال در پایگاه‌داده",
            isActive = settings.customRulesEnabled && activeRulesCount > 0,
            onToggle = { onToggleBotModule(null, null, it, null, null, null, null) }
        ),
        BotModuleRowItem(
            id = "smart_catalog",
            title = "ارسال خودکار عکس و مشخصات محصول",
            subtitle = "$productsCount محصول آماده معرفی در کاتالوگ",
            isActive = settings.smartCatalogPhotoReplyEnabled && productsCount > 0,
            onToggle = { onToggleBotModule(null, null, null, it, null, null, null) }
        ),
        BotModuleRowItem(
            id = "inline_buttons",
            title = "دکمه‌های شیشه‌ای تعاملی در چت بله",
            subtitle = "دکمه خرید، مشاهده کاتالوگ و استعلام سایز",
            isActive = settings.inlineButtonsEnabled,
            onToggle = { onToggleBotModule(null, null, null, null, it, null, null) }
        ),
        BotModuleRowItem(
            id = "auto_voice",
            title = "پاسخ صوتی خودکار (ویس هوشمند)",
            subtitle = "ارسال ویس مشاوره برای پیام‌های صوتی مشتری",
            isActive = settings.autoVoiceReplyEnabled,
            onToggle = { onToggleBotModule(null, it, null, null, null, null, null) }
        ),
        BotModuleRowItem(
            id = "payment_auto",
            title = "ارسال خودکار شماره کارت و درگاه پرداخت",
            subtitle = if (hasPaymentConfigured) "اطلاعات پرداخت و درگاه تنظیم شده است" else "اطلاعات کارت یا لینک درگاه هنوز ثبت نشده",
            isActive = settings.autoSendPaymentInfoEnabled && hasPaymentConfigured,
            onToggle = { onToggleBotModule(null, null, null, null, null, it, null) },
            onActionClick = if (!hasPaymentConfigured) onOpenSettings else null
        ),
        BotModuleRowItem(
            id = "channel_import",
            title = "دریافت خودکار محصول از کانال بله + AI",
            subtitle = buildString {
                if (channels.isNotEmpty()) append("${channels.size} کانال متصل") else append("همه کانال‌های ادمین")
                if (pendingChannelProductsCount > 0) append(" • $pendingChannelProductsCount در صف تایید")
            },
            isActive = settings.autoImportChannelProductsEnabled && settings.isConfigured,
            onToggle = { onToggleBotModule(null, null, null, null, null, null, it) },
            onActionClick = onNavigateToCatalog
        )
    )

    val activeCount = modules.count { it.isActive }
    val botOverallActive = settings.isConfigured && isLiveAutoResponderActive

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .leatherStitchBorder(
                cornerRadius = 18.dp,
                stitchColor = if (botOverallActive) atelier.success.copy(alpha = 0.6f)
                else MaterialTheme.colorScheme.outlineVariant
            )
            .testTag("dashboard_bot_modules_status_card"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "وضعیت بخش‌های ربات",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "$activeCount از ${modules.size} بخش فعال است",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    color = when {
                        botOverallActive -> atelier.success.copy(alpha = 0.16f)
                        settings.isConfigured -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> MaterialTheme.colorScheme.errorContainer
                    },
                    shape = RoundedCornerShape(99.dp)
                ) {
                    Text(
                        text = when {
                            botOverallActive -> "ربات فعال"
                            settings.isConfigured -> "آماده (دستی)"
                            else -> "ربات غیرفعال"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            botOverallActive -> atelier.success
                            settings.isConfigured -> MaterialTheme.colorScheme.onTertiaryContainer
                            else -> MaterialTheme.colorScheme.onErrorContainer
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            modules.forEachIndexed { idx, item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (item.onActionClick != null && item.onToggle == null) {
                                Modifier.clickable(onClick = item.onActionClick)
                            } else {
                                Modifier
                            }
                        )
                        .padding(vertical = 2.dp)
                        .testTag("bot_module_row_${item.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(
                                if (item.isActive) atelier.success
                                else MaterialTheme.colorScheme.outline
                            )
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = item.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        color = if (item.isActive) atelier.success.copy(alpha = 0.14f)
                        else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(99.dp)
                    ) {
                        Text(
                            text = if (item.isActive) "فعال" else "غیرفعال",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (item.isActive) atelier.success else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (item.onToggle != null) {
                        Switch(
                            checked = item.isActive,
                            onCheckedChange = item.onToggle,
                            modifier = Modifier.testTag("bot_module_switch_${item.id}")
                        )
                    }
                }
                if (idx < modules.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ServerStatsDashboardCard(
    settings: BotSettings,
    state: ServerStatsUiState,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val atelier = MaterialTheme.atelierColors
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .leatherStitchBorder(cornerRadius = 18.dp)
            .testTag("dashboard_server_stats_card"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudQueue,
                            contentDescription = "آمار سرور ربات بله",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "آمار سرور ربات بله",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (settings.isServerConfigured) settings.botServerUrl else "سرور هنوز تنظیم نشده است",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                FilledTonalButton(
                    onClick = onRefresh,
                    enabled = state !is ServerStatsUiState.Loading,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("dashboard_refresh_server_stats_btn")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "تازه‌سازی آمار سرور", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("تازه‌سازی")
                }
            }

            when (state) {
                ServerStatsUiState.NotConfigured, ServerStatsUiState.Idle -> {
                    if (!settings.isServerConfigured) {
                        Text(
                            text = "برای مشاهده آمار زنده سفارش‌ها و پیام‌های سرور ربات بله، آدرس HTTPS و کلید مدیر را در بخش «اتصال به سرور» وارد کنید.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = onOpenSettings,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("dashboard_open_server_settings_btn")
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("تنظیم اتصال به سرور")
                        }
                    } else {
                        Text(
                            text = "برای دریافت آخرین آمار سرور روی «تازه‌سازی» بزنید.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                ServerStatsUiState.Loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(vertical = 6.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(
                            text = "در حال دریافت آمار از سرور…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                is ServerStatsUiState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                is ServerStatsUiState.Ready -> {
                    val s: ServerStatsDto = state.stats
                    val metrics = buildList {
                        s.totalOrders?.let { add("کل سفارش‌ها" to "$it") }
                        s.paidOrders?.let { add("پرداخت‌شده" to "$it") }
                        s.pendingOrders?.let { add("در انتظار" to "$it") }
                        s.totalRevenueToman?.let { add("درآمد کل" to formatToman(it)) }
                        s.totalMessages?.let { add("کل پیام‌ها" to "$it") }
                        s.totalCustomers?.let { add("مشتریان سرور" to "$it") }
                        s.totalKnowledge?.let { add("موارد دانش" to "$it") }
                        s.totalProducts?.let { add("محصولات سرور" to "$it") }
                    }

                    if (s.botRunning != null) {
                        Surface(
                            color = if (s.botRunning) atelier.success.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(99.dp)
                        ) {
                            Text(
                                text = if (s.botRunning) "وضعیت ربات سرور: فعال" else "وضعیت ربات سرور: متوقف",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (s.botRunning) atelier.success else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    if (metrics.isNotEmpty()) {
                        metrics.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { (label, value) ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = value,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    if (s.topProducts.isNotEmpty()) {
                        Text(
                            text = "محصولات پرفروش سرور:",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            s.topProducts.take(5).forEach { p ->
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(99.dp)
                                ) {
                                    Text(
                                        text = "${p.title} (${p.count})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (metrics.isEmpty() && s.extraMetrics.isEmpty() && s.topProducts.isEmpty()) {
                        Text(
                            text = "پاسخ آمار از سرور دریافت شد (هنوز عددی ثبت نشده است).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (metrics.isEmpty() && s.extraMetrics.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            s.extraMetrics.entries.take(8).forEach { (k, v) ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = "$k: $v",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
