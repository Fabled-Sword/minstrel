import { afterEach, describe, expect, test, vi } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/svelte';
import { mockQuery } from '../../../test-utils/query';
import { emptyQuarantineMock } from '../../../test-utils/mocks/quarantine';
import type { PlaylistDetail } from '#lib/api/types.js';

// Project canonical: $app/state (rune-state), not $app/stores (legacy
// reactive store). The page module exports an object with a `params`
// getter rather than a Svelte store.
vi.mock('$app/state', () => ({
  page: { params: { id: 'p1' } }
}));

vi.mock('$app/navigation', () => ({ goto: vi.fn() }));

vi.mock('#lib/api/playlists.js', () => ({
  createPlaylistQuery: vi.fn(),
  updatePlaylist: vi.fn().mockResolvedValue(undefined),
  deletePlaylist: vi.fn().mockResolvedValue(undefined),
  removePlaylistTrack: vi.fn().mockResolvedValue(undefined),
  reorderPlaylist: vi.fn().mockResolvedValue(undefined),
  refreshSystem: vi.fn().mockResolvedValue({ playlist_id: 'p1', track_count: 5, track_ids: [] })
}));

vi.mock('#lib/auth/store.svelte.js', () => ({
  user: { value: { id: 'u-self', username: 'me', is_admin: false } }
}));

vi.mock('#lib/player/store.svelte.js', () => ({
  playQueue: vi.fn(),
  enqueueTracks: vi.fn(),
  playNext: vi.fn(),
  enqueueTrack: vi.fn(),
  playRadio: vi.fn(),
  player: { current: undefined }
}));

// Cascade through PlaylistTrackRow's mocks (LikeButton + TrackMenu
// transitively).
vi.mock('#lib/api/likes.js', () => ({
  createLikedIdsQuery: () => ({ subscribe: () => () => {}, data: { track_ids: [], album_ids: [], artist_ids: [] } }),
  likeEntity: vi.fn(),
  unlikeEntity: vi.fn()
}));
vi.mock('#lib/api/quarantine.js', () => emptyQuarantineMock());

import PlaylistDetailPage from './+page.svelte';
import { createPlaylistQuery, deletePlaylist, refreshSystem } from '#lib/api/playlists.js';
import { playQueue } from '#lib/player/store.svelte.js';

const mockedQuery = createPlaylistQuery as ReturnType<typeof vi.fn>;

const ownDetail: PlaylistDetail = {
  id: 'p1', user_id: 'u-self', owner_username: 'me', name: 'Mine',
  description: '', is_public: false, kind: 'user', system_variant: null, refreshable: false, seed_artist_id: null, cover_url: '', track_count: 2, duration_sec: 274,
  created_at: '', updated_at: '',
  tracks: [
    { position: 0, track_id: 't1', album_id: 'a1', artist_id: 'ar1', title: 'A', artist_name: 'X', album_title: 'Y', duration_sec: 137, stream_url: '/api/tracks/t1/stream', added_at: '', unavailable: false },
    { position: 1, track_id: 't2', album_id: 'a1', artist_id: 'ar1', title: 'B', artist_name: 'X', album_title: 'Y', duration_sec: 137, stream_url: '/api/tracks/t2/stream', added_at: '', unavailable: false }
  ]
};

afterEach(() => vi.clearAllMocks());

