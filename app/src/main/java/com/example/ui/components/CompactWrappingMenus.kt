package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Data item for [CompactBottomNavigationBar] and [CompactWrappingTabBar].
 */
data class CompactNavItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val badgeCount: Int = 0,
    val testTag: String = ""
)

/**
 * Compact, zero-horizontal-scroll bottom navigation bar designed specifically for 360dp+ mobile
 * screens and large accessibility font scales:
 *
 * - Normal font scale (`<= 1.25f`) and width `>= 340.dp`: all items fit in one tidy row with
 *   icon + short text that can wrap onto 2 lines (`softWrap = true`, never ellipsized/clipped).
 * - Large font scale (`> 1.25f`) or ultra-narrow width (`< 340.dp`): automatically switches into
 *   a compact 2-row grid (e.g., 3 items + 2 items) so every label has generous horizontal room
 *   and wraps cleanly without clipping or horizontal scrolling.
 * - Always respects `WindowInsets.navigationBars` via [navigationBarsPadding] and enforces
 *   `>= 48.dp` touch targets.
 */
@Composable
fun CompactBottomNavigationBar(
    items: List<CompactNavItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val fontScale = LocalDensity.current.fontScale

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant
            )
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            ) {
                val useTwoRowGrid = items.size > 3 && (fontScale > 1.25f || maxWidth < 340.dp)
                if (useTwoRowGrid) {
                    val splitIndex = (items.size + 1) / 2 // 5 -> 3 on top row, 2 on bottom row
                    val rows = listOf(items.take(splitIndex), items.drop(splitIndex))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bottom_nav_two_row_grid"),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        rows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                rowItems.forEach { item ->
                                    CompactBottomNavCell(
                                        item = item,
                                        isSelected = item.id == selectedId,
                                        onClick = { onSelect(item.id) },
                                        horizontalLayout = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bottom_nav_single_row"),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items.forEach { item ->
                            CompactBottomNavCell(
                                item = item,
                                isSelected = item.id == selectedId,
                                onClick = { onSelect(item.id) },
                                horizontalLayout = false,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactBottomNavCell(
    item: CompactNavItem,
    isSelected: Boolean,
    onClick: () -> Unit,
    horizontalLayout: Boolean,
    modifier: Modifier = Modifier
) {
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val contentColor = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .semantics {
                selected = isSelected
                role = Role.Tab
            }
            .clickable(onClick = onClick)
            .let { if (item.testTag.isNotBlank()) it.testTag(item.testTag) else it }
    ) {
        if (horizontalLayout) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                NavIconBadge(icon = item.icon, badgeCount = item.badgeCount, tint = contentColor)
                Spacer(Modifier.width(5.dp))
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = contentColor,
                    textAlign = TextAlign.Center,
                    softWrap = true,
                    maxLines = 2,
                    overflow = TextOverflow.Visible
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                NavIconBadge(icon = item.icon, badgeCount = item.badgeCount, tint = contentColor)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = contentColor,
                    textAlign = TextAlign.Center,
                    softWrap = true,
                    maxLines = 2,
                    overflow = TextOverflow.Visible
                )
            }
        }
    }
}

@Composable
private fun NavIconBadge(
    icon: ImageVector,
    badgeCount: Int,
    tint: androidx.compose.ui.graphics.Color
) {
    BadgedBox(
        badge = {
            if (badgeCount > 0) {
                Badge(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary
                ) {
                    Text(
                        text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * Compact multi-row wrapping tab bar (`FlowRow`) replacing both M3 `TabRow` (which clips Persian
 * labels on 360dp / large font) and `LazyRow` sub-tab strips (which hide tabs behind horizontal scroll).
 *
 * Every tab shows an optional icon + short wrapping text + optional count badge, wraps naturally
 * onto 2+ lines at large font scales without truncation, and guarantees `>= 48.dp` touch target height.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompactWrappingTabBar(
    items: List<CompactNavItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    containerTag: String = ""
) {
    val fontScale = LocalDensity.current.fontScale
    val maxPerRow = when {
        items.size <= 2 -> items.size.coerceAtLeast(1)
        items.size == 3 -> if (fontScale > 1.4f) 2 else 3
        items.size == 4 -> 2 // Clean symmetric 2x2 grid at 360dp (normal & large font)
        else -> if (fontScale > 1.35f) 2 else 3 // 5+ items: 3+2 at normal, 2+2+1 at large font
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .let { if (containerTag.isNotBlank()) it.testTag(containerTag) else it },
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                maxItemsInEachRow = maxPerRow
            ) {
                items.forEach { item ->
                    val isSelected = item.id == selectedId
                    CompactWrapSelectablePill(
                        label = item.label,
                        selected = isSelected,
                        onClick = { onSelect(item.id) },
                        icon = item.icon,
                        badgeCount = item.badgeCount,
                        role = Role.Tab,
                        modifier = Modifier
                            .weight(1f)
                            .let { if (item.testTag.isNotBlank()) it.testTag(item.testTag) else it }
                    )
                }
            }
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            )
        }
    }
}

/**
 * Reusable zero-horizontal-scroll wrapping chip container (`FlowRow`) for filter strips,
 * category pickers, sort selectors, and quick-action tags across the entire app.
 * Automatically caps items per row at large accessibility font scales so chips stay legible
 * and wrap cleanly onto multiple rows without ever clipping on 360dp screens.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompactWrappingChipGroup(
    modifier: Modifier = Modifier,
    horizontalSpacing: Dp = 6.dp,
    verticalSpacing: Dp = 6.dp,
    content: @Composable () -> Unit
) {
    val fontScale = LocalDensity.current.fontScale
    val maxPerRow = if (fontScale > 1.45f) 3 else Int.MAX_VALUE
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(horizontalSpacing),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
        maxItemsInEachRow = maxPerRow
    ) {
        content()
    }
}

/**
 * Compact, large-font-safe selectable pill (chip/tab) whose text ALWAYS wraps cleanly instead of
 * clipping or scrolling off-screen on 360dp phones at large accessibility font scales.
 */
@Composable
fun CompactWrapSelectablePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    badgeCount: Int = 0,
    role: Role = Role.Checkbox
) {
    val bgColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    }
    val fgColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(if (selected) 1.25.dp else 0.75.dp, borderColor),
        modifier = modifier
            .heightIn(min = 48.dp)
            .defaultMinSize(minWidth = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .semantics {
                this.selected = selected
                this.role = role
            }
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.primary else fgColor,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = fgColor,
                textAlign = TextAlign.Center,
                softWrap = true,
                maxLines = 3,
                overflow = TextOverflow.Visible,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (badgeCount > 0) {
                Surface(
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
        }
    }
}

/**
 * Wrapping text composable for Material 3 [androidx.compose.material3.FilterChip] and
 * [androidx.compose.material3.AssistChip] labels so text wraps cleanly at large font scales
 * instead of clipping horizontally.
 */
@Composable
fun WrappingChipLabel(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        softWrap = true,
        maxLines = 3,
        overflow = TextOverflow.Visible,
        modifier = modifier.padding(vertical = 2.dp)
    )
}
