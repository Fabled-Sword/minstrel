package api

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
	"github.com/Fabled-Sword/minstrel/internal/notifications"
)

// inboxItem is one thing the notifier left for one user: kind and decoded
// payload, newest first.
type inboxItem struct {
	Kind    string
	Payload notifications.Payload
}

func inboxOf(t *testing.T, pool *pgxpool.Pool, user dbq.User) []inboxItem {
	t.Helper()
	rows, err := dbq.New(pool).ListNotifications(context.Background(), dbq.ListNotificationsParams{
		UserID: user.ID, PageLimit: 100,
	})
	if err != nil {
		t.Fatalf("list notifications: %v", err)
	}
	out := make([]inboxItem, 0, len(rows))
	for _, r := range rows {
		var p notifications.Payload
		if err := json.Unmarshal(r.Payload, &p); err != nil {
			t.Fatalf("payload %s: %v", r.Payload, err)
		}
		out = append(out, inboxItem{Kind: r.Kind, Payload: p})
	}
	return out
}

func wantInbox(t *testing.T, who string, got []inboxItem, kinds ...notifications.Kind) {
	t.Helper()
	if len(got) != len(kinds) {
		t.Fatalf("%s inbox = %+v, want kinds %v", who, got, kinds)
	}
	for i, k := range kinds {
		if got[i].Kind != string(k) {
			t.Errorf("%s inbox[%d] = %q, want %q", who, i, got[i].Kind, k)
		}
	}
}

func TestNotify_FlagReachesAdminsButNotTheFlagger(t *testing.T) {
	h, pool := testHandlers(t)
	truncateLibrary(t, pool)

	alice := seedUser(t, pool, "np-flag-alice", "pw", false)
	admin := seedUser(t, pool, "np-flag-admin", "pw", true)
	other := seedUser(t, pool, "np-flag-other", "pw", true)
	track := seedQuarantineTrack(t, h, "np")

	w := doFlag(h, alice, fmt.Sprintf(`{"track_id":%q,"reason":"bad_rip"}`, uuidToString(track.ID)))
	if w.Code != http.StatusCreated {
		t.Fatalf("flag: status = %d; body = %s", w.Code, w.Body.String())
	}
	got := inboxOf(t, pool, admin)
	wantInbox(t, "admin", got, notifications.KindQuarantineFlagged)
	if p := got[0].Payload; p.Name != "Q Artist np – Q Track np" || p.Actor != alice.Username || p.Reason != "bad rip" {
		t.Errorf("flag payload = %+v", p)
	}
	wantInbox(t, "flagger", inboxOf(t, pool, alice))

	// An admin flagging a track tells the other admins only.
	track2 := seedQuarantineTrack(t, h, "np2")
	w = doFlag(h, admin, fmt.Sprintf(`{"track_id":%q,"reason":"other"}`, uuidToString(track2.ID)))
	if w.Code != http.StatusCreated {
		t.Fatalf("admin flag: status = %d; body = %s", w.Code, w.Body.String())
	}
	if n := len(inboxOf(t, pool, admin)); n != 1 {
		t.Errorf("flagging admin inbox = %d, want 1 (alice's flag only)", n)
	}
	if n := len(inboxOf(t, pool, other)); n != 2 {
		t.Errorf("other admin inbox = %d, want 2", n)
	}
}

func TestQuarantineReasonLabel(t *testing.T) {
	for in, want := range map[string]string{
		"bad_rip": "bad rip", "wrong_file": "wrong file", "wrong_tags": "wrong tags",
		"duplicate": "duplicate", "other": "", "": "",
	} {
		if got := quarantineReasonLabel(in); got != want {
			t.Errorf("quarantineReasonLabel(%q) = %q, want %q", in, got, want)
		}
	}
}

func TestNotify_PlaybackErrorsCoalesceIntoOneCount(t *testing.T) {
	h, pool := testHandlers(t)
	truncateLibrary(t, pool)

	alice := seedUser(t, pool, "np-play-alice", "pw", false)
	admin := seedUser(t, pool, "np-play-admin", "pw", true)
	track := seedQuarantineTrack(t, h, "play")

	for i := 0; i < 2; i++ {
		body := fmt.Sprintf(`{"track_id":%q,"kind":"load_failed","client_id":"web-%d"}`, uuidToString(track.ID), i)
		req := withUser(httptest.NewRequest(http.MethodPost, "/api/playback-errors", strings.NewReader(body)), alice)
		w := httptest.NewRecorder()
		h.handleReportPlaybackError(w, req)
		if w.Code != http.StatusCreated {
			t.Fatalf("report %d: status = %d; body = %s", i, w.Code, w.Body.String())
		}
	}

	got := inboxOf(t, pool, admin)
	wantInbox(t, "admin", got, notifications.KindPlaybackErrors)
	if got[0].Payload.Count != 2 || len(got[0].Payload.Items) != 2 ||
		!strings.HasSuffix(got[0].Payload.Items[0], "np-play-alice)") {
		t.Errorf("payload = %+v, want two reports, each naming the track and alice", got[0].Payload)
	}
	wantInbox(t, "reporter", inboxOf(t, pool, alice))
}
