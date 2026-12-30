package dev.jbrio.lightmaps.backend

import android.content.Context
import app.organicmaps.sdk.search.Popularity
import app.organicmaps.sdk.search.SearchResult
import app.organicmaps.sdk.util.Distance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SearchControllerTest {
    private class FakeHost(var state: MapsSnapshot) : SearchHost {
        override fun appContext(): Context? = null
        override fun snapshot(): MapsSnapshot = state
        override fun updateSnapshot(transform: (MapsSnapshot) -> MapsSnapshot) {
            state = transform(state)
        }
        override fun isLocationPermitted(): Boolean = false
        override fun savedPosition(): LatLon? = null
        override fun rememberPlace(place: LightPlace) = Unit
        override fun zoomTo(lat: Double, lon: Double, zoom: Int) = Unit
        override fun stopNavigation() = Unit
        override fun cancelPlanning() = Unit
        override fun clearPendingRoute() = Unit
        override fun requestRoute(destination: LightPlace, profile: RouteProfile, autoStart: Boolean) = Unit
    }

    private fun result(name: String, lat: Double, lon: Double): SearchResult = SearchResult(
        name,
        SearchResult.Description(
            "Cafe",
            "Town",
            Distance(100.0, "100 m", Distance.Units.Meters.ordinal.toByte()),
            "",
            0,
            0,
            0,
            false,
        ),
        lat,
        lon,
        intArrayOf(),
        intArrayOf(),
        Popularity(0),
    )

    @Test
    fun `successive result snapshots update the list until completion`() {
        val host = FakeHost(MapsSnapshot(backendReady = true, search = SearchState.Searching("cafe")))
        val controller = SearchController(host)
        val first = result("First", 1.0, 2.0)
        val second = result("Second", 3.0, 4.0)

        controller.listener.onResultsUpdate(arrayOf(first), 0L)
        val initial = assertIs<SearchState.Results>(host.state.search)
        assertEquals("cafe", initial.query)
        assertEquals(listOf("First"), initial.hits.map { it.place.title })
        assertFalse(initial.complete)

        controller.listener.onResultsUpdate(arrayOf(first, second), 0L)
        val updated = assertIs<SearchState.Results>(host.state.search)
        assertEquals("cafe", updated.query)
        assertEquals(listOf("First", "Second"), updated.hits.map { it.place.title })
        assertFalse(updated.complete)

        controller.listener.onResultsEnd(0L)
        assertTrue(assertIs<SearchState.Results>(host.state.search).complete)
    }

    @Test
    fun `stale updates and idle state are ignored`() {
        val host = FakeHost(MapsSnapshot(backendReady = true, search = SearchState.Idle))
        val controller = SearchController(host)
        controller.listener.onResultsUpdate(arrayOf(result("First", 1.0, 2.0)), 0L)
        assertEquals(SearchState.Idle, host.state.search)

        host.state = host.state.copy(search = SearchState.Searching("cafe"))
        controller.listener.onResultsUpdate(arrayOf(result("First", 1.0, 2.0)), 5L)
        assertEquals(SearchState.Searching("cafe"), host.state.search)
    }
}
