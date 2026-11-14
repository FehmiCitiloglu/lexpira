package com.lexpira.feature.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.lexpira.core.annotation.model.AnchorId
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.document.DocumentId
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.PageGeometry
import com.lexpira.core.annotation.model.TextQuad
import com.lexpira.core.ink.InkToolStateMachine
import com.lexpira.core.pdf.PdfReaderView
import com.lexpira.feature.annotate.AnnotationToolbar
import com.lexpira.feature.annotate.AnnotationViewModel
import com.lexpira.feature.annotate.text.CommentMarkerLayer
import com.lexpira.feature.annotate.text.PagePointMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReaderInteractionRegressionTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `AnnotationToolbar exposes Samsung Notes pen dock controls and finger toggle`() {
        var fingerDraw = false
        var chosenMode: InkToolStateMachine.InkMode? = null
        compose.setContent {
            MaterialTheme {
                AnnotationToolbar(
                    state = AnnotationViewModel.UiState(mode = InkToolStateMachine.InkMode.WRITE),
                    onModeChange = { chosenMode = it },
                    onBrushChange = {},
                    onThicknessChange = {},
                    onColorChange = {},
                    onUndo = {},
                    onRedo = {},
                    onDeleteSelection = {},
                    onDuplicateSelection = {},
                    onClearSelection = {},
                    onExport = { _, _ -> },
                    onSwitchToRead = {},
                    allowFingerDrawing = fingerDraw,
                    onAllowFingerDrawingChange = { fingerDraw = it },
                )
            }
        }
        compose.onNodeWithText("Select / Pan").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Ballpoint").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Fountain").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Pencil").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Marker").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Highlighter").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Eraser").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Lasso").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Finger: Scroll").performScrollTo().assertIsDisplayed().performClick()
        assertTrue(fingerDraw)
        compose.onNodeWithText("Select / Pan").performScrollTo().performClick()
        assertEquals(InkToolStateMachine.InkMode.READ, chosenMode)
    }

    @Test
    fun `CommentMarkerLayer does not block pointer hits to sibling reader layer`() {
        val readerView = PdfReaderView(RuntimeEnvironment.getApplication())
        val mapper = PagePointMapper(readerView)
        val marker = Annotation(
            id = AnnotationId("ann-1"),
            documentId = DocumentId("doc-1"),
            documentRevision = 0,
            type = AnnotationType.PARAGRAPH_COMMENT,
            anchors = listOf(
                DocumentTextAnchor(
                    id = AnchorId("a-1"),
                    documentId = DocumentId("doc-1"),
                    documentRevision = 0,
                    startPageIndex = 0,
                    endPageIndex = 0,
                    selectedText = "model",
                    exactTextHash = "hash",
                    prefixText = "",
                    suffixText = "",
                    startTextOffset = 0,
                    endTextOffset = 5,
                    pageGeometry = listOf(PageGeometry(0, listOf(TextQuad(10f, 10f, 30f, 20f)))),
                    extractionMethod = ExtractionMethod.EMBEDDED_PDF_TEXT,
                    extractionVersion = 1,
                ),
            ),
            authorLocalId = "local",
            colorArgb = 0xFFFFEB3B,
            opacity = 1f,
            title = null,
            content = "Academic note",
            payload = AnnotationPayload.None(),
            createdAt = 1L,
            updatedAt = 1L,
            deletedAt = null,
        )
        var underneathClicks = 0
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    // Underlying sibling simulating PdfReaderView interactive surface
                    Button(
                        onClick = { underneathClicks++ },
                        modifier = Modifier.align(Alignment.Center),
                    ) {
                        Text("Reader surface target")
                    }
                    // Overlay sibling on top (previously blocked ALL hits!)
                    CommentMarkerLayer(
                        annotations = listOf(marker),
                        mapper = mapper,
                        onIndicatorTap = {},
                        modifier = Modifier.fillMaxSize(),
                        viewportTick = 1,
                    )
                }
            }
        }
        compose.onNodeWithText("Reader surface target").performClick()
        assertEquals(1, underneathClicks)
    }
}
