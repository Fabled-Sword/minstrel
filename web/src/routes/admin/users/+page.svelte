<script lang="ts">
  import { PASSWORD_MIN_LENGTH, PASSWORDS_DIFFER } from '#lib/auth/password.js';
  import { knownCopy } from '#lib/api/error-copy.js';
  import { plural } from '#lib/utils/plural.js';
  import { pageTitle } from '#lib/branding.js';
  import { useQueryClient } from '@tanstack/svelte-query';
  import { qk } from '#lib/api/queries.js';
  import {
    updateUserAdmin,
    createInvite,
    deleteInvite,
    createUser,
    deleteUser,
    resetUserPassword,
    updateUserDebugMode,
    createAdminUsersQuery,
    createAdminInvitesQuery,
    type AdminUser,
    type AdminInvite,
    type CreateUserInput
  } from '#lib/api/admin.js';
  import { errCode, errMessage } from '#lib/api/errors.js';
  import { pushToast } from '#lib/stores/toast.svelte.js';
  import Modal from '#lib/components/Modal.svelte';
  import ConfirmModal from '#lib/components/ConfirmModal.svelte';
  import RowActionsMenu, { type RowAction } from '#lib/components/RowActionsMenu.svelte';
  import { Shield, ShieldOff, KeyRound, Trash2, Copy, Bug, BugOff } from 'lucide-svelte';

  const client = useQueryClient();

  const usersStore = createAdminUsersQuery();
  const usersQuery = $derived($usersStore);
  const users = $derived((usersQuery.data ?? []) as AdminUser[]);

  const invitesStore = createAdminInvitesQuery();
  const invitesQuery = $derived($invitesStore);
  const invites = $derived((invitesQuery.data ?? []) as AdminInvite[]);

  let saving = $state(false);

  // Modal state
  let showCreateModal = $state(false);
  let createForm = $state<CreateUserInput & { confirmPassword: string }>({
    username: '',
    password: '',
    confirmPassword: '',
    display_name: '',
    is_admin: false,
  });

  let resetPasswordTarget = $state<AdminUser | null>(null);
  let resetPasswordValue = $state('');
  let resetPasswordConfirm = $state('');

  let confirmDeleteTarget = $state<AdminUser | null>(null);

  async function onToggleAdmin(u: AdminUser) {
    saving = true;
    try {
      await updateUserAdmin(u.id, !u.is_admin);
      await client.invalidateQueries({ queryKey: qk.adminUsers() });
      pushToast(u.is_admin ? `${u.username} is no longer an admin.` : `${u.username} is now an admin.`);
    } catch (e: unknown) {
      const code = errCode(e);
      if (code === 'last_admin') {
        pushToast(`Can't remove the last admin — promote someone else first.`, 'error');
      } else {
        pushToast(`Action failed: ${code}`, 'error');
      }
    } finally {
      saving = false;
    }
  }

  async function onSubmitCreate(e: SubmitEvent) {
    e.preventDefault();
    if (createForm.password !== createForm.confirmPassword) {
      pushToast(PASSWORDS_DIFFER, 'error');
      return;
    }
    saving = true;
    try {
      await createUser({
        username: createForm.username,
        password: createForm.password,
        display_name: createForm.display_name || undefined,
        is_admin: createForm.is_admin,
      });
      await client.invalidateQueries({ queryKey: qk.adminUsers() });
      showCreateModal = false;
      createForm = { username: '', password: '', confirmPassword: '', display_name: '', is_admin: false };
      pushToast('User created.');
    } catch (e: unknown) {
      pushToast(createUserErrorMessage(errCode(e)), 'error');
    } finally {
      saving = false;
    }
  }

  function createUserErrorMessage(code: string | undefined): string {
    return knownCopy(code) ?? `Create failed: ${code ?? 'unknown'}`;
  }

  async function onConfirmDelete() {
    if (!confirmDeleteTarget) return;
    saving = true;
    try {
      await deleteUser(confirmDeleteTarget.id);
      await client.invalidateQueries({ queryKey: qk.adminUsers() });
      pushToast(`Deleted ${confirmDeleteTarget.username}.`);
      confirmDeleteTarget = null;
    } catch (e: unknown) {
      const code = errCode(e);
      if (code === 'last_admin') {
        pushToast(`Can't delete the last admin — promote someone else first.`, 'error');
      } else {
        pushToast(`Delete failed: ${code}`, 'error');
      }
    } finally {
      saving = false;
    }
  }

  async function onSubmitResetPassword(e: SubmitEvent) {
    e.preventDefault();
    if (!resetPasswordTarget) return;
    if (resetPasswordValue !== resetPasswordConfirm) {
      pushToast(PASSWORDS_DIFFER, 'error');
      return;
    }
    saving = true;
    try {
      await resetUserPassword(resetPasswordTarget.id, resetPasswordValue);
      pushToast(`Password reset for ${resetPasswordTarget.username}.`);
      resetPasswordTarget = null;
      resetPasswordValue = '';
      resetPasswordConfirm = '';
    } catch (e: unknown) {
      const code = errCode(e);
      pushToast(knownCopy(code) ?? `Reset failed: ${code}`, 'error');
    } finally {
      saving = false;
    }
  }

  // Debug mode makes the account's devices report diagnostics: a
  // row action here, with the badge linking to that account's events.
  async function onToggleDebug(u: AdminUser) {
    saving = true;
    try {
      await updateUserDebugMode(u.id, !u.debug_mode_enabled);
      await client.invalidateQueries({ queryKey: qk.adminUsers() });
      pushToast(`Debug mode ${u.debug_mode_enabled ? 'off' : 'on'} for ${u.username}.`);
    } catch (e: unknown) {
      pushToast(`Debug mode not changed: ${errMessage(e)}`, 'error');
    } finally {
      saving = false;
    }
  }

  async function onGenerateInvite() {
    saving = true;
    try {
      await createInvite();
      await client.invalidateQueries({ queryKey: qk.adminInvites() });
      pushToast('Invite generated. Copy the token from the list below.');
    } catch (e: unknown) {
      pushToast(`Generate failed: ${errCode(e)}`, 'error');
    } finally {
      saving = false;
    }
  }

  async function onRevokeInvite(invite: AdminInvite) {
    saving = true;
    try {
      await deleteInvite(invite.token);
      await client.invalidateQueries({ queryKey: qk.adminInvites() });
      pushToast('Invite revoked.');
    } catch (e: unknown) {
      pushToast(`Revoke failed: ${errCode(e)}`, 'error');
    } finally {
      saving = false;
    }
  }

  async function copyToken(token: string) {
    try {
      await navigator.clipboard.writeText(token);
      pushToast('Token copied to clipboard.');
    } catch {
      pushToast('Copy failed — select the token and copy manually.', 'error');
    }
  }

  function formatDate(iso: string): string {
    return new Date(iso).toLocaleString();
  }
