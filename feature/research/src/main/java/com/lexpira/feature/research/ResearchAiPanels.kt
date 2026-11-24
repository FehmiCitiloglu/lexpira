package com.lexpira.feature.research

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.lexpira.core.ai.domain.rag.RelatedNoteMethod
import com.lexpira.core.ai.domain.rag.RelatedNoteSuggestion
import com.lexpira.core.ai.domain.research.ComparisonDimension
import com.lexpira.core.ai.domain.research.ConceptWithOccurrences
import com.lexpira.core.ai.domain.research.DocumentComparisonReport
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.RelationType
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.pdf.rag.PdfFullTextSearchHit

@Composable
internal fun PdfSearchHitCard(
    hit: PdfFullTextSearchHit,
    onClick: () -> Unit,
) {
    val highlightColor = MaterialTheme.colorScheme.tertiaryContainer
    val snippetAnnotated = buildAnnotatedString {
        for (segment in SnippetHighlight.segments(hit.snippet, hit.matchRanges)) {
            if (segment.isMatch) {
                withStyle(SpanStyle(background = highlightColor, fontWeight = FontWeight.SemiBold)) {
                    append(segment.text)
                }
            } else {
                append(segment.text)
            }
        }
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = hit.documentTitle,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text(
                        text = displayPage(hit.pageIndex),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                text = snippetAnnotated,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RelatedNotesSection(
    suggestions: List<RelatedNoteSuggestion>,
    onOpenNote: (AnnotationId) -> Unit,
    onLinkNote: (AnnotationId, RelationType) -> Unit,
) {
    val tr = LocalAppStrings.current.language == AppLanguage.TURKISH
    Text(
        text = if (tr) "İlgili Not Önerileri (Çevrimdışı / Hibrit)" else "Related Note Suggestions (Offline / Hybrid)",
        style = MaterialTheme.typography.titleSmall,
    )
    if (suggestions.isEmpty()) {
        Text(
            text = if (tr) "Henüz benzer not bulunamadı." else "No related notes discovered yet.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (item in suggestions) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenNote(AnnotationId(item.annotationId)) },
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val modeLabel = when (item.method) {
                            RelatedNoteMethod.OFFLINE_TFIDF_COSINE -> if (tr) "Yerel TF-IDF" else "Offline TF-IDF"
                            RelatedNoteMethod.HYBRID_TFIDF_AND_EMBEDDING -> if (tr) "Hibrit (Vektör + TF-IDF)" else "Hybrid (Vector + TF-IDF)"
                        }
                        val termsHint = item.sharedTerms.take(3).joinToString(", ")
                        Text(
                            text = if (termsHint.isNotBlank()) "$modeLabel · $termsHint" else modeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = { onLinkNote(AnnotationId(item.annotationId), RelationType.RELATED_TO) }) {
                        Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (tr) "Bağla" else "Link", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ResearchConceptsSheet(
    concepts: List<ConceptWithOccurrences>,
    documents: List<BundleDocument>,
    extracting: Boolean,
    onExtractLocal: (documentId: String) -> Unit,
    onExtractWithAi: (documentId: String) -> Unit,
    onConfirmConcept: (conceptId: String) -> Unit,
    onRejectConcept: (conceptId: String) -> Unit,
    onNavigateToSource: (documentId: String, pageIndex: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val tr = strings.language == AppLanguage.TURKISH
    var selectedDocId by remember(documents) { mutableStateOf(documents.firstOrNull()?.documentId?.value.orEmpty()) }
    var pendingAiDocId by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Psychology, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (tr) "Araştırma Kavramları (Kaynak Destekli)" else "Research Concepts (Source-Backed)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = strings.common.close)
                }
            }

            if (documents.isNotEmpty()) {
                Text(
                    text = if (tr) "Belgeden kavram çıkar:" else "Extract concepts from document:",
                    style = MaterialTheme.typography.labelMedium,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    documents.take(12).forEach { doc ->
                        FilterChip(
                            selected = selectedDocId == doc.documentId.value,
                            onClick = { selectedDocId = doc.documentId.value },
                            label = {
                                Text(
                                    doc.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { if (selectedDocId.isNotBlank()) onExtractLocal(selectedDocId) },
                        enabled = !extracting && selectedDocId.isNotBlank(),
                    ) {
                        Text(if (tr) "Yerel Çıkar (Çevrimdışı)" else "Extract Locally (Offline)")
                    }
                    Button(
                        onClick = { if (selectedDocId.isNotBlank()) pendingAiDocId = selectedDocId },
                        enabled = !extracting && selectedDocId.isNotBlank(),
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (tr) "AI ile Çıkar" else "Extract with AI")
                    }
                }
            }

            if (extracting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            HorizontalDivider()

            if (concepts.isEmpty()) {
                Text(
                    text = if (tr) "Henüz kavram çıkarılmadı. Önce bir PDF'i dizinleyin ve yukarıdan çıkarın."
                    else "No concepts extracted yet. Index a PDF and extract concepts above.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                concepts.forEach { item ->
                    val concept = item.concept
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = concept.canonicalName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = when (concept.reviewStatus) {
                                        "CONFIRMED" -> MaterialTheme.colorScheme.primaryContainer
                                        "REJECTED" -> MaterialTheme.colorScheme.errorContainer
                                        else -> MaterialTheme.colorScheme.secondaryContainer
                                    },
                                ) {
                                    Text(
                                        text = concept.reviewStatus,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            concept.description?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                text = "${concept.extractionMethod}${concept.modelProvenance?.let { " · $it" }.orEmpty()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (item.occurrences.isNotEmpty()) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    item.occurrences.take(5).forEach { occ ->
                                        AssistChip(
                                            onClick = {
                                                occ.documentId?.let { docId ->
                                                    onDismiss()
                                                    onNavigateToSource(docId, occ.pageIndex.coerceAtLeast(0))
                                                }
                                            },
                                            label = {
                                                Text(
                                                    "${occ.relationType} · p.${occ.pageIndex + 1}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                            if (concept.reviewStatus != "CONFIRMED") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { onConfirmConcept(concept.conceptId) }) {
                                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (tr) "Onayla" else "Confirm")
                                    }
                                    TextButton(onClick = { onRejectConcept(concept.conceptId) }) {
                                        Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (tr) "Reddet" else "Reject")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingAiDocId?.let { docId ->
        AlertDialog(
            onDismissRequest = { pendingAiDocId = null },
            title = { Text(if (tr) "AI Kavram Çıkarma Onayı" else "Confirm AI Concept Extraction") },
            text = {
                Text(
                    if (tr) "Seçili belgeden örnek pasajlar kavram çıkarımı için yapılandırılmış AI sağlayıcısına gönderilecektir. Çıkarılan kavramlar 'UNREVIEWED' olarak işaretlenir."
                    else "Sample indexed passages from this document will be sent to your configured AI provider. Extracted concepts are marked UNREVIEWED until you confirm them.",
                )
            },
            confirmButton = {
                Button(onClick = {
                    val target = docId
                    pendingAiDocId = null
                    onExtractWithAi(target)
                }) {
                    Text(if (tr) "Çıkar" else "Extract")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingAiDocId = null }) {
                    Text(strings.common.cancel)
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun DocumentComparisonSheet(
    documents: List<BundleDocument>,
    selectedDocumentIds: Set<String>,
    loading: Boolean,
    report: DocumentComparisonReport?,
    error: String?,
    onToggleDocument: (String) -> Unit,
    onRunComparison: () -> Unit,
    onClearReport: () -> Unit,
    onNavigateToSource: (documentId: String, pageIndex: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val tr = strings.language == AppLanguage.TURKISH
    var showConsent by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CompareArrows, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (tr) "Çoklu Belge Karşılaştırma" else "Multi-Document Comparison",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = strings.common.close)
                }
            }

            if (report == null) {
                Text(
                    text = if (tr) "8 akademik boyutta karşılaştırmak için en az 2 belge seçin (kanıtlanmayan alanlar 'Belirtilmedi' olarak raporlanır):"
                    else "Select at least 2 documents to compare across 8 academic dimensions (absent fields are honestly marked 'Not established'):",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    documents.forEach { doc ->
                        val checked = doc.documentId.value in selectedDocumentIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleDocument(doc.documentId.value) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = { onToggleDocument(doc.documentId.value) })
                            Text(
                                text = doc.title,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                if (loading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Button(
                    onClick = { showConsent = true },
                    enabled = selectedDocumentIds.size >= 2 && !loading,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (tr) "Seçilen ${selectedDocumentIds.size} Belgeyi Karşılaştır"
                        else "Compare ${selectedDocumentIds.size} Selected Documents",
                    )
                }
            } else {
                Text(
                    text = "${report.providerId}/${report.modelId} · ${report.latencyMillis}ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (report.synthesisNotes.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = report.synthesisNotes,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                val citationsById = remember(report.citations) { report.citations.associateBy { it.citationId } }
                ComparisonDimension.entries.forEach { dim ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (tr) dim.labelTr else dim.labelEn,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            report.documentIds.forEach { docId ->
                                val docTitle = report.documentTitles[docId] ?: docId
                                val cell = report.cells[docId to dim]
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(docTitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = cell?.value ?: "Not established in retrieved passages",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontStyle = if (cell?.established == true) FontStyle.Normal else FontStyle.Italic,
                                        color = if (cell?.established == true) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                    val cIds = cell?.citationIds.orEmpty()
                                    if (cIds.isNotEmpty()) {
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            cIds.forEach { cid ->
                                                val cite = citationsById[cid]
                                                if (cite != null && cite.documentId != null) {
                                                    AssistChip(
                                                        onClick = {
                                                            onDismiss()
                                                            onNavigateToSource(cite.documentId!!, cite.pageIndex)
                                                        },
                                                        label = { Text("[$cid] p.${cite.pageIndex + 1}", style = MaterialTheme.typography.labelSmall) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = onClearReport, modifier = Modifier.fillMaxWidth()) {
                    Text(if (tr) "Yeni Karşılaştırma" else "New Comparison")
                }
            }
        }
    }

    if (showConsent) {
        AlertDialog(
            onDismissRequest = { showConsent = false },
            title = { Text(if (tr) "Karşılaştırma Onayı" else "Confirm Document Comparison") },
            text = {
                Text(
                    if (tr) "Seçilen ${selectedDocumentIds.size} belgeden yalnızca sorguyla eşleşen dizinlenmiş pasajlar yapılandırılmış AI sağlayıcısına gönderilecektir."
                    else "Only retrieved indexed passages from the ${selectedDocumentIds.size} selected documents will be sent to your configured AI provider.",
                )
            },
            confirmButton = {
                Button(onClick = {
                    showConsent = false
                    onRunComparison()
                }) {
                    Text(if (tr) "Onayla ve Karşılaştır" else "Approve & Compare")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConsent = false }) {
                    Text(strings.common.cancel)
                }
            },
        )
    }
}
