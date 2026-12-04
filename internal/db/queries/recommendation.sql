-- name: LoadRadioCandidates :many
-- Returns all tracks except the seed and any played by the user within
-- the last $3 hours, joined with the stats needed for scoring:
--   is_liked     — boolean from general_likes for this user
--   last_played_at — max(play_events.started_at) for this user/track
--   play_count   — count of play_events for this user/track
--   skip_count   — play_events where was_skipped=true
SELECT
    sqlc.embed(t),
    (l.user_id IS NOT NULL)::bool AS is_liked,
    pe.last_played_at::timestamptz AS last_played_at,
    pe.play_count,
    pe.skip_count,
    al.release_date AS release_date
FROM tracks t
JOIN albums al ON al.id = t.album_id
LEFT JOIN general_likes l ON l.user_id = $1 AND l.track_id = t.id
LEFT JOIN LATERAL (
    SELECT
        max(started_at) AS last_played_at,
        count(*) AS play_count,
        count(*) FILTER (WHERE was_skipped) AS skip_count
    FROM play_events
    WHERE user_id = $1 AND track_id = t.id
) pe ON true
WHERE t.id <> $2
  AND t.missing_since IS NULL   -- never offer a file that is gone
  AND NOT EXISTS (
    SELECT 1 FROM play_events
    WHERE user_id = $1 AND track_id = t.id
      AND started_at > now() - $3 * interval '1 hour'
  )
  AND NOT EXISTS (
    SELECT 1 FROM quarantine q
    WHERE q.user_id = $1 AND q.track_id = t.id
  );

