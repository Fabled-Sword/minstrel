<script lang="ts">
  import SettingsColumns from '#lib/components/settings/SettingsColumns.svelte';
  import { pageTitle } from '#lib/branding.js';
  import NotificationSettings from '#lib/components/NotificationSettings.svelte';
</script>

<svelte:head><title>{pageTitle('Settings · Notifications')}</title></svelte:head>

<SettingsColumns>
  {#snippet main()}
    <NotificationSettings />
  {/snippet}
</SettingsColumns>
