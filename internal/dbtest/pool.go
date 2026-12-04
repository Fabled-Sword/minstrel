package dbtest

import (
	"context"
	"io"
	"log/slog"
	"os"
	"sync"
	"testing"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/Fabled-Sword/minstrel/internal/db"
)

// EnvDatabaseURL names the variable holding the Postgres DSN integration
// tests run against. Without it, every test that asks for a pool skips.
const EnvDatabaseURL = "MINSTREL_TEST_DATABASE_URL"

var (
	migrateOnce sync.Once
	errMigrate  error
)

// Open returns a pool on the test database with the schema migrated to the
// latest version, closed when t ends. It skips t under -short or when
// MINSTREL_TEST_DATABASE_URL is unset. It does not clear any data: use Pool
// for that, unless the test manages its own rows.
func Open(t *testing.T) *pgxpool.Pool {
	t.Helper()
	if testing.Short() {
		t.Skip("skipping integration test in -short mode")
	}
	dsn := os.Getenv(EnvDatabaseURL)
	if dsn == "" {
		t.Skip(EnvDatabaseURL + " not set")
	}
	// Migrating is idempotent but not free; once per test binary is enough.
	migrateOnce.Do(func() {
		errMigrate = db.Migrate(dsn, slog.New(slog.NewTextHandler(io.Discard, nil)))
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
