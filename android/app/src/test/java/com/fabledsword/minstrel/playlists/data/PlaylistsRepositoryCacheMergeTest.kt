package com.fabledsword.minstrel.playlists.data

import com.fabledsword.minstrel.cache.db.dao.PlaylistCachedCount
import com.fabledsword.minstrel.cache.db.entities.CachedPlaylistEntity
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals

class PlaylistsRepositoryCacheMergeTest {
    private fun playlist(
        id: String,
        trackCount: Int,
    ) = CachedPlaylistEntity(id = id, userId = "u", name = id, trackCount = trackCount)

    // Fully cached means every member track is resident; an empty playlist
    // never is, and no count row means nothing is resident.
    @ParameterizedTest(name = "{0} of {1} resident -> {2}")
    @CsvSource(
        "3, 3, true",
        "2, 3, false",
        ", 3, false",
        "0, 0, false",
    )
    fun `fully cached only when every track is resident`(
        cached: Int?,
        tracks: Int,
        want: Boolean,
    ) {
        val out =
            mergePlaylistsWithCache(
                rows = listOf(playlist("p", trackCount = tracks)),
                counts = listOfNotNull(cached?.let { PlaylistCachedCount("p", cachedCount = it) }),
            )
        assertEquals(want, out.single().fullyCached)
    }

    @Test
    fun `each playlist gets its own cache verdict`() {
        val out =
            mergePlaylistsWithCache(
                rows = listOf(playlist("full", 2), playlist("partial", 2)),
                counts =
                    listOf(
                        PlaylistCachedCount("full", cachedCount = 2),
                        PlaylistCachedCount("partial", cachedCount = 1),
                    ),
            )
        val byId = out.associateBy { it.id }
        assertEquals(true, byId.getValue("full").fullyCached)
        assertEquals(false, byId.getValue("partial").fullyCached)
    }

    @Test
    fun `cover albums and refresh time come back from the cached row`() {
        val row = playlist("p", trackCount = 3).copy(coverAlbumIds = "a1,a2", refreshedAt = "2026-11-23T08:00:00Z")
        val out = mergePlaylistsWithCache(rows = listOf(row), counts = emptyList()).single()
        assertEquals(listOf("a1", "a2"), out.coverAlbumIds)
        assertEquals("2026-11-23T08:00:00Z", out.refreshedAt)
    }

    @Test
    fun `a genre mix keeps its shelf rank through the cache`() {
        val row = playlist("p", trackCount = 3).copy(shelfRank = 2)
        assertEquals(2, mergePlaylistsWithCache(rows = listOf(row), counts = emptyList()).single().shelfRank)
    }

    @Test
    fun `a row cached before cover albums existed has none`() {
        val out = mergePlaylistsWithCache(rows = listOf(playlist("p", trackCount = 3)), counts = emptyList())
        assertEquals(emptyList(), out.single().coverAlbumIds)
    }
}
