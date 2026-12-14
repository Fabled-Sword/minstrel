package api

import (
	"net/http"
	"syscall"
	"time"

	"github.com/Fabled-Sword/minstrel/internal/apierror"
	"github.com/Fabled-Sword/minstrel/internal/buildinfo"
	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
	"github.com/Fabled-Sword/minstrel/internal/logging"
	"github.com/Fabled-Sword/minstrel/internal/ptr"
)

// The admin Overview's status sections: after the verdict, who is
// listening, what the library holds and how much room
// it has, and how the server itself is doing. One read for the page, polled
// while it is open.

type listeningView struct {
	Username    string `json:"username"`
	TrackID     string `json:"track_id"`
	Title       string `json:"title"`
	ArtistName  string `json:"artist_name"`
	AlbumID     string `json:"album_id"`
	AlbumTitle  string `json:"album_title"`
	DurationMs  int32  `json:"duration_ms"`
	StartedAt   string `json:"started_at"`
	Client      string `json:"client"`
	DeviceClass string `json:"device_class"`
}

type listeningStatusView struct {
	Now []listeningView `json:"now"`
	// The last day: how many plays, by how many people, the latest when.
	PlaysDay     int64   `json:"plays_day"`
	ListenersDay int64   `json:"listeners_day"`
	LastPlayAt   *string `json:"last_play_at"`
}

// diskView is the filesystem one library folder, or the data folder, sits
// on.
type diskView struct {
	Path string `json:"path"`
	// Data marks Minstrel's own data folder (covers, fingerprints), beside
	// the library's.
	Data       bool   `json:"data,omitempty"`
	TotalBytes uint64 `json:"total_bytes"`
	FreeBytes  uint64 `json:"free_bytes"`
	// Error says why the folder could not be read, which is itself the
	// news: a drive that did not mount.
	Error string `json:"error,omitempty"`
}

type libraryStatusView struct {
	Tracks  int64      `json:"tracks"`
	Albums  int64      `json:"albums"`
	Artists int64      `json:"artists"`
	Bytes   int64      `json:"bytes"`
	Disks   []diskView `json:"disks"`
}

type serverErrorView struct {
	At      string `json:"at"`
	Message string `json:"message"`
	Attrs   string `json:"attrs"`
}

type serverStatusView struct {
	Version   string `json:"version"`
	Channel   string `json:"channel"`
	StartedAt string `json:"started_at"`
	// Migration is the database schema's version, and Dirty whether its
	// last migration stopped part way.
	Migration int64 `json:"migration"`
	Dirty     bool  `json:"dirty"`
	// Errors is the newest few errors logged since the start, newest first;
	// ErrorCount is all of them.
	Errors     []serverErrorView `json:"errors"`
	ErrorCount int64             `json:"error_count"`
}

type adminStatusView struct {
	Listening listeningStatusView `json:"listening"`
	Library   libraryStatusView   `json:"library"`
	Server    serverStatusView    `json:"server"`
}

// overviewErrors is how many recent errors the Overview lists.
const overviewErrors = 10

// handleGetAdminStatus implements GET /api/admin/status.
func (h *handlers) handleGetAdminStatus(w http.ResponseWriter, r *http.Request) {
	q := dbq.New(h.pool)
	ctx := r.Context()
	var out adminStatusView

	now, err := q.ListListeningNow(ctx)
	if err != nil {
		h.logger.Error("admin status: listening", "err", err)
		writeErr(w, apierror.Internal(err))
		return
	}
	out.Listening.Now = make([]listeningView, 0, len(now))
	for _, p := range now {
		out.Listening.Now = append(out.Listening.Now, listeningView{
			Username: p.Username, TrackID: p.TrackID.String(), Title: p.TrackTitle,
			ArtistName: p.ArtistName, AlbumID: p.AlbumID.String(), AlbumTitle: p.AlbumTitle,
			DurationMs: p.DurationMs, StartedAt: formatTimestamp(p.StartedAt),
			Client: ptr.Deref(p.ClientID), DeviceClass: ptr.Deref(p.DeviceClass),
		})
	}
	day, err := q.PlaysLastDay(ctx)
	if err != nil {
		h.logger.Error("admin status: plays", "err", err)
		writeErr(w, apierror.Internal(err))
		return
	}
	out.Listening.PlaysDay, out.Listening.ListenersDay = day.Plays, day.Listeners
	if day.LastAt.Valid {
		at := formatTimestamp(day.LastAt)
		out.Listening.LastPlayAt = &at
	}

	lib, err := q.LibraryStatus(ctx)
	if err != nil {
		h.logger.Error("admin status: library", "err", err)
		writeErr(w, apierror.Internal(err))
		return
	}
	out.Library = libraryStatusView{Tracks: lib.Tracks, Albums: lib.Albums, Artists: lib.Artists,
		Bytes: lib.Bytes, Disks: []diskView{}}
	if h.scanner != nil {
		for _, root := range h.scanner.Roots() {
			out.Library.Disks = append(out.Library.Disks, diskOf(root))
		}
	}
	if h.dataDir != "" {
		d := diskOf(h.dataDir)
		d.Data = true
		out.Library.Disks = append(out.Library.Disks, d)
	}

	out.Server = serverStatus(logging.Errors)
	// golang-migrate's own table, outside sqlc's schema.
	if err := h.pool.QueryRow(ctx, `SELECT version, dirty FROM schema_migrations LIMIT 1`).
		Scan(&out.Server.Migration, &out.Server.Dirty); err != nil {
		h.logger.Warn("admin status: migration version", "err", err)
	}
	writeJSON(w, http.StatusOK, out)
}

// diskOf reads the size and free space of the filesystem path is on.
func diskOf(path string) diskView {
	var st syscall.Statfs_t
	if err := syscall.Statfs(path, &st); err != nil {
		return diskView{Path: path, Error: err.Error()}
	}
	bsize := uint64(st.Bsize)
	return diskView{Path: path, TotalBytes: st.Blocks * bsize, FreeBytes: st.Bavail * bsize}
}

func serverStatus(ring *logging.ErrorRing) serverStatusView {
	kept, total := ring.Snapshot()
	v := serverStatusView{Version: buildinfo.Version, Channel: buildinfo.Channel,
		StartedAt: buildinfo.Started.UTC().Format(time.RFC3339), ErrorCount: total,
		Errors: make([]serverErrorView, 0, min(len(kept), overviewErrors))}
	for i, e := range kept {
		if i == overviewErrors {
			break
		}
		v.Errors = append(v.Errors, serverErrorView{At: e.At.UTC().Format(time.RFC3339),
			Message: e.Message, Attrs: e.Attrs})
	}
	return v
}
