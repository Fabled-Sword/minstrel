-- name: UpsertTrack :one
-- file_path is the canonical identity for library scan; mbid is secondary.
-- mbid is the file's tag. A looked-up id (mbid_source 'acoustid')
-- survives a re-read that finds no tag id, and a tag id replaces it.
INSERT INTO tracks (
    title, album_id, artist_id, track_number, disc_number,
    duration_ms, file_path, file_size, file_format, bitrate, mbid, genre,
    tag_read_version, mbid_source, artist_credit
) VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13,
          CASE WHEN $11::text IS NOT NULL THEN 'tag' END, $14)
ON CONFLICT (file_path) DO UPDATE SET
    title = EXCLUDED.title,
    album_id = EXCLUDED.album_id,
    artist_id = EXCLUDED.artist_id,
    track_number = EXCLUDED.track_number,
    disc_number = EXCLUDED.disc_number,
    duration_ms = EXCLUDED.duration_ms,
    file_size = EXCLUDED.file_size,
    file_format = EXCLUDED.file_format,
    bitrate = EXCLUDED.bitrate,
    -- Both read the row as it was before this statement.
    mbid = CASE WHEN EXCLUDED.mbid IS NULL AND tracks.mbid_source = 'acoustid'
                THEN tracks.mbid ELSE EXCLUDED.mbid END,
    mbid_source = CASE WHEN EXCLUDED.mbid IS NOT NULL THEN 'tag'
                       WHEN tracks.mbid_source = 'acoustid' THEN 'acoustid' END,
    genre = EXCLUDED.genre,
    artist_credit = EXCLUDED.artist_credit,
    -- Stamped on update too, so a tag-repair pass marks rows as done and the
    -- next scan can short-circuit them again.
    tag_read_version = EXCLUDED.tag_read_version,
    updated_at = now()
RETURNING *;

-- name: ListTracksMissingMbidWithPath :many
-- Track recording-MBID backfill: tracks with NULL mbid that still have
-- a file to re-read. $1 caps the batch (mirrors the album backfill).
-- Missing tracks are skipped: there is no file, and opening it anyway
-- would log a warning per track on every scan.
SELECT id, file_path
  FROM tracks
 WHERE mbid IS NULL
   AND missing_since IS NULL
 ORDER BY id
 LIMIT $1;

-- name: SetTrackMbidIfNull :exec
-- Heal a track's recording MBID only while still NULL — idempotent, so
-- re-running the backfill is a no-op for already-healed rows.
UPDATE tracks
   SET mbid = $2, mbid_source = 'tag', updated_at = now()
 WHERE id = $1 AND mbid IS NULL;

-- name: GetTrackByID :one
SELECT * FROM tracks WHERE id = $1;

-- name: GetTrackByPath :one
SELECT * FROM tracks WHERE file_path = $1;

-- name: ListTracksByAlbum :many
-- $1 = album_id, $2 = user_id. Pass pgtype.UUID{Valid: false} (NULL)
-- to skip the per-user quarantine filter; the NOT EXISTS clause on
-- a NULL user_id never matches a row, so every track passes through.
SELECT * FROM tracks
WHERE album_id = $1
  AND NOT EXISTS (
    SELECT 1 FROM quarantine q
    WHERE q.user_id = $2 AND q.track_id = tracks.id
  )
ORDER BY disc_number NULLS LAST, track_number NULLS LAST;

-- name: CountTracksByAlbum :one
SELECT count(*) FROM tracks WHERE album_id = $1;

-- name: SearchTracks :many
-- $1 = title query, $2 = user_id (NULL to skip quarantine filter),
-- $3 = limit, $4 = offset.
SELECT * FROM tracks
WHERE title ILIKE '%' || like_literal($1::text) || '%'
  AND NOT EXISTS (
    SELECT 1 FROM quarantine q
    WHERE q.user_id = $2 AND q.track_id = tracks.id
  )
ORDER BY title, id
LIMIT $3 OFFSET $4;

-- name: SearchPlayableTracks :many
-- Subsonic's song search: tracks whose title matches $1 that the listener
-- $2 can play, so neither a missing file nor one they quarantined. Subsonic
-- has no way to mark a song unplayable, and apps page through the whole
-- library with this, so the filter is here rather than after the LIMIT:
-- a short page reads to an app as the end of the results.
SELECT * FROM tracks
WHERE title ILIKE '%' || like_literal(sqlc.arg(query)::text) || '%'
  AND missing_since IS NULL
  AND NOT EXISTS (
    SELECT 1 FROM quarantine q
    WHERE q.user_id = sqlc.arg(user_id) AND q.track_id = tracks.id
  )
