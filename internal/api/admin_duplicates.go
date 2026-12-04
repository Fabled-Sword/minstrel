package api

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"

	"github.com/go-chi/chi/v5"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgtype"

	"github.com/Fabled-Sword/minstrel/internal/apierror"
	"github.com/Fabled-Sword/minstrel/internal/audit"
	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
	"github.com/Fabled-Sword/minstrel/internal/library"
)

// duplicateMemberView is one copy in a proposed duplicate group. LikeCount and
// PlayCount span every user: the report is admin-only, and what a copy carries
// is the fact an admin weighs when choosing which to keep.
type duplicateMemberView struct {
	TrackID     string `json:"track_id"`
	Title       string `json:"title"`
	ArtistID    string `json:"artist_id"`
	ArtistName  string `json:"artist_name"`
	AlbumID     string `json:"album_id"`
	AlbumTitle  string `json:"album_title"`
	FilePath    string `json:"file_path"`
	FileFormat  string `json:"file_format"`
	FileSize    int64  `json:"file_size"`
	DurationSec int32  `json:"duration_sec"`
	AddedAt     string `json:"added_at"`
	LikeCount   int64  `json:"like_count"`
	PlayCount   int64  `json:"play_count"`
	DiscNumber  *int32 `json:"disc_number"`
	TrackNumber *int32 `json:"track_number"`
	// StreamURL lets the review play each copy, to hear whether they are the
	// same song.
	StreamURL string `json:"stream_url"`
}

// duplicateGroupView is one proposal. SurvivorTrackID and SurvivorReason are
// the copy the report proposes keeping and the rule that chose it
// (library.ProposeSurvivor) — a default the merge lets an admin
// override.
type duplicateGroupView struct {
	ID                string   `json:"id"`
	Tier              string   `json:"tier"`
	WorstBitErrorRate *float32 `json:"worst_bit_error_rate"`
	DetectedAt        string   `json:"detected_at"`
	SurvivorTrackID   string   `json:"survivor_track_id"`
	SurvivorReason    string   `json:"survivor_reason"`
	// Class is the resolver's verdict (library.DuplicateClass), null until its
	// first pass; ResolveNote is why it left the group for an admin.
	Class       *string               `json:"class"`
	ResolveNote *string               `json:"resolve_note"`
	Members     []duplicateMemberView `json:"members"`
}

// duplicateSweepView is the latest sweep. State is "never" when none has run,
// which is what lets the page tell an empty report apart from a sweep that
// found nothing.
type duplicateSweepView struct {
	State            string  `json:"state"`
	StartedAt        *string `json:"started_at"`
	FinishedAt       *string `json:"finished_at"`
	Candidates       *int32  `json:"candidates"`
	GroupsFound      *int32  `json:"groups_found"`
	OversizeClusters *int32  `json:"oversize_clusters"`
	ErrorMessage     *string `json:"error_message"`
}

// duplicateViewCounts sizes each tab of the report.
type duplicateViewCounts struct {
	Review       int64 `json:"review"`
	CrossRelease int64 `json:"cross_release"`
	Resolved     int64 `json:"resolved"`
}

// Report views. cross_release groups are the same song on different
// releases, kept on purpose; everything else pending needs an admin.
const (
	duplicateViewReview       = "review"
	duplicateViewCrossRelease = "cross_release"
)

// adminDuplicatesResponse is the paged report. Total counts groups in View.
type adminDuplicatesResponse struct {
	Sweep        duplicateSweepView      `json:"sweep"`
	Fingerprints fingerprintCoverageResp `json:"fingerprints"`
	View         string                  `json:"view"`
	Counts       duplicateViewCounts     `json:"counts"`
	Total        int64                   `json:"total"`
	Limit        int                     `json:"limit"`
	Offset       int                     `json:"offset"`
	Groups       []duplicateGroupView    `json:"groups"`
}

