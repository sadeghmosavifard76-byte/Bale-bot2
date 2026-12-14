package com.example.data.remote

import com.example.ai.ComplementaryLeatherItem
import com.example.ai.NeedsDiscoverySettings
import com.example.ai.NeedsDiscoveryStep
import com.example.ai.RecommendedLeatherItem
import com.example.data.local.OrderRecord
import com.example.data.model.BotSettings
import com.example.data.model.LeatherProduct
import com.example.data.model.PaymentLink
import com.example.data.model.formatToman
import com.example.finance.PaymentGatewayCatalog
import com.example.finance.PaymentUrlNormalizer
import com.example.util.FeatureFlags
import org.json.JSONArray
import org.json.JSONObject

data class BaleInlineButton(
    val text: String,
    val url: String? = null,
    val callbackData: String? = null,
    /** Gated strictly behind [FeatureFlags.MINI_APP_ENABLED]; NEVER serialized when false. */
    val webAppUrl: String? = null
)

sealed interface BaleCallbackAction {
    data object OpenMainMenu : BaleCallbackAction
    data class OpenCatalogPage(val page: Int) : BaleCallbackAction
    data class ViewProduct(val productShortId: String) : BaleCallbackAction
    data class OrderProduct(val productShortId: String) : BaleCallbackAction
    data class ProductSizeGuide(val productShortId: String) : BaleCallbackAction
    data class SelectGateway(val gatewayCode: String, val trackingCode: String) : BaleCallbackAction
    data class PayOrder(val orderCode: String) : BaleCallbackAction
    data object OpenSizeGuide : BaleCallbackAction
    data object OpenShippingWarranty : BaleCallbackAction
    data object OpenConsultant : BaleCallbackAction
    data object OpenPayments : BaleCallbackAction
    data class RequestVoiceReply(val replyKey: String) : BaleCallbackAction
    data object ToggleVoicePreference : BaleCallbackAction
    data class NeedsAnswer(val stepCode: String, val optionIndex: Int) : BaleCallbackAction
    data class NeedsOther(val stepCode: String) : BaleCallbackAction
    data object NeedsBestsellers : BaleCallbackAction
    data class PaidSendReceipt(val orderCode: String) : BaleCallbackAction
    data class CancelReceipt(val orderCode: String) : BaleCallbackAction
    data class Invalid(val reason: String) : BaleCallbackAction
}

/**
 * Builds Bale Bot API-compatible InlineKeyboardMarkup JSON objects with short, strictly validated callback_data.
 * All callback_data values obey Bale/Telegram's 1..64 byte UTF-8 limit and strict ASCII allowlist.
 *
 * Official `docs.bale.ai` verification (Stage 10):
 * - Bale `InlineKeyboardButton` supports: `text`, `url`, `callback_data`, `web_app`, `copy_text`.
 * - Custom button `style`/color is NOT supported on Bale `InlineKeyboardButton`; therefore primary
 *   actions (ثبت سفارش، پرداخت، پاسخ صوتی) are visually emphasized using clear semantic emojis and
 *   dedicated full-width CTA rows separated from secondary 2-column actions.
 */
object BaleInlineKeyboards {

    const val SUPPORTS_INLINE_BUTTON_STYLE: Boolean = false

    private val CALLBACK_ALLOWED_REGEX = Regex("^[a-z0-9:_-]{1,64}$")
    private const val MAX_CALLBACK_BYTES = 64

    const val BTN_DISABLE_VOICE = "🔇 لغو پیام صوتی"
    const val BTN_ENABLE_VOICE = "🔊 فعال‌سازی صوتی"
    const val BTN_ENABLE_VOICE_LEGACY = "🔊 فعال‌سازی پیام صوتی"
    const val CALLBACK_TOGGLE_VOICE = "vpref:toggle"
    const val BTN_PAID_SEND_RECEIPT = "✅ واریز کردم، ارسال رسید"
    const val BTN_CANCEL_RECEIPT = "❌ انصراف"