</script>

<svelte:head><title>{pageTitle('Admin · Users')}</title></svelte:head>

<h2 class="sr-only">Users</h2>

<div class="space-y-8">
  {#if usersQuery.data}
    {@const admins = users.filter((u) => u.is_admin).length}
    <p class="text-sm text-text-secondary" data-testid="users-summary">
      {plural(users.length, 'account', 'accounts')}, {plural(admins, 'admin', 'admins')}{invitesQuery.data
        ? ` · ${plural(invites.length, 'invite open', 'invites open')}`
        : ''}.
    </p>
  {/if}

  <!-- Accounts section -->
  <section class="space-y-3">
    <div class="flex items-baseline justify-between">
      <h3 class="text-base font-medium text-text-primary">Accounts</h3>
      <button
        type="button"
        disabled={saving}
        class="inline-flex items-center gap-1 rounded-md bg-action-primary px-3 py-1.5 text-sm text-action-fg disabled:cursor-not-allowed disabled:opacity-50"
        onclick={() => { showCreateModal = true; }}
      >
        New user
      </button>
    </div>
    {#if usersQuery.isPending}
      <p class="text-text-secondary">Reading users…</p>
    {:else if usersQuery.isError}
      <p class="text-sm text-error-fg" data-testid="users-error">
        Couldn't load the accounts.
        <button type="button" class="underline hover:no-underline" onclick={() => usersQuery.refetch()}>Try again</button>
      </p>
    {:else if users.length === 0}
      <p class="text-text-secondary">No users yet.</p>
    {:else}
      <ul class="divide-y divide-border rounded-lg border border-border bg-surface">
        {#each users as u (u.id)}
          {@const primary: RowAction = {
            icon: u.is_admin ? ShieldOff : Shield,
            label: u.is_admin ? 'Remove admin' : 'Make admin',
            ariaLabel: u.is_admin ? `Remove admin from ${u.username}` : `Make ${u.username} admin`,
            onclick: () => onToggleAdmin(u),
            disabled: saving
          }}
          {@const secondary: RowAction[] = [
            {
              icon: u.debug_mode_enabled ? BugOff : Bug,
              label: u.debug_mode_enabled ? 'Turn off debug mode' : 'Turn on debug mode',
              ariaLabel: u.debug_mode_enabled
                ? `Turn off debug mode for ${u.username}`
                : `Turn on debug mode for ${u.username}`,
              onclick: () => onToggleDebug(u),
              disabled: saving
            },
            {
              icon: KeyRound,
              label: 'Reset password',
              ariaLabel: `Reset password for ${u.username}`,
              onclick: () => { resetPasswordTarget = u; },
              disabled: saving
            },
            {
              icon: Trash2,
              label: 'Delete',
              ariaLabel: `Delete ${u.username}`,
              onclick: () => { confirmDeleteTarget = u; },
              disabled: saving,
              danger: true
            }
          ]}
          <li class="flex flex-wrap items-center gap-2 p-3" data-testid="user-row" data-user-id={u.id}>
            <div class="min-w-0 flex-1 space-y-0.5">
              <div class="flex flex-wrap items-center gap-2">
                <span class="text-base font-medium text-text-primary">{u.username}</span>
                {#if u.is_admin}
                  <span
                    class="inline-flex items-center rounded-full bg-accent-tint px-2 py-0.5 text-xs text-accent-fg"
                    data-testid="admin-badge"
                  >admin</span>
                {/if}
                {#if u.debug_mode_enabled}
                  <a
                    href="/admin/diagnostics?account={u.id}"
                    class="inline-flex items-center rounded-full border border-border px-2 py-0.5 text-xs text-text-secondary hover:text-text-primary"
                    data-testid="debug-badge"
                  >debug on</a>
                {/if}
              </div>
              <div class="text-sm text-text-secondary">
                {#if u.display_name}{u.display_name} · {/if}created {formatDate(u.created_at)}
              </div>
            </div>
            <div class="shrink-0">
              <RowActionsMenu {primary} {secondary} />
            </div>
          </li>
        {/each}
      </ul>
    {/if}
  </section>

  <!-- Invites section -->
  <section class="space-y-3">
    <div class="flex items-baseline justify-between">
      <h3 class="text-base font-medium text-text-primary">Invites</h3>
      <button
        type="button"
        disabled={saving}
        class="inline-flex items-center gap-1 rounded-md bg-action-primary px-3 py-1.5 text-sm text-action-fg disabled:cursor-not-allowed disabled:opacity-50"
        onclick={onGenerateInvite}
      >
        Generate invite
      </button>
    </div>
    <p class="text-sm text-text-secondary">Each works once within 24 hours, entered on the sign-up page.</p>
    {#if invitesQuery.isPending}
      <p class="text-text-secondary">Reading invites…</p>
    {:else if invitesQuery.isError}
      <p class="text-sm text-error-fg" data-testid="invites-error">
        Couldn't load the invites.
        <button type="button" class="underline hover:no-underline" onclick={() => invitesQuery.refetch()}>Try again</button>
      </p>
    {:else if invites.length === 0}
      <p class="text-sm text-text-secondary">No active invites.</p>
    {:else}
      <ul class="divide-y divide-border rounded-lg border border-border bg-surface">
        {#each invites as inv (inv.token)}
          <li class="flex items-center gap-3 p-3" data-testid="invite-row">
            <code class="min-w-0 flex-1 truncate font-mono text-xs text-text-secondary">{inv.token}</code>
            <span class="shrink-0 text-xs text-text-secondary">
              expires {formatDate(inv.expires_at)}
            </span>
            <RowActionsMenu
              primary={{
                icon: Copy,
                label: 'Copy',
                ariaLabel: `Copy token for invite ${inv.token}`,
                onclick: () => copyToken(inv.token)
              }}
              secondary={[
                {
                  icon: Trash2,
                  label: 'Revoke',
                  ariaLabel: `Revoke invite ${inv.token}`,
                  onclick: () => onRevokeInvite(inv),
                  danger: true,
                  disabled: saving
                }
              ]}
            />
          </li>
        {/each}
      </ul>
    {/if}
  </section>
</div>

<Modal
  title="New user"
  open={showCreateModal}
  onClose={() => { showCreateModal = false; }}
>
  <form onsubmit={onSubmitCreate} class="space-y-3">
    <div>
      <label for="cu-username" class="block text-sm text-text-secondary">Username</label>
      <input
        id="cu-username"
        type="text"
        required
        minlength="3"
        maxlength="32"
        bind:value={createForm.username}
        class="mt-1 w-full rounded-md border border-border bg-background px-3 py-2 text-sm text-text-primary placeholder:text-text-muted focus:outline-hidden focus:ring-2 focus:ring-accent"
      />
    </div>
    <div>
      <label for="cu-display" class="block text-sm text-text-secondary">
        Display name <span class="text-text-muted">(optional)</span>
      </label>
      <input
        id="cu-display"
        type="text"
        maxlength="64"
        bind:value={createForm.display_name}
        class="mt-1 w-full rounded-md border border-border bg-background px-3 py-2 text-sm text-text-primary placeholder:text-text-muted focus:outline-hidden focus:ring-2 focus:ring-accent"
      />
    </div>
    <div>
      <label for="cu-password" class="block text-sm text-text-secondary">Password</label>
      <input
        id="cu-password"
        type="password"
        required
        minlength={PASSWORD_MIN_LENGTH}
        bind:value={createForm.password}
        class="mt-1 w-full rounded-md border border-border bg-background px-3 py-2 text-sm text-text-primary placeholder:text-text-muted focus:outline-hidden focus:ring-2 focus:ring-accent"
      />
    </div>
    <div>
      <label for="cu-confirm" class="block text-sm text-text-secondary">Confirm password</label>
      <input
        id="cu-confirm"
        type="password"
        required
        minlength={PASSWORD_MIN_LENGTH}
        bind:value={createForm.confirmPassword}
        class="mt-1 w-full rounded-md border border-border bg-background px-3 py-2 text-sm text-text-primary placeholder:text-text-muted focus:outline-hidden focus:ring-2 focus:ring-accent"
      />
    </div>
    <label class="flex items-center gap-2 text-sm text-text-secondary">
      <input type="checkbox" bind:checked={createForm.is_admin} />
      Make this user an admin
    </label>
    <div class="flex justify-end gap-2 pt-2">
      <button
        type="button"
        disabled={saving}
        class="rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:text-text-primary"
        onclick={() => { showCreateModal = false; }}
      >
        Cancel
      </button>
      <button
        type="submit"
        disabled={saving}
        class="inline-flex items-center gap-1 rounded-md bg-action-primary px-3 py-1.5 text-sm text-action-fg disabled:cursor-not-allowed disabled:opacity-50"
      >
        {saving ? 'Creating…' : 'Create user'}
      </button>
    </div>
  </form>
</Modal>

<Modal
  title={resetPasswordTarget ? `Reset password for ${resetPasswordTarget.username}` : ''}
  open={resetPasswordTarget !== null}
  onClose={() => { resetPasswordTarget = null; resetPasswordValue = ''; resetPasswordConfirm = ''; }}
>
  <p class="-mt-2 mb-3 text-sm text-text-secondary">
    The user will need to log in with the new password.
  </p>
  <form onsubmit={onSubmitResetPassword} class="space-y-3">
    <div>
      <label for="rp-password" class="block text-sm text-text-secondary">New password</label>
      <input
        id="rp-password"
        type="password"
        required
        minlength={PASSWORD_MIN_LENGTH}
        bind:value={resetPasswordValue}
        class="mt-1 w-full rounded-md border border-border bg-background px-3 py-2 text-sm text-text-primary placeholder:text-text-muted focus:outline-hidden focus:ring-2 focus:ring-accent"
      />
    </div>
    <div>
      <label for="rp-confirm" class="block text-sm text-text-secondary">Confirm</label>
      <input
        id="rp-confirm"
        type="password"
        required
        minlength={PASSWORD_MIN_LENGTH}
        bind:value={resetPasswordConfirm}
        class="mt-1 w-full rounded-md border border-border bg-background px-3 py-2 text-sm text-text-primary placeholder:text-text-muted focus:outline-hidden focus:ring-2 focus:ring-accent"
      />
    </div>
    <div class="flex justify-end gap-2 pt-2">
      <button
        type="button"
        disabled={saving}
        class="rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:text-text-primary"
        onclick={() => { resetPasswordTarget = null; resetPasswordValue = ''; resetPasswordConfirm = ''; }}
      >
        Cancel
      </button>
      <button
        type="submit"
        disabled={saving}
        class="inline-flex items-center gap-1 rounded-md bg-action-primary px-3 py-1.5 text-sm text-action-fg disabled:cursor-not-allowed disabled:opacity-50"
      >
        {saving ? 'Resetting…' : 'Set password'}
      </button>
    </div>
  </form>
</Modal>

<ConfirmModal
  title={confirmDeleteTarget ? `Delete ${confirmDeleteTarget.username}?` : ''}
  open={confirmDeleteTarget !== null}
  confirmLabel="Delete"
  busyLabel="Deleting…"
  busy={saving}
  onCancel={() => { confirmDeleteTarget = null; }}
  onConfirm={onConfirmDelete}
>
  This permanently deletes the account and cascades through plays, likes,
  sessions, and quarantine. The action cannot be undone.
</ConfirmModal>
