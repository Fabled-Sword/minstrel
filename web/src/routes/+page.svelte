<script lang="ts">
  import { playSource } from '#lib/player/playSource.js';
  import { pageTitle } from '#lib/branding.js';
  import { createHomeQuery } from '#lib/api/home.js';
  import HorizontalScrollRow from '#lib/components/HorizontalScrollRow.svelte';
  import AlbumCard from '#lib/components/AlbumCard.svelte';
  import ArtistCard from '#lib/components/ArtistCard.svelte';
  import CompactTrackCard from '#lib/components/CompactTrackCard.svelte';
  import ApiErrorBanner from '#lib/components/ApiErrorBanner.svelte';
  import { useDelayed } from '#lib/utils/useDelayed.svelte.js';
  import PlaylistCard from '#lib/components/PlaylistCard.svelte';
  import PlaylistPlaceholderCard from '#lib/components/PlaylistPlaceholderCard.svelte';
  import { createPlaylistsQuery } from '#lib/api/playlists.js';
  import { createSystemPlaylistsStatusQuery } from '#lib/api/me.js';
  import type { Playlist } from '#lib/api/types.js';
  import { assignShelfCovers, byShelfRank, shelfMeta } from '#lib/playlists/shelf.js';

  const queryStore = createHomeQuery();
  const query = $derived($queryStore);
  const data = $derived(query.data);

  const showSkeleton = useDelayed(() => query.isPending);

  // Each "Most played" row gets 25 of the 75 tracks (server returns up
  // to 75; rows 0/1/2 slice [0..25), [25..50), [50..75)).
  function chunk<T>(items: T[], size: number): T[][] {
    const out: T[][] = [];
    for (let i = 0; i < items.length; i += size) out.push(items.slice(i, i + size));
    return out;
  }

  const systemPlaylistsStore = $derived(createPlaylistsQuery('system'));
  const userPlaylistsStore   = $derived(createPlaylistsQuery('user'));
  const systemStatusStore    = $derived(createSystemPlaylistsStatusQuery());

  const systemPlaylistsQ = $derived($systemPlaylistsStore);
  const userPlaylistsQ   = $derived($userPlaylistsStore);
  const systemStatusQ    = $derived($systemStatusStore);

  const forYouPlaylist = $derived(
    (systemPlaylistsQ.data?.owned ?? []).find((p) => p.system_variant === 'for_you') ?? null
  );

  const discoverPlaylist = $derived(
    (systemPlaylistsQ.data?.owned ?? []).find((p) => p.system_variant === 'discover') ?? null
  );

  // Songs-like mixes get their own dedicated row, so take all the server
  // generated.
  const songsLikePlaylists = $derived(
    (systemPlaylistsQ.data?.owned ?? [])
      .filter((p) => p.system_variant === 'songs_like_artist')
  );

  // Genre mixes: one "{Genre} mix" per genre the user listens to, on their
  // own row, the genres listened to most first (the server's shelf_rank).
  // Mirrors Android's buildGenreMixRow (HomeScreen.kt).
  const genreMixPlaylists = $derived(
    (systemPlaylistsQ.data?.owned ?? [])
      .filter((p) => p.system_variant === 'genre_mix')
      .sort(byShelfRank)
  );

  // Secondary system kinds the server generates that don't get pinned
  // to fixed Home slots: surfaced after the Songs-like slots when they
  // exist, in server-registry order (internal/playlists/system.go).
  // No placeholders for these — they depend on library shape (Deep
  // cuts needs deep albums, On this day needs prior history, etc.) so
  // a missing one means "not enough data," not "still building."
  // Mirrors Android's SECONDARY_SYSTEM_VARIANTS (HomeScreen.kt).
  const SECONDARY_SYSTEM_VARIANTS = [
    'deep_cuts',
    'rediscover',
    'new_for_you',
    'on_this_day',
    'first_listens'
  ] as const;

  const secondarySystemPlaylists = $derived(
    SECONDARY_SYSTEM_VARIANTS
      .map((variant) =>
        (systemPlaylistsQ.data?.owned ?? []).find((p) => p.system_variant === variant)
      )
      .filter((p): p is Playlist => p != null)
  );

  const userPlaylists = $derived(userPlaylistsQ.data?.owned ?? []);

  type PlaceholderVariant = 'building' | 'failed' | 'pending' | 'seed-needed';
  function placeholderVariant(slot: 'for-you' | 'discover' | 'songs-like'): PlaceholderVariant {
    const s = systemStatusQ.data;
    if (!s) return 'pending';
    if (s.in_flight) return 'building';
    if (s.last_error) return 'failed';
    if (slot === 'songs-like' && s.last_run_at) return 'seed-needed';
    return 'pending';
  }

  type PlaylistRowItem =
    | { kind: 'real'; playlist: Playlist }
    | { kind: 'placeholder'; label: string; variant: PlaceholderVariant };

  const playlistsRow = $derived.by((): PlaylistRowItem[] => {
    const out: PlaylistRowItem[] = [];

    // Slot 1: For-You (real or placeholder).
    if (forYouPlaylist) {
      out.push({ kind: 'real', playlist: forYouPlaylist });
    } else {
      out.push({ kind: 'placeholder', label: 'For You', variant: placeholderVariant('for-you') });
    }

    // Slot 2: Discover (real or placeholder). Server emits this with
    // system_variant='discover' once the recommendation engine has
    // eligible tracks.
    if (discoverPlaylist) {
      out.push({ kind: 'real', playlist: discoverPlaylist });
    } else {
      out.push({ kind: 'placeholder', label: 'Discover', variant: placeholderVariant('discover') });
    }

    // Songs-like has its own dedicated row below.

    // Secondary system kinds in server-registry order, when generated.
    for (const p of secondarySystemPlaylists) {
      out.push({ kind: 'real', playlist: p });
    }

    // User playlists trail (server returns most-recently-updated first).
    for (const p of userPlaylists) {
      out.push({ kind: 'real', playlist: p });
    }

    return out;
  });

  // Each shelf gives its tiles covers no earlier tile on it shows, and says
  // once, in its heading, what every mix on it shares.
  const realPlaylists = $derived(
    playlistsRow.flatMap((it) => (it.kind === 'real' ? [it.playlist] : []))
  );
  const playlistsCovers = $derived(new Map(
    assignShelfCovers(realPlaylists, 1).map((c, i) => [realPlaylists[i].id, c])
  ));
  const songsLikeCovers = $derived(new Map(
    assignShelfCovers(songsLikePlaylists, 1).map((c, i) => [songsLikePlaylists[i].id, c])
  ));
  const genreCovers = $derived(new Map(
    assignShelfCovers(genreMixPlaylists, 3).map((c, i) => [genreMixPlaylists[i].id, c])
  ));

  // Dedicated Songs-like row: every generated "Songs like {artist}"
  // mix — the best-performing surface, promoted out of the Playlists
  // carousel to show a wider spread. Shows a few placeholders while the
  // mixes haven't generated yet (building / seed-needed).
  const SONGS_LIKE_PLACEHOLDER_SLOTS = 3;
  const songsLikeRow = $derived.by((): PlaylistRowItem[] => {
    if (songsLikePlaylists.length > 0) {
      return songsLikePlaylists.map((playlist) => ({ kind: 'real', playlist }) as PlaylistRowItem);
    }
    return Array.from(
      { length: SONGS_LIKE_PLACEHOLDER_SLOTS },
      (): PlaylistRowItem => ({
        kind: 'placeholder',
        label: 'Songs like…',
        variant: placeholderVariant('songs-like')
      })
    );
  });
