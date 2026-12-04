<script lang="ts">
  // The bottom of every paged list: the next page loads on its own as the
  // reader nears the end, with no "Load more" button. What a button gives
  // for free is kept here:
  //
  // - In flight: a "Loading more…" line, announced through aria-live, so the
  //   list doesn't look finished while it isn't.
  // - Finished: an optional quiet end line (`endLabel`).
  // - Failed: the error and a Try again button. The sentinel is removed while
  //   a page has failed, so a dead endpoint isn't re-requested on every scroll.
  import InfiniteScrollSentinel from './InfiniteScrollSentinel.svelte';

  let {
    hasMore,
    loading,
    failed = false,
    onMore,
    endLabel
  }: {
    /** Whether another page exists. */
    hasMore: boolean;
    /** A next page is in flight. */
    loading: boolean;
    /** The last next-page fetch failed. */
    failed?: boolean;
    /** Fetch the next page (TanStack's fetchNextPage, or a page's own loader). */
    onMore: () => void;
    /** Shown once the list is complete, e.g. "End of history". */
    endLabel?: string;
  } = $props();
</script>

{#if failed}
  <div role="alert" class="flex items-center justify-center gap-2 py-2 text-sm text-error-fg">
    Couldn't load more.
    <button
      type="button"
      class="rounded border border-border px-2 py-0.5 text-text-primary hover:bg-surface-hover
             focus-visible:outline-solid focus-visible:outline-2 focus-visible:outline-accent"
      onclick={onMore}>Try again</button
    >
  </div>
{:else if hasMore}
  <InfiniteScrollSentinel enabled={!loading} onIntersect={onMore} />
{/if}

<p class="py-2 text-center text-sm text-text-secondary empty:hidden" aria-live="polite">
  {#if !failed && hasMore && loading}Loading more…{:else if !hasMore && endLabel}{endLabel}{/if}
</p>
