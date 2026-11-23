package com.lexpira.feature.learning.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.learning.domain.OcclusionRect
import com.lexpira.feature.learning.ImageOcclusionEditorUiState
import com.lexpira.feature.learning.ImageOcclusionEditorViewModel
import kotlin.math.abs
import kotlin.math.min

/**
 * Interactive S Pen & touch Image Occlusion Editor (Phase 6.3).
 *
 * Allows picking a clipped PDF figure excerpt or gallery image, drawing normalized
 * rectangular occlusion masks directly on the diagram, labeling/grouping masks,
 * selecting Hide-One vs Hide-All mode, and generating multi-card FSRS-6 decks.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ImageOcclusionEditorScreen(
    noteId: String? = null,
    excerptId: String? = null,
    onBack: () -> Unit,
    viewModel: ImageOcclusionEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(noteId, excerptId) {
        viewModel.load(noteId = noteId, excerptId = excerptId)
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val bitmap = runCatching {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull() ?: return@rememberLauncherForActivityResult
        viewModel.importGalleryBitmap(bitmap, label = "Gallery Diagram")
    }

    ImageOcclusionEditorContent(
        state = state,
        onBack = onBack,
        onPickGallery = { galleryLauncher.launch("image/*") },
        onSelectExcerpt = viewModel::selectExcerpt,
        onTitleChange = viewModel::updateTitle,
        onExtraNotesChange = viewModel::updateExtraNotes,
        onSelectDeck = viewModel::selectDeck,
        onTagsChange = viewModel::updateTags,
        onToggleTagChip = viewModel::toggleTagChip,
        onSetHideAllMode = viewModel::setHideAllMode,
        onAddMask = viewModel::addMask,
        onSelectMask = viewModel::selectMask,
        onUpdateMaskLabel = viewModel::updateSelectedMaskLabel,
        onSetMaskGroup = viewModel::setSelectedMaskGroup,
        onDeleteMask = viewModel::deleteSelectedMask,
        onSave = viewModel::save,
        onClearMessage = viewModel::clearMessage,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ImageOcclusionEditorContent(
    state: ImageOcclusionEditorUiState,
    onBack: () -> Unit,
    onPickGallery: () -> Unit,
    onSelectExcerpt: (com.lexpira.core.annotation.model.FigureExcerpt) -> Unit,
    onTitleChange: (String) -> Unit,
    onExtraNotesChange: (String) -> Unit,
    onSelectDeck: (String) -> Unit,
    onTagsChange: (String) -> Unit,
    onToggleTagChip: (String) -> Unit,
    onSetHideAllMode: (Boolean) -> Unit,
    onAddMask: (Float, Float, Float, Float) -> Unit,
    onSelectMask: (String?) -> Unit,
    onUpdateMaskLabel: (String) -> Unit,
    onSetMaskGroup: (String?) -> Unit,
    onDeleteMask: () -> Unit,
    onSave: () -> Unit,
    onClearMessage: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val eco = strings.learning.ecosystem
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            onClearMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(eco.imageOcclusionTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.common.back)
                    }
                },
                actions = {
                    Button(
                        onClick = onSave,
                        enabled = !state.saving && state.selectedExcerpt != null && state.masks.isNotEmpty(),
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(eco.saveOcclusionCardsBtn(state.uniqueCardGroupCount))
                    }
                },
            )
        },
    ) { padding ->
        if (state.loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(padding))
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Source diagram picker
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = onPickGallery) {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(eco.pickFromGalleryBtn)
                            }
                            if (state.availableExcerpts.isNotEmpty()) {
                                Text(
                                    text = "${eco.pickClippedFigureBtn} (${state.availableExcerpts.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                            }
                        }
                        if (state.availableExcerpts.isEmpty()) {
                            Text(
                                text = eco.noClippedFiguresHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                state.availableExcerpts.take(12).forEach { excerpt ->
                                    FilterChip(
                                        selected = state.selectedExcerpt?.id == excerpt.id,
                                        onClick = { onSelectExcerpt(excerpt) },
                                        leadingIcon = { Icon(Icons.Default.Crop, contentDescription = null) },
                                        label = { Text(excerpt.caption.take(32)) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Interactive S Pen / Touch Mask Canvas
            if (state.imageFile != null) {
                item {
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = eco.masksCountHeader(state.masks.size, state.uniqueCardGroupCount),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilterChip(
                                        selected = !state.hideAllMode,
                                        onClick = { onSetHideAllMode(false) },
                                        label = { Text(eco.occlusionModeOne) },
                                    )
                                    FilterChip(
                                        selected = state.hideAllMode,
                                        onClick = { onSetHideAllMode(true) },
                                        label = { Text(eco.occlusionModeAll) },
                                    )
                                }
                            }
                            Text(
                                text = eco.occlusionDrawHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            InteractiveOcclusionCanvas(
                                imageFile = state.imageFile,
                                masks = state.masks,
                                selectedMaskId = state.selectedMaskId,
                                onAddMask = onAddMask,
                                onSelectMask = onSelectMask,
                            )
                        }
                    }
                }
            }

            // Selected mask properties (label, group, delete)
            state.selectedMask?.let { selected ->
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = selected.label,
                                onValueChange = onUpdateMaskLabel,
                                label = { Text(eco.maskLabelField) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(eco.maskGroupLabel, style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = selected.groupId == null,
                                    onClick = { onSetMaskGroup(null) },
                                    label = { Text(eco.noGroupChip) },
                                )
                                listOf("G1", "G2", "G3", "G4", "G5").forEach { gid ->
                                    FilterChip(
                                        selected = selected.groupId == gid,
                                        onClick = { onSetMaskGroup(gid) },
                                        label = { Text(gid) },
                                    )
                                }
                            }
                            OutlinedButton(onClick = onDeleteMask) {
                                Icon(Icons.Default.Delete, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(eco.deleteMaskBtn)
                            }
                        }
                    }
                }
            }

            // Metadata: title, extra notes, deck, unified tags
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = state.title,
                            onValueChange = onTitleChange,
                            label = { Text(eco.promptFrontLabel) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.extraNotes,
                            onValueChange = onExtraNotesChange,
                            label = { Text(eco.answerBackLabel) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(eco.selectDeckLabel, style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.decks.forEach { deck ->
                                FilterChip(
                                    selected = state.selectedDeckId == deck.id,
                                    onClick = { onSelectDeck(deck.id) },
                                    label = { Text(deck.title) },
                                )
                            }
                        }
                        OutlinedTextField(
                            value = state.tagsText,
                            onValueChange = onTagsChange,
                            label = { Text(strings.learning.editor.tagsInputLabel) },
                            supportingText = { Text(eco.unifiedTagsHint) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (state.availableTags.isNotEmpty()) {
                            val activeSet = state.tagsText.split(",", ";").map { it.trim().lowercase() }.toSet()
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                state.availableTags.take(15).forEach { tag ->
                                    FilterChip(
                                        selected = tag.lowercase() in activeSet,
                                        onClick = { onToggleTagChip(tag) },
                                        label = { Text("#$tag") },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InteractiveOcclusionCanvas(
    imageFile: java.io.File,
    masks: List<OcclusionRect>,
    selectedMaskId: String?,
    onAddMask: (Float, Float, Float, Float) -> Unit,
    onSelectMask: (String?) -> Unit,
) {
    val bitmap = remember(imageFile.absolutePath, imageFile.lastModified()) {
        runCatching { BitmapFactory.decodeFile(imageFile.absolutePath) }.getOrNull()
    }
    if (bitmap == null) return

    val aspect = (bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()).coerceIn(0.4f, 2.5f)
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragCurrent by remember { mutableStateOf<Offset?>(null) }

    val selectedColor = Color(0xFFE65100)
    val defaultColor = Color(0xFF1565C0)
    val groupPalette = remember {
        mapOf(
            "G1" to Color(0xFF2E7D32),
            "G2" to Color(0xFF6A1B9A),
            "G3" to Color(0xFF00838F),
            "G4" to Color(0xFFC62828),
            "G5" to Color(0xFFEF6C00),
        )
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp)
            .aspectRatio(aspect),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { canvasSize = it }
                .pointerInput(masks, canvasSize) {
                    detectTapGestures { offset ->
                        if (canvasSize.width <= 0 || canvasSize.height <= 0) return@detectTapGestures
                        val nx = offset.x / canvasSize.width.toFloat()
                        val ny = offset.y / canvasSize.height.toFloat()
                        val hit = masks.lastOrNull { m ->
                            nx in m.x..(m.x + m.width) && ny in m.y..(m.y + m.height)
                        }
                        onSelectMask(hit?.id)
                    }
                }
                .pointerInput(canvasSize) {
                    detectDragGestures(
                        onDragStart = { start ->
                            dragStart = start
                            dragCurrent = start
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            dragCurrent = change.position
                        },
                        onDragCancel = {
                            dragStart = null
                            dragCurrent = null
                        },
                        onDragEnd = {
                            val s = dragStart
                            val e = dragCurrent
                            dragStart = null
                            dragCurrent = null
                            if (s != null && e != null && canvasSize.width > 0 && canvasSize.height > 0) {
                                val wPx = abs(e.x - s.x)
                                val hPx = abs(e.y - s.y)
                                val nw = wPx / canvasSize.width.toFloat()
                                val nh = hPx / canvasSize.height.toFloat()
                                if (nw >= 0.025f && nh >= 0.025f) {
                                    val nx = (min(s.x, e.x) / canvasSize.width.toFloat()).coerceIn(0f, 0.97f)
                                    val ny = (min(s.y, e.y) / canvasSize.height.toFloat()).coerceIn(0f, 0.97f)
                                    onAddMask(nx, ny, nw, nh)
                                }
                            }
                        },
                    )
                },
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize(),
            )
            Canvas(modifier = Modifier.fillMaxSize()) {
                for (mask in masks) {
                    val isSelected = mask.id == selectedMaskId
                    val baseColor = mask.groupId?.let { groupPalette[it] } ?: defaultColor
                    val fillColor = if (isSelected) selectedColor else baseColor
                    val topLeft = Offset(mask.x * size.width, mask.y * size.height)
                    val rectSize = Size(mask.width * size.width, mask.height * size.height)
                    drawRect(
                        color = fillColor.copy(alpha = if (isSelected) 0.58f else 0.42f),
                        topLeft = topLeft,
                        size = rectSize,
                    )
                    drawRect(
                        color = if (isSelected) Color(0xFFFFD54F) else fillColor,
                        topLeft = topLeft,
                        size = rectSize,
                        style = Stroke(width = if (isSelected) 5f else 2.5f),
                    )
                }
                val s = dragStart
                val e = dragCurrent
                if (s != null && e != null) {
                    val left = min(s.x, e.x)
                    val top = min(s.y, e.y)
                    val w = abs(e.x - s.x)
                    val h = abs(e.y - s.y)
                    drawRect(
                        color = selectedColor.copy(alpha = 0.28f),
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                    )
                    drawRect(
                        color = selectedColor,
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        style = Stroke(
                            width = 3f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)),
                        ),
                    )
                }
            }
        }
    }
}
