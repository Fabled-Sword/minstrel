package taste

import (
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgtype"
)

func TestDecadeOf(t *testing.T) {
	on := func(year int) pgtype.Date {
		return pgtype.Date{Time: time.Date(year, 6, 1, 0, 0, 0, 0, time.UTC), Valid: true}
	}
	for _, c := range []struct {
		d    pgtype.Date
		want string
	}{
		{on(1999), "1990s"},
		{on(1990), "1990s"},
		{on(2000), "2000s"},
		{on(2024), "2020s"},
		{pgtype.Date{}, ""},
	} {
		if got := DecadeOf(c.d); got != c.want {
			t.Errorf("DecadeOf(%v) = %q, want %q", c.d.Time, got, c.want)
		}
	}
}
