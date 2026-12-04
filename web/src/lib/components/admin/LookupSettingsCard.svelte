<script lang="ts">
  import { onMount } from 'svelte';
  import { getLookupSettings, updateLookupSettings, type LookupSettings } from '#lib/api/admin.js';
  import { errMessage } from '#lib/api/errors.js';
  import { pushToast } from '#lib/stores/toast.svelte.js';
  import SettingsGroup from '#lib/components/settings/SettingsGroup.svelte';
  import SettingRow from '#lib/components/settings/SettingRow.svelte';

  // The outside lookups that no cover art or tag source covers, each with
  // a switch that saves as it is flipped. Both start on; turning one off
  // stops the requests and keeps what was already fetched.

  let settings = $state<LookupSettings | null>(null);
  let saving = $state(false);
  let loadError = $state(false);

  async function load() {
    try {
      settings = await getLookupSettings();
      loadError = false;
    } catch {
      loadError = true;
    }
  }

  onMount(load);

  async function flip(key: keyof LookupSettings, on: boolean) {
    if (!settings) return;
    const before = settings;
    settings = { ...settings, [key]: on };
    saving = true;
    try {
      settings = await updateLookupSettings(settings);
    } catch (e) {
      settings = before;
      pushToast(`Couldn't save: ${errMessage(e)}`, 'error');
    } finally {
      saving = false;
    }
  }

  const rows: { key: keyof LookupSettings; label: string; hint: string }[] = [
    {
      key: 'listenbrainz_similarity',
      label: 'ListenBrainz similar songs',
      hint: 'Which songs and artists go together, for radio and the mixes.'
    },
    {
      key: 'musicbrainz_track_lists',
      label: 'MusicBrainz track lists',
      hint: "An album's songs, so the duplicate resolver can spot a misfiled copy."
    }
  ];
</script>

<SettingsGroup title="Other lookups" hint="Asked in the background; what was already fetched is kept.">
  {#if settings}
    {#each rows as row (row.key)}
      <SettingRow label={row.label} hint={row.hint} for="lookup-{row.key}">
        <input
          id="lookup-{row.key}"
          type="checkbox"
          role="switch"
          aria-checked={settings[row.key]}
          checked={settings[row.key]}
          disabled={saving}
          onchange={(e) => flip(row.key, e.currentTarget.checked)}
          class="h-4 w-4 cursor-pointer accent-accent"
        />
      </SettingRow>
    {/each}
  {:else if loadError}
    <p class="px-4 py-3 text-sm text-error-fg">
      Couldn't load these settings.
      <button type="button" class="underline hover:no-underline" onclick={load}>Try again</button>
    </p>
  {:else}
    <p class="px-4 py-3 text-sm text-text-secondary">Loading…</p>
  {/if}
</SettingsGroup>
