package com.lexpira.core.database.sync

import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.database.dao.SyncDao
import com.lexpira.core.database.entity.SyncChangelogEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Canonical entity type discriminators written to `sync_changelog` and BYOS JSONL deltas. */
object SyncEntityTypes {
    const val DOCUMENT_RECORD = "DOCUMENT_RECORD"
    const val DOCUMENT_METADATA = "DOCUMENT_METADATA"
    const val READING_POSITION = "READING_POSITION"
    const val LIBRARY_SHELF = "LIBRARY_SHELF"
    const val SHELF_DOCUMENT = "SHELF_DOCUMENT"
    const val DOCUMENT_BOOKMARK = "DOCUMENT_BOOKMARK"
    const val INK_STROKE = "INK_STROKE"
    const val BRUSH_PRESET = "BRUSH_PRESET"
    const val ANNOTATION = "ANNOTATION"
    const val COMMENT_THREAD = "COMMENT_THREAD"
    const val COMMENT = "COMMENT"
    const val TAG = "TAG"
    const val ANNOTATION_TAG = "ANNOTATION_TAG"
    const val COLLECTION = "COLLECTION"
    const val COLLECTION_ITEM = "COLLECTION_ITEM"
    const val ANNOTATION_RELATION = "ANNOTATION_RELATION"
    const val NOTE_CATEGORY = "NOTE_CATEGORY"
    const val SYNTHESIS_MATRIX = "SYNTHESIS_MATRIX"
    const val MATRIX_COLUMN = "MATRIX_COLUMN"
    const val MATRIX_CELL = "MATRIX_CELL"
    const val SCHEDULER_PRESET = "SCHEDULER_PRESET"
    const val LEARNING_DECK = "LEARNING_DECK"
    const val LEARNING_NOTE = "LEARNING_NOTE"
    const val LEARNING_NOTE_TAG = "LEARNING_NOTE_TAG"
    const val STUDY_CARD = "STUDY_CARD"
    const val REVIEW_EVENT = "REVIEW_EVENT"
    const val INCREMENTAL_READING_ITEM = "INCREMENTAL_READING_ITEM"
}

object SyncOperations {
    const val UPSERT = "UPSERT"
    const val DELETE = "DELETE"
}

/**
 * Records local mutations into `sync_changelog` with strictly monotonic [HybridLogicalClock]
 * timestamps so BYOS sync can emit append-only per-device JSONL deltas.
 */
@Singleton
class SyncChangelogRecorder private constructor(
    private val syncDao: SyncDao,
    private val timeProvider: TimeProvider,
    private val resolveDeviceId: suspend () -> String,
) {
    @Inject
    constructor(
        syncDao: SyncDao,
        timeProvider: TimeProvider,
        preferenceSource: UserPreferenceSource,
    ) : this(
        syncDao = syncDao,
        timeProvider = timeProvider,
        resolveDeviceId = {
            val prefs = preferenceSource.preferences.first()
            prefs.syncDeviceId.takeIf { it.isNotBlank() } ?: run {
                val generated = "dev-${UUID.randomUUID().toString().take(12)}"
                preferenceSource.setSyncDeviceId(generated)
                generated
            }
        },
    )

    constructor(
        syncDao: SyncDao,
        timeProvider: TimeProvider,
        fixedDeviceId: String,
    ) : this(
        syncDao = syncDao,
        timeProvider = timeProvider,
        resolveDeviceId = { HlcTimestamp.sanitizeNodeId(fixedDeviceId) },
    )

    private val mutex = Mutex()
    private var clock: HybridLogicalClock? = null

    private suspend fun ensureClockLocked(): HybridLogicalClock {
        val existing = clock
        if (existing != null) return existing
        val deviceId = HlcTimestamp.sanitizeNodeId(resolveDeviceId())
        val created = HybridLogicalClock(
            nodeId = deviceId,
            physicalClockMillis = { timeProvider.nowMillis() },
        )
        created.seedFromLatestStored(syncDao.latestClock())
        clock = created
        return created
    }

    suspend fun currentDeviceId(): String = mutex.withLock {
        ensureClockLocked().localNodeId
    }

    suspend fun nextTimestamp(): HlcTimestamp = mutex.withLock {
        ensureClockLocked().tick(timeProvider.nowMillis())
    }

    suspend fun observeRemoteTimestamp(remote: HlcTimestamp): HlcTimestamp = mutex.withLock {
        ensureClockLocked().receive(remote, timeProvider.nowMillis())
    }

    suspend fun recordUpsert(
        entityType: String,
        entityId: String,
        payloadJson: String,
        changeId: String = "chg-${UUID.randomUUID()}",
    ): SyncChangelogEntity = record(
        entityType = entityType,
        entityId = entityId,
        operation = SyncOperations.UPSERT,
        payloadJson = payloadJson,
        changeId = changeId,
    )

    suspend fun recordDelete(
        entityType: String,
        entityId: String,
        payloadJson: String = "{}",
        changeId: String = "chg-${UUID.randomUUID()}",
    ): SyncChangelogEntity = record(
        entityType = entityType,
        entityId = entityId,
        operation = SyncOperations.DELETE,
        payloadJson = payloadJson,
        changeId = changeId,
    )

    suspend fun recordBatch(
        entries: List<PendingSyncMutation>,
    ): List<SyncChangelogEntity> {
        if (entries.isEmpty()) return emptyList()
        return mutex.withLock {
            val hlc = ensureClockLocked()
            val now = timeProvider.nowMillis()
            val rows = entries.map { item ->
                val ts = hlc.tick(now)
                SyncChangelogEntity(
                    changeId = item.changeId ?: "chg-${UUID.randomUUID()}",
                    entityType = item.entityType,
                    entityId = item.entityId,
                    operation = item.operation,
                    payloadJson = item.payloadJson,
                    hlcTimestamp = ts.encode(),
                    deviceId = hlc.localNodeId,
                    synced = false,
                )
            }
            syncDao.upsertChanges(rows)
            rows
        }
    }

    private suspend fun record(
        entityType: String,
        entityId: String,
        operation: String,
        payloadJson: String,
        changeId: String,
    ): SyncChangelogEntity = mutex.withLock {
        val hlc = ensureClockLocked()
        val ts = hlc.tick(timeProvider.nowMillis())
        val row = SyncChangelogEntity(
            changeId = changeId,
            entityType = entityType,
            entityId = entityId,
            operation = operation,
            payloadJson = payloadJson,
            hlcTimestamp = ts.encode(),
            deviceId = hlc.localNodeId,
            synced = false,
        )
        syncDao.upsertChange(row)
        row
    }
}

data class PendingSyncMutation(
    val entityType: String,
    val entityId: String,
    val operation: String,
    val payloadJson: String,
    val changeId: String? = null,
)
