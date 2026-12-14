package com.example.data.remote

import com.example.data.model.BotSettings
import org.json.JSONArray
import org.json.JSONObject

/**
 * Stage 11: Built-in actions for the persistent bottom ReplyKeyboardMarkup (without Mini App).
 *
 * Default 4-row layout:
 * Row 0: 📋 کاتالوگ | 🎁 هدیه و ست
 * Row 1: 👜 کیف | 👞 کفش | 🪢 کمربند و اکسسوری
 * Row 2: 🛒 سفارش‌های من | 💳 پرداخت
 * Row 3: 🔇 لغو پیام صوتی (or 🔊 فعال‌سازی صوتی) | 🏠 منوی اصلی
 */
enum class PersistentKeyboardAction(
    val id: String,
    val defaultRow: Int,
    val defaultOrder: Int,
    val defaultLabelFa: String,
    val defaultSecondaryLabelFa: String = "",
    val descriptionFa: String
) {
    CATALOG(
        id = "catalog",
        defaultRow = 0,
        defaultOrder = 0,
        defaultLabelFa = "📋 کاتالوگ",
        descriptionFa = "نمایش فهرست کاتالوگ فروشگاه"
    ),
    GIFT_AND_SET(
        id = "gift_set",
        defaultRow = 0,
        defaultOrder = 1,
        defaultLabelFa = "🎁 هدیه و ست",
        descriptionFa = "شروع نیازسنجی با فرض خرید هدیه"
    ),
    CATEGORY_BAGS(
        id = "cat_bags",
        defaultRow = 1,
        defaultOrder = 0,
        defaultLabelFa = "👜 کیف",
        descriptionFa = "نمایش کیف‌ها + شروع نیازسنجی بدون پرسیدن نوع محصول"
    ),
    CATEGORY_SHOES(
        id = "cat_shoes",
        defaultRow = 1,
        defaultOrder = 1,
        defaultLabelFa = "👞 کفش",
        descriptionFa = "نمایش کفش‌ها + شروع نیازسنجی بدون پرسیدن نوع محصول"
    ),
    CATEGORY_BELTS(
        id = "cat_belts",
        defaultRow = 1,
        defaultOrder = 2,
        defaultLabelFa = "🪢 کمربند و اکسسوری",
        descriptionFa = "نمایش کمربند و اکسسوری + شروع نیازسنجی"
    ),
    MY_ORDERS(
        id = "my_orders",
        defaultRow = 2,
        defaultOrder = 0,
        defaultLabelFa = "🛒 سفارش‌های من",
        descriptionFa = "لیست سفارش‌های ثبت‌شده مشتری با وضعیت، مبلغ و کد رهگیری"
    ),
    PAYMENT(
        id = "payment",
        defaultRow = 2,
        defaultOrder = 1,
        defaultLabelFa = "💳 پرداخت",
        descriptionFa = "باز کردن درگاه‌های پرداخت برای سفارش باز مشتری"
    ),
    VOICE_TOGGLE(
        id = "voice_toggle",
        defaultRow = 3,
        defaultOrder = 0,
        defaultLabelFa = "🔇 لغو پیام صوتی",
        defaultSecondaryLabelFa = "🔊 فعال‌سازی صوتی",
        descriptionFa = "تغییر وضعیت ارسال ویس برای هر کاربر با برچسب پویا"
    ),
    MAIN_MENU(
        id = "main_menu",
        defaultRow = 3,
        defaultOrder = 1,
        defaultLabelFa = "🏠 منوی اصلی",
        descriptionFa = "بازگشت به منوی اصلی فروشگاه"
    );

    companion object {
        fun fromId(id: String?): PersistentKeyboardAction? =
            entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) }
    }
}

data class PersistentKeyboardButtonConfig(
    val action: PersistentKeyboardAction,
    val labelFa: String = action.defaultLabelFa,
    val secondaryLabelFa: String = action.defaultSecondaryLabelFa,
    val row: Int = action.defaultRow,
    val order: Int = action.defaultOrder,
    val enabled: Boolean = true
) {
    /**
     * Resolves the exact button label rendered in Bale for the given user's [voiceEnabled] state.
     * For [PersistentKeyboardAction.VOICE_TOGGLE]:
     * - voiceEnabled == true  -> [labelFa] ("🔇 لغو پیام صوتی")
     * - voiceEnabled == false -> [secondaryLabelFa] ("🔊 فعال‌سازی صوتی")
     */
    fun effectiveLabel(voiceEnabled: Boolean): String {
        return if (action == PersistentKeyboardAction.VOICE_TOGGLE) {
            if (voiceEnabled) {
                labelFa.trim().ifBlank { action.defaultLabelFa }
            } else {
                secondaryLabelFa.trim().ifBlank { action.defaultSecondaryLabelFa }
            }
        } else {
            labelFa.trim().ifBlank { action.defaultLabelFa }
        }
    }
}

