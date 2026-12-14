package com.example.stage10

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiRequestConfig
import com.example.ai.GapGptClient
import com.example.ai.LeatherAiRepository
import com.example.ai.TtsCatalog
import com.example.ai.TtsProvider
import com.example.crm.FollowUpEngine
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.ChatOrderStateStore
import com.example.data.local.ChatVoicePreferenceStore
import com.example.data.local.CrmStore
import com.example.data.local.CustomerNeedProfileStore
import com.example.data.local.CustomerOrderStore
import com.example.data.local.FinanceCrmFollowUpStore
import com.example.data.local.KnowledgeBaseStore
import com.example.data.local.SecretCredentials
import com.example.data.local.SecretStore
import com.example.data.local.VoiceAudioHelper
import com.example.data.local.database.CharmYarDatabase
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.local.database.entities.FollowUpScheduleEntity
import com.example.data.model.AiProvider
import com.example.data.model.BaleCallbackQuery
import com.example.data.model.BotSettings
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.LeatherProduct
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleInlineKeyboards
import com.example.data.remote.OutboundGuard
import com.example.data.repository.OfflineFirstShopRepository
import com.example.service.BaleAutoResponderEngine
import com.example.ui.screens.settings.clearedSecretsCopyForPartialSave
import com.example.util.PiiEncryptor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

