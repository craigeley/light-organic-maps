package dev.jbrio.lightmaps.backend

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RoutePositionRetryTest {
    @Test
    fun `retries transient no position while a location is known`() {
        assertTrue(
            RoutePositionRetry.shouldRetry(
                isNoPosition = true,
                attempts = 0,
                hasLocation = true,
            ),
        )
    }

    @Test
    fun `does not retry other failures or without a location`() {
        assertFalse(
            RoutePositionRetry.shouldRetry(
                isNoPosition = false,
                attempts = 0,
                hasLocation = true,
            ),
        )
        assertFalse(
            RoutePositionRetry.shouldRetry(
                isNoPosition = true,
                attempts = 0,
                hasLocation = false,
            ),
        )
    }

    @Test
    fun `stops retrying at the attempt limit`() {
        assertTrue(
            RoutePositionRetry.shouldRetry(
                isNoPosition = true,
                attempts = RoutePositionRetry.MAX_RETRIES - 1,
                hasLocation = true,
            ),
        )
        assertFalse(
            RoutePositionRetry.shouldRetry(
                isNoPosition = true,
                attempts = RoutePositionRetry.MAX_RETRIES,
                hasLocation = true,
            ),
        )
    }
}