    fun voiceToggleLabel(
        voiceEnabled: Boolean,
        config: PersistentKeyboardConfig = PersistentKeyboardConfig()
    ): String = config.buttonFor(PersistentKeyboardAction.VOICE_TOGGLE).effectiveLabel(voiceEnabled)

    /**
     * Detects whether an incoming customer text message is a tap on the persistent
     * ReplyKeyboard voice preference button (works with/without emoji, spaces, and custom labels).
     */
    fun detectVoiceToggleTextCommand(
        rawText: String?,
        config: PersistentKeyboardConfig = PersistentKeyboardConfig()
    ): Boolean? {
        val cmd = PersistentKeyboardCommandMatcher.match(rawText, config)
        return (cmd as? PersistentKeyboardCommand.VoiceToggle)?.explicitTarget
    }

    fun buildValidCallbackData(prefix: String, vararg parts: String): String {
        val cleanParts = (listOf(prefix) + parts.toList())
            .map { raw ->
                raw.trim().lowercase()
                    .replace(Regex("[^a-z0-9_-]"), "")
                    .take(24)
            }
            .filter { it.isNotEmpty() }

        val candidate = cleanParts.joinToString(":").take(MAX_CALLBACK_BYTES)
        require(candidate.toByteArray(Charsets.UTF_8).size in 1..MAX_CALLBACK_BYTES && CALLBACK_ALLOWED_REGEX.matches(candidate)) {
            "شناسه دکمه شیشه‌ای نامعتبر است."
        }
        return candidate
    }

    fun isValidCallbackData(data: String?): Boolean {
        if (data.isNullOrBlank()) return false
        val bytes = data.toByteArray(Charsets.UTF_8).size
        return bytes in 1..MAX_CALLBACK_BYTES && CALLBACK_ALLOWED_REGEX.matches(data)
    }

