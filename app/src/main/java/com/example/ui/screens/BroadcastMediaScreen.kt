package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.model.BotContact
import com.example.data.model.BroadcastCampaign
import com.example.data.model.ContactSegment
import com.example.data.model.IncomingBaleMessage
import com.example.ui.BroadcastProgress

@Composable
fun BroadcastMediaScreen(
    contacts: List<BotContact>,
    broadcasts: List<BroadcastCampaign>,
    incomingMessages: List<IncomingBaleMessage>,
    broadcastProgress: BroadcastProgress,
    isFetchingUpdates: Boolean,
    isBusy: Boolean,
    onLaunchBroadcast: (String, String, ContactSegment?, String, Uri?, String, String) -> Unit,
    onFetchUpdates: (Boolean) -> Unit,
    onReplyToMessage: (String, String, Uri?) -> Unit,
    onAiReplyToCustomer: (IncomingBaleMessage) -> Unit,
    onAddContact: (BotContact) -> Unit,
    onDeleteContact: (String) -> Unit,
    onCheckChannelMembers: (String) -> Unit
) {
    var selectedSubTab by remember { mutableIntStateOf(0) }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedSubTab) {
            Tab(
                selected = selectedSubTab == 0,
                onClick = { selectedSubTab = 0 },
                text = { Text("پیام انبوه و عکس") }
            )
            Tab(
                selected = selectedSubTab == 1,
                onClick = { selectedSubTab = 1 },
                text = { Text("دریافت عکس و پیام") }
            )
            Tab(
                selected = selectedSubTab == 2,
                onClick = { selectedSubTab = 2 },
                text = { Text("مخاطبین (${contacts.size})") }
            )
        }

        when (selectedSubTab) {
            0 -> BulkBroadcastTab(
                contacts = contacts,
                broadcasts = broadcasts,
                progress = broadcastProgress,
                onLaunchBroadcast = onLaunchBroadcast
            )
            1 -> IncomingMediaInboxTab(
                incomingMessages = incomingMessages,
                isFetching = isFetchingUpdates,
                isBusy = isBusy,
                onFetchUpdates = onFetchUpdates,
                onReplyToMessage = onReplyToMessage,
                onAiReplyToCustomer = onAiReplyToCustomer
            )
            2 -> ContactsManagerTab(
                contacts = contacts,
                onAddContact = onAddContact,
                onDeleteContact = onDeleteContact,
                onCheckChannelMembers = onCheckChannelMembers
            )
        }
    }
}

