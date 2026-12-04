import { beforeEach, describe, expect, test, vi } from 'vitest';
import type { TrackRef } from '#lib/api/types.js';
import { makeTrack } from '#test-utils/fixtures/track.js';

vi.mock('#lib/auth/store.svelte.js', () => ({
  user: {
    get value() {
      return { id: 'test-user' };
    }
  }
}));

const getReplayGain = vi.fn();
vi.mock('#lib/api/normalization.js', async (orig) => ({
  ...(await orig<typeof import('#lib/api/normalization.js')>()),
  getReplayGain: (ids: string[]) => getReplayGain(ids)
}));

const { playQueue } = await import('./store.svelte');
const { applyGain, ensureGains, gainDbAt, hasGraph } = await import('./gainStage.svelte');

const track = (id: string, n: number): TrackRef =>
  makeTrack({ id, album_id: 'alb', track_number: n, disc_number: 1 });

beforeEach(() => {
  getReplayGain.mockReset();
});

describe('gain stage', () => {
  test('fetches each queued gain once; an unmeasured track stays at 0 dB', async () => {
    getReplayGain.mockResolvedValue({
      items: { a: { track_gain: -6, track_peak: 1, album_gain: -4, album_peak: 1 } }
    });
    playQueue([track('a', 1), track('b', 2)]);
    await ensureGains();
    await ensureGains();
    expect(getReplayGain).toHaveBeenCalledTimes(1);
    expect(getReplayGain).toHaveBeenCalledWith(['a', 'b']);
    // In album order, so auto mode takes the album gain.
    expect(gainDbAt(0)).toBe(-4);
    expect(gainDbAt(1)).toBe(0);
  });

  test('a failed fetch is asked again on the next call', async () => {
    getReplayGain.mockRejectedValueOnce(new Error('offline'));
    playQueue([track('c', 1)]);
    await ensureGains();
    expect(gainDbAt(0)).toBe(0);
    getReplayGain.mockResolvedValueOnce({ items: { c: { track_gain: -3, track_peak: 1 } } });
    await ensureGains();
    expect(gainDbAt(0)).toBe(-3);
  });

  test('without the graph a cut scales the element and a boost plays at unity', () => {
    expect(hasGraph()).toBe(false);
    const el = { volume: 1 } as HTMLAudioElement;
    applyGain(el, 0.8, -6);
    expect(el.volume).toBeCloseTo(0.8 * 0.501, 3);
    applyGain(el, 0.8, 6);
    expect(el.volume).toBe(0.8);
  });
});
