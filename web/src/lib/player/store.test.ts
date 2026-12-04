import { beforeEach, describe, expect, test, vi } from 'vitest';
import {
  player,
  playQueue,
  togglePlay,
  skipNext,
  skipPrev,
  seekTo,
  setVolume,
  registerAudioEl,
  reportTimeUpdate,
  reportDuration,
  readStoredVolume,
  toggleShuffle,
  cycleRepeat,
  reportStateFromAudio,
  __setShuffleRng,
  restoreQueue
} from './store.svelte';
import type { TrackRef } from '#lib/api/types.js';
import { writePersistedQueue, clearPersistedQueue } from './persisted';
import { makeTrack } from '#test-utils/fixtures/track.js';

vi.mock('#lib/auth/store.svelte.js', () => ({
  user: {
    get value() {
      return { id: 'test-user' };
    }
  }
}));

function track(id: string, dur = 180): TrackRef {
  return makeTrack({
    id,
    title: `T ${id}`,
    duration_sec: dur,
    stream_url: `/api/tracks/${id}/stream`
  });
}

beforeEach(() => {
  localStorage.clear();
  // Reset state by starting with an empty queue (playQueue([]) leaves queue=[],
  // index=0).
  playQueue([]);
  closeQueueDrawer();
  setVolume(1);
  registerAudioEl(null);
  // Reset shuffle and repeat to defaults
  if (player.shuffle) toggleShuffle();
  while (player.repeat !== 'off') cycleRepeat();
});

describe('player store — basic actions', () => {
  test('playQueue sets queue, index, state="loading", position=0', () => {
    playQueue([track('1'), track('2'), track('3')], 1);
    expect(player.queue.length).toBe(3);
    expect(player.index).toBe(1);
    expect(player.state).toBe('loading');
    expect(player.position).toBe(0);
    expect(player.current?.id).toBe('2');
  });

  test('playQueue clamps startIndex to [0, length-1]', () => {
    playQueue([track('1'), track('2')], 99);
    expect(player.index).toBe(1);
    playQueue([track('1'), track('2')], -5);
    expect(player.index).toBe(0);
  });

  test('togglePlay flips paused<->playing; no-op on idle', () => {
    expect(player.state).toBe('idle');
    togglePlay();
    expect(player.state).toBe('idle'); // still idle with empty queue

    playQueue([track('1')]);
    // After playQueue we're in 'loading'; togglePlay should not advance without
    // an audio event. But togglePlay from 'loading' should set the intent to
    // play anyway — tested via report later. Here, simulate the paused state:
    reportTimeUpdate(0);
    // manually put us in paused state by calling togglePlay twice isn't clean;
    // it is set via the state-report API. Instead, test the simpler case:
    // playQueue then togglePlay = still 'loading' (intent is to play).
    togglePlay(); // from 'loading' — inverts intent; store moves to 'paused' intent
    expect(player.state).toBe('paused');
    togglePlay(); // from 'paused' — moves to 'loading' (re-play intent)
    expect(player.state).toBe('loading');
  });

  test('skipNext mid-queue: index++, position=0', () => {
    playQueue([track('1'), track('2'), track('3')], 0);
    reportTimeUpdate(50);
    skipNext();
    expect(player.index).toBe(1);
    expect(player.position).toBe(0);
  });

  test('skipNext at end with no repeat: index stays, state=paused, position=duration', () => {
    playQueue([track('1'), track('2')], 1);
    reportDuration(180);
    skipNext();
    expect(player.index).toBe(1);
    expect(player.state).toBe('paused');
    expect(player.position).toBe(180);
  });

  // Previous restarts a track already under way, and otherwise steps back;
  // the first track has nowhere to step back to.
  test.each([
    ['early in a later track steps back', 2, 2, 1],
    ['well into a track restarts it', 1, 10, 1],
    ['early in the first track restarts it', 0, 2, 0]
  ])('skipPrev: %s', (_label, index, position, wantIndex) => {
    playQueue([track('1'), track('2'), track('3')], index);
    reportTimeUpdate(position);
    skipPrev();
    expect(player.index).toBe(wantIndex);
    expect(player.position).toBe(0);
  });

  test('setVolume clamps to [0,1] and persists to localStorage', () => {
    setVolume(0.5);
    expect(player.volume).toBe(0.5);
    expect(localStorage.getItem('minstrel.volume')).toBe('0.5');

    setVolume(-1);
    expect(player.volume).toBe(0);

    setVolume(2);
    expect(player.volume).toBe(1);
  });

  test('readStoredVolume returns 1.0 when missing or invalid', () => {
    localStorage.clear();
    expect(readStoredVolume()).toBe(1);
    localStorage.setItem('minstrel.volume', 'not-a-number');
    expect(readStoredVolume()).toBe(1);
    localStorage.setItem('minstrel.volume', '-10');
    expect(readStoredVolume()).toBe(1); // out of range → fallback
    localStorage.setItem('minstrel.volume', '0.7');
    expect(readStoredVolume()).toBe(0.7);
  });

  test('seekTo writes position and, when registered, audioEl.currentTime', () => {
    const el = { currentTime: 0 } as unknown as HTMLAudioElement;
    registerAudioEl(el);
    playQueue([track('1')]);
    seekTo(42);
    expect(player.position).toBe(42);
    expect(el.currentTime).toBe(42);

    // After unregister, seekTo still updates store but doesn't throw.
    registerAudioEl(null);
    seekTo(10);
    expect(player.position).toBe(10);
  });

  test('reportTimeUpdate and reportDuration mutate position and duration', () => {
    playQueue([track('1')]);
    reportTimeUpdate(15);
    reportDuration(240);
    expect(player.position).toBe(15);
    expect(player.duration).toBe(240);
  });
});

