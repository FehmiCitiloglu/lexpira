package com.lexpira.core.annotation.graph

import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationRelation
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** One positioned node in the argument & knowledge graph (coordinates in logical world units). */
data class GraphNode(
    val refType: RefType,
    val id: String,
    val label: String,
    val subtitle: String,
    val documentId: String?,
    val pageIndex: Int?,
    val noteType: NoteType?,
    val isStandalone: Boolean,
    val isDangling: Boolean,
    val x: Float,
    val y: Float,
    val inDegree: Int,
    val outDegree: Int,
) {
    val nodeKey: String get() = "${refType.name}:$id"
}

/** One directed typed edge between two [GraphNode]s. */
data class GraphEdge(
    val relationId: String,
    val fromKey: String,
    val toKey: String,
    val relation: RelationType,
)

/** Deterministic laid-out graph ready for Compose `Canvas` rendering. */
data class KnowledgeGraph(
    val nodes: List<GraphNode>,
    val edges: List<GraphEdge>,
) {
    fun nodeByKey(key: String): GraphNode? = nodes.firstOrNull { it.nodeKey == key }
}

/**
 * Pure-Kotlin builder and deterministic Fruchterman-Reingold force-directed layout engine
 * for the Research Workspace Knowledge Graph (zero WebView, zero random seeds).
 */
object KnowledgeGraphBuilder {

