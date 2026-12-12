package com.example.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.database.entities.KnowledgeItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface KnowledgeItemDao {
    @Query("SELECT * FROM knowledge_items ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<KnowledgeItemEntity>>

    @Query("SELECT * FROM knowledge_items ORDER BY updatedAtEpochMs DESC")
    suspend fun getAllOnce(): List<KnowledgeItemEntity>

    @Query("SELECT * FROM knowledge_items WHERE enabled = 1 ORDER BY updatedAtEpochMs DESC")
    suspend fun getEnabledOnce(): List<KnowledgeItemEntity>

    @Query("SELECT * FROM knowledge_items WHERE folderId = :folderId ORDER BY updatedAtEpochMs DESC")
    suspend fun getByFolderOnce(folderId: String): List<KnowledgeItemEntity>

    @Query("SELECT * FROM knowledge_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): KnowledgeItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: KnowledgeItemEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(items: List<KnowledgeItemEntity>)

    @Query("UPDATE knowledge_items SET folderId = :targetFolderId, updatedAtEpochMs = :nowMs WHERE id = :id")
    suspend fun moveToFolder(id: String, targetFolderId: String, nowMs: Long)

    @Query("UPDATE knowledge_items SET enabled = :enabled, updatedAtEpochMs = :nowMs WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean, nowMs: Long)

    @Query("DELETE FROM knowledge_items WHERE id = :id")
    suspend fun deleteById(id: String)
}
