package com.example.finance

import com.example.data.model.BotSettings
import com.example.data.model.GatewayType
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.util.SecretMasker
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Normalizes and validates payment gateway URLs entered by store owners.
 * Trims whitespace/bidi controls and automatically prepends `https://` when scheme is omitted.
 */
object PaymentUrlNormalizer {

    private val CONTROL_AND_BIDI_REGEX = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\uFEFF]")
    private val VALID_HOST_REGEX = Regex("^[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(?:\\.[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)+$")

    fun normalize(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw
            .replace(CONTROL_AND_BIDI_REGEX, "")
            .trim()
        if (cleaned.isEmpty() || cleaned.any { it.isWhitespace() || it.isISOControl() }) {
            return null
        }

        val withScheme = when {
            cleaned.startsWith("https://", ignoreCase = true) -> "https://" + cleaned.substring(8)
            cleaned.startsWith("http://", ignoreCase = true) -> "http://" + cleaned.substring(7)
            cleaned.startsWith("//") -> "https:$cleaned"
            cleaned.contains("://") -> return null // Disallow non-HTTP schemes like javascript:, file:, etc.
            else -> "https://$cleaned"
        }

        val parsed = withScheme.toHttpUrlOrNull() ?: return null
        val host = parsed.host
        if (!VALID_HOST_REGEX.matches(host)) return null
        return parsed.toString().trimEnd('/').let { normalized ->
            // Preserve explicit trailing slash only if path had more than root
            if (withScheme.endsWith("/") && parsed.encodedPath.length > 1) "$normalized/" else normalized
        }
    }
}

data class BankCardValidationResult(
    val normalizedDigits: String,
    val isValid: Boolean,
    val warningFa: String? = null
)

/**
 * Validates Iranian 16-digit Shetab bank card numbers with Persian/Arabic digit support and Luhn check.
 * Warnings are advisory only — UI must still allow saving if the merchant chooses to proceed.
 */
object BankCardValidator {

    fun validate(raw: String?): BankCardValidationResult {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) {
            return BankCardValidationResult(normalizedDigits = "", isValid = true, warningFa = null)
        }
        val ascii = SecretMasker.toAsciiDigits(text)
        val stripped = ascii.replace(Regex("[\\s\\-_]+"), "")
        if (stripped.any { !it.isDigit() }) {
            val digitsOnly = stripped.filter { it.isDigit() }
            return BankCardValidationResult(
                normalizedDigits = digitsOnly,
                isValid = false,
                warningFa = "شماره کارت شامل کاراکتر غیرعددی است؛ لطفاً ۱۶ رقم عددی وارد کنید (ذخیره همچنان مجاز است)."
            )
        }
        if (stripped.length != 16) {
            return BankCardValidationResult(
                normalizedDigits = stripped,
                isValid = false,
                warningFa = "شماره کارت باید ۱۶ رقم باشد (فعلاً ${SecretMasker.toPersianDigits(stripped.length.toString())} رقم وارد شده؛ ذخیره همچنان مجاز است)."
            )
        }
        if (!passesLuhn(stripped)) {
            return BankCardValidationResult(
                normalizedDigits = stripped,
                isValid = false,
                warningFa = "شماره کارت با الگوریتم کنترلی Luhn همخوانی ندارد؛ لطفاً ارقام را دوباره بررسی کنید (ذخیره همچنان مجاز است)."
            )
        }
        return BankCardValidationResult(normalizedDigits = stripped, isValid = true, warningFa = null)
    }

    fun passesLuhn(digits: String): Boolean {
        if (digits.length != 16 || digits.any { !it.isDigit() }) return false
        var sum = 0
        for (i in digits.indices) {
            var d = digits[i] - '0'
            if (i % 2 == 0) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
        }
        return sum % 10 == 0
    }
}

enum class GatewayLinkSource {
    NONE,
    SETTINGS,
    PAYMENT_LINKS_TABLE,
    NATIVE_TOKEN,
    ENCRYPTED_CARD
}

data class GatewayBotStatus(
    val gateway: GatewayType,
    val enabled: Boolean,
    val rawSettingsValue: String,
    val effectiveUrl: String?,
    val source: GatewayLinkSource,
    val shownInBot: Boolean,
    val statusLabelFa: String,
    val reasonFa: String,
    val buttonLabelFa: String,
    val isCallbackButton: Boolean,
    val callbackCode: String
)

