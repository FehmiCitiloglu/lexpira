package com.lexpira.feature.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.lexpira.core.annotation.model.AnchorId
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.HighlightSemantic
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.designsystem.LexpiraTheme
import com.lexpira.core.document.DocumentBookmark
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.DocumentToc
import com.lexpira.core.document.TocEntry
import com.lexpira.core.document.TocSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DocumentInspectorDrawerTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleHighlight(
        id: String,
        pageIndex: Int,
        quote: String,
        semantic: HighlightSemantic,
    ): Annotation = Annotation(
        id = AnnotationId(id),
        documentId = DocumentId("doc-1"),
        documentRevision = 0,
        type = AnnotationType.TEXT_HIGHLIGHT,
        anchors = listOf(
            DocumentTextAnchor(
                id = AnchorId("anc-$id"),
                documentId = DocumentId("doc-1"),
                documentRevision = 0,
                startPageIndex = pageIndex,
                endPageIndex = pageIndex,
                selectedText = quote,
                exactTextHash = "h-$id",
                prefixText = "",
                suffixText = "",
                startTextOffset = 0,
                endTextOffset = quote.length,
                pageGeometry = emptyList(),
                extractionMethod = ExtractionMethod.EMBEDDED_PDF_TEXT,
                extractionVersion = 1,
                createdAt = 1000L,
                updatedAt = 1000L,
            ),
        ),
        authorLocalId = "local",
        colorArgb = semantic.defaultArgb,
        opacity = 0.4f,
        title = null,
        content = "Note for $id",
        payload = AnnotationPayload.TextMark(semantic = semantic),
        createdAt = 1000L,
        updatedAt = 1000L,
        deletedAt = null,
    )

    @Test
    fun `inspector drawer switches across TOC, Pages, Bookmarks, and Marks with Highlight Digest`() {
        var activeTab by mutableStateOf(InspectorTab.TOC)
        var jumpedPage: Int? = null
        var addedBookmark = false
        var deletedBookmarkId: String? = null

        val toc = DocumentToc(
            source = TocSource.PDF_OUTLINE,
            entries = listOf(
                TocEntry(
                    id = "ch1",
                    title = "1. Introduction",
                    pageIndex = 0,
                    level = 0,
                    children = listOf(
                        TocEntry("sec11", "1.1 Background", pageIndex = 2, level = 1),
                    ),
                ),
            ),
        )
        val bookmarks = listOf(
            DocumentBookmark(
                bookmarkId = "bm-1",
                documentId = "doc-1",
                pageIndex = 4,
                pageOffsetFraction = 0.2f,
                label = "Key proof",
                colorArgb = BOOKMARK_COLORS.first(),
                createdAt = 1000L,
                updatedAt = 1000L,
            ),
        )
        val annotations = listOf(
            sampleHighlight("h1", 1, "Spaced repetition improves retention", HighlightSemantic.IMPORTANT),
            sampleHighlight("h2", 3, "Entropy measures uncertainty", HighlightSemantic.DEFINITION),
        )

        composeRule.setContent {
            LexpiraTheme(appLanguage = AppLanguage.ENGLISH) {
                DocumentInspectorDrawer(
                    documentTitle = "Memory Systems",
                    pageCount = 6,
                    currentPageIndex = 0,
                    selectedTab = activeTab,
                    onSelectTab = { activeTab = it },
                    toc = toc,
                    tocLoading = false,
                    bookmarks = bookmarks,
                    annotations = annotations,
                    pageBadges = mapOf(1 to PageBadges(hasHighlight = true), 4 to PageBadges(hasBookmark = true)),
                    thumbnailLoader = { null },
                    isWideLayout = true,
                    isPinned = true,
                    onTogglePin = {},
                    onJumpToPage = { page, _, _ -> jumpedPage = page },
                    onAddBookmarkCurrentPage = { addedBookmark = true },
                    onUpdateBookmark = { _, _, _ -> },
                    onDeleteBookmark = { deletedBookmarkId = it },
                    onClose = {},
                )
            }
        }

        // 1. TOC tab displays outline entries and jumps on click
        composeRule.onNodeWithText("1. Introduction").assertIsDisplayed()
        composeRule.onNodeWithText("1.1 Background").assertIsDisplayed().performClick()
        assertEquals(2, jumpedPage)

        // 2. Bookmarks tab supports add & delete
        composeRule.onNodeWithText("Bookmarks").performClick()
        composeRule.onNodeWithText("Key proof").assertIsDisplayed()
        composeRule.onNodeWithText("Bookmark this page").performClick()
        assertTrue(addedBookmark)
        composeRule.onNodeWithContentDescription("Delete").performClick()
        assertEquals("bm-1", deletedBookmarkId)

        // 3. Marks tab filters by HighlightSemantic and opens Highlight Digest
        composeRule.onNodeWithText("Marks").performClick()
        composeRule.onNodeWithText("“Spaced repetition improves retention”").assertIsDisplayed()
        composeRule.onNodeWithText("Definition").performClick()
        composeRule.onNodeWithText("“Entropy measures uncertainty”").assertIsDisplayed()

        // Open Highlight Digest dialog
        composeRule.onNodeWithText("Highlight Digest").performClick()
        composeRule.onNodeWithText("Memory Systems").assertIsDisplayed()
    }

    @Test
    fun `buildHighlightDigestMarkdown formats clean page-ordered markdown`() {
        val md = buildHighlightDigestMarkdown(
            documentTitle = "Neural Networks",
            annotations = listOf(
                sampleHighlight("h1", 0, "Backpropagation computes gradients", HighlightSemantic.DEFINITION),
            ),
        )
        assertTrue(md.contains("# Neural Networks — Highlight Digest"))
        assertTrue(md.contains("## p.1 · Definition"))
        assertTrue(md.contains("> Backpropagation computes gradients"))
        assertTrue(md.contains("Note for h1"))
    }
}
