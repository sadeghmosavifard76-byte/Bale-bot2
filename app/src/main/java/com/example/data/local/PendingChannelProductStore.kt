package com.example.data.local

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.data.model.PendingChannelProduct
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private const val TAG = "PendingChannelStore"
private const val STORE_FILENAME = "pending_channel_products.json"
private const val SEEN_POSTS_LIMIT = 500

class PendingChannelProductStore(
    private val storageFile: File
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, STORE_FILENAME))

    private val lock = Any()
    private val _pendingProducts = MutableStateFlow<List<PendingChannelProduct>>(emptyList())
    val pendingProducts: StateFlow<List<PendingChannelProduct>> = _pendingProducts.asStateFlow()

    private val seenPostKeys = LinkedHashSet<String>()

    init {
        loadFromDisk()
    }

    fun hasSeenPost(channelId: String, messageId: Long): Boolean {
        if (channelId.isBlank() || messageId <= 0L) return false
        synchronized(lock) {
            return seenPostKeys.contains(postKey(channelId, messageId))
        }
    }

    fun markPostSeen(channelId: String, messageId: Long) {
        if (channelId.isBlank() || messageId <= 0L) return
        synchronized(lock) {
            seenPostKeys.add(postKey(channelId, messageId))
            trimSeenKeys()
            persistLocked()
        }
    }

    fun upsertPending(draft: PendingChannelProduct): Boolean {
        synchronized(lock) {
            val existing = _pendingProducts.value
            val isNew = existing.none { it.id == draft.id }
            val updated = listOf(draft) + existing.filterNot { it.id == draft.id }
            _pendingProducts.value = updated.sortedByDescending { it.capturedAtEpochMs }
            if (draft.sourceChannelId.isNotBlank() && draft.sourceMessageId > 0L) {
                seenPostKeys.add(postKey(draft.sourceChannelId, draft.sourceMessageId))
                trimSeenKeys()
            }
            persistLocked()
            return isNew
        }
    }

    fun removePending(draftId: String) {
        synchronized(lock) {
            val next = _pendingProducts.value.filterNot { it.id == draftId }
            if (next.size != _pendingProducts.value.size) {
                _pendingProducts.value = next
                persistLocked()
            }
        }
    }

    fun clearAllPending() {
        synchronized(lock) {
            _pendingProducts.value = emptyList()
            persistLocked()
        }
    }

    private fun postKey(channelId: String, messageId: Long): String = "${channelId.trim()}_$messageId"

    private fun trimSeenKeys() {
        while (seenPostKeys.size > SEEN_POSTS_LIMIT) {
            val first = seenPostKeys.firstOrNull() ?: break
            seenPostKeys.remove(first)
        }
    }

    private fun loadFromDisk() {
        synchronized(lock) {
            if (!storageFile.exists()) return
            runCatching {
                val raw = storageFile.readText(Charsets.UTF_8)
                if (raw.isBlank()) return
                val root = JSONObject(raw)
                val items = root.optJSONArray("items") ?: JSONArray()
                val loaded = mutableListOf<PendingChannelProduct>()
                for (i in 0 until items.length()) {
                    val obj = items.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    if (id.isBlank()) continue
                    loaded.add(
                        PendingChannelProduct(
                            id = id,
                            sourceChannelId = obj.optString("sourceChannelId", ""),
                            sourceChannelUsername = obj.optString("sourceChannelUsername", ""),
                            sourceChannelTitle = obj.optString("sourceChannelTitle", ""),
                            sourceMessageId = obj.optLong("sourceMessageId", 0L),
                            rawPostText = obj.optString("rawPostText", ""),
                            title = obj.optString("title", ""),
                            category = obj.optString("category", ""),
                            leatherType = obj.optString("leatherType", ""),
                            priceToman = obj.optLong("priceToman", 0L),
                            stockCount = obj.optLong("stockCount", 5L),
                            sizes = obj.optString("sizes", ""),
                            colors = obj.optString("colors", ""),
                            description = obj.optString("description", ""),
                            imageUrl = obj.optString("imageUrl", "").ifBlank { null },
                            paymentUrl = obj.optString("paymentUrl", "").ifBlank { null },
                            aiCompleted = obj.optBoolean("aiCompleted", false),
                            aiConfidence = obj.optInt("aiConfidence", 70),
                            aiNote = obj.optString("aiNote", ""),
                            capturedAtEpochMs = obj.optLong("capturedAtEpochMs", System.currentTimeMillis())
                        )
                    )
                }
                val seenArr = root.optJSONArray("seenKeys") ?: JSONArray()
                seenPostKeys.clear()
                for (i in 0 until seenArr.length()) {
                    val key = seenArr.optString(i, "")
                    if (key.isNotBlank()) seenPostKeys.add(key)
                }
                _pendingProducts.value = loaded.sortedByDescending { it.capturedAtEpochMs }
            }.onFailure { err ->
                if (BuildConfig.DEBUG) Log.w(TAG, "Failed to load pending channel drafts: ${err.message}")
            }
        }
    }

    private fun persistLocked() {
        runCatching {
            val items = JSONArray()
            _pendingProducts.value.forEach { d ->
                items.put(
                    JSONObject()
                        .put("id", d.id)
                        .put("sourceChannelId", d.sourceChannelId)
                        .put("sourceChannelUsername", d.sourceChannelUsername)
                        .put("sourceChannelTitle", d.sourceChannelTitle)
                        .put("sourceMessageId", d.sourceMessageId)
                        .put("rawPostText", d.rawPostText)
                        .put("title", d.title)
                        .put("category", d.category)
                        .put("leatherType", d.leatherType)
                        .put("priceToman", d.priceToman)
                        .put("stockCount", d.stockCount)
                        .put("sizes", d.sizes)
                        .put("colors", d.colors)
                        .put("description", d.description)
                        .put("imageUrl", d.imageUrl.orEmpty())
                        .put("paymentUrl", d.paymentUrl.orEmpty())
                        .put("aiCompleted", d.aiCompleted)
                        .put("aiConfidence", d.aiConfidence)
                        .put("aiNote", d.aiNote)
                        .put("capturedAtEpochMs", d.capturedAtEpochMs)
                )
            }
            val seenArr = JSONArray()
            seenPostKeys.forEach { seenArr.put(it) }

            val root = JSONObject()
                .put("items", items)
                .put("seenKeys", seenArr)

            val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(storageFile)) {
                storageFile.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure { err ->
            if (BuildConfig.DEBUG) Log.w(TAG, "Failed to persist pending channel drafts: ${err.message}")
        }
    }
}
