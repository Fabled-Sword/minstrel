<script lang="ts">
  import { Heart, HeartOff, ListMusic, Plus, Disc3 } from 'lucide-svelte';
  import { goto } from '$app/navigation';
  import { useQueryClient } from '@tanstack/svelte-query';
  import { createLikedIdsQuery, likeEntity, unlikeEntity } from '#lib/api/likes.js';
  import { enqueueTracks } from '#lib/player/store.svelte.js';
  import KebabMenu from './KebabMenu.svelte';
  import AddToPlaylistMenu from './AddToPlaylistMenu.svelte';
  import TrackMenuItem from './TrackMenuItem.svelte';
  import TrackMenuDivider from './TrackMenuDivider.svelte';
  import type { TrackRef } from '#lib/api/types.js';

  // The ⋮ menu for a whole album or artist: like it, queue its tracks, add
  // them to a playlist, and (for an album) go to its artist. AlbumMenu and
  // ArtistMenu are this with their entity filled in.
  let {
    entity,
    id,
    name,
    loadTracks,
    tracks,
    artistId,
    direction = 'down'
  }: {
    entity: 'album' | 'artist';
    id: string;
    name: string;
    /** Fetches the tracks when no `tracks` were given; called on first use. */
    loadTracks: () => Promise<TrackRef[]>;
    tracks?: TrackRef[];
    /** Adds "Go to artist". */
    artistId?: string;
    direction?: 'up' | 'down';
  } = $props();

  let menuOpen = $state(false);
  let addOpen = $state(false);
  // The tracks, fetched on first use and kept per entity id: a menu reused
  // for another row (a virtualized list) refetches rather than serving the
  // first row's list.
  let cache: { id: string; tracks: TrackRef[] } | null = $state(null);

  const noun = $derived(entity === 'album' ? 'album' : 'artist');
  // An artist's tracks span albums, so its actions say "all".
  const all = $derived(entity === 'artist' ? ' all' : '');

  const queryClient = useQueryClient();
  const likedQ = $derived(createLikedIdsQuery());
  const liked = $derived.by(() => {
    const data = $likedQ?.data;
    if (!data) return false;
    return (entity === 'album' ? data.album_ids : data.artist_ids).includes(id);
  });

  function closeAll() {
    menuOpen = false;
    addOpen = false;
  }

  async function ensureTracks(): Promise<TrackRef[]> {
    if (cache?.id === id) return cache.tracks;
    const ts = tracks ?? (await loadTracks());
    cache = { id, tracks: ts };
    return ts;
  }

  async function onAddToQueue() {
    enqueueTracks(await ensureTracks());
    closeAll();
  }

  async function onOpenAddToPlaylist() {
    await ensureTracks();
    menuOpen = false;
    addOpen = true;
  }

  async function onToggleLike() {
    closeAll();
    if (liked) await unlikeEntity(queryClient, entity, id);
    else await likeEntity(queryClient, entity, id);
  }

  function onGoToArtist() {
    closeAll();
    goto(`/artists/${artistId}`);
  }
</script>

<KebabMenu
  label={`${entity === 'album' ? 'Album' : 'Artist'} actions for ${name}`}
  bind:open={menuOpen}
  {direction}
  popoverOpen={addOpen}
  onclose={() => (addOpen = false)}
>
  <TrackMenuItem
    icon={liked ? HeartOff : Heart}
    label={liked ? `Unlike ${noun}` : `Like ${noun}`}
    onclick={onToggleLike}
  />
  <TrackMenuDivider />
  <TrackMenuItem icon={Plus} label={`Add${all} to queue`} onclick={onAddToQueue} />
  <TrackMenuItem icon={ListMusic} label={`Add${all} to playlist…`} onclick={onOpenAddToPlaylist} />
  {#if artistId}
    <TrackMenuDivider />
    <TrackMenuItem icon={Disc3} label="Go to artist" onclick={onGoToArtist} />
  {/if}

  {#snippet after()}
    {#if addOpen && cache}
      <AddToPlaylistMenu tracks={cache.tracks} onClose={closeAll} />
    {/if}
  {/snippet}
</KebabMenu>
