package library

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"slices"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgtype"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/Fabled-Sword/minstrel/internal/audit"
	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
	"github.com/Fabled-Sword/minstrel/internal/musicbrainz"
	"github.com/Fabled-Sword/minstrel/internal/notifications"
	syncpkg "github.com/Fabled-Sword/minstrel/internal/sync"
)

// Duplicates that settle without a merge, so they do not wait on an admin.
// Retitles across releases are linked like any cross-release group. What is
// left on one album is three shapes:
//
//   - distinct: two versions of a song that sound alike ("Homesick" and
//     "Homesick (Instrumental)"). Not duplicates, so the group is dismissed.
//   - mismatch: one file filling several track slots (one recording as
//     three of an album's tracks). The album's MusicBrainz track list
//     says how long each slot's song is. When exactly one slot's song is as
//     long as the file and every other slot's song is clearly not, the copies
//     in the other slots are removed and their tracks marked missing, until a
//     good copy fills them.
//     When every slot's song is clearly not the file, every copy goes.
//   - named: the lengths cannot say (one recording filed as many tracks, each
//     cut to its own slot's length), but AcoustID
//     can. When every copy's lookup names one recording, or the copies are
//     the same audio and a lookup names any, the track list says whose slot
//     that recording is: that copy is kept and the rest go, or every copy
//     when it is in none of their slots. Same audio that AcoustID does not
//     know at all is no copy's song, and every copy goes.
//
// Anything less certain stays with an admin, who settles it the same way
// with their own answer (SettleWrongSlot).

const (
	// trackListFetchesPerPass is how many albums' track lists a pass may ask
	// MusicBrainz for, when the catalogue has never read them. The resolver
	// runs hourly, so a backlog drains over a few hours without a burst.
	trackListFetchesPerPass = 5
	// slotFit is how close a file must be to a slot's MusicBrainz length to be
	// that slot's song, and slotOther how far away every length of a slot's
	// title must be for the file to be another song's.
	slotFit   = 3000
	slotOther = 10000
	// identifiesPerPass is how many groups a pass may ask AcoustID about. The
	// client keeps to AcoustID's rate; this keeps a pass short.
	identifiesPerPass = 5
	// sameAudioBER is the worst bit error rate at which an acoustic group's
	// copies are one recording cut differently rather than takes that sound
	// alike: the groups measured as one recording trimmed to several slots
	// read 0.000, and two takes of one song read far above this.
	sameAudioBER = 0.02
)

// slotCopy is what deciding a wrong slot needs to know about one copy.
type slotCopy struct {
	Title, Artist string
	DurationMs    int32
}

// wrongSlots decides which copies of a one-album mismatch sit in a slot that
// is not theirs. keep is the copy whose slot fits the recording, or -1 when
// every copy is clearly another song's (Shnorkelbub's whole album, 45 minutes
// in one file, filed as both "Fading Light" and "Looking for Answers"): then
// all of them go. ok is false when the track list cannot say, and nothing
// should be removed.
//
// Several copies may fit when they carry the same title ("Killjoy" twice
// beside "Dreamland"): they are one song held twice, not a wrong slot, so they
// are neither kept nor lost here. Once the wrong slot is emptied, the next
// sweep finds the pair on its own, as any song held twice on one album.
func wrongSlots(copies []slotCopy, tracks []dbq.MbReleaseTrack) (keep int, losers []int, ok bool) {
	keep = -1
	keepKey := ""
	for i, c := range copies {
		key := MatchTitleKey(c.Title, c.Artist)
		fits, other, known := false, true, false
		for _, t := range tracks {
			if t.LengthMs <= 0 || MatchTitleKey(t.Title, c.Artist) != key {
				continue
			}
			known = true
			d := absMs(t.LengthMs - c.DurationMs)
			if d <= slotFit {
				fits = true
			}
			if d <= slotOther {
				other = false
			}
		}
		switch {
		case fits && keep >= 0:
			if key != keepKey {
				return -1, nil, false
			}
		case fits:
			keep, keepKey = i, key
		case known && other:
			losers = append(losers, i)
		default:
			return -1, nil, false
		}
	}
	// A copy that neither fits nor is clearly another song's has returned
	// above, so with no keep every copy is a loser.
	if len(losers) == 0 {
		return -1, nil, false
	}
	return keep, losers, true
}

func absMs(d int32) int32 {
	if d < 0 {
		return -d
	}
	return d
}

