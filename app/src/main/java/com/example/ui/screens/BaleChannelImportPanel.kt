package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.crm.JalaliCalendarUtil
import com.example.data.local.ChannelPublishLogEntry
import com.example.data.local.ScheduledChannelPost
import com.example.data.model.ChannelExtractionLogEntry
import com.example.data.model.ChannelMonitorStatus
import com.example.data.model.PendingChannelProduct
import com.example.data.model.ProductCategory
import com.example.data.model.formatToman
import com.example.ui.components.leatherStitchBorder
import com.example.ui.theme.atelierColors

@Composable
fun BaleChannelImportCard(
    configuredChannels: List<String>,
    autoImportEnabled: Boolean,
    pendingCount: Int,
    isBusy: Boolean,
    onConfigureChannels: () -> Unit,
    onScanNow: () -> Unit,
    onOpenManualAiImport: () -> Unit,
    onRefreshAdminStatus: () -> Unit = onScanNow,
    channelStatuses: List<ChannelMonitorStatus> = emptyList(),
    channelLogs: List<ChannelExtractionLogEntry> = emptyList()
) {
    val atelier = MaterialTheme.atelierColors
    var showAllLogs by remember { mutableStateOf(false) }

    val visibleStatuses = remember(configuredChannels, channelStatuses) {
        if (configuredChannels.isEmpty()) {
            val adminChannels = channelStatuses.filter { it.isBotAdmin == true }
            if (adminChannels.isNotEmpty()) {
                adminChannels + channelStatuses.filter { it.isBotAdmin != true }
            } else {
                channelStatuses
            }
        } else {
            channelStatuses
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .leatherStitchBorder(
                cornerRadius = 18.dp,
                stitchColor = if (pendingCount > 0) atelier.success.copy(alpha = 0.65f)
                else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
            )
            .testTag("bale_channel_import_card"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.tertiaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Campaign,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "ورود خودکار محصول از کانال بله + AI",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            color = if (autoImportEnabled) atelier.success.copy(alpha = 0.16f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(99.dp)
                        ) {
                            Text(
                                text = if (autoImportEnabled) "فعال" else "غیرفعال",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (autoImportEnabled) atelier.success else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = if (configuredChannels.isNotEmpty()) {
                            "کانال‌های هدف: ${configuredChannels.joinToString("، ")} • پست‌های جدید و فورواردشده با هوش مصنوعی به صف تأیید می‌آیند."
                        } else {
                            "کانال خاصی محدود نشده است؛ همه‌ی کانال‌هایی که ربات ادمین آن‌هاست نمایش و بررسی می‌شوند."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Forward-to-import callout explaining Bale Bot API limitation & forward_from_chat solution
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("forward_import_guide_banner")
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "📥 واردکردن پست‌های قدیمی با فوروارد",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "ربات فقط پست‌های جدید بعد از ادمین شدن را می‌گیرد. برای پست‌های قدیمی کانال، کافی است هر پست را (با عکس و کپشن) از کانال به پی‌وی ربات فوروارد کنید تا با هوش مصنوعی تحلیل شده و برای تأیید شما در صف پایین قرار بگیرد.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.9f)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onScanNow,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("scan_bale_channels_btn"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("اسکن کانال الان")
                }
                FilledTonalButton(
                    onClick = onConfigureChannels,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("configure_bale_channels_btn"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (configuredChannels.isEmpty()) "تعیین کانال بله" else "تنظیم کانال (${configuredChannels.size})")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRefreshAdminStatus,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("refresh_channel_admin_btn"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("بررسی ادمین")
                }
                OutlinedButton(
                    onClick = onOpenManualAiImport,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1.25f)
                        .height(48.dp)
                        .testTag("manual_ai_channel_post_btn"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تحلیل دستی پست")
                }
            }

            // Per-channel bot admin status (getChatMember) & last received post with exact date/time
            if (visibleStatuses.isNotEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.testTag("channel_status_list")
                ) {
                    val headerText = if (configuredChannels.isEmpty()) {
                        val adminCnt = visibleStatuses.count { it.isBotAdmin == true }
                        "کانال‌های کشف‌شده ($adminCnt کانال با دسترسی ادمین):"
                    } else {
                        "وضعیت کانال‌های متصل (بررسی getChatMember و آخرین پست):"
                    }
                    Text(
                        text = headerText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    visibleStatuses.take(6).forEach { st ->
                        val adminText = when (st.isBotAdmin) {
                            true -> "ادمین کانال ✓"
                            false -> "ادمین نیست ✕"
                            null -> "بررسی‌نشده"
                        }
                        val adminTint = when (st.isBotAdmin) {
                            true -> atelier.success
                            false -> MaterialTheme.colorScheme.error
                            null -> MaterialTheme.colorScheme.tertiary
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = st.channelTitle.ifBlank {
                                                st.channelUsername.takeIf { it.isNotBlank() }?.let { "@$it" }
                                                    ?: st.channelKey
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                        val subId = listOfNotNull(
                                            st.channelUsername.takeIf { it.isNotBlank() }?.let { "@$it" },
                                            st.resolvedChatId.takeIf { it.isNotBlank() }?.let { "ID: $it" }
                                        ).joinToString(" • ")
                                        if (subId.isNotBlank()) {
                                            Text(
                                                text = subId,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Surface(
                                        color = adminTint.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(99.dp)
                                    ) {
                                        Text(
                                            text = adminText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = adminTint,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                if (st.adminDetailFa.isNotBlank()) {
                                    val checkTime = if (st.lastAdminCheckEpochMs > 0L) {
                                        " (${formatChannelDateTimeFa(st.lastAdminCheckEpochMs)})"
                                    } else {
                                        ""
                                    }
                                    Text(
                                        text = "${st.adminDetailFa}$checkTime",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (st.isBotAdmin == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (st.lastPostEpochMs > 0L) {
                                    val dateTimeStr = formatChannelDateTimeFa(st.lastPostEpochMs)
                                    val editedTag = if (st.lastPostWasEdited) " (ویرایش‌شده)" else ""
                                    val photoTag = if (st.lastPostHadPhoto) " • دارای عکس" else ""
                                    val countTag = if (st.receivedPostCount > 0) " • مجموع دریافتی: ${st.receivedPostCount}" else ""
                                    Text(
                                        text = "آخرین پست$editedTag (#${st.lastPostMessageId}) • $dateTimeStr$photoTag$countTag",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = st.lastPostPreview.ifBlank { "(رسانه بدون کپشن)" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    Text(
                                        text = "هنوز پستی از این کانال دریافت نشده است (پست جدید منتشر کنید یا پست قدیمی را به ربات فوروارد کنید).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (st.lastErrorFa.isNotBlank()) {
                                    Text(
                                        text = "آخرین خطا/ردشدن: ${st.lastErrorFa}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = "هنوز هیچ کانالی ثبت یا کشف نشده است. کانال را تنظیم کنید یا یک پست از کانال به ربات فوروارد کنید.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Persian log of every skipped/rejected post and its exact reason (plus recent extraction events)
            if (channelLogs.isNotEmpty()) {
                val rejectedCount = channelLogs.count { it.isError }
                val logsToRender = if (showAllLogs) channelLogs.take(15) else channelLogs.take(4)
                Column(
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.testTag("channel_extraction_logs_section")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (rejectedCount > 0) {
                                "لاگ رویدادها و پست‌های ردشده ($rejectedCount مورد رد/خطا):"
                            } else {
                                "لاگ آخرین رویدادهای کانال (${channelLogs.size}):"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (channelLogs.size > 4) {
                            TextButton(
                                onClick = { showAllLogs = !showAllLogs },
                                modifier = Modifier.testTag("toggle_channel_logs_btn")
                            ) {
                                Text(if (showAllLogs) "جمع‌کردن" else "مشاهده همه (${channelLogs.size})")
                            }
                        }
                    }
                    logsToRender.forEach { log ->
                        Surface(
                            color = if (log.isError) {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (log.isError) "⚠️ ${log.channelLabel}" else "✅ ${log.channelLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (log.isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
                                    )
                                    if (log.timestampEpochMs > 0L) {
                                        Text(
                                            text = formatChannelDateTimeFa(log.timestampEpochMs),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (log.isError) {
                                                MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f)
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                }
                                Text(
                                    text = log.messageFa,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (log.isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatChannelDateTimeFa(epochMs: Long): String {
    if (epochMs <= 0L) return "-"
    val jalali = JalaliCalendarUtil.epochMsToJalali(epochMs).format()
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = epochMs }
    val hh = cal.get(java.util.Calendar.HOUR_OF_DAY).toString().padStart(2, '0')
    val mm = cal.get(java.util.Calendar.MINUTE).toString().padStart(2, '0')
    return "$jalali ساعت $hh:$mm"
}

/**
 * Panel card displaying:
 * - Auto-publish status (explicit opt-in switch state)
 * - Pending scheduled channel posts with cancellation control
 * - Persistent channel publish logs (channel, Jalali timestamp, success / duplicate-skip / failure).
 */
@Composable
fun ChannelPublishLogsCard(
    autoPublishEnabled: Boolean,
    defaultTargetChannel: String,
    publishLogs: List<ChannelPublishLogEntry>,
    scheduledPosts: List<ScheduledChannelPost>,
    onCancelScheduledPost: (String) -> Unit
) {
    val atelier = MaterialTheme.atelierColors
    var showAllPublishLogs by remember { mutableStateOf(false) }
    val pendingScheduled = remember(scheduledPosts) {
        scheduledPosts.filter { it.status == ScheduledChannelPost.STATUS_PENDING }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .leatherStitchBorder(
                cornerRadius = 18.dp,
                stitchColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            )
            .testTag("channel_publish_logs_card"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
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
                        imageVector = Icons.Default.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "کنترل و لاگ ارسال به کانال بله",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            color = if (autoPublishEnabled) atelier.success.copy(alpha = 0.16f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(99.dp)
                        ) {
                            Text(
                                text = if (autoPublishEnabled) "خودکار: روشن" else "ارسال با تأیید مدیر",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (autoPublishEnabled) atelier.success else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = if (defaultTargetChannel.isNotBlank()) {
                            "کانال پیش‌فرض: $defaultTargetChannel • همه‌ی ارسال‌ها از OutboundGuard عبور می‌کنند."
                        } else {
                            "برای انتشار کنترل‌شده، دکمه «انتشار در کانال» هر محصول را بزنید تا پیش‌نمایش باز شود."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (pendingScheduled.isNotEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.testTag("scheduled_channel_posts_list")
                ) {
                    Text(
                        text = "صف ارسال زمان‌بندی‌شده (${pendingScheduled.size}):",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    pendingScheduled.take(5).forEach { post ->
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Schedule,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "${post.productTitle} ← ${post.channelTarget}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = "زمان ارسال: ${formatChannelDateTimeFa(post.scheduledForEpochMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(
                                    onClick = { onCancelScheduledPost(post.id) },
                                    modifier = Modifier.testTag("cancel_scheduled_post_${post.id}")
                                ) {
                                    Text("لغو", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }

            if (publishLogs.isNotEmpty()) {
                val logsToRender = if (showAllPublishLogs) publishLogs.take(20) else publishLogs.take(4)
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.testTag("channel_publish_logs_list")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "لاگ ارسال‌ها به کانال (${publishLogs.size}):",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (publishLogs.size > 4) {
                            TextButton(
                                onClick = { showAllPublishLogs = !showAllPublishLogs },
                                modifier = Modifier.testTag("toggle_channel_publish_logs_btn")
                            ) {
                                Text(if (showAllPublishLogs) "جمع‌کردن" else "مشاهده همه (${publishLogs.size})")
                            }
                        }
                    }
                    logsToRender.forEach { entry ->
                        val badgeLabel = when {
                            entry.skippedAsDuplicate -> "تکراری (Guard)"
                            entry.success -> "موفق ✓"
                            else -> "ناموفق ✕"
                        }
                        val badgeTint = when {
                            entry.skippedAsDuplicate -> MaterialTheme.colorScheme.tertiary
                            entry.success -> atelier.success
                            else -> MaterialTheme.colorScheme.error
                        }
                        Surface(
                            color = if (!entry.success) {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${entry.channelTarget} • ${entry.productTitle}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Surface(
                                        color = badgeTint.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(99.dp)
                                    ) {
                                        Text(
                                            text = badgeLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = badgeTint,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = formatChannelDateTimeFa(entry.timestampEpochMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (entry.detailFa.isNotBlank()) {
                                    Text(
                                        text = entry.detailFa,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (!entry.success) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (pendingScheduled.isEmpty()) {
                Text(
                    text = "هنوز هیچ محصولی به کانال ارسال نشده است. از دکمه «انتشار در کانال» روی کارت هر محصول برای پیش‌نمایش و ارسال استفاده کنید.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun PendingChannelQueueHeader(
    pendingCount: Int,
    isBusy: Boolean,
    onApproveAll: () -> Unit
) {
    val atelier = MaterialTheme.atelierColors
    Surface(
        color = atelier.success.copy(alpha = 0.12f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pending_channel_queue_header")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "صف تایید محصولات کانال بله ($pendingCount)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = atelier.success
                )
                Text(
                    text = "هوش مصنوعی فیلدها را تکمیل کرده است — تایید بزنید تا وارد کاتالوگ شود.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (pendingCount > 1) {
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = onApproveAll,
                    enabled = !isBusy,
                    modifier = Modifier.testTag("approve_all_channel_products_btn")
                ) {
                    Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تایید همه")
                }
            }
        }
    }
}

@Composable
fun PendingChannelProductCard(
    draft: PendingChannelProduct,
    isBusy: Boolean,
    onApprove: () -> Unit,
    onEditBeforeApprove: () -> Unit,
    onReject: () -> Unit
) {
    val atelier = MaterialTheme.atelierColors
    val isShoe = draft.categoryEnum() == ProductCategory.SHOES_FORMAL ||
        draft.categoryEnum() == ProductCategory.SHOES_CASUAL
    val fallbackRes = if (isShoe) {
        R.drawable.img_leather_shoes_1796491865505
    } else {
        R.drawable.img_leather_bag_1796491866317
    }
    val channelBadge = draft.sourceChannelTitle.ifBlank {
        if (draft.sourceChannelUsername.isNotBlank()) "@${draft.sourceChannelUsername}" else draft.sourceChannelId
    }.ifBlank { "کانال بله" }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .leatherStitchBorder(cornerRadius = 18.dp, stitchColor = atelier.success.copy(alpha = 0.6f))
            .testTag("pending_channel_product_${draft.id}"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = RoundedCornerShape(99.dp)
                ) {
                    Text(
                        text = "از $channelBadge",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
                Surface(
                    color = if (draft.aiCompleted) atelier.success.copy(alpha = 0.16f)
                    else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(99.dp)
                ) {
                    Text(
                        text = if (draft.aiCompleted) "تکمیل‌شده با AI (${draft.aiConfidence}٪)" else "استخراج سریع",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (draft.aiCompleted) atelier.success else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!draft.imageUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = draft.imageUrl,
                        contentDescription = stringResource(id = R.string.cd_product_image),
                        modifier = Modifier
                            .size(84.dp)
                            .clip(RoundedCornerShape(14.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Image(
                        painter = painterResource(id = fallbackRes),
                        contentDescription = stringResource(id = R.string.cd_product_image),
                        modifier = Modifier
                            .size(84.dp)
                            .clip(RoundedCornerShape(14.dp)),
                        contentScale = ContentScale.Crop
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = draft.title.ifBlank { "محصول بدون عنوان" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${draft.categoryEnum().faLabel} • ${draft.leatherTypeEnum().faLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (draft.priceToman > 0L) formatToman(draft.priceToman) else "قیمت نیاز به تکمیل دارد",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (draft.priceToman > 0L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "موجودی: ${draft.stockCount} | سایز: ${draft.sizes.ifBlank { "-" }} | رنگ: ${draft.colors.ifBlank { "-" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (draft.description.isNotBlank()) {
                Text(
                    text = draft.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (draft.aiNote.isNotBlank()) {
                Text(
                    text = "یادداشت AI: ${draft.aiNote}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onApprove,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1.25f)
                        .height(48.dp)
                        .testTag("approve_pending_product_${draft.id}"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تایید و افزودن")
                }
                FilledTonalButton(
                    onClick = onEditBeforeApprove,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(0.9f)
                        .height(48.dp)
                        .testTag("edit_pending_product_${draft.id}"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("ویرایش")
                }
                OutlinedButton(
                    onClick = onReject,
                    enabled = !isBusy,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("reject_pending_product_${draft.id}"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "رد پیش‌نویس",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun ChannelSourceConfigDialog(
    initialChannelsRaw: String,
    initialAutoImportEnabled: Boolean,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, Boolean) -> Unit,
    onVerifyChannel: (String, (Boolean, String) -> Unit) -> Unit
) {
    var channelsText by remember(initialChannelsRaw) { mutableStateOf(initialChannelsRaw) }
    var autoImportEnabled by remember(initialAutoImportEnabled) { mutableStateOf(initialAutoImportEnabled) }
    var verifyStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تعیین کانال‌های بله برای ورود خودکار محصول") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "۱. هنگام افزودن ربات به کانال در پیام‌رسان بله، حتماً فیلترشکن (VPN) را خاموش کنید.\n" +
                        "۲. در @BotFather بله مطمئن شوید گزینه «امکان عضویت در گروه/کانال» برای ربات روشن است.\n" +
                        "۳. در تنظیمات کانال بله (با اکانت سازنده کانال) وارد «مدیران» شوید، ربات را اضافه کنید و در صفحه «مجوز مدیر» فقط گزینه‌های «ارسال پیام» و «ارسال رسانه» را روشن بگذارید (گزینه‌هایی مثل ویرایش اطلاعات کانال و افزودن اعضا را خاموش کنید تا بله خطا ندهد) و سپس «تایید» را بزنید.\n" +
                        "۴. آیدی کانال (مثلاً @charm_emperator) یا شناسه عددی آن را در کادر زیر وارد کنید.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = channelsText,
                    onValueChange = {
                        channelsText = it
                        verifyStatus = null
                    },
                    label = { Text("آیدی یا شناسه کانال‌های بله") },
                    placeholder = { Text("@charm_gallery\n@shoes_channel") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("channel_source_input"),
                    minLines = 2
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "دریافت خودکار پست‌های جدید کانال به صف تایید",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = autoImportEnabled,
                        onCheckedChange = { autoImportEnabled = it },
                        modifier = Modifier.testTag("channel_auto_import_switch")
                    )
                }

                val firstChannel = channelsText
                    .split(",", "،", "\n", " ")
                    .map { it.trim() }
                    .firstOrNull { it.isNotBlank() }
                    .orEmpty()

                FilledTonalButton(
                    onClick = {
                        verifyStatus = null
                        onVerifyChannel(firstChannel) { ok, msg ->
                            verifyStatus = ok to msg
                        }
                    },
                    enabled = firstChannel.isNotBlank() && !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("verify_bale_channel_btn"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("بررسی دسترسی ربات به کانال")
                }

                verifyStatus?.let { (ok, msg) ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(channelsText, autoImportEnabled)
                    onDismiss()
                },
                enabled = !isBusy,
                modifier = Modifier.testTag("save_bale_channels_btn")
            ) {
                Text("ذخیره کانال‌ها")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}

@Composable
fun ManualChannelPostDialog(
    defaultChannelName: String,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onExtract: (String, String, Uri?) -> Unit
) {
    var channelName by remember(defaultChannelName) { mutableStateOf(defaultChannelName) }
    var postText by remember { mutableStateOf("") }
    var selectedPhotoUri by remember { mutableStateOf<Uri?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) selectedPhotoUri = uri
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تحلیل فوری پست کانال با هوش مصنوعی") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "برای پست‌های قدیمی‌تر کانال بله، متن پست را اینجا پیست کنید (و در صورت تمایل عکسش را هم انتخاب کنید). هوش مصنوعی نام، دسته‌بندی، نوع چرم، قیمت، رنگ، سایز و توضیحات را کامل می‌کند و به صف تایید می‌فرستد.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = channelName,
                    onValueChange = { channelName = it },
                    label = { Text("نام یا آیدی کانال (اختیاری)") },
                    placeholder = { Text("@charm_gallery") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = postText,
                    onValueChange = { postText = it },
                    label = { Text("متن پست کانال بله *") },
                    placeholder = { Text("مثلاً: کیف دوشی چرم گاوی مدل دیبا، رنگ عسلی و مشکی، قیمت ۳ میلیون و ۹۰۰ هزار تومان...") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_channel_post_input"),
                    minLines = 4
                )
                OutlinedButton(
                    onClick = {
                        photoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("manual_channel_pick_photo_btn"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (selectedPhotoUri != null) "عکس محصول انتخاب شد (تغییر عکس)" else "پیوست عکس پست (اختیاری)")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onExtract(channelName, postText, selectedPhotoUri)
                    onDismiss()
                },
                enabled = (postText.isNotBlank() || selectedPhotoUri != null) && !isBusy,
                modifier = Modifier.testTag("confirm_manual_ai_extract_btn")
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("تحلیل با AI و ارسال به صف تایید")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}
