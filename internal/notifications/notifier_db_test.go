package notifications_test

import (
	"context"
	"encoding/json"
	"io"
	"log/slog"
	"testing"
	"time"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5/pgtype"
	"github.com/stretchr/testify/require"

	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
	"github.com/Fabled-Sword/minstrel/internal/dbtest"
	"github.com/Fabled-Sword/minstrel/internal/eventbus"
	"github.com/Fabled-Sword/minstrel/internal/notifications"
)

func mkUser(t *testing.T, q *dbq.Queries, name string, admin bool) pgtype.UUID {
	t.Helper()
	u, err := q.CreateUser(context.Background(), dbq.CreateUserParams{
		Username:     dbtest.TestUserPrefix + name,
		PasswordHash: "x",
		ApiTokenHash: "tok-" + name, // unique per user
		IsAdmin:      admin,
	})
	require.NoError(t, err)
	return u.ID
}

func rowsFor(t *testing.T, q *dbq.Queries, user pgtype.UUID) []dbq.ListNotificationsRow {
	t.Helper()
	rows, err := q.ListNotifications(context.Background(), dbq.ListNotificationsParams{UserID: user, PageLimit: 100})
	require.NoError(t, err)
	return rows
}

func count(t *testing.T, payload []byte) int64 {
	t.Helper()
	var p struct {
		Count int64 `json:"count"`
	}
	require.NoError(t, json.Unmarshal(payload, &p))
	return p.Count
}

func TestNotify_WritesARowAndNudgesOnlyThatUser(t *testing.T) {
	pool := dbtest.Pool(t)
	q := dbq.New(pool)
	ctx := context.Background()
	alice := mkUser(t, q, "alice", false)
	bob := mkUser(t, q, "bob", false)

	bus := eventbus.New()
	events, unsub := bus.Subscribe(8)
	defer unsub()

	n := notifications.New(pool, bus, nil)
	require.NoError(t, n.Notify(ctx, notifications.KindNewMusic,
		notifications.ToUser(alice), map[string]any{"count": 1, "name": "XYZ"}))

	rows := rowsFor(t, q, alice)
	require.Len(t, rows, 1)
	require.Equal(t, "new_music", rows[0].Kind)
	require.False(t, rows[0].ReadAt.Valid)
	require.JSONEq(t, `{"count":1,"name":"XYZ"}`, string(rows[0].Payload))
	require.Empty(t, rowsFor(t, q, bob))

	select {
	case e := <-events:
		require.Equal(t, notifications.EventCreated, e.Kind)
		require.Equal(t, uuid.UUID(alice.Bytes).String(), e.UserID)
		require.Empty(t, e.Data, "the nudge carries no content; the client fetches")
	case <-time.After(time.Second):
		t.Fatal("no nudge published")
	}
}

func TestNotify_AdminKindReachesAdminsOnly_AndNeverTheExcepted(t *testing.T) {
	pool := dbtest.Pool(t)
	q := dbq.New(pool)
	ctx := context.Background()
	flagger := mkUser(t, q, "admin-flagger", true)
	other := mkUser(t, q, "admin-other", true)
	plain := mkUser(t, q, "plain", false)

	n := notifications.New(pool, nil, nil)
	// A plain user named directly must still get nothing: the kind is admin-only.
	to := notifications.ToAdmins(flagger)
	to.Users = []pgtype.UUID{plain}
	require.NoError(t, n.Notify(ctx, notifications.KindQuarantineFlagged, to, nil))

	require.Empty(t, rowsFor(t, q, flagger), "the admin who flagged it needs no notice")
	require.Len(t, rowsFor(t, q, other), 1)
	require.Empty(t, rowsFor(t, q, plain))
}

func TestNotify_CoalescedCountAddsUpWhileUnread_AndStartsAfreshOnceRead(t *testing.T) {
	pool := dbtest.Pool(t)
	q := dbq.New(pool)
	ctx := context.Background()
	admin := mkUser(t, q, "admin", true)
	n := notifications.New(pool, nil, nil)
	to := notifications.ToUser(admin)

	require.NoError(t, n.Notify(ctx, notifications.KindTracksMissing, to, map[string]any{"count": 3}))
	require.NoError(t, n.Notify(ctx, notifications.KindTracksMissing, to, map[string]any{"count": 4}))
	rows := rowsFor(t, q, admin)
	require.Len(t, rows, 1, "a burst is one notification")
	require.Equal(t, int64(7), count(t, rows[0].Payload))

	_, err := q.MarkNotificationRead(ctx, dbq.MarkNotificationReadParams{ID: rows[0].ID, UserID: admin})
	require.NoError(t, err)
	require.NoError(t, n.Notify(ctx, notifications.KindTracksMissing, to, map[string]any{"count": 2}))

	rows = rowsFor(t, q, admin)
	require.Len(t, rows, 2, "after it is read, the next event is new news")
	require.Equal(t, int64(2), count(t, rows[0].Payload))
	require.False(t, rows[0].ReadAt.Valid)
	require.True(t, rows[1].ReadAt.Valid)
}

