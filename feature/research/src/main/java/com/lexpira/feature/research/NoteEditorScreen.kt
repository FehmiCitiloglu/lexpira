package com.lexpira.feature.research

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesomeMosaic
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.Button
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lexpira.core.annotation.graph.WikiLinkCandidate
import com.lexpira.core.annotation.graph.WikiLinkSync
import com.lexpira.core.annotation.model.FigureExcerpt
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.designsystem.LocalAppStrings

/**
 * Rich Academic Research Note Editor (Phase 4):
 * - Supports both document-anchored notes and standalone cross-document synthesis notes.
 * - Keyboard/stylus-friendly formatting toolbar: `H1/H2`, `B`, `I`, `List`, `Task`, `Table`,
 *   `Formula`, `[[Link]]`, `Figure`, `Template` (Keshav 3-Pass, IMRaD, PICO, CASP).
 * - Live `[[` wiki-link autocomplete syncing outgoing `REFERENCES` relations on save.
 * - Rich offline academic Markdown & LaTeX preview with interactive task checkboxes and
 *   clickable `excerpt://` figure embeds. Zero WebView, zero HTML.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NoteEditorScreen(
    annotationId: String?,
    documentId: String,
    pageIndex: Int,
    initialQuote: String,
    onDone: () -> Unit,
    pendingInsertedQuote: Pair<Long, String>? = null,
    onPendingQuoteConsumed: () -> Unit = {},
    onNavigateToSource: ((documentId: String, pageIndex: Int) -> Unit)? = null,
    viewModel: NoteEditorViewModel = hiltViewModel(),
) {
    val strings = LocalAppStrings.current
    val w2 = strings.research.workspace2
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var previewMode by rememberSaveable { mutableStateOf(false) }
    var showTemplatePicker by rememberSaveable { mutableStateOf(false) }
    var showFigurePicker by rememberSaveable { mutableStateOf(false) }

    var textFieldValue by remember {
        mutableStateOf(TextFieldValue(text = state.text, selection = TextRange(state.text.length)))
    }

    // Keep local TextFieldValue in sync when ViewModel updates text (load, undo/redo, template, side quote).
    LaunchedEffect(state.text) {
        if (state.text != textFieldValue.text) {
            val cursor = textFieldValue.selection.end.coerceIn(0, state.text.length)
            textFieldValue = TextFieldValue(text = state.text, selection = TextRange(cursor))
        }
    }

    LaunchedEffect(Unit) {
        viewModel.initialize(annotationId, documentId, pageIndex, initialQuote)
    }

    LaunchedEffect(pendingInsertedQuote, state.loadState) {
        if (pendingInsertedQuote != null && state.loadState is NoteEditorViewModel.LoadState.Ready) {
            viewModel.appendQuotedSnippet(pendingInsertedQuote.second)
            onPendingQuoteConsumed()
        }
    }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearMessage()
    }

    fun applyTextMutation(next: TextFieldValue) {
        textFieldValue = next
        viewModel.onTextChange(next.text)
    }

    fun wrapSelection(prefix: String, suffix: String, placeholder: String) {
        val current = textFieldValue
        val start = current.selection.min.coerceIn(0, current.text.length)
        val end = current.selection.max.coerceIn(0, current.text.length)
        val selected = current.text.substring(start, end).ifEmpty { placeholder }
        val replaced = buildString {
            append(current.text.substring(0, start))
            append(prefix)
            append(selected)
            append(suffix)
            append(current.text.substring(end))
        }
        val newCursorStart = start + prefix.length
        val newCursorEnd = newCursorStart + selected.length
        applyTextMutation(TextFieldValue(replaced, TextRange(newCursorStart, newCursorEnd)))
    }

    fun insertLinePrefix(prefix: String) {
        val current = textFieldValue
        val cursor = current.selection.start.coerceIn(0, current.text.length)
        val lineStart = current.text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0))
            .let { if (it < 0) 0 else it + 1 }
        val updated = current.text.substring(0, lineStart) + prefix + current.text.substring(lineStart)
        applyTextMutation(TextFieldValue(updated, TextRange(cursor + prefix.length)))
    }

    fun insertBlock(snippet: String) {
        val current = textFieldValue
        val pos = current.selection.end.coerceIn(0, current.text.length)
        val before = current.text.substring(0, pos)
        val after = current.text.substring(pos)
        val lead = if (before.isEmpty() || before.endsWith("\n")) "" else "\n"
        val trail = if (after.isEmpty() || after.startsWith("\n")) "" else "\n"
        val inserted = lead + snippet + trail
        val updated = before + inserted + after
        applyTextMutation(TextFieldValue(updated, TextRange((before + inserted).length)))
    }

    fun insertRawAtCursor(token: String) {
        val current = textFieldValue
        val start = current.selection.min.coerceIn(0, current.text.length)
        val end = current.selection.max.coerceIn(0, current.text.length)
        val updated = current.text.substring(0, start) + token + current.text.substring(end)
        applyTextMutation(TextFieldValue(updated, TextRange(start + token.length)))
    }

    val activeWikiMatch = remember(textFieldValue) {
        WikiLinkSync.activeAutocompleteQuery(textFieldValue.text, textFieldValue.selection.end)
    }
    val wikiSuggestions = remember(activeWikiMatch, state.wikiLinkCandidates, state.annotationId) {
        if (activeWikiMatch == null) {
            emptyList()
        } else {
            WikiLinkSync.filterCandidates(
                candidates = state.wikiLinkCandidates,
                query = activeWikiMatch.query,
                excludeAnnotationId = state.annotationId,
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (state.isStandaloneSynthesis) {
                            w2.synthesisNoteBadge
                        } else {
                            strings.research.noteEditorTitle
                        },
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            viewModel.saveNow()
                            onDone()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = strings.research.returnToSourceDesc },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                actions = {
                    IconButton(
                        onClick = viewModel::undo,
                        enabled = state.canUndo,
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = strings.common.undo },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null)
                    }
                    IconButton(
                        onClick = viewModel::redo,
                        enabled = state.canRedo,
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = strings.common.redo },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = null)
                    }
                    Button(
                        onClick = viewModel::saveNow,
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .semantics { contentDescription = strings.research.saveNoteDesc },
                    ) {
                        Text(strings.common.save)
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        when (val loadState = state.loadState) {
            is NoteEditorViewModel.LoadState.Loading -> Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            is NoteEditorViewModel.LoadState.Failed -> Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(loadState.message, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = onDone) { Text(strings.research.returnToSourceBtn) }
            }
            is NoteEditorViewModel.LoadState.Ready -> Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SourceContextHeader(
                    isStandaloneSynthesis = state.isStandaloneSynthesis,
                    documentTitle = state.documentTitle,
                    pageIndex = state.pageIndex,
                    quote = state.quote,
                    createdAt = state.createdAt,
                    shortCitation = state.shortCitation,
                )

                SaveStateLine(saveState = state.saveState)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = !previewMode,
                        onClick = { previewMode = false },
                        label = { Text(strings.research.writeTab) },
                    )
                    FilterChip(
                        selected = previewMode,
                        onClick = { previewMode = true },
                        label = { Text(strings.research.previewTab) },
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(onClick = { viewModel.saveNow(); onDone() }) {
                        Text(if (state.isStandaloneSynthesis) strings.common.done else strings.research.returnToSourceBtn)
                    }
                }

                if (previewMode) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        RichAcademicMarkdownView(
                            text = state.text,
                            excerptsById = state.excerptsById,
                            resolveExcerptFile = viewModel::resolveExcerptFile,
                            onToggleTask = viewModel::toggleTaskAtLine,
                            onExcerptClick = if (onNavigateToSource != null) {
                                { excerpt ->
                                    excerpt.documentId?.let { docId ->
                                        onNavigateToSource(docId.value, excerpt.pageIndex)
                                    }
                                }
                            } else {
                                null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                        )
                    }
                } else {
                    // Rich academic Markdown formatting toolbar
                    EditorFormattingToolbar(
                        onH1 = { insertLinePrefix("# ") },
                        onH2 = { insertLinePrefix("## ") },
                        onBold = { wrapSelection("**", "**", "bold") },
                        onItalic = { wrapSelection("*", "*", "italic") },
                        onList = { insertLinePrefix("- ") },
                        onTask = { insertLinePrefix("- [ ] ") },
                        onTable = {
                            insertBlock(
                                "| Column A | Column B |\n| --- | --- |\n| Value 1 | Value 2 |",
                            )
                        },
                        onFormula = { wrapSelection("\$\$", "\$\$", "\\frac{a}{b} = c") },
                        onWikiLink = { insertRawAtCursor("[[") },
                        onFigure = {
                            viewModel.refreshExcerpts()
                            showFigurePicker = true
                        },
                        onTemplate = { showTemplatePicker = true },
                    )

                    if (activeWikiMatch != null && wikiSuggestions.isNotEmpty()) {
                        WikiLinkAutocompleteCard(
                            suggestions = wikiSuggestions,
                            onPick = { candidate ->
                                val cur = textFieldValue.text
                                val replacement = "[[${candidate.title}]]"
                                val nextText = cur.substring(0, activeWikiMatch.startIndex) +
                                    replacement +
                                    cur.substring(activeWikiMatch.endIndex)
                                val nextCursor = activeWikiMatch.startIndex + replacement.length
                                applyTextMutation(TextFieldValue(nextText, TextRange(nextCursor)))
                            },
                        )
                    }

                    OutlinedTextField(
                        value = textFieldValue,
                        onValueChange = { next -> applyTextMutation(next) },
                        label = { Text(w2.richMarkdownHint) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 260.dp)
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown &&
                                    (event.isCtrlPressed || event.isMetaPressed)
                                ) {
                                    when {
                                        event.key == Key.Z && event.isShiftPressed -> {
                                            viewModel.redo()
                                            true
                                        }
                                        event.key == Key.Z -> {
                                            viewModel.undo()
                                            true
                                        }
                                        event.key == Key.Y -> {
                                            viewModel.redo()
                                            true
                                        }
                                        else -> false
                                    }
                                } else {
                                    false
                                }
                            },
                    )
                }

                HorizontalDivider()

                Text(strings.research.noteTypeLabel, style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (noteType in NoteType.entries) {
                        FilterChip(
                            selected = state.noteType == noteType,
                            onClick = { viewModel.setNoteType(noteType) },
                            label = { Text(strings.noteTypeLabel(noteType.name)) },
                        )
                    }
                }

                Text(strings.research.categoryLabel, style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.categoryId == null,
                        onClick = { viewModel.setCategory(null) },
                        label = { Text(strings.common.none) },
                    )
                    for (category in state.categories.sortedBy { it.sortOrder }) {
                        FilterChip(
                            selected = state.categoryId == category.id.value,
                            onClick = { viewModel.setCategory(category.id.value) },
                            label = { Text(category.name) },
                        )
                    }
                }

                HorizontalDivider()

                TagsCollectionsPanel(
                    allTags = state.availableTags,
                    attachedTagIds = state.tags.map { it.id }.toSet(),
                    allCollections = state.collections,
                    memberCollectionIds = state.memberCollectionIds,
                    onCreateTag = viewModel::createTag,
                    onToggleTag = viewModel::toggleTag,
                    onRenameTag = viewModel::renameTag,
                    onRecolorTag = viewModel::recolorTag,
                    onDeleteTag = viewModel::deleteTag,
                    onCreateCollection = { name -> viewModel.createCollection(name, null) },
                    onToggleCollection = viewModel::toggleCollection,
                    onRenameCollection = viewModel::renameCollection,
                    onDeleteCollection = viewModel::deleteCollection,
                    modifier = Modifier.padding(bottom = 24.dp),
                )
            }
        }
    }

    if (showTemplatePicker) {
        val templates = remember(strings.language) { AcademicNoteTemplates.forLanguage(strings.language) }
        ModalBottomSheet(onDismissRequest = { showTemplatePicker = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.AutoAwesomeMosaic, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(w2.templatePickerTitle, style = MaterialTheme.typography.titleMedium)
                }
                templates.forEach { tpl ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.insertTemplate(tpl)
                                showTemplatePicker = false
                            },
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(tpl.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                tpl.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showFigurePicker) {
        ModalBottomSheet(onDismissRequest = { showFigurePicker = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.Image, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(w2.figureExcerptPickerTitle, style = MaterialTheme.typography.titleMedium)
                }
                if (state.availableExcerpts.isEmpty()) {
                    Text(
                        text = w2.noFigureExcerptsYet,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    state.availableExcerpts.forEach { excerpt ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    insertBlock(excerpt.markdownEmbed())
                                    showFigurePicker = false
                                },
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(excerpt.caption, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = w2.figureSourceLabel(excerpt.documentTitleSnapshot, excerpt.pageIndex + 1),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun EditorFormattingToolbar(
    onH1: () -> Unit,
    onH2: () -> Unit,
    onBold: () -> Unit,
    onItalic: () -> Unit,
    onList: () -> Unit,
    onTask: () -> Unit,
    onTable: () -> Unit,
    onFormula: () -> Unit,
    onWikiLink: () -> Unit,
    onFigure: () -> Unit,
    onTemplate: () -> Unit,
) {
    val w2 = LocalAppStrings.current.research.workspace2
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolbarChip(w2.toolbarH1, onH1, bold = true)
            ToolbarChip(w2.toolbarH2, onH2, bold = true)
            ToolbarChip(w2.toolbarBold, onBold, bold = true)
            ToolbarChip(w2.toolbarItalic, onItalic, italic = true)
            ToolbarChip(w2.toolbarList, onList)
            ToolbarChip(w2.toolbarTask, onTask)
            ToolbarChip(w2.toolbarTable, onTable)
            ToolbarChip(w2.toolbarFormula, onFormula)
            ToolbarChip(w2.toolbarWikiLink, onWikiLink)
            ToolbarChip(w2.toolbarFigure, onFigure)
            ToolbarChip(w2.toolbarTemplate, onTemplate)
        }
    }
}

@Composable
private fun ToolbarChip(
    label: String,
    onClick: () -> Unit,
    bold: Boolean = false,
    italic: Boolean = false,
) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        modifier = Modifier.height(34.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
                fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
            ),
        )
    }
}

@Composable
private fun WikiLinkAutocompleteCard(
    suggestions: List<WikiLinkCandidate>,
    onPick: (WikiLinkCandidate) -> Unit,
) {
    val w2 = LocalAppStrings.current.research.workspace2
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = w2.wikiLinkSuggestionsTitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            suggestions.forEach { candidate ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(candidate) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (candidate.refType == RefType.DOCUMENT) Icons.Default.Description else Icons.Default.Link,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = candidate.title,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (candidate.subtitle.isNotBlank()) {
                            Text(
                                text = candidate.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceContextHeader(
    isStandaloneSynthesis: Boolean,
    documentTitle: String,
    pageIndex: Int,
    quote: String,
    createdAt: Long?,
    shortCitation: String,
) {
    val strings = LocalAppStrings.current
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = if (isStandaloneSynthesis) strings.research.workspace2.synthesisNoteBadge else strings.research.sourceHeader,
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                text = if (isStandaloneSynthesis) documentTitle else "$documentTitle · ${displayPage(pageIndex)}",
                style = MaterialTheme.typography.titleSmall,
            )
            if (quote.isNotBlank()) {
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
                        "\u201C$quote\u201D",
                        style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            createdAt?.let {
                Text(
                    strings.research.createdTimestamp(formatTimestamp(it, strings.locale)),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            if (shortCitation.isNotBlank()) {
                Text(shortCitation, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun SaveStateLine(saveState: NoteEditorViewModel.SaveState) {
    val strings = LocalAppStrings.current
    when (saveState) {
        is NoteEditorViewModel.SaveState.Idle -> Text(
            strings.research.notSavedYet,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        is NoteEditorViewModel.SaveState.Saving -> Text(
            strings.common.saving,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        is NoteEditorViewModel.SaveState.Saved -> Text(
            strings.research.savedTimestamp(formatTimestamp(saveState.savedAt, strings.locale)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        is NoteEditorViewModel.SaveState.Failed -> Text(
            strings.common.errorPrefix(saveState.message),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

/**
 * Legacy entry-point retained for compatibility; delegates to [RichAcademicMarkdownView] so all
 * previews consistently render H1–H3, inline emphasis, checklists, tables, figure excerpts,
 * wiki-links, and offline LaTeX math.
 */
@Composable
fun MarkdownPreview(
    text: String,
    modifier: Modifier = Modifier,
) {
    RichAcademicMarkdownView(text = text, modifier = modifier)
}
