<script lang="ts">
  import { canSkipPrev, canSkipNext, repeatLabel, volumeIcon, inputNumber } from '#lib/player/controls.js';
  import {
    ArrowLeft, SkipBack, SkipForward, Play, Pause, Loader2,
    Shuffle, Repeat, Repeat1,
    ListMusic
  } from '@lucide/svelte';
  import { goto } from '$app/navigation';
  import {
    player,
    togglePlay, skipNext, skipPrev, seekTo, setVolume,
    toggleShuffle, cycleRepeat,
    toggleQueueDrawer
  } from '#lib/player/store.svelte.js';
  import { formatDuration } from '#lib/media/duration.js';
  import { coverUrl } from '#lib/media/covers.js';
  import Cover from '#lib/components/Cover.svelte';
  import { dominantColorFromUrl, rgbToCssString } from '#lib/media/dominantColor.js';
  import { useSmoothPosition } from '#lib/player/smoothPosition.svelte.js';
  import LikeButton from '#lib/components/LikeButton.svelte';
  import TrackMenu from '#lib/components/TrackMenu.svelte';
  import QueueList from '#lib/components/QueueList.svelte';
  import { pageTitle } from '#lib/branding.js';

  const current = $derived(player.current);

  // Per-frame interpolated playhead so the scrubber thumb glides
  // smoothly between server ticks. Shares the helper with PlayerBar.
  const smoothed = useSmoothPosition();

  const skipPrevDisabled = $derived(!canSkipPrev(player));
  const skipNextDisabled = $derived(!canSkipNext(player));
  const repeatText = $derived(repeatLabel(player.repeat));
  const VolumeIcon = $derived(volumeIcon(player.volume));

  // The backdrop takes the cover's dominant colour, as Android's Now
  // Playing does. The colour is held until the next cover's
  // resolves, so a track change fades old to new rather than dipping to
  // the plain background between them; a track with no cover clears it.
  let tint = $state('transparent');
  $effect(() => {
    const albumId = current?.album_id;
    if (!albumId) {
      tint = 'transparent';
      return;
    }
    dominantColorFromUrl(coverUrl(albumId)).then((rgb) => {
      if (rgb && current?.album_id === albumId) tint = rgbToCssString(rgb);
    });
  });

  const onSeekInput = (e: Event) => seekTo(inputNumber(e));
  const onVolumeInput = (e: Event) => setVolume(inputNumber(e));
  function goBack() {
    // Most users land here from the PlayerBar — history.back() returns
    // them to whatever surface they were on. If there's nothing to go
    // back to (deep link), fall through to Home.
    if (window.history.length > 1) {
      window.history.back();
    } else {
      goto('/');
    }
  }
</script>

<svelte:head><title>{pageTitle(current ? `${current.title} · ${current.artist_name}` : 'Now playing')}</title></svelte:head>