// An update says more, newest names first, without arriving again: a moved
// created_at would announce it again on the phone, and a cleared emailed_at
// would email it again.
func TestNotify_ACoalescedUpdateMergesNamesAndKeepsItsArrival(t *testing.T) {
	pool := dbtest.Pool(t)
	q := dbq.New(pool)
	ctx := context.Background()
	admin := mkUser(t, q, "admin", true)
	n := notifications.New(pool, nil, nil)
	to := notifications.ToUser(admin)
	notify := func(items ...string) {
		t.Helper()
		require.NoError(t, n.Notify(ctx, notifications.KindDuplicatesFound, to,
			notifications.Payload{Count: int64(len(items)), Items: items}.Map()))
	}

	notify("A", "B")
	first := rowsFor(t, q, admin)
	require.Len(t, first, 1)
	_, err := pool.Exec(ctx, `UPDATE user_notifications SET emailed_at = now() WHERE id = $1`, first[0].ID)
	require.NoError(t, err)

	notify("C", "D", "E", "F", "G", "H", "I", "J", "K")
	rows := rowsFor(t, q, admin)
	require.Len(t, rows, 1)
	var p notifications.Payload
	require.NoError(t, json.Unmarshal(rows[0].Payload, &p))
	require.Equal(t, int64(11), p.Count)
	require.Equal(t, []string{"C", "D", "E", "F", "G", "H", "I", "J", "K", "A"}, p.Items,
		"the newest names first, ten kept")
	require.True(t, rows[0].CreatedAt.Time.Equal(first[0].CreatedAt.Time), "an update is not a new arrival")

	var emailed pgtype.Timestamptz
	require.NoError(t, pool.QueryRow(ctx, `SELECT emailed_at FROM user_notifications WHERE id = $1`, rows[0].ID).Scan(&emailed))
	require.True(t, emailed.Valid, "an emailed notice is not emailed again because it grew")
}

// Each scan's new music is its own notice: one already emailed in the daily
// summary must not quietly take in albums that arrive after it.
func TestNotify_NewMusicNeverCoalesces(t *testing.T) {
	pool := dbtest.Pool(t)
	q := dbq.New(pool)
	ctx := context.Background()
	alice := mkUser(t, q, "alice", false)
	n := notifications.New(pool, nil, nil)
	for range 2 {
		require.NoError(t, n.Notify(ctx, notifications.KindNewMusic, notifications.ToUser(alice), map[string]any{"count": 1}))
	}
	require.Len(t, rowsFor(t, q, alice), 2)
}

func TestNotify_EveryoneReachesEveryUser(t *testing.T) {
	pool := dbtest.Pool(t)
	q := dbq.New(pool)
	ctx := context.Background()
	admin := mkUser(t, q, "admin", true)
	plain := mkUser(t, q, "plain", false)
	n := notifications.New(pool, nil, nil)
	require.NoError(t, n.Notify(ctx, notifications.KindNewMusic, notifications.ToEveryone(), map[string]any{"count": 1}))
	require.Len(t, rowsFor(t, q, admin), 1)
	require.Len(t, rowsFor(t, q, plain), 1)

	// An admin kind addressed to everyone still reaches admins only.
	require.NoError(t, n.Notify(ctx, notifications.KindScanFailed, notifications.ToEveryone(), map[string]any{"count": 1}))
	require.Len(t, rowsFor(t, q, admin), 2)
	require.Len(t, rowsFor(t, q, plain), 1)
}

