package com.example.data.local.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.model.AutoReplyRule
import com.example.data.model.BotContact
import com.example.data.model.BroadcastCampaign
import com.example.data.model.LeatherProduct
import com.example.data.model.PaymentLink
import com.example.data.remote.BaleFileReference
import com.example.util.SecretMasker
import com.google.firebase.Timestamp
import java.util.Date

private fun epochMsToTimestamp(ms: Long): Timestamp? =
    if (ms > 0L) Timestamp(Date(ms)) else null

private fun timestampToEpochMs(ts: Timestamp?, fallback: Long = System.currentTimeMillis()): Long =
    ts?.toDate()?.time ?: fallback

@Entity(
    tableName = "saved_chats",
    indices = [
        Index(value = ["chatId"]),
        Index(value = ["segment"]),
        Index(value = ["updatedAt"])
    ]
)
data class SavedChatEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val chatId: String,
    val displayName: String,
    val username: String,
    val segment: String,
    val notes: String,
    val createdAt: Long,
    val updatedAt: Long
) {
    fun toDomain(): BotContact = BotContact(
        id = id,
        userId = userId,
        chatId = chatId,
        displayName = displayName,
        username = username,
        segment = segment,
        notes = notes,
        createdAt = epochMsToTimestamp(createdAt),
        updatedAt = epochMsToTimestamp(updatedAt)
    )

    companion object {
        fun fromDomain(c: BotContact, idOverride: String = c.id, nowMs: Long = System.currentTimeMillis()): SavedChatEntity =
            SavedChatEntity(
                id = idOverride,
                userId = c.userId,
                chatId = c.chatId.trim(),
                displayName = c.displayName.trim(),
                username = c.username.trim(),
                segment = c.segmentEnum().name,
                notes = c.notes.trim(),
                createdAt = timestampToEpochMs(c.createdAt, nowMs),
                updatedAt = timestampToEpochMs(c.updatedAt, nowMs)
            )
    }
}

@Entity(
    tableName = "auto_reply_rules",
    indices = [
        Index(value = ["category"]),
        Index(value = ["active"]),
        Index(value = ["updatedAt"])
    ]
)
data class AutoReplyRuleEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val keywords: String,
    val matchType: String,
    val category: String,
    val replyText: String,
    val paymentLink: String?,
    val photoUrl: String?,
    val active: Boolean,
    val triggerCount: Long,
    val createdAt: Long,
    val updatedAt: Long
) {
    fun toDomain(): AutoReplyRule = AutoReplyRule(
        id = id,
        userId = userId,
        title = title,
        keywords = keywords,
        matchType = matchType,
        category = category,
        replyText = replyText,
        paymentLink = paymentLink,
        photoUrl = photoUrl,
        active = active,
        triggerCount = triggerCount,
        createdAt = epochMsToTimestamp(createdAt),
        updatedAt = epochMsToTimestamp(updatedAt)
    )

    companion object {
        fun fromDomain(r: AutoReplyRule, idOverride: String = r.id, nowMs: Long = System.currentTimeMillis()): AutoReplyRuleEntity =
            AutoReplyRuleEntity(
                id = idOverride,
                userId = r.userId,
                title = r.title.trim(),
                keywords = r.keywords.trim(),
                matchType = r.matchTypeEnum().name,
                category = r.categoryEnum().name,
                replyText = r.replyText.trim(),
                paymentLink = r.paymentLink?.trim()?.ifBlank { null }?.let { if (BaleFileReference.containsBotToken(it)) null else it },
                photoUrl = BaleFileReference.stripTokenToFilePath(r.photoUrl),
                active = r.active,
                triggerCount = r.triggerCount.coerceAtLeast(0L),
                createdAt = timestampToEpochMs(r.createdAt, nowMs),
                updatedAt = timestampToEpochMs(r.updatedAt, nowMs)
            )
    }
}

