package com.lexpira.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.FormatAlignRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.pdf.PdfPoint
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.document.PageRect
import com.lexpira.core.input.HoverButtonScrollController
import com.lexpira.core.input.WorkspaceDocumentMode
import com.lexpira.core.pdf.PdfReaderView
import com.lexpira.core.pdfedit.BatchOcrProgress
import com.lexpira.core.pdfedit.CachedOcrPageResult
import com.lexpira.core.pdfedit.FormCompatibilityStatus
import com.lexpira.core.pdfedit.InterruptedSessionInfo
import com.lexpira.core.pdfedit.PdfAccessState
import com.lexpira.core.pdfedit.PdfBasicShapeKind
import com.lexpira.core.pdfedit.PdfFormFieldType
import com.lexpira.core.pdfedit.PdfFormFieldUpdate
import com.lexpira.core.pdfedit.PdfFormInspection
import com.lexpira.core.pdfedit.PdfPageRectDto
import com.lexpira.core.pdfedit.PdfSecurityInspection
import com.lexpira.core.pdfedit.PdfTextAlignment
import com.lexpira.core.pdfedit.PdfTextBoxSpec
import com.lexpira.core.pdfedit.SplitStrategy
import kotlin.math.roundToInt

/**
 * Compact 4-mode document switcher (`READ | ANNOTATE | EDIT | PAGES`) designed for tablet top bars.
 */
@Composable
fun WorkspaceModeSwitcher(
    currentMode: WorkspaceDocumentMode,
    hasUnsavedChanges: Boolean,
    pendingCount: Int,
    onSelectMode: (WorkspaceDocumentMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pe = LocalAppStrings.current.reader.pdfEdit
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val entries = listOf(
            Triple(WorkspaceDocumentMode.READ, pe.modeRead, Icons.AutoMirrored.Filled.MenuBook),
            Triple(WorkspaceDocumentMode.ANNOTATE, pe.modeAnnotate, Icons.Default.Draw),
            Triple(WorkspaceDocumentMode.EDIT, pe.modeEdit, Icons.Default.Edit),
            Triple(WorkspaceDocumentMode.PAGES, pe.modePages, Icons.Default.GridView),
        )
        entries.forEach { (mode, label, icon) ->
            FilterChip(
                selected = currentMode == mode,
                onClick = { onSelectMode(mode) },
                leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp)) },
                label = { Text(label, maxLines = 1) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )
        }
        if (hasUnsavedChanges && pendingCount > 0) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
            ) {
                Text(
                    text = pe.unsavedChangesBadge(pendingCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

/**
 * Minimal translucent edge pill (`↑` / `↓`) shown while the user scrolls with the S Pen hover
 * side button (`HoverButtonScrollController`).
 */
@Composable
fun HoverButtonScrollEdgeIndicator(
    direction: HoverButtonScrollController.ScrollDirection,
    modifier: Modifier = Modifier,
) {
    if (direction == HoverButtonScrollController.ScrollDirection.NONE) return
    val pe = LocalAppStrings.current.reader.pdfEdit
    val isUp = direction == HoverButtonScrollController.ScrollDirection.UP
    Box(modifier = modifier.fillMaxSize().padding(14.dp)) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.78f),
            tonalElevation = 4.dp,
            modifier = Modifier.align(if (isUp) Alignment.TopCenter else Alignment.BottomCenter),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Icon(
                    imageVector = if (isUp) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                    contentDescription = if (isUp) pe.hoverScrollUpIndicator else pe.hoverScrollDownIndicator,
                    tint = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = if (isUp) pe.hoverScrollUpIndicator else pe.hoverScrollDownIndicator,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                )
            }
        }
    }
}

/**
 * Security/signature & interrupted-session recovery banners shown non-intrusively at the top of
 * the editor when applicable.
 */
