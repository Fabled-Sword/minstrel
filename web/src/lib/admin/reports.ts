import type {
  AdminPlaybackError,
  AdminQuarantineReport,
  AdminQuarantineRow,
  QuarantineActionRow,
  QuarantineReason,
  PlaybackErrorKind
} from '#lib/api/types.js';

// Admin › Reports: a broken track is one thing to decide about,
// whether a listener flagged it or it failed to play, so the two sources
// fold into one row per track. The rail's count (the summary's `reports`)
// counts the same way, by track.

export type ReportRow = {
  track_id: string;
  title: string;
  artist: string;
  album: string;
  album_id: string;
  file_path: string | null;
  reports: AdminQuarantineReport[];
  reason_counts: Partial<Record<QuarantineReason, number>>;
  errors: AdminPlaybackError[];
  latest: string;
};

export const REASON_LABELS: Record<QuarantineReason, string> = {
  bad_rip: 'Bad rip',
  wrong_file: 'Wrong file',
  wrong_tags: 'Wrong tags',
  duplicate: 'Duplicate',
  other: 'Other'
};

export const ERROR_LABELS: Record<PlaybackErrorKind, string> = {
  zero_duration: 'Zero duration',
  load_failed: "Wouldn't load",
  stalled: 'Stalled'
};

const later = (a: string, b: string) => (new Date(a) > new Date(b) ? a : b);

export function mergeReports(flagged: AdminQuarantineRow[], errors: AdminPlaybackError[]): ReportRow[] {
  const byTrack = new Map<string, ReportRow>();
  for (const q of flagged) {
    byTrack.set(q.track_id, {
      track_id: q.track_id,
      title: q.track_title,
      artist: q.artist_name,
      album: q.album_title,
      album_id: q.album_id,
      file_path: null,
      reports: q.reports,
      reason_counts: q.reason_counts,
      errors: [],
      latest: q.latest_at
    });
  }
  for (const e of errors) {
    let row = byTrack.get(e.track_id);
    if (!row) {
      row = {
        track_id: e.track_id,
        title: e.track_title,
        artist: e.artist_name,
        album: e.album_title,
        album_id: e.album_id,
        file_path: null,
        reports: [],
        reason_counts: {},
        errors: [],
        latest: e.occurred_at
      };
      byTrack.set(e.track_id, row);
    }
    row.errors.push(e);
    row.file_path = e.track_file_path;
    row.latest = later(row.latest, e.occurred_at);
  }
  return [...byTrack.values()].sort((a, b) => new Date(b.latest).getTime() - new Date(a.latest).getTime());
}

// How many of each playback-error kind, for the row's pills.
export function errorCounts(row: ReportRow): [PlaybackErrorKind, number][] {
  const counts = new Map<PlaybackErrorKind, number>();
  for (const e of row.errors) counts.set(e.kind, (counts.get(e.kind) ?? 0) + 1);
  return [...counts.entries()];
}

// The Handled view: what was done about past reports, newest first.
export type HandledRow = { key: string; title: string; artist: string; what: string; at: string };

const ACTION_LABELS: Record<QuarantineActionRow['action'], string> = {
  resolved: 'Reports cleared',
  removed_file: 'File removed, track waits for a good copy',
  deleted_file: 'Removed from the library',
  deleted_album: 'Album deleted'
};

const RESOLUTION_LABELS: Record<string, string> = {
  fixed: 'Playback error marked fixed',
  ignored: 'Playback error ignored',
  hidden: 'Hidden after a playback error',
  deleted: 'File deleted after a playback error'
};

export function mergeHandled(actions: QuarantineActionRow[], resolved: AdminPlaybackError[]): HandledRow[] {
  const rows: HandledRow[] = [
    ...actions.map((a) => ({
      key: `a:${a.id}`,
      title: a.track_title,
      artist: a.artist_name,
      what: ACTION_LABELS[a.action] ?? a.action,
      at: a.created_at
    })),
    ...resolved
      .filter((e) => e.resolved_at)
      .map((e) => ({
        key: `e:${e.id}`,
        title: e.track_title,
        artist: e.artist_name,
        what: RESOLUTION_LABELS[e.resolution ?? ''] ?? 'Playback error resolved',
        at: e.resolved_at as string
      }))
  ];
  return rows.sort((a, b) => new Date(b.at).getTime() - new Date(a.at).getTime());
}