-- name: LoadRadioCandidatesV2 :many
-- Similarity-driven candidate pool. 6-way UNION:
--   $1 user_id, $2 seed_track_id, $3 recently_played_hours,
--   $4 exclude (uuid[]), $5 lb_similar K, $6 similar_artists K,
--   $7 tag_overlap K, $8 likes_overlap K, $9 random_fill K,
--   $10 taste_overlap K (tracks by the user's top
--   positively-weighted taste-profile artists, so taste-relevant tracks
--   enter the pool even when the similarity/random arms miss them; scored
--   in Go via TasteMatch, so sim_score here is 0 pool-inclusion),
--   $11 coplay_artists K (tracks by artists co-played across the
--   instance with the seed's artist; source='user_cooccurrence'),
--   $12 order_seed (text) — see below.
--
-- $12 orders four arms by md5(id || seed), not random(). An arm whose LIMIT is
-- below the rows eligible for it returns a SUBSET, and with random() two
-- builds on the same day would draw different ones; the caller sorts by track
-- id before scoring, so only the subset matters.
--
-- md5(id || seed) keeps the intent — an arbitrary spread that changes when
-- the seed does — while making it reproducible for a given seed. The CALLER
-- decides what that means: system mixes pass a per-(user, day) string and get
-- the determinism they promise; radio passes a fresh value per request and
-- keeps varying, which is what a radio should do.
-- Returns same shape as LoadRadioCandidates plus similarity_score column.
--
-- sim_score BANDS keep the eligibility tiers in order. Similarity edges
-- are stored relative to the seed's best match, 0 to 1, so the arms are placed
-- in bands rather than compared raw:
--   tier 1  lb_similar                      0.5 + 0.5 × edge   (0.5, 1.0]
--   tier 2  similar_artists, coplay_artists 0.5 × edge         [0, 0.5]
--           tag_overlap                     0.5 × share of the seed's tags
--           likes_overlap                   0.3, flat
--   tier 3  taste_overlap, random_fill      0
-- Without the bands, the seed's weaker LB edges would fall below a shared
-- genre tag and the flat likes score, and the one arm that measures the seed
-- would lose to the ones that guess.

WITH
seed_artist AS (
    SELECT artist_id
    FROM tracks
    WHERE tracks.id = $2
),
seed_tags AS (
    SELECT trim(g) AS tag
    FROM tracks t
    LEFT JOIN LATERAL regexp_split_to_table(coalesce(t.genre, ''), '[;,]') AS g(tag) ON true
    WHERE t.id = $2 AND trim(g) <> ''
),
excluded_ids AS (
    SELECT unnest($4::uuid[]) AS id
    UNION ALL
    SELECT pe.track_id AS id
    FROM play_events pe
    WHERE pe.user_id = $1 AND pe.started_at > now() - $3 * interval '1 hour'
    UNION ALL
    SELECT q.track_id AS id
    FROM quarantine q
    WHERE q.user_id = $1
),
lb_similar AS (
    SELECT ts.track_b_id AS track_id, 0.5 + 0.5 * ts.score AS sim_score
    FROM track_similarity ts
    WHERE ts.track_a_id = $2
      AND ts.source = 'listenbrainz'
      AND ts.track_b_id NOT IN (SELECT id FROM excluded_ids)
    ORDER BY ts.score DESC
    LIMIT $5
),
similar_artists AS (
    -- Round-robin across the similar artists: each artist's first
    -- track, best-scoring artist first, then each one's second, and so on.
    -- Ordering by artist score alone would let the closest similar artist's
    -- catalogue fill the whole LIMIT.
    SELECT track_id, sim_score
    FROM (
        SELECT t.id AS track_id, asim.score * 0.5 AS sim_score, asim.score AS artist_score,
               row_number() OVER (PARTITION BY asim.artist_b_id
                                  ORDER BY md5(t.id::text || $12::text)) AS artist_turn
        FROM artist_similarity asim
        JOIN tracks t ON t.artist_id = asim.artist_b_id AND t.missing_since IS NULL
        JOIN seed_artist sa ON asim.artist_a_id = sa.artist_id
        WHERE asim.source = 'listenbrainz'
          AND t.id NOT IN (SELECT id FROM excluded_ids)
    ) ranked
    ORDER BY artist_turn, artist_score DESC, md5(track_id::text || $12::text)
    LIMIT $6
),
tag_overlap AS (
    SELECT t.id AS track_id,
           0.5 * (count(DISTINCT trim(g))::float8
                  / GREATEST((SELECT count(*) FROM seed_tags), 1)) AS sim_score
    FROM tracks t
    LEFT JOIN LATERAL regexp_split_to_table(coalesce(t.genre, ''), '[;,]') AS g_split(g) ON true
    WHERE trim(g_split.g) IN (SELECT tag FROM seed_tags)
      AND t.id NOT IN (SELECT id FROM excluded_ids)
      AND t.id <> $2
    GROUP BY t.id
    HAVING count(DISTINCT trim(g_split.g)) > 0
    -- md5 breaks the ties. A seed with one tag gives every track of that
    -- genre the same score, and with no tie-break the LIMIT would take
    -- whichever rows Postgres reached first: the same slice for every seed of
    -- the genre, and not one the order seed controls.
    ORDER BY sim_score DESC, md5(t.id::text || $12::text)
    LIMIT $7
),
likes_overlap AS (
    SELECT gl.track_id, 0.3::float8 AS sim_score
    FROM general_likes gl
    WHERE gl.user_id = $1
      AND gl.track_id NOT IN (SELECT id FROM excluded_ids)
      AND EXISTS (
          SELECT 1 FROM tracks t
          LEFT JOIN LATERAL regexp_split_to_table(coalesce(t.genre, ''), '[;,]') AS g_overlap(g) ON true
          WHERE t.id = gl.track_id
            AND trim(g_overlap.g) IN (SELECT tag FROM seed_tags)
      )
    ORDER BY md5(gl.track_id::text || $12::text)
    LIMIT $8
),
taste_overlap AS (
    -- Round-robin across the taste artists, as similar_artists is: each
    -- artist's first track, strongest artist first, then each one's second.
    -- Ordered by weight then track id, the strongest artist's catalogue would
    -- fill the whole arm with the same lowest-id tracks every time.
    SELECT track_id, sim_score
    FROM (
        SELECT t.id AS track_id, 0.0::float8 AS sim_score, tpa.weight,
               row_number() OVER (PARTITION BY tpa.artist_id
                                  ORDER BY md5(t.id::text || $12::text)) AS artist_turn
        FROM taste_profile_artists tpa
        JOIN tracks t ON t.artist_id = tpa.artist_id AND t.missing_since IS NULL
        WHERE tpa.user_id = $1
          AND tpa.weight > 0
          AND t.id NOT IN (SELECT id FROM excluded_ids)
          AND t.id <> $2
    ) ranked
    ORDER BY artist_turn, weight DESC, md5(track_id::text || $12::text)
    LIMIT $10
),
coplay_artists AS (
    -- Household co-play: tracks by artists co-played across the
    -- instance with the seed's artist (source='user_cooccurrence', built by
    -- the coplay worker). Mirrors similar_artists but from local co-occurrence
    -- instead of ListenBrainz; empty on single-user servers. Same 0.5 damp as
    -- similar_artists since it's artist-level.
    -- Round-robin across artists for the same reason as similar_artists.
    SELECT track_id, sim_score
    FROM (
        SELECT t.id AS track_id, asim.score * 0.5 AS sim_score, asim.score AS artist_score,
               row_number() OVER (PARTITION BY asim.artist_b_id
                                  ORDER BY md5(t.id::text || $12::text)) AS artist_turn
        FROM artist_similarity asim
        JOIN tracks t ON t.artist_id = asim.artist_b_id AND t.missing_since IS NULL
        JOIN seed_artist sa ON asim.artist_a_id = sa.artist_id
        WHERE asim.source = 'user_cooccurrence'
          AND t.id NOT IN (SELECT id FROM excluded_ids)
          AND t.id <> $2
    ) ranked
    ORDER BY artist_turn, artist_score DESC, md5(track_id::text || $12::text)
    LIMIT $11
),
random_fill AS (
    SELECT t.id AS track_id, 0.0::float8 AS sim_score
    FROM tracks t
    WHERE t.id NOT IN (SELECT id FROM excluded_ids)
      AND t.id <> $2
      AND t.id NOT IN (
          SELECT track_id FROM lb_similar
          UNION SELECT track_id FROM similar_artists
          UNION SELECT track_id FROM tag_overlap
          UNION SELECT track_id FROM likes_overlap
          UNION SELECT track_id FROM taste_overlap
          UNION SELECT track_id FROM coplay_artists
      )
    ORDER BY md5(t.id::text || $12::text)
    LIMIT $9
)
SELECT
    sqlc.embed(t),
    (l.user_id IS NOT NULL)::bool AS is_liked,
    pe.last_played_at::timestamptz AS last_played_at,
    pe.play_count,
    pe.skip_count,
    al.release_date AS release_date,
    COALESCE(max(u.sim_score), 0.0) AS similarity_score
