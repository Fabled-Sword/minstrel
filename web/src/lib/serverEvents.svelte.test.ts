import { afterEach, expect, test, vi } from 'vitest';
import { flushSync } from 'svelte';

vi.mock('#lib/auth/store.svelte.js', () => ({ user: { value: { id: 'u1' } } }));
vi.mock('#lib/query/client.js', () => ({ queryClient: { invalidateQueries: vi.fn() } }));

import { useServerEvents } from './serverEvents.svelte.js';
import { queryClient } from '#lib/query/client.js';
import { qk } from '#lib/api/queries.js';

// Stands in for the browser's EventSource: events are dispatched by hand.
class FakeEventSource extends EventTarget {
  static last: FakeEventSource;
  constructor(public url: string) {
    super();
    FakeEventSource.last = this;
  }
  close(): void {}
}

function frame(kind: string, data: Record<string, unknown>): MessageEvent {
  return new MessageEvent(kind, { data: JSON.stringify({ kind, data }) });
}

afterEach(() => {
  vi.unstubAllGlobals();
  vi.clearAllMocks();
});

// A like or a playlist change made elsewhere (another tab, the Android app,
// a Subsonic app) refreshes what an open tab shows.
test('like and playlist events refresh the views that show them', () => {
  vi.stubGlobal('EventSource', FakeEventSource);
  const stop = $effect.root(() => useServerEvents());
  flushSync();

  FakeEventSource.last.dispatchEvent(frame('track.liked', { entity_type: 'track', entity_id: 't1' }));
  expect(queryClient.invalidateQueries).toHaveBeenCalledWith({ queryKey: qk.likedIds() });
  expect(queryClient.invalidateQueries).toHaveBeenCalledWith({ queryKey: qk.likedTracks() });

  vi.mocked(queryClient.invalidateQueries).mockClear();
  FakeEventSource.last.dispatchEvent(frame('playlist.tracks_changed', { playlist_id: 'p1' }));
  expect(queryClient.invalidateQueries).toHaveBeenCalledWith({ queryKey: ['playlists'] });
  expect(queryClient.invalidateQueries).toHaveBeenCalledWith({ queryKey: qk.playlist('p1') });

  stop();
});
