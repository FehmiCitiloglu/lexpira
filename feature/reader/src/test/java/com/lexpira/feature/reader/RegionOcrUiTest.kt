package com.lexpira.feature.reader

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.designsystem.LexpiraTheme
import com.lexpira.core.dictionary.language.OcrPage
import com.lexpira.core.dictionary.language.OcrWord
import com.lexpira.core.ink.InkPagePoint
import com.lexpira.core.ink.InkToolStateMachine
import com.lexpira.core.ink.LassoRegion
import com.lexpira.feature.annotate.AnnotationToolbar
import com.lexpira.feature.annotate.AnnotationViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RegionOcrUiTest {

    @get:Rule
    val compose = createComposeRule()

    private val sampleRegion = LassoRegion.fromPoints(
        pageIndex = 0,
        points = listOf(InkPagePoint(10f, 10f), InkPagePoint(100f, 10f), InkPagePoint(100f, 50f)),
    )!!

    @Test
    fun `AnnotationToolbar shows localized area OCR action when lasso selects PDF region without ink strokes`() {
        var ocrClicked = false
        compose.setContent {
            LexpiraTheme(appLanguage = AppLanguage.TURKISH) {
                AnnotationToolbar(
                    state = AnnotationViewModel.UiState(
                        mode = InkToolStateMachine.InkMode.LASSO,
                        selection = emptySet(),
                        lassoRegion = sampleRegion,
                    ),
                    onModeChange = {},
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
                    onRecognizeSelectionOcr = { ocrClicked = true },
                )
            }
        }

        compose.onNodeWithText("Alan seçildi").assertIsDisplayed()
        compose.onNodeWithText("Metni Oku (OCR)").assertIsDisplayed().performClick()
        assertTrue(ocrClicked)
    }

    @Test
    fun `AnnotationToolbar preserves stroke selection actions alongside compact OCR button`() {
        var ocrClicked = false
        compose.setContent {
            LexpiraTheme(appLanguage = AppLanguage.ENGLISH) {
                AnnotationToolbar(
                    state = AnnotationViewModel.UiState(
                        mode = InkToolStateMachine.InkMode.LASSO,
                        selection = setOf("s1", "s2"),
                        lassoRegion = sampleRegion,
                    ),
                    onModeChange = {},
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
                    onRecognizeSelectionOcr = { ocrClicked = true },
                )
            }
        }

        compose.onNodeWithText("2 selected · Drag box to move").assertIsDisplayed()
        compose.onNodeWithText("Duplicate").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Delete").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("OCR").performScrollTo().assertIsDisplayed().performClick()
        assertTrue(ocrClicked)
    }

    @Test
    fun `RegionOcrSheet shows consent gate and invokes enable callback`() {
        var enabled = false
        compose.setContent {
            LexpiraTheme(appLanguage = AppLanguage.TURKISH) {
                RegionOcrSheet(
                    state = ReaderViewModel.RegionOcrUi.ConsentRequired(sampleRegion, emptyList()),
                    onEnableMlKit = { enabled = true },
                    onRetry = {},
                    onDismiss = {},
                    onCopy = {},
                    onExplain = {},
                    onSummarize = {},
                    onSaveNote = {},
                    onWordClick = {},
                )
            }
        }

        compose.onNodeWithText("Seçili Alan OCR").assertIsDisplayed()
        compose.onNodeWithText("Google dil araçları etkinleştirilsin mi?").assertIsDisplayed()
        compose.onNodeWithText("Google ML Kit gizlilik ayrıntıları").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Kabul ediyorum · aç").performScrollTo().assertIsDisplayed().performClick()
        assertTrue(enabled)
    }

    @Test
    fun `RegionOcrSheet ready state exposes copy explain summary save note and word lookup`() {
        var copiedText: String? = null
        var explainedText: String? = null
        var notedText: String? = null
        var clickedWord: String? = null
        val ocrPage = OcrPage(
            text = "Quantum optics",
            words = listOf(
                OcrWord("Quantum", 0, 7, 10f, 10f, 50f, 25f),
                OcrWord("optics", 8, 14, 55f, 10f, 95f, 25f),
            ),
        )
        compose.setContent {
            LexpiraTheme(appLanguage = AppLanguage.ENGLISH) {
                RegionOcrSheet(
                    state = ReaderViewModel.RegionOcrUi.Ready(sampleRegion, ocrPage, fromInkFallback = true),
                    onEnableMlKit = {},
                    onRetry = {},
                    onDismiss = {},
                    onCopy = { copiedText = it },
                    onExplain = { explainedText = it },
                    onSummarize = {},
                    onSaveNote = { notedText = it },
                    onWordClick = { clickedWord = it.text },
                )
            }
        }

        compose.onNodeWithText("Recognized from handwritten ink inside selection").assertIsDisplayed()
        compose.onNodeWithText("Copy").performScrollTo().performClick()
        assertEquals("Quantum optics", copiedText)

        compose.onNodeWithText("AI Context").performScrollTo().performClick()
        assertEquals("Quantum optics", explainedText)

        compose.onNodeWithText("Research Note").performScrollTo().performClick()
        assertEquals("Quantum optics", notedText)

        compose.onNodeWithText("Quantum").performScrollTo().performClick()
        assertEquals("Quantum", clickedWord)
    }
}