FROM (
    SELECT track_id, sim_score FROM lb_similar
    UNION ALL SELECT track_id, sim_score FROM similar_artists
    UNION ALL SELECT track_id, sim_score FROM tag_overlap
    UNION ALL SELECT track_id, sim_score FROM likes_overlap
    UNION ALL SELECT track_id, sim_score FROM taste_overlap
    UNION ALL SELECT track_id, sim_score FROM coplay_artists
    UNION ALL SELECT track_id, sim_score FROM random_fill
) u
JOIN tracks t ON t.id = u.track_id AND t.missing_since IS NULL   -- never offer a file that is gone
JOIN albums al ON al.id = t.album_id
LEFT JOIN general_likes l ON l.user_id = $1 AND l.track_id = t.id
LEFT JOIN LATERAL (
    SELECT max(started_at) AS last_played_at,
           count(*) AS play_count,
           count(*) FILTER (WHERE was_skipped) AS skip_count
    FROM play_events
    WHERE user_id = $1 AND track_id = t.id
) pe ON true
GROUP BY t.id, t.title, t.album_id, t.artist_id, t.duration_ms, t.file_path,
         t.file_format, t.file_size, t.bitrate, t.track_number, t.disc_number,
         t.mbid, t.genre, t.added_at, t.updated_at,
         l.user_id, pe.last_played_at, pe.play_count, pe.skip_count,
         al.release_date;

