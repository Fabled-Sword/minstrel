package library

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/Fabled-Sword/minstrel/internal/coverart"
	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
	"github.com/Fabled-Sword/minstrel/internal/periodic"
)

// StuckScanThreshold is the age past which an in-flight scan_runs row is
// reaped on the next TryStartScan attempt. Real scans on realistic libraries
// finish well within this; the threshold is set far above legitimate scan
// duration so a normally-running scan is never reaped accidentally.
const StuckScanThreshold = 1 * time.Hour

// RecoverScanRuns closes the scan runs a stopped server left unfinished. It
// runs once at startup, before the first scan: none can be running yet.
func RecoverScanRuns(ctx context.Context, pool *pgxpool.Pool, logger *slog.Logger) {
	n, err := dbq.New(pool).FailUnfinishedScanRuns(ctx)
	if err != nil {
		logger.Warn("scan: recover unfinished runs", "err", err)
		return
	}
	if n > 0 {
		logger.Warn("scan: a run was cut off by the last shutdown", "runs", n)
	}
}

// scanRunning reports whether a library scan is running now: an unfinished
// run that started within StuckScanThreshold. An older unfinished run is a
// dead one, and doesn't hold anything up.
func scanRunning(ctx context.Context, q *dbq.Queries) (bool, error) {
	run, err := q.GetInFlightScanRun(ctx)
	if errors.Is(err, pgx.ErrNoRows) {
		return false, nil
	}
	if err != nil {
		return false, err
	}
	return time.Since(run.StartedAt.Time) <= StuckScanThreshold, nil
}

// TryStartScan attempts to start a new scan, with built-in handling for
// stuck/stale in-flight rows.
//
// Behavior:
//   - No in-flight row → starts RunScan in a detached goroutine; returns (true, nil, nil).
//   - In-flight row, started_at > StuckScanThreshold ago → reaps via FinishScanRun
//     with error_message="reaped (stale)", then starts new scan; returns (true, nil, nil).
//   - In-flight row, started_at within threshold → returns (false, &row, nil); caller
//     decides what to do (HTTP handler returns 409; scheduler logs skip).
//   - DB error during the in-flight check or reap → returns (false, nil, err).
func TryStartScan(ctx context.Context, pool *pgxpool.Pool,
	scanner *Scanner, enricher *coverart.Enricher,
	logger *slog.Logger, cfg RunScanConfig,
) (started bool, existing *dbq.GetInFlightScanRunRow, err error) {
	q := dbq.New(pool)
	row, qerr := q.GetInFlightScanRun(ctx)
	if qerr == nil {
		// Found an in-flight row. Reap if stale, else skip.
		age := time.Since(row.StartedAt.Time)
		if age <= StuckScanThreshold {
			return false, &row, nil
		}
		logger.Warn("reaping stale in-flight scan",
			"id", row.ID, "started_at", row.StartedAt.Time, "age", age)
		if rerr := q.FinishScanRun(ctx, dbq.FinishScanRunParams{
			ID:      row.ID,
			Column2: "reaped (stale)",
		}); rerr != nil {
			return false, nil, fmt.Errorf("reap stale scan: %w", rerr)
		}
		// Fall through to start a new scan.
	} else if !errors.Is(qerr, pgx.ErrNoRows) {
		return false, nil, fmt.Errorf("in-flight check: %w", qerr)
	}

	// No in-flight (or just reaped). Start RunScan detached.
	go periodic.Safe(ctx, logger, "scan run", func(ctx context.Context) {
		if _, runErr := RunScan(ctx, pool, scanner, enricher, logger, cfg); runErr != nil {
			logger.Warn("scan run failed", "err", runErr)
		}
	})
	return true, nil, nil
}
