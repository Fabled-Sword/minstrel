package listenbrainz

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func newTestClient(handler http.HandlerFunc) (*Client, *httptest.Server) {
	srv := httptest.NewServer(handler)
	return &Client{BaseURL: srv.URL, LabsBaseURL: srv.URL, HTTP: srv.Client()}, srv
}

func TestClient_SubmitListens_Success(t *testing.T) {
	var seenPath, seenAuth, seenBody string
	c, srv := newTestClient(func(w http.ResponseWriter, r *http.Request) {
		seenPath = r.URL.Path
		seenAuth = r.Header.Get("Authorization")
		buf := make([]byte, 4096)
		n, _ := r.Body.Read(buf)
		seenBody = string(buf[:n])
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write([]byte(`{"status":"ok"}`))
	})
	defer srv.Close()

	listens := []Listen{{
		ListenedAt: 1700000000,
		Track: Track{
			ArtistName:  "Marlo Davies",
			TrackName:   "So Then",
			ReleaseName: "Kind of Grey",
			DurationMs:  545000,
		},
	}}
	if err := c.SubmitListens(context.Background(), "tk", listens); err != nil {
		t.Fatalf("err: %v", err)
	}
	if seenPath != "/1/submit-listens" {
		t.Errorf("path = %q, want /1/submit-listens", seenPath)
	}
	if seenAuth != "Token tk" {
		t.Errorf("auth = %q, want %q", seenAuth, "Token tk")
	}
	if !strings.Contains(seenBody, `"track_name":"So Then"`) {
		t.Errorf("body missing track_name: %s", seenBody)
	}
	if !strings.Contains(seenBody, `"artist_name":"Marlo Davies"`) {
		t.Errorf("body missing artist_name: %s", seenBody)
	}
}

func TestClient_SubmitListens_NetworkFailure_ReturnsErrTransient(t *testing.T) {
	c := &Client{BaseURL: "http://127.0.0.1:1", HTTP: &http.Client{Timeout: 100 * time.Millisecond}}
	err := c.SubmitListens(context.Background(), "tk", []Listen{{}})
	if !errors.Is(err, ErrTransient) {
		t.Errorf("err = %v, want ErrTransient", err)
	}
}

func TestClient_SubmitListens_PayloadTypeImportForBatch(t *testing.T) {
	var seenBody string
	c, srv := newTestClient(func(w http.ResponseWriter, r *http.Request) {
		buf := make([]byte, 4096)
		n, _ := r.Body.Read(buf)
		seenBody = string(buf[:n])
		w.WriteHeader(http.StatusOK)
	})
	defer srv.Close()
	_ = c.SubmitListens(context.Background(), "tk", []Listen{
		{ListenedAt: 1, Track: Track{ArtistName: "A", TrackName: "X"}},
		{ListenedAt: 2, Track: Track{ArtistName: "B", TrackName: "Y"}},
	})
	if !strings.Contains(seenBody, `"listen_type":"import"`) {
		t.Errorf("batch body missing listen_type=import: %s", seenBody)
	}
}

func TestClient_SubmitListens_PayloadTypeSingleForOne(t *testing.T) {
	var seenBody string
	c, srv := newTestClient(func(w http.ResponseWriter, r *http.Request) {
		buf := make([]byte, 4096)
		n, _ := r.Body.Read(buf)
		seenBody = string(buf[:n])
		w.WriteHeader(http.StatusOK)
	})
	defer srv.Close()
	_ = c.SubmitListens(context.Background(), "tk", []Listen{
		{ListenedAt: 1, Track: Track{ArtistName: "A", TrackName: "X"}},
	})
	if !strings.Contains(seenBody, `"listen_type":"single"`) {
		t.Errorf("single body missing listen_type=single: %s", seenBody)
	}
}

func TestClient_SubmitListens_OmitsEmptyMBIDs(t *testing.T) {
	var seenBody string
	c, srv := newTestClient(func(w http.ResponseWriter, r *http.Request) {
		buf := make([]byte, 4096)
		n, _ := r.Body.Read(buf)
		seenBody = string(buf[:n])
		w.WriteHeader(http.StatusOK)
	})
	defer srv.Close()
	_ = c.SubmitListens(context.Background(), "tk", []Listen{
		{ListenedAt: 1, Track: Track{ArtistName: "A", TrackName: "X"}},
	})
	if strings.Contains(seenBody, "recording_mbid") {
		t.Errorf("body should omit empty recording_mbid: %s", seenBody)
	}
}

