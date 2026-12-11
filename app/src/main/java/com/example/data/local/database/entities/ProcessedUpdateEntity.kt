package com.example.data.local.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Persistent deduplication ledger for processed Bale updates and callback queries.
 * Survives process death/restarts and is automatically pruned after 7 days.
 */
@Entity(
    tableName = "processed_updates",
    indices = [
        Index(value = ["callbackId"]),
        Index(value = ["processedAtEpochMs"])
    ]
)
data class ProcessedUpdateEntity(
    @PrimaryKey val updateId: Long,
    val callbackId: String? = null,
    val processedAtEpochMs: Long = System.currentTimeMillis()
)
