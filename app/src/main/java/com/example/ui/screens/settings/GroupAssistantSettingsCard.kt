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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.crm.JalaliCalendarUtil
import com.example.data.local.GroupAdminEntry
import com.example.data.local.GroupBotConfig
import com.example.data.local.GroupBotMode
import com.example.data.local.PendingGroupLearning
import com.example.ui.theme.atelierColors

/**
 * Settings card for Bale Group & Supergroup controls:
 * - Per-group mode: SELLER (default) vs authorized TEAM_ASSISTANT (allowlist controlled only by app manager)
 * - Defined admins allowlist (only defined admins can instruct/teach the bot -> KnowledgeItem)
 * - Opt-in group conversation learning switch + manager approval queue (PII scrubbed before storage).
 */
@Composable
fun GroupAssistantSettingsCard(
    managedGroups: List<GroupBotConfig>,
    definedAdmins: List<GroupAdminEntry>,
    pendingLearnings: List<PendingGroupLearning>,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    isBusy: Boolean,
    onAddOrUpdateGroup: (chatId: String, title: String, mode: GroupBotMode, authorized: Boolean, learning: Boolean) -> Unit,
    onSetGroupMode: (chatId: String, mode: GroupBotMode, authorized: Boolean) -> Unit,
    onSetGroupLearning: (chatId: String, enabled: Boolean) -> Unit,
    onRemoveGroup: (chatId: String) -> Unit,
    onAddAdmin: (identifier: String, displayName: String) -> Unit,
    onRemoveAdmin: (adminId: String) -> Unit,
    onApproveLearning: (learningId: String) -> Unit,
    onRejectLearning: (learningId: String) -> Unit
) {
    val atelier = MaterialTheme.atelierColors
    var newAdminIdentifier by remember { mutableStateOf("") }
    var newAdminName by remember { mutableStateOf("") }
    var newGroupId by remember { mutableStateOf("") }
    var newGroupTitle by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<SettingsCardFeedback?>(null) }

    val authorizedTeamCount = remember(managedGroups) {
        managedGroups.count { it.isEffectiveTeamAssistant() }
    }
    val pendingCount = remember(pendingLearnings) {
        pendingLearnings.count { it.status == PendingGroupLearning.STATUS_PENDING }
    }

    val status = when {
        pendingCount > 0 -> SettingsHealthStatus.YELLOW
        authorizedTeamCount > 0 && definedAdmins.isNotEmpty() -> SettingsHealthStatus.GREEN
        managedGroups.isNotEmpty() -> SettingsHealthStatus.GREEN
        else -> SettingsHealthStatus.YELLOW
    }
    val statusLabel = when {
        pendingCount > 0 -> "$pendingCount یادگیری در انتظار تأیید"
        authorizedTeamCount > 0 -> "$authorizedTeamCount گروه دستیار تیم"
        else -> "حالت پیش‌فرض فروشنده"
    }

    SettingsCardFrame(
        cardId = "group_assistant",
        title = "مدیریت گروه‌های بله و دستیار تیم",
        subtitle = "حالت هر گروه (فروشنده/دستیار)، ادمین‌های مجاز و تأیید یادگیری مکالمات",
        icon = Icons.Default.Groups,
        status = status,
        statusLabel = statusLabel,
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        isBusy = isBusy,
        feedback = feedback,
        saveButtonLabel = "ثبت گروه جدید",
        testButtonLabel = "وضعیت امنیت",
        onSave = {
            if (newGroupId.isNotBlank()) {
                onAddOrUpdateGroup(
                    newGroupId.trim(),
                    newGroupTitle.trim(),
                    GroupBotMode.TEAM_ASSISTANT,
                    true,
                    false
                )
                newGroupId = ""
                newGroupTitle = ""
                feedback = SettingsCardFeedback(
                    isSuccess = true,
                    message = "گروه به فهرست گروه‌های مجاز «دستیار تیم» اضافه شد."
                )
            } else {
                feedback = SettingsCardFeedback(
                    isSuccess = true,
                    message = "تغییرات گروه‌ها و ادمین‌ها به‌صورت آنی ذخیره می‌شوند."
                )
            }
        },
        onTest = {
            feedback = SettingsCardFeedback(
                isSuccess = true,
                message = "محافظت حریم خصوصی فعال است: آمار فروش فقط در $authorizedTeamCount گروه مجاز بدون اطلاعات شخصی مشتری ارسال می‌شود و ${definedAdmins.size} ادمین مجاز آموزش تعریف شده‌اند."
            )
        }
    ) {
        // Bale Group API guide
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "نکات دسترسی ربات در گروه‌های بله:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = "• با افزودن ربات به گروه، آپدیت my_chat_member گروه را خودکار اینجا ثبت می‌کند.\n" +
                        "• در حالت «دستیار تیم» با صدا زدن نام ربات یا @آیدی ربات، آمار تجمیعی فروش (بدون نام، موبایل و آدرس مشتری) ارسال می‌شود.\n" +
                        "• در سایر گروه‌ها هیچ‌وقت آمار یا داده داخلی ارسال نمی‌شود.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.9f)
                )
            }
        }

        // --- Section 1: Defined Admins ---
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.AdminPanelSettings,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "ادمین‌های مجاز برای دستور و آموزش ربات (${definedAdmins.size})",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = "فقط این کاربران می‌توانند در گروه با «آموزش: ...» یا «دستور: ...» نکته جدید در پایگاه دانش ثبت کنند.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = newAdminIdentifier,
                onValueChange = { newAdminIdentifier = it },
                label = { Text("شناسه عددی یا @آیدی ادمین") },
                singleLine = true,
                modifier = Modifier
                    .weight(1.2f)
                    .testTag("group_admin_id_input")
            )
            OutlinedTextField(
                value = newAdminName,
                onValueChange = { newAdminName = it },
                label = { Text("نام (اختیاری)") },
                singleLine = true,
                modifier = Modifier
                    .weight(0.9f)
                    .testTag("group_admin_name_input")
            )
        }
        FilledTonalButton(
            onClick = {
                if (newAdminIdentifier.isNotBlank()) {
                    onAddAdmin(newAdminIdentifier.trim(), newAdminName.trim())
                    newAdminIdentifier = ""
                    newAdminName = ""
                }
            },
            enabled = newAdminIdentifier.isNotBlank() && !isBusy,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("add_group_admin_btn"),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("افزودن به فهرست ادمین‌های مجاز")
        }

        if (definedAdmins.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                definedAdmins.forEach { admin ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = admin.displayName.ifBlank { admin.identifier },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = admin.identifier,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { onRemoveAdmin(admin.id) },
                                modifier = Modifier.testTag("remove_group_admin_${admin.id}")
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "حذف ادمین",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        // --- Section 2: Groups & Per-Group Mode ---
        Text(
            text = "فهرست گروه‌های بله و حالت هر گروه (${managedGroups.size})",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = newGroupId,
                onValueChange = { newGroupId = it },
                label = { Text("شناسه عددی گروه (مثلاً -10012345)") },
                singleLine = true,
                modifier = Modifier
                    .weight(1.2f)
                    .testTag("manual_group_id_input")
            )
            OutlinedTextField(
                value = newGroupTitle,
                onValueChange = { newGroupTitle = it },
                label = { Text("عنوان گروه") },
                singleLine = true,
                modifier = Modifier
                    .weight(0.9f)
                    .testTag("manual_group_title_input")
            )
        }

        if (managedGroups.isEmpty()) {
            Text(
                text = "هنوز گروهی شناسایی نشده است. ربات را به گروه بله اضافه کنید یا شناسه گروه را بالا وارد کرده و «ثبت گروه جدید» را بزنید.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.testTag("managed_groups_list")
            ) {
                managedGroups.forEach { grp ->
                    val isTeam = grp.isEffectiveTeamAssistant()
                    Surface(
                        color = if (isTeam) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = grp.chatTitle.ifBlank { "گروه ${grp.chatId}" },
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "ID: ${grp.chatId} • نوع: ${grp.chatType} • وضعیت ربات: ${grp.botMemberStatus}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { onRemoveGroup(grp.chatId) },
                                    modifier = Modifier.testTag("remove_group_${grp.chatId}")
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "حذف گروه",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = !isTeam,
                                    onClick = {
                                        onSetGroupMode(grp.chatId, GroupBotMode.SELLER, false)
                                    },
                                    label = { Text("فروشنده (پیش‌فرض)", style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag("group_mode_seller_${grp.chatId}")
                                )
                                FilterChip(
                                    selected = isTeam,
                                    onClick = {
                                        onSetGroupMode(grp.chatId, GroupBotMode.TEAM_ASSISTANT, true)
                                    },
                                    label = { Text("دستیار تیم (مجاز)", style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag("group_mode_team_${grp.chatId}")
                                )
                            }

                            if (isTeam) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "یادگیری از مکالمه گروه",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "پاک‌سازی خودکار اطلاعات شخصی و ارسال به صف تأیید مدیر",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = grp.conversationLearningEnabled,
                                        onCheckedChange = { onSetGroupLearning(grp.chatId, it) },
                                        modifier = Modifier.testTag("group_learning_switch_${grp.chatId}")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // --- Section 3: Pending Group Learnings Approval Queue ---
        val pendingItems = pendingLearnings.filter { it.status == PendingGroupLearning.STATUS_PENDING }
        if (pendingItems.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.testTag("pending_group_learnings_section")
            ) {
                Text(
                    text = "صف تأیید یادگیری از مکالمه گروه (${pendingItems.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = atelier.success
                )
                Text(
                    text = "اطلاعات شخصی از متن زیر حذف شده است؛ پس از تأیید شما با تاریخ و منبع وارد پایگاه دانش می‌شود.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                pendingItems.take(8).forEach { draft ->
                    val dateFa = if (draft.capturedAtEpochMs > 0L) {
                        JalaliCalendarUtil.epochMsToJalali(draft.capturedAtEpochMs).format()
                    } else ""
                    Surface(
                        color = atelier.success.copy(alpha = 0.1f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "گروه: ${draft.groupTitle.ifBlank { draft.groupChatId }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (dateFa.isNotBlank()) {
                                    Text(
                                        text = dateFa,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text(
                                text = draft.scrubbedTitle,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = draft.scrubbedContent,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { onApproveLearning(draft.id) },
                                    enabled = !isBusy,
                                    modifier = Modifier
                                        .weight(1.3f)
                                        .height(48.dp)
                                        .testTag("approve_group_learning_${draft.id}"),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("تأیید و ثبت در دانش")
                                }
                                OutlinedButton(
                                    onClick = { onRejectLearning(draft.id) },
                                    enabled = !isBusy,
                                    modifier = Modifier
                                        .weight(0.7f)
                                        .height(48.dp)
                                        .testTag("reject_group_learning_${draft.id}"),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "رد",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("رد")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
