package com.example.network

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.SecretCredentials
import com.example.data.local.SecretStore
import com.example.data.model.BaleBotCommandSpec
import com.example.data.model.BotSettings
import com.example.data.model.LeatherProduct
import com.example.data.remote.BaleApiResult
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleCallbackAction
import com.example.data.remote.BaleInlineKeyboards
import com.example.data.remote.MaskedBaleLoggingInterceptor
import com.example.util.BaleTokenValidator
import com.example.util.SecretMasker
import com.example.util.TokenValidationResult
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BaleBotServiceTest {

    private lateinit var server: MockWebServer
    private lateinit var service: BaleBotService
    private val capturedLogs = mutableListOf<String>()

    private val testToken = "987654321:SuperSecretBaleToken_XYZ12345"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        capturedLogs.clear()
        val interceptor = MaskedBaleLoggingInterceptor(
            enabled = true,
            logger = { line -> capturedLogs.add(line) }
        )
        service = BaleBotService(
            baseUrl = server.url("/").toString().trimEnd('/'),
            retryBackoffBaseMs = 1L,
            client = BaleBotService.defaultOkHttpClient(interceptor)
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `getMe parses profile and masks token in debug logs`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"ok":true,"result":{"id":55123,"first_name":"چرم‌یار","username":"charmyar_bot"}}""")
        )

        val result = service.getMe(testToken)
        assertTrue(result.isSuccess)
        val profile = result.getOrThrow()
        assertEquals(55123L, profile.id)
        assertEquals("چرم‌یار", profile.firstName)
        assertEquals("charmyar_bot", profile.username)

        val req = server.takeRequest()
        assertEquals("/bot$testToken/getMe", req.path)
        assertTrue(capturedLogs.isNotEmpty())
        assertTrue(
            "Raw bot token must NEVER appear in logs",
            capturedLogs.none { it.contains(testToken) }
        )
        assertTrue(capturedLogs.any { it.contains("/bot***MASKED***/getMe") })
    }

    @Test
    fun `getUpdatesBatch sends saved offset and parses messages and callback_query`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "ok": true,
                      "result": [
                        {
                          "update_id": 1001,
                          "message": {
                            "message_id": 10,
                            "date": 1730000000,
                            "chat": {"id": 445566},
                            "from": {"id": 445566, "first_name": "سارا", "last_name": "رضایی", "username": "sara_r"},
                            "text": "قیمت کیف چرم عسلی چنده؟"
                          }
                        },
                        {
                          "update_id": 1002,
                          "callback_query": {
                            "id": "cb_99",
                            "from": {"id": 445566, "first_name": "سارا", "username": "sara_r"},
                            "message": {"message_id": 11, "chat": {"id": 445566}},
                            "data": "cat:0"
                          }
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )

        val res = service.getUpdatesBatch(testToken, offset = 1000L, limit = 20)
        assertTrue(res is BaleApiResult.Success)
        val batch = (res as BaleApiResult.Success).data
        assertEquals(1, batch.messages.size)
        assertEquals("سارا رضایی", batch.messages.first().senderName)
        assertEquals("قیمت کیف چرم عسلی چنده؟", batch.messages.first().text)
        assertEquals(1, batch.callbackQueries.size)
        assertEquals("cb_99", batch.callbackQueries.first().id)
        assertEquals("cat:0", batch.callbackQueries.first().data)
        assertEquals(1003L, batch.nextOffset)

        val req = server.takeRequest()
        assertEquals("/bot$testToken/getUpdates", req.path)
        val bodyJson = JSONObject(req.body.readUtf8())
        assertEquals(1000L, bodyJson.getLong("offset"))
        assertEquals(20, bodyJson.getInt("limit"))
    }

    @Test
    fun `getFile and downloadFileBytes fetch binary payload without leaking token in logs`() = runBlocking {
        val sampleVoiceBytes = byteArrayOf(0x4F, 0x67, 0x67, 0x53, 0x01, 0x02, 0x03)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"ok":true,"result":{"file_id":"voice_123","file_path":"voice/customer_note.ogg"}}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(okio.Buffer().write(sampleVoiceBytes))
        )

        val downloaded = service.downloadFileBytes(testToken, "voice_123")
        assertTrue(downloaded is BaleApiResult.Success)
        assertArrayEquals(sampleVoiceBytes, (downloaded as BaleApiResult.Success).data)

        val req1 = server.takeRequest()
        val req2 = server.takeRequest()
        assertEquals("/bot$testToken/getFile", req1.path)
        assertEquals("/file/bot$testToken/voice/customer_note.ogg", req2.path)
        assertTrue(capturedLogs.none { it.contains(testToken) })
        assertTrue(capturedLogs.any { it.contains("/file/bot***MASKED***/voice/customer_note.ogg") })
    }

    @Test
    fun `sendMessage sendPhotoByUrl sendInvoice answerCallbackQuery work with InlineKeyboards`() = runBlocking {
        repeat(4) { idx ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"ok":true,"result":{"message_id":${200 + idx}}}""")
            )
        }

        val sendMsg = service.sendMessage(
            token = testToken,
            chatId = "12345",
            text = "خوش آمدید",
            replyMarkup = BaleInlineKeyboards.mainMenuKeyboard()
        )
        assertEquals(200L, sendMsg.getOrThrow())

        val prod = LeatherProduct(id = "bag_01", title = "کیف اداری چرم گاوی", priceToman = 3_500_000L)
        val sendPhoto = service.sendPhotoByUrl(
            token = testToken,
            chatId = "12345",
            photoUrl = "https://example.com/bag.jpg",
            caption = "کیف اداری",
            replyMarkup = BaleInlineKeyboards.productActionKeyboard(prod)
        )
        assertEquals(201L, sendPhoto.getOrThrow())

        val sendInv = service.sendInvoice(
            token = testToken,
            chatId = "12345",
            title = "فاکتور کیف اداری",
            description = "چرم طبیعی",
            payload = "inv_01",
            providerToken = "PROVIDER_SECRET_TOKEN_99",
            amountToman = 3_500_000L
        )
        assertEquals(202L, sendInv.getOrThrow())

        val answerCb = service.answerCallbackQuery(
            token = testToken,
            callbackQueryId = "cb_99",
            text = "باز شد"
        )
        assertTrue(answerCb.isSuccess)

        val msgBody = JSONObject(server.takeRequest().body.readUtf8())
        assertNotNull(msgBody.optJSONObject("reply_markup")?.optJSONArray("inline_keyboard"))

        val photoBody = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("https://example.com/bag.jpg", photoBody.getString("photo"))

        val invBody = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals(35_000_000L, invBody.getJSONArray("prices").getJSONObject(0).getLong("amount"))

        val cbBody = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("cb_99", cbBody.getString("callback_query_id"))
    }

    @Test
    fun `sendVoice and sendAudio upload multipart audio files`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempAudio = File(context.cacheDir, "test_sample.ogg").apply {
            writeBytes(byteArrayOf(0x4F, 0x67, 0x67, 0x53, 0x10, 0x20))
        }
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":301}}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":302}}"""))

            val voiceRes = service.sendVoice(testToken, "7788", tempAudio, caption = "مشاوره صوتی")
            val audioRes = service.sendAudio(testToken, "7788", tempAudio, caption = "فایل صوتی")
            assertEquals(301L, voiceRes.getOrThrow())
            assertEquals(302L, audioRes.getOrThrow())

            val req1 = server.takeRequest()
            val req2 = server.takeRequest()
            assertEquals("/bot$testToken/sendVoice", req1.path)
            assertEquals("/bot$testToken/sendAudio", req2.path)
            assertTrue(req1.getHeader("Content-Type")?.contains("multipart/form-data") == true)
            assertTrue(req2.getHeader("Content-Type")?.contains("multipart/form-data") == true)
        } finally {
            tempAudio.delete()
        }
    }

    @Test
    fun `bot profile commands chat info members count and deleteWebhook succeed`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":true}"""))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"ok":true,"result":{"id":-100123,"type":"channel","title":"گالری چرم","username":"charm_ch"}}""")
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":482}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":true}"""))

        assertTrue(service.setMyCommands(testToken, listOf(BaleBotCommandSpec("catalog", "کاتالوگ"))).isSuccess)
        assertTrue(service.setMyName(testToken, "چرم‌یار").isSuccess)
        assertTrue(service.setMyDescription(testToken, "فروشگاه تخصصی چرم طبیعی").isSuccess)
        assertTrue(service.setMyShortDescription(testToken, "چرم دست‌دوز").isSuccess)

        val chat = service.getChat(testToken, "@charm_ch").getOrThrow()
        assertEquals("گالری چرم", chat.title)
        assertEquals("channel", chat.type)

        val count = service.getChatMembersCount(testToken, "@charm_ch").getOrThrow()
        assertEquals(482, count)

        assertTrue(service.deleteWebhook(testToken).isSuccess)
    }

    @Test
    fun `retries transient HTTP 503 with backoff and succeeds on next attempt`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"ok":false,"description":"Service Unavailable"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"id":7,"first_name":"Recovered","username":"ok_bot"}}"""))

        val result = service.getMe(testToken)
        assertTrue(result.isSuccess)
        assertEquals("Recovered", result.getOrThrow().firstName)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `returns Persian error on 401 and 429 without leaking raw token`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody("""{"ok":false,"description":"Unauthorized for /bot$testToken/getMe"}""")
        )
        val unauthorized = service.getMeTyped(testToken)
        assertTrue(unauthorized is BaleApiResult.Error)
        val err401 = unauthorized as BaleApiResult.Error
        assertEquals(401, err401.httpCode)
        assertFalse(err401.isRetryable)
        assertTrue(err401.userMessageFa.contains("۴۰۱"))
        assertFalse(err401.userMessageFa.contains(testToken))

        repeat(3) {
            server.enqueue(MockResponse().setResponseCode(429).setBody("""{"ok":false,"description":"Too Many Requests"}"""))
        }
        val rateLimited = service.getMeTyped(testToken)
        assertTrue(rateLimited is BaleApiResult.Error)
        val err429 = rateLimited as BaleApiResult.Error
        assertEquals(429, err429.httpCode)
        assertTrue(err429.isRetryable)
        assertTrue(err429.userMessageFa.contains("۴۲۹"))
    }

    @Test
    fun `token validator secret store AES encryption and callback validation work properly`() {
        val rawWithNoise = "  https://tapi.bale.ai/bot۱۲۳۴۵۶۷۸:AbCdEfGhIj123456\n/getMe  "
        val validated = BaleTokenValidator.validate(rawWithNoise)
        assertTrue(validated is TokenValidationResult.Valid)
        assertEquals("12345678:AbCdEfGhIj123456", (validated as TokenValidationResult.Valid).sanitizedToken)

        val invalid = BaleTokenValidator.validate("not-a-valid-token")
        assertTrue(invalid is TokenValidationResult.Invalid)

        val masked = SecretMasker.sanitizeText(
            """GET https://tapi.bale.ai/bot$testToken/sendInvoice {"provider_token":"SECRET_999"}"""
        )
        assertFalse(masked.contains(testToken))
        assertFalse(masked.contains("SECRET_999"))

        // SecretStore AES-256-GCM encryption round-trip
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SecretStore(context)
        store.clearAll()
        store.save(
            SecretCredentials(
                botToken = "  $testToken \n",
                paymentProviderToken = "PAY_SECRET_777"
            )
        )
        assertTrue(store.isRawStoredValueEncrypted(SecretStore.KEY_BOT_TOKEN))
        assertTrue(store.isRawStoredValueEncrypted(SecretStore.KEY_PROVIDER_TOKEN))
        val rawStored = context.getSharedPreferences("charmyar_isolated_secrets", Context.MODE_PRIVATE)
            .getString(SecretStore.KEY_BOT_TOKEN, "")
            .orEmpty()
        assertFalse("Plaintext token must never be stored", rawStored.contains(testToken))
        val decrypted = store.readNow()
        assertEquals(testToken, decrypted.botToken)
        assertEquals("PAY_SECRET_777", decrypted.paymentProviderToken)
        store.clearAll()

        // InlineKeyboard callback_data validation
        assertTrue(BaleInlineKeyboards.parseCallbackData("cat:2") is BaleCallbackAction.OpenCatalogPage)
        assertTrue(BaleInlineKeyboards.parseCallbackData("ord:bag_01") is BaleCallbackAction.OrderProduct)
        assertTrue(BaleInlineKeyboards.parseCallbackData("pay:card:trk12") is BaleCallbackAction.SelectGateway)
        assertTrue(BaleInlineKeyboards.parseCallbackData("a".repeat(70)) is BaleCallbackAction.Invalid)
        assertTrue(BaleInlineKeyboards.parseCallbackData("ord:bad;drop table") is BaleCallbackAction.Invalid)

        val multiPay = BaleInlineKeyboards.multiGatewayPaymentKeyboard(
            settings = BotSettings(
                paymentProviderToken = "tok",
                snappPayUrl = "https://snapppay.ir/shop",
                torobPayUrl = "https://torobpay.ir/shop"
            ),
            trackingCode = "TRK-55"
        )
        assertTrue(multiPay.getJSONArray("inline_keyboard").length() >= 3)
    }
}
