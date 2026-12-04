<script lang="ts">
  import SettingsColumns from '#lib/components/settings/SettingsColumns.svelte';
  import { pageTitle } from '#lib/branding.js';
  import { player, setCrossfade } from '#lib/player/store.svelte.js';
  import NormalizationSetting from '#lib/components/NormalizationSetting.svelte';
  import SettingsGroup from '#lib/components/settings/SettingsGroup.svelte';
  import SettingRow from '#lib/components/settings/SettingRow.svelte';
</script>

<svelte:head><title>{pageTitle('Settings · Playback')}</title></svelte:head>

<SettingsColumns>
  {#snippet main()}
    <SettingsGroup title="Between tracks">
      <SettingRow
        label="Crossfade"
        hint="Fades one track into the next. Most albums sound best with it off."
        for="crossfade-slider"
      >
        <input
          id="crossfade-slider"
          type="range"
          min="0"
          max="12"
          step="1"
          value={player.crossfadeSec}
          oninput={(e) => setCrossfade(Number((e.currentTarget as HTMLInputElement).value))}
          class="w-40 accent-accent"
        />
        <span class="w-8 text-right text-sm tabular-nums text-text-primary">
          {player.crossfadeSec === 0 ? 'Off' : `${player.crossfadeSec}s`}
        </span>
      </SettingRow>
    </SettingsGroup>
  {/snippet}
  {#snippet side()}
    <SettingsGroup title="Volume leveling" hint="Evens out loudness between tracks and albums.">
      <NormalizationSetting />
    </SettingsGroup>
  {/snippet}
</SettingsColumns>
