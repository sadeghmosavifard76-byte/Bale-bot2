package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.SecretStore
import com.example.data.model.BotSettings
import com.example.data.model.GatewayType
import com.example.data.model.PaymentLink
import com.example.data.remote.BaleInlineKeyboards
import com.example.finance.BankCardValidator
import com.example.finance.PaymentGatewayCatalog
import com.example.finance.PaymentUrlNormalizer
import com.example.util.SecretMasker

/**
 * Encrypted secret input field with preserve-on-empty semantics:
 * - Leaving the input blank preserves the previously stored encrypted value.
 * - Only tapping the explicit «حذف» button marks the secret for removal on save.
 * - Displays the saved value strictly masked (e.g. `۶۰۳۷ •••• •••• ۱۲۳۴ – موسوی` for bank cards).
 */
@Composable
fun ProtectedSecretField(
    inputValue: String,
    onInputChange: (String) -> Unit,
    hasSavedValue: Boolean,
    savedMaskedDisplay: String,
    isMarkedForDeletion: Boolean,
    onToggleDelete: () -> Unit,
    label: String,
    testTagName: String,
    extraHint: String? = null,
    warningMessage: String? = null,
    maskInputText: Boolean = true
) {
    var visible by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (hasSavedValue) {
            Surface(
                color = if (isMarkedForDeletion) {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                } else {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (isMarkedForDeletion) Icons.Default.DeleteOutline else Icons.Default.Lock,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (isMarkedForDeletion) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (isMarkedForDeletion) {
                                "در انتظار حذف هنگام ذخیره"
                            } else {
                                "ذخیره‌شده: $savedMaskedDisplay"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isMarkedForDeletion) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = onToggleDelete,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("${testTagName}_delete_btn")
                    ) {
                        Icon(
                            imageVector = if (isMarkedForDeletion) Icons.Default.Restore else Icons.Default.DeleteOutline,
                            contentDescription = if (isMarkedForDeletion) "لغو حذف" else "حذف مقدار ذخیره‌شده",
                            modifier = Modifier.size(16.dp),
                            tint = if (isMarkedForDeletion) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (isMarkedForDeletion) "لغو حذف" else "حذف",
                            color = if (isMarkedForDeletion) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        OutlinedTextField(
            value = inputValue,
            onValueChange = onInputChange,
            label = { Text(label) },
            placeholder = {
                Text(
                    text = if (hasSavedValue && !isMarkedForDeletion) {
                        "خالی بگذارید تا مقدار قبلی حفظ شود…"
                    } else {
                        "مقدار جدید را وارد کنید…"
                    },
                    style = MaterialTheme.typography.bodySmall
                )
            },
            visualTransformation = if (!maskInputText || visible) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            trailingIcon = if (maskInputText) {
                {
                    IconButton(
                        onClick = { visible = !visible },
                        modifier = Modifier.testTag("${testTagName}_toggle_visibility")
                    ) {
                        Icon(
                            imageVector = if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = stringResource(
                                if (visible) R.string.cd_hide_secret else R.string.cd_show_secret
                            )
                        )
                    }
                }
            } else null,
            supportingText = if (!extraHint.isNullOrBlank()) {
                { Text(extraHint, style = MaterialTheme.typography.labelSmall) }
            } else null,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTagName),
            singleLine = true
        )

        if (!warningMessage.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.WarningAmber,
                        contentDescription = "هشدار اعتبارسنجی",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = warningMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }
    }
}

/**
 * Full 8-gateway configuration section with per-gateway toggle, link field, live link test,
 * exact visibility status ("در ربات نمایش داده می‌شود / نمی‌شود + علت"), encrypted card/secret controls,
 * and a live preview of the Bale payment menu at the bottom.
 */
@Composable
fun PaymentGatewaySettingsSection(
    initial: BotSettings,
    draftSettings: BotSettings,
    paymentLinks: List<PaymentLink>,
    providerTokenInput: String,
    onProviderTokenInputChange: (String) -> Unit,
    cardNumberInput: String,
    onCardNumberInputChange: (String) -> Unit,
    cardOwnerInput: String,
    onCardOwnerInputChange: (String) -> Unit,
    zarinpalMerchantInput: String,
    onZarinpalMerchantInputChange: (String) -> Unit,
    idpayApiKeyInput: String,
    onIdpayApiKeyInputChange: (String) -> Unit,
    clearedSecrets: Set<String>,
    onToggleClearSecret: (String) -> Unit,
    onUpdateDraft: (BotSettings) -> Unit,
    onTestGatewayLink: (String, (Boolean, String) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val testStates = remember { mutableStateMapOf<GatewayType, Pair<Boolean?, String>>() }
    val statuses = remember(draftSettings, paymentLinks) {
        PaymentGatewayCatalog.resolveAll(draftSettings, paymentLinks)
    }

    val cardValidation = remember(cardNumberInput) {
        BankCardValidator.validate(cardNumberInput)
    }

    val savedCardPreviewFa = remember(initial.cardNumber, initial.cardOwnerName, cardOwnerInput, clearedSecrets) {
        val previewOwner = when {
            SecretStore.KEY_CARD_OWNER in clearedSecrets -> ""
            cardOwnerInput.isNotBlank() -> cardOwnerInput.trim()
            else -> initial.cardOwnerName
        }
        SecretMasker.maskCardDisplayFa(initial.cardNumber, previewOwner)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        statuses.forEach { status ->
            val gw = status.gateway
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("gateway_row_${gw.name}"),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (status.shownInBot) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                )
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Top Row: Gateway name + Enable/Disable Switch
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = gw.faLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = status.enabled,
                            onCheckedChange = { checked ->
                                onUpdateDraft(setGatewayEnabled(draftSettings, gw, checked))
                            },
                            modifier = Modifier.testTag("gateway_switch_${gw.name}")
                        )
                    }

                    // Visibility Status Pill: "در ربات نمایش داده می‌شود / نمی‌شود + علت"
                    Surface(
                        color = if (status.shownInBot) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("gateway_status_${gw.name}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (status.shownInBot) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (status.shownInBot) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                            Text(
                                text = "${status.statusLabelFa} — ${status.reasonFa}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (status.shownInBot) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                },
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    // Gateway-specific inputs
                    when (gw) {
                        GatewayType.BALE_WALLET -> {
                            ProtectedSecretField(
                                inputValue = providerTokenInput,
                                onInputChange = onProviderTokenInputChange,
                                hasSavedValue = initial.paymentProviderToken.isNotBlank(),
                                savedMaskedDisplay = SecretMasker.maskToken(initial.paymentProviderToken),
                                isMarkedForDeletion = SecretStore.KEY_PROVIDER_TOKEN in clearedSecrets,
                                onToggleDelete = { onToggleClearSecret(SecretStore.KEY_PROVIDER_TOKEN) },
                                label = stringResource(R.string.settings_provider_token_label),
                                testTagName = "settings_provider_token_input",
                                extraHint = "در صورت خالی بودن توکن، لینک‌های بله ثبت‌شده در جدول فاکتورها نیز پشتیبانی می‌شوند."
                            )
                            if (status.effectiveUrl != null) {
                                GatewayLinkTestRow(
                                    gateway = gw,
                                    urlToTest = status.effectiveUrl,
                                    testResult = testStates[gw],
                                    onTest = {
                                        testStates[gw] = null to "در حال بررسی لینک…"
                                        onTestGatewayLink(status.effectiveUrl) { ok, msg ->
                                            testStates[gw] = ok to msg
                                        }
                                    },
                                    onOpenBrowser = {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(status.effectiveUrl)))
                                        }
                                    }
                                )
                            }
                        }

                        GatewayType.CARD_TO_CARD -> {
                            ProtectedSecretField(
                                inputValue = cardNumberInput,
                                onInputChange = onCardNumberInputChange,
                                hasSavedValue = initial.cardNumber.isNotBlank(),
                                savedMaskedDisplay = savedCardPreviewFa,
                                isMarkedForDeletion = SecretStore.KEY_CARD_NUMBER in clearedSecrets,
                                onToggleDelete = { onToggleClearSecret(SecretStore.KEY_CARD_NUMBER) },
                                label = "شماره کارت بانکی (۱۶ رقم، ارقام فارسی یا انگلیسی)",
                                testTagName = "settings_card_number_input",
                                extraHint = "ذخیره رمزنگاری‌شده AES-256؛ در صورت خالی گذاشتن، کارت قبلی حفظ می‌شود.",
                                warningMessage = if (!cardValidation.isValid) cardValidation.warningFa else null
                            )
                            ProtectedSecretField(
                                inputValue = cardOwnerInput,
                                onInputChange = onCardOwnerInputChange,
                                hasSavedValue = initial.cardOwnerName.isNotBlank(),
                                savedMaskedDisplay = initial.cardOwnerName,
                                isMarkedForDeletion = SecretStore.KEY_CARD_OWNER in clearedSecrets,
                                onToggleDelete = { onToggleClearSecret(SecretStore.KEY_CARD_OWNER) },
                                label = "نام صاحب کارت (رمزنگاری‌شده)",
                                testTagName = "settings_card_owner_input",
                                extraHint = "در صورت خالی بودن، نام صاحب حساب در پیام مشتری نمایش داده نمی‌شود.",
                                maskInputText = false
                            )
                        }

                        else -> {
                            if (gw == GatewayType.ZARINPAL) {
                                ProtectedSecretField(
                                    inputValue = zarinpalMerchantInput,
                                    onInputChange = onZarinpalMerchantInputChange,
                                    hasSavedValue = initial.zarinpalMerchantId.isNotBlank(),
                                    savedMaskedDisplay = SecretMasker.maskToken(initial.zarinpalMerchantId),
                                    isMarkedForDeletion = SecretStore.KEY_ZARINPAL_MERCHANT in clearedSecrets,
                                    onToggleDelete = { onToggleClearSecret(SecretStore.KEY_ZARINPAL_MERCHANT) },
                                    label = "مرچنت کد رسمی زرین‌پال (اختیاری)",
                                    testTagName = "settings_zarinpal_merchant_input"
                                )
                            } else if (gw == GatewayType.IDPAY) {
                                ProtectedSecretField(
                                    inputValue = idpayApiKeyInput,
                                    onInputChange = onIdpayApiKeyInputChange,
                                    hasSavedValue = initial.idpayApiKey.isNotBlank(),
                                    savedMaskedDisplay = SecretMasker.maskToken(initial.idpayApiKey),
                                    isMarkedForDeletion = SecretStore.KEY_IDPAY_KEY in clearedSecrets,
                                    onToggleDelete = { onToggleClearSecret(SecretStore.KEY_IDPAY_KEY) },
                                    label = "کلید API رسمی آیدی‌پی (اختیاری)",
                                    testTagName = "settings_idpay_key_input"
                                )
                            }

                            val currentRawUrl = getGatewayRawUrl(draftSettings, gw)
                            val normalizedInput = PaymentUrlNormalizer.normalize(currentRawUrl)
                            val urlToTest = normalizedInput ?: status.effectiveUrl

                            OutlinedTextField(
                                value = currentRawUrl,
                                onValueChange = { next ->
                                    testStates.remove(gw)
                                    onUpdateDraft(setGatewayRawUrl(draftSettings, gw, next))
                                },
                                label = { Text(linkLabelFor(gw)) },
                                placeholder = { Text(linkPlaceholderFor(gw)) },
                                supportingText = {
                                    when {
                                        currentRawUrl.isNotBlank() && normalizedInput != null && normalizedInput != currentRawUrl.trim() ->
                                            Text("آدرس نهایی در ربات: $normalizedInput")
                                        currentRawUrl.isBlank() && status.effectiveUrl != null ->
                                            Text("لینک فعال از جدول فاکتورها: ${status.effectiveUrl}")
                                        else -> Unit
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("gateway_url_input_${gw.name}"),
                                singleLine = true
                            )

                            GatewayLinkTestRow(
                                gateway = gw,
                                urlToTest = urlToTest,
                                testResult = testStates[gw],
                                onTest = {
                                    if (urlToTest != null) {
                                        testStates[gw] = null to "در حال تست لینک…"
                                        onTestGatewayLink(urlToTest) { ok, msg ->
                                            testStates[gw] = ok to msg
                                        }
                                    }
                                },
                                onOpenBrowser = {
                                    if (urlToTest != null) {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(urlToTest)))
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        // Live preview of the exact payment menu the customer will see in Bale
        BalePaymentMenuLivePreview(
            settings = draftSettings,
            paymentLinks = paymentLinks
        )
    }
}

@Composable
private fun GatewayLinkTestRow(
    gateway: GatewayType,
    urlToTest: String?,
    testResult: Pair<Boolean?, String>?,
    onTest: () -> Unit,
    onOpenBrowser: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onTest,
                enabled = urlToTest != null,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("test_gateway_link_${gateway.name}")
            ) {
                Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("تست لینک")
            }
            if (urlToTest != null) {
                IconButton(
                    onClick = onOpenBrowser,
                    modifier = Modifier.testTag("open_gateway_link_${gateway.name}")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "باز کردن لینک در مرورگر"
                    )
                }
            }
        }
        testResult?.let { (ok, msg) ->
            Text(
                text = msg,
                style = MaterialTheme.typography.labelSmall,
                color = when (ok) {
                    true -> MaterialTheme.colorScheme.primary
                    false -> MaterialTheme.colorScheme.error
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                fontWeight = FontWeight.Medium
            )
        }
    }
}

/**
 * Live preview of the Bale payment inline menu that customers actually see in chat.
 */
@Composable
fun BalePaymentMenuLivePreview(
    settings: BotSettings,
    paymentLinks: List<PaymentLink>,
    modifier: Modifier = Modifier,
    onOpenSettings: (() -> Unit)? = null
) {
    val rows = remember(settings, paymentLinks) {
        BaleInlineKeyboards.previewPaymentMenuRows(
            settings = settings,
            trackingCode = "pay",
            paymentLinks = paymentLinks
        )
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("bale_payment_menu_live_preview"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "پیش‌نمایش زنده منوی پرداخت در بله",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                if (onOpenSettings != null) {
                    TextButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("تنظیم درگاه‌ها")
                    }
                }
            }

            // Bale bot chat bubble
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "💳 روش‌های پرداخت فعال فروشگاه ${settings.shopName.ifBlank { "بازویار" }}:\nلطفاً روش پرداخت مورد نظرتان را انتخاب کنید:",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }

            if (rows.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "هنوز هیچ درگاه فعالی برای نمایش در بله آماده نیست. حداقل یک درگاه را فعال کرده و لینک یا شماره کارت آن را ثبت کنید.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            row.forEach { btn ->
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = btn.text,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (btn.url != null) {
                                            Spacer(Modifier.width(4.dp))
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                                contentDescription = null,
                                                modifier = Modifier.size(13.dp),
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun setGatewayEnabled(settings: BotSettings, gw: GatewayType, enabled: Boolean): BotSettings = when (gw) {
    GatewayType.BALE_WALLET, GatewayType.BALE_INVOICE -> settings.copy(baleWalletEnabled = enabled)
    GatewayType.SNAPP_PAY -> settings.copy(snappPayEnabled = enabled)
    GatewayType.TOROB_PAY -> settings.copy(torobPayEnabled = enabled)
    GatewayType.DIGIPAY -> settings.copy(digiPayEnabled = enabled)
    GatewayType.ZARINPAL -> settings.copy(zarinpalEnabled = enabled)
    GatewayType.IDPAY -> settings.copy(idpayEnabled = enabled)
    GatewayType.CUSTOM_LINK -> settings.copy(customLinkEnabled = enabled)
    GatewayType.CARD_TO_CARD -> settings.copy(cardToCardEnabled = enabled)
}

private fun getGatewayRawUrl(settings: BotSettings, gw: GatewayType): String = when (gw) {
    GatewayType.SNAPP_PAY -> settings.snappPayUrl
    GatewayType.TOROB_PAY -> settings.torobPayUrl
    GatewayType.DIGIPAY -> settings.digiPayUrl
    GatewayType.ZARINPAL -> settings.zarinpalManualUrl
    GatewayType.IDPAY -> settings.idpayManualUrl
    GatewayType.CUSTOM_LINK -> settings.defaultCardOrGateway
    else -> ""
}

private fun setGatewayRawUrl(settings: BotSettings, gw: GatewayType, url: String): BotSettings = when (gw) {
    GatewayType.SNAPP_PAY -> settings.copy(snappPayUrl = url)
    GatewayType.TOROB_PAY -> settings.copy(torobPayUrl = url)
    GatewayType.DIGIPAY -> settings.copy(digiPayUrl = url)
    GatewayType.ZARINPAL -> settings.copy(zarinpalManualUrl = url)
    GatewayType.IDPAY -> settings.copy(idpayManualUrl = url)
    GatewayType.CUSTOM_LINK -> settings.copy(defaultCardOrGateway = url)
    else -> settings
}

private fun linkLabelFor(gw: GatewayType): String = when (gw) {
    GatewayType.SNAPP_PAY -> "لینک درگاه اسنپ‌پی (SnappPay)"
    GatewayType.TOROB_PAY -> "لینک درگاه ترب‌پی (TorobPay)"
    GatewayType.DIGIPAY -> "لینک درگاه دیجی‌پی (DigiPay)"
    GatewayType.ZARINPAL -> "لینک دستی زرین‌پال"
    GatewayType.IDPAY -> "لینک دستی آیدی‌پی"
    GatewayType.CUSTOM_LINK -> "لینک پرداخت اختصاصی فروشگاه"
    else -> "لینک درگاه"
}

private fun linkPlaceholderFor(gw: GatewayType): String = when (gw) {
    GatewayType.SNAPP_PAY -> "snapppay.ir/yourshop"
    GatewayType.TOROB_PAY -> "torobpay.ir/yourshop"
    GatewayType.DIGIPAY -> "mydigipay.com/yourshop"
    GatewayType.ZARINPAL -> "zarinp.al/yourshop"
    GatewayType.IDPAY -> "idpay.ir/yourshop"
    GatewayType.CUSTOM_LINK -> "yourshop.ir/pay"
    else -> "https://..."
}
