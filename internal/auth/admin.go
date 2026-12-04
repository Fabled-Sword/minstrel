package auth

import (
	"net/http"

	"github.com/Fabled-Sword/minstrel/internal/apierror"
)

// RequireAdmin is a middleware that MUST run after RequireUser. It reads the
// authenticated user from request context and rejects non-admin callers with
// 403. If no user is in context (RequireUser was bypassed), it returns 500 —
// that is a programmer error in the routing setup, not a client error.
//
// Mount this on /api/admin/* after auth.RequireUser:
//
//	r.Route("/api/admin", func(admin chi.Router) {
//	    admin.Use(auth.RequireUser(pool))
//	    admin.Use(auth.RequireAdmin())
//	    ...
//	})
func RequireAdmin() func(http.Handler) http.Handler {
	return func(next http.Handler) http.Handler {
		return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			user, ok := UserFromContext(r.Context())
			if !ok {
				// Programmer error: RequireUser was not mounted before RequireAdmin.
				apierror.Write(w, apierror.InternalMsg("admin check mounted without a user", nil))
				return
			}
			if !user.IsAdmin {
				apierror.Write(w, apierror.Forbidden("not_authorized", "admin access required"))
				return
			}
			next.ServeHTTP(w, r)
		})
	}
}
