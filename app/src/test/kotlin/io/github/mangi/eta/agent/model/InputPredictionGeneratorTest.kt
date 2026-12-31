package io.github.mangi.eta.agent.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InputPredictionGeneratorTest {
    @Test
    fun sanitizeStripsQuotesAndRejectsNull() {
        assertEquals(
            "微生物学也重新导出一下最新版",
            InputPredictionGenerator.sanitizePrediction("“微生物学也重新导出一下最新版”"),
        )
        assertNull(InputPredictionGenerator.sanitizePrediction("null"))
        assertNull(InputPredictionGenerator.sanitizePrediction("  "))
    }

    @Test
    fun snippetKeepsRecentTurnsOnly() {
        val snippet = InputPredictionGenerator.buildSnippet(
            listOf(
                "旧问题" to "旧回复",
                "问题二" to "回复二",
                "问题三" to "回复三",
                "问题四" to "回复四",
            ),
        )
        assertTrue(snippet != null && "问题四" in snippet && "旧问题" !in snippet)
        assertNull(InputPredictionGenerator.buildSnippet(emptyList()))
    }
}