    fun parseCallbackData(raw: String?): BaleCallbackAction {
        if (raw == null || !isValidCallbackData(raw)) {
            return BaleCallbackAction.Invalid("داده دکمه شیشه‌ای نامعتبر است.")
        }
        val parts = raw.split(":")
        return when (parts.firstOrNull()) {
            "menu" -> when (parts.getOrNull(1)) {
                "home" -> BaleCallbackAction.OpenMainMenu
                "size" -> BaleCallbackAction.OpenSizeGuide
                "ship" -> BaleCallbackAction.OpenShippingWarranty
                "ai" -> BaleCallbackAction.OpenConsultant
                "pay" -> BaleCallbackAction.OpenPayments
                else -> BaleCallbackAction.Invalid("دستور منو ناشناخته است.")
            }
            "cat" -> {
                val page = parts.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                BaleCallbackAction.OpenCatalogPage(page)
            }
            "prd" -> {
                val id = parts.getOrNull(1).orEmpty()
                if (id.isBlank()) BaleCallbackAction.Invalid("شناسه محصول خالی است.")
                else BaleCallbackAction.ViewProduct(id)
            }
            "ord" -> {
                val id = parts.getOrNull(1).orEmpty()
                if (id.isBlank()) BaleCallbackAction.Invalid("شناسه سفارش خالی است.")
                else BaleCallbackAction.OrderProduct(id)
            }
            "psz" -> {
                val id = parts.getOrNull(1).orEmpty()
                if (id.isBlank()) BaleCallbackAction.Invalid("شناسه محصول خالی است.")
                else BaleCallbackAction.ProductSizeGuide(id)
            }
            "pay" -> {
                val gw = parts.getOrNull(1).orEmpty()
                val trk = parts.getOrNull(2).orEmpty()
                if (gw.isBlank()) BaleCallbackAction.Invalid("کد درگاه نامعتبر است.")
                else BaleCallbackAction.SelectGateway(gw, trk)
            }
            "payord" -> {
                val code = parts.getOrNull(1).orEmpty()
                if (code.isBlank()) BaleCallbackAction.Invalid("کد سفارش نامعتبر است.")
                else BaleCallbackAction.PayOrder(code)
            }
            "voc" -> {
                val key = parts.getOrNull(1).orEmpty()
                if (key.isBlank()) BaleCallbackAction.Invalid("شناسه پیام صوتی خالی است.")
                else BaleCallbackAction.RequestVoiceReply(key)
            }
            "vpref" -> when (parts.getOrNull(1)) {
                "toggle" -> BaleCallbackAction.ToggleVoicePreference
                else -> BaleCallbackAction.Invalid("دستور تنظیم پیام صوتی نامعتبر است.")
            }
            "nd" -> when (parts.getOrNull(1)) {
                "ans" -> {
                    val stepCode = parts.getOrNull(2).orEmpty()
                    val idx = parts.getOrNull(3)?.toIntOrNull()
                    if (stepCode.isBlank() || idx == null || idx !in 0..9) {
                        BaleCallbackAction.Invalid("پاسخ نیازسنجی نامعتبر است.")
                    } else {
                        BaleCallbackAction.NeedsAnswer(stepCode, idx)
                    }
                }
                "other" -> {
                    val stepCode = parts.getOrNull(2).orEmpty()
                    if (stepCode.isBlank()) BaleCallbackAction.Invalid("مرحله نیازسنجی نامعتبر است.")
                    else BaleCallbackAction.NeedsOther(stepCode)
                }
                "best" -> BaleCallbackAction.NeedsBestsellers
                else -> BaleCallbackAction.Invalid("دستور نیازسنجی ناشناخته است.")
            }
            "rcpt" -> when (parts.getOrNull(1)) {
                "paid" -> {
                    val code = parts.getOrNull(2).orEmpty().ifBlank { "order" }
                    BaleCallbackAction.PaidSendReceipt(code)
                }
                "cancel" -> {
                    val code = parts.getOrNull(2).orEmpty().ifBlank { "order" }
                    BaleCallbackAction.CancelReceipt(code)
                }
                else -> BaleCallbackAction.Invalid("دستور رسید پرداخت نامعتبر است.")
            }
            else -> BaleCallbackAction.Invalid("الگوی callback_data پشتیبانی نمی‌شود.")
        }
    }

    fun toReplyMarkupJson(rows: List<List<BaleInlineButton>>): JSONObject? {
        val keyboardArray = JSONArray()
        for (row in rows) {
            val rowArray = JSONArray()
            for (btn in row) {
                val label = btn.text.trim().take(48)
                if (label.isEmpty()) continue
                val obj = JSONObject().put("text", label)
                val cleanUrl = PaymentUrlNormalizer.normalize(btn.url)
                val cleanCb = btn.callbackData?.trim()?.takeIf { isValidCallbackData(it) }
                val cleanWebApp = if (FeatureFlags.MINI_APP_ENABLED) {
                    PaymentUrlNormalizer.normalize(btn.webAppUrl)
                } else {
                    null
                }
                when {
                    cleanWebApp != null -> obj.put("web_app", JSONObject().put("url", cleanWebApp))
                    cleanUrl != null -> obj.put("url", cleanUrl)
                    cleanCb != null -> obj.put("callback_data", cleanCb)
                    else -> continue
                }
                rowArray.put(obj)
            }
            if (rowArray.length() > 0) {
                keyboardArray.put(rowArray)
            }
        }
        return if (keyboardArray.length() > 0) {
            JSONObject().put("inline_keyboard", keyboardArray)
        } else {
            null
        }
    }

    private fun toReplyMarkupJsonOrEmpty(rows: List<List<BaleInlineButton>>): JSONObject =
        toReplyMarkupJson(rows) ?: JSONObject().put("inline_keyboard", JSONArray())

