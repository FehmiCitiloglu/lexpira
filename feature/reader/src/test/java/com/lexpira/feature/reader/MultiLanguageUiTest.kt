package com.lexpira.feature.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.lexpira.core.ai.domain.ContextualExplanation
import com.lexpira.core.ai.domain.TranslationWebSource
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.designsystem.LexpiraTheme
import com.lexpira.core.input.HoverWordResult
import com.lexpira.feature.annotate.text.ContextualAnnotationToolbar
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MultiLanguageUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `ContextualAnnotationToolbar shows localized Translate chip and invokes onTranslate`() {
        var clicks = 0
        var appLang by mutableStateOf(AppLanguage.TURKISH)
        compose.setContent {
            LexpiraTheme(appLanguage = appLang) {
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
                    selectedText = "Hello world",
                    onTranslate = { clicks++ },
                )
            }
        }

        compose.onNodeWithText("Çevir").assertIsDisplayed().performClick()
        assertEquals(1, clicks)

        appLang = AppLanguage.ENGLISH
        compose.waitForIdle()
        compose.onNodeWithText("Translate").assertIsDisplayed().performClick()
        assertEquals(2, clicks)
    }

    @Test
    fun `ExplanationCard lets user switch reply language via LanguageSelectorDialog`() {
        var selectedLanguage: String? = null
        val state = ReaderViewModel.ExplanationUi.Result(
            explanation = ContextualExplanation(
                word = "Epistemology",
                explanationText = "Theory of knowledge.",
                modelId = "gpt-4o-mini",
                fromCache = false,
                usage = null,
                responseLanguage = null,
                providerId = "openai",
                providerName = "OpenAI",
            ),
            sourcePageIndex = 0,
            sourceQuote = "Epistemology",
        )

        compose.setContent {
            LexpiraTheme(appLanguage = AppLanguage.ENGLISH) {
                ExplanationCard(
                    state = state,
                    onConfirm = {},
                    onRetry = {},
                    onOpenAiSettings = {},
                    onDismiss = {},
                    providerName = "OpenAI",
                    currentLanguageCode = null,
                    onChangeLanguage = { selectedLanguage = it },
                )
            }
        }

        compose.onNodeWithText("Reply:", substring = true).assertIsDisplayed().performClick()
        compose.onNodeWithText("Deutsch", substring = true).assertIsDisplayed().performClick()

        assertEquals("de", selectedLanguage)
    }

    @Test
    fun `HoverWordCard displays target language pill web search action and web source chips`() {
        var webSearchClicks = 0
        var chosenTarget: String? = null
        val candidate = HoverWordResult.Candidate(
            word = "epistemic",
            sentence = "An epistemic claim.",
            anchorX = 100f,
            anchorY = 100f,
        )
        val preview = ReaderViewModel.HoverLexicalPreview(
            surfaceForm = "epistemic",
            lemma = "epistemic",
            language = "en",
            ipa = null,
            contextSentence = "An epistemic claim.",
            translatedWord = "epistemisch",
            translatedSentence = "Eine epistemische Behauptung.",
            senses = emptyList(),
            targetLanguage = "de",
            activeSource = ReaderViewModel.HoverTranslationSource.AI_CONTEXTUAL,
            aiTranslation = ReaderViewModel.HoverAiTranslation(
                wordMeaning = "epistemisch",
                sentenceTranslation = "Eine epistemische Behauptung.",
                certainty = "LIKELY",
                providerName = "OpenAI",
                modelId = "gpt-4o-mini",
                fromCache = false,
                generatedAtMillis = 1_000L,
                detectedSourceLanguage = "en",
                webSources = listOf(
                    TranslationWebSource(
                        provider = "Wiktionary",
                        title = "epistemic",
                        url = "https://en.wiktionary.org/wiki/epistemic",
                    ),
                ),
            ),
            aiActionState = ReaderViewModel.HoverAiActionState.READY,
            targetLanguagePreference = "de",
            detectedSourceLanguage = "en",
            webSources = listOf(
                TranslationWebSource(
                    provider = "Wiktionary",
                    title = "epistemic",
                    url = "https://en.wiktionary.org/wiki/epistemic",
                ),
            ),
        )

        compose.setContent {
            LexpiraTheme(appLanguage = AppLanguage.ENGLISH) {
                HoverWordCard(
                    candidate = candidate,
                    preview = preview,
                    savedToCards = false,
                    onQuickSaveCard = {},
                    onAiExplain = {},
                    onOpenDictionary = {},
                    onDismiss = {},
                    onChangeTargetLanguage = { chosenTarget = it },
                    onWebSearchTranslate = { webSearchClicks++ },
                )
            }
        }

        compose.onNodeWithText("Search web").assertIsDisplayed().performClick()
        assertEquals(1, webSearchClicks)

        compose.onNodeWithText("Wiktionary", substring = true).assertIsDisplayed()
        compose.onNodeWithText("EN → DE", substring = true).assertIsDisplayed().performClick()
        compose.onNodeWithText("Français", substring = true).assertIsDisplayed().performClick()
        assertEquals("fr", chosenTarget)
    }
}