@Entity(
    tableName = "leather_products",
    indices = [
        Index(value = ["category"]),
        Index(value = ["leatherType"]),
        Index(value = ["updatedAt"])
    ]
)
data class LeatherProductEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val category: String,
    val leatherType: String,
    val priceToman: Long,
    val stockCount: Long,
    val sizes: String,
    val colors: String,
    val description: String,
    val imageUrl: String?,
    val paymentUrl: String?,
    val featured: Boolean,
    val createdAt: Long,
    val updatedAt: Long
) {
    fun toDomain(): LeatherProduct = LeatherProduct(
        id = id,
        userId = userId,
        title = title,
        category = category,
        leatherType = leatherType,
        priceToman = priceToman,
        stockCount = stockCount,
        sizes = sizes,
        colors = colors,
        description = description,
        imageUrl = imageUrl,
        paymentUrl = paymentUrl,
        featured = featured,
        createdAt = epochMsToTimestamp(createdAt),
        updatedAt = epochMsToTimestamp(updatedAt)
    )

    companion object {
        fun fromDomain(p: LeatherProduct, idOverride: String = p.id, nowMs: Long = System.currentTimeMillis()): LeatherProductEntity =
            LeatherProductEntity(
                id = idOverride,
                userId = p.userId,
                title = p.title.trim(),
                category = p.categoryEnum().name,
                leatherType = p.leatherTypeEnum().name,
                priceToman = p.priceToman.coerceAtLeast(0L),
                stockCount = p.stockCount.coerceAtLeast(0L),
                sizes = p.sizes.trim(),
                colors = p.colors.trim(),
                description = p.description.trim(),
                imageUrl = BaleFileReference.stripTokenToFilePath(p.imageUrl),
                paymentUrl = p.paymentUrl?.trim()?.ifBlank { null }?.let { if (BaleFileReference.containsBotToken(it)) null else it },
                featured = p.featured,
                createdAt = timestampToEpochMs(p.createdAt, nowMs),
                updatedAt = timestampToEpochMs(p.updatedAt, nowMs)
            )
    }
}

@Entity(
    tableName = "payment_links",
    indices = [
        Index(value = ["status"]),
        Index(value = ["gatewayType"]),
        Index(value = ["customerChatId"]),
        Index(value = ["updatedAt"])
    ]
)
data class PaymentLinkEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val customerName: String,
    val customerChatId: String,
    val productName: String,
    val amountToman: Long,
    val gatewayType: String,
    val url: String,
    val trackingCode: String,
    val status: String,
    val createdAt: Long,
    val updatedAt: Long
) {
    fun toDomain(): PaymentLink = PaymentLink(
        id = id,
        userId = userId,
        title = title,
        customerName = customerName,
        customerChatId = customerChatId,
        productName = productName,
        amountToman = amountToman,
        gatewayType = gatewayType,
        url = url,
        trackingCode = trackingCode,
        status = status,
        createdAt = epochMsToTimestamp(createdAt),
        updatedAt = epochMsToTimestamp(updatedAt)
    )

    companion object {
        fun fromDomain(l: PaymentLink, idOverride: String = l.id, nowMs: Long = System.currentTimeMillis()): PaymentLinkEntity =
            PaymentLinkEntity(
                id = idOverride,
                userId = l.userId,
                title = l.title.trim(),
                customerName = l.customerName.trim(),
                customerChatId = l.customerChatId.trim(),
                productName = l.productName.trim(),
                amountToman = l.amountToman.coerceAtLeast(0L),
                gatewayType = l.gatewayEnum().name,
                url = if (BaleFileReference.containsBotToken(l.url)) SecretMasker.sanitizeText(l.url) else l.url.trim(),
                trackingCode = l.trackingCode.trim(),
                status = l.statusEnum().name,
                createdAt = timestampToEpochMs(l.createdAt, nowMs),
                updatedAt = timestampToEpochMs(l.updatedAt, nowMs)
            )
    }
}

@Entity(
    tableName = "broadcast_logs",
    indices = [
        Index(value = ["status"]),
        Index(value = ["createdAt"])
    ]
)
data class BroadcastLogEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val messageText: String,
    val category: String,
    val hasPhoto: Boolean,
    val photoLabel: String,
    val paymentUrl: String,
    val recipientCount: Long,
    val deliveredCount: Long,
    val failedCount: Long,
    val status: String,
    val createdAt: Long,
    val updatedAt: Long
) {
    fun toDomain(): BroadcastCampaign = BroadcastCampaign(
        id = id,
        userId = userId,
        title = title,
        messageText = messageText,
        category = category,
        hasPhoto = hasPhoto,
        photoLabel = photoLabel,
        paymentUrl = paymentUrl,
        recipientCount = recipientCount,
        deliveredCount = deliveredCount,
        failedCount = failedCount,
        status = status,
        createdAt = epochMsToTimestamp(createdAt),
        updatedAt = epochMsToTimestamp(updatedAt)
    )

    companion object {
        fun fromDomain(b: BroadcastCampaign, idOverride: String = b.id, nowMs: Long = System.currentTimeMillis()): BroadcastLogEntity =
            BroadcastLogEntity(
                id = idOverride,
                userId = b.userId,
                title = b.title.trim(),
                messageText = b.messageText.trim(),
                category = b.category.trim(),
                hasPhoto = b.hasPhoto,
                photoLabel = b.photoLabel.trim(),
                paymentUrl = b.paymentUrl.trim(),
                recipientCount = b.recipientCount.coerceAtLeast(0L),
                deliveredCount = b.deliveredCount.coerceAtLeast(0L),
                failedCount = b.failedCount.coerceAtLeast(0L),
                status = b.statusEnum().name,
                createdAt = timestampToEpochMs(b.createdAt, nowMs),
                updatedAt = timestampToEpochMs(b.updatedAt, nowMs)
            )
    }
}
