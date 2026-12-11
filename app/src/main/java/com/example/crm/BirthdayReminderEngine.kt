package com.example.crm

import android.util.Log
import com.example.BuildConfig
import com.example.ai.AiRequestConfig
import com.example.ai.LeatherAiRepository
import com.example.data.local.CrmStore
import com.example.data.local.CustomerOrderStore
import com.example.data.local.FinanceCrmFollowUpStore
import com.example.data.model.BotSettings
import com.example.data.model.LeatherProduct
import com.example.data.remote.BaleBotService
import com.example.util.SecretMasker

private const val TAG = "BirthdayReminderEngine"

data class BirthdayRunSummary(
    val scannedCustomers: Int = 0,
    val sentGreetings: Int = 0,
    val skippedNoPermission: Int = 0
)

/**
 * Stage 8 Jalali Birthday Reminder Engine.
 * A configurable number of days before a customer's Jalali birthday, and ONLY when:
 * 1. Settings toggle `birthdayReminderEnabled == true`, AND
 * 2. Customer has granted permission (`CrmCustomerMetaEntity.birthdayOptIn == true`), AND
 * 3. They haven't already been congratulated in that target Jalali year,
 * sends a warm birthday greeting & gift suggestion via [BaleBotService.sendMessage] (`bypassDedupe = false` -> `OutboundGuard`).
 */
class BirthdayReminderEngine(
    private val customerOrderStore: CustomerOrderStore,
    private val financeCrmStore: FinanceCrmFollowUpStore,
    private val baleService: BaleBotService,
    private val aiRepository: LeatherAiRepository,
    private val crmStore: CrmStore? = null,
    private val customGreetingGenerator: (suspend (BirthdayGreetingRequest) -> String?)? = null
) {
    data class BirthdayGreetingRequest(
        val shopName: String,
        val customerName: String,
        val daysUntilBirthday: Int,
        val leatherPreference: String,
        val catalogProducts: List<LeatherProduct>,
        val settings: BotSettings
    )

    suspend fun processUpcomingBirthdays(
        settings: BotSettings,
        catalogProducts: List<LeatherProduct>,
        nowEpochMs: Long = System.currentTimeMillis()
    ): BirthdayRunSummary {
        val config = settings.followUpSettings()
        if (!config.birthdayReminderEnabled || settings.botToken.isBlank()) {
            return BirthdayRunSummary()
        }

        val daysWindow = config.effectiveBirthdayDaysBefore()
        val customers = customerOrderStore.getAllCustomersOnce()
        var sent = 0
        var skippedNoPerm = 0

        for (customer in customers) {
            if (customer.birthDateJalali.isBlank()) continue
            val proximity = JalaliCalendarUtil.daysUntilNextJalaliBirthday(
                birthDateJalali = customer.birthDateJalali,
                nowEpochMs = nowEpochMs
            ) ?: continue

            val (daysUntil, targetJalaliYear) = proximity
            if (daysUntil !in 0..daysWindow) continue

            val meta = financeCrmStore.getCrmMeta(customer.chatId)
            if (!meta.birthdayOptIn) {
                skippedNoPerm++
                continue
            }
            if (meta.lastBirthdayWishJalaliYear == targetJalaliYear) {
                continue
            }

            val req = BirthdayGreetingRequest(
                shopName = settings.shopName.ifBlank { "امپراطور چرم" },
                customerName = customer.fullName,
                daysUntilBirthday = daysUntil,
                leatherPreference = customer.leatherPreference,
                catalogProducts = catalogProducts,
                settings = settings
            )

            val aiGreeting = runCatching {
                customGreetingGenerator?.invoke(req) ?: aiRepository.generateBirthdayGreeting(
                    shopName = req.shopName,
                    customerName = req.customerName,
                    daysUntilBirthday = req.daysUntilBirthday,
                    leatherPreference = req.leatherPreference,
                    catalogProducts = req.catalogProducts,
                    primaryModelName = settings.aiPrimaryModel,
                    customApiKey = settings.geminiApiKey,
                    aiConfig = AiRequestConfig.fromSettings(settings)
                )
            }.onFailure { err ->
                if (BuildConfig.DEBUG) {
                    Log.w(TAG, "AI birthday greeting failed, using warm fallback: ${SecretMasker.safeMessage(err)}")
                }
            }.getOrNull()

            val finalGreeting = buildSafeGreeting(
                candidate = aiGreeting,
                customerName = customer.fullName,
                daysUntil = daysUntil,
                shopName = req.shopName,
                inStockGift = catalogProducts.firstOrNull { it.stockCount > 0 }
            )

            // CRITICAL: bypassDedupe = false routes birthday greetings through OutboundGuard
            val sendRes = baleService.sendMessage(
                token = settings.botToken,
                chatId = customer.chatId,
                text = finalGreeting,
                bypassDedupe = false
            )
            if (sendRes.isSuccess) {
                sent++
                financeCrmStore.markBirthdayWished(customer.chatId, targetJalaliYear)
                runCatching {
                    crmStore?.appendOutgoing(
                        chatId = customer.chatId,
                        customerName = customer.fullName.ifBlank { "مشتری بله" },
                        customerUsername = customer.baleUsername,
                        text = finalGreeting,
                        replySource = "BIRTHDAY_AUTO"
                    )
                }
            }
        }

        return BirthdayRunSummary(
            scannedCustomers = customers.size,
            sentGreetings = sent,
            skippedNoPermission = skippedNoPerm
        )
    }

    private fun buildSafeGreeting(
        candidate: String?,
        customerName: String,
        daysUntil: Int,
        shopName: String,
        inStockGift: LeatherProduct?
    ): String {
        val clean = candidate?.trim().orEmpty()
        if (clean.length >= 20 && !FollowUpClaimGuard.containsFabricatedClaim(clean)) {
            return clean
        }
        val namePart = if (customerName.isNotBlank()) "$customerName عزیز" else "همراه گرامی"
        val timing = when (daysUntil) {
            0 -> "امروز زادروزتون رو"
            1 -> "پیشاپیش فردا، زادروزتون رو"
            else -> "پیشاپیش فرارسیدن زادروزتون رو"
        }
        val giftIdea = if (inStockGift != null) {
            "اگر برای هدیه تولد به دنبال یک یادگاری ماندگار از چرم طبیعی هستید، «${inStockGift.title}» الان در کاتالوگ موجوده و با بسته‌بندی هدیه آماده ارساله."
        } else {
            "اگر برای هدیه تولد به دنبال کیف یا اکسسوری چرم طبیعی هستید، خوشحال می‌شیم با کمال میل راهنمایی‌تون کنیم."
        }
        return "🎂 سلام $namePart!\n$timing از صمیم قلب از طرف خانواده $shopName تبریک می‌گیم و براتون سالی پر از سلامتی و خوشی آرزو داریم.\n$giftIdea"
    }
}
