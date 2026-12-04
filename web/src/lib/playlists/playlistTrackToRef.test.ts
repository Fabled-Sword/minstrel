import { describe, expect, test } from 'vitest';
import type { PlaylistTrack } from '#lib/api/types.js';
import { playlistTrackToRef } from './playlistTrackToRef';

const row: PlaylistTrack = {
  position: 0,
  track_id: 't-1',
  album_id: 'a-1',
  artist_id: 'ar-1',
  title: 'Prismatic',
  artist_name: 'Fields of Ontario',
  album_title: 'MHTRTW',
  duration_sec: 137,
  stream_url: '/api/tracks/t-1/stream',
  added_at: '',
  unavailable: false
};

describe('playlistTrackToRef', () => {
  test('maps a playable row onto a TrackRef', () => {
    expect(playlistTrackToRef(row)).toEqual({
      id: 't-1',
      title: 'Prismatic',
      album_id: 'a-1',
      album_title: 'MHTRTW',
      artist_id: 'ar-1',
      artist_name: 'Fields of Ontario',
      duration_sec: 137,
      stream_url: '/api/tracks/t-1/stream'
    });
  });

  test('returns null when the upstream track was removed', () => {
    expect(playlistTrackToRef({ ...row, track_id: null, stream_url: null })).toBeNull();
  });

  // This is what makes a missing file "get skipped": every queue builder
  // filters the nulls out of this mapper, so nothing downstream has to know
  // about missing_since. If this stops returning null, the player will try
  // to stream a file that is not there.
  test('returns null when the file is missing, even with ids intact', () => {
    expect(playlistTrackToRef({ ...row, unavailable: true, stream_url: null })).toBeNull();
  });

  // Belt and braces: the server withholds stream_url for a missing file, but
  // the flag alone must be enough — a client that trusted only the URL would
  // happily queue a stale one from cache.
  test('the flag alone disqualifies a row', () => {
    expect(playlistTrackToRef({ ...row, unavailable: true })).toBeNull();
  });
});
