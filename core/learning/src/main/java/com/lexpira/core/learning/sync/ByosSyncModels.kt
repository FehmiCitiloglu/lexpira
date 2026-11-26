package com.lexpira.core.learning.sync

import com.lexpira.core.learning.interoperability.workspace.AnnotationBackupRecord
import com.lexpira.core.learning.interoperability.workspace.TextAnchorBackupRecord
import com.lexpira.core.learning.interoperability.workspace.WorkspaceBackupCryptoAndSafety
import kotlinx.serialization.Serializable

/**
 * BYOS (Bring Your Own Sync) accountless delta-sync models (Phase 9.2).
 */
enum class SyncBackendType {
    SAF_FOLDER,
    WEBDAV_HTTPS,
    LOCAL_DIRECTORY,
}

@Serializable
data class SyncDeltaEnvelope(
    val v: Int = CURRENT_DELTA_VERSION,
    val changeId: String,
    val deviceId: String,
    val hlc: String,
    val entityType: String,
    val entityId: String,
    /** `UPSERT` or `DELETE` */
    val op: String,
    val payloadJson: String,
    val sha256: String,
) {
    fun verifyIntegrity(): Boolean =
        computeDigest(v, changeId, deviceId, hlc, entityType, entityId, op, payloadJson)
            .equals(sha256, ignoreCase = true)

    companion object {
        const val CURRENT_DELTA_VERSION: Int = 1

        fun computeDigest(
            v: Int,
            changeId: String,
            deviceId: String,
            hlc: String,
            entityType: String,
            entityId: String,
            op: String,
            payloadJson: String,
        ): String {
            val canonical = "$v|$changeId|$deviceId|$hlc|$entityType|$entityId|$op|$payloadJson"
            return WorkspaceBackupCryptoAndSafety.sha256Hex(canonical.toByteArray(Charsets.UTF_8))
        }

        fun create(
            changeId: String,
            deviceId: String,
            hlc: String,
            entityType: String,
            entityId: String,
            op: String,
            payloadJson: String,
        ): SyncDeltaEnvelope = SyncDeltaEnvelope(
            v = CURRENT_DELTA_VERSION,
            changeId = changeId,
            deviceId = deviceId,
            hlc = hlc,
            entityType = entityType,
            entityId = entityId,
            op = op,
            payloadJson = payloadJson,
            sha256 = computeDigest(
                CURRENT_DELTA_VERSION,
                changeId,
                deviceId,
                hlc,
                entityType,
                entityId,
                op,
                payloadJson,
            ),
        )
    }
}

data class RemoteDeltaFile(
    val fileName: String,
    val remoteDeviceId: String,
    val sizeBytes: Long? = null,
    val etag: String? = null,
)

@Serializable
data class RemoteDeviceCursor(
    val lastLineCount: Int = 0,
    val lastHlc: String = "",
)

enum class SyncConflictDecision {
    REMOTE_APPLIED,
    LOCAL_KEPT_NEWER_HLC,
    FSRS_IDEMPOTENT_REPLAY,
}

data class SyncConflictEvent(
    val entityType: String,
    val entityId: String,
    val localHlc: String?,
    val remoteHlc: String,
    val remoteDeviceId: String,
    val decision: SyncConflictDecision,
    val timestampMillis: Long,
)

data class SyncRunSummary(
    val peerId: String,
    val backendType: SyncBackendType,
    val pushedDeltas: Int,
    val pulledDeltas: Int,
    val appliedRemoteChanges: Int,
    val keptNewerLocalChanges: Int,
    val replayedFsrsCards: Int,
    val conflicts: List<SyncConflictEvent>,
    val completedAtMillis: Long,
)

/**
 * Atomic sync unit combining an annotation with all of its ordered text anchors.
 */
@Serializable
data class AnnotationSyncPayload(
    val annotation: AnnotationBackupRecord,
    val anchors: List<TextAnchorBackupRecord> = emptyList(),
)

/**
 * Lightweight document record synced across devices (without raw PDF bytes or private SAF URIs)
 * so cross-device notes, highlights, ink strokes, bookmarks, and metadata always satisfy Room FKs.
 */
@Serializable
data class DocumentSyncStubPayload(
    val documentId: String,
    val title: String,
    val sizeBytes: Long,
    val pageCount: Int,
    val mimeType: String = "application/pdf",
    val contentHash: String? = null,
    val documentRevision: Int = 0,
    val addedAt: Long,
    val lastOpenedAt: Long,
    val appearanceOverrideId: String? = null,
)

/** Keystore-encrypted WebDAV basic-auth payload (NEVER written to Room, DataStore plaintext, or backups). */
@Serializable
internal data class WebDavStoredCredentials(
    val username: String,
    val password: String,
)
