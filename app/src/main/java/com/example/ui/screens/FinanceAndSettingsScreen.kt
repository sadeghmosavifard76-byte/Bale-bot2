package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.ScheduleSend
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.NeedsDiscoverySettings
import com.example.ai.TtsConfig
import com.example.ai.VoiceDispatchLogEntry
import com.example.crm.FollowUpSettings
import com.example.data.local.CustomerRecord
import com.example.data.local.OrderRecord
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.model.BotContact
import com.example.data.model.BotSettings
import com.example.data.model.CrmCustomerThread
import com.example.data.model.LeatherProduct
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.ui.components.AtelierPrimaryButton
import com.example.ui.components.AtelierSectionHeader
import com.example.ui.components.AtelierTonalButton
import com.example.ui.components.FinancialLedgerSection
import com.example.ui.components.FollowUpSettingsDialog
import com.example.ui.components.HeroBanner
import com.example.ui.components.NeedsDiscoverySettingsDialog
import com.example.ui.components.VoiceSettingsSection
import com.example.ui.components.leatherStitchBorder
import com.example.util.SecretMasker

/**
 * Tab 5 — Finance & Settings Hub:
 * 0: Payments, Bale Wallet, Installments & Invoices (PaymentsScreen)
 * 1: Bot Settings, HTML Export, SAF JSON Backup/Restore (no secrets, no storage permissions), & Optional Cloud Sync
 */
