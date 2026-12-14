package com.fabledsword.minstrel.notifications.ui

import com.fabledsword.minstrel.nav.Admin
import com.fabledsword.minstrel.nav.AdminQuarantine
import com.fabledsword.minstrel.nav.AlbumDetail
import com.fabledsword.minstrel.nav.ArtistDetail
import com.fabledsword.minstrel.nav.Home

/**
 * The app screen for a notice's link. The server writes web paths, the same
 * for every client; this maps them onto the app's routes. "/" is Home,
 * where several new albums at once are found under Recently added. The library's
 * health pages sit under Collection on the web: Reports opens the
 * app's report screen, and the ones the app has no screen for (duplicates,
 * suspect sources, missing files) open the Admin landing, as do other Admin
 * pages; anything unknown opens nothing.
 */
private val ADMIN_COLLECTION_PAGES = setOf("duplicates", "suspect-sources", "missing")

internal fun routeForLink(link: String): Any? {
    val parts =
        link
            .substringBefore('?')
            .trim('/')
            .split('/')
            .filter { it.isNotEmpty() }
    return when {
        link.isBlank() -> null
        parts.isEmpty() -> Home
        parts.size == 2 && parts[0] == "albums" -> AlbumDetail(parts[1])
        parts.size == 2 && parts[0] == "artists" -> ArtistDetail(parts[1])
        parts == listOf("collection", "reports") -> AdminQuarantine
        parts.firstOrNull() == "collection" && parts.getOrNull(1) in ADMIN_COLLECTION_PAGES -> Admin
        parts.firstOrNull() == "admin" -> Admin
        else -> null
    }
}