describe('player store — shuffle + repeat + audio reports', () => {
  test('cycleRepeat: off → all → one → off', () => {
    playQueue([track('1')]);
    expect(player.repeat).toBe('off');
    cycleRepeat();
    expect(player.repeat).toBe('all');
    cycleRepeat();
    expect(player.repeat).toBe('one');
    cycleRepeat();
    expect(player.repeat).toBe('off');
  });

  // Shuffle reorders only what is still to come. An rng of 0 swaps every
  // slot it reaches with the first slot in its range, so a range that reached
  // back to the current track or before would move it.
  test('toggleShuffle reorders the tracks after the current one, and only those', () => {
    __setShuffleRng(() => 0);
    playQueue([track('1'), track('2'), track('3'), track('4'), track('5')], 1);
    toggleShuffle();
    expect(player.shuffle).toBe(true);
    expect(player.queue.map((t) => t.id)).toEqual(['1', '2', '4', '5', '3']);
    __setShuffleRng(Math.random);
  });

  test('skipNext at end with repeat=all: wraps to 0', () => {
    playQueue([track('1'), track('2')], 1);
    cycleRepeat(); // repeat=all
    skipNext();
    expect(player.index).toBe(0);
    expect(player.state).toBe('loading');
  });

  test('skipNext at end with repeat=one: still ends (explicit skip overrides)', () => {
    playQueue([track('1')], 0);
    cycleRepeat(); // all
    cycleRepeat(); // one
    reportDuration(120);
    skipNext();
    expect(player.state).toBe('paused');
    expect(player.position).toBe(120);
  });

  // A track ending: repeat one plays it again, repeat all moves on and wraps,
  // and with repeat off the last track stops at its end. cycles is how many
  // presses of Repeat from off: one for all, two for one.
  test.each([
    ['repeat one replays the track', 2, 2, 0, 0, 'loading', 0],
    ['repeat all moves on', 1, 3, 0, 1, 'loading', 0],
    ['repeat all wraps at the end', 1, 2, 1, 0, 'loading', 0],
    ['repeat off stops at the end', 0, 2, 1, 1, 'paused', 180]
  ] as const)('a track ending with %s', (_label, cycles, n, start, wantIndex, wantState, wantPos) => {
    playQueue(Array.from({ length: n }, (_, i) => track(String(i + 1))), start);
    reportDuration(180);
    reportTimeUpdate(120);
    for (let i = 0; i < cycles; i++) cycleRepeat();
    reportStateFromAudio('ended');
    expect(player.index).toBe(wantIndex);
    expect(player.state).toBe(wantState);
    expect(player.position).toBe(wantPos);
  });

  test.each([
    ['playing', 'playing'],
    ['paused', 'paused'],
    ['waiting', 'loading']
  ] as const)('the audio reporting %s puts the player in %s', (event, want) => {
    playQueue([track('1'), track('2')]);
    reportStateFromAudio('playing');
    reportStateFromAudio(event);
    expect(player.state).toBe(want);
  });

  test('playing again clears the last error', () => {
    playQueue([track('1')]);
    reportStateFromAudio('error', 'boom');
    expect(player.error).toBe('boom');
    reportStateFromAudio('playing');
    expect(player.error).toBeNull();
  });

  test('reportStateFromAudio("error", msg) sets state=error, error=msg', () => {
    playQueue([track('1')]);
    reportStateFromAudio('error', 'network lost');
    expect(player.state).toBe('error');
    expect(player.error).toBe('network lost');
  });

  test('reportStateFromAudio("error") auto-advances past a bad track', () => {
    playQueue([track('1'), track('2'), track('3')]);
    reportStateFromAudio('error', 'boom');
    expect(player.index).toBe(1);
    expect(player.state).toBe('loading');
    expect(player.error).toBeNull();
  });

  test('reportStateFromAudio("error") dead-ends once the whole queue is unplayable', () => {
    playQueue([track('1'), track('2')]);
    reportStateFromAudio('error', 'boom'); // track 1 fails → skip to track 2
    expect(player.index).toBe(1);
    expect(player.state).toBe('loading');
    reportStateFromAudio('error', 'boom'); // track 2 also fails → exhausted
    expect(player.state).toBe('error');
    expect(player.error).toBe('boom');
  });

  test('reportStateFromAudio("error") self-heals a refreshable queue on total failure', async () => {
    const fresh = [track('a'), track('b')];
    const refetch = vi.fn().mockResolvedValue(fresh);
    playQueue([track('1')], 0, { source: 'for_you', refetch });
    reportStateFromAudio('error', 'boom'); // sole track fails → exhausted → self-heal
    expect(refetch).toHaveBeenCalledOnce();
    expect(player.state).toBe('loading');
    await Promise.resolve();
    await Promise.resolve();
    await Promise.resolve();
    expect(player.queue.map((t) => t.id)).toEqual(['a', 'b']);
    expect(player.index).toBe(0);
  });

  test('self-heal fires at most once per exhaustion, then dead-ends', async () => {
    const refetch = vi.fn().mockResolvedValue([track('x')]);
    playQueue([track('1')], 0, { source: 'for_you', refetch });
    reportStateFromAudio('error', 'boom'); // exhausted → self-heal #1
    await Promise.resolve();
    await Promise.resolve();
    await Promise.resolve();
    reportStateFromAudio('error', 'boom'); // re-pulled track also fails; budget spent → error
    expect(player.state).toBe('error');
    expect(refetch).toHaveBeenCalledOnce();
  });
});

