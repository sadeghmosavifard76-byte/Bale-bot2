package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.BaleWebhookStatus
import com.example.data.model.BotSettings

@Composable
fun BotSettingsDialog(
    initial: BotSettings,
    webhookStatus: BaleWebhookStatus?,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (BotSettings, Boolean) -> Unit,
    onRegisterCommands: () -> Unit,
    onRefreshWebhook: () -> Unit,
    onUpdateWebhook: (String) -> Unit
) {
    var botToken by remember(initial) { mutableStateOf(initial.botToken) }
    var shopName by remember(initial) { mutableStateOf(initial.shopName) }
    var providerToken by remember(initial) { mutableStateOf(initial.paymentProviderToken) }
    var defaultGateway by remember(initial) { mutableStateOf(initial.defaultCardOrGateway) }
    var welcomeMessage by remember(initial) { mutableStateOf(initial.welcomeMessage) }
    var aiAutoAssist by remember(initial) { mutableStateOf(initial.aiAutoAssistEnabled) }
    var webhookUrl by remember(webhookStatus) { mutableStateOf(webhookStatus?.url.orEmpty()) }

    LaunchedEffect(initial.botToken) {
        if (initial.botToken.isNotBlank()) {
            onRefreshWebhook()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تنظیمات و امکانات ربات بله") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = shopName,
                    onValueChange = { shopName = it },
                    label = { Text("نام فروشگاه چرم") },
                    modifier = Modifier.fillMaxWidth().testTag("settings_shop_name_input"),
                    singleLine = true
                )
                OutlinedTextField(
                    value = botToken,
                    onValueChange = { botToken = it },
                    label = { Text("توکن ربات بله (دریافتی از @BotFather)") },
                    modifier = Modifier.fillMaxWidth().testTag("settings_bot_token_input"),
                    singleLine = true
                )
                if (initial.botUsername.isNotBlank()) {
                    Text(
                        text = "ربات متصل: ${initial.botDisplayName} (${initial.botUsername})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                OutlinedTextField(
                    value = providerToken,
                    onValueChange = { providerToken = it },
                    label = { Text("توکن درگاه پرداخت بله (provider_token برای sendInvoice)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = defaultGateway,
                    onValueChange = { defaultGateway = it },
                    label = { Text("لینک درگاه پیش‌فرض (زرین‌پال/آیدی‌پی) یا شماره کارت") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = welcomeMessage,
                    onValueChange = { welcomeMessage = it },
                    label = { Text("پیام خوش‌آمدگویی ربات (/start)") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("فعال‌سازی دستیار مشاور هوشمند AI", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = aiAutoAssist, onCheckedChange = { aiAutoAssist = it })
                }

                HorizontalDivider()

                Text("امکانات پیشرفته ربات بله", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FilledTonalButton(
                    onClick = onRegisterCommands,
                    enabled = botToken.isNotBlank() && !isBusy,
                    modifier = Modifier.fillMaxWidth().testTag("register_bale_commands_btn"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("ثبت ۶ دستور منوی فروشگاه (/catalog, /sizes, /pay…)")
                }

                OutlinedTextField(
                    value = webhookUrl,
                    onValueChange = { webhookUrl = it },
                    label = { Text("آدرس Webhook (خالی برای دریافت مستقیم getUpdates)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                if (webhookStatus != null) {
                    Text(
                        text = "وضعیت فعلی وبهوک: ${webhookStatus.url.ifBlank { "غیرفعال (حالت Polling)" }} | صف پیام‌ها: ${webhookStatus.pendingUpdateCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onUpdateWebhook(webhookUrl) },
                        enabled = botToken.isNotBlank() && !isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("تنظیم/حذف Webhook")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            botToken = botToken.trim(),
                            shopName = shopName.trim().ifBlank { "چرم‌سرای اصیل" },
                            paymentProviderToken = providerToken.trim(),
                            defaultCardOrGateway = defaultGateway.trim(),
                            welcomeMessage = welcomeMessage.trim(),
                            aiAutoAssistEnabled = aiAutoAssist
                        ),
                        botToken.isNotBlank()
                    )
                    onDismiss()
                },
                enabled = !isBusy,
                modifier = Modifier.testTag("save_bot_settings_btn")
            ) {
                Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("ذخیره و تست اتصال")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("بستن") }
        }
    )
}

@Composable
fun HtmlExportDialog(
    htmlContent: String,
    onDismiss: () -> Unit,
    onCopied: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("خروجی فایل HTML پنل و کاتالوگ") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "کد کامل تک‌فایلی HTML راست‌به‌چپ شامل جستجو، دسته‌بندی محصولات چرم، آمار پاسخ‌های خودکار و لینک‌های پرداخت آماده است:",
                    style = MaterialTheme.typography.bodySmall
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 240.dp)
                ) {
                    Text(
                        text = htmlContent.take(2500) + if (htmlContent.length > 2500) "\n… (${htmlContent.length} کاراکتر)" else "",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp)
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(htmlContent))
                        onCopied()
                    },
                    modifier = Modifier.testTag("copy_html_btn")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("کپی HTML")
                }
                Button(
                    onClick = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/html"
                            putExtra(Intent.EXTRA_SUBJECT, "charmyar-bale-dashboard.html")
                            putExtra(Intent.EXTRA_TEXT, htmlContent)
                        }
                        context.startActivity(Intent.createChooser(intent, "ارسال یا ذخیره فایل HTML"))
                    },
                    modifier = Modifier.testTag("share_html_btn")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("ارسال فایل")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("بستن") }
        }
    )
}
