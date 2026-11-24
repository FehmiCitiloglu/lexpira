package com.lexpira.feature.research

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.CategoryId
import com.lexpira.core.annotation.model.CollectionId
import com.lexpira.core.annotation.export.AcademicCitationStyles
import com.lexpira.core.annotation.export.CitationStyleId
import com.lexpira.core.annotation.model.NoteCategory
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType
import com.lexpira.core.annotation.model.ResearchSortOrder
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.designsystem.LocalAppStrings
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Cross-document research notebook.
 *
 * Search is debounced (300ms) against the research search engine; results show
 * snippets with highlighted match ranges, document title, page number rendered
 * as `p. N+1` (pages are 0-based internally — see [displayPage]), the note type
 * badge and tags. Tapping a note opens a detail card with the immutable source
 * quote (blockquote), body, tags, created timestamp and the actions "Navigate to
 * source", "Copy citation" (CitationFormatter), "Edit note" and "Delete note"
 * (soft delete with a Snackbar undo affordance).
 *
 * Adaptive: at >= 840dp width a two-pane layout (filters/list left, detail
 * right); narrower widths use a single pane with the detail in a modal bottom
 * sheet. Scroll position lives in `rememberLazyListState` (saveable) and search
 * state in the ViewModel. This screen never intercepts touch for drawing.
 *
 * "Unanswered research questions" lists notes whose payload note type is
 * [NoteType.QUESTION], sorted by creation date ascending (oldest first) — the
 * rule is owned by [NotebookReducer.unansweredQuestions].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResearchNotebookScreen(
    onNavigateToSource: (documentId: String, pageIndex: Int) -> Unit,
    onBack: () -> Unit,
    viewModel: ResearchNotebookViewModel = hiltViewModel(),
    onEditNote: (annotationId: String) -> Unit = {},
    onCreateSynthesisNote: () -> Unit = {},
    onOpenMatrix: () -> Unit = {},
    onOpenGraph: () -> Unit = {},
) {
    val strings = LocalAppStrings.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var showExport by rememberSaveable { mutableStateOf(false) }
    var showTaxonomy by rememberSaveable { mutableStateOf(false) }
    var showConcepts by rememberSaveable { mutableStateOf(false) }
    var showComparison by rememberSaveable { mutableStateOf(false) }
    var quickCardSeed by remember { mutableStateOf<QuickFsrsCardSeed?>(null) }

    // Refresh when coming back from an edit so result lists reflect changes.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = if (state.pendingUndo != null) strings.common.undo else null,
            withDismissAction = true,
        )
        if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete()
        viewModel.clearMessage()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(strings.research.notebookTitle) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = strings.common.back },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            viewModel.refreshConcepts()
                            showConcepts = true
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .semantics {
                                contentDescription = if (strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH) {
                                    "Araştırma Kavramları"
                                } else {
                                    "Research Concepts"
                                }
                            },
                    ) {
                        Icon(Icons.Default.Psychology, contentDescription = null)
                    }
                    IconButton(
                        onClick = { showComparison = true },
                        modifier = Modifier
                            .size(48.dp)
                            .semantics {
                                contentDescription = if (strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH) {
                                    "Belgeleri Karşılaştır"
                                } else {
                                    "Compare Documents"
                                }
                            },
                    ) {
                        Icon(Icons.Default.CompareArrows, contentDescription = null)
                    }
                    IconButton(
                        onClick = onOpenMatrix,
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = strings.research.workspace2.matrixTitle },
                    ) {
                        Icon(Icons.Default.TableChart, contentDescription = null)
                    }
                    IconButton(
                        onClick = onOpenGraph,
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = strings.research.workspace2.graphTitle },
                    ) {
                        Icon(Icons.Default.Hub, contentDescription = null)
                    }
                    IconButton(
                        onClick = { showTaxonomy = true },
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = strings.research.manageTagsCollectionsBtn },
                    ) {
                        Icon(Icons.Default.Label, contentDescription = null)
                    }
                    IconButton(
                        onClick = { showFilters = true },
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = strings.research.openFiltersDesc },
                    ) {
                        Icon(Icons.Default.FilterList, contentDescription = null)
                    }
                    IconButton(
                        onClick = { showExport = true },
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = strings.research.exportBackupDesc },
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null)
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onCreateSynthesisNote,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text(strings.research.workspace2.newSynthesisNoteBtn) },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        val loadedRows = (state.results as? ResearchNotebookViewModel.ResultsState.Loaded)?.rows.orEmpty()
        BoxWithConstraints(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            val wide = maxWidth >= WIDE_LAYOUT_MIN_WIDTH
            if (wide) {
                Row(modifier = Modifier.fillMaxSize()) {
                    NotebookListPane(
                        state = state,
                        onQueryChange = viewModel::onQueryChange,
                        onSearchTabChange = viewModel::setSearchTab,
                        onSortChange = viewModel::setSort,
                        onGroupingChange = viewModel::setGrouping,
                        onSelectRow = viewModel::selectRow,
                        onNavigateToPdfHit = onNavigateToSource,
                        onOpenFilters = { showFilters = true },
                        modifier = Modifier
                            .width(WIDE_LIST_PANE_WIDTH)
                            .fillMaxHeight(),
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .padding(vertical = 8.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant),
                    )
                    val detail = (state.selection as? ResearchNotebookViewModel.SelectionState.Detail)?.detail
                    if (detail != null) {
                        NoteDetailCard(
                            detail = detail,
                            state = state,
                            candidateTargetNotes = loadedRows.filter { it.annotationId != detail.annotation.id },
                            onNavigateToSource = onNavigateToSource,
                            onEditNote = onEditNote,
                            onDeleteNote = { viewModel.deleteNote(detail.annotation.id) },
                            onSelectRelatedNote = viewModel::selectRow,
                            onAddRelation = viewModel::addRelation,
                            onRemoveRelation = viewModel::removeRelation,
                            onCreateTag = viewModel::createTag,
                            onToggleTag = viewModel::toggleTagOnSelection,
                            onRenameTag = viewModel::renameTag,
                            onRecolorTag = viewModel::recolorTag,
                            onDeleteTag = viewModel::deleteTag,
                            onCreateCollection = { name -> viewModel.createCollection(name, null) },
                            onToggleCollection = viewModel::toggleCollectionOnSelection,
                            onRenameCollection = viewModel::renameCollection,
                            onDeleteCollection = viewModel::deleteCollection,
                            onFilterByCollection = { id -> viewModel.filterByCollection(id) },
                            onSelectCitationStyle = viewModel::setCitationStyle,
                            resolveExcerptFile = viewModel::resolveExcerptFile,
                            onWikiLinkClick = { target ->
                                viewModel.openWikiLinkTarget(target, onNavigateToSource)
                            },
                            onCreateFsrsCard = { d ->
                                val quote = d.annotation.anchors.firstOrNull()?.selectedText.orEmpty().trim()
                                val body = d.annotation.content.orEmpty().trim()
                                quickCardSeed = QuickFsrsCardSeed(
                                    promptFront = d.annotation.title?.takeIf { it.isNotBlank() }
                                        ?: quote.ifBlank { body.take(180) },
                                    answerBack = body.ifBlank { quote },
                                    sourceSentence = quote.ifBlank { body },
                                    documentId = d.annotation.documentId?.value,
                                    documentTitle = d.documentTitle,
                                    documentAnchorId = d.annotation.anchors.firstOrNull()?.id?.value,
                                    sourceAnnotationId = d.annotation.id.value,
                                    pageIndex = d.pageIndex,
                                    tags = d.tags.map { it.name },
                                )
                            },
                            onAddToIncrementalReading = { d ->
                                viewModel.addNoteToIncrementalReading(d)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(16.dp),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                strings.research.selectNotePlaceholder,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            } else {
                NotebookListPane(
                    state = state,
                    onQueryChange = viewModel::onQueryChange,
                    onSearchTabChange = viewModel::setSearchTab,
                    onSortChange = viewModel::setSort,
                    onGroupingChange = viewModel::setGrouping,
                    onSelectRow = viewModel::selectRow,
                    onNavigateToPdfHit = onNavigateToSource,
                    onOpenFilters = { showFilters = true },
                    modifier = Modifier.fillMaxSize(),
                )
                val detail = (state.selection as? ResearchNotebookViewModel.SelectionState.Detail)?.detail
                if (detail != null) {
                    ModalBottomSheet(onDismissRequest = viewModel::clearSelection) {
                        NoteDetailCard(
                            detail = detail,
                            state = state,
                            candidateTargetNotes = loadedRows.filter { it.annotationId != detail.annotation.id },
                            onNavigateToSource = onNavigateToSource,
                            onEditNote = onEditNote,
                            onDeleteNote = { viewModel.deleteNote(detail.annotation.id) },
                            onSelectRelatedNote = viewModel::selectRow,
                            onAddRelation = viewModel::addRelation,
                            onRemoveRelation = viewModel::removeRelation,
                            onCreateTag = viewModel::createTag,
                            onToggleTag = viewModel::toggleTagOnSelection,
                            onRenameTag = viewModel::renameTag,
                            onRecolorTag = viewModel::recolorTag,
                            onDeleteTag = viewModel::deleteTag,
                            onCreateCollection = { name -> viewModel.createCollection(name, null) },
                            onToggleCollection = viewModel::toggleCollectionOnSelection,
                            onRenameCollection = viewModel::renameCollection,
                            onDeleteCollection = viewModel::deleteCollection,
                            onFilterByCollection = { id ->
                                viewModel.clearSelection()
                                viewModel.filterByCollection(id)
                            },
                            onSelectCitationStyle = viewModel::setCitationStyle,
                            resolveExcerptFile = viewModel::resolveExcerptFile,
                            onWikiLinkClick = { target ->
                                viewModel.openWikiLinkTarget(target, onNavigateToSource)
                            },
                            onCreateFsrsCard = { d ->
                                val quote = d.annotation.anchors.firstOrNull()?.selectedText.orEmpty().trim()
                                val body = d.annotation.content.orEmpty().trim()
                                quickCardSeed = QuickFsrsCardSeed(
                                    promptFront = d.annotation.title?.takeIf { it.isNotBlank() }
                                        ?: quote.ifBlank { body.take(180) },
                                    answerBack = body.ifBlank { quote },
                                    sourceSentence = quote.ifBlank { body },
                                    documentId = d.annotation.documentId?.value,
                                    documentTitle = d.documentTitle,
                                    documentAnchorId = d.annotation.anchors.firstOrNull()?.id?.value,
                                    sourceAnnotationId = d.annotation.id.value,
                                    pageIndex = d.pageIndex,
                                    tags = d.tags.map { it.name },
                                )
                            },
                            onAddToIncrementalReading = { d ->
                                viewModel.addNoteToIncrementalReading(d)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                        )
                    }
                }
            }
        }
    }

    if (showFilters) {
        FilterSheet(
            state = state,
            onFilterChange = viewModel::updateFilter,
            onDateRangePresetChange = viewModel::setDateRangePreset,
            onReset = { viewModel.setFilter(com.lexpira.core.annotation.model.ResearchFilter()) },
            onDismiss = { showFilters = false },
        )
    }

    if (showTaxonomy) {
        val selectedDetail = (state.selection as? ResearchNotebookViewModel.SelectionState.Detail)?.detail
        TaxonomyManagementSheet(
            state = state,
            attachedTagIds = selectedDetail?.tags?.map { it.id }?.toSet().orEmpty(),
            memberCollectionIds = selectedDetail?.collections?.map { it.id }?.toSet().orEmpty(),
            onCreateTag = viewModel::createTag,
            onToggleTag = { tagId ->
                if (selectedDetail != null) {
                    viewModel.toggleTagOnSelection(tagId)
                } else {
                    viewModel.updateFilter { filter ->
                        val current = filter.tagIds.orEmpty()
                        val next = if (tagId in current) current - tagId else current + tagId
                        filter.copy(tagIds = next.ifEmpty { null })
                    }
                }
            },
            onRenameTag = viewModel::renameTag,
            onRecolorTag = viewModel::recolorTag,
            onDeleteTag = viewModel::deleteTag,
            onCreateCollection = { name -> viewModel.createCollection(name, null) },
            onToggleCollection = { colId ->
                if (selectedDetail != null) {
                    viewModel.toggleCollectionOnSelection(colId)
                } else {
                    viewModel.filterByCollection(if (state.filter.collectionId == colId) null else colId)
                }
            },
            onRenameCollection = viewModel::renameCollection,
            onDeleteCollection = viewModel::deleteCollection,
            onFilterByCollection = { colId ->
                viewModel.filterByCollection(colId)
                showTaxonomy = false
            },
            onCreateCategory = { name -> viewModel.createCategory(name, null) },
            onDeleteCategory = viewModel::deleteCategory,
            onDismiss = { showTaxonomy = false },
        )
    }

    if (showExport) {
        ResearchExportDialog(
            exportState = state.exportState,
            restoreReport = state.restoreReport,
            selectedCitationStyle = state.selectedCitationStyle,
            onSelectCitationStyle = viewModel::setCitationStyle,
            onPrepareExport = viewModel::prepareExport,
            onWriteToUri = viewModel::writeToUri,
            onImportFromUri = viewModel::importFromUri,
            onClearRestoreReport = viewModel::clearRestoreReport,
            onDismiss = {
                showExport = false
                viewModel.dismissExportState()
            },
        )
    }

    quickCardSeed?.let { seed ->
        QuickFsrsCardSheet(
            seed = seed,
            decks = state.learningDecks,
            aiState = state.quickCardAi,
            onCreateCard = { req ->
                viewModel.createQuickFsrsCard(req)
                quickCardSeed = null
            },
            onPreviewAiProposals = { sourceText, title ->
                viewModel.previewAiCardProposals(sourceText, title)
            },
            onConfirmAiProposals = { preview ->
                viewModel.confirmAiCardProposals(preview, seed.documentId)
            },
            onDismissAiState = viewModel::dismissQuickCardAi,
            onCreateAiProposals = { proposals, deckId, provenance ->
                viewModel.createCardsFromAiProposals(proposals, deckId, seed, provenance)
                quickCardSeed = null
            },
            onAddToIncrementalReading = { excerpt ->
                val detail = (state.selection as? ResearchNotebookViewModel.SelectionState.Detail)?.detail
                if (detail != null) {
                    viewModel.addNoteToIncrementalReading(detail, excerptOverride = excerpt)
                }
                quickCardSeed = null
            },
            onDismiss = {
                quickCardSeed = null
                viewModel.dismissQuickCardAi()
            },
        )
    }

    if (showConcepts) {
        ResearchConceptsSheet(
            concepts = state.concepts,
            documents = state.allDocuments,
            extracting = state.extractingConcepts,
            onExtractLocal = { docId -> viewModel.extractConceptsForDocument(docId, useAi = false) },
            onExtractWithAi = { docId -> viewModel.extractConceptsForDocument(docId, useAi = true) },
            onConfirmConcept = viewModel::confirmConcept,
            onRejectConcept = viewModel::rejectConcept,
            onNavigateToSource = onNavigateToSource,
            onDismiss = { showConcepts = false },
        )
    }

    if (showComparison) {
        DocumentComparisonSheet(
            documents = state.allDocuments,
            selectedDocumentIds = state.comparison.selectedDocumentIds,
            loading = state.comparison.loading,
            report = state.comparison.report,
            error = state.comparison.error,
            onToggleDocument = viewModel::toggleComparisonDocument,
            onRunComparison = viewModel::runDocumentComparison,
            onClearReport = viewModel::clearComparisonReport,
            onNavigateToSource = onNavigateToSource,
            onDismiss = { showComparison = false },
        )
    }
}

// ---- list pane ---------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotebookListPane(
    state: ResearchNotebookViewModel.UiState,
    onQueryChange: (String) -> Unit,
    onSearchTabChange: (ResearchSearchTab) -> Unit,
    onSortChange: (ResearchSortOrder) -> Unit,
    onGroupingChange: (NotebookGrouping) -> Unit,
    onSelectRow: (com.lexpira.core.annotation.model.AnnotationId) -> Unit,
    onNavigateToPdfHit: (documentId: String, pageIndex: Int) -> Unit,
    onOpenFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val tr = strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH
    val listState = rememberLazyListState()
    Column(modifier = modifier.padding(horizontal = 12.dp)) {
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            singleLine = true,
            label = {
                Text(
                    if (state.searchTab == ResearchSearchTab.PDF_CONTENT) {
                        if (tr) "PDF içeriğinde ara…" else "Search inside indexed PDFs…"
                    } else {
                        strings.research.searchNotesPlaceholder
                    },
                )
            },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = strings.research.clearSearchDesc },
                    ) {
                        Icon(Icons.Default.Clear, contentDescription = null)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = state.searchTab == ResearchSearchTab.NOTES,
                onClick = { onSearchTabChange(ResearchSearchTab.NOTES) },
                label = { Text(if (tr) "Notlar" else "Notes") },
            )
            FilterChip(
                selected = state.searchTab == ResearchSearchTab.PDF_CONTENT,
                onClick = { onSearchTabChange(ResearchSearchTab.PDF_CONTENT) },
                label = { Text(if (tr) "PDF İçeriğinde Ara" else "Search in PDF Content") },
            )
        }

        if (state.searchTab == ResearchSearchTab.PDF_CONTENT) {
            when {
                state.pdfSearching -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }
                state.query.isBlank() -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (tr) "Dizinlenmiş PDF'lerin tam metninde çevrimdışı arama yapmak için bir kelime yazın."
                        else "Type a keyword to search full text across locally indexed PDFs offline.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state.pdfHits.isEmpty() -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = strings.research.noSearchResults(state.query),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = state.pdfHits,
                        key = { "${it.documentId}:${it.pageIndex}:${it.stablePageId}" },
                    ) { hit ->
                        PdfSearchHitCard(
                            hit = hit,
                            onClick = { onNavigateToPdfHit(hit.documentId, hit.pageIndex) },
                        )
                    }
                }
            }
            return
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = state.sort == ResearchSortOrder.BY_DATE_DESC,
                onClick = { onSortChange(ResearchSortOrder.BY_DATE_DESC) },
                label = { Text(strings.research.sortNewest) },
            )
            FilterChip(
                selected = state.sort == ResearchSortOrder.BY_DATE_ASC,
                onClick = { onSortChange(ResearchSortOrder.BY_DATE_ASC) },
                label = { Text(strings.research.sortOldest) },
            )
            FilterChip(
                selected = state.sort == ResearchSortOrder.BY_PAGE,
                onClick = { onSortChange(ResearchSortOrder.BY_PAGE) },
                label = { Text(strings.research.sortByPage) },
            )
            FilterChip(
                selected = state.sort == ResearchSortOrder.BY_DOCUMENT,
                onClick = { onSortChange(ResearchSortOrder.BY_DOCUMENT) },
                label = { Text(strings.research.sortByDocument) },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = state.grouping == NotebookGrouping.BY_DOCUMENT,
                onClick = { onGroupingChange(NotebookGrouping.BY_DOCUMENT) },
                label = { Text(strings.research.groupByDocument) },
            )
            FilterChip(
                selected = state.grouping == NotebookGrouping.FLAT,
                onClick = { onGroupingChange(NotebookGrouping.FLAT) },
                label = { Text(strings.research.groupingFlat) },
            )
            Spacer(modifier = Modifier.weight(1f))
            TextButton(onClick = onOpenFilters) { Text(strings.research.filtersBtn) }
        }

        if (state.questions.isNotEmpty()) {
            UnansweredQuestionsCard(
                questions = state.questions,
                onSelectRow = onSelectRow,
            )
        }

        when (val results = state.results) {
            is ResearchNotebookViewModel.ResultsState.Loading -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            is ResearchNotebookViewModel.ResultsState.Empty -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (state.query.isBlank()) {
                        strings.research.noNotesYet
                    } else {
                        strings.research.noSearchResults(state.query)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            is ResearchNotebookViewModel.ResultsState.Failed -> Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(results.message, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { onQueryChange(state.query) }) { Text(strings.common.retry) }
            }
            is ResearchNotebookViewModel.ResultsState.Loaded -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (section in results.sections) {
                    if (section.title != null) {
                        item(key = "header-${section.title}") {
                            Text(
                                section.title,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                    items(
                        items = section.rows,
                        key = { it.annotationId.value },
                    ) { row ->
                        NotebookResultRow(row = row, onClick = { onSelectRow(row.annotationId) })
                    }
                }
            }
        }
    }
}

