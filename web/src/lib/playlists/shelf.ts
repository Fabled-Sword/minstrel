// What a home shelf of playlist tiles shows: which album covers each tile
// gets, and the one line of facts the shelf's tiles share.
import type { Playlist } from '#lib/api/types.js';
import { plural } from '#lib/utils/plural.js';

// Each tile takes the first of its playlist's cover albums that no tile
// before it on the shelf already shows, so a shelf never repeats a cover
// while a tile still has an unused one. A tile whose albums are all taken
// reuses its own first albums rather than showing nothing. `perTile` is
// how many covers a tile shows (one for a card, three for a genre band).
export function assignShelfCovers(playlists: Playlist[], perTile: number): string[][] {
  const used = new Set<string>();
  return playlists.map((p) => {
    const own = p.cover_album_ids ?? [];
    const fresh = own.filter((id) => !used.has(id)).slice(0, perTile);
    const picked = fresh.length > 0 ? fresh : own.slice(0, perTile);
    for (const id of picked) used.add(id);
    return picked;
  });
}

// When a system mix was last rebuilt, worded for a person ("Refreshed
// today"), not as "3h ago". Pass the mix's updated_at: a mix keeps its row
// across nightly rebuilds, so created_at is the day it first appeared, and
// only a rebuild moves updated_at because a person can't edit a mix.
export function refreshedLabel(iso: string, now: Date = new Date()): string {
  const t = new Date(iso);
  if (Number.isNaN(t.getTime())) return '';
  const mins = Math.floor((now.getTime() - t.getTime()) / 60000);
  if (mins < 5) return 'Refreshed just now';
  const startOfToday = new Date(now);
  startOfToday.setHours(0, 0, 0, 0);
  if (t.getTime() >= startOfToday.getTime()) return 'Refreshed today';
  const days = Math.floor((startOfToday.getTime() - t.getTime()) / 86400000) + 1;
  if (days <= 1) return 'Refreshed yesterday';
  if (days < 7) return `Refreshed ${days} days ago`;
  return `Refreshed ${t.toLocaleDateString(undefined, { month: 'short', day: 'numeric' })}`;
}

// The facts every system mix on a shelf has in common, said once beside the
// shelf's title instead of under each tile: their size when it is about the
// same, and when they were refreshed when that is the same. Empty when the
// mixes share nothing worth saying. User playlists are left out: their sizes
// and ages are their own.
export function shelfMeta(playlists: Playlist[], now: Date = new Date()): string {
  const mixes = playlists.filter((p) => p.kind === 'system');
  if (mixes.length === 0) return '';
  const parts: string[] = [];

  const counts = mixes.map((p) => p.track_count).sort((a, b) => a - b);
  const lo = counts[0];
  const hi = counts[counts.length - 1];
  if (lo === hi) {
    parts.push(`${plural(lo, 'song', 'songs')} each`);
  } else if (hi - lo <= hi * 0.1) {
    // Close enough to read as one size: round the middle to a friendly 5.
    const mid = counts[Math.floor(counts.length / 2)];
    parts.push(`about ${plural(Math.max(5, Math.round(mid / 5) * 5), 'song', 'songs')} each`);
  }

  const labels = new Set(mixes.map((p) => refreshedLabel(p.updated_at, now)));
  if (labels.size === 1) {
    const [label] = labels;
    if (label) parts.push(label.toLowerCase());
  }

  const line = parts.join(' · ');
  return line.charAt(0).toUpperCase() + line.slice(1);
}

// Orders a shelf by the rank the server gave each mix (1 first; genre mixes
// lead with the genres the user listens to most). Unranked playlists follow
// in name order, as do ranked ones should two share a rank.
export function byShelfRank(a: Playlist, b: Playlist): number {
  const ra = a.shelf_rank || Number.MAX_SAFE_INTEGER;
  const rb = b.shelf_rank || Number.MAX_SAFE_INTEGER;
  return ra - rb || a.name.localeCompare(b.name);
}

// "Songs like Low Tide Choir" → "Low Tide Choir": a Songs like tile labels
// the artist under its circle, so the prefix would only repeat the shelf.
export function songsLikeArtist(p: Playlist): string {
  return p.name.replace(/^Songs like\s+/i, '');
}

// The colour a wide card or genre band is washed in, from its lead cover's
// main colour. A light or loud cover would wash the card too light for the
// light text on it, so the tone keeps the cover's hue but caps its lightness
// and saturation. The card's gradient then darkens it further, and its text
// clears 4.5:1 on any cover.
export function washTone({ r, g, b }: { r: number; g: number; b: number }): { r: number; g: number; b: number } {
  const [h, s, l] = toHsl(r / 255, g / 255, b / 255);
  return fromHsl(h, Math.min(s, 0.6), Math.min(l, 0.3));
}

function toHsl(r: number, g: number, b: number): [number, number, number] {
  const max = Math.max(r, g, b);
  const min = Math.min(r, g, b);
  const l = (max + min) / 2;
  if (max === min) return [0, 0, l];
  const d = max - min;
  const s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
  let h: number;
  if (max === r) h = (g - b) / d + (g < b ? 6 : 0);
  else if (max === g) h = (b - r) / d + 2;
  else h = (r - g) / d + 4;
  return [h / 6, s, l];
}

function fromHsl(h: number, s: number, l: number): { r: number; g: number; b: number } {
  const q = l < 0.5 ? l * (1 + s) : l + s - l * s;
  const p = 2 * l - q;
  const channel = (t: number) => {
    if (t < 0) t += 1;
    if (t > 1) t -= 1;
    if (t < 1 / 6) return p + (q - p) * 6 * t;
    if (t < 1 / 2) return q;
    if (t < 2 / 3) return p + (q - p) * (2 / 3 - t) * 6;
    return p;
  };
  return {
    r: Math.round(channel(h + 1 / 3) * 255),
    g: Math.round(channel(h) * 255),
    b: Math.round(channel(h - 1 / 3) * 255)
  };
}

// How wide each tile on a shelf is, so the shelf's tiles fill its width: as
// many columns as fit at `min` pixels, each grown to share the width. A shelf
// with fewer items than that splits the width between the items it has, but
// no tile grows past MAX_TILE_GROWTH times `min`: a lone album on a wide
// window would otherwise become a cover the size of the page.
export const MAX_TILE_GROWTH = 2;

export function shelfTileWidth(width: number, count: number, min: number, gap: number): number {
  if (width <= 0) return min;
  let cols = Math.max(1, Math.floor((width + gap) / (min + gap)));
  if (count > 0 && count < cols) cols = count;
  const shared = Math.floor((width - (cols - 1) * gap) / cols);
  return Math.max(min, Math.min(shared, min * MAX_TILE_GROWTH));
}
