package com.example.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.database.entities.SyncConflictEntity
import com.example.data.local.database.entities.SyncIdMapEntity
import com.example.data.local.database.entities.SyncOutboxEntity
import com.example.data.local.database.entities.SyncStateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncOutboxDao {
    @Query("SELECT * FROM sync_outbox ORDER BY createdAtEpochMs ASC")
    fun observeAll(): Flow<List<SyncOutboxEntity>>

    @Query("SELECT COUNT(*) FROM sync_outbox WHERE status != 'SENDING'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT * FROM sync_outbox ORDER BY createdAtEpochMs ASC")
    suspend fun getAllOnce(): List<SyncOutboxEntity>

    @Query("SELECT * FROM sync_outbox WHERE collection = :collection AND localId = :localId")
    suspend fun findByRecord(collection: String, localId: String): List<SyncOutboxEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SyncOutboxEntity)

    @Query("DELETE FROM sync_outbox WHERE opId = :opId")
    suspend fun deleteByOpId(opId: String)

    @Query("DELETE FROM sync_outbox WHERE collection = :collection AND localId = :localId")
    suspend fun deleteByRecord(collection: String, localId: String)

    @Query("DELETE FROM sync_outbox")
    suspend fun clearAll()
}

@Dao
interface SyncStateDao {
    @Query("SELECT * FROM sync_state WHERE id = 'singleton' LIMIT 1")
    fun observeSingleton(): Flow<SyncStateEntity?>

    @Query("SELECT * FROM sync_state WHERE id = 'singleton' LIMIT 1")
    suspend fun getSingleton(): SyncStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: SyncStateEntity)
}

@Dao
interface SyncConflictDao {
    @Query("SELECT * FROM sync_conflicts WHERE resolved = 0 ORDER BY createdAtEpochMs DESC")
    fun observeUnresolved(): Flow<List<SyncConflictEntity>>

    @Query("SELECT COUNT(*) FROM sync_conflicts WHERE resolved = 0")
    fun observeUnresolvedCount(): Flow<Int>

    @Query("SELECT * FROM sync_conflicts WHERE resolved = 0 ORDER BY createdAtEpochMs DESC")
    suspend fun getUnresolvedOnce(): List<SyncConflictEntity>

    @Query("SELECT * FROM sync_conflicts WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): SyncConflictEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(conflict: SyncConflictEntity)

    @Query("UPDATE sync_conflicts SET resolved = 1 WHERE id = :id")
    suspend fun markResolved(id: String)

    @Query("DELETE FROM sync_conflicts WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface SyncIdMapDao {
    @Query("SELECT * FROM sync_id_map WHERE compositeKey = :compositeKey LIMIT 1")
    suspend fun getByCompositeKey(compositeKey: String): SyncIdMapEntity?

    @Query("SELECT * FROM sync_id_map WHERE collection = :collection AND uuid = :uuid LIMIT 1")
    suspend fun getByUuid(collection: String, uuid: String): SyncIdMapEntity?

    @Query("SELECT * FROM sync_id_map WHERE collection = :collection")
    suspend fun getAllForCollection(collection: String): List<SyncIdMapEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(mapping: SyncIdMapEntity)

    @Query("UPDATE sync_id_map SET serverUpdatedAt = :serverUpdatedAt WHERE compositeKey = :compositeKey")
    suspend fun updateServerUpdatedAt(compositeKey: String, serverUpdatedAt: String)
}
