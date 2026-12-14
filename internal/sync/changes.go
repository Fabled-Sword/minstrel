package sync

import (
	"context"
	"fmt"

	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
)

// LogChange writes a row to library_changes via the supplied DBTX. dbq.DBTX
// is satisfied by both *pgxpool.Pool and pgx.Tx, so callers can opt into
// transactional safety where they already hold a tx, or pool-bind for
// best-effort logging when no tx is available.
//
// Callers SHOULD pass a tx that owns the underlying mutation — the change
// row and the mutation then commit or roll back together. When pool-bound,
// the scanner-style "log after success" pattern keeps the log consistent
// with reality at the cost of a tiny race window: if the LogChange call
// itself fails after the mutation succeeded, that mutation won't appear in
// the change log until the entity is touched again.
//
// entityID is the row's UUID as text, as pgtype.UUID.String() writes it.
func LogChange(ctx context.Context, dbtx dbq.DBTX, entityType EntityType, entityID string, op Op) error {
	q := dbq.New(dbtx)
	if err := q.InsertLibraryChange(ctx, dbq.InsertLibraryChangeParams{
		EntityType: string(entityType),
		EntityID:   entityID,
		Op:         string(op),
	}); err != nil {
		return fmt.Errorf("sync.LogChange(%s, %s, %s): %w", entityType, entityID, op, err)
	}
	return nil
}

// LogChanges is LogChange for a set of entities of one type sharing one op.
//
// Exists because the scan's reconcile pass can mark a large part of a library
// missing in a single sweep, and a per-row loop there would be thousands of
// round-trips inside an operation that is already slow. Every
// other caller mutates one entity and should keep using LogChange.
//
// A no-op on an empty set, so callers don't have to guard.
func LogChanges(ctx context.Context, dbtx dbq.DBTX, entityType EntityType, entityIDs []string, op Op) error {
	if len(entityIDs) == 0 {
		return nil
	}
	q := dbq.New(dbtx)
	if err := q.InsertLibraryChanges(ctx, dbq.InsertLibraryChangesParams{
		EntityType: string(entityType),
		EntityIds:  entityIDs,
		Op:         string(op),
	}); err != nil {
		return fmt.Errorf("sync.LogChanges(%s, %d ids, %s): %w", entityType, len(entityIDs), op, err)
	}
	return nil
}
