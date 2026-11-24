package com.lexpira.feature.reader

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.document.DocumentRepository
import com.lexpira.feature.research.NoteEditorScreen
import com.lexpira.feature.research.ResearchNotebookScreen
import com.lexpira.feature.research.graph.KnowledgeGraphScreen
import com.lexpira.feature.research.matrix.SynthesisMatrixScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class WorkspaceLibraryViewModel @Inject constructor(documents: DocumentRepository) : ViewModel() {
    val documents = documents.observeLibrary(LibrarySort.RECENTLY_OPENED)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}

/** Represents a single open PDF tab in Split Workspace 2.0 (up to [WorkspacePolicy.MAX_OPEN_TABS]). */
data class WorkspaceTab(
    val tabId: String,
    val documentId: String,
    val initialPage: Int = -1,
    val sourceCaptureId: String? = null,
)

/** Content hosted in the secondary split pane. */
sealed interface WorkspacePane {
    val instanceKey: String

    data class Pdf(
        val documentId: String,
        val initialPage: Int = -1,
        override val instanceKey: String = UUID.randomUUID().toString(),
    ) : WorkspacePane

    data class ResearchNotebook(
        override val instanceKey: String = "research-notebook",
    ) : WorkspacePane

    data class NoteEditor(
        val annotationId: String?,
        val documentId: String,
        val pageIndex: Int = 0,
        val initialQuote: String = "",
        override val instanceKey: String = UUID.randomUUID().toString(),
    ) : WorkspacePane

    data class SynthesisMatrix(
        override val instanceKey: String = "synthesis-matrix",
    ) : WorkspacePane

    data class KnowledgeGraph(
        override val instanceKey: String = "knowledge-graph",
    ) : WorkspacePane

    data class AskPdf(
        val documentId: String,
        val currentPage: Int = 0,
        val initialSelection: String? = null,
        override val instanceKey: String = "ask-pdf",
    ) : WorkspacePane
}

private enum class PickerMode { SECONDARY_PANE, NEW_TAB }

