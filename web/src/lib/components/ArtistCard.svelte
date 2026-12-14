<script lang="ts">
  import { shuffled } from '#lib/utils/shuffle.js';
  import type { ArtistRef, TrackRef } from '#lib/api/types.js';
  import { api } from '#lib/api/client.js';
  import { playQueue, enqueueTracks } from '#lib/player/store.svelte.js';
  import { playSource } from '#lib/player/playSource.js';
  import { Play } from '@lucide/svelte';
  import ArtistMenu from './ArtistMenu.svelte';
  import CardActionCluster from './CardActionCluster.svelte';
  import Cover from './Cover.svelte';
  import { listArtistTracks } from '#lib/api/artists.js';

  let { artist }: { artist: ArtistRef } = $props();

  let queueing = $state(false);

  async function onPlayClick(e: MouseEvent) {
    e.preventDefault();
    e.stopPropagation();
    const tracks = await api.get<TrackRef[]>(`/api/artists/${artist.id}/tracks`);
    if (tracks.length === 0) return;
    playQueue(shuffled(tracks), 0, { source: playSource.artist(artist.id) });
  }

  async function onAddToQueue(e: MouseEvent) {
    e.preventDefault();
    e.stopPropagation();
    if (queueing) return;
    queueing = true;
    try {
      const tracks = await listArtistTracks(artist.id);
      if (tracks.length > 0) enqueueTracks(tracks);
    } finally {
      queueing = false;
    }
  }
</script>

<div class="card group relative">
  <a
    href={`/artists/${artist.id}`}
    class="block rounded focus-visible:ring-2 focus-visible:ring-accent"
  >
    <div class="art-wrap relative mx-auto aspect-square w-full overflow-hidden rounded-full bg-surface-hover">
      <Cover
        src={artist.cover_url}
        shape="round"
        fallback="artist"
        class="transition-transform group-hover:scale-[1.03]"
      />
      <button
        type="button"
        aria-label={`Play ${artist.name}`}
        onclick={onPlayClick}
        class="play-overlay absolute inset-0 m-auto flex h-12 w-12 items-center justify-center rounded-full"
      >
        <Play size={24} strokeWidth={1.5} fill="currentColor" />
      </button>
    </div>
    <div class="mt-2 truncate text-center text-sm font-medium text-text-primary">{artist.name}</div>
  </a>
  <CardActionCluster
    likeEntityType="artist"
    likeEntityId={artist.id}
    onAdd={onAddToQueue}
    addLabel={`Add ${artist.name} to queue`}
    addDisabled={queueing}
  >
    {#snippet menu()}
      <ArtistMenu artistId={artist.id} artistName={artist.name} />
    {/snippet}
  </CardActionCluster>
</div>

