package api

import (
	"context"
	"encoding/json"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"
	"time"

	"github.com/Fabled-Sword/minstrel/internal/auth"
	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
	"github.com/Fabled-Sword/minstrel/internal/sync"
)

func callLibrarySync(h *handlers, user dbq.User, since string) *httptest.ResponseRecorder {
	url := "/api/library/sync"
	if since != "" {
		url += "?since=" + since
	}
	req := httptest.NewRequest(http.MethodGet, url, nil)
	req = req.WithContext(context.WithValue(req.Context(), auth.UserCtxKeyForTest(), user))
	w := httptest.NewRecorder()
	h.handleLibrarySync(w, req)
	return w
}

func TestLibrarySync_NoChanges_Returns204(t *testing.T) {
	h, pool := testHandlers(t)
	truncateLibrary(t, pool)
	u := seedUser(t, pool, "alice", "x", false)

	w := callLibrarySync(h, u, "0")
	if w.Code != http.StatusNoContent {
		t.Fatalf("status = %d body = %s", w.Code, w.Body.String())
	}
}

func TestLibrarySync_AfterArtistUpsert_ReturnsHydratedPayload(t *testing.T) {
	h, pool := testHandlers(t)
	truncateLibrary(t, pool)
	u := seedUser(t, pool, "alice", "x", false)

	// Seed an artist + write a change row in the same tx — the invariant
	// library writes keep, and the handler relies on.
	ctx := context.Background()
	tx, err := pool.Begin(ctx)
	if err != nil {
		t.Fatalf("begin: %v", err)
	}
	defer func() { _ = tx.Rollback(ctx) }()
	var artistID string
	if err := tx.QueryRow(ctx,
		`INSERT INTO artists (name, sort_name) VALUES ($1, $2) RETURNING id::text`,
		"Fields of Ontario", "Fields of Ontario",
	).Scan(&artistID); err != nil {
		t.Fatalf("insert artist: %v", err)
	}
	if err := sync.LogChange(ctx, tx, sync.EntityArtist, artistID, sync.OpUpsert); err != nil {
		t.Fatalf("LogChange: %v", err)
	}
	if err := tx.Commit(ctx); err != nil {
		t.Fatalf("commit: %v", err)
	}

	w := callLibrarySync(h, u, "0")
	if w.Code != http.StatusOK {
		t.Fatalf("status = %d body = %s", w.Code, w.Body.String())
	}
	var body struct {
		Cursor  int64                        `json:"cursor"`
		Upserts map[string][]json.RawMessage `json:"upserts"`
		Deletes map[string][]string          `json:"deletes"`
	}
	if err := json.NewDecoder(w.Body).Decode(&body); err != nil {
		t.Fatalf("decode: %v", err)
	}
	if body.Cursor <= 0 {
		t.Fatalf("expected positive cursor, got %d", body.Cursor)
	}
	if len(body.Upserts["artist"]) != 1 {
		t.Fatalf("expected 1 artist upsert, got %d", len(body.Upserts["artist"]))
	}
}

func TestLibrarySync_CursorMonotonic(t *testing.T) {
	h, pool := testHandlers(t)
	truncateLibrary(t, pool)
	u := seedUser(t, pool, "alice", "x", false)

	ctx := context.Background()
	tx, _ := pool.Begin(ctx)
	var artistID string
	_ = tx.QueryRow(ctx,
		`INSERT INTO artists (name, sort_name) VALUES ($1, $2) RETURNING id::text`,
		"A", "A",
	).Scan(&artistID)
	_ = sync.LogChange(ctx, tx, sync.EntityArtist, artistID, sync.OpUpsert)
	_ = tx.Commit(ctx)

	w1 := callLibrarySync(h, u, "0")
	if w1.Code != http.StatusOK {
		t.Fatalf("first call status = %d", w1.Code)
	}
	var body1 struct {
		Cursor int64 `json:"cursor"`
	}
	if err := json.NewDecoder(w1.Body).Decode(&body1); err != nil {
		t.Fatalf("decode: %v", err)
	}

	w2 := callLibrarySync(h, u, strconv.FormatInt(body1.Cursor, 10))
	if w2.Code != http.StatusNoContent {
		t.Fatalf("second call status = %d body = %s", w2.Code, w2.Body.String())
	}
}

func TestLibrarySync_DeleteIsReflected(t *testing.T) {
	h, pool := testHandlers(t)
	truncateLibrary(t, pool)
	u := seedUser(t, pool, "alice", "x", false)

	// Just write a delete change row directly (no underlying mutation).
	// Library writes couple real deletes to LogChange; here we test the
	// handler reflects what's in the log.
	ctx := context.Background()
	tx, _ := pool.Begin(ctx)
	_ = sync.LogChange(ctx, tx, sync.EntityArtist, "deadbeef-dead-beef-dead-beefdeadbeef", sync.OpDelete)
	_ = tx.Commit(ctx)

	w := callLibrarySync(h, u, "0")
	if w.Code != http.StatusOK {
		t.Fatalf("status = %d body = %s", w.Code, w.Body.String())
	}
	var body struct {
		Cursor  int64                        `json:"cursor"`
		Upserts map[string][]json.RawMessage `json:"upserts"`
		Deletes map[string][]string          `json:"deletes"`
	}
	if err := json.NewDecoder(w.Body).Decode(&body); err != nil {
		t.Fatalf("decode: %v", err)
	}
	if got := body.Deletes["artist"]; len(got) != 1 || got[0] != "deadbeef-dead-beef-dead-beefdeadbeef" {
		t.Fatalf("expected one artist delete; got %#v", body.Deletes)
	}
}

