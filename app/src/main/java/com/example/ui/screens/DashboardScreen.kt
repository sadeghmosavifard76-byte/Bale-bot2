package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.graphics.Color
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
import com.example.ui.components.KpiCard
import com.example.ui.components.AtelierSectionHeader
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
    isLiveAutoResponderActive: Boolean,
    isBusy: Boolean,
    onToggleLiveAutoResponder: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHtmlExport: () -> Unit,
    onSeedTemplates: () -> Unit,
    onNavigateToRoute: (AppRoute) -> Unit,
    onSignOut: (() -> Unit)? = null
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
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Editorial Luxury Leather Atelier Hero Header
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(206.dp)
                    .clip(MaterialTheme.shapes.large)
                    .leatherStitchBorder(cornerRadius = 26.dp, stitchColor = atelier.stitchGoldStrong)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_leather_hero_1796491864075),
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
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = atelier.scrimPill,
                        shape = CircleShape
                    ) {
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("dashboard_bot_settings_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = stringResource(id = R.string.bot_settings),
                                tint = atelier.goldIconTint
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
                                modifier = Modifier.testTag("sign_out_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Logout,
                                    contentDescription = stringResource(id = R.string.sign_out),
                                    tint = atelier.onBannerTitle
                                )
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(18.dp)
                ) {
                    Surface(
                        color = if (settings.isConfigured) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                        shape = RoundedCornerShape(99.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Verified,
                                contentDescription = null,
                                tint = atelier.onBannerTitle,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (settings.isConfigured) {
                                    "ربات بله متصل: ${settings.botUsername.ifBlank { settings.botDisplayName.ifBlank { "فعال" } }}"
                                } else {
                                    "ربات بله در انتظار تنظیم توکن"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = atelier.onBannerTitle
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = settings.shopName,
                        style = MaterialTheme.typography.headlineMedium,
                        color = atelier.onBannerTitle,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "آتلیه هوشمند فروش چرم طبیعی • پاسخگوی خودکار AI، ویس و CRM بله",
                        style = MaterialTheme.typography.bodySmall,
                        color = atelier.onBannerSubtitle
                    )
                }
            }
        }

        // Prominent Live Automatic AI Customer Responder Card
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .leatherStitchBorder(
                        cornerRadius = 20.dp,
                        stitchColor = if (isLiveAutoResponderActive) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
                    ),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = if (isLiveAutoResponderActive) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    }
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (isLiveAutoResponderActive) MaterialTheme.colorScheme.tertiary
                                else MaterialTheme.colorScheme.primary
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.SmartToy,
                            contentDescription = null,
                            tint = atelier.onBannerTitle,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (isLiveAutoResponderActive) "پاسخگوی خودکار AI روشن است" else "پاسخگوی خودکار AI به مشتریان بله",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isLiveAutoResponderActive) {
                                "پیام‌های مشتریان هر ۵ ثانیه بررسی و با مشاوره کوتاه AI (+ عکس محصول) پاسخ داده می‌شوند."
                            } else {
                                "روشن کنید تا هوش مصنوعی خودکار به مشتریان بله مشاوره خرید و حدود قیمت بدهد."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = isLiveAutoResponderActive,
                        onCheckedChange = onToggleLiveAutoResponder,
                        modifier = Modifier.testTag("dashboard_live_auto_ai_switch")
                    )
                }
            }
        }

        // KPI Grid (2x2 Luxury Atelier KpiCards)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    KpiCard(
                        title = "مشتریان CRM بله",
                        value = "${crmThreads.size}",
                        subtitle = if (hotLeads > 0) "$hotLeads مشتری داغ خرید" else "${contacts.size} مخاطب ذخیره‌شده",
                        icon = Icons.Default.Forum,
                        accent = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onNavigateToRoute(AppRoute.Messaging) }
                    )
                    KpiCard(
                        title = "کاتالوگ چرم",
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
                        title = "پاسخ‌های خودکار",
                        value = "$totalAutoReplyHits",
                        subtitle = "$activeRules قانون فعال",
                        icon = Icons.Default.Bolt,
                        accent = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onNavigateToRoute(AppRoute.Intelligence) }
                    )
                    KpiCard(
                        title = "فاکتور و اقساط",
                        value = "${paymentLinks.size}",
                        subtitle = "$pendingLinks در انتظار واریز",
                        icon = Icons.Default.CreditCard,
                        accent = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onNavigateToRoute(AppRoute.FinanceSettings) }
                    )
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
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    shape = RoundedCornerShape(18.dp)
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
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = formatToman(paidSum),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.tertiary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.CreditCard,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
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
                    .leatherStitchBorder(cornerRadius = 20.dp)
                    .testTag("dashboard_ai_card"),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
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
                            .size(64.dp)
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
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "مشاور هوشمند، آموزش AI و ویس",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "مشاوره کوتاه و دقیق خرید و حدود قیمت چرم، پیشنهاد فروش به شما، پخش و ارسال صوتی به بله و بخش آموزش اختصاصی هوش مصنوعی.",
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
                    subtitle = "تنظیم درگاه‌های اسنپ‌پی، ترب‌پی، دیجی‌پی، کارت به کارت و توکن بله"
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("open_bot_settings_button"),
                        shape = MaterialTheme.shapes.small
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تنظیمات ربات و درگاه")
                    }
                    FilledTonalButton(
                        onClick = onOpenHtmlExport,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("open_html_export_button"),
                        shape = MaterialTheme.shapes.small
                    ) {
                        Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(id = R.string.export_html))
                    }
                }
                if (products.isEmpty() || autoReplies.isEmpty()) {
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
                        Text("بارگذاری کاتالوگ نمونه چرم و قوانین آماده پاسخ خودکار")
                    }
                }
            }
        }
    }
}
