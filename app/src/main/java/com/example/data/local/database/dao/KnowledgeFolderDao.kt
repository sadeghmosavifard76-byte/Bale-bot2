package com.example.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.database.entities.KnowledgeFolderEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface KnowledgeFolderDao {
    @Query("SELECT * FROM knowledge_folders ORDER BY sortOrder ASC, name ASC")
    fun observeAll(): Flow<List<KnowledgeFolderEntity>>

    @Query("SELECT * FROM knowledge_folders ORDER BY sortOrder ASC, name ASC")
    suspend fun getAllOnce(): List<KnowledgeFolderEntity>

    @Query("SELECT * FROM knowledge_folders WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): KnowledgeFolderEntity?

    @Query("SELECT * FROM knowledge_folders WHERE slug = :slug LIMIT 1")
    suspend fun getBySlug(slug: String): KnowledgeFolderEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(folders: List<KnowledgeFolderEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folder: KnowledgeFolderEntity)

    @Query("DELETE FROM knowledge_folders WHERE id = :id AND isSystem = 0")
    suspend fun deleteCustomById(id: String)
}