import {
  enqueueTrack,
  enqueueTracks,
  playNext,
  playNextMany,
  playRadio,
  moveQueueItem,
  removeFromQueue,
  playFromQueueIndex,
  toggleQueueDrawer,
  closeQueueDrawer
} from './store.svelte';
import * as client from '#lib/api/client.js';

describe('player store — enqueue + playRadio', () => {
  test('enqueueTrack appends to a non-empty queue, _index unchanged', () => {
    playQueue([track('1'), track('2')], 1);
    enqueueTrack(track('3'));
    expect(player.queue.length).toBe(3);
    expect(player.queue[2].id).toBe('3');
    expect(player.index).toBe(1);
  });

  test('enqueueTrack on idle (empty queue) sets index=0 and _state stays idle', () => {
    playQueue([]);
    expect(player.state).toBe('idle');
    enqueueTrack(track('1'));
    expect(player.queue.length).toBe(1);
    expect(player.index).toBe(0);
    expect(player.state).toBe('idle');
  });

  test('enqueueTracks([]) is a no-op', () => {
    playQueue([track('1')]);
    enqueueTracks([]);
    expect(player.queue.length).toBe(1);
  });

  test('enqueueTracks concatenates non-empty list', () => {
    playQueue([track('1')]);
    enqueueTracks([track('2'), track('3')]);
    expect(player.queue.map((t) => t.id)).toEqual(['1', '2', '3']);
  });

  test('playRadio fetches /api/radio and feeds tracks into playQueue', async () => {
    const apiGet = vi.spyOn(client.api, 'get').mockResolvedValueOnce({
      tracks: [track('seed'), track('next')]
    });
    await playRadio('seed');
    expect(apiGet).toHaveBeenCalledWith('/api/radio?seed_track=seed');
    expect(player.queue.length).toBe(2);
    expect(player.index).toBe(0);
    expect(player.state).toBe('loading');
    apiGet.mockRestore();
  });

  test('playRadio with empty response leaves queue alone', async () => {
    playQueue([track('a')]);
    const apiGet = vi.spyOn(client.api, 'get').mockResolvedValueOnce({ tracks: [] });
    await playRadio('seed');
    expect(player.queue.map((t) => t.id)).toEqual(['a']);
    apiGet.mockRestore();
  });
});

