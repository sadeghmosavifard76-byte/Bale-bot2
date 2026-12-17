package com.example.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.SecretCredentials
import com.example.data.local.SecretStore
import com.example.data.local.database.CharmYarDatabase
import com.example.data.local.database.entities.AiKnowledgeEntity
import com.example.data.local.database.entities.AutoReplyRuleEntity
import com.example.data.local.database.entities.BotMessageEntity
import com.example.data.local.database.entities.BroadcastLogEntity
import com.example.data.local.database.entities.ChatOrderStateEntity
import com.example.data.local.database.entities.ChatPreferenceEntity
import com.example.data.local.database.entities.ContentDraftEntity
import com.example.data.local.database.entities.CrmCustomerMetaEntity
import com.example.data.local.database.entities.CustomerEntity
import com.example.data.local.database.entities.CustomerNeedProfileEntity
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.local.database.entities.FollowUpScheduleEntity
import com.example.data.local.database.entities.LeatherProductEntity
import com.example.data.local.database.entities.MessageTemplateEntity
import com.example.data.local.database.entities.OrderEntity
import com.example.data.local.database.entities.PaymentLinkEntity
import com.example.data.local.database.entities.ProcessedUpdateEntity
import com.example.data.local.database.entities.SavedChatEntity
import com.example.util.BackupManager
import kotlinx.coroutines.runBlocking
import org.junit.After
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CharmYarDatabaseTest {

    private lateinit var context: Context
    private lateinit var db: CharmYarDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun allNineDaos_crudAndIndexedQueries_succeed() = runBlocking {
        val now = 1_750_000_000_000L

        // 1. bot_messages
        val msg = BotMessageEntity(
            messageKey = "in_100_1",
            updateId = 100L,
            messageId = 1L,
            chatId = "chat_9001",
            senderName = "سارا رضایی",
            senderUsername = "sara_leather",
            text = "قیمت کیف دوشی چرم بزی چنده؟",
            photoFileId = null,
            photoDownloadUrl = null,
            voiceFileId = null,
            voiceDownloadUrl = null,
            voiceDurationSec = 0,
            dateEpochSeconds = 1_750_000_000L,
            matchedRuleTitle = "قیمت",
            autoReplied = true,
            fromSeller = false,
            replySource = "AUTO_RULE"
        )
        db.botMessageDao().upsertAll(listOf(msg))
        assertEquals(1, db.botMessageDao().getAllMessagesOnce().size)
        assertEquals(1, db.botMessageDao().getMessagesByChatId("chat_9001").size)
        assertEquals(100L, db.botMessageDao().getMaxIncomingUpdateId())

        // 2. saved_chats
        val chat = SavedChatEntity(
            id = "sc_1",
            userId = "local",
            chatId = "chat_9001",
            displayName = "سارا رضایی",
            username = "sara_leather",
            segment = "VIP",
            notes = "علاقه‌مند به چرم عسلی",
            createdAt = now,
            updatedAt = now
        )
        db.savedChatDao().upsert(chat)
        assertEquals("سارا رضایی", db.savedChatDao().findByChatId("chat_9001")?.displayName)

        // 3. auto_reply_rules
        val rule = AutoReplyRuleEntity(
            id = "rule_1",
            userId = "local",
            title = "گارانتی چرم",
            keywords = "گارانتی، ضمانت",
            matchType = "CONTAINS",
            category = "SALES",
            replyText = "تمام محصولات ۲۴ ماه گارانتی دارند.",
            paymentLink = null,
            photoUrl = null,
            active = true,
            triggerCount = 2L,
            createdAt = now,
            updatedAt = now
        )
        db.autoReplyRuleDao().upsert(rule)
        db.autoReplyRuleDao().incrementTriggerCount("rule_1", now + 10)
        db.autoReplyRuleDao().setActive("rule_1", false, now + 20)
        val loadedRule = db.autoReplyRuleDao().findById("rule_1")
        assertNotNull(loadedRule)
        assertEquals(3L, loadedRule?.triggerCount)
        assertFalse(loadedRule?.active ?: true)

        // 4. leather_products
        val product = LeatherProductEntity(
            id = "prod_1",
            userId = "local",
            title = "کیف اداری چرم گاوی",
            category = "BAGS_MEN",
            leatherType = "COWHIDE",
            priceToman = 6_850_000L,
            stockCount = 5L,
            sizes = "40x30",
            colors = "عسلی، مشکی",
            description = "دست‌دوز تبریز",
            imageUrl = null,
            paymentUrl = "https://pay.example/p1",
            featured = true,
            createdAt = now,
            updatedAt = now
        )
        db.leatherProductDao().upsert(product)
        assertEquals(1, db.leatherProductDao().getByCategory("BAGS_MEN").size)
        assertEquals(6_850_000L, db.leatherProductDao().findById("prod_1")?.priceToman)

        // 5. payment_links
        val payment = PaymentLinkEntity(
            id = "pay_1",
            userId = "local",
            title = "فاکتور کیف اداری",
            customerName = "سارا رضایی",
            customerChatId = "chat_9001",
            productName = "کیف اداری چرم گاوی",
            amountToman = 6_850_000L,
            gatewayType = "BALE_WALLET",
            url = "https://bale.ai/pay/1",
            trackingCode = "TRK-101",
            status = "PENDING",
            createdAt = now,
            updatedAt = now
        )
        db.paymentLinkDao().upsert(payment)
        assertEquals(1, db.paymentLinkDao().getByStatus("PENDING").size)
        db.paymentLinkDao().updateStatus("pay_1", "PAID", now + 30)
        assertEquals("PAID", db.paymentLinkDao().findById("pay_1")?.status)

        // 6. broadcast_logs
        val log = BroadcastLogEntity(
            id = "bc_1",
            userId = "local",
            title = "کالکشن پاییزه چرم",
            messageText = "تخفیف ۱۵ درصدی کیف‌های دست‌دوز",
            category = "VIP",
            hasPhoto = true,
            photoLabel = "autumn.jpg",
            paymentUrl = "",
            recipientCount = 20L,
            deliveredCount = 19L,
            failedCount = 1L,
            status = "SENT",
            createdAt = now,
            updatedAt = now
        )
        db.broadcastLogDao().upsert(log)
        assertEquals(19L, db.broadcastLogDao().getAllOnce().first().deliveredCount)

        // 7. message_templates
        val tpl = MessageTemplateEntity(
            id = "tpl_1",
            title = "پیگیری ارسال",
            category = "پشتیبانی",
            body = "سفارش شما با پست پیشتاز ارسال شد.",
            updatedAt = now
        )
        db.messageTemplateDao().upsert(tpl)
        assertEquals(1, db.messageTemplateDao().getAllOnce().size)

        // 8. ai_knowledge
        val knowledge = AiKnowledgeEntity(
            id = "kn_1",
            title = "سیاست تعویض سایز",
            category = "سیاست فروشگاه",
            content = "تعویض سایز کفش تا ۷ روز رایگان است.",
            enabled = true,
            updatedAt = now
        )
        db.aiKnowledgeDao().upsert(knowledge)
        assertEquals(1, db.aiKnowledgeDao().count())
        db.aiKnowledgeDao().setEnabled("kn_1", false, now + 50)
        assertFalse(db.aiKnowledgeDao().getAllOnce().first().enabled)

        // 9. content_drafts
        val draft = ContentDraftEntity(
            id = "draft_1",
            title = "پست معرفی کمربند چرم",
            channel = "bale_channel",
            body = "چرم گاوی تک‌لایه با سگک برنجی",
            status = "DRAFT",
            updatedAt = now
        )
        db.contentDraftDao().upsert(draft)
        assertEquals(1, db.contentDraftDao().getAllOnce().size)

        // Delete verification
        db.leatherProductDao().deleteById("prod_1")
        assertNull(db.leatherProductDao().findById("prod_1"))
    }

    @Test
    fun migration1To2_preservesLegacyCrmMessagesAndCreatesAll9Tables() = runBlocking {
        val dbName = "test_migration_1_2_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // Create authentic v1 database with legacy crm_messages table + 1 row
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `crm_messages` (
                `messageKey` TEXT NOT NULL,
                `updateId` INTEGER NOT NULL,
                `messageId` INTEGER NOT NULL,
                `chatId` TEXT NOT NULL,
                `senderName` TEXT NOT NULL,
                `senderUsername` TEXT NOT NULL,
                `text` TEXT NOT NULL,
                `photoFileId` TEXT,
                `photoDownloadUrl` TEXT,
                `voiceFileId` TEXT,
                `voiceDownloadUrl` TEXT,
                `voiceDurationSec` INTEGER NOT NULL,
                `dateEpochSeconds` INTEGER NOT NULL,
                `matchedRuleTitle` TEXT,
                `autoReplied` INTEGER NOT NULL,
                `fromSeller` INTEGER NOT NULL,
                `replySource` TEXT NOT NULL,
                PRIMARY KEY(`messageKey`)
            )
            """.trimIndent()
        )
        sqlite.execSQL(
            """
            INSERT INTO `crm_messages` (
                `messageKey`, `updateId`, `messageId`, `chatId`, `senderName`, `senderUsername`,
                `text`, `photoFileId`, `photoDownloadUrl`, `voiceFileId`, `voiceDownloadUrl`,
                `voiceDurationSec`, `dateEpochSeconds`, `matchedRuleTitle`, `autoReplied`,
                `fromSeller`, `replySource`
            ) VALUES (
                'legacy_1', 77, 12, '551122', 'علی محمدی', 'ali_m',
                'سلام، کفش آکسفورد سایز ۴۲ موجوده؟', NULL, NULL, NULL, NULL,
                0, 1749999000, NULL, 0, 0, ''
            )
            """.trimIndent()
        )
        sqlite.version = 1
        sqlite.close()

        // Open with Room v6 + real lossless migrations 1->2->3->4->5->6 (no fallbackToDestructiveMigration!)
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
            // Legacy message must be preserved in bot_messages
            val migratedMessages = migratedDb.botMessageDao().getAllMessagesOnce()
            assertEquals(1, migratedMessages.size)
            assertEquals("legacy_1", migratedMessages.first().messageKey)
            assertEquals("علی محمدی", migratedMessages.first().senderName)
            assertEquals(77L, migratedMessages.first().updateId)

            // Verify newly created tables work cleanly after migration
            migratedDb.leatherProductDao().upsert(
                LeatherProductEntity(
                    id = "post_mig_prod",
                    userId = "local",
                    title = "کمربند چرم طبیعی",
                    category = "BELTS",
                    leatherType = "COWHIDE",
                    priceToman = 1_250_000L,
                    stockCount = 10L,
                    sizes = "110",
                    colors = "قهوه‌ای",
                    description = "پس از مایگریشن",
                    imageUrl = null,
                    paymentUrl = null,
                    featured = false,
                    createdAt = 1000L,
                    updatedAt = 1000L
                )
            )
            assertEquals(1, migratedDb.leatherProductDao().getAllOnce().size)

            migratedDb.contentDraftDao().upsert(
                ContentDraftEntity(
                    id = "post_mig_draft",
                    title = "پیش‌نویس",
                    channel = "bale",
                    body = "متن آزمایشی",
                    status = "DRAFT",
                    updatedAt = 1000L
                )
            )
            assertEquals(1, migratedDb.contentDraftDao().getAllOnce().size)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migration2To3_preservesExistingDataAndCreatesProcessedUpdatesTable() = runBlocking {
        val dbName = "test_migration_2_3_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // Create authentic v2 database with all v2 tables + 1 product row
        val openHelper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()
            .create(
                androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(2) {
                        override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(
                            db: androidx.sqlite.db.SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int
                        ) = Unit
                    })
                    .build()
            )
        openHelper.writableDatabase.use { supportDb ->
            CharmYarDatabase.MIGRATION_1_2.migrate(supportDb)
            supportDb.execSQL(
                """
                INSERT INTO `leather_products` (
                    `id`, `userId`, `title`, `category`, `leatherType`, `priceToman`,
                    `stockCount`, `sizes`, `colors`, `description`, `imageUrl`, `paymentUrl`,
                    `featured`, `createdAt`, `updatedAt`
                ) VALUES (
                    'p_v2', 'local', 'کفش چرم تبریز', 'SHOES_MEN', 'COWHIDE', 5200000,
                    4, '41-44', 'مشکی', 'چرم طبیعی', NULL, NULL, 1, 1000, 1000
                )
                """.trimIndent()
            )
            supportDb.version = 2
        }
        openHelper.close()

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
            // Existing v2 row must remain intact
            assertEquals("کفش چرم تبریز", migratedDb.leatherProductDao().findById("p_v2")?.title)

            // New processed_updates table must work cleanly
            val rowId = migratedDb.processedUpdateDao().insertIgnore(
                ProcessedUpdateEntity(
                    updateId = 9001L,
                    callbackId = "cb_9001",
                    processedAtEpochMs = 1_750_000_000_000L
                )
            )
            assertTrue(rowId > 0L)
            assertTrue(migratedDb.processedUpdateDao().existsByUpdateId(9001L))
            assertTrue(migratedDb.processedUpdateDao().existsByCallbackId("cb_9001"))
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migration3To4_preservesExistingDataAndCreatesChatPreferencesTable() = runBlocking {
        val dbName = "test_migration_3_4_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val openHelper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()
            .create(
                androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(3) {
                        override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(
                            db: androidx.sqlite.db.SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int
                        ) = Unit
                    })
                    .build()
            )
        openHelper.writableDatabase.use { supportDb ->
            CharmYarDatabase.MIGRATION_1_2.migrate(supportDb)
            CharmYarDatabase.MIGRATION_2_3.migrate(supportDb)
            supportDb.execSQL(
                """
                INSERT INTO `processed_updates` (`updateId`, `callbackId`, `processedAtEpochMs`)
                VALUES (8888, 'cb_v3', 1750000000000)
                """.trimIndent()
            )
            supportDb.version = 3
        }
        openHelper.close()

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
            // Existing v3 row must remain intact
            assertTrue(migratedDb.processedUpdateDao().existsByUpdateId(8888L))
            assertTrue(migratedDb.processedUpdateDao().existsByCallbackId("cb_v3"))

            // New chat_preferences table must store per-chatId voiceEnabled cleanly
            assertNull(migratedDb.chatPreferenceDao().getVoiceEnabledOrNull("chat_777"))
            migratedDb.chatPreferenceDao().upsert(
                ChatPreferenceEntity(
                    chatId = "chat_777",
                    voiceEnabled = false,
                    updatedAtEpochMs = 1_750_000_000_001L
                )
            )
            assertEquals(false, migratedDb.chatPreferenceDao().getVoiceEnabledOrNull("chat_777"))
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migration4To5_preservesExistingDataAndCreatesChatOrderStatesTable() = runBlocking {
        val dbName = "test_migration_4_5_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val openHelper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()
            .create(
                androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(4) {
                        override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(
                            db: androidx.sqlite.db.SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int
                        ) = Unit
                    })
                    .build()
            )
        openHelper.writableDatabase.use { supportDb ->
            CharmYarDatabase.MIGRATION_1_2.migrate(supportDb)
            CharmYarDatabase.MIGRATION_2_3.migrate(supportDb)
            CharmYarDatabase.MIGRATION_3_4.migrate(supportDb)
            supportDb.execSQL(
                """
                INSERT INTO `chat_preferences` (`chatId`, `voiceEnabled`, `updatedAtEpochMs`)
                VALUES ('chat_v4_keep', 0, 1750000000000)
                """.trimIndent()
            )
            supportDb.version = 4
        }
        openHelper.close()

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
            // Existing v4 row must remain intact
            assertEquals(false, migratedDb.chatPreferenceDao().getVoiceEnabledOrNull("chat_v4_keep"))

            // New chat_order_states table must store and load per-chatId order state cleanly
            migratedDb.chatOrderStateDao().upsert(
                ChatOrderStateEntity(
                    chatId = "chat_v4_keep",
                    stage = ChatOrderStateEntity.STAGE_COLLECTING_SPECS,
                    selectedProductId = "prod_ox_1",
                    selectedProductTitle = "کفش آکسفورد چرم گاوی",
                    selectedColor = "عسلی",
                    selectedSize = "42",
                    city = "تهران",
                    updatedAtEpochMs = 1_750_000_000_002L
                )
            )
            val saved = migratedDb.chatOrderStateDao().getByChatId("chat_v4_keep")
            assertNotNull(saved)
            assertEquals("عسلی", saved!!.selectedColor)
            assertEquals("42", saved.selectedSize)
            assertEquals("تهران", saved.city)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migration5To6_preservesExistingDataAndCreatesCustomerNeedProfilesTable() = runBlocking {
        val dbName = "test_migration_5_6_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val openHelper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()
            .create(
                androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(5) {
                        override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(
                            db: androidx.sqlite.db.SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int
                        ) = Unit
                    })
                    .build()
            )
        openHelper.writableDatabase.use { supportDb ->
            CharmYarDatabase.MIGRATION_1_2.migrate(supportDb)
            CharmYarDatabase.MIGRATION_2_3.migrate(supportDb)
            CharmYarDatabase.MIGRATION_3_4.migrate(supportDb)
            CharmYarDatabase.MIGRATION_4_5.migrate(supportDb)
            supportDb.execSQL(
                """
                INSERT INTO `chat_order_states` (
                    `chatId`, `stage`, `selectedProductId`, `selectedProductTitle`, `selectedColor`,
                    `selectedSize`, `selectedLeatherType`, `quantity`, `budgetToman`, `city`,
                    `deliveryMethod`, `paymentGateway`, `customerName`, `customerGender`,
                    `customerStylePreference`, `customerNotes`, `lastIntent`, `lastFallbackKey`,
                    `updatedAtEpochMs`
                ) VALUES (
                    'chat_v5_keep', 'PRODUCT_SELECTED', 'bag_1', 'کیف دوشی زنانه', 'مشکی',
                    '', 'COWHIDE', 1, 3500000, 'اصفهان', '', '', 'الهام', 'زنانه',
                    'اداری', '', 'GENERAL', '', 1750000000000
                )
                """.trimIndent()
            )
            supportDb.version = 5
        }
        openHelper.close()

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
            // Existing v5 row must remain completely intact
            val existingState = migratedDb.chatOrderStateDao().getByChatId("chat_v5_keep")
            assertNotNull(existingState)
            assertEquals("کیف دوشی زنانه", existingState!!.selectedProductTitle)
            assertEquals("اصفهان", existingState.city)

            // New customer_need_profiles table must persist all fields with source & timestamp
            migratedDb.customerNeedProfileDao().upsert(
                CustomerNeedProfileEntity(
                    chatId = "chat_v5_keep",
                    recipient = "برای خودش",
                    recipientSource = CustomerNeedProfileEntity.SOURCE_CUSTOMER_TEXT,
                    recipientUpdatedAt = 1_750_000_000_100L,
                    consumerGender = "زنانه",
                    consumerGenderSource = CustomerNeedProfileEntity.SOURCE_CUSTOMER_TEXT,
                    consumerGenderUpdatedAt = 1_750_000_000_100L,
                    productType = "کیف دوشی",
                    productTypeSource = CustomerNeedProfileEntity.SOURCE_CUSTOMER_TEXT,
                    productTypeUpdatedAt = 1_750_000_000_100L,
                    usage = "اداری",
                    usageSource = CustomerNeedProfileEntity.SOURCE_CUSTOMER_BUTTON,
                    usageUpdatedAt = 1_750_000_000_200L,
                    updatedAtEpochMs = 1_750_000_000_200L
                )
            )
            val savedNeed = migratedDb.customerNeedProfileDao().getByChatId("chat_v5_keep")
            assertNotNull(savedNeed)
            assertEquals("کیف دوشی", savedNeed!!.productType)
            assertEquals("زنانه", savedNeed.consumerGender)
            assertEquals(CustomerNeedProfileEntity.SOURCE_CUSTOMER_BUTTON, savedNeed.usageSource)
            assertEquals(1_750_000_000_200L, savedNeed.usageUpdatedAt)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migration6To7_preservesExistingDataAndCreatesCustomersAndOrdersTables() = runBlocking {
        val dbName = "test_migration_6_7_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val openHelper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()
            .create(
                androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(6) {
                        override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(
                            db: androidx.sqlite.db.SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int
                        ) = Unit
                    })
                    .build()
            )
        openHelper.writableDatabase.use { supportDb ->
            CharmYarDatabase.MIGRATION_1_2.migrate(supportDb)
            CharmYarDatabase.MIGRATION_2_3.migrate(supportDb)
            CharmYarDatabase.MIGRATION_3_4.migrate(supportDb)
            CharmYarDatabase.MIGRATION_4_5.migrate(supportDb)
            CharmYarDatabase.MIGRATION_5_6.migrate(supportDb)
            supportDb.execSQL(
                """
                INSERT INTO `customer_need_profiles` (
                    `chatId`, `recipient`, `recipientSource`, `recipientUpdatedAt`,
                    `consumerGender`, `consumerGenderSource`, `consumerGenderUpdatedAt`,
                    `ageGroup`, `ageGroupSource`, `ageGroupUpdatedAt`,
                    `productType`, `productTypeSource`, `productTypeUpdatedAt`,
                    `usage`, `usageSource`, `usageUpdatedAt`,
                    `priority`, `prioritySource`, `priorityUpdatedAt`,
                    `colorAndMatching`, `colorAndMatchingSource`, `colorAndMatchingUpdatedAt`,
                    `sizeAndFootWidth`, `sizeAndFootWidthSource`, `sizeAndFootWidthUpdatedAt`,
                    `carrySize`, `carrySizeSource`, `carrySizeUpdatedAt`,
                    `budget`, `budgetSource`, `budgetUpdatedAt`,
                    `neededBy`, `neededBySource`, `neededByUpdatedAt`,
                    `questionsAskedCount`, `lastAskedStep`, `awaitingOtherStep`,
                    `browsingOnly`, `firstRecommendationSent`, `updatedAtEpochMs`
                ) VALUES (
                    'chat_v6_keep', 'برای خودش', 'CUSTOMER_TEXT', 1750000000000,
                    'مردانه', 'CUSTOMER_TEXT', 1750000000000,
                    '', '', 0,
                    'کیف اداری', 'CUSTOMER_TEXT', 1750000000000,
                    'اداری', 'CUSTOMER_BUTTON', 1750000000000,
                    'دوام', 'CUSTOMER_BUTTON', 1750000000000,
                    'عسلی', 'CUSTOMER_TEXT', 1750000000000,
                    '', '', 0,
                    'لپ‌تاپ ۱۵ اینچ', 'CUSTOMER_TEXT', 1750000000000,
                    '۶ میلیون', 'CUSTOMER_TEXT', 1750000000000,
                    '', '', 0,
                    3, 'budget', '',
                    0, 1, 1750000000000
                )
                """.trimIndent()
            )
            supportDb.version = 6
        }
        openHelper.close()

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
            // Existing v6 need profile row must remain completely intact
            val existingNeed = migratedDb.customerNeedProfileDao().getByChatId("chat_v6_keep")
            assertNotNull(existingNeed)
            assertEquals("کیف اداری", existingNeed!!.productType)

            // New customers & orders tables must work cleanly
            migratedDb.customerDao().upsert(
                CustomerEntity(
                    chatId = "chat_v6_keep",
                    customerCode = "EC-1042",
                    fullName = "علی رضایی",
                    mobileEncrypted = "enc_mobile",
                    primaryAddressEncrypted = "enc_addr"
                )
            )
            assertEquals("EC-1042", migratedDb.customerDao().getByCustomerCode("EC-1042")?.customerCode)

            migratedDb.orderDao().upsert(
                OrderEntity(
                    id = "ord_v7_1",
                    orderCode = "ORD-1042-1",
                    chatId = "chat_v6_keep",
                    customerCode = "EC-1042",
                    productTitle = "کیف اداری چرم گاوی",
                    unitPriceToman = 6_500_000L,
                    totalPriceToman = 6_500_000L,
                    status = OrderEntity.STATUS_CONFIRMED_AWAITING_PAYMENT
                )
            )
            assertEquals(1, migratedDb.orderDao().countForChat("chat_v6_keep"))
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migration7To8_preservesExistingDataAndCreatesFinancialCrmAndFollowUpTables() = runBlocking {
        val dbName = "test_migration_7_8_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val openHelper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()
            .create(
                androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(7) {
                        override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(
                            db: androidx.sqlite.db.SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int
                        ) = Unit
                    })
                    .build()
            )
        openHelper.writableDatabase.use { supportDb ->
            CharmYarDatabase.MIGRATION_1_2.migrate(supportDb)
            CharmYarDatabase.MIGRATION_2_3.migrate(supportDb)
            CharmYarDatabase.MIGRATION_3_4.migrate(supportDb)
            CharmYarDatabase.MIGRATION_4_5.migrate(supportDb)
            CharmYarDatabase.MIGRATION_5_6.migrate(supportDb)
            CharmYarDatabase.MIGRATION_6_7.migrate(supportDb)
            supportDb.execSQL(
                """
                INSERT INTO `customers` (
                    `chatId`, `customerCode`, `fullName`, `baleUsername`, `mobileEncrypted`,
                    `landlineEncrypted`, `primaryAddressEncrypted`, `savedAddressesEncrypted`,
                    `birthDateJalali`, `leatherPreference`, `createdAtEpochMs`, `updatedAtEpochMs`
                ) VALUES (
                    'chat_v7_keep', 'EC-2088', 'رضا کریمی', 'reza_k', 'enc_0912',
                    '', 'enc_addr', '',
                    '1370/02/15', 'چرم گاوی عسلی', 1750000000000, 1750000000000
                )
                """.trimIndent()
            )
            supportDb.version = 7
        }
        openHelper.close()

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
            // Existing v7 customer row must remain intact
            val existingCustomer = migratedDb.customerDao().getByChatId("chat_v7_keep")
            assertNotNull(existingCustomer)
            assertEquals("EC-2088", existingCustomer!!.customerCode)

            // New Stage 8 tables: financial_events, crm_customer_meta, follow_up_schedules
            migratedDb.financialEventDao().upsert(
                FinancialEventEntity(
                    id = "fe_v8_1",
                    timestampEpochMs = 1_750_000_100_000L,
                    chatId = "chat_v7_keep",
                    customerCode = "EC-2088",
                    customerName = "رضا",
                    productTitle = "کفش چرم گاوی",
                    amountToman = 5_400_000L,
                    gatewayType = "زرین‌پال",
                    trackingCode = "TRK-2088",
                    eventType = FinancialEventEntity.EVENT_PAYMENT_REQUESTED,
                    financeStatus = FinancialEventEntity.STATUS_AWAITING_PAYMENT
                )
            )
            assertEquals("EC-2088", migratedDb.financialEventDao().getLatestForChat("chat_v7_keep")?.customerCode)

            migratedDb.crmCustomerMetaDao().upsert(
                CrmCustomerMetaEntity(
                    chatId = "chat_v7_keep",
                    funnelStage = CrmCustomerMetaEntity.STAGE_AWAITING_PAYMENT,
                    hotnessScore = 88,
                    viewedProductsJson = "[\"کفش چرم گاوی\"]",
                    managerNotes = "مشتری وفادار",
                    birthdayOptIn = true
                )
            )
            assertEquals(88, migratedDb.crmCustomerMetaDao().getByChatId("chat_v7_keep")?.hotnessScore)

            migratedDb.followUpScheduleDao().upsert(
                FollowUpScheduleEntity(
                    chatId = "chat_v7_keep",
                    customerCode = "EC-2088",
                    customerName = "رضا",
                    productContext = "کفش چرم گاوی",
                    stepIndex = 0,
                    sentCount = 0,
                    nextDueEpochMs = 1_750_000_300_000L,
                    status = FollowUpScheduleEntity.STATUS_ACTIVE
                )
            )
            assertEquals(
                FollowUpScheduleEntity.STATUS_ACTIVE,
                migratedDb.followUpScheduleDao().getByChatId("chat_v7_keep")?.status
            )
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun processedUpdateDao_deduplicatesAndPrunesAfter7Days() = runBlocking {
        val dao = db.processedUpdateDao()
        val now = 1_750_000_000_000L
        val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L

        val oldInsert = dao.insertIgnore(
            ProcessedUpdateEntity(
                updateId = 101L,
                callbackId = "cb_old",
                processedAtEpochMs = now - sevenDaysMs - 1_000L
            )
        )
        val freshInsert = dao.insertIgnore(
            ProcessedUpdateEntity(
                updateId = 102L,
                callbackId = "cb_fresh",
                processedAtEpochMs = now - 60_000L
            )
        )
        val duplicateInsert = dao.insertIgnore(
            ProcessedUpdateEntity(
                updateId = 102L,
                callbackId = "cb_fresh_dup",
                processedAtEpochMs = now
            )
        )

        assertTrue(oldInsert > 0L)
        assertTrue(freshInsert > 0L)
        assertEquals(-1L, duplicateInsert)
        assertTrue(dao.existsByUpdateId(102L))
        assertTrue(dao.existsByCallbackId("cb_fresh"))
        assertFalse(dao.existsByCallbackId("cb_nonexistent"))

        val pruned = dao.pruneOlderThan(now - sevenDaysMs)
        assertEquals(1, pruned)
        assertFalse(dao.existsByUpdateId(101L))
        assertTrue(dao.existsByUpdateId(102L))
        assertEquals(1, dao.count())
    }

    @Test
    fun backupManager_exportsWithoutSecrets_andRestoresAllTables() = runBlocking {
        val secretStore = SecretStore(context)
        val fakeBotToken = "9988776655:SECRET_BALE_TOKEN_DO_NOT_EXPORT"
        val fakeProviderToken = "PROVIDER_SECRET_99999"
        val fakeGeminiKey = "AIzaSyFAKE_SECRET_KEY_1234567890"
        secretStore.save(
            SecretCredentials(
                botToken = fakeBotToken,
                paymentProviderToken = fakeProviderToken,
                geminiApiKey = fakeGeminiKey
            )
        )
        val prefsRepo = BotPreferencesRepository(context, secretStore)
        val backupManager = BackupManager(db, prefsRepo)

        val now = 1_750_000_500_000L
        db.leatherProductDao().upsert(
            LeatherProductEntity(
                id = "bk_prod_1",
                userId = "local",
                title = "کیف پول کتی چرم طبیعی",
                category = "WALLETS",
                leatherType = "GOATSKIN",
                priceToman = 1_900_000L,
                stockCount = 8L,
                sizes = "19x9",
                colors = "مشکی",
                description = "چرم بزی اصل",
                imageUrl = null,
                paymentUrl = null,
                featured = true,
                createdAt = now,
                updatedAt = now
            )
        )
        db.messageTemplateDao().upsert(
            MessageTemplateEntity(
                id = "bk_tpl_1",
                title = "خوش‌آمدگویی",
                category = "فروش",
                body = "به فروشگاه چرم‌یار خوش آمدید.",
                updatedAt = now
            )
        )
        db.aiKnowledgeDao().upsert(
            AiKnowledgeEntity(
                id = "bk_kn_1",
                title = "ارسال فوری",
                category = "ارسال",
                content = "ارسال تهران همان روز با پیک",
                enabled = true,
                updatedAt = now
            )
        )

        val exportedJson = backupManager.exportToJson()

        // Secrets MUST NEVER appear in backup JSON
        assertFalse(exportedJson.contains(fakeBotToken))
        assertFalse(exportedJson.contains(fakeProviderToken))
        assertFalse(exportedJson.contains(fakeGeminiKey))
        assertTrue(exportedJson.contains("کیف پول کتی چرم طبیعی"))
        assertTrue(exportedJson.contains("bk_tpl_1"))

        // Clear tables and restore from JSON
        db.leatherProductDao().clearAll()
        db.messageTemplateDao().clearAll()
        db.aiKnowledgeDao().clearAll()
        assertEquals(0, db.leatherProductDao().getAllOnce().size)

        val restoreResult = backupManager.restoreFromJson(exportedJson)
        assertTrue(restoreResult.isSuccess)
        assertEquals(3, restoreResult.getOrNull()?.restoredRecords)
        assertEquals(1, db.leatherProductDao().getAllOnce().size)
        assertEquals("کیف پول کتی چرم طبیعی", db.leatherProductDao().findById("bk_prod_1")?.title)
        assertEquals(1, db.messageTemplateDao().getAllOnce().size)
        assertEquals(1, db.aiKnowledgeDao().getAllOnce().size)

        secretStore.clearAll()
    }

    @Test
    fun migration8To9_seedsNineFolders_andMigratesLegacyAiKnowledgeLosslessly() = runBlocking {
        val dbName = "test_mig_v8_to_v9.db"
        context.deleteDatabase(dbName)

        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            sqlite.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `ai_knowledge` (
                    `id` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `category` TEXT NOT NULL,
                    `content` TEXT NOT NULL,
                    `enabled` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            sqlite.execSQL(
                """
                INSERT INTO `ai_knowledge` (`id`, `title`, `category`, `content`, `enabled`, `updatedAt`)
                VALUES ('legacy_k1', 'ارسال تیپاکس', 'ارسال', 'ارسال به کل ایران در ۲ روز کاری', 1, 1750000000000)
                """.trimIndent()
            )
            // Create minimal schema for all v8 tables via Room helper or run MIGRATION_8_9 directly on SupportSQLiteDatabase
            sqlite.version = 8
        } finally {
            sqlite.close()
        }

        // Verify MIGRATION_8_9 executes cleanly on a real SQLite v8 database containing ai_knowledge
        val helperFactory = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()
        val openHelper = helperFactory.create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(9) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {}
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        if (oldVersion == 8 && newVersion == 9) {
                            CharmYarDatabase.MIGRATION_8_9.migrate(db)
                        }
                    }
                })
                .build()
        )
        try {
            val migrated = openHelper.writableDatabase
            migrated.query("SELECT COUNT(*) FROM knowledge_folders").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(9, c.getInt(0))
            }
            migrated.query("SELECT folderId, title, version FROM knowledge_items WHERE id = 'legacy_k1'").use { c ->
                assertTrue("Legacy ai_knowledge item must be migrated into knowledge_items", c.moveToFirst())
                assertEquals("folder_shipping", c.getString(0))
                assertEquals("ارسال تیپاکس", c.getString(1))
                assertEquals(1, c.getInt(2))
            }
            // Lossless guarantee: original ai_knowledge table row must still be preserved!
            migrated.query("SELECT COUNT(*) FROM ai_knowledge WHERE id = 'legacy_k1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1, c.getInt(0))
            }
        } finally {
            openHelper.close()
            context.deleteDatabase(dbName)
        }
    }
}