// handleListDuplicates implements GET /api/admin/library/duplicates.
// ?view=review (the default) or cross_release picks the tab.
//
// Read-only. The sweep's state and the fingerprint backfill's progress travel
// with the groups because an empty report means three different things — still
// fingerprinting, never swept, or swept and clean — and the page has to say
// which.
func (h *handlers) handleListDuplicates(w http.ResponseWriter, r *http.Request) {
	limit, offset, err := parsePaging(r.URL.Query())
	if err != nil {
		writeErr(w, apierror.BadRequest("invalid_paging", "invalid limit or offset"))
		return
	}
	view := r.URL.Query().Get("view")
	if view == "" {
		view = duplicateViewReview
	}
	if view != duplicateViewReview && view != duplicateViewCrossRelease {
		writeErr(w, apierror.BadRequest("invalid_view", "unknown view"))
		return
	}
	ctx := r.Context()
	q := dbq.New(h.pool)

	sweep := duplicateSweepView{State: "never"}
	last, err := q.GetLatestDuplicateSweep(ctx)
	switch {
	case err == nil:
		sweep = duplicateSweepViewOf(last)
	case !errors.Is(err, pgx.ErrNoRows):
		h.logger.Error("admin: latest duplicate sweep", "err", err)
		writeErr(w, apierror.Internal(err))
		return
	}

	cov, err := h.fingerprintCoverage(ctx)
	if err != nil {
		h.logger.Error("admin: fingerprint coverage", "err", err)
		writeErr(w, apierror.Internal(err))
		return
	}
	counts, err := duplicateCounts(ctx, q)
	if err != nil {
		h.logger.Error("admin: count duplicate groups", "err", err)
		writeErr(w, apierror.Internal(err))
		return
	}
	total := counts.Review
	if view == duplicateViewCrossRelease {
		total = counts.CrossRelease
	}
	rows, err := q.ListPendingDuplicateGroupMembers(ctx, dbq.ListPendingDuplicateGroupMembersParams{
		View: view, PageLimit: int32(limit), PageOffset: int32(offset),
	})
	if err != nil {
		h.logger.Error("admin: list duplicate groups", "err", err)
		writeErr(w, apierror.Internal(err))
		return
	}

	writeJSON(w, http.StatusOK, adminDuplicatesResponse{
		Sweep:        sweep,
		Fingerprints: cov,
		View:         view,
		Counts:       counts,
		Total:        total,
		Limit:        limit,
		Offset:       offset,
		Groups:       foldDuplicateGroups(rows),
	})
}

// resolvedActions are the audit actions the "Resolved automatically" tab lists.
var resolvedActions = []string{
	string(audit.ActionDuplicateMerge), string(audit.ActionDuplicateDismiss), string(audit.ActionDuplicateWrongFile),
}

func duplicateCounts(ctx context.Context, q *dbq.Queries) (duplicateViewCounts, error) {
	var c duplicateViewCounts
	var err error
	if c.Review, err = q.CountPendingDuplicateGroupsInView(ctx, duplicateViewReview); err != nil {
		return c, err
	}
	if c.CrossRelease, err = q.CountPendingDuplicateGroupsInView(ctx, duplicateViewCrossRelease); err != nil {
		return c, err
	}
	c.Resolved, err = q.CountAuditLogByActions(ctx, dbq.CountAuditLogByActionsParams{Actions: resolvedActions, SystemOnly: true})
	return c, err
}

// resolvedActivityView is one merge the resolver made on its own (action
// duplicate_merge). Details is the audit row's metadata, which names the files.
type resolvedActivityView struct {
	ID        string          `json:"id"`
	Action    string          `json:"action"`
	CreatedAt string          `json:"created_at"`
	Details   json.RawMessage `json:"details"`
}

type resolvedActivityResponse struct {
	Total  int64                  `json:"total"`
	Limit  int                    `json:"limit"`
	Offset int                    `json:"offset"`
	Items  []resolvedActivityView `json:"items"`
}

// handleListResolvedDuplicates implements GET
// /api/admin/library/duplicates/resolved: what the resolver did by
// itself, newest first, read from the audit log so it outlives the groups.
func (h *handlers) handleListResolvedDuplicates(w http.ResponseWriter, r *http.Request) {
	limit, offset, err := parsePaging(r.URL.Query())
	if err != nil {
		writeErr(w, apierror.BadRequest("invalid_paging", "invalid limit or offset"))
		return
	}
	q := dbq.New(h.pool)
	total, err := q.CountAuditLogByActions(r.Context(), dbq.CountAuditLogByActionsParams{Actions: resolvedActions, SystemOnly: true})
	if err != nil {
		h.logger.Error("admin: count resolved duplicates", "err", err)
		writeErr(w, apierror.Internal(err))
		return
	}
	rows, err := q.ListAuditLogByActions(r.Context(), dbq.ListAuditLogByActionsParams{
		Actions: resolvedActions, SystemOnly: true, PageLimit: int32(limit), PageOffset: int32(offset),
	})
	if err != nil {
		h.logger.Error("admin: list resolved duplicates", "err", err)
		writeErr(w, apierror.Internal(err))
		return
	}
	items := make([]resolvedActivityView, 0, len(rows))
	for _, row := range rows {
		details := json.RawMessage(row.Metadata)
		if len(details) == 0 {
			details = json.RawMessage("{}")
		}
		items = append(items, resolvedActivityView{
			ID: uuidToString(row.ID), Action: row.Action, CreatedAt: formatTimestamp(row.CreatedAt), Details: details,
		})
	}
	writeJSON(w, http.StatusOK, resolvedActivityResponse{Total: total, Limit: limit, Offset: offset, Items: items})
}

