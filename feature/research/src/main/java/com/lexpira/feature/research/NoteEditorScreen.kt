package com.lexpira.feature.research

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lexpira.core.annotation.model.NoteType

/**
 * Research note editor.
 *
 * Plain-text entry over a SAFE markdown-lite convention (headings `#`/`##`,
 * bullets `- `, numbered lists `1. `, block quotes `> `) with a simple
 * line-classifier preview — NO WebView, NO HTML. Entry is keyboard + stylus IME
 * via a normal text field; this screen never intercepts touch or drawing events.
 *
 * Saving: an explicit Save button with save-completion state (Saving…/Saved/Error)
 * plus autosave with a 1s debounce persisted through the repository (robust to
 * process death — the draft id lives in SavedStateHandle). Local undo/redo of
 * text edits uses a bounded stack ([EditHistory]); toolbar buttons and
 * Ctrl+Z / Ctrl+Shift+Z / Ctrl+Y drive it. Copy/paste uses the normal text-field
 * context menu.
 *
 * The source context header shows the PDF title, page number (`p. N+1` — pages
 * are 0-based internally), the immutable selected quote and the created
 * timestamp. Tags are managed via [TagsCollectionsPanel] (TagRepository), the
 * category comes from `ResearchNotebookRepository.categories()` and the note
 * type from [NoteType]. "Return to source" saves and calls [onDone].
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NoteEditorScreen(
    annotationId: String?,
    documentId: String,
    pageIndex: Int,
    initialQuote: String,
    onDone: () -> Unit,
    viewModel: NoteEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var previewMode by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.initialize(annotationId, documentId, pageIndex, initialQuote)
    }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearMessage()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Research note") },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            viewModel.saveNow()
                            onDone()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = "Return to source" },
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
                            .semantics { contentDescription = "Undo" },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null)
                    }
                    IconButton(
                        onClick = viewModel::redo,
                        enabled = state.canRedo,
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = "Redo" },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = null)
                    }
                    Button(
                        onClick = viewModel::saveNow,
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .semantics { contentDescription = "Save note" },
                    ) {
                        Text("Save")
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
                TextButton(onClick = onDone) { Text("Return to source") }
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
                        label = { Text("Write") },
                    )
                    FilterChip(
                        selected = previewMode,
                        onClick = { previewMode = true },
                        label = { Text("Preview") },
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(onClick = { viewModel.saveNow(); onDone() }) {
                        Text("Return to source")
                    }
                }

                if (previewMode) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        MarkdownPreview(
                            text = state.text,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = state.text,
                        onValueChange = viewModel::onTextChange,
                        label = { Text("Note — # heading, ## subheading, - bullet, 1. list, > quote") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 240.dp)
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

                Text("Note type", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (noteType in NoteType.entries) {
                        FilterChip(
                            selected = state.noteType == noteType,
                            onClick = { viewModel.setNoteType(noteType) },
                            label = { Text(noteType.name.replace('_', ' ')) },
                        )
                    }
                }

                Text("Category", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.categoryId == null,
                        onClick = { viewModel.setCategory(null) },
                        label = { Text("None") },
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
}

/**
 * Source context header: PDF title, page number (`p. N+1`), the immutable
 * selected quote (blockquote) and the created timestamp.
 */
@Composable
private fun SourceContextHeader(
    documentTitle: String,
    pageIndex: Int,
    quote: String,
    createdAt: Long?,
    shortCitation: String,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Source", style = MaterialTheme.typography.labelLarge)
            Text(
                "$documentTitle · ${displayPage(pageIndex)}",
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
                    "Created ${formatTimestamp(it)}",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Text(shortCitation, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun SaveStateLine(saveState: NoteEditorViewModel.SaveState) {
    when (saveState) {
        is NoteEditorViewModel.SaveState.Idle -> Text(
            "Not saved yet",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        is NoteEditorViewModel.SaveState.Saving -> Text(
            "Saving…",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        is NoteEditorViewModel.SaveState.Saved -> Text(
            "Saved ${formatTimestamp(saveState.savedAt)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        is NoteEditorViewModel.SaveState.Failed -> Text(
            "Error: ${saveState.message}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

/**
 * Renders markdown-lite text via the [MarkdownLite] line classifier. Purely
 * typographic — no HTML, no WebView. Numbered lines keep their literal marker;
 * bullets are re-rendered with `•`; quotes are italic behind a bar.
 */
@Composable
fun MarkdownPreview(
    text: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val lines = remember(text) { MarkdownLite.classifyAll(text) }
        for (line in lines) {
            when (line.kind) {
                LineKind.HEADING_1 -> Text(
                    line.displayText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                LineKind.HEADING_2 -> Text(
                    line.displayText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                LineKind.BULLET -> Row {
                    Text("•  ", style = MaterialTheme.typography.bodyMedium)
                    Text(line.displayText, style = MaterialTheme.typography.bodyMedium)
                }
                LineKind.NUMBERED -> Text(line.sourceText, style = MaterialTheme.typography.bodyMedium)
                LineKind.QUOTE -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                ) {
                    Box(
                        modifier = Modifier
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.outlineVariant),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        line.displayText,
                        style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                LineKind.PLAIN -> Text(
                    line.sourceText,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}