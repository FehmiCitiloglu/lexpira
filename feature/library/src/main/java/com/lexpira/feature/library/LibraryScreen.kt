package com.lexpira.feature.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.document.LibraryDocument
import java.text.DateFormat
import java.util.Date

/**
 * Tablet-first library: recently opened PDFs with cover badge, title, page count,
 * progress, search, sorting, import and safe per-card actions. Uses an adaptive
 * NavigationRail (tablet/wide) or NavigationBar (compact) to expose top-level
 * workspaces cleanly without hiding them in an overflow menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenDocument: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onOpenResearch: () -> Unit = {},
    onOpenVocabulary: () -> Unit = {},
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val pendingDeletion by viewModel.pendingDeletion.collectAsState()
    val strings = LocalAppStrings.current
    val snackbarHostState = remember { SnackbarHostState() }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importFromUris(uris, onSingleImported = onOpenDocument)
        }
    }

    var searchOpen by remember { mutableStateOf(state.searchQuery.isNotEmpty()) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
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
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                        ),
                        title = {
                            Column {
                                Text(strings.common.appName, style = MaterialTheme.typography.titleLarge)
                                if (state.documents.isNotEmpty()) {
                                    Text(
                                        strings.library.documentsCount(state.documents.size),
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
                            SortMenu(current = state.sort, onSort = viewModel::setSort)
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
                        OutlinedTextField(
                            value = state.searchQuery,
                            onValueChange = viewModel::setSearchQuery,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            placeholder = { Text(strings.library.searchPlaceholder) },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = {
                                if (state.searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                        Icon(Icons.Default.Clear, contentDescription = strings.library.clearSearchDesc)
                                    }
                                }
                            },
                        )
                    }

                    if (state.isLoading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else if (state.documents.isEmpty()) {
                        if (state.searchQuery.isNotBlank()) {
                            EmptySearchResults(
                                query = state.searchQuery,
                                onClear = { viewModel.setSearchQuery("") },
                            )
                        } else {
                            EmptyLibrary(onImport = { importLauncher.launch(arrayOf("application/pdf")) })
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 310.dp),
                            contentPadding = PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(state.documents, key = { it.id.value }) { doc ->
                                DocumentCard(
                                    document = doc,
                                    onOpen = { onOpenDocument(doc.id.value) },
                                    onDelete = { viewModel.requestDelete(doc) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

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
                ) {
                    Text(strings.common.delete)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelDelete) {
                    Text(strings.common.cancel)
                }
            },
        )
    }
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
private fun DocumentCard(
    document: LibraryDocument,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var menuOpen by remember { mutableStateOf(false) }
    val percent = (document.progress * 100).toInt().coerceIn(0, 100)
    val lastOpenedFormatted = remember(document.lastOpenedAt, strings.locale) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, strings.locale)
            .format(Date(document.lastOpenedAt))
    }

    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // Document cover badge
            Surface(
                modifier = Modifier.width(56.dp).height(76.dp),
                shape = RoundedCornerShape(10.dp),
                color = if (document.accessRevoked) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Icon(
                        Icons.Default.Description,
                        contentDescription = null,
                        tint = if (document.accessRevoked) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        modifier = Modifier.padding(top = 6.dp).size(24.dp),
                    )
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    ) {
                        Text(
                            strings.library.pagesShort(document.pageCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        document.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box {
                        IconButton(
                            onClick = { menuOpen = true },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = strings.library.moreOptionsFor(document.title),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(strings.library.openDocument) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onOpen()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(strings.library.removeFromLibrary, color = MaterialTheme.colorScheme.error) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    onDelete()
                                },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        lastOpenedFormatted,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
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

                Spacer(Modifier.height(12.dp))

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