// A missing file can't stream, so no entry point lets one into the queue.
describe('missing files stay out of the queue', () => {
  const gone = (id: string) => ({ ...track(id), unavailable: true });

  test('playQueue drops them and starts on the chosen track', () => {
    playQueue([track('1'), gone('2'), track('3'), track('4')], 2);
    expect(player.queue.map((t) => t.id)).toEqual(['1', '3', '4']);
    expect(player.current?.id).toBe('3');
  });

  test('playQueue on a missing track starts on the next playable one', () => {
    playQueue([track('1'), gone('2'), track('3')], 1);
    expect(player.current?.id).toBe('3');
  });

  test('playQueue with a missing tail starts on the last playable one', () => {
    playQueue([track('1'), gone('2')], 1);
    expect(player.current?.id).toBe('1');
  });

  test('playQueue of only missing files leaves the player idle', () => {
    playQueue([gone('1'), gone('2')], 0);
    expect(player.queue).toEqual([]);
    expect(player.state).toBe('idle');
  });

  test('enqueue and play-next skip them', () => {
    playQueue([track('a')], 0);
    enqueueTrack(gone('b'));
    playNext(gone('c'));
    enqueueTracks([gone('d'), track('e')]);
    playNextMany([track('f'), gone('g')]);
    expect(player.queue.map((t) => t.id)).toEqual(['a', 'f', 'e']);
  });
});

describe('playNext', () => {
  test('splices at _index + 1, leaving _index unchanged', () => {
    playQueue([track('a'), track('b')], 0);
    playNext(track('c'));
    expect(player.queue.map((t) => t.id)).toEqual(['a', 'c', 'b']);
    expect(player.index).toBe(0);
  });

  test('on empty queue, seeds with the track at index 0', () => {
    playQueue([]);
    playNext(track('x'));
    expect(player.queue.map((t) => t.id)).toEqual(['x']);
    expect(player.index).toBe(0);
  });
});

