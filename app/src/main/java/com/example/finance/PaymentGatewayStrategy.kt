package com.example.finance

import com.example.data.model.BotSettings
import com.example.data.model.GatewayType
import com.example.data.model.LeatherProduct
import com.example.data.model.PaymentLink
import com.example.data.model.formatToman
import com.example.util.SecretMasker

enum class PaymentExecutionMode(val faLabel: String) {
    NATIVE_BALE_INVOICE("فاکتور بومی بله (API)"),
    OFFICIAL_API_READY("آماده اتصال به درگاه رسمی"),
    MANUAL_LINK("حالت لینک دستی (بدون کلید API)"),
    CARD_TRANSFER("واریز کارت‌به‌کارت (رمزنگاری‌شده)")
}

data class PaymentResolution(
    val gateway: GatewayType,
    val mode: PaymentExecutionMode,
    val targetUrl: String?,
    val uiSafeDisplay: String,
    val customerMessageFa: String,
    val missingSetupHintFa: String? = null
)

/**
 * Strategy interface for each of the 8 Iranian leather-shop payment methods.
 * Rule: If a gateway requires an official API key/merchant ID and it is missing,
 * fall back transparently to MANUAL_LINK mode — NEVER fabricate or simulate fake payment links.
 */
interface PaymentGatewayStrategy {
    val gateway: GatewayType
    val requiresOfficialApiCredentials: Boolean
    fun defaultManualTarget(settings: BotSettings): String
    fun resolve(link: PaymentLink, settings: BotSettings): PaymentResolution
}

private fun String.asValidHttpUrlOrNull(): String? = PaymentUrlNormalizer.normalize(this)

private fun buildHeader(link: PaymentLink, settings: BotSettings, gatewayLabel: String): String = buildString {
    append("🧾 فاکتور سفارش — ${settings.shopName}\n")
    append("━━━━━━━━━━━━━━━\n")
    append("👜 سفارش: ${link.title}\n")
    if (link.productName.isNotBlank()) append("📦 محصول: ${link.productName}\n")
    if (link.amountToman > 0L) append("💰 مبلغ قابل پرداخت: ${formatToman(link.amountToman)}\n")
    append("💳 روش پرداخت: $gatewayLabel\n")
    if (link.trackingCode.isNotBlank()) append("🔖 کد پیگیری: ${link.trackingCode}\n")
}

// 1. Bale (Native Invoice if paymentProviderToken exists, else Manual Link)
class BalePaymentStrategy : PaymentGatewayStrategy {
    override val gateway = GatewayType.BALE_WALLET
    override val requiresOfficialApiCredentials = true

    override fun defaultManualTarget(settings: BotSettings): String = settings.defaultCardOrGateway

    override fun resolve(link: PaymentLink, settings: BotSettings): PaymentResolution {
        val hasProvider = settings.paymentProviderToken.isNotBlank()
        val manualUrl = link.url.asValidHttpUrlOrNull() ?: settings.defaultCardOrGateway.asValidHttpUrlOrNull()
        return if (hasProvider) {
            PaymentResolution(
                gateway = gateway,
                mode = PaymentExecutionMode.NATIVE_BALE_INVOICE,
                targetUrl = manualUrl,
                uiSafeDisplay = "ارسال فاکتور بومی مستقیم از طریق کیف پول بله",
                customerMessageFa = buildHeader(link, settings, gateway.faLabel) +
                    "\n📱 پرداخت مستقیم و امن از داخل کیف پول بله آماده است."
            )
        } else {
            val msg = buildHeader(link, settings, gateway.faLabel) +
                if (manualUrl != null) {
                    "\n🔗 لینک پرداخت دستی بله:\n$manualUrl"
                } else {
                    "\n📌 برای تکمیل پرداخت از طریق کیف پول بله، لینک پرداخت از سوی فروشگاه ارسال می‌شود."
                }
            PaymentResolution(
                gateway = gateway,
                mode = PaymentExecutionMode.MANUAL_LINK,
                targetUrl = manualUrl,
                uiSafeDisplay = manualUrl ?: "حالت لینک دستی (توکن درگاه بله ثبت نشده)",
                customerMessageFa = msg,
                missingSetupHintFa = if (manualUrl == null) {
                    "توکن پرداخت بله ثبت نشده است؛ حالت لینک دستی فعال است (لینک دستی وارد کنید)."
                } else null
            )
        }
    }
}

