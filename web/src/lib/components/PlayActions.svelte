<script lang="ts">
  // Play and Shuffle, the same on every page that has them: album,
  // playlist and artist. Play is filled and Shuffle outlined. The fill is
  // the accent, a deliberate exception to the house rule against accent on
  // action buttons.
  import type { Snippet } from 'svelte';
  import { Play, Shuffle } from '@lucide/svelte';

  let {
    name,
    disabled = false,
    onPlay,
    onShuffle,
    children
  }: {
    /** What is played, for the buttons' accessible names. */
    name: string;
    disabled?: boolean;
    onPlay: () => void;
    onShuffle: () => void;
    /** Further actions after Shuffle. */
    children?: Snippet;
  } = $props();
</script>

<div class="flex flex-wrap items-center gap-2">
  <button
    type="button"
    aria-label={`Play ${name}`}
    onclick={onPlay}
    {disabled}
    class="flex items-center gap-2 rounded-md bg-accent px-4 py-2 text-sm font-medium
           text-text-primary hover:opacity-90 focus-visible:ring-2 focus-visible:ring-accent
           disabled:opacity-50"
  >
    <Play size={16} strokeWidth={1.5} fill="currentColor" />
    Play
  </button>
  <button
    type="button"
    aria-label={`Shuffle ${name}`}
    onclick={onShuffle}
    {disabled}
    class="flex items-center gap-2 rounded-md border border-border bg-surface px-4 py-2
           text-sm font-medium text-text-primary hover:border-accent
           focus-visible:ring-2 focus-visible:ring-accent disabled:opacity-50"
  >
    <Shuffle size={16} strokeWidth={1.5} />
    Shuffle
  </button>
  {#if children}{@render children()}{/if}
</div>
