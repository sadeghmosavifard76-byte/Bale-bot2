package com.example.data.local.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.database.dao.AiKnowledgeDao
import com.example.data.local.database.dao.AutoReplyRuleDao
import com.example.data.local.database.dao.BotMessageDao
import com.example.data.local.database.dao.BroadcastLogDao
import com.example.data.local.database.dao.ChatOrderStateDao
import com.example.data.local.database.dao.ChatPreferenceDao
import com.example.data.local.database.dao.ContentDraftDao
import com.example.data.local.database.dao.CrmCustomerMetaDao
import com.example.data.local.database.dao.CustomerDao
import com.example.data.local.database.dao.CustomerNeedProfileDao
import com.example.data.local.database.dao.FinancialEventDao
import com.example.data.local.database.dao.FollowUpScheduleDao
import com.example.data.local.database.dao.KnowledgeFolderDao
import com.example.data.local.database.dao.KnowledgeItemDao
import com.example.data.local.database.dao.LeatherProductDao
import com.example.data.local.database.dao.MessageTemplateDao
import com.example.data.local.database.dao.OrderDao
import com.example.data.local.database.dao.PaymentLinkDao
import com.example.data.local.database.dao.ProcessedUpdateDao
import com.example.data.local.database.dao.SavedChatDao
import com.example.data.local.database.dao.SyncConflictDao
import com.example.data.local.database.dao.SyncIdMapDao
import com.example.data.local.database.dao.SyncOutboxDao
import com.example.data.local.database.dao.SyncStateDao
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
import com.example.data.local.database.entities.KnowledgeFolderEntity
import com.example.data.local.database.entities.KnowledgeItemEntity
import com.example.data.local.database.entities.LeatherProductEntity
import com.example.data.local.database.entities.MessageTemplateEntity
import com.example.data.local.database.entities.OrderEntity
import com.example.data.local.database.entities.PaymentLinkEntity
import com.example.data.local.database.entities.ProcessedUpdateEntity
import com.example.data.local.database.entities.SavedChatEntity
import com.example.data.local.database.entities.SyncConflictEntity
import com.example.data.local.database.entities.SyncIdMapEntity
import com.example.data.local.database.entities.SyncOutboxEntity
import com.example.data.local.database.entities.SyncStateEntity
import com.example.data.remote.BaleFileReference

@Database(
    entities = [
        BotMessageEntity::class,
        SavedChatEntity::class,
        AutoReplyRuleEntity::class,
        LeatherProductEntity::class,
        PaymentLinkEntity::class,
        BroadcastLogEntity::class,
        MessageTemplateEntity::class,
        AiKnowledgeEntity::class,
        ContentDraftEntity::class,
        ProcessedUpdateEntity::class,
        ChatPreferenceEntity::class,
        ChatOrderStateEntity::class,
        CustomerNeedProfileEntity::class,
        CustomerEntity::class,
        OrderEntity::class,
        FinancialEventEntity::class,
        CrmCustomerMetaEntity::class,
        FollowUpScheduleEntity::class,
        KnowledgeFolderEntity::class,
        KnowledgeItemEntity::class,
        SyncOutboxEntity::class,
        SyncStateEntity::class,
        SyncConflictEntity::class,
        SyncIdMapEntity::class
    ],
    version = 11,
    exportSchema = true
)
abstract class CharmYarDatabase : RoomDatabase() {
    abstract fun botMessageDao(): BotMessageDao
    abstract fun savedChatDao(): SavedChatDao
    abstract fun autoReplyRuleDao(): AutoReplyRuleDao
    abstract fun leatherProductDao(): LeatherProductDao
    abstract fun paymentLinkDao(): PaymentLinkDao
    abstract fun broadcastLogDao(): BroadcastLogDao
    abstract fun messageTemplateDao(): MessageTemplateDao
    abstract fun aiKnowledgeDao(): AiKnowledgeDao
    abstract fun contentDraftDao(): ContentDraftDao
    abstract fun processedUpdateDao(): ProcessedUpdateDao
    abstract fun chatPreferenceDao(): ChatPreferenceDao
    abstract fun chatOrderStateDao(): ChatOrderStateDao
    abstract fun customerNeedProfileDao(): CustomerNeedProfileDao
    abstract fun customerDao(): CustomerDao
    abstract fun orderDao(): OrderDao
    abstract fun financialEventDao(): FinancialEventDao
    abstract fun crmCustomerMetaDao(): CrmCustomerMetaDao
    abstract fun followUpScheduleDao(): FollowUpScheduleDao
    abstract fun knowledgeFolderDao(): KnowledgeFolderDao
    abstract fun knowledgeItemDao(): KnowledgeItemDao
    abstract fun syncOutboxDao(): SyncOutboxDao
    abstract fun syncStateDao(): SyncStateDao
    abstract fun syncConflictDao(): SyncConflictDao
    abstract fun syncIdMapDao(): SyncIdMapDao

