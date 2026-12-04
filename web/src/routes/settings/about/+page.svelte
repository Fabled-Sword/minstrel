<script lang="ts">
  import SettingsColumns from '#lib/components/settings/SettingsColumns.svelte';
  import { pageTitle } from '#lib/branding.js';
  import { user } from '#lib/auth/user.svelte.js';
  import ServerVersion from '#lib/components/ServerVersion.svelte';
  import SettingsGroup from '#lib/components/settings/SettingsGroup.svelte';
  import SettingRow from '#lib/components/settings/SettingRow.svelte';
</script>

<svelte:head><title>{pageTitle('Settings · About')}</title></svelte:head>

<SettingsColumns>
  {#snippet main()}
    <SettingsGroup title="About">
      <SettingRow label="Server version">
        <ServerVersion />
      </SettingRow>
      {#if user.value}
        <SettingRow label="Signed in as">
          <span class="text-sm text-text-secondary">{user.value.username}</span>
        </SettingRow>
      {/if}
    </SettingsGroup>
  {/snippet}
</SettingsColumns>
