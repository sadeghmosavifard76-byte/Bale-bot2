package com.example.service

import android.content.Context
import android.net.Uri
import com.example.data.model.BotContact
import com.example.data.model.BroadcastCampaign
import com.example.data.model.BroadcastStatus
import com.example.data.model.ContactSegment
import com.example.data.model.CrmCustomerThread
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleRateLimitException
import com.example.util.SecretMasker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class BroadcastRequest(
    val campaignId: String = UUID.randomUUID().toString(),
    val title: String,
    val messageText: String,
    val segmentLabel: String,
    val recipients: List<String>,
    val photoUri: Uri? = null,
    val photoUrl: String = "",
    val voiceFile: File? = null,
    val paymentUrl: String = "",
    val rateLimitDelayMs: Long = 500L
)

data class BroadcastEngineState(
    val running: Boolean = false,
    val paused: Boolean = false,
    val campaignId: String? = null,
    val title: String = "",
    val total: Int = 0,
    val sent: Int = 0,
    val failed: Int = 0,
    val rateLimitDelayMs: Long = 500L,
    val rateLimitHits: Int = 0,
    val lastNoteFa: String = "",
    val failureReasons: Map<String, String> = emptyMap()
) {
    val canResume: Boolean
        get() = paused && !running && (sent + failed) < total
}

data class BroadcastRunOutcome(
    val completed: Boolean,
    val paused: Boolean,
    val campaignLog: BroadcastCampaign?,
    val failureReasons: Map<String, String> = emptyMap()
)

object BroadcastRecipientResolver {
    fun normalizeSingleTarget(
        rawTarget: String,
        crmThreads: List<CrmCustomerThread>,
        contacts: List<BotContact> = emptyList()
    ): String {
        val cleaned = rawTarget.trim()
            .removePrefix("https://ble.ir/")
            .removePrefix("http://ble.ir/")
            .removePrefix("ble.ir/")
            .trimEnd('/')
        if (cleaned.isBlank()) return ""
        if (cleaned.startsWith("-") || cleaned.all(Char::isDigit)) return cleaned

        val handle = cleaned.removePrefix("@").trim()
        if (handle.isBlank()) return cleaned

        // Resolve private user @username to numeric chat_id from CRM threads (Bale requires numeric chat_id for users)
        val matchedThread = crmThreads.firstOrNull { thread ->
            thread.username.removePrefix("@").equals(handle, ignoreCase = true)
        }
        if (matchedThread != null && matchedThread.chatId.isNotBlank()) {
            return matchedThread.chatId.trim()
        }

        // Also check saved contacts if displayName or chatId matches
        val matchedContact = contacts.firstOrNull { contact ->
            contact.chatId.removePrefix("@").equals(handle, ignoreCase = true)
        }
        if (matchedContact != null && matchedContact.chatId.isNotBlank()) {
            return matchedContact.chatId.trim()
        }

        return if (cleaned.startsWith("@")) cleaned else "@$handle"
    }

    fun resolveRecipients(
        rawTargets: List<String>,
        crmThreads: List<CrmCustomerThread>,
        contacts: List<BotContact> = emptyList()
    ): List<String> = rawTargets
        .map { normalizeSingleTarget(it, crmThreads, contacts) }
        .filter { it.isNotBlank() }
        .distinct()
}

/**
 * Resumable, deduplicated, rate-limited Bulk Broadcast engine for Bale.
 * - Supports text, gallery/URL photo, recorded voice (AAC/M4A), and payment inline button.
 * - Strictly deduplicates recipients and tracks delivered IDs across Pause/Resume cycles.
 * - Honors configurable rateLimitDelayMs AND HTTP 429 `retry_after` responses.
 */
