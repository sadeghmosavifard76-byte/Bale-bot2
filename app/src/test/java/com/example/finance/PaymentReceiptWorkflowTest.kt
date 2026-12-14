package com.example.finance

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.GapGptClient
import com.example.ai.LeatherAiRepository
import com.example.data.local.ChatOrderStateStore
import com.example.data.local.ChatVoicePreferenceStore
import com.example.data.local.CrmStore
import com.example.data.local.CustomerOrderStore
import com.example.data.local.FinanceCrmFollowUpStore
import com.example.data.local.ShippingAddress
import com.example.data.local.VoiceAudioHelper
import com.example.data.local.database.CharmYarDatabase
import com.example.data.local.database.entities.ChatOrderStateEntity
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.local.database.entities.OrderEntity
import com.example.data.model.AiProvider
import com.example.data.model.BaleCallbackQuery
import com.example.data.model.BotSettings
import com.example.data.model.GatewayType
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleCallbackAction
import com.example.data.remote.BaleInlineKeyboards
import com.example.data.remote.OutboundGuard
import com.example.data.repository.OfflineFirstShopRepository
import com.example.service.BaleAutoResponderEngine
import com.example.util.PiiEncryptor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PaymentReceiptWorkflowTest {

    private lateinit var context: Context
    private lateinit var db: CharmYarDatabase
    private lateinit var baleServer: MockWebServer
    private lateinit var aiServer: MockWebServer
    private lateinit var baleService: BaleBotService
    private lateinit var aiRepo: LeatherAiRepository
    private lateinit var crmStore: CrmStore
    private lateinit var chatOrderStateStore: ChatOrderStateStore
    private lateinit var customerOrderStore: CustomerOrderStore
    private lateinit var financeStore: FinanceCrmFollowUpStore
    private lateinit var shopRepo: OfflineFirstShopRepository

    private val testToken = "998877:TestSecretReceiptToken_XYZ"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        baleServer = MockWebServer()
        baleServer.start()
        aiServer = MockWebServer()
        aiServer.start()

        baleService = BaleBotService(
            baseUrl = baleServer.url("/").toString().trimEnd('/'),
            retryBackoffBaseMs = 1L,
            client = OkHttpClient(),
            outboundGuard = OutboundGuard()
        )
        aiRepo = LeatherAiRepository(
            gapGptClient = GapGptClient(httpClient = OkHttpClient(), enforcePublicHttpsHost = false)
        )
        crmStore = CrmStore(context, db.botMessageDao())
        chatOrderStateStore = ChatOrderStateStore(db.chatOrderStateDao())
        customerOrderStore = CustomerOrderStore(
            customerDao = db.customerDao(),
            orderDao = db.orderDao(),
            encryptor = PiiEncryptor.forJvmTest()
        )
        financeStore = FinanceCrmFollowUpStore(
            financialEventDao = db.financialEventDao(),
            crmMetaDao = db.crmCustomerMetaDao(),
            followUpDao = db.followUpScheduleDao()
        )
        shopRepo = OfflineFirstShopRepository(context, db)
    }

    @After
    fun tearDown() {
        baleServer.shutdown()
        aiServer.shutdown()
        db.close()
    }

    private fun testSettings(): BotSettings = BotSettings(
        botToken = testToken,
        shopName = "امپراطور چرم",
        cardNumber = "6037991845128895",
        cardOwnerName = "موسوی",
        zarinpalManualUrl = "https://zarinp.al/charmyar",
        aiAutoAssistEnabled = true,
        aiProvider = AiProvider.GAPGPT.name,
        gapGptApiKey = "sk-test-receipt-key",
        gapGptBaseUrl = aiServer.url("/v1").toString().trimEnd('/'),
        gapGptModel = "gpt-4o"
    )

    private fun enqueueBaleOk(count: Int = 1) {
        repeat(count) { idx ->
            baleServer.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"ok":true,"result":{"message_id":${500 + idx}}}""")
            )
        }
    }

    @Test
    fun receiptInlineKeyboards_buildAndParsePaidAndCancelCallbacks() {
        val base = BaleInlineKeyboards.singleUrlButton("پرداخت آنلاین", "https://zarinp.al/charmyar")
        val withReceipt = BaleInlineKeyboards.appendReceiptActionButtons(base, "EC-1001-01")
        val raw = withReceipt.toString()

        assertTrue(raw.contains(BaleInlineKeyboards.BTN_PAID_SEND_RECEIPT))
        assertTrue(raw.contains(BaleInlineKeyboards.BTN_CANCEL_RECEIPT))
        assertTrue(raw.contains("rcpt:paid:ec-1001-01"))
        assertTrue(raw.contains("rcpt:cancel:ec-1001-01"))

        assertEquals(
            BaleCallbackAction.PaidSendReceipt("ec-1001-01"),
            BaleInlineKeyboards.parseCallbackData("rcpt:paid:ec-1001-01")
        )
        assertEquals(
            BaleCallbackAction.CancelReceipt("ec-1001-01"),
            BaleInlineKeyboards.parseCallbackData("rcpt:cancel:ec-1001-01")
        )
    }

    @Test
    fun selectGatewayAndCardDispatch_attachPaidAndCancelInlineButtons() = runBlocking {
        val engine = BaleAutoResponderEngine(
            baleService = baleService,
            aiRepository = aiRepo,
            shopRepositoryProvider = { shopRepo },
            crmStore = crmStore,
            voiceAudioHelper = VoiceAudioHelper(context),
            chatVoicePreferenceStore = ChatVoicePreferenceStore(db.chatPreferenceDao()),
            chatOrderStateStore = chatOrderStateStore,
            customerOrderStore = customerOrderStore,
            financeCrmFollowUpStore = financeStore
        )

        // 1) SelectGateway callback for card-to-card sends card info + receipt inline buttons
        // answerCallbackQuery + sendMessage
        enqueueBaleOk(2)
        val callbackHandled = engine.handleCallbackQuery(
            callback = BaleCallbackQuery(
                id = "cb_card_1",
                updateId = 10L,
                chatId = "chat_card_btn",
                senderName = "سارا",
                senderUsername = "sara",
                data = "pay:card:ec-1001-01",
                messageId = 100L
            ),
            settings = testSettings(),
            products = emptyList()
        )
        assertTrue(callbackHandled)
        // First request is answerCallbackQuery, second is sendMessage
        baleServer.takeRequest()
        val cardSendReq = JSONObject(baleServer.takeRequest().body.readUtf8())
        val markupStr = cardSendReq.getJSONObject("reply_markup").toString()
        assertTrue(markupStr.contains(BaleInlineKeyboards.BTN_PAID_SEND_RECEIPT))
        assertTrue(markupStr.contains(BaleInlineKeyboards.BTN_CANCEL_RECEIPT))
        assertTrue(markupStr.contains("rcpt:paid:ec-1001-01"))

        // 2) Direct customer message requesting card number also attaches receipt buttons
        enqueueBaleOk(1)
        val directOutcome = engine.handleIncomingMessage(
            incoming = IncomingBaleMessage(
                updateId = 11L,
                messageId = 201L,
                chatId = "chat_card_direct",
                senderName = "رضا",
                senderUsername = "reza",
                text = "شماره کارت بفرستید واریز کنم"
            ),
            settings = testSettings(),
            rules = emptyList(),
            products = emptyList(),
            trainingItems = emptyList(),
            autoRespondEnabled = true
        )
        assertTrue(directOutcome.repliedByRule)
        val directReq = JSONObject(baleServer.takeRequest().body.readUtf8())
        val directMarkup = directReq.getJSONObject("reply_markup").toString()
        assertTrue(directMarkup.contains(BaleInlineKeyboards.BTN_PAID_SEND_RECEIPT))
        assertTrue(directMarkup.contains(BaleInlineKeyboards.BTN_CANCEL_RECEIPT))
    }

    @Test
    fun receiptStateMachine_capturesNextPhotoDeterministicallyWithoutKeywordsOrAiAndAlertsManager() = runBlocking {
        // If AI is ever invoked during receipt submission, fail/count via aiServer.requestCount
        aiServer.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"ai_must_not_be_called"}"""))

        val chatId = "chat_rcpt_flow"
        val customer = customerOrderStore.getOrCreateCustomer(
            chatId = chatId,
            displayName = "مهسا کریمی",
            username = "mahsa"
        )
        val order = customerOrderStore.createOrder(
            chatId = chatId,
            customer = customer,
            productId = "prod_bag_1",
            productTitle = "کیف دوشی چرم طبیعی",
            selectedColor = "عسلی",
            selectedSize = "متوسط",
            quantity = 1,
            unitPriceToman = 2_850_000L,
            shippingAddress = ShippingAddress(
                province = "تهران",
                city = "تهران",
                streetAddress = "خیابان ولیعصر، کوچه بهار",
                plaque = "۱۲",
                unit = "۳",
                postalCode = "1987654321",
                deliveryNote = "تحویل عصر"
            ),
            mobile = "09121234567",
            deliveryNote = "تحویل عصر",
            paymentGateway = "کارت‌به‌کارت"
        )

        val alertedEvents = mutableListOf<FinancialEventEntity>()
        val engine = BaleAutoResponderEngine(
            baleService = baleService,
            aiRepository = aiRepo,
            shopRepositoryProvider = { shopRepo },
            crmStore = crmStore,
            voiceAudioHelper = VoiceAudioHelper(context),
            chatVoicePreferenceStore = ChatVoicePreferenceStore(db.chatPreferenceDao()),
            chatOrderStateStore = chatOrderStateStore,
            customerOrderStore = customerOrderStore,
            financeCrmFollowUpStore = financeStore,
            onReceiptSubmitted = { alertedEvents += it }
        )

        // Step 1: Customer taps «✅ واریز کردم، ارسال رسید»
        enqueueBaleOk(2) // answerCallbackQuery + sendMessage
        val entered = engine.handleCallbackQuery(
            callback = BaleCallbackQuery(
                id = "cb_paid",
                updateId = 20L,
                chatId = chatId,
                senderName = "مهسا کریمی",
                senderUsername = "mahsa",
                data = BaleInlineKeyboards.buildValidCallbackData("rcpt", "paid", order.orderCode),
                messageId = 200L
            ),
            settings = testSettings(),
            products = emptyList()
        )
        assertTrue(entered)
        val stateAfterTap = chatOrderStateStore.getState(chatId)
        assertEquals(ChatOrderStateEntity.STAGE_AWAITING_RECEIPT, stateAfterTap.stage)
        assertTrue(stateAfterTap.isAwaitingReceipt())
        assertTrue(stateAfterTap.pendingReceiptOrderCode().equals(order.orderCode, ignoreCase = true))
        baleServer.takeRequest() // answerCallbackQuery
        val promptReq = JSONObject(baleServer.takeRequest().body.readUtf8())
        assertTrue(promptReq.getString("text").contains("تصویر"))
        assertTrue(promptReq.getJSONObject("reply_markup").toString().contains(BaleInlineKeyboards.BTN_CANCEL_RECEIPT))

        // Step 2: Customer sends next photo with EMPTY caption (ZERO keywords!)
        // Enqueue getFile -> file download bytes -> sendMessage ack
        baleServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"ok":true,"result":{"file_id":"photo_file_99","file_path":"photos/rcpt_99.jpg"}}""")
        )
        baleServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("FAKE_JPEG_RECEIPT_BYTES")
        )
        enqueueBaleOk(1)

        val receiptOutcome = engine.handleIncomingMessage(
            incoming = IncomingBaleMessage(
                updateId = 21L,
                messageId = 301L,
                chatId = chatId,
                senderName = "مهسا کریمی",
                senderUsername = "mahsa",
                text = "", // NO keywords at all!
                photoFileId = "photo_file_99",
                photoDownloadUrl = "https://tapi.bale.ai/file/bot$testToken/photos/rcpt_99.jpg"
            ),
            settings = testSettings(),
            rules = emptyList(),
            products = emptyList(),
            trainingItems = emptyList(),
            autoRespondEnabled = true
        )

        assertTrue("Receipt must be handled deterministically by rule", receiptOutcome.repliedByRule)
        assertFalse("Receipt MUST NOT be handled by AI", receiptOutcome.repliedByAi)
        assertTrue("Customer confirmation must be sent", receiptOutcome.textSent)
        assertEquals("Zero HTTP requests may hit AI server", 0, aiServer.requestCount)

        // State must exit AWAITING_RECEIPT after capture
        val stateAfterReceipt = chatOrderStateStore.getState(chatId)
        assertFalse(stateAfterReceipt.isAwaitingReceipt())

        // Verify FinancialEventEntity persisted in Room
        val events = financeStore.getAllFinancialEventsOnce()
        assertEquals(1, events.size)
        val recorded = events.first()
        assertEquals(FinancialEventEntity.EVENT_RECEIPT_SUBMITTED, recorded.eventType)
        assertEquals(FinancialEventEntity.STATUS_AWAITING_RECEIPT_APPROVAL, recorded.financeStatus)
        assertEquals(customer.customerCode, recorded.customerCode)
        assertEquals(order.orderCode, recorded.orderCode)
        assertEquals(order.orderCode, recorded.trackingCode)
        assertEquals(2_850_000L, recorded.amountToman)
        assertEquals("کیف دوشی چرم طبیعی", recorded.productTitle)
        assertNotNull(recorded.receiptPhotoUrl)
        assertFalse("Bot token must NEVER be persisted in receiptPhotoUrl", recorded.receiptPhotoUrl.orEmpty().contains(testToken))

        // Verify manager notification callback fired
        assertEquals(1, alertedEvents.size)
        assertEquals(recorded.id, alertedEvents.first().id)

        // Verify Bale confirmation text sent to customer
        baleServer.takeRequest() // getFile
        baleServer.takeRequest() // file download
        val ackReq = JSONObject(baleServer.takeRequest().body.readUtf8())
        val ackText = ackReq.getString("text")
        assertTrue(ackText.contains("رسید دریافت شد و در حال بررسی است"))
        assertTrue(ackText.contains(customer.customerCode))
        assertTrue(ackText.contains(order.orderCode))

        // Verify outgoing ack is also saved in CRM so nothing is lost
        val crmMsgs = db.botMessageDao().observeAllMessages().first()
        assertTrue(crmMsgs.any { it.chatId == chatId && it.fromSeller && it.text.contains("رسید دریافت شد و در حال بررسی است") })
    }

    @Test
    fun cancelReceiptButton_clearsAwaitingStateAndPhotoOutsideStateIsNotCapturedAsReceipt() = runBlocking {
        val chatId = "chat_cancel_flow"
        val engine = BaleAutoResponderEngine(
            baleService = baleService,
            aiRepository = aiRepo,
            shopRepositoryProvider = { shopRepo },
            crmStore = crmStore,
            voiceAudioHelper = VoiceAudioHelper(context),
            chatVoicePreferenceStore = ChatVoicePreferenceStore(db.chatPreferenceDao()),
            chatOrderStateStore = chatOrderStateStore,
            customerOrderStore = customerOrderStore,
            financeCrmFollowUpStore = financeStore
        )

        // Enter AWAITING_RECEIPT
        chatOrderStateStore.enterAwaitingReceipt(chatId, "EC-1002-01")
        assertTrue(chatOrderStateStore.getState(chatId).isAwaitingReceipt())

        // Tap «❌ انصراف»
        enqueueBaleOk(2)
        val cancelled = engine.handleCallbackQuery(
            callback = BaleCallbackQuery(
                id = "cb_cancel",
                updateId = 30L,
                chatId = chatId,
                senderName = "امیر",
                senderUsername = "amir",
                data = BaleInlineKeyboards.buildValidCallbackData("rcpt", "cancel", "EC-1002-01"),
                messageId = 300L
            ),
            settings = testSettings(),
            products = emptyList()
        )
        assertTrue(cancelled)
        assertFalse("Cancel button must clear AWAITING_RECEIPT", chatOrderStateStore.getState(chatId).isAwaitingReceipt())

        // Now send a photo WITH the word "رسید" while NOT in AWAITING_RECEIPT -> must NOT be auto-captured as receipt!
        val photoOutcome = engine.handleIncomingMessage(
            incoming = IncomingBaleMessage(
                updateId = 31L,
                messageId = 401L,
                chatId = chatId,
                senderName = "امیر",
                senderUsername = "amir",
                text = "رسید",
                photoFileId = "photo_unrelated"
            ),
            settings = testSettings().copy(aiAutoAssistEnabled = false),
            rules = emptyList(),
            products = emptyList(),
            trainingItems = emptyList(),
            autoRespondEnabled = true
        )
        assertFalse("Photo outside AWAITING_RECEIPT must not trigger receipt capture rule", photoOutcome.repliedByRule)
        assertTrue("No RECEIPT_SUBMITTED event should be created without AWAITING_RECEIPT", financeStore.getAllFinancialEventsOnce().isEmpty())
    }

    @Test
    fun receiptReviewProcessor_approveMarksPaidAndNotifiesCustomer_rejectSendsReasonAndRetryButtons() = runBlocking {
        val chatId = "chat_review_flow"
        val customer = customerOrderStore.getOrCreateCustomer(chatId, "نیما رضایی", "nima")
        val order = customerOrderStore.createOrder(
            chatId = chatId,
            customer = customer,
            productId = "p_shoe",
            productTitle = "کفش چرم کلاسیک",
            selectedColor = "مشکی",
            selectedSize = "۴۲",
            quantity = 1,
            unitPriceToman = 4_200_000L,
            shippingAddress = ShippingAddress(province = "اصفهان", city = "اصفهان", streetAddress = "چهارباغ", plaque = "۵", postalCode = "8134567890"),
            mobile = "09131112233",
            paymentGateway = "کارت‌به‌کارت"
        )
        val paymentLink = PaymentLink(
            id = "pl_review_1",
            title = "لینک سفارش",
            gatewayType = GatewayType.CARD_TO_CARD.name,
            trackingCode = order.orderCode,
            customerChatId = chatId,
            status = PaymentStatus.PENDING.name
        )
        shopRepo.createPaymentLink(paymentLink)

        val processor = ReceiptReviewProcessor(
            financeCrmFollowUpStore = financeStore,
            customerOrderStore = customerOrderStore,
            shopRepository = shopRepo,
            baleService = baleService,
            crmStore = crmStore
        )

        // 1) Reject flow: blank reason fails; valid reason updates status & notifies customer with reason + retry buttons
        val receiptToReject = financeStore.recordFinancialEvent(
            chatId = chatId,
            customerCode = customer.customerCode,
            customerName = customer.fullName,
            orderCode = order.orderCode,
            productTitle = order.productTitle,
            amountToman = order.totalPriceToman,
            gatewayType = "کارت‌به‌کارت",
            trackingCode = order.orderCode,
            eventType = FinancialEventEntity.EVENT_RECEIPT_SUBMITTED,
            financeStatus = FinancialEventEntity.STATUS_AWAITING_RECEIPT_APPROVAL,
            receiptPhotoUrl = "photos/blurry.jpg",
            receiptFileId = "file_blurry"
        )

        val blankReject = processor.rejectReceiptWithReason(receiptToReject, "   ", testSettings())
        assertTrue("Blank rejection reason must fail validation", blankReject.isFailure)

        enqueueBaleOk(1)
        val rejectReason = "تصویر رسید تار است و شماره پیگیری خوانا نیست"
        val rejectedRes = processor.rejectReceiptWithReason(receiptToReject, rejectReason, testSettings())
        assertTrue(rejectedRes.isSuccess)
        val updatedRejected = financeStore.getAllFinancialEventsOnce().first { it.id == receiptToReject.id }
        assertEquals(FinancialEventEntity.STATUS_RECEIPT_REJECTED, updatedRejected.financeStatus)
        assertFalse(updatedRejected.receiptApproved)
        assertTrue(updatedRejected.note.contains(rejectReason))

        val rejectReq = JSONObject(baleServer.takeRequest().body.readUtf8())
        assertTrue(rejectReq.getString("text").contains(rejectReason))
        assertTrue(rejectReq.getJSONObject("reply_markup").toString().contains(BaleInlineKeyboards.BTN_PAID_SEND_RECEIPT))

        // 2) Approve flow: marks event PAID, logs PAYMENT_SUCCEEDED, marks order & paymentLink PAID, notifies customer
        val receiptToApprove = financeStore.recordFinancialEvent(
            chatId = chatId,
            customerCode = customer.customerCode,
            customerName = customer.fullName,
            orderCode = order.orderCode,
            productTitle = order.productTitle,
            amountToman = order.totalPriceToman,
            gatewayType = "کارت‌به‌کارت",
            trackingCode = order.orderCode,
            eventType = FinancialEventEntity.EVENT_RECEIPT_SUBMITTED,
            financeStatus = FinancialEventEntity.STATUS_AWAITING_RECEIPT_APPROVAL,
            receiptPhotoUrl = "photos/clear.jpg",
            receiptFileId = "file_clear"
        )

        enqueueBaleOk(1)
        val approvedRes = processor.approveReceiptAndMarkPaid(
            event = receiptToApprove,
            settings = testSettings(),
            orders = listOf(order),
            paymentLinks = listOf(paymentLink),
            notifyCustomerInBale = true
        )
        assertTrue(approvedRes.isSuccess)

        val allEvents = financeStore.getAllFinancialEventsOnce()
        val updatedApproved = allEvents.first { it.id == receiptToApprove.id }
        assertEquals(FinancialEventEntity.STATUS_PAID, updatedApproved.financeStatus)
        assertTrue(updatedApproved.receiptApproved)
        assertTrue(allEvents.any { it.eventType == FinancialEventEntity.EVENT_PAYMENT_SUCCEEDED && it.orderCode == order.orderCode })

        val updatedOrder = customerOrderStore.getOrdersForChat(chatId).first { it.id == order.id }
        assertEquals(OrderEntity.STATUS_PAID, updatedOrder.status)

        val updatedLink = shopRepo.observePaymentLinks().first().first { it.id == paymentLink.id }
        assertEquals(PaymentStatus.PAID.name, updatedLink.status)

        val approveReq = JSONObject(baleServer.takeRequest().body.readUtf8())
        val approveText = approveReq.getString("text")
        assertTrue(approveText.contains("تأیید شد"))
        assertTrue(approveText.contains(order.orderCode))
    }
}
