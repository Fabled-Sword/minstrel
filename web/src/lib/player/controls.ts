import { Volume1, Volume2, VolumeX } from '@lucide/svelte';
import type { RepeatMode } from './store.svelte';

// The transport controls' rules, shared by every player surface (the play
// bar and Now Playing) so a button is enabled exactly when the store's
// action would do something.

/** Back within this many seconds of a track's start goes to the one
    before; later, it restarts the track (store.skipPrev). */
export const RESTART_THRESHOLD_SEC = 3;

/** Whether Previous does anything: there is a track before this one, or
    this one is far enough in to restart. */
export function canSkipPrev(p: { index: number; position: number }): boolean {
  return !(p.index === 0 && p.position < RESTART_THRESHOLD_SEC);
}

/** Whether Next does anything: there is a track after this one, or the
    queue wraps round (repeat all). Repeat one doesn't count: an explicit
    Next at the end stops there, as with repeat off (store.skipNext). */
export function canSkipNext(p: { index: number; queue: readonly unknown[]; repeat: RepeatMode }): boolean {
  return p.index + 1 < p.queue.length || p.repeat === 'all';
}

export function repeatLabel(mode: RepeatMode): string {
  return mode === 'off' ? 'Repeat off' : mode === 'all' ? 'Repeat all' : 'Repeat one';
}

export function volumeIcon(volume: number): typeof Volume2 {
  return volume === 0 ? VolumeX : volume < 0.5 ? Volume1 : Volume2;
}

/** The number a range input moved to. */
export function inputNumber(e: Event): number {
  return Number((e.currentTarget as HTMLInputElement).value);
}
