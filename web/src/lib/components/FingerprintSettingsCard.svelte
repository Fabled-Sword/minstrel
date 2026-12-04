<script lang="ts">
  import {
    getFingerprintSettings,
    updateFingerprintSettings,
    type FingerprintSettings
  } from '#lib/api/admin.js';
  import SettingsGroup from '#lib/components/settings/SettingsGroup.svelte';
  import SettingRow from '#lib/components/settings/SettingRow.svelte';
  import { createSettingsForm } from '#lib/settings/settingsForm.svelte.js';
  import SettingsLoadStatus from '#lib/components/settings/SettingsLoadStatus.svelte';

  // How Minstrel fingerprints tracks and when it looks for duplicates.
  // On Admin › Library; Duplicates says whether it is on and links here.

  let { libraryTotal = 0, onSaved }: { libraryTotal?: number; onSaved?: () => void } =
    $props();

  const f = createSettingsForm<FingerprintSettings>({
    load: getFingerprintSettings,
    save: updateFingerprintSettings,
    canSave: (): boolean => problems.length === 0,
    savedMessage: 'Fingerprinting settings saved.',
    onSaved: () => onSaved?.()
  });

  // Stored as the share of bits two fingerprints may disagree on; the report
  // speaks in match percentages, so the card does too.
  const matchPercent = $derived(
    f.form ? Math.round((1 - f.form.acoustic_max_bit_error_rate) * 100) : 0
  );
  function onMatchInput(value: string) {
    if (!f.form) return;
    f.form.acoustic_max_bit_error_rate = value === '' ? NaN : Math.round(100 - Number(value)) / 100;
  }

  // The one setting with a cost an admin can't see from here: fingerprints
  // taken at two lengths can't be compared, so a new length redoes the library.
  const lengthChanged = $derived(
    !!f.saved && !!f.form && f.form.chromaprint_length_sec !== f.saved.chromaprint_length_sec
  );

  // Mirrors the server's ranges, so a bad value is named in the card's own
  // terms (a percentage, not a bit-error rate) before anything is sent.
  const between = (v: number, lo: number, hi: number) => Number.isInteger(v) && v >= lo && v <= hi;
  const problems = $derived.by(() => {
    if (!f.form) return [] as string[];
    const out: string[] = [];
    if (!between(f.form.chromaprint_length_sec, 30, 600))
      out.push('Seconds of audio must be a whole number from 30 to 600.');
    if (!between(matchPercent, 65, 99)) out.push('Minimum match must be from 65% to 99%.');
    if (!between(f.form.backfill_concurrency, 1, 8))
      out.push('Files fingerprinted at once must be from 1 to 8.');
    if (!between(f.form.sweep_interval_hours, 1, 168))
      out.push('Hours between sweeps must be from 1 to 168.');
    return out;
  });

  const button =
    'rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:bg-surface-hover hover:text-text-primary disabled:opacity-50';
  const field = 'w-24 rounded-md border border-border bg-background px-2 py-1.5 text-sm';
</script>

<SettingsGroup title="Fingerprinting" id="fingerprint-settings" hint="How alike two tracks must sound to be one recording. Identical files are always found.">
  {#if f.loadError || f.form === null}
    <SettingsLoadStatus failed={f.loadError} what="fingerprinting settings" retry={f.load} />
  {:else}
    <SettingRow label="Fingerprint tracks" for="fp-enabled" hint="Off stops decoding audio; unfingerprinted tracks aren't compared.">
      <input id="fp-enabled" type="checkbox" role="switch" aria-checked={f.form.enabled} bind:checked={f.form.enabled} class="h-4 w-4 cursor-pointer accent-accent" />
    </SettingRow>
    <SettingRow
      label="Resolve duplicates automatically"
      for="fp-auto"
      hint="Counts copies of one song once and sets aside distinct versions. Files are removed only when you merge. Off, every group waits for you."
    >
      <input id="fp-auto" type="checkbox" role="switch" aria-checked={f.form.auto_resolve} bind:checked={f.form.auto_resolve} class="h-4 w-4 cursor-pointer accent-accent" />
    </SettingRow>
    <SettingRow label="Seconds of audio to fingerprint" for="fp-length" hint="More tells apart late differences; slower per file.">
      <input id="fp-length" type="number" min="30" max="600" bind:value={f.form.chromaprint_length_sec} class={field} />
    </SettingRow>
    <SettingRow label="Minimum match" for="fp-match" hint="Higher proposes fewer, surer groups. Unrelated songs score about 50%.">
      <input
        id="fp-match"
        type="number"
        min="65"
        max="99"
        value={matchPercent}
        oninput={(e) => onMatchInput(e.currentTarget.value)}
        class={field}
      />
      <span class="text-sm text-text-secondary">%</span>
    </SettingRow>
    <SettingRow label="Files fingerprinted at once" for="fp-concurrency" hint="Lower it if playback stutters while it runs.">
      <input id="fp-concurrency" type="number" min="1" max="8" bind:value={f.form.backfill_concurrency} class={field} />
    </SettingRow>
    <SettingRow label="Hours between sweeps" for="fp-sweep" hint="At least this long between automatic duplicate sweeps.">
      <input id="fp-sweep" type="number" min="1" max="168" bind:value={f.form.sweep_interval_hours} class={field} />
    </SettingRow>
    {#if lengthChanged}
      <!-- The one setting with a cost not visible here: fingerprints of two
           lengths can't be compared, so a new length redoes the library. -->
      <p class="px-4 py-3 text-sm text-text-primary" data-testid="length-warning">
        Saving re-fingerprints {libraryTotal > 0 ? `all ${libraryTotal.toLocaleString()} tracks` : 'every track'};
        duplicates come back as that finishes.
      </p>
    {/if}
    <div class="flex flex-wrap items-center justify-end gap-2 px-4 py-3">
      {#if problems.length > 0}
        <ul class="mr-auto space-y-1 text-xs text-error-fg" data-testid="settings-problems">
          {#each problems as problem (problem)}
            <li>{problem}</li>
          {/each}
        </ul>
      {/if}
      <button type="button" class={button} disabled={!f.dirty || f.saving || problems.length > 0} onclick={f.save}>
        {f.saving ? 'Saving…' : 'Save'}
      </button>
    </div>
  {/if}
</SettingsGroup>
