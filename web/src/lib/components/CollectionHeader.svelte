<script lang="ts">
  // The header of every page that is one collection of tracks, album and
  // playlist: cover, title, a line or two of facts, then
  // Play and Shuffle (PlayActions).
  import type { Snippet } from 'svelte';
  import PlayActions from './PlayActions.svelte';
  import Cover from './Cover.svelte';

  let {
    title,
    coverUrl,
    coverAlt = '',
    playDisabled = false,
    onPlay,
    onShuffle,
    titleExtra,
    tools,
    children,
    actions
  }: {
    title: string;
    coverUrl: string | null | undefined;
    coverAlt?: string;
    playDisabled?: boolean;
    onPlay: () => void;
    onShuffle: () => void;
    /** Beside the title, e.g. the album's like button. */
    titleExtra?: Snippet;
    /** Top right: refresh, link, edit, delete. */
    tools?: Snippet;
    /** The facts under the title. */
    children?: Snippet;
    /** After Play and Shuffle, e.g. an admin's Refetch cover. */
    actions?: Snippet;
  } = $props();
</script>

<header class="mb-6 flex items-start gap-4">
  <div class="h-32 w-32 shrink-0 overflow-hidden rounded-md md:h-40 md:w-40">
    <Cover src={coverUrl ?? undefined} alt={coverAlt} />
  </div>

  <div class="min-w-0 flex-1 space-y-2">
    <div class="flex items-start gap-3">
      <h1 class="min-w-0 truncate font-display text-2xl font-medium text-text-primary">{title}</h1>
      {#if titleExtra}{@render titleExtra()}{/if}
      {#if tools}
        <div class="ml-auto flex shrink-0 items-center gap-1">{@render tools()}</div>
      {/if}
    </div>

    {#if children}{@render children()}{/if}

    <div class="pt-1">
      <PlayActions name={title} disabled={playDisabled} {onPlay} {onShuffle}>
        {#if actions}{@render actions()}{/if}
      </PlayActions>
    </div>
  </div>
</header>