@Composable
fun PdfSecurityAndRecoveryBanners(
    security: PdfSecurityInspection?,
    signedAcknowledged: Boolean,
    interruptedSessions: List<InterruptedSessionInfo>,
    onAcknowledgeSigned: () -> Unit,
    onRecoverSession: (String) -> Unit,
    onDiscardInterrupted: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val pe = strings.reader.pdfEdit
    Column(modifier = modifier.fillMaxWidth()) {
        val latestInterrupted = interruptedSessions.firstOrNull()
        if (latestInterrupted != null) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        text = pe.recoverSessionBody(latestInterrupted.pendingOperationCount),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onDiscardInterrupted(latestInterrupted.sessionId) }) {
                        Text(pe.discardChangesBtn)
                    }
                    Button(onClick = { onRecoverSession(latestInterrupted.sessionId) }) {
                        Text(pe.recoverSessionBtn)
                    }
                }
            }
        }
        if (security != null && security.isDigitallySigned && !signedAcknowledged) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(
                        Icons.Default.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            pe.signedDocBannerTitle,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            pe.signedDocBannerBody,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    TextButton(onClick = onAcknowledgeSigned) {
                        Text(strings.common.ok)
                    }
                }
            }
        }
        if (security != null &&
            (security.accessState == PdfAccessState.EDITING_NOT_ALLOWED ||
                security.accessState == PdfAccessState.UNSUPPORTED_ENCRYPTION)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(pe.editingRestrictedBanner, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/**
 * Compact `EDIT` mode toolbar docked cleanly above the PDF viewport.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfEditModeToolbar(
    uiState: PdfEditUiState,
    onAddTextBox: () -> Unit,
    onAddImage: () -> Unit,
    onAddShape: (PdfBasicShapeKind) -> Unit,
    onOpenForms: () -> Unit,
    onOpenBatchOcr: () -> Unit,
    onImportThirdPartyAnnotations: () -> Unit,
    onOpenMergeSplit: () -> Unit,
    onShowNativeTextUnavailable: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSaveRevision: () -> Unit,
    onSaveAsCopy: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val pe = strings.reader.pdfEdit
    val editingBlocked = uiState.securityInspection?.editingAllowed == false

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AssistChip(
                    onClick = onAddTextBox,
                    enabled = !uiState.isBusy && !editingBlocked,
                    leadingIcon = { Icon(Icons.Default.TextFields, null, Modifier.size(16.dp)) },
                    label = { Text(pe.addTextBoxBtn) },
                )
                AssistChip(
                    onClick = onAddImage,
                    enabled = !uiState.isBusy && !editingBlocked,
                    leadingIcon = { Icon(Icons.Default.Image, null, Modifier.size(16.dp)) },
                    label = { Text(pe.addImageBtn) },
                )
                AssistChip(
                    onClick = { onAddShape(PdfBasicShapeKind.SQUARE) },
                    enabled = !uiState.isBusy && !editingBlocked,
                    leadingIcon = { Icon(Icons.Default.CropSquare, null, Modifier.size(16.dp)) },
                    label = { Text(pe.addShapeBtn) },
                )
                val formCount = uiState.formInspection?.fields?.size ?: 0
                AssistChip(
                    onClick = onOpenForms,
                    enabled = !uiState.isBusy,
                    leadingIcon = { Icon(Icons.Default.CheckBox, null, Modifier.size(16.dp)) },
                    label = { Text(if (formCount > 0) "${pe.formsBtn} ($formCount)" else pe.formsBtn) },
                )
                AssistChip(
                    onClick = onOpenBatchOcr,
                    enabled = !uiState.isBusy,
                    leadingIcon = { Icon(Icons.Default.DocumentScanner, null, Modifier.size(16.dp)) },
                    label = { Text(pe.batchOcrBtn) },
                )
                AssistChip(
                    onClick = onImportThirdPartyAnnotations,
                    enabled = !uiState.isBusy,
                    leadingIcon = { Icon(Icons.Default.UploadFile, null, Modifier.size(16.dp)) },
                    label = { Text(pe.importPdfAnnsBtn) },
                )
                AssistChip(
                    onClick = onOpenMergeSplit,
                    enabled = !uiState.isBusy,
                    leadingIcon = { Icon(Icons.Default.CallSplit, null, Modifier.size(16.dp)) },
                    label = { Text(pe.mergeSplitBtn) },
                )
                // Explicitly disabled/honest native PDF text editing action (never fakes with white boxes).
                AssistChip(
                    onClick = onShowNativeTextUnavailable,
                    leadingIcon = { Icon(Icons.Default.Warning, null, Modifier.size(15.dp)) },
                    label = { Text("Edit PDF text (Info)") },
                )

                IconButton(onClick = onUndo, enabled = uiState.canUndo && !uiState.isBusy, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = strings.common.undo, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onRedo, enabled = uiState.canRedo && !uiState.isBusy, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = strings.common.redo, modifier = Modifier.size(18.dp))
                }
                if (uiState.hasUnsavedChanges) {
                    TextButton(onClick = onDiscard, enabled = !uiState.isBusy) {
                        Text(pe.discardChangesBtn)
                    }
                    OutlinedButton(onClick = onSaveRevision, enabled = !uiState.isBusy) {
                        Icon(Icons.Default.Save, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(pe.saveWorkingBtn)
                    }
                }
                Button(onClick = onSaveAsCopy, enabled = !uiState.isBusy) {
                    Icon(Icons.Default.FileDownload, null, Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(pe.saveAsCopyBtn)
                }
            }
            if (uiState.isBusy) {
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/**
 * Interactive `EDIT` mode overlay projecting FreeText boxes into live viewport coordinates with
 * S Pen / touch tap selection, drag-to-move, bottom-right resize handle, and quick edit actions.
 */
@Composable
fun PdfObjectEditOverlay(
    readerView: PdfReaderView?,
    viewportTick: Int,
    textBoxes: List<PdfTextBoxSpec>,
    selectedObjectId: String?,
    onSelectObject: (String?) -> Unit,
    onEditTextBox: (PdfTextBoxSpec) -> Unit,
    onMoveOrResizeTextBox: (PdfTextBoxSpec) -> Unit,
    onDuplicateTextBox: (PdfTextBoxSpec) -> Unit,
    onDeleteTextBox: (PdfTextBoxSpec) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (readerView == null || textBoxes.isEmpty()) return
    val density = LocalDensity.current
    val zoom = remember(viewportTick, readerView) { readerView.zoom.coerceAtLeast(0.1f) }

    Box(modifier = modifier.fillMaxSize()) {
        for (tb in textBoxes) {
            val tl = remember(viewportTick, tb) {
                readerView.pdfToView(PdfPoint(tb.pageIndex, tb.rect.left, tb.rect.top))
            } ?: continue
            val br = remember(viewportTick, tb) {
                readerView.pdfToView(PdfPoint(tb.pageIndex, tb.rect.right, tb.rect.bottom))
            } ?: continue
            val widthPx = (br.x - tl.x).coerceAtLeast(48f)
            val heightPx = (br.y - tl.y).coerceAtLeast(28f)
            val isSelected = selectedObjectId == tb.objectId

            var dragOffsetX by remember(tb.objectId, tb.rect) { mutableFloatStateOf(0f) }
            var dragOffsetY by remember(tb.objectId, tb.rect) { mutableFloatStateOf(0f) }
            var resizeDeltaW by remember(tb.objectId, tb.rect) { mutableFloatStateOf(0f) }
            var resizeDeltaH by remember(tb.objectId, tb.rect) { mutableFloatStateOf(0f) }

            val curW = (widthPx + resizeDeltaW).coerceAtLeast(48f)
            val curH = (heightPx + resizeDeltaH).coerceAtLeast(28f)

            Box(
                modifier = Modifier
                    .offset { IntOffset((tl.x + dragOffsetX).roundToInt(), (tl.y + dragOffsetY).roundToInt()) }
                    .size(
                        width = with(density) { curW.toDp() },
                        height = with(density) { curH.toDp() },
                    )
                    .background(
                        color = tb.backgroundColorArgb?.let { Color(it).copy(alpha = tb.opacity) } ?: Color.Transparent,
                        shape = RoundedCornerShape(4.dp),
                    )
                    .border(
                        width = if (isSelected) 2.dp else tb.borderWidthPt.coerceAtLeast(0.5f).dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary
                        else tb.borderColorArgb?.let { Color(it) } ?: MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(4.dp),
                    )
                    .pointerInput(tb.objectId) {
                        detectTapGestures(
                            onTap = { onSelectObject(tb.objectId) },
                            onDoubleTap = { onEditTextBox(tb) },
                        )
                    }
                    .pointerInput(tb.objectId, zoom, tb.rect) {
                        detectDragGestures(
                            onDragStart = { onSelectObject(tb.objectId) },
                            onDrag = { change, amount ->
                                change.consume()
                                dragOffsetX += amount.x
                                dragOffsetY += amount.y
                            },
                            onDragEnd = {
                                val dxPt = dragOffsetX / zoom
                                val dyPt = dragOffsetY / zoom
                                dragOffsetX = 0f
                                dragOffsetY = 0f
                                if (kotlin.math.abs(dxPt) > 1f || kotlin.math.abs(dyPt) > 1f) {
                                    onMoveOrResizeTextBox(
                                        tb.copy(
                                            rect = PdfPageRectDto(
                                                left = (tb.rect.left + dxPt).coerceAtLeast(0f),
                                                top = (tb.rect.top + dyPt).coerceAtLeast(0f),
                                                right = (tb.rect.right + dxPt).coerceAtLeast(24f),
                                                bottom = (tb.rect.bottom + dyPt).coerceAtLeast(16f),
                                            ),
                                        ),
                                    )
                                }
                            },
                            onDragCancel = {
                                dragOffsetX = 0f
                                dragOffsetY = 0f
                            },
                        )
                    }
                    .padding(4.dp),
            ) {
                Text(
                    text = tb.text,
                    color = Color(tb.textColorArgb).copy(alpha = tb.opacity),
                    fontSize = (tb.fontSizePt * zoom * 0.65f).coerceIn(8f, 36f).sp,
                    textAlign = when (tb.alignment) {
                        PdfTextAlignment.LEFT -> TextAlign.Start
                        PdfTextAlignment.CENTER -> TextAlign.Center
                        PdfTextAlignment.RIGHT -> TextAlign.End
                    },
                    modifier = Modifier.fillMaxSize(),
                    overflow = TextOverflow.Ellipsis,
                )

                if (isSelected) {
                    // Bottom-right corner resize handle
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .border(2.dp, Color.White, CircleShape)
                            .pointerInput(tb.objectId, zoom, tb.rect) {
                                detectDragGestures(
                                    onDrag = { change, amount ->
                                        change.consume()
                                        resizeDeltaW += amount.x
                                        resizeDeltaH += amount.y
                                    },
                                    onDragEnd = {
                                        val dwPt = resizeDeltaW / zoom
                                        val dhPt = resizeDeltaH / zoom
                                        resizeDeltaW = 0f
                                        resizeDeltaH = 0f
                                        if (kotlin.math.abs(dwPt) > 1f || kotlin.math.abs(dhPt) > 1f) {
                                            onMoveOrResizeTextBox(
                                                tb.copy(
                                                    rect = PdfPageRectDto(
                                                        left = tb.rect.left,
                                                        top = tb.rect.top,
                                                        right = (tb.rect.right + dwPt).coerceAtLeast(tb.rect.left + 36f),
                                                        bottom = (tb.rect.bottom + dhPt).coerceAtLeast(tb.rect.top + 24f),
                                                    ),
                                                ),
                                            )
                                        }
                                    },
                                    onDragCancel = {
                                        resizeDeltaW = 0f
                                        resizeDeltaH = 0f
                                    },
                                )
                            },
                    )
                }
            }

            if (isSelected) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    tonalElevation = 6.dp,
                    shadowElevation = 4.dp,
                    modifier = Modifier.offset {
                        IntOffset(
                            (tl.x + dragOffsetX).roundToInt().coerceAtLeast(8),
                            ((tl.y + dragOffsetY) - 44f).roundToInt().coerceAtLeast(8),
                        )
                    },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { onEditTextBox(tb) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit text box", modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = { onDuplicateTextBox(tb) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Duplicate text box", modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = { onDeleteTextBox(tb) }, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Delete text box",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dialog for creating or styling a standard PDF `/FreeText` box.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FreeTextEditorDialog(
    initial: PdfTextBoxSpec,
    onSave: (PdfTextBoxSpec) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val pe = strings.reader.pdfEdit
    var text by remember(initial) { mutableStateOf(initial.text) }
    var fontSize by remember(initial) { mutableFloatStateOf(initial.fontSizePt) }
    var alignment by remember(initial) { mutableStateOf(initial.alignment) }
    var textColor by remember(initial) { mutableStateOf(initial.textColorArgb) }
    var bgColor by remember(initial) { mutableStateOf(initial.backgroundColorArgb) }
    var borderWidth by remember(initial) { mutableFloatStateOf(initial.borderWidthPt) }
    var opacity by remember(initial) { mutableFloatStateOf(initial.opacity) }

    val textPalette = listOf(0xFF111827L, 0xFF1D4ED8L, 0xFFB91C1CL, 0xFF15803DL, 0xFF6D28D9L)
    val bgPalette = listOf<Long?>(null, 0xFFFFFDE7L, 0xFFEFF6FFL, 0xFFF0FDF4L, 0xFFFFFFFFL)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pe.textBoxEditorTitle) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text(pe.textBoxPlaceholder) },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Font size: ${fontSize.roundToInt()} pt", style = MaterialTheme.typography.labelMedium)
                Slider(value = fontSize, onValueChange = { fontSize = it }, valueRange = 8f..36f)

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = alignment == PdfTextAlignment.LEFT,
                        onClick = { alignment = PdfTextAlignment.LEFT },
                        label = { Icon(Icons.AutoMirrored.Filled.FormatAlignLeft, "Left", Modifier.size(16.dp)) },
                    )
                    FilterChip(
                        selected = alignment == PdfTextAlignment.CENTER,
                        onClick = { alignment = PdfTextAlignment.CENTER },
                        label = { Icon(Icons.Default.FormatAlignCenter, "Center", Modifier.size(16.dp)) },
                    )
                    FilterChip(
                        selected = alignment == PdfTextAlignment.RIGHT,
                        onClick = { alignment = PdfTextAlignment.RIGHT },
                        label = { Icon(Icons.AutoMirrored.Filled.FormatAlignRight, "Right", Modifier.size(16.dp)) },
                    )
                }

                Text("Text color", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    textPalette.forEach { c ->
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .border(
                                    width = if (textColor == c) 3.dp else 1.dp,
                                    color = if (textColor == c) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape,
                                )
                                .clickable { textColor = c },
                        )
                    }
                }

                Text("Background", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    bgPalette.forEach { c ->
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(c?.let { Color(it) } ?: Color.Transparent)
                                .border(
                                    width = if (bgColor == c) 3.dp else 1.dp,
                                    color = if (bgColor == c) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape,
                                )
                                .clickable { bgColor = c },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (c == null) Icon(Icons.Default.Close, "None", Modifier.size(14.dp))
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Border", style = MaterialTheme.typography.labelMedium)
                    Switch(checked = borderWidth > 0f, onCheckedChange = { borderWidth = if (it) 1f else 0f })
                }

                Text("Opacity: ${(opacity * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
                Slider(value = opacity, onValueChange = { opacity = it }, valueRange = 0.25f..1f)
            }
        },
        confirmButton = {
            Button(
                enabled = text.isNotBlank(),
                onClick = {
                    onSave(
                        initial.copy(
                            text = text.trim(),
                            fontSizePt = fontSize,
                            alignment = alignment,
                            textColorArgb = textColor,
                            backgroundColorArgb = bgColor,
                            borderWidthPt = borderWidth,
                            borderColorArgb = if (borderWidth > 0f) 0xFF64748B else null,
                            opacity = opacity,
                        ),
                    )
                },
            ) {
                Text(strings.common.save)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
        },
    )
}

