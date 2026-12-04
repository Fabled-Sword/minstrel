<script lang="ts">
  import { onMount } from 'svelte';
  import {
    getLoudnessCoverage,
    getLoudnessSettings,
    updateLoudnessSettings,
    type LoudnessCoverage,
    type LoudnessSettings
  } from '#lib/api/admin.js';
  import SettingsGroup from '#lib/components/settings/SettingsGroup.svelte';
  import SettingRow from '#lib/components/settings/SettingRow.svelte';
  import SettingsLoadStatus from '#lib/components/settings/SettingsLoadStatus.svelte';
  import { createSettingsForm } from '#lib/settings/settingsForm.svelte.js';

  // Loudness analysis: the background measurement that loudness
  // normalization levels playback from, its progress, and its knobs. The
  // cache size bounds the leveled copies rendered for speakers.

  const f = createSettingsForm<LoudnessSettings>({
    load: getLoudnessSettings,
    save: updateLoudnessSettings,
    canSave: (): boolean => valid,
    savedMessage: 'Loudness analysis settings saved.',
    onSaved: () => refreshCoverage()
  });
  let coverage = $state<LoudnessCoverage | null>(null);
  const concurrencyOk = $derived(
    !!f.form &&
      Number.isInteger(f.form.backfill_concurrency) &&
      f.form.backfill_concurrency >= 1 &&
      f.form.backfill_concurrency <= 8
  );
  const cacheOk = $derived(
    !!f.form &&
      Number.isInteger(f.form.leveled_cache_mb) &&
      f.form.leveled_cache_mb >= 256 &&
      f.form.leveled_cache_mb <= 65536
  );
  const valid = $derived(concurrencyOk && cacheOk);

  // The gauge moves a few tracks a minute while the backfill runs, so a slow
  // poll is enough; a failed read keeps the last figures rather than blanking.
  async function refreshCoverage() {
    try {
      coverage = await getLoudnessCoverage();
    } catch {
      // Keep what we had.
    }
  }

  onMount(() => {
    void refreshCoverage();
    const timer = setInterval(refreshCoverage, 30_000);
    return () => clearInterval(timer);
  });

  const button =
    'rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:bg-surface-hover hover:text-text-primary disabled:opacity-50';
  const field = 'w-24 rounded-md border border-border bg-background px-2 py-1.5 text-sm';

  // Try again reloads the gauge with the settings, as the first load does.
  function retry() {
    void f.load();
    void refreshCoverage();
  }

</script>

<SettingsGroup title="Loudness" id="loudness" hint="Measures each track so playback can even out the volume.">
  {#if coverage && coverage.total > 0}
    {@const c = coverage}
    <div data-testid="loudness-coverage">
      <SettingRow label="Progress">
        {#snippet hint()}
          {c.measured.toLocaleString()} of {c.total.toLocaleString()} tracks measured
          {#if c.pending > 0}{` · ${c.pending.toLocaleString()} pending`}{/if}
          {#if !c.enabled && c.pending > 0}{' · paused while analysis is off'}{/if}
          {#if c.silent > 0}
            <span title="Silent or too short to measure. They play without adjustment.">{` · ${c.silent.toLocaleString()} silent`}</span>
          {/if}
          {#if c.unreadable > 0}
            <span title="ffmpeg couldn't decode these files. Each is tried again when its file changes.">{` · ${c.unreadable.toLocaleString()} unreadable`}</span>
          {/if}
        {/snippet}
      </SettingRow>
    </div>
  {/if}

  {#if f.loadError || f.form === null}
    <SettingsLoadStatus failed={f.loadError} what="loudness analysis settings" retry={retry} />
  {:else}
    <SettingRow label="Analyze tracks" for="loudness-enabled" hint="Off stops it; tracks already measured stay leveled.">
      <input id="loudness-enabled" type="checkbox" role="switch" aria-checked={f.form.enabled} bind:checked={f.form.enabled} class="h-4 w-4 cursor-pointer accent-accent" />
    </SettingRow>
    <SettingRow label="Files analyzed at once" for="loudness-concurrency" hint="Lower it if playback stutters while it runs.">
      <input id="loudness-concurrency" type="number" min="1" max="8" bind:value={f.form.backfill_concurrency} class={field} />
    </SettingRow>
    <SettingRow label="Speaker cache" for="loudness-cache" hint="Leveled copies for Sonos and UPnP speakers.">
      <input id="loudness-cache" type="number" min="256" max="65536" step="256" bind:value={f.form.leveled_cache_mb} class={field} />
      <span class="text-sm text-text-secondary">MB</span>
    </SettingRow>
    <div class="flex flex-wrap items-center justify-end gap-2 px-4 py-3">
      {#if !valid}
        <div class="mr-auto text-xs text-error-fg" data-testid="settings-problems">
          {#if !concurrencyOk}<p>Files analyzed at once must be a whole number from 1 to 8.</p>{/if}
          {#if !cacheOk}<p>Speaker cache must be a whole number of MB from 256 to 65536.</p>{/if}
        </div>
      {/if}
      <button type="button" class={button} disabled={!f.dirty || f.saving || !valid} onclick={f.save}>
        {f.saving ? 'Saving…' : 'Save'}
      </button>
    </div>
  {/if}
</SettingsGroup>
