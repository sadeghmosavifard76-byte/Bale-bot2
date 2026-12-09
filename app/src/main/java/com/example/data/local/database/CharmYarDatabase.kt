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
import com.example.data.local.database.dao.ContentDraftDao
import com.example.data.local.database.dao.LeatherProductDao
import com.example.data.local.database.dao.MessageTemplateDao
import com.example.data.local.database.dao.PaymentLinkDao
import com.example.data.local.database.dao.SavedChatDao
import com.example.data.local.database.entities.AiKnowledgeEntity
import com.example.data.local.database.entities.AutoReplyRuleEntity
import com.example.data.local.database.entities.BotMessageEntity
import com.example.data.local.database.entities.BroadcastLogEntity
import com.example.data.local.database.entities.ContentDraftEntity
import com.example.data.local.database.entities.LeatherProductEntity
import com.example.data.local.database.entities.MessageTemplateEntity
import com.example.data.local.database.entities.PaymentLinkEntity
import com.example.data.local.database.entities.SavedChatEntity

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
        ContentDraftEntity::class
    ],
    version = 2,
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

        @Volatile
        private var instance: CharmYarDatabase? = null

        fun getInstance(context: Context): CharmYarDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CharmYarDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
    }
}
