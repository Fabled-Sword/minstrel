<script lang="ts">
  import {
    getNotificationEmailSettings,
    updateNotificationEmailSettings,
    type NotificationEmailSettings
  } from '#lib/api/admin.js';
  import SettingsGroup from '#lib/components/settings/SettingsGroup.svelte';
  import SettingRow from '#lib/components/settings/SettingRow.svelte';
  import { createSettingsForm } from '#lib/settings/settingsForm.svelte.js';
  import SettingsLoadStatus from '#lib/components/settings/SettingsLoadStatus.svelte';

  // When notification emails go out. Nothing is emailed per
  // event: new music is a daily summary, everything else a batch.

  const f = createSettingsForm<NotificationEmailSettings>({
    load: getNotificationEmailSettings,
    save: updateNotificationEmailSettings,
    savedMessage: 'Notification email schedule saved.'
  });

  const button =
    'rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:bg-surface-hover hover:text-text-primary disabled:opacity-50';
  const field = 'w-24 rounded-md border border-border bg-background px-2 py-1.5 text-sm';


  const hours = Array.from({ length: 24 }, (_, h) => h);

  function hourLabel(h: number): string {
    return `${String(h).padStart(2, '0')}:00`;
  }

</script>

<SettingsGroup title="Notification emails" id="notification-emails" hint="Never one per event. Each person picks theirs in their own settings.">
  {#if f.loadError || f.form === null}
    <SettingsLoadStatus failed={f.loadError} what="the email schedule" retry={f.load} />
  {:else}
    <SettingRow label="New music summary" for="summary-hour" hint="Daily, at this hour in each person's timezone.">
      <select id="summary-hour" bind:value={f.form.summary_hour} class={field}>
        {#each hours as h (h)}
          <option value={h}>{hourLabel(h)}</option>
        {/each}
      </select>
    </SettingRow>
    <SettingRow label="Batch everything else" for="batch-window" hint="One email this long after the first item.">
      <input id="batch-window" type="number" min="15" max="1440" bind:value={f.form.batch_window_minutes} class={field} />
      <span class="text-sm text-text-secondary">minutes</span>
    </SettingRow>
    <div class="flex justify-end px-4 py-3">
      <button type="button" class={button} disabled={!f.dirty || f.saving} onclick={f.save}>
        {f.saving ? 'Saving…' : 'Save'}
      </button>
    </div>
  {/if}
</SettingsGroup>