/**
 * Single source of truth for evaluating which of the 8 Iranian payment gateways appear in the Bale bot,
 * merging both [BotSettings] and the Room `payment_links` table ([PaymentLink]) with URL normalization.
 */
object PaymentGatewayCatalog {

    val ORDERED_GATEWAYS: List<GatewayType> = listOf(
        GatewayType.BALE_WALLET,
        GatewayType.SNAPP_PAY,
        GatewayType.TOROB_PAY,
        GatewayType.DIGIPAY,
        GatewayType.ZARINPAL,
        GatewayType.IDPAY,
        GatewayType.CUSTOM_LINK,
        GatewayType.CARD_TO_CARD
    )

    fun isGatewayEnabled(gateway: GatewayType, settings: BotSettings): Boolean = when (gateway) {
        GatewayType.BALE_WALLET, GatewayType.BALE_INVOICE -> settings.baleWalletEnabled
        GatewayType.SNAPP_PAY -> settings.snappPayEnabled
        GatewayType.TOROB_PAY -> settings.torobPayEnabled
        GatewayType.DIGIPAY -> settings.digiPayEnabled
        GatewayType.ZARINPAL -> settings.zarinpalEnabled
        GatewayType.IDPAY -> settings.idpayEnabled
        GatewayType.CUSTOM_LINK -> settings.customLinkEnabled
        GatewayType.CARD_TO_CARD -> settings.cardToCardEnabled
    }

    fun callbackCodeFor(gateway: GatewayType): String = when (gateway) {
        GatewayType.BALE_WALLET, GatewayType.BALE_INVOICE -> "bale"
        GatewayType.SNAPP_PAY -> "snapp"
        GatewayType.TOROB_PAY -> "torob"
        GatewayType.DIGIPAY -> "digi"
        GatewayType.ZARINPAL -> "zarinpal"
        GatewayType.IDPAY -> "idpay"
        GatewayType.CUSTOM_LINK -> "custom"
        GatewayType.CARD_TO_CARD -> "card"
    }

    fun defaultButtonLabel(gateway: GatewayType): String = when (gateway) {
        GatewayType.BALE_WALLET, GatewayType.BALE_INVOICE -> "📱 پرداخت با کیف پول بله"
        GatewayType.SNAPP_PAY -> "🛍 پرداخت اقساطی اسنپ‌پی"
        GatewayType.TOROB_PAY -> "🛍 پرداخت اقساطی ترب‌پی"
        GatewayType.DIGIPAY -> "🛍 پرداخت اقساطی دیجی‌پی"
        GatewayType.ZARINPAL -> "💳 درگاه پرداخت زرین‌پال"
        GatewayType.IDPAY -> "💳 درگاه پرداخت آیدی‌پی"
        GatewayType.CUSTOM_LINK -> "🔗 لینک پرداخت اختصاصی"
        GatewayType.CARD_TO_CARD -> "🏦 دریافت شماره کارت (کارت‌به‌کارت)"
    }

    /**
     * Finds the most recent valid normalized URL for [gateway] stored in the `payment_links` table.
     */
    fun findTableUrl(gateway: GatewayType, paymentLinks: List<PaymentLink>): String? {
        return paymentLinks
            .asSequence()
            .filter { it.statusEnum() != PaymentStatus.EXPIRED }
            .filter { link ->
                val gw = link.gatewayEnum()
                gw == gateway || (gateway == GatewayType.BALE_WALLET && gw == GatewayType.BALE_INVOICE)
            }
            .sortedByDescending { it.createdAt?.seconds ?: 0L }
            .mapNotNull { PaymentUrlNormalizer.normalize(it.url) }
            .firstOrNull()
    }

