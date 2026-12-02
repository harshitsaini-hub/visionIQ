package com.visioniq.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

class GeminiServiceTest {

    @Test
    @DisplayName("Should fail fast on boot validation when dedicated VISIONIQ_GROQ_API_KEY and VISIONIQ_AI_API_KEY are missing")
    void testFailsFastWhenProjectKeysMissing() {
        GeminiService service = new GeminiService();
        ReflectionTestUtils.setField(service, "visionIqGroqApiKey", "");
        ReflectionTestUtils.setField(service, "visionIqAiApiKey", "");
        ReflectionTestUtils.setField(service, "failFast", true);

        IllegalStateException ex = assertThrows(IllegalStateException.class, service::validateConfiguration);
        assertTrue(ex.getMessage().contains("VISIONIQ_GROQ_API_KEY"));
        assertTrue(ex.getMessage().contains("ERL"));
    }

    @Test
    @DisplayName("Should fail fast on invocation even if legacy GROQ_API_KEY or GEMINI_API_KEY exist")
    void testIgnoresLegacyErlKeysWhenDedicatedKeysUnset() {
        System.setProperty("GROQ_API_KEY", "legacy-erl-secret-ignored");
        System.setProperty("GEMINI_API_KEY", "legacy-gemini-secret-ignored");
        try {
            GeminiService service = new GeminiService();
            ReflectionTestUtils.setField(service, "visionIqGroqApiKey", "");
            ReflectionTestUtils.setField(service, "visionIqAiApiKey", "");
            ReflectionTestUtils.setField(service, "failFast", true);

            assertThrows(IllegalStateException.class, () -> service.callGemini("Test route prompt"));
        } finally {
            System.clearProperty("GROQ_API_KEY");
            System.clearProperty("GEMINI_API_KEY");
        }
    }

    @Test
    @DisplayName("Should accept dedicated VISIONIQ_GROQ_API_KEY on boot validation cleanly")
    void testAcceptsDedicatedGroqCloudKey() {
        GeminiService service = new GeminiService();
        ReflectionTestUtils.setField(service, "visionIqGroqApiKey", "gsk_dedicated_test_token");
        ReflectionTestUtils.setField(service, "visionIqAiApiKey", "");
        ReflectionTestUtils.setField(service, "failFast", true);

        assertDoesNotThrow(service::validateConfiguration);
    }
}
