package com.fabledsword.minstrel.library.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.LibraryBig
import com.composables.icons.lucide.Lucide
import com.fabledsword.minstrel.library.widgets.AlbumCard
import com.fabledsword.minstrel.models.AlbumRef
import com.fabledsword.minstrel.shared.UiState
import com.fabledsword.minstrel.shared.widgets.EmptyState
import com.fabledsword.minstrel.shared.widgets.ErrorRetry

/**
 * Genres tab: the genre browse axis, as on web.
 *
 * Two states in one tab rather than a navigation destination: the index, and
 * the albums for a chosen genre. Back returns to the index. A route would have
 * meant carrying the genre in the path, and "Rock/Pop" is a real ID3 tag whose
 * slash a path segment cannot carry — the same reason the server takes it as a
 * query parameter.
 */
@Composable
fun GenresTab(
    onAlbumClick: (String) -> Unit,
    viewModel: BrowseViewModel = hiltViewModel(),
) {
    val selected by viewModel.selectedGenre.collectAsStateWithLifecycle()
    val genre = selected
    if (genre == null) {
        GenreIndex(viewModel = viewModel)
    } else {
        GenreAlbums(
            genre = genre,
            viewModel = viewModel,
            onAlbumClick = onAlbumClick,
        )
    }
}

@Composable
private fun GenreIndex(viewModel: BrowseViewModel) {
    val state by viewModel.genres.collectAsStateWithLifecycle()
    val filter by viewModel.genreFilter.collectAsStateWithLifecycle()
    val sort by viewModel.genreSort.collectAsStateWithLifecycle()

    when (val s = state) {
        UiState.Loading ->
            EmptyState(
                title = "Reading your genres…",
                body = "",
                icon = Lucide.LibraryBig,
            )
        UiState.Empty ->
            EmptyState(
                title = "No genres found",
                body =
                    "Genres come from the genre tag on your audio files. If your " +
                        "library is tagged but this is empty, try a rescan from the admin " +
                        "screen.",
                icon = Lucide.LibraryBig,
            )
        is UiState.Error ->
            ErrorRetry(
                message = s.message,
                onRetry = viewModel::loadGenres,
            )
        is UiState.Success -> {
            val visible = visibleGenres(s.data, filter, sort)
            Column(modifier = Modifier.fillMaxSize()) {
                GenreIndexControls(
                    total = s.data.size,
                    shown = visible.size,
                    filter = filter,
                    sort = sort,
                    onFilterChange = viewModel::setGenreFilter,
                    onSortChange = viewModel::setGenreSort,
                )
                if (visible.isEmpty()) {
                    EmptyState(
                        title = "No genres match \"${filter.trim()}\"",
                        body = "Try a shorter search.",
                        icon = Lucide.LibraryBig,
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(items = visible, key = { it.genre }) { row ->
                            GenreRow(
                                genre = row.genre,
                                trackCount = row.trackCount,
                                onClick = { viewModel.selectGenre(row.genre) },
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GenreIndexControls(
    total: Int,
    shown: Int,
    filter: String,
    sort: GenreSort,
    onFilterChange: (String) -> Unit,
    onSortChange: (GenreSort) -> Unit,
) {
    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        OutlinedTextField(
            value = filter,
            onValueChange = onFilterChange,
            label = { Text("Filter genres") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Count-first is the default because the head of that list is
            // genuinely where you are going; raw tags carry a long tail of
            // one-offs that A-Z would bury the real genres under. A-Z is here
            // for when you already know roughly what it is called.
            FilterChip(
                selected = sort == GenreSort.COUNT,
                onClick = { onSortChange(GenreSort.COUNT) },
                label = { Text("Most tracks") },
            )
            FilterChip(
                selected = sort == GenreSort.NAME,
                onClick = { onSortChange(GenreSort.NAME) },
                label = { Text("A–Z") },
            )
            Text(
                text =
                    if (filter.isBlank()) {
                        "$total genres"
                    } else {
                        "$shown of $total"
                    },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun GenreRow(
    genre: String,
    trackCount: Int,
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
            text = genre,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "$trackCount",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun GenreAlbums(
    genre: String,
    viewModel: BrowseViewModel,
    onAlbumClick: (String) -> Unit,
) {
    val albums by viewModel.genreAlbums.collectAsStateWithLifecycle()
    BrowseAlbumResults(
        heading = genre,
        subtitle = albumCountLabel(albums.total, albums.loading, albums.albums.size),
        state = albums,
        emptyTitle = "No albums for this genre",
        emptyBody = "The library may have been rescanned since this list was built.",
        onBack = { viewModel.selectGenre(null) },
        onRetry = viewModel::retryGenreAlbums,
        onLoadMore = viewModel::loadMoreGenreAlbums,
        onAlbumClick = onAlbumClick,
    )
}

/**
 * Shared results pane for both browse axes: a back affordance, a heading, the
 * album grid, and the load-more footer. Genres and Years differ only in their
 * heading and copy, so the layout lives once.
 */
@Composable
@Suppress("LongParameterList") // one presentational surface; all of it varies by axis
fun BrowseAlbumResults(
    heading: String,
    subtitle: String,
    state: AlbumBrowseState,
    emptyTitle: String,
    emptyBody: String,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onAlbumClick: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Lucide.ArrowLeft, contentDescription = "Back to the index")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = heading,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        when {
            state.failed && state.albums.isEmpty() ->
                ErrorRetry(
                    message = "Couldn't load albums.",
                    onRetry = onRetry,
                )
            state.loading && state.albums.isEmpty() ->
                EmptyState(
                    title = "Loading…",
                    body = "",
                )
            state.albums.isEmpty() -> EmptyState(title = emptyTitle, body = emptyBody)
            else ->
                BrowseAlbumGrid(
                    state = state,
                    onLoadMore = onLoadMore,
                    onAlbumClick = onAlbumClick,
                )
        }
    }
}

@Composable
private fun BrowseAlbumGrid(
    state: AlbumBrowseState,
    onLoadMore: () -> Unit,
    onAlbumClick: (String) -> Unit,
) {
    LazyVerticalGrid(
        // Same 176dp cell as the Albums tab, so a genre's grid and the full
        // album grid line up rather than each inventing a column count.
        columns = GridCells.Adaptive(minSize = 176.dp),
        contentPadding = PaddingValues(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(items = state.albums, key = { it.id }) { album: AlbumRef ->
            AlbumCard(album = album, onClick = { onAlbumClick(album.id) })
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (state.hasMore) {
                    // Explicit rather than infinite scroll, matching web: the
                    // remaining count is useful, and a browse axis is a place
                    // people skim rather than fall through.
                    TextButton(onClick = onLoadMore, enabled = !state.loading) {
                        Text(
                            if (state.loading) {
                                "Loading…"
                            } else {
                                "Load more (${state.remaining} left)"
                            },
                        )
                    }
                } else {
                    Text(
                        text = "That's everything",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * "12 albums" once the total is known, and nothing at all while the first page
 * is still in flight — a count that appears as 0 and then corrects itself reads
 * as a bug.
 */
internal fun albumCountLabel(
    total: Int,
    loading: Boolean,
    loaded: Int,
): String =
    when {
        loading && loaded == 0 -> ""
        total == 1 -> "1 album"
        else -> "$total albums"
    }