/**
 * Split Workspace 2.0:
 * - Up to 5 open document tabs with keyboard switching (`Ctrl+1..5`, `Ctrl+W`, `Ctrl+Tab`).
 * - Same-PDF dual pane AND cross-PDF side-by-side comparison with independent ViewModelStores.
 * - Draggable split divider (`30%..70%`, double-tap resets `50/50`).
 * - Optional synchronized proportional scrolling (`Sync Scroll`) between dual PDF panes.
 * - Side-by-side PDF + live Research Notebook / Note Editor with 1-tap quote insertion.
 *
 * Each nested NavHost owns distinct back-stack entries and Hilt ViewModelStores.
 * Controllers live above adaptive layout branches, preserving sessions on resize.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReaderWorkspaceScreen(
    documentId: String,
    initialPage: Int,
    sourceCaptureId: String?,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenResearch: () -> Unit,
    onOpenVocabulary: () -> Unit,
    onOpenAiSettings: () -> Unit = onOpenSettings,
    onOpenImageOcclusion: ((excerptId: String) -> Unit)? = null,
    library: WorkspaceLibraryViewModel = hiltViewModel(),
) {
    val documents by library.documents.collectAsState()
    val strings = LocalAppStrings.current
    val ws = strings.reader.workspace
    val titleById = remember(documents) { documents.associate { it.id.value to it.title } }

    val rootTabId = remember(documentId) { "tab-root-$documentId" }
    val openTabs = remember(documentId) {
        mutableStateListOf(
            WorkspaceTab(
                tabId = rootTabId,
                documentId = documentId,
                initialPage = initialPage,
                sourceCaptureId = sourceCaptureId,
            ),
        )
    }
    var activeTabId by rememberSaveable(documentId) { mutableStateOf(rootTabId) }
    val activeTab = openTabs.firstOrNull { it.tabId == activeTabId } ?: openTabs.first()

    var secondaryPane by remember(documentId) { mutableStateOf<WorkspacePane?>(null) }
    var activePane by rememberSaveable(documentId) { mutableIntStateOf(0) }
    var splitFraction by rememberSaveable(documentId) {
        mutableFloatStateOf(WorkspacePolicy.DEFAULT_SPLIT_FRACTION)
    }
    var syncScrollEnabled by rememberSaveable(documentId) { mutableStateOf(false) }
    var pickerMode by remember { mutableStateOf<PickerMode?>(null) }

    val syncCoordinator = remember { SyncScrollCoordinator() }
    var primaryIncomingSync by remember { mutableStateOf<Pair<Long, Float>?>(null) }
    var secondaryIncomingSync by remember { mutableStateOf<Pair<Long, Float>?>(null) }
    var pendingSideNoteQuote by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var pendingTabPageJump by remember { mutableStateOf<Triple<Long, String, Int>?>(null) }
    var primaryCurrentPage by remember(activeTab.tabId) {
        mutableIntStateOf(activeTab.initialPage.coerceAtLeast(0))
    }

    // Keep each open tab's NavHostController alive above adaptive layout branches.
    val tabControllers: Map<String, NavHostController> = openTabs.associate { tab ->
        tab.tabId to key(tab.tabId) { rememberNavController() }
    }
    val secondaryController = key(secondaryPane?.instanceKey ?: "none") { rememberNavController() }

    val primaryFocus = remember { FocusRequester() }
    val secondaryFocus = remember { FocusRequester() }
    var splitRowWidthPx by remember { mutableIntStateOf(0) }

    fun closeSecondary() {
        runCatching {
            secondaryController.popBackStack(secondaryController.graph.startDestinationId, true)
        }
        secondaryPane = null
        activePane = 0
        syncScrollEnabled = false
        syncCoordinator.reset()
        primaryIncomingSync = null
        secondaryIncomingSync = null
    }

    fun openSecondary(pane: WorkspacePane) {
        val current = secondaryPane
        if (current != null && current.instanceKey != pane.instanceKey) {
            runCatching {
                secondaryController.popBackStack(secondaryController.graph.startDestinationId, true)
            }
        }
        if (pane !is WorkspacePane.Pdf) {
            syncScrollEnabled = false
            syncCoordinator.reset()
        }
        secondaryPane = pane
        activePane = 1
    }

    fun openOrFocusTab(docId: String, targetPage: Int = -1, allowDuplicate: Boolean = false) {
        if (!allowDuplicate) {
            val existing = openTabs.firstOrNull { it.documentId == docId }
            if (existing != null) {
                activeTabId = existing.tabId
                activePane = 0
                if (targetPage >= 0) {
                    pendingTabPageJump = Triple(System.nanoTime(), existing.tabId, targetPage)
                }
                return
            }
        }
        if (openTabs.size >= WorkspacePolicy.MAX_OPEN_TABS) {
            // Replace the oldest inactive tab to respect the 5-tab memory cap
            val victimIdx = openTabs.indexOfFirst { it.tabId != activeTabId }.takeIf { it >= 0 } ?: 0
            val victim = openTabs.removeAt(victimIdx)
            tabControllers[victim.tabId]?.let { ctrl ->
                runCatching { ctrl.popBackStack(ctrl.graph.startDestinationId, true) }
            }
        }
        val newTab = WorkspaceTab(
            tabId = "tab-${UUID.randomUUID()}",
            documentId = docId,
            initialPage = targetPage,
        )
        openTabs.add(newTab)
        activeTabId = newTab.tabId
        activePane = 0
    }

    fun closeTab(tabId: String) {
        if (openTabs.size <= 1) {
            onBack()
            return
        }
        val idx = openTabs.indexOfFirst { it.tabId == tabId }
        if (idx < 0) return
        tabControllers[tabId]?.let { ctrl ->
            runCatching { ctrl.popBackStack(ctrl.graph.startDestinationId, true) }
        }
        openTabs.removeAt(idx)
        if (activeTabId == tabId) {
            val nextIdx = (idx - 1).coerceAtLeast(0).coerceAtMost(openTabs.lastIndex)
            activeTabId = openTabs[nextIdx].tabId
        }
    }

    LaunchedEffect(activePane, secondaryPane) {
        withFrameNanos { }
        if (activePane == 0 || secondaryPane == null) {
            runCatching { primaryFocus.requestFocus() }
        } else {
            runCatching { secondaryFocus.requestFocus() }
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || event.nativeKeyEvent.repeatCount != 0) {
                    return@onPreviewKeyEvent false
                }
                when (
                    val cmd = WorkspacePolicy.resolveWorkspaceShortcut(
                        code = event.nativeKeyEvent.keyCode,
                        ctrl = event.isCtrlPressed,
                        shift = event.isShiftPressed,
                        alt = event.isAltPressed,
                    )
                ) {
                    is WorkspaceCommand.SwitchTab -> {
                        val target = openTabs.getOrNull(cmd.index)
                        if (target != null) {
                            activeTabId = target.tabId
                            activePane = 0
                            true
                        } else {
                            false
                        }
                    }
                    WorkspaceCommand.CloseActiveTab -> {
                        closeTab(activeTab.tabId)
                        true
                    }
                    WorkspaceCommand.ToggleActivePane -> {
                        if (secondaryPane != null) {
                            activePane = 1 - activePane
                            true
                        } else {
                            false
                        }
                    }
                    null -> false
                }
            },
    ) {
        val widthDp = maxWidth.value.toInt()
        val hasSecondary = secondaryPane != null
        val wide = WorkspacePolicy.sideBySide(widthDp, hasSecondary)
        val showTabBar = openTabs.size > 1 || (widthDp >= WorkspacePolicy.MIN_SIDE_BY_SIDE_DP)
        val hasTopWorkspaceChrome = showTabBar || hasSecondary
        val workspaceInsets = if (hasTopWorkspaceChrome) {
            Modifier.windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
        } else {
            Modifier
        }

        Column(Modifier.fillMaxSize().then(workspaceInsets)) {
            // ---- Open Document Tab Strip (up to 5 tabs) ----
            if (showTabBar) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        openTabs.forEachIndexed { idx, tab ->
                            val selected = tab.tabId == activeTab.tabId
                            val label = titleById[tab.documentId]
                                ?: strings.reader.defaultTitle
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                border = if (selected) {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                                } else {
                                    null
                                },
                                modifier = Modifier
                                    .widthIn(min = 96.dp, max = 210.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        activeTabId = tab.tabId
                                        activePane = 0
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = "${idx + 1}. $label",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (openTabs.size > 1) {
                                        IconButton(
                                            onClick = { closeTab(tab.tabId) },
                                            modifier = Modifier.size(22.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = ws.closeTabDesc,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (openTabs.size < WorkspacePolicy.MAX_OPEN_TABS) {
                            IconButton(
                                onClick = { pickerMode = PickerMode.NEW_TAB },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = ws.newTabDesc,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            }

            // ---- Split Workspace Control Bar ----
            val activeSecondary = secondaryPane
            if (activeSecondary != null) {
                val primaryTitle = titleById[activeTab.documentId] ?: strings.reader.primaryPane
                val secondaryTitle = when (activeSecondary) {
                    is WorkspacePane.Pdf -> {
                        val raw = titleById[activeSecondary.documentId] ?: strings.reader.secondaryPane
                        if (activeSecondary.documentId == activeTab.documentId) "$raw · 2" else raw
                    }
                    is WorkspacePane.ResearchNotebook -> strings.reader.researchNotebook
                    is WorkspacePane.NoteEditor -> strings.reader.researchNoteTitle
                    is WorkspacePane.SynthesisMatrix -> strings.research.workspace2.matrixTitle
                    is WorkspacePane.KnowledgeGraph -> strings.research.workspace2.graphTitle
                    is WorkspacePane.AskPdf -> if (strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH) {
                        "PDF'e Sor"
                    } else {
                        "Ask PDF"
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            FilterChip(
                                selected = activePane == 0,
                                onClick = {
                                    activePane = 0
                                    runCatching { primaryFocus.requestFocus() }
                                },
                                label = {
                                    Text(
                                        text = if (activePane == 0) "● $primaryTitle" else primaryTitle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 180.dp),
                                    )
                                },
                            )
                            FilterChip(
                                selected = activePane == 1,
                                onClick = {
                                    activePane = 1
                                    runCatching { secondaryFocus.requestFocus() }
                                },
                                label = {
                                    Text(
                                        text = if (activePane == 1) "● $secondaryTitle" else secondaryTitle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 180.dp),
                                    )
                                },
                            )
                            if (activeSecondary is WorkspacePane.Pdf) {
                                FilterChip(
                                    selected = syncScrollEnabled,
                                    onClick = {
                                        syncScrollEnabled = !syncScrollEnabled
                                        syncCoordinator.reset()
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Sync,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = { Text(ws.syncScrollToggle) },
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { pickerMode = PickerMode.SECONDARY_PANE }) {
                                Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(strings.reader.changeSecondPdf)
                            }
                            TextButton(onClick = ::closeSecondary) {
                                Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(strings.reader.closeSplit)
                            }
                        }
                        if (!wide) {
                            Text(
                                text = strings.reader.narrowSplitHint,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }

            // ---- Main Content Row (Primary Pane + Draggable Divider + Secondary Pane) ----
            val canSendQuoteToSideNote = activeSecondary is WorkspacePane.NoteEditor ||
                activeSecondary is WorkspacePane.ResearchNotebook
            val primaryController = tabControllers[activeTab.tabId] ?: rememberNavController()
            val primaryWeight = if (wide && activeSecondary != null) splitFraction else 1f
            val secondaryWeight = if (wide && activeSecondary != null) (1f - splitFraction) else 1f

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { splitRowWidthPx = it.width },
            ) {
                if (wide || activePane == 0 || activeSecondary == null) {
                    Box(
                        modifier = Modifier
                            .weight(primaryWeight)
                            .fillMaxHeight()
                            .semantics { contentDescription = strings.reader.primaryPaneDesc },
                    ) {
                        key(activeTab.tabId) {
                            ReaderPane(
                                controller = primaryController,
                                id = activeTab.documentId,
                                page = activeTab.initialPage,
                                capture = activeTab.sourceCaptureId,
                                focus = primaryFocus,
                                onBack = { closeTab(activeTab.tabId) },
                                settings = onOpenSettings,
                                aiSettings = onOpenAiSettings,
                                research = onOpenResearch,
                                vocabulary = onOpenVocabulary,
                                split = { pickerMode = PickerMode.SECONDARY_PANE },
                                activate = { activePane = 0 },
                                onOpenSameInSidePane = { targetPage ->
                                    openSecondary(
                                        WorkspacePane.Pdf(
                                            documentId = activeTab.documentId,
                                            initialPage = targetPage,
                                        ),
                                    )
                                },
                                onOpenResearchSidePane = {
                                    openSecondary(WorkspacePane.ResearchNotebook())
                                },
                                onOpenAskPdfSidePane = { pageIdx, selectedText ->
                                    openSecondary(
                                        WorkspacePane.AskPdf(
                                            documentId = activeTab.documentId,
                                            currentPage = pageIdx,
                                            initialSelection = selectedText,
                                        ),
                                    )
                                },
                                externalNavigateToPage = pendingTabPageJump
                                    ?.takeIf { it.second == activeTab.tabId }
                                    ?.let { it.first to it.third },
                                onAddQuoteToSideNote = if (canSendQuoteToSideNote) {
                                    { formattedSnippet ->
                                        when (secondaryPane) {
                                            is WorkspacePane.NoteEditor -> {
                                                pendingSideNoteQuote = System.nanoTime() to formattedSnippet
                                            }
                                            is WorkspacePane.ResearchNotebook -> {
                                                openSecondary(
                                                    WorkspacePane.NoteEditor(
                                                        annotationId = null,
                                                        documentId = activeTab.documentId,
                                                        pageIndex = 0,
                                                        initialQuote = formattedSnippet,
                                                    ),
                                                )
                                            }
                                            else -> Unit
                                        }
                                    }
                                } else {
                                    null
                                },
                                syncScrollEnabled = syncScrollEnabled && activeSecondary is WorkspacePane.Pdf,
                                externalSyncScrollFraction = primaryIncomingSync,
                                onReportScrollFraction = { fraction ->
                                    if (syncScrollEnabled &&
                                        activeSecondary is WorkspacePane.Pdf &&
                                        syncCoordinator.shouldPropagate(0, SystemClock.uptimeMillis())
                                    ) {
                                        secondaryIncomingSync = System.nanoTime() to fraction
                                    }
                                },
                                onCurrentPageChanged = { pageIdx -> primaryCurrentPage = pageIdx },
                                onOpenImageOcclusion = onOpenImageOcclusion,
                            )
                        }
                    }
                }

                if (wide && activeSecondary != null) {
                    DraggableSplitDivider(
                        splitFraction = splitFraction,
                        containerWidthPx = splitRowWidthPx,
                        contentDescriptionText = ws.splitDividerDesc,
                        onSplitFractionChange = { next ->
                            splitFraction = WorkspacePolicy.clampSplitFraction(next)
                        },
                        onResetToCenter = {
                            splitFraction = WorkspacePolicy.DEFAULT_SPLIT_FRACTION
                        },
                    )
                }

                if (activeSecondary != null && (wide || activePane == 1)) {
                    Box(
                        modifier = Modifier
                            .weight(secondaryWeight)
                            .fillMaxHeight()
                            .semantics { contentDescription = strings.reader.secondaryPaneDesc },
                    ) {
                        when (activeSecondary) {
                            is WorkspacePane.Pdf -> {
                                ReaderPane(
                                    controller = secondaryController,
                                    id = activeSecondary.documentId,
                                    page = activeSecondary.initialPage,
                                    capture = null,
                                    focus = secondaryFocus,
                                    onBack = ::closeSecondary,
                                    settings = onOpenSettings,
                                    aiSettings = onOpenAiSettings,
                                    research = { openSecondary(WorkspacePane.ResearchNotebook()) },
                                    vocabulary = onOpenVocabulary,
                                    split = { pickerMode = PickerMode.SECONDARY_PANE },
                                    activate = { activePane = 1 },
                                    onOpenSameInSidePane = { targetPage ->
                                        openOrFocusTab(activeSecondary.documentId, targetPage, allowDuplicate = true)
                                    },
                                    onOpenResearchSidePane = {
                                        openSecondary(WorkspacePane.ResearchNotebook())
                                    },
                                    onAddQuoteToSideNote = null,
                                    syncScrollEnabled = syncScrollEnabled,
                                    externalSyncScrollFraction = secondaryIncomingSync,
                                    onReportScrollFraction = { fraction ->
                                        if (syncScrollEnabled &&
                                            syncCoordinator.shouldPropagate(1, SystemClock.uptimeMillis())
                                        ) {
                                            primaryIncomingSync = System.nanoTime() to fraction
                                        }
                                    },
                                    onOpenImageOcclusion = onOpenImageOcclusion,
                                )
                            }

                            is WorkspacePane.ResearchNotebook -> {
                                NavHost(secondaryController, startDestination = "side-research") {
                                    composable("side-research") {
                                        ResearchNotebookScreen(
                                            onNavigateToSource = { targetDocId, targetPage ->
                                                openOrFocusTab(
                                                    docId = targetDocId,
                                                    targetPage = targetPage,
                                                    allowDuplicate = targetDocId == activeTab.documentId && targetPage >= 0,
                                                )
                                            },
                                            onBack = ::closeSecondary,
                                            onEditNote = { annotationId ->
                                                openSecondary(
                                                    WorkspacePane.NoteEditor(
                                                        annotationId = annotationId,
                                                        documentId = activeTab.documentId,
                                                    ),
                                                )
                                            },
                                            onCreateSynthesisNote = {
                                                openSecondary(
                                                    WorkspacePane.NoteEditor(
                                                        annotationId = null,
                                                        documentId = "",
                                                    ),
                                                )
                                            },
                                            onOpenMatrix = {
                                                openSecondary(WorkspacePane.SynthesisMatrix())
                                            },
                                            onOpenGraph = {
                                                openSecondary(WorkspacePane.KnowledgeGraph())
                                            },
                                        )
                                    }
                                }
                            }

                            is WorkspacePane.NoteEditor -> {
                                NavHost(secondaryController, startDestination = "side-note-editor") {
                                    composable("side-note-editor") {
                                        NoteEditorScreen(
                                            annotationId = activeSecondary.annotationId,
                                            documentId = activeSecondary.documentId,
                                            pageIndex = activeSecondary.pageIndex,
                                            initialQuote = activeSecondary.initialQuote,
                                            pendingInsertedQuote = pendingSideNoteQuote,
                                            onPendingQuoteConsumed = { pendingSideNoteQuote = null },
                                            onNavigateToSource = { targetDocId, targetPage ->
                                                openOrFocusTab(
                                                    docId = targetDocId,
                                                    targetPage = targetPage,
                                                    allowDuplicate = targetDocId == activeTab.documentId && targetPage >= 0,
                                                )
                                            },
                                            onDone = { openSecondary(WorkspacePane.ResearchNotebook()) },
                                        )
                                    }
                                }
                            }

                            is WorkspacePane.SynthesisMatrix -> {
                                NavHost(secondaryController, startDestination = "side-synthesis-matrix") {
                                    composable("side-synthesis-matrix") {
                                        SynthesisMatrixScreen(
                                            onBack = { openSecondary(WorkspacePane.ResearchNotebook()) },
                                            onNavigateToDocument = { targetDocId ->
                                                openOrFocusTab(docId = targetDocId, targetPage = 0)
                                            },
                                            onOpenAnnotation = { annId ->
                                                openSecondary(
                                                    WorkspacePane.NoteEditor(
                                                        annotationId = annId,
                                                        documentId = "",
                                                    ),
                                                )
                                            },
                                        )
                                    }
                                }
                            }

                            is WorkspacePane.KnowledgeGraph -> {
                                NavHost(secondaryController, startDestination = "side-knowledge-graph") {
                                    composable("side-knowledge-graph") {
                                        KnowledgeGraphScreen(
                                            onBack = { openSecondary(WorkspacePane.ResearchNotebook()) },
                                            onEditNote = { annId ->
                                                openSecondary(
                                                    WorkspacePane.NoteEditor(
                                                        annotationId = annId,
                                                        documentId = "",
                                                    ),
                                                )
                                            },
                                            onNavigateToSource = { targetDocId, targetPage ->
                                                openOrFocusTab(
                                                    docId = targetDocId,
                                                    targetPage = targetPage,
                                                    allowDuplicate = false,
                                                )
                                            },
                                        )
                                    }
                                }
                            }

                            is WorkspacePane.AskPdf -> {
                                val livePage = if (activeSecondary.documentId == activeTab.documentId) {
                                    primaryCurrentPage
                                } else {
                                    activeSecondary.currentPage
                                }
                                NavHost(secondaryController, startDestination = "side-ask-pdf") {
                                    composable("side-ask-pdf") {
                                        AskPdfPanel(
                                            documentId = activeSecondary.documentId,
                                            currentPageIndex = livePage,
                                            initialSelection = activeSecondary.initialSelection,
                                            onNavigateToCitation = { targetDocId, targetPage ->
                                                openOrFocusTab(
                                                    docId = targetDocId,
                                                    targetPage = targetPage,
                                                    allowDuplicate = false,
                                                )
                                            },
                                            onOpenAiSettings = onOpenAiSettings,
                                            onClose = ::closeSecondary,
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

    val currentPicker = pickerMode
    if (currentPicker != null) {
        ModalBottomSheet(onDismissRequest = { pickerMode = null }) {
            LazyColumn(
                modifier = Modifier.heightIn(max = 540.dp),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Text(
                        text = if (currentPicker == PickerMode.NEW_TAB) {
                            ws.newTabDesc
                        } else {
                            strings.reader.chooseSecondPdf
                        },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Spacer(Modifier.height(4.dp))
                }

                if (currentPicker == PickerMode.SECONDARY_PANE) {
                    item {
                        Card(
                            onClick = {
                                openSecondary(WorkspacePane.Pdf(documentId = activeTab.documentId))
                                pickerMode = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.VerticalSplit,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = ws.sidePanePickerSamePaperTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = ws.sidePanePickerSamePaperSubtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Card(
                            onClick = {
                                openSecondary(WorkspacePane.ResearchNotebook())
                                pickerMode = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LibraryBooks,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = ws.sidePanePickerResearchTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = ws.sidePanePickerResearchSubtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        openSecondary(
                                            WorkspacePane.NoteEditor(
                                                annotationId = null,
                                                documentId = activeTab.documentId,
                                            ),
                                        )
                                        pickerMode = null
                                    },
                                ) {
                                    Icon(Icons.Default.EditNote, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(ws.openNoteEditorSidePane)
                                }
                            }
                        }
                    }

                    item {
                        val tr = strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH
                        Card(
                            onClick = {
                                openSecondary(
                                    WorkspacePane.AskPdf(
                                        documentId = activeTab.documentId,
                                        currentPage = primaryCurrentPage,
                                    ),
                                )
                                pickerMode = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = if (tr) "PDF'e Sor · AI Araştırma Asistanı" else "Ask PDF · AI Research Assistant",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = if (tr) "Kaynaklı [S#] alıntılar, belge özeti ve hibrit arama" else "Source-grounded [S#] citations, summaries & hybrid RAG",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            text = ws.sidePanePickerOtherPdfsHeading,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }

                val choices = documents.filter {
                    WorkspacePolicy.acceptsSecondary(activeTab.documentId, it.id.value) && !it.accessRevoked
                }
                if (choices.isEmpty()) {
                    item {
                        Text(
                            text = strings.reader.importAnotherPdfFirst,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(choices, key = { it.id.value }) { document ->
                    Card(
                        onClick = {
                            if (currentPicker == PickerMode.NEW_TAB) {
                                openOrFocusTab(document.id.value)
                            } else {
                                openSecondary(WorkspacePane.Pdf(documentId = document.id.value))
                            }
                            pickerMode = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                Icons.Default.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    document.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    strings.reader.pagesCountLabel(document.pageCount),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Interactive split divider between side-by-side panes.
 * Supports horizontal dragging clamped to `[0.30f..0.70f]` and double-tap reset to `0.50f`.
 */