func duplicateSweepViewOf(s dbq.DuplicateSweep) duplicateSweepView {
	v := duplicateSweepView{
		State:            "running",
		Candidates:       s.Candidates,
		GroupsFound:      s.GroupsFound,
		OversizeClusters: s.OversizeClusters,
		ErrorMessage:     s.ErrorMessage,
	}
	started := formatTimestamp(s.StartedAt)
	v.StartedAt = &started
	if s.FinishedAt.Valid {
		finished := formatTimestamp(s.FinishedAt)
		v.FinishedAt = &finished
		v.State = "finished"
	}
	return v
}

// foldDuplicateGroups folds the one-row-per-member query result into groups and
// proposes each group's survivor. It relies on the query ordering members of a
// group together, so a run-length fold is enough and the page order holds.
func foldDuplicateGroups(rows []dbq.ListPendingDuplicateGroupMembersRow) []duplicateGroupView {
	groups := make([]duplicateGroupView, 0, 8)
	var candidates [][]library.SurvivorCandidate
	for _, row := range rows {
		id := uuidToString(row.GroupID)
		if n := len(groups); n == 0 || groups[n-1].ID != id {
			groups = append(groups, duplicateGroupView{
				ID:                id,
				Tier:              row.Tier,
				WorstBitErrorRate: row.WorstBitErrorRate,
				DetectedAt:        formatTimestamp(row.DetectedAt),
				Class:             row.Class,
				ResolveNote:       row.ResolveNote,
			})
			candidates = append(candidates, nil)
		}
		n := len(groups) - 1
		trackID := uuidToString(row.TrackID)
		groups[n].Members = append(groups[n].Members, duplicateMemberView{
			TrackID:     trackID,
			Title:       row.Title,
			ArtistID:    uuidToString(row.ArtistID),
			ArtistName:  row.ArtistName,
			AlbumID:     uuidToString(row.AlbumID),
			AlbumTitle:  row.AlbumTitle,
			FilePath:    row.FilePath,
			FileFormat:  row.FileFormat,
			FileSize:    row.FileSize,
			DurationSec: row.DurationMs / 1000,
			AddedAt:     formatTimestamp(row.AddedAt),
			LikeCount:   row.LikeCount,
			PlayCount:   row.PlayCount,
			DiscNumber:  row.DiscNumber,
			TrackNumber: row.TrackNumber,
			StreamURL:   streamURL(row.TrackID),
		})
		candidates[n] = append(candidates[n], library.SurvivorCandidate{
			TrackID: trackID, FileFormat: row.FileFormat, FileSize: row.FileSize, AddedAt: row.AddedAt.Time,
			TagFit: library.TagFitScore(row.TrackNumber != nil, row.PositionClash, row.FilePath, row.AlbumTitle, row.HasMbid),
		})
	}
	for i := range groups {
		groups[i].SurvivorTrackID, groups[i].SurvivorReason = library.ProposeSurvivor(candidates[i])
	}
	return groups
}

// handleRunDuplicateSweep implements POST /api/admin/library/duplicates/sweep:
// 202 when a sweep starts, 409 sweep_in_progress when one is already running.
// The sweep outlives the request, so it runs on a background context, as
// handleTriggerScan's scan does.
func (h *handlers) handleRunDuplicateSweep(w http.ResponseWriter, _ *http.Request) {
	// Runs whatever the sweep interval says: the interval paces the automatic
	// sweep, and an operator pressing the button has already decided.
	started, err := library.TryStartDuplicateSweep(
		context.Background(), h.pool, h.logger.With("source", "manual"), h.fingerprintSettings.Get(),
	)
	if err != nil {
		h.logger.Error("admin: start duplicate sweep", "err", err)
		writeErr(w, apierror.Internal(err))
		return
	}
	if !started {
		writeErr(w, apierror.Conflict("sweep_in_progress", "a duplicate sweep is already running"))
		return
	}
	writeJSON(w, http.StatusAccepted, map[string]bool{"started": true})
}

