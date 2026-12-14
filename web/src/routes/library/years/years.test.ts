import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest';
import { render, screen, waitFor, fireEvent } from '@testing-library/svelte';
import { mockInfiniteQuery, mockQuery } from '#test-utils/query.js';
import { page } from '#test-utils/fixtures/page.js';
import { installIntersectionObserverMock } from '#test-utils/intersectionObserver.js';
import { pageUrlModule } from '#test-utils/mocks/appState.js';
import { apiClientMock } from '#test-utils/mocks/client.js';
import { emptyLikesMock } from '#test-utils/mocks/likes.js';
import type { AlbumRef } from '#lib/api/types.js';

const pageState = vi.hoisted(() => ({
  pageUrl: new URL('http://localhost/library/years')
}));

vi.mock('$app/state', () => pageUrlModule(pageState));

vi.mock('#lib/api/browse.js', () => ({
  BROWSE_PAGE_SIZE: 2,
  createAlbumYearsQuery: vi.fn(),
  createAlbumsByYearInfiniteQuery: vi.fn()
}));

vi.mock('#lib/api/client.js', () => apiClientMock());
vi.mock('#lib/api/likes.js', () => emptyLikesMock());
vi.mock('#lib/player/store.svelte.js', () => ({
  playQueue: vi.fn(),
  playRadio: vi.fn(),
  enqueueTrack: vi.fn(),
  enqueueTracks: vi.fn(),
  player: { current: undefined }
}));

import YearsPage from './+page.svelte';
import { createAlbumYearsQuery, createAlbumsByYearInfiniteQuery } from '#lib/api/browse.js';

const asMock = (fn: unknown) => fn as ReturnType<typeof vi.fn>;

let io: ReturnType<typeof installIntersectionObserverMock>;
beforeEach(() => {
  io = installIntersectionObserverMock();
});

function album(id: string, title: string): AlbumRef {
  return {
    id,
    title,
    sort_title: title,
    artist_id: 'ar1',
    artist_name: 'Someone',
    year: 1999,
    track_count: 1,
    duration_sec: 100,
    cover_url: '',
    cover_art_source: null
  };
}

afterEach(() => {
  pageState.pageUrl = new URL('http://localhost/library/years');
  vi.clearAllMocks();
});

