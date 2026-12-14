package api

import (
	"encoding/json"
	"fmt"
	"net/http"

	"github.com/go-chi/chi/v5"
	"github.com/jackc/pgx/v5/pgtype"
	"golang.org/x/crypto/bcrypt"

	"github.com/Fabled-Sword/minstrel/internal/apierror"
	"github.com/Fabled-Sword/minstrel/internal/auth"
	"github.com/Fabled-Sword/minstrel/internal/db"
	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
)

// requireUser returns the authenticated user from request context. On
// missing context, writes a 401 envelope and returns ok=false; the
// caller MUST return immediately on ok=false. Defensive belt against
// middleware bypass — handlers using this don't need a separate check.
func requireUser(w http.ResponseWriter, r *http.Request) (dbq.User, bool) {
	user, ok := auth.UserFromContext(r.Context())
	if !ok {
		writeErr(w, apierror.Unauthorized("unauthenticated", ""))
		return dbq.User{}, false
	}
	return user, true
}

// minPasswordLength is the shortest password any account may set: at
// sign-up, on reset, on change, and when an admin sets one.
const minPasswordLength = 8

// checkNewPassword answers 400 password_too_short and returns false when pw
// is too short to set. Every path that sets a password calls it, so the
// rule lives in one place.
func checkNewPassword(w http.ResponseWriter, pw string) bool {
	if len(pw) < minPasswordLength {
		writeErr(w, apierror.BadRequest("password_too_short",
			fmt.Sprintf("password must be at least %d characters", minPasswordLength)))
		return false
	}
	return true
}

// passwordCost is bcrypt's work factor for stored passwords. The package's
// tests lower it, since each hash at the default cost takes most of a second
// under the race detector, and check first that this default is at least
// bcrypt's.
var passwordCost = bcrypt.DefaultCost

// hashPassword is the one place a password is hashed for storage.
func hashPassword(pw string) ([]byte, error) {
	return bcrypt.GenerateFromPassword([]byte(pw), passwordCost)
}

// requireURLUUID parses the chi URL parameter named key as a UUID. A path
// whose id isn't a UUID names nothing, so it gets the 404 an unknown id gets
// and ok=false; the caller MUST return immediately on ok=false.
func requireURLUUID(w http.ResponseWriter, r *http.Request, key string) (pgtype.UUID, bool) {
	id, ok := db.ParseUUID(chi.URLParam(r, key))
	if !ok {
		writeErr(w, apierror.ErrNotFound)
		return id, false
	}
	return id, true
}

// decodeBody decodes the request body as JSON into out. On decode
// failure, writes a 400 envelope and returns false; the caller MUST
// return immediately on false. Out parameter pattern (rather than
// returning T) keeps the type explicit at the call site.
func decodeBody[T any](w http.ResponseWriter, r *http.Request, out *T) bool {
	if err := json.NewDecoder(r.Body).Decode(out); err != nil {
		writeErr(w, apierror.BadRequest("invalid_body", ""))
		return false
	}
	return true
}
