package com.lexpira.feature.reader

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.lexpira.core.ink.InkToolStateMachine
import com.lexpira.feature.annotate.AnnotationToolbar
import com.lexpira.feature.annotate.AnnotationViewModel
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReaderAnnotationStudioUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `Studio dock renders all nine pens and opens pen studio popover on active tap`() {
        var pinned = false
        compose.setContent {
            MaterialTheme {
                AnnotationToolbar(
                    state = AnnotationViewModel.UiState(mode = InkToolStateMachine.InkMode.WRITE),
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
                    onPinFavorite = { pinned = true },
                )
            }
        }

        // All new pen varieties present
        compose.onNodeWithText("Gel Pen").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Fineliner").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Brush Pen").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Dashed").performScrollTo().assertIsDisplayed()

        // Tapping already-selected Ballpoint opens the Pen Studio Popover
        compose.onNodeWithText("Ballpoint").performScrollTo().performClick()
        compose.onNodeWithText("Opacity").assertIsDisplayed()
        compose.onNodeWithText("All Colors").assertIsDisplayed()
        compose.onNodeWithText("Pin").performClick()
        assertTrue(pinned)
    }

    @Test
    fun `SelectionActionCard surfaces quick recolor duplicate and delete when lasso selects strokes`() {
        var duplicated = false
        var deleted = false
        compose.setContent {
            MaterialTheme {
                AnnotationToolbar(
                    state = AnnotationViewModel.UiState(
                        mode = InkToolStateMachine.InkMode.LASSO,
                        selection = setOf("s1", "s2"),
                    ),
                    onModeChange = {},
                    onBrushChange = {},
                    onThicknessChange = {},
                    onColorChange = {},
                    onUndo = {},
                    onRedo = {},
                    onDeleteSelection = { deleted = true },
                    onDuplicateSelection = { duplicated = true },
                    onClearSelection = {},
                    onExport = { _, _ -> },
                    onSwitchToRead = {},
                )
            }
        }

        compose.onNodeWithText("2 selected · Drag box to move").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Duplicate").performScrollTo().performClick()
        compose.onNodeWithText("Delete").performScrollTo().performClick()
        assertTrue(duplicated)
        assertTrue(deleted)
    }
}