-- name: ListArtistContextPlayCountsForUser :many
-- Per-artist completed-play counts split by whether each play falls in the
-- CURRENT context cell, in the user's local timezone. The cell is
-- daypart × weekday-type, optionally narrowed by device class: when
-- $2 (the current device) is '', the device dimension is ignored (time only,
-- for the daily mixes, which have no device);
-- when $2 is set (radio), a play only counts in the cell if its device_class
-- matches. Feeds the context-affinity scoring term. Skips excluded; a 365-day
-- window bounds cost. Daypart buckets: night [22,5) morning [5,12)
-- afternoon [12,17) evening [17,22). Weekend = ISO days 6–7 (Sat/Sun).
WITH tz AS (
    SELECT COALESCE(NULLIF(u.timezone, ''), 'UTC') AS zone
    FROM users u WHERE u.id = $1
),
now_cell AS (
    SELECT
        CASE
            WHEN EXTRACT(hour FROM now() AT TIME ZONE tz.zone) < 5  THEN 3
            WHEN EXTRACT(hour FROM now() AT TIME ZONE tz.zone) < 12 THEN 0
            WHEN EXTRACT(hour FROM now() AT TIME ZONE tz.zone) < 17 THEN 1
            WHEN EXTRACT(hour FROM now() AT TIME ZONE tz.zone) < 22 THEN 2
            ELSE 3
        END AS daypart,
        (EXTRACT(isodow FROM now() AT TIME ZONE tz.zone) >= 6) AS is_weekend
    FROM tz
),
plays AS (
    SELECT t.artist_id,
           pe.device_class,
           CASE
               WHEN EXTRACT(hour FROM pe.started_at AT TIME ZONE tz.zone) < 5  THEN 3
               WHEN EXTRACT(hour FROM pe.started_at AT TIME ZONE tz.zone) < 12 THEN 0
               WHEN EXTRACT(hour FROM pe.started_at AT TIME ZONE tz.zone) < 17 THEN 1
               WHEN EXTRACT(hour FROM pe.started_at AT TIME ZONE tz.zone) < 22 THEN 2
               ELSE 3
           END AS daypart,
           (EXTRACT(isodow FROM pe.started_at AT TIME ZONE tz.zone) >= 6) AS is_weekend
    FROM play_events pe
    JOIN tracks t ON t.id = pe.track_id
    CROSS JOIN tz
    WHERE pe.user_id = $1
      AND pe.was_skipped = false
      AND pe.started_at > now() - interval '365 days'
)
SELECT p.artist_id,
       count(*) AS total_plays,
       count(*) FILTER (
           WHERE p.daypart = (SELECT daypart FROM now_cell)
             AND p.is_weekend = (SELECT is_weekend FROM now_cell)
             AND ($2::text = '' OR p.device_class = $2::text)
       ) AS cell_plays
FROM plays p
GROUP BY p.artist_id;

-- name: GetLatestPlayDeviceClassForUser :one
-- The device_class of the user's most recent play, used as the
-- "current device" for radio context conditioning. NULL when the latest play
-- predates device capture or came from a client that didn't send one.
SELECT device_class
FROM play_events
WHERE user_id = $1
ORDER BY started_at DESC
LIMIT 1;

-- name: ListMostPlayedTracksForUser :many
-- Top-N tracks by completed-play count for the user. was_skipped
-- excludes skips so a user spamming next doesn't fabricate a top track.
-- Quarantined tracks (per-user soft-hide from M5b) are filtered out.
--
-- Aggregate play_events first (uses play_events_user_track_idx) and
-- join through tracks/albums/artists only for the survivors. Earlier
-- shape did the join across every play_event row before grouping —
-- O(plays) instead of O(distinct tracks).
WITH plays AS (
    SELECT track_id, count(*) AS cnt
    FROM play_events
    WHERE user_id = $1 AND was_skipped = false
    GROUP BY track_id
)
SELECT sqlc.embed(t),
       albums.title AS album_title,
       artists.name AS artist_name
FROM plays p
JOIN tracks t   ON t.id = p.track_id
JOIN albums     ON albums.id  = t.album_id
JOIN artists    ON artists.id = t.artist_id
WHERE t.missing_since IS NULL   -- never offer a file that is gone
  AND NOT EXISTS (
    SELECT 1 FROM quarantine q
    WHERE q.user_id = $1 AND q.track_id = t.id
)
ORDER BY p.cnt DESC, t.id
LIMIT $2;

-- name: ListMostPlayedTracksForArtist :many
-- Top tracks for one artist by this user's completed-play count (skips
-- excluded, quarantine filtered). Same projection as
-- ListMostPlayedTracksForUser plus an artist_id filter, so the handler
-- reuses trackRefFrom(row.Track, row.AlbumTitle, row.ArtistName).
WITH plays AS (
    SELECT track_id, count(*) AS cnt
    FROM play_events
    WHERE user_id = sqlc.arg(user_id) AND was_skipped = false
    GROUP BY track_id
)
SELECT sqlc.embed(t),
       albums.title AS album_title,
       artists.name AS artist_name
