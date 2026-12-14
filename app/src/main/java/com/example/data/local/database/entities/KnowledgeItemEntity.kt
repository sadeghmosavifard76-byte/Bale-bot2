package com.example.data.local.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Stage 9: Versioned knowledge item inside a [KnowledgeFolderEntity].
 * Tracks origin (`TEXT`, `VOICE`, `MIGRATED`), keywords for fast semantic/lexical matching,
 * and `version` + `updatedAtEpochMs` so duplicate merges and contradiction updates are auditable.
 */
@Entity(
    tableName = "knowledge_items",
    indices = [
        Index(value = ["folderId"]),
        Index(value = ["enabled"]),
        Index(value = ["updatedAtEpochMs"])
    ]
)
data class KnowledgeItemEntity(
    @PrimaryKey val id: String,
    val folderId: String,
    val title: String,
    val content: String,
    val keywords: String = "",
    val sourceType: String = SOURCE_TEXT,
    val version: Int = 1,
    val enabled: Boolean = true,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
) {
    companion object {
        const val SOURCE_TEXT = "TEXT"
        const val SOURCE_VOICE = "VOICE"
        const val SOURCE_MIGRATED = "MIGRATED"
        const val SOURCE_GROUP_ADMIN_TEACH = "GROUP_ADMIN_TEACH"
        const val SOURCE_GROUP_LEARNED = "GROUP_LEARNED"
    }
}