func TestNotify_InboxOffStoresNothing_AndDefaultsApplyWithoutAPref(t *testing.T) {
	pool := dbtest.Pool(t)
	q := dbq.New(pool)
	ctx := context.Background()
	muted := mkUser(t, q, "muted", false)
	fresh := mkUser(t, q, "fresh", false)
	require.NoError(t, q.UpsertNotificationPref(ctx, dbq.UpsertNotificationPrefParams{
		UserID: muted, Kind: "new_music", Inbox: false, Phone: true, Email: true,
	}))

	n := notifications.New(pool, nil, nil)
	to := notifications.Recipients{Users: []pgtype.UUID{muted, fresh}}
	require.NoError(t, n.Notify(ctx, notifications.KindNewMusic, to, nil))

	require.Empty(t, rowsFor(t, q, muted), "inbox off is off, whatever phone and email say")
	require.Len(t, rowsFor(t, q, fresh), 1)
}

func TestMarkRead_ScopedToTheOwner_AndIdempotent(t *testing.T) {
	pool := dbtest.Pool(t)
	q := dbq.New(pool)
	ctx := context.Background()
	alice := mkUser(t, q, "alice", false)
	mallory := mkUser(t, q, "mallory", false)
	n := notifications.New(pool, nil, nil)
	require.NoError(t, n.Notify(ctx, notifications.KindNewMusic, notifications.ToUser(alice), nil))
	id := rowsFor(t, q, alice)[0].ID

	got, err := q.MarkNotificationRead(ctx, dbq.MarkNotificationReadParams{ID: id, UserID: mallory})
	require.NoError(t, err)
	require.Zero(t, got, "another user's id matches nothing")
	require.False(t, rowsFor(t, q, alice)[0].ReadAt.Valid)

	for i := 0; i < 2; i++ {
		got, err = q.MarkNotificationRead(ctx, dbq.MarkNotificationReadParams{ID: id, UserID: alice})
		require.NoError(t, err)
		require.Equal(t, int64(1), got, "a repeat still matches, so it is not mistaken for 'not yours'")
	}
	unread, err := q.CountUnreadNotifications(ctx, alice)
	require.NoError(t, err)
	require.Zero(t, unread)
}

// Every kind the code knows must pass both CHECKs in the real schema: a kind
// added in Go without its migration fails here, not in production at INSERT
// time.
func TestEveryKindPassesTheSchemaChecks(t *testing.T) {
	pool := dbtest.Pool(t)
	q := dbq.New(pool)
	ctx := context.Background()
	user := mkUser(t, q, "kinds", true)
	for _, k := range notifications.Kinds() {
		_, err := q.InsertNotification(ctx, dbq.InsertNotificationParams{UserID: user, Kind: string(k), Payload: []byte(`{}`)})
		require.NoError(t, err, "user_notifications rejects %s", k)
		require.NoError(t, q.UpsertNotificationPref(ctx, dbq.UpsertNotificationPrefParams{
			UserID: user, Kind: string(k), Inbox: true, Phone: true, Email: true,
		}), "user_notification_prefs rejects %s", k)
	}
	// And the check is real: an unknown kind is refused.
	_, err := q.InsertNotification(ctx, dbq.InsertNotificationParams{UserID: user, Kind: "bogus", Payload: []byte(`{}`)})
	require.Error(t, err)
}

func TestRetention_TrimsOldReadRowsAndAncientUnreadOnes(t *testing.T) {
	pool := dbtest.Pool(t)
	q := dbq.New(pool)
	ctx := context.Background()
	user := mkUser(t, q, "retention", false)

	now := time.Now()
	insert := func(created time.Time, read *time.Time) {
		var readAt any
		if read != nil {
			readAt = *read
		}
		_, err := pool.Exec(ctx,
			`INSERT INTO user_notifications (user_id, kind, created_at, read_at) VALUES ($1, 'new_music', $2, $3)`,
			user, created, readAt)
		require.NoError(t, err)
	}
	day := 24 * time.Hour
	oldRead := now.Add(-100 * day)
	recentRead := now.Add(-10 * day)
	insert(now.Add(-120*day), &oldRead)   // read 100 days ago: goes
	insert(now.Add(-20*day), &recentRead) // read 10 days ago: stays
	insert(now.Add(-400*day), nil)        // unread but over a year old: goes
	insert(now.Add(-200*day), nil)        // unread, 200 days: stays

	r := notifications.NewRetention(pool, slog.New(slog.NewTextHandler(io.Discard, nil)))
	require.Equal(t, int64(2), r.TrimOnce(ctx, now))
	require.Len(t, rowsFor(t, q, user), 2)
}
