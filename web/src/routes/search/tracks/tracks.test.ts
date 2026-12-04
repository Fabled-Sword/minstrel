import { afterEach, describe, expect, test, vi } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/svelte';
import { mockInfiniteQuery } from '../../../test-utils/query';
import { installIntersectionObserverMock } from '#test-utils/intersectionObserver.js';
import { emptyLikesMock } from '../../../test-utils/mocks/likes';
import { emptyQuarantineMock } from '../../../test-utils/mocks/quarantine';
import { pageUrlModule } from '#test-utils/mocks/appState.js';
import type { TrackRef } from '#lib/api/types.js';
import { makeTrack } from '#test-utils/fixtures/track.js';

const state = vi.hoisted(() => ({ pageUrl: new URL('http://localhost/search/tracks?q=marlo') }));

vi.mock('$app/state', () => pageUrlModule(state));

vi.mock('#lib/api/queries.js', () => ({
  createSearchTracksInfiniteQuery: vi.fn()
}));

vi.mock('#lib/player/store.svelte.js', () => ({
  playQueue: vi.fn(),
  playRadio: vi.fn(),
  enqueueTrack: vi.fn(),
  player: { current: undefined }
}));

vi.mock('#lib/api/likes.js', () => emptyLikesMock());

vi.mock('#lib/api/quarantine.js', () => emptyQuarantineMock());

import TracksOverflow from './+page.svelte';
import { createSearchTracksInfiniteQuery } from '#lib/api/queries.js';
import { playRadio } from '#lib/player/store.svelte.js';
import { page } from '#test-utils/fixtures/page.js';


const track = makeTrack({ title: 'So Then' });

afterEach(() => {
  vi.clearAllMocks();
  state.pageUrl = new URL('http://localhost/search/tracks?q=marlo');
});

describe('search tracks overflow', () => {
  test('renders a TrackRow per track', () => {
    (createSearchTracksInfiniteQuery as ReturnType<typeof vi.fn>).mockReturnValue(
      mockInfiniteQuery({ pages: [page([track], 1)] })
    );
    render(TracksOverflow);
    expect(screen.getByRole('button', { name: 'So Then' })).toBeInTheDocument();
  });

  test('clicking a track row triggers playRadio with the track id', async () => {
    (createSearchTracksInfiniteQuery as ReturnType<typeof vi.fn>).mockReturnValue(
      mockInfiniteQuery({ pages: [page([track], 1)] })
    );
    render(TracksOverflow);
    await fireEvent.click(screen.getByRole('button', { name: 'So Then' }));
    expect(playRadio).toHaveBeenCalledWith('t1');
  });

  // No button; reaching the end of the list loads the next page.
  test('scrolling to the end loads the next page', async () => {
    const io = installIntersectionObserverMock();
    const fetchNextPage = vi.fn();
    (createSearchTracksInfiniteQuery as ReturnType<typeof vi.fn>).mockReturnValue(
      mockInfiniteQuery({
        pages: [page<TrackRef>([], 100)],
        hasNextPage: true,
        fetchNextPage
      })
    );
    render(TracksOverflow);
    expect(screen.queryByRole('button', { name: /load more/i })).not.toBeInTheDocument();
    await waitFor(() => {
      io.scrollToEnd();
      expect(fetchNextPage).toHaveBeenCalled();
    });
  });

  test('empty q shows a prompt', () => {
    state.pageUrl = new URL('http://localhost/search/tracks');
    render(TracksOverflow);
    expect(screen.getByText(/no query/i)).toBeInTheDocument();
  });
});
