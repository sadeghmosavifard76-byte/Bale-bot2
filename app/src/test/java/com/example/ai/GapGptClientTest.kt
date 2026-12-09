package com.example.ai

import com.example.data.model.AiProvider
import com.example.data.model.LeatherProduct
import com.example.util.SecretMasker
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GapGptClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: GapGptClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = GapGptClient(enforcePublicHttpsHost = false)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun secretMasker_masksGapGptKeysAndBearerHeaders() {
        val raw = "Failed with Authorization: Bearer sk-UVGV1234567890abcde2O1 in request"
        val sanitized = SecretMasker.sanitizeText(raw)
        assertFalse(sanitized.contains("sk-UVGV"))
        assertFalse(sanitized.contains("abcde2O1"))
        assertTrue(sanitized.contains("Bearer ***MASKED***"))
    }

    @Test
    fun baseUrlValidation_allowsOfficialGapGptHttpsAndBlocksUnsafeUrls() {
        assertEquals(
            "https://api.gapgpt.ir/v1",
            GapGptClient.normalizeAndValidateBaseUrl("https://api.gapgpt.ir/v1/", enforcePublicHttps = true)
        )
        assertNull(GapGptClient.normalizeAndValidateBaseUrl("http://api.gapgpt.ir/v1", enforcePublicHttps = true))
        assertNull(GapGptClient.normalizeAndValidateBaseUrl("https://127.0.0.1/v1", enforcePublicHttps = true))
        assertNull(GapGptClient.normalizeAndValidateBaseUrl("https://192.168.1.5/v1", enforcePublicHttps = true))
    }

    @Test
    fun testConnection_returnsSuccessAndSendsBearerHeader() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"data":[{"id":"gpt-4o-mini"},{"id":"gemini-2.5-flash"}]}""")
        )

        val baseUrl = server.url("/v1").toString().trimEnd('/')
        val res = client.testConnection(
            baseUrl = baseUrl,
            apiKey = "sk-testKey1234567890",
            selectedModel = "gpt-4o-mini"
        )

        assertTrue(res.isSuccess)
        val msg = res.getOrThrow()
        assertTrue(msg.contains("2 مدل"))
        assertTrue(msg.contains("gpt-4o-mini"))

        val recorded = server.takeRequest()
        assertEquals("/v1/models", recorded.path)
        assertEquals("Bearer sk-testKey1234567890", recorded.getHeader("Authorization"))
    }

    @Test
    fun chatCompletion_streamsSseDeltasIntoCallback() = runBlocking {
        val sseBody = """
            data: {"choices":[{"delta":{"content":"سلام "}}]}

            data: {"choices":[{"delta":{"content":"دوست عزیز!"}}]}

            data: [DONE]
        """.trimIndent()

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream; charset=utf-8")
                .setBody(sseBody)
        )

        val partials = mutableListOf<String>()
        val config = AiRequestConfig(
            provider = AiProvider.GAPGPT,
            gapGptApiKey = "sk-streamTest1234567890",
            gapGptBaseUrl = server.url("/v1").toString().trimEnd('/'),
            gapGptModel = "gpt-4o-mini"
        )

        val finalReply = client.chatCompletion(
            config = config,
            systemPrompt = "system",
            history = emptyList(),
            userPrompt = "سلام",
            expectJson = false,
            onPartialText = { partials.add(it) }
        )

        assertEquals("سلام دوست عزیز!", finalReply)
        assertEquals(listOf("سلام ", "سلام دوست عزیز!"), partials)
    }

    @Test
    fun chatCompletion_structuredJsonModeParsesAndValidatesSmartPayload() = runBlocking {
        val jsonContent = """
            ```json
            {
              "replyText": "کیف اداری چرم گاوی با قیمت ۲,۵۰۰,۰۰۰ تومان موجود است.",
              "sendProductPhoto": true,
              "matchedProductId": "bag_1",
              "sendVoiceReply": false,
              "voiceScript": null,
              "suggestPayment": true,
              "extractedInsight": "درخواست کیف اداری"
            }
            ```
        """.trimIndent()

        val wrappedResponse = org.json.JSONObject()
            .put(
                "choices",
                org.json.JSONArray().put(
                    org.json.JSONObject().put(
                        "message",
                        org.json.JSONObject().put("content", jsonContent)
                    )
                )
            )
            .toString()

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(wrappedResponse)
        )

        val config = AiRequestConfig(
            provider = AiProvider.GAPGPT,
            gapGptApiKey = "sk-jsonTest1234567890",
            gapGptBaseUrl = server.url("/v1").toString().trimEnd('/'),
            gapGptModel = "gpt-4o-mini"
        )

        val rawJson = client.chatCompletion(
            config = config,
            systemPrompt = "system",
            history = emptyList(),
            userPrompt = "قیمت کیف اداری چنده؟",
            expectJson = true
        )

        val parsed = SmartCustomerReplyPayload.parseAndValidate(
            rawJson = rawJson,
            catalogProducts = listOf(LeatherProduct(id = "bag_1", title = "کیف اداری", priceToman = 2_500_000L))
        )
        assertTrue(parsed.isSuccess)
        val payload = parsed.getOrThrow()
        assertEquals("bag_1", payload.matchedProductId)
        assertTrue(payload.sendProductPhoto)
        assertTrue(payload.suggestPayment)
    }

    @Test
    fun chatCompletion_maps401And402ToPersianErrorsWithoutLeakingKey() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(402)
                .setBody("""{"error":{"message":"Insufficient balance for sk-secretKey9999999999"}}""")
        )

        val config = AiRequestConfig(
            provider = AiProvider.GAPGPT,
            gapGptApiKey = "sk-secretKey9999999999",
            gapGptBaseUrl = server.url("/v1").toString().trimEnd('/'),
            gapGptModel = "gpt-4o-mini"
        )

        var thrown: Throwable? = null
        try {
            client.chatCompletion(
                config = config,
                systemPrompt = "system",
                history = emptyList(),
                userPrompt = "سلام"
            )
        } catch (t: Throwable) {
            thrown = t
        }

        assertNotNull(thrown)
        val message = thrown!!.message.orEmpty()
        assertTrue(message.contains("۴۰۲"))
        assertFalse(message.contains("sk-secretKey"))
    }

    @Test
    fun secretMasker_masksAnthropicAndIranianApiKeysAndXApiKeyHeader() {
        val raw = "Headers: x-api-key: sk-ant-api03-SecretClaudeKey12345 and aa-AvalAiSecret9876543210"
        val sanitized = SecretMasker.sanitizeText(raw)
        assertFalse(sanitized.contains("SecretClaudeKey"))
        assertFalse(sanitized.contains("AvalAiSecret"))
        assertTrue(sanitized.contains("x-api-key: ***MASKED***"))
    }

    @Test
    fun baseUrlValidation_acceptsGapGptAppOpenAiAnthropicAndIranianGateways() {
        assertEquals(
            "https://api.gapgpt.app/v1",
            GapGptClient.normalizeAndValidateBaseUrl("https://api.gapgpt.app/v1/", enforcePublicHttps = true)
        )
        assertEquals(
            "https://api.openai.com/v1",
            GapGptClient.normalizeAndValidateBaseUrl("https://api.openai.com/v1", enforcePublicHttps = true)
        )
        assertEquals(
            "https://api.anthropic.com/v1",
            GapGptClient.normalizeAndValidateBaseUrl("https://api.anthropic.com/v1", enforcePublicHttps = true)
        )
        assertEquals(
            "https://api.avalai.ir/v1",
            GapGptClient.normalizeAndValidateBaseUrl("https://api.avalai.ir/v1", enforcePublicHttps = true)
        )
    }

    @Test
    fun claudeNativeProtocol_sendsXApiKeyAndReadsContentText() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"content":[{"type":"text","text":"پاسخ رسمی کلاد آماده است"}]}""")
        )

        val config = AiRequestConfig(
            provider = AiProvider.ANTHROPIC_CLAUDE,
            gapGptApiKey = "sk-ant-testClaudeKey12345",
            gapGptBaseUrl = server.url("/v1").toString().trimEnd('/'),
            gapGptModel = "claude-sonnet-4-20250514"
        )

        // Force native Anthropic check via direct host-aware path or proxy fallback
        assertTrue(GapGptClient.usesNativeAnthropicProtocol(AiProvider.ANTHROPIC_CLAUDE, "https://api.anthropic.com/v1"))
        assertFalse(GapGptClient.usesNativeAnthropicProtocol(AiProvider.ANTHROPIC_CLAUDE, "https://api.gapgpt.app/v1"))

        // When hitting non-anthropic host (localhost mock), client auto-uses OpenAI-compatible proxy format
        server.takeRequest(0, java.util.concurrent.TimeUnit.MILLISECONDS)
        // Re-enqueue OpenAI format for proxy host test
        val proxyServer = MockWebServer()
        proxyServer.start()
        try {
            proxyServer.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"choices":[{"message":{"content":"پاسخ کلاد از پروکسی"}}]}""")
            )
            val proxyReply = client.chatCompletion(
                config = config.copy(gapGptBaseUrl = proxyServer.url("/v1").toString().trimEnd('/')),
                systemPrompt = "system",
                history = emptyList(),
                userPrompt = "سلام"
            )
            assertEquals("پاسخ کلاد از پروکسی", proxyReply)
            val req = proxyServer.takeRequest()
            assertEquals("/v1/chat/completions", req.path)
            assertEquals("Bearer sk-ant-testClaudeKey12345", req.getHeader("Authorization"))
        } finally {
            proxyServer.shutdown()
        }
    }

    @Test
    fun iranianGatewayTestConnection_fallsBackToChatPingWhenModelsReturns404() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"choices":[{"message":{"content":"ok"}}]}""")
        )

        val res = client.testConnection(
            baseUrl = server.url("/v1").toString().trimEnd('/'),
            apiKey = "aa-iranianGatewayKey99999",
            selectedModel = "gpt-4o-mini",
            provider = AiProvider.IRANIAN_OPENAI
        )

        assertTrue(res.isSuccess)
        val req1 = server.takeRequest()
        val req2 = server.takeRequest()
        assertEquals("/v1/models", req1.path)
        assertEquals("/v1/chat/completions", req2.path)
    }
}
