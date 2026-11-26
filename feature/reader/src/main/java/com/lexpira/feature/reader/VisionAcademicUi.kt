package com.lexpira.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lexpira.core.ai.domain.research.SocraticReadingMode
import com.lexpira.core.ai.domain.research.VisionAcademicResult
import com.lexpira.core.ai.domain.research.VisionAcademicTask
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.designsystem.AiContentReportTarget
import com.lexpira.core.designsystem.LocalAppStrings

/**
 * Mandatory visual preview & explicit consent dialog + result sheet for BYOK Vision Intelligence
 * (Equation -> LaTeX, Table -> Markdown/CSV, Figure Explanation).
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun VisionAcademicHost(
    state: ReaderAiV2ViewModel.VisionUiState,
    onSelectTask: (VisionAcademicTask) -> Unit,
    onHintChange: (String) -> Unit,
    onConfirmSend: () -> Unit,
    onDismiss: () -> Unit,
    onCopy: (String) -> Unit,
    onSaveAsResearchNote: (VisionAcademicResult, Int) -> Unit,
    onSendToMatrix: (VisionAcademicResult, Int) -> Unit,
    onCreateFormulaCard: (VisionAcademicResult, Int) -> Unit,
    onFlagOutput: ((AiContentReportTarget) -> Unit)? = null,
) {
    val strings = LocalAppStrings.current
    val tr = strings.language == AppLanguage.TURKISH

    when (state) {
        ReaderAiV2ViewModel.VisionUiState.Hidden -> Unit

        is ReaderAiV2ViewModel.VisionUiState.ConsentPreview -> {
            val sizeKb = (state.attachment.bytes.size / 1024).coerceAtLeast(1)
            AlertDialog(
                onDismissRequest = onDismiss,
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(if (tr) "Görsel AI Analiz Onayı" else "Confirm Vision AI Analysis")
                    }
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = if (tr) {
                                "Aşağıdaki kırpılmış görüntü ($sizeKb KB, ${state.attachment.mimeType}) yalnızca doğrulanmış görsel (Vision) modeline gönderilecektir:"
                            } else {
                                "The exact cropped image below ($sizeKb KB, ${state.attachment.mimeType}) will be sent ONLY to a verified Vision model:"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!state.previewBitmap.isRecycled) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Image(
                                    bitmap = state.previewBitmap.asImageBitmap(),
                                    contentDescription = if (tr) "Kırpılmış önizleme" else "Cropped image preview",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 90.dp, max = 210.dp)
                                        .padding(6.dp),
                                )
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            VisionAcademicTask.entries.forEach { task ->
                                val label = when (task) {
                                    VisionAcademicTask.EQUATION_TO_LATEX -> if (tr) "Denklem → LaTeX" else "Equation → LaTeX"
                                    VisionAcademicTask.TABLE_TO_MARKDOWN_CSV -> if (tr) "Tablo → MD / CSV" else "Table → MD / CSV"
                                    VisionAcademicTask.FIGURE_EXPLANATION -> if (tr) "Şekil Açıklaması" else "Explain Figure"
                                }
                                FilterChip(
                                    selected = state.selectedTask == task,
                                    onClick = { onSelectTask(task) },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }
                        OutlinedTextField(
                            value = state.userHint,
                            onValueChange = onHintChange,
                            label = { Text(if (tr) "İsteğe bağlı ipucu / soru" else "Optional hint / focus") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = onConfirmSend) {
                        Text(if (tr) "Görüntüyü Analiz Et" else "Analyze Image")
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) {
                        Text(strings.common.cancel)
                    }
                },
            )
        }

        is ReaderAiV2ViewModel.VisionUiState.Loading -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(if (tr) "Görsel Analiz Ediliyor…" else "Analyzing Cropped Region…") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = if (tr) "Doğrulanmış görsel modelden yanıt bekleniyor." else "Waiting for verified vision model response.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
                },
            )
        }

        is ReaderAiV2ViewModel.VisionUiState.Error -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(if (tr) "Görsel Analiz Kullanılamıyor" else "Vision Analysis Unavailable") },
                text = { Text(state.message, color = MaterialTheme.colorScheme.error) },
                confirmButton = {
                    TextButton(onClick = onDismiss) { Text(strings.common.close) }
                },
            )
        }

        is ReaderAiV2ViewModel.VisionUiState.Ready -> {
            val res = state.result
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Functions, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = when (res.task) {
                                    VisionAcademicTask.EQUATION_TO_LATEX -> if (tr) "Denklem (LaTeX)" else "Equation (LaTeX)"
                                    VisionAcademicTask.TABLE_TO_MARKDOWN_CSV -> if (tr) "Tablo (Markdown / CSV)" else "Table (Markdown / CSV)"
                                    VisionAcademicTask.FIGURE_EXPLANATION -> if (tr) "Şekil Açıklaması" else "Figure Explanation"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${res.providerId}/${res.modelId} · ${res.latencyMillis}ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = strings.common.close)
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        SelectionContainer {
                            Text(
                                text = res.content,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(onClick = { onCopy(res.latexFormula ?: res.content) }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.common.copy)
                        }
                        FilledTonalButton(onClick = { onSaveAsResearchNote(res, state.pageIndex) }) {
                            Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (tr) "Not Olarak Kaydet" else "Save as AI Note")
                        }
                        OutlinedButton(onClick = { onSendToMatrix(res, state.pageIndex) }) {
                            Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (tr) "Matrise Gönder" else "Send to Matrix")
                        }
                        OutlinedButton(onClick = { onCreateFormulaCard(res, state.pageIndex) }) {
                            Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (tr) "Formül Kartı Oluştur" else "Formula Card")
                        }
                        if (onFlagOutput != null) {
                            TextButton(
                                onClick = {
                                    onFlagOutput(
                                        AiContentReportTarget(
                                            surface = "VisionAcademic:${res.task.name}",
                                            providerId = res.providerId,
                                            modelId = res.modelId,
                                        ),
                                    )
                                },
                            ) {
                                Icon(Icons.Outlined.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(strings.aiReport.flagButtonLabel)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Socratic Academic Reading Assistant bottom sheet:
 * - Shows active `document_metadata.domainHint` badge.
 * - Supports Socratic questions, Methodological limitations, and level adaptations.
 * - Streams progressively via SSE / NDJSON with cancel and 1-tap Save as AI Research Note.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SocraticReadingSheet(
    state: ReaderAiV2ViewModel.SocraticUiState,
    onSelectMode: (SocraticReadingMode) -> Unit,
    onConfirmSend: () -> Unit,
    onCancelStream: () -> Unit,
    onSaveAsResearchNote: (title: String, body: String, provenance: String) -> Unit,
    onDismiss: () -> Unit,
    onFlagOutput: ((AiContentReportTarget) -> Unit)? = null,
) {
    if (!state.visible) return
    val strings = LocalAppStrings.current
    val tr = strings.language == AppLanguage.TURKISH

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Psychology, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (tr) "Sokratik Okuma Asistanı" else "Socratic Reading Assistant",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    state.domainHint?.let { domain ->
                        Text(
                            text = if (tr) "Alan: $domain" else "Discipline: $domain",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = strings.common.close)
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SocraticReadingMode.entries.forEach { mode ->
                    val label = when (mode) {
                        SocraticReadingMode.SOCRATIC_QUESTIONS -> if (tr) "Sokratik Sorular" else "Socratic Questions"
                        SocraticReadingMode.METHODOLOGICAL_LIMITATIONS -> if (tr) "Metodolojik Eleştiri" else "Methodology Critique"
                        SocraticReadingMode.LEVEL_UNDERGRADUATE -> if (tr) "Lisans" else "Undergraduate"
                        SocraticReadingMode.LEVEL_GRADUATE -> if (tr) "Lisansüstü" else "Graduate"
                        SocraticReadingMode.LEVEL_INTERDISCIPLINARY -> if (tr) "Disiplinlerarası" else "Interdisciplinary"
                    }
                    FilterChip(
                        selected = state.mode == mode,
                        onClick = { onSelectMode(mode) },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }

            if (state.requiresConsent) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (tr) "Seçili pasaj (${state.passageText.length} karakter) Sokratik analiz için seçili AI sağlayıcısına gönderilecektir."
                            else "The selected passage (${state.passageText.length} chars) will be sent to your configured AI provider.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onConfirmSend) {
                                Text(if (tr) "Analizi Başlat" else "Run Analysis")
                            }
                            TextButton(onClick = onDismiss) {
                                Text(strings.common.cancel)
                            }
                        }
                    }
                }
            } else {
                if (state.isStreaming) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = if (tr) "Yanıt akışı…" else "Streaming analysis…",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onCancelStream) {
                            Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (tr) "Durdur" else "Stop")
                        }
                    }
                }
                state.error?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                if (state.streamedText.isNotBlank()) {
                    HorizontalDivider()
                    SelectionContainer {
                        Text(state.streamedText, style = MaterialTheme.typography.bodyMedium)
                    }
                    state.providerLabel?.let { prov ->
                        Text(
                            text = "$prov${state.latencyMillis?.let { " · ${it}ms" }.orEmpty()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!state.isStreaming) {
                        Spacer(Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Button(
                                onClick = {
                                    onSaveAsResearchNote(
                                        if (tr) "Sokratik Not · ${state.mode.name}" else "Socratic Note · ${state.mode.name}",
                                        state.streamedText,
                                        state.providerLabel ?: "ai",
                                    )
                                },
                            ) {
                                Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (tr) "AI Araştırma Notu Olarak Kaydet" else "Save as AI Research Note")
                            }
                            if (onFlagOutput != null) {
                                TextButton(
                                    onClick = {
                                        onFlagOutput(
                                            AiContentReportTarget(
                                                surface = "SocraticReading:${state.mode.name}",
                                                providerId = state.providerLabel ?: "unknown",
                                                modelId = state.providerLabel ?: "unknown",
                                            ),
                                        )
                                    },
                                ) {
                                    Icon(Icons.Outlined.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(strings.aiReport.flagButtonLabel)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
