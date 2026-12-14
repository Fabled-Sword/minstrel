package com.fabledsword.minstrel.library.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fabledsword.minstrel.api.ErrorCopy
import com.fabledsword.minstrel.library.data.AlbumPage
import com.fabledsword.minstrel.library.data.GenreCount
import com.fabledsword.minstrel.library.data.LibraryRepository
import com.fabledsword.minstrel.library.data.YearCount
import com.fabledsword.minstrel.models.AlbumRef
import com.fabledsword.minstrel.shared.UiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** How the genre index is ordered. */
enum class GenreSort {
    /** Server order: track count descending, name breaking ties. */
    COUNT,

    /** Alphabetical, case-insensitive. */
    NAME,
}

/**
 * Albums for whichever genre or year is currently drilled into.
 *
 * [total] is the server's count for the whole filter, not the loaded slice,
 * so the UI can say how many are left instead of only offering "more".
 */
data class AlbumBrowseState(
    val albums: List<AlbumRef> = emptyList(),
    val total: Int = 0,
    val loading: Boolean = false,
    val failed: Boolean = false,
) {
    val hasMore: Boolean get() = albums.size < total
    val remaining: Int get() = (total - albums.size).coerceAtLeast(0)
}

// Two browse axes, each with an index, a filter/sort or grouping, a
// drill-down and a pager. The function count is two axes' worth of a
// cohesive surface; splitting into GenresViewModel + YearsViewModel would
// duplicate the shared paging body for no gain.

/**
 * Backs the Genres and Years tabs, the same browse axes the web client has.
 *
 * Both indexes come from the server, unlike the cache-first Artists/Albums
 * tabs beside them: the server's index leaves out tracks whose files are
 * missing and matches the web client's. These two tabs therefore need a
 * connection; the empty states say so rather than looking broken.
 */
