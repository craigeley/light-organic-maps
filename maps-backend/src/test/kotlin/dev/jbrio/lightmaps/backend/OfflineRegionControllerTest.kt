package dev.jbrio.lightmaps.backend

import android.content.Context
import kotlin.test.Test
import kotlin.test.assertEquals

class OfflineRegionControllerTest {
    private class FakeHost : OfflineRegionHost {
        var state = MapsSnapshot()
        var navigationRefreshes = 0

        override fun appContext(): Context? = null
        override fun snapshot(): MapsSnapshot = state
        override fun updateSnapshot(transform: (MapsSnapshot) -> MapsSnapshot) {
            state = transform(state)
        }
        override fun refreshNavigationInfo() {
            navigationRefreshes++
        }
    }

    @Test
    fun `delete removes an installed region and refreshes navigation`() {
        val deleted = mutableListOf<String>()
        val host = FakeHost()
        val controller = OfflineRegionController(host, deleteMap = { deleted += it })
        controller.deleteRegion("california")
        assertEquals(listOf("california"), deleted)
        assertEquals(1, host.navigationRefreshes)
    }

    @Test
    fun `delete ignores blank ids and bundled world maps`() {
        val deleted = mutableListOf<String>()
        val host = FakeHost()
        val controller = OfflineRegionController(host, deleteMap = { deleted += it })
        controller.deleteRegion("")
        controller.deleteRegion("World")
        assertEquals(emptyList(), deleted)
        assertEquals(0, host.navigationRefreshes)
    }
}
