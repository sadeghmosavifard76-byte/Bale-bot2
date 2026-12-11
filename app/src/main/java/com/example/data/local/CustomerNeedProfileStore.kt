package com.example.data.local

import com.example.data.local.database.dao.CustomerNeedProfileDao
import com.example.data.local.database.entities.CustomerNeedProfileEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.util.concurrent.ConcurrentHashMap

/**
 * Room-backed store (with clean in-memory fallback for JVM unit tests) for [CustomerNeedProfileEntity].
 * Preserves per-field provenance (source + updatedAtEpochMs) on every update and never overwrites
 * a previously known field with blank text unless explicitly edited in the CRM panel.
 */
class CustomerNeedProfileStore(
    private val dao: CustomerNeedProfileDao? = null
) {
    private val inMemory = ConcurrentHashMap<String, CustomerNeedProfileEntity>()
    private val inMemoryFlow = MutableStateFlow<Map<String, CustomerNeedProfileEntity>>(emptyMap())

    fun observeAllAsMap(): Flow<Map<String, CustomerNeedProfileEntity>> =
        dao?.observeAll()?.map { list -> list.associateBy { it.chatId } }
            ?: inMemoryFlow

    suspend fun get(chatId: String): CustomerNeedProfileEntity {
        val clean = chatId.trim()
        if (clean.isEmpty()) return CustomerNeedProfileEntity(chatId = "")
        val fromDb = runCatching { dao?.getByChatId(clean) }.getOrNull()
        if (fromDb != null) {
            inMemory[clean] = fromDb
            return fromDb
        }
        return inMemory[clean] ?: CustomerNeedProfileEntity(chatId = clean)
    }

    suspend fun save(profile: CustomerNeedProfileEntity): CustomerNeedProfileEntity {
        val clean = profile.chatId.trim()
        if (clean.isEmpty()) return profile
        val normalized = profile.copy(chatId = clean)
        inMemory[clean] = normalized
        inMemoryFlow.value = inMemory.toMap()
        runCatching { dao?.upsert(normalized) }
        return normalized
    }

    /**
     * Merges a manual edit from the CRM manager panel: every field whose value changed
     * gets stamped with [CustomerNeedProfileEntity.SOURCE_CRM_MANUAL] and [nowMs].
     * Unchanged fields keep their original source and timestamp.
     */
    suspend fun saveManualCrmEdit(
        chatId: String,
        recipient: String,
        consumerGender: String,
        ageGroup: String,
        productType: String,
        usage: String,
        priority: String,
        colorAndMatching: String,
        sizeAndFootWidth: String,
        carrySize: String,
        budget: String,
        neededBy: String,
        nowMs: Long = System.currentTimeMillis()
    ): CustomerNeedProfileEntity {
        val prev = get(chatId)
        val manualSrc = CustomerNeedProfileEntity.SOURCE_CRM_MANUAL

        fun pick(newRaw: String, oldVal: String, oldSrc: String, oldTs: Long): Triple<String, String, Long> {
            val clean = newRaw.trim()
            return when {
                clean == oldVal.trim() -> Triple(oldVal, oldSrc, oldTs)
                clean.isEmpty() -> Triple("", "", 0L)
                else -> Triple(clean, manualSrc, nowMs)
            }
        }

        val (rVal, rSrc, rTs) = pick(recipient, prev.recipient, prev.recipientSource, prev.recipientUpdatedAt)
        val (gVal, gSrc, gTs) = pick(consumerGender, prev.consumerGender, prev.consumerGenderSource, prev.consumerGenderUpdatedAt)
        val (aVal, aSrc, aTs) = pick(ageGroup, prev.ageGroup, prev.ageGroupSource, prev.ageGroupUpdatedAt)
        val (pVal, pSrc, pTs) = pick(productType, prev.productType, prev.productTypeSource, prev.productTypeUpdatedAt)
        val (uVal, uSrc, uTs) = pick(usage, prev.usage, prev.usageSource, prev.usageUpdatedAt)
        val (prVal, prSrc, prTs) = pick(priority, prev.priority, prev.prioritySource, prev.priorityUpdatedAt)
        val (cVal, cSrc, cTs) = pick(colorAndMatching, prev.colorAndMatching, prev.colorAndMatchingSource, prev.colorAndMatchingUpdatedAt)
        val (sVal, sSrc, sTs) = pick(sizeAndFootWidth, prev.sizeAndFootWidth, prev.sizeAndFootWidthSource, prev.sizeAndFootWidthUpdatedAt)
        val (csVal, csSrc, csTs) = pick(carrySize, prev.carrySize, prev.carrySizeSource, prev.carrySizeUpdatedAt)
        val (bVal, bSrc, bTs) = pick(budget, prev.budget, prev.budgetSource, prev.budgetUpdatedAt)
        val (nVal, nSrc, nTs) = pick(neededBy, prev.neededBy, prev.neededBySource, prev.neededByUpdatedAt)

        val updated = prev.copy(
            chatId = chatId.trim(),
            recipient = rVal, recipientSource = rSrc, recipientUpdatedAt = rTs,
            consumerGender = gVal, consumerGenderSource = gSrc, consumerGenderUpdatedAt = gTs,
            ageGroup = aVal, ageGroupSource = aSrc, ageGroupUpdatedAt = aTs,
            productType = pVal, productTypeSource = pSrc, productTypeUpdatedAt = pTs,
            usage = uVal, usageSource = uSrc, usageUpdatedAt = uTs,
            priority = prVal, prioritySource = prSrc, priorityUpdatedAt = prTs,
            colorAndMatching = cVal, colorAndMatchingSource = cSrc, colorAndMatchingUpdatedAt = cTs,
            sizeAndFootWidth = sVal, sizeAndFootWidthSource = sSrc, sizeAndFootWidthUpdatedAt = sTs,
            carrySize = csVal, carrySizeSource = csSrc, carrySizeUpdatedAt = csTs,
            budget = bVal, budgetSource = bSrc, budgetUpdatedAt = bTs,
            neededBy = nVal, neededBySource = nSrc, neededByUpdatedAt = nTs,
            updatedAtEpochMs = nowMs
        )
        return save(updated)
    }

    companion object {
        /**
         * Formats the known customer needs profile for inclusion in the AI prompt so the AI
         * never re-asks already-captured needs and tailors every recommendation to this customer.
         */
        fun formatForPrompt(profile: CustomerNeedProfileEntity?): String {
            if (profile == null || !profile.hasAnyNeedField()) return ""
            return buildString {
                if (profile.recipient.isNotBlank()) appendLine("- خرید برای: ${profile.recipient}")
                if (profile.consumerGender.isNotBlank()) appendLine("- جنسیت مصرف‌کننده: ${profile.consumerGender}")
                if (profile.ageGroup.isNotBlank()) appendLine("- رده سنی: ${profile.ageGroup}")
                if (profile.productType.isNotBlank()) appendLine("- نوع محصول مدنظر: ${profile.productType}")
                if (profile.usage.isNotBlank()) appendLine("- کاربرد اصلی: ${profile.usage}")
                if (profile.priority.isNotBlank()) appendLine("- اولویت مهم مشتری: ${profile.priority}")
                if (profile.colorAndMatching.isNotBlank()) appendLine("- رنگ و ست دلخواه: ${profile.colorAndMatching}")
                if (profile.sizeAndFootWidth.isNotBlank()) appendLine("- سایز / فرم پا: ${profile.sizeAndFootWidth}")
                if (profile.carrySize.isNotBlank()) appendLine("- اندازه وسایل / لپ‌تاپ: ${profile.carrySize}")
                if (profile.budget.isNotBlank()) appendLine("- بودجه مدنظر: ${profile.budget}")
                if (profile.neededBy.isNotBlank()) appendLine("- زمان نیاز: ${profile.neededBy}")
            }.trim()
        }
    }
}
