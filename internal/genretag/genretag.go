// Package genretag reads a track's stored genre, one string that can name
// several genres.
package genretag

import "strings"

// Split returns the genres a track's genre string names. Tag editors join
// several genres with ";" or ","; each piece is trimmed and empty pieces are
// dropped, so a nil or blank genre gives none. A genre without either
// separator comes back whole.
func Split(genre *string) []string {
	if genre == nil {
		return nil
	}
	parts := strings.FieldsFunc(*genre, func(r rune) bool { return r == ';' || r == ',' })
	out := make([]string, 0, len(parts))
	for _, p := range parts {
		if p = strings.TrimSpace(p); p != "" {
			out = append(out, p)
		}
	}
	return out
}
