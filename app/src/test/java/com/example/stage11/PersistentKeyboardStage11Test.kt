package com.example.stage11

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.GapGptClient
import com.example.ai.LeatherAiRepository
import com.example.data.local.ChatVoicePreferenceStore
import com.example.data.local.CrmStore
import com.example.data.local.CustomerNeedProfileStore
import com.example.data.local.CustomerOrderStore
import com.example.data.local.ShippingAddress
import com.example.data.local.VoiceAudioHelper
import com.example.data.local.database.CharmYarDatabase
import com.example.data.local.database.entities.OrderEntity
import com.example.data.model.AiProvider
import com.example.data.model.BotSettings
import com.example.data.model.GatewayType
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.LeatherProduct
import com.example.data.model.PaymentLink
import com.example.data.model.ProductCategory
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleInlineButton
import com.example.data.remote.BaleInlineKeyboards
import com.example.data.remote.OutboundGuard
import com.example.data.remote.PersistentKeyboardAction
import com.example.data.remote.PersistentKeyboardCommand
import com.example.data.remote.PersistentKeyboardCommandMatcher
import com.example.data.remote.PersistentKeyboardConfig
import com.example.data.repository.OfflineFirstShopRepository
import com.example.service.BaleAutoResponderEngine
import com.example.util.FeatureFlags
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Stage 11 unit & integration tests:
 * 1. Mini App disabled behind FeatureFlags.MINI_APP_ENABLED = false (zero web_app emitted, setChatMenuButton blocked).
 * 2. Persistent bottom ReplyKeyboard command text matching (with/without emojis, extra spaces, Arabic letters, custom labels).
 * 3. Dynamic voice toggle label update + OutboundGuard non-repeating ReplyKeyboard policy.
 * 4. Full BaleAutoResponderEngine routing for /start, categories, gift, my orders, payment, and voice toggle without calling AI.
 */
@RunWith(RobolectricTestRunner::class)
class PersistentKeyboardStage11Test {

    private lateinit var context: Context
    private lateinit var db: CharmYarDatabase
    private val testToken = "99887766:stage11_token_abcdef1234567890"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    // -------------------------------------------------------------------------
    // 1. Mini App feature flag enforcement
    // -------------------------------------------------------------------------

    @Test
    fun miniAppFlag_isFalse_andNeverEmitsWebAppOrCallsSetChatMenuButton() = runBlocking {
        assertFalse("MINI_APP_ENABLED must be false in Stage 11", FeatureFlags.MINI_APP_ENABLED)

        // Direct inline keyboard builder with webAppUrl must strip web_app when disabled
        val markup = BaleInlineKeyboards.toReplyMarkupJson(
            listOf(
                listOf(
                    BaleInlineButton(text = "باز کردن فروشگاه", webAppUrl = "https://shop.example.ir/miniapp"),
                    BaleInlineButton(text = "📋 کاتالوگ", callbackData = "cat:open")
                )
            )
        )
        assertNotNull(markup)
        val raw = markup!!.toString()
        assertFalse("No web_app key may be emitted when MINI_APP_ENABLED=false", raw.contains("web_app"))
        assertTrue("Non-miniapp inline buttons must remain intact", raw.contains("cat:open"))

        // Sanitizer strips web_app even from raw prebuilt JSON
        val rawWithWebApp = JSONObject().put(
            "inline_keyboard",
            JSONArray().put(
                JSONArray().put(
                    JSONObject()
                        .put("text", "مینی‌اپ")
                        .put("web_app", JSONObject().put("url", "https://shop.example.ir/miniapp"))
                )
            )
        )
        val sanitized = BaleInlineKeyboards.sanitizeMarkupForFeatureFlags(rawWithWebApp)
        assertNull("Markup containing only a web_app button must be stripped completely", sanitized)

        // setChatMenuButton must short-circuit with 0 HTTP requests
        val baleServer = MockWebServer()
        baleServer.start()
        try {
            val service = BaleBotService(
                baseUrl = baleServer.url("/").toString().trimEnd('/'),
                client = OkHttpClient()
            )
            val res = service.setChatMenuButton(testToken, "https://shop.example.ir/miniapp")
            assertTrue(res.isSuccess)
            assertEquals(false, res.getOrNull())
            assertEquals("setChatMenuButton must make 0 HTTP requests while MINI_APP_ENABLED=false", 0, baleServer.requestCount)
        } finally {
            baleServer.shutdown()
        }
    }

