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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.example.ui.components.CompactNavItem
import com.example.ui.components.CompactWrappingChipGroup
import com.example.ui.components.CompactWrappingTabBar
import com.example.ui.components.WrappingChipLabel
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.KnowledgeItemSyncRecord
import com.example.data.local.KnowledgeSyncStatus
import com.example.data.model.AiTrainingItem
import com.example.data.model.BotContact
import com.example.data.model.CrmCustomerThread
import com.example.data.model.LeatherProduct
import com.example.data.model.formatToman
import com.example.ui.AiChatMessage
import com.example.ui.AiStreamState
import com.example.ui.components.AtelierBannerHeader
import com.example.ui.components.KnowledgeSyncStatusPill
import com.example.ui.components.leatherStitchBorder

private val CUSTOMER_AND_PRICE_PROMPTS = listOf(
    "حدود قیمت مناسب کیف اداری چرم گاوی طبیعی الان چنده؟",
    "حدود قیمت کفش مجلسی چرم طبیعی و راهنمای سایز پای پهن",
    "تفاوت چرم گاوی، بزی و شتر برای خرید کیف روزمره",
    "پیشنهاد ست کیف و کفش چرم عسلی با قیمت تقریبی"
)

private val SELLER_COACHING_PROMPTS = listOf(
    "چطور مشتریانی که فقط قیمت می‌پرسند را به خریدار تبدیل کنم؟",
    "یه متن کوتاه فروش با پرداخت اقساطی اسنپ‌پی و ترب‌پی بنویس",
    "پیشنهاد کمپین آخر هفته برای فروش بیشتر کفش چرم"
)

@Composable
fun AiConsultantScreen(
    messages: List<AiChatMessage>,
    streamState: AiStreamState,
    contacts: List<BotContact>,
    crmThreads: List<CrmCustomerThread>,
    products: List<LeatherProduct>,
    trainingItems: List<AiTrainingItem>,
    onSendPrompt: (String, Uri?) -> Unit,
    onExpandResponse: (AiChatMessage) -> Unit,
    onRunSellerCoaching: () -> Unit,
    onSpeakAdvice: (String) -> Unit,
    onSendVoiceAdviceToBale: (String, String, String, String) -> Unit,
    onSendTextWithPhotoToBale: (String, String, String, String, LeatherProduct?, Uri?) -> Unit,
    onSaveAsAutoReply: (String, String, String) -> Unit,
    onSaveTrainingItem: (AiTrainingItem) -> Unit,
    onToggleTrainingItem: (String, Boolean) -> Unit,
    onDeleteTrainingItem: (String) -> Unit,
    onClearChat: () -> Unit,
    playingAudioKey: String? = null,
    knowledgeSyncStatuses: Map<String, KnowledgeItemSyncRecord> = emptyMap(),
    onSyncAllToServer: () -> Unit = {}
) {
    var selectedSubTab by remember { mutableIntStateOf(0) }

    Column(modifier = Modifier.fillMaxSize()) {
        CompactWrappingTabBar(
            items = listOf(
                CompactNavItem(
                    id = "0",
                    label = "مشاوره و قیمت",
                    icon = Icons.Default.AutoAwesome,
                    testTag = "ai_subtab_consult"
                ),
                CompactNavItem(
                    id = "1",
                    label = "پیشنهاد فروش",
                    icon = Icons.AutoMirrored.Filled.TrendingUp,
                    testTag = "ai_subtab_coach"
                ),
                CompactNavItem(
                    id = "2",
                    label = "آموزش AI",
                    icon = Icons.Default.School,
                    badgeCount = trainingItems.size,
                    testTag = "ai_subtab_training"
                )
            ),
            selectedId = selectedSubTab.toString(),
            onSelect = { selectedSubTab = it.toIntOrNull() ?: 0 },
            containerTag = "ai_subtab_bar"
        )

        when (selectedSubTab) {
            2 -> AiTrainingKnowledgeTab(
                items = trainingItems,
                syncStatuses = knowledgeSyncStatuses,
                onSave = onSaveTrainingItem,
                onToggle = onToggleTrainingItem,
                onDelete = onDeleteTrainingItem,
                onSyncAllToServer = onSyncAllToServer
            )
            else -> AiChatWorkspaceTab(
                sellerMode = selectedSubTab == 1,
                messages = messages,
                streamState = streamState,
                contacts = contacts,
                crmThreads = crmThreads,
                products = products,
                onSendPrompt = onSendPrompt,
                onExpandResponse = onExpandResponse,
                onRunSellerCoaching = onRunSellerCoaching,
                onSpeakAdvice = onSpeakAdvice,
                onSendVoiceAdviceToBale = onSendVoiceAdviceToBale,
                onSendTextWithPhotoToBale = onSendTextWithPhotoToBale,
                onSaveAsAutoReply = onSaveAsAutoReply,
                onClearChat = onClearChat,
                playingAudioKey = playingAudioKey
            )
        }
    }
}

