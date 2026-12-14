package coverart

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"sync/atomic"
	"testing"
	"time"

	"github.com/Fabled-Sword/minstrel/internal/providers"
)

// newLastfmTestProvider returns a fresh enabled provider configured
// with the given base URL and API key, and restores lastfmBaseURL on
// test cleanup.
func newLastfmTestProvider(t *testing.T, baseURL, key string) *lastfmProvider {
	t.Helper()
	prevBase := lastfmBaseURL
	lastfmBaseURL = baseURL
	t.Cleanup(func() { lastfmBaseURL = prevBase })

	p := &lastfmProvider{client: providers.NewHTTPClient(providers.HTTPOptions{Name: "lastfm", HTTPClient: &http.Client{Timeout: 5 * time.Second}, BaseBackoff: time.Millisecond})}
	_ = p.Configure(ProviderSettings{Enabled: true, APIKey: key})
	return p
}

// ── Identity / metadata ──────────────────────────────────────────────────────

// ── FetchArtistArt — happy paths ─────────────────────────────────────────────

func TestLastfm_FetchArtistArt_ByMBID(t *testing.T) {
	mux := http.NewServeMux()
	srv := httptest.NewServer(mux)
	defer srv.Close()

	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Query().Get("mbid") == "" {
			t.Error("expected mbid= query param, got none")
		}
		imgURL := "http://" + r.Host + "/img/a.jpg"
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"artist":{"name":"Signal Tower","image":[
			{"#text":"` + imgURL + `","size":"extralarge"}
		]}}`))
	})
	mux.HandleFunc("/img/", func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "image/jpeg")
		_, _ = w.Write([]byte("artist-bytes"))
	})

	p := newLastfmTestProvider(t, srv.URL+"/", "test-key")
	thumb, fanart, err := p.FetchArtistArt(context.Background(), ArtistRef{
		MBID: "0a11ce00-0000-4000-8000-000000000003",
		Name: "Signal Tower",
	})
	if err != nil {
		t.Fatalf("err = %v, want nil", err)
	}
	if string(thumb) != "artist-bytes" {
		t.Errorf("thumb = %q, want artist-bytes", thumb)
	}
	if fanart != nil {
		t.Errorf("fanart = %v, want nil (Last.fm has no separate fanart)", fanart)
	}
}

func TestLastfm_FetchArtistArt_ByName(t *testing.T) {
	mux := http.NewServeMux()
	srv := httptest.NewServer(mux)
	defer srv.Close()

	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Query().Get("mbid") != "" {
			t.Error("expected no mbid= when MBID is empty, got one")
		}
		if r.URL.Query().Get("artist") == "" {
			t.Error("expected artist= query param, got none")
		}
		imgURL := "http://" + r.Host + "/img/b.jpg"
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"artist":{"name":"Höla","image":[
			{"#text":"` + imgURL + `","size":"large"}
		]}}`))
	})
	mux.HandleFunc("/img/", func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "image/jpeg")
		_, _ = w.Write([]byte("hola-bytes"))
	})

	p := newLastfmTestProvider(t, srv.URL+"/", "test-key")
	thumb, _, err := p.FetchArtistArt(context.Background(), ArtistRef{Name: "Höla"})
	if err != nil {
		t.Fatalf("err = %v, want nil", err)
	}
	if string(thumb) != "hola-bytes" {
		t.Errorf("thumb = %q, want hola-bytes", thumb)
	}
}

// ── FetchArtistArt — error/edge paths ────────────────────────────────────────

func TestLastfm_FetchArtistArt_PlaceholderImage(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"artist":{"name":"X","image":[
			{"#text":"https://lastfm.freetls.fastly.net/i/u/300x300/2a96cbd8b46e442fc41c2b86b821562f.png","size":"large"}
		]}}`))
	}))
	defer srv.Close()

	p := newLastfmTestProvider(t, srv.URL+"/", "test-key")
	_, _, err := p.FetchArtistArt(context.Background(), ArtistRef{Name: "X"})
	if !errors.Is(err, ErrNotFound) {
		t.Errorf("err = %v, want ErrNotFound for placeholder image", err)
	}
}

func TestLastfm_FetchArtistArt_EmptyImageArray(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"artist":{"name":"Noimages","image":[]}}`))
	}))
	defer srv.Close()

	p := newLastfmTestProvider(t, srv.URL+"/", "test-key")
	_, _, err := p.FetchArtistArt(context.Background(), ArtistRef{Name: "Noimages"})
	if !errors.Is(err, ErrNotFound) {
		t.Errorf("err = %v, want ErrNotFound for empty image array", err)
	}
}