// dismissDistinct dismisses every group of distinct versions and records it
// for the Resolved automatically tab. It adds what it settled to settled.
func dismissDistinct(
	ctx context.Context, pool *pgxpool.Pool, logger *slog.Logger, groups []*resolveGroup, settled map[pgtype.UUID]bool,
) int {
	q := dbq.New(pool)
	n := 0
	for _, g := range groups {
		if g.class != ClassDistinct || settled[g.id] || ctx.Err() != nil {
			continue
		}
		rows, err := q.SettleDuplicateGroupAutomatically(ctx, dbq.SettleDuplicateGroupAutomaticallyParams{
			ID: g.id, Status: "dismissed",
		})
		if err != nil {
			logger.Warn("duplicate resolve: dismiss failed", "group_id", syncpkg.FormatUUID(g.id), "err", err)
			continue
		}
		if rows == 0 {
			continue
		}
		settled[g.id] = true
		n++
		titles := make([]string, len(g.members))
		for i, m := range g.members {
			titles[i] = m.Title
		}
		audit.WriteOrLog(ctx, pool, logger, pgtype.UUID{}, pgtype.UUID{}, audit.ActionDuplicateDismiss, map[string]any{
			"automatic": true,
			"group_id":  syncpkg.FormatUUID(g.id),
			"artist":    g.members[0].ArtistName,
			"titles":    titles,
		})
	}
	return n
}

// nameWrongSlots says, in the note of every one-album mismatch the track list
// or AcoustID decides, which song the recording is, so the admin settling it
// (SettleWrongSlot) need not work it out. It returns how many it named.
func nameWrongSlots(
	ctx context.Context, pool *pgxpool.Pool, logger *slog.Logger, groups []*resolveGroup, src ResolveSources,
) int {
	q := dbq.New(pool)
	tracksByGroup := map[string][]dbq.MbReleaseTrack{}
	fetches, identifies := trackListFetchesPerPass, identifiesPerPass
	if src.TrackLists == nil {
		fetches = 0
	}
	if src.Identify == nil {
		identifies = 0
	}
	named := 0
	for _, g := range groups {
		if g.class != ClassMismatch || ctx.Err() != nil {
			continue
		}
		rg := g.members[0].ReleaseGroupMbid
		if rg == "" {
			continue
		}
		tracks, seen := tracksByGroup[rg]
		if !seen {
			var err error
			if tracks, err = q.ListMBReleaseTracksForGroup(ctx, rg); err != nil {
				logger.Warn("duplicate resolve: reading the album's track list failed", "release_group", rg, "err", err)
				continue
			}
			if len(tracks) == 0 && fetches > 0 && neverRead(ctx, q, rg) {
				fetches--
				if err := src.TrackLists(ctx, rg); errors.Is(err, ErrLookupOff) {
					fetches = 0
				} else if err != nil {
					logger.Info("duplicate resolve: fetching the album's track list failed", "release_group", rg, "err", err)
					if errors.Is(err, musicbrainz.ErrUnreachable) {
						fetches = 0
					}
				} else if tracks, err = q.ListMBReleaseTracksForGroup(ctx, rg); err != nil {
					logger.Warn("duplicate resolve: reading the album's track list failed", "release_group", rg, "err", err)
					continue
				}
			}
			tracksByGroup[rg] = tracks
		}
		copies := make([]slotCopy, len(g.members))
		for i, m := range g.members {
			copies[i] = slotCopy{Title: m.Title, Artist: m.ArtistName, DurationMs: m.DurationMs}
		}
		source := "MusicBrainz's track lengths say"
		keep, _, ok := wrongSlots(copies, tracks)
		if !ok {
			recordings, known := groupRecordings(ctx, logger, g, src.Identify, &identifies)
			if !known {
				continue
			}
			source = "AcoustID says"
			if keep, _, ok = namedCopies(copies, tracks, recordings); !ok {
				logger.Info("duplicate resolve: AcoustID's answer does not place the recording in one slot; left for review",
					"group_id", syncpkg.FormatUUID(g.id), "recordings", recordings)
			}
		}
		if !ok {
			continue
		}
		g.note = wrongSlotNote(source, g, keep)
		named++
	}
	return named
}

