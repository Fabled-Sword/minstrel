package dbtest

import (
	"context"
	"testing"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgconn"
	"github.com/jackc/pgx/v5/pgtype"
)

// DB is what Fixtures writes through: a pool, a connection or a transaction.
type DB interface {
	Exec(ctx context.Context, sql string, args ...any) (pgconn.CommandTag, error)
	QueryRow(ctx context.Context, sql string, args ...any) pgx.Row
}

// Fixtures writes a test's own rows and fails the test on any error, so a
// test reads as its data rather than its error handling:
//
//	fx := dbtest.On(t, pool)
//	artist := fx.One(`INSERT INTO artists (name, sort_name) VALUES ('A', 'a') RETURNING id`)
//	fx.Exec(`UPDATE artists SET artist_thumb_path = $2 WHERE id = $1`, artist, path)
//	if n := fx.Count(`SELECT count(*) FROM artists`); n != 1 { … }
type Fixtures struct {
	t  testing.TB
	db DB
}

// On returns Fixtures writing through db for t.
func On(t testing.TB, db DB) Fixtures { return Fixtures{t: t, db: db} }

// One runs a statement that returns one uuid, usually an INSERT … RETURNING
// id, and returns it.
func (f Fixtures) One(sql string, args ...any) pgtype.UUID {
	f.t.Helper()
	var id pgtype.UUID
	if err := f.db.QueryRow(context.Background(), sql, args...).Scan(&id); err != nil {
		f.t.Fatalf("%s: %v", sql, err)
	}
	return id
}

// Exec runs a statement.
func (f Fixtures) Exec(sql string, args ...any) {
	f.t.Helper()
	if _, err := f.db.Exec(context.Background(), sql, args...); err != nil {
		f.t.Fatalf("%s: %v", sql, err)
	}
}

// Count runs a query that returns one number, usually a SELECT count(*).
func (f Fixtures) Count(sql string, args ...any) int {
	f.t.Helper()
	var n int
	if err := f.db.QueryRow(context.Background(), sql, args...).Scan(&n); err != nil {
		f.t.Fatalf("%s: %v", sql, err)
	}
	return n
}
