<script lang="ts">
  import Cover from '#lib/components/Cover.svelte';
  import { plural } from '#lib/utils/plural.js';
  import { pageTitle } from '#lib/branding.js';
  import { CheckCircle2, Trash2, Play, Copy, ChevronRight, FileX } from 'lucide-svelte';
  import { useQueryClient } from '@tanstack/svelte-query';
  import RowActionsMenu, { type RowAction } from '#lib/components/RowActionsMenu.svelte';
  import TabStrip from '#lib/components/TabStrip.svelte';
  import ConfirmModal from '#lib/components/ConfirmModal.svelte';
  import {
    createAdminQuarantineQuery,
    createAdminPlaybackErrorsQuery,
    createQuarantineActionsQuery,
    resolveQuarantine,
    resolvePlaybackError,
    removeQuarantineFile,
    deleteQuarantineFile
  } from '#lib/api/admin.js';
  import { qk } from '#lib/api/queries.js';
  import { errMessage } from '#lib/api/errors.js';
  import { pushToast } from '#lib/stores/toast.svelte.js';
  import { playRadio } from '#lib/player/store.svelte.js';
  import { coverUrl } from '#lib/media/covers.js';
  import { relativeTime } from '#lib/utils/relativeTime.js';
  import {
    ERROR_LABELS,
    REASON_LABELS,
    errorCounts,
    mergeHandled,
    mergeReports,
    type ReportRow
  } from '#lib/admin/reports.js';
  import type { QuarantineReason } from '#lib/api/types.js';

  // Admin › Reports: every broken track in one queue, whether a
  // listener flagged it or it failed to play on a client, one row per track
  // with one set of actions, so the delete path and the count agree with the
  // rail.

  const client = useQueryClient();

  let view = $state<'open' | 'handled'>('open');

  const flaggedStore = createAdminQuarantineQuery();
  const flagged = $derived($flaggedStore);
  const errorsStore = createAdminPlaybackErrorsQuery(false);
  const errors = $derived($errorsStore);
  const rows = $derived(mergeReports(flagged.data ?? [], errors.data ?? []));
  const loading = $derived(flagged.isPending || errors.isPending);
  const failed = $derived(flagged.isError || errors.isError);

  // The Handled view loads only when it is opened.
  const actionsStore = $derived(view === 'handled' ? createQuarantineActionsQuery(50) : null);
  const resolvedStore = $derived(view === 'handled' ? createAdminPlaybackErrorsQuery(true) : null);
  const actions = $derived(actionsStore ? $actionsStore : null);
  const resolved = $derived(resolvedStore ? $resolvedStore : null);
  const handled = $derived(mergeHandled(actions?.data ?? [], resolved?.data ?? []));

  let expanded = $state<Record<string, boolean>>({});

  async function refresh() {
    await Promise.all([
      client.invalidateQueries({ queryKey: qk.adminQuarantine() }),
      client.invalidateQueries({ queryKey: ['adminPlaybackErrors'] }),
      client.invalidateQueries({ queryKey: ['adminQuarantineActions'] }),
      client.invalidateQueries({ queryKey: qk.adminSummary() })
    ]);
  }

  // Resolve clears the listeners' reports and marks the playback errors
  // fixed: the track was looked at and is fine.
  async function onResolve(r: ReportRow) {
    try {
      if (r.reports.length > 0) await resolveQuarantine(r.track_id);
      for (const e of r.errors) await resolvePlaybackError(e.id, 'fixed');
      pushToast(`Resolved "${r.title}"`);
    } catch (e) {
      pushToast(`Couldn't resolve "${r.title}": ${errMessage(e)}`, 'error');
    }
    await refresh();
  }

  // Copies what an operator needs to find the file and the failure.
  async function onCopy(r: ReportRow) {
    const payload = {
      track_id: r.track_id,
      title: r.title,
      artist: r.artist,
      album: r.album,
      file_path: r.file_path,
      reports: r.reports.map((x) => ({ by: x.username, reason: x.reason, notes: x.notes, at: x.created_at })),
      playback_errors: r.errors.map((x) => ({
        by: x.username,
        kind: x.kind,
        detail: x.detail,
        client: x.client_id,
        at: x.occurred_at
      }))
    };
    try {
      await navigator.clipboard.writeText(JSON.stringify(payload, null, 2));
      pushToast('Copied the details');
    } catch (e) {
      pushToast(`Copy failed: ${errMessage(e)}`, 'error');
    }
  }

  async function onPlay(r: ReportRow) {
    try {
      await playRadio(r.track_id);
    } catch {
      // Play is a convenience for listening before deciding; a failure here
      // is what the report is about already.
    }
  }

  // Remove the file: the bad file goes and the track waits in Needs a file,
  // with its likes and plays, until a good copy is in the library. Its
  // reports and playback errors are settled with it.
  let removeFileId = $state<string | null>(null);
  const removeFileRow = $derived(removeFileId ? (rows.find((r) => r.track_id === removeFileId) ?? null) : null);

  async function confirmRemoveFile(r: ReportRow) {
    removeFileId = null;
    try {
      await removeQuarantineFile(r.track_id);
      pushToast(`Removed the file. "${r.title}" waits in Needs a file for a good copy.`);
    } catch (e) {
      pushToast(`Couldn't remove the file: ${errMessage(e)}`, 'error');
    }
    await Promise.all([refresh(), client.invalidateQueries({ queryKey: ['adminMissingFiles'] })]);
  }

  // Remove from library: the track and its file go, and its reports and
  // playback errors go with the track row (ON DELETE CASCADE), with every
  // like, play and playlist place.
  let deleteFileId = $state<string | null>(null);
  const deleteFileRow = $derived(deleteFileId ? (rows.find((r) => r.track_id === deleteFileId) ?? null) : null);

  async function confirmDeleteFile(r: ReportRow) {
    deleteFileId = null;
    try {
      await deleteQuarantineFile(r.track_id);
      pushToast(`Removed "${r.title}" from the library`);
    } catch (e) {
      pushToast(`Couldn't remove it: ${errMessage(e)}`, 'error');
    }
    await refresh();
  }

  function actionsFor(r: ReportRow): { primary: RowAction; secondary: RowAction[] } {
    return {
      primary: { icon: CheckCircle2, label: 'Resolve', ariaLabel: `Resolve ${r.title}`, onclick: () => onResolve(r) },
      secondary: [
        { icon: Play, label: 'Play', ariaLabel: `Play ${r.title}`, onclick: () => onPlay(r) },
        { icon: Copy, label: 'Copy details', ariaLabel: `Copy details for ${r.title}`, onclick: () => onCopy(r) },
        {
          icon: FileX,
          label: 'Remove the file',
          ariaLabel: `Remove the file for ${r.title}`,
          onclick: () => (removeFileId = r.track_id)
        },
        {
          icon: Trash2,
          label: 'Remove from library',
          ariaLabel: `Remove ${r.title} from the library`,
          danger: true,
          onclick: () => (deleteFileId = r.track_id)
        }
      ]
    };
  }

