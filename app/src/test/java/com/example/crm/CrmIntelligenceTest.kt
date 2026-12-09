package com.example.crm

import com.example.data.model.CrmCustomerThread
import com.example.data.model.CrmLeadStage
import com.example.data.model.CrmTopic
import com.example.data.model.IncomingBaleMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CrmIntelligenceTest {

    private fun incomingMsg(
        text: String,
        chatId: String = "1001",
        photoFileId: String? = null,
        voiceFileId: String? = null
    ) = IncomingBaleMessage(
        updateId = 1L,
        messageId = 1L,
        chatId = chatId,
        senderName = "مشتری نمونه",
        senderUsername = "cust",
        text = text,
        dateEpochSeconds = 1700000000L,
        photoFileId = photoFileId,
        voiceFileId = voiceFileId
    )

    // --- 1. Iranian Mobile Extraction Edge Cases ---
    @Test
    fun extractIranianMobiles_supportsLatinPersianArabicAndPlus98Formats() {
        val text = """
            شماره من ۰۹۱۲-۳۴۵-۶۷۸۹ هست، شماره دوم +98 935 111 2233
            واتساپ هم 00989101234567 و عربی ٠٩١٩٨٧٦٥٤٣٢
            شماره تکراری 09123456789
            شماره نامعتبر 08123456789 و کوتاه 091234
        """.trimIndent()

        val phones = CrmIntelligence.extractIranianMobiles(text)
        assertEquals(
            listOf("09123456789", "09351112233", "09101234567", "09198765432"),
            phones
        )
    }

    // --- 2. Shoe Size (35..47) Extraction & False Positive Guards ---
    @Test
    fun extractShoeSizes_extracts35To47AndRejectsBoundariesPhonesPricesAndCurrency() {
        val text = "سایز ۳۵ و سایز 42 و سایز ۴۷ میخواستم. " +
            "نه 34 نه 48! موبایل 09124201234، قیمت 4200000، " +
            "تخفیف 40 درصد یا 45 هزار تومان و ارسال در 36 ساعت."

        val sizes = CrmIntelligence.extractShoeSizes(text)
        assertEquals(listOf("35", "42", "47"), sizes)
    }

    @Test
    fun extractShoeSizes_handlesArabicDigitsAndDeduplicates() {
        val text = "کفش سایز ٤١ و سایز 41 دارید؟"
        assertEquals(listOf("41"), CrmIntelligence.extractShoeSizes(text))
    }

    // --- 3. Colors, Products, Payment Methods & Deduplicated AI Notes ---
    @Test
    fun extractColorsProductsAndPaymentMethods_mapsPersianVariantsCanonically() {
        val text = "سلام کفش آکسفورد رنگ شکلاتی و عسلی دارید؟ با اسنپ‌پی یا کارت به کارت میشه پرداخت کرد؟"
        assertEquals(listOf("عسلی", "قهوه‌ای"), CrmIntelligence.extractColors(text))
        assertTrue(CrmIntelligence.extractProducts(text).contains("کفش مجلسی"))
        assertEquals(listOf("اسنپ‌پی", "کارت‌به‌کارت"), CrmIntelligence.extractPaymentMethods(text))
    }

    @Test
    fun mergeDeduplicatedAiNotes_ignoresWhitespacePunctuationAndDuplicateVariants() {
        val existing = listOf("مشتری آماده خرید کفش سایز ۴۲ است.")
        val merged1 = CrmIntelligence.mergeDeduplicatedAiNotes(existing, "  مشتری آماده خرید کفش سایز 42 است! ")
        assertEquals(1, merged1.size)

        val merged2 = CrmIntelligence.mergeDeduplicatedAiNotes(merged1, "پرداخت با اسنپ‌پی را ترجیح می‌دهد")
        assertEquals(2, merged2.size)
    }

    // --- 4. Lead Score Formula (5..100) Edge Cases ---
    @Test
    fun calculateLeadScore_emptyIncoming_returnsExactMinimumFive() {
        val breakdown = CrmIntelligence.calculateLeadScore(
            incomingMessages = emptyList(),
            outgoingCount = 0,
            profile = ExtractedCustomerProfile(),
            isStarred = false
        )
        assertEquals(5, breakdown.totalScore)
        assertEquals(-5, breakdown.coldPenalty)
        assertEquals(CrmLeadStage.NEW_INQUIRY, CrmIntelligence.stageForScore(breakdown.totalScore, 0))
    }

    @Test
    fun calculateLeadScore_singleGenericInquiry_matchesDocumentedFormula() {
        val msgs = listOf(incomingMsg("سلام وقت بخیر"))
        val profile = CrmIntelligence.extractProfile(msgs)
        val breakdown = CrmIntelligence.calculateLeadScore(
            incomingMessages = msgs,
            outgoingCount = 0,
            profile = profile,
            isStarred = false
        )
        // Base (10) + 1 incoming (4) = 14
        assertEquals(14, breakdown.totalScore)
        assertEquals(4, breakdown.engagementBonus)
        assertEquals(0, breakdown.phoneBonus)
    }

    @Test
    fun calculateLeadScore_maximalHotVipLead_strictlyClampedTo100() {
        val msgs = listOf(
            incomingMsg("سلام میخوام سفارش کفش آکسفورد عسلی سایز ۴۲ ثبت کنم", photoFileId = "ph_1"),
            incomingMsg("شماره من ۰۹۱۲۳۴۵۶۷۸۹ هست", voiceFileId = "vc_1"),
            incomingMsg("با اسنپ‌پی پرداخت میکنم لطفاً فاکتور بفرستید"),
            incomingMsg("آدرس تهران است"),
            incomingMsg("کی ارسال میشه؟")
        )
        val profile = CrmIntelligence.extractProfile(msgs)
        val breakdown = CrmIntelligence.calculateLeadScore(
            incomingMessages = msgs,
            outgoingCount = 3,
            profile = profile,
            isStarred = true
        )
        // Raw: 10 + 25 + 15 + 20 + 15 + 15 + 5 + 10 = 115 -> strictly clamped to 100
        assertEquals(100, breakdown.totalScore)
        assertEquals(25, breakdown.engagementBonus)
        assertEquals(15, breakdown.phoneBonus)
        assertEquals(20, breakdown.buyingIntentBonus)
        assertEquals(15, breakdown.paymentBonus)
        assertEquals(15, breakdown.productSpecBonus)
        assertEquals(5, breakdown.mediaBonus)
        assertEquals(10, breakdown.starBonus)
        assertEquals(CrmLeadStage.HOT_LEAD, CrmIntelligence.stageForScore(breakdown.totalScore, msgs.size))
    }

    private fun sampleThread(
        chatId: String,
        displayName: String,
        leadScore: Int,
        leadStage: CrmLeadStage,
        isUnread: Boolean,
        isStarred: Boolean,
        primaryTopic: CrmTopic,
        extractedProfile: ExtractedCustomerProfile = ExtractedCustomerProfile(),
        photoCount: Int = 0,
        voiceCount: Int = 0
    ) = CrmCustomerThread(
        chatId = chatId,
        displayName = displayName,
        username = "",
        totalMessageCount = 1,
        incomingCount = 1,
        outgoingCount = 0,
        photoCount = photoCount,
        voiceCount = voiceCount,
        autoRepliedCount = 0,
        lastMessageText = "سلام",
        lastMessageEpoch = 1700000000L,
        primaryTopic = primaryTopic,
        leadStage = leadStage,
        extractedInsights = emptyList(),
        messages = emptyList(),
        leadScore = leadScore,
        isStarred = isStarred,
        isUnread = isUnread,
        unreadCount = if (isUnread) 1 else 0,
        extractedProfile = extractedProfile
    )

    // --- 5. Six CRM Inbox Folders ---
    @Test
    fun filterByFolder_partitionsAllSixFoldersAccurately() {
        val unreadHot = sampleThread(
            chatId = "1",
            displayName = "علی",
            leadScore = 85,
            leadStage = CrmLeadStage.HOT_LEAD,
            isUnread = true,
            isStarred = true,
            primaryTopic = CrmTopic.PAYMENT,
            extractedProfile = ExtractedCustomerProfile(paymentMethods = listOf("اسنپ‌پی")),
            voiceCount = 1
        )
        val readCold = sampleThread(
            chatId = "2",
            displayName = "سارا",
            leadScore = 18,
            leadStage = CrmLeadStage.NEW_INQUIRY,
            isUnread = false,
            isStarred = false,
            primaryTopic = CrmTopic.GENERAL
        )
        val photoThread = sampleThread(
            chatId = "3",
            displayName = "رضا",
            leadScore = 40,
            leadStage = CrmLeadStage.INTERESTED,
            isUnread = false,
            isStarred = false,
            primaryTopic = CrmTopic.PRICING,
            photoCount = 2
        )
        val all = listOf(unreadHot, readCold, photoThread)

        assertEquals(6, CrmFolder.entries.size)
        assertEquals(3, CrmIntelligence.filterByFolder(all, CrmFolder.ALL).size)
        assertEquals(listOf("1"), CrmIntelligence.filterByFolder(all, CrmFolder.UNREAD).map { it.chatId })
        assertEquals(listOf("1"), CrmIntelligence.filterByFolder(all, CrmFolder.STARRED).map { it.chatId })
        assertEquals(listOf("1"), CrmIntelligence.filterByFolder(all, CrmFolder.HOT_LEADS).map { it.chatId })
        assertEquals(listOf("1"), CrmIntelligence.filterByFolder(all, CrmFolder.PAYMENT_ORDERS).map { it.chatId })
        assertEquals(listOf("1", "3"), CrmIntelligence.filterByFolder(all, CrmFolder.MEDIA_VOICE).map { it.chatId })
    }

    // --- 6. Extended Data Extraction Edge Cases ---
    @Test
    fun extractIranianMobiles_handles98PrefixSeparatorsAndRejectsLandlinesOrOverlongDigits() {
        val text = """
            موبایل با 98 بدون بعلاوه: 989123456789
            با خط تیره و نقطه: +98-913-222-3344 و ۰۹۱۴.۵۵۵.۶۶۷۷
            تلفن ثابت تهران نباید استخراج شود: 02188776655
            شماره ۱۲ رقمی نامعتبر: 091234567890
            کد رهگیری طولانی: 98765432109876
        """.trimIndent()

        assertEquals(
            listOf("09123456789", "09132223344", "09145556677"),
            CrmIntelligence.extractIranianMobiles(text)
        )
    }

    @Test
    fun extractShoeSizes_rejectsDecimalsDurationsAndCardNumbers() {
        val text = "شماره کارت 6037991842351234، ابعاد 42.5 سانت یا 39,5، " +
            "زمان تحویل 38 روز یا 45 دقیقه، ولی سایز پای من ۳۶ و ۴۶ هست."
        assertEquals(listOf("36", "46"), CrmIntelligence.extractShoeSizes(text))
    }

    @Test
    fun extractProducts_matchesCatalogTitlesAndGenericFallbacks() {
        val catalogTitles = listOf("کیف اداری دیپلمات چرم گاوی", "کفش چرم تبریز مدل آراد")
        val matched = CrmIntelligence.extractProducts(
            rawText = "سلام قیمت کیف اداری دیپلمات چرم گاوی چنده؟",
            catalogTitles = catalogTitles
        )
        assertTrue(matched.contains("کیف اداری دیپلمات چرم گاوی"))
        assertTrue(matched.contains("کیف اداری و لپ‌تاپ"))

        assertEquals(listOf("کفش چرم"), CrmIntelligence.extractProducts("یه جفت کفش خوب میخوام"))
        assertEquals(listOf("کیف چرم"), CrmIntelligence.extractProducts("یک کیف زیبا دارید؟"))
    }

    @Test
    fun extractPaymentMethods_coversAllPersianAndEnglishGatewayAliases() {
        val text = "با snapppay یا ترب‌پی یا digipay یا کیف پول بله یا درگاه آنلاین یا قسطی میشه خرید؟"
        val methods = CrmIntelligence.extractPaymentMethods(text)
        assertEquals(
            listOf("اسنپ‌پی", "ترب‌پی", "دیجی‌پی", "کیف پول بله", "درگاه آنلاین", "پرداخت اقساطی"),
            methods
        )
    }

    @Test
    fun mergeDeduplicatedAiNotes_ignoresBlanksArabicVariantsAndPreservesOrder() {
        val initial = listOf("كيف چرم عسلي پسنديد")
        val afterBlank = CrmIntelligence.mergeDeduplicatedAiNotes(initial, "   ")
        assertEquals(1, afterBlank.size)

        val afterArabicVariant = CrmIntelligence.mergeDeduplicatedAiNotes(afterBlank, "کیف چرم عسلی پسندید!")
        assertEquals(1, afterArabicVariant.size)
        assertEquals("كيف چرم عسلي پسنديد", afterArabicVariant.first())
    }

    @Test
    fun extractProfile_aggregatesAcrossMultipleMessagesAndStageBoundariesWork() {
        val msgs = listOf(
            incomingMsg("سلام دنبال کمربند مشکی هستم"),
            incomingMsg("سایز کفش هم ۴۳ میخوام، با دیجی‌پی"),
            incomingMsg("شماره‌ام ۰۹۳۵۷۷۷۸۸۹۹")
        )
        val profile = CrmIntelligence.extractProfile(msgs)
        assertEquals(listOf("09357778899"), profile.phones)
        assertEquals(listOf("43"), profile.sizes)
        assertEquals(listOf("مشکی"), profile.colors)
        assertEquals(listOf("کمربند چرم"), profile.products)
        assertEquals(listOf("دیجی‌پی"), profile.paymentMethods)

        assertEquals(CrmLeadStage.NEW_INQUIRY, CrmIntelligence.stageForScore(24, 1))
        assertEquals(CrmLeadStage.INTERESTED, CrmIntelligence.stageForScore(25, 1))
        assertEquals(CrmLeadStage.REPEAT_VIP, CrmIntelligence.stageForScore(50, 2))
        assertEquals(CrmLeadStage.REPEAT_VIP, CrmIntelligence.stageForScore(30, 5))
        assertEquals(CrmLeadStage.HOT_LEAD, CrmIntelligence.stageForScore(70, 1))
    }
}