    companion object {
        const val DB_NAME = "charmyar_crm_room.db"

        /**
         * Explicit lossless migration from v1 (single crm_messages table) to v2 (9 full offline-first tables).
         * Never uses fallbackToDestructiveMigration.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. bot_messages + migrate any v1 crm_messages rows
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `bot_messages` (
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
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bot_messages_chatId` ON `bot_messages` (`chatId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bot_messages_dateEpochSeconds` ON `bot_messages` (`dateEpochSeconds`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bot_messages_updateId` ON `bot_messages` (`updateId`)")

                val cursor = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='crm_messages'")
                val hasLegacyTable = cursor.use { it.moveToFirst() }
                if (hasLegacyTable) {
                    db.execSQL(
                        """
                        INSERT OR REPLACE INTO `bot_messages` (
                            `messageKey`, `updateId`, `messageId`, `chatId`, `senderName`, `senderUsername`,
                            `text`, `photoFileId`, `photoDownloadUrl`, `voiceFileId`, `voiceDownloadUrl`,
                            `voiceDurationSec`, `dateEpochSeconds`, `matchedRuleTitle`, `autoReplied`,
                            `fromSeller`, `replySource`
                        )
                        SELECT
                            `messageKey`, `updateId`, `messageId`, `chatId`, `senderName`, `senderUsername`,
                            `text`, `photoFileId`, `photoDownloadUrl`, `voiceFileId`, `voiceDownloadUrl`,
                            `voiceDurationSec`, `dateEpochSeconds`, `matchedRuleTitle`, `autoReplied`,
                            `fromSeller`, `replySource`
                        FROM `crm_messages`
                        """.trimIndent()
                    )
                    db.execSQL("DROP TABLE IF EXISTS `crm_messages`")
                }

                // 2. saved_chats
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_chats` (
                        `id` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `chatId` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `username` TEXT NOT NULL,
                        `segment` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_chats_chatId` ON `saved_chats` (`chatId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_chats_segment` ON `saved_chats` (`segment`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_chats_updatedAt` ON `saved_chats` (`updatedAt`)")

                // 3. auto_reply_rules
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `auto_reply_rules` (
                        `id` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `keywords` TEXT NOT NULL,
                        `matchType` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `replyText` TEXT NOT NULL,
                        `paymentLink` TEXT,
                        `photoUrl` TEXT,
                        `active` INTEGER NOT NULL,
                        `triggerCount` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_auto_reply_rules_category` ON `auto_reply_rules` (`category`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_auto_reply_rules_active` ON `auto_reply_rules` (`active`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_auto_reply_rules_updatedAt` ON `auto_reply_rules` (`updatedAt`)")

                // 4. leather_products
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `leather_products` (
                        `id` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `leatherType` TEXT NOT NULL,
                        `priceToman` INTEGER NOT NULL,
                        `stockCount` INTEGER NOT NULL,
                        `sizes` TEXT NOT NULL,
                        `colors` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `imageUrl` TEXT,
                        `paymentUrl` TEXT,
                        `featured` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_leather_products_category` ON `leather_products` (`category`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_leather_products_leatherType` ON `leather_products` (`leatherType`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_leather_products_updatedAt` ON `leather_products` (`updatedAt`)")

                // 5. payment_links
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `payment_links` (
                        `id` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `customerName` TEXT NOT NULL,
                        `customerChatId` TEXT NOT NULL,
                        `productName` TEXT NOT NULL,
                        `amountToman` INTEGER NOT NULL,
                        `gatewayType` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `trackingCode` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_payment_links_status` ON `payment_links` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_payment_links_gatewayType` ON `payment_links` (`gatewayType`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_payment_links_customerChatId` ON `payment_links` (`customerChatId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_payment_links_updatedAt` ON `payment_links` (`updatedAt`)")

                // 6. broadcast_logs
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `broadcast_logs` (
                        `id` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `messageText` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `hasPhoto` INTEGER NOT NULL,
                        `photoLabel` TEXT NOT NULL,
                        `paymentUrl` TEXT NOT NULL,
                        `recipientCount` INTEGER NOT NULL,
                        `deliveredCount` INTEGER NOT NULL,
                        `failedCount` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_broadcast_logs_status` ON `broadcast_logs` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_broadcast_logs_createdAt` ON `broadcast_logs` (`createdAt`)")

                // 7. message_templates
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `message_templates` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_message_templates_category` ON `message_templates` (`category`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_message_templates_updatedAt` ON `message_templates` (`updatedAt`)")

                // 8. ai_knowledge
                db.execSQL(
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
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_knowledge_category` ON `ai_knowledge` (`category`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_knowledge_enabled` ON `ai_knowledge` (`enabled`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_knowledge_updatedAt` ON `ai_knowledge` (`updatedAt`)")

                // 9. content_drafts
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `content_drafts` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `channel` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_content_drafts_status` ON `content_drafts` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_content_drafts_updatedAt` ON `content_drafts` (`updatedAt`)")
            }
        }

        /**
         * Explicit lossless migration from v2 to v3 adding persistent `processed_updates` table
         * for deduplicating Bale updateIds and callbackIds across restarts (7-day retention).
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `processed_updates` (
                        `updateId` INTEGER NOT NULL,
                        `callbackId` TEXT,
                        `processedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`updateId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_processed_updates_callbackId` ON `processed_updates` (`callbackId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_processed_updates_processedAtEpochMs` ON `processed_updates` (`processedAtEpochMs`)")
            }
        }

        /**
         * Explicit lossless migration from v3 to v4 adding `chat_preferences` table
         * to persist per-chatId `voiceEnabled` preference (default true).
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `chat_preferences` (
                        `chatId` TEXT NOT NULL,
                        `voiceEnabled` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`chatId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_preferences_updatedAtEpochMs` ON `chat_preferences` (`updatedAtEpochMs`)")
            }
        }

        /**
         * Explicit lossless migration from v4 to v5 adding `chat_order_states` table
         * to persist per-chatId conversation state, order selections, customer profile, and fallback history.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `chat_order_states` (
                        `chatId` TEXT NOT NULL,
                        `stage` TEXT NOT NULL,
                        `selectedProductId` TEXT NOT NULL,
                        `selectedProductTitle` TEXT NOT NULL,
                        `selectedColor` TEXT NOT NULL,
                        `selectedSize` TEXT NOT NULL,
                        `selectedLeatherType` TEXT NOT NULL,
                        `quantity` INTEGER NOT NULL,
                        `budgetToman` INTEGER NOT NULL,
                        `city` TEXT NOT NULL,
                        `deliveryMethod` TEXT NOT NULL,
                        `paymentGateway` TEXT NOT NULL,
                        `customerName` TEXT NOT NULL,
                        `customerGender` TEXT NOT NULL,
                        `customerStylePreference` TEXT NOT NULL,
                        `customerNotes` TEXT NOT NULL,
                        `lastIntent` TEXT NOT NULL,
                        `lastFallbackKey` TEXT NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`chatId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_order_states_updatedAtEpochMs` ON `chat_order_states` (`updatedAtEpochMs`)")
            }
        }

        /**
         * Explicit lossless migration from v5 to v6 adding `customer_need_profiles` table
         * to store per-customer needs discovery fields with provenance (source + timestamp).
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `customer_need_profiles` (
                        `chatId` TEXT NOT NULL,
                        `recipient` TEXT NOT NULL,
                        `recipientSource` TEXT NOT NULL,
                        `recipientUpdatedAt` INTEGER NOT NULL,
                        `consumerGender` TEXT NOT NULL,
                        `consumerGenderSource` TEXT NOT NULL,
                        `consumerGenderUpdatedAt` INTEGER NOT NULL,
                        `ageGroup` TEXT NOT NULL,
                        `ageGroupSource` TEXT NOT NULL,
                        `ageGroupUpdatedAt` INTEGER NOT NULL,
                        `productType` TEXT NOT NULL,
                        `productTypeSource` TEXT NOT NULL,
                        `productTypeUpdatedAt` INTEGER NOT NULL,
                        `usage` TEXT NOT NULL,
                        `usageSource` TEXT NOT NULL,
                        `usageUpdatedAt` INTEGER NOT NULL,
                        `priority` TEXT NOT NULL,
                        `prioritySource` TEXT NOT NULL,
                        `priorityUpdatedAt` INTEGER NOT NULL,
                        `colorAndMatching` TEXT NOT NULL,
                        `colorAndMatchingSource` TEXT NOT NULL,
                        `colorAndMatchingUpdatedAt` INTEGER NOT NULL,
                        `sizeAndFootWidth` TEXT NOT NULL,
                        `sizeAndFootWidthSource` TEXT NOT NULL,
                        `sizeAndFootWidthUpdatedAt` INTEGER NOT NULL,
                        `carrySize` TEXT NOT NULL,
                        `carrySizeSource` TEXT NOT NULL,
                        `carrySizeUpdatedAt` INTEGER NOT NULL,
                        `budget` TEXT NOT NULL,
                        `budgetSource` TEXT NOT NULL,
                        `budgetUpdatedAt` INTEGER NOT NULL,
                        `neededBy` TEXT NOT NULL,
                        `neededBySource` TEXT NOT NULL,
                        `neededByUpdatedAt` INTEGER NOT NULL,
                        `questionsAskedCount` INTEGER NOT NULL,
                        `lastAskedStep` TEXT NOT NULL,
                        `awaitingOtherStep` TEXT NOT NULL,
                        `browsingOnly` INTEGER NOT NULL,
                        `firstRecommendationSent` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`chatId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customer_need_profiles_updatedAtEpochMs` ON `customer_need_profiles` (`updatedAtEpochMs`)")
            }
        }

        /**
         * Explicit lossless migration from v6 to v7 adding `customers` and `orders` tables (Stage 7)
         * with AES-256-GCM encrypted PII columns and unique readable Customer Codes (`EC-XXXX`).
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `customers` (
                        `chatId` TEXT NOT NULL,
                        `customerCode` TEXT NOT NULL,
                        `fullName` TEXT NOT NULL DEFAULT '',
                        `baleUsername` TEXT NOT NULL DEFAULT '',
                        `mobileEncrypted` TEXT NOT NULL DEFAULT '',
                        `landlineEncrypted` TEXT NOT NULL DEFAULT '',
                        `primaryAddressEncrypted` TEXT NOT NULL DEFAULT '',
                        `savedAddressesEncrypted` TEXT NOT NULL DEFAULT '',
                        `birthDateJalali` TEXT NOT NULL DEFAULT '',
                        `leatherPreference` TEXT NOT NULL DEFAULT '',
                        `createdAtEpochMs` INTEGER NOT NULL DEFAULT 0,
                        `updatedAtEpochMs` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`chatId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_customers_customerCode` ON `customers` (`customerCode`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customers_updatedAtEpochMs` ON `customers` (`updatedAtEpochMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `orders` (
                        `id` TEXT NOT NULL,
                        `orderCode` TEXT NOT NULL,
                        `chatId` TEXT NOT NULL,
                        `customerCode` TEXT NOT NULL,
                        `customerName` TEXT NOT NULL DEFAULT '',
                        `mobileEncrypted` TEXT NOT NULL DEFAULT '',
                        `landlineEncrypted` TEXT NOT NULL DEFAULT '',
                        `shippingAddressEncrypted` TEXT NOT NULL DEFAULT '',
                        `productId` TEXT NOT NULL DEFAULT '',
                        `productTitle` TEXT NOT NULL DEFAULT '',
                        `selectedColor` TEXT NOT NULL DEFAULT '',
                        `selectedSize` TEXT NOT NULL DEFAULT '',
                        `quantity` INTEGER NOT NULL DEFAULT 1,
                        `unitPriceToman` INTEGER NOT NULL DEFAULT 0,
                        `totalPriceToman` INTEGER NOT NULL DEFAULT 0,
                        `paymentGateway` TEXT NOT NULL DEFAULT '',
                        `trackingCode` TEXT NOT NULL DEFAULT '',
                        `status` TEXT NOT NULL DEFAULT 'DRAFT_INTAKE',
                        `deliveryNote` TEXT NOT NULL DEFAULT '',
                        `createdAtEpochMs` INTEGER NOT NULL DEFAULT 0,
                        `updatedAtEpochMs` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_orders_chatId` ON `orders` (`chatId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_orders_customerCode` ON `orders` (`customerCode`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_orders_status` ON `orders` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_orders_updatedAtEpochMs` ON `orders` (`updatedAtEpochMs`)")
            }
        }

        /**
         * Explicit lossless migration from v7 to v8 adding Stage 8 tables:
         * `financial_events`, `crm_customer_meta`, and `follow_up_schedules`.
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `financial_events` (
                        `id` TEXT NOT NULL,
                        `timestampEpochMs` INTEGER NOT NULL,
                        `chatId` TEXT NOT NULL,
                        `customerCode` TEXT NOT NULL DEFAULT '',
                        `customerName` TEXT NOT NULL DEFAULT '',
                        `orderCode` TEXT NOT NULL DEFAULT '',
                        `productTitle` TEXT NOT NULL DEFAULT '',
                        `amountToman` INTEGER NOT NULL DEFAULT 0,
                        `gatewayType` TEXT NOT NULL DEFAULT '',
                        `trackingCode` TEXT NOT NULL DEFAULT '',
                        `eventType` TEXT NOT NULL DEFAULT 'PAYMENT_REQUESTED',
                        `financeStatus` TEXT NOT NULL DEFAULT 'AWAITING_PAYMENT',
                        `receiptPhotoUrl` TEXT,
                        `receiptFileId` TEXT,
                        `receiptApproved` INTEGER NOT NULL DEFAULT 0,
                        `note` TEXT NOT NULL DEFAULT '',
                        `updatedAtEpochMs` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_financial_events_chatId` ON `financial_events` (`chatId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_financial_events_customerCode` ON `financial_events` (`customerCode`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_financial_events_financeStatus` ON `financial_events` (`financeStatus`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_financial_events_eventType` ON `financial_events` (`eventType`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_financial_events_timestampEpochMs` ON `financial_events` (`timestampEpochMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `crm_customer_meta` (
                        `chatId` TEXT NOT NULL,
                        `funnelStage` TEXT NOT NULL DEFAULT 'NEW_LEAD',
                        `hotnessScore` INTEGER NOT NULL DEFAULT 10,
                        `viewedProductsJson` TEXT NOT NULL DEFAULT '[]',
                        `managerNotes` TEXT NOT NULL DEFAULT '',
                        `birthdayOptIn` INTEGER NOT NULL DEFAULT 0,
                        `lastBirthdayWishJalaliYear` INTEGER NOT NULL DEFAULT 0,
                        `updatedAtEpochMs` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`chatId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_crm_customer_meta_funnelStage` ON `crm_customer_meta` (`funnelStage`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_crm_customer_meta_hotnessScore` ON `crm_customer_meta` (`hotnessScore`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_crm_customer_meta_updatedAtEpochMs` ON `crm_customer_meta` (`updatedAtEpochMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `follow_up_schedules` (
                        `chatId` TEXT NOT NULL,
                        `customerCode` TEXT NOT NULL DEFAULT '',
                        `customerName` TEXT NOT NULL DEFAULT '',
                        `status` TEXT NOT NULL DEFAULT 'ACTIVE',
                        `stepIndex` INTEGER NOT NULL DEFAULT 0,
                        `sentCount` INTEGER NOT NULL DEFAULT 0,
                        `lastBotReplyEpochMs` INTEGER NOT NULL DEFAULT 0,
                        `nextDueEpochMs` INTEGER NOT NULL DEFAULT 0,
                        `lastSentText` TEXT NOT NULL DEFAULT '',
                        `previousMessagesJson` TEXT NOT NULL DEFAULT '[]',
                        `productContext` TEXT NOT NULL DEFAULT '',
                        `updatedAtEpochMs` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`chatId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_up_schedules_status` ON `follow_up_schedules` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_up_schedules_nextDueEpochMs` ON `follow_up_schedules` (`nextDueEpochMs`)")
            }
        }

        /**
         * Stage 9 lossless migration from v8 to v9:
         * - Creates `knowledge_folders` and `knowledge_items` tables
         * - Seeds the 9 built-in Persian folders
         * - Migrates any existing `ai_knowledge` rows into `knowledge_items` without deleting `ai_knowledge`
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `knowledge_folders` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `slug` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `isSystem` INTEGER NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_knowledge_folders_slug` ON `knowledge_folders` (`slug`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `knowledge_items` (
                        `id` TEXT NOT NULL,
                        `folderId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `keywords` TEXT NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `version` INTEGER NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_knowledge_items_folderId` ON `knowledge_items` (`folderId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_knowledge_items_enabled` ON `knowledge_items` (`enabled`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_knowledge_items_updatedAtEpochMs` ON `knowledge_items` (`updatedAtEpochMs`)")

                val nowMs = System.currentTimeMillis()
                KnowledgeFolderEntity.defaultFolders(nowMs).forEach { folder ->
                    db.execSQL(
                        "INSERT OR IGNORE INTO `knowledge_folders` (`id`, `name`, `slug`, `description`, `isSystem`, `sortOrder`, `createdAtEpochMs`) VALUES (?, ?, ?, ?, ?, ?, ?)",
                        arrayOf<Any>(folder.id, folder.name, folder.slug, folder.description, if (folder.isSystem) 1 else 0, folder.sortOrder, folder.createdAtEpochMs)
                    )
                }

                // Preserve existing ai_knowledge rows by migrating them into knowledge_items
                val hasLegacy = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='ai_knowledge'").use { it.moveToFirst() }
                if (hasLegacy) {
                    db.query("SELECT id, title, content, category, enabled, updatedAt FROM ai_knowledge").use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0).orEmpty()
                            val title = cursor.getString(1).orEmpty()
                            val content = cursor.getString(2).orEmpty()
                            val category = cursor.getString(3).orEmpty()
                            val enabled = cursor.getInt(4)
                            val updatedAt = cursor.getLong(5).takeIf { it > 0L } ?: nowMs
                            if (id.isNotBlank() && content.isNotBlank()) {
                                val folderId = KnowledgeFolderEntity.mapCategoryToDefaultFolderId("$category $title $content")
                                db.execSQL(
                                    "INSERT OR IGNORE INTO `knowledge_items` (`id`, `folderId`, `title`, `content`, `keywords`, `sourceType`, `version`, `enabled`, `createdAtEpochMs`, `updatedAtEpochMs`) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                                    arrayOf<Any>(id, folderId, title, content, category, KnowledgeItemEntity.SOURCE_MIGRATED, 1, enabled, updatedAt, updatedAt)
                                )
                            }
                        }
                    }
                }
            }
        }

        /**
         * Lossless security migration from v9 to v10:
         * - Scans `bot_messages` (`photoDownloadUrl`, `voiceDownloadUrl`) and strips any full Bale URL
         *   containing `/bot<token>/` down to ONLY its token-free relative `file_path`.
         * - Defensively cleans `financial_events.receiptPhotoUrl`, `leather_products.imageUrl`, and
         *   `auto_reply_rules.photoUrl` with the exact same lossless logic.
         * - Preserves all rows, all non-Bale URLs, local `file://`/`content://` URIs, and all metadata.
         */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                sanitizeBotMessagesTable(db)
                sanitizeSingleMediaColumn(db, table = "financial_events", idColumn = "id", urlColumn = "receiptPhotoUrl")
                sanitizeSingleMediaColumn(db, table = "leather_products", idColumn = "id", urlColumn = "imageUrl")
                sanitizeSingleMediaColumn(db, table = "auto_reply_rules", idColumn = "id", urlColumn = "photoUrl")
            }

