package com.example.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.database.entities.ChatPreferenceEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatPreferenceDao {

    @Query("SELECT voiceEnabled FROM chat_preferences WHERE chatId = :chatId LIMIT 1")
    suspend fun getVoiceEnabledOrNull(chatId: String): Boolean?

    @Query("SELECT * FROM chat_preferences WHERE chatId = :chatId LIMIT 1")
    suspend fun findByChatId(chatId: String): ChatPreferenceEntity?

    @Query("SELECT * FROM chat_preferences ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<ChatPreferenceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ChatPreferenceEntity)
}
