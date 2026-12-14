package subsonic

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgtype"
)

func TestIndexLetter(t *testing.T) {
	cases := map[string]string{
		"Signal Tower":   "S",
		"the lanterns":   "T",
		"  marble":       "M",
		"4 Cent Wonders": "#",
		"":               "?",
		"*SYNCH":         "?",
		"Éowyn":          "?",
	}
	for in, want := range cases {
		if got := indexLetter(in); got != want {
			t.Errorf("indexLetter(%q) = %q, want %q", in, got, want)
		}
	}
}

func TestContentTypeForFormat(t *testing.T) {
	cases := map[string]string{
		"mp3":     "audio/mpeg",
		"MP3":     "audio/mpeg",
		"flac":    "audio/flac",
		"ogg":     "audio/ogg",
		"oga":     "audio/ogg",
		"opus":    "audio/opus",
		"m4a":     "audio/mp4",
		"aac":     "audio/mp4",
		"wav":     "audio/wav",
		"unknown": "application/octet-stream",
	}
	for in, want := range cases {
		if got := contentTypeForFormat(in); got != want {
			t.Errorf("contentTypeForFormat(%q) = %q, want %q", in, got, want)
		}
	}
}

func TestTimestamptzToRFC3339(t *testing.T) {
	ts := pgtype.Timestamptz{
		Valid: true,
		Time:  time.Date(2026, 1, 2, 3, 4, 5, 0, time.UTC),
	}
	if got := timestamptzToRFC3339(ts); got != "2026-01-02T03:04:05Z" {
		t.Errorf("rfc3339 = %q", got)
	}
	if got := timestamptzToRFC3339(pgtype.Timestamptz{}); got != "" {
		t.Errorf("rfc3339(zero) = %q, want empty", got)
	}
}

func TestAtoiDefault(t *testing.T) {
	cases := []struct {
		in   string
		def  int
		want int
	}{
		{"", 7, 7},
		{"42", 0, 42},
		{"  12 ", 0, 12},
		{"junk", 99, 99},
	}
	for _, c := range cases {
		if got := atoiDefault(c.in, c.def); got != c.want {
			t.Errorf("atoiDefault(%q,%d) = %d, want %d", c.in, c.def, got, c.want)
		}
	}
}

func TestClampInt(t *testing.T) {
	if got := clampInt(5, 1, 10); got != 5 {
		t.Errorf("in-range = %d", got)
	}
	if got := clampInt(-3, 1, 10); got != 1 {
		t.Errorf("below = %d", got)
	}
	if got := clampInt(99, 1, 10); got != 10 {
		t.Errorf("above = %d", got)
	}
}

func TestRequireID(t *testing.T) {
	ask := func(query string) (pgtype.UUID, bool, *Error) {
		rec := httptest.NewRecorder()
		id, ok := requireID(rec, httptest.NewRequest(http.MethodGet, "/rest/getAlbum?f=json"+query, nil), "Album not found")
		if ok {
			return id, ok, nil
		}
		var payload struct {
			Resp struct {
				Error *Error `json:"error"`
			} `json:"subsonic-response"`
		}
		if err := json.Unmarshal(rec.Body.Bytes(), &payload); err != nil {
			t.Fatalf("unmarshal: %v — body=%s", err, rec.Body)
		}
		return id, ok, payload.Resp.Error
	}

	if _, ok, e := ask(""); ok || e == nil || e.Code != ErrMissingParameter {
		t.Errorf("no id: ok=%v error=%+v, want error %d", ok, e, ErrMissingParameter)
	}
	if _, ok, e := ask("&id=not-a-uuid"); ok || e == nil || e.Code != ErrDataNotFound || e.Message != "Album not found" {
		t.Errorf("malformed id: ok=%v error=%+v, want error %d \"Album not found\"", ok, e, ErrDataNotFound)
	}
	const good = "6ba7b810-9dad-11d1-80b4-00c04fd430c8"
	if id, ok, _ := ask("&id=" + good); !ok || id.String() != good {
		t.Errorf("good id: ok=%v id=%s", ok, id.String())
	}
}