    fun resolveSingle(
        gateway: GatewayType,
        settings: BotSettings,
        paymentLinks: List<PaymentLink> = emptyList()
    ): GatewayBotStatus {
        val canonicalGw = if (gateway == GatewayType.BALE_INVOICE) GatewayType.BALE_WALLET else gateway
        val enabled = isGatewayEnabled(canonicalGw, settings)
        val callbackCode = callbackCodeFor(canonicalGw)
        val buttonLabel = defaultButtonLabel(canonicalGw)

        if (canonicalGw == GatewayType.CARD_TO_CARD) {
            val hasCard = settings.cardNumber.isNotBlank()
            val shown = enabled && hasCard
            val reason = when {
                !enabled -> "غیرفعال شده توسط مدیر"
                !hasCard -> "شماره کارت در تنظیمات امن ثبت نشده است"
                else -> "کارت رمزنگاری‌شده ثبت شده است"
            }
            return GatewayBotStatus(
                gateway = canonicalGw,
                enabled = enabled,
                rawSettingsValue = settings.cardNumber,
                effectiveUrl = null,
                source = if (hasCard) GatewayLinkSource.ENCRYPTED_CARD else GatewayLinkSource.NONE,
                shownInBot = shown,
                statusLabelFa = if (shown) "در ربات نمایش داده می‌شود" else "در ربات نمایش داده نمی‌شود",
                reasonFa = reason,
                buttonLabelFa = buttonLabel,
                isCallbackButton = true,
                callbackCode = callbackCode
            )
        }

        if (canonicalGw == GatewayType.BALE_WALLET) {
            val hasToken = settings.paymentProviderToken.isNotBlank()
            val tableUrl = findTableUrl(GatewayType.BALE_WALLET, paymentLinks)
            val shown = enabled && (hasToken || tableUrl != null)
            val source = when {
                hasToken -> GatewayLinkSource.NATIVE_TOKEN
                tableUrl != null -> GatewayLinkSource.PAYMENT_LINKS_TABLE
                else -> GatewayLinkSource.NONE
            }
            val reason = when {
                !enabled -> "غیرفعال شده توسط مدیر"
                hasToken -> "توکن فاکتور بومی بله فعال است"
                tableUrl != null -> "لینک پرداخت از جدول فاکتورها دریافت شد"
                else -> "توکن درگاه بله (provider_token) و لینک پرداخت بله خالی هستند"
            }
            return GatewayBotStatus(
                gateway = canonicalGw,
                enabled = enabled,
                rawSettingsValue = settings.paymentProviderToken,
                effectiveUrl = if (hasToken) null else tableUrl,
                source = source,
                shownInBot = shown,
                statusLabelFa = if (shown) "در ربات نمایش داده می‌شود" else "در ربات نمایش داده نمی‌شود",
                reasonFa = reason,
                buttonLabelFa = buttonLabel,
                isCallbackButton = hasToken,
                callbackCode = callbackCode
            )
        }

        val rawSetting = when (canonicalGw) {
            GatewayType.SNAPP_PAY -> settings.snappPayUrl
            GatewayType.TOROB_PAY -> settings.torobPayUrl
            GatewayType.DIGIPAY -> settings.digiPayUrl
            GatewayType.ZARINPAL -> settings.zarinpalManualUrl
            GatewayType.IDPAY -> settings.idpayManualUrl
            GatewayType.CUSTOM_LINK -> settings.defaultCardOrGateway
            else -> ""
        }
        val settingsNormalized = PaymentUrlNormalizer.normalize(rawSetting)
        val tableNormalized = findTableUrl(canonicalGw, paymentLinks)
        val effectiveUrl = settingsNormalized ?: tableNormalized
        val source = when {
            settingsNormalized != null -> GatewayLinkSource.SETTINGS
            tableNormalized != null -> GatewayLinkSource.PAYMENT_LINKS_TABLE
            else -> GatewayLinkSource.NONE
        }
        val shown = enabled && effectiveUrl != null
        val reason = when {
            !enabled -> "غیرفعال شده توسط مدیر"
            settingsNormalized != null -> "لینک معتبر در تنظیمات ثبت شده است"
            tableNormalized != null -> "لینک معتبر از جدول لینک‌های پرداخت خوانده شد"
            rawSetting.isNotBlank() -> "فرمت لینک واردشده نامعتبر است (مثال: zarinp.al/shop)"
            else -> "لینک این درگاه هنوز وارد نشده است"
        }

        return GatewayBotStatus(
            gateway = canonicalGw,
            enabled = enabled,
            rawSettingsValue = rawSetting,
            effectiveUrl = effectiveUrl,
            source = source,
            shownInBot = shown,
            statusLabelFa = if (shown) "در ربات نمایش داده می‌شود" else "در ربات نمایش داده نمی‌شود",
            reasonFa = reason,
            buttonLabelFa = buttonLabel,
            isCallbackButton = false,
            callbackCode = callbackCode
        )
    }

    fun resolveAll(
        settings: BotSettings,
        paymentLinks: List<PaymentLink> = emptyList()
    ): List<GatewayBotStatus> = ORDERED_GATEWAYS.map { gw ->
        resolveSingle(gw, settings, paymentLinks)
    }
}