</script>

<svelte:head><title>{pageTitle('Collection · Reports')}</title></svelte:head>

<div class="space-y-4">
  <header class="space-y-1">
    <h2 class="font-display text-xl font-medium text-text-primary">Reports</h2>
    <p class="text-sm text-text-secondary">Tracks a listener flagged, or that failed to play.</p>
  </header>

  <TabStrip
    ariaLabel="Reports view"
    bind:value={view}
    items={[
      { id: 'open', label: 'Open' },
      { id: 'handled', label: 'Handled' }
    ]}
  />

  {#if view === 'open'}
    {#if loading}
      <p class="text-sm text-text-secondary">Reading the reports…</p>
    {:else if failed}
      <p class="text-sm text-error-fg" data-testid="reports-error">
        Couldn't load the reports.
        <button type="button" class="underline hover:no-underline" onclick={() => { flagged.refetch(); errors.refetch(); }}>Try again</button>
      </p>
    {:else if rows.length === 0}
      <p class="text-sm text-text-secondary" data-testid="reports-empty">No reports. Nothing is waiting on you here.</p>
    {:else}
      <p class="text-sm text-text-primary" data-testid="reports-verdict">
        {plural(rows.length, 'track needs', 'tracks need')} a look.
      </p>
      <ul class="divide-y divide-border rounded-lg border border-border bg-surface">
        {#each rows as r (r.track_id)}
          {@const a = actionsFor(r)}
          {@const open = !!expanded[r.track_id]}
          <li class="flex items-start gap-4 p-3" data-testid="report-row">
            <div class="h-12 w-12 shrink-0 overflow-hidden rounded-md" aria-hidden="true">
            <Cover src={r.album_id ? coverUrl(r.album_id) : undefined} fallback="track" />
          </div>
            <div class="min-w-0 flex-1 space-y-1">
              <div class="truncate text-sm font-medium text-text-primary">{r.title}</div>
              <div class="truncate text-xs text-text-secondary">
                {r.artist} · {r.album} · latest {relativeTime(r.latest)}
              </div>
              <div class="flex flex-wrap gap-1.5" data-testid="report-kinds">
                {#each Object.entries(r.reason_counts) as [reason, n] (reason)}
                  <span class="pill">{n}× {REASON_LABELS[reason as QuarantineReason] ?? reason}</span>
                {/each}
                {#each errorCounts(r) as [kind, n] (kind)}
                  <span class="pill pill-error">{n}× {ERROR_LABELS[kind] ?? kind}</span>
                {/each}
              </div>
              <button
                type="button"
                class="inline-flex items-center gap-1 text-xs text-text-secondary hover:text-text-primary"
                aria-expanded={open}
                onclick={() => (expanded[r.track_id] = !open)}
              >
                <ChevronRight size={12} strokeWidth={1.5} class="transition-transform {open ? 'rotate-90' : ''}" />
                {open ? 'Hide details' : 'Details'}
              </button>
              {#if open}
                <ul class="space-y-1 rounded-md border border-border bg-background p-2 text-xs text-text-secondary" data-testid="report-details">
                  {#each r.reports as rep, i (rep.user_id + i)}
                    <li>
                      <span class="text-text-primary">{rep.username}</span> flagged it ·
                      {REASON_LABELS[rep.reason] ?? rep.reason}{#if rep.notes}{' · '}<span class="italic">{rep.notes}</span>{/if}
                      · {relativeTime(rep.created_at)}
                    </li>
                  {/each}
                  {#each r.errors as e (e.id)}
                    <li>
                      Failed to play for <span class="text-text-primary">{e.username}</span> ·
                      {ERROR_LABELS[e.kind] ?? e.kind}{#if e.detail}{` · ${e.detail}`}{/if} · {relativeTime(e.occurred_at)}
                    </li>
                  {/each}
                  {#if r.file_path}
                    <li class="truncate font-mono text-text-muted" title={r.file_path}>{r.file_path}</li>
                  {/if}
                </ul>
              {/if}
            </div>
            <RowActionsMenu primary={a.primary} secondary={a.secondary} />
          </li>
        {/each}
      </ul>
    {/if}
  {:else if actions?.isPending || resolved?.isPending}
    <p class="text-sm text-text-secondary">Reading what was done…</p>
  {:else if actions?.isError || resolved?.isError}
    <p class="text-sm text-error-fg">
      Couldn't load what was done.
      <button type="button" class="underline hover:no-underline" onclick={() => { actions?.refetch(); resolved?.refetch(); }}>Try again</button>
    </p>
  {:else if handled.length === 0}
    <p class="text-sm text-text-secondary">Nothing has been handled yet.</p>
  {:else}
    <ul class="divide-y divide-border rounded-lg border border-border bg-surface" data-testid="handled">
      {#each handled as h (h.key)}
        <li class="flex flex-wrap items-baseline gap-x-3 gap-y-0.5 px-4 py-2.5 text-sm">
          <span class="text-text-primary">{h.title}</span>
          <span class="text-xs text-text-secondary">{h.artist}</span>
          <span class="ml-auto text-xs text-text-secondary">{h.what} · {relativeTime(h.at)}</span>
        </li>
      {/each}
    </ul>
  {/if}
</div>

<ConfirmModal
  title="Remove the file?"
  open={removeFileRow !== null}
  confirmLabel="Remove the file"
  confirmAriaLabel="Confirm remove the file"
  icon={FileX}
  onCancel={() => (removeFileId = null)}
  onConfirm={() => confirmRemoveFile(removeFileRow!)}
>
  {#if removeFileRow}
    Delete the file of <em class="font-medium text-text-primary">{removeFileRow.title}</em> and keep the track.
    It waits in Needs a file, with its likes and plays, and takes over a good copy when one is in the
    library. Its reports are cleared.
  {/if}
</ConfirmModal>

<ConfirmModal
  title="Remove from library?"
  open={deleteFileRow !== null}
  confirmLabel="Remove from library"
  confirmAriaLabel="Confirm remove from library"
  icon={Trash2}
  onCancel={() => (deleteFileId = null)}
  onConfirm={() => confirmDeleteFile(deleteFileRow!)}
>
  {#if deleteFileRow}
    Remove <em class="font-medium text-text-primary">{deleteFileRow.title}</em> and its file for good, with its
    likes, plays and playlist places. Its reports and playback errors go with it. To keep the track for a
    good copy, remove the file instead.
  {/if}
</ConfirmModal>

<style>
  .pill {
    display: inline-flex;
    align-items: center;
    padding: 2px 8px;
    border-radius: 999px;
    font-size: 11px;
    line-height: 14px;
    background: color-mix(in srgb, var(--fs-accent) 15%, transparent);
    color: var(--fs-accent-fg);
  }
  .pill-error {
    background: color-mix(in srgb, var(--fs-error) 15%, transparent);
    color: var(--fs-error-fg);
  }
</style>
