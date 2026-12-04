package com.fabledsword.minstrel.library.data

import com.fabledsword.minstrel.api.ErrorCopy
import com.fabledsword.minstrel.player.PlayerController
import kotlinx.coroutines.CancellationException

/**
 * Fetch an artist's tracks across all their albums and play them shuffled.
 * Pressing Play on an artist means "shuffle this artist", not "play album
 * by album in tracklist order". Home's artist tiles and the Artist page's
 * Play button both start here, so they behave and word their messages
 * the same.
 *
 * An empty artist or a failed fetch reaches [onMessage] for the caller to
 * show as a snackbar.
 */
suspend fun shufflePlayArtist(
    artistId: String,
    repository: LibraryRepository,
    player: PlayerController,
    onMessage: (String) -> Unit,
) = playOrSay(onMessage, empty = "This artist has no tracks to play.") {
    val tracks = repository.fetchArtistTracks(artistId).shuffled()
    if (tracks.isNotEmpty()) player.setQueue(tracks, initialIndex = 0, source = "artist:$artistId")
    tracks.isNotEmpty()
}

/**
 * Fetch an album and play it from its first track, in tracklist order.
 * For an album tile's play button, where the album isn't loaded yet.
 */
suspend fun playAlbumFromStart(
    albumId: String,
    repository: LibraryRepository,
    player: PlayerController,
    onMessage: (String) -> Unit,
) = playOrSay(onMessage, empty = "This album has no tracks to play.") {
    val tracks = repository.refreshAlbumDetail(albumId).tracks
    if (tracks.isNotEmpty()) player.setQueue(tracks, initialIndex = 0, source = "album:$albumId")
    tracks.isNotEmpty()
}

/** Runs [start]; says [empty] when it found nothing to play, and why when it failed. */
private suspend fun playOrSay(
    onMessage: (String) -> Unit,
    empty: String,
    start: suspend () -> Boolean,
) {
    try {
        if (!start()) onMessage(empty)
    } catch (e: CancellationException) {
        throw e
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Throwable,
    ) {
        onMessage("Couldn't start playback: ${ErrorCopy.fromThrowable(e)}")
    }
}
