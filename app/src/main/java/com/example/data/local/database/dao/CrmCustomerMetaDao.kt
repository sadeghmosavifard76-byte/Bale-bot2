package com.example.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.database.entities.CrmCustomerMetaEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CrmCustomerMetaDao {

    @Query("SELECT * FROM crm_customer_meta ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<CrmCustomerMetaEntity>>

    @Query("SELECT * FROM crm_customer_meta WHERE chatId = :chatId LIMIT 1")
    suspend fun getByChatId(chatId: String): CrmCustomerMetaEntity?

    @Query("SELECT * FROM crm_customer_meta ORDER BY updatedAtEpochMs DESC")
    suspend fun getAllOnce(): List<CrmCustomerMetaEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CrmCustomerMetaEntity)

    @Query("DELETE FROM crm_customer_meta WHERE chatId = :chatId")
    suspend fun deleteByChatId(chatId: String)
}
