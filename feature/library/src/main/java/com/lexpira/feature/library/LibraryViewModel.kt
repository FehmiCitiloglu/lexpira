package com.lexpira.feature.library

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.common.preferences.UserPreferencesStore
import com.lexpira.core.common.timer.FocusTimerManager
import com.lexpira.core.common.timer.FocusTimerPreset
import com.lexpira.core.common.timer.FocusTimerState
import com.lexpira.core.document.DocumentDeletionImpact
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.DocumentMetadataReader
import com.lexpira.core.document.DocumentRepository
import com.lexpira.core.document.DocumentSource
import com.lexpira.core.document.LibraryDocument
import com.lexpira.core.document.bibliography.BibImportMatchReport
import com.lexpira.core.document.bibliography.BibTexRisCodec
import com.lexpira.core.document.bibliography.BibliographicMetadata
import com.lexpira.core.document.bibliography.BibliographyRepository
import com.lexpira.core.document.bibliography.DocumentReadingStats
import com.lexpira.core.document.bibliography.ExtractedIdentifiers
import com.lexpira.core.document.bibliography.IdentifierExtractor
import com.lexpira.core.document.bibliography.LibraryReadingSummary
import com.lexpira.core.document.bibliography.LibraryShelf
import com.lexpira.core.document.bibliography.MetadataLookupQuery
import com.lexpira.core.document.bibliography.MetadataSource
import com.lexpira.core.document.bibliography.ReadingStatus
import com.lexpira.core.document.bibliography.ReadingStatsCalculator
import com.lexpira.core.document.bibliography.RemoteLookupPreview
import com.lexpira.core.document.bibliography.RemoteMetadataResolver
import com.lexpira.core.document.bibliography.ResolvedMetadataCandidate
import com.lexpira.core.pdf.PdfThumbnailGenerator
import com.lexpira.core.pdf.rag.PdfFullTextIndexScheduler
import com.lexpira.core.pdf.rag.PdfFullTextSearchHit
import com.lexpira.core.pdf.rag.PdfFullTextSearchService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

enum class LibraryViewMode {
    GRID,
    TABLE,
}

sealed interface LibraryFilter {
    data object All : LibraryFilter
    data object Pinned : LibraryFilter
    data class Status(val status: ReadingStatus) : LibraryFilter
    data class Shelf(val shelfId: String) : LibraryFilter
}

