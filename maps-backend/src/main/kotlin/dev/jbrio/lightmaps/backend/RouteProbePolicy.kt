package dev.jbrio.lightmaps.backend

/**
 * Decides whether the hidden step probe is worth its second native route
 * build. When the user is moving or the initial build was already expensive,
 * getting live guidance on screen matters more than pre-collecting every turn.
 */
internal object RouteProbePolicy {
    const val SLOW_BUILD_MS = 1_500L
    const val MOVING_SPEED_MPS = 0.5f

    fun shouldSkipStepProbe(
        autoStart: Boolean,
        buildDurationMs: Long,
        moving: Boolean,
    ): Boolean = moving || (autoStart && buildDurationMs >= SLOW_BUILD_MS)
}
