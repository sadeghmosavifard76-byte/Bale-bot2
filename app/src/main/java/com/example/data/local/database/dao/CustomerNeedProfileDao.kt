package com.example.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.database.entities.CustomerNeedProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomerNeedProfileDao {

    @Query("SELECT * FROM customer_need_profiles WHERE chatId = :chatId LIMIT 1")
    suspend fun getByChatId(chatId: String): CustomerNeedProfileEntity?

    @Query("SELECT * FROM customer_need_profiles WHERE chatId = :chatId LIMIT 1")
    fun observeByChatId(chatId: String): Flow<CustomerNeedProfileEntity?>

    @Query("SELECT * FROM customer_need_profiles ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<CustomerNeedProfileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CustomerNeedProfileEntity)

    @Query("DELETE FROM customer_need_profiles WHERE chatId = :chatId")
    suspend fun deleteByChatId(chatId: String)

    @Query("SELECT COUNT(*) FROM customer_need_profiles")
    suspend fun count(): Int
}