// 2. SnappPay (Installments — Manual Link mode when no official API credentials)
class SnappPayStrategy : PaymentGatewayStrategy {
    override val gateway = GatewayType.SNAPP_PAY
    override val requiresOfficialApiCredentials = true

    override fun defaultManualTarget(settings: BotSettings): String = settings.snappPayUrl

    override fun resolve(link: PaymentLink, settings: BotSettings): PaymentResolution {
        val manualUrl = link.url.asValidHttpUrlOrNull() ?: settings.snappPayUrl.asValidHttpUrlOrNull()
        val msg = buildHeader(link, settings, gateway.faLabel) +
            "\n✨ پرداخت اقساطی بدون ضامن با اسنپ‌پی:\n" +
            (manualUrl ?: "لینک پرداخت دستی اسنپ‌پی پس از تأیید موجودی ارسال می‌شود.") +
            "\nپس از تکمیل پرداخت، رسید را همینجا ارسال کنید."
        return PaymentResolution(
            gateway = gateway,
            mode = PaymentExecutionMode.MANUAL_LINK,
            targetUrl = manualUrl,
            uiSafeDisplay = manualUrl ?: "حالت لینک دستی اسنپ‌پی",
            customerMessageFa = msg,
            missingSetupHintFa = if (manualUrl == null) {
                "اسنپ‌پی در حالت «لینک دستی» است؛ لینک صفحه پرداخت اسنپ‌پی فروشگاه را وارد کنید."
            } else null
        )
    }
}

// 3. TorobPay (Installments — Manual Link mode)
class TorobPayStrategy : PaymentGatewayStrategy {
    override val gateway = GatewayType.TOROB_PAY
    override val requiresOfficialApiCredentials = true

    override fun defaultManualTarget(settings: BotSettings): String = settings.torobPayUrl

    override fun resolve(link: PaymentLink, settings: BotSettings): PaymentResolution {
        val manualUrl = link.url.asValidHttpUrlOrNull() ?: settings.torobPayUrl.asValidHttpUrlOrNull()
        val msg = buildHeader(link, settings, gateway.faLabel) +
            "\n✨ پرداخت اعتباری و اقساطی ترب‌پی:\n" +
            (manualUrl ?: "لینک پرداخت دستی ترب‌پی توسط فروشگاه ثبت می‌شود.") +
            "\nپس از واریز، کد پیگیری را در چت ارسال فرمایید."
        return PaymentResolution(
            gateway = gateway,
            mode = PaymentExecutionMode.MANUAL_LINK,
            targetUrl = manualUrl,
            uiSafeDisplay = manualUrl ?: "حالت لینک دستی ترب‌پی",
            customerMessageFa = msg,
            missingSetupHintFa = if (manualUrl == null) {
                "ترب‌پی در حالت «لینک دستی» است؛ لینک ترب‌پی فروشگاه را وارد کنید."
            } else null
        )
    }
}

// 4. DigiPay (Installments — Manual Link mode)
class DigiPayStrategy : PaymentGatewayStrategy {
    override val gateway = GatewayType.DIGIPAY
    override val requiresOfficialApiCredentials = true

    override fun defaultManualTarget(settings: BotSettings): String = settings.digiPayUrl

