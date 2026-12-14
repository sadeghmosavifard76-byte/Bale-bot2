package com.example.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.LeatherAiRepository
import com.example.data.local.CrmStore
import com.example.data.local.VoiceAudioHelper
import com.example.data.local.database.CharmYarDatabase
import com.example.data.model.BaleCallbackQuery
import com.example.data.model.BotSettings
import com.example.data.model.LeatherProduct
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleInlineKeyboards
import com.example.data.remote.OutboundChannel
import com.example.data.remote.OutboundDecision
import com.example.data.remote.OutboundGuard
import com.example.data.repository.OfflineFirstShopRepository
import com.example.service.BaleAutoResponderEngine
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OutboundGuardTest {

    private lateinit var server: MockWebServer
    private lateinit var context: Context
    private val testToken = "123456789:TestSecretToken_ABCDEF987654"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun buildKey_isDeterministicPerChatAndContent_andSharesAudioScope() {
        val guard = OutboundGuard()
        val k1 = guard.buildKey("chat_1", OutboundChannel.TEXT, "سلام  خوش آمدید")
        val k2 = guard.buildKey("chat_1", OutboundChannel.TEXT, "سلام خوش آمدید")
        val kDifferentChat = guard.buildKey("chat_2", OutboundChannel.TEXT, "سلام خوش آمدید")
        val kDifferentContent = guard.buildKey("chat_1", OutboundChannel.TEXT, "قیمت کیف چنده؟")
        val kVoice = guard.buildKey("chat_1", OutboundChannel.VOICE, "audio_sha_123")
        val kAudio = guard.buildKey("chat_1", OutboundChannel.AUDIO, "audio_sha_123")

        assertEquals(k1, k2)
        assertNotEquals(k1, kDifferentChat)
        assertNotEquals(k1, kDifferentContent)
        assertEquals(kVoice, kAudio)
    }

    @Test
    fun evaluate_blocksDuplicateWithin10Minutes_andAllowsAfterWindowExpires() {
        var nowMs = 1_000_000L
        val guard = OutboundGuard(
            dedupeWindowMs = OutboundGuard.DEFAULT_DEDUPE_WINDOW_MS,
            clockMs = { nowMs }
        )

        val d1 = guard.evaluate("chat_50", OutboundChannel.TEXT, "سلام مشتری عزیز")
        assertTrue(d1 is OutboundDecision.AllowSend)
        val key = (d1 as OutboundDecision.AllowSend).key

        // While in-flight, duplicate is immediately skipped
        val dInFlight = guard.evaluate("chat_50", OutboundChannel.TEXT, "سلام مشتری عزیز")
        assertTrue(dInFlight is OutboundDecision.SkipDuplicate)

        guard.commitSuccess(key, "chat_50", messageId = 777L)

        // 9 minutes later -> still blocked
        nowMs += 9L * 60_000L
        val dBlocked = guard.evaluate("chat_50", OutboundChannel.TEXT, "سلام مشتری عزیز")
        assertTrue(dBlocked is OutboundDecision.SkipDuplicate)
        assertEquals(777L, (dBlocked as OutboundDecision.SkipDuplicate).existingMessageId)

        // Different chat -> allowed immediately
        val dOtherChat = guard.evaluate("chat_99", OutboundChannel.TEXT, "سلام مشتری عزیز")
        assertTrue(dOtherChat is OutboundDecision.AllowSend)

        // Past 10 minutes -> allowed again
        nowMs += 2L * 60_000L
        val dAllowedAgain = guard.evaluate("chat_50", OutboundChannel.TEXT, "سلام مشتری عزیز")
        assertTrue(dAllowedAgain is OutboundDecision.AllowSend)
    }

    @Test
    fun repeatedMenu_usesEditMessageTextInPlaceInsteadOfSendingNewMessage() = runBlocking {
        val guard = OutboundGuard()
        val service = BaleBotService(
            baseUrl = server.url("/").toString().trimEnd('/'),
            retryBackoffBaseMs = 1L,
            outboundGuard = guard
        )

        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"ok":true,"result":{"message_id":401}}""")
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"ok":true,"result":{"message_id":401}}""")
        )

        // 1st menu send -> /sendMessage
        val firstRes = service.sendMessage(
            token = testToken,
            chatId = "chat_menu",
            text = "منوی صفحه ۱",
            replyMarkup = BaleInlineKeyboards.mainMenuKeyboard(),
            menuTag = "MAIN_MENU"
        )
        assertTrue(firstRes.isSuccess)
        assertEquals(401L, firstRes.getOrNull())
        assertEquals(401L, guard.getLastMenuMessageId("chat_menu"))

        // 2nd menu send (different page/text) -> /editMessageText on message_id=401
        val secondRes = service.sendMessage(
            token = testToken,
            chatId = "chat_menu",
            text = "منوی صفحه ۲",
            replyMarkup = BaleInlineKeyboards.mainMenuKeyboard(),
            menuTag = "CATALOG_MENU"
        )
        assertTrue(secondRes.isSuccess)
        assertEquals(401L, secondRes.getOrNull())

        val req1 = server.takeRequest()
        val req2 = server.takeRequest()
        assertTrue(req1.path!!.endsWith("/sendMessage"))
        assertTrue(req2.path!!.endsWith("/editMessageText"))
        val req2Json = JSONObject(req2.body.readUtf8())
        assertEquals(401L, req2Json.getLong("message_id"))
        assertEquals("منوی صفحه ۲", req2Json.getString("text"))
    }

    @Test
    fun sendMessage_duplicateWithin10Minutes_isSkippedWithoutNetworkCall() = runBlocking {
        val guard = OutboundGuard()
        val service = BaleBotService(
            baseUrl = server.url("/").toString().trimEnd('/'),
            retryBackoffBaseMs = 1L,
            outboundGuard = guard
        )

        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"ok":true,"result":{"message_id":512}}""")
        )

        val first = service.sendMessage(testToken, "chat_dup", "پاسخ ثابت فروشگاه")
        val second = service.sendMessage(testToken, "chat_dup", "پاسخ ثابت فروشگاه")

        assertTrue(first.isSuccess)
        assertTrue(second.isSuccess)
        assertEquals(512L, second.getOrNull())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun sendVoiceFile_onlyFallsBackToSendAudioOnDefinitiveFormatRejection_neverOnAmbiguousError() = runBlocking {
        val tempAudio = File(context.cacheDir, "guard_voice_test_${System.nanoTime()}.ogg").apply {
            writeBytes(ByteArray(64) { (it + 7).toByte() })
        }
        try {
            // Case A: HTTP 400 structured rejection -> safely falls back to sendAudio (only 1 delivered)
            val serviceA = BaleBotService(
                baseUrl = server.url("/").toString().trimEnd('/'),
                retryBackoffBaseMs = 1L,
                outboundGuard = OutboundGuard()
            )
            server.enqueue(
                MockResponse().setResponseCode(400)
                    .setBody("""{"ok":false,"error_code":400,"description":"Bad Request: VOICE_MESSAGES_FORBIDDEN"}""")
            )
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setBody("""{"ok":true,"result":{"message_id":801}}""")
            )

            val resA = serviceA.sendVoiceFile(testToken, "chat_v1", tempAudio, caption = "ویس تست")
            assertTrue(resA.isSuccess)
            assertEquals(801L, resA.getOrNull())
            assertTrue(server.takeRequest().path!!.endsWith("/sendVoice"))
            assertTrue(server.takeRequest().path!!.endsWith("/sendAudio"))

            // Case B: HTTP 500 ambiguous error -> must NOT fall back to sendAudio (avoid sending both!)
            val serviceB = BaleBotService(
                baseUrl = server.url("/").toString().trimEnd('/'),
                retryBackoffBaseMs = 1L,
                outboundGuard = OutboundGuard()
            )
            server.enqueue(
                MockResponse().setResponseCode(500)
                    .setBody("Internal Server Error")
            )

            val resB = serviceB.sendVoiceFile(testToken, "chat_v2", tempAudio, caption = "ویس تست")
            assertTrue(resB.isFailure)
            assertEquals(3, server.requestCount) // only 1 request for Case B (no sendAudio!)
            assertTrue(server.takeRequest().path!!.endsWith("/sendVoice"))
        } finally {
            tempAudio.delete()
        }
    }

    @Test
    fun handleCallbackQuery_answersCallbackOnceFirst_andSelectGatewaySendsCardOnlyNotPaymentMenu() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val service = BaleBotService(
                baseUrl = server.url("/").toString().trimEnd('/'),
                retryBackoffBaseMs = 1L,
                outboundGuard = OutboundGuard()
            )
            val crmStore = CrmStore(context, db.botMessageDao())
            val repo = OfflineFirstShopRepository(context, db)
            val engine = BaleAutoResponderEngine(
                baleService = service,
                aiRepository = LeatherAiRepository(),
                shopRepositoryProvider = { repo },
                crmStore = crmStore,
                voiceAudioHelper = VoiceAudioHelper(context),
                appContext = context
            )

            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":true}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":902}}"""))

            val testCard = "6037991122334455"
            val settings = BotSettings(
                botToken = testToken,
                shopName = "امپراطور چرم",
                cardNumber = testCard,
                cardOwnerName = "رضا چرمی"
            )
            val product = LeatherProduct(
                id = "prod_oxford_42",
                title = "کفش آکسفورد چرم گاوی",
                priceToman = 4_800_000L
            )
            val cb = BaleCallbackQuery(
                updateId = 5001L,
                id = "cbq_card_1",
                chatId = "770011",
                messageId = 310L,
                senderName = "حسین",
                senderUsername = "hossein",
                data = "pay:card:prod_oxford_42"
            )

            val handled = engine.handleCallbackQuery(cb, settings, listOf(product))
            assertTrue(handled)
            assertEquals(2, server.requestCount)

            // 1st request MUST be answerCallbackQuery (called once, first)
            val firstReq = server.takeRequest()
            assertTrue(firstReq.path!!.endsWith("/answerCallbackQuery"))
            val firstJson = JSONObject(firstReq.body.readUtf8())
            assertEquals("cbq_card_1", firstJson.getString("callback_query_id"))

            // 2nd request MUST be dedicated card-to-card response (NOT the payment menu again)
            val secondReq = server.takeRequest()
            assertTrue(secondReq.path!!.endsWith("/sendMessage"))
            val secondJson = JSONObject(secondReq.body.readUtf8())
            val sentText = secondJson.getString("text")
            assertTrue(sentText.contains(testCard))
            assertTrue(sentText.contains("رضا چرمی"))
            val replyMarkup = secondJson.optJSONObject("reply_markup")
            val markupStr = replyMarkup?.toString().orEmpty()
            assertFalse("Must NOT resend multi-gateway inline menu!", markupStr.contains("pay:card:") || markupStr.contains("pay:bale:"))
            assertTrue("Must attach post-payment receipt inline buttons", markupStr.contains("rcpt:paid:") && markupStr.contains("rcpt:cancel:"))

            // Stored CRM log must mask the raw bank card digits
            val storedText = crmStore.threads.value.firstOrNull { it.chatId == "770011" }?.messages?.lastOrNull()?.text.orEmpty()
            assertFalse(storedText.contains(testCard))
        } finally {
            db.close()
        }
    }
}