data class LibraryItem(
    val document: LibraryDocument,
    val metadata: BibliographicMetadata?,
    val shelfIds: Set<String>,
    val noteCount: Int,
    val readingStats: DocumentReadingStats?,
) {
    val displayTitle: String get() = metadata?.effectiveTitle(document.title) ?: document.title
    val effectiveStatus: ReadingStatus
        get() = metadata?.readingStatus ?: when {
            document.progress >= 0.96f && document.pageCount > 0 -> ReadingStatus.COMPLETED
            document.progress > 0.01f -> ReadingStatus.READING
            else -> ReadingStatus.TO_READ
        }
    val isPinned: Boolean get() = metadata?.pinned == true
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val repository: DocumentRepository,
    private val bibliographyRepository: BibliographyRepository,
    private val preferencesStore: UserPreferencesStore,
    private val thumbnailGenerator: PdfThumbnailGenerator,
    private val metadataReader: DocumentMetadataReader,
    private val remoteMetadataResolver: RemoteMetadataResolver,
    private val focusTimerManager: FocusTimerManager,
    private val pdfFullTextSearchService: PdfFullTextSearchService,
    private val pdfFullTextIndexScheduler: PdfFullTextIndexScheduler,
) : ViewModel() {

    private val _pdfContentSearchMode = MutableStateFlow(false)
    val pdfContentSearchMode: StateFlow<Boolean> = _pdfContentSearchMode.asStateFlow()

    private val _pdfContentHits = MutableStateFlow<List<PdfFullTextSearchHit>>(emptyList())
    val pdfContentHits: StateFlow<List<PdfFullTextSearchHit>> = _pdfContentHits.asStateFlow()

    private val _isSearchingPdfContent = MutableStateFlow(false)
    val isSearchingPdfContent: StateFlow<Boolean> = _isSearchingPdfContent.asStateFlow()

    private val _isIndexingPaused = MutableStateFlow(false)
    val isIndexingPaused: StateFlow<Boolean> = _isIndexingPaused.asStateFlow()

    val indexStatuses = pdfFullTextSearchService.observeIndexStatuses()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var pdfContentSearchJob: Job? = null

    data class PendingDeletion(
        val document: LibraryDocument,
        val impact: DocumentDeletionImpact,
    )

    data class PendingBibliographyExport(
        val fileName: String,
        val mimeType: String,
        val text: String,
        val count: Int,
    )

    data class UiState(
        val items: List<LibraryItem> = emptyList(),
        val totalDocumentCount: Int = 0,
        val shelves: List<LibraryShelf> = emptyList(),
        val activeFilter: LibraryFilter = LibraryFilter.All,
        val viewMode: LibraryViewMode = LibraryViewMode.GRID,
        val sort: LibrarySort = LibrarySort.RECENTLY_OPENED,
        val searchQuery: String = "",
        val selectedDocumentIds: Set<String> = emptySet(),
        val readingSummary: LibraryReadingSummary = LibraryReadingSummary(0L, 0, 0, 0, 0, emptyMap()),
        val isLoading: Boolean = true,
        val message: String? = null,
    ) {
        val isMultiSelectActive: Boolean get() = selectedDocumentIds.isNotEmpty()
    }

    private val searchQuery = MutableStateFlow("")
    private val activeFilter = MutableStateFlow<LibraryFilter>(LibraryFilter.All)
    private val viewMode = MutableStateFlow(LibraryViewMode.GRID)
    private val selectedDocumentIds = MutableStateFlow<Set<String>>(emptySet())
    private val message = MutableStateFlow<String?>(null)
    private val copyImports = MutableStateFlow(true)

    private val _pendingDeletion = MutableStateFlow<PendingDeletion?>(null)
    val pendingDeletion: StateFlow<PendingDeletion?> = _pendingDeletion.asStateFlow()

    private val _pendingBibImport = MutableStateFlow<BibImportMatchReport?>(null)
    val pendingBibImport: StateFlow<BibImportMatchReport?> = _pendingBibImport.asStateFlow()

    private val _pendingExport = MutableStateFlow<PendingBibliographyExport?>(null)
    val pendingExport: StateFlow<PendingBibliographyExport?> = _pendingExport.asStateFlow()

    val focusTimerState: StateFlow<FocusTimerState> = focusTimerManager.state

    private val libraryDataFlow = preferencesStore.preferences.flatMapLatest { prefs ->
        copyImports.value = prefs.copyImportedDocuments
        combine(
            repository.observeLibrary(prefs.librarySort),
            bibliographyRepository.observeAllMetadata(),
            bibliographyRepository.observeShelves(),
            bibliographyRepository.observeShelfDocumentMemberships(),
            combine(
                bibliographyRepository.observeAllReadingSessions(),
                bibliographyRepository.observeAnnotationCounts(),
            ) { sessions, counts -> sessions to counts },
        ) { docs, metaMap, shelves, shelfDocs, (sessions, noteCounts) ->
            LibraryRawSnapshot(
                sort = prefs.librarySort,
                documents = docs,
                metadataByDocId = metaMap,
                shelves = shelves,
                shelfMemberships = shelfDocs,
                readingSessions = sessions,
                noteCounts = noteCounts,
            )
        }
    }

    private val uiControlsFlow = combine(
        searchQuery,
        activeFilter,
        viewMode,
        selectedDocumentIds,
        message,
    ) { query, filter, mode, selected, msg ->
        LibraryUiControls(query, filter, mode, selected, msg)
    }

    val uiState: StateFlow<UiState> = combine(libraryDataFlow, uiControlsFlow) { data, controls ->
        val summary = ReadingStatsCalculator.compute(
            documents = data.documents,
            metadataByDocId = data.metadataByDocId,
            sessions = data.readingSessions,
        )

        val shelfIdsByDoc = HashMap<String, MutableSet<String>>()
        data.shelfMemberships.forEach { (shelfId, docIds) ->
            docIds.forEach { docId ->
                shelfIdsByDoc.getOrPut(docId) { LinkedHashSet() }.add(shelfId)
            }
        }

        val allItems = data.documents.map { doc ->
            LibraryItem(
                document = doc,
                metadata = data.metadataByDocId[doc.id.value],
                shelfIds = shelfIdsByDoc[doc.id.value].orEmpty(),
                noteCount = data.noteCounts[doc.id.value] ?: 0,
                readingStats = summary.perDocument[doc.id.value],
            )
        }

        val filteredByScope = when (val f = controls.filter) {
            LibraryFilter.All -> allItems
            LibraryFilter.Pinned -> allItems.filter { it.isPinned }
            is LibraryFilter.Status -> allItems.filter { it.effectiveStatus == f.status }
            is LibraryFilter.Shelf -> {
                val memberIds = data.shelfMemberships[f.shelfId].orEmpty()
                allItems.filter { it.document.id.value in memberIds }
            }
        }

        val query = controls.query.trim()
        val searched = if (query.isEmpty()) {
            filteredByScope
        } else {
            filteredByScope.filter { matchesRichQuery(it, query) }
        }

        // Pinned papers float cleanly to the top while preserving active sort order inside each group
        val ordered = searched.sortedByDescending { it.isPinned }

        val validSelected = controls.selectedIds.intersect(data.documents.map { it.id.value }.toSet())

        UiState(
            items = ordered,
            totalDocumentCount = data.documents.size,
            shelves = data.shelves,
            activeFilter = controls.filter,
            viewMode = controls.viewMode,
            sort = data.sort,
            searchQuery = controls.query,
            selectedDocumentIds = validSelected,
            readingSummary = summary,
            isLoading = false,
            message = controls.message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = UiState(),
    )

    private fun matchesRichQuery(item: LibraryItem, rawQuery: String): Boolean {
        val q = rawQuery.trim()
        val meta = item.metadata
        if (q.startsWith("@")) {
            val keyNeedle = q.removePrefix("@").trim()
            if (keyNeedle.isEmpty()) return !meta?.citekey.isNullOrBlank()
            val citekey = meta?.effectiveCitekey(item.document.title).orEmpty()
            return citekey.contains(keyNeedle, ignoreCase = true)
        }
        if (item.document.title.contains(q, ignoreCase = true)) return true
        if (meta?.displayTitle?.contains(q, ignoreCase = true) == true) return true
        if (meta?.citekey?.contains(q, ignoreCase = true) == true) return true
        if (meta?.venue?.contains(q, ignoreCase = true) == true) return true
        if (meta?.doi?.contains(q, ignoreCase = true) == true) return true
        if (meta?.arxivId?.contains(q, ignoreCase = true) == true) return true
        if (meta?.publicationYear?.toString()?.contains(q) == true) return true
        if (meta?.authors?.any {
                it.family.contains(q, ignoreCase = true) ||
                    it.given.contains(q, ignoreCase = true) ||
                    it.displayFull().contains(q, ignoreCase = true)
            } == true
        ) {
            return true
        }
        return false
    }

    // ---- Cover thumbnails ------------------------------------------------------

    suspend fun loadCoverThumbnail(document: LibraryDocument): Bitmap? {
        if (document.accessRevoked) return null
        val source = (repository.resolveSource(document.id) as? AppResult.Ok)?.value ?: return null
        return thumbnailGenerator.coverThumbnailFor(
            documentId = document.id.value,
            contentHash = document.contentHash,
            source = source,
        )
    }

    // ---- Search / sort / view / filter ----------------------------------------

    fun setSearchQuery(query: String) {
        searchQuery.value = query
        if (_pdfContentSearchMode.value) {
            triggerPdfContentSearch(query)
        }
    }

    fun setPdfContentSearchMode(enabled: Boolean) {
        _pdfContentSearchMode.value = enabled
        if (enabled) {
            triggerPdfContentSearch(searchQuery.value)
        } else {
            pdfContentSearchJob?.cancel()
            _pdfContentHits.value = emptyList()
            _isSearchingPdfContent.value = false
        }
    }

    fun indexAllDocumentsNow() {
        _isIndexingPaused.value = false
        pdfFullTextIndexScheduler.enqueueAllPending()
    }

    fun togglePauseIndexing() {
        val nextPaused = !_isIndexingPaused.value
        _isIndexingPaused.value = nextPaused
        if (nextPaused) {
            pdfFullTextIndexScheduler.pauseIndexing()
        } else {
            pdfFullTextIndexScheduler.resumeIndexing()
        }
    }

    private fun triggerPdfContentSearch(query: String) {
        pdfContentSearchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _pdfContentHits.value = emptyList()
            _isSearchingPdfContent.value = false
            return
        }
        pdfContentSearchJob = viewModelScope.launch {
            _isSearchingPdfContent.value = true
            delay(200L)
            _pdfContentHits.value = pdfFullTextSearchService.searchPdfContent(trimmed, limit = 60)
            _isSearchingPdfContent.value = false
        }
    }

    fun setSort(sort: LibrarySort) {
        viewModelScope.launch { preferencesStore.setLibrarySort(sort) }
    }

    fun setFilter(filter: LibraryFilter) {
        activeFilter.value = filter
    }

    fun toggleViewMode() {
        viewMode.update { if (it == LibraryViewMode.GRID) LibraryViewMode.TABLE else LibraryViewMode.GRID }
    }

    // ---- Multi-select & bulk operations ---------------------------------------

    fun toggleSelectDocument(documentId: String) {
        selectedDocumentIds.update { current ->
            if (documentId in current) current - documentId else current + documentId
        }
    }

    fun startMultiSelect(initialDocId: String? = null) {
        if (initialDocId != null) {
            selectedDocumentIds.update { it + initialDocId }
        } else {
            val first = uiState.value.items.firstOrNull()?.document?.id?.value
            if (first != null) selectedDocumentIds.value = setOf(first)
        }
    }

    fun selectAllVisible() {
        selectedDocumentIds.value = uiState.value.items.map { it.document.id.value }.toSet()
    }

    fun clearSelection() {
        selectedDocumentIds.value = emptySet()
    }

    fun bulkMoveSelectedToShelf(shelfId: String) {
        val ids = selectedDocumentIds.value.map(::DocumentId)
        if (ids.isEmpty()) return
        viewModelScope.launch {
            bibliographyRepository.addDocumentsToShelf(ids, shelfId)
            clearSelection()
        }
    }

    fun bulkSetStatus(status: ReadingStatus) {
        val ids = selectedDocumentIds.value.map(::DocumentId)
        if (ids.isEmpty()) return
        viewModelScope.launch {
            bibliographyRepository.setReadingStatusBulk(ids, status)
            clearSelection()
        }
    }

    fun bulkDeleteSelected() {
        val ids = selectedDocumentIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            ids.forEach { id ->
                thumbnailGenerator.evictForDocument(id)
                repository.delete(DocumentId(id))
            }
            clearSelection()
        }
    }

    // ---- Shelves CRUD ----------------------------------------------------------

    fun createShelf(name: String, description: String?, colorArgb: Int?) {
        viewModelScope.launch {
            bibliographyRepository.createShelf(name, description, colorArgb)
        }
    }

    fun updateShelf(shelf: LibraryShelf) {
        viewModelScope.launch {
            bibliographyRepository.updateShelf(shelf)
        }
    }

    fun deleteShelf(shelfId: String) {
        viewModelScope.launch {
            if ((activeFilter.value as? LibraryFilter.Shelf)?.shelfId == shelfId) {
                activeFilter.value = LibraryFilter.All
            }
            bibliographyRepository.deleteShelf(shelfId)
        }
    }

    fun setDocumentShelves(documentId: String, shelfIds: Set<String>) {
        viewModelScope.launch {
            bibliographyRepository.setDocumentShelves(DocumentId(documentId), shelfIds)
        }
    }

    // ---- Per-document metadata / rename / pin / status -------------------------

    fun setPinned(documentId: String, pinned: Boolean) {
        viewModelScope.launch {
            bibliographyRepository.setPinned(DocumentId(documentId), pinned)
        }
    }

    fun setReadingStatus(documentId: String, status: ReadingStatus) {
        viewModelScope.launch {
            bibliographyRepository.setReadingStatus(DocumentId(documentId), status)
        }
    }

    fun renameDocument(documentId: String, newTitle: String) {
        viewModelScope.launch {
            bibliographyRepository.renameDocument(DocumentId(documentId), newTitle)
        }
    }

    fun saveMetadata(metadata: BibliographicMetadata) {
        viewModelScope.launch {
            bibliographyRepository.upsertMetadata(metadata)
        }
    }

    suspend fun scanDocumentIdentifiersOffline(documentId: String): ExtractedIdentifiers? {
        val source = (repository.resolveSource(DocumentId(documentId)) as? AppResult.Ok)?.value ?: return null
        val localFile = (source as? DocumentSource.LocalCopy)?.let { File(it.absolutePath) }
        val techMeta = (metadataReader.read(source, localFile) as? AppResult.Ok)?.value ?: return null
        return IdentifierExtractor.extract(
            firstPagesText = techMeta.firstPagesText,
            catalogMetadata = techMeta.catalogMetadata,
        )
    }

    fun previewRemoteLookup(query: MetadataLookupQuery): RemoteLookupPreview =
        remoteMetadataResolver.previewRequest(query)

    suspend fun executeRemoteLookupWithConsent(query: MetadataLookupQuery): AppResult<ResolvedMetadataCandidate> =
        remoteMetadataResolver.resolve(query = query, explicitConsent = true)

    // ---- BibTeX / RIS export & Zotero/Mendeley .bib import ---------------------

    fun prepareExportBibTex(onlySelected: Boolean = false) {
        val state = uiState.value
        val targets = if (onlySelected && state.selectedDocumentIds.isNotEmpty()) {
            state.items.filter { it.document.id.value in state.selectedDocumentIds }
        } else {
            state.items
        }
        if (targets.isEmpty()) return
        val bib = BibTexRisCodec.exportBibTex(targets.map { it.document to it.metadata })
        _pendingExport.value = PendingBibliographyExport(
            fileName = "tomevo-library.bib",
            mimeType = "application/x-bibtex",
            text = bib,
            count = targets.size,
        )
        if (onlySelected) clearSelection()
    }

    fun prepareExportRis() {
        val targets = uiState.value.items
        if (targets.isEmpty()) return
        val ris = BibTexRisCodec.exportRis(targets.map { it.document to it.metadata })
        _pendingExport.value = PendingBibliographyExport(
            fileName = "tomevo-library.ris",
            mimeType = "application/x-research-info-systems",
            text = ris,
            count = targets.size,
        )
    }

    fun writePendingExportToUri(uri: Uri) {
        val export = _pendingExport.value ?: return
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(export.text.toByteArray(Charsets.UTF_8))
                    } ?: error("Cannot open output stream")
                }
            }
            _pendingExport.value = null
            message.value = if (result.isSuccess) {
                strings.library.v2.bibExportReady(export.count)
            } else {
                strings.research.writeFailed
            }
        }
    }

    fun consumePendingExport() {
        _pendingExport.value = null
    }

    fun importBibFromUri(uri: Uri) {
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            val rawText = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }
                }.getOrNull()
            }
            if (rawText.isNullOrBlank()) {
                message.value = strings.research.couldNotReadFile
                return@launch
            }
            val parsed = BibTexRisCodec.parseBibTex(rawText)
            val currentItems = uiState.value.items
            val report = BibTexRisCodec.matchImportedEntries(
                entries = parsed,
                documents = currentItems.map { it.document },
                existingMetadata = currentItems.mapNotNull { item ->
                    item.metadata?.let { item.document.id.value to it }
                }.toMap(),
            )
            _pendingBibImport.value = report
        }
    }

    fun applyPendingBibImport() {
        val report = _pendingBibImport.value ?: return
        _pendingBibImport.value = null
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            var updated = 0
            for (match in report.matches) {
                val existing = bibliographyRepository.getMetadata(match.document.id)
                val entry = match.entry
                val merged = BibliographicMetadata(
                    documentId = match.document.id,
                    displayTitle = entry.title ?: existing?.displayTitle,
                    authors = entry.authors.ifEmpty { existing?.authors.orEmpty() },
                    publicationYear = entry.publicationYear ?: existing?.publicationYear,
                    venue = entry.venue ?: existing?.venue,
                    volume = entry.volume ?: existing?.volume,
                    issue = entry.issue ?: existing?.issue,
                    pages = entry.pages ?: existing?.pages,
                    doi = entry.doi ?: existing?.doi,
                    arxivId = entry.arxivId ?: existing?.arxivId,
                    isbn = entry.isbn ?: existing?.isbn,
                    citekey = entry.citekey.takeIf { it.isNotBlank() } ?: existing?.citekey,
                    abstractText = entry.abstractText ?: existing?.abstractText,
                    readingStatus = existing?.readingStatus ?: ReadingStatus.TO_READ,
                    pinned = existing?.pinned ?: false,
                    domainHint = existing?.domainHint,
                    metadataSource = MetadataSource.BIBTEX,
                )
                bibliographyRepository.upsertMetadata(merged)
                updated++
            }
            message.value = strings.library.v2.bibImportApplied(updated)
        }
    }

    fun dismissPendingBibImport() {
        _pendingBibImport.value = null
    }

    // ---- Focus timer delegation ------------------------------------------------

    fun selectFocusPreset(preset: FocusTimerPreset) = focusTimerManager.selectPreset(preset)
    fun toggleFocusTimer() = focusTimerManager.togglePlayPause()
    fun resetFocusTimer() = focusTimerManager.reset()
    fun dismissFocusTimer() = focusTimerManager.dismiss()
    fun acknowledgeFocusDone() = focusTimerManager.acknowledgeCompletion()

    // ---- PDF Import & Delete ---------------------------------------------------

    fun importFromUri(uri: Uri, onImported: (String) -> Unit = {}) {
        importFromUris(listOf(uri), onSingleImported = onImported)
    }

    fun importFromUris(uris: List<Uri>, onSingleImported: (String) -> Unit = {}) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            if (uris.size == 1) {
                when (val result = repository.importFromUriWithStatus(uris.first(), copyToStorage = copyImports.value)) {
                    is AppResult.Ok -> {
                        val outcome = result.value
                        if (!outcome.wasDuplicate) {
                            pdfFullTextIndexScheduler.enqueueDocument(outcome.document.id.value)
                        }
                        message.value = if (outcome.wasDuplicate) {
                            strings.library.duplicateAlreadyInLibrary(outcome.document.title)
                        } else {
                            null
                        }
                        onSingleImported(outcome.document.id.value)
                    }
                    is AppResult.Err -> {
                        message.value = result.error.toUserMessage(strings.library.importFailedFallback)
                    }
                }
            } else {
                var added = 0
                var duplicates = 0
                var lastError: String? = null
                for (uri in uris) {
                    when (val result = repository.importFromUriWithStatus(uri, copyToStorage = copyImports.value)) {
                        is AppResult.Ok -> {
                            if (result.value.wasDuplicate) {
                                duplicates++
                            } else {
                                added++
                                pdfFullTextIndexScheduler.enqueueDocument(result.value.document.id.value)
                            }
                        }
                        is AppResult.Err -> {
                            lastError = result.error.toUserMessage(strings.library.importFailedFallback)
                        }
                    }
                }
                message.value = when {
                    added > 0 || duplicates > 0 -> strings.library.multiImportSummary(added, duplicates)
                    else -> lastError ?: strings.library.importFailedFallback
                }
            }
        }
    }

    fun requestDelete(document: LibraryDocument) {
        viewModelScope.launch {
            val impact = repository.deletionImpact(document.id)
            _pendingDeletion.value = PendingDeletion(document = document, impact = impact)
        }
    }

    fun cancelDelete() {
        _pendingDeletion.value = null
    }

    fun confirmDelete() {
        val target = _pendingDeletion.value?.document ?: return
        _pendingDeletion.value = null
        delete(target.id.value)
    }

    fun delete(documentId: String) {
        viewModelScope.launch {
            thumbnailGenerator.evictForDocument(documentId)
            repository.delete(DocumentId(documentId))
        }
    }

    fun notifyMessage(text: String) {
        message.value = text
    }

    fun clearMessage() {
        message.value = null
    }

    private fun AppError.toUserMessage(fallback: String): String = when (this) {
        is AppError.DocumentCorrupted -> message
        is AppError.DocumentProtected -> message
        is AppError.PermissionRevoked -> message
        is AppError.Storage -> message
        else -> fallback
    }

    private data class LibraryRawSnapshot(
        val sort: LibrarySort,
        val documents: List<LibraryDocument>,
        val metadataByDocId: Map<String, BibliographicMetadata>,
        val shelves: List<LibraryShelf>,
        val shelfMemberships: Map<String, Set<String>>,
        val readingSessions: List<com.lexpira.core.document.bibliography.ReadingSessionRecord>,
        val noteCounts: Map<String, Int>,
    )

    private data class LibraryUiControls(
        val query: String,
        val filter: LibraryFilter,
        val viewMode: LibraryViewMode,
        val selectedIds: Set<String>,
        val message: String?,
    )
}
