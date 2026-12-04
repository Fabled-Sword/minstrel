import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/svelte';
import type { HistoryEvent } from '#lib/api/history.js';
import { makeTrack } from '#test-utils/fixtures/track.js';
import { emptyLikesMock } from '../../test-utils/mocks/likes';
import { emptyQuarantineMock } from '../../test-utils/mocks/quarantine';

const playQueue = vi.fn();

// The row is a TrackListRow, so LikeButton and TrackMenu render too.
vi.mock('#lib/player/store.svelte.js', () => ({
  playQueue: (...args: unknown[]) => playQueue(...args),
  playNext: vi.fn(),
  enqueueTrack: vi.fn(),
  playRadio: vi.fn(),
  player: { current: undefined }
}));

vi.mock('#lib/auth/store.svelte.js', () => ({
  user: { value: { id: 'u1', username: 'me', is_admin: false } }
}));

vi.mock('$app/navigation', () => ({ goto: vi.fn() }));

vi.mock('#lib/api/likes.js', () => emptyLikesMock());

vi.mock('#lib/api/quarantine.js', () => emptyQuarantineMock());

// Imported after the mocks: the component pulls in LikeButton, whose
// mocked module must already be initialised.
import HistoryRow from './HistoryRow.svelte';

const sampleTrack = makeTrack({
  title: 'Song Title',
  album_title: 'Album',
  artist_name: 'Artist Name'
});

const sampleEvent: HistoryEvent = {
  id: 'event-1',
  played_at: new Date(Date.now() - 10 * 60 * 1000).toISOString(),
  track: sampleTrack
};

describe('HistoryRow', () => {
  beforeEach(() => {
    playQueue.mockClear();
  });

  it('renders track title, artist, and album', () => {
    render(HistoryRow, { props: { event: sampleEvent } });
    expect(screen.getByText('Song Title')).toBeInTheDocument();
    expect(screen.getByText(/Artist Name/)).toBeInTheDocument();
    expect(screen.getByText(/Album/)).toBeInTheDocument();
  });

  it('clicking the row calls playQueue([track], 0)', async () => {
    render(HistoryRow, { props: { event: sampleEvent } });
    const row = screen.getByRole('button', { name: /play song title/i });
    await fireEvent.click(row);
    expect(playQueue).toHaveBeenCalledWith([sampleTrack], 0, { source: 'history' });
  });

  it('carries the shared row controls: like, radio, add and the menu', () => {
    render(HistoryRow, { props: { event: sampleEvent } });
    expect(screen.getByRole('button', { name: /play radio/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /add song title to queue/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /track actions for/i })).toBeInTheDocument();
  });

  it('renders a relative timestamp for events under 1 hour ago', () => {
    render(HistoryRow, { props: { event: sampleEvent } });
    expect(screen.getByText(/\d+m ago/)).toBeInTheDocument();
  });
});
