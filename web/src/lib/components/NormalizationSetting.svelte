<script lang="ts">
  import { onMount } from 'svelte';
  import {
    NORMALIZATION_MODES,
    NORMALIZATION_TARGETS,
    type NormalizationPrefs
  } from '#lib/api/normalization.js';
  import {
    normalization,
    loadNormalization,
    setNormalization
  } from '#lib/stores/normalization.svelte.js';
  import { pushToast } from '#lib/stores/toast.svelte.js';
  import SettingRow from '#lib/components/settings/SettingRow.svelte';
  import Segmented from '#lib/components/settings/Segmented.svelte';

  // Volume leveling. The choice is the user's, stored on the
  // server, so it follows them to the Android app and to casts.
  onMount(() => {
    void loadNormalization();
  });

  const modeLabels: Record<string, string> = {
    off: 'Off',
    auto: 'Auto',
    track: 'Track',
    album: 'Album'
  };
  const modeHints: Record<string, string> = {
    off: 'Tracks play at their mastered volume.',
    auto: 'Album gain for whole albums in order, track gain otherwise.',
    track: 'Every track at the same loudness.',
    album: 'Albums keep their own quiet and loud tracks.'
  };

  async function change(patch: Partial<NormalizationPrefs>): Promise<void> {
    try {
      await setNormalization({ ...normalization.value, ...patch });
    } catch {
      pushToast('Could not save volume leveling.', 'error');
    }
  }

  const modes = NORMALIZATION_MODES.map((m) => ({ value: m, label: modeLabels[m] }));
  const targets = NORMALIZATION_TARGETS.map((t) => ({ value: t, label: `${t} LUFS` }));
</script>

<!-- Rows of the Playback group; the caller wraps them in it. -->
<SettingRow label="Volume leveling" hint={modeHints[normalization.value.mode]}>
  <Segmented
    name="normalization-mode"
    label="Volume leveling"
    options={modes}
    value={normalization.value.mode}
    onchange={(m) => change({ mode: m })}
  />
</SettingRow>

{#if normalization.value.mode !== 'off'}
  <SettingRow label="Target loudness" hint="Higher is louder; −18 leaves the most headroom.">
    <Segmented
      name="normalization-target"
      label="Target loudness"
      options={targets}
      value={normalization.value.target_lufs}
      onchange={(t) => change({ target_lufs: t })}
    />
  </SettingRow>

  <SettingRow label="Boost quiet tracks fully" hint="A limiter catches the peaks." for="normalization-boost">
    <input
      id="normalization-boost"
      type="checkbox"
      role="switch"
      aria-checked={normalization.value.boost === 'limiter'}
      checked={normalization.value.boost === 'limiter'}
      onchange={(e) =>
        change({ boost: (e.currentTarget as HTMLInputElement).checked ? 'limiter' : 'headroom' })}
      class="h-4 w-4 cursor-pointer accent-accent"
    />
  </SettingRow>
{/if}