/**
 * Stage 10 Final Verification Suite:
 * 1) Full 8-step E2E Sales Funnel:
 *    سلام -> نیازسنجی -> پیشنهاد -> انتخاب -> اطلاعات سفارش -> تأیید -> پرداخت -> ثبت در بخش مالی
 *    Verifies ZERO duplicate texts, ZERO duplicate voice notes, 100% fixed TTS speaker voice,
 *    readable EC-XXXX customer code, and Room financial_events persistence.
 * 2) Official Bale Bot API InlineKeyboardButton verification (no undocumented inline style key, clean emoji CTA layout).
 * 3) Partial per-card Settings save preserves all unrelated encrypted secrets.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EndToEndSalesFunnelStage10Test {

    private lateinit var context: Context
    private lateinit var db: CharmYarDatabase
    private lateinit var shopRepo: OfflineFirstShopRepository
    private lateinit var crmStore: CrmStore
    private lateinit var voicePrefStore: ChatVoicePreferenceStore
    private lateinit var orderStateStore: ChatOrderStateStore
    private lateinit var needProfileStore: CustomerNeedProfileStore
    private lateinit var customerOrderStore: CustomerOrderStore
    private lateinit var financeCrmStore: FinanceCrmFollowUpStore
    private lateinit var knowledgeBaseStore: KnowledgeBaseStore
    private lateinit var voiceAudioHelper: VoiceAudioHelper

    private val validBotToken = "123456789:AABBCCDDEEFFGGHHIIJJKKLLMMNNOOPPQQR"

    private val catalogProducts = listOf(
        LeatherProduct(
            id = "prod_office_honey",
            title = "کیف اداری چرم گاوی امپراطور",
            category = "BAGS_MEN",
            leatherType = "COWHIDE",
            priceToman = 6_450_000L,
            stockCount = 5L,
            sizes = "40x30",
            colors = "عسلی، مشکی",
            description = "چرم گاوی تمام‌رخ دست‌دوز تبریز با یراق برنجی و بند دوشی"
        ),
        LeatherProduct(
            id = "prod_office_black",
            title = "کیف دستی رسمی چرم گاوی کلاسیک",
            category = "BAGS_MEN",
            leatherType = "COWHIDE",
            priceToman = 5_900_000L,
            stockCount = 3L,
            sizes = "38x28",
            colors = "مشکی، عسلی",
            description = "مناسب جلسه اداری و حمل لپ‌تاپ ۱۴ اینچ"
        ),
        LeatherProduct(
            id = "prod_wallet_comp",
            title = "کیف پول کتی چرم طبیعی عسلی",
            category = "WALLETS",
            leatherType = "COWHIDE",
            priceToman = 1_250_000L,
            stockCount = 8L,
            sizes = "استاندارد",
            colors = "عسلی",
            description = "ست عالی کنار کیف اداری عسلی"
        )
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        shopRepo = OfflineFirstShopRepository(context, db, cloudRepositoryProvider = { null })
        crmStore = CrmStore(context, db.botMessageDao())
        voicePrefStore = ChatVoicePreferenceStore(db.chatPreferenceDao())
        orderStateStore = ChatOrderStateStore(db.chatOrderStateDao())
        needProfileStore = CustomerNeedProfileStore(db.customerNeedProfileDao())
        customerOrderStore = CustomerOrderStore(db.customerDao(), db.orderDao(), PiiEncryptor.forJvmTest())
        financeCrmStore = FinanceCrmFollowUpStore(
            financialEventDao = db.financialEventDao(),
            crmMetaDao = db.crmCustomerMetaDao(),
            followUpDao = db.followUpScheduleDao()
        )
        knowledgeBaseStore = KnowledgeBaseStore(db.knowledgeFolderDao(), db.knowledgeItemDao())
        voiceAudioHelper = VoiceAudioHelper(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun full8StepSalesFunnel_zeroDuplicates_fixedVoiceSpeaker_andFinancialLedgerRecorded() = runBlocking {
        val sentTextPayloads = mutableListOf<String>()
        val sentVoicePayloads = mutableListOf<Int>()
        val capturedTtsVoices = mutableListOf<String>()
        val msgIdCounter = AtomicInteger(2000)

        // Mock Bale API server capturing every sendMessage / sendVoice / answerCallbackQuery
        val mockBaleHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val buf = okio.Buffer()
                req.body?.writeTo(buf)
                val bodyStr = buf.readUtf8()

                when {
                    path.endsWith("/sendMessage") -> {
                        val txt = runCatching { JSONObject(bodyStr).optString("text", "") }.getOrDefault(bodyStr)
                        sentTextPayloads.add(txt)
                    }
                    path.endsWith("/sendVoice") || path.endsWith("/sendAudio") -> {
                        sentVoicePayloads.add(bodyStr.length)
                    }
                }
                val id = msgIdCounter.incrementAndGet()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"ok":true,"result":{"message_id":$id}}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        // Mock AI & TTS server (OpenAI-compatible /audio/speech + /chat/completions)
        // Verifies EVERY TTS request uses the exact configured speaker voice ("coral")!
        val fakeOggBytes = ByteArray(512) { idx ->
            when (idx) {
                0 -> 'O'.code.toByte()
                1 -> 'g'.code.toByte()
                2 -> 'g'.code.toByte()
                3 -> 'S'.code.toByte()
                else -> (idx % 120).toByte()
            }
        }
        val mockAiHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val buf = okio.Buffer()
                req.body?.writeTo(buf)
                val reqStr = buf.readUtf8()

                if (path.endsWith("/audio/speech")) {
                    val voiceName = runCatching { JSONObject(reqStr).optString("voice", "") }.getOrDefault("")
                    capturedTtsVoices.add(voiceName)
                    return@addInterceptor Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "audio/ogg")
                        .body(fakeOggBytes.toResponseBody("audio/ogg".toMediaType()))
                        .build()
                }

                // Context-aware Chat completions mock returning valid structured sales JSON
                val (replyText, voiceSummary, intentName) = when {
                    reqStr.contains("بله تاییده") -> Triple(
                        "سفارش کیف اداری چرم گاوی امپراطور شما با موفقیت تأیید شد. لطفاً روش پرداخت خود را از دکمه‌های زیر انتخاب کنید.",
                        "سفارشتون تأیید شد، لطفاً روش پرداخت رو انتخاب کنید.",
                        "ORDER_AND_SHIPPING"
                    )
                    reqStr.contains("ولیعصر") || reqStr.contains("09123456789") -> Triple(
                        "اطلاعات ارسال شما (سارا احمدی، تهران خیابان ولیعصر، کد پستی ۱۴۱۵۵۱۲۳۴۵) دریافت شد. آیا اطلاعات سفارش برای ثبت نهایی مورد تأیید است؟",
                        "اطلاعات ارسالتون دریافت شد، آیا سفارش رو تأیید می‌کنید؟",
                        "ORDER_AND_SHIPPING"
                    )
                    else -> Triple(
                        "خوش آمدید به فروشگاه بازویار! برای انتخاب بهترین مدل چرم طبیعی کنار شما هستم.",
                        "خوش آمدید به بازویار، برای انتخاب بهترین چرم طبیعی کنارتون هستم.",
                        "GREETING"
                    )
                }
                val salesJson = JSONObject()
                    .put("replyText", replyText)
                    .put("voiceSummary", voiceSummary)
                    .put("intent", intentName)
                    .put("matchedProductId", "prod_office_honey")
                    .put("extractedInsight", "مشتری علاقه‌مند به کیف اداری چرم طبیعی")
                    .toString()
                val openAiResponse = JSONObject()
                    .put(
                        "choices",
                        org.json.JSONArray().put(
                            JSONObject().put(
                                "message",
                                JSONObject().put("content", salesJson)
                            )
                        )
                    )
                    .toString()

                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(openAiResponse.toResponseBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            }
            .build()

        val baleService = BaleBotService(
            baseUrl = "https://tapi.bale.ai",
            retryBackoffBaseMs = 1L,
            client = mockBaleHttp,
            outboundGuard = OutboundGuard()
        )
        val gapClient = GapGptClient(httpClient = mockAiHttp, enforcePublicHttpsHost = false)
        val aiRepository = LeatherAiRepository(httpClient = mockAiHttp, gapGptClient = gapClient)
        val followUpEngine = FollowUpEngine(
            store = financeCrmStore,
            baleService = baleService,
            aiRepository = aiRepository,
            crmStore = crmStore,
            needProfileStore = needProfileStore,
            appContext = null
        )

        val engine = BaleAutoResponderEngine(
            baleService = baleService,
            aiRepository = aiRepository,
            shopRepositoryProvider = { shopRepo },
            crmStore = crmStore,
            voiceAudioHelper = voiceAudioHelper,
            appContext = null,
            chatVoicePreferenceStore = voicePrefStore,
            chatOrderStateStore = orderStateStore,
            customerNeedProfileStore = needProfileStore,
            customerOrderStore = customerOrderStore,
            financeCrmFollowUpStore = financeCrmStore,
            followUpEngine = followUpEngine,
            knowledgeBaseStore = knowledgeBaseStore
        )

        val settings = BotSettings(
            botToken = validBotToken,
            shopName = "بازویار چرم",
            aiAutoAssistEnabled = true,
            autoVoiceReplyEnabled = true,
            inlineButtonsEnabled = true,
            autoSendPaymentInfoEnabled = true,
            needsDiscoveryEnabled = true,
            needsDiscoveryMaxQuestions = 2,
            cardNumber = "6037997123456789",
            cardOwnerName = "مهدی رضایی",
            cardToCardEnabled = true,
            aiProvider = AiProvider.GAPGPT.name,
            gapGptApiKey = "sk-test-e2e-key",
            gapGptBaseUrl = "https://mock-ai.test/v1",
            gapGptModel = "gpt-4o-mini",
            ttsProvider = TtsProvider.OPENAI_COMPATIBLE.name,
            ttsModel = "gpt-4o-mini-tts",
            ttsVoiceName = "coral",
            ttsAllowFallback = false
        )

        val chatId = "chat_e2e_1001"
        val senderName = "سارا احمدی"
        val senderUser = "sara_leather"
        var updateSeq = 100L
        var epochSeq = 1_750_000_000L

        suspend fun customerSends(text: String) {
            val prevVoiceCount = sentVoicePayloads.size
            val prevTextCount = sentTextPayloads.size
            val msg = IncomingBaleMessage(
                updateId = ++updateSeq,
                messageId = updateSeq,
                chatId = chatId,
                senderName = senderName,
                senderUsername = senderUser,
                text = text,
                dateEpochSeconds = epochSeq
            )
            epochSeq += 20L
            crmStore.upsertMessages(listOf(msg))
            val outcome = engine.handleIncomingMessage(
                incoming = msg,
                settings = settings,
                rules = emptyList(),
                products = catalogProducts,
                trainingItems = emptyList(),
                autoRespondEnabled = true,
                paymentLinks = emptyList()
            )
            assertTrue("Bot must send a reply for '$text'", outcome.textSent || outcome.repliedByAi || outcome.repliedByRule)
            val newVoices = sentVoicePayloads.size - prevVoiceCount
            val newTexts = sentTextPayloads.size - prevTextCount
            assertTrue("At most 1 voice note per turn for '$text' (got $newVoices)", newVoices <= 1)
            assertTrue("At least 1 text sent for '$text'", newTexts >= 1)
        }

        // STEP 1: سلام
        customerSends("سلام وقت بخیر")

        // STEP 2: نیازسنجی (محصول، کاربرد، رنگ و بودجه) -> STEP 3: پیشنهاد واقعی کاتالوگ
        customerSends("کیف اداری چرم طبیعی برای خودم می‌خوام، رنگ عسلی برای محل کار")
        if (sentTextPayloads.none { it.contains("کیف اداری چرم گاوی امپراطور") }) {
            customerSends("بودجه‌ام حدود ۴ تا ۵ میلیون تومانه")
        }

        val recommendationSent = sentTextPayloads.any { it.contains("کیف اداری چرم گاوی امپراطور") }
        assertTrue(
            "Recommended real catalog product must appear in bot replies. Actual replies: $sentTextPayloads",
            recommendationSent
        )

        // STEP 4: انتخاب محصول با دکمه شیشه‌ای ثبت سفارش
        val voicesBeforeOrderCb = sentVoicePayloads.size
        val orderCbHandled = engine.handleCallbackQuery(
            callback = BaleCallbackQuery(
                updateId = ++updateSeq,
                id = "cb_order_1",
                chatId = chatId,
                messageId = 200L,
                senderName = senderName,
                senderUsername = senderUser,
                data = BaleInlineKeyboards.buildValidCallbackData("ord", "prod_office_honey")
            ),
            settings = settings,
            products = catalogProducts,
            paymentLinks = emptyList()
        )
        assertTrue("Order selection callback must be handled", orderCbHandled)
        assertTrue("At most 1 voice on order callback", sentVoicePayloads.size - voicesBeforeOrderCb <= 1)

        // STEP 5: اطلاعات سفارش (نام، شماره تماس، استان، شهر، آدرس کامل و کد پستی ۱۰ رقمی)
        customerSends("رنگ عسلی، تعداد ۱ عدد، نام: سارا احمدی، موبایل: 09123456789، استان: تهران، شهر: تهران، خیابان ولیعصر، پلاک ۴۲، واحد ۳، کد پستی: 1415512345")

        // Verify readable EC-XXXX customer code was created & stored in Room
        val customer = customerOrderStore.getCustomer(chatId)
        assertNotNull("Customer record must be created in Room", customer)
        assertTrue("Customer code must start with EC-", customer!!.customerCode.startsWith("EC-"))

        // STEP 6: تأیید سفارش
        customerSends("بله تاییده، ثبت کنید")

        // STEP 7: انتخاب پرداخت (کارت‌به‌کارت) via callback
        val payCbHandled = engine.handleCallbackQuery(
            callback = BaleCallbackQuery(
                updateId = ++updateSeq,
                id = "cb_pay_card_1",
                chatId = chatId,
                messageId = 201L,
                senderName = senderName,
                senderUsername = senderUser,
                data = BaleInlineKeyboards.buildValidCallbackData("pay", "card", "prod_office_honey")
            ),
            settings = settings,
            products = catalogProducts,
            paymentLinks = emptyList()
        )
        assertTrue("Payment gateway callback must be handled", payCbHandled)

        // STEP 8: ثبت در بخش مالی (Financial Ledger in Room) + تأیید رسید و پرداخت موفق
        val eventsAfterPay = db.financialEventDao().getAllOnce().filter { it.chatId == chatId }
        assertTrue("Financial event must be recorded in Room after payment selection", eventsAfterPay.isNotEmpty())
        val payEvent = eventsAfterPay.first()
        assertEquals(customer.customerCode, payEvent.customerCode)
        assertEquals(FinancialEventEntity.STATUS_AWAITING_PAYMENT, payEvent.financeStatus)

        // Simulate receipt approval -> STATUS_PAID & follow-up stopped
        financeCrmStore.approveReceiptAndMarkPaid(payEvent.id)
        followUpEngine.stopOnPurchaseCompleted(chatId)
        val paidEvents = db.financialEventDao().getAllOnce().filter { it.chatId == chatId }
        assertTrue(paidEvents.any { it.financeStatus == FinancialEventEntity.STATUS_PAID })
        val schedule = db.followUpScheduleDao().getByChatId(chatId)
        assertTrue(schedule == null || schedule.status != FollowUpScheduleEntity.STATUS_ACTIVE)

        // GLOBAL ASSERTIONS:
        // 1) Zero duplicate outgoing text messages across the entire 8-step journey
        assertEquals(
            "Zero duplicate text messages allowed in the entire 8-step funnel",
            sentTextPayloads.size,
            sentTextPayloads.distinct().size
        )
        // 2) TTS voice remained 100% fixed to "coral" on every single voice note
        assertTrue("At least 1 voice note must have been synthesized during the E2E funnel", capturedTtsVoices.isNotEmpty())
        assertTrue(
            "All voice replies must use the exact fixed voice 'coral' (got $capturedTtsVoices)",
            capturedTtsVoices.all { it == "coral" }
        )
    }

    @Test
    fun baleInlineKeyboards_matchesOfficialDocs_noInlineStyleField_andCleanPrimaryCtaLayout() {
        assertFalse(BaleInlineKeyboards.SUPPORTS_INLINE_BUTTON_STYLE)

        val product = catalogProducts.first()
        val markup = BaleInlineKeyboards.productActionKeyboard(product, paymentUrl = "https://zarinpal.com/pg/test")
        val withVoice = BaleInlineKeyboards.appendVoiceReplyButton(markup, "rep1")
        val rows = withVoice.getJSONArray("inline_keyboard")

        // Row 0: Full-width Order CTA with emoji
        val orderRow = rows.getJSONArray(0)
        assertEquals(1, orderRow.length())
        val orderBtn = orderRow.getJSONObject(0)
        assertTrue(orderBtn.getString("text").contains("ثبت سفارش"))
        assertFalse("Official Bale InlineKeyboardButton does not use style key", orderBtn.has("style"))

        // Row 1: Full-width Payment CTA with emoji
        val payRow = rows.getJSONArray(1)
        assertEquals(1, payRow.length())
        val payBtn = payRow.getJSONObject(0)
        assertTrue(payBtn.getString("text").contains("پرداخت"))
        assertFalse(payBtn.has("style"))

        // Last Row: Dedicated Voice button with emoji
        val voiceRow = rows.getJSONArray(rows.length() - 1)
        assertEquals(1, voiceRow.length())
        val voiceBtn = voiceRow.getJSONObject(0)
        assertTrue(voiceBtn.getString("text").contains("صوتی"))
        assertFalse(voiceBtn.has("style"))
    }

    @Test
    fun partialSettingsSave_preservesUnrelatedEncryptedSecrets() = runBlocking {
        val secretStore = SecretStore(context)
        val prefsRepo = BotPreferencesRepository(context, secretStore)

        // Save full initial secrets
        prefsRepo.saveSettings(
            BotSettings(
                botToken = validBotToken,
                geminiApiKey = "AIzaSecretGeminiKey999",
                cardNumber = "6037997123456789",
                cardOwnerName = "مهدی رضایی",
                shopName = "بازویار"
            )
        )

        // Simulate Card 2 (AI Persona) partial save updating only shopName using clearedSecretsCopyForPartialSave()
        val current = prefsRepo.settingsFlow.first()
        val partialUpdate = current.clearedSecretsCopyForPartialSave().copy(
            shopName = "چرم دست‌دوز بازویار"
        )
        prefsRepo.saveSettings(partialUpdate)

        val after = prefsRepo.settingsFlow.first()
        assertEquals("چرم دست‌دوز بازویار", after.shopName)
        assertEquals(validBotToken, after.botToken)
        assertEquals("AIzaSecretGeminiKey999", after.geminiApiKey)
        assertEquals("6037997123456789", after.cardNumber)
        assertEquals("مهدی رضایی", after.cardOwnerName)
    }
}
