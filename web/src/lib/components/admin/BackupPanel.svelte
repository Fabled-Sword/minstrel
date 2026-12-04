<script lang="ts">
  import { onDestroy, onMount } from 'svelte';
  import { getBackups, runBackup, type BackupStatus } from '#lib/api/admin.js';
  import { errMessage } from '#lib/api/errors.js';
  import { pushToast } from '#lib/stores/toast.svelte.js';
  import { formatBytes } from '#lib/utils/bytes.js';
  import { plural } from '#lib/utils/plural.js';
  import SettingsColumns from '#lib/components/settings/SettingsColumns.svelte';
  import SettingsGroup from '#lib/components/settings/SettingsGroup.svelte';
  import BackupSettings from './BackupSettings.svelte';
  import { when } from './backupTime.js';

  // The server's own backup: a verdict line first, then what to do about it,
  // then the latest runs, with the settings beside them. The server works out
  // the state; this only words it.

  let status = $state<BackupStatus | null>(null);
  let loadError = $state(false);
  let starting = $state(false);

  async function load() {
    try {
      status = await getBackups();
      loadError = false;
    } catch {
      loadError = true;
    }
  }

  onMount(load);

  // Polled only while a backup runs, and never past the server's own limit
  // on a run plus a margin, so a stuck run can't keep a tab asking forever.
  const POLL_MS = 3000;
  const POLL_MARGIN_MS = 5 * 60 * 1000;
  let poll: ReturnType<typeof setTimeout> | null = null;
  let pollStarted = 0;

  function stopPolling() {
    if (poll !== null) clearTimeout(poll);
    poll = null;
  }

  function pollWhileRunning() {
    stopPolling();
    const limit = (status?.run_limit_seconds ?? 1800) * 1000 + POLL_MARGIN_MS;
    if (!status?.running_since || Date.now() - pollStarted > limit) return;
    poll = setTimeout(async () => {
      try {
        await load();
      } finally {
        pollWhileRunning();
      }
    }, POLL_MS);
  }

  $effect(() => {
    if (status?.running_since && poll === null) {
      pollStarted = Date.now();
      pollWhileRunning();
    }
  });
  onDestroy(stopPolling);

  async function backUpNow() {
    starting = true;
    try {
      await runBackup();
      pushToast('Backup started.');
      await load();
    } catch (e) {
      pushToast(errMessage(e), 'error');
      await load();
    } finally {
      starting = false;
    }
  }

  type Tone = 'good' | 'warn' | 'bad' | 'plain';
  const toneClass: Record<Tone, string> = {
    good: 'text-success-fg',
    warn: 'text-warning-fg',
    bad: 'text-error-fg',
    plain: 'text-text-primary'
  };

  const verdict = $derived.by((): { tone: Tone; text: string } | null => {
    const s = status;
    if (!s) return null;
    if (s.running_since) return { tone: 'plain', text: `Backing up, since ${when(s.running_since)}.` };
    switch (s.state) {
      case 'off':
        return { tone: 'plain', text: 'Off. Nothing is backed up on a schedule.' };
      case 'incomplete':
        return { tone: 'warn', text: 'Switched on, but not set up yet.' };
      case 'waiting':
        return { tone: 'plain', text: 'Set up. No backup has been made yet.' };
      case 'ok':
        return { tone: 'good', text: `Backed up ${when(s.last_success!)}.` };
      case 'overdue':
        return { tone: 'warn', text: `No backup since ${when(s.last_success!)}.` };
      case 'failing':
        return { tone: 'bad', text: `Backups failing since ${when(s.failing_since!)}.` };
    }
  });

  const latest = $derived(status?.runs[0]);
  const ready = $derived(!!status && status.problems.length === 0);

  const button =
    'rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:bg-surface-hover hover:text-text-primary disabled:opacity-50';
</script>