</script>

<svelte:head><title>{pageTitle('Home')}</title></svelte:head>

<!-- On a very wide screen the page stops growing and centres, so shelves
     of a few items do not leave half the window empty. -->
<div class="mx-auto max-w-[140rem] space-y-8">
  <!-- Playlists: For You, Discover, the other daily mixes, then your own playlists -->
  <section class="space-y-3">
    <HorizontalScrollRow
      rows={[playlistsRow]}
      title="Playlists"
      meta={shelfMeta(realPlaylists)}
      fit={{ min: 352 }}
      ariaLabel="Playlists"
    >
      {#snippet item(rowItem: PlaylistRowItem)}
        <!-- The page's front door: the biggest tiles on it, wide cards that
             say what each mix is built from. Every shelf below steps down. -->
        <div class="aspect-[64/27]" style:width="var(--tile-w)">
          {#if rowItem.kind === 'real'}
            <PlaylistCard
              playlist={rowItem.playlist}
              shape="wide"
              covers={playlistsCovers.get(rowItem.playlist.id) ?? []}
              showMeta={false}
            />
          {:else}
            <PlaylistPlaceholderCard label={rowItem.label} variant={rowItem.variant} shape="wide" />
          {/if}
        </div>
      {/snippet}
    </HorizontalScrollRow>
  </section>

  <!-- Songs like…: the best-performing surface, its own row.
       Depends on the system-playlists query (same as Playlists above), so
       it sits outside the home-sections {#if data} block. -->
  <section class="space-y-3">
    <HorizontalScrollRow
      rows={[songsLikeRow]}
      title="Songs like…"
      meta={shelfMeta(songsLikePlaylists)}
      fit={{ min: 144 }}
      ariaLabel="Songs like"
    >
      {#snippet item(rowItem: PlaylistRowItem)}
        <!-- Circles: the shape artists have everywhere else, so a Songs like
             mix reads as "about this artist" before its name is read. -->
        <div style:width="var(--tile-w)">
          {#if rowItem.kind === 'real'}
            <PlaylistCard
              playlist={rowItem.playlist}
              shape="round"
              covers={songsLikeCovers.get(rowItem.playlist.id) ?? []}
              showMeta={false}
            />
          {:else}
            <PlaylistPlaceholderCard label={rowItem.label} variant={rowItem.variant} shape="round" />
          {/if}
        </div>
      {/snippet}
    </HorizontalScrollRow>
  </section>

  <!-- Your genres: one mix per genre the user listens to. Hidden until the
       server has built at least one — a genre mix needs listening history
       or a library with genre tags, so there is no placeholder state. -->
  {#if genreMixPlaylists.length > 0}
    <section class="space-y-3">
      <HorizontalScrollRow
        rows={[genreMixPlaylists]}
        title="Your genres"
        meta={shelfMeta(genreMixPlaylists)}
        fit={{ min: 240 }}
        ariaLabel="Your genres"
      >
        {#snippet item(playlist: Playlist)}
          <!-- Short, wide bands: a colour field and a fan of three covers. -->
          <div class="aspect-[16/7]" style:width="var(--tile-w)">
            <PlaylistCard
              {playlist}
              shape="band"
              covers={genreCovers.get(playlist.id) ?? []}
              showMeta={false}
            />
          </div>
        {/snippet}
      </HorizontalScrollRow>
    </section>
  {/if}

  {#if query.isError}
    <ApiErrorBanner error={query.error} onRetry={query.refetch} />
  {:else if showSkeleton.value && !data}
    <p class="text-text-secondary">Loading…</p>
  {:else if data}
    <!-- You might like: taste-predicted in-library albums + artists the user
         doesn't actively spin (server section, daily-built, cold-start gated).
         Sits directly under the system playlists row. Two scrollers like
         Rediscover (square album vs circular artist cards). -->
    <section class="space-y-3">
      {#if data.you_might_like_albums.length === 0 && data.you_might_like_artists.length === 0}
        <header>
          <h2 class="font-display text-2xl font-medium text-text-primary">You might like</h2>
        </header>
        <p class="text-text-secondary">We're still learning your taste — keep listening and picks you might like will show up here.</p>
      {:else}
        {#if data.you_might_like_albums.length > 0}
          <HorizontalScrollRow
            rows={[data.you_might_like_albums]}
            title="You might like"
            fit={{ min: 144 }}
            ariaLabel="You might like albums"
          >
            {#snippet item(album: import('#lib/api/types.js').AlbumRef)}
              <div style:width="var(--tile-w)"><AlbumCard {album} /></div>
            {/snippet}
          </HorizontalScrollRow>
        {/if}
        {#if data.you_might_like_artists.length > 0}
          <HorizontalScrollRow
            rows={[data.you_might_like_artists]}
            title={data.you_might_like_albums.length === 0 ? 'You might like' : undefined}
            fit={{ min: 128 }}
            ariaLabel="You might like artists"
          >
            {#snippet item(artist: import('#lib/api/types.js').ArtistRef)}
              <div style:width="var(--tile-w)"><ArtistCard {artist} /></div>
            {/snippet}
          </HorizontalScrollRow>
        {/if}
      {/if}
    </section>

    <!-- Recently added: 50 albums in 2 rows of 25, scrolling together -->
    <section class="space-y-3">
      {#if data.recently_added_albums.length === 0}
        <header>
          <h2 class="font-display text-2xl font-medium text-text-primary">Recently added</h2>
        </header>
        <p class="text-text-secondary">Nothing added yet. Scan a folder via the server's config.</p>
      {:else}
        <HorizontalScrollRow
          rows={chunk(data.recently_added_albums, 25)}
          title="Recently added"
          fit={{ min: 176 }}
            ariaLabel="Recently added"
        >
          {#snippet item(album: import('#lib/api/types.js').AlbumRef)}
            <div style:width="var(--tile-w)"><AlbumCard {album} /></div>
          {/snippet}
        </HorizontalScrollRow>
      {/if}
    </section>

    <!-- Rediscover: albums + artists. Kept as two scrollers because the
         card types differ (square vs circular); coupling them in one
         scroller would interleave shapes awkwardly. -->
    <section class="space-y-3">
      {#if data.rediscover_albums.length === 0 && data.rediscover_artists.length === 0}
        <header>
          <h2 class="font-display text-2xl font-medium text-text-primary">Rediscover</h2>
        </header>
        <p class="text-text-secondary">No forgotten favourites yet. Like some albums or artists to fill this in.</p>
      {:else}
        {#if data.rediscover_albums.length > 0}
          <HorizontalScrollRow
            rows={[data.rediscover_albums]}
            title="Rediscover"
            fit={{ min: 144 }}
            ariaLabel="Rediscover albums"
          >
            {#snippet item(album: import('#lib/api/types.js').AlbumRef)}
              <!-- Rediscover sits below Recently Added in the size
                   hierarchy: its tiles start smaller (144px against
                   176px), so the freshest albums above lead. -->
              <div style:width="var(--tile-w)"><AlbumCard {album} /></div>
            {/snippet}
          </HorizontalScrollRow>
        {/if}
        {#if data.rediscover_artists.length > 0}
          <HorizontalScrollRow
            rows={[data.rediscover_artists]}
            title={data.rediscover_albums.length === 0 ? 'Rediscover' : undefined}
            fit={{ min: 128 }}
            ariaLabel="Rediscover artists"
          >
            {#snippet item(artist: import('#lib/api/types.js').ArtistRef)}
              <div style:width="var(--tile-w)"><ArtistCard {artist} /></div>
            {/snippet}
          </HorizontalScrollRow>
        {/if}
      {/if}
    </section>

    <!-- Most played: 75 tracks in 3 rows of 25, scrolling together -->
    <section class="space-y-3">
      {#if data.most_played_tracks.length === 0}
        <header>
          <h2 class="font-display text-2xl font-medium text-text-primary">Most played</h2>
        </header>
        <p class="text-text-secondary">No plays to draw from. Listen to something.</p>
      {:else}
        <HorizontalScrollRow
          rows={chunk(data.most_played_tracks, 25)}
          title="Most played"
          ariaLabel="Most played"
        >
          {#snippet item(track: import('#lib/api/types.js').TrackRef, globalIdx: number)}
            <CompactTrackCard
              {track}
              sectionTracks={data.most_played_tracks}
              index={globalIdx}
              source={playSource.home('most_played')}
            />
          {/snippet}
        </HorizontalScrollRow>
      {/if}
    </section>

    <!-- Last played artists -->
    <section class="space-y-3">
      {#if data.last_played_artists.length === 0}
        <header>
          <h2 class="font-display text-2xl font-medium text-text-primary">Last played</h2>
        </header>
        <p class="text-text-secondary">No recent plays.</p>
      {:else}
        <HorizontalScrollRow
          rows={[data.last_played_artists]}
          title="Last played"
          fit={{ min: 128 }}
          ariaLabel="Last played artists"
        >
          {#snippet item(artist: import('#lib/api/types.js').ArtistRef)}
            <div style:width="var(--tile-w)"><ArtistCard {artist} /></div>
          {/snippet}
        </HorizontalScrollRow>
      {/if}
    </section>
  {/if}
</div>
