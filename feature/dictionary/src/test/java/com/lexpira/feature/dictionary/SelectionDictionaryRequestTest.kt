package com.lexpira.feature.dictionary

import com.lexpira.core.annotation.anchor.AnchorBuilder
import com.lexpira.core.annotation.anchor.SelectedPageSegment
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.document.DocumentId
import org.junit.Assert.*
import org.junit.Test

class SelectionDictionaryRequestTest {
    @Test fun `unique word captures its actual sentence`() {
        val result = selectionDictionaryRequest("doc", 2, "bank", "First sentence. The bank closed. Last sentence.", null)
        assertEquals("The bank closed.", result.sentence)
        assertEquals(2, result.pageIndex)
    }
    @Test fun `repeated word never borrows the first occurrence sentence or offsets`() {
        val text = "The bank closed. The river bank flooded."
        val anchor = AnchorBuilder({ "a" }, { 0 }).build(DocumentId("doc"), 0,
            listOf(SelectedPageSegment(0, text, 4, 8, emptyList(), "The ", " closed.")), ExtractionMethod.USER_SELECTED_REGION)
        val result = selectionDictionaryRequest("doc", 0, "bank", text, anchor)
        assertEquals("bank", result.sentence)
        assertEquals(-1, result.anchor!!.startTextOffset)
        assertEquals("", result.anchor!!.prefixText)
        assertEquals(anchor.pageGeometry, result.anchor!!.pageGeometry)
    }
    @Test fun `missing extracted text preserves selection without inventing context`() {
        val result = selectionDictionaryRequest("doc", 0, "unknown", null, null)
        assertEquals("unknown", result.word)
        assertEquals("unknown", result.sentence)
        assertNull(result.anchor)
    }
    @Test fun `selection spanning pages does not create an incorrect single page anchor`() {
        val anchor = AnchorBuilder({ "a" }, { 0 }).build(DocumentId("doc"), 0,
            listOf(SelectedPageSegment(0, "word", 0, 4, emptyList(), "", "")), ExtractionMethod.USER_SELECTED_REGION)
        val result = selectionDictionaryRequest("doc", 0, "word", "word", anchor.copy(endPageIndex = 1))
        assertNull(result.anchor)
    }
}
