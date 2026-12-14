package com.example.service

import com.example.ai.AiRequestConfig
import com.example.ai.CustomerIntentAnalyzer
import com.example.ai.GapGptClient
import com.example.ai.LeatherAiRepository
import com.example.ai.SafeRuleFallbackResponder
import com.example.data.local.OfflineOutboundQueueStore
import com.example.data.model.AiProvider
import com.example.data.model.BotSettings
import com.example.data.model.LeatherProduct
import com.example.data.model.LeatherType
import com.example.data.model.ProductCategory
import com.example.data.remote.BaleBotService
import com.example.data.remote.OutboundGuard
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class IranAccessAndOfflineResilienceTest {

    @Test
    fun defaultSettingsAndAiConfig_prioritizeIranAccessibleProviderWithoutVpn() {
        val defaults = BotSettings()
        assertEquals(AiProvider.GAPGPT, defaults.aiProviderEnum())
        assertTrue(defaults.aiProviderEnum().iranAccessibleWithoutVpn)
        assertFalse(defaults.allowForeignAiFailover)
        assertEquals(BotSettings.DEFAULT_GEMINI_BASE_URL, defaults.geminiApiBaseUrl)

        val reqCfg = AiRequestConfig()
        assertEquals(AiProvider.GAPGPT, reqCfg.provider)
        assertFalse(reqCfg.allowForeignAiFailover)
        assertEquals(AiProvider.GAPGPT, AiProvider.fromRaw(null))
        assertEquals(AiProvider.GAPGPT, AiProvider.fromRaw("UNKNOWN_PROVIDER"))
    }

    @Test
    fun customBaseUrl_supportedForDirectGeminiAndRejectsInsecureOrPrivateHosts() = runBlocking {
        // 1. Production validator rejects cleartext http:// and private/loopback hosts
        val strictRepo = LeatherAiRepository(enforcePublicHttpsHost = true)
        assertEquals(
            "https://my-gemini-relay.example.ir",
            strictRepo.resolveGeminiBaseUrl("https://my-gemini-relay.example.ir/")
        )
        assertTrue(runCatching { strictRepo.resolveGeminiBaseUrl("http://my-gemini-relay.example.ir") }.isFailure)
        assertTrue(runCatching { strictRepo.resolveGeminiBaseUrl("https://127.0.0.1:8080") }.isFailure)
        assertTrue(runCatching { strictRepo.resolveGeminiBaseUrl("https://192.168.1.5") }.isFailure)

        // 2. Direct Gemini REST calls actually route to user's custom relay URL
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"candidates":[{"content":{"parts":[{"text":"{\"replyText\":\"پاسخ از رله اختصاصی جمینای\",\"intent\":\"GENERAL\",\"nextAction\":\"CONTINUE_CONVERSATION\",\"suggestedProductIds\":[]}"}]}}]}"""
                )
            )
            val relayUrl = server.url("").toString().trimEnd('/')
            val repo = LeatherAiRepository(
                httpClient = OkHttpClient(),
                gapGptClient = GapGptClient(httpClient = OkHttpClient(), enforcePublicHttpsHost = false),
                enforcePublicHttpsHost = false
            )
            val cfg = AiRequestConfig(
                provider = AiProvider.FIREBASE_GEMINI,
                customGeminiApiKey = "AIzaTestCustomKey12345",
                geminiApiBaseUrl = relayUrl
            )
            val reply = repo.generateStructuredCustomerReplyJson(prompt = "سلام", aiConfig = cfg)
            assertTrue(reply.contains("پاسخ از رله اختصاصی جمینای"))
            val recorded = server.takeRequest()
            assertTrue(recorded.path.orEmpty().contains("/v1beta/models/"))
            assertEquals("AIzaTestCustomKey12345", recorded.getHeader("x-goog-api-key"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun optionalForeignFailover_onlyRunsWhenExplicitlyEnabled() = runBlocking {
        val primaryServer = MockWebServer()
        val geminiRelayServer = MockWebServer()
        primaryServer.start()
        geminiRelayServer.start()
        try {
            val http = OkHttpClient()
            val repo = LeatherAiRepository(
                httpClient = http,
                gapGptClient = GapGptClient(httpClient = http, enforcePublicHttpsHost = false),
                enforcePublicHttpsHost = false
            )

            // Case A: allowForeignAiFailover = false -> does NOT fall over to Gemini relay
            primaryServer.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":{"message":"down"}}"""))
            val cfgNoFailover = AiRequestConfig(
                provider = AiProvider.GAPGPT,
                gapGptApiKey = "sk-gapgpt-test-12345",
                gapGptBaseUrl = primaryServer.url("/v1").toString().trimEnd('/'),
                gapGptModel = "gpt-4o",
                customGeminiApiKey = "AIzaRelayKey999",
                geminiApiBaseUrl = geminiRelayServer.url("").toString().trimEnd('/'),
                allowForeignAiFailover = false
            )
            val failResult = runCatching {
                repo.generateStructuredCustomerReplyJson(prompt = "تست", aiConfig = cfgNoFailover)
            }
            assertTrue(failResult.isFailure)
            assertEquals(0, geminiRelayServer.requestCount)

            // Case B: allowForeignAiFailover = true -> fails over last-resort to Gemini relay
            primaryServer.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":{"message":"down"}}"""))
            geminiRelayServer.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"candidates":[{"content":{"parts":[{"text":"{\"replyText\":\"پاسخ از استخر پشتیبان\",\"intent\":\"GENERAL\",\"nextAction\":\"CONTINUE_CONVERSATION\",\"suggestedProductIds\":[]}"}]}}]}"""
                )
            )
            val cfgWithFailover = cfgNoFailover.copy(allowForeignAiFailover = true)
            val failoverReply = repo.generateStructuredCustomerReplyJson(prompt = "تست", aiConfig = cfgWithFailover)
            assertTrue(failoverReply.contains("پاسخ از استخر پشتیبان"))
            assertEquals(1, geminiRelayServer.requestCount)
        } finally {
            primaryServer.shutdown()
            geminiRelayServer.shutdown()
        }
    }

    @Test
    fun offlineOutboundQueue_persistsWithoutToken_andFlushesThroughOutboundGuardWithoutDuplicates() = runBlocking {
        val tempDir = Files.createTempDirectory("offline_queue_test").toFile()
        val queueFile = File(tempDir, "offline_outbound_queue.json")
        val queueStore = OfflineOutboundQueueStore(queueFile)
        val server = MockWebServer()
        server.start()
        val secretToken = "998877:AbCdEfGhIjKlMnOpQrStUvWxYz123456"

        try {
            val guard = OutboundGuard()
            val baleService = BaleBotService(
                baseUrl = server.url("").toString().trimEnd('/'),
                retryBackoffBaseMs = 1L,
                outboundGuard = guard,
                offlineQueueEnqueue = { chatId, text, markup, menuTag, errFa ->
                    queueStore.enqueue(
                        chatId = chatId,
                        text = text,
                        replyMarkupJson = markup,
                        menuTag = menuTag,
                        lastErrorFa = errFa
                    )
                }
            )

            // Simulate sustained transient outage (HTTP 503 across initial retry attempts) -> message fails and is queued on disk
            repeat(3) {
                server.enqueue(MockResponse().setResponseCode(503).setBody("""{"ok":false,"description":"service unavailable"}"""))
            }
            val failedSend = baleService.sendMessage(
                token = secretToken,
                chatId = "771122",
                text = "سلام، سفارش شما ثبت شد."
            )
            assertTrue(failedSend.isFailure)
            assertEquals(1, queueStore.currentCount)

            // Verify persistence across reload and zero botToken leakage on disk
            val rawDisk = queueFile.readText(Charsets.UTF_8)
            assertFalse("Bot token must never be persisted in offline queue file", rawDisk.contains(secretToken))
            val reloadedStore = OfflineOutboundQueueStore(queueFile)
            assertEquals(1, reloadedStore.currentCount)
            val requestsBeforeFlush = server.requestCount

            // Reconnect succeeds -> flush MUST genuinely deliver the queued message via HTTP once
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":501}}"""))
            val flushRes = reloadedStore.flushTo(token = secretToken, baleService = baleService)
            assertEquals(1, flushRes.sentCount)
            assertEquals(0, flushRes.remainingCount)
            assertFalse(flushRes.stoppedOnNetworkError)
            assertEquals("Flush must genuinely execute HTTP send on reconnect", requestsBeforeFlush + 1, server.requestCount)

            val requestsBeforeDuplicate = server.requestCount

            // Re-enqueueing exact same message and flushing immediately is blocked by OutboundGuard (0 extra network calls!)
            reloadedStore.enqueue(chatId = "771122", text = "سلام، سفارش شما ثبت شد.")
            val dupFlush = reloadedStore.flushTo(token = secretToken, baleService = baleService)
            assertEquals(1, dupFlush.sentCount)
            assertEquals(0, dupFlush.remainingCount)
            assertEquals("OutboundGuard must prevent duplicate HTTP send on flush", requestsBeforeDuplicate, server.requestCount)
        } finally {
            server.shutdown()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun reconnectBackoff_growsExponentiallyAndCapsAt60Seconds() {
        assertEquals(0L, NetworkConnectivityMonitor.computeReconnectBackoffMs(0))
        assertEquals(2_000L, NetworkConnectivityMonitor.computeReconnectBackoffMs(1))
        assertEquals(4_000L, NetworkConnectivityMonitor.computeReconnectBackoffMs(2))
        assertEquals(8_000L, NetworkConnectivityMonitor.computeReconnectBackoffMs(3))
        assertEquals(16_000L, NetworkConnectivityMonitor.computeReconnectBackoffMs(4))
        assertEquals(32_000L, NetworkConnectivityMonitor.computeReconnectBackoffMs(5))
        assertEquals(60_000L, NetworkConnectivityMonitor.computeReconnectBackoffMs(6))
        assertEquals(60_000L, NetworkConnectivityMonitor.computeReconnectBackoffMs(15))
    }

    @Test
    fun safeRuleFallbackAndLocalMode_operateWithoutFirebaseOrAi() {
        // 1. Firebase-free error handler must never crash when FirebaseApp is uninitialized
        val errorJson = handleFirestoreError(
            exception = IllegalStateException("offline"),
            operationType = OperationType.GET,
            path = "shops/local"
        )
        assertTrue(errorJson.contains("offline"))

        // 2. LeatherAiRepository detects Firebase uninitialized gracefully without throwing
        val repo = LeatherAiRepository()
        assertFalse(repo.isFirebaseAppReady())

        // 3. SafeRuleFallbackResponder replies safely without AI and never repeats back-to-back
        val product = LeatherProduct(
            id = "p_boot_1",
            title = "نیم‌بوت چرم گاوی کلاسیک",
            category = ProductCategory.SHOES_CASUAL.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 3_950_000L,
            sizes = "40-44",
            colors = "مشکی، عسلی",
            stockCount = 4
        )
        val analysis = CustomerIntentAnalyzer.analyze("قیمت نیم‌بوت چرم گاوی چنده؟")
        val first = SafeRuleFallbackResponder.pickSafeFallback(
            customerMessage = "قیمت نیم‌بوت چرم گاوی چنده؟",
            analysis = analysis,
            rules = emptyList(),
            products = listOf(product),
            shopName = "بازویار",
            lastFallbackKey = ""
        )
        val second = SafeRuleFallbackResponder.pickSafeFallback(
            customerMessage = "قیمت نیم‌بوت چرم گاوی چنده؟",
            analysis = analysis,
            rules = emptyList(),
            products = listOf(product),
            shopName = "بازویار",
            lastFallbackKey = first.fallbackKey
        )
        assertTrue(first.replyText.contains("۳,۹۵۰,۰۰۰") || first.replyText.contains("3,950,000"))
        assertNotEquals(first.fallbackKey, second.fallbackKey)
    }
}