ORDER BY title, id
LIMIT sqlc.arg(row_limit) OFFSET sqlc.arg(row_offset);

-- name: CountPlayableTracksByAlbums :many
-- How many of each album's tracks the listener $2 can play: present on
-- disk and not quarantined by them. An album with none is absent.
SELECT album_id, count(*)::int AS track_count
FROM tracks
WHERE album_id = ANY(sqlc.arg(album_ids)::uuid[])
  AND missing_since IS NULL
  AND NOT EXISTS (
    SELECT 1 FROM quarantine q
    WHERE q.user_id = sqlc.arg(user_id) AND q.track_id = tracks.id
  )
GROUP BY album_id;

-- name: CountTracksMatching :one
-- $1 = title query, $2 = user_id (NULL to skip quarantine filter).
SELECT COUNT(*) FROM tracks
WHERE title ILIKE '%' || like_literal($1::text) || '%'
  AND NOT EXISTS (
    SELECT 1 FROM quarantine q
    WHERE q.user_id = $2 AND q.track_id = tracks.id
  );

-- name: ListArtistTracksForUser :many
-- Every track for the artist across their albums, with album_title
-- and artist_name joined. Honors per-user quarantine. Used by
-- /api/artists/{id}/tracks for the artist-card play affordance, which
-- shuffles client-side. Ordering matches album/track natural order so
-- the shuffle has a deterministic input.
SELECT sqlc.embed(t),
       albums.title AS album_title,
       artists.name AS artist_name
FROM tracks t
JOIN albums  ON albums.id  = t.album_id
JOIN artists ON artists.id = t.artist_id
WHERE t.artist_id = $1
  AND NOT EXISTS (
      SELECT 1 FROM quarantine q
      WHERE q.user_id = $2 AND q.track_id = t.id
  )
ORDER BY albums.release_date NULLS LAST, albums.sort_title,
         t.disc_number NULLS FIRST, t.track_number NULLS FIRST, t.id;

-- name: ListRandomTracksForUser :many
-- Backing query for GET /api/library/shuffle — the online
-- source for "Shuffle all". N random tracks across the whole
-- library, per-user-quarantine filtered. $1 user_id, $2 limit.
SELECT sqlc.embed(t),
       albums.title AS album_title,
       artists.name AS artist_name
FROM tracks t
JOIN albums  ON albums.id  = t.album_id
JOIN artists ON artists.id = t.artist_id
WHERE NOT EXISTS (
      SELECT 1 FROM quarantine q
      WHERE q.user_id = $1 AND q.track_id = t.id
  )
ORDER BY random()
LIMIT $2;

-- name: DeleteTrack :one
-- Hard delete with FK cascade. The CASCADE on track_id from
-- play_events / general_likes_tracks / quarantine /
-- quarantine_actions handles their cleanup. RETURNING gives us
-- album_id + artist_id for the album-empty / artist-empty cascade
-- checks the service does next.
DELETE FROM tracks WHERE id = $1
RETURNING id, album_id, artist_id, file_path, mbid;

-- name: GetTracksByIDs :many
-- Batched lookup used by /api/library/sync to hydrate upsert payloads
--. Mirror of GetArtistsByIDs.
SELECT * FROM tracks WHERE id = ANY($1::uuid[]);

-- name: FindMissingTrackByMbid :many
-- Move detection, strongest signal. A file that turned up at a new path
-- carrying a recording MBID we already have on a MISSING row is that recording,
-- moved — not a new track.
--
-- `missing_since IS NOT NULL` is the safety constraint, not an optimisation: a
-- row whose file is present elsewhere on disk is a DUPLICATE, and re-pointing
-- its file_path would corrupt the copy that still exists.
--
-- LIMIT 2 because the caller only needs to know "exactly one" vs "more than
-- one" — an ambiguous match must not be adopted arbitrarily.
SELECT id, file_path FROM tracks
 WHERE missing_since IS NOT NULL
   AND mbid IS NOT NULL
   AND mbid = sqlc.arg(mbid)::text
 LIMIT 2;

