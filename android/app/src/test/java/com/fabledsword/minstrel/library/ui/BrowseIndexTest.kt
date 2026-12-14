package com.fabledsword.minstrel.library.ui

import com.fabledsword.minstrel.library.data.GenreCount
import com.fabledsword.minstrel.library.data.YearCount
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VisibleGenresTest {
    // Server order: track count descending, name breaking ties.
    private val index =
        listOf(
            GenreCount("Rock", 420),
            GenreCount("Electronic", 260),
            GenreCount("rock", 12),
            GenreCount("Alt. Rock", 7),
            GenreCount("Rock/Pop", 3),
        )

    @Test
    fun `count sort leaves the server's order alone`() {
        val out = visibleGenres(index, filter = "", sort = GenreSort.COUNT)
        assertEquals(index.map { it.genre }, out.map { it.genre })
    }

    @Test
    fun `name sort is alphabetical and case-insensitive`() {
        val out = visibleGenres(index, filter = "", sort = GenreSort.NAME)
        assertEquals(
            listOf("Alt. Rock", "Electronic", "Rock", "rock", "Rock/Pop"),
            out.map { it.genre },
        )
    }

    /**
     * The input is the list held in the loaded UiState. Sorting it in place
     * would reorder what every other reader sees — including the count-sorted
     * view the user can toggle straight back to.
     */
    @Test
    fun `sorting does not mutate the input`() {
        val before = index.map { it.genre }
        visibleGenres(index, filter = "", sort = GenreSort.NAME)
        assertEquals(before, index.map { it.genre })
    }

    @Test
    fun `filter matches anywhere in the label, ignoring case`() {
        val out = visibleGenres(index, filter = "roCK", sort = GenreSort.COUNT)
        assertEquals(listOf("Rock", "rock", "Alt. Rock", "Rock/Pop"), out.map { it.genre })
    }

    @Test
    fun `a blank filter is not a filter`() {
        assertEquals(index.size, visibleGenres(index, "   ", GenreSort.COUNT).size)
    }

    @Test
    fun `filter and sort compose`() {
        val out = visibleGenres(index, filter = "rock", sort = GenreSort.NAME)
        assertEquals(listOf("Alt. Rock", "Rock", "rock", "Rock/Pop"), out.map { it.genre })
    }

    @Test
    fun `no match yields an empty list rather than everything`() {
        assertTrue(visibleGenres(index, "zydeco", GenreSort.COUNT).isEmpty())
    }

    /**
     * "Rock/Pop" is a real ID3 tag and the reason the server takes the genre as
     * a query parameter. The client must never split or rewrite it — the album
     * filter matches the whole stored string.
     */
    @Test
    fun `a slashed tag survives intact`() {
        val out = visibleGenres(index, filter = "Rock/", sort = GenreSort.COUNT)
        assertEquals(listOf("Rock/Pop"), out.map { it.genre })
    }
}

class GroupByDecadeTest {
    @Test
    fun `groups by decade, newest decade first`() {
        val out =
            groupByDecade(
                listOf(
                    YearCount(2003, 4),
                    YearCount(1999, 2),
                    YearCount(2007, 1),
                    YearCount(1994, 3),
                    YearCount(2021, 5),
                ),
            )
        assertEquals(listOf(2020, 2000, 1990), out.map { it.decade })
    }

    @Test
    fun `years within a decade are newest first`() {
        val out =
            groupByDecade(
                listOf(YearCount(2003, 1), YearCount(2007, 1), YearCount(2001, 1)),
            )
        assertEquals(listOf(2007, 2003, 2001), out.single().years.map { it.year })
    }

    @Test
    fun `a decade's album count is the sum of its years`() {
        val out = groupByDecade(listOf(YearCount(2003, 4), YearCount(2007, 6)))
        assertEquals(10, out.single().albumCount)
    }

    @Test
    fun `a year on a decade boundary lands in the decade it starts`() {
        val out = groupByDecade(listOf(YearCount(2000, 1), YearCount(1999, 1)))
        assertEquals(listOf(2000, 1990), out.map { it.decade })
    }

    @Test
    fun `an empty index yields no groups`() {
        assertTrue(groupByDecade(emptyList()).isEmpty())
    }
}

class AlbumCountLabelTest {
    /**
     * A count that appears as "0 albums" and then corrects itself reads as a
     * bug, so the first page's flight shows nothing at all.
     */
    @Test
    fun `no label while the first page is loading`() {
        assertEquals("", albumCountLabel(total = 0, loading = true, loaded = 0))
    }

    @Test
    fun `a later page keeps showing the known total`() {
        assertEquals("40 albums", albumCountLabel(total = 40, loading = true, loaded = 20))
    }

    @Test
    fun `singular is not pluralised`() {
        assertEquals("1 album", albumCountLabel(total = 1, loading = false, loaded = 1))
    }

    @Test
    fun `a genuinely empty result says zero`() {
        assertEquals("0 albums", albumCountLabel(total = 0, loading = false, loaded = 0))
    }
}
