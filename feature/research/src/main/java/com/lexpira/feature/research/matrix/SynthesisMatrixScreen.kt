package com.lexpira.feature.research.matrix

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lexpira.core.annotation.model.MatrixCell
import com.lexpira.core.annotation.model.MatrixColumn
import com.lexpira.core.annotation.model.MatrixColumnType
import com.lexpira.core.annotation.model.SynthesisMatrix
import com.lexpira.core.annotation.model.SynthesisMatrixDetail
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.LibraryDocument
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SynthesisMatrixScreen(
    onBack: () -> Unit,
    onNavigateToDocument: (documentId: String) -> Unit,
    onOpenAnnotation: (annotationId: String) -> Unit = {},
    viewModel: SynthesisMatrixViewModel = hiltViewModel(),
) {
    val strings = LocalAppStrings.current
    val w2 = strings.research.workspace2
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var showCreateMatrix by remember { mutableStateOf(false) }
    var showAddColumn by remember { mutableStateOf(false) }
    var editingColumn by remember { mutableStateOf<MatrixColumn?>(null) }
    var showAddPaper by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var pendingExportFormat by remember { mutableStateOf(MatrixExportFormat.MARKDOWN) }
    var deleteMatrixTarget by remember { mutableStateOf<SynthesisMatrix?>(null) }
    var editingCell by remember { mutableStateOf<Triple<DocumentId, MatrixColumn, MatrixCell?>?>(null) }

    val saveFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        if (uri != null) {
            viewModel.writeExportToUri(uri, pendingExportFormat, w2.paperColumnHeader)
        }
    }

    LaunchedEffect(state.message) {
        val msg = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.activeDetail?.matrix?.title ?: w2.matrixTitle) },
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
                    if (state.activeDetail != null) {
                        IconButton(
                            onClick = { showAddPaper = true },
                            modifier = Modifier
                                .size(48.dp)
                                .semantics { contentDescription = w2.addPaperBtn },
                        ) {
                            Icon(Icons.Default.Description, contentDescription = null)
                        }
                        IconButton(
                            onClick = { showAddColumn = true },
                            modifier = Modifier
                                .size(48.dp)
                                .semantics { contentDescription = w2.addColumnBtn },
                        ) {
                            Icon(Icons.Default.ViewColumn, contentDescription = null)
                        }
                        IconButton(
                            onClick = { showExportDialog = true },
                            modifier = Modifier
                                .size(48.dp)
                                .semantics { contentDescription = w2.exportMatrixTitle },
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null)
                        }
                    }
                    IconButton(
                        onClick = { showCreateMatrix = true },
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = w2.newMatrixBtn },
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            if (state.matrices.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (matrix in state.matrices) {
                        val selected = matrix.id == state.selectedMatrixId
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.selectMatrix(matrix.id) },
                            label = { Text(matrix.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingIcon = if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = strings.common.delete,
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable { deleteMatrixTarget = matrix },
                                    )
                                }
                            } else {
                                null
                            },
                        )
                    }
                }
                HorizontalDivider()
            }

            val detail = state.activeDetail
            when {
                detail == null -> {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.TableChart,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp),
                            )
                            Text(
                                text = w2.noMatricesYet,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(onClick = { showCreateMatrix = true }) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(w2.newMatrixBtn)
                            }
                        }
                    }
                }
                detail.documentIds.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = w2.noPapersInMatrix,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = { showAddPaper = true }) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(w2.addPaperBtn)
                                }
                                OutlinedButton(onClick = { showAddColumn = true }) {
                                    Text(w2.addColumnBtn)
                                }
                            }
                        }
                    }
                }
                else -> {
                    SynthesisMatrixTable(
                        detail = detail,
                        documentTitles = state.documentTitles,
                        onOpenDocument = onNavigateToDocument,
                        onRemoveDocument = { docId -> viewModel.removePaper(docId) },
                        onMoveColumn = { colId, delta -> viewModel.moveColumn(colId, delta) },
                        onEditColumn = { col -> editingColumn = col },
                        onDeleteColumn = { colId -> viewModel.deleteColumn(colId) },
                        onClickCell = { docId, col, cell -> editingCell = Triple(docId, col, cell) },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    if (showCreateMatrix) {
        CreateMatrixDialog(
            onConfirm = { title, desc ->
                viewModel.createMatrix(title, desc)
                showCreateMatrix = false
            },
            onDismiss = { showCreateMatrix = false },
        )
    }

    if (showAddColumn) {
        ColumnEditorDialog(
            initialTitle = "",
            initialType = MatrixColumnType.TEXT,
            onConfirm = { title, type ->
                viewModel.addColumn(title, type)
                showAddColumn = false
            },
            onDismiss = { showAddColumn = false },
        )
    }

    editingColumn?.let { col ->
        ColumnEditorDialog(
            initialTitle = col.title,
            initialType = col.columnType,
            onConfirm = { title, type ->
                viewModel.updateColumn(col.id, title, type)
                editingColumn = null
            },
            onDismiss = { editingColumn = null },
        )
    }

    if (showAddPaper) {
        val existingDocIds = state.activeDetail?.documentIds?.map { it.value }?.toSet().orEmpty()
        AddPaperToMatrixDialog(
            documents = state.libraryDocuments.filterNot { it.id.value in existingDocIds },
            onSelect = { docId ->
                viewModel.addPaper(docId)
                showAddPaper = false
            },
            onDismiss = { showAddPaper = false },
        )
    }

    editingCell?.let { (docId, col, cell) ->
        MatrixCellEditorDialog(
            paperTitle = state.documentTitles[docId.value] ?: docId.value,
            column = col,
            initialContent = cell?.content.orEmpty(),
            linkedAnnotationIds = cell?.linkedAnnotationIds.orEmpty(),
            onOpenAnnotation = { annId ->
                editingCell = null
                onOpenAnnotation(annId)
            },
            onSave = { content, links ->
                viewModel.saveCell(docId, col.id, content, links)
                editingCell = null
            },
            onDismiss = { editingCell = null },
        )
    }

    if (showExportDialog) {
        MatrixExportDialog(
            onCopy = { format ->
                val text = viewModel.buildExportText(format, w2.paperColumnHeader)
                if (text != null) {
                    clipboard.setText(AnnotatedString(text))
                    scope.launch { snackbarHostState.showSnackbar(w2.matrixCopied) }
                }
                showExportDialog = false
            },
            onSaveFile = { format ->
                pendingExportFormat = format
                showExportDialog = false
                saveFileLauncher.launch(viewModel.exportFileName(format))
            },
            onDismiss = { showExportDialog = false },
        )
    }

    deleteMatrixTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteMatrixTarget = null },
            title = { Text(w2.deleteMatrixTitle(target.title)) },
            text = { Text(w2.deleteMatrixBody) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteMatrix(target.id)
                        deleteMatrixTarget = null
                    },
                ) { Text(strings.common.delete, color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteMatrixTarget = null }) { Text(strings.common.cancel) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SynthesisMatrixTable(
    detail: SynthesisMatrixDetail,
    documentTitles: Map<String, String>,
    onOpenDocument: (String) -> Unit,
    onRemoveDocument: (DocumentId) -> Unit,
    onMoveColumn: (com.lexpira.core.annotation.model.MatrixColumnId, Int) -> Unit,
    onEditColumn: (MatrixColumn) -> Unit,
    onDeleteColumn: (com.lexpira.core.annotation.model.MatrixColumnId) -> Unit,
    onClickCell: (DocumentId, MatrixColumn, MatrixCell?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val w2 = strings.research.workspace2
    val columns = remember(detail.columns) { detail.columns.sortedBy { it.sortOrder } }
    val documentIds = remember(detail.cells, documentTitles) {
        detail.documentIds.sortedWith(
            compareBy({ (documentTitles[it.value] ?: it.value).lowercase() }, { it.value }),
        )
    }
    val horizontalScroll = rememberScrollState()

    Column(
        modifier = modifier
            .horizontalScroll(horizontalScroll)
            .padding(12.dp),
    ) {
        // Header row
        Row(
            modifier = Modifier
                .background(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                    RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp),
                )
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(PAPER_COL_WIDTH)
                    .padding(horizontal = 12.dp),
            ) {
                Text(
                    text = w2.paperColumnHeader,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            columns.forEachIndexed { idx, col ->
                Column(
                    modifier = Modifier
                        .width(DATA_COL_WIDTH)
                        .padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = col.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (idx > 0) {
                            IconButton(
                                onClick = { onMoveColumn(col.id, -1) },
                                modifier = Modifier.size(24.dp),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = w2.moveColumnLeftDesc,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        if (idx < columns.lastIndex) {
                            IconButton(
                                onClick = { onMoveColumn(col.id, 1) },
                                modifier = Modifier.size(24.dp),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = w2.moveColumnRightDesc,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        IconButton(
                            onClick = { onEditColumn(col) },
                            modifier = Modifier.size(24.dp),
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = strings.research.renameAction, modifier = Modifier.size(14.dp))
                        }
                        if (columns.size > 1) {
                            IconButton(
                                onClick = { onDeleteColumn(col.id) },
                                modifier = Modifier.size(24.dp),
                            ) {
                                Icon(Icons.Default.Close, contentDescription = w2.deleteColumnDesc, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                    val typeLabel = when (col.columnType) {
                        MatrixColumnType.TEXT -> w2.columnTypeText
                        MatrixColumnType.RATING -> w2.columnTypeRating
                        MatrixColumnType.TAGS -> w2.columnTypeTags
                    }
                    Text(
                        text = typeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        HorizontalDivider()

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(items = documentIds, key = { it.value }) { docId ->
                val paperTitle = documentTitles[docId.value] ?: docId.value
                Row(
                    modifier = Modifier.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Card(
                        modifier = Modifier
                            .width(PAPER_COL_WIDTH)
                            .padding(end = 6.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(verticalAlignment = Alignment.Top) {
                                Text(
                                    text = paperTitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { onOpenDocument(docId.value) },
                                )
                                IconButton(
                                    onClick = { onRemoveDocument(docId) },
                                    modifier = Modifier.size(24.dp),
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = w2.removePaperFromMatrixDesc,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }
                    }

                    for (col in columns) {
                        val cell = detail.cellAt(docId, col.id)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .width(DATA_COL_WIDTH)
                                .heightIn(min = 84.dp)
                                .padding(horizontal = 4.dp)
                                .clickable { onClickCell(docId, col, cell) },
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                val text = cell?.content?.trim().orEmpty()
                                when {
                                    text.isEmpty() -> Text(
                                        text = "—",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.outline,
                                    )
                                    col.columnType == MatrixColumnType.TAGS -> {
                                        val tags = text.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            tags.forEach { tag ->
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                                ) {
                                                    Text(
                                                        text = tag,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    col.columnType == MatrixColumnType.RATING -> {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.tertiaryContainer,
                                        ) {
                                            Text(
                                                text = text,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            )
                                        }
                                    }
                                    else -> Text(
                                        text = text,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 5,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                val linkCount = cell?.linkedAnnotationIds?.size ?: 0
                                if (linkCount > 0) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            Icons.Default.Link,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(13.dp),
                                        )
                                        Text(
                                            text = w2.linkedAnnotationsCount(linkCount),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateMatrixDialog(
    onConfirm: (String, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val w2 = strings.research.workspace2
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(w2.newMatrixBtn) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(w2.matrixTitleLabel) },
                    placeholder = { Text(w2.defaultMatrixTitle) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(w2.matrixDescriptionLabel) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(title.trim().ifBlank { w2.defaultMatrixTitle }, description.trim().ifBlank { null }) }) {
                Text(strings.common.save)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnEditorDialog(
    initialTitle: String,
    initialType: MatrixColumnType,
    onConfirm: (String, MatrixColumnType) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val w2 = strings.research.workspace2
    var title by remember { mutableStateOf(initialTitle) }
    var type by remember { mutableStateOf(initialType) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialTitle.isBlank()) w2.addColumnBtn else strings.research.renameAction) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(w2.columnTitleLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(w2.columnTypeLabel, style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MatrixColumnType.entries.forEach { option ->
                        val label = when (option) {
                            MatrixColumnType.TEXT -> w2.columnTypeText
                            MatrixColumnType.RATING -> w2.columnTypeRating
                            MatrixColumnType.TAGS -> w2.columnTypeTags
                        }
                        FilterChip(
                            selected = type == option,
                            onClick = { type = option },
                            label = { Text(label) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(title.trim(), type) },
                enabled = title.isNotBlank(),
            ) { Text(strings.common.save) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
        },
    )
}

@Composable
private fun AddPaperToMatrixDialog(
    documents: List<LibraryDocument>,
    onSelect: (DocumentId) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val w2 = strings.research.workspace2
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(w2.addPaperBtn) },
        text = {
            if (documents.isEmpty()) {
                Text(strings.research.allDocuments, style = MaterialTheme.typography.bodyMedium)
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    documents.forEach { doc ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(doc.id) },
                        ) {
                            Text(
                                text = doc.title,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.close) }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MatrixCellEditorDialog(
    paperTitle: String,
    column: MatrixColumn,
    initialContent: String,
    linkedAnnotationIds: List<String>,
    onOpenAnnotation: (String) -> Unit,
    onSave: (String, List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val w2 = strings.research.workspace2
    var content by remember { mutableStateOf(initialContent) }
    var links by remember { mutableStateOf(linkedAnnotationIds) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${w2.editCellTitle} · ${column.title}") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = paperTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (column.columnType == MatrixColumnType.RATING) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("1/5", "2/5", "3/5", "4/5", "5/5").forEach { score ->
                            FilterChip(
                                selected = content.trim() == score,
                                onClick = { content = score },
                                label = { Text(score) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text(w2.cellContentLabel) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 8,
                )
                if (links.isNotEmpty()) {
                    Text(
                        text = w2.linkedAnnotationsCount(links.size),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        links.forEach { annId ->
                            AssistChip(
                                onClick = { onOpenAnnotation(annId) },
                                label = { Text(annId.take(16)) },
                                trailingIcon = {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = strings.common.delete,
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clickable { links = links - annId },
                                    )
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(content, links) }) { Text(strings.common.save) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
        },
    )
}

@Composable
private fun MatrixExportDialog(
    onCopy: (MatrixExportFormat) -> Unit,
    onSaveFile: (MatrixExportFormat) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val w2 = strings.research.workspace2
    var format by remember { mutableStateOf(MatrixExportFormat.MARKDOWN) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(w2.exportMatrixTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    MatrixExportFormat.MARKDOWN to w2.exportMatrixMarkdown,
                    MatrixExportFormat.CSV to w2.exportMatrixCsv,
                    MatrixExportFormat.LATEX to w2.exportMatrixLatex,
                ).forEach { (fmt, label) ->
                    FilterChip(
                        selected = format == fmt,
                        onClick = { format = fmt },
                        label = { Text(label) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onCopy(format) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.common.copy)
                    }
                    FilledTonalButton(onClick = { onSaveFile(format) }, modifier = Modifier.weight(1f)) {
                        Text(strings.research.saveToFile)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.close) }
        },
    )
}

private val PAPER_COL_WIDTH = 210.dp
private val DATA_COL_WIDTH = 220.dp
