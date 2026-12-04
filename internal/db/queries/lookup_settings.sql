-- name: GetLookupSettings :one
SELECT * FROM lookup_settings WHERE id = true;

-- name: UpdateLookupSettings :one
UPDATE lookup_settings
   SET listenbrainz_similarity = sqlc.arg(listenbrainz_similarity),
       musicbrainz_track_lists = sqlc.arg(musicbrainz_track_lists),
       updated_at              = now()
 WHERE id = true
RETURNING *;
