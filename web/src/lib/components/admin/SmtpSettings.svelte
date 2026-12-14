<script lang="ts">
  import SecretField from '#lib/components/settings/SecretField.svelte';
  import { useQueryClient } from '@tanstack/svelte-query';
  import { createSMTPConfigQuery, updateSMTPConfig, testSMTPConfig, type SMTPConfig } from '#lib/api/admin.js';
  import { qk } from '#lib/api/queries.js';
  import { errCode, errMessage } from '#lib/api/errors.js';
  import { pushToast } from '#lib/stores/toast.svelte.js';
  import SettingsGroup from '#lib/components/settings/SettingsGroup.svelte';
  import SettingRow from '#lib/components/settings/SettingRow.svelte';

  // Outgoing email: the mail server password resets and
  // notifications go out through. Send test mails the signed-in admin.

  const client = useQueryClient();
  const smtpQ = createSMTPConfigQuery();

  const button =
    'rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:bg-surface-hover hover:text-text-primary disabled:opacity-50';
  const field = 'w-64 max-w-full rounded-md border border-border bg-background px-3 py-1.5 text-sm';

  let form = $state<SMTPConfig>({
    enabled: false,
    host: '',
    port: 587,
    username: '',
    password: '',
    from_address: '',
    from_name: 'Fabled Minstrel',
    use_tls: true
  });
  let passwordInput = $state('');
  let saving = $state(false);
  let testing = $state(false);

  // Filled from the saved config once, when it first loads, and again after
  // a save, so a refetch doesn't throw edits away. Until it has loaded the
  // form holds defaults, so Save stays off: saving then would write the
  // defaults over the real config.
  let loaded = $state(false);
  $effect(() => {
    if (smtpQ.data && !loaded) {
      form = { ...smtpQ.data };
      passwordInput = '';
      loaded = true;
    }
  });

  // Removes only the password: the saved settings go back as they are, so
  // unsaved edits elsewhere on the card stay unsaved.
  async function onRemovePassword() {
    if (!smtpQ.data) return;
    try {
      await updateSMTPConfig({ ...smtpQ.data, password: '', clear_password: true });
      await client.invalidateQueries({ queryKey: qk.smtpConfig() });
      pushToast('Email password removed.');
    } catch (e: unknown) {
      pushToast(`Not removed: ${errMessage(e)}`, 'error');
    }
  }

  async function onSave() {
    saving = true;
    try {
      await updateSMTPConfig({ ...form, password: passwordInput });
      loaded = false;
      await client.invalidateQueries({ queryKey: qk.smtpConfig() });
      passwordInput = '';
      pushToast('Email settings saved.');
    } catch (e: unknown) {
      if (errCode(e) === 'missing_fields') pushToast('Server and from address are needed to send.', 'error');
      else pushToast(`Not saved: ${errMessage(e)}`, 'error');
    } finally {
      saving = false;
    }
  }

  async function onTest() {
    testing = true;
    try {
      await testSMTPConfig();
      pushToast('Test email sent. Check your inbox.');
    } catch (e: unknown) {
      const code = errCode(e);
      const message = (e as { message?: string })?.message;
      if (code === 'no_email_on_file') pushToast('Set your email in Settings › Account before testing.', 'error');
      else if (code === 'not_configured') pushToast('Save the email settings first.', 'error');
      else if (code === 'send_failed') pushToast(`Not sent: ${message || 'the server log says why'}`, 'error');
      else pushToast(`Not sent: ${errMessage(e)}`, 'error');
    } finally {
      testing = false;
    }
  }
</script>

<SettingsGroup title="Outgoing email" id="email" hint="For password resets and notifications.">
  {#if smtpQ.isError && !loaded}
    <p class="px-4 py-3 text-sm text-error-fg" data-testid="smtp-error">
      Couldn't load the email settings, so they can't be saved yet.
      <button type="button" class="underline hover:no-underline" onclick={() => smtpQ.refetch()}>Try again</button>
    </p>
  {/if}
  <SettingRow label="Send email" for="smtp-enabled">
    <input
      id="smtp-enabled"
      type="checkbox"
      role="switch"
      aria-checked={form.enabled}
      bind:checked={form.enabled}
      class="h-4 w-4 cursor-pointer accent-accent"
    />
  </SettingRow>
  <SettingRow label="Server" for="smtp-host">
    <input id="smtp-host" type="text" bind:value={form.host} placeholder="smtp.example.com" class={field} />
  </SettingRow>
  <SettingRow label="Port" for="smtp-port">
    <input id="smtp-port" type="number" min="1" max="65535" bind:value={form.port} class="w-24 rounded-md border border-border bg-background px-3 py-1.5 text-sm" />
  </SettingRow>
  <SettingRow label="STARTTLS" for="smtp-tls" hint="Encrypt the connection to the server.">
    <input
      id="smtp-tls"
      type="checkbox"
      role="switch"
      aria-checked={form.use_tls}
      bind:checked={form.use_tls}
      class="h-4 w-4 cursor-pointer accent-accent"
    />
  </SettingRow>
  <SettingRow label="Username" for="smtp-username">
    <input id="smtp-username" type="text" bind:value={form.username} class={field} />
  </SettingRow>
  <SettingRow label="Password" for="smtp-password">
    <SecretField
      id="smtp-password"
      noun="password"
      has={smtpQ.data?.password === '***'}
      bind:value={passwordInput}
      remove={onRemovePassword}
      disabled={!loaded || saving}
      class="w-64"
    />
  </SettingRow>
  <SettingRow label="From address" for="smtp-from">
    <input id="smtp-from" type="email" bind:value={form.from_address} placeholder="minstrel@example.com" class={field} />
  </SettingRow>
  <SettingRow label="From name" for="smtp-from-name">
    <input id="smtp-from-name" type="text" bind:value={form.from_name} class={field} />
  </SettingRow>
  <div class="flex flex-wrap items-center gap-2 px-4 py-3">
    <button type="button" disabled={testing} onclick={onTest} class={button}>
      {testing ? 'Sending…' : 'Send test email'}
    </button>
    <button
      type="button"
      disabled={saving || !loaded}
      onclick={onSave}
      class="rounded-md bg-action-primary px-3 py-1.5 text-sm text-action-fg disabled:opacity-50"
    >
      {saving ? 'Saving…' : 'Save'}
    </button>
  </div>
</SettingsGroup>