    // -------------------------------------------------------------------------
    // 2. Command text matching (emojis, no emojis, spaces, Arabic chars, custom)
    // -------------------------------------------------------------------------

    @Test
    fun commandMatcher_recognizesAllButtonsWithAndWithoutEmojiAndExtraSpaces() {
        // Default labels WITH emojis
        assertEquals(PersistentKeyboardCommand.Catalog, PersistentKeyboardCommandMatcher.match("📋 کاتالوگ"))
        assertEquals(PersistentKeyboardCommand.GiftAndSet, PersistentKeyboardCommandMatcher.match("🎁 هدیه و ست"))
        assertEquals(PersistentKeyboardCommand.CategoryBags, PersistentKeyboardCommandMatcher.match("👜 کیف"))
        assertEquals(PersistentKeyboardCommand.CategoryShoes, PersistentKeyboardCommandMatcher.match("👞 کفش"))
        assertEquals(PersistentKeyboardCommand.CategoryBelts, PersistentKeyboardCommandMatcher.match("🪢 کمربند و اکسسوری"))
        assertEquals(PersistentKeyboardCommand.MyOrders, PersistentKeyboardCommandMatcher.match("🛒 سفارش‌های من"))
        assertEquals(PersistentKeyboardCommand.Payment, PersistentKeyboardCommandMatcher.match("💳 پرداخت"))
        assertEquals(PersistentKeyboardCommand.VoiceToggle(false), PersistentKeyboardCommandMatcher.match("🔇 لغو پیام صوتی"))
        assertEquals(PersistentKeyboardCommand.VoiceToggle(true), PersistentKeyboardCommandMatcher.match("🔊 فعال‌سازی صوتی"))
        assertEquals(PersistentKeyboardCommand.MainMenu, PersistentKeyboardCommandMatcher.match("🏠 منوی اصلی"))

        // WITHOUT emojis and WITH extra whitespace, Arabic ي/ك, and ZWNJ variations
        assertEquals(PersistentKeyboardCommand.Catalog, PersistentKeyboardCommandMatcher.match("   کاتالوگ   "))
        assertEquals(PersistentKeyboardCommand.GiftAndSet, PersistentKeyboardCommandMatcher.match("  هديه   و   ست "))
        assertEquals(PersistentKeyboardCommand.CategoryBags, PersistentKeyboardCommandMatcher.match("  كيف "))
        assertEquals(PersistentKeyboardCommand.CategoryShoes, PersistentKeyboardCommandMatcher.match("كفش"))
        assertEquals(PersistentKeyboardCommand.CategoryBelts, PersistentKeyboardCommandMatcher.match("کمربند  و  اکسسوری"))
        assertEquals(PersistentKeyboardCommand.MyOrders, PersistentKeyboardCommandMatcher.match("سفارش های من"))
        assertEquals(PersistentKeyboardCommand.Payment, PersistentKeyboardCommandMatcher.match("  پرداخت  "))
        assertEquals(PersistentKeyboardCommand.VoiceToggle(false), PersistentKeyboardCommandMatcher.match("لغو   پیام   صوتی"))
        assertEquals(PersistentKeyboardCommand.VoiceToggle(true), PersistentKeyboardCommandMatcher.match("فعال سازی صوتی"))
        assertEquals(PersistentKeyboardCommand.VoiceToggle(true), PersistentKeyboardCommandMatcher.match("🔊 فعال‌سازی پیام صوتی"))
        assertEquals(PersistentKeyboardCommand.MainMenu, PersistentKeyboardCommandMatcher.match("منوی   اصلی"))

        // Normal customer sentences MUST NOT be hijacked as keyboard commands
        assertNull(PersistentKeyboardCommandMatcher.match("کیف اداری چرم برای محل کار می‌خوام"))
        assertNull(PersistentKeyboardCommandMatcher.match("قیمت کفش سایز ۴۲ چنده؟"))
        assertNull(PersistentKeyboardCommandMatcher.match("سلام، می‌خوام پرداخت رو فردا انجام بدم"))
        assertNull(PersistentKeyboardCommandMatcher.match("سفارش من کی می‌رسه تهران؟"))
    }

