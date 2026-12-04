-- name: GetPlayQueue :one
SELECT * FROM play_queues WHERE user_id = $1;

-- name: SavePlayQueue :exec
-- Replaces the user's saved queue.
INSERT INTO play_queues (user_id, track_ids, current_track_id, position_ms, changed_at, changed_by)
VALUES (sqlc.arg(user_id), sqlc.arg(track_ids)::uuid[], sqlc.narg(current_track_id), sqlc.arg(position_ms), now(), sqlc.arg(changed_by))
ON CONFLICT (user_id) DO UPDATE
   SET track_ids        = EXCLUDED.track_ids,
       current_track_id = EXCLUDED.current_track_id,
       position_ms      = EXCLUDED.position_ms,
       changed_at       = EXCLUDED.changed_at,
       changed_by       = EXCLUDED.changed_by;

-- name: DeletePlayQueue :exec
DELETE FROM play_queues WHERE user_id = $1;