// handleDismissDuplicateGroup implements POST
// /api/admin/library/duplicates/{id}/dismiss: "these are not duplicates". The
// sweep keeps the dismissal and will not propose that set of tracks again. On a
// cross-release group it also undoes the song link: the copies
// stop sharing likes from here on. 404 duplicate_group_not_pending when the
// group was already resolved or is gone.
func (h *handlers) handleDismissDuplicateGroup(w http.ResponseWriter, r *http.Request) {
	id, ok := parseUUID(chi.URLParam(r, "id"))
	if !ok {
		writeErr(w, apierror.BadRequest("invalid_id", "invalid id"))
		return
	}
	n, err := h.dismissDuplicateGroup(r.Context(), id)
	if err != nil {
		h.logger.Error("admin: dismiss duplicate group", "err", err)
		writeErr(w, apierror.Internal(err))
		return
	}
	if n == 0 {
		writeErr(w, apierror.New(http.StatusNotFound, "duplicate_group_not_pending", "that duplicate group is no longer waiting for a decision"))
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"status": "dismissed"})
}

// dismissDuplicateGroup dismisses the group and unlinks its copies as one song,
// together.
func (h *handlers) dismissDuplicateGroup(ctx context.Context, id pgtype.UUID) (int64, error) {
	tx, err := h.pool.Begin(ctx)
	if err != nil {
		return 0, err
	}
	defer func() { _ = tx.Rollback(ctx) }()
	tq := dbq.New(tx)
	n, err := tq.DismissDuplicateGroup(ctx, id)
	if err != nil || n == 0 {
		return n, err
	}
	if err := tq.UnlinkDuplicateGroupSongs(ctx, id); err != nil {
		return 0, err
	}
	return n, tx.Commit(ctx)
}

// mergeDuplicateRequest chooses the copy to keep. An empty survivor_track_id
// keeps the report's proposal.
type mergeDuplicateRequest struct {
	SurvivorTrackID string `json:"survivor_track_id"`
}

// mergeDuplicateResponse reports what the merge removed. RemovedPaths are files
// deleted from disk; an admin reads them to know exactly what went.
type mergeDuplicateResponse struct {
	SurvivorTrackID string   `json:"survivor_track_id"`
	RemovedPaths    []string `json:"removed_paths"`
}

// mergeRequestBodyLimit bounds the request body. It holds one id.
const mergeRequestBodyLimit = 1 << 16

// handleMergeDuplicateGroup implements POST
// /api/admin/library/duplicates/{id}/merge: keep one copy, move the others'
// likes, plays and playlist entries onto it, and delete the others' files and
// rows.
//
// Errors:
//   - 409 library_not_writable / 500 file_delete_failed when a file could not be
//     removed — nothing was changed (fileRemoveAPIError)
//   - 404 duplicate_group_not_pending when the group was already resolved
//   - 400 survivor_not_in_group, invalid_id, invalid_body
func (h *handlers) handleMergeDuplicateGroup(w http.ResponseWriter, r *http.Request) {
	admin, ok := requireUser(w, r)
	if !ok {
		return
	}
	groupID, ok := parseUUID(chi.URLParam(r, "id"))
	if !ok {
		writeErr(w, apierror.BadRequest("invalid_id", "invalid id"))
		return
	}
	var body mergeDuplicateRequest
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, mergeRequestBodyLimit)).Decode(&body); err != nil && !errors.Is(err, io.EOF) {
		writeErr(w, apierror.BadRequest("invalid_body", "invalid request body"))
		return
	}
	var survivorID pgtype.UUID // invalid: keep the proposal
	if body.SurvivorTrackID != "" {
		if survivorID, ok = parseUUID(body.SurvivorTrackID); !ok {
			writeErr(w, apierror.BadRequest("invalid_id", "invalid id"))
			return
		}
	}

	res, err := h.tracks.MergeDuplicates(r.Context(), groupID, survivorID, admin.ID)
	if err != nil {
		if apiErr, ok := fileRemoveAPIError(err); ok {
			logFileRemoveFailure(h.logger, apiErr, "group_id", uuidToString(groupID))
			writeErr(w, apiErr)
			return
		}
		switch {
		case errors.Is(err, library.ErrDuplicateGroupNotPending):
			writeErr(w, apierror.New(http.StatusNotFound, "duplicate_group_not_pending", "that duplicate group is no longer waiting for a decision"))
		case errors.Is(err, library.ErrSurvivorNotInGroup):
			writeErr(w, apierror.BadRequest("survivor_not_in_group", "the copy to keep is not in this group"))
		default:
			h.logger.Error("admin: merge duplicate group", "group_id", uuidToString(groupID), "err", err)
			writeErr(w, apierror.Internal(err))
		}
		return
	}

	resp := mergeDuplicateResponse{
		SurvivorTrackID: uuidToString(res.Survivor.TrackID),
		RemovedPaths:    make([]string, 0, len(res.Removed)),
	}
	for _, c := range res.Removed {
		resp.RemovedPaths = append(resp.RemovedPaths, c.FilePath)
	}
	writeJSON(w, http.StatusOK, resp)
}

