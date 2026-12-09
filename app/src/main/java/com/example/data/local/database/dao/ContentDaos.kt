package com.example.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.database.entities.AiKnowledgeEntity
import com.example.data.local.database.entities.ContentDraftEntity
import com.example.data.local.database.entities.MessageTemplateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageTemplateDao {
    @Query("SELECT * FROM message_templates ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<MessageTemplateEntity>>

    @Query("SELECT * FROM message_templates ORDER BY updatedAt DESC")
    suspend fun getAllOnce(): List<MessageTemplateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(template: MessageTemplateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(templates: List<MessageTemplateEntity>)

    @Query("DELETE FROM message_templates WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM message_templates")
    suspend fun clearAll()
}

@Dao
interface AiKnowledgeDao {
    @Query("SELECT * FROM ai_knowledge ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<AiKnowledgeEntity>>

    @Query("SELECT * FROM ai_knowledge ORDER BY updatedAt DESC")
    suspend fun getAllOnce(): List<AiKnowledgeEntity>

    @Query("SELECT COUNT(*) FROM ai_knowledge")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: AiKnowledgeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<AiKnowledgeEntity>)

    @Query("UPDATE ai_knowledge SET enabled = :enabled, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean, updatedAt: Long)

    @Query("DELETE FROM ai_knowledge WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM ai_knowledge")
    suspend fun clearAll()
}

@Dao
interface ContentDraftDao {
    @Query("SELECT * FROM content_drafts ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ContentDraftEntity>>

    @Query("SELECT * FROM content_drafts ORDER BY updatedAt DESC")
    suspend fun getAllOnce(): List<ContentDraftEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(draft: ContentDraftEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(drafts: List<ContentDraftEntity>)

    @Query("DELETE FROM content_drafts WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM content_drafts")
    suspend fun clearAll()
}
