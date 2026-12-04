package sync_test

import (
	"context"
	"testing"

	"github.com/stretchr/testify/require"

	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
	"github.com/Fabled-Sword/minstrel/internal/dbtest"
	"github.com/Fabled-Sword/minstrel/internal/sync"
)

func TestLogChange_WritesRowInTx(t *testing.T) {
	pool := dbtest.Pool(t)
	ctx := context.Background()

	tx, err := pool.Begin(ctx)
	require.NoError(t, err)
	defer func() { _ = tx.Rollback(ctx) }()

	require.NoError(t, sync.LogChange(ctx, tx, sync.EntityArtist, "artist-123", sync.OpUpsert))
	require.NoError(t, tx.Commit(ctx))

	q := dbq.New(pool)
	rows, err := q.GetLibraryChangesSince(ctx, dbq.GetLibraryChangesSinceParams{ID: 0, Limit: 10})
	require.NoError(t, err)
	require.NotEmpty(t, rows)
	last := rows[len(rows)-1]
	require.Equal(t, "artist", last.EntityType)
	require.Equal(t, "artist-123", last.EntityID)
	require.Equal(t, "upsert", last.Op)
}

func TestLogChange_RollbackDoesNotPersist(t *testing.T) {
	pool := dbtest.Pool(t)
	ctx := context.Background()

	q := dbq.New(pool)
	cursorBefore, err := q.GetMaxLibraryChangeCursor(ctx)
	require.NoError(t, err)

	tx, err := pool.Begin(ctx)
	require.NoError(t, err)
	require.NoError(t, sync.LogChange(ctx, tx, sync.EntityAlbum, "album-456", sync.OpDelete))
	require.NoError(t, tx.Rollback(ctx))

	cursorAfter, err := q.GetMaxLibraryChangeCursor(ctx)
	require.NoError(t, err)
	require.Equal(t, cursorBefore, cursorAfter, "rollback must not advance cursor")
}