    @Test
    fun commandMatcher_supportsCustomEditedLabelsFromSettings() {
        val customConfig = PersistentKeyboardConfig()
            .updateButton(PersistentKeyboardAction.CATALOG) { it.copy(labelFa = "✨ ویترین چرم") }
            .updateButton(PersistentKeyboardAction.VOICE_TOGGLE) {
                it.copy(
                    labelFa = "🔕 قطع ویس",
                    secondaryLabelFa = "🔔 وصل ویس"
                )
            }

        assertEquals(
            PersistentKeyboardCommand.Catalog,
            PersistentKeyboardCommandMatcher.match("ویترین چرم", customConfig)
        )
        assertEquals(
            PersistentKeyboardCommand.VoiceToggle(false),
            PersistentKeyboardCommandMatcher.match("  🔕  قطع   ویس ", customConfig)
        )
        assertEquals(
            PersistentKeyboardCommand.VoiceToggle(true),
            PersistentKeyboardCommandMatcher.match("وصل ویس", customConfig)
        )

        // JSON round-trip preserves custom labels and order
        val reordered = customConfig.moveButton(PersistentKeyboardAction.PAYMENT, -1)
        val restored = PersistentKeyboardConfig.fromJson(reordered.toJson())
        assertEquals("✨ ویترین چرم", restored.buttonFor(PersistentKeyboardAction.CATALOG).labelFa)
        assertEquals("🔔 وصل ویس", restored.buttonFor(PersistentKeyboardAction.VOICE_TOGGLE).secondaryLabelFa)
        assertEquals(reordered.buildRows(true), restored.buildRows(true))
    }

    // -------------------------------------------------------------------------
    // 3. Dynamic voice label & OutboundGuard non-repeating keyboard
    // -------------------------------------------------------------------------

    @Test
    fun voiceLabel_switchesDynamically_andOutboundGuardSuppressesUnchangedKeyboard() {
        val config = PersistentKeyboardConfig()

        val activeMarkup = config.toReplyKeyboardMarkupJson(voiceEnabled = true)!!
        assertTrue(activeMarkup.getBoolean("resize_keyboard"))
        assertTrue(activeMarkup.getBoolean("is_persistent"))
        assertFalse(activeMarkup.getBoolean("one_time_keyboard"))
        assertEquals(4, activeMarkup.getJSONArray("keyboard").length())
        assertTrue(activeMarkup.toString().contains("🔇 لغو پیام صوتی"))
        assertFalse(activeMarkup.toString().contains("🔊 فعال‌سازی صوتی"))

        val mutedMarkup = config.toReplyKeyboardMarkupJson(voiceEnabled = false)!!
        assertTrue(mutedMarkup.toString().contains("🔊 فعال‌سازی صوتی"))
        assertFalse(mutedMarkup.toString().contains("🔇 لغو پیام صوتی"))

        // OutboundGuard tracks keyboard hash per chat
        val guard = OutboundGuard()
        val chatId = "chat_kb_guard"
        assertTrue("First keyboard send must be allowed", guard.shouldAttachReplyKeyboard(chatId, activeMarkup.toString()))
        guard.commitReplyKeyboardSent(chatId, activeMarkup.toString())

        assertFalse("Identical keyboard must NOT be re-sent", guard.shouldAttachReplyKeyboard(chatId, activeMarkup.toString()))
        assertTrue("Changed voice toggle label MUST trigger keyboard refresh", guard.shouldAttachReplyKeyboard(chatId, mutedMarkup.toString()))
        guard.commitReplyKeyboardSent(chatId, mutedMarkup.toString())
        assertFalse("Repeated muted keyboard must NOT be re-sent", guard.shouldAttachReplyKeyboard(chatId, mutedMarkup.toString()))

        guard.invalidateReplyKeyboard(chatId)
        assertTrue("Invalidation (e.g. /start) allows resending keyboard", guard.shouldAttachReplyKeyboard(chatId, mutedMarkup.toString()))
    }

