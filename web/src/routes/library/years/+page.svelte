<script lang="ts">
  import { plural } from '#lib/utils/plural.js';
  import { page } from '$app/state';
  import { pageTitle } from '#lib/branding.js';
  import {
    createAlbumYearsQuery,
    createAlbumsByYearInfiniteQuery,
    type YearCount
  } from '#lib/api/browse.js';
  import AlbumDrillDown from '#lib/components/AlbumDrillDown.svelte';
  import ApiErrorBanner from '#lib/components/ApiErrorBanner.svelte';
  import EmptyState from '#lib/components/EmptyState.svelte';

  const indexStore = createAlbumYearsQuery();
  const index = $derived($indexStore);
  const years = $derived(index.data ?? []);

  const selected = $derived.by(() => {
    const raw = page.url.searchParams.get('y');
    if (!raw) return null;
    const n = Number.parseInt(raw, 10);
    return Number.isFinite(n) ? n : null;
  });

  // Grouped by decade so the index stays scannable — a flat list of every year
  // in a decades-deep library is a wall of numbers, and the decade is usually
  // how someone actually thinks about it.
  const decades = $derived.by(() => {
    const buckets = new Map<number, YearCount[]>();
    for (const y of years) {
      const decade = Math.floor(y.year / 10) * 10;
      const list = buckets.get(decade);
      if (list) list.push(y);
      else buckets.set(decade, [y]);
    }
    return [...buckets.entries()]
      .sort((a, b) => b[0] - a[0])
      .map(([decade, entries]) => ({
        decade,
        entries: entries.slice().sort((a, b) => b.year - a.year),
        albumCount: entries.reduce((sum, e) => sum + e.album_count, 0)
      }));
  });

  const albumsStore = $derived(selected !== null ? createAlbumsByYearInfiniteQuery(selected) : null);
  const albums = $derived(albumsStore ? $albumsStore : null);
</script>

<svelte:head>
  <title>{pageTitle(selected !== null ? `Library · ${selected}` : 'Library · Years')}</title>
</svelte:head>

{#if selected !== null}
  <AlbumDrillDown
    query={albums}
    backHref="/library/years"
    backLabel="All years"
    title={String(selected)}
    failText={`Couldn't load albums for ${selected}.`}
    emptyTitle={`No albums from ${selected}`}
    emptyHint="The library may have been rescanned since this list was built."
    endLabel="End of year"
  />
{:else}
  <div class="space-y-4">
    <header>
      <h1 class="font-display text-2xl font-medium text-text-primary">Years</h1>
      {#if !index.isPending && !index.isError}
        <p class="text-sm text-text-secondary">
          {plural(years.length, 'year', 'years')} with dated releases
        </p>
      {/if}
    </header>

    {#if index.isError}
      <ApiErrorBanner error={index.error} onRetry={index.refetch} />
    {:else if index.isPending}
      <p class="text-text-secondary">Loading…</p>
    {:else if years.length === 0}
      <!-- Albums with no release date are absent by design rather than bucketed
           under a fake year, so an untagged library lands here legitimately. -->
      <EmptyState
        title="No release years found"
        hint="Years come from the release date on your albums. Albums without one don't appear on this axis."
      />
    {:else}
      <ul class="space-y-4">
        {#each decades as d (d.decade)}
          <li>
            <h2 class="mb-2 text-sm font-medium text-text-secondary">
              {d.decade}s
              <span class="font-normal">· {d.albumCount}</span>
            </h2>
            <ul class="flex flex-wrap gap-2">
              {#each d.entries as y (y.year)}
                <li>
                  <a
                    href={`/library/years?y=${y.year}`}
                    class="inline-flex items-baseline gap-1.5 rounded-md border border-border
                           bg-surface px-3 py-1.5 hover:bg-surface-hover
                           focus-visible:ring-2 focus-visible:ring-accent"
                  >
                    <span class="text-text-primary">{y.year}</span>
                    <span class="text-xs text-text-secondary">{y.album_count}</span>
                  </a>
                </li>
              {/each}
            </ul>
          </li>
        {/each}
      </ul>
    {/if}
  </div>
{/if}