    /**
     * Stage 11 safety sanitizer: when [FeatureFlags.MINI_APP_ENABLED] is false,
     * guarantees NO `web_app` button or field can ever be emitted in any outgoing `reply_markup`.
     */
    fun sanitizeMarkupForFeatureFlags(markup: JSONObject?): JSONObject? {
        if (markup == null || FeatureFlags.MINI_APP_ENABLED) return markup
        val copy = JSONObject(markup.toString())
        fun stripRows(arrayKey: String) {
            val rows = copy.optJSONArray(arrayKey) ?: return
            val cleanRows = JSONArray()
            for (i in 0 until rows.length()) {
                val row = rows.optJSONArray(i) ?: continue
                val cleanRow = JSONArray()
                for (j in 0 until row.length()) {
                    val btn = row.optJSONObject(j) ?: continue
                    if (btn.has("web_app")) {
                        btn.remove("web_app")
                        // For inline buttons that only had web_app, drop the button completely
                        if (arrayKey == "inline_keyboard" && !btn.has("url") && !btn.has("callback_data")) {
                            continue
                        }
                    }
                    cleanRow.put(btn)
                }
                if (cleanRow.length() > 0) cleanRows.put(cleanRow)
            }
            if (cleanRows.length() > 0) {
                copy.put(arrayKey, cleanRows)
            } else {
                copy.remove(arrayKey)
            }
        }
        stripRows("inline_keyboard")
        stripRows("keyboard")
        return if (copy.has("inline_keyboard") || copy.has("keyboard")) copy else null
    }

    fun singleUrlButton(buttonText: String?, buttonUrl: String?): JSONObject? {
        val text = buttonText?.trim().orEmpty()
        val url = buttonUrl?.trim().orEmpty()
        if (text.isBlank() || url.isBlank()) return null
        return toReplyMarkupJson(listOf(listOf(BaleInlineButton(text = text, url = url))))
    }

    /**
     * Appends an on-demand "🔊 دریافت پاسخ صوتی" inline button on its own clean row
     * to an existing InlineKeyboardMarkup (or creates a single-button InlineKeyboardMarkup if null).
     */
    fun appendVoiceReplyButton(existingMarkup: JSONObject?, replyKey: String): JSONObject {
        val safeCallback = buildValidCallbackData("voc", replyKey.ifBlank { "last" })
        val voiceBtnObj = JSONObject()
            .put("text", "🔊 دریافت پاسخ صوتی")
            .put("callback_data", safeCallback)

        val rowsArray = JSONArray()
        val existingRows = existingMarkup?.optJSONArray("inline_keyboard")
        if (existingRows != null) {
            for (i in 0 until existingRows.length()) {
                val row = existingRows.optJSONArray(i) ?: continue
                val clonedRow = JSONArray()
                for (j in 0 until row.length()) {
                    val item = row.optJSONObject(j) ?: continue
                    clonedRow.put(JSONObject(item.toString()))
                }
                if (clonedRow.length() > 0) rowsArray.put(clonedRow)
            }
        }
        rowsArray.put(JSONArray().put(voiceBtnObj))
        return JSONObject().put("inline_keyboard", rowsArray)
    }

    /**
     * Stage 11: Builds the full 4-row persistent bottom ReplyKeyboardMarkup (without Mini App),
     * adapting the voice toggle label dynamically to the user's [voiceEnabled] state.
     */
    fun persistentMainReplyKeyboard(
        voiceEnabled: Boolean,
        config: PersistentKeyboardConfig = PersistentKeyboardConfig()
    ): JSONObject? = sanitizeMarkupForFeatureFlags(config.toReplyKeyboardMarkupJson(voiceEnabled))