-- name: FindMissingTrackByAudioHash :many
-- Move detection fallback for files with no MBID. The audio stream
-- hash identifies the encoded audio itself, so it survives a rename, a move and a
-- retag — anything short of a re-encode. (file_size, duration_ms) would pair two
-- unrelated files that share a byte count and a duration, and miss a file
-- retagged in place, whose size changes.
--
-- Same missing-only constraint and same LIMIT 2 rationale as the MBID variant.
SELECT t.id, t.file_path
  FROM tracks t
  JOIN track_fingerprints f ON f.track_id = t.id
 WHERE t.missing_since IS NOT NULL
   AND f.audio_stream_sha256 = sqlc.arg(audio_stream_sha256)
 LIMIT 2;

-- name: AdoptTrackPath :execrows
-- Re-points a missing row at the path its file turned up on, and clears the
-- mark. The caller's normal UpsertTrack then conflicts on file_path and updates
-- THIS row in place, so the track id survives and its likes, play history and
-- playlist memberships come with it.
--
-- `missing_since IS NOT NULL` again, this time as a race guard: two files can't
-- both adopt the same row, and :execrows reports 0 to whichever loses.
-- A removal's reason goes with the mark: the track has its file again.
UPDATE tracks
   SET file_path = sqlc.arg(file_path),
       missing_since = NULL,
       removed_reason = NULL,
       removed_by = NULL
 WHERE id = sqlc.arg(id)
   AND missing_since IS NOT NULL;

-- name: ListTrackPathsForReconcile :many
-- Every row's path + current missing mark, for the scanner's reconcile pass
--. Deliberately unfiltered and unpaged: reconcile has to compare the
-- WHOLE table against what the walk saw, and a filtered subset would let rows
-- outside it drift forever. Three narrow columns keep it cheap even on a
-- library of a few hundred thousand tracks.
SELECT id, file_path, missing_since FROM tracks;

-- name: MarkTracksMissing :execrows
-- Marks rows whose file the walk did not see. `missing_since IS NULL` in the
-- predicate makes this idempotent: a row already marked keeps its ORIGINAL
-- timestamp, so "how long has it been gone" survives repeated scans. Losing
-- that would make any age-based cleanup policy meaningless.
--
-- updated_at is deliberately NOT touched. It tracks content changes and gates
-- the scanner's mtime skip; moving it here would make a returning file look
-- newer than its own mtime and stop its tags being re-read.
UPDATE tracks
   SET missing_since = now()
 WHERE id = ANY(sqlc.arg(ids)::uuid[])
   AND missing_since IS NULL;

-- name: MarkTracksRemoved :execrows
-- Marks rows whose file an admin, or the duplicate resolver, removed on
-- purpose: missing, like a file the walk did not see, with the queue it was
-- removed from and who removed it (NULL for the resolver). The row keeps its
-- likes, plays and playlist places, and a good copy that lands later is
-- adopted or folded into it. A row already missing keeps the time it went.
UPDATE tracks
   SET missing_since = COALESCE(missing_since, now()),
       removed_reason = sqlc.arg(reason)::text,
       removed_by = sqlc.narg(removed_by)::uuid
 WHERE id = ANY(sqlc.arg(ids)::uuid[]);

-- name: ClearTrackMbids :exec
-- Forgets the recording MBID of rows whose file was another song's (the
-- duplicate resolver's wrong-slot removal). The MBID came from that file, so it
-- names the song kept elsewhere on the album, and missing-pair folding would
-- fold the emptied slot into it, so it would never be wanted back.
-- mbid_source goes with it (tracks_mbid_source_pair).
UPDATE tracks
   SET mbid = NULL, mbid_source = NULL
 WHERE id = ANY(sqlc.arg(ids)::uuid[]);

-- name: MarkTracksEmptied :exec
-- Stamps rows the duplicate resolver emptied, whose song the album holds no
-- other copy of, with the time they went missing (emptied_at): missing-pair
-- folding then waits for a copy fetched again.
UPDATE tracks
   SET emptied_at = missing_since
 WHERE id = ANY(sqlc.arg(ids)::uuid[])
   AND missing_since IS NOT NULL;

-- name: ClearTracksMissing :execrows
-- Clears the mark on rows whose file is back. Runs independently of the mtime
-- skip check, so a file that reappears unchanged is un-marked even though the
-- scanner skips re-reading its tags.
UPDATE tracks
   SET missing_since = NULL,
       removed_reason = NULL,
       removed_by = NULL
 WHERE id = ANY(sqlc.arg(ids)::uuid[])
   AND missing_since IS NOT NULL;

