package com.lexpira.feature.reader

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.lexpira.core.common.ai.AiContentFlagCategory
import com.lexpira.core.common.ai.AiContentFlagRecord
import com.lexpira.core.common.ai.AiContentFlagStore
import com.lexpira.core.common.ai.AiFlagDeliveryStatus
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.designsystem.AiContentReportDialog
import com.lexpira.core.designsystem.AiContentReportTarget
import com.lexpira.core.designsystem.LexpiraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Accessibility & Google Play AI-Generated Content Policy UI verification tests:
 * - PageOrganizerScreen exposes localized EN/TR TalkBack labels and non-drag move buttons
 * - PageOrganizerScreen exposes liveRegion progress announcement when busy
 * - AiContentReportDialog logs locally with honest non-delivery confirmation & secret redaction
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
class AccessibilityAndAiReportUiTest {

    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `PageOrganizerScreen provides localized Turkish accessibility labels and non-drag reorder controls`() {
        var movedPair: Pair<Int, Int>? = null
        val uiState = PdfEditUiState(
            documentId = "doc-a11y",
            pageItems = listOf(
                OrganizerPageItem("sp-1", pageIndex = 0, rotationDegrees = 0),
                OrganizerPageItem("sp-2", pageIndex = 1, rotationDegrees = 0),
            ),
            isBusy = true,
        )

        compose.setContent {
            LexpiraTheme(appLanguage = AppLanguage.TURKISH) {
                PageOrganizerScreen(
                    uiState = uiState,
                    loadThumbnail = { null },
                    onToggleSelect = {},
                    onSelectAll = {},
                    onClearSelection = {},
                    onMovePage = { from, to -> movedPair = from to to },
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
                    onOpenPageInReader = {},
                )
            }
        }

        // Localized Turkish labels (zero mixed-language hardcoded English strings)
        compose.onNodeWithText("Tümünü seç").assertIsDisplayed()
        compose.onNodeWithContentDescription("Sayfa 1").assertIsDisplayed()
        compose.onNodeWithContentDescription("Sayfa 2").assertIsDisplayed()
        compose.onNodeWithContentDescription("PDF sayfaları güncelleniyor…").assertIsDisplayed()

        // Non-drag accessible reorder alternative: click "Sayfayı öne taşı" on page 2 (index 1 -> 0)
        val moveEarlierButtons = compose.onAllNodes(
            androidx.compose.ui.test.hasContentDescription("Sayfayı öne taşı"),
        )
        moveEarlierButtons[1].performClick()
        assertEquals(1 to 0, movedPair)
    }

    @Test
    fun `AiContentReportDialog records redacted local flag without claiming server transmission`() {
        val storeFile = File(tempFolder.root, AiContentFlagStore.RELATIVE_PATH)
        val store = AiContentFlagStore(storeFile, nowMillis = { 1_750_000_000_000L })
        var confirmedMsg: String? = null
        var confirmedRecord: AiContentFlagRecord? = null

        compose.setContent {
            LexpiraTheme(appLanguage = AppLanguage.ENGLISH) {
                AiContentReportDialog(
                    target = AiContentReportTarget(
                        surface = "AskPdfPanel",
                        providerId = "openai",
                        modelId = "gpt-4o-mini",
                    ),
                    onDismiss = {},
                    onCompleted = { msg, rec ->
                        confirmedMsg = msg
                        confirmedRecord = rec
                    },
                    flagStoreFactory = { store },
                )
            }
        }

        compose.onNodeWithText("Flag AI-Generated Output").assertIsDisplayed()
        compose.onNodeWithText("Inaccurate or hallucinated").performClick()
        compose.onNodeWithText("Optional note (redacted before saving)")
            .performTextInput("Wrong citation key sk-proj-neverlogthis12345")
        compose.onNodeWithText("Save Locally").performClick()

        val record = confirmedRecord
        assertNotNull(record)
        assertEquals(AiContentFlagCategory.INACCURATE_OR_HALLUCINATED, record!!.category)
        assertEquals(AiFlagDeliveryStatus.LOCAL_ONLY, record.deliveryStatus)
        assertFalse("Secrets must be redacted before storage", record.userNote.contains("sk-proj-neverlogthis"))
        assertTrue(
            "Confirmation must honestly state local-only storage",
            confirmedMsg.orEmpty().contains("not transmitted to any server", ignoreCase = true),
        )
        assertEquals(1, store.listFlags().size)
    }
}
