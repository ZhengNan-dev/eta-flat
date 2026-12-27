package io.github.mangi.eta.data.model

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CardGenerationSettingsTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    @Test
    fun defaultsToDisabledAndRoundTripsSelectedModelId() {
        val default = CardGenerationSettings()
        assertNull(default.modelId)
        assertNull(default.reasoningEffort)
        assertNull(default.resolvedReasoningEffort)

        val decodedDefault = json.decodeFromString<CardGenerationSettings>("{}")
        assertEquals(default, decodedDefault)

        val selected = CardGenerationSettings(
            modelId = "local-model-id-123",
            reasoningEffort = ReasoningEffort.HIGH.wireValue,
        )
        assertEquals(ReasoningEffort.HIGH, selected.resolvedReasoningEffort)
        val encoded = json.encodeToString(selected)
        assertEquals(selected, json.decodeFromString<CardGenerationSettings>(encoded))

        val withUnknown = json.decodeFromString<CardGenerationSettings>(
            """{"modelId":"local-model-id-456","futureField":true}""",
        )
        assertEquals("local-model-id-456", withUnknown.modelId)
    }
}
