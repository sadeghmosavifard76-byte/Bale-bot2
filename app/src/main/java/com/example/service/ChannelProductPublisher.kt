package com.example.service

import android.content.Context
import android.net.Uri
import com.example.ai.ChannelProductAiExtractor
import com.example.data.local.ChannelPublishLogEntry
import com.example.data.local.ChannelPublishStore
import com.example.data.local.ScheduledChannelPost
import com.example.data.model.BotSettings
import com.example.data.model.LeatherProduct
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleFileReference
import com.example.data.remote.ChannelPostButtonSpec
import com.example.data.remote.ChannelPostTemplateConfig
import com.example.data.remote.OutboundChannel
import com.example.data.remote.OutboundDecision
import com.example.data.remote.OutboundGuard
import com.example.util.SecretMasker
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.io.File
import java.net.SocketTimeoutException

data class ChannelPublishOutcome(
    val success: Boolean,
    val messageId: Long = 0L,
    val skippedAsDuplicate: Boolean = false,
    val normalizedChannel: String = "",
    val messageFa: String
)

/**
 * Controlled product publisher for Bale channels.
 *
 * Guarantees:
 * 1. Every publish (manual preview confirm, scheduled job, or opt-in auto-publish)
 *    passes through [OutboundGuard] so duplicate posts are never sent.
 * 2. Inline glass buttons (Order, Ask Bot, Catalog) follow the configurable template
 *    (editable label, count, and order).
 * 3. Every attempt (success, duplicate skip, or failure) is persisted in [ChannelPublishStore]
 *    with channel target, timestamp, and Persian detail for the manager panel.
 */
