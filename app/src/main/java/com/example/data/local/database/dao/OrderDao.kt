package com.example.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.database.entities.OrderEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface OrderDao {

    @Query("SELECT * FROM orders ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<OrderEntity>>

    @Query("SELECT * FROM orders WHERE chatId = :chatId ORDER BY updatedAtEpochMs DESC")
    fun observeByChatId(chatId: String): Flow<List<OrderEntity>>

    @Query("SELECT * FROM orders WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): OrderEntity?

    @Query("SELECT * FROM orders ORDER BY updatedAtEpochMs DESC")
    suspend fun getAllOnce(): List<OrderEntity>

    @Query("SELECT * FROM orders WHERE chatId = :chatId ORDER BY updatedAtEpochMs DESC")
    suspend fun getByChatIdOnce(chatId: String): List<OrderEntity>

    @Query("SELECT * FROM orders WHERE chatId = :chatId ORDER BY updatedAtEpochMs DESC LIMIT 1")
    suspend fun getLatestForChat(chatId: String): OrderEntity?

    @Query("SELECT COUNT(*) FROM orders WHERE chatId = :chatId")
    suspend fun countForChat(chatId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: OrderEntity)

    @Query("UPDATE orders SET status = :status, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, updatedAt: Long)

    @Query("DELETE FROM orders WHERE id = :id")
    suspend fun deleteById(id: String)
}
