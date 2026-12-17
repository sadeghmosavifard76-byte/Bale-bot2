package com.example.service

import com.example.crm.JalaliCalendarUtil
import com.example.data.local.CustomerOrderStore
import com.example.data.local.GroupBotConfig
import com.example.data.local.GroupBotMode
import com.example.data.local.GroupManagementStore
import com.example.data.local.KnowledgeBaseStore
import com.example.data.local.PendingGroupLearning
import com.example.data.local.database.entities.KnowledgeFolderEntity
import com.example.data.local.database.entities.KnowledgeItemEntity
import com.example.data.local.database.entities.OrderEntity
import com.example.data.model.BotSettings
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.LeatherProduct
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.data.model.formatToman
import com.example.data.remote.BaleBotService
import com.example.util.SecretMasker
import java.util.UUID

sealed interface GroupMessageDecision {
    data class Handled(val outcome: AutoRespondOutcome) : GroupMessageDecision
    data object ContinueAsSellerMode : GroupMessageDecision
}

/**
 * Dedicated Bale group & supergroup handler implementing strict security and privacy controls:
 *
 * 1. Per-group mode: [GroupBotMode.SELLER] (default) vs [GroupBotMode.TEAM_ASSISTANT].
 *    Team Assistant mode ONLY activates when the app manager explicitly authorizes the group
 *    on the allowlist (`isAuthorizedTeamGroup == true && mode == TEAM_ASSISTANT`).
 * 2. In authorized Team Assistant groups, calling the bot by name or `@username` delivers
 *    management responses (e.g., aggregate sales count, revenue, top-selling products) with
 *    ZERO customer PII (no customer names, mobiles, addresses, postal codes, or chat IDs).
 * 3. In ALL other groups (unauthorized or SELLER mode), internal stats & internal data are
 *    strictly blocked and NEVER leaked.
 * 4. Only defined admins can issue instructions or teach the bot; every accepted instruction
 *    is PII-scrubbed and saved into Room [KnowledgeItemEntity] with Jalali date and source.
 * 5. Learning from group conversation is OFF by default, requires explicit opt-in switch +
 *    manager approval before entering [KnowledgeBaseStore], and scrubs PII before storage.
 */
