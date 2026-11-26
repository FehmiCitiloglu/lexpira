package com.lexpira.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.dictionary.language.OcrWord

/**
 * Modal bottom sheet displaying on-device ML Kit OCR controls and results for a lasso-selected
 * region, supporting editing, copying, AI explanation, summarization, research note capture,
 * and word-by-word dictionary lookup.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun RegionOcrSheet(
    state: ReaderViewModel.RegionOcrUi,
    onEnableMlKit: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onCopy: (String) -> Unit,
    onExplain: (String) -> Unit,
    onSummarize: (String) -> Unit,
    onSaveNote: (String) -> Unit,
    onWordClick: (OcrWord) -> Unit,
    onTranslate: ((String) -> Unit)? = null,
    onClipFigureToNote: ((String) -> Unit)? = null,
    onCreateStudyCard: ((String) -> Unit)? = null,
    onCreateImageOcclusion: (() -> Unit)? = null,
    onAnalyzeWithVision: (() -> Unit)? = null,
    onSocraticRead: ((String) -> Unit)? = null,
) {
    if (state is ReaderViewModel.RegionOcrUi.Hidden) return
    val strings = LocalAppStrings.current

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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.DocumentScanner,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = strings.reader.regionOcrTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = strings.common.close)
                }
            }

            when (state) {
                is ReaderViewModel.RegionOcrUi.Hidden -> Unit

                is ReaderViewModel.RegionOcrUi.ConsentRequired -> {
                    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = strings.vocabulary.googleToolsDialogTitle,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            )
                            Text(
                                text = strings.vocabulary.googleToolsDialogBody,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(
                                onClick = {
                                    runCatching { uriHandler.openUri("https://developers.google.com/ml-kit/terms#privacy") }
                                },
                            ) {
                                Text(strings.vocabulary.googlePrivacyLink)
                            }
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(onClick = onEnableMlKit) {
                            Icon(Icons.Default.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.vocabulary.agreeEnable)
                        }
                        OutlinedButton(onClick = onDismiss) {
                            Text(strings.vocabulary.keepDisabled)
                        }
                    }
                }

                is ReaderViewModel.RegionOcrUi.Loading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Text(
                            text = strings.reader.regionOcrRecognizing,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                is ReaderViewModel.RegionOcrUi.Empty -> {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (onAnalyzeWithVision != null) {
                            FilledTonalButton(onClick = onAnalyzeWithVision) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH) {
                                        "Görsel AI (LaTeX / Tablo)"
                                    } else {
                                        "Vision AI (LaTeX / Table)"
                                    },
                                )
                            }
                        }
                        if (onClipFigureToNote != null) {
                            FilledTonalButton(onClick = { onClipFigureToNote("") }) {
                                Icon(Icons.Default.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.research.workspace2.clipFigureToNoteBtn)
                            }
                        }
                        if (onCreateImageOcclusion != null) {
                            FilledTonalButton(onClick = onCreateImageOcclusion) {
                                Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.learning.ecosystem.openImageOcclusionBtn)
                            }
                        }
                        OutlinedButton(onClick = onRetry) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.reader.regionOcrRetry)
                        }
                        TextButton(onClick = onDismiss) {
                            Text(strings.common.close)
                        }
                    }
                }

                is ReaderViewModel.RegionOcrUi.Ready -> {
                    var editableText by remember(state.region, state.result) {
                        mutableStateOf(state.result.text)
                    }
                    if (state.fromInkFallback) {
                        Text(
                            text = strings.reader.regionOcrInkSourceHint,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    OutlinedTextField(
                        value = editableText,
                        onValueChange = { editableText = it },
                        label = { Text(strings.reader.regionOcrTextFieldLabel) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 8,
                    )

                    val cleanText = editableText.trim()
                    val hasText = cleanText.isNotEmpty()
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = { onCopy(cleanText) },
                            enabled = hasText,
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.common.copy)
                        }
                        if (onTranslate != null) {
                            FilledTonalButton(
                                onClick = { onTranslate(cleanText) },
                                enabled = hasText,
                            ) {
                                Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.reader.regionOcrTranslateBtn)
                            }
                        }
                        FilledTonalButton(
                            onClick = { onExplain(cleanText) },
                            enabled = hasText,
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.annotate.aiContextChip)
                        }
                        OutlinedButton(
                            onClick = { onSummarize(cleanText) },
                            enabled = hasText,
                        ) {
                            Icon(Icons.Default.Summarize, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.annotate.summaryChip)
                        }
                        OutlinedButton(
                            onClick = { onSaveNote(cleanText) },
                            enabled = hasText,
                        ) {
                            Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.reader.regionOcrSaveNote)
                        }
                        if (onAnalyzeWithVision != null) {
                            FilledTonalButton(onClick = onAnalyzeWithVision) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH) {
                                        "Görsel AI (LaTeX / Tablo)"
                                    } else {
                                        "Vision AI (LaTeX / Table)"
                                    },
                                )
                            }
                        }
                        if (onSocraticRead != null) {
                            OutlinedButton(
                                onClick = { onSocraticRead(cleanText) },
                                enabled = hasText,
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (strings.language == com.lexpira.core.common.preferences.AppLanguage.TURKISH) {
                                        "Sokratik"
                                    } else {
                                        "Socratic"
                                    },
                                )
                            }
                        }
                        if (onClipFigureToNote != null) {
                            FilledTonalButton(onClick = { onClipFigureToNote(cleanText) }) {
                                Icon(Icons.Default.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.research.workspace2.clipFigureToNoteBtn)
                            }
                        }
                        if (onCreateStudyCard != null) {
                            FilledTonalButton(
                                onClick = { onCreateStudyCard(cleanText) },
                                enabled = hasText,
                            ) {
                                Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.learning.ecosystem.createFsrsCardAction)
                            }
                        }
                        if (onCreateImageOcclusion != null) {
                            OutlinedButton(onClick = onCreateImageOcclusion) {
                                Icon(Icons.Default.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.learning.ecosystem.openImageOcclusionBtn)
                            }
                        }
                    }

                    val lookupWords = remember(state.result.words) {
                        state.result.words
                            .filter { w -> w.text.any(Char::isLetterOrDigit) }
                            .take(40)
                    }
                    if (lookupWords.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        HorizontalDivider()
                        Text(
                            text = strings.reader.regionOcrWordsSection,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            lookupWords.forEach { word ->
                                AssistChip(
                                    onClick = { onWordClick(word) },
                                    label = { Text(word.text) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
