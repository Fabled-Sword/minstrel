package com.fabledsword.minstrel.library.data

import com.fabledsword.minstrel.cache.db.entities.CachedArtistEntity
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class LibraryMappersTest {
    @Test
    fun `a cached artist with a fetched picture shows the artist image`() {
        val artist =
            CachedArtistEntity(
                id = "r1",
                name = "Tin Orchard",
                sortName = "Tin Orchard",
                artistThumbPath = "/data/artist-art/r1/thumb.jpg",
            ).toDomain(coverAlbumId = "a1")
        assertEquals("http://placeholder.invalid/api/artists/r1/image", artist.displayCoverUrl)
    }

    @Test
    fun `a cached artist without a picture falls back to an album cover`() {
        val artist =
            CachedArtistEntity(id = "r1", name = "Tin Orchard", sortName = "Tin Orchard")
                .toDomain(coverAlbumId = "a1")
        assertEquals("http://placeholder.invalid/api/albums/a1/cover", artist.displayCoverUrl)
    }
}
