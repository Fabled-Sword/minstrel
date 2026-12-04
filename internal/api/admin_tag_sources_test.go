package api

import (
	"bytes"
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"

	"github.com/go-chi/chi/v5"

	"github.com/Fabled-Sword/minstrel/internal/auth"
	"github.com/Fabled-Sword/minstrel/internal/tags"
)

// apiTestTagProvider is a minimal TrackTagProvider for api-package tests.
// Does not implement TestableProvider.
type apiTestTagProvider struct {
	id      string
	display string
}

func (p *apiTestTagProvider) ID() string                              { return p.id }
func (p *apiTestTagProvider) DisplayName() string                     { return p.display }
func (p *apiTestTagProvider) RequiresAPIKey() bool                    { return false }
func (p *apiTestTagProvider) DefaultEnabled() bool                    { return true }
func (p *apiTestTagProvider) Configure(_ tags.ProviderSettings) error { return nil }
func (p *apiTestTagProvider) FetchTrackTags(_ context.Context, _ tags.TrackRef) ([]tags.Tag, error) {
	return []tags.Tag{{Name: "x", Weight: 1}}, nil
}

func newAdminTagSourcesRouter(h *handlers) chi.Router {
	r := chi.NewRouter()
	r.Route("/api/admin", func(admin chi.Router) {
		admin.Use(auth.RequireAdmin())
		admin.Get("/tag-sources", h.handleListTagSources)
		admin.Patch("/tag-sources/{provider_id}", h.handleUpdateTagSource)
		admin.Post("/tag-sources/{provider_id}/test", h.handleTestTagSource)
	})
	return r
}

// testHandlersWithTagSettings installs a tags.SettingsService backed by the
// test DB. Register the needed fake providers BEFORE calling this, and pair
// with tags.ResetRegistryForTests in t.Cleanup.
func testHandlersWithTagSettings(t *testing.T) *handlers {
	t.Helper()
	h, pool := testHandlers(t)
	s, err := tags.NewSettingsService(context.Background(), pool, h.logger)
	if err != nil {
		t.Fatalf("NewSettingsService: %v", err)
	}
	h.tagSettings = s
	return h
}

func TestAdminListTagSources_ReturnsRegisteredProviders(t *testing.T) {
	tags.ResetRegistryForTests()
	t.Cleanup(tags.ResetRegistryForTests)
	tags.Register(&apiTestTagProvider{id: "test-tag-prov", display: "Test Tag Provider"})

	h := testHandlersWithTagSettings(t)
	admin := seedUser(t, h.pool, "tslist", "pw", true)

	req := httptest.NewRequest(http.MethodGet, "/api/admin/tag-sources", nil)
	req = withUser(req, admin)
	rec := httptest.NewRecorder()
	newAdminTagSourcesRouter(h).ServeHTTP(rec, req)

	if rec.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200; body=%s", rec.Code, rec.Body.String())
	}
	var resp providerSourcesListResp
	if err := json.Unmarshal(rec.Body.Bytes(), &resp); err != nil {
		t.Fatalf("decode: %v", err)
	}
	if len(resp.Providers) != 1 || resp.Providers[0].ID != "test-tag-prov" {
		t.Fatalf("providers = %+v, want 1 (test-tag-prov)", resp.Providers)
	}
	found := false
	for _, s := range resp.Providers[0].Supports {
		if s == "track_tags" {
			found = true
		}
	}
	if !found {
		t.Errorf("supports = %v, want to include track_tags", resp.Providers[0].Supports)
	}
	if resp.Providers[0].Testable {
		t.Error("testable = true, want false (no TestConnection)")
	}
}

func TestAdminUpdateTagSource_FlippingEnabledBumpsVersion(t *testing.T) {
	tags.ResetRegistryForTests()
	t.Cleanup(tags.ResetRegistryForTests)
	tags.Register(&apiTestTagProvider{id: "flip-tag", display: "Flip Tag"})

	h := testHandlersWithTagSettings(t)
	admin := seedUser(t, h.pool, "tsflip", "pw", true)

	disabled := false
	body, _ := json.Marshal(updateProviderSourceReq{Enabled: &disabled})
	req := httptest.NewRequest(http.MethodPatch, "/api/admin/tag-sources/flip-tag", bytes.NewReader(body))
	req.Header.Set("Content-Type", "application/json")
	req = withUser(req, admin)
	rec := httptest.NewRecorder()
	newAdminTagSourcesRouter(h).ServeHTTP(rec, req)

	if rec.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200; body=%s", rec.Code, rec.Body.String())
	}
	var resp updateProviderSourceResp
	if err := json.Unmarshal(rec.Body.Bytes(), &resp); err != nil {
		t.Fatalf("decode: %v", err)
	}
	if !resp.VersionBumped {
		t.Error("version_bumped = false, want true after flipping enabled")
	}
}

