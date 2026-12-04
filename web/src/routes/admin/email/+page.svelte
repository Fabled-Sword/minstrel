<script lang="ts">
  import { pageTitle } from '#lib/branding.js';
  import SmtpSettings from '#lib/components/admin/SmtpSettings.svelte';
  import NotificationEmailCard from '#lib/components/NotificationEmailCard.svelte';
  import PublicAddressCard from '#lib/components/PublicAddressCard.svelte';
  import NetworkSettingsCard from '#lib/components/NetworkSettingsCard.svelte';
  import SettingsColumns from '#lib/components/settings/SettingsColumns.svelte';

  // Admin › Email & network: the mail server and when mail goes
  // out, and how Minstrel sits behind the rest of the network: the address
  // links point at, and the proxies in front of it.
</script>

<svelte:head><title>{pageTitle('Admin · Email & network')}</title></svelte:head>

<h2 class="sr-only">Email and network</h2>

<SettingsColumns>
  {#snippet main()}
    <SmtpSettings />
    <NotificationEmailCard />
  {/snippet}
  {#snippet side()}
    <PublicAddressCard />
    <NetworkSettingsCard />
  {/snippet}
</SettingsColumns>