    override fun resolve(link: PaymentLink, settings: BotSettings): PaymentResolution {
        val manualUrl = link.url.asValidHttpUrlOrNull() ?: settings.digiPayUrl.asValidHttpUrlOrNull()
        val msg = buildHeader(link, settings, gateway.faLabel) +
            "\n✨ پرداخت اقساطی دیجی‌پی:\n" +
            (manualUrl ?: "لینک پرداخت دستی دیجی‌پی توسط فروشگاه ثبت می‌شود.") +
            "\nپس از تکمیل پرداخت، تصویر رسید را ارسال فرمایید."
        return PaymentResolution(
            gateway = gateway,
            mode = PaymentExecutionMode.MANUAL_LINK,
            targetUrl = manualUrl,
            uiSafeDisplay = manualUrl ?: "حالت لینک دستی دیجی‌پی",
            customerMessageFa = msg,
            missingSetupHintFa = if (manualUrl == null) {
                "دیجی‌پی در حالت «لینک دستی» است؛ لینک دیجی‌پی فروشگاه را وارد کنید."
            } else null
        )
    }
}

// 5. Card-to-Card (Card number strictly encrypted in SecretStore, masked in UI/logs)
class CardToCardStrategy : PaymentGatewayStrategy {
    override val gateway = GatewayType.CARD_TO_CARD
    override val requiresOfficialApiCredentials = false

    override fun defaultManualTarget(settings: BotSettings): String =
        if (settings.cardNumber.isNotBlank()) SecretMasker.maskCardNumber(settings.cardNumber) else ""

    override fun resolve(link: PaymentLink, settings: BotSettings): PaymentResolution {
        // Prefer encrypted SecretStore card number; never log raw card digits!
        val rawCard = settings.cardNumber.trim().ifBlank {
            link.url.trim().takeIf { it.any(Char::isDigit) }.orEmpty()
        }
        val cleanOwner = settings.cardOwnerName.trim()
        val maskedForUi = if (rawCard.isNotBlank()) {
            val ownerSuffix = if (cleanOwner.isNotEmpty()) " – $cleanOwner" else ""
            "${SecretMasker.maskCardNumber(rawCard)}$ownerSuffix"
        } else {
            "شماره کارت در تنظیمات امن ثبت نشده"
        }

        val customerMsg = buildHeader(link, settings, gateway.faLabel) + buildString {
            if (rawCard.isNotBlank()) {
                append("\n🏦 شماره کارت:\n$rawCard\n")
            } else {
                append("\n🏦 شماره کارت فروشگاه پس از تأیید نهایی ارسال می‌شود.\n")
            }
            if (cleanOwner.isNotEmpty()) {
                append("👤 به نام: $cleanOwner\n")
            }
            append("📸 لطفاً پس از واریز، عکس رسید پرداخت را همینجا در بله ارسال فرمایید.")
        }

        return PaymentResolution(
            gateway = gateway,
            mode = PaymentExecutionMode.CARD_TRANSFER,
            targetUrl = null,
            uiSafeDisplay = maskedForUi,
            customerMessageFa = customerMsg,
            missingSetupHintFa = if (rawCard.isBlank()) {
                "شماره کارت را در تنظیمات امن وارد کنید (به‌صورت رمزنگاری‌شده ذخیره می‌شود)."
            } else null
        )
    }
}

// 6. Zarinpal (Requires Merchant ID; without it -> transparent Manual Link mode, NEVER fake authority)
class ZarinpalStrategy : PaymentGatewayStrategy {
    override val gateway = GatewayType.ZARINPAL
    override val requiresOfficialApiCredentials = true

    override fun defaultManualTarget(settings: BotSettings): String =
        settings.zarinpalManualUrl.ifBlank { settings.defaultCardOrGateway }

