package com.example.data.local.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Per-customer chat preferences persisted locally in Room.
 * [voiceEnabled] defaults to `true` so every customer receives text + 1 voice reply by default
 * until they explicitly tap "🔇 لغو پیام صوتی".
 */
@Entity(
    tableName = "chat_preferences",
    indices = [
        Index(value = ["updatedAtEpochMs"])
    ]
)
data class ChatPreferenceEntity(
    @PrimaryKey val chatId: String,
    val voiceEnabled: Boolean = true,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)
