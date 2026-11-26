package com.lexpira.core.learning.sync

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.lexpira.core.annotation.repository.TagNormalizer
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.AnnotationEntity
import com.lexpira.core.database.entity.AnnotationRelationEntity
import com.lexpira.core.database.entity.AnnotationTagEntity
import com.lexpira.core.database.entity.BrushPresetEntity
import com.lexpira.core.database.entity.CollectionEntity
import com.lexpira.core.database.entity.CollectionItemEntity
import com.lexpira.core.database.entity.CommentEntity
import com.lexpira.core.database.entity.CommentThreadEntity
import com.lexpira.core.database.entity.DocumentBookmarkEntity
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.database.entity.DocumentMetadataEntity
import com.lexpira.core.database.entity.InkStrokeEntity
import com.lexpira.core.database.entity.LearningNoteTagEntity
import com.lexpira.core.database.entity.LibraryShelfEntity
import com.lexpira.core.database.entity.MatrixCellEntity
import com.lexpira.core.database.entity.MatrixColumnEntity
import com.lexpira.core.database.entity.NoteCategoryEntity
import com.lexpira.core.database.entity.ReadingPositionEntity
import com.lexpira.core.database.entity.ResearchFtsEntity
import com.lexpira.core.database.entity.ShelfDocumentEntity
import com.lexpira.core.database.entity.SyncChangelogEntity
import com.lexpira.core.database.entity.SyncPeerStateEntity
import com.lexpira.core.database.entity.SynthesisMatrixEntity
import com.lexpira.core.database.entity.TagEntity
import com.lexpira.core.database.entity.TextAnchorEntity
import com.lexpira.core.database.sync.HlcTimestamp
import com.lexpira.core.database.sync.PendingSyncMutation
import com.lexpira.core.database.sync.SyncChangelogRecorder
import com.lexpira.core.database.sync.SyncEntityTypes
import com.lexpira.core.database.sync.SyncOperations
import com.lexpira.core.learning.domain.CardTemplateRepository
import com.lexpira.core.learning.domain.DeckRepository
import com.lexpira.core.learning.domain.IncrementalReadingItem
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningEntityMappers
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.ReviewEvent
import com.lexpira.core.learning.domain.StudyCard
import com.lexpira.core.learning.interoperability.workspace.AnnotationBackupRecord
import com.lexpira.core.learning.interoperability.workspace.AnnotationTagBackupRecord
import com.lexpira.core.learning.interoperability.workspace.BookmarkBackupRecord
import com.lexpira.core.learning.interoperability.workspace.BrushPresetBackupRecord
import com.lexpira.core.learning.interoperability.workspace.CategoryBackupRecord
import com.lexpira.core.learning.interoperability.workspace.CollectionBackupRecord
import com.lexpira.core.learning.interoperability.workspace.CollectionItemBackupRecord
import com.lexpira.core.learning.interoperability.workspace.CommentBackupRecord
import com.lexpira.core.learning.interoperability.workspace.CommentThreadBackupRecord
import com.lexpira.core.learning.interoperability.workspace.DocumentMetadataBackupRecord
import com.lexpira.core.learning.interoperability.workspace.InkStrokeBackupRecord
import com.lexpira.core.learning.interoperability.workspace.LearningNoteTagBackupRecord
import com.lexpira.core.learning.interoperability.workspace.MatrixCellBackupRecord
import com.lexpira.core.learning.interoperability.workspace.MatrixColumnBackupRecord
import com.lexpira.core.learning.interoperability.workspace.ReadingPositionBackupRecord
import com.lexpira.core.learning.interoperability.workspace.RelationBackupRecord
import com.lexpira.core.learning.interoperability.workspace.ShelfBackupRecord
import com.lexpira.core.learning.interoperability.workspace.ShelfMembershipBackupRecord
import com.lexpira.core.learning.interoperability.workspace.SynthesisMatrixBackupRecord
import com.lexpira.core.learning.interoperability.workspace.TagBackupRecord
import com.lexpira.core.learning.interoperability.workspace.TextAnchorBackupRecord
import com.lexpira.core.learning.interoperability.workspace.WorkspaceBackupCryptoAndSafety
import com.lexpira.core.learning.scheduler.HistoricalReviewRecord
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.SchedulerMemoryState
import com.lexpira.core.learning.scheduler.SchedulerPreset
import com.lexpira.core.learning.scheduler.SpacedRepetitionScheduler
import com.lexpira.core.security.CredentialStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.time.Instant
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Accountless BYOS Synchronization Engine (Phase 9.2).
 *
 * Implements:
 * 1. Automatic local state delta capture + explicit tombstone preservation via [SyncChangelogRecorder].
 * 2. Append-only per-device JSONL delta emission (`device-<id>.jsonl`) with zero secret leakage.
 * 3. Deterministic Hybrid Logical Clock (HLC) Last-Writer-Wins merging for notes, highlights,
 *    comments, synthesis matrices, ink strokes, metadata, shelves, and bookmarks.
 * 4. Lossless idempotent FSRS-6 `review_events` union by `eventId` followed by deterministic
 *    `SpacedRepetitionScheduler.replayHistory(...)` state convergence.
 */
