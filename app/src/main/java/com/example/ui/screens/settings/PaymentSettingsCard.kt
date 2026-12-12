package com.example.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material3.MaterialTheme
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
import com.example.data.model.BotSettings
import com.example.data.model.PaymentLink
import com.example.finance.PaymentGatewayCatalog
import com.example.ui.components.PaymentGatewaySettingsSection

/**
 * Card 5 of 9: پرداخت
 * Wraps the complete encrypted payment gateway settings (Bale Wallet, Card-to-Card, Zarinpal, IDPay, SnappPay, TorobPay, DigiPay, Custom).
 */
@Composable
fun PaymentSettingsCard(
    settings: BotSettings,
    paymentLinks: List<PaymentLink>,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    isBusy: Boolean,
    onSaveSettings: (BotSettings, Boolean, Set<String>) -> Unit,
    onTestGatewayLink: (String, (Boolean, String) -> Unit) -> Unit
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    var autoSendPayment by remember(settings.autoSendPaymentInfoEnabled) {
        mutableStateOf(settings.autoSendPaymentInfoEnabled)
    }
    var providerTokenInput by remember(settings.paymentProviderToken) { mutableStateOf("") }
    var cardNumberInput by remember(settings.cardNumber) { mutableStateOf("") }
    var cardOwnerInput by remember(settings.cardOwnerName) { mutableStateOf("") }
    var zarinpalMerchantInput by remember(settings.zarinpalMerchantId) { mutableStateOf("") }
    var idpayApiKeyInput by remember(settings.idpayApiKey) { mutableStateOf("") }
    var clearedSecrets by remember(settings) { mutableStateOf(setOf<String>()) }
    var feedback by remember { mutableStateOf<SettingsCardFeedback?>(null) }

    val activeGateways = remember(draft, paymentLinks) {
        PaymentGatewayCatalog.resolveAll(draft, paymentLinks).filter { it.shownInBot }
    }
    val status = when {
        activeGateways.isEmpty() -> SettingsHealthStatus.RED
        !autoSendPayment -> SettingsHealthStatus.YELLOW
        else -> SettingsHealthStatus.GREEN
    }
    val statusLabel = when {
        activeGateways.isEmpty() -> "بدون درگاه فعال"
        !autoSendPayment -> "ارسال خودکار خاموش"
        else -> "${activeGateways.size} درگاه فعال"
    }
    val subtitle = if (activeGateways.isEmpty()) {
        "حداقل یک روش پرداخت (کارت‌به‌کارت، زرین‌پال، کیف‌پول بله یا لینک) تنظیم کنید."
    } else {
        "فعال: ${activeGateways.joinToString("، ") { it.gateway.faLabel }}"
    }

    SettingsCardFrame(
        cardId = "payment",
        title = "۵. درگاه‌ها و روش‌های پرداخت",
        subtitle = subtitle,
        icon = Icons.Default.AccountBalanceWallet,
        status = status,
        statusLabel = statusLabel,
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        isBusy = isBusy,
        feedback = feedback,
        saveButtonLabel = "ذخیره پرداخت",
        testButtonLabel = "بررسی درگاه‌ها",
        onSave = {
            val updated = draft.clearedSecretsCopyForPartialSave().copy(
                autoSendPaymentInfoEnabled = autoSendPayment,
                paymentProviderToken = providerTokenInput.trim(),
                cardNumber = cardNumberInput.trim(),
                cardOwnerName = cardOwnerInput.trim(),
                zarinpalMerchantId = zarinpalMerchantInput.trim(),
                idpayApiKey = idpayApiKeyInput.trim()
            )
            onSaveSettings(updated, false, clearedSecrets)
            feedback = SettingsCardFeedback(
                true,
                "تنظیمات پرداخت و اطلاعات رمزنگاری‌شده درگاه‌ها ذخیره شد."
            )
        },
        onTest = {
            if (activeGateways.isEmpty()) {
                feedback = SettingsCardFeedback(
                    false,
                    "هیچ درگاه یا کارت‌به‌کارت فعالی پیکربندی نشده است."
                )
            } else {
                val firstUrl = listOf(
                    draft.snappPayUrl,
                    draft.torobPayUrl,
                    draft.digiPayUrl,
                    draft.zarinpalManualUrl,
                    draft.idpayManualUrl,
                    draft.defaultCardOrGateway
                ).firstOrNull { it.trim().startsWith("http", ignoreCase = true) }

                if (firstUrl != null) {
                    onTestGatewayLink(firstUrl) { ok, msg ->
                        feedback = SettingsCardFeedback(ok, msg)
                    }
                } else {
                    feedback = SettingsCardFeedback(
                        true,
                        "${activeGateways.size} روش پرداخت آماده ارسال در ربات است: ${activeGateways.joinToString("، ") { it.gateway.faLabel }}"
                    )
                }
            }
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "ارسال خودکار درگاه / شماره کارت هنگام خرید",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = autoSendPayment,
                onCheckedChange = { autoSendPayment = it },
                modifier = Modifier.testTag("settings_auto_payment_switch")
            )
        }

        PaymentGatewaySettingsSection(
            initial = settings,
            draftSettings = draft,
            paymentLinks = paymentLinks,
            providerTokenInput = providerTokenInput,
            onProviderTokenInputChange = { providerTokenInput = it },
            cardNumberInput = cardNumberInput,
            onCardNumberInputChange = { cardNumberInput = it },
            cardOwnerInput = cardOwnerInput,
            onCardOwnerInputChange = { cardOwnerInput = it },
            zarinpalMerchantInput = zarinpalMerchantInput,
            onZarinpalMerchantInputChange = { zarinpalMerchantInput = it },
            idpayApiKeyInput = idpayApiKeyInput,
            onIdpayApiKeyInputChange = { idpayApiKeyInput = it },
            clearedSecrets = clearedSecrets,
            onToggleClearSecret = { key ->
                clearedSecrets = if (key in clearedSecrets) clearedSecrets - key else clearedSecrets + key
            },
            onUpdateDraft = { draft = it },
            onTestGatewayLink = { url, cb ->
                onTestGatewayLink(url) { ok, msg ->
                    feedback = SettingsCardFeedback(ok, msg)
                    cb(ok, msg)
                }
            }
        )
    }
}
