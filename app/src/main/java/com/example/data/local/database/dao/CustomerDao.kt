package com.example.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.database.entities.CustomerEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomerDao {

    @Query("SELECT * FROM customers ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<CustomerEntity>>

    @Query("SELECT * FROM customers ORDER BY updatedAtEpochMs DESC")
    suspend fun getAllOnce(): List<CustomerEntity>

    @Query("SELECT * FROM customers WHERE chatId = :chatId LIMIT 1")
    suspend fun getByChatId(chatId: String): CustomerEntity?

    @Query("SELECT * FROM customers WHERE customerCode = :customerCode LIMIT 1")
    suspend fun getByCustomerCode(customerCode: String): CustomerEntity?

    @Query("SELECT customerCode FROM customers")
    suspend fun getAllCustomerCodes(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CustomerEntity)

    @Query("DELETE FROM customers WHERE chatId = :chatId")
    suspend fun deleteByChatId(chatId: String)
}
