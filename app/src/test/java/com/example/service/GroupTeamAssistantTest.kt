package com.example.service

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CustomerOrderStore
import com.example.data.local.GroupBotMode
import com.example.data.local.GroupManagementStore
import com.example.data.local.KnowledgeBaseStore
import com.example.data.local.PendingGroupLearning
import com.example.data.local.ShippingAddress
import com.example.data.local.database.CharmYarDatabase
import com.example.data.local.database.entities.KnowledgeItemEntity
import com.example.data.local.database.entities.OrderEntity
import com.example.data.model.BotSettings
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.LeatherProduct
import com.example.data.remote.BaleApiResult
import com.example.data.remote.BaleBotService
import com.example.util.PiiEncryptor
import kotlinx.coroutines.runBlocking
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
import java.io.File
import java.net.URLDecoder
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GroupTeamAssistantTest {

    private lateinit var context: Context
    private lateinit var db: CharmYarDatabase
    private lateinit var customerOrderStore: CustomerOrderStore
    private lateinit var knowledgeBaseStore: KnowledgeBaseStore
    private lateinit var groupStoreFile: File
    private lateinit var groupStore: GroupManagementStore
    private lateinit var server: MockWebServer
    private lateinit var baleService: BaleBotService
    private lateinit var engine: BaleGroupAssistantEngine

    private val testToken = "123456:ABCDEF_group_assistant_token_987654"
    private val testSettings = BotSettings(
        botToken = testToken,
        botUsername = "charmyar_bot",
        botDisplayName = "چرم‌یار",
        shopName = "امپراطور چرم"
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        customerOrderStore = CustomerOrderStore(
            customerDao = db.customerDao(),
            orderDao = db.orderDao(),
            encryptor = PiiEncryptor.forJvmTest()
        )
        knowledgeBaseStore = KnowledgeBaseStore(
            folderDao = db.knowledgeFolderDao(),
            itemDao = db.knowledgeItemDao()
        )
        groupStoreFile = File(context.cacheDir, "group_store_test_${UUID.randomUUID()}.json")
        groupStore = GroupManagementStore(groupStoreFile)

        server = MockWebServer()
        server.start()
        baleService = BaleBotService(
            baseUrl = server.url("/").toString(),
            retryBackoffBaseMs = 5L
        )
        engine = BaleGroupAssistantEngine(
            baleService = baleService,
            groupStore = groupStore,
            customerOrderStore = customerOrderStore,
            knowledgeBaseStore = knowledgeBaseStore
        )
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
        runCatching { db.close() }
        runCatching { groupStoreFile.delete() }
    }

    private fun enqueueSendMessageOk(messageId: Long = 100L) {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"ok":true,"result":{"message_id":$messageId}}""")
        )
    }

    private fun takeSentMessageText(): String {
        val req = server.takeRequest()
        val rawBody = req.body.readUtf8()
        return runCatching {
            val obj = JSONObject(rawBody)
            obj.optString("text", rawBody)
        }.getOrDefault(rawBody)
    }

    @Test
    fun statsOnlyReturnedInAuthorizedTeamGroupAndContainZeroCustomerPii() = runBlocking {
        // Seed customer + orders containing sensitive customer PII
        val customer = customerOrderStore.getOrCreateCustomer(
            chatId = "77889900",
            displayName = "محمدرضا کریمی",
            username = "mkarimi_real"
        )
        val address = ShippingAddress(
            province = "تهران",
            city = "تهران",
            streetAddress = "خیابان ولیعصر نرسیده به ونک",
            plaque = "42",
            unit = "5",
            postalCode = "1435678901",
            deliveryNote = "تحویل به نگهبانی"
        )
        val savedCustomer = customerOrderStore.saveCustomer(
            customer.copy(
                fullName = "محمدرضا کریمی",
                mobile = "09123456789",
                landline = "02188776655",
                primaryAddress = address
            )
        )
        customerOrderStore.createOrder(
            chatId = "77889900",
            customer = savedCustomer,
            productId = "p1",
            productTitle = "کیف اداری چرم گاوی",
            selectedColor = "مشکی",
            selectedSize = "بزرگ",
            quantity = 2,
            unitPriceToman = 3_500_000L,
            shippingAddress = address,
            mobile = "09123456789",
            landline = "02188776655",
            status = OrderEntity.STATUS_PAID
        )
        customerOrderStore.createOrder(
            chatId = "77889900",
            customer = savedCustomer,
            productId = "p2",
            productTitle = "کمربند چرم طبیعی",
            selectedColor = "عسلی",
            selectedSize = "110",
            quantity = 1,
            unitPriceToman = 1_200_000L,
            shippingAddress = address,
            mobile = "09123456789",
            status = OrderEntity.STATUS_CONFIRMED_AWAITING_PAYMENT
        )

        val catalog = listOf(
            LeatherProduct(id = "p1", title = "کیف اداری چرم گاوی", priceToman = 3_500_000L, stockCount = 5L),
            LeatherProduct(id = "p2", title = "کمربند چرم طبیعی", priceToman = 1_200_000L, stockCount = 1L)
        )

        // 1. Authorized TEAM_ASSISTANT group
        groupStore.addOrUpdateGroupConfig(
            chatId = "-1001001",
            chatTitle = "تیم مدیریت چرم",
            mode = GroupBotMode.TEAM_ASSISTANT,
            isAuthorizedTeamGroup = true
        )
        // 2. Unauthorized group attempting TEAM_ASSISTANT must be coerced back to SELLER
        val coerced = groupStore.addOrUpdateGroupConfig(
            chatId = "-1002002",
            chatTitle = "گروه عمومی مشتریان",
            mode = GroupBotMode.TEAM_ASSISTANT,
            isAuthorizedTeamGroup = false
        )
        assertEquals(GroupBotMode.SELLER, coerced.mode)
        assertFalse(coerced.isEffectiveTeamAssistant())

        // 3. Explicit SELLER group
        groupStore.addOrUpdateGroupConfig(
            chatId = "-1003003",
            chatTitle = "گروه فروش",
            mode = GroupBotMode.SELLER,
            isAuthorizedTeamGroup = false
        )

        // --- A. Ask for stats in AUTHORIZED Team Assistant group ---
        enqueueSendMessageOk(101L)
        val authorizedMsg = IncomingBaleMessage(
            updateId = 1L,
            messageId = 101L,
            chatId = "-1001001",
            chatType = "supergroup",
            chatTitle = "تیم مدیریت چرم",
            senderUserId = "555001",
            senderName = "مدیر",
            senderUsername = "manager_1",
            mentions = listOf("@charmyar_bot"),
            text = "@charmyar_bot آمار فروش و پرفروش‌ها رو بفرست",
            dateEpochSeconds = 1_750_000_000L
        )
        val authDecision = engine.handleGroupMessage(
            incoming = authorizedMsg,
            settings = testSettings,
            products = catalog
        )
        assertTrue(authDecision is GroupMessageDecision.Handled)
        assertTrue((authDecision as GroupMessageDecision.Handled).outcome.textSent)

        val sentReport = takeSentMessageText()
        // Verify aggregate management numbers are present
        assertTrue("Report should include total order count", sentReport.contains("تعداد کل سفارش‌ها: 2"))
        assertTrue("Report should include top-selling product title", sentReport.contains("کیف اداری چرم گاوی"))
        assertTrue("Report should include revenue section", sentReport.contains("درآمد قطعی پرداخت‌شده"))

        // Verify STRICT ZERO customer PII in group message
        val forbiddenPii = listOf(
            "محمدرضا",
            "کریمی",
            "09123456789",
            "۰۹۱۲۳۴۵۶۷۸۹",
            "02188776655",
            "۰۲۱۸۸۷۷۶۶۵۵",
            "ولیعصر",
            "1435678901",
            "۱۴۳۵۶۷۸۹۰۱",
            "77889900",
            "mkarimi_real"
        )
        for (secret in forbiddenPii) {
            assertFalse("Group report MUST NOT expose customer PII ($secret): $sentReport", sentReport.contains(secret))
        }

        // --- B. Ask for stats in UNAUTHORIZED group (-1002002) with direct mention ---
        enqueueSendMessageOk(102L)
        val unauthorizedStatsMsg = IncomingBaleMessage(
            updateId = 2L,
            messageId = 102L,
            chatId = "-1002002",
            chatType = "supergroup",
            chatTitle = "گروه عمومی مشتریان",
            senderUserId = "999111",
            senderName = "کاربر",
            senderUsername = "user_999",
            mentions = listOf("@charmyar_bot"),
            text = "@charmyar_bot آمار فروش امروز چقدره؟",
            dateEpochSeconds = 1_750_000_010L
        )
        val unauthDecision = engine.handleGroupMessage(
            incoming = unauthorizedStatsMsg,
            settings = testSettings,
            products = catalog
        )
        assertTrue(unauthDecision is GroupMessageDecision.Handled)
        val unauthReply = takeSentMessageText()
        assertTrue("Unauthorized group must receive refusal", unauthReply.contains("دسترسی به آمار و داده‌های داخلی"))
        assertFalse("Unauthorized group must never receive order count", unauthReply.contains("تعداد کل سفارش"))
        assertFalse("Unauthorized group must never receive revenue", unauthReply.contains("درآمد قطعی"))
        assertFalse("Unauthorized group must never receive top-sellers", unauthReply.contains("پرفروش‌ترین محصولات"))

        // --- C. Ask for stats in SELLER group (-1003003) without mention -> silently blocked ---
        val sellerUnmentionedStats = IncomingBaleMessage(
            updateId = 3L,
            messageId = 103L,
            chatId = "-1003003",
            chatType = "group",
            chatTitle = "گروه فروش",
            senderUserId = "999222",
            senderName = "عضو گروه",
            senderUsername = "member_999",
            text = "آمار درآمد و فروش کل چنده؟",
            dateEpochSeconds = 1_750_000_020L
        )
        val sellerDecision = engine.handleGroupMessage(
            incoming = sellerUnmentionedStats,
            settings = testSettings,
            products = catalog
        )
        assertTrue("Stats query in SELLER group must be blocked, not forwarded to AI", sellerDecision is GroupMessageDecision.Handled)
        assertFalse((sellerDecision as GroupMessageDecision.Handled).outcome.textSent)
        assertEquals("No message should be sent for unmentioned stats query in SELLER group", 2, server.requestCount)
    }

    @Test
    fun onlyDefinedAdminsCanTeachAndKnowledgeItemSavesDateAndSource() = runBlocking {
        groupStore.addOrUpdateGroupConfig(
            chatId = "-1005005",
            chatTitle = "اتاق فرمان فروشگاه",
            mode = GroupBotMode.TEAM_ASSISTANT,
            isAuthorizedTeamGroup = true
        )
        groupStore.addAdmin(identifier = "555001", displayName = "مدیر اصلی")

        // 1. Non-admin attempts to teach -> rejected, KB stays empty
        enqueueSendMessageOk(201L)
        val nonAdminMsg = IncomingBaleMessage(
            updateId = 10L,
            messageId = 201L,
            chatId = "-1005005",
            chatType = "supergroup",
            chatTitle = "اتاق فرمان فروشگاه",
            senderUserId = "888888",
            senderName = "عضو عادی",
            senderUsername = "random_member",
            mentions = listOf("@charmyar_bot"),
            text = "@charmyar_bot آموزش: ارسال همه سفارش‌ها رایگان است",
            dateEpochSeconds = 1_750_000_100L
        )
        val nonAdminDecision = engine.handleGroupMessage(
            incoming = nonAdminMsg,
            settings = testSettings,
            products = emptyList()
        )
        assertTrue(nonAdminDecision is GroupMessageDecision.Handled)
        val nonAdminReply = takeSentMessageText()
        assertTrue(nonAdminReply.contains("تنها ادمین‌های تعریف‌شده"))
        assertTrue("Non-admin teaching must not write to Knowledge Base", knowledgeBaseStore.getAllItemsOnce().isEmpty())

        // 2. Defined admin teaches with accidental PII -> accepted, PII scrubbed, saved with date + source
        enqueueSendMessageOk(202L)
        val adminMsg = IncomingBaleMessage(
            updateId = 11L,
            messageId = 202L,
            chatId = "-1005005",
            chatType = "supergroup",
            chatTitle = "اتاق فرمان فروشگاه",
            senderUserId = "555001",
            senderName = "مدیر اصلی",
            senderUsername = "boss_admin",
            mentions = listOf("@charmyar_bot"),
            text = "@charmyar_bot آموزش: سفارش‌های بالای ۵ میلیون تومان ارسال رایگان دارند (هماهنگی با شماره 09120001122 ممنوع است)",
            dateEpochSeconds = 1_750_000_200L
        )
        val adminDecision = engine.handleGroupMessage(
            incoming = adminMsg,
            settings = testSettings,
            products = emptyList(),
            nowMs = 1_750_000_200_000L
        )
        assertTrue(adminDecision is GroupMessageDecision.Handled)
        val adminReply = takeSentMessageText()
        assertTrue(adminReply.contains("با موفقیت در پایگاه دانش ثبت شد"))

        val kbItems = knowledgeBaseStore.getAllItemsOnce()
        assertEquals(1, kbItems.size)
        val saved = kbItems.first()
        assertEquals(KnowledgeItemEntity.SOURCE_GROUP_ADMIN_TEACH, saved.sourceType)
        assertTrue("Saved knowledge must preserve rule text", saved.content.contains("ارسال رایگان"))
        assertTrue("Saved knowledge must record Jalali date", saved.content.contains("تاریخ ثبت:"))
        assertTrue("Saved knowledge must record source group", saved.content.contains("منبع:"))
        assertTrue("Saved knowledge must record source group title", saved.content.contains("اتاق فرمان فروشگاه"))
        assertFalse("Saved knowledge must scrub mobile numbers", saved.content.contains("09120001122"))
    }

    @Test
    fun groupConversationLearningRequiresSwitchPiiScrubbingAndManagerApproval() = runBlocking {
        // Group authorized as TEAM_ASSISTANT, learning switch OFF by default
        groupStore.addOrUpdateGroupConfig(
            chatId = "-1006006",
            chatTitle = "گروه پشتیبانی چرم",
            mode = GroupBotMode.TEAM_ASSISTANT,
            isAuthorizedTeamGroup = true,
            conversationLearningEnabled = false
        )

        val informativeChat = IncomingBaleMessage(
            updateId = 20L,
            messageId = 301L,
            chatId = "-1006006",
            chatType = "supergroup",
            chatTitle = "گروه پشتیبانی چرم",
            senderUserId = "444111",
            senderName = "پشتیبان",
            senderUsername = "support_1",
            text = "نکته مهم درباره ارسال تیپاکس و بسته‌بندی چرم برای آقای حسینی با شماره 09351112233 به آدرس: شیراز خیابان زند پلاک 10 ارسال دو روزه است",
            dateEpochSeconds = 1_750_000_300L
        )

        // 1. Switch OFF -> nothing captured
        engine.handleGroupMessage(
            incoming = informativeChat,
            settings = testSettings,
            products = emptyList(),
            nowMs = 1_750_000_300_000L
        )
        assertTrue("Learning must remain empty while switch is OFF", groupStore.pendingLearnings.value.isEmpty())
        assertTrue(knowledgeBaseStore.getAllItemsOnce().isEmpty())

        // 2. Flip switch ON -> PII scrubbed before pending queue, still NOT in KnowledgeBase until manager approves
        groupStore.setGroupConversationLearning("-1006006", true)
        engine.handleGroupMessage(
            incoming = informativeChat.copy(updateId = 21L),
            settings = testSettings,
            products = emptyList(),
            nowMs = 1_750_000_400_000L
        )

        val pendingList = groupStore.pendingLearnings.value
        assertEquals(1, pendingList.size)
        val draft = pendingList.first()
        assertEquals(PendingGroupLearning.STATUS_PENDING, draft.status)
        assertFalse("Pending draft must scrub mobile before storage", draft.scrubbedContent.contains("09351112233"))
        assertFalse("Pending draft must scrub customer honorific/name", draft.scrubbedContent.contains("آقای حسینی"))
        assertFalse("Pending draft must scrub street address", draft.scrubbedContent.contains("خیابان زند"))
        assertTrue("Pending draft must retain domain insight", draft.scrubbedContent.contains("تیپاکس"))
        assertTrue("KnowledgeBase must stay empty until manager approves", knowledgeBaseStore.getAllItemsOnce().isEmpty())

        // 3. Manager approves -> enters Room KnowledgeBase with date + source + zero PII
        val approved = engine.approvePendingLearning(
            learningId = draft.id,
            nowMs = 1_750_000_500_000L
        )
        assertNotNull(approved)
        assertEquals(KnowledgeItemEntity.SOURCE_GROUP_LEARNED, approved!!.sourceType)
        assertTrue(approved.content.contains("تاریخ ثبت:"))
        assertTrue(approved.content.contains("منبع:"))
        assertTrue(approved.content.contains("گروه پشتیبانی چرم"))
        assertFalse(approved.content.contains("09351112233"))
        assertFalse(approved.content.contains("حسینی"))

        val storedKb = knowledgeBaseStore.getAllItemsOnce()
        assertEquals(1, storedKb.size)
        assertEquals(
            PendingGroupLearning.STATUS_APPROVED,
            groupStore.pendingLearnings.value.first { it.id == draft.id }.status
        )
    }

    @Test
    fun baleBotServiceParsesMyChatMemberGroupMetadataAndMentions() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "ok": true,
                      "result": [
                        {
                          "update_id": 5001,
                          "my_chat_member": {
                            "chat": {"id": -100777, "type": "supergroup", "title": "گروه تیم فروش"},
                            "from": {"id": 111222, "is_bot": false, "first_name": "مدیر"},
                            "date": 1750001000,
                            "old_chat_member": {"status": "left"},
                            "new_chat_member": {"status": "administrator"}
                          }
                        },
                        {
                          "update_id": 5002,
                          "message": {
                            "message_id": 88,
                            "date": 1750001005,
                            "from": {"id": 555001, "is_bot": false, "first_name": "سارا", "username": "sara_mgr"},
                            "chat": {"id": -100777, "type": "supergroup", "title": "گروه تیم فروش"},
                            "text": "@charmyar_bot آمار فروش",
                            "entities": [
                              {"type": "mention", "offset": 0, "length": 13}
                            ],
                            "reply_to_message": {
                              "message_id": 87,
                              "from": {"id": 999000, "is_bot": true, "username": "charmyar_bot"}
                            }
                          }
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )

        val res = baleService.getUpdatesBatch(testToken)
        assertTrue(res is BaleApiResult.Success)
        val batch = (res as BaleApiResult.Success).data

        // Check allowed_updates POST body includes my_chat_member
        val recordedReq = server.takeRequest()
        val reqBody = recordedReq.body.readUtf8()
        val decodedPath = URLDecoder.decode(recordedReq.path.orEmpty(), "UTF-8")
        assertTrue(
            "allowed_updates must request my_chat_member (body=$reqBody, path=$decodedPath)",
            reqBody.contains("my_chat_member") || decodedPath.contains("my_chat_member")
        )

        // Verify my_chat_member parsed cleanly
        assertEquals(1, batch.myChatMemberUpdates.size)
        val memberUpd = batch.myChatMemberUpdates.first()
        assertEquals("-100777", memberUpd.chatId)
        assertEquals("supergroup", memberUpd.chatType)
        assertEquals("گروه تیم فروش", memberUpd.chatTitle)
        assertEquals("left", memberUpd.oldStatus)
        assertEquals("administrator", memberUpd.newStatus)
        assertTrue(memberUpd.isGroupChat())

        // Verify supergroup message parsed with senderUserId, mentions, and reply_to_message
        assertEquals(1, batch.messages.size)
        val msg = batch.messages.first()
        assertTrue(msg.isGroupChat())
        assertEquals("-100777", msg.chatId)
        assertEquals("555001", msg.senderUserId)
        assertEquals("sara_mgr", msg.senderUsername)
        assertTrue(msg.mentions.any { it.equals("@charmyar_bot", ignoreCase = true) })
        assertTrue(msg.isReplyToBot)
    }
}
