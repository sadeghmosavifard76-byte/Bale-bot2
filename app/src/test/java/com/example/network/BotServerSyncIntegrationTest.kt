package com.example.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.KnowledgeBaseStore
import com.example.data.local.KnowledgeServerSyncStore
import com.example.data.local.KnowledgeSyncStatus
import com.example.data.local.SecretCredentials
import com.example.data.local.SecretStore
import com.example.data.local.database.CharmYarDatabase
import com.example.data.local.database.entities.KnowledgeFolderEntity
import com.example.data.local.database.entities.KnowledgeItemEntity
import com.example.data.model.AiTrainingItem
import com.example.data.model.BotSettings
import com.example.data.remote.BotServerApiClient
import com.example.data.remote.KnowledgeSyncPayload
import com.example.data.remote.ServerUrlValidation
import com.example.service.KnowledgeServerSyncCoordinator
import com.example.util.BackupManager
import com.example.util.SecretMasker
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BotServerSyncIntegrationTest {

    private lateinit var context: Context
    private lateinit var server: MockWebServer
    private lateinit var apiClient: BotServerApiClient
    private lateinit var db: CharmYarDatabase
    private lateinit var secretStore: SecretStore
    private lateinit var syncFile: File

    private val testAdminKey = "ADM_SUPER_SECRET_KEY_2026"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        server = MockWebServer().apply { start() }
        apiClient = BotServerApiClient(
            httpClient = OkHttpClient(),
            enforcePublicHttpsHost = false
        )
        db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        secretStore = SecretStore(context)
        syncFile = File(context.cacheDir, "test_knowledge_sync_queue.json").apply { delete() }
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
        secretStore.clearAll()
        syncFile.delete()
    }

    @Test
    fun validateServerUrl_requiresStrictHttpsAndPublicHost_rejectsHttpAndInternalHosts() {
        val valid = BotServerApiClient.validateServerUrl("https://api.myshop.ir/", enforcePublicHttpsHost = true)
        assertTrue(valid is ServerUrlValidation.Valid)
        assertEquals("https://api.myshop.ir", (valid as ServerUrlValidation.Valid).normalizedBaseUrl)

        val rejected = listOf(
            "",
            "http://api.myshop.ir",
            "https://user:pass@api.myshop.ir",
            "https://api.myshop.ir?token=123",
            "https://localhost:3000",
            "https://127.0.0.1:8443",
            "https://192.168.1.10"
        )
        rejected.forEach { url ->
            val res = BotServerApiClient.validateServerUrl(url, enforcePublicHttpsHost = true)
            assertTrue("Expected invalid URL for '$url'", res is ServerUrlValidation.Invalid)
        }
    }

    @Test
    fun apiClient_sendsBearerAuthOnAllContractEndpoints_andBuildsExactPutBody() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')

        // 1. GET /api/health
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"status":"ok","version":"1.2.0"}"""))
        val healthRes = apiClient.testHealth(baseUrl, testAdminKey)
        assertTrue(healthRes.isSuccess)
        assertTrue(healthRes.getOrThrow().ok)
        val healthReq = server.takeRequest()
        assertEquals("GET", healthReq.method)
        assertEquals("/api/health", healthReq.path)
        assertEquals("Bearer $testAdminKey", healthReq.getHeader("Authorization"))

        // 2. GET /api/knowledge
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"items":[{"id":"k_1","type":"rule","title":"ارسال","content":"ارسال با تیپاکس","price":null,"active":true,"updatedAt":"2026-12-16T10:00:00.000Z"}]}"""
            )
        )
        val knowledgeRes = apiClient.fetchKnowledge(baseUrl, testAdminKey)
        assertTrue(knowledgeRes.isSuccess)
        assertEquals(1, knowledgeRes.getOrThrow().size)
        val listReq = server.takeRequest()
        assertEquals("GET", listReq.method)
        assertEquals("/api/knowledge", listReq.path)
        assertEquals("Bearer $testAdminKey", listReq.getHeader("Authorization"))

        // 3. PUT /api/knowledge/{id}
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
        val putPayload = KnowledgeSyncPayload(
            id = "k_prod_1",
            type = "product",
            title = "کیف اداری چرم طبیعی",
            content = "چرم گاوی ممتاز، قیمت 4,200,000 تومان",
            price = 4_200_000L,
            active = true,
            updatedAt = "2026-12-16T12:00:00.000Z"
        )
        val putRes = apiClient.upsertKnowledge(baseUrl, testAdminKey, putPayload)
        assertTrue(putRes.isSuccess)
        val putReq = server.takeRequest()
        assertEquals("PUT", putReq.method)
        assertEquals("/api/knowledge/k_prod_1", putReq.path)
        assertEquals("Bearer $testAdminKey", putReq.getHeader("Authorization"))
        val putJson = JSONObject(putReq.body.readUtf8())
        assertEquals("product", putJson.getString("type"))
        assertEquals("کیف اداری چرم طبیعی", putJson.getString("title"))
        assertEquals("چرم گاوی ممتاز، قیمت 4,200,000 تومان", putJson.getString("content"))
        assertEquals(4_200_000L, putJson.getLong("price"))
        assertTrue(putJson.getBoolean("active"))
        assertEquals("2026-12-16T12:00:00.000Z", putJson.getString("updatedAt"))

        // 4. DELETE /api/knowledge/{id}
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
        val delRes = apiClient.deleteKnowledge(baseUrl, testAdminKey, "k_prod_1")
        assertTrue(delRes.isSuccess)
        val delReq = server.takeRequest()
        assertEquals("DELETE", delReq.method)
        assertEquals("/api/knowledge/k_prod_1", delReq.path)
        assertEquals("Bearer $testAdminKey", delReq.getHeader("Authorization"))

        // 5. GET /api/orders
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"orders":[{"id":"ord_1","orderCode":"ORD-101","customerName":"علی","productTitle":"کفش چرم","quantity":2,"totalPriceToman":5800000,"status":"پرداخت‌شده","createdAt":"2026-12-16T11:30:00Z"}]}"""
            )
        )
        val ordersRes = apiClient.fetchOrders(baseUrl, testAdminKey)
        assertTrue(ordersRes.isSuccess)
        val orders = ordersRes.getOrThrow()
        assertEquals(1, orders.size)
        assertEquals("ORD-101", orders.first().orderCode)
        assertEquals(5_800_000L, orders.first().totalPriceToman)
        val ordReq = server.takeRequest()
        assertEquals("GET", ordReq.method)
        assertEquals("/api/orders", ordReq.path)
        assertEquals("Bearer $testAdminKey", ordReq.getHeader("Authorization"))

        // 6. GET /api/stats
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"stats":{"totalOrders":42,"paidOrders":30,"totalRevenueToman":95000000,"totalMessages":320,"botRunning":true,"topProducts":[{"title":"کیف دوشی","count":14}]}}"""
            )
        )
        val statsRes = apiClient.fetchStats(baseUrl, testAdminKey)
        assertTrue(statsRes.isSuccess)
        val stats = statsRes.getOrThrow()
        assertEquals(42L, stats.totalOrders)
        assertEquals(30L, stats.paidOrders)
        assertEquals(95_000_000L, stats.totalRevenueToman)
        assertEquals(true, stats.botRunning)
        assertEquals("کیف دوشی", stats.topProducts.first().title)
        val statsReq = server.takeRequest()
        assertEquals("GET", statsReq.method)
        assertEquals("/api/stats", statsReq.path)
        assertEquals("Bearer $testAdminKey", statsReq.getHeader("Authorization"))
    }

    @Test
    fun serverAdminKey_isEncryptedInSecretStore_excludedFromBackup_andMaskedInLogs() = runBlocking {
        secretStore.save(SecretCredentials(serverAdminKey = testAdminKey))
        assertTrue(secretStore.isRawStoredValueEncrypted(SecretStore.KEY_SERVER_ADMIN_KEY))
        assertEquals(testAdminKey, secretStore.readNow().serverAdminKey)

        val prefsRepo = BotPreferencesRepository(context, secretStore)
        val backupManager = BackupManager(db, prefsRepo)
        val backupJson = backupManager.exportToJson()
        assertFalse("Backup JSON must never contain serverAdminKey", backupJson.contains(testAdminKey))

        val masked = SecretMasker.sanitizeText("Header Authorization: Bearer $testAdminKey error")
        assertFalse("SecretMasker must redact Bearer key", masked.contains(testAdminKey))
    }

    @Test
    fun knowledgeCoordinator_queuesOfflineEditsDeletes_persistsOnDisk_flushesOnline_andSyncsAllExisting() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val kbStore = KnowledgeBaseStore(db.knowledgeFolderDao(), db.knowledgeItemDao())
        kbStore.ensureDefaultFolders(1_000L)

        var isOnline = false
        val legacyItems = mutableListOf(
            AiTrainingItem(
                id = "train_old_1",
                title = "ضمانت تعویض",
                category = "قوانین فروشگاه",
                content = "تعویض سایز تا ۷ روز امکان‌پذیر است.",
                enabled = true
            )
        )
        val folderItemOld = KnowledgeItemEntity(
            id = "kb_old_1",
            folderId = KnowledgeFolderEntity.ID_PRODUCTS,
            title = "کفش کالج چرم",
            content = "چرم گاوی قیمت 3,500,000 تومان",
            enabled = true,
            updatedAtEpochMs = 1_750_000_000_000L
        )
        kbStore.upsertItem(folderItemOld)

        val settings = BotSettings(
            botServerUrl = baseUrl,
            serverAdminKey = testAdminKey
        )

        // 1. Add + Delete while OFFLINE -> persisted as PENDING and never loses data across reload
        val initialSyncStore = KnowledgeServerSyncStore(syncFile)
        val coordinatorOffline = KnowledgeServerSyncCoordinator(
            syncStore = initialSyncStore,
            apiClient = apiClient,
            knowledgeBaseStore = kbStore,
            legacyItemsProvider = { legacyItems },
            settingsProvider = { settings },
            isOnlineProvider = { isOnline }
        )

        val offlineAdded = KnowledgeItemEntity(
            id = "kb_new_offline",
            folderId = KnowledgeFolderEntity.ID_FAQ,
            title = "نحوه تمیز کردن چرم",
            content = "از واکس طبیعی بدون الکل استفاده کنید.",
            enabled = true,
            updatedAtEpochMs = 1_750_000_100_000L
        )
        kbStore.upsertItem(offlineAdded)
        coordinatorOffline.syncFolderedItemUpsert(offlineAdded, "faq")
        coordinatorOffline.syncItemDelete("kb_deleted_offline")

        assertEquals(KnowledgeSyncStatus.PENDING, initialSyncStore.statuses.value["kb_new_offline"]?.status)
        assertEquals(KnowledgeSyncStatus.PENDING, initialSyncStore.statuses.value["kb_deleted_offline"]?.status)
        assertEquals(2, initialSyncStore.pendingOps.value.size)

        // Reload from disk to verify persistence across process restarts, then go ONLINE and flush
        val reloadedSyncStore = KnowledgeServerSyncStore(syncFile)
        assertEquals(2, reloadedSyncStore.pendingOps.value.size)
        isOnline = true
        val coordinatorOnline = KnowledgeServerSyncCoordinator(
            syncStore = reloadedSyncStore,
            apiClient = apiClient,
            knowledgeBaseStore = kbStore,
            legacyItemsProvider = { legacyItems },
            settingsProvider = { settings },
            isOnlineProvider = { isOnline }
        )

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}""")) // PUT kb_new_offline
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}""")) // DELETE kb_deleted_offline

        val flushResult = coordinatorOnline.flushPendingQueue()
        assertEquals(2, flushResult.sentCount)
        assertEquals(0, flushResult.pendingCount)
        assertEquals(0, flushResult.errorCount)
        assertEquals(KnowledgeSyncStatus.SENT, reloadedSyncStore.statuses.value["kb_new_offline"]?.status)
        assertNull(reloadedSyncStore.statuses.value["kb_deleted_offline"])

        val putReq = server.takeRequest()
        assertEquals("PUT", putReq.method)
        assertEquals("/api/knowledge/kb_new_offline", putReq.path)
        val putBody = JSONObject(putReq.body.readUtf8())
        assertEquals("faq", putBody.getString("type"))
        assertTrue(putBody.isNull("price"))

        val delReq = server.takeRequest()
        assertEquals("DELETE", delReq.method)
        assertEquals("/api/knowledge/kb_deleted_offline", delReq.path)

        // 2. "ارسال همه" pushes all pre-existing foldered + legacy items
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
        val syncAllRes = coordinatorOnline.syncAllExisting()
        assertEquals(3, syncAllRes.sentCount)
        assertEquals(KnowledgeSyncStatus.SENT, reloadedSyncStore.statuses.value["kb_old_1"]?.status)
        assertEquals(KnowledgeSyncStatus.SENT, reloadedSyncStore.statuses.value["train_old_1"]?.status)

        // Consume all 3 requests from MockWebServer and verify kb_old_1 payload carries price=3500000 & type="product"
        val sentPayloads = (0 until 3).map { server.takeRequest() }
        val productPut = sentPayloads.first { it.path == "/api/knowledge/kb_old_1" }
        val productJson = JSONObject(productPut.body.readUtf8())
        assertEquals("product", productJson.getString("type"))
        assertEquals(3_500_000L, productJson.getLong("price"))

        // 3. Unauthorized 401 failure sets ERROR status and never exposes testAdminKey
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized"}"""))
        coordinatorOnline.syncLegacyItemUpsert(legacyItems.first())
        val errRecord = reloadedSyncStore.statuses.value["train_old_1"]
        assertEquals(KnowledgeSyncStatus.ERROR, errRecord?.status)
        assertFalse(errRecord?.lastErrorFa.orEmpty().contains(testAdminKey))
    }
}
