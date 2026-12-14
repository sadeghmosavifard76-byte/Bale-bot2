package com.example.ai

import com.example.data.local.PendingChannelProductStore
import com.example.data.model.BaleChannelPost
import com.example.data.model.ChannelAdminCheckResult
import com.example.data.remote.BaleApiResult
import com.example.data.remote.BaleBotService
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChannelMatchingAndForwardImportTest {

    private val extractor = ChannelProductAiExtractor(LeatherAiRepository())

    private val samplePost = BaleChannelPost(
        updateId = 1001L,
        messageId = 77L,
        chatId = "-10099887766",
        channelUsername = "charm_shop_ir",
        channelTitle = "کانال امپراطور چرم",
        text = "کیف اداری چرم گاوی مشکی قیمت ۴/۵ میلیون تومان"
    )

    @Test
    fun matchesConfiguredChannel_supportsNumericIdsWithAndWithoutPrefixAndPersianDigits() {
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("-10099887766")))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("99887766")))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("-99887766")))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("  -۱۰۰۹۹۸۸۷۷۶۶  ")))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("۹۹۸۸۷۷۶۶")))

        // Post without -100 prefix should also match configured -100 ID
        val bareIdPost = samplePost.copy(chatId = "99887766")
        assertTrue(extractor.matchesConfiguredChannel(bareIdPost, listOf("-10099887766")))

        // Different numeric ID must NOT match
        assertFalse(extractor.matchesConfiguredChannel(samplePost, listOf("-10011223344")))
        assertFalse(extractor.matchesConfiguredChannel(samplePost, listOf("11223344")))
    }

    @Test
    fun matchesConfiguredChannel_supportsAtUsernameAndBleIrLinksAndPostUrls() {
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("@charm_shop_ir")))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("@CHARM_SHOP_IR")))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("charm_shop_ir")))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("ble.ir/charm_shop_ir")))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("http://ble.ir/charm_shop_ir/")))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("https://ble.ir/charm_shop_ir")))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("https://www.ble.ir/@CHARM_SHOP_IR")))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("https://ble.ir/charm_shop_ir/142")))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("https://ble.ir/charm_shop_ir?utm_source=bale")))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("https://bale.ai/charm_shop_ir")))

        // Non-matching usernames and invite links must NOT match
        assertFalse(extractor.matchesConfiguredChannel(samplePost, listOf("@other_leather_channel")))
        assertFalse(extractor.matchesConfiguredChannel(samplePost, listOf("https://ble.ir/other_channel")))
        assertFalse(extractor.matchesConfiguredChannel(samplePost, listOf("https://ble.ir/join/AbCdEfGhIj")))
    }

    @Test
    fun matchesConfiguredChannel_acceptsAllChannelsWhenUnconfiguredOrWildcard() {
        assertTrue(extractor.matchesConfiguredChannel(samplePost, emptyList()))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("", "   ")))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("*")))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("همه")))
        assertTrue(extractor.matchesConfiguredChannel(samplePost, listOf("all")))
    }

    @Test
    fun normalizeChannelIdentifierForApi_convertsLinksUsernamesAndPersianIdsCleanly() {
        assertEquals("@charm_shop_ir", ChannelProductAiExtractor.normalizeChannelIdentifierForApi("https://ble.ir/charm_shop_ir/55"))
        assertEquals("@charm_shop_ir", ChannelProductAiExtractor.normalizeChannelIdentifierForApi("ble.ir/@charm_shop_ir?x=1"))
        assertEquals("@charm_shop_ir", ChannelProductAiExtractor.normalizeChannelIdentifierForApi("charm_shop_ir"))
        assertEquals("-10099887766", ChannelProductAiExtractor.normalizeChannelIdentifierForApi(" -۱۰۰۹۹۸۸۷۷۶۶ "))
        assertEquals("", ChannelProductAiExtractor.normalizeChannelIdentifierForApi("https://ble.ir/join/XYZ123"))
    }

    @Test
    fun baleBotService_parsesForwardedChannelPostsViaForwardFromChatWithoutCustomerPolluting() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """
                        {
                          "ok": true,
                          "result": [
                            {
                              "update_id": 8001,
                              "message": {
                                "message_id": 501,
                                "date": 1734000000,
                                "chat": { "id": 112233, "type": "private", "first_name": "مدیر فروشگاه" },
                                "from": { "id": 112233, "is_bot": false, "first_name": "مدیر", "last_name": "چرم" },
                                "forward_from_chat": {
                                  "id": -10055443322,
                                  "type": "channel",
                                  "title": "کانال قدیمی چرم",
                                  "username": "old_leather_ch"
                                },
                                "forward_from_message_id": 19,
                                "forward_date": 1700000000,
                                "caption": "کفش رسمی چرم گاوی مشکی سایز ۴۰ تا ۴۴ قیمت ۴ میلیون و ۲۰۰ هزار تومان",
                                "photo": [
                                  { "file_id": "fwd_small" },
                                  { "file_id": "fwd_large_photo_id" }
                                ]
                              }
                            }
                          ]
                        }
                        """.trimIndent()
                    )
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"ok":true,"result":{"file_path":"photos/fwd_19.jpg"}}""")
            )

            val token = "123456789:TestForwardToken_ABCDEF123456"
            val service = BaleBotService(
                baseUrl = server.url("/").toString().trimEnd('/'),
                retryBackoffBaseMs = 1L
            )
            val res = service.getUpdatesBatch(token, offset = null)
            assertTrue(res is BaleApiResult.Success)
            val batch = (res as BaleApiResult.Success).data

            assertTrue("Forwarded channel post must NOT enter customer chat messages", batch.messages.isEmpty())
            assertEquals(1, batch.channelPosts.size)

            val fwdPost = batch.channelPosts.first()
            assertTrue(fwdPost.isForwarded)
            assertEquals(19L, fwdPost.messageId)
            assertEquals("-10055443322", fwdPost.chatId)
            assertEquals("old_leather_ch", fwdPost.channelUsername)
            assertEquals("کانال قدیمی چرم", fwdPost.channelTitle)
            assertEquals("fwd_large_photo_id", fwdPost.photoFileId)
            assertEquals("photos/fwd_19.jpg", fwdPost.photoDownloadUrl)
            assertFalse("Token must never be stored in photoDownloadUrl", fwdPost.photoDownloadUrl.orEmpty().contains(token))
            assertEquals("112233", fwdPost.forwardedByChatId)

            // Verify ChannelProductAiExtractor extracts product draft from forwarded post
            val draft = extractor.extractProductDraft(
                post = fwdPost,
                shopName = "امپراطور چرم",
                aiConfig = AiRequestConfig(),
                localPhotoUri = "file:///cache/fwd_19.jpg",
                forceIncludeAsProduct = true
            )
            assertNotNull(draft)
            assertEquals(4_200_000L, draft!!.priceToman)
            assertEquals("old_leather_ch", draft.sourceChannelUsername)
            assertEquals(19L, draft.sourceMessageId)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun checkBotAdminInChannel_usesGetChatMemberAndNormalizesBleIrLink() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            // 1) getMe
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"ok":true,"result":{"id":777001,"is_bot":true,"first_name":"CharmBot","username":"charm_bot"}}"""
                )
            )
            // 2) getChat
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"ok":true,"result":{"id":-10099887766,"type":"channel","title":"کانال امپراطور چرم","username":"charm_shop_ir"}}"""
                )
            )
            // 3) getChatMember -> administrator
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"ok":true,"result":{"status":"administrator","can_post_messages":true}}"""
                )
            )

            val service = BaleBotService(
                baseUrl = server.url("/").toString().trimEnd('/'),
                retryBackoffBaseMs = 1L
            )
            val check = service.checkBotAdminInChannel(
                token = "123456789:TestAdminToken_ABCDEF123456",
                channelIdOrUsername = "https://ble.ir/charm_shop_ir"
            )
            assertTrue(check.isSuccess)
            val result = check.getOrThrow()
            assertEquals(true, result.isBotAdmin)
            assertEquals("-10099887766", result.chatId)
            assertEquals("charm_shop_ir", result.channelUsername)
            assertEquals("administrator", result.memberStatus)

            // Verify getChat received normalized @charm_shop_ir
            server.takeRequest() // getMe
            val getChatBody = server.takeRequest().body.readUtf8()
            assertTrue(getChatBody.contains("@charm_shop_ir"))
            val getMemberPath = server.takeRequest().path.orEmpty()
            assertTrue(getMemberPath.endsWith("/getChatMember"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun pendingChannelProductStore_recordsAdminStatusLastPostAndPersianRejectionLogs() {
        val tmpFile = File.createTempFile("pending_ch_status_test_", ".json")
        tmpFile.delete()
        try {
            val store = PendingChannelProductStore(tmpFile)
            store.recordAdminCheck(
                ChannelAdminCheckResult(
                    channelQuery = "@charm_shop_ir",
                    chatId = "-10099887766",
                    channelTitle = "کانال امپراطور چرم",
                    channelUsername = "charm_shop_ir",
                    isBotAdmin = true,
                    memberStatus = "administrator",
                    detailFa = "ربات ادمین کانال است."
                )
            )

            val rejectedPost = samplePost.copy(
                messageId = 81L,
                isForwarded = true,
                text = "اطلاعیه تعطیلی فروشگاه"
            )
            store.recordPostRejected(rejectedPost, "پست به عنوان معرفی محصول تشخیص داده نشد.")

            val status = store.channelStatuses.value.firstOrNull { it.resolvedChatId == "-10099887766" }
            assertNotNull(status)
            assertEquals(true, status!!.isBotAdmin)
            assertEquals(81L, status.lastPostMessageId)
            assertTrue(status.lastErrorFa.contains("تشخیص داده نشد"))

            val errorLog = store.extractionLogs.value.firstOrNull { it.isError }
            assertNotNull(errorLog)
            assertTrue(errorLog!!.messageFa.contains("پست فورواردشده #81 رد شد"))
            assertTrue(errorLog.messageFa.contains("تشخیص داده نشد"))
        } finally {
            tmpFile.delete()
        }
    }
}
