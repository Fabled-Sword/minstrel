package api

import (
	"encoding/json"
	"net/http"

	"github.com/Fabled-Sword/minstrel/internal/apierror"
	"github.com/Fabled-Sword/minstrel/internal/lookups"
)

// lookupSettingsBody is the wire shape for GET and PUT
// /api/admin/lookup-settings: the switches for the outside lookups no
// metadata source covers.
type lookupSettingsBody struct {
	ListenBrainzSimilarity bool `json:"listenbrainz_similarity"`
	MusicBrainzTrackLists  bool `json:"musicbrainz_track_lists"`
}

func lookupSettingsBodyOf(s lookups.Settings) lookupSettingsBody {
	return lookupSettingsBody{
		ListenBrainzSimilarity: s.ListenBrainzSimilarity,
		MusicBrainzTrackLists:  s.MusicBrainzTrackLists,
	}
}

// handleGetLookupSettings implements GET /api/admin/lookup-settings.
func (h *handlers) handleGetLookupSettings(w http.ResponseWriter, _ *http.Request) {
	writeJSON(w, http.StatusOK, lookupSettingsBodyOf(h.lookupSettings.Get()))
}

// handleUpdateLookupSettings implements PUT /api/admin/lookup-settings. A
// whole-row write: a switch the body leaves out is saved as off.
func (h *handlers) handleUpdateLookupSettings(w http.ResponseWriter, r *http.Request) {
	var req lookupSettingsBody
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		writeErr(w, apierror.BadRequest("invalid_body", "malformed JSON"))
		return
	}
	saved, err := h.lookupSettings.Set(r.Context(), lookups.Settings{
		ListenBrainzSimilarity: req.ListenBrainzSimilarity,
		MusicBrainzTrackLists:  req.MusicBrainzTrackLists,
	})
	if err != nil {
		writeErrWithLog(w, h.logger, "admin lookup settings: update failed", apierror.Internal(err))
		return
	}
	writeJSON(w, http.StatusOK, lookupSettingsBodyOf(saved))
}