@Composable
fun FinanceAndSettingsScreen(
    links: List<PaymentLink>,
    products: List<LeatherProduct>,
    contacts: List<BotContact>,
    crmThreads: List<CrmCustomerThread>,
    settings: BotSettings,
    isSignedInCloud: Boolean,
    isBusy: Boolean,
    onCreateLink: (PaymentLink) -> Unit,
    onMarkStatus: (String, PaymentStatus) -> Unit,
    onAdvanceOrderStatus: (PaymentLink, PaymentStatus, String) -> Unit,
    onDeleteLink: (String) -> Unit,
    onSendToBale: (PaymentLink) -> Unit,
    onOpenBotSettings: () -> Unit,
    onOpenHtmlExport: () -> Unit,
    onExportJsonBackup: () -> Unit,
    onRestoreJsonBackup: () -> Unit,
    onTriggerCloudSync: () -> Unit,
    onSignOut: (() -> Unit)?,
    dynamicGeminiTtsModels: List<String> = emptyList(),
    isLoadingGeminiTtsModels: Boolean = false,
    voiceDispatchLogs: List<VoiceDispatchLogEntry> = emptyList(),
    onRefreshGeminiTtsModels: () -> Unit = {},
    onPreviewTtsVoice: (TtsConfig, (Boolean, String) -> Unit) -> Unit = { _, _ -> },
    onSaveDefaultTtsConfig: (TtsConfig) -> Unit = {},
    onSaveNeedsDiscoverySettings: (NeedsDiscoverySettings) -> Unit = {},
    financialEvents: List<FinancialEventEntity> = emptyList(),
    orders: List<OrderRecord> = emptyList(),
    customersMap: Map<String, CustomerRecord> = emptyMap(),
    onChangeFinancialEventStatus: (String, String) -> Unit = { _, _ -> },
    onApproveReceipt: (FinancialEventEntity) -> Unit = {},
    onRejectReceipt: (FinancialEventEntity, String) -> Unit = { _, _ -> },
    onSaveFollowUpSettings: (FollowUpSettings) -> Unit = {}
) {
    var selectedSubTab by rememberSaveable { mutableIntStateOf(0) }
    var showNeedsDiscoveryDialog by rememberSaveable { mutableStateOf(false) }
    var showFollowUpSettingsDialog by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = selectedSubTab != 0) {
        selectedSubTab = 0
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = selectedSubTab == 0,
                    onClick = { selectedSubTab = 0 },
                    label = { Text("${stringResource(R.string.finance_tab_payments)} (${links.size})") },
                    leadingIcon = { Icon(Icons.Default.CreditCard, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("finance_subtab_payments")
                )
            }
            item {
                val pendingReceipts = remember(financialEvents) {
                    financialEvents.count {
                        it.financeStatus == FinancialEventEntity.STATUS_AWAITING_RECEIPT_APPROVAL ||
                            (it.eventType == FinancialEventEntity.EVENT_RECEIPT_SUBMITTED &&
                                !it.receiptApproved &&
                                it.financeStatus != FinancialEventEntity.STATUS_PAID &&
                                it.financeStatus != FinancialEventEntity.STATUS_RECEIPT_REJECTED)
                    }
                }
                FilterChip(
                    selected = selectedSubTab == 3,
                    onClick = { selectedSubTab = 3 },
                    label = {
                        Text(
                            if (pendingReceipts > 0) {
                                "در انتظار تأیید رسید ($pendingReceipts)"
                            } else {
                                "رویدادها و رسیدها (${financialEvents.size})"
                            }
                        )
                    },
                    leadingIcon = { Icon(Icons.Default.ReceiptLong, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("finance_subtab_ledger")
                )
            }
            item {
                FilterChip(
                    selected = selectedSubTab == 1,
                    onClick = { selectedSubTab = 1 },
                    label = { Text(stringResource(R.string.finance_tab_settings_backup)) },
                    leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("finance_subtab_settings")
                )
            }
            item {
                FilterChip(
                    selected = selectedSubTab == 2,
                    onClick = { selectedSubTab = 2 },
                    label = { Text(stringResource(R.string.finance_tab_voice)) },
                    leadingIcon = { Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("finance_subtab_voice")
                )
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxSize()) {
            when (selectedSubTab) {
                0 -> PaymentsScreen(
                    links = links,
                    products = products,
                    contacts = contacts,
                    crmThreads = crmThreads,
                    settings = settings,
                    isBusy = isBusy,
                    onCreateLink = onCreateLink,
                    onMarkStatus = onMarkStatus,
                    onAdvanceOrderStatus = onAdvanceOrderStatus,
                    onDeleteLink = onDeleteLink,
                    onSendToBale = onSendToBale,
                    onOpenBotSettings = onOpenBotSettings
                )
                3 -> FinancialLedgerSection(
                    events = financialEvents,
                    orders = orders,
                    customersMap = customersMap,
                    isBusy = isBusy,
                    onChangeStatus = onChangeFinancialEventStatus,
                    onApproveReceipt = onApproveReceipt,
                    onRejectReceipt = onRejectReceipt
                )
                2 -> VoiceSettingsPanel(
                    settings = settings,
                    dynamicGeminiModels = dynamicGeminiTtsModels,
                    isLoadingGeminiModels = isLoadingGeminiTtsModels,
                    voiceDispatchLogs = voiceDispatchLogs,
                    onRefreshGeminiModels = onRefreshGeminiTtsModels,
                    onPreviewVoice = onPreviewTtsVoice,
                    onSaveDefaultVoice = onSaveDefaultTtsConfig
                )
                else -> SettingsAndBackupPanel(
                    settings = settings,
                    isSignedInCloud = isSignedInCloud,
                    isBusy = isBusy,
                    onOpenBotSettings = onOpenBotSettings,
                    onOpenVoiceSettings = { selectedSubTab = 2 },
                    onOpenNeedsDiscoverySettings = { showNeedsDiscoveryDialog = true },
                    onOpenFollowUpSettings = { showFollowUpSettingsDialog = true },
                    onOpenHtmlExport = onOpenHtmlExport,
                    onExportJsonBackup = onExportJsonBackup,
                    onRestoreJsonBackup = onRestoreJsonBackup,
                    onTriggerCloudSync = onTriggerCloudSync,
                    onSignOut = onSignOut
                )
            }
        }
    }

    if (showNeedsDiscoveryDialog) {
        NeedsDiscoverySettingsDialog(
            initial = settings.needsDiscoverySettings(),
            onDismiss = { showNeedsDiscoveryDialog = false },
            onSave = { updated ->
                onSaveNeedsDiscoverySettings(updated)
                showNeedsDiscoveryDialog = false
            }
        )
    }

    if (showFollowUpSettingsDialog) {
        FollowUpSettingsDialog(
            initial = settings.followUpSettings(),
            onDismiss = { showFollowUpSettingsDialog = false },
            onSave = { updated ->
                onSaveFollowUpSettings(updated)
                showFollowUpSettingsDialog = false
            }
        )
    }
}

@Composable
private fun VoiceSettingsPanel(
    settings: BotSettings,
    dynamicGeminiModels: List<String>,
    isLoadingGeminiModels: Boolean,
    voiceDispatchLogs: List<VoiceDispatchLogEntry>,
    onRefreshGeminiModels: () -> Unit,
    onPreviewVoice: (TtsConfig, (Boolean, String) -> Unit) -> Unit,
    onSaveDefaultVoice: (TtsConfig) -> Unit
) {
    var draftTts by remember(
        settings.ttsProvider,
        settings.ttsModel,
        settings.ttsVoiceName,
        settings.ttsStyleInstruction,
        settings.ttsSpeed,
        settings.ttsAllowFallback
    ) {
        mutableStateOf(TtsConfig.fromSettings(settings))
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            HeroBanner(
                badge = "صدای ثابت و باکیفیت",
                title = "تنظیمات صدا و گوینده ربات",
                subtitle = "یک گوینده ثابت برای همه مسیرها انتخاب و پیش‌نمایش کنید. خروجی به‌صورت OGG/Opus با نرمال‌سازی کامل اعداد و قیمت فارسی ارسال می‌شود.",
                icon = Icons.Default.RecordVoiceOver
            )
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth().leatherStitchBorder(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    VoiceSettingsSection(
                        config = draftTts,
                        onConfigChange = { draftTts = it },
                        dynamicGeminiModels = dynamicGeminiModels,
                        isLoadingGeminiModels = isLoadingGeminiModels,
                        onRefreshGeminiModels = onRefreshGeminiModels,
                        onPreviewVoice = onPreviewVoice,
                        onSaveDefaultVoice = onSaveDefaultVoice,
                        voiceDispatchLogs = voiceDispatchLogs,
                        showSaveDefaultButton = true,
                        showDispatchLog = true
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsAndBackupPanel(
    settings: BotSettings,
    isSignedInCloud: Boolean,
    isBusy: Boolean,
    onOpenBotSettings: () -> Unit,
    onOpenVoiceSettings: () -> Unit,
    onOpenNeedsDiscoverySettings: () -> Unit,
    onOpenFollowUpSettings: () -> Unit,
    onOpenHtmlExport: () -> Unit,
    onExportJsonBackup: () -> Unit,
    onRestoreJsonBackup: () -> Unit,
    onTriggerCloudSync: () -> Unit,
    onSignOut: (() -> Unit)?
) {
    val maskedToken = SecretMasker.maskToken(settings.botToken)
    val maskedGemini = SecretMasker.maskToken(settings.geminiApiKey)
    val maskedGapGpt = SecretMasker.maskToken(settings.gapGptApiKey)
    val activeTts = TtsConfig.fromSettings(settings)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            HeroBanner(
                badge = "معماری آفلاین‌محور Room",
                title = "تنظیمات ربات، امنیت و پشتیبان‌گیری",
                subtitle = "داده‌های فروشگاه در ۹ جدول محلی Room نگهداری می‌شوند و توکن‌ها هرگز در فایل پشتیبان یا لاگ‌ها قرار نمی‌گیرند.",
                icon = Icons.Default.Security
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth().leatherStitchBorder(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AtelierSectionHeader(
                        title = "اتصال ربات بله، هوش مصنوعی و درگاه‌ها",
                        subtitle = if (settings.isConfigured) {
                            "توکن ثبت‌شده (پوشانده): $maskedToken"
                        } else {
                            "هنوز توکن ربات بله تنظیم نشده است"
                        }
                    )
                    val activeProvider = settings.aiProviderEnum()
                    val activeModel = settings.activeAiModelLabel()
                    val activeThinking = settings.aiThinkingLevelEnum()
                    val aiReadyLabel = if (settings.isAiReady()) "آماده" else "نیاز به کلید API"
                    Text(
                        text = "موتور هوش مصنوعی فعال: ${activeProvider.faLabel} • مدل: $activeModel ($aiReadyLabel)",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (settings.isAiReady()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = "سطح تفکر فروشنده هوشمند: ${activeThinking.faLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "گوینده ثابت صدا: ${activeTts.effectiveVoiceName()} • مدل: ${activeTts.effectiveModel()} (${activeTts.provider.faLabel})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (maskedGapGpt.isNotEmpty()) {
                        val keyOwnerLabel = if (activeProvider.usesExternalApi) activeProvider.faLabel else "سرویس خارجی AI"
                        Text(
                            text = "کلید $keyOwnerLabel (پوشانده): $maskedGapGpt",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (maskedGemini.isNotEmpty()) {
                        Text(
                            text = "کلید اختصاصی Gemini (پوشانده): $maskedGemini",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val maskedCard = SecretMasker.maskCardDisplayFa(settings.cardNumber, settings.cardOwnerName)
                    if (maskedCard.isNotEmpty()) {
                        Text(
                            text = "کارت بانکی رمزنگاری‌شده: $maskedCard",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val ndCfg = settings.needsDiscoverySettings()
                    Text(
                        text = "نیازسنجی هوشمند مشتری: " + if (ndCfg.enabled) {
                            "فعال • حداکثر ${ndCfg.effectiveMaxQuestions()} سؤال پیش از پیشنهاد"
                        } else {
                            "غیرفعال"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ndCfg.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val fuCfg = settings.followUpSettings()
                    Text(
                        text = "پیگیری خودکار مشتری: " + if (fuCfg.enabled) {
                            "فعال • حداکثر ${fuCfg.effectiveMaxReminders()} یادآوری"
                        } else {
                            "غیرفعال"
                        } + " • یادآور تولد: " + if (fuCfg.birthdayReminderEnabled) "فعال" else "غیرفعال",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (fuCfg.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AtelierPrimaryButton(
                            text = stringResource(R.string.bot_settings),
                            icon = Icons.Default.Settings,
                            onClick = onOpenBotSettings,
                            modifier = Modifier.weight(1f).testTag("settings_hub_open_bot_settings_btn")
                        )
                        AtelierTonalButton(
                            text = "تنظیمات صدا",
                            icon = Icons.Default.RecordVoiceOver,
                            onClick = onOpenVoiceSettings,
                            modifier = Modifier.weight(1f).testTag("settings_hub_open_voice_btn")
                        )
                    }
                    AtelierTonalButton(
                        text = "تنظیمات نیازسنجی مشتری (سؤال‌ها و دکمه‌ها)",
                        icon = Icons.Default.Psychology,
                        onClick = onOpenNeedsDiscoverySettings,
                        modifier = Modifier.fillMaxWidth().testTag("settings_hub_open_needs_discovery_btn")
                    )
                    AtelierTonalButton(
                        text = "تنظیمات پیگیری خودکار و یادآور تولد",
                        icon = Icons.Default.ScheduleSend,
                        onClick = onOpenFollowUpSettings,
                        modifier = Modifier.fillMaxWidth().testTag("settings_hub_open_followup_btn")
                    )
                    AtelierTonalButton(
                        text = stringResource(R.string.export_html),
                        icon = Icons.Default.Code,
                        onClick = onOpenHtmlExport,
                        modifier = Modifier.fillMaxWidth().testTag("settings_hub_html_export_btn")
                    )
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth().leatherStitchBorder(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AtelierSectionHeader(
                        title = stringResource(R.string.backup_section_title),
                        subtitle = stringResource(R.string.backup_section_subtitle)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AtelierPrimaryButton(
                            text = stringResource(R.string.action_backup_json),
                            icon = Icons.Default.Download,
                            enabled = !isBusy,
                            onClick = onExportJsonBackup,
                            modifier = Modifier.weight(1f).testTag("backup_export_json_btn")
                        )
                        AtelierTonalButton(
                            text = stringResource(R.string.action_restore_json),
                            icon = Icons.Default.UploadFile,
                            enabled = !isBusy,
                            onClick = onRestoreJsonBackup,
                            modifier = Modifier.weight(1f).testTag("backup_restore_json_btn")
                        )
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth().leatherStitchBorder(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AtelierSectionHeader(
                        title = "همگام‌سازی ابری اختیاری (Firestore)",
                        subtitle = if (isSignedInCloud) {
                            "متصل به حساب گوگل — کنترل تداخل خودکار بر اساس زمان بروزرسانی (updatedAt)"
                        } else {
                            "اپ در حالت آفلاین محلی فعال است. در صورت ورود با گوگل می‌توانید همگام‌سازی ابری انجام دهید."
                        }
                    )
                    if (isSignedInCloud) {
                        AtelierTonalButton(
                            text = "همگام‌سازی دستی با Firestore",
                            icon = Icons.Default.CloudSync,
                            enabled = !isBusy,
                            onClick = onTriggerCloudSync,
                            modifier = Modifier.fillMaxWidth().testTag("cloud_sync_firestore_btn")
                        )
                    }
                    if (onSignOut != null) {
                        Spacer(Modifier.height(2.dp))
                        OutlinedButton(
                            onClick = onSignOut,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings_sign_out_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isSignedInCloud) stringResource(R.string.sign_out) else "بازگشت به صفحه ورود گوگل",
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}
