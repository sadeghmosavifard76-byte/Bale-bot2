package com.example.security

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import coil.ImageLoader
import coil.fetch.SourceResult
import coil.request.Options
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.CrmStore
import com.example.data.local.FinanceCrmFollowUpStore
import com.example.data.local.PendingChannelProductStore
import com.example.data.local.SecretCredentials
import com.example.data.local.SecretStore
import com.example.data.local.database.CharmYarDatabase
import com.example.data.local.database.entities.AutoReplyRuleEntity
import com.example.data.local.database.entities.BotMessageEntity
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.local.database.entities.LeatherProductEntity
import com.example.data.model.AutoReplyRule
import com.example.data.model.BotSettings
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.LeatherProduct
import com.example.data.model.PaymentLink
import com.example.data.model.PendingChannelProduct
import com.example.data.remote.BaleApiResult
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleFileCoilFetcher
import com.example.data.remote.BaleFileCoilKeyer
import com.example.data.remote.BaleFileReference
import com.example.data.remote.MaskedBaleLoggingInterceptor
import com.example.util.BackupManager
import com.example.util.HtmlExporter
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class BotTokenLeakPreventionTest {

    private lateinit var context: Context
    private lateinit var server: MockWebServer
    private val capturedLogs = mutableListOf<String>()
    private lateinit var maskedInterceptor: MaskedBaleLoggingInterceptor
    private lateinit var baleService: BaleBotService

    private val testToken = "987654321:TOP_SECRET_BOT_TOKEN_XYZ987"
    private val botTokenNeedle = "bot$testToken"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        capturedLogs.clear()
        server = MockWebServer()
        server.start()
        maskedInterceptor = MaskedBaleLoggingInterceptor { line -> capturedLogs.add(line) }
        baleService = BaleBotService(
            baseUrl = server.url("/").toString().trimEnd('/'),
            retryBackoffBaseMs = 5L,
            client = BaleBotService.defaultOkHttpClient(maskedInterceptor)
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun baleFileReference_stripsTokenUrlsAndPreservesSafeReferences() {
        assertEquals(
            "photos/bag_42.jpg",
            BaleFileReference.stripTokenToFilePath("https://tapi.bale.ai/file/bot$testToken/photos/bag_42.jpg")
        )
        assertEquals(
            "voice/customer_note.ogg",
            BaleFileReference.stripTokenToFilePath("https://tapi.bale.ai/bot$testToken/voice/customer_note.ogg?v=1")
        )
        assertNull(
            BaleFileReference.stripTokenToFilePath("https://tapi.bale.ai/bot$testToken")
        )
        assertNull(
            BaleFileReference.stripTokenToFilePath("https://tapi.bale.ai/file/bot$testToken/../../etc/passwd")
        )
        assertEquals(
            "file:///data/user/0/com.example/files/rcpt.jpg",
            BaleFileReference.stripTokenToFilePath("file:///data/user/0/com.example/files/rcpt.jpg")
        )
        assertEquals(
            "https://cdn.example.ir/leather/shoe.jpg",
            BaleFileReference.stripTokenToFilePath("https://cdn.example.ir/leather/shoe.jpg")
        )

        assertTrue(BaleFileReference.isBaleFileReference("photos/bag_42.jpg"))
        assertTrue(BaleFileReference.isBaleFileReference("bale-file://id/file_123"))
        assertFalse(BaleFileReference.isBaleFileReference("https://cdn.example.ir/leather/shoe.jpg"))
        assertFalse(BaleFileReference.isBaleFileReference("file:///data/user/0/app/files/a.jpg"))
        assertFalse(BaleFileReference.isBaleFileReference("content://media/external/images/1"))
    }

    @Test
    fun baleBotService_storesOnlyRelativeFilePath_neverTokenUrl_andDownloadsOnDemand() = runBlocking {
        // 1. Direct getFileDownloadUrl must return ONLY relative file_path
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"ok":true,"result":{"file_id":"fid_1","file_path":"photos/shoe_77.jpg"}}""")
        )
        val pathOnly = baleService.getFileDownloadUrl(testToken, "fid_1")
        assertEquals("photos/shoe_77.jpg", pathOnly)
        assertFalse(pathOnly.orEmpty().contains(botTokenNeedle))
        assertFalse(pathOnly.orEmpty().contains(testToken))

        // 2. getUpdatesBatch with incoming photo + voice + channel post must store ONLY file_path
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "ok": true,
                      "result": [
                        {
                          "update_id": 5001,
                          "message": {
                            "message_id": 10,
                            "date": 1750000100,
                            "chat": {"id": 445566, "type": "private"},
                            "from": {"id": 445566, "is_bot": false, "first_name": "سارا"},
                            "caption": "سلام این مدل موجوده؟",
                            "photo": [{"file_id": "photo_id_5001"}],
                            "voice": {"file_id": "voice_id_5001", "duration": 6}
                          }
                        },
                        {
                          "update_id": 5002,
                          "channel_post": {
                            "message_id": 20,
                            "date": 1750000200,
                            "chat": {"id": -10099, "type": "channel", "title": "کانال چرم", "username": "charm_ch"},
                            "caption": "کیف دوشی چرم طبیعی",
                            "photo": [{"file_id": "ch_photo_5002"}]
                          }
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"ok":true,"result":{"file_id":"photo_id_5001","file_path":"photos/customer_5001.jpg"}}""")
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"ok":true,"result":{"file_id":"voice_id_5001","file_path":"voice/customer_5001.ogg"}}""")
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"ok":true,"result":{"file_id":"ch_photo_5002","file_path":"photos/channel_5002.jpg"}}""")
        )

        val batch = (baleService.getUpdatesBatch(testToken) as BaleApiResult.Success).data
        assertEquals(1, batch.messages.size)
        assertEquals("photos/customer_5001.jpg", batch.messages.first().photoDownloadUrl)
        assertEquals("voice/customer_5001.ogg", batch.messages.first().voiceDownloadUrl)
        assertEquals(1, batch.channelPosts.size)
        assertEquals("photos/channel_5002.jpg", batch.channelPosts.first().photoDownloadUrl)

        val serializedBatch = batch.toString()
        assertFalse("Batch models must never contain bot<token>", serializedBatch.contains(botTokenNeedle))
        assertFalse("Batch models must never contain raw token", serializedBatch.contains(testToken))

        // 3. On-demand download by relative path builds /file/bot<token>/<path> at request time & masks logs
        val expectedBytes = byteArrayOf(0x4F, 0x67, 0x67, 0x53, 0x10, 0x20)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(expectedBytes))
        )
        val dl = baleService.downloadFileByPath(testToken, "voice/customer_5001.ogg")
        assertTrue(dl is BaleApiResult.Success)
        assertArrayEquals(expectedBytes, (dl as BaleApiResult.Success).data)

        // Verify ZERO logs ever leaked bot<token> or raw token
        assertTrue(capturedLogs.isNotEmpty())
        capturedLogs.forEach { line ->
            assertFalse("Log leaked bot<token>: $line", line.contains(botTokenNeedle))
            assertFalse("Log leaked raw token: $line", line.contains(testToken))
        }
    }

    @Test
    fun baleFileCoilFetcher_buildsUrlOnDemandForPathAndFileId_withTokenFreeKeyAndLogs() = runBlocking {
        val maskedClient = BaleBotService.defaultOkHttpClient(maskedInterceptor)
        val baseUrl = server.url("/").toString().trimEnd('/')
        val factory = BaleFileCoilFetcher.Factory(
            okHttpClient = maskedClient,
            tokenProvider = { testToken },
            baleService = baleService,
            baseUrl = baseUrl
        )
        val keyer = BaleFileCoilKeyer()
        val options = Options(context)
        val imageLoader = ImageLoader(context)

        // Non-Bale URLs must NOT be intercepted
        assertNull(factory.create("https://cdn.example.ir/bag.jpg", options, imageLoader))
        assertNull(factory.create("file:///data/user/0/app/files/local.jpg", options, imageLoader))
        assertNull(keyer.key("https://cdn.example.ir/bag.jpg", options))

        // 1. Fetch by clean relative file_path
        val fakeJpeg1 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x01)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "image/jpeg")
                .setBody(Buffer().write(fakeJpeg1))
        )
        val pathKey = keyer.key("photos/coil_bag.jpg", options)
        assertEquals("bale_path:photos/coil_bag.jpg", pathKey)
        assertFalse(pathKey.orEmpty().contains(testToken))

        val pathFetcher = factory.create("photos/coil_bag.jpg", options, imageLoader)
        assertNotNull(pathFetcher)
        val pathResult = pathFetcher!!.fetch() as SourceResult
        val fetchedBytes1 = pathResult.source.source().use { it.readByteArray() }
        assertArrayEquals(fakeJpeg1, fetchedBytes1)
        val req1 = server.takeRequest()
        assertEquals("/file/bot$testToken/photos/coil_bag.jpg", req1.path)

        // 2. Fetch by token-free bale-file://id/<file_id> (calls getFile -> then downloads)
        val fakeJpeg2 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 0x02)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"ok":true,"result":{"file_id":"fid_coil_99","file_path":"photos/resolved_99.jpg"}}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "image/jpeg")
                .setBody(Buffer().write(fakeJpeg2))
        )
        val idUri = BaleFileReference.fileIdUri("fid_coil_99")
        assertEquals("bale_id:fid_coil_99", keyer.key(idUri, options))

        val idFetcher = factory.create(idUri, options, imageLoader)
        assertNotNull(idFetcher)
        val idResult = idFetcher!!.fetch() as SourceResult
        val fetchedBytes2 = idResult.source.source().use { it.readByteArray() }
        assertArrayEquals(fakeJpeg2, fetchedBytes2)

        val getFileReq = server.takeRequest()
        assertEquals("/bot$testToken/getFile", getFileReq.path)
        val dlReq2 = server.takeRequest()
        assertEquals("/file/bot$testToken/photos/resolved_99.jpg", dlReq2.path)

        // Verify Coil OkHttp logs contain ZERO bot<token> or raw token
        capturedLogs.forEach { line ->
            assertFalse("Coil HTTP log leaked bot<token>: $line", line.contains(botTokenNeedle))
            assertFalse("Coil HTTP log leaked raw token: $line", line.contains(testToken))
        }
    }

    @Test
    fun migration9To10_stripsBotTokenFromLegacyBotMessagesAndMediaColumnsLosslessly() = runBlocking {
        val dbName = "test_mig_v9_to_v10_token_strip.db"
        context.deleteDatabase(dbName)

        // Seed a complete real v9 database by running migrations 1 -> 9 on a raw SQLite DB
        val openHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(9) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        CharmYarDatabase.MIGRATION_1_2.migrate(db)
                        CharmYarDatabase.MIGRATION_2_3.migrate(db)
                        CharmYarDatabase.MIGRATION_3_4.migrate(db)
                        CharmYarDatabase.MIGRATION_4_5.migrate(db)
                        CharmYarDatabase.MIGRATION_5_6.migrate(db)
                        CharmYarDatabase.MIGRATION_6_7.migrate(db)
                        CharmYarDatabase.MIGRATION_7_8.migrate(db)
                        CharmYarDatabase.MIGRATION_8_9.migrate(db)
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        openHelper.writableDatabase.use { sqlDb ->
            // Row 1: Legacy bot_messages row containing full /file/bot<token>/ URLs for both photo & voice
            sqlDb.execSQL(
                """
                INSERT INTO `bot_messages` (
                    `messageKey`, `updateId`, `messageId`, `chatId`, `senderName`, `senderUsername`,
                    `text`, `photoFileId`, `photoDownloadUrl`, `voiceFileId`, `voiceDownloadUrl`,
                    `voiceDurationSec`, `dateEpochSeconds`, `matchedRuleTitle`, `autoReplied`,
                    `fromSeller`, `replySource`
                ) VALUES (
                    'in_901_chat1_10', 901, 10, 'chat1', 'مریم رضایی', 'maryam',
                    'عکس و ویس سفارش', 'pf_901',
                    'https://tapi.bale.ai/file/bot$testToken/photos/legacy_bag_901.jpg',
                    'vf_901',
                    'https://tapi.bale.ai/file/bot$testToken/voice/legacy_note_901.ogg',
                    14, 1750000100, 'فروش کیف', 1, 0, 'AI_AUTO'
                )
                """.trimIndent()
            )
            // Row 2: Local file:// and non-Bale public https:// URL must stay untouched
            sqlDb.execSQL(
                """
                INSERT INTO `bot_messages` (
                    `messageKey`, `updateId`, `messageId`, `chatId`, `senderName`, `senderUsername`,
                    `text`, `photoFileId`, `photoDownloadUrl`, `voiceFileId`, `voiceDownloadUrl`,
                    `voiceDurationSec`, `dateEpochSeconds`, `matchedRuleTitle`, `autoReplied`,
                    `fromSeller`, `replySource`
                ) VALUES (
                    'out_chat1_11', -902, 11, 'chat1', 'مریم رضایی', 'maryam',
                    'پاسخ صوتی فروشنده', NULL,
                    'file:///data/user/0/com.example/files/local_bag.jpg',
                    NULL,
                    'https://cdn.example.ir/audio/sample.ogg',
                    8, 1750000200, NULL, 0, 1, 'VOICE'
                )
                """.trimIndent()
            )
            // Row 3: Pure text row with NULL URLs must survive untouched
            sqlDb.execSQL(
                """
                INSERT INTO `bot_messages` (
                    `messageKey`, `updateId`, `messageId`, `chatId`, `senderName`, `senderUsername`,
                    `text`, `photoFileId`, `photoDownloadUrl`, `voiceFileId`, `voiceDownloadUrl`,
                    `voiceDurationSec`, `dateEpochSeconds`, `matchedRuleTitle`, `autoReplied`,
                    `fromSeller`, `replySource`
                ) VALUES (
                    'in_903_chat2_12', 903, 12, 'chat2', 'علی', 'ali',
                    'سلام قیمت کفش چرم چنده؟', NULL, NULL, NULL, NULL,
                    0, 1750000300, NULL, 0, 0, ''
                )
                """.trimIndent()
            )
            // Also seed legacy token URLs in financial_events, leather_products, auto_reply_rules
            sqlDb.execSQL(
                """
                INSERT INTO `financial_events` (
                    `id`, `timestampEpochMs`, `chatId`, `customerCode`, `customerName`,
                    `orderCode`, `productTitle`, `amountToman`, `gatewayType`, `trackingCode`,
                    `eventType`, `financeStatus`, `receiptPhotoUrl`, `receiptFileId`,
                    `receiptApproved`, `note`, `updatedAtEpochMs`
                ) VALUES (
                    'fe_901', 1750000400000, 'chat1', 'EC-1001', 'مریم',
                    'ORD-1001', 'کیف چرم', 3500000, 'کارت‌به‌کارت', 'RCP-1001',
                    'RECEIPT_SUBMITTED', 'NEEDS_FOLLOW_UP',
                    'https://tapi.bale.ai/file/bot$testToken/photos/rcpt_901.jpg',
                    'rcpt_fid_901', 0, 'رسید واریز', 1750000400000
                )
                """.trimIndent()
            )
            sqlDb.execSQL(
                """
                INSERT INTO `leather_products` (
                    `id`, `userId`, `title`, `category`, `leatherType`, `priceToman`,
                    `stockCount`, `sizes`, `colors`, `description`, `imageUrl`, `paymentUrl`,
                    `featured`, `createdAt`, `updatedAt`
                ) VALUES (
                    'prod_901', 'local', 'کفش چرم تبریز', 'SHOES_FORMAL', 'COWHIDE', 4900000,
                    6, '41-44', 'مشکی', 'چرم طبیعی گاوی',
                    'https://tapi.bale.ai/file/bot$testToken/photos/prod_901.jpg',
                    'https://zarinp.al/charmyar', 1, 1750000000000, 1750000000000
                )
                """.trimIndent()
            )
            sqlDb.execSQL(
                """
                INSERT INTO `auto_reply_rules` (
                    `id`, `userId`, `title`, `keywords`, `matchType`, `category`,
                    `replyText`, `paymentLink`, `photoUrl`, `active`, `triggerCount`,
                    `createdAt`, `updatedAt`
                ) VALUES (
                    'rule_901', 'local', 'ارسال کاتالوگ', 'کاتالوگ', 'CONTAINS', 'SALES',
                    'کاتالوگ جدید خدمت شما', NULL,
                    'https://tapi.bale.ai/file/bot$testToken/photos/rule_901.jpg',
                    1, 5, 1750000000000, 1750000000000
                )
                """.trimIndent()
            )
        }
        openHelper.close()

        // Open with Room v10 and MIGRATION_9_10
        val migratedDb = Room.databaseBuilder(context, CharmYarDatabase::class.java, dbName)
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
            val allMessages = migratedDb.botMessageDao().getAllMessagesOnce().associateBy { it.messageKey }
            assertEquals("Zero rows may be lost during v9->v10 migration", 3, allMessages.size)

            val m1 = allMessages["in_901_chat1_10"]!!
            assertEquals("photos/legacy_bag_901.jpg", m1.photoDownloadUrl)
            assertEquals("voice/legacy_note_901.ogg", m1.voiceDownloadUrl)
            assertEquals("pf_901", m1.photoFileId)
            assertEquals("vf_901", m1.voiceFileId)
            assertEquals("عکس و ویس سفارش", m1.text)
            assertEquals(14, m1.voiceDurationSec)
            assertEquals("فروش کیف", m1.matchedRuleTitle)

            val m2 = allMessages["out_chat1_11"]!!
            assertEquals("file:///data/user/0/com.example/files/local_bag.jpg", m2.photoDownloadUrl)
            assertEquals("https://cdn.example.ir/audio/sample.ogg", m2.voiceDownloadUrl)

            val m3 = allMessages["in_903_chat2_12"]!!
            assertNull(m3.photoDownloadUrl)
            assertNull(m3.voiceDownloadUrl)
            assertEquals("سلام قیمت کفش چرم چنده؟", m3.text)

            val fe = migratedDb.financialEventDao().getById("fe_901")!!
            assertEquals("photos/rcpt_901.jpg", fe.receiptPhotoUrl)

            val prod = migratedDb.leatherProductDao().findById("prod_901")!!
            assertEquals("photos/prod_901.jpg", prod.imageUrl)

            val rule = migratedDb.autoReplyRuleDao().findById("rule_901")!!
            assertEquals("photos/rule_901.jpg", rule.photoUrl)

            // Raw SQLite dump scan: ZERO bot<token> or raw token anywhere in migrated DB
            val rawCheck = SQLiteDatabase.openDatabase(
                context.getDatabasePath(dbName).absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY
            )
            try {
                val tables = listOf("bot_messages", "financial_events", "leather_products", "auto_reply_rules")
                for (table in tables) {
                    rawCheck.rawQuery("SELECT * FROM `$table`", null).use { cursor ->
                        while (cursor.moveToNext()) {
                            for (col in 0 until cursor.columnCount) {
                                if (cursor.getType(col) == android.database.Cursor.FIELD_TYPE_STRING) {
                                    val cell = cursor.getString(col).orEmpty()
                                    assertFalse("Migrated table $table leaked bot<token>: $cell", cell.contains(botTokenNeedle))
                                    assertFalse("Migrated table $table leaked raw token: $cell", cell.contains(testToken))
                                }
                            }
                        }
                    }
                }
            } finally {
                rawCheck.close()
            }
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun noBotTokenRemainsInRoom_backupJson_restoredDb_htmlExport_pendingFile_orLogs() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val secretStore = SecretStore(context)
        val pendingFile = File(context.cacheDir, "test_pending_channel_no_token.json").apply { delete() }

        try {
            secretStore.save(SecretCredentials(botToken = testToken))
            val prefsRepo = BotPreferencesRepository(context, secretStore)
            val crmStore = CrmStore(context, db.botMessageDao())
            val financeStore = FinanceCrmFollowUpStore(
                financialEventDao = db.financialEventDao(),
                crmMetaDao = db.crmCustomerMetaDao(),
                followUpDao = db.followUpScheduleDao()
            )
            val pendingStore = PendingChannelProductStore(pendingFile)

            val poisonedPhotoUrl = "https://tapi.bale.ai/file/bot$testToken/photos/bag_secret.jpg"
            val poisonedVoiceUrl = "https://tapi.bale.ai/file/bot$testToken/voice/note_secret.ogg"
            val now = 1_750_000_500_000L

            // 1. Insert poisoned URLs via domain/store layers -> Room must strip token automatically
            crmStore.upsertMessages(
                listOf(
                    IncomingBaleMessage(
                        updateId = 7001L,
                        messageId = 71L,
                        chatId = "chat_sec",
                        senderName = "زهرا",
                        senderUsername = "zahra",
                        text = "پیام مشتری",
                        photoFileId = "pf_7001",
                        photoDownloadUrl = poisonedPhotoUrl,
                        voiceFileId = "vf_7001",
                        voiceDownloadUrl = poisonedVoiceUrl,
                        voiceDurationSec = 5,
                        dateEpochSeconds = 1750000500L
                    )
                )
            )
            db.leatherProductDao().upsert(
                LeatherProductEntity.fromDomain(
                    LeatherProduct(
                        id = "p_sec_1",
                        title = "کیف چرم طبیعی",
                        description = "مرجع داخلی https://tapi.bale.ai/file/bot$testToken/photos/bag_secret.jpg",
                        priceToman = 3_200_000L,
                        imageUrl = poisonedPhotoUrl,
                        paymentUrl = poisonedPhotoUrl
                    ),
                    nowMs = now
                )
            )
            db.autoReplyRuleDao().upsert(
                AutoReplyRuleEntity.fromDomain(
                    AutoReplyRule(
                        id = "r_sec_1",
                        title = "قانون کاتالوگ",
                        keywords = "کاتالوگ",
                        replyText = "سلام",
                        photoUrl = poisonedPhotoUrl,
                        paymentLink = poisonedPhotoUrl
                    ),
                    nowMs = now
                )
            )
            financeStore.recordFinancialEvent(
                chatId = "chat_sec",
                customerCode = "EC-7001",
                eventType = FinancialEventEntity.EVENT_RECEIPT_SUBMITTED,
                financeStatus = FinancialEventEntity.STATUS_NEEDS_FOLLOW_UP,
                receiptPhotoUrl = poisonedPhotoUrl,
                receiptFileId = "pf_7001",
                note = "رسید با لینک $poisonedPhotoUrl"
            )
            pendingStore.upsertPending(
                PendingChannelProduct(
                    id = "pend_sec_1",
                    sourceChannelId = "-1001",
                    sourceMessageId = 55L,
                    rawPostText = "پست با لینک $poisonedPhotoUrl",
                    title = "کفش چرم عسلی",
                    description = "توضیحات $poisonedPhotoUrl",
                    imageUrl = poisonedPhotoUrl,
                    paymentUrl = poisonedPhotoUrl
                )
            )

            // Verify Room entities stored clean relative paths & zero bot<token>
            val storedMsg = db.botMessageDao().getAllMessagesOnce().single()
            assertEquals("photos/bag_secret.jpg", storedMsg.photoDownloadUrl)
            assertEquals("voice/note_secret.ogg", storedMsg.voiceDownloadUrl)
            assertEquals("photos/bag_secret.jpg", db.leatherProductDao().findById("p_sec_1")?.imageUrl)
            assertNull(db.leatherProductDao().findById("p_sec_1")?.paymentUrl)
            assertEquals("photos/bag_secret.jpg", db.autoReplyRuleDao().findById("r_sec_1")?.photoUrl)
            assertEquals("photos/bag_secret.jpg", db.financialEventDao().getAllOnce().single().receiptPhotoUrl)

            // Verify pending_channel_products.json on disk contains ZERO bot<token>
            val pendingDiskText = pendingFile.readText(Charsets.UTF_8)
            assertFalse("Pending JSON file leaked bot<token>", pendingDiskText.contains(botTokenNeedle))
            assertFalse("Pending JSON file leaked raw token", pendingDiskText.contains(testToken))
            val parsedPending = org.json.JSONObject(pendingDiskText)
                .getJSONArray("items")
                .getJSONObject(0)
            assertEquals("photos/bag_secret.jpg", parsedPending.getString("imageUrl"))

            // 2. Verify BackupManager JSON export contains ZERO bot<token>
            val backupManager = BackupManager(db, prefsRepo)
            val exportedJson = backupManager.exportToJson()
            assertFalse("Backup JSON leaked bot<token>", exportedJson.contains(botTokenNeedle))
            assertFalse("Backup JSON leaked raw token", exportedJson.contains(testToken))
            val parsedBackupMsg = org.json.JSONObject(exportedJson)
                .getJSONArray("bot_messages")
                .getJSONObject(0)
            assertEquals("photos/bag_secret.jpg", parsedBackupMsg.getString("photoDownloadUrl"))
            assertEquals("voice/note_secret.ogg", parsedBackupMsg.getString("voiceDownloadUrl"))

            // 3. Verify restoring a LEGACY backup JSON that still had /file/bot<token>/ strips token on restore!
            val poisonedLegacyBackup = """
                {
                  "app": "charmyar_bale",
                  "schemaVersion": 2,
                  "bot_messages": [
                    {
                      "messageKey": "in_legacy_bk_1",
                      "updateId": 888,
                      "messageId": 88,
                      "chatId": "chat_bk",
                      "senderName": "احمد",
                      "senderUsername": "ahmad",
                      "text": "رسید ارسال شد $poisonedPhotoUrl",
                      "photoFileId": "pf_88",
                      "photoDownloadUrl": "$poisonedPhotoUrl",
                      "voiceFileId": "vf_88",
                      "voiceDownloadUrl": "$poisonedVoiceUrl",
                      "voiceDurationSec": 3,
                      "dateEpochSeconds": 1750000900,
                      "matchedRuleTitle": "",
                      "autoReplied": false,
                      "fromSeller": false,
                      "replySource": ""
                    }
                  ],
                  "leather_products": [
                    {
                      "id": "prod_bk_legacy",
                      "title": "کمربند چرم",
                      "description": "لینک قدیمی $poisonedPhotoUrl",
                      "imageUrl": "$poisonedPhotoUrl",
                      "paymentUrl": "$poisonedPhotoUrl"
                    }
                  ]
                }
            """.trimIndent()
            val restoreRes = backupManager.restoreFromJson(poisonedLegacyBackup)
            assertTrue(restoreRes.isSuccess)
            val restoredMsg = db.botMessageDao().getAllMessagesOnce().first { it.messageKey == "in_legacy_bk_1" }
            assertEquals("photos/bag_secret.jpg", restoredMsg.photoDownloadUrl)
            assertEquals("voice/note_secret.ogg", restoredMsg.voiceDownloadUrl)
            assertFalse(restoredMsg.text.contains(botTokenNeedle))
            assertFalse(restoredMsg.text.contains(testToken))
            val restoredProd = db.leatherProductDao().findById("prod_bk_legacy")!!
            assertEquals("photos/bag_secret.jpg", restoredProd.imageUrl)
            assertNull(restoredProd.paymentUrl)
            assertFalse(restoredProd.description.contains(botTokenNeedle))

            // 4. Verify HtmlExporter output contains ZERO bot<token> even when fed poisoned models
            val html = HtmlExporter.generateDashboardHtml(
                settings = BotSettings(
                    shopName = "چرم‌یار $poisonedPhotoUrl",
                    botToken = testToken,
                    botUsername = "@charmyar_bot"
                ),
                products = listOf(
                    LeatherProduct(
                        id = "h_1",
                        title = "کیف اداری",
                        description = "جزئیات $poisonedPhotoUrl",
                        priceToman = 4_100_000L,
                        imageUrl = poisonedPhotoUrl,
                        paymentUrl = poisonedPhotoUrl
                    )
                ),
                autoReplies = listOf(
                    AutoReplyRule(
                        id = "hr_1",
                        title = "پاسخ $poisonedPhotoUrl",
                        keywords = "قیمت",
                        replyText = "متن $poisonedPhotoUrl",
                        photoUrl = poisonedPhotoUrl
                    )
                ),
                paymentLinks = listOf(
                    PaymentLink(
                        id = "hl_1",
                        title = "فاکتور $poisonedPhotoUrl",
                        customerName = "مشتری",
                        url = poisonedPhotoUrl
                    )
                ),
                broadcasts = emptyList()
            )
            assertFalse("HTML export leaked bot<token>", html.contains(botTokenNeedle))
            assertFalse("HTML export leaked raw token", html.contains(testToken))
            assertNull(HtmlExporter.safeHttpsUrl(poisonedPhotoUrl))
        } finally {
            secretStore.clearAll()
            pendingFile.delete()
            db.close()
        }
    }
}