data class PersistentKeyboardConfig(
    val enabled: Boolean = true,
    val buttons: List<PersistentKeyboardButtonConfig> = defaultButtons()
) {
    /**
     * Builds the visible matrix of button labels grouped by row (sorted by row, then order).
     */
    fun buildRows(voiceEnabled: Boolean): List<List<String>> {
        if (!enabled) return emptyList()
        return buttons
            .filter { it.enabled }
            .sortedWith(compareBy<PersistentKeyboardButtonConfig> { it.row }.thenBy { it.order })
            .groupBy { it.row }
            .toSortedMap()
            .values
            .map { rowButtons ->
                rowButtons.map { it.effectiveLabel(voiceEnabled).take(48) }.filter { it.isNotBlank() }
            }
            .filter { it.isNotEmpty() }
    }

    /**
     * Builds a Bale Bot API-compliant `ReplyKeyboardMarkup` JSON payload with
     * `resize_keyboard = true`, `is_persistent = true`, and `one_time_keyboard = false`.
     * Never emits `web_app` buttons.
     */
    fun toReplyKeyboardMarkupJson(voiceEnabled: Boolean): JSONObject? {
        val rows = buildRows(voiceEnabled)
        if (rows.isEmpty()) return null
        val keyboard = JSONArray()
        for (row in rows) {
            val rowArr = JSONArray()
            for (label in row) {
                rowArr.put(JSONObject().put("text", label))
            }
            if (rowArr.length() > 0) keyboard.put(rowArr)
        }
        if (keyboard.length() == 0) return null
        return JSONObject().apply {
            put("keyboard", keyboard)
            put("resize_keyboard", true)
            put("is_persistent", true)
            put("one_time_keyboard", false)
        }
    }

    /**
     * Deterministic fingerprint representing the exact rendered keyboard for (config, voiceEnabled).
     * Used by OutboundGuard so the keyboard is ONLY re-sent when it actually changes.
     */
    fun fingerprint(voiceEnabled: Boolean): String =
        buildRows(voiceEnabled).joinToString("||") { row -> row.joinToString("|") }

    fun buttonFor(action: PersistentKeyboardAction): PersistentKeyboardButtonConfig =
        buttons.firstOrNull { it.action == action } ?: PersistentKeyboardButtonConfig(action)

    fun updateButton(
        action: PersistentKeyboardAction,
        transform: (PersistentKeyboardButtonConfig) -> PersistentKeyboardButtonConfig
    ): PersistentKeyboardConfig = copy(
        buttons = buttons.map { if (it.action == action) transform(it) else it }
    )

    fun moveButton(action: PersistentKeyboardAction, delta: Int): PersistentKeyboardConfig {
        val sorted = buttons.sortedWith(compareBy<PersistentKeyboardButtonConfig> { it.row }.thenBy { it.order })
            .toMutableList()
        val idx = sorted.indexOfFirst { it.action == action }
        if (idx < 0) return this
        val targetIdx = (idx + delta).coerceIn(0, sorted.lastIndex)
        if (targetIdx == idx) return this
        val moving = sorted[idx]
        val other = sorted[targetIdx]
        // Swap positions (row & order) cleanly so the preview updates predictably
        sorted[idx] = other.copy(row = moving.row, order = moving.order)
        sorted[targetIdx] = moving.copy(row = other.row, order = other.order)
        return copy(buttons = sorted)
    }

    fun toJson(): String = JSONObject().apply {
        put("enabled", enabled)
        val arr = JSONArray()
        buttons.forEach { b ->
            arr.put(
                JSONObject().apply {
                    put("action", b.action.id)
                    put("labelFa", b.labelFa.trim().ifBlank { b.action.defaultLabelFa })
                    if (b.action == PersistentKeyboardAction.VOICE_TOGGLE) {
                        put("secondaryLabelFa", b.secondaryLabelFa.trim().ifBlank { b.action.defaultSecondaryLabelFa })
                    }
                    put("row", b.row.coerceIn(0, 5))
                    put("order", b.order.coerceIn(0, 10))
                    put("enabled", b.enabled)
                }
            )
        }
        put("buttons", arr)
    }.toString()

    companion object {
        fun defaultButtons(): List<PersistentKeyboardButtonConfig> =
            PersistentKeyboardAction.entries.map { PersistentKeyboardButtonConfig(action = it) }

        fun fromSettings(settings: BotSettings): PersistentKeyboardConfig =
            fromJson(settings.persistentKeyboardJson)

        fun fromJson(raw: String?): PersistentKeyboardConfig {
            if (raw.isNullOrBlank()) return PersistentKeyboardConfig()
            return runCatching {
                val root = JSONObject(raw)
                val enabled = root.optBoolean("enabled", true)
                val arr = root.optJSONArray("buttons") ?: return PersistentKeyboardConfig(enabled = enabled)
                val byAction = LinkedHashMap<PersistentKeyboardAction, PersistentKeyboardButtonConfig>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val action = PersistentKeyboardAction.fromId(obj.optString("action")) ?: continue
                    byAction[action] = PersistentKeyboardButtonConfig(
                        action = action,
                        labelFa = obj.optString("labelFa", action.defaultLabelFa).trim().ifBlank { action.defaultLabelFa },
                        secondaryLabelFa = obj.optString("secondaryLabelFa", action.defaultSecondaryLabelFa)
                            .trim()
                            .ifBlank { action.defaultSecondaryLabelFa },
                        row = obj.optInt("row", action.defaultRow).coerceIn(0, 5),
                        order = obj.optInt("order", action.defaultOrder).coerceIn(0, 10),
                        enabled = obj.optBoolean("enabled", true)
                    )
                }
                val merged = PersistentKeyboardAction.entries.map { action ->
                    byAction[action] ?: PersistentKeyboardButtonConfig(action = action)
                }
                PersistentKeyboardConfig(enabled = enabled, buttons = merged)
            }.getOrDefault(PersistentKeyboardConfig())
        }
    }
}

