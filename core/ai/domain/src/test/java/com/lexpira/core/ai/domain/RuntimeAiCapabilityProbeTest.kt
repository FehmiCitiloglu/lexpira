package com.lexpira.core.ai.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeAiCapabilityProbeTest {

    @Test
    fun `never claims Galaxy AI internal APIs or unsupported Samsung capabilities`() {
        val nonSamsung = RuntimeAiCapabilityProbe.inspect(
            context = null,
            manufacturer = "Google",
            classPresent = { name -> name.startsWith("com.google.mlkit.") },
        )
        val byId = nonSamsung.associateBy { it.capabilityId }
        assertEquals(RuntimeCapabilityStatus.API_UNAVAILABLE, byId["samsung_galaxy_ai_internal"]?.status)
        assertEquals(RuntimeCapabilityStatus.DEVICE_UNSUPPORTED, byId["samsung_spen_remote_actions"]?.status)
        assertEquals(RuntimeCapabilityStatus.PUBLIC_API_AVAILABLE_NOT_TESTED, byId["mlkit_ocr_v2"]?.status)
        assertEquals(RuntimeCapabilityStatus.PUBLIC_API_AVAILABLE_NOT_TESTED, byId["mlkit_translate"]?.status)
        assertEquals(RuntimeCapabilityStatus.PUBLIC_API_AVAILABLE_NOT_TESTED, byId["mlkit_genai_aicore_summary"]?.status)
        // Must never claim SUPPORTED_AND_TESTED without actual hardware test verification
        assertTrue(nonSamsung.none { it.status == RuntimeCapabilityStatus.SUPPORTED_AND_TESTED })

        val samsung = RuntimeAiCapabilityProbe.inspect(
            context = null,
            manufacturer = "samsung",
            classPresent = { false },
        ).associateBy { it.capabilityId }
        assertEquals(RuntimeCapabilityStatus.API_UNAVAILABLE, samsung["samsung_galaxy_ai_internal"]?.status)
        assertEquals(RuntimeCapabilityStatus.PUBLIC_API_AVAILABLE_NOT_TESTED, samsung["samsung_spen_remote_actions"]?.status)
    }
}