func TestLastfm_FetchArtistArt_ErrorResponse(t *testing.T) {
	// Last.fm error response: {"error": 6, "message": "Artist not found"}
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"error":6,"message":"Artist not found"}`))
	}))
	defer srv.Close()

	p := newLastfmTestProvider(t, srv.URL+"/", "test-key")
	_, _, err := p.FetchArtistArt(context.Background(), ArtistRef{Name: "Ghost"})
	if !errors.Is(err, ErrNotFound) {
		t.Errorf("err = %v, want ErrNotFound for Last.fm error response", err)
	}
}

// Last.fm answers "not found" without a request when it is switched off, has
// no key, or is given nothing to look up, rather than failing on the network.
func TestLastfm_AnswersNotFoundWithoutAsking(t *testing.T) {
	provider := func(enabled bool, key string) *lastfmProvider {
		p := &lastfmProvider{client: providers.NewHTTPClient(providers.HTTPOptions{Name: "lastfm",
			HTTPClient: &http.Client{Timeout: 5 * time.Second}, BaseBackoff: time.Millisecond})}
		_ = p.Configure(ProviderSettings{Enabled: enabled, APIKey: key})
		return p
	}
	ctx := context.Background()
	album := AlbumRef{ArtistName: "X", AlbumTitle: "Y"}
	for _, tc := range []struct {
		name string
		call func() error
	}{
		{"artist art with no key", func() error { _, _, err := provider(true, "").FetchArtistArt(ctx, ArtistRef{Name: "X"}); return err }},
		{"artist art while off", func() error { _, _, err := provider(false, "k").FetchArtistArt(ctx, ArtistRef{Name: "X"}); return err }},
		{"artist art with no name or MBID", func() error { _, _, err := provider(true, "k").FetchArtistArt(ctx, ArtistRef{}); return err }},
		{"album cover with no key", func() error { _, err := provider(true, "").FetchAlbumCover(ctx, album); return err }},
		{"album cover while off", func() error { _, err := provider(false, "k").FetchAlbumCover(ctx, album); return err }},
	} {
		if err := tc.call(); !errors.Is(err, ErrNotFound) {
			t.Errorf("%s: err = %v, want ErrNotFound", tc.name, err)
		}
	}
}

func TestLastfm_FetchArtistArt_5xxTransient(t *testing.T) {
	var attempts atomic.Int32
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		attempts.Add(1)
		w.WriteHeader(http.StatusInternalServerError)
	}))
	defer srv.Close()

	p := newLastfmTestProvider(t, srv.URL+"/", "test-key")
	_, _, err := p.FetchArtistArt(context.Background(), ArtistRef{Name: "X"})
	if !errors.Is(err, ErrTransient) {
		t.Errorf("err = %v, want ErrTransient on 500", err)
	}
	if attempts.Load() < 2 {
		t.Errorf("attempts = %d, want >= 2 (retry should have run)", attempts.Load())
	}
}

// ── FetchAlbumCover — happy path ─────────────────────────────────────────────

func TestLastfm_FetchAlbumCover_Success(t *testing.T) {
	mux := http.NewServeMux()
	srv := httptest.NewServer(mux)
	defer srv.Close()

	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		imgURL := "http://" + r.Host + "/img/c.jpg"
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"album":{"name":"OK Calculator","image":[
			{"#text":"` + imgURL + `","size":"mega"}
		]}}`))
	})
	mux.HandleFunc("/img/", func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "image/jpeg")
		_, _ = w.Write([]byte("album-bytes"))
	})

	p := newLastfmTestProvider(t, srv.URL+"/", "test-key")
	body, err := p.FetchAlbumCover(context.Background(), AlbumRef{
		ArtistName: "Signal Tower",
		AlbumTitle: "OK Calculator",
	})
	if err != nil {
		t.Fatalf("err = %v, want nil", err)
	}
	if string(body) != "album-bytes" {
		t.Errorf("body = %q, want album-bytes", body)
	}
}

