package com.example.service

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiRequestConfig
import com.example.ai.GapGptClient
import com.example.ai.LeatherAiRepository
import com.example.ai.TtsConfig
import com.example.ai.TtsProvider
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.GroupManagementStore
import com.example.data.local.KnowledgeBaseStore
import com.example.data.local.SecretStore
import com.example.data.local.database.CharmYarDatabase
import com.example.data.model.ActiveResponderStatus
import com.example.data.model.BotSettings
import com.example.data.model.ResponderMode
import com.example.data.remote.BotServerApiClient
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ResponderModeAndVoiceFixTest {

    private lateinit var context: Context
    private lateinit var server: MockWebServer
    private lateinit var apiClient: BotServerApiClient
    private lateinit var db: CharmYarDatabase
    private lateinit var secretStore: SecretStore
    private lateinit var prefsRepo: BotPreferencesRepository
    private lateinit var kbStore: KnowledgeBaseStore
    private lateinit var groupStore: GroupManagementStore
    private lateinit var groupFile: File
    private lateinit var samplePhoto: File

    private val adminKey = "ADM_STAGEB_TEST_KEY"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        server = MockWebServer().apply { start() }
        apiClient = BotServerApiClient(OkHttpClient(), enforcePublicHttpsHost = false)
        db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        secretStore = SecretStore(context)
        prefsRepo = BotPreferencesRepository(context, secretStore)
        kbStore = KnowledgeBaseStore(db.knowledgeFolderDao(), db.knowledgeItemDao())
        groupFile = File(context.cacheDir, "stageb_groups_${System.nanoTime()}.json")
        groupStore = GroupManagementStore(groupFile)
        samplePhoto = File(context.cacheDir, "stageb_media_${System.nanoTime()}.jpg").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
        secretStore.clearAll()
        groupFile.delete()
        samplePhoto.delete()
    }

    @Test
    fun responderMode_strictlyGatesPhonePollingAndBanner() {
        val baseUrl = "https://bot.example.com"
        val serverDefault = BotSettings(
            botToken = "123:BALE",
            botServerUrl = baseUrl,
            serverAdminKey = adminKey,
            liveAutoPollingEnabled = true, // Even if legacy flag true, SERVER mode forbids phone polling!
            responderMode = ResponderMode.SERVER.name
        )
        assertFalse(serverDefault.isPhonePollingPermitted(failoverActive = true))
        assertEquals(
            ActiveResponderStatus.SERVER_ACTIVE,
            serverDefault.resolveActiveResponderBanner(false).status
        )

        val phoneManual = serverDefault.copy(responderMode = ResponderMode.PHONE.name)
        assertTrue(phoneManual.isPhonePollingPermitted(failoverActive = false))
        assertEquals(
            ActiveResponderStatus.PHONE_MANUAL,
            phoneManual.resolveActiveResponderBanner(false).status
        )

        val failoverMode = serverDefault.copy(responderMode = ResponderMode.AUTO_FAILOVER.name)
        assertFalse(failoverMode.isPhonePollingPermitted(failoverActive = false))
        assertEquals(
            ActiveResponderStatus.SERVER_ACTIVE,
            failoverMode.resolveActiveResponderBanner(false).status
        )
        assertTrue(failoverMode.isPhonePollingPermitted(failoverActive = true))
        assertEquals(
            ActiveResponderStatus.PHONE_AUTO_FAILOVER,
            failoverMode.resolveActiveResponderBanner(true).status
        )
    }

    @Test
    fun autoFailover_requiresOnlinePhoneAnd3MinuteContinuousOutage_andRecoversImmediately() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')
        var currentNow = 1_000_000L
        var phoneOnline = false
        val coordinator = ServerSyncCoordinator(
            appContext = context,
            database = db,
            apiClient = apiClient,
            preferencesRepository = prefsRepo,
            knowledgeBaseStore = kbStore,
            groupManagementStore = groupStore,
            isOnlineProvider = { phoneOnline },
            clockMs = { currentNow }
        )
        val settings = BotSettings(
            botToken = "123:BALE",
            botServerUrl = baseUrl,
            serverAdminKey = adminKey,
            responderMode = ResponderMode.AUTO_FAILOVER.name
        )

        // 1. Offline phone for 10 minutes must NEVER activate failover
        currentNow = 1_000_000L
        coordinator.refreshHealth(settings)
        currentNow = 1_600_000L
        coordinator.refreshHealth(settings)
        assertFalse(coordinator.currentState().phoneFailoverActive)

        // 2. Online outage starts at t = 2_000_000L -> at 179_999ms failover MUST still be false
        phoneOnline = true
        currentNow = 2_000_000L
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"ok":false,"error":"down"}"""))
        coordinator.refreshHealth(settings)
        assertFalse(coordinator.currentState().phoneFailoverActive)

        currentNow = 2_000_000L + 179_999L
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"ok":false,"error":"still down"}"""))
        coordinator.refreshHealth(settings)
        assertFalse(coordinator.currentState().phoneFailoverActive)

        // 3. At exactly >= 180_000ms (3 minutes), failover activates
        currentNow = 2_000_000L + 180_000L
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"ok":false,"error":"still down"}"""))
        coordinator.refreshHealth(settings)
        assertTrue(coordinator.currentState().phoneFailoverActive)

        // 4. Server recovers -> failover stops immediately
        currentNow += 5_000L
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"features":["sync","send"],"botRunning":true}"""))
        val recoveryRes = coordinator.refreshHealth(settings)
        assertTrue(recoveryRes.isSuccess)
        assertFalse(coordinator.currentState().phoneFailoverActive)
        assertEquals(0, coordinator.currentState().consecutiveHealthFailures)
    }

    @Test
    fun serverOutboundSendAndBroadcast_checkFeaturesEnforceOkJsonAndSendOpId() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val coordinator = ServerSyncCoordinator(
            appContext = context,
            database = db,
            apiClient = apiClient,
            preferencesRepository = prefsRepo,
            knowledgeBaseStore = kbStore,
            groupManagementStore = groupStore,
            isOnlineProvider = { true },
            clockMs = { 1_760_000_000_000L }
        )
        val settings = BotSettings(
            botToken = "123:BALE",
            botServerUrl = baseUrl,
            serverAdminKey = adminKey,
            responderMode = ResponderMode.SERVER.name
        )

        // Missing "send" feature -> clean FeatureUnsupported message
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"features":["sync"]}"""))
        val unsupportedSend = coordinator.dispatchMessageViaServer(settings, "5511", "سلام")
        assertTrue(unsupportedSend is ServerMessageDispatchOutcome.FeatureUnsupported)
        assertTrue((unsupportedSend as ServerMessageDispatchOutcome.FeatureUnsupported).messageFa.contains("هنوز روی سرور فعال نیست"))
        assertEquals("/api/health", server.takeRequest().path)

        // With "send" & "media" -> uploads photo then POST /api/messages/send with opId & Bearer
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"features":["sync","media","send","broadcast"]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"mediaId":"med_msg_1"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"messageId":881,"sentAt":"2026-12-17T12:00:00Z"}"""))
        val sentOutcome = coordinator.dispatchMessageViaServer(
            settings = settings,
            chatId = "5511",
            text = "کیف چرم",
            localMediaPath = Uri.fromFile(samplePhoto).toString(),
            asVoice = false,
            opId = "op-send-123"
        )
        assertTrue(sentOutcome is ServerMessageDispatchOutcome.Sent)
        assertEquals(881L, (sentOutcome as ServerMessageDispatchOutcome.Sent).result.messageId)
        server.takeRequest() // health
        server.takeRequest() // media
        val sendReq = server.takeRequest()
        assertEquals("/api/messages/send", sendReq.path)
        assertEquals("Bearer $adminKey", sendReq.getHeader("Authorization"))
        val sendJson = JSONObject(sendReq.body.readUtf8())
        assertEquals("op-send-123", sendJson.getString("opId"))
        assertEquals("med_msg_1", sendJson.getString("mediaId"))

        // Missing "broadcast" feature -> FeatureUnsupported
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"features":["sync","send"]}"""))
        val unsupportedBc = coordinator.dispatchBroadcastViaServer(settings, title = "حراج", messageText = "تخفیف", category = "VIP")
        assertTrue(unsupportedBc is ServerBroadcastDispatchOutcome.FeatureUnsupported)
        assertTrue((unsupportedBc as ServerBroadcastDispatchOutcome.FeatureUnsupported).messageFa.contains("هنوز روی سرور فعال نیست"))

        // Broadcast with "broadcast" enabled -> POST /api/broadcasts + GET /api/broadcasts/{id}
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"features":["sync","send","broadcast"]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"id":"bc-77","status":"RUNNING","recipientCount":50,"deliveredCount":5,"failedCount":0}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"id":"bc-77","status":"SENT","recipientCount":50,"deliveredCount":49,"failedCount":1}"""))
        val bcOutcome = coordinator.dispatchBroadcastViaServer(
            settings = settings,
            campaignId = "bc-77",
            title = "کالکشن جدید",
            messageText = "متن کمپین",
            category = "VIP",
            opId = "op-bc-77"
        )
        assertTrue(bcOutcome is ServerBroadcastDispatchOutcome.Dispatched)
        assertEquals(49L, (bcOutcome as ServerBroadcastDispatchOutcome.Dispatched).status.deliveredCount)
    }

    @Test
    fun firebaseTtsInLocalMode_neverErrorsWithFirebaseUnavailable_routesToCustomGeminiRelayAndGapGpt() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val okHttp = OkHttpClient()
        val gapClient = GapGptClient(httpClient = okHttp, enforcePublicHttpsHost = false)
        val repo = LeatherAiRepository(
            httpClient = okHttp,
            gapGptClient = gapClient,
            geminiApiBaseUrl = baseUrl,
            enforcePublicHttpsHost = false
        )
        // Confirm Robolectric test sandbox has no FirebaseApp initialized
        assertFalse(repo.isFirebaseAppReady())

        val fakePcmBase64 = Base64.encodeToString(byteArrayOf(0, 1, 0, 2, 0, 3, 0, 4), Base64.NO_WRAP)

        // Case 1: TtsProvider.FIREBASE_GEMINI + custom Gemini relay key -> routes via custom Gemini relay
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "candidates": [{
                    "content": {
                      "parts": [{
                        "inlineData": {
                          "mimeType": "audio/L16;rate=24000",
                          "data": "$fakePcmBase64"
                        }
                      }]
                    }
                  }]
                }
                """.trimIndent()
            )
        )
        val relayRes = repo.synthesizePersianSpeech(
            text = "قیمت این کیف چرم ۴ میلیون تومان است.",
            aiConfig = AiRequestConfig(
                customGeminiApiKey = "AIzaSyRELAY_TEST_KEY",
                geminiApiBaseUrl = baseUrl,
                ttsConfig = TtsConfig(provider = TtsProvider.FIREBASE_GEMINI)
            )
        )
        assertTrue("Expected custom Gemini relay TTS success, got: ${relayRes.exceptionOrNull()?.message}", relayRes.isSuccess)
        assertEquals(TtsProvider.DIRECT_GEMINI, relayRes.getOrThrow().provider)
        val geminiReq = server.takeRequest()
        assertEquals("AIzaSyRELAY_TEST_KEY", geminiReq.getHeader("x-goog-api-key"))
        assertTrue(geminiReq.path!!.contains("/v1beta/models/"))

        // Case 2: TtsProvider.FIREBASE_GEMINI + GapGPT key (no Gemini key) -> routes via GapGPT /audio/speech
        val validMp3Stub = ByteArray(320) { idx ->
            when (idx) {
                0 -> 0x49
                1 -> 0x44
                2 -> 0x33
                3 -> 0x04
                else -> (idx and 0x7F).toByte()
            }
        }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "audio/mpeg")
                .setBody(Buffer().write(validMp3Stub))
        )
        val gapRes = repo.synthesizePersianSpeech(
            text = "کیف چرم طبیعی با گارانتی ارسال می‌شود.",
            aiConfig = AiRequestConfig(
                gapGptApiKey = "gap_TEST_TTS_KEY",
                gapGptBaseUrl = baseUrl,
                ttsConfig = TtsConfig(provider = TtsProvider.FIREBASE_GEMINI)
            )
        )
        assertTrue("Expected GapGPT TTS success, got: ${gapRes.exceptionOrNull()?.message}", gapRes.isSuccess)
        assertEquals(TtsProvider.OPENAI_COMPATIBLE, gapRes.getOrThrow().provider)
        val gapReq = server.takeRequest()
        assertEquals("/audio/speech", gapReq.path)
        assertEquals("Bearer gap_TEST_TTS_KEY", gapReq.getHeader("Authorization"))

        // Case 3: No keys at all -> never mentions "سرویس صوتی Firebase در حالت محلی فعال نیست"
        val noKeyRes = repo.synthesizePersianSpeech(
            text = "سلام",
            aiConfig = AiRequestConfig(ttsConfig = TtsConfig(provider = TtsProvider.FIREBASE_GEMINI))
        )
        assertTrue(noKeyRes.isFailure)
        val errMsg = noKeyRes.exceptionOrNull()?.message.orEmpty()
        assertFalse(errMsg.contains("سرویس صوتی Firebase در حالت محلی فعال نیست"))
    }
}