    fun build(
        annotations: List<Annotation>,
        documentTitles: Map<String, String>,
        relations: List<AnnotationRelation>,
        includedRelationTypes: Set<RelationType> = RelationType.entries.toSet(),
        includeIsolatedNodes: Boolean = false,
        standaloneLabel: String = "Synthesis",
        layoutIterations: Int = 60,
    ): KnowledgeGraph {
        val activeAnnotations = annotations
            .filter { !it.isDeleted && it.type.isNoteBearing }
            .associateBy { it.id.value }

        val filteredRelations = relations
            .filter { it.relation in includedRelationTypes }
            .sortedBy { it.id }

        val edges = filteredRelations.map { rel ->
            GraphEdge(
                relationId = rel.id,
                fromKey = "${rel.fromType.name}:${rel.fromId}",
                toKey = "${rel.toType.name}:${rel.toId}",
                relation = rel.relation,
            )
        }

        val inDeg = mutableMapOf<String, Int>()
        val outDeg = mutableMapOf<String, Int>()
        val referencedKeys = linkedSetOf<Pair<RefType, String>>()
        for (rel in filteredRelations) {
            val fromKey = "${rel.fromType.name}:${rel.fromId}"
            val toKey = "${rel.toType.name}:${rel.toId}"
            outDeg[fromKey] = (outDeg[fromKey] ?: 0) + 1
            inDeg[toKey] = (inDeg[toKey] ?: 0) + 1
            referencedKeys += rel.fromType to rel.fromId
            referencedKeys += rel.toType to rel.toId
        }

        if (includeIsolatedNodes) {
            for (ann in activeAnnotations.values.sortedBy { it.id.value }) {
                referencedKeys += RefType.ANNOTATION to ann.id.value
            }
        }

        val sortedEndpoints = referencedKeys.sortedWith(compareBy({ it.first.name }, { it.second }))
        if (sortedEndpoints.isEmpty()) {
            return KnowledgeGraph(emptyList(), emptyList())
        }

        val n = sortedEndpoints.size
        val radius = max(180f, 52f * sqrt(n.toFloat()))
        val posX = FloatArray(n)
        val posY = FloatArray(n)
        for (i in 0 until n) {
            val angle = (2.0 * PI * i) / n.coerceAtLeast(1)
            posX[i] = (radius * cos(angle)).toFloat()
            posY[i] = (radius * sin(angle)).toFloat()
        }

        val indexByKey = HashMap<String, Int>(n)
        sortedEndpoints.forEachIndexed { idx, (type, id) ->
            indexByKey["${type.name}:$id"] = idx
        }

        // Deterministic Fruchterman-Reingold force-directed relaxation.
        if (n > 1) {
            val idealDist = max(140f, min(260f, 160f + n * 4f))
            val dispX = FloatArray(n)
            val dispY = FloatArray(n)
            var temperature = radius * 0.45f
            val cooling = temperature / (layoutIterations + 1).toFloat()

            repeat(layoutIterations) {
                dispX.fill(0f)
                dispY.fill(0f)

                // Repulsive forces between all pairs
                for (i in 0 until n) {
                    for (j in i + 1 until n) {
                        var dx = posX[i] - posX[j]
                        var dy = posY[i] - posY[j]
                        var dist = hypot(dx, dy)
                        if (dist < 1f) {
                            dx = 1f + ((i - j) * 0.1f)
                            dy = 1f
                            dist = hypot(dx, dy)
                        }
                        val force = (idealDist * idealDist) / dist
                        val fx = (dx / dist) * force
                        val fy = (dy / dist) * force
                        dispX[i] += fx
                        dispY[i] += fy
                        dispX[j] -= fx
                        dispY[j] -= fy
                    }
                }

                // Attractive forces along edges
                for (edge in edges) {
                    val u = indexByKey[edge.fromKey] ?: continue
                    val v = indexByKey[edge.toKey] ?: continue
                    if (u == v) continue
                    val dx = posX[u] - posX[v]
                    val dy = posY[u] - posY[v]
                    val dist = max(1f, hypot(dx, dy))
                    val force = (dist * dist) / idealDist
                    val fx = (dx / dist) * force
                    val fy = (dy / dist) * force
                    dispX[u] -= fx
                    dispY[u] -= fy
                    dispX[v] += fx
                    dispY[v] += fy
                }

                // Gentle gravity towards origin so disconnected components remain compact
                for (i in 0 until n) {
                    dispX[i] -= posX[i] * 0.06f
                    dispY[i] -= posY[i] * 0.06f
                }

                for (i in 0 until n) {
                    val d = hypot(dispX[i], dispY[i])
                    if (d > 0.001f) {
                        val step = min(d, temperature)
                        posX[i] += (dispX[i] / d) * step
                        posY[i] += (dispY[i] / d) * step
                    }
                }
                temperature = max(2f, temperature - cooling)
            }
        }

        val nodes = sortedEndpoints.mapIndexed { idx, (type, id) ->
            val key = "${type.name}:$id"
            when (type) {
                RefType.ANNOTATION -> {
                    val ann = activeAnnotations[id]
                    val docTitle = ann?.documentId?.let { documentTitles[it.value] ?: it.value } ?: standaloneLabel
                    val label = ann?.title?.takeIf { it.isNotBlank() }
                        ?: ann?.content?.lineSequence()?.firstOrNull { it.isNotBlank() }?.take(48)
                        ?: ann?.anchors?.firstOrNull()?.selectedText?.take(48)
                        ?: id
                    GraphNode(
                        refType = RefType.ANNOTATION,
                        id = id,
                        label = label,
                        subtitle = docTitle,
                        documentId = ann?.documentId?.value,
                        pageIndex = ann?.anchors?.firstOrNull()?.startPageIndex,
                        noteType = (ann?.payload as? AnnotationPayload.ResearchNote)?.noteType,
                        isStandalone = ann?.isStandaloneSynthesis == true,
                        isDangling = ann == null,
                        x = posX[idx],
                        y = posY[idx],
                        inDegree = inDeg[key] ?: 0,
                        outDegree = outDeg[key] ?: 0,
                    )
                }
                RefType.DOCUMENT -> {
                    val title = documentTitles[id]
                    GraphNode(
                        refType = RefType.DOCUMENT,
                        id = id,
                        label = title ?: id,
                        subtitle = "PDF",
                        documentId = id,
                        pageIndex = 0,
                        noteType = null,
                        isStandalone = false,
                        isDangling = title == null,
                        x = posX[idx],
                        y = posY[idx],
                        inDegree = inDeg[key] ?: 0,
                        outDegree = outDeg[key] ?: 0,
                    )
                }
                RefType.INK_STROKE -> GraphNode(
                    refType = RefType.INK_STROKE,
                    id = id,
                    label = id,
                    subtitle = "Ink",
                    documentId = null,
                    pageIndex = null,
                    noteType = null,
                    isStandalone = false,
                    isDangling = false,
                    x = posX[idx],
                    y = posY[idx],
                    inDegree = inDeg[key] ?: 0,
                    outDegree = outDeg[key] ?: 0,
                )
                RefType.LEARNING_NOTE -> GraphNode(
                    refType = RefType.LEARNING_NOTE,
                    id = id,
                    label = id,
                    subtitle = "FSRS",
                    documentId = null,
                    pageIndex = null,
                    noteType = null,
                    isStandalone = false,
                    isDangling = false,
                    x = posX[idx],
                    y = posY[idx],
                    inDegree = inDeg[key] ?: 0,
                    outDegree = outDeg[key] ?: 0,
                )
            }
        }

        return KnowledgeGraph(nodes = nodes, edges = edges)
    }
}
