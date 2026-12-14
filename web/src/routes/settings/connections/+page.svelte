<script lang="ts">
  import { copyText } from '#lib/utils/clipboard.js';
  import SettingsLoadStatus from '#lib/components/settings/SettingsLoadStatus.svelte';
  import SettingsColumns from '#lib/components/settings/SettingsColumns.svelte';
  import { onMount } from 'svelte';
  import { useQueryClient } from '@tanstack/svelte-query';
  import type { CreateQueryResult } from '@tanstack/svelte-query';
  import { pageTitle } from '#lib/branding.js';
  import {
    createLBStatusQuery,
    createTokenMutation,
    createEnabledMutation,
    type LBStatus
  } from '#lib/api/listenbrainz.js';
  import {
    regenerateAPIToken,
    getSubsonicPasswordStatus,
    generateSubsonicPassword,
    clearSubsonicPassword
  } from '#lib/api/me.js';
  import { errCode } from '#lib/api/errors.js';
  import { pushToast } from '#lib/stores/toast.svelte.js';
  import { relativeTime } from '#lib/utils/relativeTime.js';
  import SettingsGroup from '#lib/components/settings/SettingsGroup.svelte';
  import SettingRow from '#lib/components/settings/SettingRow.svelte';

  // Settings › Connections: what reaches this account from outside
  // the web app. ListenBrainz leads with one line saying whether plays are
  // going out; the Subsonic apps' two ways to sign in follow.

  const queryClient = useQueryClient();
  const button =
    'rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:bg-surface-hover hover:text-text-primary disabled:opacity-50';

  // ListenBrainz ------------------------------------------------------------

  const status = createLBStatusQuery() as CreateQueryResult<LBStatus>;
  const tokenMutation = createTokenMutation(queryClient);
  const enabledMutation = createEnabledMutation(queryClient);
  let tokenInput = $state('');

  function lbState(s: LBStatus): string {
    if (!s.token_set) return 'Not connected';
    if (!s.enabled) return 'Connected · not sending plays';
    return s.last_scrobbled_at
      ? `Sending plays · last one ${relativeTime(s.last_scrobbled_at)}`
      : 'Sending plays · none sent yet';
  }

  function saveToken() {
    const t = tokenInput.trim();
    if (!t) return;
    tokenMutation.mutate(t, { onSuccess: () => { tokenInput = ''; } });
  }

  // API token ---------------------------------------------------------------
  // Only held right after Regenerate: the server stores the key's hash, so
  // this is the one moment the key exists outside the app it goes into.

  let apiToken = $state<string | null>(null);
  let tokenSaving = $state(false);
  let confirmRegen = $state(false);
  let regenTimer: ReturnType<typeof setTimeout> | undefined;

  async function onRegenerateToken() {
    if (!confirmRegen) {
      confirmRegen = true;
      if (regenTimer) clearTimeout(regenTimer);
      regenTimer = setTimeout(() => { confirmRegen = false; }, 5000);
      return;
    }
    if (regenTimer) clearTimeout(regenTimer);
    confirmRegen = false;
    tokenSaving = true;
    try {
      apiToken = (await regenerateAPIToken()).api_token;
      pushToast('New API token created. Copy it now; it will not be shown again.');
    } catch (e: unknown) {
      pushToast(`Regenerate failed: ${errCode(e)}`, 'error');
    } finally {
      tokenSaving = false;
    }
  }

  // Subsonic password -------------------------------------------------
  // null until the status loads. The value is only held right after
  // Generate, for the same reason as the API token.

  let subsonicEnabled = $state<boolean | null>(null);
  let subsonicPassword = $state<string | null>(null);
  let subsonicSaving = $state(false);
  let confirmSubsonic = $state<'generate' | 'clear' | null>(null);
  let subsonicTimer: ReturnType<typeof setTimeout> | undefined;

  onMount(async () => {
    try {
      subsonicEnabled = (await getSubsonicPasswordStatus()).enabled;
    } catch {
      // Leave it unknown; the buttons still work.
    }
  });

  // Replacing or removing a password breaks apps already using it, so both
  // ask for a second click. A first-time Generate breaks nothing.
  function armSubsonic(action: 'generate' | 'clear'): boolean {
    if (confirmSubsonic === action) {
      if (subsonicTimer) clearTimeout(subsonicTimer);
      confirmSubsonic = null;
      return true;
    }
    confirmSubsonic = action;
    if (subsonicTimer) clearTimeout(subsonicTimer);
    subsonicTimer = setTimeout(() => { confirmSubsonic = null; }, 5000);
    return false;
  }

  async function onGenerateSubsonic() {
    if (subsonicEnabled && !armSubsonic('generate')) return;
    subsonicSaving = true;
    try {
      subsonicPassword = (await generateSubsonicPassword()).password;
      subsonicEnabled = true;
      pushToast('Subsonic password created. Copy it now; it will not be shown again.');
    } catch (e: unknown) {
      pushToast(`Generate failed: ${errCode(e)}`, 'error');
    } finally {
      subsonicSaving = false;
    }
  }

  async function onClearSubsonic() {
    if (!armSubsonic('clear')) return;
    subsonicSaving = true;
    try {
      await clearSubsonicPassword();
      subsonicPassword = null;
      subsonicEnabled = false;
      pushToast('Subsonic password turned off.');
    } catch (e: unknown) {
      pushToast(`Turn off failed: ${errCode(e)}`, 'error');
    } finally {
      subsonicSaving = false;
    }
  }

  async function copy(text: string | null) {
    if (!text) return;
    if (await copyText(text)) pushToast('Copied to clipboard.');
    else pushToast('Copy failed. Select it and copy it yourself.', 'error');
  }
