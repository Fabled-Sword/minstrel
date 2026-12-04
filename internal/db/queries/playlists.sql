-- name: CreatePlaylist :one
-- id is the client's own id for the list, or NULL for a new one. A client
-- that made the list offline sends its id again on every retry, so an id
-- already taken inserts nothing and returns no row.
INSERT INTO playlists (id, user_id, name, description, is_public)
VALUES (COALESCE(sqlc.narg(id)::uuid, gen_random_uuid()), sqlc.arg(user_id), sqlc.arg(name), sqlc.arg(description), sqlc.arg(is_public))
ON CONFLICT (id) DO NOTHING
RETURNING *;

-- name: GetPlaylist :one
SELECT p.*, u.username AS owner_username
FROM playlists p
JOIN users u ON u.id = p.user_id
WHERE p.id = $1;

-- name: ListPlaylistsForUser :many
-- Owner's playlists (any visibility) + other users' public playlists.
-- Ordered by updated_at desc so newly-edited ones float to the top.
SELECT p.*, u.username AS owner_username
FROM playlists p
JOIN users u ON u.id = p.user_id
WHERE p.user_id = $1 OR p.is_public = true
ORDER BY p.updated_at DESC;

-- name: UpdatePlaylist :one
-- Updates only the fields whose corresponding `updateX` flag is true.
-- The flags let the service layer keep PATCH semantics (only-touch-what-the-caller-sent)
-- without writing N variants.
UPDATE playlists
SET
    name        = CASE WHEN sqlc.arg(update_name)::boolean        THEN sqlc.arg(name)::text        ELSE name        END,
    description = CASE WHEN sqlc.arg(update_description)::boolean THEN sqlc.arg(description)::text ELSE description END,
    is_public   = CASE WHEN sqlc.arg(update_is_public)::boolean   THEN sqlc.arg(is_public)::boolean ELSE is_public   END,
    updated_at  = now()
WHERE id = sqlc.arg(id)
RETURNING *;

-- name: UpdatePlaylistRollups :exec
-- Set track_count + duration_sec from a fresh aggregate. Called after
-- every mutation that touches playlist_tracks. Cheap; the table is small.
UPDATE playlists
SET
    track_count  = (SELECT COUNT(*) FROM playlist_tracks pt WHERE pt.playlist_id = $1),
    duration_sec = (SELECT COALESCE(SUM(pt.duration_sec), 0) FROM playlist_tracks pt WHERE pt.playlist_id = $1),
    updated_at   = now()
WHERE id = $1;

-- name: SetPlaylistCover :exec
-- Only a changed path counts as a change to the playlist: a collage drawn
-- again to the same file leaves updated_at alone.
UPDATE playlists SET cover_path = $2, updated_at = now()
 WHERE id = $1 AND cover_path IS DISTINCT FROM $2;

-- name: ListUserPlaylistIDsForOwner :many
-- The playlists a person made, not their system mixes.
SELECT id FROM playlists WHERE user_id = $1 AND kind = 'user' ORDER BY id;

-- name: DeletePlaylist :one
-- Returns cover_path so the caller can clean up the cached collage on disk.
DELETE FROM playlists WHERE id = $1
RETURNING id, cover_path;

-- name: ListPlaylistEntriesForUpdate :many
-- The track at each position, locking the rows while a reorder rewrites
-- them.
SELECT position, track_id
FROM playlist_tracks
WHERE playlist_id = $1
ORDER BY position
FOR UPDATE;

-- name: ListPlaylistTracks :many
-- Joined to tracks for the live track id (the service layer derives the
-- stream URL from it); LEFT JOIN preserves the row when track_id is NULL
-- (track was removed from the library). The denormalized snapshot fields
-- on playlist_tracks remain authoritative for title/artist/album text.
--
-- Deliberately NOT filtered on missing_since, unlike every browse /
-- discover / mix query. A playlist entry is something the user put here on
-- purpose, so a missing file stays in the list and renders as a dead row
-- rather than silently vanishing; missing_since rides along so the service
-- layer can mark it unplayable.
SELECT pt.*,
       t.id            AS live_track_id,
       t.missing_since AS missing_since,
       albums.id       AS album_id,
       artists.id      AS artist_id
