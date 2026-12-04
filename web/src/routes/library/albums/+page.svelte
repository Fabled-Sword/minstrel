<script lang="ts">
  import { pageTitle } from '#lib/branding.js';
  import { createAlbumsAlphaInfiniteQuery } from '#lib/api/albums.js';
  import AlbumCard from '#lib/components/AlbumCard.svelte';
  import AlphaLibrary from '#lib/components/AlphaLibrary.svelte';
  import type { AlbumRef } from '#lib/api/types.js';

  const queryStore = createAlbumsAlphaInfiniteQuery();
  const query = $derived($queryStore);
</script>

<svelte:head><title>{pageTitle('Library · Albums')}</title></svelte:head>

<AlphaLibrary
  {query}
  title="Albums"
  one="album"
  many="albums"
  matches={(a: AlbumRef, q) => a.title.toLowerCase().includes(q) || a.artist_name.toLowerCase().includes(q)}
  getKey={(a: AlbumRef) => a.sort_title || a.title}
  searchPath="/search/albums"
>
  {#snippet item(album: AlbumRef)}
    <AlbumCard {album} />
  {/snippet}
</AlphaLibrary>