    /**
     * Persistent bottom ReplyKeyboardMarkup (Stage 11 full 4-row menu with dynamic voice toggle).
     * Falls back to a minimal 1-button toggle ONLY if the manager explicitly turned off every button.
     */
    fun voiceToggleReplyKeyboard(
        voiceEnabled: Boolean,
        config: PersistentKeyboardConfig = PersistentKeyboardConfig()
    ): JSONObject {
        persistentMainReplyKeyboard(voiceEnabled, config)?.let { return it }
        val buttonObj = JSONObject().put("text", voiceToggleLabel(voiceEnabled, config))
        val row = JSONArray().put(buttonObj)
        val keyboard = JSONArray().put(row)
        return JSONObject().apply {
            put("keyboard", keyboard)
            put("resize_keyboard", true)
            put("is_persistent", true)
            put("one_time_keyboard", false)
        }
    }

    /**
     * Appends the persistent voice toggle inline button ("🔇 لغو پیام صوتی" / "🔊 فعال‌سازی صوتی")
     * as the final row of an existing InlineKeyboardMarkup (replacing any previous toggle row).
     */
    fun appendVoiceToggleButton(
        existingMarkup: JSONObject?,
        voiceEnabled: Boolean,
        config: PersistentKeyboardConfig = PersistentKeyboardConfig()
    ): JSONObject {
        val toggleBtnObj = JSONObject()
            .put("text", voiceToggleLabel(voiceEnabled, config))
            .put("callback_data", CALLBACK_TOGGLE_VOICE)

        val rowsArray = JSONArray()
        val existingRows = existingMarkup?.optJSONArray("inline_keyboard")
        if (existingRows != null) {
            for (i in 0 until existingRows.length()) {
                val row = existingRows.optJSONArray(i) ?: continue
                val clonedRow = JSONArray()
                for (j in 0 until row.length()) {
                    val item = row.optJSONObject(j) ?: continue
                    if (item.optString("callback_data") == CALLBACK_TOGGLE_VOICE) continue
                    clonedRow.put(JSONObject(item.toString()))
                }
                if (clonedRow.length() > 0) rowsArray.put(clonedRow)
            }
        }
        rowsArray.put(JSONArray().put(toggleBtnObj))
        return JSONObject().put("inline_keyboard", rowsArray)
    }

    /**
     * Preserves inline buttons under messages (order, size/color, payment, needs-discovery).
     * When no inline keyboard is attached, supplies the persistent bottom ReplyKeyboardMarkup
     * (which OutboundGuard automatically strips if already delivered unchanged to that chat).
     */
    fun attachVoiceToggleMarkup(
        existingInlineMarkup: JSONObject?,
        voiceEnabled: Boolean,
        config: PersistentKeyboardConfig = PersistentKeyboardConfig()
    ): JSONObject {
        val hasInlineRows = (existingInlineMarkup?.optJSONArray("inline_keyboard")?.length() ?: 0) > 0
        return if (hasInlineRows) {
            appendVoiceToggleButton(existingInlineMarkup, voiceEnabled, config)
        } else {
            voiceToggleReplyKeyboard(voiceEnabled, config)
        }
    }

    /**
     * Appends the two mandatory post-payment receipt inline buttons
     * («✅ واریز کردم، ارسال رسید» and «❌ انصراف») linked to [orderCode].
     */
    fun appendReceiptActionButtons(
        existingMarkup: JSONObject?,
        orderCode: String
    ): JSONObject {
        val cleanCode = orderCode.trim().ifBlank { "order" }.take(20)
        val paidBtnObj = JSONObject()
            .put("text", BTN_PAID_SEND_RECEIPT)
            .put("callback_data", buildValidCallbackData("rcpt", "paid", cleanCode))
        val cancelBtnObj = JSONObject()
            .put("text", BTN_CANCEL_RECEIPT)
            .put("callback_data", buildValidCallbackData("rcpt", "cancel", cleanCode))

        val rowsArray = JSONArray()
        val existingRows = existingMarkup?.optJSONArray("inline_keyboard")
        if (existingRows != null) {
            for (i in 0 until existingRows.length()) {
                val row = existingRows.optJSONArray(i) ?: continue
                val clonedRow = JSONArray()
                for (j in 0 until row.length()) {
                    val item = row.optJSONObject(j) ?: continue
                    val cb = item.optString("callback_data")
                    if (cb.startsWith("rcpt:")) continue
                    clonedRow.put(JSONObject(item.toString()))
                }
                if (clonedRow.length() > 0) rowsArray.put(clonedRow)
            }
        }
        rowsArray.put(JSONArray().put(paidBtnObj))
        rowsArray.put(JSONArray().put(cancelBtnObj))
        return JSONObject().put("inline_keyboard", rowsArray)
    }

