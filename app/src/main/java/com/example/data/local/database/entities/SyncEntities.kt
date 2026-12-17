package com.example.data.local.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Durable offline-first sync queue storing pending mutations across all 13 server collections.
 * Every operation uses an idempotent UUID v4 [opId] and tracks conflict/error/feature-gate state.
 */
@Entity(
    tableName = "sync_outbox",
    indices = [
        Index(value = ["collection"]),
        Index(value = ["status"]),
        Index(value = ["collection", "localId"]),
        Index(value = ["createdAtEpochMs"])
    ]
)
data class SyncOutboxEntity(
    @PrimaryKey val opId: String,
    val collection: String,
    val recordUuid: String,
    val localId: String,
    val op: String, // OP_PUT | OP_DELETE
    val baseUpdatedAt: String = "",
    val payloadJson: String = "{}",
    val localMediaPath: String = "",
    val status: String = STATUS_PENDING,
    val attempts: Int = 0,
    val lastErrorFa: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
) {
    companion object {
        const val OP_PUT = "put"
        const val OP_DELETE = "delete"

        const val STATUS_PENDING = "PENDING"
        const val STATUS_SENDING = "SENDING"
        const val STATUS_ERROR = "ERROR"
        const val STATUS_CONFLICT = "CONFLICT"
        const val STATUS_FEATURE_UNSUPPORTED = "FEATURE_UNSUPPORTED"
    }
}

/**
 * Singleton row tracking delta-sync cursor, server `/api/health` capabilities, and failover timer.
 */
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val id: String = SINGLETON_ID,
    val cursor: String = "",
    val lastSyncEpochMs: Long = 0L,
    val lastHealthCheckEpochMs: Long = 0L,
    val serverVersion: String = "",
    val healthFeaturesCsv: String = "",
    val botRunning: Boolean? = null,
    val lastSyncErrorFa: String = "",
    val serverReachable: Boolean = false,
    val consecutiveHealthFailures: Int = 0,
    val firstHealthFailureEpochMs: Long = 0L,
    val phoneFailoverActive: Boolean = false
) {
    fun featuresSet(): Set<String> = healthFeaturesCsv
        .split(",")
        .map { it.trim().lowercase() }
        .filter { it.isNotBlank() }
        .toSet()

    fun hasFeature(feature: String): Boolean = feature.trim().lowercase() in featuresSet()

    companion object {
        const val SINGLETON_ID = "singleton"
    }
}

/**
 * Persists unresolved server/phone conflicts so neither side is silently overwritten.
 * Manager explicitly chooses Keep Phone or Use Server in ConflictResolutionDialog.
 */
@Entity(
    tableName = "sync_conflicts",
    indices = [
        Index(value = ["collection"]),
        Index(value = ["resolved"]),
        Index(value = ["createdAtEpochMs"])
    ]
)
data class SyncConflictEntity(
    @PrimaryKey val id: String,
    val collection: String,
    val recordUuid: String,
    val localId: String,
    val recordTitle: String = "",
    val localUpdatedAt: String = "",
    val serverUpdatedAt: String = "",
    val localJson: String = "{}",
    val serverJson: String = "{}",
    val summaryFa: String = "",
    val resolved: Boolean = false,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

/**
 * Maps local Room/Store primary keys (including legacy string IDs) to permanent canonical UUIDs
 * and caches the latest known server `updatedAt` timestamp for optimistic `baseUpdatedAt` pushes.
 */
@Entity(
    tableName = "sync_id_map",
    indices = [
        Index(value = ["collection", "uuid"], unique = true),
        Index(value = ["uuid"])
    ]
)
data class SyncIdMapEntity(
    @PrimaryKey val compositeKey: String,
    val collection: String,
    val localId: String,
    val uuid: String,
    val serverUpdatedAt: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis()
) {
    companion object {
        fun key(collection: String, localId: String): String = "${collection.trim()}:${localId.trim()}"
    }
}
