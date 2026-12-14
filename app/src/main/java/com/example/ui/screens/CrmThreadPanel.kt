package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.example.ui.components.CompactWrappingChipGroup
import com.example.ui.components.WrappingChipLabel
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.MarkChatUnread
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.data.local.CustomerRecord
import com.example.data.local.database.entities.CrmCustomerMetaEntity
import com.example.data.local.database.entities.CustomerNeedProfileEntity
import com.example.data.local.database.entities.FollowUpScheduleEntity
import com.example.data.model.CrmCustomerThread
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.LeatherProduct
import com.example.data.model.formatToman
import com.example.data.remote.BaleFileReference
import com.example.ui.components.CrmFunnelAndFollowUpCard
import com.example.ui.components.CustomerNeedProfileCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CrmThreadDetailDialog(
    thread: CrmCustomerThread,
    products: List<LeatherProduct>,
    aiAnalysis: String?,
    isBusy: Boolean,
    isRecordingVoice: Boolean,
    recordedVoicePreviewPath: String?,
    playingAudioKey: String?,
    onDismiss: () -> Unit,
    onToggleStar: () -> Unit,
    onMarkUnread: () -> Unit,
    onAnalyzeCustomer: () -> Unit,
    onSendReply: (String, LeatherProduct?, Uri?) -> Unit,
    onSendAiReply: (IncomingBaleMessage, Boolean) -> Unit,
    onStartVoiceRecording: () -> Unit,
    onStopVoiceRecordingForPreview: () -> Unit,
    onSendVoicePreview: (String) -> Unit,
    onDiscardVoicePreview: () -> Unit,
    onCancelVoiceRecording: () -> Unit,
    onTogglePlayAudio: (String, String) -> Unit,
    needProfile: CustomerNeedProfileEntity? = null,
    onSaveNeedProfile: (
        recipient: String,
        consumerGender: String,
        ageGroup: String,
        productType: String,
        usage: String,
        priority: String,
        colorAndMatching: String,
        sizeAndFootWidth: String,
        carrySize: String,
        budget: String,
        neededBy: String
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _ -> },
    customerCode: String = "",
    customerRecord: CustomerRecord? = null,
    crmMeta: CrmCustomerMetaEntity? = null,
    followUpSchedule: FollowUpScheduleEntity? = null,
    onSaveCrmMeta: (funnelStage: String, hotnessScore: Int, managerNotes: String, birthdayOptIn: Boolean) -> Unit = { _, _, _, _ -> },
    onStopFollowUp: () -> Unit = {}
) {
    val context = LocalContext.current
    var replyText by remember { mutableStateOf("") }
    var selectedProduct by remember { mutableStateOf<LeatherProduct?>(null) }
    var selectedGalleryUri by remember { mutableStateOf<Uri?>(null) }
    var showProductPicker by remember { mutableStateOf(false) }
    var showMicRationaleDialog by remember { mutableStateOf(false) }
    var micPermissionError by remember { mutableStateOf(false) }

    // Zero-permission Android Photo Picker
    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedGalleryUri = uri
            selectedProduct = null
        }
    }

    // Just-in-time RECORD_AUDIO permission request
    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            micPermissionError = false
            onStartVoiceRecording()
        } else {
            micPermissionError = true
        }
    }

    val latestIncoming = remember(thread.messages) {
        thread.messages.lastOrNull { !it.fromSeller } ?: thread.messages.lastOrNull()
    }

    Dialog(
        onDismissRequest = {
            if (isRecordingVoice) onCancelVoiceRecording()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 740.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.background,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header with Star, Unread, Lead Score & Close
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = thread.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(99.dp)
                                ) {
                                    Text(
                                        text = "امتیاز ${crmMeta?.hotnessScore ?: thread.leadScore}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                                if (customerCode.isNotBlank()) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.tertiaryContainer,
                                        shape = RoundedCornerShape(99.dp)
                                    ) {
                                        Text(
                                            text = customerCode,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "چت: ${thread.chatId}" +
                                    (if (thread.username.isNotBlank()) " (@${thread.username})" else "") +
                                    " • ${thread.totalMessageCount} پیام",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onToggleStar,
                                modifier = Modifier.testTag("crm_detail_star_btn")
                            ) {
                                Icon(
                                    imageVector = if (thread.isStarred) Icons.Default.Star else Icons.Default.StarBorder,
                                    contentDescription = if (thread.isStarred) "حذف ستاره مشتری" else "ستاره‌دار کردن مشتری",
                                    tint = if (thread.isStarred) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = onMarkUnread,
                                modifier = Modifier.testTag("crm_detail_unread_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MarkChatUnread,
                                    contentDescription = "علامت‌گذاری به عنوان خوانده‌نشده"
                                )
                            }
                            IconButton(onClick = {
                                if (isRecordingVoice) onCancelVoiceRecording()
                                onDismiss()
                            }) {
                                Icon(Icons.Default.Close, contentDescription = "بستن پنل مشتری")
                            }
                        }
                    }
                }

                // Body (CRM Profile + Extracted Chips + AI Closing Advice + Timeline)
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        Spacer(Modifier.height(6.dp))
                        CustomerNeedProfileCard(
                            chatId = thread.chatId,
                            profile = needProfile,
                            onSaveManualEdit = onSaveNeedProfile
                        )
                    }
                    item {
                        CrmFunnelAndFollowUpCard(
                            chatId = thread.chatId,
                            crmMeta = crmMeta,
                            fallbackHotness = thread.leadScore,
                            followUpSchedule = followUpSchedule,
                            onSaveCrmMeta = onSaveCrmMeta,
                            onStopFollowUp = onStopFollowUp
                        )
                    }
                    if (customerRecord != null &&
                        (customerRecord.hasUnreadablePii ||
                            customerRecord.mobile.isNotBlank() ||
                            customerRecord.landline.isNotBlank() ||
                            customerRecord.primaryAddress.hasAnyPart())
                    ) {
                        item {
                            val mobileText = customerRecord.mobileDisplayFa()
                            val landlineText = customerRecord.landlineDisplayFa()
                            val addressText = customerRecord.primaryAddressDisplayFa()
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (customerRecord.hasUnreadablePii) {
                                        MaterialTheme.colorScheme.errorContainer
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("crm_customer_pii_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = if (customerRecord.hasUnreadablePii) {
                                            "اطلاعات تماس و ارسال مشتری (غیرقابل خواندن)"
                                        } else {
                                            "اطلاعات تماس و ارسال ذخیره‌شده"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (customerRecord.hasUnreadablePii) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        }
                                    )
                                    if (mobileText.isNotBlank()) {
                                        Text(
                                            text = "موبایل: $mobileText",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (customerRecord.mobileUnreadable) {
                                                MaterialTheme.colorScheme.onErrorContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    }
                                    if (landlineText.isNotBlank()) {
                                        Text(
                                            text = "تلفن ثابت: $landlineText",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (customerRecord.landlineUnreadable) {
                                                MaterialTheme.colorScheme.onErrorContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    }
                                    if (addressText.isNotBlank()) {
                                        Text(
                                            text = "نشانی: $addressText",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (customerRecord.primaryAddressUnreadable) {
                                                MaterialTheme.colorScheme.onErrorContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "پرونده CRM: ${thread.leadStage.faLabel} (${thread.leadScore}/۱۰۰)",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Surface(
                                        color = MaterialTheme.colorScheme.tertiaryContainer,
                                        shape = RoundedCornerShape(99.dp)
                                    ) {
                                        Text(
                                            text = thread.primaryTopic.faLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                LinearProgressIndicator(
                                    progress = { (thread.leadScore / 100f).coerceIn(0.05f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(99.dp))
                                )

                                // Auto-extracted structured chips (Mobile, Size, Color, Product, Payment)
                                val profile = thread.extractedProfile
                                val extractedTags = buildList {
                                    profile.phones.forEach { add("📱 $it") }
                                    profile.sizes.forEach { add("📏 سایز $it") }
                                    profile.colors.forEach { add("🎨 $it") }
                                    profile.products.forEach { add("👜 $it") }
                                    profile.paymentMethods.forEach { add("💳 $it") }
                                }
                                if (extractedTags.isNotEmpty()) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        extractedTags.forEach { chip ->
                                            Surface(
                                                color = MaterialTheme.colorScheme.surface,
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Text(
                                                    text = chip,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                // Deduplicated AI Notes
                                if (thread.aiNotes.isNotEmpty()) {
                                    HorizontalDivider()
                                    Text(
                                        text = "یادداشت‌های هوشمند AI (بدون تکرار):",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                    thread.aiNotes.takeLast(4).forEach { note ->
                                        Text(
                                            text = "• $note",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }

                                if (!aiAnalysis.isNullOrBlank()) {
                                    HorizontalDivider()
                                    Text(
                                        text = "پیشنهاد بستن فروش AI:",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = aiAnalysis,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                Button(
                                    onClick = onAnalyzeCustomer,
                                    enabled = !isBusy,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("crm_analyze_customer_btn"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.Psychology, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("مشاوره AI برای بستن فروش")
                                }

                                if (latestIncoming != null) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FilledTonalButton(
                                            onClick = { onSendAiReply(latestIncoming, false) },
                                            enabled = !isBusy,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("crm_send_ai_reply_btn"),
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("پاسخ سریع AI", style = MaterialTheme.typography.labelSmall)
                                        }
                                        OutlinedButton(
                                            onClick = { onSendAiReply(latestIncoming, true) },
                                            enabled = !isBusy,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("crm_send_ai_voice_reply_btn"),
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("پاسخ AI + ویس", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2-Way Messages
                    items(thread.messages, key = { "${it.fromSeller}_${it.updateId}_${it.messageId}" }) { msg ->
                        CrmMessageBubble(
                            msg = msg,
                            playingAudioKey = playingAudioKey,
                            onTogglePlayAudio = onTogglePlayAudio
                        )
                    }
                    item { Spacer(Modifier.height(6.dp)) }
                }

                HorizontalDivider()

                // Composer area (Photo Picker, Catalog Photo, AAC/M4A Voice with Preview)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (micPermissionError) {
                        Text(
                            text = "دسترسی میکروفون رد شد؛ برای ضبط ویس از تنظیمات برنامه مجوز میکروفون را فعال کنید.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    // Recorded AAC/M4A Pre-Send Preview Card
                    if (!recordedVoicePreviewPath.isNullOrBlank()) {
                        val isPreviewPlaying = playingAudioKey == "voice_preview"
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                IconButton(
                                    onClick = { onTogglePlayAudio("voice_preview", recordedVoicePreviewPath) },
                                    modifier = Modifier.testTag("crm_voice_preview_play_btn")
                                ) {
                                    Icon(
                                        imageVector = if (isPreviewPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                                        contentDescription = if (isPreviewPlaying) "توقف پیش‌شنود" else "پخش پیش‌شنود ویس"
                                    )
                                }
                                Text(
                                    text = if (isPreviewPlaying) "در حال پخش پیش‌شنود…" else "ویس آماده ارسال (AAC/M4A)",
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = onDiscardVoicePreview,
                                    modifier = Modifier.testTag("crm_voice_preview_discard_btn")
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "حذف ویس ضبط‌شده",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                                Button(
                                    onClick = {
                                        onSendVoicePreview(replyText)
                                        replyText = ""
                                    },
                                    enabled = !isBusy,
                                    modifier = Modifier.testTag("crm_voice_preview_send_btn"),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("ارسال ویس", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    // Selected product or gallery preview
                    if (selectedProduct != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "👜 عکس محصول: ${selectedProduct!!.title} (${formatToman(selectedProduct!!.priceToman)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { selectedProduct = null }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "حذف محصول انتخاب‌شده", modifier = Modifier.size(16.dp))
                            }
                        }
                    } else if (selectedGalleryUri != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AsyncImage(
                                model = selectedGalleryUri,
                                contentDescription = "عکس انتخاب‌شده با Photo Picker",
                                modifier = Modifier.size(42.dp).clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Text("عکس گالری همراه متن ارسال می‌شود", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                            IconButton(onClick = { selectedGalleryUri = null }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "حذف عکس", modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    if (showProductPicker && products.isNotEmpty()) {
                        CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                            products.forEach { prod ->
                                FilterChip(
                                    selected = selectedProduct?.id == prod.id,
                                    onClick = {
                                        selectedProduct = if (selectedProduct?.id == prod.id) null else prod
                                        selectedGalleryUri = null
                                    },
                                    label = { WrappingChipLabel("${prod.title} (${formatToman(prod.priceToman)})") }
                                )
                            }
                        }
                    }

                    // Action pills (Photo Picker + Catalog Photo + Voice Record -> Preview)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("عکس گالری", style = MaterialTheme.typography.labelSmall)
                        }
                        if (products.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { showProductPicker = !showProductPicker },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("crm_pick_catalog_product_btn"),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.Inventory2, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("عکس محصول", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Button(
                            onClick = {
                                if (isRecordingVoice) {
                                    onStopVoiceRecordingForPreview()
                                } else {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        onStartVoiceRecording()
                                    } else {
                                        showMicRationaleDialog = true
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isRecordingVoice) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
                            ),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("crm_record_voice_btn"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(
                                imageVector = if (isRecordingVoice) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (isRecordingVoice) "توقف و پیش‌شنود" else "ضبط ویس",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }

                    // Text + Send Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = replyText,
                            onValueChange = { replyText = it },
                            placeholder = { Text("پاسخ متنی یا کپشن عکس/ویس را بنویسید…") },
                            modifier = Modifier.weight(1f).testTag("crm_reply_input"),
                            maxLines = 3,
                            shape = RoundedCornerShape(14.dp)
                        )
                        IconButton(
                            onClick = {
                                onSendReply(replyText, selectedProduct, selectedGalleryUri)
                                replyText = ""
                                selectedProduct = null
                                selectedGalleryUri = null
                                showProductPicker = false
                            },
                            enabled = !isBusy && (replyText.isNotBlank() || selectedProduct != null || selectedGalleryUri != null),
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .testTag("crm_send_reply_btn")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "ارسال پاسخ به مشتری",
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }
            }
        }
    }

    if (showMicRationaleDialog) {
        AlertDialog(
            onDismissRequest = { showMicRationaleDialog = false },
            title = { Text("مجوز میکروفون برای ضبط ویس") },
            text = {
                Text(
                    "برای ضبط پیام صوتی (با فرمت AAC/M4A و امکان پیش‌شنود قبل از ارسال به مشتری در بله) نیاز به دسترسی میکروفون است. صدا فقط در حافظه داخلی همین برنامه ذخیره و به‌صورت دوره‌ای پاکسازی می‌شود."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showMicRationaleDialog = false
                    recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }) {
                    Text("تأیید و ادامه")
                }
            },
            dismissButton = {
                TextButton(onClick = { showMicRationaleDialog = false }) {
                    Text("انصراف")
                }
            }
        )
    }
}

@Composable
private fun CrmMessageBubble(
    msg: IncomingBaleMessage,
    playingAudioKey: String?,
    onTogglePlayAudio: (String, String) -> Unit
) {
    val audioKey = "voice_${msg.chatId}_${msg.messageId}"
    val isPlaying = playingAudioKey == audioKey
    val isSeller = msg.fromSeller

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (isSeller) Alignment.CenterStart else Alignment.CenterEnd
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(0.88f),
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isSeller) 4.dp else 16.dp,
                bottomEnd = if (isSeller) 16.dp else 4.dp
            ),
            colors = CardDefaults.cardColors(
                containerColor = if (isSeller) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                }
            )
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isSeller && msg.replySource.isNotBlank()) {
                    val label = when (msg.replySource) {
                        "AI_AUTO" -> "🤖 پاسخ خودکار هوش مصنوعی"
                        "AUTO_RULE" -> "⚡ پاسخ قانون خودکار"
                        "VOICE" -> "🎤 پیام صوتی فروشگاه"
                        else -> "👤 پاسخ فروشنده"
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }

                val photoModel = msg.photoDownloadUrl?.takeIf { it.isNotBlank() }
                    ?: msg.photoFileId?.takeIf { it.isNotBlank() }?.let { BaleFileReference.fileIdUri(it) }
                if (!photoModel.isNullOrBlank()) {
                    AsyncImage(
                        model = photoModel,
                        contentDescription = "تصویر ردوبدل‌شده در گفتگو",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                            .clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop
                    )
                }

                val voiceSource = msg.voiceDownloadUrl?.takeIf { it.isNotBlank() }
                    ?: msg.voiceFileId?.takeIf { it.isNotBlank() }?.let { BaleFileReference.fileIdUri(it) }
                if (!voiceSource.isNullOrBlank()) {
                    FilledTonalButton(
                        onClick = { onTogglePlayAudio(audioKey, voiceSource) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = "پخش یا توقف پیام صوتی",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isPlaying) "در حال پخش با Media3… (توقف)"
                            else "پخش پیام صوتی${if (msg.voiceDurationSec > 0) " (${msg.voiceDurationSec} ثانیه)" else ""}",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                if (msg.text.isNotBlank()) {
                    Text(
                        text = msg.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}
