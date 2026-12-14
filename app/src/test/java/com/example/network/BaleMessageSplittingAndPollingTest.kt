package com.example.network

import com.example.data.remote.BaleApiResult
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleInlineKeyboards
import com.example.data.remote.BaleMessageSplitter
import com.example.data.remote.OutboundGuard
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BaleMessageSplittingAndPollingTest {

    private lateinit var server: MockWebServer
    private lateinit var service: BaleBotService
    private val testToken = "987654321:ValidTestToken_SplitAndPoll_99"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        service = BaleBotService(
            baseUrl = server.url("/").toString().trimEnd('/'),
            retryBackoffBaseMs = 1L,
            client = BaleBotService.defaultOkHttpClient(),
            outboundGuard = OutboundGuard()
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun splitter_keepsShortAndExact4096MessagesUntouched() {
        val shortMsg = "سلام! کیف چرم طبیعی موجود است."
        assertEquals(listOf(shortMsg), BaleMessageSplitter.split(shortMsg))

        val exact4096 = "ا".repeat(BaleMessageSplitter.MAX_MESSAGE_LENGTH)
        val exactChunks = BaleMessageSplitter.split(exact4096)
        assertEquals(1, exactChunks.size)
        assertEquals(exact4096, exactChunks.single())
    }

    @Test
    fun splitter_prefersParagraphBoundaries_andRespects4096Limit() {
        val p1 = "پاراگراف اول: " + "چرم طبیعی گاوی دست‌دوز با دوخت محکم. ".repeat(60)
        val p2 = "پاراگراف دوم: " + "کیف اداری کلاسیک با بند دوشی قابل تنظیم. ".repeat(60)
        val p3 = "پاراگراف سوم: ارسال فوری به سراسر کشور با بسته‌بندی هدیه."
        val full = "$p1\n\n$p2\n\n$p3"
        assertTrue(full.length > BaleMessageSplitter.MAX_MESSAGE_LENGTH)

        val chunks = BaleMessageSplitter.split(full)
        assertEquals(2, chunks.size)
        chunks.forEach { chunk ->
            assertTrue("Chunk length ${chunk.length} exceeded 4096", chunk.length <= BaleMessageSplitter.MAX_MESSAGE_LENGTH)
        }
        // Split cleanly at paragraph break between p1 and p2
        assertEquals(p1.trimEnd(), chunks[0])
        assertTrue(chunks[1].startsWith("پاراگراف دوم:"))
        assertTrue(chunks[1].endsWith(p3))
    }

    @Test
    fun splitter_splitsOnPersianSentenceBoundary_withoutBreakingUrlsOrDecimals() {
        val sentence = "کیف چرم طبیعی مدل ۱.۵ با لینک https://zarinp.al/charmyar آماده ثبت سفارش است. "
        val question = "آیا رنگ عسلی را ترجیح می‌دهید؟ "
        val full = sentence.repeat(40) + question.repeat(40)
        assertTrue(full.length > BaleMessageSplitter.MAX_MESSAGE_LENGTH)

        val chunks = BaleMessageSplitter.split(full)
        assertTrue(chunks.size >= 2)
        chunks.forEach { chunk ->
            assertTrue("Chunk length ${chunk.length} exceeded 4096", chunk.length <= BaleMessageSplitter.MAX_MESSAGE_LENGTH)
            assertFalse("Must not split inside URL", chunk.endsWith("https://zarinp"))
        }
        // Non-final chunks should terminate cleanly at sentence punctuation
        val firstChunkEnd = chunks[0].last()
        assertTrue(
            "Expected sentence punctuation at chunk boundary, got '$firstChunkEnd'",
            firstChunkEnd == '.' || firstChunkEnd == '؟'
        )
    }

    @Test
    fun splitter_handlesUninterruptedEmojiStringWithoutBreakingSurrogatePairs() {
        // Each 👜 is 2 UTF-16 code units; 2500 emojis = 5000 chars
        val emojiWall = "👜".repeat(2500)
        val chunks = BaleMessageSplitter.split(emojiWall, maxChars = 1001)
        assertTrue(chunks.size >= 5)
        chunks.forEach { chunk ->
            assertTrue(chunk.length <= 1001)
            assertFalse("First char must not be lone low surrogate", chunk.first().isLowSurrogate())
            assertFalse("Last char must not be lone high surrogate", chunk.last().isHighSurrogate())
        }
        assertEquals(emojiWall, chunks.joinToString(""))
    }

    @Test
    fun sendMessage_splitsLongText_putsButtonsOnlyOnLastChunk_andGuardsEveryChunk() = runBlocking {
        val partA = "بخش اول کاتالوگ: " + "کیف پول چرم طبیعی دست‌دوز با ضمانت ۲۴ ماهه. ".repeat(75)
        val partB = "بخش دوم کاتالوگ: " + "کمربند چرم گاوی اصل سگک استیل رنگ ثابت. ".repeat(55)
        val longText = "$partA\n\n$partB"
        assertTrue("Test payload must exceed 4096 chars", longText.length > 4096)

        val buttons = BaleInlineKeyboards.singleUrlButton("پرداخت امن", "https://zarinp.al/charmyar")

        // Enqueue responses for the 2 chunks
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":201}}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":202}}"""))

        val firstRes = service.sendMessage(
            token = testToken,
            chatId = "551122",
            text = longText,
            replyMarkup = buttons
        )
        assertTrue("Expected sendMessage success, got: ${firstRes.exceptionOrNull()}", firstRes.isSuccess)
        assertEquals(202L, firstRes.getOrThrow())
        assertEquals(2, server.requestCount)

        val req1Json = JSONObject(server.takeRequest().body.readUtf8())
        val req2Json = JSONObject(server.takeRequest().body.readUtf8())

        assertEquals("551122", req1Json.getString("chat_id"))
        assertEquals("551122", req2Json.getString("chat_id"))
        assertTrue(req1Json.getString("text").length <= 4096)
        assertTrue(req2Json.getString("text").length <= 4096)
        assertFalse("Intermediate chunk must NOT carry reply_markup", req1Json.has("reply_markup"))
        assertTrue("Last chunk MUST carry reply_markup", req2Json.has("reply_markup"))
        val btnUrl = req2Json.getJSONObject("reply_markup")
            .getJSONArray("inline_keyboard")
            .getJSONArray(0)
            .getJSONObject(0)
            .getString("url")
        assertEquals("https://zarinp.al/charmyar", btnUrl)

        // Re-sending the exact same long message -> OutboundGuard must skip ALL chunks (0 new HTTP calls)
        val duplicateRes = service.sendMessage(
            token = testToken,
            chatId = "551122",
            text = longText,
            replyMarkup = buttons
        )
        assertTrue(duplicateRes.isSuccess)
        assertEquals(202L, duplicateRes.getOrThrow())
        assertEquals("OutboundGuard must block duplicate delivery of all chunks", 2, server.requestCount)

        // Sending a new long message sharing the EXACT same first paragraph + a new second paragraph:
        // OutboundGuard must skip chunk 1 (already sent) and send ONLY chunk 2 (with buttons)!
        val partBUpdated = "بخش دوم به‌روزرسانی‌شده: " + "کفش چرم طبیعی مدل کلاسیک موجود شد. ".repeat(55)
        val updatedLongText = "$partA\n\n$partBUpdated"
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":203}}"""))

        val partialRes = service.sendMessage(
            token = testToken,
            chatId = "551122",
            text = updatedLongText,
            replyMarkup = buttons
        )
        assertTrue(partialRes.isSuccess)
        assertEquals(203L, partialRes.getOrThrow())
        assertEquals("Only the new chunk should have been transmitted", 3, server.requestCount)

        val req3Json = JSONObject(server.takeRequest().body.readUtf8())
        assertTrue(req3Json.getString("text").startsWith("بخش دوم به‌روزرسانی‌شده:"))
        assertTrue(req3Json.has("reply_markup"))
    }

    @Test
    fun getUpdatesBatch_sendsLongPollTimeout_andUsesReadTimeoutGreaterThanTimeout() = runBlocking {
        // 1. Verify readTimeout calculation is always strictly greater than timeout
        val shortBaseClient = OkHttpClient.Builder()
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
        val pollService = BaleBotService(
            baseUrl = server.url("/").toString().trimEnd('/'),
            retryBackoffBaseMs = 1L,
            client = shortBaseClient
        )
        val clientFor20s = pollService.buildLongPollClient(20)
        assertTrue(
            "readTimeout (${clientFor20s.readTimeoutMillis}ms) must be strictly greater than 20s timeout",
            clientFor20s.readTimeoutMillis > 20_000
        )
        assertEquals(35_000, clientFor20s.readTimeoutMillis)

        val clientFor40s = pollService.buildLongPollClient(40)
        assertEquals(55_000, clientFor40s.readTimeoutMillis)

        // 2. Default getUpdatesBatch sends timeout = 20 in JSON body
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":[]}"""))
        val resDefault = pollService.getUpdatesBatch(token = testToken, offset = 500L)
        assertTrue(resDefault is BaleApiResult.Success)
        val defaultBody = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals(BaleBotService.DEFAULT_LONG_POLL_TIMEOUT_SECONDS, defaultBody.getInt("timeout"))
        assertEquals(500L, defaultBody.getLong("offset"))

        // 3. Explicit short-poll timeout = 0 sends timeout = 0
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":[]}"""))
        val resShort = pollService.getUpdatesBatch(token = testToken, offset = 500L, timeoutSeconds = 0)
        assertTrue(resShort is BaleApiResult.Success)
        val shortBody = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals(0, shortBody.getInt("timeout"))
    }
}
