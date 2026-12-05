package com.example.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.data.model.AutoReplyRule
import com.example.data.model.MatchType
import com.example.data.model.RuleCategory

@Composable
fun AutoReplyScreen(
    rules: List<AutoReplyRule>,
    onSaveRule: (AutoReplyRule) -> Unit,
    onToggleRule: (String, Boolean) -> Unit,
    onDeleteRule: (String) -> Unit,
    onTestMessage: (String) -> AutoReplyRule?
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<RuleCategory?>(null) }
    var simulatorInput by remember { mutableStateOf("") }
    var simulatorResult by remember { mutableStateOf<String?>(null) }

    var editingRule by remember { mutableStateOf<AutoReplyRule?>(null) }
    var showRuleDialog by remember { mutableStateOf(false) }

    val totalHits = remember(rules) { rules.sumOf { it.triggerCount } }
    val activeCount = remember(rules) { rules.count { it.active } }

    val filteredRules = remember(rules, searchQuery, selectedCategory) {
        val q = searchQuery.trim().lowercase()
        rules.filter { r ->
            val matchesQuery = q.isEmpty() ||
                r.title.lowercase().contains(q) ||
                r.keywords.lowercase().contains(q) ||
                r.replyText.lowercase().contains(q)
            val matchesCat = selectedCategory == null || r.categoryEnum() == selectedCategory
            matchesQuery && matchesCat
        }.sortedByDescending { it.triggerCount }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Auto-Reply Counter Banner
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "آمار تعداد پاسخ‌های خودکار ربات بله",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = "$totalHits پاسخ خودکار انجام‌شده",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.testTag("total_autoreply_counter")
                            )
                            Text(
                                text = "$activeCount قانون فعال از مجموع ${rules.size} قانون تعریف‌شده",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.Bolt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
            }

            // Live Auto-Reply Simulator
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "تست زنده شبیه‌ساز پاسخ خودکار",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = simulatorInput,
                                onValueChange = { simulatorInput = it },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("autoreply_simulator_input"),
                                placeholder = { Text("مثلاً: ضمانت چرم دارید؟ یا سایز کفش") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )
                            Button(
                                onClick = {
                                    val matched = onTestMessage(simulatorInput)
                                    simulatorResult = if (matched != null) {
                                        "قانون «${matched.title}» فعال شد (+۱ به شمارشگر):\n${matched.replyText}"
                                    } else {
                                        "هیچ قانون فعالی با این پیام تطابق نداشت — این پیام می‌تواند به مشاور هوشمند AI ارجاع شود."
                                    }
                                },
                                enabled = simulatorInput.isNotBlank(),
                                modifier = Modifier.testTag("autoreply_test_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("تست")
                            }
                        }
                        if (simulatorResult != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = simulatorResult!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Search & Category Filters
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("autoreply_search_input"),
                    placeholder = { Text("جستجو در کلمات کلیدی یا متن پاسخ خودکار…") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "پاک کردن")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp)
                )
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text("همه (${rules.size})") }
                        )
                    }
                    items(RuleCategory.entries) { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                            label = { Text(cat.faLabel) }
                        )
                    }
                }
            }

            if (filteredRules.isEmpty()) {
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
                            Text("قانون پاسخ خودکاری یافت نشد", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "دکمه «+» را بزنید تا اولین پاسخ خودکار ربات بله را بسازید.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(filteredRules, key = { it.id }) { rule ->
                    AutoReplyRuleCard(
                        rule = rule,
                        onToggle = { onToggleRule(rule.id, it) },
                        onEdit = {
                            editingRule = rule
                            showRuleDialog = true
                        },
                        onDelete = { onDeleteRule(rule.id) }
                    )
                }
            }
        }

        FloatingActionButton(
            onClick = {
                editingRule = null
                showRuleDialog = true
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_autoreply_fab"),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Icon(Icons.Default.Add, contentDescription = "افزودن پاسخ خودکار")
        }
    }

    if (showRuleDialog) {
        AutoReplyEditorDialog(
            initial = editingRule,
            onDismiss = { showRuleDialog = false },
            onSave = {
                onSaveRule(it)
                showRuleDialog = false
            }
        )
    }
}

@Composable
private fun AutoReplyRuleCard(
    rule: AutoReplyRule,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(99.dp)
                        ) {
                            Text(
                                text = rule.categoryEnum().faLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(99.dp)
                        ) {
                            Text(
                                text = "تعداد اجرا: ${rule.triggerCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = rule.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Switch(checked = rule.active, onCheckedChange = onToggle)
            }

            Text(
                text = "کلمات کلیدی (${rule.matchTypeEnum().faLabel}): ${rule.keywords}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = rule.replyText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, contentDescription = "ویرایش قانون")
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "حذف قانون",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun AutoReplyEditorDialog(
    initial: AutoReplyRule?,
    onDismiss: () -> Unit,
    onSave: (AutoReplyRule) -> Unit
) {
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var keywords by remember { mutableStateOf(initial?.keywords.orEmpty()) }
    var matchType by remember { mutableStateOf(initial?.matchTypeEnum() ?: MatchType.CONTAINS) }
    var category by remember { mutableStateOf(initial?.categoryEnum() ?: RuleCategory.SALES) }
    var replyText by remember { mutableStateOf(initial?.replyText.orEmpty()) }
    var paymentLink by remember { mutableStateOf(initial?.paymentLink.orEmpty()) }
    var active by remember { mutableStateOf(initial?.active ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "افزودن پاسخ خودکار جدید" else "ویرایش پاسخ خودکار") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("عنوان قانون *") },
                    modifier = Modifier.fillMaxWidth().testTag("rule_title_input"),
                    singleLine = true
                )
                OutlinedTextField(
                    value = keywords,
                    onValueChange = { keywords = it },
                    label = { Text("کلمات کلیدی (با کاما یا «،» جدا کنید) *") },
                    modifier = Modifier.fillMaxWidth().testTag("rule_keywords_input"),
                    singleLine = true
                )
                Text("نوع تطابق", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(MatchType.entries) { mt ->
                        FilterChip(
                            selected = matchType == mt,
                            onClick = { matchType = mt },
                            label = { Text(mt.faLabel) }
                        )
                    }
                }
                Text("دسته‌بندی", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(RuleCategory.entries) { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.faLabel) }
                        )
                    }
                }
                OutlinedTextField(
                    value = replyText,
                    onValueChange = { replyText = it },
                    label = { Text("متن پاسخ خودکار *") },
                    modifier = Modifier.fillMaxWidth().testTag("rule_reply_input"),
                    minLines = 3
                )
                OutlinedTextField(
                    value = paymentLink,
                    onValueChange = { paymentLink = it },
                    label = { Text("لینک پرداخت پیوست (اختیاری)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("قانون فعال باشد")
                    Switch(checked = active, onCheckedChange = { active = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        AutoReplyRule(
                            id = initial?.id.orEmpty(),
                            title = title.trim(),
                            keywords = keywords.trim(),
                            matchType = matchType.name,
                            category = category.name,
                            replyText = replyText.trim(),
                            paymentLink = paymentLink.trim().ifBlank { null },
                            active = active,
                            triggerCount = initial?.triggerCount ?: 0L
                        )
                    )
                },
                enabled = title.isNotBlank() && keywords.isNotBlank() && replyText.isNotBlank(),
                modifier = Modifier.testTag("save_rule_button")
            ) {
                Text("ذخیره قانون")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}