</script>

<svelte:head><title>{pageTitle('Settings · Connections')}</title></svelte:head>

{#snippet lbHint()}
  Get one at <a
    href="https://listenbrainz.org/profile/"
    target="_blank"
    rel="noopener"
    class="text-accent-fg hover:underline">listenbrainz.org/profile</a
  >. It's stored on this server unencrypted.
{/snippet}

{#snippet secret(value: string, label: string)}
  <div class="flex flex-wrap items-center gap-2 px-4 py-3">
    <code class="min-w-0 flex-1 break-all rounded bg-background px-2 py-1.5 text-xs" data-testid="secret">{value}</code>
    <button type="button" onclick={() => copy(value)} aria-label="Copy {label}" class={button}>Copy</button>
    <p class="w-full text-xs text-text-secondary">Copy it now. It won't be shown again.</p>
  </div>
{/snippet}

<SettingsColumns>
  {#snippet main()}
    <SettingsGroup title="ListenBrainz" hint="Sends what you play to your ListenBrainz profile.">
      {#if status.isPending || status.isError}
        <SettingsLoadStatus failed={status.isError} what="ListenBrainz status" retry={() => status.refetch()} />
      {:else if status.data}
        {@const s = status.data}
        <SettingRow label="Status">
          <span class="text-sm {s.token_set && s.enabled ? 'text-text-primary' : 'text-text-secondary'}" data-testid="lb-state"
            >{lbState(s)}</span
          >
        </SettingRow>
        <SettingRow label="User token" hint={s.token_set ? undefined : lbHint} for={s.token_set ? undefined : 'lb-token'}>
          {#if s.token_set}
            <span class="text-sm text-text-secondary">Saved</span>
            <button
              type="button"
              onclick={() => tokenMutation.mutate('')}
              disabled={tokenMutation.isPending}
              class={button}>Remove</button
            >
          {:else}
            <input
              id="lb-token"
              type="password"
              bind:value={tokenInput}
              placeholder="Paste your token"
              class="w-56 max-w-full rounded-md border border-border bg-background px-3 py-1.5 text-sm"
            />
            <button
              type="button"
              onclick={saveToken}
              disabled={!tokenInput.trim() || tokenMutation.isPending}
              class={button}>Save</button
            >
          {/if}
        </SettingRow>
        <SettingRow
          label="Send my plays"
          hint={s.token_set ? undefined : 'Save a token first.'}
          for="lb-enabled"
        >
          <input
            id="lb-enabled"
            type="checkbox"
            role="switch"
            aria-checked={s.enabled}
            checked={s.enabled}
            disabled={!s.token_set || enabledMutation.isPending}
            onchange={() => enabledMutation.mutate(!s.enabled)}
            class="h-4 w-4 cursor-pointer accent-accent disabled:cursor-not-allowed"
          />
        </SettingRow>
      {/if}
    </SettingsGroup>
  {/snippet}
  {#snippet side()}
    <SettingsGroup title="Subsonic apps" hint="How third-party Subsonic apps sign in as you.">
      <SettingRow label="API token" hint="For apps that sign in with an API key. Use this where you can.">
        <button type="button" disabled={tokenSaving} onclick={onRegenerateToken} class={button}>
          {confirmRegen ? 'Click again to confirm' : tokenSaving ? 'Regenerating…' : 'Regenerate'}
        </button>
      </SettingRow>
      {#if apiToken}
        {@render secret(apiToken, 'API token')}
      {/if}

      <SettingRow
        label="Subsonic password"
        hint="For apps that ask for a username and password. Generated, never your login password."
      >
        {#if subsonicEnabled !== null}
          <span class="text-sm text-text-secondary" data-testid="subsonic-state">{subsonicEnabled ? 'On' : 'Off'}</span>
        {/if}
        <span class="flex gap-2" data-testid="subsonic-actions">
          <button type="button" disabled={subsonicSaving} onclick={onGenerateSubsonic} class={button}>
            {confirmSubsonic === 'generate' ? 'Click again to confirm' : subsonicEnabled ? 'Regenerate' : 'Generate'}
          </button>
          {#if subsonicEnabled}
            <button type="button" disabled={subsonicSaving} onclick={onClearSubsonic} class={button}>
              {confirmSubsonic === 'clear' ? 'Click again to confirm' : 'Turn off'}
            </button>
          {/if}
        </span>
      </SettingRow>
      {#if subsonicPassword}
        {@render secret(subsonicPassword, 'Subsonic password')}
      {/if}
    </SettingsGroup>
  {/snippet}
</SettingsColumns>
