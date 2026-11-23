package com.lexpira.feature.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class PaneCounter : ViewModel() { var count by mutableIntStateOf(0) }

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkspaceIsolationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `document viewmodels are isolated and survive adaptive layout movement`() {
        var wide by mutableStateOf(true)
        var secondVisible by mutableStateOf(true)
        compose.setContent {
            MaterialTheme {
                val primary = rememberNavController()
                val secondary = rememberNavController()
                @Composable fun pane(id: String, first: Boolean) {
                    DocumentPaneHost(if (first) primary else secondary, id) { document ->
                        val vm: PaneCounter = viewModel { PaneCounter() }
                        TextButton(onClick = { vm.count++ }) { Text("$document:${vm.count}") }
                    }
                }
                if (wide) Row {
                    Box(Modifier.weight(1f)) { pane("first", true) }
                    Box(Modifier.weight(1f)) { pane("second", false) }
                } else Column {
                    Box(Modifier.weight(1f)) { pane("first", true) }
                    if (secondVisible) Box(Modifier.weight(1f)) { pane("second", false) }
                }
            }
        }
        compose.onNodeWithText("first:0").performClick()
        compose.onNodeWithText("first:1").assertExists()
        compose.onNodeWithText("second:0").assertExists()
        compose.runOnIdle { wide = false }
        compose.onNodeWithText("first:1").assertExists()
        compose.onNodeWithText("second:0").assertExists()
        compose.onNodeWithText("second:0").performClick()
        compose.onNodeWithText("second:1").assertExists()
        compose.onNodeWithText("first:1").assertExists()
        compose.runOnIdle { secondVisible = false }
        compose.onNodeWithText("second:1").assertDoesNotExist()
        compose.runOnIdle { secondVisible = true }
        compose.onNodeWithText("second:1").assertExists()
    }

    @Test fun `same document opened in both panes keeps strictly isolated ViewModelStores`() {
        var wide by mutableStateOf(true)
        compose.setContent {
            MaterialTheme {
                val primary = rememberNavController()
                val secondary = rememberNavController()
                @Composable fun sameDocPane(label: String, isPrimary: Boolean) {
                    DocumentPaneHost(if (isPrimary) primary else secondary, "same-doc-id") { document ->
                        val vm: PaneCounter = viewModel { PaneCounter() }
                        TextButton(onClick = { vm.count++ }) { Text("$label:$document:${vm.count}") }
                    }
                }
                if (wide) {
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f)) { sameDocPane("L", true) }
                        Box(Modifier.weight(1f)) { sameDocPane("R", false) }
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f)) { sameDocPane("L", true) }
                        Box(Modifier.weight(1f)) { sameDocPane("R", false) }
                    }
                }
            }
        }
        // Increment left pane twice and right pane once; both share the same documentId but never collide.
        compose.onNodeWithText("L:same-doc-id:0").performClick()
        compose.onNodeWithText("L:same-doc-id:1").performClick()
        compose.onNodeWithText("L:same-doc-id:2").assertExists()
        compose.onNodeWithText("R:same-doc-id:0").assertExists()

        compose.onNodeWithText("R:same-doc-id:0").performClick()
        compose.onNodeWithText("R:same-doc-id:1").assertExists()
        compose.onNodeWithText("L:same-doc-id:2").assertExists()

        // Survive wide -> narrow adaptive switch
        compose.runOnIdle { wide = false }
        compose.onNodeWithText("L:same-doc-id:2").assertExists()
        compose.onNodeWithText("R:same-doc-id:1").assertExists()
    }

    @Test fun `draggable split divider resets to center on double tap`() {
        var fraction by mutableFloatStateOf(0.65f)
        compose.setContent {
            MaterialTheme {
                Row(Modifier.fillMaxSize()) {
                    DraggableSplitDivider(
                        splitFraction = fraction,
                        containerWidthPx = 1000,
                        contentDescriptionText = "Split divider",
                        onSplitFractionChange = { fraction = it },
                        onResetToCenter = { fraction = WorkspacePolicy.DEFAULT_SPLIT_FRACTION },
                    )
                }
            }
        }
        compose.onNodeWithContentDescription("Split divider").performTouchInput { doubleClick() }
        compose.runOnIdle {
            assertEquals(WorkspacePolicy.DEFAULT_SPLIT_FRACTION, fraction, 0.001f)
        }
    }
}
