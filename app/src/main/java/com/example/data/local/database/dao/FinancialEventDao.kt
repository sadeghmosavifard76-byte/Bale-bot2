package com.example.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.database.entities.FinancialEventEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FinancialEventDao {

    @Query("SELECT * FROM financial_events ORDER BY timestampEpochMs DESC")
    fun observeAll(): Flow<List<FinancialEventEntity>>

    @Query("SELECT * FROM financial_events WHERE chatId = :chatId ORDER BY timestampEpochMs DESC")
    fun observeByChatId(chatId: String): Flow<List<FinancialEventEntity>>

    @Query("SELECT * FROM financial_events ORDER BY timestampEpochMs DESC")
    suspend fun getAllOnce(): List<FinancialEventEntity>

    @Query("SELECT * FROM financial_events WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): FinancialEventEntity?

    @Query("SELECT * FROM financial_events WHERE chatId = :chatId ORDER BY timestampEpochMs DESC LIMIT 1")
    suspend fun getLatestForChat(chatId: String): FinancialEventEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FinancialEventEntity)

    @Query("UPDATE financial_events SET financeStatus = :status, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, updatedAt: Long)

    @Query(
        """
        UPDATE financial_events
        SET receiptApproved = 1, financeStatus = 'PAID', updatedAtEpochMs = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun approveReceiptAndMarkPaid(id: String, updatedAt: Long)

    @Query(
        """
        UPDATE financial_events
        SET receiptApproved = 0, financeStatus = 'RECEIPT_REJECTED', note = :reasonNote, updatedAtEpochMs = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun rejectReceipt(id: String, reasonNote: String, updatedAt: Long)

    @Query("DELETE FROM financial_events WHERE id = :id")
    suspend fun deleteById(id: String)
}
