// The web player's gain stage. A cut is applied through the
// element's own volume. A boost needs Web Audio, because element.volume
// stops at 1: the element is routed through a GainNode and a
// DynamicsCompressor, which acts as a limiter when the user picked one.
//
// Routing is permanent once made (createMediaElementSource cannot be
// undone), and a context that is not running plays nothing. So the graph is
// built only when a track actually wants a boost, and only once a context
// has been confirmed running. Until then a boost plays at unity: the track
// as it sounds unleveled.

import { SvelteMap } from 'svelte/reactivity';
import { getReplayGain, type ReplayGain } from '#lib/api/normalization.js';
import { normalization } from '#lib/stores/normalization.svelte.js';
import { player } from './store.svelte';
import { dbToLinear, gainDb, playingAsAlbum } from './gain';

// Gains fetched so far; null means the server has none for that track yet.
// Kept for the page's life: a track measured later is picked up on reload.
const gains = new SvelteMap<string, ReplayGain | null>();
const inflight = new Set<string>();
// How far ahead of the current track gains are fetched, so a skip or the
// next track has its gain before it starts playing.
const LOOKAHEAD = 50;
const BATCH = 200; // the endpoint's limit

const stage = $state({ graph: false });
let ctx: AudioContext | null = null;
let gainNode: GainNode | null = null;
let limiter: DynamicsCompressorNode | null = null;
let building = false;

/** Fetches gains for the tracks from the current one through the lookahead. */
export async function ensureGains(): Promise<void> {
  const ids = player.queue
    .slice(Math.max(0, player.index), player.index + LOOKAHEAD)
    .map((t) => t.id)
    .filter((id) => !gains.has(id) && !inflight.has(id));
  for (let i = 0; i < ids.length; i += BATCH) {
    const batch = ids.slice(i, i + BATCH);
    batch.forEach((id) => inflight.add(id));
    try {
      const res = await getReplayGain(batch);
      for (const id of batch) gains.set(id, res.items[id] ?? null);
    } catch {
      // Left unset, so the next queue change asks again. Meanwhile the
      // track plays as mastered.
    } finally {
      batch.forEach((id) => inflight.delete(id));
    }
  }
}

/** The gain for the queue item at `index`, in dB; 0 until its gain is known. */
export function gainDbAt(index: number): number {
  const t = player.queue[index];
  if (!t) return 0;
  return gainDb(normalization.value, gains.get(t.id) ?? undefined, playingAsAlbum(player.queue, index));
}

/**
 * Sets the element's volume to the user's volume times `fade`, leveled by
 * `db`. Called from the layout's volume effect on every position update.
 */
export function applyGain(el: HTMLAudioElement, base: number, db: number): void {
  const linear = dbToLinear(db);
  if (!stage.graph || !ctx || !gainNode) {
    el.volume = Math.min(1, base * Math.min(linear, 1));
    return;
  }
  el.volume = base;
  if (Math.abs(gainNode.gain.value - linear) > 1e-4) {
    // A short ramp: a step in gain mid-signal is an audible click.
    gainNode.gain.setTargetAtTime(linear, ctx.currentTime, 0.02);
  }
  configureLimiter();
}

export function hasGraph(): boolean {
  return stage.graph;
}

// The limiter holds true peaks under -1 dBFS. In headroom mode the gain
// already keeps them there, so the compressor is set to pass audio through
// unchanged (ratio 1) rather than removed: the graph stays fixed.
function configureLimiter(): void {
  if (!limiter || !ctx) return;
  const on = normalization.value.boost === 'limiter';
  const ratio = on ? 20 : 1;
  if (limiter.ratio.value !== ratio) {
    limiter.threshold.setValueAtTime(-1, ctx.currentTime);
    limiter.knee.setValueAtTime(0, ctx.currentTime);
    limiter.ratio.setValueAtTime(ratio, ctx.currentTime);
    limiter.attack.setValueAtTime(0.003, ctx.currentTime);
    limiter.release.setValueAtTime(0.25, ctx.currentTime);
  }
}

/**
 * Routes `el` through the gain graph, if that has not happened yet and a
 * running AudioContext can be had. Browsers start a context suspended until
 * the page has had a user gesture; the element is rerouted only after the
 * context is confirmed running, so a refused context costs nothing and the
 * next gesture tries again.
 */
export async function ensureGraph(el: HTMLAudioElement): Promise<void> {
  if (stage.graph || building || isIOS()) return;
  const AC: typeof AudioContext | undefined =
    window.AudioContext ??
    (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
  if (!AC) return;
  building = true;
  const c = new AC();
  try {
    if (c.state !== 'running') await c.resume().catch(() => {});
    if (c.state !== 'running') {
      await c.close().catch(() => {});
      return;
    }
    const source = c.createMediaElementSource(el);
    const g = c.createGain();
    const lim = c.createDynamicsCompressor();
    source.connect(g).connect(lim).connect(c.destination);
    ctx = c;
    gainNode = g;
    limiter = lim;
    // Start at what the element was playing at, so the switch is silent.
    g.gain.value = 1;
    configureLimiter();
    stage.graph = true;
  } catch {
    await c.close().catch(() => {});
  } finally {
    building = false;
  }
}

// iOS suspends Web Audio when the screen locks, and a routed element goes
// silent with it, so iOS never gets the graph. It ignores element.volume
// too, so leveling there waits for the server's leveled stream.
function isIOS(): boolean {
  const n = navigator;
  return /iPad|iPhone|iPod/.test(n.userAgent) || (n.platform === 'MacIntel' && n.maxTouchPoints > 1);
}

/**
 * Wakes the context if the browser suspended it (a backgrounded tab, an
 * interruption). Routed audio plays only while the context runs.
 */
export function resumeGraph(): void {
  if (ctx && ctx.state !== 'running') void ctx.resume().catch(() => {});
}
