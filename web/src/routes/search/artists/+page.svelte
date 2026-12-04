<script lang="ts">
  import { plural } from '#lib/utils/plural.js';
  import { pageTitle } from '#lib/branding.js';
  import { page } from '$app/state';
  import { createSearchArtistsInfiniteQuery } from '#lib/api/queries.js';
  import ArtistCard from '#lib/components/ArtistCard.svelte';
  import LibrarySkeleton from '#lib/components/LibrarySkeleton.svelte';
  import ApiErrorBanner from '#lib/components/ApiErrorBanner.svelte';
  import ListContinuation from '#lib/components/ListContinuation.svelte';
  import { useDelayed } from '#lib/utils/useDelayed.svelte.js';

  const q = $derived((page.url.searchParams.get('q') ?? '').trim());
  const queryStore = $derived(q ? createSearchArtistsInfiniteQuery(q) : null);
  const query = $derived(queryStore ? $queryStore : null);

  const artists = $derived(query?.data?.pages?.flatMap((p) => p.items) ?? []);
  const total = $derived(query?.data?.pages?.[0]?.total ?? 0);
  const showSkeleton = useDelayed(() => !!query?.isPending);
</script>

<svelte:head><title>{pageTitle('Search · Artists')}</title></svelte:head>

<div class="space-y-4">
  <header>
    <a href={`/search?q=${encodeURIComponent(q)}`} class="text-sm text-text-secondary hover:text-text-primary">
      ← Back to search
    </a>
    <h1 class="mt-2 text-2xl font-semibold">Artists matching '{q}'</h1>
    {#if q && !query?.isPending && !(query?.isError && artists.length === 0)}
      <p class="text-sm text-text-secondary">{plural(total, 'artist', 'artists')}</p>
    {/if}
  </header>

  {#if !q}
    <p class="text-text-secondary">No query — return to search to start typing.</p>
  {:else if query?.isError && artists.length === 0}
    <ApiErrorBanner error={query.error} onRetry={query.refetch} />
  {:else if showSkeleton.value && artists.length === 0}
    <LibrarySkeleton variant="list" count={12} />
  {:else if total === 0}
    <p class="text-text-secondary">No artist matches.</p>
  {:else}
    <div class="grid grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5">
      {#each artists as a (a.id)}
        <ArtistCard artist={a} />
      {/each}
    </div>
    <ListContinuation
      hasMore={!!query?.hasNextPage}
      loading={!!query?.isFetchingNextPage}
      failed={!!query?.isFetchNextPageError}
      onMore={() => query?.fetchNextPage()}
    />
  {/if}
</div>
