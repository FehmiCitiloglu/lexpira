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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.ExtendedMarginPref
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.pdf.ExportPageRange
import com.lexpira.core.pdf.ExportPageRangeParser
import com.lexpira.core.pdf.UnifiedExportOptions
import com.lexpira.core.pdf.UnifiedInkExportMode

private enum class PageRangeMode { ALL, CURRENT, CUSTOM }

/**
 * Unified PDF export dialog letting the reader choose ink representation (vector / appearance
 * stamps / none), text highlights, underline/strikethrough approximations, extended virtual
 * margin expansion, and page range before picking a new SAF output destination.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UnifiedPdfExportDialog(
    pageCount: Int,
    currentPageIndex: Int,
    inkStrokeCount: Int,
    highlightCount: Int,
    approximationCount: Int,
    extendedMarginConfig: ExtendedMarginPref,
    hasMarginOverflowStrokes: Boolean,
    password: String?,
    onConfirm: (UnifiedExportOptions) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var inkMode by remember {
        mutableStateOf(
            if (inkStrokeCount > 0) UnifiedInkExportMode.APPEARANCE_STAMPS else UnifiedInkExportMode.NONE,
        )
    }
    var includeHighlights by remember { mutableStateOf(highlightCount > 0) }
    var includeApproximations by remember { mutableStateOf(approximationCount > 0) }
    var includeExtendedMargin by remember {
        mutableStateOf(extendedMarginConfig.isEnabled || hasMarginOverflowStrokes)
    }
    var rangeMode by remember { mutableStateOf(PageRangeMode.ALL) }
    var customRangeText by remember { mutableStateOf("1-${pageCount.coerceAtLeast(1)}") }

    val parsedCustomRange = remember(rangeMode, customRangeText, pageCount) {
        if (rangeMode == PageRangeMode.CUSTOM) {
            ExportPageRangeParser.parse(customRangeText, pageCount)
        } else {
            null
        }
    }
    val rangeError = (parsedCustomRange as? AppResult.Err)?.error?.let { err ->
        (err as? com.lexpira.core.common.AppError.Storage)?.message
    }
    val hasAnythingSelected = inkMode != UnifiedInkExportMode.NONE ||
        includeHighlights ||
        includeApproximations ||
        includeExtendedMargin ||
        rangeMode != PageRangeMode.ALL
    val canConfirm = hasAnythingSelected && rangeError == null && pageCount > 0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = strings.annotate.unifiedExportTitle,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = strings.annotate.exportInkSection,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    UnifiedInkExportMode.entries.forEach { modeOption ->
                        val label = when (modeOption) {
                            UnifiedInkExportMode.VECTOR_PATHS -> strings.annotate.exportInkVector
                            UnifiedInkExportMode.APPEARANCE_STAMPS -> strings.annotate.exportInkStamps
                            UnifiedInkExportMode.NONE -> strings.annotate.exportInkNone
                        }
                        FilterChip(
                            selected = inkMode == modeOption,
                            onClick = { inkMode = modeOption },
                            label = { Text(label) },
                        )
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = includeHighlights,
                        onCheckedChange = { includeHighlights = it },
                    )
                    Text(
                        text = strings.annotate.exportIncludeHighlights(highlightCount),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = includeApproximations,
                        onCheckedChange = { includeApproximations = it },
                    )
                    Text(
                        text = strings.annotate.exportIncludeApproximations(approximationCount),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                if (extendedMarginConfig.isEnabled || hasMarginOverflowStrokes) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = includeExtendedMargin,
                            onCheckedChange = { includeExtendedMargin = it },
                        )
                        Text(
                            text = strings.annotate.exportIncludeExtendedMargin,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                HorizontalDivider()

                Text(
                    text = strings.annotate.exportPageRangeSection,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = rangeMode == PageRangeMode.ALL,
                        onClick = { rangeMode = PageRangeMode.ALL },
                        label = { Text(strings.annotate.exportPagesAll(pageCount)) },
                    )
                    FilterChip(
                        selected = rangeMode == PageRangeMode.CURRENT,
                        onClick = { rangeMode = PageRangeMode.CURRENT },
                        label = { Text(strings.annotate.exportPagesCurrent(currentPageIndex + 1)) },
                    )
                    FilterChip(
                        selected = rangeMode == PageRangeMode.CUSTOM,
                        onClick = { rangeMode = PageRangeMode.CUSTOM },
                        label = { Text(strings.annotate.exportPagesCustom) },
                    )
                }
                if (rangeMode == PageRangeMode.CUSTOM) {
                    OutlinedTextField(
                        value = customRangeText,
                        onValueChange = { customRangeText = it },
                        label = { Text(strings.annotate.exportPagesCustomHint) },
                        isError = rangeError != null,
                        supportingText = rangeError?.let { msg -> { Text(msg) } },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (includeExtendedMargin || rangeMode != PageRangeMode.ALL) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = strings.annotate.exportExpandedCanvasNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = canConfirm,
                onClick = {
                    val resolvedRange = when (rangeMode) {
                        PageRangeMode.ALL -> ExportPageRange.All
                        PageRangeMode.CURRENT -> ExportPageRange.Custom(
                            listOf(currentPageIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))),
                        )
                        PageRangeMode.CUSTOM -> {
                            val pages = (parsedCustomRange as? AppResult.Ok)?.value ?: return@Button
                            if (pages.size == pageCount) ExportPageRange.All else ExportPageRange.Custom(pages)
                        }
                    }
                    onConfirm(
                        UnifiedExportOptions(
                            inkMode = inkMode,
                            includeTextHighlights = includeHighlights,
                            includeTextMarkApproximations = includeApproximations,
                            includeExtendedMargin = includeExtendedMargin,
                            extendedMarginConfig = extendedMarginConfig,
                            pageRange = resolvedRange,
                            password = password,
                        ),
                    )
                },
            ) {
                Text(strings.annotate.exportConfirmBtn)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.common.cancel)
            }
        },
    )
}
