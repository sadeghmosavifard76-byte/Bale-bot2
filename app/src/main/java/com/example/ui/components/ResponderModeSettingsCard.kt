package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.ActiveResponderBannerInfo
import com.example.data.model.ActiveResponderStatus
import com.example.data.model.BotSettings
import com.example.data.model.ResponderMode
import com.example.ui.theme.atelierColors

/**
 * Responder Mode Card inside Settings Group 2 (فروش و پاسخگویی):
 * - SERVER (default): server handles customers; phone background polling & WorkManager stay OFF.
 * - PHONE (manual): confirms duplicate-reply warning via AlertDialog before enabling.
 * - AUTO_FAILOVER (optional): phone activates only when phone is online and server fails health checks
 *   continuously for >= 3 minutes, and immediately stops + syncs on server recovery.
 */
@Composable
fun ResponderModeSettingsCard(
    settings: BotSettings,
    activeBanner: ActiveResponderBannerInfo,
    onSelectMode: (ResponderMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeMode = settings.responderModeEnum()
    var showPhoneConfirmDialog by remember { mutableStateOf(false) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .leatherStitchBorder(cornerRadius = 18.dp)
            .testTag("settings_card_responder_mode"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "پاسخگوی مشتریان (سرور یا گوشی)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = activeBanner.titleFa,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            ResponderOptionRow(
                title = "سرور (پیش‌فرض و پیشنهادی)",
                subtitle = "پاسخ‌گویی ۲۴ ساعته برعهده سرور است. پایش مستقیم و پس‌زمینه گوشی کاملاً خاموش می‌ماند تا پاسخ تکراری نرود.",
                icon = Icons.Default.CloudQueue,
                selected = activeMode == ResponderMode.SERVER,
                testTagName = "responder_mode_server",
                onClick = {
                    if (activeMode != ResponderMode.SERVER) {
                        onSelectMode(ResponderMode.SERVER)
                    }
                }
            )

            ResponderOptionRow(
                title = "گوشی (دستی با هشدار)",
                subtitle = "گوشی مستقیماً پیام‌های بله را بررسی و پاسخ می‌دهد. فقط زمانی روشن کنید که سرور خاموش باشد.",
                icon = Icons.Default.PhoneAndroid,
                selected = activeMode == ResponderMode.PHONE,
                testTagName = "responder_mode_phone",
                onClick = {
                    if (activeMode != ResponderMode.PHONE) {
                        showPhoneConfirmDialog = true
                    }
                }
            )

            ResponderOptionRow(
                title = "خودکار (جایگزین در قطعی ۳ دقیقه‌ای سرور)",
                subtitle = "اگر اینترنت گوشی وصل باشد و سرور ۳ دقیقه پشت‌سرهم پاسخ ندهد، گوشی موقتاً پاسخ می‌دهد و با برگشت سرور خودکار متوقف می‌شود.",
                icon = Icons.Default.Security,
                selected = activeMode == ResponderMode.AUTO_FAILOVER,
                testTagName = "responder_mode_auto_failover",
                onClick = {
                    if (activeMode != ResponderMode.AUTO_FAILOVER) {
                        onSelectMode(ResponderMode.AUTO_FAILOVER)
                    }
                }
            )

            if (activeBanner.status == ActiveResponderStatus.PHONE_MANUAL) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "حالت گوشی روشن است؛ مطمئن شوید سرویس پاسخگویی روی سرور خاموش است تا پیام تکراری ارسال نشود.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
        }
    }

    if (showPhoneConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showPhoneConfirmDialog = false },
            modifier = Modifier.testTag("phone_responder_warning_dialog"),
            icon = {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary
                )
            },
            title = {
                Text("هشدار امکان پاسخ تکراری", fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    text = "اگر سرور ربات بله هم‌زمان روشن باشد، روشن کردن پاسخگوی دستی گوشی باعث می‌شود هر مشتری دو پاسخ دریافت کند. ادامه می‌دهید؟",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPhoneConfirmDialog = false
                        onSelectMode(ResponderMode.PHONE)
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_phone_responder_btn")
                ) {
                    Text("بله، گوشی پاسخ دهد")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showPhoneConfirmDialog = false },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cancel_phone_responder_btn")
                ) {
                    Text("انصراف")
                }
            }
        )
    }
}

@Composable
private fun ResponderOptionRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    testTagName: String,
    onClick: () -> Unit
) {
    val atelier = MaterialTheme.atelierColors
    val borderColor = if (selected) atelier.success else MaterialTheme.colorScheme.outlineVariant
    val bgColor = if (selected) atelier.success.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (selected) 1.5.dp else 0.75.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(testTagName)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = selected,
                onClick = null // Row handles accessible 48dp+ touch target
            )
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) atelier.success else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