@Composable
private fun AiChatWorkspaceTab(
    sellerMode: Boolean,
    messages: List<AiChatMessage>,
    streamState: AiStreamState,
    contacts: List<BotContact>,
    crmThreads: List<CrmCustomerThread>,
    products: List<LeatherProduct>,
    onSendPrompt: (String, Uri?) -> Unit,
    onExpandResponse: (AiChatMessage) -> Unit,
    onRunSellerCoaching: () -> Unit,
    onSpeakAdvice: (String) -> Unit,
    onSendVoiceAdviceToBale: (String, String, String, String) -> Unit,
    onSendTextWithPhotoToBale: (String, String, String, String, LeatherProduct?, Uri?) -> Unit,
    onSaveAsAutoReply: (String, String, String) -> Unit,
    onClearChat: () -> Unit,
    playingAudioKey: String? = null
) {
    var inputText by remember { mutableStateOf("") }
    var attachedImageUri by remember { mutableStateOf<Uri?>(null) }
    var textToSaveRule by remember { mutableStateOf<String?>(null) }
    var textToSendBale by remember { mutableStateOf<String?>(null) }
    var sendAsVoiceMode by remember { mutableStateOf(false) }

    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) attachedImageUri = uri
    }

    LaunchedEffect(messages.size, streamState) {
        val total = messages.size + if (streamState is AiStreamState.Streaming || streamState is AiStreamState.Loading) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    val isRunning = streamState is AiStreamState.Loading || streamState is AiStreamState.Streaming

    Column(modifier = Modifier.fillMaxSize()) {
        // Luxury Header Strip
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_ai_artisan_1796491867064),
                        contentDescription = stringResource(id = R.string.cd_ai_avatar),
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                    Column {
                        Text(
                            text = if (sellerMode) "مربی فروش هوشمند شما" else "استاد چرم‌یار (مشاور کوتاه و دقیق)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (sellerMode) "تحلیل مشتریان CRM و راهکار فروش بیشتر"
                            else "پاسخ کوتاه • توضیح بیشتر • مشاوره صوتی و قیمت چرم",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
                IconButton(
                    onClick = onClearChat,
                    modifier = Modifier.testTag("clear_ai_chat_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "شروع گفتگوی جدید")
                }
            }
        }

        if (sellerMode) {
            Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Button(
                    onClick = onRunSellerCoaching,
                    enabled = !isRunning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ai_seller_coaching_btn"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.TrendingUp, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("تحلیل هوشمند فروشگاه و پیشنهاد فروش به من")
                }
            }
        }

        // Quick Domain Chips (wrapping, zero horizontal scroll)
        CompactWrappingChipGroup(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalSpacing = 6.dp,
            verticalSpacing = 4.dp
        ) {
            val prompts = if (sellerMode) SELLER_COACHING_PROMPTS else CUSTOMER_AND_PRICE_PROMPTS
            prompts.forEach { prompt ->
                AssistChip(
                    onClick = { onSendPrompt(prompt, null) },
                    label = { WrappingChipLabel(prompt) }
                )
            }
        }

        // Chat Stream List
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                val isSpeaking = playingAudioKey == "tts_${msg.text.hashCode()}"
                AiChatBubble(
                    message = msg,
                    isBusy = isRunning,
                    isSpeaking = isSpeaking,
                    onExpand = { onExpandResponse(msg) },
                    onSpeak = { onSpeakAdvice(msg.text) },
                    onSendVoiceBale = {
                        sendAsVoiceMode = true
                        textToSendBale = msg.text
                    },
                    onCopy = { clipboard.setText(AnnotatedString(msg.text)) },
                    onSaveAsRule = { textToSaveRule = msg.text },
                    onSendToBale = {
                        sendAsVoiceMode = false
                        textToSendBale = msg.text
                    }
                )
            }

            when (streamState) {
                is AiStreamState.Loading -> {
                    item(key = "loading_indicator") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                text = "استاد چرم‌یار در حال آماده‌سازی پاسخ کوتاه و دقیق…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                is AiStreamState.Streaming -> {
                    item(key = "streaming_bubble") {
                        AiChatBubble(
                            message = AiChatMessage("streaming", fromUser = false, text = streamState.partialText),
                            isBusy = true,
                            onExpand = {},
                            onSpeak = {},
                            onSendVoiceBale = {},
                            onCopy = {},
                            onSaveAsRule = {},
                            onSendToBale = {},
                            showActions = false
                        )
                    }
                }
                is AiStreamState.Error -> {
                    item(key = "error_bubble") {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = streamState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
                AiStreamState.Idle -> Unit
            }
        }

        if (attachedImageUri != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AsyncImage(
                    model = attachedImageUri,
                    contentDescription = "تصویر پیوست برای تحلیل چرم",
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(10.dp)),
                    contentScale = ContentScale.Crop
                )
                Text(
                    text = "عکس محصول برای تحلیل هوشمند چرم پیوست شد",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { attachedImageUri = null }) {
                    Icon(Icons.Default.Clear, contentDescription = "حذف عکس پیوست")
                }
            }
        }

        // Composer Row
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = {
                        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.testTag("ai_attach_photo_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.AddPhotoAlternate,
                        contentDescription = "انتخاب عکس محصول چرم برای مشاوره",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_prompt_input"),
                    placeholder = { Text("سؤال مشتری، حدود قیمت یا مشاوره فروش بنویسید…") },
                    maxLines = 3,
                    shape = RoundedCornerShape(16.dp)
                )
                IconButton(
                    onClick = {
                        val toSend = inputText
                        val img = attachedImageUri
                        inputText = ""
                        attachedImageUri = null
                        onSendPrompt(toSend, img)
                    },
                    enabled = !isRunning && (inputText.isNotBlank() || attachedImageUri != null),
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .testTag("ai_send_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "ارسال به مشاور هوشمند",
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }
    }

    textToSaveRule?.let { replyText ->
        var ruleTitle by remember { mutableStateOf("پاسخ مشاور هوشمند چرم") }
        var keywords by remember { mutableStateOf("چرم طبیعی، قیمت، خرید") }
        AlertDialog(
            onDismissRequest = { textToSaveRule = null },
            title = { Text("ذخیره به عنوان قانون پاسخ خودکار") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = ruleTitle,
                        onValueChange = { ruleTitle = it },
                        label = { Text("عنوان قانون") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = keywords,
                        onValueChange = { keywords = it },
                        label = { Text("کلمات کلیدی (با کاما جدا کنید)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onSaveAsAutoReply(ruleTitle, keywords, replyText)
                    textToSaveRule = null
                }) { Text("ذخیره") }
            },
            dismissButton = {
                TextButton(onClick = { textToSaveRule = null }) { Text("انصراف") }
            }
        )
    }

    textToSendBale?.let { replyText ->
        SendAiReplyToBaleDialog(
            replyText = replyText,
            sendAsVoice = sendAsVoiceMode,
            contacts = contacts,
            crmThreads = crmThreads,
            products = products,
            onDismiss = { textToSendBale = null },
            onSendVoice = { chatId, name ->
                onSendVoiceAdviceToBale(chatId, name, "", replyText)
                textToSendBale = null
            },
            onSendTextOrPhoto = { chatId, name, prod, galleryUri ->
                onSendTextWithPhotoToBale(chatId, name, "", replyText, prod, galleryUri)
                textToSendBale = null
            }
        )
    }
}

@Composable
private fun SendAiReplyToBaleDialog(
    replyText: String,
    sendAsVoice: Boolean,
    contacts: List<BotContact>,
    crmThreads: List<CrmCustomerThread>,
    products: List<LeatherProduct>,
    onDismiss: () -> Unit,
    onSendVoice: (String, String) -> Unit,
    onSendTextOrPhoto: (String, String, LeatherProduct?, Uri?) -> Unit
) {
    val defaultTarget = crmThreads.firstOrNull()?.chatId ?: contacts.firstOrNull()?.chatId.orEmpty()
    val defaultName = crmThreads.firstOrNull()?.displayName ?: contacts.firstOrNull()?.displayName ?: "مشتری بله"
    var chatId by remember { mutableStateOf(defaultTarget) }
    var customerName by remember { mutableStateOf(defaultName) }
    var selectedProduct by remember { mutableStateOf<LeatherProduct?>(null) }
    var galleryUri by remember { mutableStateOf<Uri?>(null) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            galleryUri = uri
            selectedProduct = null
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (sendAsVoice) "ارسال مشاوره صوتی کوتاه در بله" else "ارسال مشاوره (+ عکس محصول) در بله")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = chatId,
                    onValueChange = { chatId = it },
                    label = { Text("شناسه چت (chat_id) یا @کانال") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (crmThreads.isNotEmpty() || contacts.isNotEmpty()) {
                    Text("انتخاب سریع مشتری:", style = MaterialTheme.typography.labelSmall)
                    CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                        crmThreads.forEach { t ->
                            FilterChip(
                                selected = chatId == t.chatId,
                                onClick = {
                                    chatId = t.chatId
                                    customerName = t.displayName
                                },
                                label = { WrappingChipLabel("${t.displayName} (${t.totalMessageCount})") }
                            )
                        }
                        contacts.forEach { c ->
                            FilterChip(
                                selected = chatId == c.chatId,
                                onClick = {
                                    chatId = c.chatId
                                    customerName = c.displayName
                                },
                                label = { WrappingChipLabel(c.displayName) }
                            )
                        }
                    }
                }
                if (!sendAsVoice) {
                    if (products.isNotEmpty()) {
                        Text("پیوست عکس محصول از کاتالوگ (اختیاری):", style = MaterialTheme.typography.labelSmall)
                        CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                            products.forEach { prod ->
                                FilterChip(
                                    selected = selectedProduct?.id == prod.id,
                                    onClick = {
                                        selectedProduct = if (selectedProduct?.id == prod.id) null else prod
                                        galleryUri = null
                                    },
                                    label = { WrappingChipLabel("${prod.title} (${formatToman(prod.priceToman)})") }
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (galleryUri != null) "عکس گالری پیوست شد (تغییر)" else "یا پیوست عکس از گالری گوشی")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (sendAsVoice) onSendVoice(chatId.trim(), customerName)
                    else onSendTextOrPhoto(chatId.trim(), customerName, selectedProduct, galleryUri)
                },
                enabled = chatId.isNotBlank()
            ) {
                Text(if (sendAsVoice) "ارسال ویس در بله" else "ارسال در بله")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiChatBubble(
    message: AiChatMessage,
    isBusy: Boolean,
    isSpeaking: Boolean = false,
    onExpand: () -> Unit,
    onSpeak: () -> Unit,
    onSendVoiceBale: () -> Unit,
    onCopy: () -> Unit,
    onSaveAsRule: () -> Unit,
    onSendToBale: () -> Unit,
    showActions: Boolean = true
) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (message.fromUser) Alignment.CenterStart else Alignment.CenterEnd
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .leatherStitchBorder(cornerRadius = 18.dp),
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (message.fromUser) 4.dp else 18.dp,
                bottomEnd = if (message.fromUser) 18.dp else 4.dp
            ),
            colors = CardDefaults.cardColors(
                containerColor = if (message.fromUser) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                }
            )
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (message.hasImage) {
                    Text(
                        text = "📎 همراه با تصویر پیوست‌شده",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (!message.fromUser && showActions && message.id != "welcome" && message.id != "welcome_reset") {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onSpeak,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("ai_bubble_tts_${message.id}")
                        ) {
                            Icon(
                                imageVector = if (isSpeaking) Icons.Default.StopCircle else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = if (isSpeaking) "توقف پخش صوتی" else "پخش صوتی پاسخ",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (isSpeaking) "توقف پخش" else "پخش صوتی",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        FilledTonalButton(
                            onClick = onSendVoiceBale,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("ai_bubble_send_voice_${message.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.RecordVoiceOver,
                                contentDescription = "ارسال ویس به مشتری",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("ارسال ویس به مشتری", style = MaterialTheme.typography.labelSmall)
                        }
                        if (message.isConcise) {
                            FilledTonalButton(
                                onClick = onExpand,
                                enabled = !isBusy,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("ai_bubble_expand_${message.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.UnfoldMore,
                                    contentDescription = "توضیح بیشتر",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("توضیح بیشتر", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        TextButton(onClick = onSendToBale) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("ارسال به بله", style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(onClick = onSaveAsRule) {
                            Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("قانون خودکار", style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(onClick = onCopy) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("کپی", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiTrainingKnowledgeTab(
    items: List<AiTrainingItem>,
    syncStatuses: Map<String, KnowledgeItemSyncRecord>,
    onSave: (AiTrainingItem) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onSyncAllToServer: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("قیمت‌گذاری") }
    var content by remember { mutableStateOf("") }

    val categories = listOf("قیمت‌گذاری", "قوانین فروشگاه", "ارسال و تعویض", "پرداخت و اقساط", "پاسخ متداول")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            AtelierBannerHeader(
                badge = "پایگاه دانش اختصاصی فروشگاه",
                title = "آموزش هوش مصنوعی چرم‌یار",
                subtitle = "هر قانون، حدود قیمت، شرایط ارسال یا نکته فروش که اینجا ثبت کنید، علاوه بر پاسخ‌های محلی، به سرور ربات نیز ارسال می‌شود.",
                icon = Icons.Default.School
            )
        }

        item {
            FilledTonalButton(
                onClick = onSyncAllToServer,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("ai_training_sync_all_btn"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("ارسال همه آموزش‌ها به سرور")
            }
        }

        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .leatherStitchBorder(cornerRadius = 18.dp),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("افزودن دانش جدید به AI", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("عنوان (مثلاً تخفیف خرید بالای ۵ میلیون)") },
                        modifier = Modifier.fillMaxWidth().testTag("ai_training_title_input"),
                        singleLine = true
                    )
                    CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                        categories.forEach { cat ->
                            FilterChip(
                                selected = category == cat,
                                onClick = { category = cat },
                                label = { WrappingChipLabel(cat) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        label = { Text("متن آموزش یا قانون فروشگاه *") },
                        placeholder = { Text("مثلاً: ارسال سفارش‌های بالای ۳ میلیون تومان رایگان است و کیف‌های چرم گاوی ۱ سال ضمانت دوخت دارند.") },
                        modifier = Modifier.fillMaxWidth().testTag("ai_training_content_input"),
                        minLines = 3
                    )
                    Button(
                        onClick = {
                            onSave(
                                AiTrainingItem(
                                    id = "",
                                    title = title.trim().ifBlank { category },
                                    category = category,
                                    content = content.trim(),
                                    enabled = true
                                )
                            )
                            title = ""
                            content = ""
                        },
                        enabled = content.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ai_training_save_btn"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("آموزش به هوش مصنوعی")
                    }
                }
            }
        }

        items(items, key = { it.id }) { item ->
            val syncRecord = syncStatuses[item.id]
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(item.category, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                KnowledgeSyncStatusPill(
                                    record = syncRecord,
                                    testTag = "ai_training_sync_status_${item.id}"
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = item.enabled,
                                onCheckedChange = { onToggle(item.id, it) }
                            )
                            IconButton(onClick = { onDelete(item.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "حذف مورد آموزشی", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    if (syncRecord?.status == KnowledgeSyncStatus.ERROR && syncRecord.lastErrorFa.isNotBlank()) {
                        Text(
                            text = syncRecord.lastErrorFa,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Text(
                        text = item.content,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
