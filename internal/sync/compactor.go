// Periodic compactor for the library_changes log. Every mutation in the
// library writes one row, so the log grows without bound unless trimmed. This
// worker trims it daily, keeping each entity's latest row:
//
//   - A row a newer row for the same entity has superseded goes at once. An
//     app reading from any cursor still meets the newer row.
//   - A delete goes once it is CompactorRetention old. An app that has not
//     synced for that long misses it, and keeps the removed entity until it
//     asks the server for it and gets 404.
//   - The latest upsert of an entity that still exists stays, however old. An
//     app syncing from 0 (a fresh install, or a reset) builds its whole
//     library from the log, so it must hold every artist, album and track.
//     Those rows keep their old ids, below deletes dropped since, so a cursor
//     below a dropped delete is an ordinary cursor and reads on.

package sync

import (
	"context"
	"fmt"
	"log/slog"
	"time"

	"github.com/jackc/pgx/v5/pgtype"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
	"github.com/Fabled-Sword/minstrel/internal/periodic"
)

// CompactorRetention is how long a delete stays in the log. An app that
// checks in at least once in that window never misses one. Mutable for tests.
var CompactorRetention = 30 * 24 * time.Hour

// CompactorInterval is how often the worker checks. Daily is enough —
// the table grows on the order of a few thousand rows/day for an
// active library, well below a size where intra-day trimming matters.
var CompactorInterval = 24 * time.Hour

// Compactor is a background worker that trims the library_changes log down
// to each entity's latest change.
type Compactor struct {
	pool     *pgxpool.Pool
	logger   *slog.Logger
	interval time.Duration
}

// NewCompactor builds a compactor with production defaults.
func NewCompactor(pool *pgxpool.Pool, logger *slog.Logger) *Compactor {
	return &Compactor{
		pool:     pool,
		logger:   logger,
		interval: CompactorInterval,
	}
}

// Run blocks until ctx is cancelled, ticking every c.interval.
// Fires one tick immediately on startup so a long-running process
// that hasn't been compacted in a while catches up.
func (c *Compactor) Run(ctx context.Context) {
	periodic.Run(ctx, c.logger, "library changes compactor", c.interval, c.tickOnce)
}

// tickOnce trims the log once and logs what went. Errors are logged at WARN;
// the loop never stops on a transient DB failure.
func (c *Compactor) tickOnce(ctx context.Context) {
	if err := Compact(ctx, c.pool, time.Now().Add(-CompactorRetention), c.logger); err != nil {
		c.logger.Warn("library_changes compactor: trim failed", "err", err)
	}
}

// Compact drops every superseded row, then every delete older than cutoff.
func Compact(ctx context.Context, db dbq.DBTX, cutoff time.Time, logger *slog.Logger) error {
	q := dbq.New(db)
	superseded, err := q.DeleteSupersededLibraryChanges(ctx)
	if err != nil {
		return fmt.Errorf("drop superseded changes: %w", err)
	}
	deletes, err := q.DeleteOldLibraryDeletes(ctx, pgtype.Timestamptz{Time: cutoff, Valid: true})
	if err != nil {
		return fmt.Errorf("drop old deletes: %w", err)
	}
	if superseded > 0 || deletes > 0 {
		logger.Info("library_changes compactor: trimmed rows",
			"superseded", superseded, "old_deletes", deletes, "deletes_older_than", CompactorRetention)
	}
	return nil
}