    override fun resolve(link: PaymentLink, settings: BotSettings): PaymentResolution {
        val manualUrl = link.url.asValidHttpUrlOrNull()
            ?: settings.zarinpalManualUrl.asValidHttpUrlOrNull()
            ?: settings.defaultCardOrGateway.asValidHttpUrlOrNull()
        val hasMerchant = settings.zarinpalMerchantId.trim().length >= 16
        val mode = if (hasMerchant && manualUrl != null) {
            PaymentExecutionMode.OFFICIAL_API_READY
        } else {
            PaymentExecutionMode.MANUAL_LINK
        }
        val msg = buildHeader(link, settings, gateway.faLabel) +
            if (manualUrl != null) {
                "\n🔗 لینک پرداخت زرین‌پال:\n$manualUrl\nپس از پرداخت، کد پیگیری سفارش را بررسی کنید."
            } else {
                "\n🔗 لینک پرداخت زرین‌پال در حالت لینک دستی آماده ثبت است."
            }
        val hint = when {
            !hasMerchant -> "کد مرچنت زرین‌پال تنظیم نشده است؛ حالت «لینک دستی» (مثلاً zarinp.al/...) فعال است."
            manualUrl == null -> "لینک زرین‌پال فروشگاه را برای ارسال به مشتری وارد کنید."
            else -> null
        }
        return PaymentResolution(
            gateway = gateway,
            mode = mode,
            targetUrl = manualUrl,
            uiSafeDisplay = manualUrl ?: "زرین‌پال — حالت لینک دستی",
            customerMessageFa = msg,
            missingSetupHintFa = hint
        )
    }
}

// 7. IDPay (Requires official API key; without it -> transparent Manual Link mode, NEVER fake link)
class IdPayStrategy : PaymentGatewayStrategy {
    override val gateway = GatewayType.IDPAY
    override val requiresOfficialApiCredentials = true

    override fun defaultManualTarget(settings: BotSettings): String =
        settings.idpayManualUrl.ifBlank { settings.defaultCardOrGateway }

    override fun resolve(link: PaymentLink, settings: BotSettings): PaymentResolution {
        val manualUrl = link.url.asValidHttpUrlOrNull()
            ?: settings.idpayManualUrl.asValidHttpUrlOrNull()
            ?: settings.defaultCardOrGateway.asValidHttpUrlOrNull()
        val hasApiKey = settings.idpayApiKey.trim().length >= 12
        val mode = if (hasApiKey && manualUrl != null) {
            PaymentExecutionMode.OFFICIAL_API_READY
        } else {
            PaymentExecutionMode.MANUAL_LINK
        }
        val msg = buildHeader(link, settings, gateway.faLabel) +
            if (manualUrl != null) {
                "\n🔗 لینک پرداخت آیدی‌پی:\n$manualUrl"
            } else {
                "\n🔗 لینک پرداخت آیدی‌پی در حالت لینک دستی آماده ثبت است."
            }
        val hint = when {
            !hasApiKey -> "کلید API آیدی‌پی تنظیم نشده است؛ حالت «لینک دستی» (مثلاً idpay.ir/...) فعال است."
            manualUrl == null -> "لینک اختصاصی آیدی‌پی را برای ارسال به مشتری وارد کنید."
            else -> null
        }
        return PaymentResolution(
            gateway = gateway,
            mode = mode,
            targetUrl = manualUrl,
            uiSafeDisplay = manualUrl ?: "آیدی‌پی — حالت لینک دستی",
            customerMessageFa = msg,
            missingSetupHintFa = hint
        )
    }
}

// 8. Custom Link
class CustomLinkStrategy : PaymentGatewayStrategy {
    override val gateway = GatewayType.CUSTOM_LINK
    override val requiresOfficialApiCredentials = false

    override fun defaultManualTarget(settings: BotSettings): String = settings.defaultCardOrGateway

    override fun resolve(link: PaymentLink, settings: BotSettings): PaymentResolution {
        val manualUrl = link.url.asValidHttpUrlOrNull() ?: settings.defaultCardOrGateway.asValidHttpUrlOrNull()
        val msg = buildHeader(link, settings, gateway.faLabel) +
            if (manualUrl != null) {
                "\n🔗 لینک پرداخت اختصاصی:\n$manualUrl"
            } else {
                "\n🔗 لطفاً لینک پرداخت اختصاصی را در فاکتور وارد کنید."
            }
        return PaymentResolution(
            gateway = gateway,
            mode = PaymentExecutionMode.MANUAL_LINK,
            targetUrl = manualUrl,
            uiSafeDisplay = manualUrl ?: "لینک اختصاصی وارد نشده",
            customerMessageFa = msg,
            missingSetupHintFa = if (manualUrl == null) "آدرس HTTPS لینک اختصاصی پرداخت را وارد کنید." else null
        )
    }
}

