package com.lexpira.core.annotation.graph

import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationRelation
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType
import com.lexpira.core.document.DocumentId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KnowledgeGraphBuilderTest {

    private fun note(
        id: String,
        title: String,
        docId: String? = "doc-1",
        type: AnnotationType = if (docId == null) AnnotationType.SYNTHESIS_NOTE else AnnotationType.RESEARCH_REFERENCE,
        noteType: NoteType = NoteType.INSIGHT,
    ) = Annotation(
        id = AnnotationId(id),
        documentId = docId?.let(::DocumentId),
        documentRevision = 1,
        type = type,
        anchors = emptyList(),
        authorLocalId = "local",
        colorArgb = 0xFF1B2A4AL,
        opacity = 1f,
        title = title,
        content = "Body of $title",
        payload = AnnotationPayload.ResearchNote(noteType = noteType),
        createdAt = 100L,
        updatedAt = 200L,
        deletedAt = null,
    )

    @Test
    fun `builder produces deterministic finite layout with accurate degrees, standalone and dangling flags`() {
        val annotations = listOf(
            note("n1", "Claim A", docId = "doc-1"),
            note("n2", "Counter Evidence", docId = "doc-2"),
            note("n3", "Cross-Paper Synthesis", docId = null),
            note("n4", "Isolated Note", docId = "doc-1"),
        )
        val relations = listOf(
            AnnotationRelation("r1", RefType.ANNOTATION, "n1", RelationType.SUPPORTS, RefType.ANNOTATION, "n3", 1L),
            AnnotationRelation("r2", RefType.ANNOTATION, "n2", RelationType.CONTRADICTS, RefType.ANNOTATION, "n1", 2L),
            AnnotationRelation("r3", RefType.ANNOTATION, "n3", RelationType.REFERENCES, RefType.ANNOTATION, "deleted-note", 3L),
        )
        val docs = mapOf("doc-1" to "Paper One", "doc-2" to "Paper Two")

        val g1 = KnowledgeGraphBuilder.build(annotations, docs, relations, includeIsolatedNodes = false)
        val g2 = KnowledgeGraphBuilder.build(annotations, docs, relations, includeIsolatedNodes = false)

        // Determinism
        assertEquals(g1, g2)
        // Isolated n4 excluded; n1, n2, n3, and dangling deleted-note included
        assertEquals(4, g1.nodes.size)
        assertEquals(3, g1.edges.size)

        // All coordinates finite
        assertTrue(g1.nodes.all { it.x.isFinite() && it.y.isFinite() })

        val n1 = g1.nodeByKey("ANNOTATION:n1")!!
        assertEquals(1, n1.inDegree)
        assertEquals(1, n1.outDegree)
        assertFalse(n1.isStandalone)
        assertFalse(n1.isDangling)

        val n3 = g1.nodeByKey("ANNOTATION:n3")!!
        assertTrue(n3.isStandalone)
        assertEquals(1, n3.inDegree)
        assertEquals(1, n3.outDegree)

        val dangling = g1.nodeByKey("ANNOTATION:deleted-note")!!
        assertTrue(dangling.isDangling)

        // Filtering by relation type narrows edges and nodes cleanly
        val contradictionsOnly = KnowledgeGraphBuilder.build(
            annotations = annotations,
            documentTitles = docs,
            relations = relations,
            includedRelationTypes = setOf(RelationType.CONTRADICTS),
            includeIsolatedNodes = false,
        )
        assertEquals(1, contradictionsOnly.edges.size)
        assertEquals(2, contradictionsOnly.nodes.size)

        // includeIsolatedNodes brings in n4
        val withIsolated = KnowledgeGraphBuilder.build(
            annotations = annotations,
            documentTitles = docs,
            relations = relations,
            includeIsolatedNodes = true,
        )
        assertTrue(withIsolated.nodes.any { it.id == "n4" })
    }
}