@Composable
internal fun DraggableSplitDivider(
    splitFraction: Float,
    containerWidthPx: Int,
    contentDescriptionText: String,
    onSplitFractionChange: (Float) -> Unit,
    onResetToCenter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var currentFraction by remember { mutableFloatStateOf(splitFraction) }
    currentFraction = splitFraction

    Box(
        modifier = modifier
            .width(14.dp)
            .fillMaxHeight()
            .semantics { contentDescription = contentDescriptionText }
            .pointerInput(containerWidthPx) {
                detectTapGestures(onDoubleTap = { onResetToCenter() })
            }
            .pointerInput(containerWidthPx) {
                detectHorizontalDragGestures { change, dragAmount ->
                    change.consume()
                    val width = containerWidthPx.toFloat()
                    if (width > 1f) {
                        val next = WorkspacePolicy.clampSplitFraction(currentFraction + dragAmount / width)
                        currentFraction = next
                        onSplitFractionChange(next)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        )
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(36.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)),
        )
    }
}

@Composable
private fun ReaderPane(
    controller: NavHostController,
    id: String,
    page: Int,
    capture: String?,
    focus: FocusRequester,
    onBack: () -> Unit,
    settings: () -> Unit,
    aiSettings: () -> Unit,
    research: () -> Unit,
    vocabulary: () -> Unit,
    split: () -> Unit,
    activate: () -> Unit,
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
) {
    DocumentPaneHost(controller, id) { documentId ->
        ReaderScreen(
            documentId = documentId,
            initialPage = page,
            sourceCaptureId = capture,
            onBack = onBack,
            onOpenSettings = settings,
            onOpenAiSettings = aiSettings,
            onOpenResearch = research,
            onOpenVocabulary = vocabulary,
            onOpenSplit = split,
            paneFocusRequester = focus,
            onActivatePane = activate,
            onOpenSameInSidePane = onOpenSameInSidePane,
            onOpenResearchSidePane = onOpenResearchSidePane,
            onOpenAskPdfSidePane = onOpenAskPdfSidePane,
            onAddQuoteToSideNote = onAddQuoteToSideNote,
            syncScrollEnabled = syncScrollEnabled,
            externalSyncScrollFraction = externalSyncScrollFraction,
            externalNavigateToPage = externalNavigateToPage,
            onReportScrollFraction = onReportScrollFraction,
            onCurrentPageChanged = onCurrentPageChanged,
            onOpenImageOcclusion = onOpenImageOcclusion,
        )
    }
}

@Composable
internal fun DocumentPaneHost(controller: NavHostController, id: String, content: @Composable (String) -> Unit) {
    NavHost(controller, startDestination = "pane/${android.net.Uri.encode(id)}") {
        composable("pane/{documentId}", arguments = listOf(navArgument("documentId") { type = NavType.StringType })) { entry ->
            content(entry.arguments?.getString("documentId").orEmpty())
        }
    }
}
