<script lang="ts">
  import { plural } from '#lib/utils/plural.js';
  import { Play, RefreshCcw } from '@lucide/svelte';
  import { useQueryClient } from '@tanstack/svelte-query';
  import type { Playlist, PlaylistTrack, TrackRef } from '#lib/api/types.js';
  import { user } from '#lib/auth/store.svelte.js';
  import { getPlaylist, systemShuffle, refreshSystem } from '#lib/api/playlists.js';
  import { playlistTrackToRef } from '#lib/playlists/playlistTrackToRef.js';
  import { systemPlaylistRefetch } from '#lib/playlists/systemRefetch.js';
  import { refreshedLabel, songsLikeArtist, washTone } from '#lib/playlists/shelf.js';
  import { coverUrl } from '#lib/media/covers.js';
  import Cover from './Cover.svelte';
  import KebabMenu from './KebabMenu.svelte';
  import { dominantColorFromUrl, rgbToCssString } from '#lib/media/dominantColor.js';
  import { errCode } from '#lib/api/errors.js';
  import { qk } from '#lib/api/queries.js';
  import { playQueue } from '#lib/player/store.svelte.js';
  import { pushToast } from '#lib/stores/toast.svelte.js';

  let {
    playlist,
    shape = 'square',
    covers = [],
    showMeta = true
  }: {
    playlist: Playlist;
    /** square: a cover with the title over it (library pages). wide: a home
        page main mix or playlist. round: a Songs like mix, shaped like the
        artists elsewhere. band: a genre mix, a colour field with a fan of
        covers. */
    shape?: 'square' | 'wide' | 'round' | 'band';
    /** Album ids whose covers this tile shows, as the shelf assigned them
        (lib/playlists/shelf.ts). Empty falls back to the playlist's collage. */
    covers?: string[];
    /** False when the shelf heading already says the size and refresh time
        every tile shares. */
    showMeta?: boolean;
  } = $props();

  const isOwn = $derived(user.value?.id === playlist.user_id);
  // Server tells us which system playlists support by-kind refresh — no
  // hardcoded kind list here.
  const refreshable = $derived(playlist.refreshable === true);

  const refreshed = $derived(
    playlist.system_variant != null ? refreshedLabel(playlist.updated_at) : ''
  );

  // The covers this tile shows, as the shelf assigned them. The first is the
  // lead: the card's picture and the source of its colour wash.
  const coverUrls = $derived(covers.map((id) => coverUrl(id)));
  const lead = $derived(coverUrls[0] ?? playlist.cover_url ?? '');
  // A band's fan: its own covers, or its lead cover alone when it has none.
  const fanUrls = $derived(coverUrls.length > 0 ? coverUrls : lead ? [lead] : []);

  // The wash behind a wide card or band is the lead cover's main colour,
  // toned down (washTone) and darkened so light text reads on it in either
  // theme, whatever the cover. Until the colour is
  // known (or when there is no cover) the wash is a neutral slate.
  let washRgb = $state('rgb(44 49 58)');
  $effect(() => {
    if (shape !== 'wide' && shape !== 'band') return;
    const url = lead;
    if (!url) return;
    dominantColorFromUrl(url).then((rgb) => {
      if (rgb && url === lead) washRgb = rgbToCssString(washTone(rgb));
    });
  });

  const subline = $derived(
    playlist.kind === 'system' && playlist.description
      ? playlist.description
      : plural(playlist.track_count, 'track', 'tracks') + (isOwn ? '' : ` · by ${playlist.owner_username}`)
  );

  const queryClient = useQueryClient();

  let starting = $state(false);
  let menuOpen = $state(false);

  // Map PlaylistTrack rows to TrackRef shape and drop tracks whose
  // upstream file has been removed (track_id null).
  function toTrackRefs(rows: PlaylistTrack[]): TrackRef[] {
    return rows
      .map((r) => playlistTrackToRef(r))
      .filter((t): t is TrackRef => t !== null);
  }

  async function onPlayClick(e: MouseEvent) {
    e.preventDefault();
    e.stopPropagation();
    if (starting) return;
    starting = true;
    try {
      const variant = playlist.system_variant;
      // systemShuffle keys by variant alone, which only works for
      // SINGLE-instance variants (for_you, discover, deep_cuts, …) — the
      // ones the server reports as refreshable. A kind with several
      // playlists per user (songs_like_artist, genre_mix) would get the
      // wrong one, so those fall through to getPlaylist and play the exact
      // playlist the user clicked on.
      const isPerArtist = !playlist.refreshable;
      if (variant != null && !isPerArtist) {
        // Server returns the rotation-aware order (unplayed
        // this rotation first). Play it as-is — no client shuffle —
        // and tag the queue so play_started carries `source` and
        // the server advances the rotation.
        const detail = await systemShuffle(variant);
        const refs = toTrackRefs(detail.tracks);
        if (refs.length > 0) {
          playQueue(refs, 0, {
            source: variant,
            refetch: systemPlaylistRefetch({
              variant,
              playlistId: playlist.id,
              perArtist: false,
            }),
          });
        }
      } else {
        const detail = await getPlaylist(playlist.id);
        const refs = toTrackRefs(detail.tracks);
        if (refs.length > 0) {
          // Per-artist system mixes (songs_like_artist) carry a
          // variant tag so play_started still attributes the source
          // correctly even though we routed through the per-id path.
          // True user playlists (variant == null) call with two args
          // so source attribution stays absent — the PlaylistCard
          // test pins this contract.
          if (variant != null) {
            playQueue(refs, 0, {
              source: variant,
              refetch: systemPlaylistRefetch({
                variant,
                playlistId: playlist.id,
                perArtist: true,
              }),
            });
          } else {
            playQueue(refs, 0);
          }
        }
      }
    } finally {
      starting = false;
    }
  }

  async function onRefresh(e: MouseEvent) {
    e.preventDefault();
    e.stopPropagation();
    menuOpen = false;
    if (!refreshable || playlist.system_variant == null) return;
    try {
      await refreshSystem(playlist.system_variant);
      pushToast(`${playlist.name} refreshed.`);
      await queryClient.invalidateQueries({ queryKey: qk.playlist(playlist.id) });
      await queryClient.invalidateQueries({ queryKey: qk.playlists() });
    } catch (err: unknown) {
      pushToast(`Refresh failed: ${errCode(err)}`, 'error');
    }
  }
