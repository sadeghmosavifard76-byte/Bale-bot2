package com.example.ai

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.ChatOrderStateStore
import com.example.data.local.ChatVoicePreferenceStore
import com.example.data.local.CrmStore
import com.example.data.local.CustomerNeedProfileStore
import com.example.data.local.VoiceAudioHelper
import com.example.data.local.database.CharmYarDatabase
import com.example.data.local.database.entities.CustomerNeedProfileEntity
import com.example.data.model.AiProvider
import com.example.data.model.BaleCallbackQuery
import com.example.data.model.BotSettings
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.LeatherProduct
import com.example.data.model.LeatherType
import com.example.data.model.ProductCategory
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleCallbackAction
import com.example.data.remote.BaleInlineKeyboards
import com.example.data.remote.OutboundGuard
import com.example.data.repository.OfflineFirstShopRepository
import com.example.service.BaleAutoResponderEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NeedsDiscoveryStage6Test {

    private val richCatalog = listOf(
        LeatherProduct(
            id = "bag_women_1",
            title = "کیف دوشی زنانه کلاسیک",
            category = ProductCategory.BAGS_WOMEN.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 3_400_000L,
            stockCount = 7L,
            sizes = "متوسط",
            colors = "مشکی، عسلی، زرشکی",
            description = "کیف دوشی چرم گاوی طبیعی مناسب استفاده روزمره و اداری، سبک و جادار",
            featured = true
        ),
        LeatherProduct(
            id = "bag_office_1",
            title = "کیف اداری لپ‌تاپ ۱۵ اینچ مردانه",
            category = ProductCategory.BAGS_MEN.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 4_900_000L,
            stockCount = 5L,
            sizes = "لپ‌تاپ ۱۵ اینچ",
            colors = "مشکی، قهوه‌ای",
            description = "کیف اداری رسمی و بادوام برای محل کار و حمل لپ‌تاپ و مدارک A4",
            featured = true
        ),
        LeatherProduct(
            id = "shoe_men_1",
            title = "کفش مجلسی آکسفورد مردانه تبریز",
            category = ProductCategory.SHOES_FORMAL.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 5_200_000L,
            stockCount = 6L,
            sizes = "40, 41, 42, 43, 44",
            colors = "مشکی، عسلی",
            description = "کفش مجلسی و رسمی چرم گاوی طبیعی با قالب استاندارد و پنجه راحت",
            featured = true
        ),
        LeatherProduct(
            id = "shoe_casual_1",
            title = "کفش روزمره چرم بزی طبی",
            category = ProductCategory.SHOES_CASUAL.name,
            leatherType = LeatherType.GOATSKIN.name,
            priceToman = 3_800_000L,
            stockCount = 8L,
            sizes = "39, 40, 41, 42, 43",
            colors = "مشکی، قهوه‌ای",
            description = "کفش راحت و سبک مناسب استفاده روزمره و پیاده‌روی طولانی",
            featured = false
        ),
        LeatherProduct(
            id = "wallet_comp_1",
            title = "کیف پول چرم طبیعی هم‌رنگ",
            category = ProductCategory.WALLETS.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 1_150_000L,
            stockCount = 14L,
            sizes = "استاندارد",
            colors = "مشکی، عسلی، قهوه‌ای",
            description = "کیف پول جیبی دست‌دوز مناسب ست کردن با کیف و کفش چرم",
            featured = false
        ),
        LeatherProduct(
            id = "belt_comp_1",
            title = "کمربند چرم گاوی دو‌رو",
            category = ProductCategory.BELTS.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 1_350_000L,
            stockCount = 12L,
            sizes = "105 تا 125",
            colors = "مشکی، عسلی",
            description = "کمربند چرم طبیعی بادوام مناسب ست مجلسی و اداری",
            featured = true
        ),
        LeatherProduct(
            id = "wax_comp_1",
            title = "پک واکس و کرم مراقبت چرم طبیعی",
            category = ProductCategory.CARE.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 480_000L,
            stockCount = 20L,
            sizes = "تک‌سایز",
            colors = "بی‌رنگ",
            description = "واکس طبیعی و نرم‌کننده چرم برای افزایش عمر کیف و کفش",
            featured = false
        )
    )

    @Test
    fun extraction_womenShoulderBag_fillsBothProductTypeAndGenderWithProvenanceAndSkipsStep1() {
        val now = 1_760_000_000_000L
        val extracted = NeedsDiscoveryEngine.extractFromMessage(
            rawText = "سلام یه کیف دوشی زنانه می‌خوام",
            existing = CustomerNeedProfileEntity(chatId = "c_1"),
            catalogProducts = richCatalog,
            nowMs = now
        )

        assertEquals("کیف دوشی", extracted.productType)
        assertEquals(CustomerNeedProfileEntity.SOURCE_CUSTOMER_TEXT, extracted.productTypeSource)
        assertEquals(now, extracted.productTypeUpdatedAt)

        assertEquals("زنانه", extracted.consumerGender)
        assertEquals(CustomerNeedProfileEntity.SOURCE_CUSTOMER_TEXT, extracted.consumerGenderSource)
        assertEquals(now, extracted.consumerGenderUpdatedAt)

        // Because productType + gender are ALREADY known, step 1 (PRODUCT_RECIPIENT) MUST be skipped -> asks USAGE next!
        val nextStep = NeedsDiscoveryEngine.findNextMissingStep(extracted, richCatalog)
        assertEquals(NeedsDiscoveryStep.USAGE, nextStep)
    }

    @Test
    fun extraction_allElevenFields_recordedWithSourceAndTimestamp() {
        val now = 1_760_000_123_456L
        val msg = "برای همسرم هدیه تولد می‌خوام، جوان هستن، کفش مجلسی مردانه عسلی سایز ۴۲ پنجه پهن، راحتی و دوام برام مهمه، کنارش کیف لپ‌تاپ ۱۵ اینچ هم شاید بگیرم، بودجه تا ۵ میلیون برای هفته آینده"
        val p = NeedsDiscoveryEngine.extractFromMessage(
            rawText = msg,
            existing = CustomerNeedProfileEntity(chatId = "c_11"),
            catalogProducts = richCatalog,
            nowMs = now
        )

        assertEquals("هدیه", p.recipient)
        assertEquals(now, p.recipientUpdatedAt)
        assertEquals("مردانه", p.consumerGender)
        assertEquals("جوان", p.ageGroup)
        assertTrue(p.productType.isNotBlank())
        assertTrue(p.usage.contains("مجلسی"))
        assertTrue(p.priority.contains("راحتی") && p.priority.contains("دوام"))
        assertTrue(p.colorAndMatching.contains("عسلی"))
        assertTrue(p.sizeAndFootWidth.contains("42") && p.sizeAndFootWidth.contains("پنجه پهن"))
        assertTrue(p.carrySize.contains("15") || p.carrySize.contains("۱۵"))
        assertTrue(p.budget.contains("5") || p.budget.contains("۵"))
        assertEquals("هفته آینده", p.neededBy)
        assertEquals(11, p.filledFieldCount())
    }

    @Test
    fun questionOrder_shoesIncludeSizeStep_bagsSkipSizeStep() {
        // Bag flow: PRODUCT_RECIPIENT -> USAGE -> COLOR_MATCHING (NO SIZE_FOOT_WIDTH!) -> BUDGET
        val bagProfile = CustomerNeedProfileEntity(
            chatId = "bag_flow",
            productType = "کیف دوشی",
            consumerGender = "زنانه",
            usage = "اداری"
        )
        assertEquals(
            "Bags must skip SIZE_FOOT_WIDTH and go directly to COLOR_MATCHING",
            NeedsDiscoveryStep.COLOR_MATCHING,
            NeedsDiscoveryEngine.findNextMissingStep(bagProfile, richCatalog)
        )

        // Shoe flow: PRODUCT_RECIPIENT -> USAGE -> SIZE_FOOT_WIDTH -> COLOR_MATCHING -> BUDGET
        val shoeProfile = CustomerNeedProfileEntity(
            chatId = "shoe_flow",
            productType = "کفش مجلسی",
            consumerGender = "مردانه",
            usage = "مجلسی"
        )
        assertEquals(
            "Shoes must ask SIZE_FOOT_WIDTH right after USAGE",
            NeedsDiscoveryStep.SIZE_FOOT_WIDTH,
            NeedsDiscoveryEngine.findNextMissingStep(shoeProfile, richCatalog)
        )
    }

    @Test
    fun maxQuestionsCap_stopsAtConfiguredLimitAndDelivers2To3ProductsPlus1Complement() {
        val settings2Max = NeedsDiscoverySettings(enabled = true, maxQuestionsBeforeRecommendation = 2)
        val profileAtCap = CustomerNeedProfileEntity(
            chatId = "cap_chat",
            productType = "کیف دوشی",
            consumerGender = "زنانه",
            questionsAskedCount = 2
        )
        val decision = NeedsDiscoveryEngine.decideNextStep(
            profile = profileAtCap,
            settings = settings2Max,
            customerMessage = "استفاده روزمره",
            analysis = CustomerIntentAnalyzer.analyze("استفاده روزمره"),
            catalogProducts = richCatalog
        )

        assertTrue("Must recommend once maxQuestions cap (2) is reached", decision is NeedsDiscoveryDecision.RecommendProducts)
        val rec = decision as NeedsDiscoveryDecision.RecommendProducts
        assertTrue("Must return 2..3 real catalog products", rec.primaryProducts.size in 2..3)
        assertTrue(rec.primaryProducts.all { item -> richCatalog.any { it.id == item.product.id } })
        assertTrue("Every product must include a tailored reason", rec.primaryProducts.all { it.reasonFa.isNotBlank() })
        assertNotNull("Must include 1 real complementary cross-sell item", rec.complement)
        assertFalse(
            "Complement must NOT duplicate any primary recommended product",
            rec.primaryProducts.any { it.product.id == rec.complement!!.product.id }
        )
    }

    @Test
    fun hurryOrJustLooking_skipsQuestionsAndShowsBestsellersImmediately() {
        val settings = NeedsDiscoverySettings(enabled = true, maxQuestionsBeforeRecommendation = 3)
        val phrases = listOf("عجله دارم سریع بگو", "فقط نگاه می‌کنم", "فقط می‌خوام پرفروش‌ها رو ببینم")

        for (phrase in phrases) {
            val decision = NeedsDiscoveryEngine.decideNextStep(
                profile = CustomerNeedProfileEntity(chatId = "hurry_chat"),
                settings = settings,
                customerMessage = phrase,
                analysis = CustomerIntentAnalyzer.analyze(phrase),
                catalogProducts = richCatalog
            )
            assertTrue("Phrase '$phrase' must trigger ShowBestsellers immediately", decision is NeedsDiscoveryDecision.ShowBestsellers)
            val best = decision as NeedsDiscoveryDecision.ShowBestsellers
            assertTrue(best.bestsellers.size in 2..3)
            assertNotNull(best.complement)
        }
    }

    @Test
    fun keyboard_has3To5QuickButtonsPlusMandatoryOtherButton_andValidAsciiCallbacks() {
        val settings = NeedsDiscoverySettings()
        for (step in NeedsDiscoveryStep.orderedSteps) {
            val tpl = settings.templateFor(step)
            val opts = tpl.normalizedOptions()
            assertTrue("Step ${step.code} must have 3..5 quick options", opts.size in 3..5)

            val kb = BaleInlineKeyboards.needsQuestionKeyboard(step, opts)
            val rows = kb.getJSONArray("inline_keyboard")
            val allCallbacks = mutableListOf<String>()
            val allLabels = mutableListOf<String>()
            for (r in 0 until rows.length()) {
                val row = rows.getJSONArray(r)
                for (c in 0 until row.length()) {
                    val btn = row.getJSONObject(c)
                    allCallbacks.add(btn.getString("callback_data"))
                    allLabels.add(btn.getString("text"))
                }
            }
            assertEquals("Must have opts + 1 Other button", opts.size + 1, allCallbacks.size)
            assertTrue("Must include «چیز دیگه» button", allLabels.any { it.contains("چیز دیگه") })
            assertTrue(allCallbacks.all { BaleInlineKeyboards.isValidCallbackData(it) })
            assertTrue(allCallbacks.any { BaleInlineKeyboards.parseCallbackData(it) == BaleCallbackAction.NeedsOther(step.code) })
            assertEquals(BaleCallbackAction.NeedsAnswer(step.code, 0), BaleInlineKeyboards.parseCallbackData(allCallbacks.first()))
        }
    }

    @Test
    fun endToEnd_directPriceInquiry_answersPriceFirstThenAppendsOneNeedsQuestion() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        val sentPayloads = mutableListOf<JSONObject>()
        val baleServer = MockWebServer()
        baleServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path.orEmpty().contains("sendMessage")) {
                    sentPayloads.add(JSONObject(request.body.readUtf8()))
                }
                return MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":900}}""")
            }
        }
        baleServer.start()

        val aiServer = MockWebServer()
        val aiReplyJson = JSONObject()
            .put("replyText", "قیمت دقیق کیف دوشی زنانه کلاسیک ۳,۴۰۰,۰۰۰ تومان است و با چرم گاوی طبیعی موجودی آماده ارسال دارد.")
            .put("voiceScript", "قیمت کیف دوشی زنانه کلاسیک سه میلیون و چهارصد هزار تومان است.")
            .put("intent", "PRICE_INQUIRY")
            .put("nextAction", "ASK_PREFERENCES")
            .put("suggestedProductIds", org.json.JSONArray().put("bag_women_1"))
            .put("matchedProductId", "bag_women_1")
            .put("sendProductPhoto", false)
            .put("sendVoiceReply", true)
            .put("suggestPayment", false)
            .put("extractedInsight", "استعلام قیمت کیف دوشی زنانه")
            .toString()
        val openaiBody = JSONObject()
            .put(
                "choices",
                org.json.JSONArray().put(
                    JSONObject().put("message", JSONObject().put("content", aiReplyJson))
                )
            )
            .toString()
        aiServer.enqueue(MockResponse().setResponseCode(200).setBody(openaiBody))
        aiServer.start()

        try {
            val needStore = CustomerNeedProfileStore(db.customerNeedProfileDao())
            val voicePrefStore = ChatVoicePreferenceStore(db.chatPreferenceDao())
            // Mute voice so we cleanly inspect only the text + inline keyboard payload
            voicePrefStore.setVoiceEnabled("chat_price_1", false)

            val engine = BaleAutoResponderEngine(
                baleService = BaleBotService(
                    baseUrl = baleServer.url("/").toString().trimEnd('/'),
                    retryBackoffBaseMs = 1L,
                    client = OkHttpClient(),
                    outboundGuard = OutboundGuard()
                ),
                aiRepository = LeatherAiRepository(gapGptClient = GapGptClient(httpClient = OkHttpClient(), enforcePublicHttpsHost = false)),
                shopRepositoryProvider = { OfflineFirstShopRepository(context, db) },
                crmStore = CrmStore(context, db.botMessageDao()),
                voiceAudioHelper = VoiceAudioHelper(context),
                appContext = context,
                chatVoicePreferenceStore = voicePrefStore,
                chatOrderStateStore = ChatOrderStateStore(db.chatOrderStateDao()),
                customerNeedProfileStore = needStore
            )
            val settings = BotSettings(
                botToken = "123456:TEST_TOKEN_STAGE6",
                shopName = "امپراطور چرم",
                aiAutoAssistEnabled = true,
                customRulesEnabled = false,
                needsDiscoveryEnabled = true,
                needsDiscoveryMaxQuestions = 3,
                aiProvider = AiProvider.GAPGPT.name,
                gapGptApiKey = "sk-test",
                gapGptBaseUrl = aiServer.url("/v1").toString().trimEnd('/'),
                gapGptModel = "gpt-4o"
            )

            val outcome = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(
                    updateId = 5001L,
                    messageId = 10L,
                    chatId = "chat_price_1",
                    senderName = "نیلوفر",
                    senderUsername = "niloofar",
                    text = "قیمت کیف دوشی زنانه چنده؟"
                ),
                settings = settings,
                rules = emptyList(),
                products = richCatalog,
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )

            assertTrue(outcome.textSent)
            assertTrue(outcome.repliedByAi)
            assertEquals(1, sentPayloads.size)

            val sentText = sentPayloads.first().getString("text")
            val markupStr = sentPayloads.first().getJSONObject("reply_markup").toString()
            // 1) Direct price answer comes FIRST
            assertTrue("Must answer the direct price inquiry first", sentText.contains("۳,۴۰۰,۰۰۰"))
            // 2) Appends ONE needs-discovery question (USAGE, because productType + gender are already known!)
            assertTrue("Must append USAGE question after price answer", sentText.contains("چه موقعیتی"))
            assertTrue("Must attach nd:ans:use: quick buttons", markupStr.contains("nd:ans:use:0"))
            assertTrue("Must attach nd:other:use «چیز دیگه» button", markupStr.contains("nd:other:use"))
            assertTrue("Must preserve Stage 4 voice toggle button", markupStr.contains(BaleInlineKeyboards.BTN_ENABLE_VOICE))

            // 3) Profile saved in Room with productType + gender + questionsAskedCount = 1
            val savedProfile = needStore.get("chat_price_1")
            assertEquals("کیف دوشی", savedProfile.productType)
            assertEquals("زنانه", savedProfile.consumerGender)
            assertEquals(1, savedProfile.questionsAskedCount)
            assertEquals(NeedsDiscoveryStep.USAGE.code, savedProfile.lastAskedStep)
        } finally {
            db.close()
            aiServer.shutdown()
            baleServer.shutdown()
        }
    }

    @Test
    fun endToEnd_buttonClickAndOtherFreeText_updatesProfileAndDeliversTailoredRecommendations() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        val sentPayloads = mutableListOf<JSONObject>()
        val baleServer = MockWebServer()
        baleServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path.orEmpty().contains("sendMessage")) {
                    sentPayloads.add(JSONObject(request.body.readUtf8()))
                }
                return MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":901}}""")
            }
        }
        baleServer.start()

        try {
            val needStore = CustomerNeedProfileStore(db.customerNeedProfileDao())
            val voicePrefStore = ChatVoicePreferenceStore(db.chatPreferenceDao())
            voicePrefStore.setVoiceEnabled("chat_btn_1", false)

            val engine = BaleAutoResponderEngine(
                baleService = BaleBotService(
                    baseUrl = baleServer.url("/").toString().trimEnd('/'),
                    retryBackoffBaseMs = 1L,
                    client = OkHttpClient(),
                    outboundGuard = OutboundGuard()
                ),
                aiRepository = LeatherAiRepository(),
                shopRepositoryProvider = { OfflineFirstShopRepository(context, db) },
                crmStore = CrmStore(context, db.botMessageDao()),
                voiceAudioHelper = VoiceAudioHelper(context),
                appContext = context,
                chatVoicePreferenceStore = voicePrefStore,
                chatOrderStateStore = ChatOrderStateStore(db.chatOrderStateDao()),
                customerNeedProfileStore = needStore
            )
            val settings = BotSettings(
                botToken = "123456:TEST_TOKEN_STAGE6",
                shopName = "امپراطور چرم",
                aiAutoAssistEnabled = true,
                needsDiscoveryEnabled = true,
                needsDiscoveryMaxQuestions = 2
            )

            // 1) Customer taps quick button "کیف زنانه برای خودم" (index 1 of PRODUCT_RECIPIENT)
            val cb1Ok = engine.handleCallbackQuery(
                callback = BaleCallbackQuery(
                    id = "cb_nd_1",
                    updateId = 6001L,
                    chatId = "chat_btn_1",
                    senderName = "الهام",
                    senderUsername = "elham",
                    data = "nd:ans:prod:1",
                    messageId = 20L
                ),
                settings = settings,
                products = richCatalog
            )
            assertTrue(cb1Ok)
            val afterBtn1 = needStore.get("chat_btn_1")
            assertEquals("زنانه", afterBtn1.consumerGender)
            assertEquals("برای خودش", afterBtn1.recipient)
            assertEquals(CustomerNeedProfileEntity.SOURCE_CUSTOMER_BUTTON, afterBtn1.consumerGenderSource)
            assertEquals(NeedsDiscoveryStep.USAGE.code, afterBtn1.lastAskedStep)

            // 2) Customer taps «چیز دیگه» on USAGE
            val cbOtherOk = engine.handleCallbackQuery(
                callback = BaleCallbackQuery(
                    id = "cb_nd_other",
                    updateId = 6002L,
                    chatId = "chat_btn_1",
                    senderName = "الهام",
                    senderUsername = "elham",
                    data = "nd:other:use",
                    messageId = 21L
                ),
                settings = settings,
                products = richCatalog
            )
            assertTrue(cbOtherOk)
            assertEquals(NeedsDiscoveryStep.USAGE.code, needStore.get("chat_btn_1").awaitingOtherStep)

            // 3) Customer replies with free text specifying usage + color -> triggers tailored recommendation (2-3 products + 1 complement)!
            val outcome = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(
                    updateId = 6003L,
                    messageId = 22L,
                    chatId = "chat_btn_1",
                    senderName = "الهام",
                    senderUsername = "elham",
                    text = "برای دانشگاه و کار روزمره می‌خوام رنگ عسلی"
                ),
                settings = settings,
                rules = emptyList(),
                products = richCatalog,
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )
            assertTrue(outcome.textSent)
            val finalProfile = needStore.get("chat_btn_1")
            assertTrue(finalProfile.usage.isNotBlank())
            assertTrue(finalProfile.colorAndMatching.contains("عسلی"))
            assertEquals("", finalProfile.awaitingOtherStep)
            assertTrue("Must mark firstRecommendationSent = true", finalProfile.firstRecommendationSent)

            val lastSentText = sentPayloads.last().getString("text")
            assertTrue("Recommendation must include tailored reason", lastSentText.contains("چرا مناسب شماست"))
            assertTrue("Recommendation must include complementary cross-sell item", lastSentText.contains("پیشنهاد مکمل"))
            assertTrue("Recommendation must feature the women's leather bag", lastSentText.contains("کیف دوشی زنانه کلاسیک"))
        } finally {
            db.close()
            baleServer.shutdown()
        }
    }

    @Test
    fun crmManualEdit_stampsChangedFieldsWithCrmManualSourceAndPreservesUnchangedFields() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val store = CustomerNeedProfileStore(db.customerNeedProfileDao())
            val t1 = 1_760_000_000_000L
            val t2 = 1_760_000_500_000L

            store.save(
                CustomerNeedProfileEntity(
                    chatId = "crm_edit_1",
                    productType = "کیف دوشی",
                    productTypeSource = CustomerNeedProfileEntity.SOURCE_CUSTOMER_TEXT,
                    productTypeUpdatedAt = t1,
                    consumerGender = "زنانه",
                    consumerGenderSource = CustomerNeedProfileEntity.SOURCE_CUSTOMER_TEXT,
                    consumerGenderUpdatedAt = t1
                )
            )

            val edited = store.saveManualCrmEdit(
                chatId = "crm_edit_1",
                recipient = "هدیه",
                consumerGender = "زنانه", // unchanged!
                ageGroup = "جوان",
                productType = "کیف دوشی", // unchanged!
                usage = "مجلسی",
                priority = "سبکی",
                colorAndMatching = "زرشکی",
                sizeAndFootWidth = "",
                carrySize = "وسایل روزمره",
                budget = "تا ۴ میلیون",
                neededBy = "آخر هفته",
                nowMs = t2
            )

            // Unchanged fields keep original customer source & t1
            assertEquals(CustomerNeedProfileEntity.SOURCE_CUSTOMER_TEXT, edited.productTypeSource)
            assertEquals(t1, edited.productTypeUpdatedAt)
            assertEquals(CustomerNeedProfileEntity.SOURCE_CUSTOMER_TEXT, edited.consumerGenderSource)
            assertEquals(t1, edited.consumerGenderUpdatedAt)

            // Newly edited fields get CRM_MANUAL & t2
            assertEquals("هدیه", edited.recipient)
            assertEquals(CustomerNeedProfileEntity.SOURCE_CRM_MANUAL, edited.recipientSource)
            assertEquals(t2, edited.recipientUpdatedAt)
            assertEquals("زرشکی", edited.colorAndMatching)
            assertEquals(CustomerNeedProfileEntity.SOURCE_CRM_MANUAL, edited.colorAndMatchingSource)
            assertEquals(t2, edited.colorAndMatchingUpdatedAt)
        } finally {
            db.close()
        }
    }

    @Test
    fun settingsPersistence_savesAndRestoresToggleMaxQuestionsAndCustomButtons() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = BotPreferencesRepository(context)

        val customUsageTemplate = NeedsQuestionTemplate(
            step = NeedsDiscoveryStep.USAGE,
            questionTextFa = "سؤال سفارشی مدیر: بیشتر کجا استفاده می‌کنید؟",
            quickOptions = listOf("محل کار", "مهمانی خاص", "سفر و دانشگاه")
        )
        val customConfig = NeedsDiscoverySettings(
            enabled = false,
            maxQuestionsBeforeRecommendation = 2,
            questions = NeedsDiscoveryStep.orderedSteps.map { step ->
                if (step == NeedsDiscoveryStep.USAGE) customUsageTemplate
                else NeedsDiscoverySettings.defaultTemplateFor(step)
            }
        )

        repo.saveNeedsDiscoverySettings(customConfig)
        val loaded = repo.settingsFlow.first().needsDiscoverySettings()

        assertFalse(loaded.enabled)
        assertEquals(2, loaded.effectiveMaxQuestions())
        assertEquals("سؤال سفارشی مدیر: بیشتر کجا استفاده می‌کنید؟", loaded.templateFor(NeedsDiscoveryStep.USAGE).questionTextFa)
        assertEquals(listOf("محل کار", "مهمانی خاص", "سفر و دانشگاه"), loaded.templateFor(NeedsDiscoveryStep.USAGE).normalizedOptions())

        // Restore defaults cleanly so subsequent Robolectric tests see default enabled=true
        repo.saveNeedsDiscoverySettings(NeedsDiscoverySettings())
    }
}
