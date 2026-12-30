package dev.jbrio.lightmaps

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.textentry.LightTextEditResult
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import com.thelightphone.sdk.ui.verticalGridUnitsAsDp
import dev.jbrio.lightmaps.backend.OfflineRegion
import dev.jbrio.lightmaps.backend.OfflineState
import dev.jbrio.lightmaps.backend.OrganicMapsBackend
import dev.jbrio.lightmaps.backend.RegionOption
import dev.jbrio.lightmaps.backend.formatBytes

class OfflineMapsScreen(sealedActivity: SealedLightActivity) : SimpleLightScreen<Unit>(sealedActivity) {
    private var pendingRemoval by mutableStateOf<OfflineRegion?>(null)

    private fun findRegion(initial: String) {
        editText(
            title = "FIND A REGION",
            text = initial,
            singleLine = true,
            autoCapitalize = true,
            submitLabel = "FIND",
            submitIcon = LightIcons.SEARCH,
            showBackButton = true,
        ) { result ->
            if (result is LightTextEditResult.Submitted && result.text.isNotBlank()) {
                OrganicMapsBackend.searchRegions(result.text)
            }
        }
    }

    override fun goBack(result: Unit?) {
        if (pendingRemoval != null) {
            pendingRemoval = null
            return
        }
        if (isSearching(OrganicMapsBackend.offlineState.value)) {
            OrganicMapsBackend.clearRegionSearch()
            return
        }
        super.goBack(result)
    }

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val offline by OrganicMapsBackend.offlineState.collectAsState()
        val projection by OrganicMapsBackend.projection.collectAsState()
        val inSearch = isSearching(offline)
        val removing = pendingRemoval

        LaunchedEffect(Unit) {
            OrganicMapsBackend.refreshOffline()
        }

        LaunchedEffect(removing?.id, offline.downloaded) {
            if (removing != null && offline.downloaded.none { it.id == removing.id }) {
                pendingRemoval = null
            }
        }

        LightTheme(colors = themeColors) {
            if (removing != null) {
                RemoveRegionConfirmation(
                    region = removing,
                    onCancel = { pendingRemoval = null },
                    onRemove = {
                        pendingRemoval = null
                        OrganicMapsBackend.deleteRegion(removing.id)
                    },
                )
                return@LightTheme
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background),
            ) {
                DirectionsTopBar(
                    leftButton = LightBarButton.LightIcon(
                        icon = LightIcons.BACK,
                        onClick = { goBack() },
                        contentDescription = "Back",
                    ),
                    rightButton = LightBarButton.Text(
                        text = "Find",
                        onClick = { findRegion(if (inSearch) offline.query else "") },
                        enabled = projection.backendReady,
                    ),
                    centerTitle = if (inSearch) "Regions" else "Offline maps",
                )
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 1f.gridUnitsAsDp()),
                ) {
                    item(key = "top-space") {
                        Spacer(Modifier.height(0.25f.verticalGridUnitsAsDp()))
                    }
                    if (inSearch) {
                        RegionResults(offline)
                    } else {
                        DownloadedRegions(offline, onRemove = { pendingRemoval = it })
                    }
                    item(key = "bottom-space") {
                        Spacer(Modifier.height(0.8f.verticalGridUnitsAsDp()))
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoveRegionConfirmation(
    region: OfflineRegion,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LightThemeTokens.colors.background),
    ) {
        DirectionsTopBar(
            leftButton = LightBarButton.LightIcon(
                icon = LightIcons.BACK,
                onClick = onCancel,
                contentDescription = "Back",
            ),
            centerTitle = "Remove map",
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 2f.gridUnitsAsDp()),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                LightText(
                    text = "Remove ${region.name}?",
                    variant = LightTextVariant.Heading,
                    align = androidx.compose.ui.text.style.TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                LightText(
                    text = "Offline maps for this area will be removed from your phone.",
                    variant = LightTextVariant.Paragraph,
                    lighten = true,
                    align = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(top = 0.35f.verticalGridUnitsAsDp()),
                )
            }
        }
        LightBottomBar(
            items = listOf(
                LightBarButton.Text(text = "CANCEL", onClick = onCancel),
                LightBarButton.Text(text = "REMOVE", onClick = onRemove),
            ),
        )
    }
}

private fun isSearching(offline: OfflineState): Boolean =
    offline.query.isNotBlank() || offline.searching || offline.searched || offline.matches.isNotEmpty()

private fun LazyListScope.DownloadedRegions(offline: OfflineState, onRemove: (OfflineRegion) -> Unit) {
    if (offline.downloaded.isEmpty()) {
        item(key = "downloaded-empty") {
            LightText(
                text = "No regions downloaded",
                variant = LightTextVariant.Paragraph,
                lighten = true,
            )
        }
        return
    }
    items(offline.downloaded, key = { region -> region.id }) { region ->
        DownloadedRegionRow(region, onRemove = { onRemove(region) })
    }
}

