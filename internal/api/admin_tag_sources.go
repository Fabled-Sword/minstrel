package api

import (
	"net/http"

	"github.com/Fabled-Sword/minstrel/internal/apierror"
)

// The tag-sources admin card: the shared provider-source handlers
// (admin_provider_sources.go) over the tag settings.

// handleListTagSources implements GET /api/admin/tag-sources.
func (h *handlers) handleListTagSources(w http.ResponseWriter, _ *http.Request) {
	listProviderSources(w, h.tagSettings.Service)
}

// handleUpdateTagSource implements PATCH /api/admin/tag-sources/{provider_id}.
func (h *handlers) handleUpdateTagSource(w http.ResponseWriter, r *http.Request) {
	h.updateProviderSource(w, r, h.tagSettings.Service)
}

// handleTestTagSource implements POST /api/admin/tag-sources/{provider_id}/test.
func (h *handlers) handleTestTagSource(w http.ResponseWriter, r *http.Request) {
	testProviderSource(w, r, h.tagSettings.Service)
}

type researchTagsResp struct {
	SourcesVersion int32 `json:"sources_version"`
}

// handleResearchTags implements POST /api/admin/tag-sources/research: bump
// the sources version so every settled ('none') track becomes eligible for
// a re-enrichment pass, then the background worker re-processes them.
func (h *handlers) handleResearchTags(w http.ResponseWriter, r *http.Request) {
	newVer, err := h.tagSettings.BumpVersion(r.Context())
	if err != nil {
		h.logger.Error("admin: research tags", "err", err)
		writeErr(w, apierror.InternalMsg("research failed", err))
		return
	}
	writeJSON(w, http.StatusOK, researchTagsResp{SourcesVersion: newVer})
}