// Each call answers ListenBrainz's refusals the same way, and the scrobble
// worker acts on that answer: a bad token disables the user's scrobbling, a
// bad request drops the listen, a server error retries with backoff, and a
// rate limit waits as long as Retry-After says without counting an attempt.
func TestClient_RefusalsMapToWhatTheWorkerDoes(t *testing.T) {
	calls := map[string]func(*Client) error{
		"submit": func(c *Client) error { return c.SubmitListens(context.Background(), "tk", []Listen{{}}) },
		"similar recordings": func(c *Client) error {
			_, err := c.SimilarRecordings(context.Background(), "abc", 100)
			return err
		},
		"similar artists": func(c *Client) error {
			_, err := c.SimilarArtists(context.Background(), "abc", 100)
			return err
		},
	}
	for name, call := range calls {
		for _, tc := range []struct {
			status int
			want   error
		}{
			{http.StatusUnauthorized, ErrAuth},
			{http.StatusBadRequest, ErrPermanent},
			{http.StatusServiceUnavailable, ErrTransient},
			{http.StatusTooManyRequests, nil}, // a *RetryAfterError
		} {
			c, srv := newTestClient(func(w http.ResponseWriter, _ *http.Request) {
				w.Header().Set("Retry-After", "60")
				w.WriteHeader(tc.status)
			})
			err := call(c)
			srv.Close()
			if tc.want != nil {
				if !errors.Is(err, tc.want) {
					t.Errorf("%s, HTTP %d: err = %v, want %v", name, tc.status, err, tc.want)
				}
				continue
			}
			var ra *RetryAfterError
			if !errors.As(err, &ra) || ra.Wait != 60*time.Second {
				t.Errorf("%s, HTTP %d: err = %v, want a 60s RetryAfterError", name, tc.status, err)
			}
		}
	}
}

// The similarity lookups ask ListenBrainz Labs for one MBID by query
// parameter, name the algorithm, and read each result's MBID and score.
func TestClient_SimilarLookupsAskLabsAndReadTheScores(t *testing.T) {
	type first struct {
		mbid  string
		score float64
		n     int
	}
	for _, tc := range []struct {
		name, path, param, body string
		call                    func(*Client) (first, error)
		want                    first
	}{
		{"recordings", "/similar-recordings/json", "recording_mbids=abc",
			`[{"recording_mbid": "11111111-1111-1111-1111-111111111111", "score": 0.95},
			  {"recording_mbid": "22222222-2222-2222-2222-222222222222", "score": 0.80}]`,
			func(c *Client) (first, error) {
				out, err := c.SimilarRecordings(context.Background(), "abc", 100)
				if err != nil || len(out) == 0 {
					return first{n: len(out)}, err
				}
				return first{out[0].MBID, out[0].Score, len(out)}, nil
			},
			first{"11111111-1111-1111-1111-111111111111", 0.95, 2}},
		{"artists", "/similar-artists/json", "artist_mbids=abc",
			`[{"artist_mbid": "33333333-3333-3333-3333-333333333333", "score": 0.91},
			  {"artist_mbid": "44444444-4444-4444-4444-444444444444", "score": 0.72}]`,
			func(c *Client) (first, error) {
				out, err := c.SimilarArtists(context.Background(), "abc", 100)
				if err != nil || len(out) == 0 {
					return first{n: len(out)}, err
				}
				return first{out[0].MBID, out[0].Score, len(out)}, nil
			},
			first{"33333333-3333-3333-3333-333333333333", 0.91, 2}},
	} {
		var seenURL string
		c, srv := newTestClient(func(w http.ResponseWriter, r *http.Request) {
			seenURL = r.URL.String()
			_, _ = w.Write([]byte(tc.body))
		})
		got, err := tc.call(c)
		srv.Close()
		if err != nil || got != tc.want {
			t.Errorf("%s: got %+v, %v; want %+v", tc.name, got, err, tc.want)
		}
		for _, part := range []string{tc.path, tc.param, "algorithm="} {
			if !strings.Contains(seenURL, part) {
				t.Errorf("%s: URL %q lacks %q", tc.name, seenURL, part)
			}
		}
	}
}