// wrongSlotNote is what a mismatch's note says once the pass knows which song
// the recording is: the copy at keep, or none of them when keep is -1.
func wrongSlotNote(source string, g *resolveGroup, keep int) string {
	if keep < 0 {
		return source + " this recording is none of these songs. Settle it to empty the slots it fills."
	}
	return source + " this recording is \u201c" + g.members[keep].Title +
		"\u201d. Settle it with that copy to empty the slots that are not its own."
}

// ErrNotWrongSlot means a group is not one recording filling several of an
// album's track slots, so there is no slot to empty and nothing to fetch again.
var ErrNotWrongSlot = errors.New("library: duplicate group is not one recording in several slots")

// WrongSlotResult is what settling a wrong slot by hand did. Kept is nil when
// every copy went.
type WrongSlotResult struct {
	Kept    *MergedCopy
	Removed []MergedCopy
}

// SettleWrongSlot settles a one-album mismatch the resolver left for the
// admin, with their answer in place of MusicBrainz's lengths and
// AcoustID's. keepID is the copy whose title they say the recording is; an
// invalid id means they cannot say, and every copy goes. Either way the copies
// removed are marked missing, and their slots wait for a good copy. A merge
// does none of that, and keeps one copy's title whether or not it is the
// audio's.
//
// Copies sharing the kept copy's title are one song held twice and stay, as in
// wrongSlots: the next sweep finds the pair, for an admin to merge.
func SettleWrongSlot(
	ctx context.Context, pool *pgxpool.Pool, logger *slog.Logger, groupID, keepID, actorID pgtype.UUID,
) (WrongSlotResult, error) {
	if logger == nil {
		logger = slog.Default()
	}
	q := dbq.New(pool)
	rows, err := q.ListDuplicateGroupsForResolve(ctx, groupID)
	if err != nil {
		return WrongSlotResult{}, fmt.Errorf("read duplicate group: %w", err)
	}
	groups := foldResolveGroups(rows)
	if len(groups) == 0 {
		return WrongSlotResult{}, ErrDuplicateGroupNotPending
	}
	g := groups[0]
	if g.classify(); g.class != ClassMismatch {
		return WrongSlotResult{}, ErrNotWrongSlot
	}
	keep := -1
	if keepID.Valid {
		keep = slices.IndexFunc(g.members, func(m dbq.ListDuplicateGroupsForResolveRow) bool { return m.TrackID == keepID })
		if keep < 0 {
			return WrongSlotResult{}, ErrSurvivorNotInGroup
		}
	}
	var losers []int
	for i, m := range g.members {
		if keep >= 0 && MatchTitleKey(m.Title, m.ArtistName) == MatchTitleKey(g.members[keep].Title, m.ArtistName) {
			continue
		}
		losers = append(losers, i)
	}
	if len(losers) == 0 {
		return WrongSlotResult{}, ErrNotWrongSlot
	}
	var tracks []dbq.MbReleaseTrack
	if rg := g.members[0].ReleaseGroupMbid; rg != "" {
		if tracks, err = q.ListMBReleaseTracksForGroup(ctx, rg); err != nil {
			return WrongSlotResult{}, fmt.Errorf("read the album's track list: %w", err)
		}
	}

	var res WrongSlotResult
	emptied := emptiedSlots(ctx, q, logger, g, losers, tracks)
	n, err := removeWrongSlots(ctx, pool, logger, g, keep, losers, emptied, actorID)
	if keep >= 0 {
		res.Kept = &MergedCopy{TrackID: g.members[keep].TrackID, FilePath: g.members[keep].FilePath}
	}
	for _, i := range losers[:n] {
		res.Removed = append(res.Removed, MergedCopy{TrackID: g.members[i].TrackID, FilePath: g.members[i].FilePath})
	}
	return res, err
}

// sameAudio reports whether a group's copies are one recording, cut however:
// identical audio, or fingerprints all but identical (sameAudioBER).
func sameAudio(g *resolveGroup) bool {
	return g.tier == "exact" || (g.worstBER != nil && *g.worstBER <= sameAudioBER)
}

