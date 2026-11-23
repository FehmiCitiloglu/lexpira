package com.lexpira.feature.annotate

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PanToolAlt
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.ink.BrushSpec
import com.lexpira.core.ink.BuiltInBrushPresets
import com.lexpira.core.ink.EraserMode
import com.lexpira.core.ink.InkToolKind
import com.lexpira.core.ink.InkToolStateMachine
import com.lexpira.core.pdf.AnnotationExportService
import java.util.Locale
import kotlin.math.roundToInt

private enum class StudioPopover {
    NONE,
    PEN_STUDIO,
    ERASER_STUDIO,
    COLOR_PALETTE,
    FAVORITES,
    EXPORT_MENU,
}

/**
 * Floating studio dock for tablet PDF studying:
 * - Physical-feeling custom nib tray with 9 tuned writing instruments + remembered per-tool state.
 * - Floating Pen Studio popover (live preview stroke, size presets, opacity, pressure, tilt, favorites).
 * - Quick ink palette + recent swatches, lasso selection bar, undo/redo, finger draw toggle & export.
 */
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
    onExport: (Uri, AnnotationExportService.Mode) -> Unit,
    onSwitchToRead: () -> Unit,
    modifier: Modifier = Modifier,
    allowFingerDrawing: Boolean = false,
    onAllowFingerDrawingChange: ((Boolean) -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    onOpacityChange: (Float) -> Unit = {},
    onPressureChange: (Float) -> Unit = {},
    onTiltChange: (Float) -> Unit = {},
    onSlantChange: (Float) -> Unit = {},
    onPinchChange: (Float) -> Unit = {},
    onTipScaleXChange: (Float) -> Unit = {},
    onTipScaleYChange: (Float) -> Unit = {},
    onHoldToSnapChange: (Boolean) -> Unit = {},
    onStraightHighlighterChange: (Boolean) -> Unit = {},
    onEraserModeChange: (EraserMode) -> Unit = {},
    onEraserHighlighterOnlyChange: (Boolean) -> Unit = {},
    onEraserDiameterChange: (Float) -> Unit = {},
    onCopySelection: () -> Unit = {},
    onCutSelection: () -> Unit = {},
    onPasteClipboard: (() -> Unit)? = null,
    onOpenUnifiedExport: (() -> Unit)? = null,
    onPinFavorite: () -> Unit = {},
    onDeleteFavorite: (String) -> Unit = {},
    onSelectionColorChange: (Int) -> Unit = {},
    onRecognizeSelectionOcr: (() -> Unit)? = null,
    darkAppearance: Boolean = false,
) {
    var activePopover by remember { mutableStateOf(StudioPopover.NONE) }
    var exportMode by remember { mutableStateOf(AnnotationExportService.Mode.VECTOR_PATHS) }
    val darkSurface = MaterialTheme.colorScheme.surfaceContainerHigh.luminance() < 0.25f
    val strings = LocalAppStrings.current

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri -> uri?.let { onExport(it, exportMode) } }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // ---- Active Lasso Selection floating action bar -----------------------
        val hasArea = state.lassoRegion != null
        AnimatedVisibility(
            visible = state.selection.isNotEmpty() || hasArea,
            enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
            exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom),
        ) {
            SelectionActionCard(
                count = state.selection.size,
                hasArea = hasArea,
                onRecolor = onSelectionColorChange,
                onCut = onCutSelection,
                onCopy = onCopySelection,
                onDuplicate = onDuplicateSelection,
                onDelete = onDeleteSelection,
                onClear = onClearSelection,
                onRecognizeOcr = onRecognizeSelectionOcr,
            )
        }

        // ---- Contextual Studio Popover (Pen / Eraser / Palette / Favorites / Export) -
        AnimatedVisibility(
            visible = activePopover != StudioPopover.NONE,
            enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
            exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom),
        ) {
            when (activePopover) {
                StudioPopover.PEN_STUDIO -> PenStudioPopoverCard(
                    spec = state.brushSpec,
                    recentColors = state.recentColors,
                    darkAppearance = darkAppearance || darkSurface,
                    holdToSnapEnabled = state.holdToSnapEnabled,
                    straightHighlighterEnabled = state.straightHighlighterEnabled,
                    onThicknessChange = onThicknessChange,
                    onOpacityChange = onOpacityChange,
                    onPressureChange = onPressureChange,
                    onTiltChange = onTiltChange,
                    onSlantChange = onSlantChange,
                    onPinchChange = onPinchChange,
                    onTipScaleXChange = onTipScaleXChange,
                    onTipScaleYChange = onTipScaleYChange,
                    onHoldToSnapChange = onHoldToSnapChange,
                    onStraightHighlighterChange = onStraightHighlighterChange,
                    onColorChange = onColorChange,
                    onOpenFullPalette = { activePopover = StudioPopover.COLOR_PALETTE },
                    onPinFavorite = onPinFavorite,
                    onClose = { activePopover = StudioPopover.NONE },
                )

                StudioPopover.ERASER_STUDIO -> EraserStudioPopoverCard(
                    mode = state.eraserMode,
                    highlighterOnly = state.eraserHighlighterOnly,
                    diameterDp = state.eraserDiameterDp,
                    onModeChange = onEraserModeChange,
                    onHighlighterOnlyChange = onEraserHighlighterOnlyChange,
                    onDiameterChange = onEraserDiameterChange,
                    onClose = { activePopover = StudioPopover.NONE },
                )

                StudioPopover.COLOR_PALETTE -> InkPalettePopoverCard(
                    activeSpec = state.brushSpec,
                    recentColors = state.recentColors,
                    onColorSelect = { argb ->
                        onColorChange(argb)
                        activePopover = StudioPopover.NONE
                    },
                    onClose = { activePopover = StudioPopover.NONE },
                )

                StudioPopover.FAVORITES -> FavoritesPopoverCard(
                    favorites = state.favoritePresets,
                    activePresetId = state.brushSpec.presetId,
                    darkSurface = darkSurface,
                    onSelectFavorite = { preset ->
                        onBrushChange(preset)
                        onModeChange(InkToolStateMachine.InkMode.WRITE)
                        activePopover = StudioPopover.NONE
                    },
                    onDeleteFavorite = onDeleteFavorite,
                    onPinCurrent = onPinFavorite,
                    onClose = { activePopover = StudioPopover.NONE },
                )

                StudioPopover.EXPORT_MENU -> ExportAndSessionPopoverCard(
                    onOpenUnifiedExport = onOpenUnifiedExport?.let { open ->
                        {
                            activePopover = StudioPopover.NONE
                            open()
                        }
                    },
                    onExportVector = {
                        exportMode = AnnotationExportService.Mode.VECTOR_PATHS
                        activePopover = StudioPopover.NONE
                        exportLauncher.launch("annotated-vectors.pdf")
                    },
                    onExportStamps = {
                        exportMode = AnnotationExportService.Mode.APPEARANCE_STAMPS
                        activePopover = StudioPopover.NONE
                        exportLauncher.launch("annotated-stamps.pdf")
                    },
                    onSwitchToRead = {
                        activePopover = StudioPopover.NONE
                        onSwitchToRead()
                    },
                    onClose = { activePopover = StudioPopover.NONE },
                )

                StudioPopover.NONE -> Unit
            }
        }

        // ---- Main Floating Dock ----------------------------------------------
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
            tonalElevation = 8.dp,
            shadowElevation = 12.dp,
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            ),
        ) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                // History cluster
                IconButton(
                    onClick = onUndo,
                    enabled = state.canUndo,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = strings.annotate.undoDesc,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = onRedo,
                    enabled = state.canRedo,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Redo,
                        contentDescription = strings.annotate.redoDesc,
                        modifier = Modifier.size(20.dp),
                    )
                }

                DockModePill(
                    label = strings.annotate.selectPan,
                    icon = Icons.Default.PanToolAlt,
                    selected = state.mode == InkToolStateMachine.InkMode.READ,
                    onClick = {
                        activePopover = StudioPopover.NONE
                        onModeChange(InkToolStateMachine.InkMode.READ)
                    },
                )

                DockDivider()

                // Illustrated Pen & Brush Nib Tray
                BuiltInBrushPresets.ALL.forEach { basePreset ->
                    val displaySpec = state.toolSpecsById[basePreset.presetId] ?: basePreset
                    val isSelected = state.mode == InkToolStateMachine.InkMode.WRITE &&
                        state.brushSpec.presetId == basePreset.presetId
                    PenDockSlot(
                        label = strings.brushName(basePreset.presetId, basePreset.name),
                        spec = if (isSelected) state.brushSpec else displaySpec,
                        selected = isSelected,
                        darkSurface = darkSurface,
                        onClick = {
                            if (isSelected) {
                                activePopover = if (activePopover == StudioPopover.PEN_STUDIO) {
                                    StudioPopover.NONE
                                } else {
                                    StudioPopover.PEN_STUDIO
                                }
                            } else {
                                activePopover = StudioPopover.NONE
                                onBrushChange(displaySpec)
                                onModeChange(InkToolStateMachine.InkMode.WRITE)
                            }
                        },
                    )
                }

                DockDivider()

                // Active Ink Color Swatch + Thickness Tuner badge
                ColorRingButton(
                    colorArgb = state.brushSpec.colorArgb,
                    opacity = state.brushSpec.opacity,
                    selected = activePopover == StudioPopover.COLOR_PALETTE,
                    onClick = {
                        activePopover = if (activePopover == StudioPopover.COLOR_PALETTE) {
                            StudioPopover.NONE
                        } else {
                            StudioPopover.COLOR_PALETTE
                        }
                    },
                )

                ThicknessBadgeButton(
                    thickness = state.brushSpec.thickness,
                    selected = activePopover == StudioPopover.PEN_STUDIO,
                    onClick = {
                        activePopover = if (activePopover == StudioPopover.PEN_STUDIO) {
                            StudioPopover.NONE
                        } else {
                            StudioPopover.PEN_STUDIO
                        }
                    },
                )

                // Saved Favorites button
                FavoritesDockButton(
                    count = state.favoritePresets.size,
                    selected = activePopover == StudioPopover.FAVORITES,
                    onClick = {
                        activePopover = if (activePopover == StudioPopover.FAVORITES) {
                            StudioPopover.NONE
                        } else {
                            StudioPopover.FAVORITES
                        }
                    },
                )

                DockDivider()

                // Manipulation & Erasing tools
                DockModePill(
                    label = strings.annotate.eraser,
                    icon = Icons.Default.AutoFixHigh,
                    selected = state.mode == InkToolStateMachine.InkMode.ERASE,
                    onClick = {
                        if (state.mode == InkToolStateMachine.InkMode.ERASE) {
                            activePopover = if (activePopover == StudioPopover.ERASER_STUDIO) {
                                StudioPopover.NONE
                            } else {
                                StudioPopover.ERASER_STUDIO
                            }
                        } else {
                            activePopover = StudioPopover.NONE
                            onModeChange(InkToolStateMachine.InkMode.ERASE)
                        }
                    },
                )
                DockModePill(
                    label = strings.annotate.lasso,
                    icon = Icons.Default.Gesture,
                    selected = state.mode == InkToolStateMachine.InkMode.LASSO,
                    onClick = {
                        activePopover = StudioPopover.NONE
                        onModeChange(InkToolStateMachine.InkMode.LASSO)
                    },
                )

                if (state.clipboardCount > 0 && onPasteClipboard != null) {
                    DockModePill(
                        label = strings.annotate.pasteWithCount(state.clipboardCount),
                        icon = Icons.Default.ContentPaste,
                        selected = false,
                        onClick = {
                            activePopover = StudioPopover.NONE
                            onPasteClipboard()
                        },
                    )
                }

                // Quick Straight-Line Highlighter Lock toggle when Highlighter is active
                if (state.mode == InkToolStateMachine.InkMode.WRITE && state.brushSpec.kind == InkToolKind.HIGHLIGHTER) {
                    DockModePill(
                        label = strings.annotate.straightHighlighterLabel,
                        icon = Icons.Default.Straighten,
                        selected = state.straightHighlighterEnabled,
                        onClick = { onStraightHighlighterChange(!state.straightHighlighterEnabled) },
                    )
                }

                // Finger policy toggle (kept concise + deterministic label for accessibility)
                if (onAllowFingerDrawingChange != null) {
                    DockModePill(
                        label = if (allowFingerDrawing) strings.annotate.fingerDraw else strings.annotate.fingerScroll,
                        icon = Icons.Default.TouchApp,
                        selected = allowFingerDrawing,
                        onClick = { onAllowFingerDrawingChange(!allowFingerDrawing) },
                    )
                }

                // Overflow / Export / Exit Study menu
                IconButton(
                    onClick = {
                        activePopover = if (activePopover == StudioPopover.EXPORT_MENU) {
                            StudioPopover.NONE
                        } else {
                            StudioPopover.EXPORT_MENU
                        }
                    },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreHoriz,
                        contentDescription = strings.annotate.exportStudyOptionsDesc,
                        modifier = Modifier.size(20.dp),
                    )
                }

                if (onDismiss != null) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = strings.annotate.hideToolbarDesc,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DockDivider() {
    Box(
        modifier = Modifier
            .padding(horizontal = 2.dp)
            .width(1.dp)
            .height(26.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    )
}

@Composable
private fun PenDockSlot(
    label: String,
    spec: BrushSpec,
    selected: Boolean,
    darkSurface: Boolean,
    onClick: () -> Unit,
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            Color.Transparent
        },
        label = "penSlotBg",
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "penSlotFg",
    )
    val borderStroke = if (selected) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
    } else {
        null
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = borderStroke,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            PenNibGlyph(
                spec = spec,
                selected = selected,
                darkSurface = darkSurface,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    letterSpacing = 0.sp,
                ),
                color = labelColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
        }
    }
}

