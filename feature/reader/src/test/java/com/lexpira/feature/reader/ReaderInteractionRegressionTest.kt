package com.lexpira.feature.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.lexpira.core.ai.domain.ContextualExplanation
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

        compose.onNodeWithText("AI Context").performClick()
        compose.onNodeWithText("+ Flashcard").performClick()
        compose.onNodeWithText("Dictionary").performClick()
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
        compose.onNodeWithText("Hover: On").assertIsDisplayed().performClick()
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
        compose.onNodeWithText("2 words").assertIsDisplayed()
        compose.onNodeWithText("+Word").performClick()
        compose.onNodeWithText("Sentence").performClick()
        compose.onNodeWithText("Paragraph").performClick()
        compose.onNodeWithText("Dictionary").performClick()
        compose.onNodeWithText("Underline").assertDoesNotExist()
        compose.onNodeWithText("Strikeout").assertDoesNotExist()

        assertEquals(1, wordExpands)
        assertEquals(1, sentenceExpands)
        assertEquals(1, paragraphExpands)
        assertEquals(1, dictCalls)
    }

    @Test
    fun `ExplanationCard keeps Save button accessible on long responses and transitions to Saved state`() {
        val capturedAnchor = DocumentTextAnchor(
            id = AnchorId("captured-anchor"),
            documentId = DocumentId("doc-lean"),
            documentRevision = 0,
            startPageIndex = 4,
            endPageIndex = 4,
            selectedText = "In business, a 'lean' enterprise is sustainable efficiency in action.",
            exactTextHash = "hash",
            prefixText = "",
            suffixText = "",
            startTextOffset = 0,
            endTextOffset = 65,
            pageGeometry = listOf(PageGeometry(4, listOf(TextQuad(10f, 10f, 200f, 40f)))),
            extractionMethod = ExtractionMethod.USER_SELECTED_REGION,
            extractionVersion = 1,
            createdAt = 1L,
            updatedAt = 1L,
        )
        val longExplanation = (1..24).joinToString("\n\n") { idx ->
            "Paragraph $idx: In this context, 'lean' focuses on sustainable efficiency, rapid iteration, and minimizing waste."
        }
        var savedCapture: ReaderViewModel.ExplanationUi.Result? = null
        var openedNotebook = 0

        compose.setContent {
            MaterialTheme {
                var cardState by remember {
                    mutableStateOf(
                        ReaderViewModel.ExplanationUi.Result(
                            explanation = ContextualExplanation(
                                word = capturedAnchor.selectedText,
                                explanationText = longExplanation,
                                modelId = "qwen/qwen3-vl-30b-a3b",
                                fromCache = false,
                                usage = null,
                                responseLanguage = "en",
                            ),
                            sourceAnchor = capturedAnchor,
                            sourcePageIndex = 4,
                            sourceQuote = capturedAnchor.selectedText,
                            savedAsResearchNote = false,
                        ),
                    )
                }
                ExplanationCard(
                    state = cardState,
                    onConfirm = {},
                    onRetry = {},
                    onOpenAiSettings = {},
                    onDismiss = {},
                    onSaveAsResearchNote = { result ->
                        savedCapture = result
                        cardState = cardState.copy(savedAsResearchNote = true)
                    },
                    onOpenResearch = { openedNotebook++ },
                )
            }
        }

        // Save button must stay visible and enabled even on a long explanation (no clipping)
        compose.onNodeWithText("Save as research note")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()

        assertEquals(capturedAnchor, savedCapture?.sourceAnchor)
        assertEquals(4, savedCapture?.sourcePageIndex)

        // Button transitions to disabled "Saved ✓" and exposes "Research notebook" shortcut
        compose.onNodeWithText("Saved ✓")
            .assertIsDisplayed()
            .assertIsNotEnabled()
        compose.onNodeWithText("Research notebook")
            .assertIsDisplayed()
            .performClick()

        assertEquals(1, openedNotebook)
    }

    @Test
    fun `ContextualAnnotationToolbar exposes Remove color when overlapping marks exist`() {
        var removedCount = 0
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
                    selectedText = "lean enterprise",
                    isStudyMode = false,
                    overlappingMarksCount = 2,
                    onRemoveMarks = { removedCount++ },
                )
            }
        }
        compose.onNodeWithText("Remove color (2)")
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, removedCount)
    }

    @Test
    fun `MarkInspectorCard switches highlight color and removes single or stacked marks`() {
        val anchor = DocumentTextAnchor(
            id = AnchorId("a-mark"),
            documentId = DocumentId("doc-1"),
            documentRevision = 0,
            startPageIndex = 0,
            endPageIndex = 0,
            selectedText = "Sustainable efficiency in action",
            exactTextHash = "h",
            prefixText = "",
            suffixText = "",
            startTextOffset = 0,
            endTextOffset = 32,
            pageGeometry = listOf(PageGeometry(0, listOf(TextQuad(10f, 10f, 100f, 30f)))),
            extractionMethod = ExtractionMethod.USER_SELECTED_REGION,
            extractionVersion = 1,
            createdAt = 1L,
            updatedAt = 1L,
        )
        val importantMark = Annotation(
            id = AnnotationId("ann-imp"),
            documentId = DocumentId("doc-1"),
            documentRevision = 0,
            type = AnnotationType.TEXT_HIGHLIGHT,
            anchors = listOf(anchor),
            authorLocalId = "local-user",
            colorArgb = com.lexpira.core.annotation.model.HighlightSemantic.IMPORTANT.defaultArgb,
            opacity = 1f,
            title = null,
            content = null,
            payload = AnnotationPayload.TextMark(com.lexpira.core.annotation.model.HighlightSemantic.IMPORTANT),
            createdAt = 100L,
            updatedAt = 100L,
            deletedAt = null,
        )
        val researchMark = Annotation(
            id = AnnotationId("ann-rn"),
            documentId = DocumentId("doc-1"),
            documentRevision = 0,
            type = AnnotationType.RESEARCH_REFERENCE,
            anchors = listOf(anchor.copy(id = AnchorId("a-rn"))),
            authorLocalId = "local-user",
            colorArgb = 0xFFB388FFL,
            opacity = 1f,
            title = "AI explanation",
            content = "Note body",
            payload = AnnotationPayload.ResearchNote(isAiGenerated = true),
            createdAt = 50L,
            updatedAt = 50L,
            deletedAt = null,
        )
        var changedSemantic: com.lexpira.core.annotation.model.HighlightSemantic? = null
        var removedPrimary: AnnotationId? = null
        var removedAllCalls = 0

        compose.setContent {
            MaterialTheme {
                MarkInspectorCard(
                    marks = listOf(importantMark, researchMark),
                    onChangeSemantic = { _, semantic -> changedSemantic = semantic },
                    onRemoveMark = { removedPrimary = it.id },
                    onRemoveAll = { removedAllCalls++ },
                    onOpenResearchNote = {},
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithText("Highlight · Important").assertIsDisplayed()
        compose.onNodeWithText("Definition").performScrollTo().performClick()
        assertEquals(com.lexpira.core.annotation.model.HighlightSemantic.DEFINITION, changedSemantic)

        compose.onNodeWithText("Remove color").assertIsDisplayed().performClick()
        assertEquals(importantMark.id, removedPrimary)

        compose.onNodeWithText("Remove all (2)").assertIsDisplayed().performClick()
        assertEquals(1, removedAllCalls)
    }

    @Test
    fun `MarginNotesPanel shows contained header, close button, and empty or populated notes`() {
        var closed = 0
        var jumpedId: AnnotationId? = null
        var openedId: AnnotationId? = null
        val anchor = DocumentTextAnchor(
            id = AnchorId("a-margin"),
            documentId = DocumentId("doc-1"),
            documentRevision = 0,
            startPageIndex = 2,
            endPageIndex = 2,
            selectedText = "Key theorem statement",
            exactTextHash = "h",
            prefixText = "",
            suffixText = "",
            startTextOffset = 0,
            endTextOffset = 21,
            pageGeometry = listOf(PageGeometry(2, listOf(TextQuad(10f, 100f, 120f, 120f)))),
            extractionMethod = ExtractionMethod.USER_SELECTED_REGION,
            extractionVersion = 1,
            createdAt = 1L,
            updatedAt = 1L,
        )
        val marginNote = Annotation(
            id = AnnotationId("ann-margin"),
            documentId = DocumentId("doc-1"),
            documentRevision = 0,
            type = AnnotationType.MARGIN_NOTE,
            anchors = listOf(anchor),
            authorLocalId = "local-user",
            colorArgb = 0xFFFFE066L,
            opacity = 1f,
            title = null,
            content = "Verify against proof in appendix.",
            payload = AnnotationPayload.MarginNote(),
            createdAt = 100L,
            updatedAt = 100L,
            deletedAt = null,
        )

        val notesState = mutableStateOf(emptyList<Annotation>())
        compose.setContent {
            MaterialTheme {
                com.lexpira.feature.annotate.text.MarginNotesPanel(
                    notes = notesState.value,
                    viewportTop = 0f,
                    viewportHeight = 1000f,
                    anchorYFor = { 100f },
                    onOpenNote = { openedId = it.id },
                    onJumpToSource = { jumpedId = it.id },
                    onClose = { closed++ },
                )
            }
        }

        compose.onNodeWithText("Margin notes").assertIsDisplayed()
        compose.onNodeWithText("No margin or research notes yet.", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Close margin notes").assertIsDisplayed().performClick()
        assertEquals(1, closed)

        compose.runOnIdle { notesState.value = listOf(marginNote) }
        compose.onNodeWithText("1").assertIsDisplayed()
        compose.onNodeWithText("Verify against proof in appendix.").assertIsDisplayed().performClick()
        assertEquals(marginNote.id, openedId)
        compose.onNodeWithContentDescription("Jump to source passage").performClick()
        assertEquals(marginNote.id, jumpedId)
    }

    @Test
    fun `ContextualAnnotationToolbar Study overflow keeps unique actions without duplicates`() {
        var marginCalls = 0
        var researchCalls = 0
        compose.setContent {
            MaterialTheme {
                com.lexpira.feature.annotate.text.ContextualAnnotationToolbar(
                    onHighlight = {},
                    onAddNote = {},
                    onCopy = {},
                    onAddTag = {},
                    onUnderline = {},
                    onStrikethrough = {},
                    onResearchNote = { researchCalls++ },
                    onExplain = {},
                    onDismiss = {},
                    onDictionary = {},
                    onLocalSummary = {},
                    onMarginNote = { marginCalls++ },
                    selectedText = "academic study passage",
                    isStudyMode = true,
                )
            }
        }

        compose.onNodeWithText("AI Context").assertIsDisplayed()
        compose.onNodeWithText("Summary").assertIsDisplayed()
        compose.onNodeWithText("Underline").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Strikeout").performScrollTo().assertIsDisplayed()

        compose.onNodeWithContentDescription("More annotation actions").performScrollTo().performClick()
        compose.onNodeWithText("Add margin note").assertIsDisplayed().performClick()
        assertEquals(1, marginCalls)

        compose.onNodeWithContentDescription("More annotation actions").performScrollTo().performClick()
        compose.onNodeWithText("Create research note").assertIsDisplayed().performClick()
        assertEquals(1, researchCalls)
    }

    @Test
    fun `ExplanationCard cleans broken PDF ligature text and shows active custom provider badge`() {
        val rawCorruptedSelection = "Startups have a similar engine that I call the engine of growth.\n" +
            "The markets and customers for startups are diverse: a toy\n" +
            "company,\n" +
            "a consulting )rm, and a manufacturing plant may not seem\n" +
            "like\n" +
            "they have much in common, but, as we'll see, they operate with\n" +
            "the same engine of growth."

        val anchor = DocumentTextAnchor(
            id = AnchorId("lean-anchor"),
            documentId = DocumentId("doc-lean"),
            documentRevision = 0,
            startPageIndex = 30,
            endPageIndex = 30,
            selectedText = rawCorruptedSelection,
            exactTextHash = "hash",
            prefixText = "",
            suffixText = "",
            startTextOffset = 0,
            endTextOffset = rawCorruptedSelection.length,
            pageGeometry = listOf(PageGeometry(30, listOf(TextQuad(10f, 10f, 200f, 40f)))),
            extractionMethod = ExtractionMethod.USER_SELECTED_REGION,
            extractionVersion = 1,
            createdAt = 1L,
            updatedAt = 1L,
        )

        compose.setContent {
            MaterialTheme {
                ExplanationCard(
                    state = ReaderViewModel.ExplanationUi.Result(
                        explanation = ContextualExplanation(
                            word = rawCorruptedSelection,
                            explanationText = "This passage introduces the 'engine of growth' metaphor.",
                            modelId = "gpt-4o-mini",
                            fromCache = false,
                            usage = null,
                            responseLanguage = "en",
                            providerId = "openai",
                            providerName = "OpenAI",
                        ),
                        sourceAnchor = anchor,
                        sourcePageIndex = 30,
                        sourceQuote = rawCorruptedSelection,
                        savedAsResearchNote = false,
                    ),
                    onConfirm = {},
                    onRetry = {},
                    onOpenAiSettings = {},
                    onDismiss = {},
                    providerName = "OpenAI",
                )
            }
        }

        compose.onNodeWithText("AI Context").assertIsDisplayed()
        compose.onNodeWithText("OpenAI").assertIsDisplayed()
        compose.onNodeWithText("gpt-4o-mini").assertIsDisplayed()
        compose.onNodeWithText("Selected Text").assertIsDisplayed()
        compose.onNodeWithText("Show full").assertIsDisplayed().performClick()
        compose.onNodeWithText("Collapse").assertIsDisplayed()
        compose.onNodeWithText("a consulting firm,", substring = true).assertIsDisplayed()
        compose.onNodeWithText(")rm", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Copy explanation").assertIsDisplayed()
        compose.onNodeWithText("Save as research note").assertIsDisplayed()
    }

    @Test
    fun `HoverWordCard displays AI translation hero card opt-in button and Tier 3 ML Kit controls`() {
        var enableAiCalls = 0
        var enableMlKitCalls = 0
        var systemTranslateCalls = 0
        val candidate = com.lexpira.core.input.HoverWordResult.Candidate(
            word = "mitigate",
            sentence = "Measures to mitigate risk.",
            anchorX = 120f,
            anchorY = 120f,
        )
        val previewState = mutableStateOf(
            ReaderViewModel.HoverLexicalPreview(
                surfaceForm = "mitigate",
                lemma = "mitigate",
                language = "en",
                ipa = "/ˈmɪtɪɡeɪt/",
                contextSentence = candidate.sentence,
                translatedWord = null,
                translatedSentence = null,
                senses = emptyList(),
                activeSource = ReaderViewModel.HoverTranslationSource.NONE,
                aiActionState = ReaderViewModel.HoverAiActionState.NEEDS_OPT_IN,
                aiProviderDisplayName = "OpenAI",
                mlKitAvailable = false,
                mlKitNeedsModelDownload = true,
            ),
        )

        compose.setContent {
            MaterialTheme {
                HoverWordCard(
                    candidate = candidate,
                    preview = previewState.value,
                    savedToCards = false,
                    onQuickSaveCard = {},
                    onAiExplain = {},
                    onOpenDictionary = {},
                    onDismiss = {},
                    onEnableAiAndTranslate = { enableAiCalls++ },
                    onEnableMlKit = { enableMlKitCalls++ },
                    onSystemTranslate = { systemTranslateCalls++ },
                )
            }
        }

        compose.onNodeWithText("✨ Translate with OpenAI").assertIsDisplayed().performClick()
        compose.onNodeWithText("Enable On-Device Translate").assertIsDisplayed().performClick()
        compose.onNodeWithText("System Translate").performScrollTo().performClick()
        assertEquals(1, enableAiCalls)
        assertEquals(1, enableMlKitCalls)
        assertEquals(1, systemTranslateCalls)

        compose.runOnIdle {
            previewState.value = previewState.value.copy(
                activeSource = ReaderViewModel.HoverTranslationSource.AI_CONTEXTUAL,
                aiActionState = ReaderViewModel.HoverAiActionState.READY,
                aiTranslation = ReaderViewModel.HoverAiTranslation(
                    wordMeaning = "hafifletmek",
                    sentenceTranslation = "Riski hafifletmeye yönelik önlemler.",
                    certainty = "LIKELY",
                    lemma = "mitigate",
                    partOfSpeech = "verb",
                    alternativeMeanings = listOf("azaltmak"),
                    synonyms = listOf("alleviate"),
                    providerName = "OpenAI",
                    modelId = "gpt-4o-mini",
                    fromCache = true,
                    generatedAtMillis = 100L,
                ),
                translatedWord = "hafifletmek",
                translatedSentence = "Riski hafifletmeye yönelik önlemler.",
            )
        }

        compose.onNodeWithText("✨ OpenAI · cached").assertIsDisplayed()
        compose.onNodeWithText("hafifletmek").assertIsDisplayed()
        compose.onNodeWithText("Riski hafifletmeye yönelik önlemler.").assertIsDisplayed()
        compose.onNodeWithText("+ Flashcard").assertIsDisplayed()
    }

    @Test
    fun `HoverWordCard touch clicks do not lock card hover state and corridor leaves neighboring lines open`() {
        val cardBelowBounds = androidx.compose.ui.geometry.Rect(
            left = 400f,
            top = 540f,
            right = 760f,
            bottom = 800f,
        )
        // Moving down from anchor (500, 500) into the card stays inside the corridor.
        assertTrue(
            isPointInHoverCorridor(
                x = 500f,
                y = 520f,
                anchorX = 500f,
                anchorY = 500f,
                cardBounds = cardBelowBounds,
                corridorPadPx = 16f,
            ),
        )
        // Moving to a word on the line ABOVE anchor (y = 460) or far to the right (x = 850) must NOT be trapped.
        org.junit.Assert.assertFalse(
            isPointInHoverCorridor(
                x = 500f,
                y = 460f,
                anchorX = 500f,
                anchorY = 500f,
                cardBounds = cardBelowBounds,
                corridorPadPx = 16f,
            ),
        )
        org.junit.Assert.assertFalse(
            isPointInHoverCorridor(
                x = 850f,
                y = 500f,
                anchorX = 500f,
                anchorY = 500f,
                cardBounds = cardBelowBounds,
                corridorPadPx = 16f,
            ),
        )

        var cardHoverChangedToTrue = false
        var interactCalls = 0
        val candidate = com.lexpira.core.input.HoverWordResult.Candidate(
            word = "resilient",
            sentence = "A resilient pipeline.",
            anchorX = 500f,
            anchorY = 500f,
        )
        compose.setContent {
            MaterialTheme {
                HoverWordCard(
                    candidate = candidate,
                    preview = null,
                    savedToCards = false,
                    onQuickSaveCard = {},
                    onAiExplain = {},
                    onOpenDictionary = {},
                    onDismiss = {},
                    onCardHoverChange = { inside ->
                        if (inside) cardHoverChangedToTrue = true
                    },
                    onCardInteract = { interactCalls++ },
                )
            }
        }
        compose.onNodeWithText("resilient").performClick()
        assertTrue(interactCalls >= 1)
        org.junit.Assert.assertFalse(
            "Touch click must not lock isPointerInHoverCard=true because touch emits no Exit event",
            cardHoverChangedToTrue,
        )
    }

    @Test
    fun `PageOrganizerScreen tile click invokes onOpenPageInReader and returns from PAGES mode with target page`() {
        var workspaceMode by mutableStateOf(com.lexpira.core.input.WorkspaceDocumentMode.PAGES)
        var pendingJump by mutableStateOf<PendingPageJump?>(null)
        var reopenedWithPage by mutableStateOf<Int?>(null)
        var androidViewRebindCount = 0

        val pageItems = (0 until 6).map { idx ->
            OrganizerPageItem(
                stablePageId = "page-$idx",
                pageIndex = idx,
                rotationDegrees = 0,
                widthPoints = 612f,
                heightPoints = 792f,
            )
        }
        val editState = PdfEditUiState(
            workspaceMode = com.lexpira.core.input.WorkspaceDocumentMode.PAGES,
            pageItems = pageItems,
        )

        val boundViews = mutableSetOf<PdfReaderView>()

        compose.setContent {
            com.lexpira.core.designsystem.LexpiraTheme(
                appLanguage = com.lexpira.core.common.preferences.AppLanguage.ENGLISH,
            ) {
                if (workspaceMode == com.lexpira.core.input.WorkspaceDocumentMode.PAGES) {
                    PageOrganizerScreen(
                        uiState = editState,
                        loadThumbnail = { null },
                        onToggleSelect = {},
                        onSelectAll = {},
                        onClearSelection = {},
                        onMovePage = { _, _ -> },
                        onRotateLeft = {},
                        onRotateRight = {},
                        onDuplicatePage = {},
                        onRequestDelete = {},
                        onConfirmDelete = {},
                        onCancelDelete = {},
                        onAddBlankPage = {},
                        onAddImagePage = {},
                        onImportPdfPages = {},
                        onOpenMergeSplit = {},
                        onUndo = {},
                        onRedo = {},
                        onSaveRevision = {},
                        onSaveAsCopy = {},
                        onDiscard = {},
                        onOpenPageInReader = { pageIdx ->
                            pendingJump = PendingPageJump(pageIndex = pageIdx)
                            workspaceMode = com.lexpira.core.input.WorkspaceDocumentMode.READ
                        },
                    )
                } else {
                    // Simulates ReaderScreen recreating PdfReaderView when leaving PAGES mode
                    androidx.compose.ui.viewinterop.AndroidView(
                        factory = { ctx -> PdfReaderView(ctx) },
                        update = { view ->
                            if (view !in boundViews) {
                                boundViews += view
                                androidViewRebindCount++
                                val jump = pendingJump
                                pendingJump = null
                                if (jump != null) {
                                    reopenedWithPage = jump.pageIndex
                                }
                            }
                        },
                        onRelease = { view ->
                            boundViews -= view
                        },
                    )
                }
            }
        }

        // Scroll the LazyVerticalGrid to page 4 (index 3) and click its thumbnail tile
        compose.onNode(androidx.compose.ui.test.hasScrollAction()).performScrollToIndex(3)
        compose.onNode(
            androidx.compose.ui.test.hasText("4") and androidx.compose.ui.test.hasClickAction(),
        ).assertIsDisplayed().performClick()
        compose.waitForIdle()

        assertEquals(com.lexpira.core.input.WorkspaceDocumentMode.READ, workspaceMode)
        assertEquals(1, androidViewRebindCount)
        assertEquals(3, reopenedWithPage)
    }
}
