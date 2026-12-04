<script lang="ts">
  import { pageTitle } from '#lib/branding.js';
  import { createArtistsQuery } from '#lib/api/queries.js';
  import ArtistCard from '#lib/components/ArtistCard.svelte';
  import AlphaLibrary from '#lib/components/AlphaLibrary.svelte';
  import type { ArtistRef } from '#lib/api/types.js';

  const queryStore = createArtistsQuery('alpha');
  const query = $derived($queryStore);
</script>

<svelte:head><title>{pageTitle('Library · Artists')}</title></svelte:head>

<AlphaLibrary
  {query}
  title="Artists"
  one="artist"
  many="artists"
  matches={(a: ArtistRef, q) => a.name.toLowerCase().includes(q)}
  getKey={(a: ArtistRef) => a.sort_name || a.name}
  searchPath="/search/artists"
>
  {#snippet item(a: ArtistRef)}
    <ArtistCard artist={a} />
  {/snippet}
</AlphaLibrary>