class ChannelProductPublisher(
    private val appContext: Context?,
    private val baleService: BaleBotService,
    private val outboundGuard: OutboundGuard,
    private val publishStore: ChannelPublishStore
) {

    suspend fun publishProductPost(
        product: LeatherProduct,
        channelTarget: String,
        captionText: String,
        buttons: List<ChannelPostButtonSpec>,
        settings: BotSettings,
        isScheduledRun: Boolean = false,
        isAutoPublish: Boolean = false
    ): ChannelPublishOutcome {
        val cleanToken = settings.botToken.trim()
        val normalizedChannel = ChannelProductAiExtractor.normalizeChannelIdentifierForApi(channelTarget)
        val trimmedCaption = captionText.trim().ifBlank {
            ChannelPostTemplateConfig.buildDefaultPostText(product, settings.shopName)
        }

        if (cleanToken.isBlank()) {
            val msg = "توکن ربات بله تنظیم نشده است."
            publishStore.recordPublishResult(
                ChannelPublishLogEntry(
                    channelTarget = normalizedChannel.ifBlank { channelTarget.trim().ifBlank { "نامشخص" } },
                    productId = product.id,
                    productTitle = product.title,
                    success = false,
                    isScheduledRun = isScheduledRun,
                    isAutoPublish = isAutoPublish,
                    detailFa = msg
                )
            )
            return ChannelPublishOutcome(
                success = false,
                normalizedChannel = normalizedChannel,
                messageFa = msg
            )
        }

        if (normalizedChannel.isBlank()) {
            val msg = "شناسه یا آیدی کانال مقصد مشخص نشده است."
            publishStore.recordPublishResult(
                ChannelPublishLogEntry(
                    channelTarget = "نامشخص",
                    productId = product.id,
                    productTitle = product.title,
                    success = false,
                    isScheduledRun = isScheduledRun,
                    isAutoPublish = isAutoPublish,
                    detailFa = msg
                )
            )
            return ChannelPublishOutcome(
                success = false,
                normalizedChannel = normalizedChannel,
                messageFa = msg
            )
        }

        val template = ChannelPostTemplateConfig(
            autoPublishNewProductsEnabled = settings.autoPublishChannelProductsEnabled,
            defaultTargetChannel = normalizedChannel,
            buttons = buttons
        )
        val replyMarkup: JSONObject? = template.buildChannelPostInlineKeyboard(
            product = product,
            botUsername = settings.botUsername
        )

        val safePhotoRef = BaleFileReference.stripTokenToFilePath(product.imageUrl).orEmpty()
        val guardFingerprint = buildString {
            append("ch_pub|")
            append(product.id.trim())
            append("|")
            append(safePhotoRef)
            append("|")
            append(trimmedCaption)
            append("|")
            append(replyMarkup?.toString().orEmpty())
        }

        var guardKey: String? = null
        var committed = false

        try {
            when (val decision = outboundGuard.evaluate(normalizedChannel, OutboundChannel.TEXT, guardFingerprint)) {
                is OutboundDecision.SkipDuplicate -> {
                    val dupMsg = if (decision.existingMessageId > 0L) {
                        "ارسال تکراری مسدود شد (OutboundGuard — پیام #${decision.existingMessageId} قبلاً ارسال شده است)."
                    } else {
                        "ارسال تکراری مسدود شد (OutboundGuard — این پست اخیراً در حال ارسال یا منتشرشده است)."
                    }
                    publishStore.recordPublishResult(
                        ChannelPublishLogEntry(
                            channelTarget = normalizedChannel,
                            productId = product.id,
                            productTitle = product.title,
                            success = true,
                            messageId = decision.existingMessageId,
                            skippedAsDuplicate = true,
                            isScheduledRun = isScheduledRun,
                            isAutoPublish = isAutoPublish,
                            detailFa = dupMsg
                        )
                    )
                    committed = true
                    return ChannelPublishOutcome(
                        success = true,
                        messageId = decision.existingMessageId,
                        skippedAsDuplicate = true,
                        normalizedChannel = normalizedChannel,
                        messageFa = dupMsg
                    )
                }
                is OutboundDecision.AllowSend -> guardKey = decision.key
                is OutboundDecision.EditExistingMenu -> guardKey = decision.key
            }

            val sendResult = dispatchToChannel(
                token = cleanToken,
                channelId = normalizedChannel,
                photoSource = product.imageUrl?.trim().orEmpty(),
                captionText = trimmedCaption,
                productTitle = product.title,
                replyMarkup = replyMarkup
            )

            return sendResult.fold(
                onSuccess = { messageId ->
                    guardKey?.let { outboundGuard.commitSuccess(it, normalizedChannel, messageId) }
                    committed = true
                    val modeTag = when {
                        isScheduledRun -> " (زمان‌بندی‌شده)"
                        isAutoPublish -> " (خودکار)"
                        else -> ""
                    }
                    val okMsg = "پست$modeTag با موفقیت در کانال $normalizedChannel منتشر شد (پیام #$messageId)."
                    publishStore.recordPublishResult(
                        ChannelPublishLogEntry(
                            channelTarget = normalizedChannel,
                            productId = product.id,
                            productTitle = product.title,
                            success = true,
                            messageId = messageId,
                            skippedAsDuplicate = false,
                            isScheduledRun = isScheduledRun,
                            isAutoPublish = isAutoPublish,
                            detailFa = okMsg
                        )
                    )
                    ChannelPublishOutcome(
                        success = true,
                        messageId = messageId,
                        skippedAsDuplicate = false,
                        normalizedChannel = normalizedChannel,
                        messageFa = okMsg
                    )
                },
                onFailure = { err ->
                    guardKey?.let { key ->
                        if (err is SocketTimeoutException) {
                            outboundGuard.commitUncertainSend(key)
                        } else {
                            outboundGuard.releaseOnDefinitiveFailure(key)
                        }
                    }
                    committed = true
                    val failMsg = SecretMasker.safeMessage(err, "خطا در ارسال پست به کانال")
                    publishStore.recordPublishResult(
                        ChannelPublishLogEntry(
                            channelTarget = normalizedChannel,
                            productId = product.id,
                            productTitle = product.title,
                            success = false,
                            messageId = 0L,
                            skippedAsDuplicate = false,
                            isScheduledRun = isScheduledRun,
                            isAutoPublish = isAutoPublish,
                            detailFa = failMsg
                        )
                    )
                    ChannelPublishOutcome(
                        success = false,
                        normalizedChannel = normalizedChannel,
                        messageFa = failMsg
                    )
                }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            guardKey?.let { outboundGuard.releaseOnDefinitiveFailure(it) }
            committed = true
            val failMsg = SecretMasker.safeMessage(e, "خطای غیرمنتظره در ارسال به کانال")
            publishStore.recordPublishResult(
                ChannelPublishLogEntry(
                    channelTarget = normalizedChannel,
                    productId = product.id,
                    productTitle = product.title,
                    success = false,
                    isScheduledRun = isScheduledRun,
                    isAutoPublish = isAutoPublish,
                    detailFa = failMsg
                )
            )
            return ChannelPublishOutcome(
                success = false,
                normalizedChannel = normalizedChannel,
                messageFa = failMsg
            )
        } finally {
            if (!committed) {
                guardKey?.let { outboundGuard.releaseOnDefinitiveFailure(it) }
            }
        }
    }

    suspend fun executeScheduledPost(
        scheduled: ScheduledChannelPost,
        settings: BotSettings
    ): ChannelPublishOutcome {
        val syntheticProduct = LeatherProduct(
            id = scheduled.productId,
            title = scheduled.productTitle,
            priceToman = scheduled.priceToman,
            imageUrl = scheduled.imageUrl
        )
        val buttons = ChannelPostTemplateConfig.parseButtonsJson(scheduled.buttonsJson)
        val outcome = publishProductPost(
            product = syntheticProduct,
            channelTarget = scheduled.channelTarget,
            captionText = scheduled.captionText,
            buttons = buttons,
            settings = settings,
            isScheduledRun = true,
            isAutoPublish = false
        )
        publishStore.updateScheduledStatus(
            postId = scheduled.id,
            newStatus = if (outcome.success) ScheduledChannelPost.STATUS_SENT else ScheduledChannelPost.STATUS_FAILED
        )
        return outcome
    }

    private suspend fun dispatchToChannel(
        token: String,
        channelId: String,
        photoSource: String,
        captionText: String,
        productTitle: String,
        replyMarkup: JSONObject?
    ): Result<Long> {
        val resolvedPhoto = when {
            BaleFileReference.extractFileIdFromUri(photoSource) != null ->
                BaleFileReference.extractFileIdFromUri(photoSource).orEmpty()
            BaleFileReference.isBaleFileReference(photoSource) -> {
                val relPath = BaleFileReference.extractFilePath(photoSource)
                if (relPath != null) BaleFileReference.buildDownloadUrl(token, relPath).orEmpty() else ""
            }
            else -> photoSource
        }

        val fitsPhotoCaption = captionText.length <= MAX_PHOTO_CAPTION_CHARS
        val photoCaption = if (fitsPhotoCaption) captionText else "✨ ${productTitle.trim()}"
        val photoMarkup = if (fitsPhotoCaption) replyMarkup else null

        val hasLocalUri = resolvedPhoto.startsWith("file://", ignoreCase = true) ||
            resolvedPhoto.startsWith("content://", ignoreCase = true)
        val localFile = if (resolvedPhoto.startsWith("/")) File(resolvedPhoto).takeIf { it.exists() } else null
        val hasHttpOrFileId = resolvedPhoto.startsWith("https://", ignoreCase = true) ||
            resolvedPhoto.startsWith("http://", ignoreCase = true) ||
            (BaleFileReference.extractFileIdFromUri(photoSource) != null && resolvedPhoto.isNotBlank())

        val photoAttempt: Result<Long>? = when {
            hasLocalUri && appContext != null -> baleService.sendPhotoByUri(
                context = appContext,
                token = token,
                chatId = channelId,
                photoUri = Uri.parse(resolvedPhoto),
                caption = photoCaption,
                replyMarkup = photoMarkup
            )
            localFile != null -> baleService.sendPhotoFile(
                token = token,
                chatId = channelId,
                photoFile = localFile,
                caption = photoCaption,
                replyMarkup = photoMarkup
            )
            hasHttpOrFileId -> baleService.sendPhotoByUrl(
                token = token,
                chatId = channelId,
                photoUrl = resolvedPhoto,
                caption = photoCaption,
                replyMarkup = photoMarkup
            )
            else -> null
        }

        if (photoAttempt != null) {
            if (fitsPhotoCaption || photoAttempt.isFailure) {
                return photoAttempt
            }
            // Caption exceeded 1024 chars: photo was sent with short title, now send full text + buttons
            return baleService.sendMessage(
                token = token,
                chatId = channelId,
                text = captionText,
                replyMarkup = replyMarkup,
                bypassDedupe = false
            )
        }

        return baleService.sendMessage(
            token = token,
            chatId = channelId,
            text = captionText,
            replyMarkup = replyMarkup,
            bypassDedupe = false
        )
    }

    companion object {
        private const val MAX_PHOTO_CAPTION_CHARS = 1024
    }
}
