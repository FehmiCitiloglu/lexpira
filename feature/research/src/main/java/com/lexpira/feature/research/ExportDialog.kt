package com.lexpira.feature.research

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lexpira.core.annotation.export.AcademicCitationStyles
import com.lexpira.core.annotation.export.CitationStyleId
import com.lexpira.core.designsystem.LocalAppStrings

/**
 * Research export / backup / restore dialog.
 *
 * Export is offline-only and renders the bundle as Markdown or JSON
 * ([ExportFormat]); delivery is either the Android Sharesheet (`ACTION_SEND`,
 * `text/plain`) or SAF `ACTION_CREATE_DOCUMENT` — the user-chosen uri is the ONLY
 * destination ever written (creating a document there is an explicit user
 * approval to overwrite it). Restore uses SAF `ACTION_OPEN_DOCUMENT`, reads UTF-8
 * JSON text and surfaces the [RestoreReport] errors. No credentials ever pass
 * through this dialog.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ResearchExportDialog(
    exportState: ResearchNotebookViewModel.ExportState,
    restoreReport: RestoreReport?,
    selectedCitationStyle: CitationStyleId = CitationStyleId.APA7,
    onSelectCitationStyle: (CitationStyleId) -> Unit = {},
    onPrepareExport: (ExportFormat, Boolean, CitationStyleId) -> Unit,
    onWriteToUri: (Uri, ExportFormat, Boolean, CitationStyleId) -> Unit,
    onImportFromUri: (Uri) -> Unit,
    onClearRestoreReport: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    var formatName by remember { mutableStateOf(ExportFormat.MARKDOWN.name) }
    val format = ExportFormat.valueOf(formatName)
    var includeHighlights by remember { mutableStateOf(false) }
    var pendingDestination by remember { mutableStateOf(Destination.NONE) }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri -> uri?.let { onWriteToUri(it, format, includeHighlights, selectedCitationStyle) } }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { onImportFromUri(it) } }

    LaunchedEffect(exportState, pendingDestination) {
        if (exportState is ResearchNotebookViewModel.ExportState.Ready) {
            when (pendingDestination) {
                Destination.SHARE -> sharePlainText(context, exportState.text)
                Destination.SAVE -> createDocumentLauncher.launch(exportState.fileName)
                Destination.NONE -> Unit
            }
            pendingDestination = Destination.NONE
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.research.exportDialogTitle) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(strings.research.formatLabel, style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = format == ExportFormat.MARKDOWN,
                        onClick = { formatName = ExportFormat.MARKDOWN.name },
                        label = { Text(strings.research.formatMarkdown) },
                    )
                    FilterChip(
                        selected = format == ExportFormat.OBSIDIAN,
                        onClick = { formatName = ExportFormat.OBSIDIAN.name },
                        label = { Text(strings.research.formatObsidianMarkdown) },
                    )
                    FilterChip(
                        selected = format == ExportFormat.BIBTEX,
                        onClick = { formatName = ExportFormat.BIBTEX.name },
                        label = { Text(strings.research.formatBibTex) },
                    )
                    FilterChip(
                        selected = format == ExportFormat.RIS,
                        onClick = { formatName = ExportFormat.RIS.name },
                        label = { Text(strings.research.formatRis) },
                    )
                    FilterChip(
                        selected = format == ExportFormat.JSON,
                        onClick = { formatName = ExportFormat.JSON.name },
                        label = { Text(strings.research.formatJsonBackup) },
                    )
                }

                if (format == ExportFormat.MARKDOWN) {
                    Text(strings.research.citationStylePickerLabel, style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AcademicCitationStyles.all.forEach { style ->
                            FilterChip(
                                selected = selectedCitationStyle == style,
                                onClick = { onSelectCitationStyle(style) },
                                label = { Text(style.label) },
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = strings.research.includeHighlightsToggle,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = includeHighlights,
                        onCheckedChange = { includeHighlights = it },
                    )
                }

                Button(
                    onClick = {
                        pendingDestination = Destination.SHARE
                        onPrepareExport(format, includeHighlights, selectedCitationStyle)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Share, contentDescription = null)
                    Text("  ${strings.research.shareViaSharesheet}")
                }

                OutlinedButton(
                    onClick = {
                        pendingDestination = Destination.SAVE
                        onPrepareExport(format, includeHighlights, selectedCitationStyle)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.FileDownload, contentDescription = null)
                    Text("  ${strings.research.saveToFile}")
                }

                OutlinedButton(
                    onClick = {
                        openDocumentLauncher.launch(
                            arrayOf("application/json", "text/plain", "application/octet-stream"),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.FileUpload, contentDescription = null)
                    Text("  ${strings.research.restoreFromBackup}")
                }

                when (exportState) {
                    is ResearchNotebookViewModel.ExportState.Assembling -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp))
                        Text(strings.research.preparingExport)
                    }
                    is ResearchNotebookViewModel.ExportState.Writing -> Text(strings.research.writing)
                    is ResearchNotebookViewModel.ExportState.Written ->
                        Text(strings.research.writtenFile(exportState.fileName))
                    is ResearchNotebookViewModel.ExportState.Failed ->
                        Text(
                            strings.research.exportFailedMsg(exportState.message),
                            color = MaterialTheme.colorScheme.error,
                        )
                    else -> Unit
                }

                if (restoreReport != null) {
                    HorizontalDivider()
                    Text(strings.research.restoreReportTitle, style = MaterialTheme.typography.labelLarge)
                    Text(strings.research.restoreStats(restoreReport.importedCount, restoreReport.skippedCount))
                    for (error in restoreReport.errors) {
                        Text(
                            "• $error",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    TextButton(onClick = onClearRestoreReport) { Text(strings.research.clearReport) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.close) }
        },
        dismissButton = {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(48.dp)
                    .semantics { contentDescription = strings.research.closeExportDialogDesc },
            ) {
                Icon(Icons.Default.Close, contentDescription = null)
            }
        },
    )
}

private enum class Destination { NONE, SHARE, SAVE }

/** Fires the Android Sharesheet with the export text as plain text. */
private fun sharePlainText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, null))
}