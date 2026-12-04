<script lang="ts">
  import { pageTitle } from '#lib/branding.js';
  import { useQueryClient } from '@tanstack/svelte-query';
  import StageBadge from '#lib/components/StageBadge.svelte';
  import LoudnessSettingsCard from '#lib/components/LoudnessSettingsCard.svelte';
  import FingerprintSettingsCard from '#lib/components/FingerprintSettingsCard.svelte';
  import LibraryFoldersSetting from '#lib/components/LibraryFoldersSetting.svelte';
  import SettingsColumns from '#lib/components/settings/SettingsColumns.svelte';
  import SettingsGroup from '#lib/components/settings/SettingsGroup.svelte';
  import SettingRow from '#lib/components/settings/SettingRow.svelte';
  import {
    createScanStatusQuery,
    createCoverageQuery,
    createFingerprintCoverageQuery,
    refetchMissingCovers,
    triggerScan,
    researchMissingArt
  } from '#lib/api/admin.js';
  import { qk } from '#lib/api/queries.js';
  import { errMessage } from '#lib/api/errors.js';
  import { pushToast } from '#lib/stores/toast.svelte.js';
  import { relativeTime } from '#lib/utils/relativeTime.js';
  import { stageState, type StageKey } from '../stage-state';

  // Admin › Library: the folders Minstrel reads, the scan that reads
  // them with a row for each of its jobs, and the background work that
  // follows a scan: fingerprints, loudness and cover art. The Overview only
  // says what needs you.

  const client = useQueryClient();
  const button =
    'rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:bg-surface-hover hover:text-text-primary disabled:opacity-50';

  const scanStore = createScanStatusQuery();
  const scan = $derived($scanStore.data);
  const scanInFlight = $derived(scan?.in_flight === true);

  const coverageStore = createCoverageQuery();
  const coverage = $derived($coverageStore.data);

  const fingerprintStore = createFingerprintCoverageQuery();
  const prints = $derived($fingerprintStore.data);

  const n = (v: number | undefined) => (v ?? 0).toLocaleString();

  // One line for the scan as a whole: running, failed, or when it last ran.
  const scanLine = $derived.by(() => {
    if (!scan || !scan.id) return "Hasn't run yet.";
    if (scanInFlight) return `Running · started ${relativeTime(scan.started_at)}`;
    if (scan.error_message) return `Failed ${relativeTime(scan.finished_at ?? scan.started_at)}: ${scan.error_message}`;
    return `Last ran ${relativeTime(scan.finished_at ?? scan.started_at)}`;
  });

  // The scan's jobs in the order they run, each as one line of what it did.
  const jobs: { key: StageKey; label: string; line: () => string }[] = [
    {
      key: 'library',
      label: 'Reading files',
      line: () => {
        const l = scan?.library;
        if (!l) return '';
        let s = `${n(l.scanned)} read · ${n(l.added)} new · ${n(l.updated)} changed`;
        if (l.errored) s += ` · ${n(l.errored)} unreadable`;
        return s;
      }
    },
    {
      key: 'mbid_backfill',
      label: 'MusicBrainz ids',
      line: () => {
        const m = scan?.mbid_backfill;
        if (!m) return '';
        let s = `${n(m.processed)} looked up · ${n(m.healed)} filled in`;
        if (m.duplicates) s += ` · ${n(m.duplicates)} duplicates`;
        return s;
      }
    },
    {
      key: 'cover_enrich',
      label: 'Album covers',
      line: () => {
        const c = scan?.cover_enrich;
        return c ? `${n(c.processed)} tried · ${n(c.succeeded)} found · ${n(c.failed)} not found` : '';
      }
    },
    {
      key: 'artist_art_enrich',
      label: 'Artist photos',
      line: () => {
        const a = scan?.artist_art_enrich;
        return a ? `${n(a.processed)} tried · ${n(a.succeeded)} found · ${n(a.failed)} not found` : '';
      }
    }
  ];

  let triggering = $state(false);
  async function onRunScan() {
    if (triggering || scanInFlight) return;
    triggering = true;
    try {
      await triggerScan();
      pushToast('Scan started.');
      await client.invalidateQueries({ queryKey: qk.scanStatus() });
      await client.invalidateQueries({ queryKey: qk.coverage() });
    } catch (e) {
      if ((e as { status?: number })?.status === 409) pushToast('A scan is already running.');
      else pushToast(`The scan didn't start: ${errMessage(e)}`, 'error');
    } finally {
      triggering = false;
    }
  }

  let refetching = $state(false);
  async function onRefetchCovers() {
    if (refetching) return;
    refetching = true;
    try {
      const { started } = await refetchMissingCovers();
      if (started) pushToast('Looking for the missing covers. Outside sources are asked at their own pace.');
      else pushToast("Couldn't start looking for covers.", 'error');
      await client.invalidateQueries({ queryKey: qk.coverage() });
    } catch (e) {
      pushToast(`Couldn't start looking for covers: ${errMessage(e)}`, 'error');
    } finally {
      refetching = false;
    }
  }

  let researching = $state(false);
  async function onResearch() {
    researching = true;
    try {
      await researchMissingArt();
      pushToast('Art no source had will be looked for again on the next scan.');
    } catch (e) {
      pushToast(`Not done: ${errMessage(e)}`, 'error');
    } finally {
      researching = false;
    }
  }
