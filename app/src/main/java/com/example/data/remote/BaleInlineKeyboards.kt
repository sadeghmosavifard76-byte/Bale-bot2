package com.example.data.remote

import com.example.ai.ComplementaryLeatherItem
import com.example.ai.NeedsDiscoverySettings
import com.example.ai.NeedsDiscoveryStep
import com.example.ai.RecommendedLeatherItem
import com.example.data.model.BotSettings
import com.example.data.model.LeatherProduct
import com.example.data.model.PaymentLink
import com.example.data.model.formatToman
import com.example.finance.PaymentGatewayCatalog
import com.example.finance.PaymentUrlNormalizer
import org.json.JSONArray
import org.json.JSONObject

data class BaleInlineButton(
    val text: String,
    val url: String? = null,
    val callbackData: String? = null
)

sealed interface BaleCallbackAction {
    data object OpenMainMenu : BaleCallbackAction
    data class OpenCatalogPage(val page: Int) : BaleCallbackAction
    data class ViewProduct(val productShortId: String) : BaleCallbackAction
    data class OrderProduct(val productShortId: String) : BaleCallbackAction
    data class ProductSizeGuide(val productShortId: String) : BaleCallbackAction
    data class SelectGateway(val gatewayCode: String, val trackingCode: String) : BaleCallbackAction
    data object OpenSizeGuide : BaleCallbackAction
    data object OpenShippingWarranty : BaleCallbackAction
    data object OpenConsultant : BaleCallbackAction
    data object OpenPayments : BaleCallbackAction
    data class RequestVoiceReply(val replyKey: String) : BaleCallbackAction
    data object ToggleVoicePreference : BaleCallbackAction
    data class NeedsAnswer(val stepCode: String, val optionIndex: Int) : BaleCallbackAction
    data class NeedsOther(val stepCode: String) : BaleCallbackAction
    data object NeedsBestsellers : BaleCallbackAction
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
    const val BTN_ENABLE_VOICE = "🔊 فعال‌سازی پیام صوتی"
    const val CALLBACK_TOGGLE_VOICE = "vpref:toggle"

    fun voiceToggleLabel(voiceEnabled: Boolean): String =
        if (voiceEnabled) BTN_DISABLE_VOICE else BTN_ENABLE_VOICE

    /**
     * Detects whether an incoming customer text message is a tap on the persistent
     * ReplyKeyboard voice preference button.
     * Returns `false` for mute ("🔇 لغو پیام صوتی"), `true` for unmute ("🔊 فعال‌سازی پیام صوتی"),
     * or `null` for any regular customer message.
     */
    fun detectVoiceToggleTextCommand(rawText: String?): Boolean? {
        val clean = rawText?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
        if (clean.isEmpty()) return null
        val compact = clean.replace('\u200C', ' ').replace(Regex("\\s+"), " ")
        return when {
            clean == BTN_DISABLE_VOICE ||
                "لغو پیام صوتی" in compact ||
                "غیرفعال سازی پیام صوتی" in compact ||
                "خاموش کردن پیام صوتی" in compact -> false
            clean == BTN_ENABLE_VOICE ||
                "فعال سازی پیام صوتی" in compact ||
                "فعالسازی پیام صوتی" in compact ||
                "روشن کردن پیام صوتی" in compact -> true
            else -> null
        }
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
        if (!isValidCallbackData(raw)) {
            return BaleCallbackAction.Invalid("داده دکمه شیشه‌ای نامعتبر است.")
        }
        val parts = raw!!.split(":")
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
                when {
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
     * Persistent bottom ReplyKeyboardMarkup containing the single voice preference toggle button
     * ("🔇 لغو پیام صوتی" when enabled, or "🔊 فعال‌سازی پیام صوتی" when disabled).
     */
    fun voiceToggleReplyKeyboard(voiceEnabled: Boolean): JSONObject {
        val buttonObj = JSONObject().put("text", voiceToggleLabel(voiceEnabled))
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
     * Appends the persistent voice toggle inline button ("🔇 لغو پیام صوتی" / "🔊 فعال‌سازی پیام صوتی")
     * as the final row of an existing InlineKeyboardMarkup (replacing any previous toggle row).
     */
    fun appendVoiceToggleButton(existingMarkup: JSONObject?, voiceEnabled: Boolean): JSONObject {
        val toggleBtnObj = JSONObject()
            .put("text", voiceToggleLabel(voiceEnabled))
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
     * Ensures the voice preference toggle button is ALWAYS accessible:
     * - If [existingInlineMarkup] already carries inline buttons, appends the toggle button as the last row.
     * - Otherwise attaches the persistent bottom ReplyKeyboardMarkup.
     */
    fun attachVoiceToggleMarkup(existingInlineMarkup: JSONObject?, voiceEnabled: Boolean): JSONObject {
        val hasInlineRows = (existingInlineMarkup?.optJSONArray("inline_keyboard")?.length() ?: 0) > 0
        return if (hasInlineRows) {
            appendVoiceToggleButton(existingInlineMarkup, voiceEnabled)
        } else {
            voiceToggleReplyKeyboard(voiceEnabled)
        }
    }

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
        return toReplyMarkupJson(rows)!!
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
        return toReplyMarkupJson(rows)!!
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
        return toReplyMarkupJson(rows)!!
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
        return toReplyMarkupJson(rows)!!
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
        return toReplyMarkupJson(rows)!!
    }
}