@Composable
private fun BulkBroadcastTab(
    contacts: List<BotContact>,
    broadcasts: List<BroadcastCampaign>,
    progress: BroadcastProgress,
    onLaunchBroadcast: (String, String, ContactSegment?, String, Uri?, String, String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var messageText by remember { mutableStateOf("") }
    var selectedSegment by remember { mutableStateOf<ContactSegment?>(null) }
    var extraChatIds by remember { mutableStateOf("") }
    var selectedPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var photoUrlFallback by remember { mutableStateOf("") }
    var paymentUrl by remember { mutableStateOf("") }

    // Zero-permission Android Photo Picker (Google Play compliant)
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedPhotoUri = uri
        }
    }

    val targetedSavedCount = remember(contacts, selectedSegment) {
        contacts.count { selectedSegment == null || it.segmentEnum() == selectedSegment }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "ارسال پیام انبوه و ارسال عکس در بله",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("عنوان کمپین (مثلاً تخفیف پاییزه کفش چرم)") },
                        modifier = Modifier.fillMaxWidth().testTag("broadcast_title_input"),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = messageText,
                        onValueChange = { messageText = it },
                        label = { Text("متن پیام یا کپشن عکس *") },
                        modifier = Modifier.fillMaxWidth().testTag("broadcast_message_input"),
                        minLines = 3
                    )

                    // Photo Picker Section
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = {
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.testTag("pick_broadcast_photo_btn"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (selectedPhotoUri != null) "تغییر عکس گالری" else "انتخاب عکس برای ارسال")
                        }
                        if (selectedPhotoUri != null) {
                            IconButton(onClick = { selectedPhotoUri = null }) {
                                Icon(Icons.Default.Clear, contentDescription = "حذف عکس")
                            }
                        }
                    }

                    if (selectedPhotoUri != null) {
                        AsyncImage(
                            model = selectedPhotoUri,
                            contentDescription = "پیش‌نمایش عکس انتخاب‌شده",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(14.dp)),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        OutlinedTextField(
                            value = photoUrlFallback,
                            onValueChange = { photoUrlFallback = it },
                            label = { Text("یا آدرس URL عکس (اختیاری)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    }

                    OutlinedTextField(
                        value = paymentUrl,
                        onValueChange = { paymentUrl = it },
                        label = { Text("لینک دکمه شیشه‌ای پرداخت/سفارش (اختیاری)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    Text(
                        text = "گروه مخاطبین هدف ($targetedSavedCount مخاطب ذخیره‌شده):",
                        style = MaterialTheme.typography.labelMedium
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(
                                selected = selectedSegment == null,
                                onClick = { selectedSegment = null },
                                label = { Text("همه (${contacts.size})") }
                            )
                        }
                        items(ContactSegment.entries) { seg ->
                            FilterChip(
                                selected = selectedSegment == seg,
                                onClick = { selectedSegment = if (selectedSegment == seg) null else seg },
                                label = { Text(seg.faLabel) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = extraChatIds,
                        onValueChange = { extraChatIds = it },
                        label = { Text("شناسه‌های چت یا @کانال اضافی (با کاما جدا کنید)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    if (progress.running) {
                        val ratio = if (progress.total > 0) {
                            (progress.sent + progress.failed).toFloat() / progress.total.toFloat()
                        } else 0f
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "در حال ارسال با صف ایمن بله: ${progress.sent} موفق، ${progress.failed} ناموفق از ${progress.total}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    Button(
                        onClick = {
                            onLaunchBroadcast(
                                title,
                                messageText,
                                selectedSegment,
                                extraChatIds,
                                selectedPhotoUri,
                                photoUrlFallback,
                                paymentUrl
                            )
                        },
                        enabled = !progress.running && (messageText.isNotBlank() || selectedPhotoUri != null || photoUrlFallback.isNotBlank()),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("send_broadcast_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("شروع ارسال پیام انبوه در بله")
                    }
                }
            }
        }

        if (broadcasts.isNotEmpty()) {
            item {
                Text(
                    text = "تاریخچه کمپین‌های پیام انبوه",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            items(broadcasts.sortedByDescending { it.createdAt?.seconds ?: 0L }, key = { it.id }) { bc ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(bc.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(99.dp)
                            ) {
                                Text(
                                    text = bc.statusEnum().faLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(bc.messageText, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        Text(
                            text = "دسته: ${bc.category} | تحویل: ${bc.deliveredCount}/${bc.recipientCount}" +
                                if (bc.hasPhoto) " | همراه با عکس" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IncomingMediaInboxTab(
    incomingMessages: List<IncomingBaleMessage>,
    isFetching: Boolean,
    isBusy: Boolean,
    onFetchUpdates: (Boolean) -> Unit,
    onReplyToMessage: (String, String, Uri?) -> Unit,
    onAiReplyToCustomer: (IncomingBaleMessage) -> Unit
) {
    var autoReplyOnFetch by remember { mutableStateOf(true) }
    var replyingTo by remember { mutableStateOf<IncomingBaleMessage?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "دریافت پیام و عکس مشتریان از ربات بله",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "پیام‌ها و عکس‌های ارسالی مشتریان (getUpdates + getFile) را دریافت و پاسخ دهید.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("اجرای خودکار قوانین پاسخ خودکار هنگام دریافت", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = autoReplyOnFetch, onCheckedChange = { autoReplyOnFetch = it })
                    }
                    Button(
                        onClick = { onFetchUpdates(autoReplyOnFetch) },
                        enabled = !isFetching,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("fetch_bale_updates_btn"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isFetching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("بروزرسانی و دریافت پیام‌ها و عکس‌های جدید بله")
                    }
                }
            }
        }

        if (incomingMessages.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Default.Inbox,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(38.dp)
                        )
                        Text("پیام یا عکسی در صندوق ورودی نیست", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "پس از وارد کردن توکن ربات بله در تنظیمات، دکمه بروزرسانی بالا را بزنید تا پیام‌ها و تصاویر مشتریان نمایش داده شوند.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(incomingMessages, key = { "${it.chatId}_${it.messageId}" }) { msg ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(msg.senderName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    "chat_id: ${msg.chatId}" + if (msg.senderUsername.isNotBlank()) " (@${msg.senderUsername})" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (msg.autoReplied && msg.matchedRuleTitle != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    shape = RoundedCornerShape(99.dp)
                                ) {
                                    Text(
                                        text = "پاسخ خودکار: ${msg.matchedRuleTitle}",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        if (!msg.photoDownloadUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = msg.photoDownloadUrl,
                                contentDescription = "عکس دریافتی از مشتری بله",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(190.dp)
                                    .clip(RoundedCornerShape(14.dp)),
                                contentScale = ContentScale.Crop
                            )
                        }

                        Text(msg.text, style = MaterialTheme.typography.bodyMedium)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { replyingTo = msg },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("پاسخ / ارسال عکس")
                            }
                            OutlinedButton(
                                onClick = { onAiReplyToCustomer(msg) },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("پاسخ هوشمند AI")
                            }
                        }
                    }
                }
            }
        }
    }

    replyingTo?.let { target ->
        ReplyWithOptionalPhotoDialog(
            recipientName = target.senderName,
            onDismiss = { replyingTo = null },
            onSend = { text, uri ->
                onReplyToMessage(target.chatId, text, uri)
                replyingTo = null
            }
        )
    }
}

@Composable
private fun ReplyWithOptionalPhotoDialog(
    recipientName: String,
    onDismiss: () -> Unit,
    onSend: (String, Uri?) -> Unit
) {
    var text by remember { mutableStateOf("") }
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { if (it != null) photoUri = it }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("پاسخ به $recipientName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("متن پاسخ یا کپشن") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3
                )
                FilledTonalButton(
                    onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (photoUri != null) "عکس پیوست شد (تغییر)" else "پیوست عکس از گالری")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSend(text, photoUri) },
                enabled = text.isNotBlank() || photoUri != null
            ) {
                Text("ارسال")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}

@Composable
private fun ContactsManagerTab(
    contacts: List<BotContact>,
    onAddContact: (BotContact) -> Unit,
    onDeleteContact: (String) -> Unit,
    onCheckChannelMembers: (String) -> Unit
) {
    var displayName by remember { mutableStateOf("") }
    var chatId by remember { mutableStateOf("") }
    var segment by remember { mutableStateOf(ContactSegment.VIP) }
    var notes by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("افزودن مخاطب یا کانال بله", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        label = { Text("نام مشتری یا عنوان کانال *") },
                        modifier = Modifier.fillMaxWidth().testTag("contact_name_input"),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = chatId,
                        onValueChange = { chatId = it },
                        label = { Text("شناسه چت (chat_id) یا @آیدی کانال *") },
                        modifier = Modifier.fillMaxWidth().testTag("contact_chatid_input"),
                        singleLine = true
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ContactSegment.entries) { seg ->
                            FilterChip(
                                selected = segment == seg,
                                onClick = { segment = seg },
                                label = { Text(seg.faLabel) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("یادداشت (مثلاً سایز کفش ۴۲، علاقه‌مند به چرم عسلی)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            onAddContact(
                                BotContact(
                                    chatId = chatId.trim(),
                                    displayName = displayName.trim(),
                                    segment = segment.name,
                                    notes = notes.trim()
                                )
                            )
                            displayName = ""
                            chatId = ""
                            notes = ""
                        },
                        enabled = displayName.isNotBlank() && chatId.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().testTag("add_contact_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("ذخیره در لیست ارسال انبوه")
                    }
                }
            }
        }

        items(contacts, key = { it.id }) { contact ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(contact.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "${contact.chatId} • ${contact.segmentEnum().faLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (contact.notes.isNotBlank()) {
                            Text(
                                contact.notes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row {
                        IconButton(onClick = { onCheckChannelMembers(contact.chatId) }) {
                            Icon(Icons.Default.Groups, contentDescription = "استعلام تعداد اعضا")
                        }
                        IconButton(onClick = { onDeleteContact(contact.id) }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "حذف مخاطب",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}
