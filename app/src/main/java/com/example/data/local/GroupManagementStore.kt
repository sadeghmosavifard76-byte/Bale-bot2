package com.example.data.local

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.data.model.BaleMyChatMemberUpdate
import com.example.util.SecretMasker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private const val TAG = "GroupManagementStore"
private const val GROUP_STORE_FILENAME = "group_management_store.json"
private const val MAX_PENDING_LEARNINGS = 60

enum class GroupBotMode(val faLabel: String) {
    SELLER("فروشنده (پیش‌فرض)"),
    TEAM_ASSISTANT("دستیار تیم (مدیریتی)");

    companion object {
        fun fromRaw(raw: String?): GroupBotMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: SELLER
    }
}

/**
 * Per-group configuration controlled strictly by the app manager.
 * Defaults to [GroupBotMode.SELLER], `isAuthorizedTeamGroup = false`, and `conversationLearningEnabled = false`.
 */
data class GroupBotConfig(
    val chatId: String,
    val chatTitle: String = "",
    val chatType: String = "group",
    val botMemberStatus: String = "member", // "member", "administrator", "left", "kicked"
    val mode: GroupBotMode = GroupBotMode.SELLER,
    val isAuthorizedTeamGroup: Boolean = false,
    val conversationLearningEnabled: Boolean = false,
    val lastActivityEpochMs: Long = System.currentTimeMillis()
) {
    /**
     * Team Assistant mode is active ONLY when BOTH:
     * 1) the group is explicitly on the manager's authorized allowlist, AND
     * 2) its mode is set to [GroupBotMode.TEAM_ASSISTANT].
     */
    fun isEffectiveTeamAssistant(): Boolean =
        isAuthorizedTeamGroup && mode == GroupBotMode.TEAM_ASSISTANT

    fun canLearnFromConversation(): Boolean =
        isAuthorizedTeamGroup && conversationLearningEnabled
}

/**
 * Defined admin authorized to instruct or teach the bot in Bale groups.
 * Matches either numeric Bale user ID (`from.id`) or normalized `@username`.
 */
data class GroupAdminEntry(
    val id: String = UUID.randomUUID().toString().take(10),
    val identifier: String, // numeric user ID or @username
    val displayName: String = ""
) {
    fun normalizedIdentifier(): String = identifier.trim().removePrefix("@").lowercase()

    fun matches(senderUserId: String, senderUsername: String): Boolean {
        val target = normalizedIdentifier()
        if (target.isBlank()) return false
        val cleanUid = senderUserId.trim().lowercase()
        val cleanUser = senderUsername.trim().removePrefix("@").lowercase()
        return (cleanUid.isNotBlank() && cleanUid == target) ||
            (cleanUser.isNotBlank() && cleanUser == target)
    }
}

/**
 * PII-scrubbed candidate knowledge item extracted from an authorized group conversation.
 * NEVER written to `KnowledgeBaseStore` until the app manager explicitly approves it.
 */
data class PendingGroupLearning(
    val id: String = UUID.randomUUID().toString().take(12),
    val groupChatId: String,
    val groupTitle: String,
    val scrubbedTitle: String,
    val scrubbedContent: String,
    val keywords: String = "",
    val capturedAtEpochMs: Long = System.currentTimeMillis(),
    val status: String = STATUS_PENDING
) {
    companion object {
        const val STATUS_PENDING = "PENDING"
        const val STATUS_APPROVED = "APPROVED"
        const val STATUS_REJECTED = "REJECTED"
    }
}

/**
 * Atomic JSON store for:
 * 1) Per-group mode (`SELLER` vs `TEAM_ASSISTANT`), explicit manager allowlist, and learning opt-in switch.
 * 2) Defined group admins who can give instructions/teach the bot.
 * 3) Pending manager-approval queue for PII-scrubbed group conversation learnings.
 */