describe('M4c radio auto-refresh at 80%', () => {
  test('refresh fires at 80% queue consumption', async () => {
    const tracks = [track('seed'), track('t1'), track('t2'), track('t3'), track('t4')];
    const apiGet = vi.spyOn(client.api, 'get').mockResolvedValueOnce({ tracks });
    await playRadio('seed');
    apiGet.mockClear();
    apiGet.mockResolvedValueOnce({
      tracks: [track('seed'), track('new1')]
    });
    // Advance to index 3 (4 of 5 = 80%)
    skipNext(); skipNext(); skipNext();
    // Allow $effect to flush
    await new Promise((r) => setTimeout(r, 30));
    expect(apiGet).toHaveBeenCalled();
    const callArg = apiGet.mock.calls[0][0] as string;
    expect(callArg).toContain('seed_track=seed');
    expect(callArg).toContain('exclude=');
    apiGet.mockRestore();
  });

  test('refresh below 80% does not fire', async () => {
    const tracks = [track('seed'), track('t1'), track('t2'), track('t3'), track('t4')];
    const apiGet = vi.spyOn(client.api, 'get').mockResolvedValueOnce({ tracks });
    await playRadio('seed');
    apiGet.mockClear();
    skipNext(); skipNext(); // index = 2 (3 of 5 = 60%)
    await new Promise((r) => setTimeout(r, 30));
    expect(apiGet).not.toHaveBeenCalled();
    apiGet.mockRestore();
  });

  test('refresh appends new tracks excluding seed at index 0', async () => {
    const initial = [track('seed'), track('t1'), track('t2'), track('t3'), track('t4')];
    const apiGet = vi.spyOn(client.api, 'get').mockResolvedValueOnce({ tracks: initial });
    await playRadio('seed');
    apiGet.mockClear();
    // Refresh response: 5 tracks where the first is the seed (will be
    // stripped).
    const refreshTracks = [track('seed'), track('n1'), track('n2'), track('n3'), track('n4')];
    apiGet.mockResolvedValueOnce({ tracks: refreshTracks });
    skipNext(); skipNext(); skipNext(); // index = 3 (80%)
    await new Promise((r) => setTimeout(r, 30));
    // Initial 5 + 4 new (5 in response - 1 seed stripped) = 9
    expect(player.queue.length).toBe(9);
    apiGet.mockRestore();
  });

  test('refresh does NOT double-fire while in-flight', async () => {
    const tracks = [track('seed'), track('t1'), track('t2'), track('t3'), track('t4')];
    const apiGet = vi.spyOn(client.api, 'get').mockResolvedValueOnce({ tracks });
    await playRadio('seed');
    apiGet.mockClear();
    // Hang the refresh call so the in-flight flag stays set.
    let resolveFn!: (v: unknown) => void;
    const hanging = new Promise((r) => { resolveFn = r; });
    apiGet.mockReturnValueOnce(hanging as unknown as Promise<unknown>);
    skipNext(); skipNext(); skipNext(); // 80% — fires refresh
    await new Promise((r) => setTimeout(r, 30));
    // Now advance further while in-flight; should NOT fire a second call.
    skipNext();
    await new Promise((r) => setTimeout(r, 30));
    expect(apiGet).toHaveBeenCalledTimes(1);
    resolveFn({ tracks: [] });
    apiGet.mockRestore();
  });

  test('refresh resets when user enqueues from non-radio source', async () => {
    const tracks = [track('seed'), track('t1'), track('t2'), track('t3'), track('t4')];
    const apiGet = vi.spyOn(client.api, 'get').mockResolvedValueOnce({ tracks });
    await playRadio('seed');
    enqueueTrack(track('manual1'));
    apiGet.mockClear();
    skipNext(); skipNext(); skipNext(); skipNext(); // advance past 80% on the 6-track queue
    await new Promise((r) => setTimeout(r, 30));
    expect(apiGet).not.toHaveBeenCalled();
    apiGet.mockRestore();
  });
});