FROM playlist_tracks pt
LEFT JOIN tracks  t       ON t.id       = pt.track_id
LEFT JOIN albums           ON albums.id  = t.album_id
LEFT JOIN artists          ON artists.id = t.artist_id
WHERE pt.playlist_id = $1
ORDER BY pt.position;

-- name: AppendPlaylistTrack :one
-- Inserts at the next available position. Snapshot fields are copied
-- from the tracks/albums/artists join at insert time. tracks.duration_ms
-- is converted to seconds for the snapshot. pick_kind is NULL for manual
-- playlists; the For You builder stamps 'taste'/'fresh'.
INSERT INTO playlist_tracks (playlist_id, position, track_id, title, artist_name, album_title, duration_sec, pick_kind)
SELECT
    sqlc.arg(playlist_id)::uuid,
    COALESCE((SELECT MAX(position) + 1 FROM playlist_tracks WHERE playlist_id = sqlc.arg(playlist_id)::uuid), 0),
    t.id,
    t.title,
    COALESCE(t.artist_credit, artists.name),
    albums.title,
    (t.duration_ms / 1000)::integer,
    sqlc.narg(pick_kind)::text
FROM tracks t
JOIN albums  ON albums.id  = t.album_id
JOIN artists ON artists.id = t.artist_id
WHERE t.id = sqlc.arg(track_id)::uuid
RETURNING *;

-- name: RecordPlaylistAppendRequest :execrows
-- Claims a client's append request id for the playlist. No row affected
-- means the id was already applied: the append is a replay.
INSERT INTO playlist_append_requests (playlist_id, request_id)
VALUES (sqlc.arg(playlist_id)::uuid, sqlc.arg(request_id)::uuid)
ON CONFLICT DO NOTHING;

-- name: PrunePlaylistAppendRequests :exec
-- Forgets the playlist's append request ids older than 30 days, by which
-- time any queued replay of them has long since been sent.
DELETE FROM playlist_append_requests
WHERE playlist_id = $1 AND created_at < now() - interval '30 days';

-- name: DeletePlaylistTrack :exec
-- Two-step: delete the row at `position`, then renumber subsequent rows
-- to close the gap. The renumber is a single UPDATE; the service layer
-- runs both in one transaction.
DELETE FROM playlist_tracks
WHERE playlist_id = $1 AND position = $2;

-- name: RenumberPlaylistTracksAfter :exec
-- Used after DeletePlaylistTrack to close the gap.
UPDATE playlist_tracks
SET position = position - 1
WHERE playlist_id = $1 AND position > $2;

-- name: ListAllPlaylistTracksForCollage :many
-- First N tracks for the collage. Uses LEFT JOIN on albums for the
-- cover_path; rows with NULL cover_path get the glyph fallback.
SELECT pt.position,
       albums.cover_art_path AS album_cover_path
FROM playlist_tracks pt
LEFT JOIN tracks t ON t.id = pt.track_id
LEFT JOIN albums   ON albums.id = t.album_id
WHERE pt.playlist_id = $1
ORDER BY pt.position
LIMIT $2;

-- name: GetPlaylistsByIDs :many
-- Batched lookup used by /api/library/sync to hydrate upsert payloads
--. Mirror of GetArtistsByIDs.
SELECT * FROM playlists WHERE id = ANY($1::uuid[]);

-- name: ListPlaylistCoverAlbums :many
-- The albums a playlist's tiles can show: up to six distinct albums with
-- cover art per playlist, in the order they first appear in its tracks.
-- More than one per playlist, so a shelf of tiles can give each one a
-- cover no other tile on the shelf is already showing.
SELECT s.playlist_id,
       (array_agg(s.album_id ORDER BY s.first_position))[1:6]::uuid[] AS album_ids
FROM (
    SELECT pt.playlist_id, t.album_id, MIN(pt.position) AS first_position
    FROM playlist_tracks pt
    JOIN tracks t ON t.id = pt.track_id
    JOIN albums a ON a.id = t.album_id
    WHERE pt.playlist_id = ANY(sqlc.arg(playlist_ids)::uuid[])
      AND a.cover_art_path IS NOT NULL
      AND a.cover_art_path <> ''
    GROUP BY pt.playlist_id, t.album_id
) s
GROUP BY s.playlist_id;