-- name: LockTracksForForget :many
-- Locks the tracks an admin asked to forget, for the forget's transaction,
-- and returns what it re-checks: every one must still exist and still be
-- missing. A track whose file came back since the page was read is playing
-- again and is not forgotten.
SELECT id, album_id, title, file_path, missing_since
  FROM tracks
 WHERE id = ANY(sqlc.arg(ids)::uuid[])
 ORDER BY id
   FOR UPDATE;

-- name: ListMissingTracks :many
-- The admin review surface for files the scan could not find.
--
-- Ordered by directory, then by the file's own position within its album,
-- because the unit an admin actually reasons about is a FOLDER: a reorganised
-- album, listed flat by timestamp, reads as dozens of unrelated decisions.
-- Grouping happens in the handler; the ordering here is what makes a group
-- contiguous, so a page boundary splits a directory at worst.
--
-- last_played_at is a correlated MAX rather than a join so a track with no
-- plays stays in the result with NULL. It is here because "gone six months,
-- never played" and "gone yesterday, played 200 times" deserve opposite
-- reactions, and an admin can't tell them apart from a path.
SELECT t.id,
       t.title,
       t.file_path,
       regexp_replace(t.file_path, '/[^/]*$', '') AS directory,
       t.missing_since,
       t.duration_ms,
       albums.id     AS album_id,
       albums.title  AS album_title,
       artists.id    AS artist_id,
       artists.name  AS artist_name,
       t.disc_number,
       t.track_number,
       t.mbid,
       albums.release_group_mbid,
       -- Why the track waits: the Collection queue its file was removed from,
       -- and who removed it. NULL reason means the scan found the file gone.
       t.removed_reason,
       remover.username AS removed_by_name,
       -- Cast is load-bearing: without it sqlc infers the correlated
       -- subquery as interface{} and the Go layer loses the timestamp type.
       (SELECT MAX(pe.started_at) FROM play_events pe WHERE pe.track_id = t.id)::timestamptz AS last_played_at
  FROM tracks t
  JOIN albums  ON albums.id  = t.album_id
  JOIN artists ON artists.id = t.artist_id
  LEFT JOIN users remover ON remover.id = t.removed_by
 WHERE t.missing_since IS NOT NULL
 ORDER BY directory, t.disc_number NULLS FIRST, t.track_number NULLS FIRST, t.title
 LIMIT sqlc.arg(page_limit) OFFSET sqlc.arg(page_offset);

-- name: CountMissingTracks :one
-- Total for the admin surface's badge and paging. Uses the same partial index
-- (tracks_missing_since_idx) as the list above.
SELECT COUNT(*) FROM tracks WHERE missing_since IS NOT NULL;

-- name: ListSuspectSourceTracks :many
-- The admin report of present tracks whose filename looks like a video rip
--: "(Official Video)", "[Audio]", "Visualizer" and the like.
--
-- pattern is built in Go (internal/api/admin_suspect_sources.go) from the
-- same marker list that labels each row, so the filter and the labels cannot
-- drift. It is matched against the basename only: a folder called "Reaction
-- Sessions" says nothing about how a file was sourced.
--
-- Ordered by directory, like ListMissingTracks, so the handler's fold gets
-- each folder as one contiguous run.
SELECT t.id,
       t.title,
       t.file_path,
       regexp_replace(t.file_path, '/[^/]*$', '') AS directory,
       t.duration_ms,
       t.disc_number,
       t.track_number,
       albums.id     AS album_id,
       albums.title  AS album_title,
       artists.id    AS artist_id,
       artists.name  AS artist_name,
       t.source_verdict,
       t.source_verdict_at
  FROM tracks t
  JOIN albums  ON albums.id  = t.album_id
  JOIN artists ON artists.id = t.artist_id
 WHERE t.missing_since IS NULL
   AND regexp_replace(t.file_path, '^.*/', '') ~* sqlc.arg(pattern)::text
 ORDER BY directory, t.disc_number NULLS FIRST, t.track_number NULLS FIRST, t.title
 LIMIT sqlc.arg(page_limit) OFFSET sqlc.arg(page_offset);

-- name: CountSuspectSourceTracks :one
-- Total for the report's paging; the same filter as the list above.
SELECT COUNT(*) FROM tracks t
 WHERE t.missing_since IS NULL
   AND regexp_replace(t.file_path, '^.*/', '') ~* sqlc.arg(pattern)::text;

