package api

import (
	"context"
	"errors"
	"log/slog"
	"net/http"

	"github.com/go-chi/chi/v5"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgtype"

	"github.com/Fabled-Sword/minstrel/internal/apierror"
	"github.com/Fabled-Sword/minstrel/internal/db"
	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
)

// resolveByID parses paramKey as a UUID, fetches the row via fetch, and
// returns the row. An id that isn't a UUID, and pgx.ErrNoRows, both return
// NotFound with code "<notFoundCode>_not_found". Any other fetch error is
// logged and returned as a 500 "lookup failed".
//
// Generic over T because dbq getters return concrete dbq row types.
func resolveByID[T any](
	r *http.Request,
	logger *slog.Logger,
	paramKey string,
	fetch func(context.Context, pgtype.UUID) (T, error),
	notFoundCode string,
) (T, *apierror.Error) {
	var zero T
	raw := chi.URLParam(r, paramKey)
	id, ok := db.ParseUUID(raw)
	if !ok {
		// An id that isn't a UUID names nothing: the same 404 as an unknown one.
		return zero, apierror.NotFound(notFoundCode)
	}
	row, err := fetch(r.Context(), id)
	if err != nil {
		if errors.Is(err, pgx.ErrNoRows) {
			return zero, apierror.NotFound(notFoundCode)
		}
		if logger != nil {
			logger.Error("api: look up by id", "what", notFoundCode, "err", err)
		}
		return zero, apierror.InternalMsg("lookup failed", err)
	}
	return row, nil
}

// trackExists answers 404 when trackID, taken from a request body, names no
// track, and 500 when the lookup fails; it reports whether the handler can
// go on. An id in the URL goes through resolveByID instead, whose 404 carries
// the "track_not_found" code.
func (h *handlers) trackExists(w http.ResponseWriter, r *http.Request, trackID pgtype.UUID) bool {
	_, err := dbq.New(h.pool).GetTrackByID(r.Context(), trackID)
	switch {
	case err == nil:
		return true
	case errors.Is(err, pgx.ErrNoRows):
		writeErr(w, &apierror.Error{Status: http.StatusNotFound, Code: "not_found", Message: "track not found"})
	default:
		h.logger.Error("api: look up track", "path", r.URL.Path, "err", err)
		writeErr(w, apierror.InternalMsg("lookup failed", err))
	}
	return false
}