/**
 * Structured AcroForm inspector and filler sheet (supports Text, Multiline, Checkbox, Radio,
 * ComboBox, ListBox, Required/ReadOnly badges, XFA & JS warnings, and opt-in flatten toggle).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AcroFormInspectorSheet(
    inspection: PdfFormInspection?,
    flattenOnExport: Boolean,
    onToggleFlatten: (Boolean) -> Unit,
    onApplyUpdates: (List<PdfFormFieldUpdate>) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val pe = strings.reader.pdfEdit
    val fields = inspection?.fields.orEmpty()
    val textValues = remember(fields) {
        mutableStateMapOf<String, String>().apply {
            fields.forEach { put(it.fullyQualifiedName, it.currentValue) }
        }
    }
    val checkValues = remember(fields) {
        mutableStateMapOf<String, Boolean>().apply {
            fields.forEach { put(it.fullyQualifiedName, it.isChecked) }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(pe.formInspectorTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            if (inspection?.hasXfa == true) {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(8.dp)) {
                    Text(pe.xfaUnsupportedBanner, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
            }
            if (inspection?.hasEmbeddedJavaScript == true) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
                    Text(pe.jsIgnoredBanner, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
            }

            if (fields.isEmpty()) {
                Text(pe.formEmptyHint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val distinctFields = fields.distinctBy { it.fullyQualifiedName }
                    items(distinctFields, key = { it.fullyQualifiedName }) { field ->
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = field.alternateLabel ?: field.fieldName,
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text("p.${field.pageIndex + 1}", style = MaterialTheme.typography.labelSmall)
                                    if (field.isRequired) {
                                        Text("*", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                                    }
                                    if (field.isReadOnly) {
                                        Text("RO", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                when (field.type) {
                                    PdfFormFieldType.TEXT,
                                    PdfFormFieldType.MULTILINE_TEXT,
                                    -> {
                                        OutlinedTextField(
                                            value = textValues[field.fullyQualifiedName].orEmpty(),
                                            onValueChange = { textValues[field.fullyQualifiedName] = it },
                                            enabled = !field.isReadOnly,
                                            singleLine = field.type == PdfFormFieldType.TEXT,
                                            minLines = if (field.type == PdfFormFieldType.MULTILINE_TEXT) 2 else 1,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                    PdfFormFieldType.CHECKBOX -> {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(
                                                checked = checkValues[field.fullyQualifiedName] == true,
                                                enabled = !field.isReadOnly,
                                                onCheckedChange = { checkValues[field.fullyQualifiedName] = it },
                                            )
                                            Text(if (checkValues[field.fullyQualifiedName] == true) "Checked" else "Unchecked")
                                        }
                                    }
                                    PdfFormFieldType.RADIO,
                                    PdfFormFieldType.COMBOBOX,
                                    PdfFormFieldType.LISTBOX,
                                    -> {
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            field.options.forEach { opt ->
                                                val selected = textValues[field.fullyQualifiedName] == opt
                                                FilterChip(
                                                    selected = selected,
                                                    enabled = !field.isReadOnly,
                                                    onClick = { textValues[field.fullyQualifiedName] = opt },
                                                    label = { Text(opt) },
                                                )
                                            }
                                        }
                                    }
                                    else -> {
                                        Text(
                                            text = "Field type: ${field.type.name} (read-only)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(pe.formFlattenExportLabel, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Switch(checked = flattenOnExport, onCheckedChange = onToggleFlatten)
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = inspection?.compatibility != FormCompatibilityStatus.XFA_UNSUPPORTED,
                        onClick = {
                            val updates = fields.distinctBy { it.fullyQualifiedName }
                                .filter { !it.isReadOnly }
                                .mapNotNull { f ->
                                    when (f.type) {
                                        PdfFormFieldType.TEXT, PdfFormFieldType.MULTILINE_TEXT ->
                                            PdfFormFieldUpdate(f.fullyQualifiedName, textValue = textValues[f.fullyQualifiedName])
                                        PdfFormFieldType.CHECKBOX ->
                                            PdfFormFieldUpdate(f.fullyQualifiedName, checked = checkValues[f.fullyQualifiedName])
                                        PdfFormFieldType.RADIO, PdfFormFieldType.COMBOBOX, PdfFormFieldType.LISTBOX -> {
                                            val chosen = textValues[f.fullyQualifiedName].orEmpty()
                                            PdfFormFieldUpdate(
                                                f.fullyQualifiedName,
                                                textValue = chosen,
                                                selectedOptions = listOfNotNull(chosen.takeIf { it.isNotBlank() }),
                                            )
                                        }
                                        else -> null
                                    }
                                }
                            onApplyUpdates(updates)
                            onDismiss()
                        },
                    ) {
                        Text(pe.formApplyBtn)
                    }
                }
            }
        }
    }
}

/**
 * Document-level OCR batch runner, OCR text correction editor, and Verified Searchable PDF exporter.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentOcrSheet(
    currentPageIndex: Int,
    pageCount: Int,
    progress: BatchOcrProgress,
    cachedPages: List<CachedOcrPageResult>,
    onRunCurrentPage: () -> Unit,
    onRunAllPages: () -> Unit,
    onCancelOcr: () -> Unit,
    onSaveCorrection: (pageIndex: Int, correctedText: String) -> Unit,
    onExportSearchablePdf: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val pe = strings.reader.pdfEdit
    val currentCached = cachedPages.firstOrNull { it.pageIndex == currentPageIndex }
    var editableText by remember(currentCached?.extractedText, currentPageIndex) {
        mutableStateOf(currentCached?.extractedText.orEmpty())
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(pe.batchOcrTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            if (progress.running) {
                LinearProgressIndicator(
                    progress = {
                        if (progress.totalPages > 0) progress.completedPages.toFloat() / progress.totalPages.toFloat() else 0f
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "OCR page ${progress.completedPages + 1} / ${progress.totalPages}…",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onCancelOcr) { Text(strings.common.cancel) }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRunCurrentPage) {
                        Text("${pe.batchOcrCurrentPage} (${currentPageIndex + 1})")
                    }
                    OutlinedButton(onClick = onRunAllPages, enabled = pageCount > 0) {
                        Text("${pe.batchOcrAllPages} ($pageCount)")
                    }
                }
            }

            Text(
                text = "Cached OCR pages: ${cachedPages.size} / $pageCount",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (currentCached != null) {
                Text(
                    text = "${pe.batchOcrCorrectionLabel} · ${currentCached.readingOrderMode.name}",
                    style = MaterialTheme.typography.labelSmall,
                )
                OutlinedTextField(
                    value = editableText,
                    onValueChange = { editableText = it },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = editableText != currentCached.extractedText,
                        onClick = { onSaveCorrection(currentPageIndex, editableText) },
                    ) {
                        Text(pe.batchOcrSaveCorrection)
                    }
                }
            }

            HorizontalDivider()
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(strings.common.close) }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = cachedPages.isNotEmpty() && !progress.running,
                    onClick = onExportSearchablePdf,
                ) {
                    Icon(Icons.Default.FileDownload, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(pe.batchOcrExportSearchable)
                }
            }
        }
    }
}

/**
 * Two-tab Merge & Split dialog with compatibility preview and preservation summary.
 */
