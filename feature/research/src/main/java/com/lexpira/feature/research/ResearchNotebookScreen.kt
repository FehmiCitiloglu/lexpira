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
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.ResearchSortOrder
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
) {
    val strings = LocalAppStrings.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var showExport by rememberSaveable { mutableStateOf(false) }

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
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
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
                        onSortChange = viewModel::setSort,
                        onGroupingChange = viewModel::setGrouping,
                        onSelectRow = viewModel::selectRow,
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
                            onNavigateToSource = onNavigateToSource,
                            onEditNote = onEditNote,
                            onDeleteNote = { viewModel.deleteNote(detail.annotation.id) },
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
                    onSortChange = viewModel::setSort,
                    onGroupingChange = viewModel::setGrouping,
                    onSelectRow = viewModel::selectRow,
                    onOpenFilters = { showFilters = true },
                    modifier = Modifier.fillMaxSize(),
                )
                val detail = (state.selection as? ResearchNotebookViewModel.SelectionState.Detail)?.detail
                if (detail != null) {
                    ModalBottomSheet(onDismissRequest = viewModel::clearSelection) {
                        NoteDetailCard(
                            detail = detail,
                            onNavigateToSource = onNavigateToSource,
                            onEditNote = onEditNote,
                            onDeleteNote = { viewModel.deleteNote(detail.annotation.id) },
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
            onReset = { viewModel.setFilter(com.lexpira.core.annotation.model.ResearchFilter()) },
            onDismiss = { showFilters = false },
        )
    }

    if (showExport) {
        ResearchExportDialog(
            exportState = state.exportState,
            restoreReport = state.restoreReport,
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
}

// ---- list pane ---------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotebookListPane(
    state: ResearchNotebookViewModel.UiState,
    onQueryChange: (String) -> Unit,
    onSortChange: (ResearchSortOrder) -> Unit,
    onGroupingChange: (NotebookGrouping) -> Unit,
    onSelectRow: (com.lexpira.core.annotation.model.AnnotationId) -> Unit,
    onOpenFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val listState = rememberLazyListState()
    Column(modifier = modifier.padding(horizontal = 12.dp)) {
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            singleLine = true,
            label = { Text(strings.research.searchNotesPlaceholder) },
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
                Text(
                    displayPage(row.pageIndex),
                    style = MaterialTheme.typography.labelMedium,
                )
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

@Composable
private fun NoteDetailCard(
    detail: ResearchNotebookViewModel.NoteDetail,
    onNavigateToSource: (documentId: String, pageIndex: Int) -> Unit,
    onEditNote: (annotationId: String) -> Unit,
    onDeleteNote: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val clipboardManager = LocalClipboardManager.current
    Card(modifier = modifier) {
        Column(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                detail.documentTitle,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${displayPage(detail.pageIndex)} · ${formatTimestamp(detail.annotation.createdAt, strings.locale)}",
                style = MaterialTheme.typography.labelMedium,
            )

            // Immutable source quote, blockquote style.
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
                    "\u201C${detail.annotation.anchors.firstOrNull()?.selectedText.orEmpty()}\u201D",
                    style = MaterialTheme.typography.bodyMedium.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            detail.annotation.content?.takeIf { it.isNotBlank() }?.let { body ->
                HorizontalDivider()
                MarkdownPreview(text = body)
            }

            if (detail.tags.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (tag in detail.tags) {
                        Text(
                            "#${tag.name}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            Text(detail.citation, style = MaterialTheme.typography.bodySmall)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(
                    onClick = {
                        onNavigateToSource(detail.annotation.documentId.value, detail.pageIndex)
                    },
                    label = { Text(strings.research.navigateToSource) },
                )
                AssistChip(
                    onClick = { clipboardManager.setText(AnnotatedString(detail.citation)) },
                    label = { Text(strings.research.copyCitation) },
                )
                AssistChip(
                    onClick = { onEditNote(detail.annotation.id.value) },
                    label = { Text(strings.research.editNote) },
                )
            }
            OutlinedButton(
                onClick = onDeleteNote,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(strings.research.deleteNote, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

// ---- filter sheet ------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(
    state: ResearchNotebookViewModel.UiState,
    onFilterChange: ((com.lexpira.core.annotation.model.ResearchFilter) -> com.lexpira.core.annotation.model.ResearchFilter) -> Unit,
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
            val documents = rows
                .map { it.documentId to it.documentTitle }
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
                val now = remember { System.currentTimeMillis() }
                val day = 24L * 60 * 60 * 1000
                FilterChip(
                    selected = state.filter.createdAfter == null && state.filter.createdBefore == null,
                    onClick = { onFilterChange { it.copy(createdAfter = null, createdBefore = null) } },
                    label = { Text(strings.research.dateAnytime) },
                )
                FilterChip(
                    selected = state.filter.createdAfter == now - 7 * day,
                    onClick = { onFilterChange { it.copy(createdAfter = now - 7 * day, createdBefore = null) } },
                    label = { Text(strings.research.dateLast7Days) },
                )
                FilterChip(
                    selected = state.filter.createdAfter == now - 30 * day,
                    onClick = { onFilterChange { it.copy(createdAfter = now - 30 * day, createdBefore = null) } },
                    label = { Text(strings.research.dateLast30Days) },
                )
                FilterChip(
                    selected = state.filter.createdAfter == now - 365 * day,
                    onClick = { onFilterChange { it.copy(createdAfter = now - 365 * day, createdBefore = null) } },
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