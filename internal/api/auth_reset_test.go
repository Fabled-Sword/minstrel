package api

import (
	"bytes"
	"context"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgtype"
	"golang.org/x/crypto/bcrypt"
)

func TestResetPassword_Happy(t *testing.T) {
	h, pool := testHandlers(t)
	user := seedUser(t, pool, "resetuser", "oldpw1234", false)

	// Insert a fresh token.
	token := "test-reset-token-abc"
	if _, err := pool.Exec(context.Background(),
		`INSERT INTO password_resets (token, user_id, expires_at)
		 VALUES ($1, $2, $3)`, token, user.ID, time.Now().Add(time.Hour),
	); err != nil {
		t.Fatalf("seed: %v", err)
	}

	body := `{"token":"test-reset-token-abc","new_password":"newpassword1"}`
	req := httptest.NewRequest(http.MethodPost, "/api/auth/reset-password",
		bytes.NewReader([]byte(body)))
	rec := httptest.NewRecorder()
	h.handleResetPassword(rec, req)

	if rec.Code != http.StatusNoContent {
		t.Fatalf("status = %d, want 204; body=%s", rec.Code, rec.Body.String())
	}

	// New password works?
	var hash string
	if err := pool.QueryRow(context.Background(),
		"SELECT password_hash FROM users WHERE id = $1", user.ID).Scan(&hash); err != nil {
		t.Fatalf("read hash: %v", err)
	}
	if err := bcrypt.CompareHashAndPassword([]byte(hash), []byte("newpassword1")); err != nil {
		t.Errorf("new password doesn't match: %v", err)
	}

	// Token marked used?
	var usedAt pgtype.Timestamptz
	if err := pool.QueryRow(context.Background(),
		"SELECT used_at FROM password_resets WHERE token = $1", token).Scan(&usedAt); err != nil {
		t.Fatalf("verify used_at: %v", err)
	}
	if !usedAt.Valid {
		t.Errorf("used_at is NULL after reset; should be set")
	}
}

func TestResetPassword_AlreadyUsed_400(t *testing.T) {
	h, pool := testHandlers(t)
	user := seedUser(t, pool, "alreadyused", "pw", false)

	token := "test-already-used"
	if _, err := pool.Exec(context.Background(),
		`INSERT INTO password_resets (token, user_id, expires_at, used_at)
		 VALUES ($1, $2, $3, now())`, token, user.ID, time.Now().Add(time.Hour),
	); err != nil {
		t.Fatalf("seed: %v", err)
	}

	body := `{"token":"test-already-used","new_password":"abcd1234"}`
	req := httptest.NewRequest(http.MethodPost, "/api/auth/reset-password",
		bytes.NewReader([]byte(body)))
	rec := httptest.NewRecorder()
	h.handleResetPassword(rec, req)

	if rec.Code != http.StatusBadRequest {
		t.Errorf("status = %d, want 400 (invalid_token for already-used)", rec.Code)
	}
}

func TestResetPassword_Expired_400(t *testing.T) {
	h, pool := testHandlers(t)
	user := seedUser(t, pool, "expiredreset", "pw", false)

	token := "test-expired-token"
	if _, err := pool.Exec(context.Background(),
		`INSERT INTO password_resets (token, user_id, expires_at)
		 VALUES ($1, $2, $3)`, token, user.ID, time.Now().Add(-time.Hour), // already expired
	); err != nil {
		t.Fatalf("seed: %v", err)
	}

	body := `{"token":"test-expired-token","new_password":"abcd1234"}`
	req := httptest.NewRequest(http.MethodPost, "/api/auth/reset-password",
		bytes.NewReader([]byte(body)))
	rec := httptest.NewRecorder()
	h.handleResetPassword(rec, req)

	if rec.Code != http.StatusBadRequest {
		t.Errorf("status = %d, want 400 (invalid_token for expired)", rec.Code)
	}
}

func TestResetPassword_PasswordTooShort_400(t *testing.T) {
	h, _ := testHandlers(t)
	body := `{"token":"any-token","new_password":"abc"}`
	req := httptest.NewRequest(http.MethodPost, "/api/auth/reset-password",
		bytes.NewReader([]byte(body)))
	rec := httptest.NewRecorder()
	h.handleResetPassword(rec, req)
	if rec.Code != http.StatusBadRequest {
		t.Errorf("status = %d, want 400", rec.Code)
	}
}

func TestResetPassword_BogusToken_400(t *testing.T) {
	h, _ := testHandlers(t)

	body := `{"token":"bogus-token","new_password":"abcd1234"}`
	req := httptest.NewRequest(http.MethodPost, "/api/auth/reset-password",
		bytes.NewReader([]byte(body)))
	rec := httptest.NewRecorder()
	h.handleResetPassword(rec, req)

	if rec.Code != http.StatusBadRequest {
		t.Errorf("status = %d, want 400 (invalid_token for bogus)", rec.Code)
	}
}

// A reset ends Subsonic apps' access too: they sign in with the API key or
// the Subsonic password, which whoever had the account could have made.
func TestResetPassword_SignsOutSubsonicApps(t *testing.T) {
	h, pool := testHandlers(t)
	user := seedUser(t, pool, "resetsubsonic", "oldpw1234", false)
	giveSubsonicPassword(t, h, user)
	before, _ := subsonicCredentials(t, h, user)

	token := "test-reset-token-subsonic"
	if _, err := pool.Exec(context.Background(),
		`INSERT INTO password_resets (token, user_id, expires_at)
		 VALUES ($1, $2, $3)`, token, user.ID, time.Now().Add(time.Hour),
	); err != nil {
		t.Fatalf("seed: %v", err)
	}
	body := `{"token":"` + token + `","new_password":"newpassword1"}`
	rec := httptest.NewRecorder()
	h.handleResetPassword(rec, httptest.NewRequest(http.MethodPost, "/api/auth/reset-password", bytes.NewReader([]byte(body))))
	if rec.Code != http.StatusNoContent {
		t.Fatalf("status = %d, want 204; body=%s", rec.Code, rec.Body.String())
	}
	assertSubsonicSignedOut(t, h, user, before)
}