@Composable
private fun DockModePill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val container by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.7f)
        },
        label = "modePillBg",
    )
    val content = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = container,
        border = if (selected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f))
        } else {
            BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        },
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = content,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun ColorRingButton(
    colorArgb: Int,
    opacity: Float,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val ringSize by animateDpAsState(targetValue = if (selected) 2.5.dp else 1.5.dp, label = "ring")
    val ringColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .border(ringSize, ringColor, CircleShape)
            .padding(4.dp)
            .clip(CircleShape)
            .background(Color(colorArgb).copy(alpha = opacity.coerceIn(0.25f, 1f)))
            .clickable(onClick = onClick),
    )
}

@Composable
private fun ThicknessBadgeButton(
    thickness: Float,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.75f)
        },
        border = BorderStroke(
            width = if (selected) 1.dp else 0.5.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            },
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val strings = LocalAppStrings.current
            Icon(
                imageVector = Icons.Default.Tune,
                contentDescription = strings.annotate.tuneBrushDesc,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = String.format(strings.locale, "%.1fpt", thickness),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun FavoritesDockButton(
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val strings = LocalAppStrings.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            Color.Transparent
        },
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                imageVector = if (count > 0) Icons.Default.Star else Icons.Default.BookmarkBorder,
                contentDescription = strings.annotate.savedPresetsDesc,
                tint = if (count > 0) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            if (count > 0) {
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PenStudioPopoverCard(
    spec: BrushSpec,
    recentColors: List<Int>,
    darkAppearance: Boolean,
    holdToSnapEnabled: Boolean,
    straightHighlighterEnabled: Boolean,
    onThicknessChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onPressureChange: (Float) -> Unit,
    onTiltChange: (Float) -> Unit,
    onSlantChange: (Float) -> Unit,
    onPinchChange: (Float) -> Unit,
    onTipScaleXChange: (Float) -> Unit,
    onTipScaleYChange: (Float) -> Unit,
    onHoldToSnapChange: (Boolean) -> Unit,
    onStraightHighlighterChange: (Boolean) -> Unit,
    onColorChange: (Int) -> Unit,
    onOpenFullPalette: () -> Unit,
    onPinFavorite: () -> Unit,
    onClose: () -> Unit,
) {
    val isHighlighter = spec.kind == InkToolKind.HIGHLIGHTER
    var showAdvancedNib by remember { mutableStateOf(false) }
    val thicknessPresets = if (isHighlighter) {
        listOf(6f, 9f, 11.5f, 16f, 22f)
    } else {
        listOf(1.2f, 2.0f, 3.2f, 5.5f, 9.0f)
    }
    val thicknessRange = if (isHighlighter) 4f..28f else 0.6f..20f
    val supportsTilt = spec.kind == InkToolKind.PENCIL ||
        spec.kind == InkToolKind.FOUNTAIN ||
        spec.kind == InkToolKind.BRUSH
    val quickPalette = remember(spec.kind, recentColors) {
        val base = if (isHighlighter) HIGHLIGHTER_STUDIO_SWATCHES else INK_STUDIO_SWATCHES
        val combined = recentColors + base.map { it.first }
        combined.distinct().take(8)
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 10.dp,
        shadowElevation = 14.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.widthIn(min = 320.dp, max = 440.dp),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val strings = LocalAppStrings.current
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = strings.brushName(spec.presetId, spec.name),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = String.format(
                                strings.locale,
                                "%.1f pt · %d%%",
                                spec.thickness,
                                (spec.opacity * 100f).roundToInt(),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onPinFavorite,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.BookmarkBorder,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(strings.annotate.pin, style = MaterialTheme.typography.labelMedium)
                    }
                    IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = strings.annotate.closeStudioDesc, modifier = Modifier.size(16.dp))
                    }
                }
            }

            // Live calligraphic & texture preview
            LiveStrokePreviewCanvas(
                brushSpec = spec,
                darkAppearance = darkAppearance,
                modifier = Modifier.fillMaxWidth(),
            )

            // Proportional quick size dots + fine slider
            val sizeDotColor = if (darkAppearance && Color(spec.colorArgb).luminance() < 0.08f) {
                Color(0xFFCBD5E1)
            } else {
                Color(spec.colorArgb)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    thicknessPresets.forEachIndexed { idx, presetSize ->
                        val active = kotlin.math.abs(spec.thickness - presetSize) <= (if (isHighlighter) 1.0f else 0.35f)
                        val dotDiameter = (6 + idx * 3).dp
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                )
                                .border(
                                    width = if (active) 1.5.dp else 0.8.dp,
                                    color = if (active) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                                    },
                                    shape = CircleShape,
                                )
                                .clickable { onThicknessChange(presetSize) },
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(dotDiameter)
                                    .clip(CircleShape)
                                    .background(sizeDotColor),
                            )
                        }
                    }
                }
                Slider(
                    value = spec.thickness.coerceIn(thicknessRange.start, thicknessRange.endInclusive),
                    onValueChange = onThicknessChange,
                    valueRange = thicknessRange,
                    modifier = Modifier.weight(1f),
                )
            }

            // Opacity slider
            StudioSliderRow(
                label = strings.annotate.opacity,
                valueText = "${(spec.opacity * 100f).roundToInt()}%",
                value = spec.opacity.coerceIn(0.10f, 1f),
                valueRange = if (isHighlighter) 0.12f..0.45f else 0.15f..1f,
                onValueChange = onOpacityChange,
            )

            // Stylus hardware pressure sensitivity slider
            if (spec.kind != InkToolKind.FINELINER && spec.kind != InkToolKind.HIGHLIGHTER && spec.kind != InkToolKind.DASHED) {
                StudioSliderRow(
                    label = strings.annotate.penPressure,
                    valueText = "${(spec.pressureSensitivity * 100f).roundToInt()}%",
                    value = spec.pressureSensitivity.coerceIn(0f, 1f),
                    valueRange = 0f..1f,
                    onValueChange = onPressureChange,
                )
            }

            // Tilt shading slider for graphite & calligraphic tips
            if (supportsTilt) {
                StudioSliderRow(
                    label = strings.annotate.tiltShading,
                    valueText = "${(spec.tiltSensitivity * 100f).roundToInt()}%",
                    value = spec.tiltSensitivity.coerceIn(0f, 1f),
                    valueRange = 0f..1f,
                    onValueChange = onTiltChange,
                )
            }

            // Assist toggles: Hold-to-Snap & Straight-Line Highlighter Lock
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = holdToSnapEnabled,
                    onClick = { onHoldToSnapChange(!holdToSnapEnabled) },
                    label = { Text(strings.annotate.holdToSnapLabel, style = MaterialTheme.typography.labelSmall) },
                )
                if (isHighlighter) {
                    FilterChip(
                        selected = straightHighlighterEnabled,
                        onClick = { onStraightHighlighterChange(!straightHighlighterEnabled) },
                        label = { Text(strings.annotate.straightHighlighterLabel, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }

            // Collapsible Advanced Calligraphy / Nib Geometry section
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showAdvancedNib = !showAdvancedNib }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = strings.annotate.advancedNibTitle,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(
                    imageVector = if (showAdvancedNib) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AnimatedVisibility(visible = showAdvancedNib) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StudioSliderRow(
                        label = strings.annotate.nibSlantLabel,
                        valueText = "${spec.slantDegrees.roundToInt()}°",
                        value = spec.slantDegrees.coerceIn(-90f, 90f),
                        valueRange = -90f..90f,
                        onValueChange = onSlantChange,
                    )
                    StudioSliderRow(
                        label = strings.annotate.nibPinchLabel,
                        valueText = "${(spec.pinch * 100f).roundToInt()}%",
                        value = spec.pinch.coerceIn(0f, 1f),
                        valueRange = 0f..1f,
                        onValueChange = onPinchChange,
                    )
                    StudioSliderRow(
                        label = strings.annotate.nibScaleXLabel,
                        valueText = String.format(strings.locale, "%.2fx", spec.tipScaleX),
                        value = spec.tipScaleX.coerceIn(0.15f, 2.5f),
                        valueRange = 0.15f..2.5f,
                        onValueChange = onTipScaleXChange,
                    )
                    StudioSliderRow(
                        label = strings.annotate.nibScaleYLabel,
                        valueText = String.format(strings.locale, "%.2fx", spec.tipScaleY),
                        value = spec.tipScaleY.coerceIn(0.15f, 2.5f),
                        valueRange = 0.15f..2.5f,
                        onValueChange = onTipScaleYChange,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

            // Quick color strip + more colors
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    quickPalette.forEach { argb ->
                        SwatchCircle(
                            argb = argb,
                            selected = spec.colorArgb == argb,
                            onClick = { onColorChange(argb) },
                        )
                    }
                }
                TextButton(
                    onClick = onOpenFullPalette,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(strings.annotate.allColors, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun StudioSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(88.dp),
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.width(36.dp),
        )
    }
}

@Composable
private fun EraserStudioPopoverCard(
    mode: EraserMode,
    highlighterOnly: Boolean,
    diameterDp: Float,
    onModeChange: (EraserMode) -> Unit,
    onHighlighterOnlyChange: (Boolean) -> Unit,
    onDiameterChange: (Float) -> Unit,
    onClose: () -> Unit,
) {
    val strings = LocalAppStrings.current
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 10.dp,
        shadowElevation = 14.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.widthIn(min = 300.dp, max = 380.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.annotate.eraserSettingsTitle,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
                IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, contentDescription = strings.common.close, modifier = Modifier.size(16.dp))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = mode == EraserMode.WHOLE_STROKE,
                    onClick = { onModeChange(EraserMode.WHOLE_STROKE) },
                    label = { Text(strings.annotate.eraserWholeStroke) },
                )
                FilterChip(
                    selected = mode == EraserMode.PARTIAL,
                    onClick = { onModeChange(EraserMode.PARTIAL) },
                    label = { Text(strings.annotate.eraserPartial) },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = strings.annotate.eraserHighlighterOnly,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Switch(
                    checked = highlighterOnly,
                    onCheckedChange = onHighlighterOnlyChange,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(48.dp),
                ) {
                    val previewSize = diameterDp.coerceIn(8f, 48f).dp
                    Box(
                        modifier = Modifier
                            .size(previewSize)
                            .clip(CircleShape)
                            .background(Color(0x22DC2626))
                            .border(1.5.dp, Color(0xFFDC2626), CircleShape),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.annotate.eraserDiameterLabel(diameterDp.roundToInt()),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = diameterDp.coerceIn(8f, 48f),
                        onValueChange = onDiameterChange,
                        valueRange = 8f..48f,
                    )
                }
            }
        }
    }
}

