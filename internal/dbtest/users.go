package dbtest

import (
	"context"
	"testing"

	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
)

// SeedUser creates a non-admin user named TestUserPrefix+name, so ResetDB
// removes it, and returns the row. name must be unique within the test: it
// also makes the user's API token hash unique.
func SeedUser(t testing.TB, db dbq.DBTX, name string) dbq.User {
	t.Helper()
	u, err := dbq.New(db).CreateUser(context.Background(), dbq.CreateUserParams{
		Username:     TestUserPrefix + name,
		PasswordHash: "x",
		ApiTokenHash: name + "-token",
	})
	if err != nil {
		t.Fatalf("seed user %s: %v", name, err)
	}
	return u
}