func TestLastfm_FetchAlbumCover_WithMBIDHint(t *testing.T) {
	mux := http.NewServeMux()
	srv := httptest.NewServer(mux)
	defer srv.Close()

	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Query().Get("mbid") == "" {
			t.Error("expected mbid= hint in album query, got none")
		}
		imgURL := "http://" + r.Host + "/img/d.jpg"
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"album":{"name":"Kid B","image":[
			{"#text":"` + imgURL + `","size":"extralarge"}
		]}}`))
	})
	mux.HandleFunc("/img/", func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "image/jpeg")
		_, _ = w.Write([]byte("kida-bytes"))
	})

	p := newLastfmTestProvider(t, srv.URL+"/", "test-key")
	body, err := p.FetchAlbumCover(context.Background(), AlbumRef{
		MBID:       "0a11ce00-0000-4000-8000-000000000004",
		ArtistName: "Signal Tower",
		AlbumTitle: "Kid B",
	})
	if err != nil {
		t.Fatalf("err = %v, want nil", err)
	}
	if string(body) != "kida-bytes" {
		t.Errorf("body = %q, want kida-bytes", body)
	}
}

// ── FetchAlbumCover — missing fields ─────────────────────────────────────────

func TestLastfm_FetchAlbumCover_MissingFields(t *testing.T) {
	p := &lastfmProvider{client: providers.NewHTTPClient(providers.HTTPOptions{Name: "lastfm", HTTPClient: &http.Client{Timeout: 5 * time.Second}, BaseBackoff: time.Millisecond})}
	_ = p.Configure(ProviderSettings{Enabled: true, APIKey: "test-key"})

	cases := []AlbumRef{
		{},                // nothing
		{ArtistName: "X"}, // no title
		{AlbumTitle: "Y"}, // no artist
	}
	for _, ref := range cases {
		_, err := p.FetchAlbumCover(context.Background(), ref)
		if !errors.Is(err, ErrNotFound) {
			t.Errorf("ref=%+v err=%v, want ErrNotFound", ref, err)
		}
	}
}

// ── Rate-limit serialization ─────────────────────────────────────────────────

// lastfmTestPeriod is providers.LastfmPacer's spacing.
const lastfmTestPeriod = 250 * time.Millisecond

func TestLastfm_RateLimit_Serializes(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		// Return error=6 so both calls resolve to ErrNotFound cleanly.
		_, _ = w.Write([]byte(`{"error":6,"message":"not found"}`))
	}))
	defer srv.Close()

	prevBase := lastfmBaseURL
	lastfmBaseURL = srv.URL + "/"
	t.Cleanup(func() { lastfmBaseURL = prevBase })

	// Build a provider WITH a fresh production-rate pacer so this test can
	// verify the pacing actually serializes. Other tests use
	// newLastfmTestProvider, which doesn't pace, for speed.
	p := &lastfmProvider{client: providers.NewHTTPClient(providers.HTTPOptions{
		Name:        "lastfm",
		HTTPClient:  &http.Client{Timeout: 5 * time.Second},
		Pacer:       providers.NewInterval(lastfmTestPeriod),
		BaseBackoff: time.Millisecond,
	})}
	_ = p.Configure(ProviderSettings{Enabled: true, APIKey: "test-key"})

	start := time.Now()
	_, _, _ = p.FetchArtistArt(context.Background(), ArtistRef{Name: "A"})
	_, _, _ = p.FetchArtistArt(context.Background(), ArtistRef{Name: "B"})
	elapsed := time.Since(start)

	if elapsed < lastfmTestPeriod {
		t.Errorf("two back-to-back calls completed in %v, want at least %v (rate-limit didn't serialize)",
			elapsed, lastfmTestPeriod)
	}
}

// ── isLastfmPlaceholder — unit tests ─────────────────────────────────────────

func TestIsLastfmPlaceholder(t *testing.T) {
	cases := []struct {
		name   string
		rawURL string
		want   bool
	}{
		{
			name:   "known artist star hash (png)",
			rawURL: "https://lastfm.freetls.fastly.net/i/u/300x300/2a96cbd8b46e442fc41c2b86b821562f.png",
			want:   true,
		},
		{
			name:   "known album cover hash (jpg)",
			rawURL: "https://lastfm.freetls.fastly.net/i/u/300x300/c6f59c1e5e7240a4c0d427abd71f3dbb.jpg",
			want:   true,
		},
		{
			name:   "unknown (real) hash",
			rawURL: "https://lastfm.freetls.fastly.net/i/u/300x300/abcdef1234567890abcdef1234567890.jpg",
			want:   false,
		},
		{
			name:   "uppercase known hash is still detected",
			rawURL: "https://lastfm.freetls.fastly.net/i/u/300x300/2A96CBD8B46E442FC41C2B86B821562F.png",
			want:   true,
		},
		{
			name:   "malformed URL does not panic",
			rawURL: "://not a valid url",
			want:   false,
		},
		{
			name:   "URL with query string and fragment",
			rawURL: "https://lastfm.freetls.fastly.net/i/u/300x300/2a96cbd8b46e442fc41c2b86b821562f.png?size=large#section",
			want:   true,
		},
		{
			name:   "empty URL",
			rawURL: "",
			want:   false,
		},
		{
			name:   "hash in path prefix, not basename, does not match",
			rawURL: "https://lastfm.freetls.fastly.net/2a96cbd8b46e442fc41c2b86b821562f/real_image.jpg",
			want:   false,
		},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			got := isLastfmPlaceholder(tc.rawURL)
			if got != tc.want {
				t.Errorf("isLastfmPlaceholder(%q) = %v, want %v", tc.rawURL, got, tc.want)
			}
		})
	}
}

// ── pickLargestImage — unit tests ────────────────────────────────────────────

func TestPickLargestImage(t *testing.T) {
	cases := []struct {
		name string
		imgs []lastfmImage
		want string
	}{
		{
			name: "mega preferred over all others",
			imgs: []lastfmImage{
				{Text: "http://small", Size: "small"},
				{Text: "http://mega", Size: "mega"},
				{Text: "http://large", Size: "large"},
			},
			want: "http://mega",
		},
		{
			name: "extralarge when no mega",
			imgs: []lastfmImage{
				{Text: "http://extralarge", Size: "extralarge"},
				{Text: "http://large", Size: "large"},
			},
			want: "http://extralarge",
		},
		{
			name: "large when no mega or extralarge",
			imgs: []lastfmImage{
				{Text: "http://large", Size: "large"},
				{Text: "http://medium", Size: "medium"},
			},
			want: "http://large",
		},
		{
			name: "medium fallback",
			imgs: []lastfmImage{
				{Text: "http://medium", Size: "medium"},
				{Text: "http://small", Size: "small"},
			},
			want: "http://medium",
		},
		{
			name: "small last resort",
			imgs: []lastfmImage{
				{Text: "http://small", Size: "small"},
			},
			want: "http://small",
		},
		{
			name: "empty array returns empty",
			imgs: []lastfmImage{},
			want: "",
		},
		{
			name: "entries with empty text are skipped",
			imgs: []lastfmImage{
				{Text: "", Size: "mega"},
				{Text: "http://large", Size: "large"},
			},
			want: "http://large",
		},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			got := pickLargestImage(tc.imgs)
			if got != tc.want {
				t.Errorf("pickLargestImage() = %q, want %q", got, tc.want)
			}
		})
	}
}

// A rate-limit answer in a 200 body is retried later, not read as "no art".
func TestLastfm_RateLimitCodeIsTransient(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"error":29,"message":"Rate limit exceeded"}`))
	}))
	defer srv.Close()
	p := newLastfmTestProvider(t, srv.URL+"/", "test-key")
	if _, err := p.FetchAlbumCover(context.Background(), AlbumRef{ArtistName: "A", AlbumTitle: "B"}); !errors.Is(err, ErrTransient) {
		t.Fatalf("err = %v, want ErrTransient", err)
	}
}