class BaleGroupAssistantEngine(
    private val baleService: BaleBotService,
    private val groupStore: GroupManagementStore,
    private val customerOrderStore: CustomerOrderStore? = null,
    private val knowledgeBaseStore: KnowledgeBaseStore? = null,
    private val onKnowledgeItemUpserted: (suspend (KnowledgeItemEntity) -> Unit)? = null
) {

    suspend fun handleGroupMessage(
        incoming: IncomingBaleMessage,
        settings: BotSettings,
        products: List<LeatherProduct>,
        paymentLinks: List<PaymentLink> = emptyList(),
        nowMs: Long = System.currentTimeMillis()
    ): GroupMessageDecision {
        if (!incoming.isGroupChat()) return GroupMessageDecision.ContinueAsSellerMode

        val groupConfig = groupStore.recordGroupActivity(
            chatId = incoming.chatId,
            chatTitle = incoming.chatTitle,
            chatType = incoming.chatType
        )
        val addressed = isBotAddressed(incoming, settings)
        val teachInstruction = extractAdminTeachInstruction(incoming.text, settings)
        val statsQuery = isSalesStatsQuery(incoming.text)
        val isAuthorizedTeamAssistant = groupConfig.isEffectiveTeamAssistant()

        // --- Branch A: Unauthorized group OR default SELLER mode ---
        if (!isAuthorizedTeamAssistant) {
            if (statsQuery) {
                if (addressed) {
                    val refusal = "در این گروه دسترسی به آمار و داده‌های داخلی فروشگاه فعال نیست. برای معرفی و خرید محصولات در خدمت شما هستم."
                    val sent = baleService.sendMessage(
                        token = settings.botToken,
                        chatId = incoming.chatId,
                        text = refusal,
                        bypassDedupe = false
                    )
                    return GroupMessageDecision.Handled(
                        AutoRespondOutcome(
                            updatedMessage = incoming.copy(
                                matchedRuleTitle = "مسدودسازی آمار داخلی در گروه غیرمجاز",
                                autoReplied = sent.isSuccess,
                                replySource = "GROUP_ACCESS_GUARD"
                            ),
                            repliedByRule = sent.isSuccess,
                            textSent = sent.isSuccess,
                            errorNote = sent.exceptionOrNull()?.let { SecretMasker.safeMessage(it) }
                        )
                    )
                }
                // Never leak internal stats to unmentioned messages either; do not forward stats request to AI
                return GroupMessageDecision.Handled(
                    AutoRespondOutcome(
                        updatedMessage = incoming.copy(
                            matchedRuleTitle = "نادیده‌گرفتن درخواست آمار در گروه غیرمجاز",
                            autoReplied = false
                        )
                    )
                )
            }

            if (teachInstruction != null) {
                if (addressed) {
                    val refusal = "ثبت دستور و آموزش ربات فقط برای ادمین‌های تعریف‌شده در گروه‌های مجاز «دستیار تیم» فعال است."
                    val sent = baleService.sendMessage(
                        token = settings.botToken,
                        chatId = incoming.chatId,
                        text = refusal,
                        bypassDedupe = false
                    )
                    return GroupMessageDecision.Handled(
                        AutoRespondOutcome(
                            updatedMessage = incoming.copy(
                                matchedRuleTitle = "رد آموزش در گروه غیرمجاز",
                                autoReplied = sent.isSuccess,
                                replySource = "GROUP_ACCESS_GUARD"
                            ),
                            repliedByRule = sent.isSuccess,
                            textSent = sent.isSuccess
                        )
                    )
                }
                return GroupMessageDecision.Handled(AutoRespondOutcome(updatedMessage = incoming))
            }

            // Default SELLER mode behavior
            return GroupMessageDecision.ContinueAsSellerMode
        }

        // --- Branch B: Authorized TEAM_ASSISTANT group ---

        // 1. Admin-only instruction / teaching -> KnowledgeItemEntity
        if (teachInstruction != null) {
            val isAdmin = groupStore.isDefinedAdmin(incoming.senderUserId, incoming.senderUsername)
            if (!isAdmin) {
                val denied = "تنها ادمین‌های تعریف‌شده در تنظیمات اپلیکیشن می‌توانند به ربات دستور یا آموزش بدهند."
                val sent = baleService.sendMessage(
                    token = settings.botToken,
                    chatId = incoming.chatId,
                    text = denied,
                    bypassDedupe = false
                )
                return GroupMessageDecision.Handled(
                    AutoRespondOutcome(
                        updatedMessage = incoming.copy(
                            matchedRuleTitle = "رد آموزش از کاربر غیرادمین",
                            autoReplied = sent.isSuccess,
                            replySource = "GROUP_TEAM_ASSISTANT"
                        ),
                        repliedByRule = sent.isSuccess,
                        textSent = sent.isSuccess
                    )
                )
            }

            val savedItem = saveAdminTeachingToKnowledgeBase(
                rawInstruction = teachInstruction,
                groupConfig = groupConfig,
                nowMs = nowMs
            )
            val jalaliDate = JalaliCalendarUtil.epochMsToJalali(nowMs).format()
            val confirmText = if (savedItem != null) {
                "✅ دستور/آموزش شما پس از پاک‌سازی اطلاعات شخصی با موفقیت در پایگاه دانش ثبت شد.\n" +
                    "📌 عنوان: ${savedItem.title}\n" +
                    "📅 تاریخ ثبت: $jalaliDate\n" +
                    "🏷 منبع: آموزش ادمین در گروه «${groupConfig.chatTitle.ifBlank { groupConfig.chatId }}»"
            } else {
                "متن آموزش کوتاه یا خالی بود؛ لطفاً دستور کامل‌تری ارسال کنید."
            }
            val sent = baleService.sendMessage(
                token = settings.botToken,
                chatId = incoming.chatId,
                text = confirmText,
                bypassDedupe = false
            )
            return GroupMessageDecision.Handled(
                AutoRespondOutcome(
                    updatedMessage = incoming.copy(
                        matchedRuleTitle = "آموزش ادمین در پایگاه دانش",
                        autoReplied = sent.isSuccess,
                        replySource = "GROUP_TEAM_ASSISTANT"
                    ),
                    repliedByRule = sent.isSuccess,
                    textSent = sent.isSuccess,
                    errorNote = sent.exceptionOrNull()?.let { SecretMasker.safeMessage(it) }
                )
            )
        }

        // 2. Addressed management statistics request (aggregate ONLY, strictly zero customer PII)
        if (addressed && statsQuery) {
            val report = buildPrivacySafeSalesStatsReport(
                shopName = settings.shopName,
                products = products,
                paymentLinks = paymentLinks,
                nowMs = nowMs
            )
            val sent = baleService.sendMessage(
                token = settings.botToken,
                chatId = incoming.chatId,
                text = report,
                bypassDedupe = false
            )
            return GroupMessageDecision.Handled(
                AutoRespondOutcome(
                    updatedMessage = incoming.copy(
                        matchedRuleTitle = "گزارش آمار کلی دستیار تیم",
                        autoReplied = sent.isSuccess,
                        replySource = "GROUP_TEAM_ASSISTANT"
                    ),
                    repliedByRule = sent.isSuccess,
                    textSent = sent.isSuccess,
                    errorNote = sent.exceptionOrNull()?.let { SecretMasker.safeMessage(it) }
                )
            )
        }

        // 3. Opt-in group conversation learning (ONLY when switch is ON, PII scrubbed, awaits manager approval)
        if (groupConfig.canLearnFromConversation() && isLearnableConversationText(incoming.text)) {
            capturePendingLearning(
                rawText = incoming.text,
                groupConfig = groupConfig,
                nowMs = nowMs
            )
        }

        // 4. General direct mention in authorized Team Assistant group
        if (addressed) {
            val helpReply = buildTeamAssistantHelpReply(
                shopName = settings.shopName,
                productsCount = products.size,
                learningEnabled = groupConfig.conversationLearningEnabled
            )
            val sent = baleService.sendMessage(
                token = settings.botToken,
                chatId = incoming.chatId,
                text = helpReply,
                bypassDedupe = false
            )
            return GroupMessageDecision.Handled(
                AutoRespondOutcome(
                    updatedMessage = incoming.copy(
                        matchedRuleTitle = "پاسخ مدیریتی دستیار تیم",
                        autoReplied = sent.isSuccess,
                        replySource = "GROUP_TEAM_ASSISTANT"
                    ),
                    repliedByRule = sent.isSuccess,
                    textSent = sent.isSuccess,
                    errorNote = sent.exceptionOrNull()?.let { SecretMasker.safeMessage(it) }
                )
            )
        }

        // Unmentioned group chatter in Team Assistant mode: stay quiet
        return GroupMessageDecision.Handled(
            AutoRespondOutcome(
                updatedMessage = incoming.copy(
                    matchedRuleTitle = "مشاهده گروه دستیار تیم",
                    autoReplied = false
                )
            )
        )
    }

    /**
     * Computes aggregate-only sales metrics (order count, revenue, top-selling products, catalog stock).
     * NEVER reads or outputs customer names, mobile numbers, addresses, postal codes, or chat IDs,
     * and applies [GroupPiiScrubber] as an explicit second layer of protection.
     */
    suspend fun buildPrivacySafeSalesStatsReport(
        shopName: String,
        products: List<LeatherProduct>,
        paymentLinks: List<PaymentLink>,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val orders = runCatching { customerOrderStore?.getAllOrdersOnce().orEmpty() }
            .getOrDefault(emptyList())
        val customers = runCatching { customerOrderStore?.getAllCustomersOnce().orEmpty() }
            .getOrDefault(emptyList())

        val knownNames = (orders.map { it.customerName } + customers.map { it.fullName })
            .map { it.trim() }
            .filter { it.length >= 3 }
            .distinct()
        val knownMobiles = (orders.map { it.mobile } + customers.map { it.mobile })
            .map { it.trim() }
            .filter { it.length >= 9 }
            .distinct()

        // Aggregate orders + payment links cleanly without customer identifiers
        val totalOrderCount = if (orders.isNotEmpty()) orders.size else paymentLinks.size
        val paidOrderCount = if (orders.isNotEmpty()) {
            orders.count {
                it.status.equals(OrderEntity.STATUS_PAID, ignoreCase = true) ||
                    it.status.equals(OrderEntity.STATUS_SHIPPED, ignoreCase = true)
            }
        } else {
            paymentLinks.count {
                val st = it.statusEnum()
                st == PaymentStatus.PAID || st == PaymentStatus.CONFIRMED || st == PaymentStatus.SHIPPED
            }
        }
        val pendingOrderCount = (totalOrderCount - paidOrderCount).coerceAtLeast(0)

        val totalRevenueToman = if (orders.isNotEmpty()) {
            orders.sumOf { it.totalPriceToman.coerceAtLeast(0L) }
        } else {
            paymentLinks.sumOf { it.amountToman.coerceAtLeast(0L) }
        }
        val paidRevenueToman = if (orders.isNotEmpty()) {
            orders.filter {
                it.status.equals(OrderEntity.STATUS_PAID, ignoreCase = true) ||
                    it.status.equals(OrderEntity.STATUS_SHIPPED, ignoreCase = true)
            }.sumOf { it.totalPriceToman.coerceAtLeast(0L) }
        } else {
            paymentLinks.filter {
                val st = it.statusEnum()
                st == PaymentStatus.PAID || st == PaymentStatus.CONFIRMED || st == PaymentStatus.SHIPPED
            }.sumOf { it.amountToman.coerceAtLeast(0L) }
        }

        // Top-selling products (ONLY product title + aggregate quantity)
        val salesByProduct = LinkedHashMap<String, Int>()
        if (orders.isNotEmpty()) {
            orders.forEach { ord ->
                val safeTitle = GroupPiiScrubber.scrub(ord.productTitle, knownNames, knownMobiles)
                    .ifBlank { "محصول فروشگاه" }
                salesByProduct[safeTitle] = (salesByProduct[safeTitle] ?: 0) + ord.quantity.coerceAtLeast(1)
            }
        } else {
            paymentLinks.forEach { link ->
                val safeTitle = GroupPiiScrubber.scrub(link.title, knownNames, knownMobiles)
                    .ifBlank { "محصول فروشگاه" }
                salesByProduct[safeTitle] = (salesByProduct[safeTitle] ?: 0) + 1
            }
        }
        val topSellers = salesByProduct.entries
            .sortedByDescending { it.value }
            .take(5)

        val lowStockCount = products.count { it.stockCount in 0L..2L }
        val jalaliDate = JalaliCalendarUtil.epochMsToJalali(nowMs).format()

        val rawReport = buildString {
            append("📊 گزارش کلی مدیریت ${shopName.trim().ifBlank { "فروشگاه" }} ($jalaliDate)\n\n")
            append("• تعداد کل سفارش‌ها: $totalOrderCount\n")
            append("• سفارش‌های پرداخت‌شده/ارسال‌شده: $paidOrderCount | در انتظار: $pendingOrderCount\n")
            append("• مجموع ارزش کل سفارش‌ها: ${formatToman(totalRevenueToman)}\n")
            append("• درآمد قطعی پرداخت‌شده: ${formatToman(paidRevenueToman)}\n")
            if (products.isNotEmpty()) {
                append("• تنوع محصولات کاتالوگ: ${products.size} مدل (موجودی کم: $lowStockCount)\n")
            }
            if (topSellers.isNotEmpty()) {
                append("\n🏆 پرفروش‌ترین محصولات:\n")
                topSellers.forEachIndexed { idx, (title, qty) ->
                    append("${idx + 1}. $title — $qty عدد\n")
                }
            } else {
                append("\n🏆 هنوز سفارش ثبت‌شده‌ای برای رتبه‌بندی پرفروش‌ها وجود ندارد.\n")
            }
            append("\n🔒 این گزارش فقط شامل آمار تجمیعی است و هیچ اطلاعات شخصی مشتری در گروه نمایش داده نمی‌شود.")
        }.trim()

        return GroupPiiScrubber.scrub(rawReport, knownNames, knownMobiles)
    }

    /**
     * Approves a pending group-conversation learning item (triggered explicitly by the app manager),
     * re-scrubs PII, and persists it into Room [KnowledgeItemEntity] with Jalali date and source.
     */
    suspend fun approvePendingLearning(
        learningId: String,
        editedTitle: String? = null,
        editedContent: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): KnowledgeItemEntity? {
        val pending = groupStore.pendingLearnings.value.firstOrNull { it.id == learningId } ?: return null
        val store = knowledgeBaseStore ?: return null

        val cleanTitle = GroupPiiScrubber.scrub(editedTitle?.trim().takeIf { !it.isNullOrBlank() } ?: pending.scrubbedTitle)
            .take(80)
            .ifBlank { "دانش تأییدشده از گروه" }
        val cleanBody = GroupPiiScrubber.scrub(editedContent?.trim().takeIf { !it.isNullOrBlank() } ?: pending.scrubbedContent)
            .take(1200)
        if (cleanBody.isBlank()) return null

        val jalaliDate = JalaliCalendarUtil.epochMsToJalali(nowMs).format()
        val sourceGroup = pending.groupTitle.ifBlank { pending.groupChatId }
        val annotatedContent = "$cleanBody\n\n📅 تاریخ ثبت: $jalaliDate | منبع: یادگیری تأییدشده از مکالمه گروه «$sourceGroup»"

        val entity = KnowledgeItemEntity(
            id = "kb_grp_learn_${UUID.randomUUID().toString().take(8)}",
            folderId = selectFolderIdForText(cleanTitle + " " + cleanBody),
            title = cleanTitle,
            content = annotatedContent,
            keywords = pending.keywords.ifBlank { extractKeywords(cleanTitle, cleanBody) },
            sourceType = KnowledgeItemEntity.SOURCE_GROUP_LEARNED,
            version = 1,
            enabled = true,
            createdAtEpochMs = nowMs,
            updatedAtEpochMs = nowMs
        )
        store.upsertItem(entity)
        runCatching { onKnowledgeItemUpserted?.invoke(entity) }
        groupStore.markLearningStatus(learningId, PendingGroupLearning.STATUS_APPROVED)
        return entity
    }

    fun rejectPendingLearning(learningId: String) {
        groupStore.markLearningStatus(learningId, PendingGroupLearning.STATUS_REJECTED)
    }

    private suspend fun saveAdminTeachingToKnowledgeBase(
        rawInstruction: String,
        groupConfig: GroupBotConfig,
        nowMs: Long
    ): KnowledgeItemEntity? {
        val store = knowledgeBaseStore ?: return null
        val known = collectKnownPiiLists()
        val scrubbed = GroupPiiScrubber.scrub(rawInstruction, known.first, known.second)
        if (scrubbed.length < 4) return null

        val title = scrubbed.lineSequence().firstOrNull()?.trim()?.take(60).orEmpty()
            .ifBlank { "دستور ادمین گروه" }
        val jalaliDate = JalaliCalendarUtil.epochMsToJalali(nowMs).format()
        val sourceGroup = groupConfig.chatTitle.ifBlank { groupConfig.chatId }
        val contentWithMeta = "$scrubbed\n\n📅 تاریخ ثبت: $jalaliDate | منبع: آموزش ادمین در گروه «$sourceGroup»"

        val item = KnowledgeItemEntity(
            id = "kb_grp_admin_${UUID.randomUUID().toString().take(8)}",
            folderId = selectFolderIdForText(scrubbed),
            title = title,
            content = contentWithMeta,
            keywords = extractKeywords(title, scrubbed),
            sourceType = KnowledgeItemEntity.SOURCE_GROUP_ADMIN_TEACH,
            version = 1,
            enabled = true,
            createdAtEpochMs = nowMs,
            updatedAtEpochMs = nowMs
        )
        store.upsertItem(item)
        runCatching { onKnowledgeItemUpserted?.invoke(item) }
        return item
    }

    private suspend fun capturePendingLearning(
        rawText: String,
        groupConfig: GroupBotConfig,
        nowMs: Long
    ) {
        val known = collectKnownPiiLists()
        val scrubbed = GroupPiiScrubber.scrub(rawText, known.first, known.second)
        if (scrubbed.length < 20) return
        val title = scrubbed.lineSequence().firstOrNull()?.trim()?.take(60).orEmpty()
            .ifBlank { "نکته استخراج‌شده از گروه" }
        groupStore.enqueuePendingLearning(
            PendingGroupLearning(
                groupChatId = groupConfig.chatId,
                groupTitle = groupConfig.chatTitle.ifBlank { groupConfig.chatId },
                scrubbedTitle = title,
                scrubbedContent = scrubbed,
                keywords = extractKeywords(title, scrubbed),
                capturedAtEpochMs = nowMs,
                status = PendingGroupLearning.STATUS_PENDING
            )
        )
    }

    private suspend fun collectKnownPiiLists(): Pair<List<String>, List<String>> {
        val customers = runCatching { customerOrderStore?.getAllCustomersOnce().orEmpty() }
            .getOrDefault(emptyList())
        val names = customers.map { it.fullName.trim() }.filter { it.length >= 3 }.distinct()
        val mobiles = customers.map { it.mobile.trim() }.filter { it.length >= 9 }.distinct()
        return names to mobiles
    }

    private fun buildTeamAssistantHelpReply(
        shopName: String,
        productsCount: Int,
        learningEnabled: Boolean
    ): String = buildString {
        append("🤝 دستیار تیم ${shopName.trim().ifBlank { "فروشگاه" }} آماده است.\n")
        append("• برای آمار کلی فروش بنویسید: «آمار فروش» یا «پرفروش‌ها» (بدون اطلاعات شخصی مشتریان).\n")
        append("• ادمین‌های تعریف‌شده می‌توانند با پیشوند «آموزش: ...» یا «دستور: ...» نکته جدید در پایگاه دانش ثبت کنند.\n")
        append("• تعداد محصولات فعال کاتالوگ: $productsCount\n")
        append("• یادگیری از مکالمه گروه: ${if (learningEnabled) "روشن (نیازمند تأیید مدیر در اپ)" else "خاموش"}")
    }

    private fun selectFolderIdForText(text: String): String {
        val lower = text.lowercase()
        return when {
            listOf("ارسال", "پست", "تیپاکس", "تحویل").any { it in lower } -> KnowledgeFolderEntity.ID_SHIPPING
            listOf("قیمت", "تخفیف", "پرداخت", "درگاه", "کارت").any { it in lower } -> KnowledgeFolderEntity.ID_PAYMENT
            listOf("گارانتی", "ضمانت", "مرجوع", "تعویض").any { it in lower } -> KnowledgeFolderEntity.ID_WARRANTY
            listOf("سایز", "ابعاد", "قالب").any { it in lower } -> KnowledgeFolderEntity.ID_SIZING
            listOf("چرم", "واکس", "مراقبت", "نگهداری").any { it in lower } -> KnowledgeFolderEntity.ID_CARE
            listOf("کیف", "کفش", "کمربند", "محصول").any { it in lower } -> KnowledgeFolderEntity.ID_PRODUCTS
            else -> KnowledgeFolderEntity.ID_POLICIES
        }
    }

    private fun extractKeywords(title: String, body: String): String {
        val stopWords = setOf("این", "برای", "است", "هست", "باید", "شود", "های", "شده", "دارد", "فقط", "خیلی", "توی")
        return "$title $body"
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .split(Regex("\\s+"))
            .map { it.trim() }
            .filter { it.length >= 3 && it.lowercase() !in stopWords }
            .distinct()
            .take(8)
            .joinToString("، ")
    }

    companion object {
        private val STATS_KEYWORDS = listOf(
            "آمار", "امار", "گزارش فروش", "گزارش مالی", "درآمد", "درامد",
            "فروش کل", "فروش امروز", "فروش ماه", "پرفروش", "پر فروش",
            "تعداد سفارش", "سفارش ها", "سفارش‌ها", "/stats", "/report"
        )

        private val TEACH_PREFIXES = listOf(
            "آموزش:", "آموزش :", "اموزش:", "اموزش :",
            "یاد بگیر:", "یاد بگیر :", "یادبگیر:", "یادبگیر :",
            "دستور:", "دستور :", "قانون:", "قانون :",
            "/teach ", "/learn "
        )

        fun isBotAddressed(incoming: IncomingBaleMessage, settings: BotSettings): Boolean {
            if (incoming.isReplyToBot) return true
            val cleanBotUser = settings.botUsername.trim().removePrefix("@").lowercase()
            if (cleanBotUser.isNotBlank()) {
                val mentionedInEntities = incoming.mentions.any {
                    it.trim().removePrefix("@").equals(cleanBotUser, ignoreCase = true)
                }
                if (mentionedInEntities) return true
                if (incoming.text.lowercase().contains("@$cleanBotUser")) return true
            }
            val lower = incoming.text.lowercase()
            val namesToMatch = buildList {
                if (settings.botDisplayName.trim().length >= 2) add(settings.botDisplayName.trim().lowercase())
                if (settings.shopName.trim().length >= 3) add(settings.shopName.trim().lowercase())
                add("بازویار")
                add("چرم یار")
                add("چرم‌یار")
                add("دستیار تیم")
                add("دستیار")
            }
            if (namesToMatch.any { it in lower }) return true
            if (TEACH_PREFIXES.any { lower.startsWith(it.trim()) }) return true
            if (lower.startsWith("/stats") || lower.startsWith("/report") || lower.startsWith("/teach") || lower.startsWith("/learn")) {
                return true
            }
            return false
        }

        fun isSalesStatsQuery(rawText: String): Boolean {
            val lower = rawText.trim().lowercase()
            if (lower.isBlank()) return false
            return STATS_KEYWORDS.any { it in lower }
        }

        fun extractAdminTeachInstruction(rawText: String, settings: BotSettings): String? {
            var cleaned = rawText.trim()
            if (cleaned.isBlank()) return null
            val botUser = settings.botUsername.trim().removePrefix("@")
            if (botUser.isNotBlank()) {
                cleaned = cleaned.replace(Regex("@${Regex.escape(botUser)}\\b", RegexOption.IGNORE_CASE), "").trim()
            }
            val lower = cleaned.lowercase()
            for (prefix in TEACH_PREFIXES) {
                if (lower.startsWith(prefix)) {
                    val body = cleaned.substring(prefix.length).trim()
                    if (body.isNotBlank()) return body
                }
            }
            return null
        }

        fun isLearnableConversationText(rawText: String): Boolean {
            val trimmed = rawText.trim()
            if (trimmed.length < 25) return false
            if (trimmed.startsWith("/")) return false
            if (isSalesStatsQuery(trimmed)) return false
            val informativeHints = listOf(
                "ارسال", "پست", "تیپاکس", "قیمت", "تخفیف", "چرم", "گارانتی",
                "ضمانت", "سایز", "موجودی", "رنگ", "سفارش", "تعویض", "مرجوع",
                "پاسخ", "قانون", "نکته", "مراقبت", "واکس", "بسته‌بندی", "بسته بندی",
                "تحویل", "ساعت کاری", "پشتیبانی"
            )
            val lower = trimmed.lowercase()
            return informativeHints.any { it in lower }
        }
    }
}
