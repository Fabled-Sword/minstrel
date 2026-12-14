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
	"github.com/Fabled-Sword/minstrel/internal/dbtest"
)

func newAdminSMTPRouter(h *handlers) chi.Router {
	r := chi.NewRouter()
	r.Route("/api/admin", func(admin chi.Router) {
		admin.Use(auth.RequireAdmin())
		admin.Get("/smtp-config", h.handleGetSMTPConfig)
		admin.Put("/smtp-config", h.handleUpdateSMTPConfig)
		admin.Post("/smtp-config/test", h.handleTestSMTPConfig)
	})
	return r
}

func TestSMTPConfig_GetMasksPassword(t *testing.T) {
	h, pool := testHandlers(t)
	admin := seedUser(t, pool, "smtpadmin", "pw", true)

	// Seed a non-empty password.
	if _, err := pool.Exec(context.Background(),
		"UPDATE smtp_config SET password = 'secret' WHERE id = true"); err != nil {
		t.Fatalf("seed: %v", err)
	}

	req := httptest.NewRequest(http.MethodGet, "/api/admin/smtp-config", nil)
	req = withUser(req, admin)
	rec := httptest.NewRecorder()
	newAdminSMTPRouter(h).ServeHTTP(rec, req)

	if rec.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200", rec.Code)
	}
	var resp smtpConfigResp
	if err := json.Unmarshal(rec.Body.Bytes(), &resp); err != nil {
		t.Fatalf("decode: %v", err)
	}
	if resp.Password != "***" {
		t.Errorf("password = %q, want \"***\"", resp.Password)
	}
}

func TestSMTPConfig_UpdatePreservesPasswordWhenEmpty(t *testing.T) {
	h, pool := testHandlers(t)
	admin := seedUser(t, pool, "smtpupd", "pw", true)

	// Seed a known password.
	if _, err := pool.Exec(context.Background(),
		"UPDATE smtp_config SET password = 'original' WHERE id = true"); err != nil {
		t.Fatalf("seed: %v", err)
	}

	body := `{
		"enabled": true,
		"host": "smtp.example.com",
		"port": 587,
		"username": "u",
		"password": "",
		"from_address": "from@example.com",
		"from_name": "T",
		"use_tls": true
	}`
	req := httptest.NewRequest(http.MethodPut, "/api/admin/smtp-config",
		bytes.NewReader([]byte(body)))
	req = withUser(req, admin)
	rec := httptest.NewRecorder()
	newAdminSMTPRouter(h).ServeHTTP(rec, req)

	if rec.Code != http.StatusNoContent {
		t.Fatalf("status = %d, want 204; body=%s", rec.Code, rec.Body.String())
	}

	// Password preserved?
	var pass string
	if err := pool.QueryRow(context.Background(),
		"SELECT password FROM smtp_config WHERE id = true").Scan(&pass); err != nil {
		t.Fatalf("verify: %v", err)
	}
	if pass != "original" {
		t.Errorf("password = %q, want \"original\" (preserved when empty in request)", pass)
	}
}

// The password is removed only when the save asks for it.
func TestSMTPConfig_UpdateClearsPasswordWhenAsked(t *testing.T) {
	h, pool := testHandlers(t)
	admin := seedUser(t, pool, "smtpclear", "pw", true)
	fx := dbtest.On(t, pool)
	fx.Exec("UPDATE smtp_config SET password = 'original' WHERE id = true")

	body := `{"enabled": false, "host": "", "port": 587, "username": "", "password": "",
		"from_address": "", "from_name": "T", "use_tls": true, "clear_password": true}`
	req := withUser(httptest.NewRequest(http.MethodPut, "/api/admin/smtp-config", bytes.NewReader([]byte(body))), admin)
	rec := httptest.NewRecorder()
	newAdminSMTPRouter(h).ServeHTTP(rec, req)
	if rec.Code != http.StatusNoContent {
		t.Fatalf("status = %d, want 204; body=%s", rec.Code, rec.Body.String())
	}
	if n := fx.Count("SELECT count(*) FROM smtp_config WHERE password <> ''"); n != 0 {
		t.Error("the stored password survived a save with clear_password")
	}
}

func TestSMTPConfig_UpdateValidatesEnabled(t *testing.T) {
	h, pool := testHandlers(t)
	admin := seedUser(t, pool, "smtpvalid", "pw", true)

	body := `{"enabled": true, "host": "", "from_address": "", "port": 587, "use_tls": true}`
	req := httptest.NewRequest(http.MethodPut, "/api/admin/smtp-config",
		bytes.NewReader([]byte(body)))
	req = withUser(req, admin)
	rec := httptest.NewRecorder()
	newAdminSMTPRouter(h).ServeHTTP(rec, req)

	if rec.Code != http.StatusBadRequest {
		t.Errorf("status = %d, want 400 (missing host + from_address with enabled=true)", rec.Code)
	}
}

func TestSMTPConfig_TestRequiresEmail(t *testing.T) {
	h, pool := testHandlers(t)
	// Admin without email on file.
	admin := seedUser(t, pool, "noemail", "pw", true)

	req := httptest.NewRequest(http.MethodPost, "/api/admin/smtp-config/test", nil)
	req = withUser(req, admin)
	rec := httptest.NewRecorder()
	newAdminSMTPRouter(h).ServeHTTP(rec, req)

	if rec.Code != http.StatusBadRequest {
		t.Errorf("status = %d, want 400 (no email on file)", rec.Code)
	}
}