@Composable
private fun UnansweredQuestionsCard(
    questions: List<NotebookRow>,
    onSelectRow: (com.lexpira.core.annotation.model.AnnotationId) -> Unit,
) {
    val strings = LocalAppStrings.current
    Card(modifier = Modifier
        .fillMaxWidth()
        .padding(vertical = 8.dp)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                strings.research.unansweredQuestionsTitle,
                style = MaterialTheme.typography.titleSmall,
            )
            for (question in questions) {
                Text(
                    text = question.snippet.ifBlank { question.title ?: strings.research.questionFallback },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectRow(question.annotationId) }
                        .padding(vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun NotebookResultRow(
    row: NotebookRow,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    row.documentTitle,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(modifier = Modifier.width(8.dp))
                val strings = LocalAppStrings.current
                if (row.isStandalone) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                    ) {
                        Text(
                            strings.research.workspace2.synthesisNoteBadge,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                } else {
                    Text(
                        displayPage(row.pageIndex),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                row.noteType?.let { noteType ->
                    Spacer(modifier = Modifier.width(8.dp))
                    NoteTypeBadge(noteType)
                }
            }
            row.title?.let { title ->
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                buildHighlightedSnippet(row.snippet, row.matchRanges),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.tags.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (tag in row.tags) {
                        Text(
                            "#${tag.name}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteTypeBadge(noteType: NoteType) {
    val strings = LocalAppStrings.current
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            strings.noteTypeLabel(noteType.name),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/**
 * Renders a search snippet with match ranges highlighted. Ranges are normalized
 * by [SnippetHighlight] (clamped, sorted, merged) before styling.
 */
@Composable
private fun buildHighlightedSnippet(
    snippet: String,
    matchRanges: List<IntRange>,
): AnnotatedString {
    val highlightColor = MaterialTheme.colorScheme.tertiaryContainer
    return buildAnnotatedString {
        for (segment in SnippetHighlight.segments(snippet, matchRanges)) {
            if (segment.isMatch) {
                withStyle(
                    SpanStyle(
                        background = highlightColor,
                        fontWeight = FontWeight.SemiBold,
                    ),
                ) { append(segment.text) }
            } else {
                append(segment.text)
            }
        }
    }
}

// ---- detail card -------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteDetailCard(
    detail: ResearchNotebookViewModel.NoteDetail,
    state: ResearchNotebookViewModel.UiState,
    candidateTargetNotes: List<NotebookRow>,
    onNavigateToSource: (documentId: String, pageIndex: Int) -> Unit,
    onEditNote: (annotationId: String) -> Unit,
    onDeleteNote: () -> Unit,
    onSelectRelatedNote: (AnnotationId) -> Unit,
    onAddRelation: (AnnotationId, RelationType) -> Unit,
    onRemoveRelation: (String) -> Unit,
    onCreateTag: (String, Long?) -> Unit,
    onToggleTag: (TagId) -> Unit,
    onRenameTag: (TagId, String) -> Unit,
    onRecolorTag: (TagId, Long?) -> Unit,
    onDeleteTag: (TagId) -> Unit,
    onCreateCollection: (String) -> Unit,
    onToggleCollection: (CollectionId) -> Unit,
    onRenameCollection: (CollectionId, String) -> Unit,
    onDeleteCollection: (CollectionId) -> Unit,
    onFilterByCollection: (CollectionId) -> Unit,
    onSelectCitationStyle: (CitationStyleId) -> Unit = {},
    resolveExcerptFile: (com.lexpira.core.annotation.model.FigureExcerpt) -> java.io.File? = { null },
    onWikiLinkClick: (String) -> Unit = {},
    onCreateFsrsCard: ((ResearchNotebookViewModel.NoteDetail) -> Unit)? = null,
    onAddToIncrementalReading: ((ResearchNotebookViewModel.NoteDetail) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val w2 = strings.research.workspace2
    val clipboardManager = LocalClipboardManager.current
    var showManageTags by remember(detail.annotation.id) { mutableStateOf(false) }
    var showAddRelationDialog by remember(detail.annotation.id) { mutableStateOf(false) }

    Card(modifier = modifier) {
        Column(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                detail.annotation.title?.takeIf { it.isNotBlank() && detail.annotation.isStandaloneSynthesis }
                    ?: detail.documentTitle,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (detail.annotation.isStandaloneSynthesis) {
                    "${w2.synthesisNoteBadge} · ${formatTimestamp(detail.annotation.createdAt, strings.locale)}"
                } else {
                    "${displayPage(detail.pageIndex)} · ${formatTimestamp(detail.annotation.createdAt, strings.locale)}"
                },
                style = MaterialTheme.typography.labelMedium,
            )

            if (detail.hasAnchorWarning) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.research.anchorWarningBadge,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                        detail.annotation.documentId?.let { docId ->
                            TextButton(
                                onClick = {
                                    onNavigateToSource(docId.value, detail.pageIndex)
                                },
                            ) {
                                Text(strings.research.openInReaderToReanchor)
                            }
                        }
                    }
                }
            }

            // Immutable source quote, blockquote style (shown when present).
            val quoteText = detail.annotation.anchors.firstOrNull()?.selectedText.orEmpty()
            if (quoteText.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "\u201C$quoteText\u201D",
                        style = MaterialTheme.typography.bodyMedium.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            detail.annotation.content?.takeIf { it.isNotBlank() }?.let { body ->
                HorizontalDivider()
                RichAcademicMarkdownView(
                    text = body,
                    excerptsById = detail.excerptsById,
                    resolveExcerptFile = resolveExcerptFile,
                    onWikiLinkClick = onWikiLinkClick,
                    onExcerptClick = { excerpt ->
                        excerpt.documentId?.let { docId ->
                            onNavigateToSource(docId.value, excerpt.pageIndex)
                        }
                    },
                )
            }

            if (detail.tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (tag in detail.tags) {
                        Text(
                            "#${tag.name}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            if (detail.collections.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (collection in detail.collections) {
                        AssistChip(
                            onClick = { onFilterByCollection(collection.id) },
                            label = { Text(collection.name) },
                        )
                    }
                }
            }

            TextButton(onClick = { showManageTags = !showManageTags }) {
                Icon(Icons.Default.Label, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(strings.research.manageTagsCollectionsBtn)
            }

            if (showManageTags) {
                TagsCollectionsPanel(
                    allTags = state.allTags,
                    attachedTagIds = detail.tags.map { it.id }.toSet(),
                    allCollections = state.allCollections,
                    memberCollectionIds = detail.collections.map { it.id }.toSet(),
                    onCreateTag = onCreateTag,
                    onToggleTag = onToggleTag,
                    onRenameTag = onRenameTag,
                    onRecolorTag = onRecolorTag,
                    onDeleteTag = onDeleteTag,
                    onCreateCollection = onCreateCollection,
                    onToggleCollection = onToggleCollection,
                    onRenameCollection = onRenameCollection,
                    onDeleteCollection = onDeleteCollection,
                    onFilterByCollection = onFilterByCollection,
                )
            }

            HorizontalDivider()

            // Relations section
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(strings.research.relationsTitle, style = MaterialTheme.typography.titleSmall)
                TextButton(
                    onClick = { showAddRelationDialog = true },
                    enabled = candidateTargetNotes.isNotEmpty(),
                ) {
                    Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(strings.research.addRelationBtn)
                }
            }

            if (detail.relations.isEmpty()) {
                Text(
                    strings.research.noRelationsYet,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (rel in detail.relations) {
                        val isOutgoing = rel.fromId == detail.annotation.id.value
                        val otherType = if (isOutgoing) rel.toType else rel.fromType
                        val otherId = if (isOutgoing) rel.toId else rel.fromId
                        val otherTitle = detail.relationTargetTitles[otherId] ?: otherId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = otherType == RefType.ANNOTATION) {
                                    onSelectRelatedNote(AnnotationId(otherId))
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = strings.relationTypeLabel(rel.relation.name),
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = otherTitle,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { onRemoveRelation(rel.id) },
                                modifier = Modifier
                                    .size(36.dp)
                                    .semantics { contentDescription = strings.research.removeRelationDesc },
                            ) {
                                Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // Backlinks section (incoming references from other notes)
            Text(w2.backlinksTitle, style = MaterialTheme.typography.titleSmall)
            if (detail.backlinks.isEmpty()) {
                Text(
                    w2.noBacklinksYet,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (backlink in detail.backlinks) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectRelatedNote(backlink.sourceAnnotationId) },
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = MaterialTheme.colorScheme.tertiaryContainer,
                                    ) {
                                        Text(
                                            text = strings.relationTypeLabel(backlink.relation.name),
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                    Text(
                                        text = backlink.sourceTitle,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Text(
                                    text = backlink.sourceDocumentTitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (backlink.snippet.isNotBlank()) {
                                    Text(
                                        text = backlink.snippet,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            RelatedNotesSection(
                suggestions = detail.relatedNotes,
                onOpenNote = onSelectRelatedNote,
                onLinkNote = onAddRelation,
            )

            HorizontalDivider()

            if (detail.sourceReference != null) {
                Text(strings.research.citationStylePickerLabel, style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AcademicCitationStyles.all.forEach { style ->
                        FilterChip(
                            selected = state.selectedCitationStyle == style,
                            onClick = { onSelectCitationStyle(style) },
                            label = { Text(style.label) },
                        )
                    }
                }
            }

            if (detail.citation.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        detail.citation,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                detail.annotation.documentId?.let { docId ->
                    AssistChip(
                        onClick = { onNavigateToSource(docId.value, detail.pageIndex) },
                        label = { Text(strings.research.navigateToSource) },
                    )
                }
                if (detail.citation.isNotBlank()) {
                    AssistChip(
                        onClick = { clipboardManager.setText(AnnotatedString(detail.citation)) },
                        label = { Text(strings.research.copyCitation) },
                    )
                }
                AssistChip(
                    onClick = { onEditNote(detail.annotation.id.value) },
                    label = { Text(strings.research.editNote) },
                )
                if (onCreateFsrsCard != null) {
                    AssistChip(
                        onClick = { onCreateFsrsCard(detail) },
                        label = { Text(strings.learning.ecosystem.createFsrsCardAction) },
                        leadingIcon = { Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    )
                }
                if (onAddToIncrementalReading != null) {
                    AssistChip(
                        onClick = { onAddToIncrementalReading(detail) },
                        label = { Text(strings.learning.ecosystem.addToIncrementalReadingAction) },
                        leadingIcon = { Icon(Icons.Default.AutoStories, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    )
                }
            }
            OutlinedButton(
                onClick = onDeleteNote,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(strings.research.deleteNote, color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (showAddRelationDialog) {
        AddRelationDialog(
            candidates = candidateTargetNotes,
            onConfirm = { targetId, relationType ->
                onAddRelation(targetId, relationType)
                showAddRelationDialog = false
            },
            onDismiss = { showAddRelationDialog = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddRelationDialog(
    candidates: List<NotebookRow>,
    onConfirm: (AnnotationId, RelationType) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val relationChoices = listOf(
        RelationType.RELATED_TO,
        RelationType.SUPPORTS,
        RelationType.CONTRADICTS,
        RelationType.EXPLAINS,
        RelationType.DERIVED_FROM,
        RelationType.REFERENCES,
    )
    var selectedType by remember { mutableStateOf(RelationType.RELATED_TO) }
    var selectedTarget by remember { mutableStateOf(candidates.firstOrNull()?.annotationId) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.research.addRelationBtn) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(strings.research.relationTypeLabel, style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (relType in relationChoices) {
                        FilterChip(
                            selected = selectedType == relType,
                            onClick = { selectedType = relType },
                            label = { Text(strings.relationTypeLabel(relType.name)) },
                        )
                    }
                }
                Text(strings.research.selectTargetNoteLabel, style = MaterialTheme.typography.labelLarge)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (row in candidates) {
                        val isSelected = selectedTarget == row.annotationId
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedTarget = row.annotationId },
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = row.title?.takeIf { it.isNotBlank() } ?: row.snippet.ifBlank { row.documentTitle },
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${row.documentTitle} · ${displayPage(row.pageIndex)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val target = selectedTarget ?: return@TextButton
                    onConfirm(target, selectedType)
                },
                enabled = selectedTarget != null,
            ) { Text(strings.research.addRelationBtn) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TaxonomyManagementSheet(
    state: ResearchNotebookViewModel.UiState,
    attachedTagIds: Set<TagId>,
    memberCollectionIds: Set<CollectionId>,
    onCreateTag: (String, Long?) -> Unit,
    onToggleTag: (TagId) -> Unit,
    onRenameTag: (TagId, String) -> Unit,
    onRecolorTag: (TagId, Long?) -> Unit,
    onDeleteTag: (TagId) -> Unit,
    onCreateCollection: (String) -> Unit,
    onToggleCollection: (CollectionId) -> Unit,
    onRenameCollection: (CollectionId, String) -> Unit,
    onDeleteCollection: (CollectionId) -> Unit,
    onFilterByCollection: (CollectionId) -> Unit,
    onCreateCategory: (String) -> Unit,
    onDeleteCategory: (CategoryId) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var newCategoryName by remember { mutableStateOf("") }
    var deleteCategoryTarget by remember { mutableStateOf<NoteCategory?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TagsCollectionsPanel(
                allTags = state.allTags,
                attachedTagIds = attachedTagIds,
                allCollections = state.allCollections,
                memberCollectionIds = memberCollectionIds,
                onCreateTag = onCreateTag,
                onToggleTag = onToggleTag,
                onRenameTag = onRenameTag,
                onRecolorTag = onRecolorTag,
                onDeleteTag = onDeleteTag,
                onCreateCollection = onCreateCollection,
                onToggleCollection = onToggleCollection,
                onRenameCollection = onRenameCollection,
                onDeleteCollection = onDeleteCollection,
                onFilterByCollection = onFilterByCollection,
            )

            HorizontalDivider()

            Text(strings.research.categoriesTitle, style = MaterialTheme.typography.titleSmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (category in state.allCategories) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AssistChip(
                            onClick = {},
                            label = { Text(category.name) },
                        )
                        IconButton(
                            onClick = { deleteCategoryTarget = category },
                            modifier = Modifier
                                .size(36.dp)
                                .semantics {
                                    contentDescription = strings.research.deleteCategoryTitle(category.name)
                                },
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newCategoryName,
                    onValueChange = { newCategoryName = it },
                    singleLine = true,
                    label = { Text(strings.research.newCategoryLabel) },
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        val trimmed = newCategoryName.trim()
                        if (trimmed.isNotEmpty()) {
                            onCreateCategory(trimmed)
                            newCategoryName = ""
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .semantics { contentDescription = strings.research.createCategoryDesc },
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                }
            }
        }
    }

    deleteCategoryTarget?.let { cat ->
        AlertDialog(
            onDismissRequest = { deleteCategoryTarget = null },
            title = { Text(strings.research.deleteCategoryTitle(cat.name)) },
            text = { Text(strings.research.deleteCategoryText) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteCategory(cat.id)
                        deleteCategoryTarget = null
                    },
                ) { Text(strings.common.delete) }
            },
            dismissButton = {
                TextButton(onClick = { deleteCategoryTarget = null }) { Text(strings.common.cancel) }
            },
        )
    }
}

// ---- filter sheet ------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(
    state: ResearchNotebookViewModel.UiState,
    onFilterChange: ((com.lexpira.core.annotation.model.ResearchFilter) -> com.lexpira.core.annotation.model.ResearchFilter) -> Unit,
    onDateRangePresetChange: (DateRangePreset) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(strings.research.filtersSheetTitle, style = MaterialTheme.typography.titleMedium)

            Text(strings.research.documentFilterLabel, style = MaterialTheme.typography.labelLarge)
            val rows = (state.results as? ResearchNotebookViewModel.ResultsState.Loaded)?.rows.orEmpty()
            val documents = (state.allDocuments.map { it.documentId to it.title } +
                rows.mapNotNull { r -> r.documentId?.let { it to r.documentTitle } })
                .distinctBy { it.first.value }
                .sortedBy { it.second.lowercase(strings.locale) }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.filter.documentId == null,
                    onClick = { onFilterChange { it.copy(documentId = null) } },
                    label = { Text(strings.research.allDocuments) },
                )
                for ((documentId, title) in documents) {
                    FilterChip(
                        selected = state.filter.documentId == documentId,
                        onClick = {
                            onFilterChange { it.copy(documentId = documentId) }
                        },
                        label = {
                            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                    )
                }
            }

            Text(strings.research.annotationTypeLabel, style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (type in AnnotationType.entries.filter { it.isNoteBearing }) {
                    val selected = state.filter.types?.contains(type) == true
                    FilterChip(
                        selected = selected,
                        onClick = {
                            onFilterChange { filter ->
                                val current = filter.types.orEmpty()
                                filter.copy(
                                    types = if (selected) current - type else current + type,
                                ).let { if (it.types?.isEmpty() == true) it.copy(types = null) else it }
                            }
                        },
                        label = { Text(strings.annotationTypeLabel(type.name)) },
                    )
                }
            }

            Text(strings.research.noteTypeLabel, style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (noteType in NoteType.entries) {
                    val selected = state.filter.noteTypes?.contains(noteType) == true
                    FilterChip(
                        selected = selected,
                        onClick = {
                            onFilterChange { filter ->
                                val current = filter.noteTypes.orEmpty()
                                filter.copy(
                                    noteTypes = if (selected) current - noteType else current + noteType,
                                ).let { if (it.noteTypes?.isEmpty() == true) it.copy(noteTypes = null) else it }
                            }
                        },
                        label = { Text(strings.noteTypeLabel(noteType.name)) },
                    )
                }
            }

            Text(strings.research.tagsFilterLabel, style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (tag in state.allTags) {
                    val selected = state.filter.tagIds?.contains(tag.id) == true
                    FilterChip(
                        selected = selected,
                        onClick = {
                            onFilterChange { filter ->
                                val current = filter.tagIds.orEmpty()
                                filter.copy(
                                    tagIds = if (selected) current - tag.id else current + tag.id,
                                ).let { if (it.tagIds?.isEmpty() == true) it.copy(tagIds = null) else it }
                            }
                        },
                        label = { Text("#${tag.name}") },
                    )
                }
            }

            Text(strings.research.collectionFilterLabel, style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.filter.collectionId == null,
                    onClick = { onFilterChange { it.copy(collectionId = null) } },
                    label = { Text(strings.research.allCollections) },
                )
                for (collection in state.allCollections) {
                    FilterChip(
                        selected = state.filter.collectionId == collection.id,
                        onClick = { onFilterChange { it.copy(collectionId = collection.id) } },
                        label = { Text(collection.name) },
                    )
                }
            }

            Text(strings.research.dateRangeLabel, style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.dateRangePreset == DateRangePreset.ANYTIME,
                    onClick = { onDateRangePresetChange(DateRangePreset.ANYTIME) },
                    label = { Text(strings.research.dateAnytime) },
                )
                FilterChip(
                    selected = state.dateRangePreset == DateRangePreset.LAST_7_DAYS,
                    onClick = { onDateRangePresetChange(DateRangePreset.LAST_7_DAYS) },
                    label = { Text(strings.research.dateLast7Days) },
                )
                FilterChip(
                    selected = state.dateRangePreset == DateRangePreset.LAST_30_DAYS,
                    onClick = { onDateRangePresetChange(DateRangePreset.LAST_30_DAYS) },
                    label = { Text(strings.research.dateLast30Days) },
                )
                FilterChip(
                    selected = state.dateRangePreset == DateRangePreset.LAST_YEAR,
                    onClick = { onDateRangePresetChange(DateRangePreset.LAST_YEAR) },
                    label = { Text(strings.research.dateLastYear) },
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onReset) { Text(strings.research.resetFilters) }
                TextButton(onClick = onDismiss) { Text(strings.common.done) }
            }
        }
    }
}

// ---- shared helpers -----------------------------------------------------------

internal fun formatTimestamp(
    millis: Long,
    locale: Locale = Locale.getDefault(),
): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(Date(millis))

private val WIDE_LAYOUT_MIN_WIDTH = 840.dp
private val WIDE_LIST_PANE_WIDTH = 440.dp