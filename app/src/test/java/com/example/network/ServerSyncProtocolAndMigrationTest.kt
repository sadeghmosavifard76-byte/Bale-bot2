package com.example.network

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.GroupManagementStore
import com.example.data.local.KnowledgeBaseStore
import com.example.data.local.KnowledgeServerSyncStore
import com.example.data.local.SecretCredentials
import com.example.data.local.SecretStore
import com.example.data.local.database.CharmYarDatabase
import com.example.data.local.database.entities.CustomerEntity
import com.example.data.local.database.entities.KnowledgeFolderEntity
import com.example.data.local.database.entities.KnowledgeItemEntity
import com.example.data.local.database.entities.LeatherProductEntity
import com.example.data.local.database.entities.OrderEntity
import com.example.data.local.database.entities.SyncOutboxEntity
import com.example.data.model.BotSettings
import com.example.data.model.LeatherProduct
import com.example.data.remote.BotServerApiClient
import com.example.service.KnowledgeServerSyncCoordinator
import com.example.service.ServerSyncCoordinator
import com.example.service.SyncCollection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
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
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ServerSyncProtocolAndMigrationTest {

    private lateinit var context: Context
    private lateinit var server: MockWebServer
    private lateinit var apiClient: BotServerApiClient
    private lateinit var db: CharmYarDatabase
    private lateinit var secretStore: SecretStore
    private lateinit var prefsRepo: BotPreferencesRepository
    private lateinit var knowledgeBaseStore: KnowledgeBaseStore
    private lateinit var groupStore: GroupManagementStore
    private lateinit var legacySyncStore: KnowledgeServerSyncStore

    private val adminKey = "ADM_STAGEA_KEY_9988"
    private lateinit var groupFile: File
    private lateinit var legacyQueueFile: File
    private lateinit var tempImageFile: File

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
        prefsRepo = BotPreferencesRepository(context, secretStore)
        knowledgeBaseStore = KnowledgeBaseStore(db.knowledgeFolderDao(), db.knowledgeItemDao())
        groupFile = File(context.cacheDir, "stagea_groups_${System.nanoTime()}.json")
        groupStore = GroupManagementStore(groupFile)
        legacyQueueFile = File(context.cacheDir, "stagea_legacy_sync_${System.nanoTime()}.json")
        legacySyncStore = KnowledgeServerSyncStore(legacyQueueFile)
        tempImageFile = File(context.cacheDir, "stagea_prod_${System.nanoTime()}.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02, 0x03, 0xFF.toByte(), 0xD9.toByte()))
        }
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
        secretStore.clearAll()
        groupFile.delete()
        legacyQueueFile.delete()
        tempImageFile.delete()
        File(context.filesDir, "synced_media").deleteRecursively()
    }

    private fun testSettings(baseUrl: String): BotSettings = BotSettings(
        botServerUrl = baseUrl,
        serverAdminKey = adminKey,
        botToken = "123456:BALE_SECRET_TOKEN_XYZ",
        geminiApiKey = "AIzaSyGEMINI_SECRET_ABC",
        gapGptApiKey = "gap_SECRET_KEY_777",
        websiteApiKey = "WEB_API_KEY_SECRET_111",
        websiteApiSecret = "WEB_API_SECRET_222",
        paymentProviderToken = "PROVIDER_TOKEN_SECRET_333",
        cardNumber = "6037-9911-2233-4455",
        cardOwnerName = "مهدی موسوی",
        zarinpalMerchantId = "MERCHANT-SECRET-UUID",
        idpayApiKey = "IDPAY-SECRET-KEY",
        shopName = "چرم بازویار"
    )

    private fun buildCoordinator(
        settings: BotSettings,
        isOnline: () -> Boolean = { true },
        clockMs: () -> Long = { 1_760_000_000_000L }
    ): ServerSyncCoordinator {
        val legacyCoord = KnowledgeServerSyncCoordinator(
            syncStore = legacySyncStore,
            apiClient = apiClient,
            knowledgeBaseStore = knowledgeBaseStore,
            settingsProvider = { settings },
            isOnlineProvider = isOnline
        )
        return ServerSyncCoordinator(
            appContext = context,
            database = db,
            apiClient = apiClient,
            preferencesRepository = prefsRepo,
            knowledgeBaseStore = knowledgeBaseStore,
            groupManagementStore = groupStore,
            legacyKnowledgeCoordinator = legacyCoord,
            isOnlineProvider = isOnline,
            clockMs = clockMs
        )
    }

    @Test
    fun migration10To11_preservesAllExistingRowsAndSeedsCanonicalUuids() = runBlocking {
        val dbName = "test_mig_10_11_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val openHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(10) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        openHelper.writableDatabase.use { sdb ->
            CharmYarDatabase.MIGRATION_1_2.migrate(sdb)
            CharmYarDatabase.MIGRATION_2_3.migrate(sdb)
            CharmYarDatabase.MIGRATION_3_4.migrate(sdb)
            CharmYarDatabase.MIGRATION_4_5.migrate(sdb)
            CharmYarDatabase.MIGRATION_5_6.migrate(sdb)
            CharmYarDatabase.MIGRATION_6_7.migrate(sdb)
            CharmYarDatabase.MIGRATION_7_8.migrate(sdb)
            CharmYarDatabase.MIGRATION_8_9.migrate(sdb)
            CharmYarDatabase.MIGRATION_9_10.migrate(sdb)

            sdb.execSQL(
                """
                INSERT INTO `leather_products` (
                    `id`, `userId`, `title`, `category`, `leatherType`, `priceToman`,
                    `stockCount`, `sizes`, `colors`, `description`, `imageUrl`, `paymentUrl`,
                    `featured`, `createdAt`, `updatedAt`
                ) VALUES (
                    'legacy_prod_10', 'local', 'کیف دستی چرم بزی', 'BAGS_WOMEN', 'GOATSKIN', 4100000,
                    3, '30x22', 'زرشکی', 'تست مایگریشن ۱۱', NULL, NULL, 1, 1000, 1000
                )
                """.trimIndent()
            )
            sdb.execSQL(
                """
                INSERT INTO `orders` (
                    `id`, `orderCode`, `chatId`, `customerCode`, `customerName`, `mobileEncrypted`,
                    `landlineEncrypted`, `shippingAddressEncrypted`, `productId`, `productTitle`,
                    `selectedColor`, `selectedSize`, `quantity`, `unitPriceToman`, `totalPriceToman`,
                    `paymentGateway`, `trackingCode`, `status`, `deliveryNote`, `createdAtEpochMs`, `updatedAtEpochMs`
                ) VALUES (
                    'legacy_ord_10', 'ORD-99', 'chat_99', 'EC-99', 'مینا', '', '', '', 'legacy_prod_10',
                    'کیف دستی چرم بزی', 'زرشکی', '', 1, 4100000, 4100000, 'ZARINPAL', 'TRK-99', 'PAID', '', 1000, 1000
                )
                """.trimIndent()
            )
            sdb.version = 10
        }
        openHelper.close()

        val migrated = Room.databaseBuilder(context, CharmYarDatabase::class.java, dbName)
            .addMigrations(
                CharmYarDatabase.MIGRATION_1_2,
                CharmYarDatabase.MIGRATION_2_3,
                CharmYarDatabase.MIGRATION_3_4,
                CharmYarDatabase.MIGRATION_4_5,
                CharmYarDatabase.MIGRATION_5_6,
                CharmYarDatabase.MIGRATION_6_7,
                CharmYarDatabase.MIGRATION_7_8,
                CharmYarDatabase.MIGRATION_8_9,
                CharmYarDatabase.MIGRATION_9_10,
                CharmYarDatabase.MIGRATION_10_11
            )
            .allowMainThreadQueries()
            .build()

        try {
            assertEquals("کیف دستی چرم بزی", migrated.leatherProductDao().findById("legacy_prod_10")?.title)
            assertEquals("ORD-99", migrated.orderDao().getById("legacy_ord_10")?.orderCode)

            val prodMap = migrated.syncIdMapDao().getByCompositeKey("products:legacy_prod_10")
            assertNotNull(prodMap)
            assertNotNull(UUID.fromString(prodMap!!.uuid))

            val ordMap = migrated.syncIdMapDao().getByCompositeKey("orders:legacy_ord_10")
            assertNotNull(ordMap)
            assertNotNull(UUID.fromString(ordMap!!.uuid))

            assertNotNull(migrated.syncStateDao().getSingleton())
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun strictOkContract_keepsOutboxOpsOnNotOkInvalidJsonAndHttp500() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val settings = testSettings(baseUrl)
        val coordinator = buildCoordinator(settings)

        coordinator.enqueueProductUpsert(
            LeatherProduct(id = "prod_strict_1", title = "کمربند مردانه", priceToman = 1_500_000L)
        )

        // 1. Health responds with {"ok":false} -> sync fails and preserves outbox item
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":false,"error":"maintenance"}"""))
        val resFalse = coordinator.syncNow(settings)
        assertFalse(resFalse.ok)
        assertEquals(1, db.syncOutboxDao().getAllOnce().size)

        // 2. Health ok with "sync", push responds with non-JSON -> outbox marked ERROR & preserved
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"features":["sync"]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("not json body"))
        val resBadJson = coordinator.syncNow(settings)
        assertFalse(resBadJson.ok)
        val afterBadJson = db.syncOutboxDao().getAllOnce()
        assertEquals(1, afterBadJson.size)
        assertEquals(SyncOutboxEntity.STATUS_ERROR, afterBadJson.first().status)

        // 3. Health ok with "sync", push returns HTTP 500 -> outbox stays intact with incremented attempts
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"features":["sync"]}"""))
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"ok":false,"error":"db crash"}"""))
        val res500 = coordinator.syncNow(settings)
        assertFalse(res500.ok)
        val after500 = db.syncOutboxDao().getAllOnce()
        assertEquals(1, after500.size)
        assertEquals(SyncOutboxEntity.STATUS_ERROR, after500.first().status)
        assertEquals(2, after500.first().attempts)
    }

    @Test
    fun missingFeaturesGate_marksFeatureUnsupportedAndUsesLegacyKnowledgeFallback() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val settings = testSettings(baseUrl)
        val coordinator = buildCoordinator(settings)

        // Seed 1 pending outbox item and 1 legacy knowledge pending op
        coordinator.enqueueProductUpsert(
            LeatherProduct(id = "prod_gate_1", title = "کیف پول", priceToman = 900_000L)
        )
        val legacyCoord = KnowledgeServerSyncCoordinator(
            syncStore = legacySyncStore,
            apiClient = apiClient,
            knowledgeBaseStore = knowledgeBaseStore,
            settingsProvider = { settings },
            isOnlineProvider = { true }
        )
        legacySyncStore.enqueueUpsert(
            com.example.data.remote.KnowledgeSyncPayload(
                id = "kn_legacy_1",
                type = "faq",
                title = "گارانتی",
                content = "۲ سال ضمانت",
                price = null,
                active = true,
                updatedAt = "2026-12-17T00:00:00.000Z"
            )
        )

        // Case A: Server does NOT advertise "sync" feature -> marks FEATURE_UNSUPPORTED & runs legacy PUT /api/knowledge
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"ok":true,"version":"1.0","features":[],"botRunning":true}""")
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))

        val gateRes = coordinator.syncNow(settings)
        assertFalse(gateRes.ok)
        assertTrue(gateRes.legacyFallbackUsed)
        assertEquals(1, gateRes.pushedCount)
        assertTrue("sync" in gateRes.missingFeatures)
        val outboxA = db.syncOutboxDao().getAllOnce()
        assertEquals(1, outboxA.size)
        assertEquals(SyncOutboxEntity.STATUS_FEATURE_UNSUPPORTED, outboxA.first().status)
        assertTrue(db.syncStateDao().getSingleton()!!.lastSyncErrorFa.contains("هنوز روی سرور فعال نیست"))

        // Case B: Server supports "sync" but NOT "media" -> product with local photo stays FEATURE_UNSUPPORTED
        db.syncOutboxDao().clearAll()
        coordinator.enqueueProductUpsert(
            LeatherProduct(
                id = "prod_media_gate",
                title = "بوت چرم",
                priceToman = 5_000_000L,
                imageUrl = Uri.fromFile(tempImageFile).toString()
            )
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"features":["sync"],"botRunning":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"cursor":"c1","hasMore":false,"changes":[]}"""))

        val mediaGateRes = coordinator.syncNow(settings)
        assertFalse(mediaGateRes.ok)
        val outboxB = db.syncOutboxDao().getAllOnce()
        assertEquals(1, outboxB.size)
        assertEquals(SyncOutboxEntity.STATUS_FEATURE_UNSUPPORTED, outboxB.first().status)
        assertTrue(outboxB.first().lastErrorFa.contains("هنوز روی سرور فعال نیست"))
    }

    @Test
    fun twoWaySync_pullsDeltaAndDownloadsMedia_andCreatesNonDestructiveConflicts() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val settings = testSettings(baseUrl)
        val coordinator = buildCoordinator(settings)

        knowledgeBaseStore.ensureDefaultFolders()
        val remoteProdUuid = UUID.randomUUID().toString()
        val remoteKnUuid = UUID.randomUUID().toString()
        val remoteBytes = byteArrayOf(10, 20, 30, 40, 50)

        // 1. Pull delta creates Room LeatherProductEntity (+ downloads media) and KnowledgeItemEntity
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"ok":true,"features":["sync","media"],"botRunning":true}""")
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": true,
                  "cursor": "cur_10",
                  "hasMore": false,
                  "changes": [
                    {
                      "collection": "products",
                      "id": "$remoteProdUuid",
                      "deleted": false,
                      "updatedAt": "2026-12-17T10:00:00.000Z",
                      "data": {
                        "title": "کالج چرم طبیعی",
                        "category": "SHOES_MEN",
                        "leatherType": "COWHIDE",
                        "priceToman": 4800000,
                        "stockCount": 6,
                        "mediaId": "med_999"
                      }
                    },
                    {
                      "collection": "knowledge",
                      "id": "$remoteKnUuid",
                      "deleted": false,
                      "updatedAt": "2026-12-17T10:01:00.000Z",
                      "data": {
                        "kind": "item",
                        "folderSlug": "shipping",
                        "title": "زمان ارسال تیپاکس",
                        "content": "ارسال ۲ تا ۴ روز کاری به سراسر کشور",
                        "enabled": true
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
                .addHeader("Content-Type", "image/jpeg")
                .setBody(Buffer().write(remoteBytes))
        )

        val pullSummary = coordinator.syncNow(settings)
        assertTrue(pullSummary.ok)
        assertEquals(2, pullSummary.pulledCount)
        assertEquals("cur_10", db.syncStateDao().getSingleton()?.cursor)

        val localProd = db.leatherProductDao().findById(remoteProdUuid)
        assertNotNull(localProd)
        assertEquals("کالج چرم طبیعی", localProd!!.title)
        assertTrue(localProd.imageUrl?.startsWith("file://") == true)
        val savedLocalFile = File(Uri.parse(localProd.imageUrl!!).path!!)
        assertArrayEquals(remoteBytes, savedLocalFile.readBytes())

        val localKn = db.knowledgeItemDao().getById(remoteKnUuid)
        assertNotNull(localKn)
        assertEquals("زمان ارسال تیپاکس", localKn!!.title)

        // 2. Push conflict creates SyncConflictEntity without losing phone version, then resolveConflictKeepPhone works
        coordinator.enqueueProductUpsert(
            localProd.toDomain().copy(title = "کالج چرم (ویرایش گوشی)", priceToman = 5_100_000L)
        )
        val pushOpId = db.syncOutboxDao().getAllOnce().first().opId

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"features":["sync","media"],"botRunning":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"mediaId":"med_999"}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": true,
                  "results": [
                    {
                      "opId": "$pushOpId",
                      "status": "conflict",
                      "updatedAt": "2026-12-17T10:05:00.000Z",
                      "data": {
                        "title": "کالج چرم (ویرایش سرور)",
                        "priceToman": 4950000
                      }
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"cursor":"cur_10","hasMore":false,"changes":[]}"""))

        val conflictSummary = coordinator.syncNow(settings)
        assertEquals(1, conflictSummary.conflictCount)
        val conflicts = db.syncConflictDao().getUnresolvedOnce()
        assertEquals(1, conflicts.size)
        val c1 = conflicts.first()
        assertTrue(c1.localJson.contains("ویرایش گوشی"))
        assertTrue(c1.serverJson.contains("ویرایش سرور"))

        // Choose Keep Phone -> marks resolved & re-enqueues put with serverUpdatedAt base
        coordinator.resolveConflictKeepPhone(c1.id).getOrThrow()
        assertEquals(0, db.syncConflictDao().getUnresolvedOnce().size)
        val requeued = db.syncOutboxDao().getAllOnce()
        assertEquals(1, requeued.size)
        assertEquals("2026-12-17T10:05:00.000Z", requeued.first().baseUpdatedAt)

        // 3. Pull collision when local change is already pending in outbox -> records conflict & resolves with Use Server
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"features":["sync","media"],"botRunning":true}"""))
        // Skip pushing by simulating pull collision after another push error or direct test:
        // Enqueue a pending op on remoteKnUuid while pushing another record applied, and server delta arrives for remoteKnUuid
        db.syncOutboxDao().clearAll()
        coordinator.enqueueKnowledgeItemUpsert(localKn.copy(title = "ارسال گوشی"))
        val knOp = db.syncOutboxDao().getAllOnce().first().opId

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"ok":true,"results":[{"opId":"$knOp","status":"rejected","error":"stale"}]}"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": true,
                  "cursor": "cur_11",
                  "hasMore": false,
                  "changes": [
                    {
                      "collection": "knowledge",
                      "id": "$remoteKnUuid",
                      "deleted": false,
                      "updatedAt": "2026-12-17T10:10:00.000Z",
                      "data": {
                        "kind": "item",
                        "folderSlug": "shipping",
                        "title": "ارسال جدید سرور",
                        "content": "تحویل فوری",
                        "enabled": true
                      }
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val pullConflictRes = coordinator.syncNow(settings)
        assertEquals(1, pullConflictRes.conflictCount)
        val conflicts2 = db.syncConflictDao().getUnresolvedOnce()
        assertEquals(1, conflicts2.size)
        coordinator.resolveConflictUseServer(conflicts2.first().id).getOrThrow()
        assertEquals(0, db.syncConflictDao().getUnresolvedOnce().size)
        assertEquals("ارسال جدید سرور", db.knowledgeItemDao().getById(remoteKnUuid)?.title)
    }

    @Test
    fun mediaUploadAndDownload_enforce10MbLimitAndBearerAuth() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"mediaId":"med_abc_1"}"""))
        val upRes = apiClient.uploadMedia(
            baseUrl = baseUrl,
            adminKey = adminKey,
            bytes = byteArrayOf(1, 2, 3, 4),
            fileName = "bag.jpg",
            mimeType = "image/jpeg"
        )
        assertTrue(upRes.isSuccess)
        assertEquals("med_abc_1", upRes.getOrThrow().mediaId)
        val upReq = server.takeRequest()
        assertEquals("POST", upReq.method)
        assertEquals("/api/media", upReq.path)
        assertEquals("Bearer $adminKey", upReq.getHeader("Authorization"))
        assertTrue(upReq.getHeader("Content-Type")?.contains("multipart/form-data") == true)

        // > 10MB rejected locally before hitting network
        val oversized = ByteArray(BotServerApiClient.MAX_MEDIA_BYTES + 1)
        val oversizedRes = apiClient.uploadMedia(baseUrl, adminKey, oversized, "huge.jpg")
        assertTrue(oversizedRes.isFailure)

        // Download verifies Bearer header & exact bytes
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(byteArrayOf(7, 8, 9))))
        val downRes = apiClient.downloadMedia(baseUrl, adminKey, "med_abc_1")
        assertTrue(downRes.isSuccess)
        assertArrayEquals(byteArrayOf(7, 8, 9), downRes.getOrThrow())
        val downReq = server.takeRequest()
        assertEquals("/api/media/med_abc_1", downReq.path)
        assertEquals("Bearer $adminKey", downReq.getHeader("Authorization"))
    }

    @Test
    fun fullSnapshotSync_neverIncludesSecretsOrEncryptedPiiInOutbox() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val settings = testSettings(baseUrl)
        val coordinator = buildCoordinator(settings)

        // Insert customer & order containing encrypted PII columns
        db.customerDao().upsert(
            CustomerEntity(
                chatId = "chat_sec_1",
                customerCode = "EC-701",
                fullName = "سارا احمدی",
                baleUsername = "sara_a",
                mobileEncrypted = "ENC_MOBILE_SECRET_09120001111",
                primaryAddressEncrypted = "ENC_ADDRESS_SECRET_TEHRAN"
            )
        )
        db.orderDao().upsert(
            OrderEntity(
                id = "ord_sec_1",
                orderCode = "ORD-701",
                chatId = "chat_sec_1",
                customerCode = "EC-701",
                customerName = "سارا احمدی",
                mobileEncrypted = "ENC_MOBILE_SECRET_09120001111",
                shippingAddressEncrypted = "ENC_ADDRESS_SECRET_TEHRAN",
                productTitle = "کیف چرم",
                totalPriceToman = 2_000_000L
            )
        )

        // Enqueue full snapshot while server returns offline/unreachable so outbox rows remain inspectable
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"features":["sync","media"]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"results":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"cursor":"c","hasMore":false,"changes":[]}"""))

        val offlineCoordinator = buildCoordinator(settings, isOnline = { false })
        offlineCoordinator.enqueueFullSnapshotAndSync(settings)

        val outboxRows = db.syncOutboxDao().getAllOnce()
        val allPayloads = outboxRows.joinToString("\n") { it.payloadJson }
        assertTrue(allPayloads.isNotBlank())
        assertTrue(allPayloads.contains("EC-701"))
        assertTrue(allPayloads.contains("ORD-701"))

        // payment_methods (kind=config) MUST include optional cardNumber and cardOwnerName strings
        val paymentConfigOp = outboxRows.firstOrNull {
            it.collection == SyncCollection.PAYMENT_METHODS && it.localId == "payment_config_default"
        }
        assertNotNull("Expected payment_methods config entry in outbox", paymentConfigOp)
        val paymentConfigJson = JSONObject(paymentConfigOp!!.payloadJson)
        assertEquals("config", paymentConfigJson.getString("kind"))
        assertEquals(settings.cardNumber, paymentConfigJson.getString("cardNumber"))
        assertEquals(settings.cardOwnerName, paymentConfigJson.getString("cardOwnerName"))

        val forbiddenSecrets = listOf(
            settings.botToken,
            settings.serverAdminKey,
            settings.geminiApiKey,
            settings.gapGptApiKey,
            settings.websiteApiKey,
            settings.websiteApiSecret,
            settings.paymentProviderToken,
            settings.zarinpalMerchantId,
            settings.idpayApiKey,
            "botToken",
            "serverAdminKey",
            "geminiApiKey",
            "gapGptApiKey",
            "websiteApiKey",
            "websiteApiSecret",
            "paymentProviderToken",
            "zarinpalMerchantId",
            "idpayApiKey",
            "ENC_MOBILE_SECRET_09120001111",
            "ENC_ADDRESS_SECRET_TEHRAN",
            "mobileEncrypted",
            "shippingAddressEncrypted"
        )
        for (secret in forbiddenSecrets) {
            assertFalse("Outbox leaked forbidden token/key: $secret", allPayloads.contains(secret))
        }
    }

    @Test
    fun paymentMethodsConfig_syncsCardNumberAndOwnerBidirectionally_andNeverSyncsForbiddenKeys() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val initialSettings = testSettings(baseUrl)
        prefsRepo.saveSettings(initialSettings)
        val coordinator = buildCoordinator(initialSettings)

        // 1. Push local settings -> verify payment_methods (kind=config) contains cardNumber & cardOwnerName as strings
        coordinator.enqueueSettingsCollections(initialSettings)
        val allOps = db.syncOutboxDao().getAllOnce()
        val appliedResultsJson = allOps.joinToString(",") {
            """{"opId":"${it.opId}","status":"applied","updatedAt":"2026-12-17T14:50:00.000Z"}"""
        }

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"features":["sync","media"],"botRunning":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"results":[$appliedResultsJson]}"""))
        // 2. Server delta updates cardNumber & cardOwnerName (and attempts to inject forbidden keys which must be ignored)
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": true,
                  "cursor": "cur_pm_1",
                  "hasMore": false,
                  "changes": [
                    {
                      "collection": "payment_methods",
                      "id": "payment_config_default",
                      "deleted": false,
                      "updatedAt": "2026-12-17T14:51:00.000Z",
                      "data": {
                        "kind": "config",
                        "cardNumber": "6219-8610-5555-7777",
                        "cardOwnerName": "رضا چرمی",
                        "cardToCardEnabled": true,
                        "botToken": "HIJACKED_TOKEN",
                        "zarinpalMerchantId": "HIJACKED_MERCHANT",
                        "idpayApiKey": "HIJACKED_IDPAY",
                        "paymentProviderToken": "HIJACKED_PROVIDER"
                      }
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val res = coordinator.syncNow(initialSettings)
        assertTrue(res.ok)
        server.takeRequest() // health
        val pushReqBody = JSONObject(server.takeRequest().body.readUtf8())
        val opsArray = pushReqBody.getJSONArray("ops")
        var paymentOpData: JSONObject? = null
        for (i in 0 until opsArray.length()) {
            val opObj = opsArray.getJSONObject(i)
            if (opObj.getString("collection") == SyncCollection.PAYMENT_METHODS) {
                paymentOpData = opObj.getJSONObject("data")
                break
            }
        }
        assertNotNull("Expected payment_methods op in POST /api/sync", paymentOpData)
        val pushedData = paymentOpData!!
        assertEquals("config", pushedData.getString("kind"))
        assertEquals("6037-9911-2233-4455", pushedData.getString("cardNumber"))
        assertEquals("مهدی موسوی", pushedData.getString("cardOwnerName"))
        assertFalse(pushedData.has("botToken"))
        assertFalse(pushedData.has("serverAdminKey"))
        assertFalse(pushedData.has("geminiApiKey"))
        assertFalse(pushedData.has("gapGptApiKey"))
        assertFalse(pushedData.has("websiteApiKey"))
        assertFalse(pushedData.has("websiteApiSecret"))
        assertFalse(pushedData.has("paymentProviderToken"))
        assertFalse(pushedData.has("zarinpalMerchantId"))
        assertFalse(pushedData.has("idpayApiKey"))

        val updated = prefsRepo.settingsFlow.first()
        assertEquals("6219-8610-5555-7777", updated.cardNumber)
        assertEquals("رضا چرمی", updated.cardOwnerName)
        // Local secrets must NOT be overwritten by server payload
        assertEquals(initialSettings.botToken, updated.botToken)
        assertEquals(initialSettings.zarinpalMerchantId, updated.zarinpalMerchantId)
        assertEquals(initialSettings.idpayApiKey, updated.idpayApiKey)
        assertEquals(initialSettings.paymentProviderToken, updated.paymentProviderToken)

        // 3. Server delta omitting optional cardNumber & cardOwnerName safely preserves stored values
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"features":["sync","media"],"botRunning":true}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": true,
                  "cursor": "cur_pm_2",
                  "hasMore": false,
                  "changes": [
                    {
                      "collection": "payment_methods",
                      "id": "payment_config_default",
                      "deleted": false,
                      "updatedAt": "2026-12-17T14:52:00.000Z",
                      "data": {
                        "kind": "config",
                        "snappPayEnabled": false
                      }
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        coordinator.syncNow(updated)
        val afterOmitted = prefsRepo.settingsFlow.first()
        assertEquals("6219-8610-5555-7777", afterOmitted.cardNumber)
        assertEquals("رضا چرمی", afterOmitted.cardOwnerName)
        assertFalse(afterOmitted.snappPayEnabled)
    }
}
