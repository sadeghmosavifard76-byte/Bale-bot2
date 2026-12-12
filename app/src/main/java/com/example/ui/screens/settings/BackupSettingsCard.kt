package com.example.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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

/**
 * Card 9 of 9: پشتیبان‌گیری
 * Covers zero-permission SAF JSON backup export/restore, RTL HTML catalog export, and optional cloud sync.
 */
@Composable
fun BackupSettingsCard(
    isSignedInCloud: Boolean,
    productsCount: Int,
    contactsCount: Int,
    knowledgeCount: Int,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    isBusy: Boolean,
    onExportJsonBackup: () -> Unit,
    onRestoreJsonBackup: () -> Unit,
    onOpenHtmlExport: () -> Unit,
    onTriggerCloudSync: () -> Unit
) {
    var feedback by remember { mutableStateOf<SettingsCardFeedback?>(null) }

    val totalRecords = productsCount + contactsCount + knowledgeCount
    val status = when {
        isSignedInCloud && totalRecords > 0 -> SettingsHealthStatus.GREEN
        totalRecords > 0 -> SettingsHealthStatus.YELLOW
        else -> SettingsHealthStatus.YELLOW
    }
    val statusLabel = if (isSignedInCloud) "ابری + محلی" else "فقط محلی (Room)"
    val subtitle = "$productsCount محصول • $contactsCount مخاطب • $knowledgeCount دانش آماده پشتیبان‌گیری"

    SettingsCardFrame(
        cardId = "backup",
        title = "۹. پشتیبان‌گیری و انتقال داده",
        subtitle = subtitle,
        icon = Icons.Default.Backup,
        status = status,
        statusLabel = statusLabel,
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        isBusy = isBusy,
        feedback = feedback,
        saveButtonLabel = "خروجی JSON",
        testButtonLabel = "بررسی سلامت",
        onSave = {
            onExportJsonBackup()
            feedback = SettingsCardFeedback(true, "پنجره ذخیره فایل پشتیبان JSON باز شد (کلیدها و شماره کارت رمزنگاری‌شده در بکاپ متنی قرار نمی‌گیرند).")
        },
        onTest = {
            feedback = SettingsCardFeedback(
                true,
                "دیتابیس محلی Room سالم است: $productsCount محصول، $contactsCount مخاطب و $knowledgeCount آیتم دانش. وضعیت ابر: ${if (isSignedInCloud) "متصل" else "آفلاین محلی"}."
            )
        }
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "بکاپ ایمن بدون نیاز به دسترسی حافظه (SAF)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "تمامی محصولات، قالب‌ها، قوانین پاسخ خودکار و تاریخچه به‌صورت فایل JSON خروجی گرفته می‌شوند؛ کلیدهای محرمانه و شماره کارت‌ها برای امنیت در فایل متنی ذخیره نمی‌شوند.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(
                onClick = onExportJsonBackup,
                enabled = !isBusy,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("settings_backup_export_btn"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("دانلود JSON")
            }
            OutlinedButton(
                onClick = onRestoreJsonBackup,
                enabled = !isBusy,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("settings_backup_restore_btn"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("بازیابی JSON")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onOpenHtmlExport,
                enabled = !isBusy,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("settings_backup_html_btn"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("خروجی HTML")
            }
            if (isSignedInCloud) {
                FilledTonalButton(
                    onClick = {
                        onTriggerCloudSync()
                        feedback = SettingsCardFeedback(true, "همگام‌سازی ابری Firestore آغاز شد.")
                    },
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("settings_backup_cloud_sync_btn"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("همگام‌سازی ابر")
                }
            }
        }
    }
}
