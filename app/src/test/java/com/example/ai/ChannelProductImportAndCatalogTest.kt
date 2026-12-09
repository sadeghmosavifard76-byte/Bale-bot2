package com.example.ai

import com.example.data.local.PendingChannelProductStore
import com.example.data.model.BaleChannelPost
import com.example.data.model.LeatherType
import com.example.data.model.PendingChannelProduct
import com.example.data.model.ProductCategory
import com.example.data.remote.BaleApiResult
import com.example.data.remote.BaleBotService
import com.example.data.repository.StarterProductCatalog
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChannelProductImportAndCatalogTest {

    @Test
    fun starterCatalog_contains20DistinctModelsCoveringAllCategoriesAndLeatherTypes() {
        val products = StarterProductCatalog.buildDomainProducts("test_uid")
        assertEquals(20, products.size)
        assertEquals(20, products.map { it.id }.distinct().size)

        val categories = products.map { it.categoryEnum() }.toSet()
        assertEquals(ProductCategory.entries.toSet(), categories)

        val leathers = products.map { it.leatherTypeEnum() }.toSet()
        assertEquals(LeatherType.entries.toSet(), leathers)

        assertTrue(products.all { it.priceToman > 0L && it.title.isNotBlank() && it.description.isNotBlank() })
    }

    @Test
    fun persianPriceParser_parsesMillionThousandFormattedAndRialCorrectly() {
        assertEquals(4_500_000L, ChannelProductAiExtractor.parsePersianPriceToman("قیمت: ۴/۵ میلیون تومان"))
        assertEquals(3_200_000L, ChannelProductAiExtractor.parsePersianPriceToman("قیمت ویژه ۳،۲۰۰،۰۰۰ تومان"))
        assertEquals(980_000L, ChannelProductAiExtractor.parsePersianPriceToman("فقط ۹۸۰ هزار تومان"))
        assertEquals(4_500_000L, ChannelProductAiExtractor.parsePersianPriceToman("۴۵,۰۰۰,۰۰۰ ریال"))
    }

    @Test
    fun channelExtractor_matchesConfiguredChannelsAndMergesAiJson() {
        val extractor = ChannelProductAiExtractor(LeatherAiRepository())
        val post = BaleChannelPost(
            updateId = 101L,
            messageId = 55L,
            chatId = "-100998877",
            channelUsername = "charm_shop_ir",
            channelTitle = "کانال رسمی چرم",
            text = "کیف اداری چرم گاوی مدل جدید\nرنگ: مشکی، عسلی\nقیمت: ۶/۲ میلیون تومان"
        )

        assertTrue(extractor.matchesConfiguredChannel(post, listOf("@charm_shop_ir")))
        assertTrue(extractor.matchesConfiguredChannel(post, listOf("https://ble.ir/charm_shop_ir")))
        assertTrue(extractor.matchesConfiguredChannel(post, listOf("-100998877")))
        assertFalse(extractor.matchesConfiguredChannel(post, listOf("@other_channel")))

        val heuristic = extractor.parseHeuristically(post)
        assertEquals(6_200_000L, heuristic.priceToman)
        assertEquals(ProductCategory.BAGS_MEN.name, heuristic.category)
        assertEquals(LeatherType.COWHIDE.name, heuristic.leatherType)

        val aiJson = """
            {
              "is_product": true,
              "confidence": 95,
              "title": "کیف اداری چرم گاوی دست‌دوز مدل پرستیژ",
              "category": "BAGS_MEN",
              "leather_type": "COWHIDE",
              "price_toman": 6200000,
              "stock_count": 8,
              "sizes": "۴۰×۳۰ سانتی‌متر",
              "colors": "مشکی، عسلی",
              "description": "چرم گاوی طبیعی درجه یک با یراق برنجی و گارانتی دوخت.",
              "payment_url": "https://zarinp.al/charmyar",
              "ai_note": "ابعاد استاندارد و توضیحات فنی توسط AI تکمیل شد."
            }
        """.trimIndent()

        val merged = extractor.mergeAiJsonWithHeuristic(aiJson, heuristic, forceIncludeAsProduct = false)
        assertNotNull(merged)
        assertTrue(merged!!.aiCompleted)
        assertEquals(95, merged.aiConfidence)
        assertEquals("کیف اداری چرم گاوی دست‌دوز مدل پرستیژ", merged.title)
        assertEquals(8L, merged.stockCount)
        assertEquals("https://zarinp.al/charmyar", merged.paymentUrl)

        val nonProduct = extractor.mergeAiJsonWithHeuristic(
            rawJson = """{"is_product": false, "confidence": 90}""",
            heuristic = heuristic,
            forceIncludeAsProduct = false
        )
        assertNull(nonProduct)
    }

    @Test
    fun baleBotService_parsesChannelPostFromGetUpdatesBatch() = runBlocking {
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
                              "update_id": 5001,
                              "channel_post": {
                                "message_id": 88,
                                "date": 1730000000,
                                "chat": {
                                  "id": -100123456789,
                                  "type": "channel",
                                  "title": "کانال چرم بازویار",
                                  "username": "bazoyar_leather"
                                },
                                "caption": "کفش لوفر چرم جیر سرمه‌ای سایز ۴۰ تا ۴۴ قیمت ۳,۹۵۰,۰۰۰ تومان",
                                "photo": [
                                  {"file_id": "small_id"},
                                  {"file_id": "large_photo_id"}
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
                    .setBody("""{"ok":true,"result":{"file_path":"photos/shoe_88.jpg"}}""")
            )

            val service = BaleBotService(
                baseUrl = server.url("/").toString().trimEnd('/'),
                retryBackoffBaseMs = 1L
            )
            val batchRes = service.getUpdatesBatch("123456789:ABCDEF1234567890_validToken", offset = null)
            assertTrue(batchRes is BaleApiResult.Success)
            val batch = (batchRes as BaleApiResult.Success).data
            assertEquals(1, batch.channelPosts.size)
            val post = batch.channelPosts.first()
            assertEquals(88L, post.messageId)
            assertEquals("bazoyar_leather", post.channelUsername)
            assertEquals("large_photo_id", post.photoFileId)
            assertTrue(post.photoDownloadUrl.orEmpty().endsWith("photos/shoe_88.jpg"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun pendingChannelProductStore_persistsDeduplicatesAndRemovesDrafts() {
        val tmpFile = File.createTempFile("pending_ch_test_", ".json")
        tmpFile.delete()
        try {
            val store1 = PendingChannelProductStore(tmpFile)
            val draft = PendingChannelProduct(
                id = "ch_-1001_42",
                sourceChannelId = "-1001",
                sourceChannelUsername = "shop_ch",
                sourceMessageId = 42L,
                title = "کیف پول چرم بزی",
                priceToman = 1_200_000L,
                aiCompleted = true,
                aiConfidence = 91
            )
            assertTrue(store1.upsertPending(draft))
            assertTrue(store1.hasSeenPost("-1001", 42L))

            // Reload from disk to verify atomic persistence
            val store2 = PendingChannelProductStore(tmpFile)
            assertEquals(1, store2.pendingProducts.value.size)
            assertEquals("کیف پول چرم بزی", store2.pendingProducts.value.first().title)
            assertTrue(store2.hasSeenPost("-1001", 42L))

            store2.removePending(draft.id)
            assertTrue(store2.pendingProducts.value.isEmpty())
            assertTrue(store2.hasSeenPost("-1001", 42L))
        } finally {
            tmpFile.delete()
        }
    }
}