class BroadcastEngine(
    private val sender: suspend (chatId: String, request: BroadcastRequest) -> Result<Long>,
    private val delayFn: suspend (Long) -> Unit = { ms -> if (ms > 0L) delay(ms) }
) {
    private val _state = MutableStateFlow(BroadcastEngineState())
    val state: StateFlow<BroadcastEngineState> = _state.asStateFlow()

    private val pauseRequested = AtomicBoolean(false)
    private val cancelRequested = AtomicBoolean(false)

    private var activeRequest: BroadcastRequest? = null
    private var orderedUniqueRecipients: List<String> = emptyList()
    private val deliveredIds = linkedSetOf<String>()
    private val failedIds = linkedSetOf<String>()
    private val failureReasonsByRecipient = linkedMapOf<String, String>()
    private var nextIndex: Int = 0
    private var totalRateLimitHits: Int = 0

    fun requestPause() {
        if (_state.value.running) {
            pauseRequested.set(true)
            _state.value = _state.value.copy(
                lastNoteFa = "درخواست توقف موقت ثبت شد؛ پس از ارسال پیام فعلی متوقف می‌شود…"
            )
        }
    }

    fun requestCancel() {
        cancelRequested.set(true)
        pauseRequested.set(false)
    }

    fun resetSession() {
        pauseRequested.set(false)
        cancelRequested.set(false)
        activeRequest = null
        orderedUniqueRecipients = emptyList()
        deliveredIds.clear()
        failedIds.clear()
        failureReasonsByRecipient.clear()
        nextIndex = 0
        totalRateLimitHits = 0
        _state.value = BroadcastEngineState()
    }

    suspend fun startNewCampaign(request: BroadcastRequest): BroadcastRunOutcome {
        val uniqueRecipients = request.recipients
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        if (uniqueRecipients.isEmpty()) {
            _state.value = BroadcastEngineState(
                lastNoteFa = "هیچ گیرنده معتبری برای ارسال انبوه انتخاب نشده است."
            )
            return BroadcastRunOutcome(completed = true, paused = false, campaignLog = null)
        }

        pauseRequested.set(false)
        cancelRequested.set(false)
        activeRequest = request.copy(recipients = uniqueRecipients)
        orderedUniqueRecipients = uniqueRecipients
        deliveredIds.clear()
        failedIds.clear()
        failureReasonsByRecipient.clear()
        nextIndex = 0
        totalRateLimitHits = 0

        return runLoop()
    }

    suspend fun resumeCampaign(updatedRateLimitMs: Long? = null): BroadcastRunOutcome {
        val req = activeRequest ?: return BroadcastRunOutcome(completed = true, paused = false, campaignLog = null)
        if (updatedRateLimitMs != null) {
            activeRequest = req.copy(rateLimitDelayMs = updatedRateLimitMs.coerceAtLeast(0L))
        }
        pauseRequested.set(false)
        cancelRequested.set(false)
        return runLoop()
    }

    private suspend fun runLoop(): BroadcastRunOutcome {
        val req = activeRequest ?: return BroadcastRunOutcome(completed = true, paused = false, campaignLog = null)
        val total = orderedUniqueRecipients.size

        _state.value = BroadcastEngineState(
            running = true,
            paused = false,
            campaignId = req.campaignId,
            title = req.title,
            total = total,
            sent = deliveredIds.size,
            failed = failedIds.size,
            rateLimitDelayMs = req.rateLimitDelayMs,
            rateLimitHits = totalRateLimitHits,
            lastNoteFa = "در حال ارسال با نرخ کنترل‌شده (${req.rateLimitDelayMs} میلی‌ثانیه فاصله)…"
        )

        try {
            while (nextIndex < total) {
                if (cancelRequested.get()) {
                    return finalizeCampaign(req, cancelled = true)
                }
                if (pauseRequested.get()) {
                    _state.value = _state.value.copy(
                        running = false,
                        paused = true,
                        sent = deliveredIds.size,
                        failed = failedIds.size,
                        rateLimitHits = totalRateLimitHits,
                        lastNoteFa = "ارسال انبوه موقتاً متوقف شد (${deliveredIds.size} از $total ارسال‌شده). هر زمان خواستید ادامه دهید."
                    )
                    return BroadcastRunOutcome(completed = false, paused = true, campaignLog = null)
                }

                val chatId = orderedUniqueRecipients[nextIndex]
                // Strict duplicate prevention across pause/resume cycles
                if (chatId in deliveredIds) {
                    nextIndex++
                    continue
                }

                val sendOutcome = sendWith429Handling(chatId, req)
                if (sendOutcome.isSuccess) {
                    deliveredIds.add(chatId)
                    failedIds.remove(chatId)
                    failureReasonsByRecipient.remove(chatId)
                } else {
                    failedIds.add(chatId)
                    failureReasonsByRecipient[chatId] = SecretMasker.safeMessage(
                        sendOutcome.exceptionOrNull(),
                        "ارسال به این شناسه ناموفق بود"
                    )
                }
                nextIndex++

                _state.value = _state.value.copy(
                    running = true,
                    paused = false,
                    sent = deliveredIds.size,
                    failed = failedIds.size,
                    rateLimitHits = totalRateLimitHits,
                    failureReasons = failureReasonsByRecipient.toMap()
                )

                if (nextIndex < total && !pauseRequested.get() && !cancelRequested.get()) {
                    delayFn(req.rateLimitDelayMs)
                }
            }

            return finalizeCampaign(req, cancelled = false)
        } catch (e: CancellationException) {
            _state.value = _state.value.copy(
                running = false,
                paused = nextIndex < total,
                sent = deliveredIds.size,
                failed = failedIds.size,
                lastNoteFa = "ارسال انبوه متوقف شد."
            )
            throw e
        }
    }

    private suspend fun sendWith429Handling(chatId: String, req: BroadcastRequest): Result<Long> {
        var attempts = 0
        var lastResult: Result<Long> = Result.failure(IllegalStateException("ارسال ناموفق"))
        while (attempts <= MAX_429_RETRIES) {
            val res = sender(chatId, req)
            if (res.isSuccess) return res
            val err = res.exceptionOrNull()
            if (err is BaleRateLimitException && attempts < MAX_429_RETRIES) {
                totalRateLimitHits++
                val waitMs = maxOf(err.retryAfterSeconds * 1000L, req.rateLimitDelayMs).coerceAtMost(30_000L)
                _state.value = _state.value.copy(
                    rateLimitHits = totalRateLimitHits,
                    lastNoteFa = "محدودیت نرخ سرور بله (۴۲۹)؛ انتظار ${err.retryAfterSeconds} ثانیه (retry_after)…"
                )
                delayFn(waitMs)
                attempts++
                lastResult = res
            } else {
                return res
            }
        }
        return lastResult
    }

    private fun finalizeCampaign(req: BroadcastRequest, cancelled: Boolean): BroadcastRunOutcome {
        val total = orderedUniqueRecipients.size
        val delivered = deliveredIds.size
        val failed = if (cancelled) (total - delivered).coerceAtLeast(failedIds.size) else failedIds.size
        val status = when {
            delivered == total && total > 0 -> BroadcastStatus.SENT
            delivered > 0 -> BroadcastStatus.PARTIAL
            else -> BroadcastStatus.FAILED
        }
        val log = BroadcastCampaign(
            id = req.campaignId,
            title = req.title.ifBlank { "کمپین پیام انبوه بله" },
            messageText = req.messageText.ifBlank {
                when {
                    req.voiceFile != null -> "🎤 ارسال انبوه پیام صوتی"
                    req.photoUri != null || req.photoUrl.isNotBlank() -> "📷 ارسال تصویر محصول"
                    else -> "پیام انبوه"
                }
            },
            category = req.segmentLabel,
            hasPhoto = req.photoUri != null || req.photoUrl.isNotBlank(),
            photoLabel = when {
                req.voiceFile != null -> "🎤 ${req.voiceFile.name}"
                req.photoUri != null -> req.photoUri.lastPathSegment ?: "gallery_photo"
                else -> req.photoUrl.take(120)
            },
            paymentUrl = req.paymentUrl.trim(),
            recipientCount = total.toLong(),
            deliveredCount = delivered.toLong(),
            failedCount = failed.toLong(),
            status = status.name
        )

        val reasonsSnapshot = failureReasonsByRecipient.toMap()
        val firstReasonHint = reasonsSnapshot.entries.firstOrNull()?.let { (id, reason) ->
            " | علت ($id): $reason"
        }.orEmpty()
        val summaryNote = if (cancelled) {
            "ارسال انبوه لغو شد: $delivered موفق، $failed ارسال‌نشده/ناموفق.$firstReasonHint"
        } else {
            "ارسال انبوه تکمیل شد: $delivered موفق، $failed ناموفق از $total مخاطب.$firstReasonHint"
        }

        activeRequest = null
        orderedUniqueRecipients = emptyList()
        nextIndex = 0

        _state.value = BroadcastEngineState(
            running = false,
            paused = false,
            campaignId = null,
            title = req.title,
            total = total,
            sent = delivered,
            failed = failed,
            rateLimitDelayMs = req.rateLimitDelayMs,
            rateLimitHits = totalRateLimitHits,
            lastNoteFa = summaryNote,
            failureReasons = reasonsSnapshot
        )

        return BroadcastRunOutcome(
            completed = true,
            paused = false,
            campaignLog = log,
            failureReasons = reasonsSnapshot
        )
    }

    companion object {
        private const val MAX_429_RETRIES = 2

        fun createBaleSender(
            context: Context,
            baleService: BaleBotService,
            tokenProvider: () -> String
        ): suspend (String, BroadcastRequest) -> Result<Long> = { chatId, req ->
            val token = tokenProvider()
            if (token.isBlank()) {
                Result.failure(IllegalStateException("توکن ربات بله تنظیم نشده است."))
            } else {
                val buttonUrl = req.paymentUrl.trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }
                val buttonLabel = if (buttonUrl != null) "💳 مشاهده و پرداخت" else null
                try {
                    when {
                        req.voiceFile != null && req.voiceFile.exists() -> baleService.sendVoiceFile(
                            token = token,
                            chatId = chatId,
                            audioFile = req.voiceFile,
                            caption = req.messageText,
                            inlineButtonText = buttonLabel,
                            inlineButtonUrl = buttonUrl
                        )
                        req.photoUri != null -> baleService.sendPhotoByUri(
                            context = context,
                            token = token,
                            chatId = chatId,
                            photoUri = req.photoUri,
                            caption = req.messageText,
                            inlineButtonText = buttonLabel,
                            inlineButtonUrl = buttonUrl
                        )
                        req.photoUrl.isNotBlank() -> baleService.sendPhotoByUrl(
                            token = token,
                            chatId = chatId,
                            photoUrl = req.photoUrl,
                            caption = req.messageText,
                            inlineButtonText = buttonLabel,
                            inlineButtonUrl = buttonUrl
                        )
                        else -> baleService.sendMessage(
                            token = token,
                            chatId = chatId,
                            text = req.messageText,
                            inlineButtonText = buttonLabel,
                            inlineButtonUrl = buttonUrl
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(IllegalStateException(SecretMasker.safeMessage(e)))
                }
            }
        }
    }
}
