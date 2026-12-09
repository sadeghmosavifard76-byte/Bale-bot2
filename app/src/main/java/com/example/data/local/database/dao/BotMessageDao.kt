package com.example.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.database.entities.BotMessageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BotMessageDao {
    @Query("SELECT * FROM bot_messages ORDER BY dateEpochSeconds ASC")
    fun observeAllMessages(): Flow<List<BotMessageEntity>>

    @Query("SELECT * FROM bot_messages ORDER BY dateEpochSeconds ASC")
    suspend fun getAllMessagesOnce(): List<BotMessageEntity>

    @Query("SELECT * FROM bot_messages WHERE chatId = :chatId ORDER BY dateEpochSeconds ASC")
    suspend fun getMessagesByChatId(chatId: String): List<BotMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(messages: List<BotMessageEntity>)

    @Query("SELECT COUNT(*) FROM bot_messages")
    suspend fun count(): Int

    @Query("SELECT MAX(updateId) FROM bot_messages WHERE fromSeller = 0 AND updateId > 0")
    suspend fun getMaxIncomingUpdateId(): Long?

    @Query("DELETE FROM bot_messages")
    suspend fun clearAll()
}
