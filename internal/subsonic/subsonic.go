// Package subsonic implements a Subsonic-compatible REST API surface under
// /rest. It exists for third-party Subsonic clients (Symfonium, Substreamer,
// DSub, Tempo, play:Sub, …). Minstrel's own clients use the native /api/*
// surface, which has modern auth; /rest/* retains Subsonic's legacy auth for
// compatibility only. See docs/auth.md for the security posture.
package subsonic

import (
	"log/slog"
	"net/http"

	"github.com/go-chi/chi/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/Fabled-Sword/minstrel/internal/auth"
	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
	"github.com/Fabled-Sword/minstrel/internal/eventbus"
	"github.com/Fabled-Sword/minstrel/internal/playevents"
	"github.com/Fabled-Sword/minstrel/internal/playlists"
	"github.com/Fabled-Sword/minstrel/internal/recommendation"
)

// Mount attaches Subsonic handlers at /rest on r. Endpoints are exposed at
// both /rest/foo and /rest/foo.view because client conventions vary. Both
// GET and POST are accepted; Subsonic's auth params live in the query string
// either way.
//
// hops is the live trusted-proxy depth, read per request so an admin change
// applies without a restart; it locates the caller for the auth throttle.
//
// picker and lists answer the methods that serve Minstrel's choices:
// getRandomSongs and getSimilarSongs from the picker that Minstrel's own
// radio uses, and getPlaylists from the playlist service, daily mixes
// included.
//
// startScan starts a library scan for an admin's startScan; nil leaves the
// method answering that scanning is not available.
//
// bus carries a star or unstar made here to the web and Android apps, as
// the native like endpoints do; nil tells no one.
func Mount(r chi.Router, pool *pgxpool.Pool, logger *slog.Logger, cfg Config, events *playevents.Writer, bus *eventbus.Bus, hops func() int, picker *recommendation.Picker, lists *playlists.Service, startScan StartScan) {
	b := &browseHandlers{pool: pool}
	recall := newMixRecall()
	m := newMediaHandlers(pool, events, logger)
	m.recall = recall
	m.bus = bus
	u := &userHandlers{lookup: dbq.New(pool).GetUserByUsername, list: dbq.New(pool).ListUsers}
	sc := &scanHandlers{pool: pool, start: startScan}
	p := &pickHandlers{pool: pool, picker: picker, playlists: lists, logger: logger, recall: recall}
	r.Route("/rest", func(rest chi.Router) {
		// The one method the OpenSubsonic spec has answer without credentials.
		register(rest, "/getOpenSubsonicExtensions", handleGetOpenSubsonicExtensions)
		rest.Group(func(sub chi.Router) {
			sub.Use(Middleware(pool, cfg, auth.NewLoginGuard(), hops))
			mountAuthed(sub, b, m, u, p, sc)
		})
		// Subsonic clients expect every /rest/* miss to come back as a
		// Subsonic-shaped error envelope, not chi's plain-text 404. Without
		// this, hitting an unimplemented method (Feishin's first-login probe
		// hits getUser, getPlaylists, etc.) breaks the client's parser and
		// surfaces as a generic "failed to log in".
		rest.NotFound(func(w http.ResponseWriter, r *http.Request) {
			WriteFail(w, r, ErrGeneric, "Method not implemented")
		})
	})
}

// mountAuthed registers every method that needs a signed-in user.
func mountAuthed(sub chi.Router, b *browseHandlers, m *mediaHandlers, u *userHandlers, p *pickHandlers, sc *scanHandlers) {
	register(sub, "/ping", handlePing)
	register(sub, "/getLicense", handleGetLicense)
	register(sub, "/getMusicFolders", b.getMusicFolders)
	register(sub, "/getIndexes", b.getIndexes)
	register(sub, "/getArtists", b.getArtists)
	register(sub, "/getArtist", b.getArtist)
	register(sub, "/getAlbum", b.getAlbum)
	register(sub, "/getAlbumList2", b.getAlbumList2)
	register(sub, "/getSong", b.getSong)
	register(sub, "/search3", b.search3)
	register(sub, "/getMusicDirectory", b.getMusicDirectory)
	register(sub, "/getAlbumList", b.getAlbumList)
	register(sub, "/search2", b.search2)
	register(sub, "/getGenres", b.getGenres)
	register(sub, "/getSongsByGenre", b.getSongsByGenre)
	register(sub, "/getTopSongs", b.getTopSongs)
	register(sub, "/getPlayQueue", b.getPlayQueue)
	register(sub, "/savePlayQueue", b.savePlayQueue)
	register(sub, "/getArtistInfo", b.getArtistInfo)
	register(sub, "/getArtistInfo2", b.getArtistInfo2)
	register(sub, "/getAlbumInfo", b.getAlbumInfo)
	register(sub, "/getAlbumInfo2", b.getAlbumInfo)
	register(sub, "/getLyrics", b.getLyrics)
	register(sub, "/getLyricsBySongId", b.getLyricsBySongID)
	register(sub, "/getScanStatus", sc.getScanStatus)
	register(sub, "/startScan", sc.startScan)
	register(sub, "/setRating", m.handleSetRating)
	register(sub, "/getUsers", u.getUsers)
	register(sub, "/stream", m.handleStream)
	register(sub, "/download", m.handleDownload)
	register(sub, "/getCoverArt", m.handleGetCoverArt)
	register(sub, "/scrobble", m.handleScrobble)
	register(sub, "/star", m.handleStar)
	register(sub, "/unstar", m.handleUnstar)
	register(sub, "/getStarred", m.handleGetStarred)
	register(sub, "/getStarred2", m.handleGetStarred2)
	register(sub, "/getUser", u.getUser)
	register(sub, "/getPlaylists", p.getPlaylists)
	register(sub, "/getPlaylist", p.getPlaylist)
	register(sub, "/createPlaylist", p.createPlaylist)
	register(sub, "/updatePlaylist", p.updatePlaylist)
	register(sub, "/deletePlaylist", p.deletePlaylist)
	register(sub, "/getRandomSongs", p.getRandomSongs)
	register(sub, "/getSimilarSongs", p.getSimilarSongs)
	register(sub, "/getSimilarSongs2", p.getSimilarSongs2)
	// Features Minstrel doesn't have: an empty list, not an error
	// (opensubsonic.go says why).
	register(sub, "/getInternetRadioStations", handleEmptyInternetRadioStations)
	register(sub, "/getPodcasts", handleEmptyPodcasts)
	register(sub, "/getNewestPodcasts", handleEmptyNewestPodcasts)
	register(sub, "/getBookmarks", handleEmptyBookmarks)
	register(sub, "/getShares", handleEmptyShares)
	register(sub, "/getChatMessages", handleEmptyChatMessages)
	register(sub, "/getNowPlaying", handleEmptyNowPlaying)
}

func register(r chi.Router, path string, h func(http.ResponseWriter, *http.Request)) {
	r.Get(path, h)
	r.Post(path, h)
	r.Get(path+".view", h)
	r.Post(path+".view", h)
}