// namedCopies decides a one-album mismatch the lengths could not, from the
// recordings AcoustID says it may be. The track list names each slot's
// recording: the copy in a slot of one of them is kept and the others are
// losers. When none of the copies' slots is one of them, or AcoustID knows
// none (recordings empty), every copy is another song's and all go. ok is
// false when they fall in more than one copy's slot, the track list names no
// recording for a copy's slot, or the copies are all filed as one song.
//
// Copies sharing the kept copy's title are one song held twice, as in
// wrongSlots: neither kept nor lost here.
func namedCopies(copies []slotCopy, tracks []dbq.MbReleaseTrack, recordings []string) (keep int, losers []int, ok bool) {
	keys := make([]string, len(copies))
	theirs := map[string]bool{}
	for i, c := range copies {
		keys[i] = MatchTitleKey(c.Title, c.Artist)
		named := false
		for _, t := range tracks {
			if t.RecordingMbid == "" || MatchTitleKey(t.Title, c.Artist) != keys[i] {
				continue
			}
			named = true
			if slices.Contains(recordings, t.RecordingMbid) {
				theirs[keys[i]] = true
			}
		}
		if !named {
			return -1, nil, false
		}
	}
	if len(theirs) > 1 {
		return -1, nil, false
	}
	keep = -1
	for i, key := range keys {
		switch {
		case theirs[key] && keep < 0:
			keep = i
		case theirs[key]:
		default:
			losers = append(losers, i)
		}
	}
	if len(losers) == 0 {
		return -1, nil, false
	}
	return keep, losers, true
}

// groupRecordings is what AcoustID says a group's recording may be. Copies
// whose own lookups all name one recording are that recording, however their
// fingerprints compare. Otherwise only copies that are the same audio
// (sameAudio) are asked about: the recordings any copy's lookup matched, none
// when every copy's lookup found no match, or else a lookup of one copy now,
// while the pass has lookups left. known is false when there is no answer
// yet, and the group waits.
func groupRecordings(
	ctx context.Context, logger *slog.Logger, g *resolveGroup, identify RecordingIdentifier, left *int,
) (recordings []string, known bool) {
	matched, noMatch := 0, 0
	for _, m := range g.members {
		switch {
		case m.AcoustidState == nil:
		case *m.AcoustidState == lookupMatched && m.AcoustidRecording != nil:
			matched++
			if !slices.Contains(recordings, *m.AcoustidRecording) {
				recordings = append(recordings, *m.AcoustidRecording)
			}
		case *m.AcoustidState == lookupNoMatch:
			noMatch++
		}
	}
	if matched == len(g.members) && len(recordings) == 1 {
		return recordings, true
	}
	if !sameAudio(g) {
		return nil, false
	}
	if len(recordings) > 0 || noMatch == len(g.members) {
		return recordings, true
	}
	if identify == nil || *left <= 0 {
		return nil, false
	}
	*left--
	ids, err := identify(ctx, g.members[0].FilePath)
	if err != nil {
		if errors.Is(err, ErrIdentifyUnavailable) {
			*left = 0
		}
		logger.Info("duplicate resolve: asking AcoustID which song a recording is failed",
			"group_id", syncpkg.FormatUUID(g.id), "err", err)
		return nil, false
	}
	return ids, true
}

// emptiedSlots is the losers whose song the album holds no other copy of:
// no present track on it under that title as long as the song's slot. Those
// wait for a good copy to arrive. The rest are the song held
// twice, and missing-pair folding folds them into the copy held: Savanta's
// VOID DLC "Sleeper" beside Void's. A failed read counts every loser as
// emptied, which only makes the album wait for a copy it may not need.
func emptiedSlots(
	ctx context.Context, q *dbq.Queries, logger *slog.Logger, g *resolveGroup, losers []int, tracks []dbq.MbReleaseTrack,
) []pgtype.UUID {
	held, err := q.ListTracksByAlbum(ctx, dbq.ListTracksByAlbumParams{AlbumID: g.members[0].AlbumID})
	if err != nil {
		logger.Warn("duplicate resolve: reading the album's tracks failed", "group_id", syncpkg.FormatUUID(g.id), "err", err)
	}
	inGroup := map[pgtype.UUID]bool{}
	for _, m := range g.members {
		inGroup[m.TrackID] = true
	}
	var emptied []pgtype.UUID
	for _, i := range losers {
		m := g.members[i]
		key := MatchTitleKey(m.Title, m.ArtistName)
		covered := false
		for _, h := range held {
			if covered || h.MissingSince.Valid || inGroup[h.ID] || MatchTitleKey(h.Title, m.ArtistName) != key {
				continue
			}
			for _, t := range tracks {
				if t.LengthMs > 0 && MatchTitleKey(t.Title, m.ArtistName) == key && absMs(t.LengthMs-h.DurationMs) <= slotFit {
					covered = true
					break
				}
			}
		}
		if !covered {
			emptied = append(emptied, m.TrackID)
		}
	}
	return emptied
}

