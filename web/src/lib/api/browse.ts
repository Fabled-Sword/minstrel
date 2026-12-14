import { createInfiniteQuery, createQuery } from '@tanstack/svelte-query';
import { api } from './client';
import { qk } from './queries';
import { pageGetNextPageParam } from './paging';
import type { AlbumRef, Page } from './types';

export const BROWSE_PAGE_SIZE = 50;

// Genres are the raw ID3 strings, split on [;,] server-side but otherwise
// untouched — no case folding, no synonym mapping. So "Rock" and "rock" can
// both appear, as can "Rock/Pop" beside "Rock" and "Pop". Deliberate: the
// raw spread has to be visible before anyone can judge whether it needs
// normalising.
export type GenreCount = { genre: string; track_count: number };

export type YearCount = { year: number; album_count: number };

export async function listGenres(): Promise<GenreCount[]> {
  return api.get<GenreCount[]>('/api/library/genres');
}

export async function listAlbumYears(): Promise<YearCount[]> {
  return api.get<YearCount[]>('/api/library/years');
}

// The indexes are cached, so bouncing between browse and a drill-down doesn't
// refetch them.
export function createGenresQuery() {
  return createQuery(() => ({
    queryKey: qk.genres(),
    queryFn: listGenres,
    // Genres only change when the library is rescanned.
    staleTime: 5 * 60_000
  }));
}

export function createAlbumYearsQuery() {
  return createQuery(() => ({
    queryKey: qk.albumYears(),
    queryFn: listAlbumYears,
    staleTime: 5 * 60_000
  }));
}

// Genre travels as a QUERY parameter, never a path segment. Raw ID3 genres
// contain slashes ("Rock/Pop" is a real tag), which a path segment cannot
// carry — the server would see two segments, and a hard reload of such a URL
// would not survive the SPA fallback either.
export async function listAlbumsByGenre(
  genre: string,
  limit: number,
  offset: number
): Promise<Page<AlbumRef>> {
  const params = new URLSearchParams({
    genre,
    limit: String(limit),
    offset: String(offset)
  });
  return api.get<Page<AlbumRef>>(`/api/library/albums?${params}`);
}

// Single-year drill-down. The server takes an inclusive range, so one year is
// expressed as its own degenerate range rather than needing a separate shape.
export async function listAlbumsByYear(
  year: number,
  limit: number,
  offset: number
): Promise<Page<AlbumRef>> {
  const params = new URLSearchParams({
    year_from: String(year),
    year_to: String(year),
    limit: String(limit),
    offset: String(offset)
  });
  return api.get<Page<AlbumRef>>(`/api/library/albums?${params}`);
}

// The drill-down lists, a page at a time. The selection comes from the URL and
// changes without remounting the page, so a page creates its query from the
// selection: `$derived(genre ? createAlbumsByGenreInfiniteQuery(genre) : null)`.
// Each selection has its own cache key, so a late page for the previous one
// never lands in the current list.
// Loads nothing until a genre is chosen (an empty name).
export function createAlbumsByGenreInfiniteQuery(genre: () => string) {
  return createInfiniteQuery(() => ({
    queryKey: qk.albumsByGenre(genre()),
    queryFn: ({ pageParam = 0 }) => listAlbumsByGenre(genre(), BROWSE_PAGE_SIZE, pageParam),
    enabled: genre() !== '',
    initialPageParam: 0,
    getNextPageParam: pageGetNextPageParam<AlbumRef>()
  }));
}

// Loads nothing until a year is chosen (null).
export function createAlbumsByYearInfiniteQuery(year: () => number | null) {
  return createInfiniteQuery(() => ({
    queryKey: qk.albumsByYear(year() ?? 0),
    queryFn: ({ pageParam = 0 }) => listAlbumsByYear(year() ?? 0, BROWSE_PAGE_SIZE, pageParam),
    enabled: year() !== null,
    initialPageParam: 0,
    getNextPageParam: pageGetNextPageParam<AlbumRef>()
  }));
}
