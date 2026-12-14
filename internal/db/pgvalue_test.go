package db

import (
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgtype"
)

func TestParseUUID_ReadsWhatStringWrites(t *testing.T) {
	for _, in := range []string{"6ba7b810-9dad-11d1-80b4-00c04fd430c8", "00000000-0000-0000-0000-000000000001"} {
		u, ok := ParseUUID(in)
		if !ok {
			t.Fatalf("ParseUUID(%q) failed", in)
		}
		if got := u.String(); got != in {
			t.Errorf("ParseUUID(%q).String() = %q", in, got)
		}
	}
	for _, in := range []string{"", "not-a-uuid", "xxx"} {
		if _, ok := ParseUUID(in); ok {
			t.Errorf("ParseUUID(%q) unexpectedly ok", in)
		}
	}
}

func TestYear(t *testing.T) {
	d := pgtype.Date{Valid: true, Time: time.Date(1997, 6, 16, 0, 0, 0, 0, time.UTC)}
	if got := Year(d); got != 1997 {
		t.Errorf("Year = %d, want 1997", got)
	}
	if got := Year(pgtype.Date{}); got != 0 {
		t.Errorf("Year(unset) = %d, want 0", got)
	}
}