<div class="relative isolate flex h-screen flex-col bg-background text-text-primary">
  <!-- Android's gradient (NowPlayingScreen.dominantGradient): the cover's
       colour at 55% at the top, 18% at 45% down, then the page. Drawn as a
       background colour under a mask so the colour itself can fade between
       tracks over 600ms, as Android's tween does. -->
  <div
    aria-hidden="true"
    data-testid="now-playing-tint"
    class="pointer-events-none absolute inset-0 -z-10 transition-colors duration-[600ms] motion-reduce:transition-none"
    style="background-color: {tint}; mask-image: linear-gradient(to bottom, rgb(0 0 0 / 0.55) 0%, rgb(0 0 0 / 0.18) 45%, transparent 100%);"
  ></div>
  <header class="flex items-center px-4 py-3">
    <button
      type="button"
      onclick={goBack}
      aria-label="Back"
      class="flex items-center justify-center min-h-[44px] min-w-[44px] rounded
             text-text-secondary hover:text-text-primary
             focus-visible:ring-2 focus-visible:ring-accent"
    >
      <ArrowLeft size={22} strokeWidth={1.5} />
    </button>
    <div class="ml-2 text-xs uppercase tracking-wide text-text-secondary">Now playing</div>
    <!-- Full-screen Now Playing carries the same kebab as Android's
         NowPlayingScreen (hideQueueActions — the menu's track IS the one
         playing), so Start radio / Add to playlist / Hide etc. are reachable
         here, not just from the mini-player bar. -->
    {#if current}
      <div class="ml-auto">
        <TrackMenu track={current} hideQueueActions />
      </div>
    {/if}
  </header>

  {#if !current}
    <div class="flex flex-1 items-center justify-center px-4 text-center">
      <p class="text-text-secondary">
        Nothing playing yet. Pick something from
        <a href="/" class="text-text-primary underline">Home</a>
        or
        <a href="/library" class="text-text-primary underline">your Library</a>.
      </p>
    </div>
  {:else}
    <!-- At lg+ the player splits into two panes: the focus column on
         the left and a permanent Queue panel on the right. Below lg
         the queue stays in the slide-in QueueDrawer (toggle button in
         the bottom row). Wide-screen viewers get queue context without
         opening a drawer; mobile keeps the focused single-column flow. -->
    <main class="flex flex-1 overflow-hidden">
      <section class="flex flex-1 flex-col items-center justify-center px-4 pb-6 overflow-y-auto">
      <!-- The column is as wide as the cover, and the cover as big as the
           screen allows: the window's height less what the title and
           controls beneath it need (26rem), never under 16rem, never over
           52rem, never wider than the pane. -->
      <div
        class="flex flex-col items-center gap-6"
        style="width: min(100%, max(16rem, calc(100dvh - 26rem)), 52rem);"
        data-testid="now-playing-column"
      >
      <div class="aspect-square w-full overflow-hidden rounded-lg bg-surface-hover shadow-lg">
        <Cover src={coverUrl(current.album_id)} />
      </div>

      <div class="w-full text-center">
        <h1 class="font-display text-2xl font-medium leading-tight lg:text-3xl">
          {current.title}
        </h1>
        <p class="mt-1 text-sm lg:text-base">
          <a
            href={`/artists/${current.artist_id}`}
            class="text-text-secondary hover:text-text-primary hover:underline"
          >
            {current.artist_name}
          </a>
          {#if current.album_title}
            <span class="text-text-secondary"> · </span>
            <a
              href={`/albums/${current.album_id}`}
              class="text-text-secondary hover:text-text-primary hover:underline"
            >
              {current.album_title}
            </a>
          {/if}
        </p>
      </div>

      <div class="w-full">
        <input
          type="range"
          min="0"
          max={player.duration || 0}
          step="0.1"
          value={smoothed.value}
          oninput={onSeekInput}
          aria-label="Seek"
          class="w-full accent-accent"
        />
        <div class="mt-1 flex justify-between text-xs text-text-secondary tabular-nums">
          <span>{formatDuration(smoothed.value)}</span>
          <span>{formatDuration(player.duration)}</span>
        </div>
      </div>

      <div class="flex items-center gap-2">
        <button
          type="button"
          onclick={toggleShuffle}
          aria-label="Shuffle"
          aria-pressed={player.shuffle}
          class="flex items-center justify-center min-h-[44px] min-w-[44px] rounded
                 {player.shuffle ? 'text-accent-fg' : 'text-text-secondary hover:text-text-primary'}
                 focus-visible:ring-2 focus-visible:ring-accent"
        >
          <Shuffle size={20} strokeWidth={1.5} />
        </button>

        <button
          type="button"
          onclick={skipPrev}
          disabled={skipPrevDisabled}
          aria-label="Previous"
          class="flex items-center justify-center min-h-[44px] min-w-[44px] rounded
                 text-text-primary disabled:text-text-secondary disabled:cursor-not-allowed
                 focus-visible:ring-2 focus-visible:ring-accent"
        >
          <SkipBack size={26} strokeWidth={1.5} />
        </button>

        <button
          type="button"
          onclick={togglePlay}
          aria-label={player.state === 'playing' ? 'Pause' : 'Play'}
          class="flex items-center justify-center min-h-[56px] min-w-[56px] rounded-full
                 bg-text-primary text-background
                 focus-visible:ring-2 focus-visible:ring-accent"
        >
          {#if player.state === 'loading'}
            <Loader2 size={28} strokeWidth={2} class="animate-spin" />
          {:else if player.state === 'playing'}
            <Pause size={28} strokeWidth={2} />
          {:else}
            <Play size={28} strokeWidth={2} />
          {/if}
        </button>

        <button
          type="button"
          onclick={skipNext}
          disabled={skipNextDisabled}
          aria-label="Next"
          class="flex items-center justify-center min-h-[44px] min-w-[44px] rounded
                 text-text-primary disabled:text-text-secondary disabled:cursor-not-allowed
                 focus-visible:ring-2 focus-visible:ring-accent"
        >
          <SkipForward size={26} strokeWidth={1.5} />
        </button>

        <button
          type="button"
          onclick={cycleRepeat}
          aria-label={repeatText}
          aria-pressed={player.repeat !== 'off'}
          class="flex items-center justify-center min-h-[44px] min-w-[44px] rounded
                 {player.repeat !== 'off' ? 'text-accent-fg' : 'text-text-secondary hover:text-text-primary'}
                 focus-visible:ring-2 focus-visible:ring-accent"
        >
          {#if player.repeat === 'one'}
            <Repeat1 size={20} strokeWidth={1.5} />
          {:else}
            <Repeat size={20} strokeWidth={1.5} />
          {/if}
        </button>
      </div>

      <div class="flex w-full items-center justify-between gap-4">
        <div class="flex items-center gap-2">
          <LikeButton entityType="track" entityId={current.id} />
        </div>

        <div class="flex flex-1 items-center gap-2 px-4">
          <VolumeIcon size={18} strokeWidth={1.5} class="text-text-secondary" />
          <input
            type="range"
            min="0"
            max="1"
            step="0.01"
            value={player.volume}
            oninput={onVolumeInput}
            aria-label="Volume"
            class="flex-1 accent-accent"
          />
        </div>

        <button
          type="button"
          onclick={toggleQueueDrawer}
          aria-label="Open queue"
          class="flex items-center gap-1.5 rounded px-3 py-2 min-h-[44px]
                 text-text-secondary hover:text-text-primary
                 focus-visible:ring-2 focus-visible:ring-accent
                 lg:hidden"
        >
          <ListMusic size={20} strokeWidth={1.5} />
          <span class="text-sm tabular-nums">{player.queue.length}</span>
        </button>
      </div>
      </div>
      </section>
      <aside
        aria-label="Queue"
        class="hidden lg:flex w-96 xl:w-md flex-col border-l border-border bg-surface"
      >
        <QueueList />
      </aside>
    </main>
  {/if}
</div>
