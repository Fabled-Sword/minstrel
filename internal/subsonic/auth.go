package subsonic

import (
	"context"
	"crypto/md5"
	"crypto/subtle"
	"encoding/hex"
	"errors"
	"fmt"
	"math"
	"net/http"
	"strconv"
	"strings"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/Fabled-Sword/minstrel/internal/auth"
	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
	"github.com/Fabled-Sword/minstrel/internal/secret"
)

// Config controls wire-format concessions the server makes for Subsonic
// clients. At-rest policy (which users have a subsonic_password set) is
// driven per-user; this struct only covers the server-wide opt-ins.
type Config struct {
	AllowPlaintextPassword bool
}

type ctxKey int

const userCtxKey ctxKey = 1

// UserFromContext returns the user attached by Middleware.
func UserFromContext(ctx context.Context) (dbq.User, bool) {
	u, ok := ctx.Value(userCtxKey).(dbq.User)
	return u, ok
}

// requireUser returns the caller Middleware put in the context. Without one
// (a handler mounted outside Middleware) it answers error 50 and returns
// false, and the handler must return at once.
func requireUser(w http.ResponseWriter, r *http.Request) (dbq.User, bool) {
	user, ok := UserFromContext(r.Context())
	if !ok {
		WriteFail(w, r, ErrNotAuthorized, "Not authenticated")
	}
	return user, ok
}

// Middleware authenticates the request against users.api_token_hash (apiKey) or
// users.subsonic_password (t/s or p). On failure it writes a Subsonic failed
// envelope using the request's f= format; downstream handlers never see an
// unauthenticated request.
//
// guard throttles wrong credentials per account and per address, the same
// limits as the native login. Only wrong-credential failures count: Subsonic
// clients authenticate on every request, so counting successes would lock
// out a client for playing an album. hops is the live trusted-proxy depth
// used to find the caller's address. A nil guard disables throttling.
func Middleware(pool *pgxpool.Pool, cfg Config, guard *auth.LoginGuard, hops func() int) func(http.Handler) http.Handler {
	return func(next http.Handler) http.Handler {
		return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			addr := auth.ClientIP(r, hops())
			// apiKey requests have no account to charge; they count against
			// the address alone.
			account := r.URL.Query().Get("u")
			if blocked, wait := guard.Blocked(account, addr); blocked {
				secs := int(math.Ceil(wait.Seconds()))
				w.Header().Set("Retry-After", strconv.Itoa(max(secs, 1)))
				WriteFail(w, r, ErrGeneric, fmt.Sprintf("Too many failed sign-in attempts; try again in %d seconds", max(secs, 1)))
				return
			}
			user, code, msg := authenticate(r, pool, cfg)
			if code == ErrWrongCredentials || code == ErrInvalidAPIKey {
				guard.Fail(account, addr)
			}
			if code != 0 {
				WriteFail(w, r, code, msg)
				return
			}
			guard.Succeed(account)
			ctx := context.WithValue(r.Context(), userCtxKey, user)
			next.ServeHTTP(w, r.WithContext(ctx))
		})
	}
}

func authenticate(r *http.Request, pool *pgxpool.Pool, cfg Config) (dbq.User, int, string) {
	q := dbq.New(pool)
	params := r.URL.Query()

	if apiKey := params.Get("apiKey"); apiKey != "" {
		// The apiKeyAuthentication extension forbids a username beside the
		// key, so a request can never name one account and prove another.
		if params.Has("u") {
			return dbq.User{}, ErrConflictingAuth, "Send apiKey without u"
		}
		user, err := q.GetUserByAPITokenHash(r.Context(), auth.HashAPIToken(apiKey))
		if err != nil {
			if errors.Is(err, pgx.ErrNoRows) {
				return dbq.User{}, ErrInvalidAPIKey, "Invalid apiKey"
			}
			return dbq.User{}, ErrGeneric, "Auth lookup failed"
		}
		return user, 0, ""
	}

	username := params.Get("u")
	if username == "" {
		return dbq.User{}, ErrMissingParameter, "Missing required parameter: u or apiKey"
	}
	user, err := q.GetUserByUsername(r.Context(), username)
	if err != nil {
		if errors.Is(err, pgx.ErrNoRows) {
			return dbq.User{}, ErrWrongCredentials, "Wrong username or password"
		}
		return dbq.User{}, ErrGeneric, "Auth lookup failed"
	}

	// The stored Subsonic password is sealed; both t+s and p= compare against
	// it opened. One that does not open reads as not configured.
	subsonicPassword := secret.RevealPtr(secret.SubsonicPassword.Purpose(), user.ID.String(), user.SubsonicPassword)

	if token, salt := params.Get("t"), params.Get("s"); token != "" && salt != "" {
		if subsonicPassword == nil {
			return dbq.User{}, ErrTokenNotSupported, "Subsonic token auth not configured; use apiKey or set a Subsonic password"
		}
		sum := md5.Sum([]byte(*subsonicPassword + salt))
		expected := hex.EncodeToString(sum[:])
		if subtle.ConstantTimeCompare([]byte(expected), []byte(token)) != 1 {
			return dbq.User{}, ErrWrongCredentials, "Wrong username or password"
		}
		return user, 0, ""
	}

	if password := params.Get("p"); password != "" {
		if !cfg.AllowPlaintextPassword {
			return dbq.User{}, ErrTokenNotSupported, "Plaintext password auth is disabled; use apiKey or t+s"
		}
		if subsonicPassword == nil {
			return dbq.User{}, ErrTokenNotSupported, "Subsonic password not configured for this user"
		}
		decoded, err := decodePassword(password)
		if err != nil {
			return dbq.User{}, ErrWrongCredentials, "Malformed password"
		}
		if subtle.ConstantTimeCompare([]byte(*subsonicPassword), []byte(decoded)) != 1 {
			return dbq.User{}, ErrWrongCredentials, "Wrong username or password"
		}
		return user, 0, ""
	}

	return dbq.User{}, ErrMissingParameter, "Missing required parameter: p, t+s, or apiKey"
}

// decodePassword unwraps Subsonic's enc:HEX obfuscation. Non-enc values pass
// through unchanged so the caller can treat the result as the literal secret.
func decodePassword(p string) (string, error) {
	if !strings.HasPrefix(p, "enc:") {
		return p, nil
	}
	b, err := hex.DecodeString(p[4:])
	if err != nil {
		return "", err
	}
	return string(b), nil
}
