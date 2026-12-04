<script lang="ts">
  import { listAlbumTracks } from '#lib/api/albums.js';
  import CollectionMenu from './CollectionMenu.svelte';
  import type { TrackRef } from '#lib/api/types.js';

  // An album's ⋮ menu: like, queue, add to playlist, go to artist.
  let {
    albumId,
    albumTitle,
    artistId,
    tracks,
    direction = 'down'
  }: {
    albumId: string;
    albumTitle: string;
    artistId: string;
    artistName?: string;
    /** Pre-loaded tracks; fetched on first use when omitted. */
    tracks?: TrackRef[];
    direction?: 'up' | 'down';
  } = $props();
</script>

<CollectionMenu
  entity="album"
  id={albumId}
  name={albumTitle}
  loadTracks={() => listAlbumTracks(albumId)}
  {tracks}
  {artistId}
  {direction}
/>
