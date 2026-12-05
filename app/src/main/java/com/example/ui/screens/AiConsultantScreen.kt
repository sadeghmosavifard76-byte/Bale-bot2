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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.BotContact
import com.example.ui.AiChatMessage
import com.example.ui.AiStreamState

private val LEATHER_QUICK_PROMPTS = listOf(
    "تفاوت چرم گاوی، بزی و شتر برای کیف اداری چیه؟",
    "راهنمای انتخاب سایز کفش مجلسی چرم برای پای پهن",
    "ست رنگ کیف، کفش و کمربند چرم برای کت‌وشلوار سرمه‌ای",
    "چطور از کیف و کفش چرم طبیعی در باران مراقبت کنیم؟",
    "پیشنهاد هدیه چرم طبیعی برای مدیران با متن آماده بله"
)

@Composable
fun AiConsultantScreen(
    messages: List<AiChatMessage>,
    streamState: AiStreamState,
    contacts: List<BotContact>,
    onSendPrompt: (String, Uri?) -> Unit,
    onSaveAsAutoReply: (String, String, String) -> Unit,
    onSendTextToBale: (String, String) -> Unit,
    onClearChat: () -> Unit
) {
    var inputText by remember { mutableStateOf("") }
    var attachedImageUri by remember { mutableStateOf<Uri?>(null) }
    var textToSaveRule by remember { mutableStateOf<String?>(null) }
    var textToSendBale by remember { mutableStateOf<String?>(null) }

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

    Column(modifier = Modifier.fillMaxSize()) {
        // Header strip
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                            text = "استاد چرم‌یار (مشاور AI فروش)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "متخصص کیف، کفش و چرم طبیعی • تحلیل متن و عکس",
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

        // Quick Domain Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(LEATHER_QUICK_PROMPTS) { prompt ->
                AssistChip(
                    onClick = {
                        onSendPrompt(prompt, null)
                    },
                    label = { Text(prompt, style = MaterialTheme.typography.labelSmall) }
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
                AiChatBubble(
                    message = msg,
                    onCopy = { clipboard.setText(AnnotatedString(msg.text)) },
                    onSaveAsRule = { textToSaveRule = msg.text },
                    onSendToBale = { textToSendBale = msg.text }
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
                                text = "استاد چرم‌یار در حال بررسی و نگارش مشاوره تخصصی…",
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

        // Attached photo preview if any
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
                        imagePicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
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
                    placeholder = { Text("سؤال مشتری یا مشاوره چرم طبیعی را بنویسید…") },
                    maxLines = 3,
                    shape = RoundedCornerShape(16.dp)
                )
                val isRunning = streamState is AiStreamState.Loading || streamState is AiStreamState.Streaming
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
        var keywords by remember { mutableStateOf("چرم طبیعی، مشاوره، خرید") }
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
        var chatId by remember { mutableStateOf(contacts.firstOrNull()?.chatId.orEmpty()) }
        AlertDialog(
            onDismissRequest = { textToSendBale = null },
            title = { Text("ارسال مشاوره به مشتری در بله") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = chatId,
                        onValueChange = { chatId = it },
                        label = { Text("شناسه چت (chat_id) یا @کانال") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (contacts.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(contacts) { c ->
                                FilterChip(
                                    selected = chatId == c.chatId,
                                    onClick = { chatId = c.chatId },
                                    label = { Text(c.displayName) }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSendTextToBale(chatId, replyText)
                        textToSendBale = null
                    },
                    enabled = chatId.isNotBlank()
                ) { Text("ارسال در بله") }
            },
            dismissButton = {
                TextButton(onClick = { textToSendBale = null }) { Text("انصراف") }
            }
        )
    }
}

@Composable
private fun AiChatBubble(
    message: AiChatMessage,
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
            modifier = Modifier.fillMaxWidth(0.92f),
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
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = onCopy) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("کپی", style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(onClick = onSaveAsRule) {
                            Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("ذخیره پاسخ خودکار", style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(onClick = onSendToBale) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("ارسال به بله", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}
