package com.example.ai

import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CrmStore
import com.example.data.local.OggOpusAudioTranscoder
import com.example.data.local.VoiceAudioHelper
import com.example.data.model.AiProvider
import com.example.data.model.BotSettings
import com.example.data.model.IncomingBaleMessage
import com.example.data.remote.BaleBotService
import com.example.service.BaleAutoResponderEngine
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PersianTtsStage3Test {

    // -------------------------------------------------------------------------
    // 1. Persian TTS Text Normalizer Tests
    // -------------------------------------------------------------------------

    @Test
    fun normalizeForTts_convertsPricesAndNumbersToPersianWords() {
        val raw1 = "قیمت کیف دوشی 4,250,000 تومان است."
        val norm1 = PersianTtsTextNormalizer.normalizeForTts(raw1)
        assertEquals("قیمت کیف دوشی چهار میلیون و دویست و پنجاه هزار تومان است.", norm1)

        val raw2 = "قیمت با تخفیف ۴,۲۵۰,۰۰۰ تومن می‌باشد."
        val norm2 = PersianTtsTextNormalizer.normalizeForTts(raw2)
        assertEquals("قیمت با تخفیف چهار میلیون و دویست و پنجاه هزار تومان می‌باشد.", norm2)

        assertEquals("صفر", PersianTtsTextNormalizer.numberToPersianWords(0L))
        assertEquals("هزار", PersianTtsTextNormalizer.numberToPersianWords(1_000L))
        assertEquals("دو هزار و پانصد", PersianTtsTextNormalizer.numberToPersianWords(2_500L))
        assertEquals("یک میلیون و دویست هزار", PersianTtsTextNormalizer.numberToPersianWords(1_200_000L))
    }

    @Test
    fun englishDigitsToPersian_convertsAsciiAndArabicIndicDigits() {
        assertEquals("سایز ۴۲ و مدل ۴۰۵", PersianTtsTextNormalizer.englishDigitsToPersian("سایز 42 و مدل ٤٠٥"))
    }

    @Test
    fun normalizeForTts_stripsAllUnicodeEmojisWhilePreservingPersianZwnj() {
        val raw = "سلام! 👜👞🔥 کیف دست‌دوز چرم‌یار آماده می‌شود ✅✨👨‍👩‍👧‍👦🇮🇷1️⃣"
        val normalized = PersianTtsTextNormalizer.normalizeForTts(raw)
        assertFalse("Emoji should be stripped: $normalized", normalized.contains("👜"))
        assertFalse("Flag should be stripped: $normalized", normalized.contains("🇮🇷"))
        assertFalse("ZWJ family should be stripped: $normalized", normalized.contains("👨‍👩‍👧‍👦"))
        assertFalse("Checkmark should be stripped: $normalized", normalized.contains("✅"))
        assertTrue("Persian ZWNJ in دست‌دوز must be preserved: $normalized", normalized.contains("دست\u200Cدوز"))
        assertTrue("Persian ZWNJ in چرم‌یار must be preserved: $normalized", normalized.contains("چرم\u200Cیار"))
        assertTrue("Persian ZWNJ in می‌شود must be preserved: $normalized", normalized.contains("می\u200Cشود"))
    }

    @Test
    fun normalizeForTts_stripsUrlsWithAndWithoutScheme() {
        val raw = "برای پرداخت روی https://zarinp.al/charmyar یا snapppay.ir/pay/123 بزنید."
        val normalized = PersianTtsTextNormalizer.normalizeForTts(raw)
        assertFalse("HTTPS URL should be removed: $normalized", normalized.contains("zarinp.al"))
        assertFalse("Bare domain URL should be removed: $normalized", normalized.contains("snapppay.ir"))
        assertTrue(normalized.contains("برای پرداخت روی"))
    }

    @Test
    fun normalizeForTts_expandsTechnicalUnitsDimensionsAndDecimals() {
        assertEquals(
            "ابعاد کیف سی در بیست سانتی‌متر و وزن سیصد و پنجاه گرم با بیست درصد تخفیف.",
            PersianTtsTextNormalizer.normalizeForTts("ابعاد کیف 30×20 cm و وزن 350 g با 20% تخفیف.")
        )
        assertEquals(
            "طول کفی بیست و چهار و نیم سانتی‌متر و ضخامت چرم دو میلی‌متر و وزن بسته یک و نیم کیلوگرم است.",
            PersianTtsTextNormalizer.normalizeForTts("طول کفی 24.5 cm و ضخامت چرم 2 mm و وزن بسته 1.5 kg است.")
        )
    }

    @Test
    fun splitAtSentenceBoundaries_neverTruncatesOrCutsMidSentence() {
        val sentences = (1..12).map { i ->
            "جمله شماره ${PersianTtsTextNormalizer.numberToPersianWords(i.toLong())} درباره کیفیت چرم طبیعی گاوی و دوخت دست‌دوز فروشگاه امپراطور چرم است."
        }
        val longText = sentences.joinToString(" ")
        assertTrue("Test input must exceed old 900-char cutoff", longText.length > 1000)

        val chunks = PersianTtsTextNormalizer.splitAtSentenceBoundaries(longText, maxChunkChars = 400)
        assertTrue("Expected multiple chunks", chunks.size >= 3)
        chunks.forEach { chunk ->
            assertTrue("Chunk exceeded budget: ${chunk.length}", chunk.length <= 400)
            assertTrue("Chunk must end at sentence boundary: $chunk", chunk.endsWith("."))
        }
        val rejoined = chunks.joinToString(" ")
        assertEquals("Zero characters should be dropped", longText, rejoined)
    }

    // -------------------------------------------------------------------------
    // 2. Unified Catalog & OGG/Opus PCM Helpers Tests
    // -------------------------------------------------------------------------

    @Test
    fun ttsCatalog_containsAll30GeminiAnd11OpenAiVoicesAndRequiredDefaults() {
        assertEquals(30, TtsCatalog.GEMINI_PREBUILT_VOICES.map { it.voiceId }.distinct().size)
        assertEquals(11, TtsCatalog.OPENAI_VOICES.map { it.voiceId }.distinct().size)
        assertEquals(
            setOf("alloy", "ash", "ballad", "coral", "echo", "fable", "nova", "onyx", "sage", "shimmer", "verse"),
            TtsCatalog.OPENAI_VOICES.map { it.voiceId }.toSet()
        )
        assertEquals(
            "فارسی معیار، گرم، مطمئن، با سرعت طبیعی؛ یک فروشنده حرفه‌ای چرم",
            TtsCatalog.DEFAULT_STYLE_INSTRUCTION
        )
        assertEquals(
            "سلام، کیف دوشی کلاسیک زنانه چرم بزی با قیمت چهار میلیون و دویست و پنجاه هزار تومان موجود است.",
            TtsCatalog.PREVIEW_SENTENCE_FA
        )
        val defaultCfg = TtsConfig.fromSettings(BotSettings())
        assertFalse("allowFallback must default to false", defaultCfg.allowFallback)
    }

    @Test
    fun oggOpusTranscoder_parsesPcmSpecWrapsWavResamplesAndConcatenates() {
        val spec24 = OggOpusAudioTranscoder.parsePcmSpec("audio/L16;codec=pcm;rate=24000")
        assertEquals(24_000, spec24.sampleRate)
        assertEquals(1, spec24.channels)

        val spec16Stereo = OggOpusAudioTranscoder.parsePcmSpec("audio/pcm; rate=16000; channels=2")
        assertEquals(16_000, spec16Stereo.sampleRate)
        assertEquals(2, spec16Stereo.channels)

        val pcm = ByteArray(240) { (it % 100).toByte() }
        val wav = OggOpusAudioTranscoder.wrapPcm16ToWav(pcm, sampleRate = 24_000, channels = 1)
        assertTrue(OggOpusAudioTranscoder.hasWavMagic(wav))
        val extracted = OggOpusAudioTranscoder.extractPcmFromWav(wav)
        assertNotNull(extracted)
        assertEquals(240, extracted!!.first.size)
        assertEquals(24_000, extracted.second.sampleRate)

        val resampled = OggOpusAudioTranscoder.resamplePcm16Mono(pcm, srcRate = 24_000, dstRate = 48_000)
        assertEquals(480, resampled.size)

        val stitched = OggOpusAudioTranscoder.concatenatePcm16Mono(
            chunks = listOf(pcm, pcm),
            sampleRate = 24_000,
            silenceGapMs = 100
        )
        // 240 + 240 + (24000 * 0.1 * 2 = 4800) = 5280
        assertEquals(5280, stitched.size)
    }

    // -------------------------------------------------------------------------
    // 3. Strict Unified Config & No-Automatic-Fallback Network Tests
    // -------------------------------------------------------------------------

    @Test
    fun gapGptClient_generateSpeech_usesUnifiedConfigOpusAndNoFallbackByDefault() = runTest {
        val server = MockWebServer()
        // Enqueue 404 for primary model: since allowFallback=false, MUST NOT retry tts-1
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":{"message":"model unavailable"}}"""))
        server.start()
        try {
            val client = GapGptClient(httpClient = OkHttpClient(), enforcePublicHttpsHost = false)
            val cfg = AiRequestConfig(
                provider = AiProvider.GAPGPT,
                gapGptApiKey = "sk-test-stage3",
                gapGptBaseUrl = server.url("/v1").toString().removeSuffix("/"),
                ttsConfig = TtsConfig(
                    provider = TtsProvider.OPENAI_COMPATIBLE,
                    model = "gpt-4o-mini-tts",
                    voiceName = "coral",
                    styleInstruction = TtsCatalog.DEFAULT_STYLE_INSTRUCTION,
                    speed = 1.1f,
                    allowFallback = false
                )
            )
            val res = client.generateSpeech(cfg, "سلام، قیمت کیف 4,250,000 تومان است.")
            assertTrue("Should fail without fallback when allowFallback=false", res.isFailure)
            assertEquals("Must send strictly 1 HTTP request with no fallback", 1, server.requestCount)

            val reqBody = JSONObject(server.takeRequest().body.readUtf8())
            assertEquals("gpt-4o-mini-tts", reqBody.getString("model"))
            assertEquals("coral", reqBody.getString("voice"))
            assertEquals("opus", reqBody.getString("response_format"))
            assertEquals(1.1, reqBody.getDouble("speed"), 0.01)
            assertEquals(TtsCatalog.DEFAULT_STYLE_INSTRUCTION, reqBody.getString("instructions"))
            assertTrue(
                "Input must be normalized before TTS",
                reqBody.getString("input").contains("چهار میلیون و دویست و پنجاه هزار تومان")
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun gapGptClient_generateSpeech_returnsGenuineOggOnSuccess() = runTest {
        val server = MockWebServer()
        val fakeOgg = ByteArray(512) { 0x11 }
        fakeOgg[0] = 'O'.code.toByte()
        fakeOgg[1] = 'g'.code.toByte()
        fakeOgg[2] = 'g'.code.toByte()
        fakeOgg[3] = 'S'.code.toByte()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "audio/ogg")
                .setBody(Buffer().write(fakeOgg))
        )
        server.start()
        try {
            val client = GapGptClient(httpClient = OkHttpClient(), enforcePublicHttpsHost = false)
            val cfg = AiRequestConfig(
                provider = AiProvider.GAPGPT,
                gapGptApiKey = "sk-test-stage3",
                gapGptBaseUrl = server.url("/v1").toString().removeSuffix("/"),
                ttsConfig = TtsConfig(
                    provider = TtsProvider.OPENAI_COMPATIBLE,
                    model = "tts-1",
                    voiceName = "sage",
                    allowFallback = false
                )
            )
            val res = client.generateSpeech(cfg, "کیف چرم بزی موجود است.")
            assertTrue(res.isSuccess)
            val synth = res.getOrThrow()
            assertEquals("ogg", synth.extension)
            assertEquals("tts-1", synth.model)
            assertEquals("sage", synth.voiceName)
            assertTrue(OggOpusAudioTranscoder.hasOggMagic(synth.audioBytes))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun directGeminiTts_honorsUnifiedVoiceNameAndDisablesFallbackByDefault() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":{"message":"not found"}}"""))
        server.start()
        try {
            val redirectClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val orig = chain.request()
                    val target = server.url(orig.url.encodedPath + (orig.url.encodedQuery?.let { "?$it" } ?: ""))
                    chain.proceed(orig.newBuilder().url(target).build())
                }
                .build()
            val repo = LeatherAiRepository(httpClient = redirectClient)
            val aiConfig = AiRequestConfig(
                provider = AiProvider.FIREBASE_GEMINI,
                customGeminiApiKey = "AIzaTestStage3Key",
                ttsConfig = TtsConfig(
                    provider = TtsProvider.DIRECT_GEMINI,
                    model = "gemini-2.5-pro-preview-tts",
                    voiceName = "Aoede",
                    styleInstruction = TtsCatalog.DEFAULT_STYLE_INSTRUCTION,
                    speed = 0.95f,
                    allowFallback = false
                )
            )
            val res = repo.synthesizePersianSpeech("سلام، قیمت 1,500,000 تومان است.", aiConfig)
            assertTrue("Should fail without model fallback when allowFallback=false", res.isFailure)
            assertEquals(1, server.requestCount)

            val recorded = server.takeRequest()
            assertTrue(recorded.path!!.contains("gemini-2.5-pro-preview-tts:generateContent"))
            val bodyJson = JSONObject(recorded.body.readUtf8())
            val voiceName = bodyJson
                .getJSONObject("generationConfig")
                .getJSONObject("speechConfig")
                .getJSONObject("voiceConfig")
                .getJSONObject("prebuiltVoiceConfig")
                .getString("voiceName")
            assertEquals("Aoede", voiceName)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun fetchAvailableGeminiTtsModels_parsesListModelsJson() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "models": [
                        { "name": "models/gemini-2.5-flash", "displayName": "Gemini 2.5 Flash" },
                        { "name": "models/gemini-2.5-flash-preview-tts", "displayName": "Gemini 2.5 Flash TTS" },
                        { "name": "models/gemini-2.5-pro-preview-tts", "displayName": "Gemini 2.5 Pro TTS" },
                        { "name": "models/gemini-3.1-flash-tts-preview", "displayName": "Gemini 3.1 Flash TTS" }
                      ]
                    }
                    """.trimIndent()
                )
        )
        server.start()
        try {
            val redirectClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val orig = chain.request()
                    val target = server.url(orig.url.encodedPath + (orig.url.encodedQuery?.let { "?$it" } ?: ""))
                    chain.proceed(orig.newBuilder().url(target).build())
                }
                .build()
            val repo = LeatherAiRepository(httpClient = redirectClient)
            val res = repo.fetchAvailableGeminiTtsModels("AIzaTestKey123")
            assertTrue(res.isSuccess)
            assertEquals(
                listOf("gemini-2.5-flash-preview-tts", "gemini-2.5-pro-preview-tts", "gemini-3.1-flash-tts-preview"),
                res.getOrThrow()
            )
        } finally {
            server.shutdown()
        }
    }

    // -------------------------------------------------------------------------
    // 4. Customer Auto-Reply Strict Error Handling (Text-Only + Panel Error Log)
    // -------------------------------------------------------------------------

    @Test
    fun autoResponder_whenTtsFailsWithoutFallback_sendsOnlyTextAndLogsErrorInPanel() = runBlocking {
        val baleServer = MockWebServer()
        // Only sendMessage should be called (NO sendVoice)
        baleServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"ok":true,"result":{"message_id":701}}""")
        )
        baleServer.start()

        val aiServer = MockWebServer()
        // 1) Chat completion succeeds with sendVoiceReply = true
        aiServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "choices": [{
                        "message": {
                          "content": "{\"replyText\":\"سلام! کیف چرم بزی موجود است.\",\"sendProductPhoto\":false,\"matchedProductId\":null,\"sendVoiceReply\":true,\"voiceScript\":\"سلام! کیف چرم بزی با قیمت چهار میلیون تومان موجود است.\",\"suggestPayment\":false,\"requestedGateway\":null,\"extractedInsight\":\"استعلام کیف\"}"
                        }
                      }]
                    }
                    """.trimIndent()
                )
        )
        // 2) TTS endpoint fails with 503
        aiServer.enqueue(
            MockResponse()
                .setResponseCode(503)
                .setBody("""{"error":{"message":"tts overloaded"}}""")
        )
        aiServer.start()

        try {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            val baleService = BaleBotService(
                baseUrl = baleServer.url("/").toString().removeSuffix("/"),
                retryBackoffBaseMs = 1L,
                client = OkHttpClient()
            )
            val gapClient = GapGptClient(httpClient = OkHttpClient(), enforcePublicHttpsHost = false)
            val aiRepo = LeatherAiRepository(gapGptClient = gapClient)
            val crmStore = CrmStore(context)
            val voiceHelper = VoiceAudioHelper(context)
            val loggedEntries = mutableListOf<VoiceDispatchLogEntry>()
            val fakeShopRepo = com.example.data.repository.LocalShopRepository(context)

            val engine = BaleAutoResponderEngine(
                baleService = baleService,
                aiRepository = aiRepo,
                shopRepositoryProvider = { fakeShopRepo },
                crmStore = crmStore,
                voiceAudioHelper = voiceHelper,
                onVoiceLog = { loggedEntries.add(it) }
            )

            val settings = BotSettings(
                botToken = "123456:valid_test_token_12345",
                shopName = "امپراطور چرم",
                aiAutoAssistEnabled = true,
                autoVoiceReplyEnabled = true,
                aiProvider = AiProvider.GAPGPT.name,
                gapGptApiKey = "sk-test-stage3",
                gapGptBaseUrl = aiServer.url("/v1").toString().removeSuffix("/"),
                gapGptModel = "gpt-4o",
                ttsProvider = TtsProvider.OPENAI_COMPATIBLE.name,
                ttsModel = "gpt-4o-mini-tts",
                ttsVoiceName = "coral",
                ttsAllowFallback = false
            )

            val incoming = IncomingBaleMessage(
                updateId = 5001L,
                messageId = 901L,
                chatId = "889900",
                senderName = "مریم",
                senderUsername = "maryam_test",
                text = "کیف چرم دارید؟ ویس بفرستید"
            )

            val outcome = engine.handleIncomingMessage(
                incoming = incoming,
                settings = settings,
                rules = emptyList(),
                products = emptyList(),
                trainingItems = emptyList(),
                autoRespondEnabled = true
            )

            assertTrue("Text reply must still succeed (errorNote=${outcome.errorNote})", outcome.textSent)
            assertTrue(outcome.repliedByAi)
            assertNotNull("TTS error must be reported to panel", outcome.voiceErrorNote)
            assertNull("No voice retry queued when allowFallback=false", outcome.pendingVoiceScript)

            // Verify Bale received ONLY sendMessage and ZERO sendVoice calls
            assertEquals(1, baleServer.requestCount)
            assertTrue(baleServer.takeRequest().path!!.endsWith("/sendMessage"))

            // Verify AI server received 1 chat call + 1 TTS call (zero fallback retries)
            assertEquals(2, aiServer.requestCount)

            // Verify panel voice log captured provider, model, and voiceName
            assertEquals(1, loggedEntries.size)
            val logEntry = loggedEntries.first()
            assertFalse(logEntry.success)
            assertEquals(TtsProvider.OPENAI_COMPATIBLE.name, logEntry.provider)
            assertEquals("gpt-4o-mini-tts", logEntry.model)
            assertEquals("coral", logEntry.voiceName)
        } finally {
            baleServer.shutdown()
            aiServer.shutdown()
        }
    }
}
