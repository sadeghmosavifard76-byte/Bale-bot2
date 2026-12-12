package com.example.ai

import com.example.data.local.KnowledgeBaseStore
import com.example.data.local.database.entities.KnowledgeFolderEntity
import com.example.data.local.database.entities.KnowledgeItemEntity
import org.json.JSONObject
import java.util.UUID

enum class KnowledgeIngestAction {
    CREATED_NEW,
    MERGED_DUPLICATE,
    UPDATED_CONTRADICTION
}

data class KnowledgeIngestOutcome(
    val action: KnowledgeIngestAction,
    val folder: KnowledgeFolderEntity,
    val item: KnowledgeItemEntity,
    val createdNewFolder: Boolean = false,
    val summaryFa: String
)

/**
 * Stage 9 Knowledge Organizer Engine:
 * - Classifies manager text or transcribed voice training into one of the 9 built-in folders
 *   (or creates a new custom folder if AI recommends one).
 * - Checks for CONTRADICTIONS FIRST (same topic with conflicting numbers/durations/policies) and
 *   updates the existing record with `version + 1` and new timestamp.
 * - Merges near-duplicate trainings cleanly without cluttering the knowledge base.
 */
class KnowledgeOrganizerEngine(
    private val store: KnowledgeBaseStore,
    private val aiRepository: LeatherAiRepository? = null
) {
    suspend fun ingestTraining(
        rawText: String,
        sourceType: String = KnowledgeItemEntity.SOURCE_TEXT,
        preferredFolderId: String? = null,
        aiConfig: AiRequestConfig? = null,
        nowMs: Long = System.currentTimeMillis()
    ): KnowledgeIngestOutcome {
        val cleanText = rawText.trim()
        require(cleanText.isNotEmpty()) { "متن آموزش خالی است." }

        val folders = store.ensureDefaultFolders(nowMs)
        val existingItems = store.getAllItemsOnce()

        // Try AI classification when configured, falling back seamlessly to deterministic organizer
        val aiOutcome = if (aiRepository != null && aiConfig != null && preferredFolderId.isNullOrBlank()) {
            runCatching {
                classifyWithAi(cleanText, folders, existingItems, aiConfig)
            }.getOrNull()
        } else null

        if (aiOutcome != null) {
            return applyAiClassification(
                ai = aiOutcome,
                cleanText = cleanText,
                sourceType = sourceType,
                folders = folders,
                existingItems = existingItems,
                nowMs = nowMs
            )
        }

        return organizeDeterministically(
            cleanText = cleanText,
            sourceType = sourceType,
            preferredFolderId = preferredFolderId,
            folders = folders,
            existingItems = existingItems,
            nowMs = nowMs
        )
    }

    private data class AiClassificationResult(
        val folderId: String?,
        val newFolderName: String?,
        val title: String,
        val cleanContent: String,
        val keywords: String,
        val action: KnowledgeIngestAction,
        val targetItemId: String?
    )

    private suspend fun classifyWithAi(
        cleanText: String,
        folders: List<KnowledgeFolderEntity>,
        existingItems: List<KnowledgeItemEntity>,
        aiConfig: AiRequestConfig
    ): AiClassificationResult? {
        val foldersPrompt = folders.joinToString("\n") { "- id=${it.id} | نام=${it.name} (${it.description})" }
        val existingPrompt = existingItems.take(25).joinToString("\n") {
            "- id=${it.id} | folder=${it.folderId} | v${it.version} | ${it.title}: ${it.content.take(140)}"
        }
        val prompt = """
            متن آموزش جدید مدیر فروشگاه چرم طبیعی را تحلیل کن و فقط JSON برگردان:
            آموزش جدید:
            "$cleanText"

            پوشه‌های موجود:
            $foldersPrompt

            آموزش‌های فعلی:
            ${existingPrompt.ifBlank { "(خالی)" }}

            خروجی دقیقاً یک JSON با این فیلدها باشد:
            {
              "folderId": "شناسه پوشه مناسب از لیست بالا یا null اگر پوشه جدید لازم است",
              "newFolderName": "نام پوشه جدید فارسی یا null",
              "title": "عنوان کوتاه و دقیق فارسی",
              "cleanContent": "متن تمیز و نهایی آموزش",
              "keywords": "کلمات کلیدی با کاما",
              "action": "CREATE | MERGE | UPDATE_CONTRADICTION",
              "targetItemId": "شناسه آیتم قبلی در صورت MERGE یا UPDATE_CONTRADICTION وگرنه null"
            }
        """.trimIndent()

        val raw = runCatching {
            aiRepository!!.generateStructuredJsonPrompt(
                prompt = "تو سازمان‌دهنده پایگاه دانش فروشگاه چرم طبیعی هستی. فقط JSON معتبر برگردان.\n\n$prompt",
                aiConfig = aiConfig
            )
        }.getOrNull() ?: return null

        val jsonStart = raw.indexOf('{')
        val jsonEnd = raw.lastIndexOf('}')
        if (jsonStart < 0 || jsonEnd <= jsonStart) return null
        val obj = JSONObject(raw.substring(jsonStart, jsonEnd + 1))

        val action = when (obj.optString("action").uppercase()) {
            "MERGE", "MERGED_DUPLICATE" -> KnowledgeIngestAction.MERGED_DUPLICATE
            "UPDATE_CONTRADICTION", "UPDATE" -> KnowledgeIngestAction.UPDATED_CONTRADICTION
            else -> KnowledgeIngestAction.CREATED_NEW
        }
        return AiClassificationResult(
            folderId = obj.optString("folderId").takeIf { it.isNotBlank() && it != "null" },
            newFolderName = obj.optString("newFolderName").takeIf { it.isNotBlank() && it != "null" },
            title = obj.optString("title").trim().ifBlank { deriveTitle(cleanText) },
            cleanContent = obj.optString("cleanContent").trim().ifBlank { cleanText },
            keywords = obj.optString("keywords").trim().ifBlank { extractKeywords(cleanText) },
            action = action,
            targetItemId = obj.optString("targetItemId").takeIf { it.isNotBlank() && it != "null" }
        )
    }

    private suspend fun applyAiClassification(
        ai: AiClassificationResult,
        cleanText: String,
        sourceType: String,
        folders: List<KnowledgeFolderEntity>,
        existingItems: List<KnowledgeItemEntity>,
        nowMs: Long
    ): KnowledgeIngestOutcome {
        var createdFolder = false
        val targetFolder = when {
            !ai.folderId.isNullOrBlank() && folders.any { it.id == ai.folderId } ->
                folders.first { it.id == ai.folderId }
            !ai.newFolderName.isNullOrBlank() -> {
                createdFolder = folders.none { it.name.equals(ai.newFolderName, ignoreCase = true) }
                store.createOrFindFolder(ai.newFolderName, nowMs = nowMs)
            }
            else -> {
                val fallbackId = KnowledgeFolderEntity.mapCategoryToDefaultFolderId(cleanText)
                folders.firstOrNull { it.id == fallbackId } ?: folders.first()
            }
        }

        val targetExisting = ai.targetItemId?.let { id -> existingItems.firstOrNull { it.id == id } }
        return if (targetExisting != null && ai.action != KnowledgeIngestAction.CREATED_NEW) {
            val updated = targetExisting.copy(
                folderId = targetFolder.id,
                title = ai.title.ifBlank { targetExisting.title },
                content = ai.cleanContent,
                keywords = mergeKeywords(targetExisting.keywords, ai.keywords),
                sourceType = sourceType,
                version = targetExisting.version + 1,
                enabled = true,
                updatedAtEpochMs = nowMs
            )
            store.upsertItem(updated)
            val label = if (ai.action == KnowledgeIngestAction.UPDATED_CONTRADICTION) {
                "اطلاعات قبلی در پوشه «${targetFolder.name}» با نسخه جدید (v${updated.version}) جایگزین شد."
            } else {
                "آموزش تکراری در پوشه «${targetFolder.name}» ادغام شد (نسخه v${updated.version})."
            }
            KnowledgeIngestOutcome(
                action = ai.action,
                folder = targetFolder,
                item = updated,
                createdNewFolder = createdFolder,
                summaryFa = label
            )
        } else {
            val created = KnowledgeItemEntity(
                id = "kb_${UUID.randomUUID().toString().take(10)}",
                folderId = targetFolder.id,
                title = ai.title,
                content = ai.cleanContent,
                keywords = ai.keywords,
                sourceType = sourceType,
                version = 1,
                enabled = true,
                createdAtEpochMs = nowMs,
                updatedAtEpochMs = nowMs
            )
            store.upsertItem(created)
            KnowledgeIngestOutcome(
                action = KnowledgeIngestAction.CREATED_NEW,
                folder = targetFolder,
                item = created,
                createdNewFolder = createdFolder,
                summaryFa = "آموزش جدید در پوشه «${targetFolder.name}» ثبت شد (v1)."
            )
        }
    }

    internal suspend fun organizeDeterministically(
        cleanText: String,
        sourceType: String,
        preferredFolderId: String?,
        folders: List<KnowledgeFolderEntity>,
        existingItems: List<KnowledgeItemEntity>,
        nowMs: Long
    ): KnowledgeIngestOutcome {
        val folderId = preferredFolderId?.takeIf { id -> folders.any { it.id == id } }
            ?: KnowledgeFolderEntity.mapCategoryToDefaultFolderId(cleanText)
        val targetFolder = folders.firstOrNull { it.id == folderId } ?: folders.first()

        val incomingTokens = tokenize(cleanText)
        val incomingNumbers = extractNumbers(cleanText)
        val sameFolderItems = existingItems.filter { it.folderId == targetFolder.id }

        var bestCandidate: Pair<KnowledgeItemEntity, Double>? = null
        for (existing in sameFolderItems) {
            val existingTokens = tokenize("${existing.title} ${existing.content}")
            val jaccard = jaccardSimilarity(incomingTokens, existingTokens)
            if (bestCandidate == null || jaccard > bestCandidate.second) {
                bestCandidate = existing to jaccard
            }
        }

        val candidate = bestCandidate?.first
        val similarity = bestCandidate?.second ?: 0.0

        // CRITICAL: Check contradictions BEFORE duplicate merge so conflicting updated facts
        // (e.g., warranty changing from "۶ ماه" to "۱۸ ماه") trigger UPDATED_CONTRADICTION!
        if (candidate != null && similarity >= 0.30 && hasContradiction(candidate.content, cleanText, incomingNumbers)) {
            val updated = candidate.copy(
                content = cleanText,
                keywords = mergeKeywords(candidate.keywords, extractKeywords(cleanText)),
                sourceType = sourceType,
                version = candidate.version + 1,
                enabled = true,
                updatedAtEpochMs = nowMs
            )
            store.upsertItem(updated)
            return KnowledgeIngestOutcome(
                action = KnowledgeIngestAction.UPDATED_CONTRADICTION,
                folder = targetFolder,
                item = updated,
                summaryFa = "اطلاعات متناقض در پوشه «${targetFolder.name}» با نسخه جدید v${updated.version} به‌روزرسانی شد."
            )
        }

        if (candidate != null && similarity >= 0.65) {
            val mergedContent = if (cleanText.length > candidate.content.length && !candidate.content.contains(cleanText)) {
                cleanText
            } else {
                candidate.content
            }
            val updated = candidate.copy(
                content = mergedContent,
                keywords = mergeKeywords(candidate.keywords, extractKeywords(cleanText)),
                sourceType = sourceType,
                version = candidate.version + 1,
                enabled = true,
                updatedAtEpochMs = nowMs
            )
            store.upsertItem(updated)
            return KnowledgeIngestOutcome(
                action = KnowledgeIngestAction.MERGED_DUPLICATE,
                folder = targetFolder,
                item = updated,
                summaryFa = "آموزش تکراری در پوشه «${targetFolder.name}» ادغام شد (نسخه v${updated.version})."
            )
        }

        val created = KnowledgeItemEntity(
            id = "kb_${UUID.randomUUID().toString().take(10)}",
            folderId = targetFolder.id,
            title = deriveTitle(cleanText),
            content = cleanText,
            keywords = extractKeywords(cleanText),
            sourceType = sourceType,
            version = 1,
            enabled = true,
            createdAtEpochMs = nowMs,
            updatedAtEpochMs = nowMs
        )
        store.upsertItem(created)
        return KnowledgeIngestOutcome(
            action = KnowledgeIngestAction.CREATED_NEW,
            folder = targetFolder,
            item = created,
            summaryFa = "آموزش جدید در پوشه «${targetFolder.name}» ثبت شد (v1)."
        )
    }

    private fun hasContradiction(oldContent: String, newContent: String, newNumbers: Set<String>): Boolean {
        val oldNumbers = extractNumbers(oldContent)
        if (oldNumbers.isNotEmpty() && newNumbers.isNotEmpty() && oldNumbers != newNumbers) {
            return true
        }
        val oldNorm = CustomerIntentAnalyzer.normalizePersian(oldContent)
        val newNorm = CustomerIntentAnalyzer.normalizePersian(newContent)
        val oldHasNeg = "نداریم" in oldNorm || "ندارد" in oldNorm || "رایگان نیست" in oldNorm || "ممنوع" in oldNorm
        val newHasNeg = "نداریم" in newNorm || "ندارد" in newNorm || "رایگان نیست" in newNorm || "ممنوع" in newNorm
        val oldHasFree = "رایگان" in oldNorm && !oldHasNeg
        val newHasFree = "رایگان" in newNorm && !newHasNeg
        return (oldHasNeg != newHasNeg) || (oldHasFree != newHasFree)
    }

    private fun extractNumbers(text: String): Set<String> {
        val ascii = text
            .replace('۰', '0').replace('۱', '1').replace('۲', '2').replace('۳', '3').replace('۴', '4')
            .replace('۵', '5').replace('۶', '6').replace('۷', '7').replace('۸', '8').replace('۹', '9')
            .replace('٠', '0').replace('١', '1').replace('٢', '2').replace('٣', '3').replace('٤', '4')
            .replace('٥', '5').replace('٦', '6').replace('٧', '7').replace('٨', '8').replace('٩', '9')
        return Regex("\\d+").findAll(ascii).map { it.value }.toSet()
    }

    private fun tokenize(text: String): Set<String> =
        CustomerIntentAnalyzer.normalizePersian(text)
            .split(" ", "،", ",", ".", "؟", "?", "!", ":", ";", "-", "_", "\n", "(", ")")
            .map { it.trim() }
            .filter { it.length >= 2 }
            .toSet()

    private fun jaccardSimilarity(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val inter = a.intersect(b).size.toDouble()
        val union = a.union(b).size.toDouble()
        return if (union == 0.0) 0.0 else inter / union
    }

    private fun deriveTitle(cleanText: String): String {
        val firstLine = cleanText.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        return if (firstLine.length <= 42) firstLine else firstLine.take(40).trimEnd() + "…"
    }

    private fun extractKeywords(text: String): String =
        tokenize(text).take(8).joinToString("، ")

    private fun mergeKeywords(oldKw: String, newKw: String): String =
        (oldKw.split(",", "،") + newKw.split(",", "،"))
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinct()
            .take(12)
            .joinToString("، ")
}
