package com.example.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.database.entities.FollowUpScheduleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FollowUpScheduleDao {

    @Query("SELECT * FROM follow_up_schedules ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<FollowUpScheduleEntity>>

    @Query("SELECT * FROM follow_up_schedules WHERE chatId = :chatId LIMIT 1")
    suspend fun getByChatId(chatId: String): FollowUpScheduleEntity?

    @Query("SELECT * FROM follow_up_schedules WHERE status = 'ACTIVE' AND nextDueEpochMs > 0 AND nextDueEpochMs <= :nowEpochMs ORDER BY nextDueEpochMs ASC")
    suspend fun getDueActiveSchedules(nowEpochMs: Long): List<FollowUpScheduleEntity>

    @Query("SELECT * FROM follow_up_schedules WHERE status = 'ACTIVE' AND nextDueEpochMs > 0 ORDER BY nextDueEpochMs ASC LIMIT 1")
    suspend fun getEarliestActiveSchedule(): FollowUpScheduleEntity?

    @Query("SELECT * FROM follow_up_schedules ORDER BY updatedAtEpochMs DESC")
    suspend fun getAllOnce(): List<FollowUpScheduleEntity>

    @Query("SELECT * FROM follow_up_schedules WHERE status = 'ACTIVE'")
    suspend fun getAllActiveOnce(): List<FollowUpScheduleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FollowUpScheduleEntity)

    @Query("UPDATE follow_up_schedules SET status = :status, nextDueEpochMs = 0, updatedAtEpochMs = :updatedAt WHERE chatId = :chatId")
    suspend fun updateStatus(chatId: String, status: String, updatedAt: Long)

    @Query("DELETE FROM follow_up_schedules WHERE chatId = :chatId")
    suspend fun deleteByChatId(chatId: String)
}
