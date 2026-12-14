<script lang="ts" generics="T">
  import { ChevronLeft, ChevronRight } from '@lucide/svelte';
  import type { Snippet } from 'svelte';
  import { shelfTileWidth } from '#lib/playlists/shelf.js';

  let {
    rows,
    item,
    title,
    meta,
    fit,
    ariaLabel
  }: {
    /** One or more visual rows of items rendered inside a single shared
        horizontal scroller. Pass [items] for a single-row section. */
    rows: T[][];
    /** Render snippet for a single item. The second arg is the global
        index across the flattened sequence (rows[0] then rows[1] etc.) —
        useful when the snippet needs section-wide indexing, e.g. a
        compact track card whose play action takes its position in the
        whole section's track list. */
    item?: Snippet<[T, number]>;
    /** Section heading shown to the left of the arrows. Omit for an
        unlabeled scroller. */
    title?: string;
    /** One line of facts every item in the section shares (e.g. "25 songs
        each · refreshed today"), shown beside the title so the items need
        not repeat it. */
    meta?: string;
    /** Size items to the row instead of a fixed width: the items always fill
        the row's width, a whole number of them at a time, each at least `min`
        px wide; a row of fewer items than fit splits the width between them.
        The width is set as --tile-w on the track; an item wrapper uses it as
        its width. */
    fit?: { min: number };
    /** Accessible label for the section as a whole. */
    ariaLabel?: string;
  } = $props();

  let scroller: HTMLElement | undefined = $state();
  let scrollLeft = $state(0);
  let scrollWidth = $state(0);
  let clientWidth = $state(0);

  const atStart = $derived(scrollLeft <= 1);
  const atEnd   = $derived(scrollLeft + clientWidth >= scrollWidth - 1);

  // Per-row offsets so the snippet's second arg can be the global index.
  // [0, len(rows[0]), len(rows[0])+len(rows[1]), ...]
  const rowOffsets = $derived.by(() => {
    const out: number[] = [0];
    for (let i = 0; i < rows.length - 1; i++) {
      out.push(out[i] + rows[i].length);
    }
    return out;
  });

  function refreshMetrics() {
    if (!scroller) return;
    scrollLeft  = scroller.scrollLeft;
    scrollWidth = scroller.scrollWidth;
    clientWidth = scroller.clientWidth;
  }

  function page(direction: -1 | 1) {
    if (!scroller) return;
    // A fitted row pages by its whole visible tiles; any other by most of a
    // screen, leaving a sliver of the last page for context.
    const delta = fit && tileWidth > 0
      ? direction * Math.max(1, Math.floor((clientWidth - BLEED + GAP) / (tileWidth + GAP))) * (tileWidth + GAP)
      : direction * scroller.clientWidth * 0.85;
    scroller.scrollBy({ left: delta, behavior: 'smooth' });
    setTimeout(refreshMetrics, 350);
  }

  $effect(() => { refreshMetrics(); });

  // The gap between items (gap-4), and the 1rem the scroller bleeds past the
  // page's right padding: whole tiles fill the width up to the page edge,
  // not into the bleed.
  const GAP = 16;
  const BLEED = 16;
  const itemCount = $derived(Math.max(0, ...rows.map((r) => r.length)));
  const tileWidth = $derived(
    fit ? shelfTileWidth(clientWidth - BLEED, itemCount, fit.min, GAP) : 0
  );

  // clientWidth follows the window, not just scrolling, so tiles resize live.
  $effect(() => {
    if (!scroller || typeof ResizeObserver === 'undefined') return;
    const ro = new ResizeObserver(refreshMetrics);
    ro.observe(scroller);
    return () => ro.disconnect();
  });
</script>

<div class="section" aria-label={ariaLabel}>
  <header class="section-header">
    {#if title}
      <!-- Section header: Fraunces (font-display) at 24px. -->
      <div class="flex min-w-0 flex-wrap items-baseline gap-x-3">
        <h2 class="font-display text-2xl font-medium text-text-primary">{title}</h2>
        {#if meta}
          <span class="text-sm text-text-muted">{meta}</span>
        {/if}
      </div>
    {:else}
      <span></span>
    {/if}
    <div class="arrows">
      <button
        type="button"
        class="arrow"
        aria-label="Scroll left"
        onclick={() => page(-1)}
        disabled={atStart}
      >
        <ChevronLeft size={16} strokeWidth={1} />
      </button>
      <button
        type="button"
        class="arrow"
        aria-label="Scroll right"
        onclick={() => page(1)}
        disabled={atEnd}
      >
        <ChevronRight size={16} strokeWidth={1} />
      </button>
    </div>
  </header>

  <div
    bind:this={scroller}
    onscroll={refreshMetrics}
    data-testid="scroll-container"
    class="scroller overflow-x-auto"
  >
    <div class="track inline-flex flex-col gap-4" style:--tile-w={fit ? `${tileWidth}px` : undefined}>
      {#each rows as row, rowIdx (rowIdx)}
        <div class="rack flex gap-4">
          {#each row as it, colIdx (colIdx)}
            {@render item?.(it, rowOffsets[rowIdx] + colIdx)}
          {/each}
        </div>
      {/each}
    </div>
  </div>
</div>

<style>
  /* Bleed the section past the parent's right padding (16px from Shell's p-4)
     so the scroller's items extend to the viewport's right edge. */
  .section {
    margin-right: -1rem;
  }
  .section-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    /* Re-add the right gutter so the header stays aligned with page
       content; the scroller below remains full-bleed. */
    padding-right: 1rem;
    margin-bottom: 0.5rem;
  }
  .arrows {
    display: flex;
    gap: 0.5rem;
  }
  .scroller {
    scroll-snap-type: x mandatory;
    scrollbar-width: none;
  }
  .scroller::-webkit-scrollbar {
    display: none;
  }
  /* Cards are two levels deep (.scroller > .track > .rack > card-wrapper),
     so target them via the rack. flex-shrink: 0 keeps each card at its
     intended width even though the rack tries to fit the scroller width. */
  .rack > :global(*) {
    flex-shrink: 0;
    scroll-snap-align: start;
  }
  .arrow {
    width: 32px;
    height: 32px;
    border-radius: 9999px;
    background: var(--fs-iron);
    color: var(--fs-vellum);
    display: flex;
    align-items: center;
    justify-content: center;
    border: 1px solid var(--fs-pewter);
  }
  .arrow:hover:not(:disabled) { color: var(--fs-parchment); }
  .arrow:disabled { opacity: 0.3; cursor: not-allowed; }
  /* Coarse pointers (touch screens) get larger arrows for finger-friendly
     hit area; mouse pointers keep the visually compact 32px size. */
  @media (pointer: coarse) {
    .arrow {
      width: 40px;
      height: 40px;
    }
  }
</style>
