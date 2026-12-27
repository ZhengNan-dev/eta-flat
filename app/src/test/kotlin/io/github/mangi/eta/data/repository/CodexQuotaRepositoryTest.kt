package io.github.mangi.eta.data.repository

import org.junit.Assert.assertEquals
import org.junit.Test

class CodexQuotaRepositoryTest {
    @Test
    fun parseFiveHourAndWeeklyWindows() {
        val snapshot = CodexQuotaRepository.parse(
            """
            {"plan_type":"plus",
             "rate_limit":{"allowed":true,"limit_reached":false,
               "primary_window":{"used_percent":32,"limit_window_seconds":18000,"reset_at":1797700000},
               "secondary_window":{"used_percent":18,"limit_window_seconds":604800,"reset_at":1798200000}},
             "credits":{"has_credits":true,"unlimited":false,"balance":"12.50"},
             "rate_limit_reset_credits":{"available_count":2}}
            """.trimIndent(),
        )
        assertEquals("plus", snapshot.planType)
        assertEquals(2, snapshot.windows.size)
        assertEquals(18_000L, snapshot.windows[0].limitSeconds)
        assertEquals(68.0, snapshot.windows[0].remainingPercent, 0.001)
        assertEquals(604_800L, snapshot.windows[1].limitSeconds)
        assertEquals(82.0, snapshot.windows[1].remainingPercent, 0.001)
        assertEquals("12.50", snapshot.creditsBalance)
        assertEquals(2, snapshot.resetCreditsAvailable)
    }

    @Test
    fun parseWeeklyOnlyInPrimaryWindow() {
        val snapshot = CodexQuotaRepository.parse(
            """
            {"plan_type":"pro","rate_limit":{"allowed":true,
              "primary_window":{"used_percent":73,"limit_window_seconds":604800,"reset_at":1798200000},
              "secondary_window":null}}
            """.trimIndent(),
        )
        assertEquals(1, snapshot.windows.size)
        assertEquals(604_800L, snapshot.windows[0].limitSeconds)
        assertEquals(27.0, snapshot.windows[0].remainingPercent, 0.001)
    }
}
