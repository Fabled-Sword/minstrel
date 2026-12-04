<script lang="ts">
  import NeedsYouRow from '#lib/components/NeedsYouRow.svelte';
  import { plural } from '#lib/utils/plural.js';
  import { pageTitle } from '#lib/branding.js';
  import { createAdminStatusQuery, createAdminSummaryQuery, createScanStatusQuery } from '#lib/api/admin.js';
  import { relativeTime } from '#lib/utils/relativeTime.js';
  import { formatBytes } from '#lib/utils/bytes.js';
  import { QUEUES, countOf, queueLabel } from '#lib/admin/queues.js';

  // The admin Overview answers "does anything need me?" first: a
  // verdict, then each queue that waits on you with how long its oldest has
  // waited, then the empty ones on one line. The queues themselves
  // are worked on their own pages; the Overview does not repeat them.
  //
  // Below the verdict, the server's state: who is listening, what the
  // library holds and how much room is left, and the server's version,
  // uptime and recent errors. A library folder unreadable or nearly full also
  // counts in the verdict.

  const summaryStore = createAdminSummaryQuery();
  const summaryQ = $derived($summaryStore);
  const summary = $derived(summaryQ.data);

  const waiting = $derived(QUEUES.filter((d) => countOf(summary, d.key) > 0));
  const clear = $derived(QUEUES.filter((d) => countOf(summary, d.key) === 0));

  // A failed library scan needs you as much as a queue does. The scan
  // itself, and the jobs after it, are on Admin › Library.
  const scanStore = createScanStatusQuery();
  const scan = $derived($scanStore.data);

  const statusStore = createAdminStatusQuery();
  const statusQ = $derived($statusStore);
  const status = $derived(statusQ.data);

  // A folder under this share of free space counts as nearly full.
  const NEARLY_FULL = 0.05;
  const freeShare = (d: { total_bytes: number; free_bytes: number }) =>
    d.total_bytes > 0 ? d.free_bytes / d.total_bytes : 1;

  type Problem = { key: string; text: string; since?: string | null; href: string };
  const statusProblems = $derived.by((): Problem[] => {
    if (!status) return [];
    const out: Problem[] = [];
    if (status.server.dirty) {
      out.push({ key: 'migration', text: `The database migration to version ${status.server.migration} stopped part way`, href: '/admin' });
    }
    for (const d of status.library.disks) {
      if (d.error) out.push({ key: `disk:${d.path}`, text: `${d.path} can't be read: ${d.error}`, href: '/admin/library' });
      else if (freeShare(d) < NEARLY_FULL)
        out.push({ key: `disk:${d.path}`, text: `${d.path} is nearly full: ${formatBytes(d.free_bytes)} free`, href: '/admin/library' });
    }
    return out;
  });

</script>

<svelte:head><title>{pageTitle('Admin · Overview')}</title></svelte:head>

