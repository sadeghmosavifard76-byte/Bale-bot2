package com.example.data.local.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.model.AiTrainingItem
import com.example.data.model.ContentDraft
import com.example.data.model.MessageTemplate

@Entity(
    tableName = "message_templates",
    indices = [
        Index(value = ["category"]),
        Index(value = ["updatedAt"])
    ]
)
data class MessageTemplateEntity(
    @PrimaryKey val id: String,
    val title: String,
    val category: String,
    val body: String,
    val updatedAt: Long
) {
    fun toDomain(): MessageTemplate = MessageTemplate(
        id = id,
        title = title,
        category = category,
        body = body,
        updatedAtEpochMs = updatedAt
    )

    companion object {
        fun fromDomain(t: MessageTemplate, idOverride: String = t.id, nowMs: Long = System.currentTimeMillis()): MessageTemplateEntity =
            MessageTemplateEntity(
                id = idOverride,
                title = t.title.trim(),
                category = t.category.trim().ifBlank { "فروش و پیگیری" },
                body = t.body.trim(),
                updatedAt = nowMs
            )
    }
}

@Entity(
    tableName = "ai_knowledge",
    indices = [
        Index(value = ["category"]),
        Index(value = ["enabled"]),
        Index(value = ["updatedAt"])
    ]
)
data class AiKnowledgeEntity(
    @PrimaryKey val id: String,
    val title: String,
    val category: String,
    val content: String,
    val enabled: Boolean,
    val updatedAt: Long
) {
    fun toDomain(): AiTrainingItem = AiTrainingItem(
        id = id,
        title = title,
        category = category,
        content = content,
        enabled = enabled
    )

    companion object {
        fun fromDomain(item: AiTrainingItem, nowMs: Long = System.currentTimeMillis()): AiKnowledgeEntity =
            AiKnowledgeEntity(
                id = item.id,
                title = item.title.trim(),
                category = item.category.trim().ifBlank { "قوانین فروشگاه" },
                content = item.content.trim(),
                enabled = item.enabled,
                updatedAt = nowMs
            )
    }
}

@Entity(
    tableName = "content_drafts",
    indices = [
        Index(value = ["status"]),
        Index(value = ["updatedAt"])
    ]
)
data class ContentDraftEntity(
    @PrimaryKey val id: String,
    val title: String,
    val channel: String,
    val body: String,
    val status: String,
    val updatedAt: Long
) {
    fun toDomain(): ContentDraft = ContentDraft(
        id = id,
        title = title,
        channel = channel,
        body = body,
        status = status,
        updatedAtEpochMs = updatedAt
    )

    companion object {
        fun fromDomain(d: ContentDraft, idOverride: String = d.id, nowMs: Long = System.currentTimeMillis()): ContentDraftEntity =
            ContentDraftEntity(
                id = idOverride,
                title = d.title.trim(),
                channel = d.channel.trim().ifBlank { "BALE_CHANNEL" },
                body = d.body.trim(),
                status = d.status.trim().ifBlank { "DRAFT" },
                updatedAt = nowMs
            )
    }
}
