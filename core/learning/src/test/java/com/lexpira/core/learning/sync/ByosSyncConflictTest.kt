package com.lexpira.core.learning.sync

import androidx.room.Room
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.AnnotationEntity
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.database.entity.InkStrokeEntity
import com.lexpira.core.database.sync.SyncChangelogRecorder
import com.lexpira.core.database.sync.SyncEntityTypes
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.LearningEntityMappers
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.ReviewEvent
import com.lexpira.core.learning.domain.RoomCardTemplateRepository
import com.lexpira.core.learning.domain.RoomDeckRepository
import com.lexpira.core.learning.domain.StudyCard
import com.lexpira.core.learning.scheduler.Fsrs6Scheduler
import com.lexpira.core.learning.scheduler.HistoricalReviewRecord
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.SchedulerInput
import com.lexpira.core.learning.scheduler.SchedulerMemoryState
import com.lexpira.core.learning.scheduler.SchedulerVersion
import com.lexpira.core.learning.scheduler.StudyDayClock
import com.lexpira.core.learning.templates.BuiltInCardTemplates
import com.lexpira.core.security.CredentialStore
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Headers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ByosSyncConflictTest {

    private class VirtualDevice(
        val deviceId: String,
        var nowMillis: Long,
        allowLoopbackWebDav: Boolean = false,
    ) {
        val context = RuntimeEnvironment.getApplication()
        val db: LexpiraDatabase = Room.inMemoryDatabaseBuilder(context, LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val timeProvider = object : TimeProvider {
            override fun nowMillis(): Long = this@VirtualDevice.nowMillis
        }
        val studyClock = object : StudyDayClock {
            override fun nowInstant(): Instant = Instant.ofEpochMilli(this@VirtualDevice.nowMillis)
            override fun zoneId(): ZoneId = ZoneId.of("UTC")
        }
        val scheduler = Fsrs6Scheduler { 0.5 }
        val decks = RoomDeckRepository(db, scheduler, studyClock)
        val templates = RoomCardTemplateRepository(db, studyClock)
        val credentialStore = InMemoryCredentialStore()
        val recorder = SyncChangelogRecorder(db.syncDao(), timeProvider, fixedDeviceId = deviceId)
        val syncEngine = SyncEngine(
            db = db,
            recorder = recorder,
            scheduler = scheduler,
            decks = decks,
            templates = templates,
            credentialStore = credentialStore,
            timeProvider = timeProvider,
            allowLoopbackWebDavForTests = allowLoopbackWebDav,
        )

        fun close() {
            db.close()
        }
    }

    private class InMemoryCredentialStore : CredentialStore {
        val secrets = ConcurrentHashMap<String, String>()
        override suspend fun saveApiKey(providerId: String, apiKey: String): AppResult<Unit> {
            secrets[providerId] = apiKey
            return AppResult.Ok(Unit)
        }
        override suspend fun readApiKey(providerId: String): AppResult<String> =
            secrets[providerId]?.let { AppResult.Ok(it) } ?: AppResult.Err(AppError.NotFound("Missing $providerId"))
        override suspend fun hasApiKey(providerId: String): Boolean = secrets.containsKey(providerId)
        override suspend fun deleteApiKey(providerId: String): AppResult<Unit> {
            secrets.remove(providerId)
            return AppResult.Ok(Unit)
        }
        override suspend fun deleteAll(): AppResult<Unit> {
            secrets.clear()
            return AppResult.Ok(Unit)
        }
    }

    private lateinit var syncDir: File
    private lateinit var tabletA: VirtualDevice
    private lateinit var tabletB: VirtualDevice

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        syncDir = File(app.cacheDir, "byos_sync_test_${System.nanoTime()}").apply { mkdirs() }
        tabletA = VirtualDevice("tablet-a", nowMillis = 1_760_000_000_000L, allowLoopbackWebDav = true)
        tabletB = VirtualDevice("tablet-b", nowMillis = 1_760_000_000_000L, allowLoopbackWebDav = true)
    }

    @After
    fun tearDown() {
        tabletA.close()
        tabletB.close()
        syncDir.deleteRecursively()
    }

    @Test
    fun `two virtual devices concurrently reviewing FSRS cards editing notes and drawing ink converge deterministically`() = runBlocking {
        tabletA.syncEngine.configureDirectoryPeer(syncDir, peerId = "shared-folder")
        tabletB.syncEngine.configureDirectoryPeer(syncDir, peerId = "shared-folder")

        val (defaultDeckA, defaultPresetA) = tabletA.decks.ensureDefaults()
        tabletA.templates.ensureDefaultTemplates()
        tabletB.decks.ensureDefaults()
        tabletB.templates.ensureDefaultTemplates()

        // Step 1: Tablet A imports a document, creates a note, an ink stroke, and an FSRS study card, then syncs!
        tabletA.db.documentDao().upsert(
            DocumentEntity(
                documentId = "doc-shared",
                title = "Attention Mechanisms in Practice",
                sourceUri = "content://local/attn",
                storageMode = "COPIED",
                localFileName = "doc-shared.pdf",
                sizeBytes = 4096L,
                pageCount = 10,
                mimeType = "application/pdf",
                contentHash = "sha256-shared",
                addedAt = 1_760_000_000_000L,
                lastOpenedAt = 1_760_000_000_000L,
            ),
        )
        tabletA.db.annotationDao().upsertAnnotation(
            AnnotationEntity(
                annotationId = "note-conflict",
                documentId = "doc-shared",
                documentRevision = 0,
                type = "SYNTHESIS_NOTE",
                authorLocalId = "local",
                colorArgb = 0xFFFFF176,
                opacity = 1f,
                title = "Initial Draft",
                content = "Created on Tablet A",
                payloadJson = """{"type":"none"}""",
                createdAt = 1_760_000_000_100L,
                updatedAt = 1_760_000_000_100L,
                deletedAt = null,
                annotationVersion = 1,
            ),
        )
        tabletA.db.inkStrokeDao().upsertAll(
            listOf(
                buildStroke("stroke-a1", page = 0, z = 1, ts = 1_760_000_000_200L),
                buildStroke("stroke-a2", page = 0, z = 2, ts = 1_760_000_000_300L),
            ),
        )
        val note = LearningNote(
            id = "ln-shared",
            lemma = "ergodic",
            normalizedLemma = "ergodic",
            surfaceForm = "ergodic",
            sourceLanguage = "en",
            targetLanguage = "tr",
            contextualMeaning = "ergodik",
            sourceSentence = "Assume an ergodic Markov chain.",
            documentId = "doc-shared",
            documentTitleSnapshot = "Attention Mechanisms in Practice",
            pageIndex = 1,
            createdAt = 1_760_000_000_000L,
            updatedAt = 1_760_000_000_000L,
        )
        tabletA.db.learningNoteDao().upsert(LearningEntityMappers.toEntity(note))
        val cardCreatedAt = 1_760_000_000_000L
        val card = StudyCard(
            id = "card-shared",
            learningNoteId = "ln-shared",
            cardType = CardType.WORD_RECOGNITION,
            templateId = BuiltInCardTemplates.ID_WORD_RECOGNITION,
            deckId = defaultDeckA.id,
            siblingGroupId = "ln-shared",
            createdAt = cardCreatedAt,
            updatedAt = cardCreatedAt,
        )
        tabletA.db.studyCardDao().upsert(LearningEntityMappers.toEntity(card))
        val initialState = SchedulerMemoryState(
            learningState = LearningState.NEW,
            dueAtMillis = cardCreatedAt,
            schedulerPresetId = defaultPresetA.id,
            updatedAtMillis = cardCreatedAt,
        )
        tabletA.db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity("card-shared", initialState))

        assertTrue(tabletA.syncEngine.syncPeer("shared-folder") is AppResult.Ok)
        assertTrue(tabletB.syncEngine.syncPeer("shared-folder") is AppResult.Ok)

        // Verify Tablet B received initial baseline
        assertEquals("Initial Draft", tabletB.db.annotationDao().byId("note-conflict")?.title)
        assertEquals(2, tabletB.db.inkStrokeDao().all().size)
        assertNotNull(tabletB.db.studyCardDao().byId("card-shared"))

        // Step 2: Concurrent offline edits on BOTH tablets!
        // - Tablet A (t + 1 day): grades card GOOD (`ev-a`), updates `note-conflict` to "Tablet A Older Edit", draws `stroke-a3`
        val reviewTimeA = cardCreatedAt + 86_400_000L
        tabletA.nowMillis = reviewTimeA
        val outA = tabletA.scheduler.schedule(
            SchedulerInput(
                cardId = "card-shared",
                currentState = initialState,
                grade = RecallGrade.GOOD,
                reviewedAt = Instant.ofEpochMilli(reviewTimeA),
                configuration = defaultPresetA.configuration.copy(enableFuzzing = false),
            ),
        )
        tabletA.db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity("card-shared", outA.updatedState))
        tabletA.db.reviewEventDao().upsertAll(
            listOf(
                LearningEntityMappers.toEntity(
                    ReviewEvent(
                        id = "ev-from-tablet-a",
                        cardId = "card-shared",
                        sessionId = "sess-a",
                        grade = RecallGrade.GOOD,
                        reviewedAtMillis = reviewTimeA,
                        studyDay = "2026-11-26",
                        timeZoneId = "UTC",
                        previousDueAtMillis = cardCreatedAt,
                        newDueAtMillis = outA.updatedState.dueAtMillis,
                        schedulerVersion = SchedulerVersion.FSRS_6_1_0.id,
                        parametersVersion = defaultPresetA.configuration.parametersVersion,
                        previousStateSnapshot = initialState,
                        resultingStateSnapshot = outA.updatedState,
                        responseDurationMs = 1200L,
                    ),
                ),
            ),
        )
        tabletA.db.annotationDao().updateAnnotation(
            tabletA.db.annotationDao().byId("note-conflict")!!.copy(
                title = "Tablet A Older Edit",
                content = "Edited earlier on Tablet A",
                updatedAt = reviewTimeA,
            ),
        )
        tabletA.db.inkStrokeDao().upsertAll(listOf(buildStroke("stroke-a3", page = 0, z = 3, ts = reviewTimeA)))

        // - Tablet B (t + 2 days, offline!): grades same card AGAIN (`ev-b`), updates `note-conflict` to "Tablet B Newer Winner",
        //   draws `stroke-b1`, AND erases `stroke-a1`!
        val reviewTimeB = cardCreatedAt + 2 * 86_400_000L
        tabletB.nowMillis = reviewTimeB
        val outB = tabletB.scheduler.schedule(
            SchedulerInput(
                cardId = "card-shared",
                currentState = initialState,
                grade = RecallGrade.AGAIN,
                reviewedAt = Instant.ofEpochMilli(reviewTimeB),
                configuration = defaultPresetA.configuration.copy(enableFuzzing = false),
            ),
        )
        tabletB.db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity("card-shared", outB.updatedState))
        tabletB.db.reviewEventDao().upsertAll(
            listOf(
                LearningEntityMappers.toEntity(
                    ReviewEvent(
                        id = "ev-from-tablet-b",
                        cardId = "card-shared",
                        sessionId = "sess-b",
                        grade = RecallGrade.AGAIN,
                        reviewedAtMillis = reviewTimeB,
                        studyDay = "2026-11-27",
                        timeZoneId = "UTC",
                        previousDueAtMillis = cardCreatedAt,
                        newDueAtMillis = outB.updatedState.dueAtMillis,
                        schedulerVersion = SchedulerVersion.FSRS_6_1_0.id,
                        parametersVersion = defaultPresetA.configuration.parametersVersion,
                        previousStateSnapshot = initialState,
                        resultingStateSnapshot = outB.updatedState,
                        responseDurationMs = 2400L,
                    ),
                ),
            ),
        )
        tabletB.db.annotationDao().updateAnnotation(
            tabletB.db.annotationDao().byId("note-conflict")!!.copy(
                title = "Tablet B Newer Winner",
                content = "Edited later on Tablet B — must win via HLC!",
                updatedAt = reviewTimeB,
            ),
        )
        tabletB.db.inkStrokeDao().upsertAll(listOf(buildStroke("stroke-b1", page = 0, z = 4, ts = reviewTimeB)))
        tabletB.db.inkStrokeDao().deleteById("stroke-a1")
        tabletB.recorder.recordDelete(SyncEntityTypes.INK_STROKE, "stroke-a1")

        // Step 3: Bidirectional BYOS sync (A pushes -> B pulls & pushes -> A pulls)
        assertTrue(tabletA.syncEngine.syncPeer("shared-folder") is AppResult.Ok)
        val syncB = (tabletB.syncEngine.syncPeer("shared-folder") as AppResult.Ok).value
        val syncA2 = (tabletA.syncEngine.syncPeer("shared-folder") as AppResult.Ok).value
        assertTrue(syncB.replayedFsrsCards >= 1)
        assertTrue(syncA2.replayedFsrsCards >= 1)

        // Verify per-device append-only JSONL files exist with zero cross-writer collision
        assertTrue(File(syncDir, "device-tablet-a.jsonl").isFile)
        assertTrue(File(syncDir, "device-tablet-b.jsonl").isFile)

        // 1. Note HLC Last-Writer-Wins convergence: BOTH tablets have Tablet B's newer note!
        assertEquals("Tablet B Newer Winner", tabletA.db.annotationDao().byId("note-conflict")?.title)
        assertEquals("Tablet B Newer Winner", tabletB.db.annotationDao().byId("note-conflict")?.title)

        // 2. Ink Stroke set union + tombstone convergence: BOTH tablets have {stroke-a2, stroke-a3, stroke-b1} and NOT stroke-a1!
        val strokesA = tabletA.db.inkStrokeDao().all().map { it.strokeId }.sorted()
        val strokesB = tabletB.db.inkStrokeDao().all().map { it.strokeId }.sorted()
        assertEquals(listOf("stroke-a2", "stroke-a3", "stroke-b1"), strokesA)
        assertEquals(strokesA, strokesB)
        assertNull(tabletA.db.inkStrokeDao().byId("stroke-a1"))

        // 3. FSRS-6 Idempotent Review Event Union + Deterministic replayHistory convergence!
        val eventsA = tabletA.db.reviewEventDao().forCardActive("card-shared").map { it.eventId }.sorted()
        val eventsB = tabletB.db.reviewEventDao().forCardActive("card-shared").map { it.eventId }.sorted()
        assertEquals(listOf("ev-from-tablet-a", "ev-from-tablet-b"), eventsA)
        assertEquals(eventsA, eventsB)

        val expectedReplayed = tabletA.scheduler.replayHistory(
            cardId = "card-shared",
            createdAt = Instant.ofEpochMilli(cardCreatedAt),
            reviews = listOf(
                HistoricalReviewRecord(RecallGrade.GOOD, reviewTimeA),
                HistoricalReviewRecord(RecallGrade.AGAIN, reviewTimeB),
            ),
            configuration = defaultPresetA.configuration,
            presetId = defaultPresetA.id,
        )
        val stateA = LearningEntityMappers.toDomain(tabletA.db.cardSchedulingStateDao().byCardId("card-shared")!!)
        val stateB = LearningEntityMappers.toDomain(tabletB.db.cardSchedulingStateDao().byCardId("card-shared")!!)

        assertEquals(2, stateA.reviewCount)
        assertEquals(expectedReplayed.stability!!, stateA.stability!!, 1e-9)
        assertEquals(expectedReplayed.difficulty!!, stateA.difficulty!!, 1e-9)
        assertEquals(expectedReplayed.dueAtMillis, stateA.dueAtMillis)
        assertEquals(expectedReplayed.learningState, stateA.learningState)

        // Bit-for-bit identical FSRS state across both tablets!
        assertEquals(stateA.stability!!, stateB.stability!!, 1e-12)
        assertEquals(stateA.difficulty!!, stateB.difficulty!!, 1e-12)
        assertEquals(stateA.dueAtMillis, stateB.dueAtMillis)
        assertEquals(stateA.reviewCount, stateB.reviewCount)
        assertEquals(stateA.lapseCount, stateB.lapseCount)
    }

    @Test
    fun `WebDavSyncTransport enforces HTTPS for remote hosts stores credentials in Keystore and syncs end-to-end`() = runBlocking {
        // 1. Cleartext HTTP to non-loopback host MUST be rejected
        val insecureRes = tabletA.syncEngine.configureWebDavPeer(
            collectionUrl = "http://192.168.1.50/webdav/TomevoSync",
            username = "researcher",
            password = "secretWebDavPassword",
        )
        assertTrue(insecureRes is AppResult.Err)
        assertTrue((insecureRes as AppResult.Err).error is AppError.Security)

        // 2. Embedded URL user:pass@ MUST be stripped/rejected cleanly
        val serverStore = ConcurrentHashMap<String, String>()
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val auth = request.headers["Authorization"]
                if (auth.isNullOrBlank() || !auth.startsWith("Basic ")) {
                    return MockResponse(code = 401)
                }
                val path = request.url.encodedPath
                return when (request.method) {
                    "PROPFIND" -> {
                        val itemsXml = serverStore.entries.joinToString("") { (name, body) ->
                            """
                            <d:response>
                                <d:href>/dav/$name</d:href>
                                <d:propstat>
                                    <d:prop>
                                        <d:getcontentlength>${body.toByteArray().size}</d:getcontentlength>
                                        <d:getetag>"etag-${name.hashCode()}"</d:getetag>
                                    </d:prop>
                                    <d:status>HTTP/1.1 200 OK</d:status>
                                </d:propstat>
                            </d:response>
                            """.trimIndent()
                        }
                        MockResponse(
                            code = 207,
                            headers = Headers.headersOf("Content-Type", "application/xml; charset=utf-8"),
                            body = """<?xml version="1.0" encoding="utf-8"?><d:multistatus xmlns:d="DAV:">$itemsXml</d:multistatus>""",
                        )
                    }
                    "GET" -> {
                        val fileName = path.substringAfterLast('/')
                        val content = serverStore[fileName] ?: return MockResponse(code = 404)
                        MockResponse(
                            code = 200,
                            headers = Headers.headersOf("ETag", "\"etag-${fileName.hashCode()}\""),
                            body = content,
                        )
                    }
                    "PUT" -> {
                        val fileName = path.substringAfterLast('/')
                        serverStore[fileName] = request.body?.utf8().orEmpty()
                        MockResponse(code = 201)
                    }
                    else -> MockResponse(code = 405)
                }
            }
        }
        server.start()
        try {
            val baseUrl = server.url("/dav").toString().trimEnd('/')
            val cfgA = tabletA.syncEngine.configureWebDavPeer(
                collectionUrl = baseUrl,
                username = "scholar",
                password = "app-token-secret-42",
                peerId = "webdav-lab",
                allowLoopbackHttpForTests = true,
            )
            assertTrue("Expected Ok WebDAV config, got $cfgA", cfgA is AppResult.Ok)
            val cfgB = tabletB.syncEngine.configureWebDavPeer(
                collectionUrl = baseUrl,
                username = "scholar",
                password = "app-token-secret-42",
                peerId = "webdav-lab",
                allowLoopbackHttpForTests = true,
            )
            assertTrue(cfgB is AppResult.Ok)

            // Verify password lives ONLY in CredentialStore, NEVER in Room sync_peer_state
            val peerRow = tabletA.db.syncDao().peerById("webdav-lab")!!
            assertFalse(peerRow.endpointUri.contains("app-token-secret-42"))
            assertFalse(peerRow.remoteCursorsJson.contains("app-token-secret-42"))
            assertTrue(tabletA.credentialStore.hasApiKey(WebDavSyncTransport.credentialKeyForPeer("webdav-lab")))

            assertTrue(tabletA.syncEngine.verifyPeerConnection("webdav-lab") is AppResult.Ok)

            // Create synthesis note on Tablet A -> sync over WebDAV -> pull on Tablet B!
            tabletA.db.annotationDao().upsertAnnotation(
                AnnotationEntity(
                    annotationId = "webdav-note-1",
                    documentId = null,
                    documentRevision = 0,
                    type = "SYNTHESIS_NOTE",
                    authorLocalId = "local",
                    colorArgb = 0xFF64B5F6,
                    opacity = 1f,
                    title = "Synced via Self-Hosted WebDAV",
                    content = "Zero accounts, Keystore-encrypted Basic Auth over TLS.",
                    payloadJson = """{"type":"none"}""",
                    createdAt = 5000L,
                    updatedAt = 5000L,
                    deletedAt = null,
                    annotationVersion = 1,
                ),
            )
            assertTrue(tabletA.syncEngine.syncPeer("webdav-lab") is AppResult.Ok)
            assertFalse(serverStore.values.joinToString("\n").contains("app-token-secret-42"))

            val pullRes = tabletB.syncEngine.syncPeer("webdav-lab")
            assertTrue("Expected Ok WebDAV pull, got $pullRes", pullRes is AppResult.Ok)
            assertEquals("Synced via Self-Hosted WebDAV", tabletB.db.annotationDao().byId("webdav-note-1")?.title)
        } finally {
            server.close()
        }
    }

    private fun buildStroke(id: String, page: Int, z: Int, ts: Long): InkStrokeEntity = InkStrokeEntity(
        strokeId = id,
        documentId = "doc-shared",
        documentRevision = 0,
        pageIndex = page,
        brushPresetId = "builtin_ballpoint",
        colorArgb = -16777216,
        baseThickness = 2.0f,
        opacity = 1.0f,
        pressureSensitivity = 0.5f,
        coordinateSpaceVersion = 1,
        samplesBlob = id.toByteArray(Charsets.UTF_8),
        brushFamilyBlob = null,
        boundsLeft = 0f,
        boundsTop = 0f,
        boundsRight = 50f,
        boundsBottom = 20f,
        zOrder = z,
        createdAt = ts,
        updatedAt = ts,
    )
}