-- name: FlagSuspectSourceTracks :execrows
-- Holds back present tracks whose basename carries a video-rip marker, the
-- same pattern the report lists. A track an admin called fine
-- keeps that verdict.
UPDATE tracks
   SET source_verdict = 'suspect', source_verdict_at = now()
 WHERE missing_since IS NULL
   AND source_verdict IS NULL
   AND regexp_replace(file_path, '^.*/', '') ~* sqlc.arg(pattern)::text;

-- name: ClearStaleSuspectSourceTracks :execrows
-- A held-back track whose name no longer carries a marker (renamed or
-- retagged) is released again.
UPDATE tracks
   SET source_verdict = NULL, source_verdict_at = NULL
 WHERE source_verdict = 'suspect'
   AND NOT regexp_replace(file_path, '^.*/', '') ~* sqlc.arg(pattern)::text;

-- name: SetTrackSourceVerdict :execrows
-- An admin's call on a flagged track: 'fine' lets it back into radio and
-- the mixes for good; 'suspect' holds it back again.
UPDATE tracks
   SET source_verdict = sqlc.arg(verdict)::text, source_verdict_at = now()
 WHERE id = sqlc.arg(id)
   AND source_verdict IS NOT NULL;

-- name: ListStillMissingTrackLabels :many
-- Which of the tracks a scan marked missing still are once it has adopted
-- moves and folded replacements: the ones worth telling an admin
-- about, by name. A quality upgrade folds into its replacement and drops out.
SELECT ar.name AS artist_name, t.title
  FROM tracks t
  JOIN artists ar ON ar.id = t.artist_id
 WHERE t.id = ANY(sqlc.arg(ids)::uuid[])
   AND t.missing_since IS NOT NULL
 ORDER BY ar.name, t.title;

-- name: ListTopTracksForArtistName :many
-- An artist's top songs for the Subsonic getTopSongs, which names the artist
-- rather than giving an id; the name matches regardless of case. "Top" is
-- this server's own listening: the songs played through most often (skips
-- not counted) by everyone on it, then the most liked. Songs nobody has
-- played or liked follow in album order, so an artist with no history still
-- has songs to play. Missing files and the listener's quarantined songs are
-- left out.
SELECT sqlc.embed(t)
FROM tracks t
JOIN artists ar ON ar.id = t.artist_id
JOIN albums  al ON al.id = t.album_id
LEFT JOIN LATERAL (
    SELECT count(*) AS plays FROM play_events pe
     WHERE pe.track_id = t.id AND pe.was_skipped = false
) p ON true
LEFT JOIN LATERAL (
    SELECT count(*) AS likes FROM general_likes gl WHERE gl.track_id = t.id
) l ON true
WHERE lower(ar.name) = lower(sqlc.arg(artist_name)::text)
  AND t.missing_since IS NULL
  AND NOT EXISTS (
      SELECT 1 FROM quarantine q
      WHERE q.user_id = sqlc.arg(user_id) AND q.track_id = t.id
  )
ORDER BY p.plays DESC, l.likes DESC,
         al.release_date NULLS LAST, al.sort_title, al.id,
         t.disc_number NULLS FIRST, t.track_number NULLS FIRST, t.id
LIMIT sqlc.arg(lim);

-- name: ListTracksByArtistAndTitle :many
-- Songs matching a title, and an artist when one is given, both regardless
-- of case, for the Subsonic getLyrics, which names the song rather than
-- giving an id. The artist matches the filing artist or the song's own
-- credit ("Low Tide Choir feat. Ruby Calloway").
SELECT sqlc.embed(t)
FROM tracks t
JOIN artists ar ON ar.id = t.artist_id
WHERE lower(t.title) = lower(sqlc.arg(title)::text)
  AND (sqlc.arg(artist_name)::text = ''
       OR lower(ar.name) = lower(sqlc.arg(artist_name)::text)
       OR lower(coalesce(t.artist_credit, '')) = lower(sqlc.arg(artist_name)::text))
  AND t.missing_since IS NULL
ORDER BY t.id
LIMIT 20;

-- name: CountPlayableTracks :one
-- The songs whose files are present, for the Subsonic getScanStatus count.
SELECT count(*) FROM tracks WHERE missing_since IS NULL;