</script>

<svelte:head><title>{pageTitle('Admin · Library')}</title></svelte:head>

<h2 class="sr-only">Library</h2>

<SettingsColumns>
  {#snippet main()}
    <SettingsGroup title="Library" id="scan" hint="The folders Minstrel reads, and the scan that reads them.">
      <LibraryFoldersSetting onSaved={() => client.invalidateQueries({ queryKey: qk.scanStatus() })} />
      <SettingRow label="Scan" hint={scanLine}>
        <button type="button" onclick={onRunScan} disabled={triggering || scanInFlight} class={button}>
          {scanInFlight ? 'Scanning…' : triggering ? 'Starting…' : 'Run scan'}
        </button>
      </SettingRow>
      {#if scan?.id}
        {#each jobs as job (job.key)}
          <div data-testid="scan-job">
            <SettingRow label={job.label} hint={job.line() || undefined}>
              <StageBadge state={stageState(scan, job.key)} />
            </SettingRow>
          </div>
        {/each}
      {/if}
    </SettingsGroup>

    <SettingsGroup title="Cover art" id="covers">
      <SettingRow label="Covers" hint={coverage
        ? coverage.total === 0
          ? 'The library is empty.'
          : `${n(coverage.with_art)} of ${n(coverage.total)} albums have art · ${n(coverage.pending)} still to look for · ${n(coverage.settled)} no source has`
        : undefined}>
        <button type="button" onclick={onRefetchCovers} disabled={refetching} class={button}>
          {refetching ? 'Starting…' : 'Look for missing covers'}
        </button>
      </SettingRow>
      {#if coverage && coverage.pending_no_mbid > 0}
        <SettingRow
          label="Without a MusicBrainz id"
          hint="{n(coverage.pending_no_mbid)} albums can't be looked up until their tags are fixed or they're matched."
        />
      {/if}
      <SettingRow label="Look again" hint="Ask every source again for art none of them had.">
        <button type="button" onclick={onResearch} disabled={researching} class={button}>
          {researching ? 'Starting…' : 'Look again'}
        </button>
      </SettingRow>
    </SettingsGroup>
  {/snippet}
  {#snippet side()}
    {#if prints && prints.total > 0}
      <SettingsGroup title="Fingerprints" id="fingerprints-progress">
        <SettingRow
          label="Progress"
          hint="{n(prints.fingerprinted)} of {n(prints.total)} tracks{prints.pending ? ` · ${n(prints.pending)} to go` : ''}{prints.rejected ? ` · ${n(prints.rejected)} unreadable` : ''}{prints.enabled === false ? ' · off' : ''}"
        />
      </SettingsGroup>
    {/if}
    <div id="fingerprints">
      <FingerprintSettingsCard
        libraryTotal={prints?.total ?? 0}
        onSaved={() => client.invalidateQueries({ queryKey: qk.fingerprintCoverage() })}
      />
    </div>
    <LoudnessSettingsCard />
  {/snippet}
</SettingsColumns>