sealed interface PersistentKeyboardCommand {
    data object Catalog : PersistentKeyboardCommand
    data object GiftAndSet : PersistentKeyboardCommand
    data object CategoryBags : PersistentKeyboardCommand
    data object CategoryShoes : PersistentKeyboardCommand
    data object CategoryBelts : PersistentKeyboardCommand
    data object MyOrders : PersistentKeyboardCommand
    data object Payment : PersistentKeyboardCommand
    /**
     * [explicitTarget] == false -> disable voice, true -> enable voice, null -> flip current preference.
     */
    data class VoiceToggle(val explicitTarget: Boolean?) : PersistentKeyboardCommand
    data object MainMenu : PersistentKeyboardCommand
}

/**
 * Deterministic command detector for persistent bottom ReplyKeyboard buttons.
 * Matches button taps BEFORE reaching AI, tolerating:
 * - presence or absence of emojis/symbols
 * - extra leading/trailing/internal spaces
 * - Arabic vs Persian letters (ي/ی, ك/ک, ة/ه)
 * - ZWNJ (\u200C) differences ("فعال‌سازی" vs "فعال سازی" vs "فعالسازی")
 * - custom labels configured by the store manager in Settings
 *
 * Strictly uses normalized full-text equality so normal customer sentences
 * (e.g. "کیف اداری چرم برای محل کار می‌خوام") are NEVER misclassified as keyboard commands.
 */
object PersistentKeyboardCommandMatcher {