@Singleton
class SyncEngine private constructor(
    private val db: LexpiraDatabase,
    private val recorder: SyncChangelogRecorder,
    private val scheduler: SpacedRepetitionScheduler,
    private val decks: DeckRepository,
    private val templates: CardTemplateRepository,
    private val credentialStore: CredentialStore,
    private val timeProvider: TimeProvider,
    private val transportFactory: (SyncPeerStateEntity) -> AppResult<SyncTransport>,
) {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        db: LexpiraDatabase,
        recorder: SyncChangelogRecorder,
        scheduler: SpacedRepetitionScheduler,
        decks: DeckRepository,
        templates: CardTemplateRepository,
        credentialStore: CredentialStore,
        timeProvider: TimeProvider,
    ) : this(
        db = db,
        recorder = recorder,
        scheduler = scheduler,
        decks = decks,
        templates = templates,
        credentialStore = credentialStore,
        timeProvider = timeProvider,
        transportFactory = { peer ->
            when (runCatching { SyncBackendType.valueOf(peer.backendType) }.getOrNull()) {
                SyncBackendType.SAF_FOLDER -> AppResult.Ok(
                    SafFolderSyncTransport(context, Uri.parse(peer.endpointUri)),
                )
                SyncBackendType.WEBDAV_HTTPS -> {
                    val transport = WebDavSyncTransport(
                        peerId = peer.peerId,
                        rawCollectionUrl = peer.endpointUri,
                        credentialStore = credentialStore,
                    )
                    when (val check = transport.validateEndpoint()) {
                        is AppResult.Ok -> AppResult.Ok(transport)
                        is AppResult.Err -> check
                    }
                }
                SyncBackendType.LOCAL_DIRECTORY -> AppResult.Ok(
                    DirectorySyncTransport(File(peer.endpointUri)),
                )
                null -> AppResult.Err(AppError.InvalidResponse("Unknown sync backend '${peer.backendType}'."))
            }
        },
    )

    constructor(
        db: LexpiraDatabase,
        recorder: SyncChangelogRecorder,
        scheduler: SpacedRepetitionScheduler,
        decks: DeckRepository,
        templates: CardTemplateRepository,
        credentialStore: CredentialStore,
        timeProvider: TimeProvider,
        okHttpClient: OkHttpClient = WebDavSyncTransport.defaultHttpClient(),
        allowLoopbackWebDavForTests: Boolean = false,
    ) : this(
        db = db,
        recorder = recorder,
        scheduler = scheduler,
        decks = decks,
        templates = templates,
        credentialStore = credentialStore,
        timeProvider = timeProvider,
        transportFactory = { peer ->
            when (runCatching { SyncBackendType.valueOf(peer.backendType) }.getOrNull()) {
                SyncBackendType.LOCAL_DIRECTORY -> AppResult.Ok(
                    DirectorySyncTransport(File(peer.endpointUri)),
                )
                SyncBackendType.WEBDAV_HTTPS -> {
                    val transport = WebDavSyncTransport(
                        peerId = peer.peerId,
                        rawCollectionUrl = peer.endpointUri,
                        credentialStore = credentialStore,
                        okHttpClient = okHttpClient,
                        allowLoopbackHttpForTests = allowLoopbackWebDavForTests,
                    )
                    when (val check = transport.validateEndpoint()) {
                        is AppResult.Ok -> AppResult.Ok(transport)
                        is AppResult.Err -> check
                    }
                }
                SyncBackendType.SAF_FOLDER -> AppResult.Err(
                    AppError.FeatureUnavailable("SAF transport requires Android Context."),
                )
                null -> AppResult.Err(AppError.InvalidResponse("Unknown sync backend '${peer.backendType}'."))
            }
        },
    )

    private val syncMutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    private val _recentRuns = MutableStateFlow<List<SyncRunSummary>>(emptyList())
    val recentRuns: StateFlow<List<SyncRunSummary>> = _recentRuns.asStateFlow()

    private val _recentConflicts = MutableStateFlow<List<SyncConflictEvent>>(emptyList())
    val recentConflicts: StateFlow<List<SyncConflictEvent>> = _recentConflicts.asStateFlow()

    fun clearDiagnosticLogs() {
        _recentRuns.value = emptyList()
        _recentConflicts.value = emptyList()
    }

    // ---- Peer Configuration ----------------------------------------------------

    suspend fun configureSafPeer(
        treeUriString: String,
        peerId: String = DEFAULT_SAF_PEER_ID,
    ): AppResult<SyncPeerStateEntity> {
        if (treeUriString.isBlank()) {
            return AppResult.Err(AppError.InvalidResponse("SAF folder URI must not be empty."))
        }
        val existing = db.syncDao().peerById(peerId)
        val peer = SyncPeerStateEntity(
            peerId = peerId,
            backendType = SyncBackendType.SAF_FOLDER.name,
            endpointUri = treeUriString,
            lastSyncedAt = existing?.lastSyncedAt ?: 0L,
            lastMergedClock = existing?.takeIf { it.endpointUri == treeUriString }?.lastMergedClock,
            status = "IDLE",
            lastError = null,
            remoteCursorsJson = existing?.takeIf { it.endpointUri == treeUriString }?.remoteCursorsJson ?: "{}",
        )
        db.syncDao().upsertPeer(peer)
        return AppResult.Ok(peer)
    }

    suspend fun configureDirectoryPeer(
        directory: File,
        peerId: String = "dir-default",
    ): AppResult<SyncPeerStateEntity> {
        val existing = db.syncDao().peerById(peerId)
        val peer = SyncPeerStateEntity(
            peerId = peerId,
            backendType = SyncBackendType.LOCAL_DIRECTORY.name,
            endpointUri = directory.absolutePath,
            lastSyncedAt = existing?.lastSyncedAt ?: 0L,
            lastMergedClock = existing?.lastMergedClock,
            status = "IDLE",
            lastError = null,
            remoteCursorsJson = existing?.remoteCursorsJson ?: "{}",
        )
        db.syncDao().upsertPeer(peer)
        return AppResult.Ok(peer)
    }

    suspend fun configureWebDavPeer(
        collectionUrl: String,
        username: String,
        password: String,
        peerId: String = DEFAULT_WEBDAV_PEER_ID,
        allowLoopbackHttpForTests: Boolean = false,
    ): AppResult<SyncPeerStateEntity> {
        val cleanUrl = WorkspaceBackupCryptoAndSafety.sanitizeUrlNoCredentials(collectionUrl).trimEnd('/')
        val tempTransport = WebDavSyncTransport(
            peerId = peerId,
            rawCollectionUrl = cleanUrl,
            credentialStore = credentialStore,
            allowLoopbackHttpForTests = allowLoopbackHttpForTests,
        )
        val urlValidation = tempTransport.validateEndpoint()
        if (urlValidation is AppResult.Err) return urlValidation
        if (username.isBlank() || password.isBlank()) {
            return AppResult.Err(AppError.Authentication("WebDAV username and password are required."))
        }

        val credPayload = WebDavSyncTransport.encodeCredentialsJson(username, password)
        val saveRes = credentialStore.saveApiKey(WebDavSyncTransport.credentialKeyForPeer(peerId), credPayload)
        if (saveRes is AppResult.Err) return saveRes

        val existing = db.syncDao().peerById(peerId)
        val peer = SyncPeerStateEntity(
            peerId = peerId,
            backendType = SyncBackendType.WEBDAV_HTTPS.name,
            endpointUri = cleanUrl,
            lastSyncedAt = existing?.lastSyncedAt ?: 0L,
            lastMergedClock = existing?.takeIf { it.endpointUri == cleanUrl }?.lastMergedClock,
            status = "IDLE",
            lastError = null,
            remoteCursorsJson = existing?.takeIf { it.endpointUri == cleanUrl }?.remoteCursorsJson ?: "{}",
        )
        db.syncDao().upsertPeer(peer)
        return AppResult.Ok(peer)
    }

    suspend fun verifyPeerConnection(peerId: String): AppResult<Unit> {
        val peer = db.syncDao().peerById(peerId)
            ?: return AppResult.Err(AppError.NotFound("Sync target '$peerId' is not configured."))
        val transport = when (val res = transportFactory(peer)) {
            is AppResult.Ok -> res.value
            is AppResult.Err -> return res
        }
        return transport.verifyConnection()
    }

    suspend fun removePeer(peerId: String) {
        val existing = db.syncDao().peerById(peerId)
        if (existing?.backendType == SyncBackendType.WEBDAV_HTTPS.name) {
            credentialStore.deleteApiKey(WebDavSyncTransport.credentialKeyForPeer(peerId))
        }
        db.syncDao().deletePeer(peerId)
    }

    // ---- Sync Execution --------------------------------------------------------

    suspend fun syncAllConfiguredPeers(): AppResult<List<SyncRunSummary>> {
        val peers = db.syncDao().allPeers()
        if (peers.isEmpty()) return AppResult.Ok(emptyList())
        val summaries = ArrayList<SyncRunSummary>(peers.size)
        var firstError: AppResult.Err? = null
        for (peer in peers) {
            when (val res = syncPeer(peer.peerId)) {
                is AppResult.Ok -> summaries += res.value
                is AppResult.Err -> if (firstError == null) firstError = res
            }
        }
        return if (summaries.isNotEmpty() || firstError == null) {
            AppResult.Ok(summaries)
        } else {
            firstError
        }
    }

    suspend fun syncPeer(peerId: String): AppResult<SyncRunSummary> = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            val peer = db.syncDao().peerById(peerId)
                ?: return@withContext AppResult.Err(AppError.NotFound("Sync target '$peerId' is not configured."))
            val transport = when (val tRes = transportFactory(peer)) {
                is AppResult.Ok -> tRes.value
                is AppResult.Err -> {
                    markPeerError(peer, describeError(tRes.error))
                    return@withContext tRes
                }
            }
            syncWithTransportInternal(peer, transport)
        }
    }

    suspend fun syncWithTransport(
        peerId: String,
        transport: SyncTransport,
    ): AppResult<SyncRunSummary> = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            val existing = db.syncDao().peerById(peerId) ?: SyncPeerStateEntity(
                peerId = peerId,
                backendType = transport.backendType.name,
                endpointUri = transport.endpointDescription,
            ).also { db.syncDao().upsertPeer(it) }
            syncWithTransportInternal(existing, transport)
        }
    }

    private suspend fun syncWithTransportInternal(
        peer: SyncPeerStateEntity,
        transport: SyncTransport,
    ): AppResult<SyncRunSummary> {
        db.syncDao().upsertPeer(peer.copy(status = "SYNCING", lastError = null))
        try {
            // 1. Capture any local DB state changes into sync_changelog with HLC timestamps.
            captureLocalWorkspaceChanges()

            // 2. Push unsynced local changelog entries to device-<localId>.jsonl.
            val localDeviceId = recorder.currentDeviceId()
            val localFileName = SyncTransport.deltaFileNameFor(localDeviceId)
            val unsynced = db.syncDao().unsyncedChanges(limit = MAX_BATCH_CHANGES)
            var pushedCount = 0
            if (unsynced.isNotEmpty()) {
                val linesBuilder = StringBuilder()
                for (row in unsynced) {
                    val secretGuard = WorkspaceBackupCryptoAndSafety.assertContainsNoSecrets(row.payloadJson, row.entityType)
                    if (secretGuard is AppResult.Err) {
                        markPeerError(peer, describeError(secretGuard.error))
                        return secretGuard
                    }
                    val env = SyncDeltaEnvelope.create(
                        changeId = row.changeId,
                        deviceId = row.deviceId,
                        hlc = row.hlcTimestamp,
                        entityType = row.entityType,
                        entityId = row.entityId,
                        op = row.operation,
                        payloadJson = row.payloadJson,
                    )
                    linesBuilder.append(json.encodeToString(SyncDeltaEnvelope.serializer(), env)).append('\n')
                }
                val appendRes = transport.appendToLocalDeviceFile(localFileName, linesBuilder.toString())
                if (appendRes is AppResult.Err) {
                    markPeerError(peer, describeError(appendRes.error))
                    return appendRes
                }
                db.syncDao().markSynced(unsynced.map { it.changeId })
                pushedCount = unsynced.size
            }

            // 3. List remote device-*.jsonl files and pull incremental deltas.
            val remoteFilesRes = transport.listDeviceFiles()
            if (remoteFilesRes is AppResult.Err) {
                markPeerError(peer, describeError(remoteFilesRes.error))
                return remoteFilesRes
            }
            val remoteFiles = (remoteFilesRes as AppResult.Ok).value
                .filter { it.fileName != localFileName && it.remoteDeviceId != localDeviceId }

            val cursorMapSerializer = MapSerializer(String.serializer(), RemoteDeviceCursor.serializer())
            val cursors = runCatching {
                json.decodeFromString(cursorMapSerializer, peer.remoteCursorsJson)
            }.getOrDefault(emptyMap()).toMutableMap()

            val incomingEnvelopes = ArrayList<SyncDeltaEnvelope>()
            for (rf in remoteFiles) {
                val contentRes = transport.readDeviceFile(rf.fileName)
                if (contentRes is AppResult.Err) {
                    markPeerError(peer, describeError(contentRes.error))
                    return contentRes
                }
                val allLines = (contentRes as AppResult.Ok).value
                    .lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toList()
                val prevCursor = cursors[rf.remoteDeviceId]
                val startIndex = if (prevCursor != null && prevCursor.lastLineCount <= allLines.size) {
                    prevCursor.lastLineCount
                } else {
                    0
                }
                var highestRemoteHlc = prevCursor?.lastHlc.orEmpty()
                for (idx in startIndex until allLines.size) {
                    val rawLine = allLines[idx]
                    val env = runCatching {
                        json.decodeFromString(SyncDeltaEnvelope.serializer(), rawLine)
                    }.getOrNull() ?: continue
                    if (env.v > SyncDeltaEnvelope.CURRENT_DELTA_VERSION) continue
                    if (!env.verifyIntegrity()) {
                        markPeerError(peer, "Integrity check failed for delta '${env.changeId}' from ${rf.fileName}.")
                        return AppResult.Err(AppError.Security("Corrupted or tampered sync delta in '${rf.fileName}'."))
                    }
                    val secretCheck = WorkspaceBackupCryptoAndSafety.assertContainsNoSecrets(env.payloadJson, env.entityType)
                    if (secretCheck is AppResult.Err) {
                        markPeerError(peer, describeError(secretCheck.error))
                        return secretCheck
                    }
                    val parsedHlc = HlcTimestamp.parseOrNull(env.hlc) ?: continue
                    recorder.observeRemoteTimestamp(parsedHlc)
                    if (env.hlc > highestRemoteHlc) highestRemoteHlc = env.hlc
                    incomingEnvelopes += env
                }
                cursors[rf.remoteDeviceId] = RemoteDeviceCursor(
                    lastLineCount = allLines.size,
                    lastHlc = highestRemoteHlc,
                )
            }

            // 4. Deterministically merge incoming deltas in causal + HLC order inside one Room transaction.
            val mergeResult = applyIncomingDeltasTransactionally(incomingEnvelopes)

            val now = timeProvider.nowMillis()
            val latestMergedClock = incomingEnvelopes.maxOfOrNull { it.hlc } ?: peer.lastMergedClock
            val updatedPeer = peer.copy(
                lastSyncedAt = now,
                lastMergedClock = latestMergedClock,
                status = "OK",
                lastError = null,
                remoteCursorsJson = json.encodeToString(cursorMapSerializer, cursors),
            )
            db.syncDao().upsertPeer(updatedPeer)

            val summary = SyncRunSummary(
                peerId = peer.peerId,
                backendType = transport.backendType,
                pushedDeltas = pushedCount,
                pulledDeltas = incomingEnvelopes.size,
                appliedRemoteChanges = mergeResult.appliedCount,
                keptNewerLocalChanges = mergeResult.keptLocalCount,
                replayedFsrsCards = mergeResult.replayedCardsCount,
                conflicts = mergeResult.conflicts,
                completedAtMillis = now,
            )
            _recentRuns.value = (listOf(summary) + _recentRuns.value).take(25)
            if (mergeResult.conflicts.isNotEmpty()) {
                _recentConflicts.value = (mergeResult.conflicts + _recentConflicts.value).take(50)
            }
            return AppResult.Ok(summary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = e.message ?: "Unexpected sync failure"
            markPeerError(peer, msg)
            return AppResult.Err(AppError.Storage("BYOS sync failed: $msg", e))
        }
    }

    private fun describeError(error: AppError): String = when (error) {
        is AppError.Authentication -> error.message
        is AppError.Cancelled -> error.message
        is AppError.DocumentCorrupted -> error.message
        is AppError.DocumentProtected -> error.message
        is AppError.FeatureUnavailable -> error.message
        is AppError.Http -> error.message
        is AppError.InvalidResponse -> error.message
        is AppError.Network -> error.message
        is AppError.NotFound -> error.message
        is AppError.PermissionRevoked -> error.message
        is AppError.QuotaExceeded -> error.message
        is AppError.RateLimited -> "Rate limited"
        is AppError.Security -> error.message
        is AppError.Storage -> error.message
        is AppError.TermsNotAccepted -> error.message
        is AppError.Timeout -> error.message
        is AppError.Unknown -> error.message
    }

    private suspend fun markPeerError(peer: SyncPeerStateEntity, message: String) {
        db.syncDao().upsertPeer(
            peer.copy(
                status = "ERROR",
                lastError = message.take(280),
            ),
        )
    }

    // ---- Local State Capture ---------------------------------------------------

    /**
     * Captures any local entity creates/updates not yet reflected as the latest `sync_changelog`
     * snapshot for `(entityType, entityId)` while preserving explicit `DELETE` tombstones.
     */
    suspend fun captureLocalWorkspaceChanges(): Int {
        val pending = ArrayList<PendingSyncMutation>()
        val encoder = Base64.getEncoder()
        val liveIdsByType = HashMap<String, MutableSet<String>>()

        suspend fun enqueueIfChanged(entityType: String, entityId: String, payloadJson: String) {
            liveIdsByType.getOrPut(entityType) { HashSet() }.add(entityId)
            val latest = db.syncDao().latestForEntity(entityType, entityId)
            if (latest != null && latest.operation == SyncOperations.UPSERT && latest.payloadJson == payloadJson) {
                return
            }
            pending += PendingSyncMutation(
                entityType = entityType,
                entityId = entityId,
                operation = SyncOperations.UPSERT,
                payloadJson = payloadJson,
            )
        }

        // Documents (stub metadata without raw PDF bytes or private SAF URIs)
        for (d in db.documentDao().all()) {
            val dto = DocumentSyncStubPayload(
                documentId = d.documentId,
                title = d.title,
                sizeBytes = d.sizeBytes,
                pageCount = d.pageCount,
                mimeType = d.mimeType,
                contentHash = d.contentHash,
                documentRevision = d.documentRevision,
                addedAt = d.addedAt,
                lastOpenedAt = d.lastOpenedAt,
                appearanceOverrideId = d.appearanceOverrideId,
            )
            enqueueIfChanged(
                SyncEntityTypes.DOCUMENT_RECORD,
                d.documentId,
                json.encodeToString(DocumentSyncStubPayload.serializer(), dto),
            )
        }

        for (m in db.documentMetadataDao().getAll()) {
            val dto = DocumentMetadataBackupRecord(
                documentId = m.documentId,
                displayTitle = m.displayTitle,
                authorsJson = m.authorsJson,
                publicationYear = m.publicationYear,
                venue = m.venue,
                volume = m.volume,
                issue = m.issue,
                pages = m.pages,
                doi = m.doi,
                arxivId = m.arxivId,
                isbn = m.isbn,
                citekey = m.citekey,
                abstractText = m.abstractText,
                readingStatus = m.readingStatus,
                pinned = m.pinned,
                domainHint = m.domainHint,
                metadataSource = m.metadataSource,
                updatedAt = m.updatedAt,
            )
            enqueueIfChanged(
                SyncEntityTypes.DOCUMENT_METADATA,
                m.documentId,
                json.encodeToString(DocumentMetadataBackupRecord.serializer(), dto),
            )
        }

        for (p in db.readingPositionDao().all()) {
            val dto = ReadingPositionBackupRecord(p.documentId, p.pageIndex, p.pageOffsetFraction, p.zoom, p.updatedAt)
            enqueueIfChanged(
                SyncEntityTypes.READING_POSITION,
                p.documentId,
                json.encodeToString(ReadingPositionBackupRecord.serializer(), dto),
            )
        }

        for (s in db.libraryShelfDao().listShelves()) {
            val dto = ShelfBackupRecord(s.shelfId, s.name, s.description, s.colorArgb, s.sortOrder, s.createdAt)
            enqueueIfChanged(SyncEntityTypes.LIBRARY_SHELF, s.shelfId, json.encodeToString(ShelfBackupRecord.serializer(), dto))
        }
        for (sm in db.libraryShelfDao().listAllMemberships()) {
            val id = "${sm.shelfId}::${sm.documentId}"
            val dto = ShelfMembershipBackupRecord(sm.shelfId, sm.documentId)
            enqueueIfChanged(SyncEntityTypes.SHELF_DOCUMENT, id, json.encodeToString(ShelfMembershipBackupRecord.serializer(), dto))
        }
        for (bm in db.documentBookmarkDao().all()) {
            val dto = BookmarkBackupRecord(
                bm.bookmarkId, bm.documentId, bm.pageIndex, bm.pageOffsetFraction, bm.label, bm.colorArgb, bm.createdAt, bm.updatedAt,
            )
            enqueueIfChanged(SyncEntityTypes.DOCUMENT_BOOKMARK, bm.bookmarkId, json.encodeToString(BookmarkBackupRecord.serializer(), dto))
        }

        // Ink strokes & brush presets
        for (bp in db.brushPresetDao().all()) {
            val dto = BrushPresetBackupRecord(
                presetId = bp.presetId,
                name = bp.name,
                kind = bp.kind,
                colorArgb = bp.colorArgb,
                thickness = bp.thickness,
                opacity = bp.opacity,
                pressureSensitivity = bp.pressureSensitivity,
                tiltSensitivity = bp.tiltSensitivity,
                pinch = bp.pinch,
                slantDegrees = bp.slantDegrees,
                tipScaleX = bp.tipScaleX,
                tipScaleY = bp.tipScaleY,
                cornerRounding = bp.cornerRounding,
                brushFamilyBase64 = bp.brushFamilyBlob?.let(encoder::encodeToString),
                isBuiltin = bp.isBuiltin,
                sortOrder = bp.sortOrder,
            )
            enqueueIfChanged(SyncEntityTypes.BRUSH_PRESET, bp.presetId, json.encodeToString(BrushPresetBackupRecord.serializer(), dto))
        }
        for (s in db.inkStrokeDao().all()) {
            val dto = InkStrokeBackupRecord(
                strokeId = s.strokeId,
                documentId = s.documentId,
                documentRevision = s.documentRevision,
                pageIndex = s.pageIndex,
                brushPresetId = s.brushPresetId,
                colorArgb = s.colorArgb,
                baseThickness = s.baseThickness,
                opacity = s.opacity,
                pressureSensitivity = s.pressureSensitivity,
                coordinateSpaceVersion = s.coordinateSpaceVersion,
                samplesBase64 = encoder.encodeToString(s.samplesBlob),
                brushFamilyBase64 = s.brushFamilyBlob?.let(encoder::encodeToString),
                boundsLeft = s.boundsLeft,
                boundsTop = s.boundsTop,
                boundsRight = s.boundsRight,
                boundsBottom = s.boundsBottom,
                zOrder = s.zOrder,
                createdAt = s.createdAt,
                updatedAt = s.updatedAt,
            )
            enqueueIfChanged(SyncEntityTypes.INK_STROKE, s.strokeId, json.encodeToString(InkStrokeBackupRecord.serializer(), dto))
        }

        // Research Workspace
        for (cat in db.categoryDao().all()) {
            val dto = CategoryBackupRecord(cat.categoryId, cat.name, cat.colorArgb, cat.sortOrder)
            enqueueIfChanged(SyncEntityTypes.NOTE_CATEGORY, cat.categoryId, json.encodeToString(CategoryBackupRecord.serializer(), dto))
        }
        for (t in db.tagDao().all()) {
            val dto = TagBackupRecord(t.tagId, t.name, t.normalizedName, t.colorArgb, t.createdAt)
            enqueueIfChanged(SyncEntityTypes.TAG, t.tagId, json.encodeToString(TagBackupRecord.serializer(), dto))
        }
        for (col in db.collectionDao().all()) {
            val dto = CollectionBackupRecord(col.collectionId, col.name, col.description, col.createdAt)
            enqueueIfChanged(SyncEntityTypes.COLLECTION, col.collectionId, json.encodeToString(CollectionBackupRecord.serializer(), dto))
        }

        val anchorsByAnn = db.annotationDao().allAnchors().groupBy { it.annotationId }
        for (a in db.annotationDao().allAnnotations()) {
            val payload = AnnotationSyncPayload(
                annotation = AnnotationBackupRecord(
                    annotationId = a.annotationId,
                    documentId = a.documentId,
                    documentRevision = a.documentRevision,
                    type = a.type,
                    authorLocalId = a.authorLocalId,
                    colorArgb = a.colorArgb,
                    opacity = a.opacity,
                    title = a.title,
                    content = a.content,
                    payloadJson = a.payloadJson,
                    createdAt = a.createdAt,
                    updatedAt = a.updatedAt,
                    deletedAt = a.deletedAt,
                    annotationVersion = a.annotationVersion,
                ),
                anchors = anchorsByAnn[a.annotationId].orEmpty().map { ta ->
                    TextAnchorBackupRecord(
                        anchorId = ta.anchorId,
                        annotationId = ta.annotationId,
                        documentId = ta.documentId,
                        documentRevision = ta.documentRevision,
                        ordinal = ta.ordinal,
                        startPageIndex = ta.startPageIndex,
                        endPageIndex = ta.endPageIndex,
                        selectedText = ta.selectedText,
                        exactTextHash = ta.exactTextHash,
                        prefixText = ta.prefixText,
                        suffixText = ta.suffixText,
                        startTextOffset = ta.startTextOffset,
                        endTextOffset = ta.endTextOffset,
                        pageGeometryJson = ta.pageGeometryJson,
                        extractionMethod = ta.extractionMethod,
                        extractionVersion = ta.extractionVersion,
                        anchorVersion = ta.anchorVersion,
                        createdAt = ta.createdAt,
                        updatedAt = ta.updatedAt,
                    )
                },
            )
            enqueueIfChanged(SyncEntityTypes.ANNOTATION, a.annotationId, json.encodeToString(AnnotationSyncPayload.serializer(), payload))
        }

        for (at in db.tagDao().allAssignments()) {
            val dto = AnnotationTagBackupRecord(at.annotationId, at.tagId)
            enqueueIfChanged(
                SyncEntityTypes.ANNOTATION_TAG,
                "${at.annotationId}::${at.tagId}",
                json.encodeToString(AnnotationTagBackupRecord.serializer(), dto),
            )
        }
        for (ci in db.collectionDao().allMemberships()) {
            val dto = CollectionItemBackupRecord(ci.collectionId, ci.annotationId)
            enqueueIfChanged(
                SyncEntityTypes.COLLECTION_ITEM,
                "${ci.collectionId}::${ci.annotationId}",
                json.encodeToString(CollectionItemBackupRecord.serializer(), dto),
            )
        }
        for (th in db.commentDao().allThreads()) {
            val dto = CommentThreadBackupRecord(th.threadId, th.annotationId, th.rootCommentId, th.createdAt, th.updatedAt)
            enqueueIfChanged(SyncEntityTypes.COMMENT_THREAD, th.threadId, json.encodeToString(CommentThreadBackupRecord.serializer(), dto))
        }
        for (cm in db.commentDao().allComments()) {
            val dto = CommentBackupRecord(cm.commentId, cm.threadId, cm.parentCommentId, cm.body, cm.status, cm.createdAt, cm.updatedAt)
            enqueueIfChanged(SyncEntityTypes.COMMENT, cm.commentId, json.encodeToString(CommentBackupRecord.serializer(), dto))
        }
        for (rel in db.relationDao().all()) {
            val dto = RelationBackupRecord(rel.relationId, rel.fromType, rel.fromId, rel.relation, rel.toType, rel.toId, rel.createdAt)
            enqueueIfChanged(SyncEntityTypes.ANNOTATION_RELATION, rel.relationId, json.encodeToString(RelationBackupRecord.serializer(), dto))
        }
        for (sm in db.synthesisMatrixDao().allMatrices()) {
            val dto = SynthesisMatrixBackupRecord(sm.matrixId, sm.title, sm.description, sm.collectionId, sm.createdAt, sm.updatedAt)
            enqueueIfChanged(SyncEntityTypes.SYNTHESIS_MATRIX, sm.matrixId, json.encodeToString(SynthesisMatrixBackupRecord.serializer(), dto))
        }
        for (mc in db.synthesisMatrixDao().allColumns()) {
            val dto = MatrixColumnBackupRecord(mc.columnId, mc.matrixId, mc.title, mc.sortOrder, mc.columnType)
            enqueueIfChanged(SyncEntityTypes.MATRIX_COLUMN, mc.columnId, json.encodeToString(MatrixColumnBackupRecord.serializer(), dto))
        }
        for (cell in db.synthesisMatrixDao().allCells()) {
            val dto = MatrixCellBackupRecord(
                cell.cellId, cell.matrixId, cell.documentId, cell.columnId, cell.content, cell.linkedAnnotationIdsJson, cell.updatedAt,
            )
            enqueueIfChanged(SyncEntityTypes.MATRIX_CELL, cell.cellId, json.encodeToString(MatrixCellBackupRecord.serializer(), dto))
        }

        // FSRS-6 Learning tables
        for (preset in db.schedulerPresetDao().all()) {
            val domain = LearningEntityMappers.toDomain(preset)
            enqueueIfChanged(SyncEntityTypes.SCHEDULER_PRESET, domain.id, json.encodeToString(SchedulerPreset.serializer(), domain))
        }
        for (deck in db.learningDeckDao().all()) {
            val domain = LearningEntityMappers.toDomain(deck)
            enqueueIfChanged(SyncEntityTypes.LEARNING_DECK, domain.id, json.encodeToString(LearningDeck.serializer(), domain))
        }
        for (note in db.learningNoteDao().all()) {
            val domain = LearningEntityMappers.toDomain(note)
            enqueueIfChanged(SyncEntityTypes.LEARNING_NOTE, domain.id, json.encodeToString(LearningNote.serializer(), domain))
        }
        for (lnt in db.learningNoteTagDao().allMappings()) {
            val dto = LearningNoteTagBackupRecord(lnt.noteId, lnt.tagId)
            enqueueIfChanged(
                SyncEntityTypes.LEARNING_NOTE_TAG,
                "${lnt.noteId}::${lnt.tagId}",
                json.encodeToString(LearningNoteTagBackupRecord.serializer(), dto),
            )
        }
        for (card in db.studyCardDao().all()) {
            val domain = LearningEntityMappers.toDomain(card)
            enqueueIfChanged(SyncEntityTypes.STUDY_CARD, domain.id, json.encodeToString(StudyCard.serializer(), domain))
        }
        for (ev in db.reviewEventDao().allIncludingUndone()) {
            val domain = LearningEntityMappers.toDomain(ev)
            enqueueIfChanged(SyncEntityTypes.REVIEW_EVENT, domain.id, json.encodeToString(ReviewEvent.serializer(), domain))
        }
        for (ir in db.incrementalReadingDao().all()) {
            val domain = LearningEntityMappers.toDomain(ir)
            enqueueIfChanged(
                SyncEntityTypes.INCREMENTAL_READING_ITEM,
                domain.id,
                json.encodeToString(IncrementalReadingItem.serializer(), domain),
            )
        }

        // Detect hard-deleted entities whose prior latest changelog entry was UPSERT
        // (excluding DOCUMENT_RECORD and append-only REVIEW_EVENT).
        val nonDeletableTypes = setOf(SyncEntityTypes.DOCUMENT_RECORD, SyncEntityTypes.REVIEW_EVENT)
        val latestByKey = LinkedHashMap<Pair<String, String>, SyncChangelogEntity>()
        for (row in db.syncDao().allChanges()) {
            val key = row.entityType to row.entityId
            val prev = latestByKey[key]
            if (prev == null || row.hlcTimestamp > prev.hlcTimestamp) {
                latestByKey[key] = row
            }
        }
        for ((key, latestRow) in latestByKey) {
            val (type, id) = key
            if (type in nonDeletableTypes) continue
            if (latestRow.operation == SyncOperations.UPSERT) {
                val liveSet = liveIdsByType[type]
                if (liveSet == null || id !in liveSet) {
                    pending += PendingSyncMutation(
                        entityType = type,
                        entityId = id,
                        operation = SyncOperations.DELETE,
                        payloadJson = "{}",
                    )
                }
            }
        }

        return recorder.recordBatch(pending).size
    }

    // ---- Deterministic Remote Merge + FSRS Replay ------------------------------

    private data class MergeBatchOutcome(
        val appliedCount: Int,
        val keptLocalCount: Int,
        val replayedCardsCount: Int,
        val conflicts: List<SyncConflictEvent>,
    )

    private fun causalTier(entityType: String): Int = when (entityType) {
        SyncEntityTypes.DOCUMENT_RECORD -> 0
        SyncEntityTypes.TAG,
        SyncEntityTypes.COLLECTION,
        SyncEntityTypes.NOTE_CATEGORY,
        SyncEntityTypes.LIBRARY_SHELF,
        SyncEntityTypes.BRUSH_PRESET,
        SyncEntityTypes.SCHEDULER_PRESET,
        -> 1
        SyncEntityTypes.DOCUMENT_METADATA,
        SyncEntityTypes.READING_POSITION,
        SyncEntityTypes.SHELF_DOCUMENT,
        SyncEntityTypes.DOCUMENT_BOOKMARK,
        SyncEntityTypes.LEARNING_DECK,
        SyncEntityTypes.SYNTHESIS_MATRIX,
        -> 2
        SyncEntityTypes.ANNOTATION,
        SyncEntityTypes.INK_STROKE,
        SyncEntityTypes.LEARNING_NOTE,
        SyncEntityTypes.MATRIX_COLUMN,
        SyncEntityTypes.INCREMENTAL_READING_ITEM,
        -> 3
        SyncEntityTypes.STUDY_CARD,
        SyncEntityTypes.COMMENT_THREAD,
        SyncEntityTypes.ANNOTATION_TAG,
        SyncEntityTypes.COLLECTION_ITEM,
        SyncEntityTypes.LEARNING_NOTE_TAG,
        SyncEntityTypes.ANNOTATION_RELATION,
        SyncEntityTypes.MATRIX_CELL,
        -> 4
        SyncEntityTypes.COMMENT,
        SyncEntityTypes.REVIEW_EVENT,
        -> 5
        else -> 6
    }

    private suspend fun applyIncomingDeltasTransactionally(
        incoming: List<SyncDeltaEnvelope>,
    ): MergeBatchOutcome {
        if (incoming.isEmpty()) {
            return MergeBatchOutcome(0, 0, 0, emptyList())
        }

        val ordered = incoming.sortedWith(
            compareBy<SyncDeltaEnvelope>({ causalTier(it.entityType) }, { it.hlc }, { it.changeId }),
        )

        var applied = 0
        var keptLocal = 0
        val cardsToReplay = LinkedHashSet<String>()
        val conflicts = ArrayList<SyncConflictEvent>()
        val tagIdRemap = HashMap<String, String>()
        var ftsDirty = false
        val decoder = Base64.getDecoder()
        val now = timeProvider.nowMillis()

        return db.withTransaction {
            val (defaultDeck, defaultPreset) = decks.ensureDefaults()
            templates.ensureDefaultTemplates()

            for (env in ordered) {
                if (db.syncDao().changeById(env.changeId) != null) {
                    continue
                }
                val incomingHlc = HlcTimestamp.parseOrNull(env.hlc) ?: continue

                // Special path for append-only FSRS ReviewEvents: idempotent union by eventId + replayHistory!
                if (env.entityType == SyncEntityTypes.REVIEW_EVENT && env.op == SyncOperations.UPSERT) {
                    val ev = runCatching {
                        json.decodeFromString(ReviewEvent.serializer(), env.payloadJson)
                    }.getOrNull() ?: continue
                    if (db.studyCardDao().byId(ev.cardId) == null) continue

                    val existingEv = db.reviewEventDao().byId(ev.id)
                    if (existingEv == null) {
                        db.reviewEventDao().upsertAll(listOf(LearningEntityMappers.toEntity(ev)))
                        cardsToReplay += ev.cardId
                        applied++
                        conflicts += SyncConflictEvent(
                            entityType = env.entityType,
                            entityId = env.entityId,
                            localHlc = null,
                            remoteHlc = env.hlc,
                            remoteDeviceId = env.deviceId,
                            decision = SyncConflictDecision.FSRS_IDEMPOTENT_REPLAY,
                            timestampMillis = now,
                        )
                    } else {
                        val localLatest = db.syncDao().latestForEntity(env.entityType, env.entityId)
                        val localHlc = HlcTimestamp.parseOrNull(localLatest?.hlcTimestamp)
                        if ((localHlc == null || incomingHlc > localHlc) && ev.undone != existingEv.undone) {
                            db.reviewEventDao().upsertAll(listOf(LearningEntityMappers.toEntity(ev)))
                            cardsToReplay += ev.cardId
                            applied++
                        }
                    }
                    db.syncDao().upsertChange(
                        SyncChangelogEntity(
                            changeId = env.changeId,
                            entityType = env.entityType,
                            entityId = env.entityId,
                            operation = env.op,
                            payloadJson = env.payloadJson,
                            hlcTimestamp = env.hlc,
                            deviceId = env.deviceId,
                            synced = true,
                        ),
                    )
                    continue
                }

                // Standard HLC Last-Writer-Wins comparison against latest entity watermark
                val localLatest = db.syncDao().latestForEntity(env.entityType, env.entityId)
                val localHlc = HlcTimestamp.parseOrNull(localLatest?.hlcTimestamp)
                if (localHlc != null && localHlc > incomingHlc) {
                    keptLocal++
                    conflicts += SyncConflictEvent(
                        entityType = env.entityType,
                        entityId = env.entityId,
                        localHlc = localLatest!!.hlcTimestamp,
                        remoteHlc = env.hlc,
                        remoteDeviceId = env.deviceId,
                        decision = SyncConflictDecision.LOCAL_KEPT_NEWER_HLC,
                        timestampMillis = now,
                    )
                    continue
                }

                val hadLocalConflict = localLatest != null && localLatest.deviceId != env.deviceId
                val didApply = applySingleEntityMutation(
                    env = env,
                    decoder = decoder,
                    tagIdRemap = tagIdRemap,
                    defaultDeckId = defaultDeck.id,
                    cardsToReplay = cardsToReplay,
                    onFtsTouched = { ftsDirty = true },
                )

                if (didApply) {
                    applied++
                    db.syncDao().upsertChange(
                        SyncChangelogEntity(
                            changeId = env.changeId,
                            entityType = env.entityType,
                            entityId = env.entityId,
                            operation = env.op,
                            payloadJson = env.payloadJson,
                            hlcTimestamp = env.hlc,
                            deviceId = env.deviceId,
                            synced = true,
                        ),
                    )
                if (hadLocalConflict && localLatest != null) {
                    conflicts += SyncConflictEvent(
                        entityType = env.entityType,
                        entityId = env.entityId,
                        localHlc = localLatest.hlcTimestamp,
                            remoteHlc = env.hlc,
                            remoteDeviceId = env.deviceId,
                            decision = SyncConflictDecision.REMOTE_APPLIED,
                            timestampMillis = now,
                        )
                    }
                }
            }

            // Deterministic FSRS-6 history replay across all affected study cards
            var replayedCount = 0
            for (cardId in cardsToReplay) {
                if (replayCardHistoryDeterministically(cardId, defaultPreset.id, now)) {
                    replayedCount++
                }
            }

            if (ftsDirty) {
                rebuildResearchFts()
            }

            MergeBatchOutcome(
                appliedCount = applied,
                keptLocalCount = keptLocal,
                replayedCardsCount = replayedCount,
                conflicts = conflicts,
            )
        }
    }

    private suspend fun applySingleEntityMutation(
        env: SyncDeltaEnvelope,
        decoder: Base64.Decoder,
        tagIdRemap: MutableMap<String, String>,
        defaultDeckId: String,
        cardsToReplay: MutableSet<String>,
        onFtsTouched: () -> Unit,
    ): Boolean {
        val isDelete = env.op == SyncOperations.DELETE
        return when (env.entityType) {
            SyncEntityTypes.DOCUMENT_RECORD -> {
                if (isDelete) return false // Never delete user documents silently via delta sync
                val dto = runCatching {
                    json.decodeFromString(DocumentSyncStubPayload.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                val existing = db.documentDao().getById(dto.documentId)
                if (existing != null) {
                    db.documentDao().update(
                        existing.copy(
                            title = dto.title,
                            lastOpenedAt = maxOf(existing.lastOpenedAt, dto.lastOpenedAt),
                            appearanceOverrideId = dto.appearanceOverrideId ?: existing.appearanceOverrideId,
                        ),
                    )
                } else {
                    db.documentDao().upsert(
                        DocumentEntity(
                            documentId = dto.documentId,
                            title = dto.title,
                            sourceUri = "tomevo://synced/document/${dto.documentId}",
                            storageMode = "REFERENCED",
                            localFileName = null,
                            sizeBytes = dto.sizeBytes,
                            pageCount = dto.pageCount,
                            mimeType = dto.mimeType,
                            contentHash = dto.contentHash,
                            documentRevision = dto.documentRevision,
                            addedAt = dto.addedAt,
                            lastOpenedAt = dto.lastOpenedAt,
                            accessRevoked = true,
                            appearanceOverrideId = dto.appearanceOverrideId,
                        ),
                    )
                }
                true
            }

            SyncEntityTypes.DOCUMENT_METADATA -> {
                if (isDelete) {
                    db.documentMetadataDao().delete(env.entityId)
                    return true
                }
                val m = runCatching {
                    json.decodeFromString(DocumentMetadataBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                if (db.documentDao().getById(m.documentId) == null) return false
                db.documentMetadataDao().upsert(
                    DocumentMetadataEntity(
                        documentId = m.documentId,
                        displayTitle = m.displayTitle,
                        authorsJson = m.authorsJson,
                        publicationYear = m.publicationYear,
                        venue = m.venue,
                        volume = m.volume,
                        issue = m.issue,
                        pages = m.pages,
                        doi = m.doi,
                        arxivId = m.arxivId,
                        isbn = m.isbn,
                        citekey = m.citekey,
                        abstractText = m.abstractText,
                        readingStatus = m.readingStatus,
                        pinned = m.pinned,
                        domainHint = m.domainHint,
                        metadataSource = m.metadataSource,
                        updatedAt = m.updatedAt,
                    ),
                )
                true
            }

            SyncEntityTypes.READING_POSITION -> {
                if (isDelete) {
                    db.readingPositionDao().delete(env.entityId)
                    return true
                }
                val p = runCatching {
                    json.decodeFromString(ReadingPositionBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                if (db.documentDao().getById(p.documentId) == null) return false
                db.readingPositionDao().upsert(
                    ReadingPositionEntity(p.documentId, p.pageIndex, p.pageOffsetFraction, p.zoom, p.updatedAt),
                )
                true
            }

            SyncEntityTypes.LIBRARY_SHELF -> {
                if (isDelete) {
                    db.libraryShelfDao().deleteShelf(env.entityId)
                    return true
                }
                val s = runCatching {
                    json.decodeFromString(ShelfBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                db.libraryShelfDao().upsertShelf(
                    LibraryShelfEntity(s.shelfId, s.name, s.description, s.colorArgb, s.sortOrder, s.createdAt),
                )
                true
            }

            SyncEntityTypes.SHELF_DOCUMENT -> {
                val parts = env.entityId.split("::")
                if (isDelete && parts.size == 2) {
                    db.libraryShelfDao().removeDocumentFromShelf(parts[0], parts[1])
                    return true
                }
                val sm = runCatching {
                    json.decodeFromString(ShelfMembershipBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                if (db.libraryShelfDao().getShelf(sm.shelfId) == null || db.documentDao().getById(sm.documentId) == null) {
                    return false
                }
                db.libraryShelfDao().addDocumentToShelf(ShelfDocumentEntity(sm.shelfId, sm.documentId))
                true
            }

            SyncEntityTypes.DOCUMENT_BOOKMARK -> {
                if (isDelete) {
                    db.documentBookmarkDao().delete(env.entityId)
                    return true
                }
                val bm = runCatching {
                    json.decodeFromString(BookmarkBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                if (db.documentDao().getById(bm.documentId) == null) return false
                db.documentBookmarkDao().upsert(
                    DocumentBookmarkEntity(
                        bm.bookmarkId, bm.documentId, bm.pageIndex, bm.pageOffsetFraction,
                        bm.label, bm.colorArgb, bm.createdAt, bm.updatedAt,
                    ),
                )
                true
            }

            SyncEntityTypes.BRUSH_PRESET -> {
                if (isDelete) {
                    db.brushPresetDao().delete(env.entityId)
                    return true
                }
                val bp = runCatching {
                    json.decodeFromString(BrushPresetBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                db.brushPresetDao().upsert(
                    BrushPresetEntity(
                        bp.presetId, bp.name, bp.kind, bp.colorArgb, bp.thickness, bp.opacity,
                        bp.pressureSensitivity, bp.tiltSensitivity, bp.pinch, bp.slantDegrees,
                        bp.tipScaleX, bp.tipScaleY, bp.cornerRounding,
                        bp.brushFamilyBase64?.let(decoder::decode), bp.isBuiltin, bp.sortOrder,
                    ),
                )
                true
            }

            SyncEntityTypes.INK_STROKE -> {
                if (isDelete) {
                    db.inkStrokeDao().deleteById(env.entityId)
                    return true
                }
                val s = runCatching {
                    json.decodeFromString(InkStrokeBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                val samples = runCatching { decoder.decode(s.samplesBase64) }.getOrNull() ?: return false
                db.inkStrokeDao().upsertAll(
                    listOf(
                        InkStrokeEntity(
                            strokeId = s.strokeId,
                            documentId = s.documentId,
                            documentRevision = s.documentRevision,
                            pageIndex = s.pageIndex,
                            brushPresetId = s.brushPresetId,
                            colorArgb = s.colorArgb,
                            baseThickness = s.baseThickness,
                            opacity = s.opacity,
                            pressureSensitivity = s.pressureSensitivity,
                            coordinateSpaceVersion = s.coordinateSpaceVersion,
                            samplesBlob = samples,
                            brushFamilyBlob = s.brushFamilyBase64?.let(decoder::decode),
                            boundsLeft = s.boundsLeft,
                            boundsTop = s.boundsTop,
                            boundsRight = s.boundsRight,
                            boundsBottom = s.boundsBottom,
                            zOrder = s.zOrder,
                            createdAt = s.createdAt,
                            updatedAt = s.updatedAt,
                        ),
                    ),
                )
                true
            }

            SyncEntityTypes.NOTE_CATEGORY -> {
                if (isDelete) {
                    db.categoryDao().delete(env.entityId)
                    return true
                }
                val cat = runCatching {
                    json.decodeFromString(CategoryBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                db.categoryDao().upsert(NoteCategoryEntity(cat.categoryId, cat.name, cat.colorArgb, cat.sortOrder))
                true
            }

            SyncEntityTypes.TAG -> {
                if (isDelete) {
                    db.tagDao().delete(env.entityId)
                    onFtsTouched()
                    return true
                }
                val tag = runCatching {
                    json.decodeFromString(TagBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                val normalized = TagNormalizer.normalize(tag.name).ifBlank { tag.normalizedName.trim().lowercase() }
                if (normalized.isEmpty()) return false
                val byId = db.tagDao().byId(tag.tagId)
                val byNorm = db.tagDao().byNormalizedName(normalized)
                when {
                    byId != null -> {
                        if (byNorm == null || byNorm.tagId == byId.tagId) {
                            db.tagDao().update(
                                byId.copy(
                                    name = tag.name.trim().ifBlank { byId.name },
                                    normalizedName = normalized,
                                    colorArgb = tag.colorArgb ?: byId.colorArgb,
                                ),
                            )
                        }
                        tagIdRemap[tag.tagId] = byId.tagId
                    }
                    byNorm != null -> {
                        tagIdRemap[tag.tagId] = byNorm.tagId
                    }
                    else -> {
                        db.tagDao().insertIgnore(
                            TagEntity(tag.tagId, tag.name.trim(), normalized, tag.colorArgb, tag.createdAt),
                        )
                        tagIdRemap[tag.tagId] = tag.tagId
                    }
                }
                onFtsTouched()
                true
            }

            SyncEntityTypes.COLLECTION -> {
                if (isDelete) {
                    db.collectionDao().delete(env.entityId)
                    return true
                }
                val col = runCatching {
                    json.decodeFromString(CollectionBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                val entity = CollectionEntity(col.collectionId, col.name, col.description, col.createdAt)
                if (db.collectionDao().byId(col.collectionId) != null) {
                    db.collectionDao().update(entity)
                } else {
                    db.collectionDao().insertIgnore(entity)
                }
                true
            }

            SyncEntityTypes.ANNOTATION -> {
                if (isDelete) {
                    db.annotationDao().hardDeleteAnnotation(env.entityId)
                    onFtsTouched()
                    return true
                }
                val payload = runCatching {
                    json.decodeFromString(AnnotationSyncPayload.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                val a = payload.annotation
                if (a.documentId != null && db.documentDao().getById(a.documentId) == null) {
                    return false
                }
                val entity = AnnotationEntity(
                    annotationId = a.annotationId,
                    documentId = a.documentId,
                    documentRevision = a.documentRevision,
                    type = a.type,
                    authorLocalId = a.authorLocalId,
                    colorArgb = a.colorArgb,
                    opacity = a.opacity,
                    title = a.title,
                    content = a.content,
                    payloadJson = a.payloadJson,
                    createdAt = a.createdAt,
                    updatedAt = a.updatedAt,
                    deletedAt = a.deletedAt,
                    annotationVersion = a.annotationVersion,
                )
                if (db.annotationDao().byId(a.annotationId) != null) {
                    // Use UPDATE rather than INSERT OR REPLACE so comment_threads / annotation_tags survive!
                    db.annotationDao().updateAnnotation(entity)
                } else {
                    db.annotationDao().insertAnnotationIgnore(entity)
                }
                db.annotationDao().deleteAnchors(a.annotationId)
                if (payload.anchors.isNotEmpty()) {
                    db.annotationDao().insertAnchors(
                        payload.anchors.map { ta ->
                            TextAnchorEntity(
                                anchorId = ta.anchorId,
                                annotationId = ta.annotationId,
                                documentId = ta.documentId,
                                documentRevision = ta.documentRevision,
                                ordinal = ta.ordinal,
                                startPageIndex = ta.startPageIndex,
                                endPageIndex = ta.endPageIndex,
                                selectedText = ta.selectedText,
                                exactTextHash = ta.exactTextHash,
                                prefixText = ta.prefixText,
                                suffixText = ta.suffixText,
                                startTextOffset = ta.startTextOffset,
                                endTextOffset = ta.endTextOffset,
                                pageGeometryJson = ta.pageGeometryJson,
                                extractionMethod = ta.extractionMethod,
                                extractionVersion = ta.extractionVersion,
                                anchorVersion = ta.anchorVersion,
                                createdAt = ta.createdAt,
                                updatedAt = ta.updatedAt,
                            )
                        },
                    )
                }
                onFtsTouched()
                true
            }

            SyncEntityTypes.ANNOTATION_TAG -> {
                val parts = env.entityId.split("::")
                if (isDelete && parts.size == 2) {
                    val mapped = tagIdRemap[parts[1]] ?: parts[1]
                    db.tagDao().unassign(parts[0], mapped)
                    onFtsTouched()
                    return true
                }
                val at = runCatching {
                    json.decodeFromString(AnnotationTagBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                val mappedTagId = tagIdRemap[at.tagId] ?: at.tagId
                if (db.annotationDao().byId(at.annotationId) == null || db.tagDao().byId(mappedTagId) == null) {
                    return false
                }
                db.tagDao().assign(AnnotationTagEntity(at.annotationId, mappedTagId))
                onFtsTouched()
                true
            }

            SyncEntityTypes.COLLECTION_ITEM -> {
                val parts = env.entityId.split("::")
                if (isDelete && parts.size == 2) {
                    db.collectionDao().removeItem(parts[0], parts[1])
                    return true
                }
                val ci = runCatching {
                    json.decodeFromString(CollectionItemBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                if (db.collectionDao().byId(ci.collectionId) == null || db.annotationDao().byId(ci.annotationId) == null) {
                    return false
                }
                db.collectionDao().addItem(CollectionItemEntity(ci.collectionId, ci.annotationId))
                true
            }

            SyncEntityTypes.COMMENT_THREAD -> {
                if (isDelete) {
                    db.commentDao().deleteThread(env.entityId)
                    onFtsTouched()
                    return true
                }
                val th = runCatching {
                    json.decodeFromString(CommentThreadBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                if (db.annotationDao().byId(th.annotationId) == null) return false
                val entity = CommentThreadEntity(th.threadId, th.annotationId, th.rootCommentId, th.createdAt, th.updatedAt)
                if (db.commentDao().threadById(th.threadId) != null) {
                    db.commentDao().updateThread(entity)
                } else {
                    db.commentDao().insertThreadIgnore(entity)
                }
                onFtsTouched()
                true
            }

            SyncEntityTypes.COMMENT -> {
                if (isDelete) {
                    db.commentDao().deleteComment(env.entityId)
                    onFtsTouched()
                    return true
                }
                val cm = runCatching {
                    json.decodeFromString(CommentBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                if (db.commentDao().threadById(cm.threadId) == null) return false
                val entity = CommentEntity(cm.commentId, cm.threadId, cm.parentCommentId, cm.body, cm.status, cm.createdAt, cm.updatedAt)
                if (db.commentDao().commentById(cm.commentId) != null) {
                    db.commentDao().updateComment(entity)
                } else {
                    db.commentDao().insertCommentIgnore(entity)
                }
                onFtsTouched()
                true
            }

            SyncEntityTypes.ANNOTATION_RELATION -> {
                if (isDelete) {
                    db.relationDao().delete(env.entityId)
                    return true
                }
                val r = runCatching {
                    json.decodeFromString(RelationBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                db.relationDao().upsert(
                    AnnotationRelationEntity(r.relationId, r.fromType, r.fromId, r.relation, r.toType, r.toId, r.createdAt),
                )
                true
            }

            SyncEntityTypes.SYNTHESIS_MATRIX -> {
                if (isDelete) {
                    db.synthesisMatrixDao().deleteMatrix(env.entityId)
                    return true
                }
                val sm = runCatching {
                    json.decodeFromString(SynthesisMatrixBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                val existing = db.synthesisMatrixDao().matrixById(sm.matrixId)
                if (existing != null) {
                    db.synthesisMatrixDao().updateMatrixMeta(sm.matrixId, sm.title, sm.description, sm.updatedAt)
                } else {
                    db.synthesisMatrixDao().upsertMatrix(
                        SynthesisMatrixEntity(sm.matrixId, sm.title, sm.description, sm.collectionId, sm.createdAt, sm.updatedAt),
                    )
                }
                true
            }

            SyncEntityTypes.MATRIX_COLUMN -> {
                if (isDelete) {
                    db.synthesisMatrixDao().deleteColumn(env.entityId)
                    return true
                }
                val col = runCatching {
                    json.decodeFromString(MatrixColumnBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                if (db.synthesisMatrixDao().matrixById(col.matrixId) == null) return false
                val existing = db.synthesisMatrixDao().columnById(col.columnId)
                if (existing != null) {
                    db.synthesisMatrixDao().updateColumn(col.columnId, col.title, col.columnType)
                    db.synthesisMatrixDao().updateColumnSortOrder(col.columnId, col.sortOrder)
                } else {
                    db.synthesisMatrixDao().upsertColumn(
                        MatrixColumnEntity(col.columnId, col.matrixId, col.title, col.sortOrder, col.columnType),
                    )
                }
                true
            }

            SyncEntityTypes.MATRIX_CELL -> {
                if (isDelete) {
                    db.synthesisMatrixDao().deleteCell(env.entityId)
                    return true
                }
                val cell = runCatching {
                    json.decodeFromString(MatrixCellBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                if (db.synthesisMatrixDao().matrixById(cell.matrixId) == null ||
                    db.synthesisMatrixDao().columnById(cell.columnId) == null
                ) {
                    return false
                }
                val existing = db.synthesisMatrixDao().cellFor(cell.matrixId, cell.documentId, cell.columnId)
                db.synthesisMatrixDao().upsertCell(
                    MatrixCellEntity(
                        cellId = existing?.cellId ?: cell.cellId,
                        matrixId = cell.matrixId,
                        documentId = cell.documentId,
                        columnId = cell.columnId,
                        content = cell.content,
                        linkedAnnotationIdsJson = cell.linkedAnnotationIdsJson,
                        updatedAt = cell.updatedAt,
                    ),
                )
                true
            }

            SyncEntityTypes.SCHEDULER_PRESET -> {
                if (isDelete) {
                    db.schedulerPresetDao().deleteNonDefault(env.entityId)
                    return true
                }
                val preset = runCatching {
                    json.decodeFromString(SchedulerPreset.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                if (scheduler.validateConfiguration(preset.configuration).isFailure) return false
                db.schedulerPresetDao().upsert(LearningEntityMappers.toEntity(preset))
                true
            }

            SyncEntityTypes.LEARNING_DECK -> {
                if (isDelete) {
                    db.learningDeckDao().deleteNonDefault(env.entityId)
                    return true
                }
                val deck = runCatching {
                    json.decodeFromString(LearningDeck.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                db.learningDeckDao().upsert(LearningEntityMappers.toEntity(deck))
                true
            }

            SyncEntityTypes.LEARNING_NOTE -> {
                if (isDelete) {
                    db.learningNoteDao().delete(env.entityId)
                    return true
                }
                val note = runCatching {
                    json.decodeFromString(LearningNote.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                db.learningNoteDao().upsert(LearningEntityMappers.toEntity(note))
                true
            }

            SyncEntityTypes.LEARNING_NOTE_TAG -> {
                val parts = env.entityId.split("::")
                if (isDelete && parts.size == 2) {
                    val mapped = tagIdRemap[parts[1]] ?: parts[1]
                    db.learningNoteTagDao().unassign(parts[0], mapped)
                    return true
                }
                val lnt = runCatching {
                    json.decodeFromString(LearningNoteTagBackupRecord.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                val mappedTagId = tagIdRemap[lnt.tagId] ?: lnt.tagId
                if (db.learningNoteDao().byId(lnt.noteId) == null || db.tagDao().byId(mappedTagId) == null) {
                    return false
                }
                db.learningNoteTagDao().assign(LearningNoteTagEntity(lnt.noteId, mappedTagId))
                true
            }

            SyncEntityTypes.STUDY_CARD -> {
                if (isDelete) {
                    db.studyCardDao().delete(env.entityId)
                    return true
                }
                val card = runCatching {
                    json.decodeFromString(StudyCard.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                if (db.learningNoteDao().byId(card.learningNoteId) == null) return false
                val safeDeckId = if (db.learningDeckDao().byId(card.deckId) != null) card.deckId else defaultDeckId
                db.studyCardDao().upsert(LearningEntityMappers.toEntity(card.copy(deckId = safeDeckId)))
                cardsToReplay += card.id
                true
            }

            SyncEntityTypes.INCREMENTAL_READING_ITEM -> {
                if (isDelete) {
                    db.incrementalReadingDao().delete(env.entityId)
                    return true
                }
                val ir = runCatching {
                    json.decodeFromString(IncrementalReadingItem.serializer(), env.payloadJson)
                }.getOrNull() ?: return false
                db.incrementalReadingDao().upsert(LearningEntityMappers.toEntity(ir))
                true
            }

            else -> false
        }
    }

    private suspend fun replayCardHistoryDeterministically(
        cardId: String,
        fallbackPresetId: String,
        nowMillis: Long,
    ): Boolean {
        val card = db.studyCardDao().byId(cardId) ?: return false
        val deck = db.learningDeckDao().byId(card.deckId)
        val presetEntity = deck?.schedulerPresetId?.let { db.schedulerPresetDao().byId(it) }
            ?: db.schedulerPresetDao().byId(fallbackPresetId)
        val preset = presetEntity?.let(LearningEntityMappers::toDomain) ?: return false

        val activeEvents = db.reviewEventDao().forCardActive(cardId)
            .sortedWith(compareBy({ it.reviewedAt }, { it.eventId }))

        if (activeEvents.isEmpty()) {
            if (db.cardSchedulingStateDao().byCardId(cardId) == null) {
                val newState = SchedulerMemoryState(
                    learningState = LearningState.NEW,
                    dueAtMillis = card.createdAt,
                    schedulerVersion = preset.configuration.schedulerVersion.id,
                    schedulerPresetId = preset.id,
                    updatedAtMillis = nowMillis,
                )
                db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity(cardId, newState))
            }
            return false
        }

        val records = activeEvents.mapNotNull { ev ->
            val grade = runCatching { RecallGrade.valueOf(ev.grade) }.getOrNull() ?: return@mapNotNull null
            HistoricalReviewRecord(
                grade = grade,
                reviewedAtMillis = ev.reviewedAt,
            )
        }
        val replayed = scheduler.replayHistory(
            cardId = cardId,
            createdAt = Instant.ofEpochMilli(card.createdAt),
            reviews = records,
            configuration = preset.configuration,
            presetId = preset.id,
        )
        db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity(cardId, replayed))
        return true
    }

    private suspend fun rebuildResearchFts() {
        db.researchFtsDao().deleteAll()
        val docsById = db.documentDao().all().associate { it.documentId to it.title }
        val activeAnnotations = db.annotationDao().allAnnotations().filter { it.deletedAt == null }
        if (activeAnnotations.isEmpty()) return

        val rows = ArrayList<ResearchFtsEntity>(activeAnnotations.size)
        for (ann in activeAnnotations) {
            val anchors = db.annotationDao().anchorsFor(ann.annotationId)
            val tags = db.tagDao().tagsFor(ann.annotationId)
            val threads = db.commentDao().threadsWithCommentsForAnnotation(ann.annotationId)
            val commentsText = threads.flatMap { it.comments }.joinToString(" ") { it.body }
            val body = listOfNotNull(ann.content, commentsText.takeIf { it.isNotBlank() }).joinToString("\n")
            rows += ResearchFtsEntity(
                annotationId = ann.annotationId,
                title = ann.title.orEmpty(),
                body = body,
                quote = anchors.joinToString(" ") { it.selectedText },
                tags = tags.joinToString(" ") { it.name },
                documentTitle = ann.documentId?.let { docsById[it] }.orEmpty(),
            )
        }
        if (rows.isNotEmpty()) {
            db.researchFtsDao().insertAll(rows)
        }
    }

    companion object {
        const val DEFAULT_SAF_PEER_ID: String = "saf-primary"
        const val DEFAULT_WEBDAV_PEER_ID: String = "webdav-primary"
        const val MAX_BATCH_CHANGES: Int = 5_000
    }
}