func TestAdminUpdateTagSource_ReplacingAKeyDoesNotBump(t *testing.T) {
	tags.ResetRegistryForTests()
	t.Cleanup(tags.ResetRegistryForTests)
	tags.Register(&apiTestTagProvider{id: "key-tag", display: "Key Tag"})

	h := testHandlersWithTagSettings(t)
	admin := seedUser(t, h.pool, "tskey", "pw", true)

	// The first key on an enabled source moves the version (it searched
	// without one until now); replacing that key with another doesn't.
	for i, step := range []struct {
		key        string
		wantBumped bool
	}{{"firstkey", true}, {"newkey", false}} {
		body, _ := json.Marshal(updateProviderSourceReq{APIKey: &step.key})
		req := httptest.NewRequest(http.MethodPatch, "/api/admin/tag-sources/key-tag", bytes.NewReader(body))
		req.Header.Set("Content-Type", "application/json")
		req = withUser(req, admin)
		rec := httptest.NewRecorder()
		newAdminTagSourcesRouter(h).ServeHTTP(rec, req)

		if rec.Code != http.StatusOK {
			t.Fatalf("step %d: status = %d, want 200; body=%s", i, rec.Code, rec.Body.String())
		}
		var resp updateProviderSourceResp
		if err := json.Unmarshal(rec.Body.Bytes(), &resp); err != nil {
			t.Fatalf("decode: %v", err)
		}
		if resp.VersionBumped != step.wantBumped {
			t.Errorf("key %q: version_bumped = %v, want %v", step.key, resp.VersionBumped, step.wantBumped)
		}
		if !resp.APIKeySet {
			t.Error("api_key_set = false, want true after setting key")
		}
	}
}

func TestAdminUpdateTagSource_UnknownProvider404(t *testing.T) {
	tags.ResetRegistryForTests()
	t.Cleanup(tags.ResetRegistryForTests)

	h := testHandlersWithTagSettings(t)
	admin := seedUser(t, h.pool, "ts404", "pw", true)

	body, _ := json.Marshal(updateProviderSourceReq{})
	req := httptest.NewRequest(http.MethodPatch, "/api/admin/tag-sources/missing", bytes.NewReader(body))
	req.Header.Set("Content-Type", "application/json")
	req = withUser(req, admin)
	rec := httptest.NewRecorder()
	newAdminTagSourcesRouter(h).ServeHTTP(rec, req)

	if rec.Code != http.StatusNotFound {
		t.Fatalf("status = %d, want 404; body=%s", rec.Code, rec.Body.String())
	}
}

func TestAdminTestTagSource_NotTestableReturnsOkFalse(t *testing.T) {
	tags.ResetRegistryForTests()
	t.Cleanup(tags.ResetRegistryForTests)
	tags.Register(&apiTestTagProvider{id: "nontestable-tag", display: "Non-Testable Tag"})

	h := testHandlersWithTagSettings(t)
	admin := seedUser(t, h.pool, "tsntest", "pw", true)

	req := httptest.NewRequest(http.MethodPost, "/api/admin/tag-sources/nontestable-tag/test", nil)
	req = withUser(req, admin)
	rec := httptest.NewRecorder()
	newAdminTagSourcesRouter(h).ServeHTTP(rec, req)

	if rec.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200; body=%s", rec.Code, rec.Body.String())
	}
	var resp testProviderSourceResp
	if err := json.Unmarshal(rec.Body.Bytes(), &resp); err != nil {
		t.Fatalf("decode: %v", err)
	}
	if resp.OK {
		t.Error("ok = true, want false for non-testable provider")
	}
	if resp.Error == "" {
		t.Error("error string empty, want a message")
	}
}
