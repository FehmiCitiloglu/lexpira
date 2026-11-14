package com.lexpira.feature.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.document.DocumentRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class WorkspaceLibraryViewModel @Inject constructor(documents: DocumentRepository) : ViewModel() {
    val documents = documents.observeLibrary(LibrarySort.RECENTLY_OPENED)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}

/** Each nested NavHost owns distinct back-stack entries and Hilt ViewModelStores.
 * Controllers live above adaptive layout branches, preserving sessions on resize. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderWorkspaceScreen(documentId: String, initialPage: Int, sourceCaptureId: String?,
    onBack: () -> Unit, onOpenSettings: () -> Unit, onOpenResearch: () -> Unit, onOpenVocabulary: () -> Unit,
    onOpenAiSettings: () -> Unit = onOpenSettings,
    library: WorkspaceLibraryViewModel = hiltViewModel()) {
    val documents by library.documents.collectAsState()
    var secondary by rememberSaveable(documentId) { mutableStateOf<String?>(null) }
    var active by rememberSaveable(documentId) { mutableStateOf(0) }
    var showPicker by remember { mutableStateOf(false) }
    val primaryController = rememberNavController()
    val secondaryController = key(secondary) { rememberNavController() }
    val primaryFocus = remember { FocusRequester() }
    val secondaryFocus = remember { FocusRequester() }
    LaunchedEffect(active, secondary) {
        withFrameNanos { }
        if (active == 0) runCatching { primaryFocus.requestFocus() }
        else runCatching { secondaryFocus.requestFocus() }
    }
    BoxWithConstraints(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
        if (secondary != null && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0 && event.isCtrlPressed && event.key == Key.Tab) {
            active = 1 - active; true
        } else false
    }) {
        val wide = WorkspacePolicy.sideBySide(maxWidth.value.toInt(), secondary != null)
        val splitInsets = if (secondary != null) Modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        ) else Modifier
        Column(Modifier.fillMaxSize().then(splitInsets)) {
            if (secondary != null) {
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { active = 0; runCatching { primaryFocus.requestFocus() } }) { Text(if (active == 0) "● Primary" else "Primary") }
                    TextButton(onClick = { active = 1; runCatching { secondaryFocus.requestFocus() } }) { Text(if (active == 1) "● Secondary" else "Secondary") }
                    TextButton(onClick = { showPicker = true }) { Text("Change second PDF") }
                    TextButton(onClick = { runCatching { secondaryController.popBackStack(secondaryController.graph.startDestinationId, true) }; secondary = null; active = 0 }) { Text("Close split") }
                }
                if (!wide) Text("Narrow window: switch document tabs. Ctrl+Tab changes the active document.",
                    style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 12.dp))
            }
            Row(Modifier.weight(1f)) {
                if (wide || active == 0 || secondary == null) Box(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = "Primary document pane" }) {
                    ReaderPane(primaryController, documentId, initialPage, sourceCaptureId, primaryFocus,
                        onBack, onOpenSettings, onOpenAiSettings, onOpenResearch, onOpenVocabulary, { showPicker = true }, { active = 0 })
                }
                if (wide) VerticalDivider()
                val second = secondary
                if (second != null && (wide || active == 1)) Box(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = "Secondary document pane" }) {
                    ReaderPane(secondaryController, second, -1, null, secondaryFocus,
                        { runCatching { secondaryController.popBackStack(secondaryController.graph.startDestinationId, true) }; secondary = null; active = 0 }, onOpenSettings, onOpenAiSettings, onOpenResearch, onOpenVocabulary,
                        { showPicker = true }, { active = 1 })
                }
            }
        }
    }
    if (showPicker) ModalBottomSheet(onDismissRequest = { showPicker = false }) {
        LazyColumn(Modifier.heightIn(max = 500.dp), contentPadding = PaddingValues(20.dp)) {
            item { Text("Choose a second PDF", style = MaterialTheme.typography.titleLarge) }
            val choices = documents.filter { WorkspacePolicy.acceptsSecondary(documentId, it.id.value) && !it.accessRevoked }
            if (choices.isEmpty()) item { Text("Import another PDF in the library first.") }
            items(choices, key = { it.id.value }) { document ->
                TextButton(onClick = { if (secondary != null && secondary != document.id.value) runCatching { secondaryController.popBackStack(secondaryController.graph.startDestinationId, true) }; secondary = document.id.value; active = 1; showPicker = false }, modifier = Modifier.fillMaxWidth()) {
                    Text(document.title)
                }
            }
        }
    }
}

@Composable
private fun ReaderPane(controller: NavHostController, id: String, page: Int, capture: String?, focus: FocusRequester,
    onBack: () -> Unit, settings: () -> Unit, aiSettings: () -> Unit, research: () -> Unit, vocabulary: () -> Unit,
    split: () -> Unit, activate: () -> Unit) {
    DocumentPaneHost(controller, id) { documentId ->
            ReaderScreen(documentId = documentId, initialPage = page,
                sourceCaptureId = capture, onBack = onBack, onOpenSettings = settings,
                onOpenAiSettings = aiSettings,
                onOpenResearch = research, onOpenVocabulary = vocabulary, onOpenSplit = split,
                paneFocusRequester = focus, onActivatePane = activate)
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
