package dev.jbrio.lightmaps.backend

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.search.MapSearchListener
import app.organicmaps.sdk.search.SearchEngine
import java.util.Locale

/** Backend services the offline-region controller needs. */
internal interface OfflineRegionHost {
    fun appContext(): Context?
    fun snapshot(): MapsSnapshot
    fun updateSnapshot(transform: (MapsSnapshot) -> MapsSnapshot)
    fun refreshNavigationInfo()
}

internal enum class DownloadAction { Download, Retry, Update }

internal fun downloadActionFor(status: Int): DownloadAction = when (status) {
    CountryItem.STATUS_FAILED -> DownloadAction.Retry
    CountryItem.STATUS_UPDATABLE -> DownloadAction.Update
    else -> DownloadAction.Download
}

/**
 * Route downloads intentionally skip terrain, which makes the engine report an
 * up-to-date map as updatable until terrain arrives. Suppress that notice when
 * the map itself is already the latest version.
 */
internal fun displayMapStatus(
    id: String,
    status: Int,
    isLeaf: (String) -> Boolean,
    hasLatestMap: (String) -> Boolean,
): Int = if (status == CountryItem.STATUS_UPDATABLE && isLeaf(id) && hasLatestMap(id)) {
    CountryItem.STATUS_DONE
} else {
    status
}

/**
 * Expands downloaded group nodes into the actual downloaded leaf maps. The
 * native my-maps list only returns top-level groups, so a downloaded state
 * such as West Virginia would otherwise be hidden inside United States of
 * America.
 */
internal fun collectDownloadedLeaves(
    parentId: String?,
    children: (String?) -> List<CountryItem>,
    isLeaf: (String) -> Boolean,
): List<CountryItem> {
    val result = mutableListOf<CountryItem>()
    val seen = mutableSetOf<String>()
    fun visit(parent: String?) {
        for (item in children(parent)) {
            if (item.id.isBlank() || !seen.add(item.id)) continue
            if (isLeaf(item.id)) {
                result += item
            } else {
                val before = result.size
                visit(item.id)
                if (result.size == before) result += item
            }
        }
    }
    visit(parentId)
    return result
}

/**
 * Owns downloaded-region listings, offline region search and map-download
 * progress. Download callbacks arrive on the main thread like the rest of the
 * backend.
 */
