package dev.jbrio.lightmaps.backend

import android.content.Context
import app.organicmaps.sdk.downloader.CountryItem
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

    @Test
    fun `downloaded regions flatten nested groups into leaf areas`() {
        val usa = CountryItem("United States of America").apply {
            name = "United States of America"
            totalChildCount = 53
        }
        val virginia = CountryItem("Virginia").apply {
            name = "Virginia"
            totalChildCount = 5
        }
        val westVirginia = CountryItem("US_West Virginia").apply {
            name = "West Virginia"
            directParentName = "United States of America"
        }
        val richmond = CountryItem("Virginia_Richmond").apply {
            name = "Richmond"
            directParentName = "Virginia"
        }
        val children = mapOf<String?, List<CountryItem>>(
            null to listOf(usa),
            "United States of America" to listOf(westVirginia, virginia),
            "Virginia" to listOf(richmond),
        )
        val leaves = collectDownloadedLeaves(
            parentId = null,
            children = { children[it].orEmpty() },
            isLeaf = { it != usa.id && it != virginia.id },
        )
        assertEquals(listOf("US_West Virginia", "Virginia_Richmond"), leaves.map { it.id })
    }

    @Test
    fun `failed and updatable regions use retry and update actions`() {
        assertEquals(DownloadAction.Retry, downloadActionFor(CountryItem.STATUS_FAILED))
        assertEquals(DownloadAction.Update, downloadActionFor(CountryItem.STATUS_UPDATABLE))
        assertEquals(DownloadAction.Download, downloadActionFor(CountryItem.STATUS_DOWNLOADABLE))
        assertEquals(DownloadAction.Download, downloadActionFor(CountryItem.STATUS_DONE))
    }

    @Test
    fun `route map missing only terrain is shown as downloaded`() {
        assertEquals(
            CountryItem.STATUS_DONE,
            displayMapStatus(
                id = "US_West Virginia",
                status = CountryItem.STATUS_UPDATABLE,
                isLeaf = { true },
                hasLatestMap = { true },
            ),
        )
        assertEquals(
            CountryItem.STATUS_UPDATABLE,
            displayMapStatus(
                id = "US_West Virginia",
                status = CountryItem.STATUS_UPDATABLE,
                isLeaf = { true },
                hasLatestMap = { false },
            ),
        )
        assertEquals(
            CountryItem.STATUS_UPDATABLE,
            displayMapStatus(
                id = "United States of America",
                status = CountryItem.STATUS_UPDATABLE,
                isLeaf = { false },
                hasLatestMap = { true },
            ),
        )
        assertEquals(
            CountryItem.STATUS_DONE,
            displayMapStatus(
                id = "US_West Virginia",
                status = CountryItem.STATUS_DONE,
                isLeaf = { true },
                hasLatestMap = { false },
            ),
        )
    }
}
