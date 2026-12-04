package tags

import (
	"context"
	"log/slog"
	"time"

	"github.com/Fabled-Sword/minstrel/internal/periodic"
)

// Worker periodically drains tracks needing tag enrichment. Unlike cover
// art (threaded through the file-scan chain because it needs track file
// paths), tag enrichment only needs data already in the DB — recording
// MBID / artist / title — so it runs as a standalone background worker,
// mirroring the ListenBrainz similarity worker. Rate limiting lives in the
// providers' httpClients, so a tick just drains a bounded batch and the
// external APIs pace themselves.
type Worker struct {
	enricher *Enricher
	logger   *slog.Logger
	tick     time.Duration
	batch    int
}

// NewWorker constructs a worker with production defaults: an initial drain
// shortly after boot, then every 30 minutes, up to 200 tracks per tick.
// MusicBrainz's 1 req/s ceiling is the real throttle, so the batch size
// mainly bounds how long one tick runs, not the request rate.
func NewWorker(enricher *Enricher, logger *slog.Logger) *Worker {
	return &Worker{
		enricher: enricher,
		logger:   logger,
		tick:     30 * time.Minute,
		batch:    200,
	}
}

// Run blocks until ctx is cancelled: an initial drain, then every w.tick.
func (w *Worker) Run(ctx context.Context) {
	periodic.Run(ctx, w.logger, "tags", w.tick, w.tickOnce)
}

// tickOnce drains one bounded batch. EnrichTrackBatch already logs a
// category breakdown, so this only surfaces a fatal batch error.
func (w *Worker) tickOnce(ctx context.Context) {
	if _, _, _, err := w.enricher.EnrichTrackBatch(ctx, w.batch, nil); err != nil {
		if ctx.Err() == nil {
			w.logger.Error("tags: enrichment tick failed", "err", err)
		}
	}
}
