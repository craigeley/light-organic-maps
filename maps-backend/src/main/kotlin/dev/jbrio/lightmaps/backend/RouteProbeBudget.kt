package dev.jbrio.lightmaps.backend

/** Upper bound for the hidden route-step simulation so planning stays responsive. */
internal object RouteProbeBudget {
    const val MAX_DURATION_MS = 1_200L

    fun exceeded(elapsedMs: Long): Boolean = elapsedMs >= MAX_DURATION_MS
}
