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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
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
    0xFF1B2A4A.toInt(), 0xFFB3261E.toInt(), 0xFF1F6F43.toInt(),
    0xFF274C77.toInt(), 0xFF7A3E9D.toInt(), 0xFF3A3A3A.toInt(), 0xFFFFE066.toInt(),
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
) {
    var expandedSettings by remember { mutableStateOf(false) }
    var exportMode by remember { mutableStateOf(AnnotationExportService.Mode.VECTOR_PATHS) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri -> uri?.let { onExport(it, exportMode) } }

    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ToolButton(
                    label = "Pen",
                    selected = state.mode == InkToolStateMachine.InkMode.WRITE &&
                        state.brushSpec.kind != com.lexpira.core.ink.InkToolKind.HIGHLIGHTER,
                    onClick = {
                        onModeChange(InkToolStateMachine.InkMode.WRITE)
                        onBrushChange(BuiltInBrushPresets.BALLPOINT)
                    },
                ) { Icon(Icons.Default.Edit, contentDescription = null) }

                ToolButton(
                    label = "Highlighter",
                    selected = state.mode == InkToolStateMachine.InkMode.WRITE &&
                        state.brushSpec.kind == com.lexpira.core.ink.InkToolKind.HIGHLIGHTER,
                    onClick = {
                        onModeChange(InkToolStateMachine.InkMode.WRITE)
                        onBrushChange(BuiltInBrushPresets.HIGHLIGHTER)
                    },
                ) { Text("HL", style = MaterialTheme.typography.labelLarge) }

                ToolButton(
                    label = "Eraser",
                    selected = state.mode == InkToolStateMachine.InkMode.ERASE,
                    onClick = { onModeChange(InkToolStateMachine.InkMode.ERASE) },
                ) { Icon(Icons.Default.Delete, contentDescription = null) }

                ToolButton(
                    label = "Lasso",
                    selected = state.mode == InkToolStateMachine.InkMode.LASSO,
                    onClick = { onModeChange(InkToolStateMachine.InkMode.LASSO) },
                ) { Icon(Icons.Default.Create, contentDescription = null) }

                Spacer(Modifier.width(4.dp))

                ToolButton(
                    label = "Undo",
                    selected = false,
                    enabled = state.canUndo,
                    onClick = onUndo,
                ) { Icon(Icons.Default.Refresh, contentDescription = null) }

                ToolButton(
                    label = "Redo",
                    selected = false,
                    enabled = state.canRedo,
                    onClick = onRedo,
                ) { Icon(Icons.Default.Done, contentDescription = null) }

                Spacer(Modifier.weight(1f))

                ToolButton(
                    label = "Settings",
                    selected = expandedSettings,
                    onClick = { expandedSettings = !expandedSettings },
                ) { Icon(Icons.Default.Add, contentDescription = null) }

                ToolButton(
                    label = "Read",
                    selected = state.mode == InkToolStateMachine.InkMode.READ,
                    onClick = {
                        onModeChange(InkToolStateMachine.InkMode.READ)
                        onSwitchToRead()
                    },
                ) { Icon(Icons.Default.Check, contentDescription = null) }

                ToolButton(
                    label = "Close",
                    selected = false,
                    onClick = onSwitchToRead,
                ) { Icon(Icons.Default.Close, contentDescription = null) }
            }

            if (state.selection.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${state.selection.size} selected",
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
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    // Preset quick-switch
                    BuiltInBrushPresets.ALL.forEach { preset ->
                        TextButton(onClick = { onBrushChange(preset) }) {
                            Text(
                                preset.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (preset.presetId == state.brushSpec.presetId) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Size", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = state.brushSpec.thickness,
                        onValueChange = onThicknessChange,
                        valueRange = 1f..24f,
                        modifier = Modifier.width(140.dp),
                    )
                    Text(
                        "${"%.1f".format(state.brushSpec.thickness)} pt",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SWATCH_COLORS.forEach { argb ->
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 3.dp)
                                .size(28.dp)
                                .background(Color(argb), CircleShape)
                                .semantics { contentDescription = "Ink color" }
                                .clickable { onColorChange(argb) }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Export", style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = {
                        exportMode = AnnotationExportService.Mode.VECTOR_PATHS
                        exportLauncher.launch("lexpira-annotated.pdf")
                    }) { Text("Vector copy") }
                    TextButton(onClick = {
                        exportMode = AnnotationExportService.Mode.APPEARANCE_STAMPS
                        exportLauncher.launch("lexpira-annotated.pdf")
                    }) { Text("Appearance copy") }
                }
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