@Composable
fun PdfMergeSplitDialog(
    uiState: PdfEditUiState,
    currentDocTitle: String,
    onIncludeCurrentDoc: () -> Unit,
    onPickMergePdfs: () -> Unit,
    onReorderMerge: (Int, Int) -> Unit,
    onRemoveMerge: (Int) -> Unit,
    onRunMerge: () -> Unit,
    onPreviewSplit: (SplitStrategy) -> Unit,
    onRunSplitExtract: (rangeExpression: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val pe = strings.reader.pdfEdit
    var selectedTab by remember { mutableIntStateOf(0) }
    var splitRangeInput by remember { mutableStateOf("1-${uiState.pageItems.size.coerceAtLeast(1)}") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pe.mergeSplitBtn) },
        text = {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text(pe.mergeTabTitle) })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text(pe.splitTabTitle) })
                }

                if (selectedTab == 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onIncludeCurrentDoc) { Text("+ Current") }
                        OutlinedButton(onClick = onPickMergePdfs) { Text(pe.mergeAddPdfsBtn) }
                    }
                    LazyColumn(modifier = Modifier.heightIn(max = 180.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        itemsIndexed(uiState.mergeSources) { idx, src ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Text("${idx + 1}. ${src.displayName}", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { onReorderMerge(idx, idx - 1) }, enabled = idx > 0, modifier = Modifier.size(26.dp)) {
                                        Icon(Icons.Default.KeyboardArrowUp, "Move up", Modifier.size(16.dp))
                                    }
                                    IconButton(onClick = { onReorderMerge(idx, idx + 1) }, enabled = idx < uiState.mergeSources.lastIndex, modifier = Modifier.size(26.dp)) {
                                        Icon(Icons.Default.KeyboardArrowDown, "Move down", Modifier.size(16.dp))
                                    }
                                    IconButton(onClick = { onRemoveMerge(idx) }, modifier = Modifier.size(26.dp)) {
                                        Icon(Icons.Default.Close, "Remove", Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                    uiState.mergeReport?.let { rep ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Total output pages: ${rep.totalOutputPages} · Annotations: ${rep.totalAnnotationsCount}", style = MaterialTheme.typography.labelMedium)
                                if (rep.hasMixedPageSizes) Text("• Mixed page sizes preserved per page", style = MaterialTheme.typography.bodySmall)
                                if (rep.hasOutlines) Text("• Document bookmarks/outlines present", style = MaterialTheme.typography.bodySmall)
                                rep.unsupportedFeatures.forEach { warn ->
                                    Text("• $warn", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                } else {
                    Text(currentDocTitle, style = MaterialTheme.typography.labelMedium)
                    OutlinedTextField(
                        value = splitRangeInput,
                        onValueChange = { splitRangeInput = it },
                        label = { Text(pe.splitByRangeLabel) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(
                        onClick = {
                            val total = uiState.pageItems.size.coerceAtLeast(1)
                            val parsed = com.lexpira.core.pdf.ExportPageRangeParser.parse(splitRangeInput, total).getOrNull()
                            if (parsed != null) onPreviewSplit(SplitStrategy.SelectedPages(parsed))
                        },
                    ) {
                        Text("Preview preservation summary")
                    }
                    uiState.splitSummary?.let { sum ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("Preserved in split PDF:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                sum.preservedInPdf.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                                Text("Stays safely in original Lexpira document:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                sum.staysInOriginalLexpiraDocument.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (selectedTab == 0) {
                Button(enabled = uiState.mergeSources.size >= 2 && !uiState.isBusy, onClick = onRunMerge) {
                    Text(pe.mergeRunBtn)
                }
            } else {
                Button(enabled = splitRangeInput.isNotBlank() && !uiState.isBusy, onClick = { onRunSplitExtract(splitRangeInput) }) {
                    Text(pe.splitRunBtn)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.close) }
        },
    )
}

/**
 * Honest explanation dialog when the user taps the disabled "Edit Existing PDF Text" control.
 * Never fakes text editing with white rectangles; offers 1-tap standard `FreeText` insertion instead.
 */
@Composable
fun NativePdfTextEditingUnavailableDialog(
    onInsertFreeTextInstead: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val pe = strings.reader.pdfEdit
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pe.editExistingTextDisabledTitle) },
        text = { Text(pe.editExistingTextDisabledBody, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(onClick = { onDismiss(); onInsertFreeTextInstead() }) {
                Text(pe.useTextBoxInsteadBtn)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.close) }
        },
    )
}