internal class OfflineRegionController(
    private val host: OfflineRegionHost,
    private val deleteMap: (String) -> Unit = {
        MapManager.cancel(it)
        MapManager.nativeDelete(it)
    },
) {
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var regionTimestamp = 0L
    private var storageSlot = -1
    private var timeout: Runnable? = null

    val mapSearchListener = MapSearchListener { results, timestamp, isLast ->
        if (timestamp == regionTimestamp) {
            if (isLast) cancelSearchTimeout()
            val options = results.map { result ->
                val item = CountryItem.fill(result.countryId())
                optionFor(result.countryId(), result.matchedString(), item)
            }
            host.updateSnapshot { snapshot ->
                snapshot.copy(
                    offline = snapshot.offline.copy(
                        matches = options,
                        searching = !isLast,
                        searched = isLast,
                    ),
                )
            }
        }
    }

    private val storageCallback = object : MapManager.StorageCallback {
        override fun onStatusChanged(data: MutableList<MapManager.StorageCallbackData>) {
            refreshAll()
            host.refreshNavigationInfo()
        }

        override fun onProgress(countryId: String, progress: MapManager.Progress) {
            host.updateSnapshot { snapshot ->
                val downloadedBytes = progress.downloadedBytes
                val totalBytes = progress.totalBytes
                val percent = if (totalBytes > 0) {
                    (downloadedBytes * 95.0 / totalBytes).toFloat().coerceIn(0f, 95f)
                } else {
                    null
                }
                val matches = snapshot.offline.matches.map { option ->
                    if (option.id == countryId) {
                        option.copy(
                            downloadedBytes = downloadedBytes,
                            totalBytes = totalBytes,
                            progress = percent ?: option.progress,
                            status = if (option.status == CountryItem.STATUS_ENQUEUED ||
                                option.status == CountryItem.STATUS_DOWNLOADABLE ||
                                option.status == CountryItem.STATUS_UNKNOWN
                            ) {
                                CountryItem.STATUS_PROGRESS
                            } else {
                                option.status
                            },
                        )
                    } else option
                }
                val regions = snapshot.offline.downloaded.map { region ->
                    if (region.id == countryId && region.status == CountryItem.STATUS_PROGRESS && percent != null) {
                        region.copy(progress = percent)
                    } else region
                }
                snapshot.copy(offline = snapshot.offline.copy(matches = matches, downloaded = regions))
            }
        }
    }

    fun subscribeToStorage() {
        if (storageSlot < 0) storageSlot = MapManager.nativeSubscribe(storageCallback)
    }

    fun refreshAll() {
        refreshDownloadedRegions()
        refreshRegionMatches()
    }

    fun searchRegions(query: String) {
        val text = query.trim()
        if (text.isEmpty()) {
            clearRegionSearch()
            return
        }
        val appContext = host.appContext() ?: return
        if (!host.snapshot().backendReady) {
            host.updateSnapshot { it.copy(notice = "Maps are still loading") }
            return
        }
        cancelSearchTimeout()
        regionTimestamp = nextTimestamp(regionTimestamp)
        val requestId = regionTimestamp
        host.updateSnapshot {
            it.copy(
                offline = it.offline.copy(query = text, matches = emptyList(), searching = true, searched = false),
            )
        }
        SearchEngine.searchMaps(appContext, text, regionTimestamp)
        val runnable = object : Runnable {
            override fun run() {
                if (timeout !== this) return
                timeout = null
                if (requestId == regionTimestamp && host.snapshot().offline.searching) {
                    Log.w(TAG, "Region search timed out")
                    host.updateSnapshot { snapshot ->
                        val offline = snapshot.offline
                        if (!offline.searching) snapshot else snapshot.copy(
                            offline = offline.copy(searching = false, searched = true),
                        )
                    }
                }
            }
        }
        timeout = runnable
        handler.postDelayed(runnable, REGION_SEARCH_TIMEOUT_MS)
    }

    fun clearRegionSearch() {
        cancelSearchTimeout()
        regionTimestamp = 0L
        host.updateSnapshot {
            it.copy(offline = it.offline.copy(query = "", matches = emptyList(), searching = false, searched = false))
        }
    }

    private fun cancelSearchTimeout() {
        timeout?.let { handler.removeCallbacks(it) }
        timeout = null
    }

    fun downloadRegion(regionId: String) {
        if (regionId.isBlank()) return
        val appContext = host.appContext() ?: return
        val status = host.snapshot().offline.matches.firstOrNull { it.id == regionId }?.status
            ?: runCatching { CountryItem.fill(regionId).status }.getOrDefault(CountryItem.STATUS_UNKNOWN)
        runCatching {
            when (downloadActionFor(status)) {
                DownloadAction.Download -> MapsDownloadService.startDownload(appContext, regionId)
                DownloadAction.Retry -> MapsDownloadService.startRetry(appContext, regionId)
                DownloadAction.Update -> MapsDownloadService.startUpdate(appContext, regionId)
            }
        }.onFailure {
            Log.w(TAG, "Could not start map download: ${it.message}")
            host.updateSnapshot { it.copy(notice = "Could not start map download") }
            return
        }
        host.updateSnapshot { snapshot ->
            val matches = snapshot.offline.matches.map {
                val startable = it.status == CountryItem.STATUS_DOWNLOADABLE ||
                    it.status == CountryItem.STATUS_FAILED ||
                    it.status == CountryItem.STATUS_UPDATABLE
                if (it.id == regionId && startable) {
                    it.copy(status = CountryItem.STATUS_ENQUEUED)
                } else it
            }
            snapshot.copy(offline = snapshot.offline.copy(matches = matches))
        }
        handler.postDelayed({ refreshAll() }, TASK_RECONCILE_MS)
    }

    fun downloadMissingMaps() {
        val route = host.snapshot().route as? RouteState.Planning ?: return
        if (route.missingMaps.isEmpty()) return
        val appContext = host.appContext() ?: return
        // This replaces any active region search with the route's needed maps;
        // stale region-search replies must not overwrite this list.
        cancelSearchTimeout()
        regionTimestamp = 0L
        val options = route.missingMaps.map { id ->
            val item = runCatching { CountryItem.fill(id) }.getOrNull()
            RegionOption(
                id = id,
                name = item?.name?.takeIf { it.isNotBlank() } ?: regionName(id),
                status = CountryItem.STATUS_ENQUEUED,
                sizeBytes = item?.size ?: 0L,
            )
        }
        host.updateSnapshot {
            it.copy(
                offline = it.offline.copy(
                    query = "Needed for this route",
                    matches = options,
                    searching = false,
                    searched = true,
                ),
            )
        }
        runCatching {
            MapsDownloadService.startDownload(appContext, route.missingMaps.toTypedArray(), false)
        }.onFailure {
            Log.w(TAG, "Could not download missing maps: ${it.message}")
            host.updateSnapshot { it.copy(notice = "Could not start map download") }
            refreshRegionMatches()
        }
    }

    fun cancelRegionDownload(regionId: String) {
        runCatching { MapManager.cancel(regionId) }
        refreshAll()
    }

    fun deleteRegion(regionId: String) {
        if (regionId.isBlank() || regionId.startsWith("World")) return
        runCatching { deleteMap(regionId) }
            .onFailure {
                Log.w(TAG, "Could not remove downloaded map: ${it.message}")
                return
            }
        refreshAll()
        host.refreshNavigationInfo()
    }

    private fun refreshDownloadedRegions() {
        if (!host.snapshot().backendReady) return
        val items = runCatching {
            collectDownloadedLeaves(
                parentId = null,
                children = { parent ->
                    val children = mutableListOf<CountryItem>()
                    MapManager.nativeListItems(parent, 0.0, 0.0, false, true, children)
                    children
                },
                isLeaf = { id -> MapManager.isLeaf(id) },
            )
        }.onFailure { Log.w(TAG, "Could not read downloaded maps: ${it.message}") }.getOrNull() ?: return
        val regions = items
            .filter { it.id.isNotBlank() && it.status != CountryItem.STATUS_UNKNOWN }
            .map { item ->
                val status = displayStatus(item.id, item.status)
                OfflineRegion(
                    id = item.id,
                    name = item.name.ifBlank { item.id },
                    sizeBytes = if (item.size > 0) item.size else item.downloadSize,
                    status = status,
                    progress = if (status == CountryItem.STATUS_PROGRESS) item.progress else if (status == CountryItem.STATUS_DONE || status == CountryItem.STATUS_UPDATABLE) 100f else 0f,
                    errorCode = item.errorCode,
                    parentName = item.directParentName.ifBlank { item.topmostParentName },
                )
            }
            .sortedBy { it.name.lowercase(Locale.getDefault()) }
        host.updateSnapshot { snapshot ->
            if (snapshot.offline.downloaded == regions) snapshot else snapshot.copy(offline = snapshot.offline.copy(downloaded = regions))
        }
    }

    private fun refreshRegionMatches() {
        val ids = host.snapshot().offline.matches.map { it.id }
        if (ids.isEmpty()) return
        val updated = host.snapshot().offline.matches.map { option ->
            val item = runCatching { CountryItem.fill(option.id) }.getOrNull() ?: return@map option
            optionFor(option.id, option.name, item)
        }
        host.updateSnapshot { it.copy(offline = it.offline.copy(matches = updated)) }
    }

    private fun optionFor(id: String, matchedName: String, item: CountryItem): RegionOption {
        val status = displayStatus(id, item.status)
        val current = host.snapshot().offline.matches.firstOrNull { it.id == id }
        val total = maxOf(item.downloadSize, current?.totalBytes ?: 0L)
        val downloaded = if (current != null && current.status == status) {
            maxOf(item.downloadedBytes, current.downloadedBytes)
        } else item.downloadedBytes
        return RegionOption(
            id = id,
            name = item.name.ifBlank { matchedName.ifBlank { id } },
            status = status,
            progress = when (status) {
                CountryItem.STATUS_DONE, CountryItem.STATUS_UPDATABLE -> 100f
                CountryItem.STATUS_PROGRESS -> if (total > 0) (downloaded * 95.0 / total).toFloat().coerceIn(0f, 95f) else item.progress
                else -> 0f
            },
            sizeBytes = maxOf(item.size, item.downloadSize),
            downloadedBytes = downloaded,
            totalBytes = total,
            errorCode = item.errorCode,
        )
    }

    private fun displayStatus(id: String, status: Int): Int = displayMapStatus(
        id = id,
        status = status,
        isLeaf = { runCatching { MapManager.isLeaf(it) }.getOrDefault(false) },
        hasLatestMap = { runCatching { MapManager.nativeHasLatestVersion(it) }.getOrDefault(false) },
    )

    private fun regionName(id: String): String = runCatching {
        CountryItem.fill(id).name.takeIf { it.isNotBlank() } ?: id
    }.getOrDefault(id)

    private fun nextTimestamp(previous: Long): Long {
        val candidate = System.nanoTime()
        return if (candidate > previous) candidate else previous + 1
    }

    private companion object {
        const val TAG = "LightMaps"
        const val REGION_SEARCH_TIMEOUT_MS = 7_000L
        const val TASK_RECONCILE_MS = 1_000L
    }
}
