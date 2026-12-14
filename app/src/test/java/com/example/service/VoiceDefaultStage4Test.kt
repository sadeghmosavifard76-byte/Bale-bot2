package com.example.service

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.GapGptClient
import com.example.ai.LeatherAiRepository
import com.example.ai.TtsProvider
import com.example.ai.VoiceDispatchLogEntry
import com.example.data.local.ChatVoicePreferenceStore
import com.example.data.local.CrmStore
import com.example.data.local.VoiceAudioHelper
import com.example.data.local.database.CharmYarDatabase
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
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VoiceDefaultStage4Test {

    private lateinit var context: Context
    private lateinit var db: CharmYarDatabase
    private val testToken = "123456:Stage4ValidBotToken_999"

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

    private fun fakeOggOpusBytes(): ByteArray {
        val bytes = ByteArray(1024) { (it % 251).toByte() }
        bytes[0] = 'O'.code.toByte()
        bytes[1] = 'g'.code.toByte()
        bytes[2] = 'g'.code.toByte()
        bytes[3] = 'S'.code.toByte()
        return bytes
    }

    private fun chatCompletionBody(replyText: String, voiceScript: String): String =
        """
        {
          "choices": [{
            "message": {
              "content": ${JSONObject.quote(
                  JSONObject()
                      .put("replyText", replyText)
                      .put("sendProductPhoto", false)
                      .put("matchedProductId", JSONObject.NULL)
                      .put("sendVoiceReply", false)
                      .put("voiceScript", voiceScript)
                      .put("suggestPayment", false)
                      .put("requestedGateway", JSONObject.NULL)
                      .put("extractedInsight", "استعلام محصول چرم")
                      .toString()
              )}
            }
          }]
        }
        """.trimIndent()

    @Test
    fun chatVoicePreferenceStore_defaultsToTrueAndPersistsPerChatIdInRoom() = runBlocking {
        val store1 = ChatVoicePreferenceStore(db.chatPreferenceDao())
        assertTrue("New chatId must default to voiceEnabled = true", store1.isVoiceEnabled("chat_A"))
        assertTrue("Another new chatId must default to voiceEnabled = true", store1.isVoiceEnabled("chat_B"))

        store1.setVoiceEnabled("chat_A", false)
        assertFalse(store1.isVoiceEnabled("chat_A"))
        assertTrue("Disabling chat_A must not affect chat_B", store1.isVoiceEnabled("chat_B"))

        // Fresh store instance reading directly from Room verifies persistence
        val store2 = ChatVoicePreferenceStore(db.chatPreferenceDao())
        assertFalse(store2.isVoiceEnabled("chat_A"))
        assertTrue(store2.isVoiceEnabled("chat_B"))

        val toggledBack = store2.toggleVoiceEnabled("chat_A")
        assertTrue(toggledBack)
        assertTrue(db.chatPreferenceDao().getVoiceEnabledOrNull("chat_A") == true)
    }

    @Test
    fun defaultAiReply_sendsTextPlusExactlyOneVoice_withoutOnDemandButton_andWithPersistentToggle() = runBlocking {
        val baleServer = MockWebServer()
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":101}}"""))
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":102}}"""))
        baleServer.start()

        val aiServer = MockWebServer()
        aiServer.enqueue(
            MockResponse().setResponseCode(200).setBody(
                chatCompletionBody(
                    replyText = "سلام! کیف دوشی چرم طبیعی موجود است.",
                    voiceScript = "سلام، کیف دوشی چرم طبیعی با تضمین اصالت موجود است."
                )
            )
        )
        aiServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "audio/ogg")
                .setBody(Buffer().write(fakeOggOpusBytes()))
        )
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
            val crmStore = CrmStore(context, db.botMessageDao())
            val shopRepo = OfflineFirstShopRepository(context, db)
            val voiceLogs = mutableListOf<VoiceDispatchLogEntry>()

            val engine = BaleAutoResponderEngine(
                baleService = baleService,
                aiRepository = aiRepo,
                shopRepositoryProvider = { shopRepo },
                crmStore = crmStore,
                voiceAudioHelper = VoiceAudioHelper(context),
                onVoiceLog = { voiceLogs.add(it) },
                chatVoicePreferenceStore = prefStore
            )

            // Even if sendVoiceReply=false from AI, Stage 4 defaults every chat to text + 1 voice
            val settings = BotSettings(
                botToken = testToken,
                shopName = "امپراطور چرم",
                aiAutoAssistEnabled = true,
                aiProvider = AiProvider.GAPGPT.name,
                gapGptApiKey = "sk-stage4-test",
                gapGptBaseUrl = aiServer.url("/v1").toString().trimEnd('/'),
                gapGptModel = "gpt-4o",
                ttsProvider = TtsProvider.OPENAI_COMPATIBLE.name,
                ttsModel = "gpt-4o-mini-tts",
                ttsVoiceName = "coral",
                ttsAllowFallback = false
            )

            val outcome = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(
                    updateId = 101L,
                    messageId = 201L,
                    chatId = "chat_default_voice",
                    senderName = "زهرا",
                    senderUsername = "zahra",
                    text = "کیف چرم دوشی دارید؟"
                ),
                settings = settings,
                rules = emptyList(),
                products = emptyList(),
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )

            assertTrue(outcome.textSent)
            assertTrue(outcome.repliedByAi)
            assertEquals("Bale must receive exactly 1 text + 1 voice", 2, baleServer.requestCount)

            val textReq = baleServer.takeRequest()
            assertTrue(textReq.path!!.endsWith("/sendMessage"))
            val textJson = JSONObject(textReq.body.readUtf8())
            val markupStr = textJson.optJSONObject("reply_markup")?.toString().orEmpty()
            assertFalse("Must NOT show on-demand 'دریافت پاسخ صوتی' button", markupStr.contains("دریافت پاسخ صوتی"))
            assertFalse("Must NOT attach voc: callback under auto-voiced message", markupStr.contains("voc:"))
            assertTrue("Must include persistent '🔇 لغو پیام صوتی' button", markupStr.contains(BaleInlineKeyboards.BTN_DISABLE_VOICE))

            val voiceReq = baleServer.takeRequest()
            assertTrue("Second request must be sendVoice", voiceReq.path!!.endsWith("/sendVoice"))
            val voiceBodyStr = voiceReq.body.readUtf8()
            // Stage 11: ReplyKeyboard was already sent on the text message with the same voice state,
            // so OutboundGuard suppresses repeating it under the voice message.
            assertFalse("Unchanged ReplyKeyboard must NOT be redundantly repeated on voice message", voiceBodyStr.contains("reply_markup"))

            assertEquals(1, voiceLogs.size)
            assertTrue(voiceLogs.first().success)
        } finally {
            baleServer.shutdown()
            aiServer.shutdown()
        }
    }

    @Test
    fun voiceToggle_viaReplyKeyboardAndInlineCallback_disablesThenReEnablesVoiceWithConfirmations() = runBlocking {
        val baleServer = MockWebServer()
        // 1) Mute confirmation, 2) Text-only AI reply (NO voice!), 3) Unmute confirmation, 4) AI text, 5) AI voice
        repeat(5) { idx ->
            baleServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":${300 + idx}}}"""))
        }
        // 6) answerCallbackQuery + 7) Inline toggle confirmation
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":true}"""))
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":306}}"""))
        baleServer.start()

        val aiServer = MockWebServer()
        // AI reply #1 (while muted -> NO TTS request!)
        aiServer.enqueue(
            MockResponse().setResponseCode(200).setBody(
                chatCompletionBody("بله، کفش چرم سایز ۴۲ موجود است.", "بله، کفش چرم سایز ۴۲ موجود است.")
            )
        )
        // AI reply #2 (after unmuting -> 1 chat + 1 TTS)
        aiServer.enqueue(
            MockResponse().setResponseCode(200).setBody(
                chatCompletionBody("رنگ عسلی هم موجود است.", "رنگ عسلی هم موجود است.")
            )
        )
        aiServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "audio/ogg")
                .setBody(Buffer().write(fakeOggOpusBytes()))
        )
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
            val crmStore = CrmStore(context, db.botMessageDao())
            val shopRepo = OfflineFirstShopRepository(context, db)
            val engine = BaleAutoResponderEngine(
                baleService = baleService,
                aiRepository = aiRepo,
                shopRepositoryProvider = { shopRepo },
                crmStore = crmStore,
                voiceAudioHelper = VoiceAudioHelper(context),
                chatVoicePreferenceStore = prefStore
            )
            val settings = BotSettings(
                botToken = testToken,
                shopName = "امپراطور چرم",
                aiAutoAssistEnabled = true,
                aiProvider = AiProvider.GAPGPT.name,
                gapGptApiKey = "sk-stage4-toggle",
                gapGptBaseUrl = aiServer.url("/v1").toString().trimEnd('/'),
                gapGptModel = "gpt-4o",
                ttsProvider = TtsProvider.OPENAI_COMPATIBLE.name,
                ttsModel = "gpt-4o-mini-tts",
                ttsVoiceName = "coral"
            )
            val chatId = "chat_toggle_1"

            // Step 1: User taps ReplyKeyboard "🔇 لغو پیام صوتی"
            val muteOutcome = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(1L, 11L, chatId, "سارا", "sara", BaleInlineKeyboards.BTN_DISABLE_VOICE),
                settings = settings,
                rules = emptyList(),
                products = emptyList(),
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )
            assertTrue(muteOutcome.textSent)
            assertFalse("Room preference must be saved as false", prefStore.isVoiceEnabled(chatId))
            val muteConfirmJson = JSONObject(baleServer.takeRequest().body.readUtf8())
            assertTrue(muteConfirmJson.getString("text").contains("لغو شد"))
            assertTrue(muteConfirmJson.getJSONObject("reply_markup").toString().contains(BaleInlineKeyboards.BTN_ENABLE_VOICE))

            // Step 2: While muted, customer asks a question -> ONLY text sent (0 voice calls)
            val mutedReply = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(2L, 12L, chatId, "سارا", "sara", "کفش سایز ۴۲ دارید؟"),
                settings = settings,
                rules = emptyList(),
                products = emptyList(),
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )
            assertTrue(mutedReply.textSent)
            assertEquals("Only 1 AI chat call and 0 TTS calls while muted", 1, aiServer.requestCount)
            val mutedMsgReq = baleServer.takeRequest()
            assertTrue(mutedMsgReq.path!!.endsWith("/sendMessage"))
            val mutedMsgJson = JSONObject(mutedMsgReq.body.readUtf8())
            // Stage 11: Mute confirmation in Step 1 already updated the persistent ReplyKeyboard to BTN_ENABLE_VOICE,
            // so OutboundGuard suppresses repeating the identical ReplyKeyboard under this message.
            assertFalse("Unchanged ReplyKeyboard must NOT repeat under subsequent message", mutedMsgJson.has("reply_markup"))

            // Step 3: User taps ReplyKeyboard "🔊 فعال‌سازی پیام صوتی"
            val unmuteOutcome = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(3L, 13L, chatId, "سارا", "sara", BaleInlineKeyboards.BTN_ENABLE_VOICE),
                settings = settings,
                rules = emptyList(),
                products = emptyList(),
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )
            assertTrue(unmuteOutcome.textSent)
            assertTrue("Room preference must be saved as true", prefStore.isVoiceEnabled(chatId))
            val unmuteConfirmJson = JSONObject(baleServer.takeRequest().body.readUtf8())
            assertTrue(unmuteConfirmJson.getString("text").contains("فعال شد"))
            assertTrue(unmuteConfirmJson.getJSONObject("reply_markup").toString().contains(BaleInlineKeyboards.BTN_DISABLE_VOICE))

            // Step 4: Now unmuted -> next question sends text + 1 voice
            val activeReply = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(4L, 14L, chatId, "سارا", "sara", "رنگ عسلی هم دارید؟"),
                settings = settings,
                rules = emptyList(),
                products = emptyList(),
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )
            assertTrue(activeReply.textSent)
            assertTrue(baleServer.takeRequest().path!!.endsWith("/sendMessage"))
            assertTrue(baleServer.takeRequest().path!!.endsWith("/sendVoice"))
            assertEquals("Total AI calls: 2 chat + 1 TTS", 3, aiServer.requestCount)

            // Step 5: Inline callback vpref:toggle flips true -> false again (even within dedupe window!)
            assertEquals(BaleCallbackAction.ToggleVoicePreference, BaleInlineKeyboards.parseCallbackData("vpref:toggle"))
            val cbHandled = engine.handleCallbackQuery(
                callback = BaleCallbackQuery(
                    id = "cb_toggle_1",
                    updateId = 5L,
                    chatId = chatId,
                    senderName = "سارا",
                    senderUsername = "sara",
                    data = BaleInlineKeyboards.CALLBACK_TOGGLE_VOICE,
                    messageId = 304L
                ),
                settings = settings,
                products = emptyList()
            )
            assertTrue(cbHandled)
            assertFalse("Inline toggle callback must flip voiceEnabled to false", prefStore.isVoiceEnabled(chatId))
            assertTrue(baleServer.takeRequest().path!!.endsWith("/answerCallbackQuery"))
            val cbConfirmReq = baleServer.takeRequest()
            assertTrue(cbConfirmReq.path!!.endsWith("/sendMessage"))
            assertTrue(JSONObject(cbConfirmReq.body.readUtf8()).getString("text").contains("لغو شد"))
        } finally {
            baleServer.shutdown()
            aiServer.shutdown()
        }
    }

    @Test
    fun requestVoiceReplyCallback_cachesSynthesizedVoiceAndNeverResendsDuplicate() = runBlocking {
        val baleServer = MockWebServer()
        // Tap 1 (chat1): answerCallbackQuery + sendVoice
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":true}"""))
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":401}}"""))
        // Tap 2 (chat1, same replyKey): ONLY answerCallbackQuery (NO sendVoice!)
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":true}"""))
        // Tap 3 (chat2, same text): answerCallbackQuery + sendVoice (reusing cached TTS audio -> 0 new TTS API call!)
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":true}"""))
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":402}}"""))
        baleServer.start()

        val aiServer = MockWebServer()
        // Only ONE TTS response enqueued — proves cache is reused and never synthesized twice!
        aiServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "audio/ogg")
                .setBody(Buffer().write(fakeOggOpusBytes()))
        )
        aiServer.start()

        try {
            val baleService = BaleBotService(
                baseUrl = baleServer.url("/").toString().trimEnd('/'),
                retryBackoffBaseMs = 1L,
                client = OkHttpClient(),
                outboundGuard = OutboundGuard()
            )
            val gapClient = GapGptClient(httpClient = OkHttpClient(), enforcePublicHttpsHost = false)
            val engine = BaleAutoResponderEngine(
                baleService = baleService,
                aiRepository = LeatherAiRepository(gapGptClient = gapClient),
                shopRepositoryProvider = { OfflineFirstShopRepository(context, db) },
                crmStore = CrmStore(context, db.botMessageDao()),
                voiceAudioHelper = VoiceAudioHelper(context),
                chatVoicePreferenceStore = ChatVoicePreferenceStore(db.chatPreferenceDao())
            )
            val settings = BotSettings(
                botToken = testToken,
                shopName = "امپراطور چرم",
                aiProvider = AiProvider.GAPGPT.name,
                gapGptApiKey = "sk-cache-test",
                gapGptBaseUrl = aiServer.url("/v1").toString().trimEnd('/'),
                ttsProvider = TtsProvider.OPENAI_COMPATIBLE.name,
                ttsModel = "gpt-4o-mini-tts",
                ttsVoiceName = "coral"
            )
            val sharedText = "کیف اداری چرم گاوی با دو سال گارانتی موجود است."

            // Tap 1: synthesizes once and sends once
            assertTrue(
                engine.handleCallbackQuery(
                    BaleCallbackQuery("cb1", 10L, "chat_1", "علی", "ali", "voc:rk_1", 90L, sharedText),
                    settings,
                    emptyList()
                )
            )
            // Tap 2 (same chat + same replyKey): must NOT re-synthesize or re-send!
            assertTrue(
                engine.handleCallbackQuery(
                    BaleCallbackQuery("cb2", 11L, "chat_1", "علی", "ali", "voc:rk_1", 90L, sharedText),
                    settings,
                    emptyList()
                )
            )
            // Tap 3 (different chat, same text): reuses cached synthesized file without calling TTS again!
            assertTrue(
                engine.handleCallbackQuery(
                    BaleCallbackQuery("cb3", 12L, "chat_2", "رضا", "reza", "voc:rk_2", 91L, sharedText),
                    settings,
                    emptyList()
                )
            )

            assertEquals("TTS API must be called ONLY ONCE across all 3 taps", 1, aiServer.requestCount)
            assertEquals("Bale receives 3 answerCallbackQuery + 2 sendVoice = 5 requests", 5, baleServer.requestCount)
        } finally {
            baleServer.shutdown()
            aiServer.shutdown()
        }
    }

    @Test
    fun incomingCustomerVoice_isAlwaysTranscribedAndUnderstood_forAiAndDirectGateways() = runBlocking {
        val baleServer = MockWebServer()
        // Voice download for message #1 (AI): getFile + file bytes download + sendMessage + sendVoice
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"file_path":"voice/cust1.ogg"}}"""))
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(fakeOggOpusBytes())))
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":501}}"""))
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":502}}"""))

        // Voice download for message #2 (Direct SnappPay intent via voice!): getFile + file bytes + sendMessage + sendVoice
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"file_path":"voice/cust2.ogg"}}"""))
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(fakeOggOpusBytes())))
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":503}}"""))
        baleServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":504}}"""))
        baleServer.start()

        val aiServer = MockWebServer()
        // Msg #1: 1) /audio/transcriptions -> Persian text, 2) /chat/completions -> AI reply, 3) /audio/speech -> OGG
        aiServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"text":"سلام، کیف دوشی زنانه چرم بزی قیمتش چنده؟"}"""))
        aiServer.enqueue(
            MockResponse().setResponseCode(200).setBody(
                chatCompletionBody(
                    replyText = "سلام! کیف دوشی زنانه چرم بزی چهار میلیون و دویست و پنجاه هزار تومان است.",
                    voiceScript = "سلام، کیف دوشی زنانه چرم بزی چهار میلیون و دویست و پنجاه هزار تومان است."
                )
            )
        )
        aiServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "audio/ogg")
                .setBody(Buffer().write(fakeOggOpusBytes()))
        )
        // Msg #2: 4) /audio/transcriptions -> SnappPay intent, 5) /audio/speech -> OGG gateway voice summary
        aiServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"text":"می‌خوام با اسنپ پرداخت کنم"}"""))
        aiServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "audio/ogg")
                .setBody(Buffer().write(fakeOggOpusBytes()))
        )
        aiServer.start()

        try {
            val baleService = BaleBotService(
                baseUrl = baleServer.url("/").toString().trimEnd('/'),
                retryBackoffBaseMs = 1L,
                client = OkHttpClient(),
                outboundGuard = OutboundGuard()
            )
            val gapClient = GapGptClient(httpClient = OkHttpClient(), enforcePublicHttpsHost = false)
            val engine = BaleAutoResponderEngine(
                baleService = baleService,
                aiRepository = LeatherAiRepository(gapGptClient = gapClient),
                shopRepositoryProvider = { OfflineFirstShopRepository(context, db) },
                crmStore = CrmStore(context, db.botMessageDao()),
                voiceAudioHelper = VoiceAudioHelper(context),
                chatVoicePreferenceStore = ChatVoicePreferenceStore(db.chatPreferenceDao())
            )
            val settings = BotSettings(
                botToken = testToken,
                shopName = "امپراطور چرم",
                aiAutoAssistEnabled = true,
                aiProvider = AiProvider.GAPGPT.name,
                gapGptApiKey = "sk-voice-stt-test",
                gapGptBaseUrl = aiServer.url("/v1").toString().trimEnd('/'),
                gapGptModel = "gpt-4o",
                ttsProvider = TtsProvider.OPENAI_COMPATIBLE.name,
                ttsModel = "gpt-4o-mini-tts",
                ttsVoiceName = "coral",
                snappPayUrl = "snapppay.ir/emperor"
            )
            val paymentLinks = listOf(
                PaymentLink(
                    id = "pl_1",
                    title = "اسنپ‌پی",
                    gatewayType = GatewayType.SNAPP_PAY.name,
                    url = "snapppay.ir/emperor",
                    status = PaymentStatus.PENDING.name
                )
            )

            // Message #1: Customer sends voice note asking about goat leather bag
            val aiOutcome = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(
                    updateId = 701L,
                    messageId = 801L,
                    chatId = "chat_voice_in_1",
                    senderName = "مریم",
                    senderUsername = "maryam",
                    text = "[پیام صوتی مشتری (4 ثانیه)]",
                    voiceFileId = "bale_voice_id_1",
                    voiceDurationSec = 4
                ),
                settings = settings,
                rules = emptyList(),
                products = emptyList(),
                trainingItems = emptyList(),
                autoRespondEnabled = true,
                paymentLinks = paymentLinks
            )
            assertTrue(aiOutcome.textSent)
            assertTrue(aiOutcome.repliedByAi)
            assertEquals(
                "Updated incoming message must store real Persian transcript",
                "سلام، کیف دوشی زنانه چرم بزی قیمتش چنده؟",
                aiOutcome.updatedMessage.text
            )

            val sttReq1 = aiServer.takeRequest()
            assertTrue("First AI call must be /audio/transcriptions", sttReq1.path!!.endsWith("/audio/transcriptions"))
            val chatReq1 = aiServer.takeRequest()
            assertTrue(chatReq1.path!!.endsWith("/chat/completions"))
            assertTrue(
                "Chat prompt must contain transcribed Persian speech",
                chatReq1.body.readUtf8().contains("کیف دوشی زنانه چرم بزی")
            )
            val ttsReq1 = aiServer.takeRequest()
            assertTrue(ttsReq1.path!!.endsWith("/audio/speech"))

            // Message #2: Customer sends voice note requesting SnappPay -> transcribed & routed directly!
            val gwOutcome = engine.handleIncomingMessage(
                incoming = IncomingBaleMessage(
                    updateId = 702L,
                    messageId = 802L,
                    chatId = "chat_voice_in_2",
                    senderName = "حسین",
                    senderUsername = "hossein",
                    text = "[پیام صوتی مشتری (2 ثانیه)]",
                    voiceFileId = "bale_voice_id_2",
                    voiceDurationSec = 2
                ),
                settings = settings,
                rules = emptyList(),
                products = emptyList(),
                trainingItems = emptyList(),
                autoRespondEnabled = true,
                paymentLinks = paymentLinks
            )
            assertTrue(gwOutcome.textSent)
            assertTrue(gwOutcome.repliedByRule)
            assertEquals("می‌خوام با اسنپ پرداخت کنم", gwOutcome.updatedMessage.text)
            assertTrue(gwOutcome.updatedMessage.matchedRuleTitle.orEmpty().contains("اسنپ"))

            val sttReq2 = aiServer.takeRequest()
            assertTrue(sttReq2.path!!.endsWith("/audio/transcriptions"))
            val ttsReq2 = aiServer.takeRequest()
            assertTrue(ttsReq2.path!!.endsWith("/audio/speech"))
        } finally {
            baleServer.shutdown()
            aiServer.shutdown()
        }
    }
}