// wrongSlotRequest is an admin's answer for one recording filling
// several of an album's slots. keep_track_id is the copy whose title the
// recording is; empty means they cannot say, and every copy goes.
type wrongSlotRequest struct {
	KeepTrackID string `json:"keep_track_id"`
}

// wrongSlotResponse reports what went.
type wrongSlotResponse struct {
	KeptTrackID  *string  `json:"kept_track_id"`
	RemovedPaths []string `json:"removed_paths"`
}

// handleRemoveWrongSlotFiles implements POST
// /api/admin/library/duplicates/{id}/remove-files: settle a group of one
// recording in several slots of an album the way the resolver would, with an
// admin's answer. The copies in slots that are not the recording's are
// removed and marked missing, so the slot shows as missing until a good copy
// arrives in the library. Merge is the wrong action there: it keeps one title
// whether or not it is the audio's.
//
// Errors:
//   - 409 library_not_writable / 500 file_delete_failed when a file could not be
//     removed (fileRemoveAPIError)
//   - 404 duplicate_group_not_pending when the group was already resolved
//   - 400 not_wrong_slot when the group is not one recording in several slots
//   - 400 survivor_not_in_group, invalid_id, invalid_body
func (h *handlers) handleRemoveWrongSlotFiles(w http.ResponseWriter, r *http.Request) {
	admin, ok := requireUser(w, r)
	if !ok {
		return
	}
	groupID, ok := parseUUID(chi.URLParam(r, "id"))
	if !ok {
		writeErr(w, apierror.BadRequest("invalid_id", "invalid id"))
		return
	}
	var body wrongSlotRequest
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, mergeRequestBodyLimit)).Decode(&body); err != nil && !errors.Is(err, io.EOF) {
		writeErr(w, apierror.BadRequest("invalid_body", "invalid request body"))
		return
	}
	var keepID pgtype.UUID // invalid: every copy goes
	if body.KeepTrackID != "" {
		if keepID, ok = parseUUID(body.KeepTrackID); !ok {
			writeErr(w, apierror.BadRequest("invalid_id", "invalid id"))
			return
		}
	}

	res, err := library.SettleWrongSlot(r.Context(), h.pool, h.logger, groupID, keepID, admin.ID)
	if err != nil {
		if apiErr, ok := fileRemoveAPIError(err); ok {
			logFileRemoveFailure(h.logger, apiErr, "group_id", uuidToString(groupID))
			writeErr(w, apiErr)
			return
		}
		switch {
		case errors.Is(err, library.ErrDuplicateGroupNotPending):
			writeErr(w, apierror.New(http.StatusNotFound, "duplicate_group_not_pending", "that duplicate group is no longer waiting for a decision"))
		case errors.Is(err, library.ErrNotWrongSlot):
			writeErr(w, apierror.BadRequest("not_wrong_slot", "this group is not a wrong-slot match"))
		case errors.Is(err, library.ErrSurvivorNotInGroup):
			writeErr(w, apierror.BadRequest("survivor_not_in_group", "the copy to keep is not in this group"))
		default:
			h.logger.Error("admin: remove wrong-slot files", "group_id", uuidToString(groupID), "err", err)
			writeErr(w, apierror.Internal(err))
		}
		return
	}

	resp := wrongSlotResponse{RemovedPaths: make([]string, 0, len(res.Removed))}
	if res.Kept != nil {
		id := uuidToString(res.Kept.TrackID)
		resp.KeptTrackID = &id
	}
	for _, c := range res.Removed {
		resp.RemovedPaths = append(resp.RemovedPaths, c.FilePath)
	}
	writeJSON(w, http.StatusOK, resp)
}
