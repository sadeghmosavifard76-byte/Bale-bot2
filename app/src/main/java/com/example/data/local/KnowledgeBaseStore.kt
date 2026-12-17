package com.example.data.local

import com.example.data.local.database.dao.KnowledgeFolderDao
import com.example.data.local.database.dao.KnowledgeItemDao
import com.example.data.local.database.entities.KnowledgeFolderEntity
import com.example.data.local.database.entities.KnowledgeItemEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.UUID

data class FolderedKnowledgeEntry(
    val item: KnowledgeItemEntity,
    val folderName: String,
    val folderSlug: String
)

/**
 * Room-backed repository for the Stage 9 foldered, versioned Knowledge Base.
 * Automatically ensures the 9 built-in Persian folders exist and supports creating custom folders,
 * editing, moving, enabling/disabling, and deleting versioned items.
 */
class KnowledgeBaseStore(
    private val folderDao: KnowledgeFolderDao,
    private val itemDao: KnowledgeItemDao
) {
    fun observeFolders(): Flow<List<KnowledgeFolderEntity>> = folderDao.observeAll()

    fun observeEntries(): Flow<List<FolderedKnowledgeEntry>> = combine(
        folderDao.observeAll(),
        itemDao.observeAll()
    ) { folders, items ->
        val folderMap = folders.associateBy { it.id }
        items.map { item ->
            val folder = folderMap[item.folderId]
            FolderedKnowledgeEntry(
                item = item,
                folderName = folder?.name ?: "سؤالات پرتکرار",
                folderSlug = folder?.slug ?: "faq"
            )
        }
    }

    suspend fun ensureDefaultFolders(nowMs: Long = System.currentTimeMillis()): List<KnowledgeFolderEntity> {
        folderDao.insertAllIgnore(KnowledgeFolderEntity.defaultFolders(nowMs))
        return folderDao.getAllOnce()
    }

    suspend fun getAllFoldersOnce(): List<KnowledgeFolderEntity> {
        ensureDefaultFolders()
        return folderDao.getAllOnce()
    }

    suspend fun getAllItemsOnce(): List<KnowledgeItemEntity> = itemDao.getAllOnce()

    suspend fun getItemById(id: String): KnowledgeItemEntity? = itemDao.getById(id)

    suspend fun getEnabledEntriesOnce(): List<FolderedKnowledgeEntry> {
        val folders = getAllFoldersOnce().associateBy { it.id }
        return itemDao.getEnabledOnce().map { item ->
            val folder = folders[item.folderId]
            FolderedKnowledgeEntry(
                item = item,
                folderName = folder?.name ?: "سؤالات پرتکرار",
                folderSlug = folder?.slug ?: "faq"
            )
        }
    }

    suspend fun createOrFindFolder(
        name: String,
        description: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): KnowledgeFolderEntity {
        val cleanName = name.trim().ifBlank { "پوشه سفارشی" }
        val existing = getAllFoldersOnce()
        val match = existing.firstOrNull {
            it.name.equals(cleanName, ignoreCase = true)
        }
        if (match != null) return match

        val baseSlug = cleanName
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), "-")
            .trim('-')
            .ifBlank { "custom" }
        val uniqueSlug = if (existing.any { it.slug == baseSlug }) {
            "$baseSlug-${(nowMs % 10000L)}"
        } else {
            baseSlug
        }
        val created = KnowledgeFolderEntity(
            id = "folder_custom_${UUID.randomUUID().toString().take(8)}",
            name = cleanName,
            slug = uniqueSlug,
            description = description.trim(),
            isSystem = false,
            sortOrder = 50 + existing.size,
            createdAtEpochMs = nowMs
        )
        folderDao.upsert(created)
        return created
    }

    suspend fun upsertItem(item: KnowledgeItemEntity) {
        ensureDefaultFolders()
        itemDao.upsert(item)
    }

    suspend fun editItem(
        id: String,
        title: String,
        content: String,
        folderId: String,
        keywords: String,
        nowMs: Long = System.currentTimeMillis()
    ): KnowledgeItemEntity? {
        val existing = itemDao.getById(id) ?: return null
        val updated = existing.copy(
            title = title.trim().ifBlank { existing.title },
            content = content.trim().ifBlank { existing.content },
            folderId = folderId.ifBlank { existing.folderId },
            keywords = keywords.trim(),
            version = existing.version + 1,
            updatedAtEpochMs = nowMs
        )
        itemDao.upsert(updated)
        return updated
    }

    suspend fun moveItem(id: String, targetFolderId: String, nowMs: Long = System.currentTimeMillis()) {
        itemDao.moveToFolder(id, targetFolderId, nowMs)
    }

    suspend fun toggleItem(id: String, enabled: Boolean, nowMs: Long = System.currentTimeMillis()) {
        itemDao.setEnabled(id, enabled, nowMs)
    }

    suspend fun deleteItem(id: String) {
        itemDao.deleteById(id)
    }
}
