package dev.jbrio.lightmaps.backend

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NavigationGuidancePacingTest {
    @Test
    fun `fresh location fixes suppress fallback refresh`() {
        assertFalse(
            NavigationGuidancePacing.shouldPoll(
                nowMs = 14_999L,
                lastLocationFixAtMs = 10_000L,
            ),
        )
    }

    @Test
    fun `stalled location fixes allow fallback refresh at interval`() {
        assertTrue(
            NavigationGuidancePacing.shouldPoll(
                nowMs = 15_000L,
                lastLocationFixAtMs = 10_000L,
            ),
        )
    }
}
