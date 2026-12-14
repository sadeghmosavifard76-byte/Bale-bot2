package com.example.data.remote

import java.security.MessageDigest

enum class OutboundChannel {
    TEXT,
    MENU,
    PHOTO,
    VOICE,
    AUDIO
}

sealed interface OutboundDecision {
    data class AllowSend(val key: String) : OutboundDecision
    data class SkipDuplicate(val key: String, val existingMessageId: Long) : OutboundDecision
    data class EditExistingMenu(val key: String, val messageId: Long, val menuTag: String) : OutboundDecision
}

/**
 * Thread-safe outbound deduplication & menu-editing guard for all Bale Bot API sends
 * (`sendMessage`, `sendPhoto*`, `sendVoice`, `sendAudio`).
 *
 * Rules:
 * 1. Builds a deterministic key from `chatId` + SHA-256 content hash.
 * 2. Prevents sending identical content to the same chat again within [dedupeWindowMs] (default 10 minutes).
 * 3. Directs repeated menus for the same chat to update in-place via `editMessageText` instead of flooding new messages.
 */
class OutboundGuard(
    private val dedupeWindowMs: Long = DEFAULT_DEDUPE_WINDOW_MS,
    private val maxEntries: Int = 500,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private data class SentRecord(
        val messageId: Long,
        val sentAtMs: Long,
        val menuTag: String? = null
    )

    private data class MenuRecord(
        val messageId: Long,
        val menuTag: String,
        val sentAtMs: Long
    )

    private val lock = Any()
    private val recentSends = LinkedHashMap<String, SentRecord>(128, 0.75f, true)
    private val lastMenuByChat = LinkedHashMap<String, MenuRecord>(64, 0.75f, true)
    private val lastReplyKeyboardHashByChat = LinkedHashMap<String, String>(128, 0.75f, true)
    private val inFlightKeys = HashSet<String>()

    fun buildKey(
        chatId: String,
        channel: OutboundChannel,
        contentFingerprint: String
    ): String {
        val cleanChat = chatId.trim()
        // Share AUDIO scope across VOICE and AUDIO so the same audio payload cannot be sent twice via both methods
        val scope = when (channel) {
            OutboundChannel.VOICE, OutboundChannel.AUDIO -> "AUDIO"
            OutboundChannel.MENU -> "MENU"
            OutboundChannel.TEXT -> "TEXT"
            OutboundChannel.PHOTO -> "PHOTO"
        }
        val hash = sha256Hex("$scope|${normalizeContent(contentFingerprint)}")
        return "$cleanChat:$scope:$hash"
    }

    fun evaluate(
        chatId: String,
        channel: OutboundChannel,
        contentFingerprint: String,
        menuTag: String? = null,
        targetMenuMessageId: Long? = null
    ): OutboundDecision {
        val cleanChat = chatId.trim()
        val now = clockMs()
        val key = buildKey(cleanChat, channel, contentFingerprint)

        synchronized(lock) {
            pruneExpiredLocked(now)

            if (key in inFlightKeys) {
                return OutboundDecision.SkipDuplicate(key = key, existingMessageId = 0L)
            }

            val existing = recentSends[key]
            if (existing != null && (now - existing.sentAtMs) < dedupeWindowMs) {
                return OutboundDecision.SkipDuplicate(key = key, existingMessageId = existing.messageId)
            }

            val effectiveMenuTag = menuTag?.trim()?.takeIf { it.isNotBlank() }
                ?: if (channel == OutboundChannel.MENU) "MENU" else null

            if (effectiveMenuTag != null) {
                val trackedMenu = lastMenuByChat[cleanChat]
                    ?.takeIf { (now - it.sentAtMs) < dedupeWindowMs && it.messageId > 0L }
                val editId = targetMenuMessageId?.takeIf { it > 0L } ?: trackedMenu?.messageId
                if (editId != null) {
                    inFlightKeys.add(key)
                    return OutboundDecision.EditExistingMenu(
                        key = key,
                        messageId = editId,
                        menuTag = effectiveMenuTag
                    )
                }
            }

            inFlightKeys.add(key)
            return OutboundDecision.AllowSend(key = key)
        }
    }

    fun commitSuccess(
        key: String,
        chatId: String,
        messageId: Long,
        menuTag: String? = null
    ) {
        val cleanChat = chatId.trim()
        val now = clockMs()
        synchronized(lock) {
            inFlightKeys.remove(key)
            recentSends[key] = SentRecord(
                messageId = messageId,
                sentAtMs = now,
                menuTag = menuTag
            )
            if (!menuTag.isNullOrBlank() && messageId > 0L) {
                lastMenuByChat[cleanChat] = MenuRecord(
                    messageId = messageId,
                    menuTag = menuTag,
                    sentAtMs = now
                )
            }
            pruneExpiredLocked(now)
        }
    }

    /**
     * Marks a key when an ambiguous failure occurred (e.g. network timeout after upload)
     * so the exact same payload is not blindly duplicated immediately.
     */
    fun commitUncertainSend(key: String) {
        val now = clockMs()
        synchronized(lock) {
            inFlightKeys.remove(key)
            recentSends[key] = SentRecord(
                messageId = 0L,
                sentAtMs = now,
                menuTag = null
            )
            pruneExpiredLocked(now)
        }
    }

    /**
     * Releases an in-flight key when the request definitively failed BEFORE delivery
     * (e.g. HTTP 400/401/403/404/415/429, DNS error, validation failure, or coroutine cancellation).
     */
    fun releaseOnDefinitiveFailure(key: String) {
        synchronized(lock) {
            inFlightKeys.remove(key)
        }
    }

    fun getLastMenuMessageId(chatId: String): Long? {
        val cleanChat = chatId.trim()
        val now = clockMs()
        synchronized(lock) {
            pruneExpiredLocked(now)
            return lastMenuByChat[cleanChat]?.messageId
        }
    }

    /**
     * Stage 11: Returns true ONLY if [replyKeyboardCanonicalJson] differs from the last
     * ReplyKeyboardMarkup already delivered to [chatId], preventing repetitive re-sends on every message.
     */
    fun shouldAttachReplyKeyboard(chatId: String, replyKeyboardCanonicalJson: String?): Boolean {
        val cleanChat = chatId.trim()
        val raw = replyKeyboardCanonicalJson?.trim().orEmpty()
        if (cleanChat.isEmpty() || raw.isEmpty()) return false
        val hash = sha256Hex(raw)
        synchronized(lock) {
            return lastReplyKeyboardHashByChat[cleanChat] != hash
        }
    }

    /**
     * Records that a ReplyKeyboardMarkup was successfully delivered to [chatId].
     */
    fun commitReplyKeyboardSent(chatId: String, replyKeyboardCanonicalJson: String?) {
        val cleanChat = chatId.trim()
        val raw = replyKeyboardCanonicalJson?.trim().orEmpty()
        if (cleanChat.isEmpty() || raw.isEmpty()) return
        val hash = sha256Hex(raw)
        synchronized(lock) {
            lastReplyKeyboardHashByChat[cleanChat] = hash
            while (lastReplyKeyboardHashByChat.size > maxEntries) {
                val eldest = lastReplyKeyboardHashByChat.keys.firstOrNull() ?: break
                lastReplyKeyboardHashByChat.remove(eldest)
            }
        }
    }

    /**
     * Forces the next eligible message to [chatId] (e.g. after /start) to deliver the persistent keyboard.
     */
    fun invalidateReplyKeyboard(chatId: String) {
        val cleanChat = chatId.trim()
        if (cleanChat.isEmpty()) return
        synchronized(lock) {
            lastReplyKeyboardHashByChat.remove(cleanChat)
        }
    }

    fun clear() {
        synchronized(lock) {
            recentSends.clear()
            lastMenuByChat.clear()
            lastReplyKeyboardHashByChat.clear()
            inFlightKeys.clear()
        }
    }

    private fun pruneExpiredLocked(now: Long) {
        val sendIter = recentSends.entries.iterator()
        while (sendIter.hasNext()) {
            val entry = sendIter.next()
            if ((now - entry.value.sentAtMs) >= dedupeWindowMs) {
                sendIter.remove()
            }
        }
        while (recentSends.size > maxEntries) {
            val eldestKey = recentSends.keys.firstOrNull() ?: break
            recentSends.remove(eldestKey)
        }

        val menuIter = lastMenuByChat.entries.iterator()
        while (menuIter.hasNext()) {
            val entry = menuIter.next()
            if ((now - entry.value.sentAtMs) >= dedupeWindowMs) {
                menuIter.remove()
            }
        }
        while (lastMenuByChat.size > maxEntries) {
            val eldestChat = lastMenuByChat.keys.firstOrNull() ?: break
            lastMenuByChat.remove(eldestChat)
        }
    }

    companion object {
        const val DEFAULT_DEDUPE_WINDOW_MS: Long = 10L * 60_000L

        fun normalizeContent(raw: String): String =
            raw.trim().replace(Regex("\\s+"), " ")

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val sb = StringBuilder(digest.size * 2)
            for (b in digest) {
                sb.append(HEX_CHARS[(b.toInt() ushr 4) and 0x0F])
                sb.append(HEX_CHARS[b.toInt() and 0x0F])
            }
            return sb.toString()
        }

        fun sha256Hex(text: String): String =
            sha256Hex(text.toByteArray(Charsets.UTF_8))

        private val HEX_CHARS = "0123456789abcdef".toCharArray()
    }
}
