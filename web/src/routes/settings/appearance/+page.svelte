<script lang="ts">
  import SettingsColumns from '#lib/components/settings/SettingsColumns.svelte';
  import { pageTitle } from '#lib/branding.js';
  import { theme, setTheme, type ThemePreference } from '#lib/stores/theme.svelte.js';
  import SettingsGroup from '#lib/components/settings/SettingsGroup.svelte';
  import SettingRow from '#lib/components/settings/SettingRow.svelte';
  import Segmented from '#lib/components/settings/Segmented.svelte';

  const themes: { value: ThemePreference; label: string }[] = [
    { value: 'dark', label: 'Dark' },
    { value: 'light', label: 'Light' },
    { value: 'system', label: 'System' }
  ];
</script>

<svelte:head><title>{pageTitle('Settings · Appearance')}</title></svelte:head>

<SettingsColumns>
  {#snippet main()}
    <SettingsGroup title="Appearance">
      <SettingRow label="Theme" hint="System follows your device's light or dark setting.">
        <Segmented name="theme" label="Theme" options={themes} value={theme.value} onchange={setTheme} />
      </SettingRow>
    </SettingsGroup>
  {/snippet}
</SettingsColumns>
