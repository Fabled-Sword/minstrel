package db

import "github.com/jackc/pgx/v5/pgtype"

// ParseUUID reads an id from a request: the hyphenated form
// pgtype.UUID.String() writes, or raw hex. It reports false on anything
// else, which a handler answers as "not found".
func ParseUUID(s string) (pgtype.UUID, bool) {
	var u pgtype.UUID
	if err := u.Scan(s); err != nil {
		return pgtype.UUID{}, false
	}
	return u, u.Valid
}

// Year is the year of d, or 0 when d is unset: an album's release date is
// optional.
func Year(d pgtype.Date) int {
	if !d.Valid {
		return 0
	}
	return d.Time.Year()
}