<div class="space-y-8">
  <!-- The verdict, then what needs you, then the healthy rest packed tight. -->
  <section class="space-y-3" data-testid="overview-verdict">
    <h2 class="sr-only">What needs you</h2>
    {#if summaryQ.isPending}
      <p class="text-sm text-text-secondary">Reading the queues…</p>
    {:else if summaryQ.isError}
      <p class="text-sm text-error-fg" data-testid="summary-error">
        Couldn't read the queues, so this page can't say whether anything needs you.
        <button type="button" class="underline hover:no-underline" onclick={() => summaryQ.refetch()}>Try again</button>
      </p>
    {:else}
      {@const problems = waiting.length + (scan?.error_message ? 1 : 0) + statusProblems.length}
      <p class="text-base {problems ? 'text-text-primary' : 'text-text-secondary'}" data-testid="verdict">
        {#if problems === 0}
          Nothing needs you.
        {:else}
          {plural(problems, 'thing needs you.', 'things need you.')}
        {/if}
      </p>
      {#if problems > 0}
        <ul class="divide-y divide-border rounded-lg border border-border bg-surface">
          {#if scan?.error_message}
            <NeedsYouRow
              href="/admin/library"
              text={`The last library scan failed: ${scan.error_message}`}
              when={scan.finished_at ? relativeTime(scan.finished_at) : undefined}
              error
            />
          {/if}
          {#each waiting as d (d.key)}
            {@const q = summary?.[d.key]}
            <NeedsYouRow
              href={d.href}
              text={queueLabel(d, countOf(summary, d.key))}
              when={q?.since ? `oldest ${relativeTime(q.since)}` : undefined}
            />
          {/each}
          {#each statusProblems as p (p.key)}
            <NeedsYouRow
              href={p.href}
              text={p.text}
              when={p.since ? `since ${relativeTime(p.since)}` : undefined}
            />
          {/each}
        </ul>
      {/if}
      {#if clear.length > 0}
        <p class="text-xs text-text-muted" data-testid="all-clear">
          No {clear.map((d) => d.none).join(', ')}.
        </p>
      {/if}
    {/if}
  </section>

  {#if statusQ.isError}
    <p class="text-sm text-error-fg" data-testid="status-error">
      Couldn't read the server's status.
      <button type="button" class="underline hover:no-underline" onclick={() => statusQ.refetch()}>Try again</button>
    </p>
  {:else if status}
    {@const l = status.listening}
    {@const lib = status.library}
    {@const srv = status.server}
    <section class="space-y-2" data-testid="overview-listening">
      <h2 class="text-sm font-medium text-text-primary">Listening now</h2>
      {#if l.now.length === 0}
        <p class="text-sm text-text-secondary">Nobody is listening.</p>
      {:else}
        <ul class="divide-y divide-border rounded-lg border border-border bg-surface">
          {#each l.now as p (p.username + p.started_at)}
            <li class="flex flex-wrap items-baseline gap-x-3 gap-y-0.5 px-4 py-2" data-testid="listening-row">
              <span class="text-sm text-text-primary">{p.username}</span>
              <a href="/albums/{p.album_id}" class="min-w-0 truncate text-sm text-text-secondary hover:underline"
                >{p.title} · {p.artist_name}</a
              >
              <span class="ml-auto text-xs text-text-muted"
                >{p.client || p.device_class || 'a client'} · started {relativeTime(p.started_at)}</span
              >
            </li>
          {/each}
        </ul>
      {/if}
      <p class="text-xs text-text-muted" data-testid="listening-day">
        {#if l.plays_day > 0}
          {plural(l.plays_day, 'play', 'plays')} by {plural(l.listeners_day, 'person', 'people')} in the last day{#if l.last_play_at},
            the latest {relativeTime(l.last_play_at)}{/if}.
        {:else}
          No plays in the last day.
        {/if}
      </p>
    </section>

    <section class="space-y-2" data-testid="overview-library">
      <h2 class="text-sm font-medium text-text-primary">Library</h2>
      <p class="text-sm text-text-secondary" data-testid="library-line">
        {plural(lib.tracks, 'track', 'tracks')} on {plural(lib.albums, 'album', 'albums')} by {plural(lib.artists, 'artist', 'artists')},
        {formatBytes(lib.bytes)}.
        {#if scan?.in_flight}
          Scanning now.
        {:else if scan?.finished_at}
          Last scanned {relativeTime(scan.finished_at)}.
        {/if}
        <a href="/admin/library" class="text-accent-fg hover:underline">Library</a>
      </p>
      {#each lib.disks as d (d.path)}
        {#if !d.error}
          {@const used = 1 - freeShare(d)}
          <div class="space-y-1" data-testid="disk">
            <div class="flex items-baseline justify-between gap-3 text-xs">
              <span class="truncate text-text-secondary" title={d.path}
                >{#if d.data}Minstrel's data · {/if}<span class="font-mono">{d.path}</span></span
              >
              <span class="shrink-0 text-text-muted"
                >{formatBytes(d.free_bytes)} free of {formatBytes(d.total_bytes)}</span
              >
            </div>
            <div class="h-1.5 overflow-hidden rounded-full bg-surface-hover" aria-hidden="true">
              <div class="h-full rounded-full {freeShare(d) < NEARLY_FULL ? 'bg-error-fg' : 'bg-accent'}" style="width: {Math.round(used * 100)}%"></div>
            </div>
          </div>
        {/if}
      {/each}
    </section>

    <section class="space-y-2" data-testid="overview-server">
      <h2 class="text-sm font-medium text-text-primary">Server</h2>
      <p class="text-sm text-text-secondary" data-testid="server-line">
        Version {srv.version} ({srv.channel}), database schema {srv.migration}, started {relativeTime(srv.started_at)}.
        {#if srv.error_count === 0}
          No errors since.
        {:else}
          {plural(srv.error_count, 'error', 'errors')} logged since{srv.error_count > srv.errors.length
            ? `; the latest ${srv.errors.length}:`
            : ':'}
        {/if}
      </p>
      {#if srv.errors.length > 0}
        <ul class="divide-y divide-border rounded-lg border border-border bg-surface">
          {#each srv.errors as e, i (i)}
            <li class="space-y-0.5 px-4 py-2" data-testid="server-error">
              <div class="flex items-baseline gap-3">
                <span class="text-sm text-text-primary">{e.message}</span>
                <span class="ml-auto shrink-0 text-xs text-text-muted">{relativeTime(e.at)}</span>
              </div>
              {#if e.attrs}
                <p class="break-all font-mono text-xs text-text-muted">{e.attrs}</p>
              {/if}
            </li>
          {/each}
        </ul>
      {/if}
    </section>
  {/if}
</div>

