package com.fabledsword.minstrel.playlists.data

/*
 * How a playlist looks straight after the listener changes it, before the
 * server's copy comes back. Pure, so the detail screen shows a change at
 * once and the transforms are testable without a device. Positions are
 * renumbered 0..n-1, as the server numbers them.
 */

/** The playlist without its entry at [index]. */
fun PlaylistDetailRef.withoutEntry(index: Int): PlaylistDetailRef {
    if (index !in tracks.indices) return this
    val kept = tracks.filterIndexed { i, _ -> i != index }
    return copy(
        playlist = playlist.copy(trackCount = kept.size),
        tracks = kept.mapIndexed { i, row -> row.copy(position = i) },
    )
}

/** The playlist with its entry at [from] moved to [to]. */
fun PlaylistDetailRef.withEntryMoved(
    from: Int,
    to: Int,
): PlaylistDetailRef {
    if (from !in tracks.indices || to !in tracks.indices || from == to) return this
    val moved = tracks.toMutableList().apply { add(to, removeAt(from)) }
    return copy(tracks = moved.mapIndexed { i, row -> row.copy(position = i) })
}

/**
 * The songs in list order, which is what a reorder sends. An entry whose
 * song has left the library has no id; the server keeps it where it is.
 */
fun PlaylistDetailRef.trackOrder(): List<String> = tracks.mapNotNull { it.trackId }

/**
 * A key per entry that stays with the entry when others move or go: the
 * song's id, with a count after a song the list holds more than once.
 * Keying rows by position would hand a removed row's swipe state to the
 * row that slides into its place.
 */
fun PlaylistDetailRef.entryKeys(): List<String> {
    val seen = HashMap<String, Int>()
    return tracks.map { row ->
        val base = row.trackId ?: "gone"
        val n = seen.merge(base, 1, Int::plus) ?: 1
        "$base#$n"
    }
}
