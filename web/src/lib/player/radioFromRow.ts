import { playRadio } from './store.svelte';
import type { TrackRef } from '#lib/api/types.js';

/**
 * A track row's play handler that starts radio seeded from the tapped
 * track, rather than playing the list it sits in. Search results use it:
 * a list of matches for a few typed words is rarely what someone wants to
 * hear next, and radio plays the tapped song first, then songs like it.
 * Android's search does the same (SearchViewModel.playTrack).
 */
export function radioFromRow(tracks: TrackRef[], index: number): void {
  const track = tracks[index];
  if (track) void playRadio(track.id);
}
