package dev.jbrio.lightmaps.backend

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RouteProbePolicyTest {
    @Test
    fun `moving routes skip the probe even when the build was fast`() {
        assertTrue(
            RouteProbePolicy.shouldSkipStepProbe(
                autoStart = false,
                buildDurationMs = 100L,
                moving = true,
            ),
        )
    }

    @Test
    fun `slow auto-start routes skip the probe`() {
        assertTrue(
            RouteProbePolicy.shouldSkipStepProbe(
                autoStart = true,
                buildDurationMs = RouteProbePolicy.SLOW_BUILD_MS,
                moving = false,
            ),
        )
    }

    @Test
    fun `fast stationary auto-start routes keep the full step probe`() {
        assertFalse(
            RouteProbePolicy.shouldSkipStepProbe(
                autoStart = true,
                buildDurationMs = RouteProbePolicy.SLOW_BUILD_MS - 1,
                moving = false,
            ),
        )
    }

    @Test
    fun `slow manual planning keeps collecting all turns`() {
        assertFalse(
            RouteProbePolicy.shouldSkipStepProbe(
                autoStart = false,
                buildDurationMs = 5_000L,
                moving = false,
            ),
        )
    }
}
