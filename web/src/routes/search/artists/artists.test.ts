import { afterEach, describe, expect, test, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/svelte';
import { mockInfiniteQuery } from '../../../test-utils/query';
import { installIntersectionObserverMock } from '#test-utils/intersectionObserver.js';
import { emptyLikesMock } from '../../../test-utils/mocks/likes';
import { pageUrlModule } from '#test-utils/mocks/appState.js';
import type { ArtistRef } from '#lib/api/types.js';

const state = vi.hoisted(() => ({ pageUrl: new URL('http://localhost/search/artists?q=marlo') }));

vi.mock('$app/state', () => pageUrlModule(state));

vi.mock('#lib/api/queries.js', () => ({
  createSearchArtistsInfiniteQuery: vi.fn()
}));

vi.mock('#lib/api/likes.js', () => emptyLikesMock());

import ArtistsOverflow from './+page.svelte';
import { createSearchArtistsInfiniteQuery } from '#lib/api/queries.js';
import { page } from '#test-utils/fixtures/page.js';


afterEach(() => {
  vi.clearAllMocks();
  state.pageUrl = new URL('http://localhost/search/artists?q=marlo');
});

describe('search artists overflow', () => {
  test('renders a row per artist', () => {
    const a1: ArtistRef = { id: 'a1', name: 'Marlo Davies',  sort_name: 'Marlo Davies',  album_count: 12, cover_url: '' };
    const a2: ArtistRef = { id: 'a2', name: 'Marlo Mosby', sort_name: 'Marlo Mosby', album_count: 1,  cover_url: '' };
    (createSearchArtistsInfiniteQuery as ReturnType<typeof vi.fn>).mockReturnValue(
      mockInfiniteQuery({ pages: [page([a1, a2], 2)] })
    );
    render(ArtistsOverflow);
    expect(screen.getByRole('link', { name: /Marlo Davies/ })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /Marlo Mosby/ })).toBeInTheDocument();
  });

  // No button; reaching the end of the list loads the next page.
  test('scrolling to the end loads the next page', async () => {
    const io = installIntersectionObserverMock();
    const fetchNextPage = vi.fn();
    (createSearchArtistsInfiniteQuery as ReturnType<typeof vi.fn>).mockReturnValue(
      mockInfiniteQuery({
        pages: [page<ArtistRef>([], 100)],
        hasNextPage: true,
        fetchNextPage
      })
    );
    render(ArtistsOverflow);
    expect(screen.queryByRole('button', { name: /load more/i })).not.toBeInTheDocument();
    await waitFor(() => {
      io.scrollToEnd();
      expect(fetchNextPage).toHaveBeenCalled();
    });
  });

  test('nothing more to load: no sentinel', () => {
    (createSearchArtistsInfiniteQuery as ReturnType<typeof vi.fn>).mockReturnValue(
      mockInfiniteQuery({ pages: [page<ArtistRef>([{ id: 'a', name: 'A', sort_name: 'A', album_count: 1, cover_url: '' }], 1)] })
    );
    const { container } = render(ArtistsOverflow);
    expect(container.querySelector('div[aria-hidden="true"].h-px')).toBeNull();
  });

  test('empty q shows a prompt and fires no query', () => {
    state.pageUrl = new URL('http://localhost/search/artists');
    render(ArtistsOverflow);
    expect(screen.getByText(/no query/i)).toBeInTheDocument();
    // An empty query string leaves the search switched off.
    expect((createSearchArtistsInfiniteQuery as ReturnType<typeof vi.fn>).mock.calls[0][0]()).toBe('');
  });
});
