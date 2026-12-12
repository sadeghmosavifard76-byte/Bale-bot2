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
import androidx.compose.material.icons.filled.Refresh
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
    channelStatuses: List<ChannelMonitorStatus> = emptyList(),
    channelLogs: List<ChannelExtractionLogEntry> = emptyList()
) {
    val atelier = MaterialTheme.atelierColors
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
                            "کانال‌های هدف: ${configuredChannels.joinToString("، ")} • پست‌های جدید با هوش مصنوعی تکمیل و برای تایید آماده می‌شوند."
                        } else {
                            "کانال بله خود را تعیین کنید تا ربات پست‌های محصول را خودکار بخواند، با هوش مصنوعی تکمیل کند و فقط با تایید شما به کاتالوگ اضافه شود."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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

            OutlinedButton(
                onClick = onOpenManualAiImport,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("manual_ai_channel_post_btn"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("تحلیل فوری پست کانال با هوش مصنوعی (کپی متن/عکس)")
            }

            // Stage 9: Per-channel bot admin status & last received post monitor
            if (channelStatuses.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "وضعیت کانال‌های متصل (ادمین و آخرین پست):",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    channelStatuses.take(4).forEach { st ->
                        val adminText = when (st.isBotAdmin) {
                            true -> "ادمین تأییدشده"
                            false -> "ادمین نیست"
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
                                    Text(
                                        text = st.channelTitle.ifBlank { st.channelUsername.ifBlank { st.channelKey } },
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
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
                                if (st.lastPostEpochMs > 0L) {
                                    val dateStr = JalaliCalendarUtil.epochMsToJalali(st.lastPostEpochMs).format()
                                    val editedTag = if (st.lastPostWasEdited) " (ویرایش‌شده)" else ""
                                    Text(
                                        text = "آخرین پست$editedTag • $dateStr: ${st.lastPostPreview.ifBlank { "(بدون کپشن)" }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    Text(
                                        text = "هنوز پستی از این کانال دریافت نشده است.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (st.lastErrorFa.isNotBlank()) {
                                    Text(
                                        text = "خطا: ${st.lastErrorFa}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val latestErrorLog = channelLogs.firstOrNull { it.isError }
            if (latestErrorLog != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "آخرین خطای استخراج (${latestErrorLog.channelLabel}): ${latestErrorLog.messageFa}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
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
