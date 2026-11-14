package com.lexpira.feature.reader

import android.view.MotionEvent
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.focusable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.List as ListIcon
import androidx.compose.material.icons.filled.MenuBook as MenuBookIcon
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import com.lexpira.feature.annotate.text.ActiveSelectionOverlay
import com.lexpira.feature.annotate.text.CommentComposerSheet
import com.lexpira.feature.annotate.text.CommentThreadCard
import com.lexpira.feature.annotate.text.CommentMarkerLayer
import com.lexpira.feature.annotate.text.ContextualAnnotationToolbar
import com.lexpira.feature.annotate.text.HighlightCanvas
import com.lexpira.feature.annotate.text.MarginNotesPanel
import com.lexpira.feature.annotate.text.TextAnnotationViewModel
import com.lexpira.feature.annotate.text.findMarksAtPoint
import com.lexpira.feature.annotate.text.findMarksOverlappingSelection
import com.lexpira.feature.annotate.text.hasVisibleTextMark
import com.lexpira.feature.annotate.text.rememberPagePointMapper
import com.lexpira.core.input.AndroidStylusInputSource
import com.lexpira.core.input.HoverWordPipeline
import com.lexpira.core.input.HoverWordResult
import com.lexpira.core.input.StylusEvent
import com.lexpira.core.pdf.AndroidxPdfSession
import com.lexpira.core.pdf.PdfReaderView
import com.lexpira.core.pdf.ResolvedSelectionResult
import com.lexpira.core.pdf.SelectionExpandMode
import com.lexpira.feature.dictionary.DictionaryViewModel
import com.lexpira.feature.dictionary.DictionarySheet
import com.lexpira.feature.dictionary.DictionaryLanguageActions
import com.lexpira.feature.dictionary.selectionDictionaryRequest
import kotlinx.coroutines.launch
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
    initialPage: Int = -1,
    onOpenResearch: () -> Unit = {},
    onOpenVocabulary: () -> Unit = {},
    sourceCaptureId: String? = null,
    onOpenSplit: () -> Unit = {},
    paneFocusRequester: FocusRequester? = null,
    onActivatePane: () -> Unit = {},
    onOpenAiSettings: () -> Unit = onOpenSettings,
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val explanation by viewModel.explanation.collectAsState()
    val dictionaryViewModel: DictionaryViewModel = hiltViewModel()
    val dictionaryState by dictionaryViewModel.state.collectAsState()
    val ocrState by viewModel.ocr.collectAsState()
    val sourceTarget by viewModel.sourceTarget.collectAsState()
    val shareState by viewModel.shareState.collectAsState()
    val summaryState by viewModel.summary.collectAsState()
    val context = LocalContext.current
    val focus = paneFocusRequester ?: remember { FocusRequester() }
    val readerMode by viewModel.readerMode.collectAsState()
    var showMore by remember { mutableStateOf(false) }
    var showShortcuts by remember { mutableStateOf(false) }
    var shareConfirmation by remember { mutableStateOf(false) }
    var paneSize by remember { mutableStateOf(IntSize.Zero) }
    var readerBoxSize by remember { mutableStateOf(IntSize.Zero) }
    var hoverCardSize by remember { mutableStateOf(IntSize.Zero) }
    var hoverCardBounds by remember { mutableStateOf<Rect?>(null) }
    var isPointerInHoverCard by remember { mutableStateOf(false) }
    var sawHoverExitWhilePopupOpen by remember { mutableStateOf(false) }
    var hoverHoldUntilMs by remember { mutableStateOf(0L) }
    var showOcr by remember { mutableStateOf(false) }
    var hoverPreview by remember { mutableStateOf<ReaderViewModel.HoverLexicalPreview?>(null) }
    var hoverSaved by remember { mutableStateOf(false) }
    val hoverAllowed by viewModel.hoverPreference.collectAsState()
    val screen = androidx.compose.ui.platform.LocalConfiguration.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val scope = rememberCoroutineScope()
    val annotationViewModel: AnnotationViewModel = hiltViewModel()
    val annotationState by annotationViewModel.uiState.collectAsState()
    val textAnnotationViewModel: TextAnnotationViewModel = hiltViewModel()
    val textState by textAnnotationViewModel.uiState.collectAsState()
    var inkOverlay by remember { mutableStateOf<InkOverlayView?>(null) }
    var annotationMode by remember { mutableStateOf(InkToolStateMachine.InkMode.WRITE) }
    var showPenDock by rememberSaveable(documentId) { mutableStateOf(true) }
    var allowFingerDrawing by rememberSaveable(documentId) { mutableStateOf(false) }
    var showCommentComposer by remember { mutableStateOf(false) }
    var showMarginPanel by remember { mutableStateOf(false) }
    var viewportTick by remember { mutableStateOf(0) }
    var isDraggingSelection by remember { mutableStateOf(false) }
    var selectionToolbarSize by remember { mutableStateOf(IntSize.Zero) }

    var readerView by remember { mutableStateOf<PdfReaderView?>(null) }
    var sessionRef by remember { mutableStateOf<AndroidxPdfSession?>(null) }
    var hoverPopup by remember { mutableStateOf<HoverWordResult.Candidate?>(null) }
    var showAppearance by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var pageLabel by remember { mutableStateOf("—") }
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedResearchNote by remember { mutableStateOf<com.lexpira.core.annotation.model.Annotation?>(null) }
    var inspectedMarkIds by remember { mutableStateOf<List<String>>(emptyList()) }
    val latestAnnotations by rememberUpdatedState(textState.annotations)
    val latestSetInspectedMarkIds by rememberUpdatedState<(List<String>) -> Unit> { ids ->
        inspectedMarkIds = ids
    }

    LaunchedEffect(textState.message) {
        val msg = textState.message ?: return@LaunchedEffect
        textAnnotationViewModel.clearMessage()
        val isResearchNote = msg.contains("research note", ignoreCase = true)
        val result = snackbarHostState.showSnackbar(
            message = msg,
            actionLabel = if (isResearchNote) "Notebook" else null,
            duration = SnackbarDuration.Short,
        )
        if (isResearchNote && result == SnackbarResult.ActionPerformed) {
            onOpenResearch()
        }
    }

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
    fun clearHoverState() {
        pipeline.dismissPopup()
        hoverPopup = null
        hoverPreview = null
        hoverSaved = false
        hoverCardBounds = null
        isPointerInHoverCard = false
        sawHoverExitWhilePopupOpen = false
    }
    fun setReaderMode(mode: ReaderMode) {
        viewModel.setReaderMode(mode)
        if (mode == ReaderMode.READ) {
            annotationViewModel.setMode(InkToolStateMachine.InkMode.READ)
            textAnnotationViewModel.clearSelection(); dictionaryViewModel.dismiss()
            showMarginPanel = false; showCommentComposer = false; clearHoverState()
            inspectedMarkIds = emptyList()
        } else if (showPenDock) {
            annotationViewModel.setMode(InkToolStateMachine.InkMode.WRITE)
        }
    }
    fun command(command: ReaderCommand) {
        when (command) {
            ReaderCommand.SEARCH -> showSearch = true
            ReaderCommand.NEXT_PAGE -> viewModel.nextPage()
            ReaderCommand.PREVIOUS_PAGE -> viewModel.previousPage()
            ReaderCommand.ZOOM_IN -> readerView?.let { it.setZoom((it.zoom * 1.2f).coerceAtMost(8f)) }
            ReaderCommand.ZOOM_OUT -> readerView?.let { it.setZoom((it.zoom / 1.2f).coerceAtLeast(0.25f)) }
            ReaderCommand.FIT_PAGE -> readerView?.setZoom(1f)
            ReaderCommand.UNDO -> if (readerMode == ReaderMode.STUDY) {
                if (annotationState.mode != InkToolStateMachine.InkMode.READ) {
                    when {
                        annotationState.canUndo -> annotationViewModel.undo()
                        textState.canUndo -> textAnnotationViewModel.undo()
                    }
                } else {
                    when {
                        textState.canUndo -> textAnnotationViewModel.undo()
                        annotationState.canUndo -> annotationViewModel.undo()
                    }
                }
            }
            ReaderCommand.REDO -> if (readerMode == ReaderMode.STUDY) {
                if (annotationState.mode != InkToolStateMachine.InkMode.READ) {
                    when {
                        annotationState.canRedo -> annotationViewModel.redo()
                        textState.canRedo -> textAnnotationViewModel.redo()
                    }
                } else {
                    when {
                        textState.canRedo -> textAnnotationViewModel.redo()
                        annotationState.canRedo -> annotationViewModel.redo()
                    }
                }
            }
            ReaderCommand.STUDY -> setReaderMode(if (readerMode == ReaderMode.READ) ReaderMode.STUDY else ReaderMode.READ)
            ReaderCommand.SHORTCUTS -> showShortcuts = true
            ReaderCommand.ESCAPE -> {
                showSearch = false; showMarginPanel = false; dictionaryViewModel.dismiss(); viewModel.dismissExplanation()
                inspectedMarkIds = emptyList()
                textAnnotationViewModel.clearSelection(); clearHoverState()
                annotationViewModel.setMode(InkToolStateMachine.InkMode.READ); inkOverlay?.cancelActiveWork()
            }
        }
    }
    LaunchedEffect(shareState) {
        val ready = shareState as? ReaderViewModel.ShareUi.Ready ?: return@LaunchedEffect
        try { context.startActivity(android.content.Intent.createChooser(pdfShareIntent(ready.uri), "Share PDF · choose Samsung Notes if available")); viewModel.consumeShare() }
        catch (_: android.content.ActivityNotFoundException) { viewModel.shareUnavailable() }
    }

    LaunchedEffect(documentId) {
        viewModel.open(documentId, jumpToPage = if (initialPage >= 0) initialPage else null)
        textAnnotationViewModel.onDocumentOpened(documentId)
        if (readerMode == ReaderMode.STUDY && showPenDock) {
            annotationViewModel.setMode(InkToolStateMachine.InkMode.WRITE)
        }
    }
    LaunchedEffect(state, sourceCaptureId) {
        if (state is ReaderViewModel.UiState.Ready && sourceCaptureId != null) viewModel.locateVocabularySource(sourceCaptureId)
    }
    LaunchedEffect(sourceTarget, readerView) {
        val target = sourceTarget ?: return@LaunchedEffect
        readerView?.post {
            val quad = target.quad
            if (quad != null) readerView?.scrollToPassage(target.page, quad.left, quad.top)
            else readerView?.scrollToPage(target.page)
        }
    }
    LaunchedEffect(annotationState.mode) {
        if (annotationState.mode == InkToolStateMachine.InkMode.ERASE ||
            annotationState.mode == InkToolStateMachine.InkMode.LASSO
        ) {
            clearHoverState()
        }
    }
    LaunchedEffect(hoverAllowed) {
        if (!hoverAllowed) {
            clearHoverState()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            pipeline.dispose()
            readerView?.let { viewModel.retainViewport(it.saveViewportState()) }
            readerView?.unbind()
        }
    }

    LaunchedEffect(pipeline) {
        pipeline.outputs.collectLatest { output ->
            when (output) {
                is HoverWordPipeline.Output.PopupRequested -> {
                    sawHoverExitWhilePopupOpen = false
                    hoverPopup = output.result
                    hoverPreview = null
                    hoverSaved = false
                    try { hoverPreview = viewModel.hoverLexicalPreview(output.result) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { hoverPreview = null }
                }
                HoverWordPipeline.Output.PopupDismissed -> {
                    sawHoverExitWhilePopupOpen = true
                }
            }
        }
    }

    LaunchedEffect(hoverPopup, isPointerInHoverCard, sawHoverExitWhilePopupOpen, hoverHoldUntilMs) {
        val active = hoverPopup ?: return@LaunchedEffect
        pipeline.setPopupPinned(isPointerInHoverCard)
        if (!isPointerInHoverCard && sawHoverExitWhilePopupOpen) {
            val remainingHold = (hoverHoldUntilMs - SystemClock.uptimeMillis()).coerceAtLeast(0L)
            kotlinx.coroutines.delay(maxOf(1400L, remainingHold))
            if (hoverPopup == active && !isPointerInHoverCard && SystemClock.uptimeMillis() >= hoverHoldUntilMs) {
                hoverPopup = null
                hoverPreview = null
                hoverSaved = false
                hoverCardBounds = null
                sawHoverExitWhilePopupOpen = false
            }
        }
    }

    val openAnnotationNote: (com.lexpira.core.annotation.model.Annotation) -> Unit = { annotation ->
        if (annotation.type == com.lexpira.core.annotation.model.AnnotationType.RESEARCH_REFERENCE) {
            selectedResearchNote = annotation
        } else {
            textAnnotationViewModel.openThread(annotation.id.value)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        modifier = Modifier.fillMaxSize().onSizeChanged { paneSize = it }.onKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown || event.nativeKeyEvent.repeatCount != 0) false
            else ReaderShortcuts.resolve(event.nativeKeyEvent.keyCode, event.isCtrlPressed || event.isMetaPressed,
                event.isShiftPressed, event.isAltPressed)?.let { command(it); true } ?: false
        }.onFocusChanged { if (it.hasFocus) onActivatePane() }.focusRequester(focus).focusable(),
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
                    val readyAppearance = (state as? ReaderViewModel.UiState.Ready)?.appearance
                    HoverTranslateChip(
                        enabled = hoverAllowed,
                        onToggle = { next ->
                            viewModel.setHoverPreviewEnabled(next)
                            if (!next) clearHoverState()
                        },
                    )
                    TextButton(onClick = { command(ReaderCommand.STUDY) }) {
                        Text(if (readerMode == ReaderMode.STUDY) "Study" else "Read")
                    }
                    if (readerMode == ReaderMode.STUDY) {
                        IconButton(onClick = {
                            showPenDock = !showPenDock
                            if (showPenDock) {
                                if (annotationState.mode == InkToolStateMachine.InkMode.READ) {
                                    annotationViewModel.setMode(InkToolStateMachine.InkMode.WRITE)
                                }
                            } else {
                                annotationViewModel.setMode(InkToolStateMachine.InkMode.READ)
                                inkOverlay?.cancelActiveWork()
                            }
                        }) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = "S Pen toolbar",
                                tint = if (showPenDock) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { showMarginPanel = !showMarginPanel }) {
                            val noteCount = textState.annotations.count { it.isReaderMarginOrResearchNote() }
                            Text(if (noteCount > 0) "Notes ($noteCount)" else "Notes")
                        }
                    }
                    TextButton(onClick = { showAppearance = true }) {
                        Text(if (readyAppearance?.isDark == true) "Dark" else "Theme")
                    }
                    IconButton(onClick = onOpenVocabulary) {
                        Icon(Icons.Default.MenuBookIcon, contentDescription = "Vocabulary & Flashcards")
                    }
                    IconButton(onClick = { command(ReaderCommand.SEARCH) }) { Icon(Icons.Default.Search, "Search in document") }
                    IconButton(onClick = { showMore = true }) { Icon(Icons.Default.MoreVert, "Reader actions") }
                    DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                        fun action(block: () -> Unit) { showMore = false; block() }
                        DropdownMenuItem(text = { Text("Previous page · PgUp") }, onClick = { action { viewModel.previousPage() } })
                        DropdownMenuItem(text = { Text("Next page · PgDn") }, onClick = { action { viewModel.nextPage() } })
                        DropdownMenuItem(text = { Text("Zoom in · Ctrl++") }, onClick = { action { command(ReaderCommand.ZOOM_IN) } })
                        DropdownMenuItem(text = { Text("Zoom out · Ctrl+-") }, onClick = { action { command(ReaderCommand.ZOOM_OUT) } })
                        DropdownMenuItem(text = { Text("Fit page · Ctrl+0") }, onClick = { action { command(ReaderCommand.FIT_PAGE) } })
                        DropdownMenuItem(text = { Text("Open second PDF…") }, onClick = { action(onOpenSplit) })
                        DropdownMenuItem(text = { Text("Recognize current page (OCR)") }, onClick = { action { showOcr = true; viewModel.recognizePage(readerView?.currentPageIndex ?: 0) } })
                        DropdownMenuItem(text = { Text("Annotate") }, enabled = readerMode == ReaderMode.STUDY,
                            onClick = { action { showPenDock = true; annotationViewModel.setMode(InkToolStateMachine.InkMode.WRITE) } })
                        DropdownMenuItem(text = { Text("Margin notes") }, enabled = readerMode == ReaderMode.STUDY,
                            onClick = { action { showMarginPanel = !showMarginPanel } })
                        DropdownMenuItem(
                            text = { Text(if (hoverAllowed) "Hover translate: Açık (Kapat)" else "Hover translate: Kapalı (Aç)") },
                            onClick = {
                                action {
                                    val next = !hoverAllowed
                                    viewModel.setHoverPreviewEnabled(next)
                                    if (!next) clearHoverState()
                                }
                            },
                        )
                        DropdownMenuItem(text = { Text("Research notebook") }, onClick = { action(onOpenResearch) })
                        DropdownMenuItem(text = { Text("Vocabulary & language tools") }, onClick = { action(onOpenVocabulary) })
                        DropdownMenuItem(text = { Text("Share original PDF…") }, onClick = { action { viewModel.prepareShare(false) } })
                        DropdownMenuItem(text = { Text("Share PDF with ink/highlights…") }, onClick = { action { shareConfirmation = true } })
                        DropdownMenuItem(text = { Text("Reading appearance") }, onClick = { action { showAppearance = true } })
                        DropdownMenuItem(text = { Text("Keyboard shortcuts") }, onClick = { action { showShortcuts = true } })
                        DropdownMenuItem(text = { Text("Settings") }, onClick = { action(onOpenSettings) })
                    }
                },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding).onSizeChanged { readerBoxSize = it }) {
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
                                setOnTouchListener { _, event ->
                                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                                        focus.requestFocus()
                                        onActivatePane()
                                        if (hoverPopup != null) {
                                            clearHoverState()
                                        }
                                    }
                                    false
                                }
                                onHoverEvent = { event ->
                                    val drawingActive = inkOverlay?.hasUnfinishedStrokes() == true
                                    val activePopup = hoverPopup
                                    val corridorPadPx = with(density) { 28.dp.toPx() }
                                    val inHoverCorridor = activePopup != null && isPointInHoverCorridor(
                                        x = event.x,
                                        y = event.y,
                                        anchorX = activePopup.anchorX,
                                        anchorY = activePopup.anchorY,
                                        cardBounds = hoverCardBounds,
                                        corridorPadPx = corridorPadPx,
                                    )
                                    val interactingWithCard = isPointerInHoverCard ||
                                        inHoverCorridor ||
                                        SystemClock.uptimeMillis() < hoverHoldUntilMs
                                    val hoverReady = hoverAllowed &&
                                        !drawingActive &&
                                        annotationMode != InkToolStateMachine.InkMode.ERASE &&
                                        annotationMode != InkToolStateMachine.InkMode.LASSO
                                    if (hoverReady) {
                                        val stylusEvent = hoverDecoder.decode(event)
                                        val suppressForCard = interactingWithCard && (
                                            stylusEvent.type == StylusEvent.Type.HOVER_MOVE ||
                                                stylusEvent.type == StylusEvent.Type.HOVER_ENTER
                                            )
                                        if (!suppressForCard && (
                                                stylusEvent.type == StylusEvent.Type.HOVER_MOVE ||
                                                    stylusEvent.type == StylusEvent.Type.HOVER_ENTER ||
                                                    stylusEvent.type == StylusEvent.Type.HOVER_EXIT
                                                )
                                        ) {
                                            pipeline.onEvent(stylusEvent)
                                        }
                                    }
                                }
                                onViewportChanged = { pageIndex, fraction, zoom ->
                                    clearHoverState()
                                    viewModel.onViewportChanged(pageIndex, fraction, zoom)
                                    pageLabel = "Page ${pageIndex + 1} / ${current.pageCount}"
                                    viewportTick = viewportTick + 1
                                    val strokes = annotationViewModel.uiState.value.strokes
                                    val bridge = PdfViewInkBridge(this)
                                    val transforms = if (strokes.isEmpty()) {
                                        emptyMap()
                                    } else {
                                        strokes
                                            .map { it.pageIndex }
                                            .distinct()
                                            .mapNotNull { p -> bridge.pageTransform(p)?.let { p to it } }
                                            .toMap()
                                    }
                                    inkOverlay?.submitStrokes(strokes, transforms)
                                }
                                onSelectionChanged = { selection ->
                                    if (selection != null && selection.text.isNotBlank()) {
                                        latestSetInspectedMarkIds(emptyList())
                                        if (hoverPopup != null) {
                                            clearHoverState()
                                        }
                                        // Phase 3: capture the selection as a semantic
                                        // anchor and hand visual overlay & drag handles
                                        // over to Lexpira so Dark/OLED themes never invert
                                        // handles and only one menu appears.
                                        val regions = selection.bounds
                                            .groupBy { it.pageNum }
                                            .map { (page, rects) ->
                                                TextAnnotationViewModel.SelectionRegion(
                                                    pageIndex = page,
                                                    quads = rects.map { rect ->
                                                        com.lexpira.core.annotation.model.TextQuad(
                                                            left = rect.left,
                                                            top = rect.top,
                                                            right = rect.right,
                                                            bottom = rect.bottom,
                                                        )
                                                    },
                                                )
                                            }
                                        textAnnotationViewModel.captureSelection(
                                            text = selection.text.toString(),
                                            regions = regions,
                                            pageTextProvider = { page -> viewModel.pageTextFor(page) },
                                        )
                                        clearNativeSelectionVisual()
                                    } else {
                                        textAnnotationViewModel.clearSelection()
                                    }
                                }
                                onSingleTapDismissSelection = {
                                    isDraggingSelection = false
                                    latestSetInspectedMarkIds(emptyList())
                                    textAnnotationViewModel.clearSelection()
                                }
                                onSingleTapPdf = { pdfPt ->
                                    if (pdfPt == null) {
                                        latestSetInspectedMarkIds(emptyList())
                                        false
                                    } else {
                                        val hits = findMarksAtPoint(
                                            annotations = latestAnnotations,
                                            pageIndex = pdfPt.pageNum,
                                            pdfX = pdfPt.x,
                                            pdfY = pdfPt.y,
                                        )
                                        latestSetInspectedMarkIds(hits.map { it.id.value })
                                        hits.isNotEmpty()
                                    }
                                }
                                onRangeSelectionDrag = { anchorPage, anchorPt, focusPage, focusPt ->
                                    isDraggingSelection = true
                                    if (hoverPopup != null) {
                                        clearHoverState()
                                    }
                                    clearNativeSelectionVisual()
                                    textAnnotationViewModel.updateSelectionRangeCoalesced(
                                        resolver = {
                                            selectTextRange(anchorPage, anchorPt, focusPage, focusPt)
                                                ?.toTextRegionsPair()
                                        },
                                        pageTextProvider = { page -> viewModel.pageTextFor(page) },
                                    )
                                }
                                onRangeSelectionDragEnded = {
                                    isDraggingSelection = false
                                    clearNativeSelectionVisual()
                                }
                            }
                        },
                        update = { view ->
                            val ready = state as? ReaderViewModel.UiState.Ready ?: return@AndroidView
                            view.hasActiveSelection = textState.selection != null
                            view.suppressNativeSelectionMenu = true
                            if (sessionRef == null) {
                                // Session is created by the ViewModel; fetch it via engine binding.
                                viewModel.sessionFor(ready)?.let { session ->
                                    sessionRef = session
                                    view.bind(session, session.mutableNavigation())
                                    view.setAppearance(ready.appearance)
                                    val retained = viewModel.viewportState
                                    if (retained != null) view.restoreViewportState(retained)
                                    else {
                                        view.scrollToPage(ready.initialPageIndex)
                                        if (ready.initialZoom != 1f) view.setZoom(ready.initialZoom)
                                    }
                                }
                            } else {
                                view.setAppearance(ready.appearance)
                            }
                        },
                    )

                    // ---- text-mark layer (Phase 3) -----------------------------
                    // Highlights paint ABOVE the PDF bitmap layer and BELOW ink so
                    // reading-appearance transforms never recolor stored marks and
                    // handwriting still draws over highlights.
                    val mapper = rememberPagePointMapper(readerView)
                    val isDarkAppearance = (state as? ReaderViewModel.UiState.Ready)?.appearance?.isDark == true
                    val textMarks = textState.annotations.filter { it.hasVisibleTextMark() }
                    HighlightCanvas(
                        marks = textMarks,
                        mapper = mapper,
                        darkMode = isDarkAppearance,
                        modifier = Modifier.fillMaxSize(),
                        viewportTick = viewportTick,
                    )

                    // ---- active selection quads & non-inverted handles ------------
                    // Painted above highlights and below InkOverlayView so S Pen ink
                    // strokes stay higher priority while finger/Select drags on handles
                    // are crisp even in Dark/OLED reading themes.
                    ActiveSelectionOverlay(
                        selection = textState.selection,
                        mapper = mapper,
                        readerView = readerView,
                        darkMode = isDarkAppearance,
                        viewportTick = viewportTick,
                        onDragStateChanged = { dragging -> isDraggingSelection = dragging },
                        onHandleDrag = { anchorPage, anchorPt, focusPage, focusPt ->
                            if (hoverPopup != null) {
                                clearHoverState()
                            }
                            readerView?.clearNativeSelectionVisual()
                            textAnnotationViewModel.updateSelectionRangeCoalesced(
                                resolver = {
                                    readerView?.selectTextRange(anchorPage, anchorPt, focusPage, focusPt)
                                        ?.toTextRegionsPair()
                                },
                                pageTextProvider = { page -> viewModel.pageTextFor(page) },
                            )
                        },
                        modifier = Modifier.fillMaxSize(),
                    )

                    // ---- annotation layer (Phase 2) -----------------------------
                    val inkBridge = remember(readerView) { readerView?.let { PdfViewInkBridge(it) } }
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            InkOverlayView(context).apply {
                                inkOverlay = this
                                listener = object : InkOverlayView.Listener {
                                    override fun onStrokeCommitted(
                                        stroke: com.lexpira.core.ink.InkStroke,
                                        inkRender: androidx.ink.strokes.Stroke?,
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
                            val tickSnapshot = viewportTick
                            @Suppress("UNUSED_VARIABLE")
                            val ignoredRevision = annotationState.revision
                            annotationMode = annotationState.mode
                            overlay.documentId = annotationViewModel.documentId
                            overlay.documentRevision = 0
                            overlay.brushSpec = annotationState.brushSpec
                            overlay.allowFingerDrawing = allowFingerDrawing
                            overlay.setMode(annotationState.mode)
                            overlay.darkAppearance = isDarkAppearance
                            overlay.onHoverMotionEvent = { event ->
                                readerView?.handleExternalHoverEvent(event)
                            }
                            overlay.onTouchStrokeStarted = {
                                if (hoverPopup != null) {
                                    clearHoverState()
                                }
                                if (textState.selection != null || isDraggingSelection) {
                                    isDraggingSelection = false
                                    textAnnotationViewModel.clearSelection()
                                    readerView?.clearNativeSelectionVisual()
                                }
                            }
                            inkBridge?.let { bridge ->
                                @Suppress("UNUSED_VARIABLE")
                                val ignoredTick = tickSnapshot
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

                    // ---- interactive comment markers (Phase 3) -------------------
                    // Above ink; consumes input ONLY on a marker hit (fall-through
                    // otherwise), so pen strokes and scrolling are unaffected.
                    CommentMarkerLayer(
                        annotations = textState.annotations.filter {
                            it.type == com.lexpira.core.annotation.model.AnnotationType.MARGIN_NOTE ||
                                it.type == com.lexpira.core.annotation.model.AnnotationType.PARAGRAPH_COMMENT ||
                                it.type == com.lexpira.core.annotation.model.AnnotationType.RESEARCH_REFERENCE ||
                                it.type == com.lexpira.core.annotation.model.AnnotationType.TEXT_COMMENT
                        },
                        mapper = mapper,
                        onIndicatorTap = openAnnotationNote,
                        modifier = Modifier.fillMaxSize(),
                        viewportTick = viewportTick,
                    )

                    // ---- contextual annotation toolbar (Phase 3) -----------------
                    // Shown in BOTH Read and Study modes while a selection exists (and
                    // hidden during active handle dragging so fingers/stylus stay clear).
                    // System ActionMode is suppressed, so this is the single clean menu.
                    textState.selection?.takeIf { !isDraggingSelection }?.let { selection ->
                        val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
                        val unionRect = computeSelectionUnionRect(selection, mapper)
                        val containerW = if (readerBoxSize.width > 0) {
                            readerBoxSize.width
                        } else {
                            with(density) { screen.screenWidthDp.dp.toPx() }.toInt()
                        }
                        val containerH = if (readerBoxSize.height > 0) {
                            readerBoxSize.height
                        } else {
                            with(density) { screen.screenHeightDp.dp.toPx() }.toInt()
                        }
                        val marginPx = with(density) { 8.dp.toPx() }.toInt()
                        val maxToolbarWidthDp = with(density) {
                            ((containerW - marginPx * 2).coerceAtLeast(240)).toDp()
                        }
                        val bottomReservedPx = with(density) {
                            (if (readerMode == ReaderMode.STUDY && showPenDock) 92.dp else 16.dp).toPx()
                        }.toInt()
                        val fallbackWidthPx = with(density) { 460.dp.toPx() }.toInt()
                        val fallbackHeightPx = with(density) { 104.dp.toPx() }.toInt()
                        val handleClearancePx = with(density) { 38.dp.toPx() }.toInt()
                        val gapPx = with(density) { 12.dp.toPx() }.toInt()
                        val placement = computeSelectionToolbarPlacement(
                            selectionBounds = unionRect,
                            containerWidth = containerW,
                            containerHeight = containerH,
                            toolbarWidth = if (selectionToolbarSize.width > 0) selectionToolbarSize.width else fallbackWidthPx,
                            toolbarHeight = if (selectionToolbarSize.height > 0) selectionToolbarSize.height else fallbackHeightPx,
                            bottomReservedPx = bottomReservedPx,
                            marginPx = marginPx,
                            gapPx = gapPx,
                            handleClearancePx = handleClearancePx,
                        )
                        fun expandBy(mode: SelectionExpandMode) {
                            val view = readerView ?: return
                            textAnnotationViewModel.expandSelection(
                                expandBlock = { snap ->
                                    val region = if (mode == SelectionExpandMode.NEXT_WORD) {
                                        snap.regions.lastOrNull { it.quads.isNotEmpty() }
                                    } else {
                                        snap.regions.firstOrNull { it.quads.isNotEmpty() }
                                    } ?: return@expandSelection null
                                    val quads = region.quads.map { q ->
                                        com.lexpira.core.document.PageRect(q.left, q.top, q.right, q.bottom)
                                    }
                                    view.expandTextSelection(
                                        currentText = snap.text,
                                        currentPageIndex = region.pageIndex,
                                        currentQuads = quads,
                                        mode = mode,
                                    )?.toTextRegionsPair()
                                },
                                pageTextProvider = { page -> viewModel.pageTextFor(page) },
                            )
                        }
                        val overlappingMarks = remember(selection, textState.annotations) {
                            findMarksOverlappingSelection(textState.annotations, selection)
                        }
                        ContextualAnnotationToolbar(
                            onLocalSummary = {
                                val page = selection.regions.firstOrNull()?.pageIndex ?: 0
                                viewModel.previewSummary(
                                    text = selection.text,
                                    sourceAnchor = selection.anchor,
                                    pageIndex = page,
                                )
                            },
                            onDictionary = {
                                scope.launch {
                                    val page = selection.regions.firstOrNull()?.pageIndex ?: 0
                                    dictionaryViewModel.lookup(
                                        selectionDictionaryRequest(
                                            documentId, page, selection.text, viewModel.pageTextFor(page), selection.anchor,
                                        ),
                                    )
                                }
                            },
                            onHighlight = { semantic -> textAnnotationViewModel.highlightSelection(semantic) },
                            onAddNote = { showCommentComposer = true },
                            onCopy = {
                                clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(selection.text))
                                textAnnotationViewModel.clearSelection()
                                readerView?.clearNativeSelectionVisual()
                            },
                            onAddTag = { showCommentComposer = true },
                            onUnderline = textAnnotationViewModel::underlineSelection,
                            onStrikethrough = textAnnotationViewModel::strikeThroughSelection,
                            onResearchNote = {
                                textAnnotationViewModel.researchNoteSelection(body = selection.text, title = null)
                            },
                            onExplain = {
                                val page = selection.regions.firstOrNull()?.pageIndex ?: 0
                                viewModel.onExplainSelection(
                                    selectedText = selection.text,
                                    pageIndex = page,
                                    sourceAnchor = selection.anchor,
                                )
                            },
                            onDismiss = {
                                textAnnotationViewModel.clearSelection()
                                readerView?.clearNativeSelectionVisual()
                            },
                            selectedText = selection.text,
                            isStudyMode = readerMode == ReaderMode.STUDY,
                            isExpandingSelection = textState.isExpandingSelection,
                            onExpandNextWord = { expandBy(SelectionExpandMode.NEXT_WORD) },
                            onSelectSentence = { expandBy(SelectionExpandMode.SENTENCE) },
                            onSelectParagraph = { expandBy(SelectionExpandMode.PARAGRAPH) },
                            overlappingMarksCount = overlappingMarks.size,
                            onRemoveMarks = if (overlappingMarks.isNotEmpty()) {
                                {
                                    textAnnotationViewModel.removeMarks(
                                        marks = overlappingMarks,
                                        clearActiveSelection = true,
                                    )
                                    readerView?.clearNativeSelectionVisual()
                                }
                            } else {
                                null
                            },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .widthIn(max = maxToolbarWidthDp)
                                .onSizeChanged { selectionToolbarSize = it }
                                .offset {
                                    androidx.compose.ui.unit.IntOffset(placement.x, placement.y)
                                },
                        )
                    }

                    if (readerMode == ReaderMode.STUDY && showPenDock) {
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
                            allowFingerDrawing = allowFingerDrawing,
                            onAllowFingerDrawingChange = { allowFingerDrawing = it },
                            onDismiss = {
                                showPenDock = false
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
                        val fallbackWidthPx = with(density) { 360.dp.toPx() }.toInt()
                        val fallbackHeightPx = with(density) { 260.dp.toPx() }.toInt()
                        val containerW = if (readerBoxSize.width > 0) readerBoxSize.width else with(density) { screen.screenWidthDp.dp.toPx() }.toInt()
                        val containerH = if (readerBoxSize.height > 0) readerBoxSize.height else with(density) { screen.screenHeightDp.dp.toPx() }.toInt()
                        val bottomReserved = with(density) { (if (showPenDock) 92.dp else 16.dp).toPx() }.toInt()
                        val marginPx = with(density) { 8.dp.toPx() }.toInt()
                        val gapPx = with(density) { 22.dp.toPx() }.toInt()
                        val placement = computeHoverPopupPlacement(
                            anchorX = candidate.anchorX,
                            anchorY = candidate.anchorY,
                            containerWidth = containerW,
                            containerHeight = containerH,
                            cardWidth = if (hoverCardSize.width > 0) hoverCardSize.width else fallbackWidthPx,
                            cardHeight = if (hoverCardSize.height > 0) hoverCardSize.height else fallbackHeightPx,
                            bottomReservedPx = bottomReserved,
                            marginPx = marginPx,
                            gapPx = gapPx,
                        )
                        HoverWordCard(
                            candidate = candidate,
                            preview = hoverPreview,
                            savedToCards = hoverSaved,
                            onCardHoverChange = { inside ->
                                isPointerInHoverCard = inside
                                if (inside) {
                                    hoverHoldUntilMs = SystemClock.uptimeMillis() + 1800L
                                }
                            },
                            onCardInteract = {
                                hoverHoldUntilMs = SystemClock.uptimeMillis() + 3000L
                            },
                            onQuickSaveCard = { preview ->
                                hoverHoldUntilMs = SystemClock.uptimeMillis() + 3000L
                                viewModel.quickSaveHoverWord(candidate, preview) { ok ->
                                    if (ok) hoverSaved = true
                                }
                            },
                            onAiExplain = {
                                val request = viewModel.hoverRequest(candidate)
                                viewModel.onExplainSelection(
                                    selectedText = candidate.word,
                                    pageIndex = candidate.pageIndex,
                                    sentenceHint = candidate.sentence,
                                    sourceAnchor = request?.anchor,
                                )
                                clearHoverState()
                            },
                            onOpenDictionary = {
                                viewModel.hoverRequest(candidate)?.let(dictionaryViewModel::lookup)
                                clearHoverState()
                            },
                            onDismiss = {
                                clearHoverState()
                            },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .offset { androidx.compose.ui.unit.IntOffset(placement.x, placement.y) }
                                .onSizeChanged { hoverCardSize = it }
                                .onGloballyPositioned { coords -> hoverCardBounds = coords.boundsInParent() },
                        )
                    }
                    sourceTarget?.let { target ->
                        Card(Modifier.align(Alignment.BottomStart).padding(12.dp).widthIn(max = 420.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text(target.message)
                                if (target.needsRepair && sourceCaptureId != null) {
                                    TextButton(onClick = { textState.selection?.anchor?.let { viewModel.repairVocabularySource(sourceCaptureId, it) } },
                                        enabled = textState.selection?.anchor != null) { Text("Re-anchor to selected word") }
                                }
                            }
                        }
                    }

                    ExplanationCard(
                        state = explanation,
                        onConfirm = viewModel::confirmExplain,
                        onRetry = viewModel::retryExplain,
                        onOpenAiSettings = onOpenAiSettings,
                        onDismiss = viewModel::dismissExplanation,
                        onOpenResearch = onOpenResearch,
                        onSaveAsResearchNote = { result ->
                            textAnnotationViewModel.saveResearchNote(
                                body = result.explanation.explanationText,
                                title = aiExplanationTitle(result.explanation.word),
                                anchor = result.sourceAnchor,
                                fallbackQuote = result.sourceQuote,
                                fallbackPageIndex = result.sourcePageIndex,
                                isAiGenerated = true,
                                aiProvenance = "EVREN · ${result.explanation.modelId}",
                                onResult = { ok ->
                                    if (ok) viewModel.markExplanationSavedAsResearchNote()
                                },
                            )
                        },
                        modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                    )

                    val inspectedMarks = remember(inspectedMarkIds, textState.annotations) {
                        if (inspectedMarkIds.isEmpty()) {
                            emptyList()
                        } else {
                            val byId = textState.annotations
                                .filter { it.hasVisibleTextMark() }
                                .associateBy { it.id.value }
                            inspectedMarkIds.mapNotNull { byId[it] }
                        }
                    }
                    if (inspectedMarks.isNotEmpty() && textState.selection == null) {
                        MarkInspectorCard(
                            marks = inspectedMarks,
                            onChangeSemantic = { mark, semantic ->
                                textAnnotationViewModel.changeHighlightSemantic(mark, semantic)
                            },
                            onRemoveMark = { mark ->
                                textAnnotationViewModel.removeMarks(listOf(mark))
                                val remaining = inspectedMarkIds.filterNot { it == mark.id.value }
                                inspectedMarkIds = remaining
                            },
                            onRemoveAll = {
                                textAnnotationViewModel.removeMarks(inspectedMarks)
                                inspectedMarkIds = emptyList()
                            },
                            onOpenResearchNote = { note ->
                                inspectedMarkIds = emptyList()
                                selectedResearchNote = note
                            },
                            onDismiss = { inspectedMarkIds = emptyList() },
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 16.dp, start = 16.dp, end = 16.dp),
                        )
                    }

                    // ---- comment composer + thread (Phase 3) --------------------
                    if (showCommentComposer && textState.selection != null) {
                        CommentComposerSheet(
                            selectedQuote = textState.selection?.text.orEmpty(),
                            onSave = { body ->
                                textAnnotationViewModel.commentSelection(body)
                                showCommentComposer = false
                            },
                            onDismiss = { showCommentComposer = false },
                        )
                    }

                    textState.threads.firstOrNull { it.id.value == textState.activeThreadId }?.let { thread ->
                        val threadClipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                        val threadAnnotation = textState.annotations.firstOrNull {
                            it.id == thread.annotationId
                        }
                        CommentThreadCard(
                            thread = thread,
                            onReply = textAnnotationViewModel::replyToActiveThread,
                            onEditComment = textAnnotationViewModel::editComment,
                            onDeleteComment = textAnnotationViewModel::deleteComment,
                            onCopyQuote = {
                                val quote = threadAnnotation?.anchors?.firstOrNull()?.selectedText.orEmpty()
                                if (quote.isNotBlank()) {
                                    threadClipboard.setText(androidx.compose.ui.text.AnnotatedString(quote))
                                }
                            },
                            onNavigateToSource = {
                                threadAnnotation?.anchors?.firstOrNull()?.let { anchor ->
                                    readerView?.scrollToPage(anchor.startPageIndex)
                                }
                            },
                            onClose = textAnnotationViewModel::closeThread,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                        )
                    }

                    // ---- margin notes panel (Phase 3) ---------------------------
                    if (readerMode == ReaderMode.STUDY && showMarginPanel && mapper != null) {
                        val panelMapper = mapper
                        @Suppress("UNUSED_VARIABLE")
                        val marginTick = viewportTick
                        MarginNotesPanel(
                            notes = textState.annotations.filter { it.isReaderMarginOrResearchNote() },
                            viewportTop = 0f,
                            viewportHeight = paneSize.height.toFloat().coerceAtLeast(1f),
                            anchorYFor = { note ->
                                val anchor = note.anchors.firstOrNull()
                                val page = anchor?.pageGeometry?.firstOrNull()?.pageIndex ?: 0
                                val quad = anchor?.pageGeometry?.firstOrNull()?.quads?.firstOrNull()
                                if (quad != null) panelMapper.toViewport(page, quad.left, quad.top).y else 0f
                            },
                            onOpenNote = openAnnotationNote,
                            onJumpToSource = { note ->
                                note.anchors.firstOrNull()?.let { anchor ->
                                    readerView?.scrollToPage(anchor.startPageIndex)
                                }
                            },
                            modifier = Modifier.align(Alignment.CenterEnd).padding(8.dp),
                        )
                    }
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
    if (summaryState !is ReaderViewModel.SummaryUi.Hidden) AlertDialog(onDismissRequest = viewModel::dismissSummary,
        title = { Text("Academic AI summary") }, text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (val result = summaryState) {
                    is ReaderViewModel.SummaryUi.Preview -> {
                        if (result.localEligible) {
                            Text("On-device (AICore / Gemini Nano) requires Google tools opt-in; or summarize directly with EVREN.")
                        } else {
                            Text(
                                "On-device AICore is limited to English 401-12000 char selections (${result.localUnavailableReason ?: "not eligible"}). You can summarize directly with EVREN.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Text(result.text)
                    }
                    ReaderViewModel.SummaryUi.Working -> { Text("Preparing AI summary…"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    is ReaderViewModel.SummaryUi.Result -> { Text("AI-generated · ${result.provenance}", style = MaterialTheme.typography.labelMedium); Text(result.text) }
                    is ReaderViewModel.SummaryUi.Error -> {
                        Text(result.message, color = MaterialTheme.colorScheme.error)
                        if (result.canOpenAiSettings) {
                            TextButton(onClick = { viewModel.dismissSummary(); onOpenAiSettings() }) {
                                Text("Open AI Settings")
                            }
                        }
                    }
                    else -> Unit
                }
            }
        }, confirmButton = {
            when (val current = summaryState) {
                is ReaderViewModel.SummaryUi.Preview -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (current.localEligible) {
                        TextButton(onClick = viewModel::runLocalSummary) { Text("On device") }
                    }
                    Button(onClick = { viewModel.runCloudSummary(current.text) }) { Text("EVREN ile Özetle") }
                }
                is ReaderViewModel.SummaryUi.Error -> if (current.originalText != null) {
                    Button(onClick = { viewModel.runCloudSummary(current.originalText) }) { Text("EVREN ile Özetle") }
                }
                is ReaderViewModel.SummaryUi.Result -> TextButton(onClick = {
                    textAnnotationViewModel.saveResearchNote(
                        body = current.text,
                        title = "AI summary",
                        anchor = current.sourceAnchor,
                        fallbackQuote = current.sourceText ?: current.text,
                        fallbackPageIndex = current.sourcePageIndex,
                        isAiGenerated = true,
                        aiProvenance = current.provenance,
                    )
                    viewModel.dismissSummary()
                }) { Text("Save as AI research note") }
                else -> Unit
            }
        }, dismissButton = { TextButton(onClick = viewModel::dismissSummary) { Text("Close") } })
    selectedResearchNote?.let { note ->
        val researchPayload = note.payload as? com.lexpira.core.annotation.model.AnnotationPayload.ResearchNote
        val quote = note.anchors.firstOrNull()?.selectedText.orEmpty()
        val isVocabCapture = researchPayload == null
        AlertDialog(
            onDismissRequest = { selectedResearchNote = null },
            title = { Text(note.title?.takeIf { it.isNotBlank() } ?: if (isVocabCapture) "Vocabulary capture" else "Research note") },
            text = {
                Column(
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (researchPayload?.isAiGenerated == true) {
                        Text(
                            buildString {
                                append("AI-generated")
                                researchPayload.aiProvenance?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                    if (quote.isNotBlank()) {
                        Text(
                            "“${if (quote.length > 240) quote.take(239).trimEnd() + "…" else quote}”",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    note.content?.takeIf { it.isNotBlank() }?.let { body ->
                        Text(body, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    selectedResearchNote = null
                    if (isVocabCapture) onOpenVocabulary() else onOpenResearch()
                }) {
                    Text(if (isVocabCapture) "Open Vocabulary" else "Open in Research notebook")
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedResearchNote = null }) { Text("Close") }
            },
        )
    }
    if (showShortcuts) AlertDialog(onDismissRequest = { showShortcuts = false }, title = { Text("Keyboard shortcuts") },
        text = { Text("Ctrl+F  Search\nPgUp / PgDn  Page navigation\nCtrl++ / Ctrl+-  Zoom\nCtrl+0  Fit page\nCtrl+Z / Ctrl+Shift+Z  Undo / redo\nCtrl+D  Read / Study\nCtrl+Tab  Switch split document\nEsc  Close tools / cancel writing\nTab / Shift+Tab  Move keyboard focus") },
        confirmButton = { TextButton(onClick = { showShortcuts = false }) { Text("Close") } })
    if (shareConfirmation) AlertDialog(onDismissRequest = { shareConfirmation = false }, title = { Text("Share annotated PDF?") },
        text = { Text("Creates a new PDF containing ink appearance and text marks. Underlines/strikeouts use highlight-strip approximations. Comments and notebook notes stay in Lexpira. The original PDF is preserved. Select Samsung Notes in the share sheet if it accepts PDFs on this device.") },
        confirmButton = { TextButton(onClick = { shareConfirmation = false; viewModel.prepareShare(true) }) { Text("Prepare PDF") } },
        dismissButton = { TextButton(onClick = { shareConfirmation = false }) { Text("Cancel") } })
    if (shareState is ReaderViewModel.ShareUi.Working) AlertDialog(onDismissRequest = {}, title = { Text("Preparing PDF…") },
        text = { LinearProgressIndicator(Modifier.fillMaxWidth()) }, confirmButton = {})
    (shareState as? ReaderViewModel.ShareUi.Error)?.let { error -> AlertDialog(onDismissRequest = viewModel::consumeShare,
        title = { Text("PDF sharing") }, text = { Text(error.message) }, confirmButton = { TextButton(onClick = viewModel::consumeShare) { Text("Close") } }) }

    DictionarySheet(
        state = dictionaryState,
        onLanguage = dictionaryViewModel::setLanguage,
        onSave = dictionaryViewModel::save,
        onOpenVocabulary = { dictionaryViewModel.dismiss(); onOpenVocabulary() },
        onDismiss = dictionaryViewModel::dismiss,
        languageContent = {
            DictionaryLanguageActions(
                state = dictionaryState,
                dictionary = dictionaryViewModel,
                onOpenAiSettings = {
                    dictionaryViewModel.dismiss()
                    onOpenAiSettings()
                },
            )
        },
        onSaveCustom = { meaning, synonyms, alternatives ->
            dictionaryViewModel.saveCustom(meaning, synonyms, alternatives)
        },
    )
    if (showOcr) com.lexpira.feature.dictionary.OcrPageSheet(ocrState.loading, ocrState.result, ocrState.message,
        onWord = { word -> viewModel.ocrRequest(word)?.let(dictionaryViewModel::lookup); showOcr = false },
        onRetry = { viewModel.recognizePage(readerView?.currentPageIndex ?: 0) },
        onDismiss = { showOcr = false },
        onRepair = if (sourceCaptureId != null && sourceTarget?.needsRepair == true) ({ word ->
            viewModel.ocrRequest(word)?.anchor?.let { viewModel.repairVocabularySource(sourceCaptureId, it) }
            showOcr = false
        }) else null)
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
internal fun HoverTranslateChip(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    FilterChip(
        selected = enabled,
        onClick = { onToggle(!enabled) },
        leadingIcon = {
            Icon(
                Icons.Default.Translate,
                contentDescription = if (enabled) "Hover translate enabled" else "Hover translate disabled",
            )
        },
        label = { Text(if (enabled) "Hover: Açık" else "Hover") },
        modifier = modifier.padding(end = 4.dp),
    )
}

internal data class HoverPopupPlacement(
    val x: Int,
    val y: Int,
)

private fun ResolvedSelectionResult.toTextRegionsPair(): Pair<String, List<TextAnnotationViewModel.SelectionRegion>> {
    val regions = pages.map { page ->
        TextAnnotationViewModel.SelectionRegion(
            pageIndex = page.pageIndex,
            quads = page.quads.map { q ->
                com.lexpira.core.annotation.model.TextQuad(
                    left = q.left,
                    top = q.top,
                    right = q.right,
                    bottom = q.bottom,
                )
            },
        )
    }
    return text to regions
}

private fun computeSelectionUnionRect(
    selection: TextAnnotationViewModel.SelectionSnapshot,
    mapper: com.lexpira.feature.annotate.text.PagePointMapper?,
): Rect? {
    if (mapper == null) return null
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    for (region in selection.regions) {
        for (quad in region.quads) {
            val tl = mapper.toViewport(region.pageIndex, quad.left, quad.top)
            val br = mapper.toViewport(region.pageIndex, quad.right, quad.bottom)
            if (tl == androidx.compose.ui.geometry.Offset.Unspecified ||
                br == androidx.compose.ui.geometry.Offset.Unspecified
            ) {
                continue
            }
            if (!tl.x.isFinite() || !tl.y.isFinite() || !br.x.isFinite() || !br.y.isFinite()) continue
            minX = minOf(minX, tl.x, br.x)
            minY = minOf(minY, tl.y, br.y)
            maxX = maxOf(maxX, tl.x, br.x)
            maxY = maxOf(maxY, tl.y, br.y)
        }
    }
    if (!minX.isFinite() || !minY.isFinite() || !maxX.isFinite() || !maxY.isFinite()) {
        return null
    }
    return Rect(minX, minY, maxX, maxY)
}

internal fun computeSelectionToolbarPlacement(
    selectionBounds: Rect?,
    containerWidth: Int,
    containerHeight: Int,
    toolbarWidth: Int,
    toolbarHeight: Int,
    bottomReservedPx: Int,
    marginPx: Int,
    gapPx: Int,
    handleClearancePx: Int,
): HoverPopupPlacement {
    val safeW = containerWidth.coerceAtLeast(marginPx * 2 + 64)
    val safeH = containerHeight.coerceAtLeast(marginPx * 2 + 64)
    val clampedToolbarW = toolbarWidth.coerceIn(1, (safeW - marginPx * 2).coerceAtLeast(1))
    val usableBottom = (safeH - bottomReservedPx - marginPx).coerceAtLeast(marginPx + 64)
    val maxX = (safeW - clampedToolbarW - marginPx).coerceAtLeast(marginPx)
    val maxY = (usableBottom - toolbarHeight).coerceAtLeast(marginPx)

    if (selectionBounds == null || selectionBounds == Rect.Zero) {
        return HoverPopupPlacement(
            x = ((safeW - clampedToolbarW) / 2).coerceIn(marginPx, maxX),
            y = marginPx.coerceAtMost(maxY),
        )
    }

    val aboveY = (selectionBounds.top - gapPx - toolbarHeight).toInt()
    val belowY = (selectionBounds.bottom + handleClearancePx).toInt()
    val chosenY = when {
        aboveY >= marginPx -> aboveY
        belowY + toolbarHeight <= usableBottom -> belowY
        else -> marginPx
    }.coerceIn(marginPx, maxY)

    val centeredX = (selectionBounds.center.x - clampedToolbarW / 2f).toInt()
    return HoverPopupPlacement(
        x = centeredX.coerceIn(marginPx, maxX),
        y = chosenY,
    )
}

internal fun computeHoverPopupPlacement(
    anchorX: Float,
    anchorY: Float,
    containerWidth: Int,
    containerHeight: Int,
    cardWidth: Int,
    cardHeight: Int,
    bottomReservedPx: Int,
    marginPx: Int,
    gapPx: Int,
): HoverPopupPlacement {
    val safeWidth = containerWidth.coerceAtLeast(marginPx * 2 + 64)
    val safeHeight = containerHeight.coerceAtLeast(marginPx * 2 + 64)
    val usableBottom = (safeHeight - bottomReservedPx - marginPx).coerceAtLeast(marginPx + 64)
    val maxX = (safeWidth - cardWidth - marginPx).coerceAtLeast(marginPx)
    val maxY = (usableBottom - cardHeight).coerceAtLeast(marginPx)

    val placeBelow = anchorY + gapPx + cardHeight <= usableBottom || anchorY < usableBottom * 0.45f
    val rawY = if (placeBelow) {
        (anchorY + gapPx).toInt()
    } else {
        (anchorY - gapPx - cardHeight).toInt()
    }
    return HoverPopupPlacement(
        x = (anchorX - cardWidth * 0.25f).toInt().coerceIn(marginPx, maxX),
        y = rawY.coerceIn(marginPx, maxY),
    )
}

internal fun isPointInHoverCorridor(
    x: Float,
    y: Float,
    anchorX: Float,
    anchorY: Float,
    cardBounds: Rect?,
    corridorPadPx: Float,
): Boolean {
    if (cardBounds == null) return false
    if (cardBounds.inflate(corridorPadPx).contains(androidx.compose.ui.geometry.Offset(x, y))) {
        return true
    }
    val left = minOf(anchorX - corridorPadPx * 2f, cardBounds.left - corridorPadPx)
    val right = maxOf(anchorX + corridorPadPx * 2f, cardBounds.right + corridorPadPx)
    val top = minOf(anchorY - corridorPadPx, cardBounds.top - corridorPadPx)
    val bottom = maxOf(anchorY + corridorPadPx, cardBounds.bottom + corridorPadPx)
    return x in left..right && y in top..bottom
}

@Composable
internal fun HoverWordCard(
    candidate: HoverWordResult.Candidate,
    preview: ReaderViewModel.HoverLexicalPreview?,
    savedToCards: Boolean,
    onQuickSaveCard: (ReaderViewModel.HoverLexicalPreview) -> Unit,
    onAiExplain: () -> Unit,
    onOpenDictionary: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onCardHoverChange: (Boolean) -> Unit = {},
    onCardInteract: () -> Unit = {},
) {
    val cardInteraction = remember { MutableInteractionSource() }
    androidx.compose.material3.Surface(
        modifier = modifier
            .widthIn(min = 260.dp, max = 380.dp)
            .pointerInput(candidate.word, candidate.anchorX, candidate.anchorY) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        when (event.type) {
                            PointerEventType.Enter, PointerEventType.Move -> {
                                onCardHoverChange(true)
                            }
                            PointerEventType.Exit -> {
                                onCardHoverChange(false)
                            }
                            PointerEventType.Press, PointerEventType.Release -> {
                                onCardHoverChange(true)
                                onCardInteract()
                            }
                        }
                    }
                }
            }
            .clickable(
                interactionSource = cardInteraction,
                indication = null,
                onClick = onCardInteract,
            ),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        tonalElevation = 8.dp,
        shadowElevation = 8.dp,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            candidate.word,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        preview?.lemma?.takeIf { !it.equals(candidate.word, ignoreCase = true) }?.let { lemma ->
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "($lemma)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    preview?.ipa?.let { ipa ->
                        Text(
                            ipa,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss")
                }
            }

            if (preview == null) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                if (preview.senses.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    preview.senses.take(3).forEachIndexed { idx, sense ->
                        Column(modifier = Modifier.padding(vertical = 3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${idx + 1}.",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                sense.partOfSpeech?.let { pos ->
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        "[$pos]",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary,
                                    )
                                }
                                sense.domain?.let { dom ->
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        "· $dom",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.tertiary,
                                    )
                                }
                                sense.evidenceNote?.let {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "★ Bağlam",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            sense.turkishGloss?.let { tr ->
                                Text(
                                    tr,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                )
                            }
                            Text(
                                sense.englishGloss,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (sense.synonyms.isNotEmpty()) {
                                Text(
                                    "≈ ${sense.synonyms.joinToString(", ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                } else {
                    preview.translatedWord?.let { tr ->
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        Text(
                            "TR: $tr",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        )
                    } ?: run {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Çevrimdışı sözlükte bulunamadı — 'AI Bağlam' ile bağlama özel çeviri alın veya Sözlüğü açın.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            candidate.sentence?.let { sentence ->
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                Text(
                    sentence,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                preview?.translatedSentence?.let { trSentence ->
                    Spacer(Modifier.height(2.dp))
                    Text(
                        trSentence,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                if (preview != null && (preview.senses.isNotEmpty() || !preview.translatedWord.isNullOrBlank())) {
                    androidx.compose.material3.FilledTonalButton(
                        onClick = { onQuickSaveCard(preview) },
                        enabled = !savedToCards,
                    ) {
                        Text(if (savedToCards) "Kaydedildi ✓" else "+ Kelime Kartı")
                    }
                    TextButton(onClick = onAiExplain) { Text("AI Bağlam") }
                } else {
                    androidx.compose.material3.FilledTonalButton(onClick = onAiExplain) {
                        Text("AI Bağlam")
                    }
                    if (preview != null) {
                        TextButton(
                            onClick = { onQuickSaveCard(preview) },
                            enabled = !savedToCards,
                        ) {
                            Text(if (savedToCards) "Kaydedildi ✓" else "+ Kelime Kartı")
                        }
                    }
                }
                TextButton(onClick = onOpenDictionary) { Text("Sözlük") }
            }
        }
    }
}

private fun com.lexpira.core.annotation.model.Annotation.isReaderMarginOrResearchNote(): Boolean =
    type == com.lexpira.core.annotation.model.AnnotationType.MARGIN_NOTE ||
        type == com.lexpira.core.annotation.model.AnnotationType.PARAGRAPH_COMMENT ||
        (type == com.lexpira.core.annotation.model.AnnotationType.RESEARCH_REFERENCE &&
            payload is com.lexpira.core.annotation.model.AnnotationPayload.ResearchNote)

private fun aiExplanationTitle(word: String): String {
    val compact = word.replace(Regex("\\s+"), " ").trim()
    val preview = if (compact.length > 80) compact.take(79).trimEnd() + "…" else compact
    return if (preview.isEmpty()) "AI explanation" else "AI explanation: $preview"
}

@Composable
internal fun ExplanationCard(
    state: ReaderViewModel.ExplanationUi,
    onConfirm: () -> Unit,
    onRetry: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onDismiss: () -> Unit,
    onSaveAsResearchNote: (ReaderViewModel.ExplanationUi.Result) -> Unit = {},
    onOpenResearch: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (state is ReaderViewModel.ExplanationUi.Hidden) return
    Card(modifier = modifier.widthIn(max = 420.dp).heightIn(max = 520.dp)) {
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
                    Column(
                        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            state.payloadPreview,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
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
                    Column(
                        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    ) {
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
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "AI-generated content — review before citing.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            enabled = !state.savedAsResearchNote,
                            onClick = { onSaveAsResearchNote(state) },
                        ) {
                            Text(if (state.savedAsResearchNote) "Saved ✓" else "Save as research note")
                        }
                        if (state.savedAsResearchNote) {
                            TextButton(onClick = onOpenResearch) {
                                Text("Research notebook")
                            }
                        }
                    }
                }
                is ReaderViewModel.ExplanationUi.Error -> {
                    Text(
                        state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.retryRequest != null) {
                            OutlinedButton(onClick = onRetry) { Text("Tekrar Dene") }
                        }
                        if (state.canOpenAiSettings) {
                            Button(onClick = { onDismiss(); onOpenAiSettings() }) { Text("AI Ayarlarını Aç") }
                        }
                    }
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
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

@Composable
internal fun MarkInspectorCard(
    marks: List<com.lexpira.core.annotation.model.Annotation>,
    onChangeSemantic: (com.lexpira.core.annotation.model.Annotation, com.lexpira.core.annotation.model.HighlightSemantic) -> Unit,
    onRemoveMark: (com.lexpira.core.annotation.model.Annotation) -> Unit,
    onRemoveAll: () -> Unit,
    onOpenResearchNote: (com.lexpira.core.annotation.model.Annotation) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = marks.firstOrNull() ?: return
    val textMarkPayload = primary.payload as? com.lexpira.core.annotation.model.AnnotationPayload.TextMark
    val currentSemantic = textMarkPayload?.semantic
    val label = when (primary.type) {
        com.lexpira.core.annotation.model.AnnotationType.TEXT_HIGHLIGHT ->
            "Vurgu · ${currentSemantic?.defaultLabel ?: "Highlight"}"
        com.lexpira.core.annotation.model.AnnotationType.TEXT_UNDERLINE -> "Alt Çizgi"
        com.lexpira.core.annotation.model.AnnotationType.TEXT_STRIKETHROUGH -> "Üstü Çiz"
        com.lexpira.core.annotation.model.AnnotationType.RESEARCH_REFERENCE -> "Research note"
        else -> "Annotation"
    }
    val markColor = Color(((textMarkPayload?.colorArgbOverride ?: primary.colorArgb) and 0xFFFFFFFFL).toInt())
    val quote = primary.anchors.firstOrNull()?.selectedText.orEmpty().trim()

    Card(modifier = modifier.widthIn(max = 420.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(12.dp)
                        .height(12.dp)
                        .background(markColor, CircleShape),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close mark inspector")
                }
            }
            if (quote.isNotBlank()) {
                Text(
                    "“$quote”",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (primary.type == com.lexpira.core.annotation.model.AnnotationType.TEXT_HIGHLIGHT) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    com.lexpira.core.annotation.model.HighlightSemantic.entries.take(5).forEach { semantic ->
                        FilterChip(
                            selected = semantic == currentSemantic,
                            onClick = {
                                if (semantic != currentSemantic) {
                                    onChangeSemantic(primary, semantic)
                                }
                            },
                            label = { Text(semantic.defaultLabel, style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .width(10.dp)
                                        .height(10.dp)
                                        .background(Color(semantic.defaultArgb.toInt()), CircleShape),
                                )
                            },
                        )
                    }
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = { onRemoveMark(primary) }) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Rengi Kaldır", color = MaterialTheme.colorScheme.error)
                }
                if (primary.type == com.lexpira.core.annotation.model.AnnotationType.RESEARCH_REFERENCE) {
                    TextButton(onClick = { onOpenResearchNote(primary) }) {
                        Text("Notu Aç")
                    }
                }
                if (marks.size > 1) {
                    TextButton(onClick = onRemoveAll) {
                        Text("Tümünü Kaldır (${marks.size})")
                    }
                }
            }
        }
    }
}
