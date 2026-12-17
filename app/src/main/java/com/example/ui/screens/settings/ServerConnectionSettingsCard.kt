package com.example.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.SecretStore
import com.example.data.model.BotSettings
import com.example.data.remote.BotServerApiClient
import com.example.data.remote.ServerUrlValidation
import com.example.ui.components.ProtectedSecretField
import com.example.util.SecretMasker

/**
 * Settings Card: اتصال به سرور (External Bale Bot Server Connection)
 * - «آدرس سرور» (strictly https://)
 * - «کلید مدیر» (encrypted via AndroidKeyStore AES-256-GCM in SecretStore; never logged)
 * - «تست اتصال» (`GET /api/health` with Authorization: Bearer <key>)
 */
@Composable
fun ServerConnectionSettingsCard(
    settings: BotSettings,
    pendingKnowledgeSyncCount: Int,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    isBusy: Boolean,
    onSaveSettings: (BotSettings, Boolean, Set<String>) -> Unit,
    onTestServerConnection: (String, String, (Boolean, String) -> Unit) -> Unit
) {
    var serverUrl by remember(settings.botServerUrl) { mutableStateOf(settings.botServerUrl) }
    var adminKeyInput by remember(settings.serverAdminKey) { mutableStateOf("") }
    var clearAdminKey by remember(settings.serverAdminKey) { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<SettingsCardFeedback?>(null) }

    val cleanUrl = serverUrl.trim().trimEnd('/')
    val urlValidation = remember(cleanUrl) {
        if (cleanUrl.isBlank()) null else BotServerApiClient.validateServerUrl(cleanUrl)
    }
    val isUrlInvalid = urlValidation is ServerUrlValidation.Invalid
    val hasKey = (settings.serverAdminKey.isNotBlank() && !clearAdminKey) || adminKeyInput.isNotBlank()

    val status = when {
        cleanUrl.isBlank() || !hasKey -> SettingsHealthStatus.RED
        isUrlInvalid || pendingKnowledgeSyncCount > 0 -> SettingsHealthStatus.YELLOW
        else -> SettingsHealthStatus.GREEN
    }
    val statusLabel = when {
        cleanUrl.isBlank() -> "بدون آدرس"
        isUrlInvalid -> "خطای HTTPS"
        !hasKey -> "بدون کلید مدیر"
        pendingKnowledgeSyncCount > 0 -> "$pendingKnowledgeSyncCount در صف"
        else -> "متصل (HTTPS)"
    }
    val subtitle = when {
        cleanUrl.isBlank() -> "آدرس HTTPS سرور ربات بله و کلید مدیر را وارد و تست کنید."
        pendingKnowledgeSyncCount > 0 -> "$cleanUrl • $pendingKnowledgeSyncCount مورد آموزش در انتظار ارسال"
        else -> "$cleanUrl • کلید مدیر رمزنگاری‌شده"
    }

    SettingsCardFrame(
        cardId = "bot_server_connection",
        title = "اتصال به سرور",
        subtitle = subtitle,
        icon = Icons.Default.CloudQueue,
        status = status,
        statusLabel = statusLabel,
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        isBusy = isBusy,
        feedback = feedback,
        saveButtonLabel = "ذخیره اتصال سرور",
        testButtonLabel = "تست اتصال",
        onSave = {
            if (cleanUrl.isNotBlank() && urlValidation is ServerUrlValidation.Invalid) {
                feedback = SettingsCardFeedback(false, urlValidation.reasonFa)
                return@SettingsCardFrame
            }
            val cleared = if (clearAdminKey) setOf(SecretStore.KEY_SERVER_ADMIN_KEY) else emptySet()
            val normalizedUrl = (urlValidation as? ServerUrlValidation.Valid)?.normalizedBaseUrl ?: ""
            val updated = settings.clearedSecretsCopyForPartialSave().copy(
                botServerUrl = normalizedUrl,
                serverAdminKey = adminKeyInput.trim()
            )
            onSaveSettings(updated, false, cleared)
            adminKeyInput = ""
            feedback = SettingsCardFeedback(
                true,
                if (normalizedUrl.isBlank()) "اتصال سرور پاک شد." else "آدرس HTTPS و کلید مدیر به‌صورت رمزنگاری‌شده ذخیره شد."
            )
        },
        onTest = {
            val check = BotServerApiClient.validateServerUrl(cleanUrl)
            if (check is ServerUrlValidation.Invalid) {
                feedback = SettingsCardFeedback(false, check.reasonFa)
                return@SettingsCardFrame
            }
            val effectiveKey = if (clearAdminKey) "" else adminKeyInput.trim().ifBlank { settings.serverAdminKey }
            if (effectiveKey.isBlank()) {
                feedback = SettingsCardFeedback(false, "ابتدا «کلید مدیر» را وارد کنید.")
                return@SettingsCardFrame
            }
            val validUrl = (check as ServerUrlValidation.Valid).normalizedBaseUrl
            onTestServerConnection(validUrl, effectiveKey) { ok, msg ->
                feedback = SettingsCardFeedback(ok, msg)
            }
        }
    ) {
        Text(
            text = "اتصال مستقیم اپ به سرور ربات بله برای همگام‌سازی آموزش‌ها، دریافت آمار و مشاهده سفارش‌ها:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = serverUrl,
            onValueChange = {
                serverUrl = it
                feedback = null
            },
            label = { Text("آدرس سرور (فقط https)") },
            placeholder = { Text("https://bot.example.com") },
            singleLine = true,
            isError = isUrlInvalid,
            supportingText = {
                val errMsg = (urlValidation as? ServerUrlValidation.Invalid)?.reasonFa
                Text(
                    text = errMsg ?: "فقط آدرس امن https:// پذیرفته می‌شود (مثلاً https://api.mybot.ir).",
                    color = if (isUrlInvalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_server_url_input")
        )

        ProtectedSecretField(
            inputValue = adminKeyInput,
            onInputChange = {
                adminKeyInput = it
                if (it.isNotBlank()) clearAdminKey = false
                feedback = null
            },
            hasSavedValue = settings.serverAdminKey.isNotBlank(),
            savedMaskedDisplay = SecretMasker.maskToken(settings.serverAdminKey),
            isMarkedForDeletion = clearAdminKey,
            onToggleDelete = { clearAdminKey = !clearAdminKey },
            label = "کلید مدیر (Authorization: Bearer)",
            testTagName = "settings_server_admin_key_input",
            extraHint = "کلید مدیر به‌صورت رمزنگاری‌شده با Android Keystore روی گوشی ذخیره می‌شود و هرگز در لاگ یا فایل پشتیبان قرار نمی‌گیرد."
        )

        if (pendingKnowledgeSyncCount > 0) {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column {
                        Text(
                            text = "$pendingKnowledgeSyncCount مورد آموزش در صف انتظار ارسال به سرور",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Text(
                            text = "به محض برقراری اتصال و ذخیره اطلاعات بالا، موارد صف به‌صورت خودکار ارسال می‌شوند.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
        }
    }
}
