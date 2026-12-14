<script lang="ts">
  import { copyText } from '#lib/utils/clipboard.js';
  import Cover from '#lib/components/Cover.svelte';
  import { plural } from '#lib/utils/plural.js';
  import { pageTitle } from '#lib/branding.js';
  import { Copy, Download, FolderX, Trash2 } from '@lucide/svelte';
  import ConfirmModal from '#lib/components/ConfirmModal.svelte';
  import { createMissingFilesQuery, forgetMissingTracks, MISSING_FILES_CSV_URL } from '#lib/api/admin.js';
  import { errMessage } from '#lib/api/errors.js';
  import { pushToast } from '#lib/stores/toast.svelte.js';
  import { relativeTime } from '#lib/utils/relativeTime.js';
  import { formatDuration } from '#lib/media/duration.js';
  import { coverUrl } from '#lib/media/covers.js';
  import type { AdminMissingGroup, AdminMissingTrack } from '#lib/api/types.js';

  // Tracks waiting for a file, by folder: removed from one of the Collection's
  // queues, or gone from disk. Each keeps its row, its play history and its
  // likes. A good copy that lands in the library takes the track over: the
  // scanner adopts a file that comes back under a new name, and folds a new
  // track into the waiting one: the same album and title, or the same artist
  // and title at the same length on another edition. Forget is the only thing
  // here that deletes a track, and it asks first.

  const PAGE_SIZE = 50;

  let offset = $state(0);

  // $derived so paging re-creates the query with a new key — same shape the
  // playback-errors page uses for its tab state.
  const query = createMissingFilesQuery(() => offset, () => PAGE_SIZE);
  const groups = $derived((query.data?.groups ?? []) as AdminMissingGroup[]);
  const total = $derived(query.data?.total ?? 0);
  const shown = $derived(groups.reduce((n, g) => n + g.tracks.length, 0));
  const hasMore = $derived(offset + shown < total);

  // Why a track waits, in a line.
  function why(t: AdminMissingTrack): string {
    const by = t.removed_by ? ` by ${t.removed_by}` : '';
    switch (t.removed_for) {
      case 'report':
        return `File removed from a report${by}`;
      case 'duplicate':
        return `File removed as a duplicate${by}`;
      case 'suspect':
        return `File removed as a suspect source${by}`;
      default:
        return 'File went missing from disk';
    }
  }

  // Forget: one track, or a whole folder's. The tracks go for good, so it
  // asks first and names what goes.
  type Forgetting = { label: string; ids: string[] };
  let forgetting = $state<Forgetting | null>(null);
  let busy = $state(false);

  async function confirmForget(f: Forgetting) {
    busy = true;
    try {
      const { forgotten } = await forgetMissingTracks(f.ids);
      pushToast(`Forgot ${plural(forgotten, 'track', 'tracks')}`);
    } catch (e) {
      pushToast(`Couldn't forget it: ${errMessage(e)}`, 'error');
    } finally {
      busy = false;
      forgetting = null;
    }
    query.refetch();
  }

  // Copy list puts the whole list on the clipboard, in the export's columns,
  // for pasting into whatever finds music.
  async function copyList() {
    try {
      const res = await fetch(MISSING_FILES_CSV_URL, { credentials: 'same-origin', signal: AbortSignal.timeout(15_000) });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      if (!(await copyText(await res.text()))) throw new Error('this browser refused to copy');
      pushToast(`Copied ${plural(total, 'track', 'tracks')}`);
    } catch (e) {
      pushToast(`Couldn't copy the list: ${errMessage(e)}`, 'error');
    }
  }
</script>

<svelte:head><title>{pageTitle('Collection · Needs a file')}</title></svelte:head>

