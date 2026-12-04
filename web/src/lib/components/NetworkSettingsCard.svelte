<script lang="ts">
  import { plural } from '#lib/utils/plural.js';
  import {
    getNetworkSettings,
    updateNetworkSettings,
    type NetworkSettings
  } from '#lib/api/admin.js';
  import SettingsGroup from '#lib/components/settings/SettingsGroup.svelte';
  import SettingRow from '#lib/components/settings/SettingRow.svelte';
  import { createSettingsForm } from '#lib/settings/settingsForm.svelte.js';
  import SettingsLoadStatus from '#lib/components/settings/SettingsLoadStatus.svelte';

  // Client IP detection, on Admin › Email & network: decides which address
  // is recorded for each sign-in on the Active sessions list.
  const f = createSettingsForm<NetworkSettings, number>({
    load: getNetworkSettings,
    save: updateNetworkSettings,
    toForm: (s) => s.trusted_proxy_hops,
    isDirty: (s, hops) => hops !== s.trusted_proxy_hops,
    savedMessage: 'Proxy depth saved.',
    failMessage: "Couldn't save proxy depth."
  });

  const button =
    'rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:bg-surface-hover hover:text-text-primary disabled:opacity-50';


  const chain = $derived(
    (f.saved?.forwarded_chain ?? '')
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean)
  );
  // An admin can count their proxies from what actually arrived rather
  // than guessing — one XFF entry per proxy in front of us.
  const suggested = $derived(chain.length);

</script>

<SettingsGroup title="Proxies" id="proxies" hint="How many reverse proxies sit in front of Minstrel.">
  {#if f.loadError || f.saved === null}
    <SettingsLoadStatus failed={f.loadError} what="network settings" retry={f.load} />
  {:else}
    <SettingRow
      label="Trusted proxies"
      for="proxy-hops"
      hint="0 is none, 1 a proxy such as nginx or Caddy, 2 a CDN in front of it."
    >
      <input
        id="proxy-hops"
        type="number"
        min="0"
        max={f.saved.max_hops}
        bind:value={f.form}
        class="w-20 rounded-md border border-border bg-background px-2 py-1.5 text-sm"
      />
      <button type="button" class={button} disabled={f.saving || !f.dirty} onclick={f.save}>
        {f.saving ? 'Saving…' : 'Save'}
      </button>
    </SettingRow>
    {#if suggested > 0 && f.saved.trusted_proxy_hops !== suggested}
      <p class="px-4 py-3 text-sm text-text-primary">
        This request arrived with {plural(suggested, 'forwarded address', 'forwarded addresses')}, so
        {plural(suggested, 'proxy is', 'proxies are')} likely.
      </p>
    {/if}
    <!-- Verification, not decoration: "the address Minstrel sees for you"
         can be checked against the machine you're at. -->
    <SettingRow label="Your address right now">
      <span class="font-mono text-sm">{f.saved.detected_client_ip || 'unknown'}</span>
    </SettingRow>
    <SettingRow label="Direct connection from">
      <span class="font-mono text-sm">{f.saved.remote_addr || 'unknown'}</span>
    </SettingRow>
    <SettingRow label="Forwarded chain">
      <span class="break-all font-mono text-sm">{f.saved.forwarded_chain || 'none'}</span>
    </SettingRow>
    <!-- X-Forwarded-For is written by whoever connects, so a depth set too
         high lets a visitor pick the address their session shows. -->
    <p class="px-4 py-3 text-xs text-text-secondary">
      Count your proxies, don't guess high: set too high, a visitor can choose the address their
      session shows.
    </p>
  {/if}
</SettingsGroup>
