package com.example.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.database.entities.ChatOrderStateEntity

@Dao
interface ChatOrderStateDao {
    @Query("SELECT * FROM chat_order_states WHERE chatId = :chatId LIMIT 1")
    suspend fun getByChatId(chatId: String): ChatOrderStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ChatOrderStateEntity)

    @Query("DELETE FROM chat_order_states WHERE chatId = :chatId")
    suspend fun deleteByChatId(chatId: String)

    @Query("SELECT COUNT(*) FROM chat_order_states")
    suspend fun count(): Int
}
