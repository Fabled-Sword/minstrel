<script lang="ts">
  import ConfirmModal from '#lib/components/ConfirmModal.svelte';
  import Cover from '#lib/components/Cover.svelte';
  import { plural } from '#lib/utils/plural.js';
  import { pageTitle } from '#lib/branding.js';
  import { FileCheck, FileX } from 'lucide-svelte';
  import { createSuspectSourcesQuery, removeSuspectFile, setSuspectVerdict } from '#lib/api/admin.js';
  import { errMessage } from '#lib/api/errors.js';
  import { pushToast } from '#lib/stores/toast.svelte.js';
  import { relativeTime } from '#lib/utils/relativeTime.js';
  import { coverUrl } from '#lib/media/covers.js';
  import { formatDuration } from '#lib/media/duration.js';
  import ListContinuation from '#lib/components/ListContinuation.svelte';
  import type { AdminSuspectGroup, AdminSuspectTrack, SuspectVerdict } from '#lib/api/types.js';

  // Files whose names say they were ripped from a video: "(Official
  // Video)", "[Audio]", "Visualizer", a reaction.
  //
  // The duplicate resolver holds each one back from radio and the mixes, and
  // merges it away where the library has a clean copy. A marker
  // is a reason to look, not proof, so each row says what was done and offers
  // the undo: "This one is fine" lets the track back for good.

  const queryStore = createSuspectSourcesQuery();
  const query = $derived($queryStore);
  const total = $derived(query.data?.pages?.[0]?.total ?? 0);

  // The server groups each page by folder, so a folder that straddles a page
  // boundary arrives as two groups. Join them back into one.
  const groups = $derived.by(() => {
    const out: AdminSuspectGroup[] = [];
    for (const page of query.data?.pages ?? []) {
      for (const g of page.groups) {
        const last = out.at(-1);
        if (last && last.directory === g.directory) {
          out[out.length - 1] = { ...last, tracks: [...last.tracks, ...g.tracks] };
        } else {
          out.push(g);
        }
      }
    }
    return out;
  });

  // The verdict an admin just set, shown at once while the list refetches.
  let changed = $state<Record<string, SuspectVerdict>>({});
  let saving = $state<string | null>(null);

  function verdictOf(t: AdminSuspectTrack): SuspectVerdict | null {
    return changed[t.track_id] ?? t.verdict;
  }

  async function setVerdict(t: AdminSuspectTrack, verdict: SuspectVerdict) {
    saving = t.track_id;
    try {
      await setSuspectVerdict(t.track_id, verdict);
      changed[t.track_id] = verdict;
      pushToast(verdict === 'fine' ? `${t.title} is back in radio and mixes.` : `${t.title} is held back again.`);
      query.refetch();
    } catch (e: unknown) {
      pushToast(errMessage(e), 'error');
    } finally {
      saving = null;
    }
  }

  // Remove this file: the rip goes and its track waits in Needs a file for a
  // clean copy. It asks first, as the file is deleted, in the dialog the
  // Reports page uses for the same act.
  let confirmingRemove = $state<AdminSuspectTrack | null>(null);
  let removed = $state<Record<string, boolean>>({});

  async function onRemove(t: AdminSuspectTrack) {
    confirmingRemove = null;
    saving = t.track_id;
    try {
      await removeSuspectFile(t.track_id);
      removed[t.track_id] = true;
      pushToast(`Removed the file. ${t.title} waits in Needs a file for a clean copy.`);
      query.refetch();
    } catch (e: unknown) {
      pushToast(errMessage(e), 'error');
    } finally {
      saving = null;
    }
  }

  function basename(path: string): string {
    return path.slice(path.lastIndexOf('/') + 1);
  }

  // Disc and track are shown because junk numbering is the other half of
  // the symptom: Mammalz's rips were spread over discs 1 to 15.
  function position(t: AdminSuspectTrack): string {
    const parts: string[] = [];
    if (t.disc_number != null) parts.push(`disc ${t.disc_number}`);
    if (t.track_number != null) parts.push(`track ${t.track_number}`);
    return parts.join(', ');
  }
</script>

<svelte:head><title>{pageTitle('Collection · Suspect sources')}</title></svelte:head>

