package com.fabledsword.minstrel.models

/**
 * Snapshot of one artist with their album list. Returned by
 * `LibraryRepository.refreshArtistDetail` so the ArtistDetail screen
 * can render from the wire response without waiting for the Room
 * round-trip.
 */
data class ArtistDetailRef(
    val artist: ArtistRef,
    val albums: List<AlbumRef>,
)
