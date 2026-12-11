package com.example.ai

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.ChatOrderStateStore
import com.example.data.local.ChatVoicePreferenceStore
import com.example.data.local.CrmStore
import com.example.data.local.VoiceAudioHelper
import com.example.data.local.database.CharmYarDatabase
import com.example.data.model.AiProvider
import com.example.data.model.AiTrainingItem
import com.example.data.model.AutoReplyRule
import com.example.data.model.BotSettings
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.LeatherProduct
import com.example.data.model.LeatherType
import com.example.data.model.ProductCategory
import com.example.data.remote.BaleBotService
import com.example.data.repository.ShopDataSource
import com.example.service.BaleAutoResponderEngine
import com.google.firebase.ai.type.ThinkingLevel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SalesPersonaStage5Test {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val sampleCatalog = listOf(
        LeatherProduct(
            id = "prod_oxford_42",
            title = "کفش آکسفورد چرم گاوی",
            category = ProductCategory.SHOES_FORMAL.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 4_900_000L,
            stockCount = 6L,
            sizes = "40 تا 44",
            colors = "مشکی، عسلی",
            description = "چرم گاوی دباغی گیاهی با دوخت دست‌دوز"
        ),
        LeatherProduct(
            id = "prod_belt_honey",
            title = "کمربند چرم گاوی ست",
            category = ProductCategory.BELTS.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 1_150_000L,
            stockCount = 9L,
            sizes = "105 تا 125",
            colors = "مشکی، عسلی، قهوه‌ای",
            description = "کمربند چرم طبیعی هم‌رنگ کفش رسمی"
        )
    )

    @Test
    fun systemPrompt_coversFullLeatherExpertiseSalesClosingAndStrictGrounding() {
        val prompt = SalesPersonaPrompt.SYSTEM_PROMPT_FA
        listOf(
            "گاوی", "بزی", "شتری", "میلینگ", "دباغی گیاهی", "دباغی صنعتی",
            "دوخت", "نگهداری", "سایزبندی", "ست کردن",
            "بستن فروش", "فروش مکمل", "اعتراض", "اصالت", "مرجوعی",
            "هرگز قیمت", "کاتالوگ واقعی فروشگاه", "هرگز دوباره نپرس"
        ).forEach { keyword ->
            assertTrue("System prompt must cover '$keyword'", prompt.contains(keyword))
        }
    }

    @Test
    fun thinkingLevelMapping_isSafeAcrossModelsAndPersistsInSettings() = runBlocking {
        // NEVER returns MINIMAL for gemini-4-hydrogen / gemini-3.8-flash / gemini-4-argon
        for (model in listOf("gemini-4-hydrogen", "gemini-3.8-flash", "gemini-4-argon")) {
            for (level in AiThinkingLevel.entries) {
                val mapped = level.toFirebaseThinkingLevel(model, isFallbackModel = false)
                assertNotEquals(
                    "Model $model must NEVER get ThinkingLevel.MINIMAL",
                    ThinkingLevel.MINIMAL,
                    mapped
                )
            }
        }
        assertEquals(ThinkingLevel.LOW, AiThinkingLevel.LOW.toFirebaseThinkingLevel("gemini-4-hydrogen"))
        assertEquals(ThinkingLevel.MEDIUM, AiThinkingLevel.MEDIUM.toFirebaseThinkingLevel("gemini-4-hydrogen"))
        assertEquals(ThinkingLevel.HIGH, AiThinkingLevel.HIGH.toFirebaseThinkingLevel("gemini-4-hydrogen"))
        // Fast fallback flash-lite safely supports MINIMAL for LOW
        assertEquals(
            ThinkingLevel.MINIMAL,
            AiThinkingLevel.LOW.toFirebaseThinkingLevel("gemini-3.5-flash-lite", isFallbackModel = true)
        )

        // Persists cleanly in BotPreferencesRepository
        val repo = BotPreferencesRepository(context)
        repo.saveSettings(BotSettings(aiThinkingLevel = AiThinkingLevel.HIGH.name))
        val loaded = repo.settingsFlow.first()
        assertEquals(AiThinkingLevel.HIGH, loaded.aiThinkingLevelEnum())
    }

    @Test
    fun structuredPayload_parsesAllStage5Fields_andBlocksHallucinatedIdsAndButtons() {
        val json = """
            {
              "replyText": "کفش آکسفورد چرم گاوی در رنگ عسلی و سایز ۴۲ موجوده (۴,۹۰۰,۰۰۰ تومان). برای ست شدنش کمربند چرم گاوی عسلی هم عالی میشه!",
              "voiceScript": "سلام عزیز، کفش آکسفورد چرم گاوی رنگ عسلی سایز چهل و دو موجود داریم. قیمتش چهار میلیون و نهصد هزار تومنه و کنارش کمربند ست عسلی هم عالی میشه.",
              "intent": "PRODUCT_DISCOVERY",
              "nextAction": "UPSELL_COMPLEMENT",
              "suggestedProductIds": ["prod_oxford_42", "prod_belt_honey", "FAKE_HALLUCINATED_ID"],
              "orderStateUpdate": {
                "stage": "COLLECTING_SPECS",
                "productId": "prod_oxford_42",
                "productTitle": "کفش آکسفورد چرم گاوی",
                "color": "عسلی",
                "size": "42",
                "city": "تهران",
                "paymentGateway": "snapp"
              },
              "profileUpdate": {
                "name": "آقای رضایی",
                "gender": "مردانه",
                "stylePreference": "رسمی",
                "note": "علاقه‌مند به ست کفش و کمربند عسلی"
              },
              "buttons": [
                {"label": "مشاهده کفش آکسفورد", "actionType": "VIEW_PRODUCT", "targetId": "prod_oxford_42"},
                {"label": "محصول خیالی", "actionType": "VIEW_PRODUCT", "targetId": "DOES_NOT_EXIST"},
                {"label": "پرداخت با اسنپ‌پی", "actionType": "GATEWAY", "targetId": "snapp"}
              ],
              "sendProductPhoto": true,
              "matchedProductId": "prod_oxford_42",
              "sendVoiceReply": true,
              "suggestPayment": true,
              "requestedGateway": "snapp",
              "extractedInsight": "درخواست کفش آکسفورد عسلی سایز ۴۲ و ست کمربند"
            }
        """.trimIndent()

        val payload = SmartCustomerReplyPayload.parseAndValidate(json, sampleCatalog).getOrThrow()
        assertEquals("PRODUCT_DISCOVERY", payload.intent)
        assertEquals("UPSELL_COMPLEMENT", payload.nextAction)
        assertEquals(listOf("prod_oxford_42", "prod_belt_honey"), payload.suggestedProductIds)
        assertEquals("prod_oxford_42", payload.matchedProductId)
        assertEquals("عسلی", payload.orderStateUpdate?.color)
        assertEquals("42", payload.orderStateUpdate?.size)
        assertEquals("تهران", payload.orderStateUpdate?.city)
        assertEquals("آقای رضایی", payload.profileUpdate?.name)
        assertEquals("snapp", payload.requestedGatewayCode)
        // Hallucinated button target MUST be stripped while valid product & gateway buttons remain
        assertEquals(2, payload.buttons.size)
        assertEquals("VIEW_PRODUCT", payload.buttons[0].actionType)
        assertEquals("prod_oxford_42", payload.buttons[0].targetId)
        assertEquals("GATEWAY", payload.buttons[1].actionType)
        assertEquals("snapp", payload.buttons[1].targetId)
    }

    @Test
    fun smartResponder_malformedJsonTriggersExactlyOneRepairRetry_andSucceedsOnValidRepair() = runBlocking {
        val aiServer = MockWebServer()
        val callCount = AtomicInteger(0)
        val recordedBodies = CopyOnWriteArrayList<String>()

        aiServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                recordedBodies.add(request.body.readUtf8())
                val n = callCount.incrementAndGet()
                val contentText = if (n == 1) {
                    // Attempt 1: Malformed/non-JSON output
                    "سلام! کفش آکسفورد عالیه ولی یادم رفت JSON بدم!"
                } else {
                    // Attempt 2 (Repair retry): Valid structured Stage 5 JSON
                    """{"replyText":"کفش آکسفورد چرم گاوی با قیمت ۴,۹۰۰,۰۰۰ تومان موجود است.","voiceScript":"کفش آکسفورد چرم گاوی موجود است و قیمتش چهار میلیون و نهصد هزار تومان است.","intent":"PRICE_INQUIRY","nextAction":"RECOMMEND_PRODUCTS","suggestedProductIds":["prod_oxford_42"],"orderStateUpdate":{"stage":"PRODUCT_SELECTED","productId":"prod_oxford_42","color":"عسلی","size":"42"},"profileUpdate":{"stylePreference":"رسمی"},"buttons":[{"label":"ثبت سفارش","actionType":"ORDER_PRODUCT","targetId":"prod_oxford_42"}],"sendProductPhoto":false,"matchedProductId":"prod_oxford_42","sendVoiceReply":true,"suggestPayment":false,"requestedGateway":null,"extractedInsight":"استعلام کفش آکسفورد"}"""
                }
                val openAiResponse = JSONObject().put(
                    "choices",
                    JSONArray().put(
                        JSONObject().put(
                            "message",
                            JSONObject().put("content", contentText)
                        )
                    )
                )
                return MockResponse().setResponseCode(200).setBody(openAiResponse.toString())
            }
        }
        aiServer.start()

        try {
            val client = OkHttpClient()
            val gapClient = GapGptClient(httpClient = client, enforcePublicHttpsHost = false)
            val aiRepo = LeatherAiRepository(httpClient = client, gapGptClient = gapClient)
            val responder = SmartCustomerResponder(aiRepo)

            val aiConfig = AiRequestConfig(
                provider = AiProvider.GAPGPT,
                thinkingLevel = AiThinkingLevel.HIGH,
                gapGptApiKey = "test-key-123",
                gapGptBaseUrl = aiServer.url("/v1").toString().trimEnd('/'),
                gapGptModel = "gpt-4o"
            )

            val result = responder.generateSmartReply(
                shopName = "امپراطور چرم",
                customerMessage = "کفش آکسفورد عسلی سایز ۴۲ قیمتش چنده؟",
                products = sampleCatalog,
                trainingItems = listOf(AiTrainingItem("t1", "ارسال", "ارسال", "ارسال با تیپاکس ۲ روزه", true)),
                singleCustomerHistory = "مشتری: سلام، دنبال کفش رسمی هستم\nفروشگاه: چه رنگی می‌پسندید؟",
                primaryModelName = "gemini-4-hydrogen",
                aiConfig = aiConfig,
                customerProfileSummary = "- نام مشتری: علی\n- سبک: رسمی",
                orderStateSummary = "- اطلاعات قبلاً دریافت‌شده از مشتری (✅ هرگز دوباره نپرس!):\n  • رنگ: عسلی",
                activeGatewaysSummary = "- اسنپ‌پی (کد: snapp)"
            ).getOrThrow()

            // Exactly 2 calls: 1 original + 1 repair retry
            assertEquals(2, callCount.get())
            assertTrue(result.repairRetried)
            assertEquals("prod_oxford_42", result.payload.matchedProductId)
            assertEquals("PRICE_INQUIRY", result.payload.intent)

            // Verify Attempt 1 sent full history, customer profile, order state, active gateways, catalog & thinking temperature
            val firstReqJson = JSONObject(recordedBodies[0])
            assertEquals(AiThinkingLevel.HIGH.salesTemperature.toDouble(), firstReqJson.getDouble("temperature"), 0.01)
            val firstPromptText = firstReqJson.getJSONArray("messages").getJSONObject(1).getString("content")
            assertTrue(firstPromptText.contains("تاریخچه کامل مکالمه"))
            assertTrue(firstPromptText.contains("پروفایل همین مشتری"))
            assertTrue(firstPromptText.contains("هرگز دوباره نپرس"))
            assertTrue(firstPromptText.contains("درگاه‌ها و روش‌های پرداخت فعال"))
            assertTrue(firstPromptText.contains("prod_belt_honey")) // Cross-sell item included

            // Verify Attempt 2 was the repair prompt referencing the validation error
            val repairPromptText = JSONObject(recordedBodies[1]).getJSONArray("messages").getJSONObject(1).getString("content")
            assertTrue(repairPromptText.contains("خطای اعتبارسنجی"))
        } finally {
            aiServer.shutdown()
        }
    }

    @Test
    fun chatOrderStateStore_mergesNonDestructively_andNeverErasesKnownSpecs() = runBlocking {
        val store = ChatOrderStateStore(dao = null)

        // Turn 1: Customer picks product, color, size
        store.mergeAndSave(
            chatId = "chat_state_1",
            senderName = "سعید",
            orderUpdate = OrderStateUpdate(
                stage = "COLLECTING_SPECS",
                productId = "prod_oxford_42",
                productTitle = "کفش آکسفورد چرم گاوی",
                color = "عسلی",
                size = "42"
            ),
            profileUpdate = CustomerProfileUpdate(name = "سعید", stylePreference = "رسمی")
        )

        // Turn 2: Customer only mentions city and gateway; color & size are null in update
        val merged = store.mergeAndSave(
            chatId = "chat_state_1",
            orderUpdate = OrderStateUpdate(
                city = "شیراز",
                paymentGateway = "اسنپ‌پی",
                color = null,
                size = ""
            )
        )

        assertEquals("prod_oxford_42", merged.selectedProductId)
        assertEquals("کفش آکسفورد چرم گاوی", merged.selectedProductTitle)
        assertEquals("عسلی", merged.selectedColor)
        assertEquals("42", merged.selectedSize)
        assertEquals("شیراز", merged.city)
        assertEquals("اسنپ‌پی", merged.paymentGateway)
        assertEquals("سعید", merged.customerName)

        val prompt = ChatOrderStateStore.buildOrderStatePrompt(merged)
        assertTrue(prompt.contains("هرگز دوباره نپرس"))
        assertTrue(prompt.contains("عسلی"))
        assertTrue(prompt.contains("42"))
        assertTrue(prompt.contains("شیراز"))
    }

    @Test
    fun autoResponder_onRepeatedAiFailure_sendsNonRepeatingSafeFallbackReplies() = runBlocking {
        val aiServer = MockWebServer()
        val baleServer = MockWebServer()
        val sentTexts = CopyOnWriteArrayList<String>()

        // AI always fails with HTTP 503
        aiServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(503).setBody("""{"error":{"message":"service overloaded"}}""")
        }
        baleServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (path.endsWith("/sendMessage")) {
                    val body = JSONObject(request.body.readUtf8())
                    sentTexts.add(body.optString("text", ""))
                }
                return MockResponse().setResponseCode(200)
                    .setBody("""{"ok":true,"result":{"message_id":${100 + sentTexts.size}}}""")
            }
        }
        aiServer.start()
        baleServer.start()

        val testDb = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val httpClient = OkHttpClient()
            val gapClient = GapGptClient(httpClient = httpClient, enforcePublicHttpsHost = false)
            val aiRepo = LeatherAiRepository(httpClient = httpClient, gapGptClient = gapClient)
            val baleService = BaleBotService(
                baseUrl = baleServer.url("/").toString().trimEnd('/'),
                retryBackoffBaseMs = 1L,
                client = httpClient
            )
            val crmStore = CrmStore(context, testDb.botMessageDao())
            val voicePrefStore = ChatVoicePreferenceStore(testDb.chatPreferenceDao()).apply {
                // Disable voice for this fallback text test to focus purely on non-repeating fallback replies
                setVoiceEnabled("chat_fallback_99", false)
            }
            val orderStateStore = ChatOrderStateStore(testDb.chatOrderStateDao())

            val engine = BaleAutoResponderEngine(
                baleService = baleService,
                aiRepository = aiRepo,
                shopRepositoryProvider = { throw UnsupportedOperationException("not needed") },
                crmStore = crmStore,
                voiceAudioHelper = VoiceAudioHelper(context),
                appContext = context,
                chatVoicePreferenceStore = voicePrefStore,
                chatOrderStateStore = orderStateStore
            )

            val settings = BotSettings(
                botToken = "123456:TEST_TOKEN",
                shopName = "امپراطور چرم",
                aiAutoAssistEnabled = true,
                customRulesEnabled = false, // Let AI path run and fail
                needsDiscoveryEnabled = false, // Isolate Stage 5 AI-failure fallback path
                aiProvider = AiProvider.GAPGPT.name,
                gapGptApiKey = "test-key",
                gapGptBaseUrl = aiServer.url("/v1").toString().trimEnd('/'),
                gapGptModel = "gpt-4o"
            )

            val msg1 = IncomingBaleMessage(
                updateId = 1001L,
                messageId = 1L,
                chatId = "chat_fallback_99",
                senderName = "مریم",
                senderUsername = "maryam",
                text = "سلام وقت بخیر"
            )
            val msg2 = IncomingBaleMessage(
                updateId = 1002L,
                messageId = 2L,
                chatId = "chat_fallback_99",
                senderName = "مریم",
                senderUsername = "maryam",
                text = "سلام دوباره"
            )

            val out1 = engine.handleIncomingMessage(
                incoming = msg1,
                settings = settings,
                rules = emptyList(),
                products = sampleCatalog,
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )
            val out2 = engine.handleIncomingMessage(
                incoming = msg2,
                settings = settings,
                rules = emptyList(),
                products = sampleCatalog,
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )

            assertTrue("First fallback should send safe text reply", out1.textSent)
            assertTrue("Second fallback should send safe text reply", out2.textSent)
            assertNotNull("AI error should still be surfaced for logs", out1.errorNote)
            assertEquals(2, sentTexts.size)
            assertNotEquals(
                "Consecutive AI-error fallbacks MUST NOT repeat the same text!",
                sentTexts[0],
                sentTexts[1]
            )
        } finally {
            testDb.close()
            aiServer.shutdown()
            baleServer.shutdown()
        }
    }
}
