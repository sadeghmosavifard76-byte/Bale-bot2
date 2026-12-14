package com.example.ai

import com.example.data.local.ChannelPublishStore
import com.example.data.local.ScheduledChannelPost
import com.example.data.model.BotSettings
import com.example.data.model.LeatherProduct
import com.example.data.model.LeatherType
import com.example.data.model.ProductCategory
import com.example.data.remote.BaleBotService
import com.example.data.remote.ChannelPostButtonSpec
import com.example.data.remote.ChannelPostButtonType
import com.example.data.remote.ChannelPostTemplateConfig
import com.example.data.remote.OutboundGuard
import com.example.service.ChannelProductPublisher
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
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
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChannelControlledPublishTest {

    private lateinit var server: MockWebServer
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tempDir = Files.createTempDirectory("channel_publish_test").toFile()
    }

    @After
    fun tearDown() {
        server.shutdown()
        tempDir.deleteRecursively()
    }

    private fun sampleProduct(
        id: String = "prod_bag_42",
        imageUrl: String? = "https://cdn.example.com/bag42.jpg"
    ) = LeatherProduct(
        id = id,
        title = "کیف دوشی چرم طبیعی مدل آرتا",
        category = ProductCategory.BAGS_WOMEN.name,
        leatherType = LeatherType.COWHIDE.name,
        priceToman = 3_850_000L,
        stockCount = 4L,
        colors = "عسلی، مشکی",
        sizes = "متوسط",
        description = "دست‌دوز با چرم گاوی درجه یک",
        imageUrl = imageUrl
    )

    @Test
    fun defaultTemplateHasThreeOrderedButtonsAndAutoPublishOffByDefault() {
        val defaultSettings = BotSettings()
        assertFalse(
            "Auto-publish to channel MUST be OFF by default",
            defaultSettings.autoPublishChannelProductsEnabled
        )

        val config = defaultSettings.channelPostTemplateConfig()
        assertFalse(config.autoPublishNewProductsEnabled)
        val buttons = config.orderedButtons()
        assertEquals(3, buttons.size)
        assertEquals(ChannelPostButtonType.ORDER, buttons[0].type)
        assertEquals(ChannelPostButtonType.ASK_BOT, buttons[1].type)
        assertEquals(ChannelPostButtonType.CATALOG, buttons[2].type)
        assertTrue(buttons.all { it.enabled })
    }

    @Test
    fun customButtonsEditTextCountOrderRoundTripAndBuildKeyboard() {
        val customButtons = listOf(
            ChannelPostButtonSpec(
                id = "btn_catalog",
                type = ChannelPostButtonType.CATALOG,
                label = "🛍 همه مدل‌ها",
                enabled = true,
                orderIndex = 0
            ),
            ChannelPostButtonSpec(
                id = "btn_ask_bot",
                type = ChannelPostButtonType.ASK_BOT,
                label = "سوال از مشاور",
                enabled = false,
                orderIndex = 1
            ),
            ChannelPostButtonSpec(
                id = "btn_order",
                type = ChannelPostButtonType.ORDER,
                label = "⚡ خرید فوری این کیف",
                enabled = true,
                orderIndex = 2
            )
        )
        val config = ChannelPostTemplateConfig(
            autoPublishNewProductsEnabled = false,
            defaultTargetChannel = "@charm_gallery",
            buttons = customButtons
        )

        val json = config.toButtonsJson()
        val parsed = ChannelPostTemplateConfig.parseButtonsJson(json)
        assertEquals(3, parsed.size)
        assertEquals(ChannelPostButtonType.CATALOG, parsed[0].type)
        assertEquals("🛍 همه مدل‌ها", parsed[0].effectiveLabel())
        assertFalse(parsed[1].enabled)
        assertEquals(ChannelPostButtonType.ORDER, parsed[2].type)
        assertEquals("⚡ خرید فوری این کیف", parsed[2].effectiveLabel())

        val keyboard = ChannelPostTemplateConfig(buttons = parsed)
            .buildChannelPostInlineKeyboard(sampleProduct(), botUsername = "@charmyar_bot")
        assertNotNull(keyboard)
        val rows = keyboard!!.getJSONArray("inline_keyboard")
        assertEquals("Disabled button must not be included", 2, rows.length())

        val firstBtn = rows.getJSONArray(0).getJSONObject(0)
        assertEquals("🛍 همه مدل‌ها", firstBtn.getString("text"))
        assertEquals("https://ble.ir/charmyar_bot?start=catalog", firstBtn.getString("url"))

        val secondBtn = rows.getJSONArray(1).getJSONObject(0)
        assertEquals("⚡ خرید فوری این کیف", secondBtn.getString("text"))
        assertEquals("https://ble.ir/charmyar_bot?start=ord_prod_bag_42", secondBtn.getString("url"))

        // Without botUsername -> safe validated callback_data fallback
        val fallbackKb = ChannelPostTemplateConfig(buttons = parsed)
            .buildChannelPostInlineKeyboard(sampleProduct(), botUsername = "")
        val fbFirst = fallbackKb!!.getJSONArray("inline_keyboard").getJSONArray(0).getJSONObject(0)
        assertTrue(fbFirst.optString("callback_data").isNotBlank())
    }

    @Test
    fun publishProductPostSendsInlineButtonsAndOutboundGuardBlocksDuplicates() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"ok":true,"result":{"message_id":777}}""")
        )

        val guard = OutboundGuard()
        val baleService = BaleBotService(
            baseUrl = server.url("/").toString(),
            retryBackoffBaseMs = 5L,
            outboundGuard = guard
        )
        val storeFile = File(tempDir, "publish_store.json")
        val store = ChannelPublishStore(storeFile)
        val publisher = ChannelProductPublisher(
            appContext = null,
            baleService = baleService,
            outboundGuard = guard,
            publishStore = store
        )

        val settings = BotSettings(
            botToken = "123456:TEST_TOKEN_ABCDEFGH12345",
            botUsername = "charmyar_bot",
            shopName = "چرم امپراتور"
        )
        val product = sampleProduct()
        val caption = ChannelPostTemplateConfig.buildDefaultPostText(product, settings.shopName)
        val buttons = ChannelPostTemplateConfig.defaultButtons()

        // First publish -> hits Bale API once with photo + inline buttons
        val first = publisher.publishProductPost(
            product = product,
            channelTarget = "https://ble.ir/charm_gallery",
            captionText = caption,
            buttons = buttons,
            settings = settings
        )
        assertTrue(first.success)
        assertFalse(first.skippedAsDuplicate)
        assertEquals(777L, first.messageId)
        assertEquals("@charm_gallery", first.normalizedChannel)
        assertEquals(1, server.requestCount)

        val req = server.takeRequest()
        assertTrue(req.path.orEmpty().endsWith("/sendPhoto"))
        val reqBody = JSONObject(req.body.readUtf8())
        assertEquals("@charm_gallery", reqBody.getString("chat_id"))
        assertEquals("https://cdn.example.com/bag42.jpg", reqBody.getString("photo"))
        val markupRows = reqBody.getJSONObject("reply_markup").getJSONArray("inline_keyboard")
        assertEquals(3, markupRows.length())

        // Second identical publish -> blocked by OutboundGuard (ZERO extra HTTP calls!)
        val second = publisher.publishProductPost(
            product = product,
            channelTarget = "@charm_gallery",
            captionText = caption,
            buttons = buttons,
            settings = settings
        )
        assertTrue(second.success)
        assertTrue(second.skippedAsDuplicate)
        assertEquals(777L, second.messageId)
        assertEquals("Duplicate publish MUST NOT trigger a second HTTP request", 1, server.requestCount)

        // Both attempts recorded in persistent publish log
        val logs = store.publishLogs.value
        assertEquals(2, logs.size)
        assertTrue(logs[0].skippedAsDuplicate)
        assertFalse(logs[1].skippedAsDuplicate)
        assertEquals("@charm_gallery", logs[0].channelTarget)
        assertTrue(logs[0].timestampEpochMs > 0L)
    }

    @Test
    fun publishFailureIsLoggedAndReleasesGuardForRetry() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setBody("""{"ok":false,"description":"Forbidden: not enough rights"}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"ok":true,"result":{"message_id":888}}""")
        )

        val guard = OutboundGuard()
        val baleService = BaleBotService(
            baseUrl = server.url("/").toString(),
            retryBackoffBaseMs = 5L,
            outboundGuard = guard
        )
        val store = ChannelPublishStore(File(tempDir, "failure_retry_store.json"))
        val publisher = ChannelProductPublisher(
            appContext = null,
            baleService = baleService,
            outboundGuard = guard,
            publishStore = store
        )

        val settings = BotSettings(
            botToken = "123456:TEST_TOKEN_ABCDEFGH12345",
            botUsername = "charmyar_bot"
        )
        val product = sampleProduct(imageUrl = null)
        val buttons = ChannelPostTemplateConfig.defaultButtons()

        val failed = publisher.publishProductPost(
            product = product,
            channelTarget = "@my_channel",
            captionText = "متن تستی محصول",
            buttons = buttons,
            settings = settings
        )
        assertFalse(failed.success)
        assertEquals(1, server.requestCount)
        assertFalse(store.publishLogs.value.first().success)

        // Retry after fixing permissions must succeed (guard was released on definitive 403 failure)
        val retried = publisher.publishProductPost(
            product = product,
            channelTarget = "@my_channel",
            captionText = "متن تستی محصول",
            buttons = buttons,
            settings = settings
        )
        assertTrue(retried.success)
        assertFalse(retried.skippedAsDuplicate)
        assertEquals(888L, retried.messageId)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun scheduledPostLifecyclePersistenceAndExecution() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"ok":true,"result":{"message_id":999}}""")
        )

        val storeFile = File(tempDir, "scheduled_store.json")
        val store = ChannelPublishStore(storeFile)
        val dueTime = 1_700_000_000_000L
        val secretToken = "998877:SUPER_SECRET_BOT_TOKEN_123456"

        val scheduled = store.enqueueScheduledPost(
            ScheduledChannelPost(
                id = "sched_1",
                productId = "p_1",
                productTitle = "کفش چرم رسمی",
                priceToman = 4_200_000L,
                imageUrl = "https://tapi.bale.ai/file/bot$secretToken/photos/shoe.jpg",
                channelTarget = "@leather_shop",
                captionText = "کفش چرم رسمی دست‌دوز",
                buttonsJson = ChannelPostTemplateConfig().toButtonsJson(),
                scheduledForEpochMs = dueTime
            )
        )
        val futurePost = store.enqueueScheduledPost(
            ScheduledChannelPost(
                id = "sched_2",
                productId = "p_2",
                productTitle = "کمربند چرم",
                priceToman = 950_000L,
                channelTarget = "@leather_shop",
                captionText = "کمربند چرم طبیعی",
                buttonsJson = ChannelPostTemplateConfig().toButtonsJson(),
                scheduledForEpochMs = dueTime + 3_600_000L
            )
        )

        // Verify persisted file never contains raw bot token
        val persistedRaw = storeFile.readText(Charsets.UTF_8)
        assertFalse("Bot token MUST NEVER be written to publish store", persistedRaw.contains(secretToken))

        // Reload from disk and check due queue
        val reloadedStore = ChannelPublishStore(storeFile)
        val due = reloadedStore.getDueScheduledPosts(nowEpochMs = dueTime + 1_000L)
        assertEquals(1, due.size)
        assertEquals(scheduled.id, due[0].id)

        // Cancel second post
        reloadedStore.cancelScheduledPost(futurePost.id)
        assertEquals(
            ScheduledChannelPost.STATUS_CANCELLED,
            reloadedStore.getScheduledPostById(futurePost.id)?.status
        )

        // Execute due post via publisher
        val guard = OutboundGuard()
        val baleService = BaleBotService(
            baseUrl = server.url("/").toString(),
            retryBackoffBaseMs = 5L,
            outboundGuard = guard
        )
        val publisher = ChannelProductPublisher(
            appContext = null,
            baleService = baleService,
            outboundGuard = guard,
            publishStore = reloadedStore
        )
        val settings = BotSettings(botToken = secretToken, botUsername = "charmyar_bot")
        val outcome = publisher.executeScheduledPost(due[0], settings)

        assertTrue(outcome.success)
        assertEquals(999L, outcome.messageId)
        assertEquals(
            ScheduledChannelPost.STATUS_SENT,
            reloadedStore.getScheduledPostById(scheduled.id)?.status
        )
        assertTrue(reloadedStore.publishLogs.value.first().isScheduledRun)
    }
}
