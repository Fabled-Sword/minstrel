<script lang="ts">
  import { playSource } from '#lib/player/playSource.js';
  import PageColumn from '#lib/components/PageColumn.svelte';
  import { pageTitle } from '#lib/branding.js';
  import {
    createLikedTracksInfiniteQuery,
    createLikedAlbumsInfiniteQuery,
    createLikedArtistsInfiniteQuery
  } from '#lib/api/likes.js';
  import ArtistCard from '#lib/components/ArtistCard.svelte';
  import AlbumCard from '#lib/components/AlbumCard.svelte';
  import TrackRow from '#lib/components/TrackRow.svelte';
  import TrackList from '#lib/components/TrackList.svelte';
  import QuickFilter from '#lib/components/QuickFilter.svelte';
  import EmptyState from '#lib/components/EmptyState.svelte';
  import TabStrip from '#lib/components/TabStrip.svelte';
  import ListContinuation from '#lib/components/ListContinuation.svelte';

  const artistsStore = $derived(createLikedArtistsInfiniteQuery());
  const albumsStore  = $derived(createLikedAlbumsInfiniteQuery());
  const tracksStore  = $derived(createLikedTracksInfiniteQuery());

  const artistsQuery = $derived($artistsStore);
  const albumsQuery  = $derived($albumsStore);
  const tracksQuery  = $derived($tracksStore);

  const artists = $derived(artistsQuery?.data?.pages?.flatMap((p) => p.items) ?? []);
  const albums  = $derived(albumsQuery?.data?.pages?.flatMap((p) => p.items) ?? []);
  const tracks  = $derived(tracksQuery?.data?.pages?.flatMap((p) => p.items) ?? []);

  const artistsTotal = $derived(artistsQuery?.data?.pages?.[0]?.total ?? 0);
  const albumsTotal  = $derived(albumsQuery?.data?.pages?.[0]?.total ?? 0);
  const tracksTotal  = $derived(tracksQuery?.data?.pages?.[0]?.total ?? 0);

  type Tab = 'artists' | 'albums' | 'tracks';
  // Opens on the first tab with anything in it; once the reader picks a tab,
  // that choice sticks.
  let chosenTab = $state<Tab | null>(null);
  const tab = $derived<Tab>(
    chosenTab ?? (artistsTotal > 0 ? 'artists' : albumsTotal > 0 ? 'albums' : tracksTotal > 0 ? 'tracks' : 'artists')
  );

  let filter = $state('');
  const q = $derived(filter.trim().toLowerCase());
  const fArtists = $derived(q ? artists.filter((a) => a.name.toLowerCase().includes(q)) : artists);
  const fAlbums  = $derived(q
    ? albums.filter((a) => a.title.toLowerCase().includes(q) || a.artist_name.toLowerCase().includes(q))
    : albums);
  const fTracks  = $derived(q
    ? tracks.filter((t) =>
        t.title.toLowerCase().includes(q) ||
        t.artist_name.toLowerCase().includes(q) ||
        (t.album_title ?? '').toLowerCase().includes(q))
    : tracks);
  // The filter applies to the open tab's loaded rows.
  const filterMatchesNothing = $derived(
    !!q &&
      (tab === 'artists' ? fArtists : tab === 'albums' ? fAlbums : fTracks).length === 0
  );
  const allEmpty = $derived(
    !q && artistsTotal === 0 && albumsTotal === 0 && tracksTotal === 0
  );
</script>

<svelte:head><title>{pageTitle('Library · Liked')}</title></svelte:head>

<PageColumn>
  <header class="flex flex-wrap items-end justify-between gap-3">
    <h1 class="text-2xl font-semibold">Liked</h1>
    {#if artists.length + albums.length + tracks.length > 0}
      <QuickFilter bind:value={filter} placeholder="Filter liked" />
    {/if}
  </header>

  {#if filterMatchesNothing}
    <p class="text-text-secondary">
      Nothing in your loaded likes matches
      <span class="font-medium">'{filter.trim()}'</span>.
    </p>
  {/if}

  {#if allEmpty}
    <EmptyState
      title="No likes yet"
      hint="Tap the heart on a track, album, or artist to start your collection."
    >
      {#snippet actions()}
        <a href="/" class="inline-flex items-center rounded-md bg-action-secondary px-4 py-2 text-sm text-action-fg hover:opacity-90">
          Explore Home
        </a>
        <a href="/library/albums" class="inline-flex items-center rounded-md border border-border px-4 py-2 text-sm text-text-secondary hover:text-text-primary">
          Browse albums
        </a>
      {/snippet}
    </EmptyState>
  {/if}

  {#if !allEmpty}
    <!-- One list at a time: stacked, a long Artists list that loads as
         you scroll would bury Albums and Tracks until every artist had loaded. -->
    <TabStrip
      bind:value={() => tab, (v) => (chosenTab = v)}
      ariaLabel="Liked"
      items={[
        { id: 'artists', label: 'Artists', count: artistsTotal },
        { id: 'albums', label: 'Albums', count: albumsTotal },
        { id: 'tracks', label: 'Tracks', count: tracksTotal }
      ]}
    />

    {#if tab === 'artists'}
      {#if artistsTotal === 0}
        <EmptyState variant="inline" title="No liked artists yet.">
          {#snippet actions()}
            <a href="/library/artists" class="text-accent-fg hover:underline">Browse artists →</a>
          {/snippet}
        </EmptyState>
      {:else}
        <div class="grid grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5">
          {#each fArtists as a (a.id)}
            <ArtistCard artist={a} />
          {/each}
        </div>
        <ListContinuation
          hasMore={!!artistsQuery?.hasNextPage}
          loading={!!artistsQuery?.isFetchingNextPage}
          failed={!!artistsQuery?.isFetchNextPageError}
          onMore={() => artistsQuery.fetchNextPage()}
        />
      {/if}
    {:else if tab === 'albums'}
      {#if albumsTotal === 0}
        <EmptyState variant="inline" title="No liked albums yet.">
          {#snippet actions()}
            <a href="/library/albums" class="text-accent-fg hover:underline">Browse albums →</a>
          {/snippet}
        </EmptyState>
      {:else}
        <div class="grid grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5">
          {#each fAlbums as al (al.id)}
            <AlbumCard album={al} />
          {/each}
        </div>
        <ListContinuation
          hasMore={!!albumsQuery?.hasNextPage}
          loading={!!albumsQuery?.isFetchingNextPage}
          failed={!!albumsQuery?.isFetchNextPageError}
          onMore={() => albumsQuery.fetchNextPage()}
        />
      {/if}
    {:else}
      {#if tracksTotal === 0}
        <EmptyState variant="inline" title="No liked tracks yet.">
          {#snippet actions()}
            <a href="/" class="text-accent-fg hover:underline">Find something new →</a>
          {/snippet}
        </EmptyState>
      {:else}
        <TrackList>
          {#each fTracks as t, i (t.id)}
            <TrackRow tracks={fTracks} index={i} source={playSource.liked} />
          {/each}
        </TrackList>
        <ListContinuation
          hasMore={!!tracksQuery?.hasNextPage}
          loading={!!tracksQuery?.isFetchingNextPage}
          failed={!!tracksQuery?.isFetchNextPageError}
          onMore={() => tracksQuery.fetchNextPage()}
        />
      {/if}
    {/if}
  {/if}
</PageColumn>
