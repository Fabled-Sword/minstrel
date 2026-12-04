package api

import (
	"context"

	"github.com/jackc/pgx/v5/pgtype"

	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
	"github.com/Fabled-Sword/minstrel/internal/notifications"
)

// Helpers for the handlers that produce notifications. Every call is
// NotifyLogged: a notification never fails the action that caused it.

// userLabel is how a user is named to someone else: their display name, or
// their username when they have none.
func userLabel(u dbq.User) string {
	if u.DisplayName != nil && *u.DisplayName != "" {
		return *u.DisplayName
	}
	return u.Username
}

// quarantineReasonLabel is a flag reason as the flag popover words it, in
// lower case to sit inside a sentence ("flagged X: bad rip").
func quarantineReasonLabel(reason string) string {
	switch reason {
	case "bad_rip":
		return "bad rip"
	case "wrong_file":
		return "wrong file"
	case "wrong_tags":
		return "wrong tags"
	case "duplicate":
		return "duplicate"
	default:
		return ""
	}
}

// trackLabel names a track "Artist – Title" for a notification, falling back
// to the title alone, or to nothing, rather than failing the caller.
func (h *handlers) trackLabel(ctx context.Context, trackID pgtype.UUID) string {
	q := dbq.New(h.pool)
	t, err := q.GetTrackByID(ctx, trackID)
	if err != nil {
		return ""
	}
	if a, aerr := q.GetArtistByID(ctx, t.ArtistID); aerr == nil {
		return notifications.TrackLabel(a.Name, t.Title)
	}
	return t.Title
}

// notifyPlaybackErrors tells admins a track failed to play, naming it and who
// it failed for. The notice coalesces: while it is unread each report
// adds one to its count and its name to the front of the list.
func (h *handlers) notifyPlaybackErrors(ctx context.Context, trackID pgtype.UUID, user dbq.User) {
	p := notifications.Payload{Count: 1}
	if name := h.trackLabel(ctx, trackID); name != "" {
		p.Items = []string{name + " (" + userLabel(user) + ")"}
	}
	h.notifier.NotifyLogged(ctx, notifications.KindPlaybackErrors, notifications.ToAdmins(pgtype.UUID{}), p.Map())
}
