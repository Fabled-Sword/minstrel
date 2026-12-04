package api

import (
	"net/http"
)

// The cover-sources admin card: the shared provider-source handlers
// (admin_provider_sources.go) over the cover settings.

// handleListCoverSources implements GET /api/admin/cover-sources.
func (h *handlers) handleListCoverSources(w http.ResponseWriter, _ *http.Request) {
	listProviderSources(w, h.coverSettings.Service)
}

// handleUpdateCoverSource implements PATCH /api/admin/cover-sources/{provider_id}.
func (h *handlers) handleUpdateCoverSource(w http.ResponseWriter, r *http.Request) {
	h.updateProviderSource(w, r, h.coverSettings.Service)
}

// handleTestCoverSource implements POST /api/admin/cover-sources/{provider_id}/test.
func (h *handlers) handleTestCoverSource(w http.ResponseWriter, r *http.Request) {
	testProviderSource(w, r, h.coverSettings.Service)
}
