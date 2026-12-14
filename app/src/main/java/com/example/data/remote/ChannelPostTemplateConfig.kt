package com.example.data.remote

import com.example.data.model.BotSettings
import com.example.data.model.LeatherProduct
import com.example.data.model.formatToman
import org.json.JSONArray
import org.json.JSONObject

enum class ChannelPostButtonType(
    val defaultLabel: String,
    val descriptionFa: String,
    val startParamPrefix: String
) {
    ORDER(
        defaultLabel = "🛒 ثبت سفارش سریع",
        descriptionFa = "هدایت مستقیم مشتری به ثبت سفارش همین محصول در ربات",
        startParamPrefix = "ord"
    ),
    ASK_BOT(
        defaultLabel = "💬 پرسش از ربات",
        descriptionFa = "شروع گفتگو و مشاوره با ربات درباره این محصول",
        startParamPrefix = "ask"
    ),
    CATALOG(
        defaultLabel = "📋 مشاهده کاتالوگ",
        descriptionFa = "باز کردن فهرست کامل محصولات فروشگاه در ربات",
        startParamPrefix = "cat"
    );

    companion object {
        fun fromRaw(raw: String?): ChannelPostButtonType? =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
    }
}

data class ChannelPostButtonSpec(
    val id: String,
    val type: ChannelPostButtonType,
    val label: String = type.defaultLabel,
    val enabled: Boolean = true,
    val orderIndex: Int = 0
) {
    fun effectiveLabel(): String = label.trim().ifBlank { type.defaultLabel }.take(40)
}

/**
 * Configurable template for Bale channel product posts:
 * - Inline glass buttons (Order, Ask Bot, Catalog) with editable label, count (enabled), and order.
 * - Explicit auto-publish opt-in switch (OFF by default — channel publishing is controlled by manager).
 */
