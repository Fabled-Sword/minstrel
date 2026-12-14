package com.fabledsword.minstrel.cache.mutations

import com.fabledsword.minstrel.api.endpoints.NotificationSettingChangeWire
import com.fabledsword.minstrel.cache.db.entities.CachedMutationEntity
import com.fabledsword.minstrel.settings.data.NormalizationMode
import com.fabledsword.minstrel.settings.data.NormalizationPrefs
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Collapse rules for desired-state toggles in the offline queue.
 *
 * The hazard this guards against is real and silent: without collapsing, a
 * queued like that replays AFTER the user's unlike likes the artist again,
 * and nothing surfaces the contradiction.
 */
class SupersededToggleIdsTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun likeRow(
        id: Long,
        entityId: String,
        desired: Boolean,
    ) = CachedMutationEntity(
        id = id,
        kind = MutationKind.LIKE_TOGGLE,
        payload =
            json.encodeToString(
                LikeTogglePayload.serializer(),
                LikeTogglePayload("artist", entityId, desired),
            ),
    )

    @Test
    fun `a like followed by its undo drops the like`() {
        val rows =
            listOf(
                likeRow(1, "artist-1", desired = true),
                likeRow(2, "artist-1", desired = false),
            )
        // Only the later intent (the undo) survives to be replayed.
        assertEquals(setOf(1L), supersededToggleIds(rows, json))
    }

    @Test
    fun `toggles for different entities never collapse into each other`() {
        val rows =
            listOf(
                likeRow(1, "artist-1", desired = true),
                likeRow(2, "artist-2", desired = true),
            )
        assertTrue(supersededToggleIds(rows, json).isEmpty())
    }

    @Test
    fun `only the newest of several toggles for one entity survives`() {
        val rows =
            listOf(
                likeRow(1, "artist-1", desired = true),
                likeRow(2, "artist-1", desired = false),
                likeRow(3, "artist-1", desired = true),
            )
        assertEquals(setOf(1L, 2L), supersededToggleIds(rows, json))
    }

    // The kind is part of the collapse key, so a like and a notification
    // setting whose fields happen to spell the same strings must not shadow
    // one another.
    @Test
    fun `a like and a setting with the same strings do not collide`() {
        val rows =
            listOf(
                likeRow(1, "same-id", desired = true),
                settingRow(2, "artist", "same-id", value = true),
            )
        assertTrue(supersededToggleIds(rows, json).isEmpty())
    }

    @Test
    fun `non-toggle kinds are never collapsed, even repeated for one entity`() {
        // Two appends to the same playlist are two real actions, not one
        // desired state — collapsing them would lose a write.
        val rows =
            listOf(
                CachedMutationEntity(
                    id = 1,
                    kind = MutationKind.PLAYLIST_APPEND,
                    payload =
                        json.encodeToString(
                            PlaylistAppendPayload.serializer(),
                            PlaylistAppendPayload("pl-1", listOf("t1")),
                        ),
                ),
                CachedMutationEntity(
                    id = 2,
                    kind = MutationKind.PLAYLIST_APPEND,
                    payload =
                        json.encodeToString(
                            PlaylistAppendPayload.serializer(),
                            PlaylistAppendPayload("pl-1", listOf("t2")),
                        ),
                ),
            )
        assertTrue(supersededToggleIds(rows, json).isEmpty())
    }

    // A row whose payload won't decode gets no key at all, rather than sharing
    // a "corrupt" bucket — otherwise one bad row could suppress a good one
    // behind it. The dispatcher DROPs the bad row on its own.
    @Test
    fun `an undecodable payload does not suppress a valid later row`() {
        val rows =
            listOf(
                CachedMutationEntity(
                    id = 1,
                    kind = MutationKind.LIKE_TOGGLE,
                    payload = "{ not json",
                ),
                likeRow(2, "artist-1", desired = true),
            )
        assertTrue(supersededToggleIds(rows, json).isEmpty())
    }

    @Test
    fun `an empty queue collapses nothing`() {
        assertTrue(supersededToggleIds(emptyList(), json).isEmpty())
    }

    private fun normalizationRow(
        id: Long,
        mode: NormalizationMode,
    ) = CachedMutationEntity(
        id = id,
        kind = MutationKind.NORMALIZATION_SET,
        payload =
            json.encodeToString(
                NormalizationPrefs.serializer(),
                NormalizationPrefs.DEFAULT.copy(mode = mode),
            ),
    )

    // There is one preference per user, so any two queued changes to it
    // collapse, and only the newest is sent.
    @Test
    fun `only the newest queued normalization change survives`() {
        val rows =
            listOf(
                normalizationRow(1, NormalizationMode.TRACK),
                likeRow(2, "artist-1", desired = true),
                normalizationRow(3, NormalizationMode.OFF),
                normalizationRow(4, NormalizationMode.ALBUM),
            )
        assertEquals(setOf(1L, 3L), supersededToggleIds(rows, json))
    }

    private fun settingRow(
        id: Long,
        kind: String,
        channel: String,
        value: Boolean,
    ) = CachedMutationEntity(
        id = id,
        kind = MutationKind.NOTIFICATION_SETTING_SET,
        payload =
            json.encodeToString(
                NotificationSettingPayload.serializer(),
                NotificationSettingPayload(kind, channel, value),
            ),
    )

    @Test
    fun `notification settings collapse per kind and channel, never across them`() {
        val rows =
            listOf(
                settingRow(1, "tracks_missing", "email", false),
                settingRow(2, "tracks_missing", "phone", false),
                settingRow(3, "tracks_missing", "email", true),
                settingRow(4, "quarantine_flagged", "email", false),
            )
        // Only the older email toggle for tracks_missing is superseded.
        assertEquals(setOf(1L), supersededToggleIds(rows, json))
    }

    @Test
    fun `a queued setting becomes a one-channel change, and an unknown channel none`() {
        assertEquals(
            NotificationSettingChangeWire(kind = "k", phone = true),
            notificationSettingChange(NotificationSettingPayload("k", "phone", true)),
        )
        assertEquals(null, notificationSettingChange(NotificationSettingPayload("k", "pager", true)))
    }

    private fun reorderRow(
        id: Long,
        playlistId: String,
        order: List<String>,
    ) = CachedMutationEntity(
        id = id,
        kind = MutationKind.PLAYLIST_REORDER,
        payload =
            json.encodeToString(
                PlaylistReorderPayload.serializer(),
                PlaylistReorderPayload(playlistId, order),
            ),
    )

    @Test
    fun `only a playlist's last queued reorder is sent`() {
        val rows =
            listOf(
                reorderRow(1, "p1", listOf("a", "b")),
                reorderRow(2, "p2", listOf("x", "y")),
                reorderRow(3, "p1", listOf("b", "a")),
            )
        assertEquals(setOf(1L), supersededToggleIds(rows, json))
    }

    @Test
    fun `every playlist change names its playlist, so one list's changes wait in order`() {
        val create =
            CachedMutationEntity(
                id = 1,
                kind = MutationKind.PLAYLIST_CREATE,
                payload =
                    json.encodeToString(
                        PlaylistCreatePayload.serializer(),
                        PlaylistCreatePayload("p1", "Road Songs"),
                    ),
            )
        val append =
            CachedMutationEntity(
                id = 2,
                kind = MutationKind.PLAYLIST_APPEND,
                payload =
                    json.encodeToString(
                        PlaylistAppendPayload.serializer(),
                        PlaylistAppendPayload("p1", listOf("t1")),
                    ),
            )
        val like = likeRow(3, "artist-1", desired = true)
        assertEquals(listOf("p1", "p1", null), listOf(create, append, like).map { playlistIdOf(it, json) })
    }
}