            private fun tableExists(db: SupportSQLiteDatabase, tableName: String): Boolean {
                return db.query(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
                    arrayOf(tableName)
                ).use { it.moveToFirst() }
            }

            private fun sanitizeBotMessagesTable(db: SupportSQLiteDatabase) {
                if (!tableExists(db, "bot_messages")) return
                val updates = mutableListOf<Triple<String, String?, String?>>()
                db.query(
                    "SELECT `messageKey`, `photoDownloadUrl`, `voiceDownloadUrl` FROM `bot_messages` " +
                        "WHERE `photoDownloadUrl` IS NOT NULL OR `voiceDownloadUrl` IS NOT NULL"
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val key = cursor.getString(0) ?: continue
                        val rawPhoto = if (cursor.isNull(1)) null else cursor.getString(1)
                        val rawVoice = if (cursor.isNull(2)) null else cursor.getString(2)
                        val cleanPhoto = BaleFileReference.stripTokenToFilePath(rawPhoto)
                        val cleanVoice = BaleFileReference.stripTokenToFilePath(rawVoice)
                        if (cleanPhoto != rawPhoto || cleanVoice != rawVoice) {
                            updates.add(Triple(key, cleanPhoto, cleanVoice))
                        }
                    }
                }
                for ((key, cleanPhoto, cleanVoice) in updates) {
                    db.execSQL(
                        "UPDATE `bot_messages` SET `photoDownloadUrl` = ?, `voiceDownloadUrl` = ? WHERE `messageKey` = ?",
                        arrayOf<Any?>(cleanPhoto, cleanVoice, key)
                    )
                }
            }

            private fun sanitizeSingleMediaColumn(
                db: SupportSQLiteDatabase,
                table: String,
                idColumn: String,
                urlColumn: String
            ) {
                if (!tableExists(db, table)) return
                val updates = mutableListOf<Pair<String, String?>>()
                db.query(
                    "SELECT `$idColumn`, `$urlColumn` FROM `$table` WHERE `$urlColumn` IS NOT NULL"
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0) ?: continue
                        val rawUrl = if (cursor.isNull(1)) null else cursor.getString(1)
                        val cleanUrl = BaleFileReference.stripTokenToFilePath(rawUrl)
                        if (cleanUrl != rawUrl) {
                            updates.add(id to cleanUrl)
                        }
                    }
                }
                for ((id, cleanUrl) in updates) {
                    db.execSQL(
                        "UPDATE `$table` SET `$urlColumn` = ? WHERE `$idColumn` = ?",
                        arrayOf<Any?>(cleanUrl, id)
                    )
                }
            }
        }

        /**
         * Lossless two-way sync migration from v10 to v11:
         * - Creates `sync_outbox`, `sync_state`, `sync_conflicts`, and `sync_id_map`.
         * - Pre-assigns canonical UUIDs in `sync_id_map` for every existing local record
         *   so legacy IDs map consistently to stable server UUIDs without altering local keys.
         */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_outbox` (
                        `opId` TEXT NOT NULL,
                        `collection` TEXT NOT NULL,
                        `recordUuid` TEXT NOT NULL,
                        `localId` TEXT NOT NULL,
                        `op` TEXT NOT NULL,
                        `baseUpdatedAt` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `localMediaPath` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `attempts` INTEGER NOT NULL,
                        `lastErrorFa` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`opId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_outbox_collection` ON `sync_outbox` (`collection`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_outbox_status` ON `sync_outbox` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_outbox_collection_localId` ON `sync_outbox` (`collection`, `localId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_outbox_createdAtEpochMs` ON `sync_outbox` (`createdAtEpochMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_state` (
                        `id` TEXT NOT NULL,
                        `cursor` TEXT NOT NULL,
                        `lastSyncEpochMs` INTEGER NOT NULL,
                        `lastHealthCheckEpochMs` INTEGER NOT NULL,
                        `serverVersion` TEXT NOT NULL,
                        `healthFeaturesCsv` TEXT NOT NULL,
                        `botRunning` INTEGER,
                        `lastSyncErrorFa` TEXT NOT NULL,
                        `serverReachable` INTEGER NOT NULL,
                        `consecutiveHealthFailures` INTEGER NOT NULL,
                        `firstHealthFailureEpochMs` INTEGER NOT NULL,
                        `phoneFailoverActive` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `sync_state` (
                        `id`, `cursor`, `lastSyncEpochMs`, `lastHealthCheckEpochMs`,
                        `serverVersion`, `healthFeaturesCsv`, `botRunning`, `lastSyncErrorFa`,
                        `serverReachable`, `consecutiveHealthFailures`, `firstHealthFailureEpochMs`,
                        `phoneFailoverActive`
                    ) VALUES ('singleton', '', 0, 0, '', '', NULL, '', 0, 0, 0, 0)
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_conflicts` (
                        `id` TEXT NOT NULL,
                        `collection` TEXT NOT NULL,
                        `recordUuid` TEXT NOT NULL,
                        `localId` TEXT NOT NULL,
                        `recordTitle` TEXT NOT NULL,
                        `localUpdatedAt` TEXT NOT NULL,
                        `serverUpdatedAt` TEXT NOT NULL,
                        `localJson` TEXT NOT NULL,
                        `serverJson` TEXT NOT NULL,
                        `summaryFa` TEXT NOT NULL,
                        `resolved` INTEGER NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_conflicts_collection` ON `sync_conflicts` (`collection`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_conflicts_resolved` ON `sync_conflicts` (`resolved`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_conflicts_createdAtEpochMs` ON `sync_conflicts` (`createdAtEpochMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_id_map` (
                        `compositeKey` TEXT NOT NULL,
                        `collection` TEXT NOT NULL,
                        `localId` TEXT NOT NULL,
                        `uuid` TEXT NOT NULL,
                        `serverUpdatedAt` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`compositeKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sync_id_map_collection_uuid` ON `sync_id_map` (`collection`, `uuid`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_id_map_uuid` ON `sync_id_map` (`uuid`)")

                val nowMs = System.currentTimeMillis()
                seedUuidsForTable(db, table = "leather_products", idCol = "id", collection = "products", nowMs = nowMs)
                seedUuidsForTable(db, table = "knowledge_folders", idCol = "id", collection = "knowledge", nowMs = nowMs)
                seedUuidsForTable(db, table = "knowledge_items", idCol = "id", collection = "knowledge", nowMs = nowMs)
                seedUuidsForTable(db, table = "payment_links", idCol = "id", collection = "payment_methods", nowMs = nowMs)
                seedUuidsForTable(db, table = "message_templates", idCol = "id", collection = "templates", nowMs = nowMs)
                seedUuidsForTable(db, table = "auto_reply_rules", idCol = "id", collection = "auto_rules", nowMs = nowMs)
                seedUuidsForTable(db, table = "customers", idCol = "chatId", collection = "customers", nowMs = nowMs)
                seedUuidsForTable(db, table = "bot_messages", idCol = "messageKey", collection = "messages", nowMs = nowMs)
                seedUuidsForTable(db, table = "orders", idCol = "id", collection = "orders", nowMs = nowMs)
                seedUuidsForTable(db, table = "follow_up_schedules", idCol = "chatId", collection = "followups", nowMs = nowMs)
                seedUuidsForTable(db, table = "broadcast_logs", idCol = "id", collection = "broadcasts", nowMs = nowMs)
            }

            private fun tableExists(db: SupportSQLiteDatabase, tableName: String): Boolean {
                return db.query(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
                    arrayOf(tableName)
                ).use { it.moveToFirst() }
            }

            private fun seedUuidsForTable(
                db: SupportSQLiteDatabase,
                table: String,
                idCol: String,
                collection: String,
                nowMs: Long
            ) {
                if (!tableExists(db, table)) return
                val ids = mutableListOf<String>()
                db.query("SELECT DISTINCT `$idCol` FROM `$table` WHERE `$idCol` IS NOT NULL AND `$idCol` != ''").use { cursor ->
                    while (cursor.moveToNext()) {
                        val value = cursor.getString(0)?.trim().orEmpty()
                        if (value.isNotEmpty()) ids.add(value)
                    }
                }
                for (localId in ids) {
                    val existingUuid = runCatching {
                        java.util.UUID.fromString(localId).toString().lowercase()
                    }.getOrNull() ?: java.util.UUID.randomUUID().toString().lowercase()
                    val compositeKey = SyncIdMapEntity.key(collection, localId)
                    db.execSQL(
                        "INSERT OR IGNORE INTO `sync_id_map` (`compositeKey`, `collection`, `localId`, `uuid`, `serverUpdatedAt`, `createdAtEpochMs`) VALUES (?, ?, ?, ?, '', ?)",
                        arrayOf<Any>(compositeKey, collection, localId, existingUuid, nowMs)
                    )
                }
            }
        }

        @Volatile
        private var instance: CharmYarDatabase? = null

        fun getInstance(context: Context): CharmYarDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CharmYarDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11
                    )
                    .build()
                    .also { instance = it }
            }
    }
}
