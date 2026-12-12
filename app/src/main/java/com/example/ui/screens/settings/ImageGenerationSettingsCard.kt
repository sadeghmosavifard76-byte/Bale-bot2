package com.example.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import com.example.data.model.AiProvider
import com.example.data.model.BotSettings

/**
 * Card 4 of 9: تصویرسازی
 * Dedicated image model selector (completely separate from text model) backed by real ListModels / `/models` discovery.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImageGenerationSettingsCard(
    settings: BotSettings,
    cachedImageModels: List<String>,
    isLoadingImageModels: Boolean,
    imageModelsError: String?,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    isBusy: Boolean,
    onRefreshImageModels: ((Boolean, String) -> Unit) -> Unit,
    onSaveImageModel: (String) -> Unit
) {
    var selectedImageModel by remember(settings.aiImageModel) { mutableStateOf(settings.aiImageModel) }
    var feedback by remember { mutableStateOf<SettingsCardFeedback?>(null) }

    val provider = settings.aiProviderEnum()
    val unsupportedProvider = provider == AiProvider.ANTHROPIC_CLAUDE
    val missingExternalKey = provider.usesExternalApi && settings.gapGptApiKey.isBlank()

    val status = when {
        unsupportedProvider || missingExternalKey -> SettingsHealthStatus.RED
        !imageModelsError.isNullOrBlank() -> SettingsHealthStatus.YELLOW
        selectedImageModel.isBlank() && cachedImageModels.isEmpty() -> SettingsHealthStatus.YELLOW
        else -> SettingsHealthStatus.GREEN
    }
    val statusLabel = when {
        unsupportedProvider -> "پشتیبانی نمی‌شود"
        missingExternalKey -> "بدون کلید API"
        !imageModelsError.isNullOrBlank() -> "خطای دسترسی"
        selectedImageModel.isNotBlank() -> "انتخاب‌شده"
        cachedImageModels.isNotEmpty() -> "کش آماده"
        else -> "نیاز به دریافت لیست"
    }
    val subtitle = when {
        unsupportedProvider -> "سرویس مستقیم Claude از تصویرسازی پشتیبانی نمی‌کند."
        selectedImageModel.isNotBlank() -> "مدل تصویر مجزا: $selectedImageModel (${cachedImageModels.size} مدل کش‌شده)"
        cachedImageModels.isNotEmpty() -> "${cachedImageModels.size} مدل تصویر از سرور کشف شده؛ یکی را انتخاب کنید."
        else -> "مدل تصویر جدا از مدل متن با ListModels کشف و کش می‌شود."
    }

    SettingsCardFrame(
        cardId = "image_generation",
        title = "۴. تصویرسازی استودیو چرم",
        subtitle = subtitle,
        icon = Icons.Default.Image,
        status = status,
        statusLabel = statusLabel,
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        isBusy = isBusy || isLoadingImageModels,
        feedback = feedback,
        saveButtonLabel = "ذخیره مدل تصویر",
        testButtonLabel = "کشف مدل‌ها",
        onSave = {
            onSaveImageModel(selectedImageModel.trim())
            feedback = SettingsCardFeedback(
                true,
                if (selectedImageModel.isBlank()) "مدل تصویر روی انتخاب خودکار از لیست کش‌شده ذخیره شد."
                else "مدل تصویر «${selectedImageModel.trim()}» جدا از مدل متن ذخیره شد."
            )
        },
        onTest = {
            onRefreshImageModels { ok, msg ->
                feedback = SettingsCardFeedback(ok, msg)
            }
        }
    ) {
        Text(
            text = "مدل تصویرسازی کاملاً مستقل از مدل متن انتخاب می‌شود و از طریق API واقعی (ListModels یا /models) برای کلید فعلی شما شناسایی و کش می‌گردد.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        FilledTonalButton(
            onClick = {
                onRefreshImageModels { ok, msg ->
                    feedback = SettingsCardFeedback(ok, msg)
                }
            },
            enabled = !isLoadingImageModels && !isBusy,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("settings_refresh_image_models_btn"),
            shape = RoundedCornerShape(12.dp)
        ) {
            if (isLoadingImageModels) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("در حال دریافت لیست مدل‌های تصویر از سرور…")
            } else {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("دریافت و کش مدل‌های مجاز تصویر (ListModels)")
            }
        }

        if (!imageModelsError.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = imageModelsError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        if (cachedImageModels.isNotEmpty()) {
            Text(
                text = "مدل‌های تصویر کش‌شده (${cachedImageModels.size}):",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                cachedImageModels.forEach { modelId ->
                    FilterChip(
                        selected = selectedImageModel == modelId,
                        onClick = { selectedImageModel = modelId },
                        label = { Text(modelId) },
                        modifier = Modifier.testTag("settings_image_model_chip_$modelId")
                    )
                }
            }
        }

        OutlinedTextField(
            value = selectedImageModel,
            onValueChange = { selectedImageModel = it },
            label = { Text("شناسه مدل تصویر (جدا از مدل متن)") },
            placeholder = { Text("از لیست بالا انتخاب کنید یا نام دقیق مدل مجاز را بنویسید") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_image_model_input")
        )
    }
}
