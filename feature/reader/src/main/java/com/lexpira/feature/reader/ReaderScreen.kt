package com.lexpira.feature.reader

import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.document.ReadingAppearance
import com.lexpira.core.ink.InkOverlayView
import com.lexpira.core.ink.InkToolStateMachine
import com.lexpira.core.pdf.PdfViewInkBridge
import com.lexpira.feature.annotate.AnnotationToolbar
import com.lexpira.feature.annotate.AnnotationViewModel
import com.lexpira.core.input.AndroidStylusInputSource
import com.lexpira.core.input.HoverWordPipeline
import com.lexpira.core.input.HoverWordResult
import com.lexpira.core.input.StylusEvent
import com.lexpira.core.pdf.AndroidxPdfSession
import com.lexpira.core.pdf.PdfReaderView
import kotlinx.coroutines.flow.collectLatest

/**
 * Reader screen: minimal top toolbar over a large PDF viewport, with appearance
 * picker, in-document search, hover-to-word preview and the explicit
 * "explain selection with EVREN" flow. Keyboard/arrow navigation supported.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    documentId: String,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val explanation by viewModel.explanation.collectAsState()
    val scope = rememberCoroutineScope()
    val annotationViewModel: AnnotationViewModel = hiltViewModel()
    val annotationState by annotationViewModel.uiState.collectAsState()
    var inkOverlay by remember { mutableStateOf<InkOverlayView?>(null) }
    var annotationMode by remember { mutableStateOf(InkToolStateMachine.InkMode.READ) }

    var readerView by remember { mutableStateOf<PdfReaderView?>(null) }
    var sessionRef by remember { mutableStateOf<AndroidxPdfSession?>(null) }
    var hoverPopup by remember { mutableStateOf<HoverWordResult.Candidate?>(null) }
    var showAppearance by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var pageLabel by remember { mutableStateOf("—") }

    val pipeline = remember {
        HoverWordPipeline(
            scope = scope,
            resolver = { x, y ->
                val view = readerView
                if (view == null) {
                    HoverWordResult.None
                } else {
                    viewModel.resolveHoverWord(x, y) { vx, vy -> view.viewToPdf(vx, vy) }
                }
            },
        )
    }

    LaunchedEffect(documentId) { viewModel.open(documentId) }

    DisposableEffect(Unit) {
        onDispose {
            pipeline.dispose()
            readerView?.unbind()
        }
    }

    LaunchedEffect(pipeline) {
        pipeline.outputs.collectLatest { output ->
            when (output) {
                is HoverWordPipeline.Output.PopupRequested -> hoverPopup = output.result
                HoverWordPipeline.Output.PopupDismissed -> hoverPopup = null
            }
        }
    }

    Scaffold(
        topBar = {
            val current = state
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to library")
                    }
                },
                title = {
                    Column {
                        Text(
                            when (current) {
                                is ReaderViewModel.UiState.Ready -> current.title
                                else -> "Reader"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (current is ReaderViewModel.UiState.Ready) {
                                pageLabel.ifBlank { "Page 1 / ${current.pageCount}" }
                            } else {
                                ""
                            },
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.previousPage() }) {
                        Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "Previous page")
                    }
                    IconButton(onClick = { viewModel.nextPage() }) {
                        Icon(Icons.Default.KeyboardArrowRight, contentDescription = "Next page")
                    }
                    IconButton(onClick = { showSearch = !showSearch }) {
                        Icon(Icons.Default.Search, contentDescription = "Search in document")
                    }
                    IconButton(onClick = {
                        annotationViewModel.setMode(
                            if (annotationState.mode == InkToolStateMachine.InkMode.READ) {
                                InkToolStateMachine.InkMode.WRITE
                            } else {
                                InkToolStateMachine.InkMode.READ
                            }
                        )
                    }) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = if (annotationState.mode == InkToolStateMachine.InkMode.READ) {
                                "Annotate"
                            } else {
                                "Back to reading"
                            },
                        )
                    }
                    IconButton(onClick = { showAppearance = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Reading appearance")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "App settings")
                    }
                },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (val current = state) {
                ReaderViewModel.UiState.Loading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                is ReaderViewModel.UiState.Error -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(current.message, style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onBack) { Text("Back to library") }
                    }
                }

                is ReaderViewModel.UiState.PasswordRequired -> {
                    PasswordPrompt(
                        message = current.message,
                        onSubmit = viewModel::submitPassword,
                        onCancel = onBack,
                    )
                }

                is ReaderViewModel.UiState.Ready -> {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            PdfReaderView(context).apply {
                                readerView = this
                                onHoverEvent = { event ->
                                    // Hover dictionary is a Read-mode interaction:
                                    // suppressed entirely while annotating.
                                    if (annotationMode == InkToolStateMachine.InkMode.READ) {
                                        val stylusEvent = hoverDecoder.decode(event)
                                        if (stylusEvent.type == StylusEvent.Type.HOVER_MOVE ||
                                            stylusEvent.type == StylusEvent.Type.HOVER_ENTER ||
                                            stylusEvent.type == StylusEvent.Type.HOVER_EXIT
                                        ) {
                                            pipeline.onEvent(stylusEvent)
                                        }
                                    }
                                }
                                onViewportChanged = { pageIndex, fraction, zoom ->
                                    viewModel.onViewportChanged(pageIndex, fraction, zoom)
                                    pageLabel = "Page ${pageIndex + 1} / ${current.pageCount}"
                                }
                                onSelectionChanged = { selection ->
                                    if (selection != null && selection.text.isNotBlank()) {
                                        val page = selection.bounds.firstOrNull()?.pageNum ?: 0
                                        viewModel.onExplainSelection(selection.text.toString(), page)
                                    }
                                }
                            }
                        },
                        update = { view ->
                            val ready = state as? ReaderViewModel.UiState.Ready ?: return@AndroidView
                            if (sessionRef == null) {
                                // Session is created by the ViewModel; fetch it via engine binding.
                                viewModel.sessionFor(ready)?.let { session ->
                                    sessionRef = session
                                    view.bind(session, session.mutableNavigation())
                                    view.setAppearance(ready.appearance)
                                    view.scrollToPage(ready.initialPageIndex)
                                    if (ready.initialZoom != 1f) view.setZoom(ready.initialZoom)
                                }
                            } else {
                                view.setAppearance(ready.appearance)
                            }
                        },
                    )

                    // ---- annotation layer (Phase 2) -----------------------------
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            InkOverlayView(context).apply {
                                inkOverlay = this
                                listener = object : InkOverlayView.Listener {
                                    override fun onStrokeCommitted(
                                        stroke: com.lexpira.core.ink.InkStroke,
                                        inkRender: androidx.ink.strokes.Stroke,
                                    ) {
                                        annotationViewModel.onStrokeCommitted(stroke)
                                    }

                                    override fun onStrokesEraseRequested(strokeIds: List<String>) {
                                        annotationViewModel.onStrokesEraseRequested(strokeIds)
                                    }

                                    override fun onLassoSelection(
                                        lassoPagePoints: List<com.lexpira.core.ink.InkPagePoint>,
                                        strokeIds: List<String>,
                                    ) {
                                        annotationViewModel.onLassoSelection(lassoPagePoints, strokeIds)
                                    }
                                }
                            }
                        },
                        update = { overlay ->
                            annotationMode = annotationState.mode
                            overlay.documentId = annotationViewModel.documentId
                            overlay.documentRevision = 0
                            overlay.brushSpec = annotationState.brushSpec
                            overlay.setMode(annotationState.mode)
                            overlay.darkAppearance =
                                (state as? ReaderViewModel.UiState.Ready)?.appearance?.isDark == true
                            readerView?.let { rv ->
                                val bridge = PdfViewInkBridge(rv)
                                overlay.coordinateBridge = bridge
                                overlay.pageTransformsProvider = { page -> bridge.pageTransform(page) }
                                val transforms = annotationState.strokes
                                    .map { it.pageIndex }
                                    .distinct()
                                    .mapNotNull { page -> bridge.pageTransform(page)?.let { page to it } }
                                    .toMap()
                                overlay.submitStrokes(annotationState.strokes, transforms)
                            }
                        },
                    )

                    if (annotationState.mode != InkToolStateMachine.InkMode.READ) {
                        AnnotationToolbar(
                            state = annotationState,
                            onModeChange = annotationViewModel::setMode,
                            onBrushChange = annotationViewModel::setBrush,
                            onThicknessChange = annotationViewModel::setThickness,
                            onColorChange = annotationViewModel::setColor,
                            onUndo = annotationViewModel::undo,
                            onRedo = annotationViewModel::redo,
                            onDeleteSelection = annotationViewModel::deleteSelection,
                            onDuplicateSelection = annotationViewModel::duplicateSelection,
                            onClearSelection = annotationViewModel::clearSelection,
                            onExport = annotationViewModel::export,
                            onSwitchToRead = {
                                annotationViewModel.setMode(InkToolStateMachine.InkMode.READ)
                                inkOverlay?.cancelActiveWork()
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(12.dp),
                        )
                    }

                    if (showSearch) {
                        SearchPanel(
                            onClose = { showSearch = false },
                            onSearch = { query -> viewModel.search(query) { page -> readerView?.scrollToPage(page) } },
                            resultCount = viewModel.searchResultCount.value,
                        )
                    }

                    hoverPopup?.let { candidate ->
                        HoverWordCard(
                            candidate = candidate,
                            onDismiss = { hoverPopup = null; pipeline.dismissPopup() },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(
                                    start = candidate.anchorX.coerceIn(8f, 800f).dp,
                                    top = (candidate.anchorY + 24f).coerceIn(8f, 600f).dp,
                                ),
                        )
                    }

                    ExplanationCard(
                        state = explanation,
                        onConfirm = viewModel::confirmExplain,
                        onDismiss = viewModel::dismissExplanation,
                        modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                    )
                }
            }
        }
    }

    if (showAppearance && state is ReaderViewModel.UiState.Ready) {
        ModalBottomSheet(onDismissRequest = { showAppearance = false }) {
            AppearancePicker(
                current = (state as ReaderViewModel.UiState.Ready).appearance,
                onSelect = {
                    viewModel.setAppearance(it)
                    showAppearance = false
                },
            )
        }
    }
}

private val hoverDecoder = AndroidStylusInputSource()

@Composable
private fun PasswordPrompt(
    message: String,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Password required") },
        text = {
            Column {
                Text(message)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Document password") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSubmit(password) }, enabled = password.isNotEmpty()) { Text("Open") }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Cancel") }
        },
    )
}

@Composable
private fun SearchPanel(
    onClose: () -> Unit,
    onSearch: (String) -> Unit,
    resultCount: Int,
) {
    var query by remember { mutableStateOf("") }
    Card(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    onSearch(it)
                },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("Search in document") },
            )
            Spacer(Modifier.width(8.dp))
            Text("$resultCount matches", style = MaterialTheme.typography.labelMedium)
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Close search")
            }
        }
    }
}

@Composable
private fun HoverWordCard(
    candidate: HoverWordResult.Candidate,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.widthIn(max = 320.dp)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    candidate.word,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss")
                }
            }
            candidate.sentence?.let {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                "Local preview — no network request",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
            )
        }
    }
}

@Composable
private fun ExplanationCard(
    state: ReaderViewModel.ExplanationUi,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state is ReaderViewModel.ExplanationUi.Hidden) return
    Card(modifier = modifier.widthIn(max = 420.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "EVREN explanation",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss")
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
            when (state) {
                is ReaderViewModel.ExplanationUi.ConsentPreview -> {
                    Text(
                        state.payloadPreview,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row {
                        Button(onClick = onConfirm) { Text("Send to EVREN") }
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = onDismiss) { Text("Cancel") }
                    }
                }
                ReaderViewModel.ExplanationUi.Loading -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.height(20.dp).width(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Asking EVREN…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                is ReaderViewModel.ExplanationUi.Result -> {
                    Text(state.explanation.word, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(state.explanation.explanationText, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        buildString {
                            append("Model: ").append(state.explanation.modelId)
                            if (state.explanation.fromCache) append(" · cached")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
                is ReaderViewModel.ExplanationUi.Error -> {
                    Text(state.message, style = MaterialTheme.typography.bodyMedium)
                }
                ReaderViewModel.ExplanationUi.Hidden -> Unit
            }
        }
    }
}

@Composable
fun AppearancePicker(
    current: ReadingAppearance,
    onSelect: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Text("Reading appearance", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            "Applied at render time; the PDF file itself is never modified.",
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(12.dp))
        ReadingAppearance.PRESETS.forEach { preset ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(preset.id) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(28.dp)
                        .height(20.dp)
                        .background(Color(preset.pageTint ?: 0xFFFFFFFF.toInt())),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    preset.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                if (preset.id == current.id) {
                    Text("Active", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}