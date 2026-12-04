<script lang="ts">
  import { listArtistTracks } from '#lib/api/artists.js';
  import CollectionMenu from './CollectionMenu.svelte';
  import type { TrackRef } from '#lib/api/types.js';

  // An artist's ⋮ menu: like, and queue or add to a playlist all their tracks.
  let {
    artistId,
    artistName,
    tracks,
    direction = 'down'
  }: {
    artistId: string;
    artistName: string;
    /** Pre-loaded tracks; fetched on first use when omitted. */
    tracks?: TrackRef[];
    direction?: 'up' | 'down';
  } = $props();
</script>

<CollectionMenu
  entity="artist"
  id={artistId}
  name={artistName}
  loadTracks={() => listArtistTracks(artistId)}
  {tracks}
  {direction}
/>