<div class="space-y-6">
  <header class="space-y-1">
    <div class="flex flex-wrap items-center gap-2">
      <h2 class="font-display text-2xl font-medium text-text-primary">Needs a file</h2>
      {#if total > 0}
        <span
          class="inline-flex items-center rounded-full bg-accent-tint px-2 py-0.5 text-xs text-accent-fg"
          data-testid="missing-count-pill"
        >
          {total}
        </span>
        <div class="ml-auto flex gap-2">
          <a
            href={MISSING_FILES_CSV_URL}
            download
            class="inline-flex items-center gap-1 rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:bg-surface-hover hover:text-text-primary"
          >
            <Download size={14} strokeWidth={1.5} /> Export CSV
          </a>
          <button
            type="button"
            onclick={copyList}
            class="inline-flex items-center gap-1 rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:bg-surface-hover hover:text-text-primary"
          >
            <Copy size={14} strokeWidth={1.5} /> Copy list
          </button>
        </div>
      {/if}
    </div>
    <p class="text-text-secondary">
      Tracks without a file to play: removed from Reports, Duplicates or Suspect sources, or gone
      from disk. Each keeps its play history and likes, and is not offered anywhere until a good
      copy is in the library folder, which it then takes over. Export the list to find them.
    </p>
  </header>

  {#if query.isPending}
    <p class="text-text-secondary">Reading the list…</p>
  {:else if query.isError}
    <p class="text-sm text-error-fg">
      Couldn't load the list.
      <button type="button" class="underline hover:no-underline" onclick={() => query.refetch()}>Try again</button>
    </p>
  {:else if groups.length === 0}
    <!-- Empty state explains the feature, not just the emptiness: an operator
         who has never seen this page shouldn't have to guess what would put a
         row here or what takes it away. -->
    <div class="rounded-lg border border-border bg-surface p-6 text-center">
      <FolderX size={28} strokeWidth={1} class="mx-auto text-text-muted" />
      <p class="mt-3 text-text-primary">Every track has its file.</p>
      <p class="mt-1 text-sm text-text-secondary">
        A track lands here when its file is removed from one of the Collection's queues, or when a
        library scan can't find its file. It leaves on its own when a good copy is in the library,
        or when you forget it.
      </p>
    </div>
  {:else}
    <ul class="space-y-4">
      {#each groups as group (group.directory)}
        <li class="overflow-hidden rounded-lg border border-border bg-surface">
          <!-- The folder is the unit of decision. Three reorganised albums are
               three things to think about, not forty. -->
          <div class="flex items-center justify-between gap-4 border-b border-border px-4 py-3">
            <h3 class="min-w-0 truncate font-mono text-sm text-text-primary" title={group.directory}>
              {group.directory}
            </h3>
            <div class="flex shrink-0 items-center gap-3">
              <span class="text-xs text-text-secondary">
                {plural(group.tracks.length, 'track', 'tracks')} · {relativeTime(group.missing_since)}
              </span>
              {#if group.tracks.length > 1}
                <button
                  type="button"
                  aria-label={`Forget the ${group.tracks.length} tracks in ${group.directory}`}
                  onclick={() =>
                    (forgetting = {
                      label: `the ${group.tracks.length} tracks in ${group.directory}`,
                      ids: group.tracks.map((t) => t.track_id)
                    })}
                  class="rounded-md px-2 py-1 text-xs text-text-muted hover:bg-surface-hover hover:text-text-primary"
                >
                  Forget all
                </button>
              {/if}
            </div>
          </div>

          <ul class="divide-y divide-border">
            {#each group.tracks as t (t.track_id)}
              <li class="flex items-center gap-3 px-4 py-2" data-testid="missing-track-row">
                <div class="h-10 w-10 shrink-0 overflow-hidden rounded" aria-hidden="true">
            <Cover src={t.album_id ? coverUrl(t.album_id) : undefined} fallback="track" />
          </div>

                <div class="min-w-0 flex-1">
                  <div class="truncate text-sm text-text-primary">{t.title}</div>
                  <div class="truncate text-xs text-text-secondary">
                    {t.artist_name} · {t.album_title}
                  </div>
                  <div class="truncate text-xs text-text-muted" data-testid="missing-track-why">
                    {why(t)} · {relativeTime(t.missing_since)}
                  </div>
                </div>

                <!-- Last played is the deciding fact: a file gone six months
                     that nobody ever played is not the same problem as one
                     played two hundred times last week. -->
                <span class="hidden shrink-0 text-xs text-text-muted sm:inline">
                  {#if t.last_played_at}
                    last played {relativeTime(t.last_played_at)}
                  {:else}
                    never played
                  {/if}
                </span>
                <span class="shrink-0 text-xs text-text-muted" data-testid="missing-track-length">{formatDuration(t.duration_sec)}</span>
                <button
                  type="button"
                  aria-label={`Forget ${t.title}`}
                  onclick={() => (forgetting = { label: `“${t.title}”`, ids: [t.track_id] })}
                  class="shrink-0 rounded-md px-2 py-1 text-xs text-text-muted hover:bg-surface-hover hover:text-text-primary"
                >
                  Forget
                </button>
              </li>
            {/each}
          </ul>
        </li>
      {/each}
    </ul>

    {#if hasMore || offset > 0}
      <nav class="flex items-center justify-between" aria-label="Needs a file pages">
        <button
          type="button"
          class="rounded border border-border px-3 py-1.5 text-sm text-text-primary
                 hover:bg-surface-hover focus-visible:outline-solid focus-visible:outline-2
                 focus-visible:outline-accent disabled:cursor-not-allowed disabled:opacity-40"
          disabled={offset === 0}
          onclick={() => (offset = Math.max(0, offset - PAGE_SIZE))}
        >
          Previous
        </button>
        <span class="text-xs text-text-secondary">
          {offset + 1}–{offset + shown} of {total}
        </span>
        <button
          type="button"
          class="rounded border border-border px-3 py-1.5 text-sm text-text-primary
                 hover:bg-surface-hover focus-visible:outline-solid focus-visible:outline-2
                 focus-visible:outline-accent disabled:cursor-not-allowed disabled:opacity-40"
          disabled={!hasMore}
          onclick={() => (offset += PAGE_SIZE)}
        >
          Next
        </button>
      </nav>
    {/if}
  {/if}
</div>

<ConfirmModal
  title="Forget for good?"
  open={forgetting !== null}
  confirmLabel="Forget"
  confirmAriaLabel="Confirm forget"
  icon={Trash2}
  busy={busy}
  onCancel={() => (forgetting = null)}
  onConfirm={() => confirmForget(forgetting!)}
>
  {#if forgetting}
    Forget {forgetting.label}, with their likes, plays and playlist places. A copy added later
    comes in as a new track.
  {/if}
</ConfirmModal>
