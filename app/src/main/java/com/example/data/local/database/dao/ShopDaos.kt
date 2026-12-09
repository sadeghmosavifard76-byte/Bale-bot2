package com.example.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.database.entities.AutoReplyRuleEntity
import com.example.data.local.database.entities.BroadcastLogEntity
import com.example.data.local.database.entities.LeatherProductEntity
import com.example.data.local.database.entities.PaymentLinkEntity
import com.example.data.local.database.entities.SavedChatEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedChatDao {
    @Query("SELECT * FROM saved_chats ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<SavedChatEntity>>

    @Query("SELECT * FROM saved_chats ORDER BY updatedAt DESC")
    suspend fun getAllOnce(): List<SavedChatEntity>

    @Query("SELECT * FROM saved_chats WHERE chatId = :chatId LIMIT 1")
    suspend fun findByChatId(chatId: String): SavedChatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(chat: SavedChatEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(chats: List<SavedChatEntity>)

    @Query("DELETE FROM saved_chats WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM saved_chats")
    suspend fun clearAll()
}

@Dao
interface AutoReplyRuleDao {
    @Query("SELECT * FROM auto_reply_rules ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<AutoReplyRuleEntity>>

    @Query("SELECT * FROM auto_reply_rules ORDER BY updatedAt DESC")
    suspend fun getAllOnce(): List<AutoReplyRuleEntity>

    @Query("SELECT * FROM auto_reply_rules WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): AutoReplyRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: AutoReplyRuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rules: List<AutoReplyRuleEntity>)

    @Query("UPDATE auto_reply_rules SET active = :active, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setActive(id: String, active: Boolean, updatedAt: Long)

    @Query("UPDATE auto_reply_rules SET triggerCount = triggerCount + 1, updatedAt = :updatedAt WHERE id = :id")
    suspend fun incrementTriggerCount(id: String, updatedAt: Long)

    @Query("DELETE FROM auto_reply_rules WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM auto_reply_rules")
    suspend fun clearAll()
}

@Dao
interface LeatherProductDao {
    @Query("SELECT * FROM leather_products ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<LeatherProductEntity>>

    @Query("SELECT * FROM leather_products ORDER BY updatedAt DESC")
    suspend fun getAllOnce(): List<LeatherProductEntity>

    @Query("SELECT * FROM leather_products WHERE category = :category ORDER BY updatedAt DESC")
    suspend fun getByCategory(category: String): List<LeatherProductEntity>

    @Query("SELECT * FROM leather_products WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): LeatherProductEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(product: LeatherProductEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(products: List<LeatherProductEntity>)

    @Query("DELETE FROM leather_products WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM leather_products")
    suspend fun clearAll()
}

@Dao
interface PaymentLinkDao {
    @Query("SELECT * FROM payment_links ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<PaymentLinkEntity>>

    @Query("SELECT * FROM payment_links ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<PaymentLinkEntity>

    @Query("SELECT * FROM payment_links WHERE status = :status ORDER BY createdAt DESC")
    suspend fun getByStatus(status: String): List<PaymentLinkEntity>

    @Query("SELECT * FROM payment_links WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): PaymentLinkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(link: PaymentLinkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(links: List<PaymentLinkEntity>)

    @Query("UPDATE payment_links SET status = :status, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, updatedAt: Long)

    @Query("DELETE FROM payment_links WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM payment_links")
    suspend fun clearAll()
}

@Dao
interface BroadcastLogDao {
    @Query("SELECT * FROM broadcast_logs ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BroadcastLogEntity>>

    @Query("SELECT * FROM broadcast_logs ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<BroadcastLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(campaign: BroadcastLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(campaigns: List<BroadcastLogEntity>)

    @Query("DELETE FROM broadcast_logs WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM broadcast_logs")
    suspend fun clearAll()
}
