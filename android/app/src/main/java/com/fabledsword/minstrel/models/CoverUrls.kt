package com.fabledsword.minstrel.models

/**
 * Absolute cover URL for an album, or "" when [albumId] is blank. Uses
 * the placeholder host that `BaseUrlInterceptor` rewrites to the live
 * server (carrying the auth cookie); `ServerImage` passes it through,
 * and the raw-AsyncImage cover surfaces still load it. The single
 * album-cover URL builder for the whole client.
 */
fun albumCoverPath(albumId: String): String =
    if (albumId.isEmpty()) "" else "http://placeholder.invalid/api/albums/$albumId/cover"

/**
 * Absolute URL of an artist's image, or "" when [artistId] is blank. The
 * server answers with the artist's picture, or else their newest album
 * cover, through the same placeholder host as [albumCoverPath].
 */
fun artistImagePath(artistId: String): String =
    if (artistId.isEmpty()) "" else "http://placeholder.invalid/api/artists/$artistId/image"