FROM plays p
JOIN tracks t   ON t.id = p.track_id
JOIN albums     ON albums.id  = t.album_id
JOIN artists    ON artists.id = t.artist_id
WHERE t.artist_id = sqlc.arg(artist_id)
  AND t.missing_since IS NULL   -- never offer a file that is gone
  AND NOT EXISTS (
      SELECT 1 FROM quarantine q
      WHERE q.user_id = sqlc.arg(user_id) AND q.track_id = t.id
  )
ORDER BY p.cnt DESC, t.id
LIMIT sqlc.arg(result_limit);

-- name: ListLastPlayedArtistsForUser :many
-- Artists ranked by max(play_events.started_at) for the user, with
-- a derived cover_album_id via a representative-album lateral join (most
-- recent album that has cover_art_path set). album_count joined for the
-- ArtistRef wire shape.
--
-- Earlier shape iterated `FROM artists a` and ran a LATERAL play_events
-- subquery per artist — O(total_artists) plan even for users with a
-- handful of plays. New shape aggregates the user's plays by artist
-- via the play_events → tracks join up front (uses
-- play_events_user_track_idx + tracks pkey lookups), then attaches
-- the artist row and lateral cover/count subqueries only for the
-- artists that actually appear. Distinct-artists set is small for a
-- typical user, so cost is bounded by play history not library size.
WITH user_plays AS (
    SELECT t.artist_id, max(pe.started_at) AS last_started
    FROM play_events pe
    JOIN tracks t ON t.id = pe.track_id
    WHERE pe.user_id = $1
    GROUP BY t.artist_id
)
SELECT sqlc.embed(a),
       cov.id AS cover_album_id,
       cnt.album_count::bigint AS album_count,
       up.last_started::timestamptz AS last_played_at
FROM user_plays up
JOIN artists a ON a.id = up.artist_id
LEFT JOIN LATERAL (
    SELECT id FROM albums
    WHERE artist_id = a.id AND cover_art_path IS NOT NULL
    ORDER BY created_at DESC LIMIT 1
) cov ON true
LEFT JOIN LATERAL (
    SELECT count(*) AS album_count
    FROM albums WHERE artist_id = a.id
) cnt ON true
ORDER BY up.last_started DESC, a.id
LIMIT $2;

-- name: ListRediscoverAlbumsForUser :many
-- Albums eligible for Rediscover via either signal:
--   (a) explicit album-like (general_likes_albums) liked >30 days ago, OR
--   (b) >=2 liked tracks from the album (general_likes), where the
--       earliest such track-like is >30 days ago.
-- AND not played in the last 14 days. The HAVING epoch sentinel keeps
-- albums with NO play history eligible (treated as last-played in 1970).
-- Ordering is daily-stable random (md5 of album+user+date hashes),
-- so the row rotates at midnight local without re-running per request.
-- Final cap + diversity + cross-section dedup land in the Go layer
-- (internal/recommendation/home.go).
WITH liked_signal AS (
    -- Path (a): explicit album-likes >30 days old.
    SELECT al.id AS album_id, gla.liked_at AS like_at
    FROM general_likes_albums gla
    JOIN albums al ON al.id = gla.album_id
    WHERE gla.user_id = $1
      AND gla.liked_at < now() - interval '30 days'
    UNION ALL
    -- Path (b): >=2 liked tracks per album, earliest like >30 days old.
    SELECT t.album_id, MIN(gl.liked_at) AS like_at
    FROM general_likes gl
    JOIN tracks t ON t.id = gl.track_id
    WHERE gl.user_id = $1
    GROUP BY t.album_id
    HAVING COUNT(*) >= 2
       AND MIN(gl.liked_at) < now() - interval '30 days'
),
eligible AS (
    SELECT ls.album_id,
           MIN(ls.like_at) AS like_at,
           max(pe.started_at) AS last_played
    FROM liked_signal ls
    LEFT JOIN tracks t       ON t.album_id = ls.album_id
    LEFT JOIN play_events pe ON pe.track_id = t.id AND pe.user_id = $1
    GROUP BY ls.album_id
    HAVING COALESCE(max(pe.started_at), '1970-01-01'::timestamptz)
           < now() - interval '14 days'
)
SELECT sqlc.embed(albums), artists.name AS artist_name
FROM eligible e
JOIN albums  ON albums.id = e.album_id
JOIN artists ON artists.id = albums.artist_id
ORDER BY md5(albums.id::text || current_date::text)
LIMIT $2;