// Pure unit tests below — run even with -short.

// A server restored from an older backup has handed out fewer cursors than an
// app remembers; the app is told to reset rather than wait for ids it would
// then skip. A compacted log is not that: the cursor the server handed out
// still counts.
func TestLibrarySync_ACursorPastTheServersLastChangeIsReset(t *testing.T) {
	h, pool := testHandlers(t)
	truncateLibrary(t, pool)
	u := seedUser(t, pool, "alice", "x", false)

	ctx := context.Background()
	var artistID string
	if err := pool.QueryRow(ctx,
		`INSERT INTO artists (name, sort_name) VALUES ('A', 'A') RETURNING id::text`).Scan(&artistID); err != nil {
		t.Fatal(err)
	}
	tx, err := pool.Begin(ctx)
	if err != nil {
		t.Fatal(err)
	}
	if err := sync.LogChange(ctx, tx, sync.EntityArtist, artistID, sync.OpUpsert); err != nil {
		t.Fatal(err)
	}
	if err := tx.Commit(ctx); err != nil {
		t.Fatal(err)
	}
	var last int64
	if err := pool.QueryRow(ctx, `SELECT max(id) FROM library_changes`).Scan(&last); err != nil {
		t.Fatal(err)
	}

	w := callLibrarySync(h, u, strconv.FormatInt(last+50, 10))
	if w.Code != http.StatusGone || !strings.Contains(w.Body.String(), "cursor_ahead") {
		t.Errorf("a cursor past the last change: status = %d body = %s, want 410 cursor_ahead", w.Code, w.Body.String())
	}

	// The compactor trims every row; the app's cursor is still one this
	// server handed out.
	if _, err := pool.Exec(ctx, `DELETE FROM library_changes`); err != nil {
		t.Fatal(err)
	}
	if w := callLibrarySync(h, u, strconv.FormatInt(last, 10)); w.Code != http.StatusNoContent {
		t.Errorf("the last cursor after compaction: status = %d body = %s, want 204", w.Code, w.Body.String())
	}
}

// The compactor keeps every entity's latest upsert however old and drops old
// deletes, so the surviving rows sit below deletes that are gone. An app
// paging up from 0 through such a log reaches its end, and one whose cursor
// sits below a dropped delete reads on from it. Neither is sent back to 0:
// a cursor the server handed out always reads on.
func TestLibrarySync_ACompactedLogReadsToTheEndFromAnyCursor(t *testing.T) {
	h, pool := testHandlers(t)
	truncateLibrary(t, pool)
	u := seedUser(t, pool, "alice", "x", false)
	ctx := context.Background()

	// More untouched artists than one page holds, then a delete past retention.
	old := time.Now().Add(-2 * sync.CompactorRetention)
	if _, err := pool.Exec(ctx, `INSERT INTO library_changes (entity_type, entity_id, op, changed_at)
		SELECT 'artist', gen_random_uuid()::text, 'upsert', $2 FROM generate_series(1, $1)`,
		SyncBatchLimit+200, old); err != nil {
		t.Fatal(err)
	}
	var firstID int64
	if err := pool.QueryRow(ctx, `SELECT min(id) FROM library_changes`).Scan(&firstID); err != nil {
		t.Fatal(err)
	}
	if _, err := pool.Exec(ctx, `INSERT INTO library_changes (entity_type, entity_id, op, changed_at)
		VALUES ('artist', gen_random_uuid()::text, 'delete', $1)`, old); err != nil {
		t.Fatal(err)
	}
	if err := sync.Compact(ctx, pool, time.Now().Add(-sync.CompactorRetention),
		slog.New(slog.DiscardHandler)); err != nil {
		t.Fatal(err)
	}

	cursor := int64(0)
	for page := 1; ; page++ {
		w := callLibrarySync(h, u, strconv.FormatInt(cursor, 10))
		if w.Code == http.StatusNoContent {
			if page != 3 {
				t.Errorf("reached the end on page %d, want 3 (two pages of rows, then 204)", page)
			}
			break
		}
		if w.Code != http.StatusOK {
			t.Fatalf("page %d from cursor %d: status = %d body = %s, want 200 until the end",
				page, cursor, w.Code, w.Body.String())
		}
		var body syncResponse
		if err := json.Unmarshal(w.Body.Bytes(), &body); err != nil {
			t.Fatal(err)
		}
		if body.Cursor <= cursor {
			t.Fatalf("page %d: cursor %d did not advance past %d", page, body.Cursor, cursor)
		}
		cursor = body.Cursor
		if page > 3 {
			t.Fatalf("still paging after %d pages", page)
		}
	}

	if w := callLibrarySync(h, u, strconv.FormatInt(firstID, 10)); w.Code != http.StatusOK {
		t.Errorf("a cursor below the dropped delete: status = %d body = %s, want 200", w.Code, w.Body.String())
	}
}
