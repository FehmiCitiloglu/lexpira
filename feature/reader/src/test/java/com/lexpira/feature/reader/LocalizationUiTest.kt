package com.lexpira.feature.reader

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.common.preferences.UserPreferencesStore
import com.lexpira.core.designsystem.LexpiraTheme
import com.lexpira.feature.annotate.text.ContextualAnnotationToolbar
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalizationUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `UserPreferencesStore persists AppLanguage selection across updates`() = runTest {
        val store = UserPreferencesStore(RuntimeEnvironment.getApplication())
        assertEquals(AppLanguage.SYSTEM, store.preferences.first().appLanguage)

        store.setAppLanguage(AppLanguage.TURKISH)
        assertEquals(AppLanguage.TURKISH, store.preferences.first().appLanguage)

        store.setAppLanguage(AppLanguage.ENGLISH)
        assertEquals(AppLanguage.ENGLISH, store.preferences.first().appLanguage)

        store.setAppLanguage(AppLanguage.SYSTEM)
        assertEquals(AppLanguage.SYSTEM, store.preferences.first().appLanguage)
    }

    @Test
    fun `LexpiraTheme switches live UI immediately between English and Turkish`() {
        val languageState = mutableStateOf(AppLanguage.ENGLISH)
        compose.setContent {
            LexpiraTheme(appLanguage = languageState.value) {
                ContextualAnnotationToolbar(
                    onHighlight = {},
                    onAddNote = {},
                    onCopy = {},
                    onAddTag = {},
                    onUnderline = {},
                    onStrikethrough = {},
                    onResearchNote = {},
                    onExplain = {},
                    onDismiss = {},
                    onDictionary = {},
                    onLocalSummary = {},
                    selectedText = "two words",
                    isStudyMode = true,
                    onExpandNextWord = {},
                )
            }
        }

        compose.onNodeWithText("2 words").assertIsDisplayed()
        compose.onNodeWithText("AI Context").assertIsDisplayed()
        compose.onNodeWithText("Underline").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Strikeout").performScrollTo().assertIsDisplayed()

        compose.runOnIdle { languageState.value = AppLanguage.TURKISH }

        compose.onNodeWithText("2 kelime").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("AI Bağlam").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Alt Çizgi").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Üstü Çiz").performScrollTo().assertIsDisplayed()
    }
}
