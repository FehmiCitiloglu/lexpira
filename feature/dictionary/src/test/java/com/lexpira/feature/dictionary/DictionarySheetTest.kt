package com.lexpira.feature.dictionary

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.lexpira.core.dictionary.domain.DictionaryLookup

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DictionarySheetTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `missing pack explains next step and opens vocabulary`() {
        var opens = 0
        compose.setContent {
            MaterialTheme {
                DictionarySheet(
                    DictionaryUiState(request = DictionaryRequest("doc", 0, "bank", "The bank closed."),
                        lookup = DictionaryLookup("bank", "bank", listOf("bank"), emptyList(), true)),
                    onLanguage = {}, onSave = { _, _ -> }, onDismiss = {}, onOpenVocabulary = { opens++ },
                )
            }
        }
        compose.onNodeWithText("The bank closed.").assertIsDisplayed()
        compose.onNodeWithText("No dictionary pack is installed", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Open vocabulary & dictionary packs").performScrollTo().performClick()
        assertEquals(1, opens)
    }
    @Test fun `language is an explicit user choice`() {
        var language = "en"
        compose.setContent {
            MaterialTheme {
                DictionarySheet(DictionaryUiState(request = DictionaryRequest("doc", 0, "bank", "bank")),
                    onLanguage = { language = it }, onSave = { _, _ -> }, onDismiss = {}, onOpenVocabulary = {})
            }
        }
        compose.onNodeWithText("Türkçe").performClick()
        assertEquals("tr", language)
    }
}