</script>


{#snippet kebab()}
  {#if refreshable}
    <!-- Kebab is hover/focus-revealed so the default tile state is
         just the cover. Same pattern as CardActionCluster. -->
    <div
      class="kebab-wrap absolute right-1 top-1 z-10 transition-opacity duration-150
             {menuOpen ? 'opacity-100' : 'opacity-0 group-hover:opacity-100 focus-within:opacity-100'}"
    >
      <KebabMenu
        label="Playlist actions"
        bind:open={menuOpen}
        width="w-44"
        triggerClass="rounded p-1 text-text-muted hover:bg-surface-hover hover:text-text-primary"
      >
        <button
          type="button"
          role="menuitem"
          onclick={onRefresh}
          class="flex w-full items-center gap-2 rounded px-2 py-1.5 text-sm text-text-primary hover:bg-surface-hover"
        >
          <RefreshCcw size={14} strokeWidth={1} />
          Refresh {playlist.name}
        </button>
      </KebabMenu>
    </div>
  {/if}
{/snippet}

{#snippet playButton(extra: string)}
  <button
    type="button"
    aria-label={`Play ${playlist.name}`}
    onclick={onPlayClick}
    disabled={starting || playlist.track_count === 0}
    class="play-overlay absolute flex h-12 w-12 items-center justify-center rounded-full disabled:opacity-50 {extra}"
  >
    <Play size={24} strokeWidth={1.5} fill="currentColor" class="ml-0.5" />
  </button>
{/snippet}

{#snippet leadArt(rounded: string)}
  {#if lead}
    <Cover src={lead} class={rounded} />
  {:else}
    <div class="flex h-full w-full items-center justify-center text-text-muted">
      <span class="text-xs">No tracks yet</span>
    </div>
  {/if}
{/snippet}

{#if shape === 'wide'}
  <!-- A main mix or playlist: the lead cover on the left, the name and what
       the mix is built from on a wash of the cover's own colour. Text sits
       beside the art, never over it. -->
  <div class="card group relative h-full w-full" data-shape="wide">
    {@render kebab()}
    <a
      href={`/playlists/${playlist.id}`}
      class="wash flex h-full w-full overflow-hidden rounded-xl text-left transition-shadow duration-150 hover:shadow-lg"
      style:--wash={washRgb}
    >
      <div class="aspect-square h-full shrink-0 bg-surface-hover">
        {@render leadArt('')}
      </div>
      <div class="flex min-w-0 flex-1 flex-col gap-1 p-4 pr-16">
        <div class="font-display text-2xl font-medium leading-tight on-wash
                    [display:-webkit-box] [-webkit-box-orient:vertical] [-webkit-line-clamp:2] overflow-hidden">{playlist.name}</div>
        <div class="text-sm on-wash-2 [display:-webkit-box] [-webkit-box-orient:vertical] [-webkit-line-clamp:2] overflow-hidden">{subline}</div>
        {#if showMeta && refreshed}
          <div class="mt-auto truncate text-xs on-wash-3">{refreshed}</div>
        {/if}
      </div>
    </a>
    {@render playButton('bottom-3 right-3')}
  </div>
{:else if shape === 'round'}
  <!-- A Songs like mix: a circle, the shape artists have everywhere else in
       Minstrel, showing the seed artist's own album. -->
  <div class="card group relative w-full" data-shape="round">
    {@render kebab()}
    <a href={`/playlists/${playlist.id}`} class="flex w-full flex-col items-center gap-2 rounded-md p-2 text-center">
      <div class="relative aspect-square w-full overflow-hidden rounded-full bg-surface-hover transition-shadow duration-150 group-hover:shadow-lg">
        {@render leadArt('')}
      </div>
      <div class="w-full min-w-0">
        <div class="text-[11px] font-medium uppercase tracking-[0.08em] text-text-muted">Songs like</div>
        <div class="truncate text-sm font-medium text-text-primary">{songsLikeArtist(playlist)}</div>
        {#if showMeta}
          <div class="truncate text-xs text-text-muted">{plural(playlist.track_count, 'track', 'tracks')}{refreshed ? ` · ${refreshed}` : ''}</div>
        {/if}
      </div>
    </a>
    {@render playButton('inset-x-0 top-2 mx-auto mt-[calc(50%-1.5rem-0.5rem)]')}
  </div>
{:else if shape === 'band'}
  <!-- A genre mix: a field of its lead cover's colour, the genre in large
       type, and a fan of three covers across most of its width. -->
  <div class="card group relative h-full w-full" data-shape="band">
    {@render kebab()}
    <a
      href={`/playlists/${playlist.id}`}
      class="wash band relative flex h-full w-full flex-col items-start justify-end overflow-hidden rounded-xl p-3 text-left transition-shadow duration-150 hover:shadow-lg"
      style:--wash={washRgb}
    >
      <div class="fan" aria-hidden="true" style:--n={fanUrls.length}>
        {#each fanUrls as url, i (i)}
          <img src={url} alt="" />
        {/each}
      </div>
      <div class="band-name relative z-10 font-display text-xl font-medium leading-tight on-wash">{playlist.name.replace(/\s+mix$/i, '')}</div>
      {#if showMeta}
        <div class="relative z-10 truncate text-xs on-wash-3">{plural(playlist.track_count, 'track', 'tracks')}{refreshed ? ` · ${refreshed}` : ''}</div>
      {/if}
    </a>
    {@render playButton('bottom-3 right-3 z-20 h-10 w-10')}
  </div>
{:else}
<div class="card group relative">
  {@render kebab()}
  <a
    href={`/playlists/${playlist.id}`}
    class="group flex w-full flex-col items-start gap-2 rounded-md p-2 text-left hover:bg-surface-hover"
  >
    <div
      class="art-wrap relative aspect-square w-full overflow-hidden rounded-md
             bg-surface-hover shadow-xs transition-all duration-150
             group-hover:shadow-lg group-hover:ring-1 group-hover:ring-accent/40"
    >
      {#if playlist.cover_url}
        <Cover src={playlist.cover_url} class="group-hover:scale-105" />
      {:else}
        <div class="flex h-full w-full items-center justify-center text-text-muted">
          <span class="text-xs">No tracks yet</span>
        </div>
      {/if}
      <!-- Bottom-to-top gradient so the Fraunces title overlay below
           is legible against any cover. The server's playlist cover
           is often a 2x2 collage; the gradient mutes the collage so
           the playlist NAME becomes the dominant element. -->
      <div
        class="pointer-events-none absolute inset-0 bg-linear-to-t
               from-black/85 via-black/40 to-transparent"
      ></div>
      <!-- Title burned in at the bottom of the cover. Two lines max;
           ellipsis. Fraunces (font-display) so it reads as
           branded/curated content rather than just metadata. -->
      <div class="pointer-events-none absolute inset-x-0 bottom-0 p-3">
        <div
          class="font-display text-base font-medium leading-tight text-text-primary
                 [display:-webkit-box] [-webkit-box-orient:vertical] [-webkit-line-clamp:2] overflow-hidden"
        >{playlist.name}</div>
      </div>
      <button
        type="button"
        aria-label={`Play ${playlist.name}`}
        onclick={onPlayClick}
        disabled={starting || playlist.track_count === 0}
        class="play-overlay absolute inset-0 m-auto flex h-12 w-12 items-center justify-center rounded-full disabled:opacity-50"
      >
        <Play size={24} strokeWidth={1.5} fill="currentColor" class="ml-0.5" />
      </button>
    </div>
    <div class="w-full min-w-0">
      <div class="truncate text-xs text-text-muted">
        {plural(playlist.track_count, 'track', 'tracks')}
        {#if !isOwn}
          · by {playlist.owner_username}
        {/if}
      </div>
      {#if refreshed}
        <div class="truncate text-xs text-text-muted">{refreshed}</div>
      {/if}
    </div>
  </a>
</div>
{/if}

<style>
  /* Wide cards and bands sit on their lead cover's colour, darkened toward
     obsidian so the light text on them clears AA in both themes. */
  .wash {
    background: linear-gradient(
      100deg,
      color-mix(in srgb, var(--wash) 62%, #0e1013) 0%,
      color-mix(in srgb, var(--wash) 30%, #0e1013) 100%
    );
  }
  .on-wash { color: var(--fs-parchment); }
  /* Fainter text stays at 90% and 80%: at those strengths it still clears
     4.5:1 on the lightest wash washTone allows (shelf.test.ts checks it). */
  .on-wash-2 { color: color-mix(in srgb, var(--fs-parchment) 90%, transparent); }
  .on-wash-3 { color: color-mix(in srgb, var(--fs-parchment) 80%, transparent); }
  /* A band sizes its fan to its own height, so the covers grow with the
     band. The fan may run under the genre name; the name sits on a dark,
     translucent backing that keeps it above 4.5:1 even over a white cover
     (70% obsidian over white is about #565859, 5.7:1 against parchment). */
  .band { container-type: size; }
  .band-name {
    max-width: 85%;
    padding: 0.125rem 0.5rem;
    margin-left: -0.25rem;
    border-radius: 6px;
    background: rgb(14 16 19 / 0.7);
    backdrop-filter: blur(6px);
    text-shadow: 0 1px 2px rgb(0 0 0 / 0.6);
    overflow-wrap: anywhere;
  }
  /* The fan spans 80% of the band's width, its covers as tall as the band
     allows and overlapping to fit. The leftmost cover sits on top and each
     one to its right tucks under it. */
  .fan {
    --cover: 78cqh;
    position: absolute;
    right: 0.75rem;
    top: 50%;
    transform: translateY(-50%);
    display: flex;
  }
  .fan img {
    width: var(--cover);
    flex-shrink: 0;
    aspect-ratio: 1;
    object-fit: cover;
    border-radius: 6px;
    box-shadow: 0 6px 16px rgb(0 0 0 / 0.45);
    margin-left: calc((80cqw - var(--n) * var(--cover)) / (var(--n) - 1));
  }
  .fan img:first-child { margin-left: 0; }
  .fan img:nth-child(1) { transform: rotate(-8deg) translateY(4px); z-index: 3; }
  .fan img:nth-child(2) { transform: translateY(-4px); z-index: 2; }
  .fan img:nth-child(3) { transform: rotate(8deg) translateY(4px); z-index: 1; }
</style>
