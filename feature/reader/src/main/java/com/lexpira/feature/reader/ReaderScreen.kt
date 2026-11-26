package com.lexpira.feature.reader

import android.app.Activity
import android.content.ContextWrapper
import android.view.MotionEvent
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.focusable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.LinearScale
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Switch
import com.lexpira.core.common.preferences.AppThemeMode
import com.lexpira.core.common.preferences.ReaderLayoutMode
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.common.text.PdfTextCleaner
import com.lexpira.core.common.i18n.ReaderStrings
import com.lexpira.core.common.i18n.SupportedLanguages
import com.lexpira.core.designsystem.AiContentReportDialog
import com.lexpira.core.designsystem.AiContentReportTarget
import com.lexpira.core.designsystem.LanguageSelectorDialog
import com.lexpira.core.designsystem.LanguageSelectorPill
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.document.ReadingAppearance
import com.lexpira.core.document.SearchHit
import com.lexpira.core.ink.ExtendedMarginGeometry
import com.lexpira.core.ink.InkOverlayView
import com.lexpira.core.ink.InkToolStateMachine
import com.lexpira.core.input.SpenAirActionBridge
import com.lexpira.core.pdf.PdfViewInkBridge
import com.lexpira.core.pdf.TextMarkPdfExportService
import com.lexpira.core.pdf.UnifiedExportOptions
import com.lexpira.feature.annotate.AnnotationToolbar
import com.lexpira.feature.annotate.AnnotationViewModel
import com.lexpira.feature.annotate.text.ActiveSelectionOverlay
import com.lexpira.feature.annotate.text.CommentComposerSheet
import com.lexpira.feature.annotate.text.CommentThreadCard
import com.lexpira.feature.annotate.text.CommentMarkerLayer
import com.lexpira.feature.annotate.text.CustomTextMarkColors
import com.lexpira.feature.annotate.text.MarginNoteComposerSheet
import com.lexpira.feature.annotate.text.QuickTagPickerSheet
import com.lexpira.feature.annotate.text.ContextualAnnotationToolbar
import com.lexpira.feature.annotate.text.HighlightCanvas
import com.lexpira.feature.annotate.text.MarginNotesPanel
import com.lexpira.feature.annotate.text.TextAnnotationViewModel
import com.lexpira.feature.annotate.text.findMarksAtPoint
import com.lexpira.feature.annotate.text.findMarksOverlappingSelection
import com.lexpira.feature.annotate.text.hasVisibleTextMark
import com.lexpira.feature.annotate.text.rememberPagePointMapper
import com.lexpira.core.input.AndroidStylusInputSource
import com.lexpira.core.input.DocumentGestureStateMachine
import com.lexpira.core.input.HoverButtonScrollController
import com.lexpira.core.input.HoverWordPipeline
import com.lexpira.core.input.HoverWordResult
import com.lexpira.core.input.StylusEvent
import com.lexpira.core.input.WorkspaceDocumentMode
import com.lexpira.core.pdfedit.InkExportStrategy
import com.lexpira.core.pdfedit.PdfPageRectDto
import com.lexpira.core.pdfedit.PdfStandardAnnotationSpec
import com.lexpira.core.pdfedit.PdfStandardAnnotationType
import com.lexpira.core.pdfedit.PdfTextBoxSpec
import androidx.compose.runtime.withFrameNanos
import java.util.UUID
import kotlin.math.roundToInt
import com.lexpira.core.pdf.AndroidxPdfSession
import com.lexpira.core.pdf.PdfReaderView
import com.lexpira.core.pdf.ResolvedSelectionResult
import com.lexpira.core.pdf.SelectionExpandMode
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Timer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lexpira.core.designsystem.FocusTimerDialog
import com.lexpira.core.designsystem.FocusTimerPill
import com.lexpira.feature.dictionary.DictionaryViewModel
import com.lexpira.feature.dictionary.DictionarySheet
import com.lexpira.feature.dictionary.DictionaryLanguageActions
import com.lexpira.feature.dictionary.SystemTranslateLauncher
import com.lexpira.feature.dictionary.selectionDictionaryRequest
import com.lexpira.feature.research.QuickFsrsCardSeed
import com.lexpira.feature.research.QuickFsrsCardSheet
import kotlinx.coroutines.launch

