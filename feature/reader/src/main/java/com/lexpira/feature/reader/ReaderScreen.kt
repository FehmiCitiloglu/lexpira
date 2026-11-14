package com.lexpira.feature.reader

import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.List as ListIcon
import androidx.compose.material.icons.filled.MenuBook as MenuBookIcon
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
import com.lexpira.feature.annotate.text.CommentComposerSheet
import com.lexpira.feature.annotate.text.CommentThreadCard
import com.lexpira.feature.annotate.text.CommentMarkerLayer
import com.lexpira.feature.annotate.text.ContextualAnnotationToolbar
import com.lexpira.feature.annotate.text.HighlightCanvas
import com.lexpira.feature.annotate.text.MarginNotesPanel
import com.lexpira.feature.annotate.text.TextAnnotationViewModel
import com.lexpira.feature.annotate.text.rememberPagePointMapper
import com.lexpira.core.input.AndroidStylusInputSource
import com.lexpira.core.input.HoverWordPipeline
import com.lexpira.core.input.HoverWordResult
import com.lexpira.core.input.StylusEvent
import com.lexpira.core.pdf.AndroidxPdfSession
import com.lexpira.core.pdf.PdfReaderView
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
    var showOcr by remember { mutableStateOf(false) }
    var hoverPreview by remember { mutableStateOf<ReaderViewModel.HoverLexicalPreview?>(null) }
    var hoverSaved by remember { mutableStateOf(false) }
    val hoverAllowed by viewModel.hoverPreference.collectAsState()
    val screen = androidx.compose.ui.platform.LocalConfiguration.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val hoverMaxX = with(density) { ((if (paneSize.width > 0) paneSize.width.toDp() else screen.screenWidthDp.dp) - 360.dp).toPx().toInt().coerceAtLeast(8) }
    val hoverMaxY = with(density) { ((if (paneSize.height > 0) paneSize.height.toDp() else screen.screenHeightDp.dp) - 420.dp).toPx().toInt().coerceAtLeast(8) }
    val scope = rememberCoroutineScope()
    val annotationViewModel: AnnotationViewModel = hiltViewModel()
    val annotationState by annotationViewModel.uiState.collectAsState()
    val latestStrokes by rememberUpdatedState(annotationState.strokes)
    val textAnnotationViewModel: TextAnnotationViewModel = hiltViewModel()
    val textState by textAnnotationViewModel.uiState.collectAsState()
    var inkOverlay by remember { mutableStateOf<InkOverlayView?>(null) }
    var annotationMode by remember { mutableStateOf(InkToolStateMachine.InkMode.WRITE) }
    var showPenDock by rememberSaveable(documentId) { mutableStateOf(true) }
    var allowFingerDrawing by rememberSaveable(documentId) { mutableStateOf(false) }
    var showCommentComposer by remember { mutableStateOf(false) }
    var showMarginPanel by remember { mutableStateOf(false) }
    var viewportTick by remember { mutableStateOf(0) }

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
    fun setReaderMode(mode: ReaderMode) {
        viewModel.setReaderMode(mode)
        if (mode == ReaderMode.READ) {
            annotationViewModel.setMode(InkToolStateMachine.InkMode.READ)
            textAnnotationViewModel.clearSelection(); dictionaryViewModel.dismiss()
            showMarginPanel = false; showCommentComposer = false; pipeline.dismissPopup()
            hoverPopup = null; hoverPreview = null; hoverSaved = false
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
            ReaderCommand.UNDO -> if (readerMode == ReaderMode.STUDY) { if (annotationState.mode == InkToolStateMachine.InkMode.WRITE) annotationViewModel.undo() else textAnnotationViewModel.undo() }
            ReaderCommand.REDO -> if (readerMode == ReaderMode.STUDY) { if (annotationState.mode == InkToolStateMachine.InkMode.WRITE) annotationViewModel.redo() else textAnnotationViewModel.redo() }
            ReaderCommand.STUDY -> setReaderMode(if (readerMode == ReaderMode.READ) ReaderMode.STUDY else ReaderMode.READ)
            ReaderCommand.SHORTCUTS -> showShortcuts = true
            ReaderCommand.ESCAPE -> {
                showSearch = false; showMarginPanel = false; dictionaryViewModel.dismiss(); viewModel.dismissExplanation()
                textAnnotationViewModel.clearSelection(); pipeline.dismissPopup(); hoverPopup = null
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
            pipeline.dismissPopup(); hoverPopup = null; hoverPreview = null; hoverSaved = false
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
                    hoverPopup = output.result
                    hoverPreview = null
                    hoverSaved = false
                    try { hoverPreview = viewModel.hoverLexicalPreview(output.result) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { hoverPreview = null }
                }
                HoverWordPipeline.Output.PopupDismissed -> {
                    kotlinx.coroutines.delay(450)
                    hoverPopup = null
                    hoverPreview = null
                    hoverSaved = false
                }
            }
        }
    }

    Scaffold(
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
                            val noteCount = textState.annotations.count {
                                it.type == com.lexpira.core.annotation.model.AnnotationType.MARGIN_NOTE ||
                                    it.type == com.lexpira.core.annotation.model.AnnotationType.PARAGRAPH_COMMENT
                            }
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
                                setOnTouchListener { _, event ->
                                    if (event.actionMasked == MotionEvent.ACTION_DOWN) { focus.requestFocus(); onActivatePane() }; false
                                }
                                onHoverEvent = { event ->
                                    val drawingActive = inkOverlay?.hasUnfinishedStrokes() == true
                                    val hoverReady = hoverAllowed &&
                                        readerMode == ReaderMode.STUDY &&
                                        !drawingActive &&
                                        annotationMode != InkToolStateMachine.InkMode.ERASE &&
                                        annotationMode != InkToolStateMachine.InkMode.LASSO
                                    if (hoverReady) {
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
                                    pipeline.dismissPopup(); hoverPopup = null; hoverPreview = null; hoverSaved = false
                                    viewModel.onViewportChanged(pageIndex, fraction, zoom)
                                    pageLabel = "Page ${pageIndex + 1} / ${current.pageCount}"
                                    viewportTick = viewportTick + 1
                                    val strokes = latestStrokes
                                    if (strokes.isNotEmpty()) {
                                        val bridge = PdfViewInkBridge(this)
                                        val transforms = strokes
                                            .map { it.pageIndex }
                                            .distinct()
                                            .mapNotNull { p -> bridge.pageTransform(p)?.let { p to it } }
                                            .toMap()
                                        inkOverlay?.submitStrokes(strokes, transforms)
                                    }
                                }
                                onSelectionChanged = { selection ->
                                    if (selection != null && selection.text.isNotBlank()) {
                                        // Phase 3: capture the selection as a semantic
                                        // anchor and show the contextual toolbar. AI
                                        // explanation is an EXPLICIT action only.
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
                                    } else {
                                        textAnnotationViewModel.clearSelection()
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
                    val textMarks = textState.annotations.filter { it.type.isTextMark }
                    HighlightCanvas(
                        marks = textMarks,
                        mapper = mapper,
                        darkMode = (state as? ReaderViewModel.UiState.Ready)?.appearance?.isDark == true,
                        modifier = Modifier.fillMaxSize(),
                        viewportTick = viewportTick,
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
                            val tickSnapshot = viewportTick
                            annotationMode = annotationState.mode
                            overlay.documentId = annotationViewModel.documentId
                            overlay.documentRevision = 0
                            overlay.brushSpec = annotationState.brushSpec
                            overlay.allowFingerDrawing = allowFingerDrawing
                            overlay.setMode(annotationState.mode)
                            overlay.darkAppearance =
                                (state as? ReaderViewModel.UiState.Ready)?.appearance?.isDark == true
                            overlay.onHoverMotionEvent = { event ->
                                readerView?.handleExternalHoverEvent(event)
                            }
                            readerView?.let { rv ->
                                @Suppress("UNUSED_VARIABLE")
                                val ignoredTick = tickSnapshot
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
                        onIndicatorTap = { annotation -> textAnnotationViewModel.openThread(annotation.id.value) },
                        modifier = Modifier.fillMaxSize(),
                        viewportTick = viewportTick,
                    )

                    // ---- contextual annotation toolbar (Phase 3) -----------------
                    textState.selection?.takeIf { readerMode == ReaderMode.STUDY }?.let { selection ->
                        val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
                        val firstQuad = selection.regions.firstOrNull()?.quads?.firstOrNull()
                        val anchorOffset = if (firstQuad != null && mapper != null) {
                            mapper.toViewport(selection.regions.first().pageIndex, firstQuad.left, firstQuad.top)
                        } else {
                            null
                        }
                        ContextualAnnotationToolbar(
                            onLocalSummary = { viewModel.previewSummary(selection.text) },
                            onDictionary = {
                                scope.launch {
                                    val page = selection.regions.firstOrNull()?.pageIndex ?: 0
                                    dictionaryViewModel.lookup(selectionDictionaryRequest(
                                        documentId, page, selection.text, viewModel.pageTextFor(page), selection.anchor,
                                    ))
                                }
                            },
                            onHighlight = { semantic -> textAnnotationViewModel.highlightSelection(semantic) },
                            onAddNote = { showCommentComposer = true },
                            onCopy = {
                                clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(selection.text))
                                textAnnotationViewModel.clearSelection()
                            },
                            onAddTag = { showCommentComposer = true },
                            onUnderline = textAnnotationViewModel::underlineSelection,
                            onStrikethrough = textAnnotationViewModel::strikeThroughSelection,
                            onResearchNote = {
                                textAnnotationViewModel.researchNoteSelection(body = selection.text, title = null)
                            },
                            onExplain = {
                                val page = selection.regions.firstOrNull()?.pageIndex ?: 0
                                viewModel.onExplainSelection(selection.text, page)
                            },
                            onDismiss = textAnnotationViewModel::clearSelection,
                            selectedText = selection.text,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .offset {
                                    // Near the selection, never over it: above the first
                                    // quad when space allows, clamped to the viewport.
                                    val x = ((anchorOffset?.x ?: 16f) - 120f).coerceAtLeast(8f)
                                    val y = ((anchorOffset?.y ?: 80f) - 76f).coerceAtLeast(8f)
                                    androidx.compose.ui.unit.IntOffset(x.toInt(), y.toInt())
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
                        HoverWordCard(
                            candidate = candidate,
                            preview = hoverPreview,
                            savedToCards = hoverSaved,
                            onQuickSaveCard = { preview ->
                                viewModel.quickSaveHoverWord(candidate, preview) { ok ->
                                    if (ok) hoverSaved = true
                                }
                            },
                            onAiExplain = {
                                viewModel.onExplainSelection(candidate.word, candidate.pageIndex)
                                hoverPopup = null; pipeline.dismissPopup()
                            },
                            onOpenDictionary = {
                                viewModel.hoverRequest(candidate)?.let(dictionaryViewModel::lookup)
                                hoverPopup = null; pipeline.dismissPopup()
                            },
                            onDismiss = { hoverPopup = null; pipeline.dismissPopup() },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .offset { androidx.compose.ui.unit.IntOffset(candidate.anchorX.toInt().coerceIn(8, hoverMaxX), (candidate.anchorY + 24f).toInt().coerceIn(8, hoverMaxY)) },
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
                        onDismiss = viewModel::dismissExplanation,
                        onSaveAsResearchNote = { explanationText, word ->
                            textAnnotationViewModel.researchNoteSelection(
                                body = explanationText,
                                title = "AI explanation: $word",
                                isAiGenerated = true,
                                aiProvenance = "EVREN",
                            )
                        },
                        modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                    )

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
                            notes = textState.annotations.filter {
                                it.type == com.lexpira.core.annotation.model.AnnotationType.MARGIN_NOTE ||
                                    it.type == com.lexpira.core.annotation.model.AnnotationType.PARAGRAPH_COMMENT
                            },
                            viewportTop = 0f,
                            viewportHeight = paneSize.height.toFloat().coerceAtLeast(1f),
                            anchorYFor = { note ->
                                val anchor = note.anchors.firstOrNull()
                                val page = anchor?.pageGeometry?.firstOrNull()?.pageIndex ?: 0
                                val quad = anchor?.pageGeometry?.firstOrNull()?.quads?.firstOrNull()
                                if (quad != null) panelMapper.toViewport(page, quad.left, quad.top).y else 0f
                            },
                            onOpenNote = { note -> textAnnotationViewModel.openThread(note.id.value) },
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
        title = { Text("On-device AI summary") }, text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                when (val result = summaryState) {
                    is ReaderViewModel.SummaryUi.Preview -> {
                        Text("English article selection only. Runs on supported AICore devices after Google tools consent. Continuing may download a model using your connection. No cloud fallback is used.")
                        Text(result.text)
                    }
                    ReaderViewModel.SummaryUi.Working -> { Text("Checking device / preparing on-device summary…"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    is ReaderViewModel.SummaryUi.Result -> { Text("AI-generated · Google AICore / Gemini Nano"); Text(result.text) }
                    is ReaderViewModel.SummaryUi.Error -> Text(result.message)
                    else -> Unit
                }
            }
        }, confirmButton = {
            if (summaryState is ReaderViewModel.SummaryUi.Preview) TextButton(onClick = viewModel::runLocalSummary) { Text("Continue on device") }
            else if (summaryState is ReaderViewModel.SummaryUi.Result) TextButton(onClick = {
                val result = summaryState as ReaderViewModel.SummaryUi.Result
                textAnnotationViewModel.researchNoteSelection(result.text, "On-device AI summary", true, "Google AICore / Gemini Nano")
                viewModel.dismissSummary()
            }) { Text("Save as AI research note") }
        }, dismissButton = { TextButton(onClick = viewModel::dismissSummary) { Text("Close") } })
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
        languageContent = { DictionaryLanguageActions(dictionaryState, dictionaryViewModel) },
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
private fun HoverWordCard(
    candidate: HoverWordResult.Candidate,
    preview: ReaderViewModel.HoverLexicalPreview?,
    savedToCards: Boolean,
    onQuickSaveCard: (ReaderViewModel.HoverLexicalPreview) -> Unit,
    onAiExplain: () -> Unit,
    onOpenDictionary: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    androidx.compose.material3.Surface(
        modifier = modifier.widthIn(min = 260.dp, max = 380.dp),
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
                            "Çevrimdışı anlam için sözlüğü açın veya kelime kartı oluşturun.",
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
                if (preview != null) {
                    androidx.compose.material3.FilledTonalButton(
                        onClick = { onQuickSaveCard(preview) },
                        enabled = !savedToCards,
                    ) {
                        Text(if (savedToCards) "Kaydedildi ✓" else "+ Kelime Kartı")
                    }
                }
                TextButton(onClick = onAiExplain) { Text("AI Bağlam") }
                TextButton(onClick = onOpenDictionary) { Text("Sözlük") }
            }
        }
    }
}

@Composable
private fun ExplanationCard(
    state: ReaderViewModel.ExplanationUi,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onSaveAsResearchNote: (explanationText: String, word: String) -> Unit = { _, _ -> },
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
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "AI-generated content — review before citing.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                    Row {
                        Button(
                            onClick = {
                                onSaveAsResearchNote(
                                    state.explanation.explanationText,
                                    state.explanation.word,
                                )
                            },
                        ) { Text("Save as research note") }
                    }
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
