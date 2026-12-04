package api

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"

	"github.com/Fabled-Sword/minstrel/internal/auth"
	"github.com/go-chi/chi/v5"
)

func newMeTokenRouter(h *handlers) chi.Router {
	r := chi.NewRouter()
	r.Post("/api/me/api-token", h.handleRegenerateMyAPIToken)
	return r
}

func TestRegenerateAPIToken_IssuesNewToken(t *testing.T) {
	h, pool := testHandlers(t)
	user := seedUser(t, pool, "tok2", "pw", false)
	oldHash := user.ApiTokenHash

	req := httptest.NewRequest(http.MethodPost, "/api/me/api-token", nil)
	req = withUser(req, user)
	rec := httptest.NewRecorder()
	newMeTokenRouter(h).ServeHTTP(rec, req)

	if rec.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200; body=%s", rec.Code, rec.Body.String())
	}
	var resp apiTokenResp
	if err := json.Unmarshal(rec.Body.Bytes(), &resp); err != nil {
		t.Fatalf("decode: %v", err)
	}
	if resp.APIToken == "" {
		t.Fatalf("api_token is empty")
	}
	// The DB holds the new key's hash, never the key, and the old key no
	// longer matches.
	var dbHash string
	if err := pool.QueryRow(context.Background(),
		"SELECT api_token_hash FROM users WHERE id = $1", user.ID).Scan(&dbHash); err != nil {
		t.Fatalf("read token hash: %v", err)
	}
	if dbHash != auth.HashAPIToken(resp.APIToken) {
		t.Errorf("DB api_token_hash = %q, want hash of the returned key", dbHash)
	}
	if dbHash == oldHash {
		t.Errorf("old key hash still in DB after regenerate")
	}
	if dbHash == resp.APIToken {
		t.Errorf("DB holds the raw key")
	}
}
