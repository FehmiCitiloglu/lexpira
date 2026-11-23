package com.lexpira.core.annotation.graph

import com.lexpira.core.annotation.model.AnnotationRelation
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WikiLinkSyncTest {

    @Test
    fun `extractTargets parses wiki-links with aliases and ignores code blocks and inline code`() {
        val markdown = """
            # Synthesis
            Builds on [[Attention Mechanism]] and [[BERT Paper|Devlin et al.]].
            Duplicate [[Attention Mechanism]] is deduplicated.
            Inline code `[[Ignored Inline]]` should not be linked.
            ```kotlin
            val x = "[[Ignored Fenced]]"
            ```
        """.trimIndent()

        val targets = WikiLinkSync.extractTargets(markdown)
        assertEquals(listOf("Attention Mechanism", "BERT Paper"), targets)
    }

    @Test
    fun `activeAutocompleteQuery detects open double bracket at cursor and ignores closed links`() {
        val openText = "Compare with [[Atten"
        val match = WikiLinkSync.activeAutocompleteQuery(openText, openText.length)
        assertNotNull(match)
        assertEquals(13, match!!.startIndex)
        assertEquals(openText.length, match.endIndex)
        assertEquals("Atten", match.query)

        val closedText = "Compare with [[Attention]] and more"
        assertNull(WikiLinkSync.activeAutocompleteQuery(closedText, closedText.length))
    }

    @Test
    fun `resolveTargets matches notes and documents case-insensitively and excludes self`() {
        val candidates = listOf(
            WikiLinkCandidate(RefType.ANNOTATION, "note-self", "My Synthesis"),
            WikiLinkCandidate(RefType.ANNOTATION, "note-1", "Attention Mechanism"),
            WikiLinkCandidate(RefType.DOCUMENT, "doc-1", "BERT Paper"),
        )
        val resolved = WikiLinkSync.resolveTargets(
            rawTargets = listOf("my synthesis", "  attention   mechanism ", "BERT Paper", "Unknown"),
            candidates = candidates,
            excludeAnnotationId = "note-self",
        )
        assertEquals(2, resolved.size)
        assertEquals(RefType.ANNOTATION to "note-1", resolved[0].refType to resolved[0].targetId)
        assertEquals(RefType.DOCUMENT to "doc-1", resolved[1].refType to resolved[1].targetId)
    }

    @Test
    fun `computeSyncDiff adds new references, removes stale references, and preserves non-REFERENCES and incoming links`() {
        val existing = listOf(
            // Stale outgoing REFERENCES -> should be removed
            AnnotationRelation("rel-stale", RefType.ANNOTATION, "note-src", RelationType.REFERENCES, RefType.ANNOTATION, "note-old", 10L),
            // Existing outgoing REFERENCES still in markdown -> should be kept
            AnnotationRelation("rel-keep", RefType.ANNOTATION, "note-src", RelationType.REFERENCES, RefType.ANNOTATION, "note-1", 11L),
            // Manual outgoing SUPPORTS edge -> MUST NOT be touched
            AnnotationRelation("rel-support", RefType.ANNOTATION, "note-src", RelationType.SUPPORTS, RefType.ANNOTATION, "note-old", 12L),
            // Incoming REFERENCES edge from another note -> MUST NOT be touched
            AnnotationRelation("rel-incoming", RefType.ANNOTATION, "note-other", RelationType.REFERENCES, RefType.ANNOTATION, "note-src", 13L),
        )
        val resolved = listOf(
            ResolvedWikiLink("Note 1", RefType.ANNOTATION, "note-1"),
            ResolvedWikiLink("Doc 2", RefType.DOCUMENT, "doc-2"),
        )

        val diff = WikiLinkSync.computeSyncDiff(
            sourceAnnotationId = "note-src",
            resolvedLinks = resolved,
            existingRelations = existing,
        )

        assertEquals(listOf(RefType.DOCUMENT to "doc-2"), diff.toAdd)
        assertEquals(listOf("rel-stale"), diff.toRemoveRelationIds)
    }
}