    /**
     * Inline keyboard with only the «❌ انصراف» button while awaiting the receipt photo.
     */
    fun cancelReceiptOnlyKeyboard(orderCode: String): JSONObject {
        val cleanCode = orderCode.trim().ifBlank { "order" }.take(20)
        return toReplyMarkupJsonOrEmpty(
            listOf(
                listOf(
                    BaleInlineButton(
                        text = BTN_CANCEL_RECEIPT,
                        callbackData = buildValidCallbackData("rcpt", "cancel", cleanCode)
                    )
                )
            )
        )
    }

    /**
     * Stage 11: Inline payment buttons for unpaid orders shown inside «🛒 سفارش‌های من».
     */
    fun unpaidOrdersPaymentKeyboard(unpaidOrders: List<OrderRecord>): JSONObject? {
        if (unpaidOrders.isEmpty()) return null
        val rows = unpaidOrders.take(5).map { order ->
            val cleanCode = order.orderCode.trim().ifBlank { order.id.take(12) }
            listOf(
                BaleInlineButton(
                    text = "💳 پرداخت سفارش $cleanCode (${formatToman(order.totalPriceToman)})",
                    callbackData = buildValidCallbackData("payord", cleanCode)
                )
            )
        }
        return toReplyMarkupJson(rows)
    }

    /**
     * Stage 11: Quick inline CTA when customer taps «💳 پرداخت» without an open order yet.
     */
    fun openCatalogQuickKeyboard(): JSONObject = toReplyMarkupJsonOrEmpty(
        listOf(
            listOf(BaleInlineButton("📋 مشاهده کاتالوگ محصولات", callbackData = buildValidCallbackData("cat", "0")))
        )
    )

    /** 1) Main store inline menu keyboard */
    fun mainMenuKeyboard(): JSONObject {
        val rows = listOf(
            listOf(
                BaleInlineButton("👜 کاتالوگ محصولات", callbackData = buildValidCallbackData("cat", "0")),
                BaleInlineButton("📏 راهنمای سایز", callbackData = buildValidCallbackData("menu", "size"))
            ),
            listOf(
                BaleInlineButton("🛡 اصالت و گارانتی", callbackData = buildValidCallbackData("menu", "ship")),
                BaleInlineButton("🤖 مشاوره خرید", callbackData = buildValidCallbackData("menu", "ai"))
            ),
            listOf(
                BaleInlineButton("💳 پرداخت و اقساط", callbackData = buildValidCallbackData("menu", "pay"))
            )
        )
        return toReplyMarkupJsonOrEmpty(rows)
    }

    /**
     * 2) Action buttons under a leather product card:
     * Full-width primary CTAs (Order & Payment) stacked cleanly above compact 2-column secondary actions.
     */
    fun productActionKeyboard(product: LeatherProduct, paymentUrl: String? = product.paymentUrl): JSONObject {
        val shortId = product.id.ifBlank { "item" }.take(18)
        val rows = mutableListOf<List<BaleInlineButton>>()
        // Primary CTA Row 1 (full-width): Order
        rows.add(
            listOf(
                BaleInlineButton("✅ 🛒 ثبت سفارش سریع", callbackData = buildValidCallbackData("ord", shortId))
            )
        )
        // Primary CTA Row 2 (full-width): Payment
        val cleanPay = paymentUrl?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        if (cleanPay != null) {
            rows.add(listOf(BaleInlineButton("💳 پرداخت آنلاین (${formatToman(product.priceToman)})", url = cleanPay)))
        } else {
            rows.add(listOf(BaleInlineButton("💳 دریافت لینک یا کارت پرداخت", callbackData = buildValidCallbackData("pay", "bale", shortId))))
        }
        // Secondary Row 3 (2-column): Size Guide & Back to Catalog
        rows.add(
            listOf(
                BaleInlineButton("📏 سایز و رنگ", callbackData = buildValidCallbackData("psz", shortId)),
                BaleInlineButton("👜 کاتالوگ", callbackData = buildValidCallbackData("cat", "0"))
            )
        )
        return toReplyMarkupJsonOrEmpty(rows)
    }