<div class="space-y-6">
  <header class="space-y-1">
    <div class="flex items-center gap-2">
      <h2 class="font-display text-2xl font-medium text-text-primary">Suspect sources</h2>
      {#if total > 0}
        <span
          class="inline-flex items-center rounded-full bg-accent-tint px-2 py-0.5 text-xs text-accent-fg"
          data-testid="suspect-count-pill"
        >
          {total}
        </span>
      {/if}
    </div>
    <p class="text-text-secondary">
      Tracks whose file name reads like a video title rather than an album track,
      such as "(Official Video)", "[Audio]" or "Visualizer". These usually came from
      a video site, and can be the wrong audio: a live take, a music-video edit, or
      something else entirely. Each one is kept out of radio and the mixes, though it still
      plays when you choose it, and it is merged away where the library has a clean copy of the
      same song. If one is fine, say so and it goes back in. If it is not, remove the file: the
      track waits in Needs a file until a clean copy is in the library.
    </p>
  </header>

  {#if query.isPending}
    <p class="text-text-secondary">Reading file names…</p>
  {:else if query.isError && !query.isFetchNextPageError}
    <p class="text-sm text-error-fg">
      Couldn't load the suspect sources.
      <button type="button" class="underline hover:no-underline" onclick={() => query.refetch()}>Try again</button>
    </p>
  {:else if groups.length === 0}
    <div class="rounded-lg border border-border bg-surface p-6 text-center">
      <FileCheck size={28} strokeWidth={1} class="mx-auto text-text-muted" />
      <p class="mt-3 text-text-primary">No file names look like video rips.</p>
      <p class="mt-1 text-sm text-text-secondary">
        A track lands here when its file name carries a video-title marker, such as
        "Official Video", "Lyric Video", "[Audio]" or "MV".
      </p>
    </div>
  {:else}
    <ul class="space-y-4">
      {#each groups as group (group.directory)}
        <li class="overflow-hidden rounded-lg border border-border bg-surface">
          <div class="flex items-baseline justify-between gap-4 border-b border-border px-4 py-3">
            <h3 class="truncate font-mono text-sm text-text-primary" title={group.directory}>
              {group.directory}
            </h3>
            <span class="shrink-0 text-xs text-text-secondary">
              {plural(group.tracks.length, 'track', 'tracks')}
            </span>
          </div>

          <ul class="divide-y divide-border">
            {#each group.tracks as t (t.track_id)}
              <li class="flex items-center gap-3 px-4 py-2" data-testid="suspect-track-row">
                <div class="h-10 w-10 shrink-0 overflow-hidden rounded" aria-hidden="true">
            <Cover src={t.album_id ? coverUrl(t.album_id) : undefined} fallback="track" />
          </div>

                <div class="min-w-0 flex-1 space-y-0.5">
                  <div class="truncate text-sm text-text-primary">{t.title}</div>
                  <div class="truncate text-xs text-text-secondary">
                    {t.artist_name} ·
                    <a href="/albums/{t.album_id}" class="hover:text-text-primary hover:underline"
                      >{t.album_title}</a
                    >{#if position(t)}<span class="text-text-muted"> · {position(t)}</span>{/if}
                  </div>
                  <!-- The file name is the evidence; the markers are read from it. -->
                  <div class="truncate font-mono text-xs text-text-muted" title={t.file_path}>
                    {basename(t.file_path)}
                  </div>
                </div>

                <div class="hidden shrink-0 flex-wrap justify-end gap-1 sm:flex">
                  {#each t.markers as m (m)}
                    <span
                      class="rounded-full border border-border px-2 py-0.5 text-xs text-text-secondary"
                      data-testid="suspect-marker">{m}</span
                    >
                  {/each}
                </div>
                <span class="shrink-0 text-xs text-text-muted">{formatDuration(t.duration_sec)}</span>
                {#if verdictOf(t) === 'suspect'}
                  <div class="flex shrink-0 flex-col items-end gap-1">
                    <span class="text-xs text-text-secondary" data-testid="suspect-verdict">
                      Held back{#if t.verdict_at && !changed[t.track_id]}&nbsp;{relativeTime(t.verdict_at)}{/if}
                    </span>
                    <button
                      type="button"
                      onclick={() => setVerdict(t, 'fine')}
                      disabled={saving === t.track_id}
                      class="rounded-md border border-border px-2.5 py-1 text-xs text-text-secondary hover:bg-surface-hover hover:text-text-primary disabled:opacity-50"
                    >
                      This one is fine
                    </button>
                  </div>
                {:else if verdictOf(t) === 'fine'}
                  <div class="flex shrink-0 flex-col items-end gap-1">
                    <span class="text-xs text-text-secondary" data-testid="suspect-verdict">Marked fine</span>
                    <button
                      type="button"
                      onclick={() => setVerdict(t, 'suspect')}
                      disabled={saving === t.track_id}
                      class="rounded-md px-2.5 py-1 text-xs text-text-muted hover:bg-surface-hover hover:text-text-primary disabled:opacity-50"
                    >
                      Hold back again
                    </button>
                  </div>
                {/if}
                {#if verdictOf(t) !== 'fine' && !removed[t.track_id]}
                  <button
                    type="button"
                    onclick={() => (confirmingRemove = t)}
                    disabled={saving === t.track_id}
                    aria-label={`Remove the file of ${t.title}`}
                    class="shrink-0 rounded-md border border-border px-2.5 py-1 text-xs text-text-secondary hover:bg-surface-hover hover:text-text-primary disabled:opacity-50"
                  >
                    Remove this file
                  </button>
                {/if}
              </li>
            {/each}
          </ul>
        </li>
      {/each}
    </ul>

    <ListContinuation
      hasMore={!!query.hasNextPage}
      loading={query.isFetchingNextPage}
      failed={query.isFetchNextPageError}
      onMore={() => query.fetchNextPage()}
    />
  {/if}
</div>

<ConfirmModal
  title="Remove the file?"
  open={confirmingRemove !== null}
  confirmLabel="Remove the file"
  confirmAriaLabel={confirmingRemove ? `Confirm remove the file of ${confirmingRemove.title}` : undefined}
  icon={FileX}
  onCancel={() => (confirmingRemove = null)}
  onConfirm={() => onRemove(confirmingRemove!)}
>
  {#if confirmingRemove}
    Delete the file of <em class="font-medium text-text-primary">{confirmingRemove.title}</em> and keep the track.
    It waits in Needs a file, with its likes and plays, and takes over a clean copy when one is in the library.
  {/if}
</ConfirmModal>