    /**
     * Strips emojis/symbols/punctuation, normalizes Arabic/Persian characters & ZWNJ,
     * and collapses whitespace to a single space.
     */
    fun normalizeButtonText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val cp = raw.codePointAt(i)
            val charCount = Character.charCount(cp)
            when {
                // Variation selectors, ZWJ, directional marks -> skip
                cp == 0xFE0E || cp == 0xFE0F || cp == 0x200D || cp == 0x200E || cp == 0x200F -> Unit
                // ZWNJ / whitespace -> space
                cp == 0x200C || Character.isWhitespace(cp) -> sb.append(' ')
                // Arabic -> Persian normalization
                cp == 'ي'.code || cp == 'ى'.code -> sb.append('ی')
                cp == 'ك'.code -> sb.append('ک')
                cp == 'ة'.code -> sb.append('ه')
                cp == 'أ'.code || cp == 'إ'.code -> sb.append('ا')
                // Keep letters and digits (drops emojis, pictographs, dingbats, symbols, punctuation)
                Character.isLetterOrDigit(cp) -> sb.appendCodePoint(Character.toLowerCase(cp))
                else -> sb.append(' ')
            }
            i += charCount
        }
        return sb.toString().trim().replace(Regex("\\s+"), " ")
    }

    private fun compactNoSpaces(normalized: String): String = normalized.replace(" ", "")

    private val DEFAULT_CATALOG_SET = setOf("کاتالوگ", "کاتالوگمحصولات")
    private val DEFAULT_GIFT_SET = setOf("هدیهوست", "هدیه", "ستهدیه")
    private val DEFAULT_BAGS_SET = setOf("کیف", "کیفچرم", "کیفها")
    private val DEFAULT_SHOES_SET = setOf("کفش", "کفشچرم", "کفشها")
    private val DEFAULT_BELTS_SET = setOf("کمربندواکسسوری", "کمربند", "اکسسوری", "کمربنداکسسوری")
    private val DEFAULT_ORDERS_SET = setOf("سفارشهایمن", "سفارشمن", "سفارشاتمن", "پیگیریسفارش")
    private val DEFAULT_PAYMENT_SET = setOf("پرداخت", "پرداختسفارش", "روشهایپرداخت")
    private val DEFAULT_MUTE_VOICE_SET = setOf(
        "لغوپیامصوتی", "لغوصوتی", "غیرفعالسازیپیامصوتی", "غیرفعالسازیصوتی", "خاموشکردنپیامصوتی", "خاموشکردنصوتی"
    )
    private val DEFAULT_UNMUTE_VOICE_SET = setOf(
        "فعالسازیصوتی", "فعالسازیپیامصوتی", "روشنکردنصوتی", "روشنکردنپیامصوتی"
    )
    private val DEFAULT_MAIN_MENU_SET = setOf("منویاصلی", "منواصلی", "صفحهاصلی")

    fun match(
        rawText: String?,
        config: PersistentKeyboardConfig = PersistentKeyboardConfig()
    ): PersistentKeyboardCommand? {
        val norm = normalizeButtonText(rawText)
        if (norm.isEmpty()) return null
        val compact = compactNoSpaces(norm)

        // 1. Check custom/configured button labels first so manager renames always work immediately
        for (btn in config.buttons) {
            val primaryCompact = compactNoSpaces(normalizeButtonText(btn.labelFa))
            if (primaryCompact.isNotEmpty() && compact == primaryCompact) {
                return when (btn.action) {
                    PersistentKeyboardAction.CATALOG -> PersistentKeyboardCommand.Catalog
                    PersistentKeyboardAction.GIFT_AND_SET -> PersistentKeyboardCommand.GiftAndSet
                    PersistentKeyboardAction.CATEGORY_BAGS -> PersistentKeyboardCommand.CategoryBags
                    PersistentKeyboardAction.CATEGORY_SHOES -> PersistentKeyboardCommand.CategoryShoes
                    PersistentKeyboardAction.CATEGORY_BELTS -> PersistentKeyboardCommand.CategoryBelts
                    PersistentKeyboardAction.MY_ORDERS -> PersistentKeyboardCommand.MyOrders
                    PersistentKeyboardAction.PAYMENT -> PersistentKeyboardCommand.Payment
                    PersistentKeyboardAction.VOICE_TOGGLE -> PersistentKeyboardCommand.VoiceToggle(explicitTarget = false)
                    PersistentKeyboardAction.MAIN_MENU -> PersistentKeyboardCommand.MainMenu
                }
            }
            if (btn.action == PersistentKeyboardAction.VOICE_TOGGLE) {
                val secondaryCompact = compactNoSpaces(normalizeButtonText(btn.secondaryLabelFa))
                if (secondaryCompact.isNotEmpty() && compact == secondaryCompact) {
                    return PersistentKeyboardCommand.VoiceToggle(explicitTarget = true)
                }
            }
        }

        // 2. Fallback to canonical defaults (works with/without emoji, ZWNJ, extra spaces, or older label in client)
        return when (compact) {
            in DEFAULT_CATALOG_SET -> PersistentKeyboardCommand.Catalog
            in DEFAULT_GIFT_SET -> PersistentKeyboardCommand.GiftAndSet
            in DEFAULT_BAGS_SET -> PersistentKeyboardCommand.CategoryBags
            in DEFAULT_SHOES_SET -> PersistentKeyboardCommand.CategoryShoes
            in DEFAULT_BELTS_SET -> PersistentKeyboardCommand.CategoryBelts
            in DEFAULT_ORDERS_SET -> PersistentKeyboardCommand.MyOrders
            in DEFAULT_PAYMENT_SET -> PersistentKeyboardCommand.Payment
            in DEFAULT_MUTE_VOICE_SET -> PersistentKeyboardCommand.VoiceToggle(explicitTarget = false)
            in DEFAULT_UNMUTE_VOICE_SET -> PersistentKeyboardCommand.VoiceToggle(explicitTarget = true)
            in DEFAULT_MAIN_MENU_SET -> PersistentKeyboardCommand.MainMenu
            else -> null
        }
    }
}
