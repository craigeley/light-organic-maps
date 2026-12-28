package dev.jbrio.lightmaps.backend

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RouteProbeBudgetTest {
    @Test
    fun `probe budget stops at the configured limit`() {
        assertFalse(RouteProbeBudget.exceeded(RouteProbeBudget.MAX_DURATION_MS - 1))
        assertTrue(RouteProbeBudget.exceeded(RouteProbeBudget.MAX_DURATION_MS))
        assertTrue(RouteProbeBudget.exceeded(RouteProbeBudget.MAX_DURATION_MS + 500))
    }
}