    // -------------------------------------------------------------------------
    // 4. End-to-end BaleAutoResponderEngine routing (0 AI calls on keyboard taps)
    // -------------------------------------------------------------------------

    @Test
    fun autoResponder_routesAllPersistentKeyboardButtonsWithoutCallingAi() = runBlocking {
        val baleServer = MockWebServer()
        repeat(15) { idx ->
            baleServer.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"ok":true,"result":{"message_id":${700 + idx}}}""")
            )
        }
        baleServer.start()

        val aiServer = MockWebServer()
        // If AI is accidentally invoked, it would register in aiServer.requestCount
        aiServer.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"should_not_call_ai"}"""))
        aiServer.start()

        try {
            val baleService = BaleBotService(
                baseUrl = baleServer.url("/").toString().trimEnd('/'),
                retryBackoffBaseMs = 1L,
                client = OkHttpClient(),
                outboundGuard = OutboundGuard()
            )
            val gapClient = GapGptClient(httpClient = OkHttpClient(), enforcePublicHttpsHost = false)
            val aiRepo = LeatherAiRepository(gapGptClient = gapClient)
            val prefStore = ChatVoicePreferenceStore(db.chatPreferenceDao())
            val needStore = CustomerNeedProfileStore(db.customerNeedProfileDao())
            val orderStore = CustomerOrderStore(
                db.customerDao(),
                db.orderDao(),
                com.example.util.PiiEncryptor.forJvmTest()
            )
            val crmStore = CrmStore(context, db.botMessageDao())
            val shopRepo = OfflineFirstShopRepository(context, db)

            // Seed catalog & payment gateway in Room
            val sampleBag = LeatherProduct(
                id = "bag_1",
                title = "کیف اداری چرم گاوی کلاسیک",
                category = ProductCategory.BAGS_MEN.name,
                priceToman = 3_900_000L,
                stockCount = 5L,
                colors = "مشکی، عسلی"
            )
            val sampleShoe = LeatherProduct(
                id = "shoe_1",
                title = "کفش رسمی آکسفورد چرم",
                category = ProductCategory.SHOES_FORMAL.name,
                priceToman = 4_500_000L,
                stockCount = 4L,
                colors = "مشکی"
            )
            val sampleBelt = LeatherProduct(
                id = "belt_1",
                title = "کمربند چرم طبیعی دو رو",
                category = ProductCategory.BELTS.name,
                priceToman = 1_200_000L,
                stockCount = 8L
            )
            val products = listOf(sampleBag, sampleShoe, sampleBelt)
            shopRepo.createPaymentLink(
                PaymentLink(
                    id = "pay_zp",
                    title = "درگاه زرین‌پال",
                    gatewayType = GatewayType.ZARINPAL.name,
                    url = "https://zarinp.al/charmyar"
                )
            )

            val engine = BaleAutoResponderEngine(
                baleService = baleService,
                aiRepository = aiRepo,
                shopRepositoryProvider = { shopRepo },
                crmStore = crmStore,
                voiceAudioHelper = VoiceAudioHelper(context),
                chatVoicePreferenceStore = prefStore,
                customerNeedProfileStore = needStore,
                customerOrderStore = orderStore
            )
            val settings = BotSettings(
                botToken = testToken,
                shopName = "امپراطور چرم",
                aiAutoAssistEnabled = true,
                aiProvider = AiProvider.GAPGPT.name,
                gapGptApiKey = "sk-stage11-test",
                gapGptBaseUrl = aiServer.url("/v1").toString().trimEnd('/'),
                gapGptModel = "gpt-4o",
                autoVoiceReplyEnabled = false,
                ttsProvider = com.example.ai.TtsProvider.FIREBASE_GEMINI.name,
                needsDiscoveryEnabled = true,
                zarinpalManualUrl = "https://zarinp.al/charmyar"
            )
            val chatId = "chat_stage11_e2e"

            // A) /start sends persistent 4-row ReplyKeyboardMarkup (resize_keyboard=true, is_persistent=true)
            val startRes = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(1L, 10L, chatId, "علی", "ali", "/start"),
                settings = settings,
                rules = emptyList(),
                products = products,
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )
            assertTrue(startRes.textSent)
            val startReqJson = JSONObject(baleServer.takeRequest().body.readUtf8())
            val startMarkup = startReqJson.getJSONObject("reply_markup")
            assertTrue(startMarkup.getBoolean("resize_keyboard"))
            assertTrue(startMarkup.getBoolean("is_persistent"))
            assertEquals(4, startMarkup.getJSONArray("keyboard").length())
            assertTrue(startMarkup.toString().contains("🔇 لغو پیام صوتی"))
            assertFalse(startMarkup.toString().contains("web_app"))

            // B) Tapping "👜 کیف" shows bag catalog inline buttons + starts Stage 6 Needs Discovery WITHOUT asking product type
            val bagRes = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(2L, 11L, chatId, "علی", "ali", "👜 کیف"),
                settings = settings,
                rules = emptyList(),
                products = products,
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )
            assertTrue(bagRes.textSent)
            val bagCatalogJson = JSONObject(baleServer.takeRequest().body.readUtf8())
            assertTrue("Catalog message must list the bag product", bagCatalogJson.getString("text").contains(sampleBag.title))
            assertTrue("Inline product buttons must still exist", bagCatalogJson.getJSONObject("reply_markup").has("inline_keyboard"))
            val bagNeedJson = JSONObject(baleServer.takeRequest().body.readUtf8())
            assertTrue("Needs discovery question must include inline chips", bagNeedJson.getJSONObject("reply_markup").has("inline_keyboard"))
            assertEquals("کیف", needStore.get(chatId).productType)

            // C) Tapping "🎁 هدیه و ست" sets recipient = "هدیه" in Room need profile and asks next question
            val giftRes = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(3L, 12L, chatId, "علی", "ali", "هدیه و ست"),
                settings = settings,
                rules = emptyList(),
                products = products,
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )
            assertTrue(giftRes.textSent)
            val giftJson = JSONObject(baleServer.takeRequest().body.readUtf8())
            assertTrue(giftJson.getString("text").contains("هدیه"))
            assertTrue(giftJson.getJSONObject("reply_markup").has("inline_keyboard"))
            assertEquals("هدیه", needStore.get(chatId).recipient)

            // D) Tapping "💳 پرداخت" when NO open order exists tells customer to select a product first
            val noOrderPayRes = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(4L, 13L, chatId, "علی", "ali", "💳 پرداخت"),
                settings = settings,
                rules = emptyList(),
                products = products,
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )
            assertTrue(noOrderPayRes.textSent)
            val noOrderPayJson = JSONObject(baleServer.takeRequest().body.readUtf8())
            assertTrue(noOrderPayJson.getString("text").contains("محصول"))
            assertTrue(noOrderPayJson.getJSONObject("reply_markup").toString().contains("cat:0"))

            // E) Seed 2 orders for this chat in Room (1 shipped with postal tracking code + 1 unpaid)
            val customer = orderStore.getOrCreateCustomer(chatId = chatId, displayName = "علی رضایی", username = "ali")
            val shippedOrder = orderStore.createOrder(
                chatId = chatId,
                customer = customer,
                productId = sampleShoe.id,
                productTitle = sampleShoe.title,
                selectedColor = "مشکی",
                selectedSize = "42",
                quantity = 1,
                unitPriceToman = sampleShoe.priceToman,
                shippingAddress = ShippingAddress(
                    province = "تهران",
                    city = "تهران",
                    streetAddress = "ولیعصر",
                    plaque = "12",
                    postalCode = "1234567890"
                ),
                mobile = "09121234567",
                status = OrderEntity.STATUS_SHIPPED
            )
            val shippedEntity = db.orderDao().getById(shippedOrder.id)!!
            db.orderDao().upsert(shippedEntity.copy(trackingCode = "412345678901234567890123"))

            val unpaidOrder = orderStore.createOrder(
                chatId = chatId,
                customer = customer,
                productId = sampleBag.id,
                productTitle = sampleBag.title,
                selectedColor = "عسلی",
                selectedSize = "",
                quantity = 1,
                unitPriceToman = sampleBag.priceToman,
                shippingAddress = ShippingAddress(
                    province = "تهران",
                    city = "تهران",
                    streetAddress = "ولیعصر",
                    plaque = "12",
                    postalCode = "1234567890"
                ),
                mobile = "09121234567",
                status = OrderEntity.STATUS_CONFIRMED_AWAITING_PAYMENT
            )

            // Tapping "🛒 سفارش‌های من" shows order code, status, amount, tracking code + inline pay button for unpaid order
            val ordersRes = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(5L, 14L, chatId, "علی", "ali", "🛒 سفارش‌های من"),
                settings = settings,
                rules = emptyList(),
                products = products,
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )
            assertTrue(ordersRes.textSent)
            val ordersJson = JSONObject(baleServer.takeRequest().body.readUtf8())
            val ordersText = ordersJson.getString("text")
            assertTrue("Must show unpaid order code", ordersText.contains(unpaidOrder.orderCode))
            assertTrue("Must show shipped order code", ordersText.contains(shippedOrder.orderCode))
            assertTrue("Must show postal tracking code", ordersText.contains("412345678901234567890123"))
            assertTrue("Must show Persian status", ordersText.contains("در انتظار پرداخت"))
            assertTrue("Must show shipped status", ordersText.contains("ارسال‌شده"))
            val ordersMarkup = ordersJson.getJSONObject("reply_markup").toString()
            assertTrue("Unpaid order must have inline payord button", ordersMarkup.contains("payord:${unpaidOrder.orderCode.lowercase()}"))
            assertFalse("Shipped order must NOT have payord button", ordersMarkup.contains("payord:${shippedOrder.orderCode.lowercase()}"))

            // F) Tapping "💳 پرداخت" now opens payment gateway menu for the open unpaid order
            val payRes = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(6L, 15L, chatId, "علی", "ali", "پرداخت"),
                settings = settings,
                rules = emptyList(),
                products = products,
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )
            assertTrue(payRes.textSent)
            val payJson = JSONObject(baleServer.takeRequest().body.readUtf8())
            assertTrue("Payment menu must reference open order code", payJson.getString("text").contains(unpaidOrder.orderCode))
            assertTrue("Payment menu must expose gateway inline buttons", payJson.getJSONObject("reply_markup").toString().contains("zarinp.al"))

            // G) Tapping voice toggle flips preference & updates ReplyKeyboard label dynamically
            val muteRes = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(7L, 16L, chatId, "علی", "ali", "🔇 لغو پیام صوتی"),
                settings = settings,
                rules = emptyList(),
                products = products,
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )
            assertTrue(muteRes.textSent)
            assertFalse(prefStore.isVoiceEnabled(chatId))
            val muteJson = JSONObject(baleServer.takeRequest().body.readUtf8())
            assertTrue(muteJson.getJSONObject("reply_markup").toString().contains("🔊 فعال‌سازی صوتی"))

            val unmuteRes = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(8L, 17L, chatId, "علی", "ali", "🔊 فعال‌سازی صوتی"),
                settings = settings,
                rules = emptyList(),
                products = products,
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )
            assertTrue(unmuteRes.textSent)
            assertTrue(prefStore.isVoiceEnabled(chatId))
            val unmuteJson = JSONObject(baleServer.takeRequest().body.readUtf8())
            assertTrue(unmuteJson.getJSONObject("reply_markup").toString().contains("🔇 لغو پیام صوتی"))

            // Verify ZERO AI requests were made across all persistent keyboard taps!
            assertEquals("Persistent keyboard commands must NEVER be forwarded to AI", 0, aiServer.requestCount)
        } finally {
            baleServer.shutdown()
            aiServer.shutdown()
        }
    }
}