describe('queue mutations', () => {
  // A move keeps the index on the playing track wherever its row ends up; a
  // move to the same place, or from or to outside the queue, changes nothing.
  test.each([
    ['another row moves past the playing one', ['a', 'b', 'c'], 0, 1, 2, ['a', 'c', 'b'], 0],
    ['the playing row moves', ['a', 'b', 'c'], 1, 1, 0, ['b', 'a', 'c'], 0],
    ['a row moves from before to after the playing one', ['a', 'b', 'c', 'd'], 1, 0, 3, ['b', 'c', 'd', 'a'], 0],
    ['a row moves onto itself', ['a', 'b', 'c'], 1, 1, 1, ['a', 'b', 'c'], 1],
    ['from is out of range', ['a', 'b', 'c'], 0, -1, 1, ['a', 'b', 'c'], 0],
    ['to is out of range', ['a', 'b', 'c'], 0, 0, 5, ['a', 'b', 'c'], 0]
  ])('moveQueueItem: %s', (_label, ids, start, from, to, want, wantIndex) => {
    playQueue(ids.map((id) => track(id)), start);
    moveQueueItem(from, to);
    expect(player.queue.map((x) => x.id)).toEqual(want);
    expect(player.index).toBe(wantIndex);
  });

  // Removing a row keeps the index on the playing track. Removing the playing
  // track itself plays the next, or pauses on the one before at the end; an
  // emptied queue is idle.
  test.each([
    ['a row before the playing one', 2, 0, ['b', 'c'], 1, 'loading'],
    ['a row after the playing one', 0, 2, ['a', 'b'], 0, 'loading'],
    ['the playing row', 1, 1, ['a', 'c'], 1, 'loading'],
    ['the playing row at the end', 2, 2, ['a', 'b'], 1, 'paused']
  ] as const)('removeFromQueue: %s', (_label, start, idx, want, wantIndex, wantState) => {
    playQueue([track('a'), track('b'), track('c')], start);
    removeFromQueue(idx);
    expect(player.queue.map((x) => x.id)).toEqual(want);
    expect(player.index).toBe(wantIndex);
    expect(player.state).toBe(wantState);
  });

  test('removeFromQueue emptying the queue sets state to idle', () => {
    playQueue([track('a')], 0);
    removeFromQueue(0);
    expect(player.queue).toEqual([]);
    expect(player.state).toBe('idle');
  });

  test('playFromQueueIndex sets index, resets position, sets state to loading', () => {
    playQueue([track('a'), track('b'), track('c')], 0);
    playFromQueueIndex(2);
    expect(player.index).toBe(2);
    expect(player.position).toBe(0);
    expect(player.state).toBe('loading');
  });

  test('playFromQueueIndex with out-of-range idx is a no-op', () => {
    playQueue([track('a'), track('b')], 0);
    const stateBefore = player.state;
    playFromQueueIndex(5);
    expect(player.index).toBe(0);
    expect(player.state).toBe(stateBefore);
  });

  test('the queue drawer toggles, and close leaves it closed', () => {
    expect(player.queueDrawerOpen).toBe(false);
    toggleQueueDrawer();
    expect(player.queueDrawerOpen).toBe(true);
    closeQueueDrawer();
    closeQueueDrawer();
    expect(player.queueDrawerOpen).toBe(false);
  });

  test('restoreQueue rehydrates queue, index, position and parks state at paused', () => {
    // Seed localStorage manually so we don't depend on the persistence
    // effect (which is integration-tested at the layout level).
    const userId = 'test-user';
    writePersistedQueue(userId, {
      queue: [track('a'), track('b'), track('c')],
      index: 1,
      position: 42.5
    });
    restoreQueue(userId);
    expect(player.queue.map((x) => x.id)).toEqual(['a', 'b', 'c']);
    expect(player.index).toBe(1);
    expect(player.position).toBe(42.5);
    expect(player.state).toBe('paused');
    clearPersistedQueue(userId);
  });

  test('restoreQueue clamps out-of-range index', () => {
    const userId = 'test-user';
    writePersistedQueue(userId, {
      queue: [track('a'), track('b'), track('c')],
      index: 99,
      position: 0
    });
    restoreQueue(userId);
    expect(player.index).toBe(2);
    clearPersistedQueue(userId);
  });

  test('restoreQueue with empty userId is a no-op', () => {
    playQueue([track('a')], 0);
    restoreQueue('');
    expect(player.queue.map((x) => x.id)).toEqual(['a']);
  });
});

describe('crossfade', () => {
  // The volume ramps in over the first crossfade seconds and out over the
  // last, and not at all when crossfade is off or the track is too short to
  // fade both ways.
  test.each([
    ['crossfade off', 50, 200, 0, 1],
    ['crossfade off, at the start', 0, 200, 0, 1],
    ['too short to fade twice', 0, 6, 4, 1],
    ['too short, midway', 3, 6, 4, 1],
    ['the first moment', 0, 60, 4, 0],
    ['halfway in', 2, 60, 4, 0.5],
    ['faded in', 4, 60, 4, 1],
    ['before the fade out', 56, 60, 4, 1],
    ['halfway out', 58, 60, 4, 0.5],
    ['the end', 60, 60, 4, 0]
  ])('deriveFadeScalar: %s', async (_label, pos, dur, fade, want) => {
    const { deriveFadeScalar } = await import('./store.svelte');
    expect(deriveFadeScalar(pos, dur, fade)).toBe(want);
  });

  test('setCrossfade clamps to [0, 12] and persists', async () => {
    const { setCrossfade, player } = await import('./store.svelte');
    setCrossfade(4);
    expect(player.crossfadeSec).toBe(4);
    expect(localStorage.getItem('minstrel.crossfade')).toBe('4');
    setCrossfade(99);
    expect(player.crossfadeSec).toBe(12);
    setCrossfade(-3);
    expect(player.crossfadeSec).toBe(0);
  });

  test('readStoredCrossfade survives an invalid stored value', async () => {
    const { readStoredCrossfade } = await import('./store.svelte');
    localStorage.setItem('minstrel.crossfade', 'banana');
    expect(readStoredCrossfade()).toBe(0);
    localStorage.setItem('minstrel.crossfade', '500');
    expect(readStoredCrossfade()).toBe(0);
    localStorage.setItem('minstrel.crossfade', '7');
    expect(readStoredCrossfade()).toBe(7);
  });
});