@Composable
private fun InkPalettePopoverCard(
    activeSpec: BrushSpec,
    recentColors: List<Int>,
    onColorSelect: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val primaryGroup = if (activeSpec.kind == InkToolKind.HIGHLIGHTER) {
        HIGHLIGHTER_STUDIO_SWATCHES
    } else {
        INK_STUDIO_SWATCHES
    }
    val secondaryGroup = if (activeSpec.kind == InkToolKind.HIGHLIGHTER) {
        INK_STUDIO_SWATCHES.take(6)
    } else {
        HIGHLIGHTER_STUDIO_SWATCHES
    }
    var customTab by remember { mutableStateOf(false) }

    val initialHsv = remember(activeSpec.colorArgb) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(activeSpec.colorArgb, it) }
    }
    var hue by remember(activeSpec.colorArgb) { mutableFloatStateOf(initialHsv[0]) }
    var sat by remember(activeSpec.colorArgb) { mutableFloatStateOf(initialHsv[1]) }
    var value by remember(activeSpec.colorArgb) { mutableFloatStateOf(initialHsv[2]) }
    var hexInput by remember(activeSpec.colorArgb) {
        mutableStateOf(String.format(Locale.US, "#%06X", activeSpec.colorArgb and 0xFFFFFF))
    }

    val currentCustomArgb = remember(hue, sat, value) {
        android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 10.dp,
        shadowElevation = 14.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.widthIn(min = 300.dp, max = 380.dp),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val strings = LocalAppStrings.current
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.annotate.inkPalette,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
                IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, contentDescription = strings.annotate.closePaletteDesc, modifier = Modifier.size(16.dp))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !customTab,
                    onClick = { customTab = false },
                    label = { Text(strings.annotate.swatchesTab) },
                )
                FilterChip(
                    selected = customTab,
                    onClick = { customTab = true },
                    label = { Text(strings.annotate.customColorTab) },
                )
            }

            if (!customTab) {
                if (recentColors.isNotEmpty()) {
                    Text(
                        text = strings.annotate.recentColors,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        recentColors.forEach { argb ->
                            SwatchCircle(
                                argb = argb,
                                selected = activeSpec.colorArgb == argb,
                                onClick = { onColorSelect(argb) },
                            )
                        }
                    }
                }

                Text(
                    text = if (activeSpec.kind == InkToolKind.HIGHLIGHTER) strings.annotate.highlighterTints else strings.annotate.studyInks,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SwatchGrid(
                    swatches = primaryGroup,
                    selectedArgb = activeSpec.colorArgb,
                    onSelect = onColorSelect,
                )

                Text(
                    text = if (activeSpec.kind == InkToolKind.HIGHLIGHTER) strings.annotate.standardInks else strings.annotate.highlightPastels,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SwatchGrid(
                    swatches = secondaryGroup,
                    selectedArgb = activeSpec.colorArgb,
                    onSelect = onColorSelect,
                )
            } else {
                // Interactive 2D Saturation / Value square
                val pureHueColor = remember(hue) {
                    Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
                }
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                        .pointerInput(hue) {
                            detectTapGestures { offset ->
                                sat = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                value = (1f - offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                val argb = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))
                                hexInput = String.format(Locale.US, "#%06X", argb and 0xFFFFFF)
                            }
                        }
                        .pointerInput(hue) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                sat = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                value = (1f - change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                val argb = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))
                                hexInput = String.format(Locale.US, "#%06X", argb and 0xFFFFFF)
                            }
                        },
                ) {
                    drawRect(brush = Brush.horizontalGradient(listOf(Color.White, pureHueColor)))
                    drawRect(brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    val cx = sat * size.width
                    val cy = (1f - value) * size.height
                    drawCircle(color = Color.White, radius = 9.dp.toPx(), center = Offset(cx, cy), style = Stroke(width = 2.5.dp.toPx()))
                    drawCircle(color = Color.Black, radius = 7.dp.toPx(), center = Offset(cx, cy), style = Stroke(width = 1.dp.toPx()))
                }

                // Hue spectrum bar + slider
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color.Red,
                                    Color.Yellow,
                                    Color.Green,
                                    Color.Cyan,
                                    Color.Blue,
                                    Color.Magenta,
                                    Color.Red,
                                ),
                            ),
                        ),
                )
                StudioSliderRow(
                    label = strings.annotate.hueLabel,
                    valueText = "${hue.roundToInt()}°",
                    value = hue,
                    valueRange = 0f..360f,
                    onValueChange = { nextHue ->
                        hue = nextHue
                        val argb = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))
                        hexInput = String.format(Locale.US, "#%06X", argb and 0xFFFFFF)
                    },
                )

                // Hex input + preview + apply
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color(currentCustomArgb))
                            .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
                    )
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = { raw ->
                            hexInput = raw.take(9)
                            parseHexColorOrNull(raw)?.let { parsed ->
                                val parsedHsv = FloatArray(3)
                                android.graphics.Color.colorToHSV(parsed, parsedHsv)
                                hue = parsedHsv[0]
                                sat = parsedHsv[1]
                                value = parsedHsv[2]
                            }
                        },
                        label = { Text(strings.annotate.hexColorLabel) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            val chosen = parseHexColorOrNull(hexInput) ?: currentCustomArgb
                            onColorSelect(chosen)
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(strings.annotate.applyColorBtn)
                    }
                }
            }
        }
    }
}

