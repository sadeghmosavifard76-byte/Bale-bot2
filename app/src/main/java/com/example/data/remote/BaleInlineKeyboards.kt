package com.example.data.remote

import com.example.data.model.BotSettings
import com.example.data.model.LeatherProduct
import com.example.data.model.formatToman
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
    data class Invalid(val reason: String) : BaleCallbackAction
}

/**
 * Builds Bale/Telegram-compatible InlineKeyboardMarkup JSON objects with short, strictly validated callback_data.
 * All callback_data values obey Telegram/Bale's 1..64 byte UTF-8 limit and strict ASCII allowlist.
 */
object BaleInlineKeyboards {

    private val CALLBACK_ALLOWED_REGEX = Regex("^[a-z0-9:_-]{1,64}$")
    private const val MAX_CALLBACK_BYTES = 64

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
                val cleanUrl = btn.url?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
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
     * Appends an on-demand "🔊 دریافت پاسخ صوتی" inline button row to an existing InlineKeyboardMarkup
     * (or creates a single-button InlineKeyboardMarkup if [existingMarkup] is null).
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

    /** 2) Action buttons under a leather product card */
    fun productActionKeyboard(product: LeatherProduct, paymentUrl: String? = product.paymentUrl): JSONObject {
        val shortId = product.id.ifBlank { "item" }.take(18)
        val firstRow = mutableListOf(
            BaleInlineButton("🛒 ثبت سفارش", callbackData = buildValidCallbackData("ord", shortId)),
            BaleInlineButton("📏 سایز و رنگ", callbackData = buildValidCallbackData("psz", shortId))
        )
        val rows = mutableListOf<List<BaleInlineButton>>(firstRow)
        val cleanPay = paymentUrl?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        if (cleanPay != null) {
            rows.add(listOf(BaleInlineButton("💳 پرداخت آنلاین (${formatToman(product.priceToman)})", url = cleanPay)))
        } else {
            rows.add(listOf(BaleInlineButton("💳 دریافت لینک پرداخت", callbackData = buildValidCallbackData("pay", "bale", shortId))))
        }
        rows.add(listOf(BaleInlineButton("📋 بازگشت به کاتالوگ", callbackData = buildValidCallbackData("cat", "0"))))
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

    /** 4) Multi-gateway payment keyboard (Bale Wallet, SnappPay, TorobPay, DigiPay, Card-to-Card) */
    fun multiGatewayPaymentKeyboard(
        settings: BotSettings,
        trackingCode: String,
        directGatewayUrl: String? = null
    ): JSONObject {
        val cleanTrk = trackingCode.ifBlank { "inv" }.take(16)
        val rows = mutableListOf<List<BaleInlineButton>>()

        val direct = directGatewayUrl?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        if (direct != null) {
            rows.add(listOf(BaleInlineButton("💳 پرداخت مستقیم آنلاین", url = direct)))
        }
        if (settings.paymentProviderToken.isNotBlank()) {
            rows.add(listOf(BaleInlineButton("📱 پرداخت با کیف پول بله", callbackData = buildValidCallbackData("pay", "bale", cleanTrk))))
        }
        val installments = mutableListOf<BaleInlineButton>()
        settings.snappPayUrl.trim().takeIf { it.startsWith("https://") }?.let {
            installments.add(BaleInlineButton("اسنپ‌پی اقساطی", url = it))
        }
        settings.torobPayUrl.trim().takeIf { it.startsWith("https://") }?.let {
            installments.add(BaleInlineButton("ترب‌پی اقساطی", url = it))
        }
        settings.digiPayUrl.trim().takeIf { it.startsWith("https://") }?.let {
            installments.add(BaleInlineButton("دیجی‌پی اقساطی", url = it))
        }
        if (installments.isNotEmpty()) {
            rows.add(installments)
        }
        rows.add(listOf(BaleInlineButton("🏦 دریافت شماره کارت (کارت‌به‌کارت)", callbackData = buildValidCallbackData("pay", "card", cleanTrk))))
        return toReplyMarkupJson(rows)!!
    }
}
