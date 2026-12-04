import { describe, expect, test, vi, beforeEach, afterEach } from 'vitest';
import { QueryClient } from '@tanstack/svelte-query';

vi.mock('./client', () => ({
  api: {
    get: vi.fn(),
    post: vi.fn().mockResolvedValue(null),
    del: vi.fn().mockResolvedValue(null)
  }
}));

import { likeEntity, unlikeEntity } from './likes';
import { qk } from './queries';
import { api } from './client';

let client: QueryClient;

beforeEach(() => {
  vi.clearAllMocks();
  client = new QueryClient();
  client.setQueryData(qk.likedIds(), {
    track_ids: ['t1'],
    album_ids: [],
    artist_ids: []
  });
});

afterEach(() => client.clear());

describe('likes mutations', () => {
  test.each([
    ['track', 't2', 'tracks', 'track_ids'],
    ['album', 'al1', 'albums', 'album_ids'],
    ['artist', 'ar1', 'artists', 'artist_ids']
  ] as const)('liking a %s posts it and adds it to the cache at once', async (kind, id, path, field) => {
    await likeEntity(client, kind, id);
    const cached = client.getQueryData(qk.likedIds()) as Record<string, string[]> | undefined;
    expect(cached?.[field]).toContain(id);
    expect(api.post).toHaveBeenCalledWith(`/api/likes/${path}/${id}`, undefined);
  });

  test('unlikeEntity removes id from cache', async () => {
    await unlikeEntity(client, 'track', 't1');
    const cached = client.getQueryData(qk.likedIds()) as
      | { track_ids: string[] } | undefined;
    expect(cached?.track_ids).not.toContain('t1');
    expect(api.del).toHaveBeenCalledWith('/api/likes/tracks/t1');
  });

  test('likeEntity rolls back on error', async () => {
    (api.post as ReturnType<typeof vi.fn>).mockRejectedValueOnce(new Error('boom'));
    try {
      await likeEntity(client, 'track', 't2');
    } catch { /* expected */ }
    const cached = client.getQueryData(qk.likedIds()) as
      | { track_ids: string[] } | undefined;
    expect(cached?.track_ids).not.toContain('t2');
  });

  test('a failed like reverts only itself, not a like made while it was out', async () => {
    let fail!: (e: Error) => void;
    (api.post as ReturnType<typeof vi.fn>)
      .mockImplementationOnce(() => new Promise((_, reject) => { fail = reject; }))
      .mockResolvedValueOnce(null);
    const first = likeEntity(client, 'track', 'tA');
    await likeEntity(client, 'track', 'tB');
    fail(new Error('boom'));
    await expect(first).rejects.toThrow('boom');
    const cached = client.getQueryData(qk.likedIds()) as { track_ids: string[] } | undefined;
    expect(cached?.track_ids).toContain('tB');
    expect(cached?.track_ids).not.toContain('tA');
    expect(cached?.track_ids).toContain('t1');
  });

  test('a like marks every copy of the song the server names, and an unlike clears them', async () => {
    (api.post as ReturnType<typeof vi.fn>).mockResolvedValueOnce({ track_ids: ['t2', 't2-best-of'] });
    await likeEntity(client, 'track', 't2');
    let cached = client.getQueryData(qk.likedIds()) as { track_ids: string[] } | undefined;
    expect(cached?.track_ids).toEqual(['t1', 't2', 't2-best-of']);

    (api.del as ReturnType<typeof vi.fn>).mockResolvedValueOnce({ track_ids: ['t2-best-of', 't2'] });
    await unlikeEntity(client, 'track', 't2-best-of');
    cached = client.getQueryData(qk.likedIds()) as { track_ids: string[] } | undefined;
    expect(cached?.track_ids).toEqual(['t1']);
  });

  test('a failed unlike puts back only its own like', async () => {
    (api.del as ReturnType<typeof vi.fn>).mockRejectedValueOnce(new Error('boom'));
    await expect(unlikeEntity(client, 'track', 't1')).rejects.toThrow('boom');
    const cached = client.getQueryData(qk.likedIds()) as { track_ids: string[] } | undefined;
    expect(cached?.track_ids).toEqual(['t1']);
  });
});