object PaymentStrategyRegistry {
    private val bale = BalePaymentStrategy()
    private val snapp = SnappPayStrategy()
    private val torob = TorobPayStrategy()
    private val digi = DigiPayStrategy()
    private val card = CardToCardStrategy()
    private val zarinpal = ZarinpalStrategy()
    private val idpay = IdPayStrategy()
    private val custom = CustomLinkStrategy()

    fun forGateway(gateway: GatewayType): PaymentGatewayStrategy = when (gateway) {
        GatewayType.BALE_WALLET, GatewayType.BALE_INVOICE -> bale
        GatewayType.SNAPP_PAY -> snapp
        GatewayType.TOROB_PAY -> torob
        GatewayType.DIGIPAY -> digi
        GatewayType.CARD_TO_CARD -> card
        GatewayType.ZARINPAL -> zarinpal
        GatewayType.IDPAY -> idpay
        GatewayType.CUSTOM_LINK -> custom
    }

    fun resolve(link: PaymentLink, settings: BotSettings): PaymentResolution =
        forGateway(link.gatewayEnum()).resolve(link, settings)

    fun allEightStrategies(): List<PaymentGatewayStrategy> = listOf(
        bale, snapp, torob, digi, card, zarinpal, idpay, custom
    )
}

/**
 * Routes callback gateway codes and [PaymentLink] requests to their dedicated [PaymentGatewayStrategy].
 * Used by [com.example.service.BaleAutoResponderEngine] so selecting a specific payment method
 * (e.g. Card-to-Card) returns only that gateway's instructions rather than re-sending the whole payment menu.
 */
object PaymentGatewayRouter {

    fun gatewayFromCallbackCode(gatewayCode: String): GatewayType = when (gatewayCode.trim().lowercase()) {
        "card", "card_to_card" -> GatewayType.CARD_TO_CARD
        "bale", "bale_wallet", "bale_invoice", "wallet" -> GatewayType.BALE_WALLET
        "snapp", "snapp_pay" -> GatewayType.SNAPP_PAY
        "torob", "torob_pay" -> GatewayType.TOROB_PAY
        "digi", "digipay" -> GatewayType.DIGIPAY
        "zarinpal" -> GatewayType.ZARINPAL
        "idpay" -> GatewayType.IDPAY
        else -> GatewayType.CUSTOM_LINK
    }

    fun resolve(link: PaymentLink, settings: BotSettings): PaymentResolution =
        PaymentStrategyRegistry.resolve(link, settings)

    fun resolve(
        gatewayCode: String,
        trackingCode: String,
        settings: BotSettings,
        product: LeatherProduct? = null,
        paymentLinks: List<PaymentLink> = emptyList()
    ): PaymentResolution {
        val gateway = gatewayFromCallbackCode(gatewayCode)
        val cleanTracking = trackingCode.trim().takeIf {
            it.isNotEmpty() && !it.equals("pay", ignoreCase = true) && !it.equals("inv", ignoreCase = true)
        }.orEmpty()
        val catalogFallbackUrl = PaymentGatewayCatalog.resolveSingle(gateway, settings, paymentLinks).effectiveUrl
        val resolvedUrl = PaymentUrlNormalizer.normalize(product?.paymentUrl)
            ?: catalogFallbackUrl
            ?: ""
        val link = PaymentLink(
            id = cleanTracking.ifBlank { gateway.name.lowercase() },
            title = product?.title?.takeIf { it.isNotBlank() } ?: "پرداخت سفارش ${settings.shopName}",
            productName = product?.title.orEmpty(),
            amountToman = product?.priceToman ?: 0L,
            gatewayType = gateway.name,
            url = resolvedUrl,
            trackingCode = cleanTracking
        )
        return PaymentStrategyRegistry.forGateway(gateway).resolve(link, settings)
    }
}