-- name: ListRediscoverAlbumsFallbackForUser :many
-- Daily-stable random sample of liked albums for the user. The Go
-- service uses this to top up the rediscover row when the primary
-- eligibility query returns fewer than the inner limit. Same daily
-- hash ordering as the primary so the fallback rows stay stable
-- through the day instead of reshuffling on every refresh. Hash
-- omits user_id so sqlc can keep the user_id parameter UUID-typed
-- (a $1::text cast would force the param to string); eligibility
-- already differs per user, so output sets differ regardless.
SELECT sqlc.embed(albums), artists.name AS artist_name
FROM general_likes_albums gla
JOIN albums  ON albums.id = gla.album_id
JOIN artists ON artists.id = albums.artist_id
WHERE gla.user_id = $1
ORDER BY md5(albums.id::text || current_date::text)
LIMIT $2;

-- name: ListRediscoverArtistsForUser :many
-- Artists eligible for Rediscover via either signal:
--   (a) explicit artist-like (general_likes_artists) liked >30 days ago, OR
--   (b) >=3 liked tracks from the artist (general_likes), where the
--       earliest such track-like is >30 days ago.
-- AND none of their tracks played in the last 14 days. Higher track
-- threshold than the album path (3 vs 2) because artists span many
-- releases, so the bar is higher to avoid surfacing one-hit-wonder
-- affinities. Ordering is daily-stable random (md5 of artist+user+date
-- hashes). cover_album_id derived from a representative album (most
-- recently created album with cover_art_path set).
WITH liked_signal AS (
    SELECT a.id AS artist_id, gla.liked_at AS like_at
    FROM general_likes_artists gla
    JOIN artists a ON a.id = gla.artist_id
    WHERE gla.user_id = $1
      AND gla.liked_at < now() - interval '30 days'
    UNION ALL
    SELECT t.artist_id, MIN(gl.liked_at) AS like_at
    FROM general_likes gl
    JOIN tracks t ON t.id = gl.track_id
    WHERE gl.user_id = $1
    GROUP BY t.artist_id
    HAVING COUNT(*) >= 3
       AND MIN(gl.liked_at) < now() - interval '30 days'
),
eligible AS (
    SELECT ls.artist_id,
           MIN(ls.like_at) AS like_at,
           max(pe.started_at) AS last_played
    FROM liked_signal ls
    LEFT JOIN tracks t       ON t.artist_id = ls.artist_id
    LEFT JOIN play_events pe ON pe.track_id = t.id AND pe.user_id = $1
    GROUP BY ls.artist_id
    HAVING COALESCE(max(pe.started_at), '1970-01-01'::timestamptz)
           < now() - interval '14 days'
)
SELECT sqlc.embed(artists),
       cov.id AS cover_album_id,
       cnt.album_count::bigint AS album_count
FROM eligible e
JOIN artists ON artists.id = e.artist_id
LEFT JOIN LATERAL (
    SELECT id FROM albums
    WHERE artist_id = artists.id AND cover_art_path IS NOT NULL
    ORDER BY created_at DESC LIMIT 1
) cov ON true
LEFT JOIN LATERAL (
    SELECT count(*) AS album_count
    FROM albums WHERE artist_id = artists.id
) cnt ON true
ORDER BY md5(artists.id::text || current_date::text)
LIMIT $2;

-- name: ListRediscoverArtistsFallbackForUser :many
-- Daily-stable random sample of liked artists, paired with the Go
-- top-up logic in HomeData when the primary eligibility query returns
-- fewer than the inner limit. Daily hash ordering matches the primary
-- (omitting user_id from the hash for the same sqlc-typing reason).
SELECT sqlc.embed(artists),
       cov.id AS cover_album_id,
       cnt.album_count::bigint AS album_count
FROM general_likes_artists gla
JOIN artists ON artists.id = gla.artist_id
LEFT JOIN LATERAL (
    SELECT id FROM albums
    WHERE artist_id = artists.id AND cover_art_path IS NOT NULL
    ORDER BY created_at DESC LIMIT 1
) cov ON true
LEFT JOIN LATERAL (
    SELECT count(*) AS album_count
    FROM albums WHERE artist_id = artists.id
) cnt ON true
WHERE gla.user_id = $1
ORDER BY md5(artists.id::text || current_date::text)
LIMIT $2;
