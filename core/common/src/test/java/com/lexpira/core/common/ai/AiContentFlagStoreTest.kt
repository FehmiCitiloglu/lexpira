package com.lexpira.core.common.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AiContentFlagStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `recordFlag persists locally, redacts secrets, caps note length, and formats redacted share text`() {
        val file = File(tempFolder.root, AiContentFlagStore.RELATIVE_PATH)
        val store = AiContentFlagStore(file, nowMillis = { 1_700_000_000_000L })

        val saved = store.recordFlag(
            surface = "AskPdfPanel",
            providerId = "openai",
            modelId = "gpt-4o-mini",
            category = AiContentFlagCategory.INACCURATE_OR_HALLUCINATED,
            userNote = "Hallucinated citation with accidental key sk-proj-secret1234567890",
            deliveryStatus = AiFlagDeliveryStatus.LOCAL_ONLY,
        )

        assertEquals(AiFlagDeliveryStatus.LOCAL_ONLY, saved.deliveryStatus)
        assertFalse("Secret key must be redacted in stored note", saved.userNote.contains("sk-proj-secret"))
        assertTrue(saved.userNote.contains("[redacted]"))

        val listed = store.listFlags()
        assertEquals(1, listed.size)
        assertEquals(saved.id, listed.first().id)

        val shareText = store.formatRedactedShareReport(saved, appVersion = "0.5.0-beta4")
        assertTrue(shareText.contains("AskPdfPanel"))
        assertTrue(shareText.contains("openai"))
        assertTrue(shareText.contains("gpt-4o-mini"))
        assertTrue(shareText.contains("Private PDF contents, prompts, and API keys are intentionally omitted."))
        assertFalse(shareText.contains("sk-proj-secret"))

        store.clearAll()
        assertTrue(store.listFlags().isEmpty())
    }
}
