package dev.jbrio.lightmaps.backend

/**
 * Retries a route build that briefly has no native position while a new GPS
 * fix is still moving through Organic Maps' renderer and location pipeline.
 */
internal object RoutePositionRetry {
    const val DELAY_MS = 250L
    const val MAX_RETRIES = 16

    fun shouldRetry(
        isNoPosition: Boolean,
        attempts: Int,
        hasLocation: Boolean,
    ): Boolean = isNoPosition && hasLocation && attempts < MAX_RETRIES
}
