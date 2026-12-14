package com.fabledsword.minstrel.library.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Lucide
import com.fabledsword.minstrel.shared.UiState
import com.fabledsword.minstrel.shared.widgets.EmptyState
import com.fabledsword.minstrel.shared.widgets.ErrorRetry

/**
 * Years tab. Same two-state shape as [GenresTab]: the decade-grouped
 * index, then the albums for a chosen year.
 *
 * Albums with no release date are absent from this axis entirely — the server
 * leaves them out rather than inventing a year-0 bucket, and the empty state
 * says so, because "my albums aren't here" otherwise looks like a bug.
 */
@Composable
fun YearsTab(
    onAlbumClick: (String) -> Unit,
    viewModel: BrowseViewModel = hiltViewModel(),
) {
    val selected by viewModel.selectedYear.collectAsStateWithLifecycle()
    val year = selected
    if (year == null) {
        YearIndex(viewModel = viewModel)
    } else {
        YearAlbums(year = year, viewModel = viewModel, onAlbumClick = onAlbumClick)
    }
}

@Composable
private fun YearIndex(viewModel: BrowseViewModel) {
    val state by viewModel.years.collectAsStateWithLifecycle()

    when (val s = state) {
        UiState.Loading ->
            EmptyState(
                title = "Reading release years…",
                body = "",
                icon = Lucide.Clock,
            )
        UiState.Empty ->
            EmptyState(
                title = "No release years found",
                body =
                    "Years come from the release date on your albums. Albums " +
                        "without one don't appear on this axis at all.",
                icon = Lucide.Clock,
            )
        is UiState.Error ->
            ErrorRetry(
                message = s.message,
                onRetry = viewModel::loadYears,
            )
        is UiState.Success -> {
            val decades = groupByDecade(s.data)
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                decades.forEach { group ->
                    item(key = "decade-${group.decade}") {
                        DecadeHeader(decade = group.decade, albumCount = group.albumCount)
                    }
                    items(
                        count = group.years.size,
                        key = { i -> "year-${group.years[i].year}" },
                    ) { i ->
                        val row = group.years[i]
                        YearRow(
                            year = row.year,
                            albumCount = row.albumCount,
                            onClick = { viewModel.selectYear(row.year) },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun DecadeHeader(
    decade: Int,
    albumCount: Int,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "${decade}s",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = albumCountLabel(albumCount, loading = false, loaded = albumCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun YearRow(
    year: Int,
    albumCount: Int,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "$year",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "$albumCount",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun YearAlbums(
    year: Int,
    viewModel: BrowseViewModel,
    onAlbumClick: (String) -> Unit,
) {
    val albums by viewModel.yearAlbums.collectAsStateWithLifecycle()
    BrowseAlbumResults(
        heading = "$year",
        subtitle = albumCountLabel(albums.total, albums.loading, albums.albums.size),
        state = albums,
        emptyTitle = "No albums for $year",
        emptyBody = "The library may have been rescanned since this list was built.",
        onBack = { viewModel.selectYear(null) },
        onRetry = viewModel::retryYearAlbums,
        onLoadMore = viewModel::loadMoreYearAlbums,
        onAlbumClick = onAlbumClick,
    )
}
