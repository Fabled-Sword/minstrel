import { afterEach, describe, expect, test, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/svelte';
import { mockInfiniteQuery } from '../../../test-utils/query';
import { installIntersectionObserverMock } from '#test-utils/intersectionObserver.js';
import { emptyLikesMock } from '../../../test-utils/mocks/likes';
import { apiClientMock } from '../../../test-utils/mocks/client';
import { pageUrlModule } from '#test-utils/mocks/appState.js';
import type { AlbumRef } from '#lib/api/types.js';

const state = vi.hoisted(() => ({ pageUrl: new URL('http://localhost/search/albums?q=marlo') }));

vi.mock('$app/state', () => pageUrlModule(state));

vi.mock('#lib/api/queries.js', () => ({
  createSearchAlbumsInfiniteQuery: vi.fn()
}));

vi.mock('#lib/api/client.js', () => apiClientMock());
vi.mock('#lib/player/store.svelte.js', () => ({
  enqueueTracks: vi.fn()
}));

vi.mock('#lib/api/likes.js', () => emptyLikesMock());

import AlbumsOverflow from './+page.svelte';
import { createSearchAlbumsInfiniteQuery } from '#lib/api/queries.js';
import { page } from '#test-utils/fixtures/page.js';


const album: AlbumRef = {
  id: 'al1', title: 'Kind of Grey', sort_title: 'Kind of Grey', artist_id: 'a1', artist_name: 'Marlo Davies',
  year: 1959, track_count: 5, duration_sec: 2630, cover_url: '/api/albums/al1/cover', cover_art_source: null
};

afterEach(() => {
  vi.clearAllMocks();
  state.pageUrl = new URL('http://localhost/search/albums?q=marlo');
});

describe('search albums overflow', () => {
  test('renders an AlbumCard per album', () => {
    (createSearchAlbumsInfiniteQuery as ReturnType<typeof vi.fn>).mockReturnValue(
      mockInfiniteQuery({ pages: [page([album], 1)] })
    );
    render(AlbumsOverflow);
    expect(screen.getByRole('link', { name: /Kind of Grey/ })).toHaveAttribute('href', '/albums/al1');
  });

  // No button; reaching the end of the list loads the next page.
  test('scrolling to the end loads the next page', async () => {
    const io = installIntersectionObserverMock();
    const fetchNextPage = vi.fn();
    (createSearchAlbumsInfiniteQuery as ReturnType<typeof vi.fn>).mockReturnValue(
      mockInfiniteQuery({
        pages: [page<AlbumRef>([], 100)],
        hasNextPage: true,
        fetchNextPage
      })
    );
    render(AlbumsOverflow);
    expect(screen.queryByRole('button', { name: /load more/i })).not.toBeInTheDocument();
    await waitFor(() => {
      io.scrollToEnd();
      expect(fetchNextPage).toHaveBeenCalled();
    });
  });

  test('empty q shows a prompt', () => {
    state.pageUrl = new URL('http://localhost/search/albums');
    render(AlbumsOverflow);
    expect(screen.getByText(/no query/i)).toBeInTheDocument();
  });
});