data class ChannelPostTemplateConfig(
    val autoPublishNewProductsEnabled: Boolean = false,
    val defaultTargetChannel: String = "",
    val buttons: List<ChannelPostButtonSpec> = defaultButtons()
) {
    fun orderedButtons(): List<ChannelPostButtonSpec> =
        buttons.sortedBy { it.orderIndex }

    fun enabledOrderedButtons(): List<ChannelPostButtonSpec> =
        orderedButtons().filter { it.enabled && it.effectiveLabel().isNotBlank() }

    /**
     * Builds Bale Bot API `InlineKeyboardMarkup` for a channel product post.
     * Uses `https://ble.ir/<botUsername>?start=...` deep-links when botUsername is available
     * (so every channel subscriber can tap to open the bot directly), with safe fallback to
     * validated `callback_data` if botUsername has not been fetched yet.
     */
    fun buildChannelPostInlineKeyboard(
        product: LeatherProduct,
        botUsername: String
    ): JSONObject? {
        val activeButtons = enabledOrderedButtons()
        if (activeButtons.isEmpty()) return null

        val cleanBotUser = botUsername.trim().removePrefix("@").trim()
        val shortProdId = product.id.trim().replace(Regex("[^a-zA-Z0-9_-]"), "").take(18).ifBlank { "item" }

        val rows = activeButtons.map { spec ->
            val label = spec.effectiveLabel()
            val button = if (cleanBotUser.isNotBlank()) {
                val startParam = when (spec.type) {
                    ChannelPostButtonType.ORDER -> "ord_$shortProdId"
                    ChannelPostButtonType.ASK_BOT -> "ask_$shortProdId"
                    ChannelPostButtonType.CATALOG -> "catalog"
                }
                BaleInlineButton(
                    text = label,
                    url = "https://ble.ir/$cleanBotUser?start=$startParam"
                )
            } else {
                val cbData = when (spec.type) {
                    ChannelPostButtonType.ORDER -> BaleInlineKeyboards.buildValidCallbackData("ord", shortProdId)
                    ChannelPostButtonType.ASK_BOT -> BaleInlineKeyboards.buildValidCallbackData("menu", "ai")
                    ChannelPostButtonType.CATALOG -> BaleInlineKeyboards.buildValidCallbackData("cat", "0")
                }
                BaleInlineButton(
                    text = label,
                    callbackData = cbData
                )
            }
            listOf(button)
        }
        return BaleInlineKeyboards.toReplyMarkupJson(rows)
    }

    fun toButtonsJson(): String {
        val arr = JSONArray()
        orderedButtons().forEachIndexed { idx, spec ->
            arr.put(
                JSONObject()
                    .put("id", spec.id)
                    .put("type", spec.type.name)
                    .put("label", spec.effectiveLabel())
                    .put("enabled", spec.enabled)
                    .put("orderIndex", idx)
            )
        }
        return arr.toString()
    }

    companion object {
        fun defaultButtons(): List<ChannelPostButtonSpec> = listOf(
            ChannelPostButtonSpec(
                id = "btn_order",
                type = ChannelPostButtonType.ORDER,
                label = ChannelPostButtonType.ORDER.defaultLabel,
                enabled = true,
                orderIndex = 0
            ),
            ChannelPostButtonSpec(
                id = "btn_ask_bot",
                type = ChannelPostButtonType.ASK_BOT,
                label = ChannelPostButtonType.ASK_BOT.defaultLabel,
                enabled = true,
                orderIndex = 1
            ),
            ChannelPostButtonSpec(
                id = "btn_catalog",
                type = ChannelPostButtonType.CATALOG,
                label = ChannelPostButtonType.CATALOG.defaultLabel,
                enabled = true,
                orderIndex = 2
            )
        )

        fun parseButtonsJson(raw: String?): List<ChannelPostButtonSpec> {
            if (raw.isNullOrBlank()) return defaultButtons()
            return runCatching {
                val arr = JSONArray(raw)
                val parsed = mutableListOf<ChannelPostButtonSpec>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val type = ChannelPostButtonType.fromRaw(obj.optString("type")) ?: continue
                    val id = obj.optString("id", "").trim().ifBlank { "btn_${type.name.lowercase()}_$i" }
                    val label = obj.optString("label", "").trim().ifBlank { type.defaultLabel }
                    val enabled = obj.optBoolean("enabled", true)
                    val orderIdx = obj.optInt("orderIndex", i)
                    parsed.add(
                        ChannelPostButtonSpec(
                            id = id,
                            type = type,
                            label = label,
                            enabled = enabled,
                            orderIndex = orderIdx
                        )
                    )
                }
                if (parsed.isEmpty()) defaultButtons() else parsed.sortedBy { it.orderIndex }
            }.getOrElse { defaultButtons() }
        }

        fun fromSettings(settings: BotSettings): ChannelPostTemplateConfig = ChannelPostTemplateConfig(
            autoPublishNewProductsEnabled = settings.autoPublishChannelProductsEnabled,
            defaultTargetChannel = settings.publishTargetChannel.trim()
                .ifBlank { settings.sourceChannelList().firstOrNull().orEmpty() },
            buttons = parseButtonsJson(settings.channelPostButtonsJson)
        )

        fun buildDefaultPostText(product: LeatherProduct, shopName: String): String = buildString {
            append("✨ ${product.title.trim()}\n")
            append("🏷 دسته‌بندی: ${product.categoryEnum().faLabel} | جنس: ${product.leatherTypeEnum().faLabel}\n")
            if (product.priceToman > 0L) {
                append("💰 قیمت: ${formatToman(product.priceToman)}\n")
            }
            if (product.colors.isNotBlank()) append("🎨 رنگ‌بندی: ${product.colors.trim()}\n")
            if (product.sizes.isNotBlank()) append("📏 سایز / ابعاد: ${product.sizes.trim()}\n")
            if (product.stockCount > 0L) append("📦 موجودی: ${product.stockCount} عدد\n")
            if (product.description.isNotBlank()) {
                append("\n${product.description.trim()}\n")
            }
            if (shopName.isNotBlank()) {
                append("\n🌿 فروشگاه ${shopName.trim()}")
            }
        }.trim()
    }
}
