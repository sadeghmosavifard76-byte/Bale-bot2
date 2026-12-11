package com.example.ai

import com.example.data.model.AiProvider
import com.example.data.model.LeatherProduct
import com.example.data.remote.BaleApiResult
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleCallbackAction
import com.example.data.remote.BaleInlineKeyboards
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VoiceAndImageSupportTest {

    @Test
    fun appendVoiceReplyButton_createsAndAppendsValidVocCallback() {
        val single = BaleInlineKeyboards.appendVoiceReplyButton(null, "k123")
        val singleRows = single.getJSONArray("inline_keyboard")
        assertEquals(1, singleRows.length())
        val btn = singleRows.getJSONArray(0).getJSONObject(0)
        assertEquals("🔊 دریافت پاسخ صوتی", btn.getString("text"))
        assertEquals("voc:k123", btn.getString("callback_data"))

        val action = BaleInlineKeyboards.parseCallbackData(btn.getString("callback_data"))
        assertEquals(BaleCallbackAction.RequestVoiceReply("k123"), action)

        val product = LeatherProduct(id = "prod42", title = "کیف چرم گاوی", priceToman = 2_500_000L)
        val existing = BaleInlineKeyboards.productActionKeyboard(product)
        val existingRowCount = existing.getJSONArray("inline_keyboard").length()
        val appended = BaleInlineKeyboards.appendVoiceReplyButton(existing, "p42_99")
        val appendedRows = appended.getJSONArray("inline_keyboard")
        assertEquals(existingRowCount + 1, appendedRows.length())
        assertEquals(
            "voc:p42_99",
            appendedRows.getJSONArray(existingRowCount).getJSONObject(0).getString("callback_data")
        )
    }

    @Test
    fun getUpdatesBatch_extractsCallbackQueryMessageText() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "ok": true,
                      "result": [
                        {
                          "update_id": 9001,
                          "callback_query": {
                            "id": "cb_77",
                            "from": { "id": 112233, "first_name": "سعید", "username": "saeed_leather" },
                            "message": {
                              "message_id": 55,
                              "chat": { "id": 112233, "type": "private" },
                              "text": "کیف اداری چرم گاوی مدل دیبا قیمت ۳٬۹۰۰٬۰۰۰ تومان موجود است."
                            },
                            "data": "voc:abc_1"
                          }
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )
        server.start()
        try {
            val service = BaleBotService(
                baseUrl = server.url("/").toString().removeSuffix("/"),
                retryBackoffBaseMs = 1L,
                client = OkHttpClient()
            )
            val result = service.getUpdatesBatch("123456:valid_test_token_12345")
            assertTrue(result is BaleApiResult.Success)
            val batch = (result as BaleApiResult.Success).data
            assertEquals(1, batch.callbackQueries.size)
            val cb = batch.callbackQueries.first()
            assertEquals("voc:abc_1", cb.data)
            assertEquals("کیف اداری چرم گاوی مدل دیبا قیمت ۳٬۹۰۰٬۰۰۰ تومان موجود است.", cb.messageText)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun wrapPcm16ToWav_buildsValidRiffWaveHeader() {
        val pcm = ByteArray(100) { (it % 127).toByte() }
        val (wavBytes, ext) = LeatherAiRepository.normalizeAudioOutput(pcm, "audio/L16;codec=pcm;rate=24000")
        assertEquals("wav", ext)
        assertEquals(144, wavBytes.size)
        assertEquals("RIFF", String(wavBytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wavBytes, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wavBytes, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(wavBytes, 36, 4, Charsets.US_ASCII))
    }

    @Test
    fun gapGptClient_generateSpeechMp3_fallsBackToTts1AndReturnsAudioBytes() = runTest {
        val server = MockWebServer()
        // First model (gpt-4o-mini-tts) returns 404 -> should fall back to tts-1
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":{"message":"model not found"}}"""))
        val fakeMp3 = ByteArray(600) { 0x42 }
        fakeMp3[0] = 'I'.code.toByte()
        fakeMp3[1] = 'D'.code.toByte()
        fakeMp3[2] = '3'.code.toByte()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "audio/mpeg")
                .setBody(Buffer().write(fakeMp3))
        )
        server.start()
        try {
            val client = GapGptClient(
                httpClient = OkHttpClient(),
                enforcePublicHttpsHost = false
            )
            val cfg = AiRequestConfig(
                provider = AiProvider.GAPGPT,
                gapGptApiKey = "sk-test-1234567890",
                gapGptBaseUrl = server.url("/v1").toString().removeSuffix("/"),
                gapGptModel = "gpt-4o",
                ttsConfig = TtsConfig(
                    provider = TtsProvider.OPENAI_COMPATIBLE,
                    model = "gpt-4o-mini-tts",
                    voiceName = "coral",
                    allowFallback = true
                )
            )
            val res = client.generateSpeechMp3(cfg, "سلام وقت بخیر، کیف چرم عسلی موجود است.")
            assertTrue("Expected MP3 synthesis success: ${res.exceptionOrNull()}", res.isSuccess)
            assertEquals(600, res.getOrThrow().size)

            val firstReq = server.takeRequest()
            assertEquals("/v1/audio/speech", firstReq.path)
            assertEquals("Bearer sk-test-1234567890", firstReq.getHeader("Authorization"))
            val secondReq = server.takeRequest()
            assertEquals("/v1/audio/speech", secondReq.path)
            assertTrue(secondReq.body.readUtf8().contains("tts-1"))
        } finally {
            server.shutdown()
        }
    }
}
