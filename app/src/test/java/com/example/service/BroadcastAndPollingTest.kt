package com.example.service

import android.app.Notification
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.VoiceAudioHelper
import com.example.data.model.BroadcastStatus
import com.example.data.remote.BaleApiResult
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleRateLimitException
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BroadcastAndPollingTest {

    // --- 1. Broadcast Pause / Resume + Zero-Duplicate Prevention ---
    @Test
    fun broadcastEngine_pauseAndResume_completesWithoutDuplicates() = runBlocking {
        val deliveredLog = mutableListOf<String>()
        lateinit var engine: BroadcastEngine
        engine = BroadcastEngine(
            sender = { chatId, _ ->
                deliveredLog.add(chatId)
                // Trigger Pause right after delivering the 2nd recipient
                if (deliveredLog.size == 2) {
                    engine.requestPause()
                }
                Result.success(deliveredLog.size.toLong())
            },
            delayFn = { /* instant for deterministic test */ }
        )

        val request = BroadcastRequest(
            title = "جشنواره VIP چرم",
            messageText = "تخفیف ۲۰ درصدی کیف و کفش چرم",
            segmentLabel = "مشتریان VIP",
            // Intentionally include duplicates + whitespace
            recipients = listOf("101", "102", "102 ", "103", "104", "105", "101"),
            rateLimitDelayMs = 300L
        )

        val firstRun = engine.startNewCampaign(request)
        assertTrue("Campaign must report paused", firstRun.paused)
        assertFalse("Campaign must not be completed while paused", firstRun.completed)
        assertEquals(listOf("101", "102"), deliveredLog)
        assertTrue("State should allow resume", engine.state.value.canResume)
        assertEquals(2, engine.state.value.sent)
        assertEquals(5, engine.state.value.total)

        // Resume remaining 3 recipients
        val resumedRun = engine.resumeCampaign(updatedRateLimitMs = 500L)
        assertTrue("Resumed campaign must complete", resumedRun.completed)
        assertFalse("Completed campaign must not be paused", resumedRun.paused)
        assertEquals(listOf("101", "102", "103", "104", "105"), deliveredLog)
        assertEquals("Zero duplicates allowed", deliveredLog.distinct().size, deliveredLog.size)

        val log = resumedRun.campaignLog
        assertNotNull(log)
        assertEquals(5, log!!.recipientCount)
        assertEquals(5, log.deliveredCount)
        assertEquals(0, log.failedCount)
        assertEquals(BroadcastStatus.SENT, log.statusEnum())
    }

    // --- 2. Rate Limiter & HTTP 429 retry_after Compliance ---
    @Test
    fun broadcastEngine_respectsConfiguredRateLimitAnd429RetryAfter() = runBlocking {
        val recordedDelays = mutableListOf<Long>()
        val attemptsPerChat = mutableMapOf<String, Int>()
        val engine = BroadcastEngine(
            sender = { chatId, _ ->
                val attempt = (attemptsPerChat[chatId] ?: 0) + 1
                attemptsPerChat[chatId] = attempt
                if (chatId == "202" && attempt == 1) {
                    Result.failure(BaleRateLimitException(retryAfterSeconds = 2, message = "429 Too Many Requests"))
                } else {
                    Result.success(attempt.toLong())
                }
            },
            delayFn = { ms -> recordedDelays.add(ms) }
        )

        val outcome = engine.startNewCampaign(
            BroadcastRequest(
                title = "تست ۴۲۹",
                messageText = "سلام",
                segmentLabel = "همه",
                recipients = listOf("201", "202", "203"),
                rateLimitDelayMs = 450L
            )
        )

        assertTrue(outcome.completed)
        assertEquals(3L, outcome.campaignLog?.deliveredCount)
        assertEquals(0L, outcome.campaignLog?.failedCount)
        assertEquals(1, engine.state.value.rateLimitHits)
        // Must contain normal rate-limit spacing (450ms) AND the 2000ms retry_after wait
        assertTrue("Expected 450ms rate limit delay", recordedDelays.contains(450L))
        assertTrue("Expected >= 2000ms retry_after backoff", recordedDelays.any { it >= 2000L })
    }

    @Test
    fun baleBotService_parses429RetryAfterFromJsonPayload() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            repeat(3) {
                server.enqueue(
                    MockResponse()
                        .setResponseCode(429)
                        .setHeader("Retry-After", "3")
                        .setBody("""{"ok":false,"error_code":429,"description":"Too Many Requests","parameters":{"retry_after":3}}""")
                )
            }
            val service = BaleBotService(
                baseUrl = server.url("/").toString(),
                retryBackoffBaseMs = 5L
            )
            val result = service.getMeTyped("123456:ABCDEF_valid_token_9876543210")
            assertTrue(result is BaleApiResult.Error)
            val err = result as BaleApiResult.Error
            assertEquals(429, err.httpCode)
            assertEquals(3, err.retryAfterSeconds)
            assertTrue(err.isRetryable)
            assertTrue(err.userMessageFa.contains("۴۲۹"))
        } finally {
            server.shutdown()
        }
    }

    // --- 3. Android 15 dataSync onTimeout(startId, fgsType) + Lock-Screen Notification Privacy ---
    @Test
    fun balePollingService_android15OnTimeout_stopsAndTriggersWorkManagerFallback() {
        val controller = Robolectric.buildService(BalePollingService::class.java).create()
        val service = controller.get()

        var fallbackScheduled = false
        service.handleDataSyncTimeout(
            startId = 7,
            fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            scheduleWorkFallback = { fallbackScheduled = true }
        )

        assertTrue("WorkManager fallback must be scheduled on Android 15 dataSync timeout", fallbackScheduled)
        assertFalse("Foreground service must stop running after onTimeout", BalePollingService.isRunning.value)
        val state = BalePollingService.serviceState.value
        assertTrue(state.timedOutByAndroid15)
        assertTrue(state.workManagerFallbackActive)
        assertTrue(state.statusNoteFa.contains("WorkManager"))
        assertTrue(state.statusNoteFa.contains("اندروید ۱۵"))

        // Verify lock-screen notification privacy: VISIBILITY_SECRET + zero customer PII
        val notif = service.buildLockScreenSafeNotification(processed = 4, replied = 2)
        assertEquals(NotificationCompat.VISIBILITY_SECRET, notif.visibility)
        val title = notif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = notif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertTrue(text.contains("4") && text.contains("2"))
        assertFalse("Notification must not leak mobile numbers", text.contains("09"))
        assertFalse("Notification must not leak customer chat IDs", title.contains("chat_id"))
        assertTrue("Notification must include Stop action", (notif.actions?.size ?: 0) >= 1)

        controller.destroy()
    }

    // --- 4. Internal App Storage Media Periodic Cleanup ---
    @Test
    fun voiceAudioHelper_cleanupOldMediaFiles_deletesExpiredFilesAndKeepsRecentOnes() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val helper = VoiceAudioHelper(context)
        val now = 1_750_000_000_000L

        val oldFile = helper.saveDownloadedMedia("old_voice", "ogg", ByteArray(2048) { 1 })
        val freshFile = helper.saveDownloadedMedia("fresh_voice", "ogg", ByteArray(2048) { 2 })

        // Backdate oldFile to 10 days ago
        oldFile.setLastModified(now - 10L * 24L * 60L * 60L * 1000L)
        freshFile.setLastModified(now - 1L * 60L * 60L * 1000L)

        // Verify stored strictly inside app-internal filesDir
        assertTrue(oldFile.absolutePath.startsWith(context.filesDir.absolutePath))
        assertTrue(freshFile.absolutePath.startsWith(context.filesDir.absolutePath))

        val deleted = helper.cleanupOldMediaFiles(maxAgeDays = 7L, nowMs = now)
        assertTrue("Expected at least 1 stale file deleted", deleted >= 1)
        assertFalse("Stale file (>7 days) must be removed", oldFile.exists())
        assertTrue("Recent file (<7 days) must be kept", freshFile.exists())

        // Clean up test artifact
        freshFile.delete()
        helper.release()
    }

    @Test
    fun broadcastRecipientResolver_resolvesPrivateUsernameToCrmChatIdAndNormalizesChannel() {
        val crmThreads = listOf(
            com.example.data.model.CrmCustomerThread(
                chatId = "636166861",
                displayName = "سید",
                username = "newsasan2",
                totalMessageCount = 12,
                incomingCount = 6,
                outgoingCount = 6,
                photoCount = 0,
                voiceCount = 0,
                autoRepliedCount = 4,
                lastMessageText = "سلام",
                lastMessageEpoch = 1_750_000_000L,
                primaryTopic = com.example.data.model.CrmTopic.GENERAL,
                leadStage = com.example.data.model.CrmLeadStage.REPEAT_VIP,
                extractedInsights = emptyList(),
                messages = emptyList()
            )
        )

        val resolved = BroadcastRecipientResolver.resolveRecipients(
            rawTargets = listOf("@newsasan2", "636166861", "https://ble.ir/charm_emperator", "@charm_emperator"),
            crmThreads = crmThreads
        )
        assertEquals(listOf("636166861", "@charm_emperator"), resolved)
    }

    @Test
    fun broadcastEngine_capturesAndSurfacesPerRecipientFailureReasons() = runBlocking {
        val engine = BroadcastEngine(
            sender = { chatId, _ ->
                if (chatId == "@charm_emperator") {
                    Result.failure(IllegalStateException("ربات مجوز ارسال به این کانال را ندارد (۴۰۳)"))
                } else {
                    Result.success(99L)
                }
            },
            delayFn = { }
        )

        val outcome = engine.startNewCampaign(
            BroadcastRequest(
                title = "تست خطا",
                messageText = "سلام",
                segmentLabel = "همه",
                recipients = listOf("636166861", "@charm_emperator"),
                rateLimitDelayMs = 200L
            )
        )

        assertTrue(outcome.completed)
        assertEquals(1L, outcome.campaignLog?.deliveredCount)
        assertEquals(1L, outcome.campaignLog?.failedCount)
        assertTrue(outcome.failureReasons["@charm_emperator"].orEmpty().contains("۴۰۳"))
        assertTrue(engine.state.value.lastNoteFa.contains("@charm_emperator"))
    }

    @Test
    fun baleBotService_getUpdatesBatch_routesChannelTypeMessageToChannelPostsAndSkipsBots() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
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
                                "message_id": 55,
                                "date": 1750000000,
                                "chat": {"id": -100999, "type": "channel", "title": "امپراطور چرم", "username": "charm_emperator"},
                                "text": "کیف دوشی چرم گاوی قیمت ۳,۵۰۰,۰۰۰ تومان"
                              }
                            },
                            {
                              "update_id": 1002,
                              "message": {
                                "message_id": 56,
                                "date": 1750000001,
                                "from": {"id": 777, "is_bot": true, "first_name": "OtherBot"},
                                "chat": {"id": 777, "type": "private"},
                                "text": "bot ping"
                              }
                            },
                            {
                              "update_id": 1003,
                              "message": {
                                "message_id": 57,
                                "date": 1750000002,
                                "from": {"id": 636166861, "is_bot": false, "first_name": "سید", "username": "newsasan2"},
                                "chat": {"id": 636166861, "type": "private"},
                                "text": "سلام"
                              }
                            }
                          ]
                        }
                        """.trimIndent()
                    )
            )
            val service = BaleBotService(baseUrl = server.url("/").toString(), retryBackoffBaseMs = 5L)
            val batchRes = service.getUpdatesBatch("123456:ABCDEF_valid_token_9876543210")
            assertTrue(batchRes is BaleApiResult.Success)
            val batch = (batchRes as BaleApiResult.Success).data
            assertEquals(1, batch.channelPosts.size)
            assertEquals("charm_emperator", batch.channelPosts.first().channelUsername)
            assertEquals(1, batch.messages.size)
            assertEquals("636166861", batch.messages.first().chatId)
            assertEquals("سلام", batch.messages.first().text)
        } finally {
            server.shutdown()
        }
    }
}