    /** 3) Paginated catalog product list keyboard */
    fun catalogListKeyboard(products: List<LeatherProduct>, page: Int = 0, pageSize: Int = 5): JSONObject {
        val safePage = page.coerceAtLeast(0)
        val start = safePage * pageSize
        val slice = products.drop(start).take(pageSize)
        val rows = mutableListOf<List<BaleInlineButton>>()
        slice.forEach { prod ->
            val shortId = prod.id.ifBlank { "item" }.take(18)
            rows.add(
                listOf(
                    BaleInlineButton(
                        text = "${prod.title.take(26)} • ${formatToman(prod.priceToman)}",
                        callbackData = buildValidCallbackData("prd", shortId)
                    )
                )
            )
        }
        val navRow = mutableListOf<BaleInlineButton>()
        if (safePage > 0) {
            navRow.add(BaleInlineButton("▶ صفحه قبل", callbackData = buildValidCallbackData("cat", (safePage - 1).toString())))
        }
        if (start + pageSize < products.size) {
            navRow.add(BaleInlineButton("صفحه بعد ◀", callbackData = buildValidCallbackData("cat", (safePage + 1).toString())))
        }
        if (navRow.isNotEmpty()) rows.add(navRow)
        rows.add(listOf(BaleInlineButton("🏠 منوی اصلی", callbackData = buildValidCallbackData("menu", "home"))))
        return toReplyMarkupJsonOrEmpty(rows)
    }

    /**
     * Builds the exact button rows shown to customers in Bale for all configured & enabled gateways
     * (Bale Wallet, SnappPay, TorobPay, DigiPay, Zarinpal, IDPay, Custom Link, Card-to-Card),
     * reading from both [BotSettings] and the Room `payment_links` table with URL normalization.
     * Also drives the live Bale payment menu preview in Settings/Payments UI.
     */
    fun previewPaymentMenuRows(
        settings: BotSettings,
        trackingCode: String = "pay",
        directGatewayUrl: String? = null,
        paymentLinks: List<PaymentLink> = emptyList()
    ): List<List<BaleInlineButton>> {
        val cleanTrk = trackingCode.ifBlank { "inv" }.take(16)
        val rows = mutableListOf<List<BaleInlineButton>>()
        val seenUrls = HashSet<String>()

        val direct = PaymentUrlNormalizer.normalize(directGatewayUrl)
        if (direct != null) {
            seenUrls.add(direct.lowercase())
            rows.add(listOf(BaleInlineButton("💳 پرداخت مستقیم آنلاین", url = direct)))
        }

        val statuses = PaymentGatewayCatalog.resolveAll(settings, paymentLinks)
        for (status in statuses) {
            if (!status.shownInBot) continue
            if (status.isCallbackButton) {
                rows.add(
                    listOf(
                        BaleInlineButton(
                            text = status.buttonLabelFa,
                            callbackData = buildValidCallbackData("pay", status.callbackCode, cleanTrk)
                        )
                    )
                )
            } else {
                val url = status.effectiveUrl ?: continue
                if (seenUrls.add(url.lowercase())) {
                    rows.add(listOf(BaleInlineButton(text = status.buttonLabelFa, url = url)))
                }
            }
        }
        return rows
    }

