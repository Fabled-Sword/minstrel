<script lang="ts">
  import { getNetworkSettings, updatePublicUrl, type NetworkSettings } from '#lib/api/admin.js';
  import SettingsGroup from '#lib/components/settings/SettingsGroup.svelte';
  import SettingRow from '#lib/components/settings/SettingRow.svelte';
  import { createSettingsForm } from '#lib/settings/settingsForm.svelte.js';
  import SettingsLoadStatus from '#lib/components/settings/SettingsLoadStatus.svelte';

  // The address links in email point at, on Admin › Email & network.
  const f = createSettingsForm<NetworkSettings, string>({
    load: getNetworkSettings,
    save: (url) => updatePublicUrl(url.trim()),
    toForm: (s) => s.public_url,
    isDirty: (s, url) => url.trim() !== s.public_url,
    savedMessage: (s) => (s.public_url ? 'Public address saved.' : 'Public address cleared.'),
    failMessage: "Couldn't save the public address."
  });

  const button =
    'rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:bg-surface-hover hover:text-text-primary disabled:opacity-50';


  // The address this page was loaded from is almost always the right answer,
  // so offer it rather than making an admin type it.
  const here = typeof window !== 'undefined' ? window.location.origin : '';

</script>

<SettingsGroup title="Public address" id="public-address" hint="Where people reach Minstrel. Password-reset emails link here.">
  {#if f.loadError || f.saved === null}
    <SettingsLoadStatus failed={f.loadError} what="the public address" retry={f.load} />
  {:else}
    <SettingRow label="Address" for="public-url">
      <input
        id="public-url"
        type="url"
        inputmode="url"
        placeholder="https://music.example.com"
        bind:value={f.form}
        class="w-64 max-w-full rounded-md border border-border bg-background px-3 py-1.5 font-mono text-sm"
      />
      <button type="button" class={button} disabled={f.saving || !f.dirty} onclick={f.save}>
        {f.saving ? 'Saving…' : 'Save'}
      </button>
    </SettingRow>
    {#if here && f.form?.trim() !== here}
      <SettingRow label="This page's address" hint={here}>
        <button type="button" class={button} onclick={() => (f.form = here)}>Use {here}</button>
      </SettingRow>
    {/if}
    {#if !f.saved?.public_url}
      <!-- Not built from the request's own Host: anyone can claim any address. -->
      <p class="px-4 py-3 text-sm text-error-fg" role="status">
        Not set, so password-reset emails are not being sent.
      </p>
    {/if}
  {/if}
</SettingsGroup>