internal data class PendingPageJump(
    val pageIndex: Int,
    val offsetFraction: Float = 0f,
    val passageX: Float? = null,
    val passageY: Float? = null,
    val reason: NavJumpReason = NavJumpReason.EXPLICIT_JUMP,
)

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
    onOpenSameInSidePane: ((targetPage: Int) -> Unit)? = null,
    onOpenResearchSidePane: (() -> Unit)? = null,
    onOpenAskPdfSidePane: ((pageIndex: Int, selectedText: String?) -> Unit)? = null,
    onAddQuoteToSideNote: ((formattedSnippet: String) -> Unit)? = null,
    syncScrollEnabled: Boolean = false,
    externalSyncScrollFraction: Pair<Long, Float>? = null,
    externalNavigateToPage: Pair<Long, Int>? = null,
    onReportScrollFraction: ((Float) -> Unit)? = null,
    onCurrentPageChanged: ((Int) -> Unit)? = null,
    onOpenImageOcclusion: ((excerptId: String) -> Unit)? = null,
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val explanation by viewModel.explanation.collectAsState()
    val aiPrefs by viewModel.aiPreferences.collectAsState()
    val activeAiProviderName by viewModel.activeAiProviderName.collectAsState()
    val dictionaryViewModel: DictionaryViewModel = hiltViewModel()
    val dictionaryState by dictionaryViewModel.state.collectAsState()
    val ocrState by viewModel.ocr.collectAsState()
    val regionOcrState by viewModel.regionOcr.collectAsState()
    val regionClipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val sourceTarget by viewModel.sourceTarget.collectAsState()
    val shareState by viewModel.shareState.collectAsState()
    val summaryState by viewModel.summary.collectAsState()
    val learningDecks by viewModel.learningDecks.collectAsState()
    val quickCardAi by viewModel.quickCardAi.collectAsState()
    var quickCardSeed by remember { mutableStateOf<QuickFsrsCardSeed?>(null) }
    val openQuickCardSheet: (QuickFsrsCardSeed) -> Unit = { seed ->
        viewModel.refreshLearningDecks()
        quickCardSeed = seed
    }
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
    var hoverActionCommand by remember { mutableStateOf(ReaderViewModel.HoverActionCommand.AUTO) }
    var hoverRefreshNonce by remember { mutableStateOf(0) }
    var isHoverPickerOpen by remember { mutableStateOf(false) }
    val hoverAllowed by viewModel.hoverPreference.collectAsState()
    val screen = androidx.compose.ui.platform.LocalConfiguration.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val scope = rememberCoroutineScope()
    val annotationViewModel: AnnotationViewModel = hiltViewModel()
    val annotationState by annotationViewModel.uiState.collectAsState()
    val textAnnotationViewModel: TextAnnotationViewModel = hiltViewModel()
    val textState by textAnnotationViewModel.uiState.collectAsState()
    val pdfEditViewModel: PdfEditViewModel = hiltViewModel()
    val pdfEditState by pdfEditViewModel.uiState.collectAsState()
    val aiV2ViewModel: ReaderAiV2ViewModel = hiltViewModel()
    val visionState by aiV2ViewModel.visionState.collectAsState()
    val socraticState by aiV2ViewModel.socraticState.collectAsState()
    var showAskPdfModal by remember { mutableStateOf(false) }
    val batchOcrProgress by pdfEditViewModel.ocrProgress.collectAsState()
    var editingTextBox by remember { mutableStateOf<PdfTextBoxSpec?>(null) }
    var showFormInspector by remember { mutableStateOf(false) }
    var showDocumentOcrSheet by remember { mutableStateOf(false) }
    var showMergeSplitDialog by remember { mutableStateOf(false) }
    var showNativeTextUnavailable by remember { mutableStateOf(false) }
    var showDiscardEditConfirm by remember { mutableStateOf(false) }
    var pendingImageInsertTarget by remember { mutableStateOf<String?>(null) }
    var pendingPageInsertIndex by remember { mutableIntStateOf(0) }
    var pendingSplitRange by remember { mutableStateOf("1") }
    val hoverScrollController = remember(documentId) { HoverButtonScrollController() }
    var hoverScrollIndicator by remember {
        mutableStateOf(HoverButtonScrollController.ScrollDirection.NONE)
    }
    var hoverScrollHolding by remember { mutableStateOf(false) }
    var inkOverlay by remember { mutableStateOf<InkOverlayView?>(null) }
    var annotationMode by remember { mutableStateOf(InkToolStateMachine.InkMode.WRITE) }
    var showPenDock by rememberSaveable(documentId) { mutableStateOf(true) }
    var allowFingerDrawing by rememberSaveable(documentId) { mutableStateOf(false) }
    var showCommentComposer by remember { mutableStateOf(false) }
    var showMarginNoteComposer by remember { mutableStateOf(false) }
    var showQuickTagPicker by remember { mutableStateOf(false) }
    var pendingMatrixSend by remember { mutableStateOf<PendingMatrixSend?>(null) }
    val matrixDetailsForSend by viewModel.matrixDetailsForSend.collectAsState()
    var showMarginPanel by remember { mutableStateOf(false) }
    var showHoverMlKitDisclosure by remember { mutableStateOf(false) }
    val searchState by viewModel.searchState.collectAsState()
    val userPrefs by viewModel.userPreferences.collectAsState()
    val tocState by viewModel.toc.collectAsState()
    val tocLoading by viewModel.tocLoading.collectAsState()
    val bookmarks by viewModel.bookmarks.collectAsState()
    val returnPillTarget by viewModel.returnPillTarget.collectAsState()
    val readAloudState by viewModel.readAloudState.collectAsState()
    val citationPeek by viewModel.citationPeek.collectAsState()
    val showCompletePrompt by viewModel.showCompletePrompt.collectAsState()
    val focusTimerState by viewModel.focusTimerState.collectAsState()
    var showFocusTimer by remember { mutableStateOf(false) }
    var showExtendedMarginDialog by remember { mutableStateOf(false) }
    var showUnifiedExportDialog by remember { mutableStateOf(false) }
    var pendingUnifiedExportOptions by remember { mutableStateOf<UnifiedExportOptions?>(null) }
    var pendingAiReportTarget by remember { mutableStateOf<AiContentReportTarget?>(null) }
    var pendingSaveAsShortcut by remember { mutableStateOf(false) }
    var dexContextMenuPos by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    val extendedMarginPref = userPrefs.extendedMarginFor(documentId)
    val spenAirBridge = remember { SpenAirActionBridge() }
    val isSystemDark = isSystemInDarkTheme()
    val effectiveDarkUi = when (userPrefs.appThemeMode) {
        AppThemeMode.SYSTEM -> isSystemDark
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
    LaunchedEffect(effectiveDarkUi) {
        viewModel.updateEffectiveDarkTheme(effectiveDarkUi)
    }

    var viewportTick by remember { mutableStateOf(0) }
    var isDraggingSelection by remember { mutableStateOf(false) }
    var selectionToolbarSize by remember { mutableStateOf(IntSize.Zero) }
    var showInspector by rememberSaveable(documentId) { mutableStateOf(false) }
    var inspectorPinned by rememberSaveable(documentId) { mutableStateOf(true) }
    var inspectorTab by remember { mutableStateOf(InspectorTab.TOC) }
    var showGoToPage by remember { mutableStateOf(false) }
    var showScrubber by rememberSaveable(documentId) { mutableStateOf(false) }
    var pendingExternalUrl by remember { mutableStateOf<String?>(null) }
    var isImmersive by rememberSaveable(documentId) { mutableStateOf(false) }
    var showRotatedInspect by remember { mutableStateOf(false) }
    var columnSnapMode by remember { mutableStateOf(ColumnSnapMode.NONE) }
    var liveZoomPercent by remember { mutableIntStateOf(100) }
    var currentOffsetFraction by remember { mutableFloatStateOf(0f) }
    var lastHoverY by remember { mutableStateOf<Float?>(null) }
    var isHoverActive by remember { mutableStateOf(false) }
    var suppressHistoryForNextJump by remember { mutableStateOf(false) }

    var readerView by remember { mutableStateOf<PdfReaderView?>(null) }
    var sessionRef by remember { mutableStateOf<AndroidxPdfSession?>(null) }
    var pendingPageJump by remember(documentId) { mutableStateOf<PendingPageJump?>(null) }
    var lastHandledSyncScrollToken by remember(documentId) { mutableStateOf<Long?>(null) }
    var lastHandledSourceTarget by remember(documentId) {
        mutableStateOf<com.lexpira.core.dictionary.repository.VocabularySourceTarget?>(null)
    }
    var lastHandledExternalNavigateToken by remember(documentId) { mutableStateOf<Long?>(null) }
    var hoverPopup by remember { mutableStateOf<HoverWordResult.Candidate?>(null) }
    var showAppearance by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var currentPageNumber by remember { mutableStateOf<Int?>(null) }
    val strings = LocalAppStrings.current
    val snackbarHostState = remember { SnackbarHostState() }
    val uriHandler = LocalUriHandler.current
    val composeView = LocalView.current
    var selectedResearchNote by remember { mutableStateOf<com.lexpira.core.annotation.model.Annotation?>(null) }
    var inspectedMarkIds by remember { mutableStateOf<List<String>>(emptyList()) }
    val latestAnnotations by rememberUpdatedState(textState.annotations)
    val latestSetInspectedMarkIds by rememberUpdatedState<(List<String>) -> Unit> { ids ->
        inspectedMarkIds = ids
    }
    val latestReaderMode by rememberUpdatedState(readerMode)
    val latestAnnotationMode by rememberUpdatedState(annotationState.mode)
    val latestCurrentOffset by rememberUpdatedState(currentOffsetFraction)
    val latestIsImmersive by rememberUpdatedState(isImmersive)
    val latestCitationPeekVisible by rememberUpdatedState(citationPeek !is ReaderViewModel.CitationPeekUi.Hidden)
    val latestSyncScrollEnabled by rememberUpdatedState(syncScrollEnabled)
    val latestOnReportScrollFraction by rememberUpdatedState(onReportScrollFraction)
    val latestPageCount by rememberUpdatedState((state as? ReaderViewModel.UiState.Ready)?.pageCount ?: 0)
    val lifecycleOwner = LocalLifecycleOwner.current

    val unifiedExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        val options = pendingUnifiedExportOptions
        pendingUnifiedExportOptions = null
        if (uri != null && options != null) {
            val exportMarks = textState.annotations
                .filter { it.type.isTextMark }
                .flatMap { annotation ->
                    annotation.anchors.flatMap { anchor ->
                        anchor.pageGeometry.map { page ->
                            TextMarkPdfExportService.TextMark(
                                annotationId = annotation.id.value,
                                pageIndex = page.pageIndex,
                                type = when (annotation.type) {
                                    com.lexpira.core.annotation.model.AnnotationType.TEXT_UNDERLINE ->
                                        TextMarkPdfExportService.TextMarkType.UNDERLINE
                                    com.lexpira.core.annotation.model.AnnotationType.TEXT_STRIKETHROUGH ->
                                        TextMarkPdfExportService.TextMarkType.STRIKETHROUGH
                                    else -> TextMarkPdfExportService.TextMarkType.HIGHLIGHT
                                },
                                colorArgb = annotation.colorArgb,
                                quads = page.quads.map { q ->
                                    TextMarkPdfExportService.MarkQuad(q.left, q.top, q.right, q.bottom)
                                },
                            )
                        }
                    }
                }
            annotationViewModel.exportUnified(uri, options, exportMarks)
        }
    }

    LaunchedEffect(annotationState.message) {
        val msg = annotationState.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        annotationViewModel.clearMessage()
    }

    // Persist reading sessions when app moves to background and open a fresh session on resume.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> viewModel.flushReadingSession(restartAfterFlush = false)
                Lifecycle.Event.ON_START -> viewModel.flushReadingSession(restartAfterFlush = true)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(showCompletePrompt) {
        if (!showCompletePrompt) return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = strings.reader.workspace.markCompletedPrompt,
            actionLabel = strings.reader.workspace.markCompletedAction,
            duration = SnackbarDuration.Long,
            withDismissAction = true,
        )
        if (result == SnackbarResult.ActionPerformed) {
            viewModel.markDocumentCompleted()
        } else {
            viewModel.dismissCompletePrompt()
        }
    }

    LaunchedEffect(focusTimerState.justCompleted) {
        if (focusTimerState.justCompleted) {
            snackbarHostState.showSnackbar(
                message = strings.library.v2.focusTimerDoneBanner,
                duration = SnackbarDuration.Short,
            )
            viewModel.acknowledgeFocusDone()
        }
    }

    val syncScrollHelper = remember { SyncScrollCoordinator() }
    LaunchedEffect(externalSyncScrollFraction, readerView, state) {
        val incoming = externalSyncScrollFraction ?: return@LaunchedEffect
        if (incoming.first == lastHandledSyncScrollToken) return@LaunchedEffect
        val ready = state as? ReaderViewModel.UiState.Ready ?: return@LaunchedEffect
        val view = readerView?.takeIf { it.isBound } ?: return@LaunchedEffect
        lastHandledSyncScrollToken = incoming.first
        val (targetPage, targetOffset) = syncScrollHelper.fromDocumentFraction(incoming.second, ready.pageCount)
        suppressHistoryForNextJump = true
        val heightPts = viewModel.pageHeightPoints(targetPage)
        if (heightPts > 0f && targetOffset > 0.005f) {
            view.scrollToPassage(targetPage, 0f, heightPts * targetOffset)
        } else {
            view.scrollToPage(targetPage)
        }
    }

    // System bars immersive controller (always restored on dispose)
    DisposableEffect(isImmersive, composeView) {
        val window = context.findActivity()?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, composeView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isImmersive) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (isImmersive) {
                context.findActivity()?.window?.let { win ->
                    WindowCompat.getInsetsController(win, composeView)
                        .show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
    }

    // Lock-screen / headset MediaSession bridge for offline Read-Aloud
    val mediaBridge = remember(context) {
        ReadAloudMediaBridge(
            context = context,
            onPlayPause = viewModel::toggleReadAloudPlayPause,
            onNext = viewModel::nextReadAloudSentence,
            onPrevious = viewModel::previousReadAloudSentence,
            onStop = viewModel::stopReadAloud,
        )
    }
    DisposableEffect(mediaBridge) {
        onDispose { mediaBridge.release() }
    }
    LaunchedEffect(readAloudState, state) {
        val title = (state as? ReaderViewModel.UiState.Ready)?.title ?: strings.reader.defaultTitle
        mediaBridge.update(title, readAloudState)
    }

    val paneWidthDp = with(density) {
        val px = if (paneSize.width > 0) paneSize.width else with(density) { screen.screenWidthDp.dp.toPx() }.toInt()
        px.toDp()
    }
    val isCompactTopBar = paneWidthDp < 640.dp
    val isWideInspector = paneWidthDp >= 840.dp

    val currentPageIndex = (currentPageNumber?.minus(1) ?: 0).coerceAtLeast(0)
    LaunchedEffect(currentPageIndex) {
        onCurrentPageChanged?.invoke(currentPageIndex)
    }
    val isCurrentPageBookmarked = remember(bookmarks, currentPageIndex) {
        bookmarks.any { it.pageIndex == currentPageIndex }
    }

    val pageBadges = remember(textState.annotations, annotationState.strokes, bookmarks) {
        val map = HashMap<Int, PageBadges>()
        textState.annotations.forEach { ann ->
            if (ann.deletedAt != null) return@forEach
            val page = ann.anchors.firstOrNull()?.startPageIndex ?: return@forEach
            val prev = map[page] ?: PageBadges()
            map[page] = if (ann.type.isTextMark) {
                prev.copy(hasHighlight = true)
            } else {
                prev.copy(hasNote = true)
            }
        }
        annotationState.strokes.forEach { stroke ->
            val prev = map[stroke.pageIndex] ?: PageBadges()
            map[stroke.pageIndex] = prev.copy(hasInk = true)
        }
        bookmarks.forEach { bm ->
            val prev = map[bm.pageIndex] ?: PageBadges()
            map[bm.pageIndex] = prev.copy(hasBookmark = true)
        }
        map
    }

    fun applySmartCropOrColumnSnap(requestedMode: ColumnSnapMode) {
        val view = readerView ?: return
        val page = currentPageIndex
        scope.launch {
            val analysis = viewModel.analyzePageLayout(page)
            val targetRect = when (requestedMode) {
                ColumnSnapMode.NONE -> null
                ColumnSnapMode.MARGIN_CROP -> analysis.contentBounds
                ColumnSnapMode.LEFT_COLUMN -> analysis.leftColumnBounds ?: analysis.contentBounds
                ColumnSnapMode.RIGHT_COLUMN -> analysis.rightColumnBounds ?: analysis.contentBounds
            }
            if (requestedMode == ColumnSnapMode.NONE) {
                columnSnapMode = ColumnSnapMode.NONE
                view.fitWidth()
                liveZoomPercent = view.displayZoomPercent()
            } else if (targetRect != null) {
                columnSnapMode = requestedMode
                view.focusPageRegion(page, targetRect)
                liveZoomPercent = view.displayZoomPercent()
            } else {
                snackbarHostState.showSnackbar(strings.reader.nav.columnSnapNoContent, duration = SnackbarDuration.Short)
            }
        }
    }

    LaunchedEffect(textState.message) {
        val msg = textState.message ?: return@LaunchedEffect
        val isResearchNote = textState.messageActionIsNotebook
        textAnnotationViewModel.clearMessage()
        val result = snackbarHostState.showSnackbar(
            message = msg,
            actionLabel = if (isResearchNote) strings.reader.notebookSnackbarAction else null,
            duration = SnackbarDuration.Short,
        )
        if (isResearchNote && result == SnackbarResult.ActionPerformed) {
            onOpenResearch()
        }
    }

    LaunchedEffect(state, textState.annotations.size) {
        val ready = state as? ReaderViewModel.UiState.Ready ?: return@LaunchedEffect
        if (textState.annotations.isNotEmpty()) {
            textAnnotationViewModel.verifyAnchors(ready.pageCount) { page ->
                viewModel.pageTextFor(page)
            }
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
            dwellMillis = 220L,
            movementTolerancePx = with(density) { 7.dp.toPx() },
        )
    }
    fun clearHoverState() {
        pipeline.dismissPopup()
        hoverPopup = null
        hoverPreview = null
        hoverSaved = false
        hoverActionCommand = ReaderViewModel.HoverActionCommand.AUTO
        hoverRefreshNonce = 0
        hoverCardBounds = null
        isPointerInHoverCard = false
        sawHoverExitWhilePopupOpen = false
        hoverHoldUntilMs = 0L
        isHoverPickerOpen = false
    }
    fun dispatchAirAction(airAction: SpenAirActionBridge.AirAction) {
        val scrollStepPx = ((readerView?.height ?: paneSize.height).coerceAtLeast(320) * 0.35f).roundToInt()
        when (airAction) {
            SpenAirActionBridge.AirAction.NEXT_PAGE -> {
                if (hoverPopup != null) clearHoverState()
                viewModel.nextPage()
            }
            SpenAirActionBridge.AirAction.PREVIOUS_PAGE -> {
                if (hoverPopup != null) clearHoverState()
                viewModel.previousPage()
            }
            SpenAirActionBridge.AirAction.SCROLL_DOWN -> {
                if (hoverPopup != null) clearHoverState()
                readerView?.smoothScrollVerticallyBy(scrollStepPx, durationMs = 340L)
            }
            SpenAirActionBridge.AirAction.SCROLL_UP -> {
                if (hoverPopup != null) clearHoverState()
                readerView?.smoothScrollVerticallyBy(-scrollStepPx, durationMs = 340L)
            }
            SpenAirActionBridge.AirAction.ZOOM_IN -> readerView?.let {
                it.setZoom((it.zoom * 1.2f).coerceAtMost(it.maxZoom))
                liveZoomPercent = it.displayZoomPercent()
            }
            SpenAirActionBridge.AirAction.ZOOM_OUT -> readerView?.let {
                it.setZoom((it.zoom / 1.2f).coerceAtLeast(it.minZoom))
                liveZoomPercent = it.displayZoomPercent()
            }
        }
    }
    // Optional Samsung S Pen Air Actions lifecycle hook (no-op on unsupported devices).
    DisposableEffect(userPrefs.sPenAirActionsEnabled) {
        spenAirBridge.start(context, enabled = userPrefs.sPenAirActionsEnabled) { airAction ->
            dispatchAirAction(airAction)
        }
        onDispose { spenAirBridge.stop() }
    }
    fun setReaderMode(mode: ReaderMode) {
        viewModel.setReaderMode(mode)
        if (mode == ReaderMode.READ) {
            annotationViewModel.setMode(InkToolStateMachine.InkMode.READ)
            textAnnotationViewModel.clearSelection(); dictionaryViewModel.dismiss()
            showMarginPanel = false; showCommentComposer = false; showMarginNoteComposer = false; showQuickTagPicker = false; clearHoverState()
            inspectedMarkIds = emptyList()
        } else if (showPenDock) {
            annotationViewModel.setMode(InkToolStateMachine.InkMode.WRITE)
        }
    }
    fun selectWorkspaceMode(target: WorkspaceDocumentMode) {
        pdfEditViewModel.setWorkspaceMode(target)
        when (target) {
            WorkspaceDocumentMode.READ -> {
                if (readerMode == ReaderMode.STUDY) setReaderMode(ReaderMode.READ)
                annotationViewModel.setMode(InkToolStateMachine.InkMode.READ)
            }
            WorkspaceDocumentMode.ANNOTATE -> {
                if (readerMode != ReaderMode.STUDY) setReaderMode(ReaderMode.STUDY)
                showPenDock = true
                if (annotationState.mode == InkToolStateMachine.InkMode.READ) {
                    annotationViewModel.setMode(InkToolStateMachine.InkMode.WRITE)
                }
            }
            WorkspaceDocumentMode.EDIT,
            WorkspaceDocumentMode.PAGES,
            -> {
                annotationViewModel.setMode(InkToolStateMachine.InkMode.READ)
                inkOverlay?.cancelActiveWork()
            }
        }
    }
    fun executePageJump(
        view: PdfReaderView,
        session: AndroidxPdfSession?,
        jump: PendingPageJump,
    ) {
        currentPageNumber = jump.pageIndex + 1
        if (jump.passageX != null && jump.passageY != null) {
            view.scrollToPassage(jump.pageIndex, jump.passageX, jump.passageY)
        } else if (jump.offsetFraction > 0.005f) {
            view.scrollToPage(jump.pageIndex)
            scope.launch {
                val h = runCatching { session?.pageSizePoints(jump.pageIndex)?.heightPoints }.getOrNull() ?: 0f
                if (h > 0f && view.isBound) {
                    view.scrollToPassage(jump.pageIndex, 0f, h * jump.offsetFraction)
                }
            }
        } else {
            view.scrollToPage(jump.pageIndex)
        }
    }
    fun dispatchPageJump(jump: PendingPageJump) {
        val ready = state as? ReaderViewModel.UiState.Ready
        val clampedPage = if (ready != null && ready.pageCount > 0) {
            jump.pageIndex.coerceIn(0, ready.pageCount - 1)
        } else {
            jump.pageIndex.coerceAtLeast(0)
        }
        val clampedJump = jump.copy(pageIndex = clampedPage)
        suppressHistoryForNextJump = true
        if (pdfEditState.workspaceMode == WorkspaceDocumentMode.PAGES) {
            pendingPageJump = clampedJump
            selectWorkspaceMode(WorkspaceDocumentMode.READ)
            return
        }
        val view = readerView
        if (view == null || !view.isBound) {
            pendingPageJump = clampedJump
            return
        }
        executePageJump(view, sessionRef, clampedJump)
    }
    fun jumpToPageWithHistory(
        targetPage: Int,
        offsetFraction: Float = 0f,
        reason: NavJumpReason = NavJumpReason.EXPLICIT_JUMP,
    ) {
        val ready = state as? ReaderViewModel.UiState.Ready
        val clampedPage = if (ready != null && ready.pageCount > 0) {
            targetPage.coerceIn(0, ready.pageCount - 1)
        } else {
            targetPage.coerceAtLeast(0)
        }
        val fromPage = currentPageIndex
        if (fromPage != clampedPage) {
            viewModel.recordNavigationJump(fromPage, currentOffsetFraction, clampedPage, reason, explicitJump = true)
        }
        dispatchPageJump(PendingPageJump(pageIndex = clampedPage, offsetFraction = offsetFraction, reason = reason))
    }
    fun navigateToSearchHit(hit: SearchHit) {
        if (currentPageIndex != hit.pageIndex) {
            viewModel.recordNavigationJump(
                fromPage = currentPageIndex,
                fromOffset = currentOffsetFraction,
                toPage = hit.pageIndex,
                reason = NavJumpReason.SEARCH,
                explicitJump = true,
            )
        }
        val firstRect = hit.bounds.firstOrNull()
        dispatchPageJump(
            PendingPageJump(
                pageIndex = hit.pageIndex,
                passageX = firstRect?.left,
                passageY = firstRect?.let { (it.top - 48f).coerceAtLeast(0f) },
                reason = NavJumpReason.SEARCH,
            ),
        )
    }
    fun command(command: ReaderCommand) {
        when (command) {
            ReaderCommand.OPEN_DOCUMENT -> {
                onBack()
            }
            ReaderCommand.SAVE_WORKING -> {
                if (pdfEditState.hasUnsavedChanges && !pdfEditState.isBusy) {
                    pdfEditViewModel.saveWorkingRevision()
                }
            }
            ReaderCommand.SAVE_AS -> {
                if (!pdfEditState.isBusy) {
                    pendingSaveAsShortcut = true
                }
            }
            ReaderCommand.SEARCH -> {
                isImmersive = false
                showSearch = true
            }
            ReaderCommand.GO_TO_PAGE -> {
                isImmersive = false
                showGoToPage = true
            }
            ReaderCommand.TOGGLE_BOOKMARK -> {
                val page = currentPageIndex
                viewModel.toggleBookmarkOnPage(page, currentOffsetFraction) { added ->
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            message = if (added) {
                                strings.reader.nav.bookmarkAddedSnackbar(page + 1)
                            } else {
                                strings.reader.nav.bookmarkRemovedSnackbar(page + 1)
                            },
                            duration = SnackbarDuration.Short,
                        )
                    }
                }
            }
            ReaderCommand.NAVIGATE_BACK -> {
                val target = viewModel.navigateBack(currentPageIndex, currentOffsetFraction)
                if (target != null) {
                    dispatchPageJump(
                        PendingPageJump(
                            pageIndex = target.pageIndex,
                            offsetFraction = target.offsetFraction,
                            reason = NavJumpReason.EXPLICIT_JUMP,
                        ),
                    )
                }
            }
            ReaderCommand.NAVIGATE_FORWARD -> {
                val target = viewModel.navigateForward(currentPageIndex, currentOffsetFraction)
                if (target != null) {
                    dispatchPageJump(
                        PendingPageJump(
                            pageIndex = target.pageIndex,
                            offsetFraction = target.offsetFraction,
                            reason = NavJumpReason.EXPLICIT_JUMP,
                        ),
                    )
                }
            }
            ReaderCommand.NEXT_PAGE -> {
                val step = if (userPrefs.readerLayoutMode == ReaderLayoutMode.TWO_PAGE_SPREAD) 2 else 1
                val ready = state as? ReaderViewModel.UiState.Ready
                if (step > 1 && ready != null) {
                    readerView?.scrollToPage((currentPageIndex + step).coerceAtMost(ready.pageCount - 1))
                } else {
                    viewModel.nextPage()
                }
            }
            ReaderCommand.PREVIOUS_PAGE -> {
                val step = if (userPrefs.readerLayoutMode == ReaderLayoutMode.TWO_PAGE_SPREAD) 2 else 1
                if (step > 1) {
                    readerView?.scrollToPage((currentPageIndex - step).coerceAtLeast(0))
                } else {
                    viewModel.previousPage()
                }
            }
            ReaderCommand.ZOOM_IN -> readerView?.let {
                it.setZoom((it.zoom * 1.2f).coerceAtMost(it.maxZoom))
                liveZoomPercent = it.displayZoomPercent()
            }
            ReaderCommand.ZOOM_OUT -> readerView?.let {
                it.setZoom((it.zoom / 1.2f).coerceAtLeast(it.minZoom))
                liveZoomPercent = it.displayZoomPercent()
            }
            ReaderCommand.FIT_PAGE -> readerView?.let {
                it.fitPage()
                columnSnapMode = ColumnSnapMode.NONE
                liveZoomPercent = it.displayZoomPercent()
            }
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
                isImmersive = false
                showSearch = false; viewModel.clearSearch(); showMarginPanel = false; showMarginNoteComposer = false; showQuickTagPicker = false
                showInspector = false; showScrubber = false
                dictionaryViewModel.dismiss(); viewModel.dismissExplanation(); viewModel.dismissCitationPeek()
                inspectedMarkIds = emptyList()
                textAnnotationViewModel.clearSelection(); clearHoverState()
                annotationViewModel.setMode(InkToolStateMachine.InkMode.READ); inkOverlay?.cancelActiveWork()
            }
        }
    }
    LaunchedEffect(shareState) {
        val ready = shareState as? ReaderViewModel.ShareUi.Ready ?: return@LaunchedEffect
        try { context.startActivity(android.content.Intent.createChooser(pdfShareIntent(ready.uri), strings.reader.sharePdfChooserTitle)); viewModel.consumeShare() }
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
        if (target == lastHandledSourceTarget) return@LaunchedEffect
        val view = readerView?.takeIf { it.isBound } ?: return@LaunchedEffect
        lastHandledSourceTarget = target
        view.post {
            val quad = target.quad
            if (quad != null) view.scrollToPassage(target.page, quad.left, quad.top)
            else view.scrollToPage(target.page)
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
    LaunchedEffect(externalNavigateToPage, readerView, state) {
        val incoming = externalNavigateToPage ?: return@LaunchedEffect
        if (incoming.first == lastHandledExternalNavigateToken) return@LaunchedEffect
        val ready = state as? ReaderViewModel.UiState.Ready ?: return@LaunchedEffect
        lastHandledExternalNavigateToken = incoming.first
        val target = incoming.second.coerceIn(0, (ready.pageCount - 1).coerceAtLeast(0))
        if (hoverPopup != null) clearHoverState() else pipeline.cancelPendingLookup()
        jumpToPageWithHistory(target, 0f, NavJumpReason.INTERNAL_LINK)
    }
    LaunchedEffect(
        userPrefs.hoverButtonScrollMode,
        userPrefs.hoverButtonScrollStepFraction,
        userPrefs.hoverButtonScrollSpeed,
        userPrefs.hoverButtonMiddleZoneBehavior,
        annotationState.mode,
        pdfEditState.workspaceMode,
    ) {
        val hoverScrollEnabled = annotationState.mode == InkToolStateMachine.InkMode.READ &&
            pdfEditState.workspaceMode != WorkspaceDocumentMode.PAGES
        hoverScrollController.mode = userPrefs.hoverButtonScrollMode
        hoverScrollController.enabled = hoverScrollEnabled
        hoverScrollController.stepFraction = userPrefs.hoverButtonScrollStepFraction
        hoverScrollController.speedMultiplier = userPrefs.hoverButtonScrollSpeed
        hoverScrollController.middleZoneBehavior = userPrefs.hoverButtonMiddleZoneBehavior
        if (!hoverScrollEnabled) {
            hoverScrollController.cancel(SystemClock.uptimeMillis())
            hoverScrollHolding = false
            hoverScrollIndicator = HoverButtonScrollController.ScrollDirection.NONE
            pdfEditViewModel.onGestureEvent(DocumentGestureStateMachine.Event.HoverScrollEnded)
        }
    }
    LaunchedEffect(documentId, state) {
        if (state is ReaderViewModel.UiState.Ready) {
            pdfEditViewModel.bindDocument(documentId)
        }
    }
    LaunchedEffect(pdfEditState.statusMessage, pdfEditState.errorMessage) {
        val msg = pdfEditState.errorMessage ?: pdfEditState.statusMessage ?: return@LaunchedEffect
        pdfEditViewModel.clearMessages()
        snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
    }
    LaunchedEffect(hoverScrollHolding) {
        if (!hoverScrollHolding) return@LaunchedEffect
        var lastNanos = 0L
        while (hoverScrollHolding && hoverScrollController.isButtonHeldInHover) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = (frameNanos - lastNanos) / 1_000_000_000f
                    val action = hoverScrollController.onFrame(SystemClock.uptimeMillis(), dt)
                    if (action != null) {
                        if (action.justStarted) {
                            composeView.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                            pdfEditViewModel.onGestureEvent(DocumentGestureStateMachine.Event.HoverScrollStarted)
                        }
                        readerView?.scrollVerticallyBy(action.deltaPx.roundToInt())
                        hoverScrollIndicator = action.direction
                    }
                }
                lastNanos = frameNanos
            }
        }
    }

    val saveEditedCopyLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        if (uri != null) {
            val stdAnns = textState.annotations.mapNotNull { ann ->
                val anchor = ann.anchors.firstOrNull() ?: return@mapNotNull null
                val firstQuad = anchor.pageGeometry.firstOrNull()?.quads?.firstOrNull()
                val rect = firstQuad?.let { PdfPageRectDto(it.left, it.top, it.right, it.bottom) }
                    ?: PdfPageRectDto(36f, 36f, 180f, 56f)
                val stdType = when (ann.type) {
                    com.lexpira.core.annotation.model.AnnotationType.TEXT_HIGHLIGHT -> PdfStandardAnnotationType.HIGHLIGHT
                    com.lexpira.core.annotation.model.AnnotationType.TEXT_UNDERLINE -> PdfStandardAnnotationType.UNDERLINE
                    com.lexpira.core.annotation.model.AnnotationType.TEXT_STRIKETHROUGH -> PdfStandardAnnotationType.STRIKEOUT
                    com.lexpira.core.annotation.model.AnnotationType.TEXT_COMMENT,
                    com.lexpira.core.annotation.model.AnnotationType.PARAGRAPH_COMMENT,
                    com.lexpira.core.annotation.model.AnnotationType.MARGIN_NOTE,
                    -> PdfStandardAnnotationType.TEXT
                    else -> return@mapNotNull null
                }
                PdfStandardAnnotationSpec(
                    lexpiraId = ann.id.value,
                    type = stdType,
                    pageIndex = anchor.startPageIndex.coerceAtLeast(0),
                    rect = rect,
                    quadRects = anchor.pageGeometry.flatMap { pg ->
                        pg.quads.map { q -> PdfPageRectDto(q.left, q.top, q.right, q.bottom) }
                    },
                    colorArgb = ann.colorArgb,
                    opacity = ann.opacity,
                    contents = ann.content.orEmpty().ifBlank { anchor.selectedText },
                    modifiedAtMillis = ann.updatedAt,
                )
            }
            val strokesByPage = annotationState.strokes.groupBy { it.pageIndex }
            pdfEditViewModel.exportSaveAsToSaf(
                destinationUri = uri,
                annotations = stdAnns,
                inkStrokesByPage = strokesByPage,
                inkStrategy = InkExportStrategy.EDITABLE_PDF_INK,
            )
        }
    }
    LaunchedEffect(pendingSaveAsShortcut) {
        if (!pendingSaveAsShortcut) return@LaunchedEffect
        pendingSaveAsShortcut = false
        val baseTitle = (state as? ReaderViewModel.UiState.Ready)?.title
            ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
            ?.take(48)
            ?.ifBlank { "document" } ?: "document"
        saveEditedCopyLauncher.launch("${baseTitle}_edited.pdf")
    }
    val saveSearchablePdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        if (uri != null) pdfEditViewModel.exportSearchablePdfToSaf(uri)
    }
    val saveMergedPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        if (uri != null) pdfEditViewModel.executeMergeToSaf(uri)
    }
    val saveSplitPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        if (uri != null) pdfEditViewModel.executeSplitExtractToSaf(pendingSplitRange, uri)
    }
    val pickImageForEditLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            if (pendingImageInsertTarget == "page") {
                pdfEditViewModel.insertImageAsPageFromUri(uri, pendingPageInsertIndex)
            } else {
                pdfEditViewModel.insertImageObjectFromUri(
                    uri = uri,
                    pageIndex = (currentPageNumber?.minus(1) ?: 0).coerceAtLeast(0),
                    targetRect = com.lexpira.core.document.PageRect(72f, 96f, 320f, 280f),
                )
            }
        }
        pendingImageInsertTarget = null
    }
    val pickImportPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            pdfEditViewModel.importPagesFromPdfUri(uri, "", pendingPageInsertIndex)
        }
    }
    val pickMergePdfsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) pdfEditViewModel.addMergeSourcesFromUris(uris)
    }

    DisposableEffect(Unit) {
        onDispose {
            pipeline.dispose()
            readerView?.let { view ->
                if (view.isBound) {
                    viewModel.retainViewport(view.saveViewportState())
                    view.unbind()
                }
            }
            readerView = null
        }
    }

    LaunchedEffect(pipeline) {
        pipeline.outputs.collect { output ->
            when (output) {
                is HoverWordPipeline.Output.PopupRequested -> {
                    sawHoverExitWhilePopupOpen = false
                    val existing = hoverPopup
                    val sameWord = existing != null &&
                        existing.pageIndex == output.result.pageIndex &&
                        existing.word == output.result.word &&
                        existing.bounds == output.result.bounds
                    if (!sameWord) {
                        hoverPopup = output.result
                        hoverPreview = null
                        hoverSaved = false
                        hoverActionCommand = ReaderViewModel.HoverActionCommand.AUTO
                        hoverRefreshNonce = 0
                        hoverCardBounds = null
                        isPointerInHoverCard = false
                        hoverHoldUntilMs = 0L
                    }
                }
                HoverWordPipeline.Output.PopupDismissed -> {
                    sawHoverExitWhilePopupOpen = true
                }
            }
        }
    }

    LaunchedEffect(hoverPopup, hoverRefreshNonce) {
        val candidate = hoverPopup ?: return@LaunchedEffect
        try {
            viewModel.observeHoverPreview(candidate, hoverActionCommand).collect { preview ->
                hoverPreview = preview
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // Preserve latest fallback preview rather than blanking the card.
        }
    }

    // Pin the pipeline ONLY while the user is actively interacting with the card/picker/download;
    // background AI loading still pauses auto-dismiss so the card doesn't vanish mid-read,
    // without blocking the user from hovering over a different word.
    val isHoverInteracting = isPointerInHoverCard ||
        isHoverPickerOpen ||
        hoverPreview?.mlKitDownloading == true
    val isHoverLoading = hoverPreview == null ||
        hoverPreview?.aiActionState == ReaderViewModel.HoverAiActionState.LOADING

    LaunchedEffect(
        hoverPopup,
        isPointerInHoverCard,
        sawHoverExitWhilePopupOpen,
        hoverHoldUntilMs,
        isHoverInteracting,
        isHoverLoading,
    ) {
        val active = hoverPopup
        if (active == null) {
            pipeline.setPopupPinned(false)
            return@LaunchedEffect
        }
        pipeline.setPopupPinned(isHoverInteracting)
        if (!isHoverInteracting && !isHoverLoading && sawHoverExitWhilePopupOpen) {
            val remainingHold = (hoverHoldUntilMs - SystemClock.uptimeMillis()).coerceAtLeast(0L)
            kotlinx.coroutines.delay(maxOf(1400L, remainingHold))
            if (hoverPopup == active && !isHoverInteracting && !isHoverLoading && SystemClock.uptimeMillis() >= hoverHoldUntilMs) {
                clearHoverState()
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
            val keyCode = event.nativeKeyEvent.keyCode
            val allowRepeat = SpenAirActionBridge.isRepeatableAirGesture(keyCode)
            if (event.type != KeyEventType.KeyDown || (!allowRepeat && event.nativeKeyEvent.repeatCount != 0)) {
                false
            } else {
                val airAction = spenAirBridge.handleKeyEvent(
                    keyCode = keyCode,
                    action = event.nativeKeyEvent.action,
                    eventTimeMs = event.nativeKeyEvent.eventTime,
                    enabled = userPrefs.sPenAirActionsEnabled,
                )
                if (airAction != null) {
                    when (airAction) {
                        SpenAirActionBridge.AirAction.NEXT_PAGE -> command(ReaderCommand.NEXT_PAGE)
                        SpenAirActionBridge.AirAction.PREVIOUS_PAGE -> command(ReaderCommand.PREVIOUS_PAGE)
                        SpenAirActionBridge.AirAction.SCROLL_DOWN,
                        SpenAirActionBridge.AirAction.SCROLL_UP,
                        SpenAirActionBridge.AirAction.ZOOM_IN,
                        SpenAirActionBridge.AirAction.ZOOM_OUT,
                        -> dispatchAirAction(airAction)
                    }
                    true
                } else {
                    ReaderShortcuts.resolve(
                        keyCode,
                        event.isCtrlPressed || event.isMetaPressed,
                        event.isShiftPressed,
                        event.isAltPressed,
                    )?.let { command(it); true } ?: false
                }
            }
        }.onFocusChanged { if (it.hasFocus) onActivatePane() }.focusRequester(focus).focusable(),
        topBar = {
            if (!isImmersive) {
                val current = state
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                    navigationIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.reader.backToLibrary)
                            }
                            if (current is ReaderViewModel.UiState.Ready) {
                                IconButton(onClick = { showInspector = !showInspector }) {
                                    Icon(
                                        Icons.Default.Menu,
                                        contentDescription = strings.reader.nav.inspectorToggleDesc,
                                        tint = if (showInspector) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    },
                    title = {
                        Column {
                            Text(
                                when (current) {
                                    is ReaderViewModel.UiState.Ready -> current.title
                                    else -> strings.reader.defaultTitle
                                },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (current is ReaderViewModel.UiState.Ready) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { showGoToPage = true },
                                ) {
                                    Text(
                                        text = currentPageNumber?.let { strings.common.pageOf(it, current.pageCount) } ?: "—",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        if (!isCompactTopBar) {
                            HoverTranslateChip(
                                enabled = hoverAllowed,
                                onToggle = { next ->
                                    viewModel.setHoverPreviewEnabled(next)
                                    if (!next) clearHoverState()
                                },
                            )
                        }
                        if (!isCompactTopBar) {
                            WorkspaceModeSwitcher(
                                currentMode = pdfEditState.workspaceMode,
                                hasUnsavedChanges = pdfEditState.hasUnsavedChanges,
                                pendingCount = pdfEditState.pendingCount,
                                onSelectMode = ::selectWorkspaceMode,
                                modifier = Modifier.padding(end = 4.dp),
                            )
                        } else {
                            FilterChip(
                                selected = readerMode == ReaderMode.STUDY,
                                onClick = {
                                    val next = if (readerMode == ReaderMode.STUDY) WorkspaceDocumentMode.READ else WorkspaceDocumentMode.ANNOTATE
                                    selectWorkspaceMode(next)
                                },
                                leadingIcon = {
                                    Icon(
                                        if (readerMode == ReaderMode.STUDY) Icons.Default.Edit
                                        else Icons.AutoMirrored.Filled.MenuBook,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                label = { Text(if (readerMode == ReaderMode.STUDY) strings.reader.modeStudy else strings.reader.modeRead) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                                modifier = Modifier.padding(end = 4.dp),
                            )
                        }
                        if (readerMode == ReaderMode.STUDY && !isCompactTopBar) {
                            if (textState.canUndo || textState.canRedo) {
                                IconButton(
                                    onClick = textAnnotationViewModel::undo,
                                    enabled = textState.canUndo,
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Undo,
                                        contentDescription = strings.reader.textUndoDesc,
                                    )
                                }
                                IconButton(
                                    onClick = textAnnotationViewModel::redo,
                                    enabled = textState.canRedo,
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Redo,
                                        contentDescription = strings.reader.textRedoDesc,
                                    )
                                }
                            }
                            IconButton(onClick = {
                                showPenDock = !showPenDock
                                if (showPenDock) {
                                    if (annotationState.mode == InkToolStateMachine.InkMode.READ) {
                                        annotationViewModel.setMode(InkToolStateMachine.InkMode.WRITE)
                                    }
                                    if (pdfEditState.workspaceMode == WorkspaceDocumentMode.READ) {
                                        pdfEditViewModel.setWorkspaceMode(WorkspaceDocumentMode.ANNOTATE)
                                    }
                                } else {
                                    annotationViewModel.setMode(InkToolStateMachine.InkMode.READ)
                                    inkOverlay?.cancelActiveWork()
                                    if (pdfEditState.workspaceMode == WorkspaceDocumentMode.ANNOTATE) {
                                        pdfEditViewModel.setWorkspaceMode(WorkspaceDocumentMode.READ)
                                    }
                                }
                            }) {
                                Icon(
                                    Icons.Default.Edit,
                                    contentDescription = strings.reader.sPenToolbarDesc,
                                    tint = if (showPenDock) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            val noteCount = textState.annotations.count { it.isReaderMarginOrResearchNote() }
                            FilterChip(
                                selected = showMarginPanel,
                                onClick = { showMarginPanel = !showMarginPanel },
                                label = { Text(if (noteCount > 0) strings.reader.notesCount(noteCount) else strings.reader.notesLabel) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                                modifier = Modifier.padding(end = 4.dp),
                            )
                        }
                        if (current is ReaderViewModel.UiState.Ready) {
                            if (focusTimerState.active && !isCompactTopBar) {
                                FocusTimerPill(
                                    state = focusTimerState,
                                    onClick = { showFocusTimer = true },
                                    modifier = Modifier.padding(end = 4.dp),
                                )
                            }
                            if (current.appearance.id != ReadingAppearance.ID_ORIGINAL && !isCompactTopBar) {
                                PeekOriginalHoldButton(
                                    onPeekChange = { peeking -> readerView?.setPeekOriginal(peeking) },
                                )
                            }
                            IconButton(onClick = { command(ReaderCommand.TOGGLE_BOOKMARK) }) {
                                Icon(
                                    imageVector = if (isCurrentPageBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                    contentDescription = strings.reader.nav.bookmarkToggleDesc,
                                    tint = if (isCurrentPageBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (!isCompactTopBar) {
                            IconButton(onClick = { showAppearance = true }) {
                                Icon(Icons.Default.Palette, contentDescription = strings.reader.readingAppearanceDesc)
                            }
                            IconButton(onClick = onOpenVocabulary) {
                                Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = strings.reader.vocabFlashcardsDesc)
                            }
                        }
                        IconButton(onClick = { command(ReaderCommand.SEARCH) }) {
                            Icon(Icons.Default.Search, contentDescription = strings.reader.searchInDocumentDesc)
                        }
                        IconButton(
                            onClick = {
                                val sel = textState.selection?.text
                                if (onOpenAskPdfSidePane != null) {
                                    onOpenAskPdfSidePane(currentPageIndex, sel)
                                } else {
                                    showAskPdfModal = true
                                }
                            },
                        ) {
                            Icon(
                                Icons.Default.AutoAwesome,
                                contentDescription = if (strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH) {
                                    "PDF'e Sor"
                                } else {
                                    "Ask PDF"
                                },
                            )
                        }
                        Box {
                            IconButton(onClick = { showMore = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = strings.reader.readerActionsDesc)
                            }
                            DropdownMenu(
                                expanded = showMore,
                                onDismissRequest = { showMore = false },
                                modifier = Modifier.widthIn(min = 272.dp, max = 312.dp),
                            ) {
                                fun action(block: () -> Unit) {
                                    showMore = false
                                    block()
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    IconButton(
                                        onClick = { command(ReaderCommand.PREVIOUS_PAGE) },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                            contentDescription = strings.reader.previousPageDesc,
                                        )
                                    }
                                    IconButton(
                                        onClick = { command(ReaderCommand.NEXT_PAGE) },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = strings.reader.nextPageDesc,
                                        )
                                    }
                                    Spacer(Modifier.weight(1f))
                                    IconButton(
                                        onClick = { command(ReaderCommand.ZOOM_OUT) },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(Icons.Default.Remove, contentDescription = strings.reader.zoomOutDesc)
                                    }
                                    TextButton(
                                        onClick = {
                                            readerView?.let {
                                                it.fitWidth()
                                                columnSnapMode = ColumnSnapMode.NONE
                                                liveZoomPercent = it.displayZoomPercent()
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        Text("${liveZoomPercent}%", style = MaterialTheme.typography.labelMedium)
                                    }
                                    IconButton(
                                        onClick = { command(ReaderCommand.ZOOM_IN) },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = strings.reader.zoomInDesc)
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    TextButton(
                                        onClick = {
                                            action {
                                                readerView?.let {
                                                    it.fitWidth()
                                                    columnSnapMode = ColumnSnapMode.NONE
                                                    liveZoomPercent = it.displayZoomPercent()
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        Text(strings.reader.nav.fitWidthLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                    }
                                    TextButton(
                                        onClick = { action { command(ReaderCommand.FIT_PAGE) } },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        Text(strings.reader.nav.fitPageLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                    }
                                }
                                DropdownMenuItem(
                                    text = { Text(strings.reader.pdfEdit.modeEdit) },
                                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                    onClick = { action { selectWorkspaceMode(WorkspaceDocumentMode.EDIT) } },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.reader.pdfEdit.pageOrganizerTitle) },
                                    leadingIcon = { Icon(Icons.Default.ViewAgenda, contentDescription = null) },
                                    onClick = { action { selectWorkspaceMode(WorkspaceDocumentMode.PAGES) } },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.reader.pdfEdit.mergeSplitBtn) },
                                    leadingIcon = { Icon(Icons.Default.VerticalSplit, contentDescription = null) },
                                    onClick = { action { showMergeSplitDialog = true } },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.reader.pdfEdit.batchOcrBtn) },
                                    leadingIcon = { Icon(Icons.Default.DocumentScanner, contentDescription = null) },
                                    onClick = { action { showDocumentOcrSheet = true } },
                                )
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                DropdownMenuItem(
                                    text = { Text(strings.reader.nav.inspectorTitle) },
                                    leadingIcon = { Icon(Icons.Default.Menu, contentDescription = null) },
                                    onClick = { action { showInspector = !showInspector } },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.reader.nav.goToPageTitle) },
                                    leadingIcon = { Icon(Icons.Default.LinearScale, contentDescription = null) },
                                    onClick = { action { showGoToPage = true } },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.reader.nav.filmstripToggleLabel) },
                                    leadingIcon = { Icon(Icons.Default.ViewAgenda, contentDescription = null) },
                                    onClick = { action { showScrubber = !showScrubber } },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.reader.nav.readAloudStartLabel) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null) },
                                    onClick = {
                                        action {
                                            if (readAloudState.isActive) {
                                                viewModel.stopReadAloud()
                                            } else {
                                                viewModel.startReadAloud(currentPageIndex)
                                            }
                                        }
                                    },
                                )
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                DropdownMenuItem(
                                    text = { Text(strings.reader.readingAppearanceDesc) },
                                    leadingIcon = { Icon(Icons.Default.Palette, contentDescription = null) },
                                    onClick = { action { showAppearance = true } },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.reader.nav.smartMarginCropLabel) },
                                    leadingIcon = { Icon(Icons.Default.Crop, contentDescription = null) },
                                    onClick = {
                                        action {
                                            val next = when (columnSnapMode) {
                                                ColumnSnapMode.NONE -> ColumnSnapMode.MARGIN_CROP
                                                ColumnSnapMode.MARGIN_CROP -> ColumnSnapMode.LEFT_COLUMN
                                                ColumnSnapMode.LEFT_COLUMN -> ColumnSnapMode.RIGHT_COLUMN
                                                ColumnSnapMode.RIGHT_COLUMN -> ColumnSnapMode.NONE
                                            }
                                            applySmartCropOrColumnSnap(next)
                                        }
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.reader.nav.rotatedInspectLabel) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = null) },
                                    onClick = { action { showRotatedInspect = true } },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.reader.nav.readingRulerLabel) },
                                    leadingIcon = { Icon(Icons.Default.Straighten, contentDescription = null) },
                                    onClick = { action { viewModel.setReadingRulerEnabled(!userPrefs.readingRulerEnabled) } },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.annotate.extendedMarginMenuLabel) },
                                    leadingIcon = { Icon(Icons.Default.ViewAgenda, contentDescription = null) },
                                    onClick = { action { showExtendedMarginDialog = true } },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.reader.nav.immersiveToggleLabel) },
                                    leadingIcon = {
                                        Icon(
                                            if (isImmersive) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = { action { isImmersive = !isImmersive } },
                                )
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                if (isCompactTopBar) {
                                    DropdownMenuItem(
                                        text = { Text(strings.reader.vocabFlashcardsDesc) },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null) },
                                        onClick = { action(onOpenVocabulary) },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(strings.reader.openSecondPdf) },
                                    leadingIcon = { Icon(Icons.Default.VerticalSplit, contentDescription = null) },
                                    onClick = { action(onOpenSplit) },
                                )
                                if (onOpenSameInSidePane != null) {
                                    DropdownMenuItem(
                                        text = { Text(strings.reader.workspace.openSamePaperSidePane) },
                                        leadingIcon = { Icon(Icons.Default.VerticalSplit, contentDescription = null) },
                                        onClick = { action { onOpenSameInSidePane(currentPageIndex) } },
                                    )
                                }
                                if (onOpenResearchSidePane != null) {
                                    DropdownMenuItem(
                                        text = { Text(strings.reader.workspace.openResearchSidePane) },
                                        leadingIcon = { Icon(Icons.Default.LibraryBooks, contentDescription = null) },
                                        onClick = { action(onOpenResearchSidePane) },
                                    )
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH) {
                                                "PDF'e Sor (AI Araştırma Asistanı)"
                                            } else {
                                                "Ask PDF (AI Research Assistant)"
                                            },
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null) },
                                    onClick = {
                                        action {
                                            val sel = textState.selection?.text
                                            if (onOpenAskPdfSidePane != null) {
                                                onOpenAskPdfSidePane(currentPageIndex, sel)
                                            } else {
                                                showAskPdfModal = true
                                            }
                                        }
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.reader.workspace.focusTimerMenuLabel) },
                                    leadingIcon = { Icon(Icons.Default.Timer, contentDescription = null) },
                                    onClick = { action { showFocusTimer = true } },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.reader.recognizeOcr) },
                                    leadingIcon = { Icon(Icons.Default.DocumentScanner, contentDescription = null) },
                                    onClick = {
                                        action {
                                            showOcr = true
                                            viewModel.recognizePage(readerView?.currentPageIndex ?: 0)
                                        }
                                    },
                                )
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                DropdownMenuItem(
                                    text = { Text(strings.reader.researchNotebook) },
                                    leadingIcon = { Icon(Icons.Default.BookmarkBorder, contentDescription = null) },
                                    onClick = { action(onOpenResearch) },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.reader.shareOriginalPdf) },
                                    leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                                    onClick = { action { viewModel.prepareShare(false) } },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.reader.shareAnnotatedPdf) },
                                    leadingIcon = { Icon(Icons.Default.EditNote, contentDescription = null) },
                                    onClick = { action { shareConfirmation = true } },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.annotate.unifiedExportMenuLabel) },
                                    leadingIcon = { Icon(Icons.Default.FileDownload, contentDescription = null) },
                                    onClick = { action { showUnifiedExportDialog = true } },
                                )
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                DropdownMenuItem(
                                    text = { Text(strings.reader.keyboardShortcuts) },
                                    leadingIcon = { Icon(Icons.Default.Keyboard, contentDescription = null) },
                                    onClick = { action { showShortcuts = true } },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.reader.settings) },
                                    leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                    onClick = { action(onOpenSettings) },
                                )
                            }
                        }
                    },
                )
            }
        },
    ) { padding ->
        Row(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (showInspector && isWideInspector && inspectorPinned && state is ReaderViewModel.UiState.Ready) {
                val ready = state as ReaderViewModel.UiState.Ready
                DocumentInspectorDrawer(
                    documentTitle = ready.title,
                    pageCount = ready.pageCount,
                    currentPageIndex = currentPageIndex,
                    selectedTab = inspectorTab,
                    onSelectTab = { inspectorTab = it },
                    toc = tocState,
                    tocLoading = tocLoading,
                    bookmarks = bookmarks,
                    annotations = textState.annotations,
                    pageBadges = pageBadges,
                    thumbnailLoader = viewModel::loadThumbnail,
                    isWideLayout = true,
                    isPinned = true,
                    onTogglePin = { inspectorPinned = false },
                    onJumpToPage = ::jumpToPageWithHistory,
                    onAddBookmarkCurrentPage = { command(ReaderCommand.TOGGLE_BOOKMARK) },
                    onUpdateBookmark = viewModel::updateBookmark,
                    onDeleteBookmark = viewModel::deleteBookmark,
                    onDigestCopied = {
                        scope.launch {
                            snackbarHostState.showSnackbar(strings.reader.nav.digestCopiedSnackbar, duration = SnackbarDuration.Short)
                        }
                    },
                    onClose = { showInspector = false },
                )
            }

            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                PdfSecurityAndRecoveryBanners(
                    security = pdfEditState.securityInspection,
                    signedAcknowledged = pdfEditState.signedWarningAcknowledged,
                    interruptedSessions = pdfEditState.interruptedSessions,
                    onAcknowledgeSigned = pdfEditViewModel::acknowledgeSignedWarning,
                    onRecoverSession = pdfEditViewModel::recoverInterruptedSession,
                    onDiscardInterrupted = pdfEditViewModel::dismissInterruptedSession,
                )
                if (pdfEditState.workspaceMode == WorkspaceDocumentMode.EDIT && state is ReaderViewModel.UiState.Ready) {
                    val readyTitle = (state as ReaderViewModel.UiState.Ready).title
                    PdfEditModeToolbar(
                        uiState = pdfEditState,
                        onAddTextBox = {
                            editingTextBox = PdfTextBoxSpec(
                                objectId = "tb-${UUID.randomUUID()}",
                                pageIndex = currentPageIndex,
                                rect = PdfPageRectDto(72f, 96f, 320f, 176f),
                                text = "",
                            )
                        },
                        onAddImage = {
                            pendingImageInsertTarget = "object"
                            pickImageForEditLauncher.launch(arrayOf("image/*"))
                        },
                        onAddShape = { kind ->
                            pdfEditViewModel.addShapeObject(
                                pageIndex = currentPageIndex,
                                kind = kind,
                                rect = com.lexpira.core.document.PageRect(96f, 120f, 260f, 220f),
                            )
                        },
                        onOpenForms = { showFormInspector = true },
                        onOpenBatchOcr = { showDocumentOcrSheet = true },
                        onImportThirdPartyAnnotations = pdfEditViewModel::importThirdPartyPdfAnnotations,
                        onOpenMergeSplit = { showMergeSplitDialog = true },
                        onShowNativeTextUnavailable = { showNativeTextUnavailable = true },
                        onUndo = pdfEditViewModel::undo,
                        onRedo = pdfEditViewModel::redo,
                        onSaveRevision = pdfEditViewModel::saveWorkingRevision,
                        onSaveAsCopy = { saveEditedCopyLauncher.launch("${readyTitle.ifBlank { "document" }}_edited.pdf") },
                        onDiscard = { showDiscardEditConfirm = true },
                    )
                }
                if (pdfEditState.workspaceMode == WorkspaceDocumentMode.PAGES && state is ReaderViewModel.UiState.Ready) {
                    val readyTitle = (state as ReaderViewModel.UiState.Ready).title
                    PageOrganizerScreen(
                        uiState = pdfEditState,
                        loadThumbnail = viewModel::loadThumbnail,
                        onToggleSelect = pdfEditViewModel::togglePageSelection,
                        onSelectAll = pdfEditViewModel::selectAllPages,
                        onClearSelection = pdfEditViewModel::clearPageSelection,
                        onMovePage = pdfEditViewModel::movePage,
                        onRotateLeft = { pdfEditViewModel.rotateSelectedPages(-90) },
                        onRotateRight = { pdfEditViewModel.rotateSelectedPages(90) },
                        onDuplicatePage = pdfEditViewModel::duplicatePage,
                        onRequestDelete = { pdfEditViewModel.requestDeleteSelectedPages() },
                        onConfirmDelete = pdfEditViewModel::confirmDeletePendingPages,
                        onCancelDelete = pdfEditViewModel::cancelPendingDeletion,
                        onAddBlankPage = pdfEditViewModel::addBlankPage,
                        onAddImagePage = { idx ->
                            pendingPageInsertIndex = idx
                            pendingImageInsertTarget = "page"
                            pickImageForEditLauncher.launch(arrayOf("image/*"))
                        },
                        onImportPdfPages = { idx ->
                            pendingPageInsertIndex = idx
                            pickImportPdfLauncher.launch(arrayOf("application/pdf"))
                        },
                        onOpenMergeSplit = { showMergeSplitDialog = true },
                        onUndo = pdfEditViewModel::undo,
                        onRedo = pdfEditViewModel::redo,
                        onSaveRevision = pdfEditViewModel::saveWorkingRevision,
                        onSaveAsCopy = { saveEditedCopyLauncher.launch("${readyTitle.ifBlank { "document" }}_organized.pdf") },
                        onDiscard = { showDiscardEditConfirm = true },
                        onOpenPageInReader = { pageIdx ->
                            jumpToPageWithHistory(pageIdx)
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                } else {
            Box(modifier = Modifier.weight(1f).fillMaxWidth().onSizeChanged { readerBoxSize = it }) {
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
                        Button(onClick = onBack) { Text(strings.reader.backToLibrary) }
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
                                attachConsentGatedOcrProvider(
                                    isConsentGranted = viewModel::isPdfViewOcrConsentGranted,
                                    recognizeBitmap = viewModel::recognizePdfViewBitmap,
                                )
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
                                var lastViewportPage = -1
                                var lastViewportFraction = Float.NaN
                                var lastViewportZoom = Float.NaN
                                onExternalLinkClicked = { url ->
                                    pendingExternalUrl = url
                                    true
                                }
                                onSecondaryClick = { vx, vy ->
                                    dexContextMenuPos = androidx.compose.ui.geometry.Offset(vx, vy)
                                }
                                onRawTouchDown = { touchEv ->
                                    isHoverActive = false
                                    val cancelled = hoverScrollController.onTouchDown(touchEv.eventTime)
                                    if (cancelled != null) {
                                        hoverScrollHolding = false
                                        hoverScrollIndicator = HoverButtonScrollController.ScrollDirection.NONE
                                        pdfEditViewModel.onGestureEvent(DocumentGestureStateMachine.Event.HoverScrollEnded)
                                    }
                                }
                                onHoverEvent = { event ->
                                    if (event.actionMasked == MotionEvent.ACTION_HOVER_MOVE || event.actionMasked == MotionEvent.ACTION_HOVER_ENTER) {
                                        lastHoverY = event.y
                                        isHoverActive = true
                                    }
                                    val decodedHover = hoverDecoder.decode(event)
                                    if (event.actionMasked == MotionEvent.ACTION_HOVER_EXIT) {
                                        isHoverActive = false
                                        val exitCancel = hoverScrollController.onHoverExit(event.eventTime)
                                        if (exitCancel != null) {
                                            hoverScrollHolding = false
                                            hoverScrollIndicator = HoverButtonScrollController.ScrollDirection.NONE
                                            pdfEditViewModel.onGestureEvent(DocumentGestureStateMachine.Event.HoverScrollEnded)
                                        }
                                    } else {
                                        val primaryBarrel = (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
                                        val scrollAction = hoverScrollController.onHoverEvent(
                                            toolKind = decodedHover.toolKind,
                                            yPx = event.y,
                                            viewportHeightPx = height.toFloat(),
                                            primaryBarrelPressed = primaryBarrel,
                                            eventTimeMs = event.eventTime,
                                            xPx = event.x,
                                        )
                                        hoverScrollHolding = hoverScrollController.isButtonHeldInHover
                                        hoverScrollIndicator = hoverScrollController.activeIndicatorDirection
                                        when (scrollAction) {
                                            is HoverButtonScrollController.Action.StepScroll -> {
                                                if (scrollAction.triggerHaptic) {
                                                    performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                                                }
                                                smoothScrollVerticallyBy(scrollAction.deltaPx.roundToInt())
                                                if (hoverPopup != null) clearHoverState() else pipeline.cancelPendingLookup()
                                            }
                                            is HoverButtonScrollController.Action.DirectPan -> {
                                                scrollVerticallyBy(scrollAction.deltaPx.roundToInt())
                                                if (hoverPopup != null) clearHoverState() else pipeline.cancelPendingLookup()
                                            }
                                            is HoverButtonScrollController.Action.Cancelled -> {
                                                hoverScrollHolding = false
                                                hoverScrollIndicator = HoverButtonScrollController.ScrollDirection.NONE
                                                pdfEditViewModel.onGestureEvent(DocumentGestureStateMachine.Event.HoverScrollEnded)
                                            }
                                            else -> Unit
                                        }
                                    }
                                    val suppressedByHoverScroll = hoverScrollController.isHoverDictionarySuppressed(event.eventTime)
                                    if (suppressedByHoverScroll) {
                                        if (hoverPopup != null) clearHoverState() else pipeline.cancelPendingLookup()
                                    }
                                    val drawingActive = inkOverlay?.isActivelyDrawing() == true
                                    val activePopup = hoverPopup
                                    val corridorPadPx = with(density) { 16.dp.toPx() }
                                    val inCardBounds = activePopup != null &&
                                        hoverCardBounds?.contains(androidx.compose.ui.geometry.Offset(event.x, event.y)) == true
                                    val inHoverCorridor = activePopup != null && isPointInHoverCorridor(
                                        x = event.x,
                                        y = event.y,
                                        anchorX = activePopup.anchorX,
                                        anchorY = activePopup.anchorY,
                                        cardBounds = hoverCardBounds,
                                        corridorPadPx = corridorPadPx,
                                    )
                                    val hoverReady = hoverAllowed &&
                                        !suppressedByHoverScroll &&
                                        !drawingActive &&
                                        pdfEditState.workspaceMode == WorkspaceDocumentMode.READ &&
                                        annotationMode != InkToolStateMachine.InkMode.ERASE &&
                                        annotationMode != InkToolStateMachine.InkMode.LASSO
                                    if (hoverReady) {
                                        val stylusEvent = decodedHover
                                        val isHoverMoveOrEnter = stylusEvent.type == StylusEvent.Type.HOVER_MOVE ||
                                            stylusEvent.type == StylusEvent.Type.HOVER_ENTER
                                        val pointerProtectedForCard = activePopup != null && (
                                            inCardBounds ||
                                                inHoverCorridor ||
                                                isHoverPickerOpen ||
                                                hoverPreview?.mlKitDownloading == true
                                            )
                                        if (isHoverMoveOrEnter && !pointerProtectedForCard) {
                                            // Stylus is hovering on the PDF outside the card and approach corridor:
                                            // clear any stale card-hover/pin flag synchronously (no Compose frame lag).
                                            if (isPointerInHoverCard) {
                                                isPointerInHoverCard = false
                                            }
                                            if (pipeline.isPopupPinned) {
                                                pipeline.setPopupPinned(false)
                                            }
                                        }
                                        val suppressForCard = pointerProtectedForCard && isHoverMoveOrEnter
                                        if (!suppressForCard && (isHoverMoveOrEnter || stylusEvent.type == StylusEvent.Type.HOVER_EXIT)) {
                                            pipeline.onEvent(stylusEvent)
                                        }
                                    }
                                }
                                onViewportChanged = { pageIndex, fraction, zoom ->
                                    val prevPage = lastViewportPage
                                    val prevFraction = if (lastViewportFraction.isFinite()) lastViewportFraction else 0f
                                    val viewportMoved = prevPage != pageIndex ||
                                        !lastViewportFraction.isFinite() ||
                                        kotlin.math.abs(fraction - lastViewportFraction) > 0.002f ||
                                        !lastViewportZoom.isFinite() ||
                                        kotlin.math.abs(zoom - lastViewportZoom) > 0.005f
                                    lastViewportPage = pageIndex
                                    lastViewportFraction = fraction
                                    lastViewportZoom = zoom
                                    currentOffsetFraction = fraction
                                    liveZoomPercent = displayZoomPercent(zoom)
                                    if (prevPage >= 0 && prevPage != pageIndex) {
                                        if (suppressHistoryForNextJump) {
                                            suppressHistoryForNextJump = false
                                        } else if (kotlin.math.abs(pageIndex - prevPage) >= NavigationHistoryStack.NON_ADJACENT_THRESHOLD) {
                                            viewModel.recordNavigationJump(
                                                fromPage = prevPage,
                                                fromOffset = prevFraction,
                                                toPage = pageIndex,
                                                reason = NavJumpReason.NON_ADJACENT_SCROLL,
                                                explicitJump = false,
                                            )
                                        }
                                    }
                                    if (viewportMoved) {
                                        if (hoverPopup != null) {
                                            clearHoverState()
                                        } else {
                                            pipeline.cancelPendingLookup()
                                        }
                                    }
                                    viewModel.onViewportChanged(pageIndex, fraction, zoom)
                                    if (viewportMoved && latestSyncScrollEnabled && latestPageCount > 0) {
                                        val normalized = syncScrollHelper.toDocumentFraction(
                                            pageIndex = pageIndex,
                                            pageOffsetFraction = fraction,
                                            pageCount = latestPageCount,
                                        )
                                        latestOnReportScrollFraction?.invoke(normalized)
                                    }
                                    currentPageNumber = pageIndex + 1
                                    viewportTick = viewportTick + 1
                                    val strokes = annotationViewModel.uiState.value.strokes
                                    val visiblePages = visiblePageIndices()
                                    val pagesNeeded = LinkedHashSet<Int>(strokes.size + visiblePages.size)
                                    for (s in strokes) pagesNeeded.add(s.pageIndex)
                                    pagesNeeded.addAll(visiblePages)
                                    inkOverlay?.pageSizesPoints = pageSizesSnapshot()
                                    if (pagesNeeded.isEmpty()) {
                                        inkOverlay?.updateTransforms(emptyMap())
                                    } else {
                                        val bridge = PdfViewInkBridge(this)
                                        val transforms = pagesNeeded.mapNotNull { p ->
                                            bridge.pageTransform(p)?.let { p to it }
                                        }.toMap()
                                        inkOverlay?.updateTransforms(transforms)
                                    }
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
                                            text = PdfTextCleaner.cleanExtractedText(
                                                raw = selection.text.toString(),
                                                preserveParagraphBreaks = true,
                                            ),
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
                                        if (latestCitationPeekVisible) {
                                            viewModel.dismissCitationPeek()
                                        } else if (latestReaderMode == ReaderMode.READ || latestAnnotationMode == InkToolStateMachine.InkMode.READ) {
                                            isImmersive = !latestIsImmersive
                                        }
                                        false
                                    } else {
                                        val hits = findMarksAtPoint(
                                            annotations = latestAnnotations,
                                            pageIndex = pdfPt.pageNum,
                                            pdfX = pdfPt.x,
                                            pdfY = pdfPt.y,
                                        )
                                        latestSetInspectedMarkIds(hits.map { it.id.value })
                                        if (hits.isNotEmpty()) {
                                            true
                                        } else {
                                            scope.launch {
                                                val savedOffset = latestCurrentOffset
                                                val gotoLink = viewModel.findInternalLinkAt(pdfPt.pageNum, pdfPt.x, pdfPt.y)
                                                if (gotoLink != null) {
                                                    val peeked = viewModel.tryPeekFromGotoLink(
                                                        link = gotoLink,
                                                        sourcePageIndex = pdfPt.pageNum,
                                                        tapX = pdfPt.x,
                                                        tapY = pdfPt.y,
                                                    )
                                                    if (peeked) {
                                                        // If PdfView natively followed the GoTo link, restore the source
                                                        // reading position so the user peeks in place without losing context.
                                                        if (readerView?.currentPageIndex != pdfPt.pageNum) {
                                                            suppressHistoryForNextJump = true
                                                            val h = viewModel.pageHeightPoints(pdfPt.pageNum)
                                                            if (h > 0f && savedOffset > 0.005f) {
                                                                readerView?.scrollToPassage(pdfPt.pageNum, 0f, h * savedOffset)
                                                            } else {
                                                                readerView?.scrollToPage(pdfPt.pageNum)
                                                            }
                                                        }
                                                        return@launch
                                                    }
                                                    viewModel.recordNavigationJump(
                                                        fromPage = pdfPt.pageNum,
                                                        fromOffset = savedOffset,
                                                        toPage = gotoLink.destinationPage,
                                                        reason = NavJumpReason.INTERNAL_LINK,
                                                        explicitJump = true,
                                                    )
                                                    suppressHistoryForNextJump = true
                                                    return@launch
                                                }
                                                val externalLink = viewModel.findExternalLinkAt(pdfPt.pageNum, pdfPt.x, pdfPt.y)
                                                if (externalLink != null) return@launch
                                                val peekedInline = viewModel.tryPeekAtTapPoint(
                                                    pageIndex = pdfPt.pageNum,
                                                    tapX = pdfPt.x,
                                                    tapY = pdfPt.y,
                                                )
                                                if (peekedInline) return@launch
                                                if (latestCitationPeekVisible) {
                                                    viewModel.dismissCitationPeek()
                                                    return@launch
                                                }
                                                if (latestReaderMode == ReaderMode.READ || latestAnnotationMode == InkToolStateMachine.InkMode.READ) {
                                                    isImmersive = !latestIsImmersive
                                                }
                                            }
                                            false
                                        }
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
                            view.setLockHorizontalPan(userPrefs.lockHorizontalPan)
                            view.setExtendedMargin(extendedMarginPref)
                            val session = viewModel.sessionFor(ready)
                            if (session != null && !view.isBoundTo(session)) {
                                sessionRef = session
                                val jump = pendingPageJump
                                pendingPageJump = null
                                val retained = if (jump == null) viewModel.viewportState else null
                                viewModel.clearRetainedViewport()
                                if (retained != null) {
                                    // Restore viewport state before bind() so AndroidX PdfView.onDocumentSet()
                                    // invokes maybeRestoreState() prior to startCollectingData().
                                    view.restoreViewportState(retained)
                                }
                                view.bind(session, session.mutableNavigation())
                                view.setAppearance(ready.appearance)
                                view.setLayoutMode(
                                    userPrefs.readerLayoutMode,
                                    jump?.pageIndex ?: ready.initialPageIndex,
                                )
                                if (jump != null) {
                                    executePageJump(view, session, jump)
                                } else if (retained == null) {
                                    if (ready.initialPageOffsetFraction > 0.001f && ready.initialPageHeightPoints > 0f) {
                                        view.scrollToPassage(
                                            ready.initialPageIndex,
                                            0f,
                                            ready.initialPageHeightPoints * ready.initialPageOffsetFraction,
                                        )
                                    } else {
                                        view.scrollToPage(ready.initialPageIndex)
                                    }
                                    if (ready.initialZoom != 1f) view.setZoom(ready.initialZoom)
                                }
                            } else {
                                view.setAppearance(ready.appearance)
                                view.setLayoutMode(userPrefs.readerLayoutMode, currentPageIndex)
                                val jump = pendingPageJump
                                if (jump != null && view.isBound) {
                                    pendingPageJump = null
                                    executePageJump(view, sessionRef, jump)
                                }
                            }
                        },
                        onRelease = { view ->
                            if (view.isBound) {
                                viewModel.retainViewport(view.saveViewportState())
                                view.unbind()
                            }
                            if (readerView === view) {
                                readerView = null
                            }
                        },
                    )

                    // ---- text-mark layer (Phase 3) -----------------------------
                    // Highlights paint ABOVE the PDF bitmap layer and BELOW ink so
                    // reading-appearance transforms never recolor stored marks and
                    // handwriting still draws over highlights.
                    val mapper = rememberPagePointMapper(readerView)
                    val isDarkAppearance = (state as? ReaderViewModel.UiState.Ready)?.appearance?.isDark == true
                    val textMarks = remember(textState.annotations) {
                        textState.annotations.filter { it.hasVisibleTextMark() }
                    }
                    HighlightCanvas(
                        marks = textMarks,
                        mapper = mapper,
                        darkMode = isDarkAppearance,
                        modifier = Modifier.fillMaxSize(),
                        viewportTick = viewportTick,
                    )

                    SearchMatchOverlay(
                        hits = searchState.hits,
                        activeHitIndex = searchState.activeHitIndex,
                        readerView = readerView,
                        viewportTick = viewportTick,
                        modifier = Modifier.fillMaxSize(),
                    )

                    ReadAloudHighlightOverlay(
                        state = readAloudState,
                        readerView = readerView,
                        viewportTick = viewportTick,
                        modifier = Modifier.fillMaxSize(),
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
                    val latestHoverPopup by rememberUpdatedState(hoverPopup)
                    val latestHasTextSelection by rememberUpdatedState(textState.selection != null || isDraggingSelection)
                    val inkBridge = remember(readerView) { readerView?.let { PdfViewInkBridge(it) } }
                    val hoverForwarder = remember(readerView) {
                        { event: MotionEvent ->
                            readerView?.handleExternalHoverEvent(event)
                            Unit
                        }
                    }
                    val touchStrokeStartedCallback = remember(readerView) {
                        {
                            if (latestHoverPopup != null) {
                                clearHoverState()
                            } else {
                                pipeline.cancelPendingLookup()
                            }
                            if (latestHasTextSelection) {
                                isDraggingSelection = false
                                textAnnotationViewModel.clearSelection()
                                readerView?.clearNativeSelectionVisual()
                            }
                        }
                    }
                    val bridgeTransformsProvider = remember(inkBridge) {
                        { page: Int -> inkBridge?.pageTransform(page) }
                    }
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

                                    override fun onStrokesCommitted(
                                        strokes: List<com.lexpira.core.ink.InkStroke>,
                                        inkRenders: Map<String, androidx.ink.strokes.Stroke>,
                                    ) {
                                        annotationViewModel.onStrokesCommitted(strokes)
                                    }

                                    override fun onStrokesEraseRequested(strokeIds: List<String>) {
                                        annotationViewModel.onStrokesEraseRequested(strokeIds)
                                    }

                                    override fun onPartialEraseCommitted(
                                        removedOriginals: List<com.lexpira.core.ink.InkStroke>,
                                        addedFragments: List<com.lexpira.core.ink.InkStroke>,
                                    ) {
                                        annotationViewModel.onPartialEraseCommitted(removedOriginals, addedFragments)
                                    }

                                    override fun onLassoSelection(
                                        lassoPagePoints: List<com.lexpira.core.ink.InkPagePoint>,
                                        strokeIds: List<String>,
                                    ) {
                                        annotationViewModel.onLassoSelection(lassoPagePoints, strokeIds)
                                    }

                                    override fun onLassoCompleted(
                                        region: com.lexpira.core.ink.LassoRegion?,
                                        strokeIds: List<String>,
                                    ) {
                                        annotationViewModel.onLassoCompleted(region, strokeIds)
                                    }

                                    override fun onLassoCleared() {
                                        annotationViewModel.clearSelection()
                                    }

                                    override fun onSelectionDragged(pageIndex: Int, pageDx: Float, pageDy: Float) {
                                        annotationViewModel.moveSelection(pageDx, pageDy)
                                    }

                                    override fun onSelectionResized(pageIndex: Int, scale: Float) {
                                        annotationViewModel.resizeSelection(scale)
                                    }

                                    override fun onSelectionRotated(pageIndex: Int, angleRadians: Float) {
                                        annotationViewModel.rotateSelection(angleRadians)
                                    }
                                }
                            }
                        },
                        update = { overlay ->
                            annotationMode = annotationState.mode
                            overlay.documentId = annotationViewModel.documentId
                            overlay.documentRevision = 0
                            overlay.brushSpec = annotationState.brushSpec
                            overlay.allowFingerDrawing = allowFingerDrawing
                            overlay.setMode(annotationState.mode)
                            overlay.darkAppearance = isDarkAppearance
                            overlay.holdToSnapEnabled = annotationState.holdToSnapEnabled
                            overlay.straightHighlighterEnabled = annotationState.straightHighlighterEnabled
                            overlay.eraserMode = annotationState.eraserMode
                            overlay.eraserHighlighterOnly = annotationState.eraserHighlighterOnly
                            overlay.setEraserDiameterDp(annotationState.eraserDiameterDp)
                            overlay.sPenButtonAction = userPrefs.sPenButtonAction
                            overlay.extendedMarginConfig = extendedMarginPref
                            readerView?.let { rv ->
                                overlay.pageSizesPoints = rv.pageSizesSnapshot()
                            }
                            val activePageTint = (state as? ReaderViewModel.UiState.Ready)?.appearance?.pageTint
                            overlay.marginPaperColorArgb = activePageTint ?: if (isDarkAppearance) 0xFF181C24.toInt() else 0xFFFAF9F5.toInt()
                            overlay.onStylusToggleLastBrush = annotationViewModel::toggleLastBrush
                            overlay.onStylusQuickTranslate = { vx, vy ->
                                val pt = readerView?.viewToPdf(vx, vy)
                                if (pt != null) {
                                    scope.launch {
                                        val wordHit = viewModel.wordAt(pt.pageNum, pt.x, pt.y)
                                        if (wordHit != null && wordHit.word.isNotBlank()) {
                                            dictionaryViewModel.translateSelection(
                                                selectionDictionaryRequest(
                                                    documentId = documentId,
                                                    pageIndex = wordHit.pageIndex,
                                                    text = wordHit.word,
                                                    pageText = viewModel.pageTextFor(wordHit.pageIndex),
                                                    anchor = null,
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                            overlay.onSecondaryClick = { vx, vy ->
                                dexContextMenuPos = androidx.compose.ui.geometry.Offset(vx, vy)
                            }
                            overlay.onRawTouchDown = { touchEv ->
                                isHoverActive = false
                                val cancelled = hoverScrollController.onTouchDown(touchEv.eventTime)
                                if (cancelled != null) {
                                    hoverScrollHolding = false
                                    hoverScrollIndicator = HoverButtonScrollController.ScrollDirection.NONE
                                    pdfEditViewModel.onGestureEvent(DocumentGestureStateMachine.Event.HoverScrollEnded)
                                }
                            }
                            overlay.setSelectedStrokeIds(annotationState.selection)
                            overlay.setSelectedArea(annotationState.lassoRegion)
                            if (overlay.onHoverMotionEvent !== hoverForwarder) {
                                overlay.onHoverMotionEvent = hoverForwarder
                            }
                            if (overlay.onTouchStrokeStarted !== touchStrokeStartedCallback) {
                                overlay.onTouchStrokeStarted = touchStrokeStartedCallback
                            }
                            inkBridge?.let { bridge ->
                                if (overlay.coordinateBridge !== bridge) {
                                    overlay.coordinateBridge = bridge
                                    overlay.pageTransformsProvider = bridgeTransformsProvider
                                }
                                // Read the live StateFlow value rather than the composition-captured
                                // annotationState so a lagging Compose frame can never roll back strokes
                                // just handed off asynchronously by InkOverlayView.onStrokesFinished.
                                val latestState = annotationViewModel.uiState.value
                                val syncKey = listOf(latestState.revision, latestState.strokes.size, bridge, extendedMarginPref)
                                if (overlay.tag != syncKey) {
                                    overlay.tag = syncKey
                                    val visiblePages = readerView?.visiblePageIndices().orEmpty()
                                    val alreadySynced = !extendedMarginPref.isEnabled &&
                                        overlay.hasSameSubmittedStrokes(latestState.strokes) &&
                                        overlay.hasTransformsForAll(latestState.strokes)
                                    if (!alreadySynced) {
                                        val allPages = LinkedHashSet<Int>(latestState.strokes.size + visiblePages.size)
                                        for (s in latestState.strokes) allPages.add(s.pageIndex)
                                        allPages.addAll(visiblePages)
                                        val transforms = allPages.mapNotNull { page ->
                                            bridge.pageTransform(page)?.let { page to it }
                                        }.toMap()
                                        overlay.submitStrokes(latestState.strokes, transforms)
                                    }
                                }
                            }
                        },
                        onRelease = { overlay ->
                            overlay.cancelActiveWork()
                            if (inkOverlay === overlay) {
                                inkOverlay = null
                            }
                        },
                    )

                    // ---- Phase 7: EDIT mode FreeText & Object handles overlay ----
                    if (pdfEditState.workspaceMode == WorkspaceDocumentMode.EDIT) {
                        PdfObjectEditOverlay(
                            readerView = readerView,
                            viewportTick = viewportTick,
                            textBoxes = pdfEditState.textBoxes,
                            selectedObjectId = pdfEditState.selectedObjectId,
                            onSelectObject = { objId ->
                                if (objId != null) {
                                    pdfEditViewModel.onGestureEvent(DocumentGestureStateMachine.Event.ObjectSelected(objId))
                                } else {
                                    pdfEditViewModel.onGestureEvent(DocumentGestureStateMachine.Event.ObjectCleared)
                                }
                            },
                            onEditTextBox = { tb -> editingTextBox = tb },
                            onMoveOrResizeTextBox = { tb -> pdfEditViewModel.upsertTextBox(tb) },
                            onDuplicateTextBox = pdfEditViewModel::duplicateTextBox,
                            onDeleteTextBox = { tb -> pdfEditViewModel.deleteTextBox(tb.pageIndex, tb.objectId) },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    // ---- Phase 7: S Pen Hover-Button Scroll edge indicator -------
                    HoverButtonScrollEdgeIndicator(
                        direction = hoverScrollIndicator,
                        modifier = Modifier.fillMaxSize(),
                    )

                    // ---- interactive comment markers (Phase 3) -------------------
                    // Above ink; consumes input ONLY on a marker hit (fall-through
                    // otherwise), so pen strokes and scrolling are unaffected.
                    val commentMarkerAnnotations = remember(textState.annotations) {
                        textState.annotations.filter {
                            it.type == com.lexpira.core.annotation.model.AnnotationType.MARGIN_NOTE ||
                                it.type == com.lexpira.core.annotation.model.AnnotationType.PARAGRAPH_COMMENT ||
                                it.type == com.lexpira.core.annotation.model.AnnotationType.RESEARCH_REFERENCE ||
                                it.type == com.lexpira.core.annotation.model.AnnotationType.TEXT_COMMENT
                        }
                    }
                    CommentMarkerLayer(
                        annotations = commentMarkerAnnotations,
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
                        val selectionPeekPattern = remember(selection.text) {
                            CitationPeekResolver.detectPattern(selection.text)
                        }
                        val selectionFirstPage = selection.regions.firstOrNull()?.pageIndex ?: currentPageIndex
                        ContextualAnnotationToolbar(
                            onLocalSummary = {
                                val page = selection.regions.firstOrNull()?.pageIndex ?: 0
                                viewModel.previewSummary(
                                    text = selection.text,
                                    sourceAnchor = selection.anchor,
                                    pageIndex = page,
                                )
                            },
                            onPeekReference = if (selectionPeekPattern != null) {
                                {
                                    viewModel.peekFromSelectedText(selection.text, selectionFirstPage)
                                    textAnnotationViewModel.clearSelection()
                                    readerView?.clearNativeSelectionVisual()
                                }
                            } else {
                                null
                            },
                            onAddToSideNote = if (onAddQuoteToSideNote != null) {
                                {
                                    val cleanQuote = selection.text.replace("\n", " ").trim()
                                    val formatted = "> \"$cleanQuote\"\n> — [${current.title}, p. ${selectionFirstPage + 1}]"
                                    onAddQuoteToSideNote(formatted)
                                    textAnnotationViewModel.clearSelection()
                                    readerView?.clearNativeSelectionVisual()
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            message = strings.reader.workspace.quoteAddedToSideNote,
                                            duration = SnackbarDuration.Short,
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                            onReadAloud = {
                                val page = selection.regions.firstOrNull()?.pageIndex ?: currentPageIndex
                                viewModel.startReadAloud(page, selection.text)
                                textAnnotationViewModel.clearSelection()
                                readerView?.clearNativeSelectionVisual()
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
                            onHighlightCustom = { argb ->
                                textAnnotationViewModel.highlightSelection(
                                    com.lexpira.core.annotation.model.HighlightSemantic.CUSTOM,
                                    colorArgb = argb,
                                )
                            },
                            onAddNote = { showCommentComposer = true },
                            onMarginNote = { showMarginNoteComposer = true },
                            onCopy = {
                                clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(selection.text))
                                textAnnotationViewModel.clearSelection()
                                readerView?.clearNativeSelectionVisual()
                            },
                            onAddTag = { showQuickTagPicker = true },
                            onUnderline = { textAnnotationViewModel.underlineSelection() },
                            onUnderlineWithColor = { argb -> textAnnotationViewModel.underlineSelection(argb) },
                            onStrikethrough = { textAnnotationViewModel.strikeThroughSelection() },
                            onStrikethroughWithColor = { argb -> textAnnotationViewModel.strikeThroughSelection(argb) },
                            onResearchNote = {
                                textAnnotationViewModel.researchNoteSelection(body = selection.text, title = null)
                            },
                            onSendToMatrix = {
                                viewModel.refreshMatricesForSend()
                                pendingMatrixSend = PendingMatrixSend(
                                    initialSnippet = selection.text,
                                    pageIndex = selectionFirstPage,
                                    annotationId = overlappingMarks.firstOrNull()?.id?.value,
                                )
                            },
                            onCreateStudyCard = {
                                val cleanText = selection.text.trim()
                                openQuickCardSheet(
                                    QuickFsrsCardSeed(
                                        promptFront = cleanText,
                                        answerBack = "",
                                        sourceSentence = cleanText,
                                        documentId = documentId,
                                        documentTitle = current.title,
                                        documentAnchorId = selection.anchor?.id?.value,
                                        sourceAnnotationId = overlappingMarks.firstOrNull()?.id?.value,
                                        pageIndex = selectionFirstPage,
                                    ),
                                )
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
                            aiProviderName = activeAiProviderName,
                            onTranslate = {
                                scope.launch {
                                    val page = selection.regions.firstOrNull()?.pageIndex ?: 0
                                    dictionaryViewModel.translateSelection(
                                        selectionDictionaryRequest(
                                            documentId, page, selection.text, viewModel.pageTextFor(page), selection.anchor,
                                        ),
                                    )
                                }
                            },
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
                            onExport = { uri, mode ->
                                annotationViewModel.export(uri, mode, viewModel.activeDocumentPassword())
                            },
                            onSwitchToRead = {
                                annotationViewModel.setMode(InkToolStateMachine.InkMode.READ)
                                inkOverlay?.cancelActiveWork()
                            },
                            allowFingerDrawing = allowFingerDrawing,
                            onAllowFingerDrawingChange = { allowFingerDrawing = it },
                            onOpacityChange = annotationViewModel::setOpacity,
                            onPressureChange = annotationViewModel::setPressureSensitivity,
                            onTiltChange = annotationViewModel::setTiltSensitivity,
                            onSlantChange = annotationViewModel::setSlantDegrees,
                            onPinchChange = annotationViewModel::setPinch,
                            onTipScaleXChange = annotationViewModel::setTipScaleX,
                            onTipScaleYChange = annotationViewModel::setTipScaleY,
                            onHoldToSnapChange = annotationViewModel::setHoldToSnapEnabled,
                            onStraightHighlighterChange = annotationViewModel::setStraightHighlighterEnabled,
                            onEraserModeChange = annotationViewModel::setEraserMode,
                            onEraserHighlighterOnlyChange = annotationViewModel::setEraserHighlighterOnly,
                            onEraserDiameterChange = annotationViewModel::setEraserDiameterDp,
                            onCopySelection = annotationViewModel::copySelection,
                            onCutSelection = annotationViewModel::cutSelection,
                            onPasteClipboard = {
                                annotationViewModel.pasteClipboard(targetPageIndex = currentPageIndex)
                            },
                            onOpenUnifiedExport = { showUnifiedExportDialog = true },
                            onPinFavorite = { annotationViewModel.pinCurrentBrushAsFavorite() },
                            onDeleteFavorite = annotationViewModel::deleteFavoritePreset,
                            onSelectionColorChange = { argb -> annotationViewModel.changeSelectionStyle(colorArgb = argb) },
                            onRecognizeSelectionOcr = {
                                val region = annotationState.lassoRegion
                                if (region != null) {
                                    viewModel.recognizeRegion(
                                        region = region,
                                        pageStrokes = annotationState.strokes,
                                        selectedStrokeIds = annotationState.selection,
                                    )
                                }
                            },
                            darkAppearance = isDarkAppearance,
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
                            state = searchState,
                            onClose = {
                                showSearch = false
                                viewModel.clearSearch()
                            },
                            onSearch = { query ->
                                viewModel.search(query, onHitSelected = ::navigateToSearchHit)
                            },
                            onNext = {
                                viewModel.nextSearchHit(onHitSelected = ::navigateToSearchHit)
                            },
                            onPrevious = {
                                viewModel.previousSearchHit(onHitSelected = ::navigateToSearchHit)
                            },
                            onSelectHit = { index ->
                                viewModel.selectSearchHit(index, onHitSelected = ::navigateToSearchHit)
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                                .widthIn(max = 460.dp),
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
                            onEnableAiAndTranslate = {
                                hoverHoldUntilMs = SystemClock.uptimeMillis() + 5000L
                                hoverActionCommand = ReaderViewModel.HoverActionCommand.ENABLE_AI_AND_TRANSLATE
                                hoverRefreshNonce++
                            },
                            onRetryAi = {
                                hoverHoldUntilMs = SystemClock.uptimeMillis() + 5000L
                                hoverActionCommand = ReaderViewModel.HoverActionCommand.RETRY_AI
                                hoverRefreshNonce++
                            },
                            onOpenAiSettings = {
                                clearHoverState()
                                onOpenAiSettings()
                            },
                            onEnableMlKit = {
                                if (viewModel.isMlKitEnabled()) {
                                    hoverHoldUntilMs = SystemClock.uptimeMillis() + 10000L
                                    hoverActionCommand = ReaderViewModel.HoverActionCommand.ENABLE_AND_DOWNLOAD_MLKIT
                                    hoverRefreshNonce++
                                } else {
                                    isHoverPickerOpen = true
                                    hoverHoldUntilMs = SystemClock.uptimeMillis() + 15000L
                                    showHoverMlKitDisclosure = true
                                }
                            },
                            onSystemTranslate = {
                                hoverHoldUntilMs = SystemClock.uptimeMillis() + 3000L
                                val launched = SystemTranslateLauncher.launch(
                                    context = context,
                                    text = candidate.word,
                                    chooserTitle = strings.reader.hoverSystemTranslateBtn,
                                )
                                if (launched) {
                                    clearHoverState()
                                } else {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(strings.reader.hoverNoSystemTranslateApp)
                                    }
                                }
                            },
                            onChangeTargetLanguage = { code ->
                                hoverHoldUntilMs = SystemClock.uptimeMillis() + 5000L
                                viewModel.setTranslationTargetLanguage(code)
                                hoverActionCommand = ReaderViewModel.HoverActionCommand.AUTO
                                hoverRefreshNonce++
                            },
                            onWebSearchTranslate = {
                                hoverHoldUntilMs = SystemClock.uptimeMillis() + 6000L
                                hoverActionCommand = ReaderViewModel.HoverActionCommand.WEB_SEARCH_TRANSLATE
                                hoverRefreshNonce++
                            },
                            onHoverPickerVisibilityChange = { open ->
                                isHoverPickerOpen = open
                                if (open) {
                                    hoverHoldUntilMs = SystemClock.uptimeMillis() + 8000L
                                }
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
                                        enabled = textState.selection?.anchor != null) { Text(strings.reader.reAnchorToSelected) }
                                }
                            }
                        }
                    }

                    ExplanationCard(
                        state = explanation,
                        providerName = activeAiProviderName,
                        onConfirm = viewModel::confirmExplain,
                        onRetry = viewModel::retryExplain,
                        onOpenAiSettings = onOpenAiSettings,
                        onDismiss = viewModel::dismissExplanation,
                        onOpenResearch = onOpenResearch,
                        currentLanguageCode = aiPrefs.responseLanguage,
                        onChangeLanguage = viewModel::onChangeExplanationLanguage,
                        onSaveAsResearchNote = { result ->
                            val resolvedProvider = result.explanation.providerName
                                .ifBlank { activeAiProviderName }
                            textAnnotationViewModel.saveResearchNote(
                                body = result.explanation.explanationText,
                                title = aiExplanationTitle(result.explanation.word, strings.reader),
                                anchor = result.sourceAnchor,
                                fallbackQuote = result.sourceQuote,
                                fallbackPageIndex = result.sourcePageIndex,
                                isAiGenerated = true,
                                aiProvenance = "$resolvedProvider · ${result.explanation.modelId}",
                                onResult = { ok ->
                                    if (ok) viewModel.markExplanationSavedAsResearchNote()
                                },
                            )
                        },
                        onCreateStudyCard = { result ->
                            openQuickCardSheet(
                                QuickFsrsCardSeed(
                                    promptFront = result.explanation.word.ifBlank { result.sourceQuote.take(180) },
                                    answerBack = result.explanation.explanationText,
                                    sourceSentence = result.sourceQuote.ifBlank { result.explanation.word },
                                    documentId = documentId,
                                    documentTitle = current.title,
                                    documentAnchorId = result.sourceAnchor?.id?.value,
                                    pageIndex = result.sourcePageIndex,
                                ),
                            )
                        },
                        onSocraticRead = { result ->
                            viewModel.dismissExplanation()
                            aiV2ViewModel.openSocraticReading(
                                documentId = documentId,
                                documentTitle = current.title,
                                pageIndex = result.sourcePageIndex,
                                passageText = result.sourceQuote.ifBlank { result.explanation.word },
                            )
                        },
                        onFlagOutput = { result ->
                            pendingAiReportTarget = AiContentReportTarget(
                                surface = "ExplanationCard",
                                providerId = result.explanation.providerName.ifBlank { activeAiProviderName },
                                modelId = result.explanation.modelId,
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
                            onChangeColor = { mark, argb ->
                                textAnnotationViewModel.changeMarkColor(mark, argb)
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
                            onSendToMatrix = { mark ->
                                val markQuote = mark.anchors.firstOrNull()?.selectedText?.takeIf { it.isNotBlank() }
                                    ?: mark.content.orEmpty()
                                val markPage = mark.anchors.firstOrNull()?.startPageIndex ?: currentPageIndex
                                inspectedMarkIds = emptyList()
                                viewModel.refreshMatricesForSend()
                                pendingMatrixSend = PendingMatrixSend(
                                    initialSnippet = markQuote,
                                    pageIndex = markPage,
                                    annotationId = mark.id.value,
                                )
                            },
                            onCreateStudyCard = { mark ->
                                val markQuote = mark.anchors.firstOrNull()?.selectedText?.takeIf { it.isNotBlank() }
                                    ?: mark.content.orEmpty()
                                val markPage = mark.anchors.firstOrNull()?.startPageIndex ?: currentPageIndex
                                inspectedMarkIds = emptyList()
                                openQuickCardSheet(
                                    QuickFsrsCardSeed(
                                        promptFront = markQuote.ifBlank { mark.title.orEmpty() },
                                        answerBack = mark.content.orEmpty(),
                                        sourceSentence = markQuote,
                                        documentId = documentId,
                                        documentTitle = current.title,
                                        documentAnchorId = mark.anchors.firstOrNull()?.id?.value,
                                        sourceAnnotationId = mark.id.value,
                                        pageIndex = markPage,
                                    ),
                                )
                            },
                            onDismiss = { inspectedMarkIds = emptyList() },
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 16.dp, start = 16.dp, end = 16.dp),
                        )
                    }

                    // ---- comment composer + margin note + tag picker + thread (Phase 3) ---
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

                    if (showMarginNoteComposer && textState.selection != null) {
                        MarginNoteComposerSheet(
                            selectedQuote = textState.selection?.text.orEmpty(),
                            onSave = { body ->
                                textAnnotationViewModel.marginNoteSelection(body)
                                showMarginNoteComposer = false
                                showMarginPanel = true
                            },
                            onDismiss = { showMarginNoteComposer = false },
                        )
                    }

                    if (showQuickTagPicker && textState.selection != null) {
                        val currentSelection = textState.selection
                        val overlapping = remember(currentSelection, textState.annotations) {
                            currentSelection?.let { findMarksOverlappingSelection(textState.annotations, it) }.orEmpty()
                        }
                        val targetAnnotationId = overlapping.firstOrNull()?.id?.value
                        val attachedIds = targetAnnotationId?.let { textState.tagsByAnnotationId[it] }.orEmpty()
                        QuickTagPickerSheet(
                            selectedQuote = currentSelection?.text.orEmpty(),
                            tags = textState.tags,
                            attachedTagIds = attachedIds,
                            onToggleTag = { tag, attach ->
                                textAnnotationViewModel.toggleTagOnSelection(tag.id.value, attach)
                            },
                            onCreateAndAttachTag = { name ->
                                textAnnotationViewModel.createTag(name) { created ->
                                    textAnnotationViewModel.toggleTagOnSelection(created.id.value, attach = true)
                                }
                            },
                            onDismiss = { showQuickTagPicker = false },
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
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(16.dp)
                                .widthIn(max = 400.dp),
                        )
                    }

                    // ---- margin notes panel (Phase 3) ---------------------------
                    if (readerMode == ReaderMode.STUDY && showMarginPanel && mapper != null) {
                        val panelMapper = mapper
                        MarginNotesPanel(
                            notes = textState.annotations.filter { it.isReaderMarginOrResearchNote() },
                            viewportTop = 0f,
                            viewportHeight = paneSize.height.toFloat().coerceAtLeast(1f),
                            anchorYFor = { note ->
                                val anchor = note.anchors.firstOrNull()
                                val page = anchor?.pageGeometry?.firstOrNull()?.pageIndex ?: 0
                                val quad = anchor?.pageGeometry?.firstOrNull()?.quads?.firstOrNull()
                                if (quad != null) {
                                    val mapped = panelMapper.toViewport(page, quad.left, quad.top)
                                    if (mapped == androidx.compose.ui.geometry.Offset.Unspecified) Float.NaN else mapped.y
                                } else {
                                    Float.NaN
                                }
                            },
                            onOpenNote = openAnnotationNote,
                            onJumpToSource = { note ->
                                note.anchors.firstOrNull()?.let { anchor ->
                                    readerView?.scrollToPage(anchor.startPageIndex)
                                }
                            },
                            onClose = { showMarginPanel = false },
                            viewportTick = viewportTick,
                            anchorStatuses = textState.anchorStatuses,
                            hasActiveSelection = textState.selection != null,
                            onReanchorNote = { note ->
                                textAnnotationViewModel.reanchorToCurrentSelection(note)
                            },
                            onCreateStudyCard = { note ->
                                val noteQuote = note.anchors.firstOrNull()?.selectedText.orEmpty().trim()
                                val noteBody = note.content.orEmpty().trim()
                                openQuickCardSheet(
                                    QuickFsrsCardSeed(
                                        promptFront = note.title?.takeIf { it.isNotBlank() }
                                            ?: noteQuote.ifBlank { noteBody.take(180) },
                                        answerBack = noteBody.ifBlank { noteQuote },
                                        sourceSentence = noteQuote.ifBlank { noteBody },
                                        documentId = documentId,
                                        documentTitle = current.title,
                                        documentAnchorId = note.anchors.firstOrNull()?.id?.value,
                                        sourceAnnotationId = note.id.value,
                                        pageIndex = note.anchors.firstOrNull()?.startPageIndex ?: currentPageIndex,
                                    ),
                                )
                            },
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(
                                    top = 8.dp,
                                    bottom = if (showPenDock) 88.dp else 8.dp,
                                ),
                        )
                    }

                    // ---- Phase 5: Extended Virtual Margin quick pill -------------
                    if (extendedMarginPref.isEnabled && !showSearch) {
                        ExtendedMarginStatusPill(
                            config = extendedMarginPref,
                            onClick = { showExtendedMarginDialog = true },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp),
                        )
                    }

                    // ---- Phase 5: DeX / Desktop mouse right-click context menu ----
                    dexContextMenuPos?.let { clickPos ->
                        val offsetDp = with(density) { DpOffset(clickPos.x.toDp(), clickPos.y.toDp()) }
                        DropdownMenu(
                            expanded = true,
                            onDismissRequest = { dexContextMenuPos = null },
                            offset = offsetDp,
                        ) {
                            if (annotationState.clipboardCount > 0) {
                                DropdownMenuItem(
                                    text = { Text(strings.annotate.dexContextPasteInk) },
                                    leadingIcon = { Icon(Icons.Default.ContentPaste, contentDescription = null) },
                                    onClick = {
                                        val pt = readerView?.viewToPdf(clickPos.x, clickPos.y)
                                        dexContextMenuPos = null
                                        annotationViewModel.pasteClipboard(
                                            targetPageIndex = pt?.pageNum ?: currentPageIndex,
                                            targetCenter = pt?.let { com.lexpira.core.ink.InkPagePoint(it.x, it.y) },
                                        )
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(strings.annotate.dexContextAddBookmark) },
                                leadingIcon = { Icon(Icons.Default.BookmarkBorder, contentDescription = null) },
                                onClick = {
                                    dexContextMenuPos = null
                                    command(ReaderCommand.TOGGLE_BOOKMARK)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(strings.annotate.dexContextToggleStudy) },
                                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                onClick = {
                                    dexContextMenuPos = null
                                    command(ReaderCommand.STUDY)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(strings.annotate.dexContextExtendedMargin) },
                                leadingIcon = { Icon(Icons.Default.ViewAgenda, contentDescription = null) },
                                onClick = {
                                    dexContextMenuPos = null
                                    showExtendedMarginDialog = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(strings.annotate.dexContextUnifiedExport) },
                                leadingIcon = { Icon(Icons.Default.FileDownload, contentDescription = null) },
                                onClick = {
                                    dexContextMenuPos = null
                                    showUnifiedExportDialog = true
                                },
                            )
                        }
                    }

                    // ---- Phase 2: Reading Ruler Overlay -------------------------
                    ReadingRulerOverlay(
                        enabled = userPrefs.readingRulerEnabled,
                        bandHeightDp = userPrefs.readingRulerHeightDp,
                        dimAlpha = userPrefs.readingRulerDimAlpha,
                        followHover = userPrefs.readingRulerFollowHover,
                        hoverY = lastHoverY,
                        hoverActive = isHoverActive,
                        autoScrollEnabled = userPrefs.readingRulerAutoScroll &&
                            annotationState.mode == InkToolStateMachine.InkMode.READ &&
                            pdfEditState.workspaceMode != WorkspaceDocumentMode.PAGES,
                        autoScrollPref = userPrefs.readingRulerAutoScroll,
                        onHeightChange = viewModel::setReadingRulerHeightDp,
                        onDimAlphaChange = viewModel::setReadingRulerDimAlpha,
                        onFollowHoverChange = viewModel::setReadingRulerFollowHover,
                        onAutoScrollChange = viewModel::setReadingRulerAutoScroll,
                        onEdgeAutoScroll = { deltaPx ->
                            readerView?.smoothScrollVerticallyBy(deltaPx, durationMs = 360L)
                            if (hoverPopup != null) clearHoverState() else pipeline.cancelPendingLookup()
                        },
                        onClose = { viewModel.setReadingRulerEnabled(false) },
                        modifier = Modifier.fillMaxSize(),
                    )

                    // ---- Phase 2: Floating Peek Original button (compact/immersive) ----
                    if (current.appearance.id != ReadingAppearance.ID_ORIGINAL && (isCompactTopBar || isImmersive)) {
                        PeekOriginalHoldButton(
                            onPeekChange = { peeking -> readerView?.setPeekOriginal(peeking) },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp),
                        )
                    }

                    // ---- Phase 3: Citation & Figure Peek Card -------------------
                    if (citationPeek !is ReaderViewModel.CitationPeekUi.Hidden) {
                        val peekBottomPad = when {
                            readAloudState.isActive -> 92.dp
                            showScrubber -> 76.dp
                            readerMode == ReaderMode.STUDY && showPenDock -> 92.dp
                            else -> 16.dp
                        }
                        CitationPeekCard(
                            uiState = citationPeek,
                            onGoToPage = { targetPage, targetY ->
                                viewModel.dismissCitationPeek()
                                if (targetY != null && targetY > 0f) {
                                    if (currentPageIndex != targetPage) {
                                        viewModel.recordNavigationJump(
                                            fromPage = currentPageIndex,
                                            fromOffset = currentOffsetFraction,
                                            toPage = targetPage,
                                            reason = NavJumpReason.INTERNAL_LINK,
                                            explicitJump = true,
                                        )
                                    }
                                    suppressHistoryForNextJump = true
                                    readerView?.scrollToPassage(targetPage, 0f, (targetY - 48f).coerceAtLeast(0f))
                                } else {
                                    jumpToPageWithHistory(targetPage, 0f, NavJumpReason.INTERNAL_LINK)
                                }
                            },
                            onOpenInSidePane = onOpenSameInSidePane?.let { opener ->
                                { targetPage ->
                                    viewModel.dismissCitationPeek()
                                    opener(targetPage)
                                }
                            },
                            onClipToNote = { target ->
                                val quote = target.excerptText.ifBlank { target.label }
                                val peekBitmap = (citationPeek as? ReaderViewModel.CitationPeekUi.Ready)?.croppedBitmap
                                val saveNoteWithBody: (String) -> Unit = { finalBody ->
                                    textAnnotationViewModel.saveResearchNote(
                                        body = finalBody,
                                        title = target.label,
                                        anchor = null,
                                        fallbackQuote = quote.take(240),
                                        fallbackPageIndex = target.targetPageIndex,
                                        isAiGenerated = false,
                                        aiProvenance = null,
                                        onResult = { ok ->
                                            if (ok) {
                                                viewModel.dismissCitationPeek()
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        message = strings.reader.workspace.peekClippedToNoteSnackbar,
                                                        duration = SnackbarDuration.Short,
                                                    )
                                                }
                                            }
                                        },
                                    )
                                }
                                if (peekBitmap != null && !peekBitmap.isRecycled) {
                                    viewModel.saveFigureExcerptFromPeek(target, peekBitmap) { excerpt ->
                                        val body = if (excerpt != null) {
                                            buildString {
                                                appendLine(excerpt.markdownEmbed())
                                                if (target.excerptText.isNotBlank()) {
                                                    appendLine()
                                                    append(target.excerptText)
                                                }
                                            }
                                        } else {
                                            quote
                                        }
                                        saveNoteWithBody(body)
                                    }
                                } else {
                                    saveNoteWithBody(quote)
                                }
                            },
                            onDismiss = viewModel::dismissCitationPeek,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = peekBottomPad),
                        )
                    }

                    // ---- Phase 2: Floating Return-to-Page Pill ------------------
                    returnPillTarget?.let { backEntry ->
                        val bottomPad = when {
                            readAloudState.isActive -> 92.dp
                            showScrubber -> 76.dp
                            readerMode == ReaderMode.STUDY && showPenDock -> 92.dp
                            else -> 16.dp
                        }
                        ReturnNavigationPill(
                            returnToPageIndex = backEntry.pageIndex,
                            onReturn = { command(ReaderCommand.NAVIGATE_BACK) },
                            onDismiss = viewModel::dismissReturnPill,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 16.dp, bottom = bottomPad),
                        )
                    }

                    // ---- Phase 2: Read-Aloud Mini Player ------------------------
                    if (readAloudState.isActive) {
                        val playerBottomPad = if (readerMode == ReaderMode.STUDY && showPenDock) 88.dp else 14.dp
                        ReadAloudMiniPlayer(
                            state = readAloudState,
                            onPlayPause = viewModel::toggleReadAloudPlayPause,
                            onPrevious = viewModel::previousReadAloudSentence,
                            onNext = viewModel::nextReadAloudSentence,
                            onChangeSpeed = viewModel::setReadAloudSpeed,
                            onToggleSkipCitations = viewModel::toggleReadAloudStripCitations,
                            onStop = viewModel::stopReadAloud,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 12.dp, vertical = playerBottomPad),
                        )
                    }

                    // ---- Phase 2: Filmstrip Page Scrubber -----------------------
                    if (showScrubber && !isImmersive && !readAloudState.isActive) {
                        val scrubberBottomPad = if (readerMode == ReaderMode.STUDY && showPenDock) 88.dp else 14.dp
                        FilmstripScrubber(
                            currentPageIndex = currentPageIndex,
                            pageCount = current.pageCount,
                            tocEntries = tocState?.entries.orEmpty(),
                            returnTargetPageIndex = viewModel.navigationHistory.latestBackTarget?.pageIndex,
                            thumbnailLoader = viewModel::loadThumbnail,
                            onScrubCommit = { page ->
                                jumpToPageWithHistory(page, 0f, NavJumpReason.SCRUBBER)
                            },
                            onReturnToPrevious = { command(ReaderCommand.NAVIGATE_BACK) },
                            onClose = { showScrubber = false },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 12.dp, vertical = scrubberBottomPad),
                        )
                    }

                    // ---- Phase 2: Modal / Unpinned Inspector Drawer -------------
                    if (showInspector && (!isWideInspector || !inspectorPinned)) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.28f))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { showInspector = false },
                        ) {
                            DocumentInspectorDrawer(
                                documentTitle = current.title,
                                pageCount = current.pageCount,
                                currentPageIndex = currentPageIndex,
                                selectedTab = inspectorTab,
                                onSelectTab = { inspectorTab = it },
                                toc = tocState,
                                tocLoading = tocLoading,
                                bookmarks = bookmarks,
                                annotations = textState.annotations,
                                pageBadges = pageBadges,
                                thumbnailLoader = viewModel::loadThumbnail,
                                isWideLayout = isWideInspector,
                                isPinned = false,
                                onTogglePin = { inspectorPinned = true },
                                onJumpToPage = ::jumpToPageWithHistory,
                                onAddBookmarkCurrentPage = { command(ReaderCommand.TOGGLE_BOOKMARK) },
                                onUpdateBookmark = viewModel::updateBookmark,
                                onDeleteBookmark = viewModel::deleteBookmark,
                                onDigestCopied = {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(strings.reader.nav.digestCopiedSnackbar, duration = SnackbarDuration.Short)
                                    }
                                },
                                onClose = { showInspector = false },
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {},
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

    // ---- Phase 7: PDF Editing Dialogs & Sheets -------------------------------
    editingTextBox?.let { initialBox ->
        FreeTextEditorDialog(
            initial = initialBox,
            onSave = { updated ->
                editingTextBox = null
                pdfEditViewModel.upsertTextBox(updated)
            },
            onDismiss = { editingTextBox = null },
        )
    }

    if (showFormInspector) {
        AcroFormInspectorSheet(
            inspection = pdfEditState.formInspection,
            flattenOnExport = pdfEditState.flattenFormsOnExport,
            onToggleFlatten = pdfEditViewModel::setFlattenFormsOnExport,
            onApplyUpdates = pdfEditViewModel::applyFormFieldUpdates,
            onDismiss = { showFormInspector = false },
        )
    }

    if (showDocumentOcrSheet && state is ReaderViewModel.UiState.Ready) {
        val ready = state as ReaderViewModel.UiState.Ready
        DocumentOcrSheet(
            currentPageIndex = currentPageIndex,
            pageCount = ready.pageCount,
            progress = batchOcrProgress,
            cachedPages = pdfEditState.cachedOcrPages,
            onRunCurrentPage = {
                pdfEditViewModel.runDocumentOcr(
                    pageIndices = listOf(currentPageIndex),
                    renderPage = { p ->
                        val bmp = viewModel.loadHighResPageBitmap(p) ?: return@runDocumentOcr null
                        val size = runCatching { sessionRef?.pageSizePoints(p) }.getOrNull()
                        Triple(bmp, size?.widthPoints ?: 595f, size?.heightPoints ?: 842f)
                    },
                )
            },
            onRunAllPages = {
                pdfEditViewModel.runDocumentOcr(
                    pageIndices = (0 until ready.pageCount).toList(),
                    renderPage = { p ->
                        val bmp = viewModel.loadHighResPageBitmap(p) ?: return@runDocumentOcr null
                        val size = runCatching { sessionRef?.pageSizePoints(p) }.getOrNull()
                        Triple(bmp, size?.widthPoints ?: 595f, size?.heightPoints ?: 842f)
                    },
                )
            },
            onCancelOcr = pdfEditViewModel::cancelBatchOcr,
            onSaveCorrection = { pageIdx, corrected ->
                pdfEditViewModel.saveOcrCorrection(pageIdx, corrected)
            },
            onExportSearchablePdf = {
                saveSearchablePdfLauncher.launch("${ready.title.ifBlank { "document" }}_searchable.pdf")
            },
            onDismiss = { showDocumentOcrSheet = false },
        )
    }

    if (showMergeSplitDialog && state is ReaderViewModel.UiState.Ready) {
        val ready = state as ReaderViewModel.UiState.Ready
        PdfMergeSplitDialog(
            uiState = pdfEditState,
            currentDocTitle = ready.title,
            onIncludeCurrentDoc = { pdfEditViewModel.includeCurrentDocumentInMerge(ready.title) },
            onPickMergePdfs = { pickMergePdfsLauncher.launch(arrayOf("application/pdf")) },
            onReorderMerge = pdfEditViewModel::reorderMergeSource,
            onRemoveMerge = pdfEditViewModel::removeMergeSource,
            onRunMerge = { saveMergedPdfLauncher.launch("merged_${ready.title.ifBlank { "document" }}.pdf") },
            onPreviewSplit = pdfEditViewModel::previewSplit,
            onRunSplitExtract = { rangeExpr ->
                pendingSplitRange = rangeExpr
                saveSplitPdfLauncher.launch("${ready.title.ifBlank { "document" }}_split.pdf")
            },
            onDismiss = { showMergeSplitDialog = false },
        )
    }

    if (showNativeTextUnavailable) {
        NativePdfTextEditingUnavailableDialog(
            onInsertFreeTextInstead = {
                editingTextBox = PdfTextBoxSpec(
                    objectId = "tb-${UUID.randomUUID()}",
                    pageIndex = currentPageIndex,
                    rect = PdfPageRectDto(72f, 96f, 320f, 176f),
                    text = "",
                )
            },
            onDismiss = { showNativeTextUnavailable = false },
        )
    }

    if (showDiscardEditConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardEditConfirm = false },
            title = { Text(strings.reader.pdfEdit.discardConfirmTitle) },
            text = { Text(strings.reader.pdfEdit.discardConfirmBody) },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardEditConfirm = false
                        pdfEditViewModel.discardSession()
                    },
                ) {
                    Text(strings.reader.pdfEdit.discardChangesBtn)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardEditConfirm = false }) {
                    Text(strings.common.cancel)
                }
            },
        )
    }

    if (showFocusTimer) {
        FocusTimerDialog(
            state = focusTimerState,
            onSelectPreset = viewModel::selectFocusPreset,
            onTogglePlayPause = viewModel::toggleFocusTimer,
            onReset = viewModel::resetFocusTimer,
            onStopAndDismiss = {
                viewModel.dismissFocusTimer()
                showFocusTimer = false
            },
            onCloseDialog = { showFocusTimer = false },
        )
    }

    if (showGoToPage && state is ReaderViewModel.UiState.Ready) {
        val ready = state as ReaderViewModel.UiState.Ready
        GoToPageDialog(
            currentPageNumber = currentPageNumber ?: (currentPageIndex + 1),
            pageCount = ready.pageCount,
            onJumpToPageIndex = { pageIdx ->
                jumpToPageWithHistory(pageIdx, 0f, NavJumpReason.GO_TO_PAGE)
            },
            onDismiss = { showGoToPage = false },
        )
    }

    pendingExternalUrl?.let { url ->
        ExternalLinkConfirmDialog(
            url = url,
            onConfirm = {
                pendingExternalUrl = null
                runCatching { uriHandler.openUri(url) }
            },
            onDismiss = { pendingExternalUrl = null },
        )
    }

    if (showRotatedInspect && state is ReaderViewModel.UiState.Ready) {
        RotatedPageInspectDialog(
            pageIndex = currentPageIndex,
            bitmapLoader = viewModel::loadHighResPageBitmap,
            onDismiss = { showRotatedInspect = false },
        )
    }

    if (showHoverMlKitDisclosure) {
        val uriHandler = LocalUriHandler.current
        AlertDialog(
            onDismissRequest = {
                showHoverMlKitDisclosure = false
                isHoverPickerOpen = false
            },
            title = { Text(strings.vocabulary.googleToolsDialogTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(strings.vocabulary.googleToolsDialogBody, style = MaterialTheme.typography.bodyMedium)
                    TextButton(
                        onClick = {
                            runCatching { uriHandler.openUri("https://developers.google.com/ml-kit/terms#privacy") }
                        },
                    ) {
                        Text(strings.vocabulary.googlePrivacyLink)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showHoverMlKitDisclosure = false
                        isHoverPickerOpen = false
                        hoverHoldUntilMs = SystemClock.uptimeMillis() + 10000L
                        hoverActionCommand = ReaderViewModel.HoverActionCommand.ENABLE_AND_DOWNLOAD_MLKIT
                        hoverRefreshNonce++
                    },
                ) {
                    Text(strings.vocabulary.agreeEnable)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showHoverMlKitDisclosure = false
                        isHoverPickerOpen = false
                    },
                ) {
                    Text(strings.vocabulary.keepDisabled)
                }
            },
        )
    }

    if (showAppearance && state is ReaderViewModel.UiState.Ready) {
        val readyState = state as ReaderViewModel.UiState.Ready
        ModalBottomSheet(onDismissRequest = { showAppearance = false }) {
            AppearancePicker(
                current = readyState.appearance,
                hasOverride = readyState.hasAppearanceOverride,
                onSelect = {
                    viewModel.setAppearance(it)
                    showAppearance = false
                },
                onResetToGlobal = {
                    viewModel.resetAppearanceToGlobal()
                    showAppearance = false
                },
                layoutMode = userPrefs.readerLayoutMode,
                onSelectLayoutMode = viewModel::setReaderLayoutMode,
                lockHorizontalPan = userPrefs.lockHorizontalPan,
                onToggleLockHorizontalPan = viewModel::setLockHorizontalPan,
                readingRulerEnabled = userPrefs.readingRulerEnabled,
                onToggleReadingRuler = viewModel::setReadingRulerEnabled,
                columnSnapMode = columnSnapMode,
                onSelectColumnSnap = { mode ->
                    applySmartCropOrColumnSnap(mode)
                    showAppearance = false
                },
            )
        }
    }
    if (summaryState !is ReaderViewModel.SummaryUi.Hidden) AlertDialog(onDismissRequest = viewModel::dismissSummary,
        title = { Text(strings.reader.summaryDialogTitle) }, text = {
            Column(
                Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (val result = summaryState) {
                    is ReaderViewModel.SummaryUi.Preview -> {
                        val availabilityLabel = when (result.localAvailability) {
                            com.lexpira.core.dictionary.language.LocalSummaryAvailability.AVAILABLE ->
                                if (strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH) {
                                    "Cihaz içi AICore özetleme hazır"
                                } else {
                                    "On-device AICore summarization ready"
                                }
                            com.lexpira.core.dictionary.language.LocalSummaryAvailability.DOWNLOADABLE ->
                                if (strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH) {
                                    "Cihaz içi model indirilebilir (onayınızla indirilir)"
                                } else {
                                    "On-device model downloadable (downloads on confirmation)"
                                }
                            com.lexpira.core.dictionary.language.LocalSummaryAvailability.DOWNLOADING ->
                                if (strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH) {
                                    "Cihaz içi model indiriliyor…"
                                } else {
                                    "On-device model currently downloading…"
                                }
                            com.lexpira.core.dictionary.language.LocalSummaryAvailability.UNAVAILABLE ->
                                if (strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH) {
                                    "Cihaz içi özetleme bu cihazda desteklenmiyor"
                                } else {
                                    "On-device summarization unavailable on this device"
                                }
                            com.lexpira.core.dictionary.language.LocalSummaryAvailability.CONSENT_REQUIRED ->
                                if (strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH) {
                                    "Cihaz içi Google dil araçları onayı gerekiyor"
                                } else {
                                    "On-device Google language tools consent required"
                                }
                            null -> null
                        }
                        if (availabilityLabel != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    availabilityLabel,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                        if (result.localEligible) {
                            Text(
                                strings.reader.summaryLocalNeedsConsent(activeAiProviderName),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                strings.reader.summaryLocalEnglishOnly(
                                    activeAiProviderName,
                                    result.localUnavailableReason ?: strings.reader.summaryUnavailableDefault,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        ) {
                            Text(
                                result.text,
                                modifier = Modifier.padding(10.dp),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    is ReaderViewModel.SummaryUi.Downloading -> {
                        val pct = result.progressFraction?.let { (it * 100f).toInt().coerceIn(0, 100) }
                        val downloadText = if (strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH) {
                            if (pct != null) "Cihaz içi özet modeli indiriliyor… %$pct" else "Cihaz içi özet modeli indiriliyor…"
                        } else {
                            if (pct != null) "Downloading on-device summary model… $pct%" else "Downloading on-device summary model…"
                        }
                        Text(downloadText, style = MaterialTheme.typography.bodyMedium)
                        if (result.progressFraction != null) {
                            LinearProgressIndicator(
                                progress = { result.progressFraction },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                    ReaderViewModel.SummaryUi.Working -> {
                        Text(strings.reader.summaryGenerating(activeAiProviderName), style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    is ReaderViewModel.SummaryUi.Result -> {
                        Text(
                            strings.reader.summaryTitleWithProvenance(result.provenance),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        SelectionContainer {
                            Text(result.text, style = MaterialTheme.typography.bodyMedium, lineHeight = 21.sp)
                        }
                    }
                    is ReaderViewModel.SummaryUi.Error -> {
                        Text(result.message, color = MaterialTheme.colorScheme.error)
                        if (result.canOpenAiSettings) {
                            TextButton(onClick = { viewModel.dismissSummary(); onOpenAiSettings() }) {
                                Text(strings.reader.openAiSettings)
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
                        TextButton(onClick = viewModel::runLocalSummary) { Text(strings.reader.localDeviceBtn) }
                    }
                    Button(onClick = { viewModel.runCloudSummary(current.text) }) {
                        Text(strings.reader.summarizeWithProvider(activeAiProviderName))
                    }
                }
                is ReaderViewModel.SummaryUi.Error -> if (current.originalText != null) {
                    Button(onClick = { viewModel.runCloudSummary(current.originalText) }) {
                        Text(strings.reader.summarizeWithProvider(activeAiProviderName))
                    }
                }
                is ReaderViewModel.SummaryUi.Result -> TextButton(onClick = {
                    textAnnotationViewModel.saveResearchNote(
                        body = current.text,
                        title = strings.reader.aiSummaryNoteTitle,
                        anchor = current.sourceAnchor,
                        fallbackQuote = current.sourceText ?: current.text,
                        fallbackPageIndex = current.sourcePageIndex,
                        isAiGenerated = true,
                        aiProvenance = current.provenance,
                    )
                    viewModel.dismissSummary()
                }) { Text(strings.reader.saveAsAiResearchNote) }
                else -> Unit
            }
        }, dismissButton = { TextButton(onClick = viewModel::dismissSummary) { Text(strings.common.close) } })
    selectedResearchNote?.let { note ->
        val researchPayload = note.payload as? com.lexpira.core.annotation.model.AnnotationPayload.ResearchNote
        val quote = note.anchors.firstOrNull()?.selectedText.orEmpty()
        val isVocabCapture = researchPayload == null
        AlertDialog(
            onDismissRequest = { selectedResearchNote = null },
            title = {
                Text(
                    note.title?.takeIf { it.isNotBlank() }
                        ?: if (isVocabCapture) strings.reader.vocabularyCaptureTitle else strings.reader.researchNoteTitle,
                )
            },
            text = {
                Column(
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (researchPayload?.isAiGenerated == true) {
                        Text(
                            buildString {
                                append(strings.reader.aiGeneratedTag)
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
                    Text(if (isVocabCapture) strings.reader.openVocabulary else strings.reader.openInNotebook)
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedResearchNote = null }) { Text(strings.common.close) }
            },
        )
    }
    if (showShortcuts) AlertDialog(onDismissRequest = { showShortcuts = false }, title = { Text(strings.reader.shortcutsTitle) },
        text = { Text(strings.reader.shortcutsBody) },
        confirmButton = { TextButton(onClick = { showShortcuts = false }) { Text(strings.common.close) } })
    if (showExtendedMarginDialog) {
        ExtendedMarginConfigDialog(
            config = extendedMarginPref,
            onUpdate = viewModel::setDocumentExtendedMargin,
            onDismiss = { showExtendedMarginDialog = false },
        )
    }
    if (showUnifiedExportDialog) {
        val ready = state as? ReaderViewModel.UiState.Ready
        val totalPages = ready?.pageCount ?: 1
        val highlightCount = textState.annotations.count {
            it.type == com.lexpira.core.annotation.model.AnnotationType.TEXT_HIGHLIGHT
        }
        val approxCount = textState.annotations.count {
            it.type == com.lexpira.core.annotation.model.AnnotationType.TEXT_UNDERLINE ||
                it.type == com.lexpira.core.annotation.model.AnnotationType.TEXT_STRIKETHROUGH
        }
        val defaultPageW = readerView?.defaultPageSizePoints()?.first ?: 612f
        val hasOverflowStrokes = ExtendedMarginGeometry.hasOverflowMarginStrokes(
            strokes = annotationState.strokes,
            pageWidthPoints = defaultPageW,
        )
        UnifiedPdfExportDialog(
            pageCount = totalPages,
            currentPageIndex = currentPageIndex,
            inkStrokeCount = annotationState.strokes.size,
            highlightCount = highlightCount,
            approximationCount = approxCount,
            extendedMarginConfig = extendedMarginPref,
            hasMarginOverflowStrokes = hasOverflowStrokes,
            password = viewModel.activeDocumentPassword(),
            onConfirm = { options ->
                showUnifiedExportDialog = false
                pendingUnifiedExportOptions = options
                val safeTitle = (ready?.title ?: "tomevo-export")
                    .replace(Regex("[^A-Za-z0-9._-]+"), "_")
                    .trim('_')
                    .ifBlank { "tomevo-export" }
                unifiedExportLauncher.launch("$safeTitle-annotated.pdf")
            },
            onDismiss = { showUnifiedExportDialog = false },
        )
    }
    if (shareConfirmation) AlertDialog(onDismissRequest = { shareConfirmation = false }, title = { Text(strings.reader.shareAnnotatedTitle) },
        text = { Text(strings.reader.shareAnnotatedBody) },
        confirmButton = { TextButton(onClick = { shareConfirmation = false; viewModel.prepareShare(true) }) { Text(strings.reader.preparePdfBtn) } },
        dismissButton = { TextButton(onClick = { shareConfirmation = false }) { Text(strings.common.cancel) } })
    if (shareState is ReaderViewModel.ShareUi.Working) AlertDialog(onDismissRequest = {}, title = { Text(strings.reader.preparingPdfTitle) },
        text = { LinearProgressIndicator(Modifier.fillMaxWidth()) }, confirmButton = {})
    (shareState as? ReaderViewModel.ShareUi.Error)?.let { error -> AlertDialog(onDismissRequest = viewModel::consumeShare,
        title = { Text(strings.reader.pdfSharingTitle) }, text = { Text(error.message) }, confirmButton = { TextButton(onClick = viewModel::consumeShare) { Text(strings.common.close) } }) }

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
        onToggleDirectFsrs = dictionaryViewModel::setCreateFsrsCardDirectly,
    )
    if (showOcr) com.lexpira.feature.dictionary.OcrPageSheet(ocrState.loading, ocrState.result, ocrState.message,
        onWord = { word -> viewModel.ocrRequest(word)?.let(dictionaryViewModel::lookup); showOcr = false },
        onRetry = { viewModel.recognizePage(readerView?.currentPageIndex ?: 0) },
        onDismiss = { showOcr = false },
        onRepair = if (sourceCaptureId != null && sourceTarget?.needsRepair == true) ({ word ->
            viewModel.ocrRequest(word)?.anchor?.let { viewModel.repairVocabularySource(sourceCaptureId, it) }
            showOcr = false
        }) else null)
    if (regionOcrState !is ReaderViewModel.RegionOcrUi.Hidden) {
        RegionOcrSheet(
            state = regionOcrState,
            onEnableMlKit = viewModel::enableMlKitAndRecognizePendingRegion,
            onRetry = viewModel::retryRegionOcr,
            onDismiss = viewModel::dismissRegionOcr,
            onCopy = { text ->
                regionClipboard.setText(androidx.compose.ui.text.AnnotatedString(text))
            },
            onExplain = { text ->
                val page = (regionOcrState as? ReaderViewModel.RegionOcrUi.Ready)?.region?.pageIndex ?: 0
                val anchor = viewModel.regionOcrAnchor(textOverride = text)
                viewModel.dismissRegionOcr()
                viewModel.onExplainSelection(text, page, sourceAnchor = anchor)
            },
            onSummarize = { text ->
                val page = (regionOcrState as? ReaderViewModel.RegionOcrUi.Ready)?.region?.pageIndex ?: 0
                val anchor = viewModel.regionOcrAnchor(textOverride = text)
                viewModel.dismissRegionOcr()
                viewModel.previewSummary(text, sourceAnchor = anchor, pageIndex = page)
            },
            onSaveNote = { text ->
                val page = (regionOcrState as? ReaderViewModel.RegionOcrUi.Ready)?.region?.pageIndex ?: 0
                val anchor = viewModel.regionOcrAnchor(textOverride = text)
                textAnnotationViewModel.saveResearchNote(
                    body = text,
                    title = strings.reader.regionOcrTitle,
                    anchor = anchor,
                    fallbackQuote = text,
                    fallbackPageIndex = page,
                )
                viewModel.dismissRegionOcr()
            },
            onWordClick = { word ->
                viewModel.regionOcrWordRequest(word)?.let(dictionaryViewModel::lookup)
                viewModel.dismissRegionOcr()
            },
            onTranslate = { text ->
                val page = (regionOcrState as? ReaderViewModel.RegionOcrUi.Ready)?.region?.pageIndex ?: 0
                val anchor = viewModel.regionOcrAnchor(textOverride = text)
                val clean = text.trim()
                viewModel.dismissRegionOcr()
                dictionaryViewModel.translateSelection(
                    com.lexpira.feature.dictionary.DictionaryRequest(
                        documentId = documentId,
                        pageIndex = page,
                        word = clean,
                        sentence = clean,
                        anchor = anchor,
                    ),
                )
            },
            onClipFigureToNote = { ocrText ->
                val region = when (val s = regionOcrState) {
                    is ReaderViewModel.RegionOcrUi.Ready -> s.region
                    is ReaderViewModel.RegionOcrUi.Empty -> s.region
                    else -> null
                }
                if (region != null) {
                    val anchor = viewModel.regionOcrAnchor(textOverride = ocrText.ifBlank { null })
                    viewModel.saveFigureExcerptFromLasso(
                        region = region,
                        ocrText = ocrText.ifBlank { null },
                        caption = null,
                    ) { excerpt ->
                        if (excerpt != null) {
                            val body = buildString {
                                appendLine(excerpt.markdownEmbed())
                                if (ocrText.isNotBlank()) {
                                    appendLine()
                                    append(ocrText)
                                }
                            }
                            textAnnotationViewModel.saveResearchNote(
                                body = body,
                                title = excerpt.caption,
                                anchor = anchor,
                                fallbackQuote = ocrText.ifBlank { excerpt.caption },
                                fallbackPageIndex = region.pageIndex,
                            )
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    message = strings.research.workspace2.figureExcerptSaved,
                                    duration = SnackbarDuration.Short,
                                )
                            }
                        }
                        viewModel.dismissRegionOcr()
                    }
                }
            },
            onCreateStudyCard = { text ->
                val page = (regionOcrState as? ReaderViewModel.RegionOcrUi.Ready)?.region?.pageIndex ?: currentPageIndex
                val anchor = viewModel.regionOcrAnchor(textOverride = text)
                viewModel.dismissRegionOcr()
                openQuickCardSheet(
                    QuickFsrsCardSeed(
                        promptFront = text,
                        answerBack = "",
                        sourceSentence = text,
                        documentId = documentId,
                        documentTitle = (state as? ReaderViewModel.UiState.Ready)?.title,
                        documentAnchorId = anchor?.id?.value,
                        pageIndex = page,
                        extractionMethod = com.lexpira.core.learning.domain.NoteExtractionSource.OCR_TEXT,
                    ),
                )
            },
            onCreateImageOcclusion = if (onOpenImageOcclusion != null) {
                {
                    val region = when (val s = regionOcrState) {
                        is ReaderViewModel.RegionOcrUi.Ready -> s.region
                        is ReaderViewModel.RegionOcrUi.Empty -> s.region
                        else -> null
                    }
                    if (region != null) {
                        viewModel.saveFigureExcerptFromLasso(
                            region = region,
                            ocrText = null,
                            caption = null,
                        ) { excerpt ->
                            viewModel.dismissRegionOcr()
                            if (excerpt != null) {
                                onOpenImageOcclusion(excerpt.id.value)
                            }
                        }
                    }
                }
            } else {
                null
            },
            onAnalyzeWithVision = {
                val region = when (val s = regionOcrState) {
                    is ReaderViewModel.RegionOcrUi.Ready -> s.region
                    is ReaderViewModel.RegionOcrUi.Empty -> s.region
                    else -> null
                }
                if (region != null) {
                    viewModel.dismissRegionOcr()
                    viewModel.renderLassoRegionBitmap(region) { bmp ->
                        if (bmp != null) {
                            aiV2ViewModel.openVisionConsentForBitmap(bmp, region.pageIndex)
                        }
                    }
                }
            },
            onSocraticRead = { text ->
                val page = (regionOcrState as? ReaderViewModel.RegionOcrUi.Ready)?.region?.pageIndex ?: currentPageIndex
                viewModel.dismissRegionOcr()
                aiV2ViewModel.openSocraticReading(
                    documentId = documentId,
                    documentTitle = (state as? ReaderViewModel.UiState.Ready)?.title.orEmpty(),
                    pageIndex = page,
                    passageText = text,
                )
            },
        )
    }
    VisionAcademicHost(
        state = visionState,
        onSelectTask = aiV2ViewModel::updateVisionTask,
        onHintChange = aiV2ViewModel::updateVisionHint,
        onConfirmSend = aiV2ViewModel::confirmAndRunVision,
        onDismiss = aiV2ViewModel::dismissVision,
        onCopy = { text ->
            regionClipboard.setText(androidx.compose.ui.text.AnnotatedString(text))
        },
        onSaveAsResearchNote = { res, pageIdx ->
            textAnnotationViewModel.saveResearchNote(
                body = res.content,
                title = res.task.name.replace('_', ' '),
                anchor = null,
                fallbackQuote = res.latexFormula ?: res.content.take(240),
                fallbackPageIndex = pageIdx,
                isAiGenerated = true,
                aiProvenance = "${res.providerId}/${res.modelId}",
            )
            aiV2ViewModel.dismissVision()
            scope.launch {
                snackbarHostState.showSnackbar(strings.common.savedWithCheck, duration = SnackbarDuration.Short)
            }
        },
        onSendToMatrix = { res, pageIdx ->
            aiV2ViewModel.dismissVision()
            viewModel.refreshMatricesForSend()
            pendingMatrixSend = PendingMatrixSend(
                initialSnippet = res.content,
                pageIndex = pageIdx,
                annotationId = null,
            )
        },
        onCreateFormulaCard = { res, pageIdx ->
            aiV2ViewModel.dismissVision()
            openQuickCardSheet(
                QuickFsrsCardSeed(
                    promptFront = res.latexFormula ?: res.content.take(240),
                    answerBack = res.content,
                    sourceSentence = res.latexFormula ?: res.content.take(240),
                    documentId = documentId,
                    documentTitle = (state as? ReaderViewModel.UiState.Ready)?.title,
                    pageIndex = pageIdx,
                ),
            )
        },
        onFlagOutput = { target -> pendingAiReportTarget = target },
    )
    SocraticReadingSheet(
        state = socraticState,
        onSelectMode = aiV2ViewModel::selectSocraticMode,
        onConfirmSend = aiV2ViewModel::confirmAndRunSocratic,
        onCancelStream = aiV2ViewModel::cancelSocraticStream,
        onSaveAsResearchNote = { title, body, provenance ->
            textAnnotationViewModel.saveResearchNote(
                body = body,
                title = title,
                anchor = null,
                fallbackQuote = socraticState.passageText.take(240),
                fallbackPageIndex = socraticState.pageIndex,
                isAiGenerated = true,
                aiProvenance = provenance,
            )
            aiV2ViewModel.dismissSocratic()
            scope.launch {
                snackbarHostState.showSnackbar(strings.common.savedWithCheck, duration = SnackbarDuration.Short)
            }
        },
        onDismiss = aiV2ViewModel::dismissSocratic,
        onFlagOutput = { target -> pendingAiReportTarget = target },
    )
    pendingAiReportTarget?.let { target ->
        AiContentReportDialog(
            target = target,
            onDismiss = { pendingAiReportTarget = null },
            onCompleted = { msg, _ ->
                pendingAiReportTarget = null
                scope.launch { snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short) }
            },
        )
    }
    if (showAskPdfModal) {
        ModalBottomSheet(onDismissRequest = { showAskPdfModal = false }) {
            AskPdfPanel(
                documentId = documentId,
                currentPageIndex = currentPageIndex,
                initialSelection = textState.selection?.text,
                onNavigateToCitation = { _, pageIdx ->
                    showAskPdfModal = false
                    jumpToPageWithHistory(pageIdx, 0f, NavJumpReason.INTERNAL_LINK)
                },
                onOpenAiSettings = {
                    showAskPdfModal = false
                    onOpenAiSettings()
                },
                onClose = { showAskPdfModal = false },
                modifier = Modifier.heightIn(min = 360.dp, max = 640.dp),
            )
        }
    }
    pendingMatrixSend?.let { pending ->
        SendToMatrixSheet(
            pending = pending,
            matrices = matrixDetailsForSend,
            onCreateDefaultMatrix = viewModel::createDefaultMatrixForSend,
            onConfirm = { matrixId, columnId, formattedSnippet ->
                viewModel.sendSnippetToMatrix(
                    matrixId = matrixId,
                    columnId = columnId,
                    snippet = formattedSnippet,
                    annotationId = pending.annotationId,
                ) { ok ->
                    pendingMatrixSend = null
                    if (ok) {
                        textAnnotationViewModel.clearSelection()
                        readerView?.clearNativeSelectionVisual()
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                message = strings.research.workspace2.sentToMatrixSnackbar,
                                duration = SnackbarDuration.Short,
                            )
                        }
                    }
                }
            },
            onDismiss = { pendingMatrixSend = null },
        )
    }
    quickCardSeed?.let { seed ->
        QuickFsrsCardSheet(
            seed = seed,
            decks = learningDecks,
            aiState = quickCardAi,
            onCreateCard = { req ->
                viewModel.createQuickFsrsCard(req) { msg ->
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            message = msg,
                            duration = SnackbarDuration.Short,
                        )
                    }
                }
                quickCardSeed = null
                textAnnotationViewModel.clearSelection()
                readerView?.clearNativeSelectionVisual()
            },
            onPreviewAiProposals = { sourceText, title ->
                viewModel.previewQuickCardAiProposals(sourceText, title)
            },
            onConfirmAiProposals = { preview ->
                viewModel.confirmQuickCardAiProposals(preview, seed.documentId)
            },
            onDismissAiState = viewModel::dismissQuickCardAi,
            onCreateAiProposals = { proposals, deckId, provenance ->
                viewModel.createQuickCardsFromAiProposals(proposals, deckId, seed, provenance) { msg ->
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            message = msg,
                            duration = SnackbarDuration.Short,
                        )
                    }
                }
                quickCardSeed = null
            },
            onAddToIncrementalReading = { excerpt ->
                viewModel.addExcerptToIncrementalReading(
                    documentId = seed.documentId ?: documentId,
                    documentTitle = seed.documentTitle ?: (state as? ReaderViewModel.UiState.Ready)?.title.orEmpty(),
                    pageIndex = seed.pageIndex,
                    excerptText = excerpt,
                    annotationId = seed.sourceAnnotationId,
                ) { msg ->
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            message = msg,
                            duration = SnackbarDuration.Short,
                        )
                    }
                }
                quickCardSeed = null
            },
            onDismiss = {
                quickCardSeed = null
                viewModel.dismissQuickCardAi()
            },
        )
    }
}

private val hoverDecoder = AndroidStylusInputSource()

@Composable
internal fun PasswordPrompt(
    message: String,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(strings.reader.passwordRequiredTitle) },
        text = {
            Column {
                Text(message)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(strings.reader.documentPasswordLabel) },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (passwordVisible) {
                                    strings.reader.hidePasswordDesc
                                } else {
                                    strings.reader.showPasswordDesc
                                },
                            )
                        }
                    },
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSubmit(password) }, enabled = password.isNotEmpty()) { Text(strings.common.open) }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(strings.common.cancel) }
        },
    )
}

