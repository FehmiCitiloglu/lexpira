package com.lexpira.feature.library

import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableRows
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.designsystem.FocusTimerDialog
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.designsystem.formatCalmDuration
import com.lexpira.core.document.LibraryDocument
import com.lexpira.core.document.bibliography.LibraryShelf
import com.lexpira.core.document.bibliography.ReadingStatus

/**
 * Library 2.0: PDF cover thumbnails, Grid ↔ Academic Table toggle, project/course shelves,
 * reading status filters, `@citekey`/author/year search, bibliographic metadata & DOI/arXiv
 * resolution, BibTeX/RIS import/export, multi-select bulk actions, calm reading analytics,
 * and an optional Pomodoro / Deep Read timer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenDocument: (String) -> Unit,
    onOpenDocumentAtPage: (documentId: String, pageIndex: Int) -> Unit = { id, _ -> onOpenDocument(id) },
    onOpenSettings: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onOpenResearch: () -> Unit = {},
    onOpenVocabulary: () -> Unit = {},
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val pendingDeletion by viewModel.pendingDeletion.collectAsState()
    val pendingBibImport by viewModel.pendingBibImport.collectAsState()
    val pendingExport by viewModel.pendingExport.collectAsState()
    val focusTimerState by viewModel.focusTimerState.collectAsState()
    val pdfContentSearchMode by viewModel.pdfContentSearchMode.collectAsState()
    val pdfContentHits by viewModel.pdfContentHits.collectAsState()
    val isSearchingPdfContent by viewModel.isSearchingPdfContent.collectAsState()
    val isIndexingPaused by viewModel.isIndexingPaused.collectAsState()
    val indexStatuses by viewModel.indexStatuses.collectAsState()

    val strings = LocalAppStrings.current
    val v2 = strings.library.v2
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importFromUris(uris, onSingleImported = onOpenDocument)
        }
    }

    val importBibLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let { viewModel.importBibFromUri(it) }
    }

    val createExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            viewModel.writePendingExportToUri(uri)
        } else {
            viewModel.consumePendingExport()
        }
    }

    var searchOpen by remember { mutableStateOf(state.searchQuery.isNotEmpty()) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showFocusTimer by remember { mutableStateOf(false) }
    var editingShelf by remember { mutableStateOf<LibraryShelf?>(null) }
    var showCreateShelf by remember { mutableStateOf(false) }

    // Per-document modal states
    var renameTarget by remember { mutableStateOf<LibraryItem?>(null) }
    var metadataTarget by remember { mutableStateOf<LibraryItem?>(null) }
    var citationTarget by remember { mutableStateOf<LibraryItem?>(null) }
    var assignShelvesTarget by remember { mutableStateOf<LibraryItem?>(null) }
    var statusTarget by remember { mutableStateOf<LibraryItem?>(null) }

    // Bulk modal states
    var showBulkShelfPicker by remember { mutableStateOf(false) }
    var showBulkStatusPicker by remember { mutableStateOf(false) }
    var showBulkDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    LaunchedEffect(focusTimerState.justCompleted) {
        if (focusTimerState.justCompleted) {
            snackbarHostState.showSnackbar(v2.focusTimerDoneBanner)
            viewModel.acknowledgeFocusDone()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val ctrl = ev.isCtrlPressed || ev.isMetaPressed
                when {
                    ctrl && ev.key == Key.O -> {
                        importLauncher.launch(arrayOf("application/pdf"))
                        true
                    }
                    ctrl && ev.key == Key.F -> {
                        searchOpen = true
                        true
                    }
                    ev.key == Key.Escape && searchOpen -> {
                        if (state.searchQuery.isNotEmpty()) viewModel.setSearchQuery("")
                        searchOpen = false
                        true
                    }
                    else -> false
                }
            },
    ) {
        val wide = maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (wide) {
                LibraryNavigationRail(
                    onOpenResearch = onOpenResearch,
                    onOpenVocabulary = onOpenVocabulary,
                    onOpenAiSettings = onOpenAiSettings,
                    onOpenSettings = onOpenSettings,
                )
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }

            Scaffold(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    if (state.isMultiSelectActive) {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            ),
                            navigationIcon = {
                                IconButton(onClick = viewModel::clearSelection) {
                                    Icon(Icons.Default.Close, contentDescription = strings.common.close)
                                }
                            },
                            title = {
                                Text(
                                    v2.selectedCountLabel(state.selectedDocumentIds.size),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            },
                            actions = {
                                IconButton(onClick = viewModel::selectAllVisible) {
                                    Icon(Icons.Default.SelectAll, contentDescription = v2.selectModeAction)
                                }
                                IconButton(onClick = { showBulkShelfPicker = true }) {
                                    Icon(Icons.Default.DriveFileMove, contentDescription = v2.bulkMoveShelfAction)
                                }
                                IconButton(onClick = { showBulkStatusPicker = true }) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = v2.bulkStatusAction)
                                }
                                IconButton(onClick = { viewModel.prepareExportBibTex(onlySelected = true) }) {
                                    Icon(Icons.Default.FileDownload, contentDescription = v2.bulkExportBibTexAction)
                                }
                                IconButton(onClick = { showBulkDeleteConfirm = true }) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = v2.bulkDeleteAction,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            },
                        )
                    } else {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background,
                            ),
                            title = {
                                Column {
                                    Text(strings.common.appName, style = MaterialTheme.typography.titleLarge)
                                    if (state.totalDocumentCount > 0) {
                                        Text(
                                            strings.library.documentsCount(state.items.size),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            },
                            actions = {
                                IconButton(onClick = {
                                    if (searchOpen && state.searchQuery.isNotEmpty()) {
                                        viewModel.setSearchQuery("")
                                    }
                                    searchOpen = !searchOpen
                                }) {
                                    Icon(Icons.Default.Search, contentDescription = strings.library.searchDocumentsDesc)
                                }
                                IconButton(onClick = viewModel::toggleViewMode) {
                                    Icon(
                                        imageVector = if (state.viewMode == LibraryViewMode.GRID) {
                                            Icons.Default.TableRows
                                        } else {
                                            Icons.Default.GridView
                                        },
                                        contentDescription = if (state.viewMode == LibraryViewMode.GRID) {
                                            v2.viewModeTableDesc
                                        } else {
                                            v2.viewModeGridDesc
                                        },
                                    )
                                }
                                SortMenu(current = state.sort, onSort = viewModel::setSort)
                                Box {
                                    IconButton(onClick = { showOverflowMenu = true }) {
                                        Icon(Icons.Default.MoreVert, contentDescription = strings.library.moreOptionsFor(strings.common.appName))
                                    }
                                    DropdownMenu(
                                        expanded = showOverflowMenu,
                                        onDismissRequest = { showOverflowMenu = false },
                                    ) {
                                        if (state.items.isNotEmpty()) {
                                            DropdownMenuItem(
                                                text = { Text(v2.selectModeAction) },
                                                leadingIcon = { Icon(Icons.Default.CheckBox, contentDescription = null) },
                                                onClick = {
                                                    showOverflowMenu = false
                                                    viewModel.startMultiSelect()
                                                },
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text(v2.importBibAction) },
                                            leadingIcon = { Icon(Icons.Default.FileUpload, contentDescription = null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                importBibLauncher.launch(arrayOf("*/*"))
                                            },
                                        )
                                        if (state.items.isNotEmpty()) {
                                            DropdownMenuItem(
                                                text = { Text(v2.exportBibAction) },
                                                leadingIcon = { Icon(Icons.Default.FileDownload, contentDescription = null) },
                                                onClick = {
                                                    showOverflowMenu = false
                                                    viewModel.prepareExportBibTex(onlySelected = false)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text(v2.exportRisAction) },
                                                leadingIcon = { Icon(Icons.Default.FileDownload, contentDescription = null) },
                                                onClick = {
                                                    showOverflowMenu = false
                                                    viewModel.prepareExportRis()
                                                },
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.width(4.dp))
                                if (wide) {
                                    FilledTonalButton(
                                        onClick = { importLauncher.launch(arrayOf("application/pdf")) },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier.padding(end = 12.dp),
                                    ) {
                                        Icon(
                                            Icons.Default.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(strings.library.importPdf)
                                    }
                                } else {
                                    IconButton(onClick = { importLauncher.launch(arrayOf("application/pdf")) }) {
                                        Icon(Icons.Default.Add, contentDescription = strings.library.importPdf)
                                    }
                                }
                            },
                        )
                    }
                },
                bottomBar = {
                    if (!wide) {
                        LibraryNavigationBar(
                            onOpenResearch = onOpenResearch,
                            onOpenVocabulary = onOpenVocabulary,
                            onOpenAiSettings = onOpenAiSettings,
                            onOpenSettings = onOpenSettings,
                        )
                    }
                },
            ) { padding ->
                Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                    if (searchOpen) {
                        val isTr = strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH
                        OutlinedTextField(
                            value = state.searchQuery,
                            onValueChange = viewModel::setSearchQuery,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            placeholder = {
                                Text(
                                    if (pdfContentSearchMode) {
                                        if (isTr) "Tüm PDF içeriklerinde ara (çevrimdışı FTS)…" else "Search inside all PDF pages (offline FTS)…"
                                    } else {
                                        v2.searchPlaceholderRich
                                    },
                                )
                            },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = {
                                if (state.searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                        Icon(Icons.Default.Clear, contentDescription = strings.library.clearSearchDesc)
                                    }
                                }
                            },
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = !pdfContentSearchMode,
                                onClick = { viewModel.setPdfContentSearchMode(false) },
                                label = { Text(if (isTr) "Kütüphane Künyesi" else "Library Metadata") },
                            )
                            FilterChip(
                                selected = pdfContentSearchMode,
                                onClick = { viewModel.setPdfContentSearchMode(true) },
                                label = { Text(if (isTr) "PDF İçeriğinde Ara" else "Search in PDF Content") },
                            )
                            Spacer(Modifier.weight(1f))
                            if (pdfContentSearchMode) {
                                val indexedCount = indexStatuses.count { it.status == "INDEXED" }
                                Text(
                                    text = "$indexedCount/${state.totalDocumentCount}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                TextButton(onClick = viewModel::indexAllDocumentsNow) {
                                    Text(if (isTr) "İndeksle" else "Index")
                                }
                                TextButton(onClick = viewModel::togglePauseIndexing) {
                                    Text(
                                        if (isIndexingPaused) {
                                            if (isTr) "Devam" else "Resume"
                                        } else {
                                            if (isTr) "Duraklat" else "Pause"
                                        },
                                    )
                                }
                            }
                        }
                        if (pdfContentSearchMode) {
                            if (isSearchingPdfContent) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                )
                            }
                            if (pdfContentHits.isNotEmpty()) {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 320.dp)
                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    items(pdfContentHits, key = { "${it.documentId}:${it.pageIndex}:${it.snippet.hashCode()}" }) { hit ->
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onOpenDocumentAtPage(hit.documentId, hit.pageIndex) },
                                        ) {
                                            Column(modifier = Modifier.padding(12.dp)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                ) {
                                                    Text(
                                                        text = hit.documentTitle,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    Text(
                                                        text = if (isTr) "Sayfa ${hit.pageIndex + 1}" else "Page ${hit.pageIndex + 1}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary,
                                                    )
                                                }
                                                Spacer(Modifier.height(4.dp))
                                                Text(
                                                    text = hit.snippet,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 3,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            } else if (state.searchQuery.trim().length >= 2 && !isSearchingPdfContent) {
                                Text(
                                    text = if (isTr) {
                                        "Eşleşen PDF sayfası bulunamadı. Henüz indekslenmemiş PDF'ler için 'İndeksle'ye dokunun."
                                    } else {
                                        "No matching PDF pages found. Tap 'Index' to index pending PDFs locally."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }

                    if (state.totalDocumentCount > 0) {
                        ReadingAnalyticsBanner(
                            summary = state.readingSummary,
                            focusTimerState = focusTimerState,
                            onOpenFocusTimer = { showFocusTimer = true },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )

                        ShelfAndStatusFilterBar(
                            activeFilter = state.activeFilter,
                            shelves = state.shelves,
                            onSelectFilter = viewModel::setFilter,
                            onCreateShelf = { showCreateShelf = true },
                            onEditShelf = { editingShelf = it },
                        )
                    }

                    if (state.isLoading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else if (state.items.isEmpty()) {
                        if (state.searchQuery.isNotBlank() || state.activeFilter != LibraryFilter.All) {
                            EmptySearchResults(
                                query = state.searchQuery.ifBlank { filterDisplayLabel(state.activeFilter, state.shelves, v2) },
                                onClear = {
                                    viewModel.setSearchQuery("")
                                    viewModel.setFilter(LibraryFilter.All)
                                },
                            )
                        } else {
                            EmptyLibrary(onImport = { importLauncher.launch(arrayOf("application/pdf")) })
                        }
                    } else if (state.viewMode == LibraryViewMode.GRID) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 320.dp),
                            contentPadding = PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(state.items, key = { it.document.id.value }) { item ->
                                val isSelected = item.document.id.value in state.selectedDocumentIds
                                DocumentCard(
                                    item = item,
                                    isSelected = isSelected,
                                    isMultiSelect = state.isMultiSelectActive,
                                    coverLoader = { viewModel.loadCoverThumbnail(item.document) },
                                    onClick = {
                                        if (state.isMultiSelectActive) {
                                            viewModel.toggleSelectDocument(item.document.id.value)
                                        } else {
                                            onOpenDocument(item.document.id.value)
                                        }
                                    },
                                    onLongClick = { viewModel.toggleSelectDocument(item.document.id.value) },
                                    onTogglePin = { viewModel.setPinned(item.document.id.value, !item.isPinned) },
                                    onChangeStatus = { statusTarget = item },
                                    onAssignShelves = { assignShelvesTarget = item },
                                    onRename = { renameTarget = item },
                                    onEditMetadata = { metadataTarget = item },
                                    onCopyCitation = { citationTarget = item },
                                    onDelete = { viewModel.requestDelete(item.document) },
                                )
                            }
                        }
                    } else {
                        AcademicTableList(
                            items = state.items,
                            selectedIds = state.selectedDocumentIds,
                            isMultiSelect = state.isMultiSelectActive,
                            wide = wide,
                            coverLoader = viewModel::loadCoverThumbnail,
                            onClickItem = { item ->
                                if (state.isMultiSelectActive) {
                                    viewModel.toggleSelectDocument(item.document.id.value)
                                } else {
                                    onOpenDocument(item.document.id.value)
                                }
                            },
                            onLongClickItem = { item -> viewModel.toggleSelectDocument(item.document.id.value) },
                            onTogglePin = { item -> viewModel.setPinned(item.document.id.value, !item.isPinned) },
                            onChangeStatus = { statusTarget = it },
                            onAssignShelves = { assignShelvesTarget = it },
                            onRename = { renameTarget = it },
                            onEditMetadata = { metadataTarget = it },
                            onCopyCitation = { citationTarget = it },
                            onDelete = { viewModel.requestDelete(it.document) },
                        )
                    }
                }
            }
        }
    }

    // ---- Dialogs ---------------------------------------------------------------

    pendingDeletion?.let { pending ->
        AlertDialog(
            onDismissRequest = viewModel::cancelDelete,
            title = { Text(strings.library.deleteDocTitle) },
            text = {
                Text(
                    strings.library.deleteDocBody(
                        pending.document.title,
                        pending.impact.annotationCount,
                        pending.impact.inkStrokeCount,
                    ),
                )
            },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmDelete,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text(strings.common.delete) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelDelete) { Text(strings.common.cancel) }
            },
        )
    }

    if (showBulkDeleteConfirm) {
        val count = state.selectedDocumentIds.size
        AlertDialog(
            onDismissRequest = { showBulkDeleteConfirm = false },
            title = { Text(v2.bulkDeleteTitle(count)) },
            text = { Text(v2.bulkDeleteBody(count)) },
            confirmButton = {
                Button(
                    onClick = {
                        showBulkDeleteConfirm = false
                        viewModel.bulkDeleteSelected()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text(strings.common.delete) }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteConfirm = false }) { Text(strings.common.cancel) }
            },
        )
    }

    if (showFocusTimer) {
        FocusTimerDialog(
            state = focusTimerState,
            onSelectPreset = viewModel::selectFocusPreset,
            onTogglePlayPause = viewModel::toggleFocusTimer,
            onReset = viewModel::resetFocusTimer,
            onStopAndDismiss = viewModel::dismissFocusTimer,
            onCloseDialog = { showFocusTimer = false },
        )
    }

    if (showCreateShelf) {
        ShelfEditorDialog(
            existing = null,
            onSave = { name, desc, color ->
                viewModel.createShelf(name, desc, color)
                showCreateShelf = false
            },
            onDismiss = { showCreateShelf = false },
        )
    }

    editingShelf?.let { shelf ->
        ShelfEditorDialog(
            existing = shelf,
            onSave = { name, desc, color ->
                viewModel.updateShelf(shelf.copy(name = name, description = desc, colorArgb = color))
                editingShelf = null
            },
            onDelete = {
                viewModel.deleteShelf(shelf.shelfId)
                editingShelf = null
            },
            onDismiss = { editingShelf = null },
        )
    }

    renameTarget?.let { item ->
        RenameDocumentDialog(
            currentTitle = item.displayTitle,
            onConfirm = { newTitle ->
                viewModel.renameDocument(item.document.id.value, newTitle)
                renameTarget = null
            },
            onDismiss = { renameTarget = null },
        )
    }

    metadataTarget?.let { item ->
        BibliographicMetadataDialog(
            document = item.document,
            existing = item.metadata,
            onScanOffline = { viewModel.scanDocumentIdentifiersOffline(item.document.id.value) },
            onPreviewLookup = viewModel::previewRemoteLookup,
            onExecuteLookup = viewModel::executeRemoteLookupWithConsent,
            onSave = { updated ->
                viewModel.saveMetadata(updated)
                metadataTarget = null
            },
            onDismiss = { metadataTarget = null },
        )
    }

    citationTarget?.let { item ->
        CitationCopyDialog(
            document = item.document,
            metadata = item.metadata,
            onCopied = { viewModel.notifyMessage(v2.citationCopiedSnackbar) },
            onDismiss = { citationTarget = null },
        )
    }

    assignShelvesTarget?.let { item ->
        AssignShelvesDialog(
            shelves = state.shelves,
            initialAssignedShelfIds = item.shelfIds,
            onConfirm = { chosen ->
                viewModel.setDocumentShelves(item.document.id.value, chosen)
                assignShelvesTarget = null
            },
            onCreateNewShelf = {
                assignShelvesTarget = null
                showCreateShelf = true
            },
            onDismiss = { assignShelvesTarget = null },
        )
    }

    statusTarget?.let { item ->
        StatusPickerDialog(
            current = item.effectiveStatus,
            onSelect = { next -> viewModel.setReadingStatus(item.document.id.value, next) },
            onDismiss = { statusTarget = null },
        )
    }

    if (showBulkShelfPicker) {
        AssignShelvesDialog(
            shelves = state.shelves,
            initialAssignedShelfIds = emptySet(),
            onConfirm = { chosen ->
                chosen.forEach { shelfId -> viewModel.bulkMoveSelectedToShelf(shelfId) }
                showBulkShelfPicker = false
            },
            onCreateNewShelf = {
                showBulkShelfPicker = false
                showCreateShelf = true
            },
            onDismiss = { showBulkShelfPicker = false },
        )
    }

    if (showBulkStatusPicker) {
        StatusPickerDialog(
            current = null,
            onSelect = { next ->
                viewModel.bulkSetStatus(next)
                showBulkStatusPicker = false
            },
            onDismiss = { showBulkStatusPicker = false },
        )
    }

    pendingBibImport?.let { report ->
        BibImportPreviewDialog(
            report = report,
            onApply = viewModel::applyPendingBibImport,
            onDismiss = viewModel::dismissPendingBibImport,
        )
    }

    pendingExport?.let { export ->
        AlertDialog(
            onDismissRequest = viewModel::consumePendingExport,
            title = { Text(export.fileName) },
            text = { Text(v2.bibExportReady(export.count)) },
            confirmButton = {
                Button(onClick = { createExportLauncher.launch(export.fileName) }) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.research.saveToFile)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, export.text)
                            }
                            runCatching { context.startActivity(Intent.createChooser(send, export.fileName)) }
                            viewModel.consumePendingExport()
                        },
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.common.share)
                    }
                    TextButton(onClick = viewModel::consumePendingExport) {
                        Text(strings.common.cancel)
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfAndStatusFilterBar(
    activeFilter: LibraryFilter,
    shelves: List<LibraryShelf>,
    onSelectFilter: (LibraryFilter) -> Unit,
    onCreateShelf: () -> Unit,
    onEditShelf: (LibraryShelf) -> Unit,
) {
    val v2 = LocalAppStrings.current.library.v2
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = activeFilter == LibraryFilter.All,
            onClick = { onSelectFilter(LibraryFilter.All) },
            label = { Text(v2.filterAll) },
        )
        FilterChip(
            selected = activeFilter == LibraryFilter.Pinned,
            onClick = { onSelectFilter(LibraryFilter.Pinned) },
            leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null, modifier = Modifier.size(15.dp)) },
            label = { Text(v2.filterPinned) },
        )
        FilterChip(
            selected = activeFilter == LibraryFilter.Status(ReadingStatus.TO_READ),
            onClick = { onSelectFilter(LibraryFilter.Status(ReadingStatus.TO_READ)) },
            label = { Text(v2.statusToRead) },
        )
        FilterChip(
            selected = activeFilter == LibraryFilter.Status(ReadingStatus.READING),
            onClick = { onSelectFilter(LibraryFilter.Status(ReadingStatus.READING)) },
            label = { Text(v2.statusReading) },
        )
        FilterChip(
            selected = activeFilter == LibraryFilter.Status(ReadingStatus.COMPLETED),
            onClick = { onSelectFilter(LibraryFilter.Status(ReadingStatus.COMPLETED)) },
            label = { Text(v2.statusCompleted) },
        )
        shelves.forEach { shelf ->
            val selected = activeFilter == LibraryFilter.Shelf(shelf.shelfId)
            FilterChip(
                selected = selected,
                onClick = {
                    if (selected) onEditShelf(shelf) else onSelectFilter(LibraryFilter.Shelf(shelf.shelfId))
                },
                leadingIcon = shelf.colorArgb?.let { argb ->
                    {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(Color(argb)),
                        )
                    }
                },
                label = { Text(shelf.name) },
            )
        }
        AssistChip(
            onClick = onCreateShelf,
            label = { Text(v2.newShelfChip) },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentCard(
    item: LibraryItem,
    isSelected: Boolean,
    isMultiSelect: Boolean,
    coverLoader: suspend () -> Bitmap?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onTogglePin: () -> Unit,
    onChangeStatus: () -> Unit,
    onAssignShelves: () -> Unit,
    onRename: () -> Unit,
    onEditMetadata: () -> Unit,
    onCopyCitation: () -> Unit,
    onDelete: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val v2 = strings.library.v2
    val document = item.document
    val metadata = item.metadata
    var menuOpen by remember { mutableStateOf(false) }
    val percent = (document.progress * 100).toInt().coerceIn(0, 100)

    val coverBitmap by produceState<Bitmap?>(initialValue = null, key1 = document.id.value, key2 = document.contentHash) {
        value = coverLoader()
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            },
        ),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (isMultiSelect) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick() },
                    modifier = Modifier.padding(end = 6.dp),
                )
            }

            // Cover thumbnail or styled fallback badge
            DocumentCoverThumbnail(
                document = document,
                bitmap = coverBitmap,
                modifier = Modifier.width(64.dp).height(88.dp),
            )

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    if (item.isPinned) {
                        Icon(
                            imageVector = Icons.Default.PushPin,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 3.dp, end = 4.dp).size(15.dp),
                        )
                    }
                    Text(
                        text = item.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!isMultiSelect) {
                        DocumentOverflowMenu(
                            item = item,
                            expanded = menuOpen,
                            onExpandedChange = { menuOpen = it },
                            onOpen = onClick,
                            onTogglePin = onTogglePin,
                            onChangeStatus = onChangeStatus,
                            onAssignShelves = onAssignShelves,
                            onRename = onRename,
                            onEditMetadata = onEditMetadata,
                            onCopyCitation = onCopyCitation,
                            onDelete = onDelete,
                        )
                    }
                }

                // Academic subtitle: Authors · Year · Venue
                val subtitleBits = buildList {
                    metadata?.authorsShortSummary()?.takeIf { it.isNotBlank() }?.let(::add)
                    metadata?.publicationYear?.let { add(it.toString()) }
                    metadata?.venue?.takeIf { it.isNotBlank() }?.let(::add)
                }
                if (subtitleBits.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitleBits.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.height(6.dp))

                // Status pill + @citekey + note count + remaining time
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    ReadingStatusBadge(status = item.effectiveStatus)
                    metadata?.citekey?.takeIf { it.isNotBlank() }?.let { key ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ) {
                            Text(
                                text = "@$key",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (item.noteCount > 0) {
                        Text(
                            text = v2.notesCountShort(item.noteCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    item.readingStats?.estimatedRemainingMs?.let { remMs ->
                        Text(
                            text = v2.estimatedRemaining(formatCalmDuration(remMs, strings.language)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (document.accessRevoked) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                        ) {
                            Text(
                                strings.library.accessLost,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LinearProgressIndicator(
                        progress = { document.progress },
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        strokeCap = StrokeCap.Round,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                    Text(
                        strings.library.percentLabel(percent),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AcademicTableList(
    items: List<LibraryItem>,
    selectedIds: Set<String>,
    isMultiSelect: Boolean,
    wide: Boolean,
    coverLoader: suspend (LibraryDocument) -> Bitmap?,
    onClickItem: (LibraryItem) -> Unit,
    onLongClickItem: (LibraryItem) -> Unit,
    onTogglePin: (LibraryItem) -> Unit,
    onChangeStatus: (LibraryItem) -> Unit,
    onAssignShelves: (LibraryItem) -> Unit,
    onRename: (LibraryItem) -> Unit,
    onEditMetadata: (LibraryItem) -> Unit,
    onCopyCitation: (LibraryItem) -> Unit,
    onDelete: (LibraryItem) -> Unit,
) {
    val strings = LocalAppStrings.current
    val v2 = strings.library.v2

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (wide) {
            item(key = "table-header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(v2.tableColAuthors, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1.2f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(v2.tableColYear, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(48.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(v2.tableColTitle, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(2.4f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(v2.tableColVenue, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1.2f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(v2.tableColProgress, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(82.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(v2.tableColNotes, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(56.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(36.dp))
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        }
        items(items, key = { it.document.id.value }) { item ->
            val isSelected = item.document.id.value in selectedIds
            var menuOpen by remember { mutableStateOf(false) }
            val percent = (item.document.progress * 100).toInt().coerceIn(0, 100)
            val meta = item.metadata
            val authorsSummary = meta?.authorsShortSummary()?.ifBlank { "—" } ?: "—"
            val yearStr = meta?.publicationYear?.toString() ?: "—"
            val venueStr = meta?.venue?.takeIf { it.isNotBlank() } ?: "—"

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .combinedClickable(
                        onClick = { onClickItem(item) },
                        onLongClick = { onLongClickItem(item) },
                    ),
                shape = RoundedCornerShape(12.dp),
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (isMultiSelect) {
                        Checkbox(
                            checked = isSelected,
                            onCheckedChange = { onClickItem(item) },
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    if (wide) {
                        Text(
                            text = authorsSummary,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1.2f),
                        )
                        Text(
                            text = yearStr,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(48.dp),
                        )
                        Column(modifier = Modifier.weight(2.4f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (item.isPinned) {
                                    Icon(
                                        Icons.Default.PushPin,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(end = 4.dp).size(13.dp),
                                    )
                                }
                                Text(
                                    text = item.displayTitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                ReadingStatusBadge(status = item.effectiveStatus)
                                meta?.citekey?.takeIf { it.isNotBlank() }?.let {
                                    Text("@$it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Text(
                            text = venueStr,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1.2f),
                        )
                        Column(modifier = Modifier.width(82.dp)) {
                            Text(
                                text = strings.library.percentLabel(percent),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            item.readingStats?.estimatedRemainingMs?.let { rem ->
                                Text(
                                    text = v2.estimatedRemaining(formatCalmDuration(rem, strings.language)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                        Text(
                            text = item.noteCount.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.width(56.dp),
                        )
                    } else {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = item.displayTitle,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = listOfNotNull(
                                    authorsSummary.takeIf { it != "—" },
                                    yearStr.takeIf { it != "—" },
                                    strings.library.percentLabel(percent),
                                    v2.notesCountShort(item.noteCount).takeIf { item.noteCount > 0 },
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        ReadingStatusBadge(status = item.effectiveStatus)
                    }

                    if (!isMultiSelect) {
                        DocumentOverflowMenu(
                            item = item,
                            expanded = menuOpen,
                            onExpandedChange = { menuOpen = it },
                            onOpen = { onClickItem(item) },
                            onTogglePin = { onTogglePin(item) },
                            onChangeStatus = { onChangeStatus(item) },
                            onAssignShelves = { onAssignShelves(item) },
                            onRename = { onRename(item) },
                            onEditMetadata = { onEditMetadata(item) },
                            onCopyCitation = { onCopyCitation(item) },
                            onDelete = { onDelete(item) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentCoverThumbnail(
    document: LibraryDocument,
    bitmap: Bitmap?,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = if (document.accessRevoked) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer
        },
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (bitmap != null && !bitmap.isRecycled) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = document.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Description,
                        contentDescription = null,
                        tint = if (document.accessRevoked) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp),
            ) {
                Text(
                    strings.library.pagesShort(document.pageCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
    }
}

@Composable
private fun ReadingStatusBadge(status: ReadingStatus) {
    val v2 = LocalAppStrings.current.library.v2
    val (label, container, content) = when (status) {
        ReadingStatus.TO_READ -> Triple(
            v2.statusToRead,
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ReadingStatus.READING -> Triple(
            v2.statusReading,
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
        ReadingStatus.COMPLETED -> Triple(
            v2.statusCompleted,
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
    }
    Surface(shape = RoundedCornerShape(6.dp), color = container) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = content,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun DocumentOverflowMenu(
    item: LibraryItem,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    onChangeStatus: () -> Unit,
    onAssignShelves: () -> Unit,
    onRename: () -> Unit,
    onEditMetadata: () -> Unit,
    onCopyCitation: () -> Unit,
    onDelete: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val v2 = strings.library.v2
    Box {
        IconButton(
            onClick = { onExpandedChange(true) },
            modifier = Modifier.size(32.dp),
        ) {
            Icon(
                Icons.Default.MoreVert,
                contentDescription = strings.library.moreOptionsFor(item.displayTitle),
                modifier = Modifier.size(18.dp),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
        ) {
            DropdownMenuItem(
                text = { Text(strings.library.openDocument) },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null) },
                onClick = { onExpandedChange(false); onOpen() },
            )
            DropdownMenuItem(
                text = { Text(if (item.isPinned) v2.unpinAction else v2.pinAction) },
                leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                onClick = { onExpandedChange(false); onTogglePin() },
            )
            DropdownMenuItem(
                text = { Text(v2.readingStatusAction) },
                leadingIcon = { Icon(Icons.Default.CheckCircle, contentDescription = null) },
                onClick = { onExpandedChange(false); onChangeStatus() },
            )
            DropdownMenuItem(
                text = { Text(v2.assignShelvesAction) },
                leadingIcon = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
                onClick = { onExpandedChange(false); onAssignShelves() },
            )
            DropdownMenuItem(
                text = { Text(v2.metadataAction) },
                leadingIcon = { Icon(Icons.Default.School, contentDescription = null) },
                onClick = { onExpandedChange(false); onEditMetadata() },
            )
            DropdownMenuItem(
                text = { Text(v2.copyCitationAction) },
                leadingIcon = { Icon(Icons.Default.FormatQuote, contentDescription = null) },
                onClick = { onExpandedChange(false); onCopyCitation() },
            )
            DropdownMenuItem(
                text = { Text(v2.renameAction) },
                leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, contentDescription = null) },
                onClick = { onExpandedChange(false); onRename() },
            )
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(strings.library.removeFromLibrary, color = MaterialTheme.colorScheme.error) },
                leadingIcon = {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                },
                onClick = { onExpandedChange(false); onDelete() },
            )
        }
    }
}

private fun filterDisplayLabel(
    filter: LibraryFilter,
    shelves: List<LibraryShelf>,
    v2: com.lexpira.core.common.i18n.LibraryV2Strings,
): String = when (filter) {
    LibraryFilter.All -> v2.filterAll
    LibraryFilter.Pinned -> v2.filterPinned
    is LibraryFilter.Status -> when (filter.status) {
        ReadingStatus.TO_READ -> v2.statusToRead
        ReadingStatus.READING -> v2.statusReading
        ReadingStatus.COMPLETED -> v2.statusCompleted
    }
    is LibraryFilter.Shelf -> shelves.firstOrNull { it.shelfId == filter.shelfId }?.name ?: v2.filterAll
}

@Composable
private fun LibraryNavigationRail(
    onOpenResearch: () -> Unit,
    onOpenVocabulary: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val strings = LocalAppStrings.current
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Spacer(Modifier.height(12.dp))
        NavigationRailItem(
            selected = true,
            onClick = {},
            icon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = strings.common.navLibrary) },
            label = { Text(strings.common.navLibrary) },
        )
        NavigationRailItem(
            selected = false,
            onClick = onOpenResearch,
            icon = { Icon(Icons.Default.BookmarkBorder, contentDescription = strings.common.navResearchNotebook) },
            label = { Text(strings.common.navNotebook) },
        )
        NavigationRailItem(
            selected = false,
            onClick = onOpenVocabulary,
            icon = { Icon(Icons.Default.Translate, contentDescription = strings.common.navVocabulary) },
            label = { Text(strings.common.navVocabulary) },
        )
        Spacer(Modifier.weight(1f))
        NavigationRailItem(
            selected = false,
            onClick = onOpenAiSettings,
            icon = { Icon(Icons.Default.AutoAwesome, contentDescription = strings.common.navAiSettings) },
            label = { Text(strings.common.navAi) },
        )
        NavigationRailItem(
            selected = false,
            onClick = onOpenSettings,
            icon = { Icon(Icons.Default.Settings, contentDescription = strings.common.navSettings) },
            label = { Text(strings.common.navSettings) },
        )
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun LibraryNavigationBar(
    onOpenResearch: () -> Unit,
    onOpenVocabulary: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val strings = LocalAppStrings.current
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        NavigationBarItem(
            selected = true,
            onClick = {},
            icon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = strings.common.navLibrary) },
            label = { Text(strings.common.navLibrary) },
        )
        NavigationBarItem(
            selected = false,
            onClick = onOpenResearch,
            icon = { Icon(Icons.Default.BookmarkBorder, contentDescription = strings.common.navResearchNotebook) },
            label = { Text(strings.common.navNotebook) },
        )
        NavigationBarItem(
            selected = false,
            onClick = onOpenVocabulary,
            icon = { Icon(Icons.Default.Translate, contentDescription = strings.common.navVocabulary) },
            label = { Text(strings.common.navVocabularyShort) },
        )
        NavigationBarItem(
            selected = false,
            onClick = onOpenAiSettings,
            icon = { Icon(Icons.Default.AutoAwesome, contentDescription = strings.common.navAiSettings) },
            label = { Text(strings.common.navAi) },
        )
        NavigationBarItem(
            selected = false,
            onClick = onOpenSettings,
            icon = { Icon(Icons.Default.Settings, contentDescription = strings.common.navSettings) },
            label = { Text(strings.common.navSettings) },
        )
    }
}

@Composable
private fun EmptyLibrary(onImport: () -> Unit) {
    val strings = LocalAppStrings.current
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            modifier = Modifier.size(72.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.AutoMirrored.Filled.MenuBook,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(strings.library.emptyTitle, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            strings.library.emptyBody,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onImport) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(strings.library.importPdf)
        }
    }
}

@Composable
private fun EmptySearchResults(query: String, onClear: () -> Unit) {
    val strings = LocalAppStrings.current
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(strings.library.noMatchesTitle, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            strings.library.noMatchesBody(query),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onClear) {
            Text(strings.library.clearSearchBtn)
        }
    }
}

@Composable
private fun SortMenu(current: LibrarySort, onSort: (LibrarySort) -> Unit) {
    val strings = LocalAppStrings.current
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = strings.library.sortDesc)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            LibrarySort.entries.forEach { sort ->
                val isSelected = sort == current
                DropdownMenuItem(
                    text = {
                        Text(
                            strings.librarySortLabel(sort),
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        onSort(sort)
                        expanded = false
                    },
                )
            }
        }
    }
}
