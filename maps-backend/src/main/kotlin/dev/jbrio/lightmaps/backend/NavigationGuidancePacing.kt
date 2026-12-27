package dev.jbrio.lightmaps.backend

/** Timing policy for the navigation guidance fallback poll. */
internal object NavigationGuidancePacing {
    const val POLL_INTERVAL_MS = 5_000L

    /** Location fixes already refresh guidance; poll only after fixes go stale. */
    fun shouldPoll(
        nowMs: Long,
        lastLocationFixAtMs: Long,
        intervalMs: Long = POLL_INTERVAL_MS,
    ): Boolean = nowMs - lastLocationFixAtMs >= intervalMs
}