@Composable
internal fun SearchPanel(
    state: ReaderViewModel.SearchUiState,
    onClose: () -> Unit,
    onSearch: (String) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSelectHit: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    var query by remember(state.query) { mutableStateOf(state.query) }
    var listExpanded by remember { mutableStateOf(false) }
    val hasHits = state.hits.isNotEmpty()
    val counterLabel = when {
        state.isSearching -> strings.reader.searchingLabel
        hasHits -> strings.reader.searchActiveCounter(state.activeHitIndex + 1, state.totalHits)
        query.isNotBlank() -> strings.reader.searchActiveCounter(0, 0)
        else -> ""
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        onSearch(it)
                    },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    placeholder = { Text(strings.reader.searchPlaceholder) },
                )
                if (state.isSearching) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(horizontal = 6.dp)
                            .size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else if (counterLabel.isNotEmpty()) {
                    Text(
                        counterLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                IconButton(
                    onClick = onPrevious,
                    enabled = hasHits,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = strings.reader.searchPrevDesc)
                }
                IconButton(
                    onClick = onNext,
                    enabled = hasHits,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = strings.reader.searchNextDesc)
                }
                if (hasHits) {
                    IconButton(
                        onClick = { listExpanded = !listExpanded },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            if (listExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (listExpanded) {
                                strings.reader.searchHideListDesc
                            } else {
                                strings.reader.searchResultsListDesc
                            },
                        )
                    }
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(Icons.Default.Close, contentDescription = strings.reader.closeSearchDesc)
                }
            }

            if (listExpanded && hasHits) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    state.hits.forEachIndexed { index, hit ->
                        val isActive = index == state.activeHitIndex
                        Surface(
                            onClick = { onSelectHit(index) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                ) {
                                    Text(
                                        strings.common.pageNumber(hit.pageIndex + 1),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                                Text(
                                    text = hit.context.ifBlank { state.query },
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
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
    val strings = LocalAppStrings.current
    FilterChip(
        selected = enabled,
        onClick = { onToggle(!enabled) },
        leadingIcon = {
            Icon(
                Icons.Default.Translate,
                contentDescription = if (enabled) strings.reader.hoverEnabledDesc else strings.reader.hoverDisabledDesc,
                modifier = Modifier.size(16.dp),
            )
        },
        label = { Text(if (enabled) strings.reader.hoverOnLabel else strings.reader.hoverOffLabel) },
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
    val bridgeLeft = minOf(anchorX - corridorPadPx, cardBounds.left)
    val bridgeRight = maxOf(anchorX + corridorPadPx, cardBounds.right)
    // Protect only the vertical bridge between the hovered word anchor and the popup card,
    // so moving away to unrelated lines/words immediately resolves the new word.
    val inVerticalGap = if (cardBounds.top >= anchorY) {
        y in (anchorY - corridorPadPx * 0.5f)..cardBounds.top
    } else {
        y in cardBounds.bottom..(anchorY + corridorPadPx * 0.5f)
    }
    return inVerticalGap && x in bridgeLeft..bridgeRight
}

@OptIn(ExperimentalLayoutApi::class)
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
    onEnableAiAndTranslate: () -> Unit = {},
    onRetryAi: () -> Unit = {},
    onOpenAiSettings: () -> Unit = {},
    onEnableMlKit: () -> Unit = {},
    onSystemTranslate: () -> Unit = {},
    onChangeTargetLanguage: (String?) -> Unit = {},
    onWebSearchTranslate: () -> Unit = {},
    onHoverPickerVisibilityChange: (Boolean) -> Unit = {},
) {
    val strings = LocalAppStrings.current
    val cardInteraction = remember { MutableInteractionSource() }
    var showTargetPicker by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    androidx.compose.material3.Surface(
        modifier = modifier
            .widthIn(min = 260.dp, max = 380.dp)
            .pointerInput(candidate.word, candidate.anchorX, candidate.anchorY) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        when (event.type) {
                            PointerEventType.Enter, PointerEventType.Move -> {
                                if (event.changes.any { !it.pressed }) {
                                    onCardHoverChange(true)
                                }
                            }
                            PointerEventType.Exit -> {
                                onCardHoverChange(false)
                            }
                            PointerEventType.Press, PointerEventType.Release -> {
                                // Touch press/release does not emit a matching Exit event; extend the
                                // hold timer without locking hover-over-card state true.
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
            val strings = LocalAppStrings.current
            val displayLemma = preview?.aiTranslation?.lemma?.takeIf { it.isNotBlank() } ?: preview?.lemma
            val displayIpa = preview?.ipa ?: preview?.aiTranslation?.ipa
            val displayPos = preview?.aiTranslation?.partOfSpeech?.takeIf { it.isNotBlank() }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            candidate.word,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        displayLemma?.takeIf { !it.equals(candidate.word, ignoreCase = true) }?.let { lemma ->
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "($lemma)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    val metaLine = listOfNotNull(
                        displayIpa,
                        displayPos?.let { "[${strings.partOfSpeechLabel(it)}]" },
                    ).joinToString(" · ")
                    if (metaLine.isNotEmpty()) {
                        Text(
                            metaLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = strings.reader.dismissDesc)
                }
            }

            if (preview != null) {
                val srcLang = preview.detectedSourceLanguage ?: preview.language
                val pairText = strings.reader.hoverPairBadge(srcLang, preview.targetLanguage)
                val pillLabel = if (preview.detectedSourceLanguage != null) {
                    strings.reader.hoverAutoSourceLabel(pairText)
                } else {
                    pairText
                }
                Spacer(Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    LanguageSelectorPill(
                        label = pillLabel,
                        highlighted = preview.targetLanguagePreference != null,
                        onClick = {
                            onCardInteract()
                            showTargetPicker = true
                            onHoverPickerVisibilityChange(true)
                        },
                    )
                    if (
                        preview.aiActionState != ReaderViewModel.HoverAiActionState.LOADING &&
                        preview.aiActionState != ReaderViewModel.HoverAiActionState.NEEDS_PROVIDER
                    ) {
                        Surface(
                            onClick = {
                                onCardInteract()
                                onWebSearchTranslate()
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.TravelExplore,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Text(
                                    text = strings.reader.hoverWebLookupBtn,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                }
            }

            if (preview == null) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                candidate.sentence?.takeIf { it.isNotBlank() }?.let { sentence ->
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    Text(
                        sentence,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    // Tier 1: AI contextual translation
                    when (preview.aiActionState) {
                        ReaderViewModel.HoverAiActionState.LOADING -> {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    Text(
                                        strings.reader.hoverAiTranslating(
                                            preview.aiProviderDisplayName ?: strings.common.navAi,
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                        ReaderViewModel.HoverAiActionState.READY -> {
                            preview.aiTranslation?.let { ai ->
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            strings.reader.hoverAiBadge(ai.providerName, ai.fromCache),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            ai.wordMeaning,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        if (ai.alternativeMeanings.isNotEmpty()) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                strings.reader.hoverOtherMeaningsLabel(
                                                    ai.alternativeMeanings.joinToString(", "),
                                                ),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        if (ai.synonyms.isNotEmpty()) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                "≈ ${ai.synonyms.joinToString(", ")}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (preview.webSources.isNotEmpty()) {
                                            Spacer(Modifier.height(6.dp))
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                preview.webSources.forEach { src ->
                                                    AssistChip(
                                                        onClick = {
                                                            onCardInteract()
                                                            runCatching { uriHandler.openUri(src.url) }
                                                        },
                                                        leadingIcon = {
                                                            Icon(
                                                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                                                contentDescription = null,
                                                                modifier = Modifier.size(12.dp),
                                                            )
                                                        },
                                                        label = {
                                                            Text(
                                                                text = strings.reader.hoverWebGroundedBadge(src.provider),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        ReaderViewModel.HoverAiActionState.NEEDS_OPT_IN -> {
                            val providerLabel = preview.aiProviderDisplayName ?: strings.common.navAi
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Text(
                                        strings.reader.hoverAiEnableHint(providerLabel),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    androidx.compose.material3.FilledTonalButton(
                                        onClick = {
                                            onCardInteract()
                                            onEnableAiAndTranslate()
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            strings.reader.hoverAiEnableAutoBtn(providerLabel),
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                }
                            }
                        }
                        ReaderViewModel.HoverAiActionState.FAILED -> {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                                    Text(
                                        preview.aiStatusMessage ?: strings.reader.hoverAiFallbackNote,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(
                                            onClick = {
                                                onCardInteract()
                                                onRetryAi()
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        ) {
                                            Text(strings.reader.hoverAiRetryBtn, style = MaterialTheme.typography.labelSmall)
                                        }
                                        TextButton(
                                            onClick = {
                                                onCardInteract()
                                                onOpenAiSettings()
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        ) {
                                            Text(strings.reader.openAiSettings, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                        ReaderViewModel.HoverAiActionState.NEEDS_PROVIDER,
                        ReaderViewModel.HoverAiActionState.IDLE -> Unit
                    }

                    // Tier 2: Offline Dictionary senses (primary when AI has no result, secondary backup when AI succeeded)
                    if (preview.senses.isNotEmpty()) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        if (preview.aiTranslation != null) {
                            Text(
                                strings.reader.hoverTierOfflineDict,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val maxSenses = if (preview.aiTranslation != null) 2 else 3
                        preview.senses.take(maxSenses).forEachIndexed { idx, sense ->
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
                                            "[${strings.partOfSpeechLabel(pos)}]",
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
                                            strings.reader.contextBadge,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                                sense.turkishGloss?.let { tr ->
                                    Text(
                                        tr,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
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
                    } else if (preview.aiTranslation == null) {
                        // Tier 3: On-device ML Kit / inline model install / connect AI fallback
                        val mlKitWord = preview.translatedWord?.takeIf { it.isNotBlank() }
                        if (mlKitWord != null) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                            Text(
                                strings.reader.hoverTierMlKit,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                strings.reader.langPrefix(preview.targetLanguage, mlKitWord),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        } else {
                            Spacer(Modifier.height(6.dp))
                            if (preview.mlKitDownloading) {
                                val targetLabel = SupportedLanguages.displayName(preview.targetLanguage, strings.language)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    Text(
                                        strings.reader.hoverMlKitDownloadingLang(targetLabel),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            } else {
                                Text(
                                    preview.mlKitStatusMessage ?: strings.reader.notFoundHint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (
                                    preview.mlKitNeedsModelDownload ||
                                    preview.aiActionState == ReaderViewModel.HoverAiActionState.NEEDS_PROVIDER
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier
                                            .padding(top = 6.dp)
                                            .horizontalScroll(rememberScrollState()),
                                    ) {
                                        if (preview.mlKitNeedsModelDownload) {
                                            val targetLabel = SupportedLanguages.displayName(preview.targetLanguage, strings.language)
                                            val installLabel = if (preview.targetLanguage in setOf("en", "tr")) {
                                                strings.reader.hoverMlKitInstallBtn
                                            } else {
                                                strings.reader.hoverMlKitInstallLangBtn(targetLabel)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    onCardInteract()
                                                    onEnableMlKit()
                                                },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            ) {
                                                Text(
                                                    installLabel,
                                                    style = MaterialTheme.typography.labelMedium,
                                                )
                                            }
                                        }
                                        if (preview.aiActionState == ReaderViewModel.HoverAiActionState.NEEDS_PROVIDER) {
                                            OutlinedButton(
                                                onClick = {
                                                    onCardInteract()
                                                    onOpenAiSettings()
                                                },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            ) {
                                                Text(
                                                    strings.reader.hoverAiConnectBtn,
                                                    style = MaterialTheme.typography.labelMedium,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Context sentence + translation (always available below word meaning)
                    val displaySentence = preview.contextSentence ?: candidate.sentence?.takeIf { it.isNotBlank() }
                    if (displaySentence != null || !preview.translatedSentence.isNullOrBlank()) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        displaySentence?.let { sentence ->
                            Text(
                                sentence,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        preview.translatedSentence?.let { trSentence ->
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
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                val hasMeaning = preview != null && (
                    preview.aiTranslation != null ||
                        preview.senses.isNotEmpty() ||
                        !preview.translatedWord.isNullOrBlank()
                    )
                if (hasMeaning && preview != null) {
                    androidx.compose.material3.FilledTonalButton(
                        onClick = { onQuickSaveCard(preview) },
                        enabled = !savedToCards,
                    ) {
                        Text(if (savedToCards) strings.common.savedWithCheck else strings.reader.addVocabCardBtn)
                    }
                    TextButton(onClick = onAiExplain) { Text(strings.reader.aiContextBtn) }
                } else {
                    androidx.compose.material3.FilledTonalButton(onClick = onAiExplain) {
                        Text(strings.reader.aiContextBtn)
                    }
                    if (preview != null) {
                        TextButton(
                            onClick = { onQuickSaveCard(preview) },
                            enabled = !savedToCards,
                        ) {
                            Text(if (savedToCards) strings.common.savedWithCheck else strings.reader.addVocabCardBtn)
                        }
                    }
                }
                TextButton(onClick = onOpenDictionary) { Text(strings.reader.dictionaryBtn) }
                TextButton(
                    onClick = {
                        onCardInteract()
                        onSystemTranslate()
                    },
                ) {
                    Text(strings.reader.hoverSystemTranslateBtn)
                }
            }
        }
    }
    if (showTargetPicker) {
        LanguageSelectorDialog(
            title = strings.reader.languagePickerTitle,
            selectedCode = preview?.targetLanguagePreference,
            onSelect = { code ->
                showTargetPicker = false
                onHoverPickerVisibilityChange(false)
                onChangeTargetLanguage(code)
            },
            onDismiss = {
                showTargetPicker = false
                onHoverPickerVisibilityChange(false)
            },
            allowAuto = true,
            autoOptionTitle = strings.dictionary.langAuto,
            autoOptionSubtitle = strings.reader.languagePickerAutoSubtitle,
            appLanguage = strings.language,
        )
    }
}

private fun com.lexpira.core.annotation.model.Annotation.isReaderMarginOrResearchNote(): Boolean =
    type == com.lexpira.core.annotation.model.AnnotationType.MARGIN_NOTE ||
        type == com.lexpira.core.annotation.model.AnnotationType.PARAGRAPH_COMMENT ||
        (type == com.lexpira.core.annotation.model.AnnotationType.RESEARCH_REFERENCE &&
            payload is com.lexpira.core.annotation.model.AnnotationPayload.ResearchNote)

private fun aiExplanationTitle(word: String, readerStrings: ReaderStrings): String {
    val compact = word.replace(Regex("\\s+"), " ").trim()
    val preview = if (compact.length > 80) compact.take(79).trimEnd() + "…" else compact
    return if (preview.isEmpty()) readerStrings.aiExplanationDefaultTitle else readerStrings.aiExplanationWithPreview(preview)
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
    onCreateStudyCard: ((ReaderViewModel.ExplanationUi.Result) -> Unit)? = null,
    onSocraticRead: ((ReaderViewModel.ExplanationUi.Result) -> Unit)? = null,
    onFlagOutput: ((ReaderViewModel.ExplanationUi.Result) -> Unit)? = null,
    modifier: Modifier = Modifier,
    providerName: String = "EVREN",
    currentLanguageCode: String? = null,
    onChangeLanguage: (String?) -> Unit = {},
) {
    if (state is ReaderViewModel.ExplanationUi.Hidden) return

    val strings = LocalAppStrings.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var copiedResponse by remember(state) { mutableStateOf(false) }
    var quoteExpanded by remember(state) { mutableStateOf(false) }
    var showLanguagePicker by remember { mutableStateOf(false) }
    val resolvedFallbackProvider = providerName.ifBlank { strings.aiSettings.builtInEvrenName }
    val headerProviderLabel = when (state) {
        is ReaderViewModel.ExplanationUi.Result -> state.explanation.providerName.ifBlank { resolvedFallbackProvider }
        else -> resolvedFallbackProvider
    }
    val activeLangCode = when (state) {
        is ReaderViewModel.ExplanationUi.ConsentPreview -> state.pending.targetLanguage ?: currentLanguageCode
        else -> currentLanguageCode
    }
    val activeLangDisplay = activeLangCode?.let { SupportedLanguages.displayName(it, strings.language) }
        ?: strings.aiSettings.responseLanguageAuto

    Surface(
        modifier = modifier
            .widthIn(min = 320.dp, max = 460.dp)
            .heightIn(max = 560.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 12.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .padding(6.dp)
                            .size(16.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            strings.reader.aiContextBtn,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                headerProviderLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (state is ReaderViewModel.ExplanationUi.Result) {
                        Text(
                            buildString {
                                append(state.explanation.modelId)
                                if (state.explanation.fromCache) append(strings.reader.cacheTag)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (state is ReaderViewModel.ExplanationUi.Result) {
                    IconButton(
                        onClick = {
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(state.explanation.explanationText))
                            copiedResponse = true
                        },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = if (copiedResponse) Icons.Default.Check else Icons.Default.ContentCopy,
                            contentDescription = strings.reader.copyExplanationDesc,
                            modifier = Modifier.size(18.dp),
                            tint = if (copiedResponse) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = strings.reader.dismissDesc,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (state !is ReaderViewModel.ExplanationUi.Loading) {
                Spacer(Modifier.height(8.dp))
                LanguageSelectorPill(
                    label = strings.reader.explanationLanguagePill(activeLangDisplay),
                    highlighted = activeLangCode != null,
                    onClick = { showLanguagePicker = true },
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 10.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )

            when (state) {
                is ReaderViewModel.ExplanationUi.ConsentPreview -> {
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        ) {
                            Text(
                                state.payloadPreview,
                                style = MaterialTheme.typography.bodySmall,
                                lineHeight = 19.sp,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onConfirm) {
                            Text(strings.reader.sendWithProvider(headerProviderLabel))
                        }
                        TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
                    }
                }

                ReaderViewModel.ExplanationUi.Loading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                        )
                        Text(
                            strings.reader.analyzingContext(headerProviderLabel),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                is ReaderViewModel.ExplanationUi.Result -> {
                    val cleanedSelection = remember(state.explanation.word) {
                        PdfTextCleaner.cleanExtractedText(state.explanation.word, preserveParagraphBreaks = true)
                    }
                    val isLongQuote = cleanedSelection.length > 140
                    val paragraphs = remember(state.explanation.explanationText) {
                        state.explanation.explanationText
                            .trim()
                            .split(Regex("\\n{2,}"))
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        ) {
                            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .fillMaxHeight()
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        strings.reader.selectedTextLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = cleanedSelection,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontStyle = FontStyle.Italic,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = if (!isLongQuote || quoteExpanded) Int.MAX_VALUE else 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (isLongQuote) {
                                        Text(
                                            text = if (quoteExpanded) strings.reader.collapseText else strings.reader.showFullText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .clickable { quoteExpanded = !quoteExpanded }
                                                .padding(top = 2.dp),
                                        )
                                    }
                                }
                            }
                        }

                        SelectionContainer {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (paragraphs.isEmpty()) {
                                    Text(
                                        state.explanation.explanationText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        lineHeight = 21.sp,
                                    )
                                } else {
                                    paragraphs.forEach { para ->
                                        Text(
                                            text = para,
                                            style = MaterialTheme.typography.bodyMedium,
                                            lineHeight = 21.sp,
                                        )
                                    }
                                }
                            }
                        }

                        Text(
                            strings.reader.aiGeneratedNotice,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            enabled = !state.savedAsResearchNote,
                            onClick = { onSaveAsResearchNote(state) },
                        ) {
                            Text(if (state.savedAsResearchNote) strings.common.savedWithCheck else strings.reader.saveAsResearchNote)
                        }
                        if (onCreateStudyCard != null) {
                            OutlinedButton(onClick = { onCreateStudyCard(state) }) {
                                Text(strings.learning.ecosystem.createFsrsCardAction)
                            }
                        }
                        if (onSocraticRead != null) {
                            OutlinedButton(onClick = { onSocraticRead(state) }) {
                                Text(
                                    if (strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH) {
                                        "Sokratik"
                                    } else {
                                        "Socratic"
                                    },
                                )
                            }
                        }
                        if (state.savedAsResearchNote) {
                            TextButton(onClick = onOpenResearch) {
                                Text(strings.reader.researchNotebook)
                            }
                        }
                        if (onFlagOutput != null) {
                            TextButton(onClick = { onFlagOutput(state) }) {
                                Text(strings.aiReport.flagButtonLabel)
                            }
                        }
                    }
                }

                is ReaderViewModel.ExplanationUi.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            state.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.retryRequest != null) {
                            OutlinedButton(onClick = onRetry) { Text(strings.common.retry) }
                        }
                        if (state.canOpenAiSettings) {
                            Button(onClick = { onDismiss(); onOpenAiSettings() }) { Text(strings.reader.openAiSettings) }
                        }
                    }
                }

                ReaderViewModel.ExplanationUi.Hidden -> Unit
            }
        }
    }
    if (showLanguagePicker) {
        LanguageSelectorDialog(
            title = strings.aiSettings.responseLanguageTitle,
            selectedCode = activeLangCode,
            onSelect = { code ->
                showLanguagePicker = false
                onChangeLanguage(code)
            },
            onDismiss = { showLanguagePicker = false },
            allowAuto = true,
            autoOptionTitle = strings.aiSettings.responseLanguageAuto,
            autoOptionSubtitle = strings.reader.languagePickerAutoSubtitle,
            appLanguage = strings.language,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearancePicker(
    current: ReadingAppearance,
    onSelect: (String) -> Unit,
    hasOverride: Boolean = false,
    onResetToGlobal: (() -> Unit)? = null,
    layoutMode: ReaderLayoutMode = ReaderLayoutMode.SINGLE_CONTINUOUS,
    onSelectLayoutMode: ((ReaderLayoutMode) -> Unit)? = null,
    lockHorizontalPan: Boolean = false,
    onToggleLockHorizontalPan: ((Boolean) -> Unit)? = null,
    readingRulerEnabled: Boolean = false,
    onToggleReadingRuler: ((Boolean) -> Unit)? = null,
    columnSnapMode: ColumnSnapMode = ColumnSnapMode.NONE,
    onSelectColumnSnap: ((ColumnSnapMode) -> Unit)? = null,
) {
    val strings = LocalAppStrings.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onSelectLayoutMode != null) {
            Text(strings.reader.nav.layoutSectionTitle, style = MaterialTheme.typography.titleMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ReaderLayoutMode.entries.forEach { mode ->
                    val label = when (mode) {
                        ReaderLayoutMode.SINGLE_CONTINUOUS -> strings.reader.nav.layoutSingleContinuous
                        ReaderLayoutMode.TWO_PAGE_SPREAD -> strings.reader.nav.layoutTwoPageSpread
                        ReaderLayoutMode.TWO_PAGE_COVER_FIRST -> strings.reader.nav.layoutTwoPageCoverFirst
                    }
                    FilterChip(
                        selected = layoutMode == mode,
                        onClick = { onSelectLayoutMode(mode) },
                        label = { Text(label) },
                    )
                }
            }
            if (onSelectColumnSnap != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = columnSnapMode == ColumnSnapMode.MARGIN_CROP,
                        onClick = {
                            onSelectColumnSnap(
                                if (columnSnapMode == ColumnSnapMode.MARGIN_CROP) ColumnSnapMode.NONE else ColumnSnapMode.MARGIN_CROP,
                            )
                        },
                        label = { Text(strings.reader.nav.smartMarginCropLabel) },
                    )
                    FilterChip(
                        selected = columnSnapMode == ColumnSnapMode.LEFT_COLUMN,
                        onClick = { onSelectColumnSnap(ColumnSnapMode.LEFT_COLUMN) },
                        label = { Text(strings.reader.nav.columnSnapLeft) },
                    )
                    FilterChip(
                        selected = columnSnapMode == ColumnSnapMode.RIGHT_COLUMN,
                        onClick = { onSelectColumnSnap(ColumnSnapMode.RIGHT_COLUMN) },
                        label = { Text(strings.reader.nav.columnSnapRight) },
                    )
                    if (columnSnapMode != ColumnSnapMode.NONE) {
                        FilterChip(
                            selected = false,
                            onClick = { onSelectColumnSnap(ColumnSnapMode.NONE) },
                            label = { Text(strings.reader.nav.columnSnapReset) },
                        )
                    }
                }
            }
            if (onToggleLockHorizontalPan != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        strings.reader.nav.lockHorizontalPanLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = lockHorizontalPan, onCheckedChange = onToggleLockHorizontalPan)
                }
            }
            if (onToggleReadingRuler != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        strings.reader.nav.readingRulerLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = readingRulerEnabled, onCheckedChange = onToggleReadingRuler)
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(strings.settings.readingAppearanceSection, style = MaterialTheme.typography.titleMedium)
            if (hasOverride && onResetToGlobal != null) {
                TextButton(onClick = onResetToGlobal) {
                    Text(strings.reader.resetAppearanceToGlobal)
                }
            } else {
                Text(
                    strings.reader.usingGlobalAppearanceHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            strings.reader.readingAppearanceRenderHint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        ReadingAppearance.PRESETS.forEach { preset ->
            val selected = preset.id == current.id
            Surface(
                onClick = { onSelect(preset.id) },
                shape = RoundedCornerShape(12.dp),
                color = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = BorderStroke(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    },
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 32.dp, height = 22.dp)
                            .background(
                                Color(preset.pageTint ?: 0xFFFFFFFF.toInt()),
                                RoundedCornerShape(6.dp),
                            )
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(6.dp),
                            ),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        strings.appearanceName(preset.id, preset.displayName),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = strings.reader.activeAppearanceDesc,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
internal fun MarkInspectorCard(
    marks: List<com.lexpira.core.annotation.model.Annotation>,
    onChangeSemantic: (com.lexpira.core.annotation.model.Annotation, com.lexpira.core.annotation.model.HighlightSemantic) -> Unit,
    onChangeColor: (com.lexpira.core.annotation.model.Annotation, Long) -> Unit = { _, _ -> },
    onRemoveMark: (com.lexpira.core.annotation.model.Annotation) -> Unit,
    onRemoveAll: () -> Unit,
    onOpenResearchNote: (com.lexpira.core.annotation.model.Annotation) -> Unit,
    onSendToMatrix: ((com.lexpira.core.annotation.model.Annotation) -> Unit)? = null,
    onCreateStudyCard: ((com.lexpira.core.annotation.model.Annotation) -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val primary = marks.firstOrNull() ?: return
    val textMarkPayload = primary.payload as? com.lexpira.core.annotation.model.AnnotationPayload.TextMark
    val currentSemantic = textMarkPayload?.semantic
    val label = when (primary.type) {
        com.lexpira.core.annotation.model.AnnotationType.TEXT_HIGHLIGHT -> {
            val semLabel = currentSemantic?.let { strings.highlightSemanticLabel(it.name, it.defaultLabel) }
                ?: strings.annotate.labelHighlight
            "${strings.reader.highlightPrefix} · $semLabel"
        }
        com.lexpira.core.annotation.model.AnnotationType.TEXT_UNDERLINE -> strings.annotate.underline
        com.lexpira.core.annotation.model.AnnotationType.TEXT_STRIKETHROUGH -> strings.annotate.strikethrough
        com.lexpira.core.annotation.model.AnnotationType.RESEARCH_REFERENCE -> strings.reader.researchNoteTitle
        else -> strings.reader.annotationDefault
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
                    Icon(Icons.Default.Close, contentDescription = strings.reader.closeMarkInspectorDesc)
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
                    com.lexpira.core.annotation.model.HighlightSemantic.entries.forEach { semantic ->
                        FilterChip(
                            selected = semantic == currentSemantic,
                            onClick = {
                                if (semantic != currentSemantic) {
                                    onChangeSemantic(primary, semantic)
                                }
                            },
                            label = {
                                Text(
                                    strings.highlightSemanticLabel(semantic.name, semantic.defaultLabel),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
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
            if (primary.type.isTextMark) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        strings.reader.markColorLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CustomTextMarkColors.forEach { argb ->
                        val activeArgb = textMarkPayload?.colorArgbOverride ?: primary.colorArgb
                        val selected = activeArgb == argb
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .background(Color(argb.toInt()), CircleShape)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape,
                                )
                                .clickable { onChangeColor(primary, argb) },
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
                    Text(strings.annotate.removeColor, color = MaterialTheme.colorScheme.error)
                }
                if (primary.type == com.lexpira.core.annotation.model.AnnotationType.RESEARCH_REFERENCE) {
                    TextButton(onClick = { onOpenResearchNote(primary) }) {
                        Text(strings.reader.openNote)
                    }
                }
                if (onSendToMatrix != null) {
                    TextButton(onClick = { onSendToMatrix(primary) }) {
                        Text(strings.annotate.sendToMatrix)
                    }
                }
                if (onCreateStudyCard != null) {
                    TextButton(onClick = { onCreateStudyCard(primary) }) {
                        Text(strings.learning.ecosystem.createFsrsCardAction)
                    }
                }
                if (marks.size > 1) {
                    TextButton(onClick = onRemoveAll) {
                        Text(strings.reader.removeAllMarks(marks.size))
                    }
                }
            }
        }
    }
}

/**
 * Press-and-hold "Peek Original" chip: while pressed, temporarily removes the active
 * reading appearance color filter so figures and photos can be inspected in original PDF colors.
 */
@Composable
private fun PeekOriginalHoldButton(
    onPeekChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    var pressed by remember { mutableStateOf(false) }
    val latestOnPeekChange by rememberUpdatedState(onPeekChange)

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (pressed) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (pressed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = modifier
            .padding(horizontal = 2.dp)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        latestOnPeekChange(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                            latestOnPeekChange(false)
                        }
                    },
                )
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Visibility,
                contentDescription = strings.reader.nav.peekOriginalHint,
                tint = if (pressed) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = strings.reader.nav.peekOriginalLabel,
                style = MaterialTheme.typography.labelSmall,
                color = if (pressed) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private tailrec fun android.content.Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
