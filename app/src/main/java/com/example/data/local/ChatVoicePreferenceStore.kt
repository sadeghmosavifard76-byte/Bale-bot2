package com.example.data.local

import com.example.data.local.database.dao.ChatPreferenceDao
import com.example.data.local.database.entities.ChatPreferenceEntity
import java.util.concurrent.ConcurrentHashMap

/**
 * Repository/Store managing per-chatId `voiceEnabled` preference.
 * Backed by Room (`chat_preferences` table) in production and defaults to `true` for every chatId
 * until the customer explicitly opts out.
 */
class ChatVoicePreferenceStore(
    private val dao: ChatPreferenceDao? = null
) {
    private val memoryCache = ConcurrentHashMap<String, Boolean>()

    suspend fun isVoiceEnabled(chatId: String): Boolean {
        val clean = chatId.trim()
        if (clean.isEmpty()) return true
        val persisted = dao?.getVoiceEnabledOrNull(clean)
        if (persisted != null) {
            memoryCache[clean] = persisted
            return persisted
        }
        return memoryCache[clean] ?: true
    }

    suspend fun setVoiceEnabled(
        chatId: String,
        enabled: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val clean = chatId.trim()
        if (clean.isEmpty()) return enabled
        memoryCache[clean] = enabled
        dao?.upsert(
            ChatPreferenceEntity(
                chatId = clean,
                voiceEnabled = enabled,
                updatedAtEpochMs = nowMs
            )
        )
        return enabled
    }

    suspend fun toggleVoiceEnabled(
        chatId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val current = isVoiceEnabled(chatId)
        return setVoiceEnabled(chatId, !current, nowMs)
    }
}
