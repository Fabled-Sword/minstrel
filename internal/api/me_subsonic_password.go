package api

import (
	"context"
	"crypto/rand"
	"encoding/base64"
	"net/http"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgtype"

	"github.com/Fabled-Sword/minstrel/internal/apierror"
	"github.com/Fabled-Sword/minstrel/internal/audit"
	"github.com/Fabled-Sword/minstrel/internal/auth"
	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
	"github.com/Fabled-Sword/minstrel/internal/secret"
)

// The Subsonic password is for clients that sign in with Subsonic's t/s
// scheme (md5 of the password plus a salt). Checking that needs the password
// itself, so it is stored readable (users.subsonic_password). That is why Minstrel
// generates it rather than letting the user choose one: a generated value
// can never be a login password reused from somewhere else, so a leaked
// users table gives up access to this server's /rest API and nothing more.

const subsonicPasswordBytes = 18 // 24 base64url characters

type subsonicPasswordStatusResp struct {
	Enabled bool `json:"enabled"`
}

type subsonicPasswordResp struct {
	Password string `json:"password"`
}

// handleGetMySubsonicPassword implements GET /api/me/subsonic-password. It
// reports only whether one is set; the value is shown once, when generated.
func (h *handlers) handleGetMySubsonicPassword(w http.ResponseWriter, r *http.Request) {
	user, ok := requireUser(w, r)
	if !ok {
		return
	}
	writeJSON(w, http.StatusOK, subsonicPasswordStatusResp{Enabled: user.SubsonicPassword != nil})
}

// handleGenerateMySubsonicPassword implements POST /api/me/subsonic-password:
// replaces any existing Subsonic password with a new random one and returns it.
func (h *handlers) handleGenerateMySubsonicPassword(w http.ResponseWriter, r *http.Request) {
	user, ok := requireUser(w, r)
	if !ok {
		return
	}
	b := make([]byte, subsonicPasswordBytes)
	if _, err := rand.Read(b); err != nil {
		h.logger.Error("generate subsonic password: rand failed", "err", err)
		writeErr(w, apierror.Internal(err))
		return
	}
	pw := base64.RawURLEncoding.EncodeToString(b)
	sealed, err := secret.Seal(secret.SubsonicPassword.Purpose(), user.ID.String(), pw)
	if err != nil {
		h.logger.Error("generate subsonic password: seal failed", "err", err)
		writeErr(w, apierror.Internal(err))
		return
	}
	if err := dbq.New(h.pool).SetSubsonicPassword(r.Context(), dbq.SetSubsonicPasswordParams{
		ID:               user.ID,
		SubsonicPassword: &sealed,
	}); err != nil {
		h.logger.Error("generate subsonic password: update failed", "err", err)
		writeErr(w, apierror.Internal(err))
		return
	}
	audit.WriteOrLog(r.Context(), h.pool, h.logger, user.ID, user.ID, audit.ActionSubsonicPasswordSet, nil)
	writeJSON(w, http.StatusOK, subsonicPasswordResp{Password: pw})
}

// handleClearMySubsonicPassword implements DELETE /api/me/subsonic-password,
// which turns t/s and p= sign-in off for the account.
func (h *handlers) handleClearMySubsonicPassword(w http.ResponseWriter, r *http.Request) {
	user, ok := requireUser(w, r)
	if !ok {
		return
	}
	if err := dbq.New(h.pool).SetSubsonicPassword(r.Context(), dbq.SetSubsonicPasswordParams{
		ID:               user.ID,
		SubsonicPassword: nil,
	}); err != nil {
		h.logger.Error("clear subsonic password: update failed", "err", err)
		writeErr(w, apierror.Internal(err))
		return
	}
	audit.WriteOrLog(r.Context(), h.pool, h.logger, user.ID, user.ID, audit.ActionSubsonicPasswordClear, nil)
	w.WriteHeader(http.StatusNoContent)
}

// signOutSubsonicApps ends every Subsonic app's access to the account: the
// API key is replaced with one nobody holds and the Subsonic password is
// cleared. The owner makes new ones in Settings to sign their apps back in.
//
// A Subsonic app signs in with one of these, never with the login password,
// and anyone signed in to the account can make either. So ending sessions
// on a password reset doesn't shut out whoever had the account; this does.
func (h *handlers) signOutSubsonicApps(ctx context.Context, userID pgtype.UUID) error {
	unheld, err := auth.MintSessionToken()
	if err != nil {
		return err
	}
	return pgx.BeginFunc(ctx, h.pool, func(tx pgx.Tx) error {
		q := dbq.New(tx)
		if err := q.RegenerateApiToken(ctx, dbq.RegenerateApiTokenParams{
			ID:           userID,
			ApiTokenHash: auth.HashAPIToken(unheld),
		}); err != nil {
			return err
		}
		return q.SetSubsonicPassword(ctx, dbq.SetSubsonicPasswordParams{ID: userID, SubsonicPassword: nil})
	})
}
