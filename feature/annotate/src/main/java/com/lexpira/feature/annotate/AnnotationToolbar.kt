package com.lexpira.feature.annotate

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.ink.BuiltInBrushPresets
import com.lexpira.core.ink.BrushSpec
import com.lexpira.core.ink.InkToolStateMachine
import com.lexpira.core.pdf.AnnotationExportService

private val SWATCH_COLORS = listOf(
    0xFF1B2A4A.toInt(),
    0xFFE53935.toInt(),
    0xFF1F6F43.toInt(),
    0xFF1E88E5.toInt(),
    0xFF8E24AA.toInt(),
    0xFFF5F5F5.toInt(),
    0xFFFFE066.toInt(),
)

/**
 * Floating academic annotation toolbar: compact, one-handed, all controls labeled.
 * Tool state is explicit (active tool is highlighted); no critical action is
 * gesture-only. Position is dockable (bottom / side) via [dockedSide].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnnotationToolbar(
    state: AnnotationViewModel.UiState,
    onModeChange: (InkToolStateMachine.InkMode) -> Unit,
    onBrushChange: (BrushSpec) -> Unit,
    onThicknessChange: (Float) -> Unit,
    onColorChange: (Int) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onDeleteSelection: () -> Unit,
    onDuplicateSelection: () -> Unit,
    onClearSelection: () -> Unit,
    onExport: (android.net.Uri, AnnotationExportService.Mode) -> Unit,
    onSwitchToRead: () -> Unit,
    modifier: Modifier = Modifier,
    allowFingerDrawing: Boolean = false,
    onAllowFingerDrawingChange: ((Boolean) -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    var expandedSettings by remember { mutableStateOf(false) }
    var exportMode by remember { mutableStateOf(AnnotationExportService.Mode.VECTOR_PATHS) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri -> uri?.let { onExport(it, exportMode) } }

    androidx.compose.material3.Surface(
        modifier = modifier,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                androidx.compose.material3.FilterChip(
                    selected = state.mode == InkToolStateMachine.InkMode.READ,
                    onClick = {
                        onModeChange(InkToolStateMachine.InkMode.READ)
                        onSwitchToRead()
                    },
                    label = { Text("Select / Pan") },
                )

                BuiltInBrushPresets.ALL.forEach { preset ->
                    val isSelected =
                        state.mode == InkToolStateMachine.InkMode.WRITE &&
                            state.brushSpec.presetId == preset.presetId
                    val shortLabel = when (preset.presetId) {
                        BuiltInBrushPresets.BALLPOINT.presetId -> "Ballpoint"
                        BuiltInBrushPresets.FOUNTAIN.presetId -> "Fountain"
                        BuiltInBrushPresets.PENCIL.presetId -> "Pencil"
                        BuiltInBrushPresets.MARKER.presetId -> "Marker"
                        BuiltInBrushPresets.HIGHLIGHTER.presetId -> "Highlighter"
                        else -> preset.name
                    }
                    androidx.compose.material3.FilterChip(
                        selected = isSelected,
                        onClick = {
                            onModeChange(InkToolStateMachine.InkMode.WRITE)
                            onBrushChange(preset)
                        },
                        label = { Text(shortLabel) },
                    )
                }

                androidx.compose.material3.FilterChip(
                    selected = state.mode == InkToolStateMachine.InkMode.ERASE,
                    onClick = { onModeChange(InkToolStateMachine.InkMode.ERASE) },
                    label = { Text("Eraser") },
                )

                androidx.compose.material3.FilterChip(
                    selected = state.mode == InkToolStateMachine.InkMode.LASSO,
                    onClick = { onModeChange(InkToolStateMachine.InkMode.LASSO) },
                    label = { Text("Lasso") },
                )

                Spacer(Modifier.width(4.dp))

                SWATCH_COLORS.forEach { argb ->
                    val isSelected = state.brushSpec.colorArgb == argb
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(30.dp)
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                                else Color.Transparent,
                                CircleShape,
                            )
                            .clickable {
                                onColorChange(argb)
                                if (state.mode == InkToolStateMachine.InkMode.READ) {
                                    onModeChange(InkToolStateMachine.InkMode.WRITE)
                                }
                            }
                            .semantics { contentDescription = "Ink color" },
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (isSelected) 20.dp else 18.dp)
                                .background(Color(argb), CircleShape),
                        )
                    }
                }

                Spacer(Modifier.width(4.dp))

                ToolButton(
                    label = "Undo",
                    selected = false,
                    enabled = state.canUndo,
                    onClick = onUndo,
                ) { Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo") }

                ToolButton(
                    label = "Redo",
                    selected = false,
                    enabled = state.canRedo,
                    onClick = onRedo,
                ) { Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo") }

                if (onAllowFingerDrawingChange != null) {
                    androidx.compose.material3.FilterChip(
                        selected = allowFingerDrawing,
                        onClick = { onAllowFingerDrawingChange(!allowFingerDrawing) },
                        label = { Text(if (allowFingerDrawing) "Finger: Draw" else "Finger: Scroll") },
                    )
                }

                TextButton(onClick = { expandedSettings = !expandedSettings }) {
                    Text("${"%.1f".format(state.brushSpec.thickness)}pt")
                }

                if (onDismiss != null) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.semantics { contentDescription = "Hide S Pen toolbar" },
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Hide S Pen toolbar")
                    }
                }
            }

            if (state.selection.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Text(
                        "${state.selection.size} stroke(s) selected",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDuplicateSelection) { Text("Duplicate") }
                    TextButton(onClick = onDeleteSelection) { Text("Delete") }
                    TextButton(onClick = onClearSelection) { Text("Deselect") }
                }
            }

            if (expandedSettings) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 4.dp),
                ) {
                    Text("Tip Size", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = state.brushSpec.thickness,
                        onValueChange = onThicknessChange,
                        valueRange = 1f..24f,
                        modifier = Modifier.width(150.dp),
                    )
                    listOf(1.5f, 3f, 6f, 12f).forEach { pt ->
                        androidx.compose.material3.FilterChip(
                            selected = kotlin.math.abs(state.brushSpec.thickness - pt) < 0.4f,
                            onClick = { onThicknessChange(pt) },
                            label = { Text("${if (pt % 1f == 0f) pt.toInt().toString() else pt.toString()}pt") },
                        )
                    }
                    TextButton(onClick = {
                        exportMode = AnnotationExportService.Mode.VECTOR_PATHS
                        exportLauncher.launch("lexpira-annotated.pdf")
                    }) { Text("Export Vector PDF") }
                    TextButton(onClick = {
                        exportMode = AnnotationExportService.Mode.APPEARANCE_STAMPS
                        exportLauncher.launch("lexpira-annotated.pdf")
                    }) { Text("Export Appearance PDF") }
                }
            }

            when (val export = state.exportState) {
                AnnotationViewModel.ExportState.Idle -> Unit
                AnnotationViewModel.ExportState.Running -> Text(
                    "Exporting PDF…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                is AnnotationViewModel.ExportState.Done -> Text(
                    "Exported ${export.strokeCount} stroke(s) (${export.mode})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp),
                )
                is AnnotationViewModel.ExportState.Failed -> Text(
                    export.message,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun ToolButton(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val description = label
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.semantics { contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                        .align(Alignment.BottomCenter)
                )
            }
        }
    }
}