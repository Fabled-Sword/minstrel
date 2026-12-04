<script lang="ts">
  import { playSource } from '#lib/player/playSource.js';
  import { plural } from '#lib/utils/plural.js';
  import PlayActions from '#lib/components/PlayActions.svelte';
  import { shuffled } from '#lib/utils/shuffle.js';
  import { page } from '$app/state';
  import {
    createArtistQuery,
    createSimilarArtistsQuery,
    createArtistTopTracksQuery
  } from '#lib/api/queries.js';
  import { pageTitle } from '#lib/branding.js';
  import AlbumCard from '#lib/components/AlbumCard.svelte';
  import Cover from '#lib/components/Cover.svelte';
  import ArtistCard from '#lib/components/ArtistCard.svelte';
  import CompactTrackCard from '#lib/components/CompactTrackCard.svelte';
  import HorizontalScrollRow from '#lib/components/HorizontalScrollRow.svelte';
  import LikeButton from '#lib/components/LikeButton.svelte';
  import LibrarySkeleton from '#lib/components/LibrarySkeleton.svelte';
  import ApiErrorBanner from '#lib/components/ApiErrorBanner.svelte';
  import { useDelayed } from '#lib/utils/useDelayed.svelte.js';
  import { api } from '#lib/api/client.js';
  import { playQueue } from '#lib/player/store.svelte.js';
  import type { ApiError } from '#lib/api/client.js';
  import type { ArtistRef, TrackRef } from '#lib/api/types.js';

  const id = $derived(page.params.id ?? '');
  const queryStore = $derived(createArtistQuery(id));
  const query = $derived($queryStore);
  const showSkeleton = useDelayed(() => query.isPending);

  // Secondary sections, lazy-loaded alongside the detail. Each hides itself
  // when empty (no similarity matches yet / user hasn't played this artist).
  const similarStore = $derived(createSimilarArtistsQuery(id));
  const similarQuery = $derived($similarStore);
  const topTracksStore = $derived(createArtistTopTracksQuery(id));
  const topTracksQuery = $derived($topTracksStore);

  const notFound = $derived(
    query.isError && (query.error as unknown as ApiError | undefined)?.code === 'not_found'
  );

  // Fetch every track for the artist (the server already honours per-user
  // quarantine) and start the queue, in the server's order for Play
  // and shuffled for Shuffle. Bypassed when the artist has nothing to play.
  let isStartingPlay = $state(false);

  async function start(order: (tracks: TrackRef[]) => TrackRef[]) {
    if (isStartingPlay || !id) return;
    isStartingPlay = true;
    try {
      const tracks = await api.get<TrackRef[]>(`/api/artists/${id}/tracks`);
      if (tracks.length === 0) return;
      playQueue(order(tracks), 0, { source: playSource.artist(id) });
    } finally {
      isStartingPlay = false;
    }
  }

  const onPlay = () => start((tracks) => tracks);
  const onShuffle = () => start(shuffled);
</script>

<svelte:head>
  <title>{pageTitle(query.data?.name ? `Artist · ${query.data.name}` : 'Artist')}</title>
</svelte:head>

<div class="space-y-4">
  <a href="/" class="text-sm text-text-secondary hover:text-text-primary">← Library</a>

  {#if notFound}
    <div role="alert" class="rounded border border-border bg-surface p-4">
      <p>Artist not found.</p>
      <a href="/" class="mt-2 inline-block text-sm text-accent-fg">Back to Library</a>
    </div>
  {:else if query.isError}
    <ApiErrorBanner error={query.error} onRetry={query.refetch} />
  {:else if showSkeleton.value && !query.data}
    <LibrarySkeleton variant="grid" count={12} />
  {:else if query.data}
    {@const detail = query.data}
    <header class="flex items-center gap-4">
      <div class="h-24 w-24 shrink-0">
        <Cover src={detail.cover_url} alt={detail.name} shape="round" fallback="artist" />
      </div>
      <div class="min-w-0 flex-1">
        <div class="flex items-center gap-3">
          <h1 class="font-display text-2xl font-medium text-text-primary">{detail.name}</h1>
          <LikeButton entityType="artist" entityId={detail.id} size="lg" />
        </div>
        <p class="text-sm text-text-secondary">
          {plural(detail.album_count, 'album', 'albums')}
        </p>
        <!-- Genre quick-jumps. No year link here: an artist spans many,
             so a single year would be a lie about the discography. -->
        {#if detail.genres?.length}
          <ul class="mt-2 flex flex-wrap gap-1.5">
            {#each detail.genres as genre (genre)}
              <li>
                <a
                  href={`/library/genres?g=${encodeURIComponent(genre)}`}
                  class="inline-block rounded-full border border-border px-2.5 py-0.5 text-xs
                         text-text-secondary hover:bg-surface-hover hover:text-text-primary
                         focus-visible:ring-2 focus-visible:ring-accent"
                >
                  {genre}
                </a>
              </li>
            {/each}
          </ul>
        {/if}
        <div class="mt-3 flex flex-wrap items-center gap-3">
          <PlayActions
            name={detail.name}
            disabled={isStartingPlay || detail.album_count === 0}
            {onPlay}
            {onShuffle}
          />
        </div>
      </div>
    </header>

    {#if detail.albums.length === 0}
      <p class="text-text-secondary">This artist has no albums in the library.</p>
    {:else}
      <div class="grid grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5">
        {#each detail.albums as album (album.id)}
          <AlbumCard {album} />
        {/each}
      </div>
    {/if}

    {#if (topTracksQuery.data?.length ?? 0) > 0}
      {@const top = topTracksQuery.data ?? []}
      <section class="space-y-3">
        <HorizontalScrollRow rows={[top]} title="Top tracks" ariaLabel={`Top tracks for ${detail.name}`}>
          {#snippet item(track: TrackRef, globalIdx: number)}
            <CompactTrackCard {track} sectionTracks={top} index={globalIdx} source={playSource.artistTop(id)} />
          {/snippet}
        </HorizontalScrollRow>
      </section>
    {/if}

    {#if (similarQuery.data?.length ?? 0) > 0}
      <section class="space-y-3">
        <HorizontalScrollRow
          rows={[similarQuery.data ?? []]}
          title="Similar artists"
          ariaLabel="Similar artists"
        >
          {#snippet item(artist: ArtistRef)}
            <div class="w-36"><ArtistCard {artist} /></div>
          {/snippet}
        </HorizontalScrollRow>
      </section>
    {/if}
  {/if}
</div>
