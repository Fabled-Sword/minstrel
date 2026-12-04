package com.fabledsword.minstrel.models

/**
 * Snapshot of one album with its track list. Returned by
 * `LibraryRepository.refreshAlbumDetail` so the AlbumDetail screen
 * can render immediately from the server response without waiting
 * for the Room round-trip.
 */
data class AlbumDetailRef(
    val album: AlbumRef,
    val tracks: List<TrackRef>,
)