{#if loadError && !status}
  <p class="text-sm text-error-fg">
    Couldn't load the backup status.
    <button type="button" class="underline hover:no-underline" onclick={load}>Try again</button>
  </p>
{:else if !status}
  <p class="text-sm text-text-secondary" aria-busy="true">Loading the backup status…</p>
{:else}
  <SettingsColumns>
    {#snippet main()}
      {#if status}
      <SettingsGroup title="Backup" id="backup" hint="Your accounts, likes, playlists, history and settings, in one file a night.">
        <div class="space-y-1 px-4 py-3" role="status" data-testid="backup-verdict">
          <p class="text-sm {toneClass[verdict?.tone ?? 'plain']}">{verdict?.text}</p>
          {#if status.state === 'failing' && latest?.error && !status.running_since}
            <p class="text-xs text-text-secondary">{latest.error}</p>
          {/if}
          {#if status.config.enabled}
            {#each status.problems as problem (problem)}
              <p class="text-xs text-text-secondary">{problem}</p>
            {/each}
          {/if}
          {#if status.next_run && !status.running_since}
            <p class="text-xs text-text-secondary">Next backup {when(status.next_run)}.</p>
          {/if}
        </div>
        <div class="flex flex-wrap items-center gap-2 px-4 py-3">
          <button
            type="button"
            class={button}
            disabled={starting || !!status.running_since || !ready}
            title={ready ? undefined : 'Set up where backups go first'}
            onclick={backUpNow}
          >
            {status.running_since ? 'Backing up…' : 'Back up now'}
          </button>
        </div>
      </SettingsGroup>

      {#if status.music}
        {@const m = status.music}
        <SettingsGroup title="Music" id="backup-music-progress">
          <div class="space-y-1 px-4 py-3" data-testid="backup-music">
            <p class="text-sm text-text-primary">
              {#if m.total_files === 0}
                No music in the library yet.
              {:else if m.sent_files === m.total_files}
                All {plural(m.total_files, 'file', 'files')} backed up · {formatBytes(m.sent_bytes)}
              {:else}
                {m.sent_files} of {plural(m.total_files, 'file', 'files')} backed up · {formatBytes(m.sent_bytes)} of
                {formatBytes(m.total_bytes)}
              {/if}
            </p>
            {#if m.sent_files + m.refused_files < m.total_files && m.total_files > 0}
              <p class="text-xs text-text-secondary">The rest goes with the next backups.</p>
            {/if}
          </div>
          {#if m.refused_files > 0}
            <div class="px-4 pb-3">
              <p class="text-sm text-warning-fg">
                The destination refused {plural(m.refused_files, 'file', 'files')}. Each goes again once it changes, or
                once you save the settings.
              </p>
              <ul class="mt-1 space-y-1 text-xs" aria-label="Refused files">
                {#each m.refused as f (f.path)}
                  <li>
                    <span class="block break-all font-mono text-text-primary">{f.path}</span>
                    <span class="block text-text-secondary">{f.error} · {when(f.at)}</span>
                  </li>
                {/each}
              </ul>
            </div>
          {/if}
        </SettingsGroup>
      {/if}

      {#if status.runs.length > 0}
        <SettingsGroup title="Latest backups" id="backup-runs">
          <ul class="divide-y divide-border text-sm" aria-label="Latest backups">
            {#each status.runs as run (run.id)}
              <li class="flex items-start justify-between gap-4 px-4 py-2">
                <span class="min-w-0">
                  <span class="block text-text-primary">{when(run.started_at)}</span>
                  <span class="block break-all text-xs text-text-secondary">
                    {run.trigger === 'manual' ? 'Started by hand' : 'Scheduled'}
                    {#if run.status === 'succeeded'}· {run.location} · {formatBytes(run.bytes)}{/if}
                    {#if run.status === 'failed'}· {run.error}{/if}
                  </span>
                  {#if run.music_files > 0}
                    <span class="block text-xs text-text-secondary">
                      Music: {plural(run.music_files, 'file', 'files')} · {formatBytes(run.music_bytes)}
                    </span>
                  {/if}
                  {#if run.music_note}
                    <span class="block text-xs text-text-secondary">{run.music_note}</span>
                  {/if}
                </span>
                <span
                  class="shrink-0 text-xs {run.status === 'succeeded'
                    ? 'text-success-fg'
                    : run.status === 'failed'
                      ? 'text-error-fg'
                      : 'text-text-secondary'}"
                >
                  {run.status === 'succeeded' ? 'Saved' : run.status === 'failed' ? 'Failed' : 'Running'}
                </span>
              </li>
            {/each}
          </ul>
        </SettingsGroup>
      {/if}
      {/if}
    {/snippet}
    {#snippet side()}
      {#if status}
        <BackupSettings config={status.config} onsaved={(s) => (status = s)} />
      {/if}
    {/snippet}
  </SettingsColumns>
{/if}
