package api

import (
	"context"
	"errors"
	"net/http"

	"github.com/go-chi/chi/v5"
	"github.com/jackc/pgx/v5"

	"github.com/Fabled-Sword/minstrel/internal/apierror"
	"github.com/Fabled-Sword/minstrel/internal/coverart"
	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
	"github.com/Fabled-Sword/minstrel/internal/periodic"
)

type adminCoverRefetchResp struct {
	AlbumID        string  `json:"album_id"`
	CoverArtPath   *string `json:"cover_art_path"`
	CoverArtSource *string `json:"cover_art_source"`
}

// handleAdminAlbumRefetchCover implements POST
// /api/admin/albums/{id}/cover/refetch. Synchronously clears + re-runs the
// enricher for one album.
func (h *handlers) handleAdminAlbumRefetchCover(w http.ResponseWriter, r *http.Request) {
	albumID, ok := parseUUID(chi.URLParam(r, "id"))
	if !ok {
		writeErr(w, apierror.BadRequest("bad_request", "invalid album id"))
		return
	}
	if err := h.coverart.RetryAlbum(r.Context(), albumID); err != nil {
		if errors.Is(err, coverart.ErrNotFound) || errors.Is(err, pgx.ErrNoRows) {
			writeErr(w, &apierror.Error{Status: http.StatusNotFound, Code: "not_found", Message: "album not found"})
			return
		}
		writeErrWithLog(w, h.logger, "admin: cover refetch failed", apierror.InternalMsg("refetch failed", err))
		return
	}
	row, err := dbq.New(h.pool).GetAlbumWithFirstTrackPath(r.Context(), albumID)
	if err != nil {
		writeErrWithLog(w, h.logger, "admin: post-refetch read failed", apierror.InternalMsg("read failed", err))
		return
	}
	writeJSON(w, http.StatusOK, adminCoverRefetchResp{
		AlbumID:        uuidToString(albumID),
		CoverArtPath:   row.CoverArtPath,
		CoverArtSource: row.CoverArtSource,
	})
}

type adminBulkRefetchResp struct {
	Started bool `json:"started"`
}

// handleAdminBulkRefetchCovers implements POST
// /api/admin/covers/refetch-missing. Returns immediately; the drain runs
// UNBOUNDED in a background goroutine (remote providers pace themselves, local
// sources run at disk speed). The count is unknowable synchronously, so the
// response just acknowledges the drain started.
func (h *handlers) handleAdminBulkRefetchCovers(w http.ResponseWriter, _ *http.Request) {
	go periodic.Safe(context.Background(), h.logger, "bulk cover refetch", func(ctx context.Context) {
		if _, err := h.coverart.EnrichRetryMissing(ctx, -1); err != nil {
			h.logger.Warn("admin: bulk cover refetch failed", "err", err)
		}
	})
	writeJSON(w, http.StatusOK, adminBulkRefetchResp{Started: true})
}