describe('Playlist detail page', () => {
  // A missing file stays in the list but is never queued: the page builds
  // its queue through playlistTrackToRef, which skips it as it skips a
  // removed track.
  test('Play queues every playable entry and skips a missing file', async () => {
    const withMissing: PlaylistDetail = {
      ...ownDetail,
      track_count: 3,
      tracks: [
        ...ownDetail.tracks,
        { ...ownDetail.tracks[1], position: 2, track_id: 't3', title: 'C', stream_url: null, unavailable: true }
      ]
    };
    mockedQuery.mockReturnValue(mockQuery({ data: withMissing }));
    render(PlaylistDetailPage);
    await fireEvent.click(screen.getByRole('button', { name: 'Play Mine' }));
    const [queued, start] = (playQueue as ReturnType<typeof vi.fn>).mock.calls[0];
    expect(queued.map((t: { id: string }) => t.id)).toEqual(['t1', 't2']);
    expect(start).toBe(0);
  });

  test('clicking a row starts the queue at that track', async () => {
    mockedQuery.mockReturnValue(mockQuery({ data: ownDetail }));
    render(PlaylistDetailPage);
    await fireEvent.click(screen.getByText('B'));
    const [queued, start] = (playQueue as ReturnType<typeof vi.fn>).mock.calls.at(-1)!;
    expect(queued[start].id).toBe('t2');
  });

  test('Shuffle queues the same playable entries', async () => {
    mockedQuery.mockReturnValue(mockQuery({ data: ownDetail }));
    render(PlaylistDetailPage);
    await fireEvent.click(screen.getByRole('button', { name: 'Shuffle Mine' }));
    const [queued] = (playQueue as ReturnType<typeof vi.fn>).mock.calls.at(-1)!;
    expect(queued.map((t: { id: string }) => t.id).sort()).toEqual(['t1', 't2']);
  });

  test('renders header + tracks for owner', () => {
    mockedQuery.mockReturnValue(mockQuery({ data: ownDetail }));
    render(PlaylistDetailPage);
    expect(screen.getByText('Mine')).toBeInTheDocument();
    expect(screen.getByText('A')).toBeInTheDocument();
    expect(screen.getByText('B')).toBeInTheDocument();
    expect(screen.getByLabelText(/edit playlist/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/delete playlist/i)).toBeInTheDocument();
  });

  test('hides edit + delete for non-owner', () => {
    mockedQuery.mockReturnValue(mockQuery({
      data: { ...ownDetail, user_id: 'u-other', owner_username: 'bob', is_public: true }
    }));
    render(PlaylistDetailPage);
    expect(screen.queryByLabelText(/edit playlist/i)).not.toBeInTheDocument();
    expect(screen.queryByLabelText(/delete playlist/i)).not.toBeInTheDocument();
  });

  test('Copy-link button appears only when owner AND playlist is public', async () => {
    // Owner + private → no button
    mockedQuery.mockReturnValue(mockQuery({ data: ownDetail }));
    const { unmount } = render(PlaylistDetailPage);
    expect(screen.queryByLabelText(/copy public link/i)).not.toBeInTheDocument();
    unmount();

    // Owner + public → button appears
    mockedQuery.mockReturnValue(mockQuery({ data: { ...ownDetail, is_public: true } }));
    render(PlaylistDetailPage);
    expect(screen.getByLabelText(/copy public link/i)).toBeInTheDocument();
  });

  test('Copy-link writes the absolute /playlists/[id] URL to clipboard', async () => {
    mockedQuery.mockReturnValue(mockQuery({ data: { ...ownDetail, is_public: true } }));
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
    render(PlaylistDetailPage);
    await fireEvent.click(screen.getByLabelText(/copy public link/i));
    // jsdom's window.location.origin is "http://localhost" by default.
    // Match by suffix to stay resilient to vitest config changes.
    await waitFor(() =>
      expect(writeText).toHaveBeenCalledWith(expect.stringMatching(/\/playlists\/p1$/))
    );
  });

  test('Delete asks in a dialog, then deletes', async () => {
    mockedQuery.mockReturnValue(mockQuery({ data: ownDetail }));
    render(PlaylistDetailPage);
    await fireEvent.click(screen.getByRole('button', { name: 'Delete playlist' }));
    expect(deletePlaylist).not.toHaveBeenCalled();
    expect(screen.getByRole('dialog', { name: 'Delete this playlist?' })).toBeTruthy();
    await fireEvent.click(screen.getByRole('button', { name: 'Confirm delete playlist' }));
    await waitFor(() => expect(deletePlaylist).toHaveBeenCalledWith('p1'));
  });

  // Refresh is offered exactly when the server says the playlist can be
  // rebuilt, whatever kind of mix it is.
  test.each([
    ['a refreshable system mix', { kind: 'system', system_variant: 'discover', refreshable: true }, true],
    ['a system mix that cannot be rebuilt', { kind: 'system', system_variant: 'songs_like_artist', refreshable: false }, false],
    ["a listener's own playlist", {}, false]
  ] as const)('Refresh on %s', (_label, over, shown) => {
    mockedQuery.mockReturnValue(mockQuery({ data: { ...ownDetail, ...over } as PlaylistDetail }));
    render(PlaylistDetailPage);
    expect(!!screen.queryByLabelText(/refresh playlist/i)).toBe(shown);
  });

  test('Refresh button calls refreshSystem with the variant', async () => {
    const discoverDetail: PlaylistDetail = {
      ...ownDetail,
      kind: 'system',
      system_variant: 'discover',
      refreshable: true
    };
    mockedQuery.mockReturnValue(mockQuery({ data: discoverDetail }));
    render(PlaylistDetailPage);
    await fireEvent.click(screen.getByLabelText(/refresh playlist/i));
    await waitFor(() => expect(refreshSystem).toHaveBeenCalledWith('discover'));
  });
});
