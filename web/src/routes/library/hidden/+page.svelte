<script lang="ts">
  import Cover from '#lib/components/Cover.svelte';
  import KindPill from '#lib/components/KindPill.svelte';
  import { pageTitle } from '#lib/branding.js';
  import { RotateCcw } from 'lucide-svelte';
  import { useQueryClient } from '@tanstack/svelte-query';
  import { createMyQuarantineQuery, unflagTrack } from '#lib/api/quarantine.js';
  import { qk } from '#lib/api/queries.js';
  import type { QuarantineMineRow, QuarantineReason } from '#lib/api/types.js';
  import ApiErrorBanner from '#lib/components/ApiErrorBanner.svelte';
  import { coverUrl } from '#lib/media/covers.js';
  import { relativeTime } from '#lib/utils/relativeTime.js';

  const client = useQueryClient();
  const queryStore = createMyQuarantineQuery();
  const query = $derived($queryStore);
  const rows = $derived((query.data ?? []) as QuarantineMineRow[]);

  const REASON_LABELS: Record<QuarantineReason, string> = {
    bad_rip:    'Bad rip',
    wrong_file: 'Wrong file',
    wrong_tags: 'Wrong tags',
    duplicate:  'Duplicate',
    other:      'Other'
  };

  async function onUnhide(trackID: string) {
    try {
      await unflagTrack(trackID);
      await client.invalidateQueries({ queryKey: qk.myQuarantine() });
    } catch {
      // Silent; the SPA will refetch on next mount.
    }
  }
</script>

<svelte:head><title>{pageTitle('Library · Hidden')}</title></svelte:head>

<div class="space-y-6">
  <header class="space-y-1">
    <h2 class="font-display text-2xl font-medium text-text-primary">Hidden</h2>
    <p class="text-text-secondary">Tracks you've flagged as broken.</p>
  </header>

  {#if query.isError}
    <ApiErrorBanner error={query.error} onRetry={query.refetch} />
  {:else if !query.isPending && rows.length === 0}
    <p class="text-text-secondary">Nothing hidden yet.</p>
  {:else if rows.length > 0}
    <ul class="space-y-2">
      {#each rows as row (row.track_id)}
        <li class="flex items-start gap-3 rounded-md border border-border bg-surface p-3">
          <!-- Album art / fallback -->
          <div class="h-14 w-14 shrink-0 overflow-hidden rounded-md" aria-hidden="true">
            <Cover src={row.album_cover_art_path ? coverUrl(row.album_id) : undefined} fallback="track" />
          </div>
          <!-- Body -->
          <div class="flex flex-1 flex-col gap-1">
            <div class="flex items-center gap-2">
              <KindPill>Track</KindPill>
              <KindPill>{REASON_LABELS[row.reason]}</KindPill>
            </div>
            <div class="text-sm text-text-primary">{row.track_title}</div>
            <div class="text-xs text-text-secondary">
              by {row.artist_name} · {row.album_title} · flagged {relativeTime(row.created_at)}
            </div>
            {#if row.notes}
              <div class="text-xs italic text-text-secondary">{row.notes}</div>
            {/if}
          </div>
          <!-- Action -->
          <button
            type="button"
            aria-label={`Un-hide ${row.track_title}`}
            onclick={() => onUnhide(row.track_id)}
            class="inline-flex shrink-0 items-center gap-1 rounded-md border border-border px-2.5 py-1.5 text-sm text-text-secondary hover:text-text-primary"
          >
            <RotateCcw size={14} strokeWidth={1} />
            Un-hide
          </button>
        </li>
      {/each}
    </ul>
  {/if}
</div>