internal fun parseHexColorOrNull(raw: String): Int? {
    val clean = raw.trim().removePrefix("#")
    return when (clean.length) {
        6 -> clean.toLongOrNull(16)?.let { (0xFF000000L or it).toInt() }
        8 -> clean.toLongOrNull(16)?.toInt()
        else -> null
    }
}

@Composable
private fun SwatchGrid(
    swatches: List<Pair<Int, String>>,
    selectedArgb: Int,
    onSelect: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        swatches.chunked(6).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (argb, _) ->
                    SwatchCircle(
                        argb = argb,
                        selected = selectedArgb == argb,
                        sizeDp = 28,
                        onClick = { onSelect(argb) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SwatchCircle(
    argb: Int,
    selected: Boolean,
    sizeDp: Int = 24,
    onClick: () -> Unit,
) {
    val fill = Color(argb)
    val checkTint = if (fill.luminance() > 0.55f) Color(0xFF0F172A) else Color.White
    val onDarkCard = MaterialTheme.colorScheme.surfaceContainerHigh.luminance() < 0.25f
    val borderColor = when {
        selected -> MaterialTheme.colorScheme.primary
        onDarkCard && fill.luminance() < 0.06f -> Color.White.copy(alpha = 0.38f)
        !onDarkCard && fill.luminance() > 0.82f -> Color.Black.copy(alpha = 0.28f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(fill)
            .border(
                width = if (selected) 2.2.dp else 1.dp,
                color = borderColor,
                shape = CircleShape,
            )
            .clickable(onClick = onClick),
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = checkTint,
                modifier = Modifier.size((sizeDp * 0.55f).dp),
            )
        }
    }
}

@Composable
private fun FavoritesPopoverCard(
    favorites: List<BrushSpec>,
    activePresetId: String,
    darkSurface: Boolean,
    onSelectFavorite: (BrushSpec) -> Unit,
    onDeleteFavorite: (String) -> Unit,
    onPinCurrent: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 10.dp,
        shadowElevation = 14.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.widthIn(min = 280.dp, max = 380.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val strings = LocalAppStrings.current
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.annotate.pinnedPens,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onPinCurrent,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(strings.annotate.pinCurrent, style = MaterialTheme.typography.labelMedium)
                    }
                    IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = strings.annotate.closeFavoritesDesc, modifier = Modifier.size(16.dp))
                    }
                }
            }

            if (favorites.isEmpty()) {
                Text(
                    text = strings.annotate.pinnedPensEmptyHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                favorites.forEach { preset ->
                    val selected = preset.presetId == activePresetId
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLowest
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectFavorite(preset) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                PenNibGlyph(spec = preset, selected = selected, darkSurface = darkSurface)
                                Column {
                                    Text(
                                        text = preset.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = String.format(
                                            strings.locale,
                                            "%s · %.1f pt · %d%%",
                                            strings.inkKindLabel(preset.kind.name),
                                            preset.thickness,
                                            (preset.opacity * 100f).roundToInt(),
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onDeleteFavorite(preset.presetId) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = strings.annotate.deletePresetDesc,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportAndSessionPopoverCard(
    onOpenUnifiedExport: (() -> Unit)?,
    onExportVector: () -> Unit,
    onExportStamps: () -> Unit,
    onSwitchToRead: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 10.dp,
        shadowElevation = 14.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.widthIn(min = 240.dp, max = 320.dp),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val strings = LocalAppStrings.current
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.annotate.exportAndMode,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                )
                IconButton(onClick = onClose, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Close, contentDescription = strings.common.close, modifier = Modifier.size(15.dp))
                }
            }
            if (onOpenUnifiedExport != null) {
                FilledTonalButton(
                    onClick = onOpenUnifiedExport,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.annotate.unifiedExportMenuLabel)
                }
            }
            TextButton(onClick = onExportVector) {
                Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.annotate.exportVectorCopy)
            }
            TextButton(onClick = onExportStamps) {
                Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.annotate.exportAppearanceStamps)
            }
            TextButton(onClick = onSwitchToRead) {
                Icon(Icons.Default.MenuBook, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.annotate.switchToReadMode)
            }
        }
    }
}

