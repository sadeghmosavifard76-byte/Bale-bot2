package com.example.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.database.entities.ProcessedUpdateEntity

@Dao
interface ProcessedUpdateDao {
    @Query("SELECT EXISTS(SELECT 1 FROM processed_updates WHERE updateId = :updateId)")
    suspend fun existsByUpdateId(updateId: Long): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM processed_updates WHERE callbackId = :callbackId)")
    suspend fun existsByCallbackId(callbackId: String): Boolean

    /**
     * Atomically records an update as processed.
     * Returns rowId > 0 if newly inserted, or -1L if this updateId already existed.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: ProcessedUpdateEntity): Long

    @Query("DELETE FROM processed_updates WHERE processedAtEpochMs < :cutoffEpochMs")
    suspend fun pruneOlderThan(cutoffEpochMs: Long): Int

    @Query("SELECT COUNT(*) FROM processed_updates")
    suspend fun count(): Int
}
