package com.lexpira.feature.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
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
                val primary = rememberNavController(); val secondary = rememberNavController()
                @Composable fun pane(id: String, first: Boolean) {
                    DocumentPaneHost(if (first) primary else secondary, id) { document ->
                        val vm: PaneCounter = viewModel { PaneCounter() }
                        TextButton(onClick = { vm.count++ }) { Text("$document:${vm.count}") }
                    }
                }
                if (wide) Row { Box(Modifier.weight(1f)) { pane("first", true) }; Box(Modifier.weight(1f)) { pane("second", false) } }
                else Column { Box(Modifier.weight(1f)) { pane("first", true) }; if (secondVisible) Box(Modifier.weight(1f)) { pane("second", false) } }
            }
        }
        compose.onNodeWithText("first:0").performClick()
        compose.onNodeWithText("first:1").assertExists(); compose.onNodeWithText("second:0").assertExists()
        compose.runOnIdle { wide = false }
        compose.onNodeWithText("first:1").assertExists(); compose.onNodeWithText("second:0").assertExists()
        compose.onNodeWithText("second:0").performClick()
        compose.onNodeWithText("second:1").assertExists(); compose.onNodeWithText("first:1").assertExists()
        compose.runOnIdle { secondVisible = false }
        compose.onNodeWithText("second:1").assertDoesNotExist()
        compose.runOnIdle { secondVisible = true }
        compose.onNodeWithText("second:1").assertExists()
    }
}