    /** 4) Multi-gateway payment keyboard (all 8 Iranian gateways from settings + payment_links table) */
    fun multiGatewayPaymentKeyboard(
        settings: BotSettings,
        trackingCode: String,
        directGatewayUrl: String? = null,
        paymentLinks: List<PaymentLink> = emptyList()
    ): JSONObject {
        val rows = previewPaymentMenuRows(
            settings = settings,
            trackingCode = trackingCode,
            directGatewayUrl = directGatewayUrl,
            paymentLinks = paymentLinks
        )
        return toReplyMarkupJson(rows) ?: JSONObject().put("inline_keyboard", JSONArray())
    }

    /**
     * 5) Stage 6 needs-discovery question keyboard:
     * Renders 3..5 quick-reply buttons (2 per row for clean readability) PLUS the mandatory «✏️ چیز دیگه» button.
     */
    fun needsQuestionKeyboard(
        step: NeedsDiscoveryStep,
        quickOptions: List<String>
    ): JSONObject {
        val normalized = quickOptions.map { it.trim() }.filter { it.isNotEmpty() }.take(5)
        val rows = mutableListOf<List<BaleInlineButton>>()
        val optionButtons = normalized.mapIndexed { idx, label ->
            BaleInlineButton(
                text = label.take(34),
                callbackData = buildValidCallbackData("nd", "ans", step.code, idx.toString())
            )
        }
        // Arrange 2 buttons per row when labels are compact, or 1 per row if longer
        var i = 0
        while (i < optionButtons.size) {
            val cur = optionButtons[i]
            val next = optionButtons.getOrNull(i + 1)
            if (next != null && cur.text.length <= 22 && next.text.length <= 22) {
                rows.add(listOf(cur, next))
                i += 2
            } else {
                rows.add(listOf(cur))
                i += 1
            }
        }
        // Mandatory «چیز دیگه» button on its own clear row
        rows.add(
            listOf(
                BaleInlineButton(
                    text = NeedsDiscoverySettings.OTHER_BUTTON_LABEL,
                    callbackData = buildValidCallbackData("nd", "other", step.code)
                )
            )
        )
        return toReplyMarkupJsonOrEmpty(rows)
    }

    /**
     * 6) Stage 6 tailored recommendation keyboard:
     * Quick view buttons for the 2..3 recommended real catalog products + 1 complementary cross-sell item.
     */
    fun recommendedProductsKeyboard(
        primaryProducts: List<RecommendedLeatherItem>,
        complement: ComplementaryLeatherItem?
    ): JSONObject {
        val badges = listOf("1️⃣", "2️⃣", "3️⃣")
        val rows = mutableListOf<List<BaleInlineButton>>()
        primaryProducts.take(3).forEachIndexed { idx, item ->
            val p = item.product
            val shortId = p.id.ifBlank { "item" }.take(18)
            val badge = badges.getOrElse(idx) { "•" }
            rows.add(
                listOf(
                    BaleInlineButton(
                        text = "$badge ${p.title.take(22)} • ${formatToman(p.priceToman)}",
                        callbackData = buildValidCallbackData("prd", shortId)
                    )
                )
            )
        }
        if (complement != null) {
            val c = complement.product
            val shortId = c.id.ifBlank { "comp" }.take(18)
            rows.add(
                listOf(
                    BaleInlineButton(
                        text = "✨ پیشنهاد مکمل: ${c.title.take(22)}",
                        callbackData = buildValidCallbackData("prd", shortId)
                    )
                )
            )
        }
        rows.add(
            listOf(
                BaleInlineButton("👜 کل کاتالوگ", callbackData = buildValidCallbackData("cat", "0")),
                BaleInlineButton("💳 روش‌های پرداخت", callbackData = buildValidCallbackData("menu", "pay"))
            )
        )
        return toReplyMarkupJsonOrEmpty(rows)
    }
}
