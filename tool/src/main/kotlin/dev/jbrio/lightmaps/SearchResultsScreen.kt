package dev.jbrio.lightmaps

import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.verticalGridUnitsAsDp
import dev.jbrio.lightmaps.backend.OrganicMapsBackend
import dev.jbrio.lightmaps.backend.SearchState
import dev.jbrio.lightmaps.backend.formatDistanceMeters

class SearchResultsScreen(sealedActivity: SealedLightActivity) : SimpleLightScreen<Unit>(sealedActivity) {
    override fun goBack(result: Unit?) {
        OrganicMapsBackend.clearSearch()
        super.goBack(result)
    }

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val search by OrganicMapsBackend.searchState.collectAsState()
        val places by OrganicMapsBackend.places.collectAsState()
        val settings by OrganicMapsBackend.settings.collectAsState()
        val currentSearch = search
        val hits = (currentSearch as? SearchState.Results)?.hits.orEmpty()
        val emptyComplete = currentSearch is SearchState.Results && currentSearch.hits.isEmpty() && currentSearch.complete

        LightTheme(colors = themeColors) {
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
                    centerTitle = "Search Results",
                )
                if (hits.isNotEmpty()) {
                    val imperial = settings.distanceUnit.imperial
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 1f.gridUnitsAsDp()),
                    ) {
                        item { Spacer(Modifier.height(0.2f.verticalGridUnitsAsDp())) }
                        itemsIndexed(
                            items = hits,
                            key = { index, hit -> "${hit.place.id}:$index" },
                        ) { _, hit ->
                            val favorite = places.favorites.any { it.samePlaceAs(hit.place) }
                            DirectionsListRow(
                                title = hit.place.title,
                                details = hit.place.detailLines,
                                trailing = hit.place.distanceMeters?.let { formatDistanceMeters(it, imperial) }.orEmpty(),
                                trailingIcon = if (favorite) LightIcons.STAR else LightIcons.STAR_OUTLINE,
                                trailingDescription = if (favorite) "Remove favorite" else "Add favorite",
                                onTrailingClick = { OrganicMapsBackend.toggleFavorite(hit.place) },
                                onClick = {
                                    OrganicMapsBackend.selectSearchHit(hit)
                                    goBack()
                                },
                            )
                        }
                        item { Spacer(Modifier.height(0.8f.verticalGridUnitsAsDp())) }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 2f.gridUnitsAsDp()),
                        contentAlignment = Alignment.Center,
                    ) {
                        when (currentSearch) {
                            SearchState.Idle -> LightText(
                                text = "Search for a destination",
                                variant = LightTextVariant.Paragraph,
                                lighten = true,
                                align = TextAlign.Center,
                            )
                            is SearchState.Searching -> LightText(
                                text = "loading...",
                                variant = LightTextVariant.Heading,
                                align = TextAlign.Center,
                            )
                            is SearchState.Results -> LightText(
                                text = if (currentSearch.complete) "No locations found" else "loading...",
                                variant = if (currentSearch.complete) LightTextVariant.Paragraph else LightTextVariant.Heading,
                                align = TextAlign.Center,
                            )
                        }
                    }
                    if (emptyComplete) {
                        LightBottomBar(
                            items = listOf(
                                LightBarButton.Text(
                                    text = "Offline maps",
                                    onClick = { navigateTo(::OfflineMapsScreen) },
                                ),
                            ),
                        )
                    }
                }
            }
        }
    }
}