@Composable
private fun DownloadedRegionRow(region: OfflineRegion, onRemove: () -> Unit) {
    val active = region.status == 1 || region.status == 2 || region.status == 3
    val status = when (region.status) {
        1 -> "Downloading ${region.progress.toInt().coerceIn(0, 100)}%"
        2 -> "Preparing…"
        3 -> "Waiting…"
        4 -> regionErrorText(region.errorCode)
        5 -> "Update available"
        6 -> "Offline"
        8 -> "Partly downloaded"
        else -> "Installed"
    }
    val details = buildList {
        region.parentName.takeIf { it.isNotBlank() }?.let(::add)
        add(status)
        formatBytes(region.sizeBytes).takeIf { it.isNotBlank() }?.let(::add)
    }
    val installed = (region.status == 5 || region.status == 6) && !region.id.startsWith("World")
    val action = when {
        active -> "Stop"
        region.status == 4 -> "Retry"
        region.status == 5 -> "Update"
        else -> ""
    }
    DirectionsListRow(
        title = region.name,
        details = details,
        trailing = action,
        trailingIcon = if (installed) LightIcons.DELETE else null,
        trailingDescription = if (installed) "Remove ${region.name}" else "",
        onTrailingClick = if (installed) onRemove else null,
        onClick = when {
            active -> { { OrganicMapsBackend.cancelRegionDownload(region.id) } }
            region.status == 4 || region.status == 5 -> { { OrganicMapsBackend.downloadRegion(region.id) } }
            installed -> onRemove
            else -> null
        },
    )
}

private fun regionErrorText(errorCode: Int): String = when (errorCode) {
    2 -> "Not enough storage"
    3 -> "No internet connection"
    else -> "Download failed"
}

private fun LazyListScope.RegionResults(offline: OfflineState) {
    if (offline.query.isNotBlank()) {
        item(key = "region-query") {
            LightText(
                text = "“${offline.query}”",
                variant = LightTextVariant.Heading,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (offline.searching) {
        item(key = "region-loading") {
            LightText(
                text = "loading...",
                variant = if (offline.matches.isEmpty()) LightTextVariant.Heading else LightTextVariant.Detail,
                lighten = offline.matches.isNotEmpty(),
                modifier = Modifier.padding(top = 0.25f.verticalGridUnitsAsDp()),
            )
        }
    }
    if (offline.matches.isEmpty()) {
        if (offline.searched && !offline.searching) {
            item(key = "region-empty") {
                LightText(
                    text = "No regions found",
                    variant = LightTextVariant.Paragraph,
                    lighten = true,
                    modifier = Modifier.padding(top = 0.3f.verticalGridUnitsAsDp()),
                )
            }
        }
        return
    }
    item(key = "region-results-space") {
        Spacer(Modifier.height(0.35f.verticalGridUnitsAsDp()))
    }
    itemsIndexed(
        items = offline.matches,
        key = { index, region -> "${region.id}:$index" },
    ) { _, region ->
        RegionResultRow(region)
    }
}

@Composable
private fun RegionResultRow(region: RegionOption) {
    val colors = LightThemeTokens.colors
    val active = region.status == 1 || region.status == 2 || region.status == 3
    val done = region.status == 6
    val updatable = region.status == 5
    val status = when (region.status) {
        1 -> "Downloading ${region.progress.toInt().coerceIn(0, 100)}%"
        2 -> "Preparing…"
        3 -> "Waiting…"
        4 -> regionErrorText(region.errorCode)
        5 -> "Update available"
        6 -> "Downloaded"
        8 -> "Partly downloaded"
        else -> "Available"
    }
    val details = buildList {
        add(status)
        if (!done) formatBytes(region.sizeBytes).takeIf { it.isNotBlank() }?.let(::add)
    }
    val action = when {
        active -> "Stop"
        region.status == 4 -> "Retry"
        updatable -> "Update"
        !done -> "Download"
        else -> ""
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .lightClickable(enabled = !done) {
                when {
                    active -> OrganicMapsBackend.cancelRegionDownload(region.id)
                    done -> Unit
                    else -> OrganicMapsBackend.downloadRegion(region.id)
                }
            },
    ) {
        DirectionsListRow(
            title = region.name,
            details = details,
            trailing = action,
        )
        if (region.status == 1) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(colors.content.copy(alpha = 0.2f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth((region.progress / 100f).coerceIn(0f, 1f))
                        .height(2.dp)
                        .background(colors.content),
                )
            }
            Spacer(Modifier.height(0.25f.verticalGridUnitsAsDp()))
        }
    }
}
