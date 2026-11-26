package com.lexpira.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.ai.domain.research.AnswerGroundingMode
import com.lexpira.core.ai.domain.research.ClaimEvidenceStatus
import com.lexpira.core.ai.domain.research.SourceCitation
import com.lexpira.core.ai.domain.research.SummaryOutputStyle
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.designsystem.AiContentReportDialog
import com.lexpira.core.designsystem.AiContentReportTarget
import com.lexpira.core.designsystem.LocalAppStrings
import kotlinx.coroutines.launch

/**
 * Non-occluding tablet side-pane for Source-Grounded Academic Q&A ("Ask PDF"),
 * clickable `[S#]` citation navigation, hierarchical document summaries,
 * local index/embedding controls, and preview-before-save AI Research Notes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AskPdfPanel(
    documentId: String,
    currentPageIndex: Int,
    initialSelection: String? = null,
    onNavigateToCitation: (documentId: String, pageIndex: Int) -> Unit,
    onOpenAiSettings: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AskPdfViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val strings = LocalAppStrings.current
    val tr = strings.language == AppLanguage.TURKISH
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val panelScope = androidx.compose.runtime.rememberCoroutineScope()
    var pendingFlagTarget by remember { mutableStateOf<AiContentReportTarget?>(null) }

    LaunchedEffect(documentId, currentPageIndex, initialSelection) {
        viewModel.bindContext(documentId, currentPageIndex, initialSelection)
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    val lastMsg = state.messages.lastOrNull()
    LaunchedEffect(state.messages.size, lastMsg?.streamingText?.length, lastMsg?.answer != null, lastMsg?.error != null) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        // Lift the bottom input & snackbar cleanly above BOTH the navigation/taskbar AND the soft keyboard (IME).
        // Top & horizontal insets are already handled by ReaderWorkspaceScreen chrome.
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (tr) "PDF'e Sor · Araştırma Asistanı" else "Ask PDF · Research Assistant",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = state.activeProviderLabel.ifBlank { if (tr) "AI Devre Dışı" else "AI Disabled" },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.isProviderDisabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onOpenAiSettings) {
                    Icon(Icons.Default.Settings, contentDescription = strings.reader.openAiSettings, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = strings.common.close, modifier = Modifier.size(20.dp))
                }
            }

            // Scope chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AskScopeMode.entries.forEach { mode ->
                    if (mode == AskScopeMode.SELECTED_PASSAGE && state.selectedPassage.isNullOrBlank()) return@forEach
                    val label = when (mode) {
                        AskScopeMode.CURRENT_PAGE -> if (tr) "Sayfa ${state.currentPageIndex + 1}" else "Page ${state.currentPageIndex + 1}"
                        AskScopeMode.SELECTED_PASSAGE -> if (tr) "Seçili Parça" else "Selection"
                        AskScopeMode.CURRENT_DOCUMENT -> if (tr) "Bu PDF" else "This PDF"
                        AskScopeMode.ALL_DOCUMENTS -> if (tr) "Tüm PDF'ler" else "All PDFs"
                        AskScopeMode.RESEARCH_NOTES -> if (tr) "Notlar" else "Notes"
                    }
                    FilterChip(
                        selected = state.scopeMode == mode,
                        onClick = { viewModel.selectScopeMode(mode) },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }

            // Grounding mode selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AnswerGroundingMode.entries.forEach { mode ->
                    val label = when (mode) {
                        AnswerGroundingMode.SOURCE_GROUNDED -> if (tr) "Kaynak Tabanlı" else "Source-Grounded"
                        AnswerGroundingMode.MIXED_WITH_EXPLICIT_LABELS -> if (tr) "Karma (Etiketli)" else "Mixed (Labeled)"
                        AnswerGroundingMode.GENERAL_EXPLANATION -> if (tr) "Genel Açıklama" else "General"
                    }
                    FilterChip(
                        selected = state.groundingMode == mode,
                        onClick = { viewModel.selectGroundingMode(mode) },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }

            // Index / Embeddings / Hierarchical Summary strip
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val idxText = state.indexStatus?.let { st ->
                            if (tr) "Dizin: ${st.indexedPages}/${st.totalPages} s. (${st.chunkCount} parça)"
                            else "Index: ${st.indexedPages}/${st.totalPages} p. (${st.chunkCount} chunks)"
                        } ?: if (tr) "Henüz yerel dizinlenmedi" else "Not locally indexed yet"
                        Text(
                            text = idxText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(
                            onClick = viewModel::indexCurrentDocumentLocally,
                            enabled = !state.isIndexing && state.documentId.isNotBlank(),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (tr) "Dizinle" else "Index", style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(
                            onClick = viewModel::requestBuildEmbeddings,
                            enabled = !state.isEmbedding && state.documentId.isNotBlank(),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Icon(Icons.Default.Hub, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (tr) "Vektör" else "Embed", style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(
                            onClick = { viewModel.requestHierarchicalSummary(if (tr) SummaryOutputStyle.TURKISH else SummaryOutputStyle.ACADEMIC) },
                            enabled = !state.hierarchicalSummaryLoading && state.documentId.isNotBlank() && !state.isProviderDisabled,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Icon(Icons.Default.Summarize, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (tr) "Özet" else "Summary", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (state.isIndexing || state.hierarchicalSummaryLoading) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    liveRegion = LiveRegionMode.Polite
                                    contentDescription = if (state.isIndexing) {
                                        if (tr) "Belge yerel olarak dizinleniyor" else "Indexing document locally"
                                    } else {
                                        if (tr) "Belge özeti hazırlanıyor" else "Generating document summary"
                                    }
                                },
                        )
                    }
                    state.embeddingProgress?.let { (done, total) ->
                        val frac = if (total > 0) done.toFloat() / total.toFloat() else 0f
                        LinearProgressIndicator(
                            progress = { frac },
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    liveRegion = LiveRegionMode.Polite
                                    contentDescription = if (tr) "Vektör dizinleme: $done / $total" else "Embedding progress: $done of $total"
                                },
                        )
                    }
                }
            }

            // Hierarchical summary card if available
            state.hierarchicalSummary?.let { summary ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .padding(10.dp)
                            .heightIn(max = 160.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (tr) "Bölüm Tabanlı Belge Özeti" else "Hierarchical Document Summary",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = {
                                    pendingFlagTarget = AiContentReportTarget(
                                        surface = "HierarchicalSummary",
                                        providerId = state.activeProviderLabel.ifBlank { "unknown" },
                                        modelId = summary.modelId,
                                    )
                                },
                            ) {
                                Icon(Icons.Outlined.Flag, contentDescription = strings.aiReport.flagButtonDesc, modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = viewModel::clearHierarchicalSummary) {
                                Icon(Icons.Default.Close, contentDescription = strings.common.close, modifier = Modifier.size(18.dp))
                            }
                        }
                        SelectionContainer {
                            Text(summary.finalSynthesis, style = MaterialTheme.typography.bodySmall)
                        }
                        if (summary.citations.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                summary.citations.forEach { cite ->
                                    CitationChip(
                                        citation = cite,
                                        onClick = { viewModel.onCitationClicked(cite, onNavigateToCitation) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Conversation stream
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (state.messages.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = if (tr) {
                                "Belgeye dayalı sorular sorun. Yanıtlar yalnızca bulunan [S#] kaynak pasajlarından üretilir ve tıklanabilir alıntılar içerir."
                            } else {
                                "Ask source-grounded questions. Answers cite retrieved [S#] passages with clickable jump-to-page navigation."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (state.isProviderDisabled) {
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(onClick = onOpenAiSettings) {
                                Text(strings.reader.openAiSettings)
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        items(state.messages, key = { it.id }) { item ->
                            AskConversationCard(
                                item = item,
                                tr = tr,
                                canRetry = !state.isStreaming,
                                onRetry = { viewModel.retryMessage(item) },
                                onCitationClick = { cite -> viewModel.onCitationClicked(cite, onNavigateToCitation) },
                                onSaveAsNote = { viewModel.requestSaveAnswerAsNote(item) },
                                onFlagOutput = { modelId ->
                                    pendingFlagTarget = AiContentReportTarget(
                                        surface = "AskPdfPanel",
                                        providerId = state.activeProviderLabel.ifBlank { "unknown" },
                                        modelId = modelId,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            HorizontalDivider()

            // Question input bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedTextField(
                    value = state.questionInput,
                    onValueChange = viewModel::onQuestionInputChange,
                    placeholder = {
                        Text(
                            if (tr) "Bu PDF hakkında kaynaklı soru sor…" else "Ask a source-grounded question…",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                    modifier = Modifier.weight(1f),
                    maxLines = 3,
                    textStyle = MaterialTheme.typography.bodyMedium,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (state.questionInput.isNotBlank() && !state.isProviderDisabled && !state.isStreaming) {
                                viewModel.submitQuestion()
                            }
                        },
                    ),
                )
                if (state.isStreaming) {
                    IconButton(onClick = viewModel::cancelStreaming) {
                        Icon(Icons.Default.Stop, contentDescription = if (tr) "Durdur" else "Stop", tint = MaterialTheme.colorScheme.error)
                    }
                } else {
                    IconButton(
                        onClick = { viewModel.submitQuestion() },
                        enabled = state.questionInput.isNotBlank() && !state.isProviderDisabled,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = if (tr) "Gönder" else "Send")
                    }
                }
            }
        }
    }

    // Explicit Consent Dialog before sending passages to a remote provider
    state.pendingConsent?.let { consent ->
        AlertDialog(
            onDismissRequest = viewModel::dismissPendingAskConsent,
            title = { Text(if (tr) "Harici AI Onayı" else "Confirm Remote AI Request") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        if (tr) "Sağlayıcı: ${consent.providerName} (${consent.modelId ?: "oto"})"
                        else "Provider: ${consent.providerName} (${consent.modelId ?: "auto"})",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Text(
                        if (tr) "Kapsam: ${consent.scopeDescription}" else "Scope: ${consent.scopeDescription}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        if (tr) "Yalnızca sorgunuzla eşleşen pasajlar gönderilir; tüm PDF sessizce yüklenmez."
                        else "Only retrieved matching passages are sent; full PDFs are never silently uploaded.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(onClick = viewModel::confirmPendingAskConsent) {
                    Text(if (tr) "Gönder" else "Send")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissPendingAskConsent) {
                    Text(strings.common.cancel)
                }
            },
        )
    }

    // Remote bulk embedding authorization dialog
    if (state.showRemoteEmbeddingConsent) {
        AlertDialog(
            onDismissRequest = viewModel::dismissRemoteEmbeddingConsent,
            title = { Text(if (tr) "Uzak Vektör Dizinleme Onayı" else "Confirm Remote Embedding") },
            text = {
                Text(
                    if (tr) "Bu belgenin parçaları anlamsal vektör oluşturmak için seçili uzak sağlayıcıya gönderilecek. Devam etmek istiyor musunuz?"
                    else "Chunks from this document will be sent to your configured remote embedding provider. Proceed?",
                )
            },
            confirmButton = {
                Button(onClick = viewModel::confirmRemoteEmbeddingConsent) {
                    Text(if (tr) "Onayla ve Oluştur" else "Approve & Embed")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissRemoteEmbeddingConsent) {
                    Text(strings.common.cancel)
                }
            },
        )
    }

    // Hierarchical summary remote consent dialog
    if (state.pendingSummaryConsent) {
        AlertDialog(
            onDismissRequest = viewModel::dismissHierarchicalSummaryConsent,
            title = { Text(if (tr) "Belge Özeti Onayı" else "Confirm Hierarchical Summary") },
            text = {
                Text(
                    if (tr) "Belgenin bölüm pasajları hiyerarşik özetleme için seçili AI sağlayıcısına gönderilecek."
                    else "Bounded section passages from this document will be sent to your configured AI provider for hierarchical summarization.",
                )
            },
            confirmButton = {
                Button(onClick = { viewModel.confirmHierarchicalSummaryConsent(if (tr) SummaryOutputStyle.TURKISH else SummaryOutputStyle.ACADEMIC) }) {
                    Text(if (tr) "Özetle" else "Summarize")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissHierarchicalSummaryConsent) {
                    Text(strings.common.cancel)
                }
            },
        )
    }

    // Deleted / unavailable cited page preserved-quote warning dialog
    state.unavailableCitationWarning?.let { warning ->
        AlertDialog(
            onDismissRequest = viewModel::dismissUnavailableCitationWarning,
            title = { Text(if (tr) "Kaynak Sayfa Değişti veya Silindi" else "Cited Page Unavailable") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(warning.warning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = "“${warning.preservedQuote.take(400)}”",
                            style = MaterialTheme.typography.bodySmall,
                            fontStyle = FontStyle.Italic,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::dismissUnavailableCitationWarning) {
                    Text(strings.common.close)
                }
            },
        )
    }

    // Preview-before-save dialog for AI Research Notes (never silently overwrites user notes)
    state.pendingSavePreview?.let { preview ->
        var title by remember(preview) { mutableStateOf(preview.title) }
        var body by remember(preview) { mutableStateOf(preview.body) }
        AlertDialog(
            onDismissRequest = viewModel::dismissSaveNotePreview,
            title = { Text(if (tr) "AI Araştırma Notu Olarak Kaydet" else "Save as AI Research Note") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (tr) "Kaynak: AI üretimi (${preview.provenance}). Mevcut kullanıcı notlarının üzerine yazılmaz."
                        else "Provenance: AI-generated (${preview.provenance}). Existing user notes are never overwritten.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text(if (tr) "Başlık" else "Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        label = { Text(if (tr) "İçerik" else "Content") },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.confirmSaveNotePreview(title, body) }) {
                    Text(if (tr) "Kaydet" else "Save")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissSaveNotePreview) {
                    Text(strings.common.cancel)
                }
            },
        )
    }

    pendingFlagTarget?.let { target ->
        AiContentReportDialog(
            target = target,
            onDismiss = { pendingFlagTarget = null },
            onCompleted = { msg, _ ->
                pendingFlagTarget = null
                panelScope.launch { snackbarHostState.showSnackbar(msg) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AskConversationCard(
    item: AskConversationItem,
    tr: Boolean,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onCitationClick: (SourceCitation) -> Unit,
    onSaveAsNote: () -> Unit,
    onFlagOutput: (modelId: String) -> Unit = {},
) {
    val strings = LocalAppStrings.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = item.question,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            if (item.isStreaming) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Text(
                        text = if (tr) "Kaynaklı yanıt akışı…" else "Streaming grounded answer…",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (item.streamingText.isNotBlank()) {
                    Text(item.streamingText, style = MaterialTheme.typography.bodySmall)
                }
            }

            item.error?.let { err ->
                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = onRetry,
                        enabled = canRetry,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (tr) "Tekrar Dene" else "Retry", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            item.answer?.let { ans ->
                // Verification status & provenance strip
                val (badgeColor, badgeText) = when (ans.overallStatus) {
                    ClaimEvidenceStatus.SUPPORTED -> MaterialTheme.colorScheme.primaryContainer to
                        (if (tr) "Kanıtla Doğrulandı" else "Evidence Supported")
                    ClaimEvidenceStatus.PARTIALLY_SUPPORTED -> MaterialTheme.colorScheme.secondaryContainer to
                        (if (tr) "Kısmen Desteklendi" else "Partially Supported")
                    ClaimEvidenceStatus.INSUFFICIENT_EVIDENCE -> MaterialTheme.colorScheme.errorContainer to
                        (if (tr) "Yetersiz Kanıt" else "Insufficient Evidence")
                    ClaimEvidenceStatus.UNVERIFIED -> MaterialTheme.colorScheme.surfaceContainerHighest to
                        (if (tr) "Doğrulanmadı" else "Unverified")
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(shape = RoundedCornerShape(6.dp), color = badgeColor) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = if (ans.overallStatus == ClaimEvidenceStatus.INSUFFICIENT_EVIDENCE) Icons.Default.Warning else Icons.Default.Verified,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(badgeText, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Text(
                        text = buildString {
                            append(ans.modelId)
                            append(" · ${ans.latencyMillis}ms")
                            ans.timeToFirstTokenMillis?.let { append(" (TTFT ${it}ms)") }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                SelectionContainer {
                    Text(ans.answerText, style = MaterialTheme.typography.bodySmall)
                }

                ans.insufficientEvidenceNotice
                    ?.takeIf { it.isNotBlank() && it.trim() != ans.answerText.trim() }
                    ?.let { notice ->
                        Text(
                            text = notice,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                if (ans.citations.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ans.citations.forEach { cite ->
                            CitationChip(citation = cite, onClick = { onCitationClick(cite) })
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { onFlagOutput(ans.modelId) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(Icons.Outlined.Flag, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.aiReport.flagButtonLabel, style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(
                        onClick = onSaveAsNote,
                        enabled = !item.savedAsNote,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (item.savedAsNote) {
                                if (tr) "Kaydedildi" else "Saved"
                            } else {
                                if (tr) "Not Olarak Kaydet" else "Save as AI Note"
                            },
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CitationChip(
    citation: SourceCitation,
    onClick: () -> Unit,
) {
    AssistChip(
        onClick = onClick,
        label = {
            Text(
                text = "[${citation.citationId}] p.${citation.pageIndex + 1}",
                style = MaterialTheme.typography.labelSmall,
            )
        },
    )
}
