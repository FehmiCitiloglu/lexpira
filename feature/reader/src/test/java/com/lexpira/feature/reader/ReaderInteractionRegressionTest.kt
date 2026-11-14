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
import androidx.compose.ui.test.onNodeWithContentDescription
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

    @Test
    fun `AnnotationToolbar Undo and Redo buttons reflect state and invoke callbacks`() {
        var undoClicks = 0
        var redoClicks = 0
        compose.setContent {
            MaterialTheme {
                AnnotationToolbar(
                    state = AnnotationViewModel.UiState(
                        mode = InkToolStateMachine.InkMode.WRITE,
                        canUndo = true,
                        canRedo = true,
                    ),
                    onModeChange = {},
                    onBrushChange = {},
                    onThicknessChange = {},
                    onColorChange = {},
                    onUndo = { undoClicks++ },
                    onRedo = { redoClicks++ },
                    onDeleteSelection = {},
                    onDuplicateSelection = {},
                    onClearSelection = {},
                    onExport = { _, _ -> },
                    onSwitchToRead = {},
                )
            }
        }
        compose.onNodeWithContentDescription("Undo").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Redo").performScrollTo().performClick()
        assertEquals(1, undoClicks)
        assertEquals(1, redoClicks)
    }

    @Test
    fun `computeHoverPopupPlacement flips above anchor near bottom and corridor protects path`() {
        val placement = computeHoverPopupPlacement(
            anchorX = 600f,
            anchorY = 1400f,
            containerWidth = 1600,
            containerHeight = 1600,
            cardWidth = 420,
            cardHeight = 320,
            bottomReservedPx = 180,
            marginPx = 24,
            gapPx = 18,
        )
        assertTrue("Popup should flip above anchor near bottom dock, got y=${placement.y}", placement.y < 1400)
        assertTrue("Popup bottom must clear reserved bottom bar, got y=${placement.y}", placement.y + 320 <= 1600 - 180)

        val cardBounds = androidx.compose.ui.geometry.Rect(
            left = placement.x.toFloat(),
            top = placement.y.toFloat(),
            right = (placement.x + 420).toFloat(),
            bottom = (placement.y + 320).toFloat(),
        )
        assertTrue(
            isPointInHoverCorridor(
                x = 600f,
                y = (cardBounds.bottom + 1400f) / 2f,
                anchorX = 600f,
                anchorY = 1400f,
                cardBounds = cardBounds,
                corridorPadPx = 36f,
            )
        )
        org.junit.Assert.assertFalse(
            isPointInHoverCorridor(
                x = 50f,
                y = 100f,
                anchorX = 600f,
                anchorY = 1400f,
                cardBounds = cardBounds,
                corridorPadPx = 36f,
            )
        )
    }

    @Test
    fun `HoverWordCard absorbs card taps and invokes quick actions without leaking behind`() {
        var backgroundClicks = 0
        var interactCalls = 0
        var aiCalls = 0
        var saveCalls = 0
        var dictCalls = 0
        val candidate = com.lexpira.core.input.HoverWordResult.Candidate(
            word = "founding",
            sentence = "Every founding team learns.",
            anchorX = 200f,
            anchorY = 200f,
        )
        val preview = ReaderViewModel.HoverLexicalPreview(
            surfaceForm = "founding",
            lemma = "found",
            language = "en",
            ipa = "/faʊnd/",
            contextSentence = candidate.sentence,
            translatedWord = "kurucu",
            translatedSentence = null,
            senses = listOf(
                ReaderViewModel.HoverSenseItem(
                    senseId = "s1",
                    partOfSpeech = "v",
                    domain = "business",
                    englishGloss = "establish an organization or venture",
                    turkishGloss = "kurmak; temelini atmak",
                    synonyms = listOf("establish", "launch"),
                    example = null,
                    evidenceNote = "bağlam uyumu",
                ),
            ),
        )
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    Button(
                        onClick = { backgroundClicks++ },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Text("Underlying Canvas")
                    }
                    HoverWordCard(
                        candidate = candidate,
                        preview = preview,
                        savedToCards = false,
                        onQuickSaveCard = { saveCalls++ },
                        onAiExplain = { aiCalls++ },
                        onOpenDictionary = { dictCalls++ },
                        onDismiss = {},
                        onCardInteract = { interactCalls++ },
                    )
                }
            }
        }
        compose.onNodeWithText("founding").performClick()
        assertEquals(0, backgroundClicks)
        assertTrue(interactCalls >= 1)

        compose.onNodeWithText("AI Bağlam").performClick()
        compose.onNodeWithText("+ Kelime Kartı").performClick()
        compose.onNodeWithText("Sözlük").performClick()
        assertEquals(1, aiCalls)
        assertEquals(1, saveCalls)
        assertEquals(1, dictCalls)
        assertEquals(0, backgroundClicks)
    }

    @Test
    fun `hover translate is off by default and HoverTranslateChip toggles on and off`() {
        org.junit.Assert.assertFalse(com.lexpira.core.common.preferences.UserPreferences().hoverPreviewEnabled)

        val enabledState = androidx.compose.runtime.mutableStateOf(false)
        val toggleHistory = mutableListOf<Boolean>()
        compose.setContent {
            MaterialTheme {
                HoverTranslateChip(
                    enabled = enabledState.value,
                    onToggle = { next ->
                        toggleHistory += next
                        enabledState.value = next
                    },
                )
            }
        }
        compose.onNodeWithText("Hover").assertIsDisplayed().performClick()
        assertEquals(listOf(true), toggleHistory)
        compose.onNodeWithText("Hover: Açık").assertIsDisplayed().performClick()
        assertEquals(listOf(true, false), toggleHistory)
        compose.onNodeWithText("Hover").assertIsDisplayed()
    }

    @Test
    fun `computeSelectionToolbarPlacement clamps right edge, avoids top handles, and clears pen dock`() {
        // Near right edge of viewport: toolbar must stay inside [marginPx .. containerWidth - marginPx]
        val rightEdge = computeSelectionToolbarPlacement(
            selectionBounds = androidx.compose.ui.geometry.Rect(1420f, 500f, 1580f, 540f),
            containerWidth = 1600,
            containerHeight = 1000,
            toolbarWidth = 600,
            toolbarHeight = 110,
            bottomReservedPx = 120,
            marginPx = 16,
            gapPx = 12,
            handleClearancePx = 48,
        )
        assertTrue("Toolbar must not overflow right edge: x=${rightEdge.x}", rightEdge.x + 600 <= 1600 - 16)
        assertTrue("Toolbar should sit above selection when space allows: y=${rightEdge.y}", rightEdge.y + 110 <= 500)

        // Near top edge of viewport: toolbar flips below selection with extra handle clearance
        val nearTop = computeSelectionToolbarPlacement(
            selectionBounds = androidx.compose.ui.geometry.Rect(300f, 24f, 650f, 80f),
            containerWidth = 1600,
            containerHeight = 1000,
            toolbarWidth = 520,
            toolbarHeight = 110,
            bottomReservedPx = 120,
            marginPx = 16,
            gapPx = 12,
            handleClearancePx = 48,
        )
        assertTrue(
            "Toolbar near top must flip below handles (y >= bottom + handleClearance): y=${nearTop.y}",
            nearTop.y >= 80 + 48,
        )
        assertTrue(
            "Flipped toolbar must still clear bottom dock: bottom=${nearTop.y + 110}",
            nearTop.y + 110 <= 1000 - 120 - 16,
        )
    }

    @Test
    fun `ContextualAnnotationToolbar Read mode exposes multi-word expansion and hides Study ink actions`() {
        var wordExpands = 0
        var sentenceExpands = 0
        var paragraphExpands = 0
        var dictCalls = 0
        compose.setContent {
            MaterialTheme {
                com.lexpira.feature.annotate.text.ContextualAnnotationToolbar(
                    onHighlight = {},
                    onAddNote = {},
                    onCopy = {},
                    onAddTag = {},
                    onUnderline = {},
                    onStrikethrough = {},
                    onResearchNote = {},
                    onExplain = {},
                    onDismiss = {},
                    onDictionary = { dictCalls++ },
                    onLocalSummary = {},
                    selectedText = "almost everything",
                    isStudyMode = false,
                    onExpandNextWord = { wordExpands++ },
                    onSelectSentence = { sentenceExpands++ },
                    onSelectParagraph = { paragraphExpands++ },
                )
            }
        }
        compose.onNodeWithText("2 kelime").assertIsDisplayed()
        compose.onNodeWithText("+Kelime").performClick()
        compose.onNodeWithText("Cümle").performClick()
        compose.onNodeWithText("Paragraf").performClick()
        compose.onNodeWithText("Sözlük").performClick()
        compose.onNodeWithText("Alt Çizgi").assertDoesNotExist()
        compose.onNodeWithText("Üstü Çiz").assertDoesNotExist()

        assertEquals(1, wordExpands)
        assertEquals(1, sentenceExpands)
        assertEquals(1, paragraphExpands)
        assertEquals(1, dictCalls)
    }
}
