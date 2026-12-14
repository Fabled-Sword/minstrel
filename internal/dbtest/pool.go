package dbtest

import (
	"context"
	"log/slog"
	"os"
	"sync"
	"testing"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/Fabled-Sword/minstrel/internal/db"
)

// EnvDatabaseURL names the variable holding the Postgres DSN integration
// tests run against. Without it, every test that asks for a pool skips,
// unless EnvDatabaseRequired is set.
const EnvDatabaseURL = "MINSTREL_TEST_DATABASE_URL"

// EnvDatabaseRequired, set to any value, makes a missing database fail the
// test instead of skipping it. The integration lane sets it, so a lane that
// lost its database goes red rather than passing with nothing run.
const EnvDatabaseRequired = "MINSTREL_TEST_DATABASE_REQUIRED"

// URL returns the test database's DSN. It skips t under -short, and when no
// database is configured it skips t, or fails it under EnvDatabaseRequired.
func URL(t testing.TB) string {
	t.Helper()
	if testing.Short() {
		t.Skip("database test; skipped under -short")
	}
	dsn := os.Getenv(EnvDatabaseURL)
	if dsn == "" {
		if os.Getenv(EnvDatabaseRequired) != "" {
			t.Fatal(EnvDatabaseURL + " is not set, and " + EnvDatabaseRequired + " says this run needs a database")
		}
		t.Skip(EnvDatabaseURL + " not set")
	}
	return dsn
}

var (
	migrateOnce sync.Once
	errMigrate  error
)

// Open returns a pool on the test database with the schema migrated to the
// latest version, closed when t ends. Without a database it skips or fails t,
// as URL does. It does not clear any data: use Pool for that, unless the test
// manages its own rows.
func Open(t *testing.T) *pgxpool.Pool {
	t.Helper()
	dsn := URL(t)
	// Migrating is idempotent but not free; once per test binary is enough.
	migrateOnce.Do(func() {
		errMigrate = db.Migrate(dsn, slog.New(slog.DiscardHandler))
	})
	if errMigrate != nil {
		t.Fatalf("migrate: %v", errMigrate)
	}
	pool, err := pgxpool.New(context.Background(), dsn)
	if err != nil {
		t.Fatalf("connect to test database: %v", err)
	}
	t.Cleanup(pool.Close)
	return pool
}

// Pool is Open followed by ResetDB: a migrated pool with every data table
// empty and only non-test users left.
func Pool(t *testing.T) *pgxpool.Pool {
	t.Helper()
	pool := Open(t)
	ResetDB(t, pool)
	return pool
}
