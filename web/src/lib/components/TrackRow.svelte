<script lang="ts">
  // A track in a library list (album, Liked, Search). The look is
  // TrackListRow's; what this adds is the track number and multi-select.
  import type { TrackRef } from '#lib/api/types.js';
  import { playQueue } from '#lib/player/store.svelte.js';
  import { Check } from '@lucide/svelte';
  import TrackListRow from './TrackListRow.svelte';
  import {
    selection, toggleOne, selectRange
  } from '#lib/selection/store.svelte.js';

  type PlayHandler = (tracks: TrackRef[], index: number) => void;

  let {
    tracks,
    index,
    onPlay,
    source,
    showAlbum = true
  }: {
    tracks: TrackRef[];
    index: number;
    onPlay?: PlayHandler;
    /** Where a play started here began, in the playSource vocabulary. */
    source?: string;
    /** Off on the album page, where the album is the page itself. */
    showAlbum?: boolean;
  } = $props();

  const track = $derived(tracks[index]);
  // The file is gone. The row stays, greyed, so an album still reads
  // in order, but there is nothing to play, like or queue.
  const missing = $derived(!!track.unavailable);

  const isSelected = $derived(selection.isSelected(track.id));
  const selectMode = $derived(selection.active);

  const subtitle = $derived(
    showAlbum ? `${track.artist_name} · ${track.album_title}` : track.artist_name
  );

  function activate(e: MouseEvent | KeyboardEvent) {
    // In selection mode any activation toggles; outside it, it plays.
    // Shift+click extends the range from the anchor regardless of mode
    // (entering selection mode if nothing was picked).
    if (e instanceof MouseEvent && e.shiftKey) {
      e.preventDefault();
      selectRange(index, tracks);
      return;
    }
    if (selectMode) {
      toggleOne(track, index);
      return;
    }
    if (onPlay) onPlay(tracks, index);
    else playQueue(tracks, index, { source });
  }

  function onCheckboxClick(e: MouseEvent) {
    e.stopPropagation();
    if (e.shiftKey) selectRange(index, tracks);
    else toggleOne(track, index);
  }
</script>

<TrackListRow
  title={track.title}
  {subtitle}
  durationSec={track.duration_sec}
  track={missing ? null : track}
  ariaLabel={track.title}
  rowTitle={missing
    ? 'This track’s file is missing from the library, so it can’t be played. It returns automatically if the file comes back.'
    : undefined}
  {isSelected}
  disabled={missing}
  onActivate={activate}
>
  {#snippet lead()}
    <!-- Track number by default; the checkbox replaces it on hover, in
         selection mode, or when this row is selected. -->
    <span
      class="tabular-nums text-text-secondary
             {selectMode || isSelected ? 'hidden' : 'group-hover:hidden'}"
    >{track.track_number ?? '—'}</span>
    <button
      type="button"
      role="checkbox"
      aria-checked={isSelected}
      aria-label={isSelected ? `Deselect ${track.title}` : `Select ${track.title}`}
      onclick={onCheckboxClick}
      class="h-5 w-5 items-center justify-center rounded border
             {isSelected
               ? 'border-accent bg-accent text-text-primary'
               : 'border-border bg-surface text-transparent'}
             {selectMode || isSelected ? 'flex' : 'hidden group-hover:flex'}"
    >
      <Check size={14} strokeWidth={2} />
    </button>
  {/snippet}

  {#snippet note()}
    {#if missing}
      <span class="text-error-fg">{' '}· File missing</span>
    {/if}
  {/snippet}
</TrackListRow>
