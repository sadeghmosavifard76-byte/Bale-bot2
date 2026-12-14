package com.example.data.local.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.model.IncomingBaleMessage
import com.example.data.remote.BaleFileReference

@Entity(
    tableName = "bot_messages",
    indices = [
        Index(value = ["chatId"]),
        Index(value = ["dateEpochSeconds"]),
        Index(value = ["updateId"])
    ]
)
data class BotMessageEntity(
    @PrimaryKey val messageKey: String,
    val updateId: Long,
    val messageId: Long,
    val chatId: String,
    val senderName: String,
    val senderUsername: String,
    val text: String,
    val photoFileId: String?,
    val photoDownloadUrl: String?,
    val voiceFileId: String?,
    val voiceDownloadUrl: String?,
    val voiceDurationSec: Int,
    val dateEpochSeconds: Long,
    val matchedRuleTitle: String?,
    val autoReplied: Boolean,
    val fromSeller: Boolean,
    val replySource: String
) {
    fun toDomain(): IncomingBaleMessage = IncomingBaleMessage(
        updateId = updateId,
        messageId = messageId,
        chatId = chatId,
        senderName = senderName,
        senderUsername = senderUsername,
        text = text,
        photoFileId = photoFileId,
        photoDownloadUrl = BaleFileReference.stripTokenToFilePath(photoDownloadUrl),
        voiceFileId = voiceFileId,
        voiceDownloadUrl = BaleFileReference.stripTokenToFilePath(voiceDownloadUrl),
        voiceDurationSec = voiceDurationSec,
        dateEpochSeconds = dateEpochSeconds,
        matchedRuleTitle = matchedRuleTitle,
        autoReplied = autoReplied,
        fromSeller = fromSeller,
        replySource = replySource
    )

    companion object {
        fun keyFor(msg: IncomingBaleMessage): String =
            if (msg.fromSeller) "out_${msg.chatId}_${msg.messageId}"
            else "in_${msg.updateId}_${msg.chatId}_${msg.messageId}"

        fun fromDomain(msg: IncomingBaleMessage): BotMessageEntity = BotMessageEntity(
            messageKey = keyFor(msg),
            updateId = msg.updateId,
            messageId = msg.messageId,
            chatId = msg.chatId,
            senderName = msg.senderName,
            senderUsername = msg.senderUsername,
            text = msg.text,
            photoFileId = msg.photoFileId,
            photoDownloadUrl = BaleFileReference.stripTokenToFilePath(msg.photoDownloadUrl),
            voiceFileId = msg.voiceFileId,
            voiceDownloadUrl = BaleFileReference.stripTokenToFilePath(msg.voiceDownloadUrl),
            voiceDurationSec = msg.voiceDurationSec,
            dateEpochSeconds = msg.dateEpochSeconds,
            matchedRuleTitle = msg.matchedRuleTitle,
            autoReplied = msg.autoReplied,
            fromSeller = msg.fromSeller,
            replySource = msg.replySource
        )
    }
}