@Composable
private fun SelectionActionCard(
    count: Int,
    hasArea: Boolean,
    onRecolor: (Int) -> Unit,
    onCut: () -> Unit,
    onCopy: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit,
    onRecognizeOcr: (() -> Unit)? = null,
) {
    val strings = LocalAppStrings.current
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        tonalElevation = 8.dp,
        shadowElevation = 10.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (count > 0) {
                Text(
                    text = strings.annotate.lassoSelectedCount(count),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                // Quick selection recolor dots
                listOf(
                    0xFF1B3A6B.toInt(),
                    0xFFDC2626.toInt(),
                    0xFF15803D.toInt(),
                    0xFF7C3AED.toInt(),
                    0xFFFACC15.toInt(),
                ).forEach { argb ->
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape)
                            .clickable { onRecolor(argb) },
                    )
                }
                FilledTonalButton(
                    onClick = onCut,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(strings.annotate.cutAction, style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = onCopy,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(strings.annotate.copyAction, style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = onDuplicate,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(strings.annotate.duplicate, style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onDelete,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(strings.common.delete, style = MaterialTheme.typography.labelMedium)
                }
                if (hasArea && onRecognizeOcr != null) {
                    FilledTonalButton(
                        onClick = onRecognizeOcr,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Default.DocumentScanner, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.annotate.recognizeOcrShort, style = MaterialTheme.typography.labelMedium)
                    }
                }
            } else {
                Icon(
                    imageVector = Icons.Default.DocumentScanner,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = strings.annotate.lassoAreaSelected,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                if (onRecognizeOcr != null) {
                    FilledTonalButton(
                        onClick = onRecognizeOcr,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Default.DocumentScanner, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.annotate.recognizeOcr, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            TextButton(onClick = onClear) {
                Text(strings.common.clear, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
