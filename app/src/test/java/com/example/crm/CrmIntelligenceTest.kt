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
}
