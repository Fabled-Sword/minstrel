import { describe, expect, test } from 'vitest';
import { errorCounts, mergeHandled, mergeReports } from './reports';
import type { AdminPlaybackError, AdminQuarantineRow, QuarantineActionRow } from '#lib/api/types.js';

const flagged = (track: string, at: string): AdminQuarantineRow => ({
  track_id: track,
  track_title: `T${track}`,
  artist_name: 'A',
  album_title: 'Al',
  album_id: 'al',
  report_count: 1,
  latest_at: at,
  reason_counts: { bad_rip: 1 },
  reports: [{ user_id: 'u', username: 'alice', reason: 'bad_rip', created_at: at }]
});

const failed = (id: string, track: string, at: string, kind: AdminPlaybackError['kind'] = 'load_failed'): AdminPlaybackError => ({
  id,
  track_id: track,
  user_id: 'u',
  username: 'bob',
  client_id: 'android',
  kind,
  occurred_at: at,
  track_title: `T${track}`,
  track_file_path: `/music/${track}.flac`,
  artist_name: 'A',
  album_title: 'Al',
  album_id: 'al'
});

describe('mergeReports', () => {
  test('a track both flagged and failing to play is one row carrying both, newest first', () => {
    const rows = mergeReports(
      [flagged('1', '2026-10-01T00:00:00Z'), flagged('2', '2026-10-05T00:00:00Z')],
      [failed('e1', '1', '2026-10-09T00:00:00Z'), failed('e2', '3', '2026-10-03T00:00:00Z', 'stalled')]
    );
    expect(rows.map((r) => r.track_id)).toEqual(['1', '2', '3']);
    expect(rows[0].reports).toHaveLength(1);
    expect(rows[0].errors.map((e) => e.id)).toEqual(['e1']);
    expect(rows[0].latest).toBe('2026-10-09T00:00:00Z');
    expect(rows[2].reports).toHaveLength(0);
    expect(rows[2].file_path).toBe('/music/3.flac');
  });

  test('errors are counted by kind', () => {
    const [row] = mergeReports([], [failed('a', '1', '2026-10-01T00:00:00Z'), failed('b', '1', '2026-10-02T00:00:00Z'), failed('c', '1', '2026-10-03T00:00:00Z', 'stalled')]);
    expect(errorCounts(row)).toEqual([['load_failed', 2], ['stalled', 1]]);
  });
});

describe('mergeHandled', () => {
  test('cleared reports, deletions and resolved errors read as one history, newest first', () => {
    const action: QuarantineActionRow = {
      id: 'x', track_id: '1', track_title: 'T1', artist_name: 'A', action: 'deleted_file',
      affected_users: 1, created_at: '2026-10-02T00:00:00Z'
    };
    const fixed = { ...failed('e', '2', '2026-10-01T00:00:00Z'), resolved_at: '2026-10-04T00:00:00Z', resolution: 'fixed' as const };
    expect(mergeHandled([action], [fixed]).map((r) => r.what)).toEqual(['Playback error marked fixed', 'Removed from the library']);
  });
});
