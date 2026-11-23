package com.lexpira.feature.research.graph

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lexpira.core.annotation.graph.GraphNode
import com.lexpira.core.annotation.graph.KnowledgeGraph
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationRelation
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType
import com.lexpira.core.designsystem.LocalAppStrings
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Color coding for semantic argument and citation edges. */
fun relationEdgeColor(type: RelationType): Color = when (type) {
    RelationType.SUPPORTS -> Color(0xFF2E7D32)
    RelationType.CONTRADICTS -> Color(0xFFC62828)
    RelationType.EXPLAINS -> Color(0xFF1565C0)
    RelationType.DERIVED_FROM -> Color(0xFF6A1B9A)
    RelationType.REFERENCES -> Color(0xFF00838F)
    RelationType.RELATED_TO -> Color(0xFF546E7A)
    RelationType.COMMENTS_ON -> Color(0xFF6D4C41)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KnowledgeGraphScreen(
    onBack: () -> Unit,
    onEditNote: (annotationId: String) -> Unit,
    onNavigateToSource: (documentId: String, pageIndex: Int) -> Unit,
    viewModel: KnowledgeGraphViewModel = hiltViewModel(),
) {
    val strings = LocalAppStrings.current
    val w2 = strings.research.workspace2
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var showAddRelation by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        val msg = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(w2.graphTitle) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = strings.common.back },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                actions = {
                    IconButton(
                        onClick = { zoom = (zoom / 1.25f).coerceIn(0.4f, 2.5f) },
                        modifier = Modifier
                            .size(44.dp)
                            .semantics { contentDescription = w2.graphZoomOutDesc },
                    ) {
                        Icon(Icons.Default.ZoomOut, contentDescription = null)
                    }
                    IconButton(
                        onClick = { zoom = (zoom * 1.25f).coerceIn(0.4f, 2.5f) },
                        modifier = Modifier
                            .size(44.dp)
                            .semantics { contentDescription = w2.graphZoomInDesc },
                    ) {
                        Icon(Icons.Default.ZoomIn, contentDescription = null)
                    }
                    IconButton(
                        onClick = { zoom = 1f; pan = Offset.Zero },
                        modifier = Modifier
                            .size(44.dp)
                            .semantics { contentDescription = w2.graphResetViewDesc },
                    ) {
                        Icon(Icons.Default.CenterFocusStrong, contentDescription = null)
                    }
                    IconButton(
                        onClick = { showAddRelation = true },
                        enabled = state.allNotes.size >= 2,
                        modifier = Modifier
                            .size(44.dp)
                            .semantics { contentDescription = strings.research.addRelationBtn },
                    ) {
                        Icon(Icons.Default.AddLink, contentDescription = null)
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            // Color-coded relation filter chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KnowledgeGraphViewModel.DEFAULT_GRAPH_RELATIONS.forEach { relType ->
                    val selected = relType in state.activeRelationTypes
                    val edgeColor = relationEdgeColor(relType)
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.toggleRelationType(relType) },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(edgeColor, CircleShape),
                            )
                        },
                        label = { Text(strings.relationTypeLabel(relType.name)) },
                    )
                }
                FilterChip(
                    selected = state.showIsolatedNodes,
                    onClick = viewModel::toggleShowIsolatedNodes,
                    label = { Text(strings.research.allDocuments) },
                )
            }
            HorizontalDivider()

            when {
                state.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                state.graph.nodes.isEmpty() -> Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = w2.graphEmpty,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val wide = maxWidth >= 840.dp
                    if (wide) {
                        Row(Modifier.fillMaxSize()) {
                            KnowledgeGraphCanvas(
                                graph = state.graph,
                                selectedNodeKey = state.selectedNodeKey,
                                zoom = zoom,
                                pan = pan,
                                onTransform = { panDelta, zoomFactor ->
                                    zoom = (zoom * zoomFactor).coerceIn(0.4f, 2.5f)
                                    pan += panDelta
                                },
                                onSelectNode = viewModel::selectNode,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.outlineVariant),
                            )
                            NodeInspectorPanel(
                                node = state.selectedNode,
                                annotation = state.selectedAnnotation,
                                relations = state.selectedRelations,
                                graph = state.graph,
                                onSelectNode = viewModel::selectNode,
                                onRemoveRelation = viewModel::removeRelation,
                                onOpenAddRelation = { showAddRelation = true },
                                onEditNote = onEditNote,
                                onNavigateToSource = onNavigateToSource,
                                modifier = Modifier
                                    .width(340.dp)
                                    .fillMaxHeight()
                                    .padding(12.dp),
                            )
                        }
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            KnowledgeGraphCanvas(
                                graph = state.graph,
                                selectedNodeKey = state.selectedNodeKey,
                                zoom = zoom,
                                pan = pan,
                                onTransform = { panDelta, zoomFactor ->
                                    zoom = (zoom * zoomFactor).coerceIn(0.4f, 2.5f)
                                    pan += panDelta
                                },
                                onSelectNode = viewModel::selectNode,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            )
                            if (state.selectedNode != null) {
                                HorizontalDivider()
                                NodeInspectorPanel(
                                    node = state.selectedNode,
                                    annotation = state.selectedAnnotation,
                                    relations = state.selectedRelations,
                                    graph = state.graph,
                                    onSelectNode = viewModel::selectNode,
                                    onRemoveRelation = viewModel::removeRelation,
                                    onOpenAddRelation = { showAddRelation = true },
                                    onEditNote = onEditNote,
                                    onNavigateToSource = onNavigateToSource,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 260.dp)
                                        .padding(12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddRelation && state.allNotes.size >= 2) {
        GraphAddRelationDialog(
            notes = state.allNotes,
            initialFromId = state.selectedAnnotation?.id ?: state.allNotes.first().id,
            onConfirm = { fromId, toId, relType ->
                viewModel.addRelation(fromId, toId, relType)
                showAddRelation = false
            },
            onDismiss = { showAddRelation = false },
        )
    }
}

@Composable
private fun KnowledgeGraphCanvas(
    graph: KnowledgeGraph,
    selectedNodeKey: String?,
    zoom: Float,
    pan: Offset,
    onTransform: (panDelta: Offset, zoomFactor: Float) -> Unit,
    onSelectNode: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val textMeasurer: TextMeasurer = rememberTextMeasurer()
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val outlineColor = MaterialTheme.colorScheme.outlineVariant

    val labelStyle = remember(onSurfaceColor) {
        TextStyle(color = onSurfaceColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }

    var canvasCenter by remember { mutableStateOf(Offset.Zero) }

    Canvas(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .pointerInput(Unit) {
                detectTransformGestures { _, panChange, zoomChange, _ ->
                    onTransform(panChange, zoomChange)
                }
            }
            .pointerInput(graph, zoom, pan) {
                detectTapGestures { tap ->
                    val worldX = (tap.x - canvasCenter.x - pan.x) / zoom
                    val worldY = (tap.y - canvasCenter.y - pan.y) / zoom
                    val hit = graph.nodes.minByOrNull { node ->
                        hypot(node.x - worldX, node.y - worldY)
                    }
                    if (hit != null && hypot(hit.x - worldX, hit.y - worldY) <= 44f / zoom.coerceAtLeast(0.5f)) {
                        onSelectNode(hit.nodeKey)
                    } else {
                        onSelectNode(null)
                    }
                }
            },
    ) {
        canvasCenter = Offset(size.width / 2f, size.height / 2f)
        fun worldToScreen(wx: Float, wy: Float): Offset = Offset(
            x = canvasCenter.x + pan.x + wx * zoom,
            y = canvasCenter.y + pan.y + wy * zoom,
        )

        val nodeByKey = graph.nodes.associateBy { it.nodeKey }

        // Draw directed edges with arrowheads
        for (edge in graph.edges) {
            val from = nodeByKey[edge.fromKey] ?: continue
            val to = nodeByKey[edge.toKey] ?: continue
            val p1 = worldToScreen(from.x, from.y)
            val p2 = worldToScreen(to.x, to.y)
            val isHighlighted = selectedNodeKey == null ||
                edge.fromKey == selectedNodeKey ||
                edge.toKey == selectedNodeKey
            val color = relationEdgeColor(edge.relation).copy(alpha = if (isHighlighted) 0.9f else 0.22f)
            val strokeWidth = if (isHighlighted && selectedNodeKey != null) 3.5f else 2.2f

            val dx = p2.x - p1.x
            val dy = p2.y - p1.y
            val dist = hypot(dx, dy).coerceAtLeast(1f)
            val targetRadius = (nodeRadiusFor(to) + 6f) * zoom
            val endX = p2.x - (dx / dist) * targetRadius
            val endY = p2.y - (dy / dist) * targetRadius

            drawLine(
                color = color,
                start = p1,
                end = Offset(endX, endY),
                strokeWidth = strokeWidth,
            )

            // Arrowhead
            val angle = atan2(dy, dx)
            val arrowLen = 12f * zoom.coerceIn(0.75f, 1.35f)
            val arrowAngle = 0.48f
            val tip = Offset(endX, endY)
            val leftWing = Offset(
                endX - arrowLen * cos(angle - arrowAngle),
                endY - arrowLen * sin(angle - arrowAngle),
            )
            val rightWing = Offset(
                endX - arrowLen * cos(angle + arrowAngle),
                endY - arrowLen * sin(angle + arrowAngle),
            )
            val arrowPath = Path().apply {
                moveTo(tip.x, tip.y)
                lineTo(leftWing.x, leftWing.y)
                lineTo(rightWing.x, rightWing.y)
                close()
            }
            drawPath(arrowPath, color = color)
        }

        // Draw nodes and crisp labels
        for (node in graph.nodes) {
            val pos = worldToScreen(node.x, node.y)
            val radius = nodeRadiusFor(node) * zoom
            val isSelected = node.nodeKey == selectedNodeKey
            val fillColor = when {
                node.isDangling -> errorColor.copy(alpha = 0.7f)
                node.isStandalone -> tertiaryColor
                node.refType == RefType.DOCUMENT -> secondaryColor
                else -> primaryColor
            }

            if (isSelected) {
                drawCircle(
                    color = fillColor.copy(alpha = 0.24f),
                    radius = radius + 9f * zoom,
                    center = pos,
                )
            }
            drawCircle(
                color = fillColor,
                radius = radius,
                center = pos,
            )
            drawCircle(
                color = if (isSelected) onSurfaceColor else surfaceColor,
                radius = radius,
                center = pos,
                style = Stroke(width = if (isSelected) 3f else 2f),
            )
            if (node.isStandalone) {
                drawCircle(
                    color = surfaceColor,
                    radius = (radius - 4f).coerceAtLeast(3f),
                    center = pos,
                    style = Stroke(width = 1.5f),
                )
            }

            val clipped = node.label.take(24)
            val measured = textMeasurer.measure(text = clipped, style = labelStyle)
            val labelTopLeft = Offset(
                x = pos.x - measured.size.width / 2f,
                y = pos.y + radius + 5f,
            )
            drawRect(
                color = surfaceColor.copy(alpha = 0.82f),
                topLeft = Offset(labelTopLeft.x - 4f, labelTopLeft.y - 1f),
                size = androidx.compose.ui.geometry.Size(
                    measured.size.width + 8f,
                    measured.size.height + 2f,
                ),
            )
            drawText(measured, topLeft = labelTopLeft)
        }

        // Subtle origin crosshair hint when empty pan
        if (graph.nodes.isEmpty()) {
            drawCircle(outlineColor, radius = 4f, center = canvasCenter)
        }
    }
}

private fun nodeRadiusFor(node: GraphNode): Float =
    (16f + ((node.inDegree + node.outDegree).coerceAtMost(6) * 2.2f))

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NodeInspectorPanel(
    node: GraphNode?,
    annotation: Annotation?,
    relations: List<AnnotationRelation>,
    graph: KnowledgeGraph,
    onSelectNode: (String?) -> Unit,
    onRemoveRelation: (String) -> Unit,
    onOpenAddRelation: () -> Unit,
    onEditNote: (String) -> Unit,
    onNavigateToSource: (String, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val w2 = strings.research.workspace2

    if (node == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = w2.graphNodePreviewEmpty,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    Card(modifier = modifier) {
        Column(
            modifier = Modifier
                .padding(14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = node.label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = node.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { onSelectNode(null) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = strings.common.close, modifier = Modifier.size(18.dp))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = w2.graphIncomingCount(node.inDegree),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = w2.graphOutgoingCount(node.outDegree),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            annotation?.content?.takeIf { it.isNotBlank() }?.let { body ->
                Text(
                    text = body.take(220),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (node.refType == RefType.ANNOTATION && !node.isDangling) {
                    AssistChip(
                        onClick = { onEditNote(node.id) },
                        leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(w2.graphOpenNoteBtn) },
                    )
                }
                val docId = node.documentId
                if (docId != null) {
                    AssistChip(
                        onClick = { onNavigateToSource(docId, node.pageIndex ?: 0) },
                        label = { Text(strings.research.navigateToSource) },
                    )
                }
                AssistChip(
                    onClick = onOpenAddRelation,
                    leadingIcon = { Icon(Icons.Default.AddLink, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text(strings.research.addRelationBtn) },
                )
            }

            if (relations.isNotEmpty()) {
                HorizontalDivider()
                Text(strings.research.relationsTitle, style = MaterialTheme.typography.labelLarge)
                relations.forEach { rel ->
                    val isOutgoing = rel.fromType == node.refType && rel.fromId == node.id
                    val neighborKey = if (isOutgoing) "${rel.toType.name}:${rel.toId}" else "${rel.fromType.name}:${rel.fromId}"
                    val neighborLabel = graph.nodeByKey(neighborKey)?.label ?: if (isOutgoing) rel.toId else rel.fromId
                    val edgeColor = relationEdgeColor(rel.relation)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { if (graph.nodeByKey(neighborKey) != null) onSelectNode(neighborKey) }
                            .padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(edgeColor, CircleShape),
                        )
                        Text(
                            text = (if (isOutgoing) "→ " else "← ") + strings.relationTypeLabel(rel.relation.name),
                            style = MaterialTheme.typography.labelSmall,
                            color = edgeColor,
                        )
                        Text(
                            text = neighborLabel,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onRemoveRelation(rel.id) }, modifier = Modifier.size(28.dp)) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = strings.research.removeRelationDesc,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GraphAddRelationDialog(
    notes: List<Annotation>,
    initialFromId: AnnotationId,
    onConfirm: (AnnotationId, AnnotationId, RelationType) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var fromId by remember { mutableStateOf(initialFromId) }
    var toId by remember { mutableStateOf(notes.firstOrNull { it.id != initialFromId }?.id) }
    var selectedType by remember { mutableStateOf(RelationType.SUPPORTS) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.research.addRelationBtn) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(strings.research.relationTypeLabel, style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    KnowledgeGraphViewModel.DEFAULT_GRAPH_RELATIONS.forEach { rel ->
                        FilterChip(
                            selected = selectedType == rel,
                            onClick = { selectedType = rel },
                            label = { Text(strings.relationTypeLabel(rel.name)) },
                        )
                    }
                }
                Text(strings.research.sourceHeader, style = MaterialTheme.typography.labelLarge)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    notes.take(12).forEach { note ->
                        val title = note.title?.takeIf { it.isNotBlank() } ?: note.content?.take(48) ?: note.id.value
                        FilterChip(
                            selected = fromId == note.id,
                            onClick = {
                                fromId = note.id
                                if (toId == note.id) toId = notes.firstOrNull { it.id != note.id }?.id
                            },
                            label = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
                Text(strings.research.selectTargetNoteLabel, style = MaterialTheme.typography.labelLarge)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    notes.filter { it.id != fromId }.take(12).forEach { note ->
                        val title = note.title?.takeIf { it.isNotBlank() } ?: note.content?.take(48) ?: note.id.value
                        FilterChip(
                            selected = toId == note.id,
                            onClick = { toId = note.id },
                            label = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val target = toId ?: return@TextButton
                    onConfirm(fromId, target, selectedType)
                },
                enabled = toId != null && toId != fromId,
            ) { Text(strings.research.addRelationBtn) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
        },
    )
}
