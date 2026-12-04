<script lang="ts">
  import type { HistoryEvent } from '#lib/api/history.js';
  import { playQueue } from '#lib/player/store.svelte.js';
  import { playSource } from '#lib/player/playSource.js';
  import { coverUrl } from '#lib/media/covers.js';
  import TrackListRow from './TrackListRow.svelte';
  import Cover from './Cover.svelte';

  let { event } = $props<{ event: HistoryEvent }>();

  function handleClick() {
    playQueue([event.track], 0, { source: playSource.history });
  }

  // Format played_at as a human-readable timestamp.
  // Bands: <1h "23m ago" / <24h "3h ago" / <7d "Tue 14:32" /
  // older same-year "May 1" / older diff-year "May 1, 2025".
  function relativeTime(playedAtIso: string): string {
    const playedAt = new Date(playedAtIso);
    const now = new Date();
    const ms = now.getTime() - playedAt.getTime();
    const minutes = Math.floor(ms / 60000);
    if (minutes < 60) return `${Math.max(1, minutes)}m ago`;
    const hours = Math.floor(minutes / 60);
    if (hours < 24) return `${hours}h ago`;
    const days = Math.floor(hours / 24);
    if (days < 7) {
      const dayOfWeek = playedAt.toLocaleDateString(undefined, { weekday: 'short' });
      const time = playedAt.toLocaleTimeString(undefined, {
        hour: '2-digit', minute: '2-digit', hour12: false
      });
      return `${dayOfWeek} ${time}`;
    }
    if (playedAt.getFullYear() === now.getFullYear()) {
      return playedAt.toLocaleDateString(undefined, { month: 'short', day: 'numeric' });
    }
    return playedAt.toLocaleDateString(undefined, {
      month: 'short', day: 'numeric', year: 'numeric'
    });
  }

  const timestamp = $derived(relativeTime(event.played_at));
  const tooltip = $derived(new Date(event.played_at).toISOString());
</script>

<TrackListRow
  title={event.track.title}
  subtitle={`${event.track.artist_name} · ${event.track.album_title}`}
  durationSec={event.track.duration_sec}
  track={event.track}
  ariaLabel={`Play ${event.track.title}`}
  onActivate={handleClick}
>
  {#snippet lead()}
    <span class="block h-8 w-8 overflow-hidden rounded">
      <Cover src={coverUrl(event.track.album_id)} />
    </span>
  {/snippet}

  {#snippet trailing()}
    <span title={tooltip} class="w-16 shrink-0 text-right text-xs text-text-secondary">
      {timestamp}
    </span>
  {/snippet}
</TrackListRow>