describe('/library/years index', () => {
  test('groups years into decades, newest decade first', () => {
    asMock(createAlbumYearsQuery).mockReturnValue(
      mockQuery({
        data: [
          { year: 2020, album_count: 3 },
          { year: 1995, album_count: 2 },
          { year: 1991, album_count: 1 }
        ]
      })
    );
    render(YearsPage);

    const headings = screen.getAllByRole('heading', { level: 2 }).map((h) => h.textContent ?? '');
    const decades = headings.map((t) => t.trim().split(/\s+/)[0]);
    expect(decades).toEqual(['2020s', '1990s']);
  });

  test('sums album counts per decade', () => {
    asMock(createAlbumYearsQuery).mockReturnValue(
      mockQuery({
        data: [
          { year: 1995, album_count: 2 },
          { year: 1991, album_count: 5 }
        ]
      })
    );
    render(YearsPage);

    // 2 + 5 across the decade, not per-year.
    const heading = screen.getByRole('heading', { level: 2 });
    expect(heading.textContent).toMatch(/1990s\s*·\s*7/);
  });

  test('years within a decade run newest first', () => {
    asMock(createAlbumYearsQuery).mockReturnValue(
      mockQuery({
        data: [
          { year: 1991, album_count: 1 },
          { year: 1997, album_count: 1 },
          { year: 1994, album_count: 1 }
        ]
      })
    );
    render(YearsPage);

    const links = screen.getAllByRole('link').map((a) => a.getAttribute('href'));
    expect(links).toEqual([
      '/library/years?y=1997',
      '/library/years?y=1994',
      '/library/years?y=1991'
    ]);
  });

  // Undated albums are excluded server-side rather than bucketed under a fake
  // year, so an entirely undated library legitimately lands on the empty state.
  test('empty index explains that undated albums are absent from this axis', () => {
    asMock(createAlbumYearsQuery).mockReturnValue(mockQuery({ data: [] }));
    render(YearsPage);

    expect(screen.getByText('No release years found')).toBeInTheDocument();
    expect(screen.getByText(/without one don't appear/i)).toBeInTheDocument();
  });
});

describe('/library/years drill-down', () => {
  test('requests the selected year and renders its albums', () => {
    pageState.pageUrl = new URL('http://localhost/library/years?y=1995');
    asMock(createAlbumYearsQuery).mockReturnValue(mockQuery({ data: [] }));
    asMock(createAlbumsByYearInfiniteQuery).mockReturnValue(
      mockInfiniteQuery({ pages: [page([album('a1', 'Mid Nineties')], 1)] })
    );
    render(YearsPage);

    expect(asMock(createAlbumsByYearInfiniteQuery).mock.calls[0][0]()).toBe(1995);
    expect(screen.getByText('Mid Nineties')).toBeInTheDocument();
    expect(screen.getByText('1 album')).toBeInTheDocument();
  });

  test('a non-numeric year is treated as no selection', () => {
    pageState.pageUrl = new URL('http://localhost/library/years?y=nineteen');
    asMock(createAlbumYearsQuery).mockReturnValue(
      mockQuery({ data: [{ year: 1999, album_count: 1 }] })
    );
    render(YearsPage);

    // Falls back to the index rather than fetching NaN: the albums query
    // gets no year, which leaves it switched off.
    expect(asMock(createAlbumsByYearInfiniteQuery).mock.calls[0][0]()).toBeNull();
    expect(screen.getByRole('heading', { level: 1, name: 'Years' })).toBeInTheDocument();
  });

  test('scrolling to the end loads the next page', async () => {
    pageState.pageUrl = new URL('http://localhost/library/years?y=1995');
    asMock(createAlbumYearsQuery).mockReturnValue(mockQuery({ data: [] }));
    const fetchNextPage = vi.fn();
    asMock(createAlbumsByYearInfiniteQuery).mockReturnValue(
      mockInfiniteQuery({
        pages: [page([album('a1', 'One'), album('a2', 'Two')], 3)],
        hasNextPage: true,
        fetchNextPage
      })
    );
    render(YearsPage);

    // No button: reaching the bottom of the grid loads the next page.
    expect(screen.queryByRole('button', { name: /load more/i })).not.toBeInTheDocument();
    await waitFor(() => {
      io.scrollToEnd();
      expect(fetchNextPage).toHaveBeenCalled();
    });
  });

  test('the last page says the list has ended', () => {
    pageState.pageUrl = new URL('http://localhost/library/years?y=1995');
    asMock(createAlbumYearsQuery).mockReturnValue(mockQuery({ data: [] }));
    asMock(createAlbumsByYearInfiniteQuery).mockReturnValue(
      mockInfiniteQuery({
        pages: [page([album('a1', 'One'), album('a2', 'Two')], 3), page([album('a3', 'Three')], 3, 2)]
      })
    );
    render(YearsPage);

    // Pages are appended, not replaced.
    expect(screen.getByText('One')).toBeInTheDocument();
    expect(screen.getByText('Three')).toBeInTheDocument();
    expect(screen.getByText('End of year')).toBeInTheDocument();
  });

  test('a failed drill-down offers a retry rather than an empty grid', async () => {
    pageState.pageUrl = new URL('http://localhost/library/years?y=1995');
    asMock(createAlbumYearsQuery).mockReturnValue(mockQuery({ data: [] }));
    const refetch = vi.fn();
    asMock(createAlbumsByYearInfiniteQuery).mockReturnValue(mockInfiniteQuery({ isError: true, refetch }));
    render(YearsPage);

    expect(screen.getByText(/Couldn't load albums for 1995/i)).toBeInTheDocument();
    await fireEvent.click(screen.getByRole('button', { name: 'Try again' }));
    expect(refetch).toHaveBeenCalled();
  });

  // A failed later page keeps what is shown and offers a retry at the end,
  // rather than replacing the grid or re-requesting on every scroll.
  test('a failed later page keeps the albums and offers Try again', async () => {
    pageState.pageUrl = new URL('http://localhost/library/years?y=1995');
    asMock(createAlbumYearsQuery).mockReturnValue(mockQuery({ data: [] }));
    const fetchNextPage = vi.fn();
    asMock(createAlbumsByYearInfiniteQuery).mockReturnValue(
      mockInfiniteQuery({
        pages: [page([album('a1', 'One'), album('a2', 'Two')], 3)],
        isError: true,
        hasNextPage: true,
        isFetchNextPageError: true,
        fetchNextPage
      })
    );
    render(YearsPage);

    expect(screen.getByRole('alert')).toHaveTextContent("Couldn't load more.");
    expect(screen.getByText('One')).toBeInTheDocument();
    expect(screen.queryByText(/Couldn't load albums for 1995/i)).not.toBeInTheDocument();

    await fireEvent.click(screen.getByRole('button', { name: 'Try again' }));
    expect(fetchNextPage).toHaveBeenCalled();
  });
});
