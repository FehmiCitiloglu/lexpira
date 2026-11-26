package com.lexpira.core.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeLoggerTest {

    @Test
    fun `redact strips API keys, Gemini keys, bearer tokens, passwords, and basic auth URLs`() {
        val sample = "Auth failed: Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9 " +
            "x-goog-api-key=AIzaSyDummyKeyValue1234567890abcd " +
            "openai=sk-proj-abc1234567890 " +
            "claude=sk-ant-secret987654321 " +
            "password=MySuperSecretPassword " +
            "url=https://alice:hunter2@webdav.example.org/dav"

        val redacted = SafeLogger.redact(sample)

        assertFalse("Bearer token must be redacted: $redacted", redacted.contains("eyJhbGci"))
        assertFalse("Gemini key must be redacted: $redacted", redacted.contains("AIzaSyDummy"))
        assertFalse("OpenAI key must be redacted: $redacted", redacted.contains("sk-proj-abc"))
        assertFalse("Anthropic key must be redacted: $redacted", redacted.contains("sk-ant-secret"))
        assertFalse("Password must be redacted: $redacted", redacted.contains("MySuperSecretPassword"))
        assertFalse("Basic auth credentials must be redacted: $redacted", redacted.contains("hunter2"))
        assertTrue("Expected redaction markers", redacted.contains("[redacted]"))
    }
}