@Suppress("TooManyFunctions")
@HiltViewModel
class BrowseViewModel
    @Inject
    constructor(
        private val repository: LibraryRepository,
    ) : ViewModel() {
        private val genresInternal = MutableStateFlow<UiState<List<GenreCount>>>(UiState.Loading)
        val genres: StateFlow<UiState<List<GenreCount>>> = genresInternal.asStateFlow()

        private val yearsInternal = MutableStateFlow<UiState<List<YearCount>>>(UiState.Loading)
        val years: StateFlow<UiState<List<YearCount>>> = yearsInternal.asStateFlow()

        private val genreFilterInternal = MutableStateFlow("")
        val genreFilter: StateFlow<String> = genreFilterInternal.asStateFlow()

        private val genreSortInternal = MutableStateFlow(GenreSort.COUNT)
        val genreSort: StateFlow<GenreSort> = genreSortInternal.asStateFlow()

        private val selectedGenreInternal = MutableStateFlow<String?>(null)
        val selectedGenre: StateFlow<String?> = selectedGenreInternal.asStateFlow()

        private val selectedYearInternal = MutableStateFlow<Int?>(null)
        val selectedYear: StateFlow<Int?> = selectedYearInternal.asStateFlow()

        private val genreAlbumsInternal = MutableStateFlow(AlbumBrowseState())
        val genreAlbums: StateFlow<AlbumBrowseState> = genreAlbumsInternal.asStateFlow()

        private val yearAlbumsInternal = MutableStateFlow(AlbumBrowseState())
        val yearAlbums: StateFlow<AlbumBrowseState> = yearAlbumsInternal.asStateFlow()

        // Guards against a slow response for a previously-selected genre/year
        // landing after the user has moved on and painting over the new list.
        // One counter per axis, since the two drill-downs are independent.
        private var genreRequestToken = 0
        private var yearRequestToken = 0

        init {
            loadGenres()
            loadYears()
        }

        fun loadGenres() {
            viewModelScope.launch {
                genresInternal.value = UiState.Loading
                genresInternal.value =
                    runCatching { repository.genres() }.fold(
                        onSuccess = { if (it.isEmpty()) UiState.Empty else UiState.Success(it) },
                        onFailure = { UiState.Error(ErrorCopy.fromThrowable(it)) },
                    )
            }
        }

        fun loadYears() {
            viewModelScope.launch {
                yearsInternal.value = UiState.Loading
                yearsInternal.value =
                    runCatching { repository.albumYears() }.fold(
                        onSuccess = { if (it.isEmpty()) UiState.Empty else UiState.Success(it) },
                        onFailure = { UiState.Error(ErrorCopy.fromThrowable(it)) },
                    )
            }
        }

        fun setGenreFilter(value: String) {
            genreFilterInternal.value = value
        }

        fun setGenreSort(sort: GenreSort) {
            genreSortInternal.value = sort
        }

        /** Drill into [genre], or pass null to go back to the index. */
        fun selectGenre(genre: String?) {
            selectedGenreInternal.value = genre
            genreRequestToken += 1
            genreAlbumsInternal.value = AlbumBrowseState()
            if (genre == null) return
            fetchGenrePage(genre, offset = 0, token = genreRequestToken)
        }

        fun loadMoreGenreAlbums() {
            val genre = selectedGenreInternal.value ?: return
            val state = genreAlbumsInternal.value
            if (state.loading || !state.hasMore) return
            fetchGenrePage(genre, offset = state.albums.size, token = genreRequestToken)
        }

        fun retryGenreAlbums() {
            selectedGenreInternal.value?.let { selectGenre(it) }
        }

        /** Drill into [year], or pass null to go back to the index. */
        fun selectYear(year: Int?) {
            selectedYearInternal.value = year
            yearRequestToken += 1
            yearAlbumsInternal.value = AlbumBrowseState()
            if (year == null) return
            fetchYearPage(year, offset = 0, token = yearRequestToken)
        }

        fun loadMoreYearAlbums() {
            val year = selectedYearInternal.value ?: return
            val state = yearAlbumsInternal.value
            if (state.loading || !state.hasMore) return
            fetchYearPage(year, offset = state.albums.size, token = yearRequestToken)
        }

        fun retryYearAlbums() {
            selectedYearInternal.value?.let { selectYear(it) }
        }

        private fun fetchGenrePage(
            genre: String,
            offset: Int,
            token: Int,
        ) {
            fetchPage(
                state = genreAlbumsInternal,
                offset = offset,
                isCurrent = { token == genreRequestToken },
                fetch = { repository.albumsByGenre(genre, PAGE_SIZE, offset) },
            )
        }

        private fun fetchYearPage(
            year: Int,
            offset: Int,
            token: Int,
        ) {
            fetchPage(
                state = yearAlbumsInternal,
                offset = offset,
                isCurrent = { token == yearRequestToken },
                fetch = { repository.albumsByYear(year, PAGE_SIZE, offset) },
            )
        }

        /**
         * The paging body both axes share: append on success, and drop the result
         * entirely if the selection moved while the request was in flight.
         */
        private fun fetchPage(
            state: MutableStateFlow<AlbumBrowseState>,
            offset: Int,
            isCurrent: () -> Boolean,
            fetch: suspend () -> AlbumPage,
        ) {
            viewModelScope.launch {
                state.value = state.value.copy(loading = true, failed = false)
                runCatching { fetch() }.fold(
                    onSuccess = { page ->
                        if (!isCurrent()) return@launch
                        val merged =
                            if (offset == 0) page.items else state.value.albums + page.items
                        state.value =
                            AlbumBrowseState(
                                albums = merged,
                                total = page.total,
                                loading = false,
                                failed = false,
                            )
                    },
                    onFailure = {
                        if (!isCurrent()) return@launch
                        state.value = state.value.copy(loading = false, failed = true)
                    },
                )
            }
        }

        private companion object {
            // Matches the web client's BROWSE_PAGE_SIZE so "Load more (N left)"
            // steps at the same rate on both clients.
            const val PAGE_SIZE = 50
        }
    }

/**
 * Apply the current filter and sort to a genre index.
 *
 * Pure so the ordering rules are testable without a ViewModel. Sorting copies
 * first: the input is the list held in the loaded state, and sorting in place
 * would reorder what every other reader sees.
 */
fun visibleGenres(
    genres: List<GenreCount>,
    filter: String,
    sort: GenreSort,
): List<GenreCount> {
    val q = filter.trim()
    val matched =
        if (q.isEmpty()) genres else genres.filter { it.genre.contains(q, ignoreCase = true) }
    return when (sort) {
        // Server order is already count DESC then name; don't re-sort it.
        GenreSort.COUNT -> matched
        GenreSort.NAME -> matched.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.genre })
    }
}

// Integer division by this floors a year to its decade: 2007 -> 2000. Named
// because detekt counts it as magic, and because the arithmetic reads as
// arbitrary otherwise.
private const val YEARS_PER_DECADE = 10

/** A decade's worth of the year index, newest year first. */
data class DecadeGroup(
    val decade: Int,
    val years: List<YearCount>,
    val albumCount: Int,
)

/**
 * Group the year index by decade, newest first.
 *
 * A flat list of every year in a decades-deep library is a wall of numbers, and
 * the decade is usually how someone actually thinks about it. Pure, for the
 * same reason as [visibleGenres].
 */
fun groupByDecade(years: List<YearCount>): List<DecadeGroup> =
    years
        .groupBy { (it.year / YEARS_PER_DECADE) * YEARS_PER_DECADE }
        .map { (decade, entries) ->
            DecadeGroup(
                decade = decade,
                years = entries.sortedByDescending { it.year },
                albumCount = entries.sumOf { it.albumCount },
            )
        }.sortedByDescending { it.decade }