// neverRead reports whether the catalogue has never read a release group's
// releases. A group read and found empty is not asked about again: the
// catalogue's own refresh revisits it.
func neverRead(ctx context.Context, q *dbq.Queries, rg string) bool {
	g, err := q.GetMBReleaseGroup(ctx, rg)
	return errors.Is(err, pgx.ErrNoRows) || (err == nil && !g.ReleasesRefreshedAt.Valid)
}

// removeWrongSlots deletes each loser's file, then marks its track missing in
// the same transaction that closes the group. The row is kept, with its likes
// and plays: it is the slot, and a good copy that arrives later takes it over.
// Its recording MBID is dropped, being the wrong file's, so missing-pair
// folding does not fold the slot into the copy that was kept. The slots in
// emptied are stamped to wait for a good copy (emptiedSlots). A file that cannot be removed stops
// the group; the ones already gone are still marked, and the group waits for
// the next pass. actorID is the admin settling it by hand, invalid for the
// resolver.
func removeWrongSlots(
	ctx context.Context, pool *pgxpool.Pool, logger *slog.Logger, g *resolveGroup, keep int, losers []int,
	emptied []pgtype.UUID, actorID pgtype.UUID,
) (int, error) {
	var gone []pgtype.UUID
	var removedFiles []map[string]string
	var removeErr error
	for _, i := range losers {
		m := g.members[i]
		if err := removeTrackFileOnDisk(m.FilePath); err != nil {
			removeErr = err
			break
		}
		gone = append(gone, m.TrackID)
		removedFiles = append(removedFiles, map[string]string{
			"track_id": syncpkg.FormatUUID(m.TrackID), "file_path": m.FilePath, "title": m.Title,
		})
	}
	if len(gone) == 0 {
		return 0, removeErr
	}
	err := pgx.BeginFunc(ctx, pool, func(tx pgx.Tx) error {
		tq := dbq.New(tx)
		if err := markRemoved(ctx, tq, gone, RemovedForDuplicate, actorID); err != nil {
			return err
		}
		if err := tq.ClearTrackMbids(ctx, gone); err != nil {
			return fmt.Errorf("clear mbids: %w", err)
		}
		if err := tq.MarkTracksEmptied(ctx, emptied); err != nil {
			return fmt.Errorf("mark emptied: %w", err)
		}
		if removeErr != nil {
			return nil
		}
		if actorID.Valid {
			_, err := tq.MarkDuplicateGroupMerged(ctx, g.id)
			return err
		}
		_, err := tq.SettleDuplicateGroupAutomatically(ctx, dbq.SettleDuplicateGroupAutomaticallyParams{
			ID: g.id, Status: "merged",
		})
		return err
	})
	if err != nil {
		return 0, err
	}
	details := map[string]any{
		"automatic": !actorID.Valid,
		"group_id":  syncpkg.FormatUUID(g.id),
		"artist":    g.members[0].ArtistName,
		"removed":   removedFiles,
	}
	keptPath := ""
	if keep >= 0 {
		kept := g.members[keep]
		details["kept_title"], details["kept_path"] = kept.Title, kept.FilePath
		keptPath = kept.FilePath
	}
	audit.WriteOrLog(ctx, pool, logger, actorID, pgtype.UUID{}, audit.ActionDuplicateWrongFile, details)
	logger.Info("duplicate resolve: removed copies from slots that were not theirs",
		"group_id", syncpkg.FormatUUID(g.id), "kept", keptPath, "removed", len(gone))
	return len(gone), removeErr
}

// notifyNewForReview tells admins about groups this pass classified for the
// first time and left for them. A group that needs no one (distinct versions
// dismissed, or copies on separate releases that count as one song) is not
// news, and would bury the groups that need them.
func notifyNewForReview(ctx context.Context, groups []*resolveGroup, settled map[pgtype.UUID]bool) {
	var count int64
	var items []string
	for _, g := range groups {
		if g.members[0].PriorClass != nil || settled[g.id] || !g.wantsAdmin() {
			continue
		}
		count++
		if len(items) < notifyItems {
			items = append(items, notifications.TrackLabel(g.members[0].ArtistName, g.members[0].Title))
		}
	}
	if count > 0 {
		notifyAdmins(ctx, notifications.KindDuplicatesFound, notifications.Payload{Count: count, Items: items})
	}
}
