package api

import (
	"encoding/json"
	"log/slog"
	"math"
	"net/http"
	"strconv"
	"time"

	"github.com/Fabled-Sword/minstrel/internal/apierror"
)

// writeErr answers err in the one /api error envelope (apierror.Body). If err
// is or wraps *apierror.Error, its Status/Code/Message drive the response;
// otherwise it's a 500 server_error.
func writeErr(w http.ResponseWriter, err error) {
	apierror.Write(w, err)
}

// writeRateLimited answers 429 with Retry-After in whole seconds, rounded
// up so a client that honours it never arrives a moment early.
func writeRateLimited(w http.ResponseWriter, wait time.Duration) {
	secs := int(math.Ceil(wait.Seconds()))
	if secs < 1 {
		secs = 1
	}
	w.Header().Set("Retry-After", strconv.Itoa(secs))
	writeErr(w, apierror.TooManyRequests("rate_limited", "too many attempts; try again later"))
}

// writeErrWithLog logs the error at Error level and writes the response.
// Use for 500-class errors whose cause belongs in the logs.
func writeErrWithLog(w http.ResponseWriter, logger *slog.Logger, msg string, err error) {
	if logger != nil {
		logger.Error(msg, "err", err)
	}
	writeErr(w, err)
}

// writeJSON emits a 2xx response with the given body JSON-encoded. Mirrors
// writeErr's shape so handlers have one shape for success and one for
// failure.
func writeJSON(w http.ResponseWriter, status int, body any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(body)
}