class GroupManagementStore(
    private val storageFile: File
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, GROUP_STORE_FILENAME))

    private val lock = Any()

    private val _groups = MutableStateFlow<List<GroupBotConfig>>(emptyList())
    val groups: StateFlow<List<GroupBotConfig>> = _groups.asStateFlow()

    private val _admins = MutableStateFlow<List<GroupAdminEntry>>(emptyList())
    val admins: StateFlow<List<GroupAdminEntry>> = _admins.asStateFlow()

    private val _pendingLearnings = MutableStateFlow<List<PendingGroupLearning>>(emptyList())
    val pendingLearnings: StateFlow<List<PendingGroupLearning>> = _pendingLearnings.asStateFlow()

    init {
        loadFromDisk()
    }

    fun getGroupConfig(chatId: String): GroupBotConfig? {
        val clean = chatId.trim()
        if (clean.isBlank()) return null
        synchronized(lock) {
            return _groups.value.firstOrNull { it.chatId == clean }
        }
    }

    fun recordMyChatMemberUpdate(update: BaleMyChatMemberUpdate) {
        if (!update.isGroupChat() || update.chatId.isBlank()) return
        synchronized(lock) {
            val cleanId = update.chatId.trim()
            val existing = _groups.value.firstOrNull { it.chatId == cleanId }
            val updated = if (existing != null) {
                existing.copy(
                    chatTitle = update.chatTitle.trim().ifBlank { existing.chatTitle },
                    chatType = update.chatType.trim().ifBlank { existing.chatType },
                    botMemberStatus = update.newStatus.trim().ifBlank { existing.botMemberStatus },
                    lastActivityEpochMs = System.currentTimeMillis()
                )
            } else {
                GroupBotConfig(
                    chatId = cleanId,
                    chatTitle = update.chatTitle.trim().ifBlank { "گروه $cleanId" },
                    chatType = update.chatType.trim().ifBlank { "group" },
                    botMemberStatus = update.newStatus.trim().ifBlank { "member" },
                    mode = GroupBotMode.SELLER,
                    isAuthorizedTeamGroup = false,
                    conversationLearningEnabled = false,
                    lastActivityEpochMs = System.currentTimeMillis()
                )
            }
            upsertGroupLocked(updated)
        }
    }

    fun recordGroupActivity(
        chatId: String,
        chatTitle: String,
        chatType: String
    ): GroupBotConfig {
        val cleanId = chatId.trim()
        synchronized(lock) {
            val existing = _groups.value.firstOrNull { it.chatId == cleanId }
            val updated = if (existing != null) {
                existing.copy(
                    chatTitle = chatTitle.trim().ifBlank { existing.chatTitle },
                    chatType = chatType.trim().ifBlank { existing.chatType },
                    lastActivityEpochMs = System.currentTimeMillis()
                )
            } else {
                GroupBotConfig(
                    chatId = cleanId,
                    chatTitle = chatTitle.trim().ifBlank { "گروه $cleanId" },
                    chatType = chatType.trim().ifBlank { "group" },
                    botMemberStatus = "member",
                    mode = GroupBotMode.SELLER,
                    isAuthorizedTeamGroup = false,
                    conversationLearningEnabled = false,
                    lastActivityEpochMs = System.currentTimeMillis()
                )
            }
            upsertGroupLocked(updated)
            return updated
        }
    }

    fun addOrUpdateGroupConfig(
        chatId: String,
        chatTitle: String = "",
        mode: GroupBotMode = GroupBotMode.SELLER,
        isAuthorizedTeamGroup: Boolean = false,
        conversationLearningEnabled: Boolean = false
    ): GroupBotConfig {
        val cleanId = chatId.trim()
        require(cleanId.isNotBlank()) { "شناسه گروه خالی است." }
        synchronized(lock) {
            val existing = _groups.value.firstOrNull { it.chatId == cleanId }
            // Security invariant: TEAM_ASSISTANT mode cannot be active without explicit allowlist authorization
            val safeAuthorized = isAuthorizedTeamGroup
            val safeMode = if (mode == GroupBotMode.TEAM_ASSISTANT && !safeAuthorized) {
                GroupBotMode.SELLER
            } else {
                mode
            }
            val safeLearning = conversationLearningEnabled && safeAuthorized
            val updated = (existing ?: GroupBotConfig(chatId = cleanId)).copy(
                chatTitle = chatTitle.trim().ifBlank { existing?.chatTitle ?: "گروه $cleanId" },
                mode = safeMode,
                isAuthorizedTeamGroup = safeAuthorized,
                conversationLearningEnabled = safeLearning,
                lastActivityEpochMs = System.currentTimeMillis()
            )
            upsertGroupLocked(updated)
            return updated
        }
    }

    fun setGroupModeAndAuthorization(
        chatId: String,
        mode: GroupBotMode,
        isAuthorizedTeamGroup: Boolean
    ) {
        synchronized(lock) {
            val existing = _groups.value.firstOrNull { it.chatId == chatId.trim() } ?: return
            val safeMode = if (mode == GroupBotMode.TEAM_ASSISTANT && !isAuthorizedTeamGroup) {
                GroupBotMode.SELLER
            } else {
                mode
            }
            val updated = existing.copy(
                mode = safeMode,
                isAuthorizedTeamGroup = isAuthorizedTeamGroup,
                conversationLearningEnabled = if (!isAuthorizedTeamGroup) false else existing.conversationLearningEnabled
            )
            upsertGroupLocked(updated)
        }
    }

    fun setGroupConversationLearning(chatId: String, enabled: Boolean) {
        synchronized(lock) {
            val existing = _groups.value.firstOrNull { it.chatId == chatId.trim() } ?: return
            val safeEnabled = enabled && existing.isAuthorizedTeamGroup
            upsertGroupLocked(existing.copy(conversationLearningEnabled = safeEnabled))
        }
    }

    fun removeGroup(chatId: String) {
        synchronized(lock) {
            _groups.value = _groups.value.filterNot { it.chatId == chatId.trim() }
            persistLocked()
        }
    }

    fun addAdmin(identifier: String, displayName: String = ""): GroupAdminEntry? {
        val clean = identifier.trim()
        if (clean.isBlank()) return null
        synchronized(lock) {
            val norm = clean.removePrefix("@").lowercase()
            val existing = _admins.value.firstOrNull { it.normalizedIdentifier() == norm }
            val entry = if (existing != null) {
                existing.copy(
                    identifier = clean,
                    displayName = displayName.trim().ifBlank { existing.displayName }
                )
            } else {
                GroupAdminEntry(
                    identifier = clean,
                    displayName = displayName.trim().ifBlank { clean }
                )
            }
            _admins.value = listOf(entry) + _admins.value.filterNot { it.normalizedIdentifier() == norm }
            persistLocked()
            return entry
        }
    }

    fun removeAdmin(adminId: String) {
        synchronized(lock) {
            _admins.value = _admins.value.filterNot { it.id == adminId }
            persistLocked()
        }
    }

    fun isDefinedAdmin(senderUserId: String, senderUsername: String): Boolean {
        synchronized(lock) {
            if (_admins.value.isEmpty()) return false
            return _admins.value.any { it.matches(senderUserId, senderUsername) }
        }
    }

    fun enqueuePendingLearning(draft: PendingGroupLearning): PendingGroupLearning {
        synchronized(lock) {
            val safe = draft.copy(
                groupTitle = SecretMasker.sanitizeText(draft.groupTitle.trim()).take(80),
                scrubbedTitle = SecretMasker.sanitizeText(draft.scrubbedTitle.trim()).take(100),
                scrubbedContent = SecretMasker.sanitizeText(draft.scrubbedContent.trim()).take(1200),
                keywords = SecretMasker.sanitizeText(draft.keywords.trim()).take(180)
            )
            // Deduplicate identical scrubbed content already pending for the same group
            val duplicate = _pendingLearnings.value.any {
                it.status == PendingGroupLearning.STATUS_PENDING &&
                    it.groupChatId == safe.groupChatId &&
                    it.scrubbedContent.equals(safe.scrubbedContent, ignoreCase = true)
            }
            if (duplicate) return safe
            _pendingLearnings.value = (listOf(safe) + _pendingLearnings.value).take(MAX_PENDING_LEARNINGS)
            persistLocked()
            return safe
        }
    }

    fun markLearningStatus(learningId: String, newStatus: String): PendingGroupLearning? {
        synchronized(lock) {
            var matched: PendingGroupLearning? = null
            _pendingLearnings.value = _pendingLearnings.value.map { item ->
                if (item.id == learningId) {
                    val updated = item.copy(status = newStatus)
                    matched = updated
                    updated
                } else {
                    item
                }
            }
            if (matched != null) persistLocked()
            return matched
        }
    }

    private fun upsertGroupLocked(config: GroupBotConfig) {
        _groups.value = (listOf(config) + _groups.value.filterNot { it.chatId == config.chatId })
            .sortedByDescending { it.lastActivityEpochMs }
        persistLocked()
    }

    private fun loadFromDisk() {
        synchronized(lock) {
            if (!storageFile.exists()) return
            runCatching {
                val raw = storageFile.readText(Charsets.UTF_8)
                if (raw.isBlank()) return
                val root = JSONObject(raw)

                val gArr = root.optJSONArray("groups") ?: JSONArray()
                val loadedGroups = mutableListOf<GroupBotConfig>()
                for (i in 0 until gArr.length()) {
                    val o = gArr.optJSONObject(i) ?: continue
                    val chatId = o.optString("chatId", "").trim()
                    if (chatId.isBlank()) continue
                    val authorized = o.optBoolean("isAuthorizedTeamGroup", false)
                    val parsedMode = GroupBotMode.fromRaw(o.optString("mode"))
                    loadedGroups.add(
                        GroupBotConfig(
                            chatId = chatId,
                            chatTitle = o.optString("chatTitle", ""),
                            chatType = o.optString("chatType", "group"),
                            botMemberStatus = o.optString("botMemberStatus", "member"),
                            mode = if (parsedMode == GroupBotMode.TEAM_ASSISTANT && !authorized) {
                                GroupBotMode.SELLER
                            } else {
                                parsedMode
                            },
                            isAuthorizedTeamGroup = authorized,
                            conversationLearningEnabled = o.optBoolean("conversationLearningEnabled", false) && authorized,
                            lastActivityEpochMs = o.optLong("lastActivityEpochMs", 0L)
                        )
                    )
                }
                _groups.value = loadedGroups

                val aArr = root.optJSONArray("admins") ?: JSONArray()
                val loadedAdmins = mutableListOf<GroupAdminEntry>()
                for (i in 0 until aArr.length()) {
                    val o = aArr.optJSONObject(i) ?: continue
                    val identifier = o.optString("identifier", "").trim()
                    if (identifier.isBlank()) continue
                    loadedAdmins.add(
                        GroupAdminEntry(
                            id = o.optString("id", "").ifBlank { UUID.randomUUID().toString().take(10) },
                            identifier = identifier,
                            displayName = o.optString("displayName", identifier)
                        )
                    )
                }
                _admins.value = loadedAdmins

                val lArr = root.optJSONArray("pendingLearnings") ?: JSONArray()
                val loadedLearnings = mutableListOf<PendingGroupLearning>()
                for (i in 0 until lArr.length()) {
                    val o = lArr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    if (id.isBlank()) continue
                    loadedLearnings.add(
                        PendingGroupLearning(
                            id = id,
                            groupChatId = o.optString("groupChatId", ""),
                            groupTitle = o.optString("groupTitle", ""),
                            scrubbedTitle = o.optString("scrubbedTitle", ""),
                            scrubbedContent = o.optString("scrubbedContent", ""),
                            keywords = o.optString("keywords", ""),
                            capturedAtEpochMs = o.optLong("capturedAtEpochMs", 0L),
                            status = o.optString("status", PendingGroupLearning.STATUS_PENDING)
                        )
                    )
                }
                _pendingLearnings.value = loadedLearnings.take(MAX_PENDING_LEARNINGS)
            }.onFailure { err ->
                if (BuildConfig.DEBUG) Log.w(TAG, "Failed to load group management store: ${err.message}")
            }
        }
    }

    private fun persistLocked() {
        runCatching {
            val gArr = JSONArray()
            _groups.value.forEach { g ->
                gArr.put(
                    JSONObject()
                        .put("chatId", g.chatId)
                        .put("chatTitle", g.chatTitle)
                        .put("chatType", g.chatType)
                        .put("botMemberStatus", g.botMemberStatus)
                        .put("mode", g.mode.name)
                        .put("isAuthorizedTeamGroup", g.isAuthorizedTeamGroup)
                        .put("conversationLearningEnabled", g.conversationLearningEnabled)
                        .put("lastActivityEpochMs", g.lastActivityEpochMs)
                )
            }
            val aArr = JSONArray()
            _admins.value.forEach { a ->
                aArr.put(
                    JSONObject()
                        .put("id", a.id)
                        .put("identifier", a.identifier)
                        .put("displayName", a.displayName)
                )
            }
            val lArr = JSONArray()
            _pendingLearnings.value.take(MAX_PENDING_LEARNINGS).forEach { l ->
                lArr.put(
                    JSONObject()
                        .put("id", l.id)
                        .put("groupChatId", l.groupChatId)
                        .put("groupTitle", l.groupTitle)
                        .put("scrubbedTitle", l.scrubbedTitle)
                        .put("scrubbedContent", l.scrubbedContent)
                        .put("keywords", l.keywords)
                        .put("capturedAtEpochMs", l.capturedAtEpochMs)
                        .put("status", l.status)
                )
            }
            val root = JSONObject()
                .put("groups", gArr)
                .put("admins", aArr)
                .put("pendingLearnings", lArr)

            val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(storageFile)) {
                storageFile.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure { err ->
            if (BuildConfig.DEBUG) Log.w(TAG, "Failed to persist group management store: ${err.message}")
        }
    }
}
