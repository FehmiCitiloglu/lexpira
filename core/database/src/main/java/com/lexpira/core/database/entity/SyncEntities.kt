package com.lexpira.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Phase 9 (Room v13) accountless synchronization (BYOS) tables.
 *
 * - [SyncChangelogEntity] records deterministic, HLC-ordered mutations (`UPSERT` / `DELETE`)
 *   for append-only per-device JSONL delta sharing without any central server or user account.
 * - [SyncPeerStateEntity] tracks configured SAF folder or HTTPS WebDAV sync targets, their
 *   last merged HLC watermark, per-remote-device JSONL cursors, and status diagnostics.
 *   Credentials are NEVER stored in [endpointUri] or [remoteCursorsJson]; WebDAV secrets live
 *   exclusively in the Android Keystore CredentialStore.
 */
@Entity(
    tableName = "sync_changelog",
    indices = [
        Index(value = ["synced", "hlcTimestamp"]),
        Index(value = ["entityType", "entityId"]),
        Index(value = ["hlcTimestamp"]),
    ],
)
data class SyncChangelogEntity(
    @PrimaryKey val changeId: String,
    val entityType: String,
    val entityId: String,
    /** `UPSERT` or `DELETE`. */
    val operation: String,
    val payloadJson: String,
    /** Lexicographically sortable Hybrid Logical Clock timestamp (`%015d-%06d-%s`). */
    val hlcTimestamp: String,
    val deviceId: String,
    val synced: Boolean = false,
)

@Entity(
    tableName = "sync_peer_state",
    indices = [
        Index(value = ["backendType"]),
        Index(value = ["status"]),
    ],
)
data class SyncPeerStateEntity(
    @PrimaryKey val peerId: String,
    /** `SAF_FOLDER` | `WEBDAV_HTTPS` | `LOCAL_DIRECTORY` */
    val backendType: String,
    /** Non-secret SAF tree URI or HTTPS WebDAV collection URL. */
    val endpointUri: String,
    val lastSyncedAt: Long = 0L,
    val lastMergedClock: String? = null,
    /** `IDLE` | `SYNCING` | `OK` | `ERROR` | `PAUSED` */
    val status: String = "IDLE",
    val lastError: String? = null,
    /** JSON map of `remoteDeviceId -> RemoteDeviceCursor` for incremental JSONL delta reads. */
    val remoteCursorsJson: String = "{}",
)